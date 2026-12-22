package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.PointGate
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkiArea
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
 * The Pistes page asks the top and the foot of an area in one read of `/v1/points` (vigie-api #460); with a server that does not
 * take the altitudes, the two reads of `/v1/point` of before. Made-up area and answers, in the shape of the API's.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyHeightsTest {
  private val main = StandardTestDispatcher()
  private val base = "https://api"
  private val area = SkiArea("ski-test-area", "Domaine d'essai", 45.25, 6.74, 3.0, footM = 1850, topM = 2750, lifts = 12)
  private val other = SkiArea("ski-other-area", "Autre domaine", 44.9, 6.6, 5.0, footM = 1400, topM = 2500, lifts = 8)
  private val top = NearbyReader.height(base, area, 2750)
  private val foot = NearbyReader.height(base, area, 1850)

  /**
   * The tab's gate on the test's clock: the default one reads the real clock, and a fifth turn would wait a real minute. The
   * readers date their reads with the view model's clock too (1 000 s), or the age of a read would always be negative.
   */
  private fun gate() = PointGate(max = NearbyReader.GATE, clock = { main.scheduler.currentTime })

  private fun place(temp: Double, elevation: Int?, read: Boolean = true, tempHourly: Boolean = true) =
    """{"lat":45.25,"lon":6.74,"utc_offset_s":3600,"weather_provider":"Open-Meteo","fallback_used":false,
    "current":${if (read) """{"temp_c":$temp}""" else "null"},"rain_nowcast":null,"hourly":[],"medium_hourly":null,"daily":[]
    ${if (elevation != null && tempHourly) ""","temp_hourly":${if (read) """{"start_utc":1000,"temp_c":[$temp]}""" else "null"}""" else ""}${
      if (elevation != null) ""","elevation_m":$elevation""" else ""
    }}"""

  private fun answer(vararg places: String) = """{"version":"1.0","server_utc":1000,"hours":72,"days":14,"places":[${places.joinToString(",")}]}"""

  /** `/v1/point` at a height, as the server of before answers it. */
  private fun point(url: String) =
    """{"server_utc":1000,"coordinates":{"lat":45.25,"lon":6.74,"elevation_m":${url.substringAfter("elevation=")}},"current":{"temp_c":${if ("2750" in url) -6.1 else 1.2}}}"""

  private fun temp(vm: NearbyViewModel, name: String) = vm.reads.value[name].of<PointNow>()?.tempC

  @Before
  fun setUp() = Dispatchers.setMain(main)

  @After
  fun tearDown() = Dispatchers.resetMain()

  @Test
  fun `a server that takes the heights gives the top and the foot in one read`() =
    runTest(main) {
      val asked = mutableListOf<String>()
      val reader = NearbyReader(base, gate = gate(), clock = { 1_000_000L }, fetch = { url -> asked += url; answer(place(-6.1, 2750), place(1.2, 1850)) })
      val vm = NearbyViewModel(reader, null, clock = { 1_000_000L }, work = main)
      vm.askEnds(area, 900L)
      advanceUntilIdle()
      assertEquals(listOf(NearbyReader.heights(base, area, 2750, 1850)), asked)
      assertEquals(-6.1, temp(vm, top.first)!!, 0.0)
      assertEquals(1.2, temp(vm, foot.first)!!, 0.0)
      assertFalse(vm.reads.value[top.first]!!.failed)
      assertFalse(vm.reads.value[foot.first]!!.reading)
      // Read less than the age asked: not read again.
      vm.askEnds(area, 900L)
      advanceUntilIdle()
      assertEquals(1, asked.size)
    }

  @Test
  fun `a server that refuses the heights is read as before, the top and the foot each with its point`() =
    runTest(main) {
      val asked = mutableListOf<String>()
      val reader =
        NearbyReader(base, gate = gate(), clock = { 1_000_000L }, fetch = { url -> asked += url; if ("/v1/points?" in url) throw ApiException(422) else point(url) })
      val vm = NearbyViewModel(reader, null, clock = { 1_000_000L }, work = main)
      vm.askEnds(area, 900L)
      advanceUntilIdle()
      assertEquals(listOf(NearbyReader.heights(base, area, 2750, 1850), top.second, foot.second), asked)
      assertEquals(-6.1, temp(vm, top.first)!!, 0.0)
      assertEquals(1.2, temp(vm, foot.first)!!, 0.0)
      // The next area goes straight to `/v1/point`: the server was asked once.
      vm.askEnds(other, 900L)
      advanceUntilIdle()
      assertEquals(1, asked.count { "/v1/points?" in it })
      assertEquals(5, asked.size)
    }

  @Test
  fun `a server that gives the heights without their hour by hour temperature is read as before`() =
    runTest(main) {
      // vigie-api #460 without #466: the places say their altitude but not temp_hourly, which the curve of the days needs.
      val asked = mutableListOf<String>()
      val reader =
        NearbyReader(base, gate = gate(), clock = { 1_000_000L }, fetch = { url ->
          asked += url
          if ("/v1/points?" in url) answer(place(-6.1, 2750, tempHourly = false), place(1.2, 1850, tempHourly = false)) else point(url)
        })
      val vm = NearbyViewModel(reader, null, clock = { 1_000_000L }, work = main)
      vm.askEnds(area, 900L)
      advanceUntilIdle()
      assertEquals(listOf(NearbyReader.heights(base, area, 2750, 1850), top.second, foot.second), asked)
      assertEquals(-6.1, temp(vm, top.first)!!, 0.0)
      assertEquals(1.2, temp(vm, foot.first)!!, 0.0)
      assertFalse(reader.readsHeightsTogether)
    }

  @Test
  fun `a server that answers without the heights is read as before too`() =
    runTest(main) {
      val asked = mutableListOf<String>()
      val reader =
        NearbyReader(base, gate = gate(), clock = { 1_000_000L }, fetch = { url -> asked += url; if ("/v1/points?" in url) answer(place(4.0, null), place(4.0, null)) else point(url) })
      val vm = NearbyViewModel(reader, null, clock = { 1_000_000L }, work = main)
      vm.askEnds(area, 900L)
      advanceUntilIdle()
      assertEquals(listOf(NearbyReader.heights(base, area, 2750, 1850), top.second, foot.second), asked)
      // Never the weather of the cell shown for the top and the foot.
      assertEquals(-6.1, temp(vm, top.first)!!, 0.0)
      assertEquals(1.2, temp(vm, foot.first)!!, 0.0)
    }

  @Test
  fun `an end the server could not read is said failed, then read again with the other`() =
    runTest(main) {
      var calls = 0
      val reader =
        NearbyReader(base, gate = gate(), clock = { 1_000_000L }, fetch = { calls++; answer(place(-6.1, 2750), place(1.2, 1850, read = calls > 1)) })
      val vm = NearbyViewModel(reader, null, clock = { 1_000_000L }, work = main)
      vm.askEnds(area, 900L)
      runCurrent()
      assertEquals(1, calls)
      assertEquals(-6.1, temp(vm, top.first)!!, 0.0)
      assertTrue(vm.reads.value[foot.first]!!.failed)
      assertNull(temp(vm, foot.first))
      advanceTimeBy(15_001)
      assertEquals(2, calls)
      assertEquals(1.2, temp(vm, foot.first)!!, 0.0)
      assertFalse(vm.reads.value[foot.first]!!.failed)
    }

  @Test
  fun `an area with a top only is read at its top with its point`() =
    runTest(main) {
      val asked = mutableListOf<String>()
      val reader = NearbyReader(base, gate = gate(), clock = { 1_000_000L }, fetch = { url -> asked += url; point(url) })
      val vm = NearbyViewModel(reader, null, clock = { 1_000_000L }, work = main)
      vm.askEnds(area.copy(footM = null), 900L)
      advanceUntilIdle()
      assertEquals(listOf(top.second), asked)
    }
}
