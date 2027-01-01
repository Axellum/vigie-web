package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.Shelf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A read of the beaches around or of Pistes that fails is tried again (seen on 28/11/2026: the beaches of Fort-de-France asked while the
 * API restarted never came, and the tab stayed « Mer »). Made-up beach, in the shape of `/v1/beaches`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyRetryTest {
  private val main = StandardTestDispatcher()

  private val beaches =
    """{"count":1,"beaches":[{"id":"beach-1","name":"Plage de l'Anse","lat":14.6,"lon":-61.07,"water":"sea","distance_km":0.3}],"attribution":"OSM"}"""

  @Before
  fun setUp() = Dispatchers.setMain(main)

  @After
  fun tearDown() = Dispatchers.resetMain()

  @Test
  fun `a failed read is tried again after 15 s, then 60 s, and the catalogue comes`() =
    runTest(main) {
      var calls = 0
      val reader = NearbyReader("https://api", fetch = { calls++; if (calls <= 2) throw ApiException(502) else beaches })
      val vm = NearbyViewModel(reader, null, clock = { 1_000_000L }, work = main)
      val ask = NearbyReader.beaches("https://api", 14.6037, -61.0742)
      vm.ask(ask, 86_400L, NearbyParser::beaches)
      runCurrent()
      assertEquals(1, calls)
      assertTrue(vm.reads.value[ask.first]!!.failed)
      assertNull(vm.reads.value[ask.first]!!.of<Catalogue<NearBeach>>())
      advanceTimeBy(15_001)
      assertEquals(2, calls)
      advanceTimeBy(60_001)
      assertEquals(3, calls)
      val read = vm.reads.value[ask.first]!!
      assertFalse(read.failed)
      assertEquals("beach-1", read.of<Catalogue<NearBeach>>()!!.items.single().id)
    }

  @Test
  fun `after its last try a read waits for the next ask, which reads again`() =
    runTest(main) {
      var calls = 0
      var up = false
      val reader = NearbyReader("https://api", fetch = { calls++; if (!up) throw ApiException(502) else beaches })
      val vm = NearbyViewModel(reader, null, clock = { 1_000_000L }, work = main)
      val ask = NearbyReader.beaches("https://api", 14.6037, -61.0742)
      vm.ask(ask, 86_400L, NearbyParser::beaches)
      advanceUntilIdle()
      assertEquals(1 + NearbyViewModel.RETRY_S.size, calls)
      assertTrue(vm.reads.value[ask.first]!!.failed)
      up = true
      vm.ask(ask, 86_400L, NearbyParser::beaches)
      advanceUntilIdle()
      assertEquals(2 + NearbyViewModel.RETRY_S.size, calls)
      assertFalse(vm.reads.value[ask.first]!!.failed)
    }

  @Test
  fun `a pull or the network back tries a failed read at once, without using up its waits`() =
    runTest(main) {
      var calls = 0
      val reader = NearbyReader("https://api", fetch = { calls++; throw ApiException(502) })
      val vm = NearbyViewModel(reader, null, clock = { 1_000_000L }, work = main)
      vm.ask(NearbyReader.beaches("https://api", 14.60, -61.07), 86_400L, NearbyParser::beaches)
      runCurrent()
      assertEquals(1, calls)
      vm.pulled()
      runCurrent()
      assertEquals(2, calls)
      vm.networkBack()
      runCurrent()
      assertEquals(3, calls)
      // The three waits are still to come, whole.
      advanceTimeBy(14_999)
      assertEquals(3, calls)
      advanceUntilIdle()
      assertEquals(3 + NearbyViewModel.RETRY_S.size, calls)
    }

  @Test
  fun `pulled again and again, a failed read is tried once every twenty seconds`() =
    runTest(main) {
      var calls = 0
      var now = 1_000_000L
      val reader = NearbyReader("https://api", fetch = { calls++; throw ApiException(502) })
      val vm = NearbyViewModel(reader, null, clock = { now }, work = main)
      vm.ask(NearbyReader.beaches("https://api", 14.60, -61.07), 86_400L, NearbyParser::beaches)
      runCurrent()
      repeat(4) {
        vm.pulled()
        runCurrent()
        now += 5_000
      }
      assertEquals(2, calls)
      vm.pulled()
      runCurrent()
      assertEquals(3, calls)
      // Each pull is still told to the pages: another one may show what is old.
      assertEquals(5, vm.pulls.value)
    }

  @Test
  fun `a network back while a read is failing is not lost, the next try comes at once`() =
    runTest(main) {
      var calls = 0
      lateinit var vm: NearbyViewModel
      val reader = NearbyReader("https://api", fetch = { if (++calls == 1) vm.networkBack(); throw ApiException(502) })
      vm = NearbyViewModel(reader, null, clock = { 1_000_000L }, work = main)
      vm.ask(NearbyReader.beaches("https://api", 14.60, -61.07), 86_400L, NearbyParser::beaches)
      runCurrent()
      assertEquals(2, calls)
    }

  @Test
  fun `a page pulled down and a new try ask the server, not the phone's cache`() =
    runTest(main) {
      val asked = mutableListOf<String>()
      var now = 1_000_000L
      var up = true
      val reader =
        NearbyReader("https://api", clock = { now }, fetch = { asked += "cache"; if (up) "1" else throw ApiException(502) }, fetchAgain = { asked += "server"; "2" })
      val vm = NearbyViewModel(reader, null, clock = { now }, work = main)
      val ask = "water" to "https://api/v1/water-levels"
      fun read(pulled: Boolean) = vm.ask(ask, 900L, { it }, pulled)
      read(pulled = false)
      advanceUntilIdle()
      // Five minutes later: young enough for the page left open, not for a pull.
      now += 300_000L
      read(pulled = false)
      advanceUntilIdle()
      assertEquals(listOf("cache"), asked)
      read(pulled = true)
      advanceUntilIdle()
      assertEquals(listOf("cache", "server"), asked)
      // Pulled again within the minute, the copy is still young.
      now += 30_000L
      read(pulled = true)
      advanceUntilIdle()
      assertEquals(listOf("cache", "server"), asked)
      up = false
      now += 900_000L
      read(pulled = false)
      advanceUntilIdle()
      assertEquals(listOf("cache", "server", "cache", "server"), asked)
      assertEquals("2", vm.reads.value[ask.first].of<String>())
    }

  @Test
  fun `a bulletin its service did not give leaves the last one known, on the screen and on the phone`() =
    runTest(main) {
      val kept = mutableMapOf<String, String>()
      val shelf =
        object : Shelf {
          override fun read(name: String) = kept[name]

          override fun write(name: String, text: String) = kept.set(name, text)

          override fun delete(name: String) = Unit.also { kept.remove(name) }

          override fun names() = kept.keys.toList()
        }
      val active = """{"status":"active","bulletins":[{"max_danger_level":3,"danger_ratings":[{"level":3}]}]}"""
      var said = active
      var now = 1_000_000L
      val reader = NearbyReader("https://api", shelf, clock = { now }, fetch = { said })
      val ask = "avalanches" to "https://api/v1/avalanches?lat=45.1&lon=6.1"
      suspend fun settled(vm: NearbyViewModel) {
        vm.ask(ask, 1_800L, NearbyParser::bulletin)
        // The copies are read and written off the test's thread.
        while (vm.reads.value[ask.first].let { it == null || it.reading || it.waiting }) {
          delay(1)
          withContext(Dispatchers.IO) { Thread.sleep(1) }
        }
      }
      val vm = NearbyViewModel(reader, null, clock = { now }, work = main, retryS = emptyList())
      settled(vm)
      assertEquals(3, vm.reads.value[ask.first].of<AvalancheBulletin>()?.maxLevel)
      said = """{"status":"unavailable","bulletins":[]}"""
      now += 7_200_000L
      vm.ask(ask, 1_800L, NearbyParser::bulletin)
      advanceUntilIdle()
      val read = vm.reads.value[ask.first]!!
      assertTrue(read.failed)
      assertEquals(3, read.of<AvalancheBulletin>()?.maxLevel)
      assertEquals(1_000L, read.readUtc)
      // The app closed and opened again: the bulletin of two hours ago is still there, with its hour.
      assertTrue(kept.getValue(ask.first).contains("active"))
      // No bulletin in force is an answer: it takes the place of the last one.
      said = """{"status":"confirmed_none","bulletins":[]}"""
      vm.ask(ask, 1_800L, NearbyParser::bulletin)
      while (vm.reads.value[ask.first]!!.let { it.reading || it.failed }) {
        delay(1)
        withContext(Dispatchers.IO) { Thread.sleep(1) }
      }
      assertNull(vm.reads.value[ask.first].of<AvalancheBulletin>())
    }
}
