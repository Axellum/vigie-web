package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard

/** What the page of a day says of its rain, drawn apart from the screen: the rain the radar sees goes before the forecast. */
object DayRain {
  /** The rate the radar sees now, mm/h, when [hourUtc] is the hour under way at [now]; null without rain seen, or an image too old at [wall]. */
  fun seen(p: PointNow, hourUtc: Long, now: Long, wall: Long): Double? =
    p.rainSoon?.takeIf { it.measuredNow(wall) == true && hourUtc <= now && now < hourUtc + 3600 }?.radarRate

  /** The hour as it is read: under the rain seen, by the rule of the strips of the Accueil ([codeUnderRain]). */
  fun read(h: FriseHour, seen: Double?, code: Int?): FriseHour =
    if (seen == null) h else h.copy(weather = h.weather?.let { it.copy(weatherCode = codeUnderRain(it.weatherCode, it.rainMm, code)) })

  /**
   * The weather code of the hour under way while the radar sees rain, [code] being the weather of now: this one when it is wet, unless
   * the hour is forecast with a storm, with snow or what freezes, or with a rain of its own and its amount ([mm]). One rule for the
   * Accueil and for the page of a day, which said two different things of a storm forecast under a light rain.
   */
  fun codeUnderRain(forecast: Int?, mm: Double?, code: Int?): Int? {
    val own = forecast ?: 0
    val kept = strong(own) || (own >= 51 && (mm ?: 0.0) >= HomeBoard.WET_HOUR_MM)
    return if (code == null || code < 51 || kept) forecast else code
  }

  /** Whether [day] is given with rain or snow, whatever its hours say (the site's rule). */
  fun falls(day: Day): Boolean = HomeBoard.wetDay(day.rainMm) || (day.snowfallCm ?: 0.0) > 0

  private val FREEZING = setOf(56, 57, 66, 67)

  /** Whether [code] is snow, what freezes or a storm: worth more than a plain rain. */
  private fun strong(code: Int): Boolean = code in FREEZING || HomeBoard.wmoPrecip(code) == "snow" || code >= 95

  /** Whether [day], dry by its amount and its chance, is drawn all the same with snow, what freezes or a storm: it is not said dry. */
  fun kept(day: Day): Boolean {
    val code = day.code ?: return false
    return strong(code) && HomeBoard.dayRain(0.0, day.rainProbabilityPct) == HomeBoard.RainWord.Dry
  }

  /** Whether the whole frise is said dry: each of its hours is, [day] has nothing that falls and is not likelier wet than dry, and no rain is seen. */
  fun dry(hours: List<FriseHour>, day: Day?, seen: Boolean): Boolean =
    !seen &&
      HomeBoard.dayRain(0.0, day?.rainProbabilityPct) == HomeBoard.RainWord.Dry &&
      (day == null || (!falls(day) && !kept(day))) &&
      hours.all { HomeBoard.hourRain(it.weather?.rainMm, it.weather?.rainProbabilityPct) == HomeBoard.RainWord.Dry }
}
