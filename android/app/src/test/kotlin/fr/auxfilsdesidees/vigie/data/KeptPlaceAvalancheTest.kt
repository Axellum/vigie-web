package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A kept place near a massif border is read at the 0.01° node (Rule 6 / ADR 0092): `/v1/point` returns the node's massif
 * (`Thabor` for Briançon, none for La Motte-Servolex), whereas `/v1/avalanches?...&cell=0.01` lists every massif the cell
 * touches (`cell_regions`). The app resolves the place's own massif locally with `regionAt`, like the site's `avalancheOfPlace`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KeptPlaceAvalancheTest {
  private val outlines by lazy {
    AvalancheRegions.parse(File("src/main/assets/avalanche-regions.json").readText(Charsets.UTF_8))
  }

  private val fixture by lazy {
    val text = requireNotNull(javaClass.classLoader?.getResource("avalanche_cell_regions_live.json")) { "missing fixture" }.readText()
    Json.parseToJsonElement(text).jsonObject
  }

  private val briancon = Place("Briançon", 44.898, 6.644, "Provence-Alpes-Côte d'Azur")
  private val motteServolex = Place("La Motte-Servolex", 45.597, 5.878, "Auvergne-Rhône-Alpes")
  private val cauterets = Place("Cauterets", 42.889, -0.114, "Occitanie")
  private val lorient = Place("Lorient", 47.7483, -3.3749, "Bretagne")
  private val nowSec = 1_797_759_632L

  private class MemoryShelf : Shelf {
    val map = mutableMapOf<String, String>()

    override fun read(name: String): String? = map[name]

    override fun write(name: String, text: String) {
      map[name] = text
    }

    override fun delete(name: String) {
      map.remove(name)
    }

    override fun names(): List<String> = map.keys.toList()
  }

  @Before
  fun setUp() {
    LangRes.french()
  }

  @After
  fun tearDown() {
    LangRes.french()
  }

  @Test(timeout = 10_000)
  fun `Briancon uses Queyras from cell_regions instead of Thabor from the 0_01 node`() = runTest {
    val asked = mutableListOf<String>()
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        clock = { nowSec * 1000 },
        io = UnconfinedTestDispatcher(testScheduler),
        avalancheRegions = { outlines },
      ) { url, _ ->
        asked += url
        when {
          "/v1/point" in url -> fixture.getValue("briancon_point_node").toString()
          "/v1/avalanches" in url -> fixture.getValue("briancon_avalanches_node_cell").toString()
          "/v1/vigilances" in url -> """{"server_utc":$nowSec,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          else -> "{}"
        }
      }

    val snap = repo.load(briancon, emptyList())
    val av = snap.point.season.avalanche
    assertNotNull("Expected an avalanche summary for Briançon", av)
    assertEquals("Queyras", av!!.regionName)
    assertEquals(3, av.maxDangerLevel)
    assertEquals("active", av.status)
    assertEquals(VigieParser.isoSeconds("2026-12-20T17:00:00Z"), av.validUntilUtc)
    assertTrue(asked.any { it == "https://api.test/v1/avalanches?lat=44.90&lon=6.64&cell=0.01" })

    val pillFr = HomeBoard.seasonPill(snap.point, nowSec)
    assertNotNull(pillFr)
    assertEquals("Queyras", pillFr!!.detail)
    assertTrue(pillFr.text.contains("3"))

    LangRes.english()
    val pillEn = HomeBoard.seasonPill(snap.point, nowSec)
    assertNotNull(pillEn)
    assertEquals("Queyras", pillEn!!.detail)
  }

  @Test(timeout = 10_000)
  fun `La Motte-Servolex gets Chartreuse from cell_regions even though the 0_01 node is outside coverage`() = runTest {
    val asked = mutableListOf<String>()
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        clock = { nowSec * 1000 },
        io = UnconfinedTestDispatcher(testScheduler),
        avalancheRegions = { outlines },
      ) { url, _ ->
        asked += url
        when {
          "/v1/point" in url -> fixture.getValue("motte_servolex_point_node").toString()
          "/v1/avalanches" in url -> fixture.getValue("motte_servolex_avalanches_node_cell").toString()
          "/v1/vigilances" in url -> """{"server_utc":$nowSec,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          else -> "{}"
        }
      }

    val snap = repo.load(motteServolex, emptyList())
    val av = snap.point.season.avalanche
    assertNotNull("Expected Chartreuse avalanche summary for La Motte-Servolex", av)
    assertEquals("Chartreuse", av!!.regionName)
    assertEquals(2, av.maxDangerLevel)
    assertEquals("active", av.status)
    assertTrue(asked.any { it == "https://api.test/v1/avalanches?lat=45.60&lon=5.88&cell=0.01" })

    val pillFr = HomeBoard.seasonPill(snap.point, nowSec)
    assertNotNull(pillFr)
    assertEquals("Chartreuse", pillFr!!.detail)
    LangRes.english()
    assertEquals("Chartreuse", HomeBoard.seasonPill(snap.point, nowSec)!!.detail)
  }

  @Test(timeout = 10_000)
  fun `an interior massif commune and a coastal town do not trigger an extra avalanches request`() = runTest {
    val asked = mutableListOf<String>()
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        clock = { nowSec * 1000 },
        io = UnconfinedTestDispatcher(testScheduler),
        avalancheRegions = { outlines },
      ) { url, _ ->
        asked += url
        when {
          "/v1/point" in url -> fixture.getValue("cauterets_point_node").toString()
          "/v1/vigilances" in url -> """{"server_utc":$nowSec,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          else -> "{}"
        }
      }

    val caut = repo.load(cauterets, emptyList())
    assertEquals("Haute-Bigorre", caut.point.season.avalanche?.regionName)
    assertEquals(3, caut.point.season.avalanche?.maxDangerLevel)
    assertFalse(asked.any { "/v1/avalanches" in it })

    asked.clear()
    repo.load(lorient, emptyList())
    assertFalse(asked.any { "/v1/avalanches" in it })
  }

  @Test(timeout = 10_000)
  fun `when region differs and avalanches request fails, the wrong node massif is never shown`() = runTest {
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        clock = { nowSec * 1000 },
        io = UnconfinedTestDispatcher(testScheduler),
        avalancheRegions = { outlines },
      ) { url, _ ->
        when {
          "/v1/point" in url -> fixture.getValue("briancon_point_node").toString()
          "/v1/avalanches" in url -> throw ApiException(503)
          "/v1/vigilances" in url -> """{"server_utc":$nowSec,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          else -> "{}"
        }
      }

    val snap = repo.load(briancon, emptyList())
    assertNull("Thabor from the node must be suppressed when /v1/avalanches fails", snap.point.season.avalanche)
  }

  @Test(timeout = 10_000)
  fun `OfflineCopies persists avalanches and restores Queyras and Chartreuse offline`() = runTest {
    val copies = OfflineCopies(MemoryShelf())
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        clock = { nowSec * 1000 },
        copies = copies,
        io = UnconfinedTestDispatcher(testScheduler),
        avalancheRegions = { outlines },
      ) { url, _ ->
        when {
          "/v1/point" in url && "lat=44.90" in url -> fixture.getValue("briancon_point_node").toString()
          "/v1/avalanches" in url && "lat=44.90" in url -> fixture.getValue("briancon_avalanches_node_cell").toString()
          "/v1/point" in url && "lat=45.60" in url -> fixture.getValue("motte_servolex_point_node").toString()
          "/v1/avalanches" in url && "lat=45.60" in url -> fixture.getValue("motte_servolex_avalanches_node_cell").toString()
          "/v1/vigilances" in url -> """{"server_utc":$nowSec,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          else -> "{}"
        }
      }

    repo.load(briancon, emptyList())
    repo.load(motteServolex, emptyList())

    assertEquals("Queyras", repo.saved(briancon, emptyList())?.point?.season?.avalanche?.regionName)
    assertEquals("Chartreuse", repo.saved(motteServolex, emptyList())?.point?.season?.avalanche?.regionName)
  }

  @Test(timeout = 10_000)
  fun `a border point outside any massif never inherits a BRA massif from its 0_01 node`() = runTest {
    // Fixed point outside every massif whose 0.01° node (45.61, 5.89) lies inside FR-BRA-4.
    val place = Place("BorderOutside", 45.612, 5.886, "Auvergne-Rhône-Alpes")
    val (nodeLat, nodeLon) = Geo.gridNode2(place.lat, place.lon, 0.01)
    assertEquals(45.61 to 5.89, nodeLat to nodeLon)
    assertNull(AvalancheRegions.regionAt(outlines, place.lat, place.lon))
    assertEquals("FR-BRA-4", AvalancheRegions.regionAt(outlines, nodeLat, nodeLon))

    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        clock = { nowSec * 1000 },
        io = UnconfinedTestDispatcher(testScheduler),
        avalancheRegions = { outlines },
      ) { url, _ ->
        when {
          "/v1/point" in url -> fixture.getValue("briancon_point_node").toString()
          "/v1/avalanches" in url -> fixture.getValue("briancon_avalanches_node_cell").toString()
          "/v1/vigilances" in url -> """{"server_utc":$nowSec,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          else -> "{}"
        }
      }
    assertNull(repo.load(place, emptyList()).point.season.avalanche)
  }
}
