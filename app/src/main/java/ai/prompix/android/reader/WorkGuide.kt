package ai.prompix.android.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import ai.prompix.android.R
import ai.prompix.android.data.FilledTemplate
import ai.prompix.android.data.Variable
import ai.prompix.android.data.WorkGuide
import ai.prompix.android.letter.PageText
import ai.prompix.android.letter.pagePiece

@Composable
internal fun MaterialRequirement(guide: WorkGuide) {
    val resource = when (guide.inputType) {
        null -> return
        "person-photo" -> R.string.guide_face
        "product" -> R.string.guide_product
        "reference" -> R.string.guide_reference
        "frame" -> R.string.guide_frame
        "video" -> R.string.guide_video
        "logo" -> R.string.guide_logo
        else -> R.string.guide_other
    }
    PageText(stringResource(if (guide.optional) R.string.guide_optional else R.string.guide_required, stringResource(resource)),
        style = MaterialTheme.typography.labelLarge)
}

private val background = Regex("(?:背景|background)\\s*[:：]\\s*$", RegexOption.IGNORE_CASE)

@Composable
private fun Variable.name(source: String) = stringResource(when (role) {
    "subject" -> R.string.guide_subject
    "scene" -> if (background.containsMatchIn(source.substringBefore(key).takeLast(32))) R.string.guide_background else R.string.guide_scene
    "color" -> R.string.guide_color
    "style" -> R.string.guide_style
    "light" -> R.string.guide_light
    "weather" -> R.string.guide_weather
    else -> R.string.guide_time
})

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditPoints(template: FilledTemplate, onEdit: (Int) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().pagePiece(grows = true), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        template.variables.forEachIndexed { index, variable ->
            OutlinedButton(onClick = { onEdit(index) }, shape = RectangleShape, contentPadding = PaddingValues(horizontal = 14.dp)) {
                Text(stringResource(R.string.guide_edit, variable.name(template.source)))
            }
        }
    }
}

@Composable
internal fun QuickEditor(template: FilledTemplate, index: Int, writer: WriterModel, modifier: Modifier) {
    val field = template.variables.getOrNull(index) ?: template.variables.first()
    var input by remember(writer.session, field.key) { mutableStateOf(template.values[field.key].orEmpty()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    val colors = MaterialTheme.colorScheme
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(input, {
            input = it.take(500)
            writer.fill(field.key, input)
        }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text(field.name(template.source)) },
            placeholder = { Text(field.key) }, supportingText = { if (input.isNotEmpty()) Text(field.key) })
        val before = template.source.substringBefore(field.key)
        val after = template.source.substringAfter(field.key)
        val context = buildAnnotatedString {
            if (before.length > 80) append("…")
            append(ai.prompix.android.data.fillPrompt(before.takeLast(80), template.values))
            withStyle(SpanStyle(background = colors.inverseSurface, color = colors.inverseOnSurface)) {
                append(template.values[field.key] ?: field.key)
            }
            append(ai.prompix.android.data.fillPrompt(after.take(100), template.values))
            if (after.length > 100) append("…")
        }
        Text(context, style = readerPromptStyle(Script.of(template.source)))
    }
}
