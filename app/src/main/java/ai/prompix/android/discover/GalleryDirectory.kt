package ai.prompix.android.discover

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.prompix.android.R
import ai.prompix.android.data.*
import coil3.compose.AsyncImage

/** Home already lives inside ArtworkGrid's margin. Its rail begins directly above the first wall column. */
@Composable
internal fun HomeUses(uses: List<Facet>, open: (Facet, String) -> Unit, tool: () -> Unit, waiting: Boolean = false) {
    val scale = LocalDensity.current.fontScale
    val state = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("home-uses")) {
        val gap = GallerySpacing.gap
        val minimum = if (scale >= 1.5f) 154.dp else 96.dp
        val columns = ((maxWidth + gap) / (minimum + gap)).toInt().coerceIn(1, 6)
        val tileWidth = (maxWidth - gap * (columns - 1)) / columns
        val tile = Modifier.width(tileWidth).aspectRatio(if (scale >= 1.5f) 1.14f else 1.4f)
        LazyRow(Modifier.fillMaxWidth(), state = state, flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start),
            horizontalArrangement = Arrangement.spacedBy(gap)) {
            items(uses.take(9), key = Facet::id) { facet ->
                val name = facetName(facet.id, facet.name)
                UseTile(name, facet, tile.testTag("use-${facet.id}")) { open(facet, name) }
            }
            if (waiting) items(columns, key = { "waiting-$it" }) {
                Spacer(tile.background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(GallerySpacing.corner)))
            }
            // A solitary tool must not anchor the rail at its tail when the directory arrives.
            else item(key = if (uses.isEmpty()) "tool:standalone" else "tool:directory") {
                val touch = remember { MutableInteractionSource() }
                Column(tile.gives(touch).clip(RoundedCornerShape(GallerySpacing.corner)).background(MaterialTheme.colorScheme.inverseSurface)
                    .clickable(touch, null, role = Role.Button, onClick = tool).padding(9.dp),
                    verticalArrangement = Arrangement.SpaceBetween) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Icon(Icons.Outlined.ImageSearch, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.inverseOnSurface)
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.inverseOnSurface)
                    }
                    Text(stringResource(R.string.discover_tool), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.inverseOnSurface, fontWeight = FontWeight.SemiBold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun UseTile(label: String, facet: Facet, modifier: Modifier, open: () -> Unit) {
    val reveal = rememberReveal(facet.coverUrl)
    val touch = remember { MutableInteractionSource() }
    val ink = MaterialTheme.colorScheme.onSurface
    Box(modifier.gives(touch).clip(RoundedCornerShape(GallerySpacing.corner)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .clickable(touch, null, role = Role.Button, onClick = open), contentAlignment = Alignment.BottomStart) {
        val url = facet.coverUrl
        if (url != null) AsyncImage(coverThumbnail(url), null, Modifier.matchParentSize().reveals(reveal).drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(0f to Color.Transparent, .32f to Color.Transparent, 1f to Color.Black.copy(alpha = .76f)))
        }, alignment = if (facet.id == "portraits" || facet.id == "fashion") Alignment.TopCenter else Alignment.Center,
            contentScale = ContentScale.Crop, onSuccess = reveal::show, onError = { reveal.lost() })
        // The name stands from the start and turns white with its picture.
        BasicText(label, Modifier.padding(horizontal = 9.dp, vertical = 7.dp), color = { lerp(ink, Color.White, reveal.shown) },
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun DirectoryGroup(title: String, facets: List<Facet>, images: Boolean, open: (Facet, String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val columns = if (LocalDensity.current.fontScale >= 1.5f) 2 else 3
    val limit = if (images) columns * 2 else 10
    val shown = if (expanded) facets else facets.take(limit)
    Column(Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.page)) {
        SectionTitle(title, inset = 0.dp, action = if (facets.size > limit) stringResource(if (expanded) R.string.reader_less else R.string.gallery_show_all) else null) {
            expanded = !expanded
        }
        if (images) {
            Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                shown.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                        row.forEach { facet ->
                            val name = facetName(facet.id, facet.name)
                            UseTile(name, facet, Modifier.weight(1f).aspectRatio(1.25f)) { open(facet, name) }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                shown.forEach { facet ->
                    val name = facetName(facet.id, facet.name)
                    WordChip(name) { open(facet, name) }
                }
            }
        }
    }
}

@Composable
internal fun CreatorDirectoryRow(avatars: List<Creator>, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.page).clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClick = open).heightIn(min = 54.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.PeopleOutline, null, Modifier.size(21.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.discover_creators), Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy((-5).dp)) {
            avatars.take(3).forEach { creator ->
                AsyncImage(creator.avatarUrl, null, Modifier.size(27.dp).clip(CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape), contentScale = ContentScale.Crop)
            }
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun DirectoryLoading() {
    val columns = if (LocalDensity.current.fontScale >= 1.5f) 2 else 3
    Column(Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.page).clearAndSetSemantics {
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    },
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
        SectionTitle(stringResource(R.string.discover_uses), inset = 0.dp)
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.gap)) {
                repeat(columns) { Spacer(Modifier.weight(1f).aspectRatio(1.25f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(GallerySpacing.corner))) }
            }
        }
    }
}

/** Rows of a list that is on its way, where its first rows will be. */
@Composable
internal fun LoadingRows(count: Int) {
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        repeat(count) { row ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(44.dp).background(color, CircleShape))
                Spacer(Modifier.width(16.dp))
                Spacer(Modifier.size((96 + row * 37 % 60).dp, 14.dp).background(color, CircleShape))
            }
        }
    }
}
