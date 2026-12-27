package fr.auxfilsdesidees.vigie.data

import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.round
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ports of the map of the tides and what is worked out from their waters, as the site's `tidePorts.test.ts`. */
class TidePortsTest {
  companion object {
    const val T0 = 1_800_000_000L
    const val H = 3600L

    private fun hours(h: Double) = (h * H).toLong()

    /** High and low waters every 6.2 hours, the first high at [first], [rangeM] from the low to the high ones. */
    internal fun tide(id: String, first: Long, rangeM: Double): PortTide =
      PortTide(id, (0 until 12).map { i -> TideExtreme(first + hours(i * 6.2), i % 2 == 0, if (i % 2 == 0) rangeM / 2 else -rangeM / 2) })

    /** Two ports of the answer of `/data/tide-ports.json`, as the site served them on 22 December 2026, cut short. */
    internal const val PORTS_JSON =
      """
      {
        "ports": [
          {"id": "brest", "extremes": [
            {"t": 1797904560, "kind": "high", "h": 2.3, "range": 4.37},
            {"t": 1797927540, "kind": "low", "h": -2.22, "range": 4.52},
            {"t": 1797949500, "kind": "high", "h": 2.48, "range": 4.7}
          ]},
          {"id": "marseille", "extremes": [
            {"t": 1797927540, "kind": "low", "h": -0.05, "range": 0.1},
            {"t": 1797904560, "kind": "high", "h": 0.05, "range": 0.1},
            {"t": 1797949500, "kind": "unknown", "h": 0.05}
          ]}
        ],
        "gaps": [{"station": "Saint-Malo", "cm": 22, "measured": 1797938640}, {"station": "Brest", "cm": -4, "measured": 1797938640}, {"cm": 3}],
        "coefficients": [{"t": 1797859680, "value": 67}, {"t": 1797904560, "value": 73}, {"t": 1797949500, "value": 78}],
        "attributions": [
          "The FES2022 Tide product was funded by CNES, produced by LEGOS, NOVELTIS and CLS and made freely available by AVISO (https://doi.org/10.24400/527896/A01-2024.004), under the AVISO License Agreement (https://www.aviso.altimetry.fr/fileadmin/documents/data/License_Aviso.pdf); adapted by Vigie | Calibration of the tide: observations of REFMAR, SHOM (Licence Ouverte 2.0, https://refmar.shom.fr); the correction is calculated by Vigie",
          "Source: SHOM, REFMAR network of tide gauges (Licence Ouverte 2.0), https://refmar.shom.fr; the correction of the tide worked out from it is Vigie's"
        ],
        "stale": false
      }
      """
  }

  @Test
  fun `reads the answer of the site, and leaves out what is not as expected`() {
    val data = TidePorts.parse(PORTS_JSON)
    assertEquals(listOf("brest", "marseille"), data.ports.map { it.id })
    assertEquals(TideExtreme(1797904560, true, 2.3), data.ports[0].extremes.first())
    // In time order, whatever the order of the answer, and without the water whose kind is not known.
    assertEquals(listOf(true, false), data.ports[1].extremes.map { it.high })
    assertEquals(listOf(WeatherGap("Saint-Malo", 22, 1797938640), WeatherGap("Brest", -4, 1797938640)), data.gaps)
    assertEquals(3, data.coefficients.size)
    assertEquals(2, data.attributions.size)
    assertEquals(TidePortsData(emptyList(), emptyList(), emptyList(), emptyList()), TidePorts.parse("""{"ports": []}"""))
    assertThrows(IllegalArgumentException::class.java) { TidePorts.parse("""{"error": "no"}""") }
    assertThrows(IllegalArgumentException::class.java) { TidePorts.parse("[]") }
  }

  @Test
  fun `stands on the grid the site asks the tide on`() {
    for (p in TidePorts.ALL) for (v in listOf(p.lat, p.lon)) assertTrue(p.id, abs(v * 20 - round(v * 20)) < 1e-9)
    assertEquals(TidePorts.ALL.size, TidePorts.ALL.map { it.rank }.toSet().size)
  }

  @Test
  fun `says how full the tide is between two waters, and nothing outside them`() {
    val extremes = tide("brest", T0, 6.0).extremes
    val low = TidePorts.now(extremes, T0 + hours(6.2) - 60)!!
    assertEquals(false, low.rising)
    assertTrue(low.slack && low.full < 0.5)
    assertEquals(6.0, low.rangeM, 0.0)
    val half = TidePorts.now(extremes, T0 + hours(3.1))!!
    assertEquals(0.5, half.full, 1e-6)
    assertEquals(false, half.slack)
    assertEquals(extremes[2].timeUtc, half.nextHigh?.timeUtc)
    assertNull(TidePorts.now(extremes, T0 - 1))
    assertNull(TidePorts.now(extremes, extremes[11].timeUtc))
    // A water missing from the list: nothing is made up between two high ones.
    assertNull(TidePorts.now(listOf(extremes[0], extremes[2]), T0 + H))
  }

  @Test
  fun `follows one high water from port to port`() {
    val ports = listOf(tide("brest", T0, 6.0), tide("le-havre", T0 + 5 * H, 7.0), tide("dunkerque", T0 + 7 * H, 5.0))
    val stops = TidePorts.journey(ports, T0 + H)
    assertEquals(listOf("brest" to 0L, "le-havre" to 5L, "dunkerque" to 7L), stops.map { it.id to (it.timeUtc - T0) / H })
    val (from, to) = TidePorts.journeyEnds(stops)!!
    assertEquals(7 * H, to.timeUtc - from.timeUtc)
    // Without its last port, the time of the whole way is not said.
    assertNull(TidePorts.journeyEnds(TidePorts.journey(ports.take(2), T0)))
    assertEquals(emptyList<TideStop>(), TidePorts.journey(emptyList(), T0))
    assertNull(TidePorts.journeyEnds(emptyList()))
  }

  @Test
  fun `gives a high water at a port the coefficient of the one at Brest it comes from`() {
    // As served on 22/12/2026: 73 then 78 at Brest, twelve hours and a half apart.
    val list = listOf(TideCoefficient(1_797_904_560, 73.0), TideCoefficient(1_797_949_500, 78.0))
    // Dunkerque, eight hours later: nearer the next high water of Brest, but the wave is that of the first.
    assertEquals(73, TidePorts.coefficientOf(list, 1_797_904_560 + hours(8.1)))
    assertEquals(78, TidePorts.coefficientAt(list, 1_797_904_560 + hours(8.1)))
    // Biarritz, twenty minutes before Brest; Brest itself.
    assertEquals(78, TidePorts.coefficientOf(list, 1_797_949_500 - 1200))
    assertEquals(73, TidePorts.coefficientOf(list, 1_797_904_560))
    // Of a high water of Brest the list does not have, nothing is said.
    assertNull(TidePorts.coefficientOf(list, 1_797_904_560 - 6 * H))
    assertNull(TidePorts.coefficientOf(list, 1_797_949_500 + 13 * H))
  }

  @Test
  fun `gives the coefficient of a day and of an instant, none when the list has none`() {
    val list = listOf(TideCoefficient(T0, 80.0), TideCoefficient(T0 + hours(12.4), 84.0), TideCoefficient(T0 + hours(24.8), 88.0))
    assertEquals(84, TidePorts.dayCoefficient(list, T0 - H, T0 + 23 * H))
    assertNull(TidePorts.dayCoefficient(list, T0 + 40 * H, T0 + 64 * H))
    assertEquals(84, TidePorts.coefficientAt(list, T0 + 11 * H))
    assertNull(TidePorts.coefficientAt(list, T0 + 80 * H))
    assertEquals(
      listOf(TideForce.Great, TideForce.Great, TideForce.Strong, TideForce.Strong, TideForce.Modest, TideForce.Modest, TideForce.Small),
      listOf(120, 95, 94, 70, 69, 50, 49).map(TidePorts::force),
    )
  }

  @Test
  fun `is asked for only where a port is in view`() {
    assertEquals(TidePorts.ALL.size, TidePorts.inView(GeoBox(-10.0, 42.0, 10.0, 52.0)).size)
    assertEquals(listOf("brest"), TidePorts.inView(GeoBox(-5.0, 48.0, -4.0, 49.0)).map { it.id })
    // Between two ports, the nearest of that coast; none in the mountains, on the Riviera or on another shore.
    assertEquals(listOf("la-rochelle"), TidePorts.inView(GeoBox(-1.4, 45.4, -0.8, 45.8)).map { it.id })
    assertEquals(listOf("biarritz"), TidePorts.inView(GeoBox(-1.5, 44.4, -0.9, 44.8)).map { it.id })
    assertEquals(emptyList<TidePort>(), TidePorts.inView(GeoBox(6.1, 45.0, 6.7, 45.4)))
    assertEquals(emptyList<TidePort>(), TidePorts.inView(GeoBox(7.0, 43.6, 7.4, 43.8)))
    assertEquals(emptyList<TidePort>(), TidePorts.inView(GeoBox(-80.0, 30.0, -60.0, 45.0)))
    assertEquals(emptyList<TidePort>(), TidePorts.inView(null))
  }

  private val paris = TimeZone.getTimeZone("Europe/Paris")

  private fun paris(year: Int, month: Int, day: Int, hour: Int = 0) = LocalDateTime.of(year, month, day, hour, 0).atZone(ZoneId.of("Europe/Paris")).toEpochSecond()

  @Test
  fun `cuts the days at the reader's midnight, a change of hour included`() {
    assertEquals(paris(2026, 12, 22), TidePorts.midnight(paris(2026, 12, 22, 23), 0, paris))
    // The clocks go forward on 28 March 2027, and back on 31 October: days of 23 and of 25 hours.
    assertEquals(paris(2027, 3, 29), TidePorts.midnight(paris(2027, 3, 28, 12), 1, paris))
    assertEquals(paris(2027, 3, 28), TidePorts.midnight(paris(2027, 3, 28, 12), 0, paris))
    assertEquals(23 * H, paris(2027, 3, 29) - paris(2027, 3, 28))
    assertEquals(paris(2027, 11, 1), TidePorts.midnight(paris(2027, 10, 31, 1), 1, paris))
    val days = TidePorts.days(listOf(TideCoefficient(paris(2026, 12, 23, 5), 71.4)), paris(2026, 12, 22, 13), paris)
    assertEquals(14, days.size)
    assertNull(days[0].coefficient)
    assertEquals(71, days[1].coefficient)
    assertEquals(paris(2027, 1, 5), days.last().toUtc)
  }

  @Test
  fun `a day touched takes the map to an hour of that day, or nowhere`() {
    val now = paris(2026, 12, 22, 13) + 1234
    val days = TidePorts.days(emptyList(), now, paris)
    val hours = listOf(now) + (paris(2026, 12, 22, 14)..paris(2026, 12, 28, 6) step H)
    // The same hour of the clock, two days later.
    assertEquals(paris(2026, 12, 24, 13), TidePorts.instantOf(days[2], paris(2026, 12, 22, 13), hours, paris))
    for (day in days.take(6)) for (h in 0..23) {
      val at = TidePorts.instantOf(day, paris(2026, 12, 22, h), hours, paris)
      assertNotNull(at)
      assertTrue(at!! >= day.fromUtc && at < day.toUtc)
    }
    // The last hours the map reaches of a day it does not hold whole.
    assertEquals(paris(2026, 12, 28, 6), TidePorts.instantOf(days[6], now, hours, paris))
    assertNull(TidePorts.instantOf(days[7], now, hours, paris))
  }
}
