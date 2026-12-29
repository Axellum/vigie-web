package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachSpot
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Marine
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.SnowLevel
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    // Two areas under the same mountain.
    assertEquals("chamonix", DrawnScenes.mountainOf("ski-brevent-flegere-chamonix-b29b")?.file)
    assertEquals("chamonix", DrawnScenes.mountainOf("ski-aiguille-du-midi-chamonix-5b6c")?.file)
    assertNull(DrawnScenes.mountainOf("ski-les-grands-montets-2b69"))
    assertNull(DrawnScenes.mountainOf("ski-le-grand-bornand-0000"))
  }

  @Test
  fun `a beach is drawn at the places that stand on it`() {
    // The town of Étretat, 200 m from its sand; Le Tilleul - Antifer, the next beach, 2 km away; Yport, the next town.
    assertEquals("etretat", DrawnScenes.beachAt(49.707, 0.203)?.file)
    assertNull(DrawnScenes.beachAt(49.691, 0.187))
    assertNull(DrawnScenes.beachAt(49.739, 0.315))
    // Both ends of a long beach; the next spot along the coast has its own sand.
    assertEquals("biarritz", DrawnScenes.beachAt(43.489, -1.556)?.file)
    assertEquals("biarritz", DrawnScenes.beachAt(43.483, -1.559)?.file)
    assertNull(DrawnScenes.beachAt(43.477, -1.568))
    assertNull("Tanchet", DrawnScenes.beachAt(46.480, -1.761))
    // One drawing for a place, whatever the order of the list.
    assertEquals(DrawnScenes.BEACHES.map { it.file }, DrawnScenes.BEACHES.map { b -> b.sites.first().let { DrawnScenes.beachAt(it.lat, it.lon)?.file } })
  }

  @Test
  fun `the page of a beach of the list has its own drawing, not that of the sand beside it`() {
    assertEquals("hossegor", DrawnScenes.beachListed(43.662, -1.444)?.file)
    assertNull("Plage Sud", DrawnScenes.beachListed(43.660, -1.444))
    assertEquals("palombaggia", DrawnScenes.beachListed(41.558, 9.325)?.file)
    assertNull("Port-Pin", DrawnScenes.beachListed(43.204, 5.511))
    assertNull("no beach of the list there", DrawnScenes.beachListed(49.708, 0.201))
  }

  @Test
  fun `a beach drawn has the waves of its own sea, not those of the nearest beach of the town`() {
    val ocean = NearBeach("ocean", "Plage Centrale", 43.662, -1.444, sea = true, distanceKm = 0.6, openSea = true)
    val lake = NearBeach("lake", "Plage du Parc", 43.662, -1.429, sea = true, distanceKm = 0.4, openSea = false)
    val hossegor = DrawnScenes.beachAt(43.664, -1.437)!!
    assertTrue(DrawnScenes.onOpenSea(hossegor, listOf(lake, ocean), nearestIsCalm = true))
    val cove = NearBeach("cove", "Calanque d’En-Vau", 43.202, 5.498, sea = true, distanceKm = 0.1, openSea = false)
    assertFalse(DrawnScenes.onOpenSea(DrawnScenes.beachAt(43.202, 5.499)!!, listOf(cove), nearestIsCalm = true))
    // Not in the list: as the nearest one.
    val etretat = DrawnScenes.beachAt(49.707, 0.203)!!
    assertTrue(DrawnScenes.onOpenSea(etretat, listOf(lake), nearestIsCalm = false))
    assertFalse(DrawnScenes.onOpenSea(etretat, emptyList(), nearestIsCalm = true))
  }

  private val spotBeach =
    Beach(
      BeachSpot("s", "Plage", null, 43.665, -1.443, null, null, null),
      hasForecast = true,
      hasActivities = false,
      hours = listOf(seaHour(hour, 1.3), seaHour(hour + 3600, null)),
      activities = emptyList(),
      extremes = emptyList(),
      coefficients = emptyList(),
      sun = emptyList(),
      waterC = null,
      bathing = null,
      forecastCredit = null,
      activitiesCredit = null,
      waterCredit = null,
      readUtc = now,
    )

  @Test
  fun `the drawing of a surf spot has the sea of the hour of its page`() {
    val ask = DrawnScenes.spotAsk(spotBeach, now, now, 3600)
    assertEquals(hour + 1200, ask.t)
    assertEquals(1.3, ask.waveM!!, 0.0)
    assertEquals(9.2, ask.periodS!!, 0.0)
    assertNull(DrawnScenes.spotLine(ask))
    val later = DrawnScenes.spotAsk(spotBeach, hour + 3600, now, 3600)
    assertEquals(hour + 3600 + 1800, later.t)
    assertNull(later.waveM)
    assertEquals("Mer\u00A0: pas de prévision, dessinée calme", DrawnScenes.spotLine(later))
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
    assertTrue(DrawnScenes.beachLine(later, now, now, SpotWaves.None).startsWith("Il pleut · 9°"))
    assertTrue(DrawnScenes.beachLine(later, hour + 3600, now, SpotWaves.None).startsWith("Peu nuageux · 7°"))
  }

  // ------------------------------------------------------------------------------------------ what falls on a mountain drawn

  /** An hour of the section of an area: the code, the temperature and the precipitation of its top, then of its foot. */
  private fun section(top: Triple<Int?, Double?, Double?>, foot: Triple<Int?, Double?, Double?>, ts: Long = hour + 3600) =
    MountainSection.Hour(ts, top.second, foot.second, null, null, 10.0, 20.0, 45.0, listOfNotNull(top.third, foot.third).maxOrNull(), true, 50.0, 10.0, null, top.first, foot.first, top.third, foot.third)

  private val footRead = point(listOf(at(hour, 3), at(hour + 3600, 3)))

  private fun drawnOn(h: MountainSection.Hour, atFoot: Boolean = true) = DrawnScenes.mountainWeather(footRead, h, atFoot, now)

  @Test
  fun `the mountain is drawn under what its page says falls at its foot, not under the code of the hour`() {
    // Three hours of real forecasts whose code said another thing than the sentence of the page.
    val brevent = section(Triple(73, -7.0, 1.0), Triple(55, 0.5, 1.0))
    assertEquals("Neige jusqu’au pied", MountainSection.phase(brevent))
    assertEquals(1.0 to 0.0, drawnOn(brevent).let { it.snow to it.rain })
    assertEquals("Neige", DrawnScenes.mountainWords(brevent, atFoot = true))

    val clusaz = section(Triple(73, -4.0, 2.7), Triple(71, 3.1, 2.7))
    assertEquals("Neige en haut, pluie au pied", MountainSection.phase(clusaz))
    assertEquals(0.0 to 2.7, drawnOn(clusaz).let { it.snow to it.rain })
    assertEquals("Pluie", DrawnScenes.mountainWords(clusaz, atFoot = true))
    // Both ends are known, for a drawing that would show them apart.
    assertEquals(MountainSection.Ends(MountainSection.Fallen(2.7, snow = true), MountainSection.Fallen(2.7, snow = false)), MountainSection.falling(clusaz))

    val gavarnie = section(Triple(0, -9.0, 0.0), Triple(0, -5.2, 0.2))
    assertEquals("Neige au pied", MountainSection.phase(gavarnie))
    // The least snow drawn, under clouds: snow does not fall from a clear sky.
    assertEquals(SceneWeather(true, 0.95, 0.0, 0.5, storm = false, fog = false, windKmh = 20.0), drawnOn(gavarnie))
    assertEquals("Neige", DrawnScenes.mountainWords(gavarnie, atFoot = true))
  }

  @Test
  fun `no hour is drawn, coloured or told against the sentence of its page`() {
    val codes = listOf(null, 0, 3, 45, 51, 55, 61, 66, 71, 75, 80, 85, 95)
    val temps = listOf(null, -8.0, 0.0, 0.5, 1.0, 1.1, 2.9, 3.0, 3.1, 9.0)
    val rains = listOf(null, 0.0, 0.05, 0.1, 2.7)
    val snowWords = codes.filter(SceneWeather::snows).map { Words.weather(it) } + "Neige"
    val rainWords = codes.filter { SceneWeather.falls(it) && !SceneWeather.snows(it) }.map { Words.weather(it) } + "Pluie"
    val ends = codes.flatMap { c -> temps.flatMap { t -> rains.map { mm -> Triple(c, t, mm) } } }
    var told = 0
    // Every foot, under a top of each kind: snow, rain, dry, unknown.
    for (top in listOf(Triple(73, -7.0, 1.5), Triple(61, 5.0, 1.5), Triple(3, -7.0, 0.0), Triple(null, null, null), Triple(null, null, 1.5)))
      for (foot in ends) {
        val h = section(top, foot)
        val drawn = drawnOn(h)
        val words = DrawnScenes.mountainWords(h, atFoot = true)
        val under = MountainSection.falls(h)?.under
        val fallsAs = if (drawn.snow > 0) "snow" else if (drawn.rain > 0) "rain" else null
        val saidAs = if (words in snowWords) "snow" else if (words in rainWords) "rain" else null
        val expected = when (under) {
          MountainSection.Fall.FLAKES -> "snow"
          MountainSection.Fall.MIXED, MountainSection.Fall.DROPS -> "rain"
          null -> null
        }
        assertEquals("drawn, $h", expected, fallsAs)
        // A storm is always said; its word tells nothing of rain or snow.
        if (!SceneWeather.storms(foot.first)) assertEquals("told « $words », $h", expected, saidAs)
        else if (h.footMm != null) assertTrue("told « $words », $h", words.startsWith("Orage"))
        when (val phase = MountainSection.phase(h)) {
          "Neige jusqu’au pied", "Neige au pied" -> assertEquals("$phase, $h", "snow", fallsAs)
          "Neige en haut, pluie au pied", "Pluie jusqu’en haut", "Pluie au pied" -> assertEquals("$phase, $h", "rain", fallsAs)
          "Neige en haut", "Pluie en haut" -> assertNull("$phase, $h", fallsAs)
          else -> assertNull(phase)
        }
        if (MountainSection.phase(h) != null) told++
        // The bar of the hour in the ribbon: what falls at the top, or at the foot where only the foot is wet.
        val bar = MountainSection.ribbon(listOf(h, h.copy(ts = h.ts + 3600, mm = null)), now, 3600, 1000, 2000, 300f)!!.bars.firstOrNull()
        val above = MountainSection.falls(h)?.above
        if (above != null) assertEquals("bar, $h", above == MountainSection.Fall.FLAKES, bar!!.snow)
        else if (under != null) assertEquals("bar, $h", under == MountainSection.Fall.FLAKES, bar!!.snow)
      }
    assertTrue("$told hours with a sentence", told > 500)
  }

  @Test
  fun `snow on the summits alone is drawn over the rain or the dry sky of the village`() {
    val footM = 1031
    val topM = 2476
    fun above(h: MountainSection.Hour?, atFoot: Boolean = true) = DrawnScenes.snowAbove(h, atFoot, footM, topM)
    val clusaz = section(Triple(73, -4.0, 2.7), Triple(71, 3.1, 1.2))
    // No isotherm known: half way up.
    assertEquals(SnowAbove(2.7, (footM + topM) / 2.0), above(clusaz))
    // One that cuts the slope: there, as in the section under the drawing.
    val cut = clusaz.copy(iso = NearbyBoard.isoOf(1540.0, -4.0, topM.toDouble(), 3.1, footM.toDouble()))
    assertEquals(1540.0, above(cut)!!.fromM, 0.0)
    assertEquals(MountainSection.span(footM, topM).y(1540.0, 262f), MountainSection.splitY(cut, MountainSection.span(footM, topM), footM, topM, 262f), 1e-4f)
    // One the ends contradict, or an inversion: half way up again.
    assertEquals((footM + topM) / 2.0, above(clusaz.copy(iso = NearbyBoard.Iso(NearbyBoard.IsoKind.BELOW, footM.toDouble())))!!.fromM, 0.0)
    assertEquals((footM + topM) / 2.0, above(cut.copy(iso = cut.iso!!.copy(inversion = true)))!!.fromM, 0.0)

    // The village keeps its rain, its sky and its light: the snow of the heights is only added.
    val plain = drawnOn(cut)
    val both = DrawnScenes.mountainWeather(footRead, cut, atFoot = true, now, above(cut))
    assertEquals(plain.copy(snowAbove = above(cut)), both)
    assertEquals(1.2 to 0.0, both.rain to both.snow)
    val t = java.time.OffsetDateTime.parse("2026-12-29T12:30:00+01:00").toEpochSecond()
    for (at in listOf(t, t + 9 * 3600)) assertEquals(momentOf(45.9, 6.4, at, 3600, plain).light, momentOf(45.9, 6.4, at, 3600, both).light)
    assertEquals("Neige en haut, pluie au pied", DrawnScenes.mountainWords(cut, atFoot = true, above(cut)))

    val dry = section(Triple(73, -7.0, 0.2), Triple(3, 4.0, 0.0))
    assertEquals("Neige en haut", MountainSection.phase(dry))
    assertEquals("the least snow drawn", 0.5, above(dry)!!.mm, 0.0)
    assertEquals("Couvert, neige en haut", DrawnScenes.mountainWords(dry, atFoot = true, above(dry)))
    assertEquals(0.0 to 0.0, DrawnScenes.mountainWeather(footRead, dry, atFoot = true, now, above(dry)).let { it.rain to it.snow })
  }

  @Test
  fun `where the same falls on the whole mountain, or no snow on its top alone, its drawing does not change`() {
    val snow = Triple(73, -7.0, 1.5)
    val rain = Triple(61, 5.0, 1.5)
    val none = Triple(3, -7.0, 0.0)
    val same =
      mapOf(
        "Neige jusqu’au pied" to section(snow, snow),
        "Pluie jusqu’en haut" to section(rain, rain),
        "Neige au pied" to section(none, snow),
        "Pluie au pied" to section(none, rain),
        "Pluie en haut" to section(rain, none),
        null to section(none, none),
      )
    for ((said, h) in same) {
      assertEquals(said, MountainSection.phase(h))
      assertNull(said, DrawnScenes.snowAbove(h, atFoot = true, 1031, 2476))
      assertEquals(DrawnScenes.mountainWords(h, atFoot = true), DrawnScenes.mountainWords(h, atFoot = true, null))
    }
    // An end not read yet, an unknown height, no hour: nothing is told apart.
    val both = section(snow, rain)
    assertNull(DrawnScenes.snowAbove(both, atFoot = false, 1031, 2476))
    assertNull(DrawnScenes.snowAbove(both, atFoot = true, null, 2476))
    assertNull(DrawnScenes.snowAbove(null, atFoot = true, 1031, 2476))
  }

  @Test
  fun `the snow of the heights comes, goes and moves with the hours`() {
    fun at(above: SnowAbove?, rain: Double) = momentOf(45.9, 6.4, now, 3600, SceneWeather.of(61, rain, 10.0).copy(snowAbove = above))
    val low = at(SnowAbove(2.0, 1400.0), 1.0)
    val high = at(SnowAbove(4.0, 2000.0), 3.0)
    val without = at(null, 1.0)
    assertEquals(SnowAbove(2.5, 1550.0), between(45.9, 6.4, low, high, 0.25).weather.snowAbove)
    // To an hour without it, or from one: where it was, less and less, or more and more.
    assertEquals(SnowAbove(2.0, 1400.0, 0.75), between(45.9, 6.4, low, without, 0.25).weather.snowAbove)
    assertEquals(SnowAbove(4.0, 2000.0, 0.25), between(45.9, 6.4, without, high, 0.25).weather.snowAbove)
    assertNull(between(45.9, 6.4, without, without, 0.25).weather.snowAbove)
    assertEquals(low, between(45.9, 6.4, low, high, 0.0))
    assertEquals(high, between(45.9, 6.4, low, high, 1.0))
  }

  @Test
  fun `until the foot is read the mountain has the weather of its top, and an hour without a forecast says so`() {
    val h = section(Triple(73, -7.0, 1.5), Triple(null, null, null))
    assertEquals(1.5, drawnOn(h, atFoot = false).snow, 0.0)
    assertEquals(Words.weather(73), DrawnScenes.mountainWords(h, atFoot = false))
    assertEquals(SceneWeather.UNKNOWN, DrawnScenes.mountainWeather(footRead, null, atFoot = true, now))
    assertEquals("Ciel non connu", DrawnScenes.mountainWords(null, atFoot = true))
    // A code of rain in a dry hour: the page says nothing falls.
    assertEquals("Couvert", DrawnScenes.mountainWords(section(Triple(3, -7.0, 0.0), Triple(61, 4.0, 0.0)), atFoot = true))
  }

  @Test
  fun `snow is drawn down to the lowest level that has some`() {
    val levels = snow(2476 to 153.0, 1500 to 31.0, 1200 to 8.0, 1031 to 0.0)
    assertEquals(1200.0, DrawnScenes.snowFromM(levels)!!, 0.0)
    assertEquals("Neige à partir de 1\u00A0200\u00A0m · modèle du 16 déc.", line(levels, dated = "modèle du 16 déc."))
    val bare = snow(2476 to 0.0, 1031 to 0.0)
    assertNull(DrawnScenes.snowFromM(bare))
    assertEquals("Pas de neige au sol", line(bare))
    for (unknown in listOf(null, snow())) {
      assertNull(DrawnScenes.snowFromM(unknown))
      assertTrue(line(unknown).startsWith("L’altitude de la neige n’est pas connue"))
    }
  }

  private fun line(snow: SnowDepth?, below: SnowDepth? = null, area: String = "ski-gavarnie-gedre-ec30", footM: Int = 1817, dated: String? = null) =
    DrawnScenes.snowLine(DrawnScenes.mountainOf(area)!!, snow, below, DrawnScenes.askedBelow(area, footM, snow) != null, dated)

  @Test
  fun `the snow is read once more down to a village under the foot of its area`() {
    // Gavarnie: its slopes start at 1817 m, its village is at 1365 m.
    val gavarnie = "ski-gavarnie-gedre-ec30"
    val slopes = snow(2095 to 13.0, 1817 to 4.0)
    assertEquals(1365, DrawnScenes.askedBelow(gavarnie, 1817, slopes))
    assertNull("no snow at the foot", DrawnScenes.askedBelow(gavarnie, 1817, snow(2095 to 13.0, 1817 to 0.0)))
    assertNull("not read", DrawnScenes.askedBelow(gavarnie, 1817, null))
    assertNull("the village is higher than the foot", DrawnScenes.askedBelow("ski-la-grave-bc6c", 1456, snow(3545 to 193.0, 1456 to 8.0)))
    assertNull("not drawn", DrawnScenes.askedBelow("ski-le-grand-bornand-0000", 1000, slopes))
    val below = snow(2095 to 13.0, 1800 to 3.0, 1500 to 0.0, 1365 to 0.0)
    assertEquals(1800.0, DrawnScenes.snowFromM(slopes, below)!!, 0.0)
    assertEquals("Neige à partir de 1\u00A0800\u00A0m", line(slopes, below))
    // What lies under the foot was not read: said, not guessed.
    assertEquals(1817.0, DrawnScenes.snowFromM(slopes)!!, 0.0)
    assertEquals("Neige dès 1\u00A0817\u00A0m\u00A0; plus bas, pas de donnée", line(slopes))
  }

  @Test
  fun `a massif without snow depths says so, whatever the day`() {
    val sancy = "ski-le-grand-sancy-6945"
    assertEquals("Vigie n’a pas la hauteur de neige de ce massif\u00A0: le dessin n’en montre pas.", line(null, area = sancy, footM = 1225))
    assertEquals("Neige à partir de 1\u00A0500\u00A0m", line(snow(1832 to 20.0, 1500 to 4.0, 1225 to 0.0), area = sancy, footM = 1225))
  }

  @Test
  fun `the trees have their leaves from mid-April to the end of October`() {
    fun day(iso: String) = java.time.LocalDate.parse(iso).toEpochDay() * 86_400 + 43_200
    assertFalse(leaves(day("2026-04-14")))
    assertTrue(leaves(day("2026-04-15")))
    assertTrue(leaves(day("2026-10-31")))
    assertFalse(leaves(day("2026-11-01")))
  }

  private val sea = Marine(1.4, null, 7.4, null, null, null, null, null, null, null)
  private val hours = listOf(at(hour, 3), at(hour + 3600, 3), at(hour + 7200, 3))

  /** A forecast of the nearest spot: the hour under way, the next one, and nothing after. */
  private fun forecast(vararg heights: Double?) = SpotWaves.Known(heights.mapIndexed { i, h -> seaHour(hour + 3600 * i, h) })

  private fun seaHour(ts: Long, waveM: Double?) = SeaHour(ts, waveM, 9.2, null, null, null, null, null, null, null, null, null, null)

  @Test
  fun `the waves are those of the nearest spot, hour by hour, and of now for the hour under way`() {
    val p = point(hours, marine = sea)
    val spot = forecast(1.3, 1.1)
    // One figure for now: that of « La mer ici », not the forecast of the spot for the same hour.
    assertEquals(WavesDrawn(1.4, 7.4), DrawnScenes.wavesAt(p, now, now, spot))
    assertEquals(WavesDrawn(1.1, 9.2), DrawnScenes.wavesAt(p, hour + 3600, now, spot))
    assertTrue(DrawnScenes.beachLine(p, now, now, spot).endsWith("vagues 1,4\u00A0m, toutes les 7\u00A0s"))
    assertTrue(DrawnScenes.beachLine(p, hour + 3600, now, spot).endsWith("vagues 1,1\u00A0m, toutes les 9\u00A0s"))
    // Without the sea of the place, or with one too old, the forecast alone.
    assertEquals(WavesDrawn(1.3, 9.2), DrawnScenes.wavesAt(point(hours), now, now, spot))
    assertEquals(WavesDrawn(1.3, 9.2), DrawnScenes.wavesAt(point(hours, marine = sea, readUtc = now - 3 * 3600), now, now, spot))
  }

  @Test
  fun `without a forecast the sea read now is kept for every hour, and said so`() {
    val p = point(hours, marine = sea)
    val kept = WavesDrawn(1.4, 7.4, readUtc = now)
    for ((spot, why) in listOf(SpotWaves.None to "pas de prévision", SpotWaves.Reading to "prévision en lecture", SpotWaves.Unread to "prévision non lue")) {
      assertEquals(WavesDrawn(1.4, 7.4), DrawnScenes.wavesAt(p, now, now, spot))
      assertEquals(kept, DrawnScenes.wavesAt(p, hour + 3600, now, spot))
      assertTrue(DrawnScenes.beachLine(p, now, now, spot).endsWith("vagues 1,4\u00A0m, toutes les 7\u00A0s"))
      assertTrue(DrawnScenes.beachLine(p, hour + 3600, now, spot).endsWith("vagues lues à 14\u00A0h\u00A023\u00A0: 1,4\u00A0m, $why"))
    }
    // The hours the forecast of the spot does not reach, and one it leaves empty.
    assertEquals(kept, DrawnScenes.wavesAt(p, hour + 7200, now, forecast(1.3, 1.1)))
    assertEquals(kept, DrawnScenes.wavesAt(p, hour + 3600, now, forecast(1.3, null)))
  }

  @Test
  fun `a sea that is not known is drawn calm and said so, at every hour`() {
    // None read; one read as long ago as the app stops showing it elsewhere: it is no longer the sea of now.
    val old = now - NearbyBoard.BEACH_FRESH_S
    for (p in listOf(point(hours), point(hours, marine = sea, readUtc = old)))
      for (ts in listOf(now, hour + 3600)) {
        assertNull(DrawnScenes.wavesAt(p, ts, now, SpotWaves.None))
        assertTrue(DrawnScenes.beachLine(p, ts, now, SpotWaves.None).endsWith("mer\u00A0: pas de prévision, dessinée calme"))
      }
    assertNotNull(DrawnScenes.wavesAt(point(hours, marine = sea, readUtc = old + 1), hour + 3600, now, SpotWaves.None))
    assertTrue(DrawnScenes.beachLine(point(hours), now, now, SpotWaves.Unread).endsWith("mer\u00A0: prévision non lue, dessinée calme"))
  }

  @Test
  fun `an old forecast of the spot says when it was read`() {
    val p = point(hours)
    val morning = now - 5 * 3600
    // The rule of the Mer tab: a last read that failed, and an old one.
    assertEquals(morning, DrawnScenes.oldSince(morning, failed = true, now))
    assertNull("read again", DrawnScenes.oldSince(morning, failed = false, now))
    assertNull("just read", DrawnScenes.oldSince(now - 60, failed = true, now))
    val old = SpotWaves.Known(listOf(seaHour(hour + 3600, 1.1)), oldSince = morning)
    assertEquals(WavesDrawn(1.1, 9.2, oldSince = morning), DrawnScenes.wavesAt(p, hour + 3600, now, old))
    val said = DrawnScenes.beachLine(p, hour + 3600, now, old)
    assertTrue(said, said.endsWith("vagues 1,1\u00A0m, toutes les 9\u00A0s (prévision ${Words.readTime(morning, now, 3600)})"))
    // The sea read now is not that old forecast.
    assertFalse("prévision" in DrawnScenes.beachLine(point(hours, marine = sea), now, now, old))
  }

  @Test
  fun `on the map a beach of the open sea keeps its waves while the tides are not read`() {
    val hossegor = DrawnScenes.beachListed(43.662, -1.444)!!
    val cove = DrawnScenes.beachListed(43.202, 5.498)!!
    assertTrue(DrawnScenes.tellsSea(hossegor, hasTide = true, tidesRead = true))
    assertTrue("not read, or failed", DrawnScenes.tellsSea(hossegor, hasTide = false, tidesRead = false))
    assertFalse("read, and it has none", DrawnScenes.tellsSea(hossegor, hasTide = false, tidesRead = true))
    assertFalse("sheltered", DrawnScenes.tellsSea(cove, hasTide = false, tidesRead = false))
  }

  @Test
  fun `the spot of a beach is the nearest one, eight kilometres away at most`() {
    val beach = DrawnScenes.beachAt(49.707, 0.203)!!
    val at = beach.sites.first()
    fun spot(id: String, km: Double) = CatalogueSpot(id, id, null, at.lat + km / 111.2, at.lon)
    assertEquals("near", DrawnScenes.spotOfWaves(listOf(spot("far", 7.5), spot("near", 3.0)), beach)?.id)
    assertEquals("edge", DrawnScenes.spotOfWaves(listOf(spot("edge", 7.9)), beach)?.id)
    assertNull(DrawnScenes.spotOfWaves(listOf(spot("out", 8.1)), beach))
    assertNull(DrawnScenes.spotOfWaves(emptyList(), beach))
  }

  @Test
  fun `the words are in English on a phone in English`() {
    LangRes.english()
    try {
      val place = DrawnScenes.mountainOf("ski-la-clusaz-74f9")!!
      assertEquals("The Aravis range, a drawing. Now", DrawnScenes.aria(place, "Now"))
      assertEquals("Relief: IGN", DrawnScenes.reliefCredit(place))
      assertEquals("Relief: IGN and SRTM", DrawnScenes.reliefCredit(DrawnScenes.BEACHES.first()))
      assertEquals("No snow on the ground", line(snow(2476 to 0.0)))
      assertEquals("Snow from 1,817\u00A0m up; no data below", line(snow(2095 to 13.0, 1817 to 4.0)))
      assertTrue(line(null, area = "ski-le-grand-sancy-6945").startsWith("Vigie has no snow depth for this massif"))
      assertEquals("Overcast · 7° · wind 20\u00A0km/h · sea: no forecast, drawn calm", DrawnScenes.beachLine(point(listOf(at(hour + 3600, 3))), hour + 3600, now, SpotWaves.None))
      assertTrue(DrawnScenes.beachLine(point(hours, marine = sea), hour + 3600, now, SpotWaves.None).endsWith("waves read at 14:23: 1.4\u00A0m, no forecast"))
      assertTrue(DrawnScenes.beachLine(point(hours, marine = sea), now, now, SpotWaves.None).endsWith("waves 1.4\u00A0m, every 7\u00A0s"))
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
