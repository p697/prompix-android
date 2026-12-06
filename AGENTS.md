# Working on Prompix Android

Read [the architecture](docs/architecture.md) before changing data or screens. Build from the Gradle Wrapper. There is no dependency on a private iOS, service or design repository.

1. Branch from the latest main checkout. Keep each change reviewable and submit it through a pull request.
2. Use the device's language, system navigation, accessibility services and display settings in user-facing flows. Add each visible string to the language resources. Verify large type and both themes.
3. Keep catalogue requests read-only. Use synthetic fixtures for automated tests. Real feedback submission reaches the support team; never submit test reports against production.
4. Persistent data belongs to the repository layer. Test interrupted writes, deletion receipts, expired pages and offline restoration for changes in these paths.
5. Run the affected tests and `scripts/verify.sh`. Device changes should also pass `connectedDebugAndroidTest` on a dedicated device. On a shared Mac equipped with `agent-resource`, the verify script joins the machine-wide queue. Use the same gate for separate heavy jobs; at most two Gradle workers.
6. Publish source and original assets only. Keep credentials, keystores, catalogue dumps, emulator data and release binaries out of Git. Inspect the staged diff before publishing.
7. Update the relevant guide when a public interface, a minimum platform, a test or a release step changes.
