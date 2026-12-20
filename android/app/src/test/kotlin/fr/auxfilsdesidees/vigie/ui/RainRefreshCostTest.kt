package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.notify.BellState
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * PR F — Measures the exact HTTP request count of foreground 5-minute rain refreshes (`refreshForRain`)
 * and full refreshes (`refresh`), ensuring rain refreshes only re-read `/v1/point` (1 request = 12 req/h
 * per visible place) while keeping vigilances, spots and favourite spot hours from the displayed snapshot.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RainRefreshCostTest {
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

  private fun fakeRepo(
    asked: MutableList<String>,
    nowMs: () -> Long,
    scheduler: kotlinx.coroutines.test.TestCoroutineScheduler,
  ): VigieRepository =
    VigieRepository.forTest(
      baseUrl = "https://api.test",
      clock = nowMs,
      io = UnconfinedTestDispatcher(scheduler),
    ) { url, _ ->
      asked += url
      when {
        "/v1/point" in url -> fixture("point_lorient.json")
        "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
        "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
        "/v1/activities/" in url -> fixture("activities_plouharnel.json")
        else -> error("unexpected $url")
      }
    }

  @Test
  fun `rain refresh without spots sends only 1 request per 5 min (12 per hour)`() = runTest {
    val start = 1_795_373_156_000L
    var nowMs = start
    val asked = mutableListOf<String>()
    val repo = fakeRepo(asked, { nowMs }, testScheduler)
    val place = FollowedPlace(Place("Lorient", 47.7483, -3.3749), emptyList())
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(place), current = 0)) }
    val vm = HomeViewModel(repo, store, bellLink = BellLink({ BellState.Off }, { Result.success(null) }), clock = { nowMs })
    advanceUntilIdle()
    val initCount = asked.size
    val vigilBefore = (vm.app.value.states[place.key] as HomeState.Ready).snapshot.vigilances
    assertNotNull(vigilBefore)
    asked.clear()

    for (tick in 1..6) {
      nowMs = start + tick * HomeViewModel.RAIN_REFRESH_MS
      vm.refreshForRain()
      advanceUntilIdle()
    }
    println("COST no_spots init=$initCount rain_30m=${asked.size} per_tick=${asked.size / 6.0} urls=$asked")
    assertEquals("6 rain ticks (30 min) without spots must cost 6 /v1/point requests (12 req/h)", 6, asked.size)
    assertTrue(asked.all { "/v1/point" in it })
    val snapAfter = (vm.app.value.states[place.key] as HomeState.Ready).snapshot
    assertEquals(vigilBefore, snapAfter.vigilances)
  }

  @Test
  fun `rain refresh with spots sends only 1 request per 5 min and preserves spots and favourite`() = runTest {
    val start = 1_795_373_156_000L
    var nowMs = start
    val asked = mutableListOf<String>()
    val repo = fakeRepo(asked, { nowMs }, testScheduler)
    val spots = listOf("plouharnel-la-grande-plage", "quiberon-cote-sauvage")
    val place = FollowedPlace(Place("Lorient", 47.7483, -3.3749), spots)
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(place), current = 0)) }
    val vm = HomeViewModel(repo, store, bellLink = BellLink({ BellState.Off }, { Result.success(null) }), clock = { nowMs })
    advanceUntilIdle()
    val initCount = asked.size
    val before = (vm.app.value.states[place.key] as HomeState.Ready).snapshot
    asked.clear()

    for (tick in 1..6) {
      nowMs = start + tick * HomeViewModel.RAIN_REFRESH_MS
      vm.refreshForRain()
      advanceUntilIdle()
    }
    println("COST with_spots init=$initCount rain_30m=${asked.size} per_tick=${asked.size / 6.0} urls=$asked")
    assertEquals("6 rain ticks (30 min) with spots must cost 6 /v1/point requests (12 req/h)", 6, asked.size)
    assertTrue(asked.all { "/v1/point" in it })
    val after = (vm.app.value.states[place.key] as HomeState.Ready).snapshot
    assertEquals(before.vigilances, after.vigilances)
    assertEquals(before.spots, after.spots)
    assertEquals(before.favourite, after.favourite)
  }

  @Test
  fun `full manual refresh still reads 2 requests without spots and 4 with spots`() = runTest {
    val start = 1_795_373_156_000L
    var nowMs = start
    val askedNo = mutableListOf<String>()
    val repoNo = fakeRepo(askedNo, { nowMs }, testScheduler)
    val pNo = FollowedPlace(Place("Lorient", 47.7483, -3.3749), emptyList())
    val storeNo = PlacesStore(Memory()).apply { save(Choices(listOf(pNo), current = 0)) }
    val vmNo = HomeViewModel(repoNo, storeNo, bellLink = BellLink({ BellState.Off }, { Result.success(null) }), clock = { nowMs })
    advanceUntilIdle()
    askedNo.clear()
    nowMs += HomeViewModel.REFRESH_COOLDOWN_MS + 1_000L
    vmNo.refresh()
    advanceUntilIdle()
    println("COST full_refresh no_spots=${askedNo.size} urls=$askedNo")
    assertEquals(2, askedNo.size)

    val askedYes = mutableListOf<String>()
    val repoYes = fakeRepo(askedYes, { nowMs }, testScheduler)
    val pYes = FollowedPlace(Place("Lorient", 47.7483, -3.3749), listOf("plouharnel-la-grande-plage", "quiberon-cote-sauvage"))
    val storeYes = PlacesStore(Memory()).apply { save(Choices(listOf(pYes), current = 0)) }
    val vmYes = HomeViewModel(repoYes, storeYes, bellLink = BellLink({ BellState.Off }, { Result.success(null) }), clock = { nowMs })
    advanceUntilIdle()
    askedYes.clear()
    nowMs += HomeViewModel.REFRESH_COOLDOWN_MS + 1_000L
    vmYes.refresh()
    advanceUntilIdle()
    println("COST full_refresh with_spots=${askedYes.size} urls=$askedYes")
    assertEquals(4, askedYes.size)
  }
}
