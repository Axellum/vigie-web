package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.AuroraAlert
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.GustAlert
import fr.auxfilsdesidees.vigie.data.HailAlert
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.OfflineCopies
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.RainAlert
import fr.auxfilsdesidees.vigie.data.Shelf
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

  private class InMemoryShelf : Shelf {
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

  private var nowMs = 1_795_373_156_000L
  private var syncCalls = 0
  private var failReads = false
  private var pointGate: CompletableDeferred<Unit>? = null
  private var overviewGate: CompletableDeferred<Unit>? = null
  private var favGate: CompletableDeferred<Unit>? = null
  private var failOverview = false
  private var failFavourite = false
  private var overviewJsonOverride: String? = null
  private var overviewSpotName = "Plage du Kerou"
  private var favouriteName = "La Grande Plage"
  private val pointRequests = mutableListOf<String>()
  private val forcedPointRequests = mutableListOf<Boolean>()
  private var vigilJson = """{"server_utc": 1795373156, "countries": ["FR"], "vigilances": [], "coverage": [{"status": "ok"}]}"""

  private fun repository(copies: OfflineCopies? = null): VigieRepository =
    VigieRepository.forTest(
      baseUrl = "https://api.test",
      clock = { nowMs },
      copies = copies,
      io = UnconfinedTestDispatcher(),
    ) { url, force ->
      when {
        "/v1/point" in url -> {
          pointRequests += url
          forcedPointRequests += force
          pointGate?.await()
          if (failReads) throw IOException("offline")
          fixture("point_lorient.json")
        }
        "/v1/vigilances" in url -> {
          if (failReads) throw IOException("offline")
          vigilJson
        }
        "/v1/activities/overview" in url -> {
          overviewGate?.await()
          if (failOverview) throw ApiException(503)
          overviewJsonOverride ?: fixture("overview_three_spots.json").replace("Plage du Kerou", overviewSpotName)
        }
        else -> {
          favGate?.await()
          if (failFavourite) throw IOException("timeout")
          fixture("activities_plouharnel.json").replace("La Grande Plage", favouriteName)
        }
      }
    }

  private fun viewModel(
    choices: Choices,
    initialForceRefresh: Boolean = false,
    repo: VigieRepository = repository(),
    onChange: suspend () -> Unit = {},
  ): HomeViewModel {
    val store = PlacesStore(Memory()).apply { save(choices) }
    val bells = BellLink({ syncCalls++; BellState.Off }, { Result.success(null) })
    return HomeViewModel(
      repo,
      store,
      onChange = onChange,
      bellLink = bells,
      clock = { nowMs },
      initialForceRefresh = initialForceRefresh,
    )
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
  fun `the page of a place beside the one on show has its copy, and nothing is asked of it before it is shown`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    val ajaccio = FollowedPlace(Place("Ajaccio", 41.92, 8.74), emptyList())
    val copies = OfflineCopies(InMemoryShelf())
    val both = Choices(listOf(lorient, ajaccio), 0)
    viewModel(both.select(1), repo = repository(copies))
    advanceUntilIdle()
    pointRequests.clear()

    val vm = viewModel(both, repo = repository(copies))
    vm.readCopy(ajaccio)
    advanceUntilIdle()
    assertEquals(1, pointRequests.size)
    assertTrue(vm.app.value.pageOf(ajaccio) is HomeState.Ready)
    // The menu of the places says nothing of it: its copy may be old.
    assertEquals(HomeState.Loading, vm.app.value.stateOf(ajaccio))

    // Shown, it is read, its copy on the page meanwhile.
    pointGate = CompletableDeferred()
    vm.select(1)
    assertTrue((vm.app.value.pageOf(ajaccio) as HomeState.Ready).refreshing)
    pointGate?.complete(Unit)
    advanceUntilIdle()
    assertEquals(2, pointRequests.size)
    assertFalse((vm.app.value.stateOf(ajaccio) as HomeState.Ready).refreshing)
  }

  @Test
  fun `a place without a copy has nothing to make ready`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    val ajaccio = FollowedPlace(Place("Ajaccio", 41.92, 8.74), emptyList())
    val vm = viewModel(Choices(listOf(lorient, ajaccio), 0))
    vm.readCopy(ajaccio)
    advanceUntilIdle()
    assertEquals(1, pointRequests.size)
    assertEquals(HomeState.Loading, vm.app.value.pageOf(ajaccio))
  }

  @Test
  fun `a widget touched after a long sleep reads the place again, though the app is still in memory`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    val ajaccio = FollowedPlace(Place("Ajaccio", 41.92, 8.74), emptyList())
    val vm = viewModel(Choices(listOf(lorient, ajaccio), 0))
    vm.select(1)
    vm.select(0)
    advanceUntilIdle()
    assertEquals(2, pointRequests.size)
    // Three hours later: the return to the app leaves the read to the touch, which left it to nobody.
    nowMs += 3 * 3600_000L
    vm.show(lorient.key, refresh = false)
    advanceUntilIdle()
    assertEquals(3, pointRequests.size)
    // A widget or a notification of a place no longer followed: the place shown is still read again.
    nowMs += 3600_000L
    vm.show("gone", refresh = false)
    advanceUntilIdle()
    assertEquals(4, pointRequests.size)
    // The other place, turned to by hand, is as old: read too, once.
    vm.select(1)
    vm.select(0)
    vm.select(1)
    advanceUntilIdle()
    assertEquals(5, pointRequests.size)
  }

  @Test
  fun `a read cut by a long sleep does not hold the next one back`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    pointGate = CompletableDeferred()
    val vm = viewModel(Choices(listOf(lorient), 0))
    assertEquals(1, pointRequests.size)
    // The answer may still come: not asked twice.
    nowMs += 10_000L
    vm.refreshIfStale()
    assertEquals(1, pointRequests.size)
    nowMs += 2 * 3600_000L
    pointGate = null
    vm.refreshIfStale()
    advanceUntilIdle()
    assertEquals(2, pointRequests.size)
    assertTrue((vm.app.value.states[lorient.key] as HomeState.Ready).error == null)
  }

  @Test
  fun `in front, the place is read every five minutes, and one, two then four minutes after failures`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    val vm = viewModel(Choices(listOf(lorient), 0))
    advanceUntilIdle()
    /** The minutes, from now, at which a read was asked over [minutes]. */
    fun reads(minutes: Int): List<Int> =
      (1..minutes).filter {
        val before = pointRequests.size
        nowMs += HomeViewModel.TICK_MS
        vm.tick()
        advanceUntilIdle()
        pointRequests.size > before
      }
    assertEquals(listOf(5, 10), reads(10))
    failReads = true
    assertEquals(listOf(5, 6, 8, 12, 17, 22), reads(22))
    failReads = false
    assertEquals(listOf(5, 10), reads(12))
  }

  @Test
  fun `the network back, a place whose read failed is read at once, another keeps its pace`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    val vm = viewModel(Choices(listOf(lorient), 0))
    advanceUntilIdle()
    assertEquals(1, pointRequests.size)
    nowMs += HomeViewModel.TICK_MS
    vm.networkBack()
    advanceUntilIdle()
    assertEquals(1, pointRequests.size)

    failReads = true
    nowMs += HomeViewModel.RAIN_REFRESH_MS
    vm.tick()
    advanceUntilIdle()
    val failed = pointRequests.size
    assertTrue((vm.app.value.states[lorient.key] as HomeState.Ready).error != null)
    failReads = false
    nowMs += 5_000L
    vm.networkBack()
    advanceUntilIdle()
    assertEquals(failed + 1, pointRequests.size)
    assertTrue((vm.app.value.states[lorient.key] as HomeState.Ready).error == null)
    // Read well: a second network says nothing new.
    vm.networkBack()
    advanceUntilIdle()
    assertEquals(failed + 1, pointRequests.size)
  }

  @Test
  fun `a read that failed stays one while the place is read again, until something comes`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
    val vm = viewModel(Choices(listOf(lorient), 0))
    advanceUntilIdle()
    fun state() = vm.app.value.states[lorient.key] as HomeState.Ready
    assertFalse(state().failed)
    failReads = true
    vm.refresh()
    advanceUntilIdle()
    assertTrue(state().error != null && state().failed)

    // Tried again, twice, without an answer yet: the message goes, the failure does not, whoever looks at the page meanwhile.
    repeat(2) {
      val gate = CompletableDeferred<Unit>()
      pointGate = gate
      nowMs += HomeViewModel.TICK_MS
      vm.refresh()
      advanceUntilIdle()
      assertTrue(state().refreshing && state().error == null)
      assertTrue(state().failed)
      gate.complete(Unit)
      advanceUntilIdle()
      assertTrue(state().error != null && state().failed)
    }
    pointGate = null
    failReads = false
    nowMs += HomeViewModel.TICK_MS
    vm.refresh()
    advanceUntilIdle()
    assertFalse(state().failed)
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

  @Test
  fun `manual refresh forces network outside cooldown, downgrades inside cooldown, and bypasses cooldown on notification or failure`() =
    runTest {
      val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
      val vm = viewModel(Choices(listOf(lorient), 0))
      advanceUntilIdle()
      assertEquals(listOf(false), forcedPointRequests)

      // 1st manual pull-to-refresh forces network.
      vm.refresh()
      advanceUntilIdle()
      assertEquals(listOf(false, true), forcedPointRequests)

      // 5s later (inside 20s cooldown): pull-to-refresh downgrades to forceRefresh = false (cache hit).
      nowMs += 5_000L
      vm.refresh()
      advanceUntilIdle()
      assertEquals(listOf(false, true, false), forcedPointRequests)

      // Notification touch bypasses cooldown unconditionally even 3s later.
      nowMs += 3_000L
      vm.show(lorient.key, refresh = true)
      advanceUntilIdle()
      assertEquals(listOf(false, true, false, true), forcedPointRequests)

      // 20s later (past cooldown): manual pull-to-refresh forces network again.
      nowMs += HomeViewModel.REFRESH_COOLDOWN_MS
      vm.refresh()
      advanceUntilIdle()
      assertEquals(listOf(false, true, false, true, true), forcedPointRequests)

      // Failed refresh clears/bypasses cooldown so immediate retry forces network.
      nowMs += 2_000L
      failReads = true
      vm.refresh() // downgraded to false while healthy within cooldown
      advanceUntilIdle()
      assertTrue((vm.app.value.states[lorient.key] as HomeState.Ready).error != null)

      failReads = false
      nowMs += 1_000L
      vm.refresh() // immediate retry after error forces network!
      advanceUntilIdle()
      assertTrue(forcedPointRequests.last())
      assertNull((vm.app.value.states[lorient.key] as HomeState.Ready).error)
    }

  @Test
  fun `cold-start initialForceRefresh sends forceRefresh true and still deduplicates notification within grace window`() =
    runTest {
      val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
      val gate = CompletableDeferred<Unit>()
      pointGate = gate
      val vm = viewModel(Choices(listOf(lorient), 0), initialForceRefresh = true)
      assertEquals(listOf(true), forcedPointRequests)

      nowMs += 500L
      vm.show(lorient.key, refresh = true)
      assertEquals(1, pointRequests.size)

      gate.complete(Unit)
      advanceUntilIdle()
      pointGate = null
    }

  @Test
  fun `progressive overview publishes Ready immediately before overview finishes and cancels old Stage 2 on refresh`() =
    runTest {
      val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), listOf("plouharnel-la-grande-plage"))
      val gate1 = CompletableDeferred<Unit>()
      overviewGate = gate1
      val vm = viewModel(Choices(listOf(lorient), 0))
      advanceUntilIdle()

      // HomeState is already Ready (refreshing = false) with point + vigilances while overview is still pending!
      val stage1 = vm.app.value.states[lorient.key] as HomeState.Ready
      assertFalse(stage1.refreshing)
      assertNull(stage1.error)
      assertEquals(14.0, stage1.snapshot.point.tempC!!, 0.0)
      assertTrue(stage1.snapshot.spots.isEmpty())

      // A newer refresh starts before old Stage 2 finishes: old job is cancelled and cannot overwrite newer state.
      val gate2 = CompletableDeferred<Unit>()
      overviewGate = gate2
      vm.refresh()
      advanceUntilIdle()
      gate1.complete(Unit)
      advanceUntilIdle()

      // Still waiting on gate2's Stage 2 (spots still empty until gate2 completes).
      assertTrue((vm.app.value.states[lorient.key] as HomeState.Ready).snapshot.spots.isEmpty())

      gate2.complete(Unit)
      advanceUntilIdle()
      val finalState = vm.app.value.states[lorient.key] as HomeState.Ready
      assertEquals(1, finalState.snapshot.spots.size)
      assertNull(finalState.error)
      overviewGate = null
    }

  @Test
  fun `a read in two stages redraws the widgets once, when its first stage is kept`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), listOf("plouharnel-la-grande-plage"))
    val gate = CompletableDeferred<Unit>()
    overviewGate = gate
    var redraws = 0
    val vm = viewModel(Choices(listOf(lorient), 0), onChange = { redraws++ })
    advanceUntilIdle()
    assertEquals(1, redraws)
    assertTrue((vm.app.value.states[lorient.key] as HomeState.Ready).snapshot.spots.isEmpty())

    // The spots and the favourite of the second stage are not on the widgets: no second drawing.
    gate.complete(Unit)
    advanceUntilIdle()
    assertEquals(1, (vm.app.value.states[lorient.key] as HomeState.Ready).snapshot.spots.size)
    assertEquals(1, redraws)

    // A read in one stage (the second stage already done) redraws them once too.
    overviewGate = null
    vm.refresh()
    advanceUntilIdle()
    assertEquals(2, redraws)
  }

  @Test
  fun `overview failure in Stage 2 leaves HomeState Ready without error banner`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), listOf("plouharnel-la-grande-plage"))
    failOverview = true
    val vm = viewModel(Choices(listOf(lorient), 0))
    advanceUntilIdle()

    val ready = vm.app.value.states[lorient.key] as HomeState.Ready
    assertFalse(ready.refreshing)
    assertNull(ready.error)
    assertEquals(14.0, ready.snapshot.point.tempC!!, 0.0)
    assertTrue(ready.snapshot.spots.isEmpty())
    failOverview = false
  }

  @Test
  fun `Stage 2 enrichment failure retains cached spots and favourite without UI wipe`() = runTest {
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), listOf("plouharnel-la-grande-plage", "le-pouldu-plage-du-kerou"))
    val vm = viewModel(Choices(listOf(lorient), 0))
    advanceUntilIdle()

    val initial = vm.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(2, initial.snapshot.spots.size)
    assertFalse(initial.snapshot.spotsStale)
    assertEquals("La Grande Plage", initial.snapshot.favourite?.name)

    // Start a progressive refresh where Stage 2 overview fails (503) and favourite fails (IOException).
    val ovGate = CompletableDeferred<Unit>()
    val fGate = CompletableDeferred<Unit>()
    overviewGate = ovGate
    favGate = fGate
    failOverview = true
    failFavourite = true

    vm.refresh()
    advanceUntilIdle()

    // Stage 1 preserves spots + favourite.
    val stage1 = vm.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(2, stage1.snapshot.spots.size)
    assertEquals("La Grande Plage", stage1.snapshot.favourite?.name)

    // Stage 2 completes with both enrichment failures -> spots + favourite remain intact (spotsStale = true).
    ovGate.complete(Unit)
    fGate.complete(Unit)
    advanceUntilIdle()

    val afterStage2 = vm.app.value.states[lorient.key] as HomeState.Ready
    assertFalse(afterStage2.refreshing)
    assertNull(afterStage2.error)
    assertEquals(2, afterStage2.snapshot.spots.size)
    assertTrue(afterStage2.snapshot.spotsStale)
    assertEquals("La Grande Plage", afterStage2.snapshot.favourite?.name)

    // Partial failure: overview fails while favourite succeeds -> spots preserved stale, favourite updated.
    failOverview = true
    failFavourite = false
    favouriteName = "Plage Updated"
    overviewGate = null
    favGate = null
    nowMs += HomeViewModel.REFRESH_COOLDOWN_MS
    vm.refresh()
    advanceUntilIdle()

    val partial1 = vm.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(2, partial1.snapshot.spots.size)
    assertTrue(partial1.snapshot.spotsStale)
    assertEquals("Plage Updated", partial1.snapshot.favourite?.name)

    // Partial failure: overview succeeds while favourite fails -> spots updated fresh, favourite preserved.
    failOverview = false
    failFavourite = true
    overviewSpotName = "Plage du Kerou Updated"
    nowMs += HomeViewModel.REFRESH_COOLDOWN_MS
    vm.refresh()
    advanceUntilIdle()

    val partial2 = vm.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(2, partial2.snapshot.spots.size)
    assertFalse(partial2.snapshot.spotsStale)
    assertEquals("Plage du Kerou Updated", partial2.snapshot.spots[1].name)
    assertEquals("Plage Updated", partial2.snapshot.favourite?.name)

    failFavourite = false
    overviewSpotName = "Plage du Kerou"
    favouriteName = "La Grande Plage"
  }

  @Test
  fun `overview HTTP 200 with zero spots clears UI spots instead of falsely resurrecting prior spots`() = runTest {
    val spots = listOf("plouharnel-la-grande-plage", "le-pouldu-plage-du-kerou")
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), spots)

    // Case 1: OfflineCopies == null
    val vmNoCopies = viewModel(Choices(listOf(lorient), 0), repo = repository(copies = null))
    advanceUntilIdle()
    val initialNoCopies = vmNoCopies.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(2, initialNoCopies.snapshot.spots.size)
    assertTrue(initialNoCopies.snapshot.spotsLoaded)

    val gate1 = CompletableDeferred<Unit>()
    overviewGate = gate1
    overviewJsonOverride = """{"stale":false,"spots":[]}"""
    nowMs += HomeViewModel.REFRESH_COOLDOWN_MS
    vmNoCopies.refresh()
    advanceUntilIdle()

    // Stage 1 preserves prior spots while overview is still in flight.
    val stage1NoCopies = vmNoCopies.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(2, stage1NoCopies.snapshot.spots.size)
    assertFalse(stage1NoCopies.snapshot.spotsLoaded)

    // Stage 2 completes with HTTP 200 {"stale":false,"spots":[]} -> UI spots are cleared, not resurrected!
    gate1.complete(Unit)
    advanceUntilIdle()
    val afterNoCopies = vmNoCopies.app.value.states[lorient.key] as HomeState.Ready
    assertTrue(afterNoCopies.snapshot.spots.isEmpty())
    assertFalse(afterNoCopies.snapshot.spotsStale)
    assertTrue(afterNoCopies.snapshot.spotsLoaded)

    // Case 2: OfflineCopies != null
    overviewGate = null
    overviewJsonOverride = null
    val copies = OfflineCopies(InMemoryShelf())
    val repoWithCopies = repository(copies = copies)
    val vmWithCopies = viewModel(Choices(listOf(lorient), 0), repo = repoWithCopies)
    advanceUntilIdle()
    assertEquals(2, (vmWithCopies.app.value.states[lorient.key] as HomeState.Ready).snapshot.spots.size)

    overviewJsonOverride = """{"stale":false,"spots":[]}"""
    nowMs += HomeViewModel.REFRESH_COOLDOWN_MS
    vmWithCopies.refresh()
    advanceUntilIdle()

    val afterWithCopies = vmWithCopies.app.value.states[lorient.key] as HomeState.Ready
    assertTrue(afterWithCopies.snapshot.spots.isEmpty())
    assertFalse(afterWithCopies.snapshot.spotsStale)
    assertTrue(afterWithCopies.snapshot.spotsLoaded)
    assertTrue(repoWithCopies.saved(lorient.place, spots)!!.spots.isEmpty())

    overviewJsonOverride = null
  }

  @Test
  fun `spot reorder followed by Stage 2 overview failure with OfflineCopies null preserves spotIds order`() = runTest {
    val firstSpot = "plouharnel-la-grande-plage"
    val secondSpot = "le-pouldu-plage-du-kerou"
    val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), listOf(firstSpot, secondSpot))
    val vm = viewModel(Choices(listOf(lorient), 0), repo = repository(copies = null))
    advanceUntilIdle()

    val initial = vm.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(listOf(firstSpot, secondSpot), initial.snapshot.spots.map { it.id })
    assertEquals("La Grande Plage", initial.snapshot.favourite?.name)

    // Expire overviewCache (> 10 min TTL) so vm.star(secondSpot) hits the network and fails in Stage 2.
    nowMs += 11 * 60_000L
    val gate = CompletableDeferred<Unit>()
    overviewGate = gate
    failOverview = true

    vm.star(secondSpot)
    advanceUntilIdle()

    // Stage 1 already presents spots in the new spotIds order and drops mismatched favourite.
    val stage1 = vm.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(listOf(secondSpot, firstSpot), stage1.snapshot.spots.map { it.id })
    assertNull(stage1.snapshot.favourite)

    gate.complete(Unit)
    advanceUntilIdle()

    val afterStage2 = vm.app.value.states[lorient.key] as HomeState.Ready
    assertEquals(listOf(secondSpot, firstSpot), afterStage2.snapshot.spots.map { it.id })
    assertTrue(afterStage2.snapshot.spotsStale)
    assertFalse(afterStage2.snapshot.spotsLoaded)
    assertNull(afterStage2.snapshot.favourite)

    failOverview = false
    overviewGate = null
  }
}
