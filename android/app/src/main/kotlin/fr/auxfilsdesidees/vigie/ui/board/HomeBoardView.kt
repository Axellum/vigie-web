package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.runtime.staticCompositionLocalOf
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.R
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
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
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.HomeLookStore
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.StripStyle
import fr.auxfilsdesidees.vigie.ui.gapDp
import fr.auxfilsdesidees.vigie.ui.holdHeight
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/**
 * The home page of the Home Assistant card, drawn natively (its `pageHome`): now, beside it the gauges of the wind, the
 * pressure, the humidity and the air; the band of the sky; the storm or rain tile; the strongest line of the season; the hours
 * from now (72 hours) and the days (14), which scroll sideways. Since 2026-12-13 as the card's settings (vigie-api #275): only
 * the blocks of [look], the hours and the days each in its style ([HoursBlock], [DaysBlock]); null: the look kept on the
 * phone. The sizes are the card's, in dp for its px. The texts keep their size whatever the phone's font scale, as in a
 * drawing: the board is laid out to the dp, and a bigger font would overlap its columns. The page of the app scrolls, so
 * nothing is made smaller to fit a height (the card's `squeeze`). [onRain]: what a tap on the rain or storm tile does (the card
 * opens its Details page), none when null. [rainAlert]: the app's button of a rain alert (D1, « Me prévenir »), under the words
 * of the tile; none in the card. [onDay]: what a touch on an hour, a day or the title of a strip opens (the page of a day), nothing
 * when null. [extras]: the blocks of the day and its hours, of the sea and of the mountain; without them the board keeps to the
 * weather ([HomeLook.weatherOnly]). [then]: the hour chosen in the block of the hours, null for now: the weather, its gauges and the sun
 * are those of that hour, and what goes on saying now has the word on it ([StaysNow]). [place]: the place itself, from which the distance of a measured fog is counted; no such line when null.
 * [onTemperature]: what a touch on the temperature of now opens (the « Analyse » view of the place), nothing when null.
 */
@Composable
internal fun HomeBoardView(p: PointNow, now: Long, modifier: Modifier = Modifier, onRain: (() -> Unit)? = null, rainAlert: (@Composable () -> Unit)? = null, look: HomeLook? = null, onDay: OpenDay? = null, place: Place? = null, extras: HomeExtras? = null, then: HomeThen? = null, onTemperature: (() -> Unit)? = null) {
  val pal = BoardPalette.current
  val kept by HomeLookStore.of(LocalContext.current).look.collectAsStateWithLifecycle()
  val l = (look ?: kept).let { if (extras == null) it.weatherOnly else it }
  BoxWithConstraints(modifier.fillMaxWidth()) {
    val w = maxWidth.value
    Column(verticalArrangement = Arrangement.spacedBy(gapDp(8))) {
      HomeLook.rows(l.drawn.filter { !it.added || extras?.has(it) == true }).forEach { row ->
        val block = row.first()
        key(block) {
          when (block) {
            HomeBlock.Now ->
              Column(Modifier.holdHeight(remember { intArrayOf(0) }, then != null), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val gauges = HomeBoard.gauges(p, now)
                if (then == null) NowBlock(p, now, w, pal, gauges, onTemperature) else NowBlock(then.point, then.at, w, pal, then.gauges(gauges), null)
                // Nor today against yesterday nor a fog measured now says anything of another hour.
                if (then == null && l.againstYesterday) HomeBoard.yesterdayLine(p, now)?.let { YesterdayPill(it, pal, onTemperature) }
                place?.takeIf { then == null }?.let { HomeBoard.fogLine(p, it, now) }?.let { Text(it, color = pal.text, fontSize = fs(12f), lineHeight = 1.25.em) }
              }
            HomeBlock.SkyBand -> if (then == null) SkyBand(p, now, w, 60f, pal) else SkyBand(then.point, then.at, w, 60f, pal)
            HomeBlock.RainHour -> {
              val storm = HomeBoard.stormTile(p, now)
              if (storm != null) StaysNow(then != null) { StormTileView(storm, HomeBoard.stormRain(p, now), pal, onRain, rainAlert) }
              else HomeBoard.rainTile(p, now)?.let { StaysNow(then != null) { RainTileView(it, w, pal, onRain, rainAlert) } }
            }
            HomeBlock.Season -> HomeBoard.seasonPill(p, now)?.let { StaysNow(then != null) { SeasonPillView(it, pal) } }
            HomeBlock.Hours -> HoursBlock(p, now, w, pal, l.hours, l, onDay)
            HomeBlock.Days ->
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DaysBlock(p, now, w, pal, l.days, l, onDay)
                // The drawn sky starts tomorrow, a day further ([DaysBlock]).
                HomeBoard.heavyNightLine(p, now, l.daysShown + if (l.days == StripStyle.Sky) 1 else 0)?.let { NightRainLine(it, pal) }
              }
            else ->
              if (row.size == 1) extras?.draw?.invoke(block, Modifier.fillMaxWidth())
              else
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  row.forEach { extras?.draw?.invoke(it, Modifier.weight(1f).fillMaxHeight()) }
                }
          }
        }
      }
    }
  }
}

private val NIGHT_MOON by lazy { PathParser().parsePathString("M15.5 3.2a7 7 0 1 0 5.3 9.6 5.6 5.6 0 0 1-5.3-9.6Z").toPath() }

/** The heavy rains of the nights ([HomeBoard.heavyNightLine]) under the days: a moon over three drops, then the [words]. */
@Composable
private fun NightRainLine(words: String, pal: BoardPalette) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    Canvas(Modifier.size(17.dp)) {
      // The drawing of the site, in a box of 19 x 21 that starts at 3, 2.
      val k = size.height / 21f
      scale(k, k, Offset.Zero) {
        translate(-3f, -2f) {
          drawPath(NIGHT_MOON, pal.iconRoles["vl"] ?: pal.text)
          for (x in listOf(6f, 11f, 16f)) drawLine(pal.rainInk(HomeBoard.HEAVY_NIGHT_RATE), Offset(x, 17.5f), Offset(x - 1.4f, 21.5f), 2.4f, StrokeCap.Round)
        }
      }
    }
    Text(words, color = pal.text, fontSize = fs(13f), lineHeight = 1.3.em)
  }
}

/** Opens the page of a day (days since 1970 at the place) on an hour (UTC seconds), or on its own when null. */
internal typealias OpenDay = (day: Long, hourUtc: Long?) -> Unit

/** What a screen reader says a touch on an hour, a day or their title opens. */
internal val LocalOpenWords = staticCompositionLocalOf { R.string.day_open }

/** The hours of a strip as things to touch: each opens its day on it. */
internal fun hourCells(p: PointNow, now: Long, starts: List<Long>, left: (Int) -> Float, width: (Int) -> Float, onDay: OpenDay): StripCells {
  val byHour = p.hours.associate { it.timeUtc to it.copy(weatherCode = HomeBoard.codeSeen(p, now, it)) }
  return StripCells(starts.size, left, width, { Words.hourCell(byHour[starts[it]], starts[it], p.utcOffsetS) }) { onDay(HomeBoard.localDay(starts[it], p.utcOffsetS), starts[it]) }
}

/** The days of a strip ([dates], as `2026-11-28`) as things to touch: each opens on its own hour (now for today, noon for the others). */
internal fun dayCells(p: PointNow, dates: List<String>, cw: Float, onDay: OpenDay): StripCells {
  val keys = dates.map { HomeBoard.dayOf(it) ?: 0L }
  return StripCells.even(dates.size, cw, { i -> p.days.firstOrNull { it.date == dates[i] }.let { Words.dayCell(keys[i], it, it?.lowC, it?.highC) } }) { onDay(keys[it], null) }
}

/** A size in the card's px, as text that ignores the phone's font scale. */
@Composable
internal fun fs(px: Float): TextUnit = with(LocalDensity.current) { px.dp.toSp() }

internal fun bold(c: Color) = SpanStyle(color = c, fontWeight = FontWeight.Bold)

/** The colour of a tone of the gauges: the card's palette keys, the wind's and the rain's blues, the steps of the wind and the violet included. */
internal fun toneColour(pal: BoardPalette, key: String): Color =
  when (key) {
    "vent" -> pal.wind
    "pluie" -> pal.rain
    "violet" -> pal.violet
    else -> pal.windStep(key) ?: pal.tone(key)
  }

// ---------------------------------------------------------------------------------------------------------------- clock

/**
 * The head of the home page (the card's `clockTop`): the time of the place, which ticks at each minute, and the day under it,
 * « Mardi » over « 1er décembre ». [offsetS]: the place's offset from UTC. [at]: the hour the page shows in place of now, in green,
 * with the button that goes back to now ([onNow]).
 */
@Composable
internal fun HomeClock(offsetS: Int, modifier: Modifier = Modifier, at: Long? = null, onNow: () -> Unit = {}) {
  val pal = BoardPalette.current
  val now by
    produceState(System.currentTimeMillis() / 1000) {
      while (true) {
        val ms = System.currentTimeMillis()
        delay(60_000 - ms % 60_000 + 50)
        value = System.currentTimeMillis() / 1000
      }
    }
  val c = HomeBoard.clock(at ?: now, offsetS)
  val sup = fs(14f * 0.62f)
  // « 1er décembre », « December 1 » (the card's `clockTop`).
  val words = HomeBoard.clockDate(c)
  val date = buildAnnotatedString {
    append(words.day)
    if (words.raised.isNotEmpty()) withStyle(SpanStyle(fontSize = sup, baselineShift = BaselineShift(0.5f))) { append(words.raised) }
    append(words.rest)
  }
  Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(
      c.time,
      color = if (at != null) pal.accent else pal.text,
      style = TextStyle(fontSize = fs(40f), fontWeight = FontWeight.Bold, letterSpacing = fs(-1f), lineHeight = 1.em, fontFeatureSettings = "tnum"),
      maxLines = 1,
    )
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
      Text(c.weekday, color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = 1.15.em)
      Text(date, color = pal.t2, fontSize = fs(13f), maxLines = 1, lineHeight = 1.15.em)
    }
    if (at != null) {
      Spacer(Modifier.weight(1f))
      BackToNow(onNow)
    }
  }
}

// ---------------------------------------------------------------------------------------------------------------- now

/**
 * Now: icon, temperature in its colour, the weather (two lines at most) and the feeling; the gauges beside it, 2 × 2. Under
 * 448 dp (a phone) now is a column, icon and temperature over the words, and the gauges smaller (`petites`, `mini` under 308),
 * the card's `homeNow`.
 */
@Composable
private fun NowBlock(p: PointNow, now: Long, w: Float, pal: BoardPalette, gauges: List<HomeBoard.Gauge>, onTemperature: (() -> Unit)?) {
  val m = HomeBoard.now(p, now)
  if (w < 448) {
    val tiny = w < 308
    val col = if (tiny) 90f else (w * 0.32f).roundToInt().coerceIn(100, 128).toFloat()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Column(Modifier.width(col.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.opensAnalysis(onTemperature), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          FamilyIcon(m.kind, (if (tiny) 30 else 34).dp, pal)
          NowTemp(m.temp, if (tiny) 32f else 36f, pal)
        }
        NowWords(m, if (tiny) 0.8f else 0.87f, pal)
      }
      if (gauges.isNotEmpty()) GaugeGrid(gauges, if (tiny) 0.7f else 0.82f, w - col - 8, pal)
    }
  } else {
    val k = (w / 448f).coerceIn(0.8f, 1f)
    Row(Modifier.fillMaxWidth().heightIn(min = (64 * k).roundToInt().dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(Modifier.opensAnalysis(onTemperature), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FamilyIcon(m.kind, (54 * k).roundToInt().dp, pal)
        NowTemp(m.temp, (52 * k).roundToInt().toFloat(), pal)
      }
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) { NowWords(m, k, pal) }
      if (gauges.isNotEmpty()) GaugeGrid(gauges, 1f, 212f, pal)
    }
  }
}

/** A touch opens the « Analyse » view of the place, said as such to a screen reader; nothing to touch when [open] is null. */
@Composable
private fun Modifier.opensAnalysis(open: (() -> Unit)?): Modifier =
  if (open == null) this else clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = stringResource(R.string.analysis_open), onClick = open)

/** « 6° de moins qu’hier » under now ([HomeBoard.yesterdayLine]), as the pill of the site: a touch opens what the temperature opens. */
@Composable
private fun YesterdayPill(words: String, pal: BoardPalette, open: (() -> Unit)?) {
  val shape = RoundedCornerShape(50)
  Text(
    words,
    Modifier.clip(shape).background(pal.text.copy(alpha = 0.1f), shape).opensAnalysis(open).padding(horizontal = 10.dp, vertical = 3.dp),
    color = pal.text,
    fontSize = fs(12f),
    fontWeight = FontWeight.SemiBold,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
  )
}

@Composable
private fun NowTemp(t: Double?, size: Float, pal: BoardPalette) {
  if (t == null) return
  Text(
    Units.deg(t),
    color = pal.temperature(t),
    style = TextStyle(fontSize = fs(size), fontWeight = FontWeight.Bold, letterSpacing = fs(-1f), lineHeight = 1.em),
    maxLines = 1,
  )
}

/** « ressenti 10° » with the figure in the colour of its temperature (the card's `tempSpan`), the rest in [BoardPalette.t2]. */
internal fun feelsColoured(t: Double, pal: BoardPalette): AnnotatedString = coloured(HomeBoard.feelsLike(t), Units.deg(t), pal.temperature(t))

/** [text] with the first [part] of it in [colour]; [text] as it is without it. */
internal fun coloured(text: String, part: String, colour: Color): AnnotatedString = buildAnnotatedString {
  append(text)
  val at = text.indexOf(part)
  if (at >= 0) addStyle(SpanStyle(color = colour), at, at + part.length)
}

@Composable
private fun NowWords(m: HomeBoard.Now, k: Float, pal: BoardPalette) {
  m.label?.let {
    Text(it, color = pal.text, fontSize = fs((15 * minOf(k, 1.1f)).roundToInt().toFloat()), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 1.15.em)
  }
  m.feels?.let { Text(feelsColoured(it, pal), color = pal.t2, fontSize = fs(11f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

// ------------------------------------------------------------------------------------------------------------- gauges

/** The gauges, 2 × 2 in [width] dp; [z] the size of their drawings (1, 0.82 `petites`, 0.7 `mini`). */
@Composable
private fun GaugeGrid(list: List<HomeBoard.Gauge>, z: Float, width: Float, pal: BoardPalette) {
  Column(Modifier.width(width.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    list.chunked(2).forEach { pair ->
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        pair.forEach { GaugeView(it, z, pal, Modifier.weight(1f)) }
        if (pair.size == 1) Box(Modifier.weight(1f))
      }
    }
  }
}

/** A gauge: its drawing, its value in its tone (the unit smaller), its word under it; framed in its tone. */
@Composable
private fun GaugeView(g: HomeBoard.Gauge, z: Float, pal: BoardPalette, modifier: Modifier) {
  val col = toneColour(pal, g.tone)
  val mini = z < 0.75f
  val small = z < 0.9f
  val shape = RoundedCornerShape(12.dp)
  val gap = (if (mini) 3 else if (small) 4 else 5).dp
  val unit = fs(if (mini) 8.5f else 9.5f)
  Row(
    modifier
      .height((if (small) 36 else 38).dp)
      .background(col.copy(alpha = 0.08f), shape)
      .border(1.dp, col.copy(alpha = 0.4f), shape)
      .padding(horizontal = (if (mini) 3 else if (small) 4 else 5).dp, vertical = 3.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(gap),
  ) {
    GaugeArt(g, z, col, pal)
    Column {
      val value = buildAnnotatedString {
        withStyle(SpanStyle(color = col, fontWeight = FontWeight.Bold)) { append(g.value) }
        if (g.unit.isNotEmpty()) withStyle(SpanStyle(color = pal.t3, fontWeight = FontWeight.Medium, fontSize = unit)) { append(g.unit) }
      }
      // A word too long for the gauge (« Extremely poor » in English, on a 360 dp phone) gets smaller rather than cut.
      val size = fs(if (mini) 11f else if (small) 12f else 12.5f)
      BasicText(
        value,
        style = LocalTextStyle.current.merge(TextStyle(fontSize = size, lineHeight = 1.1.em)),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = size * 0.75f, maxFontSize = size, stepSize = 0.25.sp),
      )
      if (g.sub.isNotEmpty()) {
        val word = fs(if (mini) 8.5f else if (small) 9f else 9.5f)
        BasicText(
          g.sub,
          style = LocalTextStyle.current.merge(TextStyle(color = pal.t3, fontSize = word, lineHeight = 1.1.em)),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          autoSize = TextAutoSize.StepBased(minFontSize = word * 0.75f, maxFontSize = word, stepSize = 0.25.sp),
        )
      }
    }
  }
}

@Composable
private fun GaugeArt(g: HomeBoard.Gauge, z: Float, col: Color, pal: BoardPalette) {
  fun sz(n: Int) = (n * z).roundToInt().toFloat()
  val measurer = rememberTextMeasurer()
  // No value at the hour shown: the room of the drawing stays, empty.
  if (g.level.isNaN()) {
    Box(Modifier.width(sz(28).dp))
    return
  }
  when (g.kind) {
    HomeBoard.GaugeKind.Wind -> sz(28).let { s ->
      // Where the wind comes from, for a screen reader, when the words beside the dial leave it to the dial.
      val from = g.deg?.let(HomeBoard::sector)?.takeUnless { g.sub.startsWith(it) }
      Canvas(Modifier.size(s.dp).then(if (from != null) Modifier.semantics { contentDescription = from } else Modifier)) { compass(measurer, pal, s, g.deg, col) }
    }
    HomeBoard.GaugeKind.Pressure -> sz(30).let { s -> Canvas(Modifier.size(s.dp, (s * 0.58f).roundToInt().dp)) { baroDial(pal, s, g.level) } }
    HomeBoard.GaugeKind.Humidity -> sz(24).let { s -> Canvas(Modifier.size(s.dp)) { dropGauge(s, g.level, col) } }
    HomeBoard.GaugeKind.Air -> sz(26).let { s -> Canvas(Modifier.size(s.dp)) { airRing(pal, s, g.level.toInt()) } }
  }
}

/** A number for a path written as SVG, whatever the phone's language. */
private fun n(v: Double): String = String.format(Locale.ROOT, "%.2f", v)

private fun n(v: Float): String = n(v.toDouble())

/** The compass: a ring in the colour of the wind's strength, the arrow going where the wind goes, the north up. */
private fun DrawScope.compass(m: TextMeasurer, pal: BoardPalette, s: Float, deg: Double?, col: Color) {
  val k = density
  val c = Offset(s / 2 * k, s / 2 * k)
  val r = s / 2 - 2
  drawCircle(col.copy(alpha = 0.14f), r * k, c)
  drawCircle(col, r * k, c, style = Stroke(1.8f * k))
  for (a in 0 until 360 step 45) {
    val len = if (a % 90 != 0) 2f else 4f
    rotate(a.toFloat(), c) { drawLine(pal.t3.copy(alpha = 0.9f), Offset(c.x, c.y - r * k), Offset(c.x, c.y + (-r + len) * k), strokeWidth = k) }
  }
  textAt(m, "N", s / 2, s / 2 - r + 10.5f, 7.5f, pal.t3, FontWeight.Bold, align = 0)
  if (deg != null) {
    rotate(((deg + 180) % 360).toFloat(), c) {
      val arrow =
        Path().apply {
          moveTo(c.x, c.y + (-r + 5) * k)
          lineTo(c.x + r * 0.32f * k, c.y + r * 0.55f * k)
          lineTo(c.x, c.y + r * 0.3f * k)
          lineTo(c.x - r * 0.32f * k, c.y + r * 0.55f * k)
          close()
        }
      drawPath(arrow, col)
    }
  }
}

/** The barometer: a half dial from 970 to 1050 hPa in its five bands, and the needle. */
private fun DrawScope.baroDial(pal: BoardPalette, w: Float, hpa: Double) {
  val k = density
  val h = (w * 0.58f).roundToInt()
  val cx = w / 2
  val cy = h - 3f
  val r = w / 2 - 4
  val lo = 970.0
  val hi = 1050.0
  val bounds = listOf(lo) + HomeBoard.BARO_FROM.toList() + hi
  for (i in 0 until bounds.size - 1) {
    val key = HomeBoard.BARO_TONE[i]
    val colour = if (key == "t2") pal.t3.copy(alpha = 0.7f) else toneColour(pal, key)
    val start = 180 + 180 * ((bounds[i] - lo) / (hi - lo)).toFloat()
    val sweep = 180 * ((bounds[i + 1] - bounds[i]) / (hi - lo)).toFloat()
    drawArc(colour, start, sweep, false, Offset((cx - r) * k, (cy - r) * k), Size(2 * r * k, 2 * r * k), style = Stroke(5f * k))
  }
  val a = PI * (1 - (hpa.coerceIn(lo, hi) - lo) / (hi - lo))
  val nx = cx + (r - 7) * cos(a).toFloat()
  val ny = cy - (r - 7) * sin(a).toFloat()
  drawLine(pal.text, Offset(cx * k, cy * k), Offset(nx * k, ny * k), strokeWidth = 2.2f * k, cap = StrokeCap.Round)
  drawCircle(pal.text, 3f * k, Offset(cx * k, cy * k))
}

/** A drop filled to the humidity. */
private fun DrawScope.dropGauge(s: Float, pct: Double, col: Color) {
  val d =
    "M${n(s / 2)} 1 C${n(s / 2)} 1 ${n(s * 0.12f)} ${n(s * 0.46f)} ${n(s * 0.12f)} ${n(s * 0.64f)} A${n(s * 0.38f)} ${n(s * 0.36f)} 0 0 0 ${n(s * 0.88f)} ${n(s * 0.64f)} " +
      "C${n(s * 0.88f)} ${n(s * 0.46f)} ${n(s / 2)} 1 ${n(s / 2)} 1Z"
  val path = PathParser().parsePathString(d).toPath()
  val y = s * (1 - pct.coerceIn(0.0, 100.0) / 100).toFloat()
  scale(density, density, Offset.Zero) {
    drawPath(path, col.copy(alpha = 0.14f))
    drawPath(path, col, style = Stroke(1.5f))
    clipPath(path) { drawRect(col.copy(alpha = 0.85f), Offset(0f, y), Size(s, s)) }
  }
}

/** The ring of the air: the six bands of the European index, the one of now full. */
private fun DrawScope.airRing(pal: BoardPalette, s: Float, i: Int) {
  val k = density
  val r = s / 2 - 3
  for (j in 0 until 6) {
    val col = toneColour(pal, HomeBoard.AQI_TONE[j])
    drawArc(
      if (j == i) col else col.copy(alpha = 0.28f),
      135f + 45f * j + 3f,
      39f,
      false,
      Offset((s / 2 - r) * k, (s / 2 - r) * k),
      Size(2 * r * k, 2 * r * k),
      style = Stroke((if (j == i) 5f else 3.5f) * k, cap = StrokeCap.Round),
    )
  }
  drawCircle(toneColour(pal, HomeBoard.AQI_TONE[i.coerceIn(0, 5)]), r * 0.35f * k, Offset(s / 2 * k, s / 2 * k))
}

// ----------------------------------------------------------------------------------------------------------- the sky

/**
 * The band of the sky (the card's `skyBand`, [h] dp high, border included): the height of the sun over the local day, gold
 * above the horizon and dotted at night, the sun (or the moon below the horizon) at the time it is, sunrise and sunset where
 * the curve crosses the horizon, the length of the day and what it gained on yesterday, the UV now and its highest of the day,
 * and the moon. A narrow band leaves out the highest UV, then the word of the UV and what the day gained; so does one whose curve
 * would pass through them ([SkyCourse]). None without the place's position.
 */
@Composable
private fun SkyBand(p: PointNow, now: Long, w: Float, h: Float, pal: BoardPalette) {
  val day = remember(p, now / 60) { HomeBoard.sunDay(p, now) } ?: return
  val yesterday = remember(p, now / 3600) { HomeBoard.sunDay(p, now, 1) }
  val moon = remember(now / 600) { HomeBoard.moonPhase(now) }
  val right = remember(p, moon.waxing) { moonRight(p, now, moon.waxing) }
  val measurer = rememberTextMeasurer()
  val gw = w - 18 - 70
  val sh = h - 8
  val shape = RoundedCornerShape(12.dp)
  Row(
    Modifier.fillMaxWidth().height(h.dp).background(VigieColors.Ink.copy(alpha = 0.04f), shape).border(1.dp, pal.rule, shape).padding(horizontal = 8.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Canvas(Modifier.width(gw.dp).fillMaxHeight()) { skyCourse(measurer, p, now, day, yesterday, gw, sh, pal) }
    Row(Modifier.width(64.dp).fillMaxHeight()) {
      Box(Modifier.width(1.dp).fillMaxHeight().background(pal.rule))
      Column(
        Modifier.weight(1f).requiredHeight(58.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Canvas(Modifier.size(30.dp)) { moonDisc(pal, 30f, moon, right) }
        val (lit, phase) = HomeBoard.moonWords(moon)
        Text(lit, color = pal.text, fontSize = fs(11f), fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = 1.1.em)
        Text(phase, color = pal.t3, fontSize = fs(10f), maxLines = 1, lineHeight = 1.1.em)
      }
    }
  }
}

private fun DrawScope.skyCourse(m: TextMeasurer, p: PointNow, now: Long, d: HomeBoard.SunDay, y: HomeBoard.SunDay?, gw: Float, sh: Float, pal: BoardPalette) {
  val lat = p.lat ?: return
  val lon = p.lon ?: return
  val k = density
  val off = p.utcOffsetS
  val sky = SkyCourse(lat, lon, d, gw, sh)
  val base = sky.base
  fun x(ts: Long) = sky.x(ts)
  val pts = sky.points.map { Offset(it.x * k, it.y * k) }
  val course = Path().apply { moveTo(pts[0].x, pts[0].y); for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y) }
  val area = Path().apply { addPath(course); lineTo(pts.last().x, base * k); lineTo(pts[0].x, base * k); close() }
  val gold = pal.glowSun
  clipRect(0f, -20f * k, gw * k, base * k) {
    val b = area.getBounds()
    drawPath(area, Brush.verticalGradient(0f to gold.copy(alpha = 0.55f), 1f to gold.copy(alpha = 0.04f), startY = b.top, endY = b.bottom))
    drawPath(course, gold, style = Stroke(2.5f * k))
  }
  clipRect(0f, base * k, gw * k, (base + sh) * k) {
    drawPath(course, pal.glowNight.copy(alpha = 0.8f), style = Stroke(1.6f * k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f * k, 3f * k))))
  }
  drawLine(pal.t4, Offset(0f, base * k), Offset(gw * k, base * k), strokeWidth = k)
  // The hours of the sunrise and of the sunset, beside their points; under the line, at the edge, for the one that has no room there.
  fun wide(text: String, size: Float, weight: FontWeight) = textWidth(m, AnnotatedString(text), size, weight)
  fun riseWords(ts: Long) = "↑ ${HomeBoard.hm(ts, off)}"
  fun setWords(ts: Long) = "↓ ${HomeBoard.hm(ts, off)}"
  val riseUnder = d.rise?.takeIf { sky.sinks(it, rising = true, wide(riseWords(it), 11.5f, FontWeight.Bold)) }
  val setUnder = d.set?.takeIf { sky.sinks(it, rising = false, wide(setWords(it), 11.5f, FontWeight.Bold)) }
  val from = riseUnder?.let { wide(riseWords(it), 10.5f, FontWeight.Bold) + 3 } ?: 0f
  val to = gw - (setUnder?.let { wide(setWords(it), 10.5f, FontWeight.Bold) + 3 } ?: 0f)
  for (hh in listOf(6, 12, 18)) {
    val tx = x(d.start + hh * 3600L)
    drawLine(pal.t4, Offset(tx * k, (base - 3) * k), Offset(tx * k, (base + 3) * k), strokeWidth = k)
    val tick = HomeBoard.sunTick(hh)
    val half = wide(tick, 9.5f, FontWeight.Normal) / 2
    if (tx - half >= from && tx + half <= to) textAt(m, tick, tx, sh - 1, 9.5f, pal.t4, align = 0)
  }
  val nowE = HomeBoard.sunElevation(lat, lon, now)
  val at = Offset(x(now) * k, sky.y(now) * k)
  val sun = pal.iconRoles["vs"] ?: pal.yellow
  if (nowE > -0.833) {
    drawCircle(sun.copy(alpha = 0.22f), 11f * k, at)
    drawCircle(sun, 6.5f * k, at)
  } else {
    drawCircle(pal.iconRoles["vl"] ?: pal.text, 5f * k, at)
    drawCircle(pal.glowNight.copy(alpha = 0.9f), 5f * k, at, style = Stroke(1.5f * k))
  }
  d.rise?.let {
    drawCircle(pal.yellow, 3.2f * k, Offset(x(it) * k, base * k))
    if (riseUnder != null) textAt(m, riseWords(it), 0f, sh - 1, 10.5f, pal.text, FontWeight.Bold, align = -1)
    else textAt(m, riseWords(it), x(it) - SkyCourse.BESIDE, base - 5, 11.5f, pal.text, FontWeight.Bold, align = 1)
  }
  d.set?.let {
    drawCircle(pal.orange, 3.2f * k, Offset(x(it) * k, base * k))
    if (setUnder != null) textAt(m, setWords(it), gw, sh - 1, 10.5f, pal.text, FontWeight.Bold, align = 1)
    else textAt(m, setWords(it), x(it) + SkyCourse.BESIDE, base - 5, 11.5f, pal.text, FontWeight.Bold, align = -1)
  }
  // The line of words at the top, its baseline at 13: the longest the curve leaves alone.
  fun box(left: Float, width: Float) = DayCurve.Box(left, 4f, width, 12f)
  p.uvIndex?.let { uv ->
    val col = toneColour(pal, HomeBoard.uvTone(uv))
    drawRoundRect(col, Offset((gw - 22) * k, k), Size(20f * k, 16f * k), CornerRadius(5f * k))
    textAt(m, HomeBoard.fmt(uv), gw - 12, 13f, 11f, pal.onPill, FontWeight.ExtraBold, align = 0)
    val max = p.days.firstOrNull()?.uvMax
    fun words(word: Boolean, highest: Boolean) = buildAnnotatedString {
      append("UV")
      if (word) {
        append(" ")
        withStyle(SpanStyle(color = col, fontWeight = FontWeight.Bold)) { append(HomeBoard.uvWord(uv)) }
      }
      if (highest && max != null) append(" · max ${HomeBoard.fmt(max)}")
    }
    val uvs = listOfNotNull(words(word = true, highest = true).takeIf { gw >= 270 }, words(word = true, highest = false).takeIf { gw >= 220 }, words(word = false, highest = false))
    textAt(m, sky.longest(uvs) { textWidth(m, it, 10.5f, FontWeight.Normal).let { l -> box(gw - 26 - l, l) } }, gw - 26, 13f, 10.5f, pal.t2, align = 1)
  }
  d.len?.let { len ->
    val gain = HomeBoard.dayGain(d, y)
    fun words(after: String) = buildAnnotatedString {
      withStyle(SpanStyle(color = pal.text, fontWeight = FontWeight.Bold)) { append(HomeBoard.dayLength(len)) }
      append(after)
    }
    val daylight = " ${HomeBoard.ofDaylight()}"
    // The length alone: in English, « of daylight » reaches the noon of a summer's day.
    val lengths = listOfNotNull(words("$daylight · $gain").takeIf { gain.isNotEmpty() && gw >= 200 }, words(daylight), words(""))
    textAt(m, sky.longest(lengths) { box(2f, textWidth(m, it, 11f, FontWeight.Normal)) }, 2f, 13f, 11f, pal.t2, align = -1)
  }
}

/** The disc of the moon, [s] dp, its lit part in the colour of the moon icon, the rest faint; lit on its [right] as seen from the place ([moonRight]). */
private fun DrawScope.moonDisc(pal: BoardPalette, s: Float, mo: HomeBoard.Moon, right: Boolean) {
  val r = s / 2 - 1
  val c = s / 2
  val kk = -mo.cos
  val rx = maxOf(abs(kk) * r, 0.01)
  val d = "M${n(c)} ${n(c - r)} A${n(r)} ${n(r)} 0 0 ${if (right) 1 else 0} ${n(c)} ${n(c + r)} A${n(rx)} ${n(r)} 0 0 ${if ((kk > 0) == right) 0 else 1} ${n(c)} ${n(c - r)}Z"
  scale(density, density, Offset.Zero) {
    drawCircle(pal.t4.copy(alpha = 0.35f), r, Offset(c, c))
    drawPath(PathParser().parsePathString(d).toPath(), pal.iconRoles["vl"] ?: pal.text)
  }
}

// --------------------------------------------------------------------------------------------------------------- tiles

/**
 * The storm tile (the card's `stormTile`): when, how strong at the peak, in place of the rain tile when a storm is forecast now,
 * or within 24 hours when no rain comes within the hour. Orange for a strong one, yellow else. The app's button of the rain
 * alert stays under its words, as on the rain tile it replaces. A title too long for one line (« Storm possible tomorrow from
 * 00:00 to 01:00 » in English, on a 360 dp phone) goes on two and the tile grows, as on the rain tile, rather than losing its hour.
 */
@Composable
private fun StormTileView(t: HomeBoard.StormTile, rain: String?, pal: BoardPalette, onClick: (() -> Unit)?, alert: (@Composable () -> Unit)?) {
  val col = if (t.rank >= 3) pal.orange else pal.yellow
  val shape = RoundedCornerShape(12.dp)
  Row(
    Modifier.fillMaxWidth()
      .heightIn(min = 56.dp)
      .clip(shape)
      .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
      .background(col.copy(alpha = 0.1f), shape)
      .border(1.dp, col.copy(alpha = 0.7f), shape)
      .padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Canvas(Modifier.size(24.dp)) { cardBolt(0f, 0f, 24f, col) }
    Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
      Text(t.head, color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 1.15.em)
      Text(t.sub, color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 1.2.em)
      // The storm takes the place of the rain tile, not of what it says.
      rain?.let { Text(it, color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 1.2.em) }
      alert?.invoke()
    }
  }
}

/**
 * The rain of the next hour: when it comes, how strong, a bar per step and the hours under them; after a dry hour, the next
 * rain of AROME-PI within its six hours, a bar per quarter hour. A title too long for one line (« Pas de pluie dans la
 * demi-heure » in the Antilles, on a phone) goes on two and the tile grows, rather than being cut; a title that fits keeps the
 * tile at 56 dp. The vertical margin belongs to the text alone: the bars and their hours already fill the 56 dp, and a margin
 * around them grew every tile with hours from 56 to 67 dp on a phone.
 */
@Composable
private fun RainTileView(t: HomeBoard.RainTile, w: Float, pal: BoardPalette, onClick: (() -> Unit)?, alert: (@Composable () -> Unit)?) {
  val shape = RoundedCornerShape(12.dp)
  Row(
    Modifier.fillMaxWidth()
      .heightIn(min = 56.dp)
      .clip(shape)
      .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
      .background(pal.rain.copy(alpha = 0.12f), shape)
      .border(1.dp, pal.rain.copy(alpha = 0.45f), shape)
      .padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    CardGlyph("parapluie", 22.dp, pal.rain, 2.2f)
    Column(Modifier.widthIn(max = (w * 0.6f).roundToInt().dp).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
      Text(t.head, color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 1.15.em)
      if (t.sub.isNotEmpty()) {
        Text(t.sub, color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 1.2.em)
      }
      alert?.invoke()
    }
    BoxWithConstraints(Modifier.weight(1f).widthIn(min = 60.dp)) {
      val bw = maxWidth.value
      Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        // More than 14 bars (the quarter hours of six hours), or little room, stand closer, as in the card.
        // Behind them, when the rain announced is likely to start: in the ink of the words, never a colour of rain.
        val band =
          Modifier.drawBehind {
            t.window?.let { (a, b) ->
              val at = Offset(a * size.width, 0f)
              drawRoundRect(pal.t2.copy(alpha = 0.16f), at, Size((b - a) * size.width, size.height), CornerRadius(3.dp.toPx()))
              drawRect(pal.t2, at, Size((b - a) * size.width, 2.dp.toPx()))
            }
          }
        Row(Modifier.fillMaxWidth().height(30.dp).then(band), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(if (t.bars.size > 14 || bw <= 130) 2.dp else 4.dp)) {
          t.bars.forEach { b ->
            Box(Modifier.weight(1f).height(HomeBoard.tileBar(b.r).dp).background(if (b.r > 0) pal.rainOf(b.r) else pal.hollow, RoundedCornerShape(3.dp)))
          }
        }
        // The card's container rule: the middle hour goes under 130 dp, all of them under 80.
        val marks = if (bw <= 80) emptyList() else if (bw <= 130 && t.marks.size == 3) listOf(t.marks[0], t.marks[2]) else t.marks
        if (marks.size > 1) {
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            marks.forEach { Text(it, color = pal.t3, fontSize = fs(10f), fontWeight = FontWeight.Medium, maxLines = 1) }
          }
        }
      }
    }
  }
}

// ------------------------------------------------------------------------------------------------------------- season

/** The strongest line of the season (avalanches, drought, pollen), « +n » for the others. */
@Composable
private fun SeasonPillView(s: HomeBoard.SeasonPill, pal: BoardPalette) {
  val col = pal.tone(s.tone)
  val neutral = s.tone == "neutre"
  val shape = RoundedCornerShape(12.dp)
  Row(
    Modifier.fillMaxWidth()
      .background(if (neutral) Color.Transparent else col.copy(alpha = 0.2f), shape)
      .border(1.5.dp, if (neutral) pal.rule else col.copy(alpha = 0.65f), shape)
      .padding(horizontal = 12.dp, vertical = 7.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    CardGlyph(s.glyph, 18.dp, col, 2.2f)
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
      val detailSize = fs(11f)
      val line = buildAnnotatedString {
        withStyle(bold(pal.text)) { append(s.text) }
        if (s.detail.isNotEmpty()) withStyle(SpanStyle(color = pal.t2, fontWeight = FontWeight.Medium, fontSize = detailSize)) { append(" · ${s.detail}") }
      }
      Text(line, fontSize = fs(13f), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
      if (s.more > 0) {
        Box(
          Modifier.padding(start = 4.dp).heightIn(min = 22.dp).widthIn(min = 26.dp).background((if (neutral) pal.t3 else col).copy(alpha = 0.25f), RoundedCornerShape(11.dp)).padding(horizontal = 6.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text("+${s.more}", color = col, fontSize = fs(13f), fontWeight = FontWeight.Bold)
        }
      }
    }
  }
}

// ------------------------------------------------------------------------------------------------------- the columns

/** What the chevron of a title that opens takes after it (its gap and its 12 px), in dp. */
internal const val TITLE_CHEVRON = 14f

/** The title of a block: its name in capitals on the left, a legend on the right; a small green chevron after it where it [open]s something. */
@Composable
internal fun SectionHeader(left: String, pal: BoardPalette, open: (() -> Unit)? = null, right: @Composable () -> Unit) {
  // Laid out as at the usual size whatever the font scale of the phone, as the letters are: a taller line is cut by the 16 dp.
  CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density)) {
    Row(Modifier.fillMaxWidth().height(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
      val title = @Composable { Text(left.uppercase(Locale.FRENCH), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Bold, letterSpacing = 0.06.em, maxLines = 1) }
      if (open == null) title()
      else
        Row(Modifier.clickable(role = Role.Button, onClickLabel = stringResource(LocalOpenWords.current), onClick = open), verticalAlignment = Alignment.CenterVertically) {
          title()
          Icon(painterResource(R.drawable.ic_chevron), null, tint = pal.accent, modifier = Modifier.offset(y = 2.5.dp).padding(start = (TITLE_CHEVRON - 12).dp).size(12.dp))
        }
      right()
    }
  }
}

/** Writes [text] centred on [cx] (px), its line box of [lineHeight] × the size starting at [top] (the card's px). */
internal fun DrawScope.label(
  m: TextMeasurer,
  text: AnnotatedString,
  cx: Float,
  top: Float,
  sizePx: Float,
  colour: Color,
  weight: FontWeight = FontWeight.Bold,
  lineHeight: Float = 1.17f,
) {
  val style = TextStyle(color = colour, fontSize = sizePx.dp.toSp(), fontWeight = weight)
  val r = m.measure(text, style, softWrap = false, maxLines = 1)
  val y = top * density + (lineHeight * sizePx * density - r.size.height) / 2
  drawText(r, topLeft = Offset(cx - r.size.width / 2f, y))
}

internal fun DrawScope.label(m: TextMeasurer, text: String, cx: Float, top: Float, sizePx: Float, colour: Color, weight: FontWeight = FontWeight.Bold, lineHeight: Float = 1.17f) =
  label(m, AnnotatedString(text), cx, top, sizePx, colour, weight, lineHeight)
