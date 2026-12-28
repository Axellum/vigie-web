package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rain of the page of a day, and of « Autour », with a radar that sees rain in an hour forecast dry. */
class DayRainTest {
  private val at = 1_798_381_800L
  private val now = at + 1800

  private fun hour(i: Int, mm: Double? = 0.0, chance: Double? = 18.0, code: Int = 3) =
    FriseHour(at + i * 3600L, HourWeather(at + i * 3600L, 9.0, mm, 12.0, 30.0, 220.0, code, true, chance), false, emptyMap())

  private fun point(wet: Boolean = true, imageUtc: Long = now - 300, hours: List<FriseHour> = List(24) { hour(it) }) =
    PointNow(
      serverUtc = now,
      utcOffsetS = 19_800, // half an hour off: the hours of the place start at the half
      provider = "Météo-France",
      alertLevel = null,
      tempC = 9.0,
      feelsLikeC = null,
      windKmh = null,
      gustKmh = null,
      windDeg = null,
      rain1hMm = null,
      weatherCode = 61,
      days = emptyList(),
      hours = hours.mapNotNull { it.weather },
      rainSoon = RainNowcast(15, listOf(0.0), wetNow = wet, radarMmH = 0.8, wetNowSource = "radar", radarUtc = imageUtc),
    )

  @Test
  fun `the rain seen is that of the hour under way, on an image that is fresh`() {
    assertEquals(0.8, DayRain.seen(point(), at, now, now)!!, 0.0)
    assertNull(DayRain.seen(point(), at + 3600, now, now))
    assertNull(DayRain.seen(point(wet = false), at, now, now))
    assertNull(DayRain.seen(point(imageUtc = now - 1201), at, now, now))
  }

  @Test
  fun `a dry hour under the rain seen reads the weather of now, one with an amount keeps its own`() {
    assertEquals(61, DayRain.read(hour(0), 0.8, 61).weather?.weatherCode)
    assertEquals(73, DayRain.read(hour(0, code = 51), 0.8, 73).weather?.weatherCode)
    assertEquals(3, DayRain.read(hour(0), 0.8, 3).weather?.weatherCode)
    assertEquals(3, DayRain.read(hour(0), null, 61).weather?.weatherCode)
    assertEquals(63, DayRain.read(hour(0, mm = 2.0, code = 63), 0.8, 61).weather?.weatherCode)
    assertEquals(61, DayRain.read(hour(0, mm = 0.4), 0.8, 61).weather?.weatherCode) // an amount under a sky without rain
    assertEquals(61, DayRain.read(hour(0, code = 63), 0.8, 61).weather?.weatherCode)
    for (kept in listOf(95, 99, 73, 66)) assertEquals(kept, DayRain.read(hour(0, code = kept), 0.8, 61).weather?.weatherCode)
    assertEquals("il pleut", Words.rainsNow(61))
    assertEquals("il neige", Words.rainsNow(73))
  }

  @Test
  fun `the strips of the Accueil and the page of the day draw the hour under way alike`() {
    for (code in listOf(0, 3, 45, 51, 61, 63, 66, 73, 80, 95)) for (mm in listOf(null, 0.0, 0.4, 2.0)) {
      val h = hour(0, mm = mm, code = code)
      val p = point(hours = listOf(h))
      assertEquals(DayRain.read(h, DayRain.seen(p, h.timeUtc, now, now), p.weatherCode).weather?.weatherCode, HomeBoard.codeSeen(p, now, h.weather!!))
    }
  }

  private fun daily(chance: Double?, mm: Double = 0.0, snowCm: Double? = null) = Day("2026-12-28", 3, 5.0, 10.0, mm, chance, snowfallCm = snowCm)

  @Test
  fun `the frise is dry when nothing says otherwise`() {
    val day = List(24) { hour(it) }
    assertTrue(DayRain.dry(day, daily(49.0), seen = false))
    assertFalse(DayRain.dry(day, daily(50.0), seen = false))
    assertFalse(DayRain.dry(day, null, seen = true))
    assertFalse(DayRain.dry(day, daily(30.0, mm = 0.5), seen = false))
    assertFalse(DayRain.dry(day, daily(30.0, snowCm = 2.0), seen = false))
    assertFalse(DayRain.dry(day.drop(1) + hour(23, chance = 77.0), null, seen = false))
    assertFalse(DayRain.dry(day.drop(1) + hour(23, mm = 0.1), null, seen = false))
  }

  @Test
  fun `around, it rains now when the radar sees it`() {
    assertEquals(NearbyBoard.Showers(true, null, 24, null), NearbyBoard.showers(point(), now))
    assertEquals(NearbyBoard.Showers(false, null, 24, null), NearbyBoard.showers(point(wet = false), now))
  }
}
