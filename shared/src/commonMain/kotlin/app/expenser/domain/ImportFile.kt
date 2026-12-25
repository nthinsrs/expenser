package app.expenser.domain

import kotlinx.datetime.LocalDate

/** One purchase or income read from a file. The amount is positive; [kind] says which way it went. */
data class ImportRow(
    val date: LocalDate,
    val cents: Long,
    val kind: Kind,
    val category: String,
    val subcategory: String,
    /** The text of the file, unchanged: ids are made from it. */
    val description: String,
    /** What the bank tells its transactions apart with. */
    val bankId: String? = null,
    /** Why this line of a statement is probably not something to add. */
    val doubt: Doubt? = null,
    /** When it reached the account, for a statement that gives both dates. */
    val posted: LocalDate? = null,
)

/** Lines of a statement that are left out unless the user ticks them. */
enum class Doubt { ALREADY_HERE, TRANSFER, REFUND }

/** Rows that share a category, to choose together where they go. */
data class ImportGroup(val kind: Kind, val category: String, val subcategory: String)

val ImportRow.group: ImportGroup get() = ImportGroup(kind, category, subcategory)

/** A file with entries: a statement from a bank or a card, or a list from another app. */
interface ImportFile {
    /** A statement names shops, a list from another app has categories. */
    val isStatement: Boolean

    /** True when nothing in the file tells whether the day or the month comes first. */
    val isDateUnclear: Boolean

    /** The better guess when [isDateUnclear]. */
    val isProbablyDayFirst: Boolean get() = true

    /** Lines in the file, with those that [rows] leaves out. */
    val lineCount: Int

    /** Whether the file always says which way the money went. */
    val isDirectionSure: Boolean

    /** The currency that the file names, if it is not the Canadian dollar. */
    val otherCurrency: String?

    /** Whether it was read from the pages of a document, where a line could be missed. */
    val isDocument: Boolean get() = false

    /** Of a document: what is missing between the balances that it shows, or null when it shows none. Zero when everything adds up. */
    val offBy: Long? get() = null

    /**
     * [dayFirst] is only looked at when [isDateUnclear]. [swap] turns expenses into income and the other way around.
     * Lines without a usable date or amount are left out, and so is what the bank has not completed.
     */
    fun rows(dayFirst: Boolean = isProbablyDayFirst, swap: Boolean = false): List<ImportRow>

    companion object {
        const val MAX_BYTES = 20 * 1024 * 1024

        /** Some have other text in front. */
        private fun isPdf(bytes: ByteArray) = "%PDF-" in CharArray(minOf(bytes.size, 1024)) { (bytes[it].toInt() and 0xFF).toChar() }.concatToString()

        /** With a password it starts with its own mark; without one it is a zip whose first file has this name. */
        private fun isBackup(bytes: ByteArray): Boolean {
            fun holds(at: Int, text: String) = bytes.size >= at + text.length && text.indices.all { bytes[at + it].toInt() == text[it].code }
            return holds(0, "EXPNSR") || (holds(0, "PK\u0003\u0004") && holds(30, "ledger.json"))
        }

        private fun readPdf(bytes: ByteArray): ImportResult = try {
            val pages = PdfText.read(bytes)
            if (pages.isNotEmpty() && pages.all { it.glyphs.isEmpty() }) ImportProblem.PICTURE else PdfStatement.read(pages)?.let(::ImportReady) ?: ImportProblem.PDF
        } catch (_: PdfLockedException) {
            ImportProblem.LOCKED
        } catch (_: Exception) {
            ImportProblem.UNREADABLE
        }

        /** Goes by what is in the file: names and types of downloaded files are often wrong. */
        fun read(bytes: ByteArray): ImportResult {
            fun starts(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it].toInt() and 0xFF == b[it] }
            return when {
                // With its photos, a backup can be larger than any statement.
                isBackup(bytes) -> ImportProblem.BACKUP
                bytes.size > MAX_BYTES -> ImportProblem.UNREADABLE
                isPdf(bytes) -> readPdf(bytes)
                starts(0x50, 0x4B, 3, 4) || starts(0xD0, 0xCF, 0x11, 0xE0) -> ImportProblem.SPREADSHEET
                else -> {
                    val text = decodeText(bytes)
                    (if (OfxFile.isOfx(text)) OfxFile.read(text) else CsvFile.read(text))?.let(::ImportReady) ?: ImportProblem.UNREADABLE
                }
            }
        }
    }
}

sealed interface ImportResult

class ImportReady(val file: ImportFile) : ImportResult

enum class ImportProblem : ImportResult { PDF, PICTURE, LOCKED, SPREADSHEET, BACKUP, UNREADABLE, NO_FILE }

/** UTF-8 or UTF-16 by its mark, UTF-8 when it is valid, or else the usual encoding of Windows. */
internal fun decodeText(bytes: ByteArray): String {
    fun mark(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it].toInt() and 0xFF == b[it] }
    if (mark(0xEF, 0xBB, 0xBF)) return bytes.decodeToString(3)
    if (mark(0xFF, 0xFE) || mark(0xFE, 0xFF)) {
        val low = if (mark(0xFF, 0xFE)) 0 else 1
        return CharArray(bytes.size / 2 - 1) { i ->
            val at = 2 + i * 2
            (((bytes[at + 1 - low].toInt() and 0xFF) shl 8) or (bytes[at + low].toInt() and 0xFF)).toChar()
        }.concatToString()
    }
    return try {
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        CharArray(bytes.size) { i ->
            val b = bytes[i].toInt() and 0xFF
            if (b in 0x80..0x9F) WINDOWS_LETTERS[b - 0x80] else b.toChar()
        }.concatToString()
    }
}

internal const val WINDOWS_LETTERS = "€\uFFFD‚ƒ„…†‡ˆ‰Š‹Œ\uFFFDŽ\uFFFD\uFFFD‘’“”•–—˜™š›œ\uFFFDžŸ"
