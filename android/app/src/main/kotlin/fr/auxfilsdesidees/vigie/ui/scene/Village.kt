package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * What the foreground of a made-up mountain is drawn with (the site's `village.ts`): a house, the ground, the firs, a fence and a tree,
 * white when the snow comes down to it.
 */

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
  val roofLit: Int,
  val roofShade: Int,
  val pane: Int,
  val lamp: Int,
)

private val WINDOWS = listOf(-0.27 to 0.68, 0.0 to 0.72, 0.27 to 0.68, -0.27 to 0.2, 0.22 to 0.2)

/** A house from the front, [s] wide: a broad roof, a pale ground floor under a floor of wood. */
internal fun drawHouse(g: Pen, x: Double, y: Double, s: Double, q: HouseLook, k: Int) {
  val h = s * 0.46
  val gable = s * 0.27
  val depth = s * (0.5 + 0.4 * chance(k, 5))
  val facing = q.light == q.turned
  val wood = mix(q.wood1, q.wood2, chance(k, 6))
  val floor = mix(q.wall, wood, 0.3 * chance(k, 7))
  // The long side goes away from the light.
  val awayX = -q.turned * depth
  val awayY = -depth * 0.16
  val edge = x - q.turned * (s / 2)
  g.fillStyle(mix(wood, q.dark, if (facing) 0.42 else 0.2))
  g.polygon(edge, y, edge, y - h, edge + awayX, y - h + awayY, edge + awayX, y + awayY)
  fun shaded(colour: Int) = if (facing) colour else mix(colour, q.dark, 0.16)
  g.fillStyle(shaded(wood))
  g.polygon(x - s / 2, y, x - s / 2, y - h, x, y - h - gable, x + s / 2, y - h, x + s / 2, y)
  g.fillStyle(shaded(floor))
  g.fillRect(x - s / 2, y - h * 0.42, s, h * 0.42 + 0.5)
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

/**
 * What the foreground needs of an hour: the side the light comes from ([side]), the altitude of the snow, null for none, and whether the
 * trees are in leaf, from mid-April to the end of October ([leaves]).
 */
internal class VillageHour(val sky: SkyColours, val hills: MountainColours, val light: Light, val side: Int, val snowFromM: Double?, val leaves: Boolean)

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
    roofLit = if (white) hills.snow1 else inLight(0x8b7f7c),
    roofShade = if (white) mix(hills.snow3, hills.snow2, 0.35) else inLight(0x5f5558),
    pane = inLight(0x3f4c5c),
    lamp = h.sky.window,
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
