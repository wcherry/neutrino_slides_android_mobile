package com.neutrino.slides.core

import com.neutrino.shared.core.ooxml.OoxmlPackage
import com.neutrino.shared.core.ooxml.XmlElement
import com.neutrino.shared.core.ooxml.ZipArchive
import com.neutrino.slides.core.deck.CssPaint
import com.neutrino.slides.core.deck.DeckPictures
import com.neutrino.slides.core.deck.PptxCodec
import com.neutrino.slides.core.deck.PptxPicture
import com.neutrino.slides.core.deck.PptxReader
import com.neutrino.slides.core.deck.PptxWriter
import com.neutrino.slides.core.deck.ShapeCatalog
import com.neutrino.slides.core.deck.Slide
import com.neutrino.slides.core.deck.SlideBackground
import com.neutrino.slides.core.deck.SlideDeck
import com.neutrino.slides.core.deck.SlideElement
import com.neutrino.slides.core.deck.SlideFrame
import com.neutrino.slides.core.deck.SlideMaster
import com.neutrino.slides.core.deck.SlideTransition
import com.neutrino.slides.core.deck.TextStyle
import com.neutrino.slides.core.deck.jsonOf
import com.neutrino.slides.core.deck.parseObject
import com.neutrino.slides.core.deck.sorted
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The `.pptx` a deck is stored as, against the web's and the iOS app's own files as well as its own. */
class PptxCodecTest {
    private val png = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFBQIAX8jx0gAAAABJRU5ErkJggg=="
    private val gif = "data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"

    private fun resource(name: String) = javaClass.classLoader!!.getResourceAsStream(name)!!.readBytes()
    private fun json(deck: SlideDeck) = deck.json.sorted()

    private fun rich() = SlideDeck(
        listOf(
            Slide("a", SlideBackground.color("#f8fafc"), listOf(
                SlideElement.text(SlideFrame(10.0, 20.0, 80.0, 20.0), "Quarterly <review> & plan\nSecond line",
                    TextStyle.of(40.0, bold = true, italic = true, color = "#1e40af", align = "center", fontFamily = "Georgia").with(
                        "underline" to true, "strikethrough" to true, "backgroundColor" to "#fef3c7", "lineHeight" to 1.4, "listType" to "bullet"), "t1"),
                SlideElement.shape("hexagon", SlideFrame(5.0, 60.0, 20.0, 25.0), "rgba(16, 185, 129, 0.5)", "#065f46", 3.0, "8 4", "s1")
                    .with("animation" to jsonOf("type" to "zoom", "duration" to 400, "delay" to 0)),
                SlideElement.shape("chevron-l", SlideFrame(30.0, 60.0, 10.0, 10.0), "#ef4444", id = "s2"),
                SlideElement.line(80.0, 90.0, 40.0, 70.0, "#111827", startArrow = "none", endArrow = "triangle", id = "l1"),
                SlideElement(jsonOf("id" to "i1", "type" to "image", "x" to 60, "y" to 5, "w" to 30, "h" to 30, "src" to png, "opacity" to 0.5)),
                SlideElement(jsonOf("id" to "i2", "type" to "image", "x" to 0, "y" to 0, "w" to 10, "h" to 10, "src" to "neutrino-drive:file-9")),
                SlideElement(jsonOf("id" to "o1", "type" to "sheetEmbed", "x" to 1, "y" to 2, "w" to 3, "h" to 4, "spreadsheetId" to "sheet-9")),
            ), "Open with the numbers.\nThen the plan & ask.", "dissolve"),
            Slide("b", SlideBackground.gradient(CssPaint.PRESET_GRADIENTS[12]), transition = "slide-left"),
            // The web's `applyTheme` stores a gradient as a colour.
            Slide("c", SlideBackground.color("linear-gradient(90deg, #000000 0%, #ffffff 100%)"), transition = "cube"),
        ),
        master = SlideMaster.DEFAULT,
    )

    @Test fun aDeckSurvivesASaveExactly() = assertEquals(json(rich()), json(PptxCodec.decode(rich().encoded())!!))

    @Test fun theSameDeckIsTheSameBytes() = assertArrayEquals(rich().encoded(), rich().encoded())

    @Test
    fun readsWhatTheWebWritesAndWritesItBack() {
        val expected = parseObject(resource("web-deck.json").decodeToString())!!
        val read = PptxCodec.decode(resource("web-deck.pptx"))!!
        assertEquals(expected.sorted(), json(read))
        assertEquals(setOf("neutrino-drive:abc", "neutrino-drive:bg"), read.pictures.bySource.keys)
        val written = PptxCodec.encode(read)
        val again = PptxCodec.decode(written)!!
        assertEquals(expected.sorted(), json(again))
        assertEquals(read.pictures.bySource, again.pictures.bySource)
        // `FIXTURES=<folder> ./gradlew :core:test` writes the file that the web and iOS tests read.
        System.getenv("FIXTURES")?.let { File(it, "android-deck.pptx").writeBytes(written) }
    }

    @Test
    fun readsWhatIosWrites() = assertEquals(parseObject(resource("web-deck.json").decodeToString())!!.sorted(), json(PptxCodec.decode(resource("ios-deck.pptx"))!!))

    @Test
    fun theThreeWriteTheSameSlides() {
        val ios = ZipArchive(resource("ios-deck.pptx"))
        val ours = ZipArchive(PptxCodec.encode(PptxCodec.decode(resource("ios-deck.pptx"))!!))
        assertEquals(ios.names.sorted(), ours.names.sorted())
        for (name in ios.names.filter { it.startsWith("ppt/slides/slide") || it.startsWith("ppt/theme") || it.startsWith("ppt/slideMasters/slide") }) assertEquals(name, ios.text(name), ours.text(name))
    }

    // ── Files from before the slides held everything ────────────────────────────────────────────

    private fun withModel(deck: SlideDeck, slides: SlideDeck = deck): ZipArchive {
        val zip = PptxWriter.write(slides)
        zip.set("neutrino/model.json", jsonOf("version" to 1, "app" to "slides", "digest" to PptxCodec.digest(zip), "model" to deck.json.toString()).toString())
        return zip
    }

    @Test
    fun aDeckFromBeforeOpensCompleteAndLosesItsSecondCopyOnSave() {
        val plainer = rich().let { it.copy(slides = it.slides.map { s -> s.copy(elements = emptyList()) }) }
        val opened = PptxCodec.decode(withModel(rich(), plainer).serialized())!!
        assertEquals(json(rich()), json(opened))
        val saved = PptxCodec.encode(opened)
        assertTrue("neutrino/model.json" !in ZipArchive(saved))
        assertEquals(json(rich()), json(PptxCodec.decode(saved)!!))
    }

    @Test
    fun aModelWhosePackageWasEditedElsewhereIsIgnored() {
        val zip = withModel(rich())
        zip.set("ppt/slides/slide1.xml", zip.text("ppt/slides/slide1.xml")!!.replace("Quarterly", "Annual"))
        assertTrue(PptxCodec.decode(zip.serialized())!!.slides[0].elements[0].content.startsWith("Annual"))
    }

    // ── The package ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun thePackageIsWellFormed() {
        val zip = ZipArchive(rich().encoded())
        assertEquals("[Content_Types].xml", zip.names.first())
        val types = zip.text("[Content_Types].xml")!!
        for (name in zip.names) {
            if (name.endsWith(".xml") || name.endsWith(".rels")) assertNotNull(name, XmlElement.parse(zip.text(name)!!))
            if (name.endsWith(".rels")) {
                val directory = name.replace("_rels/", "").substringBeforeLast('/', "")
                for (rel in XmlElement.parse(zip.text(name)!!)!!.elements("Relationship")) {
                    val target = OoxmlPackage.resolve(rel.attribute("Target")!!, directory)
                    assertTrue("$name points at missing $target", target in zip)
                }
            } else if (name != "[Content_Types].xml") {
                assertTrue("$name has no content type", "PartName=\"/$name\"" in types || "Extension=\"${name.substringAfterLast('.')}\"" in types)
            }
        }
    }

    @Test
    fun aPictureThisAppCannotFetchIsWrittenBack() {
        val deck = rich().copy(pictures = DeckPictures(mapOf("neutrino-drive:file-9" to PptxPicture.ofDataUrl(gif)!!)))
        val saved = PptxCodec.encode(PptxCodec.decode(deck.encoded())!!)
        assertTrue(ZipArchive(saved).names.any { it.endsWith(".gif") })
        // One that was never in the file leaves a place, which knows what belongs there.
        assertEquals(2, ZipArchive(rich().encoded()).text("ppt/slides/slide1.xml")!!.split("<p:pic>").size - 1)
    }

    @Test
    fun picturesAreMeasured() {
        assertEquals(1 to 1, PptxPicture.ofDataUrl(png)!!.size)
        assertEquals(1 to 1, PptxPicture.ofDataUrl(gif)!!.size)
        val jpeg = byteArrayOf(-1, -40, -1, -32, 0, 4, 0, 0, -1, -64, 0, 11, 8, 1, 44, 2, 88, 1, 0)
        assertEquals(600 to 300, PptxPicture(jpeg, "jpg").size)
        assertEquals("cut short", 0 to 0, PptxPicture(jpeg.copyOf(9), "jpeg").size)
    }

    // ── Edited, or made, somewhere else ─────────────────────────────────────────────────────────

    private fun edited(from: String, to: String): SlideDeck {
        val zip = PptxWriter.write(rich())
        val slide = zip.text("ppt/slides/slide1.xml")!!
        assertNotEquals(slide, slide.replace(from, to))
        zip.set("ppt/slides/slide1.xml", slide.replace(from, to))
        return PptxReader.read(zip)!!
    }

    private fun SlideDeck.changing(index: Int, change: (SlideElement) -> SlideElement) =
        copy(slides = slides.mapIndexed { i, s -> if (i == 0) s.copy(elements = s.elements.mapIndexed { j, e -> if (j == index) change(e) else e }) else s })

    @Test
    fun anEditMadeInPowerPointWinsAndTheRestStays() {
        assertEquals(json(rich().changing(0) { it.with("content" to "Annual <review> & plan\nSecond line") }), json(edited("Quarterly", "Annual")))
        assertEquals(json(rich().changing(1) { it.with("stroke" to "#ff0000") }), json(edited("065F46", "FF0000")))
    }

    private fun withoutTags(deck: SlideDeck): SlideDeck {
        val zip = PptxWriter.write(deck)
        for (name in zip.names.filter { it.endsWith(".xml") }) zip.set(name, zip.text(name)!!.replace(Regex("<p:custDataLst>.*?</p:custDataLst>"), ""))
        return PptxReader.read(zip)!!
    }

    @Test
    fun theSlidesAloneSayWhatPowerPointShows() {
        val read = withoutTags(rich())
        val first = read.slides[0]
        assertEquals("Open with the numbers.\nThen the plan & ask.", first.notes)
        val text = first.elements.first { it.isText }
        assertEquals("Quarterly <review> & plan\nSecond line", text.content)
        assertEquals(TextStyle.of(40.0, true, true, "#1e40af", "center", "Georgia").with("underline" to true, "strikethrough" to true, "backgroundColor" to "#fef3c7",
            "lineHeight" to 1.4, "listType" to "bullet").json.sorted(), text.style.json.sorted())
        assertEquals(listOf("hexagon", "chevron-l", "rect"), first.elements.filter { it.isShape }.map { it.shape })
        val line = first.elements.first { it.isLine }
        assertEquals(80.0, line.x1, 0.01)
        assertEquals(70.0, line.y2, 0.01)
        assertEquals("triangle", line.endArrow)
        val image = first.elements.first { it.isImage }
        assertEquals(png, image.src)
        assertEquals(0.5, image.opacity, 0.001)
        assertEquals("linear-gradient(135deg, #667eea 0%, #764ba2 100%)", read.slides[1].background.value)
    }

    @Test
    fun everyTransitionSurvivesOnItsOwn() {
        for (t in SlideTransition.entries) assertEquals(t.stored, withoutTags(SlideDeck(listOf(Slide(transition = t.stored)))).slides[0].transition)
    }

    @Test
    fun aForeignDeckIsReadInOrderWithItsGroupsAndNotes() {
        val deck = PptxReader.read(foreign())!!
        assertEquals("sldIdLst names slide2 first", 2, deck.slides.size)
        val first = deck.slides[0]
        val text = first.elements.first { it.isText }
        assertEquals("Agenda", text.content)
        // `tx1` through the colour map to `dk1`, darkened by half.
        assertEquals("#404040", text.style.color)
        assertEquals("Calibri", text.style.fontFamily)
        assertEquals(24.0, text.style.fontSize, 0.0)
        assertEquals("Notes for the agenda", first.notes)
        assertEquals("", deck.slides[1].notes)
        val shape = first.elements.first { it.isShape }
        assertEquals("circle", shape.shape)
        assertEquals("#4472c4", shape.fill)
        assertEquals(50.0, shape.frame!!.x, 0.01)
        assertEquals(25.0, shape.frame!!.w, 0.01)
        assertEquals("transparent", shape.stroke)
        assertEquals(SlideBackground.color("#ffffff"), deck.slides[1].background)
    }

    @Test
    fun whatIsNoDeckOpensAsANewOne() {
        for (bytes in listOf(ByteArray(0), "not a zip".toByteArray(), ByteArray(300) { 9 })) assertEquals("Click to add title", SlideDeck.decode(bytes).slides.single().title)
    }

    private fun foreign(): ZipArchive {
        val a = "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\""
        val p = "xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\""
        val r = "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
        fun rels(vararg entries: Triple<String, String, String>) = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            entries.joinToString("") { "<Relationship Id=\"${it.first}\" Type=\"${PptxWriter.REL}${it.second}\" Target=\"${it.third}\"/>" } + "</Relationships>"
        return ZipArchive().apply {
            set("ppt/presentation.xml", "<p:presentation $a $p $r><p:sldIdLst><p:sldId id=\"256\" r:id=\"rId3\"/><p:sldId id=\"257\" r:id=\"rId2\"/></p:sldIdLst><p:sldSz cx=\"12192000\" cy=\"6858000\"/></p:presentation>")
            set("ppt/_rels/presentation.xml.rels", rels(Triple("rId2", "slide", "slides/slide1.xml"), Triple("rId3", "slide", "slides/slide2.xml")))
            set("ppt/slides/slide2.xml", "<p:sld $a $p $r><p:cSld><p:spTree>" +
                "<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Title\"/><p:cNvSpPr/><p:nvPr><p:ph type=\"title\"/></p:nvPr></p:nvSpPr><p:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"6096000\" cy=\"1000000\"/></a:xfrm></p:spPr>" +
                "<p:txBody><a:bodyPr/><a:p><a:r><a:rPr sz=\"1800\"><a:solidFill><a:schemeClr val=\"tx1\"><a:lumMod val=\"50000\"/></a:schemeClr></a:solidFill></a:rPr><a:t>Agenda</a:t></a:r></a:p></p:txBody></p:sp>" +
                "<p:grpSp><p:nvGrpSpPr><p:cNvPr id=\"3\" name=\"Group\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x=\"6096000\" y=\"0\"/><a:ext cx=\"6096000\" cy=\"6858000\"/>" +
                "<a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"1000\" cy=\"1000\"/></a:xfrm></p:grpSpPr><p:sp><p:nvSpPr><p:cNvPr id=\"4\" name=\"Oval\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>" +
                "<p:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"500\" cy=\"500\"/></a:xfrm><a:prstGeom prst=\"ellipse\"><a:avLst/></a:prstGeom><a:solidFill><a:srgbClr val=\"4472C4\"/></a:solidFill>" +
                "<a:ln><a:noFill/></a:ln></p:spPr></p:sp></p:grpSp></p:spTree></p:cSld></p:sld>")
            set("ppt/slides/_rels/slide2.xml.rels", rels(Triple("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml"), Triple("rId2", "notesSlide", "../notesSlides/notesSlide1.xml")))
            set("ppt/slides/slide1.xml", "<p:sld $a $p $r><p:cSld><p:spTree/></p:cSld></p:sld>")
            set("ppt/slides/_rels/slide1.xml.rels", rels(Triple("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml")))
            set("ppt/notesSlides/notesSlide1.xml", "<p:notes $a $p><p:cSld><p:spTree><p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Slide Image\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr/></p:sp>" +
                "<p:sp><p:nvSpPr><p:cNvPr id=\"3\" name=\"Notes\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr/><p:txBody><a:bodyPr/><a:p><a:r><a:t>Notes for the agenda</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:notes>")
            set("ppt/slideLayouts/slideLayout1.xml", "<p:sldLayout $a $p><p:cSld><p:spTree/></p:cSld></p:sldLayout>")
            set("ppt/slideLayouts/_rels/slideLayout1.xml.rels", rels(Triple("rId1", "slideMaster", "../slideMasters/slideMaster1.xml")))
            set("ppt/slideMasters/slideMaster1.xml", "<p:sldMaster $a $p><p:cSld><p:bg><p:bgRef idx=\"1001\"><a:schemeClr val=\"bg1\"/></p:bgRef></p:bg><p:spTree/></p:cSld></p:sldMaster>")
            set("ppt/slideMasters/_rels/slideMaster1.xml.rels", rels(Triple("rId1", "theme", "../theme/theme1.xml")))
            set("ppt/theme/theme1.xml", "<a:theme $a name=\"Office\"><a:themeElements><a:clrScheme name=\"Office\"><a:dk1><a:srgbClr val=\"808080\"/></a:dk1><a:lt1><a:sysClr val=\"window\" lastClr=\"FFFFFF\"/></a:lt1></a:clrScheme>" +
                "<a:fontScheme name=\"Office\"><a:majorFont><a:latin typeface=\"Calibri Light\"/></a:majorFont><a:minorFont><a:latin typeface=\"Calibri\"/></a:minorFont></a:fontScheme></a:themeElements></a:theme>")
        }
    }

    // ── Colours, shapes, names ──────────────────────────────────────────────────────────────────

    @Test
    fun cssColoursAndGradients() {
        assertEquals(CssPaint.Rgba("FFFFFF", 1.0), CssPaint.color("#fff"))
        assertEquals(128.0 / 255, CssPaint.color("#00000080")!!.alpha, 0.001)
        assertEquals(CssPaint.Rgba("1E40AF", 1.0), CssPaint.color("rgb(30 64 175)"))
        assertEquals(CssPaint.Rgba("10B981", 0.5), CssPaint.color("rgba(16, 185, 129, 0.5)"))
        assertEquals("4682B4", CssPaint.color("steelblue")!!.hex)
        assertEquals(0x8010B981.toInt(), CssPaint.color("rgba(16, 185, 129, 0.5)")!!.argb)
        for (none in listOf("transparent", "none", "#ggg", "rgb(1)", "", null)) assertNull(CssPaint.color(none))
        val g = CssPaint.gradient("linear-gradient(135deg, #0f0c29 0%, rgb(48 43 99) 50%, #24243e 100%)")!!
        assertEquals(135.0, g.angle, 0.0)
        assertEquals(listOf("0F0C29", "302B63", "24243E"), g.stops.map { it.color.hex })
        val named = CssPaint.gradient("linear-gradient(to right, red, blue, white)")!!
        assertEquals(90.0, named.angle, 0.0)
        assertEquals(listOf(0.0, 50.0, 100.0), named.stops.map { it.at })
        assertNull(CssPaint.gradient("#ffffff"))
    }

    @Test
    fun everyShapesPathIsUnderstood() {
        for (entry in ShapeCatalog.entries) {
            val segments = ShapeCatalog.segments(entry.key)
            assertEquals(entry.key, 'M', segments.first().command)
            assertEquals(entry.key, 'Z', segments.last().command)
        }
        assertEquals(ShapeCatalog.segments("rect"), ShapeCatalog.segments("something new"))
    }

    @Test
    fun theExtensionIsAddedOnceAndStripped() {
        assertEquals("Kickoff.pptx", PptxCodec.withExtension("Kickoff"))
        assertEquals("Kickoff.PPTX", PptxCodec.withExtension("Kickoff.PPTX"))
        assertEquals("Kickoff", PptxCodec.strippingExtension("Kickoff.pptx"))
        assertEquals("Kickoff.ppt", PptxCodec.strippingExtension("Kickoff.ppt"))
    }

}
