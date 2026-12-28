package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.AppSettings
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.TempUnit
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.Units
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** « 6° de moins qu’hier » on the Accueil: the rule of the site (`src/lib/yesterdayLine.svelte.ts`), the words of « Analyse ». */
class YesterdayLineTest {
  private val now = 1_798_364_040L // 27/12/2026, 10:34 in Paris
  private val until = 1_798_398_000L // the same day, 20:00

  @After fun units() = Units.follow(AppSettings.DEFAULT)

  private fun point(today: Double, yesterday: Double, notable: Boolean): PointNow {
    fun hours(c: Double) = List(24) { c }.joinToString(",", "[", "]")
    return VigieParser.point(
      """{"server_utc":$now,"utc_offset_s":3600,"compared_with_yesterday":{"until_utc":$until,"today_max_c":$today,"yesterday_max_c":$yesterday,
      "difference_c":${today - yesterday},"notable":$notable,"today_hours_c":${hours(today)},"yesterday_hours_c":${hours(yesterday)}}}"""
    )
  }

  @Test
  fun `a difference worth a mention is said, warmer or cooler`() {
    assertEquals("6° de moins qu’hier", HomeBoard.yesterdayLine(point(8.0, 14.0, true), now))
    assertEquals("5° de plus qu’hier", HomeBoard.yesterdayLine(point(15.0, 10.0, true), now))
  }

  @Test
  fun `the line follows the language and the unit`() {
    Units.follow(AppSettings(temp = TempUnit.F))
    LangRes.english()
    try {
      assertEquals("11° cooler than yesterday", HomeBoard.yesterdayLine(point(8.0, 14.0, true), now))
    } finally {
      LangRes.french()
    }
  }

  @Test
  fun `nothing is said of a small difference, without yesterday, nor from 20 h on`() {
    assertNull(HomeBoard.yesterdayLine(point(12.0, 14.0, false), now))
    assertNull(HomeBoard.yesterdayLine(VigieParser.point("""{"server_utc":$now,"utc_offset_s":3600}"""), now))
    val p = point(8.0, 14.0, true)
    assertEquals("6° de moins qu’hier", HomeBoard.yesterdayLine(p, until - 1))
    assertNull(HomeBoard.yesterdayLine(p, until))
    // An answer kept overnight speaks of the day before.
    assertNull(HomeBoard.yesterdayLine(p, until + 12 * 3600))
  }
}
