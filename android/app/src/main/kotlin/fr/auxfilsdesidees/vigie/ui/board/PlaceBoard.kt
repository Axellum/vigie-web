package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.ClimateNormals
import fr.auxfilsdesidees.vigie.data.ClimateRecent
import fr.auxfilsdesidees.vigie.data.ClimateRecord
import fr.auxfilsdesidees.vigie.data.CloudOdds
import fr.auxfilsdesidees.vigie.data.Drought
import fr.auxfilsdesidees.vigie.data.Eclipse
import fr.auxfilsdesidees.vigie.data.EclipseContact
import fr.auxfilsdesidees.vigie.data.EclipseFrame
import fr.auxfilsdesidees.vigie.data.PlaceRisk
import fr.auxfilsdesidees.vigie.data.PlaceRisks
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RiverReading
import fr.auxfilsdesidees.vigie.data.SargassumGases
import fr.auxfilsdesidees.vigie.data.SargassumSite
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.data.WaterLevels
import fr.auxfilsdesidees.vigie.ui.Units
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The « Lieu » tab (the author's sketch A of 01/12/2026: a fifth tab, a chip per view): the Normal? page of the Home Assistant
 * card (vigie-api#196, #197, #203: a thermometer of the month, the rain of the day against its record, what the nearest station
 * measured yesterday) and the views of its Place page (vigie-api#192, #202, #206: the water, the risks, the gases of the
 * sargassum, the next eclipse). The rules and the words are the card's (`vigie-card.js`), so that the app and the card agree; the
 * other rivers under the main one are the app's own. Nothing here is a guess: a value the API did not give is not said.
 */
internal object PlaceBoard {
  private const val NBSP = '\u00A0'

  /** The views of the tab, in the order of their chips. */
  enum class View(private val fr: String, private val en: String) {
    Normal("Normal ?", "Normal?"),
    Water("Eau", "Water"),
    Risks("Risques", "Risks"),
    Sargassum("Sargasses", "Sargassum"),
    Eclipse("Éclipse", "Eclipse");

    val label: String
      get() = Lang.pick(fr, en)
  }

  /** The tab is there where Météo-France reads the place: France, its overseas territories included (the card's Place page). */
  fun available(p: PointNow): Boolean = DetailsBoard.inFrance(p)

  /** The views that have something to show, in their order; an eclipse over at the place is gone. */
  fun views(
    normals: ClimateNormals?,
    water: WaterLevels?,
    risks: PlaceRisks?,
    sargassum: SargassumGases?,
    eclipse: Eclipse?,
    now: Long,
    drought: Drought? = null,
  ): List<View> =
    listOfNotNull(
      View.Normal.takeIf { normals != null },
      View.Water.takeIf { water != null || droughtUnread(drought) },
      View.Risks.takeIf { risks != null },
      View.Sargassum.takeIf { sargassum != null },
      View.Eclipse.takeIf { eclipse != null && eclipse.endUtc > now },
    )

  /** Nothing of the place was read yet: a view that needs none of the reads must not pass for the whole answer. */
  fun stillToRead(waiting: Boolean, normals: ClimateNormals?, water: WaterLevels?, risks: PlaceRisks?, sargassum: SargassumGases?): Boolean =
    waiting && normals == null && water == null && risks == null && sargassum == null

  // ------------------------------------------------------------------------------------------------------------ words

  private val MONTHS = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
  private val MONTHS_EN = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
  private val MONTHS_SHORT = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")
  private val MONTHS_SHORT_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

  fun monthName(m: Int?): String = m?.takeIf { it in 1..12 }?.let { Lang.pick(MONTHS, MONTHS_EN)[it - 1] } ?: ""

  internal fun monthShort(m: Int): String = Lang.pick(MONTHS_SHORT, MONTHS_SHORT_EN)[m - 1]

  private fun fmt(v: Double?, digits: Int = 0) = HomeBoard.fmt(v, digits)

  private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

  /** A height to the centimetre, its zeros kept (« 1,00 m » / « 1.00 m »). */
  fun fixed(v: Double, digits: Int): String {
    val s = String.format(java.util.Locale.ROOT, "%.${digits}f", v)
    return (if (Lang.en) s else s.replace('.', ',')).replace('-', '−')
  }

  // Pure view-word helpers for PlaceBoardView.
  fun rainOfDayTitle(): String = Lang.pick("Pluie du jour", "Today’s rain")

  fun riverAxis(): List<String> = Lang.pick(listOf("avant-hier", "hier", "maintenant"), listOf("2 days ago", "yesterday", "now"))

  fun groundwaterTitle(): String = Lang.pick("Nappe", "Groundwater")

  fun seasonAxis(): List<String> = Lang.pick(listOf("Très bas", "Normal", "Très haut"), listOf("Very low", "Normal", "Very high"))

  fun naturalRisksTitle(): String = Lang.pick("Naturels", "Natural")

  fun techRisksTitle(): String = Lang.pick("Technologiques", "Technological")

  fun fullReportLabel(): String = Lang.pick("Le rapport complet sur Géorisques", "Full report on Géorisques")

  fun sargTitle(): String = Lang.pick("Gaz des sargasses échouées", "Stranded sargassum gases")

  fun sargSubtitle(): String = Lang.pick("H2S, moyenne des 24 h, un point par capteur de Madininair.", "H2S, 24 h average, one dot per Madininair sensor.")

  fun sargNote(): String = Lang.pick("Une mesure de l’air près du rivage, pas une prévision des échouements.", "Air measurement near the shore, not a stranding forecast.")

  fun cloudsAtMaxTitle(): String = Lang.pick("Les nuages à l’heure du maximum", "Clouds at maximum")

  fun eclipseLegend(): List<String> =
    Lang.pick(
      listOf("dégagé (≤ 25 %)", "entre les deux", "couvert (≥ 75 %)"),
      listOf("clear (≤ 25%)", "in between", "overcast (≥ 75%)"),
    )

  fun eclipseWarning(): String = Lang.pick("Ne jamais regarder le Soleil sans lunettes d’éclipse.", "Never look at the Sun without eclipse glasses.")

  fun sunAtMaxDescription(): String = Lang.pick("Le Soleil au maximum", "The Sun at maximum")

  /** « 9,3 km », « 12 km ». */
  fun km(d: Double): String = (if (d < 10) fmt(d, 1) else fmt(d)) + "${NBSP}km"

  private fun mm(v: Double) = "${fmt(v, if (v < 10) 1 else 0)}${NBSP}mm"

  /** Days since 1970-01-01 of a civil date. */
  internal fun daysOf(y: Int, m: Int, d: Int): Long {
    val yy = if (m <= 2) y - 1 else y
    val era = Math.floorDiv(yy, 400)
    val yoe = yy - era * 400
    val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097L + doe - 719_468
  }

  /** The civil date (year, month, day) of days since 1970-01-01. */
  internal fun civil(key: Long): Triple<Int, Int, Int> {
    val z = key + 719_468
    val era = Math.floorDiv(z, 146_097L)
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
    val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
    return Triple((yoe + era * 400 + if (m <= 2) 1 else 0).toInt(), m, d)
  }

  /** « 2026-11-30 », the local day of [t] at the place. */
  fun isoDay(t: Long, offsetS: Int): String {
    val (y, m, d) = civil(Math.floorDiv(t + offsetS, 86_400L))
    return "%04d-%02d-%02d".format(java.util.Locale.ROOT, y, m, d)
  }

  internal fun isoParts(iso: String?): Triple<Int, Int, Int>? {
    val m = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(iso ?: return null) ?: return null
    return Triple(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
  }

  /** « 23 déc. 2022 » (« 1er nov. 2020 ») / « 23 Dec 2022 » (« 1 Nov 2020 »). */
  fun recordDay(iso: String?, short: Boolean = false): String {
    if (iso == null) return ""
    val p = isoParts(iso) ?: return if (Regex("""^\d{4}$""").matches(iso)) iso else ""
    if (short) return p.first.toString()
    val day = if (!Lang.en && p.third == 1) "1er" else p.third.toString()
    return "$day ${monthShort(p.second)} ${p.first}"
  }

  /** « lundi 30 novembre » / « Monday 30 November » of a civil date. */
  private fun dayWords(y: Int, m: Int, d: Int, year: Boolean = false): String =
    "${fr.auxfilsdesidees.vigie.ui.Words.dayName(daysOf(y, m, d))} $d ${monthName(m)}${if (year) " $y" else ""}"

  /** A line in parts: some bold, some in a tone (`vert`, `jaune`, `orange`, `rouge`, `t2`, `t3`, `wind`, `rain`) or a temperature's colour. */
  data class Part(val text: String, val bold: Boolean = false, val tone: String? = null, val tempC: Double? = null)

  // ------------------------------------------------------------------------------------------------------------ Normal ?

  /** A line of the answer: its glyph (`thermo`, `jauge`, `vent`), its colour (a temperature, or the wind's) and its words. */
  data class Answer(val glyph: String, val tempC: Double?, val wind: Boolean, val text: String)

  /** A mark of the thermometer: at [v], [value] in bold (or none) then [text], in a temperature's colour or a tone; its record's day. */
  data class Mark(val v: Double, val tempC: Double?, val tone: String, val value: String?, val text: String, val date: String?)

  /** The thermometer of the month: its scale ([lo] to [hi] by [step]), the normals' band, the day's bar, the marks from the top. */
  data class Thermo(val title: String, val note: String, val lo: Double, val hi: Double, val step: Int, val dMax: Double?, val dMin: Double?, val nMax: Double?, val nMin: Double?, val marks: List<Mark>)

  /** The rain of the day against the record of rain in one day of the month. */
  data class RainLine(val todayMm: Double, val today: String, val right: String, val recordMm: Double, val label: String)

  /** What the station measured yesterday (or the day before, until yesterday is published). */
  data class Measured(val title: String, val note: String, val tminC: Double?, val tmaxC: Double?, val said: String, val notes: String)

  data class NormalPage(val answers: List<Answer>, val mostly: String?, val thermo: Thermo?, val rain: RainLine?, val measured: Measured?, val credit: String)

  /** The station named as a place: « HOUCHES (LES) (74) » is « Les Houches », « NIMES-COURBESSAC (30) » « Nimes-Courbessac ». */
  fun stationPlace(s: String?): String {
    if (s.isNullOrBlank()) return ""
    val bare = s.trim().replace(Regex("""\s*\((\d{2,3}|2[AB])\)$""", RegexOption.IGNORE_CASE), "")
    val m = Regex("""^(.*?)\s*\((LE|LA|LES|L')\)$""", RegexOption.IGNORE_CASE).find(bare)
    val named = if (m != null) "${m.groupValues[2]}${if (m.groupValues[2].endsWith("'")) "" else " "}${m.groupValues[1]}" else bare
    return Regex("""(^|[\s\-'’(])(\p{L})""").replace(named.lowercase(java.util.Locale.FRENCH)) { it.groupValues[1] + it.groupValues[2].uppercase(java.util.Locale.FRENCH) }
  }

  private fun titleCase(s: String) = Regex("""(^|[\s-])(\p{L})""").replace(s.lowercase(java.util.Locale.FRENCH)) { it.groupValues[1] + it.groupValues[2].uppercase(java.util.Locale.FRENCH) }

  /**
   * The Normal? page (the card's `pageNormal` on a phone, sketch D « le thermomètre du mois »): the answer, the thermometer of the
   * month, the rain of the day against its record, what the station measured yesterday. [w] is the width of the page in dp.
   * The day is the forecast of the Accueil (`daily` of today), the gusts AROME-PI's. On a phone the card leaves out the blocks
   * of the gusts and of the measured wind: a gust near its record is still said by the answer.
   */
  fun normal(n: ClimateNormals, recent: ClimateRecent?, p: PointNow, now: Long, w: Float): NormalPage {
    val month = monthName(n.month)
    val today = isoDay(now, p.utcOffsetS)
    val day = p.days.firstOrNull { it.date == today }
    val dMax = day?.tmaxC
    val dMin = day?.tminC
    val nMax = n.tmaxC
    val nMin = n.tminC
    val hot = n.hot
    val cold = n.cold
    // The records of a station that stopped measuring do not move any more: a value past them beats nothing.
    val active = n.station?.active != false
    val answers = mutableListOf<Answer>()
    if (active && hot != null && dMax != null && dMax > hot.value) answers += Answer("thermo", dMax, false, Lang.pick("Au-dessus du record de chaleur de $month", "Above the heat record for $month"))
    if (active && cold != null && dMin != null && dMin < cold.value) answers += Answer("thermo", dMin, false, Lang.pick("Sous le record de froid de $month", "Below the cold record for $month"))
    val upMax = if (dMax != null && nMax != null) dMax - nMax else null
    val upMin = if (dMin != null && nMin != null) dMin - nMin else null
    val diffs = listOfNotNull(upMax, upMin)
    var mostly: String? = null
    if (diffs.isNotEmpty()) {
      // A rule of the card, not of Météo-France: more than 1 °C on average from the normals is « milder » or « cooler ».
      val mean = diffs.average()
      answers += Answer(
        "jauge",
        dMax ?: nMax,
        false,
        if (mean > 1) Lang.pick("Plus doux que la normale", "Milder than normal")
        else if (mean < -1) Lang.pick("Plus frais que la normale", "Cooler than normal")
        else Lang.pick("Proche des normales", "Close to normal"),
      )
      // Said only when the night and the day differ by a degree or more, the larger of the two past the degree.
      if (abs(mean) > 1 && upMax != null && upMin != null && abs(abs(upMin) - abs(upMax)) >= 1) {
        val night = abs(upMin) > abs(upMax)
        val d = if (night) upMin else upMax
        val where = if (d >= 0) Lang.pick("au-dessus de la normale", "above normal") else Lang.pick("sous la normale", "below normal")
        mostly =
          if (night) Lang.pick("Surtout la nuit${NBSP}: minimum ${Units.gap(abs(d), 1)} $where", "Mostly at night: low ${Units.gap(abs(d), 1)} $where")
          else Lang.pick("Surtout le jour${NBSP}: maximum ${Units.gap(abs(d), 1)} $where", "Mostly in daytime: high ${Units.gap(abs(d), 1)} $where")
      }
    }
    val record = n.gust?.value?.let { it * 3.6 }
    val forecast = p.shortTerm?.steps.orEmpty().mapNotNull { it.gustKmh }.maxOrNull()
    if (record != null && forecast != null && forecast >= 0.85 * record) {
      answers += Answer(
        "vent",
        null,
        true,
        if (forecast >= record) Lang.pick("Rafales au niveau du record de $month", "Gusts at the record for $month")
        else Lang.pick("Rafales proches du record de $month", "Gusts near the record for $month"),
      )
    }
    val stationAt = n.station?.distanceKm?.let { Lang.pick("station à ${fmt(it, 1)}${NBSP}km", "station ${fmt(it, 1)}${NBSP}km away") } ?: ""
    val thermo =
      if (listOf(dMax, dMin, nMax, nMin, hot?.value, cold?.value).any { it != null }) {
        val all = listOfNotNull(dMax, dMin, nMax, nMin, hot?.value, cold?.value)
        val lo = floor(all.min() - 2)
        val hi = ceil(all.max() + 2)
        Thermo(
          title = if (hot != null && cold != null) Lang.pick("${cap(month)}, records et normales", "${cap(month)}, records and normals") else Lang.pick("Aujourd’hui, comparé à $month", "Today compared to $month"),
          note = stationAt,
          lo = lo,
          hi = hi,
          step = if (hi - lo > 45) 10 else 5,
          dMax = dMax,
          dMin = dMin,
          nMax = nMax,
          nMin = nMin,
          marks = marks(dMax, dMin, nMax, nMin, hot, cold),
        )
      } else null
    val rainRec = n.rainDay
    val rainToday = day?.rainMm
    val rain =
      if (rainRec != null && rainToday != null)
        RainLine(rainToday, "${fmt(rainToday, 1)}${NBSP}mm", Lang.pick("prévue", "forecast"), rainRec.value, Lang.pick("record ${fmt(rainRec.value, 1)}${NBSP}mm · ${recordDay(rainRec.date, w < 260)}", "record ${fmt(rainRec.value, 1)}${NBSP}mm · ${recordDay(rainRec.date, w < 260)}"))
      else null
    val since = listOf(hot, cold).mapNotNull { it?.since?.take(4) }.firstOrNull { Regex("""^\d{4}$""").matches(it) }
    val credit =
      if (since != null)
        Lang.pick(
          "Données : Météo-France (fiches climatologiques, records depuis $since, observations) · comparaison calculée par Vigie",
          "Data: Météo-France (climate sheets, records since $since, observations) · comparison computed by Vigie",
        )
      else
        Lang.pick(
          "Données : Météo-France (fiches climatologiques, observations) · comparaison calculée par Vigie",
          "Data: Météo-France (climate sheets, observations) · comparison computed by Vigie",
        )
    return NormalPage(answers, mostly, thermo, rain, recent?.let { measured(it, now, p.utcOffsetS, w) }, credit)
  }

  /** The marks of the thermometer, from the top down: the records, the day, the normals; each named. */
  private fun marks(dMax: Double?, dMin: Double?, nMax: Double?, nMin: Double?, hot: ClimateRecord?, cold: ClimateRecord?): List<Mark> {
    fun deg(v: Double) = Units.deg(v, 1)
    fun signed(d: Double) = "${if (d >= 0) "+" else "−"}${Units.gap(abs(d), 1)}"
    val out = mutableListOf<Mark>()
    if (hot != null) out += Mark(hot.value, hot.value, "temp", deg(hot.value), Lang.pick(" record de chaleur", " heat record"), recordDay(hot.date))
    if (dMax != null) out += Mark(dMax, null, "text", deg(dMax), Lang.pick(" maximum du jour", " today’s high") + (nMax?.let { " · ${signed(dMax - it)}" } ?: ""), null)
    if (nMax != null) out += Mark(nMax, null, "t3", null, deg(nMax) + Lang.pick(" normale du maximum", " normal high"), null)
    if (dMin != null) out += Mark(dMin, null, "text", deg(dMin), Lang.pick(" minimum du jour", " today’s low") + (nMin?.let { " · ${signed(dMin - it)}" } ?: ""), null)
    if (nMin != null) out += Mark(nMin, null, "t3", null, deg(nMin) + Lang.pick(" normale du minimum", " normal low"), null)
    if (cold != null) out += Mark(cold.value, cold.value, "temp", deg(cold.value), Lang.pick(" record de froid", " cold record"), recordDay(cold.date))
    return out.sortedByDescending { it.v }
  }

  /**
   * What the station measured yesterday (the card's `yesterdayBlock`): yesterday is published from 11:30 UTC, until then the day
   * before yesterday, said as such; an older day is not shown. A measure under verification is left out and a line says so.
   */
  private fun measured(r: ClimateRecent, now: Long, offsetS: Int, w: Float): Measured? {
    val d = r.day ?: return null
    val ago = if (d.date == isoDay(now - 86_400, offsetS)) 1 else if (d.date == isoDay(now - 2 * 86_400, offsetS)) 2 else return null
    if (d.tminC == null && d.tmaxC == null) return null
    val name = stationPlace(r.station?.name)
    val word = if (ago == 1) Lang.pick("Hier", "Yesterday") else Lang.pick("Avant-hier", "Two days ago")
    val said =
      listOfNotNull(
          d.rainMm?.let { if (it >= 0.1) Lang.pick("${mm(it)} de pluie", "${mm(it)} of rain") else Lang.pick("sec", "dry") },
          d.windMeanMs?.let { Lang.pick("vent moyen ${Units.speed(it * 3.6)}", "mean wind ${Units.speed(it * 3.6)}") },
        )
        .joinToString(" · ")
    val normal =
      if (r.normalTminC != null && r.normalTmaxC != null && r.normalMonth != null)
        Lang.pick(
          "Normale de ${monthName(r.normalMonth)}${NBSP}: ${Units.deg(r.normalTminC)} / ${Units.deg(r.normalTmaxC)}",
          "${monthName(r.normalMonth)} normal: ${Units.deg(r.normalTminC)} / ${Units.deg(r.normalTmaxC)}",
        )
      else null
    val notes =
      listOfNotNull(
          normal,
          if (d.doubtful) Lang.pick("Des mesures en cours de vérification ne sont pas montrées.", "Measurements under verification are not shown.") else null,
        )
        .joinToString(" ")
    // In a narrow column the distance of the station is left out, so that its name keeps to one line.
    val note = r.station?.distanceKm?.takeIf { w >= 330 }?.let { Lang.pick("station à ${fmt(it, 1)}${NBSP}km", "station ${fmt(it, 1)}${NBSP}km away") } ?: ""
    return Measured(if (name.isNotEmpty()) Lang.pick("$word à $name", "$word at $name") else word, note, d.tminC, d.tmaxC, said, notes)
  }

  // ------------------------------------------------------------------------------------------------------------ Eau

  /** Months of a flow against the mean of its month: a rule of the card, not of Hub'Eau (a fifth under or a quarter over). */
  private const val FLOW_BELOW = 0.8
  private const val FLOW_ABOVE = 1.25

  /** A height that moved by 2 cm or more over the 48 hours is rising or falling (the API's own rule for its trend). */
  private const val TREND_M = 0.02

  data class Trend(val sign: String, val text: String, val tone: String)

  data class OtherRiver(val name: String, val height: String?, val km: String?)

  data class River(val name: String, val km: String?, val height: String?, val flow: String?, val trend: Trend?, val series: List<RiverReading>, val note: String?, val others: List<OtherRiver>)

  /** The groundwater: its words for the season and their tone, its depth, where it stands (0 to 1) and its line of notes. */
  data class Well(val words: String, val tone: String?, val depth: String?, val share: Double?, val gauge: Boolean, val note: String)

  /** [droughtUnknown]: VigiEau could not be read for the place, which is said rather than left to look like "no restriction". */
  data class WaterPage(val river: River?, val well: Well?, val credit: String, val droughtUnknown: Boolean = false)

  /** The API says `unavailable`: VigiEau did not answer, or did not publish every kind of water. A null block is a place it does not cover. */
  fun droughtUnread(d: Drought?): Boolean = d?.status == "unavailable"

  fun droughtTitle(): String = Lang.pick("Sécheresse", "Drought")

  fun droughtUnknownWord(): String = Lang.pick("Inconnue", "Not known")

  fun droughtUnknownWhy(): String =
    Lang.pick(
      "VigiEau n’a pas répondu, ou n’a pas tout publié pour ce lieu. Des restrictions d’eau sont possibles.",
      "VigiEau did not answer, or has not published everything for this place. Water restrictions are possible.",
    )

  fun droughtLinkLabel(): String = Lang.pick("Vérifier sur VigiEau", "Check on VigiEau")

  const val VIGIEAU_URL = "https://vigieau.gouv.fr"

  /** A station named as Hub'Eau names it, without the bridge in brackets nor the part after a dash: the river and the town. */
  fun riverName(s: String?): String = (s ?: "").replace(Regex("""\s*\[[^\]]*\]"""), "").replace(Regex("""\s+-\s+.*$"""), "").trim()

  private val LEVEL_RANK = mapOf("yellow" to 1, "orange" to 2, "red" to 3)
  private val LEVEL_WORD = mapOf("yellow" to "jaune", "orange" to "orange", "red" to "rouge")
  private val LEVEL_WORD_EN = mapOf("yellow" to "yellow", "orange" to "orange", "red" to "red")
  private val SEASON_WORDS =
    mapOf(
      "very_low" to "Très basse pour la saison",
      "low" to "Basse pour la saison",
      "normal" to "Normale pour la saison",
      "high" to "Haute pour la saison",
      "very_high" to "Très haute pour la saison",
    )
  private val SEASON_WORDS_EN =
    mapOf(
      "very_low" to "Very low for the season",
      "low" to "Low for the season",
      "normal" to "Normal for the season",
      "high" to "High for the season",
      "very_high" to "Very high for the season",
    )
  private val SEASON_TONE = mapOf("very_low" to "orange", "low" to "jaune", "normal" to "vert", "high" to "rain", "very_high" to "rainHeavy")

  /**
   * The Water view (the card's `riverBlock` and `wellBlock`): the station nearest the place that measures a flow, its 48 hours,
   * its flow against its month and the flood warning of the place (Vigicrues, from [vigilances]: said only when they were read),
   * then the other stations near it (the app's own), then the groundwater, then a [drought] VigiEau could not be read for.
   */
  fun water(levels: WaterLevels?, vigilances: Vigilances?, now: Long, offsetS: Int, drought: Drought? = null): WaterPage {
    val unread = droughtUnread(drought)
    val wl = levels ?: return WaterPage(null, null, "", unread)
    val r = wl.rivers.firstOrNull { it.code == wl.mainCode } ?: wl.rivers.firstOrNull()
    val river = r?.let { st ->
      val series = if (wl.mainCode == st.code) wl.series else emptyList()
      val trend =
        if (series.size >= 2) {
          val d = series.last().heightM - series.first().heightM
          if (d <= -TREND_M) Trend("↘", Lang.pick("baisse depuis avant-hier", "falling over the past 2 days"), "vert")
          else if (d >= TREND_M) Trend("↗", Lang.pick("hausse depuis avant-hier", "rising over the past 2 days"), "orange")
          else Trend("→", Lang.pick("stable depuis avant-hier", "steady over the past 2 days"), "t2")
        } else
          when (st.trend) {
            "falling" -> Trend("↘", Lang.pick("en baisse", "falling"), "vert")
            "rising" -> Trend("↗", Lang.pick("en hausse", "rising"), "orange")
            "steady" -> Trend("→", Lang.pick("stable", "steady"), "t2")
            else -> null
          }
      val notes = mutableListOf<String>()
      val q = st.flowM3s
      val m = if (wl.mainCode == st.code) wl.monthMeanFlowM3s else null
      if (q != null && m != null && m > 0 && wl.month != null) {
        val words =
          if (q < m * FLOW_BELOW) Lang.pick("sous la", "below")
          else if (q > m * FLOW_ABOVE) Lang.pick("au-dessus de la", "above")
          else Lang.pick("proche de la", "near")
        val valStr = "${fmt(m, if (m < 10) 1 else 0)}${NBSP}m³/s"
        notes +=
          Lang.pick(
            "Débit $words normale de ${monthName(wl.month)} ($valStr)",
            "Flow $words ${monthName(wl.month)} normal ($valStr)",
          )
      }
      if (vigilances != null && riversKnown(vigilances)) {
        val top = vigilances.items.filter { it.source == "vigicrues" && LEVEL_RANK[it.level] != null }.maxByOrNull { LEVEL_RANK[it.level]!! }
        notes +=
          if (top != null) Lang.pick("Vigicrues${NBSP}: vigilance ${LEVEL_WORD[top.level]}", "Vigicrues: ${LEVEL_WORD_EN[top.level]} warning")
          else Lang.pick("Vigicrues${NBSP}: pas de vigilance", "Vigicrues: no warning")
      }
      st.observedUtc?.takeIf { now - it > 3 * 3600 }?.let { notes += Lang.pick("relevé à ${NearbyBoard.hm(it, offsetS)}", "read at ${NearbyBoard.hm(it, offsetS)}") }
      River(
        name = riverName(st.name).ifEmpty { st.river ?: "" },
        km = st.distanceKm?.let(::km),
        height = st.heightM?.let { "${fixed(it, 2)}${NBSP}m" },
        flow = st.flowM3s?.let { "${fmt(it, if (it < 10) 2 else 1)}${NBSP}m³/s" },
        trend = trend,
        series = series,
        note = notes.joinToString(" · ").ifEmpty { null },
        others = wl.rivers.filter { it.code != st.code && it.heightM != null }.take(3).map { o -> OtherRiver(riverName(o.name).ifEmpty { o.river ?: "" }, o.heightM?.let { "${fixed(it, 2)}${NBSP}m" }, o.distanceKm?.let(::km)) },
      )
    }
    val well = wl.groundwater?.let { g ->
      val cls = g.seasonClass
      // A well named in words (« NÎMES COURBESSAC (PIEZO) ») keeps its name; one named by a code (« PZ1 »), its commune.
      val named = (g.name ?: "").replace(Regex("""\s*\(piezo\)\s*""", RegexOption.IGNORE_CASE), "").trim()
      val name = if (named.contains(Regex("""\s"""))) titleCase(named) else g.commune ?: named
      val `when` = g.observedUtc?.let { t -> civil(Math.floorDiv(t + offsetS, 86_400L)).let { (_, mo, d) -> Lang.pick("relevé du $d ${MONTHS_SHORT[mo - 1]}", "read on $d ${MONTHS_SHORT_EN[mo - 1]}") } }
      val rank =
        if (cls != null && g.seasonShareBelow != null && g.firstYear != null) {
          val pct = (g.seasonShareBelow * 100).roundToInt()
          Lang.pick(
            "$pct${NBSP}% des relevés de cette saison depuis ${g.firstYear} étaient plus bas",
            "$pct${NBSP}% of readings this season since ${g.firstYear} were lower",
          )
        } else null
      Well(
        words = cls?.let { Lang.pick(SEASON_WORDS, SEASON_WORDS_EN)[it] } ?: Lang.pick("Niveau de la nappe", "Groundwater level"),
        tone = cls?.let { SEASON_TONE[it] },
        depth =
          g.depthM?.let { Lang.pick("${fmt(it, 1)}${NBSP}m sous le sol", "${fmt(it, 1)}${NBSP}m below ground") }
            ?: g.levelM?.let { Lang.pick("${fmt(it, 1)}${NBSP}m d’altitude", "${fmt(it, 1)}${NBSP}m elevation") },
        share = g.seasonShareBelow?.coerceIn(0.0, 1.0),
        gauge = cls != null,
        note = listOfNotNull(name.takeIf { it.isNotEmpty() }?.let { if (`when` != null) "$it, $`when`" else it }, rank).joinToString(" · "),
      )
    }
    val names = listOfNotNull("Vigicrues".takeIf { vigilances != null && riversKnown(vigilances) }, "Hub'Eau (OFB, BRGM)")
    return WaterPage(river, well, Lang.pick("Données${NBSP}: ${names.joinToString(", ")} · relayées par Vigie", "Data: ${names.joinToString(", ")} · relayed by Vigie"), unread)
  }

  /** Vigicrues was read, or a warning of it is known: its silence is told only when it was read. */
  private fun riversKnown(v: Vigilances): Boolean = v.riversRead || v.items.any { it.source == "vigicrues" }

  // ------------------------------------------------------------------------------------------------------------ Risques

  private val RISK_NAMES =
    mapOf(
      "flood" to "Inondation", "groundwater_flooding" to "Remontée de nappe", "coastal" to "Risques côtiers", "earthquake" to "Séisme",
      "ground_movement" to "Mouvements de terrain", "coastline_retreat" to "Recul du trait de côte", "clay_shrink_swell" to "Argiles (retrait-gonflement)",
      "avalanche" to "Avalanche", "forest_fire" to "Feux de forêt", "volcano" to "Éruption volcanique", "cyclone" to "Cyclone", "radon" to "Radon",
      "industrial_sites" to "Installations classées", "nuclear" to "Nucléaire", "hazardous_pipelines" to "Canalisations de matières dangereuses",
      "soil_pollution" to "Pollution des sols", "dam_failure" to "Rupture de barrage", "mining" to "Risques miniers",
    )
  private val RISK_NAMES_EN =
    mapOf(
      "flood" to "Flooding", "groundwater_flooding" to "Groundwater flooding", "coastal" to "Coastal risks", "earthquake" to "Earthquake",
      "ground_movement" to "Ground movement", "coastline_retreat" to "Coastline retreat", "clay_shrink_swell" to "Clay shrink-swell",
      "avalanche" to "Avalanche", "forest_fire" to "Wildfire", "volcano" to "Volcanic eruption", "cyclone" to "Cyclone", "radon" to "Radon",
      "industrial_sites" to "Industrial sites", "nuclear" to "Nuclear", "hazardous_pipelines" to "Hazardous pipelines",
      "soil_pollution" to "Soil pollution", "dam_failure" to "Dam failure", "mining" to "Mining risks",
    )
  private val RISK_GLYPH =
    mapOf(
      "flood" to "goutte", "groundwater_flooding" to "goutte", "coastal" to "vagues", "earthquake" to "onde", "ground_movement" to "montagne",
      "coastline_retreat" to "vagues", "clay_shrink_swell" to "secheresse", "avalanche" to "flocon", "forest_fire" to "flamme", "volcano" to "flamme",
      "cyclone" to "vent", "radon" to "info",
    )
  private val LEVEL_WORDS = mapOf("very_low" to "très faible", "low" to "faible", "moderate" to "moyen", "high" to "fort", "very_high" to "très fort")
  private val LEVEL_WORDS_EN = mapOf("very_low" to "very low", "low" to "low", "moderate" to "moderate", "high" to "high", "very_high" to "very high")
  private val LEVEL_TONE = mapOf("very_low" to "vert", "low" to "vert", "moderate" to "orange", "high" to "rouge", "very_high" to "rouge")
  private val ZONE_WORDS = mapOf(1 to "très faible", 2 to "faible", 3 to "modéré", 4 to "moyen", 5 to "fort")
  private val ZONE_WORDS_EN = mapOf(1 to "very low", 2 to "low", 3 to "moderate", 4 to "medium", 5 to "high")
  private val SEISMIC_TONE = mapOf(1 to "vert", 2 to "vert", 3 to "orange", 4 to "rouge", 5 to "rouge")
  private val RADON_WORDS = mapOf(1 to "faible", 2 to "faible", 3 to "significatif")
  private val RADON_WORDS_EN = mapOf(1 to "low", 2 to "low", 3 to "significant")
  private val RADON_TONE = mapOf(1 to "vert", 2 to "jaune", 3 to "orange")

  /** A row of the Risks view: its glyph and name, what Géorisques says at the position or in the commune, its tone (null: grey). */
  data class RiskRow(val id: String, val glyph: String, val name: String, val text: String, val tone: String?, val here: Boolean)

  data class RisksPage(val natural: List<RiskRow>, val technological: List<RiskRow>, val reportUrl: String?, val credit: String)

  /** One row (the card's `riskRow`): at the position first (« à l’adresse »), else in the commune. */
  fun riskRow(r: PlaceRisk, k: PlaceRisks): RiskRow? {
    val name = Lang.pick(RISK_NAMES, RISK_NAMES_EN)[r.id] ?: return null
    val here = r.atStatus == "existing" || r.atStatus == "concerned"
    val levels = Lang.pick(LEVEL_WORDS, LEVEL_WORDS_EN)
    val at = r.atLevel?.takeIf { it in levels }
    val inC = r.inLevel?.takeIf { it in levels }
    var text: String
    var tone: String?
    if (r.id == "earthquake" && k.seismicZone != null) {
      text = "${Lang.pick(ZONE_WORDS, ZONE_WORDS_EN)[k.seismicZone]} (zone ${k.seismicZone})"
      tone = SEISMIC_TONE[k.seismicZone]
    } else if (r.id == "radon" && k.radonClass != null) {
      text = "${Lang.pick(RADON_WORDS, RADON_WORDS_EN)[k.radonClass]} (${Lang.pick("classe", "class")} ${k.radonClass})"
      tone = RADON_TONE[k.radonClass]
    } else if (here && at != null && inC != null && inC != at) {
      text = Lang.pick("${levels[at]} ici, ${levels[inC]} dans la commune", "${levels[at]} here, ${levels[inC]} in the municipality")
      tone = LEVEL_TONE[at]
    } else if (here && at != null) {
      text = Lang.pick("${levels[at]} à l’adresse", "${levels[at]} at this address")
      tone = LEVEL_TONE[at]
    } else if (here) {
      text = Lang.pick("à l’adresse", "at this address")
      tone = "orange"
    } else {
      text = Lang.pick("dans la commune", "in the municipality")
      tone = null
    }
    val s = k.sites
    if (r.id == "industrial_sites" && s != null) {
      val n = s.sevesoHigh + s.sevesoLow
      val radius = s.radiusKm?.let { "${fmt(it)}${NBSP}km" } ?: ""
      text +=
        if (n > 0) Lang.pick(" (${s.total} à moins de $radius, dont $n Seveso)", " (${s.total} within $radius, $n Seveso)")
        else Lang.pick(" (${s.total} à moins de $radius, aucune Seveso)", " (${s.total} within $radius, none Seveso)")
      if (s.sevesoHigh > 0) tone = "orange"
    }
    return RiskRow(r.id, RISK_GLYPH[r.id] ?: "danger", name, text, tone, here)
  }

  /** The Risks view: the natural risks then the technological ones, each at the position first, then the commune, in Géorisques' order. */
  fun risks(k: PlaceRisks): RisksPage {
    fun rows(list: List<PlaceRisk>) = list.mapNotNull { riskRow(it, k) }.let { all -> all.filter { it.here } + all.filter { !it.here } }
    return RisksPage(rows(k.natural), rows(k.technological), k.reportUrl, Lang.pick("Données${NBSP}: Géorisques (BRGM) · relayées par Vigie", "Data: Géorisques (BRGM) · relayed by Vigie"))
  }

  // ------------------------------------------------------------------------------------------------------------ Sargasses

  /** The communes said in the season: within this distance of the place, and only from « medium » (Madininair's level 3). */
  const val SARG_NEAR_KM = 10.0
  const val SARG_FROM = 3

  /** Madininair's five words of a level. */
  private val SARG_WORDS_FR = listOf("", "très faible", "faible", "moyen", "élevé", "très élevé")
  private val SARG_WORDS_EN = listOf("", "very low", "low", "moderate", "high", "very high")
  val SARG_WORDS: List<String>
    get() = Lang.pick(SARG_WORDS_FR, SARG_WORDS_EN)

  /** The tone of a level of Madininair: 1-2 green, 3 yellow, 4 orange, 5 red. */
  fun sargTone(level: Int): String = if (level <= 2) "vert" else if (level == 3) "jaune" else if (level == 4) "orange" else "rouge"

  /** A commune of the bulletin: its sensors' levels (the highest first), its highest level, its highest value, its sites from « medium ». */
  data class SargCommune(val name: String, val km: String?, val levels: List<Int?>, val top: Int?, val value: String?, val hot: String?)

  data class SargPage(val day: String?, val communes: List<SargCommune>, val nearTop: Int, val credit: String)

  /** « 0,83 », « < 0,03 » (what Madininair shows under its threshold). */
  fun sargPpm(s: SargassumSite): String? {
    val shown = s.h2sShown
    if (shown != null && shown.startsWith("<")) shown.drop(1).toDoubleOrNull()?.let { return "<$NBSP${fmt(it, 2)}" }
    return s.h2sPpm?.let { fmt(it, if (it < 1) 2 else 1) }
  }

  /**
   * The Sargassum view (the card's `sargassum` and `sargassumView`, sketch B): a line per commune of the bulletin, the nearest
   * first, a dot per sensor, the highest value; under it the sites from « medium »; Madininair's scale with the level near the place.
   */
  fun sargassum(g: SargassumGases): SargPage {
    val by = LinkedHashMap<String, MutableList<SargassumSite>>()
    g.sites.forEach { by.getOrPut(it.communeKey) { mutableListOf() } += it }
    val communes =
      by.values.map { sites ->
        val levels = sites.mapNotNull { it.h2sLevel }
        val peak = sites.filter { it.h2sPpm != null }.maxByOrNull { it.h2sPpm!! }
        Triple(sites, levels.maxOrNull(), peak)
      }.sortedBy { it.first.first().communeKm ?: 999.0 }
    val nearTop = communes.filter { (s, _, _) -> s.first().communeKm?.let { it <= SARG_NEAR_KM } == true }.maxOfOrNull { it.second ?: 0 } ?: 0
    val day = isoParts(g.date)?.let { (y, m, d) -> dayWords(y, m, d) }
    return SargPage(
      day = day?.let { Lang.pick("$it, midi", "$it, noon") },
      communes =
        communes.map { (sites, top, peak) ->
          val first = sites.first()
          SargCommune(
            name = first.communeName,
            km = first.communeKm?.let { "${fmt(it)}${NBSP}km" },
            levels = sites.map { it.h2sLevel }.sortedByDescending { it ?: 0 },
            top = top,
            value = peak?.let(::sargPpm)?.let { "$it${NBSP}ppm" },
            hot = sites.filter { (it.h2sLevel ?: 0) >= SARG_FROM }.joinToString(", ") { it.name.split(" - ").first() }.ifEmpty { null },
          )
        },
      nearTop = nearTop,
      credit = Lang.pick("Données${NBSP}: Madininair · relayées par Vigie", "Data: Madininair · relayed by Vigie"),
    )
  }

  // ------------------------------------------------------------------------------------------------------------ Éclipse

  /** How far the ensemble forecast of the clouds reaches (about 14 days). */
  private const val ENSEMBLE_S = 14 * 86_400L

  private val KIND = mapOf("total" to "totale", "annular" to "annulaire", "partial" to "partielle")
  private val KIND_EN = mapOf("total" to "total", "annular" to "annular", "partial" to "partial")

  /** A column of the times: its name, its time, the Sun then. */
  data class EclCol(val label: String, val time: String, val below: String, val main: Boolean)

  /** A row of the clouds: its words on the left and the right, its bar ([odds]; a dashed empty bar when [dashed]). */
  data class CloudRow(val left: String, val right: String, val rightPlain: Boolean, val odds: CloudOdds?, val dashed: Boolean)

  data class EclipsePage(
    val day: String,
    val here: List<Part>,
    val wider: String?,
    val cols: List<EclCol>,
    val edges: List<String>,
    val clouds: List<CloudRow>,
    val legend: Boolean,
    val note: String?,
    val frame: EclipseFrame?,
    val credit: String,
  )

  /**
   * The offset of the place's clocks on the day of the eclipse, months away (summer time may have started or ended): the phone's
   * time zone then, when it is the place's now ([offsetNowS], the offset `/v1/point` gives). Otherwise null, and the times are
   * said in UTC (the integration's `with_local_offset`).
   */
  fun eclipseOffset(e: Eclipse, offsetNowS: Int, now: Long, zone: TimeZone = TimeZone.getDefault()): Int? {
    if (zone.getOffset(now * 1000) / 1000 != offsetNowS) return null
    return zone.getOffset(e.greatestUtc * 1000) / 1000
  }

  private fun eclHm(ts: Long, offset: Int?): String {
    val s = Math.floorMod(ts + (offset ?: 0), 86_400L)
    val h = s / 3600
    val m = s % 3600 / 60
    val t =
      if (Lang.en) "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
      else if (m == 0L) "$h${NBSP}h" else "$h${NBSP}h${NBSP}${m.toString().padStart(2, '0')}"
    return if (offset != null) t else "$t${NBSP}UTC"
  }

  private fun eclDay(ts: Long, now: Long, offset: Int?, year: Boolean): String {
    val o = offset ?: 0
    val key = Math.floorDiv(ts + o, 86_400L)
    val today = Math.floorDiv(now + o, 86_400L)
    if (key == today) return Lang.pick("aujourd’hui", "today")
    if (key == today + 1) return Lang.pick("demain", "tomorrow")
    val (y, m, d) = civil(key)
    return dayWords(y, m, d, year || y != civil(today).first)
  }

  private fun pct(share: Double) = "${fmt(share * 100)}${if (Lang.en) "%" else "${NBSP}%"}"

  private fun duration(s: Double) = if (s >= 60) "${floor(s / 60).toInt()}${NBSP}min${NBSP}${(s % 60).roundToInt().toString().padStart(2, '0')}${NBSP}s" else "${s.roundToInt()}${NBSP}s"

  /** The credit of the eclipse from its attribution: the predictions, ΔT, the clouds of past years, Open-Meteo. */
  fun eclipseCredit(attribution: String?): String {
    val a = attribution ?: ""
    val parts =
      listOfNotNull(
        Lang.pick("prédictions de Fred Espenak (NASA GSFC)", "predictions by Fred Espenak (NASA GSFC)").takeIf { "Espenak" in a },
        "ΔT${if (Lang.en) ": " else "${NBSP}: "}IERS".takeIf { "IERS" in a },
        Lang.pick("nuages des années passées${NBSP}: ERA5 (Copernicus)", "past years’ clouds: ERA5 (Copernicus)").takeIf { "ERA5" in a },
        "Open-Meteo".takeIf { "Open-Meteo" in a },
      )
    return if (parts.isEmpty()) "" else Lang.pick("Données${NBSP}: ", "Data: ") + parts.joinToString(" · ")
  }

  /**
   * The Eclipse view (the card's `eclipseView`, sketch C): the day, what the place sees, the three times with the Sun's height,
   * the clouds of the maximum (the past years, the ensemble dashed until it reaches the eclipse, the hourly cover within 48 hours).
   * [offset] is [eclipseOffset]'s.
   */
  fun eclipse(e: Eclipse, now: Long, offset: Int?): EclipsePage {
    val max = e.contact("maximum")
    val begin = e.contact("partial_begin")
    val finish = e.contact("partial_end")
    val peak = max?.timeUtc ?: e.greatestUtc
    val kinds = Lang.pick(KIND, KIND_EN)
    val k = kinds[e.hereKind] ?: Lang.pick("partielle", "partial")
    val here = mutableListOf(Part(Lang.pick("Éclipse $k ici", "${cap(k)} eclipse here")))
    when {
      e.hereKind == "total" && e.centralDurationS != null -> here += Part(Lang.pick(" · ${duration(e.centralDurationS)} de totalité", " · ${duration(e.centralDurationS)} of totality"))
      e.hereKind == "annular" && e.centralDurationS != null -> here += Part(Lang.pick(" · ${duration(e.centralDurationS)} d’anneau", " · ${duration(e.centralDurationS)} of annularity"))
      e.obscuration != null -> {
        here += Part(" · ")
        here += Part(pct(e.obscuration), bold = true)
        here += Part(Lang.pick(" du Soleil caché", " of the Sun covered"))
      }
    }
    val other = e.kind?.let { kinds[it] }
    val wider =
      if (e.hereKind == "partial" && e.kind != "partial" && other != null)
        Lang.pick("${cap(other)} ailleurs sur sa bande", "${cap(other)} elsewhere along its path")
      else null
    fun col(label: String, ct: EclipseContact?, edge: Pair<Long, String>?, main: Boolean): EclCol {
      val time = ct?.let { eclHm(it.timeUtc, offset) } ?: edge?.let { eclHm(it.first, offset) } ?: "–"
      val below =
        if (ct != null) (if (ct.sunUp == true && ct.sunAltitudeDeg != null) Lang.pick("Soleil à ${fmt(ct.sunAltitudeDeg)}°", "Sun at ${fmt(ct.sunAltitudeDeg)}°") else Lang.pick("Soleil couché", "Sun below horizon"))
        else edge?.second ?: ""
      return EclCol(label, time, below, main)
    }
    val rise = e.sunriseUtc?.let { it to Lang.pick("lever", "sunrise") }
    val set = e.sunsetUtc?.let { it to Lang.pick("coucher", "sunset") }
    val cols =
      listOf(
        col(Lang.pick("Début", "Start"), begin, if (begin == null) rise else null, false),
        col("Maximum", max, null, true),
        col(Lang.pick("Fin", "End"), finish, if (finish == null) set else null, false),
      )
    val edges =
      listOfNotNull(
        rise?.takeIf { begin == null }?.let { Lang.pick("Le Soleil se lève éclipsé à ${eclHm(it.first, offset)}", "The Sun rises eclipsed at ${eclHm(it.first, offset)}") },
        set?.takeIf { finish == null }?.let { Lang.pick("Le Soleil se couche éclipsé à ${eclHm(it.first, offset)}", "The Sun sets eclipsed at ${eclHm(it.first, offset)}") },
      )
    val clouds = mutableListOf<CloudRow>()
    e.coverPct?.let {
      clouds += CloudRow(
        Lang.pick("Prévision heure par heure", "Hourly forecast"),
        Lang.pick("${fmt(it)}${NBSP}% de nuages", "${fmt(it)}% clouds"),
        false,
        null,
        false,
      )
    }
    e.past?.let {
      clouds += CloudRow(
        Lang.pick("Années passées · ${it.years ?: ""}", "Past years · ${it.years ?: ""}"),
        Lang.pick("${pct(it.clearShare)} dégagé", "${pct(it.clearShare)} clear"),
        false,
        it,
        false,
      )
    }
    val later = e.ensemble == null && peak - now > ENSEMBLE_S
    val ens = e.ensemble
    if (ens != null) {
      clouds += CloudRow(
        Lang.pick("Prévision · ${ens.samples} scénarios ECMWF", "Forecast · ${ens.samples} ECMWF scenarios"),
        Lang.pick("${(ens.clearShare * ens.samples).roundToInt()}/${ens.samples} dégagés", "${(ens.clearShare * ens.samples).roundToInt()}/${ens.samples} clear"),
        false,
        ens,
        false,
      )
    } else if (later) {
      val (_, m, d) = civil(Math.floorDiv(peak - ENSEMBLE_S + (offset ?: 0), 86_400L))
      clouds += CloudRow(
        Lang.pick("Prévision · scénarios ECMWF", "Forecast · ECMWF scenarios"),
        Lang.pick("dès le $d ${MONTHS[m - 1]}", "from $d ${MONTHS_EN[m - 1]}"),
        true,
        null,
        true,
      )
    }
    val note =
      if (later) Lang.pick("La prévision d’ensemble s’ajoutera 14 jours avant l’éclipse.", "The ensemble forecast will appear 14 days before the eclipse.")
      else if (ens != null && e.coverPct == null)
        Lang.pick(
          "Plusieurs jours avant, la prévision des nuages reste incertaine : les scénarios se contredisent souvent.",
          "Several days out, the cloud forecast remains uncertain: scenarios often disagree.",
        )
      else null
    return EclipsePage(
      day = cap(eclDay(peak, now, offset, true)),
      here = here,
      wider = wider,
      cols = cols,
      edges = edges,
      clouds = clouds,
      legend = e.past != null || ens != null,
      note = note,
      frame = e.frame,
      credit = eclipseCredit(e.attribution),
    )
  }

  // ------------------------------------------------------------------------------------------------------- Neige au sol
  // The block of the « Pistes » tab (sketch A, under the tiles): the snow on the ground from the top down, one bar per level of
  // Météo-France's snow model, the foot and the top included, and the station that measured on a row of its own at its place
  // among the heights. Ports the card's snowBlock.

  /** The full width of a bar, unless deeper: 2 m, so that 11 cm looks small and 1.5 m deep (the author's choice, 29/11/2026). */
  const val SNOW_SCALE_CM = 200

  /** A row: a level of the model, or the station that measured ([measured], drawn in blue). */
  data class SnowRow(val elevation: String, val depthCm: Double, val words: String, val measured: Boolean)

  /** The block: the day of the model, the rows from the top down, the depth of a full bar, the notes under it. */
  data class SnowPage(val day: String, val rows: List<SnowRow>, val scaleCm: Int, val notes: String)

  /** « 1,37 m » from a metre, « 46 cm » under it. */
  fun snowDepth(cm: Double): String = if (cm >= 100) "${fmt(cm / 100, 2)}${NBSP}m" else "${fmt(cm)}${NBSP}cm"

  /** « aujourd’hui », « hier » at the place, else the day of [ts] (« 28 nov. » / « 28 Nov »). */
  fun snowDay(ts: Long, now: Long, offsetS: Int): String {
    val d = Math.floorDiv(now + offsetS, 86_400L) - Math.floorDiv(ts + offsetS, 86_400L)
    if (d == 0L) return Lang.pick("aujourd’hui", "today")
    if (d == 1L) return Lang.pick("hier", "yesterday")
    val (_, m, day) = civil(Math.floorDiv(ts, 86_400L))
    return "$day ${monthShort(m)}"
  }

  fun snow(s: SnowDepth, now: Long, offsetS: Int): SnowPage? {
    val (y, mo, d) = isoParts(s.modelDate) ?: return null
    if (s.levels.isEmpty()) return snowReadings(s, daysOf(y, mo, d) * 86_400L + 43_200L, now, offsetS)
    val rows = s.levels.map { SnowRow(NearbyBoard.metres(it.elevationM), it.depthCm, snowDepth(it.depthCm), false) }.toMutableList()
    if (rows.size < 2) return null
    val st = s.station
    if (st != null) {
      val at = s.levels.indexOfFirst { it.elevationM < st.elevationM }
      rows.add(
        if (at < 0) rows.size else at,
        SnowRow(NearbyBoard.metres(st.elevationM), st.depthCm, Lang.pick("mesuré${NBSP}: ${snowDepth(st.depthCm)}", "measured: ${snowDepth(st.depthCm)}"), true),
      )
    }
    val scale = maxOf(SNOW_SCALE_CM, (ceil(rows.maxOf { it.depthCm } / 100) * 100).toInt())
    val day = snowDay(daysOf(y, mo, d) * 86_400L + 43_200L, now, offsetS)
    val notes =
      listOfNotNull(
        Lang.pick(
          "Barres${NBSP}: modèle de Météo-France pour le massif ${s.massif ?: "–"}, terrain plat ($day).",
          "Bars: Météo-France model for the ${s.massif ?: "–"} massif, flat ground ($day).",
        ),
        Lang.pick(
          "Une barre pleine = ${snowDepth(scale.toDouble())}, un pointillé par mètre.",
          "Full bar = ${snowDepth(scale.toDouble())}, one dotted line per metre.",
        ),
        Lang.pick(
          "Entre deux paliers de 300${NBSP}m, la hauteur est interpolée.",
          "Between 300${NBSP}m steps, depth is interpolated.",
        ).takeIf { s.levels.any { it.interpolated } },
        st?.observedUtc?.let { t ->
          Lang.pick(
            "En bleu${NBSP}: hauteur mesurée ${snowDay(t, now, offsetS)} ${NearbyBoard.hm(t, offsetS)}${st.name?.let { " par le poste $it" } ?: ""}.",
            "In blue: measured depth ${snowDay(t, now, offsetS)} ${NearbyBoard.hm(t, offsetS)}${st.name?.let { " by station $it" } ?: ""}.",
          )
        },
      )
    return SnowPage(day, rows, scale, notes.joinToString(" "))
  }

  /** The block while the model has stopped: the readings of the posts (and the station's), each at its own height, the highest first. */
  private fun snowReadings(s: SnowDepth, modelDay: Long, now: Long, offsetS: Int): SnowPage? {
    val readings = (s.measures + listOfNotNull(s.station)).sortedByDescending { it.elevationM }
    val latest = readings.mapNotNull { it.observedUtc }.maxOrNull() ?: return null
    val rows =
      readings.map { SnowRow(NearbyBoard.metres(it.elevationM), it.depthCm, Lang.pick("mesuré${NBSP}: ${snowDepth(it.depthCm)}", "measured: ${snowDepth(it.depthCm)}"), true) }
    val scale = maxOf(SNOW_SCALE_CM, (ceil(rows.maxOf { it.depthCm } / 100) * 100).toInt())
    val posts =
      readings.joinToString(", ") { r ->
        val at = NearbyBoard.metres(r.elevationM)
        val day = r.observedUtc?.let { ", ${snowDay(it, now, offsetS)}" } ?: ""
        "${r.name ?: "?"} ($at$day)"
      }
    val notes =
      listOf(
        Lang.pick(
          "Le modèle de neige de Météo-France n’a plus de nouveau jour depuis le ${snowDay(modelDay, now, offsetS)}.",
          "Météo-France’s snow model has had no new day since ${snowDay(modelDay, now, offsetS)}.",
        ),
        Lang.pick("Relevés proches, chacun à son altitude, pas la neige des pistes${NBSP}: $posts.", "Readings nearby, each at its own height, not the pistes: $posts."),
      )
    return SnowPage(snowDay(latest, now, offsetS), rows, scale, notes.joinToString(" "))
  }

  /** The block's credit in the area's credit line: the model of Météo-France, when the API named it. */
  fun snowCredit(s: SnowDepth?): String? =
    s?.attribution?.let {
      val src =
        when {
          !it.startsWith("Source: Météo-France") -> it
          s.levels.isEmpty() -> Lang.pick("Météo-France (relevés des postes)", "Météo-France (posts’ readings)")
          else -> Lang.pick("Météo-France (modèle nivologique)", "Météo-France (snow model)")
        }
      Lang.pick("neige au sol${NBSP}: $src", "snow on the ground: $src")
    }
}
