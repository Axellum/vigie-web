package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Marine
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.SnowLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawnScenesTest {
  /** 14:23 of a day, and the start of its hour. */
  private val now = 1_798_550_580L
  private val hour = now - Math.floorMod(now, 3600L)

  private fun at(ts: Long, code: Int?, mm: Double? = 0.0, temp: Double? = 7.0) = HourWeather(ts, temp, mm, windKmh = 20.0, gustKmh = null, windDeg = null, weatherCode = code, isDay = true)

  private fun point(hours: List<HourWeather>, code: Int? = null, readUtc: Long = now, rain: RainNowcast? = null, marine: Marine? = null) =
    PointNow(
      serverUtc = readUtc,
      utcOffsetS = 3600,
      provider = null,
      alertLevel = null,
      tempC = 9.0,
      feelsLikeC = null,
      windKmh = 32.0,
      gustKmh = null,
      windDeg = null,
      rain1hMm = null,
      weatherCode = code,
      days = emptyList(),
      hours = hours,
      rainSoon = rain,
      marine = marine,
    )

  private fun radar(mmH: Double) = RainNowcast(15, listOf(0.0, 0.0, 0.0, 0.0), wetNow = true, radarMmH = mmH, wetNowSource = "radar", radarUtc = now - 300)

  private fun snow(vararg levels: Pair<Int, Double>) = SnowDepth("Aravis", "2026-12-16", levels.map { SnowLevel(it.first, it.second, false) }, null, null)

  // ------------------------------------------------------------------------------------------------------------- the places

  @Test
  fun `a ski area is drawn by its id, the others keep their section`() {
    assertEquals("La chaîne des Aravis", DrawnScenes.mountainOf("ski-la-clusaz-74f9")?.subject)
    assertNull(DrawnScenes.mountainOf("ski-le-grand-bornand-0000"))
  }

  @Test
  fun `a beach is drawn at the places that stand on it`() {
    // The town of Étretat, 200 m from its sand; Le Tilleul - Antifer, the next beach, 2 km away; Yport, the next town.
    assertEquals("etretat", DrawnScenes.beachAt(49.707, 0.203)?.file)
    assertNull(DrawnScenes.beachAt(49.691, 0.187))
    assertNull(DrawnScenes.beachAt(49.739, 0.315))
  }

  // -------------------------------------------------------------------------------------------------------- what is asked

  @Test
  fun `the hour under way is drawn as it is now, another one at its middle`() {
    assertEquals(hour + 1200, DrawnScenes.instant(now, now))
    assertEquals(hour + 1200, DrawnScenes.instant(hour, now + 360))
    assertEquals(hour + 3600 + 1800, DrawnScenes.instant(hour + 3600, now))
  }

  @Test
  fun `the weather is that of the hour, and of now for the hour under way`() {
    val p = point(listOf(at(hour, 3), at(hour + 3600, 61, 1.2)), code = 0)
    assertEquals(SceneWeather(true, 0.05, 0.0, 0.0, storm = false, fog = false, windKmh = 32.0), DrawnScenes.weatherAt(p, now, now))
    assertEquals(SceneWeather(true, 0.95, 1.2, 0.0, storm = false, fog = false, windKmh = 20.0), DrawnScenes.weatherAt(p, hour + 3600, now))
    // Read more than an hour ago, « now » is no longer now.
    val old = point(listOf(at(hour, 3)), code = 0, readUtc = now - 4000)
    assertEquals(0.92, DrawnScenes.weatherAt(old, now, now).cloud, 0.0)
    assertEquals(SceneWeather.UNKNOWN, DrawnScenes.weatherAt(p, hour + 7200, now))
  }

  @Test
  fun `what the radar sees falling goes before a dry forecast, never the other way`() {
    val seen = DrawnScenes.weatherAt(point(listOf(at(hour, 1)), code = 1, rain = radar(2.4)), now, now)
    assertEquals(2.4, seen.rain, 0.0)
    assertEquals(0.95, seen.cloud, 0.0)
    val wet = DrawnScenes.weatherAt(point(listOf(at(hour, 61, 0.8)), code = 61, rain = radar(2.4)), now, now)
    assertEquals(0.8, wet.rain, 0.0)
    val later = point(listOf(at(hour, 1), at(hour + 3600, 1)), code = 1, rain = radar(2.4))
    assertEquals(0.0, DrawnScenes.weatherAt(later, hour + 3600, now).rain, 0.0)
    assertTrue(DrawnScenes.beachLine(later, now, now).startsWith("Il pleut · 9°"))
    assertTrue(DrawnScenes.beachLine(later, hour + 3600, now).startsWith("Peu nuageux · 7°"))
  }

  @Test
  fun `snow is drawn down to the lowest level that has some`() {
    val levels = snow(2476 to 153.0, 1500 to 31.0, 1200 to 8.0, 1031 to 0.0)
    assertEquals(1200.0, DrawnScenes.snowFromM(levels)!!, 0.0)
    assertEquals("Neige à partir de 1\u00A0200\u00A0m · modèle du 16 déc.", DrawnScenes.snowLine(levels, "modèle du 16 déc."))
    val bare = snow(2476 to 0.0, 1031 to 0.0)
    assertNull(DrawnScenes.snowFromM(bare))
    assertEquals("Pas de neige au sol", DrawnScenes.snowLine(bare, null))
    for (unknown in listOf(null, snow())) {
      assertNull(DrawnScenes.snowFromM(unknown))
      assertTrue(DrawnScenes.snowLine(unknown, null).startsWith("L’altitude de la neige n’est pas connue"))
    }
  }

  @Test
  fun `the waves are those of now, the sea of the other hours is said unknown`() {
    val sea = Marine(1.2, null, 7.4, null, null, null, null, null, null, null)
    val p = point(listOf(at(hour, 3), at(hour + 3600, 3)), code = 3, marine = sea)
    assertEquals(1.2 to 7.4, DrawnScenes.wavesAt(p, now, now))
    assertNull(DrawnScenes.wavesAt(p, hour + 3600, now))
    assertTrue(DrawnScenes.beachLine(p, now, now).endsWith("vagues 1,2\u00A0m, toutes les 7\u00A0s"))
    assertTrue(DrawnScenes.beachLine(p, hour + 3600, now).endsWith("mer : pas de prévision, dessinée calme"))
    assertNull(DrawnScenes.wavesAt(point(emptyList()), now, now))
  }

  @Test
  fun `the words are in English on a phone in English`() {
    LangRes.english()
    try {
      val place = DrawnScenes.mountainOf("ski-la-clusaz-74f9")!!
      assertEquals("The Aravis range, a drawing. Now", DrawnScenes.aria(place, "Now"))
      assertEquals("Relief: IGN", DrawnScenes.reliefCredit(place))
      assertEquals("Relief: IGN and SRTM", DrawnScenes.reliefCredit(DrawnScenes.BEACHES.single()))
      assertEquals("No snow on the ground", DrawnScenes.snowLine(snow(2476 to 0.0), null))
      assertEquals("Overcast · 7° · wind 20\u00A0km/h · sea: no forecast, drawn calm", DrawnScenes.beachLine(point(listOf(at(hour + 3600, 3))), hour + 3600, now))
    } finally {
      LangRes.french()
    }
  }

  // -------------------------------------------------------------------------------------------------------------- the size

  @Test
  fun `the layers are no larger than the drawing needs`() {
    assertEquals(760 to 475, DrawnScenes.pixels(380f, 2.625f))
    assertEquals(380 to 238, DrawnScenes.pixels(380f, 1f))
    // On a tablet the picture stops at 760 dp, and its layers at 1100 pixels.
    assertEquals(380f, DrawnScenes.width(380f), 0f)
    assertEquals(1100 to 688, DrawnScenes.pixels(DrawnScenes.width(1216f), 3f))
  }

  @Test
  fun `a colour seen through keeps its colour`() {
    assertEquals(0x80ffffff.toInt(), alpha(WHITE, 0.5))
    assertFalse(alpha(ink(0x102030), 0.0) == 0)
  }
}
