package ai.prompix.benchmark

import android.os.Build
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

private const val timeout = 10_000L

internal fun MacrobenchmarkScope.prepareFixture(returning: Boolean) {
    check(packageName in setOf("ai.prompix.android.profilegen", "ai.prompix.android.benchmark"))
    val result = device.executeShellCommand("am broadcast --include-stopped-packages -n " + packageName +
        "/ai.prompix.android.perf.fixture.PrepareFixture --ez returning " + returning)
    check(result.contains("result=1")) { "Could not prepare synthetic target: " + result }
    killProcess()
    pressHome()
}

internal fun MacrobenchmarkScope.welcome() = requireNotNull(device.wait(Until.findObject(By.text("Get started")), timeout)) {
    "Use the English app language, compact portrait window, and an unlocked device."
}

internal fun MacrobenchmarkScope.gallery(): UiObject2 = requireNotNull(
    device.wait(Until.findObject(By.descContains("Color study ")), timeout)
) { "No fixture work is visible in the real gallery." }

internal fun MacrobenchmarkScope.completeTour() {
    welcome().click()
    for (name in listOf("Portraits", "Fashion", "Illustration")) {
        val option = device.wait(Until.findObject(By.text(name)), timeout)
            ?: device.wait(Until.findObject(By.descContains(name)), timeout)
        requireNotNull(option) { "Missing tour choice: " + name }.click()
    }
    requireNotNull(device.wait(Until.findObject(By.text("Start discovering")), timeout)).click()
    gallery()
}

internal fun MacrobenchmarkScope.scrollGallery() {
    val center = device.displayWidth / 2
    val top = device.displayHeight * 3 / 10
    val bottom = device.displayHeight * 8 / 10
    repeat(4) { check(device.swipe(center, bottom, center, top, 24)) }
    repeat(2) { check(device.swipe(center, top, center, bottom, 24)) }
    gallery()
}

internal fun MacrobenchmarkScope.openReader() {
    gallery().click()
    check(device.wait(Until.hasObject(By.desc("Share work")), timeout)) { "Reader did not open." }
    check(device.wait(Until.hasObject(By.text("Copy prompt")), timeout)) { "Reader did not load the full prompt." }
}

internal fun requirePhysicalDevice() {
    val physical = !Build.FINGERPRINT.startsWith("generic") && !Build.MODEL.contains("sdk_gphone", true) &&
        !Build.MODEL.contains("Emulator", true) && Build.HARDWARE !in setOf("goldfish", "ranchu", "cuttlefish")
    check(physical) { "Frame and startup measurements require a dedicated physical device." }
}
