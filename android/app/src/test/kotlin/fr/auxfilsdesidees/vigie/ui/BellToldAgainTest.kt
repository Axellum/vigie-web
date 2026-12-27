package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.notify.BellState
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * « Pas de réponse du serveur de Vigie » under the bells goes once the server answers: the page only knew its own telling, not the
 * one tried again in the background, and kept the failure even beside « Essai envoyé ».
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BellToldAgainTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private val failed = BellState.Failed("Pas de réponse du serveur de Vigie. Nouvel essai plus tard.")
  private val on = BellState.On(1)
  private var server: BellState = failed
  private var told = 0

  private fun page(): HomeViewModel {
    val repo =
      VigieRepository.forTest(baseUrl = "https://api.test", clock = { NOW_MS }, io = UnconfinedTestDispatcher()) { _, _ ->
        throw IOException("offline")
      }
    val brest = FollowedPlace(Place("Brest", 48.39, -4.49), emptyList(), bell = Bell.YELLOW)
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(brest), 0)) }
    val link =
      BellLink(
        sync = {
          told++
          server
        },
        test = { Result.success(1) },
      )
    return HomeViewModel(repo, store, bellLink = link, clock = { NOW_MS }).also { it.openBells() }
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
  fun `a failure of the bells is asked again when the page opens, the network is back or the rain is read again`() {
    val again =
      mapOf<String, HomeViewModel.() -> Unit>(
        "the page opens" to { openBells() },
        "the network is back" to { networkBack() },
        "the rain is read again" to { refreshForRain() },
      )
    for ((what, act) in again) {
      server = failed
      val vm = page()
      assertEquals(what, failed, vm.bells.value.state)
      server = on
      vm.act()
      assertEquals(what, on, vm.bells.value.state)
    }
  }

  @Test
  fun `a test that was sent does not stand under a failure`() {
    val vm = page()
    server = on
    vm.testBell()
    assertEquals(TestNote.Sent, vm.bells.value.test)
    assertEquals(on, vm.bells.value.state)
  }

  @Test
  fun `bells told well are not told again`() {
    server = on
    val vm = page()
    vm.openBells()
    vm.networkBack()
    vm.refreshForRain()
    vm.testBell()
    assertEquals(1, told)
  }

  private companion object {
    const val NOW_MS = 1_798_372_800_000L
  }
}
