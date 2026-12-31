package fr.auxfilsdesidees.vigie.ui.scene.place

import android.graphics.Shader
import fr.auxfilsdesidees.vigie.ui.scene.Pen
import fr.auxfilsdesidees.vigie.ui.scene.Stop
import fr.auxfilsdesidees.vigie.ui.scene.across
import fr.auxfilsdesidees.vigie.ui.scene.alpha
import fr.auxfilsdesidees.vigie.ui.scene.chance
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.glow
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.mix
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/*
 * What stands on the sand, on the water and on the slopes of a real place (the second half of the site's `place/town.ts`): parasols,
 * lighthouses, boats, land yachts, piers, skiers and boulders, all at their real size. `tint`: a colour of the day in the light of the hour.
 */

private val CANVAS = intArrayOf(ink(0xe8574a), ink(0xf4f0e6), ink(0x2f7fa8), ink(0xf0b440), ink(0xf4f0e6), ink(0x5aa39a))

/** Parasols and towels on the sand. */
internal fun drawSpots(g: Pen, m: Panorama, right: Double, shade: Int, tint: (Int) -> Int) {
  val side = if (right > 0.5) -1 else 1
  m.spots.forEachIndexed { n, spot ->
    val x = spot[0] / 10
    val y = spot[1] / 10
    val s = spot[2] / 100
    val r = 1.25 * s
    val h = 2.1 * s
    val c = tint(CANVAS[(chance(n, 6) * CANVAS.size).toInt()])
    if (chance(n, 7) < 0.3) {
      g.fillStyle(c)
      g.beginPath()
      g.moveTo(x - 0.9 * s, y)
      g.lineTo(x + 0.7 * s, y - 0.12 * s)
      g.lineTo(x + 1.1 * s, y + 0.3 * s)
      g.lineTo(x - 0.5 * s, y + 0.42 * s)
      g.fill()
      return@forEachIndexed
    }
    g.globalAlpha = 0.5
    g.fillStyle(shade)
    g.ellipse(x + side * h * 0.8, y + 0.1 * s, r * 1.05, r * 0.36)
    g.globalAlpha = 1.0
    g.strokeStyle(tint(ink(0xf2ede0)))
    g.lineWidth = max(0.25, 0.09 * s)
    g.beginPath()
    g.moveTo(x, y)
    g.lineTo(x, y - h)
    g.stroke()
    g.fillStyle(c)
    g.beginPath()
    g.moveTo(x - r, y - h * 0.86)
    g.quadraticCurveTo(x, y - h * 1.5, x + r, y - h * 0.86)
    g.quadraticCurveTo(x, y - h * 0.68, x - r, y - h * 0.86)
    g.fill()
    g.fillStyle(mix(c, ink(0xffffff), 0.4))
    g.globalAlpha = 0.6
    g.beginPath()
    g.moveTo(x - side * r, y - h * 0.86)
    g.quadraticCurveTo(x - side * r * 0.5, y - h * 1.24, x, y - h * 1.18)
    g.quadraticCurveTo(x - side * r * 0.4, y - h * 0.95, x - side * r, y - h * 0.86)
    g.fill()
    g.globalAlpha = 1.0
  }
}

/** The colours what the maps have no volume for is painted with: its rock in the light and in the shade, the distance, the water behind an arch. */
internal class MarkInk(val lit: Int, val shade: Int, val far: Int, val sea: Int)

internal fun drawMarks(g: Pen, m: Panorama, right: Double, tint: (Int) -> Int, c: MarkInk, lamp: Int?) {
  for (mark in m.marks) {
    val air = clamp(mark.metres / 9000)
    fun far(colour: Int) = mix(tint(colour), c.far, air)
    /** From its side in the light to the one in the shade. */
    fun round(light: Int, dark: Int): Shader {
      val l = far(ink(light))
      val d = far(ink(dark))
      return across(mark.x - mark.half, mark.x + mark.half, listOf(Stop(0.0, if (right > 0.5) d else l), Stop(0.55, mix(l, d, 0.45)), Stop(1.0, if (right > 0.5) l else d)))
    }
    when (mark.kind) {
      "phare" -> drawLighthouse(g, mark, round(0xfdfaf2, 0xa9b0bd), 0.6, far(ink(0x54606f)), lamp ?: far(ink(0xdfe9ee)), lamp)
      "phare_rose" -> drawLighthouse(g, mark, round(0xeab394, 0x9a6f78), 0.85, far(ink(0x8f6a70)), lamp ?: far(ink(0xdfe9ee)), lamp)
      "clocher" -> {
        val (x, r) = mark.x to mark.half
        val h = mark.foot - mark.top
        g.fillStyle(round(0xefc79c, 0xa0776c))
        tower(g, x, mark.foot, mark.top + 0.24 * h, r, r * 0.94)
        g.fillStyle(far(ink(0x7d5a5a)))
        g.fillRect(x - r * 0.28, mark.top + 0.32 * h, r * 0.56, h * 0.14)
        g.fillStyle(round(0xe59a7c, 0x9a5a58))
        g.beginPath()
        g.moveTo(x - r, mark.top + 0.25 * h)
        g.bezierCurveTo(x - r, mark.top + 0.02 * h, x + r, mark.top + 0.02 * h, x + r, mark.top + 0.25 * h)
        g.fill()
      }
      "aiguille" -> drawNeedle(g, mark, right, c)
      else -> drawArch(g, mark, right, c)
    }
  }
}

/** A round wall from a height to another, [a] then [b] wide on each side. */
private fun tower(g: Pen, x: Double, from: Double, to: Double, a: Double, b: Double) {
  g.beginPath()
  g.moveTo(x - a, from)
  g.lineTo(x + a, from)
  g.lineTo(x + b, to)
  g.lineTo(x - b, to)
  g.fill()
}

private fun drawLighthouse(g: Pen, mark: Mark, wall: Shader, slim: Double, dark: Int, glass: Int, lamp: Int?) {
  val x = mark.x
  val r = mark.half
  val top = mark.top
  val h = mark.foot - top
  g.fillStyle(wall)
  tower(g, x, mark.foot, top + 0.16 * h, r, r * slim)
  g.fillStyle(dark)
  tower(g, x, top + 0.17 * h, top + 0.14 * h, r * 0.95, r * 0.95)
  tower(g, x, top + 0.05 * h, top, r * 0.5, r * 0.08)
  g.fillStyle(glass)
  tower(g, x, top + 0.14 * h, top + 0.05 * h, r * 0.42, r * 0.42)
  if (lamp != null) g.glow(x, top + 0.09 * h, 16.0, lamp, 0.9)
}

private fun drawNeedle(g: Pen, mark: Mark, right: Double, c: MarkInk) {
  val x = mark.x
  val r = mark.half
  val foot = mark.foot
  val h = foot - mark.top
  g.fillStyle(across(x - r, x + r, listOf(Stop(0.0, if (right > 0.5) c.shade else c.lit), Stop(0.5, mix(c.lit, c.shade, 0.35)), Stop(1.0, if (right > 0.5) c.lit else c.shade))))
  g.beginPath()
  g.moveTo(x - r, foot)
  g.lineTo(x - r * 0.72, foot - h * 0.3)
  g.lineTo(x - r * 0.5, foot - h * 0.62)
  g.lineTo(x - r * 0.12, mark.top + 1)
  g.lineTo(x + r * 0.08, mark.top)
  g.lineTo(x + r * 0.42, foot - h * 0.66)
  g.lineTo(x + r * 0.62, foot - h * 0.34)
  g.lineTo(x + r, foot)
  g.fill()
  g.strokeStyle(c.shade)
  g.globalAlpha = 0.4
  g.lineWidth = 0.35
  for (k in 1 until 7) {
    val y = foot - h * k / 8
    val w = r * (1 - k / 8.0) * 0.8
    g.beginPath()
    g.moveTo(x - w, y)
    g.lineTo(x + w, y - 0.3)
    g.stroke()
  }
  g.globalAlpha = 1.0
}

/** The arch of the cliff: a buttress that leaves it near its top and comes down into the sea, the light of the water under it. */
private fun drawArch(g: Pen, mark: Mark, right: Double, c: MarkInk) {
  val r = mark.half
  val h = mark.foot - mark.top
  fun x(u: Double) = mark.x + r * u
  fun y(v: Double) = mark.foot + 0.5 - h * v
  // What is seen through it: the water behind.
  g.fillStyle(c.sea)
  g.beginPath()
  g.moveTo(x(-0.58), y(0.0))
  g.lineTo(x(-0.4), y(0.58))
  g.lineTo(x(-0.1), y(0.45))
  g.lineTo(x(0.0), y(0.0))
  g.fill()
  val edge = mix(c.lit, c.shade, 0.75)
  // It comes out of the face of the cliff without an edge.
  g.fillStyle(
    across(x(-1.0), x(0.35), listOf(Stop(0.0, alpha(edge, 0.0)), Stop(0.2, edge), Stop(0.55, mix(c.lit, c.shade, if (right > 0.5) 0.6 else 0.8)), Stop(1.0, mix(c.lit, c.shade, if (right > 0.5) 0.15 else 0.9))))
  )
  g.beginPath()
  g.moveTo(x(-1.0), y(0.0))
  g.lineTo(x(-1.0), y(0.93))
  g.lineTo(x(-0.86), y(0.9))
  g.lineTo(x(-0.6), y(0.84))
  g.bezierCurveTo(x(-0.34), y(0.76), x(-0.1), y(0.6), x(0.05), y(0.4))
  g.lineTo(x(0.12), y(0.24))
  g.lineTo(x(0.17), y(0.1))
  g.lineTo(x(0.25), y(0.0))
  g.lineTo(x(-0.05), y(0.0))
  g.bezierCurveTo(x(-0.06), y(0.22), x(-0.17), y(0.5), x(-0.38), y(0.56))
  g.bezierCurveTo(x(-0.52), y(0.56), x(-0.56), y(0.3), x(-0.57), y(0.0))
  g.closePath()
  g.fill()
  // Its beds of flint, as on the cliff.
  g.save()
  g.clip()
  g.strokeStyle(c.shade)
  g.globalAlpha = 0.28
  g.lineWidth = 0.4
  for (k in 1 until 9) {
    g.beginPath()
    g.moveTo(x(-1.0), y(k / 10.0))
    g.lineTo(x(0.3), y(k / 10.0 - 0.02))
    g.stroke()
  }
  g.restore()
}

/** Boats at anchor: a hull, a mast, what the water gives back of them. */
internal fun drawBoats(g: Pen, m: Panorama, tint: (Int) -> Int, dark: Int, lamp: Int?) {
  m.boats.forEachIndexed { n, spot ->
    val x = spot[0] / 10
    val y = spot[1] / 10
    val l = (4 + 3 * chance(n, 8)) * spot[2] / 100
    val mast = if (chance(n, 9) < 0.7) l * 2.1 else 0.0
    val turn = if (chance(n, 10) < 0.5) -1 else 1
    g.globalAlpha = 0.35
    g.fillStyle(dark)
    g.fillRect(x - l * 0.9, y, l * 1.8, max(0.5, l * 0.16))
    if (mast > 0) g.fillRect(x - 0.15, y, 0.3, mast * 0.45)
    g.globalAlpha = 1.0
    g.fillStyle(tint(ink(if (chance(n, 12) < 0.8) 0xfbfaf4 else 0x2f5d80)))
    g.beginPath()
    g.moveTo(x - turn * l, y - l * 0.24)
    g.lineTo(x + turn * l * 1.12, y - l * 0.34)
    g.quadraticCurveTo(x + turn * l * 0.8, y + l * 0.04, x + turn * l * 0.5, y + l * 0.06)
    g.lineTo(x - turn * l * 0.85, y + l * 0.05)
    g.closePath()
    g.fill()
    g.fillStyle(tint(ink(0xdfe6ea)))
    g.beginPath()
    g.roundRect(x - l * 0.45, y - l * 0.52, l * 0.85, l * 0.26, l * 0.08)
    g.fill()
    if (mast > 0) {
      g.strokeStyle(tint(ink(0xeef0ee)))
      g.lineWidth = max(0.3, l * 0.05)
      g.beginPath()
      g.moveTo(x, y - l * 0.3)
      g.lineTo(x, y - mast)
      g.stroke()
      g.lineWidth = 0.18
      g.beginPath()
      g.moveTo(x, y - mast)
      g.lineTo(x + turn * l, y - l * 0.32)
      g.moveTo(x, y - mast)
      g.lineTo(x - turn * l * 0.9, y - l * 0.26)
      g.stroke()
      if (lamp != null) g.glow(x, y - mast, 5.0, lamp, 0.5)
    }
  }
}

/** Land yachts, their sail to the wind. */
internal fun drawCarts(g: Pen, m: Panorama, right: Double, shade: Int, tint: (Int) -> Int) {
  val side = if (right > 0.5) -1 else 1
  // The wind is the same for them all.
  val turn = if (chance(1, 77) < 0.5) -1 else 1
  m.carts.forEachIndexed { n, spot ->
    val x = spot[0] / 10
    val y = spot[1] / 10
    val s = spot[2] / 100
    val lean = turn * 0.5 * s
    g.globalAlpha = 0.4
    g.fillStyle(shade)
    g.beginPath()
    g.moveTo(x - 1.2 * s, y)
    g.lineTo(x + 1.6 * s, y)
    g.lineTo(x + side * 4.6 * s, y - 0.5 * s)
    g.fill()
    g.globalAlpha = 1.0
    g.fillStyle(tint(CANVAS[(chance(n, 14) * CANVAS.size).toInt()]))
    g.beginPath()
    g.moveTo(x - 0.1 * s, y - 0.8 * s)
    g.quadraticCurveTo(x + lean + turn * 0.9 * s, y - 3.4 * s, x + lean, y - 5.6 * s)
    g.quadraticCurveTo(x - turn * 1.5 * s, y - 2.8 * s, x - turn * 2.1 * s, y - 0.9 * s)
    g.closePath()
    g.fill()
    g.strokeStyle(tint(ink(0xf7f3ea)))
    g.lineWidth = max(0.25, 0.09 * s)
    g.beginPath()
    g.moveTo(x, y - 0.4 * s)
    g.quadraticCurveTo(x + lean + turn * 0.7 * s, y - 3.2 * s, x + lean, y - 5.6 * s)
    g.moveTo(x - turn * 0.9 * s, y - 2.3 * s)
    g.lineTo(x + lean * 0.8, y - 2.9 * s)
    g.stroke()
    g.fillStyle(tint(ink(0x2c3a50)))
    g.ellipse(x, y - 0.35 * s, 1.5 * s, 0.26 * s)
    for (k in WHEELS) g.disc(x + k * s, y - 0.2 * s, 0.3 * s)
  }
}

private val WHEELS = doubleArrayOf(-1.1, 0.1, 1.5)

private val SUITS = intArrayOf(ink(0xd8402f), ink(0x1f6fb0), ink(0xf0a51e), ink(0x2f9a72), ink(0x232d3f), ink(0xe0559a))

/** The near slopes: their rock in the light and in the shade, the track of a skier, the grass. */
internal class SlopeInk(val lit: Int, val shade: Int, val track: Int, val grass: Int, val grassLit: Int)

/** What stands on the near slopes: skiers and the track behind them in winter ([white]) when they are out ([busy]), boulders and tufts in summer. */
internal fun drawSlope(g: Pen, m: Panorama, white: Boolean, right: Double, busy: Boolean, c: SlopeInk, tint: (Int) -> Int) {
  val side = if (right > 0.5) 1 else -1
  m.spots.forEachIndexed { n, spot ->
    val x = spot[0] / 10
    val y = spot[1] / 10
    val s = spot[2] / 100
    if (white) {
      if (busy && chance(n, 21) <= 0.24) drawSkier(g, n, x, y, s, spot[3] / 100, spot[4] / 100, side, c, tint)
    } else if (chance(n, 24) < 0.4) drawBoulder(g, n, x, y, (0.8 + 2 * chance(n, 25) * chance(n, 25)) * s, side, c)
    else if (s > 0.9) {
      g.strokeStyle(if (chance(n, 27) < 0.5) c.grass else c.grassLit)
      g.lineWidth = 0.5
      g.globalAlpha = 0.7
      g.beginPath()
      for (i in 0 until 7) {
        val a = x + (i - 3) * 0.35 * s
        g.moveTo(a, y)
        g.lineTo(a + (i - 3) * 0.18 * s, y - (0.7 + 0.5 * chance(i, n)) * s)
      }
      g.stroke()
      g.globalAlpha = 1.0
    }
  }
}

/** ([ux], [uy]): the way down there. */
private fun drawSkier(g: Pen, n: Int, x: Double, y: Double, s: Double, ux: Double, uy: Double, side: Int, c: SlopeInk, tint: (Int) -> Int) {
  if (hypot(ux, uy) < 0.05) return
  // Turns down the slope, from where the skier came.
  val px = -uy * 0.9 - 0.5 * s
  val py = ux * 0.35
  val long = 7 + 6 * chance(n, 22)
  g.strokeStyle(c.track)
  g.lineWidth = max(0.35, 0.45 * s)
  g.globalAlpha = 0.55
  g.beginPath()
  for (i in 0..40) {
    val k = i / 40.0 * long
    val w = sin(k * 1.5) * 5 * (0.4 + 0.6 * (1 - i / 60.0))
    g.lineTo(x - ux * k * 6 + px * w * 0.8, y - uy * k * 6 + py * w * 0.8)
  }
  g.stroke()
  g.globalAlpha = 1.0
  val h = 1.9 * s
  g.globalAlpha = 0.35
  g.fillStyle(c.shade)
  g.ellipse(x - side * h * 0.6, y, h * 0.7, h * 0.12)
  g.globalAlpha = 1.0
  val dark = tint(ink(0x2a3345))
  g.strokeStyle(dark)
  g.lineWidth = max(0.3, h * 0.07)
  g.beginPath()
  g.moveTo(x - h * 0.45, y + h * 0.02)
  g.lineTo(x + h * 0.5, y + h * 0.08)
  g.stroke()
  g.fillStyle(dark)
  leaning(g, x, y - h * 0.26, h * 0.13, h * 0.27, 0.2)
  g.fillStyle(tint(SUITS[(chance(n, 23) * SUITS.size).toInt()]))
  leaning(g, x + h * 0.05, y - h * 0.62, h * 0.18, h * 0.25, 0.25)
  g.fillStyle(tint(ink(0xf3efe6)))
  g.disc(x + h * 0.12, y - h * 0.94, h * 0.11)
}

/** An ellipse turned by an angle (radians). */
private fun leaning(g: Pen, x: Double, y: Double, a: Double, b: Double, angle: Double) {
  g.save()
  g.translate(x, y)
  g.rotate(angle)
  g.ellipse(0.0, 0.0, a, b)
  g.restore()
}

private fun drawBoulder(g: Pen, n: Int, x: Double, y: Double, r: Double, side: Int, c: SlopeInk) {
  if (r < 0.5) return
  g.globalAlpha = 0.35
  g.fillStyle(c.shade)
  g.ellipse(x - side * r * 0.8, y + r * 0.1, r * 1.3, r * 0.3)
  g.globalAlpha = 1.0
  fun k(i: Int) = 0.8 + 0.4 * chance(n * 9 + i, 26)
  g.fillStyle(c.shade)
  g.beginPath()
  g.moveTo(x - r, y + r * 0.15)
  g.lineTo(x - r * 0.75 * k(1), y - r * 0.5 * k(2))
  g.lineTo(x - r * 0.1, y - r * 0.85 * k(3))
  g.lineTo(x + r * 0.7 * k(4), y - r * 0.5 * k(5))
  g.lineTo(x + r, y + r * 0.15)
  g.fill()
  g.fillStyle(c.lit)
  g.beginPath()
  g.moveTo(x - r * 0.1, y - r * 0.85 * k(3))
  g.lineTo(x + side * r * 0.7 * k(if (side > 0) 4 else 1), y - r * 0.5 * k(if (side > 0) 5 else 2))
  g.lineTo(x + side * r, y + r * 0.15)
  g.lineTo(x + side * r * 0.12, y - r * 0.1)
  g.fill()
}

/** A pier on its piles, over the water it is seen in. */
internal fun drawPiers(g: Pen, m: Panorama, tint: (Int) -> Int, dark: Int, lamp: Int?) {
  for (p in m.piers) {
    g.fillStyle(dark)
    g.globalAlpha = 0.3
    g.beginPath()
    for ((x, _, water) in p) g.lineTo(x / 10, water / 10)
    for ((x, deck, water) in p.asReversed()) g.lineTo(x / 10, (2 * water - deck) / 10)
    g.fill()
    g.globalAlpha = 1.0
    g.strokeStyle(tint(ink(0x5d4c40)))
    for ((x, deck, water, s) in p) {
      g.lineWidth = max(0.3, 0.004 * s)
      g.beginPath()
      g.moveTo(x / 10, deck / 10)
      g.lineTo(x / 10, water / 10 + 0.4)
      g.stroke()
    }
    g.roundCaps()
    for ((colour, up, thick) in DECK) {
      g.strokeStyle(tint(colour))
      for (i in 1 until p.size) {
        val s = p[i - 1][3]
        g.lineWidth = max(0.6, thick * s)
        g.beginPath()
        g.moveTo(p[i - 1][0] / 10, p[i - 1][1] / 10 - up * s)
        g.lineTo(p[i][0] / 10, p[i][1] / 10 - up * s)
        g.stroke()
      }
    }
    g.strokeStyle(tint(ink(0xf4efe4)))
    for (i in p.indices step 3) {
      val (x, deck, _, s) = p[i]
      val h = 0.035 * s
      g.lineWidth = max(0.3, 0.0018 * s)
      g.beginPath()
      g.moveTo(x / 10, deck / 10)
      g.lineTo(x / 10, deck / 10 - h)
      g.stroke()
      if (lamp != null) g.glow(x / 10, deck / 10 - h, 7.0, lamp, 0.6)
    }
  }
}

/** The planks of a pier, then their edge in the light: how high they are and how thick, by the points of a metre. */
private val DECK = listOf(Triple(ink(0x8a7260), 0.0, 0.011), Triple(ink(0xe9dcc4), 0.006, 0.006))
