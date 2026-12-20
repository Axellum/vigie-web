package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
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
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.StripStyle
import fr.auxfilsdesidees.vigie.ui.curveTop
import fr.auxfilsdesidees.vigie.ui.smoothPath
import fr.auxfilsdesidees.vigie.ui.windArrow
import java.util.Locale

/*
 * The strips of the Accueil in the styles of the Home Assistant card since 2026-12-12 (vigie-api #270 to #275), each strip its
 * own style ([StripStyle]):
 * - « Nuages » (`clouds`), « less crowded, like Meridien »: an hour a column of 52 px or more (6 in view on a phone), 4 days
 *   in view, larger icons and figures, the hours of sunshine of each day under its icon and its amount of rain under its
 *   columns, so that a day without hours of rain never looks dry;
 * - « Classique » (`classic`): a tile for each hour and each day, its icon and its figures, no curve, as many in view.
 * The sizes are the card's px, in dp. The widgets keep the strips of 2026-12-01 (`HomeStrips.kt`).
 */

private const val NBSP = '\u00A0'

/** The tops of items of [heights] laid out from [top] to [bottom] with the room left shared evenly around them (CSS `space-evenly`). */
internal fun evenly(heights: List<Float>, top: Float, bottom: Float): List<Float> {
  val gap = maxOf(0f, (bottom - top - heights.sum()) / (heights.size + 1))
  var y = top + gap
  return heights.map { h -> y.also { y += h + gap } }
}

/** Lazy: an Android path, which the tests on the JVM never build. */
private val DROP by lazy { PathParser().parsePathString("M12 3 C12 3 5 11 5 15 a7 7 0 0 0 14 0 C19 11 12 3 12 3 Z").toPath() }

/** The card's `drop`: a drop of [s] px, its top left at ([x], [y]) (card px). */
internal fun DrawScope.dropGlyph(x: Float, y: Float, s: Float, colour: Color) {
  val k = density
  translate(x * k, y * k) { scale(s * k / 24, s * k / 24, Offset.Zero) { drawPath(DROP, colour) } }
}

/** The card's `sunDot`: a small sun of [s] px, its top left at ([x], [y]). */
private fun DrawScope.sunGlyph(x: Float, y: Float, s: Float, colour: Color) {
  val k = density
  val u = s * k / 24
  val c = Offset((x + s / 2) * k, (y + s / 2) * k)
  drawCircle(colour, 4.6f * u, c)
  for (a in 0 until 8) rotate(a * 45f, c) { drawLine(colour, Offset(c.x, c.y - 9.4f * u), Offset(c.x, c.y - 7f * u), 2.2f * u, StrokeCap.Round) }
}

/** The card's `flocon`: a snowflake of [s] px in strokes, its top left at ([x], [y]). */
private fun DrawScope.snowGlyph(x: Float, y: Float, s: Float, colour: Color, sw: Float) {
  val k = density
  val u = s * k / 24
  fun p(a: Float, b: Float) = Offset(x * k + a * u, y * k + b * u)
  listOf(p(12f, 3f) to p(12f, 21f), p(4.2f, 7.5f) to p(19.8f, 16.5f), p(4.2f, 16.5f) to p(19.8f, 7.5f)).forEach { (a, b) -> drawLine(colour, a, b, sw * u, StrokeCap.Round) }
}

private fun DrawScope.measured(m: TextMeasurer, text: AnnotatedString, sizePx: Float, colour: Color, weight: FontWeight = FontWeight.Bold) =
  m.measure(text, TextStyle(color = colour, fontSize = sizePx.dp.toSp(), fontWeight = weight), softWrap = false, maxLines = 1)

/**
 * A line centred on [cx] with its middle at [mid] (card px): an arrow of [arrow] px from [deg] (none when null), [gap] px, then
 * [text] in [sizePx] (its spans keep their own colours and sizes).
 */
private fun DrawScope.arrowLine(m: TextMeasurer, text: AnnotatedString, sizePx: Float, colour: Color, cx: Float, mid: Float, deg: Double?, arrow: Float, gap: Float, arrowColour: Color) {
  val k = density
  val r = measured(m, text, sizePx, colour)
  val a = if (deg != null) (arrow + gap) * k else 0f
  val left = cx * k - (a + r.size.width) / 2
  if (deg != null) windArrow(left + arrow / 2 * k, mid * k, arrow * k, deg, arrowColour)
  drawText(r, topLeft = Offset(left + a, mid * k - r.size.height / 2f))
}

/** The wind with its unit in small after it (« 28 km/h »): the speed in its colour ([WindInk]), the unit grey. */
private fun windText(pal: BoardPalette, w: WindInk, unitEm: Float): AnnotatedString = buildAnnotatedString {
  withStyle(SpanStyle(color = w.colour)) { append(w.text) }
  withStyle(SpanStyle(color = pal.t3, fontWeight = FontWeight.Medium, fontSize = unitEm.em)) { append(" km/h") }
}

/** The colour of the rain of a day: the class of the radar of its wettest hour [peak] (the first without one; the card's `dayRainTone`). */
internal fun dayRainTone(pal: BoardPalette, peak: Double?): Color = pal.stripTone(Step.Rain, maxOf(peak ?: 0.0, 0.1)) ?: pal.rainLight

// ------------------------------------------------------------------------------------------------------ clouds, hours

/** What the hours in « Nuages » draw, worked out once: the slots, the sky, the light and its peaks, the rain, the heights. */
internal class AiryHourPlan(p: PointNow, now: Long, val strip: HomeBoard.HourStrip, val cw: Float) {
  val offsetS = p.utcOffsetS
  val slots = strip.slots
  val n = slots.size
  val wa = cw * n
  val t0 = slots[0].ts
  val hasP = slots.any { it.chance != null }
  val sky = HomeBoard.skyHours(p, now)
  val lit = HomeBoard.hourLight(sky, t0, n)
  val peaks = HomeBoard.lightPeaks(lit, offsetS)
  val dC = if (slots.any { sky[it.ts]?.clouds == true }) CLOUD_ROWS else 0f
  val dL = if (lit.size > 2) LIGHT_ROWS else 0f
  val d = dC + if (dL > 0) dL - 4 else 0f
  val height = (if (hasP) 206f else 192f) + d
  val yWind = (if (hasP) 156f else 142f) + d
  val top = maxOf(60.0, lit.maxOfOrNull { HomeBoard.clearSky(p, it.t, it.t + 3600) } ?: 0.0)
  val rain = HomeBoard.rainSteps(p, now)

  /** The level of the storm of each slot, by the one rule ([HomeBoard.stormByHour]); 0 none. */
  val stormLevels: List<Int> = HomeBoard.stormByHour(p, now).let { m -> slots.map { HomeBoard.stormLevel(m, it.ts, it.ts + strip.step * 3600L) } }

  /** The bolts drawn, at the top right of their column: the index of each stormy slot and its level ([boltsOf]). */
  val bolts: List<Pair<Int, Int>> = boltsOf(stormLevels)
  val newDay = slots.mapIndexed { i, x -> i > 0 && HomeBoard.localDay(x.ts, offsetS) != HomeBoard.localDay(slots[i - 1].ts, offsetS) }

  /**
   * What each hour writes under its rain, each figure in the colour of its step (the card's of vigie-api #403): its chance of rain
   * from 30 %, its wind (left out when unknown, never a dash) and, from 60 km/h, its gust.
   */
  fun cells(pal: BoardPalette): List<StripCell> =
    slots.map { x ->
      StripCell(
        chance = x.chance?.let { Ink("${HomeBoard.fmt(it)}$NBSP%", pal.stripTone(Step.Chance, it) ?: pal.t3, false) },
        wind = windInk(pal, x.wind),
        gust = x.gust?.takeIf { it >= 60 }?.let { gustInk(pal, it, HomeBoard.fmt(it)) },
      )
    }

  /**
   * The curve of the temperatures and its figures, a figure [width] wide (15 px, bold): at least 4 °C from top to bottom, so that
   * 2° never looks like a fall; its scale over all the hours. Each figure 21 px over the curve, made to read where it is written,
   * on the glow of its column ([hourFigures], the card's `tempOnGlow`); the line of 0 °C, which gives way to the figures across it.
   */
  fun curve(pal: BoardPalette, width: (String) -> Float): HourCurve {
    val temps = slots.map { it.temp }
    val mn = temps.min()
    val mx = temps.max()
    val amp = maxOf(4.0, mx - mn)
    val low = (mn + mx) / 2 - amp / 2
    val pts = temps.mapIndexed { i, t -> Offset(cw * (i + 0.5f), (30 + dC + 66 - ((t - low) / amp * 44).toFloat())) }
    val figures = hourFigures(pal, slots, pts, height, 15f, 21f, width)
    return HourCurve(temps, pts, figures, freezeLayout(temps, (30 + dC + 66 + low / amp * 44).toFloat(), wa, figures.map { it.box }))
  }
}

/** The curve of the temperatures of the hours as drawn: its values, its points (dp), its figures, its line of 0 °C. */
internal class HourCurve(val temps: List<Double>, val pts: List<Offset>, val figures: List<Figure>, val freeze: FreezeLayout?)

/**
 * The hours in « Nuages » (the card's `hoursBlock` of 2026-12-12): a column per hour, its icon (28 px), the clouds by level, the
 * temperature curve and its figures (15 px), the dotted line of the light and its peaks, the rain in small columns, its chance,
 * the wind (13 px) and a strong gust, the hour (13 px); the first hour of a day says the day's name, after a dashed line.
 */
internal fun DrawScope.drawAiryHours(m: TextMeasurer, h: AiryHourPlan, pal: BoardPalette) {
  val k = density
  val list = h.slots
  val cw = h.cw
  val height = h.height
  list.forEachIndexed { i, x -> column(pal, cw * i, cw, height, pal.glow(x.sun, x.day, height * k), i == 0, 9f, 2f) }
  h.newDay.forEachIndexed { i, d -> if (d) dayLine(pal, cw * i - 0.5f, height) }
  list.forEachIndexed { i, x -> familyIcon(x.kind, cw * (i + 0.5f) * k, 16f * k, 28f * k, pal) }
  h.bolts.forEach { (i, r) -> cardBolt(cw * (i + 1) - 15, 3f, 13f, stormColour(pal, r)) }
  // The clouds: an hour across its column, 4 px off its sides, as the rain.
  if (h.dC > 0) list.forEachIndexed { i, x -> h.sky[x.ts]?.let { cloudStrokes(pal, cw * i + cw / 2, cw - 8, 32f, it) } }
  // The curve, its figures and its line of 0 °C, as the plan lays them out ([AiryHourPlan.curve]).
  val c = h.curve(pal) { textWidth(m, AnnotatedString(it), 15f, FontWeight.Bold) }
  drawFreeze(m, pal, c.freeze)
  drawPath(smoothPath(c.pts.map { it * k }), tempBrush(pal, c.temps, h.wa * k), style = Stroke(4f * k, cap = StrokeCap.Round))
  for (f in c.figures) label(m, f.text, f.x * k, f.top, f.size, f.ink, lineHeight = 1.2f)
  // The light: its band reaches 4 px into the top of the zone of the rain; the peak of each day written.
  if (h.dL > 0) {
    val xy = lightLine(pal, h.lit.map { ((it.t + 1800 - h.t0).toFloat() / 3600) * cw to it.v }, h.top, 98 + h.dC + 2, h.dL + 6, h.wa, h.peaks)
    h.peaks.forEach { i ->
      val left = (xy[i].x / k - 28).coerceIn(0f, maxOf(0f, h.wa - 56))
      label(m, "${HomeBoard.fmt(h.lit[i].v)}${NBSP}W/m²", (left + 28) * k, xy[i].y / k - 13, 9.5f, pal.glowSun, lineHeight = 1.2f)
    }
  }
  // The rain: each step in the hour it falls in, 4 px off the sides of its column; the quarter hour under way from its start.
  val zone = 30f
  val yR = 108 + h.d
  for (b in h.rain) {
    if (b.to <= h.t0 || b.from >= h.t0 + h.n * 3600L || !(b.r >= 0.1)) continue
    val i = ((maxOf(b.from, h.t0) - h.t0) / 3600).toInt()
    val lo = cw * i + 4
    val hi = cw * (i + 1) - 4
    val s0 = h.t0 + i * 3600L
    fun at(t: Long) = lo + ((t - s0).toFloat() / 3600).coerceIn(0f, 1f) * (hi - lo)
    val x0 = at(maxOf(b.start, s0))
    val x1 = at(b.to)
    val bw = x1 - x0 - if (x1 - x0 > 3) 1f else 0.4f
    if (bw > 0.3f) rainColumn(x0 + 0.5f, bw, HomeBoard.rainHeight(b.r, zone), yR, zone, b.r)
  }
  // The chance, the wind and its arrow, a strong gust under it: each in the colour of its step ([AiryHourPlan.cells]).
  h.cells(pal).forEachIndexed { i, c ->
    val cx = cw * (i + 0.5f)
    if (h.hasP) c.chance?.let { label(m, it.text, cx * k, 140 + h.d, 10f, it.colour, FontWeight.Normal) }
    c.wind?.let { arrowLine(m, AnnotatedString(it.text), 13f, it.colour, cx, h.yWind + 13 * 1.25f / 2, list[i].deg, 11f, 2f, it.arrow) }
    c.gust?.let { label(m, it.text, cx * k, h.yWind + 13 * 1.25f, 11f, it.colour, FontWeight.Bold, 1.25f) }
  }
  list.forEachIndexed { i, x ->
    val txt = if (h.newDay[i]) HomeBoard.dayName(HomeBoard.localDay(x.ts, h.offsetS)) else HomeBoard.hourOnly(x.ts, h.offsetS)
    label(m, txt, cw * (i + 0.5f) * k, height - 19, 13f, if (h.newDay[i]) pal.text else if (i == 0) pal.accent else pal.t2)
  }
}

// ------------------------------------------------------------------------------------------------------- clouds, days

/** What the days in « Nuages » draw, worked out once. */
internal class AiryDayPlan(p: PointNow, now: Long, val days: List<HomeBoard.DayColumn>, val cw: Float) {
  val curve: DayCurve.Series? = CurveFrame.usable(DayCurve.prepare(p, days, now), 0, days.size)
  val n = days.size
  val wa = cw * n
  val tight = cw < 50
  val rain = HomeBoard.rainAhead(p, now).let { steps -> days.map { HomeBoard.dayRainBins(p, it.date, steps) } }
  private val sky = HomeBoard.skyHours(p, now)
  val bins = days.map { HomeBoard.daySky(p, now, it.date, sky) }

  /** The level of the storm of each day ([HomeBoard.stormOfDay]), for the bolt after its name; 0 none. */
  val storms: List<Int> = stormsOfDays(p, now, days)

  /** The level of the bolt after the name of each day ([dayBoltOf]): null, none. */
  val dayBolts: List<Int?> = storms.map(::dayBoltOf)

  /** The middle of the hour [hour] (0 to 24) of the day [i], 6 px off the sides of its column. */
  fun xIn(i: Int, hour: Double): Float = cw * i + 6 + (hour / 24).toFloat() * (cw - 12)

  val lit = days.indices.flatMap { i -> bins[i].mapNotNull { b -> b.sky.sw?.let { Triple(xIn(i, b.k * 3 + 1.5), it, b.a) } } }
  val dC = if (bins.any { b -> b.any { it.sky.clouds } }) CLOUD_ROWS else 0f
  val dL = if (lit.size > 2) LIGHT_ROWS else 0f
  val d = dC + if (dL > 0) dL - 2 else 0f

  /** The line of sunshine under the icons and the line of the amounts under the rain, where a day has one. */
  val sh = if (days.any { it.sunshineH != null }) 15f else 0f
  val am = if (days.any { it.rainMm != null }) 16f else 0f
  val hasG = days.any { it.gust != null }
  val height = 241f + sh + am + (if (hasG) 16f else 0f) + d
  val top = maxOf(60.0, lit.maxOfOrNull { HomeBoard.clearSky(p, it.third, it.third + 10_800) } ?: 0.0)

  /** The wettest hour of each day ([HomeBoard.dayRainPeaks]): the class of the radar its rain is written in. */
  val rainPeaks: List<Double?> = HomeBoard.dayRainPeaks(p, now, days)

  /** The middle of the line of sunshine, under the name (15 px) and the icon (34 px), 1 px apart (the card's `.ds`). */
  val sunMid = 3 + 15f * 1.17f + 1 + 34 + 1 + 7

  /**
   * The colour of the line of sunshine of day [i]: the colour of its step (the text's under the first, the faintest for none),
   * made to read on the paint of its column where it is written, 2 px above and below its 14 px (the card's `inkOnGlow`): on the
   * gold top of a sunny column it fell to 2.9:1 on the card and to 1.6:1 in the light theme of the app (the review of 2026-12-20).
   */
  fun sunInk(pal: BoardPalette, i: Int): Color {
    val s = days[i].sunshineH
    val tone = if (s != null && s >= 0.05) pal.stripTone(Step.Sun, s) ?: pal.t3 else pal.t4
    return pal.inkOnGlow(tone, listOf(pal.glowPaint(days[i].sun, true)), sunMid - 9, sunMid + 9, height)
  }

  /**
   * What each day writes besides its name, its icon and its temperatures, each figure in the colour of its step (the card's of
   * vigie-api #403): its hours of sunshine ([sunInk]), its rain in the class of its wettest hour (« sec » under 0.5 mm), its
   * strongest wind (left out when unknown) and its gusts.
   */
  fun cells(pal: BoardPalette): List<StripCell> =
    days.mapIndexed { i, d ->
      StripCell(
        sun = d.sunshineH?.let { Ink(HomeBoard.sunHoursText(it, tight), sunInk(pal, i)) },
        rain = d.rainMm?.let { mm -> if (mm >= 0.5) Ink(HomeBoard.dayRainText(mm)!!, dayRainTone(pal, rainPeaks[i])) else Ink(HomeBoard.dryWord(), pal.t3) },
        wind = windInk(pal, d.windMax),
        gust = d.gust?.takeIf { hasG }?.let { gustInk(pal, it, "${HomeBoard.gustsAbbr()}$NBSP${HomeBoard.fmt(it)}") },
      )
    }

  /** The scale of the temperatures: the curve from 80 to 156 px (under the clouds and the line of sunshine). */
  private val scale = HomeBoard.dayScale(days, curve, 0)

  fun yOf(t: Double): Float = (156 - (t - scale.first) / (scale.second - scale.first) * 76 + dC + sh).toFloat()

  /** The window of the one curve of the hours over the days, where it crosses one at least. */
  val frame: CurveFrame? = curve?.let { CurveFrame(it, 0, days.size, cw, ::yOf, 56 + dC + sh, 176 + dC + sh) }?.takeIf { it.cols > 0 }

  /**
   * The figures of the days and the line of 0 °C ([dayFigures]): 16 and 14 px, the highest 27 px over its point, each made to read
   * where it is written, on the glow of its column, the night and the veil over it ([daysInk], the card's `tempOnGlow`); a figure
   * written across the edge of a day (the curve goes on from one day to the next) reads on the columns of both.
   */
  fun figures(pal: BoardPalette, width: (String, Boolean) -> Float): DayFigures = dayFigures(pal, days, cw, wa, ::yOf, frame, 16f, 14f, 27f, true, daysInk(pal, days, cw, height), width)
}

/**
 * The days in « Nuages » (the card's `daysBlock` of 2026-12-12): a column per day tinted by its sun, its name (15 px), icon
 * (34 px) and hours of sunshine, the clouds by level, the one curve of the hours (or the highest and lowest, 16 and 14 px), the
 * light, the rain by 3 hours and its amount, the strongest wind with its unit and the gusts under it.
 */
internal fun DrawScope.drawAiryDays(m: TextMeasurer, h: AiryDayPlan, pal: BoardPalette) {
  val k = density
  val days = h.days
  val cw = h.cw
  val height = h.height
  val frame = h.frame
  days.forEachIndexed { i, d -> column(pal, cw * i, cw, height, pal.glow(d.sun, true, height * k), i == 0, 10f, 2f) }
  frame?.let { drawNights(pal, it) }
  val nameH = 15f * 1.17f
  val cells = h.cells(pal)
  days.forEachIndexed { i, d ->
    val cx = cw * (i + 0.5f)
    nameWithBolt(m, if (i == 0 || h.tight) d.nameShort else d.name, cx * k, 3f, 15f, if (i == 0) pal.accent else pal.text, h.dayBolts[i]?.let { stormColour(pal, it) })
    familyIcon(d.kind, cx * k, (3 + nameH + 1 + 17) * k, 34f * k, pal)
    // The card's `.ds`: a line of 14 px under the icon (1 px apart), a dot of 6 px, 3 px, the hours in 12 px semi-bold.
    val sun = cells[i].sun
    if (h.sh > 0 && sun != null) {
      val r = measured(m, AnnotatedString(sun.text), 12f, sun.colour, FontWeight.SemiBold)
      val left = cx * k - (9 * k + r.size.width) / 2
      val mid = h.sunMid * k
      drawCircle(sun.colour, 3f * k, Offset(left + 3f * k, mid))
      drawText(r, topLeft = Offset(left + 9 * k, mid - r.size.height / 2f))
    }
  }
  // The clouds: a bin of 3 hours at its place in the day, 6 px off the sides of the column, under the line of sunshine.
  if (h.dC > 0) h.bins.forEachIndexed { i, list -> list.forEach { b -> cloudStrokes(pal, h.xIn(i, b.k * 3 + 1.5), (cw - 12) / 8, 56 + h.sh, b.sky) } }
  // Each figure made to read where it is written: on the glow of its column, the night and the veil over it (`tempOnGlow`); a
  // figure written across the edge of a day (the curve goes on from one day to the next) reads on the columns of both.
  drawTemps(m, pal, days, cw, h.wa, height, h::yOf, frame, h.figures(pal, figureWidths(m, 16f, 14f)))
  // The light: its band reaches 2 px into the top of the zone of the rain.
  if (h.dL > 0) lightLine(pal, h.lit.map { it.first to it.second }, h.top, 179 + h.dC + h.sh + 2, h.dL - 1, h.wa)
  // The rain: a bin of 3 hours at its place in the day, over the hours it knows; then its amount, the wind and the gusts.
  val zone = 24f
  val yR = 182 + h.d + h.sh
  days.forEachIndexed { i, d ->
    h.rain[i]?.let { r ->
      for (b in r.bins) {
        val bh = HomeBoard.rainHeight(b.r, zone)
        val x0 = h.xIn(i, b.a)
        val bw = h.xIn(i, b.b) - x0 - if (h.xIn(i, b.b) - x0 > 4) 1f else 0.35f
        if (bh > 0 && bw > 0.3f) rainColumn(x0, bw, bh, yR, zone, b.r)
      }
    }
    val cx = cw * (i + 0.5f)
    val c = cells[i]
    var y = yR + 26 + 2
    if (h.am > 0) {
      c.rain?.let { label(m, it.text, cx * k, y, 13f, it.colour, lineHeight = 1f) }
      y += 14 + 2
    }
    y += 3
    val w = d.windMax
    c.wind?.let {
      val roomy = cw >= (if (w!! >= 100) 66 else 58)
      arrowLine(m, windText(pal, it, if (h.tight) 8f / 13 else 9f / 13), 13f, it.colour, cx, y + 13 * 1.17f / 2, if (roomy) d.deg else null, 9f, 2f, it.arrow)
    }
    c.gust?.let { label(m, it.text, cx * k, y + 13 * 1.17f + 2, 10f, it.colour, if (it.bold) FontWeight.Bold else FontWeight.Normal, 1.4f) }
  }
}

// ----------------------------------------------------------------------------------------------------- classic, hours

/** What the hours in « Classique » draw: the slots, the line of the gusts (from 40 km/h), the storms. */
internal class ClassicHourPlan(p: PointNow, now: Long, val strip: HomeBoard.HourStrip, val cw: Float) {
  val offsetS = p.utcOffsetS
  val slots = strip.slots
  val n = slots.size
  val wa = cw * n
  val hasG = slots.any { (it.gust ?: 0.0) >= 40 }
  val height = if (hasG) 152f else 138f

  /** The level of the storm of each slot, by the one rule ([HomeBoard.stormByHour]); 0 none. */
  val stormLevels: List<Int> = HomeBoard.stormByHour(p, now).let { m -> slots.map { HomeBoard.stormLevel(m, it.ts, it.ts + strip.step * 3600L) } }

  /** The bolts drawn, at the top right of their column: the index of each stormy slot and its level ([boltsOf]). */
  val bolts: List<Pair<Int, Int>> = boltsOf(stormLevels)
  val newDay = slots.mapIndexed { i, x -> i > 0 && HomeBoard.localDay(x.ts, offsetS) != HomeBoard.localDay(slots[i - 1].ts, offsetS) }

  /**
   * What each hour writes under its temperature, each figure in the colour of its step (the card's of vigie-api #403): its rain
   * from 0.1 mm in the classes of the radar, else its chance from 10 % (coloured from 30 %), its wind (left out when unknown, never
   * a dash), its gust from 40 km/h.
   */
  fun cells(pal: BoardPalette): List<StripCell> =
    slots.map { x ->
      val mm = x.mm
      val wet = mm != null && mm >= 0.1
      StripCell(
        rain = if (wet) Ink(HomeBoard.fmt(mm, if (mm < 9.95) 1 else 0), pal.stripTone(Step.Rain, mm) ?: pal.rainLight) else null,
        chance = x.chance?.takeIf { !wet && it >= 10 }?.let { Ink("${HomeBoard.fmt(it)}$NBSP%", pal.stripTone(Step.Chance, it) ?: pal.t3) },
        wind = windInk(pal, x.wind),
        gust = x.gust?.takeIf { hasG && it >= 40 }?.let { gustInk(pal, it, "${HomeBoard.gustsAbbr()}$NBSP${HomeBoard.fmt(it)}") },
      )
    }
}

/** The level of the storm of each of [days] at the place ([HomeBoard.stormOfDay]); 0 none. */
internal fun stormsOfDays(p: PointNow, now: Long, days: List<HomeBoard.DayColumn>): List<Int> {
  val byHour = HomeBoard.stormByHour(p, now)
  return days.map { d -> HomeBoard.dayOf(d.date)?.let { HomeBoard.stormOfDay(byHour, it, p.utcOffsetS) } ?: 0 }
}

/** A tile's background: a little lighter than the card, a little blue at night (the card's `tileBg`). */
private fun tileBg(pal: BoardPalette, day: Boolean): Color = if (!day) pal.glowNight.copy(alpha = 0.14f) else pal.text.copy(alpha = 0.06f)

/**
 * The hours in « Classique » (the card's `hoursClassic`): the hour (the day's name at its first hour), the icon, the
 * temperature, the rain of the hour (its amount from 0.1 mm, else its chance from 10 %), the wind from where it comes, the gust
 * from 40 km/h (in its colour from 60), and the bolt of a storm.
 */
internal fun DrawScope.drawClassicHours(m: TextMeasurer, h: ClassicHourPlan, pal: BoardPalette) {
  val k = density
  val cw = h.cw
  val height = h.height
  h.slots.forEachIndexed { i, x -> column(pal, cw * i, cw, height, SolidColor(tileBg(pal, x.day)), i == 0, 10f, 2f) }
  h.newDay.forEachIndexed { i, d -> if (d) dayLine(pal, cw * i - 0.5f, height) }
  h.bolts.forEach { (i, r) -> cardBolt(cw * (i + 1) - 17, 24f, 12f, stormColour(pal, r)) }
  val tops = evenly(listOf(13 * 1.15f, 30f, 17 * 1.15f, 14f, 13 * 1.15f) + if (h.hasG) listOf(12f) else emptyList(), 5f, height - 5)
  val cells = h.cells(pal)
  h.slots.forEachIndexed { i, x ->
    val cx = cw * (i + 0.5f)
    val txt = if (h.newDay[i]) HomeBoard.dayName(HomeBoard.localDay(x.ts, h.offsetS)) else HomeBoard.hourOnly(x.ts, h.offsetS)
    label(m, txt, cx * k, tops[0], 13f, if (h.newDay[i]) pal.text else if (i == 0) pal.accent else pal.t2, lineHeight = 1.15f)
    familyIcon(x.kind, cx * k, (tops[1] + 15) * k, 30f * k, pal)
    label(m, "${HomeBoard.fmt(x.temp)}°", cx * k, tops[2], 17f, pal.temperature(x.temp), lineHeight = 1.15f)
    val c = cells[i]
    val mid = tops[3] + 7
    c.rain?.let {
      val r = measured(m, AnnotatedString(it.text), 12f, it.colour)
      val left = cx * k - (12 * k + r.size.width) / 2
      dropGlyph(left / k, mid - 5, 10f, it.colour)
      drawText(r, topLeft = Offset(left + 12 * k, mid * k - r.size.height / 2f))
    }
    c.chance?.let { label(m, it.text, cx * k, mid - 12 * 1.15f / 2, 12f, it.colour, lineHeight = 1.15f) }
    c.wind?.let { arrowLine(m, AnnotatedString(it.text), 13f, it.colour, cx, tops[4] + 13 * 1.15f / 2, x.deg, 11f, 2f, it.arrow) }
    if (h.hasG) c.gust?.let { label(m, it.text, cx * k, tops[5], 10f, it.colour, if (it.bold) FontWeight.Bold else FontWeight.Normal, 1.2f) }
  }
}

// ------------------------------------------------------------------------------------------------------ classic, days

/**
 * What the days in « Classique » draw: the line of the gusts; [storms] the level of the storm of each day, for the bolt after its
 * name ([stormsOfDays]); [rainPeaks] the wettest hour of each, for the class of its rain ([HomeBoard.dayRainPeaks]).
 */
internal class ClassicDayPlan(val days: List<HomeBoard.DayColumn>, val cw: Float, val storms: List<Int> = days.map { 0 }, val rainPeaks: List<Double?> = days.map { null }) {
  /** The level of the bolt after the name of each day ([dayBoltOf]): null, none. */
  val dayBolts: List<Int?> = storms.map(::dayBoltOf)
  val n = days.size
  val wa = cw * n
  val hasG = days.any { it.gust != null }
  val height = 218f

  /** Room for the chance of a wet day beside its amount. */
  val roomy = cw >= 96

  /**
   * What each day writes under its temperatures, each figure in the colour of its step (the card's of vigie-api #403), no pill and
   * no bar of the day since 2026-12-20 (the owner: « take the dash away »): the fresh snow from 1 cm in lavenders, else the rain
   * from 0.5 mm in the class of its wettest hour (« sec » under it) and its chance beside it where the tile has the room, the
   * sunshine in golds (grey without any), the strongest wind (left out when unknown) and the gusts.
   */
  fun cells(pal: BoardPalette): List<StripCell> =
    days.mapIndexed { i, d ->
      val snow = d.snowCm?.takeIf { it >= 1 }
      val mm = d.rainMm?.takeIf { snow == null }
      val wet = mm != null && mm >= 0.5
      StripCell(
        snow = snow?.let { Ink("${HomeBoard.fmt(it)}${NBSP}cm", pal.stripTone(Step.Snow, it) ?: pal.text) },
        rain = mm?.let { if (wet) Ink(HomeBoard.dayRainText(it)!!, dayRainTone(pal, rainPeaks[i])) else Ink(HomeBoard.dryWord(), pal.t3) },
        chance = d.chance?.takeIf { wet && roomy }?.let { Ink("${HomeBoard.fmt(it)}$NBSP%", pal.stripTone(Step.Chance, it) ?: pal.t3, false) },
        sun = d.sunshineH?.let { s -> Ink(HomeBoard.sunHoursText(s, cw < 64), if (s >= 0.05) pal.stripTone(Step.Sun, s) ?: pal.t3 else pal.t4) },
        wind = windInk(pal, d.windMax),
        gust = d.gust?.takeIf { hasG }?.let { gustInk(pal, it, "${HomeBoard.gustsAbbr()}$NBSP${HomeBoard.fmt(it)}") },
      )
    }
}

/**
 * The days in « Classique » (the card's `daysClassic`): the day and its date, the icon, the high and the low in their colours
 * over a bar of the day from its low to its high on the scale of all the days, the rain of the day (its amount in a pill from
 * 0.5 mm, « sec » under it; the fresh snow in its place from 1 cm; the chance of a wet day beside it where the tile has the
 * room), the sunshine, the strongest wind and the gusts.
 */
internal fun DrawScope.drawClassicDays(m: TextMeasurer, h: ClassicDayPlan, pal: BoardPalette) {
  val k = density
  val cw = h.cw
  val height = h.height
  h.days.forEachIndexed { i, _ -> column(pal, cw * i, cw, height, SolidColor(tileBg(pal, true)), i == 0, 12f, 2f) }
  val tops = evenly(listOf(15 * 1.15f, 38f, 18 * 1.15f, 21f, 14f, 12 * 1.15f) + if (h.hasG) listOf(12f) else emptyList(), 5f, height - 5)
  val cells = h.cells(pal)
  h.days.forEachIndexed { i, d ->
    val cx = cw * (i + 0.5f)
    nameWithBolt(m, d.name, cx * k, tops[0], 15f, if (i == 0) pal.accent else pal.text, h.dayBolts[i]?.let { stormColour(pal, it) }, lineHeight = 1.15f)
    familyIcon(d.kind, cx * k, (tops[1] + 19) * k, 38f * k, pal)
    // The high and the low on one baseline, 6 px apart.
    val hiT = measured(m, AnnotatedString("${HomeBoard.fmt(d.tmax)}°"), 18f, pal.temperature(d.tmax))
    val loT = measured(m, AnnotatedString("${HomeBoard.fmt(d.tmin)}°"), 15f, pal.temperature(d.tmin), FontWeight.Medium)
    val left = cx * k - (hiT.size.width + 6 * k + loT.size.width) / 2
    val base = (tops[2] + 16.5f) * k
    drawText(hiT, topLeft = Offset(left, base - hiT.firstBaseline))
    drawText(loT, topLeft = Offset(left + hiT.size.width + 6 * k, base - loT.firstBaseline))
    // The rain or the snow of the day, in its colour, its pictogram before it and its chance after it, 4 px apart (the card's `.kr`).
    val c = cells[i]
    val mid = tops[3] + 10.5f
    c.snow?.let { glyphLine(m, cx, mid, 11f, it, null) { x, y -> snowGlyph(x, y, 11f, it.colour, 2.4f) } }
    c.rain?.let { r -> if ((d.rainMm ?: 0.0) < 0.5) label(m, r.text, cx * k, mid - 12 * 1.15f / 2, 12f, r.colour, lineHeight = 1.15f) else glyphLine(m, cx, mid, 10f, r, c.chance) { x, y -> dropGlyph(x, y, 10f, r.colour) } }
    // The sunshine: a small sun and the hours, in the golds of its steps from 1 hour.
    c.sun?.let { s ->
      val r = measured(m, AnnotatedString(s.text), 12f, s.colour)
      val l = cx * k - (15 * k + r.size.width) / 2
      sunGlyph(l / k, tops[4] + 1, 12f, s.colour)
      drawText(r, topLeft = Offset(l + 15 * k, (tops[4] + 7) * k - r.size.height / 2f))
    }
    c.wind?.let { w -> arrowLine(m, windText(pal, w, 9f / 12), 12f, w.colour, cx, tops[5] + 12 * 1.15f / 2, d.deg, 9f, 2f, w.arrow) }
    if (h.hasG) c.gust?.let { label(m, it.text, cx * k, tops[6], 10f, it.colour, if (it.bold) FontWeight.Bold else FontWeight.Normal, 1.2f) }
  }
}

/**
 * The card's `.kr`: a line centred on [cx] with its middle at [mid], its pictogram ([gw] px wide, [glyph] draws it at its top
 * left), 4 px, its [text] in 12 px bold, and [after] in 10 px medium 4 px after it.
 */
private fun DrawScope.glyphLine(m: TextMeasurer, cx: Float, mid: Float, gw: Float, text: Ink, after: Ink?, glyph: DrawScope.(Float, Float) -> Unit) {
  val k = density
  val r = measured(m, AnnotatedString(text.text), 12f, text.colour)
  val more = after?.let { measured(m, AnnotatedString(it.text), 10f, it.colour, FontWeight.Medium) }
  val total = gw + 4 + r.size.width / k + (more?.let { 4 + it.size.width / k } ?: 0f)
  val left = cx - total / 2
  glyph(left, mid - gw / 2)
  drawText(r, topLeft = Offset((left + gw + 4) * k, mid * k - r.size.height / 2f))
  more?.let { drawText(it, topLeft = Offset((left + gw + 4) * k + r.size.width + 4 * k, mid * k - it.size.height / 2f)) }
}

// ------------------------------------------------------------------------------------------------------------ blocks

/**
 * The hours of the Accueil in [style]: the title and its legend, then the strip, 6 hours in view on a phone. The drawn sky takes
 * its rain, its wind and its motion from [look]; without the place (no sky to draw), the clouds style.
 */
@Composable
internal fun HoursBlock(p: PointNow, now: Long, w: Float, pal: BoardPalette, style: StripStyle, look: HomeLook = HomeLook.DEFAULT) {
  if (style == StripStyle.Sky) {
    val sky = remember(p, now, w, look) { SkyHoursPlan.of(p, now, w, look) }
    if (sky != null) {
      SkyHoursView(sky, w, pal)
      return
    }
  }
  val strip = remember(p, now, w) { HomeBoard.homeHours(p, now, w) } ?: return
  val cw = w / strip.shown
  val measurer = rememberTextMeasurer()
  val title = HomeBoard.hoursTitle(strip.slots.size)
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    when (style) {
      StripStyle.Clouds,
      StripStyle.Sky -> {
        val plan = remember(strip, p, now) { AiryHourPlan(p, now, strip, cw) }
        SectionHeader(title, pal) { GlowLegend(pal) }
        ScrollStrip(w, plan.wa, plan.height) { drawAiryHours(measurer, plan, pal) }
      }
      StripStyle.Classic -> {
        val plan = remember(strip, p, now) { ClassicHourPlan(p, now, strip, cw) }
        SectionHeader(title, pal) { DropLegend(pal) }
        ScrollStrip(w, plan.wa, plan.height) { drawClassicHours(measurer, plan, pal) }
      }
    }
  }
}

/** « 💧 mm · km/h »: the legend of the classic hours. */
@Composable
private fun DropLegend(pal: BoardPalette) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
    Canvas(Modifier.size(10.dp)) { dropGlyph(0f, 0f, 10f, pal.rainLight) }
    Text("mm · km/h", color = pal.t4, fontSize = fs(10.5f), maxLines = 1)
  }
}

/**
 * The days of the Accueil in [style] (14 days, 4 in view on a phone). « Nuages »: the title and the scale of the rain on one
 * line (the title without « max et min » where they do not fit beside each other, or over the one curve, then the scale
 * tighter, as the card measures it). « Classique »: the title alone, « max et min » from 352 px.
 */
@Composable
internal fun DaysBlock(p: PointNow, now: Long, w: Float, pal: BoardPalette, style: StripStyle, look: HomeLook = HomeLook.DEFAULT) {
  val measurer = rememberTextMeasurer()
  val density = LocalDensity.current
  // How the title and the scale of the rain share the line: 0 both in full, 1 the title short, 2 the scale tighter too.
  fun level(n: Int, maxMin: Boolean): Int {
    fun width(text: String, size: Float, weight: FontWeight, spacing: Float = 0f) =
      measurer.measure(text, TextStyle(fontSize = with(density) { size.dp.toSp() }, fontWeight = weight, letterSpacing = spacing.em), softWrap = false).size.width / density.density
    val scale = RADAR_COLOURS.size * 9f + (RADAR_COLOURS.size - 1) * 2f + scaleLabels().sumOf { width(it, 10f, FontWeight.Normal).toDouble() }.toFloat() + 5 * 3f + width("mm/h", 10f, FontWeight.Normal) + 3
    val full = width(HomeBoard.daysTitle(n, true).uppercase(Locale.FRENCH), 11f, FontWeight.Bold, 0.06f)
    val short = width(HomeBoard.daysTitle(n, false).uppercase(Locale.FRENCH), 11f, FontWeight.Bold, 0.06f)
    return when {
      w >= 352 && maxMin && full + 10 + scale <= w -> 0
      short + 10 + scale <= w -> 1
      else -> 2
    }
  }
  if (style == StripStyle.Sky) {
    val sky = remember(p, now, w, look) { SkyDaysPlan.of(p, now, w, look) }
    if (sky != null) {
      val tighter = remember(w, sky.n, sky.curve == null) { level(sky.n, sky.curve == null) >= 2 }
      SkyDaysView(sky, w, pal, tighter)
      return
    }
  }
  val days = remember(p, now) { HomeBoard.days(p, now, 14) }.takeIf { it.size >= 2 } ?: return
  val cw = w / minOf(days.size, HomeBoard.dayCols(w))
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    when (style) {
      StripStyle.Clouds,
      StripStyle.Sky -> {
        val plan = remember(days, p, now, w) { AiryDayPlan(p, now, days, cw) }
        val maxMin = plan.curve == null
        val level = remember(w, days.size, maxMin) { level(days.size, maxMin) }
        SectionHeader(HomeBoard.daysTitle(days.size, level == 0 && maxMin), pal) { RainScale(pal, level >= 2) }
        ScrollStrip(w, plan.wa, plan.height) { drawAiryDays(measurer, plan, pal) }
      }
      StripStyle.Classic -> {
        val plan = remember(days, p, now, w) { ClassicDayPlan(days, cw, stormsOfDays(p, now, days), HomeBoard.dayRainPeaks(p, now, days)) }
        SectionHeader(HomeBoard.daysTitle(days.size, w >= 352), pal) {}
        ScrollStrip(w, plan.wa, plan.height) { drawClassicDays(measurer, plan, pal) }
      }
    }
  }
}
