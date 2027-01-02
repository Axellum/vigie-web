package fr.auxfilsdesidees.vigie.ui.runs

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Run
import fr.auxfilsdesidees.vigie.data.RunCover
import fr.auxfilsdesidees.vigie.data.RunGround
import fr.auxfilsdesidees.vigie.data.RunHourAdvice
import fr.auxfilsdesidees.vigie.data.RunsHour
import fr.auxfilsdesidees.vigie.data.RunsWeather
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.scene.sunAt
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The mountain cut from its north slopes to its south ones, and a run cut along itself: the snow estimated on the ground, the one still to fall, and the weather of
 * the hour over them. Drawn in the points of the sketch they were chosen on, [WIDE] across.
 */

private const val WIDE = 412f
private const val HIGH = 350f
private const val RUN_HIGH = 248f

internal object RunsTone {
  val Calm = Color(0xFF5D8FC9)
  val Windy = Color(0xFFFF9F45)
  val TooWindy = Color(0xFFFF6B5E)
  val Pill = Color(0xFF0D2950)
  val Earth = Color(0xFF6D5A4B)
  val Dark = Color(0xFF223344)
  val Thin = Color(0xFFFFD9B0)
  val Cold = Color(0xFF8ECBFF)

  /** The tone of a wind, null while it is moderate. */
  fun of(kmh: Double): Color? = if (kmh >= 62) TooWindy else if (kmh >= 50) Windy else null
}

private enum class Side {
  Start,
  Middle,
  End,
}

/** Draws in the points of the sketch, [k] pixels each. */
private class Pen(val of: DrawScope, val k: Float, val measurer: TextMeasurer, val style: TextStyle) {
  fun at(x: Double, y: Double) = Offset((x * k).toFloat(), (y * k).toFloat())

  fun words(text: String, x: Double, y: Double, size: Float, color: Color = Color.White, side: Side = Side.Start, halo: Boolean = false, weight: FontWeight = FontWeight.Bold) =
    with(of) {
      val t = measurer.measure(text, style.copy(fontSize = (size * k).toSp(), fontWeight = weight), softWrap = false, maxLines = 1)
      val left = (x * k).toFloat() - when (side) { Side.Start -> 0f; Side.Middle -> t.size.width / 2f; Side.End -> t.size.width.toFloat() }
      val top = Offset(left, (y * k).toFloat() - t.firstBaseline)
      if (halo) drawText(t, RunsTone.Dark, top, drawStyle = Stroke(3.5f * k, join = StrokeJoin.Round))
      drawText(t, color, top, drawStyle = Fill)
    }

  fun wide(text: String, size: Float): Double = with(of) { measurer.measure(text, style.copy(fontSize = (size * k).toSp(), fontWeight = FontWeight.Bold), softWrap = false, maxLines = 1).size.width / k.toDouble() }

  fun pill(text: String, middle: Double, top: Double, color: Color = Color.White, ground: Color = RunsTone.Pill.copy(alpha = 0.85f), size: Float = 14f, high: Double = 25.0) {
    val w = wide(text, size) + 22
    val x = middle.coerceIn(w / 2 + 6, WIDE - w / 2 - 6)
    of.drawRoundRect(ground, at(x - w / 2, top), Size((w * k).toFloat(), (high * k).toFloat()), CornerRadius((high / 2 * k).toFloat()))
    words(text, x, top + high / 2 + size * 0.36, size, color, Side.Middle)
  }

  fun path(points: List<Pair<Double, Double>>, close: Boolean = true): Path =
    Path().apply {
      points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo((x * k).toFloat(), (y * k).toFloat()) else lineTo((x * k).toFloat(), (y * k).toFloat()) }
      if (close) close()
    }

  fun line(a: Offset, b: Offset, color: Color, w: Float, dash: PathEffect? = null, alpha: Float = 1f) = of.drawLine(color, a, b, w * k, StrokeCap.Round, dash, alpha)

  fun dash(on: Float, off: Float) = PathEffect.dashPathEffect(floatArrayOf(on * k, off * k))

  fun sky(high: Float, cloudPct: Double, sun: Pair<Double, Double>?) {
    val grey = cloudPct > 90
    val (up, down) = if (grey) Color(0xFF5D6F8A) to Color(0xFF8C9BB0) else if (cloudPct > 50) Color(0xFF4F7FB5) to Color(0xFFA9C3DD) else Color(0xFF2F7FD0) to Color(0xFFA8D4F5)
    of.drawRect(Brush.verticalGradient(listOf(up, down), 0f, high * k), size = Size(WIDE * k, high * k))
    if (sun != null && !grey) {
      of.drawCircle(Color(0xFFFFE89A), 30 * k, at(sun.first, sun.second), alpha = 0.35f)
      of.drawCircle(RunsInk.Gold, 17 * k, at(sun.first, sun.second))
    }
  }

  fun cloud(x: Double, y: Double, s: Double, grey: Boolean) {
    val c = if (grey) Color(0xFFC9D3E0) else Color(0xFFF4F8FD)
    val p = Path()
    for ((cx, cy, r) in listOf(Triple(11.0, 20.0, 10.0), Triple(26.0, 15.0, 14.0), Triple(44.0, 15.0, 10.0), Triple(54.0, 21.0, 8.5))) p.addOval(androidx.compose.ui.geometry.Rect(at(x + cx * s, y + cy * s), (r * s * k).toFloat()))
    p.addRect(androidx.compose.ui.geometry.Rect(at(x + 11 * s, y + 18 * s), at(x + 54 * s, y + 29.5 * s)))
    of.drawPath(p, c, alpha = 0.9f)
  }

  fun flakes(from: Double, to: Double, n: Int) {
    for (i in 0 until n) of.drawCircle(Color.White, ((1.3 + i % 3 * 0.5) * k).toFloat(), at(i * 0.7548777 % 1 * WIDE, from + i * 0.5698403 % 1 * (to - from)), alpha = 0.85f)
  }

  fun arrow(x: Double, y: Double, long: Double, way: Int, color: Color, w: Float) {
    val end = x + way * long
    line(at(x, y), at(end, y), color, w)
    line(at(end - way * 9, y - 7), at(end, y), color, w)
    line(at(end - way * 9, y + 7), at(end, y), color, w)
  }
}

/** A wind in a few letters: « vent 85 » from the bulletin, which does not say that it is a gust, « rafales 15 » from the forecast. */
private fun wind(kmh: Double, official: Boolean): String = (if (official) Lang.pick("vent ", "wind ") else Lang.pick("rafales ", "gusts ")) + Units.windFigure(if (official) (kmh / 5).roundToInt() * 5.0 else kmh)

/** The heights written on the mountain: every 300 m, every 600 on a tall one. */
private fun marks(footM: Int, topM: Int): List<Int> {
  fun every(step: Int) = (footM / step..topM / step).map { it * step }.filter { it > footM + 60 && it < topM - 60 }
  return every(300).takeIf { it.size <= 6 } ?: every(600)
}

@Composable
internal fun MountainCut(w: RunsWeather, h: RunsHour, now: Long, lat: Double, lon: Double, modifier: Modifier = Modifier) {
  val measurer = rememberTextMeasurer(cacheSize = 64)
  val style = LocalTextStyle.current.copy(shadow = null)
  val marks = remember(w.footM, w.topM) { marks(w.footM, w.topM) }
  fun side(z: Double, aspect: Double): Double? = RunGround.depth(w.snow, w.sides, z, aspect, 20.0)
  val (ridge, official) = w.ridge(h) ?: (0.0 to false)
  val said =
    remember(w, h) {
      listOfNotNull(
          Lang.pick("Coupe de la montagne à ${h.local} h", "The mountain cut through at ${h.local}:00"),
          h.top.tempC?.let { Lang.pick("sommet ${Units.deg(it)}", "top ${Units.deg(it)}") },
          h.foot.tempC?.let { Lang.pick("en bas ${Units.deg(it)}", "base ${Units.deg(it)}") },
          wind(ridge, official),
        )
        .plus(
          marks.mapNotNull { z ->
            val n = side(z.toDouble(), 0.0) ?: return@mapNotNull null
            Lang.pick("à ${NearbyBoard.metres(z)}, neige ${RunsWords.depth(n)} au nord, ${RunsWords.depth(side(z.toDouble(), 180.0) ?: n)} au sud", "at ${NearbyBoard.metres(z)}, snow ${RunsWords.depth(n)} on north slopes, ${RunsWords.depth(side(z.toDouble(), 180.0) ?: n)} on south ones")
          }
        )
        .joinToString(", ")
    }
  Canvas(modifier.fillMaxWidth().aspectRatio(WIDE / HIGH).semantics { contentDescription = said }) {
    val pen = Pen(this, size.width / WIDE, measurer, style)
    val lo = w.footM - 30.0
    val hi = w.topM + 24.0
    val yTop = 104.0
    val yFoot = HIGH - 34.0
    val cx = WIDE / 2.0
    fun y(z: Double) = yFoot - (z - lo) / (hi - lo) * (yFoot - yTop)
    fun half(z: Double): Double {
      val up = ((z - lo) / (hi - lo)).coerceIn(0.0, 1.0)
      return 4 + 136 * (1 - up).pow(1.08) + 4 * sin(up * 26) * (1 - up)
    }
    val zs = (0..30).map { lo + (hi - lo) * it / 30 }
    val snow = { z: Double, aspect: Double -> (side(z, aspect) ?: 0.0) * 0.2 }
    val fall = { z: Double -> RunsBrief.toFall(w, now, h.ts, z) * 0.2 }
    fun over(plus: (Double) -> Double): List<Pair<Double, Double>> {
      fun lean(z: Double) = 0.8 * min(1.0, (half(z) - 2) / 34)
      val north = zs.map { z -> (snow(z, 0.0) + plus(z)).let { cx - half(z) - it * lean(z) to y(z) - it } }
      val south = zs.reversed().map { z -> (snow(z, 180.0) + plus(z)).let { cx + half(z) + it * lean(z) to y(z) - it } }
      return north + south
    }
    val ground = zs.map { cx - half(it) to y(it) } + zs.reversed().map { cx + half(it) to y(it) }
    val middle = lo + (hi - lo) * 0.67
    val cloud = w.at(middle, h.top.cloudCoverPct, h.foot.cloudCoverPct) ?: 0.0
    val sun = sunAt(lat, lon, h.ts + 1800.0)
    pen.sky(HIGH, cloud, if (sun.height > 0.5) 356.0 to (104 - sun.height * 2.6).coerceIn(34.0, 92.0) else null)
    if (cloud > 35) listOf(Triple(18.0, 20.0, 1.0), Triple(96.0, 8.0, 0.9), Triple(262.0, 12.0, 0.95), Triple(318.0, 34.0, 1.1)).take(if (cloud > 90) 4 else 2).forEach { (a, b, c) -> pen.cloud(a, b, c, cloud > 90) }
    drawRect(Color(0xFF24405F), pen.at(0.0, yFoot + 2), Size(size.width, size.height - pen.at(0.0, yFoot + 2).y))
    val later = pen.path(over(fall))
    if (fall(w.topM.toDouble()) > 0.5) {
      drawPath(later, Color.White, alpha = 0.5f)
      drawPath(later, Color.White, style = Stroke(pen.k, pathEffect = pen.dash(3f, 3f)))
    }
    drawPath(pen.path(over { 0.0 }), Color.White)
    val earth = pen.path(ground + listOf(cx + half(lo) + 2 to HIGH.toDouble(), cx - half(lo) - 2 to HIGH.toDouble()))
    drawPath(earth, RunsTone.Earth)
    clipPath(earth) {
      drawRect(RunsTone.Pill, size = Size(size.width / 2, size.height), alpha = 0.38f)
      for (z in marks) pen.line(pen.at(0.0, y(z.toDouble())), pen.at(WIDE.toDouble(), y(z.toDouble())), Color.White, 1f, alpha = 0.16f)
    }
    val cloudy = RunsBrief.cloudFrom(w, h)
    if (cloudy != null) {
      val veil = Color(0xFFDFE6EF)
      val foot = (y(cloudy.toDouble()) + 10).coerceAtMost(yFoot + 2)
      drawRect(Brush.verticalGradient(0f to veil.copy(alpha = 0f), 0.3f to veil.copy(alpha = 0.5f), 0.85f to veil.copy(alpha = 0.62f), 1f to veil.copy(alpha = 0.1f), startY = 0f, endY = (foot * pen.k).toFloat()), size = Size(size.width, (foot * pen.k).toFloat()))
    }
    for (z in marks) {
      val at = y(z.toDouble())
      pen.words(NearbyBoard.metres(z), 10.0, at + 19, 12f, Color(0xFFEAF3FF), halo = true, weight = FontWeight.SemiBold)
      val n = side(z.toDouble(), 0.0) ?: continue
      val s = side(z.toDouble(), 180.0) ?: n
      val dots = pen.dash(2f, 4f)
      pen.line(pen.at(78.0, at), pen.at(maxOf(78.0, cx - half(z.toDouble()) - n * 0.16 - 3), at), Color.White, 1f, dots, 0.75f)
      pen.line(pen.at(minOf(340.0, cx + half(z.toDouble()) + s * 0.16 + 3).let { minOf(it, 340.0) }, at), pen.at(340.0, at), Color.White, 1f, dots, 0.75f)
      pen.words(RunsWords.depth(n), 10.0, at + 5, 15f, if (n < 20) RunsTone.Thin else Color.White, halo = true)
      pen.words(RunsWords.depth(s), 402.0, at + 5, 15f, if (s < 20) RunsTone.Thin else Color.White, Side.End, halo = true)
    }
    if ((w.at(middle, h.top.rainMm, h.foot.rainMm) ?: 0.0) > 0.2) pen.flakes(20.0, y((RunsBrief.zero(w, h) ?: lo.roundToInt()).toDouble()), 70)
    RunsBrief.zero(w, h)?.takeIf { it > w.footM + 30 }?.let { z ->
      val at = y(z.toDouble())
      pen.line(pen.at(cx - half(z.toDouble()), at), pen.at(cx + half(z.toDouble()), at), Color(0xFFFFCF8A), 1.5f, pen.dash(6f, 4f))
      pen.pill(Lang.pick("${Units.deg(0.0)} à ${NearbyBoard.metres((z / 50.0).roundToInt() * 50)}", "${Units.deg(0.0)} at ${NearbyBoard.metres((z / 50.0).roundToInt() * 50)}"), cx, at + 4, Color(0xFFFFE2B5), Color(0xFF5B3D12), 12f, 20.0)
    }
    if (cloudy != null) pen.pill(Lang.pick("nuage probable", "cloud likely"), cx, (y(cloudy.toDouble()) - 27).coerceIn(60.0, yFoot - 60), Color(0xFF21344F), Color(0xFFEEF3FA), 13f, 24.0)
    val dir = h.top.windDeg
    if (ridge > 0) {
      val tone = RunsTone.of(ridge) ?: Color.White
      // The north is on the left: a wind from the south blows to it.
      val fromNorth = dir == null || cos(dir * PI / 180) > 0
      pen.pill(wind(ridge, official), if (fromNorth) 66.0 else 346.0, 26.0, tone)
      if (dir != null) pen.arrow(if (fromNorth) 30.0 else 382.0, 64.0, min(110.0, 26 + ridge * 0.55), if (fromNorth) 1 else -1, tone, if (ridge >= 50) 4f else 3f)
    }
    h.top.tempC?.let { pen.pill(Lang.pick("sommet ${Units.deg(it)}", "top ${Units.deg(it)}"), cx, 16.0) }
    pen.pill(Lang.pick("versants nord", "north slopes"), 69.0, HIGH - 30.0, RunsTone.Cold, RunsTone.Pill, 13f, 23.0)
    pen.pill(Lang.pick("versants sud", "south slopes"), 343.0, HIGH - 30.0, RunsInk.Gold, RunsTone.Pill, 13f, 23.0)
    h.foot.tempC?.let { pen.words(Lang.pick("en bas ${Units.deg(it)}", "base ${Units.deg(it)}"), cx, HIGH - 14.0, 13f, side = Side.Middle) }
  }
}

/** A run from its top to its foot, as it goes down, with the snow on it. [a]: what the hour is on it. */
@Composable
internal fun RunCut(run: Run, cover: RunCover?, w: RunsWeather, h: RunsHour, a: RunHourAdvice?, now: Long, modifier: Modifier = Modifier) {
  if (run.profile.size < 2) return
  val measurer = rememberTextMeasurer(cacheSize = 32)
  val style = LocalTextStyle.current.copy(shadow = null)
  val last = run.profile.size - 1
  // The heights of what is drawn: some runs have stretches too far apart to be on one cut.
  val topM = run.profile.first().second.roundToInt()
  val footM = run.profile.last().second.roundToInt()
  val said =
    Lang.pick("Coupe de la piste", "The run cut through") +
      ", ${NearbyBoard.metres(topM)}, ${NearbyBoard.metres(footM)}" +
      (cover?.let { Lang.pick(", neige estimée ${RunsWords.depth(it.depths[0])} en haut, ${RunsWords.depth(it.depths[last])} en bas", ", snow estimated ${RunsWords.depth(it.depths[0])} at the top, ${RunsWords.depth(it.depths[last])} at the foot") } ?: "")
  Canvas(modifier.fillMaxWidth().aspectRatio(WIDE / RUN_HIGH).semantics { contentDescription = said }) {
    val pen = Pen(this, size.width / WIDE, measurer, style)
    val p = run.profile
    val long = p[last].first
    val high = p.maxOf { it.second }
    val low = p.minOf { it.second }
    val depths = cover?.depths ?: p.map { 0.0 }
    // Deep snow lowers the land: the depths are written over it, and under the wind.
    fun over(i: Int) = (depths[i] + RunsBrief.toFall(w, now, h.ts, p[i].second)) * 0.42 + 43
    val yTop = maxOf(104.0, over(0) + 6, over(last / 2) + 42).coerceAtMost(150.0)
    val yFoot = RUN_HIGH - 52.0
    // A gentle run stays gentle.
    val fall = maxOf(high - low, long * 0.25)
    val land = p.map { (m, z) -> 26 + m / long * (WIDE - 52) to yTop + (high - z) / fall * (yFoot - yTop) }
    val snow = land.mapIndexed { i, (x, y) -> x to y - depths[i] * 0.42 }
    val later = land.mapIndexed { i, (x, y) -> x to y - (depths[i] + RunsBrief.toFall(w, now, h.ts, p[i].second)) * 0.42 }
    // To both edges of the picture.
    fun all(q: List<Pair<Double, Double>>) = listOf(0.0 to q.first().second) + q + (WIDE.toDouble() to q.last().second)
    val cloud = w.at(high, h.top.cloudCoverPct, h.foot.cloudCoverPct) ?: 0.0
    val lit = (a?.sunShare ?: 0.0) >= 0.5
    pen.sky(RUN_HIGH, cloud, if (lit) 352.0 to 36.0 else null)
    if (cloud > 35) for ((x, y, s) in listOf(Triple(60.0, 44.0, 0.8), Triple(262.0, 6.0, 0.9))) pen.cloud(x, y, s, cloud > 90)
    if (cover != null) {
      val falls = later.indices.any { snow[it].second - later[it].second > 0.5 }
      if (falls) {
        drawPath(pen.path(all(later) + all(land).reversed()), Color.White, alpha = 0.5f)
        drawPath(pen.path(all(later), close = false), Color.White, style = Stroke(1.2f * pen.k, pathEffect = pen.dash(3f, 3f)))
      }
      drawPath(pen.path(all(snow) + all(land).reversed()), if (lit) Color.White else Color(0xFFD3E1F4))
    }
    drawPath(pen.path(all(land) + listOf(WIDE.toDouble() to RUN_HIGH.toDouble(), 0.0 to RUN_HIGH.toDouble())), RunsTone.Earth)
    val line = pen.path(snow, close = false)
    drawPath(line, Color.White, style = Stroke(7 * pen.k, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(line, RunsInk.of(run.colour), style = Stroke(3.5f * pen.k, cap = StrokeCap.Round, join = StrokeJoin.Round))
    val thin = if (cover == null) emptyList() else depths.indices.filter { depths[it] < RunGround.THIN_CM }
    if (thin.size > 1) {
      for ((i, j) in thin.zipWithNext()) if (j == i + 1) pen.line(pen.at(land[i].first, land[i].second + 5), pen.at(land[j].first, land[j].second + 5), RunsTone.Windy, 4f)
      pen.words(Lang.pick("moins de 10 cm", "less than 10 cm"), (land[thin[0]].first - 10).coerceAtLeast(70.0), land[thin[0]].second + 28, 13f, RunsTone.Thin, Side.Middle)
    } else
      RunGround.steepest(run)?.let { (slope, i) ->
        val x = (land[i].first + land[i + 1].first) / 2 - 8
        pen.words(Lang.pick("${slope.roundToInt()}° au plus raide", "${slope.roundToInt()}° at its steepest"), x.coerceIn(80.0, WIDE - 80.0), (land[i].second + land[i + 1].second) / 2 + 30, 13f, Color(0xFFF2E7DC), Side.Middle)
      }
    if (cover != null)
      for (i in listOf(0, last / 2, last).distinct()) {
        val foot = later[i].second - 18
        pen.line(pen.at(land[i].first, foot), pen.at(land[i].first, snow[i].second - 4), RunsTone.Pill, 1.5f)
        pen.pill(RunsWords.depth(depths[i]), land[i].first, foot - 25, if (depths[i] < 20) RunsTone.Thin else Color.White, RunsTone.Pill, 15f)
      }
    val base = RUN_HIGH - 10.0
    pen.words(NearbyBoard.metres(topM), 12.0, base, 13f)
    pen.words(RunsWords.length(RunGround.cutLength(run)), WIDE / 2.0, base, 13f, Color(0xFFF2E7DC), Side.Middle)
    pen.words(NearbyBoard.metres(footM), WIDE - 12.0, base, 13f, side = Side.End)
    if ((w.at(high, h.top.rainMm, h.foot.rainMm) ?: 0.0) > 0.2) pen.flakes(10.0, yTop, 30)
    if (a != null) {
      pen.pill(wind(a.gustKmh, a.official), 194.0, 12.0, RunsTone.of(a.gustKmh) ?: Color.White)
      val sunny = lit && a.sunShare * (a.through ?: 0.0) >= 0.6
      pen.pill(
        if (!lit) Lang.pick("à l’ombre", "in the shade") else if (sunny) Lang.pick("au soleil", "in the sun") else if ((a.through ?: 0.0) >= 0.25) Lang.pick("soleil voilé", "veiled sun") else Lang.pick("soleil caché", "hidden sun"),
        341.0,
        if (lit && cloud <= 90) 62.0 else 12.0,
        if (sunny) RunsInk.Gold else Color.White,
      )
    }
  }
}
