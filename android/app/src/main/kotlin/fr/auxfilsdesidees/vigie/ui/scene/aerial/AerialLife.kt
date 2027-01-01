package fr.auxfilsdesidees.vigie.ui.scene.aerial

import fr.auxfilsdesidees.vigie.ui.scene.Pen
import fr.auxfilsdesidees.vigie.ui.scene.WHITE
import fr.auxfilsdesidees.vigie.ui.scene.chance
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.glow
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.mix
import fr.auxfilsdesidees.vigie.ui.scene.place.Mover
import fr.auxfilsdesidees.vigie.ui.scene.place.Panorama
import fr.auxfilsdesidees.vigie.ui.scene.polygon
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * What moves in a place seen from the air, painted again in each frame: its boats, those who walk there, its fountains, its birds.
 */

/** What goes along a way, as the files name it. */
private const val SAIL = "voile"
private const val LAUNCH = "barque"
private const val KAYAK = "kayak"
private const val WALK = "pieton"

/** What stays where it is: the water of a fountain, as many metres high as the file says seconds. */
private const val FOUNTAIN = "jet"

private val SKIN = ink(0xb98468)
private val KAYAKS = inks(0xe0a03a, 0xc9493c, 0x3f8f9c, 0xd9c33f, 0x5f9a56)
private val JIBS = inks(0xf4ead2, 0xe2705a, 0x7fb0c4)

/** A point of a way: where it is, the points of a metre there, whether it is in sight. */
private class Spot(val x: Double, val y: Double, val s: Double, val seen: Boolean)

private fun Mover.at(step: Double): Spot {
  val k = clamp(step, 0.0, way.size - 1.0)
  val i = min(way.size - 2, k.toInt())
  val f = k - i
  val (a, b) = way[i] to way[i + 1]
  return Spot(lerp(a[0], b[0], f), lerp(a[1], b[1], f), lerp(a[2], b[2], f), a[3] > 0 && b[3] > 0)
}

/** Everything on its way at a time of the motion ([seconds]), from the farthest: what floats ([water]), or what walks and springs. */
internal fun drawMovers(g: Pen, m: Panorama, seconds: Double, h: AerialHour, water: Boolean) {
  val t = Toned(h, 0.05)
  val all = ArrayList<Pair<Double, () -> Unit>>()
  m.movers.forEachIndexed { v, mover ->
    if (mover.what == FOUNTAIN) {
      // Neither in the rain nor in the frost.
      if (!water && !h.wet && !h.white) mover.way[0].takeIf { it[3] > 0 }?.let { all += it[1] to { fountain(g, it[0], it[1], it[2], mover.seconds, seconds, h) } }
      return@forEachIndexed
    }
    if (water == (mover.what == WALK)) return@forEachIndexed
    if (mover.what == KAYAK && (h.night > 0.25 || h.wet || h.white)) return@forEachIndexed
    for (k in 0 until mover.count) {
      if (mover.what == WALK && h.wet && chance(k, 71 + v) > 0.35) continue
      val u = (seconds / mover.seconds + k.toDouble() / mover.count + if (mover.count > 1) 0.35 * chance(k, 70 + v) / mover.count else 0.5) % 1
      val at = u * (mover.way.size - 1 + 2 * mover.steps) - mover.steps
      val bow = mover.at(at)
      val stern = mover.at(at - mover.steps)
      if (!bow.seen || !stern.seen) continue
      all += max(bow.y, stern.y) to {
        // It comes and goes little by little at the ends of its way.
        g.globalAlpha = min(1.0, min(u, 1 - u) * 14)
        val n = k + 10 * v
        when (mover.what) {
          WALK -> drawSomeone(g, bow.x, bow.y, bow.s, n, t, sin(seconds * 5.5 + n))
          KAYAK -> kayak(g, stern, bow, n, seconds, t)
          SAIL -> sail(g, stern, bow, n, seconds, t)
          LAUNCH -> Launch(g, m, mover, at, stern, bow, n, t).draw()
        }
        g.globalAlpha = 1.0
      }
    }
  }
  all.sortBy { it.first }
  all.forEach { it.second() }
}

private fun fountain(g: Pen, x: Double, y: Double, s: Double, tall: Double, seconds: Double, h: AerialHour) {
  val c = mix(mix(WHITE, h.haze, 0.12), h.dark, 0.3 * h.night)
  val a = 1 - 0.45 * h.night
  g.save()
  g.strokeStyle(c)
  g.roundCaps()
  fun column(wide: Double, high: Double, part: Double) {
    g.globalAlpha = part * a
    g.lineWidth = max(0.35, wide * s)
    g.beginPath()
    g.moveTo(x, y)
    g.lineTo(x, y - tall * high * s * (1 + 0.03 * sin(seconds * 5)))
    g.stroke()
  }
  column(0.62, 0.7, 0.35)
  column(0.34, 0.92, 0.8)
  g.fillStyle(c)
  // Drops thrown up, that fall back around it.
  for (i in 0 until 54) {
    val u = (seconds * 0.5 + chance(i, 91)) % 1
    val up = tall * (0.86 + 0.16 * chance(i, 93)) * (1 - (2 * u - 1) * (2 * u - 1))
    val out = (chance(i, 92) * 2 - 1) * tall * 0.15 * u * u
    val r = max(0.28, (0.1 + 0.16 * u) * s)
    g.globalAlpha = 0.62 * a * (1 - 0.6 * u)
    g.ellipse(x + out * s, y - up * s, r, r * 1.3)
  }
  g.globalAlpha = 0.4 * a
  g.ellipse(x, y, tall * 0.17 * s, max(0.4, tall * 0.045 * s))
  g.restore()
}

private fun kayak(g: Pen, a: Spot, b: Spot, n: Int, seconds: Double, t: Toned) {
  val shown = g.globalAlpha
  val s = (a.s + b.s) / 2
  val c = KAYAKS[n % 5]
  val rock = 0.05 * s * sin(seconds * 1.4 + n)
  fun x(e: Double) = lerp(a.x, b.x, e)
  fun y(e: Double) = lerp(a.y, b.y, e) + rock
  val beam = 0.34 * s
  val (px, py) = x(-0.05) to y(-0.05)
  val (qx, qy) = x(1.05) to y(1.05)
  val (kx, ky) = x(0.22) to y(0.22)
  val (lx, ly) = x(0.78) to y(0.78)
  // Its wake, and what the water gives back of it.
  g.globalAlpha = 0.3 * shown
  g.strokeStyle(WHITE)
  g.lineWidth = max(0.3, 0.07 * s)
  g.beginPath()
  for (side in intArrayOf(-1, 1)) {
    g.moveTo(px, py)
    g.lineTo(x(-0.7) + side * 0.6 * s, y(-0.7) + 0.35 * s)
  }
  g.stroke()
  g.globalAlpha = 0.25 * shown
  g.fillStyle(t(c))
  g.polygon(px, py, kx, ky + beam * 1.7, lx, ly + beam * 1.7, qx, qy)
  g.globalAlpha = shown
  g.fillStyle(t(c, 0.5))
  g.polygon(px, py, kx, ky - beam * 0.7, lx, ly - beam * 0.7, qx, qy, lx, ly + beam * 0.8, kx, ky + beam * 0.8)
  g.fillStyle(t(mix(c, WHITE, 0.25)))
  g.polygon(px, py, kx, ky - beam * 0.7, lx, ly - beam * 0.7, qx, qy, lx, ly - beam * 0.05, kx, ky - beam * 0.05)
  val stroke = 0.4 * s * sin(seconds * 2.6 + n * 2)
  fun paddler(e: Double, coat: Int) {
    val (ox, oy) = x(e) to y(e)
    g.fillStyle(t(CLOTHES[coat % 8]))
    g.polygon(ox - 0.2 * s, oy - 0.1 * s, ox + 0.2 * s, oy - 0.1 * s, ox + 0.17 * s, oy - 0.68 * s, ox - 0.17 * s, oy - 0.68 * s)
    g.disc(ox, oy - 0.86 * s, 0.14 * s, t(SKIN))
    g.strokeStyle(t(ink(0xf0e9da)))
    g.lineWidth = max(0.28, 0.06 * s)
    g.beginPath()
    g.moveTo(ox - 0.95 * s, oy - 0.45 * s + stroke)
    g.lineTo(ox + 0.95 * s, oy - 0.45 * s - stroke)
    g.stroke()
  }
  if (n % 3 == 0) paddler(0.5, n)
  else {
    paddler(0.36, n)
    paddler(0.64, n + 3)
  }
}

private fun sail(g: Pen, a: Spot, b: Spot, n: Int, seconds: Double, t: Toned) {
  val shown = g.globalAlpha
  val s = (a.s + b.s) / 2
  val way = if (b.x > a.x) 1 else -1
  val y = b.y + 0.12 * s * sin(seconds * 1.1 + n)
  g.save()
  g.translate(b.x, y)
  fun boat(up: Double) {
    g.save()
    g.scale(1.0, up)
    g.rotate(0.07 * sin(seconds * 0.6 + n) + 0.1 * way)
    g.fillStyle(t(ink(0xfbfaf4)))
    g.polygon(-4.6 * s, -0.9 * s, 5.2 * s, -1.1 * s, 3.4 * s, 0.1 * s, -4 * s, 0.1 * s)
    g.fillStyle(t(ink(0xfdfbf4)))
    g.polygon(0.3 * s * way, -1.6 * s, 0.3 * s * way, -12 * s, -4.6 * s * way, -1.9 * s)
    g.fillStyle(t(JIBS[n % 3]))
    g.polygon(0.9 * s * way, -11 * s, 4.8 * s * way, -1.4 * s, 0.9 * s * way, -1.7 * s)
    g.restore()
  }
  g.globalAlpha = 0.24 * shown
  boat(-0.7)
  g.globalAlpha = shown
  boat(1.0)
  g.restore()
  if (t.h.night > 0.4) g.glow(b.x, y - 12 * s, 4.0, ink(0xfff0c4), 0.7)
}

/** A boat for a visit of the harbour, seen from a little above: it turns with its way, and shows the sides that face the eye. */
private class Launch(private val g: Pen, m: Panorama, private val mover: Mover, private val step: Double, private val a: Spot, private val b: Spot, private val n: Int, private val t: Toned) {
  private val s = (a.s + b.s) / 2

  /** How much the eye sees of the top of things there. */
  private val flat = max(0.05, ((a.y + b.y) / 2 - m.eyeY) / (m.pxPerDeg * 57.3))
  private val ahead = -(b.y - a.y) / (s * flat)
  private val east = (b.x - a.x) / s
  private val long = hypot(east, ahead).let { if (it == 0.0) 1.0 else it }
  private val nx = -ahead / long
  private val nz = east / long
  private val near = if (nz > 0) -1 else 1

  /** It comes towards the eye: its bow shows, not its stern. */
  private val coming = ahead < 0

  /** A point of it: from the stern (0) to the bow (1), to one side (m), and above the water (m). */
  private fun x(e: Double, side: Double) = lerp(a.x, b.x, e) + nx * side * s

  private fun y(e: Double, side: Double, z: Double) = lerp(a.y, b.y, e) - nz * side * s * flat - z * lerp(a.s, b.s, e)

  /** A shape through points of it, three numbers each. */
  private fun sheet(colour: Int, vararg p: Double) {
    g.fillStyle(colour)
    g.beginPath()
    for (i in p.indices step 3) g.lineTo(x(p[i], p[i + 1]), y(p[i], p[i + 1], p[i + 2]))
    g.closePath()
    g.fill()
  }

  /** What the water gives back of a piece of its side. */
  private fun below(colour: Int, e0: Double, e1: Double, z0: Double, z1: Double) = sheet(colour, e0, 0.0, -z0, e1, 0.0, -z0, e1, 0.0, -z1, e0, 0.0, -z1)

  private fun box(e0: Double, e1: Double, w: Double, z0: Double, z1: Double, side: Int, top: Int, end: Int) {
    val e = if (coming) e1 else e0
    sheet(side, e0, near * w, z0, e1, near * w, z0, e1, near * w, z1, e0, near * w, z1)
    sheet(end, e, -w, z0, e, w, z0, e, w, z1, e, -w, z1)
    sheet(top, e0, -w, z1, e1, -w, z1, e1, w, z1, e0, w, z1)
  }

  fun draw() {
    val shown = g.globalAlpha
    val night = t.h.night
    g.strokeStyle(mix(WHITE, t.h.haze, 0.3 + 0.4 * night))
    g.lineWidth = max(0.4, 0.18 * s)
    for (i in 0 until 5) {
      val p = mover.at(step - mover.steps * (1.02 + 0.13 * i))
      g.globalAlpha = shown * (0.5 - 0.09 * i)
      g.beginPath()
      g.moveTo(p.x - (2 + i) * s, p.y + 0.16 * (i + 1) * s)
      g.quadraticCurveTo(p.x, p.y - 0.12 * s, p.x + (2 + i) * s, p.y + 0.16 * (i + 1) * s)
      g.stroke()
    }
    g.globalAlpha = 0.28 * shown
    below(t(ink(0xf4f1e8)), 0.0, 1.0, 0.0, 1.7)
    below(t(ink(0xe4e6e2)), 0.08, 0.76, 1.4, 3.5)
    below(t(ink(0x54728a)), 0.1, 0.74, 1.95, 3.15)
    g.globalAlpha = shown
    hull()
    val cream = t(ink(0xdcdad2))
    val pane = if (night > 0.35) ink(0xffe3a6) else t(ink(0x4a6a82), 0.6)
    box(0.08, 0.76, 2.0, 1.7, 3.5, t(ink(0xeceae2)), t(ink(0xf7f5ee)), cream)
    for (i in 0 until 10) (0.1 + 0.065 * i).let { sheet(pane, it, near * 2.02, 2.05, it + 0.055, near * 2.02, 2.05, it + 0.055, near * 2.02, 3.15, it, near * 2.02, 3.15) }
    if (coming) sheet(pane, 0.762, -1.7, 2.2, 0.762, 1.7, 2.2, 0.762, 1.7, 3.15, 0.762, -1.7, 3.15)
    box(0.62, 0.74, 1.2, 3.5, 5.0, t(ink(0xf4f1e8)), t(WHITE), cream)
    deck(night)
    if (night > 0.35) g.glow(lerp(a.x, b.x, 0.45), lerp(a.y, b.y, 0.45) - 2 * s, 12 * s, ink(0xffcf82), 0.3)
  }

  private fun hull() {
    val w = near * 2.6
    val foot = w * 0.9
    val pale = t(ink(0xe2e0d8))
    if (coming) sheet(pale, 1.0, 0.0, 0.0, 0.8, -foot, 0.0, 0.8, -w, 1.7, 1.0, 0.0, 1.7)
    else sheet(pale, 0.0, foot, 0.0, 0.0, -foot, 0.0, 0.0, -w, 1.7, 0.0, w, 1.7)
    sheet(t(ink(0xfbf8f0)), 0.0, foot, 0.0, 0.8, foot, 0.0, 1.0, 0.0, 0.0, 1.0, 0.0, 1.7, 0.8, w, 1.7, 0.0, w, 1.7)
    val line = lerp(foot, w, 0.24)
    sheet(t(ink(0xa8433a)), 0.0, foot, 0.0, 0.8, foot, 0.0, 1.0, 0.0, 0.0, 1.0, 0.0, 0.408, 0.8, line, 0.408, 0.0, line, 0.408)
    sheet(t(ink(0xd9c8a8)), 0.0, w, 1.7, 0.8, w, 1.7, 1.0, 0.0, 1.7, 0.8, -w, 1.7, 0.0, -w, 1.7)
  }

  /** The rail of the upper deck and, by day, those who stand there. */
  private fun deck(night: Double) {
    g.strokeStyle(t(ink(0xe9e4d6)))
    g.lineWidth = max(0.3, 0.07 * s)
    g.beginPath()
    g.moveTo(x(0.08, 0.0), y(0.08, 0.0, 4.5))
    g.lineTo(x(0.6, 0.0), y(0.6, 0.0, 4.5))
    for (i in 0..9) {
      val e = 0.08 + 0.06 * i
      g.moveTo(x(e, 0.0), y(e, 0.0, 3.5))
      g.lineTo(x(e, 0.0), y(e, 0.0, 4.5))
    }
    g.stroke()
    if (night > 0) return
    for (i in 0 until 9) {
      val px = x(0.11 + 0.055 * i, 0.0)
      val py = y(0.11 + 0.055 * i, 0.0, 3.5)
      g.block(px, py - 0.3 * s, 0.2 * s, 0.75 * s, t(CLOTHES[(i * 3 + n) % 8]))
      g.disc(px, py - 1.22 * s, 0.17 * s, t(SKIN))
    }
  }
}

/** A few birds high up, gulls by the sea and swallows elsewhere: each goes its own way, and beats its wings now and then. [top]: the height of the horizon. */
internal fun drawBirds(g: Pen, w: Double, seconds: Double, h: AerialHour, sea: Boolean, top: Double) {
  if (h.night > 0.5 || h.wet) return
  g.strokeStyle(if (sea) mix(WHITE, h.haze, 0.12) else mix(h.dark, h.haze, 0.25))
  g.roundCaps()
  g.roundJoins()
  g.globalAlpha = 0.9
  for (i in 0 until 9) {
    val pack = i % 3
    val u = (seconds * (0.0065 + 0.002 * pack) + 0.37 * pack + 0.017 * (i - pack)) % 1.3 - 0.15
    val way = if (pack == 1) -1 else 1
    val x = (if (way > 0) u else 1 - u) * w
    val y = top * (0.4 + 0.17 * pack) + 9 * sin(seconds * 0.24 + i * 1.7) + (i - pack) * 2.6
    val s = (if (sea) 4.4 else 3.0) * (0.75 + 0.5 * chance(i, 81))
    val up = s * (0.22 + 0.42 * sin(seconds * (if (sea) 4.4 else 8.0) + i * 2) * if (sin(seconds * 0.5 + i) > -0.1) 1.0 else 0.12)
    g.lineWidth = s * 0.17
    g.beginPath()
    g.moveTo(x - s, y - up)
    g.quadraticCurveTo(x - s * 0.45, y - up * 0.9 - s * 0.2, x, y)
    g.quadraticCurveTo(x + s * 0.45, y - up * 0.9 - s * 0.2, x + s, y - up)
    g.stroke()
    g.lineWidth = s * 0.24
    g.beginPath()
    g.moveTo(x - way * s * 0.22, y + s * 0.03)
    g.lineTo(x + way * s * 0.26, y)
    g.stroke()
  }
  g.globalAlpha = 1.0
  g.roundCaps(false)
  g.roundJoins(false)
}
