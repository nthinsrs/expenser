package app.expenser.domain

/** Uncompresses zlib data. Damaged data gives what came before the damage; more than [max] bytes is an error. The checksum at the end is not looked at. */
internal expect fun inflate(data: ByteArray, from: Int, length: Int, max: Int): ByteArray

internal expect fun digest(algorithm: String, data: ByteArray): ByteArray

/** AES in CBC mode, without padding. */
internal expect fun aes(key: ByteArray, iv: ByteArray, data: ByteArray, from: Int, length: Int, isEncrypting: Boolean): ByteArray

/** The file only opens with a password. */
class PdfLockedException : Exception()

/** The file would take too long, or too much memory. */
class PdfTooLargeException : Exception()

/** What one file may cost: about one for every byte that is read, written or kept. A few hundred bytes can ask for hours of work. */
internal class PdfBudget(private var left: Int = 128 * 1024 * 1024) {
    val isSpent get() = left <= 0
    fun spend(amount: Int) {
        left = if (amount in 0 until left) left - amount else 0
        if (left == 0) throw PdfTooLargeException()
    }

    fun exhaust(): Nothing { left = 0; throw PdfTooLargeException() }
}

/** What a file can hold: null, a [Boolean], a [Double], a [ByteArray] (text), a [List], or one of these. */
internal data class PdfName(val value: String)
internal data class PdfRef(val number: Int, val generation: Int)
internal data class PdfWord(val value: String)
internal class PdfDict(val map: Map<String, Any?>)
internal class PdfStream(val dict: PdfDict, val data: ByteArray, val from: Int, val length: Int, val owner: PdfRef?)

/** Takes the text of a file or of a page apart. */
internal class PdfLexer(private val data: ByteArray, var at: Int = 0, private val budget: PdfBudget = PdfBudget()) {
    private val end = data.size

    /** Closes a list or a dictionary, or says that nothing is left. */
    object Close
    object End

    private fun peek(ahead: Int = 0): Int = if (at + ahead < end) data[at + ahead].toInt() and 0xFF else -1

    fun skipSpace() {
        while (at < end) {
            val c = peek()
            if (c == '%'.code) while (at < end && peek() != 10 && peek() != 13) at++
            else if (isSpace(c)) at++
            else return
        }
    }

    fun read(depth: Int = 0): Any? {
        require(depth < MAX_DEPTH)
        val from = at
        skipSpace()
        val c = peek()
        if (c < 0) return End
        budget.spend(at - from + 1)
        return when (c.toChar()) {
            '/' -> name().also { budget.spend(at - from) }
            '(' -> text().also { budget.spend((at - from) * 2) }
            '[' -> { at++; items(depth) }
            '<' -> if (peek(1) == '<'.code) { at += 2; dict(items(depth)) } else hex().also { budget.spend(at - from) }
            '>' -> { at += if (peek(1) == '>'.code) 2 else 1; Close }
            ']' -> { at++; Close }
            ')', '{', '}' -> { at++; PdfWord(c.toChar().toString()) }
            '+', '-', '.', in '0'..'9' -> number()
            else -> when (val word = word()) {
                "true" -> true
                "false" -> false
                "null" -> null
                else -> PdfWord(word)
            }
        }
    }

    private fun items(depth: Int): List<Any?> {
        val items = ArrayList<Any?>()
        while (true) {
            budget.spend(ITEM)
            val item = read(depth + 1)
            if (item === Close || item === End) return items
            if (item is PdfWord) {
                // "5 0 R" points at another object. Any other word has no place here.
                val generation = items.getOrNull(items.size - 1) as? Double
                val number = items.getOrNull(items.size - 2) as? Double
                if (item.value == "R" && number != null && generation != null) {
                    items.removeAt(items.lastIndex)
                    items[items.lastIndex] = PdfRef(number.toInt(), generation.toInt())
                } else if (item.value == "endobj" || item.value == "endstream") {
                    return items
                }
            } else {
                items += item
            }
        }
    }

    private fun dict(items: List<Any?>): PdfDict {
        val map = LinkedHashMap<String, Any?>()
        var i = 0
        while (i < items.size) {
            val key = items[i] as? PdfName
            if (key == null) { i++; continue }
            if (i + 1 < items.size) map[key.value] = items[i + 1]
            i += 2
        }
        return PdfDict(map)
    }

    private fun word(): String {
        val start = at
        while (at < end && isRegular(peek())) at++
        if (at == start) at++
        return ascii(data, start, at)
    }

    private fun name(): PdfName {
        at++
        val out = StringBuilder()
        while (at < end && isRegular(peek())) {
            val c = peek()
            val high = hexDigit(peek(1))
            val low = hexDigit(peek(2))
            if (c == '#'.code && high >= 0 && low >= 0) { out.append((high * 16 + low).toChar()); at += 3 } else { out.append(c.toChar()); at++ }
        }
        return PdfName(out.toString())
    }

    private fun number(): Double {
        val start = at
        at++
        while (at < end && (peek() in '0'.code..'9'.code || peek() == '.'.code || peek() == '-'.code)) at++
        // "5.6E-14"
        if (at < end && (peek() or 32) == 'e'.code) {
            val sign = if (peek(1) == '-'.code || peek(1) == '+'.code) 1 else 0
            if (peek(1 + sign) in '0'.code..'9'.code) { at += 1 + sign; while (at < end && peek() in '0'.code..'9'.code) at++ }
        }
        val text = ascii(data, start, at)
        // Some programs write "--5" or "0.-3".
        return text.toDoubleOrNull() ?: (text.trimStart('-', '+').substringBefore('-').toDoubleOrNull() ?: 0.0) * if (text.startsWith("-")) -1 else 1
    }

    private fun hex(): ByteArray {
        val start = ++at
        while (at < end && peek() != '>'.code && at - start < MAX_TEXT) at++
        return PdfFilters.asciiHex(data, start, at - start).also { at++ }
    }

    private fun text(): ByteArray {
        at++
        val out = Bytes()
        var open = 1
        while (at < end && out.size < MAX_TEXT) {
            val c = peek()
            at++
            when (c.toChar()) {
                '(' -> { open++; out.add(c) }
                ')' -> if (--open == 0) break else out.add(c)
                '\\' -> {
                    val next = peek()
                    at++
                    when (next.toChar()) {
                        'n' -> out.add(10)
                        'r' -> out.add(13)
                        't' -> out.add(9)
                        'b' -> out.add(8)
                        'f' -> out.add(12)
                        '\r' -> if (peek() == 10) at++
                        '\n' -> Unit
                        in '0'..'7' -> {
                            var value = next - '0'.code
                            repeat(2) { if (peek() in '0'.code..'7'.code) { value = value * 8 + peek() - '0'.code; at++ } }
                            out.add(value)
                        }
                        else -> if (next >= 0) out.add(next)
                    }
                }
                else -> out.add(c)
            }
        }
        return out.toByteArray()
    }

    companion object {
        private const val MAX_DEPTH = 60
        private const val MAX_TEXT = 1024 * 1024
        /** What it costs to keep one more thing in a list. */
        private const val ITEM = 32

        fun isSpace(c: Int) = c == 32 || c in 9..13 && c != 11 || c == 0
        private fun isRegular(c: Int) = !isSpace(c) && c.toChar() !in "()<>[]{}/%"
        fun hexDigit(c: Int): Int = when (c) {
            in 48..57 -> c - 48
            in 65..70 -> c - 55
            in 97..102 -> c - 87
            else -> -1
        }

        fun ascii(data: ByteArray, from: Int, to: Int) = CharArray(to - from) { (data[from + it].toInt() and 0xFF).toChar() }.concatToString()
    }
}

/** A list of bytes that grows. */
internal class Bytes(size: Int = 64) {
    private var data = ByteArray(size)
    var size = 0
        private set

    fun add(byte: Int) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = byte.toByte()
    }

    operator fun get(index: Int): Byte = data[index]
    fun toByteArray() = data.copyOf(size)
}

/**
 * The structure of a PDF: finds its objects, unlocks them and uncompresses them. Made for files from anywhere, so
 * everything has a limit: what is read, how deep it goes and how large it may get. A damaged table of contents is made again.
 */
internal class PdfFile(private val data: ByteArray, val budget: PdfBudget = PdfBudget()) {
    /** Where an object is: in the file, or the [index]-th one in the stream [offset]. */
    private class Place(val offset: Int, val index: Int = -1)
    private class Packed(val data: ByteArray, val numbers: IntArray, val offsets: IntArray)

    private val places = HashMap<Int, Place>()
    private val loaded = HashMap<Int, Any?>()
    private val loading = HashSet<Int>()
    private val packed = HashMap<Int, Packed?>()
    private var trailer = emptyMap<String, Any?>()
    private var crypt: PdfCrypt? = null
    private var isRebuilt = false

    init {
        runCatching { readTables() }.onFailure { places.clear() }
        unlock()
        if (dict(dict(trailer["Root"])?.get("Pages")) == null) rebuild()
    }

    /** What [value] stands for, when it points at an object. */
    fun resolve(value: Any?): Any? {
        var current = value
        repeat(MAX_STEPS) { current = load(current as? PdfRef ?: return current) }
        return null
    }

    fun dict(value: Any?): Map<String, Any?>? = when (val it = resolve(value)) {
        is PdfDict -> it.map
        is PdfStream -> it.dict.map
        else -> null
    }

    fun list(value: Any?): List<Any?>? = resolve(value) as? List<*>
    fun number(value: Any?): Double? = resolve(value) as? Double
    fun name(value: Any?): String? = (resolve(value) as? PdfName)?.value

    /** The pages in order, with what they take from the groups they are in. */
    fun pages(): List<Map<String, Any?>> {
        val pages = ArrayList<Map<String, Any?>>()
        val seen = HashSet<PdfRef>()
        fun visit(node: Any?, inherited: Map<String, Any?>, depth: Int) {
            if (depth > MAX_STEPS || pages.size >= MAX_PAGES || node is PdfRef && !seen.add(node)) return
            val map = dict(node) ?: return
            val all = inherited + map.filterKeys { it in INHERITED }
            val kids = list(map["Kids"])
            if (kids != null) kids.forEach { visit(it, all, depth + 1) } else pages += all + map
        }
        visit(dict(trailer["Root"])?.get("Pages"), emptyMap(), 0)
        if (pages.isEmpty()) places.keys.sorted().forEach { if (pages.size < MAX_PAGES) dict(PdfRef(it, 0))?.let { o -> if (name(o["Type"]) == "Page") pages += o } }
        return pages
    }

    // Objects

    private fun load(ref: PdfRef): Any? {
        if (ref.number in loaded) return loaded[ref.number]
        // An object that needs itself to be read.
        if (!loading.add(ref.number)) return null
        try {
            val place = places[ref.number] ?: return null
            // Taken out in a later version of the file.
            if (place.offset < 0) return null
            val value = if (place.index >= 0) unpack(place, ref.number) else {
                val found = runCatching { readObject(place.offset, ref.number) }.getOrNull()
                if (found == null && !isRebuilt) {
                    rebuild()
                    return places[ref.number]?.let { if (it.index >= 0) unpack(it, ref.number) else readObject(it.offset, ref.number)?.value }
                }
                found?.value
            }
            loaded[ref.number] = value
            return value
        } finally {
            loading -= ref.number
        }
    }

    private class Found(val value: Any?, val number: Int)

    /** "12 0 obj" and what follows. Null when something else is there, or another object than [expected]. */
    private fun readObject(offset: Int, expected: Int?): Found? {
        if (offset !in data.indices) return null
        val lexer = PdfLexer(data, offset, budget)
        val number = (lexer.read() as? Double)?.toInt() ?: return null
        val generation = (lexer.read() as? Double)?.toInt() ?: return null
        if ((lexer.read() as? PdfWord)?.value != "obj" || expected != null && number != expected) return null
        val ref = PdfRef(number, generation)
        val value = lexer.read()
        if (value is PdfDict) {
            val after = lexer.at
            if ((lexer.read() as? PdfWord)?.value == "stream") return Found(stream(value, lexer.at, ref), number)
            lexer.at = after
        }
        return Found(crypt?.open(value, ref) ?: value, number)
    }

    private fun stream(dict: PdfDict, after: Int, ref: PdfRef): PdfStream {
        var from = after
        while (from < data.size && (data[from].toInt() == 32 || data[from].toInt() == 9)) from++
        // Spaces only count as such before the end of the line.
        if (from >= data.size || data[from].toInt() != 13 && data[from].toInt() != 10) from = after
        if (from < data.size && data[from].toInt() == 13) from++
        if (from < data.size && data[from].toInt() == 10) from++
        val length = number(dict.map["Length"])?.toInt()
        val isRight = length != null && length >= 0 && from + length <= data.size && PdfLexer(data, from + length, budget).let { runCatching { it.read() }.getOrNull() } == PdfWord("endstream")
        val end = if (isRight) from + length!! else endOfStream(from)
        val open = crypt?.open(dict, ref) as? PdfDict ?: dict
        return PdfStream(open, data, from, end - from, ref)
    }

    private var endSearched = 0
    private var endFound = -1

    /** Many streams without an end would each go through the rest of the file. */
    private fun endOfStream(from: Int): Int {
        if (from !in endSearched..endFound) {
            endSearched = from
            endFound = find("endstream", from).let { if (it < 0) data.size else it }
        }
        return endFound
    }

    private fun unpack(place: Place, number: Int): Any? {
        val box = packed.getOrPut(place.offset) {
            val stream = resolve(PdfRef(place.offset, 0)) as? PdfStream ?: return@getOrPut null
            val bytes = decode(stream) ?: return@getOrPut null
            val count = (number(stream.dict.map["N"]) ?: 0.0).toInt().coerceIn(0, minOf(bytes.size / 2, MAX_OBJECTS))
            val first = (number(stream.dict.map["First"]) ?: 0.0).toInt()
            val lexer = PdfLexer(bytes, 0, budget)
            val pairs = IntArray(count * 2) { (lexer.read() as? Double)?.toInt() ?: -1 }
            Packed(bytes, IntArray(count) { pairs[it * 2] }, IntArray(count) { first + pairs[it * 2 + 1] })
        } ?: return null
        val index = if (box.numbers.getOrNull(place.index) == number) place.index else box.numbers.indexOf(number)
        val offset = box.offsets.getOrNull(index) ?: return null
        return if (offset in box.data.indices) PdfLexer(box.data, offset, budget).read() else null
    }

    // The table of contents

    private fun readTables() {
        var next: Int? = findLast("startxref").let { at -> if (at < 0) null else (PdfLexer(data, at + 9, budget).read() as? Double)?.toInt() }
        val seen = HashSet<Int>()
        while (next != null && seen.add(next)) {
            val found = readTable(next)
            if (trailer.isEmpty()) trailer = found
            // Files for old and new readers have a second table.
            (found["XRefStm"] as? Double)?.toInt()?.let { if (seen.add(it)) readTable(it) }
            next = (found["Prev"] as? Double)?.toInt()
        }
    }

    /** The newest table is read first, so what is known stays. */
    private fun readTable(offset: Int): Map<String, Any?> {
        require(offset in data.indices)
        val lexer = PdfLexer(data, offset, budget)
        if (lexer.read() != PdfWord("xref")) return readTableStream(offset)
        while (true) {
            val first = lexer.read()
            if (first == PdfWord("trailer")) return (lexer.read() as PdfDict).map
            val start = (first as Double).toInt()
            repeat((lexer.read() as Double).toInt()) { i ->
                val at = (lexer.read() as Double).toInt()
                lexer.read()
                val isUsed = lexer.read() == PdfWord("n")
                if (start + i !in places) place(start + i, Place(if (isUsed) at else -1))
            }
        }
    }

    private fun readTableStream(offset: Int): Map<String, Any?> {
        val stream = readObject(offset, null)?.value as? PdfStream ?: error("no table")
        addPlaces(stream)
        return stream.dict.map
    }

    private fun addPlaces(stream: PdfStream) {
        val map = stream.dict.map
        val widths = list(map["W"])!!.map { (it as Double).toInt() }
        require(widths.size >= 3 && widths.all { it in 0..8 } && widths.sum() > 0)
        val bytes = decode(stream) ?: error("no table")
        val index = list(map["Index"])?.map { (it as Double).toInt() } ?: listOf(0, (map["Size"] as Double).toInt())
        var at = 0
        fun field(width: Int, default: Int): Int {
            if (width == 0) return default
            var value = 0L
            repeat(width) { value = value shl 8 or (bytes[at++].toLong() and 0xFF) }
            return value.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        }
        index.chunked(2).forEach { (start, count) ->
            for (number in start until start + count) {
                if (at + widths.sum() > bytes.size) return
                val type = field(widths[0], 1)
                val second = field(widths[1], 0)
                val third = field(widths[2], 0)
                if (number !in places) place(number, when (type) {
                    1 -> Place(second)
                    2 -> Place(second, third)
                    else -> Place(-1)
                })
            }
        }
    }

    private fun place(number: Int, place: Place) {
        if (places.size >= MAX_OBJECTS) throw PdfTooLargeException()
        places[number] = place
    }

    /** Goes through the whole file for objects. The last one with a number is the one that counts. */
    private fun rebuild() {
        isRebuilt = true
        places.clear()
        loaded.clear()
        packed.clear()
        val streams = ArrayList<Int>()
        // Where the newest version of an object stands.
        val since = HashMap<Int, Int>()
        var at = find("obj", 0)
        while (at >= 0) {
            startOfObject(at)?.let { (offset, number) -> place(number, Place(offset)); since[number] = offset }
            at = find("obj", at + 3)
        }
        var found = emptyMap<String, Any?>()
        at = find("trailer", 0)
        while (at >= 0) {
            (runCatching { PdfLexer(data, at + 7, budget).read() }.getOrNull() as? PdfDict)?.let { found = found + it.map }
            at = find("trailer", at + 7)
        }
        places.keys.sorted().forEach { number ->
            val map = runCatching { dict(PdfRef(number, 0)) }.getOrNull() ?: return@forEach
            when (name(map["Type"])) {
                "ObjStm" -> streams += number
                "XRef" -> found = found + map.filterKeys { it in TRAILER }
                "Catalog" -> if ("Root" !in found) found = found + ("Root" to PdfRef(number, 0))
            }
        }
        trailer = found
        // What was read until now was read without the key.
        if (crypt == null) unlock()
        streams.sortedBy { since[it] }.forEach { number ->
            val stream = resolve(PdfRef(number, 0)) as? PdfStream ?: return@forEach
            val bytes = runCatching { decode(stream) }.getOrNull() ?: return@forEach
            val lexer = PdfLexer(bytes, 0, budget)
            val offset = since.getValue(number)
            repeat((number(stream.dict.map["N"]) ?: 0.0).toInt().coerceIn(0, bytes.size / 2)) { i ->
                val inside = (lexer.read() as? Double)?.toInt() ?: return@forEach
                lexer.read()
                if ((since[inside] ?: -1) < offset) { place(inside, Place(number, i)); since[inside] = offset; loaded -= inside }
            }
        }
        if (dict(trailer["Root"]) == null) {
            places.keys.firstOrNull { name(dict(PdfRef(it, 0))?.get("Type")) == "Catalog" }?.let { trailer = trailer + ("Root" to PdfRef(it, 0)) }
        }
    }

    /** From "obj" back to the two numbers in front of it. */
    private fun startOfObject(word: Int): Pair<Int, Int>? {
        var at = word - 1
        fun back(isWanted: (Int) -> Boolean): Int { val from = at; while (at >= 0 && isWanted(data[at].toInt() and 0xFF)) at--; return from - at }
        val isDigit = { c: Int -> c in 48..57 }
        back(PdfLexer::isSpace)
        if (back(isDigit) == 0 || back(PdfLexer::isSpace) == 0) return null
        val end = at + 1
        if (back(isDigit) !in 1..9) return null
        return at + 1 to PdfLexer.ascii(data, at + 1, end).toInt()
    }

    private fun find(word: String, from: Int): Int {
        val first = word[0].code.toByte()
        var i = from
        while (i <= data.size - word.length && !(data[i] == first && word.indices.all { data[i + it] == word[it].code.toByte() })) i++
        budget.spend((i - from) / 4)
        return if (i <= data.size - word.length) i else -1
    }

    private fun findLast(word: String): Int {
        for (i in data.size - word.length downTo 0) if (word.indices.all { data[i + it] == word[it].code.toByte() }) return i
        return -1
    }

    // Encryption: most statements are locked against changes only, and open without a password.

    private fun unlock() {
        val ref = trailer["Encrypt"] ?: return
        val map = dict(ref)?.mapValues { resolve(it.value) } ?: return
        val id = list(trailer["ID"])?.firstOrNull().let { resolve(it) as? ByteArray } ?: ByteArray(0)
        val filters = dict(map["CF"]).orEmpty().mapValues { name(dict(it.value)?.get("CFM")) }
        crypt = PdfCrypt.of(map, id, filters) ?: throw PdfLockedException()
        // Read before the key was known, except the one that describes the lock.
        val lock = (ref as? PdfRef)?.number
        val keep = lock?.let { loaded[it] }
        loaded.clear()
        packed.clear()
        if (lock != null) loaded[lock] = keep
    }

    // Streams

    /** The content of [stream], or null for pictures and other content that is not text. */
    fun decode(stream: PdfStream): ByteArray? = try { uncompress(stream) } catch (e: PdfTooLargeException) {
        // It has been read for nothing, and other pages may ask for it again.
        budget.spend(MAX_DECODED)
        throw e
    }

    private fun uncompress(stream: PdfStream): ByteArray? {
        val map = stream.dict.map
        val filters = names(map["Filter"])
        val settings = map["DecodeParms"].let { v -> list(v)?.map { dict(it) } ?: listOf(dict(v)) }
        var bytes: ByteArray? = null
        val isTable = name(map["Type"]) == "XRef"
        if (crypt != null && stream.owner != null && !isTable && "Crypt" !in filters) bytes = crypt!!.openStream(stream)
        if (filters.size > MAX_FILTERS) throw PdfTooLargeException()
        filters.forEachIndexed { i, filter ->
            val input = bytes
            val from = if (input == null) stream.from else 0
            val length = input?.size ?: stream.length
            budget.spend(length)
            val source = input ?: stream.data
            val set = settings.getOrNull(i).orEmpty()
            fun setting(name: String, default: Int) = number(set[name])?.toInt() ?: default
            bytes = when (filter) {
                "FlateDecode", "Fl" -> unpredict(inflate(source, from, length, MAX_DECODED), ::setting)
                "LZWDecode", "LZW" -> unpredict(PdfFilters.lzw(source, from, length, setting("EarlyChange", 1), MAX_DECODED), ::setting)
                "ASCII85Decode", "A85" -> PdfFilters.ascii85(source, from, length, MAX_DECODED)
                "ASCIIHexDecode", "AHx" -> PdfFilters.asciiHex(source, from, length)
                "RunLengthDecode", "RL" -> PdfFilters.runLength(source, from, length, MAX_DECODED)
                "Crypt" -> source.copyOfRange(from, from + length)
                else -> return null
            }
            budget.spend(bytes!!.size)
        }
        return bytes ?: stream.data.copyOfRange(stream.from, stream.from + stream.length).also { budget.spend(it.size) }
    }

    private fun names(value: Any?): List<String> = when (val it = resolve(value)) {
        is PdfName -> listOf(it.value)
        is List<*> -> it.mapNotNull(::name)
        else -> emptyList()
    }

    private fun unpredict(bytes: ByteArray, setting: (String, Int) -> Int): ByteArray {
        val predictor = setting("Predictor", 1)
        if (predictor < 2) return bytes
        return PdfFilters.unpredict(bytes, predictor, setting("Colors", 1).coerceIn(1, 32), setting("BitsPerComponent", 8).coerceIn(1, 16), setting("Columns", 1).coerceIn(1, 1 shl 20))
    }

    companion object {
        private const val MAX_DECODED = 16 * 1024 * 1024
        private const val MAX_FILTERS = 8
        private const val MAX_OBJECTS = 200_000
        private const val MAX_STEPS = 32
        private const val MAX_PAGES = 300
        private val INHERITED = setOf("Resources", "MediaBox", "CropBox", "Rotate")
        private val TRAILER = setOf("Root", "Encrypt", "ID", "Info")
    }
}

internal object PdfFilters {
    fun asciiHex(data: ByteArray, from: Int, length: Int): ByteArray {
        val out = Bytes(length / 2 + 1)
        var high = -1
        for (i in from until from + length) {
            if (data[i].toInt() == '>'.code) break
            val digit = PdfLexer.hexDigit(data[i].toInt())
            if (digit < 0) continue
            if (high < 0) high = digit else { out.add(high * 16 + digit); high = -1 }
        }
        if (high >= 0) out.add(high * 16)
        return out.toByteArray()
    }

    fun ascii85(data: ByteArray, from: Int, length: Int, max: Int): ByteArray {
        val out = Bytes(length)
        val group = IntArray(5)
        var count = 0
        fun flush(size: Int) {
            for (i in size until 5) group[i] = 84
            val value = group.fold(0L) { sum, digit -> sum * 85 + digit }
            for (i in 0 until size - 1) out.add((value shr (24 - i * 8)).toInt() and 0xFF)
        }
        for (i in from until from + length) {
            val c = data[i].toInt()
            when {
                c == '~'.code -> if (count == 0 && out.size == 0) Unit else break
                c == '<'.code && data.getOrNull(i + 1)?.toInt() == '~'.code -> Unit
                c == 'z'.code && count == 0 -> { repeat(4) { out.add(0) }; if (out.size > max) throw PdfTooLargeException() }
                c in 33..117 -> { group[count++] = c - 33; if (count == 5) { flush(5); count = 0 } }
            }
        }
        if (count > 1) flush(count)
        return out.toByteArray()
    }

    fun runLength(data: ByteArray, from: Int, length: Int, max: Int): ByteArray {
        val out = Bytes(length * 2 + 16)
        var at = from
        val end = from + length
        while (at < end) {
            val n = data[at++].toInt() and 0xFF
            if (n == 128) break
            if (n < 128) repeat(n + 1) { if (at < end) out.add(data[at++].toInt()) }
            else if (at < end) { val b = data[at++].toInt(); repeat(257 - n) { out.add(b) } }
            if (out.size > max) throw PdfTooLargeException()
        }
        return out.toByteArray()
    }

    fun lzw(data: ByteArray, from: Int, length: Int, early: Int, max: Int): ByteArray {
        val out = Bytes(length * 3 + 16)
        // Every code is a piece of what was written already: where it starts and how long it is.
        val starts = IntArray(4097)
        val sizes = IntArray(4097)
        var next = 258
        var width = 9
        var last = -1
        var lastStart = 0
        var bits = 0
        var count = 0
        var at = from
        while (true) {
            while (count < width) {
                if (at >= from + length) return out.toByteArray()
                bits = bits shl 8 or (data[at++].toInt() and 0xFF)
                count += 8
            }
            val code = bits shr (count - width) and ((1 shl width) - 1)
            count -= width
            bits = bits and ((1 shl count) - 1)
            if (code == 257) return out.toByteArray()
            if (code == 256) { next = 258; width = 9; last = -1; continue }
            val start = out.size
            when {
                code < 256 -> out.add(code)
                code < next -> repeat(sizes[code]) { out.add(out[starts[code] + it].toInt()) }
                last >= 0 -> { val size = start - lastStart; repeat(size) { out.add(out[lastStart + it].toInt()) }; out.add(out[lastStart].toInt()) }
                else -> return out.toByteArray()
            }
            if (last >= 0 && next < 4096) {
                starts[next] = lastStart
                sizes[next] = start - lastStart + 1
                next++
            }
            last = code
            lastStart = start
            width = when { next + early >= 2048 -> 12; next + early >= 1024 -> 11; next + early >= 512 -> 10; else -> 9 }
            if (out.size > max) throw PdfTooLargeException()
        }
    }

    /** Undoes what was done to make a table or a picture compress better. */
    fun unpredict(data: ByteArray, predictor: Int, colors: Int, bits: Int, columns: Int): ByteArray {
        val step = maxOf(1, colors * bits / 8)
        val row = ((colors * bits).toLong() * columns + 7).div(8).toInt()
        if (predictor == 2) {
            if (bits != 8) return data
            val out = data.copyOf()
            for (i in out.indices) if (i % row >= step) out[i] = (out[i] + out[i - step]).toByte()
            return out
        }
        if (row > 1_000_000) throw PdfTooLargeException()
        val rows = (data.size + row) / (row + 1)
        val out = ByteArray(rows * row)
        for (r in 0 until rows) {
            val source = r * (row + 1)
            val to = r * row
            val type = data[source].toInt()
            for (i in 0 until row) {
                val raw = if (source + 1 + i < data.size) data[source + 1 + i].toInt() and 0xFF else 0
                val a = if (i >= step) out[to + i - step].toInt() and 0xFF else 0
                val b = if (r > 0) out[to + i - row].toInt() and 0xFF else 0
                val c = if (r > 0 && i >= step) out[to + i - row - step].toInt() and 0xFF else 0
                val add = when (type) {
                    1 -> a
                    2 -> b
                    3 -> (a + b) / 2
                    4 -> {
                        val p = a + b - c
                        val pa = kotlin.math.abs(p - a)
                        val pb = kotlin.math.abs(p - b)
                        val pc = kotlin.math.abs(p - c)
                        if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
                    }
                    else -> 0
                }
                out[to + i] = (raw + add).toByte()
            }
        }
        return out
    }
}

/** Opens what is encrypted in a file that needs no password to read. */
internal class PdfCrypt private constructor(private val key: ByteArray, private val streams: Method, private val texts: Method) {
    enum class Method { NONE, RC4, AES, AES_256 }

    fun openStream(stream: PdfStream): ByteArray = open(stream.data, stream.from, stream.length, stream.owner!!, streams)

    /** Every text in [value]. */
    fun open(value: Any?, ref: PdfRef): Any? = when (value) {
        is ByteArray -> open(value, 0, value.size, ref, texts)
        is List<*> -> value.map { open(it, ref) }
        is PdfDict -> PdfDict(value.map.mapValues { open(it.value, ref) })
        else -> value
    }

    private fun open(data: ByteArray, from: Int, length: Int, ref: PdfRef, method: Method): ByteArray {
        if (method == Method.NONE) return data.copyOfRange(from, from + length)
        val own = if (method == Method.AES_256) key else {
            val number = byteArrayOf(ref.number.toByte(), (ref.number shr 8).toByte(), (ref.number shr 16).toByte(), ref.generation.toByte(), (ref.generation shr 8).toByte())
            digest("MD5", key + number + if (method == Method.AES) SALT else ByteArray(0)).copyOf(minOf(key.size + 5, 16))
        }
        if (method == Method.RC4) return rc4(own, data.copyOfRange(from, from + length))
        val size = (length - 16) / 16 * 16
        if (size <= 0) return ByteArray(0)
        val open = aes(own, data.copyOfRange(from, from + 16), data, from + 16, size, isEncrypting = false)
        val padding = open.last().toInt()
        return if (padding in 1..16) open.copyOf(open.size - padding) else open
    }

    companion object {
        private val SALT = "sAlT".encodeToByteArray()
        private val PADDING = intArrayOf(
            0x28, 0xBF, 0x4E, 0x5E, 0x4E, 0x75, 0x8A, 0x41, 0x64, 0x00, 0x4E, 0x56, 0xFF, 0xFA, 0x01, 0x08,
            0x2E, 0x2E, 0x00, 0xB6, 0xD0, 0x68, 0x3E, 0x80, 0x2F, 0x0C, 0xA9, 0xFE, 0x64, 0x53, 0x69, 0x7A,
        ).let { a -> ByteArray(a.size) { a[it].toByte() } }

        /** Null when a password is needed, or for a kind of lock that is not known. */
        fun of(map: Map<String, Any?>, id: ByteArray, filters: Map<String, String?>): PdfCrypt? {
            if ((map["Filter"] as? PdfName)?.value != "Standard") return null
            val version = (map["V"] as? Double)?.toInt() ?: 0
            val revision = (map["R"] as? Double)?.toInt() ?: return null
            val owner = map["O"] as? ByteArray ?: return null
            val user = map["U"] as? ByteArray ?: return null
            fun method(which: String): Method {
                if (version < 4) return Method.RC4
                val name = (map[which] as? PdfName)?.value ?: "Identity"
                return when (filters[name]) {
                    "V2" -> Method.RC4
                    "AESV2" -> Method.AES
                    "AESV3" -> Method.AES_256
                    else -> Method.NONE
                }
            }
            val key = if (revision >= 5) key256(map, user, revision) else {
                val told = (((map["Length"] as? Double)?.toInt() ?: 40).let { if (it < 40) it * 8 else it } / 8).coerceIn(5, 16)
                // Not every program follows the rules, and only the right key passes the check.
                val sizes = if (revision == 2) listOf(5) else if (version >= 4) listOf(16, told) else listOf(told, 16)
                val isPlain = map["EncryptMetadata"] == false
                listOf(isPlain, !isPlain).firstNotNullOfOrNull { plain -> sizes.firstNotNullOfOrNull { key128(map, id, owner, user, revision, it, plain) } }
            }
            return key?.let { PdfCrypt(it, method("StmF"), method("StrF")) }
        }

        private fun key128(map: Map<String, Any?>, id: ByteArray, owner: ByteArray, user: ByteArray, revision: Int, size: Int, isPlain: Boolean): ByteArray? {
            val rights = (map["P"] as? Double)?.toLong()?.toInt() ?: 0
            val open = if (revision >= 4 && isPlain) ByteArray(4) { -1 } else ByteArray(0)
            var hash = digest("MD5", PADDING + owner.copyOf(32) + ByteArray(4) { (rights shr (it * 8)).toByte() } + id + open)
            if (revision >= 3) repeat(50) { hash = digest("MD5", hash.copyOf(size)) }
            val key = hash.copyOf(size)
            val check = if (revision == 2) rc4(key, PADDING) else {
                (0..19).fold(digest("MD5", PADDING + id)) { value, i -> rc4(ByteArray(size) { (key[it].toInt() xor i).toByte() }, value) }
            }
            return key.takeIf { user.size >= check.size && check.indices.all { check[it] == user[it] } }
        }

        private fun key256(map: Map<String, Any?>, user: ByteArray, revision: Int): ByteArray? {
            val sealed = map["UE"] as? ByteArray ?: return null
            if (user.size < 48 || sealed.size < 32) return null
            fun hash(salt: ByteArray) = if (revision == 5) digest("SHA-256", salt) else hardHash(salt)
            if (!hash(user.copyOfRange(32, 40)).contentEquals(user.copyOf(32))) return null
            return aes(hash(user.copyOfRange(40, 48)), ByteArray(16), sealed, 0, 32, isEncrypting = false)
        }

        /** The hash of PDF 2.0, for an empty password. */
        private fun hardHash(salt: ByteArray): ByteArray {
            var k = digest("SHA-256", salt)
            var round = 0
            while (true) {
                val many = ByteArray(k.size * 64) { k[it % k.size] }
                val e = aes(k.copyOf(16), k.copyOfRange(16, 32), many, 0, many.size, isEncrypting = true)
                k = digest(listOf("SHA-256", "SHA-384", "SHA-512")[(0 until 16).sumOf { e[it].toInt() and 0xFF } % 3], e)
                round++
                if (round >= 64 && (e.last().toInt() and 0xFF) <= round - 32) return k.copyOf(32)
            }
        }

        fun rc4(key: ByteArray, data: ByteArray): ByteArray {
            val s = IntArray(256) { it }
            var j = 0
            for (i in 0..255) {
                j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
                s[i] = s[j].also { s[j] = s[i] }
            }
            var i = 0
            j = 0
            return ByteArray(data.size) { n ->
                i = (i + 1) and 0xFF
                j = (j + s[i]) and 0xFF
                s[i] = s[j].also { s[j] = s[i] }
                (data[n].toInt() xor s[(s[i] + s[j]) and 0xFF]).toByte()
            }
        }
    }
}
