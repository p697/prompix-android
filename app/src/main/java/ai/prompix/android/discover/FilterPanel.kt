package ai.prompix.android.discover

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.prompix.android.LocalGalleryMotionEnabled
import ai.prompix.android.R
import ai.prompix.android.data.FilterCounts

/** The counts a wall's choices are offered by: the whole kind, and the combination on show. */
@Immutable
internal data class WallCounts(val base: FilterCounts?, val shown: FilterCounts?,
                               /** False while the numbers of a new combination are on their way and the last ones stay on show. */
                               val exact: Boolean) {
    /** A choice that would leave no work. Unknown is not empty. */
    fun isEmpty(choice: FilterChoice) = exact && shown?.leaves(choice) == 0
}

@Composable
private fun FilterWord(choice: FilterChoice, selected: Boolean, removable: Boolean = false, available: Boolean = true, choose: (FilterChoice) -> Unit) {
    val haptics = LocalHapticFeedback.current
    WordChip(choice.title(), selected, Modifier.testTag("filter-" + choice.key), enabled = available || selected, quiet = true, removable = removable,
        lead = choice.creator?.let { { CreatorFace(it, 20.dp) } }) {
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        choose(choice)
    }
}

/**
 * The one line of words above the works. It opens on what is looked for most in this kind; once something is chosen, the
 * choices stand first and the words that still narrow the wall follow them.
 */
@Composable
internal fun FilterLineRow(kind: String, filter: WallFilter, line: List<FilterChoice>, counts: WallCounts, tiles: Set<String>, choose: (FilterChoice) -> Unit) {
    // The words stay as they are until the new combination has been counted.
    var refinements by remember { mutableStateOf<List<FilterChoice>?>(null) }
    val state = rememberLazyListState()
    LaunchedEffect(filter, counts) {
        val next = if (!filter.isNarrowed) null else if (counts.exact && counts.shown != null) FilterOffer.refinements(kind, filter, counts.shown) else return@LaunchedEffect
        if (next == refinements) return@LaunchedEffect
        refinements = next
        // New words start from the first: the row would otherwise hold on to the word it showed and hide those before it.
        state.requestScrollToItem(0)
    }
    val chosen = filter.choices.filter { it.group != FilterGroup.USE || it.id !in tiles }
    val offered = (refinements?.takeIf { filter.isNarrowed } ?: line).filter { filter[it.group] == null && counts.base?.leaves(it) != 0 }
    val motion = LocalGalleryMotionEnabled.current
    var before by remember { mutableStateOf(filter) }
    LaunchedEffect(filter) {
        if (before == filter) return@LaunchedEffect
        before = filter
        if (motion) state.animateScrollToItem(0) else state.scrollToItem(0)
    }
    LazyRow(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("filter-line"), state, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        items(chosen, key = FilterChoice::key) { Box(if (motion) Modifier.animateItem() else Modifier) { FilterWord(it, true, removable = true, choose = choose) } }
        items(offered, key = FilterChoice::key) { Box(if (motion) Modifier.animateItem() else Modifier) { FilterWord(it, false, choose = choose) } }
    }
}

/** Deep in the wall, where the line of words has scrolled away, one block opens the panel and says what the wall is of. */
@Composable
internal fun FilterBlock(filter: WallFilter, shown: Boolean, modifier: Modifier = Modifier, open: () -> Unit) {
    val motion = LocalGalleryMotionEnabled.current
    AnimatedVisibility(shown, modifier, enter = if (motion) fadeIn(tween(160)) else EnterTransition.None, exit = if (motion) fadeOut(tween(120)) else ExitTransition.None) {
        val colors = MaterialTheme.colorScheme
        val touch = remember { MutableInteractionSource() }
        val label = stringResource(R.string.discover_filters)
        val words = filter.choices.map { it.title() }.joinToString(" · ")
        val ink = if (filter.isSet) colors.surface else colors.onSurface
        Row(Modifier.padding(8.dp).gives(touch).shadow(6.dp, RectangleShape).background(if (filter.isSet) colors.onSurface else colors.surfaceBright)
            .clickable(touch, null, role = Role.Button, onClick = open).semantics { contentDescription = label; if (words.isNotEmpty()) stateDescription = words }
            .testTag("filter-block").heightIn(min = 48.dp).widthIn(min = 48.dp, max = 260.dp).padding(horizontal = 13.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Icon(Icons.Outlined.Tune, null, Modifier.size(22.dp), tint = ink)
            if (words.isNotEmpty()) Text(words, Modifier.weight(1f, fill = false), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * Everything a wall can be narrowed by, one line for each group, over the lower half of the window. Nothing is laid over the
 * wall above it, which changes with every tap; a tap on the wall puts the panel away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilterPanel(kind: String, filter: WallFilter, counts: WallCounts, choose: (FilterChoice) -> Unit, clear: () -> Unit, close: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = RectangleShape,
        containerColor = colors.surfaceBright, scrimColor = Color.Transparent, modifier = Modifier.testTag("filter-panel")) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = GallerySpacing.page), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.discover_filters), Modifier.alignByBaseline().semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    val count = counts.shown?.count?.takeIf { filter.isNarrowed }
                    if (count != null) Small(counted(count), Modifier.alignByBaseline().testTag("filter-count"))
                }
                if (filter.isSet) Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = clear).testTag("filter-clear")
                    .padding(start = 16.dp), contentAlignment = Alignment.CenterEnd) {
                    Text(stringResource(R.string.discover_clear), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
            FilterGroup.entries.forEach { group ->
                val offered = when (group) {
                    // Who makes such works: these follow the wall.
                    FilterGroup.CREATOR -> counts.shown?.creators.orEmpty().map { FilterChoice(group, it.id, it) }
                    FilterGroup.SORT -> sortLabels.keys.map { FilterChoice(group, it) }
                    else -> FilterOffer.words(group, kind, counts.base)
                }
                val own = filter.choices.firstOrNull { it.group == group }
                val words = if (own == null || offered.any { it.id == own.id }) offered else listOf(own) + offered
                if (words.isNotEmpty()) PanelRow(group, words, filter, counts, choose)
            }
        }
    }
}

@Composable
private fun PanelRow(group: FilterGroup, words: List<FilterChoice>, filter: WallFilter, counts: WallCounts, choose: (FilterChoice) -> Unit) {
    val large = LocalDensity.current.fontScale >= 1.5f
    val name: @Composable (Modifier) -> Unit = { modifier ->
        Text(stringResource(group.title), modifier.semantics { heading() }, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            autoSize = fitting(stringResource(group.title), MaterialTheme.typography.labelMedium))
    }
    val row: @Composable () -> Unit = {
        val state = rememberLazyListState(words.indexOfFirst(filter::has).coerceAtLeast(0))
        LazyRow(Modifier.fillMaxWidth().testTag("filter-row-" + group.name.lowercase()), state,
            contentPadding = PaddingValues(start = if (large) 4.dp else 0.dp, end = GallerySpacing.page)) {
            items(words, key = FilterChoice::key) { FilterWord(it, filter.has(it), available = !counts.isEmpty(it), choose = choose) }
        }
    }
    if (large) Column { name(Modifier.padding(start = GallerySpacing.page, top = 8.dp)); row() }
    else Row(verticalAlignment = Alignment.CenterVertically) { name(Modifier.padding(start = GallerySpacing.page).width(66.dp)); row() }
}
