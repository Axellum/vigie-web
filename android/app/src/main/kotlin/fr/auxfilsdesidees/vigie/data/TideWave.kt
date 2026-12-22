package fr.auxfilsdesidees.vigie.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The mean lunar half-day (hours): the time between two high waters of the main lunar wave. */
const val TIDE_PERIOD_H = 12.4206

/** A block of cells of a grid: its first column and row, and its size. */
data class CellBlock(val col: Int, val row: Int, val w: Int, val h: Int)

/**
 * A grid ready to be drawn: its [constants] in metres (the shape of [TideFieldGrid.constants]), carried on under the land next
 * to the sea. [known] is true where a cell has a value: the sea, and the land the sea was carried under. [semi] and [diurnal]
 * are the constituents with two tides a day and those with one.
 */
class TideSea(val grid: TideFieldGrid, val constants: FloatArray, val known: BooleanArray, val semi: List<Int>, val diurnal: List<Int>) {
  /** The whole grid as a block. */
  val whole: CellBlock
    get() = CellBlock(0, 0, grid.width, grid.height)

  companion object {
    /** How many cells the sea is carried under the land: an estuary or a bay narrower than a cell keeps the tide of its mouth. */
    private const val UNDER_LAND_CELLS = 10

    /**
     * The constants of [grid] carried on under the land, ring after ring from the shore (each cell the mean of the known ones
     * around it). The map cuts the sea along the shores of its own base map, much finer than the cells: without this, a bay or a
     * strip along the coast would have no colour.
     */
    fun of(meta: TideFieldMeta, grid: TideFieldGrid): TideSea {
      val w = grid.width
      val h = grid.height
      val cells = w * h
      val layers = min(grid.constituents, meta.constituents.size)
      val known = BooleanArray(cells) { grid.mask[it].toInt() != 0 }
      val constants = FloatArray(layers * 2 * cells)
      val unit = grid.unitM.toFloat()
      for (k in 0 until layers * 2) {
        val base = k * cells
        for (i in 0 until cells) if (known[i]) constants[base + i] = grid.constants[base + i] * unit
      }
      // Only the cells touching the last ring are looked at again.
      var candidates = IntArray(cells) { it }
      for (ring in 0 until UNDER_LAND_CELLS) {
        val next = ArrayList<Int>()
        val from = IntArray(candidates.size * 8)
        val count = IntArray(candidates.size)
        for (i in candidates) {
          if (known[i]) continue
          val c = i % w
          val r = i / w
          var n = 0
          for (rr in max(0, r - 1)..min(h - 1, r + 1)) for (cc in max(0, c - 1)..min(w - 1, c + 1)) {
            val j = rr * w + cc
            if (known[j]) from[next.size * 8 + n++] = j
          }
          if (n > 0) {
            count[next.size] = n
            next += i
          }
        }
        if (next.isEmpty()) break
        next.forEachIndexed { at, i ->
          for (k in 0 until layers * 2) {
            var sum = 0f
            for (q in 0 until count[at]) sum += constants[k * cells + from[at * 8 + q]]
            constants[k * cells + i] = sum / count[at]
          }
        }
        for (i in next) known[i] = true
        val touching = LinkedHashSet<Int>()
        for (i in next) {
          val c = i % w
          val r = i / w
          for (rr in max(0, r - 1)..min(h - 1, r + 1)) for (cc in max(0, c - 1)..min(w - 1, c + 1)) {
            val j = rr * w + cc
            if (!known[j]) touching += j
          }
        }
        candidates = touching.toIntArray()
      }
      fun daily(n: Char) = (0 until layers).filter { meta.constituents[it].endsWith(n) }
      return TideSea(grid, constants, known, daily('2'), daily('1'))
    }
  }
}

/**
 * The tide at an instant as two turning arrows per cell, the waves with two tides a day ([sr], [si]) and with one ([dr], [di]),
 * in metres. The height of the sea is `sr + dr`; the length of an arrow is the reach of its waves above the mean level; high
 * water is when it points along the real axis, so its angle says how long ago, or how soon.
 */
class TideWave(val sr: FloatArray, val si: FloatArray, val dr: FloatArray, val di: FloatArray)

/** The tide of [sea] at [timeUtc] (epoch seconds) over a [block] of its cells. */
fun tideWave(meta: TideFieldMeta, sea: TideSea, timeUtc: Long, block: CellBlock = sea.whole): TideWave {
  val n = block.w * block.h
  val out = TideWave(FloatArray(n), FloatArray(n), FloatArray(n), FloatArray(n))
  val width = sea.grid.width
  val cells = width * sea.grid.height
  val dt = (timeUtc - meta.referenceUtc).toDouble()
  fun add(waves: List<Int>, re: FloatArray, im: FloatArray) {
    for (k in waves) {
      val a = meta.phaseRad[k] + meta.omegaRadS[k] * dt
      val c = (cos(a) * meta.factor[k]).toFloat()
      val s = (sin(a) * meta.factor[k]).toFloat()
      val base = k * 2 * cells
      for (r in 0 until block.h) {
        var from = base + (block.row + r) * width + block.col
        var to = r * block.w
        repeat(block.w) {
          val x = sea.constants[from]
          val y = sea.constants[from + cells]
          re[to] += x * c - y * s
          im[to] += x * s + y * c
          from++
          to++
        }
      }
    }
  }
  add(sea.semi, out.sr, out.si)
  add(sea.diurnal, out.dr, out.di)
  return out
}

private const val TAU = 2 * PI

/** The share of a lunar half-day until the next high water (0: high now, 0.5: low now) from the arrow of the waves twice a day. */
fun untilHighWater(re: Float, im: Float): Double {
  val u = -atan2(im.toDouble(), re.toDouble()) / TAU
  return if (u < 0) u + 1 else u
}

/**
 * How far a cell keeps two tides a day, 1 to 0: where the waves once a day weigh as much as the others (the Gulf of Mexico, parts
 * of Asia), the time of « the next high water » of the half-day waves would be wrong, and the map says none.
 */
fun twiceADay(semiM: Double, diurnalM: Double): Double = if (semiM > 0) ((1.2 - diurnalM / semiM) / 0.4).coerceIn(0.0, 1.0) else 0.0

/** A point the tide turns around (an amphidrome). */
data class TidePivot(val lon: Double, val lat: Double)

/**
 * The points the tide turns around: the wave goes through all its hours around a square of open-sea cells, so the range falls to
 * nothing inside. Only those with a real tide near them ([nearM] within 8 cells) are kept: small seas are full of others nobody
 * would see. [wave] is the tide over [block].
 */
fun tidePivots(sea: TideSea, wave: TideWave, block: CellBlock = sea.whole, nearM: Double = 0.6): List<TidePivot> {
  val grid = sea.grid
  val dx = (grid.east - grid.west) / (grid.width - 1)
  val dy = (grid.north - grid.south) / (grid.height - 1)
  fun angle(i: Int) = atan2(wave.si[i].toDouble(), wave.sr[i].toDouble())
  fun turn(a: Int, b: Int): Double {
    val d = angle(b) - angle(a)
    return if (d > PI) d - TAU else if (d < -PI) d + TAU else d
  }
  fun open(g: Int) = grid.mask[g].toInt() != 0
  val out = ArrayList<TidePivot>()
  for (r in 0 until block.h - 1) for (c in 0 until block.w - 1) {
    val g = (block.row + r) * grid.width + block.col + c
    if (!open(g) || !open(g + 1) || !open(g + grid.width) || !open(g + grid.width + 1)) continue
    val i = r * block.w + c
    val round = turn(i, i + 1) + turn(i + 1, i + 1 + block.w) + turn(i + 1 + block.w, i + block.w) + turn(i + block.w, i)
    if (abs(round) < PI) continue
    var most = 0.0
    for (rr in max(0, r - 8) until min(block.h, r + 9)) for (cc in max(0, c - 8) until min(block.w, c + 9)) {
      val k = rr * block.w + cc
      most = max(most, hypot(wave.sr[k].toDouble(), wave.si[k].toDouble()))
    }
    if (most < nearM) continue
    out += TidePivot(grid.west + (block.col + c + 0.5) * dx, grid.north - (block.row + r + 0.5) * dy)
  }
  return out
}
