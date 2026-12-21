package fr.auxfilsdesidees.vigie.data

import android.content.Context
import android.content.ContextWrapper
import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A kept place near a massif border is read at the 0.01° node (Rule 6 / ADR 0092): `/v1/point` returns the node's massif
 * (`Thabor` for Briançon, none for La Motte-Servolex), whereas `/v1/avalanches?...&cell=0.01` lists every massif the cell
 * touches (`cell_regions`). The app resolves the place's own massif locally with `regionAt`, like the site's `avalancheOfPlace`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KeptPlaceAvalancheTest {
  @get:Rule val tempDir = TemporaryFolder()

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

  @Test(timeout = 10_000)
  fun `two places in the same 0_01 cell on opposite sides of a massif border send identical requests`() = runTest {
    val thaborSide = Place("Côté Thabor", 44.896, 6.636, "Provence-Alpes-Côte d'Azur")
    assertEquals(Geo.gridNode2(briancon.lat, briancon.lon, 0.01), Geo.gridNode2(thaborSide.lat, thaborSide.lon, 0.01))
    assertEquals("FR-BRA-17", AvalancheRegions.regionAt(outlines, briancon.lat, briancon.lon))
    assertEquals("FR-BRA-13", AvalancheRegions.regionAt(outlines, thaborSide.lat, thaborSide.lon))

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

    val snapBriancon = repo.load(briancon, emptyList())
    val askedBriancon = asked.toList()
    asked.clear()
    val snapThabor = repo.load(thaborSide, emptyList())
    val askedThabor = asked.toList()

    assertEquals(
      "Requests must depend on the 0.01° node alone, never on the side of the massif border",
      askedBriancon.sorted(),
      askedThabor.sorted(),
    )
    assertTrue(askedBriancon.any { it == "https://api.test/v1/avalanches?lat=44.90&lon=6.64&cell=0.01" })
    assertTrue(askedThabor.any { it == "https://api.test/v1/avalanches?lat=44.90&lon=6.64&cell=0.01" })
    assertEquals("Queyras", snapBriancon.point.season.avalanche?.regionName)
    assertEquals("Thabor", snapThabor.point.season.avalanche?.regionName)
  }

  @Test(timeout = 10_000)
  fun `a place far from a border in a cell whose node is near one still asks for the cell, decided on the node alone`() = runTest {
    // ADR 0092: the place is 0.015 deg from the nearest outline, its 0.01 deg node 44.90/6.62 only 0.0096 deg
    val place = Place("Près du Thabor", 44.904, 6.624, "Provence-Alpes-Côte d'Azur")
    val all = outlines.euregio + outlines.bra
    assertTrue(all.minOf { GeoGeometry.polygonsDistanceDeg(it.polygons, place.lat, place.lon) } > AvalancheRegions.NODE_BORDER_REACH_DEG)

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
    repo.load(place, emptyList())
    assertTrue(asked.toString(), asked.any { it == "https://api.test/v1/avalanches?lat=44.90&lon=6.62&cell=0.01" })
  }

  @Test(timeout = 10_000)
  fun `an expired bulletin keeps its end, so the home page hides the pill rather than show it with no end`() = runTest {
    val after = VigieParser.isoSeconds("2026-12-20T18:00:00Z")!!
    val live = fixture.getValue("briancon_avalanches_node_cell").toString()
    val expired = live.replace("\"is_expired\":false", "\"is_expired\":true")
    assertTrue("the fixture has bulletins in force", expired != live)
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        clock = { after * 1000 },
        io = UnconfinedTestDispatcher(testScheduler),
        avalancheRegions = { outlines },
      ) { url, _ ->
        when {
          "/v1/point" in url -> fixture.getValue("briancon_point_node").toString()
          "/v1/avalanches" in url -> expired
          "/v1/vigilances" in url -> """{"server_utc":$after,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          else -> "{}"
        }
      }
    val av = repo.load(briancon, emptyList()).point.season.avalanche
    assertEquals("Queyras", av?.regionName)
    assertEquals(VigieParser.isoSeconds("2026-12-20T17:00:00Z"), av!!.validUntilUtc)
    val pill = HomeBoard.seasonPill(repo.load(briancon, emptyList()).point, after)
    assertTrue("no avalanche pill past the bulletin's end: ${pill?.text}", pill == null || !pill.text.startsWith("Avalanches"))
  }

  @Test(timeout = 10_000)
  fun `Belledonne place whose 0_01 node sits on the Chartreuse edge picks Belledonne 3 from cell_regions`() = runTest {
    val belledonnePlace = Place("BelledonneEdge", 45.22758, 5.85494, "Auvergne-Rhône-Alpes")
    assertEquals(45.23 to 5.85, Geo.gridNode2(belledonnePlace.lat, belledonnePlace.lon, 0.01))
    assertEquals("FR-BRA-8", AvalancheRegions.regionAt(outlines, belledonnePlace.lat, belledonnePlace.lon))

    val pointChartreuse =
      """
      {
        "server_utc": $nowSec,
        "utc_offset_s": 3600,
        "current": {"temp_c": 1.0, "weather_code": 3},
        "hourly": [],
        "daily": [],
        "avalanche": {
          "status": "active",
          "covered_by": "meteofrance_bra",
          "region_id": "FR-BRA-7",
          "region_name": "Chartreuse",
          "max_danger_level": 2,
          "valid_until": "2026-12-20T17:00:00Z"
        }
      }
      """.trimIndent()
    val avalanchesCell =
      """
      {
        "status": "active",
        "covered_by": "meteofrance_bra",
        "region_id": "FR-BRA-7",
        "region_name": "Chartreuse",
        "max_danger_level": 2,
        "bulletins": [],
        "cell_regions": [
          {
            "region_id": "FR-BRA-7",
            "region_name": "Chartreuse",
            "covered_by": "meteofrance_bra",
            "status": "active",
            "max_danger_level": 2,
            "bulletins": [{"bulletin_id": "FR-BRA-7-2026-12-20", "is_expired": false, "valid_until": "2026-12-20T17:00:00Z"}]
          },
          {
            "region_id": "FR-BRA-8",
            "region_name": "Belledonne",
            "covered_by": "meteofrance_bra",
            "status": "active",
            "max_danger_level": 3,
            "bulletins": [{"bulletin_id": "FR-BRA-8-2026-12-20", "is_expired": false, "valid_until": "2026-12-20T17:00:00Z"}]
          }
        ]
      }
      """.trimIndent()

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
          "/v1/point" in url -> pointChartreuse
          "/v1/avalanches" in url -> avalanchesCell
          "/v1/vigilances" in url -> """{"server_utc":$nowSec,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          else -> "{}"
        }
      }

    val snap = repo.load(belledonnePlace, emptyList())
    assertTrue(asked.any { it == "https://api.test/v1/avalanches?lat=45.23&lon=5.85&cell=0.01" })
    assertEquals("Belledonne", snap.point.season.avalanche?.regionName)
    assertEquals(3, snap.point.season.avalanche?.maxDangerLevel)
  }

  @Test(timeout = 10_000)
  fun `loadProgressive emits Queyras at onCore before spots complete`() = runTest {
    val overviewGate = CompletableDeferred<Unit>()
    val favGate = CompletableDeferred<Unit>()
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
          "/v1/point" in url -> fixture.getValue("briancon_point_node").toString()
          "/v1/avalanches" in url -> fixture.getValue("briancon_avalanches_node_cell").toString()
          "/v1/vigilances" in url -> """{"server_utc":$nowSec,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          "/v1/activities/overview" in url -> {
            overviewGate.await()
            """{"stale":false,"spots":[]}"""
          }
          else -> {
            favGate.await()
            """{"spot":{"id":"spot-1","name":"Spot"},"activities":[]}"""
          }
        }
      }

    val spots = listOf("spot-1")
    val coreSnapshots = mutableListOf<Snapshot>()
    val task = async {
      repo.loadProgressive(briancon, spots) { core ->
        coreSnapshots += core
      }
    }
    advanceUntilIdle()

    assertEquals(1, coreSnapshots.size)
    assertEquals("Queyras", coreSnapshots[0].point.season.avalanche?.regionName)
    assertEquals("Queyras", repo.saved(briancon, spots)?.point?.season?.avalanche?.regionName)

    overviewGate.complete(Unit)
    favGate.complete(Unit)
    val finalSnap = task.await()
    assertEquals("Queyras", finalSnap.point.season.avalanche?.regionName)
  }

  private class FakeAppContext : ContextWrapper(null) {
    lateinit var dir: File

    override fun getApplicationContext(): Context = this

    override fun getNoBackupFilesDir(): File = dir
  }

  private fun <T> bare(type: Class<T>): T {
    val unsafeClass = Class.forName("sun.misc.Unsafe")
    val unsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
    return type.cast(unsafeClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, type)) ?: error("no $type")
  }

  @Test(timeout = 10_000)
  fun `AppData repository wires AvalancheRegions loader and resolves Queyras end-to-end over MockWebServer`() = runBlocking {
    val ctx = bare(FakeAppContext::class.java).apply { dir = tempDir.newFolder("no-backup") }
    val defaultOpener = AvalancheRegions.assetStream
    var openCount = 0
    val server = MockWebServer()
    try {
      AvalancheRegions.assetStream = { _, name ->
        assertEquals(AvalancheRegions.ASSET_NAME, name)
        openCount++
        File("src/main/assets/$name").inputStream()
      }
      AvalancheRegions.resetCacheForTest()

      // Directly exercises AvalancheRegions.loader(context) and verifies single cached read (kills M05).
      val loader = AvalancheRegions.loader(ctx)
      val first = loader()
      assertNotNull("Expected loader to parse bundled avalanche-regions.json", first)
      assertEquals(108, first!!.euregio.size)
      assertEquals(35, first.bra.size)
      assertNotNull(loader())
      assertEquals(1, openCount)

      // End-to-end through AppData.repository(context, ...) over MockWebServer (kills M04 & M05).
      AvalancheRegions.resetCacheForTest()
      openCount = 0
      val requestedPaths = mutableListOf<String>()
      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            synchronized(requestedPaths) { requestedPaths += path }
            return when {
              path.startsWith("/v1/point") -> MockResponse().setBody(fixture.getValue("briancon_point_node").toString())
              path.startsWith("/v1/avalanches") -> MockResponse().setBody(fixture.getValue("briancon_avalanches_node_cell").toString())
              path.startsWith("/v1/vigilances") ->
                MockResponse().setBody("""{"server_utc":$nowSec,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}""")
              else -> MockResponse().setResponseCode(404)
            }
          }
        }
      server.start()
      val baseUrl = server.url("").toString().trimEnd('/')
      val snap = AppData.repository(ctx, baseUrl, baseUrl).load(briancon, emptyList())
      assertEquals("Queyras", snap.point.season.avalanche?.regionName)
      assertEquals(3, snap.point.season.avalanche?.maxDangerLevel)
      assertEquals(1, openCount)
      assertTrue(requestedPaths.any { it == "/v1/avalanches?lat=44.90&lon=6.64&cell=0.01" })
    } finally {
      server.shutdown()
      AvalancheRegions.assetStream = defaultOpener
      AvalancheRegions.resetCacheForTest()
    }
  }
}
