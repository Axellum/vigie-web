package fr.auxfilsdesidees.vigie.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Fixtures: real answers of the public API for the Plage des Corsaires (28/11/2026, 10 h at the place), trimmed; no network in tests. */
class BeachTest {
  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val surf = fixture("beach_corsaires_surf.json")
  private val activities = fixture("beach_corsaires_activities.json")
  private val point = fixture("beach_corsaires_point.json")
  private val bathing = fixture("beach_corsaires_bathing.json")
  private val seabed = fixture("beach_corsaires_seabed.json")
  private val t0 = 1795856400L

  private class Memory : Shelf {
    val files = mutableMapOf<String, String>()

    override fun read(name: String) = files[name]

    override fun write(name: String, text: String) {
      files[name] = text
    }

    override fun delete(name: String) {
      files.remove(name)
    }

    override fun names() = files.keys.toList()
  }

  @Test
  fun `a beach kept from the four answers reads back whole`() {
    val b = BeachParser.beach(BeachParser.keep(surf, activities, point, bathing, t0 + 600)!!)!!
    assertEquals("biarritz-plage-des-corsaires", b.spot.id)
    assertEquals("Plage des Corsaires", b.spot.name)
    assertEquals(296.0, b.spot.facingDeg!!, 0.0)
    assertEquals("sand", b.spot.bottom)
    assertEquals(true, b.spot.lifeguarded)
    assertTrue(b.hasForecast && b.hasActivities)
    assertEquals(30, b.hours.size)
    val h0 = b.hours[0]
    assertEquals(t0, h0.timeUtc)
    assertEquals(2.5, h0.waveM!!, 0.0)
    assertEquals(308.0, h0.waveFromDeg!!, 0.0)
    assertEquals(23.0, h0.gustKmh!!, 0.0)
    assertEquals("offshore", h0.windRelative)
    assertEquals("falling", h0.tideTrend)
    assertEquals(listOf("surf", "kite", "boat", "shore_fishing"), b.activities.map { it.id })
    assertEquals("wind.too_light", b.activities[1].reason)
    assertTrue(b.activities[0].hours.isNotEmpty())
    assertEquals(b.extremes.sortedBy { it.timeUtc }, b.extremes)
    assertTrue(b.extremes.first().high)
    assertEquals(85.0, b.coefficients[0].value, 0.0)
    assertEquals(3, b.sun.size)
    assertEquals(15.7, b.waterC!!, 0.0)
    assertEquals(BathingSite("Les Corsaires", "Anglet", "excellent"), b.bathing)
    assertTrue(b.forecastCredit!!.contains("GIP Littoral"))
    assertEquals(t0 + 600, b.readUtc)
  }

  @Test
  fun `the hours of a spot read from its forecast alone`() {
    val spot = BeachParser.spotHours(surf)
    assertEquals(BeachParser.beach(BeachParser.keep(surf, activities, point, bathing, t0 + 600)!!)!!.hours, spot.items)
    assertTrue(spot.attribution!!.contains("Copernicus"))
    assertTrue(runCatching { BeachParser.spotHours("""{"detail":"Not Found"}""") }.isFailure)
  }

  @Test
  fun `without the forecast and the verdicts nothing is kept`() {
    assertNull(BeachParser.keep(null, null, point, bathing, t0))
    assertNull(BeachParser.keep("not json", """{"detail":"Not Found"}""", point, bathing, t0))
  }

  @Test
  fun `the verdicts alone are a beach, without its forecast`() {
    val b = BeachParser.beach(BeachParser.keep(null, activities, null, null, t0)!!)!!
    assertFalse(b.hasForecast)
    assertTrue(b.hasActivities)
    assertTrue(b.hours.isEmpty())
    assertNull(b.waterC)
  }

  @Test
  fun `the water and the bathing site not read again come from the copy before`() {
    val first = BeachParser.keep(surf, activities, point, bathing, t0)!!
    val second = BeachParser.keep(surf, activities, null, null, t0 + 900, previous = first)!!
    assertEquals(15.7, BeachParser.beach(second)!!.waterC!!, 0.0)
    assertEquals(t0, BeachParser.readAt(second, "water_utc"))
    assertEquals("Les Corsaires", BeachParser.beach(second)!!.bathing!!.name)
    assertEquals(t0, BeachParser.readAt(second, "bathing_utc"))
    assertEquals(t0 + 900, BeachParser.beach(second)!!.readUtc)
  }

  @Test
  fun `a list of sites without one near the beach is an answer too`() {
    val none = """{"places":[],"attribution":"x"}"""
    val text = BeachParser.keep(surf, activities, point, none, t0)!!
    assertNull(BeachParser.beach(text)!!.bathing)
    assertEquals(t0, BeachParser.readAt(text, "bathing_utc"))
  }

  @Test
  fun `a bathing site behind the beach is a lake, not its sea`() {
    // The Corsaires face 296° (west-north-west): a site 600 m east is inland, the same 600 m west is on the sea.
    fun sites(lat: Double, lon: Double) = """{"places":[{"type":"bathing","name":"Étang","commune":"Anglet","quality":"good","lat":$lat,"lon":$lon}]}"""
    assertNull(BeachParser.beach(BeachParser.keep(surf, activities, point, sites(43.5074, -1.5300), t0)!!)!!.bathing)
    assertNotNull(BeachParser.beach(BeachParser.keep(surf, activities, point, sites(43.5074, -1.5450), t0)!!)!!.bathing)
    // Within 200 m it is the beach's whatever its side.
    assertNotNull(BeachParser.beach(BeachParser.keep(surf, activities, point, sites(43.5074, -1.5355), t0)!!)!!.bathing)
  }

  @Test
  fun `a broken or older copy reads as none`() {
    assertNull(BeachParser.beach("{"))
    assertNull(BeachParser.beach("""{"version":0,"spot":{}}"""))
  }

  @Test
  fun `the reader asks the five routes at the spot's point, then the water once an hour and the floor once a day`() = runTest {
    val asked = mutableListOf<String>()
    var clock = t0 * 1000
    val shelf = Memory()
    val reader =
      BeachReader("https://api.test", shelf, clock = { clock }) { url ->
        asked += url
        when {
          url.endsWith("/seabed") -> seabed
          "/v1/surf/spots/" in url -> surf
          "/v1/activities/" in url -> activities
          "/v1/point?" in url -> point
          "/v1/sea/places?" in url -> bathing
          else -> error(url)
        }
      }
    val b = reader.read("biarritz-plage-des-corsaires")
    assertEquals("Plage des Corsaires", b.spot.name)
    assertTrue("https://api.test/v1/surf/spots/biarritz-plage-des-corsaires?days=3" in asked)
    assertTrue("https://api.test/v1/activities/biarritz-plage-des-corsaires" in asked)
    assertTrue("https://api.test/v1/point?lat=43.5074&lon=-1.5375&compact=false&marine=true" in asked)
    assertTrue("https://api.test/v1/sea/places?type=bathing&near_lat=43.5074&near_lon=-1.5375&radius_km=2&limit=20" in asked)
    assertTrue("https://api.test/v1/surf/spots/biarritz-plage-des-corsaires/seabed" in asked)
    assertEquals(5, b.seabed!!.profiles.size)
    assertEquals(listOf("biarritz-plage-des-corsaires"), shelf.names())

    asked.clear()
    clock += 20 * 60_000
    val again = reader.read("biarritz-plage-des-corsaires")
    assertEquals(15.7, again.waterC!!, 0.0)
    assertEquals(2, asked.size)
    assertTrue(asked.none { "/v1/point" in it || "/v1/sea/places" in it || it.endsWith("/seabed") })
    // The floor not asked again is the one read before.
    assertEquals(5, again.seabed!!.profiles.size)

    asked.clear()
    clock += 60 * 60_000
    reader.read("biarritz-plage-des-corsaires")
    assertTrue(asked.any { "/v1/point" in it })
    assertTrue(asked.none { "/v1/sea/places" in it || it.endsWith("/seabed") })

    asked.clear()
    clock += 24 * 3600_000L
    reader.read("biarritz-plage-des-corsaires")
    assertTrue(asked.any { it.endsWith("/seabed") })
  }

  @Test
  fun `the sea floor is kept as the integration keeps it, a spot outside the survey as none for a day`() {
    val b = BeachParser.beach(BeachParser.keep(surf, activities, null, null, t0, seabed = seabed)!!)!!
    val f = b.seabed!!
    assertEquals(-100, f.fromM)
    assertEquals(5, f.stepM)
    assertEquals(listOf(-150, -75, 0, 75, 150), f.offsetsM)
    assertEquals(listOf(121, 121, 121, 121, 121), f.profiles.map { it.size })
    assertEquals(listOf(77, 84, 93, 100, 101), f.profiles[2].take(5))
    assertEquals(85, f.derived.shorelineM)
    assertEquals(2.2, f.derived.upperSlopePct!!, 0.0)
    assertEquals(0.5, f.derived.barAmplitudeM!!, 0.0)
    assertEquals(180, f.derived.barCrestM)
    assertEquals(3, f.derived.profilesWithBar)
    assertTrue(f.survey!!.startsWith("2020-2022"))
    assertTrue(f.credit!!.startsWith("Shom - IGN"))
    // Its licence and its warning are kept, as the API gives them; without `derived`, nothing worked out is said to be.
    assertEquals("Licence Ouverte 2.0 (Etalab, April 2017)", f.licence)
    assertTrue(f.notForNavigation)
    assertTrue(f.derived.given)
    val bare = seabed.replace("\"not_for_navigation\":true", "\"not_for_navigation\":false").replace("\"derived\":{", "\"derived_was\":{")
    assertTrue(bare != seabed)
    val fb = BeachParser.beach(BeachParser.keep(surf, activities, null, null, t0, seabed = bare)!!)!!.seabed!!
    assertFalse(fb.notForNavigation)
    assertFalse(fb.derived.given)
    assertNull(fb.derived.barAmplitudeM)
    // A gap of the survey stays a gap.
    val gap = seabed.replaceFirst("[77,84,", "[null,84,")
    assertTrue(gap != seabed)
    assertEquals(listOf(null, 84), BeachParser.beach(BeachParser.keep(surf, activities, null, null, t0, seabed = gap)!!)!!.seabed!!.profiles[2].take(2))
    // Outside the survey: none, read at this time (not asked again for a day); not read: the floor read before.
    val out = BeachParser.keep(surf, activities, null, null, t0, seabed = "{\"spot_id\":\"x\",\"status\":\"not_surveyed\"}")!!
    assertNull(BeachParser.beach(out)!!.seabed)
    assertEquals(t0, BeachParser.readAt(out, "seabed_utc"))
    val kept = BeachParser.keep(surf, activities, null, null, t0, seabed = seabed)!!
    val later = BeachParser.keep(surf, activities, null, null, t0 + 600, kept)!!
    assertEquals(5, BeachParser.beach(later)!!.seabed!!.profiles.size)
    assertEquals(f.licence, BeachParser.beach(later)!!.seabed!!.licence)
    assertEquals(t0, BeachParser.readAt(later, "seabed_utc"))
    // An answer that is not one (an instance older than the route) keeps the floor before.
    assertEquals(5, BeachParser.beach(BeachParser.keep(surf, activities, null, null, t0 + 600, kept, "{}")!!)!!.seabed!!.profiles.size)
  }

  @Test
  fun `a failed read keeps the copy before`() = runTest {
    val shelf = Memory()
    var up = true
    val reader = BeachReader("https://api.test", shelf, clock = { t0 * 1000 }) { url ->
      if (!up) throw ApiException(429)
      when {
        "/v1/surf/spots/" in url -> surf
        "/v1/activities/" in url -> activities
        "/v1/point?" in url -> point
        else -> bathing
      }
    }
    reader.read("biarritz-plage-des-corsaires")
    up = false
    try {
      reader.read("biarritz-plage-des-corsaires")
      fail("a read where nothing answers fails")
    } catch (err: ApiException) {
      // expected
    }
    assertEquals("Plage des Corsaires", reader.saved("biarritz-plage-des-corsaires")!!.spot.name)
    reader.keepOnly(setOf("other-spot"))
    assertNull(reader.saved("biarritz-plage-des-corsaires"))
  }

  @Test
  fun `the secondary swell, the wind sea and the model of the waves are kept`() {
    // The Plage du Minou on 01/12/2026, its forecast alone (trimmed).
    val b = BeachParser.beach(BeachParser.keep(fixture("beach_minou_surf.json"), null, null, null, 1_796_130_069L)!!)!!
    val h = b.hours.first()
    assertEquals(0.12, h.secondarySwellM!!, 0.0)
    assertEquals(4.7, h.secondarySwellPeriodS!!, 0.0)
    assertEquals(161.0, h.secondarySwellFromDeg!!, 0.0)
    assertEquals(1.26, h.windWaveM!!, 0.0)
    assertEquals("MFWAM (Météo-France, Copernicus Marine), through Open-Meteo Marine", b.swellModel)
    // A recording of before has none of them: null, never zero.
    val old = BeachParser.beach(BeachParser.keep(surf, activities, point, bathing, 1_795_857_000L)!!)!!
    assertNull(old.hours.first().secondarySwellM)
    assertNull(old.hours.first().windWaveM)
  }

  @Test
  fun `three days of the forecast with the note of Vigie, the power and the angle of the swell`() {
    // The Plage des Corsaires on 20/12/2026 at 18 h 18 UTC, a swell of 6 m (trimmed).
    val now = 1_797_790_711L
    val b = BeachParser.beach(BeachParser.keep(fixture("beach_corsaires_surf_72h.json"), fixture("beach_corsaires_activities_72h.json"), null, null, now)!!)!!
    assertEquals(72, b.hours.size)
    val h = b.hours.first()
    assertEquals(1_797_789_600L, h.timeUtc)
    assertEquals(false, h.daylight)
    assertEquals(4.0, h.points!!, 0.0)
    assertEquals(8.0, h.outOf!!, 0.0)
    assertEquals(253.8, h.swellPowerKwM!!, 0.0)
    assertEquals(4.0, h.swellAngleDeg!!, 0.0)
    assertTrue(b.hours.any { it.daylight == true })
    // The high and low waters as far as the verdicts give them, with their coefficients.
    assertEquals(10, b.extremes.size)
    assertEquals(6, b.coefficients.size)
    // Without an answer of the point, no weather (and never an invented one).
    assertNull(b.weather)
  }

  @Test
  fun `the weather of the beach comes with its water, and stays an hour as the water does`() {
    val now = 1_797_790_711L
    val surf72 = fixture("beach_corsaires_surf_72h.json")
    val acts72 = fixture("beach_corsaires_activities_72h.json")
    val text = BeachParser.keep(surf72, acts72, fixture("beach_corsaires_point_72h.json"), null, now)!!
    val w = BeachParser.beach(text)!!.weather!!
    assertEquals(3600, w.utcOffsetS)
    assertEquals(13.4, w.tempC!!, 0.0)
    assertEquals(74.5, w.gustKmh!!, 0.0)
    assertEquals(72, w.hours.size)
    assertEquals(1_797_789_600L, w.hours.first().timeUtc)
    assertEquals(0.6, w.hours.first().precipMm!!, 0.0)
    assertEquals(97.0, w.hours.first().precipChancePct!!, 0.0)
    assertEquals(false, w.hours.first().isDay)
    assertEquals(90.4, w.hours.first().gustKmh!!, 0.0)
    assertEquals(7, w.days.size)
    assertTrue(w.credit!!.isNotEmpty())
    // Read again without the point (asked once an hour at most), the weather is the one read before.
    val again = BeachParser.keep(surf72, acts72, null, null, now + 600, previous = text)!!
    assertEquals(w, BeachParser.beach(again)!!.weather)
    // The hours kept are those of the ribbon, from the hour before.
    assertTrue(w.hours.all { it.timeUtc >= now - 3600 && it.timeUtc <= now + BeachParser.HOURS * 3600L })
  }

  @Test
  fun `a copy of the first version is read again from the network`() {
    // Kept before the note of Vigie and the third day: it would draw a ribbon of two days without its colours.
    val v1 = BeachParser.keep(surf, activities, point, bathing, t0)!!.replace("\"version\":2", "\"version\":1")
    assertNull(BeachParser.beach(v1))
    assertNull(BeachParser.readAt(v1, "water_utc"))
  }
}
