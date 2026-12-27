package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import kotlin.math.abs

/**
 * What the small tiles of the sea, the surf and the mountain say on the Accueil ([fr.auxfilsdesidees.vigie.data.HomeBlock]): the
 * figures of the Mer and Pistes pages, one or two a tile. Nothing of Android here; [HomeTileView] draws them.
 */
internal object HomeTiles {
  private const val NBSP = '\u00A0'

  /**
   * A tile: its [title], its [value] in the colour of [tone] (or of the temperature [tempC]) with what it is out of ([unit], smaller),
   * and one or two [lines] under it. [level]: an avalanche danger, its figure in a square of its colour before the value.
   */
  data class Tile(val title: String, val value: String, val lines: List<String>, val unit: String? = null, val tone: String? = null, val tempC: Double? = null, val level: Int? = null)

  fun title(b: HomeBlock): String =
    when (b) {
      HomeBlock.Tide -> Lang.pick("Marée", "Tide")
      HomeBlock.Scene -> Lang.pick("La plage", "The beach")
      HomeBlock.Water -> Lang.pick("Eau et vagues", "Water and waves")
      HomeBlock.Surf -> "Surf"
      HomeBlock.Swell -> Lang.pick("Houle et vent", "Swell and wind")
      HomeBlock.Freezing -> Lang.pick("0${NBSP}°C en altitude", "0${NBSP}°C level")
      HomeBlock.Avalanches -> "Avalanches"
      HomeBlock.FreshSnow -> Lang.pick("Neige à venir", "Snow ahead")
      else -> ""
    }

  /** The tile of [b] before its figures: being read, or not read ([failed]). */
  fun waiting(b: HomeBlock, failed: Boolean): Tile = Tile(title(b), if (failed) "—" else "…", if (failed) listOf(Lang.pick("non lu pour le moment", "not read for now")) else emptyList())

  /** The tile of [b] at an hour the forecast does not reach: it keeps its room, or the page would move under the finger. */
  fun nothing(b: HomeBlock): Tile = Tile(title(b), "—", listOf(HomeThen.nothing()))

  /** [t], from what was read at [readUtc]: with the time of that read in the place of its second line when it is old and could not be read again ([failed]), as the Mer page says it. */
  fun aged(t: Tile, readUtc: Long, failed: Boolean, now: Long, offsetS: Int): Tile =
    if (!failed || now - readUtc < Words.OLD_READ_S) t else t.copy(lines = t.lines.take(1) + (Lang.pick("données ", "data ") + Words.readTime(readUtc, now, offsetS)))

  /** The next low or high water, the one after it and the coefficient; null without a tide. */
  fun tide(b: Beach, now: Long, offsetS: Int): Tile? {
    val title = title(HomeBlock.Tide)
    val range = b.hours.filter { it.timeUtc in now - 3600..now + 25 * 3600 }.mapNotNull { it.tideM }.let { m -> if (m.size < 12) null else m.max() - m.min() }
    if (range != null && range < TidePorts.HARDLY_ANY_M) return Tile(title, Lang.pick("Presque aucune", "Hardly any"), emptyList())
    val (next, after) = b.extremes.filter { it.timeUtc > now }.sortedBy { it.timeUtc }.let { it.getOrNull(0) to it.getOrNull(1) }
    if (next == null) return null
    fun word(high: Boolean) = if (high) Lang.pick("haute", "high") else Lang.pick("basse", "low")
    fun at(t: Long) = "${Lang.pick("à", "at")} ${HomeBoard.hm(t, offsetS)}"
    return Tile(
      title,
      "${word(next.high).replaceFirstChar { it.uppercaseChar() }} ${at(next.timeUtc)}",
      listOfNotNull(
        after?.let { Lang.pick("puis ", "then ") + "${word(it.high)} ${at(it.timeUtc)}" },
        b.coefficients.minByOrNull { abs(it.brestHighWaterUtc - now) }?.let { Lang.pick("coef. ${HomeBoard.fmt(it.value, 1)} (estimé)", "coeff. ${HomeBoard.fmt(it.value, 1)} (estimated)") },
      ),
    )
  }

  /** The temperature of the water, then the waves of the hour and the state of the sea; the waves alone without a temperature. */
  fun water(b: Beach, now: Long): Tile? {
    val title = title(HomeBlock.Water)
    val wave = SeaBoard.hourAt(b, now)?.waveM
    val state = wave?.let { m -> SeaBoard.seaState(m).let { Lang.pick("mer $it", "$it sea") } }
    val c = b.waterC ?: return wave?.let { Tile(title, Units.sea(it), listOfNotNull(state)) }
    return Tile(title, Units.deg(c), listOfNotNull(wave?.let { Lang.pick("vagues ", "waves ") + Units.sea(it) }, state), tempC = c)
  }

  /** Vigie's rating of the surf in the hour of [at], [now] or the one chosen, and when it is at its best by day in the 72 hours; null where it is not rated. */
  fun surf(b: Beach, now: Long, offsetS: Int, at: Long = now): Tile? {
    fun share(points: Double?, outOf: Double?) = if (points != null && outOf != null && outOf > 0) points / outOf else null
    val h = SeaBoard.hourAt(b, at)?.takeIf { it.daylight != false }
    val mine = share(h?.points, h?.outOf)
    val best = SeaSurf.frieze(b, now, offsetS)?.let { f -> f.best?.let { f.hours[it].t } }?.let { t -> b.hours.firstOrNull { it.timeUtc == t } }
    val top = share(best?.points, best?.outOf)
    if (mine == null && top == null) return null
    fun said(points: Double?, outOf: Double?) = "${HomeBoard.fmt(points)} ${SeaSurf.scoreOf(outOf ?: 0.0)}"
    val today = HomeBoard.localDay(now, offsetS)
    val whenBest = best?.let { x ->
      val day = HomeBoard.localDay(x.timeUtc, offsetS)
      val hour = HomeBoard.hourOnly(x.timeUtc, offsetS)
      if (day == today) Lang.pick("à $hour", "at $hour") else "${HomeBoard.dayName(day)} $hour"
    }
    val title = title(HomeBlock.Surf)
    // An hour chosen by night, or without a rating: the figure of another hour is never shown under it.
    if (mine == null && at != now)
      return Tile(
        title,
        "—",
        listOfNotNull(if (SeaBoard.hourAt(b, at)?.daylight == false) Lang.pick("de nuit", "by night") else HomeThen.nothing(), Lang.pick("mieux $whenBest", "better $whenBest")),
      )
    // By night, or without a rating of this hour: the best to come takes its place.
    if (mine == null) return Tile(title, HomeBoard.fmt(best?.points), listOf(Lang.pick("au mieux $whenBest", "at best $whenBest")), SeaSurf.scoreOf(best?.outOf ?: 0.0), SeaBoard.pointsTone(best?.points, best?.outOf))
    val lines = if (top != null && top > mine + 1e-6) listOf(Lang.pick("mieux $whenBest", "better $whenBest"), said(best?.points, best?.outOf)) else listOf(if (at == now) Lang.pick("au mieux maintenant", "at its best now") else Lang.pick("au mieux à cette heure", "at its best at that hour"))
    return Tile(title, HomeBoard.fmt(h?.points), lines, SeaSurf.scoreOf(h?.outOf ?: 0.0), SeaBoard.pointsTone(h?.points, h?.outOf))
  }

  /** The height of 0 °C over the area, now or in the hour of [at]; null without it. How it was worked out is told on the Pistes page: a tile keeps the first words. */
  fun freezing(a: SkiArea, top: PointNow?, foot: PointNow?, now: Long, at: Long = now): Tile? {
    val (value, why) = (if (at == now) NearbyBoard.freezingNow(top, foot, now) else NearbyBoard.isoAt(top, foot, at)?.let(NearbyBoard::freezingSaid)) ?: return null
    return Tile(title(HomeBlock.Freezing), value, listOf(why?.substringBefore(", ")?.substringBefore(" entre ") ?: Lang.pick("au-dessus, il gèle", "freezing above"), NearbyBoard.shortName(a.name)))
  }

  /** The danger of avalanches on the area, and the massif or how much higher it goes above; null without a danger given there. A bulletin past its validity is not for here ([AvalancheBulletin.inForce]). */
  fun avalanches(a: SkiArea, b: AvalancheBulletin?): Tile? {
    val level = b?.let { NearbyBoard.areaLevel(a, it) }?.takeIf { it in 1..5 } ?: return null
    return Tile(
      title(HomeBlock.Avalanches),
      HomeBoard.avalancheWord(level, Lang.en),
      listOf(NearbyBoard.levelNote(level, b)).filter { it.isNotEmpty() },
      tone = HomeBoard.avalancheTone(level),
      level = level,
    )
  }

  /** The most fresh snow of the next six days at the top of the area, and its day; null without the forecast. */
  fun freshSnow(a: SkiArea, top: PointNow?, now: Long): Tile? {
    val (cm, day) = top?.let { NearbyBoard.snowAhead(it, now) } ?: return null
    val title = title(HomeBlock.FreshSnow)
    val name = NearbyBoard.shortName(a.name)
    if (cm < 0.1) return Tile(title, Lang.pick("Aucune", "None"), listOf(Lang.pick("d’ici six jours", "in the next six days"), name))
    val on = NearbyBoard.dayFull(day, HomeBoard.localDay(now, top.utcOffsetS))
    return Tile(title, "${HomeBoard.fmt(cm, if (cm >= 5) 0 else 1)}${NBSP}cm", listOf(if (a.topM != null) Lang.pick("$on, en haut", "$on, at the top") else on, name))
  }
}
