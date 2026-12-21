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
import fr.auxfilsdesidees.vigie.notify.BellFailure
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
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/**
 * What « Mes alertes » writes when the bells' server fails: the list of alerts (`rainError`) and the test notification
 * (`TestNote.Failed`). The phone's own failures ([PhoneBells.alertsFailure], [PhoneBells.testFailure], as `PhoneBells.alerts`
 * and `PhoneBells.test` give them) keep their phrase; any other error is said in the app's words, never « HTTP 503 » nor
 * Java's English, in French as in English.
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

  /** The two texts « Mes alertes » shows: after opening, the alerts failed with [alerts]; after « tester », with [test]. */
  private fun shown(alerts: Throwable, test: Throwable = alerts): Pair<String?, String?> =
    shown(BellLink({ BellState.Off }, { Result.failure(test) }, { Result.failure(alerts) }))

  /** The same two texts, with [link] as the bells' server. */
  private fun shown(link: BellLink): Pair<String?, String?> {
    val repo =
      VigieRepository.forTest(baseUrl = "https://api.test", clock = { NOW_MS }, io = UnconfinedTestDispatcher()) { _, _ ->
        throw IOException("offline")
      }
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(brest), 0)) }
    val vm = HomeViewModel(repo, store, bellLink = link, clock = { NOW_MS })
    vm.openAlerts()
    vm.testBell()
    return vm.bells.value.rainError to (vm.bells.value.test as? TestNote.Failed)?.message
  }

  @Test
  fun `a raw server error from the bell link is written in words, never as HTTP and a number`() {
    LangRes.english()
    val en = "The Vigie server answered with an error (503)."
    assertEquals(en to en, shown(ApiException(503)))
    LangRes.french()
    val fr = "Le serveur de Vigie a répondu une erreur (503)."
    assertEquals(fr to fr, shown(ApiException(503)))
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
    val full = "The Vigie server cannot take any more phones for now."
    assertEquals(full to full, shown(PhoneBells.alertsFailure(ApiException(503)), PhoneBells.testFailure(ApiException(503))))
    LangRes.french()
    val plein = "Le serveur de Vigie ne peut plus prendre de téléphone pour l'instant."
    assertEquals(plein to plein, shown(PhoneBells.alertsFailure(ApiException(503)), PhoneBells.testFailure(ApiException(503))))
    // A server from before the alerts: the list says so, the test notification says the server sends none yet.
    assertEquals(
      BellSync.NOT_YET to "Le serveur de Vigie n'envoie pas encore de notification.",
      shown(PhoneBells.alertsFailure(ApiException(404)), PhoneBells.testFailure(ApiException(404))),
    )
    val offline = "Pas de réponse du serveur de Vigie. Nouvel essai plus tard."
    assertEquals(offline to offline, shown(PhoneBells.alertsFailure(IOException("offline")), PhoneBells.testFailure(IOException("offline"))))
  }

  @Test
  fun `the phone's phrase goes from the bells' server to the screen`() {
    // The app's link: PhoneBells.alerts and PhoneBells.test, here over a server that fails, as Navigation wires them.
    fun phone(err: Exception) = BellLink({ BellState.Off }, { PhoneBells.test { throw err } }, { PhoneBells.alerts { throw err } })
    LangRes.french()
    val plein = "Le serveur de Vigie ne peut plus prendre de téléphone pour l'instant."
    assertEquals(plein to plein, shown(phone(ApiException(503))))
    assertEquals(
      BellSync.NOT_YET to "Le serveur de Vigie n'envoie pas encore de notification.",
      shown(phone(ApiException(404))),
    )
    LangRes.english()
    val full = "The Vigie server cannot take any more phones for now."
    assertEquals(full to full, shown(phone(ApiException(503))))
  }

  @Test
  fun `a bell link that throws instead of failing is written in words too`() {
    fun throwing(err: Exception) = BellLink({ BellState.Off }, { throw err }, { throw err })
    LangRes.french()
    val server = "Le serveur de Vigie a répondu une erreur (503)."
    assertEquals(server to server, shown(throwing(ApiException(503))))
    val offline = "Pas de réponse du serveur de Vigie. Vérifiez la connexion."
    assertEquals(offline to offline, shown(throwing(IOException("Unable to resolve host \"api.test\""))))
    LangRes.english()
    val en = "The Vigie server answered with an error (503)."
    assertEquals(en to en, shown(throwing(ApiException(503))))
  }

  @Test
  fun `an empty phrase of the phone is never an empty line`() {
    LangRes.french()
    val offline = "Pas de réponse du serveur de Vigie. Vérifiez la connexion."
    assertEquals(offline to offline, shown(BellFailure("")))
    assertEquals(offline to offline, shown(BellFailure("  ")))
  }

  @Test
  fun `no status of the server is ever written as HTTP, in French as in English`() {
    for (english in listOf(false, true)) {
      if (english) LangRes.english() else LangRes.french()
      for (status in listOf(400, 401, 403, 404, 429, 500, 502, 503, 504)) {
        val raw = shown(ApiException(status))
        val phone = shown(PhoneBells.alertsFailure(ApiException(status)), PhoneBells.testFailure(ApiException(status)))
        for (text in listOf(raw.first, raw.second, phone.first, phone.second)) {
          assertFalse("$status, english=$english: $text", text.orEmpty().contains("HTTP"))
          assertFalse("$status, english=$english: empty", text.isNullOrBlank())
        }
      }
    }
  }

  private companion object {
    const val NOW_MS = 1_795_373_156_000L
  }
}
