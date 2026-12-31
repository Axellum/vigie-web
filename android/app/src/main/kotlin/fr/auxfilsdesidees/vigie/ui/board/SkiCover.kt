package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.GoAnswer
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.CoverFigure
import fr.auxfilsdesidees.vigie.ui.CoverWeather
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words

/**
 * What the cover of a ski area says, at the hour chosen on its ribbon ([MountainSection.Hour]; the first is the hour under way): the weather
 * at its top, and at its foot under it. What it says is not said again in the card ([tiles]).
 */
internal object SkiCover {
  private const val NBSP = '\u00A0'
  private const val SNOWS = 73

  /** « −6° », « Neige en haut », « en bas 3° et pluie ». [top], [foot]: the reads, whose temperature is that of now where [future] is not chosen. */
  fun weather(h: MountainSection.Hour, top: PointNow, foot: PointNow?, future: Boolean): CoverWeather {
    val ends = MountainSection.falling(h)
    val topC = if (future) h.topC else top.tempC ?: h.topC
    val footC = if (foot == null || foot === top) null else if (future) h.footC else foot.tempC ?: h.footC
    val code = if (future) h.topCode else top.weatherCode ?: h.topCode
    val falls = ends.top?.let(MountainSection::word)
    val sky = falls?.let { Lang.pick("$it en haut", "$it up high") } ?: Words.weatherAt(code, h.day)
    // Snow by its temperature, whatever the code: the icon says what the words say.
    val icon = if (ends.top?.snow == true && HomeBoard.wmoKind(code) !in SNOWY) SNOWS else code
    val below = ends.foot?.let(MountainSection::word)?.replaceFirstChar { it.lowercaseChar() }
    val under =
      if (footC == null) emptyList()
      else
        listOf(Lang.pick("en bas ", "at the base ") to false, Units.deg(footC) to true) +
          listOfNotNull(below?.let { Lang.pick(" et $it", " and $it") to false })
    return CoverWeather(topC?.let { Units.deg(it) }, HomeBoard.wmoKind(icon)?.let { HomeBoard.atNight(it, h.day) }, sky, under)
  }

  private val SNOWY = setOf(71, 73, 75, 77, 85, 86).mapNotNull(HomeBoard::wmoKind).toSet()

  /** The snow on the ground at the top, the snow of tomorrow there and the wind of the hour; the 0 °C where one of them is not known. */
  fun figures(h: MountainSection.Hour, top: PointNow, snow: SnowDepth?, now: Long, offsetS: Int): List<CoverFigure> =
    listOfNotNull(ground(snow, now, offsetS), tomorrow(top, now, offsetS), wind(h), freezing(h)).take(3)

  private fun ground(snow: SnowDepth?, now: Long, offsetS: Int): CoverFigure? {
    val high = snow?.levels?.maxByOrNull { it.elevationM } ?: return null
    return CoverFigure(
      Lang.pick("Neige en haut", "Snow at the top"),
      if (high.depthCm < 0.5) Lang.pick("aucune", "none") else PlaceBoard.snowDepth(high.depthCm),
      MountainSection.groundDate(snow.modelDate, now, offsetS) ?: Lang.pick("modèle du jour", "today’s model"),
    )
  }

  private fun tomorrow(top: PointNow, now: Long, offsetS: Int): CoverFigure? {
    val day = HomeBoard.localDay(now, offsetS) + 1
    val cm = top.days.firstOrNull { HomeBoard.dayOf(it.date) == day }?.snowfallCm ?: return null
    return CoverFigure(
      Lang.pick("Demain en haut", "Top tomorrow"),
      if (cm < 0.1) "0${NBSP}cm" else "+${HomeBoard.fmt(cm, if (cm < 5) 1 else 0)}${NBSP}cm",
      Lang.pick("de neige", "of snow"),
    )
  }

  private fun wind(h: MountainSection.Hour): CoverFigure? =
    h.windKmh?.let { v ->
      CoverFigure(
        Lang.pick("Vent (10${NBSP}m)", "Wind (10${NBSP}m)"),
        Units.speed(v),
        h.gustKmh?.let { Lang.pick("rafales ${Units.windFigure(it)}", "gusts ${Units.windFigure(it)}") },
        tone = WindScale.tileTone(v),
        deg = h.windDeg,
      )
    }

  private fun freezing(h: MountainSection.Hour): CoverFigure? =
    h.iso?.let { CoverFigure(Lang.pick("0${NBSP}°C à", "0${NBSP}°C at"), NearbyBoard.freezingSaid(it).first, null) }

  /** The rest of the hour and of the area, three a row under the ribbon: the feels-like, the 0 °C, the lowest snow, the post that measures it, the lifts. */
  fun tiles(h: MountainSection.Hour, area: SkiArea, snow: SnowDepth?, snowFromM: Double?, now: Long, offsetS: Int, figures: List<CoverFigure>): List<SeaBoard.Tile> {
    fun tile(key: String, value: String, line: String) = SeaBoard.Tile(listOf(SeaBoard.Part(key)), value, "text", null, listOf(SeaBoard.Part(line)))
    val feels = listOfNotNull(h.topFeelsC, h.footFeelsC)
    return listOfNotNull(
      if (feels.isEmpty()) null
      else
        tile(
          Lang.pick("Ressenti", "Feels like"),
          feels.joinToString(" / ") { Units.deg(it) },
          listOfNotNull(NearbyBoard.highShort().takeIf { h.topFeelsC != null }, NearbyBoard.lowShort().takeIf { h.footFeelsC != null }).joinToString(" / "),
        ),
      h.iso?.takeIf { freezing(h) !in figures }?.let { tile(Lang.pick("0${NBSP}°C à", "0${NBSP}°C at"), NearbyBoard.freezingSaid(it).first, if (h.ts <= now) Lang.pick("maintenant", "now") else MountainSection.whenLabel(h, now, offsetS)) },
      snowFromM?.let { tile(Lang.pick("Neige dès", "Snow from"), NearbyBoard.metres(it.toInt()), MountainSection.groundDate(snow?.modelDate, now, offsetS) ?: Lang.pick("modèle du jour", "today’s model")) },
      snow?.station?.let { s ->
        tile(
          Lang.pick("À ${NearbyBoard.metres(s.elevationM)}", "At ${NearbyBoard.metres(s.elevationM)}"),
          if (s.depthCm < 0.5) Lang.pick("aucune", "none") else PlaceBoard.snowDepth(s.depthCm),
          listOfNotNull(Lang.pick("mesuré", "measured"), s.observedUtc?.let { PlaceBoard.snowDay(it, now, offsetS) }).joinToString(" "),
        )
      },
      area.lifts?.takeIf { it > 0 }?.let { n ->
        val foot = area.footM
        val top = area.topM
        tile(Lang.pick("Remontées", "Lifts"), "$n", if (foot != null && top != null) "${NearbyBoard.thousands(foot)}–${NearbyBoard.metres(top)}" else "")
      },
      h.windDeg?.let { tile(Lang.pick("Vent venu", "Wind from"), SeaBoard.from(it), Lang.pick("en haut", "at the top")) },
    )
  }

  /** Whether the answer of the cover says the danger of avalanche already: the sentence of the card leaves it out then. */
  fun saysDanger(answer: GoAnswer?): Boolean = answer is GoAnswer.No && answer.why == GoAnswer.Why.Avalanche
}
