package com.neutrino.slides.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import com.neutrino.slides.core.deck.CssPaint
import com.neutrino.slides.core.deck.PptxPicture
import com.neutrino.slides.core.deck.ShapeCatalog
import com.neutrino.slides.core.deck.Slide
import com.neutrino.slides.core.deck.SlideDeck
import com.neutrino.slides.core.deck.SlideElement
import com.neutrino.slides.core.deck.SlideFrame
import com.neutrino.slides.core.deck.TextStyle
import com.neutrino.slides.core.editor.SlideGeometry
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws a slide of any size on a plain Android canvas: the editor, the thumbnails, the galleries, the
 * presenter and a second screen all show the same thing. Sizes follow the web's, which counts in CSS
 * pixels on a slide 960 wide.
 */
object SlidePainter {
    /** Decoded pictures by their source, in kilobytes. */
    private val bitmaps = object : LruCache<String, Bitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 + 1
    }

    fun forget() = bitmaps.evictAll()

    fun draw(canvas: Canvas, slide: Slide, deck: SlideDeck, width: Float) {
        val height = width / SlideGeometry.ASPECT.toFloat()
        canvas.save()
        canvas.clipRect(0f, 0f, width, height)
        background(canvas, slide, deck, RectF(0f, 0f, width, height))
        for (element in slide.elements) draw(canvas, element, deck, width, height)
        canvas.restore()
    }

    private fun background(canvas: Canvas, slide: Slide, deck: SlideDeck, box: RectF) {
        val value = slide.background.value
        val paint = Paint()
        val gradient = CssPaint.gradient(value)
        paint.color = CssPaint.color(value)?.argb ?: CssPaint.color(deck.theme.backgroundColor)?.argb ?: Color.WHITE
        if (gradient != null) paint.shader = shader(gradient, box)
        canvas.drawRect(box, paint)
        if (slide.background.isImage) bitmap(value, deck)?.let { picture(canvas, it, box, slide.background.objectFit ?: "cover", Paint(Paint.FILTER_BITMAP_FLAG)) }
    }

    fun rect(f: SlideFrame, width: Float, height: Float) =
        RectF((f.x / 100 * width).toFloat(), (f.y / 100 * height).toFloat(), (f.maxX / 100 * width).toFloat(), (f.maxY / 100 * height).toFloat())

    private fun draw(canvas: Canvas, e: SlideElement, deck: SlideDeck, width: Float, height: Float) {
        val box = rect(e.frame ?: return, width, height)
        when (e.type) {
            "text" -> text(canvas, e, box, width)
            "shape" -> shape(canvas, e, box, width)
            "line" -> line(canvas, e, width, height)
            "image" -> {
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                paint.alpha = (e.opacity * 255).roundToInt().coerceIn(0, 255)
                if (e.brightness != 0.0 || e.contrast != 0.0 || e.saturation != 0.0) paint.colorFilter = filter(e)
                bitmap(e.src, deck)?.let { picture(canvas, it, box, e.objectFit, paint) } ?: placeholder(canvas, box, "Picture", width)
            }
            // A live sheet, a video, a diagram: this app can only say what it is.
            else -> placeholder(canvas, box, e.json["title"]?.toString()?.trim('"')?.takeIf { it.isNotBlank() } ?: e.displayName, width)
        }
    }

    // ── Text ────────────────────────────────────────────────────────────────────────────────────

    private fun text(canvas: Canvas, e: SlideElement, box: RectF, width: Float) {
        val style = e.style
        val scale = width / SlideGeometry.REFERENCE_WIDTH.toFloat()
        val paint = textPaint(style, scale)
        val lines = e.content.split("\n")
        val hang = if (style.isNumbered) paint.measureText("${lines.size}.  ") else if (style.isBulleted) paint.measureText("\u2022  ") else 0f
        val room = max(1, (box.width() - hang).toInt())
        val alignment = when (style.align) { "center" -> Layout.Alignment.ALIGN_CENTER; "right" -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
        val spacing = (((style.lineHeight ?: 1.3) * paint.textSize) / paint.fontSpacing).toFloat()

        val layouts = lines.map { line ->
            StaticLayout.Builder.obtain(line.ifEmpty { " " }, 0, max(1, line.length), paint, room).setAlignment(alignment).setLineSpacing(0f, spacing).setIncludePad(false)
                // LineBreaker's constant, the one lint wants, is the same number but needs Android 10.
                .apply { if (style.align == "justify") @Suppress("WrongConstant") setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD) }.build()
        }
        val before = ((style.spaceBefore ?: 0.0) * scale).toFloat()
        val after = ((style.spaceAfter ?: 0.0) * scale).toFloat()
        CssPaint.color(style.backgroundColor)?.let {
            val total = layouts.sumOf { l -> l.height.toDouble() }.toFloat() + (before + after) * (lines.size - 1)
            canvas.drawRect(box.left, box.top, box.right, box.top + total, Paint().apply { color = it.argb })
        }
        canvas.save()
        canvas.translate(box.left, box.top)
        layouts.forEachIndexed { i, layout ->
            if (i > 0) canvas.translate(0f, before)
            if (hang > 0) {
                // Beside where its text begins, which isn't the left edge when the text is centred.
                canvas.drawText(if (style.isNumbered) "${i + 1}." else "\u2022", max(0f, layout.getLineLeft(0)), layout.getLineBaseline(0).toFloat(), paint)
            }
            canvas.save()
            canvas.translate(hang, 0f)
            layout.draw(canvas)
            canvas.restore()
            canvas.translate(0f, layout.height + after)
        }
        canvas.restore()
    }

    private fun textPaint(style: TextStyle, scale: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = max(1f, (style.fontSize * scale).toFloat())
        color = CssPaint.color(style.color)?.argb ?: Color.TRANSPARENT
        typeface = Typeface.create(family(style.fontFamily), when {
            style.bold && style.italic -> Typeface.BOLD_ITALIC
            style.bold -> Typeface.BOLD
            style.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        })
        // Exact widths, or small text in a thumbnail runs together.
        isSubpixelText = true
        isLinearText = true
        isUnderlineText = style.underline
        isStrikeThruText = style.strikethrough
        if (style.shadow) setShadowLayer(textSize * 0.08f, textSize * 0.04f, textSize * 0.04f, CssPaint.color(style.shadowColor)?.argb ?: 0x80000000.toInt())
    }

    /** Android has none of the deck's fonts, but it has one of each kind. */
    private fun family(css: String): Typeface {
        val name = css.lowercase()
        return when {
            "courier" in name || "mono" in name || "consolas" in name -> Typeface.MONOSPACE
            "sans" in name -> Typeface.SANS_SERIF
            listOf("georgia", "times", "palatino", "garamond", "cambria", "serif").any { it in name } -> Typeface.SERIF
            else -> Typeface.SANS_SERIF
        }
    }

    // ── Shapes and lines ────────────────────────────────────────────────────────────────────────

    private fun shape(canvas: Canvas, e: SlideElement, box: RectF, width: Float) {
        val path = path(e.shape, box)
        val gradient = CssPaint.gradient(e.fill)
        val fill = CssPaint.color(e.fill)
        if (gradient != null || fill != null) {
            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { if (gradient != null) shader = shader(gradient, box) else color = fill!!.argb })
        }
        if (e.strokeWidth > 0) CssPaint.color(e.stroke)?.let { canvas.drawPath(path, stroke(it.argb, e, width)) }
    }

    fun path(shape: String, box: RectF): Path {
        val path = Path()
        fun x(v: Double) = box.left + (v / 100).toFloat() * box.width()
        fun y(v: Double) = box.top + (v / 100).toFloat() * box.height()
        for ((command, p) in ShapeCatalog.segments(shape)) when (command) {
            'M' -> path.moveTo(x(p[0]), y(p[1]))
            'L' -> path.lineTo(x(p[0]), y(p[1]))
            'Q' -> path.quadTo(x(p[0]), y(p[1]), x(p[2]), y(p[3]))
            'C' -> path.cubicTo(x(p[0]), y(p[1]), x(p[2]), y(p[3]), x(p[4]), y(p[5]))
            else -> path.close()
        }
        return path
    }

    private fun stroke(color: Int, e: SlideElement, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.color = color
        val scale = width / SlideGeometry.REFERENCE_WIDTH.toFloat()
        strokeWidth = max(0.5f, e.strokeWidth.toFloat() * scale)
        val dash = e.strokeDash?.split(' ', ',')?.mapNotNull { it.toFloatOrNull() }?.map { max(0.5f, it * scale) }.orEmpty()
        // The effect takes pairs, where SVG repeats an odd list.
        if (dash.isNotEmpty()) pathEffect = DashPathEffect((if (dash.size % 2 == 0) dash else dash + dash).toFloatArray(), 0f)
    }

    private fun line(canvas: Canvas, e: SlideElement, width: Float, height: Float) {
        val color = CssPaint.color(e.stroke)?.argb ?: return
        val (x1, y1, x2, y2) = listOf(e.x1 / 100 * width, e.y1 / 100 * height, e.x2 / 100 * width, e.y2 / 100 * height)
        val paint = stroke(color, e, width)
        canvas.drawLine(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), paint)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        fun head(x: Double, y: Double, fromX: Double, fromY: Double) {
            val angle = atan2(y - fromY, x - fromX)
            val length = max(width / 160.0, paint.strokeWidth * 4.0)
            val path = Path().apply {
                moveTo(x.toFloat(), y.toFloat())
                for (side in listOf(-PI / 7, PI / 7)) lineTo((x - length * cos(angle + side)).toFloat(), (y - length * sin(angle + side)).toFloat())
                close()
            }
            canvas.drawPath(path, fill)
        }
        if (e.startArrow in ARROWS) head(x1, y1, x2, y2)
        if (e.endArrow in ARROWS) head(x2, y2, x1, y1)
    }

    private val ARROWS = setOf("arrow", "triangle")

    /** As CSS draws one: the line through the middle is as long as the box is along that angle. */
    private fun shader(g: CssPaint.Gradient, box: RectF): Shader {
        val angle = g.angle * PI / 180
        val length = abs(box.width() * sin(angle)) + abs(box.height() * cos(angle))
        val dx = (sin(angle) * length / 2).toFloat()
        val dy = (-cos(angle) * length / 2).toFloat()
        return LinearGradient(box.centerX() - dx, box.centerY() - dy, box.centerX() + dx, box.centerY() + dy,
            g.stops.map { it.color.argb }.toIntArray(), g.stops.map { (it.at / 100).toFloat() }.toFloatArray(), Shader.TileMode.CLAMP)
    }

    // ── Pictures ────────────────────────────────────────────────────────────────────────────────

    private fun bitmap(source: String, deck: SlideDeck): Bitmap? {
        bitmaps[source]?.let { return it }
        val picture = deck.pictures[source]
        // One the package doesn't hold: a link, or a file in Drive that no web save has put in yet.
        if (picture === PptxPicture.MISSING) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(picture.data, 0, picture.data.size, bounds)
        val options = BitmapFactory.Options()
        while (max(bounds.outWidth, bounds.outHeight) / options.inSampleSize.coerceAtLeast(1) > 2048) options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        return BitmapFactory.decodeByteArray(picture.data, 0, picture.data.size, options)?.also { bitmaps.put(source, it) }
    }

    private fun picture(canvas: Canvas, bitmap: Bitmap, box: RectF, fit: String, paint: Paint) {
        val across = box.width() / bitmap.width
        val down = box.height() / bitmap.height
        val (w, h) = when (fit) {
            "fill" -> box.width() to box.height()
            "contain" -> min(across, down).let { bitmap.width * it to bitmap.height * it }
            else -> max(across, down).let { bitmap.width * it to bitmap.height * it }
        }
        canvas.save()
        canvas.clipRect(box)
        canvas.drawBitmap(bitmap, null, RectF(box.centerX() - w / 2, box.centerY() - h / 2, box.centerX() + w / 2, box.centerY() + h / 2), paint)
        canvas.restore()
    }

    /** CSS's `brightness()`, `contrast()` and `saturate()`, in that order. */
    private fun filter(e: SlideElement): ColorMatrixColorFilter {
        val b = max(0.0, 1 + e.brightness / 100).toFloat()
        val c = max(0.0, 1 + e.contrast / 100).toFloat()
        val shift = 127.5f * (1 - c)
        val matrix = ColorMatrix().apply { setScale(b, b, b, 1f) }
        matrix.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, shift, 0f, c, 0f, 0f, shift, 0f, 0f, c, 0f, shift, 0f, 0f, 0f, 1f, 0f)))
        matrix.postConcat(ColorMatrix().apply { setSaturation(max(0.0, 1 + e.saturation / 100).toFloat()) })
        return ColorMatrixColorFilter(matrix)
    }

    private fun placeholder(canvas: Canvas, box: RectF, label: String, width: Float) {
        canvas.drawRect(box, Paint().apply { color = 0xFFF3F4F6.toInt() })
        canvas.drawRect(box, Paint().apply { color = 0xFFD1D5DB.toInt(); style = Paint.Style.STROKE; strokeWidth = max(1f, width / 960) })
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6B7280.toInt(); textSize = width / 60; textAlign = Paint.Align.CENTER }
        val shown = android.text.TextUtils.ellipsize(label, paint, box.width(), android.text.TextUtils.TruncateAt.END).toString()
        canvas.drawText(shown, box.centerX(), box.centerY() + paint.textSize / 3, paint)
    }
}
