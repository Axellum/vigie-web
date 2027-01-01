package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacePicture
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
import org.junit.Assert.assertFalse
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

  private fun model(vararg places: FollowedPlace, reads: VigieRepository = repository): Pair<HomeViewModel, Memory> {
    val kv = Memory()
    PlacesStore(kv).save(Choices(places.toList(), 0))
    return HomeViewModel(reads, PlacesStore(kv)) to kv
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
    vm.applyAccountPlaces(PlaceChanges(remove = setOf(a.place.pointKey), add = listOf(remote("C", 46.0, 2.0)))) { true }
    assertEquals(listOf("C"), PlacesStore(kv).load().places.map { it.place.name })
  }

  @Test
  fun `a long name from the site is kept whole, and a moved place takes its new point`() = runTest {
    val (vm, kv) = model(a, b)
    val long = "x".repeat(50)
    vm.applyAccountPlaces(PlaceChanges(rename = mapOf(a.place.pointKey to long), move = mapOf(b.place.pointKey to remote("Moved", 45.0, 3.0)))) { true }
    val saved = PlacesStore(kv).load().places
    assertEquals(long, saved[0].place.name)
    assertEquals("Moved", saved[1].place.name)
    assertEquals(45.0, saved[1].place.lat, 0.0)
  }

  @Test
  fun `the picture of a place stays when the account gives it a name or a point`() = runTest {
    val (vm, kv) = model(a, b)
    vm.choosePicture(a.key, PlacePicture.Drawing("etretat"))
    vm.choosePicture(b.key, PlacePicture.Photo("b.jpg"))
    vm.applyAccountPlaces(PlaceChanges(rename = mapOf(a.place.pointKey to "Renamed"), move = mapOf(b.place.pointKey to remote("Moved", 45.0, 3.0)))) { true }
    assertEquals(listOf(PlacePicture.Drawing("etretat"), PlacePicture.Photo("b.jpg")), PlacesStore(kv).load().places.map { it.picture })
  }

  @Test
  fun `a window behind another one starts from what is saved`() = runTest {
    val (vm, kv) = model(a)
    PlacesStore(kv).save(Choices(listOf(a, b), 0))
    vm.applyAccountPlaces(PlaceChanges(add = listOf(remote("C", 46.0, 2.0)))) { true }
    assertEquals(listOf("A", "B", "C"), PlacesStore(kv).load().places.map { it.place.name })
  }

  @Test
  fun `a place moved onto a removed one takes its point, once`() = runTest {
    val (vm, kv) = model(a, b)
    vm.applyAccountPlaces(PlaceChanges(remove = setOf(b.place.pointKey), move = mapOf(a.place.pointKey to remote("A", 47.0, 2.0)))) { true }
    val saved = PlacesStore(kv).load().places
    assertEquals(listOf("A"), saved.map { it.place.name })
    assertEquals(47.0, saved[0].place.lat, 0.0)
  }

  @Test
  fun `a moved place keeps the spots chosen while the catalogue is not read`() = runTest {
    val chosen = a.copy(spots = listOf("x", "y"))
    val (vm, kv) = model(chosen)
    vm.applyAccountPlaces(PlaceChanges(move = mapOf(a.place.pointKey to remote("A", 48.01, 2.0)))) { true }
    assertEquals(listOf("x", "y"), PlacesStore(kv).load().places[0].spots)
  }

  @Test
  fun `a sign-out while the spots are read keeps the account's places off the phone`() = runTest {
    var signedIn = true
    // The person signs out while the site answers.
    val reader = VigieRepository(baseUrl = "https://api.test", siteUrl = "https://site.test") { signedIn = false; "{}" }
    val (vm, kv) = model(a, reads = reader)
    signedIn = true
    vm.applyAccountPlaces(PlaceChanges(add = listOf(remote("C", 46.0, 2.0)))) { signedIn }
    assertFalse("the catalogue was read", signedIn)
    assertEquals(listOf("A"), PlacesStore(kv).load().places.map { it.place.name })
  }
}
