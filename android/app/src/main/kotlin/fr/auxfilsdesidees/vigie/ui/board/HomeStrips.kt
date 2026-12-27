package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.Velocity
import fr.auxfilsdesidees.vigie.data.IconStyle
import fr.auxfilsdesidees.vigie.ui.Units
import java.util.Locale
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.ui.curveTop
import fr.auxfilsdesidees.vigie.ui.smoothPath
import fr.auxfilsdesidees.vigie.ui.windArrow
import kotlin.math.pow

/*
 * The strips of the home page since 2026-12-01 (vigie-api #237 and #247): the hours from now as far as the answer gives them
 * (72 hours), 24 of them in view, and the days (14), 7 in view; the others are scrolled to with a finger, a side that goes on
 * fading out. Their rain is a small column per step of the answer, the finest it gives, its height logarithmic and its colour
 * on the one scale of the rain (no amount written; the scale in the title of the days); under the icons three rows of strokes of
 * the clouds by level, under the lowest temperatures a dotted line of the light, grey to gold with its strength (the hours write
 * each day's peak in W/m²). The sizes are the card's px, in dp. The widgets and the Plages and Pistes tab keep the columns of
 * `BoardColumns.kt` (24 hours, 7 days, in a fixed picture).
 */

internal const val CLOUD_ROWS = 16f
internal const val LIGHT_ROWS = 17f

/**
 * Writes [text] with its first baseline at [baseline] (px of the card), from [x] by [align] (−1 start, 0 middle, 1 end): the
 * card's SVG `<text y>`. For a label the card places by its top (HTML `top:`), use [textTop].
 */
internal fun DrawScope.textAt(m: TextMeasurer, text: AnnotatedString, x: Float, baseline: Float, sizePx: Float, colour: Color, weight: FontWeight = FontWeight.Normal, align: Int = -1) {
  val r = m.measure(text, TextStyle(color = colour, fontSize = sizePx.dp.toSp(), fontWeight = weight), softWrap = false, maxLines = 1)
  val left = x * density - when (align) { 0 -> r.size.width / 2f; 1 -> r.size.width.toFloat(); else -> 0f }
  drawText(r, topLeft = Offset(left, baseline * density - r.firstBaseline))
}

internal fun DrawScope.textAt(m: TextMeasurer, text: String, x: Float, baseline: Float, sizePx: Float, colour: Color, weight: FontWeight = FontWeight.Normal, align: Int = -1) =
  textAt(m, AnnotatedString(text), x, baseline, sizePx, colour, weight, align)

/** The width of [text] in the card's px. */
internal fun DrawScope.textWidth(m: TextMeasurer, text: AnnotatedString, sizePx: Float, weight: FontWeight): Float =
  TextWidths.of(m, text, sizePx, weight, density) { m.measure(text, TextStyle(fontSize = sizePx.dp.toSp(), fontWeight = weight), softWrap = false, maxLines = 1).size.width / density }

/**
 * The width of each text [textWidth] measured (dp), kept for its measurer: a [TextMeasurer] is made again with the density, the
 * fonts or the direction of the screen, and a text in another language is another key. Before, the figures of the temperatures
 * were measured again at each frame, to lay them out.
 */
internal object TextWidths {
  private data class Key(val text: AnnotatedString, val size: Float, val weight: FontWeight, val density: Float)

  private val byMeasurer = java.util.WeakHashMap<Any, HashMap<Key, Float>>()

  @Synchronized
  fun of(measurer: Any, text: AnnotatedString, size: Float, weight: FontWeight, density: Float, measure: () -> Float): Float =
    byMeasurer.getOrPut(measurer) { HashMap() }.getOrPut(Key(text, size, weight, density), measure)
}

private val BOLT = PathParser().parsePathString("M13 2 L4 14 H11 L10 22 L20 9 H13 Z").toPath()

/**
 * The bolt of a storm ([HomeBoard.stormByHour]), [s] px with its top left at ([x], [y]); [rim]: a dark rim (black at 45 %, 1.5 of
 * its 24 units), where it sits on the drawn sky.
 */
internal fun DrawScope.cardBolt(x: Float, y: Float, s: Float, colour: Color, rim: Boolean = false) {
  val k = density
  translate(x * k, y * k) {
    scale(s * k / 24, s * k / 24, Offset.Zero) {
      drawPath(BOLT, colour)
      if (rim) drawPath(BOLT, Color.Black.copy(alpha = 0.45f), style = Stroke(1.5f))
    }
  }
}

/** The colour of a level of lightning: orange strong, yellow probable, a fainter yellow possible. */
internal fun stormColour(pal: BoardPalette, rank: Int): Color = if (rank >= 3) pal.orange else if (rank == 2) pal.yellow else pal.yellow.copy(alpha = 0.45f)

/**
 * A day's [name] centred on [cx] (px), its line box of [lineHeight] × the size from [top] (the card's px), and after it, where
 * [bolt] is given (the colour of the day's level, [stormColour]), the bolt of a stormy day: the card's `boltInline`, 13 px, 3 px
 * after the name, its foot 2 px under the baseline, the two centred together. [shadow]: the rim of a text on the drawn sky.
 */
internal fun DrawScope.nameWithBolt(
  m: TextMeasurer,
  name: String,
  cx: Float,
  top: Float,
  sizePx: Float,
  colour: Color,
  bolt: Color?,
  weight: FontWeight = FontWeight.Bold,
  lineHeight: Float = 1.17f,
  shadow: Shadow? = null,
) {
  val k = density
  val r = m.measure(name, TextStyle(color = colour, fontSize = sizePx.dp.toSp(), fontWeight = weight, shadow = shadow), softWrap = false, maxLines = 1)
  val left = cx - (r.size.width + if (bolt != null) 16 * k else 0f) / 2
  val y = top * k + (lineHeight * sizePx * k - r.size.height) / 2
  drawText(r, topLeft = Offset(left, y))
  if (bolt != null) cardBolt((left + r.size.width) / k + 3, (y + r.firstBaseline) / k + 2 - 13, 13f, bolt)
}

/**
 * The freezing point on the curves of temperatures of a strip (the card's `freezeLine`), as [freezeLayout] lays it out: a dashed
 * line at 0 °C, in the colour of 0 °C, « 0° » at its left end; nothing where the curves do not go through 0 °C. Drawn under the
 * curves.
 */
internal fun DrawScope.drawFreeze(m: TextMeasurer, pal: BoardPalette, f: FreezeLayout?) {
  if (f == null) return
  val k = density
  val c = pal.temperature(0.0)
  // The dashes one by one: a dash effect on a line is not drawn before Android 9 (a plain line on the emulator of Android 8.0).
  for ((a, b) in f.dashes) drawLine(c, Offset(a * k, f.y * k), Offset(b * k, f.y * k), strokeWidth = 1.3f * k)
  textAt(m, Units.deg(0.0), 3f, f.y - 3, 10f, c, FontWeight.Bold)
}

/** The three rows of clouds of a step centred on [x] (px), [wd] wide, in rows from [top]: high, middle, low; a level not given draws nothing. */
internal fun DrawScope.cloudStrokes(pal: BoardPalette, x: Float, wd: Float, top: Float, sky: HomeBoard.Sky) {
  val k = density
  listOf(sky.high, sky.mid, sky.low).forEachIndexed { r, v ->
    if (v == null) return@forEachIndexed
    val a = Math.round((0.07 + v * 0.78) * 100) / 100f
    val w = maxOf(1f, wd)
    drawRoundRect(pal.text.copy(alpha = a), Offset((x - wd / 2) * k, (top + 1.4f + r * 4.8f) * k), Size(w * k, 3.2f * k), CornerRadius(1.6f * k))
  }
}

/**
 * The dotted line of the light through points ([x] px, [v] W/m²), [top] the full height of the band ([hb] px from [y0]), grey
 * to gold with its strength; [peaks] the points marked by a dot.
 */
internal fun DrawScope.lightLine(pal: BoardPalette, pts: List<Pair<Float, Double>>, top: Double, y0: Float, hb: Float, wa: Float, peaks: List<Int> = emptyList()): List<Offset> {
  val k = density
  val xy = pts.map { (x, v) -> Offset(x * k, (y0 + hb - (v / top).coerceIn(0.0, 1.08).toFloat() * hb) * k) }
  if (xy.size < 2) return xy
  val gold = pal.glowSun
  val stops = pts.map { (x, v) -> (x / wa).coerceIn(0f, 1f) to mixSrgb(pal.t4, gold, (v / top).coerceIn(0.0, 1.0).pow(0.7).toFloat()) }.toTypedArray()
  val brush = Brush.horizontalGradient(*stops, startX = 0f, endX = wa * k)
  drawPath(smoothPath(xy), brush, alpha = 0.95f, style = Stroke(2.3f * k, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f * k, 4.2f * k))))
  peaks.forEach { drawCircle(gold, 2.8f * k, xy[it]) }
  return xy
}

/** A small column of rain of [r] mm/h, [h] high, standing on the base line of a zone [zone] high from [top]. */
internal fun DrawScope.rainColumn(pal: BoardPalette, x: Float, w: Float, h: Float, top: Float, zone: Float, r: Double) {
  val k = density
  drawRoundRect(pal.rainOf(r), Offset(x * k, (top + zone - h + 1.2f) * k), Size(w * k, h * k), CornerRadius((if (w > 4) 1.5f else 0.5f) * k))
}

/** A dashed line down the strip where a day starts: 3 px drawn, 3 px left out, the dashes drawn one by one ([dashes]). */
internal fun DrawScope.dayLine(pal: BoardPalette, x: Float, h: Float) {
  val k = density
  for ((a, b) in dashes(0f, h, 3f, 3f)) drawLine(pal.hollow, Offset(x * k, a * k), Offset(x * k, b * k), strokeWidth = 1f * k)
}

// ------------------------------------------------------------------------------------------------------------ the hours

/** What the hours strip draws, worked out once: the slots, the sky, the light and its peaks, the rain, the storms, the heights. */
internal class HourPlan(p: PointNow, now: Long, val strip: HomeBoard.HourStrip, val cw: Float) {
  val offsetS = p.utcOffsetS
  val slots = strip.slots
  val n = slots.size
  val wa = cw * n
  val l = strip.step * 3600L
  val t0 = slots[0].ts
  val hasP = slots.any { it.chance != null }
  val sky = HomeBoard.skyHours(p, now)
  val lit = HomeBoard.hourLight(sky, t0, n * strip.step)
  val peaks = HomeBoard.lightPeaks(lit, offsetS)
  val hasC = slots.any { x -> (0 until strip.step).any { j -> sky[x.ts + j * 3600L]?.clouds == true } }
  val dC = if (hasC) CLOUD_ROWS else 0f
  val dL = if (lit.size > 2) LIGHT_ROWS else 0f
  val d = dC + if (dL > 0) dL - 4 else 0f
  val height = (if (hasP) 198f else 184f) + d
  val yWind = (if (hasP) 150f else 136f) + d
  val top = maxOf(60.0, lit.maxOfOrNull { HomeBoard.clearSky(p, it.t, it.t + 3600) } ?: 0.0)
  val rain = HomeBoard.rainSteps(p, now)
  val storms = HomeBoard.stormByHour(p, now)

  /** The bolts drawn, at the top right of their column: the index of each stormy slot and its level ([boltsOf]). */
  val bolts: List<Pair<Int, Int>> = boltsOf(slots.map { HomeBoard.stormLevel(storms, it.ts, it.ts + l) })
  val newDay = slots.mapIndexed { i, x -> i > 0 && HomeBoard.localDay(x.ts, offsetS) != HomeBoard.localDay(slots[i - 1].ts, offsetS) }
}

/** The hours strip, the whole of it (the scroll shows [HourPlan.strip] `shown` slots of it). */
internal fun DrawScope.drawHourStrip(m: TextMeasurer, h: HourPlan, pal: BoardPalette, highlightFirst: Boolean = true, icons: IconStyle = FamilyIcons.style) {
  val k = density
  val list = h.slots
  val cw = h.cw
  val height = h.height
  list.forEachIndexed { i, x -> column(pal, cw * i, cw, height, pal.glow(x.sun, x.day, height * k), highlightFirst && i == 0, 9f) }
  h.newDay.forEachIndexed { i, d -> if (d) dayLine(pal, cw * i, height) }
  list.forEachIndexed { i, x -> familyIcon(x.kind, cw * (i + 0.5f) * k, 14f * k, 24f * k, pal, icons) }
  h.bolts.forEach { (i, r) -> cardBolt(cw * (i + 1) - 15, 3f, 13f, stormColour(pal, r)) }
  // The clouds: an hour at its place in its slot, 4 px off the sides of the column, as the rain.
  if (h.dC > 0) {
    list.forEachIndexed { i, x ->
      val lo = cw * i + 4
      val hw = (cw - 8) / h.strip.step
      for (j in 0 until h.strip.step) h.sky[x.ts + j * 3600L]?.let { cloudStrokes(pal, lo + (j + 0.5f) * hw, hw, 28f, it) }
    }
  }
  // The curve: at least 4 °C from top to bottom, so that 2° never looks like a fall; its scale over all the hours.
  val temps = list.map { it.temp }
  val mn = temps.min()
  val mx = temps.max()
  val amp = maxOf(4.0, mx - mn)
  val low = (mn + mx) / 2 - amp / 2
  val yRel = temps.map { (66 - (it - low) / amp * 44).toFloat() }
  val pts = yRel.mapIndexed { i, y -> Offset(cw * (i + 0.5f) * k, (26 + h.dC + y) * k) }
  drawPath(smoothPath(pts), tempBrush(pal, temps, h.wa * k), style = Stroke(4f * k, cap = StrokeCap.Round))
  // Each figure made to read where it is written, on the glow of its column ([hourFigures]).
  for (f in hourFigures(pal, list, pts.map { it / k }, height, 13f, 19f) { textWidth(m, AnnotatedString(it), 13f, FontWeight.Bold) }) label(m, f.text, f.x * k, f.top, f.size, f.ink, lineHeight = 1.2f)
  // The light: its band reaches 4 px into the top of the zone of the rain.
  if (h.dL > 0) {
    val yL = 94 + h.dC
    val hb = h.dL + 6
    val xy = lightLine(pal, h.lit.map { ((it.t + 1800 - h.t0).toFloat() / h.l) * cw to it.v }, h.top, yL + 2, hb, h.wa, h.peaks)
    h.peaks.forEach { i ->
      val left = (xy[i].x / k - 28).coerceIn(0f, maxOf(0f, h.wa - 56))
      label(m, "${HomeBoard.fmt(h.lit[i].v)} W/m²", (left + 28) * k, xy[i].y / k - 13, 9.5f, pal.glowSun, lineHeight = 1.2f)
    }
  }
  // The rain: each step in the slot it falls in, 4 px off the sides of its column; the quarter hour under way from its start.
  val zone = 30f
  val yR = 104 + h.d
  for (b in h.rain) {
    if (b.to <= h.t0 || b.from >= h.t0 + h.n * h.l || !(b.r >= 0.1)) continue
    val i = ((maxOf(b.from, h.t0) - h.t0) / h.l).toInt()
    val lo = cw * i + 4
    val hi = cw * (i + 1) - 4
    val s0 = h.t0 + i * h.l
    fun at(t: Long) = lo + ((t - s0).toFloat() / h.l).coerceIn(0f, 1f) * (hi - lo)
    val x0 = at(maxOf(b.start, s0))
    val x1 = at(b.to)
    val bw = x1 - x0 - if (x1 - x0 > 3) 1f else 0.4f
    if (bw > 0.3f) rainColumn(pal, x0 + 0.5f, bw, HomeBoard.rainHeight(b.r, zone), yR, zone, b.r)
  }
  if (h.hasP) list.forEachIndexed { i, x -> x.chance?.let { label(m, "${HomeBoard.fmt(it)} %", cw * (i + 0.5f) * k, 136 + h.d, 10f, pal.t3, FontWeight.Medium) } }
  // The wind in the colour of its step, grey under the first: its arrow and speed, a gust of 60 km/h or more under it in its own.
  list.forEachIndexed { i, x ->
    val cx = cw * (i + 0.5f) * k
    val ink = windInk(pal, x.wind) ?: return@forEachIndexed
    val speed = m.measure(ink.text, TextStyle(color = ink.colour, fontSize = 12f.dp.toSp(), fontWeight = FontWeight.Bold))
    val arrow = if (x.deg != null) 13f * k else 0f
    val left = cx - (arrow + speed.size.width) / 2
    val mid = (h.yWind + 7.5f) * k
    if (x.deg != null) windArrow(left + 5.5f * k, mid, 11f * k, x.deg, ink.arrow)
    drawText(speed, topLeft = Offset(left + arrow, mid - speed.size.height / 2f))
    x.gust?.takeIf { it >= 60 }?.let { label(m, Units.windFigure(it), cx, h.yWind + 15f, 10f, gustInk(pal, it, "").colour, FontWeight.Bold, 1.25f) }
  }
  // The hour; the first slot of a day says the day's name, after a dashed line.
  list.forEachIndexed { i, x ->
    val txt = if (h.newDay[i]) HomeBoard.dayName(HomeBoard.localDay(x.ts, h.offsetS)) else HomeBoard.hourOnly(x.ts, h.offsetS)
    label(m, txt, cw * (i + 0.5f) * k, height - 17, 11f, if (h.newDay[i]) pal.text else if (highlightFirst && i == 0) pal.accent else pal.t2)
  }
}

// ------------------------------------------------------------------------------------------------------------- the days

/** What the days strip draws, worked out once. */
internal class DayPlan(p: PointNow, now: Long, val days: List<HomeBoard.DayColumn>, val cw: Float, all: List<HomeBoard.DayColumn> = days) {
  /**
   * The one curve of the hours ([DayCurve]) of the columns this plan shows: the series is worked out over [all] (a widget cuts
   * the days in slices, the curve must stay the same in each), [first] is the rank of the first column in it. Null where it
   * has no line to draw here: the plan keeps the two curves.
   */
  val first = all.indexOfFirst { it.date == days[0].date }.coerceAtLeast(0)
  val curve: DayCurve.Series? = CurveFrame.usable(DayCurve.prepare(p, all, now), first, days.size)

  val n = days.size
  val wa = cw * n
  val tight = cw < 50
  val offsetS = p.utcOffsetS
  val rain = HomeBoard.rainAhead(p, now).let { steps -> days.map { HomeBoard.dayRainBins(p, it.date, steps) } }
  private val sky = HomeBoard.skyHours(p, now)
  val bins = days.map { HomeBoard.daySky(p, now, it.date, sky) }

  /** The middle of the hour [hour] (0 to 24) of the day [i], 6 px off the sides of its column. */
  fun xIn(i: Int, hour: Double): Float = cw * i + 6 + (hour / 24).toFloat() * (cw - 12)

  val lit = days.indices.flatMap { i -> bins[i].mapNotNull { b -> b.sky.sw?.let { Triple(xIn(i, b.k * 3 + 1.5), it, b.a) } } }
  val hasC = bins.any { b -> b.any { it.sky.clouds } }
  val dC = if (hasC) CLOUD_ROWS else 0f
  val dL = if (lit.size > 2) LIGHT_ROWS else 0f
  val d = dC + if (dL > 0) dL - 2 else 0f
  val hasG = days.any { it.gust != null }
  val height = 235f + (if (hasG) 16f else 0f) + d
  val top = maxOf(60.0, lit.maxOfOrNull { HomeBoard.clearSky(p, it.third, it.third + 10_800) } ?: 0.0)

  /** The scale of the temperatures of the days ([HomeBoard.dayScale]) and the height of a temperature on the strip. */
  val scale = HomeBoard.dayScale(days, curve, first)

  fun yOf(t: Double): Float = (150 - (t - scale.first) / (scale.second - scale.first) * 76 + dC).toFloat()

  /** The window of the one curve of the hours over the days, where it crosses one at least. */
  val frame: CurveFrame? = curve?.let { CurveFrame(it, first, days.size, cw, ::yOf, yOf(scale.second) - 24, yOf(scale.first) + 22) }?.takeIf { it.cols > 0 }

  /**
   * The figures of the days and the line of 0 °C ([dayFigures]): 15 and 13 px, the highest 26 px over its point, each made to read
   * on the glow of its column, the night and the veil over it ([daysInk]), as drawn. [width]: the width of a text.
   */
  fun figures(pal: BoardPalette, width: (String, Boolean) -> Float): DayFigures = dayFigures(pal, days, cw, wa, ::yOf, frame, 15f, 13f, 26f, false, daysInk(pal, days, cw, height), width)
}

/** The days strip, the whole of it. */
internal fun DrawScope.drawDayStrip(m: TextMeasurer, h: DayPlan, pal: BoardPalette, highlightFirst: Boolean = true, icons: IconStyle = FamilyIcons.style) {
  val k = density
  val days = h.days
  val cw = h.cw
  val height = h.height
  val frame = h.frame
  days.forEachIndexed { i, d -> column(pal, cw * i, cw, height, pal.glow(d.sun, true, height * k), highlightFirst && i == 0, 10f) }
  frame?.let { drawNights(pal, it) }
  days.forEachIndexed { i, d ->
    val cx = cw * (i + 0.5f) * k
    label(m, if ((highlightFirst && i == 0) || h.tight) d.nameShort else d.name, cx, 3f, 13f, if (highlightFirst && i == 0) pal.accent else pal.text)
    familyIcon(d.kind, cx, (3 + 15.2f + 1 + 15) * k, 30f * k, pal, icons)
  }
  // The clouds: a bin of 3 hours at its place in the day, 6 px off the sides of the column.
  if (h.dC > 0) h.bins.forEachIndexed { i, list -> list.forEach { b -> cloudStrokes(pal, h.xIn(i, b.k * 3 + 1.5), (cw - 12) / 8, 50f, b.sky) } }
  // Each figure made to read where it is written: on the glow of its column, the night and the veil over it ([daysInk]).
  drawTemps(m, pal, days, cw, h.wa, height, h::yOf, frame, h.figures(pal, figureWidths(m)))
  // The light: its band reaches 2 px into the top of the zone of the rain.
  if (h.dL > 0) lightLine(pal, h.lit.map { it.first to it.second }, h.top, 173 + h.dC + 2, h.dL - 1, h.wa)
  // The rain: a bin of 3 hours at its place in the day, over the hours it knows; a day the answer gives no hour of writes its amount.
  val zone = 24f
  val yR = 176 + h.d
  days.forEachIndexed { i, d ->
    val r = h.rain[i]
    val cx = cw * (i + 0.5f)
    if (r != null) {
      for (b in r.bins) {
        val bh = HomeBoard.rainHeight(b.r, zone)
        val x0 = h.xIn(i, b.a)
        val bw = h.xIn(i, b.b) - x0 - if (h.xIn(i, b.b) - x0 > 4) 1f else 0.35f
        if (bh > 0 && bw > 0.3f) rainColumn(pal, x0, bw, bh, yR, zone, b.r)
      }
    } else {
      HomeBoard.dayRainText(d.rainMm)?.let { txt ->
        val wet = (d.rainMm ?: 0.0) >= 0.5
        val size = if (h.tight) 11f else 12f
        label(m, txt, cx * k, yR + 26 - size - 1, size, if (wet) pal.rainInk(d.rainPeak ?: 0.0) else pal.t3, lineHeight = 1f)
      }
    }
    // The strongest wind with its unit (its arrow only where there is room), the gust under it, each in the colour of its step.
    val roomy = d.windMax != null && cw >= (if (d.windMax >= 100) 66 else 58)
    val ink = windInk(pal, d.windMax)
    val wind = buildAnnotatedString {
      if (ink != null) {
        withStyle(SpanStyle(color = ink.colour, fontWeight = FontWeight.Bold)) { append(ink.text) }
        withStyle(SpanStyle(color = pal.t3, fontWeight = FontWeight.Medium, fontSize = (if (h.tight) 8f else 9f).dp.toSp())) { append(" ${Units.windUnit()}") }
      }
    }
    val size = 12f
    val r1 = m.measure(wind, TextStyle(fontSize = size.dp.toSp(), fontWeight = FontWeight.Bold), softWrap = false, maxLines = 1)
    val arrow = if (roomy && d.deg != null) 11f * k else 0f
    val left = cx * k - (arrow + r1.size.width) / 2
    val mid = (yR + 26 + 2 + 3 + 7) * k
    if (arrow > 0) windArrow(left + 4.5f * k, mid, 9f * k, d.deg!!, ink?.arrow ?: pal.t3)
    drawText(r1, topLeft = Offset(left + arrow, mid - r1.size.height / 2f))
    if (h.hasG && d.gust != null) {
      val gc = pal.stripTone(Step.Gust, d.gust)
      label(m, "${HomeBoard.gustsAbbr()} ${Units.windFigure(d.gust)}", cx * k, yR + 26 + 2 + 3 + 14 + 2, 10f, gc ?: pal.t3, if (gc != null) FontWeight.Bold else FontWeight.Medium)
    }
  }
}

// --------------------------------------------------------------------------------------------------- the blocks, scrolled

/**
 * A strip [wa] wide in a window [w] wide that scrolls sideways with a finger; a side that goes on past the window fades over
 * 14 px (the card's `.defil`, `fg`, `fd`).
 */
@Composable
internal fun ScrollStrip(w: Float, wa: Float, height: Float, cells: StripCells? = null, link: StripLink? = null, draw: DrawScope.() -> Unit) {
  ScrollStripBox(w, height, cells, link) { Canvas(Modifier.width(wa.dp).height(height.dp)) { draw() } }
}

/**
 * Keeps in a strip what is left of a sideways gesture once the strip is at its end: without it the pager of the places took the
 * rest, and one more swipe on the last hours showed another town. A strip that fits whole ([scrolls] false) keeps nothing: a
 * swipe on it changes the place, as on the rest of the page. The vertical part always goes on to the page.
 * The rest of a fling's steps is left alone: said to be taken, the fling went on unseen at the end of the strip and held the next
 * touch. The pager refuses those steps, which stops the fling there; what speed is left is kept here ([onPostFling]).
 */
internal class StripEdge(private val scrolls: () -> Boolean) : NestedScrollConnection {
  override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
    if (scrolls() && source == NestedScrollSource.UserInput) Offset(available.x, 0f) else Offset.Zero

  override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
    if (scrolls()) Velocity(available.x, 0f) else Velocity.Zero
}

/**
 * The columns of a strip as things to touch: how many, where each starts and how wide it is (dp), what a screen reader says of it
 * and what its touch opens. The strips are drawings: without them they are one mute picture.
 */
internal class StripCells(
  val count: Int,
  val left: (Int) -> Float,
  val width: (Int) -> Float,
  val label: (Int) -> String,
  /** Whether a touch on a column chooses it for the page ([StripLink.picks]) rather than opens something. */
  val picks: (Int) -> Boolean = { false },
  val open: (Int) -> Unit,
) {
  /** The columns seen in a window [w] wide scrolled to [at] (dp), one more on each side for a screen reader to move on to. */
  fun seen(at: Float, w: Float): IntRange {
    val first = (0 until count).firstOrNull { left(it) + width(it) > at } ?: return IntRange.EMPTY
    val last = (first until count).lastOrNull { left(it) < at + w } ?: first
    return maxOf(0, first - 1)..minOf(count - 1, last + 1)
  }

  companion object {
    /** Columns all [cw] wide. */
    fun even(count: Int, cw: Float, label: (Int) -> String, picks: (Int) -> Boolean = { false }, open: (Int) -> Unit) = StripCells(count, { cw * it }, { cw }, label, picks, open)
  }
}

/** The touches of [cells] over a strip scrolled by [state] in a window [w] wide: only the columns in sight are there. */
@Composable
private fun CellTouches(cells: StripCells, state: ScrollState, w: Float, height: Float) {
  val density = LocalDensity.current.density
  val seen by remember(cells, w, density) { derivedStateOf { cells.seen(state.value / density, w) } }
  for (i in seen) {
    key(i) {
      val picks by remember(cells) { derivedStateOf { cells.picks(i) } }
      val label = stringResource(if (picks) R.string.time_choose else LocalOpenWords.current)
      Box(
        Modifier.offset(x = cells.left(i).dp)
          .width(cells.width(i).dp)
          .height(height.dp)
          .clip(RoundedCornerShape(8.dp))
          .clickable(role = Role.Button, onClickLabel = label) { cells.open(i) }
          .semantics { contentDescription = cells.label(i) }
      )
    }
  }
}

/**
 * The window of [ScrollStrip] around any [content] (the drawn sky stacks its canvases in it), which gets the scroll: where the
 * window is over the strip. [cells]: its columns to touch, over it; none, a strip that only scrolls. [link]: the instant of the page
 * the strip follows and moves, its column outlined; the whole strip pale once it stops before that instant.
 */
@Composable
internal fun ScrollStripBox(w: Float, height: Float, cells: StripCells? = null, link: StripLink? = null, content: @Composable (ScrollState) -> Unit) {
  val state = rememberScrollState()
  val sight = remember { StripSight() }
  if (link != null) FollowMoment(state, link, sight)
  val edge = remember(state) { StripEdge { state.maxValue > 0 } }
  Box(
    Modifier.width(w.dp)
      .height(height.dp)
      .then(if (link != null) Modifier.onGloballyPositioned { sight.at = it } else Modifier)
      .graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
        alpha = if (link?.beyond() == true) PALE else 1f
      }
      .drawWithContent {
        drawContent()
        val fade = 14.dp.toPx()
        if (state.value > 1) {
          drawRect(Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = fade), size = Size(fade, size.height), blendMode = BlendMode.DstIn)
        }
        if (state.value < state.maxValue - 1) {
          drawRect(
            Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - fade, endX = size.width),
            topLeft = Offset(size.width - fade, 0f),
            size = Size(fade, size.height),
            blendMode = BlendMode.DstIn,
          )
        }
      }
      .nestedScroll(edge)
      .horizontalScroll(state)
  ) {
    // The drawing in a layer of its own: the outline that moves over it, and the cells that come in sight, do not draw it again.
    Box(Modifier.graphicsLayer()) { content(state) }
    if (link != null) ChosenColumn(link, BoardPalette.current, Modifier.matchParentSize())
    if (cells != null) CellTouches(cells, state, w, height)
  }
}

/** The hours from now: the title (« 72 h · par 2 h ») and the glow's legend, then the strip, 24 hours in view. */
@Composable
internal fun HourStripBlock(p: PointNow, now: Long, w: Float, pal: BoardPalette) {
  val strip = remember(p, now, w) { HomeBoard.hourStrip(p, now, w) } ?: return
  val plan = remember(strip, p, now) { HourPlan(p, now, strip, w / strip.shown) }
  val measurer = rememberTextMeasurer()
  val hours = plan.n * strip.step
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    SectionHeader(HomeBoard.hoursTitle(hours, strip.step, ' '), pal) { GlowLegend(pal) }
    ScrollStrip(w, plan.wa, plan.height) { drawHourStrip(measurer, plan, pal) }
  }
}

/**
 * The days: the title and the scale of the rain on one line (the title without « max et min » where they do not fit beside each
 * other, then the scale tighter, as the card measures it), then the strip, 7 days in view. Where the one curve of the hours is
 * drawn ([DayPlan.curve]) the title never says « max et min »: the curve has no highest and lowest of the day to name.
 */
@Composable
internal fun DayStripBlock(p: PointNow, now: Long, w: Float, pal: BoardPalette) {
  val days = remember(p, now) { HomeBoard.days(p, now, 14) }.takeIf { it.size >= 2 } ?: return
  val plan = remember(days, p, now, w) { DayPlan(p, now, days, w / minOf(days.size, 7)) }
  val measurer = rememberTextMeasurer()
  val density = androidx.compose.ui.platform.LocalDensity.current
  val maxMin = plan.curve == null
  val level =
    remember(w, days.size, maxMin) {
      fun width(text: String, size: Float, weight: FontWeight, spacing: Float = 0f) =
        measurer.measure(text, TextStyle(fontSize = with(density) { size.dp.toSp() }, fontWeight = weight, letterSpacing = spacing.em), softWrap = false).size.width / density.density
      val scale = { tight: Boolean -> RAIN_RGB.size * 9f + (RAIN_RGB.size - 1) * (if (tight) 1f else 2f) + scaleLabels().sumOf { width(it, 10f, FontWeight.Normal).toDouble() }.toFloat() + 5 * (if (tight) 2f else 3f) + width("mm/h", 10f, FontWeight.Normal) + 3 }
      val full = width(HomeBoard.daysTitle(days.size, true, ' ').uppercase(Locale.FRENCH), 11f, FontWeight.Bold, 0.06f)
      val short = width(HomeBoard.daysTitle(days.size, false, ' ').uppercase(Locale.FRENCH), 11f, FontWeight.Bold, 0.06f)
      when {
        w < 352 -> if (short + 10 + scale(false) <= w) 1 else 2
        maxMin && full + 10 + scale(false) <= w -> 0
        short + 10 + scale(false) <= w -> 1
        else -> 2
      }
    }
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    SectionHeader(HomeBoard.daysTitle(days.size, level == 0 && maxMin, ' '), pal) { RainScale(pal, level >= 2) }
    ScrollStrip(w, plan.wa, plan.height) { drawDayStrip(measurer, plan, pal) }
  }
}

/** Every other bound of the scale written, and the last with « + » (« 0,1 », « 1 », « 4 », « 16 », « 32+ »). */
internal fun scaleLabels(): List<String> =
  HomeBoard.RAIN_SCALE.toList().mapIndexedNotNull { i, v ->
    val last = i == HomeBoard.RAIN_SCALE.size - 1
    if (i % 2 == 0 || last) (if (last) "${HomeBoard.fmt(v)}+" else HomeBoard.fmt(v, if (v < 1) 1 else 0)) else null
  }

/**
 * The scale of the columns of rain, in the title of the days: a swatch per class ([colours]: the bars of the theme, or the drawn
 * sky's own), every other bound, the unit.
 */
@Composable
internal fun RainScale(pal: BoardPalette, tighter: Boolean, colours: List<Color> = rainBars(pal.theme)) {
  val gap = if (tighter) 1.dp else 2.dp
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
    val labels = scaleLabels()
    var l = 0
    HomeBoard.RAIN_SCALE.forEachIndexed { i, _ ->
      Box(Modifier.size(9.dp).background(colours[i], RoundedCornerShape(2.dp)))
      if (i % 2 == 0 || i == HomeBoard.RAIN_SCALE.size - 1) {
        Text(labels[l++], color = pal.t4, fontSize = fs(10f), modifier = Modifier.padding(start = if (tighter) 1.dp else 1.dp, end = if (tighter) 1.dp else 2.dp), maxLines = 1)
      }
    }
    Text("mm/h", color = pal.t4, fontSize = fs(10f), modifier = Modifier.padding(start = 2.dp), maxLines = 1)
  }
}

/** « nuit ▬ soleil » (« night ▬ sun »): the legend of the glow. */
@Composable
internal fun GlowLegend(pal: BoardPalette) {
  val (night, sun) = HomeBoard.glowEnds()
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(night, color = pal.t4, fontSize = fs(10f), fontWeight = FontWeight.Medium)
    Box(
      Modifier.padding(horizontal = 6.dp).size(72.dp, 8.dp).background(
        Brush.horizontalGradient(0f to pal.glowNight.copy(alpha = 0.55f), 0.22f to pal.glowNight.copy(alpha = 0.55f), 0.3f to pal.glowCloud.copy(alpha = 0.45f), 1f to pal.glowSun.copy(alpha = 0.85f)),
        RoundedCornerShape(4.dp),
      ),
    )
    Text(sun, color = pal.t4, fontSize = fs(10f), fontWeight = FontWeight.Medium)
  }
}
