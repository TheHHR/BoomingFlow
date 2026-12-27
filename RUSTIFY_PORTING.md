# Rustify → BoomingFlow: what we tried, what we kept, and what iOS needs

Written 2026-12-26. Compared BoomingFlow Android 1.1.129 with
[rustify](https://github.com/Davidonchik/rustify) 0.2.1 (`fa85b32`).

## Decision

**Don't replace the Spotify/YouTube integration with rustify's.** Use rustify as a reference for Spotify's
catalog responses. That is how the album and artist bugs below were fixed.

The two apps do different jobs:

| | BoomingFlow | rustify |
|---|---|---|
| Browse | Spotify's private GraphQL API | The same API |
| Login | `sp_dc` web cookie + TOTP, or anonymous | OAuth device login (needs an account) |
| Audio | A matching YouTube track | Spotify's own encrypted files, decrypted in the app |
| Platforms | Android (Kotlin), iOS (Swift) | Windows, macOS, Linux (Rust). No Android or iOS build; the request is open as issue #15 |
| License | GPL-3.0 | MIT, plus CC BY-NC-SA 4.0 data for the decryption |

### Why not its playback

- **It works around Spotify's DRM.** Rustify asks for a "PlayPlay" key and runs a reconstruction of Spotify's
  key code to decrypt the file (`rustify-core/src/playplay/`). We don't port that part, on Android or iOS.
- **It can't be separated.** Rustify has no other source of full tracks and no YouTube code, so without the
  decryption there is no audio to take from it.
- **License.** The decryption data is non-commercial (CC BY-NC-SA), which conflicts with our GPL-3.0.
- **It is fragile.** The data comes from one Spotify client version (1.3.8.620). Rustify's own code handles
  403 refusals and 429 rate limits on keys.
- **It needs a Spotify login to play.** BoomingFlow can browse and play without one.

What we give up is real: rustify always plays the exact Spotify recording, up to lossless. We have to match
on YouTube, so matching quality is where to spend effort.

### What is safe to borrow

| Idea | Where in rustify | Worth it? |
|---|---|---|
| Response shapes for albums and artists | `catalog.rs` (`parse_album`), `pathfinder.rs` | Yes. Done on Android |
| Album paging (50 tracks per request) | `get_album_page` | Yes, when albums over 50 tracks matter |
| OAuth device login instead of pasting a cookie | `login.rs`, `auth.rs` | Maybe. Untested here. It identifies as Spotify's own desktop client, so there is account risk |
| Its query hashes | `rustify-proto` | No need now. Most differ from ours, and the five of ours we tested still work. Good fallback if ours expire |

## What changed on Android

One file: `online/spotify/SpotifyClient.kt`. Not committed or released.

| Screen | Was wrong | Result (live API) |
|---|---|---|
| Album | Read `data.album.tracks`; Spotify sends `data.albumUnion.tracksV2` | 0 → 18 and 12 tracks |
| Artist | Sent `artistUri`, but the query requires `uri` (HTTP 400). Also read `artistOverview` instead of `artistUnion` | 0 → 10 and 10 tracks |

Both calls turned errors into an empty list, so the screens looked empty rather than broken.

Tested by compiling the app's real Spotify files in a small JVM project and calling Spotify anonymously,
before and after. **Not tested:** the full Android build (no Android SDK on this Mac), or anything on a phone.

## Added on 2026-12-27

Written in Kotlin after rustify's behaviour. Nothing of its playback was taken.

| What | Where | Checked |
|---|---|---|
| Home page, with the measures of rustify: greeting, filters, shortcuts, shelves with songs, albums, artists and playlists. Signed out it shows Spotify's public page | `DiscoverFragment`, `SpotifyPageAdapters`, `SpotifyClient.home` | Signed out against the live API. Signed in only with a made-up cache |
| Artist page: popular songs with play counts, albums, singles, compilations, related artists, appearances, biography | `SpotifyArtistFragment`, `SpotifyClient.artistPage` | Live API, signed out |
| Library tab, in place of Playlists: All, Playlists, Albums, Artists, Folders. The one it opens with is set in the settings, and folded sections are remembered | `PlaylistListFragment`, `LibraryRows`, `FolderBrowser`, `SpotifyClient.myLibrary` | Phone part in the emulator. The Spotify part only with a made-up cache |
| Favorites also like on Spotify, off by default | `SpotifyLikes`, `SpotifyClient.setLiked` | Both requests are known to Spotify, and a refusal is shown. **A real like was not tried**: there was no account |

Two Spotify accounts that were used with rustify answered "User does not exist" within a day. The cause
is not known, but treat signing in with an unofficial app as a real risk to the account.

"What's New" is not built: its answer was never seen, as it needs an account.

## Still open on Android

1. **Songs may not play when signed out of YouTube.** From this network, YouTube Music's songs search
   returns "No results" to signed-out clients. `resolveForPlayback` retries without the filter only when the
   first search *fails*, not when it is empty. The retry would not help anyway: it returned artists and podcasts, no songs.
   Others report the same by region ([music-assistant #7129](https://github.com/music-assistant/support/issues/7129)).
   Signed-in behaviour was not tested. Fix: fall back to regular YouTube search, as iOS already does.
2. **The first YouTube result is played without checking it.** `TrackMatching.kt` exists but playback never
   uses it. See the numbers below.
3. **"Play all" stops early.** `playSpotifyList` says it queues the whole list, but
   `after.resolveBatchForPlayback(batchSize)` keeps only the first 30 following tracks for playlists and Liked
   Songs, and 20 for albums and artists.
4. **The Spotify login secret comes from a stranger's GitHub gist** (`SpotifyAuth.NUANCE_URL`), with a built-in
   fallback. If the gist publishes a wrong secret under a higher version number, Spotify login breaks. iOS has the same dependency.
5. **No automated tests** in `app/src`.

## YouTube matching: measured

129 Spotify tracks searched on **regular YouTube** (`WEB` client, videos only). "Wrong length" means the first
result is more than 8 seconds off, usually a music video or a live version.

| Set | Tracks | First result wrong length | A result in the top 10 was within 3 s |
|---|---|---|---|
| Today's Top Hits | 50 | 18 | 18 of 18 |
| Live, remix, acoustic, remaster, sped up | 40 | 5 | 5 of 5 |
| Persian artist searches | 39 | 10 | 4 of 10 |

- **Rank by duration.** It would find a right-length result for 27 of the 33 misses.
- **Right length is not always the right song.** It is a strong hint only. Many of those results are lyric videos.
- **Don't use `TrackMatching.score` as a hard filter.** It strips everything except `a-z0-9`, so a title written
  only in Persian, Armenian or Cyrillic becomes empty and is always rejected. Rank with it, and keep a fallback.
- These numbers are not for YouTube Music, which could not be tested from here.

## iOS (`/Users/german/BoomingFlowIOS`)

The same decision applies: keep the current design. iOS is ahead of Android in one place, because it already uses
regular YouTube search, ranks by duration, and tries up to four matches. No iOS code was changed.

**Already right, don't "fix":**
- `YouTube.search` avoids `music.youtube.com` on purpose. This session confirmed why.
- `YouTube.rank` uses duration, "- Topic" channels and version words.
- The `sp_dc` cookie is in the Keychain. Android keeps it in plain app preferences.
- Spotify errors are thrown and shown, not turned into empty lists.

**If you add album and artist pages** (iOS has neither today), start from these verified shapes.
Copy both hashes from Android's `SpotifyHashProvider.kt`:

```
getAlbum             vars: uri, offset, limit (max 50)     // without offset and limit it returned an error
  data.albumUnion.name
  data.albumUnion.coverArt.sources[]                       // tracks have no cover or album name of their own
  data.albumUnion.tracksV2.items[].track                   // no extra "data" level

queryArtistOverview  vars: uri, locale "", includePrereleases false
  data.artistUnion.profile.name
  data.artistUnion.discography.topTracks.items[].track     // has a cover, but no album name
```

`track(_:)` in `SpotifyAPI.swift` can read these items, but for albums you must fill in the name and cover yourself.

**Watch out for:**
- **Downloads sometimes fail with HTTP 403 after the first 1 MiB.** It happened in 1 of 4 `Tests/run.sh` runs; the
  client settings still match yt-dlp 2026.10.26. `resolve` moves to another match only if the *stream lookup* fails,
  not the download. Suggested fix: on a 403, look the stream up again once and continue from the same byte.
- **`rank` checks only the first 8 results** (`prefix(8)`). The table above looked at 10.
- **`rank` compares titles by exact text,** so Persian or Armenian titles written in Latin letters get no title bonus.
  Duration does the work there.

**Order of work for iOS:**
1. Retry on 403 during downloads.
2. Run the app on a real iPhone. `CLAUDE.md` says it has not been done yet.
3. Album and artist pages, only if you want them.

## Lessons

- **Call the live API before trusting code.** Both broken screens looked fine in the source.
- **Don't turn errors into empty lists.** It hid two bugs on Android.
- **Empty is not the same as failed.** Fallbacks need to cover both.
- **Check a "replacement" for what it actually plays from** before comparing features. Here that settled the question.
- **Test signed out and signed in, and from your own network.** YouTube Music results depend on both.
- **You can test Android's Spotify code without the SDK:** compile `SpotifyClient`, `SpotifyAuth`,
  `SpotifyHashProvider`, `SpotifyModels`, `TrackMatching`, `KtorClientProvider` and `FastFallbackDns` in a plain
  Kotlin/JVM project, with stubs for `android.util.Log` and Compose's `Immutable`/`Stable`.
