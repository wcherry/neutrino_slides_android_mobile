package com.neutrino.slides.core.deck

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

/** Where something is on a slide, in percent of the slide. */
data class SlideFrame(val x: Double, val y: Double, val w: Double, val h: Double) {
    val maxX get() = x + w
    val maxY get() = y + h
    val midX get() = x + w / 2
    val midY get() = y + h / 2

    fun offset(dx: Double, dy: Double) = copy(x = x + dx, y = y + dy)

    /** Kept on the slide; something larger than the slide keeps covering it. */
    fun clampedToCanvas() = copy(
        x = x.coerceIn(min(0.0, 100 - w), maxOf(0.0, 100 - w)),
        y = y.coerceIn(min(0.0, 100 - h), maxOf(0.0, 100 - h)),
    )
}

/** How a text box is drawn: `TextStyle` in the web's `slideEditorTypes.ts`. */
@JvmInline
value class TextStyle(val json: JsonObject) {
    /** CSS pixels on a slide 960 wide. */
    val fontSize get() = json.double("fontSize") ?: 24.0
    val bold get() = json.bool("bold") ?: false
    val italic get() = json.bool("italic") ?: false
    val underline get() = json.bool("underline") ?: false
    val strikethrough get() = json.bool("strikethrough") ?: false
    val color get() = json.string("color") ?: "#1f2937"
    /** `left`, `center`, `right` or `justify`. */
    val align get() = json.string("align") ?: "left"
    val fontFamily get() = json.string("fontFamily") ?: "Inter"
    val backgroundColor get() = json.string("backgroundColor")
    val lineHeight get() = json.double("lineHeight")
    val spaceBefore get() = json.double("spaceBefore")
    val spaceAfter get() = json.double("spaceAfter")
    /** `none`, `bullet` or `numbered`. */
    val listType get() = json.string("listType")
    val shadow get() = json.bool("shadow") ?: false
    val shadowColor get() = json.string("shadowColor")
    val isBulleted get() = listType == "bullet"
    val isNumbered get() = listType == "numbered"

    fun with(vararg changes: Pair<String, Any?>) = TextStyle(json.with(*changes))

    companion object {
        fun of(
            fontSize: Double = 24.0, bold: Boolean = false, italic: Boolean = false, color: String = "#1f2937",
            align: String = "left", fontFamily: String = "Inter",
        ) = TextStyle(jsonOf("fontSize" to fontSize, "bold" to bold, "italic" to italic, "underline" to false, "color" to color, "align" to align, "fontFamily" to fontFamily))

        val SIZES = 8.0..144.0
        val FAMILIES = listOf("Inter", "Georgia", "Times New Roman", "Courier New", "Verdana", "Trebuchet MS", "Palatino", "Impact")
    }
}

/**
 * One thing on a slide. The kinds this app edits are `text`, `shape`, `line` and `image`; anything
 * else (a live sheet, a video, a diagram, whatever a later web release adds) can be moved, sized and
 * deleted, and is otherwise written back as it came.
 */
data class SlideElement(val json: JsonObject) {
    val id get() = json.string("id") ?: ""
    val type get() = json.string("type") ?: "unknown"
    val isText get() = type == "text"
    val isShape get() = type == "shape"
    val isLine get() = type == "line"
    val isImage get() = type == "image"
    val isKnown get() = type in KNOWN

    // Text
    val content get() = json.string("content") ?: ""
    val style get() = TextStyle(json.obj("style") ?: JsonObject(emptyMap()))

    // Shapes and lines
    val shape get() = json.string("shape") ?: "rect"
    val fill get() = json.string("fill") ?: "#818cf8"
    val stroke get() = json.string("stroke") ?: if (isLine) "#1f2937" else "transparent"
    val strokeWidth get() = json.double("strokeWidth") ?: if (isLine) 2.0 else 0.0
    val strokeDash get() = json.string("strokeDash")
    val x1 get() = json.double("x1") ?: 10.0
    val y1 get() = json.double("y1") ?: 50.0
    val x2 get() = json.double("x2") ?: 90.0
    val y2 get() = json.double("y2") ?: 50.0
    val startArrow get() = json.string("startArrow")
    val endArrow get() = json.string("endArrow")

    // Pictures: a `data:` URL, an `http(s):` one, or `neutrino-drive:<file id>`
    val src get() = json.string("src") ?: ""
    val opacity get() = json.double("opacity") ?: 1.0
    /** Offsets from the untouched picture: −100 is black, 0 is as it was. */
    val brightness get() = json.double("brightness") ?: 0.0
    val contrast get() = json.double("contrast") ?: 0.0
    val saturation get() = json.double("saturation") ?: 0.0
    val objectFit get() = json.string("objectFit") ?: "cover"

    /** Null only for an unknown kind that has no place. */
    val frame: SlideFrame?
        get() {
            if (isLine) return SlideFrame(min(x1, x2), min(y1, y2), abs(x2 - x1), abs(y2 - y1))
            val (w, h) = when (type) { "text" -> 80.0 to 15.0; "shape" -> 20.0 to 20.0; "image" -> 40.0 to 40.0; else -> null to null }
            val at = { key: String, usual: Double? -> json.double(key) ?: usual }
            return SlideFrame(
                at("x", 0.0.takeIf { isKnown }) ?: return null, at("y", 0.0.takeIf { isKnown }) ?: return null,
                at("w", w) ?: return null, at("h", h) ?: return null,
            )
        }

    fun with(vararg changes: Pair<String, Any?>) = SlideElement(json.with(*changes))
    fun withStyle(vararg changes: Pair<String, Any?>) = with("style" to style.with(*changes).json)

    /** Moved or resized. A line keeps which corner each of its ends is in. */
    fun withFrame(to: SlideFrame): SlideElement {
        val from = frame ?: return this
        if (!isLine) return with("x" to to.x, "y" to to.y, "w" to to.w, "h" to to.h)
        fun map(v: Double, origin: Double, size: Double, newOrigin: Double, newSize: Double) = if (size > 0) newOrigin + (v - origin) / size * newSize else newOrigin
        return with(
            "x1" to map(x1, from.x, from.w, to.x, to.w), "x2" to map(x2, from.x, from.w, to.x, to.w),
            "y1" to map(y1, from.y, from.h, to.y, to.h), "y2" to map(y2, from.y, from.h, to.y, to.h),
        )
    }

    fun withNewId() = with("id" to newId())

    /** What it is, for a screen reader, a placeholder and the arrange menu. */
    val displayName: String
        get() = when (type) {
            "text" -> content.trim().take(40).ifEmpty { "Text" }
            "shape" -> ShapeCatalog.label(shape)
            "line" -> "Line"
            "image" -> "Picture"
            "sheetEmbed" -> "Spreadsheet"
            else -> type.replaceFirstChar { it.uppercase() }
        }

    companion object {
        private val KNOWN = setOf("text", "shape", "line", "image")
        const val DRIVE_PREFIX = "neutrino-drive:"

        fun text(frame: SlideFrame, content: String, style: TextStyle, id: String = newId()) =
            SlideElement(jsonOf("id" to id, "type" to "text", "x" to frame.x, "y" to frame.y, "w" to frame.w, "h" to frame.h, "content" to content, "style" to style.json))

        fun shape(shape: String, frame: SlideFrame, fill: String, stroke: String = "transparent", strokeWidth: Double = 0.0, dash: String? = null, id: String = newId()) =
            SlideElement(jsonOf("id" to id, "type" to "shape", "shape" to shape, "x" to frame.x, "y" to frame.y, "w" to frame.w, "h" to frame.h,
                "fill" to fill, "stroke" to stroke, "strokeWidth" to strokeWidth, "strokeDash" to dash))

        fun line(x1: Double, y1: Double, x2: Double, y2: Double, stroke: String, strokeWidth: Double = 2.0, dash: String? = null,
                 startArrow: String? = null, endArrow: String? = null, id: String = newId()) =
            SlideElement(jsonOf("id" to id, "type" to "line", "x1" to x1, "y1" to y1, "x2" to x2, "y2" to y2, "stroke" to stroke, "strokeWidth" to strokeWidth,
                "strokeDash" to dash, "startArrow" to startArrow, "endArrow" to endArrow))
    }
}

/** What is painted behind a slide: `color`, `gradient` or `image`. */
data class SlideBackground(val json: JsonObject) {
    val type get() = json.string("type") ?: "color"
    /** A CSS colour, a CSS gradient, or a picture. The value decides which, not the type: a theme's gradient is stored as a `color`. */
    val value get() = json.string("value") ?: "#ffffff"
    val objectFit get() = json.string("objectFit")
    val isImage get() = type == "image"

    companion object {
        fun color(value: String) = SlideBackground(jsonOf("type" to "color", "value" to value))
        fun gradient(value: String) = SlideBackground(jsonOf("type" to "gradient", "value" to value))
        fun image(value: String, fit: String = "cover") = SlideBackground(jsonOf("type" to "image", "value" to value, "objectFit" to fit))
    }
}

data class Slide(
    val id: String = newId(),
    val background: SlideBackground = SlideBackground.color("#ffffff"),
    val elements: List<SlideElement> = emptyList(),
    val notes: String = "",
    /** A [SlideTransition]'s name, or one this build doesn't know. */
    val transition: String = "fade",
    val extra: JsonObject = JsonObject(emptyMap()),
) {
    fun element(id: String?) = elements.firstOrNull { it.id == id }

    /** The largest text on it. */
    val title: String? get() = elements.filter { it.isText && it.content.isNotBlank() }.maxByOrNull { it.style.fontSize }?.content?.trim()

    val plainText: String get() = (elements.filter { it.isText }.map { it.content } + notes).joinToString(" ").replace(Regex("\\s+"), " ").trim()

    fun duplicated() = copy(id = newId(), elements = elements.map { it.withNewId() })

    val json get() = extra.with("id" to id, "background" to background.json, "elements" to JsonArray(elements.map { it.json }), "notes" to notes, "transition" to transition)

    companion object {
        private val KEYS = setOf("id", "background", "elements", "notes", "transition")

        fun of(json: JsonObject) = Slide(
            json.string("id") ?: newId(), json.obj("background")?.let(::SlideBackground) ?: SlideBackground.color("#ffffff"),
            (json["elements"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::SlideElement) },
            json.string("notes") ?: "", json.string("transition") ?: "none", JsonObject(json.filterKeys { it !in KEYS }),
        )
    }
}

data class SlideTheme(val json: JsonObject) {
    val name get() = json.string("name") ?: "Default"
    val primaryColor get() = json.string("primaryColor") ?: "#4f46e5"
    val backgroundColor get() = json.string("backgroundColor") ?: "#ffffff"
    val textColor get() = json.string("textColor") ?: "#1f2937"
    val accentColor get() = json.string("accentColor") ?: "#818cf8"
    val fontFamily get() = json.string("fontFamily") ?: "Inter"
    val gradient get() = json.string("gradient")
    val backgroundImage get() = json.string("backgroundImage")
    val defaultTransition get() = json.string("defaultTransition") ?: "fade"

    val slideBackground: SlideBackground
        get() = backgroundImage?.takeIf { it.isNotEmpty() }?.let { SlideBackground.image(it) } ?: SlideBackground.color(gradient ?: backgroundColor)

    /** Every slide in this theme. */
    fun applied(to: SlideDeck) = to.copy(theme = this, slides = to.slides.map { slide ->
        slide.copy(background = slideBackground, transition = defaultTransition, elements = slide.elements.map {
            when {
                it.isText -> it.withStyle("color" to textColor, "fontFamily" to fontFamily)
                it.isShape -> it.with("fill" to primaryColor)
                else -> it
            }
        })
    })

    companion object {
        fun of(name: String, primary: String, background: String, text: String, accent: String, font: String = "Inter", transition: String = "fade",
               gradient: String? = null, image: String? = null) = SlideTheme(jsonOf("name" to name, "primaryColor" to primary, "backgroundColor" to background,
            "textColor" to text, "accentColor" to accent, "fontFamily" to font, "backgroundImage" to image, "gradient" to gradient, "defaultTransition" to transition))

        val DEFAULT = of("Default", "#4f46e5", "#ffffff", "#1f2937", "#818cf8")

        val BUILT_IN = listOf(
            DEFAULT,
            of("Midnight", "#818cf8", "#0f172a", "#e2e8f0", "#38bdf8"),
            of("Paper", "#b45309", "#faf7f0", "#3f3f46", "#d97706", transition = "dissolve"),
            of("Forest", "#15803d", "#f0fdf4", "#14532d", "#4ade80"),
            of("Ink", "#e5e7eb", "#111827", "#f9fafb", "#9ca3af", transition = "slide"),
            of("Dusk", "#c084fc", "#1a1a2e", "#ede9fe", "#f472b6", gradient = "linear-gradient(135deg, #0f0c29 0%, #302b63 50%, #24243e 100%)"),
        )
    }
}

/** The title and body styles that a layout builds from. */
data class SlideMaster(val json: JsonObject) {
    val background get() = json.string("background") ?: "#ffffff"
    val titleFontSize get() = json.double("titleFontSize") ?: 40.0
    val titleBold get() = json.bool("titleBold") ?: true
    val titleColor get() = json.string("titleColor") ?: "#1f2937"
    val bodyFontSize get() = json.double("bodyFontSize") ?: 24.0
    val bodyBold get() = json.bool("bodyBold") ?: false
    val bodyColor get() = json.string("bodyColor") ?: "#6b7280"

    companion object {
        fun of(background: String, titleFontSize: Double, titleBold: Boolean, titleColor: String, bodyFontSize: Double, bodyBold: Boolean, bodyColor: String) =
            SlideMaster(jsonOf("background" to background, "titleFontSize" to titleFontSize, "titleBold" to titleBold, "titleColor" to titleColor,
                "bodyFontSize" to bodyFontSize, "bodyBold" to bodyBold, "bodyColor" to bodyColor))

        val DEFAULT = of("#ffffff", 40.0, true, "#1f2937", 24.0, false, "#6b7280")
    }
}

/**
 * The pictures a deck only refers to, as they were in the file it came from: a save has to put them
 * back, or PowerPoint would show empty boxes. Not part of what the deck *is*, so any two are equal.
 */
class DeckPictures(val bySource: Map<String, PptxPicture> = emptyMap()) {
    operator fun get(source: String): PptxPicture = PptxPicture.ofDataUrl(source) ?: bySource[source] ?: PptxPicture.MISSING
    override fun equals(other: Any?) = other is DeckPictures
    override fun hashCode() = 0
}

data class SlideDeck(
    val slides: List<Slide>,
    val theme: SlideTheme = SlideTheme.DEFAULT,
    /** Absent when it was: a deck shouldn't gain one because a phone opened it. */
    val master: SlideMaster? = null,
    val pictures: DeckPictures = DeckPictures(),
    val extra: JsonObject = JsonObject(emptyMap()),
) {
    val effectiveMaster get() = master ?: SlideMaster.DEFAULT

    /**
     * The master, with the theme's text colour where nobody chose one: the usual dark title can't be
     * read on a dark theme. `masterForNewText` in the web's `slideEditorConstants.ts`.
     */
    val masterForNewText: SlideMaster
        get() {
            val usual = SlideMaster.DEFAULT
            val own = effectiveMaster
            if (theme.textColor.lowercase() == usual.titleColor) return own
            return SlideMaster(own.json.with("titleColor" to if (own.titleColor == usual.titleColor) theme.textColor else own.titleColor,
                "bodyColor" to if (own.bodyColor == usual.bodyColor) theme.textColor else own.bodyColor))
        }

    fun encoded(): ByteArray = PptxCodec.encode(this)

    val json get() = extra.with("slides" to JsonArray(slides.map { it.json }), "theme" to theme.json, "master" to master?.json)

    companion object {
        /** What the web shows for a new file: one title slide. */
        val empty: SlideDeck
            get() = SlideDeck(
                listOf(Slide(elements = listOf(
                    SlideElement.text(SlideFrame(10.0, 30.0, 80.0, 20.0), "Click to add title", TextStyle.of(40.0, bold = true, align = "center")),
                    SlideElement.text(SlideFrame(15.0, 55.0, 70.0, 15.0), "Click to add subtitle", TextStyle.of(24.0, color = "#6b7280", align = "center")),
                ))),
                master = SlideMaster.DEFAULT,
            )

        fun of(json: JsonObject): SlideDeck? {
            val slides = (json["slides"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(Slide::of) }
            if (slides.isEmpty()) return null
            return SlideDeck(slides, json.obj("theme")?.let(::SlideTheme) ?: SlideTheme.DEFAULT, json.obj("master")?.let(::SlideMaster),
                extra = JsonObject(json.filterKeys { it !in setOf("slides", "theme", "master") }))
        }

        /** A deck's file. One made moments ago has no body at all, and what can't be read opens the same way. */
        fun decode(data: ByteArray): SlideDeck = if (data.isEmpty()) empty else runCatching { PptxCodec.decode(data) }.getOrNull() ?: empty
    }
}

private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz"

/** Eight characters, as the web's `uid()` makes them. */
fun newId(): String = String(CharArray(8) { ALPHABET[Random.nextInt(ALPHABET.length)] })

/** How a slide arrives. */
enum class SlideTransition(val stored: String, val title: String) {
    NONE("none", "None"), FADE("fade", "Fade"), DISSOLVE("dissolve", "Dissolve"), SLIDE_RIGHT("slide", "Slide Right"), SLIDE_LEFT("slide-left", "Slide Left"),
    FLIP("flip", "Flip"), CUBE("cube", "Cube"), GALLERY("gallery", "Gallery"), PIXELATE("pixelate", "Pixelate"), COVER("cover", "Cover"), WIPE("wipe", "Wipe"), ZOOM("zoom", "Zoom");

    companion object {
        /** One this build doesn't know plays as a fade. */
        fun of(stored: String) = entries.firstOrNull { it.stored == stored } ?: FADE
    }
}
