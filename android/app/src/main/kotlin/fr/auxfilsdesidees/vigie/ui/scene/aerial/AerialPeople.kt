package fr.auxfilsdesidees.vigie.ui.scene.aerial

import fr.auxfilsdesidees.vigie.ui.scene.Pen
import fr.auxfilsdesidees.vigie.ui.scene.WHITE
import fr.auxfilsdesidees.vigie.ui.scene.chance
import fr.auxfilsdesidees.vigie.ui.scene.glow
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.mix
import fr.auxfilsdesidees.vigie.ui.scene.place.Thing
import fr.auxfilsdesidees.vigie.ui.scene.polygon
import kotlin.math.abs
import kotlin.math.max

/*
 * The life of the streets of a place seen from the air: its people, its lamps, its tables under their parasols.
 */

/** What a [Thing] is, as the files say. [WALKER]: someone who is only there by day, out of the rain. */
private const val SOMEONE = 1
private const val LAMP_POST = 2
private const val TABLE = 3
private const val WALKER = 9

internal val CLOTHES = inks(0xb9473a, 0x35577d, 0xd3a03f, 0xf2ece0, 0x4f7a68, 0x2f3a4c, 0xc77f8f, 0x7f9fb8)
private val TROUSERS = inks(0x3a4358, 0x5d6b80, 0xc9b79a, 0x2f3440)
private val HAIR = inks(0x3a2c28, 0x6b4a35, 0xb98f5a, 0x2a2a30)
private val UMBRELLAS = inks(0xc9493c, 0x2f3a4c, 0x35577d, 0xd3a03f, 0x5a6472, 0x7a3a4a)
private val CANVAS = inks(0xc9493c, 0xf3ead6, 0x35577d, 0xf3ead6, 0x3f7a66, 0xd99a3c)
private val LAMPLIGHT = ink(0xffcf82)

internal fun inks(vararg rgb: Int) = IntArray(rgb.size) { ink(rgb[it]) }

/** What small things are like in the light of an hour, behind [air]. */
internal class Toned(val h: AerialHour, private val air: Double) {
  /** [lit]: how much of the light a side gets. */
  operator fun invoke(c: Int, lit: Double = 1.0): Int =
    h.afar(mix(mix(mix(c, h.shade, 0.34 * (1 - lit * h.sun) + 0.14 * h.dusk), h.warm, 0.24 * lit * h.sun * h.day), h.dark, h.dim), air)

  val shadow = mix(h.ground, h.shade, 0.6)
}

/** Someone number [n], feet on ([x], [y]), where a metre is [s] points; [step]: where their legs are, -1 to 1. */
internal fun drawSomeone(g: Pen, x: Double, y: Double, s: Double, n: Int, t: Toned, step: Double = 0.0) {
  val h = t.h
  if (h.wet && chance(n, 64) < 0.35) return
  val shown = g.globalAlpha
  val k = 1.72 * s * if (chance(n, 60) < 0.14) 0.68 else 0.95 + 0.1 * chance(n, 61)
  val top = t(CLOTHES.pick(chance(n, 62)))
  val legs = t(TROUSERS[n % 4], 0.6)
  if (h.sun > 0.4) {
    g.globalAlpha = 0.36 * h.sun * shown
    g.fillStyle(t.shadow)
    g.ellipse(x - h.side * k * 0.62, y - k * 0.03, k * 0.66, max(0.35, k * 0.075))
    g.globalAlpha = shown
  }
  if (k < 3.4) {
    g.block(x, y, k * 0.1, k * 0.46, legs)
    g.block(x, y - k * 0.4, k * 0.15, k * 0.42, top)
    g.block(x, y - k * 0.82, k * 0.08, k * 0.18, t(ink(0xa9745a)))
    return umbrella(g, x, y, k, n, t)
  }
  val stride = 0.05 + 0.09 * abs(step)
  g.strokeStyle(legs)
  g.roundCaps()
  g.lineWidth = k * 0.095
  g.beginPath()
  for (side in intArrayOf(-1, 1)) {
    g.moveTo(x + side * k * 0.03, y - k * 0.46)
    g.lineTo(x + side * k * stride, y - k * 0.03)
  }
  g.stroke()
  val skirt = chance(n, 63) < 0.25
  val hem = k * if (skirt) 0.17 else 0.1
  val foot = y - k * if (skirt) 0.32 else 0.44
  g.fillStyle(top)
  g.polygon(x - k * 0.13, y - k * 0.8, x + k * 0.13, y - k * 0.8, x + hem, foot, x - hem, foot)
  g.strokeStyle(top)
  g.lineWidth = k * 0.07
  g.beginPath()
  for (side in intArrayOf(-1, 1)) {
    g.moveTo(x + side * k * 0.12, y - k * 0.76)
    g.lineTo(x + side * k * (0.17 + 0.05 * step), y - k * 0.46)
  }
  g.stroke()
  g.roundCaps(false)
  g.disc(x, y - k * 0.9, k * 0.085, t(ink(0xc08a6c)))
  g.fillStyle(t(HAIR[n % 4], 0.6))
  g.beginPath()
  g.arc(x, y - k * 0.925, k * 0.085, k * 0.085, 172.0, 200.0)
  g.fill()
  umbrella(g, x, y, k, n, t)
}

private fun umbrella(g: Pen, x: Double, y: Double, k: Double, n: Int, t: Toned) {
  if (!t.h.wet || chance(n, 65) > 0.8) return
  val c = t(UMBRELLAS.pick(chance(n, 67)))
  val r = k * 0.36
  val v = y - k * 0.98
  g.fillStyle(c)
  g.beginPath()
  g.moveTo(x - r, v)
  g.quadraticCurveTo(x - r * 0.8, v - r * 0.95, x, v - r)
  g.quadraticCurveTo(x + r * 0.8, v - r * 0.95, x + r, v)
  g.quadraticCurveTo(x, v - r * 0.3, x - r, v)
  g.fill()
  g.fillStyle(mix(c, WHITE, 0.25))
  g.beginPath()
  g.moveTo(x, v - r)
  g.quadraticCurveTo(x + r * 0.75, v - r * 0.95, x + r, v)
  g.quadraticCurveTo(x + r * 0.5, v - r * 0.3, x, v - r)
  g.fill()
}

/** The thing number [n] of its place. */
internal fun drawThing(g: Pen, thing: Thing, n: Int, h: AerialHour) {
  val air = h.airAt(thing.metres.toDouble())
  val t = Toned(h, air)
  when (thing.what) {
    SOMEONE -> drawSomeone(g, thing.x, thing.y, thing.size, n, t)
    WALKER -> if (h.night < 0.5 && !h.wet) drawSomeone(g, thing.x, thing.y, thing.size, n, t)
    LAMP_POST -> lampPost(g, thing, t, air)
    TABLE -> if (!h.white) table(g, thing, n, t)
  }
}

private fun lampPost(g: Pen, thing: Thing, t: Toned, air: Double) {
  val h = t.h
  val x = thing.x
  val y = thing.y
  val s = thing.size
  val tall = 7.2 * s
  val top = y - tall
  val iron = t(ink(0x33473f), 0.5)
  g.lineWidth = max(0.35, 0.16 * s)
  if (h.sun > 0.4) {
    g.globalAlpha = 0.3
    g.strokeStyle(t.shadow)
    g.beginPath()
    g.moveTo(x, y)
    g.lineTo(x - h.side * tall * 1.1, y - tall * 0.05)
    g.stroke()
    g.globalAlpha = 1.0
  }
  g.strokeStyle(iron)
  g.beginPath()
  g.moveTo(x, y)
  g.lineTo(x, top)
  g.stroke()
  g.block(x, y, 0.24 * s, 0.9 * s, iron)
  val on = h.night > 0.3 || h.dusk > 0.55
  g.fillStyle(if (on) ink(0xffe9b8) else t(ink(0xdfe6e2)))
  g.polygon(x - 0.2 * s, top, x + 0.2 * s, top, x + 0.36 * s, top - 0.75 * s, x - 0.36 * s, top - 0.75 * s)
  g.fillStyle(iron)
  g.polygon(x - 0.46 * s, top - 0.72 * s, x + 0.46 * s, top - 0.72 * s, x, top - 1.15 * s)
  if (!on) return
  val a = max(h.night, h.dusk * 0.6) * (1 - air)
  g.glow(x, top - 0.4 * s, 5 + 3.2 * s, ink(0xffdf9e), 0.75 * a)
  // Its light on the ground.
  g.save()
  g.translate(x, y)
  g.scale(1.0, 0.24)
  g.glow(0.0, 0.0, 7 + 7 * s, LAMPLIGHT, 0.42 * a)
  g.restore()
}

private fun table(g: Pen, thing: Thing, n: Int, t: Toned) {
  val h = t.h
  val x = thing.x
  val y = thing.y
  val s = thing.size
  val cloth = t(CANVAS.pick(chance(n, 66)))
  val r = 1.45 * s
  val tall = 2.5 * s
  if (h.sun > 0.4) {
    g.globalAlpha = 0.38 * h.sun
    g.fillStyle(t.shadow)
    g.ellipse(x - h.side * tall * 0.8, y, r * 1.1, r * 0.286)
    g.globalAlpha = 1.0
  }
  g.strokeStyle(t(ink(0x6b5a4c), 0.5))
  g.lineWidth = max(0.3, 0.08 * s)
  g.beginPath()
  for (o in doubleArrayOf(-0.8, 0.8)) {
    // A chair on each side, its back outwards.
    g.moveTo(x + (o - 0.18) * s, y)
    g.lineTo(x + (o - 0.18) * s, y - 0.5 * s)
    g.lineTo(x + (o + 0.18) * s, y - 0.5 * s)
    g.lineTo(x + (o + 0.18) * s, y)
    g.moveTo(x + o * 1.25 * s, y - 0.5 * s)
    g.lineTo(x + o * 1.25 * s, y - 0.95 * s)
  }
  g.moveTo(x, y)
  g.lineTo(x, y - tall)
  g.stroke()
  g.block(x, y - 0.67 * s, 0.42 * s, 0.13 * s, t(ink(0xf4eee0)))
  g.fillStyle(cloth)
  g.polygon(x - r, y - tall * 0.86, x, y - tall * 1.12, x + r, y - tall * 0.86, x, y - tall * 0.8)
  g.fillStyle(mix(cloth, WHITE, 0.22 * h.sun))
  g.polygon(x + h.side * r, y - tall * 0.86, x, y - tall * 1.12, x, y - tall * 0.8)
  if (h.night > 0.4) g.glow(x, y - tall * 0.6, 3 * s, LAMPLIGHT, 0.3 * h.night)
}
