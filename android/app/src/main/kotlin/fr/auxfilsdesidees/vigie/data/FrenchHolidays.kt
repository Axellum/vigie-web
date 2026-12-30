package fr.auxfilsdesidees.vigie.data

import java.time.LocalDate
import java.time.MonthDay

/** The French public holidays, worked out as the site does (`src/lib/server/frHolidays.ts`): a schedule may skip them. */
object FrenchHolidays {
  private val FIXED = setOf(MonthDay.of(1, 1), MonthDay.of(5, 1), MonthDay.of(5, 8), MonthDay.of(7, 14), MonthDay.of(8, 15), MonthDay.of(11, 1), MonthDay.of(11, 11), MonthDay.of(12, 25))

  /** Easter Monday, Ascension and Whit Monday, in days after Easter Sunday. */
  private val AFTER_EASTER = listOf(1L, 39L, 50L)

  operator fun contains(day: LocalDate): Boolean = MonthDay.from(day) in FIXED || AFTER_EASTER.any { easter(day.year).plusDays(it) == day }

  /** Easter Sunday of [year] (Meeus/Jones/Butcher). */
  private fun easter(year: Int): LocalDate {
    val a = year % 19
    val b = year / 100
    val c = year % 100
    val g = (b - (b + 8) / 25 + 1) / 3
    val h = (19 * a + b - b / 4 - g + 15) % 30
    val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
    val m = (a + 11 * h + 22 * l) / 451
    val n = h + l - 7 * m + 114
    return LocalDate.of(year, n / 31, n % 31 + 1)
  }
}
