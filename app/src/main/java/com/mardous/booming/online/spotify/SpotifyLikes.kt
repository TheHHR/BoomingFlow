package com.mardous.booming.online.spotify

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.mardous.booming.data.model.Song
import com.mardous.booming.online.data.spotify.SpotifyAuth
import com.mardous.booming.online.data.spotify.SpotifyClient
import com.mardous.booming.online.data.spotify.SpotifyPrefs
import com.mardous.booming.online.download.DownloadRegistry
import com.mardous.booming.util.Preferences

/** Carries the heart of a song over to the listener's Spotify account, if they asked for that. */
object SpotifyLikes {

    private val trackId = Regex("[0-9A-Za-z]{22}")

    /**
     * Returns `false` if Spotify did not take it. A song that is not known to be from Spotify is
     * left alone: guessing by its name could like another recording.
     */
    suspend fun sync(context: Context, song: Song, liked: Boolean): Boolean {
        if (!Preferences.likeOnSpotify || !SpotifyPrefs.isConnected(context)) return true
        val id = spotifyId(context, song) ?: return true
        if (!SpotifyPrefs.isTokenValid(context)) renewToken(context)
        return SpotifyClient.setLiked(id, liked)
            .onFailure { android.util.Log.w("SpotifyLikes", "Couldn't set like of $id to $liked", it) }
            .isSuccess
    }

    private fun spotifyId(context: Context, song: Song): String? {
        if (song.data.startsWith("yt:")) {
            val key = song.data.removePrefix("yt:")
            // Downloaded songs are queued under their Spotify id, streamed ones under that of the video.
            return if (trackId.matches(key)) key else spotifyTrackIdFor(key)
        }
        // The same file has two addresses, of the volume "external" and of "external_primary".
        val file = song.uri.takeIf { it.authority == MediaStore.AUTHORITY }?.lastPathSegment ?: return null
        return DownloadRegistry.all(context).entries
            .firstOrNull { it.key.startsWith("sp:") && Uri.parse(it.value).lastPathSegment == file }
            ?.key?.removePrefix("sp:")
    }

    /** The screens renew the token while they are open, but a widget or a headset needs none. */
    private suspend fun renewToken(context: Context) {
        val cookie = SpotifyPrefs.getSpDc(context).ifBlank { return }
        SpotifyAuth.fetchAccessToken(cookie, SpotifyPrefs.getSpKey(context)).onSuccess { token ->
            SpotifyClient.setToken(token.accessToken)
            SpotifyPrefs.saveAccessToken(context, token.accessToken)
            SpotifyPrefs.saveTokenExpiresAt(context, token.accessTokenExpirationTimestampMs)
        }
    }
}
