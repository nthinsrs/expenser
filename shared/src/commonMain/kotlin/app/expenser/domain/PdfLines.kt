package app.expenser.domain

import kotlin.math.abs

/** Letters that stand together. */
internal class PdfTextWord(val text: String, val x: Double, val right: Double, val size: Double, private val ends: List<Double> = emptyList()) {
    /** Where the character at [i] ends. */
    fun endOf(i: Int): Double = ends.getOrNull(i) ?: (x + (right - x) * (i + 1) / text.length)

    fun moved(by: Double) = PdfTextWord(text, x + by, right + by, size, ends.map { it + by })

    fun drop(count: Int) = PdfTextWord(text.drop(count), if (count == 0) x else endOf(count - 1), right, size, ends.drop(count))
}

/** Words next to each other, from left to right. */
internal class PdfLine(val page: Int, val y: Double, val words: List<PdfTextWord>) {
    val x get() = words.first().x
    val size = words.maxOf { it.size }
    val text: String by lazy { textOf(words) }

    companion object {
        /** A gap this wide, in letter heights, is more than a space. */
        private const val WIDE = 0.8

        /** Texts that stand apart get [Merchant.GAP] between them. */
        fun textOf(words: List<PdfTextWord>): String = buildString {
            words.forEachIndexed { i, w ->
                if (i > 0) append(if (w.x - words[i - 1].right > WIDE * maxOf(w.size, words[i - 1].size)) Merchant.GAP else " ")
                append(w.text)
            }
        }
    }
}

/** Puts the letters of a page together again. They can be stored in any order, and spaces are often only gaps. */
internal object PdfLines {
    /** Cheques are often printed in two or three lists beside each other. This puts every row of them on a line of its own. */
    fun unfold(lines: List<PdfLine>): List<PdfLine> {
        val out = ArrayList<PdfLine>()
        var lists: List<List<PdfTextWord>> = emptyList()
        lines.forEachIndexed { i, line ->
            if (i > 0 && lines[i - 1].page != line.page) lists = emptyList()
            val cells = line.words.fold(ArrayList<ArrayList<PdfTextWord>>()) { all, w ->
                if (all.isEmpty() || w.x - all.last().last().right > APART * w.size) all += arrayListOf(w) else all.last() += w
                all
            }
            val texts = cells.map { cell -> PdfWords.plain(cell.joinToString(" ") { it.text }) }
            val size = (2..texts.size / 2).firstOrNull { n -> texts.size % n == 0 && texts.indices.all { texts[it] == texts[it % n] } && texts.take(n).let { t -> t.any { "date" in it } && t.any(AMOUNT::containsMatchIn) } }
            if (size != null) lists = cells.chunked(size) { list -> list.flatten() } else if (cells.size == 1 && line.words.none { w -> w.text.any(Char::isDigit) }) lists = emptyList()
            if (lists.isEmpty()) { out += line; return@forEachIndexed }
            if (size != null) { out += PdfLine(line.page, line.y, lists[0]); return@forEachIndexed }
            // Between the end of one heading and the start of the next.
            val starts = lists.zipWithNext { a, b -> (a.last().right + b.first().x) / 2 }
            line.words.groupBy { w -> starts.count { w.x > it } }.toSortedMap().forEach { (n, words) ->
                val aside = lists[n].last().right - lists[0].last().right
                out += PdfLine(line.page, line.y, words.map { it.moved(-aside) })
            }
        }
        return out
    }

    private const val APART = 0.8
    private val AMOUNT = Regex("amount|montant|balance|solde")

    /** In letter heights: closer than this is the same line, and further apart than this is another word. */
    private const val SAME_LINE = 0.35
    private const val SPACE = 0.17

    fun of(pages: List<PdfPage>): List<PdfLine> = pages.flatMapIndexed { i, page -> of(page, i) }

    private fun of(page: PdfPage, number: Int): List<PdfLine> {
        val lines = ArrayList<MutableList<PdfGlyph>>()
        // Sorted from top to bottom, a letter belongs to the last line or begins a new one.
        page.glyphs.filter { it.size > 1 }.sortedBy { it.y }.forEach { g ->
            val last = lines.lastOrNull()
            if (last != null && g.y - last.first().y <= SAME_LINE * minOf(g.size, last.first().size)) last += g else lines += mutableListOf(g)
        }
        return lines.mapNotNull { glyphs ->
            val words = words(glyphs.sortedBy { it.x })
            if (words.isEmpty()) null else PdfLine(number, glyphs.map { it.y }.sorted()[glyphs.size / 2], words)
        }
    }

    private fun words(glyphs: List<PdfGlyph>): List<PdfTextWord> {
        val words = ArrayList<PdfTextWord>()
        val text = StringBuilder()
        var x = 0.0
        var right = 0.0
        var size = 0.0
        val ends = ArrayList<Double>()
        val recent = ArrayDeque<PdfGlyph>()
        fun close() {
            if (text.isNotEmpty()) words += PdfTextWord(text.toString(), x, right, size, ends.toList())
            text.clear()
            ends.clear()
        }
        glyphs.forEach { g ->
            // Bold letters are sometimes made by writing them twice, a little apart.
            if (recent.any { it.text == g.text && abs(it.x - g.x) < 0.3 * (g.right - g.x) }) return@forEach
            recent.addLast(g)
            if (recent.size > 3) recent.removeFirst()
            if (g.text.isBlank()) { close(); return@forEach }
            if (text.isNotEmpty() && g.x - right > SPACE * g.size) close()
            if (text.isEmpty()) { x = g.x; right = g.x; size = 0.0 }
            text.append(g.text)
            g.text.indices.forEach { ends += g.x + (g.right - g.x) * (it + 1) / g.text.length }
            right = maxOf(right, g.right)
            size = maxOf(size, g.size)
        }
        close()
        return words
    }
}
