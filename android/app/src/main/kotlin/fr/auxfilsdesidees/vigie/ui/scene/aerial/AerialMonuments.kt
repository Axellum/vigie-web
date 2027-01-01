package fr.auxfilsdesidees.vigie.ui.scene.aerial

import fr.auxfilsdesidees.vigie.ui.scene.Pen
import fr.auxfilsdesidees.vigie.ui.scene.Stop
import fr.auxfilsdesidees.vigie.ui.scene.WHITE
import fr.auxfilsdesidees.vigie.ui.scene.alpha
import fr.auxfilsdesidees.vigie.ui.scene.blue
import fr.auxfilsdesidees.vigie.ui.scene.chance
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.fall
import fr.auxfilsdesidees.vigie.ui.scene.green
import fr.auxfilsdesidees.vigie.ui.scene.halo
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.mix
import fr.auxfilsdesidees.vigie.ui.scene.place.Monument
import fr.auxfilsdesidees.vigie.ui.scene.place.Piece
import fr.auxfilsdesidees.vigie.ui.scene.red
import fr.auxfilsdesidees.vigie.ui.scene.smooth
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * What was modelled by hand over what is measured, piece by piece: each wall in its light, each window with its frame.
 */

/** Three colours of the files that are not ones: a lamp, glass, and an opening one sees the sky through. */
private val LAMP = ink(0x0000fe)
private val PANE = ink(0x0000fd)
private val SKY = ink(0x00000e)

internal fun drawMonument(g: Pen, monument: Monument, h: AerialHour) {
  val drawing = MonumentDrawing(g, monument, h)
  g.roundCaps()
  g.roundJoins()
  monument.pieces.forEachIndexed { n, piece -> drawing.draw(piece, n) }
  g.roundCaps(false)
  g.roundJoins(false)
}

private class MonumentDrawing(private val g: Pen, private val monument: Monument, private val h: AerialHour) {
  private val air = h.airAt(monument.metres.toDouble()) * 0.85

  /** How much the lamps at its foot light it. */
  private val lit = (0.85 * h.night + 0.2 * h.dusk) * if (monument.dull == 2) 0.0 else if (monument.dull == 1) 0.2 else 1.0

  /** The sun on its snow: a lawn has that of the ground around it. */
  private val sun = if (monument.dull == 2) h.open else h.sun

  /** How much the snow covers the piece under way: it lies on what looks up, roofs, quays and lawns, neither on glass nor on water. */
  private var snow = 0.0

  /** A colour in the light [l] of a piece, 0 to 15. */
  private fun tone(c: Int, l: Double): Int {
    if (snow == 0.0) return bare(c, l)
    // As on the ground, what lies flat has the half light, and what faces the sun the full one.
    val t = clamp(l / 18) * sun
    return mix(bare(c, l), h.afar(mix(mix(h.snowShade, h.snowHalf, clamp(2 * t)), h.snowLit, clamp(2 * t - 1)), air), snow)
  }

  private fun bare(c: Int, l: Double): Int {
    val t = clamp(l / 9) * h.sun
    val own = mix(mix(mix(c, h.shade, (0.46 + 0.2 * h.dusk) * (1 - t)), h.warm, (0.26 + 0.3 * h.dusk) * t * h.day), h.dark, h.dim)
    if (monument.dull != 2 || h.off <= 0.02) return h.afar(mix(own, mix(c, h.window, 0.52), lit * (0.55 + 0.45 * t)), air)
    // A rock or a lawn follows the ground around it as the day goes.
    val (low, top) = if (green(c) > red(c)) h.leaves else h.rocks
    val bright = clamp(((red(c) + green(c) + blue(c)) / 765.0 - 0.3) / 0.62)
    val around = if (blue(c) > red(c) + 12) own else mix(low, top, clamp((0.18 + 0.82 * t) * (0.35 + 0.65 * bright)))
    return h.afar(mix(own, around, 0.86 * h.off), air)
  }

  fun draw(piece: Piece, n: Int) {
    val c = piece.colour
    snow = if (h.white && c != SKY && c != LAMP && c != PANE) 0.94 * smooth(4.0, 9.0, piece.up.toDouble()) else 0.0
    if (piece.width > 0) return stroke(piece, c)
    val at = piece.at
    var y0 = at[1].toDouble()
    var y1 = y0
    for (i in 1 until at.size step 2) {
      y0 = min(y0, at[i].toDouble())
      y1 = max(y1, at[i].toDouble())
    }
    trace(at)
    when (c) {
      SKY -> {
        g.fillStyle(fall(y0, y1, Stop(0.0, mix(h.horizon, h.zenith, 0.22)), Stop(1.0, mix(h.horizon, h.zenith, 0.62))))
        g.fill()
      }
      // The sky by day, a lamp behind it at night, for the first of the two.
      LAMP, PANE -> {
        val on = if (c == LAMP) max(h.night, 0.6 * h.dusk) else 0.0
        val low = mix(mix(ink(0x3d566c), h.dark, 0.6 * h.dim), h.window, on)
        val top = mix(mix(h.zenith, ink(0x5d7d92), 0.45), mix(h.window, ink(0xfff6dc), 0.35), on)
        g.fillStyle(fall(y0, y1, Stop(0.0, h.afar(top, air)), Stop(1.0, h.afar(low, air))))
        g.fill()
      }
      else -> {
        val l = lerp(piece.left.toDouble(), piece.right.toDouble(), h.right)
        val fill = tone(c, l)
        if (y1 - y0 > 7) {
          val way = fall(y0, y1, Stop(0.0, tone(c, l + 1.2)), Stop(0.6, fill), Stop(1.0, mix(fill, tone(mix(c, h.shade, 0.3), l), 0.55)))
          g.fillStyle(way)
          g.strokeStyle(way)
        } else {
          g.fillStyle(fill)
          g.strokeStyle(fill)
        }
        g.lineWidth = 0.25
        g.fill()
        g.stroke()
        if (piece.floors > 0 && at.size >= 8) windows(piece, n, c, l, fill)
      }
    }
  }

  private fun trace(at: FloatArray, close: Boolean = true) {
    g.beginPath()
    for (i in at.indices step 2) g.lineTo(at[i].toDouble(), at[i + 1].toDouble())
    if (close) g.closePath()
  }

  private fun stroke(piece: Piece, c: Int) {
    val lamp = c == LAMP
    val on = if (lamp) max(h.night, h.dusk) else 0.0
    if (on > 0.3) {
      val x = piece.at[0].toDouble()
      val y = piece.at[1].toDouble()
      val r = piece.width * 5
      g.globalAlpha = 0.5 * on
      g.fillStyle(halo(x, y, r, Stop(0.0, h.window), Stop(1.0, alpha(h.window, 0.0))))
      g.fillRect(x - r, y - r, 2 * r, 2 * r)
    }
    g.strokeStyle(if (lamp) mix(tone(ink(0xfff6e0), 7.0), ink(0xfff1c4), on) else tone(c, 7.0))
    g.lineWidth = max(0.24, piece.width)
    g.globalAlpha = clamp(piece.width * 100 / 22, 0.3, 1.0)
    trace(piece.at, close = false)
    g.stroke()
    g.globalAlpha = 1.0
  }

  private fun windows(piece: Piece, n: Int, c: Int, l: Double, fill: Int) {
    val q = piece.at
    val rows = piece.floors
    val cols = piece.windows
    val w = hypot((q[2] - q[0]).toDouble(), (q[3] - q[1]).toDouble()) / cols
    val ch = hypot((q[6] - q[0]).toDouble(), (q[7] - q[1]).toDouble()) / rows
    val wide = min(w * 0.46, ch * 0.52)
    val high = min(ch * 0.7, wide * 2.3)
    if (wide < 0.35 || high < 0.5) return
    fun at(k: Int, u: Double, v: Double) = lerp(lerp(q[k].toDouble(), q[2 + k].toDouble(), u), lerp(q[6 + k].toDouble(), q[4 + k].toDouble(), u), v)
    val along = (q[2] - q[0]).toDouble()
    val slope = (q[3] - q[1]) / if (along == 0.0) 1.0 else along
    val trim = tone(mix(c, WHITE, 0.55), l + 3)
    val glass = mix(fill, if (h.night > 0.4) h.dark else GLASS, 0.66)
    val gleam = mix(h.window, h.haze, air * 0.4)
    val sill = mix(fill, h.dark, 0.25)
    for (row in 0 until rows) for (col in 0 until cols) {
      val x = at(0, (col + 0.5) / cols, (row + 0.5) / rows)
      val y = at(1, (col + 0.5) / cols, (row + 0.5) / rows)
      val pane = if (h.night > 0.4 && chance(row * 7 + col, n) < 0.62) gleam else glass
      if (wide > 1.1) arch(x, y - wide * 0.12, wide * 0.71, high + wide * 0.42, slope, trim)
      arch(x, y, wide / 2, high, slope, pane)
      if (wide <= 1.5) continue
      g.strokeStyle(mix(pane, trim, 0.6))
      g.lineWidth = wide * 0.09
      g.beginPath()
      g.moveTo(x, y - high / 2)
      g.lineTo(x, y + high / 2)
      g.moveTo(x - wide / 2, y - high * 0.12 - wide / 2 * slope)
      g.lineTo(x + wide / 2, y - high * 0.12 + wide / 2 * slope)
      g.stroke()
      g.fillStyle(sill)
      g.fillRect(x - wide * 0.8, y + high / 2, wide * 1.6, wide * 0.12)
    }
  }

  /** A round-headed window [high] tall, [k] on each side of its middle, in a wall that goes away. */
  private fun arch(x: Double, y: Double, k: Double, high: Double, slope: Double, colour: Int) {
    val top = y - high / 2
    val foot = y + high / 2
    val lean = k * slope
    g.fillStyle(colour)
    g.beginPath()
    g.moveTo(x - k, foot - lean)
    g.lineTo(x - k, top + k * 0.9 - lean)
    g.quadraticCurveTo(x - k, top - lean, x, top)
    g.quadraticCurveTo(x + k, top + lean, x + k, top + k * 0.9 + lean)
    g.lineTo(x + k, foot + lean)
    g.closePath()
    g.fill()
  }
}
