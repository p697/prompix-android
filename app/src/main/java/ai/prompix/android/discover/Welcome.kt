package ai.prompix.android.discover

import ai.prompix.android.reader.copyPrompt
import androidx.compose.ui.graphics.RectangleShape
import ai.prompix.android.letter.Swatch
import ai.prompix.android.letter.groundOf
import ai.prompix.android.letter.opaque
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import ai.prompix.android.R
import ai.prompix.android.rememberMotionEnabled
import coil3.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** One page: what Prompix is. Going on opens the gallery; nothing is asked first. */
@Composable
internal fun WelcomeTour(leaving: Boolean = false, onFinish: () -> Unit) {
    var front by rememberSaveable { mutableIntStateOf(0) }
    val motion = rememberMotionEnabled()
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.widthIn(max = 620.dp).fillMaxWidth().weight(1f).clipToBounds()) {
            FirstWorks(OnboardingCatalog.works, front, { front = it }, motion, playing = !leaving)
        }
        Button(shape = RectangleShape, onClick = { if (!leaving) onFinish() },
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp).heightIn(min = 54.dp)) {
            Text(stringResource(R.string.discover_start), fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (LocalDensity.current.fontScale < 1.55f) {
                Spacer(Modifier.width(12.dp))
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun FirstWorks(works: List<OnboardingArtwork>, front: Int, setFront: (Int) -> Unit, motion: Boolean, playing: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val short = maxHeight < 650.dp
        val large = LocalDensity.current.fontScale >= 1.5f
        val cardWidth = minOf(maxWidth * (if (short) .56f else .60f), ((maxHeight - 290.dp) * .8f).coerceAtLeast(138.dp), 246.dp)
        val spare = (maxHeight - cardWidth * 1.25f - 290.dp).coerceIn(0.dp, 210.dp)
        val headline = if (short) 29.sp else 34.sp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(if (short) 12.dp else 15.dp + spare * .12f))
            Text("Prompix", fontSize = 24.sp, lineHeight = 28.sp, letterSpacing = (-.8).sp, fontWeight = FontWeight.Bold,
                style = TextStyle(shadow = Shadow(Color(0xFFF44E2C), Offset(1.7f, 2f), 0f)))
            Spacer(Modifier.height(if (short) 10.dp else 18.dp))
            Text(stringResource(R.string.discover_welcome), Modifier.padding(horizontal = 14.dp).semantics { heading() },
                fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = headline,
                lineHeight = headline * 1.16f, letterSpacing = (-.7).sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(if (short || large) 15.dp else 28.dp + spare * .24f))
            WorkFan(works, front, setFront, cardWidth, motion, playing)
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun WorkFan(works: List<OnboardingArtwork>, front: Int, setFront: (Int) -> Unit, width: Dp,
                    motion: Boolean, active: Boolean) {
    val scope = rememberCoroutineScope()
    var position by remember { mutableFloatStateOf(front.toFloat()) }
    var moving by remember { mutableStateOf(false) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var lastInteraction by remember { mutableIntStateOf(0) }
    var travel by remember { mutableStateOf<Job?>(null) }
    // The film stays on its card while the fan turns; the next one starts once its card has come to rest.
    var playing by remember { mutableIntStateOf(Math.floorMod(front, works.size)) }
    val reel = rememberFilmReel()
    LaunchedEffect(reel, motion, paused, active) { reel.player.playWhenReady = motion && !paused && active }
    val scale = with(LocalDensity.current) { (width * .51f).toPx() }
    // The cards read the position as they are drawn. Only what changes from one card to the next is composed again.
    val current by remember { derivedStateOf { Math.floorMod(position.roundToInt(), works.size) } }
    val quarter by remember { derivedStateOf { kotlin.math.floor(position * 4f) / 4f + .125f } }
    val work = works[current]
    val currentTitle = stringResource(work.title)
    val previous = stringResource(R.string.discover_previous_work)
    val next = stringResource(R.string.discover_next_work)
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val prompt = stringResource(work.prompt)
    var copied by remember(work.id) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    fun settle(target: Int, manual: Boolean) {
        if (manual) lastInteraction++
        travel?.cancel()
        travel = scope.launch {
            moving = true
            if (motion) animate(position, target.toFloat(), animationSpec = spring(dampingRatio = .86f, stiffness = 380f)) { value, _ -> position = value }
            val resting = Math.floorMod(target, works.size)
            position = resting.toFloat()
            setFront(resting)
            moving = false
            playing = resting
        }
    }
    LaunchedEffect(motion, active, paused, moving, lastInteraction, front) {
        if (motion && active && !paused && !moving) {
            delay(if (lastInteraction == 0) 7300L else 6500L)
            settle(position.roundToInt() + 1, manual = false)
        }
    }
    // Let TalkBack and keyboards perform the same rotation as a finger on the exposed side cards.
    val height = width * 1.25f
    BoxWithConstraints(Modifier.fillMaxWidth().height(height + 16.dp).testTag("onboarding-fan")
        .semantics {
            contentDescription = currentTitle
            customActions = listOf(CustomAccessibilityAction(previous) { settle(position.roundToInt() - 1, true); true },
                CustomAccessibilityAction(next) { settle(position.roundToInt() + 1, true); true })
        }.draggable(rememberDraggableState { delta -> position -= delta / scale }, Orientation.Horizontal,
            onDragStarted = { travel?.cancel(); lastInteraction++; moving = true },
            onDragStopped = { velocity ->
                val direction = if (velocity < 0) 1 else -1
                val target = if (abs(velocity) > scale * 1.5f) {
                    if (direction > 0) kotlin.math.floor(position).toInt() + 1 else kotlin.math.ceil(position).toInt() - 1
                } else position.roundToInt()
                settle(target, true)
            }), contentAlignment = Alignment.BottomCenter) {
        fun slot(index: Int, at: Float): Float {
            val count = works.size.toFloat()
            return ((index - at + count * 4.5f) % count + count) % count - count * .5f
        }
        val ground = MaterialTheme.colorScheme.surfaceVariant
        works.forEachIndexed { index, artwork ->
            Box(Modifier.zIndex(10f - abs(slot(index, quarter))).size(width, height).graphicsLayer {
                val slot = slot(index, position)
                val distance = abs(slot)
                transformOrigin = TransformOrigin(.5f, 1.5f)
                rotationZ = slot * 10.5f
                rotationY = -slot * 10f
                cameraDistance = 16f * density
                translationX = slot * 8.dp.toPx()
                translationY = distance * 6.dp.toPx()
                scaleX = 1f / (1f + .076f * distance)
                scaleY = scaleX
                alpha = (works.size * .5f - distance).coerceIn(0f, 1f)
                clip = true
                shadowElevation = 7.dp.toPx()
            }.background(ground)) {
                AsyncImage(artwork.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (motion) WelcomeFilm(reel, artwork.video, on = index == playing)
            }
        }
        val sideWidth = ((maxWidth - width) / 2).coerceAtLeast(48.dp)
        Box(Modifier.align(Alignment.CenterStart).width(sideWidth).fillMaxHeight(.75f).zIndex(15f)
            .clickable(interactionSource = null, indication = null, role = Role.Button) { settle(position.roundToInt() - 1, true) }
            .semantics { contentDescription = previous })
        Box(Modifier.align(Alignment.CenterEnd).width(sideWidth).fillMaxHeight(.75f).zIndex(15f)
            .clickable(interactionSource = null, indication = null, role = Role.Button) { settle(position.roundToInt() + 1, true) }
            .semantics { contentDescription = next })
        if (motion) {
            Box(Modifier.size(width, height).zIndex(12f), contentAlignment = Alignment.TopEnd) {
                IconButton(onClick = { paused = !paused }, modifier = Modifier.size(48.dp)) {
                    Box(Modifier.size(26.dp).background(Color.Black.copy(alpha = .56f)), contentAlignment = Alignment.Center) {
                        Icon(if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            stringResource(if (paused) R.string.welcome_play else R.string.welcome_pause), Modifier.size(16.dp), tint = Color.White)
                    }
                }
            }
        }
    }
    val grounds = remember(works) { works.map { groundOf(listOf(Swatch((it.swatch shr 16 and 255).toDouble(), (it.swatch shr 8 and 255).toDouble(), (it.swatch and 255).toDouble(), 1.0))) }.map(::opaque) }
    val left by remember { derivedStateOf { kotlin.math.floor(position).toInt() } }
    fun paper(): Color {
        val at = kotlin.math.floor(position).toInt()
        return lerp(grounds[Math.floorMod(at, works.size)], grounds[Math.floorMod(at + 1, works.size)], position - at)
    }
    Column(Modifier.width(width).graphicsLayer {
        shadowElevation = 9.dp.toPx(); clip = true
    }.drawBehind { drawRect(paper()) }
        .padding(start = 14.dp, end = 10.dp, top = 11.dp, bottom = 2.dp)) {
        val large = LocalDensity.current.fontScale > 1.5f
        BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds().clearAndSetSemantics {
            contentDescription = work.model + ". " + prompt
        }) {
            val pageWidth = maxWidth
            for (page in left..left + 1) {
                key(Math.floorMod(page, works.size)) {
                    val pageWork = works[Math.floorMod(page, works.size)]
                    Column(Modifier.fillMaxWidth().graphicsLayer { translationX = pageWidth.toPx() * (page - position) }) {
                        Box {
                            Text(stringResource(pageWork.prompt), color = Color.White, fontFamily = FontFamily.Serif, fontSize = 14.sp, lineHeight = 19.sp,
                                minLines = if (large) 2 else 3, maxLines = if (large) 2 else 3, overflow = TextOverflow.Clip)
                            if (!large) Spacer(Modifier.matchParentSize().drawBehind {
                                drawRect(Brush.verticalGradient(.48f to Color.Transparent, 1f to paper().copy(alpha = .78f)))
                            })
                        }
                    }
                }
            }
        }
        Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) {
            if (copyPrompt(context, prompt)) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                lastInteraction++
                copied = true
            }
        }.semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
            // Printed on a work's ground, so the block is white on every wall.
            CopyBlock(copied, paper = Color.White, ink = Color.Black)
        }
    }
}
