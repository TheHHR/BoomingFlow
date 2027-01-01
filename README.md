<div align="center">

<img src="metadata/en-US/images/icon.png" width="128" height="128" alt="">

# BoomingFlow

**Your files and your Spotify, in one Android player.**

[Website](https://thehhr.github.io/BoomingFlow/) · [Download](https://github.com/TheHHR/BoomingFlow/releases/latest) · [All releases](https://github.com/TheHHR/BoomingFlow/releases)

[![Release](https://img.shields.io/github/v/release/TheHHR/BoomingFlow?label=release)](https://github.com/TheHHR/BoomingFlow/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/TheHHR/BoomingFlow/total?label=downloads)](https://github.com/TheHHR/BoomingFlow/releases)
[![License](https://img.shields.io/github/license/TheHHR/BoomingFlow?label=license)](LICENSE.txt)

<img src="docs/img/screens/player-salt-lines.webp" width="24%" alt="The player, in the colours of a blue cover"> <img src="docs/img/screens/player-paper-suns.webp" width="24%" alt="The player, in the colours of a yellow cover"> <img src="docs/img/screens/artist.webp" width="24%" alt="An artist page with songs and albums from the phone"> <img src="docs/img/screens/lyrics.webp" width="24%" alt="Fullscreen synced lyrics">

</div>

BoomingFlow plays the music on your phone first, offline and at once. What you don't have, it finds through your Spotify and streams from YouTube Music. Without any account it is a complete offline player.

## What it does

**Your music**
- Search shows your own songs, albums and artists while you type, with or without a connection.
- Each artist and album has one page, with what you have and what is on Spotify.
- Browse by album, artist, genre, folder or playlist. Hide the tabs you don't use.
- Edit tags, covers and lyrics, and move songs between folders.

**Spotify and streaming**
- Your Spotify home page, playlists and Liked Songs are in the app.
- A song plays from your phone if it is there, and is streamed otherwise (Opus, AAC or data saver).
- Download songs or whole playlists, with tags and covers.
- Songs you streamed to the end stay available offline for a while.

**Listening**
- Synced lyrics, some word by word, with a built-in editor.
- Several named queues that go on where you left them, and endless music.
- Equalizer with AutoEq profiles, ReplayGain, gapless playback and a sleep timer.
- Widgets, a lock screen player, Android Auto, and scrobbling to ListenBrainz and Last.fm.

**Looks**
- The player takes the colours of the cover. Light, dark and black themes.

## Install

You need Android 8.0 or newer on a 64-bit ARM phone (`arm64-v8a`).

1. Download the APK from the [latest release](https://github.com/TheHHR/BoomingFlow/releases/latest) and open it.
2. Allow your browser to install apps when Android asks.
3. For streaming, sign in to Spotify, and to YouTube if you like, in **Settings → Streaming**.

The app tells you about new versions and installs them.

## Good to know

- Songs are matched with YouTube Music automatically. Sometimes that is another version of the song.
- BoomingFlow is not made or approved by Spotify or YouTube, and uses them in ways they don't officially support. A change on their side can break streaming for a while. Your own files always play.
- There is no BoomingFlow server. Your sign-ins stay on your phone.

## Build it yourself

With JDK 21 and the Android SDK:

```sh
./gradlew assembleGithubDebug
```

[BOOMINGFLOW.md](BOOMINGFLOW.md) explains how the app works inside, and [PERMISSIONS.md](PERMISSIONS.md) what each permission is for.

## License and credit

BoomingFlow is free software under the [GNU GPL 3.0](LICENSE.txt). It is based on [Booming Music](https://github.com/mardous/BoomingMusic) by Christians Martínez Alvarado.
