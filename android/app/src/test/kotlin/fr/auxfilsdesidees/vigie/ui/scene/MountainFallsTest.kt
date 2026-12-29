package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import java.io.File
import java.util.zip.GZIPInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The snow drawn on the summits over the rain of the village, against the figures of the site's code (`e2e/fixtures/mountain-falls.json`,
 * that very file, written and checked by `src/lib/mountainEnds.test.ts`): from the same forecast, both draw and say the same.
 */
class MountainFallsTest {
  private companion object {
    const val START = 1_798_542_000L
  }

  private val site = Json.parseToJsonElement(File("../../e2e/fixtures/mountain-falls.json").readText(Charsets.UTF_8)).jsonObject

  /** An area at 1,031 to 2,476 m, read at 1,050 and at 2,500 m, as in the site's test. */
  private fun hourOf(case: JsonObject): MountainSection.Hour {
    val top = case.getValue("top").jsonArray.map { it.jsonPrimitive }
    val foot = case.getValue("foot").jsonArray.map { it.jsonPrimitive }
    val (topC, footC) = listOf(top, foot).map { it[1].double }
    val (topMm, footMm) = listOf(top, foot).map { it[2].doubleOrNull }
    return MountainSection.Hour(
      ts = START,
      topC = topC,
      footC = footC,
      topFeelsC = null,
      footFeelsC = null,
      windKmh = null,
      gustKmh = null,
      windDeg = null,
      mm = listOfNotNull(topMm, footMm).maxOrNull(),
      day = true,
      cloudPct = null,
      cloudLowPct = null,
      iso = NearbyBoard.isoOf(case.getValue("isoM").jsonPrimitive.doubleOrNull, topC, 2500.0, footC, 1050.0),
      topCode = top[0].int,
      footCode = foot[0].int,
      topMm = topMm,
      footMm = footMm,
    )
  }

  /** The weather read at an end ([key]) while the radar is ([radar]): what the forecast says of the hour under way, with the code and the temperature of now. */
  private fun pointOf(case: JsonObject, key: String, elevationM: Double, radar: JsonObject): PointNow {
    val (code, temp, mm) = case.getValue(key).jsonArray.map { it.jsonPrimitive }
    val hour = HourWeather(START, temp.double, mm.doubleOrNull, null, null, null, code.int, true, freezingLevelM = case.getValue("isoM").jsonPrimitive.doubleOrNull)
    val soon =
      RainNowcast(15, listOf(0.0), wetNow = radar.getValue("wet").jsonPrimitive.boolean, radarMmH = radar.getValue("mmH").jsonPrimitive.double, wetNowSource = "radar", radarUtc = START)
    return PointNow(START + 60, 3600, null, null, temp.double, null, null, null, null, null, code.int, days = emptyList(), hours = listOf(hour), rainSoon = soon, elevationM = elevationM)
  }

  @Test
  fun `an hour is drawn and said as on the site`() {
    val hours = site.getValue("hours").jsonArray.map { it.jsonObject }
    assertTrue("${hours.size} hours", hours.size > 300)
    for (case in hours) assertAsOnTheSite(case, hourOf(case))
  }

  @Test
  fun `the hour under way is drawn and said as on the site, by the radar`() {
    val hours = site.getValue("now").jsonArray.map { it.jsonObject }
    assertEquals(setOf("true", "false"), hours.map { it.getValue("radar").jsonObject.getValue("wet").jsonPrimitive.content }.toSet())
    for (case in hours) {
      val radar = case.getValue("radar").jsonObject
      assertAsOnTheSite(case, MountainSection.hours(pointOf(case, "top", 2500.0, radar), pointOf(case, "foot", 1050.0, radar), START + 60).single())
    }
  }

  @Test
  fun `a village high above the foot is drawn and said as on the site`() {
    val villages = site.getValue("villages").jsonArray.map { it.jsonObject }
    // Above the altitude snow turns to rain at, on it and under it.
    assertTrue(villages.any { it.getValue("snow").jsonPrimitive.double > 0 } && villages.any { it.getValue("above") !is JsonNull })
    for (case in villages) {
      val radar = case["radar"]?.jsonObject
      val h = if (radar == null) hourOf(case) else MountainSection.hours(pointOf(case, "top", 2500.0, radar), pointOf(case, "foot", 1050.0, radar), START + 60).single()
      assertAsOnTheSite(case, h, case.getValue("villageM").jsonPrimitive.int)
    }
  }

  /** The hour of an area read at its own two altitudes, snow turning to rain at [isoM]. */
  private fun hourIn(footM: Int, topM: Int, top: Triple<Int, Double, Double?>, foot: Triple<Int, Double, Double?>, isoM: Double?) =
    MountainSection.Hour(
      ts = START,
      topC = top.second,
      footC = foot.second,
      topFeelsC = null,
      footFeelsC = null,
      windKmh = null,
      gustKmh = null,
      windDeg = null,
      mm = listOfNotNull(top.third, foot.third).maxOrNull(),
      day = true,
      cloudPct = null,
      cloudLowPct = null,
      iso = NearbyBoard.isoOf(isoM, top.second, topM.toDouble(), foot.second, footM.toDouble()),
      topCode = top.first,
      footCode = foot.first,
      topMm = top.third,
      footMm = foot.third,
    )

  @Test
  fun `the village of each area is reached by the snow of its summits as on the site`() {
    val areas = site.getValue("areas").jsonArray.map { it.jsonObject }
    assertEquals(DrawnScenes.MOUNTAINS.flatMap { it.areas }, areas.map { it.getValue("id").jsonPrimitive.content })
    for (area in areas) {
      val (footM, topM, villageM) = listOf("footM", "topM", "villageM").map { area.getValue(it).jsonPrimitive.int }
      assertEquals("$area", villageM, DrawnScenes.mountainOf(area.getValue("id").jsonPrimitive.content)!!.village.altitudeM)
      val snowed =
        (footM + 1 until topM).filter { isoM ->
          val h = hourIn(footM, topM, Triple(73, -7.0, 2.7), Triple(63, 3.1, 1.2), isoM.toDouble())
          DrawnScenes.mountainWeather(read, h, atFoot = true, footM, topM, villageM, now = 0).snow > 0
        }
      val expected = area.getValue("snowedIn").let { if (it is JsonNull) emptyList() else it.jsonArray.map { m -> m.jsonPrimitive.int }.let { (from, to) -> (from..to).toList() } }
      assertEquals("$area", expected, snowed)
    }
  }

  @Test
  fun `the six first mountains are drawn as they were, at every hour`() {
    val first = setOf("chamonix", "la-grave", "la-clusaz", "gavarnie", "gresse-en-vercors", "mont-dore")
    val areas = site.getValue("areas").jsonArray.map { it.jsonObject }.filter { DrawnScenes.mountainOf(it.getValue("id").jsonPrimitive.content)!!.file in first }
    assertEquals(7, areas.size)
    fun end(case: JsonObject, key: String) = case.getValue(key).jsonArray.map { it.jsonPrimitive }.let { (code, c, mm) -> Triple(code.int, c.double, mm.doubleOrNull) }
    for (area in areas) {
      val (footM, topM, villageM) = listOf("footM", "topM", "villageM").map { area.getValue(it).jsonPrimitive.int }
      for (case in site.getValue("hours").jsonArray.map { it.jsonObject }) for (isoM in listOf(case.getValue("isoM").jsonPrimitive.doubleOrNull, footM + 1.0, villageM - 1.0)) {
        val h = hourIn(footM, topM, end(case, "top"), end(case, "foot"), isoM)
        for (atFoot in listOf(true, false)) {
          val (without, within) = listOf(null, villageM).map { DrawnScenes.mountainWeather(read, h, atFoot, footM, topM, it, now = 0) }
          assertEquals("$area, $case, $isoM", without, within)
        }
      }
    }
  }

  /** Only its wind is read here. */
  private val read = PointNow(0, 3600, null, null, null, null, null, null, null, null, null, days = emptyList(), hours = emptyList())

  private fun assertAsOnTheSite(case: JsonObject, h: MountainSection.Hour, villageM: Int? = null) {
    val drawn = DrawnScenes.mountainWeather(read, h, atFoot = true, 1031, 2476, villageM, now = 0)
    fun figure(key: String) = case.getValue(key).jsonPrimitive.double
    assertEquals("$case", figure("cloud"), drawn.cloud, 0.0)
    assertEquals("$case", figure("rain"), drawn.rain, 0.0)
    assertEquals("$case", figure("snow"), drawn.snow, 0.0)
    assertEquals("$case", case.getValue("storm").jsonPrimitive.boolean, drawn.storm)
    val expected: JsonElement = case.getValue("above")
    if (expected is JsonNull) assertEquals("$case", null, drawn.snowAbove)
    else {
      assertEquals("$case", expected.jsonArray[0].jsonPrimitive.double, drawn.snowAbove!!.mm, 0.0)
      assertEquals("$case", expected.jsonArray[1].jsonPrimitive.double, drawn.snowAbove.fromM, 1e-3)
    }
    // The two do not name every sky with the same word (« Éclaircies » here, « Partiellement nuageux » there).
    val words = case.getValue("words").jsonPrimitive.content.replace("{sky}", Words.weather(case.getValue("code").jsonPrimitive.int)!!)
    assertEquals("$case", words, DrawnScenes.mountainWords(h, atFoot = true))
  }

  @Test
  fun `an altitude is seen at the same height as on the site`() {
    val places = site.getValue("seen").jsonObject
    assertEquals(DrawnScenes.MOUNTAINS.map { it.file }.toSet(), places.keys)
    for ((name, heights) in places) {
      val seen = AltitudesSeen(readMountain(GZIPInputStream(File("src/main/assets/scene/$name.bin").inputStream()).use { it.readBytes() }))
      for (case in heights.jsonArray.map { it as JsonArray }) assertEquals("$name at ${case[0]} m", case[1].jsonPrimitive.double, seen.at(case[0].jsonPrimitive.double), 1e-3)
    }
  }
}
