package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.CoverFigure
import fr.auxfilsdesidees.vigie.ui.CoverWeather
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words

/**
 * What the cover of a beach says, at the hour chosen on its ribbon ([Beach], `at`): the figures of the tiles, not said again under it
 * ([SeaBoard.tiles], `cover`). One that is not known leaves its room to the next.
 */
internal object SeaCover {
  private const val NBSP = '\u00A0'

  /** « 11° », « Couvert », « ressenti 3° · eau 14° »; [future]: another hour than now, without the felt air, known for now alone. */
  fun weather(b: Beach, at: Long, future: Boolean): CoverWeather {
    val air = SeaScene.airAt(b, at)
    val temp = if (future) air?.tempC else b.weather?.tempC ?: air?.tempC
    val code = SeaScene.codeAt(b, at, future)
    val day = !SeaScene.nightAt(b, at)
    val felt = b.weather?.feelsLikeC?.takeUnless { future }?.let { Lang.pick("ressenti ${Units.deg(it)}", "feels like ${Units.deg(it)}") to false }
    val water = b.waterC?.let { Lang.pick("eau ${Units.deg(it)}", "water ${Units.deg(it)}") to true }
    val under = if (felt != null && water != null) listOf(felt, " · " to false, water) else listOfNotNull(felt, water)
    return CoverWeather(temp?.let { Units.deg(it) }, HomeBoard.wmoKind(code)?.let { HomeBoard.atNight(it, day) }, Words.weatherAt(code, day), under)
  }

  /** The waves, the wind and the next turn of the tide; the rain of the hour where one of them is not known. */
  fun figures(b: Beach, at: Long, offsetS: Int): List<CoverFigure> = listOfNotNull(waves(b, at), wind(b, at), tide(b, at, offsetS), rain(b, at)).take(3)

  /** « Mer très forte », « 4,9 m », « toutes les 11 s ». */
  private fun waves(b: Beach, at: Long): CoverFigure? {
    val sea = SeaScene.seaAt(b, at)
    val m = sea?.waveM ?: return null
    val state = SeaBoard.seaState(m)
    return CoverFigure(
      Lang.pick("Mer $state", "${state.replaceFirstChar { it.uppercase() }} sea"),
      Units.sea(m),
      sea.wavePeriodS?.let { Lang.pick("toutes les ${HomeBoard.fmt(it)}${NBSP}s", "every ${HomeBoard.fmt(it)}${NBSP}s") },
      deg = sea.waveFromDeg,
    )
  }

  /** « Vent de mer », « 26 km/h », « rafales 55 ». */
  private fun wind(b: Beach, at: Long): CoverFigure? {
    val v = SeaScene.windAt(b, at) ?: return null
    val sea = SeaScene.seaAt(b, at)?.takeIf { it.windKmh != null }
    val key =
      when (sea?.windRelative?.replace('-', '_')) {
        "onshore" -> Lang.pick("Vent de mer", "Onshore wind")
        "offshore" -> Lang.pick("Vent de terre", "Offshore wind")
        "cross_shore" -> Lang.pick("Vent latéral", "Cross-shore wind")
        else -> Lang.pick("Vent", "Wind")
      }
    return CoverFigure(
      key,
      Units.speed(v),
      SeaScene.gustAt(b, at)?.let { Lang.pick("rafales ${Units.windFigure(it)}", "gusts ${Units.windFigure(it)}") },
      tone = WindScale.tileTone(v),
      deg = if (sea != null) sea.windFromDeg else SeaScene.airAt(b, at)?.windFromDeg,
    )
  }

  /** « Pleine mer », « 10 h 17 », « coef. 59 est. »; « monte » without a coefficient: the name of the tide to come says it already. */
  private fun tide(b: Beach, at: Long, offsetS: Int): CoverFigure? {
    val next = b.extremes.firstOrNull { it.timeUtc > at } ?: return null
    val way = if (next.high) Lang.pick("monte", "rising") else Lang.pick("descend", "falling")
    val coefficient = TidePorts.coefficientOf(b.coefficients, next)?.let { Lang.pick("coef. $it est.", "coeff. $it est.") }
    return CoverFigure(
      if (next.high) Lang.pick("Pleine mer", "High tide") else Lang.pick("Basse mer", "Low tide"),
      HomeBoard.hm(next.timeUtc, offsetS),
      coefficient ?: way,
    )
  }

  private fun rain(b: Beach, at: Long): CoverFigure? =
    SeaScene.rainAt(b, at, false)?.let { CoverFigure(Lang.pick("Pluie", "Rain"), "${HomeBoard.fmt(it, 1)}${NBSP}mm", Lang.pick("dans l’heure", "in the hour")) }

  /** What the page said of the hour in its line and the cover does not: the rain, unless it is one of the [figures], and the height of the water. */
  fun more(b: Beach, at: Long, future: Boolean, figures: List<CoverFigure>): List<SeaBoard.Tile> {
    val then = if (future) Lang.pick("à cette heure", "at that hour") else Lang.pick("maintenant", "now")
    val said = rain(b, at)
    return listOfNotNull(
      SeaScene.rainAt(b, at, future)?.takeIf { said == null || said !in figures }?.let {
        SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Pluie", "Rain"))), "${HomeBoard.fmt(it, 1)}${NBSP}mm/h", "text", null, listOf(SeaBoard.Part(then)))
      },
      SeaScene.tideAt(b, at)?.let { SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Marée", "Tide"))), SeaScene.water(it), "text", null, listOf(SeaBoard.Part(then))) },
    )
  }
}
