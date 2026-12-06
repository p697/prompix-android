package ai.prompix.android.discover

import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.annotation.RawRes
import androidx.annotation.StringRes
import ai.prompix.android.R

internal data class OnboardingArtwork(
    val id: String,
    val model: String,
    @ColorInt val swatch: Int,
    @DrawableRes val poster: Int,
    @RawRes val video: Int,
    @StringRes val prompt: Int,
    @StringRes val title: Int
)

/** The welcome tour is a fixed offline edition. See docs/onboarding-art.md for the works and their license. */
internal object OnboardingCatalog {
    val works = listOf(
        OnboardingArtwork(
            id = "onboarding-dragon-valley", model = "Seedance 2.5", swatch = 0xFF888378.toInt(),
            poster = R.drawable.tour_dragon_valley, video = R.raw.tour_dragon_valley,
            prompt = R.string.tour_dragon_valley_prompt, title = R.string.tour_dragon_valley_title
        ),
        OnboardingArtwork(
            id = "onboarding-salt-flat", model = "Seedance 2.5", swatch = 0xFFB08B7E.toInt(),
            poster = R.drawable.tour_salt_flat, video = R.raw.tour_salt_flat,
            prompt = R.string.tour_salt_flat_prompt, title = R.string.tour_salt_flat_title
        ),
        OnboardingArtwork(
            id = "onboarding-seaside-bicycle", model = "Seedance 2.5", swatch = 0xFF1F5C69.toInt(),
            poster = R.drawable.tour_seaside_bicycle, video = R.raw.tour_seaside_bicycle,
            prompt = R.string.tour_seaside_bicycle_prompt, title = R.string.tour_seaside_bicycle_title
        ),
        OnboardingArtwork(
            id = "onboarding-biplane", model = "Seedance 2.5", swatch = 0xFF8C7562.toInt(),
            poster = R.drawable.tour_biplane, video = R.raw.tour_biplane,
            prompt = R.string.tour_biplane_prompt, title = R.string.tour_biplane_title
        ),
        OnboardingArtwork(
            id = "onboarding-noodle-stall", model = "MiniMax H3", swatch = 0xFF455457.toInt(),
            poster = R.drawable.tour_noodle_stall, video = R.raw.tour_noodle_stall,
            prompt = R.string.tour_noodle_stall_prompt, title = R.string.tour_noodle_stall_title
        ),
        OnboardingArtwork(
            id = "onboarding-phoenix", model = "Seedance 2.5", swatch = 0xFFD06923.toInt(),
            poster = R.drawable.tour_phoenix, video = R.raw.tour_phoenix,
            prompt = R.string.tour_phoenix_prompt, title = R.string.tour_phoenix_title
        ),
    )

    val interestCovers = mapOf(
        "portrait" to R.drawable.tour_interest_portrait,
        "fashion" to R.drawable.tour_interest_fashion,
        "illustration" to R.drawable.tour_interest_illustration,
        "product" to R.drawable.tour_interest_product,
        "cinema" to R.drawable.tour_noodle_stall,
        "lifestyle" to R.drawable.tour_interest_lifestyle
    )
}
