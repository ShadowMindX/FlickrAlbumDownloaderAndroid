# Flickr Studio Downloader

An Android application for downloading Flickr album photos, built with Kotlin and Jetpack Compose.

## Features
- Flickr album download workflow
- Background downloads with Android WorkManager
- Download progress and status tracking
- Download cancellation support
- Jetpack Compose and Material 3 interface

## Tech Stack
- Kotlin 2.0.21
- Android Gradle Plugin 8.7.3
- Gradle 8.9
- Jetpack Compose
- AndroidX WorkManager 2.10.5

## Build
Run: `.\gradlew.bat assembleDebug`

APK: `app/build/outputs/apk/debug/app-debug.apk`

## Main Source Files
- MainActivity.kt
- FlickrApi.kt
- DownloadWorker.kt

## Security
Never commit API credentials, access tokens, or signing keys.

## License
No license has been specified yet.
