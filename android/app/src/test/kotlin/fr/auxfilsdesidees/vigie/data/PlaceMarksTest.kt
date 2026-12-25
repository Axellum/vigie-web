package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.map.TownInView
import fr.auxfilsdesidees.vigie.ui.map.TownPillArt
import fr.auxfilsdesidees.vigie.ui.map.TownWeatherModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The tide of the beaches and the snow of the ski areas on the map's pills, as the site's `placeMarks.ts`. */
class PlaceMarksTest {
  private val start = 1_798_221_600L // 2026-12-25 18:00 UTC
  // The site's `/data/beach-tides.json`, its fields in another order here: the Landes, and Nice, which hardly has a tide.
  private val tides =
    """{"usable":true,"startUtc":$start,"endUtc":${start + 194_400},"curves":[[[-20,0,-180],[360,1,200],[730,0,-190]],[[-100,0,-6],[280,1,8]]],""" +
      """"fields":["curve","lat","lon"],"beaches":[[0,43.6641,-1.4437],[1,43.694,7.26],[7,40.0,1.0]],"attribution":"Tide: test."}"""
  private val snow =
    """{"status":"ok","areas":[{"id":"ski-a","snowModelStatus":"available","snowFillRatio":0.62,"topDepthCm":158},""" +
      """{"id":"ski-b","snowModelStatus":"outside_coverage","snowFillRatio":null,"topDepthCm":null}],"attribution":"Snow: test."}"""

  private fun sea(hours: Double, id: String = PlaceMarks.beachId(43.6641, -1.4437)) =
    PlaceMarks.tideMark(PlaceMarks.tides(tides)!!.of[id], start + (hours * 3600).toLong())

  @Test
  fun `the sea rises from the low to the high water, then falls`() {
    assertEquals(TideMark(0.5, true, start + 6 * 3600), sea(17.0 / 6)!!.let { it.copy(full = Math.round(it.full * 100) / 100.0) })
    assertEquals(TideMark(1.0, false, start + 730 * 60), sea(6.0))
    assertNull("past the curve", sea(13.0))
    assertNull("a beach not in the list", sea(2.0, PlaceMarks.beachId(43.68, -1.41)))
    assertNull("hardly any tide", sea(2.0, PlaceMarks.beachId(43.694, 7.26)))
    assertNull("a curve that is not there", sea(2.0, PlaceMarks.beachId(40.0, 1.0)))
  }

  @Test
  fun `the snow is unknown outside the model, never bare`() {
    val of = PlaceMarks.snow(snow)!!.of
    assertEquals(SnowMark(0.62, 158), of["ski-a"])
    assertEquals(SnowMark(null, null), of["ski-b"])
    assertNotEquals(PlaceMark(snow = SnowMark(0.0, 0)).key, PlaceMark(snow = of["ski-b"]).key)
    assertNotEquals("a little snow is not none", PlaceMark(snow = SnowMark(0.01, 5)).key, PlaceMark(snow = SnowMark(0.0, 0)).key)
  }

  @Test
  fun `an answer the site cannot give is not one`() {
    assertNull(PlaceMarks.tides("""{"usable":false}"""))
    assertNull(PlaceMarks.snow("""{"status":"unavailable","areas":[]}"""))
  }

  @Test
  fun `the drawing keeps the site's measures`() {
    assertEquals(0.12f, TownPillArt.water(TideMark(0.0, true, 0)), 0.001f)
    assertEquals(0.88f, TownPillArt.water(TideMark(1.0, true, 0)), 0.001f)
    assertEquals(1.4f, TownPillArt.snowLine(0.0), 0.001f)
    assertEquals(6.09f, TownPillArt.snowLine(0.05), 0.001f)
    assertEquals(15.4f, TownPillArt.snowLine(1.0), 0.001f)
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun `the pills have the tide and the snow of the moment, asked once a place is in view`() = runTest {
    var now = (start + 2 * 3600) * 1000
    var tidesDown = true
    val asked = ArrayList<String>()
    val hour = start + 2 * 3600
    val weather =
      """{"lat":43.65,"lon":-1.45,"utcOffsetS":3600,"current":{"tempC":12},"hourly":[{"t":$hour,"tempC":12},{"t":${hour + 6 * 3600},"tempC":11}],""" +
        """"daily":[{"date":"2026-12-27","tmaxC":13,"tminC":5}]}"""
    val reader =
      SeaMapReader(baseUrl = "https://api.test", siteUrl = "https://site.test") { url ->
        asked += url.substringAfter("/data/").substringBefore("?")
        when {
          "beach-tides.json" in url -> if (tidesDown) error("502") else tides
          "ski.json" in url -> snow
          else -> """{"towns":[{"lat":43.65,"lon":-1.45,"weather":$weather}],"attribution":null,"paused":false}"""
        }
      }
    val model = TownWeatherModel(backgroundScope, reader, { now })
    model.move(9.0)
    val town = TownInView("t", "Hossegor", 43.6641, -1.4437, 1.0)
    model.towns(listOf(town))
    runCurrent()
    assertEquals(listOf("towns.json"), asked)

    val beach = TownInView(PlaceMarks.beachId(43.6641, -1.4437), "Plage", 43.6641, -1.4437, 2.0, TownKind.Beach)
    val area = TownInView("ski-a", "Domaine", 43.6641, -1.4437, 3.0, TownKind.SkiArea, "ski-a")
    model.towns(listOf(town, beach, area))
    runCurrent()
    model.sync()
    runCurrent()
    assertEquals(1, asked.count { it == "beach-tides.json" })
    assertEquals(1, asked.count { it == "ski.json" })
    assertEquals(listOf(null, PlaceMark(), PlaceMark(snow = SnowMark(0.62, 158))), model.state.value.pills!!.map { it.mark })

    // Asked again five minutes later, then no more.
    tidesDown = false
    now += 301_000
    model.sync()
    runCurrent()
    model.sync()
    runCurrent()
    assertEquals(2, asked.count { it == "beach-tides.json" })
    assertEquals(true, model.state.value.pills!![1].mark!!.tide!!.rising)
    assertEquals(mapOf(TownKind.Beach to "Tide: test.", TownKind.SkiArea to "Snow: test."), model.state.value.markCredits)
    // In two days, a whole day: no tide.
    model.choose(6)
    assertEquals(listOf(null, PlaceMark(), PlaceMark(snow = SnowMark(0.62, 158))), model.state.value.pills!!.map { it.mark })
  }
}
