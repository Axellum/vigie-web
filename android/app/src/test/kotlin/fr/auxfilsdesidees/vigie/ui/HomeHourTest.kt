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
}
