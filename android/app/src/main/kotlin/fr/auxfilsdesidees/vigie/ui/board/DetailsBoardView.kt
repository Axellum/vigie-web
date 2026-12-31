package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.CoverInk
import fr.auxfilsdesidees.vigie.ui.PageSentence
import fr.auxfilsdesidees.vigie.ui.PageWords
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.gapDp
import fr.auxfilsdesidees.vigie.ui.smoothPath
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import fr.auxfilsdesidees.vigie.ui.windArrow

/**
 * The bar of pages of the Home Assistant card (« Accueil | Détails »), its narrow look: a track, the page shown in the green
 * of the hour. [selected] is the index of the page shown. The app's tabs use it too, at the top of every page. [onPicture]: they are laid on
 * a cover, dark whatever the theme.
 */
@Composable
fun BoardPages(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, onPicture: Boolean = false) {
  val pal = if (onPicture) BoardPalette.Dark else BoardPalette.current
  val track = RoundedCornerShape(12.dp)
  Row(
    modifier.fillMaxWidth()
      .background(if (onPicture) CoverInk.Track else VigieColors.Ink.copy(alpha = 0.04f), track)
      .border(1.5.dp, if (onPicture) CoverInk.Edge else pal.rule, track)
      .padding(3.dp),
    horizontalArrangement = Arrangement.spacedBy(3.dp),
  ) {
    labels.forEachIndexed { i, label ->
      val on = i == selected
      Box(
        Modifier.weight(1f)
          .height(36.dp)
          .clip(RoundedCornerShape(9.dp))
          .background(if (on) pal.accent else Color.Transparent)
          .clickable { onSelect(i) }
          .semantics {
            role = Role.Tab
            this.selected = on
          },
        contentAlignment = Alignment.Center,
      ) {
        Text(label, color = if (on) pal.onPill else if (onPicture) Color.White else pal.t3, fontSize = fs(14f), fontWeight = FontWeight.Bold, maxLines = 1)
      }
    }
  }
}

/**
 * The Details page of the Home Assistant card, drawn natively. While nothing comes ([DetailsBoard.calm]), one card with [rainPill], then
 * the 48 hours, the sunshine and the risk around; as soon as rain, hail or a strong gust does, everything: the rain until noon in a few periods, the hour to come by 5
 * minutes, AROME-PI by quarter hour (gusts, the rain of each quarter hour, hail, visibility), the next 48 hours with the sky by
 * level and the lightning of AROME, the hours of sunshine of the days, the chances of the ensembles, and who the values are
 * from. On a wide page (a phone in landscape, [DetailsBoard.wide]) the card's two columns: the hour and the quarter hours on
 * the left, the 48 hours, the sunshine and the chances on the right, under the rain until noon. The logic is `DetailsBoard`'s;
 * the sizes are the card's px in dp, the texts keep their size whatever the phone's font scale (as `HomeBoardView`).
 * Where the place is not calm (sketch of 31/12/2026, chosen by the author): one card, one drawing of the rain close by, the 48 hours and the
 * chances; the periods of the rain and the sunshine of the days open at a touch.
 * [rainAlert]: the app's button of a rain alert (D2, « Me prévenir avant la pluie »), under the rain until noon and the hour by
 * 5 minutes ([rainPill] is the same, small, for the two cards); [gustBells]: the app's bells of the gusts and of the hail (G2), in the
 * block by quarter hour, and on the card of a calm place those of the alerts already set; none in the card. [full]: everything, always,
 * a setting.
 */
@Composable
fun DetailsBoardView(
  p: PointNow,
  now: Long,
  modifier: Modifier = Modifier,
  rainAlert: (@Composable () -> Unit)? = null,
  rainPill: (@Composable () -> Unit)? = null,
  gustBells: GustBells? = null,
  full: Boolean = false,
) {
  val pal = BoardPalette.current
  BoxWithConstraints(modifier.fillMaxWidth()) {
    val w = maxWidth.value
    val wide = DetailsBoard.wide(w)
    Column {
      Column(verticalArrangement = Arrangement.spacedBy(gapDp(14))) {
        val calm = if (full) null else DetailsBoard.calm(p, now)
        val coming = if (full || calm != null) null else DetailsBoard.coming(p, now)
        if (calm != null) CalmCard(calm, pal, rainPill, gustBells)
        else if (coming != null) ComingCard(coming, pal, rainPill)
        else {
          PageSentence(PageWords.nextHours(p, now))
          DetailsBoard.chips(p, now)?.let { ChipsBlock(it, pal) }
        }
        if (wide && calm != null) {
          val half = DetailsBoard.half(w)
          Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.width(half.dp)) { DetailsBoard.hours48(p, now, half)?.let { Hours48Block(it, half, pal) } }
            Column(Modifier.width(half.dp), verticalArrangement = Arrangement.spacedBy(gapDp(14))) { DaysAndRisk(p, now, half, true, pal) }
          }
        } else if (coming != null && wide) {
          val half = DetailsBoard.half(w)
          Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.width(half.dp), verticalArrangement = Arrangement.spacedBy(gapDp(14))) { NearBlocks(p, now, half, pal, gustBells) }
            Column(Modifier.width(half.dp), verticalArrangement = Arrangement.spacedBy(gapDp(14))) {
              DetailsBoard.hours48(p, now, half)?.let { Hours48Block(it, half, pal) }
              DetailsBoard.chances(p, now, half, true)?.let { ChancesBlock(it, pal) }
            }
          }
          MoreRows(p, now, w, pal)
        } else if (coming != null) {
          NearBlocks(p, now, w, pal, gustBells)
          DetailsBoard.hours48(p, now, w)?.let { Hours48Block(it, w, pal) }
          DetailsBoard.chances(p, now, w, false)?.let { ChancesBlock(it, pal) }
          MoreRows(p, now, w, pal)
        } else if (wide) {
          val half = DetailsBoard.half(w)
          Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.width(half.dp), verticalArrangement = Arrangement.spacedBy(gapDp(14))) { HourBlocks(p, now, half, pal, rainAlert, gustBells) }
            Column(Modifier.width(half.dp), verticalArrangement = Arrangement.spacedBy(gapDp(14))) { DayBlocks(p, now, half, true, pal) }
          }
        } else {
          if (calm == null) HourBlocks(p, now, w, pal, rainAlert, gustBells)
          DayBlocks(p, now, w, false, pal)
        }
      }
      Spacer(Modifier.height(8.dp))
      AlertSources(pal, DetailsBoard.providers(p), DetailsBoard.credits(p))
    }
  }
}

/**
 * The card of a calm place: until when no rain is expected, the gusts, the hail and the visibility until then, and the button of the rain alert.
 * Under them, the alerts of the gusts and of the hail that are set, each with its golden bell of the quarter hours, which are away; nothing while none is.
 */
@Composable
private fun CalmCard(c: DetailsBoard.Calm, pal: BoardPalette, pill: (@Composable () -> Unit)?, bells: GustBells?) {
  val shape = RoundedCornerShape(12.dp)
  Column(
    Modifier.fillMaxWidth().background(pal.rain.copy(alpha = 0.1f), shape).border(1.dp, pal.rain.copy(alpha = 0.45f), shape).padding(horizontal = 12.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Text(c.title, color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, lineHeight = 1.2.em)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(c.line, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, lineHeight = 1.3.em, modifier = Modifier.weight(1f))
      pill?.invoke()
    }
    val set =
      listOfNotNull(
        bells?.takeIf { it.gusts }?.let { Triple(DetailsBoard.gustsWord(), DetailsBoard.gustsBellLabel(true), it.onGusts) },
        bells?.takeIf { it.hail }?.let { Triple(DetailsBoard.hailPrefix(false), DetailsBoard.hailBellLabel(true), it.onHail) },
      )
    if (set.isNotEmpty())
      Row(Modifier.height(BELL_LINE.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(DetailsBoard.alertsSet(set.size), color = pal.t3, fontSize = fs(12f), fontWeight = FontWeight.Medium, maxLines = 1)
        set.forEach { (word, label, open) ->
          Text(word, color = pal.t2, fontSize = fs(12f), fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
          BoardBell(true, label, pal, BellTouch, open)
        }
      }
  }
}

/** The card of a place that is not calm ([DetailsBoard.Coming]), the button of the rain alert beside its last line, so that the others have the whole width. */
@Composable
private fun ComingCard(c: DetailsBoard.Coming, pal: BoardPalette, pill: (@Composable () -> Unit)?) {
  val shape = RoundedCornerShape(12.dp)
  val lines = c.lines.map { it to false } + c.warn.map { it to true }
  Column(
    Modifier.fillMaxWidth().background(pal.rain.copy(alpha = 0.1f), shape).border(1.dp, pal.rain.copy(alpha = 0.45f), shape).padding(horizontal = 12.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(3.dp),
  ) {
    Text(Units.unbroken(c.title), color = pal.text, fontSize = fs(16f), fontWeight = FontWeight.Bold, lineHeight = 1.2.em)
    lines.dropLast(1).forEach { (text, warn) -> ComingLine(text, warn, pal) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Box(Modifier.weight(1f)) { lines.lastOrNull()?.let { (text, warn) -> ComingLine(text, warn, pal) } }
      pill?.invoke()
    }
  }
}

@Composable
private fun ComingLine(text: String, warn: Boolean, pal: BoardPalette) {
  Text(text, color = if (warn) pal.orange else pal.t2, fontSize = fs(13f), fontWeight = if (warn) FontWeight.Bold else FontWeight.Medium, lineHeight = 1.3.em)
}

/** The rain close by in one drawing, or the hour and the quarter hours apart where one of them is not given. */
@Composable
private fun NearBlocks(p: PointNow, now: Long, w: Float, pal: BoardPalette, bells: GustBells?) {
  val near = DetailsBoard.near(p, now, w - NEAR_WORDS)
  if (near != null) NearBlock(near, w, pal, bells) else HourBlocks(p, now, w, pal, null, bells)
}

/** Where the bars of the rain close by stand, and how far the gusts go down to make room for their figure (card px). */
private const val NEAR_FOOT = 122f
private const val NEAR_GUSTS = 16f

/** On the right of the bars, the room of « modérée » and « forte »: a heavy rain never goes over them. */
private const val NEAR_WORDS = 48f

/**
 * [DetailsBoard.near]: the bars of the radar on a light ground, those of the forecast after them, a strong and a moderate rain by the same
 * height all along; the gusts over them. Under it, the bells of the gusts and of the hail, what is said of the hail and of the visibility.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NearBlock(n: DetailsBoard.Near, w: Float, pal: BoardPalette, bells: GustBells?) {
  val measurer = rememberTextMeasurer()
  val q = n.quarter
  Bloc(n.title, n.source, pal) {
    Canvas(Modifier.width(w.dp).height(146.dp)) {
      val k = density
      val cw = (w - NEAR_WORDS) / q.n
      n.radarTo?.let { drawRoundRect(pal.text.copy(alpha = 0.05f), Offset(0f, 66 * k), Size(it * k, 58 * k), CornerRadius(4 * k)) }
      DetailsBoard.rainMarks().forEach { (y, word) ->
        val at = y - DetailsBoard.MINUTES_FOOT + NEAR_FOOT
        drawLine(pal.hollow, Offset(0f, at * k), Offset((w - NEAR_WORDS + 2) * k, at * k), strokeWidth = k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * k, 3 * k)))
        textTop(measurer, word, w, at - 7, 10f, pal.t4, align = 1)
      }
      q.gusts?.let { g ->
        val hot = pal.stripTone(Step.Gust, g.peak.v) ?: pal.text
        val pts = g.points.map { Offset(it.x * k, (it.y + NEAR_GUSTS) * k) }
        val curve = smoothPath(pts)
        val foot = (g.base + NEAR_GUSTS) * k
        val area = Path().apply {
          addPath(curve)
          lineTo(pts.last().x, foot)
          lineTo(pts.first().x, foot)
          close()
        }
        drawPath(area, pal.wind.copy(alpha = 0.14f))
        drawPath(curve, pal.wind, style = Stroke(2.5f * k, cap = StrokeCap.Round))
        drawCircle(hot, 4.5f * k, Offset(g.peak.x * k, (g.peak.y + NEAR_GUSTS) * k))
        textTop(measurer, DetailsBoard.gustPeak(g), g.peak.x.coerceIn(60f, maxOf(60f, w - 60)), g.peak.y + NEAR_GUSTS - 21, 12f, hot, FontWeight.Bold)
      }
      n.bars.forEach { b -> bar(if (b.wet) pal.rainOf(b.rate) else pal.hollow, b.left, NEAR_FOOT, b.width, if (b.wet) maxOf(5f, DetailsBoard.minuteBar(b.rate)) else DetailsBoard.minuteBar(0.0), 3f, 1f) }
      n.amounts.forEach { a -> textTop(measurer, a.text, a.x, NEAR_FOOT - DetailsBoard.minuteBar(a.rate) - 15, 11f, pal.rainInk(a.rate), FontWeight.Bold, align = -1) }
      q.marks.forEach { (i, text) -> textTop(measurer, text, (cw * (i + 0.5f)).coerceIn(20f, maxOf(20f, w - 20)), 128f, 11f, pal.t3, FontWeight.Bold) }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      if (bells != null && q.gusts != null)
        Row(Modifier.height(BELL_LINE.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(DetailsBoard.gustsWord(), color = pal.t3, fontSize = fs(12f), fontWeight = FontWeight.Medium, maxLines = 1)
          BoardBell(bells.gusts, DetailsBoard.gustsBellLabel(bells.gusts), pal, BellTouch, bells.onGusts)
        }
      if (bells != null || q.hail != null)
        Row(Modifier.height(BELL_LINE.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(DetailsBoard.hailPrefix(q.hail != null), color = pal.t3, fontSize = fs(12f), fontWeight = FontWeight.Medium, maxLines = 1)
          if (q.hail != null) Text(q.hail, color = if (q.hailSeen) pal.orange else pal.t2, fontSize = fs(12f), fontWeight = FontWeight.Bold, maxLines = 1)
          if (bells != null) BoardBell(bells.hail, DetailsBoard.hailBellLabel(bells.hail), pal, BellTouch, bells.onHail)
        }
      if (q.visibility != null)
        Row(Modifier.height(BELL_LINE.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(DetailsBoard.visibilitySuffix(q.visibility).removePrefix("· "), color = pal.t3, fontSize = fs(12f), fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
  }
}

/** The rain by periods and the sunshine of the days, which open at a touch, one at a time: read now and then, they no longer stand between what comes and the 48 hours. */
@Composable
private fun MoreRows(p: PointNow, now: Long, w: Float, pal: BoardPalette) {
  val chips = DetailsBoard.chips(p, now)
  val sun = DetailsBoard.sunDays(p, now, w)
  val rows = listOfNotNull(chips?.let { DetailsBoard.moreRain() }, sun?.let { DetailsBoard.moreSun() })
  if (rows.isEmpty()) return
  var open by rememberSaveable { mutableStateOf<String?>(null) }
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    rows.forEach { word ->
      val on = open == word
      Row(
        Modifier.weight(1f)
          .heightIn(min = 48.dp)
          .clip(RoundedCornerShape(12.dp))
          .background(pal.text.copy(alpha = 0.07f))
          .clickable(role = Role.Button) { open = if (on) null else word }
          .semantics { stateDescription = DetailsBoard.moreState(on) }
          .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(word, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = pal.accent, modifier = Modifier.size(16.dp).rotate(if (on) -90f else 90f))
      }
    }
  }
  if (open == DetailsBoard.moreRain()) chips?.let { ChipsBlock(it, pal) }
  if (open == DetailsBoard.moreSun()) sun?.let { SunDaysBlock(it, pal) }
}

/** The hour to come and the quarter hours, [w] dp wide (the left column of a wide page), with the app's alert button and bells. */
@Composable
private fun HourBlocks(p: PointNow, now: Long, w: Float, pal: BoardPalette, rainAlert: (@Composable () -> Unit)?, gustBells: GustBells?) {
  DetailsBoard.minutes(p, now)?.let { MinutesBlock(it, w, pal) }
  rainAlert?.invoke()
  DetailsBoard.quarter(p, now, w)?.let { QuarterBlock(it, w, pal, gustBells) }
}

/** The 48 hours, the sunshine of the days and the chances, [w] dp wide (the right column of a [wide] page). */
@Composable
private fun DayBlocks(p: PointNow, now: Long, w: Float, wide: Boolean, pal: BoardPalette) {
  DetailsBoard.hours48(p, now, w)?.let { Hours48Block(it, w, pal) }
  DaysAndRisk(p, now, w, wide, pal)
}

/** The sunshine of the days, then the chances. */
@Composable
private fun DaysAndRisk(p: PointNow, now: Long, w: Float, wide: Boolean, pal: BoardPalette) {
  DetailsBoard.sunDays(p, now, w)?.let { SunDaysBlock(it, pal) }
  DetailsBoard.chances(p, now, w, wide)?.let { ChancesBlock(it, pal) }
}

/** A block of the page: its title in capitals, a legend on the right, then [content]. */
@Composable
internal fun Bloc(title: String, right: String, pal: BoardPalette, content: @Composable () -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    SectionHeader(title, pal) {
      if (right.isNotEmpty()) {
        Text(right, color = pal.t4, fontSize = fs(10f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp))
      }
    }
    content()
  }
}

/**
 * Writes [text] with its left edge ([align] −1), its centre (0) or its right edge (1) at [x] (card px), in a line
 * [lineHeight] × [sizePx] tall whose top is at [top]: the card's HTML labels (`top:` and `line-height`). For an SVG
 * `<text y>`, a baseline, use [textAt]. The two had the same name once, and Kotlin chose the baseline one for nearly every
 * call: the labels of the Détails were drawn a line too high.
 */
internal fun DrawScope.textTop(
  m: TextMeasurer,
  text: String,
  x: Float,
  top: Float,
  sizePx: Float,
  colour: Color,
  weight: FontWeight = FontWeight.Medium,
  align: Int = 0,
  lineHeight: Float = 1.2f,
) {
  val r = m.measure(text, TextStyle(color = colour, fontSize = sizePx.dp.toSp(), fontWeight = weight), softWrap = false, maxLines = 1)
  val k = density
  val left = when (align) { -1 -> x * k; 1 -> x * k - r.size.width; else -> x * k - r.size.width / 2f }
  drawText(r, topLeft = Offset(left, top * k + (lineHeight * sizePx * k - r.size.height) / 2))
}

/** A bar with rounder top corners than bottom ones, standing on [bottom] (card px). */
private fun DrawScope.bar(colour: Color, left: Float, bottom: Float, width: Float, height: Float, top: Float, foot: Float) {
  if (height <= 0f || width <= 0f) return
  val k = density
  val rr =
    RoundRect(
      left * k, (bottom - height) * k, (left + width) * k, bottom * k,
      topLeftCornerRadius = CornerRadius(top * k), topRightCornerRadius = CornerRadius(top * k),
      bottomRightCornerRadius = CornerRadius(foot * k), bottomLeftCornerRadius = CornerRadius(foot * k),
    )
  drawPath(Path().apply { addRoundRect(rr) }, colour)
}

// --------------------------------------------------------------------------------------------------------- the chips

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipsBlock(c: DetailsBoard.Chips, pal: BoardPalette) {
  Bloc(c.title, "", pal) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      c.chips.forEach { chip ->
        val tone = if (chip.wet) pal.rain else pal.green
        val shape = RoundedCornerShape(12.dp)
        Row(
          Modifier.height(28.dp)
            .background(tone.copy(alpha = if (chip.wet) 0.16f else 0.1f), shape)
            .border(1.dp, tone.copy(alpha = if (chip.wet) 0.55f else 0.45f), shape)
            .padding(horizontal = 9.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
          Box(Modifier.size(8.dp).background(tone, CircleShape))
          Text(chip.what, color = pal.text, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1)
          Text("→ ${chip.to}", color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Normal, maxLines = 1)
        }
      }
    }
  }
}

// --------------------------------------------------------------------------------------------------- the hour to come

@Composable
private fun MinutesBlock(m: DetailsBoard.Minutes, w: Float, pal: BoardPalette) {
  val measurer = rememberTextMeasurer()
  Bloc(m.title, m.source, pal) {
    Canvas(Modifier.width(w.dp).height(72.dp)) {
      val k = density
      val bw = w - 52
      val dash = PathEffect.dashPathEffect(floatArrayOf(3 * k, 3 * k))
      DetailsBoard.rainMarks().forEach { (y, word) ->
        drawLine(pal.hollow, Offset(0f, y * k), Offset(bw * k, y * k), strokeWidth = k, pathEffect = dash)
        textTop(measurer, word, bw + 4, y - 7, 10f, pal.t4, align = -1)
      }
      val n = m.bars.size
      val gap = 4f
      val each = (bw - gap * (n - 1)) / n
      m.bars.forEachIndexed { i, b ->
        bar(if (b.r > 0) pal.rainOf(b.r) else pal.hollow, i * (each + gap), DetailsBoard.MINUTES_FOOT, each, DetailsBoard.minuteBar(b.r), 4f, 2f)
      }
      m.labels.forEachIndexed { i, l ->
        if (l.text.isEmpty()) return@forEachIndexed
        val colour = when (l.role) { "accent" -> pal.accent; "first" -> pal.text; else -> pal.t3 }
        textTop(measurer, l.text, i * (each + gap) + each / 2, 56f, 10f, colour, if (l.role == "plain") FontWeight.Medium else FontWeight.Bold)
      }
    }
  }
}

// ------------------------------------------------------------------------------------------------- by quarter hour

/**
 * The bells of the gusts and of the hail of the place shown (sketch G2 of the alerts, chosen by the author on 30/11/2026): gold
 * when the alert is on ([gusts], [hail]); each opens the sheet of the gusts and the hail, its own box ticked first.
 */
class GustBells(val gusts: Boolean, val hail: Boolean, val onGusts: () -> Unit, val onHail: () -> Unit)

private const val NBSP = ' '

/** The height of the app's lines of the bells (G2): the unit of the gusts over the curve, the hail under the runs. */
private const val BELL_LINE = 28f

/**
 * A bell of G2: 40 dp of its line of 28, its touch a box of 48 by 48 dp centred on them (the size asked by the author, as the
 * bells of the Mer tab), over the curve and the runs, which take no touch.
 */
private val BellTouch = Modifier.size(40.dp, BELL_LINE.dp).wrapContentSize(unbounded = true).size(48.dp)

/**
 * AROME-PI by quarter hour. With [bells] (the app, G2): « rafales km/h » and its bell on a line over the curve, and the hail
 * and the visibility on a line under the runs, the hail's bell after its word, instead of the legend of the title.
 */
@Composable
private fun QuarterBlock(q: DetailsBoard.Quarter, w: Float, pal: BoardPalette, bells: GustBells? = null) {
  val measurer = rememberTextMeasurer()
  val shift = if (bells != null) BELL_LINE else 0f
  Bloc(q.title, if (bells != null) "" else q.right, pal) {
    if (bells != null && q.gusts != null) {
      Row(Modifier.width(w.dp).height(BELL_LINE.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        Text(DetailsBoard.gustsUnitLabel(), color = pal.t4, fontSize = fs(10f), fontWeight = FontWeight.Medium, maxLines = 1)
        BoardBell(bells.gusts, DetailsBoard.gustsBellLabel(bells.gusts), pal, BellTouch, bells.onGusts)
      }
    }
    Box {
      Canvas(Modifier.width(w.dp).height((92 + shift).dp)) {
        val k = density
        val cw = w / q.n
        q.gusts?.let { g ->
          val hot = pal.stripTone(Step.Gust, g.peak.v) ?: pal.text
          if (bells == null) {
            if (g.unitOnLeft) textTop(measurer, DetailsBoard.gustsUnitLabel(), 0f, 0f, 10f, pal.t4, align = -1) else textTop(measurer, DetailsBoard.gustsUnitLabel(), w, 0f, 10f, pal.t4, align = 1)
          }
          g.yTop?.let { y ->
            drawLine((pal.stripTone(Step.Gust, WindScale.STEPS.last().toDouble()) ?: pal.orange).copy(alpha = 0.6f), Offset(0f, y * k), Offset(w * k, y * k), strokeWidth = k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * k, 4 * k)))
          }
          val pts = g.points.map { Offset(it.x * k, it.y * k) }
          val curve = smoothPath(pts)
          val area = Path().apply {
            addPath(curve)
            lineTo(pts.last().x, g.base * k)
            lineTo(pts.first().x, g.base * k)
            close()
          }
          // The curve in a layer of its own, so that the ring of the peak is hollow (the card fills it with its background).
          drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, g.base * k), Paint())
          drawPath(area, pal.wind.copy(alpha = 0.14f))
          drawPath(curve, pal.wind, style = Stroke(2.5f * k, cap = StrokeCap.Round))
          drawCircle(Color.Black, 4.5f * k, Offset(g.peak.x * k, g.peak.y * k), blendMode = BlendMode.Clear)
          drawContext.canvas.restore()
          drawCircle(hot, 4.5f * k, Offset(g.peak.x * k, g.peak.y * k), style = Stroke(2.5f * k))
          if (g.peakLeft != null) textTop(measurer, g.peakText, g.peakLeft, g.peakTop, 12f, hot, FontWeight.Bold, align = -1)
          else textTop(measurer, g.peakText, g.peakRight ?: 0f, g.peakTop, 12f, hot, FontWeight.Bold, align = 1)
        }
        q.runs.forEach { r ->
          val left = (r.i0 * cw + 1) * k
          val width = (r.n * cw - 2) * k
          val corner = CornerRadius(5 * k)
          if (r.wet) drawRoundRect(pal.rain, Offset(left, 52 * k), Size(width, 20 * k), corner)
          else drawRoundRect(pal.rule, Offset(left + k / 2, 52 * k + k / 2), Size(width - k, 20 * k - k), corner, style = Stroke(k))
          if (r.text.isNotEmpty()) textTop(measurer, r.text, r.i0 * cw + 1 + (r.n * cw - 2) / 2, 52f, 10f, if (r.wet) pal.onPill else pal.t4, FontWeight.Bold, lineHeight = 2f)
        }
        // The rain of each quarter hour (the card's `.q15`) and the amount of each rain over it (`.qmm`).
        q.bars.forEach { b -> bar(if (b.rate != null) pal.rainOf(b.rate) else pal.hollow, b.left, b.top + b.height, b.width, b.height, 3f, 1f) }
        q.amounts.forEach { a -> textTop(measurer, a.text, a.x, 45f, 10f, pal.rainInk(a.rate), FontWeight.Bold, align = -1) }
        q.marks.forEach { (i, text) ->
          val cx = (cw * (i + 0.5f) - 22).coerceIn(0f, maxOf(0f, w - 44)) + 22
          textTop(measurer, text, cx, 76f + shift, 10f, pal.t3, FontWeight.Bold)
        }
      }
      if (bells != null) {
        Row(Modifier.width(w.dp).height(BELL_LINE.dp).offset(y = 74.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
          Text(DetailsBoard.hailPrefix(q.hail != null), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1)
          if (q.hail != null) Text(q.hail, color = if (q.hailSeen) pal.orange else pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Bold, maxLines = 1)
          BoardBell(bells.hail, DetailsBoard.hailBellLabel(bells.hail), pal, BellTouch, bells.onHail)
          if (q.visibility != null) Text(DetailsBoard.visibilitySuffix(q.visibility), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1)
        }
      }
    }
  }
}

// ------------------------------------------------------------------------------------------------------- 48 hours

@Composable
private fun Hours48Block(h: DetailsBoard.Hours48, w: Float, pal: BoardPalette) {
  val measurer = rememberTextMeasurer()
  Bloc(h.title, h.legend, pal) {
    if (h.sky != null) SkyRows(h, w, pal)
    Canvas(Modifier.width(w.dp).height(122.dp)) {
      val k = density
      val n = h.hours.size
      val cw = w / n
      h.hours.forEachIndexed { i, x ->
        drawRoundRect(pal.glow(x.sun, x.day, 92 * k), Offset((i * cw + 0.5f) * k, 0f), Size(maxOf(1f, cw - 1) * k, 92 * k), CornerRadius(3 * k))
      }
      h.days.forEach { (i, name) ->
        drawLine(pal.hollow, Offset(i * cw * k, 0f), Offset(i * cw * k, 92 * k), strokeWidth = k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * k, 3 * k)))
        textTop(measurer, name, i * cw + 3, 0f, 10f, pal.t2, FontWeight.Bold, align = -1)
      }
      if (h.hasChance) {
        val pts = h.hours.mapIndexedNotNull { i, x -> x.chance?.let { Offset(cw * (i + 0.5f) * k, DetailsBoard.chanceY(it) * k) } }
        if (pts.size >= 2) drawPath(smoothPath(pts), pal.t2.copy(alpha = 0.8f), style = Stroke(1.5f * k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * k, 3 * k))))
        textTop(measurer, DetailsBoard.chanceLabel(), 4f, 30f, 9f, pal.t3, align = -1)
      }
      val bw = minOf(6f, cw * 0.7f)
      h.hours.forEachIndexed { i, x ->
        bar(pal.rainOf(x.mm), cw * (i + 0.5f) - bw / 2, 92f, bw, DetailsBoard.hour48Bar(x.mm), 3f, 1f)
      }
      h.hours.forEachIndexed { i, x ->
        val ink = windInk(pal, x.wind)
        if (i % h.windEvery != 0 || ink == null) return@forEachIndexed
        val cx = ((cw * (i + 0.5f) - 15).coerceIn(0f, maxOf(0f, w - 30)) + 15) * k
        val speed = measurer.measure(ink.text, TextStyle(color = ink.colour, fontSize = 10f.dp.toSp(), fontWeight = FontWeight.Bold), softWrap = false)
        val arrow = if (x.deg != null) 10f * k else 0f
        val left = cx - (arrow + speed.size.width) / 2
        val mid = (94 + 6) * k
        if (x.deg != null) windArrow(left + 4.5f * k, mid, 9f * k, x.deg, ink.arrow)
        drawText(speed, topLeft = Offset(left + arrow, mid - speed.size.height / 2f))
      }
      h.hourLabels.forEach { (i, text) ->
        val cx = (cw * (i + 0.5f) - 15).coerceIn(0f, maxOf(0f, w - 30)) + 15
        textTop(measurer, text, cx, 108f, 10f, if (i == 0) pal.accent else pal.t3, FontWeight.Bold)
      }
    }
  }
}

/**
 * The sky by level over the 48 hours (the card's `.skyl` and `.sk`): its legend, a row per level of clouds (high on top, 9 px
 * high, 11 apart), denser as it is covered; under them a bolt on each hour of lightning of AROME, by level.
 */
@Composable
private fun SkyRows(h: DetailsBoard.Hours48, w: Float, pal: BoardPalette) {
  val sky = h.sky ?: return
  Column {
    Row(Modifier.width(w.dp).padding(top = 2.dp, bottom = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
      Text(DetailsBoard.skyLegend(), color = pal.t3, fontSize = fs(10f), fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
      if (h.bolts != null) Text(DetailsBoard.boltsLegend(), color = pal.yellow, fontSize = fs(10f), fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
    }
    Canvas(Modifier.width(w.dp).height((if (h.bolts != null) 42 else 31).dp)) {
      val k = density
      val cw = w / h.hours.size
      sky.forEachIndexed { r, row ->
        row.forEachIndexed { i, a ->
          drawRoundRect(pal.text.copy(alpha = a), Offset((i * cw + 0.5f) * k, r * 11 * k), Size(maxOf(1f, cw - 1) * k, 9 * k), CornerRadius(2 * k))
        }
      }
      h.bolts?.forEachIndexed { i, rank ->
        if (rank > 0) bolt(i * cw + cw / 2 - 5, 32f, 10f, if (rank >= 3) pal.orange else if (rank == 2) pal.yellow else pal.yellow.copy(alpha = 0.45f))
      }
    }
    Spacer(Modifier.height(4.dp))
  }
}

/** The card's bolt (a box of 24), [s] px wide from ([left], [top]). */
private fun DrawScope.bolt(left: Float, top: Float, s: Float, colour: Color) {
  val k = density * s / 24
  val path = Path().apply {
    fun at(x: Float, y: Float) = Offset(left * density + x * k, top * density + y * k)
    at(13f, 2f).let { moveTo(it.x, it.y) }
    listOf(4f to 14f, 11f to 14f, 10f to 22f, 20f to 9f, 13f to 9f).forEach { (x, y) -> at(x, y).let { lineTo(it.x, it.y) } }
    close()
  }
  drawPath(path, colour)
}

// ----------------------------------------------------------------------------------------------------- the sunshine

/**
 * The hours of sunshine of the days (the card's `.sund`): a column per day, its name (« Auj. » in the green of the hour), then
 * a dot and its hours, golden for a day of sun, half-way, or grey.
 */
@Composable
private fun SunDaysBlock(days: List<DetailsBoard.SunDay>, pal: BoardPalette) {
  val sun = pal.iconRoles["vs"] ?: pal.yellow
  Bloc(DetailsBoard.sunDaysTitle(), "", pal) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
      days.forEach { d ->
        val col = when (d.tone) { 2 -> sun; 1 -> mixSrgb(pal.t3, sun, 0.55f); else -> pal.t3 }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Text(d.name, color = if (d.today) pal.text else pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.size(6.dp).background(col, CircleShape))
            Text(d.text, color = col, fontSize = fs(11f), fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
          }
        }
      }
    }
  }
}

// -------------------------------------------------------------------------------------------------------- chances

@Composable
private fun ChancesBlock(c: DetailsBoard.Chances, pal: BoardPalette) {
  Bloc(c.title, c.source, pal) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
      Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(c.labelWidth.dp))
        c.hours.forEach { Text(it, color = pal.t3, fontSize = fs(10f), fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
      }
      c.rows.forEach { row ->
        val tone = when (row.tone) { "rain" -> pal.rain; "orange" -> pal.orange; "red" -> pal.red; "yellow" -> pal.yellow; else -> pal.t2 }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(row.label, color = tone, fontSize = fs(11f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(c.labelWidth.dp))
          row.values.forEach { v ->
            Box(
              Modifier.weight(1f).height(24.dp).background(if (v != null) tone.copy(alpha = DetailsBoard.chanceAlpha(v)) else Color.Transparent, RoundedCornerShape(6.dp)),
              contentAlignment = Alignment.Center,
            ) {
              if (v != null) Text(HomeBoard.fmt(v), color = if (v >= 55) pal.onPill else pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Bold, maxLines = 1)
            }
          }
        }
      }
      Text(c.area, color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium, lineHeight = 1.3.em, modifier = Modifier.padding(top = 3.dp))
    }
  }
}
