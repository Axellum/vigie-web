package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.GoAnswer
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.CoverFigure
import fr.auxfilsdesidees.vigie.ui.CoverWeather
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.SceneWeather

/**
 * What the cover of a ski area says, at the hour chosen on its ribbon ([MountainSection.Hour]; the first is the hour under way): the weather
 * at its top, and at its foot under it. What it says is not said again in the card ([tiles]).
 */
internal object SkiCover {
  private const val NBSP = '\u00A0'

  /** « −6° », « Neige en haut », « en bas 3° et pluie ». [top], [foot]: the reads, whose temperature is that of now where [future] is not chosen. */
  fun weather(h: MountainSection.Hour, top: PointNow, foot: PointNow?, future: Boolean): CoverWeather {
    val ends = MountainSection.falling(h)
    val topC = if (future) h.topC else top.tempC ?: h.topC
    val footC = if (foot == null || foot === top) null else if (future) h.footC else foot.tempC ?: h.footC
    // As the drawing under it says the sky: no snow of a code alone where none falls, a storm before the snow it brings.
    val code = DrawnScenes.skyCode(h, atFoot = false)
    val storm = SceneWeather.storms(code)
    val falls = ends.top?.takeUnless { storm }?.let(MountainSection::word)
    // Now, the sun itself: the hour it sets in is one of the day to its end, over a drawing already in the dark.
    val day = if (!future && top.lat != null && top.lon != null) HomeBoard.sunUp(top.lat, top.lon, h.ts) else h.day
    val sky = Words.weatherAt(code, day)
    // The drawing has the sky of the village: its storm, or its dry sky where the top has another, are said too.
    val footCode = DrawnScenes.skyCode(h, atFoot = true)
    val village =
      Words.weatherAt(footCode, day)?.takeIf {
        footC != null && if (SceneWeather.storms(footCode)) !storm else ends.footKnown && ends.foot == null && (falls != null || sky != null && it != sky)
      }
    val below = ends.foot?.takeIf { village == null }?.let(MountainSection::word)
    // « en haut » says the foot dry: not where what falls there is not known.
    val up = if (falls != null) footC == null || ends.footKnown else village != null
    val said = falls ?: sky
    val under =
      if (footC == null) emptyList()
      else
        listOf(Lang.pick("en bas ", "at the base ") to false, Units.deg(footC) to true) +
          listOfNotNull(
            below?.replaceFirstChar { it.lowercaseChar() }?.let { Lang.pick(" et $it", " and $it") to false },
            village?.replaceFirstChar { it.lowercaseChar() }?.let { ", $it" to false },
          )
    return CoverWeather(topC?.let { Units.deg(it) }, HomeBoard.wmoKind(code)?.let { HomeBoard.atNight(it, day) }, if (up && said != null) Lang.pick("$said en haut", "$said up high") else said, under)
  }

  /** The snow on the ground at the top, the snow of tomorrow there and the wind of the hour; the 0 °C where one of them is not known. */
  fun figures(h: MountainSection.Hour, top: PointNow, snow: SnowDepth?, now: Long, offsetS: Int): List<CoverFigure> =
    listOfNotNull(ground(snow, now, offsetS), tomorrow(top, now, offsetS), wind(h), freezing(h)).take(3)

  /** Of those figures, the two of its snow. */
  fun snowFigures(top: PointNow, snow: SnowDepth?, now: Long, offsetS: Int): List<CoverFigure> = listOfNotNull(ground(snow, now, offsetS), tomorrow(top, now, offsetS))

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

  /**
   * Whether an answer says all the sentence of the card has on the danger of avalanche, which leaves it out then: the danger of today, and no
   * other level than that of the [area] in the [bulletin].
   */
  fun saysDanger(answer: GoAnswer?, tomorrow: Boolean, area: SkiArea, bulletin: AvalancheBulletin?): Boolean =
    answer is GoAnswer.No && answer.why == GoAnswer.Why.Avalanche && !tomorrow && bulletin != null && answer.level == NearbyBoard.areaLevel(area, bulletin) && answer.level == bulletin.maxLevel
}
