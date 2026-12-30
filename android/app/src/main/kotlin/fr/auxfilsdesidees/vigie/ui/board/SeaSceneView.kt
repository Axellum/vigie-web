package fr.auxfilsdesidees.vigie.ui.board

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import fr.auxfilsdesidees.vigie.ui.CHOSEN_VEIL
import fr.auxfilsdesidees.vigie.ui.Motion
import fr.auxfilsdesidees.vigie.ui.chosenMark
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull

// ---------------------------------------------------------------------------------------------------------------- the scene

/** The drawing of the scene is the sketch's: 720 by 340 (twice a phone's 360 by 170 dp), the horizon at 150. */
private const val SW = 720f
private const val SH = 340f
private const val HOR = 150f

/**
 * Whether a scene may move, as the phone says: [still] with the animations turned off in its settings, [saving] with its battery
 * saver on; each true stands the scene still. Both are followed while the app runs: the setting of the animations is observed
 * (changed from the developer options or otherwise), the battery saver is listened to as it turns on and off, both are read
 * again each time the app comes back to the foreground, and each second while a scene moves ([sceneClock]), should a change
 * not have been told.
 */
internal class MotionGate(private val context: Context) {
  private val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
  var still by mutableStateOf(false)
    private set
  var saving by mutableStateOf(false)
    private set

  /** Reads both again: a setting the app keeps cached until it changes, and the power service. */
  fun refresh() {
    still = Motion.off || SeaScene.lessMotion(Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f))
    saving = power?.isPowerSaveMode == true
  }
}

/** The [MotionGate] of the page, followed while it is shown, read again as the app's lifecycle moves to [state]. */
@Composable
internal fun rememberMotionGate(state: Lifecycle.State): MotionGate {
  val context = LocalContext.current
  val gate = remember(context) { MotionGate(context).apply { refresh() } }
  LaunchedEffect(gate, state) { gate.refresh() }
  DisposableEffect(gate) {
    val observer =
      object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = gate.refresh()
      }
    context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
    val receiver =
      object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = gate.refresh()
      }
    ContextCompat.registerReceiver(context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    gate.refresh()
    onDispose {
      context.contentResolver.unregisterContentObserver(observer)
      context.unregisterReceiver(receiver)
    }
  }
  return gate
}

/**
 * The seconds the scene has moved, a frame starting every [frameMs] ([SeaScene.waitMs]) while [on], for [SeaScene.AWAKE_MS] after [wake] last changed (a
 * touch, another hour); it stops where it is when [on] turns false or that time is up, and goes on from there. While it moves,
 * [check] runs every [SeaScene.CHECK_MS] (the [MotionGate] read again).
 */
@Composable
internal fun sceneClock(on: Boolean, wake: Any, frameMs: Long, check: () -> Unit = {}): () -> Float {
  var t by remember { mutableFloatStateOf(0f) }
  val every by rememberUpdatedState(frameMs)
  val recheck by rememberUpdatedState(check)
  if (on) {
    LaunchedEffect(wake) {
      val start = withFrameNanos { it } - (t * 1e9).toLong()
      withTimeoutOrNull(SeaScene.AWAKE_MS) {
        SeaScene.frames(start, { withFrameNanos { t = (it - start) / 1e9f; it } }, { every }, System::nanoTime, { recheck() })
      }
    }
  }
  return { t }
}

/** The paths the scene draws again at each frame, kept from one frame to the next. */
private class ScenePaths {
  val cloud = Path().apply {
    moveTo(0f, 0f)
    relativeQuadraticTo(28f, -8f, 48f, -7f)
    relativeQuadraticTo(38f, -32f, 70f, -6f)
    relativeQuadraticTo(20f, -5f, 39f, 5f)
    relativeLineTo(54f, 8f)
    close()
  }
  val hills = Path().apply {
    moveTo(0f, HOR - 6); lineTo(120f, HOR - 14); lineTo(190f, HOR - 10); lineTo(260f, HOR - 20); lineTo(330f, HOR - 4)
    lineTo(SW, HOR - 4); lineTo(SW, HOR + 2); lineTo(0f, HOR + 2); close()
  }
  val sand = Path().apply { moveTo(250f, SH); lineTo(SW, 178f); lineTo(SW, SH); close() }
  val sandLow = Path().apply { moveTo(370f, SH); lineTo(SW, 238f); lineTo(SW, SH); close() }
  val dune = Path().apply { moveTo(560f, SH); quadraticTo(600f, 250f, SW, 210f); lineTo(SW, SH); close() }
  val wet = Path()
  val water = Path()
  val crest = Path()
  val foam = Path()
  val grass = Path()
  val grassLight = Path()
  val skyNight = Brush.verticalGradient(listOf(Color(0xFF122D54), Color(0xFF90769A)), 0f, HOR + 4)
  val skyClear = Brush.verticalGradient(listOf(Color(0xFF267FC2), Color(0xFFFFDDA3)), 0f, HOR + 4)
  val skyCloudy = Brush.verticalGradient(listOf(Color(0xFF50738E), Color(0xFFBED3D9)), 0f, HOR + 4)
  val sea = Brush.verticalGradient(listOf(Color(0xFF155581), Color(0xFF40B7B2)), HOR, SH)
}

/**
 * The living scene: the sky of the hour (the card's three skies: night, clear, cloudy), the clouds pushed by the wind, the
 * hills of the horizon, the sand, the water up to where the tide brings it with the swash of each wave, the crests coming at the
 * waves' period and height, the dune and its marram grass bent by the wind, the streaks of the wind, the rain, the night's veil,
 * and on the left the gauge of the tide. [w] in dp. Out of sight, in the background, with the animations turned off in the
 * phone's settings or its battery saver on, it stands still ([SeaScene.runs]); else it moves about 15 frames a second (30
 * under rain, [SeaScene.frameMs]) for 30 s after it was last touched or the hour it shows ([at]) changed
 * ([SeaScene.wakeKey]), and a touch sets it moving again.
 */
@Composable
internal fun SceneView(m: SeaScene.Moment, tide: String?, aria: String, w: Float, at: Long) {
  val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
  var seen by remember { mutableStateOf(false) }
  var touches by remember { mutableIntStateOf(0) }
  val gate = rememberMotionGate(lifecycle)
  val clock = sceneClock(SeaScene.runs(seen, gate.still, lifecycle.isAtLeast(Lifecycle.State.STARTED), gate.saving), SeaScene.wakeKey(at) to touches, SeaScene.frameMs(m.rainMm), gate::refresh)
  val paths = remember { ScenePaths() }
  val measurer = rememberTextMeasurer()
  val h = w * SH / SW
  Canvas(
    Modifier.fillMaxWidth()
      .height(h.dp)
      .clip(RoundedCornerShape(12.dp))
      .onGloballyPositioned { seen = !it.boundsInWindow().isEmpty }
      // A touch on the scene sets it moving again, taken from nothing else (the page still scrolls under the finger).
      .pointerInput(Unit) {
        awaitPointerEventScope {
          while (true) {
            if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) touches++
          }
        }
      }
      .semantics { contentDescription = aria }
  ) {
    val u = size.width / SW
    val phase = clock()
    withTransform({ scale(u, u, Offset.Zero) }) { drawScene(m, phase, paths) }
    tide?.let { word ->
      val gy = { v: Float -> 300f - v * 200f }
      val y0 = gy(1f) - 6
      drawRoundRect(Color(0xFF06203B).copy(alpha = 0.45f), Offset(26 * u, y0 * u), Size(16 * u, (gy(0f) - gy(1f) + 12) * u), CornerRadius(8 * u))
      drawRoundRect(Color(0xFF7FD3FF), Offset(29 * u, gy(m.level) * u), Size(10 * u, (gy(0f) - gy(m.level) + 3) * u), CornerRadius(5 * u))
      val style = TextStyle(fontSize = (26 * u).toSp(), fontWeight = FontWeight.Bold)
      val layout = measurer.measure(word, style)
      val at = Offset(50 * u, gy(m.level) * u - layout.size.height * 0.62f)
      drawText(layout, Color(0xFF06203B), at, drawStyle = Stroke(5 * u))
      // The fill by name: a layout drawn once as a stroke keeps the stroke in its paint otherwise (a smear, seen on the emulator).
      drawText(layout, Color.White, at, drawStyle = Fill)
    }
  }
}

private fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k

/** The frame of the scene at [phase] seconds (the sketch's `scene_vivante.js`, in its 720 by 340 units). */
private fun DrawScope.drawScene(m: SeaScene.Moment, phase: Float, p: ScenePaths) {
  drawRect(if (m.night) p.skyNight else if (m.clear) p.skyClear else p.skyCloudy, Offset.Zero, Size(SW, HOR + 4))
  if (m.clear && !m.night && m.rainMm < 0.1) {
    drawCircle(Color(0xFFFFECAD).copy(alpha = 0.3f), 44f, Offset(590f, 64f))
    drawCircle(Color(0xFFFFF6CE), 26f, Offset(590f, 64f))
  }
  // the clouds, pushed by the wind its way; standing where the way is along the coast or not given
  val toward = m.windWay.toFloat()
  val drift = (m.windKmh / 3.6 * 2.2).toFloat() * toward
  val cloud = Color(0xFFE1EDF8).copy(alpha = if (m.clear) 0.14f else 0.45f)
  for (i in 0 until 6) {
    val x = (((i * 157 - 95 + drift * phase) % 900 + 900) % 900) - 120
    translate(x, 18f + (i * 41) % 70) { drawPath(p.cloud, cloud) }
  }
  drawPath(p.hills, Color(0xFF41647B))
  // the sand, the wet sand the sea has just left, then the water up to the line of the tide
  drawPath(p.sand, Color(0xFFE9C585))
  drawPath(p.sandLow, Color(0xFFB88750))
  val along = 0.18f + 0.5f * m.level
  val wl = Offset(lerp(250f, SW, along), lerp(SH, 178f, along))
  val wet = Offset(wl.x + 70, wl.y - 28)
  p.wet.reset()
  p.wet.moveTo(wl.x - 120, SH); p.wet.lineTo(wl.x, wl.y); p.wet.lineTo(wet.x + 400, wet.y - 160); p.wet.lineTo(wet.x, wet.y); p.wet.lineTo(wet.x - 120, SH); p.wet.close()
  drawPath(p.wet, Color(0xFFC9AB6C).copy(alpha = 0.9f))
  // Without the waves' height or period, a sea without a crest: the water stays at the line of the tide.
  val period = m.periodS
  val hs = m.wavesM?.toFloat() ?: 0f
  val sw = if (m.waves && period != null) SeaScene.swash(phase, period) else 0f
  val run = if (m.waves) (10 + hs * 14) * sw else 0f
  val e = Offset(wl.x + run * 0.93f, wl.y - run * 0.37f)
  p.water.reset()
  p.water.moveTo(0f, HOR); p.water.lineTo(SW, HOR); p.water.lineTo(SW, 172f); p.water.lineTo(e.x + 400, e.y - 160); p.water.lineTo(e.x, e.y)
  p.water.lineTo(e.x - 120, SH); p.water.lineTo(0f, SH); p.water.close()
  drawPath(p.water, p.sea)
  // the dune and its marram grass, bent by the wind
  drawPath(p.dune, Color(0xFFD9B874))
  p.grass.reset(); p.grassLight.reset()
  // The grass sways as hard as the wind blows, to and fro: it says no way.
  val bend = (m.windKmh / 5).toFloat().coerceAtMost(6f)
  for (i in 0 until 26) {
    val x = 600f + (i * 37) % 120
    val y = 330f - (x - 560f) * 0.9f + (i % 5) * 6
    val s = kotlin.math.sin(2 * Math.PI * (phase + i * 0.3) / 1.6).toFloat() * bend
    val path = if (i % 3 != 0) p.grass else p.grassLight
    path.moveTo(x, y); path.relativeQuadraticTo(s, -10f, s * 1.6f - 4f, -20f)
  }
  drawPath(p.grass, Color(0xFFA89755), style = Stroke(2.4f))
  drawPath(p.grassLight, Color(0xFFF3D48C), style = Stroke(2.4f))
  // the waves: crests coming from the open sea to the beach, one a period, thicker and higher with the height
  if (m.waves && period != null) for (i in 0 until 3) {
    val k = SeaScene.crest(phase, period, i)
    val y = lerp(HOR + 10, wl.y + 30, k)
    val x0 = lerp(-40f, wl.x - 330, k)
    val x1 = lerp(500f, wl.x + 40, k)
    val a = (3 + hs * 7) * (0.4f + k)
    p.crest.reset(); p.crest.moveTo(x0, y); p.crest.quadraticTo((x0 + x1) / 2, y - a, x1, y + (x1 - x0) * 0.06f)
    drawPath(p.crest, Color(0xFFF0FFFF).copy(alpha = 0.25f + 0.65f * k), style = Stroke(1.2f + hs * 2.2f * k + k * 2, cap = StrokeCap.Round))
  }
  // the foam at the edge of the water
  p.foam.reset(); p.foam.moveTo(e.x - 120, SH); p.foam.lineTo(e.x, e.y); p.foam.lineTo(e.x + 400, e.y - 160)
  drawPath(p.foam, Color(0xFFF8FFFF).copy(alpha = 0.55f + 0.4f * sw), style = Stroke(3 + hs * 3 * sw, cap = StrokeCap.Round))
  // the wind: streaks its way (from the land: out to sea), more of them and faster as it blows harder; none along the coast or
  // without a way, which the scene cannot draw
  if (m.windKmh >= 1 && m.windWay != 0) {
    val speed = 40 + m.windKmh.toFloat() * 9
    val count = (4 + m.windKmh / 4).roundToInt()
    for (i in 0 until count) {
      val y = 20f + (i * 53) % 230
      val len = 26f + (i * 17) % 34 + if (i % 3 == 0) (m.gustKmh - m.windKmh).toFloat() * 1.2f else 0f
      val x = ((((i * 211) + toward * speed * (phase + i * 0.37f)) % 820 + 820) % 820) - 60
      drawLine(Color.White.copy(alpha = if (i % 3 == 0) 0.6f else 0.38f), Offset(x, y), Offset(x + toward * len, y), 2f, StrokeCap.Round)
    }
  }
  // the rain of the hour
  if (m.rainMm >= 0.1) {
    val rain = Color(0xFFD8ECF5).copy(alpha = 0.75f)
    for (i in 0 until 70) {
      val x = ((i * 97) % 760).toFloat()
      val y = ((i * 61 + phase * 620) % 380) - 20
      drawLine(rain, Offset(x, y), Offset(x - 8, y + 18), 1.8f)
    }
  }
  if (m.night) drawRect(Color(0xFF051D44).copy(alpha = 0.45f), Offset.Zero, Size(SW, SH))
}

/** A run of words, each temperature in its colour (readable on the board's grounds). */
private fun spans(line: List<SeaScene.Span>, pal: BoardPalette) = buildAnnotatedString {
  line.forEach { s ->
    if (s.tempC == null) append(s.text)
    else withStyle(SpanStyle(color = pal.temperature(s.tempC))) { append(s.text) }
  }
}

/**
 * The one line of the air and of the tide under the ribbon ([SeaScene.line]), in the frame of a tile: the sky on the left, the rest on the
 * right, on one line where the page is [wide], else on two; the wind, where no tile says it, on a line of its own under both. Its height holds
 * two lines, so that the tiles under it do not move while the finger slides over the hours. [w]: the width of the page (dp), of which the right
 * takes 55 % at most: it is measured first, and would else leave the sky a letter a line.
 */
@Composable
internal fun SeaLineView(l: SeaScene.Line, w: Float, wide: Boolean, pal: BoardPalette) {
  val style = @Composable { t: AnnotatedString, end: Boolean -> Text(t, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.SemiBold, textAlign = if (end) TextAlign.End else TextAlign.Start, lineHeight = 1.25.em) }
  Column(
    Modifier.fillMaxWidth().border(1.dp, pal.rule, RoundedCornerShape(10.dp)).heightIn(min = 50.dp).padding(horizontal = 10.dp, vertical = 6.dp).semantics(mergeDescendants = true) {},
    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      if (l.kind != null) FamilyIcon(l.kind, 26.dp, pal)
      Text(spans(l.sky, pal), color = pal.text, fontSize = fs(16f), fontWeight = FontWeight.Bold, lineHeight = 1.15.em, modifier = Modifier.weight(1f))
      Column(Modifier.widthIn(max = (w * 0.55f).dp), horizontalAlignment = Alignment.End) {
        if (wide) style(buildAnnotatedString {
          append(spans(l.felt, pal))
          l.tide?.let { append(if (l.felt.isEmpty()) it else " · $it") }
        }, true)
        else {
          if (l.felt.isNotEmpty()) style(spans(l.felt, pal), true)
          l.tide?.let { style(AnnotatedString(it), true) }
        }
      }
    }
    l.wind?.let { style(AnnotatedString(it), false) }
  }
}

// ---------------------------------------------------------------------------------------------------------------- the table

/** The ground of a column of the table: the text at 6 % over the board, as the card's track. */
internal fun cellGround(pal: BoardPalette): Color = pal.text.copy(alpha = 0.06f)

/** The grounds a figure of the table is read on: each of the board's under the column's ground. */
internal fun cellGrounds(pal: BoardPalette): List<Color> = pal.grounds.map { TempScale.over(cellGround(pal), it) }

/** The same for the column of the hour chosen, under its veil of green. */
internal fun chosenGrounds(pal: BoardPalette): List<Color> = cellGrounds(pal).map { TempScale.over(pal.accent.copy(alpha = CHOSEN_VEIL), it) }

/** The colour of a figure of the table on its column ([chosen]: the column of the hour chosen, under its veil). */
internal fun cellInk(pal: BoardPalette, c: SeaScene.Cell, chosen: Boolean): Color {
  val raw =
    when (c.kind) {
      "temp" -> c.v?.let { pal.temperature(it) }
      "rain" -> pal.stripTone(Step.Rain, c.v)
      "wind" -> pal.stripTone(Step.Wind, c.v)
      "gust" -> pal.stripTone(Step.Gust, c.v)
      "waves" -> c.v?.let { v -> SeaScene.waveStep(v).takeIf { it > 0 }?.let { waveTones(pal.theme)[it - 1] } }
      else -> null
    }
  return TempScale.readableOn(raw ?: pal.text, if (chosen) chosenGrounds(pal) else cellGrounds(pal))
}

/** The hour of the column of the hour chosen, in the green of the choice. */
internal fun chosenHour(pal: BoardPalette): Color = TempScale.readableOn(pal.accent, chosenGrounds(pal))

/**
 * The table of the hours around the hour chosen (the card's `marineTable`): a column of the names of the rows, then a column an
 * hour (its hour, its sky unless [sky] is false, its figures, each in the colour of its step), the hour chosen ringed
 * in green; a touch on a column chooses its hour ([onChoose], its index on the ribbon).
 */
@Composable
internal fun HoursTableView(t: SeaScene.Table, pal: BoardPalette, onChoose: (Int) -> Unit, sky: Boolean = true) {
  val rowH = 21.dp
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
    Column(Modifier.padding(top = 5.dp, bottom = 5.dp, end = 7.dp)) {
      Box(Modifier.height(rowH), contentAlignment = Alignment.CenterStart) { Text(SeaScene.tableHead(), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1) }
      if (sky) Box(Modifier.height(28.dp)) {}
      t.rows.forEach { (name, unit) ->
        Box(Modifier.height(rowH), contentAlignment = Alignment.CenterStart) {
          Text(
            buildAnnotatedString {
              append(name)
              append(" ")
              withStyle(SpanStyle(color = pal.t3, fontSize = fs(11f))) { append(unit) }
            },
            color = pal.t2,
            fontSize = fs(13f),
            fontWeight = FontWeight.Medium,
            maxLines = 1,
          )
        }
      }
    }
    t.columns.forEach { c ->
      val chosen = c.index == t.chosen
      val shape = RoundedCornerShape(8.dp)
      Column(
        Modifier.weight(1f)
          .clip(shape)
          .background(cellGround(pal))
          .chosenMark(chosen, shape, rest = Color.Transparent)
          .clickable(role = Role.Button, onClickLabel = c.label) { onChoose(c.index) }
          .semantics { selected = chosen; contentDescription = c.label }
          .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        val ink = if (chosen) chosenHour(pal) else pal.text
        Box(Modifier.height(rowH), contentAlignment = Alignment.Center) { Text(c.hour, color = ink, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1) }
        if (sky) Box(Modifier.height(28.dp).width(28.dp), contentAlignment = Alignment.Center) { if (c.kind != null) FamilyIcon(c.kind, 24.dp, pal) }
        c.cells.forEach { cell ->
          Box(Modifier.height(rowH), contentAlignment = Alignment.Center) {
            if (cell != null) {
              Text(cell.text, color = cellInk(pal, cell, chosen), fontSize = fs(13f), fontWeight = if (chosen) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, textAlign = TextAlign.Center)
            }
          }
        }
      }
    }
  }
}
