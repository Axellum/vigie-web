package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.CoastAlert
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.SpotHours
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.data.Vigilances
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The warnings of the head: they come from what was read, not from the blocks of the Accueil, the beach followed included. */
class HeadWarningsTest {
  private val now = 1_795_373_156L // 22/11/2026 19 h 45 56 in Paris
  private val hour = 3600L
  private val nb = '\u00a0'

  @After fun french() = LangRes.french()

  private fun point(alertLevel: String? = "GREEN", coverage: String? = "complete") =
    PointNow(
      serverUtc = now,
      utcOffsetS = 3600,
      provider = "Météo-France",
      alertLevel = alertLevel,
      tempC = 14.0,
      feelsLikeC = 12.0,
      windKmh = 20.0,
      gustKmh = 35.0,
      windDeg = 270.0,
      rain1hMm = 0.0,
      weatherCode = 1,
      days = emptyList(),
      hazardsCoverage = coverage,
      hazardsSourcesOk = 9,
      hazardsSourcesTotal = 9,
    )

  private fun warning(level: String?, phenomenon: String, onset: Long?, end: Long?) =
    Vigilance("w-$level-$phenomenon", "meteofrance", "Météo-France", level, phenomenon, null, null, false, null, onset, end, null, null, null, null, null, null)

  private fun place(vararg w: Vigilance) = Vigilances(covered = true, unavailable = false, items = w.toList(), disclaimer = null, serverUtc = now)

  private fun beach(vararg a: CoastAlert, known: Boolean = true, generatedUtc: Long = now) =
    SpotHours("biarritz-plage-des-corsaires", "Plage des Corsaires", emptyMap(), emptyList(), known, a.toList(), generatedUtc)

  private fun head(vigilances: Vigilances?, favourite: SpotHours? = null, point: PointNow = point(), stale: Boolean = false, at: Long = now) =
    HeadWarnings.of(Snapshot(Place("Dax", 43.71, -1.05), point, emptyList(), false, favourite, vigilances), at, stale)

  @Test
  fun `an orange warning of the place is said, and nothing when none is in force`() {
    val orange = head(place(warning("ORANGE", "wind", now - hour, now + hour)))
    assertEquals("ORANGE", orange.place?.view?.level)
    assertNull(orange.beach)
    for (none in listOf(head(place()), head(place(), beach()))) {
      assertEquals(listOf(null, null, null), listOf(none.place, none.beach, none.hazards))
      assertEquals(Vigil.Status.None, none.official.status)
      assertFalse(none.beachMark)
    }
  }

  @Test
  fun `the coastal warning of a beach followed far from the place is said, with the name of the beach`() {
    val said = head(place(), beach(CoastAlert("ORANGE", now - hour, now + 5 * hour, "meteofrance")))
    assertNull(said.place)
    val b = requireNotNull(said.beach)
    assertEquals("ORANGE", b.view.level)
    assertEquals(listOf("Vagues, submersion$nb: Plage des Corsaires"), b.view.labels)
    // The picture of the Accueil says the beach on a line of its own, or not at all where it shows that one.
    val followed = beach(CoastAlert("ORANGE", now - hour, now + 5 * hour, "meteofrance"))
    assertEquals(listOf("Vagues, submersion"), Vigil.unnamed(b, followed).view.labels)
    assertEquals(b.view.labels, Vigil.unnamed(b, null).view.labels)
    assertEquals("jusqu'à demain 0${nb}h${nb}45", Vigil.moment(b.view, now, 3600))
    assertEquals("Météo-France", Vigil.issuers(Vigil.credited(b)))
    LangRes.english()
    val en = requireNotNull(head(place(), beach(CoastAlert("ORANGE", now - hour, now + 5 * hour))).beach)
    assertEquals(listOf("Waves and flooding: Plage des Corsaires"), en.view.labels)
  }

  @Test
  fun `the same warning over the place and over its beach is said once`() {
    val coast = CoastAlert("ORANGE", now - hour, now + 5 * hour)
    assertNull(head(place(warning("ORANGE", "coastal", now - hour, now + 5 * hour)), beach(coast)).beach)
    // Not named by the banner of the place, weaker there, or over other hours there: the beach has its own.
    assertNotNull(head(place(warning("RED", "wind", now - hour, now + hour), warning("ORANGE", "coastal", now - hour, now + 5 * hour)), beach(coast)).beach)
    assertNotNull(head(place(warning("YELLOW", "coastal", now - hour, now + 5 * hour)), beach(coast)).beach)
    assertNotNull(head(place(warning("ORANGE", "coastal", now + 2 * hour, now + 5 * hour)), beach(coast)).beach)
    assertNotNull(head(place(warning("ORANGE", "coastal", now - hour, now + hour)), beach(coast)).beach)
    // Read for the place, but not for the beach followed: that of the place stays.
    assertNotNull(head(place(warning("ORANGE", "coastal", now - hour, now + 5 * hour)), beach(known = false)).place)
  }

  @Test
  fun `the place and its beach under several warnings, each of the beach is said by one banner or the other`() {
    val inForce = CoastAlert("YELLOW", now - hour, now + 5 * hour)
    val tomorrow = CoastAlert("ORANGE", now + 10 * hour, now + 20 * hour)
    val orange = warning("ORANGE", "coastal", now + 10 * hour, now + 20 * hour)
    // The banner of the place says the orange of tomorrow alone: the yellow in force over the beach is not lost.
    val b = requireNotNull(head(place(orange), beach(inForce, tomorrow)).beach)
    assertEquals(listOf("ORANGE", "YELLOW"), b.view.live.map { it.level })
    assertEquals(1, b.view.more)
    assertNull(head(place(warning("ORANGE", "coastal", now - hour, now + 20 * hour)), beach(inForce, tomorrow)).beach)
    // Without an end over the beach, one that ends over the place does not say it; without an end there either, it does.
    assertNotNull(head(place(warning("ORANGE", "coastal", null, now + hour)), beach(CoastAlert("ORANGE", null, null))).beach)
    assertNull(head(place(warning("ORANGE", "coastal", null, null)), beach(CoastAlert("ORANGE", null, null))).beach)
  }

  @Test
  fun `the warning of a beach just read is not the last known when those of the place are`() {
    val coast = beach(CoastAlert("ORANGE", now - hour, now + 5 * hour))
    val snap = Snapshot(Place("Dax", 43.71, -1.05), point(), emptyList(), false, coast, place(warning("YELLOW", "wind", now - hour, now + hour)).copy(serverUtc = now - 600, fetchedAtUtc = now - 600).lastKnown(), now)
    fun said(state: HomeState.Ready) = HeadWarnings.of(state, now).let { listOf(it.official.status, it.beach?.status) }
    assertEquals(listOf(Vigil.Status.LastKnownWarnings, Vigil.Status.Warnings), said(HomeState.Ready(snap)))
    // The beach is read with the weather: once that failed, it is of before.
    assertEquals(listOf(Vigil.Status.LastKnownWarnings, Vigil.Status.LastKnownWarnings), said(HomeState.Ready(snap, error = "timeout")))
    val fresh = snap.copy(vigilances = snap.vigilances?.copy(kept = false, unavailable = false, serverUtc = now, fetchedAtUtc = now))
    assertEquals(listOf(Vigil.Status.Warnings, Vigil.Status.LastKnownWarnings), said(HomeState.Ready(fresh, error = "timeout", warningsRead = true)))
  }

  @Test
  fun `the mark of the head is that of the strongest warning found, never a green check beside the one of the beach`() {
    val orange = beach(CoastAlert("ORANGE", now - hour, now + 5 * hour))
    assertTrue(head(place(), orange).beachMark)
    assertTrue(head(null, orange).beachMark)
    assertTrue(head(place(warning("YELLOW", "wind", now - hour, now + hour)), orange).beachMark)
    assertFalse(head(place(warning("ORANGE", "wind", now - hour, now + hour)), orange).beachMark)
    assertFalse(head(place(warning("RED", "wind", now - hour, now + hour)), orange).beachMark)
    assertFalse(head(place(), beach()).beachMark)
  }

  @Test
  fun `a warning found over the beach is said even when a source was not read`() {
    val b = requireNotNull(head(null, beach(CoastAlert("ORANGE", now - hour, now + hour), known = false)).beach)
    assertEquals("ORANGE", b.view.level)
    assertEquals(Vigil.Status.Warnings, b.status)
    assertNull(head(null, beach(known = false)).beach)
  }

  @Test
  fun `a coastal warning past its end or green is no banner`() {
    assertNull(head(place(), beach(CoastAlert("ORANGE", now - 5 * hour, now))).beach)
    assertNull(head(place(), beach(CoastAlert("GREEN", null, null))).beach)
    assertNull(head(place()).beach)
  }

  @Test
  fun `the beach's warning of an old read is the last one known, also when only the read of the beach is old`() {
    val coast = CoastAlert("ORANGE", now - hour, now + 24 * hour)
    assertEquals(Vigil.Status.LastKnownWarnings, head(place(), beach(coast), stale = true).beach?.status)
    assertEquals(Vigil.Status.LastKnownWarnings, head(place(), beach(coast, generatedUtc = now - Words.OLD_READ_S)).beach?.status)
    assertEquals(Vigil.Status.Warnings, head(place(), beach(coast)).beach?.status)
    assertEquals(Vigil.Status.Warnings, head(place(), beach(coast, generatedUtc = 0L)).beach?.status)
  }

  @Test
  fun `the three are said together, and what could not be read is said too`() {
    val all = head(place(warning("ORANGE", "wind", null, null)), beach(CoastAlert("RED", null, null)), point("ORANGE"))
    assertEquals(listOf("ORANGE", "RED"), listOf(all.place?.view?.level, all.beach?.view?.level))
    assertNotNull(all.hazards)
    val unread = head(null, point = point(null, "unavailable"))
    assertEquals(Vigil.Status.Unread, unread.place?.status)
    assertNotNull(unread.hazards)
  }

  @Test
  fun `the warning of the beach keeps its own age when those of the place alone were read again`() {
    val coast = beach(CoastAlert("ORANGE", now - hour, now + 24 * hour))
    val snap = Snapshot(Place("Dax", 43.71, -1.05), point(), emptyList(), false, coast, place(warning("RED", "wind", now - hour, now + hour)))
    val said = HeadWarnings.of(snap, now, stale = false, beachStale = true)
    assertEquals(listOf(Vigil.Status.Warnings, Vigil.Status.LastKnownWarnings), listOf(said.official.status, said.beach?.status))
  }
}
