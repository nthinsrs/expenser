package app.expenser.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class EntryLabelTest {
    @Test fun withoutDescriptionTheCategoryIsNamedOnce() {
        assertEquals(EntryLabel("Groceries", null), EntryLabel.of("", "Groceries", null))
        assertEquals(EntryLabel("Fuel", "Transport"), EntryLabel.of(" ", "Fuel", "Transport"))
    }

    @Test fun aDescriptionThatRepeatsTheCategoryIsNotShownTwice() {
        assertEquals(EntryLabel("Groceries", null), EntryLabel.of("groceries ", "Groceries", null))
    }

    @Test fun withDescriptionTheCategoryPathIsTheSecondLine() {
        assertEquals(EntryLabel("Rent", "Housing"), EntryLabel.of("Rent", "Housing", null))
        assertEquals(EntryLabel("Shell", "Transport › Fuel"), EntryLabel.of("Shell", "Fuel", "Transport"))
        assertEquals(EntryLabel("Old", null), EntryLabel.of("Old", null, null))
    }
}
