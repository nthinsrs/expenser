package app.expenser.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeypadTest {
    private fun type(text: String) = text.fold("") { expression, typed -> Keypad.keyFor(typed)?.let { Keypad.press(expression, it) } ?: expression }

    @Test fun aRealKeyboardWritesTheSameExpressionAsTheKeypad() {
        assertEquals(1250, Calculator.evaluate(type("12.50")))
        assertEquals(1250, Calculator.evaluate(type("12,50")))
        assertEquals(2700, Calculator.evaluate(type("12*2+3")))
        assertEquals(400, Calculator.evaluate(type("10/2-1")))
    }

    @Test fun otherKeysDoNothing() {
        assertNull(Keypad.keyFor('a'))
        assertNull(Keypad.keyFor('='))
        assertEquals("12", type("1 a2$"))
    }
}
