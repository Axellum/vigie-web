package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import fr.auxfilsdesidees.vigie.ui.smoothPath

/*
 * The drawing of the one curve of the days ([DayCurve]), shared by the strip of the Accueil, the widgets' strip and the
 * 7 days of a place. Everything is in the card's px (dp in the app), times the DrawScope's density.
 */

/**
 * The window of a [DayCurve.Series] a strip shows: the columns [first] to [first] + [n] of the series (a widget cuts the 14
 * days in slices), [cw] wide each, of which the first [cols] hold the curve. The curve's own geometry waits for [yOf].
 */
internal class CurveFrame(val s: DayCurve.Series, val first: Int, val n: Int, val cw: Float, val yOf: (Double) -> Float, val zoneTop: Float, val zoneBottom: Float) {
  /** The columns of this window the curve crosses (the first ones). */
  val cols: Int = (s.curveColumns - first).coerceIn(0, n)

  /** The hours of the curve in this window: the points of the line. */
  val hours: List<DayCurve.Hour> = hoursIn(s, first, n)

  /** The abscissa of the hour [t] in this window. */
  fun x(t: Long): Float = ((s.position(t) - first) * cw).toFloat()

  val points: List<Offset> = hours.map { Offset(x(it.t), yOf(it.c)) }

  companion object {
    /** The hours of [s] that fall in the columns [first] to [first] + [n] it crosses. */
    fun hoursIn(s: DayCurve.Series, first: Int, n: Int): List<DayCurve.Hour> {
      val cols = (s.curveColumns - first).coerceIn(0, n)
      if (cols == 0) return emptyList()
      val from = s.starts[first]
      val to = s.starts[first + cols]
      return s.hours.filter { it.t >= from && it.t < to }
    }

    /** [s] when its curve has a line to draw in the window (two hours at least), else null: the window keeps its two curves. */
    fun usable(s: DayCurve.Series?, first: Int, n: Int): DayCurve.Series? = s?.takeIf { hoursIn(it, first, n).size >= 2 }
  }
}

/** A top or a bottom that has its label: the point on the curve, the label's box and its text, in dp. */
internal class PlacedTurn(val peak: Boolean, val at: Offset, val box: DayCurve.Box, val text: String, val value: Double)

/** The most hours a gradient along the curve has a colour stop of (the tops and bottoms come on top). */
private const val MAX_STOPS = 48
private const val PEAK_SIZE = 15f
private const val BOTTOM_SIZE = 13f

/**
 * The labels of the tops and bottoms in the window of [f], in the order of the hours: each at its hour, brought back into the
 * strip (its [width] wide), and not kept when it would overlap one already placed (its dot goes too). A top's label is above
 * the curve, a bottom's under it, as the highest and the lowest of a day were.
 */
internal fun DrawScope.placeTurns(m: TextMeasurer, f: CurveFrame, width: Float, peak: Float = PEAK_SIZE, bottom: Float = BOTTOM_SIZE, above: Float = 26f): List<PlacedTurn> {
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
      val text = "${HomeBoard.fmt(h.c)}°"
      val w = textWidth(m, AnnotatedString(text), if (t.peak) peak else bottom, if (t.peak) FontWeight.Bold else FontWeight.Medium)
      if (t.peak) DayCurve.Box(at.x - w / 2, at.y - above, w, peak * 1.2f) else DayCurve.Box(at.x - w / 2, at.y + 7, w, bottom * 1.2f)
    }
  val placed = DayCurve.placeLabels(boxes, 0f, width)
  return wanted.mapIndexedNotNull { i, (t, h, at) -> placed[i]?.let { PlacedTurn(t.peak, at, it, "${HomeBoard.fmt(h.c)}°", h.c) } }
}

/**
 * The drawn sky's labels of the curve (the card's `daily`, vigie-api #285): the high and the low of each day at their hour (the
 * first of the hours that reach it), each inside the column of its day, for the same two figures every day; one not kept when it
 * would overlap one already placed.
 */
internal fun DrawScope.placeDaily(m: TextMeasurer, f: CurveFrame, peak: Float, bottom: Float, above: Float): List<PlacedTurn> {
  val laid = ArrayList<DayCurve.Box>()
  val out = ArrayList<PlacedTurn>()
  for (j in 0 until f.cols) {
    val from = f.s.starts[f.first + j]
    val to = f.s.starts[f.first + j + 1]
    val day = f.hours.indices.filter { f.hours[it].t >= from && f.hours[it].t < to }
    if (day.isEmpty()) continue
    val top = day.maxBy { f.hours[it].c }
    val dip = day.minBy { f.hours[it].c }
    for ((i, isPeak) in if (dip == top) listOf(top to true) else listOf(top to true, dip to false)) {
      val v = f.hours[i].c
      val text = "${HomeBoard.fmt(v)}°"
      val size = if (isPeak) peak else bottom
      val w = textWidth(m, AnnotatedString(text), size, if (isPeak) FontWeight.Bold else FontWeight.Medium)
      val at = f.points[i]
      val x = (at.x - w / 2).coerceIn(f.cw * j + 2, maxOf(f.cw * j + 2, f.cw * (j + 1) - 2 - w))
      val box = DayCurve.Box(x, if (isPeak) at.y - above else at.y + 7, w, size * 1.2f)
      if (laid.any { box.x < it.x + it.w && it.x < box.x + box.w && box.y < it.y + it.h && it.y < box.y + box.h }) continue
      laid += box
      out += PlacedTurn(isPeak, at, box, text, v)
    }
  }
  return out
}

/** The nights behind the curve: a dark band from sunset to sunrise of each column, over the height of the temperatures' zone, labels included. */
internal fun DrawScope.drawNights(pal: BoardPalette, f: CurveFrame) {
  val k = density
  val top = maxOf(0f, f.zoneTop)
  for (i in 0 until f.cols) {
    val left = f.cw * i + 1
    val right = f.cw * (i + 1) - 1
    for (span in f.s.nights[f.first + i]) {
      val a = (f.x(span.from)).coerceIn(left, right)
      val b = (f.x(span.to)).coerceIn(left, right)
      if (b > a) drawRect(pal.night, Offset(a * k, top * k), Size((b - a) * k, (f.zoneBottom - top) * k))
    }
  }
}

/**
 * The curve itself, in the layer of the temperatures: a veil of its colour that fades downwards, then the line, smooth and
 * monotone, in the colour of the temperature along it.
 */
internal fun DrawScope.drawCurveLine(pal: BoardPalette, f: CurveFrame) {
  val k = density
  val px = f.points.map { Offset(it.x * k, it.y * k) }
  val x0 = px.first().x
  val x1 = px.last().x
  if (x1 <= x0) return
  // The colour along the line: one stop every few hours and at each top and bottom, not one per hour (336 of them). Android 8's
  // gradient cache sizes a texture by the number of stops and writes past its buffer with a few hundred: the app crashed there.
  val every = (f.hours.size + MAX_STOPS - 1) / MAX_STOPS
  val turnAt = f.s.turns.mapNotNull { f.s.hours.getOrNull(it.index)?.t }.toSet()
  val stops =
    f.hours.indices
      .filter { it == 0 || it == f.hours.size - 1 || it % every == 0 || f.hours[it].t in turnAt }
      .map { i -> ((px[i].x - x0) / (x1 - x0)) to pal.temperature(f.hours[i].c) }
      .toTypedArray()
  val brush = Brush.horizontalGradient(*stops, startX = x0, endX = x1)
  val line = smoothPath(px)
  val bottom = (f.zoneBottom - 4) * k
  val veil = Path().apply {
    smoothInto(this, px, start = true)
    lineTo(x1, bottom)
    lineTo(x0, bottom)
    close()
  }
  val topY = px.minOf { it.y }
  // The veil in a layer of its own: the vertical fade only touches it.
  drawContext.canvas.saveLayer(Rect(x0, topY, x1, bottom), Paint())
  drawPath(veil, brush, alpha = 0.34f)
  drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = topY, endY = bottom), Offset(x0, topY), Size(x1 - x0, bottom - topY), blendMode = BlendMode.DstIn)
  drawContext.canvas.restore()
  drawPath(line, brush, style = Stroke(3.5f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/**
 * The temperatures of the [days] (a column each, [cw] wide, in a strip [w] wide and [height] tall): the highest and the lowest
 * as two curves around a band, a hollow dot and a label each, for the columns the one curve of [frame] does not cross; the
 * curve for those it crosses, with a hollow dot and a label on each top and bottom it has room to say. Without [frame], the
 * two curves of every day, as before. [yOf] is the ordinate (dp) of a temperature. [peak] and [bottom]: the sizes of the
 * labels of the highest and the lowest, the highest's top [above] px over its point (the Accueil: 16, 14 and 27, the card's
 * since 2026-12-12). [freeze]: the dashed line of 0 °C where the curves go through it ([freezeLine]). [ink]: the colour of a
 * figure of [t] °C whose middle is at ([x], [y]) (the card's px) with the [layers] drawn over the strip's ground there (the band
 * of a night, the veil under the curve; a colour and its opacity), else its colour in the table ([BoardPalette.temperature]).
 */
internal fun DrawScope.drawTemps(
  m: TextMeasurer,
  pal: BoardPalette,
  days: List<HomeBoard.DayColumn>,
  cw: Float,
  w: Float,
  height: Float,
  yOf: (Double) -> Float,
  frame: CurveFrame?,
  peak: Float = PEAK_SIZE,
  bottom: Float = BOTTOM_SIZE,
  above: Float = 26f,
  freeze: Boolean = false,
  ink: ((t: Double, x: Float, y: Float, sets: List<List<Pair<Color, Float>>>) -> Color)? = null,
) {
  val k = density
  val nc = frame?.cols ?: 0
  val mx = days.mapIndexed { i, d -> Offset(cw * (i + 0.5f) * k, yOf(d.tmax) * k) }
  val mn = days.mapIndexed { i, d -> Offset(cw * (i + 0.5f) * k, yOf(d.tmin) * k) }
  val placed = frame?.let { placeTurns(m, it, w, peak, bottom, above) }.orEmpty()
  if (freeze) {
    // The line gives way to the figures written across it: the peaks and dips of the curve, the high and low of the other days.
    val holes =
      placed.map { it.box } +
        days.withIndex().drop(nc).flatMap { (i, d) ->
          val x = cw * (i + 0.5f)
          listOf(figureBox("${HomeBoard.fmt(d.tmax)}°", peak, x, yOf(d.tmax) - above), figureBox("${HomeBoard.fmt(d.tmin)}°", bottom, x, yOf(d.tmin) + 7))
        }
    freezeLine(m, pal, frame?.hours.orEmpty().map { it.c } + days.drop(nc).flatMap { listOf(it.tmax, it.tmin) }, yOf(0.0), w, holes)
  }
  // What is drawn over the ground under a figure: the band of a night ([drawNights]: each column's, inside it) and the curve's
  // veil for a figure under it (its colour along the line, 34 % at the curve's top fading to nothing at its foot, as
  // [drawCurveLine] draws it). The band is read over the whole figure, 13 px each side and 7 px up and down; a figure astride its
  // edge reads on both grounds, with and without it; the veil is read at the top and at the foot of the figure (the card's
  // `nightsAt` and `veilAt`, 2026-12-20: « -18° » read at 3.6:1 on the night half of it).
  val veilTop = frame?.points?.minOfOrNull { it.y }
  val veilFoot = frame?.let { it.zoneBottom - 4 }
  val bandTop = frame?.let { maxOf(0f, it.zoneTop) } ?: 0f
  val bands: List<Pair<Float, Float>> =
    frame?.let { f ->
      (0 until f.cols).flatMap { i ->
        val left = f.cw * i + 1
        val right = f.cw * (i + 1) - 1
        f.s.nights[f.first + i].map { f.x(it.from).coerceIn(left, right) to f.x(it.to).coerceIn(left, right) }.filter { it.second > it.first }
      }
    }.orEmpty()
  val band = pal.night.copy(alpha = 1f) to pal.night.alpha
  fun nightsAt(x: Float, y: Float): List<Pair<Color, Float>?> {
    val f = frame ?: return listOf(null)
    val hit = if (y + 7 < bandTop || y - 7 > f.zoneBottom) emptyList() else bands.filter { it.first <= x + 13 && x - 13 <= it.second }.sortedBy { it.first }
    if (hit.isEmpty()) return listOf(null)
    var reach = x - 13
    for ((a, b) in hit) if (a <= reach) reach = maxOf(reach, b)
    return if (reach >= x + 13 && y - 7 >= bandTop && y + 7 <= f.zoneBottom) listOf(band) else listOf(band, null)
  }
  fun veilAt(t: Double, y: Float): Pair<Color, Float>? =
    if (veilTop != null && veilFoot != null && veilFoot > veilTop) pal.temperature(t) to 0.34f * (1 - ((y - veilTop) / (veilFoot - veilTop)).coerceIn(0f, 1f)) else null
  fun inkOf(t: Double, x: Float, y: Float, under: Boolean): Color =
    ink?.invoke(t, x, y, nightsAt(x, y).flatMap { night -> (if (under) listOf(veilAt(t, y - 7), veilAt(t, y + 7)) else listOf(null)).map { veil -> listOfNotNull(night, veil) } })
      ?: pal.temperature(t)
  // The curves in a layer of their own, so that the dots are hollow: the columns show through them.
  drawContext.canvas.saveLayer(Rect(0f, 0f, w * k, height * k), Paint())
  if (nc < days.size) {
    // The days the curve does not reach: their two curves and the band, drawn whole then cut at the curve's last column.
    clipRect(left = cw * nc * k) {
      drawPath(
        Path().apply {
          smoothInto(this, mx, start = true)
          smoothInto(this, mn.reversed(), start = false)
          close()
        },
        Brush.verticalGradient(
          listOf(pal.temperature(days.map { it.tmax }.average()).copy(alpha = 0.2f), pal.temperature(days.map { it.tmin }.average()).copy(alpha = 0.16f)),
          startY = (mx + mn).minOf { it.y },
          endY = (mx + mn).maxOf { it.y },
        ),
      )
      drawPath(smoothPath(mx), tempBrush(pal, days.map { it.tmax }, w * k), style = Stroke(4f * k, cap = StrokeCap.Round))
      drawPath(smoothPath(mn), tempBrush(pal, days.map { it.tmin }, w * k), style = Stroke(3f * k, cap = StrokeCap.Round))
    }
  }
  if (frame != null) drawCurveLine(pal, frame)
  (mx + mn).forEachIndexed { j, o -> if (j % days.size >= nc) drawCircle(Color.Black, 3.75f * k, o, blendMode = BlendMode.Clear) }
  placed.forEach { drawCircle(Color.Black, 3.75f * k, Offset(it.at.x * k, it.at.y * k), blendMode = BlendMode.Clear) }
  drawContext.canvas.restore()
  days.forEachIndexed { i, d ->
    if (i < nc) return@forEachIndexed
    drawCircle(pal.temperature(d.tmax), 3.75f * k, mx[i], style = Stroke(2.5f * k))
    drawCircle(pal.temperature(d.tmin), 3.75f * k, mn[i], style = Stroke(2.5f * k))
    val x = cw * (i + 0.5f)
    label(m, "${HomeBoard.fmt(d.tmax)}°", mx[i].x, yOf(d.tmax) - above, peak, inkOf(d.tmax, x, yOf(d.tmax) - above + peak * 0.6f, false), lineHeight = 1.2f)
    label(m, "${HomeBoard.fmt(d.tmin)}°", mn[i].x, yOf(d.tmin) + 7, bottom, inkOf(d.tmin, x, yOf(d.tmin) + 7 + bottom * 0.6f, false), FontWeight.Medium, 1.2f)
  }
  placed.forEach { t ->
    val c = pal.temperature(t.value)
    drawCircle(c, 3.75f * k, Offset(t.at.x * k, t.at.y * k), style = Stroke(2.5f * k))
    val x = t.box.x + t.box.w / 2
    val size = if (t.peak) peak else bottom
    val ic = inkOf(t.value, x, t.box.y + size * 0.6f, !t.peak)
    if (t.peak) label(m, t.text, x * k, t.box.y, peak, ic, lineHeight = 1.2f) else label(m, t.text, x * k, t.box.y, bottom, ic, FontWeight.Medium, 1.2f)
  }
}
