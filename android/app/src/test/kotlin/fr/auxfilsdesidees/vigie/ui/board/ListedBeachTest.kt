package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Marine
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.ui.scene.SpotWaves
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A beach of the catalogue on the Mer page: what it has, and what it leaves out rather than guess. The places are made up. */
class ListedBeachTest {
  private val nb = '\u00A0'
  private val hour0 = 1_798_786_800L // 01/01/2027 at 7 h UTC
  private val now = hour0 + 1300

  @Before fun french() = LangRes.french()

  private val open = NearBeach("open", "Plage du Large", 49.40, 0.12, true, 8.2, openSea = true)
  private val calm = NearBeach("calm", "Plage du Port", 49.42, 0.22, true, 1.4, openSea = false)
  private val sea = Marine(0.96, 255.0, 4.5, 0.6, 301.0, 5.0, 1.0, 225.0, 9.0, "Open-Meteo, DWD, Copernicus")
  private val point =
    PointNow(
      serverUtc = now,
      utcOffsetS = 3600,
      provider = "Météo-France",
      alertLevel = null,
      tempC = 6.8,
      feelsLikeC = 1.0,
      windKmh = 40.0,
      gustKmh = 76.0,
      windDeg = 179.0,
      rain1hMm = 2.0,
      weatherCode = 63,
      days = emptyList(),
      hours = (0 until 72).map { HourWeather(hour0 + it * 3600L, 7.0, 0.2, 30.0 + it % 5, 60.0, 180.0, 3, it in 1..8) },
      lat = 49.40,
      lon = 0.12,
      marine = sea,
    )

  private fun tide(rangeM: Double) =
    NearbyParser.tide(
      """{"model":"FES2022b","attribution":"FES2022 by AVISO","now":{"time_utc":$now,"trend":"falling"},
        "heights":[${(0..90).joinToString { """{"time_utc":${hour0 + (it - 18) * 3600L},"height_m":${rangeM / 4}}""" }}],
        "extremes":[${(-3..12).joinToString { """{"time_utc":${hour0 + it * 22_350L},"kind":"${if (it % 2 == 0) "high" else "low"}","height_m":${if (it % 2 == 0) rangeM / 2 else -rangeM / 2}}""" }}]}"""
    )!!

  private fun spotHours() =
    (0 until 72).map { SeaHour(hour0 + it * 3600L, 1.5, 8.0, 290.0, 1.2, 9.0, 300.0, 10.0, 20.0, 90.0, "offshore", 0.3, "rising", points = 8.0, outOf = 10.0) }

  @Test
  fun `a beach of the open sea has its tide and its wind over 72 hours, and only the waves read now`() {
    val b = ListedBeach.of(open, point, tide(4.0), "excellent", SpotWaves.None, null, now)
    assertEquals(0.96, b.hours.first().waveM!!, 0.0)
    assertTrue("no wave is made up for the hours to come", b.hours.drop(1).all { it.waveM == null && it.swellM == null })
    assertTrue(b.hours.all { it.tideM != null })
    val r = SeaBoard.ribbon(b, now, 3600, 380f)!!
    assertEquals(72, r.hours.size)
    assertTrue(r.tide.isNotEmpty())
    val words = r.words.map { it.text }
    assertFalse("a row of one bar", words.any { it.startsWith("Houle") })
    assertTrue(words.any { it.startsWith("Vent et rafales") })
    assertEquals(listOf("Mer peu agitée", "Vent", "Pleine mer".takeIf { b.extremes.first { it.timeUtc > now }.high } ?: "Basse mer"), SeaCover.figures(b, now, 3600).map { it.key })
    assertTrue(SeaBoard.activities(b, now, 3600).isEmpty())
    val credit = b.listed!!.credit
    assertTrue(credit, "OpenStreetMap" in credit && "IGN" in credit && "marée calculée par Vigie" in credit && "ministère de la Santé" in credit)
  }

  @Test
  fun `its waves hour by hour are those of the surf spot beside it, named, without the note of that spot`() {
    val spot = CatalogueSpot("s", "La Barre", null, 49.41, 0.12)
    val waves = SpotWaves.Known(spotHours(), "Copernicus")
    val line = ListedBeach.wavesOf(spot, open, waves, now, 3600)
    assertEquals("Vagues et houle$nb: prévision de La Barre, à 1,1${nb}km", line)
    val b = ListedBeach.of(open, point, null, null, waves, line, now)
    assertEquals(line, b.listed!!.waves)
    assertEquals("the sea read at the beach for the hour under way", 0.96, b.hours[0].waveM!!, 0.0)
    assertEquals(1.5, b.hours[1].waveM!!, 0.0)
    assertNull(b.hours[1].points)
    assertNull(b.hours[1].windRelative)
    assertEquals("the wind is that of the beach", 31.0, b.hours[1].windKmh!!, 0.0)
    val words = SeaBoard.ribbon(b, now, 3600, 380f)!!.words.map { it.text }
    assertTrue("Houle (m)" in words)
  }

  @Test
  fun `a sheltered beach has neither waves nor tide, and a sea that hardly moves has no tide`() {
    val b = ListedBeach.of(calm, point, tide(4.0), null, SpotWaves.Known(spotHours()), "x", now)
    assertTrue(b.hours.all { it.waveM == null && it.tideM == null } && b.extremes.isEmpty())
    assertNull(b.waterC)
    assertNull(b.listed!!.waves)
    assertFalse("marée" in b.listed!!.credit)
    assertTrue(SeaBoard.ribbon(b, now, 3600, 380f)!!.tide.isEmpty())
    val flat = ListedBeach.of(open, point, tide(0.3), null, SpotWaves.None, null, now)
    assertTrue(flat.hours.all { it.tideM == null } && flat.extremes.isEmpty())
    assertNotNull(flat.hours.first().waveM)
  }

  @Test
  fun `a sea read more than three hours ago is not that of now`() {
    val late = now + 4 * 3600
    val b = ListedBeach.of(open, point, null, null, SpotWaves.None, null, late)
    assertTrue(b.hours.all { it.waveM == null })
    assertNull(b.waterC)
  }

  @Test
  fun `the sun of the days to come, the day under way first`() {
    val sun = ListedBeach.of(open, point, null, null, SpotWaves.None, null, now).sun
    assertTrue(sun.size >= 2)
    assertTrue(sun.all { it.sunriseUtc < it.sunsetUtc && it.sunsetUtc > now })
    assertTrue(sun[0].sunriseUtc in now..now + 2 * 3600)
  }

  @Test
  fun `the chips are the kept beaches, else three near ones, and the page opens on one that tells the sea`() {
    val twin = calm.copy(id = "twin", distanceKm = 2.7)
    val lake = NearBeach("lake", "Plage du Lac", 49.4, 0.2, false, 1.0, openSea = false)
    val far = open.copy(id = "far", name = "Plage du Phare", distanceKm = 12.0)
    val farther = open.copy(id = "farther", name = "Plage du Cap", distanceKm = 13.0)
    val all = listOf(lake, calm, twin, open, far, farther)
    assertEquals(listOf("open", "calm", "far"), ListedBeach.chips(all, emptyList(), null).map { it.id })
    assertEquals(listOf("calm", "farther"), ListedBeach.chips(all, listOf("calm", "farther", "ski-x"), null).map { it.id })
    assertEquals(listOf("calm", "farther", "lake"), ListedBeach.chips(all, listOf("calm", "farther"), lake).map { it.id })
    assertEquals("farther", ListedBeach.first(ListedBeach.chips(all, listOf("calm", "farther"), null))!!.id)
    assertNull(ListedBeach.first(ListedBeach.chips(emptyList(), emptyList(), null)))
    assertEquals(listOf("Port · 1,4${nb}km", "Large", "Port · 2,7${nb}km"), ListedBeach.labels(listOf(calm, open, twin)))
  }
}
