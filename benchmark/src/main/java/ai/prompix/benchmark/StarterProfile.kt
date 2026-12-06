package ai.prompix.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StarterProfile {
    @get:Rule val profile = BaselineProfileRule()

    @Before fun checkTarget() = assumeTrue(BuildConfig.TARGET_APP.endsWith(".profilegen"))

    @Test fun startup() = profile.collect(packageName = BuildConfig.TARGET_APP,
        includeInStartupProfile = true, filterPredicate = ::shippedRule) {
        prepareFixture(false)
        startActivityAndWait()
        welcome()
    }

    @Test fun journey() = profile.collect(packageName = BuildConfig.TARGET_APP, filterPredicate = ::shippedRule) {
        prepareFixture(false)
        startActivityAndWait()
        completeTour()
        scrollGallery()
        openReader()
        device.pressBack()
        gallery()
    }

    private fun shippedRule(rule: String): Boolean = !rule.contains("Lai/prompix/android/perf/fixture/") &&
        !rule.contains("Lai/prompix/android/data/FixtureCatalogueTransportKt;")
}
