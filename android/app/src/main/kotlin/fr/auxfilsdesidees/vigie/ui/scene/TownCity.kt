package fr.auxfilsdesidees.vigie.ui.scene

import android.graphics.PorterDuff
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * A large town: zinc roofs up to the towers of the distance, a stone bridge and the river. No building that stands anywhere.
 */

private const val QUAY = 326.0
private const val STONE = 0xd9c9ab
private const val ZINC = 0x8b9aa8
private val WALLS = intArrayOf(0xefe3ca, 0xcdb794, 0xe2cdb0)
private val BLINDS = intArrayOf(0xa8483a, 0x3f6f62, 0x35577d, 0xb78a3a)
private val CARS = intArrayOf(0xb9473a, 0xe9e4d8, 0x3c5878, 0xd3a03f, 0x5b6b74, 0x8fb0a2)

private fun drawBuilding(g: Pen, h: TownHour, x: Double, y: Double, w: Double, tall: Double, far: Double, k: Int) {
  val hills = h.hills
  val wall = mix(ink(STONE), ink(WALLS[k % 3]), 0.6)
  val roof = tall * 0.2
  val a = h.sunny(wall, far)
  val b = h.shady(wall, far)
  val half = mix(a, b, 0.55)
  val top = y - tall
  g.fillStyle(if (h.side > 0) across(x, x + w, listOf(Stop(0.0, half), Stop(1.0, a))) else across(x, x + w, listOf(Stop(0.0, a), Stop(1.0, half))))
  g.fillRect(x, top, w + 0.4, tall)
  val zinc = if (h.white) hills.snow2 else h.sunny(ZINC, far)
  val zincShade = if (h.white) hills.snow3 else h.shady(ZINC, far)
  g.fillStyle(fall(top - roof, top, Stop(0.0, zinc), Stop(1.0, mix(zinc, zincShade, 0.7))))
  g.polygon(x - 0.5, top, x + w * 0.07, top - roof, x + w * 0.93, top - roof, x + w + 0.5, top)
  // Chimneys, and their pots.
  g.fillStyle(mix(b, hills.dark, 0.1))
  for (u in doubleArrayOf(0.14, 0.8))
    if (chance(k.toDouble(), 9 + u * 10) < 0.8) {
      g.fillRect(x + w * u, top - roof * 1.55, w * 0.1, roof * 0.7)
      g.fillRect(x + w * (u + 0.02), top - roof * 1.75, w * 0.02, roof * 0.25)
      g.fillRect(x + w * (u + 0.06), top - roof * 1.75, w * 0.02, roof * 0.25)
    }
  val n = max(2, (w / (if (far > 0.3) 6.0 else 8.5)).roundToInt())
  val floors = max(3, (tall / (if (far > 0.3) 9.0 else 13.0)).roundToInt())
  val step = w / n
  val storey = tall / floors
  // Dormers.
  for (i in 0 until n) {
    if (n > 3 && i % 2 == 1) continue
    g.fillStyle(zinc)
    g.fillRect(x + step * (i + 0.28), top - roof * 0.72, step * 0.44, roof * 0.62)
    g.fillStyle(h.pane(k * 31 + i + 900, far, 0.5))
    g.fillRect(x + step * (i + 0.36), top - roof * 0.55, step * 0.28, roof * 0.42)
  }
  for (j in 0 until floors)
    for (i in 0 until n) {
      val shop = j == floors - 1
      g.fillStyle(h.pane(k * 97 + j * 13 + i, far, if (shop) 0.8 else 0.5))
      g.fillRect(x + step * (i + (if (shop) 0.16 else 0.32)), top + storey * (j + 0.24), step * (if (shop) 0.68 else 0.36), storey * 0.6)
    }
  if (far >= 0.3) return
  // Balconies, cornices and the blinds of the shops.
  g.fillStyle(alpha(hills.dark, 0.34))
  for (j in intArrayOf(1, floors - 2)) g.fillRect(x + 1, top + storey * (j + 0.7), w - 2, 1.1)
  g.fillStyle(mix(a, hills.snow1, 0.3))
  g.fillRect(x - 0.5, top - 0.6, w + 1, 1.5)
  g.fillRect(x, top + storey * (floors - 1) - 0.4, w, 1.0)
  g.fillStyle(h.tint(BLINDS[k % 4]))
  for (i in 0 until n) if (chance(k + i, 5) < 0.6) g.fillRect(x + step * (i + 0.1), top + storey * (floors - 1) + 1.4, step * 0.8, 2.2)
}

private fun drawStreet(g: Pen, h: TownHour, y: Double, far: Double, wide: Double, tall: Double, seed: Int) {
  val next = Seeded(seed)
  var x = -8 - next() * 10
  var k = seed
  while (x < h.w + 8) {
    val w = wide * (0.75 + 0.6 * next())
    val high = tall * (0.78 + 0.42 * next())
    drawBuilding(g, h, x, y, w, high, far, k++)
    x += w
  }
}

/** The towers of the distance, in the mist, the highest together. */
private fun drawTowers(g: Pen, h: TownHour) {
  val next = Seeded(19)
  for (i in 0 until 15) {
    val u = (i + next()) / 15
    val x = u * h.w
    val near = exp(-((u - 0.7) / 0.13).pow(2))
    val w = 9 + 9 * next()
    val tall = 22 + 22 * next() + 66 * near * (0.5 + 0.5 * next())
    val y = 268.0
    val far = 0.66 - 0.12 * near
    val colour = mix(h.sunny(0x8fa9bd, far), h.hills.far, 0.3)
    g.fillStyle(colour)
    g.fillRect(x, y - tall, w, tall)
    g.fillStyle(mix(colour, h.shady(0x6f8aa2, far), 0.7))
    g.fillRect(if (h.side > 0) x else x + w * 0.6, y - tall, w * 0.4, tall)
    if (i % 4 == 1) {
      g.fillStyle(colour)
      g.fillRect(x + w * 0.46, y - tall - 9, 0.9, 9.0)
      if (h.light.night > 0.4) g.disc(x + w * 0.5, y - tall - 9, 1.0, ink(0xff8d7a))
    }
    g.fillStyle(alpha(h.sky.window, 0.75 * h.lit))
    var q = 0
    while (q < tall / 3.4) {
      for (r in 0 until 3) if (chance(i * 50 + q * 4 + r, 8) < 0.42) g.fillRect(x + w * (0.16 + 0.27 * r), y - tall + 2 + q * 3.4, 1.3, 1.4)
      q++
    }
  }
}

private fun drawDome(g: Pen, h: TownHour) {
  val x = h.w * 0.2
  val y = 262.0
  val lit = if (h.white) h.hills.snow1 else h.sunny(0x7fa09a, 0.22)
  val shade = if (h.white) h.hills.snow3 else h.shady(0x7fa09a, 0.22)
  val wall = h.sunny(0xe8dcc2, 0.22)
  g.fillStyle(wall)
  g.fillRect(x - 17, y - 6, 34.0, 20.0)
  g.fillRect(x - 13, y - 17, 26.0, 12.0)
  for (i in 0 until 6) {
    g.fillStyle(h.pane(700 + i, 0.22, 0.9))
    g.fillRect(x - 11 + i * 4, y - 15, 1.8, 8.0)
  }
  g.fillStyle(across(x - 14, x + 14, if (h.side > 0) listOf(Stop(0.0, shade), Stop(1.0, lit)) else listOf(Stop(0.0, lit), Stop(1.0, shade))))
  g.beginPath()
  g.moveTo(x - 14, y - 17)
  g.bezierCurveTo(x - 14, y - 38, x - 5, y - 42, x, y - 43)
  g.bezierCurveTo(x + 5, y - 42, x + 14, y - 38, x + 14, y - 17)
  g.fill()
  g.fillStyle(wall)
  g.fillRect(x - 2.6, y - 50, 5.2, 8.0)
  g.fillStyle(lit)
  g.polygon(x - 3.4, y - 50, x, y - 62, x + 3.4, y - 50)
}

/** The bridge: where it starts, the ramp it leaves the quay by, its arches, the width of one and the height of its roadway. A wider picture has more arches, not wider ones. */
private class Bridge(val w: Double) {
  val x0 = w * 0.36
  val arches = max(4, (w * 0.8 / 90).roundToInt())
  val span = w * 0.8 / arches

  /** Where the ramp leaves the quay. */
  val foot = x0 - 74

  /** 0 on the quay, 1 on the bridge. */
  fun climb(x: Double) = clamp((x - foot) / 62).let { it * it * (3 - 2 * it) }

  fun road(x: Double) = lerp(QUAY - 4, 311 - 9 * sin(PI * clamp((x - w * 0.3) / (w * 0.95))), climb(x))

  /** Along its roadway, [dy] under it. */
  fun trace(g: Pen, from: Double, dy: Double) {
    var x = from
    while (x < w + 12) {
      g.lineTo(x, road(x) + dy)
      x += 6
    }
  }
}

internal object TownCity : TownDrawing {
  override val seed = 173
  override val water = QUAY + 9

  override fun back(g: Pen, h: TownHour) {
    drawHills(g, h, 258.0, 26.0, 41, 2)
    drawTowers(g, h)
    g.mistBand(h, 222.0, 292.0, 0.55)
    drawStreet(g, h, 284.0, 0.5, 21.0, 32.0, 7)
    g.mistBand(h, 252.0, 300.0, 0.42)
    drawStreet(g, h, 302.0, 0.3, 27.0, 42.0, 21)
    drawDome(g, h)
    g.mistBand(h, 276.0, 322.0, 0.34)
    drawStreet(g, h, QUAY - 4, 0.07, 49.0, 60.0, 45)
    // The trees of the quay and its wall of stone.
    var x = 6
    while (x < h.w) {
      drawLeafy(g, h, x + 6 * chance(x, 3), QUAY - 2, 25 + 6 * chance(x, 4), seed = x + 1, leaf = 0x6b9457, far = 0.06)
      x += 25
    }
    g.fillStyle(fall(QUAY - 4, QUAY + 9, Stop(0.0, h.sunny(0xd6c8ac)), Stop(1.0, h.shady(0xa59880))))
    g.fillRect(-5.0, QUAY - 4, h.w + 10, 13.0)
  }

  override fun front(g: Pen, h: TownHour) {
    val w = h.w
    val hills = h.hills
    val bridge = Bridge(w)
    val x0 = bridge.x0
    val lit = h.sunny(0xdccbaa)
    val shade = h.shady(0xb8a684)
    // Its body in one piece, the arches cut out of it.
    g.beginPath()
    g.moveTo(x0 - 34, 366.0)
    g.lineTo(x0 - 27, water)
    g.lineTo(bridge.foot, water)
    bridge.trace(g, bridge.foot, 0.0)
    g.lineTo(w + 12, 366.0)
    g.closePath()
    val r = bridge.span * 0.41
    for (i in 0 until bridge.arches) {
      val cx = x0 + bridge.span * (i + 0.5)
      g.moveTo(cx + r, 354.0)
      g.arc(cx, 354.0, r, 31.0, 0.0, -180.0)
      g.lineTo(cx - r, 366.0)
      g.lineTo(cx + r, 366.0)
      g.closePath()
    }
    g.fillStyle(fall(300.0, 366.0, Stop(0.0, lit), Stop(0.35, mix(lit, shade, 0.35)), Stop(1.0, mix(shade, hills.dark, 0.25))))
    g.fillCut()
    g.lineWidth = 2.4
    g.strokeStyle(mix(lit, hills.snow1, 0.35))
    for (i in 0 until bridge.arches) {
      g.beginPath()
      g.arc(x0 + bridge.span * (i + 0.5), 354.0, r + 1, 32.0, 183.6, 172.96)
      g.stroke()
    }
    for (i in 0..bridge.arches) {
      val cx = x0 + bridge.span * i
      val pier = bridge.span * 0.115
      g.fillStyle(mix(lit, shade, 0.3))
      g.polygon(cx - pier, 368.0, cx - pier * 0.7, 345.0, cx + pier * 0.7, 345.0, cx + pier, 368.0)
      g.fillStyle(alpha(hills.dark, 0.2))
      g.ellipse(cx, 368.0, pier * 1.5, 1.8)
    }
    g.strokeStyle(mix(lit, hills.snow1, 0.4))
    g.lineWidth = 2.0
    g.beginPath()
    bridge.trace(g, bridge.foot, 5.0)
    g.stroke()
    g.strokeStyle(lit)
    g.lineWidth = 3.0
    g.beginPath()
    bridge.trace(g, bridge.foot, -5.0)
    g.stroke()
    g.lineWidth = 1.2
    var x = bridge.foot
    while (x < w + 12) {
      g.beginPath()
      g.moveTo(x, bridge.road(x) - 4)
      g.lineTo(x, bridge.road(x) + 2)
      g.stroke()
      x += 4
    }
    // The post its parapet ends at, on the quay.
    g.fillStyle(across(bridge.foot - 3, bridge.foot + 3, if (h.side > 0) listOf(Stop(0.0, shade), Stop(1.0, lit)) else listOf(Stop(0.0, lit), Stop(1.0, shade))))
    g.fillRect(bridge.foot - 3, QUAY - 12, 6.0, 21.0)
    g.fillStyle(mix(lit, hills.snow1, 0.4))
    g.fillRect(bridge.foot - 4, QUAY - 13.6, 8.0, 2.2)
    val black = mix(hills.dark, hills.forest2, 0.18)
    for (i in 0..bridge.arches) (x0 + bridge.span * i).let { drawLamp(g, h, it + 2, bridge.road(it) - 5, 21.0, black, spread = 1.5) }
  }

  override val nearer = true

  /** The quay it is seen from, its tree and its lamp: the river and its barge go by behind them. */
  override fun near(g: Pen, h: TownHour) {
    val w = h.w
    val black = mix(h.hills.dark, h.hills.forest2, 0.18)
    drawLeafy(g, h, w * 0.045, 408.0, 176.0, seed = 9, leaf = 0x6b9457, dark = true)
    g.fillStyle(black)
    g.beginPath()
    g.moveTo(-5.0, 384.0)
    g.lineTo(w * 0.2, 391.0)
    g.quadraticCurveTo(w * 0.3, 394.0, w * 0.36, 405.0)
    g.lineTo(-5.0, 405.0)
    g.fill()
    drawLamp(g, h, w * 0.175, 392.0, 74.0, black)
  }

  override fun moving(g: Pen, h: TownHour, f: Frame) {
    val w = h.w
    val bridge = Bridge(w)
    val x0 = bridge.x0
    val dark = h.light.night
    // The river lives: the lamps in it, and its ripples.
    g.save()
    g.composite = PorterDuff.Mode.SCREEN
    if (h.lit > 0.3)
      for (i in 0..bridge.arches)
        for (j in 0 until 12) {
          g.fillStyle(alpha(h.sky.window, 0.5 * h.lit * (1 - j / 13.0) * (0.55 + 0.45 * f.wave(2 + j % 3, chance(i * 20 + j, 3)))))
          g.ellipse(x0 + bridge.span * i + 2 + 2.5 * f.wave(1, j * 0.17 + i * 0.3), 360 + j * 3.6, 2 + 5 * chance(j + i * 9, 6), 1.0)
        }
    val ripple = mix(h.sky.horizon, h.sky.glow, 0.4)
    for (i in 0 until 80) {
      val y = 340 + 62 * chance(i, 1).pow(0.8)
      val near = (y - 336) / 66
      g.fillStyle(alpha(ripple, (0.09 + 0.2 * (1 - dark)) * clamp(0.4 + 0.6 * f.wave(1 + i % 3, chance(i, 4)))))
      g.ellipse(chance(i, 2) * w + 5 * f.wave(1, chance(i, 5)), y, 6 + 20 * near * chance(i, 6), 0.5 + 0.7 * near)
    }
    g.restore()
    // The cars of the bridge and of its quay, from one side of the picture to the other: a loop and a half of the scene for each.
    for (i in 0 until 6) {
      val way = if (i % 2 == 1) 1 else -1
      val u = (f.seconds / 12 + chance(i, 12)).let { it - floor(it) }
      val x = lerp(-24.0, w + 24, if (way > 0) u else 1 - u)
      val y = bridge.road(x) - lerp(1.0, 6.4, bridge.climb(x))
      g.fillStyle(h.tint(CARS[i]))
      g.beginPath()
      g.roundRect(x - 5.5, y - 3.4, 11.0, 4.0, 1.4)
      g.fill()
      g.beginPath()
      g.roundRect(x - 3, y - 6, 6.4, 3.4, 1.4)
      g.fill()
      if (h.lit > 0.3) {
        g.disc(x + way * 5.4, y - 1.4, 1.0, ink(0xfff3cf))
        g.disc(x - way * 5.4, y - 1.4, 0.9, ink(0xff6a55))
        g.warmth(x + way * 9, y - 1, 9.0, ink(0xfff0c4), 0.55 * h.lit)
      }
    }
    drawBarge(g, h, f)
    drawBirds(g, h, f, w * 0.5, 178.0, 5)
  }

  /** It goes by before the bridge, higher where figures are laid on the foot of the picture. */
  private fun drawBarge(g: Pen, h: TownHour, f: Frame) {
    // One turn in four loops of the scene: it is slow, and comes back where it was.
    val u = (f.seconds / 32 + 0.42).let { it - floor(it) }
    val x = lerp(-90.0, h.w + 90, u)
    val y = (if (h.covered) 373 else 384) + 0.6 * f.wave(1, 0.2)
    g.fillStyle(alpha(h.hills.dark, 0.25))
    g.ellipse(x, y + 8, 50.0, 2.6)
    g.fillStyle(h.tint(0x2f4757))
    g.beginPath()
    g.moveTo(x - 48, y - 3)
    g.lineTo(x + 40, y - 3)
    g.quadraticCurveTo(x + 52, y - 6, x + 55, y - 8)
    g.quadraticCurveTo(x + 52, y + 6, x + 40, y + 7)
    g.lineTo(x - 44, y + 7)
    g.quadraticCurveTo(x - 50, y + 3, x - 48, y - 3)
    g.fill()
    g.fillStyle(h.tint(0xa8483a))
    g.fillRect(x - 48, y - 3.6, 90.0, 1.6)
    g.fillStyle(h.sunny(0xefe6d2))
    g.fillRect(x - 42, y - 13, 20.0, 9.6)
    g.fillStyle(h.tint(0x8b7355))
    g.fillRect(x - 18, y - 7, 50.0, 3.6)
    for (i in 0 until 3) {
      g.fillStyle(h.pane(i + 5, share = 1.0))
      g.fillRect(x - 40 + i * 6, y - 11, 4.0, 4.0)
    }
  }
}
