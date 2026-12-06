package ai.prompix.android.data

import okhttp3.OkHttpClient

/** Shipping builds use the public catalogue transport configured by the client. */
internal fun OkHttpClient.Builder.withCatalogueTransport(): OkHttpClient.Builder = this
