package fr.auxfilsdesidees.vigie.data

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

/** What an answer of « J'y vais ou pas ? » says of an official warning, of the place or of the trip; [event] in the app's language. */
data class GoWarning(val level: String?, val phenomenon: String?, val event: String?, val onsetUtc: Long?, val endUtc: Long?) {
  constructor(w: Vigilance) : this(w.level, w.phenomenon, w.inAppLanguage().event, w.onsetUtc, w.endUtc)

  constructor(w: RouteWarning) : this(w.level, w.phenomenon, w.inAppLanguage().event, w.onsetUtc, w.endUtc)
}

/** One answer of « J'y vais ou pas ? »: at most « Plutôt oui », never beside an orange or red warning. */
sealed interface GoAnswer {
  /** The last five are of a mountain ([GoMountain]): its bulletin; that there is none; its weather, its sky or its cold at the top. */
  enum class Unread { Warnings, Rain, Gusts, Hail, Bulletin, BulletinTomorrow, NoBulletin, Top, Sky, Cold }

  /** The last four are of a mountain. */
  enum class Why { Rain, Storm, Gusts, Hail, Avalanche, Snow, Fog, Cold }

  /** What a yes of a mountain says beside its hours: [veryCold], and that the wind of the top is not read. */
  data class UpThere(val veryCold: Boolean)

  data class Warned(val warning: GoWarning) : GoAnswer

  data class Unknown(val what: Unread) : GoAnswer

  /** Good from [fromUtc] to [toUtc], the rain coming back at [rainUtc] when it does before the evening; [cool]: under 20° as felt; [mountain]: that of a ski area. */
  data class Yes(val fromUtc: Long, val toUtc: Long, val rainUtc: Long?, val cool: Boolean, val mountain: UpThere? = null) : GoAnswer

  /** [minutes] null: it rains on the place now, nobody says until when. */
  data class Wait(val minutes: Int?) : GoAnswer

  /** [level]: the danger of avalanche, for that reason alone. */
  data class No(val why: Why, val level: Int? = null) : GoAnswer

  /** A trip with rain on it that waiting does not clearly avoid: a fact, not an advice. */
  data object Wet : GoAnswer

  data object Dry : GoAnswer
}

/** The [answer] of a beach or of a mountain and the day it is for, which starts at [dayStartUtc] at the place. */
data class GoBeach(val dayStartUtc: Long, val tomorrow: Boolean, val answer: GoAnswer)

/** What « J'y vais ou pas ? » may answer for from afar: where it is, and what the choice to keep it there is kept under ([HomeLook.farBeaches]). */
interface Followed {
  val at: Place
  val key: String
}

/**
 * A ski area the user follows ([Favourites.mountains]). A touch opens it on the Pistes page of the followed place that shows it ([holder],
 * its key). [starred]: by its own star, and kept from afar under its id; else by that place, and under the place's key.
 */
data class FollowedArea(val area: SkiArea, val holder: String, val starred: Boolean) : Followed {
  override val at: Place = Place(area.name, area.lat, area.lon)
  override val key: String
    get() = if (starred) area.id else holder
}

/**
 * A beach the user follows, by whichever star ([Favourites.beaches]): [at], its name and where it is; [commune], or else the followed
 * place it is [near], when they are known. A touch opens it on the pages of the followed place that shows it ([holder], its key), as a
 * surf [spot] or as a beach of its list ([beachId]); a spot no page shows, parked by « Ici », has no holder.
 */
data class FollowedBeach(override val at: Place, val holder: String?, val commune: String? = null, val near: String? = null, val spot: CatalogueSpot? = null, val beachId: String? = null) : Followed {
  /** What the choice to keep it on the Accueil from afar is kept under ([HomeLook.farBeaches]): its id in the lists, else its point. */
  override val key: String
    get() = spot?.id ?: beachId ?: at.pointKey
}

/** One departure of a trip as its answer looks at it (the slot of the site's `routeWindow.ts`). */
data class TripSlot(
  val deltaMin: Int,
  val departureUtc: Long,
  val score: Double,
  val incomplete: Boolean,
  val peakRainMmH: Double?,
  val peakGustKmh: Double?,
  val hasHail: Boolean = false,
  /** The hail, the gusts of a passage could not be read. */
  val hailUnread: Boolean = false,
  val gustUnread: Boolean = false,
)

/** The departures of half an hour, from the one looked at; [byFiveMinutes]: their rain is told by steps of 5 minutes all along. */
data class TripWindow(val slots: List<TripSlot>, val byFiveMinutes: Boolean)

/**
 * « J'y vais ou pas ? »: one short answer for the beach of a place and for a saved trip, from hours already read. The rules of the
 * site (`src/lib/goOrNot.ts`), the same thresholds in the same order: both read the cases of `e2e/fixtures/go-or-not.json`.
 *
 * An official warning (orange or red) first, then what could not be read, then the rain, the storms and the gusts; on a trip, hail or
 * violent gusts already known come before what could not be read. Nothing is said of the bathing.
 */
object GoOrNot {
  private const val HOUR = 3600L

  /** The hours of a day at the beach, at the place, and the least dry ones in a row for a « Plutôt oui ». */
  private const val BEACH_FROM_H = 10
  private const val BEACH_TO_H = 20
  private const val BEACH_MIN_H = 3

  /** Taken off on the side where a wet hour stands: the hour of a rain is often one hour out. */
  private const val EDGE_H = 1
  private const val DRY_BELOW_MM = 0.1
  private const val BEACH_GUST_KMH = 50.0

  /** Under this at the warmest of the good hours, as felt, the beach is said cool: the answer itself does not change. */
  private const val COOL_BELOW_C = 20.0

  private const val ROAD_DRY_BELOW = 0.5
  private const val WAIT_FROM = 2.0
  private const val WAIT_LEFT = 0.05
  private const val WAIT_BESIDE = 0.5
  private const val WAIT_MIN = 10

  /** An older reading (s) is no longer taken for a reading: of the forecast of a beach, and of a trip, told by steps of 5 minutes. */
  const val BEACH_MAX_AGE_S = 3600L
  const val TRIP_MAX_AGE_S = 900L

  /** A place is at a beach within this distance of its point (`AT_BEACH_KM` of the site's `sea/shores.ts`). */
  private const val AT_BEACH_KM = 0.3

  /** The answer of a place is that of a beach shown within this distance of it: the same shore, the same cell of the forecast. */
  private const val SAME_SHORE_KM = 1.0

  /** Whether what is answered for [place], at a beach, holds for the beach shown at [lat], [lon]: one of its spots may be 60 km away. */
  fun sameShore(place: Place, lat: Double?, lon: Double?): Boolean = lat != null && lon != null && Geo.km(place.lat, place.lon, lat, lon) <= SAME_SHORE_KM

  /** A place kept to 0.01 degree, as « Ici » is, can be at any beach of its square of a kilometre. */
  private const val KEPT_DEG = 0.01

  /**
   * Whether [place] is at one of [beaches], whichever way it faces: by the sea and in France alone, overseas included, where the
   * catalogue judges what a beach faces ([NearBeach.openSea]). The bank of a lake does not count, as on the site.
   */
  fun atBeach(place: Place, beaches: List<NearBeach>): Boolean {
    fun kept(v: Double) = abs(v / KEPT_DEG - round(v / KEPT_DEG)) < 1e-6
    val square = kept(place.lat) && kept(place.lon)
    val half = KEPT_DEG / 2 + 1e-9
    return beaches.any { b ->
      b.sea && b.openSea != null &&
        if (square) abs(b.lat - place.lat) <= half && abs(b.lon - place.lon) <= half
        else Geo.km(place.lat, place.lon, b.lat, b.lon) <= AT_BEACH_KM
    }
  }

  /**
   * The followed beach answered for at [place]: the nearest of [followed], the first of the list of two as near. One beach is
   * answered for at a time: a place that is itself at a beach ([atBeach]) keeps its own answer. The rule of the site, which has no limit
   * of distance: the app hands over those that pass [onHome] alone.
   */
  fun followedBeach(place: Place, atBeach: Boolean, followed: List<FollowedBeach>): FollowedBeach? =
    if (atBeach) null else followed.minByOrNull { Geo.km(place.lat, place.lon, it.at.lat, it.at.lon) }

  /** Further than this from the place on show, a followed beach or ski area is not on its Accueil unless it is asked for (the author, 30/12/2026). */
  const val NEAR_KM = 60.0

  private fun km(place: Place, b: Followed): Double = Geo.km(place.lat, place.lon, b.at.lat, b.at.lon)

  /** Those of [followed] that « J'y vais ou pas ? » may answer for at [place]: within [NEAR_KM], and those kept from [afar] (their keys). */
  fun <T : Followed> onHome(place: Place, followed: List<T>, afar: Set<String>): List<T> = followed.filter { it.key in afar || km(place, it) <= NEAR_KM }

  /**
   * Those of [followed] a setting may keep on the Accueil of [place], with how far (km) they are: over [NEAR_KM], once each, the nearest first.
   * With those kept already ([afar]) however near they are: the choice is the same for every place, and is taken back from any. They alone
   * where no other is [offered]: [place] is itself at a beach, or its Accueil is without « J'y vais ou pas ? ».
   */
  fun <T : Followed> far(place: Place, followed: List<T>, afar: Set<String>, offered: Boolean): List<Pair<T, Double>> =
    followed.map { it to km(place, it) }.filter { (b, km) -> b.key in afar || (offered && km > NEAR_KM) }.distinctBy { it.first.key }.sortedBy { it.second }

  /** The hours of the day a drawing of the answer may show: from 8:00 to 20:00 at the place. */
  private const val SHOWN_FROM_H = 8
  private const val SHOWN_TO_H = 20
  private const val AFTERNOON_H = 14
  private const val STORM_CODE = 95

  /**
   * The hour that shows an answer: the first good one of a yes, now while it rains, that of the storm, of the strongest gust or of the
   * most rain of a no; the early afternoon where no hour says more than another. As on the site (`hourShown`).
   */
  fun shownAt(b: GoBeach, p: PointNow, now: Long): Long {
    val to = b.dayStartUtc + SHOWN_TO_H * HOUR
    val from = max(b.dayStartUtc + SHOWN_FROM_H * HOUR, Math.floorDiv(now, HOUR) * HOUR).coerceAtMost(to - HOUR)
    fun within(t: Long) = t.coerceIn(from, to - HOUR)
    val afternoon = within(b.dayStartUtc + AFTERNOON_H * HOUR)
    val why = (b.answer as? GoAnswer.No)?.why
    when (b.answer) {
      is GoAnswer.Yes -> return within(b.answer.fromUtc)
      is GoAnswer.Wait -> return from
      is GoAnswer.Unknown -> return afternoon
      else -> Unit
    }
    val byStart = p.hours.associateBy { it.timeUtc }
    val day = (max(from, b.dayStartUtc + BEACH_FROM_H * HOUR) until to step HOUR).filter { byStart[it]?.isDay != false }
    if (why == GoAnswer.Why.Storm) {
      // The lightning of an hour is told at its end. That of the night, of another day or gone by is not what the answer tells of.
      val peak = p.stormAhead?.peakToUtc?.let { Math.floorDiv(it + HOUR - 1, HOUR) * HOUR - HOUR }
      if (peak != null && peak >= now && peak in day) return peak
      day.firstOrNull { (byStart[it]?.weatherCode ?: 0) >= STORM_CODE }?.let { return it }
    }
    fun size(t: Long) = (if (why == GoAnswer.Why.Gusts) byStart[t]?.gustKmh else byStart[t]?.rainMm) ?: 0.0
    return day.fold(afternoon) { most, t -> if (size(t) > size(most)) t else most }
  }

  /** The offset (s) of a beach whose weather was not read, from its longitude alone. As on the site. */
  fun roughOffsetS(lon: Double): Int = (lon / 15).roundToInt() * HOUR.toInt()

  /** The phenomena no fine sky is drawn beside, by the codes of the API. A heat wave has its sun, and the waves have the sky of the hour. */
  private val DARK = setOf("thunderstorm", "rain", "flood", "snow-ice", "wind")

  fun isDark(w: GoWarning): Boolean = w.phenomenon in DARK

  /** Whether an orange or red warning of one of them is in force during the hour that starts at [t]. */
  fun darkAt(warnings: List<GoWarning>, t: Long): Boolean = strongWarnings(warnings, t, t + HOUR).any(::isDark)

  /** The orange and red warnings in force at some time between two instants. */
  private fun strongWarnings(warnings: List<GoWarning>, from: Long, to: Long): List<GoWarning> =
    warnings.filter { (it.level == "ORANGE" || it.level == "RED") && (it.onsetUtc ?: Long.MIN_VALUE) < to && (it.endUtc ?: Long.MAX_VALUE) > from }

  fun strongWarning(warnings: List<GoWarning>, from: Long, to: Long): GoWarning? {
    val strong = strongWarnings(warnings, from, to)
    return strong.firstOrNull { it.level == "RED" } ?: strong.firstOrNull()
  }

  /**
   * The answer of the beach at [p], today or, once three hours of its day are no longer left, tomorrow. [warningsRead]: every warning of
   * the place was read, placed and is recent; [old]: the forecast was read more than [BEACH_MAX_AGE_S] ago.
   */
  fun beach(p: PointNow, warnings: List<GoWarning>, warningsRead: Boolean, now: Long, old: Boolean): GoBeach {
    fun dayStart(t: Long) = Math.floorDiv(t + p.utcOffsetS, 24 * HOUR) * 24 * HOUR - p.utcOffsetS
    val byStart = p.hours.associateBy { it.timeUtc }
    // The end of the day at the beach: the first dark hour, 20:00 at the latest.
    fun endOf(day: Long) = day + HOUR * ((12 until BEACH_TO_H).firstOrNull { byStart[day + it * HOUR]?.isDay == false } ?: BEACH_TO_H)
    val today = dayStart(now)
    val soonest = Math.floorDiv(now + HOUR - 1, HOUR) * HOUR
    val tomorrow = soonest + BEACH_MIN_H * HOUR > endOf(today)
    val day = if (tomorrow) dayStart(today + 36 * HOUR) else today
    val end = endOf(day)
    val start = max(day + BEACH_FROM_H * HOUR, if (tomorrow) 0 else soonest)
    fun said(answer: GoAnswer) = GoBeach(day, tomorrow, answer)

    strongWarning(warnings, if (tomorrow) start else minOf(now, start), end)?.let { return said(GoAnswer.Warned(it)) }
    if (!warningsRead) return said(GoAnswer.Unknown(GoAnswer.Unread.Warnings))
    if (old) return said(GoAnswer.Unknown(GoAnswer.Unread.Rain))
    val hours =
      (start until end step HOUR).map { t ->
        val h = byStart[t]
        if (h?.rainMm == null) return said(GoAnswer.Unknown(GoAnswer.Unread.Rain))
        if (h.gustKmh == null) return said(GoAnswer.Unknown(GoAnswer.Unread.Gusts))
        h
      }

    // The lightning AROME forecasts for the day: from « likely » on, no hour of it is told good.
    val peak = p.stormAhead?.peakToUtc
    val stormToday = p.stormAhead != null && (peak == null || (peak > start && peak <= end))
    if (stormToday && p.stormAhead?.level != "possible") return said(GoAnswer.No(GoAnswer.Why.Storm))
    fun stormy(h: HourWeather) = (h.weatherCode ?: 0) >= 95 || (stormToday && peak != null && h.timeUtc < peak && peak <= h.timeUtc + HOUR)
    fun wet(h: HourWeather) = (h.rainMm ?: 0.0) >= DRY_BELOW_MM
    fun windy(h: HourWeather) = (h.gustKmh ?: 0.0) >= BEACH_GUST_KMH
    // The longest run of hours without what is looked for, the first of them when two are as long.
    fun longest(bad: (HourWeather) -> Boolean): IntRange {
      var best = IntRange.EMPTY
      var i = 0
      while (i < hours.size) {
        val from = i
        while (i < hours.size && !bad(hours[i])) i++
        if (i - from > best.count()) best = from until i
        i++
      }
      return best
    }
    val best = longest { wet(it) || stormy(it) || windy(it) }
    if (best.count() < BEACH_MIN_H) {
      // The gusts are the reason where they alone take the day and the rain alone would not.
      val gusts = hours.none(::wet) || (longest(::windy).count() < BEACH_MIN_H && longest(::wet).count() >= BEACH_MIN_H)
      return said(GoAnswer.No(if (hours.any(::stormy)) GoAnswer.Why.Storm else if (gusts) GoAnswer.Why.Gusts else GoAnswer.Why.Rain))
    }
    val from = best.first + if (best.first > 0) EDGE_H else 0
    val to = best.last + 1 - if (best.last < hours.lastIndex) EDGE_H else 0
    // It rains on the place now, whatever the forecast of the hour says.
    if (!tomorrow && p.rainSoon?.wetNow == true && hours[from].timeUtc - now <= HOUR) return said(GoAnswer.Wait(null))
    // An hour without its temperature says nothing; with none at all, the word is left out.
    val felt = hours.subList(from, to).mapNotNull { it.feelsLikeC ?: it.tempC }.maxOrNull()
    return said(GoAnswer.Yes(hours[from].timeUtc, start + to * HOUR, hours.drop(to).firstOrNull(::wet)?.timeUtc, cool = felt != null && felt < COOL_BELOW_C))
  }

  /**
   * The answer of a trip that leaves now, or at the hour of its schedule, from its departures of the half hour from then on ([window],
   * null when nothing was read).
   * [warningsRead]: every source of warnings along the way was read; [old]: read more than [TRIP_MAX_AGE_S] ago.
   */
  fun trip(window: TripWindow?, warnings: List<GoWarning>, warningsRead: Boolean, profile: RouteProfile, durationS: Int, old: Boolean): GoAnswer {
    val slots = window?.slots.orEmpty()
    val now = slots.firstOrNull { it.deltaMin == 0 } ?: return GoAnswer.Unknown(GoAnswer.Unread.Rain)
    strongWarning(warnings, now.departureUtc, now.departureUtc + durationS)?.let { return GoAnswer.Warned(it) }
    // A danger known on a part of the trip is not hidden by what could not be read elsewhere.
    if (now.hasHail) return GoAnswer.No(GoAnswer.Why.Hail)
    if ((now.peakGustKmh ?: 0.0) >= RouteMath.gustHighKmh(profile)) return GoAnswer.No(GoAnswer.Why.Gusts)
    if (!warningsRead) return GoAnswer.Unknown(GoAnswer.Unread.Warnings)
    val rain = now.peakRainMmH
    if (old || rain == null) return GoAnswer.Unknown(GoAnswer.Unread.Rain)
    if (now.gustUnread || now.peakGustKmh == null) return GoAnswer.Unknown(GoAnswer.Unread.Gusts)
    if (now.hailUnread) return GoAnswer.Unknown(GoAnswer.Unread.Hail)
    if (now.incomplete) return GoAnswer.Unknown(GoAnswer.Unread.Rain)
    if (rain < ROAD_DRY_BELOW) return GoAnswer.Dry
    // Only the steps of 5 minutes can tell a departure from the next one.
    if (rain >= WAIT_FROM && window?.byFiveMinutes == true) {
      fun left(i: Int) = slots.getOrNull(i)?.takeIf { !it.incomplete }?.let { it.score / now.score } ?: Double.POSITIVE_INFINITY
      // The best departure alone is looked at, with the ones beside it.
      val best = slots.indices.filter { slots[it].deltaMin >= WAIT_MIN && !slots[it].incomplete }.minByOrNull { slots[it].score }
      if (best != null && left(best) <= WAIT_LEFT && left(best - 1) <= WAIT_BESIDE && (best == slots.lastIndex || left(best + 1) <= WAIT_BESIDE))
        return GoAnswer.Wait(slots[best].deltaMin)
    }
    return GoAnswer.Wet
  }

  /**
   * The departures of the half hour from [leaveUtc] over the [samples] of a route, scored as the site scores them for this answer: a
   * step of 15 minutes counts with both its gust and its hail, the chance of rain with every rain, and each point has its own
   * warnings, which the answer of the server gives by point.
   */
  fun window(samples: List<RouteSample>, profile: RouteProfile, weather: RouteWeatherResponse, leaveUtc: Long): TripWindow {
    val gustHail = weather.gustHailSoonByCell.mapValues { (_, s) -> s.wholeSteps() }
    val read =
      RouteWindow.evaluate(samples, profile, leaveUtc, leaveUtc, RouteWindowMode.SOON, weather.rainSoonByCell, gustHail, weather.hourlyByCell, hailSmallKgM2 = weather.hailSmallKgM2)
    val warnings = weather.samples.associate { it.index to it.warnings }
    val slots =
      read.slots.map { slot ->
        val penalties =
          slot.sampleWeathers.mapIndexed { i, w ->
            val chance = RouteWindow.lookupHourly(weather.hourlyByCell[samples[i].cell005].orEmpty(), w.timeUtc)?.precipProbPct
            val here = warnings[w.index].orEmpty().filter { (it.onsetUtc ?: Long.MIN_VALUE) <= w.timeUtc && w.timeUtc <= (it.endUtc ?: Long.MAX_VALUE) }
            RouteWindow.samplePenalty(profile, w.rainMmH, chance, w.gustKmh, w.hailKgM2, here, weather.hailSmallKgM2)
          }
        TripSlot(
          deltaMin = slot.deltaMin,
          departureUtc = slot.departureUtc,
          score = floor(penalties.sum() / penalties.size * 1000 + 0.5) / 1000,
          incomplete = slot.incomplete,
          peakRainMmH = slot.maxRainMmH,
          peakGustKmh = slot.maxGustKmh,
          hasHail = slot.hasHail,
          hailUnread = slot.sampleWeathers.withIndex().any { (i, w) -> RouteWindow.isHailUnread(gustHail[samples[i].cell005], w.timeUtc) },
          gustUnread = slot.sampleWeathers.any { it.gustKmh == null },
        )
      }
    return TripWindow(slots, read.rainResolution == CriterionResolution.MIN_5)
  }

  /** A step without its gust or without its hail tells neither, nor its rain, as `lookupGustHailStep` of the site. */
  private fun RouteGustHailSeries.wholeSteps(): RouteGustHailSeries {
    val whole = stepEndUtc.indices.map { gustKmh.getOrNull(it) != null && hailKgM2.getOrNull(it) != null }
    fun kept(values: List<Double?>) = whole.mapIndexed { i, ok -> if (ok) values.getOrNull(i) else null }
    return copy(gustKmh = kept(gustKmh), hailKgM2 = kept(hailKgM2), rainMm = kept(rainMm))
  }

  /** The trip the answer is for among the [saved] ones: the first by car, else the first, as on the site. */
  fun tripOf(saved: List<SavedRoute>): SavedRoute? = (saved.firstOrNull { it.profile == RouteProfile.CAR } ?: saved.firstOrNull())?.takeIf { it.samples.size >= 2 }
}
