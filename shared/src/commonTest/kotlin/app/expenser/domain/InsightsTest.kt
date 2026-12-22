package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InsightsTest {
    private val today = LocalDate(2026, 12, 22)
    private val groceries = Seed.idFor("groceries")
    private val restaurants = Seed.idFor("restaurants")
    private val pay = Seed.idFor("pay")
    private var n = 0

    private fun e(date: LocalDate, cents: Long, text: String = "", category: String = groceries, kind: Kind = Kind.EXPENSE, recurringId: String? = null) =
        Entry("i${n++}", cents, kind, category, text, date, recurringId = recurringId)

    private fun of(entries: List<Entry>, recurring: List<Recurring> = emptyList(), hidden: Set<String> = emptySet(), on: LocalDate = today) =
        Insights.of(entries, recurring, Seed.categories, on, hidden)

    /** Months back from December 2026. */
    private fun day(monthsBack: Int, day: Int) = MonthKey(2026, 12).plus(-monthsBack).let { LocalDate(it.year, it.month, day) }

    /** Ten purchases of [cents] a month at changing shops, for [months] full months and this one up to today. */
    private fun everyday(months: Int, cents: Long = 20_00) =
        (0..months).flatMap { m -> (1..28 step 3).map { day(m, it) }.filter { it <= today }.map { e(it, cents) } }

    private inline fun <reified T : Insight> List<Insight>.one(): T? = filterIsInstance<T>().singleOrNull()

    @Test fun nothingIsSaidWithoutEnoughHistory() {
        assertTrue(of(emptyList()).isEmpty())
        assertTrue(of(everyday(0)).isEmpty())
        assertTrue(of(everyday(2)).isEmpty())
    }

    @Test fun entriesDatedLaterDoNotCount() {
        val list = everyday(4)
        assertEquals(of(list), of(list + e(LocalDate(2026, 12, 30), 900_00)))
    }

    @Test fun theSameDaysOfEarlierMonths() {
        // 1, 4, 7, 10, 13, 16, 19 and 22: eight days.
        val same = of(everyday(4) + e(day(0, 2), 40_00)).one<Insight.SameDays>()!!
        assertEquals(200_00, same.cents)
        assertEquals(160_00L, same.usualCents)
        assertEquals(9, same.entries.size)
        assertNull(of(everyday(4), on = day(0, 5)).one<Insight.SameDays>())
    }

    @Test fun theLastDayOfAShortMonthIsComparedWithWholeMonths() {
        val list = (1..5).flatMap { m -> listOf(e(LocalDate(2026, m, 1), 10_00), e(LocalDate(2026, m, 28), 10_00)) } +
            listOf(e(LocalDate(2026, 1, 31), 70_00), e(LocalDate(2026, 3, 31), 70_00), e(LocalDate(2026, 5, 31), 70_00)) + e(LocalDate(2026, 6, 3), 5_00) + e(LocalDate(2026, 6, 27), 5_00)
        // January, March and May have a 31st.
        assertEquals(90_00, of(list, on = LocalDate(2026, 6, 30)).one<Insight.SameDays>()!!.usualCents)
        assertEquals(20_00, of(list, on = LocalDate(2026, 6, 29)).one<Insight.SameDays>()!!.usualCents)
    }

    @Test fun aCategoryOutsideItsRangeIsNamed() {
        val quiet = (2..6).flatMap { m -> (1..4).map { e(day(m, it * 5), 30_00, category = restaurants) } }
        val busy = (1..9).map { e(day(1, it * 2), 30_00, category = restaurants) }
        val found = of(everyday(6) + quiet + busy).one<Insight.CategoryMonth>()!!
        assertEquals(restaurants, found.categoryId)
        assertTrue(found.isHighest)
        assertEquals(listOf(270_00L, 120_00L), listOf(found.cents, found.usualCents))
        assertEquals(listOf(9, 6), listOf(found.entries.size, found.months))

        val none = of(everyday(6) + quiet).one<Insight.CategoryMonth>()!!
        assertFalse(none.isHighest)
        assertEquals(0, none.cents)
        // 5 % more is not worth a line.
        assertNull(of(everyday(6) + quiet + (1..4).map { e(day(1, it * 5), 31_50, category = restaurants) }).one<Insight.CategoryMonth>())
    }

    @Test fun aRegularPaymentIsOfferedAsRecurring() {
        val music = (0..3).map { e(day(it, 12), 11_99, "SPOTIFY P1A2B3C4D5") }
        val found = of(music).one<Insight.Regular>()!!
        assertEquals(RecurrenceRule(RecurrenceRule.Frequency.MONTHLY, 1), found.rule)
        assertEquals(11_99, found.cents)
        assertEquals(LocalDate(2027, 1, 12), found.next)
        assertEquals(4, found.entries.size)

        assertNull(of(music, hidden = setOf(found.key)).one<Insight.Regular>())
        val declared = Recurring("r", 11_99, Kind.EXPENSE, groceries, "Spotify", found.rule, day(3, 12))
        assertNull(of(music, listOf(declared)).one<Insight.Regular>())
        // Stopped in September.
        assertNull(of(music.map { it.copy(date = it.date.minusMonths(3)) }).one<Insight.Regular>())
        // Different amounts each time are visits, not a subscription.
        assertNull(of(music.mapIndexed { i, it -> it.copy(amountCents = 10_00L + i * 370) }).one<Insight.Regular>())
        // Neither are irregular dates.
        assertNull(of(listOf(2, 9, 30, 41).map { e(LocalDate(2026, 11, 1).plusDays(it), 11_99, "Spotify") }).one<Insight.Regular>())
    }

    @Test fun aSubscriptionIsFoundAmongOtherPurchasesAtTheSameShop() {
        val list = (0..3).map { e(day(it, 5), 9_99, "Amazon") } + listOf(3, 9, 17, 18).map { e(day(1, it), 20_00L + it, "Amazon") }
        assertEquals(9_99, of(list).one<Insight.Regular>()!!.cents)
    }

    @Test fun aNewPriceIsNoticedOnce() {
        val old = (1..5).map { e(day(it, 15), 16_99, "Netflix", recurringId = "r") }
        val found = of(old + e(day(0, 15), 18_99, "Netflix", recurringId = "r")).one<Insight.PriceChange>()!!
        assertEquals(listOf(16_99L, 18_99L, 24_00L), listOf(found.beforeCents, found.afterCents, found.perYearCents))
        // Months later it is not news any more.
        assertNull(of(old.map { if (it.date < day(3, 1)) it.copy(amountCents = 14_99) else it }).one<Insight.PriceChange>())
        // Two cents are no price change.
        assertNull(of(old + e(day(0, 15), 17_01, "Netflix", recurringId = "r")).one<Insight.PriceChange>())
    }

    @Test fun lastYearsLargeBillComesBackInTime() {
        val insurance = e(LocalDate(2026, 1, 20), 1_140_00, "Car insurance")
        val list = everyday(12) + insurance
        assertEquals(listOf(insurance), of(list).one<Insight.YearlyBill>()!!.entries)
        // Paid already this time, or a shop that is visited all the time.
        assertNull(of(list + e(LocalDate(2026, 12, 18), 1_180_00, "Car insurance")).one<Insight.YearlyBill>())
        assertNull(of(list + e(LocalDate(2026, 4, 20), 1_140_00, "Car insurance")).one<Insight.YearlyBill>())
        assertNull(of(list + (3..6).map { e(day(it, 9), 80_00, "Car insurance") }).one<Insight.YearlyBill>())
    }

    @Test fun whatIsLeftNeedsIncomeInEveryMonth() {
        val income = (1..3).map { e(day(it, 15), 400_00, category = pay, kind = Kind.INCOME) }
        val left = of(everyday(3) + income).one<Insight.LeftOver>()!!
        assertEquals(listOf(600_00L, 1_200_00L), listOf(left.cents, left.incomeCents))
        assertEquals(3, left.months)
        assertNull(of(everyday(3) + income.drop(1)).one<Insight.LeftOver>())
    }

    @Test fun recurringCostsStandNextToTheRest() {
        val rent = Recurring("r", 1_500_00, Kind.EXPENSE, Seed.idFor("housing"), "Rent", RecurrenceRule(RecurrenceRule.Frequency.MONTHLY, 1), day(5, 1))
        val paid = (0..5).map { e(day(it, 1), 1_500_00, "Rent", Seed.idFor("housing"), recurringId = "r") }
        val found = of(everyday(5) + paid, listOf(rent)).one<Insight.FixedPart>()!!
        assertEquals(listOf(1_500_00L, 200_00L), listOf(found.fixedCents, found.variableCents))
        assertEquals(1, found.entries.size)
    }

    @Test fun smallPurchasesAddUp() {
        val found = of(everyday(3, 4_50)).one<Insight.SmallPurchases>()!!
        assertEquals(45_00, found.cents)
        assertEquals(10, found.entries.size)
        assertNull(of(everyday(3)).one<Insight.SmallPurchases>())
    }

    @Test fun aYearBeforeNeedsBothYears() {
        val found = of(everyday(15)).one<Insight.YearBefore>()!!
        assertEquals(listOf(600_00L, 600_00L), listOf(found.cents, found.beforeCents))
        assertNull(of(everyday(14)).one<Insight.YearBefore>())
    }

    @Test fun monthsThatOnlyTheAppFilledInAreNotFull() {
        val rent = Recurring("r", 1_500_00, Kind.EXPENSE, Seed.idFor("housing"), "Rent", RecurrenceRule(RecurrenceRule.Frequency.MONTHLY, 1), day(11, 1))
        val paid = (0..11).map { e(day(it, 1), 1_500_00, "Rent", Seed.idFor("housing"), recurringId = "r") }
        assertTrue(of(paid + e(day(0, 10), 5_00), listOf(rent)).isEmpty())
    }

    @Test fun aStatementThatEndsInTheMiddleOfAMonthSaysNothingAboutThatMonth() {
        val list = (2..6).flatMap { m -> (1..28 step 3).map { e(day(m, it), 20_00) } } + (1..16 step 3).map { e(day(1, it), 20_00) }
        assertTrue(of(list, on = LocalDate(2026, 12, 3)).none { it is Insight.CategoryMonth })
        // Nor can this month be compared when nothing was recorded lately.
        assertNull(of(everyday(4).filter { it.date <= day(0, 10) }).one<Insight.SameDays>())
    }

    @Test fun oneStrayEntryLongAgoChangesNothing() {
        val list = everyday(4)
        assertEquals(of(list).map { it::class }, of(list + e(LocalDate(2023, 1, 15), 5_00)).map { it::class })
    }

    @Test fun aCategoryWithoutSpendingInMostMonthsHasNoUsualAmount() {
        val power = Seed.idFor("utilities")
        val list = everyday(7) + listOf(7, 5, 3).map { e(day(it, 10), 200_00, "Hydro", power) } + e(day(1, 10), 205_00, "Hydro", power)
        assertTrue(of(list).none { it is Insight.CategoryMonth })
    }

    @Test fun otherPurchasesAtTheShopOfARecurringEntryStillCount() {
        val rule = Recurring("r", 9_99, Kind.EXPENSE, groceries, "Amazon", RecurrenceRule(RecurrenceRule.Frequency.MONTHLY, 1), day(4, 5))
        val list = everyday(4) + (0..4).map { e(day(it, 5), 9_99, "Amazon", recurringId = "r") } + e(day(0, 20), 600_00, "Amazon")
        assertEquals(160_00 + 600_00, of(list, listOf(rule)).one<Insight.SameDays>()!!.cents)
    }

    @Test fun aSuggestionSavedUnderAnotherNameIsNotOfferedAgain() {
        val music = (0..3).map { e(day(it, 12), 11_99, "Spotify") }
        val rule = Recurring("r", 11_99, Kind.EXPENSE, groceries, "Music", RecurrenceRule(RecurrenceRule.Frequency.MONTHLY, 1), LocalDate(2027, 1, 12))
        assertNull(of(music, listOf(rule)).one<Insight.Regular>())
        assertEquals(160_00, of(everyday(4) + music, listOf(rule)).one<Insight.SameDays>()!!.cents)
    }

    @Test fun paymentsOnTheLastDayStayThere() {
        val rent = listOf(LocalDate(2026, 11, 30), LocalDate(2026, 12, 31), LocalDate(2027, 1, 31), LocalDate(2027, 2, 28)).map { e(it, 900_00, "Rent") }
        assertEquals(LocalDate(2027, 3, 31), of(rent, on = LocalDate(2027, 3, 5)).one<Insight.Regular>()!!.next)
    }

    @Test fun everyFourWeeksIsNotMonthly() {
        val gym = (0..3).map { e(LocalDate(2026, 9, 4).plusDays(it * 28), 30_00, "Gym") }
        val found = of(gym).one<Insight.Regular>()!!
        assertEquals(RecurrenceRule(RecurrenceRule.Frequency.WEEKLY, 4), found.rule)
        assertEquals(LocalDate(2026, 12, 25), found.next)
    }

    @Test fun aLongSubscriptionKeepsItsFirstMonth() {
        val music = (0..47).map { e(day(it, 12), 11_99, "Spotify") }
        assertEquals(LocalDate(2023, 1, 12), of(music).one<Insight.Regular>()!!.since)
    }

    @Test fun twoVisitsAYearApartAreNoYearlyPayment() {
        val visits = listOf(e(LocalDate(2025, 12, 5), 80_00, "Canadian Tire"), e(LocalDate(2026, 12, 6), 95_00, "Canadian Tire"))
        assertTrue(of(visits).isEmpty())
    }

    @Test fun eachShopIsNamedOnce() {
        val list = (1..3).map { e(day(it, 10), 20_00, "Disney Plus") } + e(day(0, 10), 23_00, "Disney Plus")
        assertTrue(of(list).single() is Insight.PriceChange)
        // The user said that these are no regular payments.
        assertTrue(of(list, hidden = setOf(Merchant.key("Disney Plus"))).isEmpty())
    }

    @Test fun shopsAreGroupedHoweverTheyAreWritten() {
        val list = listOf(e(today, 10_00, "METRO #1234 MONTREAL QC"), e(today, 20_00, "Metro"), e(today, 25_00, "Costco"), e(today, 90_00, "Groceries"))
        val shops = Insights.topShops(list, { if (it == groceries) "Groceries" else "" })
        assertEquals(listOf(30_00L, 25_00L), shops.map { it.cents })
        // Most of the entries do not say where.
        assertTrue(Insights.topShops(list + List(3) { e(today, 5_00) }, { "" }).isEmpty())
    }

    private fun LocalDate.minusMonths(months: Int) = MonthKey.of(this).plus(-months).let { LocalDate(it.year, it.month, day) }
    private fun LocalDate.plusDays(days: Int) = LocalDate.fromEpochDays(toEpochDays() + days)
}
