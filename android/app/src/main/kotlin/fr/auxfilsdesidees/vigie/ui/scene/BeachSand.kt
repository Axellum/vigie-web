package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * What stands on the sand of a beach, under the eye, and what moves in front of it (the second half of the site's `landmarks.ts`).
 */

/** What a thing on the sand needs to be drawn. */
internal class SandSpot(
  val coast: Coast,
  val look: Look,
  val tones: Tones,
  /** Points in a metre for what stands at a height of the drawing. */
  val perM: (Double) -> Double,
  /** A colour of its own (`0xrrggbb`) in the light of the moment, then how much of it shows. */
  val tint: (Int, Double) -> Int,
  /** 1 in full day. */
  val day: Double,
)

/** [folded]: taken in when the season, the weather or the night sends everybody home. [draw] has the hour for what folds in part only. */
internal class OnSand(val folded: (LandHour) -> Boolean = { false }, val draw: (Pen, SandSpot, LandHour) -> Unit)

/** [hidden]: by the weather, or by how much it is night. The last of [draw] is the motion of the scene ([Frame.wave]). */
internal class Moving(val hidden: (SceneWeather, Double) -> Boolean, val draw: (Pen, SandSpot, (Int, Double) -> Double) -> Unit)

private fun wet(w: SceneWeather) = w.rain > 0 || w.snow > 0

/** The months of a beach with tents and parasols. */
internal fun season(month: Int) = month in 5..9

/** Étretat: its pebbles, and a caïque drawn up on them. */
internal val CAIQUE = OnSand { g, spot, _ ->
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

private val TENT_COLOURS = intArrayOf(0x2f6fb0, 0xc8473f, 0x3f8f6a, 0xe0a23a, 0x2f6fb0, 0xc8473f, 0xe0a23a, 0x3f8f6a)

/** Biarritz: the striped tents of the Grande Plage. */
internal val TENTS =
  OnSand(folded = { h -> !season(h.month) || wet(h.weather) || h.weather.windKmh > 60 || h.light.night > 0.9 }) { g, spot, _ ->
    val look = spot.look
    TENT_COLOURS.forEachIndexed { i, colour ->
      val u = i / 7.0
      val x = lerp(look.w * 0.985, look.w * 0.62, u)
      val y = lerp(372.0, 304.0, u.pow(0.8))
      val size = spot.perM(y) * 0.92
      val stripes = intArrayOf(spot.tint(0xfbf5e8, 0.9), spot.tint(colour, 0.78))
      if (y < look.shore(x) + 5) return@forEachIndexed
      g.save()
      g.translate(x, y)
      g.scale(size, size)
      g.fillStyle(alpha(spot.tones.near, 0.25))
      g.ellipse(0.15, 0.02, 1.35, 0.17)
      for (k in 0 until 6) {
        val x0 = -0.95 + k * 1.9 / 6
        val x1 = x0 + 1.9 / 6 + 0.01
        g.fillStyle(stripes[1 - k % 2])
        g.polygon(x0, 0.0, x0 * 0.92, -1.45, x1 * 0.92, -1.45, x1, 0.0)
        g.polygon(x0 * 1.05, -1.42, 0.0, -2.35, x1 * 1.05, -1.42)
      }
      g.fillStyle(alpha(spot.tones.near, 0.42))
      g.polygon(-0.3, 0.0, 0.0, -1.3, 0.3, 0.0)
      g.restore()
    }
  }

internal class Parasol(val share: Double, val y: Double, val colour: Int)

private val PARASOL_PLACES =
  listOf(Parasol(0.07, 330.0, 0xd9574a), Parasol(0.2, 316.0, 0xf0b542), Parasol(0.15, 356.0, 0x3b86b8), Parasol(0.33, 340.0, 0xf6efe2), Parasol(0.27, 372.0, 0xd9574a))

/** Parasols, open in the season when neither the weather nor the night sends everybody home. */
internal fun parasolsAt(places: List<Parasol>) =
  OnSand(folded = { h -> !season(h.month) || wet(h.weather) || h.weather.windKmh > 45 || h.light.night > 0.5 }) { g, spot, _ ->
    for (o in places) {
      val x = spot.look.w * o.share
      val size = spot.perM(o.y)
      if (o.y < spot.look.shore(x) + 4) continue
      g.save()
      g.translate(x, o.y)
      g.scale(size, size)
      g.fillStyle(alpha(spot.tones.near, 0.2))
      g.ellipse(0.5, 0.0, 1.15, 0.16)
      g.strokeStyle(spot.tint(0xffffff, 0.7))
      g.lineWidth = 0.07
      g.beginPath()
      g.moveTo(0.0, 0.0)
      g.lineTo(0.14, -2.1)
      g.stroke()
      g.rotate(0.07)
      g.fillStyle(spot.tint(o.colour, 0.8))
      g.outline(to(-1.15, -1.6), to(0.0, -3.05, 1.15, -1.6), to(0.0, -1.85, -1.15, -1.6))
      g.restore()
    }
  }

/** Les Sables-d'Olonne: its parasols. */
internal val PARASOLS = parasolsAt(PARASOL_PLACES)

/** Le Pilat: people on the crest of the dune, at their size. */
internal val CREST =
  OnSand(folded = { h -> wet(h.weather) || h.weather.fog || h.light.night > 0.5 }) { g, spot, _ ->
    val c = spot.coast
    val look = spot.look
    // The highest line of the land in front, with how far it is.
    val top = HashMap<Int, Pair<Double, Double>>()
    for (band in c.bands) {
      if (band.fromM > 1000) continue
      for (o in band.outlines)
        o.top.forEachIndexed { i, v ->
          val known = top[o.first + i]
          if (known == null || v > known.first) top[o.first + i] = v to o.metres[min(o.metres.size - 1, i shr 4)]
        }
    }
    val next = Seeded(9)
    repeat(15) {
      val x = look.w * (0.03 + 0.33 * next())
      val (high, metres) = top[((look.azimuthAt(x) - c.first) / c.step).roundToInt()] ?: return@repeat
      val y = HORIZON - high / c.unit * PX_PER_DEG * c.stretchNear
      val size = clamp(435 / metres * c.stretchNear * 1.8, 2.0, 5.5)
      g.fillStyle(spot.tones.near)
      g.fillRect(x - size * 0.13, y - size + 0.6, size * 0.26, size)
      g.disc(x, y - size, size * 0.17, spot.tones.near)
    }
  }

/** Saint-Guirec: the pink granite close to. */
internal val GRANITE = OnSand { g, spot, _ ->
  val rock = Rock(spot.tint(0xd99a83, 0.8), spot.tint(0xf6cdb6, 0.85))
  val w = spot.look.w
  g.boulder(w * 0.99, 372.0, 74.0, 46.0, rock, 0.1)
  g.boulder(w * 0.86, 394.0, 60.0, 32.0, rock, -0.12)
  g.boulder(w * 0.95, 336.0, 40.0, 27.0, rock, 0.25)
  g.boulder(w * 0.75, 402.0, 34.0, 15.0, rock)
}

/** Palombaggia: an umbrella pine, and red rocks at its foot. */
internal val UMBRELLA_PINE = OnSand { g, spot, _ ->
  val w = spot.look.w
  val dark = mix(spot.tint(0x234f3c, 0.7), spot.tones.near, 0.35)
  val rock = Rock(spot.tint(0xcb7450, 0.82), spot.tint(0xf2a983, 0.88))
  drawPine(g, w, 410.0, 318.0, dark, mix(dark, ink(0x5f9a5a), 0.35 * spot.day), -0.17)
  g.boulder(w, 384.0, 60.0, 40.0, rock, 0.1)
  g.boulder(w * 0.88, 400.0, 46.0, 24.0, rock, -0.1)
}

/** Where the branches of a pine end, from the middle of its crown, in shares of its height. */
private val BRANCHES = listOf(to(-0.36, 0.02), to(-0.17, -0.02), to(0.02, -0.05), to(0.2, -0.02), to(0.36, 0.03))

/** A sheet of its crown: from its middle, its half width and its half height, in shares of its height; how much of the light it takes. */
private class Sheet(val a: Double, val b: Double, val wide: Double, val thick: Double, val bright: Double)

private val SHEETS =
  listOf(
    Sheet(0.0, 0.0, 0.46, 0.08, 0.0),
    Sheet(-0.27, 0.035, 0.25, 0.055, 0.0),
    Sheet(0.27, 0.04, 0.27, 0.055, 0.0),
    Sheet(0.03, -0.03, 0.36, 0.07, 0.45),
    Sheet(-0.06, -0.055, 0.24, 0.05, 1.0),
  )

/** Its trunk leans, its crown lies in sheets. */
private fun drawPine(g: Pen, x: Double, y: Double, h: Double, colour: Int, bright: Int, lean: Double) {
  val crownX = x + lean * h
  val crownY = y - h
  val forkX = crownX - lean * h * 0.1
  val forkY = crownY + h * 0.27
  val next = Seeded(3)
  fun branch(x0: Double, y0: Double, cx: Double, cy: Double, x1: Double, y1: Double, thick: Double, thin: Double) {
    val middle = (thick + thin) / 2
    g.fillStyle(colour)
    g.outline(to(x0 - thick, y0), to(cx - middle, cy, x1 - thin, y1), to(x1 + thin, y1), to(cx + middle, cy, x0 + thick, y0))
  }
  branch(x, y, x + lean * h * 0.2, y - h * 0.45, forkX, forkY, h * 0.03, h * 0.017)
  for ((a, b) in BRANCHES) branch(forkX, forkY + 3, forkX + a * h * 0.35, forkY - h * 0.14, crownX + a * h, crownY + b * h, h * 0.012, h * 0.004)
  for (o in SHEETS) {
    val cx = crownX + o.a * h
    val cy = crownY + o.b * h
    g.fillStyle(if (o.bright == 0.0) colour else mix(colour, bright, o.bright))
    repeat(110) {
      val u = next() * 2 - 1
      val r = sqrt(1 - u * u)
      g.ellipse(cx + u * o.wide * h, cy - r * o.thick * (0.55 + 0.5 * next()) * h, h * (0.022 + 0.03 * next()), h * (0.012 + 0.014 * next()))
    }
    g.beginPath()
    g.arc(cx, cy, o.wide * h, o.thick * h * 0.95, 180.0, 180.0)
    g.arc(cx, cy, o.wide * h, o.thick * h * 0.2, 0.0, 180.0)
    g.fill()
  }
}

// ------------------------------------------------------------------------------------------------------ what moves in front

private fun ashore(w: SceneWeather, night: Double) = wet(w) || w.fog || night > 0.5 || w.windKmh > 35

/** Le Pilat: paragliders over the dune. */
internal val PARAGLIDERS =
  Moving(::ashore) { g, spot, wave ->
    fun glider(share: Double, high: Double, size: Double, colour: Int, phase: Double) {
      val r = 21 * size
      val near = spot.tones.near
      g.save()
      g.translate(spot.look.w * share + 15 * wave(1, phase), high + 6 * wave(1, phase + 0.2))
      g.rotate(0.12 * wave(1, phase + 0.25))
      g.strokeStyle(alpha(near, 0.5))
      g.lineWidth = 0.5
      g.beginPath()
      for (k in -2..2) {
        val a = k * 0.45
        g.moveTo(a * r, -sqrt(1 - a * a * 0.8) * r * 0.42)
        g.lineTo(0.0, r * 1.05)
      }
      g.stroke()
      g.fillStyle(spot.tint(colour, 0.85))
      g.outline(to(-r, -r * 0.05), to(0.0, -r * 0.98, r, -r * 0.05), to(0.0, -r * 0.6, -r, -r * 0.05))
      g.fillStyle(near)
      g.fillRect(-1.1 * size, r, 2.2 * size, 5 * size)
      g.disc(0.0, r * 0.98, 1.3 * size, near)
      g.restore()
    }
    glider(0.68, 74.0, 1.0, 0xe8623f, 0.0)
    glider(0.86, 118.0, 0.62, 0xf2b630, 0.4)
  }

/** En-Vau: two kayaks on the water of the calanque. */
internal val KAYAKS =
  Moving(::ashore) { g, spot, wave ->
    fun kayak(share: Double, down: Double, colour: Int, phase: Double) {
      val y = down + 1.6 * wave(1, phase + 0.3)
      // Points in a metre of it. Written in, not a scale of the canvas: before Android 9 a small shape made larger in a frame is a blur.
      val m = spot.perM(y) * 1.1
      val paddle = 0.5 * wave(4, phase)
      val near = spot.tones.near
      g.save()
      g.translate(spot.look.w * share + 9 * wave(1, phase), y)
      g.fillStyle(spot.tint(colour, 0.85))
      g.outline(
        to(-2.3 * m, -0.32 * m),
        to(0.0, 0.1 * m, 2.3 * m, -0.32 * m),
        to(1.6 * m, 0.12 * m, 0.0, 0.14 * m),
        to(-1.6 * m, 0.12 * m, -2.3 * m, -0.32 * m),
      )
      g.fillStyle(near)
      g.fillRect(-0.2 * m, -0.95 * m, 0.42 * m, 0.85 * m)
      g.disc(0.02 * m, -1.15 * m, 0.2 * m, near)
      g.strokeStyle(near)
      g.lineWidth = 0.07 * m
      g.beginPath()
      g.moveTo(-1.05 * m, (-0.62 - paddle) * m)
      g.lineTo(1.1 * m, (-0.62 + paddle) * m)
      g.stroke()
      g.restore()
    }
    kayak(0.46, 300.0, 0xe8623f, 0.0)
    kayak(0.6, 281.0, 0xf2b630, 0.35)
  }
