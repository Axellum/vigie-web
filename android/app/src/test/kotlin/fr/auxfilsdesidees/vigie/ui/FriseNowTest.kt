package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The « now » of the « Heures » tab ([Frise.now]) is the phone's clock, as the Accueil's: a copy read hours ago starts at
 * the hour it is, under « Maint. », never at the hour of its read; never before the read when the phone's clock is behind
 * it; and the frise is worked out again when the hour turns. The sky icon at its head ([Frise.isDay]) falls back on the sun
 * when no hour is served.
 */
class FriseNowTest {
  // A copy read in Chamonix (UTC+1) on 22/11/2026 at 14:18 local; its hour starts at 14 h local.
  private val read = 1795353506L
  private val off = 3600
  private val readHour = 1795352400L
  private val coverEnd = readHour + 72 * 3600
  private val base = VigieParser.point(fixture("point_hourly.json"))

  /** A copy of Chamonix read at [serverUtc], with no hour served. */
  private fun point(serverUtc: Long = read, offsetS: Int = off): PointNow =
    base.copy(serverUtc = serverUtc, utcOffsetS = offsetS, hours = emptyList(), lat = 45.92, lon = 6.87)

  /** The first column of today's frise, when the phone's clock says [wallNowUtc]. */
  private fun firstColumn(wallNowUtc: Long, p: PointNow = point(), end: Long = coverEnd): Long =
    Frise.dayStarts(Frise.now(wallNowUtc, p).utc, p.utcOffsetS, end)[0]

  /** The first hour of the frise when the phone's clock says [wallNowUtc], with what [p] serves for it. */
  private fun firstHour(wallNowUtc: Long, p: PointNow): FriseHour = Frise.window(firstColumn(wallNowUtc, p), p, null).first()

  @Test
  fun `a copy of five hours ago starts at the phone's hour, under the cursor's now`() {
    val phone = 1795371600L // 19:20 local, the phone's clock
    val first = firstColumn(phone)
    assertEquals(readHour + 5 * 3600, first)
    assertEquals("19\u00a0h", Words.hour(first, off))
  }

  @Test
  fun `a copy of twenty minutes ago starts at the same hour as before`() {
    val readAt = readHour + 5 * 60 // 14:05 local
    val phone = readHour + 25 * 60 // 14:25 local
    assertEquals(readHour, firstColumn(phone, point(readAt)))
  }

  @Test
  fun `a phone whose clock is behind the copy opens no column before the read`() {
    val phone = readHour - 30 * 60 // 13:30 local, while the copy was read at 14:18
    assertEquals(read, Frise.now(phone, point()).utc)
    assertEquals(readHour, firstColumn(phone))
  }

  @Test
  fun `the frise is worked out again when the hour turns, not within the hour`() {
    val p = point()
    val at = readHour + 5 * 3600 // 19:00 local
    assertEquals(Frise.now(at + 60, p).key, Frise.now(at + 3599, p).key)
    assertNotEquals(Frise.now(at + 3599, p).key, Frise.now(at + 3600, p).key)
  }

  @Test
  fun `the frise is worked out again at the place's midnight, even half past a round hour`() {
    // An offset with half hours (UTC+5:30): the place's midnight is at 18:30 UTC, within one hour of the frise.
    val p = point(offsetS = 19_800)
    val midnight = 1795372200L // 22/11/2026 18:30 UTC
    assertEquals(Frise.now(midnight - 60, p).key.first, Frise.now(midnight + 60, p).key.first)
    assertNotEquals(Frise.now(midnight - 60, p).key, Frise.now(midnight + 60, p).key)
  }

  @Test
  fun `on the day the clocks change the first column is the phone's hour, written with the answer's one offset`() {
    // 28/03/2027: at 2 h the clocks go to 3 h (UTC+1 → UTC+2). A copy read at 0:40 (UTC+1) gives one offset, 3600; the
    // phone says 3:10 (UTC+2), 1:10 UTC. The column is the right instant, 1:00 UTC; its label, written with the answer's
    // offset, says 2 h where the phone says 3 h: a known limit of one offset per answer, not corrected here.
    val readAt = 1806190800L
    val phone = 1806196200L
    val first = firstColumn(phone, point(readAt), end = readAt + 72 * 3600)
    assertEquals(1806195600L, first)
    assertEquals("2\u00a0h", Words.hour(first, off))
  }

  @Test
  fun `a phone beyond the last hour served shows its hour with nothing invented`() {
    val p = VigieParser.point(fixture("point_hourly.json"))
    val end = Frise.coverEnd(p, null)
    val phone = end + 2 * 3600 + 10 * 60
    val starts = Frise.dayStarts(Frise.now(phone, p).utc, p.utcOffsetS, end)
    // Today only, from the phone's hour: no other day is covered whole.
    assertEquals(listOf(end + 2 * 3600), starts)
    val hours = Frise.window(starts[0], p, null)
    assertEquals(Frise.HOURS, hours.size)
    // No hour of the window was served: every column is left without weather nor verdict (masked), none is made up.
    assertTrue(hours.all { it.weather == null && it.verdicts.values.all { v -> v == null } })
  }

  @Test
  fun `past the hours served the sky icon follows the sun, as the Accueil's`() {
    val p = point() // no hour served
    val night = 1795396800L // 23/11/2026 at 02:20 local
    val first = firstHour(night, p)
    assertNull(first.weather)
    assertFalse(Frise.isDay(first, p, null, night))
    val day = night + 12 * 3600 // 14:20 local
    assertTrue(Frise.isDay(firstHour(day, p), p, null, day))
    // Without the place's point, the sun cannot be worked out: day, as before.
    val nowhere = p.copy(lat = null, lon = null)
    assertTrue(Frise.isDay(firstHour(night, nowhere), nowhere, null, night))
  }

  @Test
  fun `an hour served says day or night before the sun does`() {
    val night = 1795396800L // 02:20 local: the sun is down
    val hour = Math.floorDiv(night, 3600L) * 3600L
    val served = point().copy(hours = listOf(HourWeather(hour, 2.0, 0.0, 5.0, 10.0, 180.0, 0, isDay = true)))
    assertTrue(Frise.isDay(firstHour(night, served), served, null, night))
  }

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()
}
