# Contributing

Install JDK 17 and Android SDK 36 as described in the README. The first Gradle build uses Google Maven, Maven Central, the Gradle Plugin Portal and the Gradle distribution service. The checked-in wrapper verifies its distribution checksum.

Use an independently named feature branch. Explain the user-visible behavior and the test evidence in the pull request. For UI changes record the OS, device, font scale, theme and whether the check used a phone or expanded window. Keep screenshots containing third-party work outside the source tree.

## Checks

```sh
scripts/verify.sh
```

The script runs unit tests, Android lint, the debug application and instrumentation builds, and release bundle compilation. On a shared development Mac it uses the machine resource gate. Run device tests on the chosen, dedicated device with its serial set in `ANDROID_SERIAL`. On a machine equipped with the gate:

```sh
agent-resource run --label "Prompix Android device tests" -- ./gradlew --max-workers=2 connectedDebugAndroidTest
```

On an independent development machine, run the Gradle command directly. Device tests can modify the debug app's local library. Use a dedicated emulator or test profile. Compile dependencies are pinned in the project and module build files.

## Strings and fixtures

Use Android string resources for visible text and accessibility actions. The interface supports English, Simplified Chinese, Traditional Chinese, Japanese, Korean, Spanish, French, German and Brazilian Portuguese. Preserve Android format placeholders when translating. Keep test catalogue JSON small, synthetic and independent of live content.

## Maintainer merge

Review the changes before running contributed build or test code locally. For a contribution from a fork, use a checkout of the upstream repository and check out the submitted PR head there with GitHub CLI. From the clean pull-request checkout, run `scripts/ship-pr.sh <number>`. It checks the PR head, requires the current base to be included, runs verification, checks the base again, and squash-merges the verified commit. GitHub CLI authentication with merge access is required. Device evidence for interface changes belongs in the PR before this step.

## Reporting problems

For app bugs, include the device model, Android version, app version and the shortest reproduction. The in-app feedback form can attach a selected image. Keep signing material, user drafts and personal contact information out of public issues. Report content or attribution issues from the work's feedback action so the editorial team receives its identifier.
