package fr.auxfilsdesidees.vigie.ui.scene.aerial

import fr.auxfilsdesidees.vigie.ui.scene.Pen
import fr.auxfilsdesidees.vigie.ui.scene.TAU
import fr.auxfilsdesidees.vigie.ui.scene.chance
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.mix
import fr.auxfilsdesidees.vigie.ui.scene.place.BUSH
import fr.auxfilsdesidees.vigie.ui.scene.place.NEEDLES
import fr.auxfilsdesidees.vigie.ui.scene.place.Tree
import fr.auxfilsdesidees.vigie.ui.scene.place.TreeInk
import fr.auxfilsdesidees.vigie.ui.scene.place.drawTree
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The trees of a place seen from the air: a crown of leaves, each with its light, or bare limbs with the snow on them.
 */

/** A crown of leaves from the darkest to the brightest: where each is in it (-1 to 1) and its radius. */
private class Crown(v: Int, per: Int, size: Double) {
  val count: Int
  val at: FloatArray

  init {
    val leaves = ArrayList<DoubleArray>()
    for (i in 0 until 19) {
      val turn = i * 2.4 + v
      val out = sqrt((i + 0.4) / 19)
      val x = cos(turn) * out * 0.8
      val y = sin(turn) * out * 0.74 - (i % 3) * 0.03
      val r = 0.27 + 0.13 * chance(i, 90 + v)
      for (j in 0 until per) {
        val n = i * 400 + j
        val a = chance(n, 91 + v) * TAU
        val q = chance(n, 94 + v).pow(0.45)
        val dx = cos(a) * q
        val dy = sin(a) * q
        val light = 0.352 * dx - 0.62 * dy + 0.42 * x - 0.5 * y + 0.5 * (chance(n, 99 + v) - 0.5)
        leaves += doubleArrayOf(light, x + dx * r * 1.2, y + dy * r, (0.052 + 0.05 * chance(n, 97 + v)) * size)
      }
    }
    leaves.sortBy { it[0] }
    count = leaves.size
    at = FloatArray(count * 3) { leaves[it / 3][1 + it % 3].toFloat() }
  }
}

/** A tree is one of the three, at its size: these, or ones with more and smaller leaves close by. */
private val CROWNS = List(3) { v -> lazy { Crown(v, 30, 1.0) } }
private val NEAR = List(3) { v -> lazy { Crown(v, 170, 0.45) } }

/** The shadow of a tree on the ground, laid before the houses so that no wall takes it. */
internal fun drawTreeShade(g: Pen, tree: Tree, h: AerialHour, t: TreeInk) {
  val tall = tree.tall
  if (t.sun <= 0.4 || tall <= 2.5) return
  g.globalAlpha = 0.34 * t.sun
  g.fillStyle(h.afar(t.shade, h.airAt(tree.metres)))
  g.ellipse(tree.x - h.side * tall * 0.34, tree.y, tall * 0.5, tall * 0.1)
  g.globalAlpha = 1.0
}

/** The tree number [n] of its place. */
internal fun drawLeafyTree(g: Pen, tree: Tree, n: Int, h: AerialHour, t: TreeInk) {
  if (tree.kind == NEEDLES) return drawTree(g, tree, n, t)
  val x = tree.x
  val y = tree.y
  val tall = tree.tall
  val air = h.airAt(tree.metres)
  fun tone(c: Int) = h.afar(c, air)
  val vary = chance(n, 11)
  val low = tree.kind == BUSH
  val w = tall * (if (low) 0.55 else 0.36) * (0.85 + 0.35 * vary)
  val ry = tall * if (low) 0.46 else 0.39
  val cy = y - tall + ry
  if (!low && tall > 3) {
    g.strokeStyle(tone(mix(t.trunk, t.dark, 0.35)))
    g.roundCaps()
    g.lineWidth = max(0.4, tall * 0.04)
    g.beginPath()
    g.moveTo(x, y)
    g.lineTo(x + (vary - 0.5) * tall * 0.06, cy + ry * 0.2)
    g.stroke()
    if (tall > 12) {
      g.lineWidth = tall * 0.02
      g.beginPath()
      for (o in doubleArrayOf(-0.5, 0.42)) {
        g.moveTo(x, y - tall * 0.24)
        g.quadraticCurveTo(x + o * w * 0.3, cy + ry * 0.5, x + o * w, cy + ry * 0.1)
      }
      g.stroke()
    }
  }
  if (t.snow != null) return drawBareTree(g, tree, n, vary, low, t, t.snow, ::tone)
  val near = tall > 46
  val crown = (if (near) NEAR else CROWNS)[n % 3].value
  // The smaller it is, the fewer leaves it takes and the larger they are.
  val step = if (tall < 5) 12 else if (tall < 9) 6 else if (tall < 16) 3 else if (tall < 34) 2 else 1
  val grow = sqrt(step.toDouble()) * if (tall < 9) 1.05 else 0.92
  val tones = if (tall < 5) 3 else if (tall < 14) 5 else 8
  val per = ceil(crown.count.toDouble() / step / tones).toInt()
  val base = mix(t.dark, t.mid, 0.02 + 0.24 * vary)
  val warm = mix(t.lit, ink(0xc9b254), 0.35 * chance(n, 13))
  g.fillStyle(tone(base))
  g.ellipse(x, cy, w * 0.82, ry * 0.84)
  for (k in 0 until tones) {
    val u = k / (tones - 1.0)
    g.fillStyle(tone(if (u < 0.62) mix(base, t.mid, u / 0.62 * (0.7 + 0.25 * t.sun)) else mix(t.mid, warm, (u - 0.62) / 0.38 * (0.15 + 0.62 * t.sun))))
    g.beginPath()
    for (i in k * per until (k + 1) * per) {
      val leaf = i * step + n % step
      if (leaf >= crown.count) break
      val r = crown.at[3 * leaf + 2] * w * grow
      g.oval(x + h.side * crown.at[3 * leaf] * w, cy + crown.at[3 * leaf + 1] * ry, r * 1.35, r)
    }
    g.fill()
  }
}

/** Limbs that part and part again, with the snow on them. */
private fun drawBareTree(g: Pen, tree: Tree, n: Int, vary: Double, low: Boolean, t: TreeInk, snow: Int, tone: (Int) -> Int) {
  val tall = tree.tall
  val bark = mix(mix(t.trunk, ink(0x7a5f50), 0.5 * t.sun), snow, 0.12)
  val deep = if (tall > 60) 6 else if (tall > 26) 5 else if (tall > 10) 4 else 3
  val limbs = List(deep + 1) { ArrayList<DoubleArray>() }
  var r = n * 13
  fun grow(x: Double, y: Double, angle: Double, long: Double, depth: Int) {
    val turned = angle + (chance(r++, 5) - 0.5) * 0.35
    val qx = x + cos(angle) * long * 0.5
    val qy = y - sin(angle) * long * 0.5
    val ex = qx + cos(turned) * long * 0.5
    val ey = qy - sin(turned) * long * 0.5
    limbs[depth] += doubleArrayOf(x, y, qx, qy, ex, ey)
    if (depth == deep) return
    val parts = if (depth == 0) 5 else if (depth < 3) 3 else 2
    for (i in 0 until parts) {
      val a = lerp(turned, PI / 2, 0.06) + ((i + 0.5) / parts - 0.5) * (if (depth == 0) 2.3 else 1.35) + (chance(r++, 6) - 0.5) * 0.4
      grow(ex, ey, a, long * (if (depth == 0) 0.62 else 0.76) * (0.8 + 0.35 * chance(r++, 7)), depth + 1)
    }
  }
  grow(tree.x, tree.y, PI / 2 + (vary - 0.5) * 0.1, tall * if (low) 0.16 else 0.3, 0)
  g.roundCaps()
  limbs.forEachIndexed { depth, all ->
    val wide = max(0.16, tall * 0.036 * 0.56.pow(depth))
    fun trace(up: Double) {
      g.beginPath()
      for (q in all) {
        g.moveTo(q[0], q[1] - up)
        g.quadraticCurveTo(q[2], q[3] - up, q[4], q[5] - up)
      }
      g.stroke()
    }
    g.globalAlpha = if (depth > 3) 0.75 else 1.0
    g.strokeStyle(tone(mix(bark, snow, 0.07 * depth)))
    g.lineWidth = wide
    trace(0.0)
    if (depth in 1..3 && tall > 14) {
      g.strokeStyle(tone(snow))
      g.lineWidth = wide * 0.42
      trace(wide * 0.42)
    }
  }
  g.globalAlpha = 1.0
  g.roundCaps(false)
}
