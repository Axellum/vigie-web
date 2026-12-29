package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.OfflineCopies
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.Shelf
import fr.auxfilsdesidees.vigie.data.VigieRepository
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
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

/** The page of a place whose weather could not be read while its official warnings were, and the other way round. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeWarningsAloneTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private class Folder : Shelf {
    val files = mutableMapOf<String, String>()

    override fun read(name: String) = files[name]

    override fun write(name: String, text: String) {
      files[name] = text
    }

    override fun delete(name: String) {
      files.remove(name)
    }

    override fun names() = files.keys.toList()
  }

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val start = 1_795_373_156L
  private var serverUtc = start

  /** How far the phone's clock is ahead of the server's (s). */
  private var skew = 0L
  private val copies = OfflineCopies(Folder())
  private val points = mutableListOf<String>()
  private val asked = mutableListOf<String>()
  private var changes = 0
  private var weather: suspend () -> String = { pointAt(serverUtc) }
  private var warnings: suspend () -> String = { warningsAt(serverUtc) }

  private fun pointAt(utc: Long) = fixture("point_lorient.json").replace(Regex(""""server_utc"\s*:\s*\d+"""), """"server_utc":$utc""")

  private fun warningsAt(utc: Long, level: String? = null) =
    """{"server_utc":$utc,"countries":["FR"],"coverage":[{"source":"meteofrance","country":"FR","status":"ok"}],"vigilances":[""" +
      (level?.let { """{"id":"$it","source":"meteofrance","level":"$it","phenomenon":"wind","onset_utc":${start - 3600},"ends_utc":${start + 36_000},"texts":[]}""" } ?: "") + "]}"

  private val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37), emptyList())
  private var fix = 47.75 to -3.37

  private fun TestScope.model(place: FollowedPlace = lorient): HomeViewModel {
    val repo =
      VigieRepository.forTest(baseUrl = "https://api.test", siteUrl = "https://site.test", clock = ::phoneMs, copies = copies, io = UnconfinedTestDispatcher(testScheduler)) { url, _ ->
        asked += url
        when {
          "/data/places.json" in url -> """{"places":[{"name":"Lorient","region":"Bretagne","cc":"FR","lat":47.75,"lon":-3.37}]}"""
          "/v1/point" in url -> {
            points += url
            weather()
          }
          "/v1/vigilances" in url -> warnings()
          "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
          else -> fixture("activities_plouharnel.json")
        }
      }
    val store = PlacesStore(Memory()).apply { save(Choices(listOf(place), 0)) }
    val vm = HomeViewModel(repo, store, onChange = { changes++ }, phone = { PhoneFix(fix.first, fix.second, phoneMs() / 1000) }, clock = ::phoneMs)
    advanceUntilIdle()
    return vm
  }

  private fun phoneMs() = (serverUtc + skew) * 1000

  private fun HomeViewModel.state(key: String = lorient.key) = app.value.states[key]

  private fun HomeViewModel.ready(key: String = lorient.key) = state(key) as HomeState.Ready

  /** What the head of the page says of the official warnings, worked out as the screen does. */
  private fun HomeState.Ready.said(): Vigil.Report {
    val now = Vigil.nowUtc(snapshot, phoneMs() / 1000)
    return Vigil.report(snapshot.vigilances, now, Vigil.isStale(snapshot, now, warningsFailed))
  }

  private val down: suspend () -> String = { throw ApiException(503) }

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  // ------------------------------------------------------------------------- the weather fails, the warnings are read

  @Test
  fun `a red warning read while the weather fails is on the page at once, as fresh, over the weather of before`() = runTest {
    val vm = model()
    assertEquals(Vigil.Status.None, vm.ready().said().status)
    val before = vm.ready().snapshot
    val drawn = changes

    serverUtc += 300
    weather = down
    warnings = { warningsAt(serverUtc, "RED") }
    vm.refresh()
    advanceUntilIdle()
    val state = vm.ready()
    assertEquals(listOf(Vigil.Status.Warnings, "RED"), state.said().let { listOf(it.status, it.view.level) })
    // The weather is that of before, with its time and why it was not read.
    assertEquals(before.copy(vigilances = null), state.snapshot.copy(vigilances = null))
    assertTrue(state.error.orEmpty().contains("503"))
    // The widgets draw the copy again: it has the red one, and still the weather of before.
    assertEquals(drawn + 1, changes)
    assertEquals(start, copies.read(lorient.place)?.fetchedAtUtc)
  }

  @Test
  fun `a warning lifted leaves the page and « none in force » is said, though the weather fails`() = runTest {
    warnings = { warningsAt(serverUtc, "RED") }
    val vm = model()
    assertEquals(Vigil.Status.Warnings, vm.ready().said().status)
    serverUtc += 300
    weather = down
    warnings = { warningsAt(serverUtc) }
    vm.refresh()
    advanceUntilIdle()
    assertEquals(Vigil.Status.None, vm.ready().said().status)
    // Said for as long as any read: past half an hour without another one, no more.
    serverUtc += Words.OLD_READ_S - 1
    assertEquals(Vigil.Status.None, vm.ready().said().status)
    serverUtc += 1
    assertEquals(Vigil.Status.StatusUnknown, vm.ready().said().status)
  }

  @Test
  fun `fresh warnings do not make the weather pass for read, it is asked again as after any failure`() = runTest {
    val vm = model()
    weather = down
    serverUtc += 300
    vm.refresh()
    advanceUntilIdle()
    assertEquals(2, points.size)
    // One minute after a first failure, two after the second ([HomeViewModel.tick]).
    serverUtc += 60
    vm.tick()
    advanceUntilIdle()
    assertEquals(3, points.size)
    serverUtc += 60
    vm.tick()
    advanceUntilIdle()
    assertEquals(3, points.size)
    // Coming back to the app reads it at once.
    vm.refreshIfStale()
    advanceUntilIdle()
    assertEquals(4, points.size)
    weather = { pointAt(serverUtc) }
    serverUtc += 60
    vm.refresh()
    advanceUntilIdle()
    val back = vm.ready()
    assertEquals(listOf<Any?>(null, false, serverUtc, null), listOf(back.error, back.failed, back.snapshot.point.serverUtc, back.snapshot.vigilances?.fetchedAtUtc))
    // As many reads of the warnings as of the weather, not one more.
    assertEquals(points.size, asked.count { "/v1/vigilances" in it })
  }

  @Test
  fun `the warnings then fail as well, they are the last known, and stay so while they are read again`() = runTest {
    val vm = model()
    serverUtc += 300
    weather = down
    warnings = { warningsAt(serverUtc, "RED") }
    vm.refresh()
    advanceUntilIdle()
    // Read again: they still count as read meanwhile.
    val gate = CompletableDeferred<Unit>()
    warnings = {
      gate.await()
      throw IOException("timeout")
    }
    serverUtc += 60
    vm.refresh()
    advanceUntilIdle()
    assertTrue(vm.ready().refreshing)
    assertEquals(Vigil.Status.Warnings, vm.ready().said().status)
    gate.complete(Unit)
    advanceUntilIdle()
    assertFalse(vm.ready().refreshing)
    assertEquals(listOf(Vigil.Status.LastKnownWarnings, "RED"), vm.ready().said().let { listOf(it.status, it.view.level) })
  }

  @Test
  fun `a red warning is on the page as soon as it is read, though the weather is still awaited`() = runTest {
    val vm = model()
    val before = vm.ready().snapshot
    serverUtc += 300
    val gate = CompletableDeferred<Unit>()
    weather = {
      gate.await()
      throw IOException("timeout")
    }
    warnings = { warningsAt(serverUtc, "RED") }
    vm.refresh()
    advanceUntilIdle()
    // The page is still being read, over the weather of before, which has not failed yet.
    assertEquals(listOf<Any?>(true, null, false), vm.ready().let { listOf(it.refreshing, it.error, it.failed) })
    assertEquals(listOf(Vigil.Status.Warnings, "RED"), vm.ready().said().let { listOf(it.status, it.view.level) })
    assertEquals(before.copy(vigilances = null), vm.ready().snapshot.copy(vigilances = null))
    gate.complete(Unit)
    advanceUntilIdle()
    assertEquals(listOf<Any?>(false, true), vm.ready().let { listOf(it.refreshing, it.failed) })
    assertEquals(Vigil.Status.Warnings, vm.ready().said().status)
  }

  @Test
  fun `a red warning shown while the weather was awaited stays when that read is given up for another one without the warnings`() = runTest {
    val vm = model()
    serverUtc += 300
    weather = { CompletableDeferred<String>().await() }
    warnings = { warningsAt(serverUtc, "RED") }
    vm.refresh()
    advanceUntilIdle()
    assertEquals(Vigil.Status.Warnings, vm.ready().said().status)
    // The phone slept, and the app reads the place again without waiting for the first read.
    serverUtc += 3600
    weather = { pointAt(serverUtc) }
    warnings = down
    vm.refreshIfStale()
    advanceUntilIdle()
    assertEquals(listOf<Any?>(null, serverUtc), vm.ready().let { listOf(it.error, it.snapshot.point.serverUtc) })
    assertEquals(listOf(Vigil.Status.LastKnownWarnings, "RED"), vm.ready().said().let { listOf(it.status, it.view.level) })
  }

  @Test
  fun `a warning read at the first opening while the weather failed stays when the weather comes without the warnings`() = runTest {
    weather = down
    warnings = { warningsAt(serverUtc, "RED") }
    val vm = model()
    assertTrue(vm.state() is HomeState.Failed)
    serverUtc += 60
    weather = { pointAt(serverUtc) }
    warnings = down
    vm.refresh()
    advanceUntilIdle()
    assertEquals(null, vm.ready().error)
    assertEquals(listOf(Vigil.Status.LastKnownWarnings, "RED"), vm.ready().said().let { listOf(it.status, it.view.level) })
  }

  @Test
  fun `warnings read before the phone slept are not of now when the weather fails at last`() = runTest {
    val vm = model()
    serverUtc += 300
    val gate = CompletableDeferred<Unit>()
    weather = {
      gate.await()
      throw IOException("timeout")
    }
    warnings = { warningsAt(serverUtc, "RED") }
    vm.refresh()
    advanceUntilIdle()
    serverUtc += 3 * 3600 + 600
    gate.complete(Unit)
    advanceUntilIdle()
    assertEquals(listOf(Vigil.Status.LastKnownWarnings, "RED"), vm.ready().said().let { listOf(it.status, it.view.level) })
  }

  @Test
  fun `without any weather of before, the page of the failure says the warnings, and keeps them while it tries again`() = runTest {
    weather = down
    warnings = { warningsAt(serverUtc, "RED") }
    val vm = model()
    var failed = vm.state() as HomeState.Failed
    assertTrue(failed.message.contains("503"))
    assertEquals(listOf<Any?>(listOf("RED"), start, false), listOf(failed.warnings?.items?.map { it.level }, failed.warnings?.fetchedAtUtc, failed.warnings?.kept))

    // Tried again: the red one does not go while it is awaited; not read this time, it is the last known.
    val gate = CompletableDeferred<Unit>()
    warnings = {
      gate.await()
      throw IOException("timeout")
    }
    serverUtc += 60
    vm.refresh()
    advanceUntilIdle()
    failed = vm.state() as HomeState.Failed
    assertTrue(failed.refreshing)
    assertEquals(listOf("RED"), failed.warnings?.items?.map { it.level })
    gate.complete(Unit)
    advanceUntilIdle()
    failed = vm.state() as HomeState.Failed
    assertEquals(listOf<Any?>(false, true, start), listOf(failed.refreshing, failed.warnings?.kept, failed.warnings?.serverUtc))

    weather = { pointAt(serverUtc) }
    warnings = { warningsAt(serverUtc) }
    serverUtc += 60
    vm.refresh()
    advanceUntilIdle()
    assertEquals(Vigil.Status.None, vm.ready().said().status)
    assertNull(vm.ready().error)
  }

  @Test
  fun `with nothing read at all, the page of the failure has no word on the warnings`() = runTest {
    weather = down
    warnings = down
    val vm = model()
    assertNull((vm.state() as HomeState.Failed).warnings)
    val gate = CompletableDeferred<Unit>()
    weather = {
      gate.await()
      pointAt(serverUtc)
    }
    vm.refresh()
    advanceUntilIdle()
    assertEquals(HomeState.Loading, vm.state())
    gate.complete(Unit)
  }

  @Test
  fun `« Ici » that moved is told the warnings of its new point, never beside the weather of the point left`() = runTest {
    val here = FollowedPlace(Place("Lorient", 47.75, -3.37, here = true), emptyList())
    warnings = { warningsAt(serverUtc, "YELLOW") }
    val vm = model(here)
    // About 3.7 km further, near enough for the page to stay while the new point is read.
    fix = 47.75 to -3.32
    serverUtc += 300
    weather = down
    warnings = { warningsAt(serverUtc, "RED") }
    vm.refresh()
    advanceUntilIdle()
    assertTrue(points.last().contains("lon=-3.32"))
    val state = vm.state(FollowedPlace.HERE_KEY)
    assertEquals(listOf("RED"), (state as HomeState.Failed).warnings?.items?.map { it.level })
    // It moves on, and nothing can be read there: the warnings of the point before are not those of this one.
    fix = 47.75 to -3.27
    warnings = down
    serverUtc += 300
    vm.refresh()
    advanceUntilIdle()
    assertTrue(points.last().contains("lon=-3.27"))
    assertNull((vm.state(FollowedPlace.HERE_KEY) as HomeState.Failed).warnings)
  }

  @Test
  fun `a phone whose clock is wrong says the warnings of now, and the weather keeps its age`() = runTest {
    for (wrong in listOf(-7200L, 0L, 7200L)) {
      skew = wrong
      serverUtc = start
      weather = { pointAt(serverUtc) }
      warnings = { warningsAt(serverUtc) }
      val vm = model()
      serverUtc += 40 * 60
      weather = down
      warnings = { warningsAt(serverUtc, "RED") }
      vm.refresh()
      advanceUntilIdle()
      serverUtc += 10 * 60
      val state = vm.ready()
      val now = Vigil.nowUtc(state.snapshot, phoneMs() / 1000)
      assertEquals("$wrong", serverUtc, now)
      assertEquals("$wrong", Vigil.Status.Warnings, state.said().status)
      assertEquals("$wrong", 50 * 60L, now - state.snapshot.point.serverUtc)
      // Set right by hand since the weather was read: the warnings read after it tell the time, the weather is as old as it is.
      skew = 0
      vm.refresh()
      advanceUntilIdle()
      assertEquals("$wrong", serverUtc, Vigil.nowUtc(vm.ready().snapshot, phoneMs() / 1000))
    }
  }

  @Test
  fun `the app opened again shows the warnings kept without their weather`() = runTest {
    model()
    serverUtc += 300
    weather = down
    warnings = { warningsAt(serverUtc, "RED") }
    model()
    warnings = down
    serverUtc += 300
    val again = model()
    assertEquals(listOf(Vigil.Status.LastKnownWarnings, "RED"), again.ready().said().let { listOf(it.status, it.view.level) })
    assertEquals(start, again.ready().snapshot.point.serverUtc)
  }

  // ------------------------------------------------------------------------- the weather is read, the warnings fail

  @Test
  fun `a warning in force stays as the last known when the weather is read without the warnings`() = runTest {
    warnings = { warningsAt(serverUtc, "RED") }
    val vm = model()
    serverUtc += 300
    warnings = down
    vm.refresh()
    advanceUntilIdle()
    val state = vm.ready()
    assertEquals(listOf<Any?>(null, serverUtc), listOf(state.error, state.snapshot.point.serverUtc))
    assertEquals(listOf(Vigil.Status.LastKnownWarnings, "RED"), state.said().let { listOf(it.status, it.view.level) })
    // The time said with it is that of its read, five minutes ago.
    val now = Vigil.nowUtc(state.snapshot, phoneMs() / 1000)
    assertEquals(listOf(serverUtc, start), listOf(now, Vigil.readUtc(state.snapshot, now)))
    // The app opened again says the same, from its copy, before anything is read.
    val gate = CompletableDeferred<Unit>()
    weather = {
      gate.await()
      pointAt(serverUtc)
    }
    val again = model()
    assertTrue(again.ready().refreshing)
    assertEquals(Vigil.Status.LastKnownWarnings, again.ready().said().status)
    gate.complete(Unit)
  }

  @Test
  fun `no warning known of before is « not read » when the warnings fail, never « none in force »`() = runTest {
    val vm = model()
    serverUtc += 300
    warnings = down
    vm.refresh()
    advanceUntilIdle()
    assertEquals(Vigil.Status.Unread, vm.ready().said().status)
  }
}
