package com.neutrino.slides.ui.editor

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.FormatColorText
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Interests
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.neutrino.shared.android.security.AppLock
import com.neutrino.slides.core.deck.PptxCodec
import com.neutrino.slides.core.deck.SlideDeck
import com.neutrino.slides.core.deck.SlideElement
import com.neutrino.slides.core.editor.SlideEditor
import com.neutrino.slides.core.editor.SlideGeometry
import com.neutrino.slides.core.model.SlideItem
import com.neutrino.slides.graph
import com.neutrino.slides.ui.PageBar
import com.neutrino.slides.ui.SlidesStyle
import com.neutrino.slides.ui.Unavailable
import com.neutrino.slides.ui.formatDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** What is open over the editor. */
internal sealed class EditorDialog {
    data class Text(val id: String) : EditorDialog()
    object TextColor : EditorDialog()
    object Highlight : EditorDialog()
    object Fill : EditorDialog()
    object Stroke : EditorDialog()
    object Font : EditorDialog()
    object Shapes : EditorDialog()
    object ChangeShape : EditorDialog()
    object Layouts : EditorDialog()
    object Themes : EditorDialog()
    object Background : EditorDialog()
    object Transition : EditorDialog()
}

/**
 * One presentation: the slide, a format bar for what is selected, notes and the other slides under it.
 * Every edit goes through [SlideEditor], which records it for undo and saves it under the version the
 * deck was loaded at. Offline, the device's last copy opens read-only.
 */
@Composable
fun EditorScreen(item: SlideItem, onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val autoSave by graph.prefs.autoSaveSeconds.collectAsState()
    val editor = remember(item.id) {
        SlideEditor(item, graph.content, graph.scope, autosaveDelayMs = autoSave * 1000L, onSaved = { r ->
            graph.drive.presentationWasSaved(item.id, r.sizeBytes, r.updatedAt, r.contentVersion)
        })
    }
    val deck by editor.deck.collectAsState()
    val index by editor.slideIndex.collectAsState()
    val elementId by editor.elementId.collectAsState()
    val info by editor.info.collectAsState()
    val loading by editor.isLoading.collectAsState()
    val loadError by editor.loadError.collectAsState()
    val saving by editor.isSaving.collectAsState()
    val unsaved by editor.hasUnsavedChanges.collectAsState()
    val saveError by editor.saveError.collectAsState()
    val conflict by editor.conflict.collectAsState()
    val offlineAt by editor.offlineCopyAt.collectAsState()
    val undoName by editor.undoName.collectAsState()
    val redoName by editor.redoName.collectAsState()
    val online by graph.isOnline.collectAsState()
    val snap by graph.prefs.snapStep.collectAsState()
    val guides by graph.prefs.guides.value.collectAsState()
    val showNotes by graph.prefs.notes.value.collectAsState()
    val showThumbnails by graph.prefs.thumbnails.value.collectAsState()
    val locked by AppLock.locked.collectAsState()
    var dialog by remember { mutableStateOf<EditorDialog?>(null) }
    var presenting by remember { mutableStateOf(false) }

    LaunchedEffect(item.id) { editor.load() }
    // The device's copy gives way to the real one as soon as there is a connection.
    LaunchedEffect(online) { if (online && offlineAt != null) editor.reload() }
    // Leaving: what is unsaved is saved on the app's scope, which outlives this screen.
    DisposableEffect(Unit) { onDispose { editor.cancelAutosave(); graph.scope.launch { editor.save() } } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) graph.scope.launch { editor.save() } }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val shown = deck
    val slide = shown?.slides?.getOrNull(index)
    val editable = info != null && editor.isEditable

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
        PageBar(info?.name?.let(PptxCodec::strippingExtension) ?: item.displayName, onBack) {
            if (editable) {
                IconButton(onClick = { editor.undo() }, enabled = undoName != null) { Icon(Icons.AutoMirrored.Filled.Undo, undoName?.let { "Undo $it" } ?: "Undo") }
                IconButton(onClick = { editor.redo() }, enabled = redoName != null) { Icon(Icons.AutoMirrored.Filled.Redo, redoName?.let { "Redo $it" } ?: "Redo") }
            }
            if (shown != null) {
                IconButton(onClick = { presenting = true }) { Icon(Icons.Filled.PlayArrow, "Present") }
                MoreMenu(editor, editable, index, shown.slides.size, context) { dialog = it }
            }
        }

        when {
            loadError != null -> Unavailable(Icons.Filled.Warning, "Couldn’t open this presentation", loadError!!, "Retry") { scope.launch { editor.load() } }
            shown == null || slide == null || loading -> Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
            else -> {
                offlineAt?.let { Banner("Offline copy from ${formatDateTime(it)} — read only.", true, "Reload" to { scope.launch { editor.reload() } }) }
                if (offlineAt == null && !editable) Banner("Read only — you can view this presentation but not edit it.", false)
                if (conflict != null) Banner("This presentation changed on another device since it was opened.", true,
                    "Use Theirs" to { scope.launch { editor.reload() } }, "Keep Mine" to { editor.keepMine() })

                SlideCanvas(slide, shown, elementId, editable, snap.toDouble(), guides,
                    onSelect = { editor.select(it) }, onEditText = { dialog = EditorDialog.Text(it) },
                    onChange = { before, after -> editor.replace(before.id, after, if (sized(before, after)) "Resize" else "Move") },
                    onNudge = { id, dx, dy -> editor.nudge(dx, dy, id) }, onScale = { id, by -> slide.element(id)?.let { e -> e.frame?.let { editor.replace(id, e.withFrame(SlideGeometry.scale(it, by)), "Resize") } } },
                    onDelete = { editor.select(it); editor.deleteElement() },
                    modifier = Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp))

                if (editable) FormatBar(editor, slide.element(elementId)) { dialog = it }
                if (showNotes) Notes(slide.id, slide.notes, editable) { id, text -> editor.setNotes(text, id) }
                if (showThumbnails) Thumbnails(shown, index, editable, onSelect = { editor.selectSlide(it) }, onAdd = { editor.addSlide() })
                StatusLine("Slide ${index + 1} of ${shown.slides.size}", when {
                    saving -> "Saving…"
                    saveError != null -> "Save failed: $saveError"
                    conflict != null -> "Not saved — changed elsewhere"
                    unsaved -> "Edited"
                    offlineAt != null -> "Offline"
                    else -> "Saved"
                }, saveError != null || conflict != null)
            }
        }
    }

    if (shown != null) dialog?.let { EditorDialogs(it, editor, shown, slide) { dialog = null } }
    // A window of its own, so it would show over the lock screen.
    if (presenting && shown != null && !locked) Presenter(shown, index) { at -> presenting = false; editor.selectSlide(at) }
}

private fun sized(before: SlideElement, after: SlideElement): Boolean {
    val (a, b) = (before.frame ?: return false) to (after.frame ?: return false)
    return kotlin.math.abs(a.w - b.w) > 1e-6 || kotlin.math.abs(a.h - b.h) > 1e-6
}

@Composable
private fun Banner(message: String, warning: Boolean, vararg actions: Pair<String, () -> Unit>) {
    Surface(color = if (warning) SlidesStyle.warning.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
            for ((label, action) in actions) TextButton(onClick = action) { Text(label) }
        }
    }
}

@Composable
private fun StatusLine(position: String, status: String, failed: Boolean) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(position, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(status, if (failed) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier, style = MaterialTheme.typography.labelSmall,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ── Formatting ──────────────────────────────────────────────────────────────────────────────────

/** Nothing selected: what can be put on the slide. Something selected: what can be done with it. */
@Composable
private fun FormatBar(editor: SlideEditor, element: SlideElement?, onDialog: (EditorDialog) -> Unit) {
    Surface(tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (element == null) {
                TextButton(onClick = { editor.addText() }) { Text("Text Box") }
                TextButton(onClick = { onDialog(EditorDialog.Shapes) }) { Text("Shape") }
                TextButton(onClick = { editor.addLine() }) { Text("Line") }
                TextButton(onClick = { editor.addLine("triangle") }) { Text("Arrow") }
                TextButton(onClick = { onDialog(EditorDialog.Layouts) }) { Text("Layout") }
                TextButton(onClick = { onDialog(EditorDialog.Background) }) { Text("Background") }
                return@Row
            }
            if (element.isText) {
                val style = element.style
                Button(Icons.Filled.Edit, "Edit Text") { onDialog(EditorDialog.Text(element.id)) }
                TextButton(onClick = { editor.setFontSize(style.fontSize - 2) }) { Text("A−", Modifier.semantics { contentDescription = "Smaller text" }) }
                Text("%.0f".format(style.fontSize), Modifier.semantics { contentDescription = "Text size %.0f".format(style.fontSize) }, style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = { editor.setFontSize(style.fontSize + 2) }) { Text("A+", Modifier.semantics { contentDescription = "Larger text" }) }
                Toggle(Icons.Filled.FormatBold, "Bold", style.bold) { editor.setStyle("Bold", "bold" to it) }
                Toggle(Icons.Filled.FormatItalic, "Italic", style.italic) { editor.setStyle("Italic", "italic" to it) }
                Toggle(Icons.Filled.FormatUnderlined, "Underline", style.underline) { editor.setStyle("Underline", "underline" to it) }
                Button(Icons.Filled.FormatColorText, "Text Colour") { onDialog(EditorDialog.TextColor) }
                Button(Icons.Filled.BorderColor, "Highlight") { onDialog(EditorDialog.Highlight) }
                Toggle(Icons.AutoMirrored.Filled.FormatAlignLeft, "Align Left", style.align == "left") { editor.setStyle("Align Left", "align" to "left") }
                Toggle(Icons.Filled.FormatAlignCenter, "Align Centre", style.align == "center") { editor.setStyle("Align Centre", "align" to "center") }
                Toggle(Icons.AutoMirrored.Filled.FormatAlignRight, "Align Right", style.align == "right") { editor.setStyle("Align Right", "align" to "right") }
                Toggle(Icons.AutoMirrored.Filled.FormatListBulleted, "Bulleted List", style.isBulleted) { editor.setStyle("Bulleted List", "listType" to if (it) "bullet" else null) }
                Toggle(Icons.Filled.FormatListNumbered, "Numbered List", style.isNumbered) { editor.setStyle("Numbered List", "listType" to if (it) "numbered" else null) }
                Button(Icons.Filled.FormatSize, "Font and Spacing") { onDialog(EditorDialog.Font) }
            }
            if (element.isShape) {
                Button(Icons.Filled.FormatColorFill, "Fill") { onDialog(EditorDialog.Fill) }
                Button(Icons.Filled.Interests, "Change Shape") { onDialog(EditorDialog.ChangeShape) }
            }
            if (element.isShape || element.isLine) Button(Icons.Filled.BorderColor, if (element.isLine) "Line Style" else "Border") { onDialog(EditorDialog.Stroke) }
            var arranging by remember { mutableStateOf(false) }
            Box {
                Button(Icons.Filled.Layers, "Arrange") { arranging = true }
                DropdownMenu(arranging, { arranging = false }) {
                    fun act(f: () -> Unit) { arranging = false; f() }
                    DropdownMenuItem(text = { Text("Bring to Front") }, onClick = { act { editor.arrange(true, allTheWay = true) } })
                    DropdownMenuItem(text = { Text("Bring Forward") }, onClick = { act { editor.arrange(true) } })
                    DropdownMenuItem(text = { Text("Send Backward") }, onClick = { act { editor.arrange(false) } })
                    DropdownMenuItem(text = { Text("Send to Back") }, onClick = { act { editor.arrange(false, allTheWay = true) } })
                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { act { editor.duplicateElement() } })
                }
            }
            Button(Icons.Filled.Delete, "Delete ${element.displayName}") { editor.deleteElement() }
        }
    }
}

@Composable
private fun Button(icon: ImageVector, label: String, onClick: () -> Unit) = IconButton(onClick = onClick) { Icon(icon, label) }

/** A toggle in the semantics too, so that a screen reader says whether it is on. */
@Composable
private fun Toggle(icon: ImageVector, label: String, on: Boolean, onChange: (Boolean) -> Unit) = IconToggleButton(on, onChange,
    colors = IconButtonDefaults.iconToggleButtonColors(checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer, checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer)) {
    Icon(icon, label)
}

// ── Notes and the other slides ──────────────────────────────────────────────────────────────────

/** Becomes an edit when typing pauses, the field is left or another slide shows; not with every letter. */
@Composable
private fun Notes(slideId: String, notes: String, editable: Boolean, onChange: (slideId: String, String) -> Unit) {
    val field = remember(slideId, notes) { mutableStateOf(notes) }
    DisposableEffect(field) { onDispose { if (field.value != notes) onChange(slideId, field.value) } }
    LaunchedEffect(field, field.value) { delay(1000); if (field.value != notes) onChange(slideId, field.value) }
    OutlinedTextField(field.value, { field.value = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).heightIn(max = 120.dp)
        .onFocusChanged { if (!it.isFocused && field.value != notes) onChange(slideId, field.value) },
        readOnly = !editable, label = { Text("Speaker notes") }, textStyle = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Thumbnails(deck: SlideDeck, index: Int, editable: Boolean, onSelect: (Int) -> Unit, onAdd: () -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(index) { if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.animateScrollToItem(index) }
    LazyRow(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow), state, contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp, 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(deck.slides, key = { _, s -> s.id }) { i, slide ->
            val on = i == index
            Box(Modifier.border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                .clickable { onSelect(i) }.semantics { contentDescription = "Slide ${i + 1}: ${slide.title ?: "no text"}"; selected = on }) {
                SlideView(slide, deck, Modifier.height(56.dp), label = null)
            }
        }
        if (editable) item { IconButton(onClick = onAdd) { Icon(Icons.Filled.Add, "New Slide") } }
    }
}

// ── The menu ────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun MoreMenu(editor: SlideEditor, editable: Boolean, index: Int, count: Int, context: Context, onDialog: (EditorDialog) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "More") }
        DropdownMenu(open, { open = false }) {
            fun act(f: () -> Unit) { open = false; f() }
            if (editable) {
                DropdownMenuItem(text = { Text("New Slide") }, onClick = { act { editor.addSlide() } })
                DropdownMenuItem(text = { Text("Duplicate Slide") }, onClick = { act { editor.duplicateSlide() } })
                DropdownMenuItem(text = { Text("Move Slide Earlier") }, enabled = index > 0, onClick = { act { editor.moveSlide(index - 1) } })
                DropdownMenuItem(text = { Text("Move Slide Later") }, enabled = index < count - 1, onClick = { act { editor.moveSlide(index + 1) } })
                DropdownMenuItem(text = { Text("Delete Slide", color = if (count > 1) MaterialTheme.colorScheme.error else Color.Unspecified) }, enabled = count > 1, onClick = { act { editor.deleteSlide() } })
                HorizontalDivider()
                DropdownMenuItem(text = { Text("Layout…") }, onClick = { act { onDialog(EditorDialog.Layouts) } })
                DropdownMenuItem(text = { Text("Theme…") }, onClick = { act { onDialog(EditorDialog.Themes) } })
                DropdownMenuItem(text = { Text("Background…") }, onClick = { act { onDialog(EditorDialog.Background) } })
                DropdownMenuItem(text = { Text("Transition…") }, onClick = { act { onDialog(EditorDialog.Transition) } })
                HorizontalDivider()
            }
            val prefs = context.graph.prefs
            val notesShown by prefs.notes.value.collectAsState()
            DropdownMenuItem(text = { Text(if (notesShown) "Hide Speaker Notes" else "Show Speaker Notes") }, onClick = { act { prefs.notes.set(!notesShown) } })
            DropdownMenuItem(text = { Text("Send a Copy…") }, onClick = { act { sendCopy(context, editor) } })
        }
    }
}

/** The decrypted .pptx, written to the share cache (cleared at sign-out) and handed to the system share sheet. */
private fun sendCopy(context: Context, editor: SlideEditor) {
    val bytes = editor.exported() ?: return
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val name = editor.title.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "Presentation" }
    val file = File(dir, PptxCodec.withExtension(name)).apply { writeBytes(bytes) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType(PptxCodec.MIME_TYPE).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Send a Copy"))
}
