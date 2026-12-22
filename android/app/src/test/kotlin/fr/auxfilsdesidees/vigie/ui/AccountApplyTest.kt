package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.notify.AccountPlace
import fr.auxfilsdesidees.vigie.notify.PlaceChanges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** What a sync changes on the phone, through the view model. Made-up places. */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountApplyTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private val repository = VigieRepository(baseUrl = "https://api.test", siteUrl = "https://site.test") { "{}" }
  private val a = FollowedPlace(Place("A", 48.0, 2.0), emptyList())
  private val b = FollowedPlace(Place("B", 47.0, 2.0), emptyList())

  private fun remote(name: String, lat: Double, lon: Double) = AccountPlace(name, name, "place", lat, lon, 25, null)

  private fun model(vararg places: FollowedPlace): Pair<HomeViewModel, Memory> {
    val kv = Memory()
    PlacesStore(kv).save(Choices(places.toList(), 0))
    return HomeViewModel(repository, PlacesStore(kv)) to kv
  }

  @Before
  fun main() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun reset() {
    Dispatchers.resetMain()
  }

  @Test
  fun `the only place is replaced, the new one being added before the old one goes`() = runTest {
    val (vm, kv) = model(a)
    vm.applyAccountPlaces(PlaceChanges(remove = setOf(a.place.pointKey), add = listOf(remote("C", 46.0, 2.0))))
    assertEquals(listOf("C"), PlacesStore(kv).load().places.map { it.place.name })
  }

  @Test
  fun `a long name from the site is kept whole, and a moved place takes its new point`() = runTest {
    val (vm, kv) = model(a, b)
    val long = "x".repeat(50)
    vm.applyAccountPlaces(PlaceChanges(rename = mapOf(a.place.pointKey to long), move = mapOf(b.place.pointKey to remote("Moved", 45.0, 3.0))))
    val saved = PlacesStore(kv).load().places
    assertEquals(long, saved[0].place.name)
    assertEquals("Moved", saved[1].place.name)
    assertEquals(45.0, saved[1].place.lat, 0.0)
  }

  @Test
  fun `a window behind another one starts from what is saved`() = runTest {
    val (vm, kv) = model(a)
    PlacesStore(kv).save(Choices(listOf(a, b), 0))
    vm.applyAccountPlaces(PlaceChanges(add = listOf(remote("C", 46.0, 2.0))))
    assertEquals(listOf("A", "B", "C"), PlacesStore(kv).load().places.map { it.place.name })
  }
}
