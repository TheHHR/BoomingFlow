<div align="center">

<img src="metadata/en-US/images/icon.png" width="160" height="160" alt="BoomingFlow icon">

# BoomingFlow

### Your files and your Spotify, in one player.

**[thehhr.github.io/BoomingFlow](https://thehhr.github.io/BoomingFlow/)**

[![Latest Release](https://img.shields.io/github/v/release/TheHHR/BoomingFlow?style=for-the-badge&label=Release&logo=github)](https://github.com/TheHHR/BoomingFlow/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/TheHHR/BoomingFlow/total?style=for-the-badge&logo=github&label=Downloads)](https://github.com/TheHHR/BoomingFlow/releases)
[![License: GPL v3](https://img.shields.io/github/license/TheHHR/BoomingFlow?style=for-the-badge&color=orange&label=License&logo=gnu)](LICENSE.txt)

</div>

**BoomingFlow** is a local-first music player for Android with a **Spotify discovery front end** and a **YouTube Music streaming back end**. Browse your own library and your Spotify account side by side, stream anything you don't have, and download what you want to keep — all in one app.

## Features

**Local library**
- Albums, artists, genres, folders and playlists, with tabs you can hide and reorder
- Search that shows what is on the phone at once, with or without a connection
- One page per artist and album, with what you have and what is on Spotify
- Tag editor, moving songs between folders, blacklists/whitelists, smart sorting
- Several named queues, each of which goes on where you left it
- Gapless playback, ReplayGain, equalizer, sleep timer, Android widgets

**Spotify integration (Discover)**
- Your personalized Spotify home feed, public playlists and Liked Songs
- Spotify search (songs, artists, albums and public playlists) with endless scrolling
- Every remote track is matched on YouTube Music and streamed through Media3
- Playlists are cached, so downloaded ones keep working offline

**Streaming & downloads**
- Stream quality setting: Opus (~160 kbps), AAC (~256 kbps) or data saver
- Download entire playlists or Liked Songs (M4A/AAC or Opus), with a track picker and a download manager
- Downloaded tracks are tagged (title, artist, album, genre, year, track number) with embedded album art and land in your library automatically
- Playback prefers the copy on your phone, and streams played to the end work offline as well
- Like a remote song and it downloads itself into Favorites

**Lyrics**
- Synced lyrics from Spotify's catalog, with LRCLib / BetterLyrics / Lyrically fallbacks
- Editable, saveable, embedded — plain or synced

**Look & feel**
- An expressive player that takes the colours of the cover, light, dark and black themes, widgets and a lock screen player

## Install

1. Grab the latest APK from [Releases](https://github.com/TheHHR/BoomingFlow/releases/latest) (`arm64-v8a`).
2. Install it (Android 8.0+). It runs alongside the original Booming Music if you have it.
3. Open **Settings → Streaming** to connect your Spotify account (web login or `sp_dc` cookie) and optionally YouTube.

Streaming and Spotify features need a Spotify account and internet; everything local works fully offline.

BoomingFlow is not made or approved by Spotify or YouTube.

It is built on [Booming Music](https://github.com/mardous/BoomingMusic) by Christians Martínez Alvarado, and free software under the [GNU GPL 3.0](LICENSE.txt).
