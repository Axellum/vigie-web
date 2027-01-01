package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.runs.RunsBrief
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A day on the runs of La Clusaz, with the real forecast, snow and bulletin of 2027-01-01. */
class RunsDayTest {
  private val map = RunsParser.read(File("src/main/assets/scene/runs/la-clusaz.json").readText())
  private val kept = Json.parseToJsonElement(javaClass.getResource("/runs/la-clusaz-2027-01-01.json")!!.readText()).jsonObject
  private val ground = Json.parseToJsonElement(javaClass.getResource("/runs/la-clusaz-ground.json")!!.readText()).jsonObject
  private val snowText = ground.getValue("snow").toString()
  private val flat = PlaceParser.snow(snowText)!!.levels
  private val bulletin = NearbyParser.bulletin(ground.getValue("avalanches").toString())!!

  private fun hour(a: JsonArray): HourWeather {
    fun n(i: Int) = a[i].jsonPrimitive.doubleOrNull
    return HourWeather(a[0].jsonPrimitive.content.toLong(), tempC = n(1), rainMm = n(9), windKmh = n(4), gustKmh = n(5), windDeg = n(6), weatherCode = null, isDay = null, cloudCoverPct = n(7), feelsLikeC = n(2), cloudLowPct = n(8), shortwaveWm2 = n(10), dewPointC = n(3))
  }

  private fun weather(snow: List<SnowLevel> = flat, air: List<MassifHour> = bulletin.air, change: (HourWeather) -> HourWeather = { it }): RunsWeather {
    val feet = kept.getValue("foot").jsonArray.map { hour(it.jsonArray) }.associateBy { it.timeUtc }
    val hours =
      kept.getValue("top").jsonArray.map { hour(it.jsonArray) }.mapNotNull { top ->
        val local = top.timeUtc + 3600
        feet[top.timeUtc]?.let { RunsHour(top.timeUtc, local / 86_400, (local % 86_400 / 3600).toInt(), change(top), change(it)) }
      }
    return RunsWeather(2476, 1031, hours, snow, emptyMap(), PlaceParser.sides(snowText)!!, air)
  }

  private val first = java.time.LocalDate.of(2027, 1, 1).toEpochDay()

  @Test
  fun leavesOutInAStormTheRunsItBlowsOnAndThoseAlone() {
    val w = weather()
    val plan = RunRule.plan(map, w)
    val day = plan.days.getValue(first)
    for (h in day.hours.filter { it.local >= 14 }) {
      val a = plan.hours.getValue(h.ts)
      assertTrue(a.official && a.ridgeKmh!! >= RunRule.RIDGE_KMH)
      assertEquals(emptyList<Run>(), a.chosen)
      // It blows over 62 km/h high up; low down, some runs stay.
      val blown = a.all.filterValues { it.gustKmh >= 62 }.keys
      assertTrue(a.avoided.containsAll(blown))
      // The others are left out for another thing than the wind, the cloud first.
      assertTrue((a.avoided - blown).all { r -> a.all.getValue(r).reasons.none { it.kind == RunReason.Kind.StrongGusts } })
      assertTrue(blown.isNotEmpty())
      // From 16:00 the cloud is down to the foot.
      if (h.local == 14) assertTrue(a.notes.isNotEmpty() && a.notes.keys.maxOf { it.topM } < blown.maxOf { it.topM })
    }
    val (title, advice) = RunsBrief.sentence(w, day, plan, true)
    assertEquals("Tempête l’après-midi", title)
    assertTrue(advice, "restez en bas du domaine" in advice)
    val wind = RunsBrief.warnings(w, day.hours, bulletin.region, true, 3600).first()
    assertEquals(RunsBrief.Trap.Wind, wind.of)
    assertTrue(wind.text, wind.text.startsWith("60\u00A0km/h à midi, 100 à 18\u00A0h"))
  }

  /** The gusts forecast alone are too weak on the ridges: without the bulletin, fewer runs would be left out. */
  @Test
  fun needsTheBulletinForThat() {
    fun avoided(air: List<MassifHour>) = RunRule.plan(map, weather(air = air)).hours.filterKeys { (it + 3600) / 86_400 == first }.values.sumOf { it.avoided.size }
    assertTrue(avoided(emptyList()) < avoided(bulletin.air))
  }

  @Test
  fun listsAFewAndTheirBestTimeOnAFineDay() {
    val plan = RunRule.plan(map, weather())
    val day = plan.days.getValue(first + 2)
    assertEquals(0, day.out.size)
    assertTrue(day.morning.isNotEmpty() && day.morning.size <= 3)
    assertEquals(day.morning.size, day.morning.map { it.view }.toSet().size)
    assertTrue((day.morning + day.afternoon).map { it.name }.let { it.size == it.toSet().size })
    for (h in day.hours) {
      val a = plan.hours.getValue(h.ts)
      assertEquals(5, a.best.size)
      assertTrue(a.best.groupBy { it.view }.values.all { it.size <= 2 })
      assertTrue(a.chosen.all { it in a.best })
    }
    for (t in day.times.values) assertTrue(t.from in RunRule.TABLE && t.to > t.from && t.to <= 17)
  }

  @Test
  fun leavesOutARunShortOfSnowAndSaysWhy() {
    val thin = flat.map { if (it.elevationM <= 1500) it.copy(depthCm = 2.0) else it }
    val w = RunsWeather(2476, 1031, weather().hours, thin)
    val plan = RunRule.plan(map, w)
    val day = plan.days.getValue(first + 2)
    val out = day.out.filterValues { it.step == RunStep.Snow }
    assertTrue(out.isNotEmpty() && out.size < map.runs.size)
    assertTrue(out.keys.all { plan.covers.getValue(it).thin > RunRule.THIN_SHARE })
    assertTrue(plan.hours.filterKeys { (it + 3600) / 86_400 == first + 2 }.values.none { a -> a.best.any { it in out } })
    assertTrue(RunsBrief.sentence(w, day, plan, true).first.startsWith("Restez au-dessus de"))
  }

  /** Further off than tomorrow, a whiteout is missed one time in two: it is not said. */
  @Test
  fun saysAWhiteoutForTodayAndTomorrowOnly() {
    val w = weather { it.copy(cloudLowPct = 100.0, dewPointC = it.tempC) }
    val hours = w.hours.filter { it.day == first + 1 && it.local in RunRule.TABLE }
    assertTrue(RunsBrief.warnings(w, hours, null, true, 3600).any { it.of == RunsBrief.Trap.Cloud })
    assertTrue(RunsBrief.warnings(w, hours, null, false, 3600).none { it.of == RunsBrief.Trap.Cloud })
  }

  @Test
  fun saysTheDangerOfTheDayAndNeverGuessesIt() {
    val noon = weather().hours.first { it.day == first && it.local == 12 }
    assertEquals("3 puis 4", RunsBrief.avalanches(bulletin, 4, noon, false, 3600).value)
    val later = weather().hours.first { it.day == first + 2 && it.local == 12 }
    assertEquals("à lire", RunsBrief.avalanches(bulletin, null, later, false, 3600).value)
    assertEquals("à lire", RunsBrief.avalanches(null, null, noon, false, 3600).value)
  }

  @Test
  fun worksWithoutTheSnow() {
    val w = RunsWeather(2476, 1031, weather().hours, emptyList())
    val plan = RunRule.plan(map, w)
    assertTrue(plan.covers.isEmpty())
    val day = plan.days.getValue(first + 2)
    assertTrue(day.out.values.none { it.step == RunStep.Snow })
    assertTrue(RunsBrief.sentence(w, day, plan, true).first.isNotBlank())
  }

  /** The snow lacks low down and the storm blows up high: the page must not send anyone up. */
  @Test
  fun neverSendsUpIntoAStorm() {
    val thin = flat.map { if (it.elevationM <= 1200) it.copy(depthCm = 2.0) else it }
    val w = RunsWeather(2476, 1031, weather().hours, thin, air = bulletin.air)
    val plan = RunRule.plan(map, w)
    val day = plan.days.getValue(first)
    assertTrue(day.out.values.count { it.step == RunStep.Snow } >= day.judged * 0.15)
    val (title, advice) = RunsBrief.sentence(w, day, plan, true)
    assertTrue(title, title.startsWith("Tempête"))
    assertTrue(advice, "au-dessus" !in title + advice && "manque sous" in advice)
  }

  private fun calm(change: (RunsHour) -> RunsHour): RunsWeather {
    val grey = weather { it.copy(cloudCoverPct = 100.0, cloudLowPct = 0.0, gustKmh = 15.0, rainMm = 0.0, tempC = -3.0, dewPointC = -8.0, feelsLikeC = -5.0) }
    return RunsWeather(2476, 1031, grey.hours.map(change), flat)
  }

  @Test
  fun neverCallsRainSnow() {
    for (snow in listOf(flat, emptyList())) for (until in listOf(13, 17)) {
      val w = calm { h -> if (h.local in 9 until until) RunsHour(h.ts, h.day, h.local, h.top.copy(tempC = 2.0, rainMm = 1.0), h.foot.copy(tempC = 6.0, rainMm = 1.0)) else h }.let { RunsWeather(2476, 1031, it.hours, snow) }
      val plan = RunRule.plan(map, w)
      val said = RunsBrief.sentence(w, plan.days.getValue(first + 2), plan, false).first
      assertTrue(said, "luie" in said && "neige" !in said)
    }
    val w = calm { h -> RunsHour(h.ts, h.day, h.local, h.top.copy(rainMm = 1.0), h.foot) }
    val plan = RunRule.plan(map, w)
    assertEquals("Il neige sur les hauteurs", RunsBrief.sentence(w, plan.days.getValue(first + 2), plan, false).first)
  }

  @Test
  fun saysARunIsGoodAllDayOnlyWhenItIs() {
    fun times(w: RunsWeather): List<RunsBrief.Best> = RunRule.plan(map, w).let { p -> p.days.getValue(first + 1).let { d -> d.times.map { (r, t) -> RunsBrief.time(r, t, d, p) } } }
    val sunny = calm { h -> RunsHour(h.ts, h.day, h.local, h.top.copy(cloudCoverPct = 0.0), h.foot.copy(cloudCoverPct = 0.0)) }
    assertTrue(times(sunny).any { it.first == "Bonne toute la journée" && it.good })
    val windy = calm { h -> RunsHour(h.ts, h.day, h.local, h.top.copy(gustKmh = 56.0, windDeg = null), h.foot.copy(gustKmh = 56.0, windDeg = null)) }
    assertTrue(times(windy).isNotEmpty() && times(windy).none { it.good || it.first.startsWith("Bonne") })
    val short = RunsWeather(2476, 1031, sunny.hours.filter { it.day == first + 1 && it.local <= 11 }, flat)
    assertTrue(times(short).isNotEmpty() && times(short).none { it.first.startsWith("Bonne") })
  }

  @Test
  fun saysWhereItFreezes() {
    fun at(top: Double, foot: Double) = calm { h -> RunsHour(h.ts, h.day, h.local, h.top.copy(tempC = top), h.foot.copy(tempC = foot)) }.let { RunsBrief.freezing(it, it.hours.first(), 3600).value }
    assertEquals("partout", at(-8.0, -2.0))
    assertEquals("en bas", at(2.0, -4.0))
    assertEquals("nulle part", at(1.0, 5.0))
  }

  /** One hour in two without its wind: nothing is known to be wrong, nothing is left out, and it holds. */
  @Test
  fun holdsWithHoursMissing() {
    val w = calm { h -> if (h.local % 2 == 0) RunsHour(h.ts, h.day, h.local, h.top.copy(gustKmh = null), h.foot) else h }
    val day = RunRule.plan(map, w).days.getValue(first + 1)
    assertTrue(day.out.isEmpty() && day.times.isNotEmpty())
  }

  @Test
  fun leavesOutForTheSnowARunWithoutAStretch() {
    val area = RunsParser.read(File("src/main/assets/scene/runs/alpe-d-huez.json").readText())
    assertTrue(area.runs.any { it.parts.isEmpty() })
    val w = RunsWeather(3330, 1125, calm { it }.hours, listOf(SnowLevel(900, 1.0, false), SnowLevel(3600, 1.0, false)))
    val plan = RunRule.plan(area, w)
    val day = plan.days.getValue(first + 1)
    assertEquals(day.judged, day.out.size)
    assertTrue(area.runs.filter { it.parts.isEmpty() && it in plan.covers }.all { it in day.out && it in plan.hours.getValue(day.hours.first().ts).avoided })
    assertEquals("Presque pas de neige sur les pistes", RunsBrief.sentence(w, day, plan, false).first)
  }
}
