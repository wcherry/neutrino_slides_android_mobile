package com.neutrino.slides.core.editor

import com.neutrino.slides.core.api.SlidesApi
import com.neutrino.slides.core.deck.PptxCodec
import com.neutrino.slides.core.deck.ShapeCatalog
import com.neutrino.slides.core.deck.Slide
import com.neutrino.slides.core.deck.SlideBackground
import com.neutrino.slides.core.deck.SlideDeck
import com.neutrino.slides.core.deck.SlideElement
import com.neutrino.slides.core.deck.SlideFrame
import com.neutrino.slides.core.deck.SlideLayout
import com.neutrino.slides.core.deck.SlideTheme
import com.neutrino.slides.core.deck.SlideTransition
import com.neutrino.slides.core.deck.TextStyle
import com.neutrino.slides.core.model.SlideFileInfo
import com.neutrino.slides.core.model.SlideItem
import com.neutrino.slides.core.service.SlideContentService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

data class DeckSelection(val slideId: String, val elementId: String? = null)

/** One undoable step. Decks share what didn't change, so keeping two of them is cheap. */
class DeckEdit(val before: SlideDeck, val after: SlideDeck, val selectionBefore: DeckSelection?, val selectionAfter: DeckSelection?, val name: String)

class EditHistory(private val limit: Int = 100) {
    private val undoStack = ArrayDeque<DeckEdit>()
    private val redoStack = ArrayDeque<DeckEdit>()
    val undoName get() = undoStack.lastOrNull()?.name
    val redoName get() = redoStack.lastOrNull()?.name

    fun record(edit: DeckEdit) {
        undoStack.addLast(edit)
        if (undoStack.size > limit) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo() = undoStack.removeLastOrNull()?.also(redoStack::addLast)
    fun redo() = redoStack.removeLastOrNull()?.also(undoStack::addLast)
    fun clear() { undoStack.clear(); redoStack.clear() }
}

/**
 * One open deck: what is on screen, every edit the editor offers, undo, and saves that the server
 * refuses if anything landed since the deck was loaded. It belongs to one thread.
 */
class SlideEditor(
    val item: SlideItem,
    private val content: SlideContentService,
    private val scope: CoroutineScope,
    private val autosaveDelayMs: Long = 2000,
    private val onSaved: (SlideContentService.SaveResult) -> Unit = {},
) {
    data class Conflict(val serverVersion: Long?)

    private val _deck = MutableStateFlow<SlideDeck?>(null)
    val deck: StateFlow<SlideDeck?> = _deck.asStateFlow()
    private val _slideIndex = MutableStateFlow(0)
    val slideIndex: StateFlow<Int> = _slideIndex.asStateFlow()
    private val _elementId = MutableStateFlow<String?>(null)
    val elementId: StateFlow<String?> = _elementId.asStateFlow()
    val info = MutableStateFlow<SlideFileInfo?>(null)
    val isLoading = MutableStateFlow(false)
    val loadError = MutableStateFlow<String?>(null)
    val isSaving = MutableStateFlow(false)
    val saveError = MutableStateFlow<String?>(null)
    val hasUnsavedChanges = MutableStateFlow(false)
    val conflict = MutableStateFlow<Conflict?>(null)
    /** Set when this is the device's copy, which can only be read. */
    val offlineCopyAt = MutableStateFlow<Instant?>(null)
    val undoName = MutableStateFlow<String?>(null)
    val redoName = MutableStateFlow<String?>(null)

    private val history = EditHistory()
    private val saveLock = Mutex()
    private var dek: ByteArray? = null
    private var contentVersion: Long? = null
    private var autosave: Job? = null

    val title get() = PptxCodec.strippingExtension(info.value?.name ?: item.name)
    val isEditable get() = info.value?.isEditable == true && offlineCopyAt.value == null
    val slides get() = _deck.value?.slides.orEmpty()
    val currentSlide get() = slides.getOrNull(_slideIndex.value)
    val selectedElement get() = currentSlide?.element(_elementId.value)
    private val selection get() = currentSlide?.let { DeckSelection(it.id, _elementId.value) }

    // ── Load ────────────────────────────────────────────────────────────────────────────────────

    suspend fun load() {
        if (isLoading.value || _deck.value != null) return
        isLoading.value = true
        loadError.value = null
        try {
            val loaded = content.load(item.id)
            dek = loaded.dek
            contentVersion = loaded.info.contentVersion
            info.value = loaded.info
            offlineCopyAt.value = loaded.offlineCopyAt
            _slideIndex.value = 0
            _elementId.value = null
            history.clear()
            named()
            _deck.value = loaded.file
            if (loaded.needsInitialEncryption) { hasUnsavedChanges.value = true; queueSave() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError.value = e.message ?: "Couldn’t open this presentation."
        } finally {
            isLoading.value = false
        }
    }

    suspend fun reload() {
        autosave?.cancel()
        conflict.value = null
        saveError.value = null
        hasUnsavedChanges.value = false
        _deck.value = null
        load()
    }

    // ── Selecting ───────────────────────────────────────────────────────────────────────────────

    fun selectSlide(index: Int) {
        if (index !in slides.indices) return
        _elementId.value = null
        _slideIndex.value = index
    }

    fun select(elementId: String?) { _elementId.value = elementId?.takeIf { currentSlide?.element(it) != null } }

    // ── Slides ──────────────────────────────────────────────────────────────────────────────────

    fun addSlide() {
        val deck = _deck.value ?: return
        val index = _slideIndex.value + 1
        changeSlides("Add Slide", index) { it.toMutableList().apply { add(index.coerceAtMost(size), Slide(background = deck.theme.slideBackground, transition = deck.theme.defaultTransition)) } }
    }

    fun duplicateSlide() {
        val copy = currentSlide?.duplicated() ?: return
        val index = _slideIndex.value + 1
        changeSlides("Duplicate Slide", index) { it.toMutableList().apply { add(index, copy) } }
    }

    val canDeleteSlide get() = slides.size > 1

    fun deleteSlide() {
        val index = _slideIndex.value
        if (canDeleteSlide) changeSlides("Delete Slide", maxOf(0, index - 1)) { it.filterIndexed { i, _ -> i != index } }
    }

    /** Puts the slide shown at [to], moving those between along. */
    fun moveSlide(to: Int) {
        val from = _slideIndex.value
        if (to !in slides.indices || to == from) return
        changeSlides("Move Slide", to) { it.toMutableList().apply { add(to, removeAt(from)) } }
    }

    fun setBackground(background: SlideBackground) = changeSlide("Background") { it.copy(background = background) }
    fun setTransition(transition: SlideTransition) = changeSlide("Transition") { it.copy(transition = transition.stored) }

    /** For the slide they were typed on, which may not be the one showing any more. */
    fun setNotes(notes: String, slideId: String? = currentSlide?.id) = change("Speaker Notes", _slideIndex.value, _elementId.value) { deck ->
        deck.copy(slides = deck.slides.map { if (it.id == slideId) it.copy(notes = notes) else it })
    }

    fun applyLayout(layout: SlideLayout) {
        val deck = _deck.value ?: return
        val elements = layout.make(deck.theme, deck.masterForNewText)
        changeSlide("Apply Layout", null) { it.copy(elements = elements) }
    }

    fun applyTheme(theme: SlideTheme) = change("Apply Theme", _slideIndex.value, _elementId.value) { if (it.theme == theme) it else theme.applied(it) }

    // ── Elements ────────────────────────────────────────────────────────────────────────────────

    fun addText() {
        val deck = _deck.value ?: return
        val master = deck.masterForNewText
        insert("Add Text", SlideElement.text(SlideGeometry.placement(50.0, 15.0, currentSlide?.elements?.size ?: 0), "New text",
            TextStyle.of(master.bodyFontSize, master.bodyBold, color = master.bodyColor, fontFamily = deck.theme.fontFamily)))
    }

    fun addShape(key: String = ShapeCatalog.entries.first().key) {
        val deck = _deck.value ?: return
        insert("Add Shape", SlideElement.shape(key, SlideGeometry.placement(25.0, 25.0, currentSlide?.elements?.size ?: 0), deck.theme.primaryColor))
    }

    fun addLine(endArrow: String? = null) {
        val deck = _deck.value ?: return
        insert(if (endArrow == null) "Add Line" else "Add Arrow", SlideElement.line(20.0, 50.0, 80.0, 50.0, deck.theme.textColor, endArrow = endArrow))
    }

    private fun insert(name: String, element: SlideElement) = changeSlide(name, element.id) { it.copy(elements = it.elements + element) }

    fun deleteElement() {
        val id = _elementId.value ?: return
        changeSlide("Delete", null) { s -> s.copy(elements = s.elements.filter { it.id != id }) }
    }

    fun duplicateElement() {
        val copy = selectedElement?.withNewId() ?: return
        insert("Duplicate", copy.frame?.let { copy.withFrame(it.offset(2.5, 2.5).clampedToCanvas()) } ?: copy)
    }

    /** One step up or down the pile, or all the way. */
    fun arrange(forward: Boolean, allTheWay: Boolean = false) {
        val id = _elementId.value ?: return
        val name = if (forward) if (allTheWay) "Bring to Front" else "Bring Forward" else if (allTheWay) "Send to Back" else "Send Backward"
        changeSlide(name, id) { slide ->
            val from = slide.elements.indexOfFirst { it.id == id }
            val last = slide.elements.size - 1
            val to = (if (allTheWay) if (forward) last else 0 else if (forward) from + 1 else from - 1).coerceIn(0, last)
            slide.copy(elements = slide.elements.toMutableList().apply { add(to, removeAt(from)) })
        }
    }

    fun setFrame(id: String, frame: SlideFrame, name: String = "Move") = changeElement(id, name) { if (it.frame == frame) it else it.withFrame(frame) }

    /** An element as a drag left it. */
    fun replace(id: String, element: SlideElement, name: String = "Move") = changeElement(id, name) { element }

    fun nudge(dx: Double, dy: Double, id: String? = _elementId.value) {
        val element = currentSlide?.element(id) ?: return
        element.frame?.let { setFrame(element.id, it.offset(dx, dy).clampedToCanvas()) }
    }

    fun setText(id: String, text: String) = changeElement(id, "Edit Text") { if (it.isText && it.content != text) it.with("content" to text) else it }

    /** Changes to a text box's style; null takes a value away. */
    fun setStyle(name: String, vararg changes: Pair<String, Any?>) = changeSelected(name) { if (it.isText) it.withStyle(*changes) else it }

    fun setFontSize(size: Double) = setStyle("Text Size", "fontSize" to size.coerceIn(TextStyle.SIZES))

    /** Changes to a shape's or a line's own values. */
    fun setLook(name: String, vararg changes: Pair<String, Any?>) = changeSelected(name) { if (it.isShape || it.isLine) it.with(*changes) else it }

    // ── Undo ────────────────────────────────────────────────────────────────────────────────────

    fun undo() = history.undo()?.let { restore(it.before, it.selectionBefore) } ?: Unit
    fun redo() = history.redo()?.let { restore(it.after, it.selectionAfter) } ?: Unit

    private fun restore(deck: SlideDeck, selection: DeckSelection?) {
        _elementId.value = null
        _deck.value = deck
        _slideIndex.value = deck.slides.indexOfFirst { it.id == selection?.slideId }.takeIf { it >= 0 } ?: _slideIndex.value.coerceIn(0, deck.slides.size - 1)
        select(selection?.elementId)
        edited()
    }

    // ── Changing ────────────────────────────────────────────────────────────────────────────────

    private fun change(name: String, index: Int, elementId: String?, transform: (SlideDeck) -> SlideDeck) {
        val before = _deck.value ?: return
        if (!isEditable) return
        val after = transform(before)
        if (after == before) return
        val selectionBefore = selection
        // Fewer slides: the index moves first, so that nobody sees one that isn't there.
        _elementId.value = null
        _slideIndex.value = minOf(_slideIndex.value, after.slides.size - 1)
        _deck.value = after
        _slideIndex.value = index.coerceIn(0, after.slides.size - 1)
        select(elementId)
        history.record(DeckEdit(before, after, selectionBefore, selection, name))
        edited()
    }

    private fun changeSlides(name: String, index: Int, transform: (List<Slide>) -> List<Slide>) = change(name, index, null) { it.copy(slides = transform(it.slides)) }

    private fun changeSlide(name: String, elementId: String? = _elementId.value, transform: (Slide) -> Slide) {
        val index = _slideIndex.value
        change(name, index, elementId) { deck -> deck.copy(slides = deck.slides.mapIndexed { i, slide -> if (i == index) transform(slide) else slide }) }
    }

    private fun changeElement(id: String, name: String, transform: (SlideElement) -> SlideElement) =
        changeSlide(name, id) { slide -> slide.copy(elements = slide.elements.map { if (it.id == id) transform(it) else it }) }

    private fun changeSelected(name: String, transform: (SlideElement) -> SlideElement) { _elementId.value?.let { changeElement(it, name, transform) } }

    private fun named() { undoName.value = history.undoName; redoName.value = history.redoName }

    private fun edited() {
        named()
        hasUnsavedChanges.value = true
        queueSave()
    }

    // ── Save ────────────────────────────────────────────────────────────────────────────────────

    /** Zero turns the timer off: then only [save] saves. */
    private fun queueSave() {
        autosave?.cancel()
        if (autosaveDelayMs <= 0) return
        autosave = scope.launch { delay(autosaveDelayMs); launchSave() }
    }

    /** Apart from the timer, which the next edit cancels: a request on its way must not be cut off. */
    private fun launchSave() { scope.launch { save() } }

    suspend fun save() = saveLock.withLock {
        val deck = _deck.value ?: return@withLock
        val key = dek ?: return@withLock
        if (!isEditable || !hasUnsavedChanges.value || conflict.value != null) return@withLock
        isSaving.value = true
        saveError.value = null
        hasUnsavedChanges.value = false
        try {
            val result = content.save(deck, item.copy(name = info.value?.name ?: item.name), key, contentVersion)
            contentVersion = result.contentVersion ?: contentVersion
            onSaved(result)
        } catch (e: SlidesApi.ContentVersionConflict) {
            hasUnsavedChanges.value = true
            conflict.value = Conflict(e.current)
        } catch (e: CancellationException) {
            hasUnsavedChanges.value = true
            throw e
        } catch (e: Exception) {
            hasUnsavedChanges.value = true
            saveError.value = e.message ?: "Save failed"
        } finally {
            isSaving.value = false
        }
    }

    /** Saves this copy over the version that the server said is there now. */
    fun keepMine() {
        contentVersion = conflict.value?.serverVersion
        conflict.value = null
        hasUnsavedChanges.value = true
        launchSave()
    }

    fun cancelAutosave() { autosave?.cancel() }

    /** The deck as it stands, as the file a save would write. */
    fun exported(): ByteArray? = _deck.value?.encoded()
}
