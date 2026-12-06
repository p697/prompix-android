# Android verification

## Recorded run on 6 December 2026

| Evidence | Result | Coverage |
| --- | --- | --- |
| Gradle debug JVM tests | 21 passed across 6 JUnit XML reports, with zero skipped, failed or errored tests | Work and issue links, catalogue parsing, model names, recommendation ordering, template substitution, attribution and widget cache freshness |
| Debug instrumentation on the Android 15 AOSP ARM64 emulator (API 35) | AndroidJUnitRunner reported 18 of 18 passed in 18.962 seconds | Compact and expanded navigation (3), SQLite and offline behaviour (9), discovery interactions (2), welcome and interest selection (2), feedback form (1), widget layout (1) |
| Shrunk preview build on the same emulator | The preview APK installed. The visual walkthrough produced ten app screenshots. | Welcome, interests, discovery, search, library, reader, editor, offline state, expanded window and dark appearance |

The instrumentation suite reopened the database after closing it, migrated older schemas, rolled back an invalid collection update, preserved edited template fields and exercised offline reads, rate limiting and moderation with synthetic HTTP responses. The feedback test validated a form locally. The widget test inflated compact, wide and empty RemoteViews. The instrumentation time measures test execution. Startup timing and frame latency require separate measurements.

These observations apply to the build snapshot used for that run. The retained instrumentation transcript does not identify an immutable source commit. For the next release, capture the Git SHA and artifact checksum alongside the device model, API level, test report and any screenshots. Keep third-party catalogue images and private device logs outside this repository.

## Reproduce and extend the checks

1. Read the contributor and agent instructions, then locate the screen or data owner in the architecture guide. The Android project builds from a standalone checkout. [Contributor guide](../CONTRIBUTING.md) · [Agent instructions](../AGENTS.md) · [Architecture](architecture.md)
2. Use the project verification script for the JVM tests, lint, build variants and release bundle. Gradle writes JUnit XML under the app build directory at `test-results/testDebugUnitTest/`. [Verification script](../scripts/verify.sh)
3. With one test device connected, run `./gradlew --max-workers=2 :app:connectedDebugAndroidTest` under the applicable device and build admission rules. Add regressions to the matching test source set. [JVM tests](../app/src/test/java/ai/prompix/android) · [Device tests](../app/src/androidTest/java/ai/prompix/android)
4. To investigate a catalogue discrepancy, start from `FeedQuery`, the decoder and the repository. The public HTTPS v3 service supplies read-only feed, browse, creator, detail, issue and removal responses. Its server implementation is maintained separately. This repository contains the consuming code and synthetic examples. Preserve the release-bound cursor, requested detail revision, original text and language fallback. Check the removal checkpoint before returning saved content. A first-party feedback submission goes to a separate endpoint only after an explicit user action. [Models](../app/src/main/java/ai/prompix/android/data/Models.kt) · [Response decoding](../app/src/main/java/ai/prompix/android/data/Wire.kt) · [Repository](../app/src/main/java/ai/prompix/android/data/PrompixRepository.kt) · [Offline scenarios](../app/src/androidTest/java/ai/prompix/android/data/OfflineLibraryTest.kt)
5. Use the benchmark fixtures for reproducible performance journeys and the release guide for Play-track verification. [Performance checks](../benchmark/README.md) · [Release guide](release.md)

## Release evidence still needed

- Install the signed release from a Google Play internal test track with a tester account, then copy from the work reader five times and stay on that screen. Check that a Play review card can be launched and the reader resumes smoothly. Google Play controls display and does not report whether the user submitted a rating. The JVM policy tests cover the source of installation, copy threshold, version and 90-day cooldown. Preview and benchmark builds omit the review SDK. [Policy tests](../app/src/test/java/ai/prompix/android/review/ReviewPolicyTest.kt) · [Google Play review testing](https://developer.android.com/guide/playcore/in-app-review/test)
- Run the signed candidate from a Play test track. Verify the signing certificate, domain associations, release links, Data safety declarations and Play pre-launch report against that artifact.
- Measure cold startup and scroll frame overruns on a named physical mid-range phone, and check video playback, battery use and memory under realistic mixed-media browsing. Exercise API 26 and a current target-version device as well as the API 35 emulator.
- Walk the complete flow with TalkBack on a physical device. Check system back, a 200% font scale, keyboard input, process death, real launcher placement and resizing, and folding or multi-window transitions. The automated large-type and navigation checks cover selected screens.
- Check real network transitions, OEM playback and translated layouts in each shipping locale. The local tests simulate service failures and verify storage recovery. Use an authorized test support endpoint for a full feedback-delivery rehearsal.
