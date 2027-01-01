package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.scene.sunAt
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * What the weather of an hour makes of a run: to avoid, to choose, or neither, and always why. The sun, the shelter from the wind and the state of the snow are
 * worked out as the site does for its page of the runs (`src/lib/skiPistes.ts`); the limits over them are those of this page.
 * It says nothing of whether the run is open or groomed, nor of the avalanches: the page says so once.
 */

/** From the worst to the best. */
internal enum class RunVerdict {
  Avoid,
  Fair,
  Good,
}

/** Why: [value] is the gusts (km/h) or the feels-like (°C) where there is one. */
internal data class RunReason(val kind: Kind, val value: Int? = null) {
  enum class Kind(val weight: Weight) {
    StrongGusts(Weight.Bad),
    Rain(Weight.Bad),
    InCloud(Weight.Bad),
    Freezing(Weight.Bad),
    NoSnowBelow(Weight.Bad),
    Gusts(Weight.Nuisance),
    HeavySnowfall(Weight.Nuisance),
    CloudAbove(Weight.Nuisance),
    Cold(Weight.Nuisance),
    LittleSnowBelow(Weight.Nuisance),
    HardSnow(Weight.Nuisance),
    SlushySnow(Weight.Nuisance),
    Sunny(Weight.Fine),
    Sheltered(Weight.Fine),
  }

  enum class Weight {
    Bad,
    Nuisance,
    Fine,
  }
}

internal enum class RunSnow {
  Rained,
  Slushy,
  Spring,
  Fresh,
  Hard,
  Groomed,
}

internal enum class RunCloud {
  None,
  Above,
  Inside,
}

/** A run, or a stretch of one, at an hour. Null: the forecast does not say. [sunShare]: how much of it is out of the shade of the land; [sun]: the same, once the clouds have taken theirs. */
internal class RunHourAdvice(
  val verdict: RunVerdict,
  val reasons: List<RunReason>,
  val gustKmh: Double,
  val tempC: Double,
  val feelsC: Double?,
  val sunShare: Double,
  val sun: Double?,
  val snow: RunSnow,
  val cloud: RunCloud?,
  val mm: Double?,
  val snowFootCm: Double?,
  val snowTopCm: Double?,
  val sheltered: Boolean,
) {
  val nuisances: List<RunReason>
    get() = reasons.filter { it.kind.weight != RunReason.Weight.Fine }

  val sunny: Boolean
    get() = reasons.any { it.kind == RunReason.Kind.Sunny }
}

/** The weather of an hour at the two ends of an area: [local], the hour of the day there, [day], its day since 1970. */
internal class RunsHour(val ts: Long, val day: Long, val local: Int, val top: HourWeather, val foot: HourWeather)

/** What the advice of a page is worked out from. [fallen]: the fresh snow forecast at the top on a day (cm), by the day since 1970. */
internal class RunsWeather(val topM: Int, val footM: Int, val hours: List<RunsHour>, val snow: List<SnowLevel>, val fallen: Map<Long, Double> = emptyMap()) {
  /** The fresh snow a day is skied on: its own, or that of the day before. */
  fun freshOn(day: Long): Double? = listOfNotNull(fallen[day], fallen[day - 1]).maxOrNull()
}

/** The runs of an area at an hour. [chosen]: those to choose first, the best first; [avoided]: the longest first. */
internal class RunsAdvice(val all: Map<Run, RunHourAdvice>, val chosen: List<Run>, val avoided: List<Run>) {
  fun standsOut(run: Run): RunVerdict = if (run in chosen) RunVerdict.Good else if (run in avoided) RunVerdict.Avoid else RunVerdict.Fair
}

internal object RunRule {
  /** The hours the lifts run at, by and large: the page advises on those. */
  val SKIED = 9..17

  /** No more than this many runs are put forward, none of them shorter than this (m). */
  private const val MOST = 5
  private const val LONG_ENOUGH_M = 800

  fun of(map: RunsMap, weather: RunsWeather): Map<Long, RunsAdvice> {
    val byPart = HashMap<RunPart, Map<Long, RunHourAdvice>>()
    for (run in map.runs) for (part in run.parts) byPart[part] = weather.hours.groupBy { it.day }.values.flatMap { day(part, it, weather) }.toMap()
    return weather.hours.filter { it.local in SKIED }.associate { hour ->
      val all = LinkedHashMap<Run, RunHourAdvice>()
      // A run is worth its worst long stretch.
      for (run in map.runs) run.parts.mapNotNull { byPart.getValue(it)[hour.ts] }.takeIf { it.size == run.parts.size }?.minByOrNull { it.verdict }?.let { all[run] = it }
      val good = all.entries.filter { it.value.verdict == RunVerdict.Good && it.key.lengthM >= LONG_ENOUGH_M }.sortedWith(compareByDescending<Map.Entry<Run, RunHourAdvice>> { points(it.value) }.thenByDescending { it.key.lengthM })
      hour.ts to RunsAdvice(all, good.take(MOST).map { it.key }, all.entries.filter { it.value.verdict == RunVerdict.Avoid }.map { it.key }.sortedByDescending { it.lengthM })
    }
  }

  private fun points(a: RunHourAdvice): Double = if (a.sunny) (a.sun ?: 0.0) * 100 else 100 - a.gustKmh

  /** The day of a stretch, hour by hour from its first one known: the snow keeps the cold of the night and the warmth of the morning. */
  private fun day(part: RunPart, hours: List<RunsHour>, weather: RunsWeather): List<Pair<Long, RunHourAdvice>> {
    var cold = 0.0
    var melt = 0.0
    val out = ArrayList<Pair<Long, RunHourAdvice>>()
    fun at(z: Double, top: Double?, foot: Double?): Double? {
      if (top == null || foot == null) return null
      val share = ((z - weather.footM) / (weather.topM - weather.footM)).coerceIn(0.0, 1.0)
      return foot * (1 - share) + top * share
    }
    for (h in hours.sortedBy { it.local }) {
      if (h.local > SKIED.last) break
      fun mid(of: (HourWeather) -> Double?): Double? = at(part.midM, of(h.top), of(h.foot))
      val temp = mid { it.tempC } ?: continue
      val cloudPct = mid { it.cloudCoverPct }
      val fall = mid { it.rainMm }
      val mm = fall?.let { (it * 10).roundToInt() / 10.0 }

      // The sun over the land around it, at its top, its middle and its foot.
      val sun = sunAt(part.lat, part.lon, h.ts.toDouble())
      val lit = if (sun.height > 0.5) part.horizons.count { sun.height > it.at(sun.azimuth) }.toDouble() / part.horizons.size else 0.0
      val through = if (cloudPct != null) (1 - 0.78 * (cloudPct / 100).pow(1.35)).coerceIn(0.15, 1.0) else 0.7
      val sunshine = lit * through

      // What the snow takes in: the cold first, then it melts.
      val facing = if (lit > 0) max(0.0, sin(sun.height * RAD) * cos(part.slope * RAD) + cos(sun.height * RAD) * sin(part.slope * RAD) * cos((sun.azimuth - part.aspect) * RAD)) else 0.0
      val radiation = mid { it.shortwaveWm2 } ?: if (sun.height > 0) 780 * sin(sun.height * RAD) * through else 0.0
      val taken = (1 - if (melt > 0.35) 0.68 else 0.8) * radiation * lit * (0.4 + 0.9 * facing)
      if (temp < -0.5) {
        cold = (cold + (-0.5 - temp) * 0.08).coerceIn(0.0, 2.2)
        melt = max(0.0, melt - (-0.5 - temp) * 0.16)
      } else {
        val gain = max(0.0, temp) * 0.24 + taken / 160
        val used = min(cold, gain * 0.65)
        cold -= used
        melt = max(0.0, melt + gain - used)
      }
      if (h.local !in SKIED) continue

      val shelter = (h.top.windDeg ?: h.foot.windDeg)?.let { part.shelter[((it % 360 + 360) % 360 / 45).roundToInt() % part.shelter.size] }
      val gust = mid { it.gustKmh }?.let { (it * (1 - (shelter ?: 0.0) * 0.015).coerceIn(0.72, 1.32) * 10).roundToInt() / 10.0 } ?: continue
      val feels = mid { it.feelsLikeC }
      val snow = stateOf(temp, sunshine, fall, melt, weather.freshOn(h.day))
      fun gap(z: Double): Double? {
        val t = at(z, h.top.tempC, h.foot.tempC) ?: return null
        return at(z, h.top.dewPointC, h.foot.dewPointC)?.let { t - it }
      }
      val low = mid { it.cloudLowPct }
      val gapTop = gap(part.topM)
      val gapMid = gap(part.midM)
      val cloud =
        if (low == null || gapTop == null || gapMid == null) null
        else if (low >= 90 && gapMid < 0.8) RunCloud.Inside
        else if (low >= 90 && gapTop < 0.8) RunCloud.Above
        else RunCloud.None
      val snowFoot = depthAt(weather.snow, part.footM)
      val sunny = cloudPct != null && sunshine >= 0.6
      val sheltered = (h.top.gustKmh ?: 0.0) >= 50 && gust < 45
      val reasons = reasonsOf(gust, mm, temp, cloud, feels, snowFoot, snow, sunny, sheltered)
      val worst = reasons.minOfOrNull { it.kind.weight }
      out +=
        h.ts to
          RunHourAdvice(
            verdict =
              when (worst) {
                RunReason.Weight.Bad -> RunVerdict.Avoid
                // Never put forward on a weather half known.
                RunReason.Weight.Fine -> if (mm != null && feels != null) RunVerdict.Good else RunVerdict.Fair
                else -> RunVerdict.Fair
              },
            reasons = reasons,
            gustKmh = gust,
            tempC = temp,
            feelsC = feels,
            sunShare = lit,
            sun = sunshine.takeIf { cloudPct != null },
            snow = snow,
            cloud = cloud,
            mm = mm,
            snowFootCm = snowFoot,
            snowTopCm = depthAt(weather.snow, part.topM),
            sheltered = (shelter ?: 0.0) > 3,
          )
    }
    return out
  }

  private fun reasonsOf(gust: Double, mm: Double?, temp: Double, cloud: RunCloud?, feels: Double?, snowFoot: Double?, snow: RunSnow, sunny: Boolean, sheltered: Boolean): List<RunReason> {
    val all = ArrayList<RunReason>()
    fun say(kind: RunReason.Kind, value: Double? = null) = all.add(RunReason(kind, value?.roundToInt()))
    if (gust >= 62) say(RunReason.Kind.StrongGusts, gust) else if (gust >= 50) say(RunReason.Kind.Gusts, gust)
    if (mm != null) if (mm >= 0.3 && temp > 0.5) say(RunReason.Kind.Rain) else if (mm >= 2) say(RunReason.Kind.HeavySnowfall)
    if (cloud == RunCloud.Inside) say(RunReason.Kind.InCloud) else if (cloud == RunCloud.Above) say(RunReason.Kind.CloudAbove)
    if (feels != null) if (feels <= -22) say(RunReason.Kind.Freezing, feels) else if (feels <= -15) say(RunReason.Kind.Cold, feels)
    if (snowFoot != null) if (snowFoot < 5) say(RunReason.Kind.NoSnowBelow) else if (snowFoot < 20) say(RunReason.Kind.LittleSnowBelow)
    if (snow == RunSnow.Hard) say(RunReason.Kind.HardSnow) else if (snow == RunSnow.Slushy) say(RunReason.Kind.SlushySnow)
    if (sunny) say(RunReason.Kind.Sunny)
    if (sheltered) say(RunReason.Kind.Sheltered)
    return all.sortedBy { it.kind.weight }
  }

  private fun stateOf(temp: Double, sun: Double, mm: Double?, melt: Double, freshCm: Double?): RunSnow {
    val cold = ((-1.5 - temp) / 5.5).coerceIn(0.0, 1.0)
    return when {
      mm != null && mm >= 0.4 && temp > 1.2 -> RunSnow.Rained
      melt >= 2.2 || temp >= 3.5 && sun >= 0.4 -> RunSnow.Slushy
      melt >= 0.9 || temp >= 1.2 && sun >= 0.3 -> RunSnow.Spring
      mm != null && mm >= 0.3 && temp <= -1 -> RunSnow.Fresh
      cold >= 0.45 && 1 - 0.55 * sun >= 0.65 && (freshCm == null || freshCm < 5) -> RunSnow.Hard
      else -> RunSnow.Groomed
    }
  }

  /** The depth of the snow at an altitude, between the two levels of the model around it; past them, that of the nearest. */
  fun depthAt(levels: List<SnowLevel>, z: Double): Double? {
    if (levels.isEmpty()) return null
    val up = levels.sortedBy { it.elevationM }
    val over = up.firstOrNull { it.elevationM >= z } ?: return up.last().depthCm
    val under = up.lastOrNull { it.elevationM < z } ?: return over.depthCm
    return under.depthCm + (over.depthCm - under.depthCm) * (z - under.elevationM) / (over.elevationM - under.elevationM)
  }

  private const val RAD = PI / 180
}
