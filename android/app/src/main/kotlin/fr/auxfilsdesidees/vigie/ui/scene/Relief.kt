package fr.auxfilsdesidees.vigie.ui.scene

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TreeMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * A real mountain as its village sees it, from the IGN's relief worked out beforehand (`assets/scene/`, the site's `relief.ts`):
 * planes from the nearest to the farthest, each with its ridge and, for every quarter of a degree, the altitude, the way the ground
 * faces, its distance and its forest. The snow, the light and the mist are laid here, for the hour asked: nothing of them is in the
 * file. Two steps, both without a canvas: the shape of the view, once for a size; then its colours, once an hour. Pure.
 */

/** The height the eye looks at, in points. */
internal const val EYE_Y = 300.0

/** A run seen from the village: its distance (m), then its points: to the right of the view, above the eye (points), altitude (m). */
internal class Run(val distanceM: Double, val points: List<DoubleArray>)

internal class Plane(
  val nearM: Int,
  val first: Int,
  val ridge: FloatArray,
  val column0: Int,
  val columns: Int,
  val row0: Int,
  val rows: Int,
  val altitude: FloatArray,
  val east: FloatArray,
  val north: FloatArray,
  val distance: FloatArray,
  val forest: FloatArray,
)

/** What stands on the mountain, where it is; [up]: degrees above the eye, [down]: those of the foot of a waterfall. */
internal class Summit(val kind: String, val azimuth: Double, val up: Double, val down: Double)

internal class Mountain(
  val lat: Double,
  val lon: Double,
  /** The altitude the view is taken from. */
  val eyeM: Double,
  /** Where it looks, degrees from the north. */
  val azimuth: Double,
  val pxPerDeg: Double,
  val from: Double,
  val ridgeStep: Double,
  val faceStep: Double,
  val lowest: Double,
  val runs: List<Run>,
  val landmarks: List<Summit>,
  val planes: List<Plane>,
  /** How steep the ground must be to be bare rock on this mountain (the upward share of its slope). */
  val steep: Double,
  /** The altitudes the view goes through, its extremes left out. */
  val lowM: Double,
  val highM: Double,
)

private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double

private fun upward(x: Double, y: Double, least: Double = 0.02) = sqrt(max(least, 1 - x * x - y * y))

private fun at(sorted: FloatArray, share: Double): Double = sorted[min(sorted.size - 1, floor(share * sorted.size).toInt())].toDouble()

/** Reads the file of a mountain, once unzipped: a header in JSON, then the fields of each plane, as differences on a byte. */
internal fun readMountain(file: ByteArray): Mountain {
  val bytes = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
  val length = bytes.int
  val head = Json.parseToJsonElement(String(file, 4, length, Charsets.UTF_8)).jsonObject
  bytes.position(4 + length)
  val planes =
    head.getValue("planes").jsonArray.map { plane ->
      val n = plane.jsonArray.map { it.jsonPrimitive.int }
      val columns = n[5]
      val rows = n[7]
      var sum = 0
      val ridge =
        FloatArray(n[3]) {
          sum += bytes.short
          (sum / 100.0).toFloat()
        }
      fun field(signed: Boolean): FloatArray {
        val out = FloatArray(columns * rows)
        for (c in 0 until columns) {
          var v = 0
          for (r in 0 until rows) {
            v = (v + bytes.get()) and 255
            out[c * rows + r] = (if (signed && v > 127) v - 256 else v).toFloat()
          }
        }
        return out
      }
      Plane(n[0], n[2], ridge, n[4], columns, n[6], rows, altitude = field(false), east = field(true), north = field(true), distance = field(false), forest = field(true))
    }
  require(!bytes.hasRemaining()) { "mountain file: unexpected length" }
  val slopes = ArrayList<Float>()
  val altitudes = ArrayList<Float>()
  for (q in planes) {
    for (i in q.altitude.indices step 3) if (q.altitude[i] > 95) slopes += upward(q.east[i] * 0.02, q.north[i] * 0.02, 0.0).toFloat()
    // An empty cell, at 0, is nowhere on the mountain.
    for (i in q.altitude.indices step 7) if (q.altitude[i] > 0) altitudes += q.altitude[i] * 20
  }
  slopes.sort()
  altitudes.sort()
  return Mountain(
    lat = head.number("lat"),
    lon = head.number("lon"),
    eyeM = head.number("eyeM"),
    azimuth = head.number("azimuth"),
    pxPerDeg = head.number("pxPerDeg"),
    from = head.number("from"),
    ridgeStep = head.number("ridgeStep"),
    faceStep = head.number("faceStep"),
    lowest = head.number("lowest"),
    runs =
      (head["runs"] as? JsonArray).orEmpty().map { run ->
        val (metres, points) = run.jsonArray
        Run(metres.jsonPrimitive.double, points.jsonArray.map { p -> p.jsonArray.map { it.jsonPrimitive.double }.toDoubleArray() })
      },
    landmarks =
      head.getValue("landmarks").jsonArray.map { it.jsonObject }.map { o ->
        val up = o.number("up")
        Summit(o.getValue("kind").jsonPrimitive.content, o.number("azimuth"), up, if ("down" in o) o.number("down") else up - 1)
      },
    planes = planes,
    steep = if (slopes.isEmpty()) 0.6 else at(slopes.toFloatArray(), 0.2),
    lowM = at(altitudes.toFloatArray(), 0.05),
    highM = at(altitudes.toFloatArray(), 0.995),
  )
}

/** How far apart the altitudes are whose place in the view is worked out (m). */
private const val SEEN_STEP_M = 100.0

/**
 * Where the altitudes of a mountain are seen: every hundred metres, how many degrees above the eye on average, on the faces the
 * nearer ones leave in sight.
 */
internal class AltitudesSeen(m: Mountain) {
  private val metres: DoubleArray
  private val degrees: DoubleArray

  init {
    val sum = TreeMap<Int, DoubleArray>()
    // What the nearer planes hide of each column, by the highest of their ridges.
    val hidden = HashMap<Int, Double>()
    for (p in m.planes) for (c in 0 until p.columns) {
      val column = p.column0 + c
      val i = (column * m.faceStep / m.ridgeStep).roundToInt() - p.first
      if (i !in p.ridge.indices) continue
      val top = p.ridge[i].toDouble()
      val under = hidden[column] ?: -90.0
      for (r in 0 until p.rows) {
        val up = m.lowest + (p.row0 + r) * m.faceStep
        if (up <= under || up > top) continue
        val at = sum.getOrPut((p.altitude[c * p.rows + r] * 20 / SEEN_STEP_M).roundToInt()) { DoubleArray(2) }
        at[0] += up
        at[1]++
      }
      hidden[column] = max(under, top)
    }
    metres = sum.keys.map { it * SEEN_STEP_M }.toDoubleArray()
    degrees = sum.values.map { it[0] / it[1] }.toDoubleArray()
  }

  /** The degrees above the eye [altitude] is seen at; beyond those of the view, its nearest end. */
  fun at(altitude: Double): Double {
    val i = metres.indexOfFirst { it >= altitude }
    return when (i) {
      -1 -> degrees.last()
      0 -> degrees[0]
      else -> lerp(degrees[i - 1], degrees[i], (altitude - metres[i - 1]) / (metres[i] - metres[i - 1]))
    }
  }
}

/** The height, in the scene, of the highest ridge at an abscissa. */
internal fun ridgeAt(m: Mountain, w: Double, x: Double): Double {
  val a = m.azimuth + (x - w / 2) / m.pxPerDeg
  var top = -90.0
  for (p in m.planes) {
    val i = ((a - m.from) / m.ridgeStep).roundToInt() - p.first
    if (i in p.ridge.indices) top = max(top, p.ridge[i].toDouble())
  }
  return EYE_Y - top * m.pxPerDeg
}

// ------------------------------------------------------------------- the two loops below go through every pixel: plain numbers

private fun soft(a: Double, b: Double, x: Double): Double {
  var t = (x - a) / (b - a)
  t = if (t < 0) 0.0 else if (t > 1) 1.0 else t
  return t * t * (3 - 2 * t)
}

private fun knot(i: Int, j: Int): Double {
  var n = i * 374761393 + j * 668265263
  n = (n xor (n ushr 13)) * 1274126177
  return ((n xor (n ushr 16)).toLong() and 0xffffffffL) / 4294967296.0
}

/** A smooth random surface, 0 to 1. */
private fun grain(x: Double, y: Double): Double {
  val fx = floor(x)
  val fy = floor(y)
  val i = fx.toInt()
  val j = fy.toInt()
  val u = x - fx
  val v = y - fy
  val a = u * u * (3 - 2 * u)
  return lerp(lerp(knot(i, j), knot(i + 1, j), a), lerp(knot(i, j + 1), knot(i + 1, j + 1), a), v * v * (3 - 2 * v))
}

/** What each pixel of the mountain is, before any light: the same for all the hours of a view. [count] pixels, those under a ridge. */
internal class Shape(val width: Int, val height: Int, val count: Int) {
  val pixel = IntArray(count)
  val snowAltitude = FloatArray(count)
  val east = FloatArray(count)
  val north = FloatArray(count)
  val up = FloatArray(count)
  val rock = FloatArray(count)
  val forest = FloatArray(count)
  val forestGrain = FloatArray(count)
  val far = FloatArray(count)
  val mist = FloatArray(count)
  val lineAltitude = FloatArray(count)
  val meadow = FloatArray(count)
  val grain = FloatArray(count)
  val fineGrain = FloatArray(count)
  val cover = FloatArray(count)
  val gully = FloatArray(count)
}

/** The altitude the mist of the valley lies under. */
private const val MIST_M = 1100.0

/** The shape of a mountain in a picture of [width] × [height] pixels. */
internal fun shapeOf(m: Mountain, width: Int, height: Int): Shape {
  val scale = height / HEIGHT
  val px = m.pxPerDeg
  val middle = width / scale / 2
  val view = m.azimuth * PI / 180
  val rightX = cos(view)
  val rightY = -sin(view)
  fun azimuthOf(x: Int) = m.azimuth + ((x + 0.5) / scale - middle) / px

  // The ridge of each plane, in pixels, with the tips of its firs where the forest reaches it.
  val tops =
    m.planes.map { p ->
      val top = FloatArray(width) { 1e6f }
      for (x in 0 until width) {
        val a = azimuthOf(x)
        val i = (a - m.from) / m.ridgeStep - p.first
        if (i < 0 || i >= p.ridge.size - 1) continue
        val k = i.toInt()
        val up = lerp(p.ridge[k].toDouble(), p.ridge[k + 1].toDouble(), i - k)
        top[x] = ((EYE_Y - up * px) * scale).toFloat()
        if (p.nearM >= 6000) continue
        val c = (((a - m.from) / m.faceStep).roundToInt() - p.column0).coerceIn(0, p.columns - 1)
        val r = (floor((up - m.lowest) / m.faceStep).toInt() - p.row0).coerceIn(0, p.rows - 1)
        val cell = c * p.rows + r
        if (p.forest[cell] <= 5) continue
        val every = clamp(1400 / (50 * exp(p.distance[cell] / 25.0)) * px / 9, 0.7, 4.2)
        val q = x / scale / every
        val n = floor(q)
        val tip = max(0.0, 1 - abs(q - n - 0.5) * 2.1)
        top[x] = (top[x] - scale * every * 1.7 * (0.55 + 0.75 * chance(n, p.nearM / 100.0)) * tip).toFloat()
      }
      top
    }
  // A plane is drawn down to the ridge of the nearer ones.
  val front = FloatArray(width) { height.toFloat() }
  val feet =
    tops.map { top ->
      val foot = front.copyOf()
      for (x in 0 until width) front[x] = min(front[x], top[x])
      foot
    }
  fun start(k: Int, x: Int) = max(0, floor(tops[k][x]).toInt())
  fun end(k: Int, x: Int) = min(height, ceil(feet[k][x]).toInt() + 2)

  var count = 0
  for (k in m.planes.indices) for (x in 0 until width) if (tops[k][x] <= height) count += max(0, end(k, x) - start(k, x))
  val s = Shape(width, height, count)
  var n = 0
  for (k in m.planes.indices.reversed()) {
    val p = m.planes[k]
    val rows = p.rows
    for (x in 0 until width) {
      val top = tops[k][x].toDouble()
      if (top > height) continue
      val a = azimuthOf(x)
      val u = clamp((a - m.from) / m.faceStep - p.column0, 0.0, p.columns - 1.001)
      val c = u.toInt()
      val fu = u - c
      val left = c * rows
      val right = left + rows
      val qx = (a - m.azimuth) * px
      for (y in start(k, x) until end(k, x)) {
        val up = (EYE_Y - (y + 0.5) / scale) / px
        val v = clamp((up - m.lowest) / m.faceStep - p.row0, 0.0, rows - 1.001)
        val e = v.toInt()
        val fv = v - e
        val w00 = (1 - fu) * (1 - fv)
        val w01 = (1 - fu) * fv
        val w10 = fu * (1 - fv)
        val w11 = fu * fv
        val z = read(p.altitude, left + e, right + e, w00, w01, w10, w11) * 20
        val nx = read(p.east, left + e, right + e, w00, w01, w10, w11) * 0.02
        val ny = read(p.north, left + e, right + e, w00, w01, w10, w11) * 0.02
        val nz = upward(nx, ny)
        val metres = 50 * exp(read(p.distance, left + e, right + e, w00, w01, w10, w11) / 25)
        val trees = read(p.forest, left + e, right + e, w00, w01, w10, w11) / 10
        val qy = up * px
        val coarse = grain(qx * 0.36, qy * 0.12) - 0.5
        val fine = grain(qx * 0.95, qy * 0.34) - 0.5
        val side = soft(-0.3, 0.3, nx * rightX + ny * rightY)
        // The gullies run down the slope, to the left or to the right as the face turns.
        val gully =
          lerp(grain(qx * 0.17 - qy * 0.09, qy * 0.05 + 40), grain(qx * 0.17 + qy * 0.09, qy * 0.05), side) - 0.5 +
            0.34 * (grain(qx * 0.035 + 9, qy * 0.03) - 0.5)
        val forest = soft(0.42, 0.58, trees + fine * 0.3)
        val rock = soft(m.steep + 0.05, m.steep - 0.05, nz + coarse * 0.2 + fine * 0.16) * soft(1300.0, 1900.0, z)
        s.pixel[n] = y * width + x
        s.cover[n] = clamp(y + 1 - top).toFloat()
        s.east[n] = nx.toFloat()
        s.north[n] = ny.toFloat()
        s.up[n] = nz.toFloat()
        s.grain[n] = coarse.toFloat()
        s.fineGrain[n] = fine.toFloat()
        s.lineAltitude[n] = (z + coarse * 200).toFloat()
        s.meadow[n] = (soft(2350.0, 2050.0, z) * (1 - rock)).toFloat()
        s.rock[n] = rock.toFloat()
        s.gully[n] = (rock * (0.94 - 0.8 * soft(0.14, 0.2, gully + fine * 0.25))).toFloat()
        // Snow stays lower on the north faces and in the hollows.
        s.snowAltitude[n] =
          (z + ny * 90 + 60 * nx + (coarse * 90 + fine * 120) * (0.25 + 0.75 * rock) + 90 * (grain(qx * 0.05, qy * 0.09) - 0.5)).toFloat()
        s.forest[n] = forest.toFloat()
        if (forest > 0)
          s.forestGrain[n] = ((grain(qx * 0.9 + qy * 0.2, qy * 0.42) - 0.5) * 0.62 + (grain(qx * 0.07, qy * 0.11) - 0.5) * 0.45).toFloat()
        s.far[n] = soft(3000.0, 30_000.0, metres).toFloat()
        s.mist[n] = ((0.85 * exp(-max(0.0, z - MIST_M) / 260) + 0.85 * soft(2.0, 2 - 56 / px, up)) * soft(1200.0, 6000.0, metres)).toFloat()
        n++
      }
    }
  }
  return s
}

/** A field between four of its cells: those from [a] in a column and from [b] in the next one. */
private fun read(field: FloatArray, a: Int, b: Int, w00: Double, w01: Double, w10: Double, w11: Double): Double =
  field[a] * w00 + field[a + 1] * w01 + field[b] * w10 + field[b + 1] * w11

internal class Lighting(
  val colours: MountainColours,
  /** Where the light comes from. */
  val lamp: Position,
  /** The share of the faces left in the shade. */
  val shade: Double,
  /** The altitude above which the low sun still reaches; 0 when it reaches everywhere. */
  val sunAboveM: Double,
  /** The altitude the snow starts from; null when none is to be drawn. */
  val snowFromM: Double?,
  val mist: Double,
  val haze: Double,
)

private fun channels(colour: Int) = doubleArrayOf(red(colour).toDouble(), green(colour).toDouble(), blue(colour).toDouble())

private fun byte(v: Double): Int = Math.rint(if (v < 0) 0.0 else if (v > 255) 255.0 else v).toInt()

/** The colours of a view at an hour, a pixel after the other as Android writes them, see-through above the ridges. */
internal fun colourShape(m: Mountain, s: Shape, o: Lighting): IntArray {
  val out = IntArray(s.width * s.height)
  val c = o.colours
  val snow1 = channels(c.snow1)
  val snow2 = channels(c.snow2)
  val snow3 = channels(c.snow3)
  val snow4 = channels(c.snow4)
  val rock1 = channels(c.rock1)
  val rock2 = channels(c.rock2)
  val forest1 = channels(c.forest1)
  val forest2 = channels(c.forest2)
  val meadow1 = channels(c.meadow1)
  val meadow2 = channels(c.meadow2)
  val far = channels(c.far)
  val mist = channels(c.mist)
  val az = o.lamp.azimuth * PI / 180
  val el = o.lamp.height * PI / 180
  val sx = sin(az) * cos(el)
  val sy = cos(az) * cos(el)
  val sz = sin(el)
  val view = m.azimuth * PI / 180
  val rightX = cos(view)
  val rightY = -sin(view)
  val side = if (sx * rightX + sy * rightY > 0) 1 else -1

  // How many faces are lit does not depend on the hour nor on the mountain: the limit follows the light each one receives.
  val lights = ArrayList<Float>()
  for (p in m.planes)
    for (i in p.altitude.indices step 9) {
      if (p.altitude[i] * 20 <= m.eyeM) continue
      val nx = p.east[i] * 0.02
      val ny = p.north[i] * 0.02
      lights += (nx * sx + ny * sy + upward(nx, ny) * sz).toFloat()
    }
  val ranked = lights.toFloatArray().apply { sort() }
  fun limit(share: Double) = if (ranked.isEmpty()) 0.4 else at(ranked, clamp(share, 0.0, 0.999))
  val lit0 = limit(o.shade)
  val full0 = max(lit0 + 0.08, limit(o.shade + 0.33))

  // The colour of the pixel under way, brought towards one after the other.
  val rgb = DoubleArray(3)
  fun start(colour: DoubleArray) = colour.copyInto(rgb)
  fun towards(to: DoubleArray, share: Double) {
    rgb[0] += (to[0] - rgb[0]) * share
    rgb[1] += (to[1] - rgb[1]) * share
    rgb[2] += (to[2] - rgb[2]) * share
  }
  val ground = DoubleArray(3)
  for (k in 0 until s.count) {
    val nx = s.east[k]
    val ny = s.north[k]
    val coarse = s.grain[k]
    val fine = s.fineGrain[k]
    val forest = s.forest[k].toDouble()
    val meadow = s.meadow[k].toDouble()
    val light = nx * sx + ny * sy + s.up[k] * sz + coarse * 0.05
    val reached = if (o.sunAboveM != 0.0) soft(o.sunAboveM - 160, o.sunAboveM + 160, s.lineAltitude[k].toDouble()) else 1.0
    val lit = soft(lit0 - 0.03, lit0 + 0.03, light) * reached
    val full = soft(full0 - 0.03, full0 + 0.03, light) * reached
    val half = soft(-0.12, 0.02, (nx * rightX + ny * rightY) * side + coarse * 0.08)
    val snow = if (o.snowFromM == null) 0.0 else soft(o.snowFromM - 60, o.snowFromM + 60, s.snowAltitude[k].toDouble()) * (1 - s.gully[k])

    start(rock2)
    towards(rock1, lit * (0.62 + 0.38 * full + 0.25 * fine))
    towards(snow3, (1 - lit) * half * 0.16)
    if (meadow > 0) {
      towards(meadow2, meadow)
      towards(meadow1, meadow * lit)
    }
    if (snow > 0) {
      rgb.copyInto(ground)
      start(snow4)
      towards(snow3, half)
      towards(snow2, lit)
      towards(snow1, full)
      for (i in 0..2) rgb[i] = ground[i] + (rgb[i] - ground[i]) * snow
    }
    if (forest > 0) {
      val tree = s.forestGrain[k]
      towards(forest2, forest)
      towards(forest1, forest * clamp(0.18 * half + 0.58 * lit + tree))
      if (snow > 0) towards(snow2, forest * snow * (0.16 + 0.34 * clamp(tree * 1.4)))
    }
    towards(far, o.haze * (s.far[k] + 0.12))
    towards(mist, clamp(s.mist[k] * o.mist))

    val i = s.pixel[k]
    val cover = s.cover[k].toDouble()
    if (cover >= 0.999) {
      out[i] = ink((byte(rgb[0]) shl 16) or (byte(rgb[1]) shl 8) or byte(rgb[2]))
      continue
    }
    // The edge of a ridge: over what is already behind it.
    val behind = out[i]
    val under = (behind ushr 24) / 255.0 * (1 - cover)
    val sum = if (cover + under == 0.0) 1.0 else cover + under
    fun over(v: Double, old: Int) = byte((v * cover + old * under) / sum)
    out[i] = (byte(sum * 255) shl 24) or (over(rgb[0], red(behind)) shl 16) or (over(rgb[1], green(behind)) shl 8) or over(rgb[2], blue(behind))
  }
  return out
}
