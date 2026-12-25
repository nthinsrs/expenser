package app.expenser.domain

import kotlin.math.abs

/**
 * Money helpers. All amounts are integer cents; there is no floating point anywhere in the money path.
 */
object Money {
    private const val NBSP = ' '
    private const val NNBSP = ' '
    const val MINUS = '−'

    /**
     * Formats cents for display. French uses "1 234,56 $", everything else "$1,234.56".
     * Negative values get a true minus sign.
     */
    fun format(cents: Long, language: String = "en", symbol: String = "$"): String {
        val negative = cents < 0
        val absCents = abs(cents)
        val units = absCents / 100
        val fraction = (absCents % 100).toString().padStart(2, '0')
        val french = language.lowercase().startsWith("fr")
        val grouped = group(units.toString(), if (french) NNBSP else ',')
        val body = if (french) "$grouped,$fraction$NBSP$symbol" else "$symbol$grouped.$fraction"
        return if (negative) "$MINUS$body" else body
    }

    /** Formats without symbol and without decimals when they are zero, e.g. "1 234" or "1,234.50". */
    fun formatCompact(cents: Long, language: String = "en", symbol: String = "$"): String {
        if (cents % 100 != 0L) return format(cents, language, symbol)
        val french = language.lowercase().startsWith("fr")
        val units = abs(cents) / 100
        val grouped = group(units.toString(), if (french) NNBSP else ',')
        val body = if (french) "$grouped$NBSP$symbol" else "$symbol$grouped"
        return if (cents < 0) "$MINUS$body" else body
    }

    private fun group(digits: String, separator: Char): String {
        val sb = StringBuilder()
        digits.forEachIndexed { i, c ->
            if (i > 0 && (digits.length - i) % 3 == 0) sb.append(separator)
            sb.append(c)
        }
        return sb.toString()
    }

    /**
     * Parses a plain decimal amount ("12", "12.5", "12,50") into cents. At most two decimals.
     * Returns null for anything else.
     */
    fun parseCents(text: String): Long? {
        val t = text.trim().replace(',', '.')
        if (t.isEmpty() || t == ".") return null
        if (!t.all { it.isDigit() || it == '.' } || t.count { it == '.' } > 1) return null
        val parts = t.split('.')
        val whole = parts[0].ifEmpty { "0" }
        val frac = parts.getOrNull(1) ?: ""
        if (frac.length > 2 || whole.length > 13) return null
        return whole.toLong() * 100 + frac.padEnd(2, '0').ifEmpty { "00" }.toLong()
    }

    /** More than can be typed as one amount. Without a limit, the keypad could multiply its way to a sum that no longer adds up. */
    const val MAX_CENTS = 1_000_000_000_000_000L

    /** Integer division rounded half away from zero. */
    fun divRound(numerator: Long, denominator: Long): Long {
        require(denominator != 0L)
        val q = numerator / denominator
        val r = numerator % denominator
        if (r == 0L) return q
        val roundUp = abs(r) * 2 >= abs(denominator)
        if (!roundUp) return q
        return if ((numerator < 0) xor (denominator < 0)) q - 1 else q + 1
    }

    /** Whole percent of [part] in [total], rounded; 0 when total is 0. */
    fun percent(part: Long, total: Long): Int =
        if (total <= 0L) 0 else divRound(part * 100, total).toInt()
}

private val THOUSANDS = Regex(",(?=\\d{3}(\\D|$))")

/**
 * Finds the amounts that [query] stands for: "12.5" and "12,50" just that one, "12" all from 12.00 to 12.99. None when it is no amount.
 * It can also be written like on screen or on a statement: "$1,250.00", "1 250,00 $", "+$1,250.00", "1250.00-".
 */
fun Money.matcher(query: String): (Long) -> Boolean {
    val typed = query.filterNot { it == '$' || it.isWhitespace() }.trim('+', '-', MINUS).replace(THOUSANDS, "")
    val parsed = parseCents(typed) ?: return { false }
    val whole = '.' !in typed && ',' !in typed
    return { cents -> parsed == cents || (whole && parsed / 100 == cents / 100) }
}
