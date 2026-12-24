package ai.prompix.android.discover

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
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
import ai.prompix.android.LocalGalleryBackEnabled
import ai.prompix.android.rememberMotionEnabled
import coil3.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun WelcomeTour(initialInterests: Set<String> = emptySet(), saving: Boolean = false,
                         failedInterests: Set<String>? = null, onChoose: suspend (Set<String>) -> Unit = {},
                         onFinish: (Set<String>) -> Unit) {
    val works = OnboardingCatalog.works
    var step by rememberSaveable { mutableIntStateOf(0) }
    var front by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf(initialInterests.filter { it in interestLabels }.take(3)) }
    val motion = rememberMotionEnabled()
    val deal = rememberDeal(step)
    LaunchedEffect(deal, step, motion) { deal.run(step, motion) }
    val choose by rememberUpdatedState(onChoose)
    LaunchedEffect(step, selected) {
        if (step == 1 && selected.isNotEmpty()) { delay(300); choose(selected.toSet()) }
    }
    BackHandler(step == 1 && LocalGalleryBackEnabled.current) { if (!saving) step = 0 }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        // The cards fly inside this clip. The bottom controls remain in their own plane.
        Box(Modifier.widthIn(max = 620.dp).fillMaxWidth().weight(1f).clipToBounds()) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (deal.dealt) 0f else 1f }
                .then(if (step == 1) Modifier.clearAndSetSemantics { } else Modifier)) {
                FirstWorks(works, front, { front = it }, motion, deal)
            }
            if (step == 1 || !deal.fanned) Interests(selected, onChange = { selected = it }, onBack = { step = 0 }, motion = motion,
                saving = saving, deal = deal)
        }
        JourneyControls(step, selected.size, saving, failedInterests == selected.toSet(), motion) {
            if (step == 0) step = 1 else if (selected.size in 1..3) onFinish(selected.toSet())
        }
    }
}

@Composable
private fun JourneyControls(step: Int, count: Int, saving: Boolean, failed: Boolean, motion: Boolean, proceed: () -> Unit) {
    val countLabel = stringResource(R.string.discover_select_three, count)
    val progress = stringResource(R.string.welcome_progress_value, step + 1, 2)
    val progressLabel = stringResource(R.string.welcome_progress)
    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (step == 1 && failed) Text(stringResource(R.string.welcome_save_error),
            Modifier.fillMaxWidth().padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall)
        val colors = MaterialTheme.colorScheme
        val ready = step == 0 || count in 1..3
        val strength by animateFloatAsState(if (ready) 1f else 0f, if (motion) tween(200) else snap(), label = "Ready")
        val container = lerp(colors.onSurface.copy(alpha = .12f).compositeOver(colors.background), colors.primary, strength)
        val content = lerp(colors.onSurface.copy(alpha = .38f).compositeOver(colors.background), colors.onPrimary, strength)
        Button(enabled = !saving && ready, onClick = proceed,
            // Saving takes a moment at most: the button keeps its look and only stops answering.
            colors = ButtonDefaults.buttonColors(container, content, container, content),
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).semantics { if (step == 1) stateDescription = countLabel }) {
            Text(stringResource(when {
                step == 0 -> R.string.discover_start
                failed -> R.string.discover_retry
                else -> R.string.discover_enter
            }),
                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (LocalDensity.current.fontScale < 1.55f) {
                Spacer(Modifier.width(12.dp))
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(20.dp))
            }
        }
        Row(Modifier.height(23.dp).semantics { contentDescription = progressLabel; stateDescription = progress },
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(2) { index ->
                val here by animateFloatAsState(if (index == step) 1f else 0f, if (motion) spring(dampingRatio = .86f, stiffness = 380f) else snap(), label = "Step")
                Spacer(Modifier.size(6.dp + 18.dp * here.coerceAtLeast(0f), 5.dp)
                    .background(lerp(colors.outlineVariant, colors.onSurface, here.coerceIn(0f, 1f)), CircleShape))
            }
        }
    }
}

@Composable
private fun FirstWorks(works: List<OnboardingArtwork>, front: Int, setFront: (Int) -> Unit, motion: Boolean, deal: Deal) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val short = maxHeight < 650.dp
        val large = LocalDensity.current.fontScale >= 1.5f
        val cardWidth = minOf(maxWidth * (if (short) .56f else .60f), ((maxHeight - 290.dp) * .8f).coerceAtLeast(138.dp), 246.dp)
        val spare = (maxHeight - cardWidth * 1.25f - 290.dp).coerceIn(0.dp, 210.dp)
        val headline = if (short) 29.sp else 34.sp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(if (short) 12.dp else 15.dp + spare * .12f))
            Text("Prompix", Modifier.graphicsLayer { alpha = deal.leaving }, fontSize = 24.sp, lineHeight = 28.sp, letterSpacing = (-.8).sp, fontWeight = FontWeight.Bold,
                style = TextStyle(shadow = Shadow(Color(0xFFF44E2C), Offset(1.7f, 2f), 0f)))
            Spacer(Modifier.height(if (short) 10.dp else 18.dp))
            Text(stringResource(R.string.discover_welcome), Modifier.padding(horizontal = 14.dp).graphicsLayer { alpha = deal.leaving }.semantics { heading() },
                fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = headline,
                lineHeight = headline * 1.16f, letterSpacing = (-.7).sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(if (short || large) 15.dp else 28.dp + spare * .24f))
            WorkFan(works, front, setFront, cardWidth, motion, deal)
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun WorkFan(works: List<OnboardingArtwork>, front: Int, setFront: (Int) -> Unit, width: Dp,
                    motion: Boolean, deal: Deal) {
    val active = deal.fanned
    val scope = rememberCoroutineScope()
    var position by remember { mutableFloatStateOf(front.toFloat()) }
    var moving by remember { mutableStateOf(false) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var lastInteraction by remember { mutableIntStateOf(0) }
    var travel by remember { mutableStateOf<Job?>(null) }
    // The film stays on its card while the fan turns; the next one starts once its card has come to rest.
    var playing by remember { mutableIntStateOf(Math.floorMod(front, works.size)) }
    val reel = rememberFilmReel()
    LaunchedEffect(reel, motion, paused, deal.dealt) { reel.player.playWhenReady = motion && !paused && !deal.dealt }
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
        Spacer(Modifier.size(width, height).onGloballyPositioned { deal.home = it })
        val ground = MaterialTheme.colorScheme.surfaceVariant
        works.forEachIndexed { index, artwork ->
            val interest = interestOf(slot(index, current.toFloat()).roundToInt())
            Box(Modifier.zIndex(10f - abs(slot(index, quarter))).size(width, height).then(deal.travel(interest)).graphicsLayer {
                val slot = slot(index, position)
                val distance = abs(slot)
                val way = deal.way(interest)
                val fan = 1 - way
                transformOrigin = TransformOrigin(.5f, 1.5f)
                rotationZ = slot * 10.5f * fan
                rotationY = -slot * 10f * fan
                cameraDistance = 16f * density
                translationX = slot * 8.dp.toPx() * fan
                translationY = distance * 6.dp.toPx() * fan
                scaleX = 1f / (1f + .076f * distance * fan)
                scaleY = scaleX
                alpha = androidx.compose.ui.util.lerp((works.size * .5f - distance).coerceIn(0f, 1f), deal.strength[interest], way)
                val foot = (12f * maxOf((distance * 3f).coerceAtMost(1f), way)).dp
                shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = foot, bottomEnd = foot)
                clip = true
                shadowElevation = 7.dp.toPx() * fan
            }.background(ground)) {
                AsyncImage(artwork.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (motion) WelcomeFilm(reel, artwork.video, on = index == playing)
                // The picture it will have as an interest is ready before it is asked for.
                val topic = remember(interest) { interestLabels.keys.elementAt(interest) }
                InterestCover(topic, Modifier.graphicsLayer { alpha = ((deal.way(interest) - .12f) / .5f).coerceIn(0f, 1f) })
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
            Box(Modifier.size(width, height).zIndex(12f).graphicsLayer { alpha = deal.leaving }, contentAlignment = Alignment.TopEnd) {
                IconButton(onClick = { paused = !paused }, modifier = Modifier.size(48.dp)) {
                    Box(Modifier.size(26.dp).background(Color.Black.copy(alpha = .56f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            stringResource(if (paused) R.string.welcome_play else R.string.welcome_pause), Modifier.size(16.dp), tint = Color.White)
                    }
                }
            }
        }
    }
    val shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
    val left by remember { derivedStateOf { kotlin.math.floor(position).toInt() } }
    val container = MaterialTheme.colorScheme.surfaceContainer
    fun paper(): Color {
        val at = kotlin.math.floor(position).toInt()
        return lerp(container, lerp(Color(works[Math.floorMod(at, works.size)].swatch),
            Color(works[Math.floorMod(at + 1, works.size)].swatch), position - at), .13f)
    }
    Column(Modifier.width(width).graphicsLayer {
        alpha = deal.leaving; shadowElevation = 9.dp.toPx() * deal.leaving; this.shape = shape; clip = true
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
                        Text(stringResource(R.string.reader_prompt) + " · " + pageWork.model, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(5.dp))
                        Box {
                            Text(stringResource(pageWork.prompt), fontFamily = FontFamily.Serif, fontSize = 14.sp, lineHeight = 19.sp,
                                minLines = if (large) 2 else 3, maxLines = if (large) 2 else 3, overflow = TextOverflow.Clip)
                            if (!large) Spacer(Modifier.matchParentSize().drawBehind {
                                drawRect(Brush.verticalGradient(.48f to Color.Transparent, 1f to paper().copy(alpha = .78f)))
                            })
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.End).heightIn(min = 48.dp).clickable(role = Role.Button) {
            context.copyPrompt(prompt); haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            lastInteraction++; copied = true
        }.semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
            Row(Modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = .6f), CircleShape)
                .padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy, null, Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(if (copied) R.string.discover_copied else R.string.discover_copy), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun Interests(selected: List<String>, onChange: (List<String>) -> Unit, onBack: () -> Unit, motion: Boolean,
                      saving: Boolean, deal: Deal) {
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val large = LocalDensity.current.fontScale >= 1.5f
        val entries = interestLabels.entries.toList()
        val columns = if (large) 1 else if (maxWidth > 500.dp && maxHeight < 400.dp) 3 else 2
        val title = stringResource(R.string.discover_choose)
        val titleStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Serif, fontSize = 29.sp,
            lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.6).sp)
        val density = LocalDensity.current
        val titleWidth = with(density) { (maxWidth - 28.dp).roundToPx().coerceAtLeast(1) }
        val titleSize = rememberTextMeasurer().measure(title, titleStyle, constraints = Constraints(maxWidth = titleWidth)).size
        val titleHeight = with(density) { titleSize.height.toDp() }
        val rows = entries.chunked(columns)
        // Budget the actual localized heading, back target and every row gap before sizing the photographs.
        val available = maxHeight - 48.dp - titleHeight - 14.dp - 8.dp * rows.size
        val height = if (large) 142.dp else (available / rows.size).coerceIn(108.dp, 190.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            IconButton(onClick = { if (!saving) onBack() }, modifier = Modifier.offset(x = (-9).dp).graphicsLayer { alpha = deal.arriving }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.discover_back))
            }
            Text(title, Modifier.graphicsLayer { alpha = deal.arriving }.semantics { heading() }, style = titleStyle)
            Spacer(Modifier.height(14.dp))
            rows.forEachIndexed { row, topics ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    topics.forEachIndexed { column, (id, label) ->
                        val chosen = id in selected
                        val enabled = !saving && (chosen || selected.size < 3)
                        val shape = RoundedCornerShape(12.dp)
                        val scale by animateFloatAsState(if (chosen) .956f else 1f,
                            animationSpec = if (motion) spring(stiffness = 560f) else snap(), label = "Selection")
                        val strength by animateFloatAsState(if (enabled || saving) 1f else .48f,
                            animationSpec = if (motion) tween(160) else snap(), label = "Open to choice")
                        val touch = remember { MutableInteractionSource() }
                        val index = row * columns + column
                        SideEffect { deal.strength[index] = strength }
                        val line = MaterialTheme.colorScheme.onSurface
                        // The card that arrives here is underneath; this one takes over from it once it lies still.
                        Box(Modifier.weight(1f).heightIn(min = height)
                            .testTag("interest-$id").gives(touch, corner = 12.dp).toggleable(chosen, touch, null, enabled = enabled, role = Role.Checkbox) {
                                haptics.performHapticFeedback(if (chosen) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                                onChange(if (chosen) selected - id else selected + id)
                            }.drawBehind {
                                val width = 2.dp.toPx()
                                val shown = ((1f - scale) / .044f).coerceIn(0f, 1f) * deal.arriving
                                if (shown > 0f) drawRoundRect(line.copy(alpha = shown), Offset(width / 2, width / 2),
                                    Size(size.width - width, size.height - width), CornerRadius(12.dp.toPx() - width / 2), Stroke(width))
                            }
                            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = strength }
                            .onGloballyPositioned { deal.place(index, it) }
                            .clip(shape), contentAlignment = Alignment.BottomStart) {
                            InterestCover(id, Modifier.graphicsLayer { alpha = if (deal.dealt) 1f else 0f })
                            Box(Modifier.matchParentSize().graphicsLayer { alpha = deal.arriving }.background(Brush.verticalGradient(
                                0f to Color.Transparent, .4f to Color.Transparent, 1f to Color.Black.copy(alpha = .82f))))
                            Box(Modifier.align(Alignment.TopEnd).graphicsLayer { alpha = deal.arriving }.padding(9.dp).size(25.dp)
                                .background(if (chosen) Color.White else Color.Black.copy(alpha = .27f), CircleShape)
                                .border(1.5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                                if (chosen) Icon(Icons.Outlined.Check, null, Modifier.size(17.dp), tint = Color.Black)
                            }
                            Text(stringResource(label), Modifier.graphicsLayer { alpha = deal.arriving }.padding(start = 12.dp, end = 10.dp, bottom = 11.dp, top = 37.dp),
                                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium, color = Color.White)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun BoxScope.InterestCover(topic: String, modifier: Modifier) = AsyncImage(OnboardingCatalog.interestCovers.getValue(topic), null,
    Modifier.matchParentSize().then(modifier), alignment = if (topic == "fashion") Alignment.TopCenter else Alignment.Center,
    contentScale = ContentScale.Crop)
