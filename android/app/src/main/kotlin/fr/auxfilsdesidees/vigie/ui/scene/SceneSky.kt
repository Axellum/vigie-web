package fr.auxfilsdesidees.vigie.ui.scene

import android.graphics.PorterDuff
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The sky of a scene and what falls from it (the site's `sky.ts`): the sun and the moon where they really stand, the stars, the
 * clouds of the hour, the rain, the snow and a storm. Heights and widths in the points of the scene (400 high).
 */

/** The motion of a scene comes round again after this time (s). */
private const val LOOP_S = 8.0

/** Where a scene is seen from, and how the sky lies in it. */
internal class View(
  val lat: Double,
  val lon: Double,
  /** Where the middle of the drawing looks (degrees from the north), and the points of a degree. */
  val azimuth: Double,
  val pxPerDeg: Double,
  /** The height the sky ends at, behind what stands there. */
  val horizon: Double,
  /** How far down the clouds are painted: what stands there hides where they stop. */
  val cloudFoot: Double = horizon + CLOUD_FOOT,
  /** The height in the drawing an altitude is seen at, where snow turns to rain; a beach has none. */
  val altitude: (Double) -> Double = { HEIGHT / 2 },
  /** The height in the drawing of the sun or the moon, from its degrees above the horizon. */
  val up: (Double) -> Double,
)

internal class Frame(
  val g: Pen,
  /** The width of the scene, in points. */
  val w: Double,
  /** The time of the motion, seconds. */
  val seconds: Double,
  val moment: Moment,
  val sky: SkyColours,
  val view: View,
  val seed: Int,
  val room: Room = Room.NONE,
) {
  /** The top of the sky: over 0 where the picture has more of it than the drawing. */
  val top get() = room.top

  /** The wind, 0 calm to 1 strong. */
  val gust = smooth(3.0, 45.0, moment.weather.windKmh)

  fun wave(turns: Int, phase: Double = 0.0): Double = sin(TAU * (turns * seconds / LOOP_S + phase))

  fun ramp(turns: Int, phase: Double = 0.0): Double {
    val u = turns * seconds / LOOP_S + phase
    return u - floor(u)
  }

  fun xOf(azimuth: Double): Double = w / 2 + turnFrom(view.azimuth, azimuth) * view.pxPerDeg
}

/** How much of the moon is lit, 0 to 1. */
internal fun moonlight(m: Moment): Double = (1 - cos(TAU * m.moon.phase)) / 2

/** How much the moon shows: the sun fades before it lights up. */
internal fun moonShown(m: Moment): Double = if (m.moon.height > -1) clamp((m.light.night - 0.5) * 3) else 0.0

internal fun drawSky(f: Frame) {
  val g = f.g
  val w = f.w
  val sky = f.sky
  val moment = f.moment
  val horizon = f.view.horizon
  val night = moment.light.night
  val grey = moment.light.grey
  val clear = 1 - grey * 0.92
  val top = f.top
  fun everywhere() = g.fillRect(0.0, top, w, HEIGHT - top)
  g.fillStyle(fall(f.top, horizon + 20, Stop(0.0, sky.top), Stop(0.55, sky.middle), Stop(1.0, sky.horizon)))
  everywhere()

  val sunX = f.xOf(moment.sun.azimuth)
  val sunY = f.view.up(moment.sun.height)
  val moonX = f.xOf(moment.moon.azimuth)
  val moonY = f.view.up(moment.moon.height)
  val moonShare = moonShown(moment)
  fun light(x: Double, y: Double, a: Double) {
    if (a <= 0.01) return
    g.fillStyle(
      halo(x, y, 330.0, Stop(0.0, alpha(sky.glow, 0.85 * a)), Stop(0.16, alpha(sky.glow, 0.5 * a)), Stop(0.45, alpha(sky.glow, 0.16 * a)), Stop(1.0, alpha(sky.glow, 0.0)))
    )
    everywhere()
  }
  g.composite = PorterDuff.Mode.SCREEN
  light(sunX, sunY, clear * clamp(1 - night * 1.9))
  light(moonX, moonY, clear * moonShare * moonlight(moment))
  if (grey > 0.2) {
    // At night a covered sky glows less than in the day.
    g.fillStyle(halo(w * 0.62, horizon, 420.0, Stop(0.0, alpha(sky.glow, 0.42 * grey * (1 - 0.55 * night))), Stop(1.0, alpha(sky.glow, 0.0))))
    everywhere()
  }
  g.composite = null

  if (night > 0.3) {
    val next = Seeded(5)
    var i = 0
    while (i < w * 0.24 * (1 - top / horizon)) {
      val y = top + next().pow(1.4) * (horizon * 0.95 - top)
      val x = next() * w
      val r = 0.35 + next().pow(3) * 1.1
      g.disc(x, y, r, alpha(WHITE, (0.25 + 0.7 * next()) * night * (1 - grey) * (1 - (y - top) / (horizon - top) / 1.15)))
      i++
    }
  }
  if (clear > 0.1 && night < 0.6) g.disc(sunX, sunY, 17.0, alpha(sky.sun, clear * clamp((0.6 - night) * 4)))
  if (clear > 0.1 && moonShare > 0) {
    g.save()
    g.translate(moonX, moonY)
    g.globalAlpha = clear * moonShare
    g.fillStyle(sky.sun)
    moonShape(g, moment.moon.phase * 360, 15.0)
    g.restore()
  }
}

/** The lit part of the Moon's disc in a circle of radius [r] around 0,0, as seen from the northern hemisphere (the site's `moonPath`). */
private fun moonShape(g: Pen, elongation: Double, r: Double) {
  val e = ((elongation % 360) + 360) % 360
  val k = cos(e * PI / 180)
  val waxing = e < 180
  g.beginPath()
  // Down the lit side, then back up along the edge of the shade.
  g.arc(0.0, 0.0, r, r, -90.0, if (waxing) 180.0 else -180.0)
  g.arc(0.0, 0.0, abs(k) * r, r, 90.0, if (if (waxing) k > 0 else k < 0) -180.0 else 180.0)
  g.closePath()
  g.fill()
}

internal const val CLOUD_LAYERS = 2

/** The clouds are painted down to this far under the horizon (points). */
internal const val CLOUD_FOOT = 60.0

/** One of the two layers of clouds, which drift one against the other. */
internal fun drawClouds(f: Frame, layer: Int) {
  val g = f.g
  val horizon = f.view.horizon
  val heavy = f.moment.light.grey > 0.4
  // The covered sky of a night is dark: only a few clouds catch its light.
  val colour = if (heavy) mix(f.sky.cloud, f.sky.top, 0.62 * f.moment.light.night) else f.sky.cloud
  val next = Seeded(31 + layer * 7 + f.seed)
  repeat(((3 + f.moment.weather.cloud * 5) * (1 - f.top / 260)).roundToInt()) {
    val x = next() * f.w
    val y = if (heavy) f.top - 10 + next() * (105 - f.top) else f.top + 40 + next() * (horizon - 110 - f.top)
    val length = (if (heavy) 200 else 90) + next() * 150
    val thick = (if (heavy) 34 else 7) + next() * (if (heavy) 30 else 9)
    repeat(if (heavy) 26 else 15) {
      val u = next() * 2 - 1
      val r = thick * (0.6 + next() * 0.9) * (1 - 0.5 * u * u)
      g.save()
      g.translate(x + u * length / 2, y + (next() - 0.5) * thick * 0.7)
      g.scale(if (heavy) 1.8 else 3.4, 1.0)
      g.fillStyle(halo(0.0, 0.0, r, Stop(0.0, alpha(colour, if (heavy) 0.23 else 0.17)), Stop(1.0, alpha(colour, 0.0))))
      g.fillRect(-r, -r, 2 * r, 2 * r)
      g.restore()
    }
  }
}

internal fun cloudDrift(f: Frame, layer: Int): Double = 9 * f.wave(1, layer * 0.33) * (if (layer > 0) 1 else -1)

/** The few stars that twinkle, and the lightning of a storm: over the sky, under the clouds and behind the mountains. */
internal fun drawSparks(f: Frame) {
  val g = f.g
  val w = f.w
  val horizon = f.view.horizon
  val night = f.moment.light.night
  val grey = f.moment.light.grey
  if (night > 0.3 && grey < 1)
    for (i in 0 until 9)
      g.disc(chance(i, 1) * w, f.top + chance(i, 2) * (horizon * 0.6 - f.top), 1.1, alpha(WHITE, (0.5 + 0.5 * f.wave(1 + i % 3, chance(i, 3))) * 0.8 * night * (1 - grey)))
  if (!f.moment.weather.storm) return
  val u = f.ramp(1)
  val flash = maxOf(0.0, 1 - abs(u - 0.3) * 40, 0.8 - abs(u - 0.345) * 30)
  if (flash <= 0) return
  g.fillStyle(alpha(ink(0xe8e4ff), flash * 0.22))
  g.fillRect(0.0, f.top, w, horizon + 30 - f.top)
  val next = Seeded(8)
  var x = w * 0.3
  var y = 70 + f.top * 0.4
  g.save()
  g.roundJoins()
  g.beginPath()
  g.moveTo(x, y)
  while (y < horizon - 2) {
    y += 9 + next() * 15
    x += (next() - 0.46) * 22
    g.lineTo(x, y)
  }
  // Its glow, as wider and wider traces: the phone does not blur a line before Android 9.
  for (wide in GLOWS) {
    g.lineWidth = wide
    g.strokeStyle(alpha(ink(0xcfc8ff), flash * 0.09))
    g.stroke()
  }
  g.lineWidth = 1.8
  g.strokeStyle(alpha(WHITE, flash))
  g.stroke()
  g.restore()
}

private val GLOWS = doubleArrayOf(20.0, 14.0, 9.0, 5.0)

/** How much of the sky the fog of a mountain veils. */
internal const val FOG_TOP = 0.55

/**
 * The fog: over the mountain and its sky, whose ridge then fades away, or on the village alone ([only] what is painted already),
 * thinner there: what stands far goes first.
 */
internal fun drawFog(g: Pen, w: Double, colour: Int, strength: Double, only: Boolean = false) {
  g.save()
  g.fillStyle(
    fall(60.0, HEIGHT, Stop(0.0, alpha(colour, FOG_TOP * strength)), Stop(0.35, alpha(colour, 0.8 * strength)), Stop(0.72, alpha(colour, 0.94 * strength)), Stop(1.0, alpha(colour, 0.6 * strength)))
  )
  if (only) g.composite = PorterDuff.Mode.SRC_ATOP
  g.fillRect(0.0, 0.0, w, HEIGHT)
  g.restore()
}

/** Half the height, in points, over which the snow of the summits turns to the rain of the village. */
internal const val TURN = 34.0

/** How the drops and the flakes slant. */
private fun leanOf(f: Frame) = 0.08 + f.gust * 0.55

/** A colour that goes from an opacity [above] a height to another [below] it, little by little. */
private fun turning(colour: Int, y: Double, above: Double, below: Double) = fall(y - TURN, y + TURN, Stop(0.0, alpha(colour, above)), Stop(1.0, alpha(colour, below)))

/**
 * The rain and the snow, in front of everything: three depths of them. Where it snows on the summits and not in the village, the
 * same flakes and the same drops, the ones going as the others come.
 */
internal fun drawFalling(f: Frame) {
  val g = f.g
  val rain = f.moment.weather.rain
  val snow = f.moment.weather.snow
  val above = f.moment.weather.snowAbove
  val turn = above?.let { f.view.altitude(it.fromM) } ?: 0.0
  val lean = leanOf(f)
  val wide = f.w / 640 * (1 - f.top / HEIGHT)
  val fallsTo = 460 + f.room.foot
  if (rain > 0.02) {
    val drops = clamp(rain / 8) * 170 + 40 * clamp(rain / 0.25)
    val colour = mix(f.sky.horizon, WHITE, 0.5)
    for (k in 0..2) {
      val length = RAIN_LENGTH[k]
      if (above == null) g.strokeStyle(alpha(colour, RAIN_ALPHA[k])) else g.strokeStyle(turning(colour, turn, RAIN_ALPHA[k] * (1 - above.share), RAIN_ALPHA[k]))
      g.lineWidth = RAIN_WIDTH[k]
      val count = (drops * RAIN_SHARE[k] * wide).roundToInt()
      val ends = FloatArray(count * 4)
      for (i in 0 until count) {
        val y = f.ramp(6 + 2 * k, chance(i, 40 + k)) * (fallsTo - f.top) - 40 + f.top
        val x = chance(i, 50 + k) * (f.w + 240) - 20 - y * lean
        ends[4 * i] = x.toFloat()
        ends[4 * i + 1] = y.toFloat()
        ends[4 * i + 2] = (x - length * lean).toFloat()
        ends[4 * i + 3] = (y + length).toFloat()
      }
      g.lines(ends, ends.size)
    }
  }
  if (snow > 0.02) drawFlakes(f, snow) { g.fillStyle(alpha(WHITE, it)) }
  if (above != null) drawFlakes(f, above.mm) { g.fillStyle(turning(WHITE, turn, it * above.share, 0.0)) }
}

/** The flakes of a snow; [ink] chooses what they are filled with, from the opacity of each depth of them. */
private fun drawFlakes(f: Frame, mm: Double, ink: (Double) -> Unit) {
  val lean = leanOf(f)
  for (k in 0..2) {
    val flakes = (60 * clamp(mm / 0.5) + min(mm, 6.0) * 25) * FLAKE_SHARE[k] * (f.w / 640) * (1 - f.top / HEIGHT)
    ink(FLAKE_ALPHA[k])
    for (i in 0 until flakes.roundToInt()) {
      val u = f.ramp(if (k == 2) 2 else 1, chance(i, 60 + k))
      val y = u * (430 + f.room.foot - f.top) - 15 + f.top
      val x = chance(i, 70 + k) * (f.w + 160) - y * lean * 0.7 + 7 * sin(TAU * (u * 2 + chance(i, 80)))
      f.g.disc(x, y, FLAKE_SIZE[k])
    }
  }
}

private val RAIN_LENGTH = doubleArrayOf(9.0, 15.0, 26.0)
private val RAIN_ALPHA = doubleArrayOf(0.2, 0.3, 0.4)
private val RAIN_WIDTH = doubleArrayOf(0.6, 0.9, 1.4)
private val RAIN_SHARE = doubleArrayOf(1.0, 0.7, 0.3)
private val FLAKE_SIZE = doubleArrayOf(0.9, 1.7, 3.1)
private val FLAKE_ALPHA = doubleArrayOf(0.7, 0.85, 0.5)
private val FLAKE_SHARE = doubleArrayOf(1.0, 0.6, 0.25)
