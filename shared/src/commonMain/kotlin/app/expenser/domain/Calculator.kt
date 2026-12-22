package app.expenser.domain

/**
 * A small keypad calculator working in cents. Supports + − × ÷ with the usual precedence
 * (× and ÷ before + and −). Each operand has at most two decimals. Results are rounded half
 * away from zero to the cent after every × and ÷.
 */
object Calculator {
    const val PLUS = '+'
    const val MINUS = '−'
    const val TIMES = '×'
    const val DIVIDE = '÷'
    val operators = setOf(PLUS, MINUS, TIMES, DIVIDE)

    /** Evaluates an expression like "12.50+3×2". Returns null when incomplete or invalid. */
    fun evaluate(expression: String): Long? {
        if (expression.isEmpty()) return null
        val numbers = mutableListOf<Long>()
        val ops = mutableListOf<Char>()
        val current = StringBuilder()
        for (c in expression) {
            if (c in operators || c == '-' || c == '*' || c == '/' || c == 'x') {
                numbers += Money.parseCents(current.toString()) ?: return null
                ops += normalize(c)
                current.clear()
            } else {
                current.append(c)
            }
        }
        numbers += Money.parseCents(current.toString()) ?: return null

        // First pass: × and ÷
        val terms = mutableListOf(numbers[0])
        val addOps = mutableListOf<Char>()
        for (i in ops.indices) {
            val rhs = numbers[i + 1]
            when (ops[i]) {
                TIMES -> terms[terms.lastIndex] = Money.divRound(terms.last() * rhs, 100)
                DIVIDE -> {
                    if (rhs == 0L) return null
                    terms[terms.lastIndex] = Money.divRound(terms.last() * 100, rhs)
                }
                else -> {
                    addOps += ops[i]
                    terms += rhs
                }
            }
        }
        // Second pass: + and −
        var result = terms[0]
        for (i in addOps.indices) {
            result = if (addOps[i] == PLUS) result + terms[i + 1] else result - terms[i + 1]
        }
        return result
    }

    fun hasOperator(expression: String): Boolean = expression.any { it in operators }

    private fun normalize(c: Char): Char = when (c) {
        '-' -> MINUS
        '*', 'x' -> TIMES
        '/' -> DIVIDE
        else -> c
    }
}

/** Keypad input rules: keeps the expression well-formed while typing. */
object Keypad {
    fun press(expression: String, key: Char): String {
        val last = expression.lastOrNull()
        return when {
            key.isDigit() -> {
                val operand = currentOperand(expression)
                val decimals = operand.substringAfter('.', "")
                when {
                    operand.contains('.') && decimals.length >= 2 -> expression
                    operand == "0" -> expression.dropLast(1) + key
                    operand.replace(".", "").length >= 9 -> expression
                    else -> expression + key
                }
            }
            key == '.' || key == ',' -> {
                val operand = currentOperand(expression)
                when {
                    operand.contains('.') -> expression
                    operand.isEmpty() -> expression + "0."
                    else -> "$expression."
                }
            }
            key in Calculator.operators -> when {
                expression.isEmpty() -> expression
                last in Calculator.operators -> expression.dropLast(1) + key
                last == '.' -> expression.dropLast(1) + key
                else -> expression + key
            }
            else -> expression
        }
    }

    fun backspace(expression: String): String = expression.dropLast(1)

    /** The keypad key for a character typed on a real keyboard, or null when there is none. */
    fun keyFor(typed: Char): Char? = when (typed) {
        in '0'..'9', '.' -> typed
        ',' -> '.'
        '+' -> Calculator.PLUS
        '-' -> Calculator.MINUS
        '*' -> Calculator.TIMES
        '/' -> Calculator.DIVIDE
        else -> null
    }

    private fun currentOperand(expression: String): String =
        expression.takeLastWhile { it !in Calculator.operators }

    /** Turns stored cents back into an editable expression, e.g. 1250 -> "12.5". */
    fun fromCents(cents: Long): String {
        val units = cents / 100
        val frac = cents % 100
        return when {
            frac == 0L -> units.toString()
            frac % 10 == 0L -> "$units.${frac / 10}"
            else -> "$units.${frac.toString().padStart(2, '0')}"
        }
    }
}
