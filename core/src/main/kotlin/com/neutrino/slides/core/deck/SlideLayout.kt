package com.neutrino.slides.core.deck

/** The web's slide layouts: what each puts on a slide, in the deck's own title and body styles. */
class SlideLayout(val id: String, val name: String, val make: (SlideTheme, SlideMaster) -> List<SlideElement>) {
    companion object {
        private fun text(x: Int, y: Int, w: Int, h: Int, content: String, size: Double, bold: Boolean, color: String, align: String, italic: Boolean = false) =
            SlideElement.text(SlideFrame(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble()), content, TextStyle.of(size, bold, italic, color, align))

        private fun box(x: Int, y: Int, w: Int, h: Int, fill: String, stroke: String = "transparent", width: Double = 0.0) =
            SlideElement.shape("rect", SlideFrame(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble()), fill, stroke, width)

        private fun scaled(size: Double, factor: Double) = rounded(size * factor, 0)

        val all = listOf(
            SlideLayout("blank", "Blank") { _, _ -> emptyList() },
            SlideLayout("title-slide", "Title Slide") { theme, master ->
                listOf(
                    text(10, 25, 80, 22, "Presentation Title", master.titleFontSize, master.titleBold, master.titleColor, "center"),
                    text(15, 53, 70, 12, "Subtitle or author name", master.bodyFontSize, false, master.bodyColor, "center"),
                )
            },
            SlideLayout("title-content", "Title & Content") { theme, master ->
                listOf(
                    text(5, 5, 90, 14, "Slide Title", master.titleFontSize, master.titleBold, master.titleColor, "left"),
                    box(5, 20, 90, 1, theme.primaryColor),
                    text(5, 24, 90, 66, "Click to add content", master.bodyFontSize, master.bodyBold, master.bodyColor, "left"),
                )
            },
            SlideLayout("title-only", "Title Only") { theme, master ->
                listOf(
                    text(5, 5, 90, 16, "Slide Title", master.titleFontSize, master.titleBold, master.titleColor, "left"),
                    box(5, 22, 90, 1, theme.primaryColor),
                )
            },
            SlideLayout("section-header", "Section Header") { theme, master ->
                listOf(
                    text(10, 30, 80, 26, "Section Title", scaled(master.titleFontSize, 1.1), true, master.titleColor, "center"),
                    text(20, 60, 60, 12, "Section subtitle", master.bodyFontSize, false, master.bodyColor, "center"),
                )
            },
            SlideLayout("two-column", "Two Column") { theme, master ->
                listOf(
                    text(5, 5, 90, 14, "Two Column Layout", master.titleFontSize, master.titleBold, master.titleColor, "center"),
                    box(5, 20, 90, 1, theme.primaryColor),
                    text(5, 24, 43, 66, "Left Column\n\n• Point one\n• Point two\n• Point three", master.bodyFontSize, master.bodyBold, master.bodyColor, "left"),
                    text(52, 24, 43, 66, "Right Column\n\n• Point one\n• Point two\n• Point three", master.bodyFontSize, master.bodyBold, master.bodyColor, "left"),
                )
            },
            SlideLayout("comparison", "Comparison") { theme, master ->
                listOf(
                    text(5, 4, 90, 13, "Comparison", master.titleFontSize, master.titleBold, master.titleColor, "center"),
                    box(5, 19, 43, 73, theme.accentColor + "33", theme.accentColor, 2.0),
                    box(52, 19, 43, 73, theme.primaryColor + "22", theme.primaryColor, 2.0),
                    text(5, 20, 43, 12, "Option A", scaled(master.bodyFontSize, 1.1), true, theme.accentColor, "center"),
                    text(52, 20, 43, 12, "Option B", scaled(master.bodyFontSize, 1.1), true, theme.primaryColor, "center"),
                    text(7, 34, 39, 55, "+ Advantage one\n+ Advantage two\n+ Advantage three", master.bodyFontSize, master.bodyBold, master.bodyColor, "left"),
                    text(54, 34, 39, 55, "+ Advantage one\n+ Advantage two\n+ Advantage three", master.bodyFontSize, master.bodyBold, master.bodyColor, "left"),
                )
            },
            SlideLayout("content-caption", "Content & Caption") { theme, master ->
                listOf(
                    text(5, 5, 90, 13, "Slide Title", master.titleFontSize, master.titleBold, master.titleColor, "left"),
                    box(5, 20, 90, 1, theme.primaryColor),
                    text(5, 24, 65, 66, "Main content area", master.bodyFontSize, master.bodyBold, master.bodyColor, "left"),
                    text(73, 24, 22, 14, "Caption", scaled(master.bodyFontSize, 0.9), true, theme.primaryColor, "left"),
                    text(73, 40, 22, 50, "Add a caption or supporting note here.", scaled(master.bodyFontSize, 0.8), false, master.bodyColor, "left"),
                )
            },
            SlideLayout("big-statement", "Big Statement") { theme, master ->
                listOf(
                    text(10, 22, 80, 30, "Your Big Statement", scaled(master.titleFontSize, 1.2), true, master.titleColor, "center"),
                    text(20, 58, 60, 14, "Supporting context", master.bodyFontSize, false, master.bodyColor, "center"),
                )
            },
            SlideLayout("quote", "Quote") { theme, master ->
                listOf(
                    text(10, 14, 16, 22, "\u201C", 80.0, true, master.titleColor, "left"),
                    text(10, 28, 80, 36, "The quote goes here.", scaled(master.bodyFontSize, 1.2), false, master.bodyColor, "center", true),
                    text(20, 68, 60, 12, "\u2014 Attribution", master.bodyFontSize, false, master.bodyColor, "center"),
                )
            },
        )
    }
}
