# SONIQ — device-first Android music player

Native Kotlin and Jetpack Compose Android app. No backend or app account required.

## Implemented in the first build
- Play local audio on device, with runtime permission handling.
- Online song discovery via Audius public API (availability and access subject to provider changes).
- Free internet radio stations via the Radio Browser community directory.
- Android Media3 / MediaSession background playback, media notification and Bluetooth controls.
- Local favorites and listening history.
- Basic personalized discovery from listening history and favorites.
- Dark UI, search, library and radio screens.

## Obtain the APK (no computer installs)
1. Open **Actions** in this GitHub repository.
2. Select the latest **Build SONIQ Android APK** run.
3. If the run is green, download the **SONIQ-Android-APK** artifact ZIP.
4. Extract `app-debug.apk`, transfer it to your Android phone, then install it.
5. APK is debug-signed for personal installation, **not a production release**.

## Important limitations
- This initial release is a functional baseline, not the full advanced specification.
- Commercial subscription libraries (Spotify, Tidal, Apple Music, YouTube Music) are **not** unlocked.
- Audius API requests may require an API key or fail according to provider access changes; the app reports errors instead of pretending to play.
- Radio streams may contain broadcaster advertisements, and availability varies.
- Lossless audio depends on the real source; no false quality claims.
- Streaming requires internet; local tracks work offline.
- Library data is stored on device with Android SharedPreferences and may be lost on app uninstall.
- The debug signing key is generated during the GitHub build. For reliable upgrades, use a persistent release signing key in a later release.

## Build locally (optional)
Install JDK 17, Android SDK platform 35/build-tools 35 and Gradle 8.9, then run:
```sh
gradle :app:assembleDebug
```

Sources and service terms:
- https://docs.audius.co/api/
- https://docs.radio-browser.info/
- https://developer.android.com/media/media3
