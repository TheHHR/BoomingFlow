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

package com.mardous.booming.ui.screen.library.songs

import com.google.android.material.appbar.AppBarLayout
import androidx.core.view.updateLayoutParams
import org.koin.android.ext.android.inject
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import com.mardous.booming.ui.screen.discover.show
import com.mardous.booming.playback.SavedSong
import com.mardous.booming.playback.RecentQueues
import com.mardous.booming.playback.ALL_SONGS_QUEUE
import com.mardous.booming.online.data.spotify.SpotifyHomeChip
import com.mardous.booming.extensions.launchAndRepeatWithViewLifecycle
import com.mardous.booming.extensions.collectPlayerAccent
import com.mardous.booming.databinding.ItemSpotifyChipsBinding
import androidx.lifecycle.lifecycleScope
import androidx.appcompat.widget.PopupMenu
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import com.mardous.booming.R
import com.mardous.booming.core.sort.SongSortMode
import com.mardous.booming.data.model.Song
import com.mardous.booming.ui.ISongCallback
import com.mardous.booming.ui.adapters.song.SongAdapter
import com.mardous.booming.ui.component.base.AbsListOrGridFragment
import com.mardous.booming.ui.component.menu.onSongMenu
import com.mardous.booming.ui.component.menu.onSongsMenu
import com.mardous.booming.ui.screen.library.ReloadType

/**
 * @author Christians M. A. (mardous)
 */
class SongListFragment : AbsListOrGridFragment<SongAdapter>(), ISongCallback {

    override val preferenceName = "songs"
    override val isGridByDefault = false
    private val recentQueues: RecentQueues by inject()

    /** The queue whose songs are listed, and what was in it when it was. */
    private var shownQueue = ALL_SONGS_QUEUE
    private var shownSongs: List<SavedSong>? = null

    override val titleRes: Int = R.string.songs_label
    override val isShuffleVisible: Boolean = true
    override val emptyMessageRes: Int
        get() = R.string.no_songs_label

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        libraryViewModel.getSongs().observe(viewLifecycleOwner) { songs ->
            // Read again on every return, and mostly the same: binding it all anew would stutter.
            if (shownQueue == ALL_SONGS_QUEUE && adapter?.dataSet != songs) adapter?.dataSet = songs
        }

        val chips = ItemSpotifyChipsBinding.inflate(layoutInflater, appBar, true)
        chips.root.updateLayoutParams<AppBarLayout.LayoutParams> { scrollFlags = 0 }
        // The list of the view is new, and empty.
        shownSongs = null
        fun showChips() = chips.show(
            entries = listOf(SpotifyHomeChip(ALL_SONGS_QUEUE, getString(R.string.discover_chip_all))) +
                recentQueues.state.value.queues.map { SpotifyHomeChip(it.name, it.name) },
            chosen = { shownQueue },
            onChoose = ::showQueue,
            onLongPress = ::showQueueMenu
        )
        collectPlayerAccent { showChips() }
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            recentQueues.state.map { it.queues }.distinctUntilChanged().collect { queues ->
                val shown = queues.firstOrNull { it.name == shownQueue }
                if (shownQueue != ALL_SONGS_QUEUE && shown == null) {
                    showQueue(ALL_SONGS_QUEUE)
                } else if (shown != null && shown.songs != shownSongs) {
                    showQueue(shownQueue, scroll = false)
                }
                showChips()
            }
        }
    }

    /** Lists the songs of the queue [name], at the one it was left at. */
    private fun showQueue(name: String) = showQueue(name, scroll = true)

    private fun showQueue(name: String, scroll: Boolean) {
        adapter?.actionMode?.finish()
        shownQueue = name
        adapter?.useQueue(name)
        val queue = recentQueues.state.value.queues.firstOrNull { it.name == name }
        shownSongs = queue?.songs
        viewLifecycleOwner.lifecycleScope.launch {
            val (songs, index) = if (queue != null) recentQueues.songsOf(queue)
            else libraryViewModel.getSongs().value.orEmpty() to 0
            // Another queue may have been chosen meanwhile.
            if (shownQueue != name) return@launch
            adapter?.dataSet = songs
            if (scroll) {
                layoutManager?.scrollToPositionWithOffset(index, 0)
                recyclerView.scheduleLayoutAnimation()
            }
        }
    }

    private fun SongAdapter.useQueue(name: String) {
        queueName = name
        onSongClick = if (name == ALL_SONGS_QUEUE) null else { position ->
            playerViewModel.openRecentQueue(name, dataSet, position)
        }
    }

    private fun showQueueMenu(chip: View, name: String) {
        if (name == ALL_SONGS_QUEUE) return
        PopupMenu(requireContext(), chip).apply {
            menu.add(R.string.remove_recent_queue)
            setOnMenuItemClickListener {
                recentQueues.remove(name)
                true
            }
        }.show()
    }

    override fun onShuffleClicked() {
        super.onShuffleClicked()
        adapter?.dataSet?.let { songs ->
            playerViewModel.openAndShuffleQueue(songs, shownQueue)
        }
    }

    override fun onResume() {
        super.onResume()
        libraryViewModel.forceReload(ReloadType.Songs)
    }

    override fun onPause() {
        super.onPause()
        adapter?.actionMode?.finish()
    }

    override fun createAdapter(): SongAdapter {
        val dataSet = adapter?.dataSet ?: ArrayList()
        return SongAdapter(
            activity = mainActivity,
            dataSet = dataSet,
            itemLayoutRes = itemLayoutRes,
            sortMode = SongSortMode.AllSongs,
            callback = this
        ).also { it.useQueue(shownQueue) }
    }

    override fun songMenuItemClick(
        song: Song,
        menuItem: MenuItem,
        sharedElements: Array<Pair<View, String>>?
    ): Boolean {
        return song.onSongMenu(this, menuItem)
    }

    override fun songsMenuItemClick(songs: List<Song>, menuItem: MenuItem) {
        songs.onSongsMenu(this, menuItem)
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateMenu(menu, inflater)
        SongSortMode.AllSongs.createMenu(menu)
    }

    override fun onMenuItemSelected(item: MenuItem): Boolean {
        if (SongSortMode.AllSongs.sortItemSelected(item)) {
            libraryViewModel.forceReload(ReloadType.Songs)
            return true
        }
        return super.onMenuItemSelected(item)
    }

    override fun onMediaContentChanged() {
        super.onMediaContentChanged()
        libraryViewModel.forceReload(ReloadType.Songs)
    }
}