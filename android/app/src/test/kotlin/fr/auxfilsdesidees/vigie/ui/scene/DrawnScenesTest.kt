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
import java.io.File
import java.util.zip.GZIPInputStream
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

  private fun asset(name: String) = GZIPInputStream(File("src/main/assets/scene/$name.bin").inputStream()).use { it.readBytes() }

  private fun snow(vararg levels: Pair<Int, Double>) = SnowDepth("Aravis", "2026-12-16", levels.map { SnowLevel(it.first, it.second, false) }, null, null)

  // ------------------------------------------------------------------------------------------------------------- the places

  @Test
  fun `a ski area is drawn by its id, the others keep their section`() {
    assertEquals("La chaîne des Aravis", DrawnScenes.mountainOf("ski-la-clusaz-74f9")?.subject)
    // Two areas under the same mountain.
    assertEquals("chamonix", DrawnScenes.mountainOf("ski-brevent-flegere-chamonix-b29b")?.file)
    assertEquals("chamonix", DrawnScenes.mountainOf("ski-aiguille-du-midi-chamonix-5b6c")?.file)
    // An area is found by its id: its name is not that of the place drawn.
    assertEquals("la-mongie", DrawnScenes.mountainOf("ski-grand-tourmalet-2f2a")?.file)
    assertEquals("alpe-d-huez", DrawnScenes.mountainOf("ski-alpe-d-huez-grand-domaine-fd9f")?.file)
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
    // The walled town of Saint-Malo, and the end of the bay of Wissant its cape is seen from; Dinard and Trouville have their own sand.
    assertEquals("saintmalo", DrawnScenes.beachAt(48.649, -2.024)?.file)
    assertEquals("wissant", DrawnScenes.beachAt(50.898, 1.675)?.file)
    assertNull("Dinard", DrawnScenes.beachAt(48.634, -2.056))
    assertNull("Trouville", DrawnScenes.beachAt(49.371, 0.081))
    // All along the Promenade, from one end of its bathing sites to the other; not the port, behind the hill of the castle.
    for (lon in listOf(7.251, 7.258, 7.266, 7.273)) assertEquals("at $lon", "nice", DrawnScenes.beachAt(43.695, lon)?.file)
    assertNull("the port of Nice", DrawnScenes.beachAt(43.694, 7.287))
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
    // A shore the list cuts in several beaches: each of its pages has the drawing.
    val pages =
      mapOf(
        "saintmalo" to listOf(48.6591 to -1.9997, 48.6566 to -2.0048, 48.6539 to -2.0122, 48.6525 to -2.0231), // vie-privee-ok
        "deauville" to listOf(49.3606 to 0.0643),
        "wissant" to listOf(50.9059 to 1.6818),
        "conche" to listOf(46.2467 to -1.5342),
        "luz" to listOf(43.3913 to -1.6645),
        "collioure" to listOf(42.527 to 3.0855, 42.5278 to 3.0871, 42.5279 to 3.0867, 42.524 to 3.0858, 42.524 to 3.0873), // vie-privee-ok
        "cassis" to listOf(43.2127 to 5.5379, 43.213 to 5.5313),
        "nice" to
          listOf(
            43.6921 to 7.2512,
            43.6928 to 7.2541,
            43.6935 to 7.257,
            43.694 to 7.2592,
            43.6942 to 7.2613,
            43.6944 to 7.2633,
            43.6945 to 7.2649,
            43.6946 to 7.266,
            43.6946 to 7.2672,
            43.6946 to 7.2695,
            43.6947 to 7.2721,
          ),
      )
    for ((file, places) in pages) for ((lat, lon) in places) assertEquals("$file at $lat, $lon", file, DrawnScenes.beachListed(lat, lon)?.file)
    assertNull("Castel, under the hill", DrawnScenes.beachListed(43.6944, 7.2764)) // vie-privee-ok
    assertNull("Dunes du Chatelet", DrawnScenes.beachListed(50.8773, 1.6385)) // vie-privee-ok
  }

  @Test
  fun `the boardwalk of Deauville stays all year, its parasols are taken in`() {
    val coast = readCoast(asset("deauville"), BEACH_STYLES.getValue("deauville"))
    val moment = momentOf(coast.lat, coast.lon, hour, 3600, SceneWeather.of(1, 0.0, 10.0))
    val tones = Tones(coast, SkyColours(coloursAt(SKY, moment)), CoastColours(coloursAt(COAST, moment)), moment.light)
    fun taken(month: Int, code: Int = 1, mm: Double = 0.0, windKmh: Double = 10.0) = parasolsIn(LandHour(moment.light, SceneWeather.of(code, mm, windKmh), month, tones))
    assertFalse("a day of July", taken(7))
    assertTrue("December", taken(12))
    assertTrue("rain", taken(7, code = 63, mm = 2.0))
    assertTrue("wind", taken(7, windKmh = 50.0))
    // What folds is inside its drawing: the rest is there whatever the month.
    assertFalse(DEAUVILLE_BEACH.folded(LandHour(moment.light, SceneWeather.of(1, 0.0, 10.0), 12, tones)))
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

  private fun drawnOn(h: MountainSection.Hour, atFoot: Boolean = true, villageM: Int? = 1040) = DrawnScenes.mountainWeather(footRead, h, atFoot, 1031, 2476, villageM, now)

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
    assertEquals("Neige en haut, pluie au pied", DrawnScenes.mountainWords(clusaz, atFoot = true))
    assertEquals(MountainSection.Ends(MountainSection.Fallen(2.7, snow = true), MountainSection.Fallen(2.7, snow = false)), MountainSection.falling(clusaz))

    val gavarnie = section(Triple(0, -9.0, 0.0), Triple(0, -5.2, 0.2))
    assertEquals("Neige au pied", MountainSection.phase(gavarnie))
    // The least snow drawn, under clouds: snow does not fall from a clear sky.
    assertEquals(SceneWeather(true, 0.95, 0.0, 0.5, storm = false, fog = false, windKmh = 20.0), drawnOn(gavarnie))
    assertEquals("Neige", DrawnScenes.mountainWords(gavarnie, atFoot = true))
  }

  @Test
  fun `no hour is drawn, coloured or told against the sentence of its page`() {
    val codes = listOf(null, 0, 3, 45, 51, 55, 57, 61, 66, 71, 75, 80, 85, 95)
    val temps = listOf(null, -8.0, 0.0, 0.5, 1.0, 1.1, 2.9, 3.0, 3.1, 9.0)
    val rains = listOf(null, 0.0, 0.05, 0.1, 2.7)
    val snowWords = codes.filter(SceneWeather::snows).map { Words.weather(it) } + "Neige"
    val rainWords = codes.filter { SceneWeather.falls(it) && !SceneWeather.snows(it) }.map { Words.weather(it) } + "Pluie"
    val ends = codes.flatMap { c -> temps.flatMap { t -> rains.map { mm -> Triple(c, t, mm) } } }
    var told = 0
    // Every foot, under a top of each kind: snow, snow a little above 0 °C, rain, rain that freezes, dry, unknown.
    val tops = listOf(Triple(73, -7.0, 1.5), Triple(73, 0.5, 1.5), Triple(61, 5.0, 1.5), Triple(66, -1.0, 1.5), Triple(3, -7.0, 0.0), Triple(null, null, null), Triple(null, null, 1.5))
    for (top in tops)
      for (foot in ends) {
        val h = section(top, foot)
        val drawn = drawnOn(h)
        val words = DrawnScenes.mountainWords(h, atFoot = true)
        val ends = MountainSection.falling(h)
        val phase = MountainSection.phase(h)
        if (!ends.footKnown) {
          // No amount at the foot, or nothing that says what falls: its code alone, and no sentence.
          assertEquals("$h", SceneWeather.of(foot.first, null, 20.0).copy(windKmh = drawn.windKmh), drawn)
          assertEquals("$h", Words.weather(foot.first) ?: "Ciel non connu", words)
          assertNull("$h", phase)
          continue
        }
        val fallsAs = if (drawn.snow > 0) "snow" else if (drawn.rain > 0) "rain" else null
        // What is said of the village, without what is said of the heights.
        val village = if (words == "Neige en haut, pluie au pied") "Pluie" else words.replace(Regex(", [^,]* en haut$"), "")
        val saidAs = if (village in snowWords) "snow" else if (village in rainWords) "rain" else null
        assertEquals("drawn, $h", ends.foot?.let { if (it.snow) "snow" else "rain" }, fallsAs)
        // A storm is always said; its word tells nothing of rain or snow.
        if (!SceneWeather.storms(foot.first)) assertEquals("told « $words », $h", fallsAs, saidAs)
        else assertTrue("told « $words », $h", words.startsWith("Orage"))
        assertEquals("told « $words », $h", drawn.snowAbove != null, "neige en haut" in words.lowercase())

        // The section and the drawing never show another thing; the sentence says it, or nothing where an end is not known.
        val falls = MountainSection.falls(h)
        assertEquals("section, $h", if (falls?.under == MountainSection.Fall.FLAKES) "snow" else falls?.under?.let { "rain" }, fallsAs)
        assertEquals("« $phase », $h", falls == null || !ends.known, phase == null)
        if (phase != null) {
          told++
          assertEquals("« $phase », $h", drawn.snowAbove != null, phase.startsWith("Neige en haut"))
          val under = if (phase.endsWith("jusqu’en haut")) "rain" else if ("pied" !in phase) null else if ("eige au pied" in phase || phase.startsWith("Neige jusqu’au")) "snow" else "rain"
          assertEquals("« $phase », $h", fallsAs, under)
        }
        // Rain that freezes keeps its name everywhere, and is never drawn as snow.
        if (foot.first in listOf(57, 66) && MountainSection.wet(h.footMm)) {
          assertEquals("$h", 0.0, drawn.snow, 0.0)
          assertTrue("« $words », « $phase », $h", "verglaçante" in words && (phase == null || "verglaçante" in phase.substringAfter("en haut, ")))
        }
        if (top.first == 66 && falls != null) assertTrue("« $words », « $phase », $h", "verglaçante" in words && "erglaçante" in phase!!)
        // The bar of the hour in the ribbon: what falls at the top, or at the foot where only the foot is known to be wet.
        val bar = MountainSection.ribbon(listOf(h, h.copy(ts = h.ts + 3600, mm = null)), now, 3600, 1000, 2000, 300f)!!.bars.firstOrNull()
        val shown = ends.top ?: ends.foot
        if (shown != null) assertEquals("bar, $h", shown.snow, bar!!.snow)
      }
    assertTrue("$told hours with a sentence", told > 700)
  }

  @Test
  fun `snow on the summits alone is drawn over the rain or the dry sky of the village`() {
    val footM = 1031
    val topM = 2476
    fun above(h: MountainSection.Hour?) = DrawnScenes.snowAbove(h, atFoot = true, footM, topM)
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

    // What the drawing is asked has it; the village keeps its rain, its sky and its light: the snow of the heights is only added.
    val both = drawnOn(cut)
    assertEquals(SnowAbove(2.7, 1540.0), both.snowAbove)
    val plain = SceneWeather.of(61, 1.2, 20.0)
    assertEquals(plain, both.copy(snowAbove = null))
    assertEquals(1.2 to 0.0, both.rain to both.snow)
    val t = java.time.OffsetDateTime.parse("2026-12-29T12:30:00+01:00").toEpochSecond()
    for (at in listOf(t, t + 9 * 3600)) assertEquals(momentOf(45.9, 6.4, at, 3600, plain).light, momentOf(45.9, 6.4, at, 3600, both).light)
    assertEquals("Neige en haut, pluie au pied", DrawnScenes.mountainWords(cut, atFoot = true))

    val dry = section(Triple(73, -7.0, 0.2), Triple(3, 4.0, 0.0))
    assertEquals("Neige en haut", MountainSection.phase(dry))
    assertEquals("the least snow drawn", 0.5, above(dry)!!.mm, 0.0)
    assertEquals("Couvert, neige en haut", DrawnScenes.mountainWords(dry, atFoot = true))
    assertEquals(0.0 to 0.0, drawnOn(dry).let { it.rain to it.snow })

    // Snow falls a little above 0 °C: drawn, it is said (an hour of Gresse-en-Vercors on 29/12/2026).
    val mild = section(Triple(73, 0.5, 1.2), Triple(61, 3.1, 1.2))
    assertEquals("Neige en haut, pluie au pied", MountainSection.phase(mild))
    assertEquals("Neige en haut, pluie au pied", DrawnScenes.mountainWords(mild, atFoot = true))
    assertNotNull(drawnOn(mild).snowAbove)
  }

  @Test
  fun `rain that freezes is drawn as rain and keeps its name`() {
    val icy = Triple(66, -1.0, 0.8)
    val snow = Triple(73, -7.0, 1.5)
    val rain = Triple(61, 5.0, 1.5)
    val none = Triple(3, -3.0, 0.0)
    fun said(h: MountainSection.Hour) = MountainSection.phase(h) to DrawnScenes.mountainWords(h, atFoot = true)
    assertEquals("Pluie verglaçante jusqu’en haut" to "Pluie verglaçante", said(section(icy, icy)))
    assertEquals("Neige en haut, pluie verglaçante au pied" to "Pluie verglaçante, neige en haut", said(section(snow, icy)))
    assertEquals("Pluie en haut, pluie verglaçante au pied" to "Pluie verglaçante", said(section(rain, icy)))
    assertEquals("Pluie verglaçante au pied" to "Pluie verglaçante", said(section(none, icy)))
    assertEquals("Pluie verglaçante en haut, pluie au pied" to "Pluie faible, pluie verglaçante en haut", said(section(icy, rain)))
    assertEquals("Pluie verglaçante en haut, neige au pied" to "Neige, pluie verglaçante en haut", said(section(icy, snow)))
    assertEquals("Pluie verglaçante en haut" to "Couvert, pluie verglaçante en haut", said(section(icy, none)))
    assertEquals("Bruine verglaçante au pied" to "Bruine verglaçante", said(section(none, Triple(56, -4.0, 0.2))))
    for (top in listOf(icy, snow, rain, none)) assertEquals(0.8 to 0.0, drawnOn(section(top, icy)).let { it.rain to it.snow })
    // Little of it is enough, even none by the rounded amounts: its code is not erased, at the foot nor at the top.
    for (mm in listOf(0.05, 0.0)) {
      val trace = section(snow, Triple(66, -1.0, mm))
      assertEquals("Neige en haut, pluie verglaçante au pied" to "Pluie verglaçante, neige en haut", said(trace))
      assertEquals(0.3 to 0.0, drawnOn(trace).let { it.rain to it.snow })
      assertEquals("Pluie verglaçante en haut" to "Couvert, pluie verglaçante en haut", said(section(Triple(66, -1.0, mm), none)))
    }
    LangRes.english()
    assertEquals("Snow up high, freezing rain at the base" to "Freezing rain, snow up high", said(section(snow, icy)))
    LangRes.french()
  }

  @Test
  fun `a top whose rain or snow is not known does not make the foot dry`() {
    val unknown = Triple(null, null, 1.5)
    val rain = section(unknown, Triple(63, 4.0, 2.0))
    assertEquals(2.0 to 0.0, drawnOn(rain).let { it.rain to it.snow })
    assertEquals("Pluie", DrawnScenes.mountainWords(rain, atFoot = true))
    val snow = section(unknown, Triple(73, -4.0, 2.0))
    assertEquals(0.0 to 2.0, drawnOn(snow).let { it.rain to it.snow })
    // The sentence and the section speak of both ends: nothing.
    for (h in listOf(rain, snow)) assertNull(MountainSection.phase(h))
    assertEquals(MountainSection.Falls(null, MountainSection.Fall.DROPS), MountainSection.falls(rain))
  }

  @Test
  fun `an amount that is not given is not a dry hour`() {
    val snow = Triple(73, -7.0, 1.5)
    val foot = section(snow, Triple(63, 4.0, null))
    assertEquals(SceneWeather.of(63, null, 20.0), drawnOn(foot))
    assertEquals("Pluie", DrawnScenes.mountainWords(foot, atFoot = true))
    assertNull(MountainSection.phase(foot))
    // Nor is it at the top: the village has its own rain, and the heights are not told.
    val top = section(Triple(73, -7.0, null), Triple(63, 4.0, 2.0))
    assertEquals(2.0 to null, drawnOn(top).let { it.rain to it.snowAbove })
    assertEquals("Pluie", DrawnScenes.mountainWords(top, atFoot = true))
    assertNull(MountainSection.phase(top))
  }

  @Test
  fun `in the hour under way the radar goes before the amounts of the forecast`() {
    fun end(code: Int, temp: Double, mm: Double, model: Int, radar: RainNowcast) =
      point(listOf(at(hour, model, mm, temp), at(hour + 3600, 3)), code = code, rain = radar).copy(tempC = temp)
    fun first(top: PointNow, foot: PointNow) = MountainSection.hours(top, foot, now).first()
    val dry = RainNowcast(15, listOf(0.0, 0.0, 0.0, 0.0), wetNow = false, radarMmH = 0.0, wetNowSource = "radar", radarUtc = now - 300)
    // Dry by the radar, 1 mm forecast: the API takes back the rain of the foot, not the snow of the top; the foot says it for both.
    val none = first(end(73, -7.0, 1.0, 73, dry), end(3, 4.0, 1.0, 63, dry))
    assertNull(MountainSection.phase(none))
    assertEquals("Couvert", DrawnScenes.mountainWords(none, atFoot = true))
    assertEquals(SceneWeather.of(3, null, 32.0), drawnOn(none))
    // Rain by the radar, none forecast at one end or at both: it falls at both, each as its cold makes it.
    for ((up, down) in listOf(0.2 to 0.0, 0.0 to 0.0, 0.0 to 0.2)) {
      val both = first(end(73, -7.0, up, 73, radar(1.2)), end(63, 4.0, down, 3, radar(1.2)))
      assertEquals("Neige en haut, pluie au pied", MountainSection.phase(both))
      assertEquals("Neige en haut, pluie au pied", DrawnScenes.mountainWords(both, atFoot = true))
      assertTrue("$both", drawnOn(both).let { it.rain > 0 && it.snowAbove != null })
    }
    // The snow a radar misses stays: the API leaves its code to the model.
    val missed = first(end(73, -7.0, 0.4, 73, dry), end(71, -1.0, 0.3, 71, dry))
    assertEquals("Neige jusqu’au pied", MountainSection.phase(missed))
    // Read again by nobody, it still holds with the weather code it set, its image being too old for the rain of now…
    val old = dry.copy(radarUtc = now - 1500)
    fun left(radar: RainNowcast, foot: Int, down: Double, since: Long) =
      first(end(73, -7.0, 1.0, 73, radar).copy(serverUtc = now - since), end(foot, 4.0, down, 63, radar).copy(serverUtc = now - since))
    assertNull(MountainSection.phase(left(old, 3, 1.0, 1440)))
    assertEquals("Neige en haut, pluie au pied", MountainSection.phase(left(radar(1.2).copy(radarUtc = now - 1500), 63, 0.0, 1440)))
    // … and no longer than that code, an hour: the forecast alone.
    assertEquals("Neige en haut, pluie au pied", MountainSection.phase(left(old, 3, 1.0, 3600)))
    assertEquals("Neige en haut", MountainSection.phase(left(radar(1.2), 63, 0.0, 3600)))
    // The hours to come are the forecast's.
    val later = MountainSection.hours(point(listOf(at(hour, 73, 1.0, -7.0), at(hour + 3600, 73, 1.0, -7.0)), code = 3, rain = dry), point(listOf(at(hour, 63, 1.0, 4.0), at(hour + 3600, 63, 1.0, 4.0)), code = 3, rain = dry), now)[1]
    assertEquals("Neige en haut, pluie au pied", MountainSection.phase(later))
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
      assertNull(said, drawnOn(h).snowAbove)
      assertFalse(said, "neige en haut" in DrawnScenes.mountainWords(h, atFoot = true).lowercase())
    }
    // An unknown height, no hour: nothing is told apart.
    assertNull(DrawnScenes.snowAbove(section(snow, rain), atFoot = true, null, 2476))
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
  fun `a village high above the foot has the snow of the summits before the foot is read`() {
    val h = section(Triple(73, -7.0, 1.5), Triple(null, null, null))
    // Half way up, 1,753.5 m, as nothing tells where snow turns to rain.
    assertEquals(SnowAbove(1.5, (1031 + 2476) / 2.0), drawnOn(h, atFoot = false, villageM = 1753).snowAbove)
    val high = drawnOn(h, atFoot = false, villageM = 1800)
    assertEquals(null, high.snowAbove)
    assertEquals(0.0 to 1.5, high.rain to high.snow)
    assertEquals("Neige en haut", DrawnScenes.mountainWords(h, atFoot = false))
  }

  @Test
  fun `until the foot is read nothing falls on the village, and the words are said of the top`() {
    val unread = Triple<Int?, Double?, Double?>(null, null, null)
    fun drawn(top: Triple<Int?, Double?, Double?>) = drawnOn(section(top, unread), atFoot = false)
    fun words(top: Triple<Int?, Double?, Double?>) = DrawnScenes.mountainWords(section(top, unread), atFoot = false)
    val snow = Triple(73, -7.0, 1.5)
    assertEquals(0.0 to 0.0, drawn(snow).let { it.rain to it.snow })
    assertEquals(SnowAbove(1.5, (1031 + 2476) / 2.0), drawn(snow).snowAbove)
    assertEquals("Neige en haut", words(snow))
    val rain = Triple(61, 5.0, 1.5)
    assertEquals(SceneWeather.of(61, null, 20.0).copy(rain = 0.0), drawn(rain))
    assertEquals("Pluie faible en haut", words(rain))
    assertEquals("Pluie verglaçante en haut", words(Triple(66, -1.0, 1.5)))
    assertEquals("Couvert en haut", words(Triple(3, -7.0, 0.0)))
    assertEquals("Ciel non connu", words(unread))
  }

  @Test
  fun `an hour without a forecast says so, and a dry one has no rain`() {
    assertEquals(SceneWeather.UNKNOWN, DrawnScenes.mountainWeather(footRead, null, atFoot = true, 1031, 2476, 1040, now))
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
    // The Cantal and the Vosges have none either.
    assertEquals(listOf("mont-dore", "le-lioran", "la-bresse"), DrawnScenes.MOUNTAINS.filterNot { it.depths }.map { it.file })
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
      assertEquals("Drawn by hand · shore: IGN", DrawnScenes.reliefCredit(DrawnScenes.BEACHES.single { it.composed }))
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
