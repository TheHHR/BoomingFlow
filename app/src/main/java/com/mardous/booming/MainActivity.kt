/*
 * Copyright (c) 2026 Christians Martínez Alvarado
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

package com.mardous.booming

import com.mardous.booming.extensions.leaveFor
import com.mardous.booming.playback.ALL_SONGS_QUEUE
import android.app.KeyguardManager
import android.app.SearchManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.mardous.booming.playback.LockScreenPlayer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import android.content.pm.ShortcutManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.core.content.getSystemService
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.mardous.booming.core.MediaEventBus
import com.mardous.booming.core.model.CategoryInfo
import com.mardous.booming.core.model.MediaEvent
import com.mardous.booming.core.model.shuffle.OpenShuffleMode
import com.mardous.booming.data.model.ContentType
import com.mardous.booming.data.model.network.NetworkFeature
import com.mardous.booming.extensions.currentFragment
import com.mardous.booming.extensions.resources.showAccent
import com.mardous.booming.extensions.navigation.detailArgs
import com.mardous.booming.extensions.navigation.isValidCategory
import com.mardous.booming.extensions.showToast
import com.mardous.booming.extensions.utilities.toEnum
import com.mardous.booming.extensions.whichFragment
import com.mardous.booming.online.viewmodel.StreamingAuthViewModel
import com.mardous.booming.playback.Playback
import com.mardous.booming.playback.library.MediaIDs
import com.mardous.booming.playback.library.SearchQueryProvider
import com.mardous.booming.ui.IScrollHelper
import com.mardous.booming.ui.component.base.AbsSlidingMusicPanelActivity
import com.mardous.booming.ui.screen.library.search.SearchFragment
import com.mardous.booming.ui.screen.update.UpdateDialog
import com.mardous.booming.ui.screen.update.UpdateSearchResult
import com.mardous.booming.ui.screen.update.UpdateViewModel
import com.mardous.booming.util.Preferences
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * @author Christians M. A. (mardous)
 */
class MainActivity : AbsSlidingMusicPanelActivity(), MediaController.Listener {

    private val updateViewModel: UpdateViewModel by viewModel()
    private val streamingAuthViewModel: StreamingAuthViewModel by viewModel()
    private val mediaEventBus: MediaEventBus by inject()

    private val keyguard by lazy { getSystemService<KeyguardManager>()!! }

    /** From when the screen is turned off until the phone is unlocked. */
    private var isLockSession = false
    /** Whether the app was being used when that began. If not, it must be gone when the phone is unlocked. */
    private var wasInFront = false
    private var isPlayerOverLockScreen = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!Preferences.showOnLockScreen) return
            if (intent.action == Intent.ACTION_USER_PRESENT) {
                if (isLockSession && !wasInFront) moveTaskToBack(true)
                isLockSession = false
                isPlayerOverLockScreen = false
                return
            }
            if (!isLockSession) {
                isLockSession = true
                wasInFront = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            }
            // Only the player is for the lock screen, and not the library.
            val hasPlayer = playerViewModel.queue.isNotEmpty()
            setShownWhenLocked(hasPlayer)
            if (hasPlayer && wasInFront) {
                isPlayerOverLockScreen = true
                expandPanel()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (intent?.action == ACTION_SHOW_ON_LOCK_SCREEN) setShownWhenLocked(true)
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) },
            // Only the system may send these; that it is unlocked, it says through another app.
            ContextCompat.RECEIVER_EXPORTED
        )
        title = null

        updateTabs()
        setupNavigationController()

        val shortcutManager = getSystemService<ShortcutManager>()
        shortcutManager?.removeDynamicShortcuts(OLD_SHORTCUT_IDS)

        streamingAuthViewModel.authState.value

        prepareUpdateViewModel()
    }

    override fun onResume() {
        super.onResume()
        LockScreenPlayer.hide(this)
        // While the phone is unlocked this is for the next time that it is locked.
        if (!keyguard.isKeyguardLocked) setShownWhenLocked(Preferences.showOnLockScreen)
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(screenReceiver)
    }

    private fun setShownWhenLocked(isShown: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(isShown)
        } else if (isShown) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
    }

    /** The screen was turned on while music plays: see [LockScreenPlayer]. */
    private fun showOnLockScreen() {
        if (!keyguard.isKeyguardLocked) return
        setShownWhenLocked(true)
        if (!isLockSession) {
            isLockSession = true
            wasInFront = false
        }
        lifecycleScope.launch {
            // A new activity has to hear of the queue first.
            playerViewModel.queueFlow.first { it.isNotEmpty() }
            isPlayerOverLockScreen = true
            expandPanel()
        }
    }

    /** What is under the player on a locked phone is the lock screen. */
    override fun onPanelCollapsed() {
        super.onPanelCollapsed()
        if (!isPlayerOverLockScreen) return
        isPlayerOverLockScreen = false
        if (!keyguard.isKeyguardLocked) return
        if (wasInFront) setShownWhenLocked(false) else moveTaskToBack(true)
    }

    override fun onConnected(controller: MediaController) {
        super.onConnected(controller)
        intent?.let { handlePlaybackIntent(it, true) }
    }

    @OptIn(UnstableApi::class)
    override fun onCustomCommand(
        controller: MediaController,
        command: SessionCommand,
        args: Bundle
    ): ListenableFuture<SessionResult> {
        val sessionResult = when (command.customAction) {
            Playback.EVENT_MEDIA_CONTENT_CHANGED -> {
                mediaEventBus.postEvent(MediaEvent.MediaContentChanged)
                SessionResult(SessionResult.RESULT_SUCCESS)
            }

            Playback.EVENT_FAVORITE_CONTENT_CHANGED -> {
                mediaEventBus.postEvent(MediaEvent.FavoriteContentChanged)
                SessionResult(SessionResult.RESULT_SUCCESS)
            }

            Playback.EVENT_PLAYBACK_STARTED -> {
                mediaEventBus.postEvent(MediaEvent.PlaybackStarted)
                SessionResult(SessionResult.RESULT_SUCCESS)
            }

            Playback.EVENT_PLAYBACK_RESTORED -> {
                mediaEventBus.postEvent(MediaEvent.PlaybackRestored)
                SessionResult(SessionResult.RESULT_SUCCESS)
            }

            else -> SessionResult(SessionError.ERROR_NOT_SUPPORTED)
        }
        return Futures.immediateFuture(sessionResult)
    }

    fun scanAllPaths() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.scan_media)
            .setMessage(R.string.scan_media_message)
            .setPositiveButton(R.string.scan_media_positive) { _, _ ->
                libraryViewModel.scanAllPaths(this).observe(this) {
                    // TODO show detailed info about scanned songs
                    showToast(R.string.scan_finished)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .showAccent()
    }

    private fun setupNavigationController() {
        val navController = whichFragment<NavHostFragment>(R.id.fragment_container).navController
        val navInflater = navController.navInflater
        val navGraph = navInflater.inflate(R.navigation.graph_main)

        val categoryInfo: CategoryInfo = Preferences.libraryCategories.first { it.visible }
        if (categoryInfo.visible) {
            val lastPage = Preferences.lastPage
            if (!navGraph.isValidCategory(lastPage)) {
                Preferences.lastPage = categoryInfo.category.id
                navGraph.setStartDestination(categoryInfo.category.id)
            } else {
                navGraph.setStartDestination(
                    if (Preferences.isRememberLastPage) {
                        lastPage.let {
                            if (it == 0) {
                                categoryInfo.category.id
                            } else {
                                it
                            }
                        }
                    } else categoryInfo.category.id
                )
            }
        }

        navController.graph = navGraph
        navigationView.setupWithNavController(navController)
        // Scroll Fragment to top
        navigationView.setOnItemReselectedListener {
            currentFragment(R.id.fragment_container).apply {
                if (this is IScrollHelper) {
                    scrollToTop()
                }
            }
        }

        navController.addOnDestinationChangedListener { _, destination, _ ->
            if (destination.id == navGraph.startDestinationId) {
                currentFragment(R.id.fragment_container)?.enterTransition = null
            }
            if (destination.navigatorName == "dialog") {
                return@addOnDestinationChangedListener
            }
            // The fragment that is left: the new one is only added after this.
            currentFragment(R.id.fragment_container)?.leaveFor(isTopLevel = false)
            when (destination.id) {
                R.id.nav_home,
                R.id.nav_discover,
                R.id.nav_songs,
                R.id.nav_albums,
                R.id.nav_artists,
                R.id.nav_folders,
                R.id.nav_playlists,
                R.id.nav_genres,
                R.id.nav_years -> {
                    currentFragment(R.id.fragment_container)?.leaveFor(isTopLevel = true)
                    // Save the last tab
                    if (Preferences.isRememberLastPage) {
                        saveTab(destination.id)
                    }
                    // Show Bottom Navigation Bar
                    setBottomNavVisibility(visible = true, animate = true)
                }

                R.id.nav_queue,
                R.id.nav_lyrics_editor,
                R.id.nav_play_info,
                R.id.nav_about -> {
                    setBottomNavVisibility(visible = false, hideBottomSheet = true)
                }

                else -> setBottomNavVisibility(visible = false, animate = true) // Hide Bottom Navigation Bar
            }
        }
    }

    private fun saveTab(id: Int) {
        if (Preferences.libraryCategories.firstOrNull { it.category.id == id }?.visible == true) {
            Preferences.lastPage = id
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handlePlaybackIntent(intent, false)
    }

    @Suppress("DEPRECATION")
    private fun handlePlaybackIntent(intent: Intent, canRestorePlayback: Boolean) {
        when (intent.action) {
            ACTION_SHOW_ON_LOCK_SCREEN -> {
                showOnLockScreen()
                setIntent(Intent())
            }

            ACTION_SHOW_CONTENT -> {
                intent.getStringExtra(EXTRA_CONTENT_TYPE)?.toEnum<ContentType>()?.let { type ->
                    whichFragment<NavHostFragment>(R.id.fragment_container).navController
                        .navigate(R.id.nav_detail_list, detailArgs(type))
                }
                setIntent(Intent())
            }

            APP_SHORTCUT_LAST_ADDED -> {
                playerViewModel.playMediaId(MediaIDs.LAST_ADDED, queueName = getString(R.string.last_added_label))
                ShortcutManagerCompat.reportShortcutUsed(this, "last_added")
                setIntent(Intent())
            }
            APP_SHORTCUT_TOP_TRACKS -> {
                playerViewModel.playMediaId(MediaIDs.TOP_TRACKS, queueName = getString(R.string.top_tracks_label))
                ShortcutManagerCompat.reportShortcutUsed(this, "top_tracks")
                setIntent(Intent())
            }
            APP_SHORTCUT_SHUFFLE -> {
                playerViewModel.playMediaId(MediaIDs.SONGS, true, ALL_SONGS_QUEUE)
                ShortcutManagerCompat.reportShortcutUsed(this, "shuffle_all")
                setIntent(Intent())
            }
            APP_SHORTCUT_FAVORITES -> {
                playerViewModel.playMediaId(MediaIDs.FAVORITES, true, getString(R.string.favorites_label))
                ShortcutManagerCompat.reportShortcutUsed(this, "favorites")
                setIntent(Intent())
            }

            Intent.ACTION_SEARCH -> {
                val query = intent.getStringExtra(SearchManager.QUERY)
                whichFragment<NavHostFragment>(R.id.fragment_container).navController
                    .navigate(
                        R.id.nav_search,
                        Bundle().apply { putString(SearchFragment.QUERY, query) }
                    )
                setIntent(Intent())
            }

            MediaStore.INTENT_ACTION_MEDIA_SEARCH,
            MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                SearchQueryProvider.handleSearchIntent(intent) { mainQuery, subQueries ->
                    if (mainQuery == null) {
                        showToast(R.string.invalid_search_params)
                    } else {
                        if (intent.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
                            playerViewModel.playMediaItem(
                                MediaItem.Builder()
                                    .setRequestMetadata(
                                        MediaItem.RequestMetadata.Builder()
                                            .setSearchQuery(mainQuery)
                                            .setExtras(subQueries)
                                            .build()
                                    )
                                    .build()
                            )
                        } else {
                            whichFragment<NavHostFragment>(R.id.fragment_container).navController
                                .navigate(
                                    R.id.nav_search,
                                    Bundle().apply { putString(SearchFragment.QUERY, mainQuery) }
                                )
                        }
                    }
                }
            }

            else -> {
                libraryViewModel.handleIntent(intent).observe(this) { result ->
                    if (result.handled) {
                        if (result.songs.isNotEmpty()) {
                            playerViewModel.openQueue(
                                queue = result.songs,
                                position = result.position,
                                shuffleMode = OpenShuffleMode.Off
                            )
                        }
                        setIntent(Intent())
                    } else if (canRestorePlayback) {
                        playerViewModel.restorePlayback()
                    }
                    if (result.failed) {
                        showToast(R.string.unplayable_file)
                    }
                }
            }
        }
    }

    private fun prepareUpdateViewModel() {
        updateViewModel.run {
            updateEventObservable.observe(this@MainActivity) { event ->
                event.getContentIfNotConsumed()?.let { result ->
                    when (result.state) {
                        UpdateSearchResult.State.Completed -> {
                            val release = result.data ?: return@let
                            if (result.wasFromUser || release.isDownloadable(this@MainActivity)) {
                                val existingDialog = supportFragmentManager.findFragmentByTag("UPDATE_FOUND")
                                if (existingDialog == null) {
                                    UpdateDialog().show(supportFragmentManager, "UPDATE_FOUND")
                                }
                            }
                        }
                        UpdateSearchResult.State.Failed -> {
                            if (result.wasFromUser) {
                                showToast(R.string.could_not_check_for_updates)
                            }
                        }
                        else -> {}
                    }
                }
            }
            updateEvent?.peekContent().let { updateState ->
                if (updateState == null || updateState.state == UpdateSearchResult.State.Idle) {
                    // An update that was downloaded, or is being, is offered until it is installed.
                    if (NetworkFeature.Updater.isAvailable || Preferences.lastUpdateId != -1L) {
                        searchForUpdate(false)
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_SHOW_ON_LOCK_SCREEN = "com.mardous.booming.action.SHOW_ON_LOCK_SCREEN"
        const val ACTION_SHOW_CONTENT = "com.mardous.booming.action.SHOW_CONTENT"
        const val EXTRA_CONTENT_TYPE = "com.mardous.booming.extra.CONTENT_TYPE"

        private const val APP_SHORTCUT_LAST_ADDED = "com.mardous.booming.shortcut.LAST_ADDED"
        private const val APP_SHORTCUT_TOP_TRACKS = "com.mardous.booming.shortcut.TOP_TRACKS"
        private const val APP_SHORTCUT_SHUFFLE = "com.mardous.booming.shortcut.SHUFFLE"
        private const val APP_SHORTCUT_FAVORITES = "com.mardous.booming.shortcut.FAVORITES"

        private val OLD_SHORTCUT_IDS = listOf(
            "com.mardous.booming.appshortcuts.id.last_added",
            "com.mardous.booming.appshortcuts.id.top_tracks",
            "com.mardous.booming.appshortcuts.id.shuffle_all",
        )
    }
}