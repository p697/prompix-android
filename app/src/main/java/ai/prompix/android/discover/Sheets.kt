package ai.prompix.android.discover

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.prompix.android.LocalGalleryMotionEnabled
import ai.prompix.android.R
import ai.prompix.android.data.Work
import ai.prompix.android.letter.Grounds
import ai.prompix.android.letter.PLAIN_GROUND
import ai.prompix.android.letter.groundOf
import ai.prompix.android.letter.mix
import ai.prompix.android.letter.opaque
import ai.prompix.android.letter.swatch
import java.text.NumberFormat

/*
 * The app is one sheet of paper, as the website is: paper in a colour is a work, black or white paper is the app, and a
 * solid block is what has been chosen. Words are printed on paper, never on a picture.
 */

/** The black of a slip pasted on a picture's corner. */
internal val LabelBlack = Color(0xFF141415)

private object Grain {
    private var brush: Brush? = null
    private var made = 0f
    fun of(context: Context, density: Float): Brush = brush?.takeIf { made == density } ?: run {
        val tile = requireNotNull(BitmapFactory.decodeResource(context.resources, R.drawable.paper_grain,
            BitmapFactory.Options().apply { inScaled = false }))
        val shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        val scale = 128 * density / tile.width
        shader.setLocalMatrix(Matrix().apply { setScale(scale, scale) })
        ShaderBrush(shader).also { brush = it; made = density }
    }
}

/** A sheet of paper, with its grain where it is a work's. A new colour comes in slowly, under words that do not change. */
@Composable
internal fun Modifier.paper(colour: Color, grained: Boolean = true): Modifier {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val grain = remember(context, density) { Grain.of(context, density) }
    val shown by animateColorAsState(colour, if (LocalGalleryMotionEnabled.current) tween(350) else snap(), label = "Paper")
    return drawBehind { drawRect(shown); if (grained) drawRect(grain) }
}

/** The hairline that keeps a pale picture apart from a white wall. The dark walls need none. */
@Composable
internal fun Modifier.paperEdge(): Modifier {
    if (MaterialTheme.colorScheme.background.luminance() < .5f) return this
    return drawWithContent {
        drawContent()
        val line = 1.dp.toPx().coerceAtMost(2f)
        drawRect(Color.Black.copy(alpha = .07f), Offset(line / 2, line / 2), Size(size.width - line, size.height - line), style = Stroke(line))
    }
}

/** Words inside are printed in white on a work's ground, or in the app's own ink where there is no ground. */
@Composable
internal fun Printed(ground: Int?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val own = MaterialTheme.colorScheme
    val scheme = if (ground == null) own else remember(own, ground) {
        fun white(share: Float) = opaque(mix(ground, 0xFFFFFF, share))
        val base = opaque(ground)
        own.copy(primary = Color.White, onPrimary = base, background = base, onBackground = Color.White, surface = base, onSurface = Color.White,
            surfaceVariant = white(.16f), onSurfaceVariant = white(.74f), outline = white(.5f), outlineVariant = white(.2f),
            surfaceContainer = white(.12f), surfaceContainerHigh = white(.16f), surfaceContainerHighest = white(.2f), surfaceContainerLow = white(.1f),
            surfaceBright = white(.2f), inverseSurface = Color.White, inverseOnSurface = base)
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            Box(modifier.paper(if (ground == null) own.surfaceContainerHigh else opaque(ground), grained = ground != null), propagateMinConstraints = true) { content() }
        }
    }
}

/** The ground a work's own page has: the catalogue's colour for it, until its picture has been read. */
@Composable
internal fun groundOf(work: Work?, picture: coil3.Image? = null): Int? {
    if (work == null) return null
    val url = work.previewUrl
    var read by remember(work.id, url) { mutableStateOf(Grounds.known(url)?.ground) }
    LaunchedEffect(url, picture) { if (read == null && url != null && picture != null) read = Grounds.read(url, picture)?.ground }
    return read ?: remember(work.palette) { groundOf(work.palette.mapNotNull { swatch(it.hex, it.weight) }) }
}

/** The same for a picture that is known by its address alone. */
@Composable
internal fun groundOf(url: String?, picture: coil3.Image? = null): Int {
    var read by remember(url) { mutableStateOf(Grounds.known(url)?.ground) }
    LaunchedEffect(url, picture) { if (read == null && url != null && picture != null) read = Grounds.read(url, picture)?.ground }
    return read ?: PLAIN_GROUND
}

/** The strip of paper under a picture that carries its name: a use, a creator, today's issue, a deck. */
@Composable
internal fun Slip(ground: Int?, modifier: Modifier = Modifier, height: Dp = 32.dp, content: @Composable RowScope.() -> Unit) =
    Printed(ground, modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = height).padding(horizontal = 9.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content)
    }

/** The name on a slip: one line, set a little smaller where it is long. */
@Composable
internal fun RowScope.SlipName(text: String) {
    val type = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    Text(text, Modifier.weight(1f), style = type, maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
        minFontSize = type.fontSize * .78f, maxFontSize = type.fontSize, stepSize = .5.sp), overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun Small(text: String, modifier: Modifier = Modifier) = Text(text, modifier, fontFamily = FontFamily.Monospace,
    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)

internal fun counted(count: Int): String = NumberFormat.getIntegerInstance().format(count)

/** Knows whether the sheet with a page's name can still be seen, so that the bar above says the name only once it has gone. */
@Stable
internal class NamePlace {
    var seen by mutableStateOf<Boolean?>(null)
}
internal val LocalNamePlace = compositionLocalOf<NamePlace?> { null }

/** The bar over a wall: the way back, what can be done, and the page's name once its sheet has scrolled away. */
@Composable
internal fun WallBar(title: String, back: () -> Unit, place: NamePlace, actions: @Composable RowScope.() -> Unit = {}) {
    LaunchedEffect(place) { kotlinx.coroutines.delay(400); if (place.seen == null) place.seen = false }
    val away = place.seen == false
    val shown by animateFloatAsState(if (away) 1f else 0f, if (LocalGalleryMotionEnabled.current) tween(180) else snap(), label = "Name in the bar")
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.discover_back)) }
        Text(title, Modifier.weight(1f).graphicsLayer { alpha = shown; translationY = (1 - shown) * 6.dp.toPx() }
            .then(if (away) Modifier else Modifier.clearAndSetSemantics { }), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        actions()
    }
}

/**
 * The name of a page, as the first piece of its wall. It says how many works there are and holds the wall's own choices.
 * In a wide window it is folded down the middle: the name on one half, the choices on the other.
 */
@Composable
internal fun NameSheet(title: String, ground: Int?, modifier: Modifier = Modifier, count: Int? = null, note: String? = null,
                       lead: (@Composable () -> Unit)? = null, detail: (@Composable () -> Unit)? = null) {
    val place = LocalNamePlace.current
    DisposableEffect(place) { onDispose { place?.seen = false } }
    Printed(ground, modifier.fillMaxWidth()) {
        Folded(if (ground == null) .3f else 1f) {
            Row(Modifier.padding(horizontal = 14.dp).padding(top = 13.dp, bottom = 11.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                lead?.invoke()
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val type = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
                        Text(title, Modifier.weight(1f).alignByBaseline().semantics { heading() }
                            .onGloballyPositioned { place?.seen = !it.boundsInWindow().isEmpty }, style = type,
                            autoSize = fitting(title, type), maxLines = if (' ' in title) 4 else 1)
                        if (count != null) Small(counted(count), Modifier.alignByBaseline())
                    }
                    if (note != null) Small(note)
                }
            }
            detail?.invoke()
        }
    }
}

/**
 * The parts of one sheet: one under the other, or on both sides of a crease where there is room. The first part is the name and
 * stays on the left; what follows goes where the two sides come out most alike. The app's own paper is pale and creased lightly.
 */
@Composable
private fun Folded(crease: Float, content: @Composable () -> Unit) = Layout(content, Modifier.drawBehind {
    if (size.width >= 584.dp.toPx()) {
        val middle = size.width / 2
        val reach = 18.dp.toPx()
        drawRect(Brush.horizontalGradient(0f to Color.Transparent, .49f to Color.Black.copy(alpha = .16f * crease), .51f to Color.White.copy(alpha = .14f * crease),
            1f to Color.White.copy(alpha = 0f), startX = middle - reach, endX = middle + reach), Offset(middle - reach, 0f), Size(reach * 2, size.height))
    }
}) { parts, constraints ->
    val width = constraints.maxWidth
    val folded = width >= 584.dp.roundToPx() && parts.size > 1
    val placed = parts.map { it.measure(Constraints(maxWidth = if (folded) width / 2 else width)) }
    val foot = if (parts.size > 1) 6.dp.roundToPx() else 0
    fun tall(split: Int) = maxOf(placed.take(split).sumOf { it.height }, placed.drop(split).sumOf { it.height })
    // The name keeps its side to itself unless moving something over makes the sheet a good deal shorter.
    val split = if (!folded) placed.size else (1 until placed.size).reduce { best, next -> if (tall(next) < tall(best) - 20.dp.roundToPx()) next else best }
    val height = tall(split) + foot
    layout(width, height) {
        var y = 0
        placed.take(split).forEach { it.placeRelative(0, y); y += it.height }
        // Fewer things on the right stand level with the name, not at the edge of the sheet.
        y = (height - placed.drop(split).sumOf { it.height }) / 2
        placed.drop(split).forEach { it.placeRelative(width / 2, y); y += it.height }
    }
}

/** Lines on one sheet of the app's own paper. */
@Composable
internal fun SheetGroup(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.wall)
    .padding(bottom = GallerySpacing.gap).background(MaterialTheme.colorScheme.surfaceBright).paperEdge(), content = content)
