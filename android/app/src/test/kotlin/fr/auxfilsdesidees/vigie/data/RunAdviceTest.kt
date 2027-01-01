package fr.auxfilsdesidees.vigie.data

import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunAdviceTest {
  private val map = RunsParser.read(File("src/main/assets/scene/runs/la-clusaz.json").readText())
  private val kept = Json.parseToJsonElement(javaClass.getResource("/runs/la-clusaz-2027-01-01.json")!!.readText()).jsonObject

  private fun hour(a: JsonArray): HourWeather {
    fun n(i: Int) = a[i].jsonPrimitive.doubleOrNull
    return HourWeather(a[0].jsonPrimitive.content.toLong(), tempC = n(1), rainMm = n(9), windKmh = n(4), gustKmh = n(5), windDeg = n(6), weatherCode = null, isDay = null, cloudCoverPct = n(7), feelsLikeC = n(2), cloudLowPct = n(8), shortwaveWm2 = n(10), dewPointC = n(3))
  }

  private val snow = kept.getValue("snow").jsonArray.map { SnowLevel(it.jsonArray[0].jsonPrimitive.content.toInt(), it.jsonArray[1].jsonPrimitive.content.toDouble(), false) }

  private fun weather(snow: List<SnowLevel> = this.snow, fallen: Map<Long, Double> = FRESH, change: (HourWeather) -> HourWeather = { it }): RunsWeather {
    val feet = kept.getValue("foot").jsonArray.map { hour(it.jsonArray) }.associateBy { it.timeUtc }
    val hours =
      kept.getValue("top").jsonArray.map { hour(it.jsonArray) }.mapNotNull { top ->
        val local = top.timeUtc + 3600
        feet[top.timeUtc]?.let { RunsHour(top.timeUtc, local / 86_400, (local % 86_400 / 3600).toInt(), change(top), change(it)) }
      }
    return RunsWeather(2476, 1031, hours, snow, fallen)
  }

  /** « 2027-01-02T11 » in France, in winter. */
  private fun at(key: String): Long = java.time.LocalDateTime.parse(key.substringBefore('T') + "T" + key.substringAfter('T').padStart(2, '0') + ":00").toEpochSecond(java.time.ZoneOffset.ofHours(1))

  /** The sketch the page was chosen on worked its advice out with the site's code: the app says the same, for every stretch and every hour. */
  @Test
  fun saysWhatTheSiteDoes() {
    val states = mapOf("optimal_groomed" to RunSnow.Groomed, "hard_frozen" to RunSnow.Hard, "powder_cold" to RunSnow.Fresh, "soft_spring" to RunSnow.Spring, "heavy_slush" to RunSnow.Slushy, "wet_rain" to RunSnow.Rained)
    val hours = kept.getValue("hours").jsonArray.map { at(it.jsonPrimitive.content) }
    val expected = kept.getValue("expected").jsonObject
    var compared = 0
    val wrong = ArrayList<String>()
    for (part in map.runs.flatMap { it.parts }) {
      val alone = RunsMap(map.area, map.views, listOf(Run("x", "x", RunColour.Blue, 900, 0, 0, null, null, "balme", emptyList(), emptyList(), listOf(part))), emptyList())
      val said = RunRule.of(alone, weather())
      expected.getValue(part.id).jsonArray.forEachIndexed { k, e ->
        val of = e.jsonArray.map { it.jsonPrimitive }
        val a = said.getValue(hours[k]).all.values.single()
        compared++
        val same =
          a.verdict.ordinal == of[0].content.toInt() &&
            a.gustKmh.roundToInt() == of[1].content.toInt() &&
            a.feelsC!!.roundToInt() == of[2].content.toInt() &&
            abs(a.sun!! - of[3].content.toDouble()) < 0.006 &&
            a.snow == states[of[4].content] &&
            a.cloud!!.ordinal == of[5].content.toInt() &&
            a.reasons.size == of[6].content.toInt()
        if (!same) wrong += "${part.id} ${hours[k]}: ${a.verdict} ${a.gustKmh} ${a.feelsC} ${a.sun} ${a.snow} ${a.cloud} ${a.reasons} / $e"
      }
    }
    assertEquals(88 * 27, compared)
    assertEquals(emptyList<String>(), wrong)
  }

  @Test
  fun putsFiveLongRunsForwardAtMost() {
    for (advice in RunRule.of(map, weather()).values) {
      assertTrue(advice.chosen.size <= 5 && advice.chosen.all { it.lengthM >= 800 })
      assertTrue(advice.chosen.none { it in advice.avoided })
    }
  }

  @Test
  fun saysNothingOfWhatItDoesNotKnow() {
    assertTrue(RunRule.of(map, weather { it.copy(gustKmh = null) }).values.all { it.all.isEmpty() })
    val dark = RunRule.of(map, weather(snow = emptyList()) { it.copy(cloudCoverPct = null, cloudLowPct = null, rainMm = null) })
    for (a in dark.values.flatMap { it.all.values }) {
      assertNull(a.cloud)
      assertNull(a.sun)
      assertNull(a.snowFootCm)
      assertTrue(a.verdict != RunVerdict.Good && !a.sunny)
    }
  }

  /** The cold alone makes the snow hard; the fresh snow of the day, or of the day before, keeps it soft. */
  @Test
  fun saysHardSnowOnlyWithoutFreshSnow() {
    fun hard(fallen: Map<Long, Double>, day: Long) = RunRule.of(map, weather(fallen = fallen)).filterKeys { (it + 3600) / 86_400 == day }.values.sumOf { a -> a.all.values.count { it.snow == RunSnow.Hard } }
    val day = weather().hours.first().day + 1
    assertTrue(hard(emptyMap(), day) > 0)
    assertTrue(hard(mapOf(day to 4.9), day) > 0)
    assertEquals(0, hard(mapOf(day to 5.0), day))
    assertEquals(0, hard(mapOf(day - 1 to 5.0), day))
    assertTrue(hard(mapOf(day - 2 to 30.0), day) > 0)
  }

  @Test
  fun readsTheSnowBetweenTwoLevels() {
    assertEquals(11.0, RunRule.depthAt(snow, 900.0)!!, 0.0)
    assertEquals(95.5, RunRule.depthAt(snow, 1753.5)!!, 0.01)
    assertEquals(180.0, RunRule.depthAt(snow, 2500.0)!!, 0.0)
    assertNull(RunRule.depthAt(emptyList(), 1500.0))
  }

  private companion object {
    /** What the sketch took for every day (cm). */
    val FRESH = (20_000L..22_000L).associateWith { 7.5 }
  }
}
