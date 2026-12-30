package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.map.SeaMapViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for adding ski resorts via place search, Settings (`KeptNearby`), and the Map (`MapActivity.Ski`).
 * No network access: every API answer is replayed in memory.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SkiResortSearchTest {
  private class MemoryPrefs : KeyValue {
    private val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  @Before
  fun setUpMain() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDownMain() {
    Dispatchers.resetMain()
  }

  private val alpeResponse =
    """{"count":2,"areas":[
      {"id":"ski-alpe-cermis","name":"Alpe Cermis","lat":46.2568,"lon":11.4915,"distance_km":null,"foot_m":857,"top_m":2230,"lifts":8,"country":"IT"},
      {"id":"ski-alpe-d-huez","name":"Alpe d'Huez Grand Domaine","lat":45.1084,"lon":6.1,"distance_km":null,"foot_m":1121,"top_m":3303,"lifts":67,"country":"FR"}
    ],"attribution":"OSM + IGN"}"""

  private val deuxAlpesResponse =
    """{"count":1,"areas":[
      {"id":"ski-les-deux-alpes","name":"Les Deux Alpes","lat":45.0089,"lon":6.155,"distance_km":null,"foot_m":1282,"top_m":3511,"lifts":40,"country":"FR"}
    ],"attribution":"OSM + IGN"}"""

  @Test
  fun `skiAreaHits ranks French areas first then by lift count`() {
    val (hits, credit) = VigieParser.skiAreaHits(alpeResponse)
    assertEquals(listOf("ski-alpe-d-huez", "ski-alpe-cermis"), hits.map { it.skiAreaId })
    assertEquals(1121, hits[0].footM)
    assertEquals(3303, hits[0].topM)
    assertEquals(67, hits[0].lifts)
    assertEquals("OSM + IGN", credit)
  }

  @Test
  fun `skiQueryVariant swaps common French numerals and words`() {
    assertEquals("Les deux Alpes", VigieRepository.skiQueryVariant("Les 2 Alpes"))
    assertEquals("Les 2 Alpes", VigieRepository.skiQueryVariant("Les Deux Alpes"))
    assertEquals("Les trois Vallées", VigieRepository.skiQueryVariant("Les 3 Vallées"))
    assertEquals("Les 3 Vallées", VigieRepository.skiQueryVariant("Les Trois Vallées"))
    assertNull(VigieRepository.skiQueryVariant("Chamonix"))
  }

  @Test
  fun `searchPlaces finds Alpe d Huez even when places json returns nothing`() = runTest {
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        siteUrl = "https://site.test",
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, _ ->
        when {
          url.contains("/data/places.json") -> """{"places":[],"attribution":"GeoNames"}"""
          url.contains("/v1/ski/areas") -> alpeResponse
          else -> error("unexpected $url")
        }
      }
    val (hits, credit) = repo.searchPlaces("Alpe d'Huez")
    assertEquals(2, hits.size)
    assertEquals("Alpe d'Huez Grand Domaine", hits[0].name)
    assertEquals("ski-alpe-d-huez", hits[0].skiAreaId)
    assertTrue(credit.orEmpty().contains("GeoNames"))
    assertTrue(credit.orEmpty().contains("OSM + IGN"))
  }

  @Test
  fun `searchPlaces retries Deux Alpes when 2 Alpes returns zero ski areas`() = runTest {
    val asked = mutableListOf<String>()
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        siteUrl = "https://site.test",
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, _ ->
        asked += url
        when {
          url.contains("/data/places.json") -> """{"places":[],"attribution":"GeoNames"}"""
          url.contains("q=Les+2+Alpes") -> """{"count":0,"areas":[],"attribution":"OSM"}"""
          url.contains("q=Les+deux+Alpes") -> deuxAlpesResponse
          else -> error("unexpected $url")
        }
      }
    val (hits, _) = repo.searchPlaces("Les 2 Alpes")
    assertEquals("Les Deux Alpes", hits.single().name)
    assertEquals("ski-les-deux-alpes", hits.single().skiAreaId)
    assertTrue(asked.any { it.contains("Les+deux+Alpes") })
  }

  @Test
  fun `searchPlaces puts ski area ahead of IGN hamlets and right after a populated town`() {
    val hamlets = listOf(PlaceHit("le Serre Chevalier", "Var", "FR", 43.2, 6.1, null))
    val skiSerre = listOf(PlaceHit("Serre Chevalier", null, "FR", 44.94, 6.56, null, skiAreaId = "ski-serre", footM = 1200, topM = 2800, lifts = 55))
    val mergedSerre = VigieRepository.mergePlaceAndSkiHits(hamlets, skiSerre)
    assertEquals("ski-serre", mergedSerre.first().skiAreaId)

    val varTown = listOf(
      PlaceHit("Les Arcs", "Provence-Alpes-Côte d'Azur", "FR", 43.46, 6.47, 5910),
      PlaceHit("les Arcs", "Loire", "FR", 45.54, 4.59, null),
    )
    val skiArcs = listOf(PlaceHit("Les Arcs / Peisey-Vallandry", null, "FR", 45.57, 6.82, null, skiAreaId = "ski-arcs", footM = 1200, topM = 3226, lifts = 52))
    val mergedArcs = VigieRepository.mergePlaceAndSkiHits(varTown, skiArcs)
    assertEquals(listOf("Les Arcs", "Les Arcs / Peisey-Vallandry", "les Arcs"), mergedArcs.map { it.name })
    assertEquals("ski-arcs", mergedArcs[1].skiAreaId)
  }

  @Test
  fun `a ski area of France comes before the larger town abroad of its name`() {
    // The answers of 27/12/2026: the site puts the far larger namesake abroad first.
    val valberg = listOf(PlaceHit("Vålberg", "Värmland", "SE", 59.4, 13.19, 2848), PlaceHit("Valberg", "Provence-Alpes-Côte d'Azur", "FR", 44.1, 6.93, null))
    val skiValberg = listOf(PlaceHit("Domaine skiable Valberg", null, "FR", 44.0786, 6.9441, null, skiAreaId = "ski-valberg"))
    assertEquals("ski-valberg", VigieRepository.mergePlaceAndSkiHits(valberg, skiValberg).first().skiAreaId)
    val isola = listOf(PlaceHit("Isola", "Lazio", "IT", 41.68, 13.57, 22859))
    val skiIsola = listOf(PlaceHit("Isola 2000", null, "FR", 44.18, 7.16, null, skiAreaId = "ski-isola"))
    assertEquals(listOf("Isola 2000", "Isola"), VigieRepository.mergePlaceAndSkiHits(isola, skiIsola).map { it.name })
    for (name in listOf("Isola", "Domaine d'Isola", "Domaine skiable de l'Isola", "Station de ski Isola 2000")) {
      val area = listOf(PlaceHit(name, null, "FR", 44.18, 7.16, null, skiAreaId = "ski-isola"))
      assertEquals(name, "ski-isola", VigieRepository.mergePlaceAndSkiHits(isola, area).first().skiAreaId)
    }
    // The town keeps its place when the ski area is abroad, or of another name.
    val davos = listOf(PlaceHit("Davos", "Grisons", "CH", 46.8, 9.84, 10862))
    val skiDavos = listOf(PlaceHit("Davos Parsenn", null, "CH", 46.83, 9.81, null, skiAreaId = "ski-davos"))
    assertEquals("Davos", VigieRepository.mergePlaceAndSkiHits(davos, skiDavos).first().name)
    for (name in listOf("Isolaccia", "Domaine skiable Isolaccia", "Col d'Isola")) {
      val other = listOf(PlaceHit(name, null, "FR", 44.0, 7.0, null, skiAreaId = "ski-other"))
      assertEquals(name, "IT", VigieRepository.mergePlaceAndSkiHits(isola, other).first().country)
    }
  }

  @Test
  fun `searchPlaces keeps towns when ski areas endpoint fails`() = runTest {
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        siteUrl = "https://site.test",
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, _ ->
        when {
          url.contains("/data/places.json") ->
            """{"places":[{"name":"Brest","region":"Bretagne","cc":"FR","lat":48.39,"lon":-4.48,"population":139000}],"attribution":"GeoNames"}"""
          url.contains("/v1/ski/areas") -> throw java.io.IOException("timeout")
          else -> error("unexpected $url")
        }
      }
    val (hits, _) = repo.searchPlaces("Brest")
    assertEquals(listOf("Brest"), hits.map { it.name })
    assertNull(hits[0].skiAreaId)
  }

  @Test
  fun `searchPlaces does not say that nothing is found when the ski areas could not be looked for`() = runTest {
    var ski: Int? = 502
    val repo =
      VigieRepository.forTest(baseUrl = "https://api.test", siteUrl = "https://site.test", io = UnconfinedTestDispatcher(testScheduler)) { url, _ ->
        when {
          url.contains("/data/places.json") -> """{"places":[],"attribution":"GeoNames"}"""
          url.contains("/v1/ski/areas") -> ski?.let { throw ApiException(it) } ?: """{"count":0,"areas":[],"attribution":"OSM"}"""
          else -> error("unexpected $url")
        }
      }
    assertEquals(502, runCatching { repo.searchPlaces("Valmeinier") }.exceptionOrNull().let { (it as ApiException).status })
    ski = null
    assertEquals(emptyList<PlaceHit>(), repo.searchPlaces("Valmeinier").first)
  }

  @Test
  fun `KeptNearby keep and unkeep are idempotent`() {
    val kept = KeptNearby(MemoryPrefs())
    assertEquals(listOf("ski-a"), kept.keep("ski-a"))
    assertEquals(listOf("ski-a"), kept.keep("ski-a"))
    assertEquals(listOf("ski-a", "ski-b"), kept.keep("ski-b"))
    assertEquals(listOf("ski-b"), kept.unkeep("ski-a"))
    assertEquals(listOf("ski-b"), kept.unkeep("ski-a"))
  }

  @Test
  fun `areasByBox parses null distance_km and ranks largest ski areas first`() {
    val c = NearbyParser.areasByBox(alpeResponse)
    assertEquals(listOf("ski-alpe-d-huez", "ski-alpe-cermis"), c.items.map { it.id })
    assertEquals(0.0, c.items[0].distanceKm, 0.0)
    assertEquals("FR", c.items[0].country)
    val pins = SeaMap.skiPins(c.items)
    assertEquals(0, pins[0].rank)
    assertEquals(2, pins[1].rank)
    assertTrue(pins[0].text.orEmpty().contains("Alpe"))
    assertEquals("1\u00A0121 – 3\u00A0303\u00A0m", Words.skiRange(1121, 3303))
  }

  @Test
  fun `map Ski activity loads areas in view, avoids redundant calls inside padded box, and opens Ski sheet`() = runTest {
    val asked = mutableListOf<String>()
    val reader =
      SeaMapReader("https://api.test", "https://site.test") { url ->
        asked += url
        when {
          url.contains("/v1/ski/areas?bbox=") -> alpeResponse
          url.contains("/v1/point?") -> fixture("point_lorient.json")
          else -> """{"spots":[]}"""
        }
      }
    val vm =
      SeaMapViewModel(
        reader = reader,
        searchPlaces = {
          listOf(PlaceHit("Alpe d'Huez Grand Domaine", null, "FR", 45.1084, 6.1, null, skiAreaId = "ski-alpe-d-huez", footM = 1121, topM = 3303, lifts = 67))
        },
        work = UnconfinedTestDispatcher(testScheduler),
      )
    val box = GeoBox(west = 5.8, south = 44.9, east = 6.5, north = 45.4)
    vm.moveMap(box)
    // Not in Ski activity yet: zero ski API calls.
    assertEquals(0, asked.count { it.contains("/v1/ski/areas") })

    vm.choose(MapActivity.Ski)
    advanceUntilIdle()
    assertEquals(1, asked.count { it.contains("/v1/ski/areas?bbox=") })
    assertEquals(2, vm.ui.value.pins.size)
    val alpe = vm.skiArea("ski-alpe-d-huez")
    assertNotNull(alpe)

    // Small pan inside already padded box: no redundant network call.
    vm.moveMap(GeoBox(west = 5.85, south = 44.95, east = 6.45, north = 45.35))
    advanceUntilIdle()
    assertEquals(1, asked.count { it.contains("/v1/ski/areas?bbox=") })

    // Opening the Ski sheet reads /v1/point for its coordinates.
    vm.open(SeaMapViewModel.Sheet.Ski(alpe!!))
    advanceUntilIdle()
    assertTrue(vm.sheet.value is SeaMapViewModel.Sheet.Ski)
    assertNotNull(vm.towns.value[alpe.let { Place(it.name, it.lat, it.lon) }.pointKey]?.point)

    // Map search exposes skiAreaId and elevation detail.
    vm.search("Alpe")
    advanceUntilIdle()
    val hit = vm.search.value.hits.single()
    assertEquals("ski-alpe-d-huez", hit.skiArea?.id)
    assertTrue(hit.detail.orEmpty().contains("3\u00A0303"))
    // The area the map has already is the one opened.
    assertEquals(SeaMapViewModel.Sheet.Ski(alpe), vm.sheetOf(hit))
  }

  @Test
  fun `an area found by the search opens its own sheet, though the map never drew it`() = runTest {
    // The real answer for « Avoriaz », on 29/12/2026: searched from the Landes, its sheet was that of a town.
    val avoriaz =
      """{"count":1,"areas":[{"id":"ski-avoriaz-b83a","name":"Avoriaz","lat":46.18,"lon":6.79,"distance_km":null,"foot_m":966,"top_m":2244,
        "lifts":35,"lift_kinds":{"gondola":3,"chair":18,"drag":13},"country":"FR"}],"attribution":"IGN"}"""
    val asked = mutableListOf<String>()
    val vm =
      SeaMapViewModel(
        reader =
          SeaMapReader("https://api.test", "https://site.test") { url ->
            asked += url
            if (url.contains("/v1/point?")) fixture("point_lorient.json") else if (url.contains("/v1/vigilances")) fixture("vigilances_ajaccio.json") else """{"spots":[]}"""
          },
        searchPlaces = { VigieParser.skiAreaHits(avoriaz).first + PlaceHit("Avoriaz", "Haute-Savoie", "FR", 46.19, 6.77, null, commune = "Morzine") },
        work = UnconfinedTestDispatcher(testScheduler),
      )
    vm.search("Avoriaz")
    advanceUntilIdle()
    val (area, town) = vm.search.value.hits
    assertNull(vm.skiArea("ski-avoriaz-b83a"))

    val sheet = vm.sheetOf(area) as SeaMapViewModel.Sheet.Ski
    assertEquals("ski-avoriaz-b83a", sheet.area.id)
    assertEquals("35 remontées (3 télécabines, 18 télésièges, 13 téléskis) · 966 à 2\u00A0244\u00A0m · sur le domaine", NearbyBoard.areaLine(sheet.area))
    // Its official warnings are read with the weather of its place, and the area itself is not asked again.
    vm.open(sheet)
    advanceUntilIdle()
    assertEquals(1, asked.count { it.contains("/v1/vigilances") })
    assertNotNull(vm.towns.value[sheet.place.pointKey]?.warnings)
    assertEquals(0, asked.count { it.contains("/v1/ski/areas") })

    // The village of that name keeps its own.
    assertEquals(Place("Avoriaz", 46.19, 6.77, town.detail), (vm.sheetOf(town) as SeaMapViewModel.Sheet.Town).place)
  }
}
