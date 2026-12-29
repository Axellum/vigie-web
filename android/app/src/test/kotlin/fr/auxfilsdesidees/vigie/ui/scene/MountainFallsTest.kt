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

  private fun assertAsOnTheSite(case: JsonObject, h: MountainSection.Hour) {
    // Only its wind is read here.
    val read = PointNow(0, 3600, null, null, null, null, null, null, null, null, null, days = emptyList(), hours = emptyList())
    val drawn = DrawnScenes.mountainWeather(read, h, atFoot = true, 1031, 2476, now = 0)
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
