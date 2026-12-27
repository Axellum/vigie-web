package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SpotHours
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import kotlin.math.PI
import kotlin.math.cos

/** One hour column of the frise: the weather of the hour (null while the API does not serve it), night or day, verdicts. */
data class FriseHour(
  val timeUtc: Long,
  val weather: HourWeather?,
  val night: Boolean,
  /** Activity id → verdict of the hour; null when unknown or at night (no verdict is shown at night). */
  val verdicts: Map<String, String?>,
)

/**
 * The frise of a day, on the « Heures » tab and the page of a day: 24 hours from now for today (the API serves no hour gone by, so a
 * day begun would open on empty columns, nearly all of them in the evening), from midnight to midnight for the days after it. Pure
 * functions, tested on the JVM; times in UTC seconds, [offsetS] = the place's offset, a day = days since 1970 at the place.
 */
object Frise {
  const val HOURS = 24

  /** The most days a page of a day goes through, today included: what `daily` gives. */
  const val DAYS = 14

  /** The three activity rows of the frise, in the prototype's order. */
  val ACTIVITIES = listOf("surf", "boat", "shore_fishing")

  /** The start of the hour [t] is in, round at the place: where the offset has half hours, the API serves its hours at half past in UTC. */
  private fun hourFloor(t: Long, offsetS: Int): Long = t - Math.floorMod(t + offsetS, 3600L)

  private fun dayKey(t: Long, offsetS: Int): Long = Words.dayKey(t, offsetS)

  /** The days that can be opened: today, then each following day of `daily` or of `hourly`, up to the first one missing. */
  fun days(point: PointNow, nowUtc: Long): List<Long> {
    val today = dayKey(nowUtc, point.utcOffsetS)
    val served = point.days.mapNotNullTo(HashSet()) { HomeBoard.dayOf(it.date) }
    point.hours.mapTo(served) { dayKey(it.timeUtc, point.utcOffsetS) }
    return (today until today + DAYS).takeWhile { it == today || it in served }
  }

  /** The first hour of the frise of [day]: the hour under way for today, else midnight at the place. */
  fun start(day: Long, nowUtc: Long, offsetS: Int): Long =
    if (day <= dayKey(nowUtc, offsetS)) hourFloor(nowUtc, offsetS) else day * 86_400L - offsetS

  /**
   * The hour the frise of [day] opens on: [askedUtc] when its window has it, else the hour under way for today and noon for another
   * day. Always one of the window's 24.
   */
  fun cursor(day: Long, askedUtc: Long?, nowUtc: Long, offsetS: Int): Long {
    val start = start(day, nowUtc, offsetS)
    val end = start + HOURS * 3600L
    if (askedUtc != null && askedUtc in start until end) return start + (askedUtc - start) / 3600L * 3600L
    return if (day <= dayKey(nowUtc, offsetS)) start else start + 12 * 3600L
  }

  /**
   * The day whose frise shows the instant [t] of the bar of time (null: now, today): [held], the one on screen, as long as its window
   * has it, so that a finger that goes past midnight on the frise of today does not change it for another; else the day [t] is in.
   */
  fun dayOf(t: Long?, held: Long?, nowUtc: Long, offsetS: Int): Long {
    val today = dayKey(nowUtc, offsetS)
    if (t == null) return today
    if (held != null && held >= today && t - start(held, nowUtc, offsetS) in 0 until HOURS * 3600L) return held
    return dayKey(t, offsetS)
  }

  /** The hour to open [day] on, from the hour [fromUtc] read on another day: the same hour of the day, else [cursor]'s. */
  fun sameHour(day: Long, fromUtc: Long, nowUtc: Long, offsetS: Int): Long =
    cursor(day, fromUtc + (day - dayKey(fromUtc, offsetS)) * 86_400L, nowUtc, offsetS)

  /**
   * Every hour served, by its start: `hourly` (72 hours, everything), then the series of 14 days (the temperature, the rain, the
   * weather code, the clouds), which have no wind, no gust, no chance of rain and no feeling: those stay null, never spread from the
   * figure of the day. Day or night there is the sun's at the place.
   */
  fun hourly(point: PointNow): Map<Long, HourWeather> {
    val out = HashMap<Long, HourWeather>()
    point.hours.associateByTo(out) { it.timeUtc }
    fun <T> byHour(startUtc: Long, minutes: Int, values: List<T?>): Map<Long, T> =
      if (minutes != 60) emptyMap()
      else values.mapIndexedNotNull { i, v -> v?.let { startUtc + i * 3600L to it } }.toMap()
    val temps = point.tempHourly?.let { byHour(it.startUtc, it.intervalMinutes, it.tempC) }.orEmpty()
    val rains = point.rainHourly?.let { byHour(it.startUtc, it.intervalMinutes, it.mmPerStep) }.orEmpty()
    val codes = point.codeHourly?.let { byHour(it.startUtc, it.intervalMinutes, it.code) }.orEmpty()
    for (t in temps.keys + rains.keys + codes.keys) {
      if (t in out) continue
      val lat = point.lat
      val lon = point.lon
      out[t] =
        HourWeather(
          timeUtc = t,
          tempC = temps[t],
          rainMm = rains[t],
          windKmh = null,
          gustKmh = null,
          windDeg = null,
          weatherCode = codes[t],
          isDay = if (lat != null && lon != null) HomeBoard.sunUp(lat, lon, t + 1800) else null,
        )
    }
    return out
  }

  /** The 24 hours from [startUtc], with what the API served for each (nothing invented for an hour it did not serve). */
  fun window(startUtc: Long, point: PointNow, spot: SpotHours?): List<FriseHour> = window(startUtc, hourly(point), spot)

  /** [window] from the hours of [hourly], worked out once for all the days of a page. */
  fun window(startUtc: Long, weather: Map<Long, HourWeather>, spot: SpotHours?): List<FriseHour> {
    val verdicts = spot?.activities.orEmpty().mapValues { (_, hours) -> hours.associateBy { it.timeUtc } }
    return (0 until HOURS).map { i ->
      val t = startUtc + i * 3600L
      val w = weather[t]
      val daylight = verdicts.values.firstNotNullOfOrNull { it[t]?.daylight }
      val night = w?.isDay?.not() ?: (daylight == false)
      FriseHour(
        timeUtc = t,
        weather = w,
        night = night,
        verdicts = ACTIVITIES.associateWith { id -> verdicts[id]?.get(t)?.takeIf { it.daylight != false }?.verdict },
      )
    }
  }

  /**
   * The lowest and the highest of [day], midnight to midnight, when each of its hours is served: what the curve of its frise draws, so
   * that the band over it never says another figure; null else (today, the last days), where the figures of `daily` stand.
   */
  fun extremes(day: Long, weather: Map<Long, HourWeather>, nowUtc: Long, offsetS: Int): Pair<Double, Double>? {
    if (day <= dayKey(nowUtc, offsetS)) return null
    val start = start(day, nowUtc, offsetS)
    val temps = (0 until HOURS).map { weather[start + it * 3600L]?.tempC ?: return null }
    return temps.min() to temps.max()
  }

  /** Whether each of [hours] has its wind and its gust: else the wind of the day is said too, or a stronger one would be kept silent. */
  fun windWhole(hours: List<FriseHour>): Boolean = hours.all { it.weather?.windKmh != null && it.weather.gustKmh != null }

  /** Whether the sea of [spot] (its verdicts or its tide) says anything of the 24 hours from [startUtc]. */
  fun seaCovers(startUtc: Long, spot: SpotHours): Boolean {
    val hours = startUtc until startUtc + HOURS * 3600L
    return spot.activities.values.any { l -> l.any { it.timeUtc in hours } } || spot.tide.any { it.timeUtc in hours }
  }

  /** Tide height at [t] between two extremes (half cosine, as the prototype and the site); null outside the extremes. */
  fun tideHeight(extremes: List<TideExtreme>, t: Long): Double? {
    for (i in 0 until extremes.size - 1) {
      val a = extremes[i]
      val b = extremes[i + 1]
      if (t >= a.timeUtc && t <= b.timeUtc) {
        val k = (t - a.timeUtc).toDouble() / (b.timeUtc - a.timeUtc).coerceAtLeast(1)
        return (a.heightM + b.heightM) / 2 + (a.heightM - b.heightM) / 2 * cos(PI * k)
      }
    }
    return null
  }

  /** The first high or low water after [t]. */
  fun nextExtreme(extremes: List<TideExtreme>, t: Long): TideExtreme? = extremes.firstOrNull { it.timeUtc > t }

  /** Whole hours from the current hour to [t]: 0 = now. */
  fun hoursFromNow(t: Long, nowUtc: Long, offsetS: Int): Long = Math.floorDiv(t - hourFloor(nowUtc, offsetS), 3600L)

  /** The « now » of the frise ([utc]) and what the frise is worked out again on ([key]: its hour and the place's day). */
  data class Now(val utc: Long, val key: Pair<Long, Long>)

  /**
   * The « now » of the frise: the phone's clock [wallNowUtc], as the Accueil's, so that a copy read hours ago starts at the
   * hour it is, not at the hour of its read; never before the read ([PointNow.serverUtc]), whose hours a phone behind it
   * would otherwise open on. The frise is worked out again when the hour turns and when the place's day does, not each
   * minute.
   */
  fun now(wallNowUtc: Long, point: PointNow): Now {
    val utc = maxOf(wallNowUtc, point.serverUtc)
    return Now(utc, Math.floorDiv(utc + point.utcOffsetS, 3600L) to dayKey(utc, point.utcOffsetS))
  }

  /**
   * Day or night in the sky icon at the head of the frise, at [nowUtc]: what the API served for the first hour (the
   * weather's `is_day`, else the spot's daylight), else the sun at the place, as the Accueil ([HomeBoard.now]). A phone
   * past the hours served gets the sky of its hour, not a day icon at night; with no place to work the sun out, day.
   */
  fun isDay(first: FriseHour, point: PointNow, spot: SpotHours?, nowUtc: Long): Boolean {
    val served =
      first.weather?.isDay
        ?: spot?.activities?.values?.firstNotNullOfOrNull { hours -> hours.firstOrNull { it.timeUtc == first.timeUtc }?.daylight }
    val lat = point.lat
    val lon = point.lon
    return served ?: if (lat != null && lon != null) HomeBoard.sunUp(lat, lon, nowUtc) else true
  }
}
