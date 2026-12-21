package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The « now » of the « Heures » tab is the phone's clock, as the Accueil's: a copy read hours ago starts at the hour it is,
 * under « Maint. », never at the hour of its read; and never before the read when the phone's clock is behind it.
 */
class FriseNowTest {
  // A copy read in Chamonix (UTC+1) on 22/11/2026 at 14:18 local; its hour starts at 14 h local.
  private val read = 1795353506L
  private val off = 3600
  private val readHour = 1795352400L
  private val coverEnd = readHour + 72 * 3600

  private fun firstColumn(wallNowUtc: Long, serverUtc: Long = read, end: Long = coverEnd): Pair<Long, Long> {
    val now = Frise.nowUtc(wallNowUtc, serverUtc)
    return Frise.dayStarts(now, off, end)[0] to now
  }

  @Test
  fun `a copy of five hours ago starts at the phone's hour, under the cursor's « Maint. »`() {
    val phone = 1795371600L // 19:20 local, the phone's clock
    val (first, now) = firstColumn(phone)
    assertEquals(readHour + 5 * 3600, first)
    assertEquals("19\u00a0h", Words.hour(first, off))
    // The first column is the cursor's « Maint. », and the reading under it says « maintenant ».
    assertEquals(0L, Frise.hoursFromNow(first, now))
    assertEquals("maintenant", Words.fromNow(Frise.hoursFromNow(first, now)))
    // The hour of the read is behind: three hours on, the reading says « dans 3 h » from the phone's hour.
    assertEquals("dans 3\u00a0h", Words.fromNow(Frise.hoursFromNow(first + 3 * 3600, now)))
  }

  @Test
  fun `a copy of twenty minutes ago starts at the same hour as before`() {
    val readAt = readHour + 5 * 60 // 14:05 local
    val phone = readHour + 25 * 60 // 14:25 local
    assertEquals(readHour, firstColumn(phone, readAt).first)
  }

  @Test
  fun `a phone whose clock is behind the copy opens no column before the read`() {
    val phone = readHour - 30 * 60 // 13:30 local, while the copy was read at 14:18
    val (first, now) = firstColumn(phone)
    assertEquals(readHour, first)
    assertEquals(0L, Frise.hoursFromNow(first, now))
  }

  @Test
  fun `without the time of the read the phone's clock is the frise's now`() {
    val phone = 1795371600L
    assertEquals(phone, Frise.nowUtc(phone, 0L))
  }

  @Test
  fun `on the day the clocks change the first column is the phone's hour, written with the answer's one offset`() {
    // 28/03/2027: at 2 h the clocks go to 3 h (UTC+1 → UTC+2). A copy read at 0:40 (UTC+1) gives one offset, 3600; the
    // phone says 3:10 (UTC+2), 1:10 UTC. The column is the right instant, 1:00 UTC; its label, written with the answer's
    // offset, says 2 h where the phone says 3 h: a known limit of one offset per answer, not corrected here.
    val readAt = 1806190800L
    val phone = 1806196200L
    val now = Frise.nowUtc(phone, readAt)
    val first = Frise.dayStarts(now, off, readAt + 72 * 3600)[0]
    assertEquals(1806195600L, first)
    assertEquals("2\u00a0h", Words.hour(first, off))
    assertEquals(0L, Frise.hoursFromNow(first, now))
  }

  @Test
  fun `a phone beyond the last hour served shows its hour with nothing invented`() {
    val p = VigieParser.point(fixture("point_hourly.json"))
    val end = Frise.coverEnd(p, null)
    val phone = end + 2 * 3600 + 10 * 60
    val now = Frise.nowUtc(phone, p.serverUtc)
    val starts = Frise.dayStarts(now, p.utcOffsetS, end)
    // Today only, from the phone's hour: no other day is covered whole.
    assertEquals(listOf(end + 2 * 3600), starts)
    val hours = Frise.window(starts[0], p, null)
    assertEquals(Frise.HOURS, hours.size)
    // No hour of the window was served: every column is left without weather nor verdict (masked), none is made up.
    assertTrue(hours.all { it.weather == null && it.verdicts.values.all { v -> v == null } })
  }

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()
}
