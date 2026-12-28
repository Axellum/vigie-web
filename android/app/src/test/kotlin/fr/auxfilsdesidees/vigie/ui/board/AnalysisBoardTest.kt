package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.AppSettings
import fr.auxfilsdesidees.vigie.data.ClimateNormals
import fr.auxfilsdesidees.vigie.data.ClimateRecent
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.TempUnit
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.Units
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The « Analyse » view on what the API gave for Hossegor and Gourette on 27/12/2026 (the fixture of the site's tests, cut to what
 * the app reads): the words are the same as on the site (`src/lib/analysis.test.ts`, `e2e/analysis.spec.ts`).
 */
class AnalysisBoardTest {
  private val nb = '\u00A0'
  private val now = 1_798_364_040L // 27/12/2026, 10:34 in Paris

  private class At(val point: PointNow, val normals: ClimateNormals, val recent: ClimateRecent)

  private fun at(name: String): At {
    val text = requireNotNull(javaClass.classLoader?.getResource("analysis.json")).readText()
    val o = Json.parseToJsonElement(text).jsonObject.getValue(name).jsonObject
    fun num(key: String) = o.getValue(key).jsonPrimitive.double
    // As `/v1/point` gives it: the height and the day are read, not set by the test.
    val answer =
      """{"server_utc":$now,"utc_offset_s":3600,"coordinates":{"elevation_m":null},"forecast_elevation_m":${num("elevation_m")},
      "daily":[{"date":"2026-12-27","code":3,"tmin":${num("tmin")},"tmax":${num("tmax")},"rain_mm":0}],
      "compared_with_yesterday":${o.getValue("compared_with_yesterday")}}"""
    val point = VigieParser.point(answer)
    return At(point, PlaceParser.normals(o.getValue("normals").toString())!!, PlaceParser.recent(o.getValue("recent").toString()))
  }

  private val hossegor = at("hossegor")
  private val gourette = at("gourette")

  @After fun units() = Units.follow(AppSettings.DEFAULT)

  @Test
  fun `the two days are compared at their warmest from 8 h to 20 h`() {
    val cold = AnalysisBoard.days(gourette.point.yesterday!!)
    assertEquals("4° de moins qu’hier", cold.said)
    assertEquals(listOf(9, 13), listOf(cold.todayAt, cold.yesterdayAt))
    assertTrue(!cold.warmer)
    val mild = AnalysisBoard.days(hossegor.point.yesterday!!)
    // Today's 14,0° of midnight and yesterday's evening are not the day: only 8 h to 20 h counts.
    assertEquals("2° de plus qu’hier", mild.said)
    assertEquals(listOf(12, 20), listOf(mild.todayAt, mild.yesterdayAt))
    assertEquals("Comme hier", AnalysisBoard.days(hossegor.point.yesterday.copy(differenceC = -0.4)).said)
    // A difference has no 32 in °F.
    Units.follow(AppSettings(temp = TempUnit.F))
    assertEquals("7° de moins qu’hier", AnalysisBoard.days(gourette.point.yesterday).said)
  }

  @Test
  fun `yesterday is not told once the day is over at the place, nor when an hour count is wrong`() {
    val p = gourette.point
    val midnight = 1_798_412_400L
    assertNotNull(AnalysisBoard.twoDays(p, midnight - 1))
    assertNull(AnalysisBoard.twoDays(p, midnight))
    assertNull(AnalysisBoard.twoDays(p.copy(yesterday = null), now))
    val short = """{"server_utc":$now,"compared_with_yesterday":{"until_utc":$midnight,"today_max_c":2.1,"yesterday_max_c":6.2,"difference_c":-4.1,"today_hours_c":[1.0],"yesterday_hours_c":[1.0]}}"""
    assertNull(VigieParser.point(short).yesterday)
  }

  @Test
  fun `the season - its word, the half of the day that makes it, a record, and a station too far above`() {
    val mild = AnalysisBoard.season(hossegor.normals, hossegor.point, now)!!
    assertEquals(listOf("Plus chaud que la normale", "Surtout la nuit. Normales de Soorts-Hossegor, à 1,5${nb}km."), listOf(mild.said, mild.note))
    val cold = AnalysisBoard.season(gourette.normals, gourette.point, now)!!
    assertEquals(listOf("Plus frais que la normale", "Surtout le jour. Normales de Gavarnie, à 36${nb}km."), listOf(cold.said, cold.note))
    fun day(tmin: Double?, tmax: Double?) = hossegor.point.copy(days = listOf(Day("2026-12-27", 3, tmin, tmax, 0.0)))
    fun said(n: ClimateNormals, p: PointNow) = AnalysisBoard.season(n, p, now)!!.said
    assertEquals("Proche des normales", said(hossegor.normals, day(5.0, 13.0)))
    assertEquals("Record de chaleur du mois battu", said(hossegor.normals, day(9.0, 25.0)))
    assertEquals("Record de froid du mois battu", said(hossegor.normals, day(-11.0, 2.0)))
    val stopped = hossegor.normals.copy(station = hossegor.normals.station!!.copy(active = false))
    assertEquals("Plus chaud que la normale", said(stopped, day(9.0, 25.0)))
    // 300 m above the station: the gauge of the month stays, the day is not set on it.
    val high = AnalysisBoard.season(hossegor.normals, hossegor.point.copy(forecastElevationM = 310.0), now)!!
    assertNull(high.said)
    assertNull(high.to)
    // Nor on that of a place whose height is not known.
    assertNull(AnalysisBoard.season(hossegor.normals, hossegor.point.copy(forecastElevationM = null), now)!!.said)
    assertNull(AnalysisBoard.season(hossegor.normals.copy(cold = null), hossegor.point, now))
  }

  @Test
  fun `the rain names its station, its distance and its height, and says a share of the month at the same station only`() {
    val wet = AnalysisBoard.rain(hossegor.recent, hossegor.normals, hossegor.point, now) as AnalysisBoard.Rain
    assertEquals("Dix jours bien arrosés", wet.said)
    assertEquals("79${nb}mm, les deux tiers d’un mois de décembre. Mesuré à Soorts-Hossegor, à 1,5${nb}km.", wet.note)
    assertEquals((16..25).toList(), wet.days.map { it.number })
    val far = AnalysisBoard.rain(gourette.recent, gourette.normals, gourette.point, now) as AnalysisBoard.Rain
    assertNull(far.said)
    assertNull(far.share)
    assertEquals("91${nb}mm en dix jours. Mesuré à Arbeost, à 7,2${nb}km et 380${nb}m plus bas.", far.note)
  }

  @Test
  fun `the rain is not said by a station too far, too high, or silent for days, and a missing day takes the word away`() {
    val (r, n, p) = Triple(hossegor.recent, hossegor.normals, hossegor.point)
    fun rain(recent: ClimateRecent, point: PointNow = p, t: Long = now) = AnalysisBoard.rain(recent, n, point, t)
    fun why(a: AnalysisBoard.RainAnswer) = (a as AnalysisBoard.NoRain).why
    val silent = "la station la plus proche n’a pas publié ces derniers jours"
    assertEquals("aucune station de mesure à moins de 25${nb}km", why(rain(r.copy(station = r.station!!.copy(distanceKm = 25.1)))))
    assertEquals("aucune station de mesure à moins de 25${nb}km", why(rain(PlaceParser.recent("""{"status":"outside_coverage"}"""))))
    assertEquals("la station la plus proche est à une tout autre altitude", why(rain(r, p.copy(forecastElevationM = 700.0))))
    assertEquals("l’altitude du lieu n’est pas connue", why(rain(r, p.copy(forecastElevationM = null))))
    assertEquals(silent, why(rain(r, t = now + 5 * 86_400)))
    assertEquals(silent, why(rain(PlaceParser.recent("""{"status":"no_recent_data"}"""))))
    assertTrue(runCatching { PlaceParser.recent("""{"status":"unavailable"}""") }.isFailure)
    assertEquals(silent, why(rain(r.copy(days = emptyList()))))
    val hole = rain(r.copy(days = r.days.filterIndexed { i, _ -> i != 3 })) as AnalysisBoard.Rain
    assertNull(hole.said)
    assertTrue(hole.note, "(9 jours connus sur dix)." in hole.note)
    assertNull(hole.days[3].mm)
    val dry = rain(r.copy(days = r.days.map { it.copy(rainMm = 0.0) })) as AnalysisBoard.Rain
    assertEquals("Dix jours sans pluie", dry.said)
    assertEquals("0${nb}mm en dix jours. Mesuré à Soorts-Hossegor, à 1,5${nb}km.", dry.note)
  }

  @Test
  fun `the view is there with the two days alone`() {
    assertEquals(listOf(PlaceBoard.View.Analysis), PlaceBoard.views(null, null, null, null, null, now, days = true))
    assertTrue(PlaceBoard.views(null, null, null, null, null, now).isEmpty())
  }

  @Test
  fun `the words in English`() {
    LangRes.english()
    try {
      assertEquals("4° cooler than yesterday", AnalysisBoard.days(gourette.point.yesterday!!).said)
      assertEquals("Mostly at night. Normals of Soorts-Hossegor, 1.5${nb}km away.", AnalysisBoard.season(hossegor.normals, hossegor.point, now)!!.note)
      assertEquals("79${nb}mm, two thirds of a usual December. Measured at Soorts-Hossegor, 1.5${nb}km away.", (AnalysisBoard.rain(hossegor.recent, hossegor.normals, hossegor.point, now) as AnalysisBoard.Rain).note)
    } finally {
      LangRes.french()
    }
  }

  // What Météo-France's model announced each evening for the next day at Hossegor, read again in an archive.
  private val announced = mapOf("2026-12-19" to 14.2, "2026-12-20" to 14.5, "2026-12-21" to 14.0, "2026-12-22" to 12.5, "2026-12-23" to 13.1, "2026-12-24" to 12.4, "2026-12-25" to 11.5)

  private fun judged(of: At, told: Map<String, Double>, at: Long = now) = AnalysisBoard.wasRight(of.recent, told, of.point, at)

  @Test
  fun `seven answers are needed to say seven days out of seven`() {
    val full = judged(hossegor, announced) as AnalysisBoard.Week
    assertEquals("7 jours sur 7", full.said)
    val far = judged(hossegor, announced.mapValues { it.value + 10 }) as AnalysisBoard.Week
    assertEquals("Raison 0 fois sur 7", far.said)
    assertEquals("Raison, c’est à 2° près, au plus chaud du jour. Mesuré à Soorts-Hossegor, à 1,5${nb}km.", full.note)
    assertEquals(listOf("Sam", "Dim", "Lun", "Mar", "Mer", "Jeu", "Ven"), full.days.map { it.name })
    val some = judged(hossegor, announced - "2026-12-22" - "2026-12-20" + ("2026-12-24" to 17.0)) as AnalysisBoard.Week
    assertEquals("Raison 4 fois sur 5", some.said)
    assertEquals(listOf(true, null, true, null, true, false, true), some.days.map { it.right })
    assertTrue(some.note.endsWith("« ? » : prévision pas gardée, ou pas de mesure."))
    assertEquals("Du 19 au 25 : 4 jours à 2° près, 1 plus loin, 2 sans réponse", some.drawn)
  }

  @Test
  fun `a measure that is missing is not an answer, and two degrees are right`() {
    val holes = hossegor.recent.copy(days = hossegor.recent.days.map { if (it.date == "2026-12-25") it.copy(tmaxC = null) else it })
    val week = AnalysisBoard.wasRight(holes, announced + ("2026-12-24" to 15.5) + ("2026-12-23" to 14.4), hossegor.point, now) as AnalysisBoard.Week
    assertEquals(listOf(true, false, null), week.days.takeLast(3).map { it.right }.let { listOf(it[1], it[0], it[2]) })
    assertEquals("Raison 5 fois sur 6", week.said)
  }

  @Test
  fun `no answer yet is not no answer here`() {
    val soon = judged(hossegor, emptyMap()) as AnalysisBoard.NoWeek
    assertTrue(soon.yet)
    assertEquals("première réponse sous deux jours, puis une par jour où Vigie est lue", soon.why)
    // « Here » moves with the phone, and its announcements stay with the place left: no date is promised.
    val here = AnalysisBoard.wasRight(hossegor.recent, emptyMap(), hossegor.point, now, here = true) as AnalysisBoard.NoWeek
    assertTrue(here.yet)
    assertTrue(here.why.startsWith("première réponse après deux jours au même endroit"))
    val never = judged(gourette, announced) as AnalysisBoard.NoWeek
    assertTrue(!never.yet)
    assertEquals("aucune station comparable assez près", never.why)
    assertTrue(!(judged(hossegor, announced, now + 5 * 86_400) as AnalysisBoard.NoWeek).yet)
    // Nouméa: the station's day begins there at 17:00.
    assertTrue(!(AnalysisBoard.wasRight(hossegor.recent, announced, hossegor.point.copy(utcOffsetS = 39_600), now) as AnalysisBoard.NoWeek).yet)
    val unknown = AnalysisBoard.wasRight(hossegor.recent, announced, hossegor.point.copy(forecastElevationM = null), now) as AnalysisBoard.NoWeek
    assertEquals("l’altitude du lieu n’est pas connue", unknown.why)
  }
}
