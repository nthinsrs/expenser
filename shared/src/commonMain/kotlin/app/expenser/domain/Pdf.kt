package app.expenser.domain

/**
 * A small PDF writer: text in the two built-in Helvetica faces, filled rectangles and lines.
 * The built-in fonts keep files tiny and need no library, but cover Western European characters only;
 * anything else is written as "?".
 *
 * Coordinates are in points from the top left corner of the page.
 */
class Pdf(val width: Int = 612, val height: Int = 792) {
    enum class Align { LEFT, RIGHT }

    private val pages = mutableListOf<StringBuilder>()
    private val page: StringBuilder get() = pages.last()
    val pageCount: Int get() = pages.size

    fun addPage() {
        pages += StringBuilder()
    }

    /** Draws on an earlier page, for example to number the pages once their count is known. */
    fun onPage(index: Int, draw: Pdf.() -> Unit) {
        val target = pages.removeAt(index)
        pages += target
        draw()
        pages.removeAt(pages.lastIndex)
        pages.add(index, target)
    }

    /** [y] is the baseline of the text; [x] is its left or right end depending on [align]. */
    fun text(text: String, x: Double, y: Double, size: Double, bold: Boolean = false, color: Long = 0x000000, align: Align = Align.LEFT) {
        val bytes = encode(text)
        if (bytes.isEmpty()) return
        val left = if (align == Align.RIGHT) x - widthOf(bytes, size, bold) else x
        page.append(rgb(color)).append(" rg BT /F").append(if (bold) 2 else 1).append(' ').append(num(size)).append(" Tf ")
            .append(num(left)).append(' ').append(num(height - y)).append(" Td (")
        bytes.forEach { b ->
            // Octal escapes keep the file plain ASCII, so its length in characters is its length in bytes.
            if (b in 32..126 && b != '('.code && b != ')'.code && b != '\\'.code) page.append(b.toChar())
            else page.append('\\').append(b.toString(8).padStart(3, '0'))
        }
        page.append(") Tj ET\n")
    }

    fun rect(x: Double, y: Double, w: Double, h: Double, color: Long) {
        page.append(rgb(color)).append(" rg ").append(num(x)).append(' ').append(num(height - y - h)).append(' ')
            .append(num(w)).append(' ').append(num(h)).append(" re f\n")
    }

    fun line(x1: Double, y1: Double, x2: Double, y2: Double, color: Long, thickness: Double = 0.5) {
        page.append(rgb(color)).append(" RG ").append(num(thickness)).append(" w ").append(num(x1)).append(' ').append(num(height - y1))
            .append(" m ").append(num(x2)).append(' ').append(num(height - y2)).append(" l S\n")
    }

    fun build(title: String): ByteArray {
        val out = StringBuilder("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        fun obj(body: String) {
            offsets += out.length
            out.append(offsets.size).append(" 0 obj\n").append(body).append("\nendobj\n")
        }
        // 1 catalog, 2 page tree, 3 and 4 fonts, 5 info, then a page and its content for every page.
        obj("<< /Type /Catalog /Pages 2 0 R >>")
        obj("<< /Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${6 + it * 2} 0 R" }}] >>")
        obj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        obj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>")
        val utf16 = "FEFF" + title.map { it.code.toString(16).uppercase().padStart(4, '0') }.joinToString("")
        obj("<< /Title <$utf16> /Producer (Expenser) >>")
        pages.forEachIndexed { i, content ->
            obj(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $width $height] " +
                    "/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${7 + i * 2} 0 R >>",
            )
            obj("<< /Length ${content.length} >>\nstream\n${content}endstream")
        }
        val xref = out.length
        out.append("xref\n0 ").append(offsets.size + 1).append("\n0000000000 65535 f \n")
        offsets.forEach { out.append(it.toString().padStart(10, '0')).append(" 00000 n \n") }
        out.append("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R /Info 5 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toString().encodeToByteArray()
    }

    companion object {
        fun textWidth(text: String, size: Double, bold: Boolean = false): Double = widthOf(encode(text), size, bold)

        /** Shortens [text] with "…" until it fits in [maxWidth]. */
        fun ellipsize(text: String, maxWidth: Double, size: Double, bold: Boolean = false): String {
            if (textWidth(text, size, bold) <= maxWidth) return text
            var end = text.length
            while (end > 0 && textWidth(text.substring(0, end).trimEnd() + "…", size, bold) > maxWidth) end--
            return text.substring(0, end).trimEnd() + "…"
        }

        private fun widthOf(bytes: List<Int>, size: Double, bold: Boolean): Double {
            val widths = if (bold) BOLD else REGULAR
            return bytes.sumOf { b -> widths[(BASE_LETTER[b] ?: b.toChar()).code - 32] ?: SPECIAL[b] ?: 556 } * size / 1000
        }

        /** Two decimals, always with a dot. */
        private fun num(value: Double): String {
            val hundredths = kotlin.math.round(value * 100).toLong()
            val abs = kotlin.math.abs(hundredths)
            return (if (hundredths < 0) "-" else "") + (abs / 100) + "." + (abs % 100).toString().padStart(2, '0')
        }

        private fun rgb(color: Long): String =
            listOf(16, 8, 0).joinToString(" ") { num(((color shr it) and 0xFF) / 255.0) }

        /** Windows-1252 codes. Line breaks and the narrow spaces used in amounts become plain spaces. */
        private fun encode(text: String): List<Int> = buildList {
            var i = 0
            while (i < text.length) {
                val c = text[i]
                val code = c.code
                when {
                    code in 32..126 || code in 0xA0..0xFF -> add(code)
                    c == '\u202F' || c == '\u2009' || c.isWhitespace() -> add(32)
                    c == '\u2212' -> add(0x96)
                    // A character outside the basic plane takes two chars but should give one "?".
                    c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate() -> { add('?'.code); i++ }
                    // Emoji modifiers and joiners have no shape of their own.
                    c == '\u200D' || c == '\uFE0F' -> Unit
                    else -> add(WINDOWS_1252[c] ?: '?'.code)
                }
                i++
            }
        }

        private val WINDOWS_1252 = mapOf(
            '€' to 0x80, '‚' to 0x82, '„' to 0x84, '…' to 0x85, 'Š' to 0x8A, 'Œ' to 0x8C, 'Ž' to 0x8E, '‘' to 0x91, '’' to 0x92,
            '“' to 0x93, '”' to 0x94, '•' to 0x95, '–' to 0x96, '—' to 0x97, '™' to 0x99, 'š' to 0x9A, 'œ' to 0x9C, 'ž' to 0x9E, 'Ÿ' to 0x9F,
        )

        /** Accented letters are as wide as the letter underneath. */
        private val BASE_LETTER: Map<Int, Char> = buildMap {
            fun put(letters: String, base: Char) = letters.forEach { put(it.code, base) }
            put("ÀÁÂÃÄÅ", 'A'); put("Ç", 'C'); put("ÈÉÊË", 'E'); put("ÌÍÎÏ", 'I'); put("Ñ", 'N'); put("ÒÓÔÕÖØ", 'O'); put("ÙÚÛÜ", 'U'); put("Ý", 'Y')
            put("àáâãäå", 'a'); put("ç", 'c'); put("èéêë", 'e'); put("ìíîï", 'I'); put("ñ", 'n'); put("òóôõö", 'o'); put("ùúûü", 'u'); put("ýÿ", 'y')
            put(0xA0, ' ')
        }

        private val SPECIAL = mapOf(
            0x82 to 222, 0x84 to 333, 0x85 to 1000, 0x8C to 1000, 0x91 to 222, 0x92 to 222, 0x93 to 333, 0x94 to 333, 0x95 to 350,
            0x96 to 556, 0x97 to 1000, 0x99 to 1000, 0x9C to 944, 0xB0 to 400, 0xB7 to 278, 0xC6 to 1000, 0xE6 to 889,
        )

        // Advance widths of characters 32 to 126, from the Adobe font metrics.
        private val REGULAR = Widths(
            278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556, 556, 556, 556, 556, 556,
            556, 556, 278, 278, 584, 584, 584, 556, 1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556, 333, 556, 556, 500, 556, 556, 278, 556,
            556, 222, 222, 500, 222, 833, 556, 556, 556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584,
        )
        private val BOLD = Widths(
            278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556, 556, 556, 556, 556, 556,
            556, 556, 333, 333, 584, 584, 584, 611, 975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556, 333, 556, 611, 556, 611, 556, 333, 611,
            611, 278, 278, 556, 278, 889, 611, 611, 611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584,
        )
    }

    private class Widths(vararg val values: Int) {
        operator fun get(index: Int): Int? = values.getOrNull(index)
    }
}
