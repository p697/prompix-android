package ai.prompix.android

import android.app.Application
import android.os.Build
import ai.prompix.android.data.PrompixRepository
import ai.prompix.android.widget.DailyIssueWidget
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.allowHardware

open class PrompixApplication : Application(), SingletonImageLoader.Factory {
    protected fun imageLoaderBuilder(context: PlatformContext): ImageLoader.Builder =
        ImageLoader.Builder(context).apply {
            // Compose can record a layer with a software Canvas on Android 8. It cannot draw a hardware bitmap.
            if (Build.VERSION.SDK_INT < 28) allowHardware(false)
        }

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoaderBuilder(context).build()

    val repository by lazy { PrompixRepository(this) { DailyIssueWidget.invalidate(this) } }
}
