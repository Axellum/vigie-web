package fr.auxfilsdesidees.vigie.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What an answer of the warnings keeps of the one before, source by source. */
class KeptWarningsTest {
  private val now = 1_795_373_156L

  private fun line(source: String, status: String, ageS: Long? = null, country: String = "FR", id: String? = null) =
    """{"source":"$source","source_id":${id?.let { "\"$it\"" }},"country":"$country","status":"$status","fetched_age_s":$ageS}"""

  private fun warning(id: String, source: String, country: String? = "FR", ends: Long? = now + 3600, expires: Long? = null, more: String = "") =
    """{"id":"$id","source":"$source","country":${country?.let { "\"$it\"" }},"level":"RED","phenomenon":"wind","ends_utc":$ends,"expires_utc":$expires$more}"""

  private fun answer(lines: List<String>, vararg warnings: String, utc: Long = now) =
    """{"server_utc":$utc,"countries":["FR"],"coverage":[${lines.joinToString(",")}],"vigilances":[${warnings.joinToString(",")}]}"""

  /** The ids kept, with their time. */
  private suspend fun kept(answer: String, before: String): Map<String, Long?> =
    VigieParser.vigilances(KeptWarnings.joined(answer) { before }).items.filter { it.keptUtc != null }.associate { it.id to it.keptUtc }

  @Test
  fun `an answer whose sources all answered is left as it came, and nothing else is asked for`() = runTest {
    for (lines in listOf(emptyList(), listOf(line("meteofrance", "ok", 30), line("vigicrues", "stale", 40_000)))) {
      val text = answer(lines, warning("a", "meteofrance"))
      assertSame(text, KeptWarnings.joined(text) { error("not needed") })
    }
    // Silent, but nothing is known, or nothing that can be read.
    val silent = answer(listOf(line("vigicrues", "unavailable")))
    for (known in listOf(null, "", "{", "[]", "{}")) assertSame(silent, KeptWarnings.joined(silent) { known })
  }

  @Test
  fun `an answer without the time of the server is not one`() = runTest {
    for (bad in listOf("{}", "[]", "{", "", """{"server_utc":0}""", """{"server_utc":null,"vigilances":[]}"""))
      assertTrue(bad, runCatching { KeptWarnings.joined(bad) { null } }.isFailure)
    // Given up while the copy is read, it is given up.
    val err = runCatching { KeptWarnings.joined(answer(listOf(line("vigicrues", "unavailable")))) { throw CancellationException("left") } }.exceptionOrNull()
    assertTrue(err is CancellationException)
  }

  @Test
  fun `the warnings of a silent source are kept with their time, those of the others are over`() = runTest {
    val before = answer(listOf(line("meteofrance", "ok", 30), line("vigicrues", "ok", 30)), warning("mf", "meteofrance"), warning("river", "vigicrues", ends = null), warning("again", "vigicrues"), utc = now - 600)
    val both = listOf(line("meteofrance", "ok", 30), line("vigicrues", "unavailable"))
    assertEquals(mapOf<String, Long?>("river" to now - 600, "again" to now - 600), kept(answer(both), before))
    // Listed all the same, it is of now. The words of the issuer and what the app does not know go along.
    assertEquals(mapOf<String, Long?>("river" to now - 600), kept(answer(both, warning("again", "vigicrues")), before))
    val text = KeptWarnings.joined(answer(both)) { before.replace(""""id":"river"""", """"id":"river","attribution":"Source: Vigicrues","unheard_of":[1]""") }
    assertEquals("Source: Vigicrues", VigieParser.vigilances(text).items.first { it.id == "river" }.attribution)
    assertTrue(""""unheard_of":[1]""" in text)
    // Kept again later, the time stays that of the read that brought it; answered at last, nothing is left of it.
    val later = answer(both, utc = now + 300)
    assertEquals(mapOf<String, Long?>("river" to now - 600, "again" to now - 600), kept(later, KeptWarnings.joined(answer(both)) { before }))
    assertEquals(emptyMap<String, Long?>(), kept(answer(listOf(line("meteofrance", "ok", 30), line("vigicrues", "ok", 30))), text))
  }

  @Test
  fun `a warning that is over is not kept`() = runTest {
    val silent = answer(listOf(line("meteofrance", "unavailable")))
    val before = answer(emptyList(), warning("ended", "meteofrance", ends = now), warning("expired", "meteofrance", ends = null, expires = now - 1), warning("on", "meteofrance", ends = now + 1, expires = now - 1), utc = now - 600)
    assertEquals(setOf("on"), kept(silent, before).keys)
  }

  @Test
  fun `the time of a warning kept from a list that was old already is that of the list`() = runTest {
    val before = answer(listOf(line("vigicrues", "stale", 7200)), warning("river", "vigicrues"), utc = now - 600)
    assertEquals(mapOf<String, Long?>("river" to now - 600 - 7200), kept(answer(listOf(line("vigicrues", "unavailable", 8000))), before))
  }

  @Test
  fun `a part that could not be read does not lift what it does not list`() = runTest {
    // `stale` without an age: the source answered, but a part of its answer could not be read (vigie-api, `VigilanceCoverage`).
    val before = answer(emptyList(), warning("mf", "meteofrance"), utc = now - 600)
    assertEquals(setOf("mf"), kept(answer(listOf(line("meteofrance", "stale"), line("meteoalarm", "unavailable"))), before).keys)
    assertEquals(emptySet<String>(), kept(answer(listOf(line("meteofrance", "stale"), line("meteoalarm", "ok", 30))), before).keys)
  }

  @Test
  fun `one source answers for another only where the API makes it stand in`() = runTest {
    val mf = answer(emptyList(), warning("mf", "meteofrance"), utc = now - 600)
    val alarm = answer(emptyList(), warning("alarm", "meteoalarm"), utc = now - 600)
    // MeteoAlarm stands in for Météo-France, recent enough; and Météo-France back, MeteoAlarm is not asked any more.
    for (status in listOf(line("meteoalarm", "ok", 30), line("meteoalarm", "stale", 3 * 3600)))
      assertEquals(emptySet<String>(), kept(answer(listOf(line("meteofrance", "unavailable"), status, line("vigicrues", "unavailable"))), mf).keys)
    assertEquals(setOf("mf"), kept(answer(listOf(line("meteofrance", "unavailable"), line("meteoalarm", "stale", 5 * 3600))), mf).keys)
    assertEquals(emptySet<String>(), kept(answer(listOf(line("meteofrance", "ok", 30), line("vigicrues", "unavailable"))), alarm).keys)
    assertEquals(setOf("alarm"), kept(answer(listOf(line("meteofrance", "unavailable"), line("meteoalarm", "unavailable"))), alarm).keys)
    // Not asked any more, the rivers are not said for ever.
    val river = answer(emptyList(), warning("river", "vigicrues", ends = null), utc = now - 600)
    assertEquals(emptySet<String>(), kept(answer(listOf(line("meteofrance", "unavailable"))), river).keys)
  }

  @Test
  fun `each service of the exchange answers for itself, and each country for its own`() = runTest {
    val before = answer(emptyList(), warning("swic:xx-a:1", "swic", "XX"), warning("swic:xx-b:1", "swic", "XX"), warning("de", "dwd", "DE"), utc = now - 600)
    val lines = listOf(line("swic", "unavailable", country = "XX", id = "xx-a"), line("swic", "ok", 30, "XX", "xx-b"), line("meteofrance", "unavailable"), line("dwd", "ok", 30, "DE"))
    assertEquals(setOf("swic:xx-a:1"), kept(answer(lines), before).keys)
  }
}
