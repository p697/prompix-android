# Architecture

`app/src/main/java/ai/prompix/android` contains a Kotlin single-activity application. Jetpack Compose and Material 3 render the interface. Coil decodes artwork at the displayed size and Media3 plays video on demand.

| Directory | Responsibility |
| --- | --- |
| Application root | Theme, verified-link intent routing, Navigation 3 back stack and compact or expanded presentation |
| `discover/` | Offline film introduction, discovery and search, daily issue, creator, collection and settings screens |
| `reader/` | Work detail, media, language choice, editor, versions, attribution and explicit feedback |
| `widget/` | Responsive home-screen edition, bounded local preview bytes and network-constrained JobScheduler updates |
| `letter/` | The folded sheet, its ground and paper, the flight between a card and its page, and the letters |
| `data/` | Public HTTP contract, cancellation, cache, on-device SQLite transactions and removal processing |
| `res/values*/` | Localized interface text and accessibility labels |

## Platform choices

- The client targets API 36 and runs from API 26. Kotlin, Jetpack Compose and Navigation 3 keep text, focus, gestures and back navigation in the Android view hierarchy and accessibility tree. Window size and fold position control the layout, so the reader can use the same route on phones and in expanded windows.
- The neutral paper, graphite and darkroom palettes keep the artwork’s colors intact. Material 3 supplies controls, touch targets and sheets. The system provides the sharesheet, photo picker and system-bar placement.
- SQLiteOpenHelper gives the library a small, explicit schema for saved works, versions, membership and removal checkpoints. Their changes can commit in one transaction. Contributors maintain migration tests when changing this schema. Separate bounded artwork storage keeps large binary data out of these transactions.
- The independently maintained catalogue service can update its content without a client release. On-device editing works offline. The hosted image-to-prompt tool opens in a Custom Tab, which keeps model credentials and processing outside the app.
- The release and preview variants share R8 shrinking and resource optimization. The preview has its own package and signing identity so it can be installed separately. AndroidX profiles come from the first launch and a measured gallery-to-reader journey; performance timing belongs on physical devices.

## First launch

The six introduction cards read their posters, silent H.264 clips and translated prompts from local resources. Only the front film plays. The tour respects the device's power saver, reduced animation and touch-exploration settings. Select one to three interests to enter Discover, or replay the introduction from Settings. The replay leaves the library intact. [Artwork and licensing](onboarding-art.md)

The card fan moves with a horizontal drag. TalkBack exposes previous and next actions on the current film. Compose shared bounds connect the artwork to the six interest tiles. Keep the system Back action and explicit Back button consistent. A cover stays visible until Media3 renders its first frame. [Compose shared transitions](https://developer.android.com/develop/ui/compose/animation/shared-elements) · [Accessibility semantics](https://developer.android.com/develop/ui/compose/accessibility/semantics)

On a fresh installation, the default recommended wall can show four fixed Studio revisions while the first network request runs. The gallery applies its normal recommendation ordering when live results arrive. Loading cards can display the work’s title and excerpt in its palette until the image arrives. A thumbnail failure leaves an explicit retry action. [Bundled edition](onboarding-art.md#studio-selection-on-the-first-discover-wall)

## From a card to a saved prompt

A wall session owns its filtering, seed and pagination cursor. A subsequent page belongs to the release of the preceding page. Feed cards carry artwork proportions and a short excerpt. Fetch full detail before copying where the card supplies only an excerpt. Locale and revision distinguish detail snapshots.

A reader return keeps the last tapped staggered grid in UI memory. The wall identity, available width, density, font scale and layout direction must still match to reuse its lane assignments. The source session retains its displayed ranking, pictured shortcuts, creator matches and daily issue. Appending to an unchanged prefix remains available. Returning to the top or explicitly refreshing releases the retained presentation. Each directory, issue and creator-result cache holds at most 12 entries and revalidates on entry. Current visibility and removal records still filter every displayed work and directory cover.

If Android reclaims the process, one activity-state checkpoint stores a fingerprint of the wall query, its release, up to 128 ordered public work IDs around the viewport and up to 24 visible IDs, plus the leading card’s index, pixel offset and header flags. Compose saves its per-lane scroll indices and offsets. Loading skeletons use a separate grid. A cached opening page can restore the viewport immediately if the release matches and the visible IDs are present. Otherwise the client follows fresh cursors from the opening page of the same release, stopping when the neighbours are found or the depth budget is reached (at most eight pages total). Offline responses, a changed release or an expired cursor end the replay. An available neighbour becomes the anchor if the original has disappeared. With no matching neighbour in the recovered pages, the wall opens at its beginning. Scroll depth beyond the replay budget can therefore degrade on process death. Images, prompts and cursor tokens stay out of the checkpoint.

The application stores compact route identifiers rather than entire images or private prompts in Android navigation state. Compact windows show a single destination. Expanded windows can display the gallery and current reader together. The back stack identifies the work and selected private version across recreation.

On a phone a work is a letter: its picture above, its words on paper below, printed on a colour of the picture. [`letter/`](../app/src/main/java/ai/prompix/android/letter) holds that sheet.

- **Desk.** `DeskScene` keeps the open page and the page it came from in one Navigation 3 scene. The lower page stays laid out, undrawn and without semantics, so its card can be found again without rebuilding the wall. A restored or linked route lays out the page below it once the visitor has begun to read. `LetterDesk` receives Back, folds the page and only then changes the stack.
- **Fold.** Tapping a card's picture sends that picture to its place in the reader, while the words unfold from its lower edge in two panels. `FoldSheet` keeps each measure on its own spring, so Back can take the sheet at any moment, hold it half folded, and finish or cancel. The card's bounds are read on every frame of the return; without a visible card the folded sheet leaves by the lower edge. The panels are the reader's own recorded layer under a projective matrix. Movement is read only while drawing, so a frame composes nothing. The full detail enters the page after it has landed.
- **Ground.** `groundOf` darkens one characteristic colour of the picture until white text has a contrast of about 7:1. It reads the pixels of the decoded cover; the catalogue's palette stands in until then. The website computes the same colours. Menus, sheets and the editor keep the appearance the reader chose.
- **Letters.** After the page lands its words fly out of the picture, each letter to the place Compose gave it. The texts are laid out and exposed to accessibility from the first frame; the letters are one print of them, drawn as a single mesh. A touch, a scroll or a key sets every word at once. The tap that opens a work also asks for its detail, so that the prompt can leave together with the title. Until it arrives the paper stays clean; placeholder lines appear only after a second.

The flight needs a decoded picture and a phone held upright. Other pages, deep links and text actions fade. Touch exploration, Battery Saver and disabled system animations turn the fold and the letters off.

The picture lies over the reading list, which holds its place open, and slides up with the words until a band of it is left. Reading positions therefore belong to the words. The picture is sized from the opening card, the window and the card title at the current font scale, so the whole title stands above the actions and nothing moves when the detail arrives. A longer translated title wraps below the picture. A wide picture leaves a strip of ground for the clock and the controls; a tall one reaches behind them. Tapping it opens the full image or video. The reader can keep the gallery thumbnail on screen when a full image is still loading or fails. Its fallback request uses the local image cache; Retry requests the full image. In landscape, on larger windows and for works without a picture, a titled toolbar reserves its own space.

The reading shelf measures its edit and copy actions before laying out the reader. The pencil opens the same version editor as the expanded accessible label. Copy stays labeled on entry and changes to a checkmark after a successful clipboard write. Scrolling down can fold the shelf into two buttons; scrolling up reveals the label. The reading viewport keeps its height during this transition. Large type, touch exploration and reduced motion retain the labels needed for reading.

The related-work preview shares the reader’s vertical scroll. A single heading row reserves the entry while the result count is unknown. Up to six artworks use the available width in two columns on a phone; a narrow pane or large text uses a shorter single column, and a wide reader can use three columns. Known artwork ratios determine tile space before image decoding. The full catalogue opens in a native sheet with its own grid and paginates on request. The last eight related visits can retain pages and lane assignments in the current process so Back from a work returns to its place in the sheet. Both surfaces apply the current visibility rules.

In a two-pane window, detail moves inside its own pane and keeps the app's paper. Intermediate gallery pages retain their own search and scroll state, and tab changes use a short crossfade. The tab bar, or the rail on a wide window, lies above the pages and fades with them. Only a tab's own page makes room for it, and keeps that room until it is gone, so opening a daily issue, a category, a creator or the settings moves neither page. System animation settings, touch exploration and Battery Saver turn off decorative transitions. [Navigation 3 scenes](https://developer.android.com/guide/navigation/navigation-3/custom-layouts)

Each reader route can retain its most recently resolved public detail in memory, keyed to the requested language. Returning from a related work can enable its copy action immediately while the repository revalidates the same revision. The navigation entry releases the snapshot when popped. A missing or removed result invalidates it. After process death, the entry restores the original revision, preview ratio and a bounded public title for measuring the heading. Saved works and private versions can supply the matching original from SQLite. Images and prompt bodies stay out of the system state bundle.

The local library owns saved works, memberships, private versions and the set of removed work IDs. A deletion updates the checkpoint together with its mutations. An older feed or detail response must never resurrect a removed work. A saved preview is bounded separately from the transient image-loading cache. Full videos require a network connection.

## Network boundaries

The public `https://api.prompix.ai/v3/` service supplies the catalogue. Feed, detail, creator, browse, issue and removal responses can evolve independently. Parse optional fields defensively and preserve the previous usable snapshot after a transient failure. Website work URLs can include a readable slug and reversible work code.

Submitting the feedback form is a separate user action. Keep retry identifiers stable across retries of the same report. The image-to-prompt tool runs on the Prompix website in a browser tab. The Android binary contains no model API secret. The client's library is local; it does not implement a user account or cloud sync.

Use consumer documentation for public platform APIs: [Navigation 3](https://developer.android.com/guide/navigation/navigation-3), [adaptive layouts](https://developer.android.com/develop/ui/compose/layouts/adaptive), [offline-first data](https://developer.android.com/topic/architecture/data-layer/offline-first) and [app links](https://developer.android.com/training/app-links).
