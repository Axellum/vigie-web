package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.data.WindUnit
import fr.auxfilsdesidees.vigie.ui.Units
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The Wind tab of the Mer page (the card's `marineWind`, the third piece of sketch B chosen by the author on 2026-12-20): the
 * wind, its gusts, their spread and the sea the wind raises at the hour chosen; the round of the beach with the wind and the
 * swell; the card's table of the wind for who asks for the tables of the page; the speeds in km/h or in knots. The wind of the
 * hours to come is on the ribbon above, the activities on the Plage tab (the author, 30/12/2026). Pure: [SeaSurfView] draws
 * what this says.
 */
internal object SeaWind {
  private const val NBSP = '\u00A0'

  data class Page(
    val tiles: List<SeaBoard.Tile>,
    val keys: List<SeaSurf.Key>,
    val facingDeg: Double?,
    val swellDeg: Double?,
    val windDeg: Double?,
  )

  private fun hourOf(t: Long) = Math.round(t / 3600.0) * 3600

  private fun hourFrom(t: Long) = t - Math.floorMod(t, 3600L)

  private fun seaAt(b: Beach, t: Long): SeaHour? = hourOf(hourFrom(t)).let { h -> b.hours.firstOrNull { hourOf(it.timeUtc) == h } }

  /** What the switch of the tab offers next to the knots: the unit of the settings, km/h when it is the knots. */
  private fun unitOf(knots: Boolean): WindUnit = if (knots) WindUnit.Kn else Units.wind.takeIf { it != WindUnit.Kn } ?: WindUnit.Kmh

  fun unit(knots: Boolean): String = Units.windUnit(unitOf(knots))

  /** A speed of [kmh] in the unit chosen, without a decimal. */
  fun speed(kmh: Double, knots: Boolean): String = Units.speed(kmh, unitOf(knots))

  /** The Wind tab at [at] (the hour chosen, or now), [knots] the unit chosen. */
  fun page(b: Beach, at: Long, knots: Boolean): Page {
    val h = seaAt(b, at)
    val mean = SeaScene.windAt(b, at)
    val gust = SeaScene.gustAt(b, at)
    val tiles = buildList {
      mean?.let { add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Vent", "Wind"))), speed(it, knots), WindScale.tileTone(it), null, listOfNotNull(SeaScene.relWord(h?.windRelative)?.let { r -> SeaBoard.Part(r) }))) }
      gust?.let { add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Rafales", "Gusts"))), speed(it, knots), WindScale.tileTone(it), null, emptyList())) }
      // The spread within one forecast: the gust of the weather over the wind of the sea says nothing of how gusty it is.
      if (h?.windKmh != null && h.gustKmh != null) add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Écart des rafales", "Gust spread"))), speed(h.gustKmh - h.windKmh, knots), "text", null, emptyList()))
      h?.windWaveM?.let { add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Mer du vent", "Wind sea"))), Units.sea(it), "text", null, emptyList())) }
    }
    val facing = b.spot.facingDeg
    val keys = buildList {
      h?.windFromDeg?.let { add(SeaSurf.Key("wind", Lang.pick("Vent de ${HomeBoard.sector(it)}", "Wind from ${HomeBoard.sector(it)}") + " · ${it.roundToInt()}°")) }
      h?.swellFromDeg?.let { add(SeaSurf.Key("rain", Lang.pick("Houle de ${HomeBoard.sector(it)}", "Swell from ${HomeBoard.sector(it)}") + " · ${it.roundToInt()}°")) }
      facing?.let { add(SeaSurf.Key("text", SeaSurf.faces(it))) }
    }
    return Page(tiles, keys, facing, h?.swellFromDeg, h?.windFromDeg)
  }

  /**
   * The card's table of the wind (`marineTable(…, windOnly)`): the direction, the wind and the gusts in the unit chosen, the
   * waves and the tide, a row only when one hour gives it; as many columns of 54 dp as the width holds ([w] in dp, 3 at least),
   * around the hour chosen ([index] among the [hours] of the ribbon), stopped at the ends of the 72 hours. The tide is the one of
   * the table of the Plage tab ([SeaScene.tideAt], of [now] in the hour under way), the wind and the gusts too ([SeaScene.windAt], [SeaScene.gustAt]): the page never gives two
   * for the same time.
   */
  fun table(b: Beach, hours: List<Long>, index: Int, w: Float, offsetS: Int, now: Long, knots: Boolean): SeaScene.Table? {
    if (hours.isEmpty()) return null
    val sea = hours.map { seaAt(b, it) }
    val at = hours.indices.map { SeaBoard.ribbonTime(hours, it, now) }
    val sp = { v: Double? -> v?.let { Units.windFigure(it, unitOf(knots)) } }
    val rows: List<Triple<String, String, (SeaHour?, Long) -> SeaScene.Cell?>> =
      listOf(
        Triple(Lang.pick("Direction", "Direction"), "°") { s: SeaHour?, _: Long -> s?.windFromDeg?.let { SeaScene.Cell(HomeBoard.fmt(it, 0)) } },
        Triple(Lang.pick("Vent", "Wind"), unit(knots)) { _: SeaHour?, t: Long -> SeaScene.windAt(b, t)?.let { SeaScene.Cell(sp(it)!!, "wind", it) } },
        Triple(Lang.pick("Rafales", "Gusts"), unit(knots)) { _: SeaHour?, t: Long -> SeaScene.gustAt(b, t)?.let { SeaScene.Cell(sp(it)!!, "gust", it) } },
        Triple(Lang.pick("Vagues", "Waves"), Units.seaUnit()) { s: SeaHour?, _: Long -> s?.waveM?.let { SeaScene.Cell(Units.seaFigure(it), "waves", it) } },
        Triple(Lang.pick("Marée", "Tide"), Units.seaUnit()) { _: SeaHour?, t: Long -> SeaScene.tideAt(b, t)?.let { SeaScene.Cell(Units.seaFigure(it, 2)) } },
      ).filter { r -> hours.indices.count { r.third(sea[it], at[it]) != null } >= SeaBoard.rowFrom(b) }
    if (rows.isEmpty()) return null
    val n = min(hours.size, max(3, floor((w - 100) / 54).toInt()))
    val chosen = index.coerceIn(0, hours.size - 1)
    val start = (chosen - n / 2).coerceIn(0, max(0, hours.size - n))
    val columns =
      (start until start + n).map { i ->
        val t = hours[i]
        SeaScene.Column(i, t, HomeBoard.hourOnly(t, offsetS), "${HomeBoard.dayName(HomeBoard.localDay(t, offsetS))} ${HomeBoard.hourOnly(t, offsetS)}", null, rows.map { it.third(sea[i], at[i]) })
      }
    return SeaScene.Table(rows.map { it.first to it.second }, columns, chosen)
  }

  fun noWind(): String = Lang.pick("Vent indisponible à cette heure", "Wind unavailable at this hour")
}
