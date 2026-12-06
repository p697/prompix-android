# Prompix performance

The performance suite launches the real app through the launcher and uses its public accessibility tree. Two test-only builds replace the catalogue and image HTTP transports with local fixtures. The fixture serves 90 original geometric studies in three pages, including 480-pixel thumbnails and full-size covers. Parsing, SQLite, image decoding, composition and navigation use the shipping implementation. These measurements cover app work on a deterministic feed. Network latency and production image transfer require a separate live-device check.

## Devices and build variants

Use one dedicated, unlocked physical Android 13+ phone in compact portrait with English app language, standard font size and gesture navigation. Record device model, Android version, refresh rate, compilation mode, commit and thermal state. Keep refresh rate and system animation settings consistent between comparison runs. Let the phone cool between runs. Disconnect extra devices before using connected Gradle tasks. The app variants have their own package names and store their own test data.

| Variant | Target package | Use |
| --- | --- | --- |
| benchmark | ai.prompix.android.benchmark | Minified, resource-shrunk, non-debuggable build. Measures startup and frame timing. |
| profileGen | ai.prompix.android.profilegen | Non-debuggable, unminified build. Generates source-level ART profile rules for R8 to map to the release APK. |

Only the two variants include the fixture application, original PNGs and shell-permission-protected setup receiver. These target manifests also remove internet permission. The receiver sets three onboarding preferences in the test package before each run. Tests leave device settings, personal libraries, clipboard and feedback endpoints untouched. UI interactions open a reader and return to the same gallery.

## Measure

On the shared development Mac, prefix each Gradle invocation with the machine resource gate, for example:

```sh
~/.local/bin/agent-resource run --label "Android gallery benchmarks" -- ./gradlew --max-workers=2 :benchmark:connectedBenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=ai.prompix.benchmark.GalleryBenchmark
```

On a dedicated development machine, use the same Gradle arguments directly. AndroidX produces JSON measurements and Perfetto traces under the benchmark module’s configured build directory, inside `outputs/connected_android_test_additional_output`. Archive this run before invoking the same variant again. Record per-device distributions, including cold-start median and P95 from the raw samples and `frameOverrunMs` P95 for each gesture journey. Open outlier traces in Perfetto.

- **Cold welcome** measures 20 process-cold first-screen launches with the tour marked incomplete. It keeps disk caches between iterations. Onboarding state is reset outside the measured block.
- **Cold returning gallery** measures 20 cold starts with the tour complete. The test waits for an actual fixture card. AndroidX startup timing reports initial display. An accessibility wait is a correctness check and does not redefine the time-to-initial-display metric.
- **Scroll wall** records frame timing across four forward swipes and two reverse swipes in the loaded gallery.
- **Open and return** records frame timing while opening a full prompt, waiting for the reader actions and navigating back.

The default compilation mode is `None`. After importing a measured baseline profile, rebuild and repeat with `-Pandroid.testInstrumentationRunnerArguments.profileCompilation=required` to measure partial compilation with an installed profile. Confirm the resulting package carries the profile and record the two modes separately. Give emulator instrumentation its own functional smoke result. The timing suite rejects emulators.

## Generate and install ART profiles

Use the same dedicated phone, or a dedicated Android 13+ emulator for profile generation only. The profile run exercises onboarding, gallery scrolling, a loaded reader and system back. The startup subset contains the first launch. No system root or paid device service is required for the supported generation device.

```sh
~/.local/bin/agent-resource run --label "Android baseline profile" -- ./gradlew --max-workers=2 :benchmark:connectedProfileGenAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=ai.prompix.benchmark.StarterProfile
```

Collect both passing methods on the same device with the same target build. AndroidX Benchmark 1.4.1 writes a startup profile for `StarterProfile#startup` and a baseline profile for `StarterProfile#journey`. Each has a stable filename and a timestamped copy under `outputs/connected_android_test_additional_output` in the benchmark build directory. Save the stable file outside the build directory before rerunning an individual method, since Gradle can clear the previous connected-test output. To rerun only the journey, replace the class argument above with `-Pandroid.testInstrumentationRunnerArguments.class=ai.prompix.benchmark.StarterProfile#journey`.

```sh
python3 benchmark/install-profile.py \
  --startup-profile /path/to/StarterProfile_startup-startup-prof.txt \
  --journey-baseline /path/to/StarterProfile_journey-baseline-prof.txt
```

The importer verifies Prompix rules and excludes fixture-only code. It writes the startup collection to `startup-prof.txt` and merges both collections into `baseline-prof.txt`, combining flags for shared methods. Both files go in `app/src/main/generated/baselineProfiles/`. Inspect the diff and record the device, commit, run date and test results in the PR. Verify the rebuilt APK contains `assets/dexopt/baseline.prof` and the release bundle contains its ART profile metadata. Commit profiles only after genuine device generation. The geometric artwork is original test data and can be reproduced using `python3 benchmark/target/paint.py`.

References: [Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview), [metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics), [Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/create-baselineprofile).
