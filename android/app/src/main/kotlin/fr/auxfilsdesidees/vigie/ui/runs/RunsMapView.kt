package fr.auxfilsdesidees.vigie.ui.runs

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.data.Run
import fr.auxfilsdesidees.vigie.data.RunColour
import fr.auxfilsdesidees.vigie.data.RunVerdict
import fr.auxfilsdesidees.vigie.data.RunView
import fr.auxfilsdesidees.vigie.data.RunsAdvice
import fr.auxfilsdesidees.vigie.data.RunsMap
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.scene.MountainOfRuns
import fr.auxfilsdesidees.vigie.ui.scene.Room
import fr.auxfilsdesidees.vigie.ui.scene.SIDE_WIDTH
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import fr.auxfilsdesidees.vigie.ui.scene.ScenePicture
import kotlin.math.hypot
import kotlin.math.min

internal object RunsInk {
  val Gold = Color(0xFFFFD34D)
  val Night = Color(0xFF06142E)

  fun of(c: RunColour): Color =
    when (c) {
      RunColour.Green -> Color(0xFF1F9D55)
      RunColour.Blue -> Color(0xFF2563EB)
      RunColour.Red -> Color(0xFFDC2626)
      RunColour.Black -> Color(0xFF111827)
      RunColour.Unknown -> Color(0xFF64748B)
    }
}

private fun pathOf(lines: List<FloatArray>): Path =
  Path().also { p -> for (line in lines) for (i in line.indices step 2) if (i == 0) p.moveTo(line[0], line[1]) else p.lineTo(line[i], line[i + 1]) }

private fun together(paths: List<Path>): Path = Path().also { all -> paths.forEach(all::addPath) }

/** The runs at an hour, those drawn alike in one line: the whole of them is drawn again in each frame of a move. */
private class RunsInks(paths: Map<Run, Path>, links: List<Pair<RunColour, Path>>, advice: RunsAdvice?, chosen: Run?) {
  class Ink(val colour: RunColour, val path: Path)

  private val stands = paths.keys.filter { it !== chosen }.groupBy { advice?.standsOut(it) ?: RunVerdict.Fair }

  private fun of(paths: Map<Run, Path>, verdicts: List<RunVerdict>): List<Run> = verdicts.flatMap { stands[it].orEmpty() }.filter { it in paths }

  private val firm = of(paths, listOf(RunVerdict.Fair, RunVerdict.Good))
  private val avoided = of(paths, listOf(RunVerdict.Avoid))

  val halo = together(of(paths, listOf(RunVerdict.Good)).map(paths::getValue))
  val firmEdge = together(firm.map(paths::getValue))
  val avoidedEdge = together(avoided.map(paths::getValue))
  val firmInks = firm.groupBy { it.colour }.map { (c, runs) -> Ink(c, together(runs.map(paths::getValue))) }
  val avoidedInks = avoided.groupBy { it.colour }.map { (c, runs) -> Ink(c, together(runs.map(paths::getValue))) }
  val linkEdge = together(links.map { it.second })
  val linkInks = links.groupBy { it.first }.map { (c, all) -> Ink(c, together(all.map { it.second })) }
}

/**
 * The mountain at the top of its page with its runs on it, [high] dp high with its [room]: a touch on a run shows its side of the mountain closer, where a finger
 * moves it and two make it larger. [ask] null: the hour is not known yet.
 */
@Composable
internal fun RunsMapView(
  place: MountainOfRuns,
  map: RunsMap,
  state: RunsState,
  framing: RunsFraming,
  ask: SceneAsk?,
  aria: String,
  advice: RunsAdvice?,
  high: Float,
  room: Room,
  shown: Boolean,
  onTaken: (Run, List<Run>) -> Unit,
  onFailed: () -> Unit,
) {
  val context = LocalContext.current.applicationContext
  val density = LocalDensity.current.density
  val sides = remember(place) { SidePictures(context, place) }
  val side = state.side
  val wanted = side ?: state.pressed

  // The side on show is painted for a new hour before the whole mountain behind it, and both change together: the eye is on it.
  var painted by remember(place) { mutableStateOf(ask) }
  var come by remember(place) { mutableStateOf<Triple<RunView, SceneAsk, ImageBitmap>?>(null) }
  LaunchedEffect(wanted, ask, shown) {
    if (ask == null) return@LaunchedEffect
    if (wanted != null && shown) {
      val picture = sides[wanted.id, ask] ?: sides.paint(wanted.id, ask, framing.s0 * min(density, MAX_RATIO).toDouble())
      come = picture?.let { Triple(wanted, ask, it) }
    }
    painted = ask
  }
  DisposableEffect(sides, side == null, shown) {
    if (side == null || !shown) sides.letGo()
    onDispose { sides.letGo() }
  }
  // The side just left stays under the one that comes, until it is all there.
  var under by remember(place) { mutableStateOf<Pair<RunView, ImageBitmap>?>(null) }
  var over by remember(place) { mutableStateOf<Pair<RunView, ImageBitmap>?>(null) }
  val fade = remember(place) { Animatable(1f) }
  LaunchedEffect(come, side) {
    val (of, _, picture) = come ?: return@LaunchedEffect
    if (side != null && of != side) return@LaunchedEffect
    val last = over
    if (last?.first == of) {
      over = of to picture
      return@LaunchedEffect
    }
    under = last.takeIf { state.closer > 0f }
    fade.snapTo(0f)
    over = of to picture
    fade.animateTo(1f, tween(FADE_MS))
    under = null
  }

  val paths = remember(map) { map.runs.associateWith { pathOf(it.lines) } }
  val links = remember(map) { map.links.map { it.colour to pathOf(it.lines) } }
  val inks = remember(paths, advice, state.run) { RunsInks(paths, links, advice, state.run) }

  val measurer = rememberTextMeasurer(cacheSize = 64)
  val small = TextStyle(fontSize = fs(12f), fontWeight = FontWeight.SemiBold, color = Color.White)
  val large = TextStyle(fontSize = fs(14f), fontWeight = FontWeight.Bold, color = Color.White)
  val still = state.cam.takeIf { !state.moving && state.side != null }
  val labels =
    remember(still, state.run, framing, small) {
      if (still == null) emptyList()
      else
        framing.labels(map.runs, state.run, state.run?.let { nameWidth(measurer, large, it, density) } ?: 0f, still, measurer.measure("Ag", small).size.height / density) {
          measurer.measure(it.name, small, maxLines = 1).size.width / density
        }
    }
  val named by rememberUpdatedState(labels)
  val frame by rememberUpdatedState(framing)
  val taken by rememberUpdatedState(onTaken)

  val base = (framing.right - framing.left) * framing.s0
  Box(
    Modifier.width(framing.w.dp).height(high.dp).clipToBounds().pointerInput(map, state) {
      fun dp(o: Offset) = Offset(o.x / density, o.y / density)
      awaitEachGesture {
        val start = dp(awaitFirstDown(requireUnconsumed = false).position)
        val close = state.side != null
        if (!close) state.pressed = frame.near(map.runs, frame.rest, start.x, start.y).firstOrNull()?.let { map.view(it.first.view) }
        var moved = false
        while (true) {
          val event = awaitPointerEvent()
          if (!close && event.changes.any { it.isConsumed }) {
            // The page took the finger to scroll.
            state.pressed = null
            return@awaitEachGesture
          }
          val fingers = event.changes.filter { it.pressed }
          if (fingers.isEmpty()) break
          val at = dp(fingers.first().position)
          if (fingers.size > 1 || hypot(at.x - start.x, at.y - start.y) > SLOP) moved = true
          if (!close) continue
          // Closer, the picture has the finger, not the page under it.
          if (moved && !state.moving) {
            val pan = dp(event.calculatePan())
            val around = dp(event.calculateCentroid())
            if (around.x.isFinite()) state.drag(frame, map, pan.x, pan.y, event.calculateZoom(), around.x, around.y)
          }
          event.changes.forEach { if (it.positionChanged()) it.consume() }
        }
        val cam = state.cam ?: frame.rest
        if (!moved) {
          val label = named.firstOrNull { start.x in it.x - 4..it.x + it.w + 4 && start.y in it.y - 15..it.y + 15 }
          val near = frame.near(map.runs, cam, start.x, start.y)
          if (label != null && !state.moving) taken(label.run, emptyList())
          else if (near.isNotEmpty()) taken(near[0].first, near.drop(1).filter { it.second < near[0].second + RunsFraming.DOUBT }.take(2).map { it.first })
          else state.pressed = null
        } else {
          state.pressed = null
          if (close && cam.s < frame.s0 * 1.35f) state.back(frame)
        }
      }
    }
  ) {
    Box(
      Modifier.wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(base.dp).graphicsLayer {
        val cam = state.cam ?: framing.rest
        transformOrigin = TransformOrigin(0f, 0f)
        scaleX = cam.s / framing.s0
        scaleY = scaleX
        translationX = cam.x(framing.left) * density
        translationY = cam.y(room.top.toFloat()) * density
      }
    ) {
      ScenePicture(place, painted, aria, base, high, BoardPalette.current, RectangleShape, onFailed, room)
    }
    Canvas(Modifier.matchParentSize()) {
      val cam = state.cam ?: return@Canvas
      val much = ((cam.s / framing.s0 - 1.1f) / 0.5f).coerceIn(0f, 1f)
      if (much == 0f) return@Canvas
      under?.let { (v, picture) -> side(v, picture, cam, much) }
      over?.let { (v, picture) -> side(v, picture, cam, much * fade.value) }
    }
    Canvas(Modifier.matchParentSize().graphicsLayer { alpha = 1 - 0.42f * state.standing }) { runs(inks, state.cam ?: framing.rest, 1 + 0.45f * state.closer) }
    Canvas(Modifier.matchParentSize().graphicsLayer { alpha = state.standing }) {
      val run = state.run ?: return@Canvas
      chosen(run, paths.getValue(run), advice?.standsOut(run) ?: RunVerdict.Fair, state.cam ?: framing.rest)
    }
    Canvas(Modifier.matchParentSize()) {
      for (l in labels) {
        val text = measurer.measure(l.run.name, small, maxLines = 1)
        val at = Offset(l.x * density, l.y * density - text.size.height / 2f)
        drawText(text, RunsInk.Night.copy(alpha = 0.88f), at, drawStyle = Stroke(3.4f * density, join = StrokeJoin.Round))
        // The fill is said: without it, the paint the two share keeps the stroke of the outline.
        drawText(text, Color.White, at, drawStyle = Fill)
      }
      val run = state.run ?: return@Canvas
      name(run, framing, state.cam ?: framing.rest, measurer, large, state.standing)
    }
  }
}

/** As wide as its pill: the dot of its colour, its name. */
private fun nameWidth(measurer: TextMeasurer, style: TextStyle, run: Run, density: Float): Float = measurer.measure(run.name, style, maxLines = 1).size.width / density + 38

private fun DrawScope.name(run: Run, framing: RunsFraming, cam: Cam, measurer: TextMeasurer, style: TextStyle, alpha: Float) {
  val (x, y) = framing.head(run, cam) ?: return
  val text = measurer.measure(run.name, style, maxLines = 1)
  val wide = nameWidth(measurer, style, run, density)
  val left = framing.nameLeft(x, wide)
  val tall = text.size.height / density + 8
  val top = y - 20 - tall
  drawLine(Color.White, Offset(x * density, (y - 7) * density), Offset(x * density, (y - 20) * density), 2 * density, alpha = alpha)
  drawRoundRect(RunsInk.Night, Offset(left * density, top * density), Size(wide * density, tall * density), CornerRadius(tall / 2 * density), alpha = alpha)
  val dot = Offset((left + 16) * density, (top + tall / 2) * density)
  drawCircle(Color.White, 6.5f * density, dot, alpha = alpha)
  drawCircle(RunsInk.of(run.colour), 5f * density, dot, alpha = alpha)
  drawText(text, Color.White, Offset((left + 28) * density, (top + 4) * density), alpha = alpha)
}

private fun DrawScope.side(v: RunView, picture: ImageBitmap, cam: Cam, alpha: Float) {
  val k = cam.s / v.zoom * density
  val left = (cam.x(v.x) * density - SIDE_WIDTH.toFloat() / 2 * k)
  val top = (cam.y(v.y) * density - SIDE_MIDDLE * k)
  withTransform({
    translate(left, top)
    scale(SIDE_WIDTH.toFloat() * k / picture.width, SIDE_WIDTH.toFloat() * k / picture.width, Offset.Zero)
  }) {
    drawImage(picture, IntOffset.Zero, IntSize(picture.width, picture.height), alpha = alpha, filterQuality = FilterQuality.Low)
  }
}

/** In the points of the drawing, its lines as thick on the screen however close it is. */
private fun DrawScope.onDrawing(cam: Cam, draw: DrawScope.(unit: Float) -> Unit) {
  val px = density
  withTransform({
    translate(cam.x * px, cam.y * px)
    scale(cam.s * px, cam.s * px, Offset.Zero)
  }) {
    draw(1 / cam.s)
  }
}

private fun line(width: Float, dash: PathEffect? = null) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash)

private fun DrawScope.runs(inks: RunsInks, cam: Cam, thick: Float) =
  onDrawing(cam) { u ->
    val w = thick * u
    drawPath(inks.linkEdge, Color.White, 0.8f, line(2.2f * w))
    for (i in inks.linkInks) drawPath(i.path, RunsInk.of(i.colour), 0.8f, line(1.1f * w))
    drawPath(inks.halo, RunsInk.Gold, style = line(8.5f * w))
    drawPath(inks.avoidedEdge, Color.White, style = line(3.4f * w))
    drawPath(inks.firmEdge, Color.White, style = line(3.8f * w))
    val dash = PathEffect.dashPathEffect(floatArrayOf(1.5f * u, 5 * w))
    for (i in inks.avoidedInks) drawPath(i.path, RunsInk.of(i.colour), style = line(2.2f * w, dash))
    for (i in inks.firmInks) drawPath(i.path, RunsInk.of(i.colour), style = line(2.3f * w))
  }

private fun DrawScope.chosen(run: Run, path: Path, stands: RunVerdict, cam: Cam) =
  onDrawing(cam) { u ->
    if (stands == RunVerdict.Good) drawPath(path, RunsInk.Gold, style = line(17 * u))
    drawPath(path, RunsInk.Night.copy(alpha = 0.55f), style = line(13 * u))
    drawPath(path, Color.White, style = line(10.5f * u))
    val avoid = stands == RunVerdict.Avoid
    drawPath(path, RunsInk.of(run.colour), style = line(if (avoid) 5.5f * u else 5.2f * u, if (avoid) PathEffect.dashPathEffect(floatArrayOf(2 * u, 9 * u)) else null))
  }

private const val FADE_MS = 160

/** Half of the height of the drawing of a side, in its points. */
private const val SIDE_MIDDLE = 200f

/** As the other drawings of the app: more pixels than this in a dp show no more of it. */
private const val MAX_RATIO = 2.2f

/** A finger that moved by no more than this touched (dp). */
private const val SLOP = 9f
