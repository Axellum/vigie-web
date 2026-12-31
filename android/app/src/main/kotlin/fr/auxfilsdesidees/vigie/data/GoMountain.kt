package fr.auxfilsdesidees.vigie.data

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.max

/** A bulletin of the massif: its highest danger (1 to 5), whatever the altitude and the part of the day, and when it holds (null: not said). */
data class Danger(val level: Int?, val fromUtc: Long?, val untilUtc: Long?)

/** What is known of the bulletins of a massif: those read, that its service has none in force or covers no such place, or nothing. */
sealed interface GoDangers {
  data class Read(val bulletins: List<Danger>) : GoDangers

  data object None : GoDangers

  data object Unread : GoDangers
}

/**
 * « J'y vais ou pas ? » for a ski area: which one is answered for, and the answer, from the weather at its top and at its foot, its
 * avalanche bulletin and its official warnings. Pure. The rules and their numbers are those of the site (`src/lib/goMountain.ts`), checked
 * by both against `e2e/fixtures/go-or-not.json`.
 *
 * The order never changes: an official warning (orange or red) first, then a danger of avalanche of 3 out of 5 or more (the author,
 * 30/12/2026), then what could not be read, then the weather. Without a bulletin that covers all the hours told there is no yes, ever: out
 * of the season, or where no massif is covered, no bulletin is not a low danger. A yes tells the hours of the weather. It never says that
 * runs or lifts are open, nor that there is no danger. The thresholds of the weather are chosen, not measured.
 */
object GoMountain {
  private const val HOUR = 3600L

  /** The hours of a day up there, at the place: to 17:00, or to the night. */
  const val FROM_H = 9
  const val TO_H = 17

  /** The least good hours in a row for a yes, before the edges are taken off, and what is taken off beside a bad one. */
  private const val LEAST_H = 3
  private const val EDGE_H = 1

  /** The danger of avalanche nothing is a yes from. */
  private const val DANGER = 3

  /** Snow this heavy (mm of water in the hour) loses the hour; rain does from the first drop that counts. */
  private const val HEAVY_SNOW_MM = 2.0
  private const val WET_MM = 0.1
  const val STORM_CODE = 95
  val FOG = setOf(45, 48)

  /** The gusts are those over the ground of the model, not those of the top, which nothing gives. */
  private const val GUST_KMH = 50.0

  /** As felt at the top: said from the first, the hour lost from the second. */
  private const val VERY_COLD_C = -15.0
  private const val TOO_COLD_C = -28.0

  /** An older weather (s) is no longer taken for a reading. */
  const val MAX_AGE_S = 3600L

  /** A place this near the point of a ski area is at it: a village is a kilometre or two from the middle of its runs. */
  private const val AT_AREA_KM = 5.0

  /** The weather codes of snow (WMO: snow, snow grains, snow showers). */
  val SNOW_CODES = setOf(71, 73, 75, 77, 85, 86)

  /** Those of the drizzle and of the rain that freeze where they fall. */
  val FREEZING_CODES = setOf(56, 57, 66, 67)

  /**
   * Whether it snows at an end of the area by its temperature and the model's weather code there: at 1 °C or under, or a code of snow at
   * 3 °C or under; by the code alone without the temperature; null without either. But rain that freezes is rain, whatever the cold:
   * called snow, its ice would be hidden.
   */
  fun snows(c: Double?, code: Int?): Boolean? =
    when {
      code in FREEZING_CODES -> false
      c != null -> c <= 1 || (code in SNOW_CODES && c <= 3)
      code != null -> code in SNOW_CODES
      else -> null
    }

  /** The months the block tells of a mountain: December to April. The rest of the year there is no bulletin, and it could only say it does not know. */
  fun inSnowSeason(now: Long): Boolean = Instant.ofEpochSecond(now + HOUR).atOffset(ZoneOffset.UTC).monthValue.let { it == 12 || it <= 4 }

  /** The offset (s) of the clock of the French mountains at [now]: the bulletins and the areas answered for are there alone. */
  fun offsetS(now: Long): Int = ZoneId.of("Europe/Paris").rules.getOffset(Instant.ofEpochSecond(now)).totalSeconds

  /** Whether an area says both its altitudes: without them its weather is that of no known height, and is not read. */
  fun tellsHeights(area: SkiArea): Boolean = area.topM != null && area.footM != null && area.footM < area.topM

  /**
   * The ski area [place] is at: the nearest of France within [AT_AREA_KM], a [kept] one first, then those that say
   * their altitudes (the weather of the others cannot be read), the first of the list of two as near; null at none.
   */
  fun areaAt(place: Place, areas: List<SkiArea>, kept: List<String> = emptyList()): SkiArea? =
    areas
      .filter { it.country == "FR" }
      .map { it to Geo.km(place.lat, place.lon, it.lat, it.lon) }
      .filter { it.second <= AT_AREA_KM }
      .minWithOrNull(compareBy({ it.first.id !in kept }, { !tellsHeights(it.first) }, { it.second }))
      ?.first

  /** The area answered for at [place]: its [own], else the nearest of the [followed] ones; null without one. */
  fun areaFor(place: Place, own: FollowedArea?, followed: List<FollowedArea>): FollowedArea? =
    own ?: followed.minByOrNull { Geo.km(place.lat, place.lon, it.at.lat, it.at.lon) }

  /** Noon of the day of an answer, whose offset is that of all its hours: the clock only changes in the night. */
  fun noonOf(dayStartUtc: Long): Long = dayStartUtc + 12 * HOUR

  /** The two ends of an area at an hour. */
  private class Ends(val timeUtc: Long, val top: HourWeather, val foot: HourWeather) {
    val both = listOf(top, foot)
  }

  /** What of an hour could not be read; null when all of it was. */
  private fun unreadOf(h: Ends?): GoAnswer.Unread? =
    when {
      h == null || h.both.any { it.rainMm == null } -> GoAnswer.Unread.Top
      h.both.any { it.gustKmh == null } -> GoAnswer.Unread.Gusts
      h.both.any { it.weatherCode == null } -> GoAnswer.Unread.Sky
      h.top.feelsLikeC == null -> GoAnswer.Unread.Cold
      else -> null
    }

  /** Why an hour is lost; none for a good one. */
  private fun badOf(h: Ends): Set<GoAnswer.Why> {
    fun falls(snow: Boolean, mm: Double) = h.both.any { snows(it.tempC, it.weatherCode) == snow && (it.rainMm ?: 0.0) >= mm }
    return setOfNotNull(
      GoAnswer.Why.Storm.takeIf { h.both.any { (it.weatherCode ?: 0) >= STORM_CODE } },
      // Rain that freezes where it falls counts however little it is.
      GoAnswer.Why.Rain.takeIf { falls(snow = false, WET_MM) || h.both.any { it.weatherCode in FREEZING_CODES } },
      GoAnswer.Why.Snow.takeIf { falls(snow = true, HEAVY_SNOW_MM) },
      GoAnswer.Why.Gusts.takeIf { h.both.any { (it.gustKmh ?: 0.0) >= GUST_KMH } },
      GoAnswer.Why.Fog.takeIf { h.top.weatherCode in FOG },
      GoAnswer.Why.Cold.takeIf { (h.top.feelsLikeC ?: 0.0) <= TOO_COLD_C },
    )
  }

  /**
   * The answer of an area whose weather is [top] and [foot], hour by hour (empty: not read, or the area does not say its altitudes), today
   * or, once three hours of its day are no longer left, tomorrow. [warningsRead]: every warning of the place was read, placed and is
   * recent; [old]: the weather was read more than [MAX_AGE_S] ago.
   */
  fun answer(top: List<HourWeather>, foot: List<HourWeather>, offsetAt: (Long) -> Int, dangers: GoDangers, warnings: List<GoWarning>, warningsRead: Boolean, now: Long, old: Boolean): GoBeach {
    // Midnight of the day of an instant, by the clock of its noon: the hours of the day are counted from it, and it may change in the night.
    fun dayStart(t: Long): Long {
      val midnight = Math.floorDiv(t + offsetAt(t), 24 * HOUR) * 24 * HOUR
      return midnight - offsetAt(noonOf(midnight - offsetAt(t)))
    }
    val feet = foot.associateBy { it.timeUtc }
    val byStart = top.mapNotNull { t -> feet[t.timeUtc]?.let { Ends(t.timeUtc, t, it) } }.associateBy { it.timeUtc }
    // The end of the day up there: the first dark hour, 17:00 at the latest.
    fun endOf(day: Long) = day + HOUR * ((12 until TO_H).firstOrNull { byStart[day + it * HOUR]?.foot?.isDay == false } ?: TO_H)
    val today = dayStart(now)
    val soonest = Math.floorDiv(now + HOUR - 1, HOUR) * HOUR
    val tomorrow = soonest + LEAST_H * HOUR > endOf(today)
    val day = if (tomorrow) dayStart(today + 36 * HOUR) else today
    val end = endOf(day)
    val start = max(day + FROM_H * HOUR, if (tomorrow) 0 else soonest)
    fun said(answer: GoAnswer) = GoBeach(day, tomorrow, answer)
    fun unknown(what: GoAnswer.Unread) = said(GoAnswer.Unknown(what))

    val from = if (tomorrow) start else minOf(now, start)
    GoOrNot.strongWarning(warnings, from, end)?.let { return said(GoAnswer.Warned(it)) }

    val inForce = (dangers as? GoDangers.Read)?.bulletins.orEmpty().filter { (it.fromUtc ?: Long.MIN_VALUE) < end && (it.untilUtc ?: Long.MAX_VALUE) > from }
    val level = inForce.maxOfOrNull { it.level ?: 0 } ?: 0
    if (level >= DANGER) return said(GoAnswer.No(GoAnswer.Why.Avalanche, level))

    if (!warningsRead) return unknown(GoAnswer.Unread.Warnings)
    if (dangers == GoDangers.None) return unknown(GoAnswer.Unread.NoBulletin)
    // One that ends before the hours told, or does not say when, says nothing of all of them; nor does one without its danger.
    val covered = inForce.any { (it.fromUtc ?: Long.MIN_VALUE) <= start && it.untilUtc != null && it.untilUtc >= end }
    if (!covered || inForce.any { it.level == null }) {
      // The one of today was read and still holds: only that of the day after is wanting, as every afternoon until it comes out.
      val today = (dangers as? GoDangers.Read)?.bulletins.orEmpty().any { (it.fromUtc ?: Long.MIN_VALUE) <= now && it.untilUtc != null && it.untilUtc > now }
      return unknown(if (tomorrow && today && inForce.isEmpty()) GoAnswer.Unread.BulletinTomorrow else GoAnswer.Unread.Bulletin)
    }

    if (old) return unknown(GoAnswer.Unread.Top)
    val hours =
      (start until end step HOUR).map { t ->
        val h = byStart[t]
        unreadOf(h)?.let { return unknown(it) }
        requireNotNull(h)
      }

    val bad = hours.map(::badOf)
    var best = IntRange.EMPTY
    var i = 0
    while (i < hours.size) {
      val first = i
      while (i < hours.size && bad[i].isEmpty()) i++
      if (i - first > best.count()) best = first until i
      i++
    }
    if (best.count() < LEAST_H) {
      // A storm is told whenever there is one; else what takes the most hours, the first of the list of two that take as many.
      fun count(why: GoAnswer.Why) = bad.count { why in it }
      val most = listOf(GoAnswer.Why.Rain, GoAnswer.Why.Snow, GoAnswer.Why.Gusts, GoAnswer.Why.Fog, GoAnswer.Why.Cold).maxBy(::count)
      return said(GoAnswer.No(if (count(GoAnswer.Why.Storm) > 0) GoAnswer.Why.Storm else most))
    }
    val first = best.first + if (best.first > 0) EDGE_H else 0
    val last = best.last + 1 - if (best.last < hours.lastIndex) EDGE_H else 0
    val veryCold = hours.subList(first, last).any { (it.top.feelsLikeC ?: 0.0) <= VERY_COLD_C }
    return said(GoAnswer.Yes(hours[first].timeUtc, start + last * HOUR, null, cool = false, mountain = GoAnswer.UpThere(veryCold)))
  }

  /** How much of what a no tells of an hour has, to draw the one that has the most. */
  private fun sizeOf(why: GoAnswer.Why, top: HourWeather, foot: HourWeather): Double {
    fun most(of: (HourWeather) -> Double?) = max(of(top) ?: 0.0, of(foot) ?: 0.0)
    return when (why) {
      GoAnswer.Why.Storm -> most { if ((it.weatherCode ?: 0) >= STORM_CODE) 1.0 else 0.0 }
      GoAnswer.Why.Gusts -> most { it.gustKmh }
      GoAnswer.Why.Fog -> if (top.weatherCode in FOG) 1.0 else 0.0
      GoAnswer.Why.Cold -> -(top.feelsLikeC ?: 0.0)
      else -> most { it.rainMm }
    }
  }

  /** The hour that shows an answer: the first good one of a yes, that of the most of what a no tells of, noon else. As on the site (`mountainShown`). */
  fun shownAt(b: GoBeach, top: List<HourWeather>, foot: List<HourWeather>, now: Long): Long {
    val from = max(b.dayStartUtc + FROM_H * HOUR, Math.floorDiv(now + HOUR - 1, HOUR) * HOUR)
    val noon = max(from, b.dayStartUtc + 12 * HOUR)
    if (b.answer is GoAnswer.Yes) return b.answer.fromUtc
    val why = (b.answer as? GoAnswer.No)?.why?.takeIf { it != GoAnswer.Why.Avalanche } ?: return noon
    val feet = foot.associateBy { it.timeUtc }
    return top
      .filter { it.timeUtc in from until b.dayStartUtc + TO_H * HOUR }
      .mapNotNull { t -> feet[t.timeUtc]?.takeIf { it.isDay != false }?.let { t to it } }
      .maxByOrNull { (t, f) -> sizeOf(why, t, f) }
      ?.first
      ?.timeUtc ?: noon
  }
}
