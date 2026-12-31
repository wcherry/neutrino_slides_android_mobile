package com.neutrino.slides.core.deck

/** The web's shapes: SVG paths in a box of 100 by 100. */
object ShapeCatalog {
    enum class Group(val title: String) { GENERAL("General"), ARROWS("Arrows"), CALLOUTS("Callouts") }

    data class Entry(val key: String, val label: String, val group: Group, val path: String)

    val entries = listOf(
        Entry("rect", "Rectangle", Group.GENERAL,
            "M 0,0 H 100 V 100 H 0 Z"),
        Entry("rounded-rect", "Rounded Rect", Group.GENERAL,
            "M 15,0 H 85 Q 100,0 100,15 V 85 Q 100,100 85,100 H 15 Q 0,100 0,85 V 15 Q 0,0 15,0 Z"),
        Entry("circle", "Circle", Group.GENERAL,
            "M 50,0 C 77.6,0 100,22.4 100,50 C 100,77.6 77.6,100 50,100 C 22.4,100 0,77.6 0,50 C 0,22.4 22.4,0 50,0 Z"),
        Entry("triangle", "Triangle", Group.GENERAL,
            "M 50,0 L 100,100 L 0,100 Z"),
        Entry("right-triangle", "Right Triangle", Group.GENERAL,
            "M 0,0 L 100,100 L 0,100 Z"),
        Entry("parallelogram", "Parallelogram", Group.GENERAL,
            "M 20,0 L 100,0 L 80,100 L 0,100 Z"),
        Entry("trapezoid", "Trapezoid", Group.GENERAL,
            "M 20,0 L 80,0 L 100,100 L 0,100 Z"),
        Entry("diamond", "Diamond", Group.GENERAL,
            "M 50,0 L 100,50 L 50,100 L 0,50 Z"),
        Entry("pentagon", "Pentagon", Group.GENERAL,
            "M 50,0 L 97.6,34.5 L 79.4,90.5 L 20.6,90.5 L 2.4,34.5 Z"),
        Entry("hexagon", "Hexagon", Group.GENERAL,
            "M 50,0 L 93.3,25 L 93.3,75 L 50,100 L 6.7,75 L 6.7,25 Z"),
        Entry("octagon", "Octagon", Group.GENERAL,
            "M 30,0 L 70,0 L 100,30 L 100,70 L 70,100 L 30,100 L 0,70 L 0,30 Z"),
        Entry("cross", "Cross", Group.GENERAL,
            "M 35,0 H 65 V 35 H 100 V 65 H 65 V 100 H 35 V 65 H 0 V 35 H 35 Z"),
        Entry("star4", "4-Point Star", Group.GENERAL,
            "M 50,0 L 64,36 L 100,50 L 64,64 L 50,100 L 36,64 L 0,50 L 36,36 Z"),
        Entry("star5", "5-Point Star", Group.GENERAL,
            "M 50,0 L 62,34 L 98,35 L 69,56 L 79,91 L 50,70 L 21,91 L 31,56 L 2,35 L 38,34 Z"),
        Entry("star6", "6-Point Star", Group.GENERAL,
            "M 50,0 L 62.5,28 L 93.3,25 L 75,50 L 93.3,75 L 62.5,72 L 50,100 L 37.5,72 L 6.7,75 L 25,50 L 6.7,25 L 37.5,28 Z"),
        Entry("heart", "Heart", Group.GENERAL,
            "M 50,85 C 10,65 0,40 15,25 C 25,15 38,18 50,32 C 62,18 75,15 85,25 C 100,40 90,65 50,85 Z"),
        Entry("arrow-right", "Right Arrow", Group.ARROWS,
            "M 0,30 H 60 V 10 L 100,50 L 60,90 V 70 H 0 Z"),
        Entry("arrow-left", "Left Arrow", Group.ARROWS,
            "M 100,30 H 40 V 10 L 0,50 L 40,90 V 70 H 100 Z"),
        Entry("arrow-up", "Up Arrow", Group.ARROWS,
            "M 30,100 V 45 H 10 L 50,0 L 90,45 H 70 V 100 Z"),
        Entry("arrow-down", "Down Arrow", Group.ARROWS,
            "M 30,0 V 55 H 10 L 50,100 L 90,55 H 70 V 0 Z"),
        Entry("arrow-lr", "Left-Right Arrow", Group.ARROWS,
            "M 0,50 L 25,10 V 35 H 75 V 10 L 100,50 L 75,90 V 65 H 25 V 90 Z"),
        Entry("arrow-ud", "Up-Down Arrow", Group.ARROWS,
            "M 50,0 L 90,25 H 65 V 75 H 90 L 50,100 L 10,75 H 35 V 25 H 10 Z"),
        Entry("chevron-r", "Chevron Right", Group.ARROWS,
            "M 0,0 H 65 L 100,50 L 65,100 H 0 L 35,50 Z"),
        Entry("chevron-l", "Chevron Left", Group.ARROWS,
            "M 100,0 H 35 L 0,50 L 35,100 H 100 L 65,50 Z"),
        Entry("arrow-pentagon", "Pentagon Arrow", Group.ARROWS,
            "M 0,0 H 70 L 100,50 L 70,100 H 0 Z"),
        Entry("arrow-notched", "Notched Arrow", Group.ARROWS,
            "M 0,25 H 60 V 0 L 100,50 L 60,100 V 75 H 0 L 20,50 Z"),
        Entry("arrow-quad", "Four Arrows", Group.ARROWS,
            "M 50,0 L 65,20 L 57,20 L 57,43 L 80,43 L 80,35 L 100,50 L 80,65 L 80,57 L 57,57 L 57,80 L 65,80 L 50,100 L 35,80 L 43,80 L 43,57 L 20,57 L 20,65 L 0,50 L 20,35 L 20,43 L 43,43 L 43,20 L 35,20 Z"),
        Entry("callout-rect", "Rect Callout", Group.CALLOUTS,
            "M 0,0 H 100 V 70 H 35 L 15,100 L 25,70 H 0 Z"),
        Entry("callout-rounded", "Rounded Callout", Group.CALLOUTS,
            "M 12,0 H 88 Q 100,0 100,12 V 58 Q 100,70 88,70 H 35 L 15,100 L 25,70 H 12 Q 0,70 0,58 V 12 Q 0,0 12,0 Z"),
        Entry("callout-oval", "Oval Callout", Group.CALLOUTS,
            "M 50,0 C 80,0 100,17 100,45 C 100,65 85,78 65,80 L 30,100 L 55,78 C 25,74 0,62 0,45 C 0,17 20,0 50,0 Z"),
        Entry("callout-cloud", "Cloud Callout", Group.CALLOUTS,
            "M 48,8 C 58,2 72,6 76,16 C 85,14 95,22 93,33 C 100,36 103,46 97,52 C 102,58 100,70 90,72 C 90,82 80,88 70,84 C 65,92 53,95 46,88 C 38,94 26,91 24,82 C 14,82 6,74 8,64 C 0,60 -2,48 5,42 C 0,35 4,24 13,22 C 12,11 22,4 32,8 C 36,2 45,2 48,8 Z M 28,88 C 24,93 20,97 17,100 C 20,96 22,90 24,82 Z"),
    )

    private val byKey = entries.associateBy { it.key }
    fun label(key: String) = byKey[key]?.label ?: "Shape"

    /** One this build doesn't know is drawn as a rectangle. */
    fun segments(key: String): List<Segment> = parse((byKey[key] ?: entries.first()).path)

    /** A move, a line or a curve, to absolute points; no points closes the path. */
    data class Segment(val command: Char, val points: List<Double>)

    private val TOKEN = Regex("[A-Za-z]|-?[0-9.]+")

    /** The catalogue's paths use absolute `M L H V Q C Z` and nothing else. */
    fun parse(path: String): List<Segment> {
        val out = mutableListOf<Segment>()
        val tokens = TOKEN.findAll(path).map { it.value }.toList()
        var i = 0
        var command = 'M'
        var x = 0.0
        var y = 0.0
        while (i < tokens.size) {
            if (tokens[i][0].isLetter()) command = tokens[i++][0]
            fun take(n: Int) = List(n) { tokens[i++].toDouble() }
            val segment = when (command) {
                'M', 'L' -> Segment(command, take(2))
                'H' -> Segment('L', listOf(take(1)[0], y))
                'V' -> Segment('L', listOf(x, take(1)[0]))
                'Q' -> Segment('Q', take(4))
                'C' -> Segment('C', take(6))
                'Z' -> Segment('Z', emptyList())
                else -> error("unexpected $command in a shape's path")
            }
            if (segment.points.isNotEmpty()) {
                x = segment.points[segment.points.size - 2]
                y = segment.points.last()
            }
            out += segment
        }
        return out
    }
}
