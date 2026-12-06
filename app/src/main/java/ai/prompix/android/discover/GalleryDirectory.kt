package ai.prompix.android.discover

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
internal fun HomeUses(uses: List<Facet>, open: (Facet, String) -> Unit, tool: () -> Unit) {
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
            // A solitary tool must not anchor the rail at its tail when the directory arrives.
            item(key = if (uses.isEmpty()) "tool:standalone" else "tool:directory") {
                Column(tile.clip(RoundedCornerShape(GallerySpacing.corner)).background(MaterialTheme.colorScheme.inverseSurface)
                    .clickable(role = Role.Button, onClick = tool).padding(9.dp),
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
    var loaded by remember(facet.coverUrl) { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(GallerySpacing.corner)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .clickable(role = Role.Button, onClick = open), contentAlignment = Alignment.BottomStart) {
        val url = facet.coverUrl
        if (url != null) AsyncImage(coverThumbnail(url), null, Modifier.matchParentSize(),
            alignment = if (facet.id == "portraits" || facet.id == "fashion") Alignment.TopCenter else Alignment.Center,
            contentScale = ContentScale.Crop, onSuccess = { loaded = true }, onError = { loaded = false })
        if (loaded) Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .32f to Color.Transparent, 1f to Color.Black.copy(alpha = .76f))))
        Text(label, Modifier.padding(horizontal = 9.dp, vertical = 7.dp), color = if (loaded) Color.White else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun DirectoryGroup(title: String, facets: List<Facet>, images: Boolean, open: (Facet, String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val columns = if (LocalDensity.current.fontScale >= 1.5f) 2 else 3
    val limit = if (images) columns * 2 else 10
    val shown = if (expanded) facets else facets.take(limit)
    Column(Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.page)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionTitle(title, inset = 0.dp) }
            if (facets.size > limit) TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.reader_less else R.string.gallery_show_all))
            }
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
                    SuggestionChip(onClick = { open(facet, name) }, label = { Text(name) },
                        shape = RoundedCornerShape(10.dp))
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
