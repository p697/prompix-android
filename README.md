# Prompix for Android

Discover an image, video or game, copy the prompt behind it, and adapt a personal version. The Android client reads the public Prompix catalogue. Saved prompts, versions, collections and interests live on the device.

<p>
  <img width="24%" alt="Six silent Studio films with a prompt to copy" src="fastlane/metadata/android/en-US/images/phoneScreenshots/05-copy-your-first-prompt.png">
  <img width="24%" alt="Choosing visual interests" src="fastlane/metadata/android/en-US/images/phoneScreenshots/04-choose-interests.png">
  <img width="24%" alt="A saved gallery of six artworks" src="fastlane/metadata/android/en-US/images/phoneScreenshots/01-saved-gallery.png">
  <img width="24%" alt="Reading the prompt for a misty island scene" src="fastlane/metadata/android/en-US/images/phoneScreenshots/02-read-a-prompt.png">
</p>

## Try it on Android

Download the preview APK and its checksum from [GitHub Releases](https://github.com/p697/prompix-android/releases). It installs alongside a future Play build on Android 8.0 or newer. Android keeps each installation’s saved works and private versions separate.

## Build from source

Install JDK 17, Android SDK Platform 36, Build Tools 36.0.0 and platform-tools. Set `ANDROID_HOME` or use the SDK location in Android Studio. Open this repository as a Gradle project and select the **app** run configuration. The minimum device version is Android 8.0 (API 26).

```sh
./gradlew --max-workers=2 :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug uses the application ID `ai.prompix.android.debug`. The production application ID is `ai.prompix.android`. The film introduction and a small Prompix Studio edition travel with the app. Browsing the current online catalogue requires an internet connection. No account, API key or sibling repository is needed.

## Develop

- [Product guide](docs/product.md) walks through discovery, editing and saving, and compares the Android, iPhone and web experiences.
- [Contributor guide](CONTRIBUTING.md) covers tools, tests, localization and pull requests.
- [Agent instructions](AGENTS.md) give an entry point for automated contributors.
- [Architecture](docs/architecture.md) describes navigation, the feed, offline storage and deletion.
- [Verification record](docs/verification.md) lists observed test results, their scope and checks to repeat before release.
- [Performance checks](benchmark/README.md) explain how to collect reproducible profiles and measure on a physical device.
- [Android privacy policy](docs/privacy.md) describes device storage and network requests.
- [Release guide](docs/release.md) covers signing, device verification and Google Play submission.

## License and content

New client source is distributed under the [Apache License 2.0](LICENSE). The Gradle Wrapper carries its upstream notices. The catalogue, third-party media, creator identities and Prompix marks have separate rights. The first-run films, prompts and interest covers are original Prompix Studio works released under CC0. See the [first-run artwork credits](docs/onboarding-art.md). Keep third-party catalogue downloads out of commits. Each work links to its original source and license when available.
