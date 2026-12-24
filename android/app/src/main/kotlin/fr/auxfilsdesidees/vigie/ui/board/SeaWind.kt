package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.data.WindUnit
import fr.auxfilsdesidees.vigie.ui.Units
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The Wind tab of the Mer page (the card's `marineWind`, the third piece of sketch B chosen by the author on 2026-12-20): the
 * wind, its gusts, their spread and the sea the wind raises at the hour chosen; the round of the beach with the wind and the
 * swell; the wind and its gusts over the 24 hours around the hour chosen; the card's table of the wind; the speeds in km/h or
 * in knots. Pure: [SeaSurfView] draws what this says.
 */
internal object SeaWind {
  private const val NBSP = '\u00A0'

  /** The chart of the wind: its hours, the wind and the gusts of each (km/h, null: not given), the one chosen, its hour labels. */
  data class Chart(val hours: List<Long>, val wind: List<Double?>, val gust: List<Double?>, val chosen: Int, val labels: List<Pair<Int, String>>, val max: Double)

  data class Page(
    val tiles: List<SeaBoard.Tile>,
    val keys: List<SeaSurf.Key>,
    val facingDeg: Double?,
    val swellDeg: Double?,
    val windDeg: Double?,
    val chart: Chart?,
    val table: SeaScene.Table?,
  )

  private fun hourOf(t: Long) = Math.round(t / 3600.0) * 3600

  private fun hourFrom(t: Long) = t - Math.floorMod(t, 3600L)

  private fun seaAt(b: Beach, t: Long): SeaHour? = hourOf(hourFrom(t)).let { h -> b.hours.firstOrNull { hourOf(it.timeUtc) == h } }

  /** What the switch of the tab offers next to the knots: the unit of the settings, km/h when it is the knots. */
  private fun unitOf(knots: Boolean): WindUnit = if (knots) WindUnit.Kn else Units.wind.takeIf { it != WindUnit.Kn } ?: WindUnit.Kmh

  fun unit(knots: Boolean): String = Units.windUnit(unitOf(knots))

  /** A speed of [kmh] in the unit chosen, without a decimal. */
  fun speed(kmh: Double, knots: Boolean): String = Units.speed(kmh, unitOf(knots))

  /**
   * The Wind tab at [at] (the hour chosen, or now): [hours] the 72 hours of the ribbon, [index] the one chosen among them,
   * [w] the width in dp, [knots] the unit chosen.
   */
  fun page(b: Beach, at: Long, hours: List<Long>, index: Int, w: Float, offsetS: Int, knots: Boolean): Page {
    val h = seaAt(b, at)
    val mean = h?.windKmh
    val gust = h?.gustKmh
    val tiles = buildList {
      mean?.let { add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Vent", "Wind"))), speed(it, knots), WindScale.tileTone(it), null, listOfNotNull(SeaScene.relWord(h.windRelative)?.let { r -> SeaBoard.Part(r) }))) }
      gust?.let { add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Rafales", "Gusts"))), speed(it, knots), WindScale.tileTone(it), null, emptyList())) }
      if (mean != null && gust != null) add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Écart des rafales", "Gust spread"))), speed(gust - mean, knots), "text", null, emptyList()))
      h?.windWaveM?.let { add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Mer du vent", "Wind sea"))), Units.sea(it), "text", null, emptyList())) }
    }
    val facing = b.spot.facingDeg
    val keys = buildList {
      h?.windFromDeg?.let { add(SeaSurf.Key("wind", Lang.pick("Vent de ${HomeBoard.sector(it)}", "Wind from ${HomeBoard.sector(it)}") + " · ${it.roundToInt()}°")) }
      h?.swellFromDeg?.let { add(SeaSurf.Key("rain", Lang.pick("Houle de ${HomeBoard.sector(it)}", "Swell from ${HomeBoard.sector(it)}") + " · ${it.roundToInt()}°")) }
      facing?.let { add(SeaSurf.Key("text", SeaSurf.faces(it))) }
    }
    return Page(tiles, keys, facing, h?.swellFromDeg, h?.windFromDeg, chart(b, hours, index, w, offsetS), table(b, hours, index, w, offsetS, knots))
  }

  /** The 24 hours around the one chosen (the ribbon above has the 72), stopped at its ends; null without a wind in them. */
  fun chart(b: Beach, hours: List<Long>, index: Int, w: Float, offsetS: Int): Chart? {
    if (hours.size < 2) return null
    val first = (index - 12).coerceIn(0, max(0, hours.size - 24))
    val shown = hours.subList(first, min(hours.size, first + 24))
    val sea = shown.map { seaAt(b, it) }
    val wind = sea.map { it?.windKmh }
    val gust = sea.map { it?.gustKmh }
    if (wind.all { it == null } && gust.all { it == null }) return null
    val step = ceil(shown.size / if (w < 430) 5.0 else 8.0).toInt()
    val labels = shown.indices.filter { it % step == 0 }.map { it to HomeBoard.hourOnly(shown[it], offsetS) }
    return Chart(shown, wind, gust, index - first, labels, max(1.0, (wind + gust).filterNotNull().maxOrNull() ?: 1.0))
  }

  /**
   * The card's table of the wind (`marineTable(…, windOnly)`): the direction, the wind and the gusts in the unit chosen, the
   * waves and the tide, a row only when one hour gives it; as many columns of 54 dp as the width holds (3 at least), around
   * the hour chosen, stopped at the ends of the 72 hours.
   */
  fun table(b: Beach, hours: List<Long>, index: Int, w: Float, offsetS: Int, knots: Boolean): SeaScene.Table? {
    if (hours.isEmpty()) return null
    val sea = hours.map { seaAt(b, it) }
    val sp = { v: Double? -> v?.let { Units.windFigure(it, unitOf(knots)) } }
    val rows: List<Triple<String, String, (SeaHour?) -> SeaScene.Cell?>> =
      listOf(
        Triple(Lang.pick("Direction", "Direction"), "°") { s: SeaHour? -> s?.windFromDeg?.let { SeaScene.Cell(HomeBoard.fmt(it, 0)) } },
        Triple(Lang.pick("Vent", "Wind"), unit(knots)) { s: SeaHour? -> s?.windKmh?.let { SeaScene.Cell(sp(it)!!, "wind", it) } },
        Triple(Lang.pick("Rafales", "Gusts"), unit(knots)) { s: SeaHour? -> s?.gustKmh?.let { SeaScene.Cell(sp(it)!!, "gust", it) } },
        Triple(Lang.pick("Vagues", "Waves"), Units.seaUnit()) { s: SeaHour? -> s?.waveM?.let { SeaScene.Cell(Units.seaFigure(it), "waves", it) } },
        Triple(Lang.pick("Marée", "Tide"), Units.seaUnit()) { s: SeaHour? -> s?.tideM?.let { SeaScene.Cell(Units.seaFigure(it, 2)) } },
      ).filter { r -> sea.any { r.third(it) != null } }
    if (rows.isEmpty()) return null
    val n = min(hours.size, max(3, floor((w - 100) / 54).toInt()))
    val chosen = index.coerceIn(0, hours.size - 1)
    val start = (chosen - n / 2).coerceIn(0, max(0, hours.size - n))
    val columns =
      (start until start + n).map { i ->
        val t = hours[i]
        SeaScene.Column(i, t, HomeBoard.hourOnly(t, offsetS), "${HomeBoard.dayName(HomeBoard.localDay(t, offsetS))} ${HomeBoard.hourOnly(t, offsetS)}", null, rows.map { it.third(sea[i]) })
      }
    return SeaScene.Table(rows.map { it.first to it.second }, columns, chosen)
  }

  fun noWind(): String = Lang.pick("Vent indisponible à cette heure", "Wind unavailable at this hour")

  fun chartAria(knots: Boolean): String = Lang.pick("Vent / rafales (${unit(knots)})", "Wind / gusts (${unit(knots)})")
}
