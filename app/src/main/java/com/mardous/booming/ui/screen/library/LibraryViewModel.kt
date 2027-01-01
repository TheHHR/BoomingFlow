/*
 * Copyright (c) 2024 Christians Martínez Alvarado
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.mardous.booming.ui.screen.library

import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.animation.doOnEnd
import androidx.core.net.toUri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.liveData
import androidx.lifecycle.viewModelScope
import com.mardous.booming.coil.CustomPlaylistImageManager
import com.mardous.booming.core.model.LibraryMargin
import com.mardous.booming.core.model.filesystem.FileSystemItem
import com.mardous.booming.core.model.filesystem.FileSystemQuery
import com.mardous.booming.core.playlist.PlaylistSyncRules
import com.mardous.booming.data.SongProvider
import com.mardous.booming.data.local.room.InclExclDao
import com.mardous.booming.data.local.room.InclExclEntity
import com.mardous.booming.data.local.room.PlaylistEntity
import com.mardous.booming.data.local.room.PlaylistWithSongs
import com.mardous.booming.data.local.room.SongEntity
import com.mardous.booming.data.mapper.toSongEntity
import com.mardous.booming.data.mapper.toSongsEntity
import com.mardous.booming.data.model.Album
import com.mardous.booming.data.model.Artist
import com.mardous.booming.data.model.ContentType
import com.mardous.booming.data.model.Folder
import com.mardous.booming.data.model.Genre
import com.mardous.booming.data.model.Playlist
import com.mardous.booming.data.model.ReleaseYear
import com.mardous.booming.data.model.Song
import com.mardous.booming.data.model.network.LoginParams
import com.mardous.booming.data.model.network.ScrobblingService
import com.mardous.booming.data.repository.Repository
import com.mardous.booming.extensions.files.getCanonicalPathSafe
import com.mardous.booming.extensions.media.indexOfSong
import com.mardous.booming.ui.dialogs.playlists.AddToPlaylistUiState
import com.mardous.booming.util.Preferences
import com.mardous.booming.util.StorageUtil
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

class LibraryViewModel(
    private val repository: Repository,
    private val inclExclDao: InclExclDao,
    private val customPlaylistImageManager: CustomPlaylistImageManager,
    private val songDownloader: com.mardous.booming.online.download.SongDownloader
) : ViewModel() {

    init {
        viewModelScope.launch(IO) {
            initializeBlacklist()
            deleteMissingContent()
            // When the first screen is there, and before an artist is opened.
            delay(2_000)
            repository.prepareArtists()
        }
    }

    private val _addToPlaylistUiState = MutableStateFlow<AddToPlaylistUiState?>(null)
    val addToPlaylistUiState = _addToPlaylistUiState.asStateFlow()

    private val songs = MutableLiveData<List<Song>>()
    private val albums = MutableLiveData<List<Album>>()
    private val artists = MutableLiveData<List<Artist>>()
    private val playlists = MutableLiveData<List<PlaylistWithSongs>>()
    private val genres = MutableLiveData<List<Genre>>()
    private val years = MutableLiveData<List<ReleaseYear>>()
    private val fileSystem = MutableLiveData<FileSystemQuery>()
    private val fabMargin = MutableLiveData(LibraryMargin(0))
    private val miniPlayerMargin = MutableLiveData(LibraryMargin(0))
    private val songHistory = MutableLiveData<List<Song>>()

    fun getSongs(): LiveData<List<Song>> = songs
    fun getAlbums(): LiveData<List<Album>> = albums
    fun getArtists(): LiveData<List<Artist>> = artists
    fun getPlaylists(): LiveData<List<PlaylistWithSongs>> = playlists
    fun getGenres(): LiveData<List<Genre>> = genres
    fun getYears(): LiveData<List<ReleaseYear>> = years
    fun getFileSystem(): LiveData<FileSystemQuery> = fileSystem
    fun getFabMargin(): LiveData<LibraryMargin> = fabMargin
    fun getMiniPlayerMargin(): LiveData<LibraryMargin> = miniPlayerMargin

    private fun createValueAnimator(oldValue: Int, newValue: Int, setter: (Int) -> Unit): Animator {
        return ValueAnimator.ofInt(oldValue, newValue).apply {
            addUpdateListener { setter(it.animatedValue as Int) }
            doOnEnd { setter(newValue) }
            start()
        }
    }

    fun setLibraryMargins(fabBottomMargin: LibraryMargin, bottomSheetMargin: LibraryMargin) {
        val fabAnimator = createValueAnimator(
            oldValue = fabMargin.value!!.margin,
            newValue = fabBottomMargin.margin
        ) {
            fabMargin.postValue(fabBottomMargin.copy(margin = it))
        }
        val miniPlayerAnimator = createValueAnimator(
            oldValue = miniPlayerMargin.value!!.margin,
            newValue = bottomSheetMargin.margin
        ) {
            miniPlayerMargin.postValue(bottomSheetMargin.copy(margin = it))
        }
        val animatorSet = AnimatorSet()
        animatorSet.playTogether(fabAnimator, miniPlayerAnimator)
        animatorSet.start()
    }

    suspend fun albumById(id: Long) = repository.albumById(id)
    fun artistById(id: Long) = repository.artistById(id)
    suspend fun devicePlaylistById(id: Long) = repository.devicePlaylist(id)
    fun genreBySong(song: Song): LiveData<Genre> = liveData(IO) {
        emit(repository.genreBySong(song))
    }

    fun allSongs() = liveData(IO) {
        emit(repository.allSongs())
    }

    fun forceReload(reloadType: ReloadType) = viewModelScope.launch(IO) {
        when (reloadType) {
            ReloadType.Songs -> fetchSongs()
            ReloadType.Albums -> fetchAlbums()
            ReloadType.Artists -> fetchArtists()
            ReloadType.Playlists -> fetchPlaylists()
            ReloadType.Genres -> fetchGenres()
            ReloadType.Folders -> fetchFolders()
            ReloadType.Years -> fetchYears()
        }
    }

    private suspend fun fetchSongs() {
        songs.postValue(repository.allSongs())
    }

    private suspend fun fetchAlbums() {
        albums.postValue(repository.allAlbums())
    }

    private suspend fun fetchArtists() {
        if (Preferences.onlyAlbumArtists) {
            artists.postValue(repository.allAlbumArtists())
        } else {
            artists.postValue(repository.allArtists())
        }
    }

    private suspend fun fetchPlaylists() {
        // Post the stored state first: local playlists must appear as
        // fast as the remote shelf (which reads a disk cache), not after
        // the sync pass — that scans the whole library when any playlist
        // carries rules.
        playlists.postValue(repository.playlistsWithSongs(true))
        // Then re-evaluate synced playlists and re-post so rule-driven
        // additions/removals are visible. The cheap probe inside makes
        // this a no-op for users with no synced playlists.
        // The tab reloads on every resume; the rule pass scans the whole library, so it runs
        // at most once a minute.
        // shortcut: time-based throttle, upgrade to a MediaStore-change trigger if a minute's lag shows.
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastPlaylistSyncMs != 0L && now - lastPlaylistSyncMs < PLAYLIST_SYNC_INTERVAL_MS) return
        lastPlaylistSyncMs = now
        val synced = runCatching { repository.syncAllPlaylists() }.getOrDefault(0)
        if (synced > 0) {
            playlists.postValue(repository.playlistsWithSongs(true))
        }
    }

    private var lastPlaylistSyncMs = 0L
    private val PLAYLIST_SYNC_INTERVAL_MS = 60_000L

    fun savePlaylistOrder(orderedPlaylists: List<PlaylistWithSongs>) = viewModelScope.launch(IO) {
        // Persist only — the UI already reflects the dragged order, and
        // re-posting the list here would flash a full rebind after
        // every drag.
        repository.savePlaylistOrder(orderedPlaylists.map { it.playlistEntity })
    }

    private suspend fun fetchGenres() {
        genres.postValue(repository.allGenres())
    }

    private suspend fun fetchYears() {
        years.postValue(repository.allYears())
    }

    private fun fetchFolders() {
        navigateToPath()
    }

    private suspend fun filesToSongs(
        files: List<FileSystemItem>,
        includeFolders: Boolean,
        deepListing: Boolean
    ): List<Song> {
        return buildList {
            if (includeFolders) {
                val songs = files.filterIsInstance<Folder>().flatMap {
                    if (deepListing) {
                        repository.songsByFolder(it.filePath, true)
                    } else {
                        it.songs
                    }
                }
                addAll(songs)
            }
            addAll(files.filterIsInstance<Song>())
        }
    }

    /** The songs of [folder]; of its own only in the flat view, where the folders in it stand beside it. */
    suspend fun songsIn(folder: Folder): List<Song> = withContext(IO) {
        repository.songsByFolder(folder.filePath, Preferences.hierarchyFolderView)
    }

    fun navigateToPath(
        navigateToPath: String? = null,
        hierarchyView: Boolean = Preferences.hierarchyFolderView
    ) = viewModelScope.launch(IO) {
        if (hierarchyView) {
            val path = if (navigateToPath.isNullOrEmpty()) {
                fileSystem.value?.path ?: Preferences.startDirectory.getCanonicalPathSafe()
            } else {
                navigateToPath
            }
            fileSystem.postValue(repository.filesInPath(path))
        } else {
            fileSystem.postValue(repository.allFolders())
        }
    }

    fun scanPaths(context: Context, paths: Array<String>): LiveData<Int> = liveData(IO) {
        val scanResult = runCatching {
            suspendCancellableCoroutine { continuation ->
                var progress = 0
                val total = paths.size

                MediaScannerConnection.scanFile(context, paths, null) { _, _ ->
                    progress++
                    if (progress == total && continuation.isActive) {
                        continuation.resume(total)
                    }
                }
            }
        }
        emit(scanResult.getOrElse { 0 })
    }

    fun scanAllPaths(context: Context): LiveData<Int> {
        // We attempt to retrieve all storage roots using our StorageManager-based utility.
        // If that fails for some reason, we fall back to Environment.getExternalStorageDirectory()
        // to scan at least the device's primary storage root.
        val storageRoots = StorageUtil.refreshStorageVolumes()
                .map { it.filePath }
                .plus(Environment.getExternalStorageDirectory().path)
                .distinct()
                .toTypedArray()

        return scanPaths(context, storageRoots)
    }

    fun blacklistPath(file: File) = viewModelScope.launch(IO) {
        inclExclDao.insertPath(InclExclEntity(file.getCanonicalPathSafe(), InclExclDao.BLACKLIST))
        forceReload(ReloadType.Folders)
    }

    fun listSongsFromFiles(
        song: Song,
        files: List<FileSystemItem>?
    ) = liveData(IO) {
        if (!files.isNullOrEmpty()) {
            val currentFolder = fileSystem.value
            val songs = if (currentFolder != null) {
                filesToSongs(files, includeFolders = false, deepListing = false)
            } else {
                emptyList()
            }
            val startPos = songs.indexOfSong(song.id).coerceAtLeast(0)
            emit(songs to startPos)
        }
    }

    fun songs(providers: List<Any>): LiveData<List<Song>> = liveData(IO) {
        val songs = providers.filterIsInstance<SongProvider>()
            .flatMap { it.songs }
        emit(songs)
    }

    fun songs(
        files: List<FileSystemItem>,
        includeFolders: Boolean,
        deepListing: Boolean
    ): LiveData<List<Song>> = liveData(IO) {
        val songs = filesToSongs(files, includeFolders, deepListing)
        emit(songs)
    }

    fun artists(type: ContentType): LiveData<List<Artist>> = liveData(IO) {
        when (type) {
            ContentType.TopArtists -> emit(repository.topArtists())
            ContentType.RecentArtists -> emit(repository.recentArtists())
            else -> emit(arrayListOf())
        }
    }

    fun albums(type: ContentType): LiveData<List<Album>> = liveData(IO) {
        when (type) {
            ContentType.TopAlbums -> emit(repository.topAlbums())
            ContentType.RecentAlbums -> emit(repository.recentAlbums())
            else -> emit(arrayListOf())
        }
    }

    fun clearHistory() {
        viewModelScope.launch(IO) {
            repository.clearSongHistory()
        }
        songHistory.value = emptyList()
    }


    fun lastAddedSongs(): LiveData<List<Song>> = liveData(IO) {
        emit(repository.recentSongs())
    }

    fun favoriteSongsFlow() = repository.favoriteSongsFlow()

    fun playCountSongsFlow() = repository.playCountSongsFlow()

    fun historySongsFlow() = repository.historySongsFlow()

    fun notRecentlyPlayedSongs(): LiveData<List<Song>> = liveData(IO) {
        emit(repository.notRecentlyPlayedSongs())
    }

    fun prepareToAddToPlaylist(searchQuery: String? = null) = viewModelScope.launch(IO) {
        _addToPlaylistUiState.update { it ?: AddToPlaylistUiState.Loading }

        // Synced playlists own their content and are not selectable
        // targets — filter them out so the picker lists only real
        // candidates (the empty/search states see the same set).
        val playlists = (if (searchQuery.isNullOrBlank()) {
            repository.playlistsWithSongs()
        } else {
            repository.searchPlaylists(searchQuery)
        }).filterNot { it.playlistEntity.isSynced }

        _addToPlaylistUiState.value = if (playlists.isEmpty()) {
            AddToPlaylistUiState.Empty(searchQuery)
        } else {
            AddToPlaylistUiState.Ready(playlists)
        }
    }

    fun addToPlaylists(
        playlistsIds: List<Long>,
        songs: List<Song>
    ) = viewModelScope.launch(IO) {
        val state = addToPlaylistUiState.value ?: return@launch
        if (state is AddToPlaylistUiState.Ready && state.playlists.isNotEmpty()) {
            _addToPlaylistUiState.value = state.copy(isLoading = true)

            // Online songs are downloaded first and added to the playlists
            // as their real local-library twins (the downloader defers the
            // addition until the file exists).
            val onlineSongs = songs.filter { it.data.startsWith("yt:") }
            if (onlineSongs.isNotEmpty()) {
                songDownloader.addSongsToPlaylists(onlineSongs, playlistsIds)
            }

            val localSongs = songs.filterNot { it.data.startsWith("yt:") }
            if (localSongs.isEmpty()) {
                _addToPlaylistUiState.value = AddToPlaylistUiState.Completed(true)
                forceReload(ReloadType.Playlists)
                return@launch
            }

            var success = true
            // Synced playlists own their content; the UI disables them, and
            // this guard covers any path that still reaches this point.
            val playlists = state.playlists.filter {
                playlistsIds.contains(it.playlistEntity.playListId) && !it.playlistEntity.isSynced
            }
            for (playlist in playlists) {
                val checkedSongs = localSongs.filterNot {
                    repository.checkSongExistInPlaylist(playlist.playlistEntity, it)
                }
                val result = runCatching {
                    insertSongs(
                        songs = checkedSongs.map {
                            it.toSongEntity(playListId = playlist.playlistEntity.playListId)
                        }
                    )
                }
                success = success && result.isSuccess
            }

            _addToPlaylistUiState.value = AddToPlaylistUiState.Completed(success)
            forceReload(ReloadType.Playlists)
        }
    }

    fun finishAddingToPlaylists() {
        _addToPlaylistUiState.value = null
    }

    fun updatePlaylist(
        playlist: PlaylistEntity,
        newName: String,
        newImageUri: String?,
        newDescription: String?,
        syncRules: PlaylistSyncRules? = null
    ) = viewModelScope.launch(IO) {
        var imageUri = playlist.customCoverUri
        if (newImageUri != imageUri) {
            if (!imageUri.isNullOrEmpty()) {
                customPlaylistImageManager.deleteImage(imageUri.toUri())
            }
            imageUri = customPlaylistImageManager.createPlaylistImage(newImageUri)?.toString()
        }
        val rulesJson = syncRules?.takeIf { it.isValid() }?.serialize()
        val updated = playlist.copy(
            playlistName = newName,
            customCoverUri = imageUri,
            description = newDescription,
            syncRules = rulesJson
        )
        repository.updatePlaylist(updated)
        // A rules change takes effect immediately: the next sync pass
        // fills or prunes the playlist to match the new rules.
        if (updated.isSynced) {
            runCatching { repository.syncPlaylist(updated.playListId) }
        }
    }

    fun deleteSongsInPlaylist(songs: List<SongEntity>) = viewModelScope.launch(IO) {
        repository.deleteSongsInPlaylist(songs)
        forceReload(ReloadType.Playlists)
    }

    fun deletePlaylists(playlists: List<PlaylistEntity>) = viewModelScope.launch(IO) {
        for (playlist in playlists) {
            playlist.customCoverUri?.let {
                customPlaylistImageManager.deleteImage(it.toUri())
            }
        }
        repository.deletePlaylists(playlists)
        forceReload(ReloadType.Playlists)
    }

    fun createCustomPlaylist(
        playlistName: String,
        customCoverUri: String? = null,
        description: String? = null,
        songs: List<Song> = emptyList(),
        syncRules: PlaylistSyncRules? = null
    ): LiveData<AddToPlaylistResult> = liveData(IO) {
        emit(AddToPlaylistResult(playlistName, isWorking = true))

        val playlists = checkPlaylistExists(playlistName)
        if (playlists.isEmpty()) {
            val playlistImageUri = customPlaylistImageManager.createPlaylistImage(customCoverUri)
            // The Favorites playlist never syncs: drop rules if the user
            // creates a playlist named exactly like it.
            val isFavoritesName = playlistName.equals(
                repository.checkFavoritePlaylist()?.playlistName, ignoreCase = true
            )
            val rulesJson = if (isFavoritesName) {
                null
            } else {
                syncRules?.takeIf { it.isValid() }?.serialize()
            }
            val playlistEntity = PlaylistEntity(
                playlistName = playlistName,
                customCoverUri = playlistImageUri?.toString(),
                description = description,
                syncRules = rulesJson
            )
            val playlistId: Long = createPlaylist(playlistEntity)
            if (playlistId != -1L && rulesJson != null) {
                // First sync fills the playlist immediately.
                runCatching { repository.syncPlaylist(playlistId) }
            }
            if (songs.isNotEmpty() && rulesJson == null) {
                // Online songs must be added as their local-library twins
                // (downloaded first when needed) — inserting the remote
                // objects directly produces unplayable fake-id rows.
                val onlineSongs = songs.filter { it.data.startsWith("yt:") }
                val localSongs = songs.filterNot { it.data.startsWith("yt:") }
                if (localSongs.isNotEmpty()) {
                    insertSongs(localSongs.map { it.toSongEntity(playlistId) })
                }
                if (onlineSongs.isNotEmpty() && playlistId != -1L) {
                    songDownloader.addSongsToPlaylists(onlineSongs, listOf(playlistId))
                }
            }
            val playlistCreated = (playlistId != -1L)
            val isFavoritePlaylist = repository.checkFavoritePlaylist()?.playListId == playlistId
            emit(
                AddToPlaylistResult(
                    playlistName,
                    playlistCreated = playlistCreated,
                    isFavoritePlaylist = isFavoritePlaylist,
                    insertedSongs = songs.size
                )
            )
        } else {
            // Playlist already exists
            emit(AddToPlaylistResult(playlistName, playlistCreated = false))
        }
        forceReload(ReloadType.Playlists)
    }

    fun favoritePlaylist(): LiveData<PlaylistEntity> = liveData(IO) {
        emit(repository.favoritePlaylist())
    }

    fun isSongFavorite(song: Song): LiveData<Boolean> = liveData(IO) {
        if (song.data.startsWith("yt:")) {
            val key = song.data.removePrefix("yt:")
            val uri = com.mardous.booming.online.download.DownloadRegistry.get(key)
                ?: com.mardous.booming.online.download.DownloadRegistry.get("sp:$key")
            val real = uri?.let { repository.songsByUri(android.net.Uri.parse(it)).firstOrNull() }
            if (real != null && real != Song.emptySong) {
                emit(repository.isSongFavorite(real.id))
            } else {
                emit(repository.isSongFavorite(song.id))
            }
        } else {
            emit(repository.isSongFavorite(song.id))
        }
    }

    suspend fun insertSongs(songs: List<SongEntity>) = repository.insertSongsInPlaylist(songs)

    private suspend fun checkPlaylistExists(playlistName: String): List<PlaylistEntity> =
        repository.checkPlaylistExists(playlistName)

    private suspend fun createPlaylist(playlistEntity: PlaylistEntity): Long =
        repository.createPlaylist(playlistEntity)

    private suspend fun deleteMissingContent() {
        repository.deleteMissingContent()
    }

    fun getDevicePlaylists(): LiveData<List<ImportablePlaylistResult>> = liveData(IO) {
        val devicePlaylists = repository.devicePlaylists()
        val importablePlaylists = devicePlaylists.map {
            ImportablePlaylistResult(it.name, it.getSongs())
        }.filter {
            it.songs.isNotEmpty()
        }
        emit(importablePlaylists)
    }

    fun importPlaylist(context: Context, playlist: ImportablePlaylistResult): LiveData<ImportResult> = liveData(IO) {
        var count = 1
        var playlistName = playlist.playlistName
        while (repository.checkPlaylistExists(playlistName).isNotEmpty() && count <= 100) {
            playlistName = "${playlist.playlistName} $count"
            count++
        }
        if (repository.checkPlaylistExists(playlistName).isEmpty()) {
            val id = repository.createPlaylist(PlaylistEntity(playlistName = playlistName))
            if (id != -1L) {
                repository.insertSongsInPlaylist(playlist.songs.toSongsEntity(id))
                emit(ImportResult.success(context, playlist))
                forceReload(ReloadType.Playlists)
            } else {
                emit(ImportResult.error(context, playlist))
            }
        } else {
            emit(ImportResult.error(context, playlist))
        }
    }

    fun deleteSongs(songs: List<Song>) = viewModelScope.launch(IO) {
        repository.deleteSongs(songs)
    }

    private suspend fun initializeBlacklist() {
        if (!Preferences.initializedBlacklist) {
            repository.initializeBlacklist()
            Preferences.initializedBlacklist = true
        }
    }

    fun getLoginState(service: ScrobblingService) = repository.getLoginState(service)

    fun logInToService(service: ScrobblingService, params: LoginParams) = viewModelScope.launch(IO) {
        repository.loginToService(service, params)
    }

    fun logoutFromService(service: ScrobblingService) = viewModelScope.launch(IO) {
        repository.logoutFromService(service)
    }

    @Suppress("DEPRECATION")
    fun handleIntent(intent: Intent): LiveData<HandleIntentResult> = liveData(IO) {
        val result = HandleIntentResult(handled = true)
        val uri = intent.data
        if (uri == null || uri.scheme == "glance-action") {
            emit(result.copy(handled = false))
        } else try {
            if (uri.toString().isNotEmpty()) {
                val songs = repository.songsByUri(uri)
                emit(result.copy(songs = songs, failed = songs.isEmpty()))
            } else {
                when (intent.type) {
                    MediaStore.Audio.Playlists.CONTENT_TYPE -> {
                        val id = parseIdFromIntent(intent, "playlistId", "playlist")
                        if (id >= 0) {
                            val position = intent.getIntExtra("position", 0)
                            val playlist = devicePlaylistById(id)
                            if (playlist != Playlist.EmptyPlaylist) {
                                emit(result.copy(songs = playlist.getSongs(), position = position))
                            } else {
                                emit(result)
                            }
                        }
                    }

                    MediaStore.Audio.Albums.CONTENT_TYPE -> {
                        val id = parseIdFromIntent(intent, "albumId", "album")
                        if (id >= 0) {
                            val position = intent.getIntExtra("position", 0)
                            emit(result.copy(songs = albumById(id).songs, position = position))
                        }
                    }

                    MediaStore.Audio.Artists.CONTENT_TYPE -> {
                        val id = parseIdFromIntent(intent, "artistId", "artist")
                        if (id >= 0) {
                            val position = intent.getIntExtra("position", 0)
                            emit(result.copy(songs = artistById(id).songs, position = position))
                        }
                    }

                    else -> emit(result.copy(handled = false))
                }
            }
        } catch (e: Exception) {
            Log.e("LibraryViewModel", "handleIntent() failed; intent=$intent", e)
        }
    }

    private fun parseIdFromIntent(intent: Intent, longKey: String, stringKey: String): Long {
        var id = intent.getLongExtra(longKey, -1)
        if (id < 0) {
            id = intent.getStringExtra(stringKey)?.toLongOrNull() ?: -1
        }
        return id
    }
}

enum class ReloadType {
    Songs,
    Albums,
    Artists,
    Playlists,
    Genres,
    Folders,
    Years
}
