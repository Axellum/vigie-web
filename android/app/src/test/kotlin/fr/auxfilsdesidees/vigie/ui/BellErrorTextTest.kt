package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.RainAlert
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.notify.BellState
import fr.auxfilsdesidees.vigie.notify.BellSync
import fr.auxfilsdesidees.vigie.notify.PhoneBells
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
 * What « Mes alertes » writes when the bells' server fails: the list of alerts (`rainError`) and the test notification
 * (`TestNote.Failed`). Reproduction first: a bell link that lets a raw error through, then the phone's own wrapping
 * ([PhoneBells.describe], as `PhoneBells.alerts` and `PhoneBells.test` do it).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BellErrorTextTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private val brest = FollowedPlace(Place("Brest", 48.39, -4.49), emptyList(), rain = RainAlert())

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
    LangRes.french()
  }

  /** The two texts « Mes alertes » shows after opening and after « tester », both failed with [err]. */
  private fun shown(err: Throwable): Pair<String?, String?> {
    val repo =
      VigieRepository.forTest(baseUrl = "https://api.test", clock = { NOW_MS }, io = UnconfinedTestDispatcher()) { _, _ ->
        throw IOException("offline")
      }
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(brest), 0)) }
    val link = BellLink({ BellState.Off }, { Result.failure(err) }, { Result.failure(err) })
    val vm = HomeViewModel(repo, store, bellLink = link, clock = { NOW_MS })
    vm.openAlerts()
    vm.testBell()
    return vm.bells.value.rainError to (vm.bells.value.test as? TestNote.Failed)?.message
  }

  @Test
  fun `a raw server error from the bell link is written in words, never as HTTP and a number`() {
    LangRes.english()
    assertEquals(HomeViewModel.describe(ApiException(503)) to HomeViewModel.describe(ApiException(503)), shown(ApiException(503)))
    LangRes.french()
    assertEquals(
      "Le serveur de Vigie a répondu une erreur (503)." to "Le serveur de Vigie a répondu une erreur (503).",
      shown(ApiException(503)),
    )
  }

  @Test
  fun `a raw network error from the bell link is written in words, never in Java's English`() {
    val dns = IOException("Unable to resolve host \"api.test\": No address associated with hostname")
    LangRes.french()
    val fr = "Pas de réponse du serveur de Vigie. Vérifiez la connexion."
    assertEquals(fr to fr, shown(dns))
    LangRes.english()
    val en = "No answer from the Vigie server. Check the connection."
    assertEquals(en to en, shown(dns))
  }

  @Test
  fun `the phone's own phrases are shown as they are`() {
    LangRes.english()
    val en = "The Vigie server cannot take any more phones for now."
    assertEquals(en to en, shown(IOException(PhoneBells.describe(ApiException(503)))))
    LangRes.french()
    val fr = "Le serveur de Vigie ne peut plus prendre de téléphone pour l'instant."
    assertEquals(fr to fr, shown(IOException(PhoneBells.describe(ApiException(503)))))
    assertEquals(BellSync.NOT_YET, shown(IOException(BellSync.NOT_YET)).first)
  }

  private companion object {
    const val NOW_MS = 1_795_373_156_000L
  }
}
