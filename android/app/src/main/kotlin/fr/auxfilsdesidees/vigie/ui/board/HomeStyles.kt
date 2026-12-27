package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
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
import fr.auxfilsdesidees.vigie.ui.Units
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
  withStyle(SpanStyle(color = pal.t3, fontWeight = FontWeight.Medium, fontSize = unitEm.em)) { append(" ${Units.windUnit()}") }
}

/** The colour of the rain of a day: the class of its wettest hour [peak] (the first without one; the card's `dayRainTone`). */
internal fun dayRainTone(pal: BoardPalette, peak: Double?): Color = pal.rainInk(peak ?: 0.0)

// ------------------------------------------------------------------------------------------------------ the headers

/**
 * The headers of a strip ([StripHead]) in their band [hh] px tall (the card's `stripHeads` and `.ph`): each 2 px off the sides of
 * its column and 3 px shorter than its band, its tint as its background, its label in its ink (13 px, 15 px for the days), the
 * bolt of a stormy day after its name.
 */
private fun DrawScope.drawHeads(m: TextMeasurer, pal: BoardPalette, heads: List<StripHead>, cw: Float, hh: Float) {
  val k = density
  val size = if (hh > 24) 15f else 13f
  val line = hh - 3
  heads.forEachIndexed { i, h ->
    drawRoundRect(h.tint, Offset((cw * i + 2) * k, 0f), Size((cw - 4) * k, line * k), CornerRadius(7f * k))
    nameWithBolt(m, h.text, cw * (i + 0.5f) * k, 0f, size, h.ink, h.bolt?.let { stormColour(pal, it) }, lineHeight = line / size)
  }
}

/** A tile of a strip under its header, 2 px off each side of its column (the card's `stripTile`). */
private fun DrawScope.stripTile(left: Float, width: Float, top: Float, height: Float, bg: Brush, radius: Float) {
  val k = density
  drawRoundRect(bg, Offset((left + 2) * k, top * k), Size(maxOf(1f, width - 4) * k, height * k), CornerRadius(radius * k))
}

/** The ring of the first column (now, today) round its header and its tile, 1 px off its sides (the card's `stripRing`). */
private fun DrawScope.stripRing(pal: BoardPalette, width: Float, height: Float, radius: Float) {
  val k = density
  val s = 1.5f * k
  drawRoundRect(pal.accent.copy(alpha = 0.8f), Offset(k + s / 2, s / 2), Size((width - 2) * k - s, height * k - s), CornerRadius(radius * k - s / 2), style = Stroke(s))
}

/** The « Lueur » of a tile ([BoardPalette.glow]) [height] px tall from [top]. */
private fun DrawScope.tileGlow(g: BoardPalette.GlowPaint, top: Float, height: Float): Brush =
  Brush.verticalGradient(*g.stops.map { (at, a) -> at to g.colour.copy(alpha = a) }.toTypedArray(), startY = top * density, endY = (top + height) * density)

/**
 * The veil of the rain of a strip of « Nuages » inside its [n] columns, each [inset] px off its sides (the card's `stripVeil`),
 * drawn as the drawn sky's ([rainCurtain]) in the bars of the theme, which the legend of the days shows: its zone [zone] px tall from [top], its foot 1 px over the bottom of the clip.
 */
private fun DrawScope.stripVeil(pal: BoardPalette, slices: List<RainSpan>, xOf: (Long) -> Float, n: Int, cw: Float, inset: Float, top: Float, zone: Float) {
  if (slices.none { it.r >= 0.1 }) return
  val clip = veilClips(VeilClip(n, cw, inset, top, zone)).path
  scale(density, Offset.Zero) { clipPath(clip) { rainCurtain(slices, xOf, top + zone + 1, zone, pal::rainOf) } }
}

/** The clip of the veils of a strip ([stripVeil]): its [n] columns, [cw] wide, each [inset] px off its sides, [zone] px tall from [top]. */
internal data class VeilClip(val n: Int, val cw: Float, val inset: Float, val top: Float, val zone: Float) {
  val path: Path by lazy { Path().apply { for (i in 0 until n) addRect(Rect(cw * i + inset, top, cw * (i + 1) - inset, top + zone + 2)) } }
}

/** The clips drawn lately ([VeilClip]): before, each frame made its path again. */
internal val veilClips = Recent<VeilClip, VeilClip>(16) { it }

// ------------------------------------------------------------------------------------------------------ clouds, hours

/**
 * A value of a plan for a palette, worked out once for the last palette asked: a strip is drawn again at each frame of a scroll
 * or of the drops, and its headers, its paints and what its columns write are the same as long as the theme stays ([BoardPalette]
 * is then the same object, [BoardPalette.current]). Before, the paints of the days were worked out three times a frame and every
 * header made to read again.
 */
internal class ByPalette<T>(private val make: (BoardPalette) -> T) {
  private var pal: BoardPalette? = null
  private var value: T? = null

  @Synchronized
  operator fun invoke(p: BoardPalette): T {
    if (p !== pal) {
      value = make(p)
      pal = p
    }
    @Suppress("UNCHECKED_CAST")
    return value as T
  }
}

/**
 * The latest [size] values [make] gave, by their key: those a frame draws again, as long as they stay the same (the veils of rain,
 * [rainVeils]; the clip of the veils of a strip, [stripVeil]).
 */
internal class Recent<K, V>(private val size: Int, private val make: (K) -> V) {
  private val kept =
    object : LinkedHashMap<K, V>(size, 0.75f, true) {
      override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = this.size > this@Recent.size
    }

  @Synchronized operator fun invoke(k: K): V = kept.getOrPut(k) { make(k) }
}

/** What the hours in « Nuages » draw, worked out once: the slots, the sky, the light and its peaks, the rain, the heights. */
internal class AiryHourPlan(p: PointNow, val now: Long, val strip: HomeBoard.HourStrip, val cw: Float) {
  val offsetS = p.utcOffsetS
  val slots = strip.slots
  val n = slots.size
  val wa = cw * n
  val t0 = slots[0].ts

  /** The length of a slot in s, and the end of the strip. */
  val span = strip.step * 3600L
  val t1 = t0 + n * span
  val sky = HomeBoard.skyHours(p, now)
  val lit = HomeBoard.hourLight(sky, t0, n)
  val peaks = HomeBoard.lightPeaks(lit, offsetS)
  val dC = if (slots.any { sky[it.ts]?.clouds == true }) CLOUD_ROWS else 0f
  val dL = if (lit.size > 2) LIGHT_ROWS else 0f
  val d = dC + if (dL > 0) dL - 4 else 0f
  val top = maxOf(60.0, lit.maxOfOrNull { HomeBoard.clearSky(p, it.t, it.t + 3600) } ?: 0.0)

  /**
   * The rain slice by slice at the finest step of the answer, as the drawn sky's ([HomeBoard.rainSlices]: the nowcast, AROME-PI's
   * quarter hours, then the hours), within the strip: its veil (the owner, 2026-12-20: « the veil »), and the amount of each hour.
   */
  val slices: List<RainSpan> = HomeBoard.rainSlices(p, now).filter { it.to > t0 && it.from < t1 }.map { RainSpan(maxOf(it.from, t0), minOf(it.to, t1), it.shown) }

  /** Where a time falls across the strip, in px. */
  fun xOf(t: Long): Float = (t - t0).toFloat() / span * cw

  /** Whether an hour writes its amount or its chance under the veil ([hourSaid]): without any, that line is left out. */
  val hasA = slots.any { x -> hourMm(slices, x.ts, x.ts + span) >= 0.05 || (x.chance ?: 0.0) >= 10 }

  /** Under the header, the body of the strip: the rain ([yR], 30 px), its amount or its chance ([yA]), the wind ([yWind]). */
  val yR = 108 + d
  val yA = yR + 30 + 3
  val yWind = yA + if (hasA) 16f else 1f
  val body = yWind + 32
  val height = HOUR_HEAD + body

  /** The level of the storm of each slot, by the one rule ([HomeBoard.stormByHour]); 0 none. */
  val stormLevels: List<Int> = HomeBoard.stormByHour(p, now).let { m -> slots.map { HomeBoard.stormLevel(m, it.ts, it.ts + span) } }

  /** The bolts drawn, at the top right of their column: the index of each stormy slot and its level ([boltsOf]). */
  val bolts: List<Pair<Int, Int>> = boltsOf(stormLevels)

  /** The sun of each hour, for the tint of its header ([hourSuns]). */
  val suns: List<Double?> = hourSuns(p, sky, slots)

  /** The headers: the time of now, the name of a new day, else the hour ([hourHeads]). */
  fun heads(pal: BoardPalette): List<StripHead> = headsBy(pal)

  private val headsBy = ByPalette { pal -> hourHeads(pal, slots, now, offsetS, suns) }

  /**
   * What each hour writes under its veil, each figure in the colour of its step (the card's of vigie-api #403 and #404): its amount
   * of rain or else its chance ([hourSaid]), its wind (left out when unknown) and its gust 5 km/h or more above it ([gusty]).
   */
  fun cells(pal: BoardPalette): List<StripCell> = cellsBy(pal)

  private val cellsBy = ByPalette { pal ->
    slots.map { x ->
      StripCell(
        rain = hourSaid(pal, slices, x.ts, x.ts + span, x.chance),
        wind = windInk(pal, x.wind),
        gust = x.gust?.takeIf { gusty(x.wind, it) }?.let { Ink("${HomeBoard.gustsAbbr()}$NBSP${Units.windFigure(it)}", pal.stripTone(Step.Gust, it) ?: pal.t3) },
      )
    }
  }

  /**
   * The curve of the temperatures and its figures, a figure [width] wide (15 px, bold): at least 4 °C from top to bottom, so that
   * 2° never looks like a fall; its scale over all the hours. Each figure 21 px over the curve, made to read where it is written,
   * on the glow of its tile ([hourFigures], the card's `tempOnGlow`); the line of 0 °C, which gives way to the figures across it.
   */
  fun curve(pal: BoardPalette, width: (String) -> Float): HourCurve {
    val temps = slots.map { it.temp }
    val mn = temps.min()
    val mx = temps.max()
    val amp = maxOf(4.0, mx - mn)
    val low = (mn + mx) / 2 - amp / 2
    val pts = temps.mapIndexed { i, t -> Offset(cw * (i + 0.5f), (30 + dC + 66 - ((t - low) / amp * 44).toFloat())) }
    val figures = hourFigures(pal, slots, pts, body, 15f, 21f, width)
    return HourCurve(temps, pts, figures, freezeLayout(temps, (30 + dC + 66 + low / amp * 44).toFloat(), wa, figures.map { it.box }))
  }
}

/** The curve of the temperatures of the hours as drawn: its values, its points (dp), its figures, its line of 0 °C. */
internal class HourCurve(val temps: List<Double>, val pts: List<Offset>, val figures: List<Figure>, val freeze: FreezeLayout?)

/**
 * The hours in « Nuages » (the card's `hoursBlock` of vigie-api #404): a column per hour under a tinted header (the hour, the time
 * of now, a new day's name), its icon (28 px), the clouds by level, the temperature curve and its figures (15 px), the dotted line
 * of the light and its peaks, the rain in a veil and its amount or else its chance, the wind (13 px) and its gust.
 */
internal fun DrawScope.drawAiryHours(m: TextMeasurer, h: AiryHourPlan, pal: BoardPalette) {
  val k = density
  val list = h.slots
  val cw = h.cw
  list.forEachIndexed { i, x -> stripTile(cw * i, cw, HOUR_HEAD, h.body, tileGlow(pal.glowPaint(x.sun, x.day), HOUR_HEAD, h.body), 9f) }
  stripRing(pal, cw, h.height, 10f)
  drawHeads(m, pal, h.heads(pal), cw, HOUR_HEAD)
  translate(top = HOUR_HEAD * k) {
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
    // The rain: a veil slice by slice inside the columns, 4 px off their sides, as the drawn sky's.
    stripVeil(pal, h.slices, h::xOf, h.n, cw, 4f, h.yR, 30f)
    // Its amount or its chance, the wind and its arrow, its gust under it: each in the colour of its step ([AiryHourPlan.cells]).
    h.cells(pal).forEachIndexed { i, cell ->
      val cx = cw * (i + 0.5f)
      cell.rain?.let { if (it.text.endsWith('%')) chanceLine(m, it, cx, h.yA, 10f, 1.17f) else label(m, it.text, cx * k, h.yA, 10f, it.colour, if (it.bold) FontWeight.Bold else FontWeight.Normal) }
      cell.wind?.let { arrowLine(m, AnnotatedString(it.text), 13f, it.colour, cx, h.yWind + 13 * 1.25f / 2, list[i].deg, 11f, 2f, it.arrow) }
      cell.gust?.let { label(m, it.text, cx * k, h.yWind + 13 * 1.25f, 11f, it.colour, FontWeight.Bold, 1.25f) }
    }
  }
}

// ------------------------------------------------------------------------------------------------------- clouds, days

/** What the days in « Nuages » draw, worked out once. */
/**
 * The paint of the tile of a day of « Nuages », [body] px tall under its header, by its [sun]: with a line of sunshine read from
 * [lineTop] to [lineFoot] px down it, the gold of its top down to the line ([dayTilePaint]); in a dark theme, no more gold than
 * white reads on at 4.55:1 ([BoardPalette.whiteCap]) from the line down, from the top of the tile without a line of sunshine,
 * where the figures of the temperatures may stand as high as the icons.
 */
internal fun dayTile(pal: BoardPalette, sun: Double?, body: Float, lineTop: Float?, lineFoot: Float): BoardPalette.GlowPaint {
  val g = pal.glowPaint(sun, true)
  val tile = if (lineTop != null) dayTilePaint(g, DAY_HEAD, body, lineTop, lineFoot) else g
  val cap = pal.whiteCap(g.colour) ?: return tile
  return BoardPalette.GlowPaint(tile.colour, tile.stops.mapIndexed { i, (o, a) -> o to if (i == 0 && tile !== g) a else minOf(a, cap) })
}

internal class AiryDayPlan(p: PointNow, now: Long, val days: List<HomeBoard.DayColumn>, val cw: Float) {
  val curve: DayCurve.Series? = CurveFrame.usable(DayCurve.prepare(p, days, now), 0, days.size)
  val n = days.size
  val wa = cw * n
  val tight = cw < 50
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

  /** The body of the strip under the headers starts 20 px higher than the column did with the name of the day in it (`top0`). */
  val up = -20f
  val body = 241f + up + sh + am + (if (hasG) 16f else 0f) + d
  val height = DAY_HEAD + body
  val top = maxOf(60.0, lit.maxOfOrNull { HomeBoard.clearSky(p, it.third, it.third + 10_800) } ?: 0.0)

  /** The wettest hour of each day ([HomeBoard.dayRainPeaks]): the class of the radar its rain is written in. */
  val rainPeaks: List<Double?> = HomeBoard.dayRainPeaks(p, now, days)

  /** The middle of the line of sunshine, under the icon (34 px), 1 px apart (the card's `.dh`, `.ds`). */
  val sunMid = 3 + 34 + 1 + 7f

  /**
   * The window the line of sunshine is read on, 2 px above and under its 14 px: its ink is made to read there ([sunInk]), and
   * the tile of its day is flat and under the cap of its gold there ([dayTile]). The app reads the line where it writes it (36 to
   * 54 px); the card reads 4 px above where it writes it (the review of 2026-12-20).
   */
  val sunTop = sunMid - 9
  val sunFoot = sunMid + 9

  /** The headers: « Auj. », else the day and its date, the bolt of its storm after it ([dayHeads]). */
  fun heads(pal: BoardPalette): List<StripHead> = headsBy(pal)

  private val headsBy = ByPalette { pal -> dayHeads(pal, days, tight, dayBolts) }

  /** The paint of each day's tile ([dayTile]), the line of sunshine read 2 px above and under its 14 px. */
  fun paints(pal: BoardPalette): List<BoardPalette.GlowPaint> = paintsBy(pal)

  private val paintsBy = ByPalette { pal -> days.map { d -> dayTile(pal, d.sun, body, if (sh > 0) sunTop else null, sunFoot) } }

  /**
   * The colour of the line of sunshine of day [i]: the colour of its step (the text's under the first, the faintest for none),
   * made to read on the paint of its tile where it is written, 2 px above and below its 14 px (the card's `inkOnGlow`): on the
   * gold top of a sunny column it fell to 2.9:1 on the card and to 1.6:1 in the light theme of the app (the review of 2026-12-20).
   */
  fun sunInk(pal: BoardPalette, i: Int, paints: List<BoardPalette.GlowPaint> = paints(pal)): Color {
    val s = days[i].sunshineH
    val tone = if (s != null && s >= 0.05) pal.stripTone(Step.Sun, s) ?: pal.t3 else pal.t4
    return pal.inkOnGlow(tone, listOf(paints[i]), sunTop, sunFoot, body)
  }

  /**
   * What each day writes besides its icon and its temperatures, each figure in the colour of its step (the card's of vigie-api
   * #403): its hours of sunshine ([sunInk]), its rain in the class of its wettest hour (« sec » under 0.5 mm), its strongest wind
   * (left out when unknown) and its gusts.
   */
  fun cells(pal: BoardPalette): List<StripCell> = cellsBy(pal)

  private val cellsBy = ByPalette { pal ->
    val paints = paints(pal)
    days.mapIndexed { i, d ->
      StripCell(
        sun = d.sunshineH?.let { Ink(HomeBoard.sunHoursText(it, tight), sunInk(pal, i, paints)) },
        rain = d.rainMm?.let { mm -> if (mm >= 0.5) Ink(HomeBoard.dayRainText(mm)!!, dayRainTone(pal, rainPeaks[i])) else Ink(HomeBoard.dryWord(), pal.t3) },
        wind = windInk(pal, d.windMax),
        gust = d.gust?.takeIf { hasG }?.let { gustInk(pal, it, "${HomeBoard.gustsAbbr()}$NBSP${Units.windFigure(it)}") },
      )
    }
  }

  /** The scale of the temperatures: the curve from 60 to 136 px of the body (under the clouds and the line of sunshine). */
  private val scale = HomeBoard.dayScale(days, curve, 0)

  fun yOf(t: Double): Float = (156 - (t - scale.first) / (scale.second - scale.first) * 76 + dC + sh + up).toFloat()

  /** The window of the one curve of the hours over the days, where it crosses one at least. */
  val frame: CurveFrame? = curve?.let { CurveFrame(it, 0, days.size, cw, ::yOf, 56 + dC + sh + up, 176 + dC + sh + up) }?.takeIf { it.cols > 0 }

  /**
   * The figures of the days and the line of 0 °C ([dayFigures]): 16 and 14 px, the highest 27 px over its point, each made to read
   * where it is written, on the paint of its tile, the night and the veil over it ([daysInk], the card's `tempOnGlow`); a figure
   * written across the edge of a day (the curve goes on from one day to the next) reads on the tiles of both.
   */
  fun figures(pal: BoardPalette, width: (String, Boolean) -> Float): DayFigures = dayFigures(pal, days, cw, wa, ::yOf, frame, 16f, 14f, 27f, true, daysInk(pal, days, cw, body, paints(pal)), width)

  /** The start of the first day at the place, for the veil; null without its date. */
  private val start0: Long? = days.firstOrNull()?.let { HomeBoard.dayOf(it.date) }?.let { it * 86_400 - p.utcOffsetS }

  /** The rain hour by hour from now, for its veil (the card's of vigie-api #404, as the drawn sky's days). */
  val hourly: List<RainSpan> =
    start0?.let { s -> HomeBoard.rainAhead(p, now).map { x -> RainSpan(maxOf(x.at, now), x.at + x.s, x.mm / (x.s / 3600.0)) }.filter { it.to > it.from && it.from < s + n * 86_400L } }.orEmpty()

  /** Where a time falls in its day's column, 6 px off its sides ([xIn]). */
  fun xDay(t: Long): Float {
    val s = start0 ?: return 0f
    return xIn(Math.floorDiv(t - s, 86_400L).toInt(), ((t - s) % 86_400) / 3600.0)
  }
}

/**
 * The days in « Nuages » (the card's `daysBlock` of vigie-api #404): a column per day under a tinted header (« Auj. », the day and
 * its date, the bolt of its storm), tinted by its sun, its icon (34 px) and hours of sunshine, the clouds by level, the one curve of
 * the hours (or the highest and lowest, 16 and 14 px), the light, the rain in a veil hour by hour and its amount, the strongest wind
 * with its unit and the gusts under it.
 */
internal fun DrawScope.drawAiryDays(m: TextMeasurer, h: AiryDayPlan, pal: BoardPalette) {
  val k = density
  val days = h.days
  val cw = h.cw
  val frame = h.frame
  val paints = h.paints(pal)
  days.forEachIndexed { i, _ -> stripTile(cw * i, cw, DAY_HEAD, h.body, tileGlow(paints[i], DAY_HEAD, h.body), 10f) }
  stripRing(pal, cw, h.height, 11f)
  drawHeads(m, pal, h.heads(pal), cw, DAY_HEAD)
  translate(top = DAY_HEAD * k) {
    frame?.let { drawNights(pal, it) }
    val cells = h.cells(pal)
    days.forEachIndexed { i, d ->
      val cx = cw * (i + 0.5f)
      familyIcon(d.kind, cx * k, (3 + 17) * k, 34f * k, pal)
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
    if (h.dC > 0) h.bins.forEachIndexed { i, list -> list.forEach { b -> cloudStrokes(pal, h.xIn(i, b.k * 3 + 1.5), (cw - 12) / 8, 56 + h.sh + h.up, b.sky) } }
    // Each figure made to read where it is written: on the paint of its tile, the night and the veil over it (`tempOnGlow`); a
    // figure written across the edge of a day (the curve goes on from one day to the next) reads on the tiles of both.
    drawTemps(m, pal, days, cw, h.wa, h.body, h::yOf, frame, h.figures(pal, figureWidths(m, 16f, 14f)))
    // The light: its band reaches 2 px into the top of the zone of the rain.
    if (h.dL > 0) lightLine(pal, h.lit.map { it.first to it.second }, h.top, 179 + h.dC + h.sh + h.up + 2, h.dL - 1, h.wa)
    // The rain: a veil hour by hour inside each day's column, 6 px off its sides, as the drawn sky's; then its amount, the wind
    // and the gusts.
    val zone = 24f
    val yR = 182 + h.d + h.sh + h.up
    stripVeil(pal, h.hourly, h::xDay, h.n, cw, 6f, yR, zone)
    days.forEachIndexed { i, d ->
      val cx = cw * (i + 0.5f)
      val c = cells[i]
      var y = yR + zone + 3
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
}

// ----------------------------------------------------------------------------------------------------- classic, hours

/** What the hours in « Classique » draw: the slots, the line of the gusts, the storms, the headers. */
internal class ClassicHourPlan(p: PointNow, val now: Long, val strip: HomeBoard.HourStrip, val cw: Float) {
  val offsetS = p.utcOffsetS
  val slots = strip.slots
  val n = slots.size
  val wa = cw * n

  /** The line of the gusts, where an hour's gust is 5 km/h or more above its wind ([gusty]). */
  val hasG = slots.any { gusty(it.wind, it.gust) }
  val height = if (hasG) 156f else 142f

  /** The level of the storm of each slot, by the one rule ([HomeBoard.stormByHour]); 0 none. */
  val stormLevels: List<Int> = HomeBoard.stormByHour(p, now).let { m -> slots.map { HomeBoard.stormLevel(m, it.ts, it.ts + strip.step * 3600L) } }

  /** The bolts drawn, at the top right of their column: the index of each stormy slot and its level ([boltsOf]). */
  val bolts: List<Pair<Int, Int>> = boltsOf(stormLevels)

  /** The sun of each hour, for the tint of its header ([hourSuns]). */
  val suns: List<Double?> = hourSuns(p, HomeBoard.skyHours(p, now), slots)

  /** The headers: the time of now, the name of a new day, else the hour ([hourHeads]). */
  fun heads(pal: BoardPalette): List<StripHead> = headsBy(pal)

  private val headsBy = ByPalette { pal -> hourHeads(pal, slots, now, offsetS, suns) }

  /**
   * What each hour writes under its temperature, each figure in the colour of its step (the card's of vigie-api #403 and #404):
   * its rain from 0.1 mm in the classes of the radar, else its chance from 10 % (coloured from 30 %), its wind (left out when
   * unknown, never a dash), its gust 5 km/h or more above it ([gusty]).
   */
  fun cells(pal: BoardPalette): List<StripCell> = cellsBy(pal)

  private val cellsBy = ByPalette { pal ->
    slots.map { x ->
      val mm = x.mm
      val wet = mm != null && mm >= 0.1
      StripCell(
        rain = if (wet) Ink(HomeBoard.fmt(mm, if (mm < 9.95) 1 else 0), pal.stripTone(Step.Rain, mm) ?: pal.rainLight) else null,
        chance = x.chance?.takeIf { !wet && it >= 10 }?.let { Ink("${HomeBoard.fmt(it)}$NBSP%", pal.stripTone(Step.Chance, it) ?: pal.t3, false) },
        wind = windInk(pal, x.wind),
        gust = x.gust?.takeIf { gusty(x.wind, it) }?.let { gustInk(pal, it, "${HomeBoard.gustsAbbr()}$NBSP${Units.windFigure(it)}") },
      )
    }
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
 * The hours in « Classique » (the card's `hoursClassic` of vigie-api #404): the hour in a tinted header (the time of now, the day's
 * name at its first hour), then in the tile, its figures in the colours of their steps: the icon, the temperature, the rain of the
 * hour (its amount from 0.1 mm, else its chance from 10 %), the wind from where it comes, the gust 5 km/h or more above it, and the
 * bolt of a storm.
 */
internal fun DrawScope.drawClassicHours(m: TextMeasurer, h: ClassicHourPlan, pal: BoardPalette) {
  val k = density
  val cw = h.cw
  val height = h.height
  h.slots.forEachIndexed { i, x -> stripTile(cw * i, cw, HOUR_HEAD, height - HOUR_HEAD, SolidColor(tileBg(pal, x.day)), 10f) }
  stripRing(pal, cw, height, 11f)
  drawHeads(m, pal, h.heads(pal), cw, HOUR_HEAD)
  h.bolts.forEach { (i, r) -> cardBolt(cw * (i + 1) - 17, HOUR_HEAD + 4, 12f, stormColour(pal, r)) }
  // The tile's figures spread evenly over it, 4 px from its top and its foot (the card's `.kc.kce`).
  val tops = evenly(listOf(30f, 17 * 1.15f, 14f, 13 * 1.15f) + if (h.hasG) listOf(12f) else emptyList(), HOUR_HEAD + 4, height - 4)
  val cells = h.cells(pal)
  h.slots.forEachIndexed { i, x ->
    val cx = cw * (i + 0.5f)
    familyIcon(x.kind, cx * k, (tops[0] + 15) * k, 30f * k, pal)
    label(m, Units.deg(x.temp), cx * k, tops[1], 17f, pal.temperature(x.temp), lineHeight = 1.15f)
    val c = cells[i]
    val mid = tops[2] + 7
    c.rain?.let {
      val r = measured(m, AnnotatedString(it.text), 12f, it.colour)
      val left = cx * k - (12 * k + r.size.width) / 2
      dropGlyph(left / k, mid - 5, 10f, it.colour)
      drawText(r, topLeft = Offset(left + 12 * k, mid * k - r.size.height / 2f))
    }
    c.chance?.let { chanceLine(m, it, cx, mid - 12 * 1.15f / 2, 12f, 1.15f) }
    c.wind?.let { arrowLine(m, AnnotatedString(it.text), 13f, it.colour, cx, tops[3] + 13 * 1.15f / 2, x.deg, 11f, 2f, it.arrow) }
    if (h.hasG) c.gust?.let { label(m, it.text, cx * k, tops[4], 10f, it.colour, if (it.bold) FontWeight.Bold else FontWeight.Normal, 1.2f) }
  }
}

// ------------------------------------------------------------------------------------------------------ classic, days

/**
 * What the days in « Classique » draw: the line of the gusts; [storms] the level of the storm of each day, for the bolt after its
 * name ([stormsOfDays]); [rainPeaks] the wettest hour of each, for the class of its rain ([HomeBoard.dayRainPeaks]); [uvs] the
 * strongest UV of each, for its chip from 3.
 */
internal class ClassicDayPlan(
  val days: List<HomeBoard.DayColumn>,
  val cw: Float,
  val storms: List<Int> = days.map { 0 },
  val rainPeaks: List<Double?> = days.map { null },
  val uvs: List<Double?> = days.map { null },
) {
  /** The level of the bolt after the name of each day ([dayBoltOf]): null, none. */
  val dayBolts: List<Int?> = storms.map(::dayBoltOf)
  val n = days.size
  val wa = cw * n
  val hasG = days.any { it.gust != null }

  /** The line of the UV, where a day reaches 3. */
  val hasUv = uvs.any { it != null && it >= 3 }
  val height = (if (hasG) 214f else 200f) + if (hasUv) 16f else 0f

  /** Room for the chance of a wet day beside its amount. */
  val roomy = cw >= 96

  /** The headers: « Auj. », else the day and its date, the bolt of its storm after it ([dayHeads]). */
  fun heads(pal: BoardPalette): List<StripHead> = headsBy(pal)

  private val headsBy = ByPalette { pal -> dayHeads(pal, days, false, dayBolts) }

  /** The chip of the UV of day [i] from 3, in the colour of its tone of the WHO ([uvInk]); null under 3. */
  fun uv(pal: BoardPalette, i: Int): Ink? = uvs.getOrNull(i)?.takeIf { it >= 3 }?.let { Ink("UV$NBSP${HomeBoard.fmt(it)}", uvInk(pal, it)) }

  /**
   * What each day writes under its temperatures, each figure in the colour of its step (the card's of vigie-api #403), no pill and
   * no bar of the day since 2026-12-20 (the owner: « take the dash away »): the fresh snow from 1 cm in lavenders, else the rain
   * from 0.5 mm in the class of its wettest hour (« sec » under it) and its chance beside it where the tile has the room, the
   * sunshine in golds (grey without any), the strongest wind (left out when unknown) and the gusts.
   */
  fun cells(pal: BoardPalette): List<StripCell> = cellsBy(pal)

  private val cellsBy = ByPalette { pal ->
    days.mapIndexed { i, d ->
      val snow = d.snowCm?.takeIf { it >= 1 }
      val mm = d.rainMm?.takeIf { snow == null }
      val wet = mm != null && mm >= 0.5
      StripCell(
        snow = snow?.let { Ink("${HomeBoard.fmt(it)}${NBSP}cm", pal.stripTone(Step.Snow, it) ?: pal.text) },
        rain = mm?.let { if (wet) Ink(HomeBoard.dayRainText(it)!!, dayRainTone(pal, rainPeaks[i])) else Ink(HomeBoard.dryWord(), pal.t3, false) },
        chance = d.chance?.takeIf { wet && roomy }?.let { Ink("${HomeBoard.fmt(it)}$NBSP%", pal.stripTone(Step.Chance, it) ?: pal.t3, false) },
        sun = d.sunshineH?.let { s -> Ink(HomeBoard.sunHoursText(s, cw < 64), if (s >= 0.05) pal.stripTone(Step.Sun, s) ?: pal.t3 else pal.t4) },
        wind = windInk(pal, d.windMax),
        gust = d.gust?.takeIf { hasG }?.let { gustInk(pal, it, "${HomeBoard.gustsAbbr()}$NBSP${Units.windFigure(it)}") },
      )
    }
  }
}

/**
 * The days in « Classique » (the card's `daysClassic` of vigie-api #404): the day and its date (« Auj. ») in a tinted header, then
 * the icon, the high and the low in their colours, the rain of the day (its amount from 0.5 mm in the class of its wettest hour,
 * « sec » under it; the fresh snow in its place from 1 cm; the chance of a wet day beside it where the tile has the room), the
 * sunshine, the UV from 3, the strongest wind and the gusts.
 */
internal fun DrawScope.drawClassicDays(m: TextMeasurer, h: ClassicDayPlan, pal: BoardPalette) {
  val k = density
  val cw = h.cw
  val height = h.height
  h.days.forEachIndexed { i, _ -> stripTile(cw * i, cw, DAY_HEAD, height - DAY_HEAD, SolidColor(tileBg(pal, true)), 12f) }
  stripRing(pal, cw, height, 13f)
  drawHeads(m, pal, h.heads(pal), cw, DAY_HEAD)
  // The tile's figures spread evenly over it, 4 px from its top and its foot (the card's `.kc.kce`).
  val rows = listOf(38f, 18 * 1.15f, 21f, 14f) + (if (h.hasUv) listOf(14f) else emptyList()) + listOf(12 * 1.15f) + if (h.hasG) listOf(12f) else emptyList()
  val tops = evenly(rows, DAY_HEAD + 4, height - 4)
  val yUv = if (h.hasUv) tops[4] else 0f
  val yWind = tops[if (h.hasUv) 5 else 4]
  val yGust = tops.getOrElse(if (h.hasUv) 6 else 5) { 0f }
  val cells = h.cells(pal)
  h.days.forEachIndexed { i, d ->
    val cx = cw * (i + 0.5f)
    familyIcon(d.kind, cx * k, (tops[0] + 19) * k, 38f * k, pal)
    // The high and the low on one baseline, 6 px apart.
    val hiT = measured(m, AnnotatedString(Units.deg(d.tmax)), 18f, pal.temperature(d.tmax))
    val loT = measured(m, AnnotatedString(Units.deg(d.tmin)), 15f, pal.temperature(d.tmin), FontWeight.Medium)
    val left = cx * k - (hiT.size.width + 6 * k + loT.size.width) / 2
    val base = (tops[1] + 16.5f) * k
    drawText(hiT, topLeft = Offset(left, base - hiT.firstBaseline))
    drawText(loT, topLeft = Offset(left + hiT.size.width + 6 * k, base - loT.firstBaseline))
    // The rain or the snow of the day, in its colour, its pictogram before it and its chance after it, 4 px apart (the card's `.kr`).
    val c = cells[i]
    val mid = tops[2] + 10.5f
    c.snow?.let { glyphLine(m, cx, mid, 11f, it, null) { x, y -> snowGlyph(x, y, 11f, it.colour, 2.4f) } }
    c.rain?.let { r -> if ((d.rainMm ?: 0.0) < 0.5) label(m, r.text, cx * k, mid - 12 * 1.15f / 2, 12f, r.colour, FontWeight.Medium, lineHeight = 1.15f) else glyphLine(m, cx, mid, 10f, r, c.chance) { x, y -> dropGlyph(x, y, 10f, r.colour) } }
    // The sunshine: a small sun and the hours, in the golds of its steps from 1 hour.
    c.sun?.let { s ->
      val r = measured(m, AnnotatedString(s.text), 12f, s.colour)
      val l = cx * k - (15 * k + r.size.width) / 2
      sunGlyph(l / k, tops[3] + 1, 12f, s.colour)
      drawText(r, topLeft = Offset(l + 15 * k, (tops[3] + 7) * k - r.size.height / 2f))
    }
    // The UV from 3: a chip in the colour of its tone (the card's `.kuv`).
    if (h.hasUv) h.uv(pal, i)?.let { uvChip(m, it, cx, yUv + 7) }
    c.wind?.let { w -> arrowLine(m, windText(pal, w, 9f / 12), 12f, w.colour, cx, yWind + 12 * 1.15f / 2, d.deg, 9f, 2f, w.arrow) }
    if (h.hasG) c.gust?.let { label(m, it.text, cx * k, yGust, 10f, it.colour, if (it.bold) FontWeight.Bold else FontWeight.Normal, 1.2f) }
  }
}

/** The chip of the UV (the card's `.kuv`): its text in 10 px bold, a border of 1 px in its colour at 55 %, 15 px tall, centred. */
private fun DrawScope.uvChip(m: TextMeasurer, ink: Ink, cx: Float, mid: Float) {
  val k = density
  val r = measured(m, AnnotatedString(ink.text), 10f, ink.colour)
  val w = r.size.width + 10 * k
  val hgt = 15 * k
  drawRoundRect(ink.colour.copy(alpha = 0.55f), Offset(cx * k - w / 2 + k / 2, mid * k - hgt / 2 + k / 2), Size(w - k, hgt - k), CornerRadius(5.5f * k), style = Stroke(k))
  drawText(r, topLeft = Offset(cx * k - r.size.width / 2f, mid * k - r.size.height / 2f))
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
internal fun HoursBlock(whole: PointNow, now: Long, w: Float, pal: BoardPalette, style: StripStyle, look: HomeLook = HomeLook.DEFAULT, onDay: OpenDay? = null, moment: HomeMoment? = null, reading: HomeReading? = null) {
  val p = remember(whole, now, look.hoursShown) { HomeBoard.firstHours(whole, now, look.hoursShown) }
  if (style == StripStyle.Sky) {
    val sky = remember(p, now, w, look) { SkyHoursPlan.of(p, now, w, look) }
    if (sky != null) {
      SkyHoursView(sky, w, pal, onDay, moment)
      return
    }
  }
  val hours = remember(p, now, w) { HomeBoard.homeHours(p, now, w) } ?: return
  // The column of now, and that of the instant of the bar, have the icon of the block of the weather: one instant, one drawing. Told
  // only when an icon differs from that of its hour, so that the strip is seldom drawn again.
  val icons by remember(hours, p, now, moment, reading) { derivedStateOf { HomeBoard.iconsOfMoment(hours, p, now, moment?.at(now), reading) } }
  val strip = remember(hours, icons) { if (icons.isEmpty()) hours else hours.copy(slots = hours.slots.mapIndexed { i, s -> if (i in icons) s.copy(kind = icons[i]) else s }) }
  val cw = w / strip.shown
  val measurer = rememberTextMeasurer()
  val link = remember(strip, now, cw, moment) { moment?.let { m -> StripLink.hours(m, now, strip.slots.map { it.ts }, { cw * it }, { cw }) } }
  val title = hoursTitle(strip.slots.map { it.ts }, now, p.utcOffsetS, link)
  // The title opens today on now, an hour its day on it.
  val open = onDay?.let { { it(HomeBoard.localDay(now, p.utcOffsetS), null) } }
  val cells = remember(strip, p, cw, onDay, link) { hourCells(p, strip.slots.map { s -> s.ts }, { i -> cw * i }, { cw }, onDay, link) }
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    when (style) {
      StripStyle.Clouds,
      StripStyle.Sky -> {
        val plan = remember(strip, p, now) { AiryHourPlan(p, now, strip, cw) }
        SectionHeader(title, pal, open) { GlowLegend(pal) }
        ScrollStrip(w, plan.wa, plan.height, cells, link) { drawAiryHours(measurer, plan, pal) }
      }
      StripStyle.Classic -> {
        val plan = remember(strip, p, now) { ClassicHourPlan(p, now, strip, cw) }
        SectionHeader(title, pal, open) { DropLegend(pal) }
        ScrollStrip(w, plan.wa, plan.height, cells, link) { drawClassicHours(measurer, plan, pal) }
      }
    }
  }
}

/** The title of the hours ([starts]); where they stop before the instant of the page ([link]), when they do. */
@Composable
internal fun hoursTitle(starts: List<Long>, now: Long, offsetS: Int, link: StripLink?): String {
  val beyond by remember(link) { derivedStateOf { link?.beyond() == true } }
  return if (beyond) StripLink.ended(starts.size, starts.last() + 3600, now, offsetS) else HomeBoard.hoursTitle(starts.size)
}

/** The days [dates] of a strip tied to the instant of the page; null without one. */
internal fun dayLink(p: PointNow, now: Long, dates: List<String>, cw: Float, moment: HomeMoment?): StripLink? =
  moment?.let { StripLink.days(it, now, p.utcOffsetS, TimeBar.end(p) ?: Long.MAX_VALUE, dates.map { d -> HomeBoard.dayOf(d) ?: 0L }, cw) }

/** « 💧 mm ▬ km/h »: the legend of the classic hours, the drop in the first class of the rain, the swatch the steps of the wind. */
@Composable
private fun DropLegend(pal: BoardPalette) {
  val wind = Step.Wind.from.map { pal.stripTone(Step.Wind, it) ?: pal.t3 }
  Row(verticalAlignment = Alignment.CenterVertically) {
    Canvas(Modifier.size(10.dp)) { dropGlyph(0f, 0f, 10f, pal.stripTone(Step.Rain, 1.0) ?: pal.rainLight) }
    Text("mm", color = pal.t4, fontSize = fs(10f), maxLines = 1, modifier = Modifier.padding(start = 3.dp))
    Canvas(Modifier.padding(start = 8.dp, end = 3.dp).size(22.dp, 7.dp)) { drawRoundRect(Brush.horizontalGradient(wind), cornerRadius = CornerRadius(3.dp.toPx())) }
    Text(Units.windUnit(), color = pal.t4, fontSize = fs(10f), maxLines = 1)
  }
}

/**
 * The days of the Accueil in [style] (14 days, 4 in view on a phone). « Nuages »: the title and the scale of the rain on one
 * line (the title without « max et min » where they do not fit beside each other, or over the one curve, then the scale
 * tighter, as the card measures it). « Classique »: the title alone, « max et min » from 352 px.
 */
@Composable
internal fun DaysBlock(whole: PointNow, now: Long, w: Float, pal: BoardPalette, style: StripStyle, look: HomeLook = HomeLook.DEFAULT, onDay: OpenDay? = null, moment: HomeMoment? = null) {
  // The drawn sky starts tomorrow: a day more for as many cases.
  val read = look.daysShown + if (style == StripStyle.Sky) 1 else 0
  val p = remember(whole, now, read) { HomeBoard.firstDays(whole, now, read) }
  val measurer = rememberTextMeasurer()
  val density = LocalDensity.current
  val chevron = if (onDay != null) TITLE_CHEVRON else 0f
  // The title opens tomorrow at noon: today has the hours for it.
  val open = onDay?.let { { it(HomeBoard.localDay(now, p.utcOffsetS) + 1, null) } }
  // How the title and the scale of the rain share the line: 0 both in full, 1 the title short, 2 the scale tighter too.
  fun level(n: Int, maxMin: Boolean): Int {
    fun width(text: String, size: Float, weight: FontWeight, spacing: Float = 0f) =
      measurer.measure(text, TextStyle(fontSize = with(density) { size.dp.toSp() }, fontWeight = weight, letterSpacing = spacing.em), softWrap = false).size.width / density.density
    val scale = RAIN_RGB.size * 9f + (RAIN_RGB.size - 1) * 2f + scaleLabels().sumOf { width(it, 10f, FontWeight.Normal).toDouble() }.toFloat() + 5 * 3f + width("mm/h", 10f, FontWeight.Normal) + 3
    val full = width(HomeBoard.daysTitle(n, true).uppercase(Locale.FRENCH), 11f, FontWeight.Bold, 0.06f) + chevron
    val short = width(HomeBoard.daysTitle(n, false).uppercase(Locale.FRENCH), 11f, FontWeight.Bold, 0.06f) + chevron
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
      SkyDaysView(sky, w, pal, tighter, onDay, open, moment)
      return
    }
  }
  val days = remember(p, now) { HomeBoard.days(p, now, 14) }.takeIf { it.size >= 2 } ?: return
  val cw = w / minOf(days.size, HomeBoard.dayCols(w))
  val link = remember(days, now, cw, moment) { dayLink(p, now, days.map { it.date }, cw, moment) }
  val cells = remember(days, p, cw, onDay, link) { dayCells(p, days.map { d -> d.date }, cw, onDay, link) }
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    when (style) {
      StripStyle.Clouds,
      StripStyle.Sky -> {
        val plan = remember(days, p, now, w) { AiryDayPlan(p, now, days, cw) }
        val maxMin = plan.curve == null
        val level = remember(w, days.size, maxMin) { level(days.size, maxMin) }
        SectionHeader(HomeBoard.daysTitle(days.size, level == 0 && maxMin), pal, open) { RainScale(pal, level >= 2) }
        ScrollStrip(w, plan.wa, plan.height, cells, link) { drawAiryDays(measurer, plan, pal) }
      }
      StripStyle.Classic -> {
        val plan = remember(days, p, now, w) { ClassicDayPlan(days, cw, stormsOfDays(p, now, days), HomeBoard.dayRainPeaks(p, now, days), days.map { d -> p.days.firstOrNull { it.date == d.date }?.uvMax }) }
        SectionHeader(HomeBoard.daysTitle(days.size, w >= 352), pal, open) {}
        ScrollStrip(w, plan.wa, plan.height, cells, link) { drawClassicDays(measurer, plan, pal) }
      }
    }
  }
}
