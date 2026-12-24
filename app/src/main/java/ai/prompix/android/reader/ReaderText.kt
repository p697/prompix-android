package ai.prompix.android.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.prompix.android.R
import ai.prompix.android.letter.PageText
import ai.prompix.android.letter.pagePiece
import kotlinx.coroutines.delay

/** Dense scripts need more air between their lines than Latin letters. */
internal enum class Script { Latin, Han, Hangul;
    companion object {
        fun of(text: String): Script {
            var han = 0; var hangul = 0; var others = 0
            for (c in text.take(400)) when (c) {
                in '\u3040'..'\u30FF', in '\u3400'..'\u9FFF' -> han++
                in '\uAC00'..'\uD7AF' -> hangul++
                else -> if (c.isLetter()) others++
            }
            // One such sign says about as much as a few letters.
            return if ((han + hangul) * 3 < others || han + hangul == 0) Latin else if (hangul >= han) Hangul else Han
        }
    }
}

@Composable
internal fun readerPromptStyle(script: Script = Script.Latin) = MaterialTheme.typography.bodyLarge.copy(
    fontFamily = if (script == Script.Hangul) FontFamily.SansSerif else FontFamily.Serif, fontSize = 17.sp,
    lineHeight = if (script == Script.Latin) 27.5.sp else 32.sp
)

@Composable
internal fun readerTitleStyle(title: String): TextStyle {
    val dense = Script.of(title) != Script.Latin
    return MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Medium,
        fontSize = if (dense) 27.sp else 25.sp, lineHeight = if (dense) 39.sp else 34.sp)
}

/** Room for the prompt on clean paper. Its lines are drawn only when the words are a second late. */
@Composable
internal fun ReaderPromptPlaceholder(script: Script) {
    val late = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(1000); late.animateTo(1f, tween(240)) }
    val lineHeight = with(LocalDensity.current) { readerPromptStyle(script).lineHeight.toDp() }
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = .09f)
    Column(Modifier.fillMaxWidth().progressSemantics().graphicsLayer { alpha = late.value }) {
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
        PageText(stringResource(R.string.reader_information), style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (!credit.isNullOrBlank()) PageText(credit, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null,
            Modifier.size(20.dp).pagePiece(), tint = colors.onSurfaceVariant)
    }
}
