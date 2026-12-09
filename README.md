# SONIQ — device-first Android music app

Version 0.3.0. Kotlin, Jetpack Compose, Media3, Android 8.0+.

## Available features
- Local audio scanning and offline local playback.
- Internet radio station directory and stream playback.
- Audius public track search and stream requests (may require provider API authentication).
- Background MediaSession playback with Android controls.
- Favorites, recent tracks and local interest-weighted recommendations.
- Playlists: create, rename, remove, add tracks, remove tracks, play sequentially.
- Expanded Now Playing: seeking, shuffle, repeat, next/previous, sleep timer (15/30/60 minutes).
- Device system equalizer shortcut when available.
- Local listening insights.
- Album artwork loading where provided by music sources.
- Smart Mix personalized queue from recent/favorite songs, and discovery using recent artists.
- Export library backup as JSON and import playlists from a compatible backup.
- No account, no app-inserted ads, no cloud database.

## Get an APK
Open [GitHub Actions](https://github.com/KryTech23/soniq-music/actions/workflows/android-apk.yml).
Download the SONIQ-Android-APK artifact from the latest successful build, unzip, and install app-debug.apk.

## Limitations / verification
GitHub Actions verifies compilation and artifact creation only. This does not mean physical-device
playback or external APIs were tested. Internet radio stations may contain broadcaster ads.
Audius can require an API key; no paid catalog access is bypassed.
Offline downloads, Spotify-scale recommendations, streaming lyrics, custom lossless processing,
crossfade, BPM DJ and arbitrary ad removal are not implemented.
JSON backup export includes playlists, favorites and history but import restores playlists, favorites and history.
Debug builds are not release-signed; upgrade between independent debug builds may require uninstall.
Uninstalling deletes app data: export backups first.
