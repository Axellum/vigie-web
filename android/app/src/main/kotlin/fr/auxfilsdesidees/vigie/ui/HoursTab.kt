package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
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
import androidx.compose.ui.unit.sp
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.SpotHours
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The « Heures » tab: the page of a day ([DayView]) in the tab, opened on today at the hour under way each time the tab is.
 */
@Composable
internal fun HoursTab(state: HomeState.Ready, followsSpots: Boolean) {
  // Null: today, now, whatever the hour is when it is looked at.
  var day by rememberSaveable { mutableStateOf<Long?>(null) }
  var hour by rememberSaveable { mutableStateOf<Long?>(null) }
  DayView(state, followsSpots, day, hour) { d, h ->
    day = d
    hour = h
  }
}

@Composable
internal fun Mention(text: String) {
  Text(text, color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
}

// --------------------------------------------------------------------------------------------------------- the frise

/** The words drawn inside the frise, read once from the resources. */
private data class FriseWords(
  val sky: String,
  val temp: String,
  val rain: String,
  val wind: String,
  val tide: String,
  val vigil: String,
  val coast: String,
  val dry: String,
  val now: String,
  val gusts: String,
  val noAlert: String,
  val unread: String,
  val noTide: String,
  val noWeather: String,
  val vigilUnread: String,
  val vigilNoSource: String,
  val vigilNotHere: String,
  val vigilUntimed: String,
  val vigilUnknown: String,
  val vigilExpiredUnknown: String,
)

// The frise's geometry, in dp, from the prototype (a card of 446 dp; label column of 62 dp; rows at fixed heights).
private const val LABEL_COLUMN = 62f
private const val RIGHT_PAD = 12f
private const val WEATHER_BLOCK = 210f
private const val NO_WEATHER_BLOCK = 40f

// The official warnings of the place, under the wind: one lane per warning (three at most), or one line of text.
private const val VIGIL_TOP = 246f
private const val VIGIL_LANE = 20f
private const val VIGIL_LANES = 3

private fun vigilBlock(lanes: Int): Float = 10f + VIGIL_LANE * lanes.coerceIn(1, VIGIL_LANES)

// The rows of the sea (tide, coastal warning, three activities), under the warnings; dropped without a followed spot.
private const val SEA_BLOCK = 175f

/** The hour under [x], after a column of [labels] dp. */
internal fun PointerInputScope.hourAt(x: Float, labels: Float = LABEL_COLUMN): Int {
  val gx = labels.dp.toPx()
  val step = (size.width - (labels + RIGHT_PAD).dp.toPx()) / Frise.HOURS
  return floor((x - gx) / step).toInt().coerceIn(0, Frise.HOURS - 1)
}

/**
 * The frise of [hours], a card of 24 columns: sky, temperature, rain, wind, the official warnings of the place, then the sea of the
 * followed spot. The cursor follows the finger; a screen reader moves it by its steps ([label], what it says of the hour). [dayWind]:
 * the line written in the row of the wind on a day too far to have it hour by hour.
 */
@Composable
internal fun FriseCard(
  hours: List<FriseHour>,
  cursor: Int,
  today: Boolean,
  spot: SpotHours?,
  seaRows: Boolean,
  report: Vigil.Report,
  offsetS: Int,
  dayWind: String?,
  label: String,
  dry: Boolean,
  onCursor: (Int) -> Unit,
) {
  val hasWeather = hours.any { it.weather != null }
  // Without the hourly weather, its four rows give way to one line: everything under them moves up.
  val shift = if (hasWeather) 0f else NO_WEATHER_BLOCK - WEATHER_BLOCK
  val sea = if (seaRows) 0f else -SEA_BLOCK
  val t0 = hours.first().timeUtc
  val lanes = remember(report, t0) { Vigil.lanes(report.view.live, t0, t0 + Frise.HOURS * 3600L) }
  // The rows under the warnings move down by as many lanes as there are warnings to draw.
  val vb = vigilBlock(lanes.size)
  val words =
    FriseWords(
      sky = stringResource(R.string.frise_sky),
      temp = stringResource(R.string.frise_temp),
      rain = stringResource(R.string.frise_rain),
      wind = stringResource(R.string.frise_wind),
      tide = stringResource(R.string.frise_tide),
      vigil = stringResource(R.string.frise_vigil),
      coast = stringResource(R.string.frise_coast),
      dry = stringResource(R.string.frise_dry),
      now = stringResource(R.string.frise_now),
      gusts = stringResource(R.string.frise_gusts),
      noAlert = stringResource(R.string.frise_no_alert),
      unread = stringResource(R.string.frise_unread),
      noTide = stringResource(R.string.frise_no_tide),
      noWeather = stringResource(R.string.hours_no_weather),
      vigilUnread = stringResource(R.string.frise_vigil_unread),
      vigilNoSource = stringResource(R.string.frise_vigil_nosource),
      vigilNotHere = stringResource(R.string.frise_vigil_not_here),
      vigilUntimed = stringResource(R.string.frise_vigil_untimed),
      vigilUnknown = stringResource(R.string.frise_vigil_unknown),
      vigilExpiredUnknown = stringResource(R.string.frise_vigil_expired_unknown),
    )
  val description = stringResource(R.string.frise_description)
  val update by rememberUpdatedState(onCursor)
  val shape = RoundedCornerShape(22.dp)
  // The green of what is chosen, as the hour and the day under way of the strips and the cursor of the Sea.
  val pal = BoardPalette.current
  Box(
    Modifier.fillMaxWidth()
      .height((446f + shift + vb + sea).dp)
      .background(VigieColors.Glass, shape)
      .border(1.5.dp, VigieColors.GlassBorder, shape)
      .semantics {
        contentDescription = description
        stateDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo(cursor.toFloat(), 0f..(Frise.HOURS - 1).toFloat(), steps = Frise.HOURS - 2)
        setProgress { v ->
          update(v.roundToInt().coerceIn(0, Frise.HOURS - 1))
          true
        }
      }
      .pointerInput(Unit) { detectTapGestures { update(hourAt(it.x)) } }
      .pointerInput(Unit) {
        detectHorizontalDragGestures(onDragStart = { update(hourAt(it.x)) }) { change, _ ->
          change.consume()
          update(hourAt(change.position.x))
        }
      }
  ) {
    FriseGround(hours, spot, seaRows, lanes, offsetS, hasWeather, shift, vb, sea, words, dayWind, pal, dry, Modifier.matchParentSize())
    // The words are the same from one hour to the next, but for a few: all of them fit in the cache.
    val measurer = rememberTextMeasurer(cacheSize = 48)
    Spacer(
      Modifier.matchParentSize().drawBehind {
        drawFriseReading(FriseGeometry(hours, density, size.width, shift, vb, sea), hours, cursor, today, spot, seaRows, report, lanes, offsetS, hasWeather, measurer, words, dayWind, pal)
      }
    )
  }
}

/**
 * What the hour chosen does not change: the nights, the curves, the bars, the icons. In a layer of its own and skipped while its
 * parameters are the same, so that it is drawn once and not again at each hour the finger passes.
 */
@Composable
private fun FriseGround(
  hours: List<FriseHour>,
  spot: SpotHours?,
  seaRows: Boolean,
  lanes: List<Vigil.Lane>,
  offsetS: Int,
  hasWeather: Boolean,
  shift: Float,
  vb: Float,
  sea: Float,
  words: FriseWords,
  dayWind: String?,
  pal: BoardPalette,
  dry: Boolean,
  modifier: Modifier,
) {
  val measurer = rememberTextMeasurer()
  Spacer(
    modifier.graphicsLayer().drawBehind {
      drawFriseGround(FriseGeometry(hours, density, size.width, shift, vb, sea), hours, spot, seaRows, lanes, offsetS, hasWeather, measurer, words, dayWind, pal, dry)
    }
  )
}

/** Where things are on the frise, in px: its hours across, its rows down. */
internal class FriseGeometry(hours: List<FriseHour>, val k: Float, val width: Float, private val shift: Float = 0f, private val vb: Float = 0f, sea: Float = 0f, labels: Float = LABEL_COLUMN) {
  val gx = labels * k
  val gw = width - (labels + RIGHT_PAD) * k
  val step = gw / Frise.HOURS

  /** How far from the line of the cursor stands a label it would cross: out of its ring too where the names take more room. */
  val clear = if (labels > LABEL_COLUMN) step / 2 + 3 * k else 5 * k
  val t0 = hours.first().timeUtc
  val t1 = t0 + Frise.HOURS * 3600L
  val gridTop = y(32f)
  val gridBottom = yb(428f + sea)
  val foot = yb(440f + sea)

  fun xC(i: Int) = gx + step * (i + 0.5f)

  fun xT(t: Long) = gx + gw * ((t - t0).toFloat() / (t1 - t0))

  /** The top band and the weather rows. */
  fun y(v: Float) = v * k

  /** The official warnings, under the weather. */
  fun yv(v: Float) = (v + shift) * k

  /** The rows under the warnings. */
  fun yb(v: Float) = (v + shift + vb) * k

  /** The curve of [values] by hour in a band of [height] px from [top], [lo] at its foot and [hi] at its head. */
  fun curve(values: List<Pair<Int, Double>>, lo: Double, hi: Double, top: Float, height: Float) =
    values.map { (i, v) -> Offset(xC(i), top + height - ((v - lo) / (hi - lo)).toFloat() * height) }

  /** The temperatures and their curve, on at least 4 °C so a flat day stays flat; null under two. */
  fun temperatures(hours: List<FriseHour>): Pair<List<Pair<Int, Double>>, List<Offset>>? {
    val temps = hours.mapIndexedNotNull { i, h -> h.weather?.tempC?.let { i to it } }
    if (temps.size < 2) return null
    var lo = temps.minOf { it.second }
    var hi = temps.maxOf { it.second }
    if (hi - lo < 4) {
      val mid = (hi + lo) / 2
      lo = mid - 2
      hi = mid + 2
    }
    return temps to curve(temps, lo, hi, y(82f), 38 * k)
  }
}

internal enum class Anchor { Start, Middle, End }

internal fun DrawScope.text(
  measurer: TextMeasurer,
  s: String,
  x: Float,
  baseline: Float,
  color: Color,
  anchor: Anchor = Anchor.Start,
  size: Float = 12f,
  bold: Boolean = false,
  avoid: Float? = null,
  clear: Float = 5 * density,
) {
  val r = measurer.measure(s, TextStyle(color = color, fontSize = size.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal))
  var left =
    when (anchor) {
      Anchor.Start -> x
      Anchor.Middle -> x - r.size.width / 2f
      Anchor.End -> x - r.size.width
    }
  // [avoid] is the cursor's line: a label it would cross moves beside it, to the right, else to the left near the edge
  if (avoid != null && avoid > left - clear + 2 * density && avoid < left + r.size.width + clear - 2 * density) {
    left = if (avoid + clear + r.size.width <= this.size.width - 4 * density) avoid + clear else avoid - clear - r.size.width
  }
  drawText(r, topLeft = Offset(left, baseline - r.firstBaseline))
}

private fun DrawScope.rowName(measurer: TextMeasurer, word: String, baseline: Float) = text(measurer, word, 12 * density, baseline, VigieColors.Text2)

private fun DrawScope.drawFriseGround(
  g: FriseGeometry,
  hours: List<FriseHour>,
  spot: SpotHours?,
  seaRows: Boolean,
  lanes: List<Vigil.Lane>,
  offsetS: Int,
  hasWeather: Boolean,
  measurer: TextMeasurer,
  w: FriseWords,
  dayWind: String?,
  pal: BoardPalette,
  dry: Boolean,
) {
  val k = density
  val gx = g.gx
  val gw = g.gw
  val step = g.step

  // nights
  hours.forEachIndexed { i, h ->
    if (h.night) drawRect(Color.Black.copy(alpha = 0.16f), Offset(gx + step * i, g.gridTop), Size(step + 0.4f * k, g.gridBottom - g.gridTop))
  }
  // change of day
  hours.forEachIndexed { i, h ->
    if (dayStarts(i, h, offsetS)) {
      val x = gx + step * i
      drawLine(VigieColors.Ink.copy(alpha = 0.25f), Offset(x, g.y(30f)), Offset(x, g.gridBottom), k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * k, 4 * k)))
    }
  }

  if (hasWeather) {
    rowName(measurer, w.sky, g.y(54f))
    drawSky(g, hours, pal)
    rowName(measurer, w.temp, g.y(106f))
    drawTemperature(g, hours)
    rowName(measurer, w.rain, g.y(166f))
    drawRain(g, hours, measurer, w.dry.takeIf { dry }, pal)
    rowName(measurer, w.wind, g.y(214f))
    drawWind(g, hours, measurer, dayWind)
  } else {
    val r =
      measurer.measure(
        w.noWeather,
        TextStyle(color = VigieColors.Text3, fontSize = 12.sp),
        constraints = Constraints(maxWidth = (g.width - 24 * k).toInt().coerceAtLeast(1)),
      )
    drawText(r, topLeft = Offset(12 * k, g.y(36f)))
  }

  // the official warnings of the place: one lane per warning over the hours it applies
  rowName(measurer, w.vigil, g.yv(VIGIL_TOP + 14f))
  lanes.take(VIGIL_LANES).forEachIndexed { j, lane ->
    val x0 = g.xT(lane.start)
    drawRoundRect(VigieColors.warning(lane.warning.level), Offset(x0, g.laneTop(j)), Size(g.laneEnd(lane) - x0, 16 * k), CornerRadius(6 * k))
  }
  if (lanes.size > VIGIL_LANES) {
    text(measurer, "+${lanes.size - VIGIL_LANES}", 12 * k, g.yv(VIGIL_TOP + 14f + VIGIL_LANE * (VIGIL_LANES - 1)), VigieColors.Text3)
  }

  if (seaRows) drawSeaGround(g, hours, spot, measurer, w)
  for (i in 0 until Frise.HOURS step 4) text(measurer, Words.hour(hours[i].timeUtc, offsetS), g.xC(i), g.foot, VigieColors.Text3, Anchor.Middle)
}

/** The row of the sky: one icon every three hours. Each row draws where it stands in the frise of a page; the block of the Accueil moves it. */
internal fun DrawScope.drawSky(g: FriseGeometry, hours: List<FriseHour>, pal: BoardPalette) {
  for (i in 0 until Frise.HOURS step 3) {
    val h = hours[i + 1]
    weatherIcon(h.weather?.weatherCode, !h.night, g.gx + g.step * (i + 1.5f), g.y(48f), 28 * density, pal)
  }
}

/** The row of the temperature: the curve coloured by the charter's ramp. */
internal fun DrawScope.drawTemperature(g: FriseGeometry, hours: List<FriseHour>) {
  val k = density
  g.temperatures(hours)?.let { (temps, pts) ->
    val mean = VigieColors.temperature(temps.map { it.second }.average())
    val fill = smoothPath(pts).apply {
      lineTo(pts.last().x, g.y(128f))
      lineTo(pts.first().x, g.y(128f))
      close()
    }
    drawPath(fill, Brush.verticalGradient(listOf(mean.copy(alpha = 0.34f), mean.copy(alpha = 0f)), startY = g.y(82f), endY = g.y(128f)))
    val span = (pts.last().x - pts.first().x).coerceAtLeast(1f)
    val stops = temps.mapIndexed { j, (_, v) -> ((pts[j].x - pts.first().x) / span) to VigieColors.temperature(v) }.toTypedArray()
    drawPath(
      smoothPath(pts),
      Brush.horizontalGradient(*stops, startX = pts.first().x, endX = pts.last().x),
      style = Stroke(3.5f * k, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
  }
}

/** The row of the rain: pill bars on a square-root scale, the day's total; [dry] only when every hour is known and dry. */
internal fun DrawScope.drawRain(g: FriseGeometry, hours: List<FriseHour>, measurer: TextMeasurer, dry: String?, pal: BoardPalette, total: Boolean = true) {
  val k = density
  drawRect(VigieColors.Ink.copy(alpha = 0.1f), Offset(g.gx, g.y(179f)), Size(g.gw, 1.5f * k))
  val rains = hours.map { it.weather?.rainMm }
  val known = rains.filterNotNull()
  if (known.isEmpty()) return
  val sum = known.sum()
  if (known.max() >= HomeBoard.WET_HOUR_MM) {
    val mMax = max(2.0, known.max())
    val lw = 7 * k
    rains.forEachIndexed { i, mm ->
      if (mm == null || mm <= 0) return@forEachIndexed
      val hp = (6 + (34 - 6) * sqrt(min(mm, mMax) / mMax)).toFloat() * k
      drawRoundRect(pal.rainOf(mm), Offset(g.xC(i) - lw / 2, g.y(180f) - hp), Size(lw, hp), CornerRadius(lw / 2))
    }
    if (total) {
      val said = Words.mm(sum)
      fun wide(word: String) = measurer.measure(word, TextStyle(fontSize = 12.sp)).size.width.toFloat()
      val end = g.low(hours)?.let { (at, low) -> g.totalEnd(wide(said), at.x, wide(low)) } ?: (g.gx + g.gw)
      text(measurer, said, end, g.y(146f), pal.rainInk(known.max()), Anchor.End)
    }
  } else if (dry != null && known.size == rains.size) {
    text(measurer, dry, g.gx + g.gw / 2, g.y(170f), VigieColors.Text3, Anchor.Middle)
  }
}

/** The row of the wind: the mean wind's curve from 0, an arrow every three hours (pointing where it goes); [dayWind] in words without an hour of it. */
internal fun DrawScope.drawWind(g: FriseGeometry, hours: List<FriseHour>, measurer: TextMeasurer, dayWind: String?) {
  val k = density
  val winds = hours.mapIndexedNotNull { i, h -> h.weather?.windKmh?.let { i to it } }
  if (winds.isEmpty() && dayWind != null) {
    val r = measurer.measure(dayWind, TextStyle(color = VigieColors.Text3, fontSize = 12.sp), constraints = Constraints(maxWidth = g.gw.toInt().coerceAtLeast(1)))
    drawText(r, topLeft = Offset(g.gx, g.y(210f) - r.size.height / 2f))
  }
  if (winds.size >= 2) {
    val top = g.y(196f)
    val pts = g.curve(winds, 0.0, max(1.0, winds.maxOf { it.second } * 1.05), top, 22 * k)
    val fill = smoothPath(pts).apply {
      lineTo(pts.last().x, g.y(222f))
      lineTo(pts.first().x, g.y(222f))
      close()
    }
    drawPath(fill, Brush.verticalGradient(listOf(VigieColors.Wind.copy(alpha = 0.34f), VigieColors.Wind.copy(alpha = 0f)), startY = top, endY = g.y(222f)))
    drawPath(smoothPath(pts), VigieColors.Wind, style = Stroke(3 * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
  }
  for (i in 1 until Frise.HOURS step 3) {
    val deg = hours[i].weather?.windDeg ?: continue
    windArrow(g.xC(i), g.y(236f), 12 * k, deg, VigieColors.Wind)
  }
}

/** Where the lowest temperature is on the curve, and its words; null without a curve, or all along the same. */
private fun FriseGeometry.low(hours: List<FriseHour>): Pair<Offset, String>? =
  temperatures(hours)?.let { (temps, pts) ->
    val j = temps.indices.minBy { temps[it].second }
    if (j == temps.indices.maxBy { temps[it].second }) null else pts[j] to Words.degrees(temps[j].second)
  }

/**
 * Where the total of the rain ends, [total] wide: at the end of the hours, or before the lowest temperature ([low] wide, at [lowX])
 * when it stands there, right over the total. The words of that temperature move by their own width when the cursor crosses them.
 */
internal fun FriseGeometry.totalEnd(total: Float, lowX: Float, low: Float): Float {
  val end = gx + gw
  return if (lowX + low + 2 * clear <= end - total) end else lowX - low - 2 * clear
}

/** The highest and the lowest of the temperatures, beside the cursor's line at [xc] when it would cross them. */
internal fun DrawScope.drawTemperatureEnds(g: FriseGeometry, hours: List<FriseHour>, measurer: TextMeasurer, xc: Float) {
  val k = density
  g.temperatures(hours)?.let { (temps, pts) ->
    val jMax = temps.indices.maxBy { temps[it].second }
    val jMin = temps.indices.minBy { temps[it].second }
    text(measurer, Words.degrees(temps[jMax].second), pts[jMax].x, pts[jMax].y - 8 * k, VigieColors.temperature(temps[jMax].second), Anchor.Middle, avoid = xc, clear = g.clear)
    if (jMin != jMax) text(measurer, Words.degrees(temps[jMin].second), pts[jMin].x, pts[jMin].y + 18 * k, VigieColors.temperature(temps[jMin].second), Anchor.Middle, avoid = xc, clear = g.clear)
  }
}

/** The strongest gust over the curve of the wind, [said] with it. */
internal fun DrawScope.drawGust(g: FriseGeometry, hours: List<FriseHour>, measurer: TextMeasurer, said: String, xc: Float) {
  val k = density
  val gusts = hours.mapIndexedNotNull { i, h -> h.weather?.gustKmh?.let { i to it } }
  if (gusts.isEmpty()) return
  val (iG, gust) = gusts.maxBy { it.second }
  val xr = g.xC(iG).coerceIn(g.gx + 34 * k, g.gx + g.gw - 34 * k)
  text(measurer, String.format(Locale.ROOT, said, Words.kmh(gust)), xr, g.y(190f), VigieColors.Text, Anchor.Middle, avoid = xc, clear = g.clear)
}

/** A word over the columns of a frise: the name of the day that begins there, from [x], or an hour, centred on it. */
internal data class HourTag(val x: Float, val word: String, val day: Boolean)

/** Where the pill of the hour chosen stands over [xc], [wide] as its word needs, kept within the frise. */
internal fun FriseGeometry.pillAt(xc: Float, wide: Float): ClosedFloatingPointRange<Float> = (xc - wide / 2).coerceIn(6 * k, width - wide - 6 * k).let { it..(it + wide) }

/**
 * The hours over the columns and the name of the day where one begins, each making way for the [pill] of the hour chosen at [xc]: the name of
 * a day still to come stands just after the pill that would cover it, that of the day of the hour chosen goes. A name stays within the frame,
 * and an hour is written only where it touches nothing. [wide]: how wide a word is written.
 */
internal fun FriseGeometry.hourTags(hours: List<FriseHour>, offsetS: Int, xc: Float, pill: ClosedFloatingPointRange<Float>, wide: (String) -> Float): List<HourTag> {
  val taken = mutableListOf(pill)
  fun free(from: Float, w: Float) = taken.none { from < it.endInclusive + 2 * k && from + w > it.start - 2 * k }
  val tags = mutableListOf<HourTag>()
  hours.forEachIndexed { i, h ->
    if (!dayStarts(i, h, offsetS)) return@forEachIndexed
    val word = Words.dayShort(Words.dayKey(h.timeUtc, offsetS)).removeSuffix(".")
    val w = wide(word)
    // Midnight in the last column: the name has less room than it needs.
    val at = minOf(gx + step * i + 2 * k, width - w)
    val covered = !free(at, w)
    if (covered && xC(i) <= xc) return@forEachIndexed
    val x = if (covered) pill.endInclusive + 4 * k else at
    if (x + w > width) return@forEachIndexed
    taken += x..(x + w)
    tags += HourTag(x, word, true)
  }
  for (i in 0 until Frise.HOURS step 4) {
    val word = Words.hour(hours[i].timeUtc, offsetS)
    val w = wide(word)
    val from = xC(i) - w / 2
    // the cursor's pill takes the place
    if (abs(xC(i) - xc) < 40 * k || !free(from, w)) continue
    taken += from..(from + w)
    tags += HourTag(xC(i), word, false)
  }
  return tags
}

/** The word of the pill of the hour chosen, as it is written in it. */
private fun pillWord(measurer: TextMeasurer, word: String, color: Color) = measurer.measure(word, TextStyle(color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold))

/** The hours and the days over the columns ([hourTags]), beside the pill that says [word] at [xc]. */
internal fun DrawScope.drawHourTags(g: FriseGeometry, hours: List<FriseHour>, offsetS: Int, word: String, measurer: TextMeasurer, xc: Float) {
  val pill = g.pillAt(xc, pillWord(measurer, word, VigieColors.Text).size.width + 16 * density)
  val tags = g.hourTags(hours, offsetS, xc, pill) { measurer.measure(it, TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal)).size.width.toFloat() }
  for (tag in tags) {
    if (tag.day) text(measurer, tag.word, tag.x, g.y(22f), VigieColors.Text2) else text(measurer, tag.word, tag.x, g.y(22f), VigieColors.Text3, Anchor.Middle)
  }
}

/** The pill of the hour chosen, over its ring. */
internal fun DrawScope.drawHourPill(g: FriseGeometry, word: String, measurer: TextMeasurer, xc: Float, pal: BoardPalette) {
  val k = density
  val r = pillWord(measurer, word, pal.chosenInk)
  val cw = r.size.width + 16 * k
  val xl = g.pillAt(xc, cw).start
  drawRoundRect(pal.accent.copy(alpha = CHOSEN_VEIL), Offset(xl, g.y(6f)), Size(cw, 22 * k), CornerRadius(11 * k))
  drawRoundRect(pal.accent, Offset(xl, g.y(6f)), Size(cw, 22 * k), CornerRadius(11 * k), style = Stroke(1.5f * k))
  drawText(r, topLeft = Offset(xl + 8 * k, g.y(6f) + (22 * k - r.size.height) / 2))
}

/** The hour [h], the [i]-th of the frise, is the first of a day begun on it. */
internal fun dayStarts(i: Int, h: FriseHour, offsetS: Int): Boolean = i > 0 && Math.floorMod(h.timeUtc + offsetS, 86_400L) < 3600

private fun FriseGeometry.laneTop(j: Int) = yv(VIGIL_TOP + 2f + VIGIL_LANE * j)

private fun FriseGeometry.laneEnd(lane: Vigil.Lane) = max(xT(lane.end), xT(lane.start) + 6 * k)

/** The hour chosen, and the words that make way for it. */
private fun DrawScope.drawFriseReading(
  g: FriseGeometry,
  hours: List<FriseHour>,
  cursor: Int,
  today: Boolean,
  spot: SpotHours?,
  seaRows: Boolean,
  report: Vigil.Report,
  lanes: List<Vigil.Lane>,
  offsetS: Int,
  hasWeather: Boolean,
  measurer: TextMeasurer,
  w: FriseWords,
  dayWind: String?,
  pal: BoardPalette,
) {
  val accent = pal.accent
  val k = density
  val gx = g.gx
  val gw = g.gw
  val xc = g.xC(cursor)
  // A line of text of a row starts after the cursor when it stands at the start (« Maint. »), as the warnings' lanes do.
  val lineX = if (xc < gx + 14 * k) xc + 5 * k else gx

  val chosen = if (today && cursor == 0) w.now else Words.hour(hours[cursor].timeUtc, offsetS)
  drawHourTags(g, hours, offsetS, chosen, measurer, xc)
  if (hasWeather) {
    drawTemperatureEnds(g, hours, measurer, xc)
    drawGust(g, hours, measurer, w.gusts, xc)
  }

  // the level and the phenomenon of each warning written on its lane (the widget's words), or the phenomenon alone where they have no
  // room, as the lane has the colour of the level; a warning without hours (a river
  // in flood) is on the banner of the Accueil, named here
  if (lanes.isNotEmpty()) {
    lanes.take(VIGIL_LANES).forEachIndexed { j, lane ->
      val top = g.laneTop(j)
      val x0 = g.xT(lane.start)
      // the words start after the cursor when it stands at the start of the lane (a warning already in force, read now)
      val tx = if (xc >= x0 && xc < x0 + 14 * k) xc + 5 * k else x0 + 6 * k
      val room = (g.laneEnd(lane) - 5 * k - tx).toInt()
      // Under three letters or so, the colour alone.
      if (room >= 22 * k) {
        val style = TextStyle(color = VigieColors.OnPill, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        val label = Vigil.label(lane.warning)
        val whole = measurer.measure("${Vigil.levelShort(lane.warning.level)} · $label", style, maxLines = 1, softWrap = false)
        val r =
          if (whole.size.width <= room) whole
          else measurer.measure(label, style, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = room))
        clipRect(x0, top, g.laneEnd(lane), top + 16 * k) { drawText(r, topLeft = Offset(tx, top + 12 * k - r.firstBaseline)) }
      }
    }
  } else {
    val untimed = Vigil.untimed(report.view.live)
    val (line, lineColor) =
      when (report.status) {
        Vigil.Status.Unread -> w.vigilUnread to VigieColors.Text3
        Vigil.Status.NoSource -> w.vigilNoSource to VigieColors.Text3
        Vigil.Status.None -> w.noAlert to VigieColors.Text3
        Vigil.Status.Warnings ->
          (if (untimed.isNotEmpty()) String.format(Locale.ROOT, w.vigilUntimed, untimed.map(Vigil::label).distinct().joinToString(", "))
          else if (report.view.partial) w.vigilUnread
          else w.vigilNotHere) to VigieColors.Text3
        Vigil.Status.LastKnownWarnings ->
          (if (untimed.isNotEmpty()) String.format(Locale.ROOT, w.vigilUntimed, untimed.map(Vigil::label).distinct().joinToString(", ")) else w.vigilUnknown) to VigieColors.Warning
        Vigil.Status.ExpiredUnknown -> w.vigilExpiredUnknown to VigieColors.Text3
        Vigil.Status.StatusUnknown -> w.vigilUnknown to VigieColors.Text3
      }
    text(measurer, line, lineX, g.yv(VIGIL_TOP + 14f), lineColor)
  }

  if (seaRows) drawSeaReading(g, spot, offsetS, lineX, xc, measurer, w)

  // the ring of the hour chosen and its pill
  // broken over the words of the row of the wind, on a day too far for its curve
  if (dayWind != null && hasWeather) {
    hourRing(xc, g.step, g.y(30f), g.y(190f), accent)
    hourRing(xc, g.step, g.y(232f), g.gridBottom, accent)
  } else hourRing(xc, g.step, g.y(30f), g.gridBottom, accent)
  drawHourPill(g, chosen, measurer, xc, pal)
}

/** The tide of the favourite spot between the API's extremes: the height in px of a level, and the points of its curve. */
internal class TideCurve(val yT: (Double) -> Float, val pts: List<Offset>)

internal fun FriseGeometry.tide(extremes: List<TideExtreme>): TideCurve? {
  if (extremes.size < 2) return null
  val lo = extremes.minOf { it.heightM }
  val hi = extremes.maxOf { it.heightM }
  val hh = 32 * k
  val yT = { m: Double -> yb(258f) + hh - ((m - lo) / (if (hi > lo) hi - lo else 1.0)).toFloat() * hh }
  val pts = (0..72).mapNotNull { j -> val t = t0 + (t1 - t0) * j / 72; Frise.tideHeight(extremes, t)?.let { Offset(xT(t), yT(it)) } }
  return if (pts.size >= 2) TideCurve(yT, pts) else null
}

/** The row of the tide: half cosine between the API's extremes. */
internal fun DrawScope.drawTide(g: FriseGeometry, extremes: List<TideExtreme>) {
  val k = density
  val tide = g.tide(extremes) ?: return
  val top = g.yb(258f)
  val foot = top + 32 * k
  val fill = smoothPath(tide.pts).apply {
    lineTo(tide.pts.last().x, foot)
    lineTo(tide.pts.first().x, foot)
    close()
  }
  drawPath(fill, Brush.verticalGradient(listOf(VigieColors.Water.copy(alpha = 0.42f), VigieColors.Water.copy(alpha = 0.04f)), startY = top, endY = foot))
  drawPath(smoothPath(tide.pts), VigieColors.Water, style = Stroke(2.5f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** The time of each high and low water of the frise, beside the cursor's line at [xc] when it would cross them. */
internal fun DrawScope.drawTideTimes(g: FriseGeometry, extremes: List<TideExtreme>, tide: TideCurve, offsetS: Int, measurer: TextMeasurer, xc: Float) {
  val k = density
  for (e in extremes) {
    if (e.timeUtc < g.t0 || e.timeUtc > g.t1) continue
    val xe = g.xT(e.timeUtc).coerceIn(g.gx + 16 * k, g.gx + g.gw - 16 * k)
    val ye = tide.yT(e.heightM)
    text(measurer, Words.clock(e.timeUtc, offsetS), xe, if (e.high) ye - 8 * k else ye + 18 * k, VigieColors.Text, Anchor.Middle, avoid = xc, clear = g.clear)
  }
}

/** The rows of the sea under the warnings: the tide, the coastal warning and the three activities of the favourite spot. */
private fun DrawScope.drawSeaGround(g: FriseGeometry, hours: List<FriseHour>, spot: SpotHours?, measurer: TextMeasurer, w: FriseWords) {
  val k = density

  // tide of the favourite spot: half cosine between the API's extremes
  rowName(measurer, w.tide, g.yb(276f))
  drawTide(g, spot?.tide.orEmpty())

  // official coastal warning over the favourite spot: a bar per warning, its colour word written on it (those found, even when a
  // source was not read)
  rowName(measurer, w.coast, g.yb(332f))
  if (spot != null)
    for (a in spot.alerts) {
      val s = max(a.startUtc ?: g.t0, g.t0)
      val e = min(a.endUtc ?: g.t1, g.t1)
      if (e <= s) continue
      drawRoundRect(VigieColors.warning(a.level), Offset(g.xT(s), g.yb(320f)), Size(g.xT(e) - g.xT(s), 16 * k), CornerRadius(6 * k))
      text(measurer, Words.warningLevel(a.level), g.xT(s) + 6 * k, g.yb(332f), VigieColors.OnPill, size = 11f)
    }

  // the three activities of the favourite spot, one cell per hour (night and unknown in grey)
  Frise.ACTIVITIES.forEachIndexed { r, id ->
    rowName(measurer, Words.activityShort(id), g.yb(362f + 28 * r))
    hours.forEachIndexed { i, h ->
      val v = h.verdicts[id]
      val col = if (v == null) VigieColors.Rule.copy(alpha = 0.55f) else VigieColors.verdict(v)
      drawRoundRect(col, Offset(g.gx + i * g.step + 0.75f * k, g.yb(350f + 28 * r)), Size(g.step - 1.5f * k, 15 * k), CornerRadius(4 * k))
    }
  }
}

/** The words of the rows of the sea that make way for the hour chosen: the times of the tide, what is not known. */
private fun DrawScope.drawSeaReading(g: FriseGeometry, spot: SpotHours?, offsetS: Int, lineX: Float, xc: Float, measurer: TextMeasurer, w: FriseWords) {
  val tide = g.tide(spot?.tide.orEmpty())
  if (tide == null) text(measurer, if (spot == null) w.unread else w.noTide, lineX, g.yb(276f), VigieColors.Text3)
  else drawTideTimes(g, spot?.tide.orEmpty(), tide, offsetS, measurer, xc)
  when {
    spot == null || (!spot.vigilanceKnown && spot.alerts.none { (it.startUtc ?: g.t0) < g.t1 && (it.endUtc ?: g.t1) > g.t0 }) -> text(measurer, w.unread, lineX, g.yb(332f), VigieColors.Text3)
    spot.alerts.isEmpty() -> text(measurer, w.noAlert, lineX, g.yb(332f), VigieColors.Text3)
  }
}

// -------------------------------------------------------------------------------------------- the reading of an hour

/**
 * The first line of [Readout]: the hour, its weather, and at the end how far it is, left out where the weather needs its room: on a narrow
 * screen or in a large text « Fortes averses d… » hid the snow to keep « dans 40 h ».
 */
@Composable
private fun ReadoutLine(content: @Composable () -> Unit) =
  Layout(content, Modifier.fillMaxWidth()) { m, c ->
    val loose = c.copy(minWidth = 0, minHeight = 0)
    val gap = 8.dp.roundToPx()
    val title = m[0].measure(loose)
    val room = c.maxWidth - title.width - gap
    val far = m.getOrNull(2)?.takeIf { m[1].maxIntrinsicWidth(c.maxHeight) + gap + it.maxIntrinsicWidth(c.maxHeight) <= room }?.measure(loose)
    val words = m[1].measure(loose.copy(maxWidth = (room - (far?.let { it.width + gap } ?: 0)).coerceAtLeast(0)))
    val height = maxOf(title.height, words.height, far?.height ?: 0)
    layout(c.maxWidth, height) {
      title.placeRelative(0, (height - title.height) / 2)
      words.placeRelative(title.width + gap, (height - words.height) / 2)
      far?.placeRelative(c.maxWidth - far.width, (height - far.height) / 2)
    }
  }

/**
 * The hour chosen, over the frise: its weather and its warnings ([SeaReadout] has its sea). Its height is the same at every hour of the day ([warningRows]:
 * the most warnings one of them has), or the frise under it would move away from the finger that slides on it. [far]: a day with no wind
 * nor chance of rain hour by hour, nor a feeling: no line is kept for them. [raining]: the rate the radar sees now, in the hour under way.
 */
@Composable
internal fun Readout(h: FriseHour, warnings: List<Vigilance>, rest: Vigil.Status, warningRows: Int, vigilNow: Long, nowUtc: Long, offsetS: Int, far: Boolean, weather: Boolean, modifier: Modifier = Modifier, raining: Double? = null) {
  val wx = h.weather
  val fromNow = Frise.hoursFromNow(h.timeUtc, nowUtc, offsetS)
  val said = HomeBoard.hourRain(wx?.rainMm, wx?.rainProbabilityPct, raining != null)
  Glass(modifier, padding = 14.dp) {
    ReadoutLine {
      Text(Words.readoutTitle(h.timeUtc, offsetS), color = BoardPalette.current.accent, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
      Text(
        if (wx == null) stringResource(R.string.readout_no_hour) else Words.weatherAt(wx.weatherCode, !h.night).orEmpty(),
        color = VigieColors.Text2,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (fromNow < 48) Text(Words.fromNow(fromNow), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
    // the official warnings in force at that hour, the strongest first; « jusqu'à » from the day read, not from today
    // (at Monday 3 h, a Monday 16 h end is « jusqu'à 16 h », not « jusqu'à demain 16 h »)
    for (i in 0 until warningRows) {
      val v = warnings.getOrNull(i)
      Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
        if (v == null) {
          if (i == 0) Small(
            stringResource(
              when (rest) {
                Vigil.Status.None -> R.string.readout_no_warning
                Vigil.Status.StatusUnknown -> R.string.vigil_unknown_short
                else -> R.string.vigil_unread
              }
            ),
            VigieColors.Text3,
          )
        } else {
          Text(
            Vigil.levelShort(v.level),
            color = VigieColors.OnPill,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            modifier = Modifier.background(VigieColors.warning(v.level), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 2.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text(Vigil.label(v), color = VigieColors.Text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
          Vigil.hourWords(v, h.timeUtc, vigilNow, offsetS)?.let { Text(it, color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
        }
      }
    }
    // [weather]: one hour of the day has its weather, else its line would be empty at every hour.
    if (weather) Row(Modifier.fillMaxWidth()) {
      Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(36.dp)) {
          if (wx?.weatherCode != null) WeatherIcon(wx.weatherCode, !h.night, 32.dp)
          Spacer(Modifier.width(4.dp))
          if (wx?.tempC != null) Text(Words.degrees(wx.tempC), color = VigieColors.temperature(wx.tempC), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        if (!far) Small(wx?.feelsLikeC?.let { HomeBoard.feelsLike(it) }.orEmpty(), VigieColors.Text2)
      }
      Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(36.dp)) {
          said?.let { word ->
            val rain = if (word == HomeBoard.RainWord.Raining) raining ?: 0.0 else wx?.rainMm ?: 0.0
            Icon(painterResource(R.drawable.ic_drop), null, tint = BoardPalette.current.rainInk(rain), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(
              when (word) {
                HomeBoard.RainWord.Amount -> Words.mm(rain)
                HomeBoard.RainWord.Raining -> Words.rainsNow(wx?.weatherCode)
                HomeBoard.RainWord.Chance -> "${wx?.rainProbabilityPct?.roundToInt()}\u00A0%"
                HomeBoard.RainWord.Dry -> stringResource(R.string.frise_dry)
              },
              color = if (word == HomeBoard.RainWord.Amount || word == HomeBoard.RainWord.Raining) BoardPalette.current.rainInk(rain) else VigieColors.Text,
              fontSize = 18.sp,
              maxLines = 1,
            )
          }
        }
        if (!far)
          Small(
            when (said) {
              HomeBoard.RainWord.Raining -> stringResource(R.string.readout_radar)
              HomeBoard.RainWord.Chance -> stringResource(R.string.readout_chance_word)
              else -> wx?.rainProbabilityPct?.let { stringResource(R.string.readout_chance, it.roundToInt()) }.orEmpty()
            },
            VigieColors.Text2,
          )
      }
      // A day too far has its wind in the frise's own words. Everywhere, what the hour does not have is left out, never a « — ».
      if (!far)
        Column(Modifier.weight(1.1f)) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(36.dp)) {
            wx?.windKmh?.let {
              WindArrow(wx.windDeg, 16.dp, VigieColors.Wind)
              Spacer(Modifier.width(4.dp))
              Text(Words.kmh(it), color = VigieColors.Text, fontSize = 18.sp, maxLines = 1)
            }
          }
          val parts = listOfNotNull(wx?.windDeg?.let(HomeBoard::sector), wx?.gustKmh?.let { "${HomeBoard.gustsAbbr()} ${Units.windFigure(it)}" })
          Small(parts.joinToString(" · "), VigieColors.Text2)
        }
    }
  }
}

/** The sea of the hour chosen, under the frise whose last rows are its own: the tide, and the verdict of each activity. */
@Composable
internal fun SeaReadout(h: FriseHour, spot: SpotHours?, offsetS: Int) {
  Glass(padding = 14.dp) {
    val next = spot?.let { Frise.nextExtreme(it.tide, h.timeUtc + 1800) }
    val tide = next?.let { Words.tideTrend(it, offsetS) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(Words.readoutTitle(h.timeUtc, offsetS), color = BoardPalette.current.accent, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
      Spacer(Modifier.width(8.dp))
      Small(tide?.let { "${it.first} · ${it.second}" } ?: "${stringResource(R.string.frise_tide)} —", VigieColors.Text2)
    }
    Row(Modifier.fillMaxWidth()) {
      Frise.ACTIVITIES.forEach { id ->
        val v = h.verdicts[id]
        val color = if (v == null) VigieColors.Text3 else VigieColors.verdict(v)
        Column(Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            ActivityGlyph(id, color, 15.dp)
            Spacer(Modifier.width(6.dp))
            Small(Words.activityShort(id), VigieColors.Text2)
          }
          Text(
            if (v != null) Words.verdict(v) else if (h.night) stringResource(R.string.readout_night) else "—",
            color = color,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
          )
        }
      }
    }
  }
}

/** A line of the reading, there even when it has nothing to say (the height of the card does not change). */
@Composable
private fun Small(text: String, color: Color) {
  Text(text.ifEmpty { " " }, color = color, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
