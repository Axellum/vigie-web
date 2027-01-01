package fr.auxfilsdesidees.vigie.ui.runs

import android.content.Context
import android.util.Log
import android.util.LruCache
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import fr.auxfilsdesidees.vigie.data.Run
import fr.auxfilsdesidees.vigie.data.RunView
import fr.auxfilsdesidees.vigie.data.RunsMap
import fr.auxfilsdesidees.vigie.data.RunsParser
import fr.auxfilsdesidees.vigie.ui.scene.MountainOfRuns
import fr.auxfilsdesidees.vigie.ui.scene.MountainSide
import fr.auxfilsdesidees.vigie.ui.scene.Opened
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The runs of an area once read; [waiting], they are being read. Without them, and not waiting, the area has its page without runs. */
internal class RunsRead(val map: RunsMap?, val waiting: Boolean)

private var kept: RunsMap? = null

/** The runs of [mountain], read once. */
@Composable
internal fun rememberRuns(mountain: MountainOfRuns?): RunsRead {
  val context = LocalContext.current.applicationContext
  val (name, area) = mountain?.let { it.name to it.area } ?: return NO_RUNS
  val read by
    produceState(kept?.takeIf { it.area == area }?.let { RunsRead(it, false) } ?: RunsRead(null, true), area) {
      if (value.map?.area == area) return@produceState
      value =
        try {
          val map = withContext(Dispatchers.Default) { RunsParser.read(context.assets.open("scene/runs/$name.json").use { it.readBytes() }.decodeToString()) }
          kept = map
          RunsRead(map, false)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.w("Runs", "$name: not read", e)
          NO_RUNS
        }
    }
  // While the next one is read, that of the area before is still there.
  return if (read.map?.let { it.area != area } == true) RunsRead(null, true) else read
}

private val NO_RUNS = RunsRead(null, false)

/** The sides of a mountain, painted when they are wanted: the land of the one on show is kept open, its next hour comes sooner. */
internal class SidePictures(private val context: Context, private val of: MountainOfRuns) {
  private val one = Mutex()
  private var open: Pair<String, Opened<MountainSide>>? = null
  private val painted = LruCache<Pair<String, SceneAsk>, ImageBitmap>(6)

  operator fun get(side: String, ask: SceneAsk): ImageBitmap? = painted[side to ask]

  /** Null when it cannot be drawn: the drawing of the whole, closer, stays in its place. */
  suspend fun paint(side: String, ask: SceneAsk, ratio: Double): ImageBitmap? =
    one.withLock {
      painted[side to ask]
        ?: try {
          val land = open?.takeIf { it.first == side }?.second ?: Opened({ MountainSide(context, of, side) }, MountainSide::close).also {
            letGo()
            it.keep(true)
            open = side to it
          }
          land.use { withContext(Dispatchers.Default) { it.value.paint(ask, ratio) } }.also { painted.put(side to ask, it) }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.w("Runs", "${of.name}-$side: not drawn", e)
          null
        } catch (e: OutOfMemoryError) {
          Log.w("Runs", "${of.name}-$side: not drawn", e)
          null
        }
    }

  /** Lets go of the land held: what is painted stays. */
  fun letGo() {
    open?.second?.keep(false)
    open = null
  }
}

/** What the map of the runs shows: the whole mountain, or one of its sides with a run chosen on it. */
@Stable
internal class RunsState(private val scope: CoroutineScope) {
  var run by mutableStateOf<Run?>(null)
    private set

  /** The side of the mountain shown closer; null, the whole. */
  var side by mutableStateOf<RunView?>(null)
    private set

  /** Those the finger may have meant beside the one chosen. */
  var others by mutableStateOf<List<Run>>(emptyList())
    private set

  /** The side a finger has just come down on: painted without waiting for it to be chosen. */
  var pressed by mutableStateOf<RunView?>(null)

  /** Null, the camera is at rest, whatever the size of the page. */
  var cam by mutableStateOf<Cam?>(null)
    private set

  /** 0, the whole mountain; 1, a side of it. */
  var closer by mutableFloatStateOf(0f)
    private set

  /** How much the run chosen stands out of the others. */
  var standing by mutableFloatStateOf(0f)
    private set

  var moving by mutableStateOf(false)
    private set

  private var job: Job? = null

  /** Shows [chosen], on the side shown when it is whole there; [beside]: those the finger may have meant. */
  fun choose(chosen: Run, map: RunsMap, framing: RunsFraming, beside: List<Run> = emptyList()) {
    val before = side
    val from = cam ?: framing.rest
    val whole = before != null && framing.shows(chosen, from)
    val to = if (before != null && (chosen.view == before.id || whole)) before else map.view(chosen.view)
    run = chosen
    others = beside
    side = to
    pressed = null
    if (before != null) standing = 1f
    if (!whole) go(from, framing.on(to, chosen), 1f, if (before == null) CLOSER_MS else BESIDE_MS)
  }

  /** As it was left: no way to it is shown. */
  fun restore(chosen: Run, map: RunsMap, framing: RunsFraming) {
    run = chosen
    side = map.view(chosen.view)
    cam = framing.on(map.view(chosen.view), chosen)
    closer = 1f
    standing = 1f
  }

  fun back(framing: RunsFraming) {
    if (side == null) return
    side = null
    others = emptyList()
    go(cam ?: framing.rest, framing.rest, 0f, BACK_MS) {
      run = null
      cam = null
    }
  }

  /** A finger moves the picture, two make it larger around [x], [y]. */
  fun drag(framing: RunsFraming, map: RunsMap, dx: Float, dy: Float, zoom: Float, x: Float, y: Float) {
    val now = side ?: return
    job?.cancel()
    moving = false
    closer = 1f
    standing = 1f
    val c = cam ?: framing.rest
    val s = (c.s * zoom).coerceIn(framing.s0 * 1.02f, framing.s0 * 7)
    val k = s / c.s
    cam = framing.held(Cam(s, x - (x - c.x) * k + dx, y - (y - c.y) * k + dy)).also { side = framing.sideAt(it, map.views, now) }
  }

  private fun go(from: Cam, to: Cam, end: Float, ms: Int, then: () -> Unit = {}) {
    job?.cancel()
    val near = closer
    val stood = standing
    cam = from
    moving = true
    job =
      scope.launch {
        animate(0f, 1f, animationSpec = tween(ms, easing = EASE)) { at, _ ->
          cam = from.towards(to, at)
          closer = near + (end - near) * at
          standing = stood + (end - stood) * at
        }
        moving = false
        then()
      }
  }

  private companion object {
    const val CLOSER_MS = 480
    const val BESIDE_MS = 380
    const val BACK_MS = 420
    val EASE = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
  }
}
