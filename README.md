# Prompix for Android

Discover an image, video or game, copy the prompt behind it, and adapt a personal version. The Android client reads the public Prompix catalogue. Saved prompts, versions, collections and interests live on the device.

## Run the app

Install JDK 17, Android SDK Platform 36, Build Tools 36.0.0 and platform-tools. Set `ANDROID_HOME` or use the SDK location in Android Studio. Open this repository as a Gradle project and select the **app** run configuration. The minimum device version is Android 8.0 (API 26).

```sh
./gradlew --max-workers=2 :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug uses the application ID `ai.prompix.android.debug`. The production application ID is `ai.prompix.android`. Public browsing requires an internet connection. No account, API key or sibling repository is needed.

## Develop

- [Contributor guide](CONTRIBUTING.md) covers tools, tests, localization and pull requests.
- [Agent instructions](AGENTS.md) give an entry point for automated contributors.
- [Architecture](docs/architecture.md) describes navigation, the feed, offline storage and deletion.
- [Release guide](docs/release.md) covers signing, device verification and Google Play submission.

## License and content

New client source is distributed under the [Apache License 2.0](LICENSE). The Gradle Wrapper carries its upstream notices. The catalogue, third-party media, creator identities and Prompix marks have separate rights. Keep downloaded works out of commits. Each work links to its original source and license when available.
