package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.MoonPass
import fr.auxfilsdesidees.vigie.data.PointNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The arcs of the sun and the moon of the drawn sky are their real heights, as the Home Assistant card's (vigie-api #297 and #299,
 * `tests_ha/test_card_sun_height.py` and `test_card_moon_height.py`). The reference heights are astronomy-engine's, with the
 * standard refraction, at Lorient (47.7483 N, 3.37 W).
 */
class SkyHeightTest {
  private val lat = 47.7483
  private val lon = -3.37
  private val scale = 65.69 // the highest the sun goes at Lorient over the year, 90 - 47.7483 + 23.44

  private fun lorient(passes: List<MoonPass> = emptyList()) =
    PointNow(1_796_947_200L + 12 * 3600, 3600, null, null, 5.0, 3.0, 20.0, 40.0, 270.0, 0.0, 3, emptyList(), lat = lat, lon = lon, moonPasses = passes)

  private fun model() = SkyModel.of(lorient(), emptyMap(), 1_796_947_200L, 1_796_947_200L + 24 * 3600)!!

  /** The highest height of the sun on the UTC day that starts at [day], degrees, read every 5 minutes. */
  private fun peak(day: Long): Double = (0 until 288).maxOf { HomeBoard.sunElevation(lat, lon, day + it * 300L) }

  @Test
  fun `the scale is the highest the sun goes in the year, at most 90 degrees`() {
    assertEquals(scale, model().ref, 0.01)
    val tropic = SkyModel.of(lorient().copy(lat = 20.0), emptyMap(), 1_796_947_200L, 1_796_947_200L + 3600)!!
    assertEquals(90.0, tropic.ref, 1e-9) // 90 - 20 + 23.44 is over 90
    val south = SkyModel.of(lorient().copy(lat = -47.7483), emptyMap(), 1_796_947_200L, 1_796_947_200L + 3600)!!
    assertEquals(scale, south.ref, 0.01)
  }

  @Test
  fun `the sun reaches the heights of the card's reference days`() {
    // 11 and 12 December, 21 December (the lowest day of the year), 21 June (the highest).
    assertEquals(19.28, peak(1_796_947_200L), 0.3)
    assertEquals(19.20, peak(1_797_033_600L), 0.3)
    assertEquals(18.86, peak(1_797_811_200L), 0.3)
    assertEquals(65.70, peak(1_782_000_000L), 0.3)
  }

  @Test
  fun `the arc of a December day is 29 percent of its band, the one of the highest day all of it`() {
    val m = model()
    assertEquals(19.2 / scale, (0 until 288).maxOf { m.height(1_797_033_600L + it * 300.0) }, 0.01)
    assertEquals(0.0, m.height(1_797_033_600L + 0.0), 0.0) // midnight: under the horizon
    // The two days of reference, from the local midnight (1 h ahead of UTC in December, 2 h in June, the offset the answer gives):
    // the highest day of the year reaches the top of the band, the lowest is about the arc of a day of December.
    val (high, low) = m.references
    assertEquals(97, high.size)
    assertEquals(1.0, high.max(), 0.01)
    assertEquals(18.86 / scale, low.max(), 0.01)
    assertEquals(0.0, high[0], 0.0)
  }

  @Test
  fun `the references swap south of the equator`() {
    val south = SkyModel.of(lorient().copy(lat = -47.7483), emptyMap(), 1_796_947_200L, 1_796_947_200L + 3600)!!
    val (high, low) = south.references
    assertTrue(high.max() > low.max()) // the highest day is December's there
    assertEquals(1.0, high.max(), 0.01)
  }

  // (rise, transit, set, height at the transit), then the height at 10, 25, 50, 75 and 90 % of the way from the rise to the set.
  private val shares = doubleArrayOf(0.1, 0.25, 0.5, 0.75, 0.9)

  private fun heights(rise: Long, top: Long, set: Long, alt: Double): List<Double> {
    val arc = moonArcs(listOf(MoonPass(rise, top, set, 0.5, true, 90.0, alt))).single()
    return shares.map { moonHeight(scale, arc, rise + (set - rise) * it) * scale }
  }

  @Test
  fun `the moon's height between its rise and its transit is its own within a degree`() {
    val dec11 = heights(1_796_983_728L, 1_796_998_122L, 1_797_012_825L, 16.2)
    listOf(5.0, 11.6, 16.2, 11.6, 5.0).forEachIndexed { i, want -> assertEquals("dec 11 #$i", want, dec11[i], 1.0) }
    val jun30 = heights(1_782_765_071L, 1_782_778_739L, 1_782_792_595L, 14.2)
    listOf(4.4, 10.2, 14.2, 10.2, 4.4).forEachIndexed { i, want -> assertEquals("jun 30 #$i", want, jun30[i], 1.0) }
  }

  @Test
  fun `a moon higher than the sun's highest day is not flattened`() {
    // A full moon of December goes to 69.3 degrees at Lorient, the sun's highest day to 65.7: the arc goes on over the band's top.
    val dec24 = heights(1_798_039_610L, 1_798_070_974L, 1_798_102_014L, 69.3)
    assertEquals(69.3, dec24.max(), 0.1)
    listOf(12.9, 37.2, 69.3, 37.8, 13.3).forEachIndexed { i, want -> assertEquals("dec 24 #$i", want, dec24[i], 1.0) }
  }

  @Test
  fun `a pass without its height keeps the old picture, four fifths of the band`() {
    val arc = moonArcs(listOf(MoonPass(0, 6 * 3600L, 12 * 3600L, 0.5, true, 90.0))).single()
    assertNull(arc.alt)
    assertEquals(0.8, moonHeight(scale, arc, 6 * 3600.0), 1e-9)
    assertEquals(0.0, moonHeight(scale, arc, -1.0), 0.0)
    assertEquals(0.0, moonHeight(scale, arc, 12 * 3600.0), 0.0)
  }

  @Test
  fun `the disc sits on the top of its arc at every height`() {
    val spec = SkyPaintSpec(model(), 1_797_033_600L, 50.0 / 3600, 0f, 600f, 22f, 100f, SkyRows.HOURS, 120f, 62f, 140f, emptyList(), emptyList(), emptyList(), 0f, 0f, fr.auxfilsdesidees.vigie.data.SkyRain.Veil, null, emptyList(), degrees = true)
    for (alt in listOf(14.4, 40.0, 58.0, 69.3)) {
      val pass = moonArcs(listOf(MoonPass(1_797_033_600L, 1_797_033_600L + 6 * 3600, 1_797_033_600L + 12 * 3600, 1.0, true, 90.0, alt))).single()
      // Its centre is where the arc reaches its height, from a low moon to one above the sun's highest day (a tenth over the band).
      assertEquals("at $alt", 120f - (alt / scale * 62).toFloat(), spec.moonDiscY(pass), 0.5f)
    }
  }
}
