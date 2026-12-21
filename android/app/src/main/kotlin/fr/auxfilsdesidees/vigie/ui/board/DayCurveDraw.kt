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
internal fun DrawScope.placeTurns(m: TextMeasurer, f: CurveFrame, width: Float, peak: Float = PEAK_SIZE, bottom: Float = BOTTOM_SIZE, above: Float = 26f): List<PlacedTurn> =
  placeTurnsOf(f, width, peak, bottom, above) { text, isPeak -> textWidth(m, AnnotatedString(text), if (isPeak) peak else bottom, if (isPeak) FontWeight.Bold else FontWeight.Medium) }

/**
 * The drawn sky's labels of the curve (the card's `daily`, vigie-api #285): the high and the low of each day at their hour (the
 * first of the hours that reach it), each inside the column of its day, for the same two figures every day; one not kept when it
 * would overlap one already placed.
 */
internal fun DrawScope.placeDaily(m: TextMeasurer, f: CurveFrame, peak: Float, bottom: Float, above: Float): List<PlacedTurn> =
  placeDailyOf(f, peak, bottom, above) { text, isPeak -> textWidth(m, AnnotatedString(text), if (isPeak) peak else bottom, if (isPeak) FontWeight.Bold else FontWeight.Medium) }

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

/** The width of a figure of the days measured as drawn: a top [peak] px bold, a bottom [bottom] px medium ([dayFigures]). */
internal fun DrawScope.figureWidths(m: TextMeasurer, peak: Float = PEAK_SIZE, bottom: Float = BOTTOM_SIZE): (String, Boolean) -> Float =
  { text, isPeak -> textWidth(m, AnnotatedString(text), if (isPeak) peak else bottom, if (isPeak) FontWeight.Bold else FontWeight.Medium) }

/**
 * The temperatures of the days on their columns ([days], [cw] wide, [w] in all, [height] tall, at [yOf]): the one curve of the
 * hours where [frame] has one, else the highest and the lowest of each day joined by two curves and the band between them; their
 * figures and the line of 0 °C as [figs] lays them out ([dayFigures]), the line under the curves.
 */
internal fun DrawScope.drawTemps(m: TextMeasurer, pal: BoardPalette, days: List<HomeBoard.DayColumn>, cw: Float, w: Float, height: Float, yOf: (Double) -> Float, frame: CurveFrame?, figs: DayFigures) {
  val k = density
  val nc = frame?.cols ?: 0
  val mx = days.mapIndexed { i, d -> Offset(cw * (i + 0.5f) * k, yOf(d.tmax) * k) }
  val mn = days.mapIndexed { i, d -> Offset(cw * (i + 0.5f) * k, yOf(d.tmin) * k) }
  drawFreeze(m, pal, figs.freeze)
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
  figs.placed.forEach { drawCircle(Color.Black, 3.75f * k, Offset(it.at.x * k, it.at.y * k), blendMode = BlendMode.Clear) }
  drawContext.canvas.restore()
  // Each figure after the hollow dot of the point it names.
  for (f in figs.figures) {
    f.dot?.let { drawCircle(pal.temperature(f.value), 3.75f * k, Offset(it.x * k, it.y * k), style = Stroke(2.5f * k)) }
    label(m, f.text, f.x * k, f.top, f.size, f.ink, if (f.bold) FontWeight.Bold else FontWeight.Medium, 1.2f)
  }
}
