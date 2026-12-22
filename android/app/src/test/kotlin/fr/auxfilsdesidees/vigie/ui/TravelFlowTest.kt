package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.TravelCard
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.notify.BellState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * A journey of « Ici » seen by the app (sketch B of the voyage plan): the phone opens the app at home, then in Martinique,
 * then at home again. The card « Bienvenue », its bell, and the card of the way back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TravelFlowTest {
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
  private val lorient =
    """{"places":[{"name":"Lorient","region":"Brittany","cc":"FR","lat":47.7486,"lon":-3.3667,"population":57961}],"attribution":"GeoNames"}"""

  private val repository =
    VigieRepository(baseUrl = "https://api.test", siteUrl = "https://site.test") { url ->
      when {
        "/data/places.json" in url -> if ("lat=14." in url) sainteAnne else lorient
        "/v1/point" in url -> fixture("point_lorient.json")
        "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
        "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
        else -> fixture("activities_plouharnel.json")
      }
    }

  private val home = FollowedPlace(Place("Lorient", 47.75, -3.37, "Bretagne", here = true), listOf("plouharnel-la-grande-plage"))
  private var at: Pair<Double, Double>? = 47.75 to -3.37
  private var syncs = 0
  private var nowMs = 0L

  @Before
  fun main() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun reset() {
    Dispatchers.resetMain()
  }

  private fun model(): Pair<HomeViewModel, Memory> {
    val kv = Memory()
    val store = PlacesStore(kv).apply { save(Choices(listOf(home), 0)) }
    val bells = BellLink({ syncs++; BellState.Off }, { Result.success(null) })
    return HomeViewModel(repository, store, bellLink = bells, phone = { at?.let { PhoneFix(it.first, it.second, nowMs / 1000) } }, clock = { nowMs }) to kv
  }

  /** At home, then in Martinique: the journey begins from home. */
  private suspend fun kotlinx.coroutines.test.TestScope.toMartinique(vm: HomeViewModel) {
    advanceUntilIdle()
    vm.followPhone()
    advanceUntilIdle()
    at = 14.44 to -60.88
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
  }

  @Test
  fun `arriving in Martinique welcomes, its button gives « Ici » its bell, and home asks to take it away`() = runTest {
    val (vm, kv) = model()
    advanceUntilIdle()
    vm.followPhone()
    advanceUntilIdle()
    // The first opening after the update learns where « Ici » is, with its clock; no card.
    assertEquals("Bretagne", vm.app.value.choices.travel.last?.territory)
    assertEquals(3600, vm.app.value.choices.travel.last?.offsetS)
    assertEquals(TravelCard.NONE, vm.app.value.choices.travel.card)

    at = 14.44 to -60.88
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
    val there = vm.app.value.choices.travel
    assertEquals(TravelCard.WELCOME, there.card)
    assertEquals("Martinique", there.there)
    assertEquals("Lorient", there.home?.name)
    assertEquals(3600, there.home?.offsetS)

    vm.welcomeBell()
    advanceUntilIdle()
    assertEquals(Bell.YELLOW, vm.app.value.choices.herePlace?.bell)
    assertEquals(TravelCard.NONE, vm.app.value.choices.travel.card)
    assertEquals(1, syncs)

    at = 47.75 to -3.37
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(TravelCard.BACK, vm.app.value.choices.travel.card)

    vm.backStop()
    advanceUntilIdle()
    assertNull(vm.app.value.choices.herePlace?.bell)
    assertNull(vm.app.value.choices.travel.home)
    assertEquals(TravelCard.NONE, vm.app.value.choices.travel.card)
    assertEquals(vm.app.value.choices, PlacesStore(kv).load())
  }

  @Test
  fun `« Plus tard » keeps the journey without a bell, and home ends it without a card`() = runTest {
    val (vm, _) = model()
    toMartinique(vm)
    vm.welcomeLater()
    assertEquals(TravelCard.NONE, vm.app.value.choices.travel.card)
    assertEquals("Martinique", vm.app.value.choices.travel.there)
    assertNull(vm.app.value.choices.herePlace?.bell)
    assertEquals(0, syncs)
    at = 47.75 to -3.37
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
    assertEquals(TravelCard.NONE, vm.app.value.choices.travel.card)
    assertNull(vm.app.value.choices.travel.home)
  }

  @Test
  fun `« Garder » keeps the bell and ends the journey`() = runTest {
    val (vm, _) = model()
    toMartinique(vm)
    vm.welcomeBell()
    at = 47.75 to -3.37
    nowMs += HomeViewModel.FOLLOW_COOLDOWN_MS
    vm.followPhone()
    advanceUntilIdle()
    vm.backKeep()
    assertEquals(Bell.YELLOW, vm.app.value.choices.herePlace?.bell)
    assertNull(vm.app.value.choices.travel.home)
    assertEquals(TravelCard.NONE, vm.app.value.choices.travel.card)
  }
}
