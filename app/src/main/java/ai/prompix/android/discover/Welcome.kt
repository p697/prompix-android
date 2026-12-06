package ai.prompix.android.discover

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.prompix.android.data.LibraryState
import ai.prompix.android.data.PrompixRepository
import ai.prompix.android.data.Work
import ai.prompix.android.R
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import kotlin.random.Random
import androidx.compose.ui.graphics.PointMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

private val studies = listOf(R.string.discover_art_one to R.string.discover_prompt_one,
    R.string.discover_art_two to R.string.discover_prompt_two, R.string.discover_art_three to R.string.discover_prompt_three)

@Composable
internal fun Welcome(repository: PrompixRepository, library: LibraryState, onFinish: (Set<String>) -> Unit) {
    val issue = resource(repository) { repository.pack() }.value
    val live = remember(issue, library) {
        issue?.takeIf { it.homeEligible(library) }?.items.orEmpty().filter { library.visible(it) && it.previewUrl != null && it.excerpt.isNotBlank() }.take(4)
    }
    WelcomeTour(live = live, loadDetail = { work ->
        repository.detail(work.id, work.revision.takeIf(String::isNotBlank))
    }, coverVersion = library.removed to library.hiddenCreators, loadCovers = {
        repository.browse("image").uses.mapNotNull { use -> use.coverUrl?.let { use.id to it } }.toMap()
    }, onFinish = onFinish)
}

@Composable
internal fun WelcomeTour(live: List<Work>, loadDetail: suspend (Work) -> Work,
                         coverVersion: Any? = null, loadCovers: suspend () -> Map<String, String> = { emptyMap() },
                         onFinish: (Set<String>) -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    BackHandler(step == 1) { step = 0 }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val availableHeight = maxHeight
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize().align(Alignment.Center)) {
            Heading("Prompix", back = if (step == 1) ({ step = 0 }) else null, brand = true)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = if (step == 1) Arrangement.Top else Arrangement.Center) {
                if (step == 0) {
                    val scope = rememberCoroutineScope()
                    val pager = rememberPagerState(pageCount = { studies.size + live.size })
                    val currentWork = live.getOrNull(pager.currentPage - studies.size)
                    val currentStudy = studies[pager.currentPage.coerceIn(studies.indices)]
                    val detail = if (currentWork != null) resource(currentWork.id, currentWork.revision) {
                        loadDetail(currentWork)
                    } else null
                    val context = LocalContext.current
                    var copied by remember(pager.currentPage) { mutableStateOf(false) }
                    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
                    Text(stringResource(R.string.discover_welcome),
                        Modifier.padding(horizontal = 24.dp, vertical = 16.dp), style = MaterialTheme.typography.headlineLarge,
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, letterSpacing = (-.7).sp)
                    HorizontalPager(state = pager, contentPadding = PaddingValues(horizontal = 34.dp), pageSpacing = 10.dp,
                        modifier = Modifier.height((availableHeight * .34f).coerceIn(130.dp, 320.dp))) { index ->
                        val distance = ((pager.currentPage - index) + pager.currentPageOffsetFraction).absoluteValue.coerceAtMost(1f)
                        val work = live.getOrNull(index - studies.size)
                        val frame = Modifier.fillMaxSize().graphicsLayer { scaleY = 1f - distance * .10f }.clip(RoundedCornerShape(12.dp))
                        if (work != null) AsyncImage(work.previewUrl, work.title, frame, contentScale = ContentScale.Crop)
                        else {
                            val label = stringResource(studies[index.coerceIn(studies.indices)].first)
                            PrintStudy(index, frame.semantics { contentDescription = label })
                        }
                    }
                    val prompt = if (currentWork == null) stringResource(currentStudy.second)
                        else detail?.value?.prompt.orEmpty()
                    Column(Modifier.padding(horizontal = 30.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(currentWork?.title ?: stringResource(currentStudy.first), Modifier.weight(1f),
                                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            IconButton(enabled = pager.currentPage > 0, onClick = {
                                scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
                            }) { Icon(Icons.Outlined.ChevronLeft, stringResource(R.string.discover_previous_work)) }
                            IconButton(enabled = pager.currentPage < pager.pageCount - 1, onClick = {
                                scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                            }) { Icon(Icons.Outlined.ChevronRight, stringResource(R.string.discover_next_work)) }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(currentWork?.excerpt ?: prompt, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.bodyLarge)
                        TextButton(enabled = prompt.isNotBlank(), onClick = { context.copyPrompt(prompt)
                            copied = true }) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (copied) R.string.discover_copied else R.string.discover_copy))
                        }
                    }
                } else {
                    val covers = resource(coverVersion) { loadCovers() }.value.orEmpty()
                    val useIds = listOf("portraits", "fashion", "illustration", "product-ads", "short-films", "travel")
                    Spacer(Modifier.height((availableHeight * .035f).coerceIn(8.dp, 32.dp)))
                    Text(stringResource(R.string.discover_choose), Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.Serif)
                    val rows = interestLabels.entries.chunked(if (LocalDensity.current.fontScale >= 1.5f) 1 else 2)
                    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rows.forEachIndexed { rowIndex, entries ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                entries.forEachIndexed { columnIndex, entry ->
                                    val index = rowIndex * rows.first().size + columnIndex
                                    val active = entry.key in selected
                                    val selectable = active || selected.size < 3
                                    val shape = RoundedCornerShape(12.dp)
                                    Column(Modifier.weight(1f).clip(shape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .then(if (active) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier)
                                        .toggleable(active, enabled = selectable, role = Role.Checkbox) {
                                            selected = if (active) selected - entry.key else selected + entry.key
                                        }) {
                                        Box(Modifier.fillMaxWidth().height((availableHeight * .145f).coerceIn(54.dp, 124.dp)).clipToBounds()) {
                                            val frame = Modifier.fillMaxSize().graphicsLayer { alpha = if (selectable) 1f else .45f }
                                            PrintStudy(if (index < 3) index + 6 else index, frame)
                                            covers[useIds[index]]?.let { url ->
                                                AsyncImage(url, null, frame, contentScale = ContentScale.Crop)
                                            }
                                            if (active) Icon(Icons.Outlined.CheckCircle, null,
                                                Modifier.align(Alignment.TopEnd).padding(5.dp), tint = Color.White)
                                        }
                                        Text(stringResource(entry.value), Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                            style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (step == 1) Text(stringResource(R.string.discover_select_three, selected.size),
                    Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelMedium)
                Button(onClick = { if (step == 0) step = 1 else onFinish(selected.toSet()) },
                    enabled = step == 0 || selected.size == 3, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(if (step == 0) R.string.discover_start else R.string.discover_enter))
                }
            }
        }
    }
}

/** Original geometric prints. The first-run tour works offline and needs no downloaded artwork. */
@Composable
private fun PrintStudy(index: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.drawWithCache {
        // The same stock and ink grain stays tied to the print while the pager moves.
        val random = Random(5101 + index)
        val ink = List(840) { Offset(random.nextFloat() * size.width, random.nextFloat() * size.height) }
        val paper = List(640) { Offset(random.nextFloat() * size.width, random.nextFloat() * size.height) }
        val stroke = (.6.dp).toPx()
        onDrawWithContent {
            drawContent()
            drawPoints(ink, PointMode.Points, Color.Black.copy(alpha = .14f), strokeWidth = stroke)
            drawPoints(paper, PointMode.Points, Color.White.copy(alpha = .24f), strokeWidth = stroke)
        }
    }) {
        val w = size.width
        val h = size.height
        when (index) {
            0 -> {
                drawRect(Color(0xFFF3D7B1))
                drawCircle(Color(0xFFDC573D), .15f * w, Offset(.7f * w, .37f * h))
                ridge(Color(0xFF9C98AC), floatArrayOf(0f,.69f,.08f,.62f,.14f,.54f,.19f,.53f,.26f,.39f,.3f,.44f,.33f,.45f,.45f,.61f,.54f,.65f,.64f,.62f,.73f,.52f,.81f,.53f,.88f,.60f,1f,.63f))
                ridge(Color(0xFF5E6784), floatArrayOf(0f,.76f,.09f,.69f,.14f,.70f,.19f,.65f,.29f,.73f,.34f,.70f,.44f,.58f,.48f,.55f,.54f,.48f,.61f,.56f,.67f,.59f,.76f,.71f,.85f,.65f,.91f,.63f,1f,.59f))
                ridge(Color(0xFF293952), floatArrayOf(0f,.87f,.12f,.85f,.18f,.81f,.27f,.79f,.33f,.80f,.43f,.86f,.52f,.82f,.58f,.81f,.68f,.78f,.76f,.77f,.85f,.72f,.93f,.73f,1f,.76f))
            }
            1 -> {
                drawRect(Color(0xFF254885))
                repeat(25) { ring -> drawCircle(Color(0xFFEBDFBF), (ring + 1) * w * .041f,
                    Offset(w * .70f, h * .34f), style = Stroke(width = w * .007f)) }
            }
            2 -> {
                drawRect(Color(0xFF3A2436))
                val colors = listOf(Color(0xFF994E42), Color(0xFFCB795F), Color(0xFFEBB397), Color(0xFFF5D1BA))
                for ((layer, color) in colors.withIndex()) {
                    val radius = w * (.43f - .078f * layer)
                    val center = Offset(w * .56f, h * (.70f + .045f * layer))
                    drawCircle(color, radius, center)
                    drawRect(color, Offset(center.x - radius, center.y), Size(radius * 2f, h - center.y))
                }
            }
            3 -> {
                drawRect(Color(0xFFB5BBB4))
                drawOval(Color(0xFF778378), Offset(w*.24f,h*.78f), Size(w*.61f,h*.12f))
                drawRoundRect(Color(0xFF364D43), Offset(w*.37f,h*.22f), Size(w*.28f,h*.57f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w*.045f))
                drawRect(Color(0xFFDFD7AD),Offset(w*.37f,h*.46f), Size(w*.28f,h*.18f))
            }
            4 -> {
                drawRect(Color(0xFF332B39))
                repeat(8) { i ->
                    drawLine(Color(0xFFD28C70), Offset(w*.46f,h*.53f), Offset(w*(i-2)*.4f,h),
                        strokeWidth = w*.018f)
                }
                drawCircle(Color(0xFFE8AC8B),w*.096f,Offset(w*.46f,h*.35f))
            }
            6 -> {
                drawRect(Color(0xFFD6C2B8))
                drawOval(Color(0xFF76575B),Offset(w*.28f,-h*.12f), Size(w*.43f,h*1.05f))
                drawOval(Color(0xFFE6AA85),Offset(w*.36f,h*.03f), Size(w*.32f,h*.76f))
                drawArc(Color(0xFF63464B), 195f, 180f, true, Offset(w*.31f,-h*.17f), Size(w*.44f,h*.7f))
                drawOval(Color(0xFF696C81), Offset(w*.15f,h*.76f), Size(w*.78f,h*.7f))
            }
            7 -> {
                drawRect(Color(0xFFB3C8BF))
                ridge(Color(0xFF4A716C),floatArrayOf(.2f,1f,.31f,.21f,.46f,.08f,.53f,.22f,.61f,.08f,.75f,.22f,.84f,1f))
                drawLine(Color(0xFFE6C4A0),Offset(.47f*w,.12f*h),Offset(.60f*w,h),w*.025f)
            }
            8 -> {
                drawRect(Color(0xFFE7C698))
                drawCircle(Color(0xFFD77B65),w*.16f,Offset(.37f*w,.41f*h))
                drawCircle(Color(0xFF4C777B),w*.13f,Offset(.64f*w,.64f*h))
                repeat(4) { row -> drawLine(Color(0xFF53435E),Offset(.20f*w,(.23f+row*.13f)*h),
                    Offset(.76f*w,(.32f+row*.13f)*h), w*.013f) }
            }
            else -> {
                drawRect(Color(0xFFB7D6D1))
                ridge(Color(0xFF749BA0),floatArrayOf(0f,.66f,.24f,.35f,.49f,.68f,.79f,.26f,1f,.48f))
                ridge(Color(0xFF355C69),floatArrayOf(0f,.73f,.26f,.53f,.44f,.68f,.67f,.47f,1f,.64f))
                drawRect(Color(0xFF85BDB9),Offset(0f,.74f*h),Size(w,.26f*h))
            }
        }
    }
}

private fun DrawScope.ridge(color: Color, points: FloatArray) {
    val path = Path().apply {
        moveTo(0f, size.height)
        for (i in points.indices step 2) lineTo(points[i] * size.width, points[i+1] * size.height)
        lineTo(size.width,size.height)
        close()
    }
    drawPath(path, color)
}
