package com.neutrino.slides.core.deck

import com.neutrino.shared.core.ooxml.XmlText
import com.neutrino.shared.core.ooxml.ZipArchive
import kotlinx.serialization.json.JsonObject
import java.util.Base64

/** The one way in and out of the `.pptx` a presentation is stored as. */
object PptxCodec {
    const val MIME_TYPE = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    private const val EXTENSION = ".pptx"

    /** Where a deck saved before the slides held everything has it, as JSON. */
    private const val MODEL_PART = "neutrino/model.json"

    fun isPackage(data: ByteArray) = ZipArchive.looksLikeArchive(data)

    fun encode(deck: SlideDeck): ByteArray = PptxWriter.write(deck).serialized()

    /** Null for a package with no slides in it. Throws when the bytes are no package. */
    fun decode(data: ByteArray): SlideDeck? {
        val zip = ZipArchive(data)
        val slides by lazy { PptxReader.read(zip) }
        val model = model(zip) ?: return slides
        return model.copy(pictures = if (zip.names.any { it.startsWith("ppt/tags/") }) slides?.pictures ?: DeckPictures() else DeckPictures())
    }

    /** The old model counts only while nothing has changed the package since it was written. */
    private fun model(zip: ZipArchive): SlideDeck? {
        val envelope = zip.text(MODEL_PART)?.let(::parseObject) ?: return null
        if (envelope.double("version") != 1.0 || envelope.string("app") != "slides" || envelope.string("digest") != digest(zip)) return null
        return envelope.string("model")?.let(::parseObject)?.let(SlideDeck::of)
    }

    /** FNV-1a over every other part, name and contents, in order: `digestParts` in the web's `ooxmlContainer.ts`. */
    internal fun digest(zip: ZipArchive): String {
        var hash = -0x340d631b7bdddcdbL
        fun mix(bytes: ByteArray) { for (b in bytes) hash = (hash xor (b.toLong() and 0xff)) * 0x100000001b3L }
        for (name in zip.names.sorted()) if (name != MODEL_PART) { mix(name.toByteArray()); mix(zip.data(name) ?: ByteArray(0)) }
        return "%016x".format(hash)
    }

    fun withExtension(name: String) = if (name.endsWith(EXTENSION, ignoreCase = true)) name else name + EXTENSION
    fun strippingExtension(name: String) = if (name.endsWith(EXTENSION, ignoreCase = true)) name.dropLast(EXTENSION.length) else name
}

/**
 * What a deck holds that PowerPoint has no form for, kept where PowerPoint keeps such things: in tags,
 * its own place for what an add-in knows about a shape, a slide or a presentation.
 *
 * One format with the web (`lib/ooxml/pptx/mapping.ts`, `write.ts`, `read.ts`) and iOS (`PptxTag`,
 * `PptxWriter`, `PptxReader`). Change them together.
 */
object PptxTag {
    const val NAME = "NEUTRINO"

    fun text(values: JsonObject) = values.sorted().toString()

    /**
     * [now] is what the file says. Where that is what writing [then] says ([written]), it is still
     * [then]: a font list, a colour by name, a position to the last decimal. Anywhere else somebody
     * changed it, and the change wins.
     */
    fun remembered(now: JsonObject, then: JsonObject, written: JsonObject): JsonObject {
        val out = LinkedHashMap(now)
        for (key in now.keys + then.keys + written.keys) {
            val (a, b, c) = Triple(now[key], then[key], written[key])
            if (key == "style" && a is JsonObject && b is JsonObject && c is JsonObject) out[key] = remembered(a, b, c)
            else if (a == c) if (b == null) out.remove(key) else out[key] = b
        }
        return JsonObject(out)
    }
}

/** A picture's bytes, and what they are. */
class PptxPicture(val data: ByteArray, extension: String) {
    val extension = if (extension == "jpg") "jpeg" else extension
    /** In pixels; zero when it isn't known. */
    val size: Pair<Int, Int> by lazy { runCatching { measure(data) }.getOrNull() ?: (0 to 0) }

    val mimeType get() = MIME_TYPES[extension] ?: "image/png"
    val dataUrl: String by lazy { "data:$mimeType;base64,${Base64.getEncoder().encodeToString(data)}" }

    /** Whether a picture in a package is still the one that was put there. */
    val hash: String by lazy {
        var hash = 0x811c9dc5.toInt()
        for (b in data) hash = (hash xor (b.toInt() and 0xff)) * 0x01000193
        "${Integer.toUnsignedString(hash, 16)}-${data.size}"
    }

    override fun equals(other: Any?) = other is PptxPicture && extension == other.extension && data.contentEquals(other.data)
    override fun hashCode() = hash.hashCode()

    companion object {
        val MIME_TYPES = mapOf(
            "png" to "image/png", "jpeg" to "image/jpeg", "gif" to "image/gif", "bmp" to "image/bmp", "webp" to "image/webp", "svg" to "image/svg+xml",
            "tiff" to "image/tiff", "tif" to "image/tiff", "emf" to "image/x-emf", "wmf" to "image/x-wmf",
        )

        fun ofDataUrl(source: String): PptxPicture? {
            if (!source.startsWith("data:")) return null
            val head = source.substring(5).substringBefore(',', "").lowercase().split(';')
            val extension = if (head[0] == "image/jpg") "jpeg" else MIME_TYPES.entries.firstOrNull { it.value == head[0] }?.key ?: return null
            if ("base64" !in head) return null
            return runCatching { PptxPicture(Base64.getMimeDecoder().decode(source.substringAfter(',')), extension) }.getOrNull()
        }

        /** A transparent pixel, for one that isn't here: its tag still says which it is. */
        val MISSING = ofDataUrl("data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")!!

        private fun measure(d: ByteArray): Pair<Int, Int>? {
            fun u8(i: Int) = d[i].toInt() and 0xff
            fun be(i: Int, n: Int) = (0 until n).fold(0) { v, k -> (v shl 8) or u8(i + k) }
            fun le(i: Int, n: Int) = (n - 1 downTo 0).fold(0) { v, k -> (v shl 8) or u8(i + k) }
            fun text(i: Int, n: Int) = String(d, i, n, Charsets.ISO_8859_1)
            return when {
                text(1, 3) == "PNG" -> be(16, 4) to be(20, 4)
                text(0, 3) == "GIF" -> le(6, 2) to le(8, 2)
                text(0, 2) == "BM" -> le(18, 4) to kotlin.math.abs(le(22, 4))
                text(0, 4) == "RIFF" && text(8, 4) == "WEBP" -> when (text(12, 4)) {
                    "VP8X" -> (le(24, 3) + 1) to (le(27, 3) + 1)
                    "VP8L" -> le(21, 4).let { ((it and 0x3fff) + 1) to (((it ushr 14) and 0x3fff) + 1) }
                    else -> (le(26, 2) and 0x3fff) to (le(28, 2) and 0x3fff)
                }
                u8(0) == 0xff && u8(1) == 0xd8 -> {
                    var i = 2
                    while (u8(i) == 0xff) {
                        val marker = u8(i + 1)
                        if (marker in 0xc0..0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc) return be(i + 7, 2) to be(i + 5, 2)
                        i += 2 + be(i + 2, 2)
                    }
                    null
                }
                else -> null
            }
        }
    }
}

/** One `.rels` part being built, numbering its ids in the order they are added. */
internal class Relationships {
    private val entries = StringBuilder()
    private var count = 0

    fun add(type: String, target: String, external: Boolean = false): String {
        val id = "rId${++count}"
        entries.append("<Relationship Id=\"$id\" Type=\"$type\" Target=\"${XmlText.attributeValue(target)}\"${if (external) " TargetMode=\"External\"" else ""}/>")
        return id
    }

    val xml get() = "${XmlText.DECLARATION}<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">$entries</Relationships>"
}

/** What the whole package gathers while its slides are written: each picture once, and the tags. */
internal class PackageParts(val pictures: DeckPictures) {
    val media = LinkedHashMap<PptxPicture, String>()
    val tags = mutableListOf<String>()

    fun mediaName(picture: PptxPicture) = media.getOrPut(picture) { "image${media.size + 1}.${picture.extension}" }

    fun addTag(values: JsonObject): String {
        tags += PptxTag.text(values)
        return "tag${tags.size}.xml"
    }
}

/** The same for one slide. With no package nothing is kept: the reader writes a remembered element that way, to compare. */
internal class SlideParts(private val pkg: PackageParts?) {
    val rels = Relationships()
    private var lastId = 1

    fun nextId() = ++lastId
    fun picture(source: String) = pkg?.pictures?.get(source) ?: PptxPicture.MISSING
    fun embed(picture: PptxPicture) = pkg?.let { rels.add(PptxWriter.REL + "image", "../media/${it.mediaName(picture)}") } ?: "r"
    fun link(url: String) = rels.add(PptxWriter.REL + "hyperlink", url, external = true)
    fun tag(values: JsonObject) = pkg?.let { rels.add(PptxWriter.REL + "tags", "../tags/${it.addTag(values)}") }
}
