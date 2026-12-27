package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.TempHourly
import kotlin.math.roundToInt

/**
 * The ONE curve of the days (the days strip of the Accueil, the 7 days of a place, the widgets): instead of two curves of one
 * point per day (the highest and the lowest), one curve through the temperature of EACH hour (`temp_hourly` of the answer), on
 * which one reads when a day is coldest and warmest. Labels sit only on its tops and bottoms, at their hour; each night (from
 * sunset to sunrise at the place) is a dark band behind it. The rules are the ones of the Meridien screen (its ADR-0036, chosen
 * by the author on 2026-12-10), here with no Android in it so that unit tests cover them: what is decided here, the drawing
 * ([CurveFrame], [drawTemps]) only follows.
 *
 * The curve crosses the whole days its series gives the hours of, from the hour under way to the first gap of more than 3
 * unknown hours; the days after keep their highest and lowest as before. Without the series (an older answer, a copy on the
 * phone from before it) [prepare] gives null and nothing changes. Nothing is rebuilt from a day's highest and lowest.
 */
internal object DayCurve {
  const val HOUR_S = 3600L

  /** More unknown hours in a row than this: no curve over the gap. */
  const val GAP_H = 3

  /** A top or a bottom is kept when the curve moves away from it by this much after it (1.5 °C, in tenths). */
  const val TURN_DIX = 15

  /** One hour of the series: its start (UTC seconds) and its temperature in tenths of °C (whole tenths: no rounding trouble at the threshold). */
  data class Hour(val t: Long, val dix: Int) {
    val c: Double get() = dix / 10.0
  }

  /** A top ([peak], label above) or a bottom (label below) of the curve: the rank of its hour. */
  data class Turn(val index: Int, val peak: Boolean)

  /** A stretch of time, UTC seconds. */
  data class Span(val from: Long, val to: Long)

  /** The lowest and the highest of the curve in a column, °C. */
  data class Extremes(val lo: Double, val hi: Double)

  /**
   * Everything a strip needs of the curve, prepared once for a list of columns (a column per day, [starts] the local midnights,
   * [starts]`[n]` the end of the last): the hours the curve goes through, the columns it crosses ([curveColumns], the first
   * ones), their extremes and nights, and the tops and bottoms.
   */
  class Series(
    val hours: List<Hour>,
    val starts: LongArray,
    val curveColumns: Int,
    private val extremes: List<Extremes>,
    val nights: List<List<Span>>,
    val turns: List<Turn>,
    /** Whether [turns] are the low of each night and the high of each day, as the API tells them ([told]), not a zigzag's. */
    val byNight: Boolean = false,
  ) {
    /** The extremes of the curve in the column [j]; null when the column keeps its highest and lowest. */
    fun extremes(j: Int): Extremes? = extremes.getOrNull(j)

    /** Where the hour [t] falls, in columns from the left of the first: the column and its share (see [position]). */
    fun position(t: Long): Double = position(t, starts, starts.size - 1)
  }

  /**
   * The known hours of the series, from the one that holds [fromS] to those that start before [endS]: the hour under way
   * included, a null (unknown) hour left out. Only a series by the hour is read: any other step gives none.
   */
  fun knownHours(series: TempHourly, fromS: Long, endS: Long): List<Hour> {
    if (series.intervalMinutes != 60) return emptyList()
    val out = ArrayList<Hour>()
    for ((k, v) in series.tempC.withIndex()) {
      val t = series.startUtc + k * HOUR_S
      if (t + HOUR_S <= fromS) continue
      if (t >= endS) break
      if (v != null && !v.isNaN()) out += Hour(t, (v * 10).roundToInt())
    }
    return out
  }

  /**
   * How many of the first hours the curve links: none when the first is more than 3 hours after [fromS] (the hour under way);
   * else all up to the first gap of more than 3 unknown hours in a row, which a curve would fill with invented hours. Fewer
   * than two: none.
   */
  fun linkedCount(h: List<Hour>, fromS: Long): Int {
    if (h.size < 2 || h[0].t - fromS > GAP_H * HOUR_S) return 0
    val step = (GAP_H + 1) * HOUR_S
    var k = 1
    while (k < h.size && h[k].t - h[k - 1].t <= step) k++
    return if (k >= 2) k else 0
  }

  /**
   * How many of the first columns the [n] linked hours cross whole (the columns start at [starts], its last value the end of the
   * last column): a column is crossed when its end is no more than 3 unknown hours after the last hour, whose last hours
   * miss as in a gap that is allowed.
   */
  fun crossedColumns(h: List<Hour>, n: Int, starts: LongArray): Int {
    if (n < 2) return 0
    val columns = starts.size - 1
    var j = 0
    while (j < columns && h[n - 1].t >= starts[j + 1] - (GAP_H + 1) * HOUR_S) j++
    return j
  }

  /**
   * The tops and the bottoms (a zigzag): an extreme is kept only when the curve then moves away from it by [thresholdDix] at
   * least. Never the first point (the temperature of now, said elsewhere), nor the last extreme, which nothing confirms yet; of
   * equal values the first reached.
   */
  fun turns(h: List<Hour>, thresholdDix: Int = TURN_DIX): List<Turn> {
    val out = ArrayList<Turn>()
    if (h.size < 2) return out
    var hi = 0
    var lo = 0
    var way = 0 // 1: looking for a top, -1: for a bottom, 0: not decided yet
    for (i in 1 until h.size) {
      if (h[i].dix > h[hi].dix) hi = i
      if (h[i].dix < h[lo].dix) lo = i
      if (way >= 0 && h[hi].dix - h[i].dix >= thresholdDix) {
        if (hi != 0) out += Turn(hi, true)
        way = -1
        hi = i
        lo = i
      } else if (way <= 0 && h[i].dix - h[lo].dix >= thresholdDix) {
        if (lo != 0) out += Turn(lo, false)
        way = 1
        hi = i
        lo = i
      }
    }
    return out
  }

  /**
   * One low a night and one high a day, at their hour, as the API tells them (`night_low`, `day_high`; the owner, 2026-12-27: a
   * night cold at 23:00 and colder at 3:00 was written twice), for the [days] that start at [starts]. Only the hours after [now]. A
   * day to come left without one (an unknown hour), or whose low comes before the curve, takes that of its own hours: the lowest
   * before noon, the highest from 8:00 to 20:00. Both at the same hour (a day that only gets colder): the high alone. Null when the
   * answer tells none of them (an API from before its ADR 0142): the tops and bottoms are then those of [turns]. As the card's
   * `dayCurve` and the site's `curveFigures`.
   */
  fun told(h: List<Hour>, days: List<Day?>, starts: LongArray, now: Long): List<Turn>? {
    if (days.none { it?.nightLow != null || it?.dayHigh != null }) return null
    val out = ArrayList<Turn>()
    days.forEachIndexed { j, d ->
      for (peak in listOf(true, false)) {
        val t = (if (peak) d?.dayHigh else d?.nightLow)?.t
        // Told for the hour under way: neither that hour nor another in its place.
        var i = if (t != null) h.indexOfFirst { it.t == t } else -1
        if (i < 0 && starts[j] > now) {
          val window = if (peak) starts[j] + 8 * 3600..starts[j] + 20 * 3600 else starts[j]..starts[j] + 11 * 3600
          val own = h.indices.filter { h[it].t > now && h[it].t in window }
          i = (if (peak) own.maxByOrNull { h[it].dix } else own.minByOrNull { h[it].dix }) ?: -1
        }
        if (i >= 0 && h[i].t > now && out.none { it.index == i }) out += Turn(i, peak)
      }
    }
    return out.sortedBy { it.index }
  }

  /**
   * The night of a local day [[start], [end]) at the place: before sunrise and after sunset; the whole day in a polar night
   * ([rise] and [set] null, the sun never above the horizon: [top] under −0.833°), none in a polar day. A day where the sun sets
   * before it rises (far from the time zone's meridian) has its night between the two.
   */
  fun nightsOf(start: Long, end: Long, rise: Long?, set: Long?, top: Double): List<Span> {
    if (end <= start) return emptyList()
    if (rise == null && set == null) return if (top <= SUN_EDGE) listOf(Span(start, end)) else emptyList()
    if (rise != null && set != null && set < rise) return listOf(Span(maxOf(set, start), minOf(rise, end))).filter { it.to > it.from }
    val out = ArrayList<Span>()
    if (rise != null && rise > start) out += Span(start, minOf(rise, end))
    if (set != null && set < end) out += Span(maxOf(set, start), end)
    return out
  }

  /** The sun's height at its rising and setting, as `HomeBoard.sunDay`. */
  private const val SUN_EDGE = -0.833

  /**
   * Where the hour [t] falls in the [n] columns that go from `starts[j]` to `starts[j + 1]` (23, 24 or 25 hours): the index of
   * its column plus its share of the column's length. Before the first column 0, from the end of the last [n].
   */
  fun position(t: Long, starts: LongArray, n: Int): Double {
    if (n <= 0 || t <= starts[0]) return 0.0
    for (j in 0 until n) {
      val len = starts[j + 1] - starts[j]
      if (t < starts[j + 1] && len > 0) return j + (t - starts[j]).toDouble() / len
    }
    return n.toDouble()
  }

  /** A label's box (its top left corner and its size), in dp. */
  data class Box(val x: Float, val y: Float, val w: Float, val h: Float) {
    fun overlaps(o: Box): Boolean = x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h
  }

  /**
   * Puts the labels in the order of the hours: each is brought back between [xMin] and [xMax] (its width included), then kept
   * only when it overlaps no label already kept (the first wins). Gives the box of each, null for a label not kept (its dot
   * is not drawn either).
   */
  fun placeLabels(boxes: List<Box>, xMin: Float, xMax: Float): List<Box?> {
    val out = ArrayList<Box?>(boxes.size)
    val kept = ArrayList<Box>()
    for (b in boxes) {
      var x = b.x
      if (x + b.w > xMax) x = xMax - b.w
      if (x < xMin) x = xMin
      val moved = b.copy(x = x)
      if (kept.none { it.overlaps(moved) }) {
        kept += moved
        out += moved
      } else {
        out += null
      }
    }
    return out
  }

  /**
   * The curve of the [days] (the columns of a strip: consecutive local days) at [now], or null when there is none to draw: no
   * `temp_hourly`, fewer than two linked hours, or no column with hours. The days are cut at the first one that does not follow
   * the one before. The nights come from the sun at the place; without the place there are none.
   */
  fun prepare(p: PointNow, days: List<HomeBoard.DayColumn>, now: Long): Series? {
    val series = p.tempHourly ?: return null
    if (days.isEmpty()) return null
    val off = p.utcOffsetS
    val nums = ArrayList<Long>()
    for (d in days) {
      val num = HomeBoard.dayOf(d.date) ?: break
      if (nums.isNotEmpty() && num != nums.last() + 1) break
      nums += num
    }
    if (nums.isEmpty()) return null
    val n = nums.size
    val starts = LongArray(n + 1) { if (it < n) nums[it] * 86_400 - off else nums[n - 1] * 86_400 - off + 86_400 }
    val from = maxOf(now, starts[0])
    val known = knownHours(series, from, starts[n])
    val linked = linkedCount(known, from)
    val crossed = crossedColumns(known, linked, starts)
    var k = 0
    while (k < linked && known[k].t < starts[crossed]) k++
    if (k < 2) return null
    var hours = known.subList(0, k)
    // The columns on the curve are the first ones that hold an hour of it.
    val extremes = ArrayList<Extremes>()
    for (j in 0 until crossed) {
      val inside = hours.filter { it.t >= starts[j] && it.t < starts[j + 1] }
      if (inside.isEmpty()) break
      extremes += Extremes(inside.minOf { it.c }, inside.maxOf { it.c })
    }
    val columns = extremes.size
    if (columns == 0) return null
    hours = hours.filter { it.t < starts[columns] }
    if (hours.size < 2) return null
    val today = HomeBoard.localDay(now, off)
    val nights =
      (0 until columns).map { j ->
        val sun = HomeBoard.sunDay(p, now, (today - nums[j]).toInt())
        if (sun == null) emptyList() else nightsOf(starts[j], starts[j + 1], sun.rise, sun.set, sun.top)
      }
    val told = told(hours, (0 until columns).map { j -> p.days.firstOrNull { HomeBoard.dayOf(it.date) == nums[j] } }, starts, now)
    return Series(hours, starts, columns, extremes, nights, told ?: turns(hours), byNight = told != null)
  }
}
