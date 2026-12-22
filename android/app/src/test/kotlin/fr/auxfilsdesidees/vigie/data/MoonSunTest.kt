package fr.auxfilsdesidees.vigie.data

import java.time.Instant
import kotlin.math.abs
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Moon and the Sun against published times and distances, as the site's `moonSun.test.ts`. */
class MoonSunTest {
  private fun at(iso: String) = MoonSun.at(Instant.parse(iso).epochSecond)

  /** How far two angles are, in degrees. */
  private fun apart(a: Double, b: Double) = abs(a - b).let { min(it % 360, 360 - it % 360) }

  // The Moon gains about half a degree an hour on the Sun: 0.1 degree is 12 minutes.
  @Test
  fun `puts the phases at their published times`() {
    // The example of Meeus, chapter 49: new moon of February 1977, 03:37:42 in the time of the ephemerides, 48 s ahead of UTC.
    assertTrue(apart(at("1977-02-18T03:36:54Z").elongation, 0.0) < 0.1)
    // Total eclipses, at their greatest: of the Sun on 12 August 2026, of the Moon on 3 March 2026.
    assertTrue(apart(at("2026-08-12T17:46:00Z").elongation, 0.0) < 0.6)
    assertTrue(apart(at("2026-03-03T11:34:00Z").elongation, 180.0) < 0.6)
  }

  @Test
  fun `gives the distance of the Moon`() {
    // The example of Meeus, chapter 47: 12 April 1992, 0 h in the time of the ephemerides, 368 409.7 km.
    assertEquals(368_409.7, at("1992-04-11T23:59:01Z").moonKm, 40.0)
  }

  @Test
  fun `names the phases`() {
    assertEquals(
      listOf(
        MoonPhase.New,
        MoonPhase.New,
        MoonPhase.WaxingCrescent,
        MoonPhase.FirstQuarter,
        MoonPhase.WaxingGibbous,
        MoonPhase.Full,
        MoonPhase.WaningGibbous,
        MoonPhase.LastQuarter,
        MoonPhase.WaningCrescent,
      ),
      listOf(0, 356, 45, 90, 135, 180, 225, 270, 315).map { MoonSun.phase(it.toDouble()) },
    )
  }

  @Test
  fun `lights the right side as the Moon grows, half of it at the quarters, all of it when full`() {
    assertTrue(MoonSun.lit(90.0).right)
    assertEquals(0.0, MoonSun.lit(90.0).bulge, 1e-9)
    assertFalse(MoonSun.lit(270.0).right)
    assertEquals(0.0, MoonSun.lit(270.0).bulge, 1e-9)
    assertEquals(1.0, MoonSun.lit(180.0).bulge, 1e-9)
    // A crescent: the other edge cuts into the lit half.
    assertTrue(MoonSun.lit(45.0).bulge < 0)
    assertTrue(MoonSun.lit(135.0).bulge > 0)
  }

  @Test
  fun `says when they pull in line`() {
    assertEquals(1.0, MoonSun.inLine(0.0), 1e-9)
    assertEquals(1.0, MoonSun.inLine(180.0), 1e-9)
    assertEquals(0.0, MoonSun.inLine(90.0), 1e-9)
  }
}
