package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.CellBlock
import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.TideFieldGrid
import fr.auxfilsdesidees.vigie.data.TideFieldMeta
import fr.auxfilsdesidees.vigie.data.TideSea
import fr.auxfilsdesidees.vigie.data.TideView
import fr.auxfilsdesidees.vigie.data.TideWave
import fr.auxfilsdesidees.vigie.data.tideWave
import fr.auxfilsdesidees.vigie.data.twiceADay
import fr.auxfilsdesidees.vigie.data.untilHighWater
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/** Left, top, right, bottom, in the dp of a frame or of the screen. */
internal data class DpBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
  fun moved(x: Float, y: Float) = DpBox(left + x, top + y, right + x, bottom + y)

  fun grown(by: Float) = DpBox(left - by, top - by, right + by, bottom + by)

  fun meets(o: DpBox) = left < o.right && right > o.left && top < o.bottom && bottom > o.top
}

/** A stretch of the map in the projection of its tiles, and its size on screen in dp. */
internal data class TideFrame(val west: Double, val east: Double, val south: Double, val north: Double, val w: Float, val h: Float) {
  private val top = mercator(north)
  private val bottom = mercator(south)

  fun x(lon: Double): Float = ((lon - west) / (east - west) * w).toFloat()

  fun y(lat: Double): Float = ((top - mercator(lat.coerceIn(-85.0, 85.0))) / (top - bottom) * h).toFloat()

  /** The longitude of a place across the frame, and the latitude of one down it. */
  fun lon(x: Float): Double = west + x / w * (east - west)

  fun lat(y: Float): Double = unmercator(top - y / h * (top - bottom))

  /** A frame and the part of it that is on screen. */
  class Place(val frame: TideFrame, val seen: DpBox)

  companion object {
    private const val RAD = PI / 180

    /** The picture reaches this share of the view past its edges, so that a short drag does not uncover them. */
    private const val MARGIN = 0.2

    /** MapLibre's tiles are 512 dp wide at zoom 0 for the whole world. */
    private const val WORLD_DP = 512.0

    /** The height of a latitude in the projection of the tiles, in degrees at the equator. */
    fun mercator(lat: Double): Double = ln(tan(PI / 4 + lat * RAD / 2)) / RAD

    fun unmercator(y: Double): Double = (2 * atan(exp(y * RAD)) - PI / 2) / RAD

    /**
     * The stretch to draw: the [view] ([centreLon] its middle, [zoom] its zoom) and a margin, inside the [grid] and one turn of
     * the world; null when they do not meet.
     */
    fun of(view: GeoBox, centreLon: Double, zoom: Double, grid: TideFieldGrid): Place? {
      // The copy of the world the middle of the view is in; the phone gives a view across the antimeridian as a west above its east.
      val turn = round(centreLon / 360) * 360
      var west = view.west - turn
      var east = view.east - turn
      if (east < west) if (centreLon - turn > 0) east += 360 else west -= 360
      west = max(-180.0, west)
      east = min(180.0, east)
      val south = max(-85.0, view.south)
      val north = min(85.0, view.north)
      val mx = (east - west) * MARGIN
      val my = (north - south) * MARGIN
      val w = maxOf(grid.west, -180.0, west - mx)
      val e = minOf(grid.east, 180.0, east + mx)
      val s = maxOf(grid.south, -85.0, south - my)
      val n = minOf(grid.north, 85.0, north + my)
      if (!(e - w > 1e-3) || !(n - s > 1e-3)) return null
      val perDegree = WORLD_DP * 2.0.pow(zoom) / 360
      val frame = TideFrame(w, e, s, n, ((e - w) * perDegree).toFloat(), ((mercator(n) - mercator(s)) * perDegree).toFloat())
      val seen =
        DpBox(max(0f, frame.x(west)), max(0f, frame.y(north)), min(frame.w, frame.x(east)), min(frame.h, frame.y(south)))
      return Place(frame, seen)
    }
  }
}

/** Fields of the grid read every [step] dp of a [frame], smoothly (Catmull-Rom), along the columns then the rows. */
internal class TideSampler(val frame: TideFrame, sea: TideSea, val step: Int) {
  val w = max(2, ceil(frame.w / step).toInt() + 1)
  val h = max(2, ceil(frame.h / step).toInt() + 1)

  /** Only the cells under the frame are worked out, with the neighbours the curve needs. */
  val block: CellBlock
  private val cellX: IntArray
  private val weightX: FloatArray
  private val cellY: IntArray
  private val weightY: FloatArray

  init {
    val grid = sea.grid
    fun col(i: Int) = (frame.lon(i * step.toFloat()) - grid.west) / (grid.east - grid.west) * (grid.width - 1)
    fun row(j: Int) = (grid.north - frame.lat(j * step.toFloat())) / (grid.north - grid.south) * (grid.height - 1)
    fun first(at: Double, n: Int) = max(0, min(n - 4, floor(at).toInt() - 1))
    fun last(at: Double, n: Int) = min(n - 1, max(3, floor(at).toInt() + 2))
    val c0 = first(col(0), grid.width)
    val r0 = first(row(0), grid.height)
    block = CellBlock(c0, r0, last(col(w - 1), grid.width) - c0 + 1, last(row(h - 1), grid.height) - r0 + 1)
    cellX = IntArray(w)
    weightX = FloatArray(w * 4)
    weights(cellX, weightX, block.w) { col(it) - c0 }
    cellY = IntArray(h)
    weightY = FloatArray(h * 4)
    weights(cellY, weightY, block.h) { row(it) - r0 }
  }

  /** For each sample: the cell before it (kept so that four cells exist, on a grid of four or more), then the weights of those four. */
  private fun weights(cells: IntArray, out: FloatArray, n: Int, at: (Int) -> Double) {
    for (i in cells.indices) {
      val g = at(i)
      val k = max(1, min(n - 3, floor(g).toInt()))
      val x = (g - k).coerceIn(0.0, 1.0).toFloat()
      val x2 = x * x
      val x3 = x2 * x
      cells[i] = k
      out[i * 4] = -0.5f * x3 + x2 - 0.5f * x
      out[i * 4 + 1] = 1.5f * x3 - 2.5f * x2 + 1
      out[i * 4 + 2] = -1.5f * x3 + 2 * x2 + 0.5f * x
      out[i * 4 + 3] = 0.5f * x3 - 0.5f * x2
    }
  }

  fun read(field: FloatArray): FloatArray {
    val bw = block.w
    val bh = block.h
    // A grid of fewer than four cells across repeats its edge.
    val xs = Array(4) { q -> IntArray(w) { (cellX[it] - 1 + q).coerceIn(0, bw - 1) } }
    val ys = Array(4) { q -> IntArray(h) { (cellY[it] - 1 + q).coerceIn(0, bh - 1) * w } }
    val rows = FloatArray(bh * w)
    for (r in 0 until bh) {
      val from = r * bw
      val to = r * w
      for (i in 0 until w) {
        val p = i * 4
        rows[to + i] =
          field[from + xs[0][i]] * weightX[p] +
            field[from + xs[1][i]] * weightX[p + 1] +
            field[from + xs[2][i]] * weightX[p + 2] +
            field[from + xs[3][i]] * weightX[p + 3]
      }
    }
    val out = FloatArray(w * h)
    for (j in 0 until h) {
      val p = j * 4
      val a = ys[0][j]
      val b = ys[1][j]
      val c = ys[2][j]
      val d = ys[3][j]
      val to = j * w
      for (i in 0 until w) {
        out[to + i] = rows[a + i] * weightY[p] + rows[b + i] * weightY[p + 1] + rows[c + i] * weightY[p + 2] + rows[d + i] * weightY[p + 3]
      }
    }
    return out
  }

  /** The tide at [t] (epoch seconds), read over the frame. */
  fun wave(meta: TideFieldMeta, sea: TideSea, t: Long): TideWave {
    val wave = tideWave(meta, sea, t, block)
    return TideWave(read(wave.sr), read(wave.si), read(wave.dr), read(wave.di))
  }
}

/**
 * What the picture of the tide is made of, without Android's drawing so that it can be tested: the colours of a view, the lines of
 * high water and the way the wave goes. A port of the site's `src/lib/tideDraw.ts`.
 */
internal object TideDraw {
  /** The tide that wakes the full colour of « now », and under which it fades to the middle (m above the mean level). */
  private const val FULL_COLOUR_M = 2.6f

  /** The least tide worth a line of high water (m above the mean level). */
  const val CREST_FROM_M = 0.2f

  /** Where the colour of « now » is on its scale, 0 (low water) to 1 (high water), paler where the tide is small. */
  fun nowAt(sr: Float, si: Float, dr: Float, di: Float): Float {
    val reach = hypot(sr, si) + hypot(dr, di)
    val u = (sr + dr) / max(reach, 0.12f) * min(1f, sqrt(reach / FULL_COLOUR_M))
    return 0.5f + 0.5f * u.coerceIn(-1f, 1f)
  }

  /** From low to high water (m), with the waves of the instant. */
  fun rangeAt(sr: Float, si: Float, dr: Float, di: Float): Float = 2 * sqrt(sr * sr + si * si + dr * dr + di * di)

  /** The colours of a view, [w] × [h] samples, opaque everywhere: the shores cut them afterwards. */
  fun paintColours(wave: TideWave, w: Int, h: Int, view: TideView, palette: TidePalette, out: IntArray) {
    when (view) {
      TideView.Now -> {
        val ramp = palette.nowRamp
        for (i in 0 until w * h) out[i] = ramp[(nowAt(wave.sr[i], wave.si[i], wave.dr[i], wave.di[i]) * 255).roundToInt()]
      }
      TideView.When -> {
        val ramp = palette.untilRamp
        for (i in 0 until w * h) {
          val semi = hypot(wave.sr[i], wave.si[i])
          val f = ((semi - 0.06f) / 0.25f).coerceIn(0f, 1f) * twiceADay(semi.toDouble(), hypot(wave.dr[i], wave.di[i]).toDouble()).toFloat()
          out[i] =
            if (f <= 0f) palette.still
            else TidePalette.mix(palette.still, ramp[(untilHighWater(wave.sr[i], wave.si[i]) * 255).roundToInt()], f)
        }
      }
      TideView.Range -> {
        val m = FloatArray(w * h) { rangeAt(wave.sr[it], wave.si[it], wave.dr[it], wave.di[it]) }
        var i = 0
        for (y in 0 until h) for (x in 0 until w) {
          val k = TidePalette.rangeStep(m[i])
          // A step begins softly over one sample, so that its edge is a line and not a stair.
          val slope = hypot((if (x < w - 1) m[i + 1] else m[i]) - m[i], (if (y < h - 1) m[i + w] else m[i]) - m[i])
          val f = if (k > 0) min(1f, 0.5f + (m[i] - TidePalette.RANGE_STEPS_M[k - 1]) / max(1e-4f, slope)) else 1f
          out[i] = TidePalette.mix(palette.range[max(0, k - 1)], palette.range[k], f)
          i++
        }
      }
    }
  }

  private class Node(val x: Float, val y: Float) {
    var a = -1
    var b = -1

    fun join(n: Int) {
      if (a < 0) a = n else if (b < 0) b = n
    }

    fun next(seen: Set<Int>): Int? = if (a >= 0 && a !in seen) a else if (b >= 0 && b !in seen) b else null
  }

  /**
   * The lines of high water of a tide read over a frame every [step] dp, each as x, y, x, y… in its dp: where the arrow of the
   * waves twice a day points along the real axis. The seas with hardly any tide ([fromM]), or with one a day, have none.
   */
  fun crestLines(wave: TideWave, w: Int, h: Int, step: Int, fromM: Float = CREST_FROM_M): List<FloatArray> {
    val sr = wave.sr
    val si = wave.si
    val st = max(1, (6f / step).roundToInt())
    val nx = (w - 1) / st
    val ny = (h - 1) / st
    fun has(k: Int) = sr[k] >= fromM && hypot(wave.dr[k], wave.di[k]) < hypot(sr[k], si[k])
    val nodes = LinkedHashMap<Int, Node>()
    // An edge of a square is named by its first corner and its direction, so that two squares share it.
    fun cross(c: Int, r: Int, down: Boolean): Int {
      val id = (r * (nx + 1) + c) * 2 + if (down) 1 else 0
      if (id !in nodes) {
        val a = si[r * st * w + c * st]
        val b = if (down) si[(r + 1) * st * w + c * st] else si[r * st * w + (c + 1) * st]
        val f = a / (a - b)
        nodes[id] = Node((c + if (down) 0f else f) * st * step, (r + if (down) f else 0f) * st * step)
      }
      return id
    }
    val e = IntArray(4)
    for (r in 0 until ny) for (c in 0 until nx) {
      val k = r * st * w + c * st
      val right = k + st
      val under = k + st * w
      val s0 = si[k] > 0
      val s1 = si[right] > 0
      val s2 = si[under + st] > 0
      val s3 = si[under] > 0
      if (s0 == s1 && s1 == s2 && s2 == s3) continue
      if (!has(k) || !has(right) || !has(under) || !has(under + st)) continue
      var n = 0
      if (s0 != s1) e[n++] = cross(c, r, false)
      if (s1 != s2) e[n++] = cross(c + 1, r, true)
      if (s3 != s2) e[n++] = cross(c, r + 1, false)
      if (s0 != s3) e[n++] = cross(c, r, true)
      for (q in 0 until n - 1 step 2) {
        nodes.getValue(e[q]).join(e[q + 1])
        nodes.getValue(e[q + 1]).join(e[q])
      }
    }
    val seen = HashSet<Int>()
    val lines = ArrayList<FloatArray>()
    fun follow(from: Int) {
      val line = ArrayList<Node>()
      var at: Int? = from
      while (at != null) {
        seen += at
        val node = nodes.getValue(at)
        line += node
        at = node.next(seen)
      }
      if (line.size > 5) lines += smooth(line)
    }
    // From the ends first, then the closed ones.
    for ((id, node) in nodes) if (node.b < 0 && id !in seen) follow(id)
    for (id in nodes.keys) if (id !in seen) follow(id)
    return lines
  }

  private fun smooth(line: List<Node>): FloatArray {
    var at = FloatArray(line.size * 2) { if (it % 2 == 0) line[it / 2].x else line[it / 2].y }
    repeat(3) {
      val before = at
      at = FloatArray(before.size) { i -> if (i < 2 || i >= before.size - 2) before[i] else (before[i - 2] + 2 * before[i] + before[i + 2]) / 4 }
    }
    return at
  }

  /**
   * The way the wave goes at a point of a line of high water, as an angle in the frame (radians, clockwise from the east): towards
   * the places still waiting for it; null where it cannot be told.
   */
  fun waveWay(wave: TideWave, w: Int, h: Int, step: Int, x: Float, y: Float): Float? {
    if (w < 8 || h < 8) return null
    val c = (x / step).roundToInt().coerceIn(3, w - 4)
    val r = (y / step).roundToInt().coerceIn(3, h - 4)
    fun angle(k: Int) = atan2(wave.si[k], wave.sr[k])
    val k = r * w + c
    val gx = angle(k + 3) - angle(k - 3)
    val gy = angle(k + 3 * w) - angle(k - 3 * w)
    val n = hypot(gx, gy)
    // On a line of high water the angles around are small: a jump of a whole turn is not a slope.
    return if (n > 1e-6 && n < 3) atan2(-gy, -gx) else null
  }
}
