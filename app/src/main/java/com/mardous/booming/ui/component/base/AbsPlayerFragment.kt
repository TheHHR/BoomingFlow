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

package com.mardous.booming.ui.component.base

import coil3.transition.CrossfadeDrawable
import coil3.request.placeholder
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import com.mardous.booming.ui.component.compose.decoration.loadBlurredCover
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.AnimatedVectorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.CallSuper
import androidx.annotation.LayoutRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.os.postDelayed
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.Modifier
import androidx.fragment.app.Fragment
import androidx.navigation.findNavController
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.load
import coil3.request.crossfade
import coil3.request.transformations
import coil3.size.Precision
import coil3.size.Scale
import com.commit451.coiltransformations.BlurTransformation
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.button.MaterialButton
import com.mardous.booming.MainActivity
import com.mardous.booming.R
import com.mardous.booming.core.MediaEventBus
import com.mardous.booming.core.model.MediaEvent
import com.mardous.booming.core.model.PaletteColor
import com.mardous.booming.core.model.action.NowPlayingAction
import com.mardous.booming.core.model.player.PlayerColorScheme
import com.mardous.booming.core.model.player.PlayerColorSchemeMode
import com.mardous.booming.core.model.player.PlayerTintTarget
import com.mardous.booming.data.local.EditTarget
import com.mardous.booming.data.model.Genre
import com.mardous.booming.data.model.Song
import com.mardous.booming.extensions.currentFragment
import com.mardous.booming.extensions.launchAndRepeatWithViewLifecycle
import com.mardous.booming.ui.component.compose.decoration.SpatialBackdrop
import com.mardous.booming.extensions.media.albumArtistName
import com.mardous.booming.extensions.media.displayArtistName
import com.mardous.booming.extensions.media.gotoArtistNames
import com.mardous.booming.extensions.media.isArtistNameUnknown
import com.mardous.booming.extensions.navigation.albumDetailArgs
import com.mardous.booming.extensions.navigation.artistDetailArgs
import com.mardous.booming.extensions.navigation.findActivityNavController
import com.mardous.booming.extensions.navigation.genreDetailArgs
import com.mardous.booming.extensions.resources.animateBackgroundColor
import com.mardous.booming.extensions.resources.animateTintColor
import com.mardous.booming.extensions.resources.inflateMenu
import com.mardous.booming.extensions.resources.setMarquee
import com.mardous.booming.extensions.utilities.buildInfoString
import com.mardous.booming.extensions.whichFragment
import com.mardous.booming.ui.component.menu.newPopupMenu
import com.mardous.booming.ui.component.menu.onSongMenu
import com.mardous.booming.ui.component.views.QueueGestureLayout
import com.mardous.booming.ui.dialogs.WebSearchDialog
import com.mardous.booming.ui.dialogs.artists.GoToMenuDialog
import com.mardous.booming.ui.dialogs.playlists.AddToPlaylistDialog
import com.mardous.booming.ui.dialogs.songs.DeleteSongsDialog
import com.mardous.booming.ui.screen.equalizer.EqualizerFragment
import com.mardous.booming.ui.screen.equalizer.EqualizerFragmentArgs
import com.mardous.booming.ui.screen.library.LibraryViewModel
import com.mardous.booming.ui.screen.lyrics.LyricsEditorFragmentArgs
import com.mardous.booming.ui.screen.player.PlayerGesturesController
import com.mardous.booming.ui.screen.player.PlayerGesturesController.GestureType
import com.mardous.booming.ui.screen.player.PlayerViewModel
import com.mardous.booming.ui.screen.player.cover.CoverPagerFragment
import com.mardous.booming.ui.screen.tageditor.SongTagEditorActivity
import com.mardous.booming.util.NOW_PLAYING_EXTRA_INFO
import com.mardous.booming.util.Preferences
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.activityViewModel

/**
 * @author Christians M. A. (mardous)
 */
abstract class AbsPlayerFragment(@LayoutRes layoutRes: Int) : Fragment(layoutRes),
    Toolbar.OnMenuItemClickListener,
    PlayerGesturesController.Listener,
    CoverPagerFragment.Callbacks {

    val playerViewModel: PlayerViewModel by activityViewModel()
    val libraryViewModel: LibraryViewModel by activityViewModel()

    /**
     * Opens the Go To menu for a song. Public so both the player
     * fragments and their child controls fragments can trigger it
     * from the title block in every style.
     */
    fun showPlayerGoToMenu(song: Song) {
        if (song.id == Song.emptySong.id) return
        val names = song.gotoArtistNames()
        GoToMenuDialog(
            artistNames = names,
            showAlbumRow = song.albumName.isNotBlank(),
            showGenreRow = true,
            onArtistSelected = { chosen ->
                goToDestination(
                    requireActivity(),
                    R.id.nav_artist_detail,
                    artistDetailArgs(-1, chosen),
                    removeTransition = true,
                    singleTop = false
                )
            },
            onAlbumSelected = {
                goToAlbum(requireActivity(), song)
            },
            onGenreSelected = {
                libraryViewModel.genreBySong(song).observe(viewLifecycleOwner) { genre ->
                    goToGenre(requireActivity(), genre)
                }
            }
        ).show(childFragmentManager, "GO_TO_MENU")
    }

    /** Non-empty current track, or null while nothing / an empty song is loaded. */
    fun currentSongOrNull(): Song? =
        playerViewModel.currentSong.takeIf { it.id != Song.emptySong.id }

    protected val mediaEventBus: MediaEventBus by inject()

    private var coverFragment: CoverPagerFragment? = null

    /** The cover pager (album art + cover lyrics overlay) for style fragments. */
    protected val coverPagerFragment: CoverPagerFragment?
        get() = coverFragment

    protected abstract val colorSchemeMode: PlayerColorSchemeMode
    protected abstract val playerControlsFragment: AbsPlayerControlsFragment

    protected open val playerToolbar: Toolbar?
        get() = null

    protected open val blurView: ImageView?
        get() = null

    /**
     * Optional slot for the Spatial fluid background. When the active
     * scheme carries [PlayerColorScheme.SpatialToken], this ComposeView
     * shows the animated shader; the palette colors come from the song's
     * extracted swatches.
     */
    protected open val spatialBackgroundView: ComposeView?
        get() = null

    private var spatialPaletteColor: PaletteColor? = null

    /**
     * Compose-state holder for the Spatial fluid background. The
     * ComposeView composition is created ONCE and only mutated on song and
     * scheme changes: [androidx.compose.animation.animateColorAsState]
     * springs old-to-new colors and the cover view persists (holding the
     * previous artwork until the next blurred bitmap resolves), exactly
     * like SpatialFlow's persistent player composition. Calling
     * setContent on every song change would restart the composition and
     * turn every transition into a snap plus a black flash.
     */
    private val spatialBackdropState = SpatialBackdropState()

    private var spatialContentInitialized = false
    private var blurredSongId: Long? = null

    private var colorAnimatorSet: AnimatorSet? = null

    @OptIn(FlowPreview::class)
    @CallSuper
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        onCreateChildFragments()
        onPrepareViewGestures(view)
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            mediaEventBus.eventFlow.filter { it == MediaEvent.FavoriteContentChanged }
                .collect {
                    updateIsFavorite(withAnim = true)
                }
        }
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            playerViewModel.currentSongFlow.collect {
                updateIsFavorite(withAnim = false)
            }
        }
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            playerViewModel.colorSchemeFlow.collect { scheme ->
                applyColorScheme(scheme)?.start()
            }
        }
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            combine(
                // The background changes when the cover is there, or the two would hold each other up.
                playerViewModel.currentSongFlow.debounce {
                    if (spatialPaletteColor == null) 0L else CoverPagerFragment.COVER_SLIDE_MS
                },
                playerViewModel.colorSchemeFlow
            ) { song, scheme -> Pair(song, scheme) }
                .filter { (song, scheme) -> song.id != -1L && scheme != PlayerColorScheme.Unspecified }
                .collect { (song, scheme) ->
                    applyBackground(song, scheme)
                }
        }
    }

    @CallSuper
    protected open fun onCreateChildFragments() {
        coverFragment = whichFragment(R.id.playerAlbumCoverFragment)
        coverFragment?.setCallbacks(this)
    }

    protected open fun onPrepareViewGestures(view: View) {
        // The player root (QueueGestureLayout) sees every touch stream -
        // even ones already claimed by child views, the cover lyrics
        // included - and fires the queue swipe from anywhere on the screen.
        // It claims the stream only when this returns true (setting on, no
        // fullscreen lyrics, queue not already open).
        (view as? QueueGestureLayout)?.queueSwipeListener = {
            gestureDetected(GestureType.Fling(GestureType.Fling.DIRECTION_UP))
        }
    }

    internal fun inflateMenuInView(view: View?): PopupMenu? {
        if (view != null) {
            if (view is Toolbar) {
                view.inflateMenu(R.menu.menu_now_playing, this) {
                    onMenuInflated(it)
                }
            } else {
                val popupMenu = newPopupMenu(view, R.menu.menu_now_playing) {
                    onMenuInflated(it)
                }.also { popupMenu ->
                    popupMenu.setOnMenuItemClickListener { onMenuItemClick(it) }
                }
                view.setOnClickListener {
                    popupMenu.show()
                }
                return popupMenu
            }
        }
        return null
    }

    @CallSuper
    protected open fun onMenuInflated(menu: Menu) {}

    protected fun Menu.setShowAsAction(itemId: Int, mode: Int = MenuItem.SHOW_AS_ACTION_IF_ROOM) {
        findItem(itemId)?.setShowAsAction(mode)
    }

    override fun onMenuItemClick(menuItem: MenuItem): Boolean {
        val currentSong = playerViewModel.currentSong
        return when (menuItem.itemId) {
            R.id.action_playing_queue -> {
                onQuickActionEvent(NowPlayingAction.OpenPlayQueue)
                true
            }

            R.id.action_favorite -> {
                onQuickActionEvent(NowPlayingAction.ToggleFavoriteState)
                true
            }

            R.id.action_show_lyrics -> {
                onQuickActionEvent(NowPlayingAction.Lyrics)
                true
            }

            R.id.action_sound_settings -> {
                onQuickActionEvent(NowPlayingAction.SoundSettings)
                true
            }

            R.id.action_sleep_timer -> {
                onQuickActionEvent(NowPlayingAction.SleepTimer)
                true
            }

            R.id.action_tag_editor -> {
                onQuickActionEvent(NowPlayingAction.TagEditor)
                true
            }

            R.id.action_web_search -> {
                onQuickActionEvent(NowPlayingAction.WebSearch)
                true
            }

            R.id.menu_go_to -> {
                currentSong?.let { showPlayerGoToMenu(it) }
                true
            }

            R.id.action_equalizer -> {
                if (currentFragment(R.id.fragment_container) is EqualizerFragment) {
                    (activity as? MainActivity)?.collapsePanel()
                } else {
                    goToDestination(
                        activity = requireActivity(),
                        destinationId = R.id.nav_equalizer,
                        args = EqualizerFragmentArgs.Builder()
                            .setFromPlayer(true)
                            .build()
                            .toBundle()
                    )
                }
                true
            }

            else -> currentSong.onSongMenu(this, menuItem)
        }
    }

    /**
     * Don't stack the queue onto itself: repeating the swipe while the
     * queue is already open would silently fail (or double-navigate on
     * some navigation versions).
     */
    private fun currentDestinationAllowsQueueOpen(): Boolean =
        runCatching { findNavController().currentDestination?.id }
            .getOrNull()
            ?.let { it != R.id.nav_queue } == true

    override fun gestureDetected(gestureType: GestureType): Boolean {
        return when (gestureType) {
            is GestureType.Tap -> onQuickActionEvent(Preferences.coverSingleTapAction)
            is GestureType.LongPress -> onQuickActionEvent(Preferences.coverLongPressAction)
            is GestureType.DoubleTap -> {
                when (gestureType.type) {
                    GestureType.DoubleTap.TYPE_LEFT_EDGE -> {
                        val action = Preferences.coverLeftDoubleTapAction
                            .takeIf { it != NowPlayingAction.Nothing }
                            ?: Preferences.coverDoubleTapAction

                        onQuickActionEvent(action)
                    }

                    GestureType.DoubleTap.TYPE_RIGHT_EDGE -> {
                        val action = Preferences.coverRightDoubleTapAction
                            .takeIf { it != NowPlayingAction.Nothing }
                            ?: Preferences.coverDoubleTapAction

                        onQuickActionEvent(action)
                    }

                    GestureType.DoubleTap.TYPE_CENTER -> {
                        onQuickActionEvent(Preferences.coverDoubleTapAction)
                    }

                    else -> false
                }
            }
            is GestureType.Fling -> {
                when (gestureType.direction) {
                    GestureType.Fling.DIRECTION_UP -> {
                        // No queue swipe while the expanded lyrics
                        // takeover is up (its surface owns the gestures).
                        if (Preferences.isSwipeUpQueue &&
                            !isLyricsExpanded &&
                            currentDestinationAllowsQueueOpen()
                        ) {
                            findNavController().navigate(R.id.nav_queue)
                            true
                        } else false
                    }

                    else -> false
                }
            }
        }
    }

    override fun onColorChanged(color: PaletteColor) {
        spatialPaletteColor = color
        playerViewModel.generatePlayerScheme(requireContext(), colorSchemeMode, color)
    }

    protected abstract fun getTintTargets(scheme: PlayerColorScheme): List<PlayerTintTarget>

    private fun applyColorScheme(scheme: PlayerColorScheme): AnimatorSet? {
        cancelColorAnimator()
        colorAnimatorSet = AnimatorSet()
            .setDuration(scheme.mode.preferredAnimDuration)
            .apply {
                val tintTargets = getTintTargets(scheme).filter {
                    it.isSurface || it.oldColor != it.newColor
                }.mapTo(mutableListOf()) {
                    if (it.isSurface) {
                        it.target.animateBackgroundColor(it.newColor)
                    } else {
                        it.target.animateTintColor(
                            fromColor = it.oldColor,
                            toColor = it.newColor,
                            isForeground = it.isForeground,
                            isIconButton = it.isIcon
                        )
                    }
                }
                blurView?.let {
                    if (scheme.blurToken.isBlur) {
                        tintTargets.add(
                            it.animateTintColor(
                                fromColor = it.foregroundTintList?.defaultColor
                                    ?: Color.TRANSPARENT,
                                toColor = scheme.surfaceColor,
                                isForeground = true
                            )
                        )
                    }
                }
                playTogether(tintTargets)
            }
        // Notify the host once the player surfaces finished recoloring, so
        // the window background + navigation retint swap in AFTER the
        // animation instead of tearing the hierarchy mid-transition.
        colorAnimatorSet?.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                onPlayerColorSchemeApplied(scheme)
            }
        })
        return colorAnimatorSet
    }

    /**
     * Called when the player's color-scheme animation completes. The host
     * activity overrides this to defer its window/nav retint until this
     * moment.
     */
    protected open fun onPlayerColorSchemeApplied(scheme: PlayerColorScheme) {}

    private fun cancelColorAnimator() {
        colorAnimatorSet?.cancel()
        colorAnimatorSet = null
    }

    private fun applyBackground(song: Song, scheme: PlayerColorScheme) {
        blurView?.let {
            if (scheme.blurToken.isBlur) {
                it.isVisible = true
                // The scheme of a song comes after the song: its picture is on its way by then.
                if (blurredSongId == song.id) return@let
                blurredSongId = song.id
                val before = it.drawable.let { old -> (old as? CrossfadeDrawable)?.end ?: old }
                it.load(song) {
                    // The one before stays until this one fades in over it.
                    before?.let { old -> placeholder(old) }
                    size(256)
                    precision(Precision.INEXACT)
                    scale(Scale.FILL)
                    // Not the key of the sharp cover, or one would be taken for the other.
                    memoryCacheKey("nowplaying:blur:${song.id}")
                    crossfade(1000)
                    transformations(BlurTransformation(
                        context = it.context,
                        radius = scheme.blurToken.blurRadius.coerceIn(0f, 25f)
                    ))
                }
            } else {
                it.isGone = true
                blurredSongId = null
                it.setImageDrawable(null)
            }
        }
        updateSpatialBackground(song, scheme)
    }

    private fun updateSpatialBackground(song: Song, scheme: PlayerColorScheme) {
        val spatialView = spatialBackgroundView ?: return
        if (!scheme.spatialToken.isSpatial) {
            spatialView.isVisible = false
            return
        }
        val palette = spatialPaletteColor ?: return
        spatialView.isVisible = true
        if (!spatialContentInitialized) {
            spatialContentInitialized = true
            spatialView.setContent {
                SpatialBackdrop(
                    coverModel = spatialBackdropState.coverModel,
                    vibrant = spatialBackdropState.vibrant,
                    darkVibrant = spatialBackdropState.darkVibrant,
                    darkMuted = spatialBackdropState.darkMuted,
                    dimmed = spatialBackdropState.dimmed,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        val swatches = palette.spatialColors
        val vibrant =
            if (swatches.vibrant != 0) ComposeColor(swatches.vibrant)
            else ComposeColor(palette.primaryColor)
        spatialBackdropState.coverModel = song
        spatialBackdropState.vibrant = vibrant
        spatialBackdropState.darkVibrant =
            if (swatches.darkVibrant != 0) ComposeColor(swatches.darkVibrant)
            else vibrant
        spatialBackdropState.darkMuted =
            if (swatches.darkMuted != 0) ComposeColor(swatches.darkMuted)
            else ComposeColor(palette.backgroundColor)
        spatialBackdropState.dimmed = true
        // Ready before it is needed: the cover of a streamed song comes over the network.
        val next = playerViewModel.nextSong
        if (next.id != -1L) {
            viewLifecycleOwner.lifecycleScope.launch { loadBlurredCover(requireContext().applicationContext, next) }
        }
    }

    protected fun Menu.onLyricsVisibilityChang(lyricsVisible: Boolean) {
        val lyricsItem = findItem(R.id.action_show_lyrics)
        if (lyricsItem != null) {
            if (lyricsVisible) {
                lyricsItem.setIcon(getTintedDrawable(R.drawable.ic_lyrics_24dp))
                    .setTitle(R.string.action_hide_lyrics)
            } else {
                lyricsItem.setIcon(getTintedDrawable(R.drawable.ic_lyrics_outline_24dp))
                    .setTitle(R.string.action_show_lyrics)
            }
        }
    }

    override fun onLyricsVisibilityChange(animatorSet: AnimatorSet, lyricsVisible: Boolean) {
        playerToolbar?.menu?.onLyricsVisibilityChang(lyricsVisible)
    }

    override fun onDestroyView() {
        cancelColorAnimator()
        blurredSongId = null
        spatialContentInitialized = false
        coverFragment = null
        super.onDestroyView()
    }

    internal fun onQuickActionEvent(action: NowPlayingAction): Boolean {
        val currentSong = playerViewModel.currentSong
        return when (action) {
            NowPlayingAction.OpenAlbum -> {
                goToAlbum(requireActivity(), currentSong)
                true
            }

            NowPlayingAction.OpenArtist -> {
                goToArtist(requireActivity(), currentSong)
                true
            }

            NowPlayingAction.OpenPlayQueue -> {
                findNavController().navigate(R.id.nav_queue)
                true
            }

            NowPlayingAction.TogglePlayState -> {
                playerViewModel.togglePlayPause()
                true
            }

            NowPlayingAction.WebSearch -> {
                WebSearchDialog.create(currentSong).show(childFragmentManager, "WEB_SEARCH_DIALOG")
                true
            }

            NowPlayingAction.DeleteFromDevice -> {
                DeleteSongsDialog.create(currentSong).show(childFragmentManager, "DELETE_SONGS")
                true
            }

            NowPlayingAction.Lyrics -> {
                if (isLyricsExpanded) {
                    collapseLyrics()
                } else {
                    coverFragment?.toggleLyrics()
                }
                true
            }

            NowPlayingAction.LyricsEditor -> {
                goToDestination(
                    requireActivity(),
                    R.id.nav_lyrics_editor,
                    LyricsEditorFragmentArgs.Builder(currentSong)
                        .build()
                        .toBundle()
                )
                true
            }

            NowPlayingAction.AddToPlaylist -> {
                AddToPlaylistDialog.create(currentSong)
                    .show(childFragmentManager, "ADD_TO_PLAYLIST")
                true
            }

            NowPlayingAction.ToggleFavoriteState -> {
                toggleFavorite()
                true
            }

            NowPlayingAction.TagEditor -> {
                val tagEditorIntent = Intent(requireContext(), SongTagEditorActivity::class.java)
                tagEditorIntent.putExtra(AbsTagEditorActivity.EXTRA_TARGET, EditTarget.song(currentSong))
                startActivity(tagEditorIntent)
                true
            }

            NowPlayingAction.SleepTimer -> {
                findActivityNavController(R.id.fragment_container)
                    .navigate(R.id.nav_sleep_timer)
                true
            }

            NowPlayingAction.SoundSettings -> {
                findNavController().navigate(R.id.nav_sound_settings)
                true
            }

            NowPlayingAction.SeekBackward -> {
                playerViewModel.seekBack()
                true
            }

            NowPlayingAction.SeekForward -> {
                playerViewModel.seekForward()
                true
            }

            NowPlayingAction.Nothing -> false
        }
    }

    @CallSuper
    open fun onShow() {
        coverFragment?.showLyrics()
        playerControlsFragment.onShow()
    }

    @CallSuper
    open fun onHide() {
        if (isLyricsExpanded) {
            collapseLyrics()
        }
        coverFragment?.hideLyrics()
        playerControlsFragment.onHide()
    }

    /**
     * Whether the cover lyrics are currently expanded into a full-panel
     * takeover. Style fragments that host an expandedLyricsFragment
     * container override this and the two methods below.
     */
    open val isLyricsExpanded: Boolean
        get() = false

    /** Expands the cover lyrics into a full-panel takeover. */
    open fun expandLyrics() {}

    /** Shrinks the expanded lyrics back onto the album cover. */
    open fun collapseLyrics() {}

    protected fun getTintedDrawable(
        drawableRes: Int,
        color: Int = playerViewModel.colorScheme.onSurfaceColor
    ) = AppCompatResources.getDrawable(requireContext(), drawableRes).also {
        it?.setTint(color)
    }

    protected open fun onIsFavoriteChanged(isFavorite: Boolean, withAnimation: Boolean) {
        playerToolbar?.menu?.setIsFavorite(isFavorite, withAnimation)
    }

    private fun updateIsFavorite(song: Song = playerViewModel.currentSong, withAnim: Boolean = false) {
        libraryViewModel.isSongFavorite(song).observe(viewLifecycleOwner) { isFavorite ->
            onIsFavoriteChanged(isFavorite, withAnim)
        }
    }

    private fun toggleFavorite() {
        playerViewModel.toggleFavorite()
    }

    fun setMarquee(vararg textView: TextView?, marquee: Boolean) {
        val scrollingTextEnabled = Preferences.enableScrollingText
        textView.forEach { it?.setMarquee(marquee && scrollingTextEnabled) }
    }

    fun MaterialButton.setIsFavorite(isFavorite: Boolean, withAnimation: Boolean) {
        /*
        val iconRes = if (withAnimation) {
            if (isFavorite) R.drawable.avd_favorite else R.drawable.avd_unfavorite
        } else {
            if (isFavorite) R.drawable.ic_favorite_24dp else R.drawable.ic_favorite_outline_24dp
        }
         */
        // There's a bug in the Material Components library that affects the
        // icon animation on a MaterialButton, so for now, we'll change the
        // icon in a simple way.
        val iconRes = if (isFavorite) R.drawable.ic_favorite_24dp else R.drawable.ic_favorite_outline_24dp
        icon = ContextCompat.getDrawable(context, iconRes).also { drawable ->
            if (drawable is AnimatedVectorDrawable) {
                drawable.start()
            }
        }
    }

    protected fun Menu.setIsFavorite(isFavorite: Boolean, withAnimation: Boolean) {
        val iconRes = if (withAnimation) {
            if (isFavorite) R.drawable.avd_favorite else R.drawable.avd_unfavorite
        } else {
            if (isFavorite) R.drawable.ic_favorite_24dp else R.drawable.ic_favorite_outline_24dp
        }
        val titleRes = if (isFavorite) R.string.action_remove_from_favorites else R.string.action_add_to_favorites

        findItem(R.id.action_favorite)?.apply {
            setTitle(titleRes)
            icon = getTintedDrawable(iconRes).also {
                if (it is AnimatedVectorDrawable) {
                    it.start()
                }
            }
        }
    }

    fun setViewAction(view: View, action: NowPlayingAction) {
        view.setOnClickListener { onQuickActionEvent(action) }
    }

    fun getSongArtist(song: Song): CharSequence {
        val artistName = if (Preferences.preferAlbumArtistName) {
            song.albumArtistName().displayArtistName()
        } else {
            song.displayArtistName()
        }
        if (Preferences.displayAlbumTitle) {
            return buildInfoString(artistName, song.albumName)
        }
        return artistName
    }

    fun isExtraInfoEnabled(): Boolean =
        Preferences.displayExtraInfo && Preferences.getExtraInfoContent(
            NOW_PLAYING_EXTRA_INFO,
            Preferences.getDefaultNowPlayingInfo()
        ).any { it.isEnabled }
}

fun goToArtist(activity: Activity, song: Song) {
    goToDestination(
        activity,
        R.id.nav_artist_detail,
        artistDetailArgs(song),
        removeTransition = true,
        singleTop = false
    )
}

fun goToAlbum(activity: Activity, song: Song) {
    goToDestination(
        activity,
        R.id.nav_album_detail,
        albumDetailArgs(song.albumId),
        removeTransition = true,
        singleTop = false
    )
}

fun goToGenre(activity: Activity, genre: Genre) {
    goToDestination(
        activity,
        R.id.nav_genre_detail,
        genreDetailArgs(genre),
        singleTop = false
    )
}

fun goToDestination(
    activity: Activity,
    destinationId: Int,
    args: Bundle? = null,
    removeTransition: Boolean = false,
    singleTop: Boolean = true
) {
    if (activity !is MainActivity) return
    activity.apply {
        if (removeTransition) {
            // Remove exit transition of current fragment, so
            // it doesn't exit with a weird transition
            currentFragment(R.id.fragment_container)?.exitTransition = null
        }

        //Hide Bottom Bar First, else Bottom Sheet doesn't collapse fully
        setBottomNavVisibility(false)
        if (getBottomSheetBehavior().state == BottomSheetBehavior.STATE_EXPANDED) {
            collapsePanel()
        }

        Handler(Looper.getMainLooper()).postDelayed(250) {
            val navOptions = when {
                singleTop -> navOptions { launchSingleTop = true }
                else -> null
            }
            findNavController(R.id.fragment_container)
                .navigate(destinationId, args, navOptions)
        }
    }
}

/**
 * Mutable snapshot of the Spatial fluid background, read inside the
 * ComposeView's persistent composition. Written from the main thread on
 * every song/scheme change; Compose recomposes [SpatialBackdrop] in place,
 * letting the palette springs and the dim animate between values.
 */
private class SpatialBackdropState {
    var coverModel by mutableStateOf<Any?>(null)
    var vibrant by mutableStateOf(ComposeColor(android.graphics.Color.BLACK))
    var darkVibrant by mutableStateOf(ComposeColor(android.graphics.Color.BLACK))
    var darkMuted by mutableStateOf(ComposeColor(android.graphics.Color.BLACK))
    var dimmed by mutableStateOf(true)
}