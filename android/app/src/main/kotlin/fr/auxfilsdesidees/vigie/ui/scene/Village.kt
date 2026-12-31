package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The foreground of a mountain (the site's `village.ts`): the woods of the valley in the mist, the village around its church, and
 * what frames it (firs, a fence, a tree). Composed, never a survey: only the side it stands on is the real one. Its roofs, its ground
 * and its firs are white when the snow comes down to it.
 */

/** The top of the tower of a church; [SWEPT]: a modern one whose roof rises in a curve, without a tower. */
internal enum class Steeple { LANTERN, ONION, POINTED, ROMANESQUE, SWEPT }

/** The houses of a village: a floor of wood over a pale one, walls of stone, the stepped wooden blocks of a resort built high, long low farms. */
internal enum class Houses { WOOD, STONE, TALL, FARM }

/** How the village of a mountain is composed, as in the site's `scenes.ts`. */
internal class VillageStyle(
  /** Where the church stands across the scene, 0 to 1. */
  val church: Double,
  val tower: Steeple,
  val houses: Houses = Houses.WOOD,
  /** How many houses. */
  val count: Int,
  /** The altitude of the village: its roofs are white when the snow comes down to it. */
  val altitudeM: Int,
  /** The church stands on its own hillock. */
  val hillock: Boolean = false,
  /** The tall firs of the edge: how far from it (share of the width), and their height. */
  val firs: List<Pair<Double, Double>> = emptyList(),
  val fence: Boolean = false,
  /** A lake before the village, its middle at this share of the width: iced over when the snow comes down to it. */
  val lake: Double? = null,
  /** A tall tree at this share of the width: bare in winter, in leaf from mid-April to October. */
  val tree: Double? = null,
  /** What the random places of the houses start from. */
  val seed: Int,
)

/** [light]: the side the light comes from, 1 the right, -1 the left; [turned]: the way the houses turn their long side, the same at every hour. */
internal class HouseLook(
  val light: Int,
  val turned: Int,
  /** How many windows are lit, 0 to 1. */
  val lit: Double,
  val dark: Int,
  val wood1: Int,
  val wood2: Int,
  val wall: Int,
  val stone: Int,
  val roofLit: Int,
  val roofShade: Int,
  val pane: Int,
  val lamp: Int,
  val dome: Int,
  val slate: Int,
)

private val WINDOWS = listOf(-0.27 to 0.68, 0.0 to 0.72, 0.27 to 0.68, -0.27 to 0.2, 0.22 to 0.2)

/** A house from the front, [s] wide: a broad roof, a pale ground floor under a floor of wood, or walls of stone. */
internal fun drawHouse(g: Pen, x: Double, y: Double, s: Double, q: HouseLook, k: Int, houses: Houses) {
  if (houses == Houses.TALL) return drawBlock(g, x, y, s, q, k)
  if (houses == Houses.FARM) return drawFarm(g, x, y, s, q, k)
  val stone = houses == Houses.STONE
  val h = s * (if (stone) 0.62 else 0.46)
  val gable = s * (if (stone) 0.36 else 0.27)
  val depth = s * (0.5 + 0.4 * chance(k, 5))
  val facing = q.light == q.turned
  val wood = mix(q.wood1, q.wood2, chance(k, 6))
  val floor = mix(q.wall, wood, if (stone) 0.12 else 0.3 * chance(k, 7))
  val walls = if (stone) mix(q.stone, q.wall, 0.6 * chance(k, 8)) else wood
  // The long side goes away from the light.
  val awayX = -q.turned * depth
  val awayY = -depth * 0.16
  val edge = x - q.turned * (s / 2)
  g.fillStyle(mix(walls, q.dark, if (facing) 0.42 else 0.2))
  g.polygon(edge, y, edge, y - h, edge + awayX, y - h + awayY, edge + awayX, y + awayY)
  fun shaded(colour: Int) = if (facing) colour else mix(colour, q.dark, 0.16)
  g.fillStyle(shaded(walls))
  g.polygon(x - s / 2, y, x - s / 2, y - h, x, y - h - gable, x + s / 2, y - h, x + s / 2, y)
  if (!stone) {
    g.fillStyle(shaded(floor))
    g.fillRect(x - s / 2, y - h * 0.42, s, h * 0.42 + 0.5)
  }
  val eaves = s * 0.1
  val thick = max(0.9, s * 0.065)
  val low = y - h + eaves * 0.45
  val ridge = y - h - gable
  val over = x - q.turned * (s / 2 + eaves)
  g.fillStyle(if (facing) q.roofShade else mix(q.roofShade, q.roofLit, 0.7))
  g.polygon(x, ridge - thick, over, low - thick, over + awayX, low + awayY - thick, x + awayX, ridge + awayY - thick)
  g.strokeStyle(q.roofLit)
  g.lineWidth = thick * 1.9
  g.roundJoins()
  g.roundCaps(false)
  g.beginPath()
  g.moveTo(x - s / 2 - eaves, low - thick * 0.4)
  g.lineTo(x, ridge - thick * 0.4)
  g.lineTo(x + s / 2 + eaves, low - thick * 0.4)
  g.stroke()

  val w = s * 0.1
  val tall = s * 0.12
  for ((i, j) in WINDOWS) {
    val on = chance(k * 7 + i * 31, j * 17) < 0.72
    g.fillStyle(if (on) mix(q.pane, q.lamp, q.lit) else q.pane)
    g.fillRect(x + i * s - w / 2, y - h * j - tall / 2, w, tall)
  }
}

/** A tall block of a ski resort: wood all over, rows of windows and a roof that rises to one side. */
private fun drawBlock(g: Pen, x: Double, y: Double, s: Double, q: HouseLook, k: Int) {
  val w = s * (1.15 + 0.6 * chance(k, 5))
  val h = s * (0.75 + 0.8 * chance(k, 6))
  val rise = s * (0.3 + 0.25 * chance(k, 9)) * (if (chance(k, 7) < 0.5) -1 else 1)
  val front = mix(q.wood1, q.wood2, 0.2 + 0.7 * chance(k, 8))
  val left = x - w / 2
  val yl = y - h + min(0.0, rise)
  val yr = y - h - max(0.0, rise)
  g.fillStyle(front)
  g.polygon(left, y, left, yl, left + w, yr, left + w, y)
  g.fillStyle(mix(front, q.dark, 0.28))
  g.polygon(left + w * 0.66, y, left + w * 0.66, lerp(yl, yr, 0.66), left + w, yr, left + w, y)
  g.strokeStyle(q.roofLit)
  g.lineWidth = max(1.2, s * 0.14)
  g.roundCaps(false)
  g.beginPath()
  g.moveTo(left - 1, yl)
  g.lineTo(left + w + 1, yr)
  g.stroke()
  // The balconies, one dark line a floor.
  g.fillStyle(alpha(q.dark, 0.3))
  var floor = y - s * 0.3
  while (floor > max(yl, yr) + s * 0.12) {
    g.fillRect(left, floor, w, 0.7)
    floor -= s * 0.27
  }
  for (row in 0 until 5) {
    val top = y - s * 0.17 - row * s * 0.27
    if (top < max(yl, yr) + s * 0.08) continue
    for (c in 0 until 4) {
      g.fillStyle(if (chance(k * 7 + row * 31, c * 17) < 0.6) mix(q.pane, q.lamp, q.lit) else q.pane)
      g.fillRect(left + w * (0.1 + 0.23 * c), top, max(0.8, w * 0.1), s * 0.11)
    }
  }
}

/** A long farm under one broad roof. */
private fun drawFarm(g: Pen, x: Double, y: Double, s: Double, q: HouseLook, k: Int) {
  val w = s * (1.7 + 0.5 * chance(k, 5))
  val h = s * 0.42
  val left = x - w / 2
  g.fillStyle(mix(q.wall, q.stone, 0.5 * chance(k, 6)))
  g.fillRect(left, y - h, w, h)
  g.fillStyle(mix(q.wood1, q.wood2, 0.5))
  g.fillRect(left + w * 0.62, y - h, w * 0.38, h)
  g.fillStyle(q.roofLit)
  g.polygon(left - s * 0.14, y - h + 1, left + s * 0.3, y - h - s * 0.45, left + w - s * 0.3, y - h - s * 0.45, left + w + s * 0.14, y - h + 1)
  g.fillStyle(q.roofShade)
  g.polygon(left + w - s * 0.3, y - h - s * 0.45, left + w + s * 0.14, y - h + 1, left + w - s * 0.7, y - h + 1)
  g.fillRect(left + w * 0.3, y - h - s * 0.62, s * 0.13, s * 0.2)
  for (i in 0 until 4) {
    g.fillStyle(if (chance(k * 7 + i * 31, 3) < 0.6) mix(q.pane, q.lamp, q.lit) else q.pane)
    g.fillRect(left + w * (0.08 + 0.15 * i), y - h * 0.68, s * 0.11, s * 0.13)
  }
}

/** The church, [s] high. */
private fun drawChurch(g: Pen, x: Double, y: Double, s: Double, q: HouseLook, tower: Steeple) {
  if (tower == Steeple.SWEPT) return drawSweptChurch(g, x, y, s, q)
  val romanesque = tower == Steeple.ROMANESQUE
  val wide = s * (if (romanesque) 0.27 else 0.17)
  val body = s * (if (romanesque) 0.62 else 0.55)
  val top = y - body
  val facing = q.light == q.turned
  /** A shape in two tones: the lit half and the other. */
  fun twoTones(lit: Int, shade: Int, shape: () -> Unit) {
    g.fillStyle(lit)
    g.beginPath()
    shape()
    g.fill()
    g.save()
    g.beginPath()
    g.rect(if (q.light > 0) x - wide * 2 else x, y - s * 1.2, wide * 2, s * 1.3)
    g.clip()
    g.fillStyle(shade)
    g.beginPath()
    shape()
    g.fill()
    g.restore()
  }
  /** An opening, its top round: from ([left], [foot]) up to [head], [r] half as wide. */
  fun opening(middle: Double, r: Double, foot: Double, head: Double) {
    g.beginPath()
    g.moveTo(middle - r, foot)
    g.lineTo(middle - r, head)
    g.arc(middle, head, r, r, 180.0, 180.0)
    g.lineTo(middle + r, foot)
    g.fill()
  }
  // The nave.
  val nave = s * 0.62
  val naveH = s * 0.27
  val start = x - q.turned * (wide * 0.3)
  fun along(share: Double) = start - q.turned * nave * share
  g.fillStyle(mix(q.wall, q.dark, if (facing) 0.24 else 0.12))
  g.fillRect(if (q.turned > 0) start - nave else start, y - naveH, nave, naveH)
  g.fillStyle(if (facing) q.roofShade else mix(q.roofShade, q.roofLit, 0.2))
  g.polygon(start, y - naveH * 1.95, along(0.93), y - naveH * 1.95, along(1.06), y - naveH * 0.95, start, y - naveH * 0.95)
  g.fillStyle(mix(q.pane, q.lamp, q.lit))
  for (i in 0..2) opening(along(0.3 + 0.24 * i), s * 0.018, y - naveH * 0.2, y - naveH * 0.6)
  // The tower, its openings, its roof.
  twoTones(q.wall, mix(q.wall, q.dark, 0.34)) { g.rect(x - wide / 2, top, wide, body) }
  val dark = mix(q.pane, q.dark, 0.3)
  g.fillStyle(dark)
  if (romanesque) {
    for (j in doubleArrayOf(0.2, 0.46)) for (i in doubleArrayOf(-0.24, 0.02, 0.28)) opening(x + (i + 0.015) * wide, wide * 0.065, top + body * (j + 0.13), top + body * j)
    twoTones(q.roofLit, q.roofShade) {
      g.moveTo(x - wide * 0.6, top)
      g.lineTo(x, top - s * 0.36)
      g.lineTo(x + wide * 0.6, top)
      g.closePath()
    }
    for (i in intArrayOf(-1, 1)) {
      g.fillStyle(if (i == q.light) q.roofLit else q.roofShade)
      g.polygon(x + i * wide * 0.62, top + 0.5, x + i * wide * 0.46, top - s * 0.12, x + i * wide * 0.3, top + 0.5)
    }
    return
  }
  opening(x, wide * 0.15, top + s * 0.13, top + s * 0.05)
  g.disc(x, top + s * 0.2, wide * 0.17, mix(q.wall, WHITE, 0.4))
  g.fillStyle(mix(q.wall, q.dark, 0.15))
  g.fillRect(x - wide * 0.58, top - s * 0.012, wide * 1.16, s * 0.024)
  if (tower == Steeple.POINTED) {
    twoTones(q.slate, mix(q.slate, q.dark, 0.4)) {
      g.moveTo(x - wide * 0.62, top)
      g.quadraticCurveTo(x - wide * 0.2, top - s * 0.1, x, top - s * 0.42)
      g.quadraticCurveTo(x + wide * 0.2, top - s * 0.1, x + wide * 0.62, top)
      g.closePath()
    }
    return
  }
  // An onion dome, a lantern above it, a smaller dome and its spire.
  val onion = tower == Steeple.ONION
  val height = s * (if (onion) 0.17 else 0.11)
  fun dome(foot: Double, r: Double, h: Double) =
    twoTones(q.dome, mix(q.dome, q.dark, 0.4)) {
      g.moveTo(x - r * 0.72, foot)
      g.bezierCurveTo(x - r * 1.35, foot - h * 0.34, x - r * 0.95, foot - h * 0.66, x - r * 0.3, foot - h * 0.82)
      g.quadraticCurveTo(x - r * 0.16, foot - h * 0.9, x - r * 0.15, foot - h)
      g.lineTo(x + r * 0.15, foot - h)
      g.quadraticCurveTo(x + r * 0.16, foot - h * 0.9, x + r * 0.3, foot - h * 0.82)
      g.bezierCurveTo(x + r * 0.95, foot - h * 0.66, x + r * 1.35, foot - h * 0.34, x + r * 0.72, foot)
      g.closePath()
    }
  dome(top, wide * (if (onion) 0.78 else 0.62), height)
  val second = top - height
  val lantern = wide * 0.42
  g.fillStyle(q.wall)
  g.fillRect(x - lantern / 2, second - s * 0.07, lantern, s * 0.075)
  g.fillStyle(dark)
  g.fillRect(x - lantern * 0.18, second - s * 0.06, lantern * 0.36, s * 0.05)
  dome(second - s * 0.068, lantern * 0.86, s * 0.085)
  g.strokeStyle(q.dome)
  g.lineWidth = max(0.7, s * 0.013)
  g.beginPath()
  g.moveTo(x, second - s * 0.15)
  g.lineTo(x, second - s * 0.24)
  g.stroke()
}

/** A church of today: one roof sweeping up from the ground to a point, a tall window in the gable and the cross above. */
private fun drawSweptChurch(g: Pen, x: Double, y: Double, s: Double, q: HouseLook) {
  fun u(dx: Double) = x + q.turned * dx * s
  fun v(dy: Double) = y - dy * s
  g.fillStyle(mix(q.wall, q.dark, if (q.light == q.turned) 0.1 else 0.24))
  g.beginPath()
  g.moveTo(u(-0.62), y)
  g.lineTo(u(-0.56), v(0.26))
  g.quadraticCurveTo(u(-0.05), v(0.34), u(0.14), v(1.02))
  g.lineTo(u(0.26), y)
  g.closePath()
  g.fill()
  g.strokeStyle(q.roofLit)
  g.lineWidth = s * 0.075
  g.roundCaps()
  g.beginPath()
  g.moveTo(u(-0.6), v(0.28))
  g.quadraticCurveTo(u(-0.05), v(0.36), u(0.14), v(1.04))
  g.lineTo(u(0.29), v(0.04))
  g.stroke()
  g.fillStyle(mix(q.pane, q.lamp, q.lit))
  g.polygon(u(0.08), v(0.1), u(0.13), v(0.72), u(0.19), v(0.1))
  for (i in 0 until 4) g.fillRect(u(-0.46 + 0.11 * i) - s * 0.018, v(0.2), s * 0.036, s * 0.11)
  g.strokeStyle(q.slate)
  g.lineWidth = max(0.8, s * 0.022)
  g.beginPath()
  g.moveTo(u(0.14), v(1.04))
  g.lineTo(u(0.14), v(1.26))
  g.moveTo(u(0.09), v(1.18))
  g.lineTo(u(0.19), v(1.18))
  g.stroke()
}

/** A lake before the village, its middle at the share [at] of the width: the sky in it, or ice and the snow on its banks. */
private fun drawLake(g: Pen, w: Double, at: Double, h: VillageHour, white: Boolean) {
  val hills = h.hills
  val horizon = h.sky.horizon
  val x = w * at
  val y = 381.0
  val rx = w * 0.21
  val ry = 13.0
  val open = mix(mix(horizon, ink(0x3d7fa6), 0.55), hills.dark, 0.6 * h.light.night)
  val water = if (white) mix(open, hills.snow1, 0.32) else open
  /** A shore that is not a perfect oval, in the colour already chosen. */
  fun shape(down: Double, a: Double, b: Double) {
    g.beginPath()
    for (i in 0 until 48) {
      val u = TAU * i / 48
      val k = 0.78 + 0.34 * noise(3 * cos(u) + 7, 51) + 0.2 * noise(3 * sin(u) + 5, 52)
      g.lineTo(x + cos(u) * a * k, y + down + sin(u) * b * k)
    }
    g.closePath()
    g.fill()
  }
  g.fillStyle(if (white) hills.snow3 else alpha(hills.dark, 0.3))
  shape(-2.0, rx + 3, ry + 1.5)
  g.fillStyle(fall(y - ry, y + ry, Stop(0.0, mix(water, hills.dark, 0.3)), Stop(0.55, water), Stop(1.0, mix(water, horizon, 0.4))))
  shape(0.0, rx, ry)
  // The mountain and its woods seen in it, then the light on it.
  g.fillStyle(alpha(hills.dark, 0.16))
  for (i in 0 until 22) {
    val u = x + (chance(i, 63) - 0.5) * rx * 1.3
    val foot = y - ry * 0.55
    g.polygon(u - 2, foot, u, foot + 3 + 6 * chance(i, 64), u + 2, foot)
  }
  g.fillStyle(if (white) alpha(hills.snow1, 0.6) else alpha(horizon, 0.45))
  for (i in 0 until 7) g.fillRect(x + (chance(i, 61) - 0.5) * rx * 1.1, y - ry * 0.35 + i * 1.7, 8 + 34 * chance(i, 62), 0.8)
}

/** The ground the village stands on: a rise, higher under the church. */
private fun riseOf(v: VillageStyle, w: Double): (Double) -> Double {
  val church = w * v.church
  return { x -> 352 - 17 * exp(-((x - church) / 150).pow(2)) - 5 * noise(x / 60, 3) - (if (v.hillock) 11 * exp(-((x - church) / 34).pow(2)) else 0.0) }
}

/**
 * What the village needs of an hour: the side the light comes from ([side]), the altitude of the snow, null for none, and whether the
 * trees are in leaf, from mid-April to the end of October ([leaves]).
 */
internal class VillageHour(val sky: SkyColours, val hills: MountainColours, val light: Light, val side: Int, val snowFromM: Double?, val leaves: Boolean)

private class House(val x: Double, val y: Double, val s: Double, val k: Int)

/** How much the windows are lit. */
internal fun litOfVillage(light: Light): Double = clamp(light.night * 1.15 + light.grey * 0.35 + light.gold * 0.45)

/** The colours of the houses at an hour, [white] under the snow; [turned]: the way they turn their long side. */
internal fun houseLook(h: VillageHour, white: Boolean, turned: Int): HouseLook {
  val hills = h.hills
  val (_, night, gold, grey) = h.light
  fun inLight(rgb: Int) = mix(mix(ink(rgb), hills.dark, clamp(night * 0.74)), hills.mist, 0.1 + 0.1 * grey)
  fun warm(rgb: Int) = mix(inLight(rgb), hills.snow1, 0.18 * gold)
  return HouseLook(
    light = h.side,
    turned = turned,
    lit = litOfVillage(h.light),
    dark = hills.dark,
    wood1 = warm(0x8a5a3c),
    wood2 = warm(0x5d3d2e),
    wall = warm(0xefe4d2),
    stone = warm(0xa39384),
    roofLit = if (white) hills.snow1 else inLight(0x8b7f7c),
    roofShade = if (white) mix(hills.snow3, hills.snow2, 0.35) else inLight(0x5f5558),
    pane = inLight(0x3f4c5c),
    lamp = h.sky.window,
    dome = inLight(0x7d9aa0),
    slate = inLight(0x66717f),
  )
}

/** The ground before the eye under the line [rise], in its [lit] and [shade] colours, and its waves of light and shade. */
internal fun drawSoil(g: Pen, w: Double, lit: Int, shade: Int, dark: Int, rise: (Double) -> Double) {
  g.fillStyle(fall(330.0, 402.0, Stop(0.0, lit), Stop(0.45, mix(lit, shade, 0.55)), Stop(1.0, mix(shade, dark, 0.16))))
  g.ground(w, 4.0, rise)
  for (i in 0..2) {
    val y = 364.0 + i * 13
    g.fillStyle(fall(y - 9, y + 22, Stop(0.0, alpha(lit, 0.75)), Stop(0.3, alpha(shade, 0.35)), Stop(1.0, alpha(shade, 0.0))))
    g.ground(w, 5.0) { y - 9 * noise(it / 95 + i * 3.1, 40 + i) + 4 * i }
  }
}

internal fun drawVillage(g: Pen, w: Double, v: VillageStyle, h: VillageHour) {
  val hills = h.hills
  val day = h.light.day
  val night = h.light.night
  val church = w * v.church
  val rise = riseOf(v, w)
  val white = h.snowFromM != null && h.snowFromM <= v.altitudeM + 80
  val lit = litOfVillage(h.light)
  val look = houseLook(h, white, turned = if (v.church < 0.5) 1 else -1)
  val soilLit = if (white) mix(hills.snow2, hills.snow1, 0.35) else hills.meadow1
  val soilShade = if (white) hills.snow3 else hills.meadow2
  val firColour = mix(hills.dark, hills.forest2, 0.45 + 0.2 * day)

  // 1. The woods of the valley, in the mist: two curtains.
  for (r in 0..1) {
    fun base(x: Double) = 330 + r * 14 - 16 * noise(x / (150 - r * 50), 8 + r) - 14 * exp(-((x - (if (v.church < 0.5) w else 0.0)) / 190).pow(2))
    val next = Seeded(21 + r)
    val colour = mix(mix(hills.forest2, hills.forest1, 0.35), hills.mist, if (r > 0) 0.34 else 0.6)
    var x = -6.0
    while (x < w + 6) {
      g.fir(x + next() * 2, base(x) + 6, (7 + 6 * r) * (0.65 + 0.7 * next()), colour, x)
      x += 2.4 + r
    }
    g.fillStyle(fall(320.0, 366.0, Stop(0.0, colour), Stop(1.0, mix(colour, hills.mist, 0.72))))
    g.ground(w, 5.0) { base(it) + 3 }
  }

  // 2. The ground, and its waves of light and shade.
  drawSoil(g, w, soilLit, soilShade, hills.dark, rise)

  if (v.lake != null) drawLake(g, w, v.lake, h, white)

  // 3. The houses, close around the church, drawn from the farthest to the nearest.
  val next = Seeded(v.seed)
  val houses = ArrayList<House>()
  var tries = 0
  while (houses.size < v.count && tries < 600) {
    tries++
    val f = houses.size / v.count.toDouble()
    val row = next()
    val x = church + (next() + next() - 1) * (70 + 120 * f)
    val y = rise(x) + 3 + row * 30 * (0.55 + 0.65 * f)
    val s = (10 + 12 * (y - rise(x)) / 33) * (0.88 + 0.3 * next())
    if (abs(x - church) < 16 && y < rise(church) + 16) continue
    if (houses.any { abs(it.x - x) < (it.s + s) * 0.62 && abs(it.y - y) < 7 }) continue
    houses += House(x, y, s, houses.size)
  }
  val things = ArrayList<Pair<Double, () -> Unit>>()
  for (o in houses)
    things += o.y to {
      drawHouse(g, o.x, o.y, o.s, look, o.k, v.houses)
      if (white) {
        g.fillStyle(alpha(hills.snow1, 0.55))
        g.ellipse(o.x, o.y + 0.6, o.s * 0.62, 1.3)
      }
    }
  things += (rise(church) + 4) to { drawChurch(g, church, rise(church) + 5, if (v.tower == Steeple.ROMANESQUE) 40.0 else 52.0, look, v.tower) }
  val wood = Seeded(77)
  for (i in 0 until 26) {
    val x = church + (wood() + wood() - 1) * 230
    val y = rise(x) + 2 + wood() * 34
    if (houses.any { abs(it.x - x) < it.s * 0.8 && it.y < y + 9 && it.y > y - 22 }) continue
    if (abs(x - church) < 14) continue
    if (v.lake != null && y > 366 && abs(x - w * v.lake) < w * 0.23) continue
    val tall = 9 + 13 * chance(i, 78)
    things += y to { g.fir(x, y, tall, mix(firColour, hills.mist, 0.16), i.toDouble()) }
  }
  things.sortedBy { it.first }.forEach { it.second() }

  // 4. What frames the scene, on the free side.
  val black = mix(hills.dark, hills.forest2, 0.12)
  fun fromEdge(u: Double) = if (v.church < 0.5) w * (1 - u) else w * u
  v.firs.forEachIndexed { k, (u, tall) ->
    val x = fromEdge(u)
    g.fir(x, 408.0, tall, black, k + 1.0)
    if (white) drawFirSnow(g, x, tall, h.side, alpha(hills.snow2, 0.5 - 0.25 * night))
  }
  if (v.fence) drawFence(g, ::fromEdge, black, hills, white)
  if (v.tree != null) drawTree(g, fromEdge(v.tree), if (v.church < 0.5) -1 else 1, h.side, h.leaves, black, hills.forest1)

  if (lit > 0.12) {
    for (o in houses) if (chance(o.k, 9) < 0.55) g.glow(o.x, o.y - 4, o.s * 1.5, h.sky.window, 0.3 * lit)
    g.glow(church, rise(church) - 14, 46.0, h.sky.window, 0.34 * lit)
    g.glow(church, rise(church) + 10, 150.0, h.sky.window, 0.2 * lit)
  }
}

/** The snow on the lit side of a tall fir. */
internal fun drawFirSnow(g: Pen, x: Double, tall: Double, side: Int, colour: Int) {
  g.fillStyle(colour)
  for (i in 1..5) {
    val y = 408 - tall + tall * 0.95 * i / 6
    val w = side * tall * 0.2 * (i / 6.0)
    g.beginPath()
    g.moveTo(x + w * 0.1, y - tall * 0.055)
    g.quadraticCurveTo(x + w * 0.7, y - tall * 0.035, x + w * 1.02, y - 0.5)
    g.lineTo(x + w * 0.35, y - tall * 0.02)
    g.fill()
  }
}

/** A wooden fence going away towards the village. */
internal fun drawFence(g: Pen, fromEdge: (Double) -> Double, black: Int, hills: MountainColours, white: Boolean) {
  val posts = 9
  class Post(val x: Double, val y: Double, val h: Double)
  fun post(i: Int): Post {
    val near = 0.8.pow(i)
    return Post(fromEdge(-0.03 + 0.46 * (1 - near)), 403 - 28 * (1 - near), 31 * near)
  }
  for (i in 0 until posts) {
    val p = post(i)
    val next = post(i + 1)
    val lean = (chance(i, 3) - 0.5) * 0.16 * p.h
    g.fillStyle(mix(black, hills.mist, 0.04 * i))
    if (i < posts - 1)
      for (rail in doubleArrayOf(0.42, 0.78))
        g.polygon(p.x, p.y - p.h * (rail + 0.04), next.x, next.y - next.h * (rail + 0.07), next.x, next.y - next.h * (rail - 0.02), p.x, p.y - p.h * (rail - 0.05))
    val half = p.h * 0.075
    g.polygon(p.x - half, p.y + 2, p.x - half + lean, p.y - p.h, p.x + half + lean, p.y - p.h, p.x + half, p.y + 2)
    if (!white) continue
    g.fillStyle(hills.snow1)
    g.ellipse(p.x + lean, p.y - p.h, p.h * 0.11, p.h * 0.06)
  }
}

/** A tall tree: its branches, or its leaves in tufts, dark below and pale on the side of the sun. */
internal fun drawTree(g: Pen, x: Double, inwards: Int, side: Int, leaves: Boolean, black: Int, leaf: Int) {
  fun branch(x0: Double, y0: Double, length: Double, a: Double, thick: Double, n: Int) {
    val x1 = x0 + cos(a) * length
    val y1 = y0 + sin(a) * length
    g.lineWidth = thick
    g.beginPath()
    g.moveTo(x0, y0)
    g.quadraticCurveTo(x0 + cos(a - 0.12) * length * 0.5, y0 + sin(a - 0.12) * length * 0.5, x1, y1)
    g.stroke()
    if (n == 0) return
    val forks = if (n > 4) 3 else 2
    for (i in 0 until forks)
      branch(
        x1,
        y1,
        length * (0.68 + 0.16 * chance(n * 7.0 + i, x1)),
        a + (i - (forks - 1) / 2.0) * (if (forks > 2) 0.62 else 0.74) + (chance(i + 3.0, y1) - 0.5) * 0.34,
        thick * 0.64,
        n - 1,
      )
  }
  g.strokeStyle(black)
  g.roundCaps()
  branch(x, 408.0, 40.0, -PI / 2 + inwards * 0.05, 6.4, if (leaves) 2 else 6)
  if (!leaves) return
  class Tuft(val x: Double, val y: Double, val r: Double, val sun: Double)
  val next = Seeded(91)
  List(90) {
      val a = TAU * next()
      val d = sqrt(next())
      val tx = x + cos(a) * d * 46
      val ty = 318 + sin(a) * d * 36 - 6 * cos((tx - x) / 22)
      Tuft(tx, ty, 7 + 7 * next(), side * (tx - x) / 46 - (ty - 318) / 36)
    }
    .sortedBy { it.sun }
    .forEach { g.disc(it.x, it.y, it.r, mix(black, leaf, clamp(0.12 + 0.3 * (it.sun + 0.8), 0.0, 0.72))) }
}

private val CHIMNEYS = doubleArrayOf(-58.0, 34.0, 82.0)

/** The smoke of three chimneys, leaning with the wind. */
internal fun drawSmoke(f: Frame, v: VillageStyle, hills: MountainColours) {
  val rise = riseOf(v, f.w)
  val colour = mix(hills.mist, WHITE, 0.3 * (1 - f.moment.light.night))
  CHIMNEYS.forEachIndexed { i, dx ->
    val x = f.w * v.church + dx
    val y = rise(x) - 6
    for (k in 0 until 7) {
      val u = f.ramp(1, k / 7.0 + i * 0.3)
      f.g.disc(x + (6 + 30 * f.gust) * u * u + 1.5 * sin(TAU * (u + i * 0.3)), y - 24 * u, 1 + 3.4 * u, alpha(colour, 0.3 * (1 - u) * min(1.0, u * 6)))
    }
  }
}

// ------------------------------------------------------------------------------------------- the landmarks, at their real place

internal fun acrossOf(w: Double, m: Mountain, azimuth: Double) = w / 2 + turnFrom(m.azimuth, azimuth) * m.pxPerDeg

/** What stands on the mountain itself: the needle of a summit station, an observatory, a waterfall. */
internal fun drawSummits(g: Pen, w: Double, m: Mountain, hills: MountainColours, night: Double) {
  for (o in m.landmarks) {
    val x = acrossOf(w, m, o.azimuth)
    when (o.kind) {
      "observatory" -> drawObservatory(g, x, ridgeAt(m, w, x) + 3, hills, night)
      "needle" -> drawNeedle(g, x, ridgeAt(m, w, x) - 1, hills, night)
      "waterfall" -> drawWaterfall(g, x, EYE_Y - o.up * m.pxPerDeg, EYE_Y - o.down * m.pxPerDeg, hills)
    }
  }
}

/** The observatory of a summit: long buildings, two domes and the tall mast. */
private fun drawObservatory(g: Pen, x: Double, y: Double, hills: MountainColours, night: Double) {
  val wall = mix(mix(hills.snow1, hills.rock2, 0.35), hills.dark, night * 0.55)
  val shade = mix(wall, hills.dark, 0.3)
  val dark = mix(hills.dark, hills.rock2, 0.3)
  g.fillStyle(shade)
  g.fillRect(x - 17, y - 6, 34.0, 8.0)
  g.fillStyle(wall)
  g.fillRect(x - 12, y - 10, 15.0, 7.0)
  fun dome(middle: Double, r: Double, up: Double) {
    g.fillStyle(shade)
    g.fillRect(middle - r, y - up, r * 2, up - 2)
    g.fillStyle(mix(hills.snow1, hills.dark, night * 0.4))
    g.beginPath()
    g.arc(middle, y - up, r, r, 180.0, 180.0)
    g.fill()
    g.strokeStyle(shade)
    g.lineWidth = 0.8
    g.beginPath()
    g.moveTo(middle + 1, y - up - r)
    g.lineTo(middle + 2.5, y - up)
    g.stroke()
  }
  dome(x - 13, 4.2, 8.0)
  dome(x + 8, 5.4, 9.0)
  g.fillStyle(dark)
  g.polygon(x - 2.2, y - 8, x - 0.7, y - 34, x + 0.7, y - 34, x + 2.2, y - 8)
  g.fillRect(x - 3, y - 24, 6.0, 1.6)
  g.fillRect(x - 0.4, y - 41, 0.8, 8.0)
  if (night <= 0.4) return
  g.disc(x, y - 41, 1.3, ink(0xff8d7a))
  for (dx in intArrayOf(-7, -2, 13)) g.disc(x + dx, y - 2, 0.9, ink(0xffd98a))
}

private fun drawNeedle(g: Pen, x: Double, y: Double, hills: MountainColours, night: Double) {
  g.fillStyle(mix(hills.dark, hills.rock2, 0.25))
  g.polygon(x - 2.6, y + 3.2, x - 1.5, y - 1.6, x - 0.5, y - 2.4, x, y - 9, x + 0.5, y - 2.4, x + 1.7, y - 1.2, x + 2.4, y + 3.2)
  if (night > 0.4) g.disc(x, y - 8.6, 0.9, ink(0xff8d7a))
}

/** A wet wall, a veil in two leaps, the spray at its foot. */
private fun drawWaterfall(g: Pen, x: Double, y: Double, foot: Double, hills: MountainColours) {
  val ledge = lerp(y, foot, 0.42)
  g.fillStyle(alpha(mix(hills.rock2, hills.dark, 0.3), 0.55))
  g.blurred(1.1) { g.polygon(x - 3.4, y - 1, x + 3.6, y - 1, x + 7.5, foot, x - 7, foot) }
  g.fillStyle(fall(y, foot + 2, Stop(0.0, alpha(hills.snow1, 0.98)), Stop(0.75, alpha(hills.snow1, 0.9)), Stop(1.0, alpha(hills.snow1, 0.25))))
  g.polygon(x - 0.55, y - 1, x + 0.6, y - 1, x + 1, ledge, x - 0.7, ledge)
  g.polygon(x - 1.1, ledge, x + 0.7, ledge, x + 2.7, foot + 2, x - 2.5, foot + 2)
  g.save()
  g.translate(x, foot + 1)
  g.scale(1.0, 0.55)
  g.fillStyle(halo(0.0, 0.0, 13.0, Stop(0.0, alpha(hills.snow1, 0.6)), Stop(0.5, alpha(hills.snow1, 0.24)), Stop(1.0, alpha(hills.snow1, 0.0))))
  g.fillRect(-13.0, -13.0, 26.0, 26.0)
  g.restore()
}

/** The cable car above the village: its cable and two cabins, still, for a drawing cannot say whether it runs. */
internal fun drawCableCar(g: Pen, w: Double, m: Mountain, v: VillageStyle, hills: MountainColours) {
  val cable = m.landmarks.find { it.kind == "cable" } ?: return
  val x0 = w * v.church + 40
  val y0 = riseOf(v, w)(x0) - 5
  val x2 = acrossOf(w, m, cable.azimuth)
  val y2 = ridgeAt(m, w, x2) - 1
  val x1 = lerp(x0, x2, 0.45)
  val y1 = lerp(y0, y2, 0.45) + 10
  /** Where the cable is at a share of its way: it sags on each side of its pylon. */
  fun along(u: Double): Pair<Double, Double> {
    val low = u < 0.45
    val k = if (low) u / 0.45 else (u - 0.45) / 0.55
    val sag = 9 * k * (1 - k)
    return if (low) lerp(x0, x1, k) to lerp(y0, y1, k) + sag else lerp(x1, x2, k) to lerp(y1, y2, k) + sag
  }
  g.strokeStyle(alpha(hills.dark, 0.34))
  g.lineWidth = 0.55
  g.beginPath()
  for (i in 0..40) along(i / 40.0).let { (x, y) -> g.lineTo(x, y) }
  g.stroke()
  g.fillStyle(mix(hills.dark, ink(0xc8483a), 0.62))
  for (u in doubleArrayOf(0.24, 0.7)) {
    val (x, y) = along(u)
    val s = lerp(1.0, 0.45, u)
    g.fillRect(x - 2.2 * s, y + 1.4 * s, 4.4 * s, 3.4 * s)
    g.fillRect(x - 0.3 * s, y, 0.6 * s, 1.6 * s)
  }
}

// ----------------------------------------------------------------------------------------------------------------- the runs

/** How much of a run shows at an altitude: the snow must have come down to it. */
internal fun runShows(altitudeM: Double, snowFromM: Double?): Double = if (snowFromM == null) 0.0 else smooth(snowFromM - 20, snowFromM + 120, altitudeM)

private val TRACES = listOf(1.7 to 0.13, 1.0 to 0.26)

/**
 * The ski runs, barely suggested (the site's `runs.ts`): a paler trace in the snow and through the clearings of the forest, where
 * they really are. A wink, not a map: no name, no colour, no difficulty, and nothing on whether they are open. Worked out beforehand
 * from OpenStreetMap (ODbL): hidden where the mountain hides them. They go with the snow: none where the ground is bare.
 */
internal fun drawRuns(g: Pen, w: Double, m: Mountain, hills: MountainColours, night: Double, snowFromM: Double?) {
  if (snowFromM == null || m.runs.isEmpty()) return
  g.save()
  g.roundCaps()
  g.roundJoins()
  for (run in m.runs.sortedByDescending { it.distanceM }) {
    // A run about 30 m wide, seen from there.
    val wide = clamp(30 / run.distanceM * 57.3 * m.pxPerDeg * 0.42, 0.6, 3.0)
    for ((share, a) in TRACES) {
      g.lineWidth = wide * share
      var drawing = false
      var shown = -1.0
      for (i in 1 until run.points.size) {
        val (x0, y0, z0) = run.points[i - 1]
        val (x1, y1, z1) = run.points[i]
        val shows = Math.round(4 * runShows((z0 + z1) / 2, snowFromM)) / 4.0
        if (shows != shown) {
          if (drawing) g.stroke()
          drawing = shows > 0
          shown = shows
          g.strokeStyle(alpha(hills.snow1, a * shows * (1 - 0.35 * night)))
          g.beginPath()
          g.moveTo(w / 2 + x0, EYE_Y - y0)
        }
        g.lineTo(w / 2 + x1, EYE_Y - y1)
      }
      if (drawing) g.stroke()
    }
  }
  g.restore()
}
