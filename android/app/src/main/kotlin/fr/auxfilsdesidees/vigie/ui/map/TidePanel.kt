package fr.auxfilsdesidees.vigie.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.MoonSun
import fr.auxfilsdesidees.vigie.data.TideDay
import fr.auxfilsdesidees.vigie.data.TideForce
import fr.auxfilsdesidees.vigie.data.TidePort
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.data.TideView
import fr.auxfilsdesidees.vigie.ui.CHOSEN_VEIL
import fr.auxfilsdesidees.vigie.ui.Frise
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.chosenEdge
import fr.auxfilsdesidees.vigie.ui.chosenWords
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// The map of the tides around the map itself: the bar at its foot, the page of the menu that explains it, the sheet of a port.

/** The colours of the figures of the tides, as the site's panel (`TidePanel.svelte`), in the theme of the cards. */
private class TideInk(
  val water: Color,
  val line: Color,
  val earth: Color,
  val moon: Color,
  val moonOff: Color,
  val here: Color,
  val range: Color,
  val trip: Color,
  val middling: Color,
  val small: Color,
) {
  companion object {
    private val DARK =
      TideInk(
        water = Color(0xFF2F93D6),
        line = Color(0xFF6CC9FF),
        earth = Color(0xFF5D7A5F),
        moon = Color(0xFFF2EAD3),
        moonOff = Color(0xFF2A3946),
        here = Color(0xFFFF6B5A),
        range = Color(0xFFA874D8),
        trip = Color(0xFF36AB96),
        middling = Color(0xFF4A86AD),
        small = Color(0xFF5A6B78),
      )
    private val LIGHT =
      TideInk(
        water = Color(0xFF4A9ED6),
        line = Color(0xFF0B5FA8),
        earth = Color(0xFF8FB08F),
        moon = Color(0xFFFFE9A8),
        moonOff = Color(0xFF56646F),
        here = Color(0xFFE0402C),
        range = Color(0xFF8B68C4),
        trip = Color(0xFF0D7F70),
        middling = Color(0xFF6FA6CD),
        small = Color(0xFFA9B6BF),
      )
    val now: TideInk
      get() = if (VigieColors.light) LIGHT else DARK
  }
}

internal fun tideViewName(view: TideView): Int =
  when (view) {
    TideView.Now -> R.string.map_tides_view_now
    TideView.When -> R.string.map_tides_view_when
    TideView.Range -> R.string.map_tides_view_range
  }

// --------------------------------------------------------------------------------------------------------- the foot of the map

/**
 * The bar of the tides at the foot of the map: the three questions, the answer in one sentence ([brief]: without it, on a map
 * sideways), the colours, the hour with Play and a slider over two days, and what the tides hold back. [onMore] opens the page that
 * explains them. [folded], only the hour, Play and the slider are left, so that the foot of the map is seen: its handle is touched or
 * pulled, as the one of the sheets ([onFold]). With no sea on the map ([TideFieldModel.State.inland]), one line says it, with the way to
 * the coast ([onCoast]) when there is one to go to.
 */
@Composable
internal fun TideBar(
  tide: TideFieldModel.State,
  model: TideFieldModel,
  lightMap: Boolean,
  brief: Boolean,
  folded: Boolean,
  onFold: (Boolean) -> Unit,
  onMore: () -> Unit,
  onCoast: (Pair<Double, Double>) -> Unit,
  modifier: Modifier,
) {
  val shape = RoundedCornerShape(22.dp)
  if (tide.inland) {
    val coast = tide.coast
    Text(
      buildAnnotatedString {
        append(stringResource(R.string.map_tides_inland))
        if (coast != null) {
          append(" ")
          withStyle(SpanStyle(color = VigieColors.Accent, fontWeight = FontWeight.SemiBold)) { append(stringResource(R.string.map_tides_coast)) }
        }
      },
      color = VigieColors.Text2,
      fontSize = 13.sp,
      lineHeight = 17.sp,
      modifier =
        modifier
          .clip(shape)
          .background(VigieColors.Bar.copy(alpha = 0.97f))
          .border(1.dp, VigieColors.GlassBorder, shape)
          .then(if (coast != null) Modifier.clickable(role = Role.Button) { onCoast(coast) } else Modifier.holdsTouches())
          .heightIn(min = 48.dp)
          .wrapContentHeight()
          .padding(horizontal = 14.dp, vertical = 8.dp),
    )
    return
  }
  Column(
    // Less glass than the other bars: the lines and the labels of the tides would show through the sentence.
    modifier
      .clip(shape)
      .background(VigieColors.Bar.copy(alpha = 0.97f))
      .border(1.dp, VigieColors.GlassBorder, shape)
      .holdsTouches()
      .padding(start = 10.dp, end = 10.dp, bottom = 4.dp)
  ) {
    FoldHandle(folded, onFold)
    val wait = waiting(tide)
    if (folded) {
      if (wait != null) TideNote(stringResource(wait), Modifier.padding(bottom = 8.dp))
      else {
        if (tide.lost) TideNote(stringResource(R.string.map_tides_failed))
        TideTime(tide, model, said = true)
      }
    } else WholeBar(tide, model, lightMap, brief, wait, onMore)
  }
}

/** The bar of the tides unfolded: see [TideBar]. */
@Composable
private fun WholeBar(tide: TideFieldModel.State, model: TideFieldModel, lightMap: Boolean, brief: Boolean, wait: Int?, onMore: () -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    ViewChoice(tide.view, model::setView)
    if (wait != null) TideNote(stringResource(wait))
    else {
      if (!brief) {
        Column(
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.map_tides_more), onClick = onMore)
            .padding(horizontal = 2.dp, vertical = 2.dp)
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tideHour(tide), color = VigieColors.Text3, fontSize = 12.sp, lineHeight = 20.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Icon(painterResource(R.drawable.ic_info), stringResource(R.string.map_tides_more), tint = VigieColors.Text3, modifier = Modifier.size(18.dp))
          }
          Sentence(tide, 13.sp, lines = 2)
        }
      }
      if (tide.lost) TideNote(stringResource(R.string.map_tides_failed))
      TideKey(tide, lightMap)
      TideTime(tide, model, said = brief)
    }
    // Without tides to see, no layer was held back.
    if (tide.alone || tide.restored) Others(tide.restored, model::restoreOthers)
  }
}

/** The handle at the head of the bar: touched, or pulled down to fold and up to unfold. */
@Composable
private fun FoldHandle(folded: Boolean, onFold: (Boolean) -> Unit) {
  var pulled by remember { mutableFloatStateOf(0f) }
  val pull = rememberDraggableState { pulled += it }
  val label = stringResource(if (folded) R.string.map_tides_unfold else R.string.map_tides_fold)
  Box(
    Modifier.fillMaxWidth()
      .height(28.dp)
      .semantics { contentDescription = label }
      .clickable(role = Role.Button) { onFold(!folded) }
      .draggable(
        pull,
        Orientation.Vertical,
        onDragStarted = { pulled = 0f },
        onDragStopped = { if (abs(pulled) > PULL) onFold(pulled > 0) },
      ),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      painterResource(R.drawable.ic_chevron),
      contentDescription = null,
      tint = VigieColors.Text2,
      modifier = Modifier.size(22.dp).rotate(if (folded) -90f else 90f),
    )
  }
}

/** What is said while there is nothing to show; null once there is. */
private fun waiting(tide: TideFieldModel.State): Int? =
  when {
    tide.unavailable -> R.string.map_tides_unavailable
    // The last constants known are too old for this instant.
    tide.meta != null && tide.t > tide.last -> R.string.map_tides_failed
    tide.meta != null && tide.grid != null -> null
    tide.failed -> R.string.map_tides_failed
    else -> R.string.map_tides_loading
  }

/** [size] for words that share a line: they grow with the phone's letters up to [most] times, as far as the line holds them. */
@Composable
internal fun held(size: TextUnit, most: Float): TextUnit = size * minOf(1f, most / LocalDensity.current.fontScale)

/** The three questions, one answered at a time. */
@Composable
private fun ViewChoice(view: TideView, onView: (TideView) -> Unit, modifier: Modifier = Modifier) {
  val label = stringResource(R.string.map_tides_view_label)
  val size = held(14.sp, 1.15f)
  Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(VigieColors.Rule.copy(alpha = 0.22f)).padding(3.dp).selectableGroup().semantics { contentDescription = label },
    horizontalArrangement = Arrangement.spacedBy(3.dp),
  ) {
    TideView.entries.forEach { v ->
      val on = v == view
      Box(
        Modifier.weight(if (v == TideView.Now) 1.15f else 1f)
          .heightIn(min = 38.dp)
          .clip(RoundedCornerShape(8.dp))
          .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else Color.Transparent)
          .border(1.5.dp, if (on) chosenEdge else Color.Transparent, RoundedCornerShape(8.dp))
          .selectable(selected = on, role = Role.RadioButton) { onView(v) },
        contentAlignment = Alignment.Center,
      ) {
        Text(stringResource(tideViewName(v)), color = if (on) chosenWords else VigieColors.Text, fontSize = size, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
      }
    }
  }
}

/** The sentence of the view, its figures and its key words stressed. */
@Composable
private fun Sentence(tide: TideFieldModel.State, size: androidx.compose.ui.unit.TextUnit, modifier: Modifier = Modifier, lines: Int = 1) {
  val words = TideWords.sentence(tide.view, tide.t, tide.inView)
  // The room of its longest words stays, so that the bar keeps still while the time runs.
  var tall by remember(tide.view) { mutableIntStateOf(lines) }
  Text(
    buildAnnotatedString {
      words.split('*').forEachIndexed { i, part -> if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } else append(part) }
    },
    color = VigieColors.Text,
    fontSize = size,
    lineHeight = size * 1.35f,
    minLines = tall,
    onTextLayout = { if (lines > 1 && it.lineCount > tall) tall = it.lineCount },
    modifier = modifier,
  )
}

/** The colours of the view, as they are on the map now shown ([lightMap]: the IGN's plan). */
@Composable
private fun TideKey(tide: TideFieldModel.State, lightMap: Boolean) {
  val palette = TidePalette.of(lightMap)
  val stops = palette.key(tide.view)
  val bar = Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(5.dp))
  Column {
    if (stops != null) {
      Box(bar.background(Brush.horizontalGradient(*stops.map { it.at to Color(it.argb) }.toTypedArray())))
      Spacer(Modifier.height(2.dp))
      Marks(
        if (tide.view == TideView.Now)
          listOf(Mark(0f, stringResource(R.string.map_tides_key_low), -1), Mark(0.5f, stringResource(R.string.map_tides_key_mid), 0), Mark(1f, stringResource(R.string.map_tides_key_high), 1))
        else {
          val now = tide.chosen == null
          val step = if (now) R.string.map_tides_key_in else R.string.map_tides_key_after
          listOf(
            Mark(0f, if (now) stringResource(R.string.map_tides_key_soon) else stringResource(R.string.map_tides_key_soon_at, TideWords.clock(tide.t, TimeZone.getDefault())), -1),
            // Half a tide of the scale's twelve hours and a half.
            Mark(0.5f, stringResource(step, 6), 0),
            Mark(1f, stringResource(step, 12), 1),
          )
        }
      )
    } else {
      val label = stringResource(R.string.map_tides_key_range_label, Units.sea(1.0, 0), Units.sea(12.0, 0))
      Row(bar.semantics { contentDescription = label }) { palette.range.forEach { Box(Modifier.weight(1f).fillMaxHeight().background(Color(it))) } }
      Spacer(Modifier.height(2.dp))
      val steps = TidePalette.RANGE_STEPS_M
      // A number stands under the edge between two steps.
      Box(Modifier.clearAndSetSemantics {}) { Marks(steps.mapIndexed { i, m -> Mark((i + 1f) / palette.range.size, Units.seaFigure(m.toDouble(), 0), 0) } + Mark(1f, Units.seaUnit(), 1)) }
    }
  }
}

/** « 13 h 05 · maintenant », « 09 h · demain »: the hour is what changes while the time runs. */
@Composable
private fun tideHour(tide: TideFieldModel.State) = buildAnnotatedString {
  withStyle(SpanStyle(color = VigieColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)) { append(TideWords.clock(tide.t, TimeZone.getDefault())) }
  append("  ")
  append(tideDay(tide))
}

@Composable
private fun tideDay(tide: TideFieldModel.State): String =
  if (tide.chosen == null) stringResource(R.string.map_tides_is_now) else TideWords.dayOf(tide.t, tide.nowS, TimeZone.getDefault())

/** The hour shown: to play, to drag, and back to now; [said]: written here too, when the sentence and its hour have no room. */
@Composable
private fun TideTime(tide: TideFieldModel.State, model: TideFieldModel, said: Boolean) {
  val clock = TideWords.clock(tide.t, TimeZone.getDefault())
  val day = tideDay(tide)
  Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(
      Modifier.size(40.dp).clip(CircleShape).background(VigieColors.Accent).clickable(role = Role.Button, onClick = model::togglePlay),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        painterResource(if (tide.playing) R.drawable.ic_pause else R.drawable.ic_play),
        stringResource(if (tide.playing) R.string.map_tides_pause else R.string.map_tides_play),
        tint = VigieColors.OnPill,
        modifier = Modifier.size(20.dp),
      )
    }
    Spacer(Modifier.width(10.dp))
    if (said) {
      // As wide as the widest hour and day, so that the slider does not move under the finger.
      Column(Modifier.width(72.dp)) {
        Text(clock, color = VigieColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp, maxLines = 1)
        Text(day, color = VigieColors.Text3, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
    val slider = stringResource(R.string.map_tides_slider)
    val last = tide.stops.lastIndex
    if (last > 0)
      Slider(
        value = tide.stop.toFloat(),
        onValueChange = { model.chooseStop(it.roundToInt()) },
        valueRange = 0f..last.toFloat(),
        steps = last - 1,
        colors =
          SliderDefaults.colors(
            thumbColor = VigieColors.Accent,
            activeTrackColor = VigieColors.Accent.copy(alpha = 0.35f),
            inactiveTrackColor = VigieColors.Rule.copy(alpha = 0.45f),
            // Forty-eight hours: a tick each would be a grain.
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
          ),
        modifier =
          Modifier.weight(1f).height(32.dp).semantics {
            contentDescription = slider
            stateDescription = "$clock, $day"
          },
      )
    else Spacer(Modifier.weight(1f))
    val away = tide.chosen != null
    Box(
      Modifier.padding(start = 4.dp).size(48.dp).clip(CircleShape).alpha(if (away) 1f else 0.3f).clickable(enabled = away, role = Role.Button, onClick = model::chooseNow),
      contentAlignment = Alignment.Center,
    ) {
      Icon(painterResource(R.drawable.ic_clock), stringResource(R.string.map_tides_to_now), tint = if (away) VigieColors.Accent else VigieColors.Text3, modifier = Modifier.size(20.dp))
    }
  }
}

/** What the tides hold back, and the way to have it again. */
@Composable
private fun Others(restored: Boolean, onRestore: (Boolean) -> Unit) {
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { onRestore(!restored) }.padding(horizontal = 2.dp, vertical = 7.dp),
  ) {
    Text(
      buildAnnotatedString {
        append(stringResource(if (restored) R.string.map_tides_restored else R.string.map_tides_back))
        append(" · ")
        withStyle(SpanStyle(color = VigieColors.Accent, fontWeight = FontWeight.SemiBold)) { append(stringResource(if (restored) R.string.map_tides_hold else R.string.map_tides_restore)) }
      },
      color = VigieColors.Text3,
      fontSize = 11.5.sp,
      lineHeight = 14.sp,
    )
  }
}

// ----------------------------------------------------------------------------------------------------------- the page of the menu

/**
 * The page of the tides in the map's menu: the question asked, its sentence and its key with how to read it; the figures of the
 * ports in view; the reason (the Moon and the Sun); two weeks of coefficients, each day of which the map can reach takes it there.
 * The ports, the gauges and the coefficients are those of France: away from its coasts the page keeps the key and the Moon.
 */
@Composable
internal fun TidesPage(tide: TideFieldModel.State, model: TideFieldModel, lightMap: Boolean, centreLon: Double) {
  if (!tide.on) return
  val zone = TimeZone.getDefault()
  Column(Modifier.padding(end = 8.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val wait = waiting(tide)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      ViewChoice(tide.view, model::setView)
      Text(TideWords.day(tide.t, zone).replaceFirstChar(Char::uppercase) + " · " + TideWords.clock(tide.t, zone), color = VigieColors.Text3, fontSize = 12.sp)
      if (wait != null) TideNote(stringResource(wait))
      else {
        if (tide.lost) TideNote(stringResource(R.string.map_tides_failed))
        Sentence(tide, 14.5.sp)
        TideKey(tide, lightMap)
        TideNote(
          stringResource(
            when (tide.view) {
              TideView.Now -> R.string.map_tides_key_now_help
              TideView.When -> R.string.map_tides_key_when_help
              TideView.Range -> R.string.map_tides_key_range_help
            }
          )
        )
      }
    }
    when (tide.view) {
      TideView.Now -> Gaps(tide, zone)
      TideView.When -> Trip(tide, zone)
      TideView.Range -> Ranges(tide)
    }
    if (tide.near.isNotEmpty() && tide.ports == null && tide.portsFailed) TideNote(stringResource(R.string.map_tides_ports_failed))
    Why(tide, centreLon)
    Days(tide, model, zone)
    val resources = LocalResources.current
    TideFieldWords.tail(tide.meta?.model) { id, m -> resources.getString(id, m) }?.let { TideNote(it) }
  }
}

@Composable
private fun TideTitle(text: String) {
  Text(text, color = VigieColors.Text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun TideNote(text: String, modifier: Modifier = Modifier) {
  Text(text, color = VigieColors.Text3, fontSize = 12.sp, lineHeight = 16.sp, modifier = modifier)
}

/** A name, a bar as long as its [share], a value. */
@Composable
private fun BarLine(name: String, share: Float, value: String, colour: Color) {
  Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(name, color = VigieColors.Text2, fontSize = 12.5.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(112.dp))
    Box(Modifier.weight(1f).height(8.dp)) {
      Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0.01f, 1f)).background(colour, RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)))
    }
    Text(value, color = VigieColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = 54.dp))
  }
}

/** What the gauges measure more or less than computed: now only, as they say nothing of the hours to come. */
@Composable
private fun Gaps(tide: TideFieldModel.State, zone: TimeZone) {
  val gaps = if (tide.chosen == null) tide.portsNear?.gaps.orEmpty().sortedByDescending { abs(it.cm) }.take(5) else emptyList()
  if (gaps.isEmpty()) return
  val most = max(30, gaps.maxOf { abs(it.cm) })
  Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
    TideTitle(stringResource(R.string.map_tides_gaps_title, TideWords.clock(gaps.maxOf { it.measuredUtc }, zone)))
    gaps.forEach { BarLine(it.station, abs(it.cm) / most.toFloat(), TideWords.gap(it.cm), if (it.cm < 0) VigieColors.Text3 else TideInk.now.line) }
    TideNote(stringResource(R.string.map_tides_gaps_note))
  }
}

/** One high water followed from port to port, those it has passed filled. */
@Composable
private fun Trip(tide: TideFieldModel.State, zone: TimeZone) {
  val stops = TidePorts.journey(tide.portsNear?.ports.orEmpty(), tide.t)
  if (stops.size < 2) return
  val ink = TideInk.now.trip
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    TideTitle(stringResource(R.string.map_tides_trip_title))
    Column {
      stops.forEachIndexed { i, stop ->
        val passed = stop.timeUtc <= tide.t
        Row(Modifier.fillMaxWidth().height(24.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
          Canvas(Modifier.width(20.dp).fillMaxHeight()) {
            val centre = Offset(8.dp.toPx(), size.height / 2)
            val line = ink.copy(alpha = 0.6f)
            if (i > 0) drawLine(line, Offset(centre.x, 0f), Offset(centre.x, centre.y - 5.dp.toPx()), 2.dp.toPx())
            if (i < stops.lastIndex) drawLine(line, Offset(centre.x, centre.y + 5.dp.toPx()), Offset(centre.x, size.height), 2.dp.toPx())
            if (passed) drawCircle(ink, 5.dp.toPx(), centre)
            drawCircle(ink, 4.dp.toPx(), centre, style = Stroke(2.dp.toPx()))
          }
          Text(stop.name, color = VigieColors.Text2, fontSize = 13.sp, modifier = Modifier.weight(1f))
          Text(TideWords.clock(stop.timeUtc, zone), color = VigieColors.Text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        }
      }
    }
  }
}

/** How far the sea rises at each port on the tide under way, the greatest first. */
@Composable
private fun Ranges(tide: TideFieldModel.State) {
  val ranges =
    tide.portsNear?.ports.orEmpty().mapNotNull { p -> TidePorts.byId(p.id)?.let { port -> TidePorts.now(p.extremes, tide.t)?.let { port.name to it.rangeM } } }.sortedByDescending { it.second }
  if (ranges.isEmpty()) return
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    TideTitle(stringResource(R.string.map_tides_ports_title))
    ranges.forEach { (name, m) -> BarLine(name, (m / TidePalette.RANGE_STEPS_M.last()).toFloat(), TideWords.metres(m), TideInk.now.range) }
  }
}

/** Why the tides are great or small these days: the Moon and the Sun, the coefficient near France, one line of words. */
@Composable
private fun Why(tide: TideFieldModel.State, centreLon: Double) {
  val near = tide.near.isNotEmpty()
  val ink = TideInk.now
  val phase = TideWords.moon(MoonSun.phase(MoonSun.at(tide.t).elongation))
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    TideTitle(stringResource(R.string.map_tides_why_title))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      val dial = stringResource(R.string.map_tides_why_dial, phase)
      TideDial(tide.t, if (near) FRANCE_LON else centreLon, ink, Modifier.width(142.dp).semantics { contentDescription = dial })
      Column(Modifier.weight(1f)) {
        val coefficient = TidePorts.coefficientAt(tide.portsNear?.coefficients.orEmpty(), tide.t)
        if (coefficient != null) {
          Text(coefficient.toString(), color = VigieColors.Text, fontSize = 40.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold)
          Text(stringResource(R.string.map_tides_why_coefficient), color = VigieColors.Text3, fontSize = 12.sp, lineHeight = 15.sp)
          Text(TideWords.force(TidePorts.force(coefficient)), color = VigieColors.Text, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
        } else Text(phase, color = VigieColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        DialMark(ink.here, stringResource(if (near) R.string.map_tides_why_france else R.string.map_tides_why_here))
        DialMark(ink.moon, stringResource(R.string.map_tides_why_moon))
      }
    }
    TideNote(TideWords.why(tide.t, delayed = near))
  }
}

@Composable
private fun DialMark(colour: Color, name: String) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(colour).border(0.7.dp, VigieColors.Text3, CircleShape))
    Text(name, color = VigieColors.Text3, fontSize = 11.5.sp, lineHeight = 15.sp, modifier = Modifier.padding(start = 5.dp))
  }
}

/**
 * The Earth seen from above its North Pole, turning in the two bulges of water the Moon and the Sun pull ([lon]: the place marked on
 * it). The Sun is always on the left; the Moon goes round in a month, and the bulges add up when it is in line with it. The bulges are
 * drawn far larger than they are, and distances are not to scale. The site's `TideDial.svelte`.
 */
@Composable
private fun TideDial(t: Long, lon: Double, ink: TideInk, modifier: Modifier) {
  val surface = VigieColors.Bar.copy(alpha = 1f)
  val orbit = VigieColors.Text3.copy(alpha = 0.6f)
  Canvas(modifier.aspectRatio(DIAL_W / DIAL_H)) {
    val sky = MoonSun.at(t)
    val sun = PI
    val moonAt = sun + sky.elongation * PI / 180
    val c = DIAL_W / 2 + 8
    fun at(r: Double, a: Double) = Offset((c + r * cos(a)).toFloat(), (c - r * sin(a)).toFloat())
    scale(size.width / DIAL_W, pivot = Offset.Zero) {
      translate(top = -14f) {
        val centre = Offset(c, c)
        drawCircle(orbit, 62f, centre, style = Stroke(1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 4f))))
        val moonPull = (MoonSun.MOON_MEAN_KM / sky.moonKm).pow(3)
        // The height the pull gives the water at an angle: two bulges in line with each body.
        fun pull(a: Double) = (3 * cos(a).pow(2) - 1) / 2
        val water = Path()
        for (i in 0 until 72) {
          val a = i / 72.0 * 2 * PI
          val p = at(EARTH + 11 + 9.5 * (moonPull * pull(a - moonAt) + MoonSun.SUN_SHARE * pull(a - sun)), a)
          if (i == 0) water.moveTo(p.x, p.y) else water.lineTo(p.x, p.y)
        }
        water.close()
        drawPath(water, ink.water.copy(alpha = 0.9f))
        drawCircle(ink.earth, EARTH.toFloat(), centre)
        // The night, on the side away from the Sun.
        drawArc(Color.Black.copy(alpha = 0.38f), -90f, 180f, true, Offset(c - EARTH.toFloat(), c - EARTH.toFloat()), Size(2 * EARTH.toFloat(), 2 * EARTH.toFloat()))
        // Noon is the side of the Sun; the Earth turns the way the Moon goes round.
        val here = at(EARTH, sun + ((((t / 3600.0 + lon / 15) % 24) / 24) - 0.5) * 2 * PI)
        drawCircle(ink.here, 4.5f, here)
        drawCircle(surface, 4.5f, here, style = Stroke(1.5f))
        drawCircle(SUN, 10f, Offset(12f, c))
        for (turn in intArrayOf(-26, 0, 26)) {
          val a = turn * PI / 180
          fun ray(r: Float) = Offset((9 + (r + 6) * cos(a)).toFloat(), (c + (r + 6) * sin(a)).toFloat())
          drawLine(SUN, ray(11f), ray(18f), 2.4f, StrokeCap.Round)
        }
        val moon = at(62 + (sky.moonKm - MoonSun.MOON_MEAN_KM) / 25_000 * 9, moonAt)
        drawCircle(ink.moon, 7.5f, moon)
        drawCircle(surface, 7.5f, moon, style = Stroke(2f))
      }
    }
  }
}

/** Two weeks as two lines of a calendar: the Moon, a bar as high as the coefficient, the coefficient, the day. */
@Composable
private fun Days(tide: TideFieldModel.State, model: TideFieldModel, zone: TimeZone) {
  val data = tide.portsNear ?: return
  val days = TidePorts.days(data.coefficients, tide.nowS, zone)
  if (days.none { it.coefficient != null }) return
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    TideTitle(stringResource(R.string.map_tides_days_title))
    days.chunked(7).forEach { week ->
      Row(Modifier.fillMaxWidth()) {
        week.forEach { day -> DayCell(day, tide, zone, Modifier.weight(1f)) { model.chooseInstant(it) } }
      }
    }
    TideNote(stringResource(R.string.map_tides_days_note) + " " + stringResource(R.string.map_tides_coefficient_note))
  }
}

@Composable
private fun DayCell(day: TideDay, tide: TideFieldModel.State, zone: TimeZone, modifier: Modifier, onChoose: (Long) -> Unit) {
  val ink = TideInk.now
  val on = tide.t >= day.fromUtc && tide.t < day.toUtc
  val at = TidePorts.instantOf(day, tide.t, tide.hours, zone)
  val name = TideWords.day(day.fromUtc, zone)
  val moon = TideWords.moon(MoonSun.phase(day.elongation))
  val said = day.coefficient?.let { stringResource(R.string.map_tides_day, name, it, moon) } ?: stringResource(R.string.map_tides_day_none, name, moon)
  Column(
    modifier
      .height(92.dp)
      .clip(RoundedCornerShape(8.dp))
      .background(if (on) VigieColors.Rule.copy(alpha = 0.3f) else Color.Transparent)
      .selectable(selected = on, enabled = at != null, role = Role.Button) { at?.let(onChoose) }
      .padding(vertical = 4.dp)
      .clearAndSetSemantics { contentDescription = said },
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Canvas(Modifier.size(14.dp)) { moonDisc(day.elongation, ink) }
    Spacer(Modifier.weight(1f))
    day.coefficient?.let { c ->
      val colour =
        when (TidePorts.force(c)) {
          TideForce.Great -> ink.line
          TideForce.Small -> ink.small
          else -> ink.middling
        }
      Box(Modifier.width(18.dp).height(max(3f, (c - 20) * 0.28f).dp).background(colour, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
      Text(c.toString(), color = VigieColors.Text, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
    }
    val offset = zone.getOffset(day.fromUtc * 1000) / 1000
    val key = Words.dayKey(day.fromUtc, offset)
    Text("${Words.dayShort(key).removeSuffix(".")}\u00a0${Words.dayOfMonth(key)}", color = VigieColors.Text3, fontSize = 9.5.sp, lineHeight = 12.sp, maxLines = 1)
  }
}

/** The disc of the Moon, lit as it is that day. */
private fun DrawScope.moonDisc(elongation: Double, ink: TideInk) {
  val r = size.minDimension / 2 - 0.7.dp.toPx()
  val c = center
  drawCircle(ink.moonOff, r, c)
  val lit = MoonSun.lit(elongation)
  val whole = Rect(c, r)
  // The lit half, then the ellipse of the other edge, over or under it.
  val path = Path()
  path.arcTo(whole, if (lit.right) -90f else 90f, 180f, true)
  val half = (abs(lit.bulge) * r).toFloat()
  val edge = Rect(c.x - half, c.y - r, c.x + half, c.y + r)
  // Back from one pole to the other by the dark side when more than half is lit, by the lit side when less.
  path.arcTo(edge, if (lit.right) 90f else -90f, if (lit.bulge > 0) 180f else -180f, false)
  path.close()
  drawPath(path, ink.moon)
  drawCircle(VigieColors.Text3, r, c, style = Stroke(0.7.dp.toPx()))
}

// -------------------------------------------------------------------------------------------------------------- the sheet of a port

/** The tide of a port: its state in words, its curve around the instant shown, its next high and low waters. */
@Composable
internal fun TidePortBody(port: TidePort, tide: TideFieldModel.State) {
  val zone = TimeZone.getDefault()
  val extremes = tide.ports?.ports?.firstOrNull { it.id == port.id }?.extremes.orEmpty()
  val t = tide.t
  val now = TidePorts.now(extremes, t)
  if (now == null) {
    TideNote(stringResource(R.string.map_tides_port_none))
    return
  }
  val curve = stringResource(R.string.map_tides_port_curve, TideWords.at(port.name))
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val state = TideWords.state(now, zone).orEmpty().replaceFirstChar(Char::uppercase)
    val moment = TideWords.moment(t, tide.nowS, zone).replaceFirstChar(Char::uppercase)
    Column {
      Text(state, color = VigieColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
      Text(moment, color = VigieColors.Text3, fontSize = 12.5.sp)
    }
    PortCurve(extremes, t, zone, Modifier.fillMaxWidth().height(132.dp).semantics { contentDescription = curve })
    Column {
      Text(stringResource(R.string.map_tides_port_next), color = VigieColors.Text3, fontSize = 12.sp, modifier = Modifier.padding(bottom = 2.dp))
      val coefficients = tide.ports?.coefficients.orEmpty()
      extremes.filter { it.timeUtc > t }.take(4).forEach { e ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
          Box(Modifier.size(9.dp).clip(CircleShape).background(if (e.high) TideInk.now.water else SAND))
          Text(stringResource(if (e.high) R.string.map_tides_port_high else R.string.map_tides_port_low), color = VigieColors.Text2, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp).weight(1f))
          Text(TideWords.moment(e.timeUtc, tide.nowS, zone), color = VigieColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
          Text(TideWords.level(e.heightM), color = VigieColors.Text3, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.width(62.dp))
        }
      }
      now.nextHigh?.takeIf { now.rangeM >= TidePorts.HARDLY_ANY_M }?.let { TidePorts.coefficientOf(coefficients, it.timeUtc) }?.let { c ->
        // Said of which high water: the coefficient changes from one to the next, and the one going on may already be another.
        Text(stringResource(R.string.map_tides_port_coefficient, c, TideWords.force(TidePorts.force(c))), color = VigieColors.Text2, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
      }
    }
    TideNote(stringResource(R.string.map_tides_port_limits))
  }
}

/** The curve of a day and a quarter of tide, the instant shown marked on it, the hours of its high and low waters written. */
@Composable
private fun PortCurve(extremes: List<fr.auxfilsdesidees.vigie.data.TideExtreme>, t: Long, zone: TimeZone, modifier: Modifier) {
  val measurer = rememberTextMeasurer()
  val ink = TideInk.now
  val word = TextStyle(color = VigieColors.Text2, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
  val rule = VigieColors.Rule.copy(alpha = 0.5f)
  val accent = VigieColors.Accent
  val surface = VigieColors.Bar.copy(alpha = 1f)
  Canvas(modifier) {
    // From a little before the instant, but never before the first water known.
    val from = max(extremes.first().timeUtc, t - 5 * 3600)
    val to = min(extremes.last().timeUtc, from + 30 * 3600)
    val seen = extremes.filter { it.timeUtc in from..to }
    // Hardly any tide stays a gentle curve: at least a metre from top to bottom.
    val reach = max(0.5, extremes.maxOf { abs(it.heightM) })
    val text = measurer.measure("0", word).size.height.toFloat()
    val top = text + 6.dp.toPx()
    val bottom = size.height - text - 6.dp.toPx()
    fun x(at: Long) = (at - from).toFloat() / (to - from) * size.width
    fun y(h: Double) = (top + (reach - h) / (2 * reach) * (bottom - top)).toFloat()
    val line = Path()
    var first = true
    var at = from
    while (at <= to) {
      Frise.tideHeight(extremes, at)?.let { h ->
        if (first) line.moveTo(x(at), y(h)) else line.lineTo(x(at), y(h))
        first = false
      }
      at += 600
    }
    val water = Path().apply {
      addPath(line)
      lineTo(size.width, size.height)
      lineTo(0f, size.height)
      close()
    }
    drawPath(water, Brush.verticalGradient(listOf(ink.water.copy(alpha = 0.45f), ink.water.copy(alpha = 0.06f)), top, size.height))
    // The mean level of the sea.
    drawLine(rule, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
    drawPath(line, ink.line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    for (e in seen) {
      val said = measurer.measure(TideWords.clock(e.timeUtc, zone), word)
      val left = (x(e.timeUtc) - said.size.width / 2).coerceIn(0f, size.width - said.size.width)
      drawText(said, topLeft = Offset(left, if (e.high) y(e.heightM) - text - 4.dp.toPx() else y(e.heightM) + 4.dp.toPx()))
    }
    Frise.tideHeight(extremes, t)?.let { h ->
      drawLine(accent.copy(alpha = 0.6f), Offset(x(t), top), Offset(x(t), size.height), 1.5.dp.toPx())
      drawCircle(surface, 7.dp.toPx(), Offset(x(t), y(h)))
      drawCircle(accent, 5.dp.toPx(), Offset(x(t), y(h)))
    }
  }
}

private const val DIAL_W = 190f
private const val DIAL_H = 178f
private const val EARTH = 24.0
private const val FRANCE_LON = 2.0
private val SUN = Color(0xFFFFC94D)
private val SAND = Color(0xFFDFAE5C)
