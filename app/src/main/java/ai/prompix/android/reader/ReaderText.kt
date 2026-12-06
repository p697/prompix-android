package ai.prompix.android.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.prompix.android.R

@Composable
internal fun readerPromptStyle() = MaterialTheme.typography.bodyLarge.copy(
    fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 25.sp
)

@Composable
internal fun ReaderPromptPlaceholder() {
    val lineHeight = with(LocalDensity.current) { readerPromptStyle().lineHeight.toDp() }
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = .09f)
    Column(Modifier.fillMaxWidth().progressSemantics()) {
        repeat(8) { line ->
            Box(Modifier.fillMaxWidth().height(lineHeight), contentAlignment = Alignment.CenterStart) {
                Spacer(Modifier.fillMaxWidth(when (line) { 7 -> .58f; 2, 5 -> .93f; else -> 1f })
                    .height(lineHeight * .4f).background(color, RoundedCornerShape(3.dp)))
            }
        }
    }
}

@Composable
internal fun ReaderDisclosure(credit: String?, expanded: Boolean, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = toggle)
        .semantics {
            if (expanded) collapse { toggle(); true } else expand { toggle(); true }
        }.padding(horizontal = 20.dp, vertical = 4.dp).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.reader_information), style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (!credit.isNullOrBlank()) Text(credit, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null,
            Modifier.size(20.dp), tint = colors.onSurfaceVariant)
    }
}

/** Soften the boundary without affecting measurement or intercepting gestures. */
internal fun Modifier.paperEdge(color: Color) = drawWithCache {
    val fade = Brush.verticalGradient(listOf(color.copy(alpha = 0f), color))
    onDrawBehind { drawRect(fade) }
}
