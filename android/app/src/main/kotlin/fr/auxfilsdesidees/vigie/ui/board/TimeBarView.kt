package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.ui.Motion
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** How long the bar stays on a notch as it runs. */
private const val STEP_MS = 700L

/** The room between two stretches of the bar, and how much wider the one read is than the others. */
private const val GAP = 3f
private const val WIDE = 4f

/**
 * The bar of time at the bottom of the Accueil, the Heures, the sea and a ski area: one bar for the whole page, and the same instant
 * from one page to another. Its button runs through the hours of the stretch read,
 * its ruler goes from now to 14 days in four stretches ([TimeBar.Range]), the one read wide, the others there to be touched; it says
 * the instant shown, how far it is and that it is a forecast, and « Maintenant » comes back. It only moves [moment]: the page
 * follows from what was read, nothing is asked of the server.
 */
@Composable
internal fun TimeBarView(p: PointNow, now: Long, moment: HomeMoment, modifier: Modifier = Modifier, hourly: Boolean = false) {
  val pal = BoardPalette.current
  val notches = remember(p, Math.floorDiv(now, 300L), hourly, moment.last) { TimeBar.notches(p, now, hourly, moment.last) }
  if (notches.size < 2) return
  RunTimeBar(notches, now, moment)
  // Left on an hour to come (a tablet on a wall), it comes back to now.
  LaunchedEffect(moment.chosen) {
    if (moment.chosen == null) return@LaunchedEffect
    delay(HomeMoment.KEPT_MS)
    moment.choose(null)
  }
  val shape = RoundedCornerShape(20.dp)
  BoxWithConstraints(
    modifier.fillMaxWidth().clip(shape).background(VigieColors.Bar.copy(alpha = 1f)).border(1.dp, VigieColors.GlassBorder, shape)
      // The page under the bar is not touched through it.
      .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
      .padding(horizontal = 12.dp, vertical = 8.dp)
  ) {
    val room = maxWidth.value
    // Side by side where the width allows it: a phone on its side has little height to give.
    if (room >= 520) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Head(p, now, moment, pal, room * 0.46f, Modifier.weight(0.9f))
        Ruler(notches, p, now, moment, pal, Modifier.weight(1f))
      }
    } else {
      Column {
        Head(p, now, moment, pal, room, Modifier.fillMaxWidth())
        Ruler(notches, p, now, moment, pal, Modifier.fillMaxWidth())
      }
    }
  }
}

/** Runs the bar while [HomeMoment.playing], a notch at a time to the end of the stretch; at the very end, again from now. */
@Composable
private fun RunTimeBar(notches: List<TimeBar.Notch>, now: Long, moment: HomeMoment) {
  val bar by rememberUpdatedState(notches)
  val clock by rememberUpdatedState(now)
  LaunchedEffect(moment.playing) {
    if (!moment.playing) return@LaunchedEffect
    if (TimeBar.after(bar, moment.at(clock)) == null) {
      moment.runTo(null)
      delay(STEP_MS)
    }
    val end = TimeBar.runEnd(bar, moment.at(clock)) ?: return@LaunchedEffect moment.pause()
    while (true) {
      val next = TimeBar.after(bar, moment.at(clock))
      if (next == null || next.t > end) return@LaunchedEffect moment.pause()
      moment.runTo(next.t)
      delay(STEP_MS)
    }
  }
}

/**
 * The button, the instant in words, and « Maintenant » away from now. [w]: its width in dp; under 316 the words are a little smaller
 * rather than cut (a large text on a narrow phone).
 */
@Composable
private fun Head(p: PointNow, now: Long, moment: HomeMoment, pal: BoardPalette, w: Float, modifier: Modifier) {
  val t = moment.at(now)
  val k = ((w - 176) / 140).coerceIn(0.72f, 1f)
  Row(modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
    val playing = moment.playing
    val label = stringResource(if (playing) R.string.time_pause else R.string.time_play)
    Box(
      Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label) { if (playing) moment.pause() else moment.play() }
        .semantics { contentDescription = label }.padding(2.dp).background(MARK, CircleShape),
      contentAlignment = Alignment.Center,
    ) {
      Icon(painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play), contentDescription = null, tint = INK, modifier = Modifier.size(24.dp))
    }
    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
      Line(TimeBar.title(t, now, p.utcOffsetS), pal.text, 17f * k, FontWeight.Bold)
      Line(if (t == null) TimeBar.read(p, now) else if (moment.ended) TimeBar.ended() else TimeBar.under(t, now), pal.t2, 12f * k, FontWeight.Normal)
    }
    if (t != null) {
      Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClickLabel = stringResource(R.string.time_back)) { moment.choose(null) },
        contentAlignment = Alignment.Center,
      ) {
        Text(
          TimeBar.title(null, now, p.utcOffsetS),
          color = pal.accent,
          fontSize = fs(13.5f),
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          modifier = Modifier.border(1.5.dp, pal.accent, RoundedCornerShape(17.dp)).padding(horizontal = 13.dp, vertical = 8.dp),
        )
      }
    }
  }
}

/** One line of [size]. */
@Composable
private fun Line(text: String, colour: Color, size: Float, weight: FontWeight) =
  Text(text, color = colour, fontSize = fs(size), lineHeight = fs(size * 1.27f), fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** The yellow of the button and of the mark on the ruler, and the dark of the sign on it, in every theme: the light one's yellow is a brown, for texts. */
private val MARK = Color(0xFFFFC94D)
private val INK = Color(0xFF14202E)

/**
 * The ruler: a finger moves the instant along it, a touch on another stretch goes to its first notch. The stretches keep their
 * widths under the finger, and widen once it leaves. Read by the drawing alone, the instant draws the ruler again without laying it out.
 */
@Composable
private fun Ruler(notches: List<TimeBar.Notch>, p: PointNow, now: Long, moment: HomeMoment, pal: BoardPalette, modifier: Modifier) {
  val bar by rememberUpdatedState(notches)
  val clock by rememberUpdatedState(now)
  var held by remember { mutableStateOf<TimeBar.Range?>(null) }
  val at = moment.at(now)
  val wide = held ?: TimeBar.rangeOf(notches, at)
  val weights = TimeBar.Range.entries.map { animateFloatAsState(if (it == wide) WIDE else 1f, if (Motion.off) snap() else tween(220), label = "stretch") }
  val gap = with(LocalDensity.current) { GAP.dp.toPx() }
  val measurer = rememberTextMeasurer()
  val shift = remember(p) { TimeBar.shift(p) }
  val names = remember(notches) { TimeBar.Range.entries.map { r -> TimeBar.name(r, notches, false) to TimeBar.name(r, notches, true) } }
  val label = stringResource(R.string.time_label)
  val said = TimeBar.title(at, now, p.utcOffsetS) + ", " + if (at == null) TimeBar.read(p, now) else TimeBar.under(at, now)
  fun choose(rank: Int) = moment.choose(if (rank <= 0) null else bar[rank.coerceAtMost(bar.lastIndex)].t)
  Canvas(
    modifier.height(44.dp).systemGestureExclusion()
      .clearAndSetSemantics {
        contentDescription = label
        stateDescription = said
        progressBarRangeInfo = ProgressBarRangeInfo(TimeBar.rankOf(notches, at), 0f..notches.lastIndex.toFloat(), steps = maxOf(0, notches.size - 2))
        setProgress { v ->
          choose(v.roundToInt())
          true
        }
      }
      .pointerInput(gap) {
        awaitEachGesture {
          val down = awaitFirstDown()
          down.consume()
          val t0 = moment.at(clock)
          val live = TimeBar.rangeOf(bar, t0)
          held = live
          fun rankAt(x: Float) = TimeBar.rankAt(TimeBar.parts(bar, size.width.toFloat(), gap) { weights[it.ordinal].value }, x)
          val first = rankAt(down.position.x)
          // Another stretch: its first notch, the finger then goes from there.
          choose(if (bar[first].range == live) first else bar.indexOfFirst { it.range == bar[first].range })
          var moved = false
          try {
            while (true) {
              val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
              if (!c.pressed) break
              if (abs(c.position.x - down.position.x) > viewConfiguration.touchSlop) moved = true
              c.consume()
              if (moved) choose(rankAt(c.position.x))
            }
          } finally {
            held = null
          }
        }
      }
  ) {
    val rank = TimeBar.rankOf(notches, moment.at(now))
    val live = TimeBar.rangeOf(notches, moment.at(now))
    val parts = TimeBar.parts(notches, size.width, gap) { weights[it.ordinal].value }
    val mid = 14.dp.toPx()
    val thick = 9.dp.toPx()
    for (part in parts) {
      val on = part.range == live
      val h = if (on) thick else 7.dp.toPx()
      drawRoundRect(if (on) pal.accent else pal.t4.copy(alpha = 0.55f), Offset(part.x0, mid - h / 2), Size(part.x1 - part.x0, h), CornerRadius(h / 2))
      if (on) {
        for (i in part.first..part.last) {
          if (!TimeBar.marked(notches[i], shift)) continue
          val x = part.xOf(i.toFloat())
          if (x - part.x0 > thick && part.x1 - x > thick) drawLine(INK.copy(alpha = 0.55f), Offset(x, mid - h * 0.3f), Offset(x, mid + h * 0.3f), 1.dp.toPx())
        }
      }
      val text = names[part.range.ordinal].let { if (on) it.second else it.first }
      val r = measurer.measure(text, TextStyle(color = if (on) pal.accent else pal.t2, fontSize = 12.dp.toSp(), fontWeight = if (on) FontWeight.Bold else FontWeight.Medium), softWrap = false, maxLines = 1)
      drawText(r, topLeft = Offset((part.x0 + part.x1 - r.size.width) / 2, 26.dp.toPx()))
    }
    val i = rank.toInt()
    val part = parts.firstOrNull { rank <= it.last } ?: parts.last()
    val x = part.xOf(if (i >= notches.lastIndex) part.last.toFloat() else rank).coerceIn(10.dp.toPx(), size.width - 10.dp.toPx())
    drawCircle(VigieColors.Bar.copy(alpha = 1f), 12.dp.toPx(), Offset(x, mid))
    drawCircle(MARK, 9.5.dp.toPx(), Offset(x, mid))
  }
}
