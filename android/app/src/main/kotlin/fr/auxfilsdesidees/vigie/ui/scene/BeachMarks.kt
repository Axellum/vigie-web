package fr.auxfilsdesidees.vigie.ui.scene

import android.graphics.PorterDuff
import android.graphics.Shader
import kotlin.math.pow

/*
 * How each beach is drawn (the site's `beachStyles.ts` and `landmarks.ts`): its own sand and rock, a few landmarks drawn by hand,
 * each at its real place and near its real size, and what stands on the sand. Those of the site's other beaches, their dune grass
 * and what moves in front of them, come with those beaches.
 */

internal class BeachStyle(
  /** Truer than the mean colours of its file. */
  val sand: Int? = null,
  val rock: Int? = null,
  val water: Int? = null,
  /** The gravel or the stones of its foreground. */
  val ground: Int? = null,
  val landmarks: List<Landmark> = emptyList(),
  /** Where somebody stands on the sand, a share of the width. */
  val walkerAt: Double? = null,
  val onSand: ((Pen, SandSpot) -> Unit)? = null,
)

/** What a thing on the sand needs to be drawn. */
internal class SandSpot(
  val look: Look,
  val tones: Tones,
  /** Points in a metre for what stands at a height of the drawing. */
  val perM: (Double) -> Double,
  /** A colour of its own (`0xrrggbb`) in the light of the moment, then how much of it shows. */
  val tint: (Int, Double) -> Int,
)

/** A closed shape of steps: a point (two numbers), or one reached by a handle (four) or by two (six). */
private fun Pen.outline(vararg steps: DoubleArray) {
  beginPath()
  for (s in steps)
    when (s.size) {
      2 -> lineTo(s[0], s[1])
      4 -> quadraticCurveTo(s[0], s[1], s[2], s[3])
      else -> bezierCurveTo(s[0], s[1], s[2], s[3], s[4], s[5])
    }
  closePath()
  fill()
}

private fun to(vararg numbers: Double) = numbers

/** Étretat: the arch of the Porte d'Aval and the Aiguille, moved 3° aside so that it reads. */
private val AVAL =
  Landmark(east = -640.0, north = -180.0) { g, spot ->
    val tint = spot.tint
    val y = spot.y
    val rock = tint(0xf6efe0, 0.85)
    val shade = tint(0xb9ae9b, 0.8)
    val foot = y(-1.0) + 1.2
    val x = spot.x + 2
    // The relief has a plain cape there: it is taken away under the arch.
    g.save()
    g.composite = PorterDuff.Mode.DST_OUT
    g.fillStyle(ink(0))
    g.fillRect(x - 14, y(90.0), 60.0, foot - y(90.0) + 3)
    g.restore()
    fun lit(from: Double, to: Double): Shader = across(from, to, listOf(Stop(0.0, rock), Stop(0.55, rock), Stop(1.0, shade)))
    g.fillStyle(lit(x - 34, x + 24))
    g.outline(
      to(x - 34, y(67.0)),
      to(x - 14, y(66.0)),
      to(x - 4, y(64.0), x + 3, y(56.0)),
      to(x + 14, y(48.0), x + 18, y(33.0)),
      to(x + 21, y(18.0), x + 23, foot),
      to(x + 13, foot),
      to(x + 13, y(20.0), x + 7, y(31.0)),
      to(x + 1, y(39.0), x - 5, y(29.0)),
      to(x - 9, y(20.0), x - 10, foot),
      to(x - 34, foot),
    )
    g.strokeStyle(tint(0x7f9a55, 0.5))
    g.lineWidth = 1.6
    g.beginPath()
    g.moveTo(x - 34, y(67.0))
    g.lineTo(x - 14, y(66.0))
    g.quadraticCurveTo(x - 5, y(64.0), x + 2, y(57.0))
    g.stroke()
    val n = x + 42
    g.fillStyle(lit(n - 8, n + 9))
    g.outline(
      to(n - 8, foot),
      to(n - 7, y(20.0)),
      to(n - 4.5, y(34.0), n - 3.4, y(44.0)),
      to(n - 1.5, y(54.0), n + 0.6, y(54.0)),
      to(n + 2.6, y(48.0), n + 3.4, y(40.0)),
      to(n + 6, y(24.0), n + 7.4, y(12.0)),
      to(n + 9, foot),
    )
    g.strokeStyle(alpha(tint(0x8d8474, 0.7), 0.4))
    g.lineWidth = 0.6
    g.beginPath()
    for (z in doubleArrayOf(14.0, 27.0, 40.0)) {
      g.moveTo(n - 6, y(z))
      g.lineTo(n + 5.5 - z * 0.06, y(z) + 0.4)
      g.moveTo(x - 34, y(z + 3))
      g.lineTo(x - 11, y(z + 2))
    }
    g.stroke()
  }

/** Étretat: its pebbles, and a caïque drawn up on them. */
private fun drawCaique(g: Pen, spot: SandSpot) {
  val look = spot.look
  val tint = spot.tint
  val near = spot.tones.near
  val next = Seeded(12)
  repeat(420) {
    val y = 400 - next().pow(1.8) * 120
    val x = next() * look.w
    if (y < look.shore(x) + 6) return@repeat
    val size = spot.perM(y) * (0.05 + 0.1 * next())
    g.fillStyle(alpha(if (next() < 0.5) tint(0xffffff, 0.9) else near, 0.1 + 0.12 * next()))
    g.ellipse(x, y, size * 1.5, size * 0.8)
  }
  val size = spot.perM(352.0)
  g.save()
  g.translate(look.w * 0.17, 352.0)
  g.scale(size, size)
  g.rotate(-0.05)
  g.fillStyle(tint(0x2f6f9f, 0.75))
  g.outline(to(-3.0, -1.25), to(-1.0, -0.75, 1.6, -0.95), to(3.0, -1.6), to(2.7, -0.4, 1.9, 0.05), to(-2.3, 0.05))
  g.fillStyle(tint(0xf6f0e4, 0.85))
  g.outline(to(-3.0, -1.25), to(-1.0, -0.75, 1.6, -0.95), to(3.0, -1.6), to(2.9, -1.3), to(1.4, -0.68, -1.0, -0.5), to(-2.93, -0.98))
  g.strokeStyle(tint(0x6b4a34, 0.7))
  g.lineWidth = 0.13
  g.beginPath()
  g.moveTo(0.4, -0.8)
  g.lineTo(0.6, -4.4)
  g.moveTo(0.5, -3.9)
  g.lineTo(-1.7, -1.3)
  g.stroke()
  g.fillStyle(alpha(near, 0.28))
  g.ellipse(0.0, 0.12, 2.9, 0.22)
  g.restore()
}

internal val ETRETAT =
  BeachStyle(
    sand = ink(0xc3beb4),
    rock = ink(0xf6efe0),
    ground = ink(0xb7b3ab),
    landmarks = listOf(AVAL),
    walkerAt = 0.46,
    onSand = ::drawCaique,
  )
