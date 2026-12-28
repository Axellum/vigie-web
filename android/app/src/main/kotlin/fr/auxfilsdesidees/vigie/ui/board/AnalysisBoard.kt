package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.ClimateNormals
import fr.auxfilsdesidees.vigie.data.ClimateRecent
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.TwoDays
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The « Analyse » view of the « Lieu » tab: what today is worth against yesterday, the season and the rain of the last days, one
 * drawing by question and few figures. The rules and the words are those of the site (`src/lib/analysis.ts`): the two say the same.
 * What is not known is not said.
 */
internal object AnalysisBoard {
  private const val NBSP = '\u00A0'
  private const val DAY_S = 86_400L

  /** The hours the two days are compared over, local time (ADR 0141 of the API). */
  const val FROM = 8
  const val TO = 20

  /** A station this far above or under the place, in metres, does not say what its day is worth (the `altitude_near` of the API). */
  private const val NEAR_M = 200

  // ------------------------------------------------------------------------------------------------------------ yesterday

  /** The two days: the words, the 24 hours of each, and their warmest hours between [FROM] and [TO]. */
  data class Days(val said: String, val drawn: String, val todayC: List<Double?>, val yesterdayC: List<Double?>, val todayAt: Int, val yesterdayAt: Int, val warmer: Boolean)

  /** Today against yesterday while it is still that day at the place: an answer kept overnight speaks of the day before. */
  fun twoDays(p: PointNow, now: Long): TwoDays? = p.yesterday?.takeIf { now < it.untilUtc + 4 * 3600 }

  fun days(c: TwoDays): Days {
    val apart = Units.gap(abs(c.differenceC))
    val said =
      if (apart == Units.gap(0.0)) Lang.pick("Comme hier", "Same as yesterday")
      else if (c.differenceC > 0) Lang.pick("$apart de plus qu’hier", "$apart warmer than yesterday")
      else Lang.pick("$apart de moins qu’hier", "$apart cooler than yesterday")
    fun warmest(hours: List<Double?>) = (FROM..TO).maxBy { hours.getOrNull(it) ?: Double.NEGATIVE_INFINITY }
    val (today, yesterday) = Units.deg(c.todayMaxC) to Units.deg(c.yesterdayMaxC)
    return Days(
      said,
      Lang.pick("Courbes de température : aujourd’hui $today au plus chaud entre 8 h et 20 h, hier $yesterday", "Temperature curves: today $today at the warmest between 8:00 and 20:00, yesterday $yesterday"),
      c.todayC,
      c.yesterdayC,
      warmest(c.todayC),
      warmest(c.yesterdayC),
      c.differenceC >= 0,
    )
  }

  fun daysNote() =
    Lang.pick(
      "Au plus chaud, entre 8 h et 20 h. Deux calculs pour le même endroit, pas deux mesures.",
      "At the warmest, between 8:00 and 20:00. Two calculations for the same place, not two measurements.",
    )

  // ------------------------------------------------------------------------------------------- what was announced the day before

  private const val WEEK_DAYS = 7

  /** « Right »: the warmest of the day within 2 °C of what was announced the day before. */
  private const val RIGHT_C = 2.0

  /**
   * The station a forecast may be judged on. Measured on the stations of France: two of them this near are within 2 °C of each other
   * on nine days out of ten at least; with 200 to 400 m between them, on less than half of the days.
   */
  private const val JUDGE_MAX_KM = 10.0
  private const val JUDGE_MAX_M = 100

  /**
   * The day of a station runs from 06:00 UTC to the next (the API says so of its rain): this far east (New Caledonia, Wallis), that is
   * the evening, and its warmest hours may be those of the next day of the place.
   */
  private const val JUDGE_MAX_OFFSET_S = 6 * 3600

  /** A day of the week; [right] is null when the announcement or the measure is missing. */
  data class WeekDay(val name: String, val announcedC: Double?, val measuredC: Double?, val right: Boolean?)

  sealed interface WeekAnswer

  /** Why there is no answer: not [yet], or never one here. */
  data class NoWeek(val why: String, val yet: Boolean = false) : WeekAnswer

  data class Week(val said: String, val days: List<WeekDay>, val note: String, val drawn: String) : WeekAnswer

  /**
   * What this phone kept of the announcements against what the station measured, on the last seven days published; or why there is no
   * answer. A missing day is a « ? », and is never counted as right.
   */
  fun wasRight(recent: ClimateRecent, announced: Map<String, Double>, p: PointNow, now: Long, here: Boolean = false): WeekAnswer {
    val silent = NoWeek(noRecentDay().why)
    val none = NoWeek(Lang.pick("aucune station comparable assez près", "no comparable station near enough"))
    if (recent.status == "no_recent_data") return silent
    val station = recent.station ?: return none
    val km = station.distanceKm?.takeIf { it <= JUDGE_MAX_KM } ?: return none
    val name = PlaceBoard.stationPlace(station.name).ifEmpty { return none }
    if (station.altitudeM == null || p.forecastElevationM == null) return NoWeek(noHeight().why)
    if (abs(station.altitudeM - p.forecastElevationM) > JUDGE_MAX_M) return none
    if (p.utcOffsetS > JUDGE_MAX_OFFSET_S) return NoWeek(Lang.pick("la journée mesurée n’est peut-être pas la même qu’ici", "the day measured may not be the same as here"))
    val measured = recent.days.mapNotNull { d -> runCatching { LocalDate.parse(d.date).toEpochDay() }.getOrNull()?.let { it to d.tmaxC } }.toMap()
    val end = measured.keys.maxOrNull() ?: return silent
    if (Math.floorDiv(now, DAY_S) - end > RAIN_MAX_AGE_DAYS) return silent
    val span = end - WEEK_DAYS + 1..end
    val days =
      span.map { day ->
        val (told, seen) = announced[LocalDate.ofEpochDay(day).toString()] to measured[day]
        WeekDay(HomeBoard.dayName(day), told, seen, if (told == null || seen == null) null else abs(told - seen) <= RIGHT_C + 1e-9)
      }
    val known = days.count { it.right != null }
    val right = days.count { it.right == true }
    if (known == 0) {
      val soon =
        // « Here » moves with the phone, and what was kept of the place left goes away.
        if (here) Lang.pick("première réponse après deux jours au même endroit, puis une par jour où Vigie est lue", "the first answer comes after two days in the same place, then one for each day Vigie is read")
        else Lang.pick("première réponse sous deux jours, puis une par jour où Vigie est lue", "the first answer comes within two days, then one for each day Vigie is read")
      return NoWeek(soon, yet = true)
    }
    val near = Units.gap(RIGHT_C)
    val note = Lang.pick("Raison, c’est à $near près, au plus chaud du jour. Mesuré ${Words.at(name)}, à ${far(km)}.", "Right means within $near, at the warmest of the day. Measured at $name, ${far(km)} away.")
    val missing = if (known < WEEK_DAYS) Lang.pick(" « ? » : prévision pas gardée, ou pas de mesure.", " \"?\": forecast not kept, or no measure.") else ""
    val (from, to) = LocalDate.ofEpochDay(span.first).dayOfMonth to LocalDate.ofEpochDay(span.last).dayOfMonth
    return Week(
      if (known == WEEK_DAYS && right > 1) Lang.pick("$right jours sur 7", "$right days out of 7") else Lang.pick("Raison $right fois sur $known", "Right $right out of $known"),
      days,
      note + missing,
      Lang.pick(
        "Du $from au $to : $right jours à $near près, ${known - right} plus loin, ${WEEK_DAYS - known} sans réponse",
        "From the $from to the $to: $right days within $near, ${known - right} further off, ${WEEK_DAYS - known} without an answer",
      ),
    )
  }

  // ------------------------------------------------------------------------------------------------------------ the season

  /** The gauge of the month, from its cold record to its heat record: the shares (0 to 1) of the normals and of the day. */
  data class Season(val said: String?, val note: String?, val drawn: String, val coldC: Double, val hotC: Double, val low: Float, val high: Float, val from: Float?, val to: Float?)

  /** Null when the records or the normals of the month are not known. The day is not set against a station far above or under the place. */
  fun season(n: ClimateNormals, p: PointNow, now: Long): Season? {
    val cold = n.cold?.value ?: return null
    val hot = n.hot?.value ?: return null
    val nMax = n.tmaxC ?: return null
    val nMin = n.tminC ?: return null
    if (hot <= cold) return null
    fun share(c: Double) = ((c - cold) / (hot - cold)).coerceIn(0.0, 1.0).toFloat()
    val day = p.days.firstOrNull { it.date == PlaceBoard.isoDay(now, p.utcOffsetS) }
    val altitude = n.station?.altitudeM
    val near = altitude != null && p.forecastElevationM != null && abs(altitude - p.forecastElevationM) <= NEAR_M
    val dMax = day?.tmaxC.takeIf { near }
    val dMin = day?.tminC.takeIf { near }
    if (dMax == null) {
      val drawn = Lang.pick("Du record de froid au record de chaleur du mois, et la normale", "From the cold record to the heat record of the month, and the normal")
      return Season(null, normalsOf(n), drawn, cold, hot, share(nMin), share(nMax), null, null)
    }
    // A rule of Vigie, not of Météo-France: more than 1 °C on average from the normals is « milder » or « cooler ».
    val byDay = dMax - nMax
    val byNight = dMin?.let { it - nMin }
    val mean = if (byNight == null) byDay else (byDay + byNight) / 2
    // The records of a station that stopped measuring do not move any more: a value past them beats nothing.
    val active = n.station?.active != false
    val record =
      if (active && dMax > hot) Lang.pick("Record de chaleur du mois battu", "Heat record of the month beaten")
      else if (active && dMin != null && dMin < cold) Lang.pick("Record de froid du mois battu", "Cold record of the month beaten")
      else null
    val said =
      record
        ?: if (mean > 1) Lang.pick("Plus chaud que la normale", "Warmer than normal")
        else if (mean < -1) Lang.pick("Plus frais que la normale", "Cooler than normal")
        else Lang.pick("Proche des normales", "Close to normal")
    val mostly =
      if (record != null || byNight == null || abs(mean) <= 1 || abs(abs(byNight) - abs(byDay)) < 1) null
      else if (abs(byNight) > abs(byDay)) Lang.pick("Surtout la nuit", "Mostly at night")
      else Lang.pick("Surtout le jour", "Mostly in the daytime")
    val drawn =
      if (dMin == null) said
      else Lang.pick("Du record de froid au record de chaleur du mois : la normale, et aujourd’hui de ${Units.deg(dMin)} à ${Units.deg(dMax)}", "From the cold record to the heat record of the month: the normal, and today from ${Units.deg(dMin)} to ${Units.deg(dMax)}")
    return Season(said, listOfNotNull(mostly?.let { "$it." }, normalsOf(n)).joinToString(" ").ifEmpty { null }, drawn, cold, hot, share(nMin), share(nMax), share(dMin ?: dMax), share(dMax))
  }

  /** The station of the normals, named with its distance: a record is that station's, not the place's. */
  private fun normalsOf(n: ClimateNormals): String? {
    val name = PlaceBoard.stationPlace(n.station?.name).ifEmpty { return null }
    val km = far(n.station?.distanceKm ?: return null)
    return Lang.pick("Normales ${Words.of(name)}, à $km.", "Normals of $name, $km away.")
  }

  private fun far(km: Double) = "${HomeBoard.fmt(km, if (km < 10) 1 else 0)}${NBSP}km"

  // ------------------------------------------------------------------------------------------------------------ the rain

  const val RAIN_DAYS = 10

  /** The farthest station whose rain is shown for the place, named with its distance. */
  private const val RAIN_MAX_KM = 25.0

  /** Its altitude against that of the place, at most; past [RAIN_SAID_M] the difference is said. */
  private const val RAIN_MAX_M = 500
  private const val RAIN_SAID_M = 200

  /** An older last day is not « recent » any more: yesterday is published at midday, the day before is there until then. */
  private const val RAIN_MAX_AGE_DAYS = 4

  /** The rain of a day: its number in the month, and the rain, null when the station gave none. */
  data class RainDay(val number: Int, val mm: Double?)

  sealed interface RainAnswer

  /** Why no rain is shown. */
  data class NoRain(val why: String) : RainAnswer

  /** The ten days from the oldest, the share of the month's normal they make (null when it is not known), and the words. */
  data class Rain(val said: String?, val days: List<RainDay>, val share: Double?, val note: String, val drawn: String) : RainAnswer

  private fun noStation() = NoRain(Lang.pick("aucune station de mesure à moins de 25${NBSP}km", "no measuring station within 25${NBSP}km"))

  private fun otherHeight() = NoRain(Lang.pick("la station la plus proche est à une tout autre altitude", "the nearest station stands at quite another height"))

  private fun noRecentDay() = NoRain(Lang.pick("la station la plus proche n’a pas publié ces derniers jours", "the nearest station has not published the last days"))

  private fun noHeight() = NoRain(Lang.pick("l’altitude du lieu n’est pas connue", "the height of the place is not known"))

  /**
   * The rain of the last ten days at the nearest station, or why it is not shown: too far, far above or under the place, silent for days. The word is a rule of Vigie: the ten days against a third of the month's normal, under a half « dry »,
   * over one and a half « wet »; never on days that are missing, nor « wet » under 20 mm (a third of a Mediterranean July is 2 mm).
   */
  fun rain(recent: ClimateRecent, normals: ClimateNormals?, p: PointNow, now: Long): RainAnswer {
    if (recent.status == "no_recent_data") return noRecentDay()
    val station = recent.station ?: return noStation()
    val km = station.distanceKm ?: return noStation()
    val name = PlaceBoard.stationPlace(station.name).ifEmpty { return noStation() }
    if (km > RAIN_MAX_KM) return noStation()
    // Without both heights, the rain of a station that may stand far above the place is not given as near.
    if (station.altitudeM == null || p.forecastElevationM == null) return noHeight()
    val above = ((station.altitudeM - p.forecastElevationM) / 10).roundToInt() * 10
    if (abs(above) > RAIN_MAX_M) return otherHeight()
    val byDate = recent.days.mapNotNull { d -> runCatching { LocalDate.parse(d.date).toEpochDay() }.getOrNull()?.let { it to d.rainMm } }.toMap()
    val end = byDate.keys.maxOrNull() ?: return noRecentDay()
    if (Math.floorDiv(now, DAY_S) - end > RAIN_MAX_AGE_DAYS) return noRecentDay()
    val days = (end - RAIN_DAYS + 1..end).map { RainDay(LocalDate.ofEpochDay(it).dayOfMonth, byDate[it]) }
    val rains = days.mapNotNull { it.mm }
    if (rains.isEmpty()) return NoRain(Lang.pick("la station la plus proche ne donne pas sa pluie", "the nearest station does not give its rain"))
    val total = rains.sum()
    val share = normals?.takeIf { it.station?.id != null && it.station.id == station.id }?.rainMm?.takeIf { it > 0 }?.let { total / it }
    val said =
      if (rains.size < RAIN_DAYS) null
      else if (rains.all { it < 0.2 }) Lang.pick("Dix jours sans pluie", "Ten days without rain")
      else if (share == null) null
      else if (share * 3 < 0.5) Lang.pick("Dix jours plutôt secs", "Ten rather dry days")
      else if (share * 3 > 1.5 && total >= 20) Lang.pick("Dix jours bien arrosés", "Ten wet days")
      else Lang.pick("Dix jours ordinaires", "Ten ordinary days")
    val mm = "${HomeBoard.fmt(total, if (total < 10) 1 else 0)}${NBSP}mm"
    val partly = if (rains.size < RAIN_DAYS) Lang.pick(" (${rains.size} jours connus sur dix)", " (${rains.size} days known out of ten)") else ""
    return Rain(
      said,
      days,
      share,
      "${total(mm, share, normals?.month)}$partly. ${measuredAt(name, km, above)}",
      Lang.pick("Pluie de chaque jour, du ${days.first().number} au ${days.last().number} : $mm en tout", "Rain of each day, from the ${days.first().number} to the ${days.last().number}: $mm in all"),
    )
  }

  /** The height of the bars: the wettest day, and at least 5 mm, so that a drizzle does not fill the drawing. */
  fun rainTop(days: List<RainDay>): Double = max(5.0, days.maxOf { it.mm ?: 0.0 })

  /** « 79 mm, les deux tiers d'un mois de décembre »: the nearest simple share; under a fifth of the month, the total alone. */
  private fun total(mm: String, share: Double?, month: Int?): String {
    val name = PlaceBoard.monthName(month)
    if (share == null || share < 0.2 || name.isEmpty()) return Lang.pick("$mm en dix jours", "$mm in ten days")
    val of = if (name.first() in "aeiou") "d’$name" else "de $name"
    if (share > 1.15) return Lang.pick("$mm, plus que tout un mois $of", "$mm, more than a whole usual $name")
    val (_, fr, en) = SHARES.minBy { abs(it.first - share) }
    return Lang.pick("$mm, $fr un mois $of".replace("de un", "d’un"), "$mm, $en usual $name")
  }

  private val SHARES =
    listOf(
      Triple(0.25, "le quart de", "a quarter of a"),
      Triple(1 / 3.0, "le tiers de", "a third of a"),
      Triple(0.5, "la moitié de", "half of a"),
      Triple(2 / 3.0, "les deux tiers de", "two thirds of a"),
      Triple(0.75, "les trois quarts de", "three quarters of a"),
      Triple(1.0, "autant que tout", "as much as a whole"),
    )

  /** The station is always named with its distance, and its height when it counts: its rain is not that of the place. */
  private fun measuredAt(name: String, km: Double, above: Int): String {
    val far = far(km)
    val high = "${abs(above)}${NBSP}m"
    return if (abs(above) <= RAIN_SAID_M) Lang.pick("Mesuré ${Words.at(name)}, à $far.", "Measured at $name, $far away.")
    else if (above > 0) Lang.pick("Mesuré ${Words.at(name)}, à $far et $high plus haut.", "Measured at $name, $far away and $high higher.")
    else Lang.pick("Mesuré ${Words.at(name)}, à $far et $high plus bas.", "Measured at $name, $far away and $high lower.")
  }
}
