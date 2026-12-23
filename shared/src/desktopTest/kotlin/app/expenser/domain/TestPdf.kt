package app.expenser.domain

/** Small PDFs that imitate the layouts of statements. Every name and amount in them is made up. */
class TestPdf(private val width: Int = 612, private val height: Int = 792) {
    private val pages = mutableListOf(StringBuilder())
    private var y = 60.0

    fun page() = apply { pages += StringBuilder(); y = 60.0 }

    fun gap(points: Int = 24) = apply { y += points }

    /**
     * Lines with cells between "|". [columns] says where each cell stands: "40" begins there and ">400" ends there.
     * A line that begins with "=" is one text at the left.
     */
    fun table(columns: String, lines: String, step: Double = 12.0, size: Double = 9.0) = apply {
        val places = columns.split(' ')
        lines.trimIndent().lines().forEach { line ->
            if (line.startsWith("=")) text(40.0, y, line.drop(1).trim(), size)
            else line.split('|').forEachIndexed { i, cell ->
                val value = cell.trim()
                val place = places[i]
                if (value.isNotEmpty()) text(if (place[0] == '>') place.drop(1).toDouble() - widthOf(value, size) else place.toDouble(), y, value, size)
            }
            y += step
        }
    }

    fun text(x: Double, y: Double, text: String, size: Double = 9.0) = apply {
        pages.last().append("BT /F1 $size Tf ${"%.2f".format(java.util.Locale.ROOT, x)} ${"%.2f".format(java.util.Locale.ROOT, height - y)} Td (${escape(text)}) Tj ET\n")
    }

    fun raw(content: String) = apply { pages.last().append(content).append('\n') }

    fun contents(): List<String> = pages.map { it.toString() }

    fun bytes(): ByteArray = build(
        buildList {
            add("<< /Type /Catalog /Pages 2 0 R >>")
            add("<< /Type /Pages /Count ${pages.size} /MediaBox [0 0 $width $height] /Resources << /Font << /F1 3 0 R >> >> /Kids [${pages.indices.joinToString(" ") { "${4 + it * 2} 0 R" }}] >>")
            add(FONT)
            pages.forEachIndexed { i, content -> add("<< /Type /Page /Parent 2 0 R /Contents ${5 + i * 2} 0 R >>"); add(stream(content.toString())) }
        },
    )

    companion object {
        /** From lines like "@columns 40 90 >520" (see [table]), "@gap 24", "@page" and the lines of the table. */
        fun of(layout: List<String>): TestPdf {
            val pdf = TestPdf()
            var columns = "40"
            val rows = ArrayList<String>()
            fun flush() { if (rows.isNotEmpty()) pdf.table(columns, rows.joinToString("\n")); rows.clear() }
            layout.forEach { line ->
                when {
                    line.startsWith("@columns ") -> { flush(); columns = line.removePrefix("@columns ").trim() }
                    line.startsWith("@gap") -> { flush(); pdf.gap(line.removePrefix("@gap").trim().toIntOrNull() ?: 24) }
                    line.startsWith("@page") -> { flush(); pdf.page() }
                    line.isNotBlank() -> rows += line
                }
            }
            flush()
            return pdf
        }

        const val FONT = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"

        fun widthOf(text: String, size: Double): Double = text.sumOf { Pdf.widthOfCode(code(it), false) } * size

        fun stream(content: String, more: String = "") = "<< /Length ${content.length} $more >>\nstream\n$content\nendstream"

        /** One byte for each character, from 0 to 255. */
        fun build(objects: List<String>, trailer: String = ""): ByteArray {
            val out = StringBuilder("%PDF-1.4\n")
            val places = objects.mapIndexed { i, o -> out.length.also { out.append("${i + 1} 0 obj\n$o\nendobj\n") } }
            val table = out.length
            out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
            places.forEach { out.append("%010d 00000 n \n".format(it)) }
            out.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R $trailer >>\nstartxref\n$table\n%%EOF\n")
            return out.toString().toByteArray(Charsets.ISO_8859_1)
        }

        /** The letters of Windows, where a few are not at their usual place. */
        private fun code(c: Char): Int = c.toString().toByteArray(charset("windows-1252"))[0].toInt() and 0xFF

        fun escape(text: String) = text.map { c -> if (c in "()\\") "\\$c" else code(c).toChar().toString() }.joinToString("")
    }
}
