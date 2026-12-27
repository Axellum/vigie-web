package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.notify.BellState
import fr.auxfilsdesidees.vigie.notify.RainSync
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
  private var toldAgain = 0
  private var sent = 1
  private var nowMs = NOW_MS

  private fun page(): HomeViewModel {
    val repo =
      VigieRepository.forTest(baseUrl = "https://api.test", clock = { nowMs }, io = UnconfinedTestDispatcher()) { _, _ ->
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
        test = { Result.success(sent) },
        again = {
          toldAgain++
          server
        },
      )
    return HomeViewModel(repo, store, bellLink = link, clock = { nowMs }).also { it.openBells() }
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
      nowMs += 5 * MINUTE
      vm.act()
      assertEquals(what, on, vm.bells.value.state)
    }
  }

  @Test
  fun `a test that was sent does not stand under a failure`() {
    for ((count, note) in listOf(1 to TestNote.Sent, 0 to TestNote.NotSent)) {
      server = failed
      sent = count
      val vm = page()
      server = on
      vm.testBell()
      assertEquals(note, vm.bells.value.test)
      assertEquals(on, vm.bells.value.state)
    }
  }

  @Test
  fun `the rain alerts that did not go are told again too`() {
    server = BellState.On(1, RainSync.Failed("Nouvel essai plus tard.", later = true))
    val vm = page()
    server = on
    nowMs += 5 * MINUTE
    vm.refreshForRain()
    assertEquals(on, vm.bells.value.state)
  }

  /** An hour in front of a server that does not answer, the network coming and going every minute. */
  private fun anHourAway(vm: HomeViewModel) {
    repeat(60) {
      nowMs += MINUTE
      vm.networkBack()
      vm.openBells()
      if (it % 5 == 4) vm.refreshForRain()
    }
  }

  @Test
  fun `a server away is not asked at each event, and the tries of the background keep their pace`() {
    anHourAway(page())
    assertEquals(1, told) // the one call that starts the tries of the background
    assertEquals(15, toldAgain) // every four minutes at most
  }

  @Test
  fun `a server that takes no more is left alone for an hour`() {
    server = BellState.Failed("Trop d'essais d'un coup : réessayez plus tard.", full = true)
    anHourAway(page())
    assertEquals(1, told)
    assertEquals(1, toldAgain)
  }

  @Test
  fun `bells told well are not told again`() {
    server = on
    val vm = page()
    nowMs += 5 * MINUTE
    vm.openBells()
    vm.networkBack()
    vm.refreshForRain()
    vm.testBell()
    assertEquals(1, told)
    assertEquals(0, toldAgain)
  }

  private companion object {
    const val NOW_MS = 1_798_372_800_000L
    const val MINUTE = 60_000L
  }
}
