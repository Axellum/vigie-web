package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.AvalancheProblem
import fr.auxfilsdesidees.vigie.data.AvalancheTrend
import fr.auxfilsdesidees.vigie.data.BeachTide
import fr.auxfilsdesidees.vigie.data.DangerBand
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Marine
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.TideCoefficient
import fr.auxfilsdesidees.vigie.data.TideSourcesTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The words of the Plages and Pistes tab (the sketches chosen on 28/11/2026). The mountain is read on Saturday 28/11/2026 at
 * 18 h 10 at the place (UTC+1), the sea at 13 h 10 (UTC−4); the places are made up.
 */
class NearbyBoardTest {
  private val nb = ' '

  private val evening = 1795885800L // 28/11/2026 at 17 h 10 UTC
  private val alps = 3600

  private fun beach(km: Double, sea: Boolean = true) = NearBeach("b$km", "Plage $km", 0.0, 0.0, sea, km)

  private fun area(km: Double) = SkiArea("a$km", "Domaine", 45.0, 6.0, km, 1053, 2514, 16, gondolas = 4, chairs = 8, drags = 4)

  private fun point(temp: Double?, off: Int, days: List<Day> = emptyList(), hours: List<HourWeather> = emptyList(), marine: Marine? = null, uv: Double? = null) =
    PointNow(
      serverUtc = evening,
      utcOffsetS = off,
      provider = "Météo-France",
      alertLevel = null,
      tempC = temp,
      feelsLikeC = null,
      windKmh = 18.0,
      gustKmh = 38.0,
      windDeg = 84.0,
      rain1hMm = 0.0,
      weatherCode = 1,
      days = days,
      hours = hours,
      humidityPct = 64.0,
      uvIndex = uv,
      lat = 14.44,
      lon = -60.88,
      marine = marine,
    )

  private val bulletin =
    AvalancheBulletin(
      region = "Mont-Blanc",
      maxLevel = 3,
      bands = listOf(DangerBand(2, null, 3000), DangerBand(3, 3000, null)),
      problems = listOf(AvalancheProblem("wind_slab", listOf("N"))),
      activity = null,
      snowpack = null,
      trend = listOf(AvalancheTrend(1795993200L, "Indice de risque limité.")), // 29/11 at 23 h UTC: Monday 30 at the place
      publishedUtc = 1795877760L, // 14 h 56 UTC
      validUntilUtc = 1795971600L, // 29/11 at 17 h UTC
      url = null,
      attribution = "Météo-France, BRA",
    )

  @Test
  fun `the fourth tab is Mer where spots are followed, else Plages by the sea, Pistes near an area, none elsewhere`() {
    assertEquals(NearbyBoard.Fourth.Sea, NearbyBoard.fourth(true, listOf(beach(0.5)), listOf(area(1.0))))
    assertEquals(NearbyBoard.Fourth.Beaches, NearbyBoard.fourth(false, listOf(beach(2.9)), listOf(area(1.0))))
    // A beach by a lake, or a sea beach farther than 3 km, does not make it « Plages ».
    assertEquals(NearbyBoard.Fourth.Ski, NearbyBoard.fourth(false, listOf(beach(1.0, sea = false), beach(3.5)), listOf(area(14.0))))
    assertNull(NearbyBoard.fourth(false, listOf(beach(3.5)), emptyList()))
    assertNull(NearbyBoard.fourth(false, null, null))
  }

  @Test
  fun `names, distances and heights as the sketch writes them`() {
    assertEquals("Grande Anse des Salines", NearbyBoard.shortName("Plage de Grande Anse des Salines"))
    assertEquals("Anse Caritan", NearbyBoard.shortName("Plage d'Anse Caritan"))
    assertEquals("Brévent/Flégère", NearbyBoard.shortName("Brévent/Flégère (Chamonix)"))
    assertEquals("1,0${nb}km", NearbyBoard.km(1.0))
    assertEquals("2${nb}514${nb}m", NearbyBoard.metres(2514))
    assertEquals("au sud", NearbyBoard.at(14.44, -60.88, 14.40, -60.88))
    assertEquals("à l’ouest", NearbyBoard.at(14.44, -60.88, 14.44, -60.95))
    assertEquals("vers l’ouest", NearbyBoard.towards(257.0))
  }

  @Test
  fun `an area's line counts its lifts by kind`() {
    assertEquals("16 remontées (4 télécabines, 8 télésièges, 4 téléskis) · 1${nb}053 à 2${nb}514${nb}m · à 0,2${nb}km", NearbyBoard.areaLine(area(0.2)))
    assertEquals("à 3,0${nb}km", NearbyBoard.areaLine(SkiArea("x", "X", 0.0, 0.0, 3.0, null, null, null)))
    assertEquals("sur le domaine", NearbyBoard.areaLine(SkiArea("x", "X", 0.0, 0.0, 0.0, null, null, null)))
  }

  @Test
  fun `the level on the area is the one at its heights, the highest named with its height`() {
    assertEquals(2, NearbyBoard.areaLevel(area(1.0), bulletin))
    assertEquals(3000, NearbyBoard.threshold(bulletin))
    assertEquals(3, NearbyBoard.areaLevel(SkiArea("x", "X", 0.0, 0.0, 1.0, null, null, null), bulletin))
  }

  @Test
  fun `the sentence of an area says the evening, the level and the snow to come`() {
    val days = listOf("2026-11-28" to 0.0, "2026-11-29" to 0.3, "2026-11-30" to 0.1, "2026-12-03" to 2.5).map { (d, s) -> Day(d, 1, -13.0, -1.0, 0.0, snowfallCm = s) }
    val top = point(-8.0, alps, days)
    val foot = point(1.0, alps)
    val text = NearbyBoard.areaSentence(area(0.2), top, foot, bulletin, evening, alps).joinToString("") { it.text }
    assertEquals("Ce soir −8° en haut, 1° en bas. Avalanches${nb}: 2 limité sur ce domaine, 3 au-dessus de 3${nb}000${nb}m. Peu de neige en vue${nb}: 2,5${nb}cm jeudi en haut.", text)
    val level = NearbyBoard.areaSentence(area(0.2), top, foot, bulletin, evening, alps).first { it.bold }
    assertEquals("jaune", level.tone)
  }

  @Test
  fun `an hour never breaks at the end of a line`() {
    assertEquals("13${nb}h${nb}10", NearbyBoard.hm(1795885800L, -4 * 3600))
  }

  @Test
  fun `the bulletin's line and its trend`() {
    assertEquals("Météo-France, publié à 15${nb}h${nb}56, jusqu’à demain 18${nb}h", NearbyBoard.bulletinLine(bulletin, evening, alps))
    assertEquals("Lundi" to "indice de risque limité", NearbyBoard.trend(bulletin, evening, alps))
  }

  @Test
  fun `the 0 degree of the hour under way, to 100 m`() {
    val p = point(1.0, alps, hours = listOf(HourWeather(evening - 600, 1.0, 0.0, 3.0, 5.0, 0.0, 0, false, freezingLevelM = 3070.0)))
    assertEquals("3${nb}100${nb}m" to null, NearbyBoard.freezingNow(p, null, evening))
    assertEquals("3,1", NearbyBoard.freezingKm(p, null, evening - 600))
    assertNull(NearbyBoard.freezingNow(point(1.0, alps), null, evening))
  }

  /** A point read at the height [m] whose hour [ts] has the temperature [t] and the isotherm [level]. */
  private fun at(m: Double?, t: Double?, level: Double?, ts: Long = evening - 600) =
    point(t, alps, hours = listOf(HourWeather(ts, t, 0.0, 3.0, 5.0, 0.0, 0, false, freezingLevelM = level))).copy(elevationM = m)

  @Test
  fun `the 0 degree against the temperatures of the top and of the foot`() {
    fun iso(level: Double, top: Double?, foot: Double?) = NearbyBoard.isoAt(at(2400.0, top, level), at(1350.0, foot, level), evening - 600)
    val (model, derived, below, above) = NearbyBoard.IsoKind.entries
    // in agreement: the model's; a top at 0 °C says nothing against a level above it
    assertEquals(NearbyBoard.Iso(model, 1800.0), iso(1800.0, -5.0, 4.0))
    assertEquals(model, iso(3000.0, 0.0, 4.0)?.kind)
    // both below 0 °C: under the foot; both above: above the top
    assertEquals(NearbyBoard.Iso(below, 1350.0), iso(1800.0, -9.0, -2.0))
    assertEquals(NearbyBoard.Iso(above, 2400.0, atTop = true), iso(1800.0, 3.0, 9.0))
    // the case of the study: GFS's level under a foot above 0 °C, the top below (58 hours out of 187 in the Alps, 21/12/2026):
    // on the straight line between the two temperatures, 1 350 + 1 050 × 1 / 7 = 1 500 m; above a top below 0 °C, the same
    assertEquals(derived, iso(900.0, -6.0, 1.0)?.kind)
    assertEquals(1500.0, iso(900.0, -6.0, 1.0)!!.m, 1e-9)
    assertEquals(1800.0, iso(3000.0, -4.0, 3.0)!!.m, 1e-9)
    // one temperature: under or above that end
    assertEquals(NearbyBoard.Iso(below, 2400.0, atTop = true), iso(3000.0, -5.0, null))
    assertEquals(NearbyBoard.Iso(above, 2400.0, atTop = true), iso(2000.0, 4.0, null))
    assertEquals(NearbyBoard.Iso(above, 1350.0), iso(900.0, null, 2.0))
    assertEquals(NearbyBoard.Iso(below, 1350.0), iso(1800.0, null, -1.0))
    // an inversion (below 0 °C at the foot, above it at the top): the model's level stays, even above the top, never a level
    // placed between the two temperatures (the review of the card, 21/12/2026)
    assertEquals(NearbyBoard.Iso(model, 3000.0, inversion = true), iso(3000.0, 3.0, -2.0))
    assertEquals(NearbyBoard.Iso(model, 900.0, inversion = true), iso(900.0, 3.0, -2.0))
    // 0 °C at the foot or at the top is no inversion (strictly below at the foot and above at the top; the review of #448): 0 °C
    // at the foot under a top above it puts it at the foot, below 0 °C at the foot under 0 °C at the top puts it at the top, and
    // 0 °C at both says nothing against the model's level
    assertEquals(NearbyBoard.Iso(derived, 1350.0), iso(1800.0, 3.0, 0.0))
    assertEquals(NearbyBoard.Iso(derived, 2400.0), iso(1800.0, 0.0, -2.0))
    assertEquals(NearbyBoard.Iso(model, 1800.0), iso(1800.0, 0.0, 0.0))
    // a temperature whose height is unknown says nothing; no level, nothing
    assertEquals(model, NearbyBoard.isoAt(at(null, -9.0, 1800.0), at(null, -2.0, 1800.0), evening - 600)?.kind)
    assertNull(NearbyBoard.isoAt(at(2400.0, -9.0, null), at(1350.0, -2.0, null), evening - 600))
  }

  @Test
  fun `the tile, the line under the hours and the note say what replaced the model's 0 degree`() {
    // Chamonix in the night of 21/12/2026: a foot below 0 °C under a level of 1 870 m
    val top = at(2486.0, -9.0, 1870.0)
    val foot = at(1047.0, -2.0, 1870.0)
    assertEquals("<${nb}1${nb}047${nb}m" to "0${nb}°C sous le pied, d’après les températures", NearbyBoard.freezingNow(top, foot, evening))
    assertEquals("<1,1", NearbyBoard.freezingKm(top, foot, evening - 600)) // rounded up: 0 °C is below 1 047 m, so below 1,1 km
    assertEquals(
      "Iso 0${nb}: < et >${nb}: au-delà du pied ou du haut d’après ces températures, là où celle du modèle les contredisait.",
      NearbyBoard.isoNote(top, foot, listOf(evening - 600)),
    )
    // both above 0 °C: above the top, rounded down
    val warm = at(2486.0, 3.0, 1870.0) to at(1047.0, 9.0, 1870.0)
    assertEquals(">${nb}2${nb}486${nb}m" to "0${nb}°C au-dessus du haut, d’après les températures", NearbyBoard.freezingNow(warm.first, warm.second, evening))
    assertEquals(">2,4", NearbyBoard.freezingKm(warm.first, warm.second, evening - 600))
    // the case of the study: 1 047 + 1 439 × 1 / 7 = 1 253 m, to 100 m
    val study = at(2486.0, -6.0, 900.0) to at(1047.0, 1.0, 900.0)
    assertEquals("≈${nb}1${nb}300${nb}m" to "calcul de Vigie entre pied et haut", NearbyBoard.freezingNow(study.first, study.second, evening))
    assertEquals("≈1,3", NearbyBoard.freezingKm(study.first, study.second, evening - 600))
    assertEquals(
      "Iso 0${nb}: ≈ placée par Vigie entre les températures du pied et du haut, là où celle du modèle les contredisait.",
      NearbyBoard.isoNote(study.first, study.second, listOf(evening - 600)),
    )
    // in agreement: the model's, the moment of the day under it, no note
    val fine = at(2486.0, -6.0, 1250.0) to at(1047.0, 1.0, 1250.0)
    assertEquals("1${nb}300${nb}m" to null, NearbyBoard.freezingNow(fine.first, fine.second, evening))
    assertEquals("1,3", NearbyBoard.freezingKm(fine.first, fine.second, evening - 600))
    assertNull(NearbyBoard.isoNote(fine.first, fine.second, listOf(evening - 600)))
    // one temperature only: « sous le haut », « au-dessus du pied »
    assertEquals("<${nb}2${nb}486${nb}m" to "0${nb}°C sous le haut, d’après les températures", NearbyBoard.freezingNow(at(2486.0, -5.0, 3000.0), null, evening))
    val footOnly = at(2486.0, null, 900.0) to at(1047.0, 2.0, 900.0)
    assertEquals(">${nb}1${nb}047${nb}m" to "0${nb}°C au-dessus du pied, d’après les températures", NearbyBoard.freezingNow(footOnly.first, footOnly.second, evening))
    // an inversion: the model's level, to 100 m, and a note that says the foot is colder
    val inverted = at(2486.0, 3.0, 3000.0) to at(1047.0, -2.0, 3000.0)
    assertEquals("3${nb}000${nb}m" to null, NearbyBoard.freezingNow(inverted.first, inverted.second, evening))
    assertEquals("3", NearbyBoard.freezingKm(inverted.first, inverted.second, evening - 600))
    assertEquals(
      "Plus froid au pied qu’en haut (inversion)${nb}: l’iso 0 reste celle du modèle.",
      NearbyBoard.isoNote(inverted.first, inverted.second, listOf(evening - 600)),
    )
  }

  @Test
  fun `the tile judges the 0 degree against the temperatures its blocks show`() {
    // The blocks above the tile show the temperatures of now, the hours theirs: near 0 °C their signs may differ (the review of
    // #448). A foot shown at +1° at 1 047 m, its hour at -0,5°, under a model's level of 1 000 m: the tile never shows that level
    // under a foot above 0 °C; Vigie places it between +1° at 1 047 m and -16° at 2 486 m, 1 047 + 1 439 / 17 = 1 132 m.
    val top = at(2486.0, -16.0, 1000.0)
    val foot = at(1047.0, -0.5, 1000.0).copy(tempC = 1.0)
    assertEquals("≈${nb}1${nb}100${nb}m" to "calcul de Vigie entre pied et haut", NearbyBoard.freezingNow(top, foot, evening))
    // the line under the hours keeps each hour's own temperatures, as its columns show them: -0,5° at the foot agrees with 1 000 m
    assertEquals("1", NearbyBoard.freezingKm(top, foot, evening - 600))
    // the top shown below 0 °C, its hour above: the tile is judged against the block, below 0 °C at both ends
    val warmHour = at(2486.0, 2.0, 1800.0).copy(tempC = -3.0) to at(1047.0, -2.0, 1800.0)
    assertEquals("<${nb}1${nb}047${nb}m" to "0${nb}°C sous le pied, d’après les températures", NearbyBoard.freezingNow(warmHour.first, warmHour.second, evening))
  }

  @Test
  fun `the wind of an area is the 10 m wind of the model, never the summit's`() {
    assertEquals("ressenti −12° · vent (10${nb}m) 15\u00A0km/h", NearbyBoard.feelsWindLine(-12.0, 15.0))
    assertEquals("2${nb}486${nb}m · vent à 10${nb}m", NearbyBoard.hoursTopNote(2486))
    assertEquals("vent à 10${nb}m", NearbyBoard.hoursTopNote(null))
    assertEquals("1${nb}047${nb}m · iso 0 en km · vent à 10${nb}m", NearbyBoard.hoursBottomNote(1047, true))
    assertEquals("neige fraîche en cm · vent à 10${nb}m", NearbyBoard.daysTopNote())
  }

  @Test
  fun `the sea around and the tiles of a beach, each only when known`() {
    val sea = Marine(1.74, 79.0, 7.0, 1.48, 78.0, 6.3, 1.7, 257.0, 29.2, "Open-Meteo, Copernicus")
    val now = evening
    val hours = (0 until 12).map { i -> HourWeather(now - 600 + i * 3600L, 28.0, if (i == 9) 0.4 else 0.0, 18.0, 35.0, 84.0, 1, true) }
    val p = point(29.0, -4 * 3600, listOf(Day("2026-11-28", 1, 25.0, 29.0, 2.4, uvMax = 7.0)), hours, sea, uv = 7.2)
    val minis = NearbyBoard.seaAround(p, now)
    assertEquals(listOf("1,7${nb}m", "1,5${nb}m", "29°", "18", "38", "UV 7", "sec"), minis.take(7).map { it.value })
    assertEquals("mer agitée", minis[0].label)
    assertEquals("km/h d’est", minis[3].label)
    assertEquals("jusqu’à 22${nb}h", minis[6].label)
    // No amount, and yet rain likelier than not: the dry spell ends there, or is not said when it is now.
    fun rain(vararg pct: Pair<Int, Double>) =
      NearbyBoard.seaAround(p.copy(hours = hours.mapIndexed { i, h -> h.copy(rainProbabilityPct = pct.toMap()[i]) }), now)[6].let { it.value to it.label }
    assertEquals("sec" to "jusqu’à 17${nb}h", rain(4 to 77.0))
    assertEquals("sec" to "jusqu’à 22${nb}h", rain(4 to 49.0))
    assertEquals("pluie" to "possible", rain(0 to 77.0))
    // 18 km/h has no step, its gust of 38 the second.
    assertEquals(listOf("text", "wind2"), minis.subList(3, 5).map { it.tone })
    assertEquals("wind5", NearbyBoard.beachTiles(p.copy(windKmh = 64.0), now, null, null).first { it.key == "Vent" }.tone)
    val tiles = NearbyBoard.beachTiles(p, now, BeachTide(true, now + 3600, now + 7 * 3600, 85), "excellent")
    val keys = tiles.map { it.key }
    assertEquals(listOf("Mer", "Houle", "Eau", "Vent", "Air", "UV", "Averses", "Courant"), keys.take(8))
    assertTrue("Pleine mer" in keys && "Baignade" in keys)
    assertEquals("fort · 7 au plus", tiles.first { it.key == "UV" }.detail)
    assertEquals("vers l’ouest", tiles.first { it.key == "Courant" }.detail)
    assertEquals("monte · coef. 85", tiles.first { it.key == "Pleine mer" }.detail)
    // Without the sea: no wave, swell, water nor current; the sky stays.
    val dry = NearbyBoard.beachTiles(point(29.0, -4 * 3600, hours = hours), now, null, null).map { it.key }
    assertTrue(dry.none { it in listOf("Mer", "Houle", "Eau", "Courant") } && "Vent" in dry)
  }

  @Test
  fun `beside a marine lake the waves of the ocean are not told, and the page says why`() {
    // A marine lake and the ocean, two kilometres apart.
    val lake = NearBeach("lake", "Plage Blanche", 10.01, -60.01, true, 0.4, openSea = false)
    val ocean = NearBeach("ocean", "Plage Centrale", 10.01, -60.03, true, 0.3, openSea = true)
    val pond = NearBeach("pond", "Plage de l’Étang", 10.01, -60.0, false, 0.1)
    val all = listOf(pond, ocean, lake)
    // The nearest to the place itself, not to its point rounded for the API ([NearBeach.distanceKm]); a lake inland is not looked at.
    assertEquals(lake, NearbyBoard.calmBeach(all, 10.01, -60.0))
    assertNull(NearbyBoard.calmBeach(all, 10.01, -60.029))
    assertNull("not judged", NearbyBoard.calmBeach(listOf(lake.copy(openSea = null)), 10.01, -60.0))
    assertNull("no beach read yet", NearbyBoard.calmBeach(emptyList(), 10.01, -60.0))
    val note = NearbyBoard.calmNote(all)
    assertTrue(note, note.startsWith("Pas de vagues ici") && note.endsWith("« mer ouverte » donnent les leurs."))
    assertFalse("de la liste" in NearbyBoard.calmNote(listOf(lake, pond)))
    // The page draws the ocean all the same: both beaches are named.
    val drawn = NearbyBoard.calmNote(all, lake, ocean)
    assertFalse(drawn, "Pas de vagues ici" in drawn)
    assertTrue(drawn, drawn.startsWith("Le dessin montre la mer ouverte, à 0,3${nb}km (Plage Centrale). Vigie ne donne pas de vagues pour la plage d’à côté (Plage Blanche)"))
    assertEquals(note, NearbyBoard.calmNote(all, lake, null))
    assertEquals(listOf("lac ou rivière", "mer ouverte", "mer"), all.map { NearbyBoard.waterKind(it.sea, it.openSea == true) })

    val p = point(12.0, 3600, marine = Marine(1.82, 300.0, 12.0, 1.6, 300.0, 12.0, 0.5, 180.0, 13.0, "Copernicus"), uv = 1.0)
    assertEquals(p, NearbyBoard.withSea(p, ocean.tellsSea))
    val calm = NearbyBoard.withSea(p, lake.tellsSea)
    assertEquals("18", NearbyBoard.seaAround(calm, evening).first().value)
    assertTrue(NearbyBoard.beachTiles(calm, evening, null, null).none { it.key in listOf("Mer", "Houle", "Eau", "Courant") })
    assertEquals("Le temps ici", NearbyBoard.seaHereTitle(false))
    assertEquals(" · temps lu à la plage à 18${nb}h${nb}10", NearbyBoard.beachReadNote(evening, 3600, false))
  }

  @Test
  fun `the map's sheet of a beach has its two next waters first, then its waves, its water, its UV and its bathing water`() {
    val now = evening
    val sea = Marine(1.74, 79.0, 7.0, 1.48, 78.0, 6.3, 1.7, 257.0, 29.2, "Open-Meteo, Copernicus")
    val p = point(29.0, -4 * 3600, listOf(Day("2026-11-28", 1, 25.0, 29.0, 2.4, uvMax = 7.0)), marine = sea, uv = 7.2)
    val tiles = NearbyBoard.beachSheetTiles(p, now, BeachTide(false, now + 7 * 3600, now + 3600, 85), "excellent")
    assertEquals(listOf("Basse mer", "Pleine mer", "Mer", "Eau", "UV", "Baignade"), tiles.map { it.key })
    assertEquals(listOf("descend · coef. 85", "ensuite"), tiles.take(2).map { it.detail })
    // A lake beside the coast: its weather has the waves of the ocean, not told; what is not known has no tile, never a dash.
    assertEquals(listOf("UV", "Baignade"), NearbyBoard.beachSheetTiles(p, now, null, "excellent").map { it.key })
    assertEquals(listOf("Basse mer", "UV"), NearbyBoard.beachSheetTiles(p.copy(marine = null), now, BeachTide(false, null, now + 60, null), null).map { it.key })
    assertEquals(emptyList<String>(), NearbyBoard.beachSheetTiles(p.copy(marine = null, uvIndex = null), now, null, "unclassified?").map { it.key })
    assertEquals("Eau de baignade : ministère de la Santé", NearbyBoard.beachPartCredit(null, null, true))
    // Read before the high water and shown after it: the sea has turned, and the low water is the next one.
    val read = BeachTide(true, now - 300, now + 6 * 3600, 71, coefficients = listOf(TideCoefficient(now + 1800, 84.0)))
    val turned = NearbyBoard.beachSheetTiles(p.copy(marine = null, uvIndex = null), now, read, null)
    assertEquals(listOf("Basse mer" to "descend · coef. 84"), turned.map { it.key to it.detail })
    // Hardly any tide: said once, without an hour; the sea stays.
    val flat = NearbyBoard.beachSheetTiles(p, now, BeachTide(null, null, null, null, hardly = true), null)
    assertEquals(listOf("Marée", "Mer", "Eau", "UV"), flat.map { it.key })
    assertEquals("faible" to "presque pas de marée", flat[0].value to flat[0].detail)
  }

  @Test
  fun `the map's sheet of a beach says when its sea was read, and leaves out the one of three hours ago`() {
    val now = evening
    val sea = Marine(1.74, 79.0, 7.0, 1.48, 78.0, 6.3, 1.7, 257.0, 29.2, "Open-Meteo, Copernicus")
    val p = point(29.0, -4 * 3600, marine = sea, uv = 7.2)
    val tide = BeachTide(true, now + 3600, now + 7 * 3600, 85)
    assertEquals(p, NearbyBoard.beachNow(p, now - 2 * 3600, now))
    val old = NearbyBoard.beachNow(p, now - 3 * 3600, now)
    assertEquals(listOf("Pleine mer", "Basse mer"), NearbyBoard.beachSheetTiles(old, now, tide, null).map { it.key })
    assertTrue(NearbyBoard.beachPartNote(p, tide).startsWith("lu à "))
    assertEquals("", NearbyBoard.beachPartNote(old, tide))
    assertEquals("a lake has its UV alone", "", NearbyBoard.beachPartNote(p.copy(uvIndex = null), null))
  }

  @Test
  fun `the page of a beach drawn leaves out a sea of three hours ago, the others show it as read`() {
    val sea = Marine(1.74, 79.0, 7.0, 1.48, 78.0, 6.3, 1.7, 257.0, 29.2, "Open-Meteo, Copernicus")
    val p = point(29.0, -4 * 3600, marine = sea, uv = 7.2)
    val later = p.serverUtc + 3 * 3600
    val old = NearbyBoard.beachShown(p, drawn = true, later)
    assertNull(old.point.marine)
    assertTrue(old.seaLeftOut)
    assertEquals(NearbyBoard.BeachShown(p, seaLeftOut = false), NearbyBoard.beachShown(p, drawn = true, p.serverUtc + 600))
    assertEquals(NearbyBoard.BeachShown(p, seaLeftOut = false), NearbyBoard.beachShown(p, drawn = false, later))
    // A beach read without a sea has none to leave out.
    assertFalse(NearbyBoard.beachShown(p.copy(marine = null), drawn = true, later).seaLeftOut)
  }

  @Test
  fun `the snow at the top of a ski area is said with the day of its model`() {
    assertEquals("Neige au sommet\u00a0: 1,58\u00a0m (modèle du 16 déc.)", NearbyBoard.snowAtTop(158, "2026-12-16"))
    assertEquals("Neige au sommet\u00a0: aucune (modèle du 16 déc.)", NearbyBoard.snowAtTop(0, "2026-12-16"))
    assertNull(NearbyBoard.snowAtTop(null, "2026-12-16"))
    assertNull(NearbyBoard.snowAtTop(158, null))
  }

  @Test
  fun `the tide of a beach is credited to what its answer says it is computed with, in French and in English`() {
    fun credit(model: String?) = NearbyBoard.beachCredit(null, null, BeachTide(true, 5000L, 9000L, 85, model), false)
    // The model as the API writes it (`/v1/tides`, vigie-api ADR 0105), then the French and the English words of the credit.
    val cases =
      listOf(
        // An answer without its attribution: the sources in short, without a link.
        Triple(
          "FES2022b",
          "marée calculée par Vigie avec FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS, constantes arrondies)",
          "tide computed by Vigie with FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS, constants rounded)",
        ),
        Triple(
          "FES2022b + REFMAR",
          "marée calculée par Vigie avec FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS, constantes arrondies) et REFMAR (Shom, Licence Ouverte 2.0)",
          "tide computed by Vigie with FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS, constants rounded) and REFMAR (Shom, Licence Ouverte 2.0)",
        ),
        Triple(
          "EOT20",
          "marée calculée par Vigie avec EOT20 (Hart-Davis et al. 2021, DGFI-TUM, CC BY 4.0, constantes arrondies)",
          "tide computed by Vigie with EOT20 (Hart-Davis et al. 2021, DGFI-TUM, CC BY 4.0, constants rounded)",
        ),
        // A model the app does not know yet is named as the answer writes it, never replaced by one it knows.
        Triple("GOT5.6", "marée calculée par Vigie avec GOT5.6", "tide computed by Vigie with GOT5.6"),
        // No model said (an answer from before the field), or an empty one: no model named, never EOT20 by default.
        Triple(null, "marée calculée par Vigie", "tide computed by Vigie"),
        Triple(" ", "marée calculée par Vigie", "tide computed by Vigie"),
      )
    try {
      for ((model, fr, en) in cases) {
        LangRes.french()
        val inFrench = credit(model)
        assertEquals("$model: $inFrench", fr, inFrench.split(" · ").single { it.startsWith("marée") })
        LangRes.english()
        val inEnglish = credit(model)
        assertEquals("$model: $inEnglish", en, inEnglish.split(" · ").single { it.startsWith("tide") })
        for (words in listOf(inFrench, inEnglish)) {
          assertEquals(model, model?.contains("EOT20") == true, "EOT20" in words)
          assertEquals(model, model?.contains("FES2022") == true, "FES2022 (AVISO" in words)
          assertEquals(model, model?.contains("REFMAR") == true, "REFMAR (Shom" in words)
        }
      }
    } finally {
      LangRes.french()
    }
    // Without a tide, the credit says nothing of one.
    assertFalse("marée" in NearbyBoard.beachCredit(null, null, null, false))
  }

  @Test
  fun `the tide of a beach credits its model's makers, its licence and the links the answer gives, in short, and what Vigie changed`() {
    fun tide(model: String, attribution: String?) =
      NearbyBoard.beachCredit(null, null, BeachTide(true, 5000L, 9000L, 85, model, attribution), false).split(" · ").single { it.startsWith("marée") || it.startsWith("tide") }
    val api = "${TideSourcesTest.FES} | ${TideSourcesTest.REFMAR}"
    try {
      val fr = "marée calculée par Vigie avec ${TideSourcesTest.POINT_FES} et ${TideSourcesTest.POINT_REFMAR}"
      assertEquals(fr, tide("FES2022b + REFMAR", api))
      // About 200 characters, where the API's credits made it 445 (about 13 lines at the foot of the sheet).
      assertTrue(fr.length.toString(), fr.length <= 210)
      // What the app cannot say all of (a source it does not know, a link none of its sources claims): the API's credit after the names.
      assertEquals(
        "marée calculée par Vigie avec FES2022 (AVISO) et GOT5.6 : ${TideSourcesTest.FES} | GOT5.6, its credit",
        tide("FES2022b + GOT5.6", "${TideSourcesTest.FES} | GOT5.6, its credit"),
      )
      assertEquals(
        "marée calculée par Vigie avec FES2022 (AVISO) : ${TideSourcesTest.FES}; terms: https://example.org/terms",
        tide("FES2022b", "${TideSourcesTest.FES}; terms: https://example.org/terms"),
      )
      LangRes.english()
      assertEquals(
        "tide computed by Vigie with FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS, doi.org/10.24400/527896/A01-2024.004, constants rounded) and " +
          "${TideSourcesTest.POINT_REFMAR}",
        tide("FES2022b + REFMAR", api),
      )
    } finally {
      LangRes.french()
    }
  }
}
