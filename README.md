# SONIQ Android Music

SONIQ is a device-first native Android player, built with Kotlin, Jetpack Compose and Android Media3.

**Current version:** 0.4.0 (development build). Built by GitHub Actions; device functionality requires validation.

## What works in code
- Playback of device music with offline accessibility and MediaStore access.
- Playback from external free sources: Audius search (public API may require credentials), Radio Browser (availability varies).
- Background playback via MediaSessionService, media controls, Bluetooth/headset transport.
- Player controls: play/pause, skip, seek, shuffle, repeat, 15/30/60-minute sleep timer.
- Album artwork, favorites, song history, playlists (create/delete/rename/add/remove), JSON backup & restore.
- Listening events and completion/skip-based personalization, artist affinity, recommendation ranking, discovery slider, artist-driven online discovery.
- Listening insights (total minutes, weekly listens, top artists and songs, time-of-day patterns).
- Local-first privacy, no app accounts or app-embedded advertisements.

## Install
1. Visit [GitHub Actions](https://github.com/KryTech23/soniq-music/actions/workflows/android-apk.yml).
2. Open the newest **successful** build.
3. Under **Artifacts**, download **SONIQ-Android-APK** and extract `app-debug.apk`.
4. Transfer to Android phone, allow sideloading from the file manager, install.

This is a **debug-signed development APK**. A stable signing certificate for upgrades isn't yet configured. You may need to uninstall an existing debug APK (losing its data) to install a fresh one.

## Restrictions and honest boundaries
- Streaming source availability is not guaranteed. Audius may require API credentials. Radio stations can insert ads.
- No unlocking Spotify, Tidal, Apple Music or YouTube Music premium playback.
- No DRM circumvention, forced ad removal, or third-party content downloading without authorization.
- Provider quality is as supplied, not automatically lossless.
- A cloud build is NOT physical-device validation; network sources, notifications and battery behavior should be tested on phone.
- Hardware-specific equalizer support depends on system audio effects.
- Acoustic similarity (BPM/key/energy) needs provider metadata or local digital signal processing; unavailable metadata is not fabricated.
