package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.SeaHour
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The Sea page of the Home Assistant card (`pageSea` of `vigie-card.js`, sketch « Mer · sous-menu des plages » chosen on
 * 2026-11-27), as pure functions so that the JVM tests it: a tab per followed spot, the name with the tide and the water, six
 * tiles (waves, swell, wind, the baïnes, the class of the water, the lifeguards or the sun), the verdicts of the activities
 * hour by hour, the tide of 24 hours and the next hours by 3 hours, then who the values are from. The words are the card's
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

  // ------------------------------------------------------------------------------------------------------------ the head

  /** The name, « La mer descend · basse mer 15 h 20 · coef. 85 (estimé) », and the water (« 15° ») when known. */
  data class Head(val name: String, val line: String?, val water: String?, val waterC: Double? = null)

  fun head(b: Beach, name: String, now: Long, offsetS: Int): Head {
    val h0 = hours(b, now).firstOrNull()
    val next = b.extremes.firstOrNull { it.timeUtc > now }
    val trend = h0?.tideTrend?.takeIf { it == "rising" || it == "falling" } ?: next?.let { if (it.high) "rising" else "falling" }
    val parts = mutableListOf<String>()
    if (trend != null) parts += if (trend == "rising") Lang.pick("La mer monte", "Rising tide") else Lang.pick("La mer descend", "Falling tide")
    if (next != null) parts += "${if (next.high) Lang.pick("pleine mer", "high tide") else Lang.pick("basse mer", "low tide")} ${HomeBoard.hm(next.timeUtc, offsetS)}"
    b.coefficients.minByOrNull { abs(it.brestHighWaterUtc - now) }?.let { parts += Lang.pick("coef. ${HomeBoard.fmt(it.value, 1)} (estimé)", "coeff. ${HomeBoard.fmt(it.value, 1)} (estimated)") }
    return Head(name, parts.takeIf { it.isNotEmpty() }?.joinToString(" · "), b.waterC?.let { "${HomeBoard.fmt(it)}°" }, b.waterC)
  }

  // ----------------------------------------------------------------------------------------------------------- the tiles

  /**
   * A tile: its name (a part of it may be coloured), its value with the arrow of [deg], and a line under it. [opens]: a touch
   * opens what the sea is made of in place of the activities (the waves and the swell, on a phone).
   */
  data class Tile(val key: List<Part>, val value: String, val tone: String, val deg: Double?, val detail: List<Part>, val opens: Boolean = false)

  /** The Douglas scale of the API (`classify_sea_state_douglas`), from the height of the waves at the spot. */
  fun seaState(m: Double): String =
    if (Lang.en) when {
      m < 0.1 -> "calm"
      m < 0.5 -> "smooth"
      m < 1.25 -> "slight"
      m < 2.5 -> "moderate"
      m < 4 -> "rough"
      m < 6 -> "high"
      else -> "phenomenal"
    } else when {
      m < 0.1 -> "calme"
      m < 0.5 -> "belle"
      m < 1.25 -> "agitée"
      m < 2.5 -> "forte"
      m < 4 -> "très forte"
      m < 6 -> "grosse"
      else -> "énorme"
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
   * The six tiles: what the sea, the swell and the wind do in the hour under way, then the baïnes, the class of the water and
   * the lifeguards, the sun on the tiles left. [level]: the shorter words, when a word of a tile would be cut (1: without the
   * directions in words, the arrows keep them; 2: without the state of the sea either, and the shorter names). [toParts]: the
   * waves and the swell open what the sea is made of ([parts]), the swell with its « › ».
   */
  fun tiles(b: Beach, now: Long, offsetS: Int, level: Int = 0, toParts: Boolean = false): List<Tile> {
    val h0 = hours(b, now).firstOrNull()
    val tight = level >= 2
    fun dir(deg: Double?) = if (level < 1 && deg != null) Lang.pick(FROM, FROM_EN)[sector(deg)] else null
    fun line(vararg p: String?) = listOf(Part(p.filterNotNull().filter { it.isNotEmpty() }.joinToString(" · ")))
    val tiles = mutableListOf<Tile>()
    h0?.waveM?.let { m ->
      val wWord = Lang.pick("Vagues", "Waves")
      val key = if (tight) wWord else "$wWord · ${seaState(m)}"
      tiles += Tile(listOf(Part(key)), "${HomeBoard.fmt(m, 1)}${NBSP}m", "text", h0.waveFromDeg, line(h0.wavePeriodS?.let { "${HomeBoard.fmt(it)}${NBSP}s" }, dir(h0.waveFromDeg)), toParts)
    }
    h0?.swellM?.let { m ->
      val sWord = Lang.pick("Houle", "Swell")
      val key = if (toParts) listOf(Part("$sWord "), Part("›", "accent", bold = true)) else listOf(Part(sWord))
      tiles += Tile(key, "${HomeBoard.fmt(m, 1)}${NBSP}m", "text", h0.swellFromDeg, line(h0.swellPeriodS?.let { "${HomeBoard.fmt(it)}${NBSP}s" }, dir(h0.swellFromDeg)), toParts)
    }
    h0?.windKmh?.let { v ->
      // The API says `cross-shore`; the words are keyed `cross_shore`, as in the card.
      val rk = h0.windRelative?.replace('-', '_')
      val rel =
        if (Lang.en) mapOf("onshore" to ("onshore" to "orange"), "offshore" to ("offshore" to "green"), "cross_shore" to ("cross-shore" to "t2"))[rk]
        else mapOf("onshore" to ("de mer" to "orange"), "offshore" to ("de terre" to "green"), "cross_shore" to ("le long de la côte" to "t2"))[rk]
      val wWord = Lang.pick("Vent", "Wind")
      val key = if (rel != null && !(tight && rk == "cross_shore")) listOf(Part("$wWord "), Part(rel.first, rel.second, bold = true)) else listOf(Part(wWord))
      val detail = mutableListOf<Part>()
      h0.gustKmh?.let { g ->
        detail += Part(Lang.pick("rafales ", "gusts "))
        detail += Part(HomeBoard.fmt(g), gustTone(g), bold = true)
      }
      dir(h0.windFromDeg)?.let { detail += Part(if (detail.isEmpty()) it else " · $it") }
      tiles += Tile(key, "${HomeBoard.fmt(v)}${NBSP}km/h", "wind", h0.windFromDeg, detail)
    }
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
    if (b.spot.lifeguarded == true) {
      tiles += Tile(
        listOf(Part(if (tight) Lang.pick("Surveillance", "Lifeguards") else Lang.pick("Plage surveillée", "Lifeguarded beach"))),
        Lang.pick("En saison", "Seasonal"),
        "text",
        null,
        listOf(Part(if (tight) Lang.pick("selon les jours", "some days") else Lang.pick("pas tous les jours", "not every day"))),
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

  /** The strong gusts: orange from 80 km/h, yellow from 60, else the colour of the words around. */
  fun gustTone(v: Double): String? = if (v >= 80) "orange" else if (v >= 60) "yellow" else null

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

  /** The hours over the strips: every quarter of the 24 hours from the one under way (compact 2-digit hours in English for 360 dp). */
  fun ticks(now: Long, offsetS: Int): List<String> =
    listOf(0, 6, 12, 18).map {
      val ts = hourFrom(now) + it * 3600L
      if (Lang.en) String.format(java.util.Locale.ROOT, "%02d", Math.floorMod(ts + offsetS, 86_400L) / 3600)
      else HomeBoard.hourOnly(ts, offsetS)
    }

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

  /** Lower, a part of the sea is « presque rien » and has no line. */
  private const val PART_MIN_M = 0.1

  /** The likely highest wave: about one in a thousand of a Rayleigh sea, 1.86 times the significant height. */
  private const val HMAX_FACTOR = 1.86

  private val PART_DIRS = listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
  private val PART_DIRS_EN = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

  /**
   * A part of the sea: its name and its kind (« Houle principale », « longue, du large »), its [tone] (`rain`, `night`,
   * `yellow`), its height (« 2,4 m », « – » when [none]) and what is known of it (« 9 s · de O »). On the rose, the end of its
   * line ([x], [y]), from the centre towards where it goes, as long as it is high; null without a line.
   */
  data class SeaPart(val name: String, val kind: String, val tone: String, val none: Boolean, val value: String, val right: String, val x: Float?, val y: Float?)

  /** A letter of the rose (N, E, S, O), centred on [x] with its baseline at [y]. */
  data class RoseLetter(val text: String, val x: Float, val y: Float)

  /**
   * What the sea is made of in the hour under way: its [title] (« La mer à 15 h »), the rose ([r] its radius, [s] the side of
   * its square), its letters, the three parts, its [note], and the [model] of the waves (« Météo-France ») for a wide page.
   * [bodyH]: on a phone, the height of the rows of the activities it stands in for (0 on a wide page).
   */
  data class SeaParts(val title: String, val r: Float, val s: Float, val letters: List<RoseLetter>, val parts: List<SeaPart>, val note: String, val model: String?, val bodyH: Float)

  /**
   * What the sea is made of in the hour under way (the card's `beachParts`, sketch B « La mer décomposée »): the primary swell,
   * the secondary swell and the wind sea, each with its height, its period and where it comes from, and a rose where each is a
   * line from the centre towards where it goes, as long as it is high. The model gives the wind sea neither a direction nor a
   * period: it is drawn along the wind, and the note says so. Null without the three heights. [bodyH]: see [SeaParts].
   */
  fun parts(b: Beach, now: Long, offsetS: Int, w: Float, bodyH: Float = 0f): SeaParts? {
    val h0 = hours(b, now).firstOrNull() ?: return null
    val sw1 = h0.swellM ?: return null
    val sw2 = h0.secondarySwellM ?: return null
    val ww = h0.windWaveM ?: return null
    val dirs = Lang.pick(PART_DIRS, PART_DIRS_EN)
    fun kind(s: Double?) =
      when {
        s == null -> ""
        s >= 10 -> Lang.pick("longue, du large", "long, offshore")
        s >= 7 -> Lang.pick("période moyenne", "medium period")
        else -> Lang.pick("période courte", "short period")
      }
    fun from(deg: Double?) = deg?.let { "${Lang.pick("de", "from")} ${dirs[sector(it)]}" }
    class Spec(val name: String, val m: Double, val kind: String, val s: Double?, val deg: Double?, val wind: Boolean, val tone: String)
    val specs =
      listOf(
        Spec(Lang.pick("Houle principale", "Primary swell"), sw1, kind(h0.swellPeriodS), h0.swellPeriodS, h0.swellFromDeg, false, "rain"),
        Spec(Lang.pick("Houle secondaire", "Secondary swell"), sw2, kind(h0.secondarySwellPeriodS), h0.secondarySwellPeriodS, h0.secondarySwellFromDeg, false, "night"),
        Spec(Lang.pick("Mer du vent", "Wind sea"), ww, Lang.pick("clapot local", "local chop"), null, h0.windFromDeg, true, "yellow"),
      )
    val r = Math.round(if (bodyH > 0) min(bodyH / 2 - 14, w * 0.2f - 30).coerceIn(28f, 66f) else (w * 0.2f - 26).coerceIn(38f, 66f)).toFloat()
    val side = r * 2 + 28
    val o = side / 2
    val top = max(3.0, ceil(specs.maxOf { it.m }))
    val letters =
      listOf(0, 2, 4, 6).map { k ->
        val a = Math.toRadians(k * 45.0)
        RoseLetter(dirs[k], round1(o + sin(a) * (r + 9)), round1(o - cos(a) * (r + 9) + 4))
      }
    val parts =
      specs.map { p ->
        val none = p.m < PART_MIN_M
        val right = if (none) "" else listOfNotNull(p.s?.let { "${HomeBoard.fmt(it)}${NBSP}s" }, if (p.wind) from(p.deg)?.let { "${Lang.pick("vent", "wind")} $it" } else from(p.deg)).joinToString(" · ")
        var x: Float? = null
        var y: Float? = null
        if (!none && p.deg != null) {
          val a = Math.toRadians((p.deg + 180) % 360)
          val len = p.m / top * r
          x = round1(o + sin(a) * len)
          y = round1(o - cos(a) * len)
        }
        SeaPart(p.name, if (none) Lang.pick("presque rien", "negligible") else p.kind, p.tone, none, if (none) "–" else "${HomeBoard.fmt(p.m, 1)}${NBSP}m", right, x, y)
      }
    val hs = h0.waveM
    val hmax = if (hs != null && hs >= PART_MIN_M) "${HomeBoard.fmt(hs * HMAX_FACTOR, 1)}${NBSP}m" else null
    val note =
      if (bodyH > 0) hmax?.let { Lang.pick("Mer du vent : sens du vent · vague max probable $it", "Wind sea: along wind · likely max wave $it") } ?: Lang.pick("Mer du vent : dans le sens du vent", "Wind sea: along wind direction")
      else Lang.pick(
        "Longueur des traits = hauteur ; la mer du vent suit le vent." + (hmax?.let { " Vague max probable : $it (une vague sur environ mille)." } ?: ""),
        "Line length = height; wind sea follows the wind." + (hmax?.let { " Likely max wave: $it (about 1 in 1,000)." } ?: ""),
      )
    val model = if (b.swellModel?.contains("MFWAM") == true) "Météo-France" else null
    return SeaParts(Lang.pick("La mer à ${HomeBoard.hourOnly(h0.timeUtc, offsetS)}", "Sea at ${HomeBoard.hourOnly(h0.timeUtc, offsetS)}"), r, side, letters, parts, note, model, bodyH)
  }

  /** The height the parts of the sea stand in for on a phone: the rows of the activities, three at least ([rowH] each). */
  fun partsHeight(b: Beach, rowH: Float = 34f): Float = max(3 * rowH, b.activities.size * rowH)

  private fun round1(v: Double): Float = (Math.round(v * 10) / 10.0).toFloat()

  // ------------------------------------------------------------------------------------------------------------- the tide

  /** A high or low water on the curve: its point, its words and where they are centred. */
  data class TideMark(val x: Float, val y: Float, val text: String, val low: Boolean, val textX: Float)

  /** An hour under the curve: its words, where they stand (`start`, `middle`, `end`) and whether it is the hour under way. */
  data class TideHour(val x: Float, val text: String, val anchor: String, val accent: Boolean)

  data class TideCurve(val w: Float, val h: Float, val points: List<Pair<Float, Float>>, val nowX: Float, val y0: Float, val y1: Float, val marks: List<TideMark>, val hours: List<TideHour>)

  /** The tide of the next 24 hours at the beach in [w] × [h] dp (`tideCurve` of the card); null with fewer than 6 heights. */
  fun tide(b: Beach, now: Long, offsetS: Int, w: Float, h: Float): TideCurve? {
    val pts0 = hours(b, now).filter { it.tideM != null && it.timeUtc >= now - 1800 && it.timeUtc <= now + 24 * 3600 }
    if (pts0.size < 6) return null
    val fs = 12f
    val y0 = 24f
    val y1 = h - 20
    val pad = 4f
    val t0 = pts0.first().timeUtc
    val t1 = pts0.last().timeUtc
    val amp = max(0.2, pts0.maxOf { abs(it.tideM!!) }) * 1.12
    fun x(t: Long) = pad + ((t - t0).toFloat() / (t1 - t0)) * (w - 2 * pad)
    fun y(v: Double) = (y1 - ((v + amp) / (2 * amp)) * (y1 - y0)).toFloat()
    val points = pts0.map { x(it.timeUtc) to y(it.tideM!!) }
    fun half(txt: String) = txt.length * (fs + 1) * 0.29f
    fun fit(px: Float, txt: String) = max(half(txt), min(w - half(txt), px))
    val taken = mutableListOf<Pair<Float, Float>>()
    val marks =
      b.extremes.filter { it.timeUtc in t0..t1 && it.heightM.isFinite() }.map { e ->
        val px = x(e.timeUtc)
        val txt = "${if (e.high) Lang.pick("PM", "HW") else Lang.pick("BM", "LW")} ${HomeBoard.hm(e.timeUtc, offsetS)}"
        val xt = fit(px, txt)
        if (!e.high) taken += (xt - half(txt)) to (xt + half(txt))
        TideMark(px, y(e.heightM), txt, !e.high, xt)
      }
    val hours =
      listOf(t0 to "start", (t0 + t1) / 2 to "middle", t1 to "end").mapIndexedNotNull { k, (t, a) ->
        val txt = HomeBoard.hourOnly(t, offsetS)
        val l = txt.length * fs * 0.6f
        val px = x(t)
        val g = when (a) { "start" -> px; "end" -> px - l; else -> px - l / 2 }
        if (taken.any { (p0, p1) -> g - 8 < p1 && p0 < g + l + 8 }) null else TideHour(px, txt, a, k == 0)
      }
    return TideCurve(w, h, points, x(now), y0, y1, marks, hours)
  }

  // ------------------------------------------------------------------------------------------------------------ the table

  /** A cell of the table: its words, its background (a tone and its strength, none for an empty one) and a wind arrow. */
  data class Cell(val text: String, val tone: String? = null, val alpha: Float = 0f, val deg: Double? = null)

  data class Table(val hours: List<String>, val waves: List<Cell>, val periods: List<Cell>, val winds: List<Cell>)

  /** The next hours by 3 hours (8 slots at most, 4 at least): the waves, their period and the wind, tinted by their strength. */
  fun table(b: Beach, now: Long, offsetS: Int): Table? {
    val from = hourFrom(now)
    val byTs = hours(b, now).associateBy { hourOf(it.timeUtc) }
    val slots = (0 until 8).map { from + it * 3 * 3600L }.filter { it in byTs }
    if (slots.size < 4) return null
    val list = slots.map { byTs.getValue(it) }
    fun wave(m: Double) = when { m >= 4 -> "red" to 0.42f; m >= 3 -> "orange" to 0.4f; m >= 2 -> "yellow" to 0.34f; m >= 1 -> "rain" to 0.3f; else -> "rain" to 0.14f }
    fun wind(v: Double) = when { v >= 80 -> "red" to 0.42f; v >= 60 -> "orange" to 0.4f; v >= 40 -> "yellow" to 0.34f; v >= 20 -> "wind" to 0.28f; else -> "wind" to 0.12f }
    return Table(
      hours = slots.map { ts ->
        if (Lang.en) "${String.format(Locale.ROOT, "%02d", Math.floorMod(ts + offsetS, 86_400L) / 3600)}h"
        else HomeBoard.hourOnly(ts, offsetS)
      },
      waves = list.map { h -> h.waveM?.let { m -> wave(m).let { (t, a) -> Cell(HomeBoard.fmt(m, 1), t, a) } } ?: Cell("–") },
      periods = list.map { h -> Cell(h.wavePeriodS?.let { HomeBoard.fmt(it) } ?: "–", "t4", 0.12f) },
      winds = list.map { h -> h.windKmh?.let { v -> wind(v).let { (t, a) -> Cell(HomeBoard.fmt(v), t, a, h.windFromDeg) } } ?: Cell("–") },
    )
  }

  // ---------------------------------------------------------------------------------------------------------- the credits

  private val PROVIDERS = listOf("Météo-France", "Vigicrues", "VigiEau", "MeteoAlarm", "Open-Meteo", "Copernicus", "SLF", "Avalanche.report", "EOT20", "OpenStreetMap", "USGS", "EMSC", "NOAA", "ECMWF", "DWD")

  /** Credited by the spot's own data (its lifeguards, the nature of its bottom), on this page only. */
  private val SEA_PROVIDERS = listOf("GIP Littoral", "Shom")

  /** « Données : Open-Meteo, Copernicus, EOT20… · relayées par Vigie »; null when no credit reads. */
  fun credits(b: Beach): String? {
    val all = listOfNotNull(b.forecastCredit, b.activitiesCredit, b.waterCredit).joinToString(" ")
    val spot = listOfNotNull(b.forecastCredit, b.activitiesCredit).joinToString(" ")
    val names = PROVIDERS.filter { it in all } + SEA_PROVIDERS.filter { it in spot } + listOfNotNull(if (b.bathing?.quality in QUALITY) Lang.pick("ministère de la Santé (data.gouv.fr)", "French Ministry of Health (data.gouv.fr)") else null)
    return if (names.isEmpty()) null else Lang.pick("Données${NBSP}: ${names.joinToString(", ")} · relayées par Vigie", "Data: ${names.joinToString(", ")} · relayed by Vigie")
  }

  /** Pure view words for [SeaBoardView] (tested on the JVM). */
  fun waterLabel(): String = Lang.pick("eau", "water")
  fun tileOpenLabel(open: Boolean): String = if (open) Lang.pick("Revenir aux activités", "Back to activities") else Lang.pick("Voir de quoi la mer est faite", "See what the sea is made of")
  fun activitiesHeader(): String = Lang.pick("ACTIVITÉS", "ACTIVITIES")
  fun in24hLabel(): String = Lang.pick("dans les 24 h", "next 24 h")
  fun rulesNote(): String = Lang.pick("Règles de Vigie, pas pour la sécurité ni la navigation", "Vigie rules, not for safety or navigation")
  fun slotBellLabel(followed: Boolean, name: String): String =
    if (followed) Lang.pick("Créneau $name : alerte réglée", "$name slot: alert set")
    else Lang.pick("Me prévenir d'un bon créneau de $name", "Alert me for a good $name slot")
  fun activitiesBack(): String = Lang.pick("Activités ›", "Activities ›")
  fun tideTitle(): String = Lang.pick("Marée · 24 h", "Tide · 24 h")
  fun notForNav(): String = Lang.pick("pas pour la navigation", "not for navigation")
  fun nextHoursTitle(): String = Lang.pick("Les prochaines heures", "Next hours")
  fun every3h(): String = Lang.pick("toutes les 3 h", "every 3 h")
  fun rowWaves(): String = Lang.pick("Vagues", "Waves")
  fun rowPeriod(): String = Lang.pick("Période", "Period")
  fun rowWind(): String = Lang.pick("Vent", "Wind")
}
