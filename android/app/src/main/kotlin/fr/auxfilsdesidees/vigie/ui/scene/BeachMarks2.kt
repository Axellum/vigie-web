package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * The landmarks of the second series of beaches (the first half of the site's `landmarks2.ts`), as those of `BeachMarks.kt`: a few
 * things drawn by hand at their real place, near their real size or larger so that they read. What stands on their sand is in
 * `BeachSand2.kt`.
 */

/** A closed shape of one colour through its points, two numbers each. */
internal fun Pen.shape(colour: Int, vararg points: Double) {
  fillStyle(colour)
  polygon(*points)
}

/** An open line through its points, two numbers each. */
internal fun Pen.line(colour: Int, width: Double, vararg points: Double) {
  strokeStyle(colour)
  lineWidth = width
  beginPath()
  for (i in points.indices step 2) lineTo(points[i], points[i + 1])
  stroke()
}

/** Half a disc, on its flat side. */
internal fun Pen.cupola(x: Double, y: Double, r: Double, colour: Int) {
  fillStyle(colour)
  beginPath()
  arc(x, y, r, r, 180.0, 180.0)
  fill()
}

/** The light of the horizon on the water, at the foot of what stands in it. */
internal fun foam(tones: Tones, share: Double): Int = alpha(mix(tones.horizon, ink(0xffffff), 0.6), share)

/** Larger than it is, from its foot. */
private fun Pen.enlarge(x: Double, foot: Double, wide: Double, high: Double) {
  translate(x, foot)
  scale(wide, high)
  translate(-x, -foot)
}

/** A row of tall houses: walls, a steep roof, chimneys and windows. [y]: their foot, [high]: to the eaves. */
private fun Pen.houses(spot: Spot, x: Double, to: Double, y: Double, high: Double, seed: Int, walls: IntArray, roof: Int, rise: Double) {
  val next = Seeded(seed)
  var at = x
  while (at < to - 4) {
    val wide = 9 + 10 * next()
    val tall = high * (0.8 + 0.35 * next())
    val top = y - tall
    val end = min(to, at + wide)
    fillStyle(spot.tint(walls[(next() * walls.size).toInt()], 0.8))
    fillRect(at, top, end - at + 0.3, tall + 2)
    shape(spot.tint(roof, 0.75), at - 0.5, top + 0.4, at + 2, top - rise, end - 2, top - rise, end + 0.5, top + 0.4)
    fillRect(at + 2, top - rise - 4, 2.0, 5.0)
    fillRect(end - 4, top - rise - 4, 2.0, 5.0)
    for (row in 0 until 4) {
      val sill = top + 3 + row * 6
      if (sill > y - 4) break
      var c = at + 2
      while (c < end - 3) {
        val on = spot.lit > 0.2 && next() < 0.4
        fillStyle(if (on) spot.tones.window else alpha(spot.tones.near, 0.34))
        fillRect(c, sill, 1.5, 2.6)
        c += 4
      }
    }
    at = end
  }
}

// ------------------------------------------------------------------------------------------------------------------ Saint-Malo

/** The walled town: its granite ramparts and their bastions, the tall houses over them and the spire of the cathedral. */
internal val RAMPARTS =
  Landmark(Place.Toward(azimuth = 233.0, metres = 500.0), before = 230.0) { g, spot ->
    val tint = spot.tint
    val near = spot.tones.near
    val foot = spot.y(3.0)
    val top = spot.y(17.0)
    val left = spot.x - 190 * spot.perM
    val right = spot.x + 270 * spot.perM
    val granite = tint(0xc9bba6, 0.8)
    val shade = tint(0x958777, 0.8)
    val coping = tint(0xe8ddc9, 0.8)
    g.houses(spot, left + 8, right - 10, top + 2, high = 22.0, seed = 31, intArrayOf(0xddd2c1, 0xcdbfa9, 0xe6dccb), roof = 0x4c5663, rise = 11.0)
    // The spire of Saint-Vincent.
    val x = spot.x + 26 * spot.perM
    val base = top - 26
    val slate = tint(0x8c8a86, 0.75)
    g.fillStyle(tint(0xd8cbb6, 0.8))
    g.fillRect(x - 7, base - 8, 14.0, 40.0)
    g.shape(slate, x - 7.5, base - 7, x, base - 66, x + 7.5, base - 7)
    g.line(slate, 1.2, x, base - 66, x, base - 74)
    g.fillStyle(alpha(near, 0.4))
    g.fillRect(x - 3, base - 2, 2.0, 8.0)
    g.fillRect(x + 1.5, base - 2, 2.0, 8.0)
    // The wall, battered at its foot, with a coping and two round bastions.
    g.shape(granite, left - 3, foot, left, top, right, top, right + 5, foot)
    g.fillStyle(coping)
    g.fillRect(left - 1, top - 1.8, right - left + 2, 2.4)
    for (at in doubleArrayOf(left + 6, lerp(left, right, 0.66), right - 2)) {
      g.fillStyle(across(at - 11, at + 11, listOf(Stop(0.0, granite), Stop(1.0, shade))))
      g.polygon(at - 11, foot + 2, at - 8, top - 2, at + 8, top - 2, at + 11, foot + 2)
      g.fillStyle(coping)
      g.fillRect(at - 9, top - 4, 18.0, 2.6)
    }
    g.line(alpha(shade, 0.55), 0.6, left, lerp(top, foot, 0.5), right, lerp(top, foot, 0.5))
    g.fillStyle(alpha(near, 0.4))
    var slit = left + 22
    while (slit < right - 14) {
      g.fillRect(slit, top + 4, 2.0, 3.0)
      slit += 17
    }
    if (spot.lit > 0.3) {
      var lamp = left + 30
      while (lamp < right) {
        g.glow(lamp, top + 8, 9.0, spot.tones.window, 0.5 * spot.lit)
        lamp += 52
      }
    }
  }

/** Saint-Malo: the Fort National on its rock, out in the sea. */
internal val FORT_NATIONAL =
  Landmark(Place.Toward(azimuth = 283.0, metres = 430.0)) { g, spot ->
    val tint = spot.tint
    val x = spot.x
    val sea = spot.y(0.0)
    val wall = tint(0xbcae99, 0.8)
    val shade = tint(0x8b7f70, 0.8)
    val rock = Rock(tint(0x9a8c7c, 0.8), tint(0xcdbfa9, 0.8))
    for ((dx, a, b) in listOf(to(-36.0, 17.0, 8.0), to(-14.0, 22.0, 11.0), to(14.0, 24.0, 12.0), to(36.0, 15.0, 8.0))) g.boulder(x + dx, sea - 3, a, b, rock)
    fun box(from: Double, to: Double, low: Double, high: Double, colour: Int) =
      g.shape(colour, x + from - 2, sea - low, x + from, sea - high, x + to, sea - high, x + to + 2, sea - low)
    box(-34.0, 30.0, 9.0, 25.0, wall)
    box(12.0, 34.0, 9.0, 30.0, shade)
    box(-22.0, -2.0, 24.0, 34.0, wall)
    g.shape(tint(0x4c5663, 0.75), x - 23, sea - 34, x - 12, sea - 43, x - 1, sea - 34)
    g.fillStyle(tint(0xe8ddc9, 0.8))
    g.fillRect(x - 35, sea - 27, 68.0, 2.0)
    g.line(alpha(spot.tones.near, 0.6), 0.8, x + 4, sea - 25, x + 4, sea - 45)
    g.fillStyle(tint(0xd8443a, 0.8))
    g.fillRect(x + 4, sea - 45, 9.0, 6.0)
    g.fillStyle(foam(spot.tones, 0.55))
    g.ellipse(x, sea + 4, 58.0, 2.0)
  }

// ------------------------------------------------------------------------------------------------------------------- Deauville

/** The seaside villas of Trouville across the mouth of the Touques, with their timbers and their high roofs. */
internal val VILLAS =
  Landmark(Place.Toward(azimuth = 60.0, metres = 900.0), before = 300.0) { g, spot ->
    val foot = spot.y(4.0)
    val timber = spot.tint(0x7c5542, 0.75)
    for ((dx, wide, high, rise) in
      listOf(to(-118.0, 24.0, 18.0, 16.0), to(-86.0, 36.0, 24.0, 18.0), to(-40.0, 22.0, 17.0, 15.0), to(62.0, 30.0, 20.0, 17.0), to(100.0, 22.0, 16.0, 13.0))) {
      val x = spot.x + dx
      val top = foot - high
      g.fillStyle(spot.tint(0xf3e7d0, 0.85))
      g.fillRect(x, top, wide, high)
      var post = x + 3
      while (post < x + wide - 2) {
        g.line(alpha(timber, 0.85), 0.8, post, top, post, foot)
        post += 5.5
      }
      g.line(timber, 1.0, x, top + high * 0.45, x + wide, top + high * 0.45)
      g.shape(
        spot.tint(0x9a5a48, 0.75),
        x - 2, top + 0.5,
        x + wide * 0.22, top - rise,
        x + wide * 0.42, top - rise * 0.55,
        x + wide * 0.66, top - rise * 1.15,
        x + wide + 2, top + 0.5,
      )
      g.fillStyle(if (spot.lit > 0.2) spot.tones.window else alpha(spot.tones.near, 0.35))
      var pane = x + 3
      while (pane < x + wide - 4) {
        g.fillRect(pane, top + 4, 2.2, 3.4)
        pane += 7
      }
    }
  }

private fun offshoreSail(azimuth: Double, metres: Double, high: Double, colour: Int) =
  Landmark(Place.Toward(azimuth, metres), away = ::ashore) { g, spot ->
    val x = spot.x
    val y = spot.y(0.0) + 1
    g.shape(spot.tint(colour, 0.85), x, y - high, x + high * 0.34, y - high * 0.12, x, y - high * 0.12)
    g.shape(spot.tint(0xdfe3e6, 0.7), x - 1.5, y - high * 0.85, x - high * 0.26, y - high * 0.12, x - 1.5, y - high * 0.12)
    g.shape(spot.tint(0xb9473f, 0.75), x - high * 0.3, y - high * 0.09, x + high * 0.4, y - high * 0.09, x + high * 0.3, y, x - high * 0.22, y)
  }

/** Deauville: a sail or two off the port. */
internal val OFFSHORE_SAILS = listOf(offshoreSail(24.0, 700.0, 30.0, 0x2d4a6b), offshoreSail(31.0, 1100.0, 18.0, 0xffffff), offshoreSail(37.0, 900.0, 22.0, 0xffffff))

// --------------------------------------------------------------------------------------------------------------------- Wissant

/** Cap Blanc-Nez: its chalk face with the grass on top, and the obelisk of the Dover Patrol. Drawn higher than it is. */
internal val BLANC_NEZ =
  Landmark(Place.Toward(azimuth = 40.0, metres = 3900.0), before = 900.0) { g, spot ->
    val x = spot.x
    val sea = spot.y(0.0) + 1.5
    val high = 62.0
    val chalk = spot.tint(0xfbf7ea, 0.92)
    val shade = spot.tint(0xcfc8b8, 0.85)
    fun up(share: Double) = sea - high * share
    g.shape(
      spot.tint(0x6f8d4f, 0.75),
      x - 86, sea,
      x - 75, up(0.3),
      x - 66, up(0.55),
      x - 52, up(0.86),
      x - 22, up(1.0),
      x + 8, up(0.93),
      x + 34, up(0.72),
      x + 62, up(0.8),
      x + 96, up(0.62),
      x + 160, up(0.56),
      x + 215, up(0.3),
      x + 300, sea,
    )
    // The face, cut in the green where the sea eats it.
    g.fillStyle(fall(up(1.0), sea, Stop(0.0, chalk), Stop(0.7, chalk), Stop(1.0, shade)))
    g.polygon(
      x - 86, sea,
      x - 75, up(0.3),
      x - 66, up(0.55),
      x - 52, up(0.8),
      x - 24, up(0.91),
      x + 4, up(0.8),
      x + 20, up(0.52),
      x + 38, up(0.62),
      x + 58, up(0.4),
      x + 80, sea,
    )
    for ((dx, from, to) in listOf(to(-60.0, 0.52, 0.06), to(-38.0, 0.82, 0.1), to(-10.0, 0.82, 0.16), to(30.0, 0.55, 0.08)))
      g.shape(alpha(shade, 0.85), x + dx, up(from), x + dx + 9, up(to), x + dx + 2, up(to))
    // The obelisk on its summit.
    val ox = x - 14
    val oy = up(0.97)
    g.shape(spot.tint(0xe9e2d2, 0.85), ox - 2.6, oy + 1, ox - 1.2, oy - 17, ox, oy - 20, ox + 1.2, oy - 17, ox + 2.6, oy + 1)
    g.fillStyle(foam(spot.tones, 0.6))
    g.ellipse(x - 10, sea + 1, 84.0, 1.3)
  }

// ------------------------------------------------------------------------------------------------------------------- Île de Ré

/** The lighthouse of Les Baleines, tall and eight-sided, and the old round tower beside it. Larger than at its distance. */
internal val BALEINES =
  Landmark(Place.Toward(azimuth = 276.0, metres = 1020.0)) { g, spot ->
    val tint = spot.tint
    val x = spot.x
    val foot = spot.y(5.0) + 2
    val high = 112.0
    val stone = tint(0xeee6d5, 0.88)
    val shade = tint(0xb9ae9b, 0.82)
    val dark = tint(0x3b4652, 0.75)
    g.shape(stone, x - 9, foot, x - 6, foot - high, x + 6, foot - high, x + 9, foot)
    g.shape(shade, x + 2.5, foot, x + 1.6, foot - high, x + 6, foot - high, x + 9, foot)
    // The gallery, the lantern and its dome.
    g.fillStyle(shade)
    g.fillRect(x - 9, foot - high - 3, 18.0, 4.0)
    g.fillStyle(dark)
    g.fillRect(x - 5, foot - high - 12, 10.0, 9.0)
    g.fillStyle(if (spot.lit > 0.3) ink(0xfff6d8) else tint(0xa9c3d0, 0.75))
    g.fillRect(x - 3, foot - high - 10.5, 6.0, 6.0)
    g.cupola(x, foot - high - 12, 6.0, dark)
    g.line(dark, 1.0, x, foot - high - 17, x, foot - high - 23)
    g.fillStyle(alpha(spot.tones.near, 0.34))
    var slit = 16.0
    while (slit < high - 10) {
      g.fillRect(x - 3, foot - slit - 4, 2.0, 4.5)
      slit += 19
    }
    // The old tower.
    g.fillStyle(tint(0xd8cbb2, 0.85))
    g.fillRect(x + 24, foot - 46, 13.0, 46.0)
    g.fillStyle(shade)
    g.fillRect(x + 32, foot - 46, 5.0, 46.0)
    g.fillRect(x + 22, foot - 49, 17.0, 4.0)
    g.fillStyle(dark)
    g.fillRect(x + 27, foot - 55, 7.0, 6.0)
    g.fillStyle(stone)
    g.fillRect(x - 20, foot - 12, 14.0, 12.0)
    g.shape(tint(0xb4634a, 0.75), x - 21, foot - 11.5, x - 13, foot - 20, x - 5, foot - 11.5)
    if (spot.lit > 0.3) g.glow(x, foot - high - 8, 34.0, spot.tones.window, 0.8 * spot.lit)
  }

/** Île de Ré: a fish lock, a half ring of dry stones that the tide covers and leaves. */
internal val FISH_LOCK =
  Landmark(Place.Toward(azimuth = 307.0, metres = 130.0)) { g, spot ->
    val rock = Rock(spot.tint(0x7d766b, 0.75), spot.tint(0xaaa291, 0.75))
    val sea = spot.y(0.0)
    for (i in 0..46) {
      val a = PI * (i / 46.0)
      val x = spot.x - 96 * cos(a) + (chance(i, 8) - 0.5) * 3
      g.boulder(x, sea + 4 - 17 * sin(a), 5 + 2.4 * chance(i, 9) - 1.8 * sin(a), 3.6 - 1.2 * sin(a), rock)
    }
  }

// ----------------------------------------------------------------------------------------------------------- Saint-Jean-de-Luz

/** The antenna on the summit of La Rhune. */
internal val RHUNE =
  // The summit as the relief draws it.
  Landmark(Place.Toward(azimuth = 167.04, metres = 9595.0)) { g, spot ->
    val top = spot.crest() ?: spot.y(760.0)
    g.line(alpha(spot.tones.near, 0.7), 1.3, spot.x, top + 3, spot.x, top - 13)
    g.fillStyle(alpha(spot.tones.near, 0.6))
    g.fillRect(spot.x - 4, top - 1, 8.0, 3.0)
  }

/** A Basque house: white walls, a low wide roof of red tiles, its timbers and shutters red or green. */
private fun Pen.basque(spot: Spot, x: Double, foot: Double, wide: Double, high: Double, paint: Int) {
  val top = foot - high
  val white = spot.tint(0xfbf7ee, 0.9)
  val trim = spot.tint(paint, 0.85)
  fillStyle(white)
  fillRect(x, top, wide, high)
  shape(white, x - 4, top + 1, x + wide * 0.45, top - wide * 0.24, x + wide + 6, top + 4)
  line(spot.tint(0xb4523c, 0.85), 3.4, x - 5, top + 2, x + wide * 0.45, top - wide * 0.25, x + wide + 7, top + 5)
  var timber = x + wide * 0.18
  while (timber < x + wide * 0.9) {
    line(trim, 1.1, timber, top - wide * 0.1, timber, top + high * 0.3)
    timber += wide * 0.23
  }
  line(trim, 1.4, x, top + high * 0.3, x + wide, top + high * 0.3)
  for (row in 0 until 2) {
    val sill = top + high * (0.42 + row * 0.28)
    var at = x + wide * 0.14
    while (at < x + wide - 6) {
      fillStyle(if (spot.lit > 0.2 && chance(at, row.toDouble()) < 0.6) spot.tones.window else alpha(spot.tones.near, 0.5))
      fillRect(at, sill, 3.4, 5.0)
      fillStyle(trim)
      fillRect(at - 2, sill, 1.8, 5.0)
      fillRect(at + 3.6, sill, 1.8, 5.0)
      at += wide * 0.3
    }
  }
}

internal val BASQUE_FRONT =
  Landmark(Place.Toward(azimuth = 162.0, metres = 260.0)) { g, spot ->
    val foot = spot.y(4.0) + 1
    g.basque(spot, spot.x - 112, foot, 34.0, 30.0, 0xa8362f)
    g.basque(spot, spot.x - 74, foot - 1, 42.0, 40.0, 0x2f6b4c)
    g.basque(spot, spot.x - 27, foot, 36.0, 32.0, 0xa8362f)
    g.basque(spot, spot.x + 14, foot + 1, 30.0, 27.0, 0x2f6b4c)
    g.basque(spot, spot.x + 49, foot + 1, 38.0, 34.0, 0xa8362f)
    g.fillStyle(spot.tint(0xd9c9ac, 0.8))
    g.fillRect(spot.x - 122, foot, 218.0, 5.0)
  }

private fun tunaBoat(azimuth: Double, metres: Double, size: Double, hull: Int) =
  Landmark(Place.Toward(azimuth, metres), away = { it.weather.storm }) { g, spot ->
    val near = spot.tones.near
    g.save()
    g.translate(spot.x, spot.y(0.0) + 3)
    g.scale(size, size)
    g.shape(spot.tint(hull, 0.88), -24.0, -8.0, 20.0, -8.0, 29.0, -14.0, 23.0, 0.0, -20.0, 0.0)
    g.fillStyle(spot.tint(0xf7f1e4, 0.85))
    g.fillRect(-23.0, -10.0, 44.0, 2.4)
    g.fillRect(-12.0, -19.0, 15.0, 9.0)
    g.fillStyle(spot.tint(hull, 0.7))
    g.fillRect(-13.0, -21.0, 17.0, 2.4)
    g.fillStyle(alpha(near, 0.5))
    g.fillRect(-9.0, -17.0, 3.0, 3.0)
    g.fillRect(-3.0, -17.0, 3.0, 3.0)
    g.line(alpha(near, 0.7), 0.9, 10.0, -9.0, 10.0, -34.0)
    g.line(alpha(near, 0.5), 0.6, 10.0, -32.0, 27.0, -13.0)
    g.fillStyle(foam(spot.tones, 0.5))
    g.ellipse(0.0, 1.0, 31.0, 1.5)
    g.restore()
  }

/** Saint-Jean-de-Luz: the painted boats of the fishing harbour, at their moorings in the bay. */
internal val TUNA_BOATS = listOf(tunaBoat(214.0, 200.0, 1.1, 0x2f7f5c), tunaBoat(229.0, 330.0, 0.75, 0xc8473f), tunaBoat(242.0, 160.0, 1.25, 0x2f66b0))

// ------------------------------------------------------------------------------------------------------------------- Collioure

private val SOUTHERN_WALLS = intArrayOf(0xeaa88c, 0xf2d08a, 0xf6e8d0, 0xdd8f7c, 0xf3c9a0)

/** A row of southern houses, colourful, under low tiled roofs. */
private fun Pen.southern(spot: Spot, from: Double, to: Double, foot: Double, high: Double, seed: Int) {
  val next = Seeded(seed)
  var at = from
  while (at < to - 6) {
    val wide = 11 + 9 * next()
    val tall = high * (0.75 + 0.45 * next())
    val top = foot - tall
    val end = min(to, at + wide)
    fillStyle(spot.tint(SOUTHERN_WALLS[(next() * SOUTHERN_WALLS.size).toInt()], 0.85))
    fillRect(at, top, end - at + 0.3, tall)
    shape(spot.tint(0xb35a43, 0.82), at - 1, top + 0.4, at + 2.5, top - 5, end - 2.5, top - 5, end + 1, top + 0.4)
    var sill = top + 3.5
    while (sill < foot - 6) {
      var pane = at + 2.5
      while (pane < end - 3.5) {
        fillStyle(if (spot.lit > 0.2 && next() < 0.4) spot.tones.window else alpha(spot.tones.near, 0.42))
        fillRect(pane, sill, 2.2, 4.0)
        pane += 5
      }
      sill += 8
    }
    at = end
  }
}

/** Collioure: the houses behind its harbour. */
internal val COLLIOURE_HOUSES =
  Landmark(Place.Toward(azimuth = 1.0, metres = 380.0), before = 200.0) { g, spot ->
    val foot = spot.y(0.0) + 6
    g.southern(spot, spot.x - 90, spot.x + 34, foot - 14, 25.0, 71)
    g.southern(spot, spot.x - 80, spot.x + 46, foot, 21.0, 72)
  }

/** The rocks at the foot of the walls of Collioure. */
private fun rocksOfCollioure(spot: Spot) = Rock(spot.tint(0x9c8068, 0.8), spot.tint(0xcdb093, 0.8))

/** Collioure: the walls of the royal castle, above the water. Nearest of all: after the ground, which would cover its rocks. */
internal val ROYAL_CASTLE =
  Landmark(Place.Toward(azimuth = 346.0, metres = 272.0), before = 0.0) { g, spot ->
    val x = spot.x
    val foot = spot.y(0.0) + 8
    val wall = spot.tint(0xc2a27c, 0.82)
    val shade = spot.tint(0x977a5c, 0.82)
    g.enlarge(x, foot, 1.25, 1.3)
    fun block(from: Double, to: Double, high: Double, colour: Int) {
      g.shape(colour, x + from - 6, foot, x + from, foot - high, x + to, foot - high, x + to + 6, foot)
      var at = x + from
      while (at < x + to - 3) {
        g.fillRect(at, foot - high - 4, 5.0, 5.0)
        at += 9
      }
    }
    block(-150.0, -92.0, 34.0, shade)
    block(-100.0, -10.0, 52.0, wall)
    block(-60.0, -34.0, 82.0, shade)
    block(-20.0, 50.0, 40.0, wall)
    block(34.0, 62.0, 50.0, shade)
    g.fillStyle(alpha(spot.tones.near, 0.45))
    for ((a, h) in listOf(to(-86.0, 34.0), to(-70.0, 34.0), to(-50.0, 66.0), to(-4.0, 24.0), to(14.0, 24.0), to(44.0, 34.0))) g.fillRect(x + a, foot - h, 2.4, 5.0)
    val rock = rocksOfCollioure(spot)
    for (i in 0 until 34) g.boulder(x - 154 + i * 6.8 + 3 * chance(i, 4), foot + 1 + 3 * chance(i, 5), 4 + 6 * chance(i, 3), 3 + 4 * chance(i, 6), rock)
  }

/** The bell tower of Notre-Dame des Anges at the water's edge, its pink dome, and the church behind. Larger than at its distance. */
internal val COLLIOURE_TOWER =
  Landmark(Place.Toward(azimuth = 11.0, metres = 388.0)) { g, spot ->
    val tint = spot.tint
    val near = spot.tones.near
    val x = spot.x
    val foot = spot.y(0.0) + 5
    val stone = tint(0xdbb98f, 0.88)
    val shade = tint(0xa9855f, 0.85)
    val pink = tint(0xe59a86, 0.9)
    g.enlarge(x, foot, 1.3, 1.3)
    // The nave and its apse.
    g.fillStyle(tint(0xe3c7a0, 0.85))
    g.fillRect(x - 66, foot - 30, 66.0, 30.0)
    g.shape(tint(0xb9634a, 0.82), x - 70, foot - 29, x - 62, foot - 43, x - 6, foot - 43, x, foot - 29)
    g.fillStyle(alpha(near, 0.45))
    var window = x - 56
    while (window < x - 12) {
      g.fillRect(window, foot - 21, 3.0, 8.0)
      window += 14
    }
    // The tower.
    g.shape(stone, x - 14, foot, x - 13, foot - 72, x + 13, foot - 72, x + 14, foot)
    g.shape(shade, x + 3, foot, x + 3, foot - 72, x + 13, foot - 72, x + 14, foot)
    g.fillRect(x - 15.5, foot - 75, 31.0, 4.0)
    g.fillStyle(stone)
    g.fillRect(x - 10, foot - 90, 20.0, 15.0)
    g.fillStyle(shade)
    g.fillRect(x + 3, foot - 90, 7.0, 15.0)
    g.fillStyle(if (spot.lit > 0.2) spot.tones.window else alpha(near, 0.55))
    for ((a, h, tall) in listOf(to(-6.0, 86.0, 8.0), to(-7.0, 62.0, 7.0), to(-7.0, 38.0, 7.0))) g.fillRect(x + a, foot - h, 4.0, tall)
    // The dome and its lantern.
    g.fillStyle(pink)
    g.outline(
      to(x - 12, foot - 89),
      to(x - 13, foot - 110, x - 3, foot - 111, x, foot - 112),
      to(x + 3, foot - 111, x + 13, foot - 110, x + 12, foot - 89),
    )
    g.line(alpha(tint(0xb56a5c, 0.85), 0.8), 0.8, x + 4, foot - 90, x + 3, foot - 110)
    g.fillStyle(stone)
    g.fillRect(x - 3, foot - 118, 6.0, 7.0)
    g.cupola(x, foot - 118, 3.6, pink)
    g.line(alpha(near, 0.75), 0.9, x, foot - 121, x, foot - 130)
    // Its rocks and their reflection.
    val rock = rocksOfCollioure(spot)
    for (i in 0 until 11) g.boulder(x - 68 + i * 8.4, foot + 1, 6 + 2 * chance(i, 2), 3.5, rock)
    for (i in 0 until 8) {
      g.fillStyle(alpha(if (i < 5) stone else pink, 0.4 - i * 0.035))
      g.ellipse(x + (chance(i, 41) - 0.5) * 7, foot + 8 + i * 3.6, 11 - i * 0.8 + 4 * chance(i, 42), 1.0)
    }
    if (spot.lit > 0.3) g.glow(x, foot - 40, 46.0, spot.tones.window, 0.45 * spot.lit)
  }

// ---------------------------------------------------------------------------------------------------------------------- Cassis

/** The crest of Cap Canaille, from inland to the cape: from its middle, and above the sea (points of the drawing). */
private val CANAILLE_CREST =
  doubleArrayOf(
    -330.0, 40.0,
    -285.0, 58.0,
    -240.0, 52.0,
    -190.0, 72.0,
    -130.0, 92.0,
    -70.0, 108.0,
    -10.0, 128.0,
    40.0, 140.0,
    82.0, 152.0,
    112.0, 156.0,
    134.0, 146.0,
  )

/**
 * Cap Canaille: the ochre red wall that climbs from inland to the cape and falls sheer into the sea, its foot of scree and pines.
 * Composed: the relief near Cassis gives round hills cut short.
 */
internal val CANAILLE =
  Landmark(Place.Toward(azimuth = 124.0, metres = 2760.0)) { g, spot ->
    val tint = spot.tint
    val x = spot.x
    val sea = spot.y(0.0) + 2
    val deep = tint(0x8f4a38, 0.85)
    val pale = tint(0xeccb9a, 0.85)
    val pine = tint(0x46694f, 0.75)
    /** Points given from the middle of the cape and above the sea. */
    fun there(points: DoubleArray, down: Double = 0.0) = DoubleArray(points.size) { if (it % 2 == 0) x + points[it] else sea - points[it] + down }
    // The wall and its drop.
    g.fillStyle(fall(sea - 156, sea, Stop(0.0, tint(0xe0a066, 0.9)), Stop(0.45, tint(0xc2643f, 0.9)), Stop(1.0, deep)))
    g.polygon(*there(to(-340.0, -4.0) + CANAILLE_CREST + to(142.0, 104.0, 152.0, 92.0, 156.0, 40.0, 170.0, 20.0, 188.0, -1.0)))
    // Its ribs and gullies.
    for (i in 0 until 17) {
      val dx = -200 + i * 21 + 9 * chance(i, 5)
      val top = if (i < 16) 62 + (dx + 200) * 0.25 else 100.0
      val low = top * (0.35 + 0.2 * chance(i, 6))
      g.shape(alpha(deep, 0.55), *there(to(dx, top - 6, dx + 7, low, dx + 2, low - 8, dx - 3, low)))
      g.shape(alpha(pale, 0.5), *there(to(dx + 3, top - 8, dx + 9, low + 6, dx + 6, top - 12)))
    }
    // The pale band of its strata, along the lean of the crest.
    g.line(alpha(pale, 0.8), 3.2, *there(CANAILLE_CREST, down = 13.0))
    g.line(alpha(deep, 0.8), 1.6, *there(CANAILLE_CREST, down = 31.0))
    g.line(pine, 3.4, *there(CANAILLE_CREST.copyOf(16)))
    // The scree and its pines down to the water.
    g.shape(tint(0xa7865f, 0.75), *there(to(-340.0, -4.0, -300.0, 30.0, -200.0, 38.0, -110.0, 46.0, -30.0, 36.0, 50.0, 30.0, 120.0, 12.0, 170.0, -1.0)))
    val next = Seeded(33)
    repeat(260) {
      val dx = -330 + next() * 450
      val up = next() * (if (dx < -100) 36.0 else 34 - (dx + 100) * 0.12)
      g.fillStyle(mix(pine, spot.tones.near, 0.22 * next()))
      g.ellipse(x + dx, sea - max(1.0, up), 3 + 4 * next(), 2 + 2.6 * next())
    }
    g.fillStyle(foam(spot.tones, 0.55))
    g.ellipse(x + 20, sea + 1.5, 176.0, 1.4)
  }

/** Cassis: the tall painted houses of its harbour, and its quay. */
internal val CASSIS_HARBOUR =
  Landmark(Place.Toward(azimuth = 104.0, metres = 430.0)) { g, spot ->
    val foot = spot.y(0.0) + 7
    g.southern(spot, spot.x - 96, spot.x + 26, foot - 16, 26.0, 81)
    g.southern(spot, spot.x - 110, spot.x + 44, foot, 27.0, 82)
    g.fillStyle(spot.tint(0xd9c7a4, 0.85))
    g.fillRect(spot.x - 116, foot - 1, 166.0, 5.0)
  }

/** The castle of Cassis on its height. */
internal val CASSIS_CASTLE =
  Landmark(Place.Toward(azimuth = 117.0, metres = 615.0), before = 200.0) { g, spot ->
    val x = spot.x
    val foot = spot.y(95.0)
    val wall = spot.tint(0xe0c49a, 0.85)
    val shade = spot.tint(0xab8f6b, 0.82)
    // The wooded hill it stands on, down to behind the harbour.
    val low = spot.y(0.0) + 4
    g.shape(
      spot.tint(0x8c8a62, 0.8),
      x - 150, low,
      x - 108, foot + 34,
      x - 76, foot + 20,
      x - 48, foot + 7,
      x - 8, foot + 3,
      x + 34, foot + 6,
      x + 58, foot + 22,
      x + 92, foot + 33,
      x + 140, low,
    )
    for (i in 0 until 46) {
      val dx = -110 + chance(i, 61) * 210
      val down = 12 + 26 * chance(i, 62) + abs(dx) * 0.16
      g.fillStyle(spot.tint(if (chance(i, 63) < 0.5) 0x4f6e4c else 0x5f7a50, 0.75))
      g.ellipse(x + dx, min(low - 2, foot + down), 4 + 4 * chance(i, 64), 3 + 2 * chance(i, 65))
    }
    fun tower(from: Double, wide: Double, high: Double, colour: Int) {
      g.fillStyle(colour)
      g.fillRect(x + from, foot - high, wide, high + 8)
      var at = 0.0
      while (at < wide - 2) {
        g.fillRect(x + from + at, foot - high - 3.4, 3.0, 4.0)
        at += 5
      }
    }
    tower(-34.0, 60.0, 14.0, wall)
    tower(-38.0, 12.0, 25.0, shade)
    tower(-4.0, 15.0, 31.0, wall)
    tower(20.0, 11.0, 22.0, shade)
    g.fillStyle(if (spot.lit > 0.2) spot.tones.window else alpha(spot.tones.near, 0.45))
    for ((a, h) in listOf(to(-24.0, 9.0), to(2.0, 22.0), to(2.0, 12.0), to(24.0, 14.0))) g.fillRect(x + a, foot - h, 2.0, 3.4)
  }

private fun pointu(azimuth: Double, metres: Double, size: Double, hull: Int) =
  Landmark(Place.Toward(azimuth, metres), away = { it.weather.storm }) { g, spot ->
    g.save()
    g.translate(spot.x, spot.y(0.0) + 4)
    g.scale(size, size)
    g.fillStyle(spot.tint(hull, 0.88))
    g.outline(to(-23.0, -10.0), to(0.0, -5.0, 23.0, -11.0), to(17.0, 1.0, 0.0, 1.0), to(-17.0, 1.0, -23.0, -10.0))
    g.line(spot.tint(0xf0b332, 0.85), 1.6, -20.0, -7.0, 0.0, -4.0, 20.0, -8.0)
    g.line(spot.tint(0x7a5438, 0.8), 1.4, 23.0, -10.0, 24.0, -16.0)
    g.line(alpha(spot.tones.near, 0.7), 0.8, -2.0, -6.0, -2.0, -27.0)
    g.fillStyle(foam(spot.tones, 0.5))
    g.ellipse(0.0, 2.0, 26.0, 1.5)
    g.restore()
  }

/** Cassis: its pointus moored off the sand. */
internal val POINTUS = listOf(pointu(141.0, 120.0, 1.15, 0x2f66b0), pointu(152.0, 190.0, 0.75, 0xf7f1e4), pointu(161.0, 100.0, 1.3, 0xc8473f))

// ------------------------------------------------------------------------------------------------------------------------ Nice

/** The Negresco: its white front and its pink dome on the corner. Larger than at its distance. */
internal val NEGRESCO =
  Landmark(Place.Toward(azimuth = 266.0, metres = 607.0), before = 200.0) { g, spot ->
    val tint = spot.tint
    val near = spot.tones.near
    val x = spot.x
    val foot = spot.y(5.0) + 3
    val white = tint(0xfbf3e4, 0.9)
    val shade = tint(0xcdbfac, 0.85)
    val pink = tint(0xde8f86, 0.9)
    val green = tint(0x6f9a8c, 0.82)
    g.enlarge(x, foot, 1.3, 1.3)
    g.fillStyle(white)
    g.fillRect(x - 6, foot - 46, 84.0, 46.0)
    g.shape(green, x - 6, foot - 45, x + 2, foot - 56, x + 70, foot - 56, x + 78, foot - 45)
    for (row in 0 until 4) {
      var at = x + 14
      while (at < x + 74) {
        g.fillStyle(if (spot.lit > 0.2 && chance(at, row.toDouble()) < 0.5) spot.tones.window else alpha(near, 0.34))
        g.fillRect(at, foot - 40 + row * 9.4, 2.6, 5.0)
        at += 7
      }
    }
    // The round corner tower and its dome.
    g.fillStyle(white)
    g.fillRect(x - 13, foot - 57, 24.0, 57.0)
    g.fillStyle(shade)
    g.fillRect(x + 3, foot - 57, 8.0, 57.0)
    g.fillRect(x - 15, foot - 60, 28.0, 3.4)
    g.fillStyle(pink)
    g.outline(
      to(x - 13, foot - 59),
      to(x - 15, foot - 80, x - 5, foot - 84, x - 1, foot - 85),
      to(x + 3, foot - 84, x + 13, foot - 80, x + 11, foot - 59),
    )
    for (dx in doubleArrayOf(-7.0, -1.0, 5.0)) g.line(alpha(green, 0.8), 0.8, x + dx, foot - 61, x - 1 + (dx + 1) * 0.3, foot - 82)
    g.fillStyle(white)
    g.fillRect(x - 4, foot - 90, 6.0, 6.0)
    g.cupola(x - 1, foot - 90, 3.4, green)
    g.line(alpha(near, 0.7), 0.8, x - 1, foot - 92, x - 1, foot - 100)
    if (spot.lit > 0.3) g.glow(x + 30, foot - 16, 60.0, spot.tones.window, 0.4 * spot.lit)
  }
