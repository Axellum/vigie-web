package fr.auxfilsdesidees.vigie.ui.scene.place

import fr.auxfilsdesidees.vigie.ui.scene.Pen
import fr.auxfilsdesidees.vigie.ui.scene.TAU
import fr.auxfilsdesidees.vigie.ui.scene.chance
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.mix
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The real trees of a place, one by one (the site's `place/trees.ts`): umbrella pines and round trees by the sea, firs in the mountains.
 */

internal class TreeInk(
  val dark: Int,
  val mid: Int,
  val lit: Int,
  val trunk: Int,
  val far: Int,
  val shade: Int,
  val right: Double,
  val sun: Double,
  /** Its needles are those of firs, not of umbrella pines. */
  val fir: Boolean,
  /** The colour of the snow on them; null without any. */
  val snow: Int?,
)

/** The tree number [n] of its place. */
internal fun drawTree(g: Pen, tree: Tree, n: Int, t: TreeInk) {
  val x = tree.x
  val y = tree.y
  val h = tree.tall
  val air = clamp(tree.metres / 9000, 0.0, 0.45)
  fun tone(c: Int) = mix(c, t.far, air)
  val vary = chance(n, 11)
  if (t.snow != null && tree.kind != NEEDLES) return drawBare(g, x, y, h, n, vary, tone(mix(mix(t.trunk, ink(0x8a6a55), 0.5 * t.sun), t.snow, (if (h < 6) 0.24 else 0.1) + 0.25 * vary)))
  val side = if (t.right > 0.5) 1 else -1
  if (t.sun > 0.4 && h > 3) {
    val big = clamp((h - 24) / 30)
    g.globalAlpha = (0.3 - 0.17 * big) * t.sun
    g.fillStyle(t.shade)
    g.ellipse(x - side * h * (0.42 - 0.2 * big), y, h * (0.55 - 0.2 * big), h * (0.13 - 0.07 * big))
    g.globalAlpha = 1.0
  }
  val dark = tone(mix(t.dark, t.mid, vary * 0.35))
  val lit = tone(mix(t.lit, t.mid, 0.15 + vary * 0.4))
  if (tree.kind == PALM) return drawPalm(g, x, y, h, n, vary, tone(t.trunk), dark, lit, t.sun)
  if (t.fir && tree.kind == NEEDLES) return drawFir(g, x, y, h, side, dark, lit, t.sun, t.snow?.let(::tone))
  val pine = tree.kind == NEEDLES
  val crown = if (pine) 0.5 else 0.78
  val w = h * (if (pine) 0.52 else 0.4) * (0.85 + 0.35 * vary)
  val ry = h * crown / 2
  val cy = y - h + ry
  if (h > 4 && tree.kind != BUSH) {
    g.strokeStyle(tone(t.trunk))
    g.lineWidth = max(0.4, h * 0.035)
    g.beginPath()
    g.moveTo(x, y)
    g.lineTo(x + (vary - 0.5) * h * 0.12, cy)
    if (pine && h > 10) {
      g.moveTo(x, y - h * 0.42)
      g.lineTo(x + w * 0.5, cy)
      g.moveTo(x, y - h * 0.38)
      g.lineTo(x - w * 0.5, cy)
    }
    g.stroke()
  }
  val puffs = if (h < 5) 2 else if (h < 12) 6 else if (h < 26) 13 else 26
  // Of each puff: where it is, and its size.
  val at = DoubleArray(puffs * 3)
  for (i in 0 until puffs) {
    val a = chance(i, n + 3) * PI * 2
    val d = sqrt(chance(i, n + 4))
    at[i * 3] = x + cos(a) * d * w * 0.72
    at[i * 3 + 1] = cy + sin(a) * d * ry * 0.6
    at[i * 3 + 2] = (0.3 + 0.2 * chance(i, n + 5)) * (if (puffs > 12) 0.72 else 1.0)
  }
  g.fillStyle(dark)
  g.beginPath()
  g.oval(x, cy, w * 0.8, ry * 0.8)
  for (i in at.indices step 3) g.oval(at[i], at[i + 1] + ry * 0.12, w * at[i + 2], ry * at[i + 2] * 1.15)
  g.fill()
  g.fillStyle(tone(mix(t.mid, t.dark, vary * 0.4)))
  g.beginPath()
  for (i in at.indices step 3) g.oval(at[i] + side * w * 0.06, at[i + 1] - ry * 0.12, w * at[i + 2] * 0.82, ry * at[i + 2] * 0.8)
  g.fill()
  g.fillStyle(lit)
  g.globalAlpha = 0.25 + 0.7 * t.sun
  g.beginPath()
  for (i in at.indices step 3) if (at[i + 1] <= cy + ry * 0.25) g.oval(at[i] + side * w * 0.15, at[i + 1] - ry * 0.3, w * at[i + 2] * 0.55, ry * at[i + 2] * 0.42)
  g.fill()
  g.globalAlpha = 1.0
}

/** A tree without its leaves: a veil of twigs, a few branches. */
private fun drawBare(g: Pen, x: Double, y: Double, h: Double, n: Int, vary: Double, twig: Int) {
  val w = h * (0.3 + 0.1 * vary)
  val cy = y - h * 0.58
  val ry = h * 0.42
  g.fillStyle(twig)
  g.globalAlpha = if (h < 6) 0.42 else 0.15
  g.beginPath()
  g.oval(x, cy, w, ry)
  if (h >= 6)
    for (i in 0 until 5) {
      val a = chance(i, n + 3) * TAU
      g.oval(x + cos(a) * w * 0.55, cy + sin(a) * ry * 0.5, w * 0.5, ry * 0.45)
    }
  g.fill()
  g.globalAlpha = 1.0
  if (h < 6) return
  g.strokeStyle(twig)
  g.roundCaps()
  g.lineWidth = max(0.35, h * 0.03)
  g.beginPath()
  g.moveTo(x, y)
  g.lineTo(x, y - h * 0.4)
  g.stroke()
  val arms = if (h < 14) 6 else 10
  g.lineWidth = max(0.25, h * 0.013)
  g.beginPath()
  for (i in 0 until arms) {
    val a = -PI * (0.1 + 0.8 * (i + 0.2 + 0.6 * chance(i, n + 6)) / arms)
    val foot = y - h * (0.24 + 0.2 * chance(i, n + 7))
    val ex = x + cos(a) * w * 1.05
    val ey = cy + sin(a) * ry * 0.98
    val mx = lerp(x, ex, 0.62)
    val my = lerp(foot, ey, 0.42)
    g.moveTo(x, foot)
    g.quadraticCurveTo(mx, my, ex, ey)
    if (h > 9)
      for (k in FORKS) {
        val bx = lerp(lerp(x, mx, k), lerp(mx, ex, k), k)
        val by = lerp(lerp(foot, my, k), lerp(my, ey, k), k)
        g.moveTo(bx, by)
        g.lineTo(bx + (chance(i, n + 8) - 0.5) * w * 0.9, by - ry * (0.35 + 0.25 * chance(i, n + 9)))
      }
  }
  g.stroke()
}

private val FORKS = doubleArrayOf(0.45, 0.7)

/** A coconut palm: a trunk that leans, and its leaves all around. */
private fun drawPalm(g: Pen, x: Double, y: Double, h: Double, n: Int, vary: Double, trunk: Int, dark: Int, lit: Int, sun: Double) {
  val lean = (vary - 0.5) * h * 0.35
  val tx = x + lean
  val ty = y - h
  g.strokeStyle(trunk)
  g.lineWidth = max(0.35, h * 0.04)
  g.beginPath()
  g.moveTo(x, y)
  g.quadraticCurveTo(x + lean * 0.2, y - h * 0.55, tx, ty)
  g.stroke()
  val leaves = if (h < 7) 6 else 11
  for (light in listOf(false, true)) {
    val up = if (light) 0.04 * h else 0.0
    g.strokeStyle(if (light) lit else dark)
    g.lineWidth = max(0.4, h * (if (light) 0.028 else 0.06))
    g.globalAlpha = if (light) 0.35 + 0.65 * sun else 1.0
    g.beginPath()
    for (i in 0 until leaves) {
      val a = -0.35 + 3.84 * (i + 0.5 * chance(i, n)) / leaves + PI
      val r = h * (0.3 + 0.12 * chance(i, n + 1))
      val ex = tx + cos(a) * r
      val ey = ty + sin(a) * r * 0.62
      if (light && ey > ty) continue
      g.moveTo(tx, ty - up)
      g.quadraticCurveTo((tx + ex) / 2, min(ty, ey) - r * 0.28 - up, ex, ey + r * 0.22 - up)
    }
    g.stroke()
    g.globalAlpha = 1.0
  }
}

private fun drawFir(g: Pen, x: Double, y: Double, h: Double, side: Int, dark: Int, lit: Int, sun: Double, snow: Int?) {
  val w = h * 0.24
  val rows = if (h > 40) 9 else if (h > 22) 7 else if (h > 9) 5 else if (h > 4.5) 3 else 2
  fun top(i: Int) = y - h + h * 0.86 * i / rows
  fun half(i: Int) = w * (0.35 + 0.65 * (i + 1) / rows)
  /** Its whole shape, or the half the light falls on. */
  fun branches(s: Int) {
    g.beginPath()
    for (i in 0 until rows) {
      val b = y - h + h * 0.92 * (i + 1.25) / (rows + 0.25)
      g.moveTo(x, top(i))
      g.lineTo(x + (if (s >= 0) half(i) else 0.0), b)
      g.lineTo(x - (if (s <= 0) half(i) else 0.0), b)
      g.closePath()
    }
    g.fill()
  }
  g.fillStyle(dark)
  branches(0)
  g.fillStyle(lit)
  g.globalAlpha = 0.75 * sun
  branches(side)
  g.globalAlpha = 1.0
  if (snow == null) return
  g.fillStyle(snow)
  g.beginPath()
  for (i in 0 until rows) {
    g.moveTo(x, top(i))
    g.lineTo(x + side * half(i) * 0.75, top(i) + h * 0.7 / rows)
    g.lineTo(x + side * half(i) * 0.15, top(i) + h * 0.62 / rows)
    g.closePath()
  }
  g.globalAlpha = 0.85
  g.fill()
  g.globalAlpha = 1.0
}
