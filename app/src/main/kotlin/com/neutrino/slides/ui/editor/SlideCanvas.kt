package com.neutrino.slides.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.neutrino.slides.core.deck.Slide
import com.neutrino.slides.core.deck.SlideDeck
import com.neutrino.slides.core.deck.SlideElement
import com.neutrino.slides.core.editor.ResizeHandle
import com.neutrino.slides.core.editor.SlideGeometry

/** A slide, at whatever width it is given. A screen reader hears its text, unless [label] says something else. */
@Composable
fun SlideView(slide: Slide, deck: SlideDeck, modifier: Modifier = Modifier, label: String? = slide.plainText.ifEmpty { "Empty slide" }) {
    Canvas(modifier.aspectRatio(SlideGeometry.ASPECT.toFloat()).then(if (label == null) Modifier else Modifier.semantics { contentDescription = label })) {
        drawIntoCanvas { SlidePainter.draw(it.nativeCanvas, slide, deck, size.width) }
    }
}

/** What a drag took hold of: the element, one of its handles, or an end of a line. */
private sealed class Grip {
    object Body : Grip()
    class Handle(val handle: ResizeHandle) : Grip()
    class End(val first: Boolean) : Grip()
}

private val ACCENT = Color(0xFF2563EB)

/**
 * The slide being edited. A tap selects, a second tap on a text box edits it, a drag moves, and the
 * handles resize. The drag is drawn here and only becomes an edit when the finger lifts.
 *
 * For a screen reader every element is a place of its own, with the same things as actions.
 */
@Composable
fun SlideCanvas(
    slide: Slide, deck: SlideDeck, selectedId: String?, editable: Boolean, snapStep: Double, showGuides: Boolean,
    onSelect: (String?) -> Unit, onEditText: (String) -> Unit, onChange: (before: SlideElement, after: SlideElement) -> Unit, onNudge: (id: String, dx: Double, dy: Double) -> Unit, onScale: (id: String, by: Double) -> Unit, onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var draft by remember(slide) { mutableStateOf<SlideElement?>(null) }
    val current by rememberUpdatedState(slide)
    val selected by rememberUpdatedState(selectedId)
    val snap by rememberUpdatedState(snapStep)
    val shown = draft?.let { d -> slide.copy(elements = slide.elements.map { if (it.id == d.id) d else it }) } ?: slide
    val active = shown.element(selectedId)

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val width = minOf(maxWidth, maxHeight * SlideGeometry.ASPECT.toFloat())
        val height = width / SlideGeometry.ASPECT.toFloat()
        // The handles of something at the edge reach past the slide, and so may a finger.
        Box(Modifier.size(width, height)) {
            Canvas(Modifier.fillMaxSize()
                .pointerInput(slide.id) {
                    detectTapGestures(
                        onDoubleTap = { at ->
                            val hit = SlideGeometry.elementAt(at.x / size.width * 100.0, at.y / size.height * 100.0, current.elements, 2.0)
                            onSelect(hit?.id)
                            if (hit?.isText == true && editable) onEditText(hit.id)
                        },
                        onTap = { at ->
                            val hit = SlideGeometry.elementAt(at.x / size.width * 100.0, at.y / size.height * 100.0, current.elements, 2.0)
                            onSelect(hit?.id)
                        },
                    )
                }
                .pointerInput(slide.id, editable) {
                    if (!editable) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = Offset(down.position.x / size.width * 100, down.position.y / size.height * 100)
                        val reach = Offset(24.dp.toPx() / size.width * 100, 24.dp.toPx() / size.height * 100)
                        val grip = current.element(selected)?.let { grip(it, start, reach) }
                        val target = if (grip != null) current.element(selected) else SlideGeometry.elementAt(start.x.toDouble(), start.y.toDouble(), current.elements, 2.0)
                        if (target?.frame == null) return@awaitEachGesture
                        val first = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                        onSelect(target.id)
                        var last: SlideElement? = null
                        fun move(to: Offset) {
                            val dx = (to.x / size.width * 100 - start.x).toDouble()
                            val dy = (to.y / size.height * 100 - start.y).toDouble()
                            last = target.dragged(grip ?: Grip.Body, dx, dy, snap)
                            draft = last
                        }
                        move(first.position)
                        val finished = drag(first.id) { it.consume(); move(it.position) }
                        draft = null
                        if (finished) last?.takeIf { it != target }?.let { onChange(target, it) }
                    }
                }) {
                drawIntoCanvas { SlidePainter.draw(it.nativeCanvas, shown, deck, size.width) }
                if (showGuides) draft?.frame?.let { frame ->
                    val guides = SlideGeometry.guides(frame, slide.elements.filter { it.id != draft?.id }.mapNotNull { it.frame })
                    for (x in guides.vertical) drawLine(ACCENT, Offset((x / 100 * size.width).toFloat(), 0f), Offset((x / 100 * size.width).toFloat(), size.height), 1.dp.toPx())
                    for (y in guides.horizontal) drawLine(ACCENT, Offset(0f, (y / 100 * size.height).toFloat()), Offset(size.width, (y / 100 * size.height).toFloat()), 1.dp.toPx())
                }
                val frame = active?.frame ?: return@Canvas
                val box = SlidePainter.rect(frame, size.width, size.height)
                if (!active.isLine) drawRect(ACCENT, Offset(box.left, box.top), Size(box.width(), box.height()), style = Stroke(1.5.dp.toPx()))
                if (!editable) return@Canvas
                for (point in handles(active)) {
                    val at = Offset((point.x / 100 * size.width), (point.y / 100 * size.height))
                    drawCircle(Color.White, 6.dp.toPx(), at)
                    drawCircle(ACCENT, 6.dp.toPx(), at, style = Stroke(2.dp.toPx()))
                }
            }
            for (element in slide.elements) {
                val f = element.frame ?: continue
                Box(Modifier.offset(width * (f.x / 100).toFloat(), height * (f.y / 100).toFloat()).size(maxOf(width * (f.w / 100).toFloat(), 4.dp), maxOf(height * (f.h / 100).toFloat(), 4.dp)).semantics {
                    contentDescription = if (element.isText) element.content.ifBlank { "Empty text box" } else element.displayName
                    this.selected = element.id == selectedId
                    onClick(if (element.isText && editable) "Select and edit" else "Select") {
                        onSelect(element.id)
                        if (element.isText && editable) onEditText(element.id)
                        true
                    }
                    if (editable) customActions = listOf("Move left" to (-2.5 to 0.0), "Move right" to (2.5 to 0.0), "Move up" to (0.0 to -2.5), "Move down" to (0.0 to 2.5))
                        .map { (name, by) -> CustomAccessibilityAction(name) { onNudge(element.id, by.first, by.second); true } } +
                        (if (element.isLine) emptyList() else listOf(
                            CustomAccessibilityAction("Make larger") { onScale(element.id, 1.1); true },
                            CustomAccessibilityAction("Make smaller") { onScale(element.id, 1 / 1.1); true })) +
                        CustomAccessibilityAction("Delete") { onDelete(element.id); true }
                })
            }
        }
    }
}

/** Where the handles are, in percent: the ends of a line, the corners and sides of anything else. */
private fun handles(e: SlideElement): List<Offset> {
    if (e.isLine) return listOf(Offset(e.x1.toFloat(), e.y1.toFloat()), Offset(e.x2.toFloat(), e.y2.toFloat()))
    val f = e.frame ?: return emptyList()
    return ResizeHandle.entries.map { Offset((f.x + f.w * it.x).toFloat(), (f.y + f.h * it.y).toFloat()) }
}

private fun grip(e: SlideElement, at: Offset, reach: Offset): Grip? {
    val near = handles(e).withIndex().map { (i, p) -> i to maxOf(kotlin.math.abs(p.x - at.x) / reach.x, kotlin.math.abs(p.y - at.y) / reach.y) }.minByOrNull { it.second }
    val f = e.frame ?: return null
    // Something small must still have a middle to move it by.
    val inside = !e.isLine && at.x > f.x + f.w * 0.25 && at.x < f.x + f.w * 0.75 && at.y > f.y + f.h * 0.25 && at.y < f.y + f.h * 0.75
    if (near != null && near.second <= 1 && !inside) return if (e.isLine) Grip.End(near.first == 0) else Grip.Handle(ResizeHandle.entries[near.first])
    return if (at.x >= f.x - reach.x / 2 && at.x <= f.maxX + reach.x / 2 && at.y >= f.y - reach.y / 2 && at.y <= f.maxY + reach.y / 2) Grip.Body else null
}

private fun SlideElement.dragged(grip: Grip, dx: Double, dy: Double, step: Double): SlideElement {
    val from = frame ?: return this
    fun place(v: Double) = SlideGeometry.snap(v, step).coerceIn(0.0, 100.0)
    return when (grip) {
        Grip.Body -> withFrame(SlideGeometry.drag(from, dx, dy, step))
        is Grip.Handle -> withFrame(SlideGeometry.resize(from, grip.handle, dx, dy, step))
        is Grip.End -> if (grip.first) with("x1" to place(x1 + dx), "y1" to place(y1 + dy)) else with("x2" to place(x2 + dx), "y2" to place(y2 + dy))
    }
}
