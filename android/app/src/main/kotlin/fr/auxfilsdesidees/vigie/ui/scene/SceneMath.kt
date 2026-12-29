package fr.auxfilsdesidees.vigie.ui.scene

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * The drawn scenes of the site (`src/lib/scene/`), redrawn natively. Each file here is the port of the file of the same subject
 * there, function by function, so that both draw the same picture at the same hour: a scene changed on one side is changed on the
 * other, and the tests check this side against figures the site's code gives (`SceneReferenceTest`).
 *
 * The tools (`paint.ts`): numbers, chance that always falls the same way, colours mixed without a dirty grey. Pure.
 */

/** The height of every scene, in points; it is as wide as its frame asks. */
internal const val HEIGHT = 400.0

internal const val TAU = PI * 2

internal fun clamp(x: Double, a: Double = 0.0, b: Double = 1.0): Double = min(b, max(a, x))

internal fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

/** 0 before [a], 1 after [b], and a soft slope between them; [b] may be the smaller one. */
internal fun smooth(a: Double, b: Double, x: Double): Double {
  val t = clamp((x - a) / (b - a))
  return t * t * (3 - 2 * t)
}

/** An angle from another, -180 to 180 degrees. */
internal fun turnFrom(from: Double, to: Double): Double = ((((to - from + 180) % 360) + 360) % 360) - 180

// ------------------------------------------------------------------------------------------------------------------ chance

/** The 32 bits JavaScript keeps of a number (`| 0`): the site's seeds have fractions and pass 2^31. */
private fun int32(x: Double): Int = x.toLong().toInt()

/** The number a state of the series gives, 0 to 1. */
private fun drawn(s: Int): Double {
  var t = (s xor (s ushr 15)) * (1 or s)
  t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
  return ((t xor (t ushr 14)).toLong() and 0xffffffffL) / 4294967296.0
}

private const val STEP = 0x6d2b79f5

/** The same seed gives the same drawing, on every phone, at every visit, and on the site. */
internal class Seeded(seed: Int) {
  private var s = seed

  /** The next number of the series, 0 to 1. */
  operator fun invoke(): Double {
    s += STEP
    return drawn(s)
  }
}

/** The chance number [i] of the series [seed], 0 to 1. */
internal fun chance(i: Double, seed: Double = 0.0): Double = drawn(int32(floor(i) * 7919 + seed * 104729 + 13) + STEP)

internal fun chance(i: Int, seed: Int = 0): Double = chance(i.toDouble(), seed.toDouble())

/** A smooth random line, -1 to 1. */
internal fun noise(x: Double, seed: Int = 0): Double {
  val i = floor(x)
  val f = x - i
  return lerp(chance(i, seed.toDouble()), chance(i + 1, seed.toDouble()), f * f * (3 - 2 * f)) * 2 - 1
}

// ----------------------------------------------------------------------------------------------------------------- colours

/** A plain colour of the site (`0xrrggbb`), as Android writes it. */
internal fun ink(rgb: Int): Int = rgb or (0xff shl 24)

internal fun red(colour: Int): Int = colour shr 16 and 0xff

internal fun green(colour: Int): Int = colour shr 8 and 0xff

internal fun blue(colour: Int): Int = colour and 0xff

private fun linear(channel: Int): Double {
  val c = channel / 255.0
  return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}

private fun encoded(c: Double): Int = (255 * clamp(if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1 / 2.4) - 0.055)).roundToInt()

private fun oklab(colour: Int): DoubleArray {
  val r = linear(red(colour))
  val g = linear(green(colour))
  val b = linear(blue(colour))
  val l = cbrt(0.4122 * r + 0.5363 * g + 0.0514 * b)
  val m = cbrt(0.2119 * r + 0.6807 * g + 0.1074 * b)
  val s = cbrt(0.0883 * r + 0.2817 * g + 0.63 * b)
  return doubleArrayOf(0.2105 * l + 0.7936 * m - 0.0041 * s, 1.978 * l - 2.4286 * m + 0.4506 * s, 0.0259 * l + 0.7828 * m - 0.8087 * s)
}

/** The mixes already worked out: a frame asks a few dozen of them, the same ones from a frame to the next. */
private val mixed = ConcurrentHashMap<Long, Int>()

/** A plain colour between two others, in OKLab, so that a dusk does not go through grey: [a] at 0, [b] at 1. */
internal fun mix(a: Int, b: Int, share: Double): Int {
  val step = (clamp(share) * 64).roundToInt()
  if (step == 0) return a
  if (step == 64) return b
  val key = ((a and 0xffffff).toLong() shl 31) or ((b and 0xffffff).toLong() shl 7) or step.toLong()
  mixed[key]?.let { return it }
  val t = step / 64.0
  val from = oklab(a)
  val to = oklab(b)
  val light = lerp(from[0], to[0], t)
  val p = lerp(from[1], to[1], t)
  val q = lerp(from[2], to[2], t)
  val l = (light + 0.3963 * p + 0.2158 * q).pow(3)
  val m = (light - 0.1056 * p - 0.0639 * q).pow(3)
  val s = (light - 0.0895 * p - 1.2915 * q).pow(3)
  val r = encoded(4.0767 * l - 3.3077 * m + 0.231 * s)
  val g = encoded(-1.2685 * l + 2.6097 * m - 0.3413 * s)
  val v = encoded(-0.0042 * l - 0.7034 * m + 1.7076 * s)
  val out = ink((r shl 16) or (g shl 8) or v)
  if (mixed.size > 5000) mixed.clear()
  mixed[key] = out
  return out
}

/** A colour seen through: [a] from 0 (nothing) to 1. */
internal fun alpha(colour: Int, a: Double): Int = ((clamp(a) * 255).roundToInt() shl 24) or (colour and 0xffffff)

internal val WHITE = ink(0xffffff)
