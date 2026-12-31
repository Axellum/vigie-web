package fr.auxfilsdesidees.vigie.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words over the columns of a frise and the pill of the hour chosen: none is ever under another, at any hour of the evening. */
class HourTagsTest {
  private val off = 3600
  private val monday0 = 1795388400L // 23/11/2026 at 0 h in Paris

  // The room of the names and the width: the block of the Accueil and the page Heures on a phone 360 dp wide, and a tablet.
  private val frames = listOf(92f to 304f, 62f to 336f, 92f to 600f)

  /** The 24 hours from [start] o'clock on Sunday. */
  private fun hours(start: Int) = List(Frise.HOURS) { FriseHour(monday0 + (start - 24 + it) * 3600L, null, false, emptyMap()) }

  // At least as wide as they are written on a phone: « Maint. » 36 dp, « 13 h » 23 dp, « Lun » 20 dp but « Sam » 24.
  private fun wide(word: String, font: Float) = (if (word.length == 3 && word[0].isUpperCase()) 25f else 6f * word.length) * font

  /** The words over the block of the Accueil on a phone 360 dp wide, the mark on the hour [cursor]. */
  private fun tags(start: Int, cursor: Int, font: Float = 1f, labels: Float = 92f, width: Float = 304f): Pair<ClosedFloatingPointRange<Float>, List<HourTag>> {
    val hours = hours(start)
    val g = FriseGeometry(hours, 1f, width, labels = labels)
    val word = if (cursor == 0) "Maint." else Words.hour(hours[cursor].timeUtc, off)
    val xc = g.xC(cursor)
    val pill = g.pillAt(xc, wide(word, font) + 16f)
    return pill to g.hourTags(hours, off, xc, pill) { wide(it, font) }
  }

  @Test
  fun `the total of the rain leaves its end of the row to the lowest temperature`() {
    for ((labels, width) in frames) {
      val g = FriseGeometry(hours(8), 1f, width, labels = labels)
      val end = g.gx + g.gw
      for (i in 0 until Frise.HOURS) {
        // « 31 mm » 42 dp, « −7° » 20 dp, and the room it takes beside the cursor's line.
        val at = g.totalEnd(42f, g.xC(i), 20f)
        val low = g.xC(i) - 20f - g.clear to g.xC(i) + 20f + g.clear
        assertTrue("the lowest at hour $i", at <= low.first || at - 42f >= low.second)
        assertTrue("hour $i, out of the row", at <= end && at - 42f >= g.gx)
      }
      assertEquals(end, g.totalEnd(42f, g.xC(2), 20f), 0f)
    }
  }

  @Test
  fun `in the evening the name of the next day stands just after the pill of now`() {
    for (start in 21..23) {
      val (pill, tags) = tags(start, 0)
      assertEquals("$start h", HourTag(pill.endInclusive + 4f, "Lun", true), tags.single { it.day })
    }
    // Early enough, it stands where its first hour begins.
    val (_, noon) = tags(12, 0)
    assertEquals(92f + 200f / 24 * 12 + 2f, noon.single { it.day }.x, 0.01f)
  }

  @Test
  fun `the name of a day goes once the hour chosen is in it, under the pill`() {
    assertTrue(tags(21, 3).second.none { it.day })
    assertEquals("Lun", tags(12, 11).second.single { it.day }.word)
    assertTrue(tags(12, 12).second.none { it.day })
    // Far enough in the day, it is back over its first hour.
    assertEquals("Lun", tags(12, 20).second.single { it.day }.word)
  }

  @Test
  fun `from now on, the name of the next day is always there, and the first hours after it`() {
    for (font in listOf(1f, 1.3f)) for ((labels, width) in frames) for (start in 1..23) {
      assertEquals("font $font, width $width, from $start h", "Lun", tags(start, 0, font, labels, width).second.single { it.day }.word)
    }
    // Midnight in the last column: the name stands against the edge.
    assertEquals(304f - 25f, tags(1, 0).second.single { it.day }.x, 0.01f)
    // Moved after the pill, it takes the place of no hour it does not touch.
    assertEquals(listOf("6\u00a0h", "10\u00a0h", "14\u00a0h", "18\u00a0h"), tags(22, 0).second.filterNot { it.day }.map { it.word })
  }

  @Test
  fun `no word is under the pill, over another one nor out of the frise`() {
    for (font in listOf(1f, 1.3f)) for ((labels, width) in frames) for (start in 0..23) for (cursor in 0 until Frise.HOURS) {
      val (pill, tags) = tags(start, cursor, font, labels, width)
      val at = "font $font, width $width, from $start h, mark on $cursor"
      val spans =
        tags.map { t -> wide(t.word, font).let { w -> if (t.day) t.x..(t.x + w) else (t.x - w / 2)..(t.x + w / 2) } } + listOf(pill)
      val sorted = spans.sortedBy { it.start }
      sorted.zipWithNext { a, b -> assertTrue("$at: $a over $b", a.endInclusive <= b.start) }
      assertTrue(at, sorted.last().endInclusive <= width)
    }
  }
}
