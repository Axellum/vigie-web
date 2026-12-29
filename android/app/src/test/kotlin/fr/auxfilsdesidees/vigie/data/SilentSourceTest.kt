package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.Vigil
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The API answers 200 when a source of the warnings gave it no answer (`unavailable`): its list then says nothing of the warnings of that
 * source, and those known of before are not lifted by it, whether the weather is read beside it or not.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SilentSourceTest {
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
  private var weather: suspend () -> String = { pointAt(nowUtc) }
  private var warnings: suspend () -> String = { answer() }

  private fun pointAt(utc: Long) = fixture("point_lorient.json").replace(Regex(""""server_utc"\s*:\s*\d+"""), """"server_utc":$utc""")

  private fun source(name: String, status: String, ageS: Long? = null) =
    """{"source":"$name","country":"FR","status":"$status","fetched_age_s":${ageS ?: if (status == "ok") 30 else null}}"""

  /** The rivers have no end; the wind ends ten hours after the first read. */
  private fun flood(level: String = "RED") =
    """{"id":"vigicrues:$level","source":"vigicrues","country":"FR","level":"$level","phenomenon":"flood","area":{"description":"Canche","localization":"line"},"distance_km":0.6,"texts":[]}"""

  private fun wind(level: String = "RED", source: String = "meteofrance") =
    """{"id":"$source:$level","source":"$source","country":"FR","level":"$level","phenomenon":"wind","onset_utc":${server - 3600},"ends_utc":${server + 36_000},"texts":[]}"""

  private fun answer(vararg items: String, national: String = "ok", rivers: String = "ok", more: String? = null) =
    listOfNotNull(source("meteofrance", national), more, source("vigicrues", rivers)).let { coverage ->
      """{"server_utc":$nowUtc,"countries":["FR"],"coverage":[${coverage.joinToString(",")}],"vigilances":[${items.joinToString(",")}]}"""
    }

  private fun TestScope.repository() =
    VigieRepository.forTest(baseUrl = "https://api.test", clock = { nowUtc * 1000 }, copies = copies, io = UnconfinedTestDispatcher(testScheduler)) { url, _ ->
      if ("/v1/point" in url) weather() else warnings()
    }

  /** What the page says after a read of the place: its snapshot, or the copy with the warnings told when the weather failed. */
  private suspend fun VigieRepository.read(): Snapshot {
    var told: Vigilances? = null
    return try {
      load(LORIENT, emptyList()) { told = it }.also { assertEquals(it, saved(LORIENT, emptyList())) }
    } catch (err: IOException) {
      requireNotNull(saved(LORIENT, emptyList())).also { assertEquals(it.vigilances, told) }
    }
  }

  private fun Snapshot.said(at: Long = nowUtc): Vigil.Report {
    val now = Vigil.nowUtc(this, at)
    return Vigil.report(vigilances, now, Vigil.isStale(this, now, false))
  }

  private fun Vigil.Report.words() = listOf(status, view.level, view.labels.joinToString().replace(SPACES, " "))

  private val down: suspend () -> String = { throw IOException("timeout") }

  /** The weather is read beside the warnings, or it fails: the same is said of them. */
  private suspend fun VigieRepository.bothWays(then: suspend VigieRepository.() -> Unit) {
    for (weatherToo in listOf(true, false)) {
      nowUtc = server
      weather = { pointAt(nowUtc) }
      warnings = { answer(flood(), wind()) }
      assertEquals(listOf(Vigil.Status.Warnings, "RED", "Crues : Canche, à 0,6 km, Vent"), read().said().words())
      nowUtc += 300
      if (!weatherToo) weather = down
      then()
    }
  }

  @Test
  fun `a red flood stays as the last known while Vigicrues alone is silent, and goes when it says so`() = runTest {
    repository().bothWays {
      warnings = { answer(rivers = "unavailable") }
      repeat(2) {
        nowUtc += 300
        val said = read().said()
        assertEquals(listOf(Vigil.Status.LastKnownWarnings, "RED", "Crues : Canche, à 0,6 km"), said.words())
        assertTrue(Vigil.rest(said) != Vigil.Status.None)
      }
      // Lifted by the source itself.
      nowUtc += 300
      warnings = { answer() }
      assertEquals(Vigil.Status.None, read().said().status)
      warnings = { answer(rivers = "unavailable") }
      assertEquals(Vigil.Status.None, read().said().status)
    }
  }

  @Test
  fun `a red warning stays as the last known while the national service is silent`() = runTest {
    repository().bothWays {
      warnings = { answer(national = "unavailable", more = source("meteoalarm", "unavailable")) }
      assertEquals(listOf(Vigil.Status.LastKnownWarnings, "RED", "Vent"), read().said().words())
      // It ends when it said it would, read again or not.
      assertEquals(emptyList<Vigilance>(), read().said(server + 36_000).view.live)
      nowUtc = server + 36_000
      assertEquals(emptyList<Vigilance>(), read().vigilances?.items)
    }
  }

  @Test
  fun `MeteoAlarm that stands in for the national service answers for it`() = runTest {
    repository().bothWays {
      warnings = { answer(national = "unavailable", more = source("meteoalarm", "ok")) }
      assertEquals(Vigil.Status.None, read().said().status)
    }
  }

  @Test
  fun `what the sources that answer say is fresh beside what is still known of the silent one`() = runTest {
    repository().bothWays {
      warnings = { answer(wind("ORANGE"), rivers = "unavailable") }
      val snap = read()
      assertEquals(listOf("RED", "ORANGE"), Vigil.live(snap.vigilances!!, nowUtc).map { it.level })
      assertEquals(listOf(Vigil.Status.LastKnownWarnings, "RED", 1), snap.said().let { listOf(it.status, it.view.level, it.view.more) })
      // As strong as it: the banner is of now, and counts the other one.
      warnings = { answer(wind(), rivers = "unavailable") }
      assertEquals(listOf<Any?>(Vigil.Status.Warnings, "RED", listOf("Vent"), 1), read().said().let { listOf(it.status, it.view.level, it.view.labels, it.view.more) })
    }
  }

  @Test
  fun `the last answer of a source, served again by the API, is taken as it is`() = runTest {
    repository().bothWays {
      for (served in listOf(source("vigicrues", "stale", 600), source("vigicrues", "stale", 5 * 3600))) {
        warnings = { answer().replace(source("vigicrues", "ok"), served) }
        assertEquals(Vigil.Status.None, read().said().status)
      }
    }
  }

  @Test
  fun `a warning read while the weather failed at the first opening is kept when the weather comes without the warnings`() = runTest {
    val repo = repository()
    weather = down
    warnings = { answer(flood()) }
    assertTrue(runCatching { repo.load(LORIENT, emptyList()) }.isFailure)
    nowUtc += 60
    weather = { pointAt(nowUtc) }
    warnings = down
    val snap = repo.read()
    assertEquals(nowUtc, snap.point.serverUtc)
    assertEquals(listOf(Vigil.Status.LastKnownWarnings, "RED"), snap.said().let { listOf(it.status, it.view.level) })
    assertEquals(server, snap.vigilances?.serverUtc)
  }

  @Test
  fun `each read has the time it was received at, though the phone slept before the other one ended`() = runTest {
    val repo = repository()
    repo.load(LORIENT, emptyList())
    // The warnings came, then the phone slept for 3 h 10 before the weather failed.
    nowUtc += 60
    val read = nowUtc
    val gate = CompletableDeferred<Unit>()
    weather = {
      gate.await()
      throw IOException("timeout")
    }
    warnings = { answer(wind()) }
    var told: Vigilances? = null
    launch { runCatching { repo.load(LORIENT, emptyList()) { told = it } } }
    advanceUntilIdle()
    nowUtc += SLEEP_S
    gate.complete(Unit)
    advanceUntilIdle()
    val snap = requireNotNull(repo.saved(LORIENT, emptyList()))
    assertEquals(listOf<Long?>(read, read), listOf(told?.fetchedAtUtc, snap.vigilances?.fetchedAtUtc))
    assertEquals(nowUtc, Vigil.nowUtc(snap, nowUtc))
    assertEquals(Vigil.Status.LastKnownWarnings, snap.said().status)

    // The other way round, the weather is as old as it is.
    val late = CompletableDeferred<Unit>()
    val asked = nowUtc
    weather = { pointAt(asked) }
    warnings = {
      late.await()
      answer(wind())
    }
    var got: Snapshot? = null
    launch { got = repo.load(LORIENT, emptyList()) }
    advanceUntilIdle()
    nowUtc += SLEEP_S
    late.complete(Unit)
    advanceUntilIdle()
    assertNotNull(got)
    assertEquals(listOf<Long?>(asked, nowUtc), listOf(got?.fetchedAtUtc, got?.vigilances?.fetchedAtUtc))
    assertEquals(Vigil.Status.Warnings, got?.said()?.status)
  }

  private companion object {
    val LORIENT = Place("Lorient", 47.75, -3.37)
    const val SLEEP_S = 3 * 3600L + 600
    val SPACES = Regex("[\u00a0\u202f]")
  }
}
