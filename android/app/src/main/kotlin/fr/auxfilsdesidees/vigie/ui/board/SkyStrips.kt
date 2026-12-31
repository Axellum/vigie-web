package fr.auxfilsdesidees.vigie.ui.board

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkyRain
import fr.auxfilsdesidees.vigie.ui.LocalBleed
import fr.auxfilsdesidees.vigie.ui.LocalPageInView
import fr.auxfilsdesidees.vigie.ui.Motion
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.smoothPath
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * The hours and the days of the Accueil in the drawn sky (the card's `hoursSky` and `daysSky`): their plans, laid out once, and
 * their blocks. The sky moving (`sky_animation`), the drops fall in a layer of their own, drawn again at each frame; never when
 * the phone asks for less motion.
 */

private const val NB = '\u00A0'

/** A figure of the curve on the sky: its [text], the [value] it writes with [digits] decimals, its middle [x], its [top], its [size]. */
internal class SkyFigure(val text: String, val value: Double, val digits: Int, val x: Float, val top: Float, val size: Float) {
  /** The colour it is written in: the colour of what it writes, its tenth included (« 0,4° » is not frost, « 0° » is). */
  fun ink(pal: BoardPalette): Color = pal.temperature(value, digits)
}

/** The hours from now in the sky style: a case per hour, the first twice as wide with the details of now. */
internal class SkyHoursPlan private constructor(val p: PointNow, val now: Long, val strip: HomeBoard.HourStrip, val w: Float, val look: HomeLook, val m: SkyModel) {
  val g = SkyRows.HOURS
  val list = strip.slots
  val n = list.size
  val cw = w / strip.shown
  val w1 = (2 * cw).roundToInt().toFloat()
  val wa = w1 + cw * (n - 1)
  val h0 = list[0].ts
  val t1 = h0 + n * 3600L
  val hh = 22f

  /** The storm by the hour, by the one rule ([HomeBoard.stormByHour]), and the level of each case (its bolt at its top right). */
  private val storms = HomeBoard.stormByHour(p, now)
  val stormLevels: List<Int> = list.map { HomeBoard.stormLevel(storms, it.ts, it.ts + 3600) }

  /** The bolts drawn, at the top right of their case: the index of each stormy hour and its level ([boltsOf]). */
  val bolts: List<Pair<Int, Int>> = boltsOf(stormLevels)
  val yT = hh + g.signs[1] + 22
  val hT = 18f
  val band = SKY_SUN_HOURS
  val rib = if (look.skyRain == SkyRain.Ribbon) SKY_RIBBON else 0f
  val base = yT + hT + 6 + band
  val hs = base + 3 - hh
  val yWind = base + 5 + rib
  val height = yWind + windHeight(look.skyWind)

  fun left(i: Int): Float = if (i == 0) 0f else w1 + cw * (i - 1)

  fun width(i: Int): Float = if (i == 0) w1 else cw

  fun mid(i: Int): Float = left(i) + width(i) / 2

  fun xAt(t: Long): Float = if (t < h0 + 3600) (t - h0) * (w1 / 3600f) else w1 + (t - h0 - 3600) * (cw / 3600f)

  private val moon = moonArcs(p.moonPasses)
  /** The rain slice by slice; the veil and the ribbon get the same slices as the drops and the bar, a wet one at least at the first class. */
  private val all = HomeBoard.rainSlices(p, now)
  private fun veil(q: HomeBoard.Slice, from: Long, to: Long) = RainSpan(from, to, q.shown)
  private val slots = all.filter { it.from < h0 + 3600 }.map { veil(it, it.from, minOf(it.to, h0 + 3600)) }
  private val steps = all.filter { it.to > h0 + 3600 }.map { veil(it, max(it.from, h0 + 3600), it.to) }

  private fun rr(x: Float, y: Float, w: Float, h: Float, r: Float) = RoundRect(x, y, x + max(0f, w), y + max(0f, h), CornerRadius(r))

  val first =
    SkyPaintSpec(m, h0, w1 / 3600.0, 0f, w1, hh, hs, g, base, band, height, listOf(rr(2f, hh, w1 - 4, height - hh, 10f)), slots, slots, band - 13, 1f, look.skyRain, now, moon, degrees = true)
  val rest =
    SkyPaintSpec(m, h0 + 3600, cw / 3600.0, w1, wa - w1, hh, hs, g, base, band, height, (1 until n).map { rr(left(it) + 2, hh, width(it) - 4, height - hh, 9f) }, steps, steps, band - 6, 1f, look.skyRain, now, moon, degrees = true)

  /** A segment of the bar of the slices at the foot of the sky: from [a] to [b], [r] its rain in mm/h (0 dry). */
  class BarPiece(val a: Float, val b: Float, val r: Double)

  /** Under each case but the first (which says its own rain), the amount of its slices: its middle, its mm. */
  val amounts = ArrayList<Pair<Float, Double>>()
  val bar = ArrayList<BarPiece>()

  /**
   * The sign of each hour, in its case; the first case's drops fall in its own sky. The rain is drawn slice by slice at the
   * finest step the answer gives (the card's `hoursSky`, sketch B of 2026-12-13: [HomeBoard.rainSlices]): the drops of each wet
   * slice over its own minutes, drizzle where AROME-PI or the hour's code says drizzle, flakes where AROME-PI says snow, a slice
   * too narrow for its drops widened to them. A case wholly in the hours keeps the sign of its code, and any case its fog and
   * its bolt; the bolt by the one rule of the storm ([skyStorm]), not by the code alone.
   */
  val signs: List<SignAt> =
    run {
      val codes = hourCodes(p, now)
      val out = ArrayList<SignAt>()
      list.forEachIndexed { i, x ->
        val k = codes[x.ts]
        val sg = skyStorm(storms, k?.let { signOf(it.code, it.mm) }, x.ts, x.ts + 3600)
        val seed = (x.ts / 3600).toInt()
        val t2 = x.ts + 3600
        val lo = left(i) + 4
        val hi = left(i) + width(i) - 4
        fun at(s: Sign, x0: Float, w: Float, n: Int = 0) = SignAt(s, x0, hh + g.signs[0], w, g.signs[1] - g.signs[0], g.u, seed + n, base - 13, 16f, if (i == 0) 0 else 1)
        val mine = all.filter { it.to > x.ts && it.from < t2 }
        if (i > 0) {
          val mm = mine.sumOf { it.mmIn(x.ts, t2) }
          if (mm >= 0.05) amounts += mid(i) to mm
        }
        val c0 = left(i) + 2
        val c1 = left(i) + width(i) - 2
        for (q in mine) bar += BarPiece(xAt(maxOf(q.from, x.ts)).coerceIn(c0, c1), xAt(minOf(q.to, t2)).coerceIn(c0, c1), q.shown)
        if (mine.any { it.to - it.from < 3600 } && (sg == null || sg.p == "" || sg.p == "rain" || sg.p == "drizzle")) {
          if (sg != null && (sg.fog || sg.bolt)) out += at(sg.copy(p = "", n = 0), lo, hi - lo)
          var run: Triple<Sign, Float, Float>? = null
          var n = 0
          fun flush() {
            val r = run ?: return
            val s = r.first
            val need = if (s.k == 0) 5f else if (s.k in 1 until DROP_SIZE.size) 2 * (DROP_SIZE[s.k] * g.u + 1) + 1 else 0f
            var a = r.second
            var b = r.third
            if (b - a < need) {
              a = ((a + b) / 2 - need / 2).coerceIn(lo, max(lo, hi - need))
              b = a + need
            }
            out += at(s, a, b - a, ++n)
            run = null
          }
          for (q in mine) {
            val code = if (q.kind in HomeBoard.SNOWY) 71 else if (q.kind == "drizzle" || (q.kind == null && sg?.p == "drizzle")) 53 else 61
            val a = xAt(maxOf(q.from, x.ts)).coerceIn(lo, hi)
            val b = xAt(minOf(q.to, t2)).coerceIn(lo, hi)
            val wet = if (q.wet) signOf(code, q.r) else null
            val cur = run
            if (cur != null && wet != null && cur.first == wet && abs(cur.third - a) < 0.5f) {
              run = Triple(cur.first, cur.second, b)
              continue
            }
            flush()
            if (wet != null && b > a) run = Triple(wet, a, b)
          }
          flush()
          return@forEachIndexed
        }
        if (sg != null && sg.shows) out += at(sg, lo, hi - lo)
      }
      out
    }

  /** The heights in degrees written on the band: the highest of each day and each moon's (once each, the two skies overlap), the first case's graduations. */
  val peaks: List<SkyLabel> = (first.peaks + rest.peaks).distinctBy { it.x.roundToInt() }
  val moonDegrees: List<SkyLabel> = (first.moonDegrees + rest.moonDegrees).distinctBy { it.x.roundToInt() }

  /** The graduations of the band at its left edge, but where the height of the sun or of a moon is written there. */
  val graduations: List<SkyLabel> =
    first.graduations.map { (deg, y) -> SkyLabel(6f, y - 2, "$deg°", 7.5f * g.u, Color.White.copy(alpha = 0.6f)) }.filter { l ->
      fun meets(x: Float, wide: Float, o: SkyLabel) = x < l.x + 14 * g.u && x + wide > l.x && o.baseline - o.size < l.baseline && o.baseline > l.baseline - l.size
      peaks.none { meets(it.x - 12, 24f, it) } && moonDegrees.none { meets(it.x - 1, 22f, it) }
    }

  /** The headers, coloured by the sunshine of their hour; the first says the time of now, the first hour of a day its name. */
  val heads: List<Color> = list.map { headGlass(hourSun(m, it.ts)) }
  val newDay: List<Boolean> = list.mapIndexed { i, x -> i > 0 && HomeBoard.localDay(x.ts, p.utcOffsetS) != HomeBoard.localDay(list[i - 1].ts, p.utcOffsetS) }

  /**
   * The headers of the hours and their colour: the time of now, the name of a new day, else the hour, all in white (the card's
   * since vigie-api #404): the accent of the time of now did not read on the gold of a sunny header.
   */
  val headLabels: List<Pair<String, Color>> =
    list.mapIndexed { i, x ->
      when {
        i == 0 -> HomeBoard.hm(max(now, h0), p.utcOffsetS)
        newDay[i] -> HomeBoard.dayName(HomeBoard.localDay(x.ts, p.utcOffsetS))
        else -> HomeBoard.hourOnly(x.ts, p.utcOffsetS)
      } to SkyColours.text
    }

  /** The temperatures over their curve: now's larger, in the first case. */
  val temps: List<Double> = list.mapIndexed { i, x -> if (i == 0) p.tempC ?: x.temp else x.temp }
  val points: List<Offset> =
    temps.let { t ->
      val mn = t.min()
      val mx = t.max()
      val amp = max(4.0, mx - mn)
      val low = (mn + mx) / 2 - amp / 2
      t.mapIndexed { i, v -> Offset(mid(i), (yT + hT - (v - low) / amp * hT).toFloat()) }
    }

  /**
   * The figures of the curve on the sky: now's (18 px, 24 px over its point), the hours' (15 px, 21 px
   * over), each in the colour of what it writes ([digits]).
   */
  val labels: List<SkyFigure> =
    points.mapIndexed { i, pt ->
      SkyFigure(Units.deg(temps[i]), temps[i], 0, pt.x, pt.y - (if (i > 0) 21 else 24), if (i > 0) 15f else 18f)
    }

  /** The line of 0 °C where the curve goes through it, under the curve; it gives way to the figures written across it. */
  val freeze: FreezeLayout? =
    run {
      val mn = temps.min()
      val amp = max(4.0, temps.max() - mn)
      val low = (mn + temps.max()) / 2 - amp / 2
      freezeLayout(temps, (yT + hT + low / amp * hT).toFloat(), wa, labels.map { figureBox(it.text, it.size, it.x, it.top) })
    }

  /**
   * The sunrise and the sunset: a point on the line of the sun, without their time (the owner, 2026-12-13: fewer figures on the
   * sky; the moon's arc says its rise and set).
   */
  val sunDots: List<Float> =
    m.days.flatMap { d -> listOfNotNull(d.rise, d.set) }.filter { it > max(now, h0) && it < t1 }.map { xAt(it) }

  /**
   * The first case: the light of the hour, the rain to come in it (the cover of each layer is no longer written beside its cloud,
   * the owner on 2026-12-13: the cloud itself says it).
   */
  val wm2: Double? = HomeBoard.skyHours(p, now)[h0]?.sw?.takeIf { it >= 1 }
  val mm0: Double = slots.filter { it.to > now }.sumOf { it.r * (it.to - it.from) / 3600 }

  /**
   * The colours of the rain written on the sky (the card's of vigie-api #403), in the classes of the radar: the rain to come in
   * the first case by its strongest rate ([mm0]), each amount under a case by itself, from the first class (an amount of 0.05 to
   * 0.099 mm is written « 0,1 mm », in the first class too).
   */
  fun rainInk0(pal: BoardPalette): Color = pal.rainInk(slots.filter { it.to > now }.maxOfOrNull { it.r } ?: 0.0)

  fun rainInk(pal: BoardPalette, mm: Double): Color = pal.rainInk(mm)

  /** The wind under each case: now's and the strongest gust of its quarter hours in the first. */
  val wind: List<WindCase> =
    run {
      val qg = p.shortTerm?.steps.orEmpty().filter { it.timeUtc >= h0 && it.timeUtc < h0 + 3600 }.mapNotNull { it.gustKmh }
      val gust0 = qg.maxOrNull() ?: p.gustKmh ?: list[0].gust
      list.mapIndexed { i, x -> if (i == 0) WindCase(p.windKmh ?: x.wind, gust0, p.windDeg ?: x.deg, first = true) else WindCase(x.wind, x.gust, x.deg) }
    }

  /** Where the falling drops give way: the curve, and each figure and time written on the sky. */
  val clearLine: Path by lazy { smoothPath(points) }
  val clearBoxes: List<Box> =
    run {
      val out = ArrayList<Box>()
      amounts.forEach { (x, _) -> out += Box(x - 20, base - 14, 40f, 14f) }
      points.forEachIndexed { i, pt -> out += Box(pt.x - (if (i > 0) 16 else 26), pt.y - (if (i > 0) 19 else 22), if (i > 0) 32f else 52f, if (i > 0) 18f else 22f) }
      peaks.forEach { out += Box(it.x - 12, it.baseline - it.size, 24f, it.size + 2) }
      moonDegrees.forEach { out += Box(it.x - 1, it.baseline - it.size, 22f, it.size + 2) }
      if (wm2 != null) out += Box(7f, base - 14, 52f, 14f)
      if (mm0 >= 0.05) out += Box(w1 - 50, base - band + 2, 44f, 14f)
      out
    }

  val falls: List<List<Fall>> = if (look.skyAnimation) fallsOf(signs, base) else emptyList()
  val flashes: List<Pair<Offset, Int>> = if (look.skyAnimation) signs.filter { it.s.bolt }.map { Offset(it.x + it.w / 2, it.y - 4) to it.seed } else emptyList()

  companion object {
    /** The plan of the hours in the sky style; null without the place (the clouds style then) or with too few hours. */
    fun of(p: PointNow, now: Long, w: Float, look: HomeLook): SkyHoursPlan? {
      val strip = HomeBoard.homeHours(p, now, w) ?: return null
      val h0 = strip.slots[0].ts
      val m = SkyModel.of(p, HomeBoard.skyHours(p, now), h0, h0 + strip.slots.size * 3600L) ?: return null
      return SkyHoursPlan(p, now, strip, w, look, m)
    }
  }
}

/** The drawing of the hours over the falls: the ribbon, the headers, the signs, the times, the curve, the first case's figures, the wind. */
internal fun DrawScope.drawSkyHoursTop(tm: TextMeasurer, h: SkyHoursPlan, pal: BoardPalette, accent: Color, moving: Boolean) {
  val k = density
  if (h.rib > 0) {
    val cases = (0 until h.n).map { h.left(it) to h.width(it) }
    rainRibbon(cases.take(1), h.first.under, h.first::xOf, h.base + 6, h.first.clip)
    rainRibbon(cases.drop(1), h.rest.under, h.rest::xOf, h.base + 6, h.rest.clip)
  }
  scale(k, Offset.Zero) {
    h.heads.forEachIndexed { i, c -> drawRoundRect(c, Offset(h.left(i) + 2, 0f), Size(h.width(i) - 4, h.hh - 3), CornerRadius(7f)) }
  }
  drawSigns(h.signs, moving)
  // The bolt of « Classique » at the top right of each stormy hour, in the colour of its level.
  h.bolts.forEach { (i, r) -> cardBolt(h.left(i) + h.width(i) - 19, h.hh + 3, 14f, stormColour(pal, r), rim = true) }
  scale(k, Offset.Zero) {
    h.sunDots.forEach {
      drawCircle(SkyColours.gold, 3f, Offset(it, h.base))
      drawCircle(SkyColours.halo, 3f, Offset(it, h.base), style = Stroke(1f))
    }
    h.newDay.forEachIndexed { i, d ->
      if (d) for ((a, b) in dashes(h.hh + 4, h.height - 4, 3f, 3f)) drawLine(Color.White.copy(alpha = 0.35f), Offset(h.left(i), a), Offset(h.left(i), b), 1f)
    }
    drawRoundRect(accent.copy(alpha = 0.8f), Offset(2.75f, 0.75f), Size(h.w1 - 5.5f, h.height - 1.5f), CornerRadius(10f), style = Stroke(1.5f))
  }
  // The line of 0 °C where the curve goes through it, under the curve ([SkyHoursPlan.freeze]).
  drawFreeze(tm, pal, h.freeze)
  scale(k, Offset.Zero) {
    // The curve of the temperatures, its colour along it.
    val stops = h.points.mapIndexed { i, pt -> (pt.x / h.wa).coerceIn(0f, 1f) to pal.temperature(h.temps[i]) }.distinctBy { it.first }
    val line = smoothPath(h.points)
    drawPath(line, SkyColours.halo.copy(alpha = 0.55f), style = Stroke(7f, cap = StrokeCap.Round))
    drawPath(line, if (stops.size > 1) androidx.compose.ui.graphics.Brush.horizontalGradient(*stops.toTypedArray(), startX = 0f, endX = h.wa) else androidx.compose.ui.graphics.SolidColor(pal.temperature(h.temps[0])), style = Stroke(3.2f, cap = StrokeCap.Round))
  }
  // The texts on the sky.
  h.labels.forEach { skyLabel(tm, it.text, it.x, it.top, it.size, it.ink(pal)) }
  // The heights of the sun and the moon in degrees, and the graduations of the band (the first case's: its left edge).
  h.peaks.forEach { skyLabel(tm, it) }
  h.moonDegrees.forEach { skyLabel(tm, it, align = -1) }
  h.graduations.forEach { skyLabel(tm, it, align = -1) }
  h.wm2?.let { skyLabel(tm, "${it.roundToInt()}${NB}W/m²", 7f, h.base - 15, 11f, SkyColours.gold, align = -1) }
  if (h.mm0 >= 0.05) skyLabel(tm, HomeBoard.mmText(h.mm0), h.w1 - 6, h.base - h.band + 1, 11f, h.rainInk0(pal), align = 1)
  h.amounts.forEach { (x, mm) -> skyLabel(tm, HomeBoard.mmText(mm), x, h.base - 15, 11f, h.rainInk(pal, mm)) }
  // At the foot of the sky, a bar of the slices in the colours of the rain (dry: a faint white).
  scale(k, Offset.Zero) {
    h.bar.filter { it.b - it.a > 1.5f }.forEach { q ->
      val c = if (q.r > 0) skyRainColour(max(q.r, 0.1)).copy(alpha = 0.95f) else Color.White.copy(alpha = 0.12f)
      drawRoundRect(c, Offset(q.a + 0.5f, h.base + 1), Size(q.b - q.a - 1, 3f), CornerRadius(1f))
    }
  }
  h.headLabels.forEachIndexed { i, (text, colour) -> skyLabel(tm, text, h.mid(i), 2f, 13f, colour, lineHeight = 1.17f) }
  drawSkyWind(tm, pal, h.look.skyWind, h.wind, h::left, h::width, h.yWind)
}

/** The days from tomorrow in the sky style: a case per day, its sky from midnight to midnight. */
internal class SkyDaysPlan private constructor(val p: PointNow, val now: Long, val list: List<HomeBoard.DayColumn>, val w: Float, val look: HomeLook, val m: SkyModel, val start: Long) {
  val g = SkyRows.DAYS
  val n = list.size
  val cw = w / max(2, minOf(n, HomeBoard.dayCols(w) - 1))
  val wa = cw * n
  val tight = cw < 50
  val t1 = start + n * 86_400L
  val hh = 26f
  val yT = hh + g.signs[1] + 29
  val hT = 26f
  val band = SKY_SUN_DAYS
  val rib = if (look.skyRain == SkyRain.Ribbon) SKY_RIBBON else 0f
  val base = yT + hT + 18 + band
  val yh = base + 3
  val hs = yh - hh
  val yRain = base + 6 + rib
  val yWind = yRain + 19
  val height = yWind + windHeight(look.skyWind)
  private val pps = cw / 86_400.0

  fun xOf(t: Long): Float = ((t - start) * pps).toFloat()

  private val steps =
    HomeBoard.rainAhead(p, now).map { x -> RainSpan(maxOf(x.at, now, start), x.at + x.s, x.mm / (x.s / 3600.0)) }.filter { it.to > it.from }
  val shown = steps.filter { it.from < t1 }

  val sky =
    SkyPaintSpec(
      m, start, pps, 0f, wa, hh, hs, g, base, band, height,
      (0 until n).map { RoundRect(cw * it + 2, hh, cw * it + cw - 2, height, CornerRadius(10f)) },
      steps,
      if (look.skyRain == SkyRain.Columns) byThree(shown, start) else shown,
      band - 6, 2f, look.skyRain, null, moonArcs(p.moonPasses),
    )

  private val storms = HomeBoard.stormByHour(p, now)

  /** The level of the storm of each day ([HomeBoard.stormOfDay]), for the bolt after its name; 0 none. */
  val stormDays: List<Int> = stormsOfDays(p, now, list)

  /** The level of the bolt after the name of each day ([dayBoltOf]): null, none. */
  val dayBolts: List<Int?> = stormDays.map(::dayBoltOf)

  /** The wettest hour of each day ([HomeBoard.dayRainPeaks]): the class of the radar its rain is written in. */
  val rainPeaks: List<Double?> = HomeBoard.dayRainPeaks(p, now, list)

  /** The rain of day [i] as written under its sky (« sec » or its chance under 0.5 mm, in grey); null unknown. */
  fun rainText(pal: BoardPalette, i: Int): Ink? = list[i].rainMm?.let { mm -> Ink(HomeBoard.dayRainText(mm, list[i].chance)!!, if (mm >= 0.5) dayRainTone(pal, rainPeaks[i]) else pal.t3) }

  /** Where the line of 0 °C is, the lows written across it going under it ([lowTop]); null where it is not drawn. */
  val zero: Float? by lazy(LazyThreadSafetyMode.NONE) { daysZero(frame, list, ::yOf) }

  /**
   * The line of 0 °C of the days ([daysFreeze]), giving way to the highs and lows [placed] on the curve and to those of the days
   * after it: 16 and 14 px, 27 px over and 7 under their point beside the curve; 15 and 13 px, 23 over and 6 under without it.
   */
  fun freezeWith(placed: List<PlacedTurn>): FreezeLayout? =
    if (frame == null) daysFreeze(null, list, cw, wa, ::yOf, placed, 15f, 13f, 23f, 6f) else daysFreeze(frame, list, cw, wa, ::yOf, placed, 16f, 14f, 27f, 7f)

  /** The one bolt of a stormy day: [at] its strongest hour in the clouds (dp), [lv] its level, [seed] its flash's. */
  class DayBolt(val at: Offset, val lv: Int, val seed: Int)

  /**
   * One bolt a day (by the hour they stood side by side in its narrow case), at its strongest hour, in the middle of the clouds
   * (the card's `stormPeakIn`); the signs of the hours keep no bolt of their own.
   */
  val bolts: List<DayBolt> =
    run {
      val from = now - Math.floorMod(now, 3600L)
      (0 until n).mapNotNull { i ->
        val a = max(start + i * 86_400L, from)
        val b = start + (i + 1) * 86_400L
        val pk = HomeBoard.stormPeakIn(storms, a, b) ?: return@mapNotNull null
        val lo = xOf(a) + 9
        val hi = xOf(b) - 9
        val x = if (lo <= hi) xOf(pk.at).coerceIn(lo, hi) else (lo + hi) / 2
        DayBolt(Offset(x, hh + (g.centre[1] + g.centre[2]) / 2 + 1), pk.level, (pk.at / 3600).toInt())
      }
    }

  /** Under the cloud, by the hour: the runs of hours with the same sign in their day. */
  val signs: List<SignAt> =
    run {
      val codes = hourCodes(p, now)
      val sy0 = hh + g.signs[0]
      val sy1 = hh + g.signs[1]
      val from = now - Math.floorMod(now, 3600L)
      val out = ArrayList<SignAt>()
      for (i in 0 until n) {
        val a = max(start + i * 86_400L, from)
        val b = start + (i + 1) * 86_400L
        var runT = 0L
        var runS: Sign? = null
        fun flush(end: Long) {
          val s = runS
          if (s != null && s.shows) out += SignAt(s, xOf(runT) + 0.5f, sy0, xOf(end) - xOf(runT) - 1, sy1 - sy0, g.u, (runT / 3600).toInt(), yh - 16, 16f, 0)
          runS = null
        }
        var t = a - Math.floorMod(a, 3600L)
        while (t < b) {
          val c = codes[t]
          val s = if (c != null) signOf(c.code, c.mm).copy(bolt = false) else Sign.NONE
          if (runS == null || runS != s) {
            flush(t)
            runT = max(t, a)
            runS = s
          }
          t += 3600
        }
        flush(b)
      }
      out
    }

  val heads: List<Color> = list.map { headGlass(it.share) }

  /** The one curve of the days (or their high and low), and where the falling drops give way. */
  val curve: DayCurve.Series? = CurveFrame.usable(DayCurve.prepare(p, list, now), 0, n)
  private fun on(i: Int) = curve != null && i < curve.curveColumns && curve.extremes(i) != null
  val lo: Double = floor(list.indices.minOf { if (on(it)) curve!!.extremes(it)!!.lo else list[it].tmin }) - 1
  val hi: Double = ceil(list.indices.maxOf { if (on(it)) curve!!.extremes(it)!!.hi else list[it].tmax }) + 1

  fun yOf(t: Double): Float = (yT + hT - (t - lo) / (hi - lo) * hT).toFloat()

  val frame: CurveFrame? = curve?.let { CurveFrame(it, 0, n, cw, ::yOf, yT - 30, base) }

  val wind: List<WindCase> = list.map { WindCase(it.windMax, it.gust, it.deg, day = true) }

  val falls: List<List<Fall>> = if (look.skyAnimation) fallsOf(signs, base) else emptyList()
  val flashes: List<Pair<Offset, Int>> = if (look.skyAnimation) bolts.map { it.at to it.seed } else emptyList()

  companion object {
    fun of(p: PointNow, now: Long, w: Float, look: HomeLook): SkyDaysPlan? {
      val today = HomeBoard.localDay(now, p.utcOffsetS)
      val list = HomeBoard.days(p, now, 15).filter { d -> HomeBoard.dayOf(d.date)?.let { it > today } == true }
      if (list.size < 2) return null
      val start = HomeBoard.dayOf(list[0].date)!! * 86_400 - p.utcOffsetS
      val m = SkyModel.of(p, HomeBoard.skyHours(p, now), start, start + list.size * 86_400L) ?: return null
      return SkyDaysPlan(p, now, list, w, look, m, start)
    }
  }
}

/** The temperatures of the days on the sky: the one curve with a halo (no veil, no nights), or their high and low; the dots filled. */
private fun DrawScope.skyTemps(tm: TextMeasurer, h: SkyDaysPlan, pal: BoardPalette, boxes: MutableList<Box>?, lines: MutableList<Path>?) {
  val k = density
  val f = h.frame
  val nc = f?.cols ?: 0
  val mx = h.list.mapIndexed { i, d -> Offset(h.cw * (i + 0.5f), h.yOf(d.tmax)) }
  val mn = h.list.mapIndexed { i, d -> Offset(h.cw * (i + 0.5f), h.yOf(d.tmin)) }
  fun dot(o: Offset, c: Color) {
    drawCircle(SkyColours.halo, 3.5f * k, Offset(o.x * k, o.y * k))
    drawCircle(c, 3.5f * k, Offset(o.x * k, o.y * k), style = Stroke(2.3f * k))
  }
  val placed = f?.let { placeDaily(tm, it, 16f, 14f, 27f, h.zero) }.orEmpty()
  // The line of 0 °C gives way to the figures written across it: the highs and lows of the curve, those of the other days.
  drawFreeze(tm, pal, h.freezeWith(placed))
  scale(k, Offset.Zero) {
    if (nc < h.n) {
      val a = mx.drop(nc)
      val b = mn.drop(nc)
      if (a.size > 1) {
        drawPath(
          Path().apply { smoothInto(this, a, true); smoothInto(this, b.reversed(), false); close() },
          androidx.compose.ui.graphics.Brush.verticalGradient(
            listOf(pal.temperature(h.list.drop(nc).map { it.tmax }.average()).copy(alpha = 0.2f), pal.temperature(h.list.drop(nc).map { it.tmin }.average()).copy(alpha = 0.16f)),
            startY = (a + b).minOf { it.y },
            endY = (a + b).maxOf { it.y },
          ),
        )
        drawPath(smoothPath(a), tempBrush(pal, h.list.map { it.tmax }, h.wa), style = Stroke(if (f == null) 3.5f else 4f, cap = StrokeCap.Round))
        drawPath(smoothPath(b), tempBrush(pal, h.list.map { it.tmin }, h.wa), style = Stroke(3f, cap = StrokeCap.Round))
        lines?.add(smoothPath(a))
        lines?.add(smoothPath(b))
      }
    }
    if (f != null) {
      val line = smoothPath(f.points)
      lines?.add(line)
      drawPath(line, SkyColours.halo.copy(alpha = 0.55f), style = Stroke(7f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
      val x0 = f.points.first().x
      val x1 = f.points.last().x
      val every = max(1, (f.hours.size + 47) / 48)
      val stops = f.hours.indices.filter { it == 0 || it == f.hours.size - 1 || it % every == 0 }.map { ((f.points[it].x - x0) / max(1f, x1 - x0)) to pal.temperature(f.hours[it].c) }
      drawPath(line, androidx.compose.ui.graphics.Brush.horizontalGradient(*stops.toTypedArray(), startX = x0, endX = x1), style = Stroke(3.5f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
  }
  h.list.forEachIndexed { i, d ->
    if (i < nc) return@forEachIndexed
    dot(mx[i], pal.temperature(d.tmax))
    dot(mn[i], pal.temperature(d.tmin))
    val big = if (f == null) 15f to 13f else 16f to 14f
    val up = if (f == null) 23f else 27f
    val low = lowTop(d.tmin, mn[i].y + (if (f == null) 6f else 7f), big.second * 1.2f, h.zero)
    skyLabel(tm, Units.deg(d.tmax), mx[i].x, mx[i].y - up, big.first, pal.temperature(d.tmax))
    skyLabel(tm, Units.deg(d.tmin), mn[i].x, low, big.second, pal.temperature(d.tmin), FontWeight.Medium)
    if (f == null) {
      boxes?.add(Box(mx[i].x - 15, mx[i].y - 21, 30f, 18f))
      boxes?.add(Box(mn[i].x - 15, low + 2, 30f, 16f))
    } else {
      boxes?.add(Box(mx[i].x - 16, mx[i].y - 26, 32f, 19f))
      boxes?.add(Box(mn[i].x - 16, low + 1, 32f, 17f))
    }
  }
  placed.forEach { t ->
    val c = pal.temperature(t.value)
    dot(t.at, c)
    val cx = t.box.x + t.box.w / 2
    if (t.peak) skyLabel(tm, t.text, cx, t.box.y, 16f, c) else skyLabel(tm, t.text, cx, t.box.y, 14f, c, FontWeight.Medium)
    boxes?.add(Box(t.box.x, t.box.y, t.box.w, t.box.h))
  }
}

/** The lanes and the boxes the falling drops of the days give way to: those of [skyTemps], gathered without drawing. */
internal class DaysClear(val lines: List<Path>, val boxes: List<Box>)

/** The drawing of the days over the falls: the ribbon, the headers, the wind, the signs, the curve, the rain of each day. */
internal fun DrawScope.drawSkyDaysTop(tm: TextMeasurer, h: SkyDaysPlan, pal: BoardPalette, moving: Boolean, clear: MutableList<Any>?) {
  val k = density
  if (h.rib > 0) rainRibbon((0 until h.n).map { h.cw * it to h.cw }, h.shown, h::xOf, h.base + 6, h.sky.clip)
  scale(k, Offset.Zero) { h.heads.forEachIndexed { i, c -> drawRoundRect(c, Offset(h.cw * i + 2, 0f), Size(h.cw - 4, h.hh - 4), CornerRadius(8f)) } }
  drawSkyWind(tm, pal, h.look.skyWind, h.wind, { h.cw * it }, { h.cw }, h.yWind)
  drawSigns(h.signs, moving)
  h.bolts.forEach { skyBolt(it.at, h.g.u * SKY_BOLT_K, it.lv) }
  val boxes = ArrayList<Box>()
  val lines = ArrayList<Path>()
  skyTemps(tm, h, pal, boxes, lines)
  clear?.let {
    it.clear()
    it += DaysClear(lines, boxes)
  }
  h.list.forEachIndexed { i, d ->
    val bolt = h.dayBolts[i]?.let { stormColour(pal, it) }
    nameWithBolt(tm, if (h.tight) d.nameShort else d.name, h.cw * (i + 0.5f) * k, 2f, 15f, SkyColours.text, bolt, shadow = Shadow(SkyColours.halo, Offset.Zero, 3f * k))
    h.rainText(pal, i)?.let { skyLabel(tm, it.text, h.cw * (i + 0.5f), h.yRain, if (h.tight) 11f else 13f, it.colour, lineHeight = 1f) }
  }
}

// ----------------------------------------------------------------------------------------------------------- blocks

/** Whether the phone asks for less motion (the animations turned off in its settings). */
@Composable
private fun lessMotion(): Boolean {
  val context = LocalContext.current
  return Motion.off || remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/**
 * The seconds the drops have fallen, at each frame while [on]; it stops where it is when [on] turns false (the strip out of
 * sight) and goes on from there.
 */
@Composable
private fun skyClock(on: Boolean): () -> Float {
  var t by remember { mutableFloatStateOf(0f) }
  if (on) {
    LaunchedEffect(Unit) {
      val start = withFrameNanos { it } - (t * 1e9).toLong()
      while (true) withFrameNanos { t = (it - start) / 1e9f }
    }
  }
  return { t }
}

/**
 * One layer of the drawn sky, [draw] over the whole strip ([wa] wide). [window]: kept as a picture of the part under the window
 * only (an offscreen layer [w] wide, and as much as the strip goes past its column on each side, that stays under the window), which the phone draws again when the strip scrolls but not at
 * each frame of the drops falling between two such layers. Without it each frame of the drops drew the whole sky again; a picture
 * of the whole strip instead would be about 12 700 px wide for the hours on a phone, 34 MB a layer (2026-12-13, Pixel 6 Pro).
 */
@Composable
private fun SkyLayer(scroll: ScrollState, w: Float, wa: Float, height: Float, window: Boolean, draw: DrawScope.() -> Unit) {
  if (!window) {
    Canvas(Modifier.width(wa.dp).height(height.dp).graphicsLayer()) { draw() }
    return
  }
  val out = LocalBleed.current
  val inView = LocalPageInView.current
  Box(
    Modifier.layout { m, _ ->
        val b = out.roundToPx()
        val p = m.measure(Constraints.fixed(w.dp.roundToPx() + 2 * b, height.dp.roundToPx()))
        layout(p.width - 2 * b, p.height) { p.place(scroll.value - b, 0) }
      }
      .graphicsLayer { compositingStrategy = if (inView()) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
  ) {
    Canvas(
      Modifier.layout { m, c ->
          val p = m.measure(Constraints.fixed(wa.dp.roundToPx(), height.dp.roundToPx()))
          layout(c.maxWidth, p.height) { p.place(out.roundToPx() - scroll.value, 0) }
        }
        .graphicsLayer()
    ) {
      draw()
    }
  }
}

/** Whether the node is on the screen at all (not scrolled out of the page), into [seen]: the drops stop falling out of sight. */
private fun Modifier.inSight(seen: (Boolean) -> Unit): Modifier = onGloballyPositioned { seen(!it.boundsInWindow().isEmpty) }

/** The part of the strip under the window, in dp: from [ScrollState.value] (px), [w] wide and [out] more on each side. */
private fun DrawScope.shownPart(scroll: ScrollState, w: Float, out: Float): ClosedFloatingPointRange<Float> = (scroll.value / density).let { it - out..it + w + out }

/**
 * The hours in the sky style: one picture of the sky still, or, when the drops fall, the sky, the falling drops (only those under
 * the window, redrawn at each frame), then a picture of the rest over them.
 */
@Composable
internal fun SkyHoursView(h: SkyHoursPlan, w: Float, pal: BoardPalette, onDay: OpenDay? = null) {
  val tm = rememberBoardMeasurer()
  val moving = h.look.skyAnimation && !lessMotion() && (h.falls.any { it.isNotEmpty() } || h.flashes.isNotEmpty())
  var seen by remember { mutableStateOf(true) }
  val clock = skyClock(moving && seen)
  val clips = remember(h) { listOf(h.first.clip, h.rest.clip) }
  val band = remember(h) { fallBand(h.falls) }
  val lines = remember(h) { listOf(h.clearLine) }
  val dark = BoardPalette.Dark
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    SectionHeader(HomeBoard.hoursTitle(h.n, 1, NB), pal, onDay?.let { { it(HomeBoard.localDay(h.now, h.p.utcOffsetS), null) } }) {}
    val cells = remember(h, onDay) { onDay?.let { hourCells(h.p, h.now, h.list.map { s -> s.ts }, h::left, h::width, it) } }
    val out = LocalBleed.current.value
    ScrollStripBox(w, h.height, cells) { scroll ->
      Box(Modifier.width(h.wa.dp).height(h.height.dp).inSight { seen = it }) {
        if (moving) {
          SkyLayer(scroll, w, h.wa, h.height, true) {
            drawSkyUnder(h.first)
            drawSkyUnder(h.rest)
          }
          Canvas(Modifier.width(h.wa.dp).height(h.height.dp).graphicsLayer()) { drawFalls(h.falls, band, clips, lines, h.clearBoxes, h.flashes, clock(), shownPart(scroll, w, out)) }
          SkyLayer(scroll, w, h.wa, h.height, true) {
            drawSkyOver(h.first)
            drawSkyOver(h.rest)
            drawSkyHoursTop(tm, h, dark, pal.accent, true)
          }
        } else {
          SkyLayer(scroll, w, h.wa, h.height, false) {
            drawSkyUnder(h.first)
            drawSkyUnder(h.rest)
            drawSkyOver(h.first)
            drawSkyOver(h.rest)
            drawSkyHoursTop(tm, h, dark, pal.accent, false)
          }
        }
      }
    }
  }
}

/**
 * The days in the sky style: the title (« max et min » from 352 dp where the one curve is not drawn) and the scale of the rain in
 * the blues of the sky, [tighter] where the title leaves little room, then the strip.
 */
@Composable
internal fun SkyDaysView(h: SkyDaysPlan, w: Float, pal: BoardPalette, tighter: Boolean, onDay: OpenDay? = null, open: (() -> Unit)? = null) {
  val tm = rememberBoardMeasurer()
  val moving = h.look.skyAnimation && !lessMotion() && (h.falls.any { it.isNotEmpty() } || h.flashes.isNotEmpty())
  var seen by remember { mutableStateOf(true) }
  val clock = skyClock(moving && seen)
  val clear = remember(h) { ArrayList<Any>() }
  val clips = remember(h) { listOf(h.sky.clip) }
  val band = remember(h) { fallBand(h.falls) }
  val dark = BoardPalette.Dark
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    SectionHeader(HomeBoard.daysTitle(h.n, !(w < 352 || h.curve != null), NB), pal, open) { RainScale(pal, tighter, SKY_RAIN.map { it.second }) }
    val cells = remember(h, onDay) { onDay?.let { dayCells(h.p, h.list.map { d -> d.date }, h.cw, it) } }
    val out = LocalBleed.current.value
    ScrollStripBox(w, h.height, cells) { scroll ->
      Box(Modifier.width(h.wa.dp).height(h.height.dp).inSight { seen = it }) {
        if (moving) {
          SkyLayer(scroll, w, h.wa, h.height, true) { drawSkyUnder(h.sky) }
          Canvas(Modifier.width(h.wa.dp).height(h.height.dp).graphicsLayer()) {
            val c = clear.firstOrNull() as? DaysClear
            drawFalls(h.falls, band, clips, c?.lines.orEmpty(), c?.boxes.orEmpty(), h.flashes, clock(), shownPart(scroll, w, out))
          }
          SkyLayer(scroll, w, h.wa, h.height, true) {
            drawSkyOver(h.sky)
            drawSkyDaysTop(tm, h, dark, true, clear)
          }
        } else {
          SkyLayer(scroll, w, h.wa, h.height, false) {
            drawSkyUnder(h.sky)
            drawSkyOver(h.sky)
            drawSkyDaysTop(tm, h, dark, false, clear)
          }
        }
      }
    }
  }
}
