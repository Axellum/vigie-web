package fr.auxfilsdesidees.vigie.ui.scene.aerial

import android.graphics.PorterDuff
import fr.auxfilsdesidees.vigie.ui.scene.Pen
import fr.auxfilsdesidees.vigie.ui.scene.Stop
import fr.auxfilsdesidees.vigie.ui.scene.WHITE
import fr.auxfilsdesidees.vigie.ui.scene.alpha
import fr.auxfilsdesidees.vigie.ui.scene.chance
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.fall
import fr.auxfilsdesidees.vigie.ui.scene.glow
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.mix
import fr.auxfilsdesidees.vigie.ui.scene.place.ABOVE
import fr.auxfilsdesidees.vigie.ui.scene.place.FLAT
import fr.auxfilsdesidees.vigie.ui.scene.place.Face
import fr.auxfilsdesidees.vigie.ui.scene.place.House
import fr.auxfilsdesidees.vigie.ui.scene.place.Panorama
import fr.auxfilsdesidees.vigie.ui.scene.place.SLOPE
import fr.auxfilsdesidees.vigie.ui.scene.place.Tree
import fr.auxfilsdesidees.vigie.ui.scene.place.TreeInk
import fr.auxfilsdesidees.vigie.ui.scene.place.WALL
import fr.auxfilsdesidees.vigie.ui.scene.polygon
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val AWNINGS = intArrayOf(ink(0xb5483a), ink(0x35577d), ink(0x3f6f5c), ink(0xefe3cc), ink(0xc98f3a), ink(0x7a3a4a))
private val CHURCH = ink(0xefe2c9)
private val GOLD = ink(0xffc46e)

/** Begins a shape through its points, two numbers each. */
internal fun Pen.trace(p: DoubleArray) {
  beginPath()
  for (i in p.indices step 2) lineTo(p[i], p[i + 1])
  closePath()
}

/** A box standing on ([x], [y]), [w] on each side of it and [h] high. */
internal fun Pen.block(x: Double, y: Double, w: Double, h: Double, colour: Int) {
  fillStyle(colour)
  fillRect(x - w, y - h, 2 * w, h)
}

/** A side of a building as a sheet: where a point of it is in the drawing, by how far along it and how high up it is, 0 to 1. Its corners: its foot from the left, then its top from the right. */
private class Sheet(private val p: DoubleArray, c: Int, d: Int) {
  val cx = p[2 * c]
  val cy = p[2 * c + 1]
  val dx = p[2 * d]
  val dy = p[2 * d + 1]
  val wide = hypot(p[2] - p[0], p[3] - p[1])

  fun x(u: Double, v: Double) = lerp(lerp(p[0], p[2], u), lerp(dx, cx, u), v)

  fun y(u: Double, v: Double) = lerp(lerp(p[1], p[3], u), lerp(dy, cy, u), v)

  fun box(g: Pen, u0: Double, v0: Double, u1: Double, v1: Double, colour: Int) {
    g.fillStyle(colour)
    shape(g, u0, v0, u1, v1)
  }

  fun shape(g: Pen, u0: Double, v0: Double, u1: Double, v1: Double) =
    g.polygon(x(u0, v0), y(u0, v0), x(u1, v0), y(u1, v0), x(u1, v1), y(u1, v1), x(u0, v1), y(u0, v1))
}

/** Draws what stands in a place at an hour, from the farthest to the nearest. [trees]: in that order too, as are the lists of its file. */
internal class AerialTown(private val m: Panorama, private val style: Buildings, private val trees: List<Tree>, private val h: AerialHour, private val wood: TreeInk) {
  private val perMetre = m.pxPerDeg * 57.3
  private val one = if (h.right > 0.5) 1 else 0

  fun draw(g: Pen) {
    groundShades(g)
    trees.forEach { tree -> drawTreeShade(g, tree, h, wood) }
    var thing = 0
    var tree = 0
    var monument = 0
    fun things(beyond: Double) {
      while (thing < m.things.size && m.things[thing].metres > beyond) drawThing(g, m.things[thing], thing++, h)
    }
    fun woods(beyond: Double) {
      while (tree < trees.size && trees[tree].metres > beyond) {
        things(trees[tree].metres)
        drawLeafyTree(g, trees[tree], tree++, h, wood)
      }
      things(beyond)
    }
    fun rest(beyond: Double) {
      while (monument < m.monuments.size && m.monuments[monument].metres > beyond) {
        woods(m.monuments[monument].metres.toDouble())
        drawMonument(g, m.monuments[monument++], h)
      }
      woods(beyond)
    }
    m.houses.forEachIndexed { n, house ->
      rest(house.metres.toDouble())
      HouseDrawing(g, house, n).draw()
    }
    rest(0.0)
  }

  /** Every shadow on the ground at once, by distance: two that cross make no darker one. */
  private fun groundShades(g: Pen) {
    if (h.sun <= 0.4) return
    g.fillStyle(mix(h.ground, h.shade, 0.62))
    for ((from, until) in listOf(1500 to Int.MAX_VALUE, 700 to 1500, 350 to 700, 0 to 350)) {
      g.globalAlpha = 0.62 * h.sun * (1 - h.airAt(from.toDouble()))
      g.beginPath()
      for (house in m.houses) {
        val q = house.shades[one]
        if (house.metres < from || house.metres >= until || q.isEmpty()) continue
        g.moveTo(q[0], q[1])
        for (i in 2 until q.size step 2) g.lineTo(q[i], q[i + 1])
        g.closePath()
      }
      g.fill()
    }
    g.globalAlpha = 1.0
  }

  private inner class HouseDrawing(private val g: Pen, private val house: House, private val n: Int) {
    /** The points of a metre there. */
    private val s = perMetre / house.metres
    private val air = h.airAt(house.metres.toDouble())
    private val church = house.church
    private val wall = if (church) CHURCH else mix(style.walls.pick(chance(n, 3)), ink(if (chance(n, 21) < 0.5) 0xfff4e0 else 0xa9835f), 0.16 * chance(n, 22))
    private val tiles = mix(style.roofs.pick(chance(n, 4)), ink(if (chance(n, 23) < 0.5) 0xf0c8a0 else 0x5a4a4c), 0.2 * chance(n, 24))
    private val dark = h.afar(mix(h.shade, ink(0x1d2a3c), 0.55), air)
    private val shops = !church && chance(n, 31) < style.shops
    private val irons = !church && chance(n, 32) < style.balconies
    private val shutter = if (style.shutters.isNotEmpty() && !church && chance(n, 33) < 0.8) style.shutters.pick(chance(n, 34)) else null
    private val trimmed = mix(wall, style.trim, 0.72)

    /** A colour in the light [l] of a face, 0 to 15; [deep]: a little more in the shade. */
    private fun tone(c: Int, l: Double, deep: Double = 0.0): Int {
      val t = clamp(l / 8) * h.sun
      val lit = mix(mix(c, h.shade, (0.52 + 0.2 * h.dusk) * (1 - t) + deep), h.warm, (0.34 + 0.3 * h.dusk) * t * h.day)
      return h.afar(mix(lit, h.dark, h.dim), air)
    }

    fun draw() {
      // A thin dark edge parts a building from those behind it.
      if (s > 0.25) {
        g.strokeStyle(dark)
        g.globalAlpha = 0.34
        g.lineWidth = min(1.1, 0.5 + 0.25 * s)
        g.roundJoins()
        for (f in house.faces) {
          g.trace(f.at)
          g.stroke()
        }
        g.globalAlpha = 1.0
      }
      for (f in house.faces) {
        val l = lerp(f.left.toDouble(), f.right.toDouble(), h.right)
        when (f.kind) {
          WALL -> wall(f, l)
          FLAT -> terrace(f, l)
          else -> roof(f, l)
        }
      }
      if (h.sun > 0.35 && air < 0.5) shadows()
      if (h.night > 0.3 && n % max(4, m.houses.size / 170) == 0 && house.faces.isNotEmpty())
        g.glow(house.faces[0].at[0], house.faces[0].at[1] - 4, 13 + 5 * s, h.window, 0.26 * h.night * (1 - air))
    }

    private fun wall(f: Face, l: Double) {
      val q = f.at
      // A gable has its tip between its two top corners.
      val sheet = Sheet(q, c = 2, d = if (q.size > 8) 4 else 3)
      val fill = tone(wall, l)
      g.trace(q)
      if (abs(sheet.dy - q[1]) > 5)
        g.fillStyle(fall(min(sheet.cy, sheet.dy), max(q[1], q[3]), Stop(0.0, tone(wall, l + 1)), Stop(0.55, fill), Stop(1.0, tone(mix(wall, h.shade, 0.24), l * 0.8, 0.06))))
      else g.fillStyle(fill)
      g.fill()
      if (f.floors > 0 && air <= 0.72) openings(f, l, sheet, fill, abs(sheet.dy - q[1]) / f.floors)
    }

    /** [ch]: the height of a storey. */
    private fun openings(f: Face, l: Double, at: Sheet, fill: Int, ch: Double) {
      val rows = f.floors
      val cols = f.windows
      val cw = at.wide / cols
      val glass = mix(fill, if (h.night > 0.4) h.dark else GLASS, 0.62 - 0.3 * clamp((3 - ch) / 3))
      val gleam = h.afar(h.window, air * 0.5)
      fun lit(row: Int, col: Int) = chance(row * 31 + col, n + 50) < 0.46 * h.night + 0.2 * h.dusk
      // Far away, a quiet rhythm of windows.
      if (ch < 2.4 || cw < 1.5) {
        val w = clamp(cw * 0.36, 0.4, 1.6)
        val tall = clamp(ch * 0.52, 0.5, 2.0)
        for (row in 0 until rows) for (col in 0 until cols) {
          val u = (col + 0.5) / cols
          val v = (row + 0.52) / rows
          g.fillStyle(if (lit(row, col)) gleam else glass)
          g.fillRect(at.x(u, v) - w / 2, at.y(u, v) - tall / 2, w, tall)
        }
        if (ch > 1.6) at.box(g, 0.0, 1 - 0.18 / rows, 1.0, 1.0, mix(fill, dark, 0.3))
        return
      }
      val trim = tone(trimmed, l + 1)
      val near = ch > 5 && cw > 2.6
      val bar = ch * 0.03 / at.wide
      val street = shops && rows > 2
      val dv = 1.0 / rows
      val blind = shutter?.let { tone(it, l) }
      for (row in 0 until rows) {
        if (row == 0 && street) {
          shopfront(l, at, fill, glass, gleam, trim, dv, max(1, (cols / 2.0).roundToInt()), ch)
          continue
        }
        val v0 = row * dv
        val top = row == rows - 1
        val base = v0 + dv * 0.2
        val end = base + dv * if (top) 0.46 else 0.6
        val half = (if (near) 0.17 else 0.19) / cols
        for (col in 0 until cols) {
          val u = (col + 0.5) / cols
          val a = u - half
          val b = u + half
          val on = lit(row, col)
          val pane = if (on) gleam else glass
          if (ch > 3.2) at.box(g, a - bar * 1.6, base - dv * 0.03, b + bar * 1.6, end + dv * 0.07, trim)
          if (blind != null) {
            if (!on && chance(row * 7 + col, n + 70) < 0.13) {
              at.box(g, a, base, b, end, blind)
              if (near) at.box(g, u - bar * 0.35, base, u + bar * 0.35, end, mix(blind, dark, 0.4))
              continue
            }
            at.box(g, a - half * 0.98 - bar * 0.5, base, a - bar * 0.5, end, blind)
            at.box(g, b + bar * 0.5, base, b + half * 0.98 + bar * 0.5, end, blind)
          }
          at.box(g, a, base, b, end, pane)
          if (near) {
            val cross = lerp(base, end, 0.64)
            val wooden = mix(pane, trim, 0.55)
            at.box(g, a, end - dv * 0.08, b, end, mix(pane, dark, 0.45))
            at.box(g, u - bar * 0.3, base, u + bar * 0.3, end, wooden)
            at.box(g, a, cross, b, cross + dv * 0.025, wooden)
          }
          if (irons && row == 1 && blind == null && ch > 3.4) {
            at.box(g, a - bar * 3, base - dv * 0.03, b + bar * 3, base + dv * 0.2, mix(fill, dark, 0.62))
            if (near) at.box(g, a - bar * 3, base + dv * 0.2, b + bar * 3, base + dv * 0.235, dark)
          }
        }
        if (row == 0 && ch > 3) at.box(g, 0.0, dv * 0.95, 1.0, dv * 1.02, mix(fill, trim, 0.7))
        if (irons && blind != null && row % 2 == 1 && !top && ch > 3.4) {
          at.box(g, 0.03, v0 + dv * 0.14, 0.97, v0 + dv * 0.33, mix(fill, dark, 0.34))
          at.box(g, 0.03, v0 + dv * 0.33, 0.97, v0 + dv * 0.36, dark)
          at.box(g, 0.02, v0 + dv * 0.1, 0.98, v0 + dv * 0.14, trim)
        }
      }
      // The cornice and its shadow.
      at.box(g, 0.0, 1 - 0.3 * dv, 1.0, 1 - 0.13 * dv, mix(fill, dark, 0.26))
      at.box(g, -bar, 1 - 0.14 * dv, 1 + bar, 1.0, trim)
      if (h.night > 0.4 && street) {
        g.fillStyle(fall(f.at[1] - ch * 2.2, f.at[1], Stop(0.0, alpha(GOLD, 0.0)), Stop(1.0, alpha(GOLD, 0.2 * h.night * (1 - air)))))
        at.shape(g, 0.0, 0.0, 1.0, 2.2 * dv)
      }
    }

    private fun shopfront(l: Double, at: Sheet, fill: Int, glass: Int, gleam: Int, trim: Int, dv: Double, units: Int, ch: Double) {
      at.box(g, 0.0, 0.0, 1.0, dv * 0.98, tone(mix(wall, ink(0x8a7a6c), 0.35), l * 0.8))
      for (k in 0 until units) {
        val u0 = (k + 0.1) / units
        val u1 = (k + 0.9) / units
        val out = 0.02 / units
        at.box(g, u0, 0.1 * dv, u1, dv * 0.72, if (chance(k, n + 61) < 0.75 * h.night + 0.3 * h.dusk) gleam else mix(glass, fill, 0.25))
        if (chance(k, n + 62) < 0.6) {
          val cloth = tone(AWNINGS.pick(chance(k, n + 63)), l + 3)
          at.box(g, u0 - out, dv * 0.6, u1 + out, dv * 0.84, cloth)
          if (ch > 5) at.box(g, u0 - out, dv * 0.6, u1 + out, dv * 0.65, mix(cloth, dark, 0.35))
        } else if (ch > 4) at.box(g, u0, dv * 0.74, u1, dv * 0.86, mix(fill, dark, 0.3))
      }
      at.box(g, 0.0, dv * 0.93, 1.0, dv * 1.02, trim)
    }

    /** What a roof made of [c] is like in the light [l], or the snow on it. */
    private fun cover(c: Int, l: Double, deep: Double = 0.0): Int =
      if (h.white) h.afar(mix(h.snowShade, h.snowLit, clamp(l / 12) * h.sun), air) else tone(c, l, deep)

    private fun terrace(f: Face, l: Double) {
      val q = f.at
      val corners = q.size / 2
      val c = mix(tiles, style.flat, 0.7)
      g.trace(q)
      g.fillStyle(cover(c, l))
      g.fill()
      if (s > 0.8 && !h.white) {
        g.strokeStyle(tone(trimmed, l))
        g.globalAlpha = 0.5
        g.lineWidth = min(1.0, 0.35 * s)
        g.stroke()
        g.globalAlpha = 1.0
      }
      if (s <= 1.9) return
      // A parapet around it, where its outline has no hollow.
      var left = true
      var right = true
      for (i in 0 until corners) {
        val b = (i + 1) % corners
        val d = (i + 2) % corners
        val bend = (q[2 * b] - q[2 * i]) * (q[2 * d + 1] - q[2 * b + 1]) - (q[2 * b + 1] - q[2 * i + 1]) * (q[2 * d] - q[2 * b])
        left = left && bend > -3
        right = right && bend < 3
      }
      if (!left && !right) return
      val xs = q.filterIndexed { i, _ -> i % 2 == 0 }
      val cx = xs.average()
      val cy = q.filterIndexed { i, _ -> i % 2 == 1 }.average()
      val wide = xs.max() - xs.min()
      g.save()
      g.trace(DoubleArray(q.size) { if (it % 2 == 0) lerp(cx, q[it], 0.94) else lerp(cy, q[it], 0.94) + 0.28 * s })
      g.fillStyle(cover(c, l - 1.5, 0.08))
      g.fill()
      g.clip()
      for (i in 0 until ceil(min(7.0, wide / (6 * s))).toInt()) {
        val x = cx + (chance(i, n + 90) - 0.5) * wide * 0.8
        val y = cy + (chance(i, n + 91) - 0.5) * wide * 0.12
        val w = (0.8 + chance(i, n + 92)) * s
        val t = 0.8 * s
        g.block(x, y, w, t, tone(ink(0xb9b2a8), 2.0))
        g.fillStyle(tone(ink(0xe4e0d6), 7.0))
        g.polygon(x - w, y - t, x + w, y - t, x + w * 0.8, y - t * 1.5, x - w * 0.8, y - t * 1.5)
      }
      g.restore()
    }

    private fun roof(f: Face, l: Double) {
      val q = f.at
      val corners = q.size / 2
      val ridge = corners > 3
      val at = Sheet(q, c = 2, d = if (ridge) 3 else 2)
      val y0 = min(at.cy, at.dy)
      val y1 = max(q[1], q[3])
      val rise = y1 - y0
      val wide = at.wide
      g.trace(q)
      if (f.kind == ABOVE) g.fillStyle(cover(tiles, l + 3.3))
      else if (rise > 2.5) g.fillStyle(fall(y0, y1, Stop(0.0, cover(tiles, l + 3.4)), Stop(1.0, cover(tiles, l + 0.6, 0.05))))
      else g.fillStyle(cover(tiles, l + 2))
      g.fill()
      if (!h.white && rise > 3 && wide > 5) {
        val rows = clamp((rise / 1.15).roundToInt().toDouble(), 3.0, 13.0).toInt()
        g.strokeStyle(tone(tiles, l - 2, 0.12))
        g.globalAlpha = 0.42
        g.lineWidth = 0.32
        g.beginPath()
        for (i in 1 until rows) {
          val v = i.toDouble() / rows
          g.moveTo(at.x(0.0, v), at.y(0.0, v))
          g.lineTo(at.x(1.0, v), at.y(1.0, v))
        }
        if (s > 1.6) {
          var i = 1
          while (i < wide / 2.2) {
            val u = i * 2.2 / wide
            val v = chance(i, n + 80) * 0.8
            g.moveTo(at.x(u, v), at.y(u, v))
            g.lineTo(at.x(u, v + 0.16), at.y(u, v + 0.16))
            i++
          }
        }
        g.stroke()
        g.globalAlpha = 1.0
      }
      if (f.kind != SLOPE || s < 0.3) return
      if (s > 0.35) {
        line(q[0], q[1], q[2], q[3], cover(tiles, l - 3, 0.18), clamp(0.3 * s, 0.25, 1.0))
        if (corners == 4 && hypot(at.cx - at.dx, at.cy - at.dy) > 0.8 * s) line(at.dx, at.dy, at.cx, at.cy, cover(tiles, l + 6), clamp(0.32 * s, 0.25, 1.1))
      }
      val metres = wide / s
      if (style.dormers > 0 && rise > 3.4 && ridge && s > 0.7) dormers(at, l, min(1.7 * s, rise * 0.62), (metres * style.dormers / 100 + chance(n, 41)).toInt())
      if (style.chimneys > 0 && (l > 3 || !ridge || n % 2 == 1)) chimneys(at, f.left, min(5, (metres * style.chimneys / 100 + chance(n, 43)).toInt()))
    }

    private fun dormers(at: Sheet, l: Double, t: Double, count: Int) {
      val front = tone(trimmed, l)
      val w = 0.75 * s
      for (i in 0 until count) {
        val x = at.x((i + 0.5) / count, 0.16)
        val y = at.y((i + 0.5) / count, 0.16)
        g.block(x, y, w * 1.05, t, front)
        g.block(x, y - t * 0.1, w * 0.62, t * 0.78, if (chance(i, n + 42) < 0.4 * h.night) h.window else mix(front, GLASS, 0.7))
        g.fillStyle(if (h.white) h.snowLit else tone(tiles, l + 3))
        g.polygon(x - w * 1.4, y - t, x + w * 1.4, y - t, x, y - t * 1.45)
      }
    }

    private fun chimneys(at: Sheet, left: Int, count: Int) {
      val c = tone(style.chimney, 6.0)
      for (i in 0 until count) {
        val u = 0.12 + 0.76 * chance(i * 3 + left, n + 44)
        val x = at.x(u, 0.8)
        val y = at.y(u, 0.8) + 0.5 * s
        val w = (0.45 + 0.35 * chance(i, n + 46)) * s
        val t = (1.9 + 0.8 * chance(i, n + 45)) * s
        g.block(x, y, w, t + 0.5 * s, c)
        g.block(x - h.side * w * 0.6, y, w * 0.4, t + 0.5 * s, mix(c, dark, 0.4))
        if (s <= 0.9) continue
        val top = y - 0.5 * s - t
        g.block(x, top, w * 1.2, 0.24 * s, if (h.white) h.snowLit else mix(c, WHITE, 0.2))
        g.fillStyle(tone(ink(0xb8684a), 6.0))
        for (o in doubleArrayOf(-0.5, 0.5)) g.polygon(x + (o - 0.24) * w, top - 0.2 * s, x + (o + 0.24) * w, top - 0.2 * s, x + (o + 0.18) * w, top - 0.8 * s, x + (o - 0.18) * w, top - 0.8 * s)
      }
    }

    private fun line(x0: Double, y0: Double, x1: Double, y1: Double, colour: Int, width: Double) {
      g.strokeStyle(colour)
      g.lineWidth = width
      g.beginPath()
      g.moveTo(x0, y0)
      g.lineTo(x1, y1)
      g.stroke()
    }

    /** The shadow of the others, on the walls then on the roofs. */
    private fun shadows() {
      val veil = mix(mix(h.shade, WHITE, 0.5), WHITE, 1 - h.sun + air)
      g.composite = PorterDuff.Mode.MULTIPLY
      for (f in house.faces) {
        val cast = f.cast ?: continue
        val q = f.at
        fun share(i: Int) = (if (one == 1) cast[i].toInt() and 15 else cast[i].toInt() shr 4 and 15) / 15.0
        if (f.kind != WALL) {
          val part = share(0)
          if (part < 0.1) continue
          g.fillStyle(towards(veil, min(1.0, part * 1.1)))
          g.trace(q)
          g.fill()
          continue
        }
        if (lerp(f.left.toDouble(), f.right.toDouble(), h.right) < 1) continue
        val at = Sheet(q, c = 2, d = if (q.size > 8) 4 else 3)
        val count = cast.size
        // A step where the shadow stops short, a slope where it goes up or down.
        fun sharp(i: Int, j: Int) = abs(share(i) - share(j)) > 0.25
        fun point(u: Double, v: Double) = g.lineTo(at.x(u, v), at.y(u, v))
        g.fillStyle(veil)
        g.beginPath()
        point(0.0, 0.0)
        for (i in 0 until count) {
          point(if (i > 0) (i + if (sharp(i, i - 1)) 0.02 else 0.3) / count else 0.0, share(i))
          point(if (i < count - 1) (i + if (sharp(i, i + 1)) 0.98 else 0.7) / count else 1.0, share(i))
        }
        point(1.0, 0.0)
        g.fill()
      }
      g.composite = null
    }
  }
}

/** What to multiply by, for [part] of a veil. */
private fun towards(veil: Int, part: Double): Int {
  fun of(shift: Int) = lerp(255.0, (veil shr shift and 0xff).toDouble(), part).roundToInt() shl shift
  return ink(of(16) or of(8) or of(0))
}
