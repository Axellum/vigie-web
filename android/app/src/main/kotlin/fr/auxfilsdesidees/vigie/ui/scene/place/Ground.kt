package fr.auxfilsdesidees.vigie.ui.scene.place

import fr.auxfilsdesidees.vigie.ui.scene.HEIGHT
import fr.auxfilsdesidees.vigie.ui.scene.blue
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.green
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.red
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tan

/*
 * The ground of a real place, pixel by pixel (the site's `place/ground.ts`): grass, rock, woods, sand, streets, snow, water, each in its
 * light. What does not change with the hour (what covers a pixel, how far it is, the grain of it) is worked out once at a size; an hour is
 * then only colours. Pure.
 */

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

/** Noise on a grid, 0 to 1. */
private fun grain(x: Double, y: Double): Double {
  val i = floor(x).toInt()
  val j = floor(y).toInt()
  val u = x - i
  val v = y - j
  val a = u * u * (3 - 2 * u)
  val b = v * v * (3 - 2 * v)
  return lerp(lerp(knot(i, j), knot(i + 1, j), a), lerp(knot(i, j + 1), knot(i + 1, j + 1), a), b)
}

private val LEAN = doubleArrayOf(1.0, 1.0, -1.0, 1.0, 1.0, -1.0, -1.0, -1.0, 1.4, 0.0, -1.4, 0.0, 0.0, 1.4, 0.0, -1.4)

/** Noise with no grid to be seen, about -1 to 1. */
internal fun flow(x: Double, y: Double): Double {
  val s = (x + y) * 0.3660254
  val i = floor(x + s).toInt()
  val j = floor(y + s).toInt()
  val t = (i.toDouble() + j) * 0.2113249
  val a = x - i + t
  val b = y - j + t
  val aside = if (a > b) 1 else 0
  var n = 0.0
  for (k in 0 until 3) {
    val di = if (k == 0) 0 else if (k == 1) aside else 1
    val dj = if (k == 0) 0 else if (k == 1) 1 - aside else 1
    val u = a - di + k * 0.2113249
    val v = b - dj + k * 0.2113249
    val f = 0.5 - u * u - v * v
    if (f <= 0) continue
    val h = (knot(i + di, j + dj) * 8).toInt() * 2
    val q = f * f
    n += q * q * (LEAN[h] * u + LEAN[h + 1] * v)
  }
  return 62 * n
}

/** The radius of the earth as light sees it, bent by the air. */
private const val EARTH = 6371000 / 0.87

/** What the ground is painted with. */
internal enum class Tone {
  SnowLit,
  SnowHalf,
  SnowShade,
  SnowDeep,
  RockLit,
  RockShade,
  GrassLit,
  GrassShade,
  WoodLit,
  WoodShade,
  IceLit,
  IceShade,
  WaterLit,
  WaterShade,
  Far,
  Mist,
  TownLit,
  TownShade,
  SandLit,
  SandShade,
  SeaShallow,
  Sea,
  SeaDeep,
  SeaFar,
  Foam,
  Glint,
}

/** A colour for each [Tone]. */
internal class Tones(private val all: IntArray) {
  operator fun get(tone: Tone): Int = all[tone.ordinal]
}

internal class Lighting(
  val tones: Tones,
  /** How much of the light comes from the right, 0 to 1. */
  val right: Double,
  /** 0: no sun, the sky alone; 1: full sun. */
  val sun: Double,
  /** The altitude above which a low sun still reaches; 0 everywhere. */
  val sunAboveM: Double,
  /** The altitude the snow starts from; null when there is none. */
  val snowFromM: Double?,
  val haze: Double,
  val mist: Double,
  /** Where the light stands over the sea (points), and how much of it the water sends back. */
  val shineX: Double,
  val shine: Double,
)

/**
 * What changes for a place seen from the air, in clear weather ([reach]: the metres its air takes to hide two thirds of what is behind). Its lakes are
 * ruffled by the wind and its woods as dark close by as far away. [crags]: how much its rock shows the beds it is made of, 0 to 1.
 */
internal class FromAir(val reach: Double, val crags: Double = 0.0)

/** What is kept of each piece of a pixel, a byte each. On land, then at sea. */
private const val LAND = 18
private const val A = 0
private const val B = 1
private const val SHADE = 2
private const val PATCH = 3
private const val WIDE = 4
private const val ROCK = 5
private const val HOLD = 6
private const val TOWN = 7
private const val SAND = 8
private const val ICE = 9
private const val WOOD = 10
private const val NEEDLE = 11
private const val WET = 12
private const val HAZE = 13
private const val FAR = 14
private const val HIGH = 15
private const val LOW = 16
private const val COVER = 17

private const val SEA1 = 0
private const val SEA2 = 1
private const val SEA3 = 2
private const val DARK = 3
private const val PALE = 4
private const val GLITTER = 5
private const val FOAM = 6
private const val POND = 7

private fun byte(x: Double): Byte = (if (x <= 0) 0 else if (x >= 1) 255 else (x * 255 + 0.5).toInt()).toByte()

/** A cell read between its four neighbours. */
private class Cell {
  private var at = 0
  private var beside = 0
  private var w00 = 0.0
  private var w01 = 0.0
  private var w10 = 0.0
  private var w11 = 0.0

  fun set(under: Int, next: Int, fu: Double, fv: Double) {
    at = under
    beside = next
    w00 = (1 - fu) * (1 - fv)
    w01 = (1 - fu) * fv
    w10 = fu * (1 - fv)
    w11 = fu * fv
  }

  fun read(q: ByteArray?): Double =
    if (q == null) 0.0
    else (q[at].toInt() and 0xff) * w00 + (q[at + 1].toInt() and 0xff) * w01 + (q[beside].toInt() and 0xff) * w10 + (q[beside + 1].toInt() and 0xff) * w11
}

/**
 * The pieces of the columns [from] until [until] of a picture, from the farthest to the nearest: a pixel has one, or two on an edge.
 * [at]: the pixel of each piece, below zero (its inverse) when it is water; [of]: what is kept of it, [LAND] bytes each.
 */
private class Strip(val from: Int, val until: Int) {
  var count = 0
  var at = IntArray(0)
  var of = ByteArray(0)

  fun make(room: Int) {
    at = at.copyOf(room)
    of = of.copyOf(room * LAND)
  }
}

/** The pieces of a place at a size, in strips that are worked out at once. */
internal class Ground private constructor(val width: Int, val height: Int, private val strips: List<Strip>, private val air: FromAir?, val aside: Double) {
  companion object {
    /** Enough of them for the quick cores of a phone to do the most. */
    private const val STRIPS = 24

    /** Long: a good part of a second on a phone. [aside]: how far to the right of the middle of the drawing the picture is (points). */
    fun of(m: Panorama, width: Int, height: Int, air: FromAir? = null, aside: Double = 0.0): Ground {
      val s = height / HEIGHT
      val left = width / s / 2 - m.width / 2 - aside
      // The top of each plane in each column (pixels).
      val tops =
        m.planes.map { p ->
          FloatArray(width) { x ->
            val i = ((x + 0.5) / s - left) / m.ridgeStep - p.i0
            if (i < 0 || i >= p.ridge.size - 1) 1e6f
            else {
              val n = i.toInt()
              ((m.eyeY - lerp(p.ridge[n].toDouble(), p.ridge[n + 1].toDouble(), i - n)) * s).toFloat()
            }
          }
        }
      val strips = List(STRIPS) { Strip(width * it / STRIPS, width * (it + 1) / STRIPS) }
      each(strips) { piecesOf(m, it, tops, width, height, s, left, air) }
      return Ground(width, height, strips, air, aside)
    }

    private fun each(strips: List<Strip>, work: (Strip) -> Unit) = IntStream.range(0, strips.size).parallel().forEach { work(strips[it]) }
  }

  /** The pixels of the ground at an hour (ARGB, not premultiplied), see-through above the ridges. */
  fun coloured(m: Panorama, o: Lighting): IntArray {
    val px = IntArray(width * height)
    val ink = Inks(o)
    each(strips) { colour(m, o, ink, it, px) }
    return px
  }

  /** The pixels of the water in a picture ([coloured]) this wide and high, whatever stands over it. */
  fun water(): BooleanArray {
    val out = BooleanArray(width * height)
    for (strip in strips) for (n in 0 until strip.count) if (strip.at[n] < 0) out[strip.at[n].inv()] = true
    return out
  }

  private fun colour(m: Panorama, o: Lighting, ink: Inks, strip: Strip, px: IntArray) {
    val s = height / HEIGHT
    val left = width / s / 2 - m.width / 2 - aside
    val of = strip.of
    val c = Mixed(ink.woodShade)
    fun part(e: Int) = of[e].toInt() and 0xff
    val crags = air?.crags ?: 0.0
    /** The light on the water, in strokes that lie flat. */
    fun glint(e: Int, pixel: Int) {
      if (o.shine <= 0) return
      val down = pixel / width / s - m.eyeY
      val d = ((pixel % width + 0.5) / s - left - o.shineX) / (26 + 60 * clamp(down / 200))
      if (d > -2.4 && d < 2.4) c.to(ink.glint, clamp(o.shine * part(e + GLITTER) / 191 * exp(-d * d)))
    }
    for (n in 0 until strip.count) {
      val e = n * LAND
      val cover = part(e + COVER)
      // A ridge that only grazes the pixel leaves it as it is.
      if (cover == 0) continue
      val water = strip.at[n] < 0
      val pixel = if (water) strip.at[n].inv() else strip.at[n]
      val z = part(e + HIGH) * 16 + part(e + LOW) / 15.9
      if (water) {
        if (part(e + POND) != 0 && air != null) {
          c.set(ink.waterShade)
          c.to(ink.waterLit, part(e + SEA1) / 255.0)
          c.to(ink.waterShade, part(e + DARK) / 255.0)
          c.to(ink.waterLit, part(e + PALE) / 255.0)
          glint(e, pixel)
        } else if (part(e + POND) != 0) {
          c.set(ink.waterShade)
          c.to(ink.waterLit, 0.5)
          // A lake that the snow has gone well below is frozen, and white like the rest.
          if (o.snowFromM != null) {
            val frozen = 0.86 * soft(150.0, 500.0, z - o.snowFromM)
            val lit = if (o.sunAboveM != 0.0) soft(o.sunAboveM - 130, o.sunAboveM + 130, z) else 1.0
            c.to(ink.snowShade, frozen)
            c.to(ink.snowHalf, frozen * lit)
          }
        } else {
          c.set(ink.seaShallow)
          c.to(ink.sea, part(e + SEA1) / 255.0)
          c.to(ink.seaDeep, part(e + SEA2) / 255.0)
          c.to(ink.seaFar, part(e + SEA3) / 255.0)
          c.to(ink.seaDeep, part(e + DARK) / 255.0)
          c.to(ink.seaFar, part(e + PALE) / 255.0)
          glint(e, pixel)
          c.to(ink.foam, part(e + FOAM) / 255.0)
        }
      } else {
        val reach = if (o.sunAboveM != 0.0) soft(o.sunAboveM - 130, o.sunAboveM + 130, z) else 1.0
        val l = ((part(e + A) + (part(e + B) - part(e + A)) * o.right) * reach * o.sun + 0.5).toInt()
        val lit = ink.lits[l]
        val full = ink.fulls[l]
        val hollow = 1 - part(e + SHADE) / 255.0
        val wide = part(e + WIDE) / 255.0 - 0.5
        val hold = if (o.snowFromM == null) 0.0 else soft(o.snowFromM - 90, o.snowFromM + 90, z + 160 * wide) * part(e + HOLD) / 255
        if (hold < 0.99) {
          val rock = part(e + ROCK) / 255.0
          val town = part(e + TOWN) / 255.0
          val sand = part(e + SAND) / 255.0
          val ice = part(e + ICE) / 255.0
          val wood = part(e + WOOD) / 255.0
          c.lay(ink.grassShade, 0.45 * hollow, ink.grassLit, lit * clamp(0.42 + 0.58 * full + part(e + PATCH) / 255.0 - 0.5), 1.0)
          if (rock > 0) {
            var on = lit * (0.3 + 0.7 * full)
            if (crags > 0) {
              val bed = crags * (part(e + NEEDLE) / 255.0 - 0.5)
              on = clamp(on * (1 + 0.5 * bed) + 0.34 * bed)
            }
            c.lay(ink.rockShade, 0.4 * hollow, ink.rockLit, on, rock)
          }
          if (sand > 0) c.lay(ink.sandShade, 0.0, ink.sandLit, lit * (0.55 + 0.45 * full) * clamp(1 + 0.35 * wide), sand)
          if (town > 0) c.lay(ink.townShade, 0.0, ink.townLit, lit * (0.82 + 0.18 * full), town)
          if (ice > 0) c.lay(ink.iceShade, 0.0, ink.iceLit, lit * (0.5 + 0.5 * full), ice)
          if (wood > 0) c.lay(ink.woodShade, 0.0, ink.woodLit, clamp(0.75 * lit * (0.4 + 0.6 * full) + 0.6 * (part(e + NEEDLE) / 255.0 - 0.5)), wood)
          val wet = part(e + WET)
          if (wet != 0) c.to(ink.sandShade, wet / 255.0)
        }
        if (hold > 0) {
          val r = c.r
          val g = c.g
          val b = c.b
          c.set(ink.snowDeep)
          c.to(ink.snowShade, 1 - hollow)
          c.to(ink.snowHalf, lit)
          c.to(ink.snowLit, full)
          c.r = r + (c.r - r) * hold
          c.g = g + (c.g - g) * hold
          c.b = b + (c.b - b) * hold
        }
      }
      c.to(ink.far, ink.hazes[part(e + HAZE)])
      val far = part(e + FAR)
      if (o.mist > 0 && far != 0) c.to(ink.mist, clamp(o.mist * soft(m.lowM + 420, m.lowM - 60, z) * far / 255))
      if (cover == 255) {
        px[pixel] = packed(255.0, c.r, c.g, c.b)
        continue
      }
      val old = px[pixel]
      val share = cover / 255.0
      val under = (old ushr 24) / 255.0 * (1 - share)
      val sum = share + under
      px[pixel] = packed(sum * 255, (c.r * share + red(old) * under) / sum, (c.g * share + green(old) * under) / sum, (c.b * share + blue(old) * under) / sum)
    }
  }
}

private fun packed(a: Double, r: Double, g: Double, b: Double): Int = ((a + 0.5).toInt() shl 24) or ((r + 0.5).toInt() shl 16) or ((g + 0.5).toInt() shl 8) or (b + 0.5).toInt()

/** The colours of an hour as numbers, and how the light goes from a graze to the full sun. */
private class Inks(o: Lighting) {
  private val all = Tone.entries.map { o.tones[it].let { c -> doubleArrayOf(red(c).toDouble(), green(c).toDouble(), blue(c).toDouble()) } }

  private fun of(tone: Tone) = all[tone.ordinal]

  val snowLit = of(Tone.SnowLit)
  val snowHalf = of(Tone.SnowHalf)
  val snowShade = of(Tone.SnowShade)
  val snowDeep = of(Tone.SnowDeep)
  val rockLit = of(Tone.RockLit)
  val rockShade = of(Tone.RockShade)
  val grassLit = of(Tone.GrassLit)
  val grassShade = of(Tone.GrassShade)
  val woodLit = of(Tone.WoodLit)
  val woodShade = of(Tone.WoodShade)
  val iceLit = of(Tone.IceLit)
  val iceShade = of(Tone.IceShade)
  val waterLit = of(Tone.WaterLit)
  val waterShade = of(Tone.WaterShade)
  val far = of(Tone.Far)
  val mist = of(Tone.Mist)
  val townLit = of(Tone.TownLit)
  val townShade = of(Tone.TownShade)
  val sandLit = of(Tone.SandLit)
  val sandShade = of(Tone.SandShade)
  val seaShallow = of(Tone.SeaShallow)
  val sea = of(Tone.Sea)
  val seaDeep = of(Tone.SeaDeep)
  val seaFar = of(Tone.SeaFar)
  val foam = of(Tone.Foam)
  val glint = of(Tone.Glint)
  val lits = DoubleArray(256) { soft(0.05, 0.3, it / 255.0) }
  val fulls = DoubleArray(256) { soft(0.4, 0.92, it / 255.0) }
  val hazes = DoubleArray(256) { clamp(o.haze * it / 255) }
}

/** The colour of a pixel while its materials are laid. */
private class Mixed(private val woodShade: DoubleArray) {
  var r = 0.0
  var g = 0.0
  var b = 0.0

  fun set(c: DoubleArray) {
    r = c[0]
    g = c[1]
    b = c[2]
  }

  fun to(c: DoubleArray, s: Double) {
    r += (c[0] - r) * s
    g += (c[1] - g) * s
    b += (c[2] - b) * s
  }

  /** Lays a material over what is there: its colour in the shade, towards wood in the deepest of it, then in the light. */
  fun lay(dark: DoubleArray, deep: Double, light: DoubleArray, l: Double, s: Double) {
    val k = 1 - deep
    val n = 1 - l
    r += ((dark[0] * k + woodShade[0] * deep) * n + light[0] * l - r) * s
    g += ((dark[1] * k + woodShade[1] * deep) * n + light[1] * l - g) * s
    b += ((dark[2] * k + woodShade[2] * deep) * n + light[2] * l - b) * s
  }
}

private fun piecesOf(m: Panorama, strip: Strip, tops: List<FloatArray>, width: Int, height: Int, s: Double, left: Double, air: FromAir?) {
  var room = ceil((strip.until - strip.from) * height * 1.1).toInt() + 2
  strip.make(room)
  val cell = Cell()
  for (k in m.planes.indices.reversed()) {
    val p = m.planes[k]
    val rows = p.rows
    val fz = p[Field.Z]
    val fd = p[Field.D]
    val fa = p[Field.A]
    val fb = p[Field.B]
    val fSky = p[Field.Sky]
    val fWood = p[Field.Wood]
    val fRock = p[Field.Rock]
    val fIce = p[Field.Ice]
    val fWater = p[Field.Water]
    val fSteep = p[Field.Steep]
    val fTown = p[Field.Town]
    val fSand = p[Field.Sand]
    val fShore = p[Field.Shore]
    for (x in strip.from until strip.until) {
      val top = tops[k][x].toDouble()
      if (top >= height) continue
      // The nearest plane that hides a pixel whole.
      var floor = height
      for (n in 0 until k) floor = min(floor, ceil(tops[n][x]).toInt())
      val across = (x + 0.5) / s - left
      val u = clamp(across / m.faceStep - p.j0, 0.0, p.columns - 1.001)
      val column = u.toInt()
      val under = column * rows
      for (y in max(0, floor(top).toInt()) until floor) {
        val up = m.eyeY - (y + 0.5) / s
        val row = (up - m.lowest) / m.faceStep - p.r0
        if (row < -2) break
        val v = clamp(row, 0.0, rows - 1.001)
        val e = v.toInt()
        cell.set(under + e, under + rows + e, u - column, v - e)
        if (strip.count + 2 > room) {
          room = ceil(room * 1.3).toInt()
          strip.make(room)
        }
        val at = strip.at
        val of = strip.of
        val cover = clamp(y + 1 - top)
        val pixel = y * width + x
        val km = 0.04 * exp(cell.read(fd) / 25)
        val water = cell.read(fWater) / Full.WATER
        val z = cell.read(fz) * p.zStep
        val haze = byte(if (air != null) 0.98 * (1 - exp(-max(0.0, km * 1000 - 250) / air.reach)) else 1 - exp(-max(0.0, km - 0.8) / 14))
        val far = byte(soft(1.5, 7.0, km))
        val high = min(255.0, z / 16).toInt().toByte()
        val low = (z % 16 * 15.9).toInt().toByte()
        val wet = if (m.sea) soft(0.35, 0.65, water) else 0.0
        if (wet < 0.99) {
          val o = strip.count * LAND
          val forest = cell.read(fWood) / Full.COVER
          val steep = cell.read(fSteep) / Full.STEEP
          val bare = cell.read(fRock) / Full.COVER
          val sand = cell.read(fSand) / Full.COVER
          val wide = grain(across * 0.05, up * 0.13) - 0.5
          val patch = grain(across * 0.017 + 7, up * 0.05) - 0.5
          val close = if (m.rocks) 1.0 else soft(0.5, 1.3, km)
          var rock = 0.0
          var wall = 0.0
          if (close > 0 && (bare > 0.1 || steep > 0.2)) {
            // Ledges and gullies: the edge of the rock is never a smooth line.
            val jag = 0.34 * flow(across * 0.045, up * 0.085) + 0.26 * flow(across * 0.13 + 9, up * 0.2) + 0.14 * flow(across * 0.36 + 3, up * 0.5)
            rock = max(soft(0.42, 0.56, bare + 0.45 * jag), soft(0.6, 0.72, steep + 0.4 * jag)) * close
            wall = soft(0.62, 0.72, steep + 0.42 * jag + 0.16 * flow(across * 0.21 + 0.1 * up, up * 0.07 - 0.05 * across) - 0.05) * close
          }
          val streets = cell.read(fTown) / Full.COVER
          val town = soft(0.35, 0.65, streets) * 0.92 * (1 - rock)
          var needle = 0.0
          var wood = 0.0
          val crags = air != null && air.crags > 0
          // The beds of a cliff lie flat, a little wavy.
          if (crags && rock > 0.05) needle = 0.5 * (0.62 * flow(across * 0.035 + 5, up * 0.3 + 0.7 * flow(across * 0.021, up * 0.03)) + 0.38 * flow(across * 0.24 + 2, up * 0.13))
          if (forest > 0.1 && !(crags && rock > 0.5)) {
            needle = (grain(across * 0.9, up * 0.55) - 0.5) * soft(0.4, 1.0, km)
            // Close by, the trees stand one by one and their own shade is drawn: the ground under them is only a little darker.
            wood = soft(0.35, 0.6, forest + needle * 0.3) * if (air != null) 1.0 else lerp(0.6, 1.0, soft(0.2, 0.8, km))
          }
          at[strip.count++] = pixel
          of[o + A] = byte(cell.read(fa) / Full.LIGHT)
          of[o + B] = byte(cell.read(fb) / Full.LIGHT)
          of[o + SHADE] = byte(soft(0.4, 0.95, cell.read(fSky) / Full.SKY))
          of[o + PATCH] = byte(0.5 + 0.22 * wide + 0.3 * patch)
          of[o + WIDE] = byte(0.5 + wide)
          of[o + ROCK] = byte(rock)
          // Snow holds everywhere but on the walls and in the woods.
          of[o + HOLD] = byte((1 - 0.86 * wall) * (1 - lerp(0.25, 0.74, soft(0.35, 2.2, km)) * soft(0.35, 0.6, forest)))
          of[o + TOWN] = byte(town)
          // Under the edge of the streets, the sand goes on.
          of[o + SAND] = byte(soft(0.25, 0.6, sand / max(0.2, 1 - streets)))
          of[o + ICE] = byte(soft(0.3, 0.7, cell.read(fIce) / Full.ICE))
          of[o + WOOD] = byte(wood)
          of[o + NEEDLE] = byte(0.5 + needle)
          var damp = 0.0
          if (fShore != null && sand > 0.1) {
            val q = cell.read(fShore) - 128
            if (q < 0) damp = 0.55 * (1 - soft(2.0, 9.0, 3 * (exp(-q / 17) - 1))) * soft(0.2, 0.6, sand)
          }
          of[o + WET] = byte(damp)
          of[o + HAZE] = haze
          of[o + FAR] = far
          of[o + HIGH] = high
          of[o + LOW] = low
          of[o + COVER] = byte(cover)
        }
        if (wet > 0.01 || (!m.sea && water > 0.3)) {
          val o = strip.count * LAND
          at[strip.count++] = pixel.inv()
          of[o + HAZE] = haze
          of[o + FAR] = far
          of[o + HIGH] = high
          of[o + LOW] = low
          of[o + POND] = if (m.sea) 0 else 255.toByte()
          if (!m.sea) {
            of[o + COVER] = byte(cover * soft(0.35, 0.65, water))
            if (air == null) continue
            val over = max(20.0, m.eyeM - z)
            val away = over / max(0.0008, tan(-up / m.pxPerDeg * 0.0174533))
            var chop = 0.0
            var swell = 0.0
            ripples((across - m.width / 2) / 57.3 / m.pxPerDeg * away, away, over * 13, away * 13 / 57.3 / m.pxPerDeg) { small, large ->
              chop = small
              swell = large
            }
            val both = 0.8 * (0.5 * swell + 0.5 * chop) * (1 - 0.8 * soft(5.0, 22.0, away / over))
            of[o + SEA1] = byte(0.25 + 0.6 * soft(0.2, 6.0, km))
            of[o + DARK] = byte(both)
            of[o + PALE] = byte(-both)
            of[o + GLITTER] = byte(0.75 * (soft(0.02, 0.3, chop + 0.5 * swell) * 1.1 + 0.18))
            continue
          }
          of[o + COVER] = byte(if (wet < 0.99) cover * wet else cover)
          val q = cell.read(fShore) - 128
          val out = sign(q) * 3 * (exp(abs(q) / 17) - 1)
          // Waves of a size that fits the distance: metres on the water, a few points on the drawing.
          val tilt = max(0.0001, tan(-up / m.pxPerDeg * 0.0174533))
          val away = ((tilt - sqrt(max(0.0, tilt * tilt - 2 * m.eyeM / EARTH))) * EARTH).let { min(40000.0, if (it == 0.0) 40000.0 else it) }
          val line = 55 * ln(away / 40)
          val east = (across - m.width / 2) / 57.3 / m.pxPerDeg * away
          var chop = 0.0
          var swell = 0.0
          ripples(east, away, m.eyeM * 16, away * 16 / 57.3 / m.pxPerDeg) { small, large ->
            chop = small
            swell = large
          }
          val depth = out * (1 + 0.3 * flow(across * 0.012 + 3, line * 0.16))
          val both = (0.5 * swell + 0.5 * chop) * if (air == null) 1.0 else 1 - 0.8 * soft(5.0, 22.0, away / m.eyeM)
          of[o + SEA1] = byte(soft(6.0, 90.0, depth))
          of[o + SEA2] = byte(soft(70.0, 420.0, depth))
          of[o + SEA3] = byte(0.75 * soft(1.0, 22.0, km))
          of[o + DARK] = byte(both * (1 - 0.7 * soft(3.0, 15.0, km)) * soft(5.0, 80.0, out))
          of[o + PALE] = byte(-both * (1 - 0.6 * soft(3.0, 15.0, km)))
          of[o + GLITTER] = byte(0.75 * (soft(0.02, 0.3, chop + 0.5 * swell) * 1.1 + 0.18))
          // Close by, the foam moves: `Surf.kt` draws it.
          of[o + FOAM] = byte(0.8 * (1 - soft(1.5, 4.2, abs(out - 1.5))) * soft(1.7, 2.6, km))
        }
      }
    }
  }
}

/** [give]s the small waves then the large ones, -0.5 to 0.5, at a point [east] and [away] (m) of the eye, where a small one is [wide] metres; [reach]: what the eye sees them from, in waves. */
private inline fun ripples(east: Double, away: Double, reach: Double, wide: Double, give: (Double, Double) -> Unit) {
  val size = log2(wide)
  val l0 = floor(size)
  val lf = size - l0
  // Beyond this distance a wave as long as it is wide would be thinner than two points: it is drawn longer and longer.
  val long = reach / 1.5
  val deep = if (away < long) away else long * (1 + ln(away / long))
  val chop = lerp(wavelet(east, deep, l0, l0 * 7), wavelet(east, deep, l0 + 1, l0 * 7 + 7), lf) * 0.5
  val swell = lerp(wavelet(east, deep, l0 + 2, l0 * 5), wavelet(east, deep, l0 + 3, l0 * 5 + 5), lf) * 0.5
  give(chop, swell)
}

private fun wavelet(east: Double, out: Double, l: Double, n: Double): Double = 2.0.pow(l).let { flow(east / it + n, out / (it * 1.5) + n * 3) }
