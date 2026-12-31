package com.neutrino.slides.core.deck

import com.neutrino.shared.core.ooxml.OoxmlNamespace
import com.neutrino.shared.core.ooxml.OoxmlPackage
import com.neutrino.shared.core.ooxml.XmlElement
import com.neutrino.shared.core.ooxml.ZipArchive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.min

/**
 * A `.pptx` as a deck: one Neutrino wrote, one PowerPoint has saved since, or one that was never here.
 * The iOS app's `PptxReader`, itself the web's `read.ts`, so a deck opens alike on all three.
 *
 * What the slides say is read first. Then, for something that carries one of our tags, each value the
 * tag remembers is used where the slides still say what writing it says: the remembered element is
 * written again, and that is read. So there is no second list of what survives and what doesn't.
 *
 * Lossy for a deck from elsewhere: one text style for each box, no tables, charts or SmartArt, nothing
 * that a layout or a master draws besides the background.
 */
object PptxReader {
    fun read(zip: ZipArchive): SlideDeck? = PptxPackage(zip).deck()
}

// ── Reading XML ─────────────────────────────────────────────────────────────────────────────────

private fun XmlElement.number(name: String) = attribute(name)?.toDoubleOrNull()
private val XmlElement.placeholder get() = element("nvSpPr")?.element("nvPr")?.element("ph")
private fun XmlElement?.relationship(name: String = "embed") = this?.attribute(name, OoxmlNamespace.R) ?: ""
private fun isOn(value: String?) = value == "1" || value == "true"

/** The text of a `txBody`, a line for each paragraph. */
private val XmlElement?.lines: String
    get() = this?.elements("p").orEmpty().joinToString("\n") { p ->
        p.children.joinToString("") { when (it.localName) { "r", "fld" -> it.element("t")?.textContent ?: ""; "br" -> "\n"; else -> "" } }
    }

/** A number as JavaScript writes it. */
private fun plain(value: Double, places: Int) = number(rounded(value, places)).content

// ── Colours ─────────────────────────────────────────────────────────────────────────────────────

/** The theme's colours by slot (`dk1`) and by the role a slide asks for (`tx1`), which the master hands out. */
private class ThemeColors(theme: XmlElement?, colorMap: XmlElement?) {
    val bySlot: Map<String, String> = buildMap {
        for (slot in theme?.descendant("clrScheme")?.children.orEmpty()) {
            val color = slot.children.firstOrNull()
            put(slot.localName, (color?.attribute(if (color.localName == "sysClr") "lastClr" else "val") ?: "000000").lowercase())
        }
        val slots = toMap()
        for ((role, usual) in listOf("bg1" to "lt1", "tx1" to "dk1", "bg2" to "lt2", "tx2" to "dk2")) (slots[colorMap?.attribute(role) ?: usual])?.let { put(role, it) }
    }

    /** The colour directly inside a fill, a gradient stop or a style reference, as CSS. */
    fun css(container: XmlElement?): String? {
        for (child in container?.children.orEmpty()) {
            val value = child.attribute("val") ?: ""
            val base = when (child.localName) {
                "srgbClr" -> value
                "schemeClr" -> bySlot[value] ?: "000000"
                "sysClr" -> child.attribute("lastClr") ?: "000000"
                "prstClr" -> PRESET[value.lowercase()] ?: "000000"
                else -> continue
            }
            val hex = modified(base, child)
            val alpha = ((child.element("alpha")?.number("val") ?: 100_000.0) / 100_000).coerceIn(0.0, 1.0)
            val rgb = hex.toIntOrNull(16)
            if (alpha >= 1 || rgb == null) return "#$hex"
            return "rgba(${(rgb shr 16) and 255}, ${(rgb shr 8) and 255}, ${rgb and 255}, ${plain(alpha, 3)})"
        }
        return null
    }

    fun gradient(fill: XmlElement): String {
        val stops = fill.element("gsLst")?.elements("gs").orEmpty().map { (css(it) ?: "#000000") to (it.number("pos") ?: 0.0) / 1000 }
        if (stops.size < 2) return stops.firstOrNull()?.first ?: "linear-gradient(90deg, #cccccc, #ffffff)"
        val degrees = ((fill.element("lin")?.number("ang") ?: 0.0) / 60_000 + 90) % 360
        return "linear-gradient(${roundedInt(degrees)}deg, ${stops.sortedBy { it.second }.joinToString(", ") { "${it.first} ${plain(it.second, 2)}%" }})"
    }

    private fun modified(hex: String, e: XmlElement): String {
        val padded = hex.padStart(6, '0')
        fun amount(name: String) = e.element(name)?.let { (it.number("val") ?: 100_000.0) / 100_000 }
        val names = listOf("lumMod", "lumOff", "shade", "tint")
        if (names.all { e.element(it) == null }) return padded.lowercase()
        val value = padded.take(6).toIntOrNull(16) ?: return "000000"
        var (h, s, l) = hsl(((value shr 16) and 255) / 255.0, ((value shr 8) and 255) / 255.0, (value and 255) / 255.0)
        amount("lumMod")?.let { l *= it }
        amount("lumOff")?.let { l += it }
        amount("shade")?.let { l *= it }
        amount("tint")?.let { l += (1 - l) * (1 - it) }
        return rgb(h, s, l.coerceIn(0.0, 1.0)).joinToString("") { "%02x".format(roundedInt(it * 255).coerceIn(0, 255)) }
    }

    private fun hsl(r: Double, g: Double, b: Double): Triple<Double, Double, Double> {
        val high = maxOf(r, g, b)
        val low = minOf(r, g, b)
        val l = (high + low) / 2
        if (high == low) return Triple(0.0, 0.0, l)
        val d = high - low
        val h = when (high) { r -> (g - b) / d + (if (g < b) 6 else 0); g -> (b - r) / d + 2; else -> (r - g) / d + 4 } / 6
        return Triple(h, if (l > 0.5) d / (2 - high - low) else d / (high + low), l)
    }

    private fun rgb(h: Double, s: Double, l: Double): List<Double> {
        if (s == 0.0) return listOf(l, l, l)
        val q = if (l < 0.5) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        return listOf(h + 1.0 / 3, h, h - 1.0 / 3).map {
            val t = if (it < 0) it + 1 else if (it > 1) it - 1 else it
            when { t < 1.0 / 6 -> p + (q - p) * 6 * t; t < 0.5 -> q; t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6; else -> p }
        }
    }

    companion object {
        private val PRESET = mapOf(
            "white" to "ffffff", "black" to "000000", "red" to "ff0000", "green" to "008000", "blue" to "0000ff", "yellow" to "ffff00", "cyan" to "00ffff",
            "magenta" to "ff00ff", "orange" to "ffa500", "purple" to "800080", "gray" to "808080", "grey" to "808080", "darkgray" to "a9a9a9", "lightgray" to "d3d3d3",
            "brown" to "a52a2a", "pink" to "ffc0cb", "navy" to "000080", "teal" to "008080", "steelblue" to "4682b4",
        )
    }
}

// ── Groups ──────────────────────────────────────────────────────────────────────────────────────

private class Box(val x: Double, val y: Double, val cx: Double, val cy: Double)

/** Out of the space of the groups that a shape sits in, which have an origin and a scale of their own. */
private class GroupTransform(val sx: Double = 1.0, val sy: Double = 1.0, val dx: Double = 0.0, val dy: Double = 0.0) {
    fun inside(group: XmlElement): GroupTransform {
        fun pair(name: String, a: String, b: String) = group.element(name).let { (it?.number(a) ?: 0.0) to (it?.number(b) ?: 0.0) }
        val off = pair("off", "x", "y")
        val ext = pair("ext", "cx", "cy")
        val childOff = pair("chOff", "x", "y")
        val childExt = pair("chExt", "cx", "cy")
        val x = if (childExt.first > 0) ext.first / childExt.first else 1.0
        val y = if (childExt.second > 0) ext.second / childExt.second else 1.0
        return GroupTransform(sx * x, sy * y, dx + (off.first - childOff.first * x) * sx, dy + (off.second - childOff.second * y) * sy)
    }

    fun apply(xfrm: XmlElement): Box? {
        val off = xfrm.element("off") ?: return null
        val ext = xfrm.element("ext") ?: return null
        return Box(dx + (off.number("x") ?: 0.0) * sx, dy + (off.number("y") ?: 0.0) * sy, (ext.number("cx") ?: 0.0) * sx, (ext.number("cy") ?: 0.0) * sy)
    }

    companion object { val NONE = GroupTransform() }
}

// ── One slide ───────────────────────────────────────────────────────────────────────────────────

/** What reading a slide's elements needs of the file around them. [picture] is by relationship id. */
private class SlideSource(
    val colors: ThemeColors = ThemeColors(null, null), val font: String = "",
    val width: Double = PptxWriter.WIDTH.toDouble(), val height: Double = PptxWriter.HEIGHT.toDouble(),
    val layout: XmlElement? = null, val master: XmlElement? = null, val picture: (String) -> PptxPicture? = { null },
) {
    private fun box(xfrm: XmlElement?, transform: GroupTransform): SlideFrame? {
        val raw = xfrm?.let(transform::apply) ?: return null
        return SlideFrame(raw.x / width * 100, raw.y / height * 100, raw.cx / width * 100, raw.cy / height * 100)
    }

    /** An element as the slide has it, not named yet. [kind] is what our tag calls it: a text box is one even while it is empty. */
    fun element(node: XmlElement, transform: GroupTransform, kind: String? = null): SlideElement? = when (node.localName) {
        "sp" -> shape(node, transform, kind)
        "pic" -> picture(node, transform)
        "cxnSp" -> connector(node.element("spPr"), transform)
        else -> null
    }

    private fun line(spPr: XmlElement?): Triple<String?, Double, String?> {
        val ln = spPr?.element("ln")
        val stroke = if (ln?.element("noFill") == null) colors.css(ln?.element("solidFill")) else null
        val dash = ln?.element("prstDash")?.attribute("val")?.takeIf { it != "solid" }?.let { if ("dot" in it.lowercase()) "2 4" else "8 4" }
        return Triple(stroke, ln?.number("w")?.let { rounded(it / 12_700, 2) } ?: 1.0, dash)
    }

    private fun connector(spPr: XmlElement?, transform: GroupTransform): SlideElement? {
        val xfrm = spPr?.element("xfrm") ?: return null
        val b = box(xfrm, transform)?.takeIf { it.w != 0.0 || it.h != 0.0 } ?: return null
        val flipH = isOn(xfrm.attribute("flipH"))
        val flipV = isOn(xfrm.attribute("flipV"))
        val (stroke, width, dash) = line(spPr)
        fun end(tag: String) = when (spPr.element("ln")?.element(tag)?.attribute("type") ?: "none") { "none" -> "none"; "triangle", "stealth" -> "triangle"; else -> "arrow" }
        return SlideElement.line(if (flipH) b.maxX else b.x, if (flipV) b.maxY else b.y, if (flipH) b.x else b.maxX, if (flipV) b.y else b.maxY,
            stroke ?: "#000000", width, dash, end("headEnd"), end("tailEnd"), id = "")
    }

    private fun shape(sp: XmlElement, transform: GroupTransform, kind: String?): SlideElement? {
        val spPr = sp.element("spPr")
        val placeholder = sp.placeholder
        if (placeholder?.attribute("type") in FURNITURE) return null
        val preset = spPr?.element("prstGeom")?.attribute("prst") ?: "rect"
        if (preset == "line") return connector(spPr, transform)
        val own = spPr?.element("xfrm")
        // A placeholder says where it is only when that isn't where its layout has it.
        val place = own ?: listOf(layout, master).firstNotNullOfOrNull { same(it, placeholder)?.element("spPr")?.element("xfrm") }
        val frame = box(place, if (own == null) GroupTransform.NONE else transform)?.takeIf { it.w > 0 && it.h > 0 } ?: return null

        val content = sp.element("txBody").lines
        if (kind == "text" || kind == null && content.isNotBlank()) return SlideElement.text(frame, if (kind == null) content.trim() else content, style(sp), id = "")
        if (placeholder != null) return null

        var fill = spPr?.element("gradFill")?.let(colors::gradient) ?: colors.css(spPr?.element("solidFill"))
        // No fill of its own: the style's, which is how a shape from PowerPoint's gallery gets one.
        if (fill == null && spPr?.element("noFill") == null) fill = colors.css(sp.element("style")?.element("fillRef"))
        val (stroke, width, dash) = line(spPr)
        if (kind == null && fill == null && stroke == null) return null
        val name = if (preset == "chevron" && isOn(own?.attribute("flipH"))) "chevron-l" else SHAPES[preset] ?: "rect"
        return SlideElement.shape(name, frame, fill ?: "transparent", stroke ?: "transparent", if (stroke == null) 0.0 else width, dash, id = "")
    }

    /** A shape with words in it, as the two elements it takes here. Null for only a shape, or only a box of text. */
    fun labelled(sp: XmlElement, transform: GroupTransform): Pair<SlideElement, SlideElement>? {
        if (sp.localName != "sp" || sp.placeholder != null || sp.element("nvSpPr")?.element("cNvSpPr")?.attribute("txBox") == "1") return null
        val shape = shape(sp, transform, "shape")?.takeIf { it.isShape && (it.fill != "transparent" || it.stroke != "transparent") } ?: return null
        val words = shape(sp, transform, null)?.takeIf { it.isText }?.withStyle("backgroundColor" to null) ?: return null
        val box = shape.frame!!
        val points = words.content.split("\n").size * words.style.fontSize * (words.style.lineHeight ?: PptxWriter.NATURAL_LINE) * 0.75
        val h = min(box.h, points * 12_700 / height * 100)
        val down = when (sp.element("txBody")?.element("bodyPr")?.attribute("anchor")) { "ctr" -> (box.h - h) / 2; "b" -> box.h - h; else -> 0.0 }
        return shape to words.withFrame(box.copy(y = box.y + down, h = h))
    }

    private fun picture(pic: XmlElement, transform: GroupTransform): SlideElement? {
        val blip = pic.element("blipFill")?.element("blip")
        val picture = picture(blip.relationship()) ?: return null
        val f = box(pic.element("spPr")?.element("xfrm"), transform)?.takeIf { it.w > 0 && it.h > 0 } ?: return null
        fun amount(name: String) = rounded((blip?.element("lum")?.number(name) ?: 0.0) / 1000, 2)
        return SlideElement(jsonOf("id" to "", "type" to "image", "x" to f.x, "y" to f.y, "w" to f.w, "h" to f.h, "src" to picture.dataUrl,
            "opacity" to rounded((blip?.element("alphaModFix")?.number("amt") ?: 100_000.0) / 100_000, 3), "tintStrength" to 0,
            "brightness" to amount("bright"), "contrast" to amount("contrast"), "saturation" to 0, "warmth" to 0, "objectFit" to "cover"))
    }

    /** The placeholder of a layout or a master that [wanted] takes after. */
    private fun same(tree: XmlElement?, wanted: XmlElement?): XmlElement? {
        if (tree == null || wanted == null) return null
        fun kind(ph: XmlElement?) = when (val type = ph?.attribute("type") ?: "body") { "ctrTitle" -> "title"; "subTitle", "obj" -> "body"; else -> type }
        val shapes = tree.descendants("sp").filter { it.placeholder != null && kind(it.placeholder) == kind(wanted) }
        val index = wanted.attribute("idx")
        return shapes.firstOrNull { index != null && it.placeholder?.attribute("idx") == index } ?: shapes.firstOrNull()
    }

    private fun style(sp: XmlElement): TextStyle {
        val body = sp.element("txBody")
        val ph = sp.placeholder
        val paragraphs = body?.elements("p").orEmpty()
        val first = paragraphs.firstOrNull { it.element("r") != null } ?: paragraphs.firstOrNull()
        val pPr = first?.element("pPr")
        val level = "lvl${(pPr?.number("lvl") ?: 0.0).toInt() + 1}pPr"
        val role = if (ph == null) "otherStyle" else if ("title" in (ph.attribute("type") ?: "").lowercase()) "titleStyle" else "bodyStyle"
        val inherited = listOfNotNull(
            body?.element("lstStyle")?.element(level),
            same(layout, ph)?.element("txBody")?.element("lstStyle")?.element(level),
            same(master, ph)?.element("txBody")?.element("lstStyle")?.element(level),
            master?.element("txStyles")?.element(role)?.element(level),
        )
        // Nearest first: the run, then its paragraph, then what the placeholder inherits.
        val runs = listOfNotNull(first?.element("r")?.element("rPr") ?: first?.element("endParaRPr"), pPr?.element("defRPr")) + inherited.mapNotNull { it.element("defRPr") }
        val paras = listOfNotNull(pPr) + inherited
        fun attribute(name: String) = runs.firstNotNullOfOrNull { it.attribute(name) }

        val shrunk = (body?.element("bodyPr")?.element("normAutofit")?.number("fontScale") ?: 100_000.0) / 100_000
        val size = (attribute("sz")?.toDoubleOrNull() ?: 1800.0) * shrunk
        val face = runs.mapNotNull { it.element("latin")?.attribute("typeface") }.firstOrNull { it.isNotEmpty() && !it.startsWith("+") }
        val bullet = paras.firstNotNullOfOrNull { p -> p.children.firstOrNull { it.localName in setOf("buNone", "buChar", "buAutoNum") } }?.localName
        val lineHeight = paras.firstNotNullOfOrNull { it.element("lnSpc")?.element("spcPct")?.number("val") }
        val shadow = runs.firstNotNullOfOrNull { it.element("effectLst")?.element("outerShdw") }
        fun space(tag: String, among: List<XmlElement>): Double? = among.maxOfOrNull { p ->
            val e = p.element("pPr")?.element(tag)
            e?.element("spcPts")?.number("val") ?: ((e?.element("spcPct")?.number("val") ?: 0.0) / 100_000 * size)
        }?.takeIf { it > 0 }?.let { rounded(it / 75, 2) }

        return TextStyle(jsonOf(
            "fontSize" to rounded(size / 75, 2).coerceIn(1.0, 1000.0),
            "bold" to isOn(attribute("b")), "italic" to isOn(attribute("i")), "underline" to ((attribute("u") ?: "none") != "none"),
            "color" to (runs.firstNotNullOfOrNull { colors.css(it.element("solidFill")) } ?: colors.bySlot["tx1"]?.let { "#$it" } ?: "#1f2937"),
            "align" to when (paras.firstNotNullOfOrNull { it.attribute("algn") }) { "ctr" -> "center"; "r" -> "right"; "just", "dist" -> "justify"; else -> "left" },
            "fontFamily" to (face ?: font),
            "strikethrough" to ((attribute("strike") ?: "noStrike") != "noStrike"),
            "backgroundColor" to colors.css(sp.element("spPr")?.element("solidFill")),
            "lineHeight" to lineHeight?.let { rounded(it / 100_000 * PptxWriter.NATURAL_LINE, 2) },
            "spaceBefore" to space("spcBef", paragraphs.drop(1)), "spaceAfter" to space("spcAft", paragraphs.dropLast(1)),
            "listType" to when (bullet) { "buChar" -> "bullet"; "buAutoNum" -> "numbered"; else -> null },
            "shadow" to shadow?.let { true }, "shadowColor" to colors.css(shadow),
        ))
    }

    fun background(part: XmlElement?, picture: (String) -> PptxPicture? = this.picture): SlideBackground? {
        val bg = part?.element("cSld")?.element("bg")
        val properties = bg?.element("bgPr")
        properties?.element("gradFill")?.let { return SlideBackground.gradient(colors.gradient(it)) }
        properties?.element("blipFill")?.element("blip")?.let { picture(it.relationship()) }?.let { return SlideBackground.image(it.dataUrl) }
        return colors.css(properties?.element("solidFill") ?: bg?.element("bgRef"))?.let(SlideBackground::color)
    }

    // ── With what the tags remember ─────────────────────────────────────────────────────────────

    /** The element that a tagged shape is now. [pictures] gathers those the deck only refers to. */
    fun tagged(node: XmlElement, tag: JsonObject, transform: GroupTransform, pictures: MutableMap<String, PptxPicture>): SlideElement? {
        val hash = tag.string("picture")
        var then = tag.with("picture" to null, "id" to "")
        val kind = then.string("type") ?: ""
        if (kind !in setOf("text", "shape", "line", "image")) {
            // It stands for something that PowerPoint can only move and size.
            val b = box(if (node.localName == "graphicFrame") node.element("xfrm") else node.element("spPr")?.element("xfrm"), transform) ?: return null
            val was = SlideElement(then).frame ?: return null
            fun values(f: SlideFrame) = jsonOf("x" to f.x, "y" to f.y, "w" to f.w, "h" to f.h)
            fun exact(percent: Double, extent: Int) = PptxWriter.emu(percent, extent).toDouble() / extent * 100
            val written = SlideFrame(exact(was.x, PptxWriter.WIDTH), exact(was.y, PptxWriter.HEIGHT), exact(was.w, PptxWriter.WIDTH), exact(was.h, PptxWriter.HEIGHT))
            return SlideElement(JsonObject(then + PptxTag.remembered(settled(values(b)), values(was), settled(values(written)))))
        }

        var now = element(node, transform, kind)?.takeIf { it.type == kind }?.json ?: return null
        var source: JsonElement? = null
        if (kind == "image") {
            val picture = picture(node.element("blipFill")?.element("blip").relationship())
            val missing = picture == PptxPicture.MISSING
            // Another picture may have been put in its place, or a smaller copy of it.
            val same = missing || picture != null && picture.hash == hash
            source = if (same) then["src"] ?: now["src"] else now["src"]
            val url = (source as? JsonPrimitive)?.content
            if (url != null && picture != null && same && !missing && !url.startsWith("data:")) pictures[url] = picture
            then = then.with("src" to "")
            now = now.with("src" to "")
        } else if (kind == "text") {
            then = then.with("content" to now["content"])
        }
        val again = written(PptxWriter.element(SlideElement(then), SlideParts(null)))?.children?.firstOrNull()?.let { PLAIN.element(it, GroupTransform.NONE, kind) }?.json
        val written = again?.let { if (kind == "image") it.with("src" to "") else it } ?: now
        val out = PptxTag.remembered(settled(now), then, settled(written))
        return SlideElement(if (source == null) out else out.with("src" to source))
    }

    /** The background that a slide has now, by the same rule. */
    fun background(now: SlideBackground, tag: JsonObject, picture: PptxPicture?, pictures: MutableMap<String, PptxPicture>): SlideBackground {
        val values = tag.obj("background") ?: return now
        if (values.string("type") == "image") {
            val missing = picture == PptxPicture.MISSING
            if (!now.isImage || picture == null || !missing && picture.hash != tag.string("picture")) return now
            val then = SlideBackground(if ("value" in values) values else values.with("value" to now.value))
            if (!missing && !then.value.startsWith("data:")) pictures[then.value] = picture
            return then
        }
        val then = SlideBackground(values)
        val xml = written("<p:cSld>${PptxWriter.background(then, SlideParts(null))}</p:cSld>")
        return if (PLAIN.background(xml) == now) then else now
    }

    companion object {
        private val FURNITURE = setOf("sldNum", "dt", "ftr", "hdr")

        /** What our own writer refers to: nothing but literal colours, and one picture. */
        private val PLAIN = SlideSource(picture = { PptxPicture.MISSING })

        private fun written(xml: String) = XmlElement.parse("<x ${PptxWriter.NAMESPACES}>$xml</x>")

        /** Compared at the precision that an EMU has, on a slide of any size. */
        private fun settled(values: JsonObject) = JsonObject(values.mapValues { (key, value) ->
            if (key in setOf("x", "y", "w", "h", "x1", "y1", "x2", "y2")) values.double(key)?.let { number(rounded(it, 3)) } ?: value else value
        })

        /** The nearest thing there is to each of PowerPoint's. */
        private val SHAPES = mapOf(
            "rect" to "rect", "roundRect" to "rounded-rect", "ellipse" to "circle", "triangle" to "triangle", "rtTriangle" to "right-triangle",
            "parallelogram" to "parallelogram", "trapezoid" to "trapezoid", "diamond" to "diamond", "pentagon" to "pentagon", "hexagon" to "hexagon", "octagon" to "octagon",
            "cross" to "cross", "plus" to "cross", "heart" to "heart", "star4" to "star4", "star5" to "star5", "star6" to "star6",
            "star7" to "star5", "star8" to "star5", "star10" to "star5", "star12" to "star5", "star16" to "star5",
            "rightArrow" to "arrow-right", "leftArrow" to "arrow-left", "upArrow" to "arrow-up", "downArrow" to "arrow-down", "leftRightArrow" to "arrow-lr", "upDownArrow" to "arrow-ud",
            "chevron" to "chevron-r", "leftChevron" to "chevron-l", "homePlate" to "arrow-pentagon", "notchedRightArrow" to "arrow-notched", "quadArrow" to "arrow-quad",
            "wedgeRectCallout" to "callout-rect", "wedgeRoundRectCallout" to "callout-rounded", "wedgeEllipseCallout" to "callout-oval", "cloudCallout" to "callout-cloud",
        )
    }
}

// ── The package ─────────────────────────────────────────────────────────────────────────────────

private class Theme(val colors: ThemeColors, val font: String, val name: String) {
    val asDeckTheme: SlideTheme
        get() {
            val usual = SlideTheme.DEFAULT
            fun css(slot: String, otherwise: String) = colors.bySlot[slot]?.let { "#$it" } ?: otherwise
            return SlideTheme.of(name.ifEmpty { usual.name }, css("accent1", usual.primaryColor), css("lt1", usual.backgroundColor), css("dk1", usual.textColor), css("accent2", usual.accentColor), font)
        }

    /** The master as a deck has one. */
    fun master(root: XmlElement?): SlideMaster {
        val usual = SlideMaster.DEFAULT
        fun style(role: String) = root?.element("txStyles")?.element(role)?.element("lvl1pPr")?.element("defRPr")
        val title = style("titleStyle")
        val body = style("bodyStyle")
        val bg = root?.element("cSld")?.element("bg")
        return SlideMaster.of(
            colors.css(bg?.element("bgPr")?.element("solidFill") ?: bg?.element("bgRef")) ?: usual.background,
            title?.number("sz")?.let { rounded(it / 75, 2) } ?: usual.titleFontSize, isOn(title?.attribute("b")), colors.css(title?.element("solidFill")) ?: usual.titleColor,
            body?.number("sz")?.let { rounded(it / 75, 2) } ?: usual.bodyFontSize, isOn(body?.attribute("b")), colors.css(body?.element("solidFill")) ?: usual.bodyColor,
        )
    }

    companion object {
        fun of(root: XmlElement?, colorMap: XmlElement?): Theme {
            val face = root?.descendant("minorFont")?.element("latin")?.attribute("typeface") ?: ""
            return Theme(ThemeColors(root, colorMap), if (face.isEmpty() || face.startsWith("+")) "Inter" else face, root?.attribute("name") ?: "")
        }
    }
}

private class PptxPackage(private val zip: ZipArchive) {
    private class Rel(val type: String, val target: String)

    private val documents = HashMap<String, XmlElement?>()
    private val relationships = HashMap<String, Map<String, Rel>>()
    private val pictures = HashMap<String, PptxPicture?>()
    private val themes = HashMap<String?, Theme>()

    private fun document(path: String?): XmlElement? = path?.let { documents.getOrPut(it) { zip.text(it)?.let(XmlElement::parse) } }

    private fun rels(path: String): Map<String, Rel> = relationships.getOrPut(path) {
        document(OoxmlPackage.relsPart(path))?.elements("Relationship").orEmpty().filter { it.attribute("TargetMode") != "External" }.mapNotNull {
            val target = it.attribute("Target") ?: return@mapNotNull null
            (it.attribute("Id") ?: return@mapNotNull null) to Rel(it.attribute("Type")?.substringAfterLast('/') ?: "", OoxmlPackage.resolve(target, path.substringBeforeLast('/', "")))
        }.toMap()
    }

    private fun related(path: String?, type: String) = path?.let { rels(it).entries.sortedBy { e -> e.key }.firstOrNull { e -> e.value.type == type }?.value?.target }

    private fun picture(id: String, path: String?): PptxPicture? {
        val target = path?.let { rels(it)[id]?.target } ?: return null
        return pictures.getOrPut(target) { zip.data(target)?.let { PptxPicture(it, target.substringAfterLast('.', "png").lowercase()) } }
    }

    /** What we wrote on the tag that [holder] names, if it is one of ours. */
    private fun tag(holder: XmlElement?, path: String): JsonObject? = holder?.element("custDataLst")?.elements("tags").orEmpty().firstNotNullOfOrNull { reference ->
        document(rels(path)[reference.relationship("id")]?.target)?.elements("tag")?.firstOrNull { it.attribute("name") == PptxTag.NAME }?.attribute("val")?.let(::parseObject)
    }

    /** In the order they are shown, or by number when nothing says what that is. */
    private fun slidePaths(): List<String> {
        val ordered = document(PRESENTATION)?.element("sldIdLst")?.elements("sldId").orEmpty().mapNotNull { rels(PRESENTATION)[it.relationship("id")]?.target }.filter { it in zip }
        return ordered.ifEmpty {
            zip.names.filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }.sortedBy { it.removePrefix("ppt/slides/slide").removeSuffix(".xml").toIntOrNull() ?: 0 }
        }
    }

    private fun theme(master: String?) = themes.getOrPut(master) {
        val path = related(master, "theme") ?: zip.names.sorted().firstOrNull { it.startsWith("ppt/theme/theme") && it.endsWith(".xml") }
        Theme.of(document(path), document(master)?.element("clrMap"))
    }

    fun deck(): SlideDeck? {
        val presentation = document(PRESENTATION)
        val size = presentation?.element("sldSz")
        val width = size?.number("cx")?.takeIf { it > 0 } ?: PptxWriter.WIDTH.toDouble()
        val height = size?.number("cy")?.takeIf { it > 0 } ?: PptxWriter.HEIGHT.toDouble()
        val kept = HashMap<String, PptxPicture>()
        val slideIds = HashSet<String>()
        val elementIds = HashSet<String>()
        val slides = mutableListOf<Slide>()
        var firstMaster: String? = null

        slidePaths().forEachIndexed { index, path ->
            val root = document(path) ?: return@forEachIndexed
            val layoutPath = related(path, "slideLayout")
            val masterPath = related(layoutPath, "slideMaster")
            if (firstMaster == null) firstMaster = masterPath
            val theme = theme(masterPath)
            val source = SlideSource(theme.colors, theme.font, width, height, document(layoutPath), document(masterPath)) { picture(it, path) }

            val tag = tag(root.element("cSld"), path)
            val id = unique(tag?.string("id"), "s${index + 1}", slideIds)
            val elements = mutableListOf<SlideElement>()
            fun add(element: SlideElement?, own: String? = null) {
                if (element != null) elements += element.with("id" to unique(own, "${id}e${elements.size + 1}", elementIds))
            }
            fun collect(tree: XmlElement?, transform: GroupTransform) {
                for (node in tree?.children.orEmpty()) {
                    if (node.localName == "grpSp") {
                        collect(node, node.element("grpSpPr")?.element("xfrm")?.let(transform::inside) ?: transform)
                        continue
                    }
                    val known = tag(node.children.firstOrNull { it.element("nvPr") != null }?.element("nvPr"), path)
                    val kind = known?.string("type")
                    val labelled = if (kind == null || kind == "shape") source.labelled(node, transform) else null
                    if (known != null && kind != null) add(source.tagged(node, known, transform, kept), known.string("id"))
                    else add(labelled?.first ?: source.element(node, transform))
                    add(labelled?.second)
                }
            }
            collect(root.element("cSld")?.element("spTree"), GroupTransform.NONE)

            var background = source.background(root)
            if (background != null && tag != null) {
                val blip = root.element("cSld")?.element("bg")?.element("bgPr")?.element("blipFill")?.element("blip")
                background = source.background(background, tag, picture(blip.relationship(), path), kept)
            }
            background = background ?: source.background(source.layout) { picture(it, layoutPath) } ?: source.background(source.master) { picture(it, masterPath) }
            slides += Slide(id, background ?: SlideBackground.color("#ffffff"), elements, notes(path), transition(root))
        }
        if (slides.isEmpty()) return null

        val found = theme(firstMaster)
        var theme = found.asDeckTheme
        var master: SlideMaster? = found.master(document(firstMaster))
        val tag = tag(presentation, PRESENTATION)
        val then = tag?.obj("theme")?.let(::SlideTheme)
        if (then != null) {
            val wrote = Theme.of(XmlElement.parse(PptxWriter.themeXml(then)), null)
            theme = SlideTheme(PptxTag.remembered(theme.json, then.json, wrote.asDeckTheme.json))
            master = tag.obj("master")?.let {
                SlideMaster(PptxTag.remembered(found.master(document(firstMaster)).json, it, wrote.master(XmlElement.parse(PptxWriter.slideMaster(SlideMaster(it)))).json))
            }
        }
        return SlideDeck(slides, theme, master, DeckPictures(kept))
    }

    /** PowerPoint copies a shape's tag along with the shape, so a name may be taken. */
    private fun unique(id: String?, otherwise: String, taken: MutableSet<String>): String {
        var name = id?.takeIf { it.isNotEmpty() && it !in taken } ?: otherwise
        var next = 2
        while (name in taken) name = "$otherwise-${next++}"
        taken += name
        return name
    }

    private fun notes(slide: String): String {
        val shapes = document(related(slide, "notesSlide"))?.descendants("sp").orEmpty()
        val body = shapes.firstOrNull { it.placeholder?.attribute("type") == "body" }
            // The first shape on a notes page is the slide.
            ?: shapes.drop(1).firstOrNull { it.placeholder?.attribute("type") !in setOf("sldNum", "dt", "ftr", "hdr") && it.element("txBody").lines.isNotBlank() }
        return body?.element("txBody").lines.trim()
    }

    private fun transition(slide: XmlElement): String {
        // Newer ones sit in a choice, with a plain fade for a program that doesn't know them.
        val element = slide.element("transition") ?: slide.elements("AlternateContent").flatMap { it.children }.flatMap { it.elements("transition") }.firstOrNull()
        val effect = element?.children?.firstOrNull { it.localName != "sndAc" && it.localName != "extLst" } ?: return SlideTransition.NONE.stored
        val direction = effect.attribute("dir") ?: ""
        return when (effect.localName) {
            "fade", "smoothFade" -> SlideTransition.FADE
            "dissolve" -> SlideTransition.DISSOLVE
            "zoom", "flythrough" -> SlideTransition.ZOOM
            "flip" -> SlideTransition.FLIP
            "cube", "prism" -> SlideTransition.CUBE
            "wipe" -> SlideTransition.WIPE
            "cover", "uncover" -> SlideTransition.COVER
            "push", "pull" -> if (direction == "r" || direction == "d") SlideTransition.SLIDE_LEFT else SlideTransition.SLIDE_RIGHT
            "conveyor" -> if (direction == "r") SlideTransition.SLIDE_LEFT else SlideTransition.SLIDE_RIGHT
            "gallery" -> SlideTransition.GALLERY
            "checker", "blinds", "circle" -> SlideTransition.PIXELATE
            else -> SlideTransition.NONE
        }.stored
    }

    companion object { private const val PRESENTATION = "ppt/presentation.xml" }
}
