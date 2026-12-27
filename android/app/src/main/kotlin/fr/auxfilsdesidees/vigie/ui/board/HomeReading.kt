package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.PressureReading
import fr.auxfilsdesidees.vigie.data.RainRate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp

/**
 * What the Accueil says at an instant to come, for its bar of time ([HomeMoment]): each value is the forecast of that instant, from
 * the one answer already read, never a value measured now. The next hour's rain comes from the nowcast, the next hours' from
 * AROME-PI, the 72 hours from `hourly`, then the temperature, the rain and the sky from the series of 14 days, the wind and the
 * chance of rain from `medium_hourly` up to day 7, and after it the strongest wind of the day, said as such. What the answer does
 * not give at that instant is said to be missing. Pure; made once for a read and a minute.
 */
internal class HomeReading(private val p: PointNow, val now: Long) {
  private val hours: Map<Long, HourWeather> = p.hours.associateBy { it.timeUtc }
  private val codes = hourCodes(p, now)
  private val storms = HomeBoard.stormByHour(p, now)
  private val stale = HomeBoard.nowcastStale(p, now)
  private val soon = if (stale) emptyList() else HomeBoard.nowcastBars(p, now).filter { it.known }
  private val soonEnd = soon.lastOrNull()?.let { it.at + it.minutes * 60L } ?: 0L
  private val slices = HomeBoard.rainSlices(if (stale) p.copy(rainSoon = null) else p, now)

  /** Until when the rain is known by less than an hour: the nowcast, then AROME-PI. */
  private val fineEnd = maxOf(soonEnd, p.shortTerm?.let { s -> s.steps.lastOrNull { it.precipitation != null }?.let { it.timeUtc + s.intervalMinutes * 60L } } ?: 0L)

  private val phase = TimeBar.phase(p)

  /** The start of the hour [t] is in, as the answer counts them ([TimeBar.phase]). */
  private fun hourOf(t: Long) = t - Math.floorMod(t - phase, 3600L)

  /** The step of `medium_hourly` nearest to [t], an hour and a half away at most. */
  private fun medium(t: Long): HourWeather? = p.mediumHours.minByOrNull { abs(it.timeUtc - t) }?.takeIf { abs(it.timeUtc - t) <= NEAR_S }

  /** The value of `medium_hourly` at [t]: between the two steps around it, else that of the nearest. */
  private fun medium(t: Long, value: (HourWeather) -> Double?): Double? {
    val a = p.mediumHours.lastOrNull { it.timeUtc <= t }
    val b = p.mediumHours.firstOrNull { it.timeUtc > t }
    val x = a?.let(value)
    val y = b?.let(value)
    if (x == null || y == null || b.timeUtc - a.timeUtc > 2 * NEAR_S) return medium(t)?.let(value)
    return x + (y - x) * (t - a.timeUtc) / (b.timeUtc - a.timeUtc)
  }

  /** The value of an hour at [t]: between its two hours, or that of the hour under way. */
  private fun between(t: Long, value: (Long) -> Double?): Double? {
    val h = hourOf(t)
    val a = value(h) ?: return null
    val b = value(h + 3600) ?: return a
    return a + (b - a) * (t - h) / 3600.0
  }

  private fun far(h: Long): Double? = p.tempHourly?.let { s -> s.tempC.getOrNull(((h - s.startUtc) / (s.intervalMinutes * 60L)).toInt().takeIf { h >= s.startUtc } ?: -1) }

  private fun slice(t: Long) = slices.firstOrNull { it.from <= t && t < it.to }

  /** The rain at [t]: whether it falls (null: not known), its rate where it is known by the minutes, else its amount over the hour. */
  data class Rain(val wet: Boolean?, val rate: Double?, val mm: Double?, val snow: Boolean, val chance: Double?, val chanceOver: Int)

  fun rain(t: Long): Rain {
    val h = hourOf(t)
    val at = hours[h]
    val step = if (at?.rainProbabilityPct == null) medium(t) else null
    val chance = at?.rainProbabilityPct ?: step?.rainProbabilityPct
    val over = if (step != null) 3 else 1
    val s = slice(t)
    // A step of the nowcast has no kind: that of AROME-PI, else of the hour, as the tile of now says it.
    val snow = (s?.kind ?: if (t < soonEnd) HomeBoard.kindAt(p, now, t) else HomeBoard.wmoPrecip(at?.weatherCode ?: codes[h]?.code)) in HomeBoard.SNOWY
    if (s != null && t < fineEnd) return Rain(s.wet, if (s.wet) s.shown else null, null, snow, chance.takeIf { t >= soonEnd }, over)
    val mm = at?.rainMm ?: codes[h]?.mm
    return Rain(mm?.let { it >= 0.1 }, null, mm, snow, chance, over)
  }

  /**
   * The weather code at [t]: that of its hour, set right by the rain where that is known by the minutes, so that the icon never rains
   * over a quarter of an hour the nowcast says dry, nor shines under its shower, nor rains where it snows.
   */
  private fun code(t: Long): Int? {
    val h = hourOf(t)
    val code = hours[h]?.weatherCode ?: codes[h]?.code ?: medium(t)?.weatherCode
    if (t >= fineEnd || code == null || code >= 95) return code
    val r = rain(t)
    val falls = code in 51..86
    return when {
      r.wet == true && (!falls || r.snow != (HomeBoard.wmoPrecip(code) in HomeBoard.SNOWY)) -> {
        (if (r.snow) 71 else 61) + 2 * RainRate.level(r.rate ?: 0.0).ordinal
      }
      r.wet == false && falls -> {
        val clouds = hours[h]?.cloudCoverPct ?: 100.0
        if (clouds >= 85) 3 else if (clouds >= 40) 2 else if (clouds >= 15) 1 else 0
      }
      else -> code
    }
  }

  /** Whether the wind of [t] is only known for its whole day (`daily`), its strongest. */
  fun windOfDay(t: Long): Boolean = hours[hourOf(t)]?.windKmh == null && medium(t)?.windKmh == null

  /** The day of `daily` that holds [t]. */
  private fun dayAt(t: Long) = HomeBoard.isoDay(HomeBoard.localDay(t, p.utcOffsetS)).let { iso -> p.days.firstOrNull { it.date.take(10) == iso } }

  private fun isDay(t: Long): Boolean? = hours[hourOf(t)]?.isDay ?: if (p.lat != null && p.lon != null) HomeBoard.sunUp(p.lat, p.lon, t) else medium(t)?.isDay

  /** The icon of the block of the weather at [t], for the column of that hour. */
  fun icon(t: Long): String? = HomeBoard.atNight(HomeBoard.wmoKind(code(t)), isDay(t))

  /** The pressure at [t]: read before now, between two readings, then the forecast. */
  private fun pressure(t: Long): Double? {
    if (t <= now) {
      val before = p.pressureHistory.lastOrNull { it.timeUtc <= t }
      val after = p.pressureHistory.firstOrNull { it.timeUtc >= t }
      if (before != null && after != null && after.timeUtc - before.timeUtc <= 3 * 3600) {
        val gap = after.timeUtc - before.timeUtc
        return if (gap == 0L) before.hpa else before.hpa + (after.hpa - before.hpa) * (t - before.timeUtc) / gap
      }
      listOfNotNull(before, after).minByOrNull { kotlin.math.abs(it.timeUtc - t) }?.takeIf { kotlin.math.abs(it.timeUtc - t) < 3600 }?.let { return it.hpa }
    }
    return between(t) { hours[it]?.pressureHpa } ?: medium(t) { it.pressureHpa }
  }

  /** The pressure said at [t] and that of 3 hours before, for its trend: also where the forecast has a step every 3 hours. */
  private fun pressures(t: Long): List<PressureReading> = listOf(t - 3 * 3600, t).mapNotNull { at -> pressure(at)?.let { PressureReading(at, it) } }

  /** The place as if [t] were now, for the blocks that draw now: only the values of that instant, the others null. */
  fun pointAt(t: Long): PointNow {
    val h = hourOf(t)
    val at = hours[h]
    val step = if (at?.windKmh == null) medium(t) else null
    val day = dayAt(t)
    val whole = windOfDay(t)
    val code = code(t)
    // Its start as [HomeBoard.currentHours] looks for it, also where the hours start at half past.
    val stead = (at ?: HourWeather(h, null, null, null, null, null, code, null)).copy(timeUtc = maxOf(h, t - Math.floorMod(t, 3600L)), isDay = isDay(t), gustKmh = null)
    val dry = at?.tempC?.let { c -> at.dewPointC?.let { d -> humidity(c, d) } } ?: medium(t) { it.tempC }?.let { c -> medium(t) { it.dewPointC }?.let { d -> humidity(c, d) } }
    return p.copy(
      tempC = between(t) { hours[it]?.tempC ?: far(it) } ?: medium(t) { it.tempC },
      feelsLikeC = between(t) { hours[it]?.feelsLikeC } ?: medium(t) { it.feelsLikeC },
      windKmh = if (whole) day?.windMaxKmh else between(t) { hours[it]?.windKmh } ?: medium(t) { it.windKmh },
      gustKmh = if (whole) day?.gustMax else at?.gustKmh ?: medium(t) { it.gustKmh },
      windDeg = if (whole) day?.windDeg else at?.windDeg ?: step?.windDeg,
      weatherCode = code,
      humidityPct = dry,
      pressureHpa = pressure(t),
      uvIndex = at?.uvIndex,
      aqiEu = p.airHours[h] ?: p.airHours.entries.firstOrNull { it.key <= t && t < it.key + 3600 }?.value,
      days = listOfNotNull(day),
      hours = listOf(stead),
      pressureHistory = pressures(t),
      shortTerm = null,
      rainSoon = null,
      measuredFog = null,
    )
  }

  /**
   * The gauges of [at] ([pointAt] of [t]), as many as now and in the same places: one the forecast does not give there says so, its
   * level not a number ([HomeBoard.Gauge.level]), rather than keep the value of now.
   */
  fun gauges(at: PointNow, t: Long): List<HomeBoard.Gauge> {
    val then = HomeBoard.gauges(at, t).associateBy { it.kind }
    val none = Lang.pick("pas de prévision", "no forecast")
    return HomeBoard.gauges(p, now).map { g ->
      val x = then[g.kind] ?: return@map HomeBoard.Gauge(g.kind, "–", "", none, "t2", Double.NaN)
      if (g.kind == HomeBoard.GaugeKind.Wind && windOfDay(t)) x.copy(sub = Lang.pick("max du jour", "day’s highest")) else x
    }
  }

  private fun chanceWords(r: Rain): String {
    val pct = "${HomeBoard.fmt(r.chance)}${if (Lang.en) "" else "\u00A0"}%"
    val over = if (r.chanceOver > 1) Lang.pick(" sur ${r.chanceOver}\u00A0h", " over ${r.chanceOver}\u00A0h") else ""
    return Lang.pick("risque de pluie $pct$over", "chance of rain $pct$over")
  }

  /** « à 10 h 15 », « demain à 15 h », « mar à 12 h »: short enough for one line, so that the tile keeps its height as the bar runs. */
  private fun whenWords(t: Long): String {
    val key = HomeBoard.localDay(t, p.utcOffsetS)
    val day = if (key - HomeBoard.localDay(now, p.utcOffsetS) < 2) HomeBoard.dayWord(t, now, p.utcOffsetS, false) else HomeBoard.dayName(key).let { if (Lang.en) it else it.lowercase(Locale.FRENCH) }
    return (if (day.isEmpty()) "" else "$day ") + Lang.pick("à ", "at ") + HomeBoard.hm(t, p.utcOffsetS)
  }

  /** The tile of the rain at [t]: its words, the bars around it, the one of [t] among them, and the level of the storm of its hour. */
  data class RainAt(val tile: HomeBoard.RainTile, val chosen: Int, val storm: Int)

  fun rainTile(t: Long): RainAt {
    val r = rain(t)
    val at = whenWords(t)
    val storm = HomeBoard.stormLevel(storms, hourOf(t), hourOf(t) + 3600)
    val what = if (r.snow) Lang.pick("Neige", "Snow") else Lang.pick("Pluie", "Rain")
    val head =
      when {
        storm >= 2 -> Lang.pick("Orage probable $at", "Storm likely $at")
        storm == 1 -> Lang.pick("Orage possible $at", "Storm possible $at")
        r.wet == true ->
          HomeBoard.intensity(r.rate ?: r.mm ?: 0.0).let { force -> Lang.pick("$what $force $at", "${force.replaceFirstChar { it.uppercase() }} ${what.lowercase(Locale.ROOT)} $at") }
        r.wet == false -> Lang.pick("Pas de pluie $at", "No rain $at")
        else -> Lang.pick("Pluie : pas de prévision $at", "Rain: no forecast $at")
      }
    val chance = r.chance?.let { chanceWords(r) }
    val sub =
      when {
        r.wet == true && r.rate != null -> rateText(r.rate)
        r.wet == true -> Lang.pick("${HomeBoard.mmText(r.mm ?: 0.0)} dans l’heure", "${HomeBoard.mmText(r.mm ?: 0.0)} within the hour")
        t < soonEnd -> Lang.pick("prévision par ${soon[0].minutes}\u00A0minutes", "forecast by ${soon[0].minutes}\u00A0minutes")
        else -> chance ?: Lang.pick("prévision", "forecast")
      }
    val bars = if (t < soonEnd) soon else around(t, if (t < fineEnd) 900L else 3600L)
    val marks = if (bars.isEmpty()) emptyList() else listOf(0, (bars.size - 1) / 2, bars.size - 1).distinct().map { HomeBoard.hm(bars[it].at, p.utcOffsetS) }
    return RainAt(HomeBoard.RainTile(head, sub, bars, marks), bars.indexOfLast { it.at <= t }, storm)
  }

  /** The bars around [t], 13 of [step] seconds, each the mean rain of its whole time: never before the one under way, never past the last known. */
  private fun around(t: Long, step: Long): List<HomeBoard.Bar> {
    val under = now - Math.floorMod(now - phase, step)
    val from = maxOf(under, t - Math.floorMod(t - phase, step) - 6 * step)
    return (0 until 13).mapNotNull { i ->
      val a = from + i * step
      val mine = slices.mapNotNull { s -> (minOf(s.to, a + step) - maxOf(s.from, a)).takeIf { it > 0 }?.let { s.shown to it } }
      if (mine.isEmpty()) return@mapNotNull null
      HomeBoard.Bar(mine.sumOf { (r, d) -> r * d } / mine.sumOf { it.second }, (step / 60).toInt(), true, a)
    }
  }

  private fun rateText(r: Double): String = "${HomeBoard.fmt(r, if (r < 10) 1 else 0)}\u00A0mm/h"

  companion object {
    /** How far a step of 3 hours may be from the instant it says, in seconds. */
    const val NEAR_S = 5400L

    /** The relative humidity in % of an air at [t] °C whose dew point is [dew] (Magnus, the coefficients of Alduchov and Eskridge). */
    fun humidity(t: Double, dew: Double): Double {
      fun e(c: Double) = exp(17.625 * c / (243.04 + c))
      return (100 * e(dew) / e(t)).coerceIn(0.0, 100.0)
    }
  }
}
