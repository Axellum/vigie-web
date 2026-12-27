package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow

/*
 * The blocks of the Accueil that follow its bar of time ([HomeMoment]). Each reads the instant by itself, so that a step of the bar
 * draws again only what changes: the strips are neither laid out nor drawn again, their column alone moves ([ChosenColumn]).
 */

/** How pale a block stands that does not follow the instant shown: a strip that stops before it, a warning in force now. */
internal const val PALE = 0.45f

/** Now, or the instant of the bar: the icon, the temperature, the words and the gauges ([NowBlock]); a fog measured now goes pale. */
@Composable
internal fun NowAt(p: PointNow, now: Long, w: Float, pal: BoardPalette, place: Place?, moment: HomeMoment?, reading: HomeReading?) {
  val t = if (reading == null) null else moment?.at(now)
  val held = remember { intArrayOf(0) }
  Column(Modifier.holdHeight(held, t != null), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (t == null || reading == null) NowBlock(p, now, w, pal, HomeBoard.gauges(p, now))
    else {
      val then = remember(reading, t) { reading.pointAt(t) }
      NowBlock(then, t, w, pal, remember(reading, t) { reading.gauges(then, t) })
    }
    place?.let { HomeBoard.fogLine(p, it, now) }?.let { Text(it, color = pal.text, fontSize = fs(12f), lineHeight = 1.25.em, modifier = Modifier.alpha(if (t == null) 1f else PALE)) }
  }
}

/** The band of the sky at the instant of the bar: the course of its day, the sun on it, the moon. */
@Composable
internal fun SkyAt(p: PointNow, now: Long, w: Float, pal: BoardPalette, moment: HomeMoment?, reading: HomeReading?) {
  val t = if (reading == null) null else moment?.at(now)
  if (t == null || reading == null) SkyBand(p, now, w, 60f, pal) else SkyBand(remember(reading, t) { reading.pointAt(t) }, t, w, 60f, pal)
}

/** The rain (or the storm) of the hour to come; at the instant of the bar, the rain there and around it, its bar in yellow. */
@Composable
internal fun RainOfMoment(
  p: PointNow,
  now: Long,
  w: Float,
  pal: BoardPalette,
  onRain: (() -> Unit)?,
  rainAlert: (@Composable () -> Unit)?,
  moment: HomeMoment?,
  reading: HomeReading?,
) {
  val t = if (reading == null) null else moment?.at(now)
  val storm = remember(p, now) { HomeBoard.stormTile(p, now) }
  val tile = remember(p, now) { if (storm == null) HomeBoard.rainTile(p, now) else null }
  if (storm == null && tile == null) return
  val held = remember { intArrayOf(0) }
  Column(Modifier.holdHeight(held, t != null)) {
    if (t == null || reading == null) {
      if (storm != null) StormTileView(storm, HomeBoard.stormRain(p, now), pal, onRain, rainAlert)
      else tile?.let { RainTileView(it, w, pal, onRain, rainAlert, if (moment != null && it.bars.firstOrNull()?.let { b -> b.known && b.at <= now } == true) 0 else -1) }
    } else {
      val there = remember(reading, t) { reading.rainTile(t) }
      if (there.storm > 0) StormTileView(HomeBoard.StormTile(there.tile.head, there.tile.sub, there.storm), null, pal, onRain, rainAlert)
      else RainTileView(there.tile, w, pal, onRain, rainAlert, there.chosen)
    }
  }
}

/** The line of the season says today: its outline is dashed at another instant. */
@Composable
internal fun SeasonAt(p: PointNow, now: Long, pal: BoardPalette, moment: HomeMoment?) {
  HomeBoard.seasonPill(p, now)?.let { SeasonPillView(it, pal, still = moment?.at(now) != null) }
}

/** The chance of rain in a column of a strip: a small umbrella, then the per cent, together centred on [cx] (dp). */
internal fun DrawScope.chanceLine(m: TextMeasurer, ink: Ink, cx: Float, top: Float, size: Float, lineHeight: Float) {
  val k = density
  val r = m.measure(ink.text, TextStyle(color = ink.colour, fontSize = size.dp.toSp(), fontWeight = FontWeight.Medium), softWrap = false, maxLines = 1)
  val glyph = size * k
  val left = cx * k - (glyph + 1.5f * k + r.size.width) / 2
  val mid = (top + lineHeight * size / 2) * k
  cardGlyph("parapluie", left + glyph / 2, mid, glyph, ink.colour, 2.6f)
  drawText(r, topLeft = Offset(left + glyph + 1.5f * k, mid - r.size.height / 2f))
}

/** Keeps a block at least as tall as it was [away] from now or before leaving it, so that the page under it stays still as the bar runs. */
internal fun Modifier.holdHeight(held: IntArray, away: Boolean): Modifier = layout { m, c ->
  val p = m.measure(if (away) c.copy(minHeight = held[0].coerceIn(c.minHeight, c.maxHeight)) else c)
  held[0] = if (away) maxOf(held[0], p.height) else p.height
  layout(p.width, p.height) { p.place(0, 0) }
}

/** Cuts the outline of a block into dashes: it keeps its colours and stays as clear, but does not follow the bar of time (a warning in force). */
internal fun Modifier.dashedOver(ground: Color, radius: Dp): Modifier = drawWithContent {
  drawContent()
  val s = 2.5.dp.toPx()
  val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 6.dp.toPx()))
  drawRoundRect(ground, Offset(s / 2, s / 2), Size(size.width - s, size.height - s), CornerRadius(radius.toPx() - s / 2), Stroke(s, pathEffect = dash))
}

/** The outline of what does not follow the bar of time: dashed. */
internal fun Modifier.dashedBorder(width: Dp, colour: Color, radius: Dp): Modifier = drawBehind {
  val s = width.toPx()
  val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
  drawRoundRect(colour, Offset(s / 2, s / 2), Size(size.width - s, size.height - s), CornerRadius(radius.toPx() - s / 2), Stroke(s, pathEffect = dash))
}
