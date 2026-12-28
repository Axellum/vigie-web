package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.HourLine
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard.Iso
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * The lines of the block « Jour et heures » of the Accueil, those the reader chose and in their order (sketch 6 of 27/12/2026): the mark
 * on the hours reads them all, and what each says of the hour chosen stands under its name. The rows of the weather and of the tide are
 * those of the frise of the « Heures » page, moved to their place here; the swell and the 0 °C are drawn only here.
 */

/**
 * The [hours] as the top of the Accueil has them: the hour under way takes the sky, the temperature and the wind of [now], those the top
 * of the page and its gauges show, and no longer what was forecast of it (« Couvert » and 6 km/h over « Bruine » and 15 km/h, seen by the
 * owner on 27/12/2026); a night is one by the sun of the place where the API does not say it.
 */
internal fun hoursOfThePage(hours: List<FriseHour>, p: PointNow, now: Long): List<FriseHour> =
  hours.map { h ->
    val w = h.weather ?: return@map h
    val underWay = h.timeUtc <= now && now < h.timeUtc + 3600
    val day = w.isDay ?: if (p.lat != null && p.lon != null) HomeBoard.sunUp(p.lat, p.lon, if (underWay) now else h.timeUtc) else !h.night
    if (!underWay) return@map h.copy(night = !day)
    // The gust and the way of a wind go with it.
    val wind = if (p.windKmh != null) w.copy(windKmh = p.windKmh, gustKmh = p.gustKmh, windDeg = p.windDeg) else w
    h.copy(weather = wind.copy(weatherCode = p.weatherCode ?: w.weatherCode, tempC = p.tempC ?: w.tempC), night = !day)
  }

/**
 * What the lines read: the 24 [hours] ([hoursOfThePage]), the swell of each in m (null: not known) and the tide of the beach. [seen]: the
 * rate of the rain the radar sees now; [dry]: whether the whole of it is said dry ([DayRain]).
 */
internal class LineReading(
  val hours: List<FriseHour>,
  val swell: List<Double?>,
  val tide: List<TideExtreme>,
  val freezing: List<Iso?>,
  val now: Long,
  val seen: Double? = null,
  val dry: Boolean = true,
) {
  /** Whether [l] has something to draw in these hours. */
  fun has(l: HourLine): Boolean =
    when (l) {
      HourLine.Sky -> hours.any { it.weather?.weatherCode != null }
      HourLine.Temperature -> hours.count { it.weather?.tempC != null } > 1
      HourLine.Rain -> hours.any { it.weather?.rainMm != null }
      HourLine.Wind -> hours.count { it.weather?.windKmh != null } > 1
      HourLine.Swell -> swell.any { it != null }
      HourLine.Tide -> hours.count { Frise.tideHeight(tide, it.timeUtc) != null } > 1
      HourLine.Freezing -> freezing.count { it != null } > 1
    }

  /** What [l] says of the hour [i]; null when it is not known. */
  fun said(l: HourLine, i: Int, dry: String): String? {
    val h = hours[i]
    val w = h.weather
    // The rain the radar sees goes before the forecast of the hour under way, as on the page of a day.
    val raining = seen?.takeIf { h.timeUtc <= now && now < h.timeUtc + 3600 }
    return when (l) {
      HourLine.Sky -> Words.weatherAt(w?.weatherCode, !h.night)
      HourLine.Temperature -> w?.tempC?.let(Words::degrees)
      HourLine.Rain ->
        when (HomeBoard.hourRain(w?.rainMm, w?.rainProbabilityPct, raining != null)) {
          null -> null
          HomeBoard.RainWord.Amount -> Words.mm(w?.rainMm ?: 0.0)
          HomeBoard.RainWord.Raining -> Words.rainsNow(w?.weatherCode)
          HomeBoard.RainWord.Chance -> "${w?.rainProbabilityPct?.roundToInt()}\u00A0%"
          HomeBoard.RainWord.Dry -> dry
        }
      HourLine.Wind -> w?.windKmh?.let(Words::kmh)
      HourLine.Swell -> swell[i]?.let { Units.sea(it) }
      HourLine.Tide -> Frise.nextExtreme(tide, Frise.tideInstant(h.timeUtc, now))?.takeIf { Frise.tideHeight(tide, h.timeUtc) != null }?.let { Words.tideTrend(it, 0).first }
      HourLine.Freezing -> freezing[i]?.let { NearbyBoard.freezingSaid(it).first }
    }
  }
}

/** The name of a line. */
internal fun lineLabel(l: HourLine): Int =
  when (l) {
    HourLine.Sky -> R.string.frise_sky
    HourLine.Temperature -> R.string.line_temperature
    HourLine.Rain -> R.string.frise_rain
    HourLine.Wind -> R.string.frise_wind
    HourLine.Swell -> R.string.line_swell
    HourLine.Tide -> R.string.frise_tide
    HourLine.Freezing -> R.string.line_freezing
  }

// The column of the names and of what they say, the band of the hours over the lines and the space under them, in dp.
private const val LABELS = 92f
private const val HEAD = 34f
private const val FOOT = 8f

/** Where the row of a line starts in the frise of the « Heures » page (0 for those drawn here), and its height, in dp. */
private fun band(l: HourLine): Pair<Float, Float> =
  when (l) {
    HourLine.Sky -> 20f to 56f
    HourLine.Temperature -> 62f to 78f
    HourLine.Rain -> 132f to 56f
    HourLine.Wind -> 176f to 72f
    HourLine.Swell -> 0f to 66f
    HourLine.Tide -> 236f to 78f
    HourLine.Freezing -> 0f to 68f
  }

/** The top of each of [lines], then the bottom of the last one, in dp. */
private fun tops(lines: List<HourLine>): List<Float> = lines.runningFold(HEAD) { y, l -> y + band(l).second }

/**
 * The [lines] of [r] in one frame, the hour [cursor] ringed in green across all of them: it follows the finger, and a screen reader moves
 * it by its steps ([day]: what it says before the hour). [dayWind]: the line written in the row of the wind on a day too far to have it by the hour.
 */
@Composable
internal fun HourLines(lines: List<HourLine>, r: LineReading, cursor: Int, now: Boolean, offsetS: Int, dayWind: String?, day: String, onCursor: (Int) -> Unit) {
  val names = lines.map { stringResource(lineLabel(it)) }
  val dry = stringResource(R.string.frise_dry)
  val nowWord = stringResource(R.string.frise_now)
  val gusts = stringResource(R.string.frise_gusts)
  val nothing = stringResource(R.string.line_nothing)
  val pal = BoardPalette.current
  val said = lines.map { r.said(it, cursor, dry) }
  val description = stringResource(R.string.frise_description)
  val state = "$day · " + names.zip(said).joinToString(", ") { (n, v) -> "$n ${v ?: nothing}" }
  val update by rememberUpdatedState(onCursor)
  Box(
    Modifier.fillMaxWidth()
      .height((tops(lines).last() + FOOT).dp)
      .semantics {
        contentDescription = description
        stateDescription = state
        progressBarRangeInfo = ProgressBarRangeInfo(cursor.toFloat(), 0f..(Frise.HOURS - 1).toFloat(), steps = Frise.HOURS - 2)
        setProgress { v ->
          update(v.roundToInt().coerceIn(0, Frise.HOURS - 1))
          true
        }
      }
      .pointerInput(Unit) { detectTapGestures { update(hourAt(it.x, LABELS)) } }
      .pointerInput(Unit) {
        detectHorizontalDragGestures(onDragStart = { update(hourAt(it.x, LABELS)) }) { change, _ ->
          change.consume()
          update(hourAt(change.position.x, LABELS))
        }
      }
  ) {
    LinesGround(lines, r, offsetS, dayWind, dry, nothing, pal, Modifier.matchParentSize())
    val measurer = rememberTextMeasurer(cacheSize = 48)
    Spacer(
      Modifier.matchParentSize().drawBehind {
        val g = FriseGeometry(r.hours, density, size.width, labels = LABELS)
        val k = density
        val xc = g.xC(cursor)
        val tops = tops(lines)
        val chosen = if (now) nowWord else Words.hour(r.hours[cursor].timeUtc, offsetS)
        drawHourTags(g, r.hours, offsetS, chosen, measurer, xc)
        lines.forEachIndexed { n, l ->
          val (from, height) = band(l)
          label(measurer, names[n], said[n], l, tops[n] * k, height * k)
          translate(top = (tops[n] - from) * k) {
            when (l) {
              HourLine.Temperature -> drawTemperatureEnds(g, r.hours, measurer, xc)
              HourLine.Wind -> drawGust(g, r.hours, measurer, gusts, xc)
              HourLine.Tide -> g.tide(r.tide)?.let { drawTideTimes(g, r.tide, it, offsetS, measurer, xc) }
              HourLine.Swell -> swellReading(g, r.swell, cursor, measurer, xc)
              HourLine.Freezing -> freezingReading(g, r.freezing, measurer, xc)
              else -> {}
            }
          }
        }
        // The ring runs over the lines that have a drawing, never over the words of one that has none.
        var start = tops[0]
        lines.forEachIndexed { n, l ->
          val last = n == lines.lastIndex
          if (r.has(l) && !last) return@forEachIndexed
          val end = if (r.has(l)) tops[n + 1] else tops[n]
          if (end - start > 1f) hourRing(xc, g.step, start * k, end * k, pal.accent)
          start = tops[n + 1]
        }
        drawHourPill(g, chosen, measurer, xc, pal)
      }
    )
  }
}

/** What the hour chosen does not change, in a layer of its own as in the frise of a page: drawn once while the finger slides. */
@Composable
private fun LinesGround(lines: List<HourLine>, r: LineReading, offsetS: Int, dayWind: String?, dry: String, nothing: String, pal: BoardPalette, modifier: Modifier) {
  val measurer = rememberTextMeasurer()
  Spacer(
    modifier.graphicsLayer().drawBehind {
      val k = density
      val g = FriseGeometry(r.hours, k, size.width, labels = LABELS)
      val tops = tops(lines)
      val top = tops.first() * k
      val bottom = tops.last() * k
      r.hours.forEachIndexed { i, h ->
        val x = g.gx + g.step * i
        if (h.night) drawRect(Color.Black.copy(alpha = 0.16f), Offset(x, top), Size(g.step + 0.4f * k, bottom - top))
        if (dayStarts(i, h, offsetS)) drawLine(VigieColors.Ink.copy(alpha = 0.25f), Offset(x, top), Offset(x, bottom), k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * k, 4 * k)))
      }
      lines.forEachIndexed { n, l ->
        val (from, height) = band(l)
        if (n > 0) drawLine(VigieColors.Ink.copy(alpha = 0.10f), Offset(0f, tops[n] * k), Offset(size.width, tops[n] * k), k)
        // The wind of a far day is said in words by its own row.
        if (!r.has(l) && !(l == HourLine.Wind && dayWind != null)) {
          text(measurer, nothing, g.gx, (tops[n] + height / 2 + 4) * k, VigieColors.Text3)
          return@forEachIndexed
        }
        translate(top = (tops[n] - from) * k) {
          when (l) {
            HourLine.Sky -> drawSky(g, r.hours, pal)
            HourLine.Temperature -> drawTemperature(g, r.hours)
            HourLine.Rain -> drawRain(g, r.hours, measurer, dry.takeIf { r.dry }, pal, total = false)
            HourLine.Wind -> drawWind(g, r.hours, measurer, dayWind)
            HourLine.Tide -> drawTide(g, r.tide)
            HourLine.Swell -> swellGround(g, r.swell)
            HourLine.Freezing -> freezingGround(g, r.freezing)
          }
        }
      }
    }
  )
}

/** The name of a line and under it what it says of the hour chosen, in the middle of its height; two lines at most for the sky. */
private fun DrawScope.label(measurer: TextMeasurer, name: String, said: String?, l: HourLine, top: Float, height: Float) {
  val k = density
  val room = Constraints(maxWidth = ((LABELS - 8) * k).toInt())
  val a = measurer.measure(name, TextStyle(color = VigieColors.Text2, fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, constraints = room)
  val sky = l == HourLine.Sky
  val style = TextStyle(color = VigieColors.Text, fontSize = if (sky) 13.sp else 16.sp, fontWeight = FontWeight.Bold, lineHeight = 1.1.em)
  val b = measurer.measure(said ?: "—", if (said == null) style.copy(color = VigieColors.Text3) else style, maxLines = if (sky) 2 else 1, overflow = TextOverflow.Ellipsis, constraints = room)
  val y = top + (height - a.size.height - b.size.height) / 2
  drawText(a, topLeft = Offset(0f, y))
  drawText(b, topLeft = Offset(0f, y + a.size.height))
}

// The bars of the swell between these heights of its row, from 0 m to the highest of the day (2 m at least: a calm day stays low).
private const val SWELL_TOP = 20f
private const val SWELL_FOOT = 60f

private fun FriseGeometry.swellBar(m: Double, swell: List<Double?>): Float = (SWELL_FOOT - SWELL_TOP) * k * (m / max(2.0, swell.filterNotNull().max())).toFloat()

private fun DrawScope.swellGround(g: FriseGeometry, swell: List<Double?>) {
  swell.forEachIndexed { i, m -> if (m != null) swellColumn(g, i, m, swell, VigieColors.Water.copy(alpha = 0.62f)) }
}

private fun DrawScope.swellColumn(g: FriseGeometry, i: Int, m: Double, swell: List<Double?>, colour: Color) {
  val k = density
  val h = max(2 * k, g.swellBar(m, swell))
  drawRoundRect(colour, Offset(g.gx + g.step * i + 0.75f * k, SWELL_FOOT * k - h), Size(g.step - 1.5f * k, h), CornerRadius(2 * k))
}

/** The bar of the hour chosen in full, and the highest of the day over its own. */
private fun DrawScope.swellReading(g: FriseGeometry, swell: List<Double?>, cursor: Int, measurer: TextMeasurer, xc: Float) {
  val k = density
  val top = swell.indices.filter { swell[it] != null }.maxByOrNull { swell[it]!! } ?: return
  swell[cursor]?.let { swellColumn(g, cursor, it, swell, VigieColors.Water) }
  val x = g.xC(top).coerceIn(g.gx + 16 * k, g.gx + g.gw - 16 * k)
  text(measurer, Units.sea(swell[top]!!), x, SWELL_FOOT * k - g.swellBar(swell[top]!!, swell) - 5 * k, VigieColors.Text, Anchor.Middle, avoid = xc, clear = g.clear)
}

/** The heights of 0 °C and their curve, on 600 m at least so that a steady day stays flat. */
private fun FriseGeometry.freezing(isos: List<Iso?>): Pair<List<Pair<Int, Double>>, List<Offset>>? {
  val levels = isos.mapIndexedNotNull { i, g -> g?.let { i to it.m } }
  if (levels.size < 2) return null
  val lo = levels.minOf { it.second }
  val hi = levels.maxOf { it.second }
  val mid = (lo + hi) / 2
  val half = max(300.0, (hi - lo) / 2)
  return levels to curve(levels, mid - half, mid + half, y(20f), 26 * k)
}

private fun DrawScope.freezingGround(g: FriseGeometry, isos: List<Iso?>) {
  val (_, pts) = g.freezing(isos) ?: return
  val ink = VigieColors.temperature(0.0)
  val foot = g.y(56f)
  val fill = smoothPath(pts).apply {
    lineTo(pts.last().x, foot)
    lineTo(pts.first().x, foot)
    close()
  }
  drawPath(fill, Brush.verticalGradient(listOf(ink.copy(alpha = 0.30f), ink.copy(alpha = 0f)), startY = g.y(20f), endY = foot))
  drawPath(smoothPath(pts), ink, style = Stroke(2.5f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.freezingReading(g: FriseGeometry, isos: List<Iso?>, measurer: TextMeasurer, xc: Float) {
  val k = density
  val (levels, pts) = g.freezing(isos) ?: return
  val top = levels.indices.maxBy { levels[it].second }
  val low = levels.indices.minBy { levels[it].second }
  fun said(j: Int, dy: Float) =
    text(measurer, NearbyBoard.freezingSaid(isos[levels[j].first]!!).first, pts[j].x.coerceIn(g.gx + 20 * k, g.gx + g.gw - 20 * k), pts[j].y + dy, VigieColors.Text, Anchor.Middle, avoid = xc, clear = g.clear)
  said(top, -7 * k)
  // Two heights that round to the same hundred are said once.
  if ((levels[top].second / 100).roundToInt() != (levels[low].second / 100).roundToInt()) said(low, 17 * k)
}
