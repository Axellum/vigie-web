package fr.auxfilsdesidees.vigie.ui

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Test

/** The hour chosen on an Accueil, kept for a short while only. */
class HomeHourTest {
  private var clock = 1_000_000L

  private fun back(h: HomeHour, afterMs: Long): Pair<Long?, Long?> {
    val saver = HomeHour.saver { clock }
    val kept = with(saver) { SaverScope { true }.save(h) }!!
    clock += afterMs
    return saver.restore(kept)!!.let { it.day to it.hourUtc }
  }

  @Test
  fun `an hour chosen comes back with the page, and is now again once the page has been away for a while`() {
    val h = HomeHour(20_000L, 1_798_365_600L)
    assertEquals(20_000L to 1_798_365_600L, back(h, 60_000))
    assertEquals(null to null, back(h, HomeHour.KEPT_MS))
    // A clock set back does not keep it for ever.
    assertEquals(null to null, back(h, -60_000))
    // A day without an hour, then nothing chosen.
    assertEquals(20_000L to null, back(HomeHour(20_000L), 0))
    assertEquals(null to null, back(HomeHour(), 0))
  }

  @Test
  fun `the time counts from when its place was left, not from when its page goes`() {
    fun left() = HomeHour(20_000L, 1_798_365_600L).apply { leave(clock) }
    val h = left()
    // Its page stayed made beside that of another place, nine minutes, then went with the app.
    clock += 9 * 60_000L
    assertEquals(20_000L to 1_798_365_600L, back(h, 30_000))
    assertEquals(null to null, back(left().also { clock += 9 * 60_000L }, 2 * 60_000))
  }

  @Test
  fun `a page made again beside the one on show still knows when its place was left`() {
    val saver = HomeHour.saver { clock }
    fun again(h: HomeHour) = saver.restore(with(saver) { SaverScope { true }.save(h) }!!)!!
    val first = HomeHour(20_000L, 1_798_365_600L).apply { leave(clock) }
    // The app left and back a minute later: made again, twice, and never shown meanwhile.
    clock += 60_000
    val then = again(again(first))
    assertEquals(20_000L, then.day)
    clock += 30 * 60_000L
    then.comeBack(clock)
    assertEquals(null, then.day)
  }

  @Test
  fun `back on show it is kept for a while, then now again, and one never left stays`() {
    val h = HomeHour(20_000L, 1_798_365_600L)
    h.comeBack(clock)
    assertEquals(20_000L, h.day)
    h.leave(clock)
    h.comeBack(clock + HomeHour.KEPT_MS - 1)
    assertEquals(20_000L, h.day)
    h.leave(clock)
    h.comeBack(clock + HomeHour.KEPT_MS)
    assertEquals(null, h.day)
    assertEquals(null, h.hourUtc)
  }
}
