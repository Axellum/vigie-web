package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.board.HomeBoard

/**
 * The low and the high of a day read in its own hours, where the API does not tell those of its night and its daylight (`night_low`,
 * `day_high`, its ADR 0142): the lowest before noon, the highest from 8:00 to 20:00, as that ADR has it.
 */
internal object DayExtremes {
  /** The hours of the low, then of the high, of the day whose midnight is [start] (UTC seconds). */
  fun lowHours(start: Long): LongRange = start..start + 11 * 3600

  fun highHours(start: Long): LongRange = start + 8 * 3600..start + 20 * 3600

  /**
   * The [days] of an answer that tells none of them (an API from before that ADR), each with those of its own hours in [series]: the list
   * of the days and their curve then write the same, a day never goes without a figure the hours give. As they came otherwise.
   */
  fun filled(days: List<Day>, series: TempHourly?, offsetS: Int): List<Day> {
    if (series == null || series.intervalMinutes != 60 || days.any { it.nightLow != null || it.dayHigh != null }) return days
    return days.map { d ->
      val start = (HomeBoard.dayOf(d.date) ?: return@map d) * 86_400 - offsetS
      d.copy(nightLow = extreme(series, lowHours(start), highest = false), dayHigh = extreme(series, highHours(start), highest = true))
    }
  }

  /** The first of the lowest (highest) known hours of [series] in [hours]; whole when it has them all. Null without any. */
  private fun extreme(series: TempHourly, hours: LongRange, highest: Boolean): TimedTemperature? {
    val inside = series.tempC.withIndex().filter { series.startUtc + it.index * 3600L in hours }
    val known = inside.filter { it.value != null }
    val at = (if (highest) known.maxByOrNull { it.value!! } else known.minByOrNull { it.value!! }) ?: return null
    val whole = known.size == inside.size && series.startUtc <= hours.first && series.startUtc + series.tempC.size * 3600L > hours.last
    return TimedTemperature(at.value!!, series.startUtc + at.index * 3600L, whole)
  }
}
