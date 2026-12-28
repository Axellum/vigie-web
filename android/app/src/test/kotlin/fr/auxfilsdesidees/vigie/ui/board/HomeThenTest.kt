package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.Frise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Accueil at another hour than now: every value is the forecast of that hour, the one the lines of the hours say. */
class HomeThenTest {
  private val p = VigieParser.point(fixture("point_brest_details.json"))
  private val hours = Frise.hourly(p)

  private fun fixture(name: String) = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  @Test
  fun `every value is the forecast of the hour, none the one of now`() {
    val h = p.hours[9]
    val then = HomeThen.of(p, hours, h.timeUtc)
    val at = then.point
    assertEquals(listOf(h.tempC, h.feelsLikeC, h.windKmh, h.gustKmh, h.windDeg, h.pressureHpa, h.uvIndex), listOf(at.tempC, at.feelsLikeC, at.windKmh, at.gustKmh, at.windDeg, at.pressureHpa, at.uvIndex))
    assertEquals(h.weatherCode, at.weatherCode)
    assertEquals(HomeThen.humidity(h.tempC!!, h.dewPointC!!), at.humidityPct!!, 1e-9)
    assertNull(at.rainSoon)
    assertNull(at.shortTerm)
    assertNull(at.measuredFog)
    // The trend of the pressure is that of the forecast up to that hour.
    assertEquals(listOf(h.timeUtc - 3 * 3600, h.timeUtc), at.pressureHistory.map { it.timeUtc })
    // The words at the top of the page are those of that hour, by day or by night.
    assertEquals(HomeBoard.atNight(HomeBoard.wmoKind(h.weatherCode), h.isDay), HomeBoard.now(at, h.timeUtc).kind)
  }

  @Test
  fun `the gauges keep their places, and one without a forecast says so`() {
    val now = HomeBoard.gauges(p, p.hours[0].timeUtc + 600)
    val then = HomeThen.of(p, hours, p.hours[20].timeUtc)
    val at = then.gauges(now)
    assertEquals(now.map { it.kind }, at.map { it.kind })
    // The air of that hour is not in this answer: that of now is not kept under it.
    now.indexOfFirst { it.kind == HomeBoard.GaugeKind.Air }.takeIf { it >= 0 }?.let { i ->
      assertEquals("–" to "pas de prévision", at[i].value to at[i].sub)
      assertTrue(at[i].level.isNaN())
    }
  }

  @Test
  fun `past the hours the wind is the strongest of the day, said as such`() {
    val day = p.days[5]
    val noon = HomeBoard.dayOf(day.date)!! * 86_400L - p.utcOffsetS + 12 * 3600
    val then = HomeThen.of(p, hours, noon)
    assertTrue(then.windOfDay)
    assertEquals(day.windMaxKmh, then.point.windKmh)
    val wind = then.gauges(HomeBoard.gauges(p, p.hours[0].timeUtc)).first { it.kind == HomeBoard.GaugeKind.Wind }
    assertEquals("max du jour", wind.sub)
    assertNull(then.point.pressureHpa)
    assertNull(then.point.humidityPct)
  }

  @Test
  fun `the humidity to come is that of its dew point`() {
    assertEquals(100.0, HomeThen.humidity(12.0, 12.0), 1e-9)
    assertEquals(49.7, HomeThen.humidity(20.0, 9.2), 0.5)
  }
}
