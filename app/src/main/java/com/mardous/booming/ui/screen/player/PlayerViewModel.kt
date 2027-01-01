package com.mardous.booming.ui.screen.player

import com.mardous.booming.online.spotify.localSongId
import androidx.media3.common.util.Util
import kotlinx.coroutines.ensureActive
import com.mardous.booming.extensions.systemContrast
import com.mardous.booming.extensions.isNightMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import com.mardous.booming.online.playback.isOnline
import com.mardous.booming.data.model.UnindexedSong
import com.mardous.booming.playback.RecentQueues
import com.mardous.booming.playback.QUEUE_NAME
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.liveData
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.mardous.booming.core.model.PaletteColor
import com.mardous.booming.online.playback.OnlineQueueItem
import com.mardous.booming.online.spotify.resolveBatchForPlayback
import com.mardous.booming.core.model.action.QueueClearingBehavior
import com.mardous.booming.core.model.action.SongClickBehavior
import com.mardous.booming.core.model.player.MetadataField
import com.mardous.booming.core.model.player.PlayerColorScheme
import com.mardous.booming.core.model.player.PlayerColorSchemeMode
import com.mardous.booming.core.model.shuffle.GroupShuffleMode
import com.mardous.booming.core.model.shuffle.OpenShuffleMode
import com.mardous.booming.core.model.shuffle.ShuffleOperationState
import com.mardous.booming.core.model.shuffle.SpecialShuffleMode
import com.mardous.booming.core.sort.SongSortMode
import com.mardous.booming.data.SongProvider
import com.mardous.booming.data.local.room.PlaylistEntity
import com.mardous.booming.data.mapper.toSongs
import com.mardous.booming.data.model.Song
import com.mardous.booming.data.repository.Repository
import com.mardous.booming.playback.Playback
import com.mardous.booming.playback.ProgressObserver
import com.mardous.booming.playback.QueueStateHolder
import com.mardous.booming.playback.shuffle.ShuffleManager
import com.mardous.booming.util.NOW_PLAYING_EXTRA_INFO
import com.mardous.booming.util.Preferences
import com.mardous.booming.util.REMEMBER_SHUFFLE_MODE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration.Companion.milliseconds

private fun List<Song>.toMediaItems() = mapNotNull { songs ->
    songs.toMediaItem().takeUnless { item -> item == MediaItem.EMPTY }
}

/** The first item tells the service which queue this list is. */
private fun List<MediaItem>.asQueue(name: String?): List<MediaItem> = mapIndexed { index, item ->
    if (index > 0) item else {
        // A copy: items of streamed songs are cached and play in more than one queue.
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle.EMPTY).apply { putString(QUEUE_NAME, name) }
        item.buildUpon()
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }
}

@OptIn(FlowPreview::class, ExperimentalAtomicApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
class PlayerViewModel(
    private val preferences: SharedPreferences,
    private val repository: Repository,
    private val recentQueues: RecentQueues,
    queueStateHolder: QueueStateHolder
) : ViewModel(), Player.Listener {

    private val progressObserver = ProgressObserver(intervalMs = 100)
    private val shuffleManager = ShuffleManager()
    private var mediaController: MediaController? = null

    val queueFlow = queueStateHolder.queue
    val queue get() = queueFlow.value
    val positionFlow = queueStateHolder.position
    val position get() = positionFlow.value
    val shuffleModeFlow = queueStateHolder.shuffleMode
    val shuffleModeEnabled get() = shuffleModeFlow.value
    val repeatModeFlow = queueStateHolder.repeatMode
    val repeatMode get() = repeatModeFlow.value

    val currentSongFlow = queueStateHolder.currentSong.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = Song.emptySong
    )
    val currentSong get() = currentSongFlow.value

    private val _paletteColor = MutableStateFlow(PaletteColor(0, 0, 0, 0))
    val paletteColorFlow = _paletteColor.asStateFlow()

    val nextSongFlow = queueStateHolder.nextSong.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = Song.emptySong
    )
    val nextSong get() = nextSongFlow.value

    private val _isPlayingFlow = MutableStateFlow(false)
    val isPlayingFlow = _isPlayingFlow.asStateFlow()
    val isPlaying get() = _isPlayingFlow.value

    private val _progressFlow = MutableStateFlow(C.TIME_UNSET)
    val progressFlow = _progressFlow.asStateFlow()
    val progress get() = progressFlow.value

    private val _durationFlow = MutableStateFlow(C.TIME_UNSET)
    val durationFlow = _durationFlow.asStateFlow()
    val duration get() = durationFlow.value

    private val _playbackSpeed = MutableStateFlow(1f)
    val playbackSpeed = _playbackSpeed.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val extraInfoFlow = currentSongFlow
        .debounce(500.milliseconds)
        .distinctUntilChangedBy { it.id }
        .mapLatest { song ->
            withContext(IO) {
                getExtraInfo(song)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    private val _colorScheme = MutableStateFlow(PlayerColorScheme.Unspecified)
    val colorSchemeFlow = _colorScheme.asStateFlow()
    val colorScheme get() = colorSchemeFlow.value

    private val _shuffleOperationState = MutableStateFlow(ShuffleOperationState())
    val shuffleOperationState = _shuffleOperationState.asStateFlow()

    private val _stopAfterPosition = Channel<Pair<String?, Boolean>>(Channel.BUFFERED)
    val stopAfterPosition = _stopAfterPosition.receiveAsFlow()

    override fun onCleared() {
        progressObserver.stop()
    }

    fun setMediaController(mediaController: MediaController?) {
        if (this.mediaController == mediaController) return
        this.mediaController = mediaController
        if (mediaController != null) {
            viewModelScope.launch {
                // The app was opened again, with a list that was not all looked up.
                val saved = recentQueues.lastActive() ?: return@launch
                if (onlineQueueBuildJob?.isActive != true) {
                    fillQueue(saved.name, saved.songs.mapTo(HashSet()) { it.id }, saved.before, saved.after)
                }
            }
            setIsPlaying(!Util.shouldShowPlayButton(mediaController))
            if (progress == C.TIME_UNSET || duration == C.TIME_UNSET) {
                _progressFlow.value = mediaController.contentPosition
                _durationFlow.value = mediaController.contentDuration
            }
        }
    }

    private fun setIsPlaying(isPlaying: Boolean) {
        _isPlayingFlow.value = isPlaying
        if (isPlaying) {
            progressObserver.start {
                mediaController?.let { controller ->
                    _progressFlow.value = controller.contentPosition
                    _durationFlow.value = controller.contentDuration
                }
            }
        } else {
            progressObserver.stop()
        }
    }

    fun getExtraInfo(song: Song): String? {
        return if (Preferences.displayExtraInfo) {
            MetadataField.getMetadataValue(
                song = song,
                fields = Preferences.getExtraInfoContent(
                    key = NOW_PLAYING_EXTRA_INFO,
                    defaultContent = Preferences.getDefaultNowPlayingInfo()
                )
            )
        } else null
    }

    override fun onEvents(player: Player, events: Player.Events) {
        val isPlayStateEvent = events.containsAny(
            Player.EVENT_PLAYBACK_STATE_CHANGED,
            Player.EVENT_IS_PLAYING_CHANGED,
            Player.EVENT_PLAY_WHEN_READY_CHANGED,
            Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED
        )
        if (isPlayStateEvent) {
            // Also while the next song loads: it is about to play, and the button would flip twice.
            setIsPlaying(!Util.shouldShowPlayButton(player))
            if (player.playbackState == Player.STATE_READY && !player.playWhenReady) {
                _progressFlow.value = player.contentPosition
                _durationFlow.value = player.contentDuration
            }
        }
        if (events.contains(Player.EVENT_POSITION_DISCONTINUITY)) {
            // Push the position on every seek, playing or not: the lyrics
            // word fill lags behind a seek by up to a progress-tick
            // otherwise.
            _progressFlow.value = player.contentPosition
            _durationFlow.value = player.contentDuration
        }
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        _playbackSpeed.value = playbackParameters.speed
    }

    fun toggleFavorite() {
        mediaController?.sendCustomCommand(SessionCommand(Playback.TOGGLE_FAVORITE, Bundle.EMPTY), Bundle.EMPTY)
    }

    fun cycleRepeatMode() {
        mediaController?.sendCustomCommand(SessionCommand(Playback.CYCLE_REPEAT, Bundle.EMPTY), Bundle.EMPTY)
    }

    fun toggleShuffleMode() {
        mediaController?.sendCustomCommand(SessionCommand(Playback.TOGGLE_SHUFFLE, Bundle.EMPTY), Bundle.EMPTY)
    }

    fun togglePlayPause() {
        if (isPlaying) {
            mediaController?.pause()
        } else {
            play()
        }
    }

    fun play() {
        mediaController?.let { controller ->
            // A restored streamed song, or one that failed, is not loaded yet.
            if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
            controller.play()
        }
    }

    fun seekToNext() {
        mediaController?.seekToNext()
    }

    fun seekToPrevious() {
        mediaController?.seekToPrevious()
    }

    fun seekForward() {
        mediaController?.seekForward()
    }

    fun seekBack() {
        mediaController?.seekBack()
    }

    fun seekTo(positionMillis: Long) {
        mediaController?.seekTo(positionMillis)
    }

    fun playSongAt(newPosition: Int) {
        mediaController?.let { controller ->
            // Also while a streamed song still loads: that is when one picks another.
            val index = position.getIndexForPosition(newPosition)
            if (index != C.INDEX_UNSET && index < controller.mediaItemCount) {
                controller.seekToDefaultPosition(index)
                if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
            }
        }
    }

    fun playMediaItem(mediaItem: MediaItem, shuffleMode: Boolean = false, queueName: String? = null) {
        onlineQueueBuildJob?.cancel()
        mediaController?.let { controller ->
            controller.shuffleModeEnabled = shuffleMode
            controller.setMediaItems(listOf(mediaItem).asQueue(queueName), true)
            controller.prepare()
            controller.play()
        }
    }

    fun playMediaId(mediaId: String, shuffleMode: Boolean = false, queueName: String? = null) {
        playMediaItem(
            mediaItem = MediaItem.Builder()
                .setMediaId(mediaId)
                .build(),
            shuffleMode = shuffleMode,
            queueName = queueName
        )
    }

    private var onlineQueueBuildJob: kotlinx.coroutines.Job? = null

    /**
     * Plays [first] now, and puts the songs [before] and [after] it around it as the queue gets there,
     * so that the whole list is queued with the tapped song playing. It is one job that the next play
     * request cancels (a quick second tap no longer mixes two lists).
     */
    fun playSpotifyList(
        first: OnlineQueueItem,
        before: List<com.mardous.booming.online.data.spotify.SpotifyTrack>,
        after: List<com.mardous.booming.online.data.spotify.SpotifyTrack>,
        queueName: String?
    ) {
        onlineQueueBuildJob?.cancel()
        val controller = mediaController ?: return
        repository.registerOnlineSong(first.song.data, first.song)
        if (!queueName.isNullOrEmpty()) recentQueues.start(queueName, first.song, before, after)
        controller.setMediaItems(listOf(first.mediaItem).asQueue(queueName), 0, C.TIME_UNSET)
        controller.playWhenReady = true
        controller.prepare()
        fillQueue(queueName, setOf(first.song.data), before, after)
    }

    /**
     * Looks up the songs around those that are in the queue, [ONLINE_BATCH] at a time and only when
     * the queue gets near them: every song is a search on YouTube, which takes a thousand of them at
     * once for a bot. Ends when the list, known by the [ids] of its songs, is no longer in the player.
     */
    private fun fillQueue(
        queueName: String?,
        ids: Set<String>,
        before: List<com.mardous.booming.online.data.spotify.SpotifyTrack>,
        after: List<com.mardous.booming.online.data.spotify.SpotifyTrack>
    ) {
        onlineQueueBuildJob?.cancel()
        if (before.isEmpty() && after.isEmpty()) return
        onlineQueueBuildJob = viewModelScope.launch {
            val listIds = ids.toMutableSet()
            var earlier = before
            var later = after
            var failures = 0
            // The two change one after the other: in between, the position is that of the old queue.
            val state = combine(queueFlow, positionFlow) { queue, position -> queue to position.current }
                .debounce(200.milliseconds)

            // The list is on its way to the player.
            withTimeoutOrNull(15_000) { queueFlow.first { queue -> queue.any { it.data in listIds } } } ?: return@launch
            while (earlier.isNotEmpty() || later.isNotEmpty()) {
                val (queue, current) = state.first { (queue, current) ->
                    queue.none { it.data in listIds } ||
                        (later.isNotEmpty() && queue.size - current <= ONLINE_BATCH) ||
                        (earlier.isNotEmpty() && current < ONLINE_BATCH / 2)
                }
                val controller = mediaController ?: return@launch
                if (queue.none { it.data in listIds }) return@launch

                val isAfter = later.isNotEmpty() && queue.size - current <= ONLINE_BATCH
                val chunk = if (isAfter) later.take(ONLINE_BATCH) else earlier.takeLast(ONLINE_BATCH)
                val items = withContext(IO) { chunk.resolveBatchForPlayback(ONLINE_BATCH) }
                // More likely no connection than twenty songs that do not exist. Those on the phone play
                // without it, and the others wait for it.
                val isOffline = chunk.any { it.localSongId == null } && items.none { it.song.isOnline }
                val waiting = if (isOffline) chunk.filter { it.localSongId == null } else emptyList()
                if (items.isEmpty()) {
                    if (!isOffline || failures == 3) return@launch
                    failures++
                    delay(10_000L * failures)
                    continue
                }
                if (!isOffline) failures = 0
                listIds += items.map { it.song.data }
                if (isAfter) later = waiting + later.drop(chunk.size)
                else earlier = earlier.dropLast(chunk.size) + waiting
                addOnlineItems(controller, items, if (isAfter) null else 0)
                if (!queueName.isNullOrEmpty()) recentQueues.saveRest(queueName, earlier, later)
                // Until the queue shows them, it would seem that more are needed.
                withTimeoutOrNull(2_000) {
                    queueFlow.first { shown -> items.all { item -> shown.any { it.data == item.song.data } } }
                }
            }
        }
    }

    /**
     * Goes on looking up the songs of the saved queue [name], if [queue] is that one. Any other list
     * of that name replaces it, with nothing left to come.
     */
    private fun continueFilling(name: String?, queue: List<Song>) {
        val saved = recentQueues.state.value.queues.firstOrNull { it.name == name } ?: return
        if (saved.isComplete) return
        val (online, local) = queue.partition { it.isOnline }
        val (savedOnline, savedLocal) = saved.songs.partition { it.uri != null }
        // Of the phone some may be gone since.
        if (queue.isNotEmpty() && online.mapTo(HashSet()) { it.data } == savedOnline.mapTo(HashSet()) { it.id } &&
            savedLocal.mapTo(HashSet()) { it.id }.containsAll(local.map { it.id.toString() })
        ) {
            fillQueue(saved.name, queue.mapTo(HashSet()) { it.data }, saved.before, saved.after)
        } else {
            recentQueues.saveRest(saved.name, emptyList(), emptyList())
        }
    }

    private suspend fun addOnlineItems(controller: MediaController, items: List<OnlineQueueItem>, index: Int?) {
        if (items.isEmpty()) return
        withContext(IO) {
            items.forEach { repository.registerOnlineSong(it.song.data, it.song) }
        }
        if (index == null) {
            controller.addMediaItems(items.map { it.mediaItem })
        } else {
            controller.addMediaItems(index.coerceIn(0, controller.mediaItemCount), items.map { it.mediaItem })
        }
    }

    fun playOnlineQueue(items: List<OnlineQueueItem>, queueName: String?) = viewModelScope.launch {
        onlineQueueBuildJob?.cancel()
        mediaController?.let { controller ->
            if (items.isNotEmpty()) {
                withContext(IO) {
                    items.forEach { repository.registerOnlineSong(it.song.data, it.song) }
                }
                controller.setMediaItems(items.map { it.mediaItem }.asQueue(queueName), 0, C.TIME_UNSET)
                controller.playWhenReady = true
                controller.prepare()
            }
        }
    }

    fun addOnlineQueue(items: List<OnlineQueueItem>) = viewModelScope.launch {
        mediaController?.let { controller ->
            if (items.isNotEmpty()) {
                withContext(IO) {
                    items.forEach { repository.registerOnlineSong(it.song.data, it.song) }
                }
                controller.addMediaItems(items.map { it.mediaItem })
            }
        }
    }

    fun playOnlineQueueNext(items: List<OnlineQueueItem>) = viewModelScope.launch {
        mediaController?.let { controller ->
            if (items.isNotEmpty()) {
                withContext(IO) {
                    items.forEach { repository.registerOnlineSong(it.song.data, it.song) }
                }
                val index = (controller.currentMediaItemIndex + 1)
                    .coerceAtMost(controller.mediaItemCount)
                controller.addMediaItems(index, items.map { it.mediaItem })
            }
        }
    }

    fun openQueue(
        queue: List<Song>,
        position: Int = 0,
        startPlaying: Boolean = true,
        shuffleMode: OpenShuffleMode = OpenShuffleMode.Remember,
        queueName: String? = null,
        positionMs: Long = C.TIME_UNSET
    ) = viewModelScope.launch {
        onlineQueueBuildJob?.cancel() // a new queue replaces any online list still filling in
        mediaController?.let { controller ->
            var shuffleModeEnabled = controller.shuffleModeEnabled
            if (!preferences.getBoolean(REMEMBER_SHUFFLE_MODE, true)) {
                shuffleModeEnabled = false
            }
            val mediaItems = withContext(IO) {
                queue.registerOnline()
                queue.toMediaItems()
            }
            val shuffleMode = when (shuffleMode) {
                OpenShuffleMode.On -> true
                OpenShuffleMode.Off -> false
                OpenShuffleMode.Remember -> shuffleModeEnabled
            }
            if (mediaItems.isNotEmpty()) {
                controller.shuffleModeEnabled = shuffleMode
                controller.setMediaItems(mediaItems.asQueue(queueName), position, positionMs)
                controller.playWhenReady = startPlaying
                controller.prepare()
                continueFilling(queueName, queue)
            }
        }
    }

    /** Streamed songs are not in the library; the service asks the repository for what is known of them. */
    private fun List<Song>.registerOnline() =
        forEach { if (it is UnindexedSong && it.isOnline) repository.registerOnlineSong(it.data, it) }

    /**
     * Plays the song at [position] of a recent queue. The song it was left at goes on where it stopped,
     * and a queue that is still in the player is not loaded again.
     */
    fun openRecentQueue(name: String, songs: List<Song>, position: Int) {
        val controller = mediaController ?: return
        val state = recentQueues.state.value
        if (state.active == name && controller.mediaItemCount == songs.size) {
            if (controller.currentMediaItemIndex != position) controller.seekToDefaultPosition(position)
            play()
            return
        }
        viewModelScope.launch {
            val saved = state.queues.firstOrNull { it.name == name }
            val isWhereItStopped = saved != null && recentQueues.songsOf(saved).second == position
            openQueue(
                queue = songs,
                position = position,
                queueName = name,
                positionMs = if (isWhereItStopped) saved.positionMs else C.TIME_UNSET
            )
        }
    }

    fun openAndShuffleQueue(queue: List<Song>, queueName: String? = null) = viewModelScope.launch {
        onlineQueueBuildJob?.cancel()
        mediaController?.let { controller ->
            val mediaItems = withContext(IO) {
                queue.registerOnline()
                queue.toMediaItems()
            }
            if (mediaItems.isNotEmpty()) {
                controller.shuffleModeEnabled = true
                controller.setMediaItems(mediaItems.asQueue(queueName), true)
                controller.prepare()
                controller.play()
                continueFilling(queueName, queue)
            }
        }
    }

    fun openShuffle(
        providers: List<SongProvider>,
        mode: GroupShuffleMode,
        sortMode: SongSortMode,
        queueName: String
    ) = liveData {
        onlineQueueBuildJob?.cancel()
        val mediaItems = withContext(IO) {
            shuffleManager.shuffleByProvider(providers, mode, sortMode).toMediaItems()
        }
        if (mediaItems.isNotEmpty()) {
            mediaController?.let { controller ->
                controller.shuffleModeEnabled = true
                val resultFuture = controller.sendCustomCommand(
                    SessionCommand(Playback.SET_UNSHUFFLED_ORDER, Bundle.EMPTY),
                    Bundle.EMPTY
                )
                val result = runCatching { resultFuture.await() }
                    .getOrDefault(SessionResult(SessionError.ERROR_UNKNOWN))
                if (result.resultCode == SessionResult.RESULT_SUCCESS) {
                    controller.setMediaItems(mediaItems.asQueue(queueName))
                    controller.prepare()
                    controller.play()
                }
            }
            emit(true)
        } else {
            emit(false)
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun openSpecialShuffle(songs: List<Song>, mode: SpecialShuffleMode, queueName: String) = viewModelScope.launch {
        onlineQueueBuildJob?.cancel()
        if (shuffleOperationState.value.isIdle) {
            _shuffleOperationState.value = ShuffleOperationState(mode, ShuffleOperationState.Status.InProgress)
            val mediaItems = withContext(IO) {
                shuffleManager.applySmartShuffle(songs, mode).toMediaItems()
            }
            if (mediaItems.isNotEmpty()) {
                mediaController?.let { controller ->
                    controller.shuffleModeEnabled = true
                    val resultFuture = controller.sendCustomCommand(
                        SessionCommand(Playback.SET_UNSHUFFLED_ORDER, Bundle.EMPTY),
                        Bundle.EMPTY
                    )
                    val result = runCatching { resultFuture.await() }
                        .getOrDefault(SessionResult(SessionError.ERROR_UNKNOWN))
                    if (result.resultCode == SessionResult.RESULT_SUCCESS) {
                        controller.setMediaItems(mediaItems.asQueue(queueName), true)
                        controller.prepare()
                        controller.play()
                    }
                }
            }
            _shuffleOperationState.value = ShuffleOperationState()
        }
    }

    fun openPlaylist(
        playlist: PlaylistEntity,
        startPlaying: Boolean = true,
        shuffleMode: OpenShuffleMode = OpenShuffleMode.Off
    ) = viewModelScope.launch {
        val songs = withContext(IO) {
            repository.playlistSongs(playlist.playListId).toSongs()
        }
        openQueue(songs, startPlaying = startPlaying, shuffleMode = shuffleMode, queueName = playlist.playlistName)
    }

    fun openSongs(
        position: Int,
        songs: List<Song>,
        behavior: SongClickBehavior,
        queueName: String? = null
    ) = viewModelScope.launch {
        when (behavior) {
            SongClickBehavior.PlayWholeList -> openQueue(songs, position, queueName = queueName)

            SongClickBehavior.PlayOnlyThisSong -> {
                val selectedSong = songs.getOrNull(position)
                if (selectedSong != null) {
                    openQueue(listOf(selectedSong))
                }
            }

            SongClickBehavior.QueueNext -> {
                val selectedSong = songs.getOrNull(position)
                if (selectedSong != null) {
                    queueNext(selectedSong)
                }
            }

            SongClickBehavior.EnqueueAtEnd -> {
                val selectedSong = songs.getOrNull(position)
                if (selectedSong != null) {
                    enqueue(selectedSong)
                }
            }
        }
    }

    fun queueNext(song: Song) {
        mediaController?.let { controller ->
            if (controller.currentTimeline.isEmpty) {
                openQueue(listOf(song), startPlaying = false)
            } else {
                var nextIndex = position.getIndexForPosition(position.next)
                if (nextIndex == C.INDEX_UNSET) {
                    nextIndex = controller.mediaItemCount
                }
                controller.addMediaItem(nextIndex, song.toMediaItem())
            }
        }
    }

    fun queueNext(songs: List<Song>) {
        mediaController?.let { controller ->
            if (controller.currentTimeline.isEmpty) {
                openQueue(songs, startPlaying = false)
            } else {
                var nextIndex = position.getIndexForPosition(position.next)
                if (nextIndex == C.INDEX_UNSET) {
                    nextIndex = controller.mediaItemCount
                }
                controller.addMediaItems(nextIndex, songs.toMediaItems())
            }
        }
    }

    fun enqueue(song: Song, toPosition: Int = -1) {
        mediaController?.let { controller ->
            if (controller.currentTimeline.isEmpty) {
                openQueue(listOf(song), startPlaying = false)
            } else {
                val toIndex = position.getIndexForPosition(toPosition)
                if (toPosition >= 0 && toIndex >= 0) {
                    controller.addMediaItem(toIndex, song.toMediaItem())
                } else {
                    controller.addMediaItem(song.toMediaItem())
                }
            }
        }
    }

    fun enqueue(songs: List<Song>) {
        mediaController?.let { controller ->
            if (controller.currentTimeline.isEmpty) {
                openQueue(songs, startPlaying = false)
            } else {
                controller.addMediaItems(songs.toMediaItems())
            }
        }
    }

    fun clearQueue(behavior: QueueClearingBehavior = Preferences.clearQueueAction) {
        onlineQueueBuildJob?.cancel()
        recentQueues.state.value.active?.let { name ->
            if (behavior == QueueClearingBehavior.RemoveAllSongs) recentQueues.remove(name)
            else recentQueues.saveRest(name, emptyList(), emptyList())
        }
        when (behavior) {
            QueueClearingBehavior.RemoveAllSongs -> {
                mediaController?.clearMediaItems()
            }

            QueueClearingBehavior.RemoveAllSongsExceptCurrentlyPlaying -> {
                mediaController?.let { controller ->
                    if (controller.mediaItemCount > 1) {
                        val currentItem = controller.currentMediaItemIndex
                        if (currentItem == C.INDEX_UNSET) return
                        if (currentItem == 0) {
                            controller.removeMediaItems(1, controller.mediaItemCount)
                        } else {
                            controller.removeMediaItems(0, currentItem)
                            if (controller.mediaItemCount > 1) {
                                controller.removeMediaItems(1, controller.mediaItemCount)
                            }
                        }
                    }
                }
            }
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun stopAt(stopPosition: Int) = viewModelScope.launch {
        mediaController?.let { controller ->
            if (stopPosition >= 0 && stopPosition < controller.mediaItemCount) {
                val stopIndex = position.getIndexForPosition(stopPosition)
                val mediaItem = controller.getMediaItemAt(stopIndex)
                val resultFuture = controller.sendCustomCommand(
                    SessionCommand(
                        Playback.SET_STOP_POSITION,
                        Bundle().apply {
                            putInt("index", stopIndex)
                        }
                    ),
                    Bundle.EMPTY
                )
                val result = runCatching { resultFuture.await() }
                    .getOrDefault(SessionResult(SessionError.ERROR_UNKNOWN))
                if (result.resultCode == SessionResult.RESULT_SUCCESS) {
                    val canceled = result.extras.getBoolean("canceled", false)
                    _stopAfterPosition.send(mediaItem.mediaMetadata.title?.toString() to canceled)
                } else {
                    _stopAfterPosition.send(null to false)
                }
            }
        }
    }

    fun moveSong(fromPosition: Int, toPosition: Int) {
        mediaController?.moveMediaItem(
            position.getIndexForPosition(fromPosition),
            position.getIndexForPosition(toPosition)
        )
    }

    fun moveToNextPosition(fromPosition: Int) {
        moveSong(fromPosition, position.next)
    }

    fun removePosition(positionToRemove: Int) {
        mediaController?.removeMediaItem(position.getIndexForPosition(positionToRemove))
    }

    fun restorePlayback() = viewModelScope.launch {
        mediaController?.let { controller ->
            if (!controller.playWhenReady) {
                val resultFuture = controller.sendCustomCommand(
                    SessionCommand(Playback.RESTORE_PLAYBACK, Bundle.EMPTY),
                    Bundle.EMPTY
                )
                val result = runCatching { resultFuture.await() }
                    .getOrDefault(SessionResult(SessionError.ERROR_UNKNOWN))
                if (result.resultCode == SessionResult.RESULT_SUCCESS) {
                    controller.playWhenReady = true
                }
            }
        }
    }

    private var schemeJob: kotlinx.coroutines.Job? = null
    private var schemeSource: Any? = null

    fun generatePlayerScheme(
        context: Context,
        mode: PlayerColorScheme.Mode,
        color: PaletteColor
    ) {
        // A song is heard of twice, from memory and from its cover. The second time is nothing new,
        // and would only start the animation of the colors again.
        val source = listOf(color, mode, context.isNightMode, context.systemContrast, Preferences.followPlayerColor)
        if (source == schemeSource) return
        schemeSource = source
        schemeJob?.cancel()
        schemeJob = viewModelScope.launch(Dispatchers.Default) { createPlayerScheme(context, mode, color) }
    }

    private suspend fun createPlayerScheme(context: Context, mode: PlayerColorScheme.Mode, color: PaletteColor) {
        _paletteColor.value = color
        val currentScheme = colorScheme.mode.takeIf { it == PlayerColorSchemeMode.AppTheme }
        if (currentScheme == mode &&
            !colorScheme.appThemeToken.isStale(
                context,
                color.primaryColor,
                com.mardous.booming.util.Preferences.followPlayerColor
            )
        ) {
            return
        }

        val result = runCatching {
            PlayerColorScheme.autoColorScheme(context, color, mode)
        }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (result.isSuccess) {
            _colorScheme.value = result.getOrThrow()
        } else if (result.isFailure) {
            Log.e(TAG, "Failed to load color scheme", result.exceptionOrNull())
        }
    }

    companion object {
        private const val TAG = "PlayerViewModel"

        /** How many streamed songs are looked up at once, and kept ready ahead of the one that plays. */
        private const val ONLINE_BATCH = 20
    }
}
