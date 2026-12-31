package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/*
 * A village: its roofs close around a steeple, the vines before it, the hills behind.
 */

/** Where across the picture its church is. */
private const val HEART = 0.6

private val WALLS = intArrayOf(0xeedfc4, 0xe3cdaa, 0xf1e8d8, 0xd9bf9b)
private val ROOFS = intArrayOf(0xc0704f, 0xb5603f, 0xcb8260)
private val SHUTTERS = intArrayOf(0x6f8fa3, 0x7f9c7a, 0x9a5a4a, 0x8a93a3)
private val CYPRESSES = listOf(-137.8 to 30.0, -127.4 to 24.0, 130.0 to 27.0, 143.0 to 34.0)

/** The knoll it stands on. */
private fun knoll(w: Double, x: Double) = 318 - 40 * exp(-((x - w * HEART) / 165).pow(2)) - 3 * noise(x / 60, 3)

private class Cottage(val x: Double, val y: Double, val s: Double, val k: Int, val towards: Int, val long: Double, val floors: Int)

/** Its houses, none on another nor before the church, from the farthest to the nearest. */
private fun cottages(w: Double): List<Cottage> {
  val next = Seeded(12)
  val heart = w * HEART
  val top = knoll(w, heart)
  val out = ArrayList<Cottage>()
  var tries = 0
  while (tries++ < 900 && out.size < 34) {
    val f = out.size / 34.0
    val x = heart + (next() + next() - 1) * (150 + 50 * f) - 16
    val foot = knoll(w, x)
    val y = foot + 2 + next() * 42 * (0.45 + 0.65 * f)
    val s = 14.5 + 10 * (y - foot) / 40
    if (abs(x + s - heart) < 26 && y < top + 15) continue
    if (out.any { abs(it.x - x) < (it.s + s) * 0.8 && abs(it.y - y) < 7 }) continue
    val towards = if (next() < 0.5) 1 else -1
    val long = 0.9 + 0.9 * next()
    out += Cottage(x, y, s, out.size + 2, towards, long, if (next() < 0.45) 2 else 1)
  }
  return out.sortedBy { it.y }
}

internal class TownVillage : TownDrawing {
  override val seed = 402

  /** Its houses at the width it was last drawn at: read by the painting and by the screen, each on its thread. */
  @Volatile private var at: Pair<Double, List<Cottage>>? = null

  private fun houses(w: Double): List<Cottage> = (at?.takeIf { it.first == w } ?: (w to cottages(w)).also { at = it }).second

  override fun back(g: Pen, h: TownHour) {
    val w = h.w
    val hills = h.hills
    val heart = w * HEART
    val top = knoll(w, heart)
    drawHills(g, h, 262.0, 62.0, 71, 3)
    g.mistBand(h, 236.0, 306.0, 0.5)
    drawHedge(g, h, far = 0.42, tall = 9.0, seed = 5) { 302 - 7 * noise(it / 90, 14) }
    val meadow = if (h.white) hills.snow2 else hills.meadow1
    val shade = if (h.white) hills.snow3 else hills.meadow2
    g.fillStyle(fall(292.0, 340.0, Stop(0.0, mix(meadow, hills.mist, 0.42)), Stop(1.0, mix(shade, hills.mist, 0.25))))
    g.ground(w, 5.0) { 302 - 6 * noise(it / 90, 14) }
    g.fillStyle(fall(282.0, 350.0, Stop(0.0, mix(meadow, hills.mist, 0.12)), Stop(1.0, shade)))
    g.ground(w, 4.0) { knoll(w, it) }

    val houses = houses(w)
    val church = top + 9
    var built = false
    for (o in houses) {
      if (!built && church < o.y) {
        drawVillageChurch(g, h, heart, church, 92.0)
        built = true
      }
      drawHouse(g, h, o, shade)
    }
    if (!built) drawVillageChurch(g, h, heart, church, 92.0)

    // The cypresses of the churchyard, green all year.
    g.fillStyle(mix(h.shady(0x3f6b50, 0.06), hills.dark, 0.2))
    for ((dx, tall) in CYPRESSES) if (heart + dx <= w + 5) g.ellipse(heart + dx, knoll(w, heart + dx) + 14 - tall / 2, tall * 0.115, tall / 2)
    if (h.lit > 0.12) {
      g.warmth(heart, top - 26, 60.0, h.sky.window, 0.3 * h.lit)
      g.warmth(heart, top + 22, 190.0, h.sky.window, 0.16 * h.lit)
      for (o in houses) if (chance(o.k, 9) < 0.5) g.warmth(o.x + o.s, o.y - 5, o.s * 1.5, h.sky.window, 0.24 * h.lit)
    }
    g.mistBand(h, 326.0, 372.0, 0.3)
  }

  private fun drawHouse(g: Pen, h: TownHour, o: Cottage, grass: Int) {
    val style = HouseStyle(o.k, WALLS[o.k % 4], ROOFS[o.k % 3], SHUTTERS[o.k % 4], o.long, o.towards, o.floors, share = 0.7)
    drawCottage(g, h, o.x, o.y, o.s, style, far = 0.05)
    // The grass at the foot of its walls.
    g.fillStyle(alpha(mix(grass, h.hills.dark, 0.3), 0.4))
    g.leaning(o.x + o.towards * o.s * (0.5 + o.long / 2), o.y + 0.5, o.s * (0.6 + o.long / 2), 1.9, -0.05 * o.towards)
    if (chance(o.k, 6) < 0.55) drawLeafy(g, h, o.x - o.towards * o.s * 0.5, o.y + 2, 15 + 9 * chance(o.k, 7), seed = o.k, leaf = 0x6d9455, far = 0.05)
  }

  override fun front(g: Pen, h: TownHour) {
    val w = h.w
    val hills = h.hills
    val lit = if (h.white) hills.snow1 else h.sunny(if (h.season == Season.WINTER) 0xa59a72 else 0xb7b06c)
    val shade = if (h.white) hills.snow3 else h.shady(0x8d8a52)
    fun soil(x: Double) = 353 + 5 * noise(x / 120, 31) - 5 * (x / w)
    g.fillStyle(fall(346.0, 402.0, Stop(0.0, mix(lit, hills.mist, 0.12)), Stop(1.0, mix(shade, hills.dark, 0.18))))
    g.ground(w, 5.0, ::soil)
    drawVines(g, h, ::soil)
    drawPine(g, h)
  }

  /** The rows of vines run to the village. */
  private fun drawVines(g: Pen, h: TownHour, soil: (Double) -> Double) {
    val w = h.w
    val fx = w * 0.56
    val fy = 336.0
    val leaf =
      when (h.season) {
        Season.AUTUMN -> 0xc07a34
        Season.WINTER -> 0x6c5646
        else -> 0x6f9a4a
      }
    val lit = h.sunny(leaf)
    val shade = mix(h.shady(leaf), h.hills.dark, 0.3)
    val rows = max(13, (w / 30).toInt())
    for (r in -rows..rows)
      for (j in 15 downTo 0) {
        val v = lerp(1.06, 0.24, 1 - 0.8.pow(j))
        val x = fx + r * 46 * v
        val y = fy + (412 - fy) * v
        if (y < soil(x) + 1.5 || x < -20 || x > w + 20) continue
        val t = 13 * v
        g.strokeStyle(shade)
        g.lineWidth = 1.3 * v
        g.beginPath()
        g.moveTo(x, y)
        g.lineTo(x, y - t)
        g.stroke()
        if (h.season == Season.WINTER) {
          g.lineWidth = 0.8 * v
          g.beginPath()
          g.moveTo(x - 6 * v, y - t * 1.1)
          g.lineTo(x, y - t * 0.8)
          g.lineTo(x + 6 * v, y - t * 1.05)
          g.stroke()
          continue
        }
        g.disc(x, y - t, 6.6 * v, shade)
        g.disc(x + h.side * 1.8 * v, y - t * 1.18, 4.9 * v, mix(shade, lit, 0.72 + 0.28 * chance(j + r * 20, 5)))
        g.disc(x - h.side * 2.6 * v, y - t * 0.95, 3.4 * v, mix(shade, lit, 0.35))
      }
  }

  /** A tall umbrella pine frames the picture. */
  private fun drawPine(g: Pen, h: TownHour) {
    val black = mix(h.hills.dark, h.hills.forest2, 0.16)
    val x = h.w * 0.075
    g.strokeStyle(black)
    g.roundCaps()
    g.lineWidth = 7.0
    g.beginPath()
    g.moveTo(x - 6, 410.0)
    g.quadraticCurveTo(x + 5, 350.0, x - 2, 292.0)
    g.stroke()
    g.lineWidth = 3.2
    for ((dx, dy) in BOUGHS) {
      g.beginPath()
      g.moveTo(x - 1, 306.0)
      g.quadraticCurveTo(x + dx * 0.3, 284.0, x + dx, 292 + dy * 0.75)
      g.stroke()
    }
    val next = Seeded(44)
    val needles = h.sunny(0x5f8d5c)
    class Tuft(val x: Double, val y: Double, val r: Double, val sun: Double)
    List(120) {
        val a = next() * 2 - 1
        val up = next()
        Tuft(x + a * 62, 264 - 21 * sqrt(1 - a * a) * up + 7 * (1 - abs(a)), 5 + 5 * next(), up + h.side * a * 0.5)
      }
      .sortedBy { it.sun }
      .forEach { g.disc(it.x, it.y, it.r, mix(black, if (h.white && it.sun > 0.75) h.hills.snow1 else needles, clamp(0.06 + 0.42 * it.sun) * 0.9)) }
  }

  override fun moving(g: Pen, h: TownHour, f: Frame) {
    houses(h.w).filter { it.k % 6 == 2 }.take(4).forEachIndexed { i, o -> drawSmoke(g, h, f, o.x + o.towards * o.s * (0.5 + o.long * 0.78), o.y - o.s * 1.25, i, 0.8) }
    drawBirds(g, h, f, h.w * HEART + 60, 190.0, 6)
  }
}

private val BOUGHS = listOf(-32.0 to -36.0, -12.0 to -46.0, 15.0 to -44.0, 36.0 to -33.0)
