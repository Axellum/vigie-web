package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.notify.BellState
import fr.auxfilsdesidees.vigie.ui.BellLink
import fr.auxfilsdesidees.vigie.ui.HomeViewModel
import fr.auxfilsdesidees.vigie.ui.RainHour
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests for PR A (kept places read at the 0.01° node, 5-minute PIAF rain steps in RainHour, and 5-minute foreground refresh).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KeptPlace1KmTest {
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

  @Test
  fun `kept place point URL uses the 0_01 degree grid node with half-to-even rounding and cell=0_01`() {
    val raw = Place("Lorient", 47.7483, -3.3749)
    val url = VigieRepository.pointUrl("https://api.test", raw)
    assertEquals("https://api.test/v1/point?lat=47.75&lon=-3.37&cell=0.01&compact=false&device_type=web&max_hazards=15", url)
    assertFalse(url.contains("47.7483"))
    assertFalse(url.contains("-3.3749"))
    assertFalse(url.contains("forecast_grid"))

    // Half-to-even rounding (Python round): 47.745 -> 47.74, 47.755 -> 47.76, never -0.00.
    assertEquals(
      "https://api.test/v1/point?lat=47.74&lon=0.00&cell=0.01&compact=false&device_type=web&max_hazards=15",
      VigieRepository.pointUrl("https://api.test", Place("HalfEven", 47.745, -0.004)),
    )
    assertEquals(
      "https://api.test/v1/point?lat=47.76&lon=0.02&cell=0.01&compact=false&device_type=web&max_hazards=15",
      VigieRepository.pointUrl("https://api.test", Place("HalfOdd", 47.755, 0.015)),
    )
  }

  @Test
  fun `rain hour uses 5-minute PIAF rates when present and falls back to 15-minute steps otherwise`() {
    val now = 1_795_856_400L // exact start
    val p5 =
      PointNow(
        serverUtc = now,
        utcOffsetS = 3600,
        provider = "Météo-France",
        alertLevel = null,
        tempC = 11.0,
        feelsLikeC = 9.0,
        windKmh = 12.0,
        gustKmh = 20.0,
        windDeg = 250.0,
        rain1hMm = 0.0,
        weatherCode = 3,
        days = emptyList(),
        hours = emptyList(),
        rainSoon =
          RainNowcast(
            stepMinutes = 15,
            mmPerStep = listOf(0.2, 0.4, 0.0, 0.0),
            startUtc = now,
            rate5mMmH = listOf(0.0, 0.0, 1.2, 2.4, 1.2, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
          ),
      )
    val v5 = RainHour.view(p5, now)
    assertEquals(RainHour.Status.Soon, v5.status)
    assertEquals(10, v5.inMin)
    assertEquals(15, v5.forMin)
    assertEquals(2.4, v5.maxMmH!!, 0.001)
    assertEquals("Pluie dans 10\u00A0min", RainHour.title(v5))
    LangRes.english()
    assertEquals("Rain in 10\u00A0min", RainHour.title(v5))

    // Without 5-minute rates: 15-minute steps stay unchanged.
    val p15 = p5.copy(rainSoon = p5.rainSoon!!.copy(rate5mMmH = null))
    val v15 = RainHour.view(p15, now)
    assertEquals(RainHour.Status.Now, v15.status)
    assertEquals(0, v15.inMin)
    assertEquals(30, v15.forMin)
  }

  @Test
  fun `home view model reloads kept place for rain at most every 5 minutes with forceRefresh and cell=0_01`() = runTest {
    var nowMs = 1_795_373_156_000L
    val pointCalls = mutableListOf<Pair<String, Boolean>>()
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        clock = { nowMs },
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, force ->
        when {
          "/v1/point" in url -> {
            pointCalls += url to force
            fixture("point_lorient.json")
          }
          "/v1/vigilances" in url -> """{"server_utc":1795373156,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          else -> fixture("overview_three_spots.json")
        }
      }
    val place = FollowedPlace(Place("Lorient", 47.7483, -3.3749), emptyList())
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(place), current = 0)) }
    val vm = HomeViewModel(repo, store, bellLink = BellLink({ BellState.Off }, { Result.success(null) }), clock = { nowMs })
    advanceUntilIdle()
    assertEquals(1, pointCalls.size)
    assertTrue(pointCalls[0].first.contains("lat=47.75&lon=-3.37&cell=0.01&compact=false&device_type=web&max_hazards=15"))

    // 4 min 50 s later: no reload.
    nowMs += HomeViewModel.RAIN_REFRESH_MS - 10_000L
    vm.refreshForRain()
    advanceUntilIdle()
    assertEquals(1, pointCalls.size)

    // 5 min later: forced reload to bypass /v1/point max-age=450.
    nowMs += 10_000L
    vm.refreshForRain()
    advanceUntilIdle()
    assertEquals(2, pointCalls.size)
    assertTrue(pointCalls[1].second)
    assertTrue(pointCalls[1].first.contains("cell=0.01"))

    // Another 4 min 50 s later: still no reload.
    nowMs += HomeViewModel.RAIN_REFRESH_MS - 10_000L
    vm.refreshForRain()
    advanceUntilIdle()
    assertEquals(2, pointCalls.size)

    // 10 min total: one more forced reload.
    nowMs += 10_000L
    vm.refreshForRain()
    advanceUntilIdle()
    assertEquals(3, pointCalls.size)
    assertTrue(pointCalls[2].second)
  }

  @Test
  fun `an open app reads the rain every 5 minutes, not every 10, when a read takes a moment`() = runTest {
    val start = 1_795_373_156_000L
    var nowMs = start
    val forced = mutableListOf<Long>()
    val repo =
      VigieRepository.forTest(
        baseUrl = "https://api.test",
        clock = { nowMs },
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url, force ->
        when {
          "/v1/point" in url -> {
            if (force) forced += nowMs - start
            nowMs += 2_000L // the answer comes 2 s after the question
            fixture("point_lorient.json")
          }
          "/v1/vigilances" in url -> """{"server_utc":1795373156,"countries":["FR"],"vigilances":[],"coverage":[{"status":"ok"}]}"""
          else -> fixture("overview_three_spots.json")
        }
      }
    val place = FollowedPlace(Place("Lorient", 47.7483, -3.3749), emptyList())
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(place), current = 0)) }
    val vm = HomeViewModel(repo, store, bellLink = BellLink({ BellState.Off }, { Result.success(null) }), clock = { nowMs })
    advanceUntilIdle()

    // The loop of the screen: a call every RAIN_REFRESH_MS on the clock, whatever the reads took.
    for (tick in 1..6) {
      nowMs = start + tick * HomeViewModel.RAIN_REFRESH_MS
      vm.refreshForRain()
      advanceUntilIdle()
    }
    assertEquals(listOf(5, 10, 15, 20, 25, 30), forced.map { (it / 60_000L).toInt() })
  }
}
