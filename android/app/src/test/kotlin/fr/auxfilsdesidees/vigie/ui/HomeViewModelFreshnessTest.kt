package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.AuroraAlert
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.GustAlert
import fr.auxfilsdesidees.vigie.data.HailAlert
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.RainAlert
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.notify.BellState
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests notification touch refresh, cold-start deduplication, resume staleness refresh, real-clock offline
 * warning expiry transitions, and server bell/alert sync on place removal or unstar undo.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelFreshnessTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private var nowMs = 1_795_373_156_000L
  private var syncCalls = 0
  private var failReads = false
  private var pointGate: CompletableDeferred<Unit>? = null
  private val pointRequests = mutableListOf<String>()
  private var vigilJson = """{"server_utc": 1795373156, "countries": ["FR"], "vigilances": [], "coverage": [{"status": "ok"}]}"""

  private fun repository(): VigieRepository =
    VigieRepository(baseUrl = "https://api.test", clock = { nowMs }) { url ->
      when {
        "/v1/point" in url -> {
          pointRequests += url
          pointGate?.await()
          if (failReads) throw IOException("offline")
          fixture("point_lorient.json")
        }
        "/v1/vigilances" in url -> {
          if (failReads) throw IOException("offline")
          vigilJson
        }
        else -> fixture("overview_three_spots.json")
      }
    }

  private fun viewModel(choices: Choices): HomeViewModel {
    val store = PlacesStore(Memory()).apply { save(choices) }
    val bells = BellLink({ syncCalls++; BellState.Off }, { Result.success(null) })
    return HomeViewModel(repository(), store, bellLink = bells, clock = { nowMs })
  }

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `notification touch reloads an already-cached place within staleness window while widget touch skips`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    val ajaccio = FollowedPlace(Place("Ajaccio", 41.9192, 8.7386), emptyList())
    val vm = viewModel(Choices(listOf(lorient, ajaccio), 0))
    advanceUntilIdle()
    assertEquals(1, pointRequests.size)

    // Widget touch on an uncached place loads it once; a second widget touch does not reload it.
    vm.show(ajaccio.key, refresh = false)
    advanceUntilIdle()
    assertEquals(2, pointRequests.size)
    vm.show(lorient.key, refresh = false)
    advanceUntilIdle()
    assertEquals(2, pointRequests.size)

    // Notification touch forces a refresh even 5s later and picks up the new warning.
    nowMs += 5_000L
    vigilJson = fixture("vigilances_ajaccio.json")
    vm.show(lorient.key, refresh = true)
    advanceUntilIdle()
    assertEquals(3, pointRequests.size)
    val ready = vm.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(2, ready.snapshot.vigilances?.items?.size)
  }

  @Test
  fun `cold-start notification for the current place deduplicates the active init load`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    val gate = CompletableDeferred<Unit>()
    pointGate = gate
    val vm = viewModel(Choices(listOf(lorient), 0))
    assertEquals(1, pointRequests.size)

    // Tapped 500ms after cold-start init: must not start a duplicate request while init load is still active.
    nowMs += 500L
    vm.show(lorient.key, refresh = true)
    assertEquals(1, pointRequests.size)

    gate.complete(Unit)
    advanceUntilIdle()
    pointGate = null

    // Once the init load has completed, a new notification tap refreshes immediately.
    nowMs += 500L
    vm.show(lorient.key, refresh = true)
    advanceUntilIdle()
    assertEquals(2, pointRequests.size)
  }

  @Test
  fun `refreshIfStale skips fresh reads and reloads after 90s or after failure`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    val vm = viewModel(Choices(listOf(lorient), 0))
    advanceUntilIdle()
    assertEquals(1, pointRequests.size)

    // Within 90s: resume does not reload.
    nowMs += 89_000L
    vm.refreshIfStale()
    advanceUntilIdle()
    assertEquals(1, pointRequests.size)

    // At >= 90s: resume reloads.
    nowMs += 1_000L
    vm.refreshIfStale()
    advanceUntilIdle()
    assertEquals(2, pointRequests.size)

    // After a failed refresh (Ready with error != null): resume reloads immediately even < 90s.
    failReads = true
    vm.refresh()
    advanceUntilIdle()
    assertEquals(3, pointRequests.size)
    val errored = vm.app.value.states[lorient.key] as HomeState.Ready
    assertTrue(errored.error != null)

    failReads = false
    nowMs += 5_000L
    vm.refreshIfStale()
    advanceUntilIdle()
    assertEquals(4, pointRequests.size)
    val recovered = vm.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(null, recovered.error)
  }

  @Test
  fun `refreshIfStale reloads immediately from HomeState Failed`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    failReads = true
    val vm = viewModel(Choices(listOf(lorient), 0))
    advanceUntilIdle()
    assertTrue(vm.app.value.states[lorient.key] is HomeState.Failed)
    assertEquals(1, pointRequests.size)

    failReads = false
    nowMs += 2_000L
    vm.refreshIfStale()
    advanceUntilIdle()
    assertEquals(2, pointRequests.size)
    assertTrue(vm.app.value.states[lorient.key] is HomeState.Ready)
  }

  @Test
  fun `offline warning expires on real clock into ExpiredUnknown rather than green None`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    vigilJson =
      """{"server_utc": 1795373156, "countries": ["FR"], "coverage": [{"status": "ok"}], "vigilances": [""" +
        """{"id": "w1", "source": "meteofrance", "level": "ORANGE", "phenomenon": "wind", "onset_utc": 1795370000, "ends_utc": 1795373756, "texts": []}]}"""
    val vm = viewModel(Choices(listOf(lorient), 0))
    advanceUntilIdle()

    val initial = vm.app.value.states[lorient.key] as HomeState.Ready
    val initialReport = Vigil.report(initial.snapshot.vigilances, vm.nowUtc(), Vigil.isStale(initial.snapshot, vm.nowUtc(), false))
    assertEquals(Vigil.Status.Warnings, initialReport.status)

    // Advance wall clock past ends_utc while offline: cached snapshot stays with error, status becomes ExpiredUnknown.
    nowMs += 900_000L
    failReads = true
    vm.refresh()
    advanceUntilIdle()

    val offline = vm.app.value.states[lorient.key] as HomeState.Ready
    val vigilNow = Vigil.effectiveNowUtc(vm.nowUtc(), Vigil.referenceServerUtc(offline.snapshot), offline.snapshot.fetchedAtUtc)
    val offlineReport = Vigil.report(offline.snapshot.vigilances, vigilNow, Vigil.isStale(offline.snapshot, vigilNow, offline.error != null))
    assertEquals(Vigil.Status.ExpiredUnknown, offlineReport.status)
    assertEquals(1, offlineReport.expired.size)
  }

  @Test
  fun `removing or unstarring a place with gusts, hail, or aurora syncs bells while off alerts do not`() = runTest {
    val gustsPlace = FollowedPlace(Place("Brest", 48.39, -4.49), emptyList(), gusts = GustAlert(80, on = true))
    val hailPlace = FollowedPlace(Place("Quimper", 48.0, -4.1), emptyList(), hail = HailAlert(on = true))
    val auroraPlace = FollowedPlace(Place("Lannion", 48.73, -3.46), emptyList(), aurora = AuroraAlert(on = true))
    val offPlace = FollowedPlace(Place("Vannes", 47.66, -2.76), emptyList(), gusts = GustAlert(70, on = false), rain = RainAlert(on = false))
    val vm = viewModel(Choices(listOf(gustsPlace, hailPlace, auroraPlace, offPlace), 0))
    advanceUntilIdle()
    assertEquals(0, syncCalls)

    // Removing place with gusts on -> syncs.
    vm.removePlace(0)
    advanceUntilIdle()
    assertEquals(1, syncCalls)

    // Removing place with hail on -> syncs.
    vm.removePlace(0)
    advanceUntilIdle()
    assertEquals(2, syncCalls)

    // Unstar town with aurora on -> syncs; undoUnstar restoring it -> syncs again.
    val unstarred = vm.unstarTown(auroraPlace.key)!!
    advanceUntilIdle()
    assertEquals(3, syncCalls)
    assertTrue(vm.undoUnstar(unstarred))
    advanceUntilIdle()
    assertEquals(4, syncCalls)

    // Removing place with only switched-off alerts -> does not sync.
    val offIndex = vm.app.value.choices.places.indexOfFirst { it.key == offPlace.key }
    vm.removePlace(offIndex)
    advanceUntilIdle()
    assertEquals(4, syncCalls)
  }
}
