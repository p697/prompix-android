package ai.prompix.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GalleryBenchmark {
    @get:Rule val benchmark = MacrobenchmarkRule()
    private val compilation: CompilationMode
        get() = if (InstrumentationRegistry.getArguments().getString("profileCompilation") == "required")
            CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require)
        else CompilationMode.None()

    @Before fun checkTarget() {
        assumeTrue(BuildConfig.TARGET_APP.endsWith(".benchmark"))
        requirePhysicalDevice()
    }

    @Test fun coldWelcome() = benchmark.measureRepeated(
        packageName = BuildConfig.TARGET_APP, metrics = listOf(StartupTimingMetric()), compilationMode = compilation,
        startupMode = StartupMode.COLD, iterations = 20, setupBlock = { prepareFixture(returning = false) }
    ) { startActivityAndWait(); welcome() }

    @Test fun coldReturningGallery() = benchmark.measureRepeated(
        packageName = BuildConfig.TARGET_APP, metrics = listOf(StartupTimingMetric()), compilationMode = compilation,
        startupMode = StartupMode.COLD, iterations = 20, setupBlock = { prepareFixture(returning = true) }
    ) { startActivityAndWait(); gallery() }

    @Test fun scrollWall() = benchmark.measureRepeated(
        packageName = BuildConfig.TARGET_APP, metrics = listOf(FrameTimingMetric()), compilationMode = compilation,
        startupMode = null, iterations = 10, setupBlock = { prepareFixture(true); startActivityAndWait(); gallery() }
    ) { scrollGallery() }

    @Test fun openAndReturn() = benchmark.measureRepeated(
        packageName = BuildConfig.TARGET_APP, metrics = listOf(FrameTimingMetric()), compilationMode = compilation,
        startupMode = null, iterations = 10, setupBlock = { prepareFixture(true); startActivityAndWait(); gallery() }
    ) { openReader(); device.pressBack(); gallery() }
}
