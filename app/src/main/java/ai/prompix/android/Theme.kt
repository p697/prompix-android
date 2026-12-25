package ai.prompix.android

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal val PaperBackground = Color(0xFFFAFAF9)
internal val GraphiteBackground = Color(0xFF1E1E20)
internal val DarkroomBackground = Color(0xFF0B0B0C)

/** Paper is cut straight. */
private val SquareShapes = RoundedCornerShape(0.dp).let { Shapes(it, it, it, it, it) }

@Composable
fun PrompixTheme(appearance: String, onDarkChanged: (Boolean) -> Unit, content: @Composable () -> Unit) {
    val dark = when (appearance) {
        "paper" -> false
        "graphite", "darkroom" -> true
        else -> isSystemInDarkTheme()
    }
    val black = appearance == "darkroom"
    val paper = if (!dark) PaperBackground else if (black) DarkroomBackground else GraphiteBackground
    val surface = Color(if (!dark) 0xFFFFFFFF else if (black) 0xFF18181A else 0xFF2B2B2E)
    val soft = Color(if (!dark) 0xFFEDEDEB else if (black) 0xFF1E1E20 else 0xFF313134)
    val ink = Color(if (dark) 0xFFF4F4F1 else 0xFF141415)
    val muted = Color(if (!dark) 0xFF62625F else if (black) 0xFFAAAAA6 else 0xFFB3B3AF)
    val line = Color(if (!dark) 0xFFE0E0DD else if (black) 0xFF2A2A2C else 0xFF3A3A3D)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = ink, onPrimary = paper, primaryContainer = soft, onPrimaryContainer = ink,
        secondary = muted, onSecondary = paper, secondaryContainer = soft, onSecondaryContainer = ink,
        tertiary = ink, onTertiary = paper, tertiaryContainer = soft, onTertiaryContainer = ink,
        background = paper, onBackground = ink, surface = paper, onSurface = ink,
        surfaceVariant = soft, onSurfaceVariant = muted, surfaceTint = ink, outline = muted, outlineVariant = line,
        surfaceDim = soft, surfaceBright = surface, surfaceContainerLowest = paper, surfaceContainerLow = surface,
        surfaceContainer = surface, surfaceContainerHigh = soft, surfaceContainerHighest = soft,
        inverseSurface = ink, inverseOnSurface = paper, inversePrimary = paper
    )
    LaunchedEffect(dark) { onDarkChanged(dark) }
    MaterialTheme(colorScheme = scheme, shapes = SquareShapes, content = content)
}
