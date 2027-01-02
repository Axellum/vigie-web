package fr.auxfilsdesidees.vigie.ui.runs

import fr.auxfilsdesidees.vigie.data.Run
import fr.auxfilsdesidees.vigie.data.RunView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Where the drawing of the whole mountain is on the screen: a point (px, py) of it is seen at (px × [s] + [x], py × [s] + [y]), in dp. */
internal data class Cam(val s: Float, val x: Float, val y: Float) {
  fun x(px: Float) = px * s + x

  fun y(py: Float) = py * s + y

  /** On the way to another: as much closer in each instant, its middle going straight. */
  fun towards(to: Cam, share: Float): Cam {
    if (share >= 1f) return to
    val at = s * (to.s / s).pow(share)
    val w = if (abs(to.s - s) > 1e-3f) (at - s) / (to.s - s) else share
    return Cam(at, x + (to.x - x) * w, y + (to.y - y) * w)
  }
}

/** The name of a run beside it: its left side and the middle of its height, in dp. */
internal class RunLabel(val run: Run, val x: Float, val y: Float, val w: Float)

/**
 * The picture of a page with runs: [w] × [h] dp, [s0] dp for a point of the drawing when the whole mountain is shown, its top then at [y0]. What is over the
 * picture goes down to [top]. All of it pure: a test holds it.
 */
internal class RunsFraming(val w: Float, val h: Float, val s0: Float, private val y0: Float, private val top: Float) {
  /** What the drawing of the whole is painted of, from a side to the other, in its points. */
  val left = MIDDLE - max(w / s0 / 2, PAINTED / 2)
  val right = 2 * MIDDLE - left

  val rest = Cam(s0, w / 2 - RUNS_MIDDLE * s0, y0)

  /** The free part of the picture, once the name of the run chosen has its room over it. */
  private val upper = min(top + 70, h / 2)
  private val lower = h - 34
  private val middle = (top + 22 + lower) / 2

  /** Kept on the runs. */
  fun held(c: Cam): Cam {
    val loX = w - right * c.s
    val loY = h - 398 * c.s
    return c.copy(x = c.x.coerceIn(loX, max(loX, -left * c.s)), y = c.y.coerceIn(loY, max(loY, top + 60 - 78 * c.s)))
  }

  /**
   * A side of the mountain, moved and made smaller where it takes that to show the whole of [run]: never smaller than the whole mountain, nor lower than the sky
   * painted over it goes. A run from a side of it to the other is then under the words, as at rest.
   */
  fun on(view: RunView, run: Run?): Cam {
    var zoom = view.zoom
    var cx = view.x
    var cy = view.y
    if (run != null) {
      val b = Box.of(run.lines)
      zoom = min(zoom, min((w - 52) / s0 / max(1f, b.x1 - b.x0), (lower - upper) / s0 / max(1f, b.y1 - b.y0)))
      val k = s0 * zoom
      val side = max(0f, (w - 52) / 2 / k - (b.x1 - b.x0) / 2)
      cx = cx.coerceIn((b.x0 + b.x1) / 2 - side, (b.x0 + b.x1) / 2 + side)
      val lo = b.y1 - (lower - middle) / k
      cy = cy.coerceIn(lo, max(lo, b.y0 + (middle - upper) / k))
    }
    zoom = max(1f, zoom)
    val k = s0 * zoom
    val c = held(Cam(k, w / 2 - cx * k, middle - cy * k))
    return c.copy(y = min(c.y, y0 * zoom))
  }

  /** The side of the mountain in the middle of the screen: another than [now] once it is clearly nearer. */
  fun sideAt(cam: Cam, views: List<RunView>, now: RunView): RunView {
    val x = (w / 2 - cam.x) / cam.s
    val y = (middle - cam.y) / cam.s
    fun far(v: RunView) = max(abs(x - v.x) / (190 / v.zoom), abs(y - v.y) / (120 / v.zoom))
    val nearest = views.minBy(::far)
    return if (far(nearest) < far(now) - 0.25f) nearest else now
  }

  /** Whether [run] can be seen whole where the camera is, next to nothing of it aside. */
  fun shows(run: Run, cam: Cam): Boolean {
    var all = 0
    var seen = 0
    for (line in run.lines) for (i in line.indices step 2) {
      all++
      if (cam.x(line[i]) in 8f..w - 8 && cam.y(line[i + 1]) in top + 50..h - 24) seen++
    }
    return all > 0 && seen > 0.9f * all
  }

  /** The runs near a finger, the nearest first, each with how far it is (dp). */
  fun near(runs: List<Run>, cam: Cam, x: Float, y: Float): List<Pair<Run, Float>> =
    runs.map { it to far(it, cam, x, y) }.filter { it.second <= REACH }.sortedBy { it.second }

  private fun far(run: Run, cam: Cam, x: Float, y: Float): Float {
    var best = Float.MAX_VALUE
    for (line in run.lines) for (i in 2 until line.size - 1 step 2) {
      val ax = cam.x(line[i - 2]) - x
      val ay = cam.y(line[i - 1]) - y
      val vx = cam.x(line[i]) - x - ax
      val vy = cam.y(line[i + 1]) - y - ay
      val long = vx * vx + vy * vy
      val u = if (long > 0) (-(ax * vx + ay * vy) / long).coerceIn(0f, 1f) else 0f
      best = min(best, hypot(ax + u * vx, ay + u * vy))
    }
    return best
  }

  /** The highest point of [run] on the screen, where its name hangs; null, it is out of it. */
  fun head(run: Run, cam: Cam): Pair<Float, Float>? {
    var best: Pair<Float, Float>? = null
    for (line in run.lines) for (i in line.indices step 2) {
      val x = cam.x(line[i])
      val y = cam.y(line[i + 1])
      if (x in 4f..w - 4 && y in top + 44..h && (best == null || y < best.second)) best = x to y
    }
    return best
  }

  /** The names of the runs around, none over another nor over the run chosen or its own name ([chosenWidth] dp wide): the longest runs first. */
  fun labels(runs: List<Run>, chosen: Run?, chosenWidth: Float, cam: Cam, high: Float, width: (Run) -> Float): List<RunLabel> {
    val taken = ArrayList<Box>()
    if (chosen != null) {
      head(chosen, cam)?.let { (x, y) ->
        val l = nameLeft(x, chosenWidth)
        taken += Box(l - 4, y - 50, l + chosenWidth + 4, y - 8)
      }
      for (line in chosen.lines) for (i in line.indices step 2) taken += Box(cam.x(line[i]) - 6, cam.y(line[i + 1]) - 6, cam.x(line[i]) + 6, cam.y(line[i + 1]) + 6)
    }
    val out = ArrayList<RunLabel>()
    for (run in runs.filter { it !== chosen && it.lengthM > 350 }.sortedByDescending { it.lengthM }) {
      val seen = run.lines.flatMap { line -> (line.indices step 2).map { cam.x(line[it]) to cam.y(line[it + 1]) } }.filter { (x, y) -> x in 12f..w - 12 && y in top + 30..h - 34 }
      if (seen.size < 4) continue
      val wide = width(run)
      for (share in listOf(0.5f, 0.35f, 0.65f, 0.2f, 0.8f)) {
        val (x, y) = seen[(share * (seen.size - 1)).toInt()]
        val l = if (x + 9 + wide < w - 10) x + 9 else x - 9 - wide
        val box = Box(l - 3, y - high / 2 - 1, l + wide + 3, y + high / 2 + 1)
        if (box.x0 < 6 || taken.any { it.meets(box) }) continue
        taken += box
        out += RunLabel(run, l, y, wide)
        break
      }
    }
    return out
  }

  /** Where the name of the run chosen starts, over its top at [x]. */
  fun nameLeft(x: Float, wide: Float): Float = (x - wide / 2).coerceIn(8f, max(8f, w - wide - 8))

  companion object {
    /** The middle of a drawing, and of the runs on it: a little to its right. */
    private const val MIDDLE = 350f
    private const val RUNS_MIDDLE = 352f

    /** The points a phone must show for every run to be on it, and those painted around. */
    const val RUNS_WIDTH = 440f
    private const val PAINTED = 470f

    /** How far from a run a finger still takes it (dp). */
    const val REACH = 30f

    /** A run as near as this beside the nearest may be the one meant: it is proposed too. */
    const val DOUBT = 11f
  }
}

/** Left, top, right, bottom. */
internal class Box(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
  fun meets(o: Box) = x0 < o.x1 && x1 > o.x0 && y0 < o.y1 && y1 > o.y0

  companion object {
    fun of(lines: List<FloatArray>): Box {
      var x0 = Float.MAX_VALUE
      var y0 = Float.MAX_VALUE
      var x1 = -Float.MAX_VALUE
      var y1 = -Float.MAX_VALUE
      for (line in lines) for (i in line.indices step 2) {
        x0 = min(x0, line[i])
        x1 = max(x1, line[i])
        y0 = min(y0, line[i + 1])
        y1 = max(y1, line[i + 1])
      }
      return Box(x0, y0, x1, y1)
    }
  }
}
