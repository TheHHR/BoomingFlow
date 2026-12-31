/*
 * Copyright (c) 2025 Christians Martínez Alvarado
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

package com.mardous.booming.ui.screen.player.cover

import android.util.LruCache
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ColorInt
import androidx.core.animation.doOnEnd
import androidx.core.animation.doOnStart
import androidx.core.view.doOnPreDraw
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.viewpager.widget.ViewPager
import com.mardous.booming.R
import com.mardous.booming.core.model.PaletteColor
import com.mardous.booming.data.model.Song
import com.mardous.booming.databinding.FragmentPlayerAlbumCoverBinding
import com.mardous.booming.extensions.isLandscape
import com.mardous.booming.extensions.keepScreenOn
import com.mardous.booming.extensions.launchAndRepeatWithViewLifecycle
import com.mardous.booming.extensions.navigation.findActivityNavController
import com.mardous.booming.extensions.resources.BOOMING_ANIM_TIME
import com.mardous.booming.ui.adapters.pager.CustomFragmentStatePagerAdapter
import com.mardous.booming.ui.component.base.AbsPlayerFragment
import com.mardous.booming.ui.component.transform.CarouselPagerTransformer
import com.mardous.booming.ui.screen.player.PlayerGesturesController
import com.mardous.booming.ui.screen.player.PlayerGesturesController.GestureType
import com.mardous.booming.ui.screen.player.PlayerViewModel
import com.mardous.booming.ui.screen.player.cover.page.ImageFragment
import com.mardous.booming.ui.screen.player.cover.page.ImageFragment.ColorReceiver
import com.mardous.booming.util.PLAYER_COLOR_SCHEME
import com.mardous.booming.util.Preferences
import com.mardous.booming.util.SWIPE_ON_COVER
import kotlinx.coroutines.FlowPreview
import org.koin.androidx.viewmodel.ext.android.activityViewModel

@SuppressLint("ClickableViewAccessibility")
class CoverPagerFragment : Fragment(R.layout.fragment_player_album_cover),
    ViewPager.OnPageChangeListener,
    SharedPreferences.OnSharedPreferenceChangeListener,
    NavController.OnDestinationChangedListener {

    private val playerViewModel: PlayerViewModel by activityViewModel()

    private var _binding: FragmentPlayerAlbumCoverBinding? = null
    private val binding get() = _binding!!
    private val viewPager get() = binding.viewPager

    private var gesturesController: PlayerGesturesController? = null

    private var navController: NavController? = null
    private var coverLyricsFragment: CoverLyricsFragment? = null

    private var isAnimatingLyrics: Boolean = false
    private val isLyricsViewVisible: Boolean
        get() = _binding?.coverLyricsFragment?.isVisible == true
    private var isShowLyricsOnCover: Boolean
        get() = Preferences.showLyricsOnCover
        set(value) { Preferences.showLyricsOnCover = value }

    val isAllowedToLoadLyrics: Boolean
        get() = true

    /**
     * True while the player fragment is showing the full-panel expanded
     * lyrics (which covers this fragment). The cover overlay is then
     * temporarily hidden and the screen must stay on regardless of
     * playback state - matching the old fullscreen lyrics page.
     */
    var isLyricsExpanded: Boolean = false

    private var callbacks: Callbacks? = null

    private var currentPosition = 0

    /**
     * The song list behind the currently attached pager adapter - used to
     * avoid rebuilding the pager when a queue emission carries identical
     * content.
     */
    private var currentAdapterSongs: List<Song>? = null

    private var isAnimatingTransition = false
    private var pendingTransitionPosition = -1
    private var suppressOnPageSelectedPlayback = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentPlayerAlbumCoverBinding.bind(view)
        coverLyricsFragment =
            childFragmentManager.findFragmentById(R.id.coverLyricsFragment) as? CoverLyricsFragment
        navController = findActivityNavController(R.id.fragment_container)
        navController?.addOnDestinationChangedListener(this)
        setupPageTransformer()
        setupEventObserver()
        Preferences.registerOnSharedPreferenceChangeListener(this)
    }

    override fun onDestinationChanged(
        controller: NavController,
        destination: NavDestination,
        arguments: androidx.savedstate.SavedState?
    ) {
        if ((isLyricsViewVisible && isShowLyricsOnCover) || isLyricsExpanded) {
            // If the user opens any of queue, sound settings or song details dialogs
            // we must ensure that we don't keep the screen on unnecessarily.
            activity?.keepScreenOn(
                destination.navigatorName != "dialog" &&
                        (playerViewModel.isPlaying || isLyricsExpanded)
            )
        }
    }

    private fun applyCurrentTransition() {
        if (Preferences.isCarouselEffect && !resources.isLandscape) {
            val metrics = resources.displayMetrics
            val ratio = metrics.heightPixels.toFloat() / metrics.widthPixels.toFloat()
            val padding = if (ratio >= 1.777f) 40 else 100
            viewPager.clipToPadding = false
            viewPager.setPadding(padding, 0, padding, 0)
            viewPager.pageMargin = 0
            viewPager.offscreenPageLimit = 1 // Only adjacent pages are visible in carousel
            viewPager.setPageTransformer(false, CarouselPagerTransformer(requireContext()))
        }
    }

    private fun setupPageTransformer() {
        val gesturesListener = (parentFragment as? AbsPlayerFragment)
        if (gesturesListener != null) {
            gesturesController = PlayerGesturesController(
                context = viewPager.context,
                acceptedGestures = setOf(
                    GestureType.Tap,
                    GestureType.DoubleTap(GestureType.DoubleTap.TYPE_CENTER),
                    GestureType.DoubleTap(GestureType.DoubleTap.TYPE_LEFT_EDGE),
                    GestureType.DoubleTap(GestureType.DoubleTap.TYPE_RIGHT_EDGE),
                    GestureType.LongPress
                ),
                listener = gesturesListener
            )
            viewPager.setOnTouchListener(gesturesController)
        }
    }

    @OptIn(FlowPreview::class)
    private fun setupEventObserver() {
        viewPager.addOnPageChangeListener(this)
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            playerViewModel.queueFlow.collect { queue ->
                _binding?.viewPager?.let { pager ->
                    // Rebuild the pager only when the queue CONTENT changed -
                    // re-creating every page (inflation + cover load + palette
                    // work) on identical content is what made next-song
                    // transitions stutter.
                    val currentSongs = currentAdapterSongs
                    val songsAdapter = pager.adapter as? AlbumCoverPagerAdapter
                    if (!currentSongs.isNullOrEmpty() && songsAdapter != null && queue.size > currentSongs.size &&
                        currentSongs.indices.all { currentSongs[it].id == queue[it].id }
                    ) {
                        // Songs came in behind the others, as those of Spotify do while a list plays.
                        currentAdapterSongs = queue
                        songsAdapter.dataSet = queue
                    } else if (currentSongs == null || currentSongs.map { it.id } != queue.map { it.id }) {
                        currentAdapterSongs = queue
                        pager.adapter = AlbumCoverPagerAdapter(parentFragmentManager, queue)
                        applyCurrentTransition()
                        // doOnPreDraw never fires while the pager is not
                        // drawn (lyrics overlay INVISIBLE, fullscreen
                        // takeover's GONE container), which would strand a
                        // freshly built adapter on page 0 with no color
                        // refresh until the pager is drawn again. Position
                        // directly instead - right after an adapter swap the
                        // mFirstLayout path dispatches onPageSelected
                        // without needing a layout pass.
                        if (pager.isShown) {
                            pager.doOnPreDraw { positionAdapterTo(pager) }
                        } else {
                            positionAdapterTo(pager)
                        }
                    } else if (pager.currentItem != playerViewModel.position.current) {
                        // Same queue, different position - just scroll there,
                        // unless a tap seek is still settling.
                        if (!isAnimatingTransition) {
                            smoothScrollToPosition(pager, playerViewModel.position.current)
                        } else {
                            pendingTransitionPosition =
                                playerViewModel.position.current
                        }
                    }
                }
            }
        }
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            playerViewModel.positionFlow.collect { position ->
                _binding?.viewPager?.let { pager ->
                    if (pager.currentItem != position.current) {
                        // Playback-driven page change: suppress the redundant
                        // playSongAt round-trip from onPageSelected.
                        //
                        // A ViewPager settle is DRAW-driven: computeScroll
                        // (and with it onPageScrollStateChanged(IDLE)) only
                        // runs while the pager draws. While the lyrics
                        // overlay has it INVISIBLE or the fullscreen takeover
                        // hides its container, a smooth settle freezes
                        // mid-flight forever - isAnimatingTransition then
                        // latches true and every later song change only
                        // queues a pending position: no onPageSelected, no
                        // palette, stale colors. So while the pager is not
                        // drawn, snap instead: onPageSelected still fires
                        // (colors refresh) and completeScroll dispatches IDLE
                        // synchronously, clearing any frozen settle.
                        // isShown (not ktx isVisible) covers the GONE
                        // ancestor of the fullscreen takeover too.
                        if (isAnimatingTransition && pager.isShown) {
                            // A tap/scroll seek is still settling: remember the
                            // newest target and let it settle instead of
                            // interrupting the in-flight fling, which is what
                            // caused the visible jump on rapid skips.
                            pendingTransitionPosition = position.current
                        } else {
                            suppressOnPageSelectedPlayback = true
                            pager.setCurrentItem(position.current, pager.isShown)
                            suppressOnPageSelectedPlayback = false
                        }
                    }
                }
            }
        }
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            playerViewModel.isPlayingFlow.collect {
                activity?.keepScreenOn(
                    (isShowLyricsOnCover && isLyricsViewVisible) || isLyricsExpanded
                )
            }
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        if (PLAYER_COLOR_SCHEME == key) {
            requestColor(currentPosition)
        } else if (SWIPE_ON_COVER == key) {
            viewPager.setAllowSwiping(Preferences.swipeOnCover)
        }
    }

    override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {}
    override fun onPageScrollStateChanged(state: Int) {
        // The legacy ViewPager has no anim-end callback for programmatic
        // smooth scrolls, so settle detection runs on the scroll state:
        // a new SETTLING pass marks the transition in flight, IDLE marks
        // it done and flushes any playback update that arrived mid-flight.
        if (state == ViewPager.SCROLL_STATE_SETTLING) {
            isAnimatingTransition = true
        } else if (state == ViewPager.SCROLL_STATE_IDLE) {
            isAnimatingTransition = false
            val pending = pendingTransitionPosition
            if (pending >= 0) {
                pendingTransitionPosition = -1
                _binding?.viewPager?.let { pager ->
                    if (pending != pager.currentItem) {
                        smoothScrollToPosition(pager, pending)
                    }
                }
            }
        }
    }
    override fun onPageSelected(position: Int) {
        currentPosition = position
        requestColor(position)
        if (!suppressOnPageSelectedPlayback && position != playerViewModel.position.current) {
            playerViewModel.playSongAt(position)
        }
    }

    /**
     * Positions a freshly (re)built pager adapter at the playing song, and
     * re-runs the color request for it. Called from doOnPreDraw when the
     * pager is drawn, or directly while it is not (doOnPreDraw never fires
     * on an undrawn view).
     */
    private fun positionAdapterTo(pager: androidx.viewpager.widget.ViewPager) {
        val itemCount = pager.adapter?.count ?: 0
        val lastIndex = (itemCount - 1).coerceAtLeast(0)
        val target = playerViewModel.position.current.coerceIn(0, lastIndex)
        if (itemCount > 0) {
            if (pager.currentItem != target) {
                pager.setCurrentItem(target, false)
            }
            onPageSelected(target)
        }
    }

    private fun smoothScrollToPosition(pager: androidx.viewpager.widget.ViewPager, position: Int) {
        // Skip the scroll animation when the jump spans more than the
        // visible window: the pager only holds offscreenPageLimit + 1
        // pages per side, so scrolling across a long queue scrubs through
        // unloaded pages and stutters. Snap directly instead. Also snap
        // while the pager is not drawn (lyrics overlay/takeover) - a
        // settle would freeze forever and latch isAnimatingTransition.
        val span = kotlin.math.abs(pager.currentItem - position)
        val smooth = span <= (pager.offscreenPageLimit + 1) && pager.isShown
        suppressOnPageSelectedPlayback = true
        pager.setCurrentItem(position, smooth)
        suppressOnPageSelectedPlayback = false
    }

    override fun onDestroyView() {
        gesturesController?.release()
        gesturesController = null
        viewPager.adapter = null
        viewPager.setOnTouchListener(null)
        viewPager.removeOnPageChangeListener(this)
        navController?.removeOnDestinationChangedListener(this)
        navController = null
        Preferences.unregisterOnSharedPreferenceChangeListener(this)
        super.onDestroyView()
        _binding = null
    }

    fun toggleLyrics() {
        if (isAnimatingLyrics) return
        if (isShowLyricsOnCover) {
            hideLyrics(true)
        } else {
            showLyrics(true)
        }
    }

    fun showLyrics(isForced: Boolean = false) {
        if (!isAllowedToLoadLyrics || (!isShowLyricsOnCover && !isForced) || isAnimatingLyrics)
            return

        isAnimatingLyrics = true

        val animatorSet = AnimatorSet()
        animatorSet.playTogether(
            ObjectAnimator.ofFloat(binding.coverLyricsFragment, View.ALPHA, 1f),
            ObjectAnimator.ofFloat(binding.viewPager, View.ALPHA, 0f)
        )
        animatorSet.duration = BOOMING_ANIM_TIME
        animatorSet.doOnEnd {
            _binding?.viewPager?.isInvisible = true
            isAnimatingLyrics = false
            it.removeAllListeners()
        }
        animatorSet.doOnStart {
            coverLyricsFragment?.let { fragment ->
                activity?.keepScreenOn(playerViewModel.isPlaying || isLyricsExpanded)
                if (isVisible) {
                    childFragmentManager.beginTransaction()
                        .setMaxLifecycle(fragment, Lifecycle.State.RESUMED)
                        .commitAllowingStateLoss()
                }
            }
            isShowLyricsOnCover = true
            _binding?.coverLyricsFragment?.isVisible = true
        }
        callbacks?.onLyricsVisibilityChange(animatorSet, true)
        animatorSet.start()
    }

    fun hideLyrics(isPermanent: Boolean = false) {
        if (!isShowLyricsOnCover || isAnimatingLyrics) return

        isAnimatingLyrics = true

        val animatorSet = AnimatorSet()
        animatorSet.playTogether(
            ObjectAnimator.ofFloat(binding.coverLyricsFragment, View.ALPHA, 0f),
            ObjectAnimator.ofFloat(binding.viewPager, View.ALPHA, 1f)
        )
        animatorSet.duration = BOOMING_ANIM_TIME
        animatorSet.doOnStart {
            _binding?.viewPager?.isInvisible = false
        }
        animatorSet.doOnEnd {
            coverLyricsFragment?.let { fragment ->
                activity?.keepScreenOn(isLyricsExpanded)
                if (isVisible) {
                    childFragmentManager.beginTransaction()
                        .setMaxLifecycle(fragment, Lifecycle.State.STARTED)
                        .commitAllowingStateLoss()
                }
            }
            if (isPermanent) {
                isShowLyricsOnCover = false
            }
            _binding?.coverLyricsFragment?.isVisible = false
            isAnimatingLyrics = false
            it.removeAllListeners()
        }
        callbacks?.onLyricsVisibilityChange(animatorSet, false)
        animatorSet.start()
    }

    private fun requestColor(position: Int) {
        if (playerViewModel.queue.isEmpty()) {
            return
        }
        // Serve the memoized palette immediately when we've seen this song
        // before; the live extraction still refreshes it afterward.
        val song = playerViewModel.queue.getOrNull(position)
        if (song != null) {
            paletteMemo.get(song.id)?.let { cached ->
                if (currentPosition == position) {
                    callbacks?.onColorChanged(cached)
                }
            }
        }
        (viewPager.adapter as? AlbumCoverPagerAdapter)
            ?.receiveColor(colorReceiver, position)
    }

    private val colorReceiver = object : ColorReceiver {
        override fun onColorReady(color: PaletteColor, request: Int) {
            if (currentPosition == request) {
                callbacks?.onColorChanged(color)
                playerViewModel.queue.getOrNull(request)?.let { song ->
                    paletteMemo.put(song.id, color)
                }
            }
        }
    }

    /**
     * Memoized palette per song id: lets a returning song re-apply its color
     * scheme instantly, before the fresh cover (and its async palette
     * extraction) completes.
     */
    private val paletteMemo = LruCache<Long, PaletteColor>(100)

    internal fun setCallbacks(callbacks: Callbacks?) {
        this.callbacks = callbacks
    }

    interface Callbacks {
        fun onColorChanged(color: PaletteColor)
        fun onLyricsVisibilityChange(animatorSet: AnimatorSet, lyricsVisible: Boolean)
    }

    companion object {
        const val TAG = "PlayerAlbumCoverFragment"
    }
}

class AlbumCoverPagerAdapter(fm: FragmentManager, dataSet: List<Song>) :
    CustomFragmentStatePagerAdapter(fm) {

    /** May only grow at its end: the pages that are there stay as they are. */
    var dataSet: List<Song> = dataSet
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    private var currentPaletteReceiver: ColorReceiver? = null
    private var currentColorReceiverPosition = -1

    override fun getItem(position: Int): Fragment {
        return ImageFragment.newInstance(dataSet[position])
    }

    override fun getCount(): Int {
        return dataSet.size
    }

    override fun instantiateItem(container: ViewGroup, position: Int): Any {
        val o = super.instantiateItem(container, position)
        if (currentPaletteReceiver != null && currentColorReceiverPosition == position) {
            receiveColor(currentPaletteReceiver!!, currentColorReceiverPosition)
        }
        return o
    }

    /**
     * Only the latest passed [ImageFragment.ColorReceiver] is guaranteed to receive a response
     */
    fun receiveColor(paletteReceiver: ColorReceiver, @ColorInt position: Int) {
        val fragment = getFragment(position) as ImageFragment?
        if (fragment != null) {
            currentPaletteReceiver = null
            currentColorReceiverPosition = -1
            fragment.receivePalette(paletteReceiver, position)
        } else {
            currentPaletteReceiver = paletteReceiver
            currentColorReceiverPosition = position
        }
    }
}