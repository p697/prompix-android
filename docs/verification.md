# Android verification

## Search and reuse

[Guide tests](../app/src/test/java/ai/prompix/android/data/WorkGuideTest.kt) cover language boundaries, ambiguous phrases, template precedence, literal search and version visibility. [Related group tests](../app/src/test/java/ai/prompix/android/reader/RelatedGroupsTest.kt) check evidence and duplicates. [Reader attention](../app/src/androidTest/java/ai/prompix/android/reader/ReaderAttentionTest.kt) checks that interruptions cancel a glance and a visit earns each signal at most once. [Library tests](../app/src/androidTest/java/ai/prompix/android/data/OfflineLibraryTest.kt) cover offline search migration, interrupted removal sync and reopening edits after the language changes.

On a dedicated emulator, search for a term with a suggested topic and switch to exact matches. Open a work with suggested phrases, switch languages, edit one phrase and return to the original. Relaunch and choose Continue. Verify that the same version opens, the original stayed intact and the shortcut does not disclose private text. Check a required input, an explicit template, and a related section with and without enough evidence for groups. Repeat with large text and a dark theme.

## Recommendation checks

[Visual preferences](../app/src/test/java/ai/prompix/android/discover/VisualPreferencesTest.kt) checks old card and preference formats, allowed request topics, competing interests, active evidence, dismissals, recent repeats and bounded selection. To compare five synthetic directions locally, run the following from the checkout. On shared development machines, use the same resource admission as for other Gradle tests.

```sh
./gradlew --no-daemon --max-workers=2 :app:testDebugUnitTest --tests '*VisualPreferencesTest'
```

The paired test holds candidate order and all other evidence constant for each of 500 sessions. It toggles direction evidence in the history and prints top-eight match totals in the test output. This isolates the local scoring change. It cannot estimate the effect of different server candidates or reader satisfaction. No reader sessions are collected.

On a dedicated emulator, try two different works with the same clear style, then refresh the recommended wall. Confirm the original selection remains checked in Settings, the next page continues the same session and disabling learning restores the selected categories for new requests. The instrumentation suite also checks that an older parent page can open offline without its original cursor.

[InterestLearningTest](../app/src/test/java/ai/prompix/android/discover/InterestLearningTest.kt) exercises partial visibility, ambiguous pauses, expiry of individual actions, legacy history, rejection, family spacing and similar artwork. Its 500 deterministic synthetic sessions check ranking behaviour under controlled labels. Measuring reader satisfaction requires a separate study.

[RecommendationMemoryTest](../app/src/androidTest/java/ai/prompix/android/data/RecommendationMemoryTest.kt) uses isolated preferences. It reopens saved signals, checks that private text stays out, verifies disabling, restoring and clearing, and changes an unseen suffix while preserving the prefix and cursor. [StudioEditionTest](../app/src/androidTest/java/ai/prompix/android/data/StudioEditionTest.kt) verifies that a prepared page cannot survive a learning reset.

On a dedicated device, scroll into a recommended wall, open a card and go back. The cards around it should stay exactly where they were. Long-press a card, choose Not interested and check that it disappears. Restore hidden works in Settings. Repeat the gallery and return with large type and the dark theme. The order can vary between sessions.

## Leaving a tab and returning to it

Scroll the wall a little, then record the screen while opening today's issue, a category, a creator and the settings, and while returning from each. Go through the frames one by one: the wall stays whole and still while the new page comes over it, and is there from the first frame of the return. Repeat from Search and Saved, and at a width of 720 dp or more, where the tabs are a rail. [Section changes](../app/src/androidTest/java/ai/prompix/android/discover/SectionChangeTest.kt)

Before this was repaired, both pages dropped by half the height of the bar, 105 px on an API 35 emulator (1080 × 2400), when a daily issue opened, and rose by as much on return. On that emulator, on 24 December 2026, no artwork of the wall moved in the recorded frames of any of these changes. The startup and journey profiles were collected there from the same code: 22,746 startup rules and 30,812 in the combined baseline, 780 of them for the letter.

## Things that must not flash

Record these and go through the frames one by one. Nothing that is on screen may give way to a grey frame, and nothing may be shown that is taken away again a moment later.

1. Finish the introduction on a fresh installation, tapping the last button at once. The gallery is there whole when it appears, and the bar answers right away.
2. Start the app cold after a visit of ten seconds or more. The gallery is whole when the launch screen leaves, and nothing in it changes afterwards. On a first start, or when nothing was set aside, its frame stays until the first works arrive; the kept copy appears only without an answer for 2.5 seconds, or without a connection.
3. Pull the gallery down. The works stay until the next ones can take their place together with their pictures; without a connection they stay for good and a message says so.
4. Change between Discover, Search and Saved, and scroll up and down: the bar leaves and returns without moving the page.
5. Open a wide work from a daily issue. The strip above its picture and the shadow below it keep their colour when the sheet has become the page.
6. Tap a picture and a film in a reader. Each comes out of its frame; the window is never black before it shows them, and closing leads back into the same frame.
7. Fling the wall ten times in a row. The next page is there before the end of the last one is reached.
8. Tap two cards at once, a card while the last work is still closing, and go back at any moment while one opens. One page opens or closes each time, and none is left empty.

## The film of a work

Use real works: a tall, a wide and a nearly square one, and one whose file has no sound.

1. Open each. The sheet unfolds with the cover, then the film appears over it without a jump, silent and repeating. A silent file has no sound button.
2. Play music in another app and open a work. The music goes on until the sound is turned on, and may continue after it is turned off. The next work keeps the choice; a new process starts silent.
3. Tap the picture, or the button in its corner. The film grows out of its frame without stopping. Pause and seek there, close, and find it at the same place on the page. Turn the phone in the whole window.
4. Scroll until less than half of the picture is left, and back. Open a related work and return. Leave the app and return. A film the reader paused stays paused.
5. Go back while the film plays. The folding sheet carries the picture that was on show.
6. Repeat with system animations off, with Battery Saver, and with Data Saver on a metered network: the cover waits with a play button. Without a connection the cover offers a retry.

On a Samsung phone at 120 Hz (25 December 2026) four openings and returns of a video work, back after a second, had 1.9% late frames and a 99th percentile of 26 ms; a picture had 2.2% and 24 ms. While a film plays the page draws one frame for each of the film's; under the editor and the sheet of related works it draws none.

[Rules](../app/src/test/java/ai/prompix/android/reader/FilmRulesTest.kt) · [Player and buttons](../app/src/androidTest/java/ai/prompix/android/reader/FilmTest.kt)

## The letter: opening and closing a work

A phone held upright shows a work as a sheet of paper: its picture folds open into its words, and folds back onto its card. Record the screen and look at the frames one by one, since the settled pages look alike whatever happened between them.

1. Open a card on a freshly started app, then again. The card keeps its picture until the sheet has taken it, the wall behind stays where it was, and nothing jumps when the sheet becomes the page. The first letters leave the picture about 0.3 seconds after the tap, while the paper is still unfolding; no letter that has landed is sent again when the full prompt arrives.
2. Go back with the button, then with a gesture from each edge. Hold the finger still halfway, return, and only then complete it. In the last frames the folded sheet and its card must be the same picture in the same place.
3. Go back while the sheet is still opening, and twice in a row. Turn the phone while it opens; the page lies open afterwards and still folds back onto its card.
4. Repeat from a daily issue, a related work inside a reader, a video and a work with several pictures. A link has no card: the page appears, and leaves by the lower edge.
5. Repeat in dark appearance, in German, at 180% type and with system animations off, when the page fades and no word flies. Read the clock against a pale, a dark and a mixed picture, at rest and scrolled to the band.

`adb shell dumpsys gfxinfo ai.prompix.android.preview reset` before four openings and returns, and again without `reset` after them, gives the share of late frames. While a finger holds the sheet still the count must stay at zero.

On an API 35 emulator (1080 × 2400, 60 Hz) the preview build with a compiled profile drew 560 frames in four openings and returns, 10 of them late (1.8%); the 99th percentile was 18 ms. It drew none in 1.5 seconds with the sheet held halfway. From the tap to the first frame of the sheet took 23 to 62 ms. These figures belong to an emulator.

On a Samsung phone at 120 Hz (1080 × 2340, 24 December 2026) the first letter leaves the picture about 0.33 seconds after the tap, the title is set at 0.7 and the last word at 1.0 to 1.1; before, the first letter left at 1.05 to 1.15 and the last word was set at 1.5. With a compiled profile four openings and returns had 2.1 to 2.3% late frames and a 99th percentile of 22 to 23 ms (2.9% and 34 ms before), and the wall 0.6 to 1.7% scrolling down with 10 to 12 ms (2.5% and 17 ms before). Without any compilation, as after a plain side-load, the openings had 3.1 to 3.3% and the wall 1.3%. [Fold](../app/src/test/java/ai/prompix/android/letter/FoldSheetTest.kt) · [Ground](../app/src/test/java/ai/prompix/android/letter/GroundTest.kt) · [Letters](../app/src/test/java/ai/prompix/android/letter/WordFlightTest.kt) · [Page](../app/src/androidTest/java/ai/prompix/android/letter/LetterPageTest.kt) · [Opening and return](../app/src/androidTest/java/ai/prompix/android/ArtworkReturnTest.kt)

## Detail reader for 1.0.0-rc.5

Compare a single portrait work in both apps. Capture the cover, the first screen of text, the related preview and the return from a second-page work. Keep captures in the session archive outside the repository.

1. Open the portrait in light and dark appearance. Check the system clock against the image, tap each toolbar control and scroll to the related works. The controls and the clock should remain legible over the band of the picture.
2. Open the pencil, return and copy the prompt. Watch the text above the shelf as the copy label changes. Scroll down, reverse direction and open another work. On return, check the width of the action on the first frame. Repeat at 200% type and with motion disabled. [Action tests](../app/src/androidTest/java/ai/prompix/android/reader/ReaderActionsTest.kt)
3. Scroll to related works before the server replies. Exercise zero, one, two and many results. Compare the related heading and the reader scroll offset on each side of the response. Open the full gallery, load another page, open a work and return. Compare the selected card's bounds during return as well as after the screen settles. [Related works tests](../app/src/androidTest/java/ai/prompix/android/reader/RelatedWorksTest.kt)

On the Android 16 Xiaomi, the previous horizontal strip on the sampled portrait kept the same height at ten swipe positions. The in-page preview now reserves each artwork's space from its media proportions and available width. The automated delayed-response checks cover result counts and title lengths beyond that live sample.

A first-frame check on Android 15 caught a 21.5 dp jump in the restored catalogue even though settled screenshots matched. The modal was measuring its fractional height with a changing status-bar inset. It now uses its own top clearance and the host's side and bottom insets. The device test freezes the animation clock at the first measurable return frame, then compares the same second-page artwork again after 300 ms.

## Gallery and reader stability for 1.0.0-rc.4

Record from before the tap until after the wall settles. On the Android 16 Xiaomi, two settled screenshots of the previous version could be identical while intervening return frames showed neighboring artworks in the opposite columns. Check the selected card and its visible neighbors on the first frame in which the wall can be recognized, through the shared transition, and after the catalogue and images finish loading.

1. Open a right-column item from the first screen, then repeat several screens down. Exercise an ordinary return and a predictive gesture, including cancellation. Compare the two edges and vertical offset of every identifiable neighboring work against the source wall.
2. Open the same portrait work cold and warm. After the entrance animation finishes, watch the lower edge of the cover and the heading as the full detail arrives. On the previous build a cold response moved the heading by about 124 physical pixels on a 1220 × 2656 Android 15 emulator. The exact path can be exercised offline with a held response in the instrumentation suite.
3. On a dedicated device, scroll a filtered wall, open a work, send the activity to the background and let the OS reclaim the process. Resume the existing task from Recents, confirm the process ID changed, and return. Compare work identities as well as coordinates. Reopening the launcher as a new task measures a different path.

The reader detail regression renders the regular reader with SQLite and a deliberately held catalogue response. It compares poster, title, prompt heading and action bounds before and after new proportions and generation metadata arrive. It also checks a longer localized title, a return to an already resolved work and saved-state restoration after the original in-memory card is lost. [Reader detail tests](../app/src/androidTest/java/ai/prompix/android/reader/ReaderDetailGeometryTest.kt)

On the Android 15 live catalogue, the previous build restored a reader correctly after process death but returned from works 22–27 to works 5–11 of the same filtered wall. On the repaired wall, the original six works returned with zero difference on all four edges. A separate run covering 67 distinct works restored seven visible works with the same edge coordinates. A deep restore can show placeholders while the catalogue pages arrive. On the same portrait work the first recognizable heading in the cold and warm opening recordings stayed at the same vertical position. Video measurements apply to the recorded samples.

The staggered-grid tests compare every measured neighbor immediately after return and after the delayed header has settled. The issue test holds an HTTP revalidation across return and then sends a 403. The pagination tests exercise snapshot expiry, changed releases, withdrawal and cancellation. [Staggered grid](../app/src/androidTest/java/ai/prompix/android/discover/StaggeredWallReturnTest.kt) · [Daily issue](../app/src/androidTest/java/ai/prompix/android/discover/DailyIssueReturnTest.kt) · [Pagination](../app/src/test/java/ai/prompix/android/discover/WallCheckpointTest.kt)

## Gallery and reader polish for 1.0.0-rc.3

On the Android 16 Xiaomi at 1220 × 2656 and 520 dpi, the previous Discover wall ran from x=26 to x=1194. The category touch targets ran from x=52 to x=896 and the first three use tiles ran from x=52 to x=1145. Compare the bounds of the actual controls and the first and last cards, allowing for fractional density rounding. Checking only the parent row can hide a registration error.

The Xiaomi upgrade also exposed a cold-start ordering issue when the live wall arrived before the use directory. The sole image-to-prompt tool and the tool at the end of the populated row now have separate lazy-list keys. The new regression draws an empty directory, supplies nine use cards, checks both first-screen edges, then scrolls, opens a category, returns and refreshes its metadata. The initial rail starts at the first use while a deliberately scrolled rail retains its position.

The API 35 rehearsal used the same four bundled works on both builds. At 1220 × 2656 the drummer cover moved from y=286 to y=78 in the integrated reader. The previous build exposed only 19 px of the prompt header. The first revised reader exposed 328 px of the prompt body. At 1220 × 1950 the first revision left only 45 px of the body. That capture led to measuring the actual heading and reserving room for the prompt and language control before sizing the cover. The revised short-screen capture showed 236 px of prompt body at y=1428–1664.

The rehearsal also covered light and dark reader controls, a live search, saved collections, editing, 200% text, an expanded two-pane window, system animations disabled, and a partially completed system back gesture. The short-window test scrolls the wall first, opens a named card and compares all four edges after return. Cancellation must keep the reader's paragraph and offset.

An early shared transition exposed a flat-colored source card for a decoded frame on each of three journeys. Its recorded duration was 209 ms on the tall device, 82 ms on the short device and 78 ms in dark mode. In the final preview all 45 decoded frames across those same three entries retained image detail in the source region. These are screen-recording samples and do not measure presentation frame rate. On the scrolled short-window wall, both cancellation and completed return preserved the expected position. The English search test opened a real first-party result and came back to that result with the keyboard dismissed.

The JVM suite passed 27 tests. The API 35 first pass reported 38 tests, with 37 executed successfully and one Android 8-specific case skipped. All seven final API 35 reader-specific cases passed. The Android 8 full suite passed all 39 cases. After the final cover handoff, all eight targeted Android 8 transition, bitmap and reader cases passed. The ART startup and gallery-to-reader profile collections both completed. The imported startup profile contains 22,003 rules and the combined baseline contains 30,386. The profile was collected during this revision before the final decoded-cover handoff. [Profile collection](../benchmark/README.md)

Targeted regression sources cover the gallery edges, label overflow, gesture cancellation, short portrait reading, image recovery, settings controls and atomic collection membership. The UI tests use synthetic data. [Layout assertions](../app/src/androidTest/java/ai/prompix/android/discover/GalleryLayoutTest.kt) · [Back gesture regression](../app/src/androidTest/java/ai/prompix/android/ArtworkReturnTest.kt) · [Reader geometry](../app/src/androidTest/java/ai/prompix/android/reader/ReaderAnchorTest.kt)


## First-run rebuild for 1.0.0-rc.2

The first API 35 pass exercised the six local films, full prompts, interest selection and reader with 24 instrumented tests. The startup and journey collections both completed on an Android 15 ARM64 emulator. The imported startup profile has 21,681 rules. The combined release baseline has 29,965 distinct rules. The journey covers completing the introduction, scrolling the gallery, opening a work and returning to the wall. Collection counts describe ART coverage. [Performance checks](../benchmark/README.md)

The rebuilt candidate passed all 26 JVM tests in eight suites. The final device suite passed all 30 tests on Android 8.0 (API 26, 8.447 seconds) and Android 15 (API 35, 23.844 seconds). Coverage includes the six offline video resources, localized prompts, selecting one to three interests, retrying a failed preference write, four readable Studio works, revision-specific removal and preservation of newer saved versions. The Google Play introduction and interest captures show the optimized Android preview.

A separate optimized-preview cold launch exposed an Android 8 crash drawing a hardware bitmap into a software canvas. After limiting Coil to software bitmaps on API 26 and 27, the targeted loader regression passed. With Android 8 airplane mode active and an HTTP control request failing, a clean optimized install reached the interest picker, the Studio wall and its reader. The system clipboard contained all 701 characters of the selected Studio prompt. The crash log was empty, and the HTTP control worked again after restoring the test device’s connection.

The full visual pass covered a short English phone and a 1220 × 2656, 520-dpi Simplified Chinese window, plus dark appearance and 200% text. The interest grid reflows to a scrollable single column at large type. Two focused interaction tests passed after adjusting the cross-screen transition. A fresh offline Chinese API 35 install showed all four local works after a single interest selection, with the network-only tool row hidden.

The preview updated an existing installation on a Xiaomi 25113PN0EC running Android 16 using the previous preview signing certificate. The original install timestamp and saved interest selections were retained. The Chinese replay, swipe, interest step and Back action worked. A five-second on-device recording contained 138 decoded frames and no near-black central film frames. A separate API 35 emulator recording showed intermittent black film frames during playback. The two recordings describe different devices. The phone also exposed a small clip at the bottom of the interest grid. Its row height now accounts for the localized heading and the actual number of rows. The repeated Chinese 1220 × 2656 check measured 594 px for every tile and 52 px from the last row to the primary action. Previously the last row lost 25 px at this density.

The on-device flows to repeat after changing the introduction are a fresh offline launch, drag and side-tap navigation, copying a complete prompt, entering Discover with one press, returning with system Back during a replay, and replaying from Settings after a preview update. Compare a short and tall phone, both appearances and 200% type. Reserve clearing app data for a dedicated test installation.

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
