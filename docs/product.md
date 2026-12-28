# Using Prompix on Android

Prompix is a catalogue of prompts behind images, videos and games. A work connects the result to the author's prompt, the model and the source information available for that work. You can browse without an account, copy a prompt into another tool or keep an edited version on your device.

## From discovery to reuse

| What you want to do | On Android |
| --- | --- |
| Find a starting point | Swipe through six original silent films on first launch, copy a complete prompt in your language and choose one to three interests. Discover narrows its wall in place: tap a pictured use, a word on the line above the works, or open the panel for uses, styles, subjects, models, creators and sorting. Choices combine, and the works change behind the panel. Search keeps the full index, and the daily issue has its archive. |
| Find something specific | Search for works and matching creators. If a nearby topic has results, Search names it and lets you repeat the search using your exact words. The search directory also offers uses, styles, subjects and model families. Open a creator to browse more of their work. |
| Understand and use a prompt | Open the work and zoom its images. A video starts by itself without sound; two buttons on it turn the sound on and give it the whole screen. Switch between the original and available translations. Check whether you need a photo, a product image or another input. Related works can be grouped by technique, style or subject. Copy the full prompt, follow a related work or share its public website link. A playable game opens its author's link when supplied. |
| Make it your own | Fill in a work’s fields, change a suggested phrase in context or write your own version. Changing a phrase saves a private version automatically. Continue on Discover reopens your latest eligible version after the catalogue checks for removals. You can reopen a filled version and change its fields, rename versions and organize saved works into collections. Saved text and private versions remain usable offline. A downloaded cover can accompany a saved work; videos play from the network. |
| Control what appears | Adjust interests and local learning in Settings. Dismiss a work or hide a creator. The work's feedback form accepts content reports and takedown requests. |

On a first launch with a slow or unavailable connection, Discover can show four Studio works stored on the device. Their images and complete prompts are ready to open, copy, edit and save. This selection appears on the unfiltered recommended All and Images walls until the live results arrive. Subsequent visits can use the last cached page. [Studio works and credits](onboarding-art.md#studio-selection-on-the-first-discover-wall)

## How the platforms differ

| Experience | Android | iOS and the website |
| --- | --- | --- |
| Navigation | Discover, Search and Saved are primary destinations, on a strip of paper along the foot that leaves while the works scroll up; a solid block lies on the place one is in. Content types sit inside Discover. Compact windows open one page at a time; the expanded layout can keep the wall alongside the reader. | iPhone puts All, Images, Videos, Games and Search in its system tab bar. The desktop website uses a wall and reading panel. |
| Actions | Press and hold a wall card for its actions. The sharesheet sends a public link. Feedback attachments use the system photo picker. | iPhone uses its native context and share menus. With a mouse, website visitors can copy directly from a card on hover. |
| Personal library | The app retains collections and prompt versions on the device. Signing into the phone's Google account does not link this library to another platform. | The iPhone library is local to that app. The website keeps its library in browser storage. Each platform can open the same public work link. |
| Daily issue | A resizable Home Screen widget opens a dated issue or a featured work. It can draw the most recent eligible cached issue offline. | The iPhone widget also offers Lock Screen placements. Web visitors can open a dated issue directly in the browser. |
| Image to prompt | The Discover shortcut opens the hosted tool in a browser tab. The catalogue, reader and editor run natively. | iPhone also opens the hosted tool. Web visitors use it directly on the site. |

Both mobile apps can invite a rating after five successful copies from a work's reader. Android asks Google Play to present its own review card after the copy confirmation, while the reader remains active. The app requests it at most once per marketing version, with at least 90 days between attempts on that installation. Google Play controls whether the card appears. [Google Play in-app reviews](https://developer.android.com/guide/playcore/in-app-review)

Both mobile apps carry the same six Prompix Studio films and their prompts in nine languages. Android also bundles six Studio covers for interest selection, so both steps work on a first launch in airplane mode. [First-run artwork and credits](onboarding-art.md)

The [verification record](verification.md) describes the tested devices and flows. The [architecture guide](architecture.md) maps each feature to its code.

## Gallery layout and navigation review

The Discover wordmark, category track, use shortcuts and masonry columns share the same outer edge. The wall owns its 8 dp side margins and 6 dp gaps. Standalone text pages use a 16 dp margin. Category controls reserve at least 48 dp for touch and announce their selected state. At large type or in a narrow window the category strip scrolls so translated names stay readable.

When reviewing a change, capture Discover and open a work from **partway down** the wall. Drag from either system edge and hold the sheet half folded, reverse the drag, then complete a second back gesture. Compare the selected card's bounds before opening and after returning, and watch the frame in which the sheet becomes the card. Repeat from a search result or a saved collection. Check a public work link separately because it opens without a visible source card. On an expanded window the gallery stays available alongside the reader.

Appearance choices are small copies of the four walls. A collection shows up to four saved covers over a slip with its name. A use, a model family, a creator, a collection and an issue each carry their name as the first piece of their own wall, with the count and the sort order on it. The collection sheet names the work being filed and exposes each folder membership as a checkbox. The writing surface keeps the editable text and its save status above the keyboard and limits line length on larger displays.
