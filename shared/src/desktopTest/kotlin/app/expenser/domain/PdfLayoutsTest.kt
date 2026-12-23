package app.expenser.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** All the layouts of statements.txt, where the format is explained. */
class PdfLayoutsTest {
    class Layout(val name: String, val lines: List<String>, val expected: String)

    @Test
    fun readsAllLayouts() {
        val wrong = layouts().mapNotNull { l -> show(l).takeIf { it != l.expected }?.let { "### ${l.name}\nEXPECTED\n${l.expected}\nFOUND\n$it" } }
        assertTrue(wrong.isEmpty(), "${wrong.size} wrong\n\n" + wrong.joinToString("\n\n"))
    }

    @Test
    fun sameFileGivesTheSameIds() = layouts().forEach { l ->
        val rows = (ImportFile.read(TestPdf.of(l.lines).bytes()) as ImportReady).file.rows()
        assertEquals(rows.size, ImportPlan.idsOf(rows).toSet().size, l.name)
    }

    /** Cut off after any line, or without its beginning, a statement still gives something or nothing, but no error. */
    @Test
    fun partsOfAStatement() = layouts().forEach { l ->
        l.lines.indices.forEach { i ->
            listOf(l.lines.take(i + 1), l.lines.take(1) + l.lines.drop(i + 1)).forEach { part -> runCatching { TestPdf.of(part).bytes() }.getOrNull()?.let { PdfStatement.read(PdfText.read(it)) } }
        }
    }

    companion object {
        fun layouts(): List<Layout> = PdfLayoutsTest::class.java.getResource("/statements.txt")!!.readText().replace("\r", "").split("\n### ").drop(1).map { text ->
            val (layout, expected) = text.split("\n--\n")
            Layout(layout.lines().first(), layout.lines().drop(1), expected.trim())
        }

        fun show(layout: Layout): String {
            val file = (ImportFile.read(TestPdf.of(layout.lines).bytes()) as? ImportReady)?.file ?: return "nothing"
            val notes = listOfNotNull(
                file.offBy?.let { if (it == 0L) "0" else money(it) } ?: "none",
                "unclear".takeIf { file.isDateUnclear }, "unsure".takeIf { !file.isDirectionSure }, file.otherCurrency,
            )
            return (listOf(notes.joinToString(" ")) + file.rows().map { r ->
                "${r.date} ${if (r.kind == Kind.EXPENSE) "-" else "+"}${money(r.cents)} ${Merchant.name(r.description)}" + (r.doubt?.let { " ($it)" } ?: "")
            }).joinToString("\n")
        }

        private fun money(cents: Long) = (if (cents < 0) "-" else "") + "${kotlin.math.abs(cents) / 100}.${(kotlin.math.abs(cents) % 100).toString().padStart(2, '0')}"
    }
}
