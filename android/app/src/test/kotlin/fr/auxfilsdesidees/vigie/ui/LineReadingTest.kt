package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.HourLine
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard.Iso
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard.IsoKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What each line of the hours says of the hour chosen, on the Accueil. */
class LineReadingTest {
  private val nb = '\u00A0'
  private val t0 = 1_798_365_600L

  private fun hour(i: Int, w: HourWeather?) = FriseHour(t0 + i * 3600L, w, night = i in 6..18, verdicts = emptyMap())

  private val hours =
    List(Frise.HOURS) { i ->
      hour(i, HourWeather(t0 + i * 3600L, 12.4, if (i == 3) 1.2 else 0.0, 25.0, 40.0, 270.0, if (i == 8) 0 else 3, i !in 6..18))
    }
  private val tide = listOf(TideExtreme(t0 - 7200, high = false, heightM = 1.0), TideExtreme(t0 + 4 * 3600 + 600, high = true, heightM = 3.8), TideExtreme(t0 + 10 * 3600, high = false, heightM = 0.9))
  private val r = LineReading(hours, List(Frise.HOURS) { if (it < 20) 2.1 else null }, tide, List(Frise.HOURS) { if (it == 5) Iso(IsoKind.ABOVE, 1050.0) else Iso(IsoKind.MODEL, 1349.0 + it) }, now = t0)

  private fun said(l: HourLine, i: Int) = r.said(l, i, "sec")

  @Test
  fun `each line says its value at the hour chosen`() {
    assertEquals("Couvert", said(HourLine.Sky, 0))
    assertEquals("Nuit claire", said(HourLine.Sky, 8))
    assertEquals("12°", said(HourLine.Temperature, 0))
    assertEquals("sec", said(HourLine.Rain, 0))
    assertEquals("1,2${nb}mm", said(HourLine.Rain, 3))
    assertEquals("25${nb}km/h", said(HourLine.Wind, 0))
    assertEquals("2,1${nb}m", said(HourLine.Swell, 0))
    assertEquals("1${nb}300${nb}m", said(HourLine.Freezing, 0)!!.replace('\u202F', nb))
    // As the tile of the 0 °C: never a height the temperatures of the hour belie.
    assertEquals(">${nb}1${nb}050${nb}m", said(HourLine.Freezing, 5)!!.replace('\u202F', nb))
    assertEquals("monte", said(HourLine.Tide, 0))
    // High water falls ten minutes into that hour: it goes down for the rest of it.
    assertEquals("descend", said(HourLine.Tide, 4))
    // In the hour under way it is what the sea does now, as the tile of the tide says it.
    val five = t0 + 4 * 3600 + 300
    assertEquals("monte", LineReading(hours, r.swell, tide, r.freezing, now = five).said(HourLine.Tide, 4, "sec"))
  }

  @Test
  fun `the rain is said as on the page of a day, the radar before the forecast of the hour under way`() {
    val likely = hours.map { h -> h.copy(weather = h.weather?.copy(rainProbabilityPct = if (h.timeUtc == t0 + 3600) 70.0 else 10.0)) }
    val x = LineReading(likely, r.swell, tide, r.freezing, now = t0 + 60, seen = 0.6, code = 61, dry = false)
    assertEquals(listOf("il pleut", "70${nb}%", "sec", "1,2${nb}mm"), List(4) { x.said(HourLine.Rain, it, "sec") })
    // The sky with it, or the line above would say « Couvert » while it rains.
    assertEquals(Words.weatherAt(61, true), x.said(HourLine.Sky, 0, "sec"))
    assertEquals("Couvert", x.said(HourLine.Sky, 1, "sec"))
  }

  @Test
  fun `an hour without a forecast says nothing, a line without one is empty`() {
    assertNull(said(HourLine.Swell, 21))
    assertTrue(r.has(HourLine.Swell))
    val far = LineReading(List(Frise.HOURS) { hour(it, HourWeather(t0 + it * 3600L, 9.0, 0.0, null, null, null, 3, true)) }, List(Frise.HOURS) { null }, emptyList(), List(Frise.HOURS) { null }, t0)
    assertEquals(listOf(HourLine.Sky, HourLine.Temperature, HourLine.Rain), HourLine.entries.filter(far::has))
    assertFalse(LineReading(List(Frise.HOURS) { hour(it, null) }, List(Frise.HOURS) { null }, emptyList(), List(Frise.HOURS) { null }, t0).let { x -> HourLine.entries.any(x::has) })
    assertNull(far.said(HourLine.Tide, 3, "sec"))
  }
}
