package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.RouteDeparture
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteSample
import fr.auxfilsdesidees.vigie.data.RouteWeatherResponse
import fr.auxfilsdesidees.vigie.data.SavedRoute
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What « J'y vais ou pas ? » asks the server for a saved trip, and how often. */
@OptIn(ExperimentalCoroutinesApi::class)
class GoTripViewModelTest {
  private val start = 1_784_000_000L

  private fun route(id: String) = SavedRoute(id, id, RouteProfile.CAR, emptyList(), emptyList(), 1000, 600, List(2) { RouteSample(it, 43.7, -1.05, null, 0.0, it * 600, "a", "a") })

  private val answer = RouteWeatherResponse(emptyList(), emptyList(), "", "")

  /** The minutes (from the start) of the asks, and the departures asked for. */
  private inner class Server(val scope: TestScope, var signedIn: Boolean = true) {
    val asks = mutableListOf<Pair<Long, Long>>()
    var up = true
    var hangs = false
    var clockShiftS = 0L
    val vm =
      GoTripViewModel(MutableStateFlow(emptyList()), { signedIn }, { start + scope.currentTime / 1000 + clockShiftS }) { _, at ->
        asks += scope.currentTime / 60_000 to at - start
        if (hangs) awaitCancellation()
        if (up) answer else throw ApiException(502)
      }
    val minutes
      get() = asks.map { it.first }
  }

  private fun TestScope.pass(minutes: Int) {
    advanceTimeBy(minutes * 60_000L)
    runCurrent()
  }

  @Test
  fun `without an account nothing is asked, and what was read is forgotten once signed out`() = runTest {
    val s = Server(this, signedIn = false)
    val job = launch { s.vm.follow(route("a")) }
    pass(60)
    assertEquals(emptyList<Long>(), s.minutes)
    assertNull(s.vm.read.value)
    assertTrue(job.isCompleted)
    s.signedIn = true
    launch { s.vm.follow(route("a")) }
    runCurrent()
    assertNotNull(s.vm.read.value)
    s.signedIn = false
    pass(6)
    assertEquals(1, s.asks.size)
    assertNull(s.vm.read.value)
  }

  @Test
  fun `several trips are read apart, that of the Accueil once for both pages`() = runTest {
    val asked = mutableListOf<String>()
    val vm = GoTripViewModel(MutableStateFlow(listOf(route("a"), route("b"))), { true }, { start }) { trip, _ -> asked += trip.id; answer }
    assertTrue(vm.of(route("a")) === vm)
    val other = vm.of(route("b"))
    assertTrue(other !== vm && vm.of(route("b")) === other)
    val job = launch { other.follow(route("b")) }
    runCurrent()
    job.cancel()
    assertEquals(listOf("b"), asked)
    assertNull(vm.read.value)
  }

  @Test
  fun `the weather of the trip is read at once, then every 5 minutes`() = runTest {
    val s = Server(this)
    val job = launch { s.vm.follow(route("a")) { 120 } }
    pass(17)
    assertEquals(listOf(0L, 5L, 10L, 15L), s.minutes)
    // It leaves now, by the clock of the server.
    assertEquals(listOf(120L, 420L, 720L, 1020L), s.asks.map { it.second })
    assertEquals(start + 900, s.vm.read.value?.askedUtc)
    job.cancel()
  }

  @Test
  fun `a departure to come is asked for itself, and at once when it becomes the one to tell`() = runTest {
    val s = Server(this)
    val eight = RouteDeparture(start + 45 * 60, 3600)
    launch { s.vm.follow(route("a")) }.also { pass(1) }.cancel()
    s.hangs = true
    launch { s.vm.follow(route("a"), eight) { 120 } }.also { pass(1) }.cancel()
    // Until the answer of the departure is there, that of now goes on being told as such.
    assertEquals(listOf(0L to 0L, 1L to 2700L), s.asks)
    assertEquals(GoTripRead(route("a"), answer, start), s.vm.read.value)
    s.hangs = false
    val soon = launch { s.vm.follow(route("a"), eight) { 120 } }
    pass(5)
    assertEquals(listOf(2L to 2700L, 7L to 2700L), s.asks.drop(2))
    assertEquals(GoTripRead(route("a"), answer, start + 420, leaves = eight), s.vm.read.value)
    soon.cancel()
    // It has left: a trip that leaves now again.
    val gone = launch { s.vm.follow(route("a")) }
    runCurrent()
    assertEquals(7L to 420L, s.asks.last())
    assertNull(s.vm.read.value?.leaves)
    gone.cancel()
  }

  @Test
  fun `a departure that could not be read keeps what was read before it, as a read that failed`() = runTest {
    val s = Server(this)
    val eight = RouteDeparture(start + 45 * 60, 3600)
    s.up = false
    launch { s.vm.follow(route("a"), eight) }.also { runCurrent() }.cancel()
    assertEquals(GoTripRead(route("a"), failed = true, leaves = eight), s.vm.read.value)
    s.up = true
    launch { s.vm.follow(route("a")) }.also { pass(1) }.cancel()
    s.up = false
    launch { s.vm.follow(route("a"), eight) }.also { runCurrent() }.cancel()
    assertEquals(GoTripRead(route("a"), answer, start, failed = true, leaves = eight), s.vm.read.value)
  }

  @Test
  fun `a read that failed is tried again after a minute, and the last answer keeps its age`() = runTest {
    val s = Server(this)
    val job = launch { s.vm.follow(route("a")) }
    pass(1)
    s.up = false
    pass(7)
    assertEquals(listOf(0L, 5L, 6L, 7L, 8L), s.minutes)
    assertEquals(GoTripRead(route("a"), answer, start, failed = true), s.vm.read.value)
    s.up = true
    pass(1)
    assertEquals(GoTripRead(route("a"), answer, start + 540, failed = false), s.vm.read.value)
    pass(5)
    assertEquals(listOf(0L, 5L, 6L, 7L, 8L, 9L, 14L), s.minutes)
    job.cancel()
  }

  @Test
  fun `out of the front nothing is read, and coming back asks only for what is due`() = runTest {
    val s = Server(this)
    launch { s.vm.follow(route("a")) }.also { pass(2) }.cancel()
    pass(1)
    // Two minutes left of the five.
    launch { s.vm.follow(route("a")) }.also { pass(1) }.cancel()
    assertEquals(listOf(0L), s.minutes)
    pass(180)
    assertEquals(listOf(0L), s.minutes)
    val back = launch { s.vm.follow(route("a")) }
    runCurrent()
    assertEquals(listOf(0L, 184L), s.minutes)
    back.cancel()
  }

  @Test
  fun `a read left without an answer is asked again on the way back`() = runTest {
    val s = Server(this)
    s.hangs = true
    launch { s.vm.follow(route("a")) }.also { pass(1) }.cancel()
    runCurrent()
    assertNull(s.vm.read.value)
    s.hangs = false
    val back = launch { s.vm.follow(route("a")) }
    runCurrent()
    assertEquals(listOf(0L, 1L), s.minutes)
    assertNotNull(s.vm.read.value?.weather)
    back.cancel()
  }

  @Test
  fun `two pages that show the block read once, and another trip is read afresh`() = runTest {
    val s = Server(this)
    val first = launch { s.vm.follow(route("a")) }
    val second = launch { s.vm.follow(route("a")) }
    pass(11)
    assertEquals(listOf(0L, 5L, 10L), s.minutes)
    first.cancel()
    pass(5)
    assertEquals(listOf(0L, 5L, 10L, 15L), s.minutes)
    second.cancel()
    val other = launch { s.vm.follow(route("b")) }
    runCurrent()
    assertEquals("b", s.vm.read.value?.trip?.id)
    assertEquals(5, s.asks.size)
    other.cancel()
  }

  @Test
  fun `a clock put back does not hold the next read off`() = runTest {
    val s = Server(this)
    launch { s.vm.follow(route("a")) }.also { pass(1) }.cancel()
    s.clockShiftS = -7200
    val job = launch { s.vm.follow(route("a")) }
    runCurrent()
    assertEquals(2, s.asks.size)
    job.cancel()
  }
}
