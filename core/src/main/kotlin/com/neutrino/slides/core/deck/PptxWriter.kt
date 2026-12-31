package com.neutrino.slides.core.deck

import com.neutrino.shared.core.ooxml.OoxmlNamespace
import com.neutrino.shared.core.ooxml.OoxmlPackage
import com.neutrino.shared.core.ooxml.OoxmlRelationship
import com.neutrino.shared.core.ooxml.XmlText
import com.neutrino.shared.core.ooxml.ZipArchive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A deck as the PresentationML that PowerPoint, Keynote and LibreOffice read: the iOS app's
 * `PptxWriter`, itself the web's `write.ts`. An embedded sheet is a table of what it showed; a video a
 * black box that links to it; another embed a box with its name. What none of that can say goes in tags.
 *
 * The same deck gives the same bytes, so a save that changes nothing doesn't look like an edit.
 */
object PptxWriter {
    /** 16:9, ten inches wide. */
    const val WIDTH = 9_144_000
    const val HEIGHT = 5_143_500
    private const val EMU_PER_POINT = 12_700.0
    const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/"

    /** A line at 100% in PowerPoint is about this many times the font size, which is what CSS counts in. */
    const val NATURAL_LINE = 1.2

    const val NAMESPACES = "xmlns:a=\"${OoxmlNamespace.A}\" xmlns:r=\"${OoxmlNamespace.R}\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\""

    private class Written(val xml: String, val rels: String, val notes: String?)

    fun write(deck: SlideDeck): ZipArchive {
        val pkg = PackageParts(deck.pictures)
        val slides = deck.slides.mapIndexed { i, slide ->
            val part = SlideParts(pkg)
            part.rels.add(REL + "slideLayout", "../slideLayouts/slideLayout1.xml")
            val notes = slide.notes.takeIf { it.isNotBlank() }
            if (notes != null) part.rels.add(REL + "notesSlide", "../notesSlides/notesSlide${i + 1}.xml")
            val xml = slideXml(slide, part)
            Written(xml, part.rels.xml, notes?.let(::notesXml))
        }
        val deckTag = pkg.addTag(jsonOf("theme" to deck.theme.json, "master" to deck.master?.json))

        val zip = ZipArchive()
        zip.set(OoxmlPackage.CONTENT_TYPES_PART, contentTypes(slides, pkg))
        zip.set(OoxmlPackage.ROOT_RELS_PART, Relationships().apply {
            add(OoxmlRelationship.OFFICE_DOCUMENT, "ppt/presentation.xml")
            add(OoxmlRelationship.CORE_PROPERTIES, "docProps/core.xml")
            add(OoxmlRelationship.EXTENDED_PROPERTIES, "docProps/app.xml")
        }.xml)
        zip.set(OoxmlPackage.CORE_PROPS_PART, "${XmlText.DECLARATION}<cp:coreProperties xmlns:cp=\"${OoxmlNamespace.CP}\" xmlns:dc=\"${OoxmlNamespace.DC}\"" +
            " xmlns:dcterms=\"${OoxmlNamespace.DCTERMS}\" xmlns:xsi=\"${OoxmlNamespace.XSI}\"><dc:creator>Neutrino</dc:creator></cp:coreProperties>")
        zip.set(OoxmlPackage.APP_PROPS_PART, "${XmlText.DECLARATION}<Properties xmlns=\"${OoxmlNamespace.EXTENDED_PROPS}\" xmlns:vt=\"${OoxmlNamespace.VT}\">" +
            "<Application>Neutrino Slides</Application><PresentationFormat>On-screen Show (16:9)</PresentationFormat><Slides>${slides.size}</Slides></Properties>")
        zip.set("ppt/presentation.xml", presentation(slides.size))
        zip.set("ppt/_rels/presentation.xml.rels", Relationships().apply {
            add(REL + "slideMaster", "slideMasters/slideMaster1.xml")
            add(REL + "notesMaster", "notesMasters/notesMaster1.xml")
            add(REL + "theme", "theme/theme1.xml")
            add(REL + "presProps", "presProps.xml")
            add(REL + "viewProps", "viewProps.xml")
            add(REL + "tableStyles", "tableStyles.xml")
            slides.indices.forEach { add(REL + "slide", "slides/slide${it + 1}.xml") }
            add(REL + "tags", "tags/$deckTag")
        }.xml)
        zip.set("ppt/presProps.xml", "${XmlText.DECLARATION}<p:presentationPr $NAMESPACES/>")
        zip.set("ppt/viewProps.xml", "${XmlText.DECLARATION}<p:viewPr $NAMESPACES><p:gridSpacing cx=\"76200\" cy=\"76200\"/></p:viewPr>")
        zip.set("ppt/tableStyles.xml", "${XmlText.DECLARATION}<a:tblStyleLst xmlns:a=\"${OoxmlNamespace.A}\" def=\"{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}\"/>")
        zip.set("ppt/slideMasters/slideMaster1.xml", slideMaster(deck.effectiveMaster))
        zip.set("ppt/slideMasters/_rels/slideMaster1.xml.rels", Relationships().apply {
            LAYOUTS.indices.forEach { add(REL + "slideLayout", "../slideLayouts/slideLayout${it + 1}.xml") }
            add(REL + "theme", "../theme/theme1.xml")
        }.xml)
        LAYOUTS.forEachIndexed { i, layout ->
            zip.set("ppt/slideLayouts/slideLayout${i + 1}.xml", "${XmlText.DECLARATION}<p:sldLayout $NAMESPACES type=\"${layout.second}\" preserve=\"1\"><p:cSld name=\"${layout.first}\">" +
                "<p:spTree>$GROUP${layout.third}</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>")
            zip.set("ppt/slideLayouts/_rels/slideLayout${i + 1}.xml.rels", Relationships().apply { add(REL + "slideMaster", "../slideMasters/slideMaster1.xml") }.xml)
        }
        zip.set("ppt/notesMasters/notesMaster1.xml", "${XmlText.DECLARATION}<p:notesMaster $NAMESPACES><p:cSld><p:bg><p:bgRef idx=\"1001\"><a:schemeClr val=\"bg1\"/></p:bgRef></p:bg>" +
            "<p:spTree>$GROUP</p:spTree></p:cSld><p:clrMap $COLOR_MAP/></p:notesMaster>")
        zip.set("ppt/notesMasters/_rels/notesMaster1.xml.rels", Relationships().apply { add(REL + "theme", "../theme/theme2.xml") }.xml)
        zip.set("ppt/theme/theme1.xml", themeXml(deck.theme))
        zip.set("ppt/theme/theme2.xml", themeXml(SlideTheme.DEFAULT))
        slides.forEachIndexed { i, part ->
            val n = i + 1
            zip.set("ppt/slides/slide$n.xml", part.xml)
            zip.set("ppt/slides/_rels/slide$n.xml.rels", part.rels)
            if (part.notes != null) {
                zip.set("ppt/notesSlides/notesSlide$n.xml", part.notes)
                zip.set("ppt/notesSlides/_rels/notesSlide$n.xml.rels", Relationships().apply {
                    add(REL + "notesMaster", "../notesMasters/notesMaster1.xml")
                    add(REL + "slide", "../slides/slide$n.xml")
                }.xml)
            }
        }
        pkg.tags.forEachIndexed { i, tag ->
            zip.set("ppt/tags/tag${i + 1}.xml", "${XmlText.DECLARATION}<p:tagLst $NAMESPACES><p:tag name=\"${PptxTag.NAME}\" val=\"${XmlText.attributeValue(tag)}\"/></p:tagLst>")
        }
        for ((picture, name) in pkg.media) zip.set("ppt/media/$name", picture.data)
        return zip
    }

    // ── Slides ──────────────────────────────────────────────────────────────────────────────────

    private fun slideXml(slide: Slide, part: SlideParts): String {
        val background = background(slide.background, part)
        val shapes = slide.elements.joinToString("") { element(it, part) }
        var kept = slide.background.json
        var tag = jsonOf("id" to slide.id, "transition" to slide.transition)
        if (slide.background.isImage) {
            val picture = part.picture(slide.background.value)
            if (picture.dataUrl == slide.background.value) kept = kept.with("value" to null)
            tag = tag.with("picture" to picture.hash)
        }
        return "${XmlText.DECLARATION}<p:sld $NAMESPACES><p:cSld>$background<p:spTree>$GROUP$shapes</p:spTree>${customData(part.tag(tag.with("background" to kept)))}" +
            "</p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>${transition(slide.transition)}</p:sld>"
    }

    private fun customData(tag: String?) = if (tag == null) "" else "<p:custDataLst><p:tags r:id=\"$tag\"/></p:custDataLst>"

    internal fun background(background: SlideBackground, part: SlideParts): String {
        val fill = if (background.isImage) {
            val picture = part.picture(background.value)
            "<a:blipFill dpi=\"0\" rotWithShape=\"1\"><a:blip r:embed=\"${part.embed(picture)}\"/>${stretch(picture, SlideFrame(0.0, 0.0, 100.0, 100.0), background.objectFit)}</a:blipFill>"
        } else fill(background.value)
        return if (fill == NO_FILL) "" else "<p:bg><p:bgPr>$fill<a:effectLst/></p:bgPr></p:bg>"
    }

    /** Flip, cube and gallery came with PowerPoint 2010; an older one, or LibreOffice, fades instead. */
    private fun transition(stored: String): String {
        val body = when (SlideTransition.entries.firstOrNull { it.stored == stored }) {
            SlideTransition.FADE -> "<p:fade/>"
            SlideTransition.DISSOLVE -> "<p:dissolve/>"
            SlideTransition.ZOOM -> "<p:zoom/>"
            SlideTransition.WIPE -> "<p:wipe/>"
            SlideTransition.COVER -> "<p:cover/>"
            SlideTransition.PIXELATE -> "<p:checker/>"
            SlideTransition.SLIDE_RIGHT -> "<p:push/>"
            SlideTransition.SLIDE_LEFT -> "<p:push dir=\"r\"/>"
            SlideTransition.FLIP -> return newer("<p14:flip dir=\"r\"/>")
            SlideTransition.CUBE -> return newer("<p14:prism/>")
            SlideTransition.GALLERY -> return newer("<p14:gallery dir=\"l\"/>")
            SlideTransition.NONE, null -> return ""
        }
        return "<p:transition>$body</p:transition>"
    }

    private fun newer(body: String) = "<mc:AlternateContent xmlns:mc=\"http://schemas.openxmlformats.org/markup-compatibility/2006\">" +
        "<mc:Choice xmlns:p14=\"http://schemas.microsoft.com/office/powerpoint/2010/main\" Requires=\"p14\">" +
        "<p:transition spd=\"slow\" p14:dur=\"1200\">$body</p:transition></mc:Choice>" +
        "<mc:Fallback><p:transition spd=\"slow\"><p:fade/></p:transition></mc:Fallback></mc:AlternateContent>"

    // ── Elements ────────────────────────────────────────────────────────────────────────────────

    internal fun element(e: SlideElement, part: SlideParts): String = when (e.type) {
        "text" -> textBox(e, part)
        "shape" -> shape(e, part)
        "line" -> line(e, part)
        "image" -> picture(e, part)
        else -> embed(e, part)
    }

    /** What the tag keeps of an element. Its text is in the shape, and so are the bytes of its picture. */
    private fun tag(e: SlideElement, part: SlideParts, picture: PptxPicture? = null): String {
        var kept = e.json.with("content" to null)
        if (picture != null) {
            if (e.src == picture.dataUrl) kept = kept.with("src" to null)
            kept = kept.with("picture" to picture.hash)
        }
        return part.tag(kept)?.let { "<p:nvPr>${customData(it)}</p:nvPr>" } ?: "<p:nvPr/>"
    }

    private const val RECTANGLE = "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>"
    private const val NO_FILL = "<a:noFill/>"
    private const val NO_INSETS = "wrap=\"square\" lIns=\"0\" tIns=\"0\" rIns=\"0\" bIns=\"0\" rtlCol=\"0\""

    private fun textBox(e: SlideElement, part: SlideParts): String {
        val id = part.nextId()
        val box = CssPaint.color(e.style.backgroundColor)?.let(::solid) ?: NO_FILL
        val lines = e.content.split("\n")
        val paragraphs = lines.indices.joinToString("") { paragraph(lines[it], e.style, it == 0, it == lines.size - 1) }
        return "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Text $id\"/><p:cNvSpPr txBox=\"1\"/>${tag(e, part)}</p:nvSpPr><p:spPr>${transform(e.frame!!)}$RECTANGLE$box</p:spPr>" +
            "<p:txBody><a:bodyPr $NO_INSETS><a:noAutofit/></a:bodyPr><a:lstStyle/>$paragraphs</p:txBody></p:sp>"
    }

    private fun paragraph(text: String, style: TextStyle, first: Boolean, last: Boolean): String {
        var attributes = " algn=\"${when (style.align) { "center" -> "ctr"; "right" -> "r"; "justify" -> "just"; else -> "l" }}\""
        if (style.isBulleted || style.isNumbered) {
            val hang = roundedInt(style.fontSize * 0.75 * EMU_PER_POINT)
            attributes += " marL=\"$hang\" indent=\"-$hang\""
        }
        val inner = StringBuilder()
        style.lineHeight?.takeIf { it > 0 }?.let { inner.append("<a:lnSpc><a:spcPct val=\"${roundedInt(it / NATURAL_LINE * 100_000)}\"/></a:lnSpc>") }
        style.spaceBefore?.takeIf { it > 0 && !first }?.let { inner.append("<a:spcBef><a:spcPts val=\"${roundedInt(it * 75)}\"/></a:spcBef>") }
        style.spaceAfter?.takeIf { it > 0 && !last }?.let { inner.append("<a:spcAft><a:spcPts val=\"${roundedInt(it * 75)}\"/></a:spcAft>") }
        inner.append(when {
            style.isBulleted -> "<a:buFont typeface=\"Arial\"/><a:buChar char=\"\u2022\"/>"
            style.isNumbered -> "<a:buFont typeface=\"+mj-lt\"/><a:buAutoNum type=\"arabicPeriod\"/>"
            else -> "<a:buNone/>"
        })
        val (runAttributes, runChildren) = run(style)
        val pPr = "<a:pPr$attributes>$inner</a:pPr>"
        if (text.isEmpty()) return "<a:p>$pPr<a:endParaRPr$runAttributes>$runChildren</a:endParaRPr></a:p>"
        return "<a:p>$pPr<a:r><a:rPr$runAttributes>$runChildren</a:rPr><a:t>${XmlText.escape(text)}</a:t></a:r></a:p>"
    }

    /** A deck counts text in CSS pixels, PowerPoint in hundredths of a point. */
    private fun run(style: TextStyle): Pair<String, String> {
        val size = roundedInt(style.fontSize * 0.75 * 100).coerceIn(100, 400_000)
        val attributes = " lang=\"en-US\" sz=\"$size\" b=\"${if (style.bold) 1 else 0}\" i=\"${if (style.italic) 1 else 0}\"" +
            (if (style.underline) " u=\"sng\"" else "") + (if (style.strikethrough) " strike=\"sngStrike\"" else "") + " dirty=\"0\""
        val inner = StringBuilder()
        CssPaint.color(style.color)?.let { inner.append(solid(it)) }
        if (style.shadow) CssPaint.color(style.shadowColor ?: "rgba(0,0,0,0.5)")?.let {
            inner.append("<a:effectLst><a:outerShdw blurRad=\"38100\" dist=\"26940\" dir=\"2700000\" algn=\"tl\" rotWithShape=\"0\">${color(it)}</a:outerShdw></a:effectLst>")
        }
        val face = XmlText.attributeValue(firstFamily(style.fontFamily))
        if (face.isNotEmpty()) for (script in listOf("latin", "ea", "cs")) inner.append("<a:$script typeface=\"$face\"/>")
        return attributes to inner.toString()
    }

    /** `Inter, sans-serif` is a list of choices; PowerPoint takes one name. */
    internal fun firstFamily(css: String) = css.substringBefore(',').trim(' ', '\'', '"')

    private fun fill(css: String) = CssPaint.gradient(css)?.let(::gradient) ?: CssPaint.color(css)?.let(::solid) ?: NO_FILL

    private fun shape(e: SlideElement, part: SlideParts): String {
        val id = part.nextId()
        // PowerPoint has one chevron, pointing right; a left one is that, mirrored.
        val flip = if (e.shape == "chevron-l") " flipH=\"1\"" else ""
        return "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Shape $id\"/><p:cNvSpPr/>${tag(e, part)}</p:nvSpPr><p:spPr>${transform(e.frame!!, flip)}" +
            "<a:prstGeom prst=\"${PRESETS[e.shape] ?: "rect"}\"><a:avLst/></a:prstGeom>${fill(e.fill)}${outline(e.stroke, e.strokeWidth, e.strokeDash)}</p:spPr></p:sp>"
    }

    private fun line(e: SlideElement, part: SlideParts): String {
        val id = part.nextId()
        // A line there is a box, running from its top left to its bottom right unless it is flipped.
        val flips = (if (e.x1 > e.x2) " flipH=\"1\"" else "") + (if (e.y1 > e.y2) " flipV=\"1\"" else "")
        fun end(tag: String, kind: String?) = if (kind == "arrow" || kind == "triangle") "<a:$tag type=\"$kind\"/>" else ""
        return "<p:cxnSp><p:nvCxnSpPr><p:cNvPr id=\"$id\" name=\"Line $id\"/><p:cNvCxnSpPr/>${tag(e, part)}</p:nvCxnSpPr><p:spPr><a:xfrm$flips>" +
            "<a:off x=\"${emu(min(e.x1, e.x2), WIDTH)}\" y=\"${emu(min(e.y1, e.y2), HEIGHT)}\"/><a:ext cx=\"${emu(abs(e.x2 - e.x1), WIDTH)}\" cy=\"${emu(abs(e.y2 - e.y1), HEIGHT)}\"/></a:xfrm>" +
            "<a:prstGeom prst=\"line\"><a:avLst/></a:prstGeom>${outline(e.stroke, max(e.strokeWidth, 0.5), e.strokeDash, end("headEnd", e.startArrow) + end("tailEnd", e.endArrow))}</p:spPr></p:cxnSp>"
    }

    private fun picture(e: SlideElement, part: SlideParts): String {
        val id = part.nextId()
        val picture = part.picture(e.src)
        val effects = (if (e.opacity < 1) "<a:alphaModFix amt=\"${roundedInt(max(0.0, e.opacity) * 100_000)}\"/>" else "") +
            if (e.brightness != 0.0 || e.contrast != 0.0) "<a:lum bright=\"${roundedInt(e.brightness * 1000)}\" contrast=\"${roundedInt(e.contrast * 1000)}\"/>" else ""
        return "<p:pic><p:nvPicPr><p:cNvPr id=\"$id\" name=\"Picture $id\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr>${tag(e, part, picture)}</p:nvPicPr>" +
            "<p:blipFill><a:blip r:embed=\"${part.embed(picture)}\">$effects</a:blip>${stretch(picture, e.frame!!, e.objectFit)}</p:blipFill>" +
            "<p:spPr>${transform(e.frame!!)}$RECTANGLE</p:spPr></p:pic>"
    }

    /** A picture in its box: `cover` cuts off what doesn't fit, `contain` leaves a margin. */
    private fun stretch(picture: PptxPicture, box: SlideFrame, fit: String?): String {
        val whole = "<a:stretch><a:fillRect/></a:stretch>"
        val (width, height) = picture.size
        if (fit == "fill" || width <= 0 || height <= 0 || box.w <= 0 || box.h <= 0) return whole
        val ratio = (width.toDouble() / height) / (box.w * WIDTH / (box.h * HEIGHT))
        val side = roundedInt((1 - min(ratio, 1 / ratio)) * 50_000)
        if (side <= 0) return whole
        val sides = " l=\"$side\" r=\"$side\""
        val ends = " t=\"$side\" b=\"$side\""
        if (fit == "contain") return "<a:stretch><a:fillRect${if (ratio > 1) ends else sides}/></a:stretch>"
        return "<a:srcRect${if (ratio > 1) sides else ends}/>$whole"
    }

    /** What stands in PowerPoint for something it has no form for. */
    private fun embed(e: SlideElement, part: SlideParts): String {
        val frame = e.frame ?: return ""
        val title = e.json.string("title")?.takeIf { it.isNotEmpty() }
        return when (e.type) {
            "video" -> {
                val url = e.json.string("url") ?: ""
                standIn(e, frame, "\u25B6 $url", part, "000000", "FFFFFF", url.takeIf { Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(it) })
            }
            "sheetEmbed" -> {
                val rows = e.json.string("cachedData")?.let(::parseArray)?.map { (it as? JsonArray).orEmpty() }.orEmpty()
                val columns = min(26, rows.maxOfOrNull { it.size } ?: 0)
                if (columns > 0) table(rows, columns, e, frame, part) else standIn(e, frame, title ?: "Spreadsheet", part)
            }
            else -> standIn(e, frame, title ?: e.displayName, part)
        }
    }

    private fun standIn(e: SlideElement, frame: SlideFrame, label: String, part: SlideParts, fill: String = "F9FAFB", ink: String = "6B7280", link: String? = null): String {
        val id = part.nextId()
        val click = link?.let { "<a:hlinkClick r:id=\"${part.link(it)}\"/>" } ?: ""
        return "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Embed $id\">$click</p:cNvPr><p:cNvSpPr/>${tag(e, part)}</p:nvSpPr><p:spPr>${transform(frame)}$RECTANGLE" +
            "${solid(CssPaint.Rgba(fill, 1.0))}${outline("#d1d5db", 0.75, null)}</p:spPr><p:txBody><a:bodyPr $NO_INSETS anchor=\"ctr\"><a:normAutofit/></a:bodyPr><a:lstStyle/><a:p>" +
            "<a:pPr algn=\"ctr\"/><a:r><a:rPr lang=\"en-US\" sz=\"1200\" dirty=\"0\">${solid(CssPaint.Rgba(ink, 1.0))}</a:rPr><a:t>${XmlText.escape(label)}</a:t></a:r></a:p></p:txBody></p:sp>"
    }

    private fun table(rows: List<List<JsonElement>>, columns: Int, e: SlideElement, frame: SlideFrame, part: SlideParts): String {
        val id = part.nextId()
        val rowHeight = 14 * EMU_PER_POINT.toInt()
        val shown = rows.take(max(1, (emu(frame.h, HEIGHT) / rowHeight).toInt()))
        val rule = solid(CssPaint.Rgba("D1D5DB", 1.0))
        val properties = "<a:tcPr marL=\"36000\" marR=\"36000\" marT=\"0\" marB=\"0\" anchor=\"ctr\">" +
            listOf("L", "R", "T", "B").joinToString("") { "<a:ln$it w=\"6350\">$rule</a:ln$it>" } + "${solid(CssPaint.Rgba("FFFFFF", 1.0))}</a:tcPr>"
        fun cell(value: JsonElement?): String {
            val text = (value as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: ""
            val run = "lang=\"en-US\" sz=\"800\" dirty=\"0\""
            val body = if (text.isEmpty()) "<a:endParaRPr $run/>" else "<a:r><a:rPr $run>${solid(CssPaint.Rgba("1F2937", 1.0))}</a:rPr><a:t>${XmlText.escape(text)}</a:t></a:r>"
            return "<a:tc><a:txBody><a:bodyPr/><a:lstStyle/><a:p>$body</a:p></a:txBody>$properties</a:tc>"
        }
        val grid = "<a:gridCol w=\"${emu(frame.w, WIDTH) / columns}\"/>".repeat(columns)
        val body = shown.joinToString("") { row -> "<a:tr h=\"$rowHeight\">${(0 until columns).joinToString("") { cell(row.getOrNull(it)) }}</a:tr>" }
        return "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"$id\" name=\"Sheet $id\"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp=\"1\"/></p:cNvGraphicFramePr>${tag(e, part)}</p:nvGraphicFramePr>" +
            "<p:xfrm>${place(frame)}</p:xfrm><a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/table\"><a:tbl><a:tblPr/><a:tblGrid>$grid</a:tblGrid>$body</a:tbl></a:graphicData></a:graphic></p:graphicFrame>"
    }

    // ── Pieces ──────────────────────────────────────────────────────────────────────────────────

    private fun transform(f: SlideFrame, attributes: String = "") = "<a:xfrm$attributes>${place(f)}</a:xfrm>"

    private fun place(f: SlideFrame) = "<a:off x=\"${emu(f.x, WIDTH)}\" y=\"${emu(f.y, HEIGHT)}\"/><a:ext cx=\"${max(1, emu(f.w, WIDTH))}\" cy=\"${max(1, emu(f.h, HEIGHT))}\"/>"

    internal fun emu(percent: Double, extent: Int): Long = if (percent.isFinite()) roundedInt(percent / 100 * extent) else 0

    private fun solid(c: CssPaint.Rgba) = "<a:solidFill>${color(c)}</a:solidFill>"

    private fun color(c: CssPaint.Rgba) = if (c.alpha >= 1) "<a:srgbClr val=\"${c.hex}\"/>"
    else "<a:srgbClr val=\"${c.hex}\"><a:alpha val=\"${roundedInt(max(0.0, c.alpha) * 100_000)}\"/></a:srgbClr>"

    /** CSS measures an angle from "up", PowerPoint from "to the right"; both clockwise. */
    private fun gradient(g: CssPaint.Gradient) = "<a:gradFill rotWithShape=\"1\"><a:gsLst>${g.stops.joinToString("") { "<a:gs pos=\"${roundedInt(it.at * 1000)}\">${color(it.color)}</a:gs>" }}</a:gsLst>" +
        "<a:lin ang=\"${roundedInt((g.angle - 90).mod(360.0) * 60_000)}\" scaled=\"0\"/></a:gradFill>"

    private fun outline(css: String, width: Double, dash: String?, ends: String = ""): String {
        val stroke = CssPaint.color(css)
        if (width <= 0 || stroke == null) return "<a:ln><a:noFill/></a:ln>"
        // A pattern that starts with a short stroke is dots.
        val pattern = dash?.takeIf { it.isNotEmpty() }?.let { "<a:prstDash val=\"${if ((it.split(' ', ',').firstNotNullOfOrNull(String::toDoubleOrNull) ?: 8.0) <= 3) "sysDot" else "dash"}\"/>" } ?: ""
        return "<a:ln w=\"${roundedInt(width * EMU_PER_POINT)}\">${solid(stroke)}$pattern$ends</a:ln>"
    }

    /** `PRESET` in the web's `mapping.ts`. */
    private val PRESETS = mapOf(
        "rect" to "rect", "rounded-rect" to "roundRect", "circle" to "ellipse", "triangle" to "triangle", "right-triangle" to "rtTriangle",
        "parallelogram" to "parallelogram", "trapezoid" to "trapezoid", "diamond" to "diamond", "pentagon" to "pentagon", "hexagon" to "hexagon", "octagon" to "octagon",
        "cross" to "plus", "heart" to "heart", "star4" to "star4", "star5" to "star5", "star6" to "star6",
        "arrow-right" to "rightArrow", "arrow-left" to "leftArrow", "arrow-up" to "upArrow", "arrow-down" to "downArrow", "arrow-lr" to "leftRightArrow", "arrow-ud" to "upDownArrow",
        "chevron-r" to "chevron", "chevron-l" to "chevron", "arrow-pentagon" to "homePlate", "arrow-notched" to "notchedRightArrow", "arrow-quad" to "quadArrow",
        "callout-rect" to "wedgeRectCallout", "callout-rounded" to "wedgeRoundRectCallout", "callout-oval" to "wedgeEllipseCallout", "callout-cloud" to "cloudCallout",
    )

    // ── The rest of the package ─────────────────────────────────────────────────────────────────

    /** The picture of the slide comes first: older readers skip one shape and take the notes from the next. */
    private fun notesXml(notes: String): String {
        val paragraphs = notes.split("\n").joinToString("") {
            if (it.isEmpty()) "<a:p><a:endParaRPr lang=\"en-US\" dirty=\"0\"/></a:p>" else "<a:p><a:r><a:rPr lang=\"en-US\" dirty=\"0\"/><a:t>${XmlText.escape(it)}</a:t></a:r></a:p>"
        }
        return "${XmlText.DECLARATION}<p:notes $NAMESPACES><p:cSld><p:spTree>$GROUP<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Slide Image Placeholder 1\"/>" +
            "<p:cNvSpPr><a:spLocks noGrp=\"1\" noRot=\"1\" noChangeAspect=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"sldImg\"/></p:nvPr></p:nvSpPr><p:spPr/></p:sp>" +
            "<p:sp><p:nvSpPr><p:cNvPr id=\"3\" name=\"Notes Placeholder 2\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"body\" idx=\"1\"/></p:nvPr></p:nvSpPr><p:spPr/>" +
            "<p:txBody><a:bodyPr/><a:lstStyle/>$paragraphs</p:txBody></p:sp></p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:notes>"
    }

    private fun contentTypes(slides: List<Written>, pkg: PackageParts): String {
        val pml = "application/vnd.openxmlformats-officedocument.presentationml"
        val theme = "application/vnd.openxmlformats-officedocument.theme+xml"
        val overrides = mutableListOf(
            "/ppt/presentation.xml" to "$pml.presentation.main+xml", "/ppt/presProps.xml" to "$pml.presProps+xml", "/ppt/viewProps.xml" to "$pml.viewProps+xml",
            "/ppt/tableStyles.xml" to "$pml.tableStyles+xml", "/ppt/slideMasters/slideMaster1.xml" to "$pml.slideMaster+xml",
            "/ppt/notesMasters/notesMaster1.xml" to "$pml.notesMaster+xml", "/ppt/theme/theme1.xml" to theme, "/ppt/theme/theme2.xml" to theme,
            "/docProps/core.xml" to "application/vnd.openxmlformats-package.core-properties+xml", "/docProps/app.xml" to "application/vnd.openxmlformats-officedocument.extended-properties+xml",
        )
        LAYOUTS.indices.forEach { overrides += "/ppt/slideLayouts/slideLayout${it + 1}.xml" to "$pml.slideLayout+xml" }
        pkg.tags.indices.forEach { overrides += "/ppt/tags/tag${it + 1}.xml" to "$pml.tags+xml" }
        slides.forEachIndexed { i, slide ->
            overrides += "/ppt/slides/slide${i + 1}.xml" to "$pml.slide+xml"
            if (slide.notes != null) overrides += "/ppt/notesSlides/notesSlide${i + 1}.xml" to "$pml.notesSlide+xml"
        }
        val defaults = linkedMapOf("rels" to "application/vnd.openxmlformats-package.relationships+xml", "xml" to "application/xml")
        pkg.media.keys.forEach { defaults.putIfAbsent(it.extension, it.mimeType) }
        return "${XmlText.DECLARATION}<Types xmlns=\"${OoxmlNamespace.CONTENT_TYPES}\">" +
            defaults.entries.joinToString("") { "<Default Extension=\"${it.key}\" ContentType=\"${it.value}\"/>" } +
            overrides.joinToString("") { "<Override PartName=\"${it.first}\" ContentType=\"${it.second}\"/>" } + "</Types>"
    }

    /** Six relationships come before the slides', and the tag's after them. */
    private fun presentation(slides: Int) = "${XmlText.DECLARATION}<p:presentation $NAMESPACES saveSubsetFonts=\"1\">" +
        "<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst><p:notesMasterIdLst><p:notesMasterId r:id=\"rId2\"/></p:notesMasterIdLst>" +
        "<p:sldIdLst>${(0 until slides).joinToString("") { "<p:sldId id=\"${256 + it}\" r:id=\"rId${7 + it}\"/>" }}</p:sldIdLst>" +
        "<p:sldSz cx=\"$WIDTH\" cy=\"$HEIGHT\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/>${customData("rId${7 + slides}")}</p:presentation>"

    private const val COLOR_MAP = "bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\"" +
        " accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\""

    private const val GROUP = "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
        "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>"

    private fun placeholder(id: Int, name: String, ph: String, frame: SlideFrame?, prompt: String) =
        "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"$name\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr><p:nvPr><p:ph $ph/></p:nvPr></p:nvSpPr>" +
            "<p:spPr>${frame?.let { transform(it) + RECTANGLE } ?: ""}</p:spPr><p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang=\"en-US\"/><a:t>$prompt</a:t></a:r>" +
            "<a:endParaRPr lang=\"en-US\"/></a:p></p:txBody></p:sp>"

    /** For a slide added in PowerPoint: name, type, shapes. Ours all use the blank one, since every element places itself. */
    private val LAYOUTS = listOf(
        Triple("Blank", "blank", ""),
        Triple("Title Slide", "title", placeholder(2, "Title 1", "type=\"ctrTitle\"", SlideFrame(10.0, 30.0, 80.0, 20.0), "Click to add title") +
            placeholder(3, "Subtitle 2", "type=\"subTitle\" idx=\"1\"", SlideFrame(15.0, 55.0, 70.0, 15.0), "Click to add subtitle")),
        Triple("Title and Content", "obj", placeholder(2, "Title 1", "type=\"title\"", null, "Click to add title") +
            placeholder(3, "Content Placeholder 2", "idx=\"1\"", null, "Click to add text")),
    )

    internal fun slideMaster(master: SlideMaster): String {
        fun style(size: Double, bold: Boolean, css: String) = "<a:defRPr sz=\"${roundedInt(size * 75)}\" b=\"${if (bold) 1 else 0}\" kern=\"1200\">${CssPaint.color(css)?.let(::solid) ?: ""}" +
            "<a:latin typeface=\"+mn-lt\"/><a:ea typeface=\"+mn-ea\"/><a:cs typeface=\"+mn-cs\"/></a:defRPr>"
        val background = CssPaint.color(master.background)?.let(::solid) ?: "<a:solidFill><a:schemeClr val=\"bg1\"/></a:solidFill>"
        val body = (1..5).joinToString("") {
            "<a:lvl${it}pPr marL=\"${it * 228_600}\" indent=\"-228600\" algn=\"l\"><a:buFont typeface=\"Arial\"/><a:buChar char=\"\u2022\"/>${style(master.bodyFontSize, master.bodyBold, master.bodyColor)}</a:lvl${it}pPr>"
        }
        return "${XmlText.DECLARATION}<p:sldMaster $NAMESPACES><p:cSld><p:bg><p:bgPr>$background<a:effectLst/></p:bgPr></p:bg><p:spTree>$GROUP" +
            placeholder(2, "Title Placeholder 1", "type=\"title\"", SlideFrame(8.0, 6.0, 84.0, 16.0), "Click to add title") +
            placeholder(3, "Text Placeholder 2", "type=\"body\" idx=\"1\"", SlideFrame(8.0, 26.0, 84.0, 64.0), "Click to add text") +
            "</p:spTree></p:cSld><p:clrMap $COLOR_MAP/><p:sldLayoutIdLst>${LAYOUTS.indices.joinToString("") { "<p:sldLayoutId id=\"${2_147_483_649L + it}\" r:id=\"rId${it + 1}\"/>" }}</p:sldLayoutIdLst>" +
            "<p:txStyles><p:titleStyle><a:lvl1pPr algn=\"l\"><a:buNone/>${style(master.titleFontSize, master.titleBold, master.titleColor)}</a:lvl1pPr></p:titleStyle>" +
            "<p:bodyStyle>$body</p:bodyStyle><p:otherStyle/></p:txStyles></p:sldMaster>"
    }

    /** A complete Office theme: without any one of these lists PowerPoint offers to repair the file. */
    internal fun themeXml(theme: SlideTheme): String {
        fun rgb(key: String, css: String, otherwise: String = "") = "<a:$key><a:srgbClr val=\"${CssPaint.color(css)?.hex ?: otherwise}\"/></a:$key>"
        val face = XmlText.attributeValue(firstFamily(theme.fontFamily).ifEmpty { "Inter" })
        fun fonts(key: String) = "<a:$key><a:latin typeface=\"$face\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:$key>"
        val name = XmlText.attributeValue(theme.name.ifEmpty { "Neutrino" })
        val fill = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
        return "${XmlText.DECLARATION}<a:theme xmlns:a=\"${OoxmlNamespace.A}\" name=\"$name\"><a:themeElements><a:clrScheme name=\"$name\">" +
            rgb("dk1", theme.textColor, "1F2937") + rgb("lt1", theme.backgroundColor, "FFFFFF") + rgb("dk2", theme.textColor, "1F2937") + rgb("lt2", "#f3f4f6") +
            rgb("accent1", theme.primaryColor, "4F46E5") + rgb("accent2", theme.accentColor, "818CF8") + rgb("accent3", "#ec4899") + rgb("accent4", "#f59e0b") +
            rgb("accent5", "#10b981") + rgb("accent6", "#3b82f6") + rgb("hlink", "#2563eb") + rgb("folHlink", "#7c3aed") +
            "</a:clrScheme><a:fontScheme name=\"$name\">${fonts("majorFont")}${fonts("minorFont")}</a:fontScheme><a:fmtScheme name=\"Neutrino\">" +
            "<a:fillStyleLst>${fill.repeat(3)}</a:fillStyleLst><a:lnStyleLst>${"<a:ln w=\"6350\">$fill</a:ln>".repeat(3)}</a:lnStyleLst>" +
            "<a:effectStyleLst>${"<a:effectStyle><a:effectLst/></a:effectStyle>".repeat(3)}</a:effectStyleLst><a:bgFillStyleLst>${fill.repeat(3)}</a:bgFillStyleLst>" +
            "</a:fmtScheme></a:themeElements><a:objectDefaults/><a:extraClrSchemeLst/></a:theme>"
    }
}
