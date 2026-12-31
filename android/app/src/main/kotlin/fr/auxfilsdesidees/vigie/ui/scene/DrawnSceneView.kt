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
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.SeaScene
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.board.rememberMotionGate
import fr.auxfilsdesidees.vigie.ui.board.sceneClock
import java.util.zip.GZIPInputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * A place drawn at the hour asked on a page [w] dp wide, with the credit of its relief, and under it what the drawing cannot show
 * ([line]). [ask] null: what it needs is still being read, its room is kept. [hour]: the words of the hour, for a screen
 * reader. A drawing that cannot be made tells its page ([onFailed]), which goes on without it ([rememberDrawn]).
 */
@Composable
internal fun DrawnSceneView(place: DrawnPlace, ask: SceneAsk?, hour: String, line: String?, w: Float, pal: BoardPalette, onFailed: () -> Unit) {
  val drawn = DrawnScenes.width(w)
  Column(Modifier.padding(start = ((w - drawn) / 2).dp).width(drawn.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
    ScenePicture(place, ask, DrawnScenes.aria(place, hour), drawn, drawn / DrawnScenes.ASPECT, pal, RoundedCornerShape(12.dp), onFailed)
    DrawingCredit(place, pal)
    if (line != null) Text(line, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
  }
}

/** Who the drawing is from. */
@Composable
internal fun DrawingCredit(place: DrawnPlace, pal: BoardPalette) {
  Text(DrawnScenes.reliefCredit(place), color = pal.t4, fontSize = fs(11f), fontWeight = FontWeight.Medium)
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

/** The scene of a place, read from the app's files when it has one. Long: never on the thread of the screen. */
internal fun open(context: Context, place: DrawnPlace): Stage = place.stage(place.asset?.let { file -> GZIPInputStream(context.assets.open(file)).use { it.readBytes() } } ?: ByteArray(0))

/**
 * Whether the page is made ready beside the one on show, before a finger brings it in: its picture is painted then, though nobody sees it yet, once the reads that
 * change it have settled.
 */
internal val LocalPageAhead = compositionLocalOf { false }

/** How long what a picture shows stays the same before it is painted for a page nobody sees. */
private const val SETTLED_MS = 150L

/** How long the scene of a picture waits for another hour. */
private const val LAND_KEPT_MS = 10_000L

/**
 * The scene of a picture, on the thread of the screen. What painting an hour needs weighs 12 to 30 MB: it stays from an hour to the next while the picture is seen
 * ([keep]) and its hours change ([rest]), and is read again otherwise, in less than a tenth of a second.
 */
private class OpenScene(private val context: Context, val place: DrawnPlace) {
  private var stage: Lazy<Stage>? = null
  private var paintings = 0
  private var kept = false

  suspend fun paint(ask: SceneAsk, width: Int, height: Int, room: Room): Painted {
    val stage = stage ?: lazy { open(context, place) }.also { stage = it }
    paintings++
    try {
      // A picture of another size has taken its place: the rest is not painted for nothing.
      return ScenePictures.painted { withContext(Dispatchers.Default) { stage.value.paintHour(ask, width, height, room, wanted = { ensureActive() }) } }
    } finally {
      paintings--
      if (!kept) close()
    }
  }

  fun keep(on: Boolean) {
    kept = on
    if (!on) close()
  }

  /** No hour was asked for a while. */
  fun rest() = close()

  private fun close() {
    // Never under a painting: its end closes it.
    if (paintings > 0) return
    stage?.let { if (it.isInitialized()) it.value.close() }
    stage = null
  }
}

/**
 * The picture itself. Its layers are painted out of the thread of the screen, an hour at a time, and not while it is off the screen, but for a page made ready
 * ([LocalPageAhead]); one painted lately for this page or another ([ScenePictures]) shows at once;
 * then it moves as the app's other scenes do: 30 s after it was last touched or its hour changed, and not at all out of sight, in
 * the background, with the animations turned off in the phone's settings or its battery saver on ([SeaScene.runs]). An hour chosen
 * then shows at once. [w] × [h] dp, cut to [shape]; [cover]: what the picture at the top of a page has beyond the drawing.
 */
@Composable
internal fun ScenePicture(place: DrawnPlace, ask: SceneAsk?, aria: String, w: Float, h: Float, pal: BoardPalette, shape: Shape, onFailed: () -> Unit, cover: Room? = null) {
  val context = LocalContext.current.applicationContext
  val scene = remember(place) { OpenScene(context, place) }
  val (width, height) = DrawnScenes.pixels(w, LocalDensity.current.density, h)
  val pictures = remember(context) { ScenePictures.of(context) }
  val player =
    remember(scene, width, height, cover) {
      val room = cover ?: Room.NONE
      ScenePlayer<SceneAsk, Painted>(now = { System.nanoTime() / 1_000_000 }) {
          val key = PictureKey(place, it, width, height, room)
          pictures[key] ?: scene.paint(it, width, height, room).also { painted -> pictures[key] = painted }
        }
        .also { player -> if (ask != null) pictures[PictureKey(place, ask, width, height, room)]?.let { player.start(ask, it) } }
    }

  val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
  val gate = rememberMotionGate(lifecycle)
  var seen by remember { mutableStateOf(false) }
  var touches by remember { mutableIntStateOf(0) }
  val started = lifecycle.isAtLeast(Lifecycle.State.STARTED)
  val runs = SeaScene.runs(seen, gate.still, started, gate.saving)
  val moves by rememberUpdatedState(runs)
  val failed by rememberUpdatedState(onFailed)

  // Compose may hold what a page remembered until the next one is drawn: the heaviest goes with the page.
  DisposableEffect(scene, seen && started) {
    scene.keep(seen && started)
    onDispose { scene.keep(false) }
  }
  val ahead = LocalPageAhead.current
  LaunchedEffect(player, ask, seen, ahead, started) {
    if (ask == null || !started || !seen && !ahead) return@LaunchedEffect
    if (!seen) delay(SETTLED_MS)
    player.show(ask)
  }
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
  LaunchedEffect(scene, come) {
    delay(LAND_KEPT_MS)
    scene.rest()
  }
  // The words over it need more room than at first: the picture painted for the lower page stays until that of this one is there.
  var last by remember(scene) { mutableStateOf<Painted?>(null) }
  LaunchedEffect(player, come, runs) {
    if (!runs) player.settle()
    showing = player.showing()
    showing?.let { last = it.to }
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
        val now = showing ?: last?.let { ScenePlayer.Showing(it, it, 1.0) } ?: return@drawBehind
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
