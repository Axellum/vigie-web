package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.PillVerdict
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.Unsure
import fr.auxfilsdesidees.vigie.ui.board.IconCertainty
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The French words of the screens, the same as the clickable prototype and the site (vigie-web `src/lib/activities.ts`).
 * Pure functions: tested on the JVM. Times are in UTC seconds; [offsetS] is the place's offset from `/v1/point`.
 */
object Words {
  private const val NBSP = ' '

  /** The words of the WMO weather codes, one table per language for the whole app: those of the Home Assistant card (`WMO`). */
  private val WMO_FR =
    mapOf(
      0 to "Ciel clair", 1 to "Peu nuageux", 2 to "Éclaircies", 3 to "Couvert", 45 to "Brouillard", 48 to "Brouillard givrant",
      51 to "Bruine faible", 53 to "Bruine", 55 to "Bruine forte", 56 to "Bruine verglaçante", 57 to "Bruine verglaçante",
      61 to "Pluie faible", 63 to "Pluie", 65 to "Forte pluie", 66 to "Pluie verglaçante", 67 to "Pluie verglaçante",
      71 to "Neige faible", 73 to "Neige", 75 to "Forte neige", 77 to "Grains de neige", 80 to "Averses faibles", 81 to "Averses",
      82 to "Fortes averses", 85 to "Averses de neige", 86 to "Fortes averses de neige", 95 to "Orage", 96 to "Orage avec grêle",
      99 to "Orage avec grêle",
    )

  private val WMO_EN =
    mapOf(
      0 to "Clear sky", 1 to "Mainly clear", 2 to "Partly cloudy", 3 to "Overcast", 45 to "Fog", 48 to "Freezing fog",
      51 to "Light drizzle", 53 to "Drizzle", 55 to "Dense drizzle", 56 to "Freezing drizzle", 57 to "Freezing drizzle",
      61 to "Light rain", 63 to "Rain", 65 to "Heavy rain", 66 to "Freezing rain", 67 to "Freezing rain", 71 to "Light snow",
      73 to "Snow", 75 to "Heavy snow", 77 to "Snow grains", 80 to "Light showers", 81 to "Showers", 82 to "Heavy showers",
      85 to "Snow showers", 86 to "Heavy snow showers", 95 to "Thunderstorm", 96 to "Thunderstorm with hail",
      99 to "Thunderstorm with hail",
    )

  /** « Brouillard givrant »: the words of a weather code; null for a code that is not known or not in the table: nothing is guessed of it. */
  fun weather(code: Int?): String? = Lang.pick(WMO_FR, WMO_EN)[code]

  private val DIRS = listOf("nord", "nord-est", "est", "sud-est", "sud", "sud-ouest", "ouest", "nord-ouest")
  private val DIRS_EN = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")

  /** « du nord », « d'ouest », « de sud-ouest »; « from the north » in English. */
  fun windFrom(deg: Double?): String {
    if (deg == null) return ""
    val i = (((deg % 360 + 360) % 360) / 45).roundToInt() % 8
    if (Lang.en) return "from the ${DIRS_EN[i]}"
    val n = DIRS[i]
    return when (n) {
      "nord", "sud" -> "du $n"
      "est", "ouest" -> "d'$n"
      else -> "de $n"
    }
  }

  /** « 14° », « −3° » (typographic minus), never « −0° ». */
  fun degrees(c: Double?): String {
    if (c == null) return "—"
    return Units.deg(c)
  }

  fun kmh(v: Double?): String = if (v == null) "—" else Units.speed(v)

  /** A distance: one decimal under 10 km (« 4,2 km », « 4.2 km » in English), whole kilometres beyond. */
  fun km(d: Double): String {
    if (d >= 9.95) return "${d.roundToInt()}${NBSP}km"
    val tenths = (d * 10).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10}${NBSP}km" else "${tenths / 10}${Lang.pick(",", ".")}${tenths % 10}${NBSP}km"
  }

  private const val VOWELS = "aeiouyàâäéèêëîïôöùûüÿæœ"

  /** What a beach or a ski area is called by, when its name starts with it: French says it with « la ». */
  private val FEMININE = setOf("plage", "plagette", "grève", "greve", "crique", "calanque", "conche", "baie", "pointe", "station")

  /** The same with « l' », and with « les ». */
  private val ELIDED = setOf("anse", "école", "ecole")
  private val SEVERAL = setOf("plages", "grèves", "calanques")

  /** The article French puts before a name (none for most), and the name after it: « le » and « Havre », « la » and « plage de… ». */
  private fun articled(name: String): Pair<String, String> {
    val first = name.substringBefore(' ').lowercase()
    val rest = name.substringAfter(' ', "")
    val second = rest.substringBefore(' ').lowercase()
    return when {
      (first == "le" || first == "les") && rest.isNotEmpty() -> "$first " to rest
      first in FEMININE -> "la " to name.replaceFirstChar { it.lowercase() }
      // Alone, it is a town: Anse (Rhône), École (Savoie).
      first in ELIDED && rest.isNotEmpty() -> "l'" to name.replaceFirstChar { it.lowercase() }
      first in SEVERAL -> "les " to name.replaceFirstChar { it.lowercase() }
      first == "domaine" -> "le " to name
      (first == "grande" || first == "petite") && (second in FEMININE || second == "anse") -> "la " to name
      else -> "" to name
    }
  }

  /**
   * A place in a sentence: « à Brest », « au Havre », « aux Sables-d'Olonne », « à la plage de la Gravière »; the name alone in
   * English, where the sentence says « in » or « at ». The site's `atCommune`, and the names of the beaches.
   */
  fun at(name: String): String {
    if (Lang.en) return name
    val (article, rest) = articled(name)
    return when (article) {
      "le " -> "au $rest"
      "les " -> "aux $rest"
      else -> "à $article$rest"
    }
  }

  /** The same after « de »: « de Brest », « d'Ajaccio », « du Havre », « des 2 Alpes », « de la plage de la Gravière ». */
  fun of(name: String): String {
    if (Lang.en) return name
    val (article, rest) = articled(name)
    return when {
      article == "le " -> "du $rest"
      article == "les " -> "des $rest"
      article.isEmpty() && rest.firstOrNull()?.lowercaseChar()?.let { it in VOWELS } == true -> "d'$rest"
      else -> "de $article$rest"
    }
  }

  /** « près d'Ajaccio », « près de Brest », « près du Havre »; « near Ajaccio » in English. */
  fun near(name: String): String = if (Lang.en) "near $name" else "près ${of(name)}"

  /** A population with grouping (« 58 112 hab. », « 58,112 inh. » in English). */
  fun population(n: Long): String =
    if (Lang.en) "${n.toString().reversed().chunked(3).joinToString(",").reversed()}${NBSP}inh."
    else "${n.toString().reversed().chunked(3).joinToString(" ").reversed()}${NBSP}hab."

  /**
   * Where a place of the search is, in French: its region (« Bretagne », the site's search gives GeoNames' English
   * « Brittany »), and its country when it is not France, overseas France included (« Texas, États-Unis »).
   */
  fun placeWhere(region: String?, country: String?): String =
    listOfNotNull(region?.let { REGIONS[it] ?: it }, country?.takeIf { it !in FRANCE }?.let(::country)).joinToString(", ")

  /**
   * Where an answer of the search is, to tell it from its namesakes: the commune it is in before its region (« Soorts-Hossegor,
   * Landes » and « Geloux, Landes », both named Hossegor), [placeWhere] alone for a town.
   */
  fun hitWhere(hit: PlaceHit): String =
    listOfNotNull(hit.commune?.takeIf { it != hit.name }, placeWhere(hit.region, hit.country).ifEmpty { null }).joinToString(", ")

  /**
   * A place's « where » kept on the phone before it was written in French (« Brittany », « Catalonia, ES »), in French
   * (« Bretagne », « Catalonia, Espagne »); a « where » already in French is the same.
   */
  fun where(kept: String?): String? =
    kept?.split(", ")?.joinToString(", ") { part ->
      if (Lang.en) english(part) else REGIONS[part] ?: if (isCode(part)) country(part) else part
    }

  private fun isCode(part: String): Boolean = part.length == 2 && part.all { it in 'A'..'Z' }

  /**
   * A name the phone keeps in French, in English for the screens (the kept words stay French: [territory] compares them):
   * a country by its French name or its code (« Espagne », « ES » → « Spain »), overseas France (« Guyane » → « French
   * Guiana »), a region of [REGIONS] (« Bretagne » → « Brittany »). A name it does not know stays as it is (« Occitanie »).
   */
  fun english(name: String): String =
    (OVERSEAS_CODE[name] ?: (if (isCode(name)) name else COUNTRY_CODE[name]))?.let(::countryEnglish)
      ?: REGIONS_ENGLISH[name]
      ?: name

  private fun countryEnglish(code: String): String =
    runCatching { Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.ENGLISH) }.getOrNull()?.takeIf { it.isNotBlank() && it != code } ?: code

  /** The code of a country by its French name, as [country] writes it; read once. */
  private val COUNTRY_CODE: Map<String, String> by lazy { Locale.getISOCountries().associateBy(::country) }

  /** The code of a territory overseas by its name in [OVERSEAS] (« Guyane », not the « Guyane française » of [country]). */
  private val OVERSEAS_CODE: Map<String, String> by lazy { OVERSEAS.entries.associate { (code, name) -> name to code } }

  /** The English names of [REGIONS], but Monaco's: the country, not « Municipality of Monaco ». */
  private val REGIONS_ENGLISH: Map<String, String> by lazy {
    REGIONS.entries.filter { it.value != "Monaco" }.associate { (english, french) -> french to english }
  }

  /**
   * The territory of a place named by the site, the unit of a journey of « Ici »: its region in metropolitan France
   * (« Bretagne »), the territory overseas (« Martinique », whatever GeoNames calls its parts), the country abroad
   * (« Espagne »). Null when the site gave no country, or no region in metropolitan France.
   */
  fun territory(region: String?, country: String?): String? {
    val cc = country?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
    OVERSEAS[cc]?.let { return it }
    if (cc == "FR") return region?.trim()?.takeIf { it.isNotEmpty() }?.let { REGIONS[it] ?: it }
    return country(cc)
  }

  /** The regions of metropolitan France, in the words of [territory]: their clocks are the clock of Paris. */
  val METROPOLE =
    setOf(
      "Auvergne-Rhône-Alpes",
      "Bourgogne-Franche-Comté",
      "Bretagne",
      "Centre-Val de Loire",
      "Corse",
      "Grand Est",
      "Hauts-de-France",
      "Île-de-France",
      "Normandie",
      "Nouvelle-Aquitaine",
      "Occitanie",
      "Pays de la Loire",
      "Provence-Alpes-Côte d'Azur",
    )

  /** « en Martinique », « à La Réunion », « dans les Hauts-de-France », « au Portugal », « aux États-Unis ». */
  fun inTerritory(t: String): String = (TERRITORY_WORDS[t] ?: words(t)).first

  /** « de Martinique », « de La Réunion », « des Hauts-de-France », « du Portugal », « d'Occitanie ». */
  fun ofTerritory(t: String): String = (TERRITORY_WORDS[t] ?: words(t)).second

  private fun words(t: String): Pair<String, String> {
    val first = t.firstOrNull()?.lowercaseChar()
    return when {
      t in WITHOUT_ARTICLE || t.startsWith("Saint-") || t.startsWith("Sainte-") -> "à $t" to "de $t"
      t in PLURAL || t.startsWith("Îles ") -> "aux $t" to "des $t"
      first != null && first in VOWELS -> "en $t" to "d'$t"
      t.endsWith("e") && t !in MASCULINE_E -> "en $t" to "de $t"
      else -> "au $t" to "du $t"
    }
  }

  /** The territories overseas, by their ISO code: one name each, though GeoNames cuts some of them in parts. */
  private val OVERSEAS =
    mapOf(
      "GP" to "Guadeloupe",
      "MQ" to "Martinique",
      "GF" to "Guyane",
      "RE" to "La Réunion",
      "YT" to "Mayotte",
      "PM" to "Saint-Pierre-et-Miquelon",
      "BL" to "Saint-Barthélemy",
      "MF" to "Saint-Martin",
      "NC" to "Nouvelle-Calédonie",
      "PF" to "Polynésie française",
      "WF" to "Wallis-et-Futuna",
    )

  /** The names the rules of [words] would get wrong. */
  private val TERRITORY_WORDS =
    mapOf(
      "Bourgogne-Franche-Comté" to ("en Bourgogne-Franche-Comté" to "de Bourgogne-Franche-Comté"),
      "Provence-Alpes-Côte d'Azur" to ("en Provence-Alpes-Côte d'Azur" to "de Provence-Alpes-Côte d'Azur"),
      "Centre-Val de Loire" to ("en Centre-Val de Loire" to "du Centre-Val de Loire"),
      "Grand Est" to ("dans le Grand Est" to "du Grand Est"),
      "Hauts-de-France" to ("dans les Hauts-de-France" to "des Hauts-de-France"),
      "Pays de la Loire" to ("dans les Pays de la Loire" to "des Pays de la Loire"),
      "La Réunion" to ("à La Réunion" to "de La Réunion"),
      "Haïti" to ("en Haïti" to "d'Haïti"),
    )

  private val WITHOUT_ARTICLE =
    setOf(
      "Mayotte", "Wallis-et-Futuna", "Monaco", "Malte", "Chypre", "Cuba", "Madagascar", "Maurice", "Singapour", "Bahreïn",
      "Taïwan", "Hong Kong", "Macao", "Porto Rico", "Jersey", "Guernesey", "Trinité-et-Tobago", "Antigua-et-Barbuda",
    )

  private val PLURAL =
    setOf("États-Unis", "Pays-Bas", "Émirats arabes unis", "Philippines", "Maldives", "Seychelles", "Bahamas", "Comores", "Fidji")

  private val MASCULINE_E = setOf("Mexique", "Cambodge", "Mozambique", "Zimbabwe", "Belize")

  /** A country's name in French from its ISO code (« ES » → « Espagne »); the code when the phone does not know it. */
  fun country(code: String): String =
    runCatching { Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.FRENCH) }.getOrNull()?.takeIf { it.isNotBlank() && it != code } ?: code

  /** France and its overseas lands as GeoNames codes them: « Martinique », not « Martinique, MQ ». */
  private val FRANCE = setOf("FR", "GP", "MQ", "GF", "RE", "YT", "PM", "BL", "MF", "NC", "PF", "WF")

  /**
   * The regions of the site's search (GeoNames' `admin1CodesASCII`) whose name is not the French one: France and its
   * overseas lands, and the French-speaking neighbours (read in `data/places.tsv.gz` on 28/11/2026). The others stay as given.
   */
  private val REGIONS =
    mapOf(
      "Brittany" to "Bretagne",
      "Corsica" to "Corse",
      "New Aquitaine" to "Nouvelle-Aquitaine",
      "Normandy" to "Normandie",
      "Reunion" to "La Réunion",
      "Loyalty Islands" to "Îles Loyauté",
      "North Province" to "Province Nord",
      "South Province" to "Province Sud",
      "Austral Islands" to "Îles Australes",
      "Leeward Islands" to "Îles Sous-le-Vent",
      "Marquesas Islands" to "Îles Marquises",
      "Tuamotu-Gambier Islands" to "Tuamotu-Gambier",
      "Municipality of Monaco" to "Monaco",
      "Brussels Capital" to "Bruxelles-Capitale",
      "Flanders" to "Flandre",
      "Wallonia" to "Wallonie",
      "Aargau" to "Argovie",
      "Appenzell Ausserrhoden" to "Appenzell Rhodes-Extérieures",
      "Appenzell Innerrhoden" to "Appenzell Rhodes-Intérieures",
      "Basel-City" to "Bâle-Ville",
      "Basel-Landschaft" to "Bâle-Campagne",
      "Bern" to "Berne",
      "Geneva" to "Genève",
      "Glarus" to "Glaris",
      "Nidwalden" to "Nidwald",
      "Obwalden" to "Obwald",
      "Saint Gallen" to "Saint-Gall",
      "Schaffhausen" to "Schaffhouse",
      "Schwyz" to "Schwytz",
      "Solothurn" to "Soleure",
      "Thurgau" to "Thurgovie",
      "Ticino" to "Tessin",
      "Zug" to "Zoug",
    )

  /** « 0 mm », « 0,4 mm », « 12 mm » (« 0.4 mm » in English): one decimal under 10 mm. */
  fun mm(v: Double?): String {
    if (v == null) return "—"
    if (v >= 10) return "${v.roundToInt()}${NBSP}mm"
    val tenths = (v * 10).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10}${NBSP}mm" else "${tenths / 10}${Lang.pick(",", ".")}${tenths % 10}${NBSP}mm"
  }

  fun activity(id: String): String =
    if (Lang.en) when (id) {
      "surf" -> "Surf"
      "kite" -> "Kite / wing"
      "boat" -> "Boating"
      "shore_fishing" -> "Shore fishing"
      "ski" -> "Ski"
      else -> id
    } else when (id) {
      "surf" -> "Surf"
      "kite" -> "Kite / wing"
      "boat" -> "Bateau"
      "shore_fishing" -> "Pêche à pied"
      "ski" -> "Ski"
      else -> id
    }

  /** Altitude range of a ski area (`1 121 – 3 303 m`, `1,121 – 3,303 m` in English); null when neither is known. */
  fun skiRange(footM: Int?, topM: Int?): String? {
    val sep = Lang.pick(NBSP.toString(), ",")
    fun fmt(m: Int): String = m.toString().reversed().chunked(3).joinToString(sep).reversed()
    return when {
      footM != null && topM != null -> "${fmt(footM)} – ${fmt(topM)}${NBSP}m"
      topM != null -> "${fmt(topM)}${NBSP}m"
      footM != null -> "${fmt(footM)}${NBSP}m"
      else -> null
    }
  }

  /** The short name of an activity, for the rows of the frise. */
  fun activityShort(id: String): String = if (id == "shore_fishing") Lang.pick("Pêche", "Fishing") else activity(id)

  /** The colour word of an official warning level, so that the colour is never alone. */
  fun warningLevel(level: String?): String =
    if (Lang.en) when (level) {
      "GREEN" -> "green"
      "YELLOW" -> "yellow"
      "ORANGE" -> "orange"
      "RED" -> "red"
      else -> "unknown level"
    } else when (level) {
      "GREEN" -> "verte"
      "YELLOW" -> "jaune"
      "ORANGE" -> "orange"
      "RED" -> "rouge"
      else -> "niveau inconnu"
    }

  /** The three words of a verdict, never « sûr »; unknown says so. */
  fun verdict(v: String?): String =
    if (Lang.en) when (v) {
      "good" -> "Good"
      "possible" -> "Possible"
      "poor" -> "Poor"
      else -> "Unknown"
    } else when (v) {
      "good" -> "Bon"
      "possible" -> "Possible"
      "poor" -> "Déconseillé"
      else -> "Inconnu"
    }

  private val CRITERION_EN =
    mapOf(
      "wind" to "Wind",
      "gust_gap" to "Gust spread over wind",
      "wind_direction" to "Wind direction",
      "wind_force" to "Wind force",
      "gust_force" to "Gust force",
      "sea_height" to "Wave height",
      "low_water" to "Before low tide",
      "coefficient" to "Coefficient (estimated by Vigie)",
      "swell_height" to "Swell height",
      "swell_period" to "Swell period",
      "swell_direction" to "Swell angle to the beach",
      "tide" to "Tide",
      "vigilance" to "Coastal warning",
    )

  private val STATE_EN =
    mapOf(
      "swell_height.too_small" to "too small", "swell_height.small" to "small", "swell_height.right" to "good",
      "swell_height.big" to "large", "swell_height.too_big" to "too large", "swell_period.short" to "short",
      "swell_period.medium" to "medium", "swell_period.long" to "long", "swell_direction.facing" to "onshore",
      "swell_direction.oblique" to "angled", "swell_direction.off_axis" to "off-axis",
      "wind.light" to "light", "wind.offshore" to "offshore", "wind.cross_shore" to "cross-shore",
      "wind.onshore" to "onshore", "wind.strong" to "too strong", "wind.in_range" to "in the target range",
      "wind.a_bit_light" to "a bit light", "wind.a_bit_strong" to "a bit strong", "wind.too_light" to "too light",
      "wind.too_strong" to "too strong", "tide.right_stage" to "right stage of the tide",
      "tide.wrong_stage" to "wrong stage of the tide", "gust_gap.steady" to "steady",
      "gust_gap.gusty" to "gusty", "gust_gap.very_gusty" to "very gusty",
      "wind_direction.offshore" to "offshore", "wind_direction.cross_shore" to "cross-shore",
      "wind_direction.onshore" to "onshore", "wind_force.up_to_moderate" to "moderate or less",
      "wind_force.up_to_fresh" to "fresh or less", "wind_force.fresh" to "fresh", "wind_force.strong" to "strong",
      "wind_force.strong_or_more" to "strong or more", "wind_force.near_gale_or_more" to "near gale or more",
      "gust_force.up_to_fresh" to "fresh or less", "gust_force.strong" to "strong",
      "gust_force.gale_or_more" to "gale or more", "sea_height.low" to "low",
      "sea_height.moderate" to "moderate", "sea_height.high" to "high",
      "low_water.in_window" to "within 2 h before low tide",
      "low_water.outside_window" to "outside the 2 h before low tide", "coefficient.small" to "small",
      "coefficient.moderate" to "moderate", "coefficient.large" to "large", "coefficient.very_large" to "very large",
      "vigilance.red" to "red", "vigilance.orange" to "orange",
    )

  private val CRITERION =
    mapOf(
      "wind" to "Vent",
      "gust_gap" to "Écart des rafales avec le vent",
      "wind_direction" to "Côté d’où vient le vent",
      "wind_force" to "Force du vent",
      "gust_force" to "Force des rafales",
      "sea_height" to "Hauteur des vagues",
      "low_water" to "Avant la basse mer",
      "coefficient" to "Coefficient (estimé par Vigie)",
      "swell_height" to "Hauteur de la houle",
      "swell_period" to "Période de la houle",
      "swell_direction" to "Angle de la houle avec la plage",
      "tide" to "Marée",
      "vigilance" to "Vigilance côtière",
    )

  private val STATE =
    mapOf(
      "swell_height.too_small" to "trop petite", "swell_height.small" to "petite", "swell_height.right" to "bonne",
      "swell_height.big" to "forte", "swell_height.too_big" to "trop forte", "swell_period.short" to "courte",
      "swell_period.medium" to "moyenne", "swell_period.long" to "longue", "swell_direction.facing" to "de face",
      "swell_direction.oblique" to "de biais", "swell_direction.off_axis" to "hors de l’axe de la plage",
      "wind.light" to "léger", "wind.offshore" to "de terre", "wind.cross_shore" to "parallèle à la côte",
      "wind.onshore" to "de mer", "wind.strong" to "trop fort", "wind.in_range" to "dans la plage voulue",
      "wind.a_bit_light" to "un peu faible", "wind.a_bit_strong" to "un peu fort", "wind.too_light" to "trop faible",
      "wind.too_strong" to "trop fort", "tide.right_stage" to "bon moment de la marée",
      "tide.wrong_stage" to "mauvais moment de la marée", "gust_gap.steady" to "régulier",
      "gust_gap.gusty" to "rafales marquées", "gust_gap.very_gusty" to "rafales très marquées",
      "wind_direction.offshore" to "de terre", "wind_direction.cross_shore" to "parallèle à la côte",
      "wind_direction.onshore" to "de mer", "wind_force.up_to_moderate" to "modéré ou moins",
      "wind_force.up_to_fresh" to "frais ou moins", "wind_force.fresh" to "frais", "wind_force.strong" to "fort",
      "wind_force.strong_or_more" to "fort ou plus", "wind_force.near_gale_or_more" to "près du coup de vent ou plus",
      "gust_force.up_to_fresh" to "frais ou moins", "gust_force.strong" to "fortes",
      "gust_force.gale_or_more" to "coup de vent ou plus", "sea_height.low" to "faible",
      "sea_height.moderate" to "modérée", "sea_height.high" to "importante",
      "low_water.in_window" to "dans les 2 h avant la basse mer",
      "low_water.outside_window" to "hors des 2 h avant la basse mer", "coefficient.small" to "petit",
      "coefficient.moderate" to "moyen", "coefficient.large" to "grand", "coefficient.very_large" to "très fort",
      "vigilance.red" to "rouge", "vigilance.orange" to "orange",
    )

  /** States that already name their criterion: written alone, « Rafales très marquées » rather than twice. */
  private val SELF_CONTAINED =
    setOf("gust_gap.gusty", "gust_gap.very_gusty", "low_water.in_window", "low_water.outside_window", "tide.right_stage", "tide.wrong_stage")

  /** « Période de la houle : courte » from `swell_period.short`; null for an unknown code (nothing is guessed). */
  fun reason(code: String?): String? {
    if (code == null) return null
    val state = Lang.pick(STATE, STATE_EN)[code] ?: return null
    if (code in SELF_CONTAINED) return state.replaceFirstChar { it.uppercase() }
    val crit = Lang.pick(CRITERION, CRITERION_EN)[code.substringBefore('.')] ?: return null
    return Lang.pick("$crit : $state", "$crit: $state")
  }

  private fun localHour(t: Long, offsetS: Int): Int = (Math.floorMod(t + offsetS, 86_400L) / 3600).toInt()

  /** The local day of [t]: days since 1970-01-01 (a Thursday) at the place. */
  internal fun dayKey(t: Long, offsetS: Int): Long = floor((t + offsetS) / 86_400.0).toLong()

  private val DAYS = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")
  private val DAYS_EN = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
  private val DAYS_SHORT = listOf("Lun.", "Mar.", "Mer.", "Jeu.", "Ven.", "Sam.", "Dim.")

  /** Days of the week, Monday 1 to Sunday 7, in words: « du lundi au vendredi », « lundi, mercredi et samedi », « tous les jours ». */
  fun weekdays(days: Collection<Int>): String {
    val list = days.filter { it in 1..7 }.toSortedSet().toList()
    if (list.isEmpty()) return Lang.pick("aucun jour", "no day")
    if (list.size == 7) return Lang.pick("tous les jours", "every day")
    val names = list.map { Lang.pick(DAYS[it - 1], DAYS_EN[it - 1]) }
    if (list.size > 2 && list.last() - list.first() == list.size - 1) return Lang.pick("du ${names.first()} au ${names.last()}", "${names.first()} to ${names.last()}")
    return if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + Lang.pick(" et ", " and ") + names.last()
  }

  /** « lundi » … « dimanche » for a local day key (days since 1970-01-01, a Thursday); « Monday » … in English. */
  fun dayName(key: Long): String = Lang.pick(DAYS, DAYS_EN)[Math.floorMod(key + 3, 7L).toInt()]

  /** « Lun. » … « Dim. » for a local day key; « Mon » … in English. */
  fun dayShort(key: Long): String = Lang.pick(DAYS_SHORT, DAYS_SHORT_EN)[Math.floorMod(key + 3, 7L).toInt()]

  /** « Mer 23 », « Wed 23 »: a day and its date, as every strip writes it. */
  fun dayAndDate(key: Long): String = "${dayShort(key).removeSuffix(".")} ${dayOfMonth(key)}"

  /** Month (1 to 12) of a local day key, same civil calendar as [dayOfMonth]. */
  fun monthOf(key: Long): Int {
    val z = key + 719_468
    val era = Math.floorDiv(z, 146_097L)
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    return (if (mp < 10) mp + 3 else mp - 9).toInt()
  }

  /** Day of the month of a local day key (civil calendar, without java.time: the app runs from Android 7). */
  fun dayOfMonth(key: Long): Int {
    val z = key + 719_468
    val era = Math.floorDiv(z, 146_097L)
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    return (doy - (153 * mp + 2) / 5 + 1).toInt()
  }

  /** « 21 h », « 21:00 » in English. */
  fun hour(t: Long, offsetS: Int): String =
    if (Lang.en) "${localHour(t, offsetS).toString().padStart(2, '0')}:00" else "${localHour(t, offsetS)}${NBSP}h"

  /** The pill of a frise day: « Auj. », then « Lun 23 »; « Today », « Mon 23 » in English. */
  fun dayPill(t: Long, nowUtc: Long, offsetS: Int): String {
    val key = dayKey(t, offsetS)
    return if (key == dayKey(nowUtc, offsetS)) Lang.pick("Auj.", "Today") else dayAndDate(key)
  }

  /** « Dimanche · 21 h », the title of the reading under the frise. */
  fun readoutTitle(t: Long, offsetS: Int): String =
    "${dayName(dayKey(t, offsetS)).replaceFirstChar { it.uppercase() }} · ${hour(t, offsetS)}"

  /** « maintenant », « dans 7 h »; « now », « in 7 h » in English. */
  fun fromNow(hours: Long): String =
    if (hours <= 0) Lang.pick("maintenant", "now") else Lang.pick("dans $hours${NBSP}h", "in $hours${NBSP}h")

  /**
   * « Nuit claire » for a clear night, as the Home Assistant card says it; otherwise the words of [weather]. [day] null
   * (the API did not say) reads as day: « Ciel clair » is true at night too. Every page says a sky by this: one code never has two names.
   */
  fun weatherAt(code: Int?, day: Boolean?): String? = if (day == false && code == 0) Lang.pick("Nuit claire", "Clear night") else weather(code)

  /** « il pleut », « il neige »: what the radar sees now, in an hour the forecast had dry. */
  fun rainsNow(code: Int?): String = if (code in SNOW_CODES) Lang.pick("il neige", "snowing") else Lang.pick("il pleut", "raining")

  /** « Éclaircies, de 8° à 13°, 4 mm. »: one day of `daily` (rain said from half a millimetre). */
  fun daySentence(d: fr.auxfilsdesidees.vigie.data.Day): String {
    val rain = d.rainMm?.takeIf { it >= 0.5 }?.let { "${it.roundToInt()}${NBSP}mm" }
    val range = Lang.pick("de ${degrees(d.tminC)} à ${degrees(d.tmaxC)}", "from ${degrees(d.tminC)} to ${degrees(d.tmaxC)}")
    return listOfNotNull(weather(d.code), range, rain).joinToString(", ").replaceFirstChar { it.uppercase() } + "."
  }

  /**
   * A whole day in one sentence, from the hours its frise draws ([hours], midnight to midnight): « Sec toute la journée, de 7° à
   * 12°. », « Pluie de 14 h à 18 h, 4 mm, de 7° à 12°. », « Averses entre 9 h et 18 h… » when it stops and starts; the strong gusts
   * after it. A day without an amount whose chance of rain ([day]) is one in two or more is not said dry: « Chance de pluie 98 %, de 7° à
   * 12°. ». Null when the rain or the temperature of one of the hours is unknown: nothing is claimed of a day read in part.
   * A [day] given with rain or snow that wets none of its hours says its sky and amount, or its snow, never « Sec » beside its drops;
   * one given with snow, freezing rain or a storm says so even without an amount: it is drawn with it.
   */
  fun wholeDay(hours: List<fr.auxfilsdesidees.vigie.data.HourWeather?>, offsetS: Int, day: fr.auxfilsdesidees.vigie.data.Day? = null): String? {
    val chance = day?.rainProbabilityPct
    val h = hours.filterNotNull()
    if (h.isEmpty() || h.size < hours.size || h.any { it.rainMm == null || it.tempC == null }) return null
    val wet = h.indices.filter { h[it].rainMm!! >= 0.1 }
    val fallen = day?.takeIf { wet.isEmpty() && (DayRain.falls(it) || DayRain.kept(it)) }
    // Only where the code says nothing that falls: a trace of snow never hides freezing rain, rain or a storm.
    val snows = fallen != null && (fallen.snowfallCm ?: 0.0) > 0 && (fallen.code ?: 0) < 51
    val named = weather(fallen?.code)
    if (fallen != null && !snows && named == null) return null
    val sky =
      if (snows) Lang.pick("Neige", "Snow")
      else if (fallen != null) {
        val amount = fallen.rainMm?.takeIf { it >= 0.5 && fallen.code !in SNOW_CODES }
        named + amount?.let { ", ${it.roundToInt()}${NBSP}mm" }.orEmpty()
      } else if (wet.isEmpty() && chance != null && chance >= fr.auxfilsdesidees.vigie.ui.board.HomeBoard.LIKELY_PCT)
        Lang.pick("Chance de pluie ${chance.roundToInt()}$NBSP%", "Chance of rain ${chance.roundToInt()}%")
      else if (wet.isEmpty()) Lang.pick("Sec toute la journée", "Dry all day")
      else {
        val total = h.sumOf { it.rainMm!! }
        val steady = wet.size >= 0.7 * (wet.last() - wet.first() + 1)
        val snow = wet.count { h[it].weatherCode in SNOW_CODES } * 2 > wet.size
        val from = hour(h[wet.first()].timeUtc, offsetS)
        val to = if (wet.last() == h.lastIndex) Lang.pick("minuit", "midnight") else hour(h[wet.last()].timeUtc + 3600, offsetS)
        val whole = wet.first() == 0 && wet.last() == h.lastIndex
        val what =
          when {
            snow -> Lang.pick("Neige", "Snow")
            total < 0.5 -> Lang.pick("Quelques gouttes", "A few drops")
            steady -> Lang.pick("Pluie", "Rain")
            else -> Lang.pick("Averses", "Showers")
          }
        val span =
          when {
            whole && steady -> Lang.pick("toute la journée", "all day")
            whole -> Lang.pick("par moments", "on and off")
            steady -> Lang.pick("de $from à $to", "from $from to $to")
            else -> Lang.pick("entre $from et $to", "between $from and $to")
          }
        // The water of the snow is no height of snow: its millimetres are left to the frise.
        "$what $span${if (snow || total < 0.5) "" else ", ${mm(total)}"}"
      }
    val temps = h.map { it.tempC!! }
    val range = Lang.pick("de ${degrees(temps.min())} à ${degrees(temps.max())}", "from ${degrees(temps.min())} to ${degrees(temps.max())}")
    // The strongest gust is one of the whole day, never of the hours known alone.
    val gust = h.takeIf { l -> l.all { it.gustKmh != null } }?.maxByOrNull { it.gustKmh!! }?.takeIf { it.gustKmh!! >= 50.0 }
    val wind =
      gust?.let { Lang.pick(", rafales à ${kmh(it.gustKmh)} vers ${hour(it.timeUtc, offsetS)}", ", gusts of ${kmh(it.gustKmh)} around ${hour(it.timeUtc, offsetS)}") }.orEmpty()
    return "$sky, $range$wind."
  }

  /** The WMO codes of snow, falling or in showers. */
  private val SNOW_CODES = setOf(71, 73, 75, 77, 85, 86)

  /** « Mercredi 23 décembre », « Mardi 1er décembre »; « Wednesday, December 23 ». */
  fun dayTitle(day: Long): String {
    val c = fr.auxfilsdesidees.vigie.ui.board.HomeBoard.clock(day * 86_400L, 0)
    val d = fr.auxfilsdesidees.vigie.ui.board.HomeBoard.clockDate(c)
    return Lang.pick("${c.weekday} ${d.day}${d.raised}${d.rest}", "${c.weekday}, ${d.day}${d.raised}${d.rest}")
  }

  /**
   * The wind of a day whose hours do not all have theirs: « Vent du jour : 15 km/h, rafales 35. », and for a day too far for any hour
   * ([far]) « Pas d'heure par heure si loin. »; never under what one of its [hours] says; null when the day has no wind either.
   */
  fun dayWind(d: fr.auxfilsdesidees.vigie.data.Day?, far: Boolean, hours: List<fr.auxfilsdesidees.vigie.data.HourWeather?> = emptyList()): String? {
    val wind = maxOf(d?.windMaxKmh ?: return null, hours.maxOfOrNull { it?.windKmh ?: 0.0 } ?: 0.0)
    val gust = listOfNotNull(d.gustMax, hours.mapNotNull { it?.gustKmh }.maxOrNull()).maxOrNull()?.takeIf { it > wind }?.let { Units.windFigure(it) }
      // The same figure twice says nothing: compared as written, in the unit of the reader.
      ?.takeIf { it != Units.windFigure(wind) }
    return if (Lang.en) "Wind of the day: ${kmh(wind)}${gust?.let { ", gusts $it" }.orEmpty()}.${if (far) " No hour by hour this far." else ""}"
    else "Vent du jour : ${kmh(wind)}${gust?.let { ", rafales $it" }.orEmpty()}.${if (far) " Pas d'heure par heure si loin." else ""}"
  }

  /** What a screen reader says of an hour of a strip: « Mercredi · 14 h, pluie faible, 12° ». */
  fun hourCell(h: fr.auxfilsdesidees.vigie.data.HourWeather?, t: Long, offsetS: Int): String =
    listOfNotNull(readoutTitle(t, offsetS), weatherAt(h?.weatherCode, h?.isDay)?.lowercaseFirst(), h?.tempC?.let(::degrees)).joinToString(", ")

  /** What it says of a day: « Mercredi 23 décembre, pluie faible, de 7° à 12° », [low] and [high] being the two figures its cell shows. */
  fun dayCell(day: Long, d: fr.auxfilsdesidees.vigie.data.Day?, low: Double? = d?.tminC, high: Double? = d?.tmaxC): String =
    listOfNotNull(
      dayTitle(day),
      weather(d?.code)?.lowercaseFirst(),
      if (low != null && high != null) Lang.pick("de ${degrees(low)} à ${degrees(high)}", "from ${degrees(low)} to ${degrees(high)}") else null,
      d?.iconUnsure?.takeIf { IconCertainty.shown }?.let(::iconUnsure),
    ).joinToString(", ")

  /** « icône pas sûre\u00A0: dans ce cas, elle a raison 1 fois sur 3 », the words of the site. */
  fun iconUnsure(u: Unsure): String =
    Lang.pick("icône pas sûre\u00A0: dans ce cas, elle a raison ${u.times} fois sur 3", "icon not certain: in such a case, it is right ${u.times} out of 3 times")

  private fun String.lowercaseFirst(): String = replaceFirstChar { it.lowercase() }

  /** From what speed the sentences call a gust strong (km/h). */
  const val STRONG_GUST_KMH = 50.0

  /** From how many hours in a row without a strong gust there is a lull: a single hour just under 50 km/h is none. */
  private const val LULL_HOURS = 2

  /** The hour of the morning from which an end the next day is said with its day: « de 11 h à 2 h », but « de 11 h à demain 10 h ». */
  private const val MORNING_HOUR = 6

  /**
   * The gusts of 50 km/h or more of the 12 hours from [now], after a sentence; empty without. [h] is every hour given, from the one under
   * way. « , rafales fortes de 11 h à 23 h », « jusqu'à 23 h » when they blow already, « vers 21 h » for one hour. With a lull in the middle,
   * « entre 11 h et 23 h », as the rain that stops and starts in [wholeDay], and « par moments jusqu'à 23 h ». The end said is that of the wind,
   * past the 12 hours if need be, never that of the 12 hours; where the data stop before it, no end is said (« dès 11 h »).
   */
  fun strongGusts(h: List<fr.auxfilsdesidees.vigie.data.HourWeather>, now: Long, offsetS: Int): String = strongWind(h, now)?.let { strongGusts(it, now, offsetS) }.orEmpty()

  /** A wind strong from [from] to [to]: with a [lull] in it; [ends]: what comes after it is known. */
  data class StrongWind(val from: Long, val to: Long, val lull: Boolean, val ends: Boolean)

  /**
   * The strong wind of the hours [h]: of the 12 hours from [now], and past them the hours of the same wind. [more]: other times it is strong at, start to
   * end, as the quarter hours; it goes from the first of all to the last. Null without a strong gust.
   */
  fun strongWind(h: List<fr.auxfilsdesidees.vigie.data.HourWeather>, now: Long, more: List<Pair<Long, Long>> = emptyList()): StrongWind? {
    val strong = mutableListOf<Int>()
    for (i in h.indices) {
      if (h[i].timeUtc >= now + 12 * 3600 && (strong.isEmpty() || i - strong.last() > LULL_HOURS)) break
      if ((h[i].gustKmh ?: 0.0) >= STRONG_GUST_KMH) strong += i
    }
    val blown = (strong.map { h[it].timeUtc to h[it].timeUtc + 3600 } + more).sortedBy { it.first }
    if (blown.isEmpty()) return null
    var end = blown[0].second
    var lull = false
    for ((from, to) in blown) {
      if (from - end >= LULL_HOURS * 3600) lull = true
      end = maxOf(end, to)
    }
    return StrongWind(blown[0].first, end, lull, h.any { it.gustKmh != null && it.timeUtc <= end && it.timeUtc + 3600 > end })
  }

  fun strongGusts(w: StrongWind, now: Long, offsetS: Int): String {
    fun at(t: Long) = if (t % 3600 == 0L) hour(t, offsetS) else fr.auxfilsdesidees.vigie.ui.board.HomeBoard.hm(t, offsetS)
    val from = at(w.from)
    // The hour alone where it can only be that of the same day or of the night that follows, else with its day.
    val near = dayKey(w.to, offsetS) == dayKey(w.from, offsetS) || (w.to - w.from < 24 * 3600 && localHour(w.to, offsetS) < MORNING_HOUR)
    val to = if (near) at(w.to) else fr.auxfilsdesidees.vigie.ui.board.HomeBoard.dayWord(w.to, now, offsetS, true)
    return when {
      w.from <= now && !w.ends -> Lang.pick(", rafales fortes", ", strong gusts")
      w.from <= now && w.lull -> Lang.pick(", rafales fortes par moments jusqu'à $to", ", strong gusts on and off until $to")
      w.from <= now -> Lang.pick(", rafales fortes jusqu'à $to", ", strong gusts until $to")
      w.to - w.from <= 3600 -> Lang.pick(", rafales fortes vers $from", ", strong gusts around $from")
      !w.ends -> Lang.pick(", rafales fortes dès $from", ", strong gusts from $from")
      w.lull -> Lang.pick(", rafales fortes entre $from et $to", ", strong gusts between $from and $to")
      else -> Lang.pick(", rafales fortes de $from à $to", ", strong gusts from $from to $to")
    }
  }

  /** « monte » / « descend » before the next extreme, and « pleine mer 18 h 42 » / « basse mer 12 h 10 ». */
  fun tideTrend(next: fr.auxfilsdesidees.vigie.data.TideExtreme, offsetS: Int): Pair<String, String> =
    if (next.high) Lang.pick("monte", "rising") to Lang.pick("pleine mer ${clock(next.timeUtc, offsetS)}", "high tide ${clock(next.timeUtc, offsetS)}")
    else Lang.pick("descend", "falling") to Lang.pick("basse mer ${clock(next.timeUtc, offsetS)}", "low tide ${clock(next.timeUtc, offsetS)}")

  /** « aujourd'hui », « demain » or the day's name, relative to [nowUtc]. */
  fun relativeDay(t: Long, nowUtc: Long, offsetS: Int): String =
    when (dayKey(t, offsetS) - dayKey(nowUtc, offsetS)) {
      0L -> Lang.pick("aujourd'hui", "today")
      1L -> Lang.pick("demain", "tomorrow")
      else -> dayName(dayKey(t, offsetS))
    }

  /** « 15 h 42 », « 15:42 » in English. */
  fun clock(t: Long, offsetS: Int): String {
    val s = Math.floorMod(t + offsetS, 86_400L)
    val m = (s % 3600 / 60).toString().padStart(2, '0')
    return if (Lang.en) "${(s / 3600).toString().padStart(2, '0')}:$m" else "${s / 3600}${NBSP}h${NBSP}$m"
  }

  private val MONTHS = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")
  private val MONTHS_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
  private val DAYS_SHORT_EN = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

  /** « mar. 24 nov. » for a local day key; « Tue 24 Nov » in English. */
  fun dateShort(key: Long): String =
    if (Lang.en) "${DAYS_SHORT_EN[Math.floorMod(key + 3, 7L).toInt()]} ${dayOfMonth(key)} ${MONTHS_EN[monthOf(key) - 1]}"
    else "${dayShort(key).lowercase(Locale.FRENCH)} ${dayOfMonth(key)} ${MONTHS[monthOf(key) - 1]}"

  /**
   * « 28 nov. », « 28 Nov » in English: a day and its month (1 to 12), the month in letters so that no reader takes the day
   * for the month (« 03/12 » is the 3rd of December in France, the 12th of March in the United States).
   */
  fun dayMonth(day: Int, month: Int): String = "$day$NBSP${Lang.pick(MONTHS, MONTHS_EN)[month - 1]}"

  /** [dayMonth] of a local day key. */
  fun dayMonth(key: Long): String = dayMonth(dayOfMonth(key), monthOf(key))

  /** From this age on, a read is old: its time comes with its age, as [RainHour] no longer trusts it. */
  const val OLD_READ_S = RainHour.MAX_AGE_S

  /**
   * When the data shown was read, after « Données »: « de 14 h 05 », « de 8 h 10, il y a 6 h », « d'hier 18 h 05 »,
   * « du sam. 21 nov., 18 h 05 ». The day is the place's, as everywhere on the screen; [nowUtc] is the phone's clock. In English
   * « from 14:05 », « from 08:10, 6 h ago », « from yesterday 18:05 », « from Sat 21 Nov, 18:05 ».
   */
  fun readTime(t: Long, nowUtc: Long, offsetS: Int): String {
    val key = dayKey(t, offsetS)
    val time = clock(t, offsetS)
    val age = nowUtc - t
    if (Lang.en) {
      return when (dayKey(nowUtc, offsetS) - key) {
        in Long.MIN_VALUE..0L ->
          when {
            age >= 3600 -> "from $time, ${age / 3600}${NBSP}h ago"
            age >= OLD_READ_S -> "from $time, ${age / 60}${NBSP}min ago"
            else -> "from $time"
          }
        1L -> "from yesterday $time"
        else -> "from ${dateShort(key)}, $time"
      }
    }
    return when (dayKey(nowUtc, offsetS) - key) {
      in Long.MIN_VALUE..0L ->
        when {
          age >= 3600 -> "de $time, il y a ${age / 3600}${NBSP}h"
          age >= OLD_READ_S -> "de $time, il y a ${age / 60}${NBSP}min"
          else -> "de $time"
        }
      1L -> "d'hier $time"
      else -> "du ${dateShort(key)}, $time"
    }
  }

  /** The best slot [start, end[: « jusqu'à 14 h » or « demain de 9 h à 14 h »; « until 14:00 » in English. */
  fun slot(start: Long?, end: Long?, nowUtc: Long, offsetS: Int): String? {
    if (start == null || end == null) return null
    val h = { t: Long -> hour(t, offsetS) }
    if (start <= nowUtc) return Lang.pick("jusqu'à ${h(end)}", "until ${h(end)}")
    return Lang.pick(
      "${relativeDay(start, nowUtc, offsetS)} de ${h(start)} à ${h(end)}",
      "${relativeDay(start, nowUtc, offsetS)} from ${h(start)} to ${h(end)}",
    )
  }

  /** How long (s) the sign of a pill is explained after the API made it: past it, « d'ici 24 h » is no longer true. */
  private const val PILL_MAX_AGE_S = 3600L

  /**
   * What the sign of a pill of the sea map says, in full: « Surf : bon demain de 9 h à 12 h, possible maintenant ». The sign is the best
   * verdict of the daylight hours of the next 24 hours, while the figures beside it and its sheet are of now. [current]: the verdict of
   * the hour under way, by day only, from the hours the sheet draws; the one read with the pill is of the hour it was made. Null
   * without a verdict or its slot, once the slot is over, and for a sign made more than an hour ago.
   */
  fun pillLine(p: PillVerdict, current: String?, nowUtc: Long, offsetS: Int): String? {
    val v = p.verdict ?: return null
    if (p.madeUtc == null || nowUtc - p.madeUtc > PILL_MAX_AGE_S) return null
    val word = { x: String -> verdict(x).replaceFirstChar { it.lowercase() } }
    val head = "${activity(p.activity)}${Lang.pick("$NBSP: ", ": ")}${word(v)}"
    if (v == "poor") return "$head ${Lang.pick("aux heures de jour d'ici 24${NBSP}h", "in the daylight hours of the next 24${NBSP}h")}"
    if (p.startUtc == null || p.endUtc == null || p.endUtc <= nowUtc) return null
    val slot = slot(p.startUtc, p.endUtc, nowUtc, offsetS) ?: return null
    return when {
      // In its slot, the hour under way has the verdict of the sign.
      p.startUtc <= nowUtc || current == null -> "$head $slot"
      current == v -> "$head ${Lang.pick("maintenant, et", "now, and")} $slot"
      else -> "$head $slot, ${word(current)} ${Lang.pick("maintenant", "now")}"
    }
  }

  /** The sentence under a verdict: when to go, or why not. */
  fun verdictLine(a: fr.auxfilsdesidees.vigie.data.ActivityVerdict, nowUtc: Long, offsetS: Int): String {
    if (!a.available) return Lang.pick("Pas de calcul ici.", "Not computed here.")
    if (a.verdict == null) return Lang.pick("Pas assez de données.", "Not enough data.")
    if (a.verdict == "poor") return reason(a.reason) ?: Lang.pick("Pas ces 24 heures.", "Not in the next 24 hours.")
    val s = slot(a.bestStartUtc, a.bestEndUtc, nowUtc, offsetS) ?: return reason(a.reason) ?: ""
    return s.replaceFirstChar { it.uppercase() }
  }
}
