package com.healthify.app.food

import com.healthify.app.data.db.MealEntryEntity
import com.healthify.app.nutrition.Portion
import com.healthify.app.ui.calendar.CalendarMath
import com.healthify.app.ui.food.sameAsLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

class FoodSearchTest {

    private fun meal(name: String) = MealEntryEntity(date = "2026-11-01", mealType = "lunch", name = name, quality = "well")
    private val meals = listOf(meal("Greek yogurt"), meal("Oatmeal with berries"), meal("Lentil soup"))

    @Test fun everyWordHasToMatch() {
        assertEquals(listOf("Greek yogurt"), FoodSearch.matching(meals, "yog gre").map { it.name })
        assertEquals(listOf("Oatmeal with berries"), FoodSearch.matching(meals, " BERRIES ").map { it.name })
        assertTrue(FoodSearch.matching(meals, "greek soup").isEmpty())
    }

    @Test fun aShortQueryShowsEverything() {
        assertEquals(meals, FoodSearch.matching(meals, ""))
        assertEquals(meals, FoodSearch.matching(meals, "o"))
    }

    @Test fun typedDigitsAreABarcode() {
        assertEquals("3017620422003", FoodSearch.barcode("3017620422003"))
        assertEquals("3017620422003", FoodSearch.barcode(" 3 017620 422003"))
        assertNull(FoodSearch.barcode("1234567"))
        assertNull(FoodSearch.barcode("7up 12345678"))
        assertNull(FoodSearch.barcode("123456789012345"))
    }

    @Test fun customFoodKeepsOnlyPossibleNumbers() {
        val f = CustomFood.of("  Soup ", "72,5", "4.2", "", "x")
        assertEquals("Soup", f.name)
        assertEquals(72.5f, f.kcal100!!, 0.001f)
        assertEquals(4.2f, f.protein100!!, 0.001f)
        assertNull(f.carbs100)
        assertNull(f.fat100)
        assertNull(CustomFood.of("Soup", "901", "101", "", "").kcal100)
        assertNull(CustomFood.of("Soup", "901", "101", "", "").protein100)
    }

    @Test fun amountsReopenInServingsWhenTheyAreRound() {
        assertTrue(Portion.isRoundServings(150f, 150f))
        assertTrue(Portion.isRoundServings(225f, 150f))
        assertTrue(Portion.isRoundServings(37.5f, 150f))
        assertFalse(Portion.isRoundServings(200f, 150f))
        assertFalse(Portion.isRoundServings(5f, 150f))
        assertFalse(Portion.isRoundServings(100f, 0f))
    }

    @Test fun sameAsNamesTheDayItCopies() {
        assertEquals("Same as the day before", sameAsLabel("2026-11-03", "2026-11-04"))
        assertEquals("Same as Monday", sameAsLabel("2026-11-02", "2026-11-04"))
        assertEquals("Same as Oct 25", sameAsLabel("2026-10-25", "2026-11-04"))
    }
}

class CalendarMathTest {

    @Test fun cellsStartUnderTheRightWeekday() {
        // December 2026 starts on a Tuesday.
        val monday = CalendarMath.cells(YearMonth.of(2026, 12), DayOfWeek.MONDAY)
        assertEquals(1, monday.indexOfFirst { it != null })
        val sunday = CalendarMath.cells(YearMonth.of(2026, 12), DayOfWeek.SUNDAY)
        assertEquals(2, sunday.indexOfFirst { it != null })
        val saturday = CalendarMath.cells(YearMonth.of(2026, 12), DayOfWeek.SATURDAY)
        assertEquals(3, saturday.indexOfFirst { it != null })
    }

    @Test fun everyMonthIsWholeWeeksWithAllItsDays() {
        for (first in listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY, DayOfWeek.SATURDAY)) {
            var m = YearMonth.of(2024, 1)
            repeat(40) {
                val cells = CalendarMath.cells(m, first)
                assertEquals(0, cells.size % 7)
                assertEquals(m.lengthOfMonth(), cells.count { it != null })
                cells.forEachIndexed { i, d -> if (d != null) assertEquals(first.plus((i % 7).toLong()), d.dayOfWeek) }
                m = m.plusMonths(1)
            }
        }
    }

    @Test fun februaryThatFitsFourWeeksHasNoPadding() {
        // February 2027 starts on a Monday and has 28 days.
        val cells = CalendarMath.cells(YearMonth.of(2027, 2), DayOfWeek.MONDAY)
        assertEquals(28, cells.size)
        assertEquals(LocalDate.of(2027, 2, 1), cells.first())
    }
}
