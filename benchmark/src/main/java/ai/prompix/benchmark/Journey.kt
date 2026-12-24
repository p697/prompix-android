package ai.prompix.benchmark

import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import kotlin.math.abs

private const val timeout = 10_000L

internal fun MacrobenchmarkScope.prepareFixture(returning: Boolean) {
    check(packageName in setOf("ai.prompix.android.profilegen", "ai.prompix.android.benchmark"))
    val result = device.executeShellCommand("am broadcast --include-stopped-packages -n " + packageName +
        "/ai.prompix.android.perf.fixture.PrepareFixture --ez returning " + returning)
    check(result.contains("result=1")) { "Could not prepare synthetic target: " + result }
    killProcess()
    pressHome()
}

internal fun MacrobenchmarkScope.welcome() = requireNotNull(device.wait(Until.findObject(By.text("Let’s explore")), timeout)) {
    "Use the English app language, compact portrait window, and an unlocked device."
}

private val studyTitle = Pattern.compile("Color study [0-9]{3}")

private data class CardTarget(val card: UiObject2, val title: String, val visibleArt: Rect) {
    val center: Point get() = Point(visibleArt.centerX(), visibleArt.centerY())
}

private fun MacrobenchmarkScope.visibleCard(awayFromChrome: Boolean): CardTarget? {
    val screenHeight = device.displayHeight
    val safeArea = if (awayFromChrome) {
        Rect(0, screenHeight / 6, device.displayWidth, screenHeight * 5 / 6)
    } else Rect(0, 0, device.displayWidth, screenHeight)

    // Read the artwork bounds: some cards also have an independently clickable copy action.
    val images = device.findObjects(By.pkg(packageName).desc(studyTitle)).mapNotNull { image ->
        val bounds = image.visibleBounds
        if (bounds.isEmpty || !bounds.intersect(safeArea)) null else image to bounds
    }.sortedBy { (_, bounds) -> abs(bounds.centerY() - screenHeight / 2) }
    for ((image, bounds) in images) {
        val card = generateSequence(image) { it.parent }.firstOrNull { it.isClickable && it.isLongClickable && it.isEnabled }
        if (card != null && bounds.intersect(card.visibleBounds)) {
            return CardTarget(card, image.contentDescription ?: continue, bounds)
        }
    }
    return null
}

internal fun MacrobenchmarkScope.gallery() {
    waitForCard(settled = false)
}

private fun MacrobenchmarkScope.waitForCard(settled: Boolean): CardTarget {
    val deadline = SystemClock.uptimeMillis() + timeout
    var previous: CardTarget? = null
    do {
        val candidate = try { visibleCard(awayFromChrome = settled) } catch (_: StaleObjectException) { null }
        if (candidate != null) {
            val unchanged = previous != null && candidate.title == previous.title && candidate.visibleArt == previous.visibleArt
            if (!settled || unchanged) return candidate
        }
        previous = candidate
        SystemClock.sleep(120)
    } while (SystemClock.uptimeMillis() < deadline)
    error("No ${if (settled) "settled " else ""}actionable fixture card in the gallery viewport.")
}

internal fun MacrobenchmarkScope.completeTour() {
    welcome().click()
    for (name in listOf("Portraits & characters", "Fashion & style", "Illustration & art")) {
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
    // A tap on a wall that still glides only stops it, and its bounds reach accessibility late.
    SystemClock.sleep(2_500)
    gallery()
}

internal fun MacrobenchmarkScope.openReader() {
    val target = waitForCard(settled = true)
    target.card.click(target.center)
    check(device.wait(Until.hasObject(By.desc("Share work")), timeout)) {
        "Reader did not open after tapping ${target.title} at ${target.center} in ${target.visibleArt}."
    }
    // Asked while the letter lands, the tree may be handed over as it was before, and nothing changes it afterwards.
    SystemClock.sleep(1_500)
    check(device.wait(Until.hasObject(By.text("Copy prompt")), timeout)) { "Reader did not load the full prompt." }
}

internal fun requirePhysicalDevice() {
    val physical = !Build.FINGERPRINT.startsWith("generic") && !Build.MODEL.contains("sdk_gphone", true) &&
        !Build.MODEL.contains("Emulator", true) && Build.HARDWARE !in setOf("goldfish", "ranchu", "cuttlefish")
    check(physical) { "Frame and startup measurements require a dedicated physical device." }
}
