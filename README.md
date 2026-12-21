<div align="center">

<img src="docs/icon.png" width="128" alt="StyrixPlayer icon" />

# StyrixPlayer

**A music player for Android that follows the colors of what you listen to.**

Local library and YouTube Music, word-by-word synced lyrics, a real parametric equalizer, Android Auto, and a player that repaints itself from the cover art or the playing video.

[![Release](https://img.shields.io/github/v/release/hamoexe/StyrixPlayer?style=for-the-badge&color=6750A4&label=release)](../../releases/latest)
[![Downloads](https://img.shields.io/github/downloads/hamoexe/StyrixPlayer/total?style=for-the-badge&color=6750A4)](../../releases)
[![Stars](https://img.shields.io/github/stars/hamoexe/StyrixPlayer?style=for-the-badge&color=6750A4)](../../stargazers)
[![Commits](https://img.shields.io/github/commit-activity/m/hamoexe/StyrixPlayer?style=for-the-badge&color=6750A4)](../../commits)
[![License](https://img.shields.io/github/license/hamoexe/StyrixPlayer?style=for-the-badge&color=6750A4)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-6750A4?style=for-the-badge&logo=android&logoColor=white)
![Java](https://img.shields.io/badge/Java-Material%203-6750A4?style=for-the-badge&logo=openjdk&logoColor=white)

[**Download**](../../releases/latest) &nbsp;·&nbsp; [Features](#features) &nbsp;·&nbsp; [Screenshots](#screenshots) &nbsp;·&nbsp; [Build](#build-from-source) &nbsp;·&nbsp; [Report a bug](../../issues/new) &nbsp;·&nbsp; [Changelog](CHANGELOG.md)

</div>

---

## Screenshots

The whole app repaints itself from the cover that is playing.

<div align="center">
<table>
  <tr>
    <td align="center"><img src="docs/screenshots/pink.jpg" width="230" /></td>
    <td align="center"><img src="docs/screenshots/blue.jpg" width="230" /></td>
    <td align="center"><img src="docs/screenshots/green.jpg" width="230" /></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/lyrics.jpg" width="230" /><br/><sub><b>Synced lyrics</b><br/>word by word</sub></td>
    <td align="center"><img src="docs/screenshots/video.jpg" width="230" /><br/><sub><b>Video mode</b><br/>video on top, lyrics below</sub></td>
    <td align="center"><img src="docs/screenshots/speed.jpg" width="230" /><br/><sub><b>Speed and pitch</b><br/>frosted glass panel</sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/equalizer.jpg" width="230" /><br/><sub><b>Equalizer</b><br/>10 bands, draggable curve</sub></td>
    <td align="center"><img src="docs/screenshots/widget.jpg" width="230" /><br/><sub><b>Home-screen widget</b><br/>colors follow the cover</sub></td>
    <td align="center"><img src="docs/screenshots/stats.jpg" width="230" /><br/><sub><b>Listening stats</b><br/>top songs, artists, albums</sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/youtube.jpg" width="140" /><br/><sub><b>YouTube Music</b></sub></td>
    <td align="center"><img src="docs/screenshots/queue.jpg" width="140" /><br/><sub><b>Queue</b></sub></td>
    <td align="center"><img src="docs/screenshots/playlists.jpg" width="140" /><br/><sub><b>Playlists</b></sub></td>
    <td align="center"><img src="docs/screenshots/add-to-playlist.jpg" width="140" /><br/><sub><b>Add to playlist</b></sub></td>
    <td align="center"><img src="docs/screenshots/settings.jpg" width="140" /><br/><sub><b>Settings</b></sub></td>
  </tr>
</table>
</div>

## Features

### 🎵 Playback
- Local library with songs, albums, artists, folders, playlists and favorites
- Smart playlists that fill themselves: most played, played this week, recently added, never played, forgotten favorites
- Pick several songs at once for play next, queue, favorites, playlists, share or delete
- Import playlists from `.m3u` / `.m3u8` files and export yours
- Gapless playback and crossfade between songs (crossfade can be turned off)
- Volume normalization, so loud and quiet songs play at the same level
- Skip silence, to cut quiet gaps inside tracks
- "No interruptions" mode: notifications and other apps can't pause or lower the music (it still pauses for calls and when your headphones come out)
- Resume where you left off, and a speed remembered per song
- YouTube Music: search, artist pages, stream and queue, with a signed-in account
- Paste a YouTube link to open a playlist or play a song, save playlists (link only or all songs), and open YouTube links straight in the app
- Speed and pitch control, sleep timer, shuffle and repeat
- Music cache so streamed songs replay instantly, even offline
- Video mode for streamed songs: the video runs edge to edge on top, with the lyrics (or the cover) below

### 🎚️ Sound
- 10-band parametric equalizer with a draggable curve, preamp, built-in presets and your own saved profiles
- Remembers a profile per output: Bluetooth headphones, wired, USB or the phone speaker switch automatically
- Bass boost and reverb
- Audio visualizer above the seek bar: bars or a smooth line, in sync with what you hear

### 🚗 Everywhere you listen
- **Android Auto**: browse favorites, playlists, albums, artists and all songs, with covers, queue and voice search
- Lyrics in the car, shown line by line in the title
- **Home-screen widget** with cover, wavy progress, shuffle, repeat, favorite, and buttons that open lyrics or the queue
- Headset buttons: double press, triple press and hold can do next, previous, favorite, shuffle, repeat or jump 15 seconds

### 🎤 Lyrics
- Synced lyrics from LyricsPlus, BiniLyrics, KuGou, QQ Music, NetEase, LRCLIB and our own Styrics service, picked automatically or chosen by you
- `.lrc` / `.txt` files next to your songs are used first
- Word-by-word highlighting that glides with the singer, backing vocals, a per-song timing offset
- Tap a line to jump there, or tap a word to play from that word
- A lyrics editor with word timing, splitting words into parts and fixing bunched lines

### 🎨 Ambient look
- The background is a smooth color mesh taken from the cover, or live from the video as it plays
- Buttons and panels are frosted glass tinted by the colors behind them
- A wavy seek bar that rolls while music plays and settles flat when you pause
- A "most listened" bar above the seek bar shows which parts of a song you replay

### 📊 Library and stats
- Hide folders from your library (call recordings, WhatsApp audio) and optionally include voice notes
- Listening stats: time listened, plays, a 14-day chart, and top songs, artists and albums by week, month, year or all time. Everything stays on your phone, and you can turn it off or clear it

### ⬇️ Downloads and tags
- **Video to audio**: turn a video into a song with its own title, cover and a part you pick
- Download YouTube **audio** to `Music/StyrixPlayer` with the cover and tags written into the file
- Download YouTube **video** to `Movies/StyrixPlayer`, with a choice of quality (up to 1080p)
- One download queue, a progress ring on the download button, and a notification that keeps up
- Songs already on your phone are played from the file and never looked up online
- Tag editor with online lookup (iTunes and Deezer) and cover picking
- Back up and restore your playlists, likes, saved lyrics, settings and YouTube login
- Share a song, a YouTube playlist or one of your own playlists as a YouTube link

### 🌍 Everything else
- Arabic, Kurdish (Sorani) and Turkish, with right-to-left layout
- Built-in update check that downloads and installs new releases
- Crash report you can copy after a crash

## Install

1. Open the [latest release](../../releases/latest) and download the `.apk`.
2. Open it. Android asks once to allow installs from your browser or file manager.
3. Done. From then on the app tells you when a newer release is out.

Requires **Android 8.0** or newer.

## Build from source

```bash
git clone https://github.com/hamoexe/StyrixPlayer.git
cd StyrixPlayer
./gradlew assembleDebug
```

One `app` module. Main dependencies: AndroidX **media3** for playback, **NewPipeExtractor** for YouTube, and **Material Components**.

Release builds are signed with a private key that is not part of this repository, so updates only install over builds signed with the same key.

<details>
<summary><b>Releasing an update</b></summary>

<br/>

The in-app updater reads the newest release of this repository. To ship a version:

1. Bump `VERSION_NAME` and `VERSION_CODE` in `AppInfo.java` **and** `versionName` / `versionCode` in `app/build.gradle`. They must match, or the release build stops with an error.
2. Add an entry to [CHANGELOG.md](CHANGELOG.md).
3. Push a tag `vX.Y.Z`. GitHub Actions builds and signs the APK and publishes the release, using the changelog entry as the notes. Users see it in the update dialog.

</details>

## Help and feedback

- 🐞 Found a bug? [Open an issue](../../issues/new). Include your Android version and what you tapped.
- 💡 Have an idea? [Open an issue](../../issues/new) and say what you would like to see.
- ⭐ Like it? Star the repo, it helps others find it.

## Star history

<div align="center">

[![Star History](https://api.star-history.com/svg?repos=hamoexe/StyrixPlayer&type=Date)](https://star-history.com/#hamoexe/StyrixPlayer&Date)

</div>

## License

Copyright (C) 2026 hamoexe. Released under the [GNU GPL v3](LICENSE).

StyrixPlayer is free and will stay free. You can use it, study it and change it, but anyone who shares a copy or a modified version must also share its full source under the same license and keep this copyright notice, so credit always goes back to the author.

## Credits

[NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) for YouTube access, [LRCLIB](https://lrclib.net) and BiniLyrics for lyrics, and [AndroidX media3](https://developer.android.com/media/media3) for the player.

<div align="center">

<sub>Made with 💜 by <a href="https://github.com/hamoexe">hamoexe</a>, on a phone :)</sub>

</div>
