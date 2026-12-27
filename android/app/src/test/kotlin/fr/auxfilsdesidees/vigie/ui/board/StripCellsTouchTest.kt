package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a touch on a strip opens: the columns in sight, the hour and the day of each. */
class StripCellsTouchTest {
  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val even = StripCells.even(72, 50f, { "$it" }) {}

  @Test
  fun `only the columns in sight, and one on each side`() {
    assertEquals(0..6, even.seen(0f, 300f))
    assertEquals(9..17, even.seen(510f, 300f))
    assertEquals(65..71, even.seen(72 * 50f - 300, 300f))
    assertEquals(IntRange.EMPTY, StripCells.even(0, 50f, { "" }) {}.seen(0f, 300f))
  }

  @Test
  fun `the first hour of the drawn sky is twice as wide`() {
    val sky = StripCells(10, { if (it == 0) 0f else 100f + 50f * (it - 1) }, { if (it == 0) 100f else 50f }, { "" }) {}
    assertEquals(0..2, sky.seen(0f, 150f))
    assertEquals(0..3, sky.seen(99f, 100f))
    assertEquals(0..3, sky.seen(100f, 100f))
    assertEquals(1..5, sky.seen(160f, 100f))
  }

  @Test
  fun `an hour opens its own day at the place, even past midnight`() {
    val p = VigieParser.point(fixture("point_hourly.json")).copy(utcOffsetS = 32_400) // Tokyo
    val late = 1795356000L // 22/11/2026 at 23 h in Tokyo
    val opened = mutableListOf<Pair<Long, Long?>>()
    val cells = hourCells(p, listOf(late, late + 3600), { 50f * it }, { 50f }, { d, h -> opened += d to h })!!
    cells.open(0)
    cells.open(1)
    assertEquals(listOf<Pair<Long, Long?>>(20_779L to late, 20_780L to late + 3600), opened)
    assertTrue(cells.label(1).startsWith("Lundi · 0"))
  }

  @Test
  fun `a day opens without an hour of its own`() {
    val p = VigieParser.point(fixture("point_paris_temp_hourly.json"))
    val opened = mutableListOf<Pair<Long, Long?>>()
    val cells = dayCells(p, p.days.map { it.date }, 72f, { d, h -> opened += d to h })!!
    assertEquals(14, cells.count)
    cells.open(1)
    assertEquals(listOf<Pair<Long, Long?>>(20_799L to null), opened)
    assertTrue(cells.label(1).startsWith("Samedi 12"))
  }

  @Test
  fun `with a bar of time a touch chooses the hour, and a second one opens its day`() {
    val p = VigieParser.point(fixture("point_hourly.json"))
    val now = 1795356000L
    val starts = listOf(now, now + 3600, now + 7200)
    val moment = HomeMoment()
    val opened = mutableListOf<Pair<Long, Long?>>()
    val link = StripLink.hours(moment, now, starts, { 50f * it }, { 50f })
    val cells = hourCells(p, starts, { 50f * it }, { 50f }, { d, h -> opened += d to h }, link)!!
    assertTrue(cells.picks(2))
    cells.open(2)
    assertEquals(starts[2], moment.at(now))
    assertTrue(opened.isEmpty())
    assertTrue(!cells.picks(2))
    cells.open(2)
    assertEquals(listOf<Pair<Long, Long?>>(HomeBoard.localDay(starts[2], p.utcOffsetS) to starts[2]), opened)
  }
}
