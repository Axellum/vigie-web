package fr.auxfilsdesidees.vigie.ui.scene

/*
 * What a made-up beach is drawn with (the site's `beachKindStyles.ts` and `landmarks.ts`): its style, and the few shapes of what lies on its
 * sand.
 */

internal class BeachStyle(
  /** Somebody on the sand, at this share of the width. */
  val walker: Double,
  /** The gravel or the stones of its foreground. */
  val ground: Int? = null,
  val onSand: OnSand? = null,
  /** Built or fallen on the shore, under the sand of the foreground: a sea front, rocks in the water. */
  val ashore: ((Pen, SandSpot, LandHour) -> Unit)? = null,
  /** What the wind moves right before the eye, by its gusts and the motion of the scene ([Frame.gust], [Frame.wave]). */
  val near: ((Pen, SandSpot, Double, (Int, Double) -> Double) -> Unit)? = null,
)

/** A closed shape of steps: a point (two numbers), or one reached by a handle (four) or by two (six). */
internal fun Pen.outline(vararg steps: DoubleArray) {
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

/** A rock: its colour, and that of its side to the light. */
internal class Rock(val colour: Int, val bright: Int)

internal fun Pen.boulder(x: Double, y: Double, a: Double, b: Double, rock: Rock, turn: Double = 0.0) {
  save()
  translate(x, y)
  rotate(turn)
  fillStyle(halo(-a * 0.25, -b * 0.55, a * 1.25, Stop(0.0, rock.bright), Stop(0.55, rock.colour), Stop(1.0, mix(rock.colour, ink(0x3a3038), 0.3))))
  ellipse(0.0, 0.0, a, b)
  restore()
}

/** A closed shape of one colour through its points, two numbers each. */
internal fun Pen.shape(colour: Int, vararg points: Double) {
  fillStyle(colour)
  polygon(*points)
}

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

/** The months of a beach with tents and parasols. */
private fun season(month: Int) = month in 5..9

internal class Parasol(val share: Double, val y: Double, val colour: Int)

/** Parasols, open in the season when neither the weather nor the night sends everybody home. */
internal fun parasolsAt(places: List<Parasol>) =
  OnSand(folded = { h -> !season(h.month) || h.weather.rain > 0 || h.weather.snow > 0 || h.weather.windKmh > 45 || h.light.night > 0.5 }) { g, spot, _ ->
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
