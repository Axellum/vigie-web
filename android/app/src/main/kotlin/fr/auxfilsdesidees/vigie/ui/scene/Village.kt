package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * The foreground of a mountain (the site's `village.ts`): the woods of the valley in the mist, the village around its church, and
 * the firs that frame it. Composed, never a survey: only the side it stands on is the real one. Its roofs, its ground and its firs
 * are white when the snow comes down to it.
 *
 * What the villages of the site's other mountains add (walls of stone, other towers, a fence, a tree) comes with those mountains.
 */

/** How the village of a mountain is composed, as in the site's `scenes.ts`. */
internal class VillageStyle(
  /** Where the church stands across the scene, 0 to 1. */
  val church: Double,
  /** How many houses. */
  val count: Int,
  /** The altitude of the village: its roofs are white when the snow comes down to it. */
  val altitudeM: Int,
  /** The tall firs of the edge: how far from it (share of the width), and their height. */
  val firs: List<Pair<Double, Double>>,
  /** What the random places of the houses start from. */
  val seed: Int,
)

/** [light]: the side the light comes from, 1 the right, -1 the left; [turned]: the way the houses turn their long side, the same at every hour. */
private class HouseLook(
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
  val dome: Int,
)

private val WINDOWS = listOf(-0.27 to 0.68, 0.0 to 0.72, 0.27 to 0.68, -0.27 to 0.2, 0.22 to 0.2)

/** A house from the front, [s] wide: a broad roof, a pale ground floor under a floor of wood. */
private fun drawHouse(g: Pen, x: Double, y: Double, s: Double, q: HouseLook, k: Int) {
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

/** The church, [s] high, its tower under an onion dome. */
private fun drawChurch(g: Pen, x: Double, y: Double, s: Double, q: HouseLook) {
  val wide = s * 0.17
  val body = s * 0.55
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
  // The tower, its opening, its clock.
  twoTones(q.wall, mix(q.wall, q.dark, 0.34)) { g.rect(x - wide / 2, top, wide, body) }
  val dark = mix(q.pane, q.dark, 0.3)
  g.fillStyle(dark)
  opening(x, wide * 0.15, top + s * 0.13, top + s * 0.05)
  g.disc(x, top + s * 0.2, wide * 0.17, mix(q.wall, WHITE, 0.4))
  g.fillStyle(mix(q.wall, q.dark, 0.15))
  g.fillRect(x - wide * 0.58, top - s * 0.012, wide * 1.16, s * 0.024)
  // An onion dome, a lantern above it, a smaller dome and its spire.
  val height = s * 0.17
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
  dome(top, wide * 0.78, height)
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

/** The ground the village stands on: a rise, higher under the church. */
private fun riseOf(v: VillageStyle, w: Double): (Double) -> Double {
  val church = w * v.church
  return { x -> 352 - 17 * exp(-((x - church) / 150).pow(2)) - 5 * noise(x / 60, 3) }
}

/** What the village needs of an hour: the side the light comes from ([side]) and the altitude of the snow, null for none. */
internal class VillageHour(val sky: SkyColours, val hills: MountainColours, val light: Light, val side: Int, val snowFromM: Double?)

private class House(val x: Double, val y: Double, val s: Double, val k: Int)

internal fun drawVillage(g: Pen, w: Double, v: VillageStyle, h: VillageHour) {
  val hills = h.hills
  val (day, night, gold, grey) = h.light
  val church = w * v.church
  val rise = riseOf(v, w)
  val white = h.snowFromM != null && h.snowFromM <= v.altitudeM + 80
  val lit = clamp(night * 1.15 + grey * 0.35 + gold * 0.45)
  fun inLight(rgb: Int) = mix(mix(ink(rgb), hills.dark, clamp(night * 0.74)), hills.mist, 0.1 + 0.1 * grey)
  fun warm(rgb: Int) = mix(inLight(rgb), hills.snow1, 0.18 * gold)
  val look =
    HouseLook(
      light = h.side,
      turned = if (v.church < 0.5) 1 else -1,
      lit = lit,
      dark = hills.dark,
      wood1 = warm(0x8a5a3c),
      wood2 = warm(0x5d3d2e),
      wall = warm(0xefe4d2),
      roofLit = if (white) hills.snow1 else inLight(0x8b7f7c),
      roofShade = if (white) mix(hills.snow3, hills.snow2, 0.35) else inLight(0x5f5558),
      pane = inLight(0x3f4c5c),
      lamp = h.sky.window,
      dome = inLight(0x7d9aa0),
    )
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
  g.fillStyle(fall(330.0, 402.0, Stop(0.0, soilLit), Stop(0.45, mix(soilLit, soilShade, 0.55)), Stop(1.0, mix(soilShade, hills.dark, 0.16))))
  g.ground(w, 4.0, rise)
  for (i in 0..2) {
    val y = 364.0 + i * 13
    g.fillStyle(fall(y - 9, y + 22, Stop(0.0, alpha(soilLit, 0.75)), Stop(0.3, alpha(soilShade, 0.35)), Stop(1.0, alpha(soilShade, 0.0))))
    g.ground(w, 5.0) { y - 9 * noise(it / 95 + i * 3.1, 40 + i) + 4 * i }
  }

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
      drawHouse(g, o.x, o.y, o.s, look, o.k)
      if (white) {
        g.fillStyle(alpha(hills.snow1, 0.55))
        g.ellipse(o.x, o.y + 0.6, o.s * 0.62, 1.3)
      }
    }
  things += (rise(church) + 4) to { drawChurch(g, church, rise(church) + 5, 52.0, look) }
  val wood = Seeded(77)
  for (i in 0 until 26) {
    val x = church + (wood() + wood() - 1) * 230
    val y = rise(x) + 2 + wood() * 34
    if (houses.any { abs(it.x - x) < it.s * 0.8 && it.y < y + 9 && it.y > y - 22 }) continue
    if (abs(x - church) < 14) continue
    val tall = 9 + 13 * chance(i, 78)
    things += y to { g.fir(x, y, tall, mix(firColour, hills.mist, 0.16), i.toDouble()) }
  }
  things.sortedBy { it.first }.forEach { it.second() }

  // 4. What frames the scene, on the free side.
  val black = mix(hills.dark, hills.forest2, 0.12)
  v.firs.forEachIndexed { k, (u, tall) ->
    val x = if (v.church < 0.5) w * (1 - u) else w * u
    g.fir(x, 408.0, tall, black, k + 1.0)
    if (white) drawFirSnow(g, x, tall, h.side, alpha(hills.snow2, 0.5 - 0.25 * night))
  }

  if (lit > 0.12) {
    for (o in houses) if (chance(o.k, 9) < 0.55) g.glow(o.x, o.y - 4, o.s * 1.5, h.sky.window, 0.3 * lit)
    g.glow(church, rise(church) - 14, 46.0, h.sky.window, 0.34 * lit)
    g.glow(church, rise(church) + 10, 150.0, h.sky.window, 0.2 * lit)
  }
}

/** The snow on the lit side of a tall fir. */
private fun drawFirSnow(g: Pen, x: Double, tall: Double, side: Int, colour: Int) {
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
