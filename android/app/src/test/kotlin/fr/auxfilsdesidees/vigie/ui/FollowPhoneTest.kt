package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.VigieRepository
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** « Ici » at each opening: it goes where the phone is, rounded to about 1 km, named by the site, and is read there. */
@OptIn(ExperimentalCoroutinesApi::class)
class FollowPhoneTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val sainteAnne =
    """{"places":[{"name":"Sainte-Anne","region":"Martinique","cc":"MQ","lat":14.4317,"lon":-60.8849,"population":4306}],"attribution":"GeoNames"}"""

  private val asked = mutableListOf<String>()
  private var siteNames = true

  /** Holds the weather of the point near Sainte-Anne (or at [slowAt]) until it is completed: the town comes first. */
  private var slowWeather: CompletableDeferred<Unit>? = null
  private var slowAt = "lat=14.44"

  private val repository =
    VigieRepository(baseUrl = "https://api.test", siteUrl = "https://site.test") { url ->
      asked += url
      if ("/v1/point" in url && slowAt in url) slowWeather?.await()
      when {
        "/data/places.json" in url -> if (siteNames) sainteAnne else throw fr.auxfilsdesidees.vigie.data.ApiException(400)
        "/v1/point" in url -> fixture("point_lorient.json")
        "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
        "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
        else -> fixture("activities_plouharnel.json")
      }
    }

  private val home = FollowedPlace(Place("Lorient", 47.75, -3.37, "Brittany", here = true), listOf("plouharnel-la-grande-plage"))

  @Before
  fun main() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun reset() {
    Dispatchers.resetMain()
  }

  private var nowMs = 0L

  private fun model(choices: Choices, at: Pair<Double, Double>?, clock: () -> Long = { nowMs }): Pair<HomeViewModel, Memory> {
    val kv = Memory()
    val store = PlacesStore(kv).apply { save(choices) }
    return HomeViewModel(repository, store, phone = { at?.let(::fix) }, clock = clock) to kv
  }

  /** The phone's position, worked out now. */
  private fun fix(at: Pair<Double, Double>) = PhoneFix(at.first, at.second, nowMs / 1000)

  @Test
  fun `the phone abroad moves « Ici », names it, parks its far spots and reads it there`() = runTest {
    val (vm, kv) = model(Choices(listOf(home), 0), 14.44123 to -60.87987)
    vm.followPhone()
    advanceUntilIdle()
    val here = vm.app.value.choices.herePlace!!
    assertEquals(Place("Sainte-Anne", 14.44, -60.88, "Martinique", here = true), here.place)
    assertEquals(emptyList<String>(), here.spots)
    assertEquals(listOf("plouharnel-la-grande-plage"), here.parked)
    assertEquals(FollowedPlace.HERE_KEY, here.key)
    assertEquals(vm.app.value.choices, PlacesStore(kv).load())
    // Only two decimals of the position leave the phone.
    assertTrue(asked.contains("https://site.test/data/places.json?lat=14.44&lon=-60.88"))
    assertTrue(asked.contains("https://api.test/v1/point?lat=14.44&lon=-60.88&cell=0.01&compact=false"))
    val state = vm.app.value.states[FollowedPlace.HERE_KEY] as HomeState.Ready
    assertEquals("Ici · Sainte-Anne", state.snapshot.place.label)
  }

  @Test
  fun `a site that names nothing leaves « Ici » alone, then the next opening names it`() = runTest {
    siteNames = false
    val (vm, _) = model(Choices(listOf(home), 0), 14.44 to -60.88)
    vm.followPhone()
    advanceUntilIdle()
    assertEquals("Ici", vm.app.value.choices.herePlace!!.place.label)
    siteNames = true
    asked.clear()
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
    assertEquals("Ici · Sainte-Anne", vm.app.value.choices.herePlace!!.place.label)
    // The point did not move: only its town was asked, the weather stays.
    assertFalse(asked.any { "/v1/point" in it })
    assertEquals("Ici · Sainte-Anne", (vm.app.value.states[FollowedPlace.HERE_KEY] as HomeState.Ready).snapshot.place.label)
  }

  @Test
  fun `the same point named already asks nothing, and no place « Ici » never asks the phone`() = runTest {
    val (vm, _) = model(Choices(listOf(home), 0), 47.7512 to -3.3703)
    advanceUntilIdle()
    asked.clear()
    vm.followPhone()
    advanceUntilIdle()
    // The first time only, its town is asked again for the territory of its journeys (the card « Bienvenue »).
    assertEquals(listOf("https://site.test/data/places.json?lat=47.75&lon=-3.37"), asked)
    asked.clear()
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(emptyList<String>(), asked)

    var phoneAsked = false
    val fixed = FollowedPlace(Place("Paris", 48.8534, 2.3488), emptyList())
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(fixed), 0)) }
    val other = HomeViewModel(repository, store, phone = { phoneAsked = true; fix(14.44 to -60.88) })
    other.followPhone()
    advanceUntilIdle()
    assertFalse(phoneAsked)
    assertEquals(fixed, other.app.value.choices.places.single())
  }

  @Test
  fun `« Utiliser ma position » adds « Ici » once and names it`() = runTest {
    val fixed = FollowedPlace(Place("Paris", 48.8534, 2.3488), emptyList())
    val (vm, _) = model(Choices(listOf(fixed), 0), null)
    assertTrue(vm.addPlace(Place("", 14.44, -60.88, here = true), emptyList()))
    advanceUntilIdle()
    assertEquals(1, vm.app.value.choices.current)
    assertEquals("Ici · Sainte-Anne", vm.app.value.choices.herePlace!!.place.label)
    assertTrue(vm.addPlace(Place("", 14.44, -60.88, here = true), emptyList()))
    assertEquals(2, vm.app.value.choices.places.size)
  }

  @Test
  fun `« Ici » named while its weather is read shows its town when the weather comes`() = runTest {
    val weather = CompletableDeferred<Unit>()
    slowWeather = weather
    val fixed = FollowedPlace(Place("Paris", 48.8534, 2.3488), emptyList())
    val (vm, _) = model(Choices(listOf(fixed), 0), null)
    vm.addPlace(Place("", 14.44, -60.88, here = true), emptyList())
    advanceUntilIdle()
    assertEquals("Ici · Sainte-Anne", vm.app.value.choices.herePlace!!.place.label)
    assertTrue(vm.app.value.states[FollowedPlace.HERE_KEY] is HomeState.Loading)
    weather.complete(Unit)
    advanceUntilIdle()
    assertEquals("Ici · Sainte-Anne", (vm.app.value.states[FollowedPlace.HERE_KEY] as HomeState.Ready).snapshot.place.label)
  }

  @Test
  fun `followPhone skips within cooldown and runs again once cooldown elapses`() = runTest {
    var reads = 0
    var pos = 14.44 to -60.88
    val kv = Memory()
    val store = PlacesStore(kv).apply { save(Choices(listOf(home), 0)) }
    val vm = HomeViewModel(repository, store, phone = { reads++; fix(pos) }, clock = { nowMs })

    // First call runs even when clock is 0L.
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(1, reads)
    assertEquals("Ici · Sainte-Anne", vm.app.value.choices.herePlace!!.place.label)

    // Within cooldown: phone() is not called.
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS - 1
    pos = 47.75 to -3.37
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(1, reads)

    // Once cooldown elapses: phone() runs again.
    nowMs += 1
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(2, reads)
  }

  @Test
  fun `followPhone returning null position does not consume cooldown`() = runTest {
    var pos: Pair<Double, Double>? = null
    var reads = 0
    val kv = Memory()
    val store = PlacesStore(kv).apply { save(Choices(listOf(home), 0)) }
    val vm = HomeViewModel(repository, store, phone = { reads++; pos?.let(::fix) }, clock = { nowMs })

    vm.followPhone()
    advanceUntilIdle()
    assertEquals(1, reads)

    // User grants/enables location right away: not blocked by a cooldown.
    pos = 14.44 to -60.88
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(2, reads)
    assertEquals("Ici · Sainte-Anne", vm.app.value.choices.herePlace!!.place.label)
  }

  @Test
  fun `a position one step of the approximate position away leaves « Ici » where it is, a farther one moves it`() =
    runTest {
      // 0.03° of longitude here, about 2.3 km: what the phone gives back and forth for the same place.
      var at = 47.75 to -3.34
      val store = PlacesStore(Memory()).apply { save(Choices(listOf(home), 0)) }
      val vm = HomeViewModel(repository, store, phone = { fix(at) }, clock = { nowMs })
      advanceUntilIdle()
      asked.clear()
      vm.followPhone()
      advanceUntilIdle()
      assertEquals(47.75 to -3.37, vm.app.value.choices.herePlace!!.place.let { it.lat to it.lon })
      assertFalse(asked.any { "/v1/point" in it })

      // About 5 km: « Ici » goes there and is read there.
      at = 47.75 to -3.30
      nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
      vm.followPhone()
      advanceUntilIdle()
      assertEquals(47.75 to -3.30, vm.app.value.choices.herePlace!!.place.let { it.lat to it.lon })
      assertTrue(asked.contains("https://api.test/v1/point?lat=47.75&lon=-3.30&cell=0.01&compact=false"))
    }

  @Test
  fun `« Ici » a few kilometres further keeps its page, and « J'y vais ou pas » waits for the new one`() = runTest {
    // About 3.7 km: further than one step of the position, near enough for the page to stay.
    var at = 47.75 to -3.37
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(home), 0)) }
    val vm = HomeViewModel(repository, store, phone = { fix(at) }, clock = { nowMs })
    advanceUntilIdle()
    val beaches = listOf(NearBeach("n", "Plage", 47.75, -3.32, true, 0.0, true))
    fun card(): GoBlock.Card? {
      val here = vm.app.value.choices.herePlace!!
      val state = vm.app.value.states[FollowedPlace.HERE_KEY] as HomeState.Ready
      return GoBlock.beach(state.snapshot, here.place, beaches, state.failed, nowMs / 1000)
    }
    val gate = CompletableDeferred<Unit>()
    slowWeather = gate
    slowAt = "lon=-3.32"
    at = 47.75 to -3.32
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(-3.32, vm.app.value.choices.herePlace!!.place.lon, 0.0)
    assertEquals(-3.37, (vm.app.value.states[FollowedPlace.HERE_KEY] as HomeState.Ready).snapshot.place.lon, 0.0)
    assertNull(card())
    gate.complete(Unit)
    advanceUntilIdle()
    assertEquals("Sainte-Anne", card()?.name)
  }

  @Test
  fun `addPlace with here true updates followPhone cooldown`() = runTest {
    var reads = 0
    val fixed = FollowedPlace(Place("Paris", 48.8534, 2.3488), emptyList())
    val kv = Memory()
    val store = PlacesStore(kv).apply { save(Choices(listOf(fixed), 0)) }
    val vm = HomeViewModel(repository, store, phone = { reads++; fix(14.44 to -60.88) }, clock = { nowMs })

    nowMs = 10_000L
    assertTrue(vm.addPlace(Place("", 14.44, -60.88, here = true), emptyList()))
    advanceUntilIdle()

    vm.followPhone()
    advanceUntilIdle()
    assertEquals(0, reads)

    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(1, reads)
  }

  // ----------------------------------------------------------------------------------------------- the app stays open

  @Test
  fun `with the app open, « Ici » follows at the refresh of every 5 minutes, and when the page is pulled down`() = runTest {
    var at = 47.75 to -3.37
    var reads = 0
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(home), 0)) }
    val vm = HomeViewModel(repository, store, phone = { reads++; fix(at) }, clock = { nowMs })
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(1, reads)

    // Driving: 5 minutes later, the timer of the screen finds the phone about 8 km away.
    at = 47.75 to -3.26
    nowMs += HomeViewModel.RAIN_REFRESH_MS
    asked.clear()
    vm.refreshForRain()
    advanceUntilIdle()
    assertEquals(2, reads)
    assertEquals(47.75 to -3.26, vm.app.value.choices.herePlace!!.place.let { it.lat to it.lon })
    assertTrue(asked.contains("https://api.test/v1/point?lat=47.75&lon=-3.26&cell=0.01&compact=false"))

    // Pulled down two minutes later: the phone has gone on.
    at = 47.75 to -3.15
    nowMs += 2 * HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.refresh()
    advanceUntilIdle()
    assertEquals(3, reads)
    assertEquals(47.75 to -3.15, vm.app.value.choices.herePlace!!.place.let { it.lat to it.lon })

    // Pulled down again and again: one position a minute at most.
    at = 47.75 to -3.00
    repeat(3) {
      vm.refresh()
      advanceUntilIdle()
    }
    assertEquals(3, reads)
    assertEquals(47.75 to -3.15, vm.app.value.choices.herePlace!!.place.let { it.lat to it.lon })
  }

  @Test
  fun `with the app open and another place shown, « Ici » follows all the same`() = runTest {
    val paris = FollowedPlace(Place("Paris", 48.85, 2.35), emptyList())
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(home, paris), 1)) }
    val vm = HomeViewModel(repository, store, phone = { fix(14.44 to -60.88) }, clock = { nowMs })
    vm.refreshForRain()
    advanceUntilIdle()
    assertEquals("Ici · Sainte-Anne", vm.app.value.choices.herePlace!!.place.label)
    assertEquals("Paris", vm.app.value.choices.currentPlace!!.place.name)
  }

  // ------------------------------------------------------------------------------------------ the date of the position

  @Test
  fun `the date of the position is kept with « Ici », and stays when the phone gives none`() = runTest {
    nowMs = 1_000_000_000L
    var at: Pair<Double, Double>? = 14.44 to -60.88
    val kv = Memory()
    val store = PlacesStore(kv).apply { save(Choices(listOf(home), 0)) }
    val vm = HomeViewModel(repository, store, phone = { at?.let(::fix) }, clock = { nowMs })
    assertNull(vm.app.value.hereReadUtc)
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(1_000_000L, vm.app.value.hereReadUtc)
    assertEquals(1_000_000L, PlacesStore(kv).hereReadUtc())

    // At the same place 5 minutes later: the position is of now, « Ici » stays.
    nowMs += HomeViewModel.RAIN_REFRESH_MS
    vm.refreshForRain()
    advanceUntilIdle()
    assertEquals(1_000_300L, vm.app.value.hereReadUtc)

    // The location switched off: two hours later it is still the position of then.
    at = null
    nowMs += 2 * 3_600_000L
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(1_000_300L, vm.app.value.hereReadUtc)
    assertFalse(vm.app.value.locating)
    assertEquals(1_000_300L, HomeViewModel(repository, PlacesStore(kv), clock = { nowMs }).app.value.hereReadUtc)
  }

  @Test
  fun `an old position the system still has moves « Ici » only when it is newer than the one it has`() = runTest {
    nowMs = 1_000_000_000L
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(home), 0)) }
    var fix = PhoneFix(14.44, -60.88, 1_000_000L - 7200)
    val vm = HomeViewModel(repository, store, phone = { fix }, clock = { nowMs })
    // « Ici » of an earlier version has no date: the position of two hours ago is taken, with its hour.
    vm.followPhone()
    advanceUntilIdle()
    assertEquals("Ici · Sainte-Anne", vm.app.value.choices.herePlace!!.place.label)
    assertEquals(1_000_000L - 7200, vm.app.value.hereReadUtc)

    // An older one: not taken.
    fix = PhoneFix(47.75, -3.37, 1_000_000L - 9000)
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(14.44, vm.app.value.choices.herePlace!!.place.lat, 1e-9)
    assertEquals(1_000_000L - 7200, vm.app.value.hereReadUtc)
  }

  @Test
  fun `a date ahead of the phone's clock does not hold « Ici » where it is`() = runTest {
    nowMs = 1_000_000_000L
    val store =
      PlacesStore(Memory()).apply {
        save(Choices(listOf(home), 0))
        saveHereRead(2_000_000L)
      }
    val vm = HomeViewModel(repository, store, phone = { fix(14.44 to -60.88) }, clock = { nowMs })
    vm.followPhone()
    advanceUntilIdle()
    assertEquals("Ici · Sainte-Anne", vm.app.value.choices.herePlace!!.place.label)
    assertEquals(1_000_000L, vm.app.value.hereReadUtc)

    // The clock put back by three hours, the app still open: the position is read again without waiting for them.
    nowMs -= 3 * 3_600_000L
    vm.refreshForRain()
    advanceUntilIdle()
    assertEquals(1_000_000L - 3 * 3600, vm.app.value.hereReadUtc)
  }

  @Test
  fun `the widgets lose the hour of an old position as soon as a new one says the phone is still there`() = runTest {
    siteNames = false // no new name to draw either
    nowMs = 1_000_000_000L
    val store =
      PlacesStore(Memory()).apply {
        save(Choices(listOf(home), 0))
        saveHereRead(1_000_000L - 3600)
      }
    var redrawn = 0
    val vm = HomeViewModel(repository, store, onChange = { redrawn++ }, phone = { fix(47.75 to -3.37) }, clock = { nowMs })
    advanceUntilIdle()
    redrawn = 0
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(1, redrawn)
    // Then every 5 minutes: nothing written on them changes with the position.
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(1, redrawn)
  }

  @Test
  fun `« Ici » says it is looking for the phone while it is`() = runTest {
    val answer = CompletableDeferred<PhoneFix?>()
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(home), 0)) }
    val vm = HomeViewModel(repository, store, phone = { answer.await() }, clock = { nowMs })
    advanceUntilIdle()
    assertFalse(vm.app.value.locating)
    vm.followPhone()
    assertTrue(vm.app.value.locating)
    answer.completeExceptionally(IllegalStateException("no provider"))
    advanceUntilIdle()
    assertFalse(vm.app.value.locating)
    assertEquals("Lorient", vm.app.value.choices.herePlace!!.place.name)
  }

  @Test
  fun `« Utiliser ma position » dates « Ici » by the position found, and by nothing when none was`() = runTest {
    nowMs = 1_000_000_000L
    val fixed = FollowedPlace(Place("Paris", 48.85, 2.35), emptyList())
    val (vm, kv) = model(Choices(listOf(fixed), 0), null)
    vm.located(1_000_000L - 40)
    assertTrue(vm.addPlace(Place("", 14.44, -60.88, here = true), emptyList()))
    advanceUntilIdle()
    assertEquals(1_000_000L - 40, vm.app.value.hereReadUtc)
    assertEquals(1_000_000L - 40, PlacesStore(kv).hereReadUtc())
    assertTrue(vm.addPlace(Place("", 47.75, -3.37, here = true), emptyList()))
    advanceUntilIdle()
    assertNull(vm.app.value.hereReadUtc)
  }
}
