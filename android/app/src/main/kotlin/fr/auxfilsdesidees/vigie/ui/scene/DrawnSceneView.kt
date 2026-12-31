package fr.auxfilsdesidees.vigie.ui.scene

import android.content.Context
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.SeaScene
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.board.rememberMotionGate
import fr.auxfilsdesidees.vigie.ui.board.sceneClock
import fr.auxfilsdesidees.vigie.ui.scene.place.PLACES
import fr.auxfilsdesidees.vigie.ui.scene.place.PlaceStage
import java.util.zip.GZIPInputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A place drawn at the hour asked on a page [w] dp wide, with the credits of its relief and of its runs, and under them what the drawing
 * cannot show ([line]). [ask] null: what it needs is still being read, its room is kept. [hour]: the words of the hour, for a screen
 * reader. A drawing that cannot be made tells its page ([onFailed]), which goes on without it ([rememberDrawn]).
 */
@Composable
internal fun DrawnSceneView(place: DrawnPlace, ask: SceneAsk?, hour: String, line: String?, w: Float, pal: BoardPalette, onFailed: () -> Unit) {
  val drawn = DrawnScenes.width(w)
  Column(Modifier.padding(start = ((w - drawn) / 2).dp).width(drawn.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
    ScenePicture(place, ask, DrawnScenes.aria(place, hour), drawn, drawn / DrawnScenes.ASPECT, pal, RoundedCornerShape(12.dp), onFailed)
    DrawingCredit(place, ask?.snowFromM != null, pal)
    if (line != null) Text(line, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
  }
}

/** Who the drawing is from: its relief, and its runs where they are drawn, on the snow alone ([runs]). */
@Composable
internal fun DrawingCredit(place: DrawnPlace, runs: Boolean, pal: BoardPalette) {
  Text(
    buildAnnotatedString {
      append(DrawnScenes.reliefCredit(place))
      if (place is DrawnMountain && place.runs && runs) {
        append(" · ")
        withLink(LinkAnnotation.Url(DrawnScenes.RUNS_URL, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) { append(DrawnScenes.runsCredit()) }
      }
    },
    color = pal.t4,
    fontSize = fs(11f),
    fontWeight = FontWeight.Medium,
  )
}

/**
 * The place a page draws, and what to call when it cannot be (no memory left, a file that does not read): from then on none, and the
 * page is as it was without a drawing, its title, its words and its ribbon gone with it.
 */
@Composable
internal fun <T : DrawnPlace> rememberDrawn(place: T?): Pair<T?, () -> Unit> {
  var failed by remember(place?.file) { mutableStateOf(false) }
  return place.takeIf { !failed } to { failed = true }
}

/** The scene of a place, read from the app's files. Long: never on the thread of the screen. */
internal fun open(context: Context, place: DrawnPlace, cover: Boolean = false): Stage {
  fun read(file: String) = GZIPInputStream(context.assets.open("scene/$file.bin")).use { it.readBytes() }
  val measured = PLACES[place.file]
  return if (measured != null) PlaceStage(measured, read("place/${place.file}")) else place.stage(read(place.file), cover)
}

/**
 * The picture itself. Its layers are painted out of the thread of the screen, an hour at a time, and not while it is off the screen;
 * then it moves as the app's other scenes do: 30 s after it was last touched or its hour changed, and not at all out of sight, in
 * the background, with the animations turned off in the phone's settings or its battery saver on ([SeaScene.runs]). An hour chosen
 * then shows at once. [w] × [h] dp, cut to [shape]; [cover]: what the picture at the top of a page has beyond the drawing.
 */
@Composable
internal fun ScenePicture(place: DrawnPlace, ask: SceneAsk?, aria: String, w: Float, h: Float, pal: BoardPalette, shape: Shape, onFailed: () -> Unit, cover: Room? = null) {
  val context = LocalContext.current.applicationContext
  val stage = remember(place) { lazy { open(context, place, cover != null) } }
  // Compose may hold what a page remembered until the next one is drawn: the heaviest goes with the page.
  DisposableEffect(stage) { onDispose { if (stage.isInitialized()) stage.value.close() } }
  val (width, height) = DrawnScenes.pixels(w, LocalDensity.current.density, h)
  val player =
    remember(stage, width, height, cover) {
      ScenePlayer<SceneAsk, Painted>(now = { System.nanoTime() / 1_000_000 }) { withContext(Dispatchers.Default) { stage.value.paintHour(it, width, height, cover ?: Room.NONE) } }
    }

  val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
  val gate = rememberMotionGate(lifecycle)
  var seen by remember { mutableStateOf(false) }
  var touches by remember { mutableIntStateOf(0) }
  val started = lifecycle.isAtLeast(Lifecycle.State.STARTED)
  val runs = SeaScene.runs(seen, gate.still, started, gate.saving)
  val moves by rememberUpdatedState(runs)
  val failed by rememberUpdatedState(onFailed)

  LaunchedEffect(player, ask, seen && started) { if (seen && started && ask != null) player.show(ask) }
  // What the picture shows, read by its drawing alone: an hour that comes, then each step of its change.
  var showing by remember(player) { mutableStateOf(player.showing()) }
  var come by remember(player) { mutableIntStateOf(0) }
  LaunchedEffect(player) {
    try {
      player.work(still = { !moves }) { come++ }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w("DrawnScene", "${place.file}: not drawn", e)
      failed()
    } catch (e: OutOfMemoryError) {
      Log.w("DrawnScene", "${place.file}: not drawn", e)
      failed()
    }
  }
  LaunchedEffect(player, come, runs) {
    if (!runs) player.settle()
    showing = player.showing()
    while (showing.let { it != null && it.share < 1 }) withFrameNanos { showing = player.showing() }
  }
  val falls = ask?.weather?.let { it.rain + it.snow + (it.snowAbove?.mm ?: 0.0) } ?: 0.0
  val clock = sceneClock(runs, SeaScene.wakeKey(ask?.t ?: 0) to touches, SeaScene.frameMs(falls), gate::refresh)

  Spacer(
    Modifier.width(w.dp)
      .height(h.dp)
      .onGloballyPositioned { seen = !it.boundsInWindow().isEmpty }
      // A touch sets it moving again, taken from nothing else (the page still scrolls under the finger).
      .pointerInput(Unit) {
        awaitPointerEventScope {
          while (true) {
            if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) touches++
          }
        }
      }
      .semantics {
        contentDescription = aria
        role = Role.Image
      }
      .clip(shape)
      .background(pal.text.copy(alpha = 0.05f))
      .drawBehind {
        val now = showing ?: return@drawBehind
        val seconds = clock().toDouble()
        drawIntoCanvas {
          val canvas = it.nativeCanvas
          val saved = canvas.save()
          canvas.scale((size.width / now.to.hour.w).toFloat(), (size.height / now.to.hour.room.height).toFloat())
          drawFrame(Pen(canvas), now.from, now.to, now.share, seconds)
          canvas.restoreToCount(saved)
        }
      }
  )
}
