package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/*
 * What stands on the sand of the second series of beaches (the second half of the site's `landmarks2.ts`), as in `BeachSand.kt`.
 */

/** Something on the sand, drawn in metres from its foot. */
private fun Pen.standing(x: Double, y: Double, size: Double, draw: () -> Unit) {
  save()
  translate(x, y)
  scale(size, size)
  draw()
  restore()
}

// ------------------------------------------------------------------------------------------------------------------ Saint-Malo

/** Saint-Malo: the breakwater, a row of oak trunks planted in the sand. */
internal val BREAKWATER = OnSand { g, spot, _ ->
  val w = spot.look.w
  val near = spot.tones.near
  val lit = mix(spot.tint(0x8a6a4e, 0.75), ink(0xffffff), 0.1 * spot.day)
  val dark = mix(spot.tint(0x5d4636, 0.75), near, 0.25)
  val count = 26
  for (i in count - 1 downTo 0) {
    val u = (i / count.toDouble()).pow(0.8)
    val x = lerp(w * 0.02, w * 0.47, u) + (chance(i, 4) - 0.5) * 3
    val y = lerp(398.0, 262.0, u)
    val high = spot.perM(y) * (2.1 + 0.6 * chance(i, 5))
    val wide = spot.perM(y) * 0.3
    val lean = (chance(i, 6) - 0.5) * wide
    g.fillStyle(alpha(near, 0.2))
    g.ellipse(x + high * 0.3, y + 1, high * 0.34, wide * 0.3)
    g.fillStyle(across(x - wide / 2, x + wide / 2, listOf(Stop(0.0, lit), Stop(1.0, dark))))
    g.polygon(x - wide / 2, y + 2, x - wide * 0.42 + lean, y - high, x + wide * 0.42 + lean, y - high, x + wide / 2, y + 2)
    g.fillStyle(spot.tint(0xc2a584, 0.7))
    g.ellipse(x + lean, y - high, wide * 0.42, wide * 0.17)
  }
}

// ------------------------------------------------------------------------------------------------------------------- Deauville

private val CABINS = intArrayOf(0xf7f1e4, 0xf7f1e4, 0x2f6f9f, 0xf7f1e4, 0xf7f1e4, 0xb9473f)

/** The boardwalk of Les Planches and its beach cabins, down the right side: there all year round. */
private fun boardwalk(g: Pen, spot: SandSpot) {
  val w = spot.look.w
  val tint = spot.tint
  val dark = tint(0x8a6445, 0.75)
  val far = HORIZON + 16
  fun inner(y: Double) = w * 0.56 + ((y - far) / (400 - far)) * w * 0.16
  fun outer(y: Double) = w * 0.6 + ((y - far) / (400 - far)) * w * 0.62
  g.shape(tint(0xc99a6b, 0.75), inner(far), far, outer(far), far, outer(404.0), 404.0, inner(404.0), 404.0)
  // The boards, closer together far off.
  var board = far + 2
  var gap = 1.6
  while (board < 404) {
    g.line(alpha(dark, 0.55), 0.5 + gap * 0.05, inner(board), board, outer(board), board)
    board += gap
    gap *= 1.17
  }
  g.line(dark, 1.6, inner(far), far, inner(404.0), 404.0)
  // The cabins and their little roofs, the farthest first.
  doubleArrayOf(252.0, 259.0, 268.0, 280.0, 296.0, 317.0, 345.0, 383.0).forEachIndexed { i, y ->
    val size = spot.perM(y)
    val x = outer(y) - size * 1.1
    if (x > w + size * 2) return@forEachIndexed
    g.standing(x, y, size) {
      g.fillStyle(alpha(spot.tones.near, 0.22))
      g.ellipse(-0.3, 0.02, 1.3, 0.16)
      g.fillStyle(tint(0xeee6d6, 0.85))
      g.fillRect(-0.9, -2.1, 1.9, 2.1)
      g.fillStyle(tint(CABINS[i % CABINS.size], 0.8))
      g.fillRect(-0.55, -1.75, 0.55, 1.75)
      g.shape(tint(0x3f7f6c, 0.75), -1.1, -2.05, 0.05, -2.8, 1.2, -2.05)
    }
  }
}

private val DEAUVILLE = intArrayOf(0xd9473f, 0x2f66b0, 0xf0b332, 0x2f8f62, 0xe8702f, 0x2f66b0, 0xd9473f, 0xf0b332)

/** A row of parasols, from the share [from] of the width, one every [step]; the one that is [open]. */
private class ParasolRow(val y: Double, val from: Double, val step: Double, val count: Int, val open: Int)

private val PARASOL_ROWS = listOf(ParasolRow(284.0, 0.04, 0.062, 7, -1), ParasolRow(314.0, 0.02, 0.092, 5, 3), ParasolRow(368.0, 0.07, 0.15, 4, 1))

/** Deauville: its parasols, tied closed or open in rows of every colour. */
private fun parasolRows(g: Pen, spot: SandSpot) {
  val look = spot.look
  val near = spot.tones.near
  var k = -1
  for (row in PARASOL_ROWS)
    for (i in 0 until row.count) {
      k++
      val x = look.w * (row.from + row.step * i)
      val y = row.y + (chance(k, 3) - 0.5) * 6
      val colour = spot.tint(DEAUVILLE[k % DEAUVILLE.size], 0.85)
      val shade = mix(colour, near, 0.3)
      if (y < look.shore(x) + 4) continue
      g.standing(x, y, spot.perM(y) * 1.3) {
        g.fillStyle(alpha(near, 0.22))
        g.ellipse(0.55, 0.02, 0.75, 0.11)
        g.line(spot.tint(0xf4efe4, 0.7), 0.09, 0.0, 0.0, 0.0, -2.3)
        if (i == row.open) {
          g.shape(colour, -1.25, -1.7, 0.0, -2.65, 1.25, -1.7)
          g.shape(shade, 0.0, -2.65, 1.25, -1.7, 0.45, -1.7)
        } else {
          g.shape(colour, -0.34, -0.7, -0.12, -1.55, 0.0, -2.5, 0.12, -1.55, 0.34, -0.7)
          g.shape(shade, 0.0, -2.5, 0.12, -1.55, 0.34, -0.7, 0.05, -0.7)
          g.line(spot.tint(0xf7f1e4, 0.8), 0.07, -0.16, -1.45, 0.16, -1.45)
        }
      }
    }
}

/** The parasols of Deauville are taken in out of season, in the rain, in a wind and at night. */
internal fun parasolsIn(h: LandHour) = !season(h.month) || h.weather.rain > 0 || h.weather.snow > 0 || h.weather.windKmh > 45 || h.light.night > 0.6

/** Deauville: the boardwalk, there all year, then the parasols in their season. */
internal val DEAUVILLE_BEACH = OnSand { g, spot, h ->
  boardwalk(g, spot)
  if (!parasolsIn(h)) parasolRows(g, spot)
}

// --------------------------------------------------------------------------------------------------------------------- Wissant

/** A boat drawn up on the sand: where, its colour, that of its band, how much it leans. */
private class Hauled(val share: Double, val y: Double, val hull: Int, val turn: Double, val band: Int = 0)

private val FLOBART_PLACES = listOf(Hauled(0.54, 302.0, 0x2f6f9f, 0.03), Hauled(0.76, 328.0, 0x3f8f6a, -0.02), Hauled(0.6, 374.0, 0xc8473f, 0.05))

/** Wissant: its flobarts, the fishing boats pulled up on the sand. */
internal val FLOBARTS = OnSand { g, spot, _ ->
  val tint = spot.tint
  val near = spot.tones.near
  for (o in FLOBART_PLACES) {
    val x = spot.look.w * o.share
    if (o.y < spot.look.shore(x) + 4) continue
    g.standing(x, o.y, spot.perM(o.y) * 0.72) {
      g.fillStyle(alpha(near, 0.26))
      g.ellipse(0.2, 0.05, 3.4, 0.3)
      g.rotate(o.turn)
      g.shape(tint(o.hull, 0.85), -3.0, -1.7, -1.0, -1.35, 1.6, -1.45, 3.2, -2.1, 2.7, -0.55, 1.8, -0.15, -2.0, -0.15, -2.7, -0.6)
      g.shape(tint(0xf7f1e4, 0.85), -3.0, -1.7, -1.0, -1.35, 1.6, -1.45, 3.2, -2.1, 3.05, -1.65, 1.6, -1.05, -1.0, -0.95, -2.9, -1.3)
      g.line(tint(0x6b4a34, 0.75), 0.13, 0.5, -1.4, 0.55, -4.6)
      g.line(tint(0x6b4a34, 0.75), 0.09, 0.55, -4.3, -1.9, -1.8)
      // The wheels it is rolled down on.
      for (at in doubleArrayOf(-1.5, 1.3)) {
        g.disc(at, -0.22, 0.34, mix(near, ink(0x000000), 0.2))
        g.disc(at, -0.22, 0.13, tint(0xd8cbb2, 0.6))
      }
    }
  }
}

// ------------------------------------------------------------------------------------------------------------------- Île de Ré

/** A fence from the nearest post to the farthest, in shares of the width and points of height. */
private class Fence(val fromX: Double, val fromY: Double, val toX: Double, val toY: Double, val count: Int)

private val FENCES = listOf(Fence(-0.02, 396.0, 0.34, 300.0, 30), Fence(0.02, 340.0, 0.22, 290.0, 18))

/** Île de Ré: the paling fences that hold the dune, and the grass behind them. */
internal val PALINGS = OnSand { g, spot, _ ->
  val w = spot.look.w
  val near = spot.tones.near
  val wood = spot.tint(0xa98a68, 0.75)
  for (o in FENCES) {
    val xs = DoubleArray(o.count)
    val ys = DoubleArray(o.count)
    for (i in 0 until o.count) {
      val u = 1 - (1 - i / o.count.toDouble()).pow(1.4)
      xs[i] = lerp(w * o.fromX, w * o.toX, u)
      ys[i] = lerp(o.fromY, o.toY, u)
    }
    for (rail in doubleArrayOf(0.35, 0.72)) {
      g.strokeStyle(mix(wood, near, 0.25))
      g.lineWidth = 0.9
      g.beginPath()
      for (i in 0 until o.count) g.lineTo(xs[i], ys[i] - spot.perM(ys[i]) * 1.15 * rail)
      g.stroke()
    }
    for (i in o.count - 1 downTo 0) {
      val x = xs[i]
      val y = ys[i]
      val high = spot.perM(y) * 1.15
      val wide = spot.perM(y) * 0.11
      val lean = (chance(i, 12) - 0.5) * high * 0.18
      val top = y - high * (0.85 + 0.3 * chance(i, 13))
      g.shape(if (i % 3 != 0) wood else mix(wood, near, 0.2), x - wide, y + 1, x - wide * 0.6 + lean, top, x + wide * 0.6 + lean, top, x + wide, y + 1)
    }
  }
}

// ----------------------------------------------------------------------------------------------------------- Saint-Jean-de-Luz

/** The pruned tamarisks of the Basque fronts: a twisted trunk and a round feathery head. */
internal val TAMARISKS = OnSand { g, spot, _ ->
  val near = spot.tones.near
  val trunk = mix(spot.tint(0x5f463a, 0.75), near, 0.3)
  val dark = mix(spot.tint(0x4f7a5c, 0.75), near, 0.28)
  val bright = mix(dark, ink(0xa8c488), 0.4 * spot.day)
  // The sheets of the head: where, how wide and high, and their colour.
  val sheets =
    listOf(
      to(-24.0, -78.0, 30.0, 20.0) to dark,
      to(24.0, -80.0, 34.0, 21.0) to dark,
      to(0.0, -92.0, 38.0, 24.0) to mix(dark, bright, 0.5),
      to(-8.0, -102.0, 24.0, 14.0) to bright,
    )
  val next = Seeded(17)
  for ((share, y, size) in listOf(to(0.17, 318.0, 0.55), to(0.04, 388.0, 1.0))) {
    val x = spot.look.w * share
    g.fillStyle(alpha(near, 0.2))
    g.ellipse(x + 14 * size, y + 2, 46 * size, 6 * size)
    g.standing(x, y, size) {
      g.shape(trunk, -10.0, 3.0, -3.0, -28.0, -12.0, -52.0, -4.0, -68.0, 6.0, -68.0, 0.0, -52.0, 9.0, -30.0, 8.0, 3.0)
      g.line(trunk, 4.0, 0.0, -48.0, 22.0, -72.0)
      for ((sheet, colour) in sheets) {
        val (cx, cy, rx, ry) = sheet
        g.fillStyle(colour)
        g.ellipse(cx, cy, rx * 0.82, ry * 0.8)
        repeat(90) {
          val a = next() * TAU
          val r = 0.6 + 0.45 * next()
          g.ellipse(cx + cos(a) * rx * r, cy + sin(a) * ry * r, 2 + 3 * next(), 1.4 + 1.8 * next())
        }
      }
    }
  }
}

// ------------------------------------------------------------------------------------------------------------------- Collioure

private val CATALAN_PLACES =
  listOf(
    Hauled(0.57, 316.0, 0xf0b332, -0.04, band = 0x2f66b0),
    Hauled(0.74, 344.0, 0x2f66b0, 0.02, band = 0xf7f1e4),
    Hauled(0.88, 390.0, 0xc8473f, -0.03, band = 0xf0b332),
  )

/** Collioure: its Catalan boats, painted bright, the long yard of their sail lowered. */
internal val CATALAN_BOATS = OnSand { g, spot, _ ->
  val tint = spot.tint
  for (o in CATALAN_PLACES) {
    val x = spot.look.w * o.share
    if (o.y < spot.look.shore(x) + 3) continue
    g.standing(x, o.y, spot.perM(o.y) * 0.85) {
      g.fillStyle(alpha(spot.tones.near, 0.26))
      g.ellipse(0.1, 0.05, 3.3, 0.28)
      g.rotate(o.turn)
      g.fillStyle(tint(o.hull, 0.88))
      g.outline(to(-3.2, -1.7), to(0.0, -0.95, 3.2, -1.7), to(2.3, 0.05, 0.0, 0.05), to(-2.3, 0.05, -3.2, -1.7))
      g.strokeStyle(tint(o.band, 0.85))
      g.lineWidth = 0.22
      g.beginPath()
      g.moveTo(-2.85, -1.2)
      g.quadraticCurveTo(0.0, -0.55, 2.85, -1.2)
      g.stroke()
      g.line(tint(o.hull, 0.7), 0.2, -3.2, -1.7, -3.35, -2.3)
      g.line(tint(o.hull, 0.7), 0.2, 3.2, -1.7, 3.35, -2.3)
      g.line(tint(0x7a5438, 0.8), 0.15, 0.1, -1.3, 0.1, -3.4)
      g.line(tint(0x7a5438, 0.8), 0.12, -3.0, -2.2, 2.6, -4.6)
      g.line(tint(0xefe6d2, 0.75), 0.24, -2.4, -2.62, 1.7, -4.36)
    }
  }
}

// ---------------------------------------------------------------------------------------------------------------------- Cassis

/** Cassis: an agave and the white stones of the coves. */
internal val AGAVE = OnSand { g, spot, _ ->
  val w = spot.look.w
  val rock = Rock(spot.tint(0xd9c9aa, 0.85), spot.tint(0xf7efdc, 0.88))
  val dark = mix(spot.tint(0x4f7f72, 0.8), spot.tones.near, 0.24)
  val bright = mix(dark, ink(0xb6d8bc), 0.5 * spot.day)
  g.boulder(w * 0.04, 392.0, 62.0, 34.0, rock, -0.08)
  g.boulder(w * 0.15, 401.0, 34.0, 18.0, rock, 0.12)
  g.boulder(w * 0.99, 398.0, 44.0, 22.0, rock, 0.06)
  val x = w * 0.075
  val y = 372.0
  val next = Seeded(8)
  val leaves = 17
  for (i in 0 until leaves) {
    val u = (if (i % 2 == 1) i else -i) / leaves.toDouble()
    val a = -PI / 2 + u * 2.6
    val length = 58 + 34 * next() - 20 * abs(u)
    val wide = 6 + 3 * next()
    val tx = x + cos(a) * length
    val ty = y + sin(a) * length * 0.9
    val cx = lerp(x, tx, 0.55)
    val cy = lerp(y, ty, 0.55)
    g.fillStyle(if (i % 3 != 0) dark else bright)
    g.outline(to(x - wide, y), to(cx - wide, cy - 3, tx, ty), to(cx + wide, cy + 3, x + wide, y))
  }
}

// ------------------------------------------------------------------------------------------------------------------------ Nice

/** A palm of the Promenade: a slim leaning trunk, fronds that fall. */
private fun palm(g: Pen, x: Double, y: Double, high: Double, trunk: Int, leaf: Int, bright: Int) {
  val top = y - high
  val middle = x + high * 0.05
  g.shape(trunk, x - high * 0.028, y, middle - high * 0.016, top, middle + high * 0.016, top, x + high * 0.028, y)
  g.roundCaps()
  for (i in 0 until 11) {
    val a = -PI * (i / 10.0)
    val reach = high * (0.24 + 0.06 * chance(i.toDouble(), high))
    g.strokeStyle(if (i % 2 == 1) leaf else bright)
    g.lineWidth = max(1.0, high * 0.028)
    g.beginPath()
    g.moveTo(middle, top)
    g.quadraticCurveTo(middle + cos(a) * reach * 0.65, top + sin(a) * reach - reach * 0.06, middle + cos(a) * reach, top + sin(a) * reach * 0.62 + reach * 0.36)
    g.stroke()
  }
  g.disc(middle, top, high * 0.035, trunk)
}

/** Nice: the Promenade along the shingle, its wall and its palms. */
private fun promenade(g: Pen, spot: SandSpot) {
  val w = spot.look.w
  val tint = spot.tint
  val near = spot.tones.near
  val far = HORIZON + 14
  fun edge(y: Double) = w * 0.55 + ((y - far) / (404 - far)) * w * 0.36
  val trunk = mix(tint(0x8a6a4e, 0.75), near, 0.2)
  val leaf = mix(tint(0x2f6b46, 0.75), near, 0.22)
  val bright = mix(leaf, ink(0x8db868), 0.45 * spot.day)
  val rail = tint(0x2f66b0, 0.85)
  // The wall, then the walk on it.
  fun wall(y: Double) = spot.perM(y) * 1.6
  g.shape(tint(0xd9cbb4, 0.8), edge(far), far, edge(404.0), 404.0, edge(404.0), 404 - wall(404.0), edge(far), far - wall(far))
  g.shape(tint(0xe9ded0, 0.75), edge(far), far - wall(far), edge(404.0), 404 - wall(404.0), w + 8, 404 - wall(404.0), w + 8, far - wall(far))
  g.line(rail, 2.4, edge(far), far - wall(far) - spot.perM(far), edge(336.0), 336 - wall(336.0) - spot.perM(336.0))
  var post = far + 4
  while (post < 336) {
    g.line(rail, 0.9, edge(post), post - wall(post), edge(post), post - wall(post) - spot.perM(post))
    post += (post - HORIZON) * 0.2
  }
  for ((y, aside) in listOf(to(238.0, 8.0), to(245.0, 14.0), to(256.0, 24.0), to(273.0, 46.0), to(303.0, 74.0)))
    palm(g, edge(y) + spot.perM(y) * 2 + aside * 0.4, y - wall(y), spot.perM(y) * 9.5, trunk, leaf, bright)
}

/** Nice: the Promenade, and the blue chairs on the shingle that look at the sea. */
internal val BLUE_CHAIRS = OnSand { g, spot, _ ->
  val look = spot.look
  val near = spot.tones.near
  promenade(g, spot)
  val blue = spot.tint(0x3f86d0, 0.9)
  val shade = spot.tint(0x245a96, 0.9)
  val gleam = alpha(ink(0xffffff), 0.45)
  for ((share, y) in listOf(to(0.11, 352.0), to(0.2, 357.0), to(0.33, 384.0))) {
    val x = look.w * share
    if (y < look.shore(x) + 3) continue
    g.standing(x, y, spot.perM(y) * 1.15) {
      g.fillStyle(alpha(near, 0.24))
      g.ellipse(0.2, 0.03, 0.62, 0.1)
      g.line(shade, 0.075, -0.36, -0.46, -0.3, 0.0)
      g.line(shade, 0.075, 0.3, -0.46, 0.38, 0.0)
      g.line(shade, 0.07, -0.34, -0.46, -0.3, 0.0)
      g.shape(blue, -0.42, -0.54, 0.4, -0.54, 0.34, -0.42, -0.38, -0.42)
      g.shape(blue, -0.45, -1.22, 0.06, -1.25, 0.1, -0.5, -0.34, -0.5)
      g.line(gleam, 0.04, -0.3, -1.12, -0.22, -0.62)
      g.line(gleam, 0.04, -0.1, -1.13, -0.05, -0.62)
    }
  }
  val next = Seeded(12)
  repeat(520) {
    val y = 400 - next().pow(1.8) * 130
    val x = next() * look.w * 0.95
    if (y < look.shore(x) + 5 || x > look.w * 0.55 + ((y - 232) / 172) * look.w * 0.34) return@repeat
    val size = clamp(spot.perM(y) * (0.05 + 0.09 * next()), 0.8, 4.0)
    g.fillStyle(alpha(if (next() < 0.5) spot.tint(0xffffff, 0.9) else near, 0.1 + 0.12 * next()))
    g.ellipse(x, y, size * 1.5, size * 0.8)
  }
}
