# MyPlayer

A modern dark-themed Android music player built with Kotlin, Jetpack Compose and AndroidX Media3.

## Features
- Scan and browse music stored on the phone
- Search songs, artists and albums
- Songs, albums and favorites sections
- Save favorite tracks on the device
- Background playback through an Android media playback service
- Media notification and system media controls while playing
- Play/pause, previous and next track
- Shuffle and repeat modes
- Custom purple MyPlayer app icon and matching interface
- GitHub Actions workflow builds a debug APK

## Build
Open this repository in Android Studio and run the `app` configuration, or use the **Build MyPlayer APK** workflow in GitHub Actions. The APK is uploaded as the `MyPlayer-APK` workflow artifact.

## Notes
MyPlayer currently plays audio files stored on the Android device. It does not provide Spotify, YouTube Music, or other licensed streaming catalogs. Background playback and notification controls should be verified on a physical Android phone after installing the build. Android battery restrictions may affect long-running playback on some devices.
