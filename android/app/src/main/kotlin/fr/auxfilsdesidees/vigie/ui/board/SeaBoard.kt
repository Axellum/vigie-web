package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.Units
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The Sea page of the Home Assistant card (`pageSea` of `vigie-card.js`, sketch « Mer · sous-menu des plages » chosen on
 * 2026-11-27), with the ribbon of the 72 hours of its Sea page (`marineRibbon`, sketch C chosen on 2026-12-20), as pure functions
 * so that the JVM tests it: a tab per followed spot, the name with the tide and the water, the ribbon of the tide, the swell and
 * the wind with its one cursor, six tiles at the hour chosen on it (waves, swell, wind, the baïnes, the class of the water, the
 * lifeguards or the sun), the verdicts of the activities hour by hour, then who the values are from. The words are the card's
 * French ones; the sizes are its narrow layout's px, in dp ([SeaBoardView]).
 */
internal object SeaBoard {
  private const val NBSP = '\u00A0'

  /** A piece of text and the tone it is written in (`text`, `t2`, `t3`, `green`, `yellow`, `orange`, `red`, `wind`, `sun`). */
  data class Part(val text: String, val tone: String? = null, val bold: Boolean = false)

  // ------------------------------------------------------------------------------------------------------------ the tabs

  private val PREFIX = Regex("""^(plages?|beach)\s+(de\s+la\s+|de\s+l['’]\s*|des\s+|du\s+|de\s+|d['’]\s*)?""", RegexOption.IGNORE_CASE)

  /** « Plage des Corsaires » → « Corsaires » in the tabs; the whole name under them. Null without a name. */
  fun shortName(name: String?): String? {
    val n = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val s = n.replace(PREFIX, "").trim()
    return if (s.isEmpty()) n else s.replaceFirstChar { it.uppercase() }
  }

  fun beachN(i: Int) = Lang.pick("Plage ${i + 1}", "Beach ${i + 1}")

  // ---------------------------------------------------------------------------------------------------------- the hours

  private fun hourFrom(now: Long) = now - Math.floorMod(now, 3600L)

  /** The hour an item stands for: the nearest whole hour (the API gives whole hours). */
  private fun hourOf(t: Long) = Math.round(t / 3600.0) * 3600

  /** The forecast's hours from the one under way. */
  fun hours(b: Beach, now: Long): List<SeaHour> {
    val from = hourFrom(now)
    return b.hours.filter { hourOf(it.timeUtc) >= from }
  }

  /**
   * The forecast's hour of [now] itself (the card's `H0`): none when the forecast has no such hour, never the hour after it
   * (an hour missing showed the values of the next one under the name of the hour chosen).
   */
  fun hourAt(b: Beach, now: Long): SeaHour? {
    val h = hourFrom(now)
    return b.hours.firstOrNull { hourOf(it.timeUtc) == h }
  }

  // ------------------------------------------------------------------------------------------------------------ the head

  /** The name, « La mer descend · basse mer 15 h 20 · coef. 85 (estimé) », and the water (« 15° ») when known. */
  data class Head(val name: String, val line: String?, val water: String?, val waterC: Double? = null)

  fun head(b: Beach, name: String, now: Long, offsetS: Int): Head {
    val h0 = hourAt(b, now)
    val next = b.extremes.firstOrNull { it.timeUtc > now }
    // The next turn is known to the minute, the way of an hour only for its beginning: at 13:46 after a low water at 13:37 the sea
    // rises, though it fell at 13:00.
    val trend = next?.let { if (it.high) "rising" else "falling" } ?: h0?.tideTrend?.takeIf { it == "rising" || it == "falling" }
    val parts = mutableListOf<String>()
    if (trend != null) parts += if (trend == "rising") Lang.pick("La mer monte", "Rising tide") else Lang.pick("La mer descend", "Falling tide")
    if (next != null) parts += "${if (next.high) Lang.pick("pleine mer", "high tide") else Lang.pick("basse mer", "low tide")} ${HomeBoard.hm(next.timeUtc, offsetS)}"
    coefficient(b, next)?.let { parts += it }
    return Head(name, parts.takeIf { it.isNotEmpty() }?.joinToString(" · "), b.waterC?.let { Units.deg(it) }, b.waterC)
  }

  /**
   * « coef. 84 (estimé) », of the tide of the [turn] said beside it, not of the high water nearest to now: just after a low water
   * that is still the last one. Null when the answer does not have it: an API without vigie-api #631 drops a coefficient six
   * hours after its high water, too early for a low water from Saint-Malo to Dunkerque.
   */
  fun coefficient(b: Beach, turn: TideExtreme?): String? =
    turn
      ?.let { TidePorts.coefficientOf(b.coefficients, it) }
      ?.let { Lang.pick("coef. $it (estimé)", "coeff. $it (estimated)") }

  // ----------------------------------------------------------------------------------------------------------- the tiles

  /**
   * A tile: its name (a part of it may be coloured), its value with the arrow of [deg], and a line under it. [opens]: a touch
   * opens what the sea is made of in place of the activities (the waves and the swell, on a phone).
   */
  data class Tile(val key: List<Part>, val value: String, val tone: String, val deg: Double?, val detail: List<Part>, val opens: Boolean = false)

  /**
   * The state of the sea from the height of the waves: the scale of the World Meteorological Organization (code table 3700) with
   * the French names of Météo-France's marine guide, as the API (`classify_sea_state_douglas`). A height on a bound takes the
   * lower state: 4 m is « forte ». The first two degrees (0 and « ridée ») are one, « calme ».
   */
  fun seaState(m: Double): String =
    when {
      m <= 0.1 -> Lang.pick("calme", "calm")
      m <= 0.5 -> Lang.pick("belle", "smooth")
      m <= 1.25 -> Lang.pick("peu agitée", "slight")
      m <= 2.5 -> Lang.pick("agitée", "moderate")
      m <= 4 -> Lang.pick("forte", "rough")
      m <= 6 -> Lang.pick("très forte", "very rough")
      m <= 9 -> Lang.pick("grosse", "high")
      m <= 14 -> Lang.pick("très grosse", "very high")
      else -> Lang.pick("énorme", "phenomenal")
    }

  private val FROM = listOf("du nord", "du nord-est", "d’est", "du sud-est", "du sud", "du sud-ouest", "d’ouest", "du nord-ouest")
  private val FROM_EN = listOf("from N", "from NE", "from E", "from SE", "from S", "from SW", "from W", "from NW")

  /** The eighth of the compass [deg] is in (the card's `sector`). */
  fun sector(deg: Double): Int = (Math.round((((deg % 360) + 360) % 360) / 45) % 8).toInt()

  /** Where the wind or the waves come from: « du nord », « d’est »…; « from N » in English. */
  fun from(deg: Double): String = Lang.pick(FROM, FROM_EN)[sector(deg)]

  /** The class of a bathing water in words and its tone (« Excellente », green); null for a class the API does not name. */
  fun quality(q: String?): Pair<String, String>? = Lang.pick(QUALITY, QUALITY_EN)[q]

  private val QUALITY = mapOf("excellent" to ("Excellente" to "green"), "good" to ("Bonne" to "green"), "sufficient" to ("Suffisante" to "yellow"), "poor" to ("Insuffisante" to "red"), "unclassified" to ("Non classée" to "t3"))
  private val QUALITY_EN = mapOf("excellent" to ("Excellent" to "green"), "good" to ("Good" to "green"), "sufficient" to ("Sufficient" to "yellow"), "poor" to ("Poor" to "red"), "unclassified" to ("Unclassified" to "t3"))

  /**
   * The baïnes (the rule of the Vigie site, `src/lib/sea/bathing.ts`): the ocean beaches from Charente-Maritime to the Basque
   * Country, facing the open Atlantic and not on rock.
   */
  fun onBaineCoast(b: Beach): Boolean {
    val s = b.spot
    val lat = s.lat ?: return false
    val lon = s.lon ?: return false
    if (lat < 43.35 || lat > 46.4 || lon > -1) return false
    val f = s.facingDeg ?: return false
    if (f < 200 || f > 340) return false
    return s.bottom != "rock"
  }

  /** Their current runs the strongest from three hours before to three hours after low water, within the next 24 hours. */
  data class BaineWindow(val low: Long, val from: Long, val to: Long, val now: Boolean)

  fun baineWindow(b: Beach, now: Long, horizon: Long = 24 * 3600L): BaineWindow? {
    for (low in b.extremes.filter { !it.high }) {
      val from = low.timeUtc - 3 * 3600
      val to = low.timeUtc + 3 * 3600
      if (to <= now) continue
      return if (from - now > horizon) null else BaineWindow(low.timeUtc, from, to, from <= now)
    }
    return null
  }

  /**
   * The six tiles: what the sea, the swell and the wind do in the hour of [now] (the hour chosen on the ribbon, [ribbonTime]),
   * then the baïnes from that moment, the class of the water and
   * the lifeguards, the sun on the tiles left. [level]: the shorter words, when a word of a tile would be cut (1: without the
   * directions in words, the arrows keep them; 2: without the state of the sea either, and the shorter names). [toParts]: the
   * waves and the swell open what the sea is made of ([parts]), the swell with its « › ». [covered]: under a cover ([SeaCover]), which
   * says the waves and the wind already: these tiles come in their place, after the swell.
   */
  fun tiles(b: Beach, now: Long, offsetS: Int, level: Int = 0, toParts: Boolean = false, covered: List<Tile>? = null): List<Tile> {
    val tight = level >= 2
    val tiles = (if (covered == null) seaTiles(b, now, level, toParts) else listOfNotNull(swellTile(b, now, level, toParts)) + covered).toMutableList()
    if (onBaineCoast(b)) {
      baineWindow(b, now)?.let { w ->
        tiles += Tile(
          listOf(Part(Lang.pick("Baïnes", "Rip currents"))),
          if (w.now) Lang.pick("En cours", "Active") else Lang.pick("dès ${HomeBoard.hm(w.from, offsetS)}", "from ${HomeBoard.hm(w.from, offsetS)}"),
          if (w.now) "orange" else "yellow",
          null,
          listOf(Part(Lang.pick("jusqu’à ${HomeBoard.hm(w.to, offsetS)}", "until ${HomeBoard.hm(w.to, offsetS)}"))),
        )
      }
    }
    quality(b.bathing?.quality)?.let { (word, tone) ->
      tiles += Tile(
        listOf(Part(if (tight) Lang.pick("Qualité", "Quality") else Lang.pick("Qualité de l’eau", "Water quality"))),
        word,
        tone,
        null,
        listOf(Part(if (tight) Lang.pick("sur 4 ans", "4-year") else Lang.pick("classe sur 4 ans", "4-year rating"))),
      )
    }
    // The source says that the beach has lifeguards in season, neither from when nor whether they are there today: said of the
    // beach, not of the day (« En saison » read as "it is the season" in December).
    if (b.spot.lifeguarded == true) {
      tiles += Tile(
        listOf(Part(Lang.pick("Surveillance", "Lifeguards"))),
        Lang.pick("Saisonnière", "Seasonal"),
        "text",
        null,
        listOf(Part(if (tight) Lang.pick("pas toujours", "not always") else Lang.pick("pas forcément aujourd’hui", "maybe not today"))),
      )
    }
    if (tiles.size < 6) {
      val today = b.sun.firstOrNull { it.sunriseUtc <= now && now < it.sunsetUtc }
      val next = b.sun.firstOrNull { it.sunriseUtc > now }
      if (today != null) tiles += Tile(listOf(Part(Lang.pick("Coucher du soleil", "Sunset"))), HomeBoard.hm(today.sunsetUtc, offsetS), "sun", null, listOf(Part(next?.let { "${Lang.pick("lever", "sunrise")} ${HomeBoard.hm(it.sunriseUtc, offsetS)}" } ?: "")))
      else if (next != null) tiles += Tile(listOf(Part(Lang.pick("Lever du soleil", "Sunrise"))), HomeBoard.hm(next.sunriseUtc, offsetS), "sun", null, listOf(Part("${Lang.pick("coucher", "sunset")} ${HomeBoard.hm(next.sunsetUtc, offsetS)}")))
    }
    return tiles
  }

  /**
   * The first of them: the waves, the swell and the wind in the hour of [now] (null: not in the forecast), the words as short as [tiles]
   * says. [away]: on a page of the weather of the place, whose own wind is another one: that of the beach says it is there.
   */
  fun seaTiles(b: Beach, now: Long, level: Int = 0, toParts: Boolean = false, away: Boolean = false): List<Tile> {
    val h0 = hourAt(b, now)
    val tight = level >= 2
    fun dir(deg: Double?) = fromWords(deg, level)
    val tiles = mutableListOf<Tile>()
    h0?.waveM?.let { m ->
      val wWord = Lang.pick("Vagues", "Waves")
      val key = if (tight) wWord else "$wWord · ${seaState(m)}"
      tiles += Tile(listOf(Part(key)), Units.sea(m), "text", h0.waveFromDeg, line(h0.wavePeriodS?.let { "${HomeBoard.fmt(it)}${NBSP}s" }, dir(h0.waveFromDeg)), toParts)
    }
    swellTile(b, now, level, toParts)?.let { tiles += it }
    h0?.windKmh?.let { v ->
      // The API says `cross-shore`; the words are keyed `cross_shore`, as in the card.
      val rk = h0.windRelative?.replace('-', '_')
      val rel =
        if (Lang.en) mapOf("onshore" to ("onshore" to "orange"), "offshore" to ("offshore" to "green"), "cross_shore" to ("cross-shore" to "t2"))[rk]
        else mapOf("onshore" to ("de mer" to "orange"), "offshore" to ("de terre" to "green"), "cross_shore" to ("le long de la côte" to "t2"))[rk]
      val wWord = Lang.pick("Vent", "Wind")
      val way = rel?.takeUnless { rk == "cross_shore" && (tight || away && level > 0) }?.let { Part(it.first, it.second, bold = true) }
      val key = if (away) listOf(Part(Lang.pick("Vent à la plage", "Beach wind"))) else listOfNotNull(Part(if (way != null) "$wWord " else wWord), way)
      val detail = mutableListOf<Part>()
      if (away && way != null) detail += way
      SeaScene.gustAt(b, now)?.let {
        if (detail.isNotEmpty()) detail += Part(" · ")
        detail += if (away && tight) listOf(Part("${HomeBoard.gustsAbbr()} "), gustParts(it).last()) else gustParts(it)
      }
      dir(h0.windFromDeg)?.let { detail += Part(if (detail.isEmpty()) it else " · $it") }
      tiles += Tile(key, Units.speed(v), WindScale.tileTone(v), h0.windFromDeg, detail)
    }
    return tiles
  }

  private fun swellTile(b: Beach, now: Long, level: Int, toParts: Boolean): Tile? {
    val h0 = hourAt(b, now)
    val m = h0?.swellM ?: return null
    val sWord = Lang.pick("Houle", "Swell")
    val key = if (toParts) listOf(Part("$sWord "), Part("›", "accent", bold = true)) else listOf(Part(sWord))
    return Tile(key, Units.sea(m), "text", h0.swellFromDeg, line(h0.swellPeriodS?.let { "${HomeBoard.fmt(it)}${NBSP}s" }, fromWords(h0.swellFromDeg, level)), toParts)
  }

  /** « du nord-ouest », in words while they fit. */
  private fun fromWords(deg: Double?, level: Int) = if (level < 1 && deg != null) Lang.pick(FROM, FROM_EN)[sector(deg)] else null

  private fun line(vararg p: String?) = listOf(Part(p.filterNotNull().filter { it.isNotEmpty() }.joinToString(" · ")))

  /** The tone of a gust: its step on the scale of the wind, else the colour of the words around. */
  fun gustTone(v: Double): String? = WindScale.tone(v)

  /** « rafales 45 » under the wind of a tile (Beach and Surf tabs), the figure in the colour of its step ([gustTone]). */
  fun gustParts(v: Double): List<Part> = listOf(Part(Lang.pick("rafales ", "gusts ")), Part(Units.windFigure(v), gustTone(v), bold = true))

  // ------------------------------------------------------------------------------------------------------ the activities

  private val ACTIVITIES = mapOf("surf" to "Surf", "kite" to "Kite / wing", "boat" to "Bateau", "shore_fishing" to "Pêche à pied")
  private val ACTIVITIES_EN = mapOf("surf" to "Surf", "kite" to "Kite / wing", "boat" to "Boating", "shore_fishing" to "Shore fishing")
  private val VERDICT = mapOf("good" to ("Bon" to "green"), "possible" to ("Possible" to "yellow"), "poor" to ("Déconseillé" to "red"))
  private val VERDICT_EN = mapOf("good" to ("Good" to "green"), "possible" to ("Possible" to "yellow"), "poor" to ("Poor" to "red"))

  /**
   * An activity's row: its name, its verdict and why, and its 24 hours from the one under way (null: night or no verdict);
   * [id] the API's (`surf`, `kite`, `boat`, `shore_fishing`), for its slot alert.
   */
  data class ActivityRow(val name: String, val word: String, val tone: String, val why: String?, val available: Boolean, val strip: List<String?>, val id: String = "")

  fun activities(b: Beach, now: Long, offsetS: Int): List<ActivityRow> {
    val from = hourFrom(now)
    val acts = Lang.pick(ACTIVITIES, ACTIVITIES_EN)
    val verdicts = Lang.pick(VERDICT, VERDICT_EN)
    return b.activities.filter { it.id in acts }.map { a ->
      var why: String? = null
      val (word, tone) =
        when {
          !a.available -> Lang.pick("Ne peut pas être jugé ici", "Cannot be rated here") to "t3"
          a.verdict == null || a.verdict !in verdicts -> Lang.pick("Pas de verdict", "No verdict") to "t3"
          else -> {
            if (a.verdict == "good" && a.bestStartUtc != null && a.bestEndUtc != null) {
              why =
                if (a.bestStartUtc <= now) Lang.pick("au mieux jusqu’à ${HomeBoard.hm(a.bestEndUtc, offsetS)}", "best until ${HomeBoard.hm(a.bestEndUtc, offsetS)}")
                else Lang.pick("au mieux ${HomeBoard.hm(a.bestStartUtc, offsetS)}–${HomeBoard.hm(a.bestEndUtc, offsetS)}", "best ${HomeBoard.hm(a.bestStartUtc, offsetS)}–${HomeBoard.hm(a.bestEndUtc, offsetS)}")
            } else if (a.verdict != "good") why = reason(a.reason)
            verdicts.getValue(a.verdict)
          }
        }
      val byTs = a.hours.associateBy { hourOf(it.timeUtc) }
      val strip = if (a.available) List(24) { i -> byTs[from + i * 3600]?.takeIf { it.daylight != false }?.verdict?.let { verdicts[it]?.second } } else emptyList()
      ActivityRow(acts.getValue(a.id), word, tone, why?.takeIf { it.isNotEmpty() }, a.available, strip, a.id)
    }
  }

  /**
   * The hours over the strips: every quarter of the 24 hours from the one under way, « 10 h », « 10:00 » in English as
   * everywhere else in the app ([placeTicks] keeps the first and the last when four do not fit).
   */
  fun ticks(now: Long, offsetS: Int): List<String> = listOf(0, 6, 12, 18).map { HomeBoard.hourOnly(hourFrom(now) + it * 3600L, offsetS) }

  /**
   * Positions the tick labels along [totalWidth] px: keeps all ticks at their quarter when they fit with [minGap] px
   * between them; otherwise shows only the first and last tick (the owner's choice of 2026-12-19 for 360 dp).
   */
  internal fun placeTicks(widths: List<Int>, totalWidth: Int, minGap: Int): List<Pair<Int, Int>> {
    if (widths.isEmpty()) return emptyList()
    if (widths.size == 1) return listOf(0 to 0)
    val n = widths.size
    val all = widths.indices.map { i -> i to (totalWidth * i / n.toFloat()).toInt() }
    val fitsAll =
      all.indices.all { i ->
        val end = all[i].second + widths[i]
        if (i + 1 < all.size) end + minGap <= all[i + 1].second else end <= totalWidth
      }
    if (fitsAll) return all
    val lastIdx = widths.lastIndex
    val lastX = totalWidth - widths[lastIdx]
    return if (widths[0] + minGap <= lastX) listOf(0 to 0, lastIdx to lastX) else listOf(0 to 0)
  }

  /** The widths of the name and of the verdict in a row of [w] dp: the card's `nameW` and `verdW`. */
  fun activityWidths(w: Float): Pair<Float, Float> = (w * 0.24f).coerceIn(88f, 120f).roundToInt().toFloat() to (w * 0.27f).coerceIn(100f, 150f).roundToInt().toFloat()

  private val CRITERION =
    mapOf(
      "wind" to "Vent", "gust_gap" to "Rafales", "wind_direction" to "Vent", "wind_force" to "Vent", "gust_force" to "Rafales", "sea_height" to "Vagues",
      "low_water" to "Basse mer", "coefficient" to "Coefficient", "swell_height" to "Houle", "swell_period" to "Période", "swell_direction" to "Houle",
      "tide" to "Marée", "vigilance" to "Vigilance",
    )
  private val STATE =
    mapOf(
      "swell_height.too_small" to "trop petite", "swell_height.small" to "petite", "swell_height.right" to "bonne", "swell_height.big" to "forte",
      "swell_height.too_big" to "trop forte", "swell_period.short" to "courte", "swell_period.medium" to "moyenne", "swell_period.long" to "longue",
      "swell_direction.facing" to "de face", "swell_direction.oblique" to "de biais", "swell_direction.off_axis" to "hors de l’axe", "wind.light" to "léger",
      "wind.offshore" to "de terre", "wind.cross_shore" to "parallèle à la côte", "wind.onshore" to "de mer", "wind.strong" to "trop fort",
      "wind.in_range" to "dans la plage voulue", "wind.a_bit_light" to "un peu faible", "wind.a_bit_strong" to "un peu fort", "wind.too_light" to "trop faible",
      "wind.too_strong" to "trop fort", "tide.right_stage" to "bon moment", "tide.wrong_stage" to "mauvais moment", "gust_gap.steady" to "régulières",
      "gust_gap.gusty" to "marquées", "gust_gap.very_gusty" to "très marquées", "wind_direction.offshore" to "de terre",
      "wind_direction.cross_shore" to "parallèle à la côte", "wind_direction.onshore" to "de mer", "wind_force.up_to_moderate" to "modéré ou moins",
      "wind_force.up_to_fresh" to "frais ou moins", "wind_force.fresh" to "frais", "wind_force.strong" to "fort", "wind_force.strong_or_more" to "fort ou plus",
      "wind_force.near_gale_or_more" to "coup de vent ou plus", "gust_force.up_to_fresh" to "modérées", "gust_force.strong" to "fortes",
      "gust_force.gale_or_more" to "coup de vent ou plus", "sea_height.low" to "faibles", "sea_height.moderate" to "modérées", "sea_height.high" to "fortes",
      "low_water.in_window" to "dans les 2 h avant", "low_water.outside_window" to "loin de la basse mer", "coefficient.small" to "petit",
      "coefficient.moderate" to "moyen", "coefficient.large" to "grand", "coefficient.very_large" to "très fort", "vigilance.red" to "rouge",
      "vigilance.orange" to "orange",
    )

  private val CRITERION_EN =
    mapOf(
      "wind" to "Wind", "gust_gap" to "Gusts", "wind_direction" to "Wind", "wind_force" to "Wind", "gust_force" to "Gusts", "sea_height" to "Waves",
      "low_water" to "Low tide", "coefficient" to "Coefficient", "swell_height" to "Swell", "swell_period" to "Period", "swell_direction" to "Swell",
      "tide" to "Tide", "vigilance" to "Warning",
    )
  private val STATE_EN =
    mapOf(
      "swell_height.too_small" to "too small", "swell_height.small" to "small", "swell_height.right" to "good", "swell_height.big" to "large",
      "swell_height.too_big" to "too large", "swell_period.short" to "short", "swell_period.medium" to "medium", "swell_period.long" to "long",
      "swell_direction.facing" to "onshore", "swell_direction.oblique" to "angled", "swell_direction.off_axis" to "off-axis", "wind.light" to "light",
      "wind.offshore" to "offshore", "wind.cross_shore" to "cross-shore", "wind.onshore" to "onshore", "wind.strong" to "too strong",
      "wind.in_range" to "in target range", "wind.a_bit_light" to "a bit light", "wind.a_bit_strong" to "a bit strong", "wind.too_light" to "too light",
      "wind.too_strong" to "too strong", "tide.right_stage" to "right stage", "tide.wrong_stage" to "wrong stage", "gust_gap.steady" to "steady",
      "gust_gap.gusty" to "gusty", "gust_gap.very_gusty" to "very gusty", "wind_direction.offshore" to "offshore",
      "wind_direction.cross_shore" to "cross-shore", "wind_direction.onshore" to "onshore", "wind_force.up_to_moderate" to "moderate or less",
      "wind_force.up_to_fresh" to "fresh or less", "wind_force.fresh" to "fresh", "wind_force.strong" to "strong", "wind_force.strong_or_more" to "strong or more",
      "wind_force.near_gale_or_more" to "near gale or more", "gust_force.up_to_fresh" to "moderate", "gust_force.strong" to "strong",
      "gust_force.gale_or_more" to "gale or more", "sea_height.low" to "low", "sea_height.moderate" to "moderate", "sea_height.high" to "high",
      "low_water.in_window" to "within 2 h before", "low_water.outside_window" to "far from low tide", "coefficient.small" to "small",
      "coefficient.moderate" to "moderate", "coefficient.large" to "large", "coefficient.very_large" to "very large", "vigilance.red" to "red",
      "vigilance.orange" to "orange",
    )

  /** « Houle : forte » from `swell_height.big`, the card's short words; null for a code it does not know (never shown raw). */
  fun reason(code: String?): String? {
    val state = Lang.pick(STATE, STATE_EN)[code ?: return null] ?: return null
    val crit = Lang.pick(CRITERION, CRITERION_EN)[code.substringBefore('.')]
    return if (crit != null) Lang.pick("$crit : $state", "$crit: $state") else state
  }

  // ----------------------------------------------------------------------------------------------- what the sea is made of

  /** Lower, a part of the sea is « presque rien » and has no arrow. */
  private const val PART_MIN_M = 0.1

  /** The likely highest wave: about one in a thousand of a Rayleigh sea, 1.86 times the significant height. */
  private const val HMAX_FACTOR = 1.86

  /**
   * The arrow of a part on a round of 120: from where it comes ([fromDeg]) to the middle, [aside] of it so that no arrow hides
   * another, from [start] to [end] before it is turned; as thick ([width]) as the part is high, its [head] with it.
   */
  data class PartArrow(val fromDeg: Double, val aside: Float, val start: Float, val end: Float, val width: Float, val head: Float, val dashed: Boolean)

  /**
   * A part of the sea: its name (« Houle longue »), what is known of it in [words] (« du nord-ouest, toutes les 16 s, venue de
   * loin »), its [tone] (`rain`, `night`, `wind`), its height (« 2,4 m », empty when next to nothing) and its [arrow] (null when
   * next to nothing, or without a direction).
   */
  data class SeaPart(val name: String, val words: String, val tone: String, val value: String, val arrow: PartArrow?)

  /**
   * What the sea is made of in the hour of the ribbon: its [title], the hour ([at], « à 10 h »), where the beach faces, the three
   * parts, and the height of the likely highest wave ([highest], null when the waves are unknown or next to nothing).
   */
  data class SeaParts(val title: String, val at: String, val facingDeg: Double?, val parts: List<SeaPart>, val highest: String?) {
    /** The line under it; [white] when the line of the beach is drawn in a light ink; without its [round], nothing of what is drawn on it. */
    fun note(white: Boolean, round: Boolean = true): String =
      listOfNotNull(
        facingDeg?.takeIf { round }?.let { if (white) Lang.pick("Trait blanc : la plage.", "White line: the beach.") else Lang.pick("Trait noir : la plage.", "Black line: the beach.") },
        if (round && parts.any { it.arrow != null }) Lang.pick("Flèche épaisse : vagues hautes.", "Thick arrow: high waves.") else null,
        highest?.let { Lang.pick("Une vague isolée peut atteindre $it.", "A single wave can reach $it.") },
      ).joinToString(" ")
  }

  /** The thickness of an arrow for a height in metres: 1.6 and as much a metre, 6.5 at most (3 m and over), 5 beside another. */
  private fun arrowWidth(m: Double, aside: Boolean): Float = min(1.6 + 1.6 * m, if (aside) 5.0 else 6.5).toFloat()

  /**
   * What the sea is made of in the hour of [now] (the card's `beachParts`): the primary swell, the secondary swell and the wind
   * sea, each with its height, its period and where it comes from, and its arrow on the round of the Surf tab, which comes from
   * there as those of the swell and the wind do. The model gives the wind sea neither a direction nor a period: it is drawn
   * along the wind that raises it. Null without the three heights.
   */
  fun parts(b: Beach, now: Long, offsetS: Int): SeaParts? {
    val h0 = hourAt(b, now) ?: return null
    val sw1 = h0.swellM ?: return null
    val sw2 = h0.secondarySwellM ?: return null
    val ww = h0.windWaveM ?: return null
    fun part(name: String, tone: String, m: Double, deg: Double?, aside: Float, words: List<String?>): SeaPart {
      if (m < PART_MIN_M) return SeaPart(name, Lang.pick("presque rien", "negligible"), tone, "", null)
      val width = arrowWidth(m, aside != 0f)
      val arrow = deg?.let { PartArrow(it, aside, round1(60 - sqrt(46.0 * 46.0 - aside * aside) - 2), if (aside == 0f) 54f else 51f, width, 5 + width * 0.7f, tone == "wind") }
      return SeaPart(name, words.filterNotNull().joinToString(", "), tone, Units.sea(m), arrow)
    }
    // A period of 10 s and over is that of a swell raised far away.
    fun afar(s: Double?) = if (s != null && s >= LONG_SWELL_S) Lang.pick("venue de loin", "come from afar") else null
    val p1 = h0.swellPeriodS
    val p2 = h0.secondarySwellPeriodS
    val long = p2 != null && p2 >= LONG_SWELL_S && (p1 == null || p2 > p1)
    val parts =
      listOf(
        part(
          Lang.pick("Houle", "Swell"), "rain", sw1, h0.swellFromDeg, 0f,
          listOf(h0.swellFromDeg?.let { from(it) }, p1?.let { Lang.pick("une vague toutes les ${HomeBoard.fmt(it)}${NBSP}s", "a wave every ${HomeBoard.fmt(it)}${NBSP}s") }, afar(p1)),
        ),
        part(
          if (long) Lang.pick("Houle longue", "Long swell") else Lang.pick("Autre houle", "Other swell"), "night", sw2, h0.secondarySwellFromDeg, -15f,
          listOf(h0.secondarySwellFromDeg?.let { from(it) }, p2?.let { Lang.pick("toutes les ${HomeBoard.fmt(it)}${NBSP}s", "every ${HomeBoard.fmt(it)}${NBSP}s") }, afar(p2)),
        ),
        part(Lang.pick("Vagues du vent", "Wind waves"), "wind", ww, h0.windFromDeg, 15f, listOf(h0.windFromDeg?.let { from(it) }, Lang.pick("levées par le vent d’ici", "raised by the wind here"))),
      )
    val hour = HomeBoard.hourOnly(h0.timeUtc, offsetS)
    return SeaParts(
      Lang.pick("D’où viennent les vagues", "Where the waves come from"),
      Lang.pick("à $hour", "at $hour"),
      b.spot.facingDeg,
      parts,
      h0.waveM?.takeIf { it >= PART_MIN_M }?.let { Units.sea(it * HMAX_FACTOR) },
    )
  }

  /** From this period (s), a swell is a long one, raised far away. */
  private const val LONG_SWELL_S = 10.0

  /** The height the parts of the sea stand in for on the Plage tab: the rows of the activities, three at least ([rowH] each). */
  fun partsHeight(b: Beach, rowH: Float = 34f): Float = max(3 * rowH, b.activities.size * rowH)

  private fun round1(v: Double): Float = (Math.round(v * 10) / 10.0).toFloat()

  // ----------------------------------------------------------------------------------------------------------- the ribbon

  /**
   * The hours of the ribbon: those of the forecast and of the weather of the beach from the one under way, [BeachParser.HOURS]
   * at most (the card's `marineHours`, joined by their time, never by their place in a list).
   */
  fun ribbonHours(b: Beach, now: Long): List<Long> {
    val start = hourFrom(now)
    val end = start + BeachParser.HOURS * 3600L
    val all = b.hours.map { hourOf(it.timeUtc) } + (b.weather?.hours?.map { hourOf(it.timeUtc) } ?: emptyList())
    return all.filter { it >= start && it < end }.distinct().sorted()
  }

  /** The index of the hour [at] chosen on the ribbon of [hours]; 0 (the hour under way) without one, or when it has gone. */
  fun ribbonIndex(hours: List<Long>, at: Long?): Int = at?.let { hours.indexOf(it) }?.takeIf { it >= 0 } ?: 0

  /**
   * The moment the page shows for the hour [index] of the ribbon: now in the hour under way, else that hour (the card's
   * `marineView`: the tiles read the hour chosen).
   */
  fun ribbonTime(hours: List<Long>, index: Int, now: Long): Long = hours.getOrNull(index)?.takeIf { it > hourFrom(now) } ?: now

  /** The words of the pill: « 8 h 28 » now, « Mer 14 h » for an hour to come (the card's `marineView`). */
  fun ribbonLabel(hours: List<Long>, index: Int, now: Long, offsetS: Int): String {
    val t = ribbonTime(hours, index, now)
    return if (t == now) HomeBoard.hm(now, offsetS) else "${HomeBoard.dayName(HomeBoard.localDay(t, offsetS))}$NBSP${HomeBoard.hm(t, offsetS)}"
  }

  /** The note of Vigie in the colour of its share: green from 0.7, yellow from 0.45, else red; t3 without a note (`pointsTone`). */
  fun pointsTone(points: Double?, outOf: Double?): String =
    if (points == null || outOf == null || outOf <= 0) "t3" else if (points / outOf >= 0.7) "green" else if (points / outOf >= 0.45) "yellow" else "red"

  /**
   * A word of the ribbon: its [text], its baseline at [y], [x] where it is anchored ([anchor]: `start`, `middle` or `end`, as
   * SVG's), its [size] in dp, its [tone] and the [layers] that may lie under it (the nights, the baïnes, the water of the tide:
   * the colour of its letters is worked out on them). [halo]: a rim of the ground around its letters, as the card's.
   */
  data class RibbonWord(val text: String, val x: Float, val y: Float, val anchor: String, val size: Float, val tone: String, val layers: List<Layer>, val halo: Boolean)

  /** A layer the ribbon lays over the ground: a tone at a strength. */
  data class Layer(val tone: String, val alpha: Float)

  /** A box of the ribbon: a night, the baïnes of a low water, a bar of the swell ([round]: its corners rounded). */
  data class RibbonBox(val x: Float, val y: Float, val w: Float, val h: Float, val tone: String, val alpha: Float, val round: Boolean = false)

  /**
   * How many of the hours must give a figure for it to have a row. A beach without a forecast of its waves has those of now alone: its
   * figures say them, a row of one bar or of one cell would look like a hole.
   */
  fun rowFrom(b: Beach): Int = if (b.listed != null) 6 else 1

  /**
   * The ribbon of the 72 hours of the beach in [w] dp (the card's `marineRibbon`): the days and their midnights, the nights as
   * bands, the tide in runs of hours in a row (a value the API did not give is a gap, never a line drawn across it) with the high
   * and low waters, the coefficients beside the high water they belong to and the baïnes in orange; the swell an hour a bar in
   * the colour of the note of Vigie, pale at night; the wind and its gusts; the hours. [hours] its axis ([ribbonHours]), each
   * hour a bar wide and centred on it. [tideY] / [windY]: where the cursor's dots go for each hour, null where there is none.
   */
  data class Ribbon(
    val w: Float,
    val h: Float,
    val hours: List<Long>,
    val dayTop: Float,
    val tideTop: Float,
    val swellTop: Float,
    val windTop: Float,
    val bottom: Float,
    val boxes: List<RibbonBox>,
    val midnights: List<Float>,
    val rules: List<Float>,
    val tide: List<List<Pair<Float, Float>>>,
    val tideFloor: Float,
    val extremes: List<Pair<Float, Float>>,
    val wind: List<List<Pair<Float, Float>>>,
    val gusts: List<List<Pair<Float, Float>>>,
    val words: List<RibbonWord>,
    val nowX: Float?,
    val tideY: List<Float?>,
    val windY: List<Float?>,
  ) {
    /** The middle of the hour [index], where the cursor stands. */
    fun x(index: Int): Float = xOf(hours[index])

    /** The x of a moment on the axis. */
    fun xOf(t: Long): Float = ((t - (hours.first() - 1800)).toFloat() / span()) * w

    /** The hour under [x] (dp): the one whose middle is the nearest. */
    fun indexAt(x: Float): Int = hours.indices.minBy { abs(xOf(hours[it]) - x) }

    private fun span(): Float = (hours.last() + 1800 - (hours.first() - 1800)).toFloat()
  }

  /** The words of the ribbon, the card's (`ribbon_swell`, `ribbon_wind`, `pl_baines_key`, `coef_short`). */
  fun ribbonSwellLabel(scored: Boolean = true): String =
    if (scored) Lang.pick("Houle (${Units.seaUnit()}) · note de Vigie", "Swell (${Units.seaUnit()}) · Vigie score")
    else Lang.pick("Houle (${Units.seaUnit()})", "Swell (${Units.seaUnit()})")
  fun ribbonWindLabel(unit: String = Units.windUnit()): String = Lang.pick("Vent et rafales ($unit)", "Wind and gusts ($unit)")
  fun ribbonBainesKey(): String = Lang.pick("baïnes en orange", "rip currents in orange")
  fun ribbonTitle(): String = Lang.pick("Les 72 heures", "The 72 hours")
  fun ribbonRight(): String = Lang.pick("tuiles à l’heure choisie", "tiles at the chosen hour")
  fun ribbonMore(): String = Lang.pick("72${NBSP}h · suite dans Heures ›", "72${NBSP}h · more in Hours ›")
  fun ribbonAria(): String = Lang.pick("Marée, houle et vent · 72 h", "Tide, swell and wind · 72 h")
  fun ribbonNow(): String = Lang.pick("Maintenant", "Now")
  fun ribbonPrev(): String = Lang.pick("Heure précédente", "Previous hour")
  fun ribbonNext(): String = Lang.pick("Heure suivante", "Next hour")

  /** The width of the pill of the cursor and of the « Maintenant » button beside it (the card's `.mc-cur` and `NOW_BUTTON`). */
  fun pillWidth(wide: Boolean): Float = if (wide) 142f else 132f
  const val NOW_BUTTON = 92f

  /** The side of the touch of each arrow of the pill (Android's 48 dp), its drawing staying the card's (28 × 23). */
  const val ARROW_TOUCH = 48f

  /** The width of an arrow of the pill, as drawn. */
  const val ARROW_W = 28f

  /** The height of the row of the pill above the ribbon (the pill, 23 dp, at its top). */
  const val PILL_ROW = 25f

  /**
   * Where the touch of an arrow starts, from the top of the row of the pill: its [ARROW_TOUCH] end where the ribbon begins
   * (a touch on the ribbon is the ribbon's) and reach up over the gap and the title of the section, which take none.
   */
  const val ARROW_TOUCH_TOP = PILL_ROW - ARROW_TOUCH

  /**
   * Where the touches of the two arrows of a pill starting at [left] start ([ARROW_TOUCH] wide, each centred on its arrow): the
   * one of the later hour never reaches the « Maintenant » button ([NOW_BUTTON] kept at the right of a ribbon [w] wide), and
   * moves left over the words of the pill instead.
   */
  fun arrowTouches(left: Float, pill: Float, w: Float): Pair<Float, Float> {
    val earlier = left + ARROW_W / 2 - ARROW_TOUCH / 2
    val later = min(left + pill - ARROW_W / 2 + ARROW_TOUCH / 2, w - NOW_BUTTON) - ARROW_TOUCH
    return earlier to later
  }

  /** Where the pill of the cursor starts: under the hour chosen, stopping before the « Maintenant » button on the same row. */
  fun pillLeft(r: Ribbon, index: Int, wide: Boolean): Float {
    val pill = pillWidth(wide)
    return (r.x(index) - pill / 2).coerceIn(0f, max(0f, r.w - pill - NOW_BUTTON))
  }

  /** The ribbon of [b] in [w] dp from [now]; null with fewer than two hours. [wide]: the card's wide sizes. */
  fun ribbon(b: Beach, now: Long, offsetS: Int, w: Float, wide: Boolean = false, windUnit: String = Units.windUnit()): Ribbon? {
    val hours = ribbonHours(b, now)
    val n = hours.size
    if (n < 2) return null
    val sea = b.hours.associateBy { hourOf(it.timeUtc) }
    val a0 = hours.first() - 1800
    val span = (hours.last() + 1800 - a0).toFloat()
    fun x(t: Long) = ((t - a0) / span) * w
    val bw = 3600f / span * w
    val tides = hours.map { sea[it]?.tideM }
    val swells = hours.map { sea[it]?.swellM }
    val winds = hours.map { SeaScene.windAt(b, it) }
    val gustsV = hours.map { SeaScene.gustAt(b, it) }
    val hasTide = tides.count { it != null } >= 6
    val hasSwell = swells.count { it != null } >= rowFrom(b)
    val hasWind = winds.any { it != null } || gustsV.any { it != null }
    val dayH = 15f
    val fs = if (wide) 12f else 11f
    // On a phone, « PM » and its time have a line each: on one, « PM 22 h 58 » is as wide as the next high water is far, and the
    // hour alone (« PM 22 h ») read as the time.
    val tag = if (wide) 0f else 10f
    val tideH = if (hasTide) (if (wide) 80f else 72f + 2 * tag) else 0f
    val swellH = if (hasSwell) (if (wide) 48f else 46f) else 0f
    val windH = if (hasWind) (if (wide) 38f else 36f) else 0f
    val axisH = 14f
    val tTop = dayH
    val sTop = tTop + tideH
    val wTop = sTop + swellH
    val bottom = wTop + windH
    val h = bottom + axisH
    val night = Layer("t3", 0.13f)
    val baine = Layer("orange", 0.28f)
    val water = Layer("rain", 0.14f)
    val words = mutableListOf<RibbonWord>()
    // A word centred on x, moved to start or end at the edge when it would go past it (about 0.6 of the size a letter, halved).
    fun word(t: String, x: Float, y: Float, size: Float, tone: String, layers: List<Layer>, halo: Boolean = true) {
      val half = t.length * size * 0.31f + 2
      val anchor = if (x - half < 1) "start" else if (x + half > w - 1) "end" else "middle"
      val ax = when (anchor) { "start" -> max(x - half, 1f); "end" -> min(x + half, w - 1); else -> x }
      words += RibbonWord(t, ax, y, anchor, size, tone, layers, halo)
    }
    val boxes = mutableListOf<RibbonBox>()
    val midnights = mutableListOf<Float>()
    // the days: a line at each midnight of the place, and its name (today in the green of the hour); a name that would not end
    // before the right edge is left out, its line stays (the card's SVG cuts it, a Canvas does not: from about 1 h to 6 h in the
    // morning the fourth day began past the edge); late in the evening the name of the day under way, at the left edge, is left
    // out when it would touch the next one (the card writes both)
    val today = HomeBoard.localDay(now, offsetS)
    var first: RibbonWord? = null
    hours.forEachIndexed { i, t ->
      if (i == 0 || Math.floorMod(t + offsetS, 86_400L) < 3600) {
        val dx = if (i == 0) 0f else x(t)
        if (i > 0) midnights += dx
        val day = HomeBoard.localDay(t, offsetS)
        val name = RibbonWord(HomeBoard.dayName(day), dx + 3, dayH - 4, "start", fs, if (day == today) "accent" else "t2", emptyList(), false)
        if (i > 0 && name.x + name.text.length * fs * 0.6f > w - 1) return@forEachIndexed
        first?.let { f -> if (f.x + f.text.length * fs * 0.6f + 4 > name.x) words -= f }
        first = if (i == 0) name else null
        words += name
      }
    }
    // the nights
    hours.forEach { t -> if (sea[t]?.daylight == false) boxes += RibbonBox(x(t - 1800), tTop, bw + 0.4f, bottom - tTop, night.tone, night.alpha) }
    val rules = mutableListOf<Float>()
    val tideRuns = mutableListOf<List<Pair<Float, Float>>>()
    val dots = mutableListOf<Pair<Float, Float>>()
    var tideY: List<Float?> = List(n) { null }
    if (hasTide) {
      val ex = b.extremes.filter { it.heightM.isFinite() && it.timeUtc >= a0 && it.timeUtc <= a0 + span.toLong() }
      val vs = tides.filterNotNull() + ex.map { it.heightM }
      val lo = vs.min()
      val hi = vs.max()
      val top = tTop + 17 + tag
      val bot = sTop - 19 - tag
      fun y(v: Double) = (bot - ((v - lo) / max(hi - lo, 0.5)) * (bot - top)).toFloat()
      val coast = onBaineCoast(b)
      if (coast) {
        ex.filter { !it.high }.forEach { e ->
          val from = (e.timeUtc - 3 * 3600).coerceIn(a0, a0 + span.toLong())
          val to = (e.timeUtc + 3 * 3600).coerceIn(a0, a0 + span.toLong())
          if (to > from) boxes += RibbonBox(x(from), tTop, x(to) - x(from), tideH, baine.tone, baine.alpha)
        }
      }
      // runs of hours in a row: a gap in the tide is a gap in the line
      var run = mutableListOf<Pair<Float, Float>>()
      var last = Long.MIN_VALUE
      hours.forEachIndexed { i, t ->
        val v = tides[i] ?: return@forEachIndexed
        if (run.isNotEmpty() && t - last != 3600L) {
          tideRuns += run
          run = mutableListOf()
        }
        run += x(t) to y(v)
        last = t
      }
      if (run.isNotEmpty()) tideRuns += run
      tideRuns.removeAll { it.size < 2 }
      tideY = tides.map { v -> v?.let(::y) }
      // The words of the tide lie on the nights, the baïnes and the water of the tide, as the case may be.
      val under = listOfNotNull(night, if (coast) baine else null, water)
      // the high and low waters, each left out where it would touch the one before it or the key
      val gap = if (wide) 78f else 44f
      fun mark(high: Boolean) = if (high) Lang.pick("PM", "HW") else Lang.pick("BM", "LW")
      val key = if (coast) ribbonBainesKey() else ""
      val keyL = if (key.isNotEmpty()) w - 3 - key.length * (fs - 1) * 0.62f - 4 else w + 1
      val keyY = tTop + 11
      var lastHigh = -1e9f
      var lastLow = -1e9f
      var highEnd = -1e9f
      var lowEnd = -1e9f
      ex.forEach { e ->
        val ex0 = x(e.timeUtc)
        val ey = y(e.heightM)
        dots += ex0 to ey
        // the foot of the time: over the dot of a high water, under that of a low one, its mark over it
        val ly = if (e.high) ey - 7 else ey + 15 + tag
        val time = HomeBoard.hm(e.timeUtc, offsetS)
        val txt = if (wide) "${mark(e.high)}$NBSP$time" else time
        // The time alone is digits and narrow spaces: about half its size a letter.
        val half = if (wide) txt.length * fs * 0.31f + 2 else txt.length * fs * 0.26f + 1
        val left = if (ex0 - half < 1) 1f else if (ex0 + half > w - 1) w - 1 - 2 * half else ex0 - half
        if (ex0 - (if (e.high) lastHigh else lastLow) < gap || left < (if (e.high) highEnd else lowEnd) + 3) return@forEach
        if (left + 2 * half > keyL && ly > keyY - fs && ly - tag - fs < keyY) return@forEach
        if (e.high) {
          lastHigh = ex0
          highEnd = left + 2 * half
        } else {
          lastLow = ex0
          lowEnd = left + 2 * half
        }
        if (!wide) word(mark(e.high), left + half, ly - tag - 1, fs - 1, "text", under)
        word(txt, ex0, ly, fs, "text", under)
      }
      ex.filter { it.high }.forEach { e ->
        val k = TidePorts.coefficientOf(b.coefficients, e) ?: return@forEach
        word("${Lang.pick("c.", "coef ")}$k", x(e.timeUtc), y(e.heightM) + 16, fs, "rain", under)
      }
      if (key.isNotEmpty()) words += RibbonWord(key, w - 3, keyY, "end", fs - 1, "orange", listOf(night, baine), true)
      rules += sTop
    }
    // the swell, its word on a row of its own above its bars
    if (hasSwell) {
      val hsMax = max(2.5, swells.filterNotNull().max()) * 1.08
      val room = swellH - fs - 6
      words += RibbonWord(ribbonSwellLabel(b.listed == null), 3f, sTop + 12, "start", fs - 1, "t2", listOf(night), true)
      hours.forEachIndexed { i, t ->
        val m = swells[i] ?: return@forEachIndexed
        val s = sea.getValue(t)
        val bh = (m / hsMax).coerceIn(0.03, 1.0).toFloat() * room
        boxes += RibbonBox(x(t - 1800) + 0.5f, wTop - 2 - bh, max(bw - 1, 1f), bh, pointsTone(s.points, s.outOf), if (s.daylight != false) 0.95f else 0.38f, round = true)
      }
      rules += wTop
    }
    // the wind and its gusts
    val windRuns = mutableListOf<List<Pair<Float, Float>>>()
    val gustRuns = mutableListOf<List<Pair<Float, Float>>>()
    var windY: List<Float?> = List(n) { null }
    if (hasWind) {
      val top = wTop + 14
      val bot = bottom - 4
      val most = max(1.0, (winds.filterNotNull() + gustsV.filterNotNull()).maxOrNull() ?: 1.0)
      fun y(v: Double) = (bot - (v / most) * (bot - top)).toFloat()
      words += RibbonWord(ribbonWindLabel(windUnit), 3f, wTop + 12, "start", fs - 1, "t2", listOf(night), true)
      fun runs(values: List<Double?>, into: MutableList<List<Pair<Float, Float>>>) {
        var run = mutableListOf<Pair<Float, Float>>()
        var last = Long.MIN_VALUE
        hours.forEachIndexed { i, t ->
          val v = values[i]
          if (v == null) {
            if (run.isNotEmpty()) into += run
            run = mutableListOf()
            return@forEachIndexed
          }
          if (run.isNotEmpty() && t - last != 3600L) {
            into += run
            run = mutableListOf()
          }
          run += x(t) to y(v)
          last = t
        }
        if (run.isNotEmpty()) into += run
      }
      runs(gustsV, gustRuns)
      runs(winds, windRuns)
      windY = winds.map { v -> v?.let(::y) }
    }
    // the hours, every 6 hours where they have room, else every 12
    val every = if (3600f * 6 / span * w >= 44) 6 else 12
    hours.forEach { t ->
      if ((Math.floorMod(t + offsetS, 86_400L) / 3600) % every == 0L) word(HomeBoard.hourOnly(t, offsetS), x(t), h - 3, fs - 1, "t3", emptyList(), halo = false)
    }
    val nowX = if (now >= a0 && now <= a0 + span.toLong()) x(now) else null
    return Ribbon(w, h, hours, 0f, tTop, sTop, wTop, bottom, boxes, midnights, rules, tideRuns, sTop, dots, windRuns, gustRuns, words, nowX, tideY, windY)
  }

  // ---------------------------------------------------------------------------------------------------------- the credits

  private val PROVIDERS = listOf("Météo-France", "Vigicrues", "VigiEau", "MeteoAlarm", "Open-Meteo", "Copernicus", "SLF", "Avalanche.report", "FES2022", "REFMAR", "EOT20", "OpenStreetMap", "USGS", "EMSC", "NOAA", "ECMWF", "DWD")

  /** Credited by the spot's own data (its lifeguards, the nature of its bottom), on this page only. */
  private val SEA_PROVIDERS = listOf("GIP Littoral", "Shom")

  /** Credited by the survey of the sea floor, on the Surf tab only (« Shom - IGN, 2025 »). */
  private val FLOOR_PROVIDERS = listOf("Shom", "IGN")

  /**
   * « Données : Open-Meteo, Copernicus, EOT20… · relayées par Vigie »; null when no credit reads. With [floor] (the Surf tab,
   * which draws the sea floor), the survey's too.
   */
  fun credits(b: Beach, floor: Boolean = false): String? =
    names(b, floor).ifEmpty { null }?.joinToString(", ")?.let { Lang.pick("Données${NBSP}: $it · relayées par Vigie", "Data: $it · relayed by Vigie") }

  /** The first of them, in the folded line of the foot of the Plage tab (« Données : Open-Meteo, Copernicus, FES2022… »): [credits] has them all. */
  fun providers(b: Beach): String? =
    names(b, false).ifEmpty { null }?.let { n -> n.take(3).joinToString(", ") + if (n.size > 3) "…" else "" }?.let { Lang.pick("Données${NBSP}: $it", "Data: $it") }

  private fun names(b: Beach, floor: Boolean): List<String> {
    val all = listOfNotNull(b.forecastCredit, b.activitiesCredit, b.waterCredit).joinToString(" ")
    val spot = listOfNotNull(b.forecastCredit, b.activitiesCredit).joinToString(" ")
    val survey = if (floor) b.seabed?.credit.orEmpty() else ""
    return (PROVIDERS.filter { it in all } + SEA_PROVIDERS.filter { it in spot } + FLOOR_PROVIDERS.filter { it in survey }).distinct() +
        listOfNotNull(if (b.bathing?.quality in QUALITY) Lang.pick("ministère de la Santé (data.gouv.fr)", "French Ministry of Health (data.gouv.fr)") else null)
  }

  /** Pure view words for [SeaBoardView] (tested on the JVM). */
  fun waterLabel(): String = Lang.pick("eau", "water")
  fun tileOpenLabel(open: Boolean): String = if (open) Lang.pick("Revenir aux activités", "Back to activities") else Lang.pick("Voir de quoi la mer est faite", "See what the sea is made of")
  fun activitiesHeader(): String = Lang.pick("ACTIVITÉS", "ACTIVITIES")
  fun in24hLabel(): String = Lang.pick("dans les 24 h", "next 24 h")
  fun rulesNote(): String = Lang.pick("Règles de Vigie", "Vigie rules")
  fun slotBellLabel(followed: Boolean, name: String): String =
    if (followed) Lang.pick("Créneau $name : alerte réglée", "$name slot: alert set")
    else Lang.pick("Me prévenir d'un bon créneau de $name", "Alert me for a good $name slot")
  fun activitiesBack(): String = Lang.pick("Activités ›", "Activities ›")
}
