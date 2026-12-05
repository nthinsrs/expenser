package app.expenser.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MoneyTest {
    @Test fun formatsEnglish() {
        assertEquals("$0.00", Money.format(0))
        assertEquals("$0.05", Money.format(5))
        assertEquals("$12.50", Money.format(1250))
        assertEquals("$1,234,567.89", Money.format(123456789))
        assertEquals("−$3.00", Money.format(-300))
    }

    @Test fun formatsFrench() {
        assertEquals("1 234,56 $", Money.format(123456, "fr"))
        assertEquals("0,99 $", Money.format(99, "fr-CA"))
        assertEquals("−12,00 $", Money.format(-1200, "fr"))
    }

    @Test fun compactDropsZeroCents() {
        assertEquals("$1,200", Money.formatCompact(120000))
        assertEquals("$1,200.50", Money.formatCompact(120050))
    }

    @Test fun parsesCents() {
        assertEquals(1200L, Money.parseCents("12"))
        assertEquals(1250L, Money.parseCents("12.5"))
        assertEquals(1205L, Money.parseCents("12,05"))
        assertEquals(50L, Money.parseCents(".5"))
        assertNull(Money.parseCents("12.345"))
        assertNull(Money.parseCents("1.2.3"))
        assertNull(Money.parseCents(""))
        assertNull(Money.parseCents("abc"))
    }

    @Test fun roundsHalfAwayFromZero() {
        assertEquals(1L, Money.divRound(1, 2))
        assertEquals(0L, Money.divRound(1, 3))
        assertEquals(1L, Money.divRound(2, 3))
        assertEquals(-1L, Money.divRound(-1, 2))
        assertEquals(333L, Money.divRound(1000, 3))
    }

    @Test fun percentOfTotal() {
        assertEquals(0, Money.percent(10, 0))
        assertEquals(33, Money.percent(1, 3))
        assertEquals(67, Money.percent(2, 3))
        assertEquals(100, Money.percent(5, 5))
    }
}

class CalculatorTest {
    @Test fun plainNumbers() {
        assertEquals(1250L, Calculator.evaluate("12.5"))
        assertEquals(7L, Calculator.evaluate("0.07"))
    }

    @Test fun addAndSubtract() {
        assertEquals(1575L, Calculator.evaluate("12.50+3.25"))
        assertEquals(925L, Calculator.evaluate("12.50−3.25"))
        assertEquals(-100L, Calculator.evaluate("1−2"))
    }

    @Test fun precedence() {
        // 10 + 2 × 3 = 16, not 36
        assertEquals(1600L, Calculator.evaluate("10+2×3"))
        assertEquals(400L, Calculator.evaluate("10−12÷2"))
    }

    @Test fun multiplyAndDivideRoundToCents() {
        assertEquals(333L, Calculator.evaluate("10÷3"))
        assertEquals(667L, Calculator.evaluate("20÷3"))
        assertEquals(375L, Calculator.evaluate("2.50×1.5"))
        assertEquals(3L, Calculator.evaluate("0.05×0.5"))
    }

    @Test fun invalidExpressions() {
        assertNull(Calculator.evaluate(""))
        assertNull(Calculator.evaluate("12+"))
        assertNull(Calculator.evaluate("5÷0"))
    }

    @Test fun keypadRules() {
        var e = ""
        for (k in "12.345") e = Keypad.press(e, k)
        assertEquals("12.34", e)
        e = Keypad.press(e, '+')
        e = Keypad.press(e, '×') // replaces the operator
        assertEquals("12.34×", e)
        e = Keypad.press(e, '.')
        assertEquals("12.34×0.", e)
        assertEquals("", Keypad.press("", '+'))
        assertEquals("5", Keypad.press("0", '5'))
        assertEquals("12.3", Keypad.backspace("12.34"))
    }

    @Test fun centsRoundTripThroughKeypad() {
        assertEquals("12", Keypad.fromCents(1200))
        assertEquals("12.5", Keypad.fromCents(1250))
        assertEquals("12.05", Keypad.fromCents(1205))
        listOf(1L, 99L, 1200L, 123456L).forEach { assertEquals(it, Calculator.evaluate(Keypad.fromCents(it))) }
    }
}
