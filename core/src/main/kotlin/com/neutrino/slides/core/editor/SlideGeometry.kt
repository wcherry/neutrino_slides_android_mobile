package com.neutrino.slides.core.editor

import com.neutrino.slides.core.deck.SlideElement
import com.neutrino.slides.core.deck.SlideFrame
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A corner or side of the selection; [x] and [y] say where on the box, 0…1. */
enum class ResizeHandle(val x: Double, val y: Double, val label: String) {
    TOP_LEFT(0.0, 0.0, "Resize from top left"), TOP(0.5, 0.0, "Resize from top"), TOP_RIGHT(1.0, 0.0, "Resize from top right"), RIGHT(1.0, 0.5, "Resize from right"),
    BOTTOM_RIGHT(1.0, 1.0, "Resize from bottom right"), BOTTOM(0.5, 1.0, "Resize from bottom"), BOTTOM_LEFT(0.0, 1.0, "Resize from bottom left"), LEFT(0.0, 0.5, "Resize from left"),
}

/** Placing things on a slide, in percent of it. Drags come in as percent too. */
object SlideGeometry {
    const val ASPECT = 16.0 / 9.0
    /** Sizes in a deck are CSS pixels on a slide this wide. */
    const val REFERENCE_WIDTH = 960.0
    const val MINIMUM_SIZE = 2.0

    data class Guides(val vertical: List<Double> = emptyList(), val horizontal: List<Double> = emptyList())

    fun snap(value: Double, step: Double) = if (step > 0) floor(value / step + 0.5) * step else value

    /** Larger or smaller about its middle, in the shape it has. */
    fun scale(frame: SlideFrame, by: Double): SlideFrame {
        val w = (frame.w * by).coerceIn(MINIMUM_SIZE, 100.0)
        val h = (frame.h * by).coerceIn(MINIMUM_SIZE, 100.0)
        return SlideFrame(frame.midX - w / 2, frame.midY - h / 2, w, h).clampedToCanvas()
    }

    fun drag(frame: SlideFrame, dx: Double, dy: Double, step: Double): SlideFrame {
        val moved = frame.offset(dx, dy)
        return moved.copy(x = snap(moved.x, step), y = snap(moved.y, step)).clampedToCanvas()
    }

    /** The opposite edge stays where it is. */
    fun resize(frame: SlideFrame, handle: ResizeHandle, dx: Double, dy: Double, step: Double): SlideFrame {
        var (left, top) = frame
        var right = frame.maxX
        var bottom = frame.maxY
        if (handle.x == 0.0) left = min(snap(left + dx, step), right - MINIMUM_SIZE)
        if (handle.x == 1.0) right = max(snap(right + dx, step), left + MINIMUM_SIZE)
        if (handle.y == 0.0) top = min(snap(top + dy, step), bottom - MINIMUM_SIZE)
        if (handle.y == 1.0) bottom = max(snap(bottom + dy, step), top + MINIMUM_SIZE)
        return SlideFrame(left, top, right - left, bottom - top)
    }

    /** The topmost element at a point. [slack] makes a thin line possible to hit with a finger. */
    fun elementAt(x: Double, y: Double, elements: List<SlideElement>, slack: Double = 0.0): SlideElement? = elements.lastOrNull { e ->
        val f = e.frame ?: return@lastOrNull false
        val extra = if (e.isLine) slack else 0.0
        x in f.x - extra..f.maxX + extra && y in f.y - extra..f.maxY + extra
    }

    /** Lines where the edges or middle of [frame] meet the slide's middle or another element's. */
    fun guides(frame: SlideFrame, others: List<SlideFrame>, tolerance: Double = 0.75): Guides {
        fun along(mine: List<Double>, middle: Double, theirs: List<Double>) =
            (theirs.filter { t -> mine.any { abs(it - t) <= tolerance } } + if (abs(middle - 50) <= tolerance) listOf(50.0) else emptyList()).distinct().sorted()
        return Guides(
            along(listOf(frame.x, frame.midX, frame.maxX), frame.midX, others.flatMap { listOf(it.x, it.midX, it.maxX) }),
            along(listOf(frame.y, frame.midY, frame.maxY), frame.midY, others.flatMap { listOf(it.y, it.midY, it.maxY) }),
        )
    }

    /** Where a new one of this size goes: the middle, a little aside for each that is there already. */
    fun placement(w: Double, h: Double, existing: Int): SlideFrame {
        val nudge = existing % 6 * 2.5
        return SlideFrame((100 - w) / 2 + nudge, (100 - h) / 2 + nudge, w, h).clampedToCanvas()
    }
}
