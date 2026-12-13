package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The strips of the Accueil in the card's styles of 2026-12-12: how many hours and days in view, the tiles' layout. */
class HomeStylesTest {
  private val midnight = 1_795_737_600L // 27/11/2026 at 0 h UTC
  private val now = midnight + 11 * 3600 + 20 * 60
  private val hour = midnight + 11 * 3600

  private fun point(n: Int) =
    PointNow(now, 3600, "Météo-France (AROME, ARPEGE)", null, 12.0, 10.0, 20.0, 40.0, 270.0, 0.0, 3, emptyList(),
      (-1 until n - 1).map { HourWeather(hour + it * 3600L, 12.0, 0.0, 20.0, 30.0, 270.0, 3, true) }, null, lat = 44.84, lon = -0.58)

  @Test
  fun `the hours are one a column, 6 in view on a phone, 5 to 18 as the width allows`() {
    val p = point(73)
    val phone = HomeBoard.homeHours(p, now, 355f)!!
    assertEquals(1, phone.step)
    assertEquals(72, phone.slots.size)
    assertEquals(6, phone.shown)
    assertEquals(5, HomeBoard.homeHours(p, now, 200f)!!.shown)
    assertEquals(17, HomeBoard.homeHours(p, now, 900f)!!.shown)
    assertEquals(18, HomeBoard.homeHours(p, now, 1400f)!!.shown)
    // Fewer hours than room: all of them in view.
    assertEquals(4, HomeBoard.homeHours(point(5), now, 900f)!!.shown)
    assertNull(HomeBoard.homeHours(point(4), now, 355f))
  }

  @Test
  fun `the days are 4 in view on a phone, 4 to 9 as the width allows`() {
    assertEquals(4, HomeBoard.dayCols(355f))
    assertEquals(4, HomeBoard.dayCols(200f))
    assertEquals(6, HomeBoard.dayCols(440f))
    assertEquals(9, HomeBoard.dayCols(900f))
  }

  @Test
  fun `the items of a tile share the room left evenly around them`() {
    assertEquals(listOf(10f, 30f), evenly(listOf(10f, 10f), 0f, 50f))
    // No room left: one after the other from the top.
    assertEquals(listOf(5f, 25f), evenly(listOf(20f, 40f), 5f, 50f))
  }
}
