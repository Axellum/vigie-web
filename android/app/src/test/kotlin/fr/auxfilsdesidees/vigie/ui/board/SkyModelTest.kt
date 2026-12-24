package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.CodeHourly
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.MoonPass
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkyRain
import fr.auxfilsdesidees.vigie.data.SkyWind
import fr.auxfilsdesidees.vigie.data.StripStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The drawn sky of the Accueil follows the Home Assistant card's (its `skyModel`, `signOf`, `dropPlaces`, `moonShape` of
 * 2026-12-13): the same places for the drops, the same signs, the same sky. The expected places were computed with the card's own
 * code.
 */
class SkyModelTest {
  private val midnight = 1_795_737_600L // 27/11/2026 at 0 h UTC

  private fun point(lat: Double? = 44.84, lon: Double? = -0.58, passes: List<MoonPass> = emptyList(), codes: CodeHourly? = null) =
    PointNow(midnight + 11 * 3600, 3600, null, null, 12.0, 10.0, 20.0, 40.0, 270.0, 0.0, 3, emptyList(), lat = lat, lon = lon, moonPasses = passes, codeHourly = codes)

  @Test
  fun `the hashes are the card's`() {
    assertEquals(1_753_845_952L, skyHash(1))
    assertEquals(3_173_061_056L, skyHash(123_456))
    assertEquals(2_888_546_699L, seedHash(4242, 1, 2))
  }

  @Test
  fun `the drops fall in the card's places`() {
    val d1 = dropPlaces(60f, 11f, 9f, 6.5f, 75, 4242, 3.5f, 2.75f)
    val want1 = listOf(7.9725f to 0.605f, 25.77f to 0.291f, 34.095f to 0.754f, 44.1075f to 0.836f, 51.4425f to 0.564f)
    assertEquals(want1.size, d1.size)
    d1.forEachIndexed { i, q ->
      assertEquals(want1[i].first, q.x, 1e-3f)
      assertEquals(5.5f, q.y, 1e-3f)
      assertEquals(want1[i].second, q.d, 1e-3f)
    }
    val d2 = dropPlaces(30f, 10f, 6f, 5f, 55, 7, 2f, 2f)
    val want2 = listOf(Triple(8.79f, 2.5f, 0.777f), Triple(15.675f, 2.5f, 0.693f), Triple(27.705f, 2.5f, 0.591f), Triple(5.76f, 7.5f, 0.957f), Triple(18.72f, 7.5f, 0.832f), Triple(23.52f, 7.5f, 0.681f))
    assertEquals(want2.size, d2.size)
    d2.forEachIndexed { i, q ->
      assertEquals(want2[i].first, q.x, 1e-3f)
      assertEquals(want2[i].second, q.y, 1e-3f)
      assertEquals(want2[i].third, q.d, 1e-3f)
    }
    val flakes = signSeeds("snow", 2, 50f, 11f, 0.85f, 99)
    val want3 = listOf(5.741805f, 14.940335f, 23.931295f, 33.22239f, 42.580805f)
    assertEquals(want3.size, flakes.size)
    flakes.forEachIndexed { i, q -> assertEquals(want3[i], q.x, 1e-3f) }
    assertTrue(flakes.all { it.y == 5.5f && it.r == 0 })
  }

  @Test
  fun `what falls is what the code says, at least as strong as the rain measured`() {
    assertFalse(signOf(3, 0.0).shows)
    assertEquals("drizzle", signOf(53, 0.2).p)
    assertEquals(0, signOf(53, 0.2).k)
    // A light rain code with 5 mm in the hour: rain of level 3, drops of the heavy class (4 to 16 mm/h).
    val heavy = signOf(61, 5.0)
    assertEquals("rain", heavy.p)
    assertEquals(3, heavy.n)
    assertEquals(3, heavy.k)
    // Rain measured without a code is rain; fog and a storm's bolt from the code.
    assertEquals("rain", signOf(null, 0.5).p)
    assertTrue(signOf(45, null).fog)
    assertTrue(signOf(95, 1.0).bolt)
    assertEquals("hail", signOf(99, null).p)
  }

  @Test
  fun `the sky is grey under a cover, blue in the sun, night out of the day`() {
    val t0 = midnight + 11 * 3600
    val cloudy = (0 until 30).associate { midnight + it * 3600L to HomeBoard.Sky(0.0, 0.0, 1.0, null) }
    val m = SkyModel.of(point(), cloudy, t0, t0 + 12 * 3600)!!
    // Noon at Bordeaux: daylight, full dawn; a sky covered low has little sun.
    assertEquals(1.0, m.dawn(midnight + 12 * 3600.0), 1e-9)
    assertTrue(m.share(midnight + 12 * 3600.0) < 0.2)
    assertTrue(m.arc(midnight + 12 * 3600.0) > 0.9)
    // 22 h at the place (21 h UTC): night, and dark enough for the stars.
    assertEquals(0.0, m.dawn(midnight + 21 * 3600.0), 1e-9)
    assertTrue(m.dark(midnight + 21 * 3600.0))
    assertEquals(-1.0, m.arc(midnight + 21 * 3600.0), 1e-9)
    // No sky without the place.
    assertNull(SkyModel.of(point(lat = null), cloudy, t0, t0 + 3600))
  }

  @Test
  fun `the moon follows its passes, lit on the side the API gives`() {
    val pass = MoonPass(riseUtc = midnight, transitUtc = midnight + 6 * 3600, setUtc = midnight + 16 * 3600, illuminated = 0.4, waxing = true, brightLimbDeg = 250.0)
    val arc = moonArcs(listOf(pass, pass.copy(riseUtc = null))).single()
    assertEquals(0.0, moonShape(arc, midnight.toDouble()), 1e-9)
    assertEquals(1.0, moonShape(arc, midnight + 6 * 3600.0), 1e-9)
    // Two half parabolas: 3 hours before the top is a quarter down, 5 hours after it too.
    assertEquals(0.75, moonShape(arc, midnight + 3 * 3600.0), 1e-9)
    assertEquals(0.75, moonShape(arc, midnight + 11 * 3600.0), 1e-9)
    // The API says the lit limb is at 250°: lit on the left, though the moon grows.
    assertFalse(moonRight(point(passes = listOf(pass)), midnight + 5 * 3600, waxing = true))
    // Without it, a waxing moon is lit on the right north of the equator, on the left south of it.
    assertTrue(moonRight(point(), midnight, waxing = true))
    assertFalse(moonRight(point(lat = -33.9), midnight, waxing = true))
  }

  @Test
  fun `the code of each hour comes from code_hourly`() {
    val p = point(codes = CodeHourly(midnight + 11 * 3600, 60, listOf(61, null, 95)))
    val c = hourCodes(p, midnight + 11 * 3600)
    assertEquals(61, c[midnight + 11 * 3600]?.code)
    assertNull(c[midnight + 12 * 3600]?.code)
    assertEquals(95, c[midnight + 13 * 3600]?.code)
  }

  @Test
  fun `the rain of the days by 3 hours, the wind by its force`() {
    val list = listOf(RainSpan(0, 3600, 1.0), RainSpan(3600, 7200, 3.0), RainSpan(10_800, 14_400, 2.0))
    assertEquals(listOf(RainSpan(0, 10_800, 2.0), RainSpan(10_800, 21_600, 2.0)), byThree(list, 0))
    assertEquals(windForce(0.0), windForce(19.9))
    assertTrue(windForce(85.0) != windForce(55.0))
    assertEquals(skyRainColour(0.1), skyRainColour(0.0))
  }

  @Test
  fun `the layer of the drops holds every drop at every moment of its fall`() {
    assertNull(fallBand(emptyList()))
    assertNull(fallBand(listOf(emptyList(), emptyList())))
    val tone = SkyColours.drizzle
    val high = Fall(10f, 30f, 2, 2.5f, tone, 0.3f, 40f, false)
    val low = Fall(50f, 52f, 0, 1.05f, tone, 0.7f, 18f, true)
    val band = fallBand(listOf(listOf(high), listOf(low)))!!
    // A drop reaches 1.75 r over its point and 1.55 r under it (its rim 0.35 dp more), from its row down to its ground.
    for (f in listOf(high, low)) {
      assertTrue(band.start <= f.y - 1.75f * f.r - 0.35f)
      assertTrue(band.endInclusive >= f.y + f.dist + 1.55f * f.r + 0.35f)
    }
    assertEquals(30f - 2 * 2.5f - 1, band.start)
    assertEquals(30f + 40f + 2 * 2.5f + 1, band.endInclusive)
  }

  @Test
  fun `the drawn sky is kept with its rain, its wind and its motion, their defaults not written`() {
    val l = HomeLook(hours = StripStyle.Sky, skyRain = SkyRain.Columns, skyWind = SkyWind.Line, skyAnimation = true)
    val text = HomeLook.encode(l)
    assertEquals(l, HomeLook.decode(text))
    assertTrue(l.drawsSky)
    assertTrue(text.contains("\"sky_rain\":\"columns\"") && text.contains("\"sky_animation\":true"))
    val plain = HomeLook.encode(HomeLook(days = StripStyle.Sky))
    assertFalse(listOf("sky_rain", "sky_wind", "sky_animation").any { plain.contains(it) })
    assertNotNull(StripStyle.of("sky"))
  }
}
