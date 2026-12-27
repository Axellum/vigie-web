package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.TempHourly
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.TimedTemperature
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.board.DayCurve.Hour
import fr.auxfilsdesidees.vigie.ui.board.DayCurve.Span
import fr.auxfilsdesidees.vigie.ui.board.DayCurve.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one curve of the days: the rules of the Meridien screen (its ADR-0036), run without Android. The synthetic series are made
 * for the case they name; `point_paris_temp_hourly.json` is a trimmed real answer of the public API (Paris centre, 2026-12-11),
 * whose tops and bottoms were also worked out by an independent script (the zigzag written again in Python) from the same file.
 */
class DayCurveTest {
  private val h = 3600L
  private val t0 = 1_796_940_000L // an arbitrary hour start

  private fun hours(vararg dix: Int) = dix.mapIndexed { i, v -> Hour(t0 + i * h, v) }

  private fun series(vararg c: Double?) = TempHourly(t0, 60, c.toList())

  // ------------------------------------------------------------------------------------------------------------ hours

  @Test
  fun `the known hours start with the hour under way and leave out the unknown ones`() {
    val s = series(1.0, 2.0, null, 4.0, 5.0, 6.0)
    // 1 h 30 after the start: the hour of index 1 is the one under way.
    val out = DayCurve.knownHours(s, t0 + h + 1800, t0 + 5 * h)
    assertEquals(listOf(Hour(t0 + h, 20), Hour(t0 + 3 * h, 40), Hour(t0 + 4 * h, 50)), out)
  }

  @Test
  fun `a series that is not by the hour gives none`() {
    assertTrue(DayCurve.knownHours(TempHourly(t0, 180, listOf(1.0, 2.0)), t0, t0 + 10 * h).isEmpty())
  }

  @Test
  fun `the hours are linked up to a gap of more than 3 unknown hours`() {
    val base = t0
    // 3 unknown hours in a row (a step of 4 h): linked. 4 unknown hours (5 h): the curve stops before it.
    val ok = listOf(Hour(base, 10), Hour(base + 4 * h, 20), Hour(base + 5 * h, 30))
    assertEquals(3, DayCurve.linkedCount(ok, base))
    val gap = listOf(Hour(base, 10), Hour(base + h, 20), Hour(base + 6 * h, 30), Hour(base + 7 * h, 40))
    assertEquals(2, DayCurve.linkedCount(gap, base))
  }

  @Test
  fun `no curve when the series starts more than 3 hours after now, or has fewer than two hours`() {
    val late = listOf(Hour(t0 + 4 * h, 10), Hour(t0 + 5 * h, 20))
    assertEquals(0, DayCurve.linkedCount(late, t0))
    assertEquals(2, DayCurve.linkedCount(listOf(Hour(t0 + 3 * h, 10), Hour(t0 + 4 * h, 20)), t0))
    assertEquals(0, DayCurve.linkedCount(listOf(Hour(t0, 10)), t0))
    assertEquals(0, DayCurve.linkedCount(emptyList(), t0))
    // A gap right after the first hour leaves it alone: no curve.
    assertEquals(0, DayCurve.linkedCount(listOf(Hour(t0, 10), Hour(t0 + 5 * h, 20)), t0))
  }

  @Test
  fun `a column is crossed when its end is within 3 unknown hours of the last hour`() {
    val day = 24 * h
    val starts = longArrayOf(t0, t0 + day, t0 + 2 * day, t0 + 3 * day)
    fun last(at: Long) = listOf(Hour(t0, 0), Hour(at, 0))
    assertEquals(3, DayCurve.crossedColumns(last(t0 + 3 * day - h), 2, starts))
    assertEquals(3, DayCurve.crossedColumns(last(t0 + 3 * day - 4 * h), 2, starts)) // 3 hours missing at the end
    assertEquals(2, DayCurve.crossedColumns(last(t0 + 3 * day - 5 * h), 2, starts)) // 4 missing: the third is not crossed
    assertEquals(0, DayCurve.crossedColumns(last(t0 + h), 2, starts))
    assertEquals(0, DayCurve.crossedColumns(last(t0 + 3 * day), 1, starts)) // fewer than two linked hours
  }

  // ------------------------------------------------------------------------------------------------------------ turns

  @Test
  fun `tops and bottoms keep only what the curve then leaves by 1,5 degrees`() {
    // Up to 12.0 (index 3), down to 8.0 (index 5), up again to 11.0 at the end, which nothing confirms.
    val v = hours(100, 105, 110, 120, 100, 80, 90, 110)
    assertEquals(listOf(Turn(3, true), Turn(5, false)), DayCurve.turns(v))
  }

  @Test
  fun `a swing under the threshold is not a turn, and the threshold itself is`() {
    assertEquals(emptyList<Turn>(), DayCurve.turns(hours(100, 114, 100, 114, 100)))
    // 14 then back 15 is a turn at exactly 1.5 (tenths: 102 - 87 = 15, no floating point to lose).
    assertEquals(listOf(Turn(1, true)), DayCurve.turns(hours(80, 102, 87)))
  }

  @Test
  fun `the first point and the last extreme are never turns, the first reached wins a tie`() {
    // Falling from the first point: the first is not a top. Then a bottom at 5.0 reached twice: the first one.
    assertEquals(listOf(Turn(2, false)), DayCurve.turns(hours(100, 80, 50, 60, 50, 70)))
    // A top of two equal hours: the first.
    assertEquals(listOf(Turn(2, true)), DayCurve.turns(hours(50, 80, 120, 120, 90)))
    assertEquals(emptyList<Turn>(), DayCurve.turns(hours(50, 60, 70, 80)))
    assertEquals(emptyList<Turn>(), DayCurve.turns(hours(50)))
  }

  // ----------------------------------------------------------------------------------------------------------- nights

  @Test
  fun `a night is before sunrise and after sunset`() {
    assertEquals(listOf(Span(0, 30), Span(70, 100)), DayCurve.nightsOf(0, 100, 30, 70, 20.0))
  }

  @Test
  fun `a polar night covers the day, a polar day has none`() {
    assertEquals(listOf(Span(0, 100)), DayCurve.nightsOf(0, 100, null, null, -12.0))
    assertEquals(emptyList<Span>(), DayCurve.nightsOf(0, 100, null, null, 3.0))
  }

  @Test
  fun `a day with only a sunrise or only a sunset, or a sunset before the sunrise`() {
    assertEquals(listOf(Span(0, 30)), DayCurve.nightsOf(0, 100, 30, null, 5.0))
    assertEquals(listOf(Span(70, 100)), DayCurve.nightsOf(0, 100, null, 70, 5.0))
    assertEquals(listOf(Span(20, 60)), DayCurve.nightsOf(0, 100, 60, 20, 30.0))
  }

  // ------------------------------------------------------------------------------------------------------- positions

  @Test
  fun `an hour is placed in the column of its day, by its share of the day's length`() {
    val day = 24 * h
    val starts = longArrayOf(0, day, day + 23 * h) // the second day has 23 hours (the clocks go forward)
    assertEquals(0.0, DayCurve.position(-5, starts, 2), 0.0)
    assertEquals(0.5, DayCurve.position(12 * h, starts, 2), 1e-9)
    assertEquals(1.0, DayCurve.position(day, starts, 2), 1e-9)
    assertEquals(1.5, DayCurve.position(day + 23 * h / 2, starts, 2), 1e-9)
    assertEquals(2.0, DayCurve.position(day + 23 * h, starts, 2), 0.0)
    assertEquals(2.0, DayCurve.position(day + 40 * h, starts, 2), 0.0)
  }

  // ------------------------------------------------------------------------------------------------------------ labels

  @Test
  fun `a label is brought back into the strip, and one that would overlap an earlier is dropped`() {
    val boxes =
      listOf(
        DayCurve.Box(-4f, 10f, 20f, 18f), // sticks out on the left
        DayCurve.Box(10f, 12f, 20f, 18f), // over the first, once it is brought back: dropped
        DayCurve.Box(40f, 12f, 20f, 18f), // clear
        DayCurve.Box(95f, 12f, 20f, 18f), // sticks out on the right
        DayCurve.Box(90f, 40f, 20f, 18f), // under the last: not overlapping (another height)
      )
    val out = DayCurve.placeLabels(boxes, 0f, 100f)
    assertEquals(DayCurve.Box(0f, 10f, 20f, 18f), out[0])
    assertNull(out[1])
    assertEquals(DayCurve.Box(40f, 12f, 20f, 18f), out[2])
    assertEquals(DayCurve.Box(80f, 12f, 20f, 18f), out[3])
    assertEquals(DayCurve.Box(80f, 40f, 20f, 18f), out[4])
  }

  // ------------------------------------------------------------------------------------------------ the real answer

  private fun paris() = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_paris_temp_hourly.json")) { "missing fixture" }.readText())

  @Test
  fun `the real answer of Paris gives one curve over the 14 days, with the tops and bottoms of the independent script`() {
    val p = paris()
    val now = p.serverUtc
    val days = HomeBoard.days(p, now, 14)
    assertEquals(14, days.size)
    val s = DayCurve.prepare(p, days, now)
    assertNotNull(s)
    s!!
    assertEquals(14, s.curveColumns)
    assertEquals(328, s.hours.size) // the hour under way (07:00 UTC) to 23:00 of the 14th day
    assertEquals(1_796_972_400L, s.hours.first().t)
    assertEquals(
      listOf(
        Turn(23, false), Turn(44, true), Turn(68, false), Turn(80, true), Turn(97, false), Turn(103, true), Turn(131, false), Turn(132, true), Turn(155, false),
        Turn(173, true), Turn(191, false), Turn(197, true), Turn(213, false), Turn(221, true), Turn(233, false), Turn(250, true), Turn(286, false), Turn(300, true),
      ),
      s.turns,
    )
    // Today's extremes are those of its hours from the hour under way: the day's own highest was earlier or later, not here.
    val e = s.extremes(0)!!
    assertTrue(e.lo <= 10.2 && e.hi >= 10.2)
    // The sun at Paris on 2026-12-11: up about 8 h 40, down about 16 h 50 (local, UTC+1).
    val night = s.nights[0]
    assertEquals(2, night.size)
    assertEquals(s.starts[0], night[0].from)
    assertEquals(s.starts[1], night[1].to)
    val rise = (night[0].to - s.starts[0]) / 60 // minutes after local midnight
    val set = (night[1].from - s.starts[0]) / 60
    assertTrue("rise $rise", rise in 8 * 60 + 25..8 * 60 + 50)
    assertTrue("set $set", set in 16 * 60 + 40..17 * 60)
    // Each column: the extremes of the curve are those of its hours.
    for (j in 0 until 14) {
      val inside = s.hours.filter { it.t >= s.starts[j] && it.t < s.starts[j + 1] }
      assertEquals(inside.minOf { it.c }, s.extremes(j)!!.lo, 0.0)
      assertEquals(inside.maxOf { it.c }, s.extremes(j)!!.hi, 0.0)
    }
  }

  @Test
  fun `the low of each night and the high of each day the API tells take the place of the tops and bottoms`() {
    val p = paris()
    val now = p.serverUtc
    val zigzag = DayCurve.prepare(p, HomeBoard.days(p, now, 14), now)!!
    assertEquals(false, zigzag.byNight)
    // Made up on the real hours: the low at 6:00 and the high at 14:00 of each day but the first, whose night is over.
    val told =
      p.copy(
        days =
          p.days.mapIndexed { j, d ->
            val low = zigzag.starts[j] + 6 * 3600
            val high = zigzag.starts[j] + 14 * 3600
            d.copy(nightLow = if (j == 0) null else TimedTemperature(-3.0, low, true), dayHigh = TimedTemperature(21.0, high, j > 0))
          }
      )
    val columns = HomeBoard.days(told, now, 14)
    val s = DayCurve.prepare(told, columns, now)!!
    assertTrue(s.byNight)
    assertEquals(27, s.turns.size) // 14 days, 13 nights
    assertEquals(s.turns, s.turns.sortedBy { it.index })
    assertTrue(s.turns.zipWithNext().all { (a, b) -> a.peak != b.peak })
    for (t in s.turns) assertEquals(if (t.peak) 14L else 6L, (s.hours[t.index].t - s.starts[0]) % 86_400 / 3600)
    // A day on its own: today's daylight has begun, it keeps the high of its 24 hours.
    assertEquals(p.days[0].tmaxC!!, columns[0].tmax, 0.0)
    assertEquals(21.0 to -3.0, columns[1].tmax to columns[1].tmin)
  }

  private fun day(low: Long? = null, high: Long? = null) =
    Day(
      date = "2026-12-08",
      code = null,
      tminC = 1.0,
      tmaxC = 9.0,
      rainMm = null,
      nightLow = low?.let { TimedTemperature(0.0, it * 3600, true) },
      dayHigh = high?.let { TimedTemperature(0.0, it * 3600, true) },
    )

  /** The tops and bottoms told on a curve of a single day that starts at 0, by the hour. */
  private fun told(day: Day, now: Long, from: Int = 0, dix: (Int) -> Int): List<Pair<Int, Boolean>>? {
    val h = (from until 24).map { Hour(it * 3600L, dix(it)) }
    return DayCurve.told(h, listOf(day), longArrayOf(0, 86_400), now)?.map { (h[it.index].t / 3600).toInt() to it.peak }
  }

  @Test
  fun `the temperature of now is never written, nor what is left of a day under way`() {
    val dix = { h: Int -> if (h == 5) 10 else if (h == 14) 90 else 50 }
    assertEquals(listOf(5 to false, 14 to true), told(day(5, 14), -1, dix = dix))
    assertEquals(listOf(14 to true), told(day(5, 14), 5 * 3600L, 5, dix))
    assertEquals(listOf(14 to true), told(day(null, 14), 5 * 3600L, 5, dix))
    assertEquals(null, told(day(), -1, dix = dix))
  }

  @Test
  fun `a day to come left without a figure takes that of its own hours`() {
    val dix = { h: Int -> if (h == 5) 10 else if (h == 14) 90 else 50 }
    assertEquals(listOf(5 to false, 14 to true), told(day(null, 14), -1, dix = dix))
    assertEquals(listOf(5 to false, 14 to true), told(day(5, null), -1, dix = dix))
    // The low of 23:00 the evening before, on a curve that starts at midnight.
    assertEquals(listOf(5 to false, 14 to true), told(day(-1, 14), -7200, dix = dix))
  }

  @Test
  fun `the coldest hour of the night under way leaves its night without a low`() {
    // 23:10, warmer from then on: the first hour of the next day is not a low.
    val h = (0..30).map { Hour((it - 1) * 3600L, if (it == 0) 20 else 20 + 5 * it) }
    val turns = DayCurve.told(h, listOf(day(-1, 14)), longArrayOf(0, 86_400), -3000)!!
    assertEquals(listOf(true), turns.map { it.peak })
  }

  @Test
  fun `an hour that is both the low of the night and the high of the day is written once`() {
    assertEquals(listOf(9 to true), told(day(9, 9), -1) { 200 - 10 * it })
  }

  @Test
  fun `the drawn sky writes a low of 23h in the column of the evening`() {
    val starts = longArrayOf(0, 86_400, 172_800)
    val hours = (0 until 48).map { Hour(it * 3600L, if (it == 23) 10 else if (it == 14 || it == 38) 90 else 50) }
    val turns = listOf(Turn(14, true), Turn(23, false), Turn(38, true))
    val extremes = listOf(DayCurve.Extremes(1.0, 9.0), DayCurve.Extremes(5.0, 9.0))
    val s = DayCurve.Series(hours, starts, 2, extremes, listOf(emptyList(), emptyList()), turns, byNight = true)
    fun placed(first: Int, n: Int) =
      placeDailyOf(CurveFrame(s, first, n, 100f, { 100f - it.toFloat() * 5 }, 0f, 120f), 16f, 14f, 20f) { _, _ -> 20f }
    assertEquals(listOf(9.0 to true, 1.0 to false, 9.0 to true), placed(0, 2).map { it.value to it.peak })
    val low = placed(0, 2)[1].box
    assertTrue("inside its column", low.x >= 0f && low.x + low.w <= 100f)
    // A window that starts at the second day has no low: that night's was written the evening before.
    assertEquals(listOf(9.0 to true), placed(1, 1).map { it.value to it.peak })
  }

  @Test
  fun `the scale is the hours' extremes on the columns of the curve, the day's own on the others`() {
    val p = paris()
    val now = p.serverUtc
    val days = HomeBoard.days(p, now, 14)
    val s = DayCurve.prepare(p, days, now)!!
    val (lo, hi) = HomeBoard.dayScale(days, s)
    val allLo = (0 until 14).minOf { s.extremes(it)!!.lo }
    val allHi = (0 until 14).maxOf { s.extremes(it)!!.hi }
    assertEquals(Math.floor(allLo) - 1, lo, 0.0)
    assertEquals(Math.ceil(allHi) + 1, hi, 0.0)
    // A window that starts at the 8th column (a widget's second slice) reads its own columns.
    val tail = days.drop(7)
    val (lo2, hi2) = HomeBoard.dayScale(tail, s, 7)
    assertEquals(Math.floor((7 until 14).minOf { s.extremes(it)!!.lo }) - 1, lo2, 0.0)
    assertEquals(Math.ceil((7 until 14).maxOf { s.extremes(it)!!.hi }) + 1, hi2, 0.0)
    // Without a curve: as before.
    assertEquals(HomeBoard.dayScale(days), HomeBoard.dayScale(days, null))
  }

  @Test
  fun `an old answer without temp_hourly keeps the two curves`() {
    val p = paris().copy(tempHourly = null)
    assertNull(DayCurve.prepare(p, HomeBoard.days(p, p.serverUtc, 14), p.serverUtc))
  }

  @Test
  fun `a gap of more than 3 unknown hours stops the curve at the last column it crosses whole`() {
    val p = paris()
    val now = p.serverUtc
    val th = p.tempHourly!!
    // Hours 60 to 70 (three days after the start) unknown: the curve stops before the gap, on the column that ends before it.
    val cut = th.tempC.mapIndexed { i, v -> if (i in 60..70) null else v }
    val q = p.copy(tempHourly = th.copy(tempC = cut))
    val days = HomeBoard.days(q, now, 14)
    val s = DayCurve.prepare(q, days, now)!!
    // The last hour before the gap starts at 19:00 local of the 3rd day: columns 0 and 1 are crossed whole, not the 3rd.
    assertEquals(2, s.curveColumns)
    assertTrue(s.hours.all { it.t < s.starts[2] })
    assertNull(s.extremes(2))
    // The last hour of the curve is the last of the second column.
    assertEquals(s.starts[2] - h, s.hours.last().t)
  }

  @Test
  fun `a series that starts more than 3 hours after now gives no curve`() {
    val p = paris()
    val th = p.tempHourly!!
    val q = p.copy(tempHourly = th.copy(startUtc = th.startUtc + 5 * h))
    assertNull(DayCurve.prepare(q, HomeBoard.days(q, q.serverUtc, 14), q.serverUtc))
  }

  @Test
  fun `a list that starts tomorrow reads the series from its first midnight`() {
    // Today is left out (a widget after the box of now): the curve starts at the first column's midnight, not at now.
    val p = paris()
    val now = p.serverUtc
    val days = HomeBoard.days(p, now, 14).drop(1)
    val s = DayCurve.prepare(p, days, now)!!
    assertEquals(13, s.curveColumns)
    assertEquals(s.starts[0], s.hours.first().t) // starts at the first column's midnight
  }
}
