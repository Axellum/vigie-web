package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.curveTop
import kotlin.math.floor

// The figures of the curves of temperatures, apart from the drawing: where they stand, the line of 0 °C that gives way to
// them, what lies under each and so the colour it is written in, and which columns get a bolt. The drawing only follows what
// is worked out here, so that the tests on the JVM read what is drawn. Lengths in dp (the card's px).

/**
 * The tops of the figures written over the points [pts] of a curve, each [widths] wide: [above] over the highest point of the
 * curve under the width of the figure (3 px more each side), not only over its own point. Where the curve climbs steeply
 * beside a low point, it no longer runs through the figure.
 */
internal fun labelTopsOf(pts: List<Offset>, widths: List<Float>, above: Float): List<Float> =
  pts.mapIndexed { i, p ->
    val half = widths[i] / 2 + 3
    minOf(p.y, curveTop(pts, p.x - half, p.x + half) ?: p.y) - above
  }

/**
 * The labels of the tops and bottoms in the window of [f], in the order of the hours: each at its hour, brought back into the
 * strip ([width] wide), and not kept when it would overlap one already placed (its dot goes too). A top's label is above the
 * curve, [above] over its point, a bottom's 7 px under it, or under the line of 0 °C at [zero] ([lowTop]). [measure]: the width of a label, and whether it is a top.
 */
internal fun placeTurnsOf(f: CurveFrame, width: Float, peak: Float, bottom: Float, above: Float, zero: Float? = null, measure: (String, Boolean) -> Float): List<PlacedTurn> {
  val byTime = f.hours.withIndex().associate { (i, h) -> h.t to i }
  val all = f.s.hours
  val wanted =
    f.s.turns.mapNotNull { t ->
      val h = all.getOrNull(t.index) ?: return@mapNotNull null
      val i = byTime[h.t] ?: return@mapNotNull null
      Triple(t, h, f.points[i])
    }
  val boxes =
    wanted.map { (t, h, at) ->
      val w = measure(Units.deg(h.c), t.peak)
      if (t.peak) DayCurve.Box(at.x - w / 2, at.y - above, w, peak * 1.2f) else DayCurve.Box(at.x - w / 2, lowTop(h.c, at.y + 7, bottom * 1.2f, zero), w, bottom * 1.2f)
    }
  val placed = DayCurve.placeLabels(boxes, 0f, width)
  return wanted.mapIndexedNotNull { i, (t, h, at) -> placed[i]?.let { PlacedTurn(t.peak, at, it, Units.deg(h.c), h.c) } }
}

/**
 * The drawn sky's labels of the curve (the card's `daily`, vigie-api #285): the same figures as [placeTurnsOf], each inside the
 * column of the day its hour is in; one not kept when it would overlap one already placed. [zero] and [measure] as [placeTurnsOf].
 */
internal fun placeDailyOf(f: CurveFrame, peak: Float, bottom: Float, above: Float, zero: Float? = null, measure: (String, Boolean) -> Float): List<PlacedTurn> {
  val out = ArrayList<PlacedTurn>()
  val byTime = f.hours.withIndex().associate { (i, h) -> h.t to i }
  for (t in f.s.turns) {
    val i = f.s.hours.getOrNull(t.index)?.let { byTime[it.t] } ?: continue
    val h = f.hours[i]
    val j = (0 until f.cols).first { h.t < f.s.starts[f.first + it + 1] }
    val text = Units.deg(h.c)
    val w = measure(text, t.peak)
    val at = f.points[i]
    val x = (at.x - w / 2).coerceIn(f.cw * j + 2, maxOf(f.cw * j + 2, f.cw * (j + 1) - 2 - w))
    val box = DayCurve.Box(x, if (t.peak) at.y - above else lowTop(h.c, at.y + 7, bottom * 1.2f, zero), w, (if (t.peak) peak else bottom) * 1.2f)
    if (out.none { it.box.overlaps(box) }) out += PlacedTurn(t.peak, at, box, text, h.c)
  }
  return out
}

/**
 * The boxes of the figures of the days the curve does not reach (from [nc] on): the highest [above] over its point, [peak] tall,
 * the lowest [down] under its point, or under the line of 0 °C at [zero] ([lowTop]), [bottom] tall, in the middle of the column of its day ([cw] wide).
 */
internal fun dayFigureBoxes(days: List<HomeBoard.DayColumn>, nc: Int, cw: Float, yOf: (Double) -> Float, peak: Float, bottom: Float, above: Float, down: Float = 7f, zero: Float? = null): List<DayCurve.Box> =
  days.withIndex().drop(nc).flatMap { (i, d) ->
    val x = cw * (i + 0.5f)
    listOf(figureBox(Units.deg(d.tmax), peak, x, yOf(d.tmax) - above), figureBox(Units.deg(d.tmin), bottom, x, lowTop(d.tmin, yOf(d.tmin) + down, bottom * 1.2f, zero)))
  }

/** Every temperature the curves of the days go through: the hours of the curve ([f]), the highs and lows of the days it does not reach. */
private fun daysValues(f: CurveFrame?, days: List<HomeBoard.DayColumn>): List<Double> = f?.hours.orEmpty().map { it.c } + days.drop(f?.cols ?: 0).flatMap { listOf(it.tmax, it.tmin) }

/** Where the line of 0 °C of the days is ([daysFreeze]); null where the curves do not go through it. */
internal fun daysZero(f: CurveFrame?, days: List<HomeBoard.DayColumn>, yOf: (Double) -> Float): Float? = if (crosses0(daysValues(f, days))) yOf(0.0) else null

/**
 * The line of 0 °C of the days ([freezeLayout]), [w] wide: through the hours of the curve ([f]) and the highs and lows of the days
 * it does not reach; it gives way to the figures written across it, the tops and bottoms [placed] on the curve and the figures of
 * the other days ([dayFigureBoxes]).
 */
internal fun daysFreeze(f: CurveFrame?, days: List<HomeBoard.DayColumn>, cw: Float, w: Float, yOf: (Double) -> Float, placed: List<PlacedTurn>, peak: Float, bottom: Float, above: Float, down: Float = 7f): FreezeLayout? {
  return freezeLayout(daysValues(f, days), yOf(0.0), w, placed.map { it.box } + dayFigureBoxes(days, f?.cols ?: 0, cw, yOf, peak, bottom, above, down, daysZero(f, days, yOf)))
}

/**
 * What is drawn over the ground under a figure of the days, by the window [f]: the band of a night ([drawNights]: each column's,
 * inside it, from the top of the zone to its foot) and the curve's veil for a figure under it (the colour of the figure along the
 * line, 34 % at the curve's top fading to nothing at its foot, as [drawCurveLine] draws it). The card's `nightsAt` and `veilAt`
 * of 2026-12-20: the band is read over the whole figure, 13 px each side and 7 px up and down, and a figure astride its edge reads
 * on both grounds, with and without it (« -18° » read at 3.6:1 on the night half of it); the veil at the top and at the foot.
 */
internal class FigureGrounds(private val pal: BoardPalette, private val f: CurveFrame?) {
  private val veilTop = f?.points?.minOfOrNull { it.y }
  private val veilFoot = f?.let { it.zoneBottom - 4 }
  private val bandTop = f?.let { maxOf(0f, it.zoneTop) } ?: 0f
  private val band = pal.night.copy(alpha = 1f) to pal.night.alpha

  /** The bands of the nights, from left to right: each column's, 1 px off its sides. */
  val bands: List<Pair<Float, Float>> =
    f?.let { fr ->
      (0 until fr.cols).flatMap { i ->
        val left = fr.cw * i + 1
        val right = fr.cw * (i + 1) - 1
        fr.s.nights[fr.first + i].map { fr.x(it.from).coerceIn(left, right) to fr.x(it.to).coerceIn(left, right) }.filter { it.second > it.first }
      }
    }.orEmpty()

  /** The band of a night under a figure whose middle is at ([x], [y]): none, the band, or both (astride its edge). */
  fun nightsAt(x: Float, y: Float): List<Pair<Color, Float>?> {
    val fr = f ?: return listOf(null)
    val hit = if (y + 7 < bandTop || y - 7 > fr.zoneBottom) emptyList() else bands.filter { it.first <= x + 13 && x - 13 <= it.second }.sortedBy { it.first }
    if (hit.isEmpty()) return listOf(null)
    var reach = x - 13
    for ((a, b) in hit) if (a <= reach) reach = maxOf(reach, b)
    return if (reach >= x + 13 && y - 7 >= bandTop && y + 7 <= fr.zoneBottom) listOf(band) else listOf(band, null)
  }

  /** The veil of the curve at [y], in the colour of [t]; null without a curve. */
  fun veilAt(t: Double, y: Float): Pair<Color, Float>? =
    if (veilTop != null && veilFoot != null && veilFoot > veilTop) pal.temperature(t) to 0.34f * (1 - ((y - veilTop) / (veilFoot - veilTop)).coerceIn(0f, 1f)) else null

  /** The sets of layers under a figure of [t] whose middle is at ([x], [y]), [under] the curve or not: one set a ground it stands on. */
  fun sets(t: Double, x: Float, y: Float, under: Boolean): List<List<Pair<Color, Float>>> =
    nightsAt(x, y).flatMap { night -> (if (under) listOf(veilAt(t, y - 7), veilAt(t, y + 7)) else listOf(null)).map { veil -> listOfNotNull(night, veil) } }
}

/**
 * The colour of a figure of the days written on the glow of its column ([BoardPalette.tempOnGlow]): [days] in columns [cw] wide in
 * a strip [height] tall; a figure written across the edge of a day (13 px each side of its middle) reads on the columns of both.
 */
internal fun daysInk(
  pal: BoardPalette,
  days: List<HomeBoard.DayColumn>,
  cw: Float,
  height: Float,
  paints: List<BoardPalette.GlowPaint> = days.map { pal.glowPaint(it.sun, true) },
): (Double, Float, Float, List<List<Pair<Color, Float>>>) -> Color =
  { t, x, y, sets ->
    val a = floor((x - 13) / cw).toInt().coerceIn(0, days.size - 1)
    val b = floor((x + 13) / cw).toInt().coerceIn(0, days.size - 1)
    pal.tempOnGlow(t, if (a == b) listOf(paints[a]) else listOf(paints[a], paints[b]), y, height, sets)
  }

/**
 * A temperature written on a strip, as it is drawn (dp): its [text], the [value] it writes, the middle [x] and the [top] of its
 * label, its [size], bold or not, the colour it is written in ([ink]); [dot]: the point of the curve it names, drawn just before it.
 */
internal class Figure(val text: String, val value: Double, val x: Float, val top: Float, val size: Float, val bold: Boolean, val ink: Color, val dot: Offset? = null) {
  /** Its box, as the card reckons it ([figureBox]). */
  val box: DayCurve.Box get() = figureBox(text, size, x, top)
}

/**
 * The temperatures written over the curve of the hours ([pts], dp) on the glow of their columns ([slots], [height] tall): each
 * [above] over the curve under it ([labelTopsOf]), [size] px bold, in the colour that reads on the glow of its column
 * ([BoardPalette.columnInk], its middle at 0.6 of its size, as the card's). [width]: the width of a text.
 */
internal fun hourFigures(pal: BoardPalette, slots: List<HomeBoard.HourSlot>, pts: List<Offset>, height: Float, size: Float, above: Float, width: (String) -> Float): List<Figure> {
  val texts = slots.map { Units.deg(it.temp) }
  val tops = labelTopsOf(pts, texts.map(width), above)
  return slots.mapIndexed { i, x -> Figure(texts[i], x.temp, pts[i].x, tops[i], size, true, pal.columnInk(x.temp, x.sun, x.day, tops[i] + size * 0.6f, height)) }
}

/** The figures of the days ([dayFigures]): the tops and bottoms [placed] on the curve, the line of 0 °C ([freeze]), every [figures] in the order drawn. */
internal class DayFigures(val placed: List<PlacedTurn>, val freeze: FreezeLayout?, val figures: List<Figure>)

/**
 * The temperatures of the days ([days], in columns [cw] wide, [w] in all, at [yOf]): the highest and the lowest of the days the
 * curve of [frame] does not reach, [above] over and 7 px under their points, then the tops and bottoms of the curve
 * ([placeTurnsOf]); [peak] px bold, [bottom] px medium. Each in the colour [ink] gives it on what lies under it ([FigureGrounds]:
 * the band of a night, the veil of the curve under a bottom of it), else in the colour of its temperature. With [freeze], the
 * line of 0 °C, which gives way to them ([daysFreeze]). [width]: the width of a text, and whether it is a top.
 */
internal fun dayFigures(
  pal: BoardPalette,
  days: List<HomeBoard.DayColumn>,
  cw: Float,
  w: Float,
  yOf: (Double) -> Float,
  frame: CurveFrame?,
  peak: Float,
  bottom: Float,
  above: Float,
  freeze: Boolean,
  ink: ((Double, Float, Float, List<List<Pair<Color, Float>>>) -> Color)?,
  width: (String, Boolean) -> Float,
): DayFigures {
  val nc = frame?.cols ?: 0
  val zero = if (freeze) daysZero(frame, days, yOf) else null
  val placed = frame?.let { placeTurnsOf(it, w, peak, bottom, above, zero, width) }.orEmpty()
  val grounds = FigureGrounds(pal, frame)
  fun inkOf(t: Double, x: Float, y: Float, under: Boolean): Color = ink?.invoke(t, x, y, grounds.sets(t, x, y, under)) ?: pal.temperature(t)
  val out = ArrayList<Figure>()
  days.forEachIndexed { i, d ->
    if (i < nc) return@forEachIndexed
    val x = cw * (i + 0.5f)
    val hi = yOf(d.tmax) - above
    val lo = lowTop(d.tmin, yOf(d.tmin) + 7, bottom * 1.2f, zero)
    out += Figure(Units.deg(d.tmax), d.tmax, x, hi, peak, true, inkOf(d.tmax, x, hi + peak * 0.6f, false), Offset(x, yOf(d.tmax)))
    out += Figure(Units.deg(d.tmin), d.tmin, x, lo, bottom, false, inkOf(d.tmin, x, lo + bottom * 0.6f, false), Offset(x, yOf(d.tmin)))
  }
  for (t in placed) {
    val x = t.box.x + t.box.w / 2
    val size = if (t.peak) peak else bottom
    out += Figure(t.text, t.value, x, t.box.y, size, t.peak, inkOf(t.value, x, t.box.y + size * 0.6f, !t.peak), t.at)
  }
  return DayFigures(placed, if (freeze) daysFreeze(frame, days, cw, w, yOf, placed, peak, bottom, above) else null, out)
}

/** The columns that get a bolt, from the level of the storm of each ([HomeBoard.stormLevel]): its index and its level, none at 0. */
internal fun boltsOf(levels: List<Int>): List<Pair<Int, Int>> = levels.withIndex().filter { it.value > 0 }.map { it.index to it.value }

/** The level of the bolt after the name of a day, from the level of its storm: null at 0, no bolt. */
internal fun dayBoltOf(level: Int): Int? = level.takeIf { it > 0 }
