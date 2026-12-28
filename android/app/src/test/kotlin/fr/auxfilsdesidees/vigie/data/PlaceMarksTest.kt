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
      """"fields":["curve","lat","lon"],"beaches":[[0,43.664,-1.444],[1,43.694,7.26],[7,40.0,1.0]],"attribution":"Tide: test."}"""
  private val snow =
    """{"status":"ok","areas":[{"id":"ski-a","snowModelStatus":"available","snowFillRatio":0.62,"topDepthCm":158},""" +
      """{"id":"ski-b","snowModelStatus":"outside_coverage","snowFillRatio":null,"topDepthCm":null}],"modelDate":"2026-12-24","attribution":"Snow: test."}"""

  private fun sea(hours: Double, id: String = PlaceMarks.beachId(43.664, -1.444)) =
    PlaceMarks.tideMark(PlaceMarks.tides(tides)!!.of[id], start + (hours * 3600).toLong())

  @Test
  fun `the sea rises from the low to the high water, then falls`() {
    assertEquals(TideMark(0.5, true, start + 6 * 3600), sea(17.0 / 6))
    assertEquals(TideMark(1.0, false, start + 730 * 60), sea(6.0))
    assertNull("past the curve", sea(13.0))
    assertNull("a beach not in the list", sea(2.0, PlaceMarks.beachId(43.68, -1.41)))
    assertNull("hardly any tide", sea(2.0, PlaceMarks.beachId(43.694, 7.26)))
    assertNull("a curve that is not there", sea(2.0, PlaceMarks.beachId(40.0, 1.0)))
  }

  @Test
  fun `the sheet of a beach has the waters to come of its pill, never one that is past`() {
    val turns = PlaceMarks.tides(tides)!!.of[PlaceMarks.beachId(43.664, -1.444)]!!
    val credit =
      "The FES2022 Tide product, AVISO (https://doi.org/10.24400/527896/A01-2024.004) | Calibration: REFMAR, SHOM (https://refmar.shom.fr)"
    // The high water of Brest an hour after that of the beach, and the next one.
    val coefficients = listOf(TideCoefficient(start + 7 * 3600, 85.0), TideCoefficient(start + 19 * 3600 + 1800, 78.0))
    fun at(hours: Double) = PlaceMarks.nextWaters(turns, start + (hours * 3600).toLong(), coefficients, credit)
    assertEquals(BeachTide(true, start + 6 * 3600, start + 730 * 60, 85, "FES2022 + REFMAR", credit), at(0.0))
    assertEquals("the high water of 6 h is past", BeachTide(false, null, start + 730 * 60, 85, "FES2022 + REFMAR", credit), at(6.5))
    assertNull("all past", at(13.0))
    assertNull("not in the list: never that of the next tide", PlaceMarks.nextWaters(turns, start + 7 * 3600, coefficients.drop(1), credit)!!.coefficient)
    // Nice: its pill has the flag alone, its sheet no hour.
    val nice = PlaceMarks.tides(tides)!!.of[PlaceMarks.beachId(43.694, 7.26)]!!
    assertEquals(BeachTide(null, null, null, null, "FES2022 + REFMAR", credit, hardly = true), PlaceMarks.nextWaters(nice, start + 3600, coefficients, credit))
    assertNull("a source the app does not know", TideSources.modelOf("$credit | GOT5.6"))
    assertNull(TideSources.modelOf(null))
  }

  @Test
  fun `a beach has the same id in the list of the places and in that of the tides`() {
    val places = TownWeather.places("""{"usable":true,"kind":"beach","fields":["lat","lon","name"],"places":[[43.664,-1.444,"Plage"],[43.694,7.26,"Nice"]]}""", TownKind.Beach)!!
    val of = PlaceMarks.tides(tides)!!.of
    assertEquals(listOf(true, true), places.map { it.id in of })
    // Touched, its point is rounded to four decimals.
    assertEquals(places[0].id, PlaceMarks.beachId(43.664 + 0.00001, -1.444 - 0.00001))
  }

  @Test
  fun `the French coefficient is for the Atlantic, Channel and North Sea coasts of mainland France`() {
    fun shown(lat: Double, lon: Double) = PlaceMarks.showsFrenchCoefficient(lat, lon)
    for ((lat, lon) in listOf(48.38 to -4.5, 48.65 to -2.0, 51.05 to 2.35, 43.48 to -1.56)) assertEquals(true, shown(lat, lon))
    // Plymouth, Donostia, Nice, Guadeloupe, the Réunion.
    for ((lat, lon) in listOf(50.37 to -4.14, 43.32 to -1.98, 43.69 to 7.27, 16.2 to -61.5, -21.1 to 55.3)) assertEquals(false, shown(lat, lon))
  }

  @Test
  fun `the snow of a model that stopped is drawn 15 days, then unknown`() {
    val now = 1_798_286_400L // 2026-12-26 12:00 UTC
    for (day in listOf("2026-12-25", "2026-12-16", "2026-12-11")) assertEquals(day, true, PlaceMarks.snowIsRecent(day, now))
    for (day in listOf("2026-12-10", "", "2026", null)) assertEquals(false, PlaceMarks.snowIsRecent(day, now))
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
          "towns-now.json" in url -> """{"usable":false,"reason":"not_ok"}"""
          "beach-tides.json" in url -> if (tidesDown) error("502") else tides
          "ski.json" in url -> snow
          else -> """{"towns":[{"lat":43.65,"lon":-1.45,"weather":$weather}],"attribution":null,"paused":false}"""
        }
      }
    val model = TownWeatherModel(backgroundScope, reader, { now })
    model.move(9.0)
    val town = TownInView("t", "Hossegor", 43.664, -1.444, 1.0)
    model.towns(listOf(town))
    runCurrent()
    assertEquals(listOf("towns-now.json", "towns.json"), asked)

    val beach = TownInView(PlaceMarks.beachId(43.664, -1.444), "Plage", 43.664, -1.444, 2.0, TownKind.Beach)
    val area = TownInView("ski-a", "Domaine", 43.664, -1.444, 3.0, TownKind.SkiArea, "ski-a")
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
    // The model stopped more than 15 days ago: the peaks are dashed.
    assertEquals(listOf(null, PlaceMark(), PlaceMark()), model.state.value.copy(snowDay = "2026-12-01").pills!!.map { it.mark })
  }
}
