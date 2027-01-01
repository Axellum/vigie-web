package fr.auxfilsdesidees.vigie.ui.scene.aerial

import fr.auxfilsdesidees.vigie.ui.scene.HEIGHT
import fr.auxfilsdesidees.vigie.ui.scene.Layer
import fr.auxfilsdesidees.vigie.ui.scene.blue
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.green
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.paintLayer
import fr.auxfilsdesidees.vigie.ui.scene.red
import java.util.stream.IntStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * What the water of a place gives back of what stands over it: worked out once an hour, pixel by pixel, then laid in each frame with the
 * ripples that run over it (`Pen.ripple`).
 */

/** It is so soft that it is worked out at this share of the size. */
private const val SHARE = 0.5

/** The size of what a ripple smears, in points: aside, then from top to bottom. */
private const val SMEAR_X = 12.0
private const val SMEAR_Y = 13.0

/**
 * The layer of what the water gives back, from the height of the horizon ([skyline]) down. [standing]: what stands in the picture, over its [ground];
 * [water]: the pixels of the water in that ground, [width] of them in a row.
 */
internal fun reflectionLayer(scale: Double, w: Double, ground: Layer, standing: Layer, water: BooleanArray, width: Int, horizon: Int, zenith: Int, skyline: Double): Layer {
  val small = scale * SHARE
  fun pixels(vararg layers: Layer): Layer = paintLayer(small, 0.0, 0.0, w, HEIGHT) { g -> layers.forEach { g.lay(it, 1.0) } }
  val all = pixels(ground, standing).picture
  val columns = all.width
  val rows = all.height
  val scene = IntArray(columns * rows).also { all.getPixels(it, 0, columns, 0, 0, columns, rows) }
  val stands = IntArray(columns * rows).also { pixels(standing).picture.getPixels(it, 0, columns, 0, 0, columns, rows) }
  val height = water.size / width
  val wet = BooleanArray(columns * rows) { i ->
    val x = min(width - 1, ((i % columns + 0.5) / SHARE).toInt())
    val y = min(height - 1, ((i / columns + 0.5) / SHARE).toInt())
    water[y * width + x] && (stands[i] ushr 24) < 120
  }
  val out = smeared(reflected(columns, rows, small, scene, wet, horizon, zenith, skyline), columns, rows, small)
  val first = floor(skyline * small).toInt()
  // Near the eye the water is looser, and gives back less.
  for (i in first * columns until out.size) out[i] = faded(out[i], lerp(1.0, 0.62, clamp((i / columns / small - skyline) / (HEIGHT - skyline))))
  return paintLayer(small, 0.0, first / small, w, (rows - first) / small, under = out.copyOfRange(first * columns, out.size)) {}
}

private fun faded(c: Int, share: Double): Int = (((c ushr 24) * share).roundToInt() shl 24) or (c and 0xffffff)

private fun packed(a: Double, r: Double, g: Double, b: Double): Int = (a.roundToInt() shl 24) or (r.roundToInt() shl 16) or (g.roundToInt() shl 8) or b.roundToInt()

/** What stands over the water ([wet]), upside down: each column turns around the bank it meets first; where there is none, the sky. Pure, as the next one. */
internal fun reflected(width: Int, height: Int, scale: Double, scene: IntArray, wet: BooleanArray, horizon: Int, zenith: Int, skyline: Double): IntArray {
  val out = IntArray(width * height)
  val line = skyline * scale
  IntStream.range(0, width).parallel().forEach { x ->
    val banks = IntArray(height)
    var count = 0
    for (y in 1 until height) {
      val i = y * width + x
      if (!wet[i]) continue
      if (!wet[i - width]) banks[count++] = y
      var from = -1
      var down = 0
      for (b in count - 1 downTo 0) {
        val up = 2 * banks[b] - y
        if (up < 0 || up <= (if (b > 0) banks[b - 1] else 0) || wet[up * width + x]) continue
        from = up * width + x
        down = y - banks[b]
        break
      }
      out[i] =
        if (from >= 0 && (scene[from] ushr 24) > 100) packed(255 * (0.94 - 0.4 * clamp(down / (190 * scale))), red(scene[from]).toDouble(), green(scene[from]).toDouble(), blue(scene[from]).toDouble())
        else {
          val u = clamp((y - line) / (height - line)).pow(0.8)
          fun part(of: (Int) -> Int) = lerp(of(horizon).toDouble(), of(zenith).toDouble(), u)
          packed(255 * 0.55, part(::red), part(::green), part(::blue))
        }
    }
  }
  return out
}

/** The same with its colours smeared, within its own outline. */
internal fun smeared(pixels: IntArray, width: Int, height: Int, scale: Double): IntArray {
  val columns = ceil(width / scale / SMEAR_X).toInt()
  val rows = ceil(height / scale / SMEAR_Y).toInt()
  // The mean of each cell, its colours weighed by how much of them there is.
  val sums = Array(5) { DoubleArray(columns * rows) }
  for (i in pixels.indices) {
    val c = pixels[i]
    val a = (c ushr 24).toDouble()
    val k = (i / width * rows / height) * columns + i % width * columns / width
    sums[0][k] += a * red(c)
    sums[1][k] += a * green(c)
    sums[2][k] += a * blue(c)
    sums[3][k] += a
    sums[4][k] += 1.0
  }
  for (part in 0..3) for (k in sums[part].indices) sums[part][k] /= sums[4][k]
  val out = IntArray(pixels.size)
  IntStream.range(0, height).parallel().forEach { y ->
    val v = clamp((y + 0.5) * rows / height - 0.5, 0.0, rows - 1.0)
    val j = min(rows - 2, v.toInt())
    for (x in 0 until width) {
      val c = pixels[y * width + x]
      val own = c ushr 24
      if (own == 0) continue
      val u = clamp((x + 0.5) * columns / width - 0.5, 0.0, columns - 1.0)
      val i = min(columns - 2, u.toInt())
      fun read(part: Int): Double = sums[part].let { q -> lerp(lerp(q[j * columns + i], q[j * columns + i + 1], u - i), lerp(q[(j + 1) * columns + i], q[(j + 1) * columns + i + 1], u - i), v - j) }
      val a = read(3)
      val rest = 1 - a / 255
      out[y * width + x] = packed(own.toDouble(), min(255.0, read(0) / 255 + red(c) * rest), min(255.0, read(1) / 255 + green(c) * rest), min(255.0, read(2) / 255 + blue(c) * rest))
    }
  }
  return out
}
