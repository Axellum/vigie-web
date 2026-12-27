package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.AvalancheProblem
import fr.auxfilsdesidees.vigie.data.AvalancheTrend
import fr.auxfilsdesidees.vigie.data.BathingSite
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachSpot
import fr.auxfilsdesidees.vigie.data.BeachTide
import fr.auxfilsdesidees.vigie.data.ClimateNormals
import fr.auxfilsdesidees.vigie.data.ClimateRecent
import fr.auxfilsdesidees.vigie.data.ClimateRecord
import fr.auxfilsdesidees.vigie.data.ClimateStation
import fr.auxfilsdesidees.vigie.data.CloudOdds
import fr.auxfilsdesidees.vigie.data.DangerBand
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.Eclipse
import fr.auxfilsdesidees.vigie.data.EclipseContact
import fr.auxfilsdesidees.vigie.data.Groundwater
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.IndustrialSites
import fr.auxfilsdesidees.vigie.data.MeasuredDay
import fr.auxfilsdesidees.vigie.data.PlaceRisk
import fr.auxfilsdesidees.vigie.data.PlaceRisks
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RiverReading
import fr.auxfilsdesidees.vigie.data.RiverStation
import fr.auxfilsdesidees.vigie.data.SargassumGases
import fr.auxfilsdesidees.vigie.data.SargassumSite
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.SnowLevel
import fr.auxfilsdesidees.vigie.data.SnowStation
import fr.auxfilsdesidees.vigie.data.WaterLevels
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Probative tests for Lot 2 boards: DetailsBoard, SeaBoard, NearbyBoard and PlaceBoard (including pure view-word helpers).
 * Every test reads the language from the app's real string files ([LangRes]), asserting English then verbatim French.
 */
class EnglishBoardsTest {
  private val nb = '\u00A0'
  private val now = 1_795_856_820L // 28/11/2026 10:07 in Paris (UTC+1)
  private val off = 3600

  @Before fun english() = LangRes.english()

  @After fun french() = LangRes.french()

  @Test
  fun `details board labels and legends follow the app language`() {
    assertEquals("heavy", DetailsBoard.rainMarks()[0].second)
    assertEquals("moderate", DetailsBoard.rainMarks()[1].second)
    assertEquals("gusts km/h", DetailsBoard.gustsUnitLabel())
    assertEquals("Alert me for gusts", DetailsBoard.gustsBellLabel(false))
    assertEquals("Gusts: alert set", DetailsBoard.gustsBellLabel(true))
    assertEquals("hail: ", DetailsBoard.hailPrefix(true))
    assertEquals("Alert me for hail", DetailsBoard.hailBellLabel(false))
    assertEquals("· visibility: 10 km", DetailsBoard.visibilitySuffix("10 km"))
    assertEquals("clouds high · mid · low", DetailsBoard.skyLegend())
    assertEquals("⚡ AROME lightning", DetailsBoard.boltsLegend())
    assertEquals("Sun · hours per day", DetailsBoard.sunDaysTitle())
    assertEquals("chance", DetailsBoard.chanceLabel())
    val baseHour = 1_795_860_000L // 28/11/2026 11:00 in Paris (UTC+1)
    val hrs = (0 until 24).map { i -> HourWeather(baseHour + i * 3600L, 12.0, 0.2, 18.0, 25.0, 270.0, 2, true, rainProbabilityPct = 40.0) }
    val p48 =
      PointNow(
        serverUtc = baseHour,
        utcOffsetS = off,
        provider = "Météo-France",
        alertLevel = null,
        tempC = 12.0,
        feelsLikeC = 11.0,
        windKmh = 18.0,
        gustKmh = 25.0,
        windDeg = 270.0,
        rain1hMm = 0.0,
        weatherCode = 2,
        days = emptyList(),
        hours = hrs,
      )
    val h48En = DetailsBoard.hours48(p48, baseHour, 320f)!!
    assertEquals(listOf("11:00", "17:00", "23:00", "05:00"), h48En.hourLabels.map { it.second })
    assertEquals("24${nb}h · hour by hour", h48En.title)

    LangRes.french()
    val h48Fr = DetailsBoard.hours48(p48, baseHour, 320f)!!
    assertEquals(listOf("11${nb}h", "17${nb}h", "23${nb}h", "5${nb}h"), h48Fr.hourLabels.map { it.second })
    assertEquals("24${nb}h · heure par heure", h48Fr.title)
    assertEquals("forte", DetailsBoard.rainMarks()[0].second)
    assertEquals("modérée", DetailsBoard.rainMarks()[1].second)
    assertEquals("rafales km/h", DetailsBoard.gustsUnitLabel())
    assertEquals("Me prévenir des rafales", DetailsBoard.gustsBellLabel(false))
    assertEquals("Rafales : alerte réglée", DetailsBoard.gustsBellLabel(true))
    assertEquals("grêle$nb: ", DetailsBoard.hailPrefix(true))
    assertEquals("Me prévenir de la grêle", DetailsBoard.hailBellLabel(false))
    assertEquals("· visibilité$nb: 10 km", DetailsBoard.visibilitySuffix("10 km"))
    assertEquals("nuages hauts · moyens · bas", DetailsBoard.skyLegend())
    assertEquals("⚡ éclairs AROME", DetailsBoard.boltsLegend())
    assertEquals("Soleil · heures par jour", DetailsBoard.sunDaysTitle())
  }

  @Test
  fun `sea board labels and directions follow the app language`() {
    assertEquals("Beach 1", SeaBoard.beachN(0))
    assertEquals("from W", SeaBoard.from(270.0))
    assertEquals("rough", SeaBoard.seaState(3.0))
    assertEquals("Excellent" to "green", SeaBoard.quality("excellent"))
    assertEquals("water", SeaBoard.waterLabel())
    assertEquals("ACTIVITIES", SeaBoard.activitiesHeader())
    assertEquals("next 24 h", SeaBoard.in24hLabel())
    assertEquals("Vigie rules, not for safety or navigation", SeaBoard.rulesNote())
    assertEquals(listOf("10:00", "16:00", "22:00", "04:00"), SeaBoard.ticks(now, off))
    assertEquals("The 72 hours", SeaBoard.ribbonTitle())
    assertEquals("tiles at the chosen hour", SeaBoard.ribbonRight())
    assertEquals("Swell (m) · Vigie score", SeaBoard.ribbonSwellLabel())
    assertEquals("Wind and gusts (km/h)", SeaBoard.ribbonWindLabel())
    assertEquals("rip currents in orange", SeaBoard.ribbonBainesKey())
    assertEquals("Now", SeaBoard.ribbonNow())
    assertEquals("Previous hour", SeaBoard.ribbonPrev())
    assertEquals("Next hour", SeaBoard.ribbonNext())
    assertEquals("See what the sea is made of", SeaBoard.tileOpenLabel(false))
    assertEquals("Back to activities", SeaBoard.tileOpenLabel(true))
    val baseHour = 1_795_856_400L // 28/11/2026 10:00 in Paris (UTC+1)
    val seaHours =
      (0 until 30).map { i ->
        SeaHour(baseHour + i * 3600L, 1.5, 10.0, 270.0, 1.2, 11.0, 260.0, 20.0, 35.0, 250.0, "onshore", 2.0, "rising")
      }
    val beach =
      Beach(
        spot = BeachSpot("s1", "Kerou", "Clohars", 47.76, -3.57, facingDeg = null, bottom = null, lifeguarded = null),
        hasForecast = true,
        hasActivities = false,
        hours = seaHours,
        activities = emptyList(),
        extremes = emptyList(),
        coefficients = emptyList(),
        sun = emptyList(),
        waterC = 13.0,
        bathing = BathingSite("Kerou", "Clohars", "excellent"),
        forecastCredit = "Open-Meteo",
        activitiesCredit = null,
        waterCredit = "Copernicus",
        readUtc = now,
      )
    val ribbonEn = SeaBoard.ribbon(beach, now, off, 355f)!!
    // The hours of the ribbon every 6 hours, and the days: Saturday the 28th (today) and Sunday.
    assertEquals(listOf("12:00", "18:00", "00:00", "06:00", "12:00"), ribbonEn.words.filter { it.tone == "t3" }.map { it.text })
    assertEquals(listOf("Sat", "Sun"), ribbonEn.words.filter { it.tone == "accent" || it.y == 11f }.map { it.text })
    assertEquals("10:07", SeaBoard.ribbonLabel(ribbonEn.hours, 0, now, off))
    assertEquals("Sat${nb}14:00", SeaBoard.ribbonLabel(ribbonEn.hours, 4, now, off))
    assertEquals("Data: Open-Meteo, Copernicus, French Ministry of Health (data.gouv.fr) · relayed by Vigie", SeaBoard.credits(beach))

    LangRes.french()
    val ribbonFr = SeaBoard.ribbon(beach, now, off, 355f)!!
    assertEquals(listOf("12${nb}h", "18${nb}h", "0${nb}h", "6${nb}h", "12${nb}h"), ribbonFr.words.filter { it.tone == "t3" }.map { it.text })
    assertEquals(listOf("Sam", "Dim"), ribbonFr.words.filter { it.tone == "accent" || it.y == 11f }.map { it.text })
    assertEquals("Sam${nb}14${nb}h", SeaBoard.ribbonLabel(ribbonFr.hours, 4, now, off))
    assertEquals("Données${nb}: Open-Meteo, Copernicus, ministère de la Santé (data.gouv.fr) · relayées par Vigie", SeaBoard.credits(beach))
    assertEquals("Plage 1", SeaBoard.beachN(0))
    assertEquals("d’ouest", SeaBoard.from(270.0))
    assertEquals("forte", SeaBoard.seaState(3.0))
    assertEquals("Excellente" to "green", SeaBoard.quality("excellent"))
    assertEquals("eau", SeaBoard.waterLabel())
    assertEquals("ACTIVITÉS", SeaBoard.activitiesHeader())
    assertEquals("dans les 24 h", SeaBoard.in24hLabel())
    assertEquals("Règles de Vigie, pas pour la sécurité ni la navigation", SeaBoard.rulesNote())
    assertEquals(listOf("10${nb}h", "16${nb}h", "22${nb}h", "4${nb}h"), SeaBoard.ticks(now, off))
    assertEquals("Les 72 heures", SeaBoard.ribbonTitle())
    assertEquals("tuiles à l’heure choisie", SeaBoard.ribbonRight())
    assertEquals("Houle (m) · note de Vigie", SeaBoard.ribbonSwellLabel())
    assertEquals("Vent et rafales (km/h)", SeaBoard.ribbonWindLabel())
    assertEquals("baïnes en orange", SeaBoard.ribbonBainesKey())
    assertEquals("Maintenant", SeaBoard.ribbonNow())
    assertEquals("Heure précédente", SeaBoard.ribbonPrev())
    assertEquals("Heure suivante", SeaBoard.ribbonNext())
  }

  @Test
  fun `nearby board formats beaches, ski areas and keeps official BRA text verbatim`() {
    assertEquals("Around", NearbyBoard.aroundChip())
    assertEquals("read near Lorient at 10:07", NearbyBoard.readNote("Lorient", now, off))
    assertEquals("1.2${nb}km south · sea", NearbyBoard.beachWhere(1.2, "south", sea = true))
    assertEquals("+3 around", NearbyBoard.moreAround(3))
    assertEquals("Save", NearbyBoard.starLabel(false))
    assertEquals("Remove from saved", NearbyBoard.starLabel(true))
    assertEquals("Sea here", NearbyBoard.seaHereTitle())
    assertEquals("2 beaches within 14 km", NearbyBoard.beachesWithinTitle(2))
    assertEquals("see 4 more", NearbyBoard.seeOthers(4))
    assertEquals("Wind and showers, 24 h", NearbyBoard.windShowersTitle())
    assertEquals("24 hours at the beach", NearbyBoard.beachHoursTitle())
    assertEquals("7 days", NearbyBoard.days7Title())
    assertEquals("Alert set at 15${nb}cm of fresh snow", NearbyBoard.snowAlertLabel(15))
    assertEquals("Alert me for fresh snow", NearbyBoard.snowAlertLabel(null))
    assertEquals("0°C level", NearbyBoard.iso0Title())
    // the wind of an area is the model's 10 m wind; the 0 °C isotherm says what replaced the model's (21/12/2026)
    assertEquals("feels like −12° · wind (10${nb}m) 15\u00A0km/h", NearbyBoard.feelsWindLine(-12.0, 15.0))
    assertEquals("2,486${nb}m · wind at 10${nb}m", NearbyBoard.hoursTopNote(2486))
    assertEquals("fresh snow in cm · wind at 10${nb}m", NearbyBoard.daysTopNote())
    assertEquals("0${nb}°C below the base", NearbyBoard.isoSaid(NearbyBoard.Iso(NearbyBoard.IsoKind.BELOW, 1047.0)))
    assertEquals("0${nb}°C above the top", NearbyBoard.isoSaid(NearbyBoard.Iso(NearbyBoard.IsoKind.ABOVE, 2486.0, atTop = true)))
    assertEquals("Avalanches here", NearbyBoard.avalanchesHereTitle())
    assertEquals("read full bulletin", NearbyBoard.readFullBulletin())
    assertEquals("W", NearbyBoard.roseWest())
    assertEquals("wind slabs", NearbyBoard.problem("wind_slab"))
    assertEquals("high" to "orange", NearbyBoard.uv(7.0))

    val area = SkiArea("a1", "Val Thorens", 45.3, 6.58, 0.0, 2300, 3200, 16, gondolas = 4, chairs = 8, drags = 4)
    assertEquals("16 lifts (4 gondolas, 8 chairlifts, 4 drag lifts) · 2,300 to 3,200${nb}m · on the area", NearbyBoard.areaLine(area))
    assertEquals("2,300", NearbyBoard.thousands(2300))
    val beachPoint =
      PointNow(
        serverUtc = now,
        utcOffsetS = off,
        provider = "Météo-France",
        alertLevel = null,
        tempC = 14.0,
        feelsLikeC = 13.0,
        windKmh = 15.0,
        gustKmh = 25.0,
        windDeg = 270.0,
        rain1hMm = 0.0,
        weatherCode = 2,
        days = emptyList(),
        hours = emptyList(),
      )
    val tideTileEn = NearbyBoard.beachTiles(beachPoint, now, BeachTide(rising = true, nextHigh = now + 3600, nextLow = null, coefficient = 85), quality = "excellent")
    assertEquals("rising · coeff. 85", tideTileEn.first { it.key == "High tide" }.detail)
    // the note under the hours at the foot: an inversion keeps the model's 0 °C isotherm, a contradiction says what replaced it
    fun at(m: Double, t: Double, level: Double) = beachPoint.copy(elevationM = m, tempC = t, hours = listOf(HourWeather(now, t, 0.0, 3.0, 5.0, 0.0, 0, false, freezingLevelM = level)))
    assertEquals("Colder at the base than at the top (inversion): the 0°C level stays the model’s.", NearbyBoard.isoNote(at(2486.0, 3.0, 3000.0), at(1047.0, -2.0, 3000.0), listOf(now)))
    assertEquals(
      "0°C level: < and >: beyond the base or the top by those temperatures, where the model’s contradicted them.",
      NearbyBoard.isoNote(at(2486.0, -9.0, 1870.0), at(1047.0, -2.0, 1870.0), listOf(now)),
    )
    // Vigie's level and what the temperatures say beyond an end, in English: the tile and the note
    val study = at(2486.0, -6.0, 900.0) to at(1047.0, 1.0, 900.0)
    assertEquals("≈${nb}1,300${nb}m" to "Vigie’s, between base and top", NearbyBoard.freezingNow(study.first, study.second, now))
    assertEquals(
      "0°C level: ≈ placed by Vigie between the temperatures of the base and of the top, where the model’s contradicted them.",
      NearbyBoard.isoNote(study.first, study.second, listOf(now)),
    )
    assertEquals("<${nb}2,486${nb}m" to "0${nb}°C below the top, from the temperatures", NearbyBoard.freezingNow(at(2486.0, -5.0, 3000.0), null, now))

    val bra =
      AvalancheBulletin(
        region = "Vanoise",
        maxLevel = 3,
        bands = listOf(DangerBand(2, null, 2500), DangerBand(3, 2500, null)),
        problems = listOf(AvalancheProblem("wind_slab", listOf("N", "NE"))),
        activity = "Départs spontanés possibles.",
        snowpack = null,
        trend = listOf(AvalancheTrend(now + 86_400, "Indice de risque limité.")),
        publishedUtc = now - 3600,
        validUntilUtc = now + 86_400,
        url = "https://meteofrance.com",
        attribution = "Météo-France",
      )
    assertEquals("Météo-France, published at 09:07, until tomorrow 10:07", NearbyBoard.bulletinLine(bra, now, off))
    // Official BRA bulletin trend text stays verbatim (not machine translated).
    assertEquals("Tomorrow" to "indice de risque limité", NearbyBoard.trend(bra, now, off))
    assertEquals("“Départs spontanés possibles.”", NearbyBoard.quote(requireNotNull(bra.activity)))

    LangRes.french()
    assertEquals("Autour", NearbyBoard.aroundChip())
    assertEquals("lue près de Lorient à 10${nb}h${nb}07", NearbyBoard.readNote("Lorient", now, off))
    assertEquals("1,2${nb}km au sud · mer", NearbyBoard.beachWhere(1.2, "au sud", sea = true))
    assertEquals("+ 3 autour", NearbyBoard.moreAround(3))
    assertEquals("La mer ici", NearbyBoard.seaHereTitle())
    assertEquals("2 plages à moins de 14 km", NearbyBoard.beachesWithinTitle(2))
    assertEquals("O", NearbyBoard.roseWest())
    assertEquals("plaques à vent", NearbyBoard.problem("wind_slab"))
    assertEquals("« Départs spontanés possibles. »", NearbyBoard.quote(requireNotNull(bra.activity)))
    assertEquals("16 remontées (4 télécabines, 8 télésièges, 4 téléskis) · 2${nb}300 à 3${nb}200${nb}m · sur le domaine", NearbyBoard.areaLine(area))
    assertEquals("2${nb}300", NearbyBoard.thousands(2300))
    val tideTileFr = NearbyBoard.beachTiles(beachPoint, now, BeachTide(rising = true, nextHigh = now + 3600, nextLow = null, coefficient = 85), quality = "excellent")
    assertEquals("monte · coef. 85", tideTileFr.first { it.key == "Pleine mer" }.detail)
  }

  @Test
  fun `place board views format normal, water, risks, sargassum, eclipse and snow in English then French`() {
    assertEquals("Analysis", PlaceBoard.View.Analysis.label)
    assertEquals("Water", PlaceBoard.View.Water.label)
    assertEquals("Risks", PlaceBoard.View.Risks.label)
    assertEquals("Sargassum", PlaceBoard.View.Sargassum.label)
    assertEquals("Eclipse", PlaceBoard.View.Eclipse.label)
    assertEquals("1.25", PlaceBoard.fixed(1.25, 2))
    assertEquals("1 Nov 2020", PlaceBoard.recordDay("2020-11-01"))
    assertEquals("Today’s rain", PlaceBoard.rainOfDayTitle())
    assertEquals(listOf("2 days ago", "yesterday", "now"), PlaceBoard.riverAxis())
    assertEquals("Groundwater", PlaceBoard.groundwaterTitle())
    assertEquals(listOf("Very low", "Normal", "Very high"), PlaceBoard.seasonAxis())
    assertEquals("Natural", PlaceBoard.naturalRisksTitle())
    assertEquals("Technological", PlaceBoard.techRisksTitle())
    assertEquals("Full report on Géorisques", PlaceBoard.fullReportLabel())
    assertEquals("Never look at the Sun without eclipse glasses.", PlaceBoard.eclipseWarning())

    val point =
      PointNow(
        serverUtc = now,
        utcOffsetS = off,
        provider = "Météo-France",
        alertLevel = null,
        tempC = 14.0,
        feelsLikeC = 13.0,
        windKmh = 15.0,
        gustKmh = 25.0,
        windDeg = 270.0,
        rain1hMm = 0.0,
        weatherCode = 2,
        days = listOf(Day("2026-11-28", 2, 10.0, 18.0, 2.0, 40.0)),
        hours = emptyList(),
        forecastElevationM = 20.0,
      )
    val normals =
      ClimateNormals(
        month = 11,
        station = ClimateStation("LORIENT (56)", 4.2, true, altitudeM = 40.0),
        tmaxC = 12.0,
        tminC = 7.0,
        rainMm = 100.0,
        hot = ClimateRecord(20.0, "2022-11-01", "1950"),
        cold = ClimateRecord(-4.0, "1998-11-23", "1950"),
        rainDay = ClimateRecord(40.0, "2010-11-12", "1950"),
        gust = null,
        attribution = "Météo-France",
      )
    val recent =
      ClimateRecent(
        station = ClimateStation("LORIENT (56)", 4.2, true),
        day = MeasuredDay("2026-11-27", 6.0, 13.0, 1.2, 5.0, doubtful = false),
        normalMonth = 11,
        normalTminC = 7.0,
        normalTmaxC = 12.0,
        attribution = "Météo-France",
      )
    val normal = PlaceBoard.normal(normals, recent, point, now, 360f)
    assertEquals("Warmer than normal", AnalysisBoard.season(normals, point, now)!!.said)
    assertTrue(normal.credit.startsWith("Data: Météo-France"))
    assertEquals("Yesterday at Lorient", normal.measured!!.title)

    val water =
      PlaceBoard.water(
        WaterLevels(
          rivers = listOf(RiverStation("r1", "Scorff - Plouay", "Scorff", 5.2, now - 600, 1.23, 4.5, "rising")),
          mainCode = "r1",
          series = listOf(RiverReading(now - 3600, 1.2), RiverReading(now, 1.25)),
          month = 11,
          monthMeanFlowM3s = 5.0,
          groundwater = Groundwater("NÎMES COURBESSAC (PIEZO)", "Nîmes", now - 86_400, null, 12.3, "low", 0.25, "1990"),
          attribution = "Hub'Eau",
        ),
        vigilances = null,
        now = now,
        offsetS = off,
      )
    assertEquals("rising over the past 2 days", water.river!!.trend!!.text)
    assertEquals("Low for the season", water.well!!.words)

    val risks =
      PlaceBoard.risks(
        PlaceRisks(
          natural = listOf(PlaceRisk("flood", "existing", "moderate", "high")),
          technological = listOf(PlaceRisk("industrial_sites", "concerned", null, null)),
          seismicZone = 2,
          radonClass = 3,
          sites = IndustrialSites(4, 5.0, 1, 0),
          reportUrl = "https://georisques.gouv.fr",
          attribution = "Géorisques",
        )
      )
    assertEquals("Flooding", risks.natural.first().name)
    assertEquals("moderate here, high in the municipality", risks.natural.first().text)
    assertTrue(risks.technological.first().text.contains("Seveso"))

    val sarg =
      PlaceBoard.sargassum(
        SargassumGases("2026-11-28", listOf(SargassumSite("Site A", "k", "Le François", 4.0, 0.5, null, 3)), "Madininair")
      )
    assertTrue(sarg.day!!.endsWith("noon"))
    assertEquals("moderate", PlaceBoard.SARG_WORDS[3])

    val ecl =
      PlaceBoard.eclipse(
        Eclipse(
          id = "e1",
          kind = "total",
          greatestUtc = now + 30 * 86_400,
          endUtc = now + 30 * 86_400 + 3600,
          hereKind = "partial",
          obscuration = 0.82,
          centralDurationS = null,
          contacts = listOf(EclipseContact("maximum", now + 30 * 86_400, 35.0, true)),
          sunriseUtc = null,
          sunsetUtc = null,
          frame = null,
          past = CloudOdds(0.6, 0.2, 10, "2000-2025"),
          ensemble = null,
          coverPct = null,
          attribution = "Espenak, IERS, ERA5, Open-Meteo",
        ),
        now,
        off,
      )
    assertEquals("Partial eclipse here", ecl.here.first().text)
    assertEquals("Start", ecl.cols.first().label)
    assertTrue(ecl.credit.startsWith("Data: "))

    val snow =
      PlaceBoard.snow(
        SnowDepth("Vanoise", "2026-11-28", listOf(SnowLevel(2400, 120.0, false), SnowLevel(1800, 45.0, true)), SnowStation("Col", 2100, 80.0, now - 3600), "Source: Météo-France"),
        now,
        off,
      )!!
    assertTrue(snow.notes.startsWith("Bars: Météo-France"))

    LangRes.french()
    assertEquals("Analyse", PlaceBoard.View.Analysis.label)
    assertEquals("Eau", PlaceBoard.View.Water.label)
    assertEquals("Risques", PlaceBoard.View.Risks.label)
    assertEquals("Sargasses", PlaceBoard.View.Sargassum.label)
    assertEquals("Éclipse", PlaceBoard.View.Eclipse.label)
    assertEquals("1,25", PlaceBoard.fixed(1.25, 2))
    assertEquals("1er nov. 2020", PlaceBoard.recordDay("2020-11-01"))
    assertEquals("Plus chaud que la normale", AnalysisBoard.season(normals, point, now)!!.said)
    assertEquals("moyen", PlaceBoard.SARG_WORDS[3])
    assertEquals("Ne jamais regarder le Soleil sans lunettes d’éclipse.", PlaceBoard.eclipseWarning())
    val waterLevels =
      WaterLevels(
        rivers = listOf(RiverStation("r1", "Scorff - Plouay", "Scorff", 5.2, now - 600, 1.23, 4.5, "rising")),
        mainCode = "r1",
        series = listOf(RiverReading(now - 3600, 1.2), RiverReading(now, 1.25)),
        month = 11,
        monthMeanFlowM3s = 5.0,
        groundwater = Groundwater("NÎMES COURBESSAC (PIEZO)", "Nîmes", now - 86_400, null, 12.3, "low", 0.25, "1990"),
        attribution = "Hub'Eau",
      )
    val waterFr = PlaceBoard.water(waterLevels, vigilances = null, now = now, offsetS = off)
    assertEquals("hausse depuis avant-hier", waterFr.river!!.trend!!.text)
    assertEquals("Basse pour la saison", waterFr.well!!.words)
    val risksData =
      PlaceRisks(
        natural = listOf(PlaceRisk("flood", "existing", "moderate", "high")),
        technological = listOf(PlaceRisk("industrial_sites", "concerned", null, null)),
        seismicZone = 2,
        radonClass = 3,
        sites = IndustrialSites(4, 5.0, 1, 0),
        reportUrl = "https://georisques.gouv.fr",
        attribution = "Géorisques",
      )
    val risksFr = PlaceBoard.risks(risksData)
    assertEquals("Inondation", risksFr.natural.first().name)
    assertEquals("moyen ici, fort dans la commune", risksFr.natural.first().text)
    val sargFr =
      PlaceBoard.sargassum(
        SargassumGases("2026-11-28", listOf(SargassumSite("Site A", "k", "Le François", 4.0, 0.5, null, 3)), "Madininair")
      )
    assertTrue(sargFr.day!!.endsWith("midi"))
    val eclData =
      Eclipse(
        id = "e1",
        kind = "total",
        greatestUtc = now + 30 * 86_400,
        endUtc = now + 30 * 86_400 + 3600,
        hereKind = "partial",
        obscuration = 0.82,
        centralDurationS = null,
        contacts = listOf(EclipseContact("maximum", now + 30 * 86_400, 35.0, true)),
        sunriseUtc = null,
        sunsetUtc = null,
        frame = null,
        past = CloudOdds(0.6, 0.2, 10, "2000-2025"),
        ensemble = null,
        coverPct = null,
        attribution = "Espenak, IERS, ERA5, Open-Meteo",
      )
    val eclFr = PlaceBoard.eclipse(eclData, now, off)
    assertEquals("Éclipse partielle ici", eclFr.here.first().text)
    assertEquals("Début", eclFr.cols.first().label)
    val snowFr =
      PlaceBoard.snow(
        SnowDepth("Vanoise", "2026-11-28", listOf(SnowLevel(2400, 120.0, false), SnowLevel(1800, 45.0, true)), SnowStation("Col", 2100, 80.0, now - 3600), "Source: Météo-France"),
        now,
        off,
      )!!
    assertTrue(snowFr.notes.startsWith("Barres${nb}: modèle de Météo-France"))
  }
}
