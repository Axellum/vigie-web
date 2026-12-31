package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The countryside: a long house alone near its great oak, a lane, the washing in the wind.
 */

/** Where across the picture the house is. */
private const val HOUSE = 0.47

private fun rise(w: Double, x: Double) = 326 - 9 * exp(-((x - w * 0.6) / 170).pow(2)) - 3 * noise(x / 90, 3)

private class Cloth(val colour: Int, val w: Double, val h: Double)

private val WASHING = listOf(Cloth(0xffffff, 17.0, 13.0), Cloth(0xe08a74, 7.0, 9.0), Cloth(0x8fb4cc, 8.0, 10.0), Cloth(0xffffff, 14.0, 14.0), Cloth(0xe9c46a, 7.0, 8.0))
private val BALES = listOf(Triple(0.07, 324.0, 4.2), Triple(0.115, 322.0, 3.6), Triple(0.72, 322.0, 4.0))

internal object TownCountry : TownDrawing {
  override val seed = 655

  override fun back(g: Pen, h: TownHour) {
    val w = h.w
    val hills = h.hills
    val meadow = if (h.white) hills.snow1 else hills.meadow1
    val shade = if (h.white) hills.snow3 else hills.meadow2
    val wheat =
      if (h.white) hills.snow2
      else
        h.sunny(
          when (h.season) {
            Season.SUMMER -> 0xdcbd6a
            Season.WINTER -> 0xa48a68
            else -> 0xcfae6e
          }
        )
    drawHills(g, h, 264.0, 36.0, 25, 3)
    g.mistBand(h, 236.0, 298.0, 0.45)
    // Fields between their hedges.
    for (i in 0 until 4) {
      fun line(x: Double) = 280 + i * 11 - 7 * noise(x / (140 - i * 12) + i * 2.3, 60 + i)
      val far = 0.5 - 0.11 * i
      drawHedge(g, h, far, tall = 5.5 + 1.9 * i, seed = 30 + i, step = 4.5 + i, gaps = -0.5 + 0.12 * i) { line(it) + 1.5 }
      val crop = i % 2 == 1
      g.fillStyle(
        fall(
          276.0 + i * 11,
          300.0 + i * 12,
          Stop(0.0, mix(if (crop) wheat else meadow, hills.mist, far * 0.85)),
          Stop(1.0, mix(if (crop) mix(wheat, shade, 0.4) else shade, hills.mist, far * 0.7)),
        )
      )
      g.ground(w, 5.0, ::line)
    }
    g.mistBand(h, 296.0, 338.0, 0.3)
    if (h.season == Season.SUMMER || h.season == Season.AUTUMN)
      for ((u, y, r) in BALES) {
        g.disc(w * u, y, r, h.sunny(0xdcb866, 0.18))
        g.fillStyle(h.shady(0xb8924a, 0.15))
        g.ellipse(w * u - h.side * r * 0.8, y, r * 0.5, r)
      }
    g.fillStyle(fall(314.0, 402.0, Stop(0.0, mix(meadow, hills.mist, 0.08)), Stop(0.45, mix(meadow, shade, 0.55)), Stop(1.0, mix(shade, hills.dark, 0.2))))
    g.ground(w, 4.0) { rise(w, it) }
    for (i in 0 until 3) {
      val y = 344.0 + i * 17
      g.fillStyle(fall(y - 9, y + 24, Stop(0.0, alpha(meadow, 0.55)), Stop(0.3, alpha(shade, 0.3)), Stop(1.0, alpha(shade, 0.0))))
      g.ground(w, 5.0) { y - 8 * noise(it / 100 + i * 2.7, 44 + i) }
    }
    drawLane(g, h, shade)
    drawFarm(g, h)
  }

  private fun drawLane(g: Pen, h: TownHour, shade: Int) {
    val w = h.w
    fun y(i: Int) = lerp(338.0, 404.0, i / 24.0)
    fun x(i: Int, side: Int): Double {
      val u = i / 24.0
      return w * (0.625 - 0.05 * sin(u * 3.4) - 0.17 * u * u) + side * lerp(2.6, 34.0, u * u)
    }
    val lane = if (h.white) h.hills.snow2 else h.sunny(0xd8c49c)
    g.fillStyle(fall(336.0, 402.0, Stop(0.0, lane), Stop(1.0, mix(lane, h.shady(0x9c8a68), 0.55))))
    g.beginPath()
    for (i in 0..24) g.lineTo(x(i, -1), y(i))
    for (i in 24 downTo 0) g.lineTo(x(i, 1), y(i))
    g.closePath()
    g.fill()
    g.strokeStyle(alpha(shade, 0.5))
    g.lineWidth = 2.0
    g.beginPath()
    for (i in 6..24) g.lineTo(x(i, 0), y(i))
    g.stroke()
  }

  /** The house, its outhouse and its garden. */
  private fun drawFarm(g: Pen, h: TownHour) {
    val x = h.w * HOUSE
    val y = rise(h.w, x) + 14
    drawLeafy(g, h, x + 146, y - 2, 62.0, seed = 4, leaf = 0x6f9a55, far = 0.08)
    drawLeafy(g, h, x - 34, y - 4, 46.0, seed = 6, leaf = 0x7ba05a, far = 0.1)
    g.fillStyle(alpha(h.hills.dark, 0.2))
    g.ellipse(x + 52 - h.side * 12, y + 1, 82.0, 5.0)
    drawCottage(g, h, x + 96, y - 4, 22.0, HouseStyle(8, wall = 0xc9b392, roof = 0x7b6a5c, shutters = 0x7d6a55, long = 1.15, chimney = false))
    drawCottage(g, h, x, y, 40.0, HouseStyle(3, wall = 0xf0e6d2, roof = SLATE, shutters = 0x4f7f94, long = 1.85, share = 0.9))
    if (h.season != Season.WINTER) {
      // The flowers at the foot of the wall.
      val low = h.shady(0x5d8a4c)
      val high = h.sunny(0x6f9a55)
      val flower = h.sunny(0xd9667a)
      for (i in 0 until 46) {
        val fx = x + 40 + 74 * chance(i, 4)
        val fy = y - 1 - 5 * ((fx - x - 40) / 74) - 4 * chance(i, 5)
        g.disc(fx, fy, 1.5 + 1.3 * chance(i, 6), if (i % 3 == 0) flower else mix(low, high, chance(i, 8)))
      }
    }
    if (h.lit <= 0.12) return
    g.warmth(x + 58, y - 12, 74.0, h.sky.window, 0.5 * h.lit)
    g.save()
    g.globalAlpha = 0.38 * h.lit * h.light.night
    g.fillStyle(h.sky.window)
    g.blurred(7.0) { g.ellipse(x + 74, y + 10, 40.0, 4.0) }
    g.restore()
  }

  override fun front(g: Pen, h: TownHour) {
    val w = h.w
    val black = mix(h.hills.dark, h.hills.forest2, 0.14)
    drawLeafy(g, h, w * 0.905, 410.0, 214.0, seed = 17, leaf = 0x6f9a4a, dark = true)
    // A fence goes away on the left.
    g.strokeStyle(black)
    g.roundCaps()
    class Post(val x: Double, val y: Double, val tall: Double)
    fun post(i: Int): Post {
      val near = 0.8.pow(i)
      return Post(w * (-0.02 + 0.42 * (1 - near)), 402 - 45 * (1 - near), 30 * near)
    }
    for (i in 0 until 9) {
      val a = post(i)
      val b = post(i + 1)
      g.lineWidth = a.tall * 0.13
      g.beginPath()
      g.moveTo(a.x, a.y + 2)
      g.lineTo(a.x + (chance(i, 3) - 0.5) * 2, a.y - a.tall)
      g.stroke()
      if (i < 8)
        for (u in doubleArrayOf(0.42, 0.8)) {
          g.lineWidth = a.tall * 0.075
          g.beginPath()
          g.moveTo(a.x, a.y - a.tall * u)
          g.lineTo(b.x, b.y - b.tall * u)
          g.stroke()
        }
      if (h.white) {
        g.fillStyle(h.hills.snow1)
        g.ellipse(a.x, a.y - a.tall, a.tall * 0.12, a.tall * 0.06)
      }
    }
  }

  override fun moving(g: Pen, h: TownHour, f: Frame) {
    val w = h.w
    val x = w * HOUSE
    val y = rise(w, x) + 14
    drawSmoke(g, h, f, x + 20 + 74 * 0.78 + 3, y - 49, 1, 1.25)
    drawWashing(g, h, f, w * 0.17, x - 14, y + 4)
    // The swing of the oak.
    val black = mix(h.hills.dark, h.hills.forest2, 0.14)
    val a = (0.03 + 0.16 * f.gust) * f.wave(2, 0.1)
    val sx = w * 0.815
    val (dx, dy) = 62 * sin(a) to 62 * cos(a)
    g.strokeStyle(black)
    g.lineWidth = 1.0
    for (rope in doubleArrayOf(-7.0, 7.0)) {
      g.beginPath()
      g.moveTo(sx + rope, 322.0)
      g.lineTo(sx + rope + dx, 322 + dy)
      g.stroke()
    }
    g.lineWidth = 3.0
    g.beginPath()
    g.moveTo(sx - 9 + dx, 322 + dy)
    g.lineTo(sx + 9 + dx, 322 + dy)
    g.stroke()
    if (!h.white) {
      drawBlades(g, f, -6.0, w * 0.34, 405.0, 24.0, (w / 9).roundToInt(), 5, mix(black, h.hills.meadow2, 0.2))
      drawBlades(g, f, w * 0.62, w + 6, 406.0, 28.0, (w / 7).roundToInt(), 8, mix(black, h.hills.meadow2, 0.12))
    }
    drawBirds(g, h, f, w * 0.3, 196.0, 5)
  }

  /** The washing dries between two posts, taken in at night, in the rain, the snow and the fog. */
  private fun drawWashing(g: Pen, h: TownHour, f: Frame, x0: Double, x1: Double, y: Double) {
    fun line(u: Double) = y - 21 + 5 * sin(PI * u)
    g.strokeStyle(h.tint(0x6b5545))
    g.lineWidth = 1.6
    g.roundCaps()
    for (x in doubleArrayOf(x0, x1)) {
      g.beginPath()
      g.moveTo(x, y + 1)
      g.lineTo(x, y - 23)
      g.stroke()
    }
    g.lineWidth = 0.6
    g.beginPath()
    for (i in 0..14) g.lineTo(lerp(x0, x1, i / 14.0), line(i / 14.0))
    g.stroke()
    if (h.light.night >= 0.5 || !h.dry || h.white || h.weather.fog) return
    var from = 0.0
    WASHING.forEachIndexed { i, c ->
      val u = 0.07 + from / (x1 - x0)
      val v = u + c.w / (x1 - x0)
      from += c.w + 4
      if (v > 0.98) return@forEachIndexed
      val xa = lerp(x0, x1, u)
      val xb = lerp(x0, x1, v)
      val b = (0.8 + 7 * f.gust) * (0.7 + 0.5 * f.wave(2, i * 0.19))
      val b2 = (0.8 + 7 * f.gust) * (0.7 + 0.5 * f.wave(2, i * 0.19 + 0.12))
      g.fillStyle(h.sunny(c.colour))
      g.beginPath()
      g.moveTo(xa, line(u))
      g.lineTo(xb, line(v))
      g.quadraticCurveTo(xb + b2 * 0.3, line(v) + c.h * 0.5, xb + b2, line(v) + c.h - abs(b2) * 0.2)
      g.quadraticCurveTo((xa + xb) / 2 + b, line(u) + c.h + 1.5 * f.wave(2, i * 0.3), xa + b, line(u) + c.h - abs(b) * 0.2)
      g.quadraticCurveTo(xa + b * 0.3, line(u) + c.h * 0.5, xa, line(u))
      g.fill()
    }
  }
}
