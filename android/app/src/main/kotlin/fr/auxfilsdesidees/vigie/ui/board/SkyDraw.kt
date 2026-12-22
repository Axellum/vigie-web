package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkyRain
import fr.auxfilsdesidees.vigie.data.SkyWind
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.smoothPath
import fr.auxfilsdesidees.vigie.ui.windArrow
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * The drawn sky of the Accueil (the card's `hoursSky`, `daysSky` and `skyPaint` of 2026-12-13): for each case its sky, coloured
 * by its share of sun, night to day with the dawn and the dusk, its stars, its three layers of clouds packed in its top, what
 * falls under them, the ground, the arc of the sun filled with its light, the path of the moon, the rain in a veil, a ribbon or
 * columns, the temperatures over their curve; under it the wind in a band, pills or a line. Its geometry is in dp, the card's
 * px; the drawing is scaled by the density once, the texts are measured apart. Three layers, so that the drops can fall between
 * them without the rest being drawn again at each frame: under ([drawSkyUnder]), the falls ([drawFalls]), over ([drawSkyOver]).
 */

/** A step of the rain: [from] to [to] at [r] mm/h. */
internal data class RainSpan(val from: Long, val to: Long, val r: Double)

/** What one sky of a strip is (the card's `skyPaint` options): the times of its x, its rows, its arc of the sun, its clip. */
internal class SkyPaintSpec(
  val m: SkyModel,
  val t0: Long,
  val pps: Double,
  val x0: Float,
  val wa: Float,
  val top: Float,
  val hs: Float,
  val g: SkyRows,
  val base: Float,
  val sunH: Float,
  val bottom: Float,
  val clip: List<RoundRect>,
  val rain: List<RainSpan>,
  val under: List<RainSpan>,
  val underFull: Float,
  val underGap: Float,
  val skyRain: SkyRain,
  val past: Long?,
  val moon: List<MoonArc>,
  /** The hours write the heights in degrees (the highest of each day, the moon's) and graduate the band; the days do not. */
  val degrees: Boolean = false,
) {
  fun xOf(t: Double): Float = (x0 + (t - t0) * pps).toFloat()

  fun xOf(t: Long): Float = xOf(t.toDouble())

  val hourPx: Float = (3600 * pps).toFloat()
  val x1: Float = x0 - hourPx - 40
  val x2: Float = x0 + wa + hourPx + 40

  fun inView(t: Double): Boolean = xOf(t).let { it > x1 && it < x2 }

  /** The box around all the cases. */
  val clipBounds: Rect = if (clip.isEmpty()) Rect.Zero else Rect(clip.minOf { it.left }, clip.minOf { it.top }, clip.maxOf { it.right }, clip.maxOf { it.bottom })

  /** The marks of the colour of the sky: the middle of each hour and around each sunrise and sunset, in view, in order. */
  val marks: List<Double> by lazy {
    val out = ArrayList<Double>()
    m.hours.forEach { h -> (h.t + 1800.0).let { if (inView(it)) out += it } }
    for (d in m.days) for (e in listOfNotNull(d.rise, d.set)) for (k in intArrayOf(-2520, -1260, 0, 1260, 2520)) (e + k.toDouble()).let { if (inView(it)) out += it }
    out.sort()
    out
  }

  val yh: Float
    get() = top + hs

  private val step: Double = (4 / pps).coerceIn(300.0, 1800.0)

  /** The points of the arc of a day from its sunrise to its sunset: where, how high (0 to 1 of the band) and how much of it is lit. */
  fun sunPoints(rise: Long, set: Long): List<SunPoint> {
    val pts = ArrayList<SunPoint>()
    var t = rise.toDouble()
    val dt = min(step, (set - rise) / 12.0)
    while (true) {
      val tt = min(t, set.toDouble())
      pts += SunPoint(tt, xOf(tt), m.height(tt), m.light(tt))
      if (tt >= set) break
      t += dt
    }
    return pts
  }

  /** The days whose arc is in view, with their sunrise and sunset. */
  fun daysInView(): List<Triple<SunSpan, Long, Long>> =
    m.days.mapNotNull { d ->
      val rise = d.rise ?: return@mapNotNull null
      val set = d.set ?: return@mapNotNull null
      if (set <= rise || xOf(set) < x1 || xOf(rise) > x2) null else Triple(d, rise, set)
    }

  /**
   * The highest the sun goes each day, in degrees, over its arc (inside it when the arc is high), where its top is in view: the
   * card's `peaks`. [SkyLabel.baseline] is the row of the text's foot.
   */
  val peaks: List<SkyLabel> by lazy {
    if (!degrees) return@lazy emptyList()
    daysInView().mapNotNull { (_, rise, set) ->
      val pk = sunPoints(rise, set).maxByOrNull { it.a } ?: return@mapNotNull null
      if (pk.a <= 0.03 || pk.x <= x1 + 10 || pk.x >= x2 - 10) return@mapNotNull null
      var best = -90.0
      var t = pk.t - step
      while (t <= pk.t + step) {
        best = max(best, m.elev(t))
        t += step / 12
      }
      val top = base - pk.a * sunH
      SkyLabel(pk.x, (if (pk.a > 0.62) top + 12 * g.u else top - 3).toFloat(), "${Math.round(best)}°", 9.5f * g.u, Color.White.copy(alpha = 0.95f))
    }
  }

  /** The graduations of the band, 30° and 60° where the sun gets there: their height over the base. */
  val graduations: List<Pair<Int, Float>> by lazy {
    if (!degrees) emptyList() else listOf(30, 60).filter { it < m.ref - 2 }.map { it to (base - it / m.ref * sunH).toFloat() }
  }

  /** The height of each moon at its transit, in degrees, beside its disc, where the hours write the sun's. */
  val moonDegrees: List<SkyLabel> by lazy {
    if (!degrees) return@lazy emptyList()
    moon.mapNotNull { p ->
      val alt = p.alt ?: return@mapNotNull null
      val xt = xOf(p.top)
      if (xt < x0 - 0.5f || xt > x0 + wa + 0.5f) return@mapNotNull null
      val yd = moonDiscY(p)
      SkyLabel(xt + moonDiscRadius() + 3, (yd + 3.2 * g.u).toFloat(), "${Math.round(alt)}°", 9f * g.u, SkyColours.moonLine.copy(alpha = 0.95f))
    }
  }

  fun moonDiscRadius(): Float = if (hourPx > 10) 7f else 5.5f

  /** The row of the middle of the disc of a moon at its top: on the top of its arc, whatever its height (over the band for a moon higher than the sun's highest day). */
  fun moonDiscY(p: MoonArc): Float = (base - moonHeight(m.ref, p, p.top.toDouble()) * sunH).toFloat()
}

/** A point of the arc of the sun: [x], its height [a] (0 to 1 of the band) and the light forecast [l] (−1 unknown). */
internal class SunPoint(val t: Double, val x: Float, val a: Double, val l: Double)

/** A text written on the sky at [x] (its middle, or its left for the moon), its foot on the row [baseline], dp. */
internal class SkyLabel(val x: Float, val baseline: Float, val text: String, val size: Float, val colour: Color)

/** A sign under the cloud of a case or a run of hours: where, its seed, the zone of the fog, whether its drops fall and where. */
internal class SignAt(val s: Sign, val x: Float, val y: Float, val w: Float, val h: Float, val u: Float, val seed: Int, val fy: Float, val fh: Float, val fall: Int)

/** A drop falling to the ground: from (x, y), its level, its colour, its phase, how far it falls. */
internal class Fall(val x: Float, val y: Float, val k: Int, val r: Float, val tone: Color, val d: Float, val dist: Float, val drizzle: Boolean)

/** A box written on the sky: the drops give way to it, and to a lane along each curve. */
internal data class Box(val x: Float, val y: Float, val w: Float, val h: Float)

// ------------------------------------------------------------------------------------------------------------- layers

/** The sky under the falls: its colour, its two veils, its stars, the glow of the dawn and the dusk, the veil of the rain, the clouds, the ground. */
internal fun DrawScope.drawSkyUnder(o: SkyPaintSpec) {
  scale(density, Offset.Zero) {
    inCases(o) {
      val m = o.m
      val top = o.top
      val hs = o.hs
      val x1 = o.x1
      val x2 = o.x2
      // The colour of the sky at each moment: grey to blue with the share of sun, night to day with the dawn and the dusk.
      fun tint(t: Double) = mixSrgb(SkyColours.night, mixSrgb(SkyColours.grey, SkyColours.blue, m.share(t).coerceIn(0.0, 1.0).toFloat()), m.dawn(t).toFloat())
      stripes(o, top, hs) { t -> tint(t) }
      drawRect(
        Brush.verticalGradient(0f to SkyColours.shade.copy(alpha = 0.4f), 0.62f to SkyColours.shade.copy(alpha = 0f), 0.62f to SkyColours.veil.copy(alpha = 0f), 1f to SkyColours.veil.copy(alpha = 0.12f), startY = top, endY = top + hs),
        Offset(x1, top),
        Size(x2 - x1, hs),
      )
      // The stars of the dark hours, veiled by the middle and low clouds.
      val g = o.g
      m.hours.forEachIndexed { i, h ->
        val mid = h.t + 1800.0
        val veil = 1 - 0.95 * h.cover
        if (!o.inView(mid) || veil < 0.12 || !m.dark(mid)) return@forEachIndexed
        val abs = ((m.t0Hour / 3600 + i) and 0xffffffL).toInt()
        for (k in 0 until g.stars) {
          val key = abs * 16 + k * 4
          val xf = skyHash(key) and 255L
          val yf = skyHash(key + 1) and 255L
          val rf = skyHash(key + 2) and 255L
          val af = skyHash(key + 3) and 255L
          drawCircle(
            SkyColours.star.copy(alpha = ((0.3 + 0.55 * af / 255) * veil).toFloat().coerceIn(0f, 1f)),
            ((0.8 + 0.9 * rf / 255) * g.u).toFloat(),
            Offset(o.xOf(h.t + xf * 3600.0 / 256), top + 3 + yf / 255f * (hs - 10)),
          )
        }
      }
      // The glow of the dawn and the dusk: half an ellipse on the foot of the sky, paler under the clouds.
      for (d in m.days) {
        if (d.rise == null || d.set == null) continue
        for (e in longArrayOf(d.rise, d.set)) {
          val rx = max(o.hourPx * 1.6f, 14f)
          val x = o.xOf(e)
          if (x < x1 - rx || x > x2 + rx) continue
          val h = m.hourAt(e.toDouble())
          val op = ((0.2 + 0.6 * (1 - 0.8 * h.cover)) * 0.547).toFloat()
          val ry = min(rx * 0.45f, hs * 0.6f)
          scale(1f, ry / rx, Offset(x, o.yh)) {
            drawCircle(Brush.radialGradient(0f to SkyColours.dawn, 1f to SkyColours.dawn.copy(alpha = 0f), center = Offset(x, o.yh), radius = rx), rx, Offset(x, o.yh), alpha = op)
          }
        }
      }
      // The veil of the rain under the low cloud, 13 to 40 % with its strength: blue by day, the shade of the sky at night.
      for (b in o.rain) {
        if (b.r < 0.1) continue
        val k = (ln(b.r / 0.05) / ln(640.0)).coerceIn(0.0, 1.0)
        val xa = o.xOf(b.from)
        val xb = o.xOf(b.to)
        if (xb < x1 || xa > x2) continue
        val op = 0.13 + 0.27 * k
        val day = m.dawn((b.from + b.to) / 2.0).coerceIn(0.0, 1.0)
        for ((col, f) in listOf(SkyColours.rainVeil to day, SkyColours.shade to 1 - day)) {
          if (f * op < 0.01) continue
          val y = top + g.centre[2]
          drawRect(
            Brush.verticalGradient(0f to col.copy(alpha = 0.15f), 0.35f to col, 1f to col.copy(alpha = 0.55f), startY = y, endY = top + hs),
            Offset(xa, y),
            Size(xb - xa, top + hs - y),
            alpha = (op * f).toFloat(),
          )
        }
      }
      // The three layers: as thick as they cover, eased from the middle of one hour to the next, averaged over `g.smooth` hours.
      for (k in 0 until 3) cloudLayer(o, k)
      // The ground under the sky, its edge golden.
      drawRect(SkyColours.ground, Offset(x1, o.yh), Size(x2 - x1, o.bottom - o.yh))
      drawRect(SkyColours.gold.copy(alpha = 0.45f), Offset(x1, o.yh), Size(x2 - x1, 1f))
    }
  }
}

/**
 * A colour along the sky drawn as stripes between its marks, each a gradient from one to the next (no gradient of a hundred
 * stops, which Android 8 does not draw well). The edges of the stripes are on the pixels of the screen, so that two stripes
 * neither overlap nor leave a gap: no seam shows where they meet.
 */
private fun DrawScope.stripes(o: SkyPaintSpec, y: Float, h: Float, blend: BlendMode = BlendMode.SrcOver, colour: (Double) -> Color) {
  val k = drawContext.density.density
  fun snap(x: Float) = (x * k).roundToInt() / k
  val marks = o.marks
  val x1 = snap(o.x1)
  val x2 = snap(o.x2)
  if (marks.isEmpty()) {
    drawRect(colour(o.t0 + o.wa / 2 / o.pps), Offset(x1, y), Size(x2 - x1, h), blendMode = blend)
    return
  }
  var a = snap(o.xOf(marks.first()))
  drawRect(colour(marks.first()), Offset(x1, y), Size(a - x1, h), blendMode = blend)
  for (i in 0 until marks.size - 1) {
    val b = snap(o.xOf(marks[i + 1]))
    if (b > a) {
      drawRect(Brush.horizontalGradient(listOf(colour(marks[i]), colour(marks[i + 1])), startX = o.xOf(marks[i]), endX = o.xOf(marks[i + 1])), Offset(a, y), Size(b - a, h), blendMode = blend)
      a = b
    }
  }
  drawRect(colour(marks.last()), Offset(a, y), Size(x2 - a, h), blendMode = blend)
}

/** One layer of clouds ([k]: 0 high, 1 middle, 2 low): grey at night, white to its foot by day, through the dawn. */
private fun DrawScope.cloudLayer(o: SkyPaintSpec, k: Int) {
  val m = o.m
  val g = o.g
  val n = m.n
  val v = DoubleArray(n) { i ->
    var a = 0.0
    var c = 0
    for (j in i - (g.smooth shr 1)..i + (g.smooth shr 1)) if (j in 0 until n) {
      a += m.hours[j].layer[k]
      c++
    }
    if (c > 0) a / c else 0.0
  }
  val dem = FloatArray(n) { i -> ((if (v[i] > 0.03) 0.6 else v[i] / 0.03 * 0.6) + v[i] * g.thick[k] / 2).toFloat() }
  val most = dem.max()
  if (most <= 0f) return
  val cy = o.top + g.centre[k]
  val xs = FloatArray(n) { o.xOf(m.hours[it].t + 1800.0) }
  val path = Path()
  var a = 0
  while (a < n - 1) {
    if (!(dem[a] > 0 || dem[a + 1] > 0)) {
      a++
      continue
    }
    var b = a
    while (b < n - 1 && (dem[b] > 0 || dem[b + 1] > 0)) b++
    if (xs[b] >= o.x1 && xs[a] <= o.x2) {
      path.moveTo(xs[a], cy - dem[a])
      for (i in a until b) {
        val h3 = (xs[i + 1] - xs[i]) / 3
        path.cubicTo(xs[i] + h3, cy - dem[i], xs[i + 1] - h3, cy - dem[i + 1], xs[i + 1], cy - dem[i + 1])
      }
      path.lineTo(xs[b], cy + dem[b])
      for (i in b downTo a + 1) {
        val h3 = (xs[i] - xs[i - 1]) / 3
        path.cubicTo(xs[i] - h3, cy + dem[i], xs[i - 1] + h3, cy + dem[i - 1], xs[i - 1], cy + dem[i - 1])
      }
      path.close()
    }
    a = max(b, a + 1)
  }
  val bounds = Rect(o.x1, o.top - 2, o.x2, o.top + o.hs + 2)
  drawContext.canvas.saveLayer(bounds, Paint().apply { alpha = SkyColours.layer[k] })
  drawPath(path, SkyColours.cloudNight)
  drawContext.canvas.saveLayer(bounds, Paint())
  drawPath(path, Brush.verticalGradient(listOf(SkyColours.cloudTop, SkyColours.cloudFoot), startY = cy - most, endY = cy + most))
  stripes(o, o.top - 2, o.hs + 4, BlendMode.DstIn) { t -> Color.White.copy(alpha = m.dawn(t).toFloat().coerceIn(0f, 1f)) }
  drawContext.canvas.restore()
  drawContext.canvas.restore()
}

/**
 * The sky over the falls: the path of the moon, the light in the arc of the sun, the rain under its strokes, the strokes, the
 * dots of the moonrise and the moonset, the line of the horizon, today's past dimmed; then the discs of the moon, out of the clip.
 */
internal fun DrawScope.drawSkyOver(o: SkyPaintSpec) {
  scale(density, Offset.Zero) {
    val m = o.m
    val base = o.base
    val moonDiscs = ArrayList<() -> Unit>()
    inCases(o) {
      // The moon: its arc filled in silver dots with the moonlight to expect, its stroke brighter where it is seen.
      val hm = o.sunH
      val step = (4 / o.pps).coerceIn(300.0, 1800.0)
      val rD = o.moonDiscRadius()
      for (p in o.moon) {
        if (o.xOf(p.set) < o.x1 || o.xOf(p.rise) > o.x2) continue
        fun seen(t: Double) = p.lit * (1 - 0.95 * m.cover(t)) * (1 - m.dawn(t))
        val ts = ArrayList<Double>()
        var t = p.rise.toDouble()
        val dt = min(step, (p.set - p.rise) / 16.0)
        while (t < p.set) {
          ts += t
          t += dt
        }
        ts += p.top.toDouble()
        ts += p.set.toDouble()
        ts.sort()
        val fill = ts.map { Offset(o.xOf(it), (base - moonHeight(m.ref, p, it) * hm * seen(it)).toFloat()) }
        val area = Path().apply {
          moveTo(o.xOf(p.rise), base)
          smoothFrom(this, fill)
          lineTo(o.xOf(p.set), base)
          close()
        }
        moonDots(area, o.xOf(p.rise), o.xOf(p.set), base - hm - 2, base)
        val line = ts.map { Offset(o.xOf(it), (base - moonHeight(m.ref, p, it) * hm).toFloat()) }
        val xa = o.xOf(p.rise)
        val xb = o.xOf(p.set)
        val every = max(1, ceil(ts.size / 32.0).toInt())
        val stops =
          ts.indices.filter { it % every == 0 || it == ts.size - 1 }.map { i ->
            ((o.xOf(ts[i]) - xa) / max(1f, xb - xa)).coerceIn(0f, 1f) to SkyColours.moonLine.copy(alpha = (0.4 + 0.6 * (seen(ts[i]) / max(p.lit, 0.01)).coerceIn(0.0, 1.0)).toFloat())
          }
        drawPath(smoothPath(line), Brush.horizontalGradient(*stops.toTypedArray(), startX = xa, endX = xb), style = Stroke(1.6f * o.g.u, cap = StrokeCap.Round))
        val xt = o.xOf(p.top)
        if (xt >= o.x0 - 0.5f && xt <= o.x0 + o.wa + 0.5f) moonDiscs += { moonFace(xt, o.moonDiscY(p), rD, p, seen(p.top.toDouble())) }
      }
      // The arc of the sun filled with its light, then the rain under its strokes, then its strokes.
      val strokes = ArrayList<() -> Unit>()
      // The graduations of the band (30° and 60° when the sun gets there); their figures are written with the texts of the strip.
      for ((_, y) in o.graduations) strokes += { drawRect(Color.White.copy(alpha = 0.2f), Offset(o.x1, y), Size(o.x2 - o.x1, 0.7f)) }
      for ((d, rise, set) in o.daysInView()) {
        val pts = o.sunPoints(rise, set)
        // The two days of reference, dotted behind the arc, over the whole day.
        val (high, low) = m.references
        for ((v, col) in listOf(low to SKY_SUN_REF_LOW, high to SKY_SUN_REF_HIGH)) {
          val q = ArrayList<Offset>()
          v.forEachIndexed { k, e -> if (e > 0.004) q += Offset(o.xOf(d.start + k * 900L), (base - e * o.sunH).toFloat()) }
          if (q.size > 1) {
            val u = o.g.u
            drawPath(smoothPath(q), col.copy(alpha = 0.6f), style = Stroke(1.1f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * u, 3 * u))))
          }
        }
        var run = ArrayList<SunPoint>()
        fun flush() {
          if (run.size > 1) {
            val line = run.map { Offset(it.x, (base - max(0.0, it.l) * max(0.0, it.a) * o.sunH).toFloat()) }
            val fill = Path().apply {
              moveTo(run.first().x, base)
              smoothFrom(this, line)
              lineTo(run.last().x, base)
              close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(SkyColours.gold.copy(alpha = 0.74f), SkyColours.gold.copy(alpha = 0.23f)), startY = base - o.sunH, endY = base))
            val stroke = smoothPath(line)
            strokes += { drawPath(stroke, SkyColours.gold, style = Stroke(1.6f * o.g.u, join = StrokeJoin.Round)) }
          }
          run = ArrayList()
        }
        for (q in pts) if (q.l > 0) run += q else flush()
        flush()
        val arc = smoothPath(pts.map { Offset(it.x, (base - max(0.0, it.a) * o.sunH).toFloat()) })
        val xa = pts.first().x
        val xb = pts.last().x
        val every = max(1, ceil(pts.size / 32.0).toInt())
        val stops =
          pts.indices.filter { it % every == 0 || it == pts.size - 1 }.map { i ->
            ((pts[i].x - xa) / max(1f, xb - xa)).coerceIn(0f, 1f) to mixSrgb(SkyColours.pale, SkyColours.gold, m.share(pts[i].t).coerceIn(0.0, 1.0).pow(0.6).toFloat())
          }
        val brush = Brush.horizontalGradient(*stops.toTypedArray(), startX = xa, endX = xb)
        strokes += { drawPath(arc, brush, style = Stroke(o.g.line, cap = StrokeCap.Round)) }
      }
      when (o.skyRain) {
        SkyRain.Veil -> rainCurtain(o.under, o::xOf, base, o.underFull)
        SkyRain.Columns -> rainColumns(o.under, o::xOf, base, o.underFull * 0.6f, o.underGap)
        SkyRain.Ribbon -> Unit
      }
      strokes.forEach { it() }
      for (p in o.moon) {
        if (o.xOf(p.set) < o.x1 || o.xOf(p.rise) > o.x2) continue
        for (e in longArrayOf(p.rise, p.set)) {
          drawCircle(SkyColours.moonLit, 2.4f, Offset(o.xOf(e), base))
          drawCircle(SkyColours.halo, 2.4f, Offset(o.xOf(e), base), style = Stroke(1f))
        }
      }
      drawRect(Color.White.copy(alpha = 0.14f), Offset(o.x1, base), Size(o.x2 - o.x1, 1f))
      val past = o.past
      if (past != null && past > o.t0) drawRect(SkyColours.past.copy(alpha = 0.42f), Offset(o.x1, o.top), Size(o.xOf(past) - o.x1, o.bottom - o.top))
    }
    moonDiscs.forEach { it() }
  }
}

/** A text of [SkyLabel] written over the sky (its foot on its row; [align] 0 centred on its x, −1 starting there). */
internal fun DrawScope.skyLabel(m: TextMeasurer, l: SkyLabel, align: Int = 0) =
  skyLabel(m, l.text, l.x, l.baseline - 0.845f * l.size, l.size, l.colour, FontWeight.Bold, align, 1f)

/** The monotone curve through [pts] appended to [path] by a line to its first point. */
private fun smoothFrom(path: Path, pts: List<Offset>) = smoothInto(path, pts, start = false)

/** The silver dots of the moonlight inside [area]: two dots in each square of 4 dp, the second fainter. */
private fun DrawScope.moonDots(area: Path, xa: Float, xb: Float, ya: Float, yb: Float) {
  // The squares from the one of (xa, ya) to those that start before (xb, yb), filled with the tile of their dots ([moonTile]).
  val x0 = floor(xa / 4) * 4
  val y0 = floor(ya / 4) * 4
  if (x0 >= xb || y0 >= yb) return
  clipRect(x0, y0, ceil(xb / 4) * 4, ceil(yb / 4) * 4) { drawPath(area, moonTile(density)) }
}

/** The disc of the moon in its phase: the lit part turned to its side seen from the place, the rest dark; a halo as bright as [glow]. */
private fun DrawScope.moonFace(cx: Float, cy: Float, r: Float, p: MoonArc, glow: Double) {
  if (glow > 0.02) {
    drawCircle(
      Brush.radialGradient(0f to SkyColours.moonGlow.copy(alpha = 0.75f), 0.45f to SkyColours.moonGlow.copy(alpha = 0.22f), 1f to SkyColours.moonGlow.copy(alpha = 0f), center = Offset(cx, cy), radius = r * 2.8f),
      r * 2.8f,
      Offset(cx, cy),
      alpha = glow.toFloat().coerceIn(0f, 1f),
    )
  }
  drawCircle(SkyColours.moonDark.copy(alpha = 0.9f), r, Offset(cx, cy))
  val k = (1 - 2 * p.lit).toFloat()
  val rx = abs(k) * r
  val lit = Path().apply {
    moveTo(cx, cy - r)
    arcTo(Rect(cx - r, cy - r, cx + r, cy + r), -90f, 180f, false)
    if (rx > 0.01f) arcTo(Rect(cx - rx, cy - r, cx + rx, cy + r), 90f, if (k > 0) -180f else 180f, false) else lineTo(cx, cy - r)
    close()
  }
  rotate((p.psi - 90).toFloat(), Offset(cx, cy)) { drawPath(lit, SkyColours.moonLit) }
  drawCircle(SkyColours.moonLit.copy(alpha = 0.5f), r, Offset(cx, cy), style = Stroke(0.8f))
}

/**
 * The colours of a veil of rain ([stops] from [x0] to [x1]) faded from its top [top] to its foot [base], to 0.9 then 0.35 of
 * their alpha: the colours times the alpha of the fade in one shader ([android.graphics.ComposeShader], `DST_IN`). The veil
 * was drawn in a layer of its own and faded there by a rectangle in `DstIn`: a pass of the GPU of its own at each frame, and
 * « Nuages » under its veils rendered twice as many slow frames as with its bars (the emulator, 2026-12-20). The fade is a
 * column of two texels the GPU stretches from the top to the foot, not a second gradient: before Android 9, the GPU draws a
 * ComposeShader of a bitmap and a gradient, not one of two gradients.
 */
private fun veilBrush(stops: List<Pair<Float, Color>>, x0: Float, x1: Float, top: Float, base: Float): ShaderBrush {
  val colours = LinearGradientShader(Offset(x0, 0f), Offset(x1, 0f), stops.map { it.second }, stops.map { it.first })
  val fade = android.graphics.BitmapShader(veilFade, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
  // The centres of the two texels (0.5 and 1.5) on the top and on the foot: the GPU's filtering draws the gradient between.
  val h = max(0.01f, base - top)
  fade.setLocalMatrix(android.graphics.Matrix().apply { setScale(1f, h); postTranslate(0f, top - h / 2) })
  val shader = android.graphics.ComposeShader(colours, fade, android.graphics.PorterDuff.Mode.DST_IN)
  return object : ShaderBrush() {
    override fun createShader(size: Size): Shader = shader
  }
}

/** The fade of [veilBrush]: white at 0.9, then at 0.35, a texel each. */
private val veilFade: android.graphics.Bitmap by lazy {
  val ends = intArrayOf(Color.White.copy(alpha = 0.9f).toArgb(), Color.White.copy(alpha = 0.35f).toArgb())
  android.graphics.Bitmap.createBitmap(ends, 1, 2, android.graphics.Bitmap.Config.ARGB_8888)
}

/**
 * A run of rain of a veil as [rainCurtain] draws it: its [line] (its ends on the foot [base], the middle of each step between)
 * and its colours ([stops], from the first point to the last). Its paths and its brushes are made the first time it is drawn,
 * then kept with it ([rainVeils]): before, each frame made them again, two paths and five objects of its shaders a run.
 */
internal class RainVeil(val line: List<Offset>, val stops: List<Pair<Float, Color>>, val base: Float) {
  private val x0 = line.first().x
  private val x1 = line.last().x
  val area: Path by lazy {
    Path().apply {
      smoothInto(this, line, start = true)
      lineTo(x1, base)
      lineTo(x0, base)
      close()
    }
  }
  val edge: Path by lazy { smoothPath(line) }
  val fill: ShaderBrush by lazy { veilBrush(stops, x0, x1, line.minOf { it.y }, base) }
  val stroke: Brush by lazy { Brush.horizontalGradient(*stops.toTypedArray(), startX = x0, endX = x1) }
}

/** The runs drawn lately ([RainVeil]), by their line, their colours and their foot: all those of the strips of a screen. */
private val veilsDrawn = Recent<Triple<List<Offset>, List<Pair<Float, Color>>, Float>, RainVeil>(256) { (line, stops, base) -> RainVeil(line, stops, base) }

/**
 * The runs of rain of [list] (steps of 0.1 mm/h and more, side by side) as [rainCurtain] draws them, at [xOf], their foot on
 * [base], in [colour] (the drawn sky's, or the bars of the theme), [full] px for the top of the scale: the same object for a run drawn again the same ([RainVeil]).
 */
internal fun rainVeils(list: List<RainSpan>, xOf: (Long) -> Float, base: Float, full: Float, colour: (Double) -> Color = ::skyRainColour): List<RainVeil> {
  val out = ArrayList<RainVeil>()
  val run = ArrayList<RainSpan>()
  fun flush() {
    if (run.isEmpty()) return
    val a = run.first()
    val b = run.last()
    class P(val x: Float, val y: Float, val r: Double)
    val pts = listOf(P(xOf(a.from), base, a.r)) + run.map { P(xOf((it.from + it.to) / 2), base - HomeBoard.rainHeight(it.r, full), it.r) } + P(xOf(b.to), base, b.r)
    val x0 = pts.first().x
    val x1 = pts.last().x
    val line = pts.map { Offset(it.x, it.y) }
    val every = max(1, ceil(pts.size / 32.0).toInt())
    val stops = pts.indices.filter { it % every == 0 || it == pts.size - 1 }.map { ((pts[it].x - x0) / max(1f, x1 - x0)).coerceIn(0f, 1f) to colour(pts[it].r) }
    out += veilsDrawn(Triple(line, stops, base))
    run.clear()
  }
  for (x in list) {
    if (x.r >= 0.1 && (run.isEmpty() || abs(run.last().to - x.from) < 1)) run += x
    else {
      flush()
      if (x.r >= 0.1) run += x
    }
  }
  flush()
  return out
}

/** The rain at the foot of the sky in a veil smoothed through the middle of its steps, in the colour of each, more opaque at its top. */
internal fun DrawScope.rainCurtain(list: List<RainSpan>, xOf: (Long) -> Float, base: Float, full: Float, colour: (Double) -> Color = ::skyRainColour) {
  for (v in rainVeils(list, xOf, base, full, colour)) {
    drawPath(v.area, v.fill)
    drawPath(v.edge, v.stroke, style = VEIL_EDGE)
  }
}

private val VEIL_EDGE = Stroke(1.6f, join = StrokeJoin.Round)

/** The rain in thin columns under the arc. */
private fun DrawScope.rainColumns(list: List<RainSpan>, xOf: (Long) -> Float, base: Float, full: Float, gap: Float) {
  for (b in list) {
    val xa = xOf(b.from)
    val xb = xOf(b.to)
    val bw = xb - xa - gap
    val bh = if (b.r >= 0.1) HomeBoard.rainHeight(b.r, full) else 0f
    if (bw > 0.3f && bh > 0) drawRoundRect(skyRainColour(b.r).copy(alpha = 0.85f), Offset(xa + gap / 2, base - bh), Size(bw, bh), CornerRadius(min(2f, bw / 2)))
  }
}

/** The rain of the days by 3 hours, for the columns (the card's `byThree`). */
internal fun byThree(list: List<RainSpan>, start: Long): List<RainSpan> {
  class Acc(val from: Long, val to: Long, var a: Double = 0.0, var n: Int = 0)
  val bins = LinkedHashMap<Long, Acc>()
  for (b in list) {
    val k = Math.floorDiv(b.from - start, 10_800L)
    val e = bins.getOrPut(k) { Acc(start + k * 10_800, start + (k + 1) * 10_800) }
    e.a += b.r
    e.n++
  }
  return bins.values.map { RainSpan(it.from, it.to, it.a / it.n) }
}

/** The rain in a ribbon under the sky: a dark lane in each case, a step of rain in its blue on it. */
internal fun DrawScope.rainRibbon(cases: List<Pair<Float, Float>>, list: List<RainSpan>, xOf: (Long) -> Float, y: Float, clip: List<RoundRect>) {
  scale(density, Offset.Zero) {
    for ((x, w) in cases) drawRect(Color(0xFF1B2537), Offset(x + 2, y), Size(w - 4, 7f))
    // The ribbon is far from the round corners of the sky's cases (more than their radius from their top and their foot): each
    // case cuts it as its rectangle, which the GPU clips without a mask.
    for (c in clip) {
      clipRect(c.left, c.top, c.right, c.bottom) {
        for (b in list) {
          val xa = xOf(b.from)
          val xb = xOf(b.to)
          if (b.r >= 0.1 && xb - xa > 0.2f && xb + 0.4f > c.left && xa < c.right) drawRect(skyRainColour(b.r), Offset(xa, y), Size(xb - xa + 0.4f, 7f))
        }
      }
    }
  }
}

// ------------------------------------------------------------------------------------------------------- what falls

private val BOLT_X = floatArrayOf(15f, -40f, -4f, -20f, 42f, 6f, 26f)
private val BOLT_Y = floatArrayOf(-80f, 10f, 10f, 80f, -14f, -14f, -80f)

/** The scale of the bolts of the sky (the card's `SKY_BOLT_K`). */
internal const val SKY_BOLT_K = 1f

/**
 * The bolt of the sky by the level of its storm (the card's `skyBoltColour`): « possible » paler, « probable » in the bolt's
 * yellow, strong in orange.
 */
internal fun skyBoltColour(lv: Int): Color = if (lv >= 3) BoardPalette.Dark.orange else if (lv == 1) mixSrgb(SkyColours.bolt, SkyColours.glass, 0.45f) else SkyColours.bolt

/** A storm's bolt centred on (x, y), [k] its scale, in [colour] with a darker rim. */
private fun DrawScope.boltAt(x: Float, y: Float, k: Float, colour: Color = SkyColours.bolt) {
  val path = Path().apply {
    BOLT_X.indices.forEach { i -> (x + BOLT_X[i] / 10 * k).let { px -> (y + BOLT_Y[i] / 10 * k).let { py -> if (i == 0) moveTo(px, py) else lineTo(px, py) } } }
    close()
  }
  drawPath(path, colour)
  drawPath(path, mixSrgb(colour, Color.Black, 0.6f), style = Stroke(1f, join = StrokeJoin.Round))
}

/** The one bolt of a day of the sky ([SkyDaysPlan.bolts]): centred on [at] (dp), [k] its scale, in the colour of level [lv]. */
internal fun DrawScope.skyBolt(at: Offset, k: Float, lv: Int) = scale(density, Offset.Zero) { boltAt(at.x, at.y, k, skyBoltColour(lv)) }

/**
 * [content] cut to the rounded cases of the sky [o], with the same pixels as a clip to the path of all of them: drawn in a layer,
 * then kept only where the cases are, each drawn as a rounded rectangle, which the GPU covers by itself. A clip to that path (70
 * cases in the hours) made the phone trace it on its processor at each frame (2026-12-13, Pixel 6 Pro: a third of a frame).
 */
private inline fun DrawScope.inCases(o: SkyPaintSpec, content: DrawScope.() -> Unit) {
  val b = o.clipBounds
  drawContext.canvas.saveLayer(b, Paint())
  content()
  keepInCases(o.clip)
  drawContext.canvas.restore()
}

/** Keeps what the layer under way holds only inside the rounded [cases] (the union of them). */
private fun DrawScope.keepInCases(cases: List<RoundRect>) {
  if (cases.isEmpty()) return
  val b = Rect(cases.minOf { it.left }, cases.minOf { it.top }, cases.maxOf { it.right }, cases.maxOf { it.bottom })
  drawContext.canvas.saveLayer(b, Paint().apply { blendMode = BlendMode.DstIn })
  for (c in cases) drawRoundRect(Color.Black, Offset(c.left, c.top), Size(c.width, c.height), CornerRadius(c.topLeftCornerRadius.x, c.topLeftCornerRadius.y))
  drawContext.canvas.restore()
}

/**
 * The dots of the moonlight ([moonDots]) as a tile of 8 dp, four squares of 4 dp, drawn once at the phone's pixels and repeated
 * by the GPU over the moon's arc: the same dots as a point each, which were thousands to draw at each frame (2026-12-13, Pixel
 * 6 Pro: two thirds of a frame of the drawn sky). Kept for the last density.
 */
private var moonTileOf: Pair<Float, ShaderBrush>? = null

private fun moonTile(density: Float): ShaderBrush {
  moonTileOf?.let { if (it.first == density) return it.second }
  val n = max(1, (8 * density).roundToInt())
  val k = n / 8f
  val tile = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
  val canvas = android.graphics.Canvas(tile)
  val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
  // Two dots in each square of 4 dp: at (1, 1), and fainter at (3, 3); round, 1.6 dp across.
  for ((alpha, at) in listOf(0.9f to 1f, 0.63f to 3f)) {
    paint.color = SkyColours.moonLit.copy(alpha = SkyColours.moonLit.alpha * alpha).toArgb()
    for (dx in floatArrayOf(0f, 4f)) for (dy in floatArrayOf(0f, 4f)) canvas.drawCircle((at + dx) * k, (at + dy) * k, 0.8f * k, paint)
  }
  val shader = android.graphics.BitmapShader(tile, android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT)
  shader.setLocalMatrix(android.graphics.Matrix().apply { setScale(1 / k, 1 / k) })
  val brush = object : ShaderBrush() {
    override fun createShader(size: Size): Shader = shader
  }
  moonTileOf = density to brush
  return brush
}

/**
 * The outline of a drop of belly [r] at (0, 0), kept for each size: every drop of a size is the same path moved, which the phone
 * traces once instead of once a drop and a frame. Drawn on the main thread only.
 */
private val dropShapes = HashMap<Float, Path>()

private fun dropShape(r: Float): Path =
  dropShapes.getOrPut(r) {
    if (dropShapes.size >= 32) dropShapes.clear()
    val yc = r * 0.55f
    val top = -r * 1.75f
    Path().apply {
      moveTo(0f, top)
      cubicTo(r * 0.35f, top + r * 0.9f, r, yc - r * 0.55f, r, yc)
      arcTo(Rect(-r, yc - r, r, yc + r), 0f, 180f, false)
      cubicTo(-r, yc - r * 0.55f, -r * 0.35f, top + r * 0.9f, 0f, top)
      close()
    }
  }

/** One drop, its point up at (x, y − 1.75 r), its belly of radius [r], a dark rim and, from 2 dp, a light glint. */
private fun DrawScope.skyDrop(x: Float, y: Float, r: Float, col: Color, alpha: Float = 1f) {
  val path = dropShape(r)
  translate(x, y) {
    drawPath(path, col, alpha = alpha)
    drawPath(path, SkyColours.dropRim, alpha = 0.45f * alpha, style = Stroke(0.7f))
    if (r >= 2) drawOval(Color.White, Offset(-r * 0.38f - r * 0.24f, r * 0.55f - r * 0.15f - r * 0.42f), Size(r * 0.48f, r * 0.84f), alpha = 0.6f * alpha)
  }
}

/** The drops of a sign, still in their row, or as falls to the ground at [gy] (the sky moving). */
private fun dropsOf(s: SignAt, gy: Float?): List<Fall> {
  val u = s.u
  if (s.s.k == 0) {
    return dropPlaces(s.w, s.h, 6 * u, 5 * u, 55, s.seed, 2f, 2f).map { q -> Fall(s.x + q.x, s.y + q.y, 0, 1.05f * u, SkyColours.drizzle, q.d, gy?.let { it - 3 - (s.y + q.y) } ?: 0f, true) }
  }
  val r = DROP_SIZE[s.s.k] * u
  return dropPlaces(s.w, s.h + 2, DROP_STEP[s.s.k] * u, 6.5f * u, DROP_SHARE[s.s.k], s.seed, r + 1, r * 1.1f).map { q ->
    Fall(s.x + q.x, s.y + q.y, s.s.k, r, s.s.tone, q.d, gy?.let { it - 3 - (s.y + q.y) } ?: 0f, false)
  }
}

/** The drops that fall to the ground of a strip: those of every sign of rain or drizzle, by their sky ([SignAt.fall]). */
internal fun fallsOf(signs: List<SignAt>, ground: Float): List<List<Fall>> {
  val n = (signs.maxOfOrNull { it.fall } ?: -1) + 1
  return (0 until n).map { j -> signs.filter { it.fall == j && (it.s.p == "rain" || it.s.p == "drizzle") }.flatMap { dropsOf(it, ground) } }
}

/**
 * The signs under the clouds, the sky still (or, [moving], all but the drops, which fall in [drawFalls]): fog as a veil and
 * dashes on the horizon, the drops of the rain in their row, the flakes and the hail, a storm's bolt.
 */
internal fun DrawScope.drawSigns(signs: List<SignAt>, moving: Boolean) {
  scale(density, Offset.Zero) {
    for (a in signs) {
      val s = a.s
      val u = a.u
      if (s.fog) {
        drawRoundRect(SkyColours.mist.copy(alpha = 0.17f), Offset(a.x, a.fy), Size(a.w, a.fh), CornerRadius(3f))
        val dash = max(3f, 7 * u)
        val gap = max(2f, 4 * u)
        val m = 2 * u
        for (r in 0 until 2) {
          val ly = a.fy + a.fh - a.fh * (0.25f + 0.27f * r)
          var x = m + (r % 2) * 4 * u
          while (x + 1 <= a.w - m) {
            drawLine(mixSrgb(SkyColours.mist, SkyColours.text, 0.5f).copy(alpha = 0.74f), Offset(a.x + x, ly), Offset(a.x + min(x + dash, a.w - m), ly), max(1f, 1.5f * u), StrokeCap.Round)
            x += dash + gap
          }
        }
      }
      if (s.p == "rain" || s.p == "drizzle") {
        if (!moving) for (f in dropsOf(a, null)) if (f.drizzle) drawCircle(SkyColours.drizzle.copy(alpha = 0.85f), f.r, Offset(f.x, f.y)) else skyDrop(f.x, f.y, f.r, f.tone)
      } else if (s.p.isNotEmpty() && s.n > 0) {
        val kind = if (s.p == "mix") "snow" else s.p
        for (q in signSeeds(kind, s.n, a.w, a.h, u, a.seed)) {
          val x = a.x + q.x
          val y = a.y + q.y
          when {
            s.p == "snow" || (s.p == "mix" && q.r % 2 == 1) -> {
              val r = 3.4f * u
              val c = r * 0.866f
              val b = r / 2
              val sw = max(1f, 1.5f * u)
              drawLine(SkyColours.snow, Offset(x, y - r), Offset(x, y + r), sw, StrokeCap.Round)
              drawLine(SkyColours.snow, Offset(x - c, y - b), Offset(x + c, y + b), sw, StrokeCap.Round)
              drawLine(SkyColours.snow, Offset(x - c, y + b), Offset(x + c, y - b), sw, StrokeCap.Round)
            }
            s.p == "hail" -> {
              val r = 2 * u
              drawCircle(SkyColours.drop, r + 0.8f, Offset(x, y))
              drawCircle(SkyColours.snow, r, Offset(x, y))
            }
            else -> {
              val r = 2.6f * u
              val yc = y + 1.4f * u
              drawPath(Path().apply { moveTo(x, y - 4.2f * u); lineTo(x - r, yc); arcTo(Rect(x - r, yc - r, x + r, yc + r), 180f, -180f, false); close() }, SkyColours.drop)
            }
          }
        }
      }
      if (s.bolt) boltAt(a.x + a.w / 2, a.y + a.h / 2, min(u * 1.15f, a.h / 18) * SKY_BOLT_K, skyBoltColour(s.lv))
    }
  }
}

/**
 * The band of a strip (dp, from its top) where the drops of [falls] ever are: from the highest of them to the lowest ground, a drop
 * reaching 1.75 r over its point and 1.55 r under it, its rim 0.35 dp more. Null without a drop.
 */
internal fun fallBand(falls: List<List<Fall>>): ClosedFloatingPointRange<Float>? {
  var top = Float.POSITIVE_INFINITY
  var bottom = Float.NEGATIVE_INFINITY
  for (list in falls) for (f in list) {
    top = min(top, f.y - 2 * f.r - 1)
    bottom = max(bottom, f.y + f.dist + 2 * f.r + 1)
  }
  return if (top < bottom) top..bottom else null
}

/**
 * The drops falling to the ground at [time] (s): each leaves its place in the row, falls in the time of its level at its own
 * phase and fades at the ground; they give way to a lane along each curve ([lines]) and to each [boxes] written on the sky. The
 * flash of a storm's bolt now and then. [band]: where the drops are ([fallBand]), the only part of the strip the layer of the drops
 * holds. [cases]: the cases of the sky of each group of falls. [shown]: the part of the strip (dp) under the window of a scrolled
 * strip, the only drops drawn (all of them without it).
 */
internal fun DrawScope.drawFalls(
  falls: List<List<Fall>>,
  band: ClosedFloatingPointRange<Float>?,
  cases: List<List<RoundRect>>,
  lines: List<Path>,
  boxes: List<Box>,
  flashes: List<Pair<Offset, Int>>,
  time: Float,
  shown: ClosedFloatingPointRange<Float>? = null,
) {
  // A drop or a flash is at most 16 dp wide: those whose middle is that far out of the window are not seen.
  val from = (shown?.start ?: Float.NEGATIVE_INFINITY) - 16
  val to = (shown?.endInclusive ?: Float.POSITIVE_INFINITY) + 16
  scale(density, Offset.Zero) {
    val all = Rect(Offset.Zero, size / density)
    // The layer of the drops holds their band only (of the part under the window), not the strip's whole height.
    if (band != null) {
      drawContext.canvas.saveLayer(Rect(max(0f, from), max(0f, band.start), min(all.right, to), min(all.bottom, band.endInclusive)), Paint())
      falls.forEachIndexed { j, list ->
        if (j >= cases.size) return@forEachIndexed
        for (f in list) {
          if (f.x < from || f.x > to) continue
          val tt = DROP_DOWN[f.k]
          val p = ((time + f.d * tt) % tt) / tt
          val a = if (p < 0.08f) p / 0.08f else if (p < 0.88f) 1f else (1 - p) / 0.12f
          val y = f.y + p * f.dist
          if (f.drizzle) drawCircle(SkyColours.drizzle, f.r, Offset(f.x, y), alpha = 0.85f * a) else skyDrop(f.x, y, f.r, f.tone, a)
        }
      }
      // Each drop stays in its own sky: kept only where the cases are (a drop is at most 3.2 dp wide and its middle 4 dp inside
      // its case, so the cases of all the groups at once cut each group as its own would).
      keepInCases(cases.flatten().filter { it.right > from && it.left < to })
      for (l in lines) {
        drawPath(l, Color.Black.copy(alpha = 0.5f), style = Stroke(22f, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.DstOut)
        drawPath(l, Color.Black, style = Stroke(13f, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.DstOut)
      }
      for (q in boxes) {
        drawRoundRect(Color.Black.copy(alpha = 0.5f), Offset(q.x - 3, q.y - 3), Size(q.w + 6, q.h + 6), CornerRadius(6f), blendMode = BlendMode.DstOut)
        drawRoundRect(Color.Black, Offset(q.x, q.y), Size(q.w, q.h), CornerRadius(4f), blendMode = BlendMode.DstOut)
      }
      drawContext.canvas.restore()
    }
    for ((c, seed) in flashes) {
      if (c.x < from || c.x > to) continue
      val p = ((time + (seed % 11) / 2f) % 6f) / 6f
      val a = when {
        p < 0.88f -> 0f
        p < 0.90f -> (p - 0.88f) / 0.02f * 0.5f
        p < 0.92f -> 0.5f - (p - 0.90f) / 0.02f * 0.35f
        p < 0.94f -> 0.15f + (p - 0.92f) / 0.02f * 0.3f
        else -> 0.45f * (1 - (p - 0.94f) / 0.06f)
      }
      if (a > 0) drawCircle(Color(0xFFFFF3B0), 14f, c, alpha = a)
    }
  }
}

// ------------------------------------------------------------------------------------------------------------ texts

/** A text on the sky: light, with the screen's dark rim. */
internal fun DrawScope.skyLabel(m: TextMeasurer, text: AnnotatedString, x: Float, top: Float, sizePx: Float, colour: Color, weight: FontWeight = FontWeight.Bold, align: Int = 0, lineHeight: Float = 1.2f) {
  val style = TextStyle(color = colour, fontSize = sizePx.dp.toSp(), fontWeight = weight, shadow = Shadow(SkyColours.halo, Offset.Zero, 3f * density))
  val r = m.measure(text, style, softWrap = false, maxLines = 1)
  val left = x * density - when (align) { 0 -> r.size.width / 2f; 1 -> r.size.width.toFloat(); else -> 0f }
  drawText(r, topLeft = Offset(left, top * density + (lineHeight * sizePx * density - r.size.height) / 2))
}

internal fun DrawScope.skyLabel(m: TextMeasurer, text: String, x: Float, top: Float, sizePx: Float, colour: Color, weight: FontWeight = FontWeight.Bold, align: Int = 0, lineHeight: Float = 1.2f) =
  skyLabel(m, AnnotatedString(text), x, top, sizePx, colour, weight, align, lineHeight)

/** The width of a text on the sky, dp. */
internal fun DrawScope.skyWidth(m: TextMeasurer, text: String, sizePx: Float, weight: FontWeight = FontWeight.Bold): Float =
  m.measure(text, TextStyle(fontSize = sizePx.dp.toSp(), fontWeight = weight), softWrap = false, maxLines = 1).size.width / density

// ------------------------------------------------------------------------------------------------------------- wind

/** The wind of a case: its speed and gust in km/h (null unknown), where it comes from; [first] the case of now, [day] a day. */
internal class WindCase(val v: Double?, val g: Double?, val deg: Double?, val first: Boolean = false, val day: Boolean = false)

/** The room the wind takes under the sky, by its way. */
internal fun windHeight(w: SkyWind): Float = when (w) { SkyWind.Band -> 24f; SkyWind.Pills -> 26f; SkyWind.Line -> 32f }

/**
 * The wind under the sky, in the way of [way]: a band per case tinted by its force (or 60 % of its gust), white figures on it;
 * pills of glass; or the curve of the wind over the band of its gusts. Its gust in a small chip after the speed ("11 [21]": 11
 * km/h, gusts at 21, no dash since 2026-12-20); "km/h" and "raf." in full in the case of now and in the days.
 */
internal fun DrawScope.drawSkyWind(m: TextMeasurer, pal: BoardPalette, way: SkyWind, list: List<WindCase>, x: (Int) -> Float, w: (Int) -> Float, y: Float) {
  val k = density
  when (way) {
    SkyWind.Band -> {
      list.forEachIndexed { i, e ->
        drawRoundRect(windForce(max(e.v ?: 0.0, (e.g ?: 0.0) * 0.6)), Offset((x(i) + 3) * k, y * k), Size((w(i) - 6) * k, 22 * k), CornerRadius(6 * k))
        windFigures(m, e, x(i) + w(i) / 2, y + 11, 13f, Color.White, Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.9f), Color.White, 11f, true)
      }
    }
    SkyWind.Pills -> {
      list.forEachIndexed { i, e ->
        drawRoundRect(SkyColours.glass, Offset((x(i) + 4) * k, y * k), Size((w(i) - 8) * k, 24 * k), CornerRadius(12 * k))
        val gc = e.g?.let { gustColour(pal, it) } ?: pal.t3
        windFigures(m, e, x(i) + w(i) / 2, y + 12, 13f, pal.t2, pal.t3, gc, pal.t3, 11f, false)
      }
    }
    SkyWind.Line -> {
      val vals = list.flatMap { listOf(it.v, it.g) }.filterNotNull()
      if (vals.isEmpty()) return
      val lo = vals.min()
      val top = max(lo + 10, vals.max())
      fun yy(v: Double) = (y + 14 - (v - lo) / (top - lo) * 12).toFloat()
      val mid = list.indices.map { x(it) + w(it) / 2 }
      val pw = list.mapIndexed { i, e -> Offset(mid[i] * k, yy(e.v ?: lo) * k) }
      val pg = list.mapIndexed { i, e -> Offset(mid[i] * k, yy(e.g ?: e.v ?: lo) * k) }
      drawPath(Path().apply { smoothInto(this, pg, true); smoothInto(this, pw.reversed(), false); close() }, Color(0xFF9FB4CC).copy(alpha = 0.3f))
      drawPath(smoothPath(pw), Color(0xFFE8EEF6), style = Stroke(2.2f * k, cap = StrokeCap.Round))
      pw.forEach { drawCircle(Color(0xFFE8EEF6), 2.2f * k, it) }
      list.forEachIndexed { i, e -> e.g?.let { gustColour(pal, it) }?.let { drawCircle(it, 2f * k, pg[i]) } }
      list.forEachIndexed { i, e ->
        val gc = e.g?.let { gustColour(pal, it) } ?: pal.t3
        windFigures(m, WindCase(e.v, e.g, e.deg, e.first, false), mid[i], y + 15 + 8, 12f, pal.t2, pal.t3, gc, pal.t3, 10f, false)
      }
    }
  }
}

/** The colour of a strong gust: yellow from 60 km/h, orange from 80 (the card's `gustColour`). */
private fun gustColour(pal: BoardPalette, v: Double): Color? = if (v >= 80) pal.orange else if (v >= 60) pal.yellow else null

/**
 * What a case of wind writes ([windWords]): its [speed], « km/h » after it or not ([unit]), and its gust, 5 km/h or more above
 * the speed: « raf. 21 » after it in the case of now ([gustAfter]), else its figure in a small chip ([chip]); no dash since
 * 2026-12-20 (the owner: « take the dash away »).
 */
internal class WindWords(val speed: String, val unit: Boolean, val gustAfter: String?, val chip: String?)

/** What the case of wind [e] writes; null without a speed. */
internal fun windWords(e: WindCase): WindWords? {
  val v = e.v ?: return null
  val g = e.g?.takeIf { it >= v + 5 }?.let { Units.windFigure(it) }
  return WindWords(Units.windFigure(v), e.first || e.day, g?.takeIf { e.first }?.let { "$NBSP_SKY${HomeBoard.gustsAbbr()}$NBSP_SKY$it" }, g?.takeIf { !e.first })
}

/**
 * The figures of a case of wind, centred on [cx] around [mid]: the arrow, the speed, its unit, the gust after it (« raf. 21 » in
 * the case of now; else in a small chip, the card's `.gch` of vigie-api #403: 3 px after the speed and its gap of 2 px, 3 px of
 * room each side of it, 14 px high, rounded by 5 px, black at 32 %).
 */
private fun DrawScope.windFigures(m: TextMeasurer, e: WindCase, cx: Float, mid: Float, size: Float, colour: Color, unit: Color, gust: Color, arrow: Color, arrowSize: Float, halo: Boolean) {
  val words = windWords(e) ?: return
  val text = buildAnnotatedString {
    append(words.speed)
    if (words.unit) withStyle(SpanStyle(color = unit, fontSize = (10f / size).em)) { append("$NBSP_SKY${Units.windUnit()}") }
    words.gustAfter?.let { withStyle(SpanStyle(color = gust, fontSize = (10f / size).em, fontWeight = FontWeight.Bold)) { append(it) } }
  }
  val shadow = if (halo) Shadow(SkyColours.halo, Offset.Zero, 2f * density) else null
  val style = TextStyle(color = colour, fontSize = size.dp.toSp(), fontWeight = FontWeight.Bold, shadow = shadow)
  val r = m.measure(text, style, softWrap = false, maxLines = 1)
  val chip = words.chip?.let { m.measure(it, TextStyle(color = gust, fontSize = 10.dp.toSp(), fontWeight = FontWeight.Bold, shadow = shadow), softWrap = false, maxLines = 1) }
  val k = density
  val a = if (e.deg != null) (arrowSize + 2) * k else 0f
  val c = chip?.let { (2 + 3 + 3 + 3) * k + it.size.width } ?: 0f
  val left = cx * k - (a + r.size.width + c) / 2
  if (e.deg != null) windArrow(left + arrowSize / 2 * k, mid * k, arrowSize * k, e.deg, arrow)
  drawText(r, topLeft = Offset(left + a, mid * k - r.size.height / 2f))
  chip?.let {
    val x0 = left + a + r.size.width + 5 * k
    drawRoundRect(GUST_CHIP, Offset(x0, (mid - 7) * k), Size(it.size.width + 6 * k, 14 * k), CornerRadius(5 * k))
    drawText(it, topLeft = Offset(x0 + 3 * k, mid * k - it.size.height / 2f))
  }
}

/** The ground of the chip of a gust (the card's `.gch`): black at 32 %. */
private val GUST_CHIP = Color.Black.copy(alpha = 0.32f)

private const val NBSP_SKY = '\u00A0'

/** Rounds to a pixel of the card: the place of a temperature's label (dp). */
internal fun r1(v: Float): Float = (v * 10).roundToInt() / 10f
