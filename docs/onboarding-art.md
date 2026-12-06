# First-run artwork

The tour is a fixed offline edition by Prompix Studio. The studio created and released these generated works, posters and accompanying prompts under CC0-1.0. The first frame, video and complete prompt for each of the six films ship in the application. Building from a fresh checkout or opening the tour in airplane mode requires no catalogue download. [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/)

## The six films

The 3 December 2026 edition uses the same cuts and sequence on Android and iPhone. English is the prompt used to create the film. Brazilian Portuguese, French, German, Japanese, Korean, Simplified Chinese, Spanish and Traditional Chinese each have the complete translated prompt. The app copies the text in its current language.

| Work | Resource stem | Model |
| --- | --- | --- |
| Dragon Valley | `tour_dragon_valley` | Seedance 2.5 |
| Salt Flat at Dusk | `tour_salt_flat` | Seedance 2.5 |
| The Seaside Road | `tour_seaside_bicycle` | Seedance 2.5 |
| Above the Clouds | `tour_biplane` | Seedance 2.5 |
| Night Noodle Stall | `tour_noodle_stall` | MiniMax H3 |
| The Phoenix | `tour_phoenix` | Seedance 2.5 |

The Android cuts are silent 720 × 900 MP4s at 24 frames per second, with H.264 Main Profile, level 3.1 and 4:2:0 color. The six films together occupy 7.82 MiB. Each bundled JPEG comes from its film's opening frame. Preserve the cut and framing when changing video encoding so the transition from the poster stays aligned. The Kotlin catalogue binds each resource to its model, swatch, accessible title and localized prompt. [Catalogue](../app/src/main/java/ai/prompix/android/discover/OnboardingCatalog.kt) · [Posters](../app/src/main/res/drawable-nodpi) · [Films](../app/src/main/res/raw) · [English prompts](../app/src/main/res/values/tour_art.xml)

## The six interest covers

| Interest | Prompix Studio work | What appears in the tile |
| --- | --- | --- |
| Portrait | Auntie coming ashore after a winter swim | A swimmer in an orange cap smiles at the camera. [Work](https://prompix.ai/prompts/fp-dawn-sea-swimmer) |
| Fashion | High-Fashion Editorial in Everyday Materials | A model wears a sculptural floral-quilt dress. [Work](https://prompix.ai/prompts/fp-humble-material-couture) |
| Illustration | Two-Color Risograph City Poster | A seaside pool rendered in two inks. [Work](https://prompix.ai/prompts/fp-two-ink-riso-city-poster) |
| Product | Object Poster, studio example `object-poster` | A folded paper airplane photographed as a sculptural object on limestone. |
| Cinema | Night Noodle Stall, from the tour | A figure in a yellow jacket at a noodle stall on a rain-soaked street. |
| Lifestyle | Tiny Island, studio example `tiny-island` | A red-roofed cabin among conifers and misty mountains. |

The three catalogue thumbnails were selected from the public creator directory with creator ID `prompix-studio`, permission basis `license`, license `CC0-1.0` and image export enabled on each work. Object Poster and Tiny Island are from the Studio's original image edition, also released under CC0-1.0. The cinema tile reuses the local film poster. These credits apply only to the listed works.

When updating the selection, verify both the author and the individual work's redistribution license, check the actual image with the tile crop, and update this list. Keep the six covers available without network access. Check the compiled resources on a device when changing language resources or film encodings. [Resource tests](../app/src/androidTest/java/ai/prompix/android/discover/OnboardingCatalogTest.kt)

## Studio selection on the first Discover wall

An installation without a cached recommended page can immediately show four complete Studio works on the All or Images wall. Their local JPEGs match the SHA-256 fingerprints of the original catalogue images. Each work carries its published revision, model, license, optional template fields, original prompt and nine translations. The checked-in edition is self-contained. [Selected revisions](../app/src/main/res/raw/studio_edition.json)

| Public work | Catalogue ID | Image resource suffix |
| --- | --- | --- |
| [Auntie coming ashore after a winter swim](https://prompix.ai/prompts/fp-dawn-sea-swimmer) | `fp-dawn-sea-swimmer` | `swimmer` |
| [Two-Color Risograph City Poster](https://prompix.ai/prompts/fp-two-ink-riso-city-poster) | `fp-two-ink-riso-city-poster` | `riso` |
| [High-Fashion Editorial in Everyday Materials](https://prompix.ai/prompts/fp-humble-material-couture) | `fp-humble-material-couture` | `couture` |
| [Female drummer between sets](https://prompix.ai/prompts/fp-drummer-between-sets) | `fp-drummer-between-sets` | `drummer` |

The wall labels this as a selection stored on the device. A previously cached page takes priority. The first live page replaces the selection as a whole, retaining the server's results and pagination. A hidden creator, dismissed recommendation, known removal or unavailable revision can reduce or empty the selection. Search, creator pages, model filters, other sort orders and other media types query the catalogue independently. [Repository scenarios](../app/src/androidTest/java/ai/prompix/android/data/StudioEditionTest.kt)

When updating a work, obtain the specific public revision, check its presentation, Prompix Studio authorship and CC0 image-export rights, and verify the image bytes against the hash in its media URL. Use the exact localized prompts from that same revision. Include only the selected first-party works.
