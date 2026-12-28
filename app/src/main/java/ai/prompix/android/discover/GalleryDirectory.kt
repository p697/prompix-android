package ai.prompix.android.discover

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.prompix.android.LocalGalleryMotionEnabled
import ai.prompix.android.reader.allows
import ai.prompix.android.R
import ai.prompix.android.letter.PLAIN_GROUND
import ai.prompix.android.data.*
import coil3.compose.AsyncImage

/** The library is newest-first. Never show a private title or text on the public-facing wall. */
internal fun LibraryState.resumable(synced: Boolean): Version? = if (!synced) null else versions.firstOrNull {
    val work = it.work
    work.general && work.previewUrl != null && it.workId == work.id && allows(work)
}

/** Home already lives inside ArtworkGrid's margin. Its rail begins directly above the first wall column. */
@Composable
internal fun HomeUses(uses: List<Facet>, open: (Facet, String) -> Unit, tool: (() -> Unit)?, waiting: Boolean = false, chosen: String? = null,
                      resume: Version? = null, onResume: (Version) -> Unit = {}) {
    val scale = LocalDensity.current.fontScale
    val state = rememberLazyListState()
    LaunchedEffect(resume?.id) { if (resume != null && state.firstVisibleItemIndex <= 1) state.scrollToItem(0) }
    val motion = LocalGalleryMotionEnabled.current
    // A use chosen in the panel brings its tile into sight.
    LaunchedEffect(chosen) {
        val index = uses.indexOfFirst { it.id == chosen }.takeIf { it >= 0 }?.plus(if (resume != null) 1 else 0) ?: return@LaunchedEffect
        val layout = state.layoutInfo
        // Nothing is laid out yet on a return, which keeps the place the row was left at.
        if (layout.visibleItemsInfo.isEmpty()) return@LaunchedEffect
        val whole = layout.visibleItemsInfo.any { it.index == index && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset + 1 }
        if (!whole) { if (motion) state.animateScrollToItem(index) else state.scrollToItem(index) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("home-uses")) {
        val gap = GallerySpacing.gap
        val minimum = if (scale >= 1.5f) 154.dp else 96.dp
        val columns = ((maxWidth + gap) / (minimum + gap)).toInt().coerceIn(1, 6)
        val tileWidth = (maxWidth - gap * (columns - 1)) / columns
        val tile = Modifier.width(tileWidth)
        val aspect = if (scale >= 1.5f) 1.3f else 1.5f
        LazyRow(Modifier.fillMaxWidth(), state = state, flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start),
            horizontalArrangement = Arrangement.spacedBy(gap)) {
            if (resume != null) item(key = "resume") {
                val label = stringResource(R.string.guide_resume)
                UseTile(label, Facet("resume", label, 1, resume.work.previewUrl), tile.testTag("resume"), aspect) { onResume(resume) }
            }
            items(uses, key = Facet::id) { facet ->
                val name = facetName(facet.id, facet.name)
                UseTile(name, facet, tile.testTag("use-${facet.id}"), aspect, chosen = chosen == facet.id) { open(facet, name) }
            }
            if (waiting) items(columns, key = { "waiting-$it" }) { WaitingTile(tile, aspect) }
            // A solitary tool must not anchor the rail at its tail when the directory arrives.
            else if (tool != null) item(key = if (uses.isEmpty()) "tool:standalone" else "tool:directory") {
                val touch = remember { MutableInteractionSource() }
                Column(tile.gives(touch).clickable(touch, null, role = Role.Button, onClick = tool)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(aspect).background(MaterialTheme.colorScheme.inverseSurface), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.ImageSearch, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.inverseOnSurface)
                    }
                    Slip(null) { SlipName(stringResource(R.string.discover_tool)) }
                }
            }
        }
    }
}

/** A use as a picture over a slip with its name, printed in a colour of the picture. */
@Composable
internal fun UseTile(label: String, facet: Facet, modifier: Modifier, aspect: Float = 1.25f, chosen: Boolean? = null, open: () -> Unit) {
    val url = facet.coverUrl
    val reveal = rememberReveal(url)
    var picture by remember(url) { mutableStateOf<coil3.Image?>(null) }
    val ground = groundOf(url, picture)
    val touch = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val answers = if (chosen == null) Modifier.clickable(touch, null, role = Role.Button, onClick = open)
        else Modifier.selectable(chosen, touch, null, role = Role.Checkbox, onClick = open)
    Column(modifier.gives(touch).then(answers)) {
        Box(Modifier.fillMaxWidth().aspectRatio(aspect).background(colors.surfaceContainerHigh).paperEdge()) {
            if (url != null) AsyncImage(coverThumbnail(url), null, Modifier.matchParentSize().reveals(reveal),
                alignment = if (facet.id == "portraits" || facet.id == "fashion") Alignment.TopCenter else Alignment.Center,
                contentScale = ContentScale.Crop, onSuccess = { picture = it.result.image; reveal.show(it) }, onError = { reveal.lost() })
        }
        // A solid block is what has been chosen, on a tile as on a word.
        if (chosen == true) Row(Modifier.fillMaxWidth().background(colors.onSurface).heightIn(min = 32.dp).padding(horizontal = 9.dp, vertical = 4.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            CompositionLocalProvider(LocalContentColor provides colors.surface) {
                SlipName(label)
                Icon(Icons.Outlined.Close, null, Modifier.size(14.dp))
            }
        } else Slip(ground) { SlipName(label) }
    }
}

@Composable
private fun WaitingTile(modifier: Modifier, aspect: Float) {
    Column(modifier) {
        Spacer(Modifier.fillMaxWidth().aspectRatio(aspect).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        Slip(null) { }
    }
}

@Composable
internal fun DirectoryGroup(title: String, facets: List<Facet>, images: Boolean, open: (Facet, String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val large = LocalDensity.current.fontScale >= 1.5f
    BoxWithConstraints {
        val columns = (if (large) 2 else 3) * (if (maxWidth >= 584.dp) 2 else 1)
        val limit = if (images) columns * 2 else 10
        val shown = if (expanded) facets else facets.take(limit)
        Column(Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.wall)) {
            SectionTitle(title, inset = GallerySpacing.page - GallerySpacing.wall, action = if (facets.size > limit) stringResource(if (expanded) R.string.reader_less else R.string.gallery_show_all) else null) {
                expanded = !expanded
            }
            // Whole rows of pictures; the uses that would not fill the last row follow as words, as on the website.
            val pictured = if (!images) 0 else if (shown.size < columns) shown.size else shown.size / columns * columns
            if (pictured > 0) Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                shown.take(pictured).chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                        row.forEach { facet ->
                            val name = facetName(facet.id, facet.name)
                            UseTile(name, facet, Modifier.weight(1f)) { open(facet, name) }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            // Words in running text rather than chips; the line is what a finger needs.
            if (pictured < shown.size) FlowRow(Modifier.padding(horizontal = GallerySpacing.page - GallerySpacing.wall), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                shown.drop(pictured).forEach { facet ->
                    val name = facetName(facet.id, facet.name)
                    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { open(facet, name) }, contentAlignment = Alignment.CenterStart) {
                        Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** A creator's face, square as everything else that is printed here. */
@Composable
internal fun CreatorFace(creator: Creator, size: Dp?) {
    Box((if (size == null) Modifier.fillMaxSize() else Modifier.size(size)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Text(creator.name.take(1), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (creator.avatarUrl != null) AsyncImage(creator.avatarUrl, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

/** A creator on a wall of creators: one of their works, over a slip in its colour with their face, name and count. */
@Composable
internal fun CreatorPiece(creator: Creator?, removed: Set<String>, modifier: Modifier = Modifier, compact: Boolean = false,
                          open: () -> Unit = {}) {
    val url = creator?.previewUrl?.takeIf { creator.previewWorkId !in removed }
    val reveal = rememberReveal(url)
    var picture by remember(url) { mutableStateOf<coil3.Image?>(null) }
    val ground = if (url == null) null else groundOf(url, picture)
    val touch = remember { MutableInteractionSource() }
    Column(modifier.gives(touch).then(if (creator == null) Modifier else Modifier.clickable(touch, null, role = Role.Button, onClick = open))) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (compact) 1.45f else 1.12f).background(MaterialTheme.colorScheme.surfaceContainerHigh).paperEdge(),
            contentAlignment = Alignment.Center) {
            if (url != null) AsyncImage(url, null, Modifier.matchParentSize().reveals(reveal), contentScale = ContentScale.Crop,
                onSuccess = { picture = it.result.image; reveal.show(it) }, onError = { reveal.lost() })
            else if (creator != null) CreatorFace(creator, null)
        }
        Slip(ground, height = if (compact) 38.dp else 50.dp) {
            if (creator != null) {
                if (url != null) CreatorFace(creator, if (compact) 22.dp else 30.dp)
                SlipName(creator.name)
                if (creator.count > 0 && !compact) Small(counted(creator.count))
            }
        }
    }
}

/** The people behind the works, a few of them; null while they are on their way. */
@Composable
internal fun CreatorRail(people: List<Creator>?, removed: Set<String>, all: () -> Unit, open: (Creator) -> Unit) {
    if (people?.isEmpty() == true) return
    val width = (136 * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)).dp
    Column {
        SectionTitle(stringResource(R.string.discover_creators), action = stringResource(R.string.gallery_show_all), onAction = all)
        LazyRow(contentPadding = PaddingValues(horizontal = GallerySpacing.wall), horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap),
            userScrollEnabled = people != null) {
            if (people == null) items(4) { CreatorPiece(null, removed, Modifier.width(width), compact = true) }
            else items(people, key = Creator::id) { creator -> CreatorPiece(creator, removed, Modifier.width(width), compact = true) { open(creator) } }
        }
    }
}

@Composable
internal fun DirectoryLoading() {
    val columns = if (LocalDensity.current.fontScale >= 1.5f) 2 else 3
    Column(Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.wall).clearAndSetSemantics {
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    },
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
        SectionTitle(stringResource(R.string.discover_uses), inset = GallerySpacing.page - GallerySpacing.wall)
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                repeat(columns) { WaitingTile(Modifier.weight(1f), 1.25f) }
            }
        }
    }
}
