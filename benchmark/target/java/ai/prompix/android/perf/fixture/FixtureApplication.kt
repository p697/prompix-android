package ai.prompix.android.perf.fixture

import ai.prompix.android.PrompixApplication
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ai.prompix.android.data.withCatalogueTransport
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.OkHttpClient

class FixtureApplication : PrompixApplication(), SingletonImageLoader.Factory {
    private val imageClient by lazy { OkHttpClient.Builder().withCatalogueTransport().build() }

    override fun onCreate() {
        super.onCreate()
        FixtureCatalogue.assets = assets
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { imageClient })) }
        .build()
}

/** Only the shell may reset these synthetic packages' onboarding state. */
class PrepareFixture : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        require(context.packageName == "ai.prompix.android.benchmark" || context.packageName == "ai.prompix.android.profilegen")
        val completed = intent.getBooleanExtra("returning", false)
        val edited = context.getSharedPreferences("explore", Context.MODE_PRIVATE).edit()
            .putBoolean("tour", completed)
            .putBoolean("learning", false)
            .putStringSet("interests", if (completed) setOf("portrait", "fashion", "illustration") else emptySet())
            .commit()
        resultCode = if (edited) 1 else 0
    }
}
