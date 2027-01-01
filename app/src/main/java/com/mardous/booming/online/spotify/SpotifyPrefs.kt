package com.mardous.booming.online.data.spotify

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * SharedPreferences helper for all Spotify-related persistence.
 * Uses the same "AppSettings" prefs file as the rest of SpatialFlow for consistency.
 */
object SpotifyPrefs {

    private const val PREFS_NAME = "AppSettings"

    private const val KEY_SP_DC = "spotify_sp_dc"
    private const val KEY_SP_KEY = "spotify_sp_key"
    private const val KEY_ACCESS_TOKEN = "spotify_access_token"
    private const val KEY_TOKEN_EXPIRES_AT = "spotify_access_token_expires_at"
    private const val KEY_ACCOUNT_NAME = "spotify_account_name"
    private const val KEY_ACCOUNT_AVATAR_URL = "spotify_account_avatar_url"
    private const val KEY_PLAYLISTS_CACHE = "spotify_library_playlists_cache"
    private const val KEY_SHOW_SPOTIFY = "show_spotify_playlists"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ── sp_dc cookie ──────────────────────────────────────────────────────────

    fun getSpDc(context: Context): String = prefs(context).getString(KEY_SP_DC, "").orEmpty()
    fun saveSpDc(context: Context, value: String) = prefs(context).edit { putString(KEY_SP_DC, value) }

    // ── sp_key cookie ─────────────────────────────────────────────────────────

    fun getSpKey(context: Context): String = prefs(context).getString(KEY_SP_KEY, "").orEmpty()
    fun saveSpKey(context: Context, value: String) = prefs(context).edit { putString(KEY_SP_KEY, value) }

    // ── Access token ──────────────────────────────────────────────────────────

    fun getAccessToken(context: Context): String =
        prefs(context).getString(KEY_ACCESS_TOKEN, "").orEmpty()

    fun saveAccessToken(context: Context, token: String) =
        prefs(context).edit { putString(KEY_ACCESS_TOKEN, token) }

    fun getTokenExpiresAt(context: Context): Long =
        prefs(context).getLong(KEY_TOKEN_EXPIRES_AT, 0L)

    fun saveTokenExpiresAt(context: Context, expiresAt: Long) =
        prefs(context).edit { putLong(KEY_TOKEN_EXPIRES_AT, expiresAt) }

    fun isTokenValid(context: Context): Boolean {
        val token = getAccessToken(context)
        val expiresAt = getTokenExpiresAt(context)
        return token.isNotBlank() && System.currentTimeMillis() < expiresAt - 60_000L
    }

    fun isTokenExpiringSoon(context: Context, bufferMs: Long = 300_000L): Boolean {
        val token = getAccessToken(context)
        val expiresAt = getTokenExpiresAt(context)
        return token.isBlank() || System.currentTimeMillis() >= expiresAt - bufferMs
    }

    // ── Account metadata ──────────────────────────────────────────────────────

    fun getAccountName(context: Context): String =
        prefs(context).getString(KEY_ACCOUNT_NAME, "").orEmpty()

    fun saveAccountName(context: Context, name: String) =
        prefs(context).edit { putString(KEY_ACCOUNT_NAME, name) }

    fun getAccountAvatarUrl(context: Context): String? =
        prefs(context).getString(KEY_ACCOUNT_AVATAR_URL, null)
            ?.takeIf(String::isNotBlank)

    fun saveAccountAvatarUrl(context: Context, url: String?) =
        prefs(context).edit { putString(KEY_ACCOUNT_AVATAR_URL, url) }

    // ── Playlists cache (raw JSON string) ────────────────────────────────────

    fun getPlaylistsCache(context: Context): String? =
        prefs(context).getString(KEY_PLAYLISTS_CACHE, null)
            ?.takeIf(String::isNotBlank)

    fun savePlaylistsCache(context: Context, json: String) =
        prefs(context).edit { putString(KEY_PLAYLISTS_CACHE, json) }

    fun clearPlaylistsCache(context: Context) =
        prefs(context).edit { remove(KEY_PLAYLISTS_CACHE) }

    // ── Visibility toggle ─────────────────────────────────────────────────────

    fun isShowSpotify(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_SPOTIFY, true)

    fun setShowSpotify(context: Context, show: Boolean) =
        prefs(context).edit { putBoolean(KEY_SHOW_SPOTIFY, show) }

    // ── Is connected check ────────────────────────────────────────────────────

    fun isConnected(context: Context): Boolean = getSpDc(context).isNotBlank()

    // ── Full logout ───────────────────────────────────────────────────────────

    fun clearAll(context: Context) = prefs(context).edit {
        remove(KEY_SP_DC)
        remove(KEY_SP_KEY)
        remove(KEY_ACCESS_TOKEN)
        remove(KEY_TOKEN_EXPIRES_AT)
        remove(KEY_ACCOUNT_NAME)
        remove(KEY_ACCOUNT_AVATAR_URL)
        remove(KEY_PLAYLISTS_CACHE)
    }

    // ── Where pictures are ───────────────────────────────────────────────
    //
    // The addresses of the artist pictures and album covers that were found on Spotify, so that they
    // are not searched again, and are there without a network: the image loader keeps the pictures.
    // Each is an entry of its own, as they are read for every row of a list.

    private const val PICTURES_NAME = "online_pictures"
    private const val ARTIST = "artist:"
    private const val COVER = "cover:"
    private const val MAX_PICTURES = 5_000

    /** What was kept before 1.1.143, each in one text. Some are those of other artists and albums, so they are searched again. */
    private const val OLD_ARTIST_IMAGE_URLS = "spotify_artist_image_urls"
    private const val OLD_ALBUM_COVER_URLS = "spotify_album_cover_urls"

    @Volatile
    private var picturePrefs: SharedPreferences? = null

    private fun pictures(context: Context): SharedPreferences = picturePrefs ?: synchronized(this) {
        picturePrefs ?: context.applicationContext.getSharedPreferences(PICTURES_NAME, Context.MODE_PRIVATE).also {
            prefs(context).edit {
                remove(OLD_ARTIST_IMAGE_URLS)
                remove(OLD_ALBUM_COVER_URLS)
            }
            picturePrefs = it
        }
    }

    private fun putPicture(context: Context, key: String, url: String) {
        val pictures = pictures(context)
        pictures.edit {
            // Any half of them: what is missed is searched again.
            if (pictures.all.size >= MAX_PICTURES) pictures.all.keys.take(MAX_PICTURES / 2).forEach(::remove)
            putString(key, url)
        }
    }

    fun getArtistImageUrl(context: Context, nameKey: String): String? = pictures(context).getString(ARTIST + nameKey, null)

    fun setArtistImageUrl(context: Context, nameKey: String, url: String) = putPicture(context, ARTIST + nameKey, url)

    fun removeArtistImageUrl(context: Context, nameKey: String) = pictures(context).edit { remove(ARTIST + nameKey) }

    fun getAlbumCoverUrl(context: Context, key: String): String? = pictures(context).getString(COVER + key, null)

    fun setAlbumCoverUrl(context: Context, key: String, url: String) = putPicture(context, COVER + key, url)
}
