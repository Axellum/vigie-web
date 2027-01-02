package fr.auxfilsdesidees.vigie.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * What the advice on the runs reads beside the forecast: the wind Météo-France's avalanche bulletin gives for the massif, and the snow on the ground by the way a
 * slope faces and how steep it is. Both are values of a massif, never measured on a run.
 */

/** A wind of the bulletin at a height. It does not say whether it is a mean or a gust: the page writes « vent » alone. */
data class MassifWind(val elevationM: Int, val kmh: Double)

/** What the bulletin gives for a time ([ts]), every six hours: its winds, the lowest first, the height of 0 °C and where the rain turns to snow (null in dry weather). */
data class MassifHour(val ts: Long, val winds: List<MassifWind>, val freezingM: Int?, val rainSnowM: Int?)

internal object MassifAir {
  /** The wind of the lowest height given counts from this far under it, little by little: further down, the land shelters. */
  private const val FADES_M = 400.0

  private fun around(all: List<MassifHour>, ts: Long): Triple<MassifHour, MassifHour, Double>? {
    for ((a, b) in all.zipWithNext()) if (ts in a.ts..b.ts && b.ts > a.ts) return Triple(a, b, (ts - a.ts).toDouble() / (b.ts - a.ts))
    return null
  }

  private fun at(h: MassifHour, z: Double): Double? {
    val w = h.winds
    if (w.isEmpty()) return null
    val over = w.firstOrNull { it.elevationM >= z } ?: return w.last().kmh
    val under = w.lastOrNull { it.elevationM < z } ?: return over.kmh
    return under.kmh + (over.kmh - under.kmh) * (z - under.elevationM) / (over.elevationM - under.elevationM)
  }

  /** [kmh], the wind forecast at the height [z], or that of the bulletin where it is stronger and says something of this time; whether it is the bulletin's. */
  fun strongest(all: List<MassifHour>, z: Double, ts: Long, kmh: Double): Pair<Double, Boolean> {
    val (a, b, share) = around(all, ts) ?: return kmh to false
    val from = at(a, z) ?: return kmh to false
    val to = at(b, z) ?: return kmh to false
    val said = from + (to - from) * share
    val lowest = min(a.winds.first().elevationM, b.winds.first().elevationM)
    val counts = ((z - (lowest - FADES_M)) / FADES_M).coerceIn(0.0, 1.0)
    return if (said > kmh && counts > 0) kmh + (said - kmh) * counts to true else kmh to false
  }

  /** Where the rain turns to snow, to 100 m; null, the bulletin does not say. */
  fun rainSnow(all: List<MassifHour>, ts: Long): Int? {
    val (a, b, share) = around(all, ts) ?: return null
    val from = a.rainSnowM ?: return b.rainSnowM
    val to = b.rainSnowM ?: return from
    return ((from + (to - from) * share) / 100).roundToInt() * 100
  }
}

/** The depths of the model on slopes at a height (cm), one for each [Facing]: on 20° and on 40°. Null: not known, never 0. */
data class SnowSide(val elevationM: Int, val gentle: List<Double?>, val steep: List<Double?>)

internal object RunGround {
  /** Under it (cm), the snow of a run is thin. */
  const val THIN_CM = 10.0

  /** The snow at a height on a slope that faces [aspect] (degrees; null, flat land): between the flat, the 20° and the 40° of the model. */
  fun depth(flat: List<SnowLevel>, sides: List<SnowSide>, z: Double, aspect: Double?, slope: Double): Double? {
    val level = RunRule.depthAt(flat, z) ?: return null
    if (aspect == null) return level
    val way = ((aspect % 360 + 360) % 360 / 45).roundToInt() % 8
    val gentle = side(sides, z) { it.gentle.getOrNull(way) } ?: return level
    if (slope < 20) return level + (gentle - level) * max(0.0, slope) / 20
    val steep = side(sides, z) { it.steep.getOrNull(way) } ?: return gentle
    return gentle + (steep - gentle) * min(1.0, (slope - 20) / 20)
  }

  private fun side(sides: List<SnowSide>, z: Double, of: (SnowSide) -> Double?): Double? {
    val all = sides.sortedBy { it.elevationM }
    val over = all.firstOrNull { it.elevationM >= z } ?: return all.lastOrNull()?.let(of)
    val under = all.lastOrNull { it.elevationM < z } ?: return of(over)
    val low = of(under) ?: return null
    val high = of(over) ?: return null
    return low + (high - low) * (z - under.elevationM) / (over.elevationM - under.elevationM)
  }

  /** The snow along a run, at each point of its profile; null, not known. */
  fun cover(run: Run, flat: List<SnowLevel>, sides: List<SnowSide>): RunCover? {
    val p = run.profile
    if (p.size < 2 || flat.isEmpty()) return null
    val aspect = run.parts.takeIf { run.faces != null }?.maxByOrNull { it.topM - it.footM }?.aspect
    val depths =
      p.indices.map { i ->
        val a = p[max(0, i - 1)]
        val b = p[min(p.size - 1, i + 1)]
        val long = b.first - a.first
        depth(flat, sides, p[i].second, aspect, if (long > 0) atan(abs(b.second - a.second) / long) * 180 / PI else 0.0) ?: return null
      }
    var thin = 0.0
    for (i in 0 until p.size - 1) thin += (p[i + 1].first - p[i].first) * ((if (depths[i] < THIN_CM) 0.5 else 0.0) + (if (depths[i + 1] < THIN_CM) 0.5 else 0.0))
    return RunCover(depths, thin / (p.last().first - p.first().first))
  }

  /** The steepest stretch of a run: its slope in degrees, and where it begins in the profile. */
  fun steepest(run: Run): Pair<Double, Int>? =
    run.profile.zipWithNext().mapIndexedNotNull { i, (a, b) -> if (b.first > a.first) atan(abs(b.second - a.second) / (b.first - a.first)) * 180 / PI to i else null }.maxByOrNull { it.first }

  /** How long the cut of a run is: as the run, unless it leaves stretches out or goes over the gaps between them. */
  fun cutLength(run: Run): Int {
    val long = run.profile.last().first - run.profile.first().first
    return if (long in 0.9 * run.lengthM..1.1 * run.lengthM) run.lengthM else long.roundToInt()
  }
}

/** The snow estimated along a run (cm), from its top to its foot, and the share of its length under [RunGround.THIN_CM]. */
internal class RunCover(val depths: List<Double>, val thin: Double)
