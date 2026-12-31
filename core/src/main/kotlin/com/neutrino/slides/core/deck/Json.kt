package com.neutrino.slides.core.deck

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/*
 * The deck's pieces are JSON objects with typed ways in ([SlideElement], [TextStyle], …) rather than
 * classes with a field for everything: a phone understands less of a deck than the web does, and what
 * it doesn't understand has to be written back as it came. Kept whole, it is.
 */

/** A number the way JavaScript writes it: no `.0`. Two that are equal are then written alike, which comparing JSON needs. */
fun number(value: Double): JsonPrimitive = when {
    !value.isFinite() -> JsonPrimitive(0)
    value == floor(value) && abs(value) < 1e15 -> JsonPrimitive(value.toLong())
    else -> JsonPrimitive(value)
}

private fun JsonElement.settled(): JsonElement = when (this) {
    is JsonObject -> JsonObject(mapValues { it.value.settled() })
    is JsonArray -> JsonArray(map { it.settled() })
    is JsonPrimitive -> if (isString || booleanOrNull != null || this is JsonNull) this else doubleOrNull?.let(::number) ?: this
}

fun parseObject(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text).settled() as? JsonObject }.getOrNull()
fun parseArray(text: String): JsonArray? = runCatching { Json.parseToJsonElement(text).settled() as? JsonArray }.getOrNull()

/** Keys in order, so the same deck is written as the same bytes. */
fun JsonElement.sorted(): JsonElement = when (this) {
    is JsonObject -> JsonObject(toSortedMap().mapValues { it.value.sorted() })
    is JsonArray -> JsonArray(map { it.sorted() })
    else -> this
}

fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

/** This with some keys changed; null takes one away. */
fun JsonObject.with(vararg changes: Pair<String, Any?>): JsonObject {
    val out = LinkedHashMap(this)
    for ((key, value) in changes) if (value == null) out.remove(key) else out[key] = json(value)
    return JsonObject(out)
}

fun jsonOf(vararg values: Pair<String, Any?>): JsonObject = JsonObject(emptyMap()).with(*values)

private fun json(value: Any): JsonElement = when (value) {
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Number -> number(value.toDouble())
    else -> error("not a JSON value: $value")
}

/** To nearest, halves away from zero, as Swift and Java's `Math.round` for what is positive. */
fun roundedInt(value: Double): Long = (if (value >= 0) floor(value + 0.5) else -floor(-value + 0.5)).toLong()

fun rounded(value: Double, places: Int): Double {
    val scale = 10.0.pow(places)
    return (if (value >= 0) floor(value * scale + 0.5) else -floor(-value * scale + 0.5)) / scale
}
