package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.BeachTide
import fr.auxfilsdesidees.vigie.data.DangerBand
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.Marine
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RatingBand
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.data.TideSources
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The words and the values of the Plages and Pistes tab (the sketches chosen by the author on 28/11/2026, lot 3 of the
 * journey plan): which tab the fourth one is at a place, the sea around, the tiles of a beach kept, the lifts and the
 * sentence of a ski area, its avalanche level at its heights. Pure: the view ([NearbyBoardView]) only draws what this says.
 */
object NearbyBoard {
  private const val NBSP = ' '

  // ------------------------------------------------------------------------------------------------------ the fourth tab

  /** What the fourth tab is at a place: the followed spots (« Mer »), the beaches (« Plages ») or the ski areas (« Pistes »). */
  enum class Fourth {
    Sea,
    Beaches,
    Ski,
  }

  /** A sea beach this close makes the tab « Plages ». */
  const val BEACH_KM = 3.0

  /** A ski area this close makes it « Pistes ». */
  const val SKI_KM = 15.0

  /**
   * « Mer » wherever spots are followed (the author's choice: they stay where they are); else « Plages » by the sea, « Pistes »
   * near a ski area, « Mer » again elsewhere (its « Choisir des spots »). A catalogue not read yet counts as empty.
   */
  fun fourth(followsSpots: Boolean, beaches: List<NearBeach>?, areas: List<SkiArea>?): Fourth =
    when {
      followsSpots -> Fourth.Sea
      beaches.orEmpty().any { it.sea && it.distanceKm <= BEACH_KM } -> Fourth.Beaches
      areas.orEmpty().any { it.distanceKm <= SKI_KM } -> Fourth.Ski
      else -> Fourth.Sea
    }

  // --------------------------------------------------------------------------------------------------------- words

  private val PREFIX = Regex("""^Plages?\s+(de\s+la\s+|de\s+l['’]\s*|des\s+|du\s+|de\s+|d['’]\s*)?""", RegexOption.IGNORE_CASE)
  private val TOWN = Regex("""\s*\([^)]*\)$""")

  /** The name of a chip or a row: « Grande Anse des Salines » for « Plage de Grande Anse des Salines », the town in brackets left out. */
  fun shortName(name: String): String = name.replace(TOWN, "").replace(PREFIX, "").replaceFirstChar { it.uppercaseChar() }.ifBlank { name }

  fun upperLocale(): Locale = Lang.pick(Locale.FRENCH, Locale.ENGLISH)

  fun aroundChip(): String = Lang.pick("Autour", "Around")

  fun readNote(nearName: String, serverUtc: Long, utcOffsetS: Int, sea: Boolean = true): String =
    if (Lang.en) "read ${Words.near(nearName)} at ${hm(serverUtc, utcOffsetS)}"
    else "${if (sea) "lue" else "lu"} ${Words.near(nearName)} à ${hm(serverUtc, utcOffsetS)}"

  fun waterKind(sea: Boolean, open: Boolean = false): String =
    if (sea && open) Lang.pick("mer ouverte", "open sea") else if (sea) Lang.pick("mer", "sea") else Lang.pick("lac ou rivière", "lake or river")

  fun beachWhere(distanceKm: Double, at: String, sea: Boolean, open: Boolean = false): String = "${km(distanceKm)} $at · ${waterKind(sea, open)}"

  fun moreAround(count: Int): String = Lang.pick("+ $count autour", "+$count around")

  fun starLabel(kept: Boolean): String =
    if (kept) Lang.pick("Ne plus garder", "Remove from saved") else Lang.pick("Garder", "Save")

  fun seaHereTitle(sea: Boolean = true): String = if (sea) Lang.pick("La mer ici", "Sea here") else Lang.pick("Le temps ici", "Weather here")

  fun beachesWithinTitle(count: Int): String =
    if (Lang.en) "$count ${if (count > 1) "beaches" else "beach"} within 14 km"
    else "$count plage${if (count > 1) "s" else ""} à moins de 14 km"

  fun seeOthers(count: Int): String =
    if (Lang.en) "see $count more" else "voir les $count autres"

  fun windShowersTitle(): String = Lang.pick("Le vent et les averses, 24 h", "Wind and showers, 24 h")

  fun aroundCredit(seaCredit: String?, provider: String?): String =
    listOfNotNull(
        Lang.pick("Plages : © les contributeurs d’OpenStreetMap (ODbL), IGN", "Beaches: © OpenStreetMap contributors (ODbL), IGN"),
        seaCredit?.let { Lang.pick("mer : $it", "sea: $it") },
        provider?.let { Lang.pick("temps : $it", "weather: $it") },
        Lang.pick("lever et coucher du soleil calculés par Vigie", "sunrise and sunset computed by Vigie"),
      )
      .joinToString(" · ")

  fun beachReadNote(serverUtc: Long, offsetS: Int, sea: Boolean = true): String =
    if (Lang.en) " · ${if (sea) "sea and weather" else "weather"} read at the beach at ${hm(serverUtc, offsetS)}"
    else " · ${if (sea) "mer et temps lus" else "temps lu"} à la plage à ${hm(serverUtc, offsetS)}"

  fun beachHoursTitle(): String = Lang.pick("24 heures à la plage", "24 hours at the beach")

  fun days7Title(): String = Lang.pick("7 jours", "7 days")

  fun days7Note(): String = Lang.pick("pluie, vent le plus fort, UV au plus", "rain, strongest wind, peak UV")

  /**
   * « marée calculée par Vigie avec FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS, doi.org/…, constantes arrondies) et REFMAR (Shom,
   * Licence Ouverte 2.0, refmar.shom.fr) »: its sources in short, with the links the answer's
   * `attribution` gives (`/v1/tides`; [TideSources]); when the app cannot say it all, their names then the `attribution` as the
   * API writes it; without a source when the answer names none.
   */
  fun tideCredit(model: String?, attribution: String? = null): String {
    val sources = TideSources.pointNames(model, attribution)
    val head =
      if (sources != null) Lang.pick("marée calculée par Vigie avec $sources", "tide computed by Vigie with $sources")
      else Lang.pick("marée calculée par Vigie", "tide computed by Vigie")
    return TideSources.rawCredit(model, attribution)?.let { head + Lang.pick(" : ", ": ") + it } ?: head
  }

  fun beachCredit(seaCredit: String?, provider: String?, tide: BeachTide?, hasQuality: Boolean): String =
    listOfNotNull(
        Lang.pick("Plage : © les contributeurs d’OpenStreetMap (ODbL), IGN", "Beach: © OpenStreetMap contributors (ODbL), IGN"),
        seaCredit?.let { Lang.pick("mer : $it", "sea: $it") },
        provider?.let { Lang.pick("temps : $it", "weather: $it") },
        tide?.let { tideCredit(it.model, it.attribution) },
        if (hasQuality) Lang.pick("eau de baignade : ministère de la Santé", "bathing water: French Ministry of Health") else null,
        Lang.pick("lever et coucher du soleil calculés par Vigie", "sunrise and sunset computed by Vigie"),
      )
      .joinToString(" · ")

  /** The credit of « À la plage » in the map's sheet: the weather under it has its own. */
  fun beachPartCredit(seaCredit: String?, tide: BeachTide?, hasQuality: Boolean): String =
    listOfNotNull(
        seaCredit?.let { Lang.pick("mer : $it", "sea: $it") },
        tide?.let { tideCredit(it.model, it.attribution) },
        if (hasQuality) Lang.pick("eau de baignade : ministère de la Santé", "bathing water: French Ministry of Health") else null,
      )
      .joinToString(" · ")
      .replaceFirstChar { it.uppercaseChar() }

  fun areasWithinTitle(count: Int): String =
    if (Lang.en) "$count ski ${if (count > 1) "areas" else "area"} within 15 km"
    else "$count domaine${if (count > 1) "s" else ""} à moins de 15 km"

  fun snowAlertLabel(thresholdCm: Int?): String =
    if (thresholdCm != null) Lang.pick("Prévenu dès $thresholdCm${NBSP}cm de neige fraîche", "Alert set at $thresholdCm${NBSP}cm of fresh snow")
    else Lang.pick("Me prévenir de la neige fraîche", "Alert me for fresh snow")

  fun heightTopTitle(topM: Int?): String =
    if (topM != null) Lang.pick("En haut · ${metres(topM)}", "Top · ${metres(topM)}")
    else Lang.pick("Sur le domaine", "On the area")

  fun heightBottomTitle(footM: Int?): String =
    Lang.pick("En bas · ${footM?.let(::metres) ?: ""}", "Bottom · ${footM?.let(::metres) ?: ""}")

  fun iso0Title(): String = Lang.pick("Iso 0", "0°C level")

  fun hoursTopTitle(): String = Lang.pick("24 heures en haut", "24 hours at the top")

  fun hoursBottomTitle(): String = Lang.pick("24 heures en bas", "24 hours at the bottom")

  /**
   * The wind of the hours and of the days of an area is the model's, 10 m above the ground of its cell: not the summit's, the wind
   * does not follow the height asked (the study of 2026-12-21). Said so wherever it is shown.
   */
  fun windAt10(): String = Lang.pick("vent à 10${NBSP}m", "wind at 10${NBSP}m")

  fun hoursTopNote(topM: Int?): String = listOfNotNull(topM?.let(::metres), windAt10()).joinToString(" · ")

  fun hoursBottomNote(footM: Int?, hasIso: Boolean): String =
    listOfNotNull(footM?.let(::metres), Lang.pick("iso 0 en km", "0°C level in km").takeIf { hasIso }, windAt10()).joinToString(" · ")

  fun daysTopTitle(): String = Lang.pick("7 jours en haut", "7 days at the top")

  fun daysTopNote(): String = Lang.pick("neige fraîche en cm · ", "fresh snow in cm · ") + windAt10()

  /**
   * The fresh snow of a day under its column, in cm: « 2,5 », and « 0 » for a day without any (under 0,1 cm): a value the API
   * gives, never a dash (the card's `snow_none` says it in words).
   */
  fun freshSnowUnder(cm: Double): String = if (cm >= 0.1) HomeBoard.fmt(cm, 1) else "0"

  fun skiCredit(bulletinAttribution: String?, snowCredit: String?, provider: String?): String =
    listOfNotNull(
        Lang.pick("Domaines : © les contributeurs d’OpenStreetMap (ODbL)", "Ski areas: © OpenStreetMap contributors (ODbL)"),
        Lang.pick("remontées et altitudes : IGN", "lifts and elevations: IGN"),
        bulletinAttribution?.let { attr ->
          val src = if (attr.startsWith("Météo-France")) "Météo-France (BRA)" else attr
          Lang.pick("avalanches : $src", "avalanches: $src")
        },
        snowCredit,
        provider?.let { Lang.pick("temps : $it", "weather: $it") },
      )
      .joinToString(" · ")

  fun snowGroundTitle(): String = Lang.pick("Neige au sol · du pied au sommet", "Snow on the ground · base to top")

  fun noSnowLabel(): String = Lang.pick("pas de neige", "no snow")

  fun feelsWindLine(feelsLikeC: Double?, windKmh: Double?): String =
    listOfNotNull(
        feelsLikeC?.let { Lang.pick("ressenti ${Units.deg(it)}", "feels like ${Units.deg(it)}") },
        windKmh?.let { Lang.pick("vent (10${NBSP}m) ${Units.speed(it)}", "wind (10${NBSP}m) ${Units.speed(it)}") },
      )
      .joinToString(" · ")

  fun higherUpLabel(max: Int): String = Lang.pick("$max plus haut", "$max higher up")

  fun massifLabel(region: String): String = Lang.pick("massif $region", "$region massif")

  fun bulletinTitle(region: String?): String =
    Lang.pick("Bulletin avalanches", "Avalanche bulletin") + (region?.let { " · $it" } ?: "")

  fun highShort(): String = Lang.pick("haut", "top")

  fun lowShort(): String = Lang.pick("bas", "base")

  fun quote(text: String): String = if (Lang.en) "“${text.trim()}”" else "« ${text.trim()} »"

  fun trendColon(): String = if (Lang.en) ": " else " : "

  fun readFullBulletin(): String = Lang.pick("lire tout le bulletin", "read full bulletin")

  fun roseWest(): String = Lang.pick("O", "W")

  /** « 1,0 km » (« 1.0 km » in English): always one decimal, as the list of beaches writes it. */
  fun km(d: Double): String {
    val s = String.format(Locale.ROOT, "%.1f", d)
    return (if (Lang.en) s else s.replace('.', ',')) + "${NBSP}km"
  }

  /** « 2 514 » (« 2,514 » in English): a height with the thousands separator. */
  fun thousands(n: Int): String {
    val s = kotlin.math.abs(n).toString()
    val sep = if (Lang.en) "," else NBSP.toString()
    val out = s.reversed().chunked(3).joinToString(sep).reversed()
    return if (n < 0) "-$out" else out
  }

  fun metres(m: Int): String = "${thousands(m)}${NBSP}m"

  /** « 14 h 47 » that never breaks at the end of a line (the Accueil's clock writes it with plain spaces). */
  fun hm(ts: Long, offsetS: Int): String = HomeBoard.hm(ts, offsetS).replace(' ', NBSP)

  private val AT = listOf("au nord", "au nord-est", "à l’est", "au sud-est", "au sud", "au sud-ouest", "à l’ouest", "au nord-ouest")
  private val AT_EN = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
  private val TO = listOf("vers le nord", "vers le nord-est", "vers l’est", "vers le sud-est", "vers le sud", "vers le sud-ouest", "vers l’ouest", "vers le nord-ouest")
  private val TO_EN = listOf("northward", "north-eastward", "eastward", "south-eastward", "southward", "south-westward", "westward", "north-westward")

  /** Where a beach is from the place: « au sud », « à l’ouest » (« south », « west » in English). */
  fun at(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): String =
    Lang.pick(AT, AT_EN)[SeaBoard.sector(BeachParser.bearingDeg(fromLat, fromLon, toLat, toLon))]

  /** Where a current goes: « vers l’ouest » (« westward » in English). */
  fun towards(deg: Double): String = Lang.pick(TO, TO_EN)[SeaBoard.sector(deg)]

  /** The word and the tone of a UV index (WHO's scale). */
  fun uv(v: Double): Pair<String, String> =
    when {
      v < 3 -> Lang.pick("faible", "low") to "green"
      v < 6 -> Lang.pick("modéré", "moderate") to "yellow"
      v < 8 -> Lang.pick("fort", "high") to "orange"
      v < 11 -> Lang.pick("très fort", "very high") to "red"
      else -> Lang.pick("extrême", "extreme") to "red"
    }

  private val DAY_FULL = listOf("jeudi", "vendredi", "samedi", "dimanche", "lundi", "mardi", "mercredi") // 1970-01-01 was a Thursday
  private val DAY_FULL_EN = listOf("Thursday", "Friday", "Saturday", "Sunday", "Monday", "Tuesday", "Wednesday")

  /** « demain », else the day's full name (« jeudi »); « tomorrow » or « Thursday » in English. */
  fun dayFull(day: Long, today: Long): String =
    if (day == today + 1) Lang.pick("demain", "tomorrow") else Lang.pick(DAY_FULL, DAY_FULL_EN)[Math.floorMod(day, 7L).toInt()]

  /** « ce matin », « cet après-midi », « ce soir », « cette nuit », at the place. */
  fun moment(now: Long, offsetS: Int): String =
    when (Math.floorMod(now + offsetS, 86_400L) / 3600) {
      in 5..11 -> Lang.pick("ce matin", "this morning")
      in 12..17 -> Lang.pick("cet après-midi", "this afternoon")
      in 18..22 -> Lang.pick("ce soir", "this evening")
      else -> Lang.pick("cette nuit", "tonight")
    }

  /** A piece of a line: its text, a tone (`green`, `yellow`, `orange`, `red`, `t3`…) or the colour of a temperature, bold or not. */
  data class Part(val text: String, val tone: String? = null, val tempC: Double? = null, val bold: Boolean = false)

  // ---------------------------------------------------------------------------------------------------- rain and sun

  /**
   * The rain of the next hours: [now] when it rains in the hour under way ([mmNow] mm, null when only the radar sees it), else when the first rain starts
   * ([firstUtc], null when none comes in the [span] hours read), and when it is likely before that without an amount ([likelyUtc]).
   */
  data class Showers(val now: Boolean, val firstUtc: Long?, val span: Int, val mmNow: Double?, val likelyUtc: Long? = null) {
    /** Until when it is dry; null when it stays so. */
    val dryTo: Long? = likelyUtc ?: firstUtc
  }

  fun showers(p: PointNow, now: Long): Showers? {
    val hours = p.hours.filter { it.timeUtc + 3600 > now }.take(24)
    if (hours.isEmpty() || hours.all { it.rainMm == null }) return null
    val first = hours.firstOrNull { (it.rainMm ?: 0.0) >= 0.1 }
    val under = first != null && first.timeUtc <= now
    val seen = p.rainSoon?.measuredNow(now) == true
    val likely = HomeBoard.likelyRain(p, now, now, first?.timeUtc ?: (hours.last().timeUtc + 3600))?.from
    return Showers(under || seen, first?.timeUtc, hours.size, if (under) first?.rainMm else null, likely)
  }

  /** The next sunset while the sun is up (« coucher »), else the next sunrise (« lever »); null without the point. */
  fun sun(p: PointNow, now: Long): Pair<String, String>? {
    val s = HomeBoard.sunTimes(p, now) ?: return null
    return if (s.up) s.set?.let { hm(it, p.utcOffsetS) to Lang.pick("coucher", "sunset") } else s.rise?.let { hm(it, p.utcOffsetS) to Lang.pick("lever", "sunrise") }
  }

  // ----------------------------------------------------------------------------------------------------- the sea around

  /**
   * The beach by the sea nearest to the place when it does not tell the sea ([NearBeach.tellsSea]), else null. The sea read at the
   * place is that of the open sea off the coast: beside a marine lake, its waves are not those of the water there.
   */
  fun calmBeach(beaches: List<NearBeach>, lat: Double, lon: Double): NearBeach? =
    beaches.filter { it.sea }.minByOrNull { Geo.km(lat, lon, it.lat, it.lon) }?.takeIf { !it.tellsSea }

  /**
   * Why « Autour » has no sea, and that a beach of the list has its own when one does. [drawn]: the beach of the open sea the page
   * draws all the same, its waves with it; the two beaches are then named, so that no word denies the drawing (nor the list, whose
   * distances are those of the rounded point asked of the API: the beach judged the nearest may not be its first).
   */
  fun calmNote(beaches: List<NearBeach>, nearest: NearBeach? = null, drawn: NearBeach? = null): String {
    if (nearest != null && drawn != null)
      return Lang.pick(
        "Le dessin montre la mer ouverte, à ${Words.km(drawn.distanceKm)} (${drawn.name}). Vigie ne donne pas de vagues pour la plage d’à côté (${nearest.name})${NBSP}: elle est abritée, ou son exposition n’est pas connue.",
        "The drawing shows the open sea, ${Words.km(drawn.distanceKm)} away (${drawn.name}). Vigie gives no waves for the beach close by (${nearest.name}): it is sheltered, or its exposure is not known.",
      )
    val why =
      Lang.pick(
        "Pas de vagues ici${NBSP}: la plage la plus proche est abritée, ou Vigie ne sait pas si elle donne sur la mer ouverte.",
        "No waves here: the nearest beach is sheltered, or Vigie does not know whether it faces the open sea.",
      )
    val open = Lang.pick(" Celles de la liste marquées « mer ouverte » donnent les leurs.", " Those marked “open sea” in the list give theirs.")
    return if (beaches.any { it.openSea == true }) why + open else why
  }

  /** The weather read at a place or a beach, without the sea where it is not that of the water there. */
  fun withSea(p: PointNow, sea: Boolean): PointNow = if (sea) p else p.copy(marine = null)

  /** A small value of « La mer ici »: big, a word under it, its colour. */
  data class Mini(val value: String, val label: String, val tone: String? = null, val tempC: Double? = null)

  /** The sea and the sky of the place, eight values at most, each only when the API gives it. */
  fun seaAround(p: PointNow, now: Long): List<Mini> {
    val m = p.marine
    val out = ArrayList<Mini>()
    m?.waveM?.let { out += Mini(Units.sea(it), Lang.pick("mer ", "sea ") + SeaBoard.seaState(it)) }
    m?.swellM?.let { h -> out += Mini(Units.sea(h), Lang.pick("houle", "swell") + (m.swellPeriodS?.let { " · ${HomeBoard.fmt(it)}${NBSP}s" } ?: "")) }
    m?.waterC?.let { out += Mini(Units.deg(it), Lang.pick("eau", "water"), tempC = it) }
    p.windKmh?.let { w -> out += Mini(Units.windFigure(w), Units.windUnit() + (p.windDeg?.let { " ${SeaBoard.from(it)}" } ?: ""), WindScale.tileTone(w)) }
    p.gustKmh?.let { out += Mini(Units.windFigure(it), DetailsBoard.gustsUnitLabel(), WindScale.tileTone(it)) }
    p.uvIndex?.let { val (word, tone) = uv(it); out += Mini("UV ${HomeBoard.fmt(it)}", word, tone) }
    showers(p, now)?.let { s ->
      out +=
        when {
          s.now -> Mini(Lang.pick("pluie", "rain"), Lang.pick("en ce moment", "right now"), "rain")
          s.likelyUtc != null && s.likelyUtc <= now -> Mini(Lang.pick("pluie", "rain"), "possible", "rain")
          s.dryTo != null -> Mini(Lang.pick("sec", "dry"), Lang.pick("jusqu’à ${hm(s.dryTo, p.utcOffsetS)}", "until ${hm(s.dryTo, p.utcOffsetS)}"))
          else -> Mini(Lang.pick("sec", "dry"), Lang.pick("sur ${s.span}${NBSP}h", "for ${s.span}${NBSP}h"))
        }
    }
    sun(p, now)?.let { (at, word) -> out += Mini(at, word, "sun") }
    return out
  }

  // ------------------------------------------------------------------------------------------------------- a beach kept

  /**
   * A tile of a beach kept: its name in capitals, its value (and unit), a line under it; [detailTempC] the temperature written in
   * that line (the feels-like), in the colour of its temperature as the card writes it; [detailGustKmh] the gust written there, in
   * the colour of its step.
   */
  data class Tile(
    val key: String,
    val value: String,
    val unit: String? = null,
    val detail: String = "",
    val tone: String? = null,
    val tempC: Double? = null,
    val detailTempC: Double? = null,
    val detailGustKmh: Double? = null,
  )

  /**
   * The tiles of a beach kept, three a row: the sea, the swell, the water, the wind, the air, the UV, the showers, the current
   * and the sun; the tide and the bathing water where Vigie has them (France). Each only when the API gives it.
   */
  fun beachTiles(p: PointNow, now: Long, tide: BeachTide?, quality: String?): List<Tile> {
    val off = p.utcOffsetS
    val m = p.marine
    val out = ArrayList<Tile>()
    out += listOfNotNull(wavesTile(m), swellTile(m), waterTile(m))
    p.windKmh?.let { w ->
      val more = listOfNotNull(p.windDeg?.let(SeaBoard::from), p.gustKmh?.let { Lang.pick("raf. ${Units.windFigure(it)}", "gusts ${Units.windFigure(it)}") })
      out += Tile(Lang.pick("Vent", "Wind"), Units.windFigure(w), Units.windUnit(), more.joinToString(" · "), WindScale.tileTone(w), detailGustKmh = p.gustKmh)
    }
    p.tempC?.let { t ->
      val feels = p.feelsLikeC.takeIf { p.humidityPct == null }
      val more =
        p.humidityPct?.let { Lang.pick("humidité ${HomeBoard.fmt(it)}${NBSP}%", "humidity ${HomeBoard.fmt(it)}${NBSP}%") }
          ?: feels?.let { Lang.pick("ressenti ${Units.deg(it)}", "feels like ${Units.deg(it)}") }
          ?: ""
      out += Tile("Air", Units.deg(t), detail = more, tempC = t, detailTempC = feels)
    }
    uvTile(p, now)?.let { out += it }
    showers(p, now)?.let { s ->
      out +=
        when {
          s.now -> Tile(Lang.pick("Averses", "Showers"), Lang.pick("en cours", "now"), detail = s.mmNow?.let { Lang.pick("${HomeBoard.fmt(it, 1)}${NBSP}mm cette heure", "${HomeBoard.fmt(it, 1)}${NBSP}mm this hour") } ?: "", tone = "rain")
          s.firstUtc != null -> Tile(Lang.pick("Averses", "Showers"), Lang.pick("aucune", "none"), detail = Lang.pick("prévue avant ${hm(s.firstUtc, off)}", "expected before ${hm(s.firstUtc, off)}"))
          else -> Tile(Lang.pick("Averses", "Showers"), Lang.pick("aucune", "none"), detail = Lang.pick("sur ${s.span}${NBSP}h", "for ${s.span}${NBSP}h"))
        }
    }
    m?.currentKmh?.let { c -> out += Tile(Lang.pick("Courant", "Current"), Units.windFigure(c, digits = 1), Units.windUnit(), m.currentToDeg?.let(::towards) ?: "") }
    sun(p, now)?.let { (at, word) -> out += Tile(Lang.pick("Soleil", "Sun"), at, detail = word, tone = "sun") }
    out += listOfNotNull(tideTile(tide, now, off), bathingTile(quality))
    return out
  }

  private fun wavesTile(m: Marine?): Tile? =
    m?.waveM?.let { h ->
      val more = listOfNotNull(SeaBoard.seaState(h), m.waveFromDeg?.let(SeaBoard::from), m.wavePeriodS?.let { "${HomeBoard.fmt(it)}${NBSP}s" })
      Tile(Lang.pick("Mer", "Sea"), Units.sea(h), detail = more.joinToString(" · "))
    }

  private fun swellTile(m: Marine?): Tile? =
    m?.swellM?.let { h ->
      val more = listOfNotNull(m.swellFromDeg?.let(SeaBoard::from), m.swellPeriodS?.let { "${HomeBoard.fmt(it)}${NBSP}s" })
      Tile(Lang.pick("Houle", "Swell"), Units.sea(h), detail = more.joinToString(" · "))
    }

  private fun waterTile(m: Marine?): Tile? =
    m?.waterC?.let { Tile(Lang.pick("Eau", "Water"), Units.deg(it), detail = Lang.pick("en surface", "at surface"), tempC = it) }

  private fun uvTile(p: PointNow, now: Long): Tile? =
    p.uvIndex?.let { u ->
      val (word, tone) = uv(u)
      val today = HomeBoard.localDay(now, p.utcOffsetS)
      val max = p.days.firstOrNull { HomeBoard.dayOf(it.date) == today }?.uvMax
      Tile("UV", HomeBoard.fmt(u), detail = word + (max?.let { Lang.pick(" · ${HomeBoard.fmt(it)} au plus", " · peak ${HomeBoard.fmt(it)}") } ?: ""), tone = tone)
    }

  /** The high and low waters of a [tide] still to come at [now], the first one first, whether each is high beside its time. */
  private fun waters(tide: BeachTide?, now: Long): List<Pair<Long, Boolean>> =
    listOfNotNull(tide?.nextHigh?.let { it to true }, tide?.nextLow?.let { it to false }).filter { it.first > now }.sortedBy { it.first }

  /** The next water at [now], not at the time of the read: once it is past, the sea has turned and the other one comes. */
  private fun tideTile(tide: BeachTide?, now: Long, offsetS: Int): Tile? {
    val t = tide ?: return null
    if (t.hardly) return Tile(Lang.pick("Marée", "Tide"), Lang.pick("faible", "weak"), detail = Lang.pick("presque pas de marée", "hardly any tide"), tone = "rain")
    val next = waters(t, now).firstOrNull() ?: return null
    val turned = listOfNotNull(t.nextHigh, t.nextLow).any { it <= now }
    val rising = if (turned) next.second else t.rising
    val coefficient = if (turned) TidePorts.coefficientOf(t.coefficients, TideExtreme(next.first, next.second, 0.0)) else t.coefficient
    val more = listOfNotNull(rising?.let { if (it) Lang.pick("monte", "rising") else Lang.pick("descend", "falling") }, coefficient?.let { "${Lang.pick("coef.", "coeff.")} $it" })
    return Tile(if (next.second) Lang.pick("Pleine mer", "High tide") else Lang.pick("Basse mer", "Low tide"), hm(next.first, offsetS), detail = more.joinToString(" · "), tone = "rain")
  }

  private fun bathingTile(quality: String?): Tile? =
    SeaBoard.quality(quality)?.let { (word, tone) -> Tile(Lang.pick("Baignade", "Bathing"), word, detail = Lang.pick("qualité de l’eau", "water quality"), tone = tone) }

  /**
   * What the map's sheet of a beach adds over its weather, as the Home Assistant card and the site do: the next high and low
   * waters first (what its pill draws), then the waves, the water, the UV and the bathing water. The rest is in the weather under
   * them. Without a [tide] (a beach of a lake, or the tides not read), nothing of the sea: the weather of a lake beside the coast
   * has the waves of the ocean.
   */
  fun beachSheetTiles(p: PointNow, now: Long, tide: BeachTide?, quality: String?): List<Tile> {
    val off = p.utcOffsetS
    val sea = p.marine.takeIf { tide != null }
    val first = tideTile(tide, now, off)
    val after = waters(tide, now).getOrNull(1)?.let { (at, high) -> Tile(if (high) Lang.pick("Pleine mer", "High tide") else Lang.pick("Basse mer", "Low tide"), hm(at, off), detail = Lang.pick("ensuite", "then"), tone = "rain") }
    return listOfNotNull(first, after, wavesTile(sea), waterTile(sea), uvTile(p, now), bathingTile(quality))
  }

  /**
   * The weather of a beach as its part of the sheet may tell it. The phone shows its copy first and keeps it without a network: once
   * it was read more than [BEACH_FRESH_S] ago ([readUtc]), its waves, its water and its UV are those of another moment, and are left
   * out; the tide, computed ahead, stays.
   */
  fun beachNow(p: PointNow, readUtc: Long, now: Long): PointNow = if (now - readUtc < BEACH_FRESH_S) p else p.copy(marine = null, uvIndex = null)

  /** What the page of a beach shows of its weather, its words as its drawing; [seaLeftOut]: it had a sea, too old to be told. */
  data class BeachShown(val point: PointNow, val seaLeftOut: Boolean)

  /**
   * The weather a page shows of the beach read ([p]): where that beach is [drawn], its sea is left out once old ([beachNow]), so that no
   * word tells waves its drawing no longer has; the other pages show it as it was read, with when.
   */
  fun beachShown(p: PointNow, drawn: Boolean, now: Long): BeachShown {
    val shown = if (drawn) beachNow(p, p.serverUtc, now) else p
    return BeachShown(shown, seaLeftOut = p.marine != null && shown.marine == null)
  }

  /** « lu à 14 h 02 », beside the title while something read is shown; empty otherwise. */
  fun beachPartNote(p: PointNow, tide: BeachTide?): String =
    if (p.uvIndex == null && (tide == null || p.marine == null)) "" else Lang.pick("lu à ${hm(p.serverUtc, p.utcOffsetS)}", "read at ${hm(p.serverUtc, p.utcOffsetS)}")

  const val BEACH_FRESH_S = 3 * 3600L

  /** « Neige au sommet : 1,58 m (modèle du 16 déc.) » over the weather of a ski area in the map's sheet; null when it is not known. */
  fun snowAtTop(topCm: Int?, day: String?): String? {
    val cm = topCm ?: return null
    val (_, m, d) = day?.let(PlaceBoard::isoParts) ?: return null
    val depth = if (cm == 0) Lang.pick("aucune", "none") else PlaceBoard.snowDepth(cm.toDouble())
    val date = "$d ${PlaceBoard.monthShort(m)}"
    return Lang.pick("Neige au sommet${NBSP}: $depth (modèle du $date)", "Snow at the top: $depth (model of $date)")
  }

  fun atBeachTitle(): String = Lang.pick("À la plage", "At the beach")

  // ------------------------------------------------------------------------------------------------------ a ski area

  /** « 16 remontées (4 télécabines, 8 télésièges, 4 téléskis) · 1 053 à 2 514 m · à 0,2 km ». */
  fun areaLine(a: SkiArea): String {
    val kinds = liftKinds(a)
    val lifts =
      a.lifts?.takeIf { it > 0 }?.let { l ->
        val word = if (Lang.en) "lift${if (l > 1) "s" else ""}" else "remontée${if (l > 1) "s" else ""}"
        "$l $word" + (if (kinds.isNotEmpty()) " (${kinds.joinToString(", ")})" else "")
      }
    val heights =
      when {
        a.footM != null && a.topM != null && a.topM > a.footM -> "${thousands(a.footM)} ${Lang.pick("à", "to")} ${metres(a.topM)}"
        a.topM != null -> metres(a.topM)
        a.footM != null -> metres(a.footM)
        else -> null
      }
    return listOfNotNull(lifts, heights, away(a)).joinToString(" · ")
  }

  /** « 4 télécabines, 8 télésièges, 4 téléskis · à 0,2 km »: what [areaLine] says that the tiles of a cover do not. */
  fun areaRest(a: SkiArea): String = listOfNotNull(liftKinds(a).joinToString(", ").ifEmpty { null }, away(a)).joinToString(" · ")

  private fun liftKinds(a: SkiArea): List<String> {
    fun n(k: Int, one: String, many: String) = if (k <= 0) null else "$k ${if (k == 1) one else many}"
    return listOfNotNull(
      n(a.gondolas, Lang.pick("télécabine", "gondola"), Lang.pick("télécabines", "gondolas")),
      n(a.chairs, Lang.pick("télésiège", "chairlift"), Lang.pick("télésièges", "chairlifts")),
      n(a.drags, Lang.pick("téléski", "drag lift"), Lang.pick("téléskis", "drag lifts")),
    )
  }

  /** The place on the area itself (its distance 0): « sur le domaine » rather than « à 0,0 km ». */
  private fun away(a: SkiArea): String =
    if (a.distanceKm < 0.05) Lang.pick("sur le domaine", "on the area") else Lang.pick("à ${km(a.distanceKm)}", "${km(a.distanceKm)} away")

  /** The level of the bulletin on the area: the higher of its foot and its top, the highest of the bulletin without heights. */
  fun areaLevel(a: SkiArea, b: AvalancheBulletin): Int? {
    val heights = listOfNotNull(a.footM, a.topM)
    if (heights.isEmpty()) return b.maxLevel
    return heights.mapNotNull(b::levelAt).maxOrNull()
  }

  /** The bands of altitude worth a line: only when the danger changes with the altitude. */
  private fun altitudeBands(ratings: List<DangerBand>): List<RatingBand> {
    val bands = ratings.filter { it.lowerM != null || it.upperM != null }
    return if (bands.size > 1 && bands.map { it.level }.toSet().size > 1)
      bands.map { RatingBand(it.level, it.lowerM, it.upperM, it.period) }
    else emptyList()
  }

  private fun heightRank(r: RatingBand): Int =
    when {
      r.lowerM != null -> 0
      r.upperM != null -> 1
      else -> 2
    }

  private fun periodRank(period: String?): Int =
    when (period) {
      "earlier" -> 0
      "later" -> 2
      else -> 1
    }

  /**
   * The bands of a bulletin worth a line (same rule as the site's `ratingBands` in `avalanches.ts` / vigie-api#380):
   * without `earlier`/`later`, only when the danger changes with the altitude; with them, every band with its part of the day,
   * upper bands first and each in the order of its day, the same level at both parts merged into one whole-day line, and a
   * trailing maximum line when every band stays under [AvalancheBulletin.maxLevel].
   */
  fun ratingBands(b: AvalancheBulletin): List<RatingBand> {
    if (b.bands.none { it.period != null }) return altitudeBands(b.bands)
    val kept = LinkedHashMap<String, RatingBand>()
    for (r in b.bands) {
      val key = "${r.level}|${r.lowerM ?: ""}|${r.upperM ?: ""}"
      val had = kept[key]
      if (had == null) kept[key] = RatingBand(r.level, r.lowerM, r.upperM, r.period)
      else if (had.period != r.period) kept[key] = had.copy(period = null)
    }
    val bands = kept.values.toMutableList()
    if (bands.none { it.period != null }) {
      return altitudeBands(bands.map { DangerBand(it.level, it.lowerM, it.upperM, it.period) })
    }
    bands.sortWith(compareBy<RatingBand>({ heightRank(it) }, { periodRank(it.period) }, { -it.level }))
    val most = bands.maxOf { it.level }
    if (b.maxLevel != null && most < b.maxLevel) {
      bands += RatingBand(b.maxLevel, null, null, peak = true)
    }
    return bands
  }

  /** Whether the lines of a bulletin say its danger changes during the day. */
  fun changesInTheDay(bands: List<RatingBand>): Boolean = bands.any { it.period != null || it.peak }

  /**
   * The bands to draw over the altitude: the bulletin's own when its danger does not change during the day. When it does, the
   * highest level each height reaches in the day (so the drawing never says less than the words beside it), neighbours of one level joined: the bulletin gives no hour for "earlier" and "later", so no hour can choose.
   */
  fun chartBands(b: AvalancheBulletin): List<DangerBand> {
    if (b.bands.none { it.period != null }) return b.bands
    val out = mutableListOf<DangerBand>()
    val edges = listOf(null) + b.bands.flatMap { listOfNotNull(it.lowerM, it.upperM) }.distinct().sorted() + null
    for ((lo, hi) in edges.zipWithNext()) {
      val held = b.bands.filter { (it.lowerM ?: Int.MIN_VALUE) <= (lo ?: Int.MIN_VALUE) && (hi ?: Int.MAX_VALUE) <= (it.upperM ?: Int.MAX_VALUE) }
      if (held.isEmpty()) continue
      // Not levelAt, which reads the lower of two bands split at the treeline: they have no height here, and hold every one.
      val level = held.maxOf { it.level }
      val last = out.lastOrNull()
      if (last != null && last.level == level && last.upperM == lo) out[out.size - 1] = last.copy(upperM = hi)
      else out += DangerBand(level, lo, hi, null)
    }
    return out
  }

  /** The altitude wording of a rating band, or null when it spans every altitude. */
  fun elevationText(band: RatingBand): String? =
    when {
      band.lowerM != null && band.upperM != null ->
        Lang.pick("de ${metres(band.lowerM)} à ${metres(band.upperM)}", "from ${metres(band.lowerM)} to ${metres(band.upperM)}")
      band.lowerM != null -> Lang.pick("au-dessus de ${metres(band.lowerM)}", "above ${metres(band.lowerM)}")
      band.upperM != null -> Lang.pick("au-dessous de ${metres(band.upperM)}", "below ${metres(band.upperM)}")
      else -> null
    }

  /** A line of the levels in words, after its level: "d’abord, …" / "puis, …" ("earlier, …" / "later, …"), never an hour. */
  fun bandText(band: RatingBand): String {
    if (band.peak) return Lang.pick("maximum du bulletin", "bulletin maximum")
    val whenPart =
      when (band.period) {
        "earlier" -> Lang.pick("d’abord, ", "earlier, ")
        "later" -> Lang.pick("puis, ", "later, ")
        else -> ""
      }
    val elev = elevationText(band) ?: if (band.period != null) Lang.pick("à toutes les altitudes", "at every altitude") else ""
    return whenPart + elev
  }

  /** « 2 · Limité » / « 2 · Moderate ». */
  fun avalancheLevelLabel(level: Int): String {
    val word = HomeBoard.avalancheWord(level, Lang.en).replaceFirstChar { it.titlecase(upperLocale()) }
    return "$level · $word"
  }

  /** Styled parts of a day-change line under the main level: "D’abord, à toutes les altitudes : 2 · Limité". */
  fun dayBandParts(band: RatingBand): List<Part> {
    val label = bandText(band).replaceFirstChar { it.titlecase(upperLocale()) }
    val level = Part(avalancheLevelLabel(band.level), HomeBoard.avalancheTone(band.level), bold = true)
    // A level of the whole day at every height, among bands that change: nothing to say before it, as on the site.
    return if (label.isEmpty()) listOf(level) else listOf(Part(if (Lang.en) "$label: " else "$label${NBSP}: "), level)
  }

  fun dayBandLine(band: RatingBand): String = dayBandParts(band).joinToString("") { it.text }

  fun peakLevelLabel(max: Int): String = Lang.pick("$max (maximum du bulletin)", "$max (bulletin maximum)")

  /**
   * The line under the level of an area. The bulletin goes higher than the area: « 3 plus haut », as it always said, or, when
   * the level changes during the day, « 3 (maximum du bulletin) », the lines of the day saying where and when. Else the massif.
   */
  fun levelNote(level: Int, b: AvalancheBulletin): String {
    val max = b.maxLevel
    return when {
      max == null || max <= level -> b.region?.let(::massifLabel) ?: ""
      changesInTheDay(ratingBands(b)) -> peakLevelLabel(max)
      else -> higherUpLabel(max)
    }
  }

  /** The height above which the highest level of the bulletin holds (« 3 au-dessus de 3 000 m »); null when it holds everywhere or changes in the day. */
  fun threshold(b: AvalancheBulletin): Int? {
    if (changesInTheDay(ratingBands(b))) return null
    val max = b.maxLevel ?: return null
    return b.bands.filter { it.level == max }.mapNotNull { it.lowerM }.minOrNull()
  }

  /** The most fresh snow of the next six days at the top of the area, and the day; null without the forecast. */
  fun snowAhead(top: PointNow, now: Long): Pair<Double, Long>? {
    val today = HomeBoard.localDay(now, top.utcOffsetS)
    val days = top.days.mapNotNull { d -> HomeBoard.dayOf(d.date)?.let { it to d.snowfallCm } }.filter { it.first in (today + 1)..(today + 6) }
    if (days.none { it.second != null }) return null
    val best = days.maxByOrNull { it.second ?: 0.0 } ?: return null
    return (best.second ?: 0.0) to best.first
  }

  /**
   * The sentence of an area: « Ce soir −8° en haut, 1° en bas. Avalanches : 2 limité sur ce domaine, 3 au-dessus de 3 000 m.
   * Peu de neige en vue : 2,5 cm jeudi en haut. » Each part only when known.
   * [covered]: under a cover ([SkiCover]), which says the temperatures and the snow of tomorrow.
   */
  fun areaSentence(a: SkiArea, top: PointNow?, foot: PointNow?, b: AvalancheBulletin?, now: Long, offsetS: Int, covered: Boolean = false): List<Part> {
    val out = ArrayList<Part>()
    val t = top?.tempC?.takeIf { !covered }
    val f = foot?.tempC?.takeIf { foot !== top && !covered }
    if (t != null || f != null) {
      out += Part(moment(now, offsetS).replaceFirstChar { it.uppercaseChar() } + " ")
      if (t != null) {
        out += Part(Units.deg(t), tempC = t)
        out += Part(
          when {
            f != null -> Lang.pick(" en haut, ", " at the top, ")
            a.topM != null -> Lang.pick(" en haut. ", " at the top. ")
            else -> ". "
          }
        )
      }
      if (f != null) {
        out += Part(Units.deg(f), tempC = f)
        out += Part(Lang.pick(" en bas. ", " at the bottom. "))
      }
    }
    val level = b?.let { areaLevel(a, it) }
    if (b != null && level != null && level in 1..5) {
      out += Part(Lang.pick("Avalanches${NBSP}: ", "Avalanches: "))
      out += Part("$level ${HomeBoard.avalancheWord(level, Lang.en)}", HomeBoard.avalancheTone(level), bold = true)
      val max = b.maxLevel
      val above = threshold(b)
      out += Part(
        if (max != null && max > level && above != null)
          Lang.pick(" sur ce domaine, $max au-dessus de ${metres(above)}. ", " on this area, $max above ${metres(above)}. ")
        // Split at the treeline, which has no height here: the higher level is said all the same, but not where, since an area that climbs
        // over the trees may well have it. One of a part of the day has its lines.
        else if (max != null && max > level && !changesInTheDay(ratingBands(b)))
          Lang.pick(" sur ce domaine, jusqu’à $max selon le bulletin. ", " on this area, up to $max in the bulletin. ")
        else Lang.pick(" sur ce domaine. ", " on this area. ")
      )
    }
    top?.let { snowAhead(it, now) }?.takeIf { (cm, day) -> !covered || cm < 0.1 || day != HomeBoard.localDay(now, offsetS) + 1 }?.let { (cm, day) ->
      val onDay = "${dayFull(day, HomeBoard.localDay(now, offsetS))}${if (a.topM != null) Lang.pick(" en haut", " at the top") else ""}"
      out +=
        Part(
          when {
            cm >= 5 -> Lang.pick("De la neige en vue${NBSP}: ${HomeBoard.fmt(cm)}${NBSP}cm $onDay.", "Snow ahead: ${HomeBoard.fmt(cm)}${NBSP}cm $onDay.")
            cm >= 0.1 -> Lang.pick("Peu de neige en vue${NBSP}: ${HomeBoard.fmt(cm, 1)}${NBSP}cm $onDay.", "Light snow ahead: ${HomeBoard.fmt(cm, 1)}${NBSP}cm $onDay.")
            else -> Lang.pick("Pas de neige en vue d’ici six jours.", "No snow expected over the next six days.")
          }
        )
    }
    return out.let { parts -> if (parts.isNotEmpty()) parts.dropLast(1) + parts.last().copy(text = parts.last().text.trimEnd()) else parts }
  }

  /** How the 0 °C isotherm of an hour stands against the temperatures of the area ([isoOf]). */
  enum class IsoKind { MODEL, DERIVED, BELOW, ABOVE }

  /**
   * The 0 °C isotherm of an hour as the page shows it: [m] the level (the model's or Vigie's), or the height it is beyond;
   * [inversion] the model's kept in an inversion (colder at the foot than at the top).
   */
  data class Iso(val kind: IsoKind, val m: Double, val atTop: Boolean = false, val inversion: Boolean = false)

  /**
   * The 0 °C isotherm of an hour against the temperatures of the top and of the foot, each at the height it is read at (the card's
   * `isoOfHour`; the study of 2026-12-21, ADR 0103 of the API): a level above a height where the air is below 0 °C, or under one
   * where it is above, contradicts them and is not shown as the model's. Both below 0 °C: 0 °C under the foot; both above: above
   * the top; a foot above 0 °C and a top below: Vigie places it on the straight line between them ([IsoKind.DERIVED]); one
   * temperature only: under or above its height. A temperature whose height is unknown says nothing. Null without a level.
   * An inversion (below 0 °C at the foot, above it at the top): the air does not cool going up, the rule (which supposes it does)
   * says nothing, and no level is placed between the two temperatures; the model's stays ([Iso.inversion], the review of the card).
   */
  fun isoOf(level: Double?, topC: Double?, topM: Double?, footC: Double?, footM: Double?): Iso? {
    if (level == null) return null
    val tt = topC?.takeIf { topM != null }
    val tb = footC?.takeIf { footM != null }
    if (tt != null && tb != null && tb < 0 && tt > 0) return Iso(IsoKind.MODEL, level, inversion = true)
    fun wrong(t: Double?, m: Double?) = t != null && m != null && ((t < 0 && level > m) || (t > 0 && level < m))
    if (!wrong(tt, topM) && !wrong(tb, footM)) return Iso(IsoKind.MODEL, level)
    if (tt != null && tb != null && topM != null && footM != null) {
      if (tt < 0 && tb < 0) return Iso(IsoKind.BELOW, footM)
      if (tt > 0 && tb > 0) return Iso(IsoKind.ABOVE, topM, atTop = true)
      if (topM > footM) return Iso(IsoKind.DERIVED, footM + (topM - footM) * tb / (tb - tt))
    }
    // One end says it (the other unknown or at 0 °C): under or above that end.
    return if (tb != null && tb != 0.0 && footM != null) Iso(if (tb < 0) IsoKind.BELOW else IsoKind.ABOVE, footM)
    else Iso(if ((tt ?: 0.0) < 0) IsoKind.BELOW else IsoKind.ABOVE, topM ?: level, atTop = true)
  }

  /**
   * The isotherm of the hour [ts]: the level read on the foot's point (the top's without it; the same at every height since ADR
   * 0103 of the API), against the temperatures of both points at the heights they were asked at.
   */
  fun isoAt(top: PointNow?, foot: PointNow?, ts: Long): Iso? {
    val f = foot?.takeIf { it !== top }
    val level = (f ?: top)?.hours?.firstOrNull { it.timeUtc == ts }?.freezingLevelM ?: return null
    val th = top?.hours?.firstOrNull { it.timeUtc == ts }
    val fh = f?.hours?.firstOrNull { it.timeUtc == ts }
    return isoOf(level, th?.tempC, top?.elevationM, fh?.tempC, f?.elevationM)
  }

  /** What the temperatures say of an isotherm beyond an end (« 0 °C sous le pied »). */
  fun isoSaid(g: Iso): String =
    when {
      g.kind == IsoKind.BELOW && !g.atTop -> Lang.pick("0${NBSP}°C sous le pied", "0${NBSP}°C below the base")
      g.kind == IsoKind.BELOW -> Lang.pick("0${NBSP}°C sous le haut", "0${NBSP}°C below the top")
      g.atTop -> Lang.pick("0${NBSP}°C au-dessus du haut", "0${NBSP}°C above the top")
      else -> Lang.pick("0${NBSP}°C au-dessus du pied", "0${NBSP}°C above the base")
    }

  /**
   * The tile of the 0 °C isotherm of the hour under way (the last hour begun that gives it, or the first that does): its value and
   * what it says when it is not the model's (null: the model's, the moment of the day under it). The model's and Vigie's to 100 m
   * (Vigie's after « ≈ »), the height of an end as it is after « < » or « > »; null without an isotherm. Judged against the
   * temperatures the blocks above it show, those of now, not the hour's: near 0 °C their signs may differ, and « 0 °C sous le
   * pied » under a foot shown at +1° is the contradiction the rule is for (the review of #448).
   */
  fun freezingNow(top: PointNow?, foot: PointNow?, now: Long): Pair<String, String?>? = isoNow(top, foot, now)?.let(::freezingSaid)

  /** The isotherm of [freezingNow]. */
  private fun isoNow(top: PointNow?, foot: PointNow?, now: Long): Iso? {
    val p = foot ?: top ?: return null
    val h = p.hours.lastOrNull { it.timeUtc <= now && it.freezingLevelM != null } ?: p.hours.firstOrNull { it.freezingLevelM != null } ?: return null
    val f = foot?.takeIf { it !== top }
    return isoOf(h.freezingLevelM, top?.tempC, top?.elevationM, f?.tempC, f?.elevationM)
  }

  /** The isotherm of the hour [ts] on a page that shows now too: that of its tile for the hour under way ([freezingNow]), else [isoAt]. */
  fun isoShown(top: PointNow?, foot: PointNow?, ts: Long, now: Long): Iso? = if (ts <= now && now < ts + 3600) isoNow(top, foot, now) else isoAt(top, foot, ts)

  /** An isotherm as a tile writes it, and what it says when it is not the model's ([freezingNow]). */
  fun freezingSaid(g: Iso): Pair<String, String?> {
    val hundreds = { m: Double -> metres((m / 100).roundToInt() * 100) }
    return when (g.kind) {
      IsoKind.MODEL -> hundreds(g.m) to null
      IsoKind.DERIVED -> "≈${NBSP}${hundreds(g.m)}" to Lang.pick("calcul de Vigie entre pied et haut", "Vigie’s, between base and top")
      else -> "${if (g.kind == IsoKind.BELOW) "<" else ">"}${NBSP}${metres(g.m.roundToInt())}" to
        Lang.pick("${isoSaid(g)}, d’après les températures", "${isoSaid(g)}, from the temperatures")
    }
  }

  /**
   * The 0 °C isotherm in km at an hour (« 3,1 »), for the line under the hours at the foot: « ≈1,5 » placed by Vigie, « <1,1 » or
   * « >2,4 » beyond an end by the temperatures, rounded outward so as to stay true; null without it.
   */
  fun freezingKm(top: PointNow?, foot: PointNow?, ts: Long): String? {
    val g = isoAt(top, foot, ts) ?: return null
    return when (g.kind) {
      IsoKind.MODEL -> HomeBoard.fmt(g.m / 1000, 1)
      IsoKind.DERIVED -> "≈" + HomeBoard.fmt(g.m / 1000, 1)
      IsoKind.BELOW -> "<" + HomeBoard.fmt(kotlin.math.ceil(g.m / 100) / 10, 1)
      IsoKind.ABOVE -> ">" + HomeBoard.fmt(kotlin.math.floor(g.m / 100) / 10, 1)
    }
  }

  /**
   * The words under the hours at the foot when the 0 °C isotherm of one of them [ts] is not the model's, or is the model's kept in
   * an inversion; null when all are the model's without one.
   */
  fun isoNote(top: PointNow?, foot: PointNow?, ts: List<Long>): String? {
    val isos = ts.mapNotNull { isoAt(top, foot, it) }
    val kinds = isos.map { it.kind }.toSet()
    val parts =
      listOfNotNull(
        Lang.pick("≈ placée par Vigie entre les températures du pied et du haut", "≈ placed by Vigie between the temperatures of the base and of the top")
          .takeIf { IsoKind.DERIVED in kinds },
        Lang.pick("< et >${NBSP}: au-delà du pied ou du haut d’après ces températures", "< and >: beyond the base or the top by those temperatures")
          .takeIf { IsoKind.BELOW in kinds || IsoKind.ABOVE in kinds },
      )
    val contradicted =
      parts.takeIf { it.isNotEmpty() }?.let {
        Lang.pick("Iso 0${NBSP}: ", "0°C level: ") + it.joinToString(Lang.pick("${NBSP}; ", "; ")) +
          Lang.pick(", là où celle du modèle les contredisait.", ", where the model’s contradicted them.")
      }
    val inversion =
      Lang.pick("Plus froid au pied qu’en haut (inversion)${NBSP}: l’iso 0 reste celle du modèle.", "Colder at the base than at the top (inversion): the 0°C level stays the model’s.")
        .takeIf { isos.any { it.inversion } }
    return listOfNotNull(contradicted, inversion).joinToString(" ").ifEmpty { null }
  }

  private val PROBLEMS =
    mapOf(
      "wind_slab" to "plaques à vent",
      "wet_snow" to "neige humide",
      "new_snow" to "neige fraîche",
      "persistent_weak_layers" to "sous-couches fragiles",
      "gliding_snow" to "avalanches de fond",
      "cornices" to "corniches",
      "no_distinct_avalanche_problem" to "pas de problème marqué",
    )
  private val PROBLEMS_EN =
    mapOf(
      "wind_slab" to "wind slabs",
      "wet_snow" to "wet snow",
      "new_snow" to "new snow",
      "persistent_weak_layers" to "persistent weak layers",
      "gliding_snow" to "gliding snow",
      "cornices" to "cornices",
      "no_distinct_avalanche_problem" to "no distinct problem",
    )

  /** The name of an avalanche problem; the API's name, its underscores as spaces, for one not known here. */
  fun problem(type: String): String = Lang.pick(PROBLEMS, PROBLEMS_EN)[type] ?: type.replace('_', ' ')

  /** « Météo-France, publié à 15 h 56, jusqu’à demain 18 h ». */
  fun bulletinLine(b: AvalancheBulletin, now: Long, offsetS: Int): String {
    val today = HomeBoard.localDay(now, offsetS)
    fun day(ts: Long): String =
      when (HomeBoard.localDay(ts, offsetS) - today) {
        0L -> ""
        -1L -> Lang.pick("hier ", "yesterday ")
        1L -> Lang.pick("demain ", "tomorrow ")
        else -> Lang.pick(DAY_FULL, DAY_FULL_EN)[Math.floorMod(HomeBoard.localDay(ts, offsetS), 7L).toInt()] + " "
      }
    val who = b.attribution?.takeIf { it.startsWith("Météo-France") }?.let { "Météo-France" }
    val parts =
      listOfNotNull(
        who,
        b.publishedUtc?.let { Lang.pick("publié ${day(it)}à ${hm(it, offsetS)}", "published ${day(it)}at ${hm(it, offsetS)}") },
        b.validUntilUtc?.let { Lang.pick("jusqu’à ${day(it)}${hm(it, offsetS)}", "until ${day(it)}${hm(it, offsetS)}") },
      )
    return parts.joinToString(", ")
  }

  /** The first day of the trend and its words: « Lundi » and « indice de risque limité »; null without a trend. Official BRA text stays verbatim. */
  fun trend(b: AvalancheBulletin, now: Long, offsetS: Int): Pair<String, String>? {
    val t = b.trend.firstOrNull() ?: return null
    val day =
      t.fromUtc?.let { dayFull(HomeBoard.localDay(it, offsetS), HomeBoard.localDay(now, offsetS)).replaceFirstChar { c -> c.uppercaseChar() } }
        ?: Lang.pick("Ensuite", "Next")
    return day to t.text.replaceFirstChar { it.lowercaseChar() }.trimEnd('.')
  }

  /** The heights the band of the bulletin spans: the area's and the bulletin's limits, with a margin, to 100 m. */
  fun bandRange(a: SkiArea, b: AvalancheBulletin): Pair<Int, Int> {
    val marks = listOfNotNull(a.footM, a.topM) + b.bands.flatMap { listOfNotNull(it.lowerM, it.upperM) }
    val lo = ((marks.minOrNull() ?: 1000) - 300).coerceAtLeast(0) / 100 * 100
    val hi = ((marks.maxOrNull() ?: 2500) + 600 + 99) / 100 * 100
    return lo to hi
  }
}
