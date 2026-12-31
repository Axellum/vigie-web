package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.HourWeather
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * The strong gusts after the sentence of the next 12 hours: from when to when. The place is at UTC+1 and it is 10:30 there, as in
 * Hossegor on 31/12/2026, where 45 km/h at 10:00 then 72 to 84 from 11:00 were said « vers 22 h ».
 */
class StrongGustsTest {
  private val midnight = 1_798_671_600L // 31/12/2026 at 0 h at the place
  private val now = midnight + 10 * 3600 + 30 * 60

  @Before fun french() = LangRes.french()

  @After fun back() = LangRes.french()

  /** The gusts from 10:00 on, an hour each: 20 km/h but for the hours of [strong], counted from midnight (25 = 1:00 tomorrow). */
  private fun hours(vararg strong: IntRange, until: Int = 58, gust: (Int) -> Double? = { h -> if (strong.any { h in it }) 72.0 else 20.0 }) =
    (10 until until).map { HourWeather(midnight + it * 3600L, 12.0, 0.0, 20.0, gust(it), 270.0, 3, true) }

  private fun says(fr: String, en: String, h: List<HourWeather>) {
    LangRes.french()
    assertEquals(fr, Words.strongGusts(h, now, 3600).replace('\u00A0', ' '))
    LangRes.english()
    assertEquals(en, Words.strongGusts(h, now, 3600))
  }

  @Test
  fun `no strong gust, nothing said`() {
    says("", "", hours())
    says("", "", hours { 49.9 })
    says("", "", hours { null })
    says("", "", emptyList())
    // they start more than 12 hours from now
    says("", "", hours(23..30))
  }

  @Test
  fun `one hour is said around its time`() {
    says(", rafales fortes vers 21 h", ", strong gusts around 21:00", hours(21..21))
    says(", rafales fortes vers 21 h", ", strong gusts around 21:00", hours { if (it == 21) 50.0 else 49.9 })
  }

  @Test
  fun `several hours are said from the first to the end of the last`() {
    says(", rafales fortes de 11 h à 23 h", ", strong gusts from 11:00 to 23:00", hours { if (it == 10) 45.0 else if (it in 11..22) 72.0 + it - 10 else 40.0 })
    says(", rafales fortes de 14 h à 16 h", ", strong gusts from 14:00 to 16:00", hours(14..15))
  }

  @Test
  fun `gusts under way are said until their end`() {
    says(", rafales fortes jusqu'à 15 h", ", strong gusts until 15:00", hours(10..14))
    says(", rafales fortes jusqu'à 11 h", ", strong gusts until 11:00", hours(10..10))
  }

  @Test
  fun `the end is that of the wind, not that of the 12 hours`() {
    says(", rafales fortes de 11 h à 2 h", ", strong gusts from 11:00 to 02:00", hours(11..25))
    says(", rafales fortes jusqu'à 2 h", ", strong gusts until 02:00", hours(10..25))
    says(", rafales fortes de 18 h à 0 h", ", strong gusts from 18:00 to 00:00", hours(18..23))
    // past the night, the hour alone would be taken for that of today
    says(", rafales fortes de 11 h à demain 10 h", ", strong gusts from 11:00 to tomorrow 10:00", hours(11..33))
    says(", rafales fortes jusqu'à demain 10 h", ", strong gusts until tomorrow 10:00", hours(10..33))
    says(", rafales fortes de 11 h à demain 14 h", ", strong gusts from 11:00 to tomorrow 14:00", hours(11..37))
    says(", rafales fortes jusqu'à demain 14 h", ", strong gusts until tomorrow 14:00", hours(10..37))
    // what that day's forecast really held: strong until 2/01/2027 at 19:00
    says(", rafales fortes de 11 h à après-demain 19 h", ", strong gusts from 11:00 to the day after 19:00", hours(11..66, until = 80))
  }

  @Test
  fun `read in the evening, a wind of the night needs no day`() {
    LangRes.french()
    val evening = midnight + 20 * 3600
    fun at(strong: IntRange) = Words.strongGusts(hours(strong).filter { it.timeUtc >= evening }, evening, 3600).replace('\u00A0', ' ')
    assertEquals(", rafales fortes de 2 h à 8 h", at(26..31))
    assertEquals(", rafales fortes de 22 h à demain 8 h", at(22..31))
    assertEquals(", rafales fortes jusqu'à 4 h", at(20..27))
  }

  @Test
  fun `where the data stop before the wind, no end is said`() {
    says(", rafales fortes dès 11 h", ", strong gusts from 11:00", hours(11..57))
    says(", rafales fortes dès 11 h", ", strong gusts from 11:00", hours { if (it >= 20) null else if (it >= 11) 72.0 else 20.0 })
    says(", rafales fortes", ", strong gusts", hours(10..57))
  }

  @Test
  fun `two spells with a lull are said between the first and the last`() {
    says(", rafales fortes entre 11 h et 21 h", ", strong gusts between 11:00 and 21:00", hours(11..12, 19..20))
    says(", rafales fortes entre 11 h et 15 h", ", strong gusts between 11:00 and 15:00", hours(11..11, 14..14))
    says(", rafales fortes par moments jusqu'à 21 h", ", strong gusts on and off until 21:00", hours(10..12, 19..20))
    // a second spell that starts after the 12 hours is left out
    says(", rafales fortes de 11 h à 13 h", ", strong gusts from 11:00 to 13:00", hours(11..12, 24..26))
  }

  @Test
  fun `a single hour just under is no lull`() {
    says(", rafales fortes de 11 h à 18 h", ", strong gusts from 11:00 to 18:00", hours { if (it == 14) 48.0 else if (it in 11..17) 60.0 else 20.0 })
    // nor at the end of the 12 hours
    says(", rafales fortes de 11 h à 2 h", ", strong gusts from 11:00 to 02:00", hours(11..21, 23..25))
  }
}
