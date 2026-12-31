package fr.auxfilsdesidees.vigie.ui.scene.place

import fr.auxfilsdesidees.vigie.ui.scene.Pen
import fr.auxfilsdesidees.vigie.ui.scene.TAU
import fr.auxfilsdesidees.vigie.ui.scene.chance
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.noise
import fr.auxfilsdesidees.vigie.ui.scene.smooth
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The sea that moves (the site's `place/surf.ts`): the edge of the water that runs up the sand and goes back, the waves that come in along
 * it and break, the glints on the open water. All of it follows the real shore, whose steps know where 6 m up the sand and 48 m out at
 * sea are.
 */

/** How many waves are on their way at once. */
private const val WAVES = 3

/** The shape of a wave on its way, step by step of the shore. */
private class Wave(along: FloatArray, id: Int) {
  val bend = FloatArray(along.size) { noise(along[it] / 34.0 + id * 5.3, 51).toFloat() }
  val sweep = FloatArray(along.size) { noise(along[it] / 130.0 + id * 1.7, 57).toFloat() }
  val piece = FloatArray(along.size) { (noise(along[it] / 26.0 + id * 3.1, 52) + 0.4 * noise(along[it] / 9.0 + id, 58) + 0.1).toFloat() }
  val rag = FloatArray(along.size) { (0.75 + 0.5 * noise(along[it] / 3.2 + id * 9, 53) + 0.25 * noise(along[it] / 1.3, 59)).toFloat() }
}

/** An edge of the water; [line]: a [Panorama.shores]. */
internal class Edge(private val line: FloatArray) {
  val steps = line.size / 6

  /** Metres along the shore. */
  val along = FloatArray(steps)

  init {
    for (i in 1 until steps) {
      val a = i * 6
      val metre = max(0.05, hypot((line[a] - line[a + 2]).toDouble(), (line[a + 1] - line[a + 3]).toDouble()) / 20)
      along[i] = (along[i - 1] + min(40.0, hypot((line[a + 2] - line[a - 4]).toDouble(), (line[a + 3] - line[a - 3]).toDouble()) / metre)).toFloat()
    }
  }

  /** What a strip being drawn starts from, and how thick it is (m). */
  private val from = FloatArray(steps)
  private val thick = FloatArray(steps)
  private val late = still(1.6, 60.0, 54)
  private val edge = still(0.7, 9.0, 60)
  private val sheet = still(2.5, 14.0, 55)
  private val lace = still(1.0, 4.0, 61)
  private val lace2 = still(0.6, 5.0, 62)

  /** The waves on their way: their shape is chosen once, when they are born. */
  private val waves = HashMap<Int, Wave>()

  private fun still(share: Double, metres: Double, seed: Int) = FloatArray(steps) { (share * noise(along[it] / metres, seed)).toFloat() }

  private fun waveOf(id: Int): Wave {
    if (waves.size > WAVES && id !in waves) waves.clear()
    return waves.getOrPut(id) { Wave(along, id) }
  }

  /** A point [out] metres out from the edge of the water, at a step of the shore. */
  private fun put(g: Pen, i: Int, out: Double, first: Boolean) {
    val k = i * 6 + if (out <= 14) 0 else 2
    val f = if (out <= 14) (out + 6) / 20 else (out - 14) / 34
    val x = line[k] + (line[k + 2] - line[k]) * f
    val y = line[k + 1] + (line[k + 3] - line[k + 1]) * f
    if (first) g.moveTo(x, y) else g.lineTo(x, y)
  }

  /** A strip along the shore, [more] metres out of [from] and [times] as thick as [thick], broken where it has no thickness. */
  private fun strip(g: Pen, more: Double, times: Double) {
    g.beginPath()
    var i = 0
    while (i < steps) {
      if (thick[i] <= 0.04f) {
        i++
        continue
      }
      var j = i
      do put(g, j, from[j] + more, j == i) while (++j < steps && thick[j] > 0.04f)
      for (k in j - 1 downTo i) put(g, k, from[k] + more + times * thick[k], false)
      g.closePath()
      i = j
    }
    g.fill()
  }

  /** [high]: how high the waves are, softened; [reach]: how far out they rise (m). */
  fun draw(g: Pen, h: SurfHour, high: Double, reach: Double) {
    val whole = floor(h.turn).toInt()
    val part = h.turn - whole
    for (k in 0 until WAVES) {
      val way = (k + part) / WAVES
      val there = smooth(0.0, 0.35, way) * (1 - smooth(0.84, 1.0, way))
      val out = 1 + reach * (1 - way).pow(1.15)
      val size = there * high * (0.55 + 1.5 * way)
      val w = waveOf(k - whole)
      for (i in 0 until steps) {
        val p = w.piece[i] + 0.55 * way
        from[i] = (out + (2 + 0.1 * out) * w.bend[i] + 0.16 * out * w.sweep[i]).toFloat()
        thick[i] = if (p <= 0) 0f else (size * min(1.0, 2.2 * p) * w.rag[i]).toFloat()
      }
      g.fillStyle(h.pale)
      g.globalAlpha = 0.3 * there
      strip(g, -0.4, 3.4)
      g.fillStyle(h.foam)
      g.globalAlpha = 0.5 * there
      strip(g, 0.0, 1.7)
      g.globalAlpha = 0.95 * there
      strip(g, 0.0, 1.0)
    }
    val climb = 3.2 * min(1.5, high)
    val laced = sin(TAU * h.turn * 0.5)
    for (i in 0 until steps) {
      from[i] = (-0.6 - climb * (0.5 + 0.5 * sin(TAU * h.turn + late[i])) - edge[i]).toFloat()
      thick[i] = 4.5f - from[i] + sheet[i]
    }
    g.globalAlpha = 0.3
    g.fillStyle(h.pale)
    strip(g, 0.0, 1.0)
    g.fillStyle(h.foam)
    for (i in 0 until steps) thick[i] = (0.55 + 0.6 * high * (0.7 + 0.8 * (lace[i] + laced * lace2[i]))).toFloat()
    g.globalAlpha = 0.45
    strip(g, 0.0, 2.4)
    g.globalAlpha = 0.95
    strip(g, 0.0, 1.0)
    g.globalAlpha = 1.0
  }
}

internal data class Glint(val x: Double, val y: Double, val long: Double)

/** The moving sea of a place, at an hour. */
internal class SurfHour(
  /** The height of the waves (m) and how many have come. */
  val waveM: Double,
  val turn: Double,
  val seconds: Double,
  val foam: Int,
  val pale: Int,
  val glint: Int,
  val shineX: Double,
  val shine: Double,
)

internal class Surf(m: Panorama) {
  val edges = m.shores.map(::Edge)
  val glints: List<Glint> = buildList {
    var n = 0
    while (n < 900 && size < 170) {
      val x = chance(n, 41) * m.width
      val y = m.eyeY + 2 + chance(n, 42).pow(1.5) * (398 - m.eyeY)
      for (p in m.planes) {
        val v = (m.eyeY - y - m.lowest) / m.faceStep - p.r0
        val i = x / m.ridgeStep - p.i0
        if (i < 0 || i >= p.ridge.size - 1 || v < 0 || m.eyeY - y > p.ridge[i.toInt()]) continue
        val e = clamp(x / m.faceStep - p.j0, 0.0, p.columns - 1.0).roundToInt() * p.rows + clamp(v, 0.0, p.rows - 1.0).roundToInt()
        if (p.at(Field.Water, e) >= Full.WATER && p.at(Field.Shore, e) > 170) add(Glint(x, y, 1 + 7 * clamp((y - m.eyeY) / 170) * (0.5 + chance(n, 43))))
        break
      }
      n++
    }
  }

  fun draw(g: Pen, h: SurfHour) {
    val high = clamp(h.waveM, 0.15, 5.0).pow(0.6)
    glints.forEachIndexed { i, (x, y, long) ->
      val a = sin((h.seconds * (0.5 + 0.5 * chance(i, 44)) + chance(i, 45)) * TAU * 0.35)
      if (a <= 0.1) return@forEachIndexed
      val off = (x - h.shineX) / (24 + long * 9)
      val near = h.shine * exp(-off * off)
      g.fillStyle(if (near > 0.12) h.glint else h.pale)
      g.globalAlpha = a * a * (0.16 + 0.75 * near)
      g.ellipse(x + 2 * a, y, long * (0.6 + 0.4 * a), 0.3 + long * 0.07)
    }
    g.globalAlpha = 1.0
    for (edge in edges) edge.draw(g, h, high, min(46.0, 9 + 15 * high))
  }
}
