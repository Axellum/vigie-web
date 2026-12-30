package fr.auxfilsdesidees.vigie.data

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The official warnings and the weather are read together: when one of the two fails, the other is not lost with it. */
@OptIn(ExperimentalCoroutinesApi::class)
class WarningsAloneTest {
  private class Memory : Shelf {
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

  private val server = 1_795_373_156L
  private var nowUtc = server
  private val copies = OfflineCopies(Memory())
  private val asked = mutableListOf<String>()
  private val told = mutableListOf<Vigilances>()
  private var point: suspend () -> String = { pointAt(nowUtc) }
  private var warnings: suspend () -> String = { warningsAt(nowUtc) }

  private fun pointAt(utc: Long) = fixture("point_lorient.json").replace(Regex(""""server_utc"\s*:\s*\d+"""), """"server_utc":$utc""")

  private fun warningsAt(utc: Long, vararg levels: String) =
    """{"server_utc":$utc,"countries":["FR"],"coverage":[{"source":"meteofrance","country":"FR","status":"ok"}],"vigilances":[""" +
      levels.joinToString(",") { """{"id":"$it","source":"meteofrance","level":"$it","phenomenon":"wind","onset_utc":${utc - 60},"ends_utc":${server + 36_000},"texts":[]}""" } + "]}"

  private fun TestScope.repository() =
    VigieRepository.forTest(baseUrl = "https://api.test", clock = { nowUtc * 1000 }, copies = copies, io = UnconfinedTestDispatcher(testScheduler)) { url, _ ->
      asked += url.substringAfter("https://api.test").substringBefore('?')
      when {
        "/v1/point" in url -> point()
        "/v1/vigilances" in url -> warnings()
        "/v1/activities/overview" in url -> {
          // Later than the weather: the place is then read in two stages.
          delay(1000)
          fixture("overview_three_spots.json")
        }
        else -> fixture("activities_plouharnel.json")
      }
    }

  /** Reads the place and gives why it failed; what was told of the warnings is in [told]. */
  private suspend fun VigieRepository.failure(place: Place = LORIENT, spots: List<String> = SPOTS): Exception? =
    try {
      load(place, spots) { told += it }
      null
    } catch (err: Exception) {
      err
    }

  private fun levels(v: Vigilances?) = v?.items?.map { it.level }

  // ------------------------------------------------------------------------- the weather fails, the warnings are read

  @Test
  fun `warnings read while the weather fails are told, and kept beside the weather of before`() = runTest {
    val repo = repository()
    val failures: List<Pair<Class<out Exception>, suspend () -> String>> =
      listOf(ApiException::class.java to { throw ApiException(503) }, IOException::class.java to { throw IOException("timeout") }, IllegalArgumentException::class.java to { "{" })
    for (spots in listOf(SPOTS, emptyList())) for ((kind, failing) in failures) {
      nowUtc = server
      point = { pointAt(nowUtc) }
      warnings = { warningsAt(nowUtc, "YELLOW") }
      repo.load(LORIENT, spots)
      val before = requireNotNull(copies.read(LORIENT))
      asked.clear()
      told.clear()

      nowUtc = server + 300
      point = failing
      warnings = { warningsAt(nowUtc, "RED") }
      val err = repo.failure(spots = spots)
      assertTrue("$err", kind.isInstance(err))
      assertEquals(listOf(listOf("RED")), told.map(::levels))
      assertEquals(nowUtc, told.single().fetchedAtUtc)
      assertFalse(told.single().kept)
      // The weather, its time and the spots of the copy are left as they were: only the warnings are new, with their own time.
      val after = requireNotNull(copies.read(LORIENT))
      assertEquals(before.copy(vigilances = after.vigilances, vigilancesFetchedAtUtc = nowUtc), after)
      val saved = requireNotNull(repo.saved(LORIENT, spots))
      assertEquals(listOf("RED"), levels(saved.vigilances))
      assertEquals(told.single(), saved.vigilances)
      assertEquals(listOf(server, server), listOf(saved.point.serverUtc, saved.fetchedAtUtc))
      // Not one request more: the point and the warnings once each.
      assertEquals(listOf(1, 1), listOf("/v1/point", "/v1/vigilances").map { path -> asked.count { it == path } })
    }
  }

  @Test
  fun `warnings still on their way when the weather fails are waited for`() = runTest {
    val repo = repository()
    repo.load(LORIENT, SPOTS)
    val gate = CompletableDeferred<Unit>()
    point = { throw IOException("refused") }
    warnings = {
      gate.await()
      warningsAt(nowUtc, "RED")
    }
    var err: Exception? = null
    val job = launch { err = repo.failure() }
    advanceUntilIdle()
    assertTrue(job.isActive)
    gate.complete(Unit)
    advanceUntilIdle()
    assertTrue("$err", err is IOException)
    assertEquals(listOf("RED"), levels(repo.saved(LORIENT, SPOTS)?.vigilances))
  }

  @Test
  fun `a warning lifted leaves the copy, though the weather fails`() = runTest {
    val repo = repository()
    warnings = { warningsAt(nowUtc, "RED") }
    repo.load(LORIENT, SPOTS)
    nowUtc += 300
    point = { throw IOException("timeout") }
    warnings = { warningsAt(nowUtc) }
    repo.failure()
    assertEquals(listOf(emptyList<String>()), told.map(::levels))
    val saved = requireNotNull(repo.saved(LORIENT, SPOTS)?.vigilances)
    assertEquals(listOf<Any>(emptyList<Vigilance>(), false), listOf(saved.items, saved.unavailable))
  }

  @Test
  fun `without a copy the warnings are told and kept alone, which makes no page`() = runTest {
    val repo = repository()
    point = { throw ApiException(500) }
    warnings = { warningsAt(nowUtc, "RED") }
    assertTrue(repo.failure() is ApiException)
    assertEquals(listOf(listOf("RED")), told.map(::levels))
    assertEquals(RawRead(null, null, null, warningsAt(nowUtc, "RED"), vigilancesFetchedAtUtc = nowUtc), copies.read(LORIENT))
    assertNull(repo.saved(LORIENT, SPOTS))
  }

  @Test
  fun `a weather read at the same moment by the app or a widget is not put back to the one of before`() = runTest {
    val shelf = Memory()
    val name = OfflineCopies.nameOf(LORIENT)
    val newer = RawRead(pointAt(server + 300), null, null, null, fetchedAtUtc = server + 300)
    var other: Thread? = null
    // Another reader writes its weather between the moment this one reads the copy and the moment it writes it.
    val slow =
      object : Shelf by shelf {
        override fun read(name: String): String? =
          shelf.read(name).also {
            if (other == null && it != null) other = Thread { OfflineCopies(shelf).save(LORIENT, newer) }.apply { start() }.also { t -> t.join(300) }
          }
      }
    OfflineCopies(shelf).save(LORIENT, RawRead(pointAt(server), null, null, null, fetchedAtUtc = server))
    val repo =
      VigieRepository.forTest(baseUrl = "https://api.test", clock = { nowUtc * 1000 }, copies = OfflineCopies(slow), io = UnconfinedTestDispatcher(testScheduler)) { url, _ ->
        if ("/v1/point" in url) throw IOException("timeout") else warningsAt(nowUtc, "RED")
      }
    repo.failure(spots = emptyList())
    requireNotNull(other).join()
    assertEquals(server + 300, OfflineCopies(shelf).read(LORIENT)?.fetchedAtUtc)
    assertTrue(name in shelf.files)
  }

  @Test
  fun `the warnings of a point never reach the copy of another`() = runTest {
    val repo = repository()
    warnings = { warningsAt(nowUtc, "YELLOW") }
    repo.load(LORIENT, emptyList())
    val before = copies.read(LORIENT)
    point = { throw IOException("timeout") }
    warnings = { warningsAt(nowUtc, "RED") }
    repo.failure(Place("Ici", 47.75, -3.32, here = true), emptyList())
    assertEquals(before, copies.read(LORIENT))
  }

  @Test
  fun `nothing read, or warnings that cannot be read, change nothing`() = runTest {
    val repo = repository()
    warnings = { warningsAt(nowUtc, "YELLOW") }
    repo.load(LORIENT, SPOTS)
    val before = copies.read(LORIENT)
    nowUtc += 300
    point = { throw IOException("timeout") }
    for (bad in listOf<suspend () -> String>({ throw IOException("timeout") }, { "{" }, { "<html>" }, { "{}" })) {
      warnings = bad
      assertTrue(repo.failure() is IOException)
      assertEquals(emptyList<Vigilances>(), told)
      assertEquals(before, copies.read(LORIENT))
    }
  }

  @Test
  fun `a read given up is given up, its warnings too`() = runTest {
    val repo = repository()
    warnings = { warningsAt(nowUtc, "YELLOW") }
    repo.load(LORIENT, SPOTS)
    val before = copies.read(LORIENT)
    warnings = { warningsAt(nowUtc, "RED") }
    // Given up while the weather is awaited, then while the warnings are, the weather having failed.
    for (late in listOf(true, false)) {
      point = { if (late) CompletableDeferred<String>().await() else throw IOException("refused") }
      if (!late) warnings = { CompletableDeferred<String>().await() }
      var ended: Exception? = null
      val job = launch { ended = repo.failure() }
      advanceUntilIdle()
      job.cancel()
      advanceUntilIdle()
      assertTrue(job.isCancelled)
      assertTrue("$ended", ended is kotlinx.coroutines.CancellationException)
      // Those read while the weather was awaited were told and kept at once: they are not lost with it.
      assertEquals(if (late) listOf(listOf("RED")) else emptyList(), told.map(::levels))
      assertEquals(before?.copy(vigilances = warningsAt(nowUtc, if (late) "RED" else "YELLOW"), vigilancesFetchedAtUtc = nowUtc.takeIf { late }), copies.read(LORIENT))
      told.clear()
      before?.let { copies.save(LORIENT, it) }
    }
  }

  // ------------------------------------------------------------------------- the weather is read, the warnings fail

  @Test
  fun `warnings that could not be read again stay as the last known, with the time of their own read`() = runTest {
    val repo = repository()
    for (spots in listOf(SPOTS, emptyList())) for (bad in listOf<suspend () -> String>({ throw ApiException(503) }, { throw IOException("timeout") }, { "{" }, { "{}" })) {
      copies.forget(LORIENT) // back in time: another phone
      nowUtc = server
      warnings = { warningsAt(nowUtc, "RED") }
      repo.load(LORIENT, spots)
      val read = nowUtc
      warnings = bad
      // Once, then again five minutes later: the time stays that of the read that brought them.
      repeat(2) {
        nowUtc += 300
        val seen = mutableListOf<Snapshot>()
        seen += repo.loadProgressive(LORIENT, spots) { core -> seen += core }
        seen += requireNotNull(repo.saved(LORIENT, spots))
        for (snap in seen) {
          assertEquals(listOf(nowUtc, nowUtc), listOf(snap.point.serverUtc, snap.fetchedAtUtc))
          val v = requireNotNull(snap.vigilances)
          assertEquals(listOf("RED"), levels(v))
          assertEquals(listOf<Any?>(true, read, read), listOf(v.kept, v.serverUtc, v.fetchedAtUtc))
        }
      }
      // Read again, they are of now, and nothing is left of the read before.
      warnings = { warningsAt(nowUtc) }
      val back = requireNotNull(repo.load(LORIENT, spots).vigilances)
      assertEquals(listOf<Any?>(false, null, emptyList<Vigilance>()), listOf(back.kept, back.fetchedAtUtc, back.items))
      assertNull(copies.read(LORIENT)?.vigilancesFetchedAtUtc)
    }
  }

  @Test
  fun `no warning known of before does not tell that there is none now`() = runTest {
    val repo = repository()
    repo.load(LORIENT, SPOTS)
    nowUtc += 60
    warnings = { throw ApiException(503) }
    val v = requireNotNull(repo.load(LORIENT, SPOTS).vigilances)
    assertEquals(listOf(true, false), listOf(v.unavailable, v.riversRead))
  }

  @Test
  fun `warnings that fail at a new point are not read, whatever is known of another`() = runTest {
    val repo = repository()
    warnings = { warningsAt(nowUtc, "RED") }
    repo.load(LORIENT, emptyList())
    warnings = { throw ApiException(503) }
    assertNull(repo.load(Place("Ici", 47.75, -3.32, here = true), emptyList()).vigilances)
  }

  // ------------------------------------------------------------------------------------------------- the copies

  @Test
  fun `a copy of the version before reads as it did, and it reads the new ones`() = runTest {
    val shelf = Memory()
    val old = OfflineCopies(shelf)
    val name = OfflineCopies.nameOf(LORIENT)
    shelf.write(name, """{"version":1,"point":"{}","overview":null,"favourite":null,"vigilances":"{}","fetched_at":$server}""")
    assertEquals(RawRead("{}", null, null, "{}", fetchedAtUtc = server), old.read(LORIENT))
    // Nothing new is written while both are read together; else one more key, the time of the weather staying where it was.
    old.save(LORIENT, RawRead("{}", null, null, "{}", fetchedAtUtc = server))
    assertFalse("vigilances_fetched_at" in shelf.files.getValue(name))
    val both = RawRead("{}", null, null, "{}", fetchedAtUtc = server, vigilancesFetchedAtUtc = server + 300)
    old.save(LORIENT, both)
    assertTrue(""""version":1""" in shelf.files.getValue(name))
    assertTrue(""""fetched_at":$server""" in shelf.files.getValue(name))
    assertEquals(both, old.read(LORIENT))
  }

  @Test
  fun `warnings kept without a weather are no copy for the version before`() = runTest {
    val shelf = Memory()
    OfflineCopies(shelf).update(LORIENT) { (it ?: RawRead(null, null, null, null)).copy(vigilances = "{}", vigilancesFetchedAtUtc = server) }
    // It reads « point » as a text, and takes a file without it for no copy.
    assertTrue(""""point":null""" in shelf.files.getValue(OfflineCopies.nameOf(LORIENT)))
  }

  @Test
  fun `warnings kept from a copy without the time of its read are still those of before`() = runTest {
    val repo = repository()
    copies.save(LORIENT, RawRead(pointAt(server - 600), null, null, warningsAt(server - 600, "RED")))
    warnings = { throw IOException("timeout") }
    val v = repo.load(LORIENT, emptyList()).vigilances
    assertNotNull(v)
    assertEquals(listOf<Any>(true, server - 600), listOf(v!!.kept, v.serverUtc))
  }

  private companion object {
    val LORIENT = Place("Lorient", 47.75, -3.37)
    val SPOTS = listOf("plouharnel-la-grande-plage", "le-pouldu-plage-du-kerou")
  }
}
