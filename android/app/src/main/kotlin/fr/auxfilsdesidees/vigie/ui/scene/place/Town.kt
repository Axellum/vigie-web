package fr.auxfilsdesidees.vigie.ui.scene.place

import fr.auxfilsdesidees.vigie.ui.scene.Pen
import fr.auxfilsdesidees.vigie.ui.scene.Stop
import fr.auxfilsdesidees.vigie.ui.scene.alpha
import fr.auxfilsdesidees.vigie.ui.scene.chance
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.fall
import fr.auxfilsdesidees.vigie.ui.scene.glow
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.mix
import fr.auxfilsdesidees.vigie.ui.scene.red
import kotlin.math.abs
import kotlin.math.hypot

/*
 * The real buildings and lifts of a place (the site's `place/town.ts`): each wall and each side of a roof in its light. What stands on
 * the sand, on the water and on the slopes is in `Marks.kt`.
 */

/** [stone]: of its castles and ramparts, when it is not the common pale one. */
internal class TownStyle(val walls: IntArray, val roofs: IntArray, val shade: Int, val stone: Int = ink(0xcdbfa8))

internal class TownHour(
  val right: Double,
  val sun: Double,
  val night: Double,
  val ground: Int,
  val shade: Int,
  /** What the castles are built of. */
  val stone: Int,
  val warm: Int,
  val dusk: Double,
  val dim: Double,
  val window: Int,
  val dark: Int,
  val far: Int,
  /** Its roofs are under the snow, whose colours in the light and in the shade are the next two. */
  val white: Boolean,
  val snowLit: Int,
  val snowShade: Int,
)

private val WHITE = ink(0xffffff)
private val CHURCH = ink(0xefe6d6)

/** Begins a shape through its points, two numbers each. */
private fun Pen.trace(p: DoubleArray) {
  beginPath()
  for (i in p.indices step 2) lineTo(p[i], p[i + 1])
  closePath()
}

private fun Pen.side(p: DoubleArray, colour: Int) {
  trace(p)
  fillStyle(colour)
  strokeStyle(colour)
  lineWidth = 0.22
  fill()
  stroke()
}

/** The courses of a wall of stone, and its few narrow openings. */
private fun masonry(g: Pen, at: DoubleArray, fill: Int, step: Double) {
  val xs = at.filterIndexed { i, _ -> i % 2 == 0 }
  val ys = at.filterIndexed { i, _ -> i % 2 == 1 }
  val x0 = xs.min()
  val x1 = xs.max()
  val y0 = ys.min()
  val y1 = ys.max()
  if (x1 - x0 < 6 || y1 - y0 < 6) return
  g.save()
  g.trace(at)
  g.clip()
  g.fillStyle(fall(y0, y1, Stop(0.0, alpha(ink(0x3a3040), 0.0)), Stop(1.0, alpha(ink(0x3a3040), 0.2))))
  g.fillRect(x0, y0, x1 - x0, y1 - y0)
  val h = clamp(step, 1.6, 4.0)
  var y = y0 + h
  var r = 0
  while (y < y1) {
    var x = x0 - 4 * chance(r, 60)
    while (x < x1) {
      val w = 5 + 13 * chance(r * 97 + x, 61.0)
      g.fillStyle(mix(fill, if (chance(r * 89 + x, 62.0) < 0.5) WHITE else ink(0x4a3a3e), 0.13))
      if (chance(r * 83 + x, 63.0) < 0.42) g.fillRect(x, y, w, h * 0.42)
      x += w + 4
    }
    y += h
    r++
  }
  g.fillStyle(mix(fill, ink(0x2a2436), 0.6))
  var x = x0 + 9
  while (x < x1 - 5) {
    g.fillRect(x, lerp(y0, y1, 0.34), 0.9, h * 1.1)
    x += 22 + 12 * chance(x, 64.0)
  }
  g.restore()
}

/** The [houses] and the [trees] of a place, from the farthest to the nearest. */
internal fun drawTown(g: Pen, houses: List<House>, trees: List<Tree>, style: TownStyle, h: TownHour, wood: TreeInk) {
  var next = 0
  fun beyond(metres: Double) {
    while (next < trees.size && trees[next].metres > metres) drawTree(g, trees[next], next++, wood)
  }
  houses.forEachIndexed { n, house ->
    beyond(house.metres.toDouble())
    drawHouse(g, house, n, style, h)
  }
  beyond(0.0)
}

private fun drawHouse(g: Pen, house: House, n: Int, style: TownStyle, h: TownHour) {
  val metres = house.metres.toDouble()
  if (h.sun > 0.4) {
    val shade = house.shades[if (h.right > 0.5) 1 else 0]
    g.globalAlpha = 0.42 * h.sun * (1 - clamp(metres / 6000))
    if (shade.isNotEmpty()) g.side(shade, h.ground)
    g.globalAlpha = 1.0
  }
  val wall0 = if (house.fort) h.stone else if (house.church) CHURCH else style.walls[(chance(n, 3) * style.walls.size).toInt()]
  val roof0 = style.roofs[(chance(n, 4) * style.roofs.size).toInt()]
  val air = clamp(metres / 14000, 0.0, 0.45)
  fun tone(c: Int, light: Double): Int {
    val t = clamp(light / 7) * h.sun
    val lit = mix(mix(c, h.shade, (0.44 + 0.22 * h.dusk) * (1 - t)), h.warm, (0.26 + 0.3 * h.dusk) * t * (1 - h.night))
    return mix(mix(lit, h.dark, h.dim), h.far, air)
  }
  for (f in house.faces) {
    val l = lerp(f.left.toDouble(), f.right.toDouble(), h.right)
    if (f.kind == WALL) {
      val fill = tone(wall0, l)
      g.side(f.at, fill)
      if (house.fort) masonry(g, f.at, fill, 5000 / metres / 5)
      if (f.floors > 0) drawWindows(g, house, f, n, h, wall0, fill) { tone(it, l) }
      continue
    }
    g.side(
      f.at,
      if (h.white) mix(mix(h.snowShade, h.snowLit, clamp(l / 12) * h.sun), h.far, air) else tone(if (f.kind == FLAT) mix(roof0, ink(0xcfc6ba), 0.72) else roof0, l + 2),
    )
    if (f.kind == SLOPE) {
      g.strokeStyle(if (h.white) mix(h.snowLit, h.far, air) else tone(mix(roof0, WHITE, 0.25), l + 3))
      g.lineWidth = clamp(900 / metres, 0.25, 1.1)
      g.beginPath()
      g.moveTo(f.at[0], f.at[1])
      g.lineTo(f.at[2], f.at[3])
      g.stroke()
    }
  }
  if (h.night > 0.3 && n % 5 == 0 && house.faces.isNotEmpty()) g.glow(house.faces[0].at[0], house.faces[0].at[1] - 4, 17.0, h.window, 0.24 * h.night)
}

private fun drawWindows(g: Pen, house: House, f: Face, n: Int, h: TownHour, wall0: Int, fill: Int, tone: (Int) -> Int) {
  val q = f.at
  // The wall of a gable has its point between its two upper corners.
  val tl = if (q.size > 8) 8 else 6
  val wide = hypot(q[2] - q[0], q[3] - q[1])
  val high = abs(q[tl + 1] - q[1])
  fun x(u: Double, v: Double) = lerp(lerp(q[0], q[2], u), lerp(q[tl], q[4], u), v)
  fun y(u: Double, v: Double) = lerp(lerp(q[1], q[3], u), lerp(q[tl + 1], q[5], u), v)
  val pale = red(wall0) > 190
  val pane = mix(fill, if (h.night > 0.4) h.dark else ink(0x2f4356), if (pale) 0.5 else 0.55)
  val rail = if (pale) tone(ink(0x9a6540)) else mix(fill, ink(0xfff0d8), 0.3 * (1 - h.night))
  val floors = f.floors.toDouble()
  val cols = f.windows.toDouble()
  val ww = clamp(wide / cols * 0.48, 0.5, 3.0)
  val hh = clamp(high / floors * 0.46, 0.5, 3.0)
  for (r in 0 until f.floors) {
    if (!house.church && high / floors > 1.9 && r > 0) {
      g.strokeStyle(rail)
      g.lineWidth = clamp(high / floors * 0.2, 0.3, 1.3)
      g.beginPath()
      g.moveTo(x(0.02, r / floors), y(0.02, r / floors))
      g.lineTo(x(0.98, r / floors), y(0.98, r / floors))
      g.stroke()
    }
    for (c in 0 until f.windows) {
      g.fillStyle(if (chance(r * 31 + c, n + 50) < 0.42 * h.night + 0.16 * h.dusk) h.window else pane)
      val u = (c + 0.5) / cols
      val v = (r + 0.5) / floors
      g.fillRect(x(u, v) - ww / 2, y(u, v) - hh / 2, ww, hh)
    }
  }
}

/** The lifts: their cable, their supports and their cabins. */
internal fun drawCables(g: Pen, cables: List<List<DoubleArray>>, colour: Int, pale: Int) {
  for (c in cables) {
    val thin = clamp((c[0][1] - c[0][2]) / 14, 0.25, 1.0)
    val line = mix(pale, colour, 0.35 + 0.65 * thin)
    g.strokeStyle(line)
    g.lineWidth = 0.2 + 0.4 * thin
    g.beginPath()
    c.forEachIndexed { i, (x, _, top) ->
      if (i == 0) g.moveTo(x, top)
      else {
        val (a, _, b) = c[i - 1]
        g.quadraticCurveTo((a + x) / 2, (b + top) / 2 + abs(x - a) * 0.03 + 0.3, x, top)
      }
    }
    g.stroke()
    for ((x, foot, top) in c) {
      val t = foot - top
      if (t < 2.4) continue
      g.lineWidth = clamp(t * 0.07, 0.3, 1.0)
      g.beginPath()
      g.moveTo(x, foot)
      g.lineTo(x, top)
      g.moveTo(x - t * 0.18, top)
      g.lineTo(x + t * 0.18, top)
      g.stroke()
    }
    for (i in 1 until c.size) {
      val (a, foot, b) = c[i - 1]
      val (x, _, top) = c[i]
      val t = foot - b
      if (t < 4) continue
      val cx = lerp(a, x, 0.45)
      val cy = lerp(b, top, 0.45) + abs(x - a) * 0.015 + 0.3
      g.fillStyle(line)
      g.fillRect(cx - 0.1, cy, 0.2, t * 0.12)
      g.fillStyle(mix(colour, ink(0xc8423a), 0.7))
      g.beginPath()
      g.roundRect(cx - t * 0.11, cy + t * 0.12, t * 0.22, t * 0.2, t * 0.04)
      g.fill()
    }
  }
}
