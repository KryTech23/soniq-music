# SONIQ — Android Music App

SONIQ 1.3.0 · Kotlin · Jetpack Compose · Android Media3 · Android 8.0+

Device-first music playback with personal recommendations, compatible free music sources and local storage. The app requires **no sign-up, cloud database, dedicated backend or paid API keys** for its locally stored features.

## Features implemented
### Playback
- On-device MediaStore music scanning and offline playback.
- MediaSessionService background audio, screen-off playback, Bluetooth transport and lock-screen media controls.
- Android audio focus and pause when headphones disconnect.
- Queue playback, seek controls, next/previous, intelligent shuffle, repeat-one/repeat-all, and sleep timer (15/30/60 minutes).
- Accurate audio format info from Media3's selected audio track, where exposed by a provider.
- Native audio effects via Android Equalizer and BassBoost (5 bands mapped to the device's available bands), several presets and user controls.
- MP3, AAC, WAV, FLAC, OGG, Opus and formats supported by device/Media3; no false claims about lossy audio being lossless.

### Library
- Favorites and recent unique listening history stored on device.
- Custom playlists: create, rename, delete, add/remove tracks, reorder tracks and play sequentially.
- Import personal audio files with the Android document picker, copy to SONIQ private storage for true offline use; remove copies with confirmation.
- Search tracks on the phone and filter favorites.
- JSON backup/export and restore of playlists, favorites, recent tracks and listening events.
- Album artwork and song metadata where provided by sources.
- Public-domain/CC0 licensed Internet Archive music search and authorized offline downloads with license metadata checks, HTTPS download restriction and 250 MB/file limit.

### Discovery & personalization
- Local listening events: completed tracks, time listened, early skips, replays and preferences.
- Content ranking with 35% personal taste, 25% title similarity, 15% artist affinity, 10% genre, 10% discovery and 5% time-of-day context.
- Time decay, genre matching, repetition suppression, artist diversity and adjustable discovery slider.
- Daily Mix, On Repeat, Release Radar (only tracks with supported release date metadata).
- Smart DJ mood sessions for Gym, Drive, Focus, Chill, Party and Night using available metadata and licensed streams.
- Song radio, artist-based discovery and search-generated queues.
- Personal listening analytics: weekly/monthly/annual minutes, artists, completion and skips, local-hour listening patterns.

### DJ Mix Studio (1.3.0)
- Enable beat sync from the full player's **DJ Mix** button or **Settings > DJ Mix Studio**.
- Choose current queue, Liked, phone music, imported files or a custom playlist.
- Detect approximate BPM on owned, locally accessible audio using Android's native MediaExtractor/MediaCodec PCM decoder and energy autocorrelation. For streamed tracks, manually set the BPM.
- Tap tempo to determine the master BPM or assign a manual BPM to the currently playing song.
- Tempo-order songs by proximity to the last detected BPM; speed-match within ±8%.
- Loop a 4, 8, 16 or 32-beat phrase at a user-chosen cue. Tap the active beat-count again or **End loop** to stop.
- Automatically fade out near a track's end and fade into the next track on a bar-length schedule while preserving background playback controls.

DJ mixing is deliberately conservative. The estimated BPM may be half/double-time or inaccurate, especially on ambient, irregular or live tracks. User-tapped loop start is a manual cue, not automatically detected downbeats; looping has approximately 80ms scheduling resolution. Transitions are fade-to-next, **not two-deck overlapping equal-power crossfades**, and may be less smooth on slow streams. Sound pitch and phase matching are not guaranteed.

### Streaming
- Audius track search and authorized music streaming, subject to their publicly available API/access controls.
- Radio Browser internet radio directory.
- Internet Archive audio verified as public-domain/CC0 (search results dependent on metadata licensing and source availability).
- The app does not insert advertisements, use advertising SDKs or sell listening data.

## Get your installable APK
1. Open [Build SONIQ Android APK](https://github.com/KryTech23/soniq-music/actions/workflows/android-apk.yml).
2. Open the **latest successful** run.
3. Under **Artifacts**, select **SONIQ-Android-APK**.
4. Unzip `app-debug.apk`, copy it to your Android phone and install it.

The APK is debug-signed for personal sideloading, **not** production-signed for Play Store release. An APK from a fresh CI runner can use a different signing key from a prior build. Back up data first if Android requires reinstalling.

## Build and QA
The GitHub Actions workflow runs:
- `testDebugUnitTest` (listening-event JUnit tests)
- `lintDebug` (Android lint quality check)
- Free music provider connectivity probes (read-only, nonblocking)
- `assembleDebug` and uploaded APK verification.

A separate Android emulator workflow attempts a launch/navigation smoke test. Device audio output and provider playback still require a real phone to validate.

## Intentionally unsupported or not guaranteed
- No subscription bypass or DRM circumvention for Spotify, Apple Music, Tidal or YouTube Music.
- No forced removal of server-side advertisements on third-party radio/streaming providers.
- Some external catalog APIs can require keys or change, and a station may be unavailable in a region.
- True lossless audio cannot be generated from a lossy provider.
- Basic synchronized lyrics are available on supported tracks through LRCLIB. DJ BPM estimation is provided for locally accessible music, but musical key detection, sample-accurate beat grids, two-deck overlapping crossfade and Android Auto certified browse UI are not included.
- Backend-independent architecture means no social sharing or cross-device sync without connecting an optional service.
- Sound effects depend on device hardware support. Genre and release metadata vary by source.
- Playlists, music files and personal profile remain on device by default.

All features are intended for personal use. External music copyrights and streaming rules still apply.
