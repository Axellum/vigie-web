package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.SeaMap
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownPlace
import fr.auxfilsdesidees.vigie.data.TownReading
import fr.auxfilsdesidees.vigie.data.TownWeather
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan
import kotlin.system.measureNanoTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for PR C (beaches and ski areas as town pills, ADR 0095 of the API, read from the site's short lists):
 * field-name parsing, the lists asked once, zoom thresholds, sort order, icon width & pill keys, nearest surf spot lookup (5 km),
 * and a 3-zoom benchmark across 7,707 rows.
 */
class TownPlacesMapTest {
  // The site's `/data/town-places.json?kind=<kind>` (vigie-web `src/lib/townPlaces.ts`, as of vigie-web#378): a ski area has
  // its id and its size, a beach has neither. The fields in another order here.
  private val skiList =
    """{"usable":true,"kind":"ski_area","fields":["name","id","lon","lat","drop_m","lifts"],"places":[["Abriès","ski-abries-ebfb",6.9511,44.8013,849,6],["Sans taille","ski-sans-taille",6.5,45.0,null,null]],"attribution":null}"""
  private val beachList =
    """{"usable":true,"kind":"beach","fields":["lat","lon","name"],"places":[[48.6835,-3.9247,"Aber ar Biliou"],[43.457,-1.577,""],[43.5,"x","Bad"]],"attribution":"Towns: x"}"""

  @Test
  fun `the site's short list is read by the names of its fields, a row it cannot place left out`() {
    // A ski area: its id in the API's catalogue (its Mountain page) and its size, which the catalogue may not know.
    assertEquals(
      listOf(
        TownPlace("ski-abries-ebfb", "Abriès", 44.8013, 6.9511, TownKind.SkiArea, "ski-abries-ebfb", lifts = 6, dropM = 849.0),
        TownPlace("ski-sans-taille", "Sans taille", 45.0, 6.5, TownKind.SkiArea, "ski-sans-taille"),
      ),
      TownWeather.places(skiList, TownKind.SkiArea),
    )
    // A beach has no id in the site's list: its pill is told apart by where it is, and it has no page of its own.
    assertEquals(
      listOf(TownPlace("beach@48.6835,-3.9247", "Aber ar Biliou", 48.6835, -3.9247, TownKind.Beach, placeId = null)),
      TownWeather.places(beachList, TownKind.Beach),
    )
    // A list that gives a beach an id (the site's before vigie-web#378) is read too.
    assertEquals(
      listOf(TownPlace("beach-x", "X", 1.0, 2.0, TownKind.Beach, "beach-x")),
      TownWeather.places("""{"usable":true,"kind":"beach","fields":["lat","lon","id","name"],"places":[[1,2,"beach-x","X"]]}""", TownKind.Beach),
    )
    // A list that holds no place is read, and empty.
    assertEquals(emptyList<TownPlace>(), TownWeather.places("""{"usable":true,"kind":"beach","fields":["lat","lon","name"],"places":[]}""", TownKind.Beach))
    // Not usable (the site could not read the API), another kind than the one asked, or not a list: not read.
    assertNull(TownWeather.places("""{"usable":false,"kind":"beach"}""", TownKind.Beach))
    assertNull(TownWeather.places(beachList.replace("\"usable\":true", "\"usable\":false"), TownKind.Beach))
    assertNull(TownWeather.places(skiList, TownKind.Beach))
    // Without a name or a position there is nothing to draw.
    assertNull(TownWeather.places("""{"usable":true,"kind":"beach","fields":["lat","lon"],"places":[[1,2]]}""", TownKind.Beach))
    assertNull(TownWeather.places("""{"usable":true,"kind":"beach","fields":["lat","name"],"places":[[1,"x"]]}""", TownKind.Beach))
    assertNull(TownWeather.places("[]", TownKind.Beach))
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun `the map asks the site's two short lists once, never the API's list of every town`() = runTest {
    val asked = mutableListOf<String>()
    var offline = true
    var beachDown = false
    val reader =
      SeaMapReader("https://api.test", "https://site.test") { url ->
        asked += url
        if (offline) throw java.io.IOException("offline")
        when {
          url == "https://site.test/data/town-places.json?kind=ski_area" -> skiList
          url == "https://site.test/data/town-places.json?kind=beach" -> if (beachDown) error("502") else beachList
          else -> error("unexpected $url")
        }
      }
    val model = TownWeatherModel(backgroundScope, reader)

    val ski = "https://site.test/data/town-places.json?kind=ski_area"
    val beach = "https://site.test/data/town-places.json?kind=beach"

    // Nothing read: the towns alone, and both lists are asked again the next time the map is shown.
    model.loadExtraPlaces()
    runCurrent()
    assertTrue(model.extraPlaces.value.isEmpty())
    assertEquals(listOf(ski, beach), asked)

    // One list down leaves the other, and only the missing one is asked again.
    offline = false
    beachDown = true
    model.loadExtraPlaces()
    runCurrent()
    assertEquals(listOf(TownKind.SkiArea), model.extraPlaces.value.map { it.kind }.distinct())
    assertEquals(listOf(ski, beach, ski, beach), asked)
    model.loadExtraPlaces()
    runCurrent()
    assertEquals(listOf(ski, beach, ski, beach, beach), asked)

    beachDown = false
    model.loadExtraPlaces()
    runCurrent()
    assertEquals(listOf(TownKind.SkiArea, TownKind.Beach), model.extraPlaces.value.map { it.kind }.distinct())
    assertEquals(listOf("ski-abries-ebfb", "ski-sans-taille", null), model.extraPlaces.value.map { it.placeId })

    // Once read, never asked again; and the API's list of every town with its weather is never asked.
    model.loadExtraPlaces()
    runCurrent()
    assertEquals(listOf(ski, beach, ski, beach, beach, beach), asked)
    assertTrue(asked.none { "/v1/towns/weather" in it })
  }

  @Test
  fun `beaches and ski areas respect zoom thresholds, pill keys and icon widths`() {
    val ski = TownPlace("ski-chamonix", "Aiguille du Midi", 45.879, 6.887, TownKind.SkiArea, "ski-chamonix")
    val beach = TownPlace("beach-ilbarritz", "Ilbarritz", 43.457, -1.577, TownKind.Beach, "beach-ilbarritz")
    val baseTown = TownInView("fr-64122", "Biarritz", 43.48, -1.56, order = 1_010_000.0)
    // The last of the towns the base map names: a village of the IGN's plan of the least importance.
    val village = TownInView("fr-64000", "SmallVillage", 43.49, -1.55, order = 1_075_000.0)
    val box = GeoBox(west = -2.5, south = 42.5, east = 8.0, north = 47.0)
    val proj: (Double, Double) -> TownPicker.At = { lat, lon -> TownPicker.At(((lon + 2.5) * 40).toFloat(), ((47.0 - lat) * 60).toFloat()) }

    val z45 = TownPicker.placesInView(listOf(ski, beach), zoom = 4.5, box = box, project = proj, width = 800f, height = 800f, covers = emptyList(), density = 1f)
    assertTrue("No ski or beach below zoom 5", z45.isEmpty())

    val z55 = TownPicker.placesInView(listOf(ski, beach), zoom = 5.5, box = box, project = proj, width = 800f, height = 800f, covers = emptyList(), density = 1f)
    assertEquals(listOf(TownKind.SkiArea), z55.map { it.kind })

    val z7 = TownPicker.placesInView(listOf(ski, beach), zoom = 7.0, box = box, project = proj, width = 800f, height = 800f, covers = emptyList(), density = 1f)
    assertEquals(setOf(TownKind.SkiArea, TownKind.Beach), z7.map { it.kind }.toSet())
    // After every town the base map names, the villages too; the ski areas before the beaches (the site's rule, vigie-web#378).
    assertTrue(z7.all { it.order > baseTown.order && it.order > village.order })
    assertTrue(z7.first { it.kind == TownKind.SkiArea }.order < z7.first { it.kind == TownKind.Beach }.order)

    // Pill width reserves the band of a beach or a ski area (25 dp, the card's), and pillKey distinguishes kinds.
    val r = TownReading("sun", 14.0, null, 0.0, null, null, true)
    assertEquals(TownPicker.pillWidth(r, "Test", TownKind.Town) + 25f, TownPicker.pillWidth(r, "Test", TownKind.Beach), 0.001f)
    assertEquals(TownPicker.pillWidth(r, "Test", TownKind.Town) + 25f, TownPicker.pillWidth(r, "Test", TownKind.SkiArea), 0.001f)
    assertNotEquals(TownWeather.pillKey(r, "Test", TownKind.Town), TownWeather.pillKey(r, "Test", TownKind.Beach))
    assertNotEquals(TownWeather.pillKey(r, "Test", TownKind.Beach), TownWeather.pillKey(r, "Test", TownKind.SkiArea))
  }

  @Test
  fun `the towns first, the villages too, then the ski areas by their size, then the beaches`() {
    val box = GeoBox(west = -2.5, south = 42.5, east = 8.0, north = 47.0)
    val proj: (Double, Double) -> TownPicker.At = { lat, lon -> TownPicker.At(((lon + 2.5) * 70).toFloat(), ((47.0 - lat) * 170).toFloat()) }
    fun town(name: String, lat: Double, order: Double) = TownInView("$name@$lat", name, lat, 2.0, order) to proj(lat, 2.0)
    fun ski(name: String, lat: Double, lifts: Int?, dropM: Double?, lon: Double = 2.0) =
      TownPlace("ski-$name", name, lat, lon, TownKind.SkiArea, "ski-$name", lifts, dropM)
    // One above the other, far enough for every pill to be drawn; the lists in no order. The names of the two ski areas of
    // six lifts are in the order their drops are not, so that the name alone would rank them the other way round.
    val base = listOf(town("Village", 46.5, 1_020_990.0), town("Town", 45.9, 1_010_500.0))
    val places =
      listOf(
        TownPlace("beach@43.0,2.0", "Beach", 43.0, 2.0, TownKind.Beach),
        ski("No size", 43.5, null, null),
        ski("Six, a small drop", 44.1, 6, 300.0),
        ski("Six, the big drop", 44.7, 6, 900.0),
        ski("Six, the big drop too", 44.4, 6, 900.0),
        ski("Big", 45.3, 40, 500.0),
      )
    val picked = TownPicker.select(base, places, zoom = 9.0, box = box, project = proj, width = 800f, height = 800f, covers = emptyList(), density = 1f)
    assertEquals(
      listOf("Town", "Village", "Big", "Six, the big drop", "Six, the big drop too", "Six, a small drop", "No size", "Beach"),
      picked.map { it.name },
    )

    // A place never takes a town's room: a ski area where a village stands is left out, the village keeps its pill.
    val onTheVillage = listOf(ski("Over the village", 46.5, 60, 1500.0))
    assertEquals(
      listOf("Town", "Village"),
      TownPicker.select(base, onTheVillage, zoom = 9.0, box = box, project = proj, width = 800f, height = 800f, covers = emptyList(), density = 1f).map { it.name },
    )
  }

  // The views vigie-web#378 was checked on, with the real ski areas of the Mont-Blanc and beaches of Hossegor of the site's
  // lists (their sizes too), read on 2026-12-20. The towns are where the site's search places them; their ranks are made up.
  private fun skiArea(lat: Double, lon: Double, name: String, lifts: Int, dropM: Int) =
    TownPlace("ski-$name", name, lat, lon, TownKind.SkiArea, "ski-$name", lifts, dropM.toDouble())

  private val montBlancSki =
    listOf(
      skiArea(45.8451, 6.6857, "Evasion Mont Blanc", 100, 1640),
      skiArea(46.0271, 6.6965, "Le Grand Massif", 64, 1795),
      skiArea(45.8451, 6.6857, "Megève/Saint-Gervais", 56, 1565),
      skiArea(46.0478, 6.6808, "Villages", 39, 1423),
      skiArea(45.7971, 6.6892, "Les Contamines", 25, 1287),
      skiArea(45.9968, 6.7053, "Flaine", 25, 910),
      skiArea(45.9479, 6.8686, "Brévent/Flégère (Chamonix)", 16, 1439),
      skiArea(45.8848, 6.7592, "Les Houches (Chamonix)", 14, 890),
      skiArea(46.0235, 6.9563, "Balme - Vallorcine", 9, 995),
      skiArea(45.964, 6.9453, "Les Grands Montets", 7, 1523),
      skiArea(45.9546, 6.7539, "Passy - Plaine Joux", 6, 393),
      skiArea(45.8891, 6.9116, "Aiguille du Midi (Chamonix)", 4, 2741),
      skiArea(45.9255, 6.884, "Les Planards (Chamonix)", 4, 188),
      skiArea(46.0039, 6.9527, "Vormaine", 4, 131),
      skiArea(46.017, 6.9156, "La Poya (Chamonix)", 2, 140),
      skiArea(45.8915, 6.8017, "Le Tourchet (Chamonix)", 2, 65),
      skiArea(45.9742, 6.9239, "Les Chosalets (Chamonix)", 1, 57),
    )

  private val hossegorBeaches =
    listOf(
      Triple(43.6675, -1.4311, "La plage Blanche"),
      Triple(43.6622, -1.4442, "Plage Centrale"),
      Triple(43.6514, -1.4465, "Plage Centrale"),
      Triple(43.6547, -1.4461, "Plage de l'Estacade"),
      Triple(43.6717, -1.4414, "Plage de la Gravière"),
      Triple(43.6402, -1.4488, "Plage de la Piste"),
      Triple(43.6458, -1.447, "Plage de la Savane"),
      Triple(43.6997, -1.439, "Plage des Bourdaines"),
      Triple(43.6647, -1.4311, "Plage des Chênes-Lièges"),
      Triple(43.68, -1.4406, "Plage des Culs Nus"),
      Triple(43.6867, -1.4407, "Plage des Estagnots"),
      Triple(43.6357, -1.4512, "Plage des Océanides"),
      Triple(43.6766, -1.4414, "Plage du Boîteux"),
      Triple(43.6621, -1.4285, "Plage du Parc"),
      Triple(43.7093, -1.4366, "Plage du Penon"),
      Triple(43.6495, -1.4463, "Plage du Prévent"),
      Triple(43.6795, -1.4274, "Plage du Rey"),
      Triple(43.6569, -1.4454, "Plage Notre-Dame"),
      Triple(43.6603, -1.4442, "Plage Sud"),
    ).map { (lat, lon, name) -> TownPlace("beach@$lat,$lon", name, lat, lon, TownKind.Beach) }

  /** A town or a village of the base map: its order as [TownPicker.candidate] gives it (class 1 a town, 2 a village). */
  private fun baseTown(name: String, lat: Double, lon: Double, cls: Int, rank: Int) =
    TownInView("$name@$lat,$lon", name, lat, lon, 1e6 + cls * 1e4 + rank * 10)

  private val montBlancTowns =
    listOf(
      baseTown("Chamonix-Mont-Blanc", 45.9237, 6.8693, 1, 8),
      baseTown("Les Houches", 45.8927, 6.8064, 2, 10),
      baseTown("Argentière", 45.984, 6.9269, 2, 12),
      baseTown("Vallorcine", 46.0282, 6.9258, 2, 12),
    )
  private val hossegorTowns =
    listOf(
      baseTown("Capbreton", 43.6424, -1.4312, 1, 9),
      baseTown("Hossegor", 43.6661, -1.4155, 2, 10),
      baseTown("Seignosse-Océan", 43.6968, -1.4313, 2, 13),
      baseTown("Seignosse", 43.6894, -1.3733, 2, 11),
    )

  /** A phone of 411 x 731 dp looking at ([lat0], [lon0]) at [zoom], as MapLibre projects it (tiles of 512 dp). */
  private class PhoneView(lat0: Double, lon0: Double, private val zoom: Double) {
    private val w = 411f
    private val h = 731f
    private val world = 512.0 * 2.0.pow(zoom)
    private fun x(lon: Double) = (lon + 180) / 360 * world
    private fun y(lat: Double) = (1 - ln(tan(Math.toRadians(lat)) + 1 / cos(Math.toRadians(lat))) / PI) / 2 * world
    private val left = x(lon0) - w / 2
    private val top = y(lat0) - h / 2
    private val project: (Double, Double) -> TownPicker.At = { lat, lon -> TownPicker.At((x(lon) - left).toFloat(), (y(lat) - top).toFloat()) }
    // Wider than the screen: a place off the screen is left out by `readable`, as a town is before it is given to `select`.
    private val box = GeoBox(west = lon0 - 3, south = lat0 - 3, east = lon0 + 3, north = lat0 + 3)

    /** The pills of the view, the most important first: the towns of the base map on the screen, and [places]. */
    fun pills(towns: List<TownInView>, places: List<TownPlace>): List<TownInView> {
      val base =
        towns.map { it to project(it.lat, it.lon) }.filter { (town, at) -> TownPicker.readable(at, TownPicker.pillWidth(null, town.name), w, h, emptyList(), 1f) }
      return TownPicker.select(base, places, zoom, box, project, w, h, emptyList(), 1f)
    }
  }

  private fun List<TownInView>.of(kind: TownKind) = filter { it.kind == kind }.map { it.name }

  @Test
  fun `on the views of vigie-web#378 the towns have the same pills with the places as without them`() {
    val views =
      listOf(
        Triple("Les Grands Montets, zoom 9", PhoneView(45.964, 6.9453, 9.0), montBlancTowns to montBlancSki),
        Triple("Les Grands Montets, zoom 10", PhoneView(45.964, 6.9453, 10.0), montBlancTowns to montBlancSki),
        Triple("Chamonix, zoom 11", PhoneView(45.9237, 6.8693, 11.0), montBlancTowns to montBlancSki),
        Triple("Hossegor, zoom 11", PhoneView(43.655, -1.41, 11.0), hossegorTowns to hossegorBeaches),
      )
    for ((name, view, lists) in views) {
      val (towns, places) = lists
      val alone = view.pills(towns, emptyList()).of(TownKind.Town)
      val withPlaces = view.pills(towns, places)
      assertTrue("$name: some town has its pill", alone.isNotEmpty())
      assertEquals("$name: the towns' pills", alone, withPlaces.of(TownKind.Town))
      assertTrue("$name: some place has a pill in the room left", withPlaces.any { it.kind != TownKind.Town })
      // The towns first, then the ski areas, then the beaches.
      assertEquals("$name: the order", withPlaces.sortedBy { it.order }, withPlaces)
    }
    // Les Houches, the village, keeps its pill beside the ski areas of its name (Chamonix, zoom 11).
    assertTrue("Les Houches" in PhoneView(45.9237, 6.8693, 11.0).pills(montBlancTowns, montBlancSki).of(TownKind.Town))
    // Capbreton, Hossegor and Seignosse-Océan keep theirs among the beaches (Hossegor, zoom 11).
    assertEquals(
      setOf("Capbreton", "Hossegor", "Seignosse-Océan", "Seignosse"),
      PhoneView(43.655, -1.41, 11.0).pills(hossegorTowns, hossegorBeaches).of(TownKind.Town).toSet(),
    )
  }

  @Test
  fun `Les Grands Montets leave their room to Argentiere at zooms 9 and 10, and have their pill at zoom 11`() {
    // Argentière, a village 2.6 km away, keeps the room at zooms 9 and 10 (as on the site); closer, both have their pill.
    for (zoom in listOf(9.0, 10.0)) {
      val pills = PhoneView(45.964, 6.9453, zoom).pills(montBlancTowns, montBlancSki)
      assertTrue("zoom $zoom: Argentière", "Argentière" in pills.of(TownKind.Town))
      assertTrue("zoom $zoom: no pill of Les Grands Montets", "Les Grands Montets" !in pills.of(TownKind.SkiArea))
    }
    val close = PhoneView(45.964, 6.9453, 11.0).pills(montBlancTowns, montBlancSki)
    assertTrue("Argentière" in close.of(TownKind.Town))
    assertTrue("Les Grands Montets" in close.of(TownKind.SkiArea))
    // Between the two ski areas of Argentière, too close for both at zoom 10: the one of 7 lifts, not Les Chosalets (1 lift),
    // which its name would put first.
    val two = montBlancSki.filter { it.name == "Les Grands Montets" || it.name == "Les Chosalets (Chamonix)" }
    assertEquals(listOf("Les Grands Montets"), PhoneView(45.964, 6.9453, 10.0).pills(emptyList(), two).of(TownKind.SkiArea))
  }

  @Test
  fun `between two ski areas too close for both, the one with more lifts has the pill`() {
    // Les Houches (14 lifts) and the Aiguille du Midi (4 lifts), 12 km apart: the site's own case (e2e/town-places.spec.ts).
    val two = montBlancSki.filter { it.name == "Les Houches (Chamonix)" || it.name == "Aiguille du Midi (Chamonix)" }
    assertEquals(listOf("Les Houches (Chamonix)"), PhoneView(45.91, 6.84, 9.0).pills(emptyList(), two).of(TownKind.SkiArea))
    // Closer, the smaller one has its pill too.
    assertTrue("Aiguille du Midi (Chamonix)" in PhoneView(45.8891, 6.9116, 11.0).pills(emptyList(), two).of(TownKind.SkiArea))
  }

  @Test
  fun `nearestSpotId returns closest surf spot within 5 km and null beyond`() {
    val spots =
      listOf(
        CatalogueSpot("bidart-ilbarritz", "Ilbarritz", "Bidart", 43.4565, -1.5765),
        CatalogueSpot("hossegor-nord", "La Nord", "Hossegor", 43.6680, -1.4440),
      )
    assertEquals("bidart-ilbarritz", SeaMap.nearestSpotId(spots, 43.4570, -1.5770, maxKm = 5.0))
    assertNull(SeaMap.nearestSpotId(spots, 43.7000, 7.2600, maxKm = 5.0))
  }

  @Test
  fun `layout across 7707 rows stays capped at 40 pills and fast at zooms 5_6, 8 and 10`() {
    val towns = List(3832) { i -> TownPlace("t-$i", "Town $i", 42.0 + (i % 90) * 0.1, -4.0 + (i / 90) * 0.25, TownKind.Town, null) }
    val skis = List(251) { i -> TownPlace("s-$i", "Ski $i", 44.5 + (i % 25) * 0.08, 5.5 + (i / 25) * 0.2, TownKind.SkiArea, "s-$i") }
    val beaches = List(3624) { i -> TownPlace("b-$i", "Beach $i", 42.5 + (i % 120) * 0.05, -2.0 + (i / 120) * 0.35, TownKind.Beach, "b-$i") }
    val extras = skis + beaches
    val all = towns + extras
    assertEquals(7707, all.size)

    val cases =
      listOf(
        Triple(5.6, GeoBox(-5.0, 41.0, 9.5, 51.5), 1000f to 1600f),
        Triple(8.0, GeoBox(-2.8, 42.8, 0.2, 44.8), 360f to 640f),
        Triple(10.0, GeoBox(-1.9, 43.3, -1.2, 43.8), 360f to 640f),
      )
    for ((zoom, box, dims) in cases) {
      val (w, h) = dims
      val proj: (Double, Double) -> TownPicker.At = { lat, lon ->
        TownPicker.At((((lon - box.west) / (box.east - box.west)) * w).toFloat(), (((box.north - lat) / (box.north - box.south)) * h).toFloat())
      }
      val base =
        towns
          .filter { it.lat in box.south..box.north && it.lon in box.west..box.east }
          .map { t -> TownInView(t.id, t.name, t.lat, t.lon, 1_010_000.0) to proj(t.lat, t.lon) }

      // Warm up JIT once per zoom shape before timing.
      TownPicker.select(base, emptyList(), zoom, box, proj, w, h, emptyList(), 1f)
      TownPicker.select(base, extras, zoom, box, proj, w, h, emptyList(), 1f)

      var before = emptyList<TownInView>()
      val beforeNs = measureNanoTime {
        before = TownPicker.select(base, emptyList(), zoom, box, proj, w, h, emptyList(), 1f)
      }
      var after = emptyList<TownInView>()
      val afterNs = measureNanoTime {
        after = TownPicker.select(base, extras, zoom, box, proj, w, h, emptyList(), 1f)
      }
      val beforeMs = beforeNs / 1_000_000.0
      val afterMs = afterNs / 1_000_000.0
      val cTown = after.count { it.kind == TownKind.Town }
      val cSki = after.count { it.kind == TownKind.SkiArea }
      val cBeach = after.count { it.kind == TownKind.Beach }
      println(
        "BENCH z=$zoom total=${all.size} before_pills=${before.size} before_ms=${"%.2f".format(beforeMs)} " +
          "after_pills=${after.size} (town=$cTown ski=$cSki beach=$cBeach) after_ms=${"%.2f".format(afterMs)}"
      )
      assertTrue("Pill count must stay <= 40 (got ${after.size})", after.size <= TownWeather.PER_REQUEST)
      assertTrue("Layout at z=$zoom must stay fast (got ${afterMs}ms)", afterMs < 200.0)
    }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun `townSheet resolves beach spot within 5 km and ski area id, hiding buttons when absent`() = runTest {
    val disp = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(disp)
    try {
      val overview =
        """
        {
          "spots": [
            {"id": "bidart-ilbarritz", "name": "Ilbarritz", "place": "Bidart", "lat": 43.4565, "lon": -1.5765, "activities": {}}
          ]
        }
        """
          .trimIndent()
      val style = """{"version":8,"sources":{},"layers":[]}"""
      val reader =
        SeaMapReader("https://api.test", "https://site.test") { url ->
          when {
            url.endsWith("/data/basemap/dark.json") -> style
            url.endsWith("/v1/activities/overview") -> overview
            url.endsWith("/v1/surf/overview") -> """{"spots":[]}"""
            else -> "{}"
          }
        }
      val vm = SeaMapViewModel(reader, { emptyList() }, work = disp)
      vm.load()
      advanceUntilIdle()

      val nearBeach = vm.townSheet(Place("Ilbarritz", 43.457, -1.577), TownKind.Beach, "beach-ilbarritz")
      assertEquals(TownKind.Beach, nearBeach.kind)
      assertEquals("bidart-ilbarritz", nearBeach.beachSpotId)
      assertNull(nearBeach.skiAreaId)

      val farBeach = vm.townSheet(Place("Nice", 43.700, 7.260), TownKind.Beach, "beach-nice")
      assertEquals(TownKind.Beach, farBeach.kind)
      assertNull(farBeach.beachSpotId)
      // The spot is the beach's button within 5 km: 4 km to the north of it, not 8 km.
      assertEquals("bidart-ilbarritz", vm.townSheet(Place("North", 43.4925, -1.5765), TownKind.Beach, "beach-north").beachSpotId)
      assertNull(vm.townSheet(Place("Farther north", 43.5285, -1.5765), TownKind.Beach, "beach-farther").beachSpotId)

      val skiWithId = vm.townSheet(Place("Chamonix", 45.879, 6.887), TownKind.SkiArea, "ski-chamonix")
      assertEquals(TownKind.SkiArea, skiWithId.kind)
      assertEquals("ski-chamonix", skiWithId.skiAreaId)
      assertNull(skiWithId.beachSpotId)

      val skiNoId = vm.townSheet(Place("Unknown", 45.879, 6.887), TownKind.SkiArea, null)
      assertNull(skiNoId.skiAreaId)

      val town = vm.townSheet(Place("Paris", 48.857, 2.352), TownKind.Town, null)
      assertEquals(TownKind.Town, town.kind)
      assertNull(town.beachSpotId)
      assertNull(town.skiAreaId)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun `french and english strings define beach and ski labels and buttons`() {
    val fr = File("src/main/res/values/strings.xml").readText()
    val en = File("src/main/res/values-en/strings.xml").readText()
    val expectedFr =
      mapOf(
        "map_kind_beach" to "Plage",
        "map_kind_ski" to "Domaine skiable",
        "map_go_beach" to "Plage",
        "map_go_mountain" to "Montagne",
      )
    val expectedEn =
      mapOf(
        "map_kind_beach" to "Beach",
        "map_kind_ski" to "Ski area",
        "map_go_beach" to "Beach",
        "map_go_mountain" to "Mountain",
      )
    expectedFr.forEach { (k, v) -> assertTrue("FR missing $k=$v", fr.contains("""<string name="$k">$v</string>""")) }
    expectedEn.forEach { (k, v) -> assertTrue("EN missing $k=$v", en.contains("""<string name="$k">$v</string>""")) }
  }
}
