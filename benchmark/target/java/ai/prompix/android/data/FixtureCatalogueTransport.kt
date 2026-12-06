package ai.prompix.android.data

import ai.prompix.android.perf.fixture.FixtureCatalogue
import okhttp3.OkHttpClient

internal fun OkHttpClient.Builder.withCatalogueTransport(): OkHttpClient.Builder = addInterceptor(FixtureCatalogue)
