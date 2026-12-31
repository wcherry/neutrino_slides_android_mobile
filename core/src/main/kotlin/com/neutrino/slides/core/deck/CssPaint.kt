package com.neutrino.slides.core.deck

import kotlin.math.roundToInt

/** The CSS colours and gradients a deck stores, as what can be drawn and written. */
object CssPaint {
    /** [hex] is six upper-case digits; [alpha] is 0…1. */
    data class Rgba(val hex: String, val alpha: Double) {
        val argb: Int get() = ((alpha * 255).roundToInt().coerceIn(0, 255) shl 24) or hex.toInt(16)
    }

    /** [at] is 0…100. */
    data class Stop(val color: Rgba, val at: Double)

    /** [angle] is CSS's: 0 is up, 90 to the right. */
    data class Gradient(val angle: Double, val stops: List<Stop>)

    /** Null for `transparent`, `none` and what isn't understood. */
    fun color(css: String?): Rgba? {
        val value = css?.trim()?.lowercase() ?: return null
        return when {
            value.startsWith("#") -> hex(value.drop(1))
            value.startsWith("rgb") -> functional(value)
            else -> NAMED[value]?.let(::hex)
        }
    }

    fun gradient(css: String?): Gradient? {
        val value = css?.trim() ?: return null
        if (!value.startsWith("linear-gradient(", ignoreCase = true) || !value.endsWith(")")) return null
        val parts = split(value.substringAfter('(').dropLast(1)).toMutableList()
        var angle = 180.0
        val first = parts.firstOrNull()?.trim()?.lowercase() ?: return null
        if (first.endsWith("deg") && first.dropLast(3).toDoubleOrNull() != null) {
            angle = first.dropLast(3).toDouble()
            parts.removeAt(0)
        } else if (first.startsWith("to ")) {
            angle = DIRECTIONS[first] ?: 180.0
            parts.removeAt(0)
        }
        val stops = parts.mapNotNull { part ->
            val text = part.trim()
            // `rgb(1 2 3) 40%`: a position is the last word, when it ends in a percent sign.
            val at = if (text.endsWith("%")) text.substringAfterLast(' ', "").dropLast(1).toDoubleOrNull() else null
            color(if (at == null) text else text.substringBeforeLast(' '))?.let { it to at }
        }
        if (stops.size < 2) return null
        return Gradient(angle, stops.mapIndexed { i, (color, at) -> Stop(color, at ?: (i * 100.0 / (stops.size - 1))) })
    }

    private fun hex(digits: String): Rgba? {
        if (digits.any { it.digitToIntOrNull(16) == null }) return null
        val full = when (digits.length) { 3, 4 -> digits.map { "$it$it" }.joinToString(""); 6, 8 -> digits; else -> return null }
        return Rgba(full.take(6).uppercase(), if (full.length == 8) full.drop(6).toInt(16) / 255.0 else 1.0)
    }

    private fun functional(css: String): Rgba? {
        val parts = css.substringAfter('(', "").substringBeforeLast(')', "").split(',', ' ', '/').filter { it.isNotEmpty() }
        if (parts.size < 3) return null
        fun amount(s: String, whole: Double) = if (s.endsWith("%")) s.dropLast(1).toDoubleOrNull()?.let { it / 100 * whole } else s.toDoubleOrNull()
        val rgb = parts.take(3).map { roundedInt(amount(it, 255.0) ?: return null).coerceIn(0, 255) }
        return Rgba(rgb.joinToString("") { "%02X".format(it) }, (parts.getOrNull(3)?.let { amount(it, 1.0) } ?: 1.0).coerceIn(0.0, 1.0))
    }

    private fun split(s: String): List<String> {
        val out = mutableListOf(StringBuilder())
        var depth = 0
        for (c in s) {
            if (c == '(') depth++
            if (c == ')') depth--
            if (c == ',' && depth == 0) out += StringBuilder() else out.last().append(c)
        }
        return out.map { it.toString() }.filter { it.isNotBlank() }
    }

    private val DIRECTIONS = mapOf(
        "to top" to 0.0, "to right" to 90.0, "to bottom" to 180.0, "to left" to 270.0, "to top right" to 45.0, "to right top" to 45.0,
        "to bottom right" to 135.0, "to right bottom" to 135.0, "to bottom left" to 225.0, "to left bottom" to 225.0, "to top left" to 315.0, "to left top" to 315.0,
    )

    private val NAMED = mapOf(
        "white" to "ffffff", "black" to "000000", "red" to "ff0000", "green" to "008000", "blue" to "0000ff", "yellow" to "ffff00", "cyan" to "00ffff",
        "magenta" to "ff00ff", "orange" to "ffa500", "purple" to "800080", "gray" to "808080", "grey" to "808080", "darkgray" to "a9a9a9",
        "lightgray" to "d3d3d3", "brown" to "a52a2a", "steelblue" to "4682b4",
    )

    /** The web's `PRESET_GRADIENTS`, as it writes them. */
    val PRESET_GRADIENTS = listOf(
        "linear-gradient(135deg, #0f0c29 0%, #302b63 50%, #24243e 100%)", "linear-gradient(160deg, #1a1a2e 0%, #16213e 50%, #0f3460 100%)",
        "linear-gradient(135deg, #0d0221 0%, #0d3b2e 50%, #064e3b 100%)", "linear-gradient(135deg, #1a0000 0%, #4a1010 50%, #7c2020 100%)",
        "linear-gradient(135deg, #2d1b2e 0%, #4a1942 50%, #3d0f26 100%)", "linear-gradient(135deg, #1a2f20 0%, #2d4a35 50%, #1f3d28 100%)",
        "linear-gradient(135deg, #1a0a00 0%, #7c2d12 45%, #c2410c 100%)", "linear-gradient(160deg, #0a1628 0%, #0f2744 50%, #1e3a5f 100%)",
        "linear-gradient(135deg, #050010 0%, #1a0533 45%, #0d001f 100%)", "linear-gradient(135deg, #160800 0%, #451a03 50%, #78350f 100%)",
        "linear-gradient(160deg, #e0f7ff 0%, #bae6fd 50%, #7dd3fc 100%)", "linear-gradient(135deg, #04000f 0%, #180033 35%, #0d0525 65%, #1a0040 100%)",
        "linear-gradient(135deg, #667eea 0%, #764ba2 100%)", "linear-gradient(135deg, #f093fb 0%, #f5576c 100%)", "linear-gradient(135deg, #4facfe 0%, #00f2fe 100%)",
        "linear-gradient(135deg, #43e97b 0%, #38f9d7 100%)", "linear-gradient(135deg, #fa709a 0%, #fee140 100%)", "linear-gradient(135deg, #a18cd1 0%, #fbc2eb 100%)",
    )
}
