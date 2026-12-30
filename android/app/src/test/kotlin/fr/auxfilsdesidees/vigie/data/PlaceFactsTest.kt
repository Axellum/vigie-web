package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The answers of the « Lieu » tab, as the API gave them for Nîmes, Chamonix and Sainte-Anne (Martinique) on 01/12/2026. */
class PlaceFactsTest {
  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  /** 01/12/2026 at 14 h 03 in Nîmes (13 h 03 UTC), when the answers were read. */
  private val now = 1_796_130_205L

  @Test
  fun `the normals and the records of the month are the station's, the records never of a day`() {
    val n = PlaceParser.normals(fixture("place_normals_nimes.json"))!!
    assertEquals(12, n.month)
    assertEquals("NIMES-COURBESSAC (30)", n.station?.name)
    assertEquals(4.3, n.station?.distanceKm!!, 1e-9)
    assertTrue(n.station!!.active)
    assertEquals(11.8, n.tmaxC!!, 1e-9)
    assertEquals(3.8, n.tminC!!, 1e-9)
    assertEquals(ClimateRecord(21.2, "2022-12-23", "1922-01-01"), n.hot)
    assertEquals(ClimateRecord(-9.7, "1962-12-28", "1922-01-01"), n.cold)
    assertEquals(103.2, n.rainDay!!.value, 1e-9)
    assertEquals(26.9, n.gust!!.value, 1e-9)
    assertTrue(n.attribution!!.startsWith("Source: Météo-France"))
  }

  @Test
  fun `an answer that is not available reads as nothing`() {
    val outside = """{"status":"outside_coverage","lat":41.39,"lon":2.17}"""
    assertNull(PlaceParser.normals(outside))
    assertNull(PlaceParser.recent(outside).station)
    assertNull(PlaceParser.water(outside))
    assertNull(PlaceParser.risks(outside))
    assertNull(PlaceParser.sargassum(outside))
    assertNull(PlaceParser.snow(outside))
    // Available, but with nothing to show: no river, no well; no risk present.
    assertNull(PlaceParser.water("""{"status":"available","rivers":[],"groundwater":null}"""))
    assertNull(PlaceParser.risks("""{"status":"available","natural":[{"id":"flood","present":false}],"technological":[]}"""))
  }

  @Test
  fun `the station's last day and the normals of its month`() {
    val r = PlaceParser.recent(fixture("place_recent_nimes.json"))!!
    val d = r.day!!
    assertEquals("2026-11-30", d.date)
    assertEquals(5.4, d.tminC!!, 1e-9)
    assertEquals(15.2, d.tmaxC!!, 1e-9)
    assertEquals(0.0, d.rainMm!!, 1e-9)
    assertEquals(2.3, d.windMeanMs!!, 1e-9)
    assertFalse(d.doubtful)
    assertEquals(11, r.normalMonth)
    assertEquals(6.9, r.normalTminC!!, 1e-9)
  }

  @Test
  fun `the rivers, the 48 hours of the main station and the groundwater`() {
    val w = PlaceParser.water(fixture("place_water_nimes.json"))!!
    assertEquals(4, w.rivers.size)
    assertEquals("Y351402001", w.mainCode)
    assertEquals(49, w.series.size)
    assertEquals(0.996, w.series.first().heightM, 1e-9)
    assertEquals(0.918, w.series.last().heightM, 1e-9)
    assertEquals(12, w.month)
    assertEquals(2.03, w.monthMeanFlowM3s!!, 1e-9)
    assertNull(w.rivers[1].flowM3s)
    val g = w.groundwater!!
    assertEquals("high", g.seasonClass)
    assertEquals(0.81, g.seasonShareBelow!!, 1e-9)
    assertEquals(2.67, g.depthM!!, 1e-9)
    assertEquals("1994", g.firstYear)
  }

  @Test
  fun `the risks kept are those Géorisques names for the place, with the zones, the radon and the report`() {
    val k = PlaceParser.risks(fixture("place_risks_nimes.json"))!!
    assertEquals(listOf("flood", "groundwater_flooding", "earthquake", "ground_movement", "clay_shrink_swell", "forest_fire", "radon"), k.natural.map { it.id })
    assertEquals(listOf("industrial_sites", "hazardous_pipelines", "soil_pollution", "mining"), k.technological.map { it.id })
    assertEquals(PlaceRisk("clay_shrink_swell", "existing", "moderate", "high"), k.natural[4])
    assertEquals(2, k.seismicZone)
    assertEquals(1, k.radonClass)
    assertEquals(IndustrialSites(92, 5.0, 0, 0), k.sites)
    assertTrue(k.reportUrl!!.startsWith("https://www.georisques.gouv.fr/"))
    // A report elsewhere than Géorisques is not opened.
    assertNull(PlaceParser.risks(fixture("place_risks_nimes.json").replace("https://www.georisques.gouv.fr/", "https://example.org/"))!!.reportUrl)
  }

  @Test
  fun `the next eclipse is the first the place sees that is not over`() {
    val list = fixture("place_eclipses_chamonix.json")
    // 12/08/2026 is over, 06/02/2027 is not seen from Chamonix: the next one is 02/08/2027.
    assertEquals("2027-08-02", PlaceParser.nextEclipse(list, now))
    // Once its last contact is past, the next one seen.
    assertEquals("2028-01-26", PlaceParser.nextEclipse(list, 1_817_201_634L))
    assertNull(PlaceParser.nextEclipse("""{"eclipses":[]}""", now))
  }

  @Test
  fun `an eclipse is what the place sees of it, the Sun at its most hidden and the clouds of past years`() {
    val e = PlaceParser.eclipse(fixture("place_eclipse_2027_nimes.json"))!!
    assertEquals("2027-08-02", e.id)
    assertEquals("total", e.kind)
    assertEquals("partial", e.hereKind)
    assertEquals(0.7076, e.obscuration!!, 1e-9)
    assertEquals(listOf("partial_begin", "maximum", "partial_end"), e.contacts.map { it.name })
    assertEquals(1_817_201_553L, e.endUtc)
    val f = e.frame!!
    // At 71 % hidden the Moon's centre is about half a solar radius from the Sun's (the frame of the most hidden moment).
    val apart = kotlin.math.sqrt(f.moonEast * f.moonEast + f.moonNorth * f.moonNorth)
    assertTrue("$apart", apart in 0.4..0.7)
    assertEquals(CloudOdds(0.669, 0.129, 450, "2016-2025"), e.past)
    assertNull(e.ensemble)
    assertNull(e.coverPct)
  }

  @Test
  fun `the gases of the sargassum, a site by commune, a level out of five or none`() {
    val g = PlaceParser.sargassum(fixture("place_sargassum_sainteanne.json"))!!
    assertEquals("2026-11-30", g.date)
    assertEquals(16, g.sites.size)
    val faula = g.sites.first { it.name.startsWith("Pointe Faula") }
    assertEquals("97232", faula.communeKey)
    assertEquals(3, faula.h2sLevel)
    assertNull(g.sites.first { it.name.startsWith("Frégate") }.h2sLevel)
  }

  @Test
  fun `the snow on the ground from the top down`() {
    val s = PlaceParser.snow(fixture("place_snow_brevent.json"))!!
    assertEquals("Mont-Blanc", s.massif)
    assertEquals("2026-11-30", s.modelDate)
    assertEquals(listOf(2514, 2400, 2100, 1800, 1500, 1200, 1053), s.levels.map { it.elevationM })
    assertTrue(s.levels.first().interpolated)
    assertNull(s.station)
  }

  @Test
  fun `the reads name the place at four decimals and none is the point of the forecast`() {
    val base = "https://vigie.example"
    val asks =
      listOf(
        PlaceAsks.normals(base, 43.83671, 4.36012, 63.0),
        PlaceAsks.recent(base, 43.83671, 4.36012),
        PlaceAsks.water(base, 43.83671, 4.36012),
        PlaceAsks.risks(base, 43.83671, 4.36012),
        PlaceAsks.eclipses(base, 43.83671, 4.36012),
        PlaceAsks.eclipse(base, "2027-08-02", 43.83671, 4.36012),
        PlaceAsks.sargassum(base, 14.438, -60.88),
      )
    asks.forEach { (name, url) ->
      assertFalse(url, "/v1/point" in url)
      assertTrue(url, "lat=" in url)
      assertFalse(name, name.contains('/'))
    }
    assertEquals("normals_43.84_4.36_50" to "https://vigie.example/v1/climate/normals?lat=43.84&lon=4.36&elevation=50", asks[0])
    assertEquals("https://vigie.example/v1/climate/normals?lat=43.84&lon=4.36", PlaceAsks.normals(base, 43.83671, 4.36012, null).second)
    assertEquals("https://vigie.example/v1/climate/recent?lat=43.84&lon=4.36&days=10", asks[1].second)
    assertEquals("https://vigie.example/v1/sky/eclipses/2027-08-02?lat=43.84&lon=4.36", asks[5].second)
    assertTrue(PlaceAsks.inMartinique(14.438, -60.88))
    assertFalse(PlaceAsks.inMartinique(16.24, -61.53))
    val a = SkiArea("ski-1", "Brévent", 45.934, 6.837, 0.2, 1053, 2514, 16)
    assertNotNull(PlaceAsks.snow(base, a, 1053, 2514).second.takeIf { it.endsWith("base_m=1053&top_m=2514") })
  }

  @Test
  fun `a model that stopped gives the readings of the posts, without levels`() {
    val answer =
      """{"status":"unavailable","model_date":"2026-12-16","levels":[],"station":null,
      "measures":[{"name":"POSTE","elevation_m":1860,"depth_cm":90,"observed_utc":1798092000}],"attribution":"Source: Météo-France, x"}"""
    val s = PlaceParser.snow(answer)!!
    assertEquals(emptyList<SnowLevel>(), s.levels)
    assertEquals(90.0, s.measures.single().depthCm, 0.0)
    assertNull(PlaceParser.snow("""{"status":"unavailable","model_date":"2026-12-16","levels":[],"measures":[]}"""))
    val page = fr.auxfilsdesidees.vigie.ui.board.PlaceBoard.snow(s, 1798300000, 3600)!!
    assertEquals(1, page.rows.size)
    assertEquals(true, page.rows.single().measured)
  }

  @Test
  fun `rivers, risks or a bulletin their service did not give are an error to ask again, not a place without any`() {
    val silent = """{"status":"unavailable","note":"try again later","bulletins":[]}"""
    listOf<(String) -> Any?>(PlaceParser::water, PlaceParser::risks, NearbyParser::bulletin).forEach { parse ->
      assertThrows(IllegalStateException::class.java) { parse(silent) }
      assertNull(parse("""{"status":"outside_coverage","bulletins":[]}"""))
    }
  }
}
