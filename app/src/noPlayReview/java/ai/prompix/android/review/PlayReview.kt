package ai.prompix.android.review

import androidx.activity.ComponentActivity

// Preview, instrumented and performance builds never load the Play review library.
internal object PlayReview {
    @Suppress("UNUSED_PARAMETER")
    suspend fun afterDetailCopy(activity: ComponentActivity) = Unit
}
