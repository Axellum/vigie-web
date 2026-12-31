package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * What the made-up towns are drawn with: a colour as the hour and the distance show it, trees, houses, lamps, smoke, birds. Everything is
 * drawn here for the app; nothing is copied from a picture or a map.
 */

internal enum class Season {
  WINTER,
  SPRING,
  SUMMER,
  AUTUMN;

  companion object {
    /** [month]: 1 to 12. The trees are bare from December to March. */
    fun of(month: Int): Season =
      when (month) {
        in 4..5 -> SPRING
        in 6..9 -> SUMMER
        in 10..11 -> AUTUMN
        else -> WINTER
      }
  }
}

/** What a town needs of an hour. [side]: the side the light comes from, 1 the right, -1 the left; [white]: snow on the ground; [covered]: words are over the sky. */
internal class TownHour(val w: Double, val sky: SkyColours, val hills: MountainColours, moment: Moment, val season: Season, val white: Boolean, val covered: Boolean) {
  val light = moment.light
  val weather = moment.weather
  val side = if ((if (light.night > 0.5) moment.moon.azimuth else moment.sun.azimuth) > 180) 1 else -1

  /** How much the windows and the lamps are lit. */
  val lit = clamp(light.night * 1.15 + light.grey * 0.4 + light.gold * 0.5)
  val dry
    get() = weather.rain == 0.0 && weather.snow == 0.0

  private val dusky = mix(hills.dark, hills.forest1, 0.32)
  private val deep = mix(hills.dark, hills.snow4, 0.45)

  /** A colour ([rgb]) seen at this hour; [far]: 0 close to, 1 lost in the mist. */
  fun tint(rgb: Int, far: Double = 0.0): Int {
    val night = mix(ink(rgb), dusky, light.night * 0.82)
    val warm = mix(mix(night, hills.meadow1, 0.34 * light.gold), hills.snow1, 0.08 * light.gold)
    return mix(mix(warm, hills.mist, 0.05 + 0.12 * light.grey), hills.mist, far)
  }

  /** The same on the side of the light, and in the shade. */
  fun sunny(rgb: Int, far: Double = 0.0): Int = mix(tint(rgb, far), sky.glow, (0.1 * light.day + 0.34 * light.gold) * (1 - light.grey) * (1 - far * 0.6))

  fun shady(rgb: Int, far: Double = 0.0): Int = mix(tint(rgb, far), deep, 0.36 * (1 - far * 0.7))

  /** A window, lit or not: its number [k] and the [share] of them that are. */
  fun pane(k: Int, far: Double = 0.0, share: Double = 0.55): Int {
    val off = mix(tint(0x45576a, far), sky.horizon, 0.16 * light.day)
    return if (chance(k, 77) < share) mix(off, mix(sky.window, hills.mist, far * 0.35), lit) else off
  }
}

/** A warm light: the colour of the windows drawn towards orange, else it greys on the blue of the night. */
internal fun Pen.warmth(x: Double, y: Double, r: Double, colour: Int, a: Double) = glow(x, y, r, mix(colour, ink(0xe8791c), 0.62), a * 0.95)

/** A band of mist. */
internal fun Pen.mistBand(h: TownHour, y0: Double, y1: Double, a: Double) {
  val mist = h.hills.mist
  fillStyle(fall(y0, y1, Stop(0.0, alpha(mist, 0.0)), Stop(0.55, alpha(mist, a)), Stop(1.0, alpha(mist, 0.0))))
  fillRect(-5.0, y0, h.w + 10, y1 - y0)
}

/** An oval turned by [angle], in radians. */
internal fun Pen.leaning(x: Double, y: Double, a: Double, b: Double, angle: Double) {
  canvas.save()
  translate(x, y)
  rotate(angle)
  ellipse(0.0, 0.0, a, b)
  canvas.restore()
}

/** The hills of the distance, in [rows] rows. */
internal fun drawHills(g: Pen, h: TownHour, base: Double, tall: Double, seed: Int, rows: Int) {
  val hills = h.hills
  for (i in 0 until rows) {
    val f = i / max(1.0, rows - 1.0)
    val y = base + i * 13
    val colour = mix(mix(hills.far, hills.forest1, 0.18 + 0.5 * f), hills.mist, 0.5 - 0.28 * f)
    g.fillStyle(fall(y - tall, y + 34, Stop(0.0, colour), Stop(1.0, mix(colour, hills.mist, 0.75))))
    g.ground(h.w, 4.0) { y - tall * (1 - 0.42 * f) * (0.5 + 0.5 * noise(it / (190 - 40 * i) + 3.7 * i, seed + i)) - 3 * noise(it / 31, seed + 9 + i) }
  }
}

private val AUTUMN_LEAVES = intArrayOf(0xd08a3c, 0xb8622f, 0xc9a13e)

private class Leaf(val x: Double, val y: Double, val r: Double, val sun: Double)

/** A tree [tall] points high, its leaves of the season, or its branches in winter; [dark]: against the light, before the eye. */
internal fun drawLeafy(g: Pen, h: TownHour, x: Double, y: Double, tall: Double, seed: Int, leaf: Int, far: Double = 0.0, dark: Boolean = false) {
  val hills = h.hills
  val bare = h.season == Season.WINTER
  fun branch(x0: Double, y0: Double, length: Double, a: Double, thick: Double, n: Int, i: Int) {
    val x1 = x0 + cos(a) * length
    val y1 = y0 + sin(a) * length
    g.lineWidth = thick
    g.beginPath()
    g.moveTo(x0, y0)
    g.quadraticCurveTo(x0 + cos(a - 0.14) * length * 0.5, y0 + sin(a - 0.14) * length * 0.5, x1, y1)
    g.stroke()
    if (n == 0) return
    val forks = if (n > 3) 3 else 2
    for (j in 0 until forks)
      branch(
        x1,
        y1,
        length * (0.66 + 0.18 * chance(i * 5 + j, seed)),
        a + (j - (forks - 1) / 2.0) * 0.66 + (chance(i + j * 3, seed + 2) - 0.5) * 0.36,
        thick * 0.63,
        n - 1,
        i * 3 + j + 1,
      )
  }
  g.strokeStyle(if (dark) mix(hills.dark, hills.forest2, 0.12) else mix(h.tint(0x4d3f38, far), hills.dark, 0.25))
  g.roundCaps()
  branch(x, y, tall * 0.3, -PI / 2 + 0.04, max(0.8, tall * 0.052), if (!bare) 2 else if (tall > 50) 6 else 4, 1)
  if (bare) return
  val colour = if (h.season == Season.AUTUMN) AUTUMN_LEAVES[floor(chance(seed, 4) * 3).toInt()] else leaf
  val next = Seeded(seed * 31 + 7)
  val rx = tall * 0.36
  val ry = tall * 0.31
  val cy = y - tall * 0.64
  val low = if (dark) mix(hills.dark, h.tint(colour), 0.13) else mix(h.shady(colour, far), hills.dark, 0.26 * (1 - far))
  val high = if (dark) mix(hills.dark, h.sunny(colour), if (h.season == Season.AUTUMN) 0.78 else 0.42) else h.sunny(colour, far)
  if (tall > 100) {
    // A great tree: tufts of leaves, each paler above, and the sky between them.
    val tufts =
      List(17) { i ->
          val a = i * 2.4
          val q = sqrt((i + 0.4) / 17)
          Leaf(x + cos(a) * q * rx * 0.86, cy + sin(a) * q * ry * 0.84 - (i % 3) * 2, tall * (0.085 + 0.045 * chance(i, seed)), 0.0)
        }
        .sortedBy { it.y }
    for (tuft in tufts)
      List(95) {
          val a = TAU * next()
          val q = next().pow(0.42)
          Leaf(tuft.x + cos(a) * q * tuft.r * 1.32, tuft.y + sin(a) * q * tuft.r, tall * (0.0085 + 0.011 * next()), h.side * cos(a) * q * 0.5 - sin(a) * q + (next() - 0.5) * 0.7)
        }
        .sortedBy { it.sun }
        .forEach {
          g.fillStyle(mix(low, high, 0.32 + 0.5 * it.sun - 0.12 * ((it.y - cy) / ry)))
          g.leaning(it.x, it.y, it.r * 1.5, it.r, it.x + it.y)
        }
    return
  }
  List(if (tall > 60) 150 else if (tall > 26) 70 else 26) {
      val a = TAU * next()
      val r = sqrt(next())
      val dx = cos(a) * r
      val dy = sin(a) * r
      Leaf(x + dx * rx, cy + dy * ry, tall * 0.062 * (0.7 + 0.9 * next()), h.side * dx * 0.75 - dy * 0.85 + (next() - 0.5) * 0.5)
    }
    .sortedBy { it.sun }
    .forEach { g.disc(it.x, it.y, it.r, mix(low, high, clamp(0.45 + 0.5 * it.sun) * 0.95)) }
}

/** A hedge along a [line], or the edge of a far wood; [gaps]: under this of its noise there is none. */
internal fun drawHedge(g: Pen, h: TownHour, far: Double, tall: Double, seed: Int, step: Double = 5.0, gaps: Double = -0.35, line: (Double) -> Double) {
  val next = Seeded(seed)
  val leaf = if (h.season == Season.AUTUMN) 0xa87a45 else if (h.season == Season.WINTER) 0x7d7468 else 0x57855a
  val low = mix(h.shady(leaf, far), h.hills.dark, 0.12 * (1 - far))
  val high = h.sunny(leaf, far)
  var x = -6.0
  while (x < h.w + 6) {
    val t = tall * (0.55 + 0.8 * next())
    val v = next()
    if (noise(x / 48, seed + 5) >= gaps) {
      val y = line(x)
      g.disc(x, y - t * 0.45, t * 0.62, low)
      g.disc(x + h.side * t * 0.16, y - t * 0.6, t * 0.42, alpha(high, 0.55 + 0.3 * v))
    }
    x += step * (0.6 + 0.8 * next())
  }
}

internal const val TILE = 0xc0704f
internal const val SLATE = 0x62707f

/** What a house is made of: its colours, how [long] its long side is for its gable, its [floors], its number [k] and the [share] of its windows that are lit. */
internal class HouseStyle(
  val k: Int,
  val wall: Int,
  val roof: Int,
  val shutters: Int,
  val long: Double = 1.5,
  /** The way its long side goes: 1 to the right, -1 to the left. */
  val towards: Int = 1,
  val floors: Int = 1,
  val chimney: Boolean = true,
  val share: Double = 0.6,
)

/** A house from a corner, the foot of its gable, [s] wide, starting at ([x], [y]). */
internal fun drawCottage(g: Pen, h: TownHour, x: Double, y: Double, s: Double, q: HouseStyle, far: Double = 0.0) {
  val hills = h.hills
  val to = q.towards
  val tall = s * (0.52 + 0.42 * (q.floors - 1))
  val gable = s * 0.42
  val long = s * q.long
  val away = -long * 0.07
  val end = x + to * (s + long)
  val corner = x + to * s
  val middle = x + to * s * 0.5
  // Its long side is in the sun.
  val facing = h.side == to
  val front = if (facing) h.shady(q.wall, far) else h.sunny(q.wall, far)
  val flank = if (facing) h.sunny(q.wall, far) else h.shady(q.wall, far)
  val roof1 = if (h.white) hills.snow1 else h.sunny(q.roof, far)
  val roof2 = if (h.white) hills.snow3 else h.shady(q.roof, far)
  g.fillStyle(flank)
  g.polygon(corner, y, corner, y - tall, end, y - tall + away, end, y + away)
  g.fillStyle(front)
  g.polygon(x, y, x, y - tall, middle, y - tall - gable, corner, y - tall, corner, y)
  val eaves = s * 0.09
  val thick = max(0.7, s * 0.05)
  // The roof: its long side, then the edge over the gable.
  val ridgeEnd = end - to * s * 0.5
  g.fillStyle(if (facing) roof1 else mix(roof1, roof2, 0.7))
  g.polygon(
    middle - to * eaves * 0.4,
    y - tall - gable - thick,
    corner + to * eaves,
    y - tall + eaves * 0.7,
    end + to * eaves,
    y - tall + away + eaves * 0.7,
    ridgeEnd,
    y - tall - gable + away - thick,
  )
  if (!h.white && s > 20) {
    g.strokeStyle(alpha(roof2, 0.28))
    g.lineWidth = 0.5
    g.beginPath()
    for (u in ROWS) {
      g.moveTo(lerp(middle, corner, u), lerp(y - tall - gable, y - tall + eaves * 0.7, u))
      g.lineTo(lerp(ridgeEnd, end, u), lerp(y - tall - gable + away, y - tall + away + eaves * 0.7, u))
    }
    g.stroke()
  }
  g.strokeStyle(if (h.white) hills.snow2 else mix(roof1, roof2, if (facing) 0.75 else 0.2))
  g.lineWidth = thick * 1.7
  g.roundCaps(false)
  g.roundJoins()
  g.beginPath()
  g.moveTo(x - to * eaves, y - tall + eaves * 0.7)
  g.lineTo(middle, y - tall - gable - thick * 0.4)
  g.lineTo(corner + to * eaves, y - tall + eaves * 0.7)
  g.stroke()
  if (q.chimney) {
    val cx = lerp(middle, ridgeEnd, 0.78)
    val cy = y - tall - gable + away * 0.7
    g.fillStyle(mix(front, hills.dark, 0.18))
    g.fillRect(cx - s * 0.07, cy - s * 0.2, s * 0.14, s * 0.26)
    g.fillStyle(if (h.white) hills.snow1 else roof2)
    g.fillRect(cx - s * 0.09, cy - s * 0.23, s * 0.18, s * 0.045)
  }
  val shutters = h.tint(q.shutters, far)
  val slope = away / (to * long)
  val wide = s * 0.12
  val high = s * 0.2
  fun window(at: Double, top: Double, i: Int, slope: Double) {
    val fy = top + slope * (at - corner)
    g.fillStyle(h.pane(q.k * 13 + i, far, q.share))
    g.fillRect(at - wide / 2, fy, wide, high)
    if (s <= 13) return
    g.fillStyle(shutters)
    g.fillRect(at - wide * 1.02, fy, wide * 0.46, high)
    g.fillRect(at + wide * 0.56, fy, wide * 0.46, high)
  }
  val across = max(1, (q.long * 1.7).roundToInt())
  fun place(i: Int) = corner + to * long * ((i + 0.6) / (across + 0.2))
  for (j in 0 until q.floors) {
    val top = y - tall + s * 0.12 + j * s * 0.42
    val ground = j == q.floors - 1
    for (i in 0 until across) if (!ground || i != across / 2) window(place(i), top, j * 9 + i, slope)
    if (ground) {
      val door = place(across / 2)
      g.fillStyle(mix(shutters, hills.dark, 0.25))
      g.fillRect(door - s * 0.075, top + slope * (door - corner), s * 0.15, y - top)
    }
    window(x + to * s * 0.5, top, j * 9 + 7, 0.0)
  }
}

private val ROWS = doubleArrayOf(0.25, 0.5, 0.75)

/** The church of a village, its nave to the left of its pointed steeple. */
internal fun drawVillageChurch(g: Pen, h: TownHour, x: Double, y: Double, s: Double) {
  val hills = h.hills
  val light = h.light
  fun warm(rgb: Int) = mix(mix(mix(ink(rgb), hills.dark, light.night * 0.74), hills.mist, 0.1 + 0.1 * light.grey), hills.snow1, 0.18 * light.gold)
  val wall = if (h.white) warm(0xefe4d2) else h.sunny(0xefe2cc)
  val roofLit = if (h.white) hills.snow1 else h.sunny(TILE)
  val roofShade = if (h.white) mix(hills.snow3, hills.snow2, 0.35) else mix(roofLit, h.shady(TILE), 0.45)
  val glass = warm(0x3f4c5c)
  val slate = warm(0x66717f)
  val facing = h.side == 1
  val wide = s * 0.17
  val body = s * 0.55
  val top = y - body
  fun twoTones(lit: Int, shade: Int, shape: () -> Unit) {
    g.fillStyle(lit)
    g.beginPath()
    shape()
    g.fill()
    g.save()
    g.beginPath()
    g.rect(if (h.side > 0) x - wide * 2 else x, y - s * 1.2, wide * 2, s * 1.3)
    g.clip()
    g.fillStyle(shade)
    g.beginPath()
    shape()
    g.fill()
    g.restore()
  }
  /** An opening, its top round: from [foot] up to [head], [r] half as wide. */
  fun opening(middle: Double, r: Double, foot: Double, head: Double) {
    g.beginPath()
    g.moveTo(middle - r, foot)
    g.lineTo(middle - r, head)
    g.arc(middle, head, r, r, 180.0, 180.0)
    g.lineTo(middle + r, foot)
    g.fill()
  }
  val nave = s * 0.62
  val naveH = s * 0.27
  val start = x - wide * 0.3
  fun along(share: Double) = start - nave * share
  g.fillStyle(mix(wall, hills.dark, if (facing) 0.24 else 0.12))
  g.fillRect(start - nave, y - naveH, nave, naveH)
  g.fillStyle(if (facing) roofShade else mix(roofShade, roofLit, 0.2))
  g.polygon(start, y - naveH * 1.95, along(0.93), y - naveH * 1.95, along(1.06), y - naveH * 0.95, start, y - naveH * 0.95)
  g.fillStyle(mix(glass, h.sky.window, clamp(light.night * 1.15 + light.grey * 0.35 + light.gold * 0.45)))
  for (i in 0..2) opening(along(0.3 + 0.24 * i), s * 0.018, y - naveH * 0.2, y - naveH * 0.6)
  twoTones(wall, mix(wall, hills.dark, 0.34)) { g.rect(x - wide / 2, top, wide, body) }
  g.fillStyle(mix(glass, hills.dark, 0.3))
  opening(x, wide * 0.15, top + s * 0.13, top + s * 0.05)
  g.disc(x, top + s * 0.2, wide * 0.17, mix(wall, WHITE, 0.4))
  g.fillStyle(mix(wall, hills.dark, 0.15))
  g.fillRect(x - wide * 0.58, top - s * 0.012, wide * 1.16, s * 0.024)
  twoTones(slate, mix(slate, hills.dark, 0.4)) {
    g.moveTo(x - wide * 0.62, top)
    g.quadraticCurveTo(x - wide * 0.2, top - s * 0.1, x, top - s * 0.42)
    g.quadraticCurveTo(x + wide * 0.2, top - s * 0.1, x + wide * 0.62, top)
    g.closePath()
  }
}

/** The smoke of a chimney, which the wind lays down; [k]: its number. */
internal fun drawSmoke(g: Pen, h: TownHour, f: Frame, x: Double, y: Double, k: Int, size: Double) {
  val colour = mix(h.hills.mist, WHITE, 0.35 * (1 - h.light.night))
  for (i in 0 until 9) {
    val u = f.ramp(1, i / 9.0 + k * 0.37)
    g.disc(
      x + (8 + 46 * f.gust) * u * u * size + 2 * sin(TAU * (u + k * 0.3)) * u,
      y - 30 * u * size,
      (1.2 + 5 * u) * size,
      alpha(colour, 0.34 * (1 - u) * min(1.0, u * 6)),
    )
  }
}

/** A street lamp [tall] points high; [spread]: how far its light goes. */
internal fun drawLamp(g: Pen, h: TownHour, x: Double, y: Double, tall: Double, colour: Int, spread: Double = 1.0) {
  g.strokeStyle(colour)
  g.lineWidth = max(0.8, tall * 0.028)
  g.roundCaps()
  g.beginPath()
  g.moveTo(x, y)
  g.lineTo(x, y - tall)
  g.stroke()
  g.fillStyle(colour)
  g.fillRect(x - tall * 0.03, y - tall * 0.08, tall * 0.06, tall * 0.08)
  g.fillStyle(mix(colour, h.sky.window, h.lit))
  g.polygon(x - tall * 0.035, y - tall, x - tall * 0.062, y - tall * 1.11, x + tall * 0.062, y - tall * 1.11, x + tall * 0.035, y - tall)
  g.fillStyle(colour)
  g.polygon(x - tall * 0.075, y - tall * 1.11, x, y - tall * 1.17, x + tall * 0.075, y - tall * 1.11)
  if (h.lit > 0.35) g.warmth(x, y - tall * 1.05, tall * 0.62 * spread, h.sky.window, 0.6 * h.lit)
}

/** [count] birds going round, by day and in dry weather only; under the words of a cover. */
internal fun drawBirds(g: Pen, h: TownHour, f: Frame, x: Double, y: Double, count: Int) {
  if (h.light.night > 0.4 || !h.dry || h.weather.fog) return
  val middle = if (h.covered) max(y, 214.0) else y
  g.strokeStyle(alpha(mix(h.hills.dark, h.hills.forest2, 0.4), 0.72))
  g.roundCaps()
  g.lineWidth = 1.1
  for (i in 0 until count) {
    val a = TAU * (f.ramp(1) + i * 0.07)
    val px = x + 34 * sin(a) + 7.5 * chance(i, 3) * i - 7.2 * i
    val py = middle + 9 * cos(a) + 13 * (chance(i, 5) - 0.5) + 2 * i
    val beat = 2.6 + 1.6 * f.wave(5 + i % 3, i * 0.21)
    g.beginPath()
    g.moveTo(px - 4.4, py - beat * 0.5)
    g.quadraticCurveTo(px - 1.76, py - beat, px, py)
    g.quadraticCurveTo(px + 1.76, py - beat, px + 4.4, py - beat * 0.5)
    g.stroke()
  }
}

/** The grass before the eye, which the wind bends. */
internal fun drawBlades(g: Pen, f: Frame, x0: Double, x1: Double, foot: Double, tall: Double, count: Int, seed: Int, colour: Int) {
  g.strokeStyle(colour)
  g.roundCaps()
  for (i in 0 until count) {
    val x = lerp(x0, x1, chance(i, seed))
    val t = tall * (0.45 + 0.75 * chance(i, seed + 1))
    val bend = (0.12 + 0.75 * f.gust) * t * (0.7 + 0.3 * f.wave(1 + i % 2, x / 160)) + (chance(i, seed + 2) - 0.5) * t * 0.5
    g.lineWidth = 0.7 + 0.9 * chance(i, seed + 3)
    g.beginPath()
    g.moveTo(x, foot)
    g.quadraticCurveTo(x + bend * 0.2, foot - t * 0.6, x + bend, foot - t)
    g.stroke()
  }
}
