package app.expenser.domain

import kotlin.math.abs

/** One code in the text of a page: how wide it is, for a font size of 1, and what it says. */
internal class PdfChar(val width: Double, val text: String, val isSpace: Boolean)

/** What the codes of a font mean. */
internal class PdfFont private constructor(
    private val twoBytes: Boolean,
    private val lengths: CodeLengths?,
    private val widths: Map<Int, Double>,
    private val defaultWidth: Double,
    private val texts: Map<Int, String>,
    /** How high its letters are, for a font size of 1. Only fonts of their own kind differ. */
    val height: Double = 1.0,
    private val fallback: (Int) -> String?,
) {
    private val known = HashMap<Int, PdfChar>()

    fun read(bytes: ByteArray): List<PdfChar> {
        val out = ArrayList<PdfChar>(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val size = lengths?.at(bytes, i) ?: if (twoBytes) 2 else 1
            var code = 0
            repeat(size) { code = code shl 8 or if (i < bytes.size) bytes[i++].toInt() and 0xFF else 0 }
            out += known.getOrPut(code) {
                val text = texts[code] ?: fallback(code) ?: if (size == 1 && code == 32) " " else null
                // A hyphen that only shows at the end of a line looks the same, and some write it for any hyphen or minus.
                PdfChar(widths[code] ?: defaultWidth, text?.replace('\u00AD', '-') ?: UNKNOWN, isSpace = size == 1 && code == 32)
            }
        }
        return out
    }

    /** How many bytes a code has, for fonts that mix them. */
    internal class CodeLengths(private val ranges: List<Triple<Int, Int, Int>>) {
        fun at(bytes: ByteArray, from: Int): Int {
            var code = 0
            for (size in 1..4) {
                code = code shl 8 or (bytes.getOrElse(from + size - 1) { 0 }.toInt() and 0xFF)
                if (ranges.any { it.first == size && code in it.second..it.third }) return size
            }
            return ranges.minOf { it.first }
        }
    }

    companion object {
        const val UNKNOWN = "\uFFFD"
        private val SIGNS = listOf("Dingbats", "Wingdings", "Webdings")

        fun of(file: PdfFile, font: Map<String, Any?>): PdfFont {
            val map = (file.resolve(font["ToUnicode"]) as? PdfStream)?.let { file.decode(it) }?.let { runCatching { PdfCodeMap.read(it, file.budget) }.getOrNull() }
            val texts = map?.texts.orEmpty().filterValues { it.isNotEmpty() && it.any { c -> c.code >= 32 && c.code != 0xFFFD } }
            return if (file.name(font["Subtype"]) == "Type0") composite(file, font, map, texts) else simple(file, font, texts)
        }

        private fun simple(file: PdfFile, font: Map<String, Any?>, texts: Map<Int, String>): PdfFont {
            val descriptor = file.dict(font["FontDescriptor"]).orEmpty()
            val name = (file.name(font["BaseFont"]) ?: "").substringAfter('+')
            val type = file.name(font["Subtype"])
            val first = file.number(font["FirstChar"])?.toInt() ?: 0
            // The space of a font of its own kind can have any size.
            val scale = if (type == "Type3") abs(file.number(file.list(font["FontMatrix"])?.firstOrNull()) ?: 0.001) else 0.001
            val widths = HashMap<Int, Double>()
            file.list(font["Widths"])?.forEachIndexed { i, w -> file.number(w)?.let { widths[first + i] = it * scale } }
            val isFixed = name.contains("Courier", ignoreCase = true)
            if (widths.isEmpty()) {
                val isBold = name.contains("Bold", ignoreCase = true)
                for (code in 32..255) widths[code] = if (isFixed) 0.6 else Pdf.widthOfCode(code, isBold)
            }
            val missing = (file.number(descriptor["MissingWidth"]) ?: 0.0) * scale

            val encoding = file.resolve(font["Encoding"])
            val base = (encoding as? PdfName)?.value ?: file.dict(encoding)?.let { file.name(it["BaseEncoding"]) }
            val program = lazy { PdfFontProgram.of(file, descriptor) }
            val isSymbolic = ((file.number(descriptor["Flags"]) ?: 0.0).toInt() and 4) != 0
            val names = HashMap<Int, String>()
            var at = 0
            file.dict(encoding)?.let { file.list(it["Differences"]) }?.forEach { item ->
                when (val value = file.resolve(item)) {
                    is Double -> at = value.toInt()
                    is PdfName -> names[at++] = value.value
                }
            }
            val table = when (base) {
                "WinAnsiEncoding" -> PdfLetters.WINDOWS
                "MacRomanEncoding" -> PdfLetters.MAC
                "StandardEncoding" -> PdfLetters.STANDARD
                else -> null
            }
            // Names like "g23" only count the glyphs of a font. "a65" and "C65" often are codes, when all of them look the same.
            val isCount = names.isNotEmpty() && names.keys.min() <= 1 && names.keys.max() - names.keys.min() + 1 == names.size
            val areCodes = texts.isEmpty() && names.isNotEmpty() && !isCount && names.all { (code, name) -> PdfLetters.ofName(name) != null || PdfLetters.codeOfName(name) == code }
            // Its letters are little drawings.
            val isSigns = SIGNS.any { name.contains(it, ignoreCase = true) }
            // Letters as a mainframe numbers them, without a word about it.
            val isMainframe = texts.isEmpty() && base == null && names.values.none { PdfLetters.ofName(it) != null } && PdfLetters.isMainframe(names.keys.ifEmpty { widths.filterValues { it > 0 }.keys })
            return PdfFont(false, null, widths, missing, texts, if (type == "Type3") heightOf(file, font, widths.values) else 1.0) { code ->
                val glyph = names[code]
                if (isSigns) "" else if (isMainframe) PdfLetters.MAINFRAME[code] else glyph?.let { PdfLetters.ofName(it) ?: PdfLetters.ofPlainName(it, code) ?: if (areCodes) PdfLetters.WINDOWS[code] else null }
                    ?: (if (glyph == null) table?.get(code) else null)
                    ?: (if (glyph == null || !areCodes) program.value?.textOfCode(code, texts.isEmpty()) else null)
                    // When the file explains its codes, one that it leaves out is not a guess to make.
                    ?: if (glyph == null && table == null && (program.value == null || !isSymbolic && texts.isEmpty())) (if (type == "TrueType") PdfLetters.WINDOWS else PdfLetters.STANDARD)[code] else null
            }
        }

        /** The letters of such a font can be drawn at any size, and the font size is then often 1. */
        private fun heightOf(file: PdfFile, font: Map<String, Any?>, widths: Collection<Double>): Double {
            val scale = abs(file.number(file.list(font["FontMatrix"])?.getOrNull(3)) ?: 0.001)
            val box = file.list(font["FontBBox"])?.map { file.number(it) ?: 0.0 }.orEmpty()
            val high = if (box.size == 4) abs(box[3] - box[1]) * scale else 0.0
            val used = widths.filter { it > 0 }
            val size = if (high > 0) high else if (used.isEmpty()) 1.0 else used.average() / 0.5
            return if (size in 0.5..2.0) 1.0 else size
        }

        private fun composite(file: PdfFile, font: Map<String, Any?>, map: PdfCodeMap?, texts: Map<Int, String>): PdfFont {
            val inner = file.list(font["DescendantFonts"])?.firstOrNull()?.let { file.dict(it) }.orEmpty()
            val encoding = file.resolve(font["Encoding"])
            val codes = (encoding as? PdfStream)?.let { file.decode(it) }?.let { runCatching { PdfCodeMap.read(it, file.budget) }.getOrNull() }
            val name = (encoding as? PdfName)?.value.orEmpty()
            val glyphOf: (Int) -> Int = { code -> codes?.glyphs?.get(code) ?: code }

            val byGlyph = HashMap<Int, Double>()
            val list = file.list(inner["W"]).orEmpty().map(file::resolve)
            var i = 0
            while (i + 1 < list.size) {
                val start = (list[i] as? Double)?.toInt() ?: break
                val second = list[i + 1]
                if (second is List<*>) {
                    second.forEachIndexed { n, w -> file.number(w)?.let { byGlyph[start + n] = it / 1000 } }
                    i += 2
                } else {
                    val end = (second as? Double)?.toInt() ?: break
                    val width = (list.getOrNull(i + 2) as? Double ?: break) / 1000
                    if (end - start in 0..0xFFFF) {
                        file.budget.spend(end - start)
                        for (glyph in start..end) byGlyph[glyph] = width
                    }
                    i += 3
                }
            }
            val widths = object : AbstractMap<Int, Double>() {
                override val entries get() = byGlyph.entries
                override fun get(key: Int): Double? = byGlyph[glyphOf(key)]
            }
            val program = lazy { PdfFontProgram.of(file, file.dict(inner["FontDescriptor"]).orEmpty()) }
            val toGlyph = (file.resolve(inner["CIDToGIDMap"]) as? PdfStream)?.let { file.decode(it) }
            val lengths = codes?.lengths ?: map?.lengths?.takeIf { !name.startsWith("Identity") && name.isNotEmpty() }
            return PdfFont(true, lengths, widths, (file.number(inner["DW"]) ?: 1000.0) / 1000, texts) { code ->
                if (name.startsWith("Uni")) code.toChar().toString() else {
                    val cid = glyphOf(code)
                    val glyph = if (toGlyph == null) cid else if (cid * 2 + 1 < toGlyph.size) (toGlyph[cid * 2].toInt() and 0xFF shl 8) or (toGlyph[cid * 2 + 1].toInt() and 0xFF) else 0
                    program.value?.textOfGlyph(glyph)
                }
            }
        }
    }
}

/** The part of a font that says which code is which letter or glyph. */
internal class PdfCodeMap private constructor(val texts: Map<Int, String>, val glyphs: Map<Int, Int>, val lengths: PdfFont.CodeLengths?) {
    companion object {
        private const val MAX = 70_000
        private const val MAX_LENGTHS = 32
        /** A code can stand for a few letters, as in "ffi". */
        private const val MAX_LETTERS = 8

        fun read(data: ByteArray, budget: PdfBudget): PdfCodeMap {
            val texts = HashMap<Int, String>()
            val glyphs = HashMap<Int, Int>()
            val lengths = ArrayList<Triple<Int, Int, Int>>()
            val lexer = PdfLexer(data, 0, budget)
            val held = ArrayList<Any?>()
            while (true) {
                val item = lexer.read()
                if (item === PdfLexer.End) break
                if (item !is PdfWord) { if (held.size < MAX) held += item; continue }
                when (item.value) {
                    "endcodespacerange" -> held.chunked(2).forEach { (a, b) -> if (a is ByteArray && b is ByteArray && lengths.size < MAX_LENGTHS) lengths += Triple(a.size, code(a), code(b)) }
                    "endbfchar" -> held.chunked(2).forEach { pair -> put(texts, pair.getOrNull(0), pair.getOrNull(1)) }
                    "endbfrange" -> held.chunked(3).forEach { part ->
                        val (from, to) = (part.getOrNull(0) as? ByteArray)?.let(::code) to (part.getOrNull(1) as? ByteArray)?.let(::code)
                        if (from == null || to == null || to - from !in 0..0xFFFF || texts.size > MAX) return@forEach
                        budget.spend((to - from) * 4)
                        when (val target = part.getOrNull(2)) {
                            is List<*> -> target.forEachIndexed { i, t -> if (from + i <= to && t is ByteArray) texts[from + i] = text(t) }
                            is ByteArray -> {
                                val start = text(target)
                                if (start.isNotEmpty()) for (i in 0..to - from) texts[from + i] = start.dropLast(1) + (start.last() + i)
                            }
                        }
                    }
                    "endcidchar" -> held.chunked(2).forEach { pair -> (pair[0] as? ByteArray)?.let { c -> (pair.getOrNull(1) as? Double)?.let { glyphs[code(c)] = it.toInt() } } }
                    "endcidrange" -> held.chunked(3).forEach { part ->
                        val from = (part.getOrNull(0) as? ByteArray)?.let(::code) ?: return@forEach
                        val to = (part.getOrNull(1) as? ByteArray)?.let(::code) ?: return@forEach
                        val first = (part.getOrNull(2) as? Double)?.toInt() ?: return@forEach
                        if (to - from !in 0..0xFFFF || glyphs.size > MAX) return@forEach
                        budget.spend((to - from) * 4)
                        for (i in 0..to - from) glyphs[from + i] = first + i
                    }
                }
                held.clear()
            }
            return PdfCodeMap(texts, glyphs, lengths.takeIf { it.isNotEmpty() }?.let { PdfFont.CodeLengths(it) })
        }

        private fun put(texts: HashMap<Int, String>, from: Any?, to: Any?) {
            if (from is ByteArray && to is ByteArray) texts[code(from)] = text(to) else if (from is ByteArray && to is PdfName) PdfLetters.ofName(to.value)?.let { texts[code(from)] = it }
        }

        private fun code(bytes: ByteArray): Int = bytes.fold(0) { sum, b -> sum shl 8 or (b.toInt() and 0xFF) }

        private fun text(bytes: ByteArray): String =
            if (bytes.size == 1) (bytes[0].toInt() and 0xFF).toChar().toString()
            else CharArray(minOf(bytes.size / 2, MAX_LETTERS)) { ((bytes[it * 2].toInt() and 0xFF shl 8) or (bytes[it * 2 + 1].toInt() and 0xFF)).toChar() }.concatToString()
    }
}

/** What the font inside the file itself knows about its letters. Only looked at when the PDF says nothing. */
internal class PdfFontProgram private constructor(
    private val byCode: Map<Int, String>, private val byGlyph: Map<Int, String>,
    /** What the codes would mean on an old Macintosh, when nothing better is known. */
    private val byMacCode: Map<Int, String> = emptyMap(),
) {
    fun textOfCode(code: Int, canGuess: Boolean): String? = byCode[code] ?: if (canGuess) byMacCode[code] else null
    fun textOfGlyph(glyph: Int): String? = byGlyph[glyph]

    companion object {
        fun of(file: PdfFile, descriptor: Map<String, Any?>): PdfFontProgram? = runCatching {
            val stream = listOf("FontFile2", "FontFile3", "FontFile").firstNotNullOfOrNull { file.resolve(descriptor[it]) as? PdfStream } ?: return null
            val data = file.decode(stream) ?: return null
            when {
                data.size < 12 -> null
                data[0].toInt() == '%'.code || data[0] == 0x80.toByte() -> type1(data)
                data[0].toInt() == 1 && data[1].toInt() == 0 && data[2] < 32 && data[3].toInt() in 1..4 -> cff(data, 0)
                else -> trueType(data, file.budget)
            }
        }.getOrNull()

        /** The readable start of such a font lists its codes: "dup 65 /A put". */
        private fun type1(data: ByteArray): PdfFontProgram {
            val text = PdfLexer.ascii(data, 0, minOf(data.size, 64 * 1024)).substringBefore("eexec")
            val codes = Regex("dup\\s+(\\d+)\\s*/(\\S+)\\s+put").findAll(text).mapNotNull { m -> PdfLetters.ofName(m.groupValues[2])?.let { m.groupValues[1].toInt() to it } }.toMap()
            return PdfFontProgram(codes, emptyMap())
        }

        private class Reader(val data: ByteArray) {
            fun byte(at: Int) = data[at].toInt() and 0xFF
            fun short(at: Int) = byte(at) shl 8 or byte(at + 1)
            fun int(at: Int) = short(at) shl 16 or short(at + 2)
        }

        private fun trueType(data: ByteArray, budget: PdfBudget): PdfFontProgram? {
            val r = Reader(data)
            val tables = (0 until r.short(4)).associate { i -> PdfLexer.ascii(data, 12 + i * 16, 16 + i * 16) to r.int(12 + i * 16 + 8) }
            tables["CFF "]?.let { cff(data, it) }?.let { return it }
            val byGlyph = HashMap<Int, String>()
            // The names of the glyphs.
            tables["post"]?.let { post -> runCatching {
                if (r.int(post) != 0x00020000) return@runCatching
                val count = r.short(post + 32)
                val names = ArrayList<String>()
                var at = post + 34 + count * 2
                while (at < data.size && names.size < count) { val size = r.byte(at); if (at + 1 + size > data.size) break; names += PdfLexer.ascii(data, at + 1, at + 1 + size); at += 1 + size }
                for (glyph in 0 until count) {
                    val index = r.short(post + 34 + glyph * 2)
                    val name = if (index < 258) PdfLetters.MAC_GLYPHS.getOrNull(index) else names.getOrNull(index - 258)
                    name?.let(PdfLetters::ofName)?.let { byGlyph[glyph] = it }
                }
            } }
            val codes = HashMap<Int, Int>()
            val macCodes = HashMap<Int, String>()
            tables["cmap"]?.let { cmap ->
                for (i in 0 until minOf(r.short(cmap + 2), MAX_TABLES)) {
                    val platform = r.short(cmap + 4 + i * 8)
                    val kind = r.short(cmap + 6 + i * 8)
                    val glyphs = runCatching { characters(r, cmap + r.int(cmap + 8 + i * 8), budget) }.getOrNull() ?: continue
                    val isUnicode = platform == 0 || platform == 3 && kind in listOf(1, 10)
                    glyphs.forEach { (code, glyph) ->
                        if (isUnicode && code in 32..0xFFFF && code !in 0xE000..0xF8FF) { if (glyph !in byGlyph) byGlyph[glyph] = code.toChar().toString() }
                        if (platform == 3 && kind == 0) codes[code and 0xFF] = glyph else if (platform == 1) codes.getOrPut(code) { glyph }
                    }
                    // Codes that only count the letters from 1, or from the space, say nothing.
                    val used = glyphs.filterValues { it != 0 }.keys
                    val isCount = used.isNotEmpty() && (used.count { it < 32 } * 2 > used.size || used.min() <= 33 && used.max() < 126 && used.max() - used.min() + 1 == used.size)
                    if (platform == 1 && !isCount) used.forEach { code -> if (code >= 32) PdfLetters.MAC[code]?.let { macCodes[code] = it } }
                }
            }
            return PdfFontProgram(codes.mapNotNull { (code, glyph) -> byGlyph[glyph]?.let { code to it } }.toMap(), byGlyph, macCodes)
        }

        private const val MAX_TABLES = 16

        private fun characters(r: Reader, at: Int, budget: PdfBudget): Map<Int, Int> {
            val out = HashMap<Int, Int>()
            when (r.short(at)) {
                0 -> for (code in 0..255) r.byte(at + 6 + code).let { if (it != 0) out[code] = it }
                4 -> {
                    val count = r.short(at + 6) / 2
                    for (i in 0 until count) {
                        val end = r.short(at + 14 + i * 2)
                        val start = r.short(at + 16 + count * 2 + i * 2)
                        val delta = r.short(at + 16 + count * 4 + i * 2)
                        val place = at + 16 + count * 6 + i * 2
                        val offset = r.short(place)
                        budget.spend(maxOf(0, end - start) + 1)
                        if (start <= end) for (code in start..end) {
                            if (code == 0xFFFF) continue
                            val glyph = if (offset == 0) code + delta and 0xFFFF else {
                                val g = place + offset + (code - start) * 2
                                if (g + 1 >= r.data.size) 0 else r.short(g).let { if (it == 0) 0 else it + delta and 0xFFFF }
                            }
                            if (glyph != 0) out[code] = glyph
                        }
                    }
                }
                6 -> { val first = r.short(at + 6); for (i in 0 until r.short(at + 8)) out[first + i] = r.short(at + 10 + i * 2) }
                12 -> for (i in 0 until minOf(r.int(at + 12), 10_000)) {
                    val start = r.int(at + 16 + i * 12)
                    val end = r.int(at + 20 + i * 12)
                    if (start !in 0..0xFFFF || end - start !in 0..0xFFFF) continue
                    budget.spend(end - start + 1)
                    for (code in start..end) out[code] = r.int(at + 24 + i * 12) + code - start
                }
            }
            return out
        }

        /** Compact fonts name their glyphs, unless they were made for codes only. */
        private fun cff(data: ByteArray, start: Int): PdfFontProgram? {
            val r = Reader(data)
            fun number(at: Int, size: Int) = (0 until size).fold(0) { sum, i -> sum shl 8 or r.byte(at + i) }
            /** Where every item of a list starts, and where the last one ends. */
            fun index(at: Int): List<Int> {
                val count = r.short(at)
                if (count == 0) return listOf(at + 2)
                val size = r.byte(at + 2)
                val base = at + 3 + (count + 1) * size - 1
                return (0..count).map { base + number(at + 3 + it * size, size) }
            }
            val names = index(start + r.byte(start + 2))
            val tops = index(names.last())
            val strings = index(tops.last())
            val settings = HashMap<Int, List<Int>>()
            var at = tops[0]
            val held = ArrayList<Int>()
            while (at < tops[1]) {
                val b = r.byte(at++)
                when {
                    b == 12 -> { settings[1200 + r.byte(at++)] = held.toList(); held.clear() }
                    b <= 21 -> { settings[b] = held.toList(); held.clear() }
                    b == 28 -> { held += r.short(at).toShort().toInt(); at += 2 }
                    b == 29 -> { held += r.int(at); at += 4 }
                    b == 30 -> { while (r.byte(at) and 0x0F != 0x0F && r.byte(at) shr 4 != 0x0F) at++; at++; held += 0 }
                    b in 32..246 -> held += b - 139
                    b in 247..250 -> held += (b - 247) * 256 + r.byte(at++) + 108
                    b in 251..254 -> held += -(b - 251) * 256 - r.byte(at++) - 108
                }
            }
            // Fonts for many languages only have numbers.
            if (1230 in settings) return null
            fun name(id: Int): String? = if (id < PdfLetters.CFF_NAMES.size) PdfLetters.CFF_NAMES[id] else (id - 391).let { i -> if (i in 0 until strings.size - 1) PdfLexer.ascii(data, strings[i], strings[i + 1]) else null }
            val glyphs = index(start + (settings[17]?.firstOrNull() ?: return null)).size - 1
            val ids = IntArray(glyphs)
            val charset = settings[15]?.firstOrNull() ?: 0
            // Sets of small capitals and old figures, with an order of their own.
            if (charset == 1 || charset == 2) return null
            if (charset > 2) {
                at = start + charset
                val format = r.byte(at++)
                var glyph = 1
                while (glyph < glyphs) {
                    val first = r.short(at)
                    at += 2
                    val more = if (format == 0) 0 else if (format == 1) r.byte(at++) else r.short(at).also { at += 2 }
                    for (i in 0..more) if (glyph < glyphs) ids[glyph++] = first + i
                }
            } else {
                for (i in ids.indices) ids[i] = i
            }
            val byGlyph = ids.indices.mapNotNull { g -> name(ids[g])?.let(PdfLetters::ofName)?.let { g to it } }.toMap()
            val byCode = HashMap<Int, String>()
            val encoding = settings[16]?.firstOrNull() ?: 0
            if (encoding > 1) {
                at = start + encoding
                val format = r.byte(at++) and 0x7F
                val count = r.byte(at++)
                var glyph = 1
                repeat(count) {
                    val first = r.byte(at++)
                    val more = if (format == 0) 0 else r.byte(at++)
                    for (i in 0..more) byGlyph[glyph++]?.let { byCode[first + i] = it }
                }
            } else {
                val letters = byGlyph.values.toSet()
                for (code in 32..255) PdfLetters.STANDARD[code]?.takeIf { it in letters }?.let { byCode[code] = it }
            }
            return PdfFontProgram(byCode, byGlyph)
        }
    }
}

/** Names of letters, and which code is which letter in the usual encodings. */
internal object PdfLetters {
    private const val ASCII = "space exclam quotedbl numbersign dollar percent ampersand quotesingle parenleft parenright asterisk plus comma hyphen period slash " +
        "zero one two three four five six seven eight nine colon semicolon less equal greater question at A B C D E F G H I J K L M N O P Q R S T U V W X Y Z " +
        "bracketleft backslash bracketright asciicircum underscore grave a b c d e f g h i j k l m n o p q r s t u v w x y z braceleft bar braceright asciitilde"
    private const val LATIN = "nbspace exclamdown cent sterling currency yen brokenbar section dieresis copyright ordfeminine guillemotleft logicalnot sfthyphen registered macron " +
        "degree plusminus twosuperior threesuperior acute mu paragraph periodcentered cedilla onesuperior ordmasculine guillemotright onequarter onehalf threequarters questiondown " +
        "Agrave Aacute Acircumflex Atilde Adieresis Aring AE Ccedilla Egrave Eacute Ecircumflex Edieresis Igrave Iacute Icircumflex Idieresis " +
        "Eth Ntilde Ograve Oacute Ocircumflex Otilde Odieresis multiply Oslash Ugrave Uacute Ucircumflex Udieresis Yacute Thorn germandbls " +
        "agrave aacute acircumflex atilde adieresis aring ae ccedilla egrave eacute ecircumflex edieresis igrave iacute icircumflex idieresis " +
        "eth ntilde ograve oacute ocircumflex otilde odieresis divide oslash ugrave uacute ucircumflex udieresis yacute thorn ydieresis"
    private const val OTHERS = "quoteright ’ quoteleft ‘ quotedblleft “ quotedblright ” quotesinglbase ‚ quotedblbase „ bullet • ellipsis … endash – emdash — minus − Euro € trademark ™ " +
        "fi fi fl fl ff ff ffi ffi ffl ffl OE Œ oe œ Scaron Š scaron š Zcaron Ž zcaron ž Ydieresis Ÿ florin ƒ dagger † daggerdbl ‡ perthousand ‰ guilsinglleft ‹ guilsinglright › " +
        "fraction ⁄ dotlessi ı Lslash Ł lslash ł circumflex ˆ tilde ˜ breve ˘ dotaccent ˙ ring ˚ hungarumlaut ˝ ogonek ˛ caron ˇ nonbreakingspace \u00A0 softhyphen - hyphenminus - middot · " +
        "notequal ≠ infinity ∞ lessequal ≤ greaterequal ≥ partialdiff ∂ summation ∑ product ∏ pi π integral ∫ Omega Ω radical √ approxequal ≈ Delta ∆ lozenge ◊"

    private val NAMES: Map<String, String> = buildMap {
        ASCII.split(' ').forEachIndexed { i, name -> put(name, (32 + i).toChar().toString()) }
        LATIN.split(' ').forEachIndexed { i, name -> put(name, (0xA0 + i).toChar().toString()) }
        OTHERS.split(' ').chunked(2).forEach { (name, text) -> put(name, text) }
    }

    /** "A", "eacute", "uni00E9", "u20AC", "one.tnum", "threeoldstyle", "f_i". */
    fun ofName(name: String): String? {
        NAMES[name]?.let { return it }
        val base = name.substringBefore('.').removeSuffix("oldstyle").removeSuffix("fitted").removeSuffix("tab")
        if (base.isEmpty()) return null
        NAMES[base]?.let { return it }
        if ('_' in base) return base.split('_').map { ofName(it) ?: return null }.joinToString("")
        val hex = when {
            base.startsWith("uni") && base.length >= 7 -> base.substring(3, 7)
            base.startsWith("u") && base.length in 5..7 -> base.drop(1)
            else -> return null
        }
        return hex.toIntOrNull(16)?.takeIf { it in 32..0xFFFF }?.toChar()?.toString()
    }

    /** "0" for 0 and "2c" for a comma: some fonts name a letter by itself, or by its code. */
    fun ofPlainName(name: String, code: Int): String? = when {
        name.length == 1 && name[0].code == code || name.length == 2 && name.toIntOrNull(16) == code -> WINDOWS[code]
        else -> null
    }

    private val CODE = Regex("[A-Za-z]{1,2}(\\d{1,3})")

    /** "a65", "C65" or "G41": a letter, then the code. */
    fun codeOfName(name: String): Int? = CODE.matchEntire(name)?.groupValues?.get(1)?.toInt()?.takeIf { it in 0..255 }

    /** Code page 37: the letters, digits and signs that statements use. */
    val MAINFRAME: Map<Int, String> by lazy {
        val out = HashMap<Int, String>()
        fun put(from: Int, letters: String) = letters.forEachIndexed { i, c -> out[from + i] = c.toString() }
        put(0x4B, ".<(+")
        put(0x50, "&éêë")
        put(0x5A, "!\$*)")
        put(0x5E, ";")
        put(0x60, "-/")
        put(0x6B, ",%_>?")
        put(0x7A, ":#@'=\"")
        listOf(0x40 to " ", 0x42 to "â", 0x44 to "à", 0x48 to "ç", 0x54 to "è", 0x56 to "î", 0x57 to "ï", 0x62 to "Â", 0x64 to "À", 0x68 to "Ç", 0x71 to "É", 0x72 to "Ê", 0x73 to "Ë", 0x74 to "È", 0x76 to "Î", 0x77 to "Ï").forEach { (code, letter) -> out[code] = letter }
        put(0x81, "abcdefghi")
        put(0x91, "jklmnopqr")
        put(0xA2, "stuvwxyz")
        put(0xC1, "ABCDEFGHI")
        put(0xCB, "ô")
        put(0xD1, "JKLMNOPQR")
        put(0xDB, "û")
        put(0xDD, "ù")
        put(0xE2, "STUVWXYZ")
        put(0xEB, "Ô")
        put(0xF0, "0123456789")
        put(0xFB, "Û")
        put(0xFD, "Ù")
        out
    }

    /** Whether [codes] look like that: most letters there have a high code, and digits the highest. */
    fun isMainframe(codes: Set<Int>): Boolean =
        codes.size >= 10 && codes.count { it in MAINFRAME } >= codes.size * 0.85 && codes.count { it in 0xF0..0xF9 } >= 5 && codes.count { it >= 0x81 } * 2 > codes.size

    private val PLAIN: Map<Int, String> = (32..126).associateWith { it.toChar().toString() }

    val WINDOWS: Map<Int, String> = PLAIN + (0x80..0x9F).associateWith { WINDOWS_LETTERS[it - 0x80].toString() }.filterValues { it != PdfFont.UNKNOWN } + (0xA0..0xFF).associateWith { it.toChar().toString() }

    private const val MAC_LETTERS = "ÄÅÇÉÑÖÜáàâäãåçéèêëíìîïñóòôöõúùûü†°¢£§•¶ß®©™´¨≠ÆØ∞±≤≥¥µ∂∑∏π∫ªºΩæø¿¡¬√ƒ≈∆«»…\u00A0ÀÃÕŒœ–—“”‘’÷◊ÿŸ⁄€‹›\uFB01\uFB02‡·‚„‰ÂÊÁËÈÍÎÏÌÓÔ\uF8FFÒÚÛÙıˆ˜¯˘˙˚¸˝˛ˇ"
    val MAC: Map<Int, String> = PLAIN + MAC_LETTERS.indices.associate { i ->
        128 + i to when (val c = MAC_LETTERS[i]) { '\uFB01' -> "fi"; '\uFB02' -> "fl"; else -> c.toString() }
    }

    val STANDARD: Map<Int, String> = PLAIN + mapOf(0x27 to "’", 0x60 to "‘") + (
        "A1 ¡ A2 ¢ A3 £ A4 ⁄ A5 ¥ A6 ƒ A7 § A8 ¤ A9 ' AA “ AB « AC ‹ AD › AE fi AF fl B1 – B2 † B3 ‡ B4 · B6 ¶ B7 • B8 ‚ B9 „ BA ” BB » BC … BD ‰ BF ¿ C1 ` C2 ´ C3 ˆ C4 ˜ C5 ¯ C6 ˘ C7 ˙ C8 ¨ " +
            "CA ˚ CB ¸ CD ˝ CE ˛ CF ˇ D0 — E1 Æ E3 ª E8 Ł E9 Ø EA Œ EB º F1 æ F5 ı F8 ł F9 ø FA œ FB ß"
        ).split(' ').chunked(2).associate { (code, text) -> code.toInt(16) to text }

    /** The 258 glyphs that every Macintosh font numbers in the same way; those after the letters are not needed. */
    val MAC_GLYPHS: List<String> = listOf(".notdef", ".null", "nonmarkingreturn") + ASCII.split(' ') +
        ("Adieresis Aring Ccedilla Eacute Ntilde Odieresis Udieresis aacute agrave acircumflex adieresis atilde aring ccedilla eacute egrave ecircumflex edieresis iacute igrave icircumflex idieresis " +
            "ntilde oacute ograve ocircumflex odieresis otilde uacute ugrave ucircumflex udieresis dagger degree cent sterling section bullet paragraph germandbls registered copyright trademark acute dieresis " +
            "notequal AE Oslash infinity plusminus lessequal greaterequal yen mu partialdiff summation product pi integral ordfeminine ordmasculine Omega ae oslash questiondown exclamdown logicalnot radical " +
            "florin approxequal Delta guillemotleft guillemotright ellipsis nonbreakingspace Agrave Atilde Otilde OE oe endash emdash quotedblleft quotedblright quoteleft quoteright divide lozenge ydieresis " +
            "Ydieresis fraction currency guilsinglleft guilsinglright fi fl daggerdbl periodcentered quotesinglbase quotedblbase perthousand Acircumflex Ecircumflex Aacute Edieresis Egrave Iacute Icircumflex " +
            "Idieresis Igrave Oacute Ocircumflex apple Ograve Uacute Ucircumflex Ugrave dotlessi circumflex tilde macron breve dotaccent ring cedilla hungarumlaut ogonek caron").split(' ')

    /** The names that every compact font knows by number: the first 229 are letters. */
    val CFF_NAMES: List<String> = listOf(".notdef") + ASCII.split(' ').map { when (it) { "quotesingle" -> "quoteright"; "grave" -> "quoteleft"; else -> it } } +
        ("exclamdown cent sterling fraction yen florin section currency quotesingle quotedblleft guillemotleft guilsinglleft guilsinglright fi fl endash dagger daggerdbl periodcentered paragraph bullet " +
            "quotesinglbase quotedblbase quotedblright guillemotright ellipsis perthousand questiondown grave acute circumflex tilde macron breve dotaccent dieresis ring cedilla hungarumlaut ogonek caron " +
            "emdash AE ordfeminine Lslash Oslash OE ordmasculine ae dotlessi lslash oslash oe germandbls onesuperior logicalnot mu trademark Eth onehalf plusminus Thorn onequarter divide brokenbar degree " +
            "thorn threequarters twosuperior registered minus eth multiply threesuperior copyright Aacute Acircumflex Adieresis Agrave Aring Atilde Ccedilla Eacute Ecircumflex Edieresis Egrave Iacute " +
            "Icircumflex Idieresis Igrave Ntilde Oacute Ocircumflex Odieresis Ograve Otilde Scaron Uacute Ucircumflex Udieresis Ugrave Yacute Ydieresis Zcaron aacute acircumflex adieresis agrave aring " +
            "atilde ccedilla eacute ecircumflex edieresis egrave iacute icircumflex idieresis igrave ntilde oacute ocircumflex odieresis ograve otilde scaron uacute ucircumflex udieresis ugrave yacute " +
            "ydieresis zcaron").split(' ')
}
