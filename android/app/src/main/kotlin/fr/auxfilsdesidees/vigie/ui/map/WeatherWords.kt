package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.MapWeather
import fr.auxfilsdesidees.vigie.data.Moment
import fr.auxfilsdesidees.vigie.data.SeaMap
import fr.auxfilsdesidees.vigie.data.WindPoint
import fr.auxfilsdesidees.vigie.data.WindUnit
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.Words
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The words of the map's weather layers, as the site's (`wind.*` and `radar.*` of `src/lib/i18n.ts`), with the app's
 * times (« 15 h 42 »). Pure: tested on the JVM.
 */
internal object WeatherWords {
  private const val NBSP = ' '

  /** « Bouée Gascogne », the station's name, or « Station de Météo-France » for one the API does not name. */
  fun windName(p: WindPoint): String =
    if (p.buoy) listOfNotNull(Lang.pick("Bouée", "Buoy"), p.name).joinToString(" ")
    else p.name ?: Lang.pick("Station de Météo-France", "Météo-France station")

  /** A speed in the [unit] chosen: « 26 km/h », « 14 nœuds » (« 14 knots » in English). */
  fun speed(kmh: Double, unit: WindUnit): String = "${MapWeather.windValue(kmh, unit)}$NBSP${unitName(unit)}"

  /** The name of a unit, as on its button: « km/h », « nœuds » (« knots » in English). */
  fun unitName(unit: WindUnit): String = if (unit == WindUnit.Kn) Lang.pick("nœuds", "knots") else unit.label

  /** The lines under the name of a badge touched: the wind, the gusts in the [unit] chosen, what measured it and when. */
  fun windLines(p: WindPoint, offsetS: Int, unit: WindUnit = WindUnit.Kmh): List<String> {
    val time = Words.clock(p.measured, offsetS)
    return listOfNotNull(
      if (p.fromDeg == null) Lang.pick("Vent ${speed(p.kmh, unit)}, sans direction", "Wind ${speed(p.kmh, unit)}, no direction")
      else Lang.pick("Vent ${speed(p.kmh, unit)} ${Words.windFrom(p.fromDeg)}", "Wind ${speed(p.kmh, unit)} ${Words.windFrom(p.fromDeg)}"),
      p.gustKmh?.let { Lang.pick("Rafales ${speed(it, unit)}", "Gusts ${speed(it, unit)}") },
      when {
        p.buoy -> Lang.pick("Bouée au large · mesure de $time", "Offshore buoy · read at $time")
        p.altM != null -> Lang.pick("Station à ${p.altM}${NBSP}m · mesure de $time", "Station at ${p.altM}${NBSP}m · read at $time")
        else -> Lang.pick("Station · mesure de $time", "Station · read at $time")
      },
    )
  }

  /** A rain rate of the legend: « 0,1 », « 2 », « 64 ». */
  fun rate(mmH: Double): String = SeaMap.number(mmH, 1)

  /** How far ahead a forecast image of the rain is, as the site writes it: « +15 min », and how far the nowcast reaches, « +90 min ». */
  fun lead(minutes: Int): String = "+$minutes${NBSP}min"

  /** The marks under the radar's legend: the first class, about each step of the scale, and the last. */
  fun radarMarks(classes: Int): List<Int> = listOf(0, 2, 5, classes - 1).filter { it in 0 until classes }.distinct()

  /** The figures under the wind's legend, in the [unit] chosen: the limits of its seven colours. */
  fun windMarks(unit: WindUnit): List<Int> = WindScale.STEPS.map { MapWeather.windValue(it.toDouble(), unit) }

  /** The wind's legend for a screen reader: « Vitesse moyenne du vent en nœuds : moins de 11, 11 à 16, … 32 et plus. ». */
  fun windLegend(unit: WindUnit): String {
    val m = windMarks(unit)
    val steps = m.zipWithNext { a, b -> Lang.pick("$a à $b", "$a to $b") }
    return Lang.pick(
      "Vitesse moyenne du vent en ${unitName(unit)} : moins de ${m.first()}, ${steps.joinToString(", ")}, ${m.last()} et plus.",
      "Mean wind speed in ${unitName(unit)}: under ${m.first()}, ${steps.joinToString(", ")}, ${m.last()} and above.",
    )
  }

  private val SHORT_DAY = DateTimeFormatter.ofPattern("EEE d", Locale.FRENCH)
  private val SHORT_DAY_EN = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)

  /**
   * A moment of the towns' bar, at the phone's clock ([offsetS], seconds east of UTC), as the site's `MomentBar`: « Maintenant »,
   * « 18 h », « Demain 8 h », « lun. 30 ».
   */
  fun moment(m: Moment, nowS: Long, offsetS: Int): String =
    when (m) {
      Moment.Now -> Lang.pick("Maintenant", "Now")
      is Moment.Hour -> hour(Math.floorMod(m.t + offsetS, 86_400L) / 3600)
      is Moment.Local -> Lang.pick("Demain ${hour(m.hour.toLong())}", "Tomorrow ${hour(m.hour.toLong())}")
      is Moment.Day -> LocalDate.ofEpochDay(Math.floorDiv(nowS + offsetS, 86_400L) + m.days).format(Lang.pick(SHORT_DAY, SHORT_DAY_EN))
    }

  private fun hour(h: Long) = if (Lang.en) "${h.toString().padStart(2, '0')}:00" else "$h${NBSP}h"

  /** A strength of the forecast wind's scale in the [unit] chosen: « 39 km/h et plus », « 21 nœuds et plus ». */
  fun flowStrong(kmh: Int, unit: WindUnit = WindUnit.Kmh): String =
    Lang.pick("${speed(kmh.toDouble(), unit)} et plus", "${speed(kmh.toDouble(), unit)} and above")

  /** The layers of Météo-France shown, for one credit: « Radar de pluie, vent mesuré et vent prévu »; null for none. */
  fun meteoFranceLayers(rain: Boolean, wind: Boolean, flow: Boolean): String? {
    val names =
      listOfNotNull(
        Lang.pick("radar de pluie", "rain radar").takeIf { rain },
        Lang.pick("vent mesuré", "measured wind").takeIf { wind },
        Lang.pick("vent prévu", "forecast wind").takeIf { flow },
      )
    if (names.isEmpty()) return null
    val and = Lang.pick(" et ", " and ")
    val text = if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + and + names.last()
    return text.replaceFirstChar { it.uppercaseChar() }
  }
}
