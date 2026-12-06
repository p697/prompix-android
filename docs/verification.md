# Android verification

## First-run rebuild for 1.0.0-rc.2

The first API 35 pass exercised the six local films, full prompts, interest selection and reader with 24 instrumented tests. The startup and journey collections both completed on an Android 15 ARM64 emulator. The imported startup profile has 21,681 rules. The combined release baseline has 29,965 distinct rules. The journey covers completing the introduction, scrolling the gallery, opening a work and returning to the wall. Collection counts describe ART coverage. [Performance checks](../benchmark/README.md)

The on-device flows to repeat after changing the introduction are a fresh offline launch, drag and side-tap navigation, copying a complete prompt, choosing one and three interests, returning with system Back, and replaying from Settings after a preview update. Compare a short and tall phone, both appearances and 200% type. Reserve clearing app data for a dedicated test installation.

## Earlier candidate 1.0.0-rc.1 on 6 December 2026

| Evidence | Result | Coverage |
| --- | --- | --- |
| Gradle debug JVM tests | 26 passed across 8 JUnit XML reports, with zero skipped, failed or errored tests | Work and issue links, catalogue parsing, model names, recommendation ordering, template substitution, attribution, related-work queries, Play review eligibility and widget cache freshness |
| Debug instrumentation on the Android 15 AOSP ARM64 emulator (API 35) | AndroidJUnitRunner reported 22 of 22 passed in 21.663 seconds | Compact and expanded navigation (3), SQLite, creator queries and offline behaviour (10), discovery interactions (2), welcome and interest selection (2), reader scroll anchoring (3), feedback form (1), widget layout (1) |
| Shrunk preview build on the same emulator | The preview APK installed. The visual walkthrough produced ten app screenshots. | Welcome, interests, discovery, search, library, reader, editor, offline state, expanded window and dark appearance |

The instrumentation suite reopened the database after closing it, migrated older schemas, rolled back an invalid collection update, preserved edited template fields and exercised offline reads, rate limiting and moderation with synthetic HTTP responses. The feedback test validated a form locally. The widget test inflated compact, wide and empty RemoteViews. The instrumentation time measures test execution. Startup timing and frame latency require separate measurements.

The candidate application source is commit `1ab2832f8b6398746973608239d1ada5698181ba`. The release bundle tested on Android 8 had SHA-256 `10ec0881a67e3a51b7cb8f42981a5a9a2097d51dd481801b8b3d7d28f2bcf5ca`. The optimized preview had SHA-256 `88972c65f7422da21754c0631703cde91b3297c69562271b37830076040099e2`. For future releases retain the commit, artifact checksums, device model and test report together. Store screenshots containing third-party catalogue images and private device logs outside this repository.

## Earlier candidate cross-version and release checks

- Android 16 (API 36), AOSP ARM64. All 19 instrumented tests available for this run passed. The optimized preview installed, launched and exposed its first-run action at 200% font size.
- Android 8.0 (API 26), AOSP ARM64. The first run passed 18 of 19 instrumented tests. One test cast SQLiteOpenHelper to an interface the platform added later. After switching that test to an explicit close, its migration assertion passed on its targeted rerun. Both the preview and the production package launched at 200% font size. The production APK was extracted from the release AAB with bundletool and a local test key. The old AOSP image displayed a system Intent Filter Verification Service crash dialog during production installation. The application opened after the system dialog was dismissed. Production App Links need a separate Play-signed test.
- The full Gradle verification passed. Debug lint reported zero errors and 27 warnings. Release lint reported zero errors and 29 warnings, covering dependency updates, resource version qualifiers and Kotlin extension suggestions. Bundletool validated the release AAB and reported 16 KB APK alignment.
- The measured startup collection contains 15,782 rules. The gallery-to-reader journey contains 24,445. Their release baseline includes 24,568 distinct rules. Every captured rule was present in the corresponding merged Gradle profile before shrinking. The AAB includes compiled ART profile data and metadata. All four native graphics libraries have 16 KB ELF load-segment alignment.
- On Android 15, the optimized preview returned a matching creator from a global text search and opened that creator’s page. Five 1080 × 1920 Play screenshots were captured using first-party works and app illustrations. The publication check verifies their format and the nine localized listings.

## Reproduce and extend the checks

1. Read the contributor and agent instructions, then locate the screen or data owner in the architecture guide. The Android project builds from a standalone checkout. [Contributor guide](../CONTRIBUTING.md) · [Agent instructions](../AGENTS.md) · [Architecture](architecture.md)
2. Use the project verification script for the JVM tests, lint, build variants and release bundle. Gradle writes JUnit XML under the app build directory at `test-results/testDebugUnitTest/`. [Verification script](../scripts/verify.sh)
3. With one test device connected, run `./gradlew --max-workers=2 :app:connectedDebugAndroidTest` under the applicable device and build admission rules. Add regressions to the matching test source set. [JVM tests](../app/src/test/java/ai/prompix/android) · [Device tests](../app/src/androidTest/java/ai/prompix/android)
4. To investigate a catalogue discrepancy, start from `FeedQuery`, the decoder and the repository. The public HTTPS v3 service supplies read-only feed, browse, creator, detail, issue and removal responses. Its server implementation is maintained separately. This repository contains the consuming code and synthetic examples. Preserve the release-bound cursor, requested detail revision, original text and language fallback. Check the removal checkpoint before returning saved content. A first-party feedback submission goes to a separate endpoint only after an explicit user action. [Models](../app/src/main/java/ai/prompix/android/data/Models.kt) · [Response decoding](../app/src/main/java/ai/prompix/android/data/Wire.kt) · [Repository](../app/src/main/java/ai/prompix/android/data/PrompixRepository.kt) · [Offline scenarios](../app/src/androidTest/java/ai/prompix/android/data/OfflineLibraryTest.kt)
5. Use the benchmark fixtures for reproducible performance journeys and the release guide for Play-track verification. [Performance checks](../benchmark/README.md) · [Release guide](release.md)

## Release evidence still needed

- Install the signed release from a Google Play internal test track with a tester account, then copy from the work reader five times and stay on that screen. Check that a Play review card can be launched and the reader resumes smoothly. Google Play controls display and does not report whether the user submitted a rating. The JVM policy tests cover the source of installation, copy threshold, version and 90-day cooldown. Preview and benchmark builds omit the review SDK. [Policy tests](../app/src/test/java/ai/prompix/android/review/ReviewPolicyTest.kt) · [Google Play review testing](https://developer.android.com/guide/playcore/in-app-review/test)
- Run the signed candidate from a Play test track. Verify the signing certificate, domain associations, release links, Data safety declarations and Play pre-launch report against that artifact.
- Measure cold startup and scroll frame overruns on a named physical mid-range phone, and check video playback, battery use and memory under realistic mixed-media browsing.
- Walk the complete flow with TalkBack on a physical device. Check system back, a 200% font scale, keyboard input, process death, real launcher placement and resizing, and folding or multi-window transitions. The automated large-type and navigation checks cover selected screens.
- Check real network transitions, OEM playback and translated layouts in each shipping locale. The local tests simulate service failures and verify storage recovery. Use an authorized test support endpoint for a full feedback-delivery rehearsal.
