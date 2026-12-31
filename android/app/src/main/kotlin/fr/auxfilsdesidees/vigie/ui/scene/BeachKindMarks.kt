package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * How each made-up beach is drawn (the site's `beachKindStyles.ts`): what lies on its sand, stands on its shore and moves before the
 * eye. No sign, no church, no lighthouse: nothing one could look for on the spot. Heights and widths in the points of the scene.
 */

/** A line through [count] points worked out one by one. */
private inline fun Pen.trace(count: Int, at: (Int) -> Pair<Double, Double>) {
  beginPath()
  for (i in 0 until count) at(i).let { (x, y) -> lineTo(x, y) }
  stroke()
}

// ------------------------------------------------------------------------------------------------------ the sand and its dune

private const val STAKES = 46

/** A fence of chestnut stakes half fallen on the foot of the dune. */
private val DUNES_FENCE = OnSand { g, spot, _ ->
  val w = spot.look.w
  fun x(u: Double) = w * lerp(1.02, 0.7, u.pow(0.8))
  fun y(u: Double) = lerp(368.0, 262.0, u.pow(0.62))
  fun h(u: Double) = lerp(40.0, 9.0, u.pow(0.7))
  g.strokeStyle(mix(spot.tint(0x8f7a62, 0.75), spot.tones.near, 0.12))
  g.roundCaps()
  for (i in 0 until STAKES) {
    val u = i / STAKES.toDouble()
    val high = h(u)
    g.lineWidth = max(0.5, high * 0.052)
    g.beginPath()
    g.moveTo(x(u), y(u) + 2)
    g.lineTo(x(u) + (chance(i, 6) - 0.45) * 0.2 * high, y(u) - high * (0.8 + 0.25 * chance(i, 8)))
    g.stroke()
  }
  g.lineWidth = 0.8
  for (up in doubleArrayOf(0.3, 0.68))
    g.trace(STAKES + 1) { i ->
      val u = i / STAKES.toDouble()
      x(u) to y(u) - h(u) * up
    }
}

private fun dunesGrass(g: Pen, spot: SandSpot, gust: Double, wave: (Int, Double) -> Double) {
  val w = spot.look.w
  val sand = spot.tones.sand
  val colour = mix(mix(spot.tones.near, sand, 0.12), ink(0x8a8f4a), 0.34 * spot.day)
  drawGrass(g, Blades(w * 0.7, w + 8, (w / 8).roundToInt(), 40.0, mix(colour, sand, 0.4), seed = 5), gust, { 396 - 34 * smooth(w * 0.72, w, it) }, wave)
  drawGrass(g, Blades(w * 0.79, w + 8, (w / 9).roundToInt(), 58.0, colour, seed = 7), gust, { 408 - 22 * smooth(w * 0.78, w, it) }, wave)
  drawGrass(g, Blades(-8.0, w * 0.09, (w / 26).roundToInt(), 26.0, colour, seed = 6), gust, { 404.0 }, wave)
}

// ----------------------------------------------------------------------- the pebbles under the cliffs, the rocks of the cove

private class Placed(val share: Double, val y: Double, val wide: Double, val high: Double, val turn: Double)

private fun Pen.rocks(w: Double, rock: Rock, places: List<Placed>) = places.forEach { boulder(w * it.share, it.y, it.wide, it.high, rock, it.turn) }

private val UNDER_THE_CLIFF = listOf(Placed(0.02, 384.0, 44.0, 25.0, 0.1), Placed(0.105, 398.0, 30.0, 15.0, -0.1), Placed(0.0, 344.0, 24.0, 15.0, 0.2), Placed(0.17, 404.0, 17.0, 8.0, 0.0))

private val PEBBLES = OnSand { g, spot, _ ->
  val look = spot.look
  val next = Seeded(12)
  val pale = spot.tint(0xffffff, 0.9)
  repeat(620) {
    val y = 402 - next().pow(1.7) * 150
    val x = next() * look.w
    if (y < look.shore(x) + 7) return@repeat
    val size = spot.perM(y) * (0.05 + 0.1 * next())
    g.fillStyle(alpha(if (next() < 0.5) pale else spot.tones.near, 0.1 + 0.13 * next()))
    g.ellipse(x, y, size * 1.6, size * 0.8)
  }
  g.rocks(look.w, Rock(spot.tint(0xaaa398, 0.8), spot.tint(0xe6dfd0, 0.85)), UNDER_THE_CLIFF)
}

private fun coveRock(spot: SandSpot) = Rock(spot.tint(0xc4a27e, 0.8), spot.tint(0xefd8b8, 0.85))

private val IN_THE_COVE = listOf(Placed(0.985, 392.0, 66.0, 38.0, 0.1), Placed(0.865, 405.0, 42.0, 19.0, -0.1), Placed(0.0, 396.0, 50.0, 30.0, 0.12), Placed(0.1, 408.0, 30.0, 13.0, 0.0))

private val COVE_ROCKS = OnSand { g, spot, _ -> g.rocks(spot.look.w, coveRock(spot), IN_THE_COVE) }

/** Three rocks in the water, and the foam at their feet. */
private fun rocksInWater(g: Pen, spot: SandSpot) {
  val middle = spot.look.w / 2
  g.boulder(middle - 35, 262.0, 9.0, 5.0, coveRock(spot))
  g.boulder(middle - 16, 263.0, 13.0, 8.0, coveRock(spot))
  g.boulder(middle + 6, 264.0, 8.0, 4.0, coveRock(spot))
  g.fillStyle(alpha(spot.tint(0xffffff, 0.9), 0.45))
  g.ellipse(middle - 14, 267.5, 34.0, 1.5)
}

// ------------------------------------------------------------------------------------------------------- the sea front of a town

private val FRONTS = intArrayOf(0xf3e7cf, 0xe9cdb6, 0xdfe6e4, 0xf0d9a8, 0xe2b9a4, 0xf6f0e2, 0xcfdbe0)
private val AWNINGS = intArrayOf(0xc9574a, 0xf5efe0, 0x3f7f9a)
private val LAMPS = doubleArrayOf(0.1, 0.17, 0.27, 0.41, 0.6, 0.86)

/** Houses side by side, smaller and paler as they go away; the wall of the promenade and its lamps. */
private fun seaFront(g: Pen, spot: SandSpot, light: Light) {
  val w = spot.look.w
  val tones = spot.tones
  val near = tones.near
  val tint = spot.tint
  val lit = litOf(light)
  val on = lit > 0.15
  /** From the far end of the front, 0, to the edge of the scene, 1. */
  fun along(u: Double) = w / 2 + lerp(52.0, 372.0, u)
  fun soil(x: Double) = 222 + 32 * smooth(62.0, 330.0, x - w / 2)
  fun clear(u: Double) = 0.45 + 0.4 * u
  val next = Seeded(8)
  var u = 0.03
  var i = 0
  while (u < 1.7) {
    val close = clamp(u)
    val wide = lerp(0.028, 0.15, close) * (0.85 + 0.4 * next())
    val left = along(u)
    val right = along(u + wide)
    val across = right - left
    val foot = soil(left) - 3.4 * close - 0.6
    val h = lerp(9.0, 84.0, clamp(u + wide / 2).pow(0.9)) * (0.78 + 0.42 * next())
    val top = foot - h
    val s = lerp(0.18, 1.0, close)
    val front = tint(FRONTS[i % FRONTS.size], clear(u))
    g.fillStyle(front)
    g.fillRect(left, top, across + 0.4, h + 12)
    g.fillStyle(fall(top, foot, Stop(0.0, alpha(tones.mist, 0.0)), Stop(1.0, alpha(tones.mist, 0.22))))
    g.fillRect(left, top, across + 0.4, h + 3)
    val edge = max(0.6, across * 0.05)
    g.fillStyle(alpha(near, 0.13))
    g.fillRect(right - edge, top, edge, h)
    if (i % 3 != 1) g.shape(tint(0x6b7788, clear(u)), left - s, top + 0.4, left + 3.4 * s, top - 10 * s, right - 3.4 * s, top - 10 * s, right + s, top + 0.4)
    else {
      g.fillStyle(mix(front, WHITE, 0.25))
      g.fillRect(left - 0.8 * s, top - 1.6 * s, across + 1.6 * s, 2 * s)
    }
    val columns = max(2, (across / (10.5 * s)).roundToInt())
    val floors = max(1, floor((h - 13 * s) / (12.5 * s)).toInt())
    for (level in 0 until floors)
      for (c in 0 until columns) {
        val x = left + ((c + 0.5) * across) / columns
        val y = top + 5 * s + level * 12.5 * s
        g.fillStyle(if (on && chance(i * 31 + level * 7 + c, 4) < 0.5 * lit) alpha(tones.window, 0.95) else mix(tint(0x5f7486, 0.55), near, 0.18))
        g.fillRect(x - 1.7 * s, y, 3.4 * s, 6.4 * s)
        if (level % 2 == 1 && s > 0.45) {
          g.fillStyle(alpha(mix(near, front, 0.35), 0.55))
          g.fillRect(x - 2.8 * s, y + 6.6 * s, 5.6 * s, s)
        }
      }
    // The ground floor: a window under its awning.
    g.fillStyle(if (on) alpha(tones.window, 0.35 + 0.5 * lit) else mix(tint(0x5f7486, 0.5), near, 0.25))
    g.fillRect(left + across * 0.1, foot - 8.5 * s, across * 0.8, 7.5 * s)
    g.shape(
      tint(AWNINGS[i % AWNINGS.size], clear(u)),
      left + across * 0.07, foot - 9.5 * s,
      right - across * 0.07, foot - 9.5 * s,
      right - across * 0.02, foot - 5.8 * s,
      left + across * 0.02, foot - 5.8 * s,
    )
    u += wide
    i++
  }
  val xs = List(ceil(w / 4).toInt() + 6) { it * 4.0 }.filter { it > along(0.0) - 4 }
  fun close(x: Double) = clamp((x - along(0.0)) / (along(1.0) - along(0.0)))
  fun band(colour: Int, from: (Double) -> Double, to: (Double) -> Double) {
    g.fillStyle(colour)
    g.beginPath()
    for (x in xs) g.lineTo(x, soil(x) + from(x))
    for (x in xs.asReversed()) g.lineTo(x, soil(x) + to(x))
    g.closePath()
    g.fill()
  }
  band(tint(0xf1e9d8, 0.8), { -2.6 * close(it) - 0.4 }, { 2 * close(it) + 1 })
  band(mix(tint(0xc8bca6, 0.75), near, 0.12), { 2 * close(it) }, { 13 * close(it) + 1.5 })
  for (at in LAMPS) {
    val x = along(at)
    val y = soil(x)
    val h = lerp(11.0, 58.0, at)
    g.strokeStyle(mix(near, tones.far, 0.3 * (1 - at)))
    g.lineWidth = max(0.6, 1.7 * at)
    g.beginPath()
    g.moveTo(x, y + 1)
    g.lineTo(x, y - h)
    g.quadraticCurveTo(x, y - h * 1.09, x - h * 0.1, y - h * 1.07)
    g.stroke()
    val lampX = x - h * 0.11
    val lampY = y - h * 1.04
    g.disc(lampX, lampY, max(0.7, 2.3 * at), if (lit > 0.2) tones.window else mix(near, WHITE, 0.55))
    if (lit > 0.2) g.glow(lampX, lampY, 8 + 26 * at, tones.window, 0.7 * lit)
  }
}

private val TOWN_PARASOLS =
  parasolsAt(
    listOf(
      Parasol(0.67, 292.0, 0xd9574a),
      Parasol(0.76, 303.0, 0xf6efe2),
      Parasol(0.86, 316.0, 0x3b86b8),
      Parasol(0.7, 324.0, 0xf0b542),
      Parasol(0.94, 346.0, 0xd9574a),
      Parasol(0.79, 360.0, 0xf6efe2),
    )
  )

// ------------------------------------------------------------------------------------------------------------ the coconut trees

/** A leaf of a coconut tree: the way it goes, its length and its fall, as shares of the height. */
private class Leaf(val way: Double, val long: Double, val drop: Double)

/** Few, with sky between them. */
private val LEAVES =
  listOf(
    Leaf(-2.95, 0.4, 0.3),
    Leaf(-0.2, 0.42, 0.3),
    Leaf(-3.35, 0.31, 0.34),
    Leaf(0.2, 0.33, 0.34),
    Leaf(-2.45, 0.39, 0.2),
    Leaf(-0.72, 0.4, 0.2),
    Leaf(-1.98, 0.3, 0.12),
    Leaf(-1.2, 0.33, 0.12),
  )

private val NUTS = listOf(-0.02 to 0.018, 0.015 to 0.022, -0.002 to 0.032)

private fun Pen.coconutTree(x: Double, y: Double, h: Double, lean: Double, colour: Int, pale: Int, wave: (Int, Double) -> Double) {
  val top = x + lean * h
  val crown = y - h
  val thick = h * 0.017
  fun axis(u: Double) = x + lean * h * u.pow(1.75)
  fun half(u: Double) = thick * lerp(1.45, 0.62, u) + (if (u < 0.06) thick * 0.7 * (1 - u / 0.06) else 0.0)
  fillStyle(colour)
  beginPath()
  for (i in 0..24) (i / 24.0).let { lineTo(axis(it) - half(it), y - h * it) }
  for (i in 24 downTo 0) (i / 24.0).let { lineTo(axis(it) + half(it), y - h * it) }
  closePath()
  fill()
  strokeStyle(alpha(mix(colour, pale, 0.6), 0.5))
  lineWidth = h * 0.003
  beginPath()
  for (i in 1 until 30) {
    val u = i / 30.0
    val px = axis(u)
    val py = y - h * u
    val b = half(u)
    moveTo(px - b, py)
    quadraticCurveTo(px, py + b * 0.6, px + b, py)
  }
  stroke()
  LEAVES.forEachIndexed { i, leaf ->
    val a = leaf.way + 0.03 * wave(1, i * 0.13)
    val l = leaf.long * h
    val endX = top + cos(a) * l
    val endY = crown + sin(a) * l * 0.62 + leaf.drop * l * 1.1
    val bendX = top + cos(a) * l * 0.55
    val bendY = crown + sin(a) * l * 0.9 - l * 0.16
    fun ribX(u: Double) = (1 - u) * (1 - u) * top + 2 * u * (1 - u) * bendX + u * u * endX
    fun ribY(u: Double) = (1 - u) * (1 - u) * crown + 2 * u * (1 - u) * bendY + u * u * endY
    // Two rows of pointed leaflets, the upper one paler.
    for (row in intArrayOf(1, -1)) {
      fillStyle(mix(colour, pale, (if (row * cos(a) < 0) 0.72 else 0.3) * (if (i > 3) 1.0 else 0.75)))
      beginPath()
      for (q in 1 until 20) {
        val u = q / 20.0
        val px = ribX(u)
        val py = ribY(u)
        val nx = ribX(u + 0.045)
        val ny = ribY(u + 0.045)
        val leaflet = l * 0.27 * sin(PI * clamp(0.2 + 0.74 * u)).pow(0.7)
        val b = atan2(ny - py, nx - px) + row * 0.72
        val tipX = px + cos(b) * leaflet
        val tipY = py + sin(b) * leaflet * 0.8 + leaflet * 0.3
        moveTo(px, py)
        quadraticCurveTo((px + tipX) / 2 + 1, (py + tipY) / 2 - leaflet * 0.12, tipX, tipY)
        quadraticCurveTo((nx + tipX) / 2, (ny + tipY) / 2, nx, ny)
      }
      fill()
    }
    strokeStyle(mix(colour, pale, 0.4))
    roundCaps()
    lineWidth = h * 0.0065
    trace(15) { q -> (q / 14.0).let { ribX(it) to ribY(it) } }
  }
  for ((dx, dy) in NUTS) disc(top + dx * h, crown + dy * h, h * 0.0155, mix(colour, ink(0x7a5a3a), 0.35))
}

private fun palms(g: Pen, spot: SandSpot, gust: Double, wave: (Int, Double) -> Double) {
  val w = spot.look.w
  val colour = mix(spot.tint(0x2c5a48, 0.6), spot.tones.near, 0.5)
  val pale = mix(colour, ink(0x5fae6a), 0.75 * spot.day)
  g.coconutTree(w * 0.035, 352.0, 172.0, 0.2, mix(colour, spot.tones.far, 0.14), pale, wave)
  g.coconutTree(w * 0.06, 412.0, 292.0, 0.42, colour, pale, wave)
  drawGrass(g, Blades(-8.0, w * 0.13, 46, 30.0, colour, seed = 6), gust, { 405.0 }, wave)
}

// ------------------------------------------------------------------------------------------------------------------- the styles

internal val BEACH_KIND_STYLES: Map<BeachKind, BeachStyle> =
  mapOf(
    BeachKind.SAND to BeachStyle(walker = Walker(0.46), onSand = DUNES_FENCE, near = ::dunesGrass),
    BeachKind.CLIFF to BeachStyle(ground = ink(0xb9b4ab), walker = Walker(0.36), onSand = PEBBLES),
    BeachKind.COVE to BeachStyle(walker = Walker(0.56), ashore = { g, spot, _ -> rocksInWater(g, spot) }, onSand = COVE_ROCKS),
    BeachKind.TOWN to BeachStyle(walker = Walker(0.42), ashore = { g, spot, h -> seaFront(g, spot, h.light) }, onSand = TOWN_PARASOLS),
    BeachKind.TROPICAL to BeachStyle(walker = Walker(0.6), near = ::palms),
  )
