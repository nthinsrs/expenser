package app.expenser.domain

import kotlinx.datetime.LocalDate

/**
 * A statement in the OFX format, which banks also offer as QFX (Quicken) or for Microsoft Money. One file can hold several
 * accounts. The older kind of OFX is not XML and leaves out closing tags, so this only looks at opening tags and their text.
 */
class OfxFile private constructor(private val statements: List<Statement>) : ImportFile {

    private class Statement(val isCard: Boolean) {
        var account = ""
        var currency = ""
        val transactions = mutableListOf<Map<String, String>>()
    }

    override val isStatement get() = true
    override val isDateUnclear get() = false
    override val isDirectionSure get() = true
    override val lineCount = statements.sumOf { it.transactions.size }
    override val otherCurrency = statements.map { it.currency.uppercase() }.firstOrNull { it.isNotEmpty() && it != "CAD" }

    override fun rows(dayFirst: Boolean, swap: Boolean): List<ImportRow> = statements.flatMap { s ->
        // Some banks give many transactions the same id. Those ids are of no use.
        val ids = s.transactions.mapNotNull { it["FITID"] }
        val usable = ids.size == ids.toSet().size
        s.transactions.mapNotNull { t ->
            val date = date(t["DTPOSTED"].orEmpty())
            val signed = cents(t["TRNAMT"].orEmpty())
            if (date == null || signed == null || signed == 0L || t["TRNTYPE"] == "HOLD") return@mapNotNull null
            val kind = if ((signed < 0) != swap) Kind.EXPENSE else Kind.INCOME
            val text = text(t["NAME"].orEmpty(), t["MEMO"].orEmpty())
            ImportRow(
                date, if (signed < 0) -signed else signed, kind, category = "", subcategory = "", description = text,
                bankId = t["FITID"]?.takeIf { usable }?.let { "${s.account}|$it" },
                doubt = when {
                    Merchant.isTransfer(text) || kind == Kind.INCOME && Merchant.isOnlyPayment(text) || t["TRNTYPE"] == "XFER" && !Merchant.isToSomeone(text) -> Doubt.TRANSFER
                    s.isCard && kind == Kind.INCOME -> if (t["TRNTYPE"] == "PAYMENT") Doubt.TRANSFER else Doubt.REFUND
                    else -> null
                },
            )
        }
    }

    companion object {
        /** Names are cut off here, and at least one bank goes on in the memo. */
        private const val NAME_LENGTH = 32
        private val KEPT = setOf("TRNTYPE", "DTPOSTED", "TRNAMT", "FITID", "NAME", "MEMO")

        fun isOfx(text: String): Boolean = text.take(4096).let { it.contains("OFXHEADER", ignoreCase = true) || it.contains("<OFX", ignoreCase = true) }

        /** Null when there is no transaction that can be used. */
        fun read(text: String): OfxFile? {
            val statements = mutableListOf<Statement>()
            var transaction: MutableMap<String, String>? = null
            // The account that money was sent to is described with the same tags as the account of the statement.
            var isOther = false
            var at = text.indexOf('<')
            while (at >= 0) {
                val end = text.indexOf('>', at)
                if (end < 0) break
                val next = text.indexOf('<', end)
                val tag = text.substring(at + 1, end).trim().uppercase()
                when (tag) {
                    "STMTRS", "CCSTMTRS" -> { statements += Statement(isCard = tag == "CCSTMTRS"); transaction = null }
                    "STMTTRN" -> transaction = mutableMapOf<String, String>().also { statements.lastOrNull()?.transactions?.add(it) }
                    "/STMTTRN", "/BANKTRANLIST", "STMTTRNP" -> transaction = null
                    "BANKACCTTO", "CCACCTTO" -> isOther = true
                    "/BANKACCTTO", "/CCACCTTO" -> isOther = false
                    else -> {
                        val value = text.substring(end + 1, if (next < 0) text.length else next).trim()
                        val current = transaction
                        when {
                            value.isEmpty() -> Unit
                            current != null -> if (tag in KEPT && tag !in current) current[tag] = unescape(value)
                            tag == "ACCTID" && !isOther -> statements.lastOrNull()?.let { if (it.account.isEmpty()) it.account = value }
                            tag == "CURDEF" -> statements.lastOrNull()?.currency = value
                        }
                    }
                }
                at = next
            }
            return OfxFile(statements).takeIf { it.rows().isNotEmpty() }
        }

        private fun text(name: String, memo: String): String = when {
            name.isEmpty() -> memo
            memo.isEmpty() || memo == name -> name
            name.length == NAME_LENGTH -> name + memo
            else -> name + Merchant.GAP + memo
        }.take(200)

        /** The time and its zone are left out: the day is the one that the bank shows. */
        private fun date(text: String): LocalDate? {
            val digits = text.take(8).takeIf { it.length == 8 && it.all(Char::isDigit) } ?: return null
            return runCatching { LocalDate(digits.take(4).toInt(), digits.substring(4, 6).toInt(), digits.drop(6).toInt()) }.getOrNull()
                ?.takeIf { it.year in 1970..2100 }
        }

        private fun cents(text: String): Long? {
            val number = text.filter { it.isDigit() || it == '.' || it == ',' }
            val sign = number.lastIndexOfAny(charArrayOf('.', ','))
            val whole = (if (sign < 0) number else number.take(sign)).filter { it.isDigit() }
            val fraction = (if (sign < 0) "" else number.drop(sign + 1)).padEnd(3, '0')
            if (number.none { it.isDigit() } || whole.length > 12) return null
            val value = whole.ifEmpty { "0" }.toLong() * 100 + fraction.take(2).toLong() + if (fraction[2] >= '5') 1 else 0
            return if (text.trim().startsWith("-")) -value else value
        }

        private val ENTITY = Regex("&(#\\d{1,5}|[a-z]{2,4});", RegexOption.IGNORE_CASE)

        private fun unescape(text: String): String = if ('&' !in text) text else ENTITY.replace(text) { m ->
            val name = m.groupValues[1].lowercase()
            when (name) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> if (name[0] == '#') name.drop(1).toInt().toChar().toString() else m.value
            }
        }
    }
}
