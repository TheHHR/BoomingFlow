package com.mardous.booming.ui.screen.discover

import com.mardous.booming.core.Connectivity
import com.mardous.booming.extensions.topLevelTransition
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.mardous.booming.R
import com.mardous.booming.databinding.FragmentDiscoverBinding
import com.mardous.booming.extensions.dp
import com.mardous.booming.extensions.launchAndRepeatWithViewLifecycle
import com.mardous.booming.extensions.collectPlayerAccent
import com.mardous.booming.extensions.resources.applyPlayerAccent
import com.mardous.booming.online.data.spotify.SpotifyHomeSection
import com.mardous.booming.online.data.spotify.SpotifyHomeItem
import com.mardous.booming.online.viewmodel.SpotifyAuthState
import com.mardous.booming.online.viewmodel.StreamingAuthViewModel
import com.mardous.booming.ui.IScrollHelper
import com.mardous.booming.ui.component.base.AbsMainActivityFragment
import com.mardous.booming.ui.screen.settings.streaming.StreamingLoginDialogFragment
import com.mardous.booming.ui.screen.settings.streaming.StreamingLoginMode
import com.mardous.booming.ui.screen.settings.streaming.StreamingService
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.activityViewModel

class DiscoverFragment : AbsMainActivityFragment(R.layout.fragment_discover), IScrollHelper {

    private var _binding: FragmentDiscoverBinding? = null
    private val binding get() = _binding!!

    private val discoverViewModel: DiscoverViewModel by activityViewModel()
    private val authViewModel: StreamingAuthViewModel by activityViewModel()

    /** What is in the list, and what stands above its shelves. */
    private var shown: DiscoverUiState.Success? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        topLevelTransition(view)
        _binding = FragmentDiscoverBinding.bind(view)

        // There is no bar: the page begins under the clock.
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()).top
            _binding?.recyclerView?.updatePadding(top = top)
            _binding?.refresh?.setProgressViewOffset(false, top, top + 120.dp(resources))
            _binding?.scrim?.updateLayoutParams { height = top + 16.dp(resources) }
            insets
        }
        val surface = MaterialColors.getColor(view, android.R.attr.colorBackground)
        binding.scrim.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(ColorUtils.setAlphaComponent(surface, 0xD9), ColorUtils.setAlphaComponent(surface, 0))
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        checkForMargins(binding.refresh)
        libraryViewModel.getMiniPlayerMargin().observe(viewLifecycleOwner) {
            binding.recyclerView.updatePadding(bottom = it.getWithSpace())
        }

        binding.refresh.setOnRefreshListener { discoverViewModel.load(force = true) }
        binding.retryButton.setOnClickListener { discoverViewModel.load(force = true) }
        collectPlayerAccent { accent ->
            binding.retryButton.applyPlayerAccent(accent)
            binding.progress.applyPlayerAccent(accent)
            if (accent != 0) binding.refresh.setColorSchemeColors(accent)
            // The greeting, and the button under it.
            binding.recyclerView.adapter?.repaint(2)
        }

        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            launch {
                discoverViewModel.uiState.collect { state -> render(state) }
            }
            launch {
                var previousState: SpotifyAuthState? = null
                authViewModel.authState.collect { state ->
                    if (state == SpotifyAuthState.CONNECTED && previousState != state) {
                        discoverViewModel.load(force = true)
                    } else if (state == SpotifyAuthState.NOT_CONNECTED) {
                        discoverViewModel.onNotConnected()
                    }
                    previousState = state
                }
            }
            launch {
                discoverViewModel.refreshing.collect { refreshing ->
                    if (!refreshing) binding.refresh.isRefreshing = false
                }
            }
        }
    }

    private fun render(state: DiscoverUiState) {
        val page = state as? DiscoverUiState.Success
        binding.refresh.isVisible = page != null
        val nothing = state == DiscoverUiState.Empty || page?.feed?.sections?.isEmpty() == true
        binding.progress.isVisible = state == DiscoverUiState.Loading
        binding.errorContainer.isVisible = nothing || state is DiscoverUiState.Error
        binding.errorText.setText(
            when {
                nothing -> R.string.discover_empty_home
                !Connectivity.isOnline -> R.string.no_connection
                else -> R.string.discover_error
            }
        )

        // Coming back to the screen brings the same page again. A new adapter would lose the place.
        val list = binding.recyclerView.adapter as? ConcatAdapter
        if (page == null || (page == shown && list != null)) return
        val place = binding.recyclerView.layoutManager?.onSaveInstanceState()
        binding.recyclerView.adapter = ConcatAdapter(headAdapters(page) + pageAdapters(page))
        binding.recyclerView.layoutManager?.onRestoreInstanceState(place)
        shown = page
    }

    /** What stands above the shelves. */
    private fun headAdapters(state: DiscoverUiState.Success): List<RecyclerView.Adapter<*>> = buildList {
        add(greetingAdapter(state.feed.greeting ?: getString(R.string.discover_label)))
        if (!state.personal) {
            add(connectAdapter {
                StreamingLoginDialogFragment.create(StreamingService.Spotify, StreamingLoginMode.WebView)
                    .show(childFragmentManager, "spotify_connect")
            })
        }
    }

    private fun open(item: SpotifyHomeItem, cover: View, section: SpotifyHomeSection) {
        if (item is SpotifyHomeItem.Track) {
            val tracks = section.items.filterIsInstance<SpotifyHomeItem.Track>()
            playSpotifyTracks(tracks.map { it.track }, tracks.indexOf(item), section.title)
        } else {
            openSpotifyItem(item, cover)
        }
    }

    private fun pageAdapters(state: DiscoverUiState.Success): List<RecyclerView.Adapter<*>> =
        state.feed.sections.mapIndexed { index, section ->
            // The first section of an account stands above as shortcuts.
            if (index == 0 && state.personal) shortcutsAdapter(section.items.take(SHORTCUTS)) { item, cover -> open(item, cover, section) }
            else shelfAdapter(section.title.orEmpty(), section.items) { item, cover -> open(item, cover, section) }
        }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) = Unit

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean = false

    override fun scrollToTop() {
        binding.recyclerView.scrollToPosition(0)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        const val SHORTCUTS = 6
    }
}
