package fr.auxfilsdesidees.vigie.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The name of a phase of the Moon. */
enum class MoonPhase {
  New,
  WaxingCrescent,
  FirstQuarter,
  WaxingGibbous,
  Full,
  WaningGibbous,
  LastQuarter,
  WaningCrescent,
}

/**
 * The Moon and the Sun as the tides feel them: [elongation], the Moon's lead over the Sun along the ecliptic (degrees from 0 to
 * 360: 0 new moon, 90 first quarter, 180 full, 270 last), [moonKm], from the centre of the Earth to that of the Moon, and
 * [moonLatitude], how far the Moon stands from the ecliptic (degrees, north of it when positive: 5 at most).
 *
 * The main terms of Jean Meeus's « Astronomical Algorithms » (chapters 25 and 47), worked out on the phone so that the map asks
 * nobody: within a few minutes of the published times of the phases and about 20 km of the published distances (`MoonSunTest`),
 * plenty for a drawing. Not an ephemeris. A port of the site's `src/lib/moonSun.ts`.
 */
data class MoonSun(val elongation: Double, val moonKm: Double, val moonLatitude: Double) {
  companion object {
    /** The mean distance of the Moon, km. */
    const val MOON_MEAN_KM = 384_400.0

    /** The pull of the Sun on the tide, as a share of the Moon's at its mean distance. */
    const val SUN_SHARE = 0.46

    private const val RAD = PI / 180

    private fun turn(deg: Double) = ((deg % 360) + 360) % 360

    /**
     * Multiples of the Moon's elongation, the Sun's anomaly, the Moon's anomaly and its distance from the node; then the sine terms of
     * its longitude (1e-6 degree) and the cosine terms of its distance (1e-3 km).
     */
    private val TERMS =
      arrayOf(
        intArrayOf(0, 0, 1, 0, 6288774, -20905355),
        intArrayOf(2, 0, -1, 0, 1274027, -3699111),
        intArrayOf(2, 0, 0, 0, 658314, -2955968),
        intArrayOf(0, 0, 2, 0, 213618, -569925),
        intArrayOf(0, 1, 0, 0, -185116, 48888),
        intArrayOf(0, 0, 0, 2, -114332, -3149),
        intArrayOf(2, 0, -2, 0, 58793, 246158),
        intArrayOf(2, -1, -1, 0, 57066, -152138),
        intArrayOf(2, 0, 1, 0, 53322, -170733),
        intArrayOf(2, -1, 0, 0, 45758, -204586),
        intArrayOf(0, 1, -1, 0, -40923, -129620),
        intArrayOf(1, 0, 0, 0, -34720, 108743),
        intArrayOf(0, 1, 1, 0, -30383, 104755),
        intArrayOf(2, 0, 0, -2, 15327, 10321),
        intArrayOf(0, 0, 1, 2, -12528, 0),
        intArrayOf(0, 0, 1, -2, 10980, 79661),
        intArrayOf(4, 0, -1, 0, 10675, -34782),
        intArrayOf(0, 0, 3, 0, 10034, -23210),
        intArrayOf(4, 0, -2, 0, 8548, -21636),
        intArrayOf(2, 1, -1, 0, -7888, 24208),
        intArrayOf(2, 1, 0, 0, -6766, 30824),
        intArrayOf(1, 0, -1, 0, -5163, -8379),
        intArrayOf(1, 1, 0, 0, 4987, -16675),
        intArrayOf(2, -1, 1, 0, 4036, -12831),
        intArrayOf(2, 0, 2, 0, 3994, -10445),
        intArrayOf(4, 0, 0, 0, 3861, -11650),
        intArrayOf(2, 0, -3, 0, 3665, 14403),
      )

    /** The same multiples, then the sine terms of its latitude (1e-6 degree). */
    private val LATITUDE =
      arrayOf(
        intArrayOf(0, 0, 0, 1, 5128122),
        intArrayOf(0, 0, 1, 1, 280602),
        intArrayOf(0, 0, 1, -1, 277693),
        intArrayOf(2, 0, 0, -1, 173237),
        intArrayOf(2, 0, -1, 1, 55413),
        intArrayOf(2, 0, -1, -1, 46271),
        intArrayOf(2, 0, 0, 1, 32573),
        intArrayOf(0, 0, 2, 1, 17198),
      )

    /** At an instant ([t], UTC epoch seconds). */
    fun at(t: Long): MoonSun = at(t.toDouble())

    /** The same at a fraction of a second. */
    fun at(t: Double): MoonSun {
      // Julian centuries since 2000, in the uniform time of the ephemerides (69 s ahead of UTC in the 2020s).
      val c = ((t + 69) / 86_400.0 + 2_440_587.5 - 2_451_545) / 36_525
      val lead = 297.8501921 + 445267.1114034 * c
      val sunAnomaly = 357.5291092 + 35999.0502909 * c
      val moonAnomaly = 134.9633964 + 477198.8675055 * c
      val nodeDistance = 93.272095 + 483202.0175233 * c
      var lon = 0.0
      var km = 0.0
      for (term in TERMS) {
        val x = (term[0] * lead + term[1] * sunAnomaly + term[2] * moonAnomaly + term[3] * nodeDistance) * RAD
        lon += term[4] * sin(x)
        km += term[5] * cos(x)
      }
      var latitude = 0.0
      for (term in LATITUDE) latitude += term[4] * sin((term[0] * lead + term[1] * sunAnomaly + term[2] * moonAnomaly + term[3] * nodeDistance) * RAD)
      val moon = 218.3164477 + 481267.88123421 * c + lon / 1e6
      val sun =
        280.46646 +
          36000.76983 * c +
          1.914602 * sin(sunAnomaly * RAD) +
          0.019993 * sin(2 * sunAnomaly * RAD) +
          0.000289 * sin(3 * sunAnomaly * RAD)
      return MoonSun(turn(moon - sun), 385_000.56 + km / 1000, latitude / 1e6)
    }

    /** The name of a phase: the four main ones for about a day around their instant. */
    fun phase(elongation: Double): MoonPhase {
      val e = turn(elongation)
      fun near(at: Double) = min(abs(e - at), 360 - abs(e - at)) <= 7
      return when {
        near(0.0) -> MoonPhase.New
        near(90.0) -> MoonPhase.FirstQuarter
        near(180.0) -> MoonPhase.Full
        near(270.0) -> MoonPhase.LastQuarter
        e < 90 -> MoonPhase.WaxingCrescent
        e < 180 -> MoonPhase.WaxingGibbous
        e < 270 -> MoonPhase.WaningGibbous
        else -> MoonPhase.WaningCrescent
      }
    }

    /**
     * The lit part of the Moon's disc, as seen from the northern hemisphere: whether its right side is lit ([Lit.right]), and the
     * half-width of the ellipse of its other edge as a share of the radius, positive when it bulges to the lit side's opposite
     * (over a half lit), negative when it cuts into it (a crescent).
     */
    fun lit(elongation: Double): Lit {
      val e = turn(elongation)
      return Lit(right = e < 180, bulge = -cos(e * RAD))
    }

    /** How the Moon and the Sun pull together: 1 in line (spring tides), 0 at right angles (neap tides). */
    fun inLine(elongation: Double): Double = abs(cos(elongation * RAD))
  }

  /** The lit part of the Moon's disc ([MoonSun.lit]). */
  data class Lit(val right: Boolean, val bulge: Double)
}
