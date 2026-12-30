package com.neutrino.slides.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.neutrino.slides.core.deck.CssPaint
import com.neutrino.slides.core.deck.ShapeCatalog
import com.neutrino.slides.core.deck.Slide
import com.neutrino.slides.core.deck.SlideBackground
import com.neutrino.slides.core.deck.SlideDeck
import com.neutrino.slides.core.deck.SlideLayout
import com.neutrino.slides.core.deck.SlideTransition
import com.neutrino.slides.core.deck.TextStyle
import com.neutrino.slides.core.editor.SlideEditor
import com.neutrino.slides.graph
import com.neutrino.slides.ui.ActionRow
import com.neutrino.slides.ui.ChoiceRow
import com.neutrino.slides.ui.SwitchRow

@Composable
internal fun EditorDialogs(dialog: EditorDialog, editor: SlideEditor, deck: SlideDeck, slide: Slide?, onClose: () -> Unit) {
    val element = editor.selectedElement
    when (dialog) {
        is EditorDialog.Text -> {
            val text = slide?.element(dialog.id)
            if (text == null) onClose() else TextDialog(text.content, onClose) { editor.setText(dialog.id, it) }
        }
        EditorDialog.TextColor -> ColorSheet("Text Colour", element?.style?.color, deck, null, onClose) { editor.setStyle("Text Colour", "color" to it) }
        EditorDialog.Highlight -> ColorSheet("Highlight", element?.style?.backgroundColor, deck, "None", onClose) { editor.setStyle("Highlight", "backgroundColor" to it) }
        EditorDialog.Fill -> ColorSheet("Fill", element?.fill, deck, "None", onClose) { editor.setLook("Fill", "fill" to (it ?: "transparent")) }
        EditorDialog.Stroke -> StrokeSheet(editor, deck, onClose)
        EditorDialog.Font -> FontSheet(editor, onClose)
        EditorDialog.Shapes -> ShapeSheet(deck, null, onClose) { editor.addShape(it) }
        EditorDialog.ChangeShape -> ShapeSheet(deck, element?.shape, onClose) { editor.setLook("Change Shape", "shape" to it) }
        EditorDialog.Layouts -> Gallery("Layout", "Replaces what is on this slide.", SlideLayout.all, { it.name }, onClose,
            { layout -> Slide(id = layout.id, background = slide?.background ?: deck.theme.slideBackground, elements = layout.make(deck.theme, deck.masterForNewText)) to deck }) { editor.applyLayout(it) }
        EditorDialog.Themes -> {
            val graph = LocalContext.current.graph
            LaunchedEffect(Unit) { graph.loadThemes() }
            Gallery("Theme", "Changes the colours, font and background of every slide.", graph.allThemes, { it.name }, onClose, selected = { it == deck.theme },
                preview = { theme -> theme.applied(deck.copy(slides = listOfNotNull(deck.slides.firstOrNull()))).let { it.slides[0] to it } }) { editor.applyTheme(it) }
        }
        EditorDialog.Background -> BackgroundSheet(slide?.background, deck, onClose) { editor.setBackground(it) }
        EditorDialog.Transition -> Sheet("Transition", onClose) {
            for (t in SlideTransition.entries) Row(Modifier.fillMaxWidth().selectable(slide?.transition == t.stored, role = Role.RadioButton) { editor.setTransition(t); onClose() }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(slide?.transition == t.stored, null, Modifier.padding(12.dp))
                Text(t.title)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            Text(title, Modifier.padding(bottom = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun TextDialog(text: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Edit Text") },
        text = { OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp).focusRequester(focus), label = { Text("Text") }) },
        confirmButton = { TextButton(onClick = { onDone(value.text); onClose() }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

// ── Colours ─────────────────────────────────────────────────────────────────────────────────────

private val PALETTE = listOf(
    "#000000" to "Black", "#1f2937" to "Dark grey", "#6b7280" to "Grey", "#d1d5db" to "Light grey", "#ffffff" to "White", "#ef4444" to "Red", "#f97316" to "Orange", "#f59e0b" to "Amber",
    "#fef3c7" to "Cream", "#22c55e" to "Green", "#14532d" to "Dark green", "#06b6d4" to "Cyan", "#3b82f6" to "Blue", "#1e40af" to "Dark blue", "#4f46e5" to "Indigo", "#a855f7" to "Purple", "#ec4899" to "Pink",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatches(current: String?, deck: SlideDeck, onPick: (String) -> Unit) {
    val theme = deck.theme
    val colors = listOf(theme.primaryColor to "Theme primary", theme.accentColor to "Theme accent", theme.textColor to "Theme text", theme.backgroundColor to "Theme background") + PALETTE
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((css, name) in colors.distinctBy { it.first.lowercase() }) {
            val on = css.equals(current, ignoreCase = true)
            Box(Modifier.size(48.dp).clip(CircleShape).clickable { onPick(css) }.semantics { contentDescription = name; selected = on }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(if (on) 40.dp else 34.dp).clip(CircleShape).background(Color(CssPaint.color(css)?.argb ?: 0))
                    .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
            }
        }
    }
    var typed by remember(current) { mutableStateOf(current?.takeIf { it.startsWith("#") } ?: "") }
    val ok = CssPaint.color(typed) != null
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(typed, { typed = it.trim() }, Modifier.width(180.dp), label = { Text("Colour code") }, placeholder = { Text("#4f46e5") }, singleLine = true, isError = typed.isNotEmpty() && !ok)
        TextButton(onClick = { onPick(typed) }, enabled = ok) { Text("Use") }
    }
}

@Composable
private fun ColorSheet(title: String, current: String?, deck: SlideDeck, none: String?, onClose: () -> Unit, onPick: (String?) -> Unit) = Sheet(title, onClose) {
    if (none != null) TextButton(onClick = { onPick(null); onClose() }) { Text(none) }
    Swatches(current, deck) { onPick(it); onClose() }
}

/** Stays open: a border is a colour, a width and a pattern. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StrokeSheet(editor: SlideEditor, deck: SlideDeck, onClose: () -> Unit) {
    var element by remember { mutableStateOf(editor.selectedElement) }
    val e = element ?: return onClose()
    fun set(vararg changes: Pair<String, Any?>) { editor.setLook(if (e.isLine) "Line Style" else "Border", *changes); element = editor.selectedElement }
    Sheet(if (e.isLine) "Line Style" else "Border", onClose) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (w in listOf(0, 1, 2, 4, 8)) if (w > 0 || !e.isLine) FilterChip(e.strokeWidth == w.toDouble(), {
                // A border that had no colour would stay invisible.
                if (w > 0 && CssPaint.color(e.stroke) == null) set("strokeWidth" to w, "stroke" to deck.theme.textColor) else set("strokeWidth" to w)
            }, { Text(if (w == 0) "None" else "$w px") })
            for ((dash, label) in listOf(null to "Solid", "8 4" to "Dashed", "2 4" to "Dotted")) FilterChip(e.strokeDash == dash, { set("strokeDash" to dash) }, { Text(label) })
            if (e.isLine) for ((key, label) in listOf("startArrow" to "Arrow at start", "endArrow" to "Arrow at end")) {
                val on = (if (key == "startArrow") e.startArrow else e.endArrow).let { it != null && it != "none" }
                FilterChip(on, { set(key to if (on) "none" else "triangle") }, { Text(label) })
            }
        }
        Swatches(e.stroke, deck) { if (e.strokeWidth <= 0) set("stroke" to it, "strokeWidth" to 2) else set("stroke" to it) }
    }
}

@Composable
private fun FontSheet(editor: SlideEditor, onClose: () -> Unit) {
    var element by remember { mutableStateOf(editor.selectedElement) }
    val style = element?.takeIf { it.isText }?.style ?: return onClose()
    fun set(name: String, vararg changes: Pair<String, Any?>) { editor.setStyle(name, *changes); element = editor.selectedElement }
    Sheet("Font and Spacing", onClose) {
        ChoiceRow("Font", style.fontFamily, (TextStyle.FAMILIES + style.fontFamily).distinct(), { it }) { set("Font", "fontFamily" to it) }
        ChoiceRow("Size", style.fontSize, (listOf(12.0, 16.0, 20.0, 24.0, 28.0, 32.0, 40.0, 48.0, 64.0, 80.0, 96.0) + style.fontSize).distinct().sorted(), { "%.0f".format(it) }) { editor.setFontSize(it); element = editor.selectedElement }
        ChoiceRow("Line Spacing", style.lineHeight, (listOf(null, 1.0, 1.2, 1.5, 2.0) + style.lineHeight).distinct(), { it?.toString() ?: "Automatic" }) { set("Line Spacing", "lineHeight" to it) }
        ChoiceRow("Space Between Paragraphs", style.spaceAfter ?: 0.0, (listOf(0.0, 6.0, 12.0, 24.0) + (style.spaceAfter ?: 0.0)).distinct().sorted(), { if (it == 0.0) "None" else "%.0f".format(it) }) { set("Paragraph Spacing", "spaceAfter" to it.takeIf { v -> v > 0 }) }
        SwitchRow("Justify", style.align == "justify") { set("Justify", "align" to if (it) "justify" else "left") }
        SwitchRow("Strikethrough", style.strikethrough) { set("Strikethrough", "strikethrough" to it) }
        SwitchRow("Shadow", style.shadow) { set("Text Shadow", "shadow" to it) }
    }
}

// ── Galleries ───────────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShapeSheet(deck: SlideDeck, current: String?, onClose: () -> Unit, onPick: (String) -> Unit) = Sheet("Shapes", onClose) {
    val color = Color(CssPaint.color(deck.theme.primaryColor)?.argb ?: 0xFF4F46E5.toInt())
    for (group in ShapeCatalog.Group.entries) {
        Text(group.title, Modifier.padding(vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge)
        FlowRow {
            for (entry in ShapeCatalog.entries.filter { it.group == group }) Canvas(Modifier.size(56.dp).clickable { onPick(entry.key); onClose() }
                .semantics { contentDescription = entry.label; selected = entry.key == current }.padding(10.dp)) {
                drawPath(SlidePainter.path(entry.key, android.graphics.RectF(0f, 0f, size.width, size.height)).asComposePath(), color)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Gallery(title: String, note: String, choices: List<T>, name: (T) -> String, onClose: () -> Unit, preview: (T) -> Pair<Slide, SlideDeck>, selected: (T) -> Boolean = { false }, onPick: (T) -> Unit) = Sheet(title, onClose) {
    Text(note, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (choice in choices) {
            val (slide, deck) = remember(choice) { preview(choice) }
            val on = selected(choice)
            Column(Modifier.width(152.dp).clickable(onClickLabel = "Apply") { onPick(choice); onClose() }.semantics(mergeDescendants = true) { this.selected = on }) {
                SlideView(slide, deck, Modifier.fillMaxWidth().border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant), label = null)
                Text(name(choice), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackgroundSheet(current: SlideBackground?, deck: SlideDeck, onClose: () -> Unit, onPick: (SlideBackground) -> Unit) = Sheet("Background", onClose) {
    ActionRow("Use the Theme’s Background") { onPick(deck.theme.slideBackground); onClose() }
    Swatches(current?.value, deck) { onPick(SlideBackground.color(it)); onClose() }
    Text("Gradients", Modifier.padding(vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CssPaint.PRESET_GRADIENTS.forEachIndexed { i, css ->
            val on = current?.value == css
            SlideView(Slide(id = "g$i", background = SlideBackground.gradient(css)), deck, Modifier.width(96.dp).clickable { onPick(SlideBackground.gradient(css)); onClose() }
                .border(if (on) 3.dp else 0.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent).semantics { contentDescription = "Gradient ${i + 1}"; selected = on }, label = null)
        }
    }
}
