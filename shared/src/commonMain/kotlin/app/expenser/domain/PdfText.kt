package app.expenser.domain

import kotlin.math.abs
import kotlin.math.hypot

/** A letter, or a few that are written as one. Measured in points from the top left corner of the page, [y] at the baseline. */
internal class PdfGlyph(val text: String, val x: Double, val right: Double, val y: Double, val size: Double)

internal class PdfPage(val width: Double, val height: Double, val glyphs: List<PdfGlyph>)

/** The text of a PDF with the place of every letter. Pictures of text give nothing. */
internal object PdfText {
    private const val MAX_GLYPHS = 500_000
    private const val MAX_CONTENT = 16 * 1024 * 1024
    private const val MAX_FORMS = 12
    private const val ENOUGH = 50

    fun read(data: ByteArray): List<PdfPage> {
        val file = PdfFile(data)
        val fonts = HashMap<Any, PdfFont?>()
        var left = MAX_GLYPHS
        return file.pages().map { page ->
            runCatching { Reader(file, fonts, left).read(page) }.getOrElse { if (it is PdfLockedException) throw it else PdfPage(0.0, 0.0, emptyList()) }.also { left -= it.glyphs.size }
        }.also { if (file.budget.isSpent) throw PdfTooLargeException() }
    }

    /** Moves, turns and sizes: x' = a x + c y + e, y' = b x + d y + f. */
    private class Matrix(val a: Double, val b: Double, val c: Double, val d: Double, val e: Double, val f: Double) {
        /** First this one, then [o]. */
        operator fun times(o: Matrix) = Matrix(a * o.a + b * o.c, a * o.b + b * o.d, c * o.a + d * o.c, c * o.b + d * o.d, e * o.a + f * o.c + o.e, e * o.b + f * o.d + o.f)
        fun moved(x: Double, y: Double) = Matrix(a, b, c, d, x * a + y * c + e, x * b + y * d + f)
    }

    private val SAME = Matrix(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)

    private class State(
        var matrix: Matrix = SAME, var font: PdfFont? = null, var size: Double = 0.0, var letterSpace: Double = 0.0, var wordSpace: Double = 0.0,
        var stretch: Double = 1.0, var leading: Double = 0.0, var rise: Double = 0.0, var isHidden: Boolean = false,
    ) {
        fun copy() = State(matrix, font, size, letterSpace, wordSpace, stretch, leading, rise, isHidden)
    }

    private class Raw(val text: String, val x: Double, val y: Double, val dx: Double, val dy: Double, val size: Double, val isHidden: Boolean)

    private class Reader(private val file: PdfFile, private val fonts: HashMap<Any, PdfFont?>, private val max: Int) {
        private var raw = ArrayList<Raw>()

        fun read(page: Map<String, Any?>): PdfPage {
            // What a page shows can be spread over several streams, cut anywhere between two words.
            val contents = file.resolve(page["Contents"]).let { c -> if (c is List<*>) c.asSequence().map(file::resolve) else sequenceOf(c) }.filterIsInstance<PdfStream>().mapNotNull { file.decode(it) }
            var size = 0
            val parts = contents.takeWhile { size += it.size + 1; size <= MAX_CONTENT }.toList()
            val all = ByteArray(parts.sumOf { it.size + 1 }) { 32 }
            parts.fold(0) { at, part -> part.copyInto(all, at); at + part.size + 1 }
            // Whatever is wrong further on, what came before it is there.
            runCatching { run(all, file.dict(page["Resources"]).orEmpty(), State(), 0) }

            // Hidden text is what a scanner made of a picture. It is only useful when there is nothing else.
            if (raw.count { !it.isHidden } > ENOUGH) raw = raw.filterTo(ArrayList()) { !it.isHidden }

            val box = (file.list(page["CropBox"]) ?: file.list(page["MediaBox"]))?.mapNotNull { file.number(it) }?.takeIf { it.size == 4 } ?: listOf(0.0, 0.0, 612.0, 792.0)
            val left = minOf(box[0], box[2])
            val bottom = minOf(box[1], box[3])
            val width = abs(box[2] - box[0])
            val height = abs(box[3] - box[1])
            // Some pages are stored on their side, with or without saying so. Lines are read the way that most of the text goes.
            val turn = IntArray(4)
            raw.forEach { turn[it.direction] += it.text.length }
            val direction = turn.indices.maxBy { turn[it] }
            val glyphs = raw.filter { it.direction == direction }.mapNotNull { r ->
                val x = r.x - left
                val y = r.y - bottom
                val start = when (direction) { 0 -> x; 1 -> y; 2 -> width - x; else -> height - y }
                val down = when (direction) { 0 -> height - y; 1 -> x; 2 -> y; else -> width - x }
                val long = if (direction % 2 == 0) width else height
                val high = if (direction % 2 == 0) height else width
                if (start < -1 || start > long + 1 || down < -1 || down > high + 1) null else PdfGlyph(r.text, start, start + hypot(r.dx, r.dy), down, r.size)
            }
            return PdfPage(if (direction % 2 == 0) width else height, if (direction % 2 == 0) height else width, glyphs)
        }

        /** Which way the text goes: 0 to the right, 1 up, 2 to the left, 3 down. */
        private val Raw.direction: Int get() = if (abs(dx) >= abs(dy)) (if (dx >= 0) 0 else 2) else if (dy > 0) 1 else 3

        private fun run(content: ByteArray, resources: Map<String, Any?>, start: State, depth: Int) {
            var state = start
            val saved = ArrayList<State>()
            var text = SAME
            var line = SAME
            val held = ArrayList<Any?>()
            val lexer = PdfLexer(content, 0, file.budget)
            fun number(back: Int): Double = held.getOrNull(held.size - back) as? Double ?: 0.0

            fun show(bytes: ByteArray) {
                val font = state.font ?: return
                file.budget.spend(bytes.size)
                font.read(bytes).forEach { c ->
                    val advance = (c.width * state.size + state.letterSpace + if (c.isSpace) state.wordSpace else 0.0) * state.stretch
                    if (c.text.isNotEmpty()) {
                        // Better nothing than a part without a word about it.
                        if (raw.size >= max) file.budget.exhaust()
                        val place = Matrix(state.size * state.stretch, 0.0, 0.0, state.size, 0.0, state.rise) * text * state.matrix
                        raw += Raw(c.text, place.e, place.f, place.a * c.width, place.b * c.width, hypot(place.c, place.d) * font.height, state.isHidden)
                    }
                    text = text.moved(advance, 0.0)
                }
            }

            // Parts of the page can say what they really read, for fonts that do not know.
            val marks = ArrayList<Pair<String, Int>?>()
            fun mark() { if (marks.size < 200) marks += actualText(held.lastOrNull(), resources)?.takeIf { marks.all { m -> m == null } }?.let { it to raw.size } }

            fun nextLine(x: Double, y: Double) { line = line.moved(x, y); text = line }

            while (true) {
                val item = lexer.read()
                if (item === PdfLexer.End) return
                if (item !is PdfWord) { if (held.size < 64) held += item; continue }
                when (item.value) {
                    "q" -> if (saved.size < 200) saved += state.copy()
                    "Q" -> saved.removeLastOrNull()?.let { state = it }
                    "cm" -> state.matrix = matrix(held) * state.matrix
                    "BT" -> { text = SAME; line = SAME }
                    "Tf" -> { state.size = number(1); state.font = (held.getOrNull(held.size - 2) as? PdfName)?.let { font(it.value, resources) } }
                    "Td" -> nextLine(number(2), number(1))
                    "TD" -> { state.leading = -number(1); nextLine(number(2), number(1)) }
                    "Tm" -> { line = matrix(held); text = line }
                    "T*" -> nextLine(0.0, -state.leading)
                    "Tc" -> state.letterSpace = number(1)
                    "Tw" -> state.wordSpace = number(1)
                    "Tz" -> state.stretch = number(1) / 100
                    "TL" -> state.leading = number(1)
                    "Ts" -> state.rise = number(1)
                    "Tr" -> state.isHidden = number(1).let { it == 3.0 || it == 7.0 }
                    "gs" -> (held.lastOrNull() as? PdfName)?.let { file.dict(file.dict(resources["ExtGState"])?.get(it.value)) }?.let { file.list(it["Font"]) }?.let { (font, size) ->
                        state.font = font(font)
                        state.size = file.number(size) ?: state.size
                    }
                    "Tj" -> (held.lastOrNull() as? ByteArray)?.let(::show)
                    "'" -> { nextLine(0.0, -state.leading); (held.lastOrNull() as? ByteArray)?.let(::show) }
                    "\"" -> { state.wordSpace = number(3); state.letterSpace = number(2); nextLine(0.0, -state.leading); (held.lastOrNull() as? ByteArray)?.let(::show) }
                    "TJ" -> (held.lastOrNull() as? List<*>)?.forEach { part ->
                        if (part is ByteArray) show(part) else if (part is Double) text = text.moved(-part / 1000 * state.size * state.stretch, 0.0)
                    }
                    "BMC", "BDC" -> mark()
                    "EMC" -> marks.removeLastOrNull()?.let { (said, from) -> correct(said, from) }
                    "Do" -> (held.lastOrNull() as? PdfName)?.let { form(it.value, resources, state, depth) }
                    "ID" -> lexer.at = endOfPicture(content, lexer.at + 1, held)
                }
                held.clear()
            }
        }

        /** A small picture inside the page ends with "EI", which can also be somewhere in its data. */
        private fun endOfPicture(content: ByteArray, from: Int, settings: List<Any?>): Int {
            val filter = settings.indexOfFirst { it is PdfName && (it.value == "F" || it.value == "Filter") }.let { settings.getOrNull(it + 1).takeIf { _ -> it >= 0 } }.let { if (it is List<*>) it.firstOrNull() else it }
            var at = from
            // These have their own sign for the end.
            if ((filter as? PdfName)?.value in setOf("AHx", "ASCIIHexDecode", "A85", "ASCII85Decode")) while (at < content.size && content[at].toInt() != '>'.code) at++
            fun isText(i: Int) = i >= content.size || content[i].toInt().let { it in 32..126 || PdfLexer.isSpace(it) }
            fun isNoCode(i: Int) = i >= content.size || content[i].toInt().let { it < 0 || it >= 32 || PdfLexer.isSpace(it) }
            while (at + 1 < content.size) {
                if (content[at].toInt() == 'E'.code && content[at + 1].toInt() == 'I'.code && (at + 2 >= content.size || PdfLexer.isSpace(content[at + 2].toInt())) && (at + 2..at + 12).all { if (PdfLexer.isSpace(content[at - 1].toInt())) isNoCode(it) else isText(it) }) {
                    file.budget.spend(at - from)
                    return at + 2
                }
                at++
            }
            file.budget.spend(at - from)
            return from
        }

        private fun actualText(settings: Any?, resources: Map<String, Any?>): String? {
            val map = if (settings is PdfName) file.dict(file.dict(resources["Properties"])?.get(settings.value)) else file.dict(settings)
            val bytes = file.resolve(map?.get("ActualText")) as? ByteArray ?: return null
            file.budget.spend(bytes.size)
            val text = when {
                bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> CharArray((bytes.size - 2) / 2) { ((bytes[it * 2 + 2].toInt() and 0xFF shl 8) or (bytes[it * 2 + 3].toInt() and 0xFF)).toChar() }.concatToString()
                bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() -> bytes.decodeToString(3, bytes.size)
                else -> CharArray(bytes.size) { (bytes[it].toInt() and 0xFF).toChar() }.concatToString()
            }
            return text.filter { it > ' ' && it != '\u00A0' && it != '\u00AD' }.ifEmpty { null }
        }

        /** Puts [said] in the place of the letters since [from]. Those that were readable stay when the numbers of letters differ. */
        private fun correct(said: String, from: Int) {
            val letters = (from until raw.size).filter { raw[it].text.isNotBlank() }
            if (letters.isEmpty() || letters.size != said.length && letters.none { raw[it].text == PdfFont.UNKNOWN }) return
            letters.forEachIndexed { i, at ->
                val r = raw[at]
                raw[at] = Raw(said.substring(i * said.length / letters.size, (i + 1) * said.length / letters.size), r.x, r.y, r.dx, r.dy, r.size, r.isHidden)
            }
        }

        private fun matrix(held: List<Any?>): Matrix {
            val n = held.takeLast(6).map { it as? Double ?: 0.0 }
            return if (n.size < 6) SAME else Matrix(n[0], n[1], n[2], n[3], n[4], n[5])
        }

        /** Parts of a page that are stored apart, often used for the same text on every page. */
        private fun form(name: String, resources: Map<String, Any?>, state: State, depth: Int) {
            if (depth >= MAX_FORMS) return
            val stream = file.resolve(file.dict(resources["XObject"])?.get(name)) as? PdfStream ?: return
            val map = stream.dict.map
            if (file.name(map["Subtype"]) != "Form") return
            val content = file.decode(stream) ?: return
            val inner = state.copy()
            file.list(map["Matrix"])?.let { inner.matrix = matrix(it.map(file::resolve)) * state.matrix }
            run(content, file.dict(map["Resources"]) ?: resources, inner, depth + 1)
        }

        private fun font(name: String, resources: Map<String, Any?>): PdfFont? {
            return font(file.dict(resources["Font"])?.get(name))
        }

        private fun font(ref: Any?): PdfFont? {
            if (ref == null) return null
            return fonts.getOrPut(ref) { file.dict(ref)?.let { map -> runCatching { PdfFont.of(file, map) }.getOrNull() } }
        }
    }
}
