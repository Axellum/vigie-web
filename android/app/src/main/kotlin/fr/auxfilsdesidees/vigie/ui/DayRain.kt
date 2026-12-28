package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard

/** What the page of a day says of its rain, drawn apart from the screen: the rain the radar sees goes before the forecast. */
object DayRain {
  /** The rate the radar sees now, mm/h, when [hourUtc] is the hour under way at [now]; null without rain seen, or an image too old at [wall]. */
  fun seen(p: PointNow, hourUtc: Long, now: Long, wall: Long): Double? =
    p.rainSoon?.takeIf { it.measuredNow(wall) == true && hourUtc <= now && now < hourUtc + 3600 }?.radarRate

  /** The hour as it is read: under the rain seen, one forecast without an amount takes the weather of now when that is a wet one. */
  fun read(h: FriseHour, seen: Double?, code: Int?): FriseHour =
    if (seen == null || code == null || code < 51 || (h.weather?.rainMm ?: 0.0) >= HomeBoard.WET_HOUR_MM) h
    else h.copy(weather = h.weather?.copy(weatherCode = code))

  /** Whether [day] is given with rain or snow, whatever its hours say (the site's rule). */
  fun falls(day: Day): Boolean = HomeBoard.wetDay(day.rainMm) || (day.snowfallCm ?: 0.0) > 0

  private val FREEZING = setOf(56, 57, 66, 67)

  /** Whether [day], dry by its amount and its chance, is drawn all the same with snow, what freezes or a storm: it is not said dry. */
  fun kept(day: Day): Boolean {
    val code = day.code ?: return false
    return (code in FREEZING || HomeBoard.wmoPrecip(code) == "snow" || code >= 95) && HomeBoard.dayRain(0.0, day.rainProbabilityPct) == HomeBoard.RainWord.Dry
  }

  /** Whether the whole frise is said dry: each of its hours is, [day] has nothing that falls and is not likelier wet than dry, and no rain is seen. */
  fun dry(hours: List<FriseHour>, day: Day?, seen: Boolean): Boolean =
    !seen &&
      HomeBoard.dayRain(0.0, day?.rainProbabilityPct) == HomeBoard.RainWord.Dry &&
      (day == null || (!falls(day) && !kept(day))) &&
      hours.all { HomeBoard.hourRain(it.weather?.rainMm, it.weather?.rainProbabilityPct) == HomeBoard.RainWord.Dry }
}
