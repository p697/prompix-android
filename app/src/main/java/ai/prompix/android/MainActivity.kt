package ai.prompix.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.map
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import ai.prompix.android.data.PrompixRepository
import ai.prompix.android.data.Work
import ai.prompix.android.discover.Explore
import ai.prompix.android.discover.DailyIssueScreen
import ai.prompix.android.reader.Reader
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<String?>(null)
    private val repository get() = (application as PrompixApplication).repository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = android.graphics.Color.TRANSPARENT
        val style = SystemBarStyle.auto(transparent, transparent)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        if (savedInstanceState == null) accept(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    repository.syncRemovals()
                    repository.refreshSavedPreviews()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.w("Prompix", "Catalogue refresh failed: " + error.javaClass.simpleName)
                    // The next foreground visit resumes from the last committed checkpoint.
                }
            }
        }
        val hinge = WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this).map { layout ->
            layout.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull {
                it.isSeparating && it.orientation == FoldingFeature.Orientation.VERTICAL
            }?.bounds
        }
        setContent {
            val separatingHinge by hinge.collectAsStateWithLifecycle(initialValue = null)
            var appearance by remember { mutableStateOf(getSharedPreferences("explore", MODE_PRIVATE).getString("theme", "system") ?: "system") }
            PrompixTheme(appearance, onDarkChanged = { dark ->
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                        Gallery(repository, incoming, separatingHinge, { incoming = null }, { appearance = it })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        accept(intent)
    }

    private fun accept(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        incoming = intent.dataString?.let(::galleryRouteFromLink)
    }
}

@Composable
private fun Gallery(repository: PrompixRepository, incoming: String?, hinge: android.graphics.Rect?, consume: () -> Unit, onTheme: (String) -> Unit) {
    var stack by rememberSaveable { mutableStateOf<List<String>>(arrayListOf("gallery")) }
    val cards = remember { mutableStateMapOf<String, Work>() }
    fun open(id: String, version: String? = null) {
        val route = if (version == null) "work/$id" else "work/$id/$version"
        if (stack.last() != route) stack = ArrayList(stack.filter { it != route } + route)
    }
    fun show(work: Work) {
        cards[work.id] = work
        open(work.id)
    }
    fun back() {
        if (stack.size > 1) stack = ArrayList(stack.dropLast(1))
    }
    LaunchedEffect(incoming) { if (incoming != null) { if (stack.last() != incoming) stack = ArrayList(stack.filter { it != incoming } + incoming); consume() } }
    LaunchedEffect(stack) {
        val active = stack.drop(1).map { it.substringAfter('/').substringBefore('/') }.toSet()
        cards.keys.retainAll(active)
    }
    var leftInWindow by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { leftInWindow = it.positionInWindow().x }) {
        val density = LocalDensity.current
        val left = hinge?.let { with(density) { (it.left - leftInWindow).toDp() } }
        val gap = hinge?.let { with(density) { it.width().toDp() } } ?: 0.dp
        val canSplitAtHinge = left != null && left >= 280.dp && maxWidth - left - gap >= 280.dp
        val wide = canSplitAtHinge || maxWidth >= 840.dp
        val split = if (canSplitAtHinge && left != null) {
            if (LocalLayoutDirection.current == LayoutDirection.Rtl) maxWidth - left - gap else left
        } else null
        val strategy = remember(wide, split, gap) { GalleryLayout(wide, split, gap) }
        NavDisplay(backStack = stack, onBack = ::back, sceneStrategy = strategy, entryProvider = { route ->
            if (route == "gallery") {
                NavEntry(route) {
                    Explore(repository, ::show, onTheme) { work, version -> cards[work.id] = work; open(work.id, version) }
                }
            } else if (route.startsWith("daily/")) {
                NavEntry(route) { DailyIssueScreen(repository, route.substringAfter('/'), ::back, ::show) }
            } else {
                val id = route.substringAfter('/').substringBefore('/')
                val version = route.split('/').getOrNull(2)
                NavEntry(route) {
                    val card = cards[id] ?: Work(id = id)
                    Reader(card, repository, ::back, ::show, initialVersionId = version)
                }
            }
        })
    }
}
