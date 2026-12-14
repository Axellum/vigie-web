package fr.auxfilsdesidees.vigie.data

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class VigieRepositoryProgressiveTest {
  private class Memory : Shelf {
    val files = mutableMapOf<String, String>()

    override fun read(name: String) = files[name]

    override fun write(name: String, text: String) {
      files[name] = text
    }

    override fun delete(name: String) {
      files.remove(name)
    }

    override fun names() = files.keys.toList()
  }

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  @Test
  fun `loadProgressive emits core point and vigilances while overview and favourite are still suspended`() = runTest {
    val overviewGate = CompletableDeferred<Unit>()
    val favGate = CompletableDeferred<Unit>()
    val shelf = Memory()
    val copies = OfflineCopies(shelf)

    val repo =
      VigieRepository.forTest(
        baseUrl = "https://example.test",
        copies = copies,
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, _ ->
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
          "/v1/activities/overview" in url -> {
            overviewGate.await()
            fixture("overview_three_spots.json")
          }
          else -> {
            favGate.await()
            fixture("activities_plouharnel.json")
          }
        }
      }

    // Seed prior offline copy so Stage 1 preserves cached spots/favourite until Stage 2 finishes.
    copies.save(
      LORIENT,
      RawRead(
        point = fixture("point_lorient.json"),
        overview = VigieParser.cutOverview(fixture("overview_three_spots.json"), SPOTS),
        favourite = fixture("activities_plouharnel.json"),
        vigilances = null,
        fetchedAtUtc = 1_795_353_500L,
      ),
    )

    val coreSnapshots = mutableListOf<Snapshot>()
    val task = async {
      repo.loadProgressive(LORIENT, SPOTS) { core ->
        coreSnapshots += core
      }
    }
    advanceUntilIdle()

    assertEquals(1, coreSnapshots.size)
    assertEquals(14.0, coreSnapshots[0].point.tempC!!, 0.0)
    assertEquals(2, coreSnapshots[0].vigilances?.items?.size)
    assertTrue(coreSnapshots[0].spots.isEmpty())
    assertFalse(coreSnapshots[0].spotsLoaded)
    assertNull(coreSnapshots[0].favourite)
    // Stage 1 preserved prior cached overview/favourite on disk while saving fresh point + vigilances.
    val stage1Saved = repo.saved(LORIENT, SPOTS)
    assertNotNull(stage1Saved)
    assertEquals(2, stage1Saved!!.vigilances?.items?.size)
    assertEquals(2, stage1Saved.spots.size)
    assertEquals("La Grande Plage", stage1Saved.favourite?.name)

    overviewGate.complete(Unit)
    favGate.complete(Unit)
    val finalSnap = task.await()
    assertEquals(2, finalSnap.spots.size)
    assertTrue(finalSnap.spotsLoaded)
    assertEquals("La Grande Plage", finalSnap.favourite?.name)
    assertEquals(finalSnap, repo.saved(LORIENT, SPOTS))
  }

  @Test
  fun `overview HTTP 503 or IOException is non-fatal for both load and loadProgressive`() = runTest {
    val shelf = Memory()
    val copies = OfflineCopies(shelf)
    var failWithIo = false
    val repo =
      VigieRepository(baseUrl = "https://example.test", copies = copies) { url ->
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
          "/v1/activities/overview" in url -> if (failWithIo) throw IOException("timeout") else throw ApiException(503)
          else -> fixture("activities_plouharnel.json")
        }
      }

    val snap503 = repo.load(LORIENT, SPOTS)
    assertTrue(snap503.spots.isEmpty())
    assertFalse(snap503.spotsLoaded)
    assertEquals("La Grande Plage", snap503.favourite?.name)
    assertEquals(2, snap503.vigilances?.items?.size)
    assertNotNull(repo.saved(LORIENT, SPOTS))

    failWithIo = true
    val snapIo = repo.loadProgressive(LORIENT, SPOTS)
    assertTrue(snapIo.spots.isEmpty())
    assertFalse(snapIo.spotsLoaded)
    assertEquals(14.0, snapIo.point.tempC!!, 0.0)
  }

  @Test
  fun `forceRefresh false reuses overviewCache within 10 min TTL and forceRefresh true bypasses it`() = runTest {
    var nowMs = 1_000_000L
    val requested = mutableListOf<Pair<String, Boolean>>()
    val repo =
      VigieRepository.forTest(baseUrl = "https://example.test", clock = { nowMs }) { url, force ->
        requested += url to force
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
          "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
          else -> fixture("activities_plouharnel.json")
        }
      }

    repo.load(LORIENT, SPOTS, forceRefresh = false)
    assertEquals(1, requested.count { "/v1/activities/overview" in it.first })
    assertTrue(requested.none { it.second })

    // Within 10-min TTL: overviewCache is reused.
    nowMs += 5 * 60_000L
    repo.load(LORIENT, SPOTS, forceRefresh = false)
    assertEquals(1, requested.count { "/v1/activities/overview" in it.first })

    // Explicit forceRefresh = true bypasses overviewCache and propagates forceNetwork = true.
    repo.load(LORIENT, SPOTS, forceRefresh = true)
    val overviewCalls = requested.filter { "/v1/activities/overview" in it.first }
    assertEquals(2, overviewCalls.size)
    assertTrue(overviewCalls.last().second)
  }

  @Test
  fun `onCore comes once the first stage is kept, so a widget drawn then reads the new point`() = runTest {
    val overviewGate = CompletableDeferred<Unit>()
    val copies = OfflineCopies(Memory())
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://example.test",
        copies = copies,
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, _ ->
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
          "/v1/activities/overview" in url -> {
            overviewGate.await()
            fixture("overview_three_spots.json")
          }
          else -> fixture("activities_plouharnel.json")
        }
      }
    // The copy of before: the same point without its warnings.
    copies.save(
      LORIENT,
      RawRead(
        point = fixture("point_lorient.json"),
        overview = null,
        favourite = null,
        vigilances = null,
        fetchedAtUtc = 1_795_353_500L,
      ),
    )

    val keptAtCore = mutableListOf<Snapshot?>()
    val task = async { repo.loadProgressive(LORIENT, SPOTS) { keptAtCore += repo.saved(LORIENT, SPOTS) } }
    advanceUntilIdle()

    assertEquals(1, keptAtCore.size)
    assertEquals(2, keptAtCore[0]?.vigilances?.items?.size)
    overviewGate.complete(Unit)
    task.await()
  }

  @Test
  fun `synchronous fast path skips onCore callback when enrichment already completed`() = runTest {
    val repo =
      VigieRepository(baseUrl = "https://example.test") { url ->
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
          "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
          else -> fixture("activities_plouharnel.json")
        }
      }

    var coreCalls = 0
    val snap = repo.loadProgressive(LORIENT, SPOTS) { coreCalls++ }
    assertEquals(0, coreCalls)
    assertEquals(2, snap.spots.size)
    assertEquals("La Grande Plage", snap.favourite?.name)
  }

  @Test
  fun `Stage 2 failure preserves pre-seeded OfflineCopies overview and favourite with spotsStale true`() = runTest {
    val overviewGate = CompletableDeferred<Unit>()
    val favGate = CompletableDeferred<Unit>()
    val shelf = Memory()
    val copies = OfflineCopies(shelf)

    val repo =
      VigieRepository.forTest(
        baseUrl = "https://example.test",
        copies = copies,
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, _ ->
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
          "/v1/activities/overview" in url -> {
            overviewGate.await()
            throw ApiException(503)
          }
          else -> {
            favGate.await()
            throw IOException("timeout")
          }
        }
      }

    copies.save(
      LORIENT,
      RawRead(
        point = fixture("point_lorient.json"),
        overview = VigieParser.cutOverview(fixture("overview_three_spots.json"), SPOTS),
        favourite = fixture("activities_plouharnel.json"),
        vigilances = null,
        fetchedAtUtc = 1_795_353_500L,
      ),
    )

    var coreCount = 0
    val task = async { repo.loadProgressive(LORIENT, SPOTS) { coreCount++ } }
    advanceUntilIdle()
    assertEquals(1, coreCount)

    overviewGate.complete(Unit)
    favGate.complete(Unit)
    val finalSnap = task.await()

    assertEquals(2, finalSnap.spots.size)
    assertTrue(finalSnap.spotsStale)
    assertFalse(finalSnap.spotsLoaded)
    assertEquals("La Grande Plage", finalSnap.favourite?.name)

    val persisted = repo.saved(LORIENT, SPOTS)
    assertNotNull(persisted)
    assertEquals(2, persisted!!.spots.size)
    assertEquals("La Grande Plage", persisted.favourite?.name)

    // Fast-path synchronous failure (no Stage 1 suspension) also preserves prior OfflineCopies.
    val fastSnap = repo.load(LORIENT, SPOTS)
    assertEquals(2, fastSnap.spots.size)
    assertTrue(fastSnap.spotsStale)
    assertFalse(fastSnap.spotsLoaded)
    assertEquals("La Grande Plage", fastSnap.favourite?.name)
  }

  @Test
  fun `partial Stage 2 failure updates succeeding branch while preserving failing branch from OfflineCopies`() = runTest {
    val overviewGate = CompletableDeferred<Unit>()
    val favGate = CompletableDeferred<Unit>()
    var failOverview = true
    var failFavourite = false
    val shelf = Memory()
    val copies = OfflineCopies(shelf)

    val updatedOverview = fixture("overview_three_spots.json").replace("Plage du Kerou", "Plage du Kerou Updated")
    val updatedFavourite = fixture("activities_plouharnel.json").replace("La Grande Plage", "Plage Updated")

    val repo =
      VigieRepository.forTest(
        baseUrl = "https://example.test",
        copies = copies,
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, _ ->
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
          "/v1/activities/overview" in url -> {
            overviewGate.await()
            if (failOverview) throw ApiException(503) else updatedOverview
          }
          else -> {
            favGate.await()
            if (failFavourite) throw IOException("timeout") else updatedFavourite
          }
        }
      }

    copies.save(
      LORIENT,
      RawRead(
        point = fixture("point_lorient.json"),
        overview = VigieParser.cutOverview(fixture("overview_three_spots.json"), SPOTS),
        favourite = fixture("activities_plouharnel.json"),
        vigilances = null,
        fetchedAtUtc = 1_795_353_500L,
      ),
    )

    // Case 1: overview fails (503), favourite succeeds (updates to "Plage Updated").
    val task1 = async { repo.loadProgressive(LORIENT, SPOTS, forceRefresh = true) }
    advanceUntilIdle()
    overviewGate.complete(Unit)
    favGate.complete(Unit)
    val snap1 = task1.await()
    assertEquals(2, snap1.spots.size)
    assertTrue(snap1.spotsStale)
    assertEquals("Plage Updated", snap1.favourite?.name)
    assertEquals("Plage Updated", repo.saved(LORIENT, SPOTS)?.favourite?.name)
    assertEquals(2, repo.saved(LORIENT, SPOTS)?.spots?.size)

    // Case 2: overview succeeds (fresh, spotsStale = false), favourite fails (preserves "Plage Updated").
    failOverview = false
    failFavourite = true
    val snap2 = repo.loadProgressive(LORIENT, SPOTS, forceRefresh = true)
    assertEquals(2, snap2.spots.size)
    assertFalse(snap2.spotsStale)
    assertEquals("Plage du Kerou Updated", snap2.spots[1].name)
    assertEquals("Plage Updated", snap2.favourite?.name)
    assertEquals("Plage Updated", repo.saved(LORIENT, SPOTS)?.favourite?.name)
    assertEquals("Plage du Kerou Updated", repo.saved(LORIENT, SPOTS)?.spots?.get(1)?.name)
  }

  @Test
  fun `empty spotIds clears spots and favourite even if prior OfflineCopies had spots`() = runTest {
    val shelf = Memory()
    val copies = OfflineCopies(shelf)
    copies.save(
      LORIENT,
      RawRead(
        point = fixture("point_lorient.json"),
        overview = VigieParser.cutOverview(fixture("overview_three_spots.json"), SPOTS),
        favourite = fixture("activities_plouharnel.json"),
        vigilances = null,
        fetchedAtUtc = 1_795_353_500L,
      ),
    )
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://example.test",
        copies = copies,
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, _ ->
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          else -> fixture("vigilances_ajaccio.json")
        }
      }

    val snap = repo.loadProgressive(LORIENT, emptyList())
    assertTrue(snap.spots.isEmpty())
    assertFalse(snap.spotsStale)
    assertTrue(snap.spotsLoaded)
    assertNull(snap.favourite)
    assertTrue(repo.saved(LORIENT, SPOTS)!!.spots.isEmpty())
    assertNull(repo.saved(LORIENT, SPOTS)!!.favourite)
  }

  @Test
  fun `malformed HTTP 200 overview does not poison overviewCache and preserves prior OfflineCopies`() = runTest {
    var nowMs = 1_000_000L
    var malformed = true
    var overviewRequests = 0
    val shelf = Memory()
    val copies = OfflineCopies(shelf)
    copies.save(
      LORIENT,
      RawRead(
        point = fixture("point_lorient.json"),
        overview = VigieParser.cutOverview(fixture("overview_three_spots.json"), SPOTS),
        favourite = fixture("activities_plouharnel.json"),
        vigilances = null,
        fetchedAtUtc = 1_795_353_500L,
      ),
    )
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://example.test",
        clock = { nowMs },
        copies = copies,
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, _ ->
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
          "/v1/activities/overview" in url -> {
            overviewRequests++
            if (malformed) """{"error":"upstream"}""" else fixture("overview_three_spots.json")
          }
          else -> fixture("activities_plouharnel.json")
        }
      }

    // First call gets a malformed HTTP 200 body: must NOT cache it and must preserve prior spots as stale.
    val snapBad = repo.loadProgressive(LORIENT, SPOTS, forceRefresh = false)
    assertEquals(1, overviewRequests)
    assertFalse(snapBad.spotsLoaded)
    assertTrue(snapBad.spotsStale)
    assertEquals(2, snapBad.spots.size)

    // Second non-forced call 1 minute later (inside 10-min TTL) must re-fetch because malformed body was never cached.
    nowMs += 60_000L
    malformed = false
    val snapGood = repo.loadProgressive(LORIENT, SPOTS, forceRefresh = false)
    assertEquals(2, overviewRequests)
    assertTrue(snapGood.spotsLoaded)
    assertFalse(snapGood.spotsStale)
    assertEquals(2, snapGood.spots.size)
  }

  private companion object {
    val LORIENT = Place("Lorient", 47.75, -3.37)
    val SPOTS = listOf("plouharnel-la-grande-plage", "le-pouldu-plage-du-kerou")
  }
}
