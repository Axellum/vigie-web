package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.scene.Position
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

/** Why: [value] is the gusts (km/h), the feels-like (°C) or the share of the run (%) where there is one; [official]: the wind is that of the avalanche bulletin. */
internal data class RunReason(val kind: Kind, val value: Int? = null, val official: Boolean = false) {
  enum class Kind(val weight: Weight) {
    Ridge(Weight.Bad),
    StrongGusts(Weight.Bad),
    Rain(Weight.Bad),
    InCloud(Weight.Bad),
    Freezing(Weight.Bad),
    NoSnowBelow(Weight.Bad),
    ThinSnow(Weight.Bad),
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

/**
 * A run, or a stretch of one, at an hour. Null: the forecast does not say. [sunShare]: how much of it is out of the shade of the land; [through]: how much of the sun
 * the clouds let by; [sun]: both. [official]: the wind is that of the avalanche bulletin.
 */
internal data class RunHourAdvice(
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
  val through: Double? = null,
  val official: Boolean = false,
) {
  val nuisances: List<RunReason>
    get() = reasons.filter { it.kind.weight != RunReason.Weight.Fine }

  val sunny: Boolean
    get() = reasons.any { it.kind == RunReason.Kind.Sunny }
}

/** The weather of an hour at the two ends of an area: [local], the hour of the day there, [day], its day since 1970. */
internal class RunsHour(val ts: Long, val day: Long, val local: Int, val top: HourWeather, val foot: HourWeather)

/**
 * What the advice of a page is worked out from. [fallen]: the fresh snow forecast at the top on a day (cm), by the day since 1970; [sides]: the depths on slopes,
 * empty until they are read; [air]: the wind of the avalanche bulletin.
 */
internal class RunsWeather(
  val topM: Int,
  val footM: Int,
  val hours: List<RunsHour>,
  val snow: List<SnowLevel>,
  val fallen: Map<Long, Double> = emptyMap(),
  val sides: List<SnowSide> = emptyList(),
  val air: List<MassifHour> = emptyList(),
) {
  /** The wind on the ridges: the gusts forecast on the top, or the wind of the bulletin where it is stronger. */
  fun ridge(h: RunsHour): Pair<Double, Boolean>? = h.top.gustKmh?.let { MassifAir.strongest(air, topM.toDouble(), h.ts, it) }

  /** A value of the two ends at the height [z]. */
  fun at(z: Double, top: Double?, foot: Double?): Double? {
    if (top == null || foot == null) return null
    if (topM <= footM) return top
    val share = ((z - footM) / (topM - footM)).coerceIn(0.0, 1.0)
    return foot * (1 - share) + top * share
  }

  /** The fresh snow a day is skied on: its own, or that of the day before. */
  fun freshOn(day: Long): Double? = listOfNotNull(fallen[day], fallen[day - 1]).maxOrNull()
}

/**
 * The runs of an area at an hour. [chosen]: those to choose first, the best first; [avoided]: the longest first. [notes]: what an hour is worth on a run, for those
 * it is not to be avoided on; [best]: the few the page lists, the best first; [ridgeKmh]: the wind on the ridges, [official] when it is the bulletin's.
 */
internal class RunsAdvice(
  val all: Map<Run, RunHourAdvice>,
  val chosen: List<Run>,
  val avoided: List<Run>,
  val notes: Map<Run, Double> = emptyMap(),
  val best: List<Run> = emptyList(),
  val ridgeKmh: Double? = null,
  val official: Boolean = false,
) {
  fun standsOut(run: Run): RunVerdict = if (run in chosen) RunVerdict.Good else if (run in avoided) RunVerdict.Avoid else RunVerdict.Fair
}

internal object RunRule {
  /** The hours the lifts run at, by and large: the page advises on those. */
  val SKIED = 9..17

  /** The hours of the table of the runs, and of the best time of each: the last hour of the lifts is not one to start at. */
  val TABLE = 9..16

  /** No more than this many runs are put forward, [BY_SIDE] of them on one side of the mountain, none of them shorter than [LONG_ENOUGH_M]. */
  const val MOST = 5
  private const val BY_SIDE = 2
  const val LONG_ENOUGH_M = 800

  /** From this wind on the ridges (km/h), nothing is advised, not even out of the wind. */
  const val RIDGE_KMH = 80.0

  /** More than this share of its length on thin snow, and a run is left out. */
  const val THIN_SHARE = 0.25

  fun of(map: RunsMap, weather: RunsWeather): Map<Long, RunsAdvice> = plan(map, weather).hours

  /** The advice of every hour and the sum of every day, [from] the hour under way. */
  fun plan(map: RunsMap, weather: RunsWeather, from: Long = Long.MIN_VALUE): RunsPlan {
    val covers = HashMap<Run, RunCover>()
    for (run in map.runs) RunGround.cover(run, weather.snow, weather.sides)?.let { covers[run] = it }
    val byPart = HashMap<RunPart, Map<Long, RunHourAdvice>>()
    val byDay = weather.hours.groupBy { it.day }.values
    for (run in map.runs) for (part in run.parts) byPart[part] = byDay.flatMap { day(part, it, weather, covers[run]) }.toMap()

    val at = LinkedHashMap<Long, Map<Run, RunHourAdvice>>()
    val notes = HashMap<Long, Map<Run, Double>>()
    for (hour in weather.hours) {
      if (hour.local !in SKIED) continue
      val all = LinkedHashMap<Run, RunHourAdvice>()
      val worth = HashMap<Run, Double>()
      for (run in map.runs) {
        val parts = run.parts.mapNotNull { byPart.getValue(it)[hour.ts] }
        if (parts.isEmpty() || parts.size < run.parts.size) continue
        // A run is worth its worst long stretch; its sun is that of the whole of it.
        val worst = parts.minBy { it.verdict }
        val windy = parts.maxBy { it.gustKmh }
        val lit = parts.sumOf { it.sunShare } / parts.size
        val of = worst.copy(gustKmh = windy.gustKmh, official = windy.official, sunShare = lit, sun = worst.through?.let { it * lit })
        all[run] = of
        if (of.verdict != RunVerdict.Avoid) worth[run] = note(of, parts.mapNotNull { it.sun }.minOrNull(), covers[run])
      }
      at[hour.ts] = all
      notes[hour.ts] = worth
    }
    val days = byDay.associate { of -> of.first().day to RunsDays.of(map, of.filter { it.local in TABLE && it.ts >= from }, at, notes, covers) }
    val hours =
      weather.hours.filter { it.ts in at }.associate { hour ->
        val all = at.getValue(hour.ts)
        val best = best(days.getValue(hour.day), all, notes.getValue(hour.ts))
        val ridge = weather.ridge(hour)
        hour.ts to
          RunsAdvice(
            all,
            best.filter { all.getValue(it).verdict == RunVerdict.Good },
            all.entries.filter { it.value.verdict == RunVerdict.Avoid }.map { it.key }.sortedByDescending { it.lengthM },
            notes.getValue(hour.ts),
            best,
            ridge?.first,
            ridge?.second == true,
          )
      }
    return RunsPlan(hours, days, covers)
  }

  /** What an hour is worth on a run: its sun first, less the wind, the hard or the heavy snow, the cold, the cloud and what falls. The sums are those of the sketch. */
  private fun note(a: RunHourAdvice, sun: Double?, cover: RunCover?): Double =
    (sun ?: 0.0) * 60 - max(0.0, a.gustKmh - 45) * 1.5 -
      (if (a.snow == RunSnow.Hard) 18 else if (a.snow == RunSnow.Slushy || a.snow == RunSnow.Rained) 38 else 0) -
      max(0.0, -12 - (a.feelsC ?: 0.0)) * 2 -
      (if (a.cloud == RunCloud.Above) 15 else 0) -
      min(20.0, (a.mm ?: 0.0) * 6) +
      min(20.0, (cover?.depths?.min() ?: 0.0) / 4)

  /** The few runs listed at an hour: those it suits, the best first, then those the day has a better hour for. */
  private fun best(day: RunsDay, all: Map<Run, RunHourAdvice>, notes: Map<Run, Double>): List<Run> {
    val sides = HashMap<String, Int>()
    return day.sorted(all.keys.filter { it.lengthM >= LONG_ENOUGH_M }, notes, all).filter { run -> sides.merge(run.view, 1, Int::plus)!! <= BY_SIDE }.take(MOST)
  }

  /** How much of a run is out of the shade of the land at a time, whatever the sky. */
  fun lit(run: Run, ts: Double): Double = if (run.parts.isEmpty()) 0.0 else run.parts.sumOf { lit(it, sunAt(it.lat, it.lon, ts)) } / run.parts.size

  private fun lit(part: RunPart, sun: Position): Double = if (sun.height > 0.5) part.horizons.count { sun.height > it.at(sun.azimuth) }.toDouble() / part.horizons.size else 0.0

  /** The day of a stretch, hour by hour from its first one known: the snow keeps the cold of the night and the warmth of the morning. */
  private fun day(part: RunPart, hours: List<RunsHour>, weather: RunsWeather, cover: RunCover?): List<Pair<Long, RunHourAdvice>> {
    var cold = 0.0
    var melt = 0.0
    val out = ArrayList<Pair<Long, RunHourAdvice>>()
    fun at(z: Double, top: Double?, foot: Double?): Double? = weather.at(z, top, foot)
    for (h in hours.sortedBy { it.local }) {
      if (h.local > SKIED.last) break
      fun mid(of: (HourWeather) -> Double?): Double? = at(part.midM, of(h.top), of(h.foot))
      val temp = mid { it.tempC } ?: continue
      val cloudPct = mid { it.cloudCoverPct }
      val fall = mid { it.rainMm }
      val mm = fall?.let { (it * 10).roundToInt() / 10.0 }

      // The sun over the land around it, at its top, its middle and its foot.
      val sun = sunAt(part.lat, part.lon, h.ts.toDouble())
      val lit = lit(part, sun)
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
      val forecast = mid { it.gustKmh }?.let { (it * (1 - (shelter ?: 0.0) * 0.015).coerceIn(0.72, 1.32) * 10).roundToInt() / 10.0 } ?: continue
      val (gust, official) = MassifAir.strongest(weather.air, part.topM, h.ts, forecast)
      val ridge = weather.ridge(h)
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
      val reasons = reasonsOf(gust, official, ridge?.takeIf { it.first >= RIDGE_KMH }, mm, temp, cloud, feels, snowFoot, cover, snow, sunny, sheltered)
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
            through = through.takeIf { cloudPct != null },
            official = official,
          )
    }
    return out
  }

  private fun reasonsOf(
    gust: Double,
    official: Boolean,
    ridge: Pair<Double, Boolean>?,
    mm: Double?,
    temp: Double,
    cloud: RunCloud?,
    feels: Double?,
    snowFoot: Double?,
    cover: RunCover?,
    snow: RunSnow,
    sunny: Boolean,
    sheltered: Boolean,
  ): List<RunReason> {
    val all = ArrayList<RunReason>()
    fun say(kind: RunReason.Kind, value: Double? = null, official: Boolean = false) = all.add(RunReason(kind, value?.roundToInt(), official))
    if (gust >= 62) say(RunReason.Kind.StrongGusts, gust, official)
    else if (ridge != null) say(RunReason.Kind.Ridge, ridge.first, ridge.second)
    else if (gust >= 50) say(RunReason.Kind.Gusts, gust, official)
    if (mm != null) if (mm >= 0.3 && temp > 0.5) say(RunReason.Kind.Rain) else if (mm >= 2) say(RunReason.Kind.HeavySnowfall)
    if (cloud == RunCloud.Inside) say(RunReason.Kind.InCloud) else if (cloud == RunCloud.Above) say(RunReason.Kind.CloudAbove)
    if (feels != null) if (feels <= -22) say(RunReason.Kind.Freezing, feels) else if (feels <= -15) say(RunReason.Kind.Cold, feels)
    // Along the run where its profile is known, at its foot alone without.
    if (cover != null) {
      if (cover.thin > THIN_SHARE) say(RunReason.Kind.ThinSnow, cover.thin * 100) else if (cover.depths.last() < RunGround.THIN_CM) say(RunReason.Kind.LittleSnowBelow)
    } else if (snowFoot != null) if (snowFoot < 5) say(RunReason.Kind.NoSnowBelow) else if (snowFoot < 20) say(RunReason.Kind.LittleSnowBelow)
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
