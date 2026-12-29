# Release guide

The release build uses application ID `ai.prompix.android`. Increase `versionCode` for every Play upload. A local build, a Play-installed build and a production rollout are separate validation steps.

## Build and sign

Run `scripts/verify.sh`. Release bundles are written to `app/build/outputs/bundle/release/` under the configured build directory. A build without an owner-supplied signing identity produces an unsigned release bundle. To prepare a Play upload use Android Studio's **Generate Signed Bundle / APK** action, select Android App Bundle and the release variant, and supply the owner's upload keystore. Store the upload key and its recovery information outside this repository. Play App Signing uses a separate distribution certificate.

To sign an already-verified unsigned bundle without rebuilding it, use a separate output file. Run the following in a protected environment with the publisher’s upload key. Let the tool prompt for the passwords.

```sh
jarsigner -keystore /path/to/upload-keystore.jks \
  -signedjar Prompix-play-signed.aab Prompix-1.0.0-rc.3-play-unsigned.aab upload-key-alias
```

For a signed bundle, check the signer with `jarsigner -verify -verbose -certs <bundle.aab>`. Run `python3 scripts/check-bundle.py <bundle.aab>` to verify ART profile files, fixture exclusion and native ELF alignment. Validate the bundle with the Android bundletool release used for submission. Upload to the internal track and install from Play. Test upgrade, launch, media playback, editing, returning from a share and a real website link from another app.

## Installable preview

The preview variant uses release optimization and a separate package, `ai.prompix.android.preview`. Install `app/build/outputs/apk/preview/app-preview.apk` to try the candidate beside a production installation. It uses the local development signing identity. Keep the preview signing identity across published updates. Build the distributable preview in the same signing environment as the previous release. An isolated emulator’s `ANDROID_USER_HOME` can cause Gradle to create a different debug keystore. Compare the SHA-256 certificate fingerprint of both APKs with `apksigner verify --print-certs` before publishing. Use `adb -s <serial> install -r <preview.apk>` to keep local data. Testers who already finished the introduction can open Settings and choose **Revisit the introduction**.

## Website association

The website operator must publish `https://prompix.ai/.well-known/assetlinks.json` associating the release package with the SHA-256 fingerprint of the **Play app signing** certificate. Retrieve that fingerprint from the correct Play Console app. User-specific or debug signing fingerprints do not belong in the production association. Validate from a Play-installed build:

```sh
adb shell pm verify-app-links --re-verify ai.prompix.android
adb shell pm get-app-links ai.prompix.android
```

Check both the unprefixed and Chinese work paths, a removed work and an ordinary website destination.

## Copied works and external apps

Test a website work link and a `prompix://work/<id>?via=qr` link on a clean device and with the reader open. Verify a Studio example, the Copied list, reopening an edited version and clearing the list. A preview build accepts the custom scheme without relying on verified link association.

Check the native handoffs with synthetic text only. Test the Doubao handoff on both a fresh installation and an initialized account. Android can accept a launch even when the receiver immediately closes. Check for the full draft on screen and ensure manual paste stays available. Check the [ChatGPT](https://chatgpt.com/.well-known/assetlinks.json) and [Doubao](https://www.doubao.com/.well-known/assetlinks.json) signing associations before changing the certificate check. Verify a new chat, complete Unicode, literal plus signs and line breaks. Try cancelling, removing the app before confirmation and copying a long prompt. Each must leave manual paste available. The instrumented suite uses an injected receiver and cannot certify how a specific external app release handles text.

## Store and quality review

- Verify the account and registered package. If the personal-account testing policy applies, allow at least twelve continuously opted-in closed testers for fourteen days before applying for production access.
- Prepare screenshots from the release candidate on Android, the full description, contact details, target audience, content rating, ads declaration, the [Android privacy policy](privacy.md) and the Data safety form. Store text and original graphics are in `fastlane/metadata/android/`. The listing covers 23 Play languages. The app interface covers nine, and the listings in other languages say so. The English phone listing includes five unretouched Android captures. The displayed catalogue works are credited to Prompix Studio under CC0-1.0, and the introduction uses bundled Prompix Studio films and stills. See the [artwork credits](onboarding-art.md). Recheck artwork rights whenever replacing a capture.
- Catalogue queries and selected interests reach the catalogue service. A feedback report may contain user text, optional contact details and a selected image. Validate every declaration using the signed build and the applicable service practices.
- Record results from a physical mid-range phone and an expanded window. Check the system back gesture, keyboard, TalkBack, 200% type, rotation, offline saved content, process death and moderation. Inspect native libraries for 16 KB page compatibility.
- Review the Play pre-launch report and device availability. Release gradually and review Android vitals before expanding.

[Play target API requirement](https://support.google.com/googleplay/android-developer/answer/11926878) · [Testing and production access](https://support.google.com/googleplay/android-developer/answer/14151465) · [Data safety](https://support.google.com/googleplay/android-developer/answer/10787469) · [Page sizes](https://developer.android.com/guide/practices/page-sizes)
