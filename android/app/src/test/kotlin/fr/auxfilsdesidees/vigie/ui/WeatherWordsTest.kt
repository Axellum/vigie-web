package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.ui.board.DetailsBoard
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaScene
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** One weather code has one name in the app, on the home page as on the Sea page, and a code that is not known has none. */
class WeatherWordsTest {
  private val now = 1_797_790_711L // 20/12/2026 at 18 h 18 UTC, when the beach was read
  private val codes = listOf(0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 99)

  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val beach: Beach =
    BeachParser.beach(BeachParser.keep(fixture("beach_corsaires_surf_72h.json"), fixture("beach_corsaires_activities_72h.json"), fixture("beach_corsaires_point_72h.json"), null, now)!!)!!

  @Before fun french() = LangRes.french()

  @After fun frenchAgain() = LangRes.french()

  private fun point(code: Int?, hours: List<HourWeather> = emptyList()) =
    PointNow(now, 0, null, null, 12.0, 11.0, 10.0, 20.0, 270.0, 0.0, code, emptyList(), hours)

  /** The first words of the Sea page now, null when its first line starts with the air. */
  private fun sea(code: Int?): String? =
    SeaScene.words(beach.copy(weather = beach.weather!!.copy(weatherCode = code)), now, false)[0].first().takeIf { it.tempC == null }?.text

  @Test
  fun `the home page and the Sea page give a code the same name, in both languages`() {
    for (english in listOf(false, true)) {
      if (english) LangRes.english() else LangRes.french()
      for (code in codes) {
        assertNotNull("$code", Words.weather(code))
        assertEquals("$code", Words.weather(code), HomeBoard.now(point(code), now).label)
        assertEquals("$code", Words.weather(code), sea(code))
      }
    }
  }

  @Test
  fun `the fog that freezes and the storm with hail are named, as on the site and on the card`() {
    assertEquals(listOf("Brouillard givrant", "Orage avec grêle", "Orage avec grêle"), listOf(48, 96, 99).map(::sea))
    LangRes.english()
    assertEquals(listOf("Freezing fog", "Thunderstorm with hail", "Thunderstorm with hail"), listOf(48, 96, 99).map(::sea))
  }

  @Test
  fun `a code that is not in the table is not guessed`() {
    for (english in listOf(false, true)) {
      if (english) LangRes.english() else LangRes.french()
      for (code in listOf(42, 60, 120)) {
        assertNull(Words.weather(code))
        assertNull(HomeBoard.now(point(code), now).label)
        assertNull(sea(code))
      }
      assertNull(Words.weather(null))
    }
  }

  @Test
  fun `a dry spell under a code that is not in the table is not said`() {
    val t0 = now - Math.floorMod(now, 3600L)
    fun sentence(code: Int): String? {
      val hours = List(24) { HourWeather(t0 + it * 3600L, 12.0, 0.0, 10.0, 20.0, 270.0, 3, true) }
      return DetailsBoard.sentence(point(code, hours).copy(rainSoon = RainNowcast(15, listOf(0.0, 0.0, 0.0, 0.0))), now)
    }
    assertEquals("Sec ces 12 prochaines heures.", sentence(3)?.replace('\u00A0', ' '))
    assertEquals("Bruine faible.", sentence(51))
    assertNull(sentence(60))
  }
}
