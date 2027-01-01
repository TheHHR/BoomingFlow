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

package com.mardous.booming.util

import com.mardous.booming.data.model.Album
import android.content.Context
import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.navigation.NavigationBarView.LabelVisibility
import com.mardous.booming.ui.screen.library.playlists.LibraryFilter
import com.mardous.booming.ui.screen.library.playlists.LibrarySection
import com.mardous.booming.R
import com.mardous.booming.core.model.CategoryInfo
import com.mardous.booming.core.model.Cutoff
import com.mardous.booming.core.model.action.FolderAction
import com.mardous.booming.core.model.action.NowPlayingAction
import com.mardous.booming.core.model.action.QueueClearingBehavior
import com.mardous.booming.core.model.action.SongClickBehavior
import com.mardous.booming.core.model.player.MetadataField
import com.mardous.booming.core.model.player.PlayerColorSchemeMode
import com.mardous.booming.core.model.shuffle.GroupShuffleMode
import com.mardous.booming.core.model.theme.AppTheme
import com.mardous.booming.extensions.files.getCanonicalPathSafe
import com.mardous.booming.extensions.hasQ
import com.mardous.booming.extensions.intRes
import com.mardous.booming.extensions.utilities.calendarSingleton
import com.mardous.booming.extensions.utilities.collapseSpaces
import com.mardous.booming.extensions.utilities.deserialize
import com.mardous.booming.extensions.utilities.getCutoffTimeMillis
import com.mardous.booming.extensions.utilities.serialize
import com.mardous.booming.extensions.utilities.toEnum
import com.mardous.booming.ui.component.views.TopAppBarLayout
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File

/**
 * @author Christians M. A. (mardous)
 */
object Preferences : KoinComponent {

    private val preferences: SharedPreferences by inject()
    private val context: android.content.Context by inject()

    private fun appContext(): android.content.Context = context.applicationContext

    fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) {
        preferences.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener)
    }

    var onboardShown: Boolean
        get() = preferences.getBoolean("onboard_shown", false)
        set(value) = preferences.edit { putBoolean("onboard_shown", value) }

    var requestedPermissions: Set<String>
        get() = preferences.getStringSet("requested_permissions", emptySet()).orEmpty()
        set(value) = preferences.edit { putStringSet("requested_permissions", value) }

    fun getGeneralTheme(isBlackMode: Boolean): String {
        return if (isBlackMode) {
            GeneralTheme.BLACK
        } else {
            preferences.requireString(GENERAL_THEME, GeneralTheme.AUTO)
        }
    }

    var generalTheme: String
        get() = getGeneralTheme(blackTheme)
        set(value) = preferences.edit { putString(GENERAL_THEME, value) }

    /** The stored theme selection, ignoring the Pure Black override. */
    val storedGeneralTheme: String
        get() = preferences.requireString(GENERAL_THEME, GeneralTheme.AUTO)

    fun getThemeMode(themeName: String) = when (themeName) {
        GeneralTheme.LIGHT -> AppTheme.Mode.Light
        GeneralTheme.DARK -> AppTheme.Mode.Dark
        GeneralTheme.BLACK -> AppTheme.Mode.Black
        else -> AppTheme.Mode.FollowSystem
    }

    fun getDayNightMode(themeName: String = generalTheme) = when (themeName) {
        GeneralTheme.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
        GeneralTheme.DARK,
        GeneralTheme.BLACK -> AppCompatDelegate.MODE_NIGHT_YES
        else -> if (hasQ()) {
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        } else {
            AppCompatDelegate.MODE_NIGHT_AUTO_BATTERY
        }
    }

    var blackTheme: Boolean
        get() = preferences.getBoolean(BLACK_THEME, false)
        set(value) = preferences.edit { putBoolean(BLACK_THEME, value) }

    val followPlayerColor: Boolean
        get() = preferences.getBoolean(FOLLOW_PLAYER_COLOR, true)

    val isCustomFont: Boolean
        get() = preferences.getBoolean(USE_CUSTOM_FONT, true)

    /**
     * Whether the Library tab shows the Spotify library. When off, the tab is local-only.
     */
    val showSpotifyLibraryInPlaylists: Boolean
        get() = preferences.getBoolean(SHOW_SPOTIFY_LIBRARY_IN_PLAYLISTS, true)

    /** What the Library tab shows when it opens. */
    val defaultLibraryFilter: LibraryFilter
        get() = LibraryFilter.of(preferences.getString(DEFAULT_LIBRARY_FILTER, null))

    var collapsedLibrarySections: Set<LibrarySection>
        get() = preferences.getStringSet(COLLAPSED_LIBRARY_SECTIONS, null).orEmpty().let { names ->
            LibrarySection.entries.filterTo(mutableSetOf()) { it.name in names }
        }
        set(value) = preferences.edit {
            putStringSet(COLLAPSED_LIBRARY_SECTIONS, value.mapTo(mutableSetOf()) { it.name })
        }

    /** Whether a favorite also becomes a like on the Spotify account. */
    val likeOnSpotify: Boolean
        get() = preferences.getBoolean(LIKE_ON_SPOTIFY, false)

    val appBarMode: TopAppBarLayout.AppBarMode
        get() = TopAppBarLayout.AppBarMode.SIMPLE

    /**
     * Tokens that split multi-artist names ("A feat. B", "A & B") into a
     * main artist and collaborators. Letter tokens match with word-ish
     * boundaries ("feat" also matches "featuring"); everything else is a
     * literal separator. Default mirrors the historic built-in behavior.
     */
    val defaultArtistSeparators: List<String>
        get() = listOf(",", "/", ";", "feat", "ft", "with", " x ")

    var artistSeparators: List<String>
        get() = preferences.nullString(ARTIST_SEPARATORS)
            .deserialize(defaultArtistSeparators)
            // Stored lists from before the spaced-token support keep the
            // bare "x" token; surface it as " x " so the dialog and
            // summary show the explicit form (split behavior identical).
            .map { if (it.equals("x", ignoreCase = true)) " x " else it }
        set(value) = preferences.edit {
            putString(ARTIST_SEPARATORS, value.serialize())
        }

    val artistSeparatorsRaw: String?
        get() = preferences.nullString(ARTIST_SEPARATORS)

    /**
     * Artist-name fragments that must never be split, even when they
     * contain an active separator ("JAY-Z" with "-" enabled).
     */
    var artistSeparatorExceptions: List<String>
        get() = preferences.nullString(ARTIST_SEPARATOR_EXCEPTIONS).deserialize(emptyList<String>())
        set(value) = preferences.edit {
            putString(ARTIST_SEPARATOR_EXCEPTIONS, value.serialize())
        }

    val artistSeparatorExceptionsRaw: String?
        get() = preferences.nullString(ARTIST_SEPARATOR_EXCEPTIONS)

    var recentSearches: List<String>
        get() = preferences.nullString(RECENT_SEARCHES).deserialize(emptyList<String>())
        set(value) = preferences.edit { putString(RECENT_SEARCHES, value.serialize()) }

    /**
     * Artist entries hidden from the artists page ("Not artist" action).
     * Matching is case-insensitive on the trimmed name.
     */
    var ignoredArtists: List<String>
        get() = preferences.nullString(IGNORED_ARTISTS).deserialize(emptyList<String>())
        set(value) = preferences.edit {
            putString(IGNORED_ARTISTS, value.serialize())
        }

    fun addIgnoredArtists(names: Collection<String>) {
        if (names.isEmpty()) return
        val updated = ignoredArtists + names.map { it.trim() }
        ignoredArtists = updated.distinctBy { it.lowercase() }
    }

    // Asked for every song while the artists are listed: the text is parsed once per change.
    private var ignoredArtistsCache: Pair<String?, Set<String>>? = null
    private var ignoredAlbumsCache: Pair<String?, Set<String>>? = null

    private fun Pair<String?, Set<String>>?.orParse(raw: String?) = takeIf { it?.first == raw }
        ?: (raw to raw.deserialize(emptyList<String>()).mapTo(HashSet()) { it.lowercase() })

    fun isIgnoredArtist(name: String): Boolean {
        val cache = ignoredArtistsCache.orParse(preferences.nullString(IGNORED_ARTISTS))
        ignoredArtistsCache = cache
        return name.trim().lowercase() in cache.second
    }

    /**
     * Albums that are hidden from the album lists ("Not an album"), as [albumKey]. A name alone,
     * typed in the settings, hides every album of that name.
     */
    var ignoredAlbums: List<String>
        get() = preferences.nullString(IGNORED_ALBUMS).deserialize(emptyList<String>())
        set(value) = preferences.edit { putString(IGNORED_ALBUMS, value.serialize()) }

    fun addIgnoredAlbums(albums: Collection<Album>) {
        ignoredAlbums = (ignoredAlbums + albums.map { albumKey(it) }).distinctBy { it.lowercase() }
    }

    fun isIgnoredAlbum(album: Album): Boolean {
        val cache = ignoredAlbumsCache.orParse(preferences.nullString(IGNORED_ALBUMS))
        ignoredAlbumsCache = cache
        if (cache.second.isEmpty()) return false
        return albumKey(album).lowercase() in cache.second || album.name.trim().lowercase() in cache.second
    }

    private fun albumKey(album: Album) =
        "${album.name.trim()} \u2022 ${album.albumArtistName?.takeIf { it.isNotBlank() } ?: album.artistName}"

    private fun normalizeArtistAliasName(name: String): String =
        // collapseSpaces() uses the app-wide precompiled whitespace regex;
        // a fresh toRegex() per call compiled thousands of times per
        // artists-list build and was the merge-feature slowdown.
        name.collapseSpaces()

    private fun normalizeArtistAliases(raw: Map<String, String>): Map<String, String> {
        val cleaned = raw.mapNotNull { (alias, canonical) ->
            val a = normalizeArtistAliasName(alias)
            val c = normalizeArtistAliasName(canonical)
            if (a.isEmpty() || c.isEmpty() || a.equals(c, ignoreCase = true)) null
            else a to c
        }.toMap()
        // Follow chains at read time, but drop pure cycles so lookups
        // always terminate on the first repeated name.
        return cleaned.filterKeys { alias ->
            var current: String? = alias
            val seen = HashSet<String>()
            while (current != null && seen.add(current.lowercase())) {
                current = cleaned.entries.firstOrNull {
                    it.key.equals(current, ignoreCase = true)
                }?.value
                if (current != null && current.equals(alias, ignoreCase = true)) return@filterKeys false
            }
            true
        }
    }

    /**
     * User-defined artist aliases: alias spelling -> canonical display
     * name. Merging "djali" into "DJ ALI" stores "djali" -> "DJ ALI";
     * the artists list, detail lookup and cover art then treat both
     * spellings as the canonical entry, no tag edits involved.
     *
     * Both sides are normalized on the way in (trimmed, inner spaces
     * collapsed) so case drift ("DJ ALI" vs "Dj Ali") can't split the
     * entry, and aliases pointing at another alias follow the chain to
     * the final canonical name.
     *
     * Parsed once per stored-string change and cached in memory: the
     * artists list resolves an alias per song part, so re-reading and
     * re-parsing the JSON map on every call is what made the page slow.
     */
    var artistAliases: Map<String, String>
        get() {
            val raw = preferences.nullString(ARTIST_ALIASES)
            artistAliasesCache?.let { (cachedRaw, map) ->
                if (cachedRaw == raw) return map
            }
            val parsed = raw.deserialize(emptyMap<String, String>())
            val normalized = normalizeArtistAliases(parsed)
            artistAliasesCache = raw to normalized
            if (normalized != parsed && parsed.isNotEmpty()) {
                // One-time migration: persist the normalized shape so
                // future reads skip this pass entirely.
                val serialized = normalized.serialize()
                preferences.edit { putString(ARTIST_ALIASES, serialized) }
                artistAliasesCache = serialized to normalized
            }
            return normalized
        }
        set(value) {
            val normalized = normalizeArtistAliases(value)
            val serialized = normalized.serialize()
            preferences.edit { putString(ARTIST_ALIASES, serialized) }
            artistAliasesCache = serialized to normalized
        }

    private var artistAliasesCache: Pair<String?, Map<String, String>>? = null

    fun addArtistAlias(alias: String, canonical: String) {
        val a = normalizeArtistAliasName(alias)
        val c = normalizeArtistAliasName(canonical)
        if (a.isEmpty() || c.isEmpty()) return
        if (a.equals(c, ignoreCase = true)) {
            removeArtistAlias(a)
            return
        }
        // Pointing an existing canonical at another entry would orphan
        // its aliases: re-point them at the new target instead.
        val repointed = artistAliases.mapValues { (_, target) ->
            if (target.equals(a, ignoreCase = true)) c else target
        }
        artistAliases = repointed.filterKeys { !it.equals(a, ignoreCase = true) } + (a to c)
    }

    fun removeArtistAlias(alias: String) {
        val normalized = normalizeArtistAliasName(alias)
        val before = artistAliases
        artistAliases = before.filterKeys { it.lowercase() != normalized.lowercase() }
        // Evict the persisted cover-art URL keyed under the alias so a
        // stale picture can't outlive the unmerge.
        if (before.keys.any { it.lowercase() == normalized.lowercase() }) {
            com.mardous.booming.online.data.spotify.SpotifyPrefs.removeArtistImageUrl(
                appContext(), normalized.lowercase()
            )
        }
    }

    /**
     * Canonical display name for a spelling: the alias target when the
     * spelling is a known alias (case-insensitive, chains followed),
     * otherwise the normalized spelling itself.
     */
    fun canonicalArtistName(name: String): String {
        val normalized = normalizeArtistAliasName(name)
        var current = normalized
        repeat(ARTIST_ALIAS_MAX_CHAIN) {
            val next = artistAliases.entries.firstOrNull {
                it.key.equals(current, ignoreCase = true)
            }?.value ?: return current
            if (next.equals(current, ignoreCase = true)) return current
            current = next
        }
        return current
    }

    var libraryCategories: List<CategoryInfo>
        get() {
            val stored: List<CategoryInfo> = preferences.nullString(LIBRARY_CATEGORIES)
                .deserialize(getDefaultLibraryCategoryInfos())
            val missing = CategoryInfo.Category.entries
                .filter { category -> stored.none { it.category == category } }
            return if (missing.isEmpty()) stored else stored + missing.map { CategoryInfo(it, false) }
        }
        set(categories) = preferences.edit { putString(LIBRARY_CATEGORIES, categories.serialize()) }

    /**
     * Tabs shown on a fresh install, in bottom-bar order: Home, Songs,
     * Playlists, Folders, Discover. Everything else stays available but
     * hidden in the Library categories settings.
     */
    fun getDefaultLibraryCategoryInfos() = listOf(
        CategoryInfo(CategoryInfo.Category.Home, true),
        CategoryInfo(CategoryInfo.Category.Songs, true),
        CategoryInfo(CategoryInfo.Category.Playlists, true),
        CategoryInfo(CategoryInfo.Category.Folders, true),
        CategoryInfo(CategoryInfo.Category.Discover, true),
        CategoryInfo(CategoryInfo.Category.Albums, false),
        CategoryInfo(CategoryInfo.Category.Artists, false),
        CategoryInfo(CategoryInfo.Category.Genres, false),
        CategoryInfo(CategoryInfo.Category.Years, false)
    )

    val isRememberLastPage: Boolean
        get() = preferences.getBoolean(REMEMBER_LAST_PAGE, true)

    var lastPage: Int
        get() = preferences.getInt(LAST_PAGE, 0)
        set(value) = preferences.edit { putInt(LAST_PAGE, value) }

    @LabelVisibility
    val bottomTitlesMode: Int
        get() = when (preferences.nullString(TAB_TITLES_MODE)) {
            BottomTitlesMode.SELECTED -> NavigationBarView.LABEL_VISIBILITY_SELECTED
            BottomTitlesMode.LABELED -> NavigationBarView.LABEL_VISIBILITY_LABELED
            BottomTitlesMode.UNLABELED -> NavigationBarView.LABEL_VISIBILITY_UNLABELED
            else -> NavigationBarView.LABEL_VISIBILITY_SELECTED
        }

    val holdTabToSearch: Boolean
        get() = preferences.getBoolean(HOLD_TAB_TO_SEARCH, true)

    val ignoreArticlesWhenSorting: Boolean
        get() = preferences.getBoolean(IGNORE_ARTICLES_WHEN_SORTING, false)

    var horizontalArtistAlbums: Boolean
        get() = preferences.getBoolean(HORIZONTAL_ARTIST_ALBUMS, true)
        set(value) = preferences.edit { putBoolean(HORIZONTAL_ARTIST_ALBUMS, value) }

    var compactAlbumSongView: Boolean
        get() = preferences.getBoolean(COMPACT_ALBUM_SONG_VIEW, false)
        set(value) = preferences.edit { putBoolean(COMPACT_ALBUM_SONG_VIEW, value) }

    var compactArtistSongView: Boolean
        get() = preferences.getBoolean(COMPACT_ARTIST_SONG_VIEW, false)
        set(value) = preferences.edit { putBoolean(COMPACT_ARTIST_SONG_VIEW, value) }

    val nowPlayingColorSchemeMode: PlayerColorSchemeMode
        get() {
            // Migrate the old per-style key ("player_expressive_color_scheme")
            // to the single key on first read.
            val legacy = preferences.nullString(LEGACY_COLOR_SCHEME_KEY)
            val schemeName = preferences.nullString(PLAYER_COLOR_SCHEME)
                ?: legacy
                ?: PlayerColorSchemeMode.Spatial.name
            val mode = schemeName.toEnum<PlayerColorSchemeMode>()
            return mode ?: PlayerColorSchemeMode.Spatial
        }

    fun setNowPlayingColorSchemeMode(schemeMode: PlayerColorSchemeMode) {
        when (schemeMode) {
            PlayerColorSchemeMode.AppTheme,
            PlayerColorSchemeMode.MaterialYou,
            PlayerColorSchemeMode.Spatial,
            PlayerColorSchemeMode.Blur -> preferences.edit {
                putString(PLAYER_COLOR_SCHEME, schemeMode.name)
                putString(LEGACY_COLOR_SCHEME_KEY, schemeMode.name)
            }
        }
    }

    val extraControls: Boolean
        get() = preferences.getBoolean(ADD_EXTRA_CONTROLS, false)

    val squigglySeekBar: Boolean
        get() = preferences.getBoolean(SQUIGGLY_SEEK_BAR, true)

    /**
     * Quality used for downloads: "High" = Opus ~160 kbps (.opus),
     * "AAC Only" = best AAC (256 kbps when offered, else 128, .m4a),
     * "Data Saver" = lowest AAC (~48 kbps, .m4a).
     */
    val downloadQuality: String
        get() = preferences.getString(DOWNLOAD_QUALITY, "High") ?: "High"

    val showOnLockScreen: Boolean
        get() = preferences.getBoolean(SHOW_ON_LOCK_SCREEN, false)

    val swipeDownToDismiss: Boolean
        get() = preferences.getBoolean(SWIPE_DOWN_TO_DISMISS, false)

    var showLyricsOnCover: Boolean
        get() = preferences.getBoolean(LYRICS_ON_COVER, false)
        set(value) = preferences.edit { putBoolean(LYRICS_ON_COVER, value) }

    val swipeOnCover: Boolean
        get() = preferences.getBoolean(SWIPE_ON_COVER, true)

    val miniPlayerSwipeToSkip: Boolean
        get() = preferences.getBoolean(MINI_PLAYER_SWIPE_TO_SKIP, true)

    fun getNowPlayingImageCornerRadius(context: Context): Int =
        preferences.getInt(NOW_PLAYING_IMAGE_CORNER_RADIUS, context.intRes(R.integer.now_playing_corner_radius))

    val isCarouselEffect: Boolean
        get() = preferences.getBoolean(CAROUSEL_EFFECT, false)

    val coverSingleTapAction: NowPlayingAction
        get() = preferences.enumValue(COVER_SINGLE_TAP_ACTION, NowPlayingAction.TogglePlayState)

    val coverDoubleTapAction: NowPlayingAction
        get() = preferences.enumValue(COVER_DOUBLE_TAP_ACTION, NowPlayingAction.WebSearch)

    val coverLeftDoubleTapAction: NowPlayingAction
        get() = preferences.enumValue(COVER_LEFT_DOUBLE_TAP_ACTION, NowPlayingAction.SeekBackward)

    val coverRightDoubleTapAction: NowPlayingAction
        get() = preferences.enumValue(COVER_RIGHT_DOUBLE_TAP_ACTION, NowPlayingAction.SeekForward)

    val coverLongPressAction: NowPlayingAction
        get() = preferences.enumValue(COVER_LONG_PRESS_ACTION, NowPlayingAction.SleepTimer)

    val animateControls: Boolean
        get() = preferences.getBoolean(ANIMATE_PLAYER_CONTROL, true)

    val enableScrollingText: Boolean
        get() = preferences.getBoolean(ENABLE_SCROLLING_TEXT, false)

    val displayAlbumTitle
        get() = preferences.getBoolean(DISPLAY_ALBUM_TITLE, true)

    val displayExtraInfo: Boolean
        get() = preferences.getBoolean(DISPLAY_EXTRA_INFO, true)

    fun getExtraInfoContent(key: String, defaultContent: List<MetadataField>) =
        preferences.nullString(key).deserialize(defaultContent)

    fun setExtraInfoContent(key: String, newContent: List<MetadataField>) {
        preferences.edit { putString(key, newContent.serialize()) }
    }

    fun getDefaultNowPlayingInfo(): List<MetadataField> =
        MetadataField.Content.entries.map { content ->
            MetadataField(
                content,
                content == MetadataField.Content.Genre ||
                        content == MetadataField.Content.Bitrate
            )
        }

    var preferRemainingTime: Boolean
        get() = preferences.getBoolean(PREFER_REMAINING_TIME, false)
        set(value) = preferences.edit { putBoolean(PREFER_REMAINING_TIME, value) }

    var preferAlbumArtistName: Boolean
        get() = preferences.getBoolean(PREFER_ALBUM_ARTIST_NAME, false)
        set(value) = preferences.edit { putBoolean(PREFER_ALBUM_ARTIST_NAME, value) }

    var clearQueueAction: QueueClearingBehavior
        get() = preferences.enumValueByOrdinal(ON_CLEAR_QUEUE_ACTION, QueueClearingBehavior.RemoveAllSongs)
        set(value) = preferences.edit { putInt(ON_CLEAR_QUEUE_ACTION, value.ordinal) }

    var songClickAction: SongClickBehavior
        get() = preferences.enumValueByOrdinal(ON_SONG_CLICK_ACTION, SongClickBehavior.PlayWholeList)
        set(value) = preferences.edit { putInt(ON_SONG_CLICK_ACTION, value.ordinal) }

    val playOptionAlwaysVisible: Boolean
        get() = preferences.getBoolean(PLAY_OPTION_ALWAYS_VISIBLE, false)

    val playOptionClickBehavior: SongClickBehavior
        get() = if (preferences.getBoolean(PLAY_OPTION_PLAYS_WHOLE_LIST, false)) {
            SongClickBehavior.PlayWholeList
        } else {
            SongClickBehavior.PlayOnlyThisSong
        }

    val playAllSongsWhenSearching: Boolean
        get() = preferences.getBoolean(PLAY_ALL_SONGS_WHEN_SEARCHING, false)

    val albumShuffleMode: GroupShuffleMode
        get() = getGroupShuffleMode(ALBUM_SHUFFLE_MODE, SelectedShuffleMode.SHUFFLE_ALBUMS)

    val artistShuffleMode: GroupShuffleMode
        get() = getGroupShuffleMode(ARTIST_SHUFFLE_MODE, SelectedShuffleMode.SHUFFLE_ALL)

    private fun getGroupShuffleMode(key: String, default: String) =
        when(preferences.requireString(key, default)) {
            SelectedShuffleMode.SHUFFLE_ARTISTS,
            SelectedShuffleMode.SHUFFLE_ALBUMS -> GroupShuffleMode.ByGroup
            SelectedShuffleMode.SHUFFLE_SONGS -> GroupShuffleMode.BySong
            else -> GroupShuffleMode.FullRandom
        }

    fun isResumeOnConnect(bluetooth: Boolean) = when {
        bluetooth -> preferences.getBoolean(RESUME_ON_BLUETOOTH_CONNECT, false)
        else -> preferences.getBoolean(RESUME_ON_CONNECT, false)
    }

    fun isPauseOnDisconnect(bluetooth: Boolean) = when {
        bluetooth -> preferences.getBoolean(PAUSE_ON_BLUETOOTH_DISCONNECT, false)
        else -> preferences.getBoolean(PAUSE_ON_DISCONNECT, false)
    }

    var onlyAlbumArtists: Boolean
        get() = preferences.getBoolean(ONLY_ALBUM_ARTISTS, true)
        set(value) = preferences.edit { putBoolean(ONLY_ALBUM_ARTISTS, value) }

    val trashMusicFiles: Boolean
        get() = preferences.getBoolean(TRASH_MUSIC_FILES, false)

    val recursiveFolderActions: Set<FolderAction>
        get() {
            val notNullSet = mutableSetOf<FolderAction>()
            preferences.getStringSet(RECURSIVE_FOLDER_ACTIONS, null)
                ?.mapNotNullTo(notNullSet) { string ->
                    FolderAction.entries.firstOrNull { it.preferenceValue == string }
                }
            return notNullSet
        }

    fun getLastAddedCutoff(context: Context): Cutoff =
        getCutoff(context, LAST_ADDED_CUTOFF, true)

    fun getHistoryCutoff(context: Context): Cutoff =
        getCutoff(context, HISTORY_CUTOFF)

    private fun getCutoff(
        context: Context,
        preferenceKey: String,
        asSeconds: Boolean = false
    ): Cutoff {
        val cutoff = preferences.requireString(preferenceKey, "")
        val description = when (cutoff) {
            PlaylistCutoff.TODAY -> context.getString(R.string.today)
            PlaylistCutoff.YESTERDAY -> context.getString(R.string.yesterday)
            PlaylistCutoff.THIS_WEEK -> context.getString(R.string.this_week)
            PlaylistCutoff.PAST_THREE_MONTHS -> context.getString(R.string.past_three_months)
            PlaylistCutoff.THIS_YEAR -> context.getString(R.string.this_year)
            PlaylistCutoff.THIS_MONTH -> context.getString(R.string.this_month)
            else -> context.getString(R.string.this_month)
        }
        val interval = calendarSingleton.getCutoffTimeMillis(cutoff).let { cutoffTimeMillis ->
            if (asSeconds) cutoffTimeMillis / 1000 else cutoffTimeMillis
        }
        return Cutoff(description, interval)
    }

    var ignoreSingles: Boolean
        get() = preferences.getBoolean(IGNORE_SINGLES, false)
        set(value) = preferences.edit { putBoolean(IGNORE_SINGLES, value) }

    var showAlbumDuration: Boolean
        get() = preferences.getBoolean(SHOW_TOTAL_DURATION, false)
        set(value) = preferences.edit { putBoolean(SHOW_TOTAL_DURATION, value) }

    val whitelistEnabled: Boolean
        get() = preferences.getBoolean(WHITELIST_ENABLED, true)

    var blacklistEnabled: Boolean
        get() = preferences.getBoolean(BLACKLIST_ENABLED, true)
        set(value) = preferences.edit { putBoolean(BLACKLIST_ENABLED, value) }

    val minimumSongCountForArtist: Int
        get() = preferences.getInt(ARTIST_MINIMUM_SONGS, 1)

    val minimumSongCountForAlbum: Int
        get() = preferences.getInt(ALBUM_MINIMUM_SONGS, 1)

    var minimumSongDuration: Int
        get() = preferences.getInt(MINIMUM_SONG_DURATION, 15)
        set(value) = preferences.edit { putInt(MINIMUM_SONG_DURATION, value) }

    val rotationLockEnabled: Boolean
        get() = preferences.getBoolean(ENABLE_ROTATION_LOCK, false)

    var lastUpdateSearch: Long
        get() = preferences.getLong(LAST_UPDATE_SEARCH, -1)
        set(value) = preferences.edit { putLong(LAST_UPDATE_SEARCH, value) }

    var lastUpdateId: Long
        get() = preferences.getLong(LAST_UPDATE_ID, -1)
        set(value) = preferences.edit { putLong(LAST_UPDATE_ID, value) }

    var hierarchyFolderView: Boolean
        get() = preferences.getBoolean(HIERARCHY_FOLDER_VIEW, false)
        set(value) = preferences.edit { putBoolean(HIERARCHY_FOLDER_VIEW, value) }

    var startDirectory: File
        get() = File(preferences.requireString(START_DIRECTORY, FileUtil.getDefaultStartDirectory().path))
        set(file) = preferences.edit { putString(START_DIRECTORY, file.getCanonicalPathSafe()) }

    var initializedBlacklist: Boolean
        get() = preferences.getBoolean(INITIALIZED_BLACKLIST, false)
        set(value) = preferences.edit { putBoolean(INITIALIZED_BLACKLIST, value) }

    var isSwipeUpQueue: Boolean
        get() = preferences.getBoolean(SWIPE_UP_QUEUE, true)
        set(value) = preferences.edit { putBoolean(SWIPE_UP_QUEUE, value) }

    fun SharedPreferences.nullString(key: String): String? = getString(key, null)

    fun SharedPreferences.requireString(key: String, defaultValue: String): String =
        requireNotNull(getString(key, defaultValue))

    inline fun <reified T : Enum<T>> SharedPreferences.enumValue(key: String, defaultValue: T): T =
        nullString(key)?.toEnum<T>() ?: defaultValue

    inline fun <reified T : Enum<T>> SharedPreferences.enumValueByOrdinal(key: String, defaultValue: T): T =
        getInt(key, defaultValue.ordinal).toEnum<T>() ?: defaultValue
}

interface GeneralTheme {
    companion object {
        const val LIGHT = "light"
        const val DARK = "dark"
        const val BLACK = "black"
        const val AUTO = "auto"
    }
}

interface BottomTitlesMode {
    companion object {
        const val SELECTED = "selected"
        const val LABELED = "labeled"
        const val UNLABELED = "unlabeled"
    }
}

interface PlayOnStartupMode {
    companion object {
        const val NEVER = "never"
        const val WITH_MINIMIZED_PLAYER = "with_minimized_player"
        const val WITH_EXPANDED_PLAYER = "with_expanded_player"
    }
}

interface SelectedShuffleMode {
    companion object {
        const val SHUFFLE_ARTISTS = "shuffle_artists"
        const val SHUFFLE_ALBUMS = "shuffle_albums"
        const val SHUFFLE_SONGS = "shuffle_songs"
        const val SHUFFLE_ALL = "shuffle_all"
    }
}


interface PlaylistCutoff {
    companion object {
        const val TODAY = "today"
        const val YESTERDAY = "yesterday"
        const val THIS_WEEK = "this_week"
        const val THIS_MONTH = "this_month"
        const val PAST_THREE_MONTHS = "past_three_months"
        const val THIS_YEAR = "this_year"
    }
}

interface UpdateSearchMode {
    companion object {
        const val EVERY_DAY = "every_day"
        const val WEEKLY = "weekly"
        const val EVERY_FIFTEEN_DAYS = "every_fifteen_days"
        const val MONTHLY = "monthly"
        const val NEVER = "never"
    }
}

const val BLACK_THEME = "black_theme"
const val ARTIST_SEPARATORS = "artist_separators"
const val ARTIST_SEPARATOR_EXCEPTIONS = "artist_separator_exceptions"
const val IGNORED_ARTISTS = "ignored_artists"
const val IGNORED_ALBUMS = "ignored_albums"
const val MERGED_ARTISTS = "merged_artists"
const val ARTIST_ALIASES = "artist_aliases"
private const val ARTIST_ALIAS_MAX_CHAIN = 10
const val FOLLOW_PLAYER_COLOR = "follow_player_color"
const val USE_CUSTOM_FONT = "use_custom_font"
const val SHOW_SPOTIFY_LIBRARY_IN_PLAYLISTS = "show_spotify_library_in_playlists"
const val LIKE_ON_SPOTIFY = "like_on_spotify"
const val COLLAPSED_LIBRARY_SECTIONS = "collapsed_library_sections"
const val DEFAULT_LIBRARY_FILTER = "default_library_filter"
const val AUTO_DOWNLOAD_PLAYLISTS = "auto_download_playlists"
const val GENERAL_THEME = "general_theme"
const val LIBRARY_CATEGORIES = "library_categories"
const val REMEMBER_LAST_PAGE = "remember_last_page"
const val TAB_TITLES_MODE = "tab_titles_mode"
const val HOLD_TAB_TO_SEARCH = "hold_tab_to_search"
const val IGNORE_ARTICLES_WHEN_SORTING = "ignore_articles_when_sorting"
const val LAST_PAGE = "last_page"
const val HORIZONTAL_ARTIST_ALBUMS = "horizontal_artist_albums"
const val COMPACT_ALBUM_SONG_VIEW = "compact_album_song_view"
const val COMPACT_ARTIST_SONG_VIEW = "compact_artist_song_view"
const val NOW_PLAYING_SCREEN = "now_playing_screen"
const val PLAYER_COLOR_SCHEME = "player_color_scheme"
const val LEGACY_COLOR_SCHEME_KEY = "player_expressive_color_scheme"
const val ADD_EXTRA_CONTROLS = "add_extra_controls"
const val SQUIGGLY_SEEK_BAR = "squiggly_seek_bar"
        const val SHOW_ON_LOCK_SCREEN = "show_on_lock_screen"
const val SWIPE_DOWN_TO_DISMISS = "swipe_down_to_dismiss"
const val LYRICS_ON_COVER = "lyrics_on_cover"
const val SWIPE_ON_COVER = "swipe_on_cover"
const val MINI_PLAYER_SWIPE_TO_SKIP = "mini_player_swipe_to_skip"
const val NOW_PLAYING_IMAGE_CORNER_RADIUS = "now_playing_corner_radius"
const val CAROUSEL_EFFECT = "carousel_effect"
const val COVER_SINGLE_TAP_ACTION = "cover_single_tap_action"
const val COVER_DOUBLE_TAP_ACTION = "cover_double_tap_action"
const val COVER_LEFT_DOUBLE_TAP_ACTION = "cover_left_double_tap_action"
const val COVER_RIGHT_DOUBLE_TAP_ACTION = "cover_right_double_tap_action"
const val COVER_LONG_PRESS_ACTION = "cover_long_press_action"
const val ANIMATE_PLAYER_CONTROL = "animate_player_control"
const val ENABLE_SCROLLING_TEXT = "enable_scrolling_text"
const val DISPLAY_ALBUM_TITLE = "display_album_title"
const val DISPLAY_EXTRA_INFO = "display_extra_info"
const val NOW_PLAYING_EXTRA_INFO = "now_playing_extra_info"
const val PREFER_REMAINING_TIME = "prefer_remaining_time"
const val PREFER_ALBUM_ARTIST_NAME = "prefer_album_artist_name_on_np"
const val REWIND_WITH_BACK = "rewind_with_back"
const val SEEK_INTERVAL = "seek_interval"
const val QUEUE_NEXT_MODE = "queue_next_mode"
const val PLAY_ON_STARTUP_MODE = "play_on_startup_mode"
const val ON_SONG_CLICK_ACTION = "on_song_click_action"
const val ON_CLEAR_QUEUE_ACTION = "on_clear_queue_action"
const val PLAY_OPTION_ALWAYS_VISIBLE = "play_option_always_visible"
const val PLAY_OPTION_PLAYS_WHOLE_LIST = "play_option_whole_list"
const val PLAY_ALL_SONGS_WHEN_SEARCHING = "play_all_songs_when_searching"
const val RECENT_SEARCHES = "recent_searches"
const val ENDLESS_MUSIC = "endless_music"
const val CLEAR_QUEUE_ON_COMPLETION = "clear_queue_on_completion"
const val REMEMBER_SHUFFLE_MODE = "remember_shuffle_mode"
const val ALBUM_SHUFFLE_MODE = "album_shuffle_mode"
const val ARTIST_SHUFFLE_MODE = "artist_shuffle_mode"
const val RESUME_ON_CONNECT = "resume_on_connect"
const val PAUSE_ON_DISCONNECT = "pause_on_disconnect"
const val RESUME_ON_BLUETOOTH_CONNECT = "resume_on_bluetooth_connect"
const val PAUSE_ON_BLUETOOTH_DISCONNECT = "pause_on_bluetooth_disconnect"
const val IGNORE_AUDIO_FOCUS = "ignore_audio_focus"
const val PAUSE_ON_ZERO_VOLUME = "pause_on_zero_volume"
const val MP3_INDEX_SEEKING = "mp3_index_seeking"
const val USE_FOLDER_ART = "use_folder_art"
const val DOWNLOAD_QUALITY = "download_quality"
const val ONLY_ALBUM_ARTISTS = "only_album_artists"
const val TRASH_MUSIC_FILES = "trash_music_files"
const val RECURSIVE_FOLDER_ACTIONS = "recursive_folder_actions"
const val ENABLE_HISTORY = "enable_history_playlist"
const val HISTORY_CUTOFF = "history_interval"
const val LAST_ADDED_CUTOFF = "last_added_interval"
const val IGNORE_SINGLES = "ignore_singles"
const val SHOW_TOTAL_DURATION = "show_total_duration"
const val WHITELIST_ENABLED = "whitelist_enabled"
const val BLACKLIST_ENABLED = "blacklist_enabled"
const val ARTIST_MINIMUM_SONGS = "artist_minimum_songs"
const val ALBUM_MINIMUM_SONGS = "album_minimum_songs"
const val MINIMUM_SONG_DURATION = "minimum_song_duration"
const val ENABLE_ROTATION_LOCK = "enable_rotation_lock"
const val STOP_WHEN_CLOSED_FROM_RECENTS = "stop_when_closed_from_recents"
const val LANGUAGE_NAME = "language_name"
const val AUTO_LANGUAGE = "auto"
const val LAST_UPDATE_SEARCH = "last_update_search"
const val LAST_UPDATE_ID = "last_update_id"
const val START_DIRECTORY = "start_directory"
const val INITIALIZED_BLACKLIST = "initialized_blacklist"
const val HIERARCHY_FOLDER_VIEW = "hierarchy_folder_view"
const val SWIPE_UP_QUEUE = "swipe_up_queue"
const val LOCKED_QUEUE = "locked_queue"
const val LASTFM_LOGIN = "lastfm_login"
const val LISTENBRAINZ_LOGIN = "listenbrainz_login"
const val SPOTIFY_LOGIN = "spotify_login"
const val SPOTIFY_TOKEN_LOGIN = "spotify_token_login"
const val YOUTUBE_LOGIN = "youtube_login"
const val YOUTUBE_TOKEN_LOGIN = "youtube_token_login"
const val YT_STREAM_TEST = "yt_stream_test"
const val MARK_INSTRUMENTAL_TRACKS_BY_TITLE = "mark_instrumental_tracks_by_title"