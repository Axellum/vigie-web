package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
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
 * A read of the Plages and Pistes tab that fails is tried again (seen on 28/11/2026: the beaches of Fort-de-France asked while the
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
}
