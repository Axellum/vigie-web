package fr.auxfilsdesidees.vigie.ui.map

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The colours of the tides are told apart and their lines and words read, on both base maps, as the site's `tideFieldPalette.test.ts`. */
class TidePaletteTest {
  private fun parts(argb: Int) = listOf(argb shr 16 and 0xFF, argb shr 8 and 0xFF, argb and 0xFF)

  private fun light(argb: Int): Double {
    val (r, g, b) = parts(argb).map { val x = it / 255.0; if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
  }

  private fun contrast(a: Int, b: Int) = (max(light(a), light(b)) + 0.05) / (min(light(a), light(b)) + 0.05)

  private fun over(fg: Int, alpha: Float, bg: Int): Int =
    parts(fg).zip(parts(bg)).fold(0xFF) { out, (f, b) -> (out shl 8) or (f * alpha + b * (1 - alpha)).roundToInt() }

  private val themes = mapOf("dark" to TidePalette.DARK, "light" to TidePalette.LIGHT)

  @Test
  fun `a line and a word hold 3 and 4,5 to 1 on their casing, over every colour of the sea`() {
    for ((name, c) in themes) {
      for (ground in c.nowRamp.toList() + c.untilRamp.toList() + c.still) {
        val casing = over(c.casing, TidePalette.CASING_OPACITY, ground)
        for (line in listOf(c.crest, c.hour)) assertTrue(name, contrast(line, casing) >= 3)
      }
      assertTrue(name, contrast(c.word, c.casing) >= 4.5)
      assertTrue(name, contrast(c.pivot, c.casing) >= 3)
    }
  }

  @Test
  fun `low and high water both stand off the middle of the tide, and off each other by hue`() {
    for ((name, c) in themes) {
      fun at(u: Float) = c.now.first { it.at == u }.argb
      assertTrue(name, contrast(at(0f), at(0.5f)) >= 2)
      assertTrue(name, contrast(at(1f), at(0.5f)) >= 3)
      // Sand has more red than blue, water more blue than red.
      parts(at(0f)).let { (r, _, b) -> assertTrue(name, r > b + 60) }
      parts(at(1f)).let { (r, _, b) -> assertTrue(name, b > r + 60) }
    }
  }

  @Test
  fun `the scales of one hue go one way only`() {
    for ((name, c) in themes) {
      // From the ground of the map to the strongest colour: lighter and lighter on the dark plan, darker on the light one.
      val way = if (name == "dark") 1 else -1
      val until = c.until.map { way * light(it.argb) }
      assertEquals(name, until.sortedDescending(), until)
      val range = c.range.map { way * light(it) }
      assertEquals(name, range.sorted(), range)
    }
  }

  @Test
  fun `gives a colour to every step of the range, and draws the key with the colours of the map`() {
    for (c in themes.values) {
      assertEquals(TidePalette.RANGE_STEPS_M.size + 1, c.range.size)
      assertEquals(c.now.first().argb, c.nowRamp.first())
      assertEquals(c.now.last().argb, c.nowRamp.last())
      assertEquals(c.until.first().argb, c.untilRamp.first())
    }
    assertEquals(listOf(0, 0, 1, 3, 6, 7, 7), listOf(0f, 0.99f, 1f, 5f, 11.9f, 12f, 16f).map(TidePalette::rangeStep))
    assertEquals(TidePalette.LIGHT, TidePalette.of(light = true))
  }
}
