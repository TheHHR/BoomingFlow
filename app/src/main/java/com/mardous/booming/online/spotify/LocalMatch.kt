package com.mardous.booming.online.spotify

import java.util.concurrent.ConcurrentHashMap
import com.mardous.booming.data.model.Album
import com.mardous.booming.data.model.Song
import com.mardous.booming.online.data.sourcepool.TrackMatching
import com.mardous.booming.online.data.spotify.SpotifyAlbum
import com.mardous.booming.online.data.spotify.SpotifyArtistPage
import com.mardous.booming.online.data.spotify.SpotifySimpleAlbum
import com.mardous.booming.online.data.spotify.SpotifySimpleArtist
import com.mardous.booming.online.data.spotify.SpotifyTrack
import kotlin.math.abs

private const val LOCAL_ID_PREFIX = "local:"

/** The song of the phone that this track is, when it is one. Such a track plays from its file. */
val SpotifyTrack.localSongId: Long?
    get() = id.takeIf { it.startsWith(LOCAL_ID_PREFIX) }?.removePrefix(LOCAL_ID_PREFIX)?.toLongOrNull()

/** A song of the phone in a list of tracks. */
fun Song.asTrack() = SpotifyTrack(
    id = LOCAL_ID_PREFIX + id,
    name = title,
    artists = listOf(SpotifySimpleArtist(name = artistName)),
    album = SpotifySimpleAlbum(name = albumName),
    durationMs = duration.toInt()
)

/** An album of an artist: one of Spotify, one of the phone, or one that is both. */
data class PageAlbum(val spotify: SpotifyAlbum?, val local: Album?) {
    val name: String get() = spotify?.name ?: local?.name.orEmpty()
}

class ArtistReleases(
    val albums: List<PageAlbum>,
    val singles: List<PageAlbum>,
    val compilations: List<PageAlbum>,
    val appearsOn: List<PageAlbum>
)

/** Finds what is on the phone in what is on Spotify, so that both can be shown as one. */
object LocalMatch {

    private const val MAX_DURATION_DIFFERENCE_MS = 8_000L

    /** What is left of a name without "Deluxe", "Remastered 2011" and the like; some are nothing else. */
    private fun key(name: String): String = keys.getOrPut(name) {
        TrackMatching.normalizeTitle(name).ifEmpty { TrackMatching.normalize(name) }
    }

    /** They take long to make, and lists come again and again. */
    private val keys = ConcurrentHashMap<String, String>()

    fun isSameName(a: String, b: String): Boolean =
        TrackMatching.normalize(a).let { it.isNotEmpty() && it == TrackMatching.normalize(b) }

    fun isSameAlbum(a: String, b: String): Boolean = isSameName(a, b) ||
        (key(a).let { it.isNotEmpty() && it == key(b) } && !TrackMatching.hasVersionMismatch(a, b))

    fun isSameSong(a: String, b: String): Boolean = isSameAlbum(a, b)

    /** [tracks], with each that is one of [songs] as that song. The songs are those of the same artist. */
    fun merge(tracks: List<SpotifyTrack>, songs: List<Song>): List<SpotifyTrack> {
        val left = songs.groupByTo(HashMap()) { key(it.title) }
        return tracks.map { track ->
            val same = left[key(track.name).ifEmpty { return@map track }] ?: return@map track
            val song = best(track, same) ?: return@map track
            same.remove(song)
            track.copy(id = LOCAL_ID_PREFIX + song.id)
        }
    }

    /**
     * As [merge], for tracks of any artists: [songsOf] gives the songs of one. The songs that were found come
     * along, by the id that their track has now.
     */
    fun mergeLibrary(tracks: List<SpotifyTrack>, songsOf: (String) -> List<Song>): Pair<List<SpotifyTrack>, Map<String, Song>> {
        val byArtist = HashMap<String, Map<String, List<Song>>>()
        val found = HashMap<String, Song>()
        val merged = tracks.map { track ->
            val same = track.artists.flatMap { artist ->
                val songs = byArtist.getOrPut(artist.name) { songsOf(artist.name).groupBy { key(it.title) } }
                if (songs.isEmpty()) emptyList() else songs[key(track.name)].orEmpty()
            }
            val song = best(track, same.filter { LOCAL_ID_PREFIX + it.id !in found }) ?: return@map track
            track.copy(id = LOCAL_ID_PREFIX + song.id).also { found[it.id] = song }
        }
        return merged to found
    }

    /** The one of [songs], which have the key of its name, that is this [track]. */
    private fun best(track: SpotifyTrack, songs: List<Song>): Song? = songs.filter {
        // The key of "Song (Acoustic Version)" is that of the song.
        !TrackMatching.hasVersionMismatch(track.name, it.title) &&
            (track.durationMs <= 0 || it.duration <= 0 || abs(track.durationMs - it.duration) <= MAX_DURATION_DIFFERENCE_MS)
    }.minWithOrNull(
        compareBy(
            { !isSameName(it.title, track.name) },
            { !isSameAlbum(it.albumName, track.album?.name.orEmpty()) },
            { abs(track.durationMs - it.duration) }
        )
    )

    /**
     * All releases of [artist] with those on the phone first. What the phone has and Spotify does not is
     * an album as well, or one that the artist only appears on.
     */
    fun releases(artist: String, local: List<Album>, page: SpotifyArtistPage?): ArtistReleases {
        // One album may be there more than once, as its files are in different folders.
        val left = local.filter { it.hasName }.groupBy { TrackMatching.normalize(it.name) }
            .map { (_, parts) -> parts.first().copy(songs = parts.flatMap { it.songs }) }
            .toMutableList()
        val groups = listOf(page?.albums, page?.singles, page?.compilations, page?.appearsOn).map { it.orEmpty() }
        val found = HashMap<SpotifyAlbum, Album>()
        // The very same name goes before one that is only alike: "Red" is not "Red (Deluxe)" if there are both.
        for (isSame in listOf(::isSameName, ::isSameAlbum)) {
            for (album in groups.flatten()) {
                if (album in found) continue
                val match = left.firstOrNull { isSame(it.name, album.name) } ?: continue
                found[album] = match
                left.remove(match)
            }
        }
        val (own, others) = left.partition { album ->
            val by = album.albumArtistName?.takeIf { it.isNotBlank() } ?: return@partition true
            " ${TrackMatching.normalize(artist)} " in " ${TrackMatching.normalize(by)} "
        }
        fun of(group: List<SpotifyAlbum>, more: List<Album> = emptyList()): List<PageAlbum> =
            (group.map { PageAlbum(it, found[it]) } + more.map { PageAlbum(null, it) }).sortedBy { it.local == null }
        return ArtistReleases(of(groups[0], own), of(groups[1]), of(groups[2]), of(groups[3], others))
    }

    /** The songs of one album: as Spotify lists them, and then those that only the phone has. */
    fun albumTracks(tracks: List<SpotifyTrack>, ofArtist: List<Song>, ofAlbum: List<Song>): List<SpotifyTrack> {
        val merged = merge(tracks, (ofAlbum + ofArtist).distinctBy { it.id })
        val used = merged.mapNotNullTo(HashSet()) { it.localSongId }
        return merged + ofAlbum.filter { it.id !in used }.map { it.asTrack() }
    }
}
