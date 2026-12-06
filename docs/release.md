# Release guide

The release build uses application ID `ai.prompix.android`. Increase `versionCode` for every Play upload. A local build, a Play-installed build and a production rollout are separate validation steps.

## Build and sign

Run `scripts/verify.sh`. Release bundles are written to `app/build/outputs/bundle/release/` under the configured build directory. A build without an owner-supplied signing identity produces an unsigned release bundle. To prepare a Play upload use Android Studio's **Generate Signed Bundle / APK** action, select Android App Bundle and the release variant, and supply the owner's upload keystore. Store the upload key and its recovery information outside this repository. Play App Signing uses a separate distribution certificate.

For a signed bundle, check the signer with `jarsigner -verify -verbose -certs <bundle.aab>`. Validate the bundle with the Android bundletool release used for submission. Upload to the internal track and install from Play. Test upgrade, launch, media playback, editing, returning from a share and a real website link from another app.

## Installable preview

The preview variant uses release optimization and a separate package, `ai.prompix.android.preview`. Install `app/build/outputs/apk/preview/app-preview.apk` to try the candidate beside a production installation. It uses the local development signing identity. Keep production upload signing separate.

## Website association

The website operator must publish `https://prompix.ai/.well-known/assetlinks.json` associating the release package with the SHA-256 fingerprint of the **Play app signing** certificate. Retrieve that fingerprint from the correct Play Console app. User-specific or debug signing fingerprints do not belong in the production association. Validate from a Play-installed build:

```sh
adb shell pm verify-app-links --re-verify ai.prompix.android
adb shell pm get-app-links ai.prompix.android
```

Check both the unprefixed and Chinese work paths, a removed work and an ordinary website destination.

## Store and quality review

- Verify the account and registered package. If the personal-account testing policy applies, allow at least twelve continuously opted-in closed testers for fourteen days before applying for production access.
- Prepare screenshots from the release candidate on Android, the full description, contact details, target audience, content rating, ads declaration, the [Android privacy policy](privacy.md) and the Data safety form. Store text and original graphics are in `fastlane/metadata/android/`. Add device screenshots captured from this candidate after checking the rights for the displayed works.
- Catalogue queries and selected interests reach the catalogue service. A feedback report may contain user text, optional contact details and a selected image. Validate every declaration using the signed build and the applicable service practices.
- Record results from a physical mid-range phone and an expanded window. Check the system back gesture, keyboard, TalkBack, 200% type, rotation, offline saved content, process death and moderation. Inspect native libraries for 16 KB page compatibility.
- Review the Play pre-launch report and device availability. Release gradually and review Android vitals before expanding.

[Play target API requirement](https://support.google.com/googleplay/android-developer/answer/11926878) · [Testing and production access](https://support.google.com/googleplay/android-developer/answer/14151465) · [Data safety](https://support.google.com/googleplay/android-developer/answer/10787469) · [Page sizes](https://developer.android.com/guide/practices/page-sizes)
