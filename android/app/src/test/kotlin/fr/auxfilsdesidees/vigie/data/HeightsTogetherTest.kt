package fr.auxfilsdesidees.vigie.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The top and the foot of an area in one read of `/v1/points` at their altitudes (vigie-api #460): the answer split into the two
 * texts of `/v1/point?elevation=` the app keeps, one turn at the gate, and a server that does not take the altitude said so.
 * Made-up area and answers, in the shape of the API's.
 */
class HeightsTogetherTest {
  private class Memory : Shelf {
    val texts = linkedMapOf<String, String>()

    override fun read(name: String) = texts[name]

    override fun write(name: String, text: String) {
      texts[name] = text
    }

    override fun delete(name: String) {
      texts.remove(name)
    }

    override fun names() = texts.keys.toList()
  }

  private val area = SkiArea("ski-test-area", "Domaine d'essai", 45.25, 6.74, 3.0, footM = 1850, topM = 2750, lifts = 12)

  /** [tempHourly]: true for a series, null for `"temp_hourly": null`, false for no key (a server before vigie-api #466). */
  private fun place(temp: Double, elevation: Int?, current: Boolean = true, tempHourly: Boolean? = true): String =
    """{"lat":45.25,"lon":6.74,"utc_offset_s":3600,"weather_provider":"Météo-France (AROME, ARPEGE)","fallback_used":false,
    "current":${if (current) """{"temp_c":$temp,"feels_like_c":${temp - 6},"wind_kmh":30.0,"gust_kmh":55.0,"wind_deg":300,"weather_code":71}""" else "null"},
    "rain_nowcast":null,
    "hourly":${if (current) """[{"time_utc":1792000800,"temp_c":$temp,"precipitation_mm":0.4,"weather_code":71,"is_day":true,"cloud_cover_pct":90,"freezing_level_m":1500${if (elevation != null) ""","cloud_low_pct":80""" else ""}}]""" else "[]"},
    "medium_hourly":null,
    "daily":${if (current) """[{"date":"2026-12-22","code":71,"tmin":${temp - 3},"tmax":${temp + 2},"snowfall_cm":6.0}]""" else "[]"}${
      when {
        elevation == null || tempHourly == false -> ""
        current && tempHourly == true -> ""","temp_hourly":{"start_utc":1792000800,"interval_minutes":60,"temp_c":[$temp,${temp - 0.5}],"seams_utc":[]}"""
        else -> ""","temp_hourly":null"""
      }
    }${if (elevation != null) ""","elevation_m":$elevation""" else ""}}"""

  private fun answer(vararg places: String) =
    """{"version":"1.0","server_utc":1792000000,"hours":72,"days":14,"places":[${places.joinToString(",")}],"attribution":"Météo-France, Open-Meteo"}"""

  private val both = answer(place(-6.1, 2750), place(1.2, 1850))

  @Test
  fun `the answer is split into the two points the page reads, at their heights`() {
    val (top, foot) = VigieParser.pointsAtHeights(both, listOf(2750, 1850))!!.map { VigieParser.point(it!!) }
    assertEquals(2750.0, top.elevationM!!, 0.0)
    assertEquals(1850.0, foot.elevationM!!, 0.0)
    assertEquals(-6.1, top.tempC!!, 0.0)
    assertEquals(1.2, foot.tempC!!, 0.0)
    assertEquals(-12.1, top.feelsLikeC!!, 1e-9)
    assertEquals(80.0, top.hours.single().cloudLowPct!!, 0.0)
    assertEquals(1500.0, foot.hours.single().freezingLevelM!!, 0.0)
    assertEquals(6.0, top.days.single().snowfallCm!!, 0.0)
    assertEquals(1_792_000_000L, top.serverUtc)
    assertEquals(3600, foot.utcOffsetS)
    assertEquals("Météo-France (AROME, ARPEGE)", top.provider)
    // The credit is the answer's, one for its two places.
    assertEquals("Météo-France, Open-Meteo", top.weatherAttribution)
    assertEquals("Météo-France, Open-Meteo", foot.weatherAttribution)
    assertEquals(45.25, top.lat!!, 0.0)
    // The hour by hour temperature the curve of the days at the top draws (vigie-api #466), as /v1/point gives it.
    assertEquals(listOf(-6.1, -6.6), top.tempHourly!!.tempC)
    assertEquals(1_792_000_800L, foot.tempHourly!!.startUtc)
  }

  @Test
  fun `an answer without the hour by hour temperature is not taken for the heights`() {
    // A server with the altitudes (vigie-api #460) but before #466: the top would lose the curve of its days.
    assertNull(VigieParser.pointsAtHeights(answer(place(-6.1, 2750, tempHourly = false), place(1.2, 1850)), listOf(2750, 1850)))
    // An end the server could not read has temp_hourly null, as the API writes it: the other end is still taken.
    val ends = VigieParser.pointsAtHeights(answer(place(-6.1, 2750), place(0.0, 1850, current = false)), listOf(2750, 1850))!!
    assertNotNull(ends[0])
    assertNull(ends[1])
    // An end not read is looked at for its weather first: without the key, it does not make the other end refused.
    val unread = VigieParser.pointsAtHeights(answer(place(-6.1, 2750), place(0.0, 1850, current = false, tempHourly = false)), listOf(2750, 1850))!!
    assertNotNull(unread[0])
    assertNull(unread[1])
  }

  @Test
  fun `an end read whose hour by hour temperature is null is taken, without the curve`() {
    // vigie-api #466 writes null when no provider gave hourly temperatures: that server takes the heights all the same.
    val ends = VigieParser.pointsAtHeights(answer(place(-6.1, 2750, tempHourly = null), place(1.2, 1850)), listOf(2750, 1850))!!
    val top = VigieParser.point(ends[0]!!)
    assertEquals(-6.1, top.tempC!!, 0.0)
    assertNull(top.tempHourly)
    assertNotNull(VigieParser.point(ends[1]!!).tempHourly)
  }

  @Test
  fun `an end the server could not read is not read, the other is`() {
    val ends = VigieParser.pointsAtHeights(answer(place(-6.1, 2750), place(0.0, 1850, current = false)), listOf(2750, 1850))!!
    assertNotNull(ends[0])
    assertNull(ends[1])
  }

  @Test
  fun `an answer without the heights asked is not taken for them`() {
    // A server that does not take the altitude would give the weather of the forecast cell: no elevation_m.
    assertNull(VigieParser.pointsAtHeights(answer(place(-6.1, null), place(1.2, null)), listOf(2750, 1850)))
    // Snapped to 50 m by the API: 2 750 asked, 2 750 or 2 700 given is it; 2 000 is not.
    assertNotNull(VigieParser.pointsAtHeights(answer(place(-6.1, 2700), place(1.2, 1850)), listOf(2730, 1850)))
    assertNull(VigieParser.pointsAtHeights(answer(place(-6.1, 2000), place(1.2, 1850)), listOf(2750, 1850)))
    // One place for two heights.
    assertNull(VigieParser.pointsAtHeights(answer(place(-6.1, 2750)), listOf(2750, 1850)))
    try {
      VigieParser.pointsAtHeights("""{"detail":"down"}""", listOf(2750, 1850))
      fail("not an answer of /v1/points")
    } catch (err: IllegalArgumentException) {
      // a failed read, tried again
    }
  }

  @Test
  fun `the two heights are asked at the point of the list`() {
    assertEquals(
      "https://api.test/v1/points?at=45.2500,6.7400,2750&at=45.2500,6.7400,1850&hours=72&days=14", // vie-privee-ok: made-up point
      NearbyReader.heights("https://api.test", area, 2750, 1850),
    )
  }

  @Test
  fun `one read takes one turn at the gate and keeps each end under its own name`() = runTest {
    var now = 1_000_000L
    val shelf = Memory()
    val asked = mutableListOf<String>()
    val gate = PointGate(max = 2, clock = { now }, sleep = { ms -> now += ms })
    val reader =
      NearbyReader("https://api", shelf, gate, clock = { now }, fetch = { url -> asked += url; if ("/v1/points?" in url) both else "{}" })
    val top = NearbyReader.height("https://api", area, 2750)
    val foot = NearbyReader.height("https://api", area, 1850)
    val (t, f) = reader.readHeights(top, foot, 2750, 1850, NearbyReader.heights("https://api", area, 2750, 1850))!!
    assertEquals(listOf(NearbyReader.heights("https://api", area, 2750, 1850)), asked)
    assertEquals(1000L, t!!.readUtc)
    assertEquals(t, reader.saved(top.first))
    assertEquals(f, reader.saved(foot.first))
    assertEquals(-6.1, VigieParser.point(reader.saved(top.first)!!.text).tempC!!, 0.0)
    assertEquals(1.2, VigieParser.point(reader.saved(foot.first)!!.text).tempC!!, 0.0)
    assertTrue(reader.readsHeightsTogether)
    // The gate holds two a minute: the read of the two heights took one turn, one `/v1/point` still goes at once, the next waits.
    val sea = "sea" to "https://api/v1/point?lat=45.25&lon=6.74"
    reader.read(sea.first, sea.second)
    assertEquals(1_000_000L, now)
    reader.read(sea.first, sea.second)
    assertEquals(1_060_000L, now)
  }

  @Test
  fun `a server that refuses the third number is said not to take the heights`() = runTest {
    var calls = 0
    val reader = NearbyReader("https://api", fetch = { calls++; throw ApiException(422) })
    val got = reader.readHeights(NearbyReader.height("https://api", area, 2750), NearbyReader.height("https://api", area, 1850), 2750, 1850, "https://api/v1/points?x")
    assertNull(got)
    assertEquals(1, calls)
    assertFalse(reader.readsHeightsTogether)
  }

  @Test
  fun `a server that fails is not taken for one without the heights`() = runTest {
    val reader = NearbyReader("https://api", fetch = { throw ApiException(502) })
    try {
      reader.readHeights(NearbyReader.height("https://api", area, 2750), NearbyReader.height("https://api", area, 1850), 2750, 1850, "https://api/v1/points?x")
      fail("a 502 is a failed read")
    } catch (err: ApiException) {
      assertEquals(502, err.status)
    }
    assertTrue(reader.readsHeightsTogether)
  }
}
