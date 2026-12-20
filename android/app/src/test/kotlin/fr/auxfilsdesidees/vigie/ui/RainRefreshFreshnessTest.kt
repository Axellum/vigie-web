package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.notify.BellState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * What the foreground refresh of every 5 minutes must keep true while the app stays open: the official warnings follow the
 * server within 5 minutes (one raised shows, one lifted goes), and the screen never reads the warnings at an hour that is not
 * the hour it is. The server here answers with its own clock and changes its warnings during the session; every request is
 * counted, so that the price of it is known: 2 requests a refresh for a place without spots, 4 with spots.
 *
 * A refresh that read `/v1/point` alone and kept the rest would halve that count and break both: tried, it showed no warning
 * raised after the app was opened, and kept an ended one in force.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RainRefreshFreshnessTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
    LangRes.french()
  }

  @After
  fun tearDown() {
    LangRes.french()
    Dispatchers.resetMain()
  }

  private val start = 1_795_373_156_000L
  private val minute = 60_000L

  /** One orange wind warning of the department, in force from [onsetUtc] to [endUtc]. */
  private fun warning(onsetUtc: Long, endUtc: Long) =
    """{"id":"meteofrance:56:1","source":"meteofrance","country":"FR","level":"ORANGE","phenomenon":"wind","event":"Vigilance orange vent",
      "issuer":"Météo-France","sent_utc":$onsetUtc,"onset_utc":$onsetUtc,"expires_utc":$endUtc,"texts":[],"area":{"description":"Morbihan"}}"""

  private fun warnings(nowUtc: Long, items: List<String>) =
    """{"version":"1.0","server_utc":$nowUtc,"countries":["FR"],"vigilances":[${items.joinToString(",")}],
      "coverage":[{"source":"meteofrance","country":"FR","status":"ok"}],"uncovered":[]}"""

  /** The API with its own clock: the point says the hour it is, the warnings are those [warningsAt] gives for that hour. */
  private fun server(asked: MutableList<String>, nowMs: () -> Long, scheduler: TestCoroutineScheduler, warningsAt: (Long) -> List<String>): VigieRepository =
    VigieRepository.forTest(baseUrl = "https://api.test", clock = nowMs, io = UnconfinedTestDispatcher(scheduler)) { url, _ ->
      asked += url
      val nowUtc = nowMs() / 1000
      when {
        "/v1/point" in url -> fixture("point_lorient.json").replace(Regex(""""server_utc"\s*:\s*\d+"""), """"server_utc":$nowUtc""")
        "/v1/vigilances" in url -> warnings(nowUtc, warningsAt(nowUtc))
        "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
        "/v1/activities/" in url -> fixture("activities_plouharnel.json")
        else -> error("unexpected $url")
      }
    }

  /** What the banner of the Accueil shows at [wallMs], worked out as the screen does (VigieApp). */
  private fun banner(snap: Snapshot, wallMs: Long): Vigil.State {
    val vigilNow = Vigil.effectiveNowUtc(wallMs / 1000, Vigil.referenceServerUtc(snap), snap.fetchedAtUtc)
    return Vigil.view(snap.vigilances, vigilNow).state
  }

  private fun snapshotOf(vm: HomeViewModel, place: FollowedPlace) = (vm.app.value.states[place.key] as HomeState.Ready).snapshot

  @Test
  fun `an orange warning raised while the app is open shows at the next refresh, 5 minutes later at most`() = runTest {
    var nowMs = start
    val asked = mutableListOf<String>()
    // Nothing at the opening; Météo-France raises the orange 3 minutes later, for 6 hours.
    val raisedUtc = (start + 3 * minute) / 1000
    val repo = server(asked, { nowMs }, testScheduler) { now -> if (now >= raisedUtc) listOf(warning(raisedUtc, raisedUtc + 6 * 3600)) else emptyList() }
    val place = FollowedPlace(Place("Lorient", 47.7483, -3.3749), emptyList())
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(place), current = 0)) }
    val vm = HomeViewModel(repo, store, bellLink = BellLink({ BellState.Off }, { Result.success(null) }), clock = { nowMs })
    advanceUntilIdle()
    assertEquals(Vigil.State.None, banner(snapshotOf(vm, place), nowMs))
    asked.clear()

    val seen = mutableListOf<Vigil.State>()
    for (tick in 1..6) {
      nowMs = start + tick * HomeViewModel.RAIN_REFRESH_MS
      vm.refreshForRain()
      advanceUntilIdle()
      seen += banner(snapshotOf(vm, place), nowMs)
    }
    assertEquals("the banner at each of the 6 refreshes of 30 minutes", List(6) { Vigil.State.Warnings }, seen)
  }

  @Test
  fun `a warning that ended while the app is open is gone at the next refresh, and the hour of the warnings is the hour it is`() = runTest {
    var nowMs = start
    val asked = mutableListOf<String>()
    // In force at the opening, until 12 minutes later; the server then lists nothing.
    val endUtc = (start + 12 * minute) / 1000
    val repo = server(asked, { nowMs }, testScheduler) { now -> if (now < endUtc) listOf(warning(start / 1000 - 3600, endUtc)) else emptyList() }
    val place = FollowedPlace(Place("Lorient", 47.7483, -3.3749), emptyList())
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(place), current = 0)) }
    val vm = HomeViewModel(repo, store, bellLink = BellLink({ BellState.Off }, { Result.success(null) }), clock = { nowMs })
    advanceUntilIdle()
    assertEquals(Vigil.State.Warnings, banner(snapshotOf(vm, place), nowMs))

    val seen = mutableListOf<Vigil.State>()
    val late = mutableListOf<Long>()
    for (tick in 1..6) {
      nowMs = start + tick * HomeViewModel.RAIN_REFRESH_MS
      vm.refreshForRain()
      advanceUntilIdle()
      val snap = snapshotOf(vm, place)
      seen += banner(snap, nowMs)
      late += nowMs / 1000 - Vigil.effectiveNowUtc(nowMs / 1000, Vigil.referenceServerUtc(snap), snap.fetchedAtUtc)
    }
    val w = Vigil.State.Warnings
    val none = Vigil.State.None
    assertEquals("the banner at each of the 6 refreshes of 30 minutes", listOf(w, w, none, none, none, none), seen)
    assertEquals("how late the hour of the warnings is at each refresh (s)", List(6) { 0L }, late)
  }

  /** The paths asked by the 6 refreshes of half an hour, for a place with these [spots] and no warning. */
  private fun TestScope.sixRefreshes(spots: List<String>): List<String> {
    var nowMs = start
    val asked = mutableListOf<String>()
    val repo = server(asked, { nowMs }, testScheduler) { emptyList() }
    val place = FollowedPlace(Place("Lorient", 47.7483, -3.3749), spots)
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(place), current = 0)) }
    val vm = HomeViewModel(repo, store, bellLink = BellLink({ BellState.Off }, { Result.success(null) }), clock = { nowMs })
    advanceUntilIdle()
    asked.clear()
    for (tick in 1..6) {
      nowMs = start + tick * HomeViewModel.RAIN_REFRESH_MS
      vm.refreshForRain()
      advanceUntilIdle()
    }
    return asked.map { it.removePrefix("https://api.test").substringBefore('?') }
  }

  @Test
  fun `a refresh of a place without spots is 2 requests, the point and the warnings`() = runTest {
    val asked = sixRefreshes(emptyList())
    assertEquals(mapOf("/v1/point" to 6, "/v1/vigilances" to 6), asked.groupingBy { it }.eachCount())
  }

  @Test
  fun `a refresh of a place with spots is 4 requests, the spots and the hours of the favourite read again`() = runTest {
    val asked = sixRefreshes(listOf("plouharnel-la-grande-plage", "quiberon-cote-sauvage"))
    assertEquals(
      mapOf("/v1/point" to 6, "/v1/vigilances" to 6, "/v1/activities/overview" to 6, "/v1/activities/plouharnel-la-grande-plage" to 6),
      asked.groupingBy { it }.eachCount(),
    )
  }
}
