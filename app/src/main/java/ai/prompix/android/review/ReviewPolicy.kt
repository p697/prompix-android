package ai.prompix.android.review

internal object ReviewPolicy {
    private const val MIN_COPIES = 5
    const val COOLDOWN_MILLIS = 90L * 24 * 60 * 60 * 1000

    fun acceptsInstall(packageName: String, developmentBuild: Boolean, installer: String?) =
        packageName == "ai.prompix.android" && !developmentBuild && installer == "com.android.vending"

    fun countCopy(previous: Int): Int = previous.coerceIn(0, MIN_COPIES - 1) + 1

    fun eligible(count: Int, version: String, lastVersion: String?, lastAttempt: Long, now: Long): Boolean {
        if (count < MIN_COPIES || version.isBlank() || version == lastVersion) return false
        return lastVersion == null || (lastAttempt > 0 && now >= lastAttempt && now - lastAttempt >= COOLDOWN_MILLIS)
    }
}
