package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AppSettings
import fr.auxfilsdesidees.vigie.data.HeightUnit
import fr.auxfilsdesidees.vigie.data.TempUnit
import fr.auxfilsdesidees.vigie.data.WindUnit
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard

/**
 * The units the figures are written in (« Avancé », in the settings). Every value stays in km/h, °C and metres in the app, where the
 * colours, the thresholds and the words are decided: only what is written goes through here, as in the Home Assistant card.
 */
object Units {
  private const val NBSP = '\u00A0'

  @Volatile var wind: WindUnit = WindUnit.Kmh
    private set

  @Volatile var temp: TempUnit = TempUnit.C
    private set

  @Volatile var height: HeightUnit = HeightUnit.M
    private set

  fun follow(s: AppSettings) {
    wind = s.wind
    temp = s.temp
    height = s.height
  }

  /** « 13° »: a temperature of [c] °C. */
  fun deg(c: Double?, digits: Int = 0): String = "${HomeBoard.fmt(c?.let(temp::of), digits)}°"

  /** « 1,2° »: a difference of [c] °C. */
  fun gap(c: Double, digits: Int = 0): String = "${HomeBoard.fmt(temp.gapOf(c), digits)}°"

  /** « °C »: the unit of a column of temperatures. */
  fun tempUnit(): String = temp.label

  /** « 28 »: a speed of [kmh] km/h without its unit. */
  fun windFigure(kmh: Double?, unit: WindUnit = wind, digits: Int = 0): String = HomeBoard.fmt(kmh?.let(unit::of), digits)

  /** « km/h », « nd » (« kn » in English), « m/s », « mph ». */
  fun windUnit(unit: WindUnit = wind): String = if (unit == WindUnit.Kn) Lang.pick("nd", "kn") else unit.label

  /** « 28 km/h ». */
  fun speed(kmh: Double, unit: WindUnit = wind, digits: Int = 0): String = "${windFigure(kmh, unit, digits)}$NBSP${windUnit(unit)}"

  /** [text] with its speeds in one piece: a line may break after the « / » of « km/h ». */
  fun unbroken(text: String): String = WindUnit.entries.fold(text) { t, u -> t.replace(u.label, u.label.replace("/", "/\u2060")) }

  /** « 1,8 »: a height of the sea of [m] metres (its waves, its swell, its tide) without its unit; feet have a decimal less. */
  fun seaFigure(m: Double, digits: Int = 1): String = HomeBoard.fmt(height.of(m), if (height == HeightUnit.M) digits else maxOf(0, digits - 1))

  /** « m », « ft ». */
  fun seaUnit(): String = height.label

  /** « 1,8 m ». */
  fun sea(m: Double, digits: Int = 1): String = "${seaFigure(m, digits)}$NBSP${seaUnit()}"

  /** « 1,2 m », « 3,9 ft »: a level of the tide, whose decimal is kept in feet too. */
  fun tide(m: Double): String = "${HomeBoard.fmt(height.of(m), 1)}$NBSP${seaUnit()}"

  /** What tells apart two pictures of the same reading in other units: nothing in km/h, °C and metres, whose keys are those of before. */
  fun mark(): String = if (wind == WindUnit.Kmh && temp == TempUnit.C && height == HeightUnit.M) "" else "${wind.key}-${temp.key}-${height.key}:"
}
