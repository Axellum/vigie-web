package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainRate
import fr.auxfilsdesidees.vigie.data.Unsure
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.DayRain as SeenRain
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What the home page says, worked out as the Home Assistant card works it out (`vigie-card.js` of vigie-api, its home page:
 * `nowBlock`, `rainTile`, `seasonPill`, `hoursBlock`, `daysBlock`), so the app and the card never say two things. Pure
 * functions of the point and the clock: the views of `HomeBoardView.kt` only draw what comes out of here. The words are
 * the card's, French or English as [Lang] (its `TEXT.fr` and `TEXT.en`).
 */
object HomeBoard {
  private const val NBSP = '\u00A0'

  // ------------------------------------------------------------------------------------------------------- numbers, clock

  /** A number as the card writes it: rounded to [digits], a comma in French (a point in English), « – » without one. */
  fun fmt(v: Double?, digits: Int = 0): String {
    if (v == null || v.isNaN()) return "–"
    val s =
      if (digits == 0) v.roundToInt().toString()
      else {
        val p = Math.pow(10.0, digits.toDouble())
        val r = (v * p).roundToLong() / p
        if (r == floor(r)) r.toLong().toString() else r.toString()
      }
    val signed = s.replace('-', '−') // the minus sign, as [Words.degrees]
    return if (Lang.en) signed else signed.replace('.', ',')
  }

  /** « 15 h 42 », « 15 h » on the hour, at the place; « 15:42 », « 15:00 » in English. */
  fun hm(ts: Long, offsetS: Int): String {
    val s = Math.floorMod(ts + offsetS, 86_400L)
    val h = s / 3600
    val m = s % 3600 / 60
    if (Lang.en) return "${pad2(h)}:${pad2(m)}"
    return if (m == 0L) "$h${NBSP}h" else "$h${NBSP}h${NBSP}${m.toString().padStart(2, '0')}"
  }

  /** « 15 h »: the hour alone; « 15:00 » in English. */
  fun hourOnly(ts: Long, offsetS: Int): String {
    val h = Math.floorMod(ts + offsetS, 86_400L) / 3600
    return if (Lang.en) "${pad2(h)}:00" else "$h${NBSP}h"
  }

  /** The local day of [ts] at the place, as days since 1970-01-01. */
  fun localDay(ts: Long, offsetS: Int): Long = Math.floorDiv(ts + offsetS, 86_400L)

  /** Days since 1970-01-01 of a date `2026-11-27`; null when it does not read. */
  fun dayOf(iso: String): Long? {
    if (iso.length < 10) return null
    val y = iso.substring(0, 4).toLongOrNull() ?: return null
    val m = iso.substring(5, 7).toLongOrNull() ?: return null
    val d = iso.substring(8, 10).toLongOrNull() ?: return null
    val yy = if (m <= 2) y - 1 else y
    val era = Math.floorDiv(yy, 400L)
    val yoe = yy - era * 400
    val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
    return era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
  }

  private val DAY_NAMES = listOf("Jeu", "Ven", "Sam", "Dim", "Lun", "Mar", "Mer") // 1970-01-01 was a Thursday
  private val DAY_NAMES_EN = listOf("Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed")

  /** « Sam » (« Sat »), the short name of a day (days since 1970). */
  fun dayName(day: Long): String = Lang.pick(DAY_NAMES, DAY_NAMES_EN)[Math.floorMod(day, 7L).toInt()]

  /** The day of the month of a day (days since 1970). */
  fun dayOfMonth(day: Long): Int {
    val z = day + 719_468
    val era = Math.floorDiv(z, 146_097L)
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    return (doy - (153 * mp + 2) / 5 + 1).toInt()
  }

  /**
   * « demain », « après-demain », a day's short name in small letters, or nothing for today; then the hour when asked. In English
   * « tomorrow », « the day after », the day's name (« Mon »: the card's small letters are French only).
   */
  fun dayWord(ts: Long, now: Long, offsetS: Int, withHour: Boolean): String {
    val d = localDay(ts, offsetS) - localDay(now, offsetS)
    val day =
      if (Lang.en) when (d) { 0L -> ""; 1L -> "tomorrow"; 2L -> "the day after"; else -> dayName(localDay(ts, offsetS)) }
      else when (d) { 0L -> ""; 1L -> "demain"; 2L -> "après-demain"; else -> dayName(localDay(ts, offsetS)).lowercase(Locale.FRENCH) }
    return listOf(day, if (withHour) hm(ts, offsetS) else "").filter { it.isNotEmpty() }.joinToString(" ")
  }

  // ---------------------------------------------------------------------------------------------------------- the sky

  /** Is the sun up at a place (refraction and the sun's radius: −0.833°)? The card's `sunUp`. */
  fun sunUp(lat: Double, lon: Double, ts: Long): Boolean {
    val d = ts / 86_400.0 - 10_957.5
    val g = rad(357.529 + 0.98560028 * d)
    val q = 280.459 + 0.98564736 * d
    val l = rad(q + 1.915 * sin(g) + 0.02 * sin(2 * g))
    val e = rad(23.439 - 0.00000036 * d)
    val ra = atan2(cos(e) * sin(l), cos(l))
    val dec = asin(sin(e) * sin(l))
    val gmst = (18.697374558 + 24.06570982441908 * d) % 24
    val ha = rad(gmst * 15 + lon) - ra
    return asin(sin(rad(lat)) * sin(dec) + cos(rad(lat)) * cos(dec) * cos(ha)) > rad(-0.833)
  }

  private fun rad(d: Double) = d * PI / 180

  /** The icon of a WMO weather code, as the Meridien screen chooses it. */
  fun wmoKind(code: Int?): String? =
    when {
      code == null -> null
      code == 0 -> "soleil"
      code <= 2 -> "eclaircies"
      code == 45 || code == 48 -> "brouillard"
      code in 51..55 -> "bruine"
      code == 56 || code == 57 || code == 66 || code == 67 -> "pluie_verglacante"
      code == 65 -> "pluie_forte"
      code in 51..67 -> "pluie"
      code == 75 -> "neige_forte"
      code == 77 -> "grains_de_neige"
      code in 71..77 -> "neige"
      code == 80 || code == 81 -> "averses"
      code == 82 -> "averses_violentes"
      code == 85 || code == 86 -> "averses_neige"
      code == 96 || code == 99 -> "orage_grele"
      code >= 95 -> "orage"
      else -> "couvert"
    }

  private val NIGHT = mapOf("soleil" to "lune", "eclaircies" to "nuit_nuageuse", "averses" to "averses_nuit", "averses_neige" to "averses_neige_nuit")

  /** The night icon of a kind when [isDay] is false. */
  fun atNight(kind: String?, isDay: Boolean?): String? = if (isDay == false) NIGHT[kind] ?: kind else kind

  /** The share of sun of a weather code, when the hours give no cloud cover. */
  fun sunOfCode(code: Int?): Double =
    when {
      code == null -> 0.3
      code == 0 -> 0.9
      code == 1 -> 0.75
      code == 2 -> 0.5
      code == 3 -> 0.12
      code <= 48 -> 0.1
      else -> 0.06
    }

  /** The share of sun of some hours: 1 − the cloud cover of their hours of daylight; null without one. */
  fun sunOfHours(hours: List<HourWeather>): Double? {
    val lit = hours.filter { it.isDay != false && it.cloudCoverPct != null }
    return if (lit.isEmpty()) null else lit.sumOf { 1 - it.cloudCoverPct!! / 100 } / lit.size
  }

  /** Day or night at an hour: its flag, else the sun [midS] seconds after its start, else day. */
  fun isDayAt(p: PointNow, h: HourWeather, midS: Long = 1800): Boolean =
    h.isDay ?: if (p.lat != null && p.lon != null) sunUp(p.lat, p.lon, h.timeUtc + midS) else true

  /** Where the wind of some hours comes from: the mean of their vectors weighted by the speed; null without wind. */
  fun windFrom(hours: List<HourWeather>): Double? {
    var x = 0.0
    var y = 0.0
    for (h in hours) if (h.windDeg != null && h.windKmh != null) {
      x += sin(rad(h.windDeg)) * h.windKmh
      y += cos(rad(h.windDeg)) * h.windKmh
    }
    return if (x == 0.0 && y == 0.0) null else (atan2(x, y) * 180 / PI + 360) % 360
  }

  /** The hours from the hour under way. */
  fun currentHours(p: PointNow, now: Long): List<HourWeather> = p.hours.filter { it.timeUtc >= now - Math.floorMod(now, 3600L) }

  // ------------------------------------------------------------------------------------------------------------- now

  /** The weather now: icon, temperature, its words, feeling, wind. [sun]: by the sun itself, else as its hour, which is one of the day to its end when it sets in it. */
  data class Now(val kind: String?, val temp: Double?, val label: String?, val feels: Double?, val humidity: Double?, val wind: Double?, val gust: Double?, val deg: Double?)

  fun now(p: PointNow, now: Long, sun: Boolean = false): Now {
    // The hour under way at the place, half an hour away from ours in India.
    val first = p.hours.lastOrNull { it.timeUtc <= now && now < it.timeUtc + 3600 } ?: currentHours(p, now).firstOrNull()
    val up = if (p.lat != null && p.lon != null) sunUp(p.lat, p.lon, now) else null
    val isDay = if (sun) up ?: first?.isDay else first?.isDay ?: up
    return Now(atNight(wmoKind(p.weatherCode), isDay), p.tempC, Words.weatherAt(p.weatherCode, isDay), p.feelsLikeC, p.humidityPct, p.windKmh, p.gustKmh, p.windDeg)
  }

  /** A measure a little ahead of the phone's clock is kept; further ahead, the clock is wrong and its age is not known. */
  private const val FOG_AHEAD_S = 300L

  /**
   * « Brouillard mesuré à 8 km, à 7 h 36 »: the fog a ground station near [place] measures, null unless its measure is recent.
   * It is a measure somewhere else: its distance and its hour stay with it, and the icon and the words of now do not follow it.
   * The weather is asked at a node of the grid and the API's own distance starts there: this one is counted from the place itself.
   */
  fun fogLine(p: PointNow, place: Place, now: Long): String? {
    val fog = p.measuredFog ?: return null
    if (now - fog.measuredUtc !in -FOG_AHEAD_S..fog.maxAgeMinutes * 60L) return null
    val km = Geo.km(place.lat, place.lon, fog.lat, fog.lon).roundToInt()
    val at = hm(fog.measuredUtc, p.utcOffsetS)
    return if (km > 0) Lang.pick("Brouillard mesuré à $km${NBSP}km, à $at", "Fog measured $km${NBSP}km away, at $at")
    else Lang.pick("Brouillard mesuré à moins de 1${NBSP}km, à $at", "Fog measured less than 1${NBSP}km away, at $at")
  }

  /**
   * « 6° de moins qu’hier », the words of the « Analyse » view: only a difference the API finds worth a mention, and until 20:00 at
   * the place (an answer kept overnight included), as on the site. The view itself says the smaller ones too.
   */
  fun yesterdayLine(p: PointNow, now: Long): String? = p.yesterday?.takeIf { it.notable && now < it.untilUtc }?.let { AnalysisBoard.days(it).said }

  /** The highest gust of the next hours: AROME-PI's 15-minute steps where there are, else the next 12 hours. */
  fun gustPeak(p: PointNow, now: Long): Pair<Double, Long>? {
    val steps = p.shortTerm?.steps.orEmpty().filter { it.gustKmh != null && it.timeUtc + 900 > now }
    if (steps.isNotEmpty()) return steps.maxBy { it.gustKmh!! }.let { it.gustKmh!! to it.timeUtc }
    val hours = currentHours(p, now).take(12).filter { it.gustKmh != null }
    return hours.maxByOrNull { it.gustKmh!! }?.let { it.gustKmh!! to it.timeUtc }
  }

  /**
   * The gust to come when it is well above the one of now: 40 km/h or more, and 10 km/h more than now (« raf. 80 à 21 h », the hour
   * it falls in, or « à 21 h 45 » within the hour under way). Null otherwise, and for a gust already under way. The quarter hours of AROME-PI end after five hours or so: the
   * hours after them are read too, up to the twelfth.
   */
  fun gustAhead(p: PointNow, now: Long): String? {
    val steps = p.shortTerm?.steps.orEmpty().filter { it.gustKmh != null }
    val end = steps.maxOfOrNull { it.timeUtc + 900 } ?: 0
    val near = steps.map { it.gustKmh!! to it.timeUtc }
    val later = currentHours(p, now).take(12).filter { it.gustKmh != null && it.timeUtc >= end }.map { it.gustKmh!! to it.timeUtc }
    // Those still to come only: the one under way would hide the next.
    val (v, at) = (near + later).filter { it.second > now }.maxByOrNull { it.first } ?: return null
    if (v < 40 || v < (p.gustKmh ?: p.windKmh ?: 0.0) + 10) return null
    // The hour it falls in, or its own minute when that hour has begun.
    val hour = at - Math.floorMod(at + p.utcOffsetS, 3600L)
    return "${gustsAbbr()} ${Units.windFigure(v)} ${Lang.pick("à", "at")} ${hm(if (hour > now) hour else at, p.utcOffsetS)}"
  }

  /** The trend of the pressure, the rule of the Vigie site: 1 hPa or more in 3 hours. « ↗ », « ↘ », « → » or nothing. */
  fun pressureTrend(p: PointNow, now: Long): String {
    val ph = p.pressureHistory
    if (ph.size < 2) return ""
    val last = ph.last()
    if (now - last.timeUtc > 3 * 3600) return ""
    val target = last.timeUtc - 10_800
    val old = ph.minBy { kotlin.math.abs(it.timeUtc - target) }
    val hours = (last.timeUtc - old.timeUtc) / 3600.0
    if (hours < 1.5) return ""
    val per3 = (last.hpa - old.hpa) * 3 / hours
    return if (per3 >= 1) "↗" else if (per3 <= -1) "↘" else "→"
  }

  /** The next sunrise and sunset to the minute, and whether the sun is up now; null without the point. */
  data class SunTimes(val up: Boolean, val rise: Long?, val set: Long?)

  fun sunTimes(p: PointNow, now: Long): SunTimes? {
    val lat = p.lat ?: return null
    val lon = p.lon ?: return null
    val upNow = sunUp(lat, lon, now)
    var rise: Long? = null
    var set: Long? = null
    var prev = upNow
    var i = 1
    while (i <= 156 && !(rise != null && set != null)) {
      val ts = now + i * 600L
      val u = sunUp(lat, lon, ts)
      if (u != prev) {
        var a = ts - 600
        var b = ts
        while (b - a > 60) {
          val m = (a + b) / 2
          if (sunUp(lat, lon, m) == prev) a = m else b = m
        }
        if (u && rise == null) rise = b
        if (!u && set == null) set = b
        prev = u
      }
      i++
    }
    return SunTimes(upNow, rise, set)
  }

  private val AQI_FROM = intArrayOf(20, 40, 60, 80, 100)
  val AQI_TONE = listOf("vert", "vert", "jaune", "orange", "rouge", "rouge")
  private val AQI_WORD = listOf("bon", "assez bon", "moyen", "dégradé", "mauvais", "très mauvais")
  private val AQI_WORD_EN = listOf("good", "fair", "moderate", "poor", "very poor", "extremely poor")

  /** The word and the tone of the European air quality index, in the bands of the site. */
  fun air(aqi: Double): Pair<String, String> {
    val i = AQI_FROM.count { aqi >= it }
    return Lang.pick(AQI_WORD, AQI_WORD_EN)[i] to AQI_TONE[i]
  }

  // ------------------------------------------------------------------------------------------------------------- rain

  /** A step of the rain of the hour: its rate in mm/h, its length, and its start ([known] false: counted from now). */
  data class Bar(val r: Double, val minutes: Int, val known: Boolean, val at: Long)

  /** The steps of the nowcast still to come: twelve 5-minute rates (PIAF) or four 15-minute amounts, in mm/h. */
  fun nowcastBars(p: PointNow, now: Long): List<Bar> {
    val rn = p.rainSoon ?: return emptyList()
    val rates = rn.rate5mMmH?.takeIf { it.isNotEmpty() }
    val minutes = if (rates != null) 5 else rn.stepMinutes
    val start = rn.startUtc
    val series = rates ?: rn.mmPerStep.map { it * 60 / minutes }
    // The step of now is the radar's when it was read (the card's `measuredNow`).
    val measured = rn.measuredNow(now)
    return series.mapIndexed { i, r -> Bar(r, minutes, start != null, (start ?: now) + i * minutes * 60L) }
      .filter { !it.known || it.at + it.minutes * 60 > now }
      .map { b -> if (measured != null && b.known && b.at <= now) b.copy(r = if (measured) maxOf(b.r, rn.radarRate) else 0.0) else b }
  }

  /**
   * The end of a half hour of nowcast (the radar extended by Vigie, Martinique and Guadeloupe): the next rain after a dry half
   * hour is looked for from there, not from the hour. Null for an hour, or without the start of the steps.
   */
  fun nowcastEnd(p: PointNow): Long? {
    val rn = p.rainSoon ?: return null
    val start = rn.startUtc ?: return null
    return if (rn.halfHour) start + rn.horizonMinutes * 60L else null
  }

  /**
   * Minutes to the first rain of the hour: 0 when it rains now, −1 for none in the hour, null without a nowcast. Whether it
   * rains now is the radar's where the API measured it lately (`wet_now`, vigie-api ADR 0082; [RainNowcast.measuredNow]); the
   * rain to come is the first step that starts after now.
   */
  fun nowcastFirst(p: PointNow, now: Long): Int? {
    val rn = p.rainSoon ?: return null
    val rates = rn.rate5mMmH?.takeIf { it.isNotEmpty() }
    val series = rates ?: rn.mmPerStep
    if (series.isEmpty()) return null
    val measured = rn.measuredNow(now)
    if (measured == true) return 0
    val minutes = if (rates != null) 5 else rn.stepMinutes
    val start = rn.startUtc
    for (i in series.indices) {
      if (!(series[i] > 0)) continue
      if (start == null) {
        if (i == 0 && measured == false) continue
        return i * minutes
      }
      val from = start + i * minutes * 60L
      if (from + minutes * 60 <= now) continue
      // The radar measures it dry now: the step under way is not rain yet.
      if (from <= now && measured == false) continue
      return maxOf(0, ceil((from - now) / 60.0).toInt())
    }
    return -1
  }

  internal val SNOWY = setOf("snow", "wet_snow", "snow_pellets")

  /** The kind of precipitation of a WMO code, in the words of AROME-PI. */
  fun wmoPrecip(code: Int?): String =
    when {
      code == null -> "rain"
      code in 71..77 || code == 85 || code == 86 -> "snow"
      code == 56 || code == 57 || code == 66 || code == 67 -> "freezing"
      code in 51..55 -> "drizzle"
      else -> "rain"
    }

  /**
   * The kind of precipitation at a time: AROME-PI's step there, else the hour, else the weather now. An hour whose code says no
   * precipitation leaves the kind to the weather now (the card's `kindAt`): the snow of now under an overcast hour is snow, not rain;
   * within the hour to come alone, as it says nothing of a rain of tonight.
   */
  fun kindAt(p: PointNow, now: Long, ts: Long): String {
    val st = p.shortTerm
    val m = (st?.intervalMinutes ?: 15) * 60L
    st?.steps?.firstOrNull { it.timeUtc <= ts && ts < it.timeUtc + m && it.precipitation != null && it.precipitation != "none" }?.let { return it.precipitation!! }
    val h = currentHours(p, now).firstOrNull { it.timeUtc <= ts && ts < it.timeUtc + 3600 }
    return wmoPrecip(listOf(h?.weatherCode, p.weatherCode.takeIf { ts < now + 3600 }).firstOrNull { it != null && it >= 51 })
  }

  /** One slot of the rain to come: [wet], its kind in the words of AROME-PI when known, its rate in mm/h when known. */
  data class Slot(val from: Long, val to: Long, val wet: Boolean, val r: Double?, val kind: String? = null)

  /** The rain from now on: the nowcast, then AROME-PI by 15 minutes, then the hours; each only where the one before says nothing. */
  fun rainSlots(p: PointNow, now: Long): List<Slot> {
    val out = ArrayList<Slot>()
    // Only the time no finer source has said: past the last one, and the holes between two, never before the first.
    fun push(from: Long, to: Long, wet: Boolean, r: Double?, kind: String?) {
      var at = maxOf(from, out.firstOrNull()?.from ?: now)
      for (s in out.toList()) {
        if (s.to <= at) continue
        if (s.from >= to) break
        if (s.from > at) out += Slot(at, s.from, wet, r, kind)
        at = s.to
      }
      if (to > at) out += Slot(at, to, wet, r, kind)
      out.sortBy { it.from }
    }
    // The radar says that it falls, not what: snow and freezing rain are those of the moment; the rest is rain.
    for (b in nowcastBars(p, now)) push(b.at, b.at + b.minutes * 60, b.r > 0, b.r, if (b.r > 0) kindAt(p, now, maxOf(b.at, now)).takeIf { it in SNOWY || it == "freezing" } ?: "rain" else null)
    val st = p.shortTerm
    val m = (st?.intervalMinutes ?: 15) * 60L
    for (s in st?.steps.orEmpty()) if (s.precipitation != null) push(s.timeUtc, s.timeUtc + m, rainsAt(s), s.rainMm?.let { it * 3600 / m }, s.precipitation.takeIf { it != "none" })
    for (h in currentHours(p, now)) if (h.rainMm != null) push(h.timeUtc, h.timeUtc + 3600, h.rainMm >= 0.1, h.rainMm, wmoPrecip(h.weatherCode))
    return out
  }

  /**
   * A slice of the rain to come at the finest step the answer gives: [r] in mm/h (0 dry), [kind] in the words of AROME-PI, [wet]
   * whether it rains there by the one rule of the rain tile ([rainsAt]).
   */
  data class Slice(val from: Long, val to: Long, val r: Double, val kind: String? = null, val wet: Boolean = r > 0) {
    /** Its rate for the veil, the ribbon and the bar of the drawn sky: a wet slice at least at the first class, a dry one none. */
    val shown: Double get() = if (wet) maxOf(r, 0.1) else 0.0

    /** Its rain between [a] and [b], in mm: only a wet slice counts in the amount of a case. */
    fun mmIn(a: Long, b: Long): Double = if (wet) r * maxOf(0L, minOf(to, b) - maxOf(from, a)) / 3600 else 0.0
  }

  /**
   * The card's `rainSlices`, for the drops of the cases of the drawn sky: the nowcast by 5 minutes (the step of now as the radar
   * measured it), then AROME-PI's quarter hours (about 5 hours; wet without an amount: 0,1 mm/h), then the hours of
   * `rain_hourly`; each source from where the one before ends. Whether a slice rains is the one rule of the card (vigie-api #288,
   * the owner on 2026-12-13: "why don't we have the same thing on the detection of the rain?"): a step of the radar from any rate,
   * a quarter hour of AROME-PI as the rain tile says it ([rainsAt]), an hour from 0,1 mm; the drops, the bar of the slices, the veil
   * and the amount of a case all follow it.
   */
  fun rainSlices(p: PointNow, now: Long): List<Slice> {
    val out = ArrayList<Slice>()
    var end = now
    fun push(from: Long, to: Long, r: Double, kind: String?, wet: Boolean) {
      if (to <= end || !r.isFinite()) return
      out += Slice(maxOf(from, end), to, maxOf(0.0, r), kind, wet)
      end = to
    }
    // The nowcast has no kind of its own: snow is said as the words say it ([kindAt]), else it was drawn in drops of rain.
    for (b in nowcastBars(p, now)) push(b.at, b.at + b.minutes * 60, b.r, kindAt(p, now, maxOf(b.at, now)).takeIf { it in SNOWY }, b.r > 0)
    val st = p.shortTerm
    val m = (st?.intervalMinutes ?: 15) * 60L
    for (s in st?.steps.orEmpty()) {
      val kind = s.precipitation ?: continue
      val wet = rainsAt(s)
      push(s.timeUtc, s.timeUtc + m, s.rainMm?.let { it * 3600 / m } ?: if (wet) 0.1 else 0.0, kind.takeIf { it != "none" }, wet)
    }
    for (h in rainAhead(p, now)) push(h.at, h.at + h.s, h.mm * 3600 / h.s, null, h.mm >= 0.1)
    return out
  }

  /** Whether a quarter hour of AROME-PI rains: its kind, or an amount of 0,05 mm at least (as the rain tile says it, [nextShower]). */
  fun rainsAt(s: fr.auxfilsdesidees.vigie.data.ShortStep): Boolean = (s.precipitation != null && s.precipitation != "none") || (s.rainMm != null && s.rainMm >= 0.05)

  /** The word of a rain rate in mm/h ([RainRate]): « faible » under 2, « modérée » under 8, « forte » from 8. */
  internal fun intensity(r: Double): String =
    when (RainRate.level(r)) {
      RainRate.Level.Heavy -> Lang.pick("forte", "heavy")
      RainRate.Level.Moderate -> Lang.pick("modérée", "moderate")
      RainRate.Level.Light -> Lang.pick("faible", "light")
    }

  /**
   * After a dry hour, the next rain ([wet]) or the end of the dry spell: its [day] (« demain  », with its space, empty for
   * today) and its [time] (« 9 h »). Its two sentences are written from these, never read back from each other.
   */
  data class NextRain(val wet: Boolean, val day: String, val time: String) {
    /** The tile's line: « Prochaine pluie demain vers 9 h », « Sec jusqu’à 21 h ». */
    val sentence: String
      get() = if (wet) Lang.pick("Prochaine pluie ${day}vers $time", "Next rain ${day}around $time") else Lang.pick("Sec jusqu’à $day$time", "Dry until $day$time")

    /**
     * The end of the small widget's one sentence after « Pas de pluie »: « avant demain vers 9 h », « avant 17 h » the same
     * day (never « avant vers 17 h »), « jusqu’à 21 h ».
     */
    val widgetEnd: String
      get() =
        when {
          !wet -> Lang.pick("jusqu’à $day$time", "until $day$time")
          day.isEmpty() -> Lang.pick("avant $time", "before $time")
          else -> Lang.pick("avant ${day}vers $time", "before ${day}around $time")
        }
  }

  /** Hours where rain is likely though the forecast has no amount; [pct]: their highest chance. */
  data class Likely(val from: Long, val to: Long, val pct: Double)

  /**
   * The first hours in a row, of a time said dry from [from] to [to], where rain is likelier than not ([LIKELY_PCT]). The amount and
   * the chance come from different models (Chamonix on 2026-12-27: 0 mm and 77 % at 9 h). The time the radar tells is left to it.
   * An hour that has an amount is no such hour: a finer source said it dry. Nor is a time shorter than a quarter of an hour.
   */
  fun likelyRain(p: PointNow, now: Long, from: Long, to: Long): Likely? {
    val seen = nowcastBars(p, now).lastOrNull()?.let { it.at + it.minutes * 60L } ?: now
    var run: Likely? = null
    for (h in currentHours(p, now)) {
      val a = maxOf(h.timeUtc, from, seen)
      val b = minOf(h.timeUtc + 3600, to)
      if (b <= a) continue
      val pct = h.rainProbabilityPct?.takeIf { it >= LIKELY_PCT && (h.rainMm ?: 0.0) < WET_HOUR_MM }
      var last = run
      if (last != null && (pct == null || a > last.to)) {
        if (last.to - last.from >= 900) break
        last = null
      }
      run = pct?.let { Likely(last?.from ?: a, b, maxOf(last?.pct ?: 0.0, it)) }
    }
    return run?.takeIf { it.to - it.from >= 900 }
  }

  /**
   * After a dry hour: when the next rain comes, or, when none has an amount, until when it stays dry, which is no later than the
   * first hour where rain is likely ([likelyRain]); null when the forecast does not say.
   */
  fun nextRainAt(p: PointNow, now: Long, after: Long): NextRain? {
    val slots = rainSlots(p, now)
    val wet = slots.firstOrNull { it.wet && it.to > after }
    fun at(isWet: Boolean, ts: Long) = NextRain(isWet, dayWord(ts, now, p.utcOffsetS, false).let { if (it.isEmpty()) "" else "$it " }, hm(ts, p.utcOffsetS))
    if (wet != null) return at(true, maxOf(wet.from, after))
    val last = slots.lastOrNull()?.takeIf { it.to > after } ?: return null
    val dryTo = likelyRain(p, now, after, last.to)?.from ?: last.to
    return if (dryTo > after) at(false, dryTo) else null
  }

  /** [nextRainAt] as the tile writes it; empty when the forecast does not say. */
  fun nextRain(p: PointNow, now: Long, after: Long): String = nextRainAt(p, now, after)?.sentence.orEmpty()

  /** A step of 5 minutes is announced as a rain on its way above this rate, mm/h: the API's own for its rain alerts, and the site's. */
  const val RAIN_SAID_FROM_MM_H = 0.7

  /**
   * A rain on its way, as the site says it (`rainHeadOf`, vigie-web `src/lib/widget/board.ts`): its first step ([at]), the
   * [minutes] to it to the nearest 5, and how far either way it is likely to start ([marginMin], measured on the 5-minute steps
   * of metropolitan France against its rain gauges and radar: null elsewhere). [light]: no step is strong enough to be
   * announced, a few drops are possible, at no time.
   */
  data class RainSaid(val at: Long, val minutes: Int, val marginMin: Int? = null, val light: Boolean = false) {
    fun from(now: Long): Long = if (fromNow(now)) now else at - (marginMin ?: 0) * 60L

    val to: Long
      get() = at + (marginMin ?: 0) * 60L

    /** It can start at any moment: under 5 minutes from now, a time would say more than is known. */
    fun fromNow(now: Long): Boolean = at - (marginMin ?: 0) * 60L < now + 300

    /** « probable d’ici 15 h 35 », « probable de 15 h 30 à 16 h 30 »; empty without a margin. */
    fun window(now: Long, offsetS: Int): String =
      when {
        marginMin == null -> ""
        fromNow(now) -> Lang.pick("probable d’ici ${hm(to, offsetS)}", "likely by ${hm(to, offsetS)}")
        else -> Lang.pick("probable de ${hm(from(now), offsetS)} à ${hm(to, offsetS)}", "likely ${hm(from(now), offsetS)}–${hm(to, offsetS)}")
      }
  }

  /** The rain on its way in the nowcast; null when it rains now, when none comes, or without a nowcast. */
  fun rainSaid(p: PointNow, now: Long): RainSaid? {
    val first = nowcastFirst(p, now)?.takeIf { it > 0 } ?: return null
    fun about(min: Int) = maxOf(5, (min / 5.0).roundToInt() * 5)
    val bars = nowcastBars(p, now)
    val fine = bars.firstOrNull()?.let { it.minutes == 5 && it.known } == true && p.rainSoon?.halfHour != true
    val at = bars.firstOrNull { it.known && it.r > 0 && it.at > now }?.at ?: (now + first * 60L)
    if (!fine) return RainSaid(at, about(first))
    val said = bars.firstOrNull { it.at > now && it.r > RAIN_SAID_FROM_MM_H } ?: return RainSaid(at, about(first), light = true)
    val min = ceil((said.at - now) / 60.0).toInt()
    return RainSaid(said.at, about(min), if (min <= 16) 15 else if (min <= 36) 20 else 30)
  }

  /**
   * The rain tile: its two lines, its bars (mm/h), and the hours written under them. [short] is the small widget's one
   * sentence for the same thing, when it says it shorter: a dry hour then a known next rain or end of the dry spell (« Pas de
   * pluie » and « avant demain vers 9 h »), as the site's small widget. [window]: when the rain is likely to start, as parts (0 to 1) of the width of the bars.
   * For the one card of the Détails, which says its end by every source: [how], a rain under way or announced within the hour without its amount (its window and
   * its strength; null for a few drops), [shower] the one its amount is of; [dry]: no rain in the hour, none from AROME-PI after it.
   */
  data class RainTile(val head: String, val sub: String, val bars: List<Bar>, val marks: List<String>, val short: Pair<String, String>? = null, val window: Pair<Float, Float>? = null, val how: String? = null, val shower: Shower? = null, val dry: Boolean = false)

  private val STALE = Regex("""\(stale""", RegexOption.IGNORE_CASE)

  /** A reading older than half an hour (a copy kept without network), or flagged stale by the API: its hour is not read. */
  fun nowcastStale(p: PointNow, now: Long): Boolean =
    (p.serverUtc > 0 && now - p.serverUtc > fr.auxfilsdesidees.vigie.ui.RainHour.MAX_AGE_S) || STALE.containsMatchIn(p.provider.orEmpty())

  /**
   * The tile, null without a nowcast. A reading older than half an hour (a copy kept without network) or flagged stale by the
   * API gives the rain it still knows of, with the time it was read ([KeptRain]). [clock]: the hour of
   * the rain (« Pluie vers 15 h 55 ») rather than the wait for it, which a picture left on the home screen makes false by the minute.
   */
  fun rainTile(p: PointNow, now: Long, clock: Boolean = false): RainTile? {
    val first = nowcastFirst(p, now) ?: return null
    if (nowcastStale(p, now)) return KeptRain.tile(p, now, clock)
    val hour = nowcastBars(p, now)
    var bars = hour
    val said = rainSaid(p, now)
    // The strength is that of the rain announced, not of the drops before it.
    val wet = hour.filter { it.r > 0 && (said?.marginMin == null || it.at >= said.at) }
    val snow = first >= 0 && kindAt(p, now, said?.at ?: now) in SNOWY
    var head =
      if (said?.light == true) (if (snow) Lang.pick("Quelques flocons", "A few flakes") else Lang.pick("Quelques gouttes", "A few drops")) +
        // A widget has no room for the hour: the short words of the site's small widget.
        (if (clock) Lang.pick(" possibles", " possible") else Lang.pick(" possibles dans l’heure", " possible within the hour"))
      else if (clock && said != null) (if (snow) Lang.pick("Neige", "Snow") else Lang.pick("Pluie", "Rain")) + Lang.pick(" vers ", " around ") + hm(said.at, p.utcOffsetS)
      else if (Lang.en) when {
        first < 0 -> if (p.rainSoon?.halfHour == true) "No rain in the next half hour" else "No rain in the next hour"
        first == 0 -> if (snow) "Snowing" else "Raining"
        else -> if (snow) "Snow in about ${said?.minutes ?: first}${NBSP}min" else "Rain in about ${said?.minutes ?: first}${NBSP}min"
      } else when {
        first < 0 -> if (p.rainSoon?.halfHour == true) "Pas de pluie dans la demi-heure" else "Pas de pluie dans l’heure"
        first == 0 -> if (snow) "Il neige" else "Il pleut"
        else -> if (snow) "Neige dans environ ${said?.minutes ?: first}${NBSP}min" else "Pluie dans environ ${said?.minutes ?: first}${NBSP}min"
      }
    // The amount of the rain under way where AROME-PI gives it; after a dry hour, AROME-PI's next rain within its six hours, its
    // quarter hours for bars (the card's tile since vigie-api #167 and #195).
    fun day(ts: Long): String = dayWord(ts, now, p.utcOffsetS, false).let { if (it.isEmpty()) "" else "$it " }
    fun Shower.said(): String = "${mmText(mm)} ${Lang.pick("jusqu’à", "until")} ${day(to)}${hm(to, p.utcOffsetS)}"
    val hourEnd = hour.lastOrNull()?.takeIf { hour[0].known }?.let { it.at + it.minutes * 60L } ?: (now + 3600)
    var short: Pair<String, String>? = null
    var strength: String? = null
    var shower: Shower? = null
    var dry = false
    val sub =
      if (said?.light == true) ""
      else if (wet.isNotEmpty()) {
        val a = intensity(wet[0].r)
        val b = intensity(wet.maxOf { it.r })
        val sh = nextShower(p, now, now)
        // Beside a window, the amount of a shower of AROME-PI that falls in it only; else, of one that rains with
        // the bars: never of another rain, hours later at times.
        val wetEnd = wet.last().let { if (it.known) it.at + it.minutes * 60L else hourEnd }
        val same = sh != null && (if (said?.marginMin == null) sh.from <= wetEnd && sh.to > wet[0].at else sh.from < said.to && sh.to > said.from(now))
        // It is that of the whole shower, hours of it at times: said until when, or beside the bars of the hour it read as theirs.
        // A widget has no room for that: it has the amount of a shower that ends with its bars, and no other.
        val until = sh?.takeIf { same && it.mm >= 0.05 }?.let { if (!clock) it.said() else if (it.to <= hourEnd) mmText(it.mm) else null }
        strength = if (a == b) a else Lang.pick("$a, puis $b", "$a, then $b")
        shower = sh?.takeIf { until != null }
        listOfNotNull(strength, until).joinToString(" · ")
      } else if (first == 0) {
        // Measured by the radar, not yet in the late steps: its rate, when it gives one.
        p.rainSoon?.let { intensity(it.radarRate) }.orEmpty().also { strength = it }
      } else {
        val sh = nextShower(p, now, hourEnd)
        if (sh != null) {
          head =
            if (Lang.en) (if (sh.kind in SNOWY) "Snow " else "Rain ") + "${day(sh.from)}at ${hm(sh.from, p.utcOffsetS)}"
            else (if (sh.kind in SNOWY) "Neige " else "Pluie ") + "${day(sh.from)}à ${hm(sh.from, p.utcOffsetS)}"
          // A bar lit for a quarter hour that rains only ([rainsAt], the one rule of the card since vigie-api #289), at least at
          // the first class; a quarter that ends within the radar's hour is dark, as the head skips it (the radar, newer, saw that
          // hour dry); one across its end keeps its rain, as in [nextShower].
          bars =
            sh.steps.map { x ->
              val r = if (x.timeUtc + sh.m > hourEnd && rainsAt(x)) maxOf(x.rainMm?.let { it * 3600 / sh.m } ?: 0.0, 0.1) else 0.0
              Bar(r, (sh.m / 60).toInt(), true, x.timeUtc)
            }
          if (sh.mm >= 0.05) sh.said().also { shower = sh } else ""
        } else {
          dry = true
          val next = nextRainAt(p, now, nowcastEnd(p) ?: (now + 3600))
          // The small widget says a dry hour and what comes after it in one sentence; not a dry half hour, said in full.
          if (next != null && first < 0 && p.rainSoon?.halfHour != true) short = Lang.pick("Pas de pluie", "No rain") to next.widgetEnd
          next?.sentence.orEmpty()
        }
      }
    val marks =
      if (bars.isNotEmpty() && bars[0].known) listOf(0, (bars.size - 1) / 2, bars.size - 1).distinct().map { hm(bars[it].at, p.utcOffsetS) }
      else emptyList()
    val window =
      said?.takeIf { it.marginMin != null && bars === hour }?.let { s ->
        val start = hour[0].at
        val span = (hourEnd - start).toFloat()
        ((s.from(now) - start) / span).coerceIn(0f, 1f) to ((s.to - start) / span).coerceIn(0f, 1f)
      }
    // The wait goes with its window, before the strength; the hour of a widget stands alone, there is no room for it.
    fun after(it: String) = listOf(said?.window(now, p.utcOffsetS).orEmpty(), it).filter { w -> w.isNotEmpty() }.joinToString(" · ")
    return RainTile(head, if (clock) sub else after(sub), bars, marks, short, window, strength?.let(::after), shower, dry)
  }

  // ----------------------------------------------------------------------------------------------------------- season

  /** The strongest line of the season: its glyph, its tone, its words, the others counted, a detail. */
  data class SeasonPill(val glyph: String, val tone: String, val text: String, val more: Int, val detail: String)

  private val TONE_RANK = mapOf("neutre" to 0, "vert" to 0, "jaune" to 1, "orange" to 2, "rouge" to 3)
  private val DROUGHT_RANK = mapOf("vigilance" to 1, "alerte" to 2, "alerte_renforcee" to 3, "crise" to 4)
  private val DROUGHT_TONE = mapOf("vigilance" to "jaune", "alerte" to "orange", "alerte_renforcee" to "orange", "crise" to "rouge")
  private val DROUGHT_WORD = mapOf("vigilance" to "vigilance", "alerte" to "alerte", "alerte_renforcee" to "alerte renforcée", "crise" to "crise")
  private val DROUGHT_WORD_EN = mapOf("vigilance" to "watch", "alerte" to "alert", "alerte_renforcee" to "reinforced alert", "crise" to "crisis")
  private val AVALANCHE_WORD = listOf("", "faible", "limité", "marqué", "fort", "très fort")
  private val AVALANCHE_WORD_EN = listOf("", "low", "moderate", "considerable", "high", "very high")

  /**
   * The word of an avalanche risk level, 1 to 5 (« limité »); empty out of the scale. In French unless [english]: the Plages and
   * Pistes tab, still in French, asks it so.
   */
  fun avalancheWord(level: Int, english: Boolean = false): String = (if (english) AVALANCHE_WORD_EN else AVALANCHE_WORD).getOrElse(level) { "" }

  /** The tone of an avalanche risk level: green to 1, yellow 2, orange 3, red from 4 (the season's line and the Pistes tab). */
  fun avalancheTone(level: Int): String = if (level <= 1) "vert" else if (level == 2) "jaune" else if (level == 3) "orange" else "rouge"
  private val POLLEN_SPECIES = listOf("alder", "birch", "grass", "mugwort", "olive", "ragweed")
  private val SPECIES = mapOf("alder" to "aulne", "birch" to "bouleau", "grass" to "graminées", "mugwort" to "armoise", "olive" to "olivier", "ragweed" to "ambroisie")
  private val SPECIES_EN = mapOf("alder" to "alder", "birch" to "birch", "grass" to "grass", "mugwort" to "mugwort", "olive" to "olive", "ragweed" to "ragweed")

  /**
   * Avalanches, drought and pollen when there is something to say (forest fires come from another answer the app does not
   * read yet), the strongest first; the card's `seasonItems` then `seasonPill` (on the home page the detail goes when
   * « +n » is there).
   */
  fun seasonPill(p: PointNow, now: Long): SeasonPill? {
    data class Item(val glyph: String, val tone: String, val text: String, val detail: String)
    val items = ArrayList<Item>()
    val av = p.season.avalanche
    val l = av?.maxDangerLevel
    if (av != null && av.status == "active" && l != null && l in 1..5 && (av.validUntilUtc == null || av.validUntilUtc > now)) {
      val text = if (Lang.en) "Avalanches · danger $l (${avalancheWord(l, true)})" else "Avalanches · risque $l (${avalancheWord(l)})"
      items += Item("montagne", avalancheTone(l), text, av.regionName.orEmpty())
    }
    val dr = p.season.drought
    val rank = DROUGHT_RANK[dr?.maxLevel] ?: 0
    if (dr != null && dr.status == "available" && rank >= DROUGHT_RANK.getValue("alerte")) {
      val word = Lang.pick(DROUGHT_WORD, DROUGHT_WORD_EN).getValue(dr.maxLevel!!)
      items +=
        Item("secheresse", DROUGHT_TONE.getValue(dr.maxLevel), "${Lang.pick("Sécheresse", "Drought")} · $word", if (dr.restrictionsInForce == true) Lang.pick("restrictions d’eau", "water restrictions") else "")
    }
    val pol = p.season.pollen
    if (pol != null) {
      val today = localDay(now, p.utcOffsetS)
      val days = pol.days.filter { (dayOf(it.date) ?: Long.MIN_VALUE) >= today }
      val peaks =
        POLLEN_SPECIES.mapNotNull { s ->
          val peak = maxOf(0.0, days.mapNotNull { it.peaks[s] }.maxOrNull() ?: 0.0, pol.now[s] ?: 0.0)
          if (peak >= 1) s to peak else null
        }.sortedByDescending { it.second }
      if (peaks.isNotEmpty()) {
        val (s, peak) = peaks[0]
        items += Item("fleur", "neutre", "${Lang.pick("Pollens", "Pollen")} · ${Lang.pick(SPECIES, SPECIES_EN).getValue(s)}", "${Lang.pick("jusqu’à", "up to")} ${fmt(peak, 1)}${NBSP}grains/m³")
      }
    }
    if (items.isEmpty()) return null
    val sorted = items.sortedByDescending { TONE_RANK[it.tone] ?: 0 }
    val top = sorted[0]
    val more = sorted.size - 1
    return SeasonPill(top.glyph, top.tone, top.text, more, if (more > 0) "" else top.detail)
  }

  // ------------------------------------------------------------------------------------------------------------ hours

  /** A column of the hours: its start, temperature, icon, sun, rain, its chance, wind and gust, where the wind comes from. */
  data class HourSlot(
    val ts: Long,
    val temp: Double,
    val kind: String?,
    val day: Boolean,
    val sun: Double?,
    val mm: Double?,
    val chance: Double?,
    val wind: Double?,
    val gust: Double?,
    val deg: Double?,
  )

  data class Hours(val step: Int, val slots: List<HourSlot>)

  /**
   * The next 24 hours by 1, 2 or 3 hours, as the width [w] allows (a column of at least 34 by hour, 28 by 2 hours): the
   * temperature at the start of the slot, its most significant weather (the highest code), the sum of its rain, its highest
   * chance of rain, its mean wind and its highest gust. Null under 4 columns.
   */
  fun hours(p: PointNow, now: Long, w: Float): Hours? {
    val hours = currentHours(p, now).filter { it.tempC != null }
    val step = if (w / 24 >= 34) 1 else if (w / 12 >= 28) 2 else 3
    val n = minOf(hours.size / step, 24 / step)
    if (n < 4) return null
    return Hours(step, slotsOf(p, now, hours, step, n))
  }

  /**
   * The weather code [h] is drawn by: under the rain the radar sees, the hour under way is read as on the page of its day
   * ([SeenRain.codeUnderRain]).
   */
  internal fun codeSeen(p: PointNow, now: Long, h: HourWeather): Int? =
    if (h.timeUtc <= now && now < h.timeUtc + 3600 && p.rainSoon?.measuredNow(now) == true) SeenRain.codeUnderRain(h.weatherCode, h.rainMm, p.weatherCode)
    else h.weatherCode

  /** The first [n] slots of [step] hours of [hours] (hours from the current one, with a temperature). */
  private fun slotsOf(p: PointNow, now: Long, hours: List<HourWeather>, step: Int, n: Int): List<HourSlot> =
      (0 until n).map { i ->
        val g = hours.subList(i * step, (i + 1) * step)
        val code = g.mapNotNull { codeSeen(p, now, it) }.maxOrNull()
        val day = isDayAt(p, g[0], step * 1800L)
        val mm = g.mapNotNull { it.rainMm }
        val chance = g.mapNotNull { it.rainProbabilityPct }
        val wind = g.mapNotNull { it.windKmh }
        val gust = g.mapNotNull { it.gustKmh }
        HourSlot(
          ts = g[0].timeUtc,
          temp = g[0].tempC!!,
          kind = atNight(wmoKind(code), day),
          day = day,
          sun = if (day) sunOfHours(g) ?: sunOfCode(code) else null,
          mm = if (mm.isEmpty()) null else mm.sum(),
          chance = chance.maxOrNull(),
          wind = if (wind.isEmpty()) null else wind.average(),
          gust = gust.maxOrNull(),
          deg = windFrom(g),
        )
      }

  // ------------------------------------------------------------------------------------------------------------- days

  /**
   * A column of the days: its name, icon, highest and lowest, rain and its chance, strongest wind, gust, direction, sun;
   * [sunshineH] its hours of sunshine when the answer gives them, [share] their share of its daylight.
   */
  data class DayColumn(
    val name: String,
    val nameShort: String,
    val kind: String?,
    val tmax: Double,
    val tmin: Double,
    val rainMm: Double?,
    val chance: Double?,
    val windMax: Double?,
    val gust: Double?,
    val deg: Double?,
    val sun: Double,
    val sunshineH: Double? = null,
    val share: Double? = null,
    /** The day under way at the place (« Auj. »); false for every day of an answer that has no today any more. */
    val today: Boolean = false,
    /** Its date at the place (`2026-11-28`), to find what the column does not draw (the UV, the snow of the Plages and Pistes tab). */
    val date: String = "",
    /** Its fresh snow in cm (`snowfall_cm`), for the tiles of the classic style. */
    val snowCm: Double? = null,
    /** Its wettest hour in mm ([dayRainPeaks], [dayRate]), whose class colours its rain; null when nothing of its rain is known. */
    val rainPeak: Double? = null,
    /** Its icon is not sure ([Unsure]); null when it is, or when nothing is said of it. */
    val unsure: Unsure? = null,
  )

  /** The hours of daylight of a local [day] (days since 1970 at the place), counted by 10 minutes; null without the place. */
  fun daylightHours(p: PointNow, day: Long): Double? {
    val lat = p.lat ?: return null
    val lon = p.lon ?: return null
    val start = day * 86_400 - p.utcOffsetS
    var n = 0
    for (k in 0 until 144) if (sunUp(lat, lon, start + k * 600L + 300)) n++
    return n / 6.0
  }

  /** The hours of sunshine of a day as the card says them: « 7 h », « 30 min » (« 0,5 h » in a narrow column, « 0.5 h » in English), « 0 h ». */
  fun sunHoursText(h: Double, tight: Boolean): String =
    when {
      h == 0.0 || h >= 0.95 -> "${fmt(h)} h"
      tight -> "${fmt(maxOf(0.1, h), 1)} h"
      else -> "${maxOf(10, (h * 6).roundToInt() * 10)} min"
    }

  /** The tone of a day's line of sunshine: 2 the sun's colour (45 % of its daylight and more), 1 half-way (20 %), 0 grey. */
  fun sunTone(d: DayColumn): Int {
    val k = d.share ?: ((d.sunshineH ?: 0.0) / 9)
    return if (k >= 0.45) 2 else if (k >= 0.2) 1 else 0
  }

  /**
   * The days from today ([max] at most, none under 2). « Auj. » only names today: where the answer has no today any more (the
   * days of AROME Outre-mer start the next day in the afternoon at the place, seen in Martinique on 28/11/2026), the first day
   * is named by its date. The gust and the direction come from the hours when they cover the day (today: the hours still to
   * come), else from the day itself (`gust_max`, `wind_deg`); a gust no stronger than the wind of the day is left out (not
   * « 33/24 »). Where the
   * answer gives a day's hours of sunshine, their share of its daylight tints its column; else the cloud cover of its hours,
   * then its weather code (the card's `daysBlock`).
   */
  fun days(p: PointNow, now: Long, max: Int): List<DayColumn> {
    val off = p.utcOffsetS
    val today = localDay(now, off)
    val nowHour = now - Math.floorMod(now, 3600L)
    val list = p.days.filter { d -> (dayOf(d.date) ?: Long.MIN_VALUE) >= today && d.tmaxC != null && d.tminC != null }.take(max)
    if (list.size < 2) return emptyList()
    val peaks = dayRainPeaks(p, now)
    return list.mapIndexed { i, d ->
      val day = dayOf(d.date)!!
      val hrs = p.hours.filter { localDay(it.timeUtc, off) == day && it.timeUtc >= nowHour }
      val start = day * 86_400 - off
      val need = ((start + 86_400 - maxOf(start, nowHour)) / 3600.0).roundToInt()
      val whole = need > 0 && hrs.size >= need - 1 // an hour of slack for the change of time
      val gusts = hrs.mapNotNull { it.gustKmh }
      // Where the hours do not cover the day (from the fourth day on), the day's own strongest gust and direction (`gust_max`,
      // `wind_deg` of the answer, vigie-api #277): the same rule, no gust that is not above the wind.
      val gust = if (whole) gusts.maxOrNull() else d.gustMax
      val light = d.sunshineH?.let { daylightHours(p, day) }
      val share = if (light != null && light > 0) (d.sunshineH!! / light).coerceIn(0.0, 1.0) else null
      DayColumn(
        today = day == today,
        name = if (day == today) todayShort() else "${dayName(day)} ${dayOfMonth(day)}",
        nameShort = if (day == today) todayShort() else dayName(day),
        kind = wmoKind(d.code),
        tmax = d.highC!!,
        tmin = d.lowC!!,
        rainMm = d.rainMm,
        chance = d.rainProbabilityPct,
        windMax = d.windMaxKmh,
        gust = gust?.takeUnless { d.windMaxKmh != null && it <= d.windMaxKmh },
        deg = if (whole) windFrom(hrs) else d.windDeg,
        sun = share ?: sunOfHours(hrs.filter { it.isDay == true }) ?: sunOfCode(d.code),
        sunshineH = d.sunshineH,
        share = share,
        date = d.date,
        snowCm = d.snowfallCm,
        rainPeak = dayRate(d.rainMm, peaks[day]),
        unsure = d.iconUnsure,
      )
    }
  }

  /** The rate, mm/h, whose colour draws the drops of the line of a heavy night, as on the site. */
  const val HEAVY_NIGHT_RATE = 3.0

  private val DAY_WORDS = listOf("jeudi", "vendredi", "samedi", "dimanche", "lundi", "mardi", "mercredi") // as [DAY_NAMES]
  private val DAY_WORDS_EN = listOf("Thursday", "Friday", "Saturday", "Sunday", "Monday", "Tuesday", "Wednesday")

  /**
   * The line under the days that tells the heavy rains of their nights, among the [shown] first days from today, as the site does:
   * « Nuit pluvieuse de mardi à mercredi, environ 11 mm », the nights one after the other when there are several; null
   * without one. The two days are always named, never « cette nuit », which reads as the night just gone in the morning.
   */
  fun heavyNightLine(p: PointNow, now: Long, shown: Int = Int.MAX_VALUE): String? {
    val today = localDay(now, p.utcOffsetS)
    val nights =
      p.days.mapNotNull { d ->
        val day = dayOf(d.date)?.takeIf { it >= today && it - today < shown } ?: return@mapNotNull null
        val mm = d.heavyNightMm ?: return@mapNotNull null
        fun word(n: Long) = Lang.pick(DAY_WORDS, DAY_WORDS_EN)[Math.floorMod(n, 7L).toInt()]
        Lang.pick("de ${word(day)} à ${word(day + 1)}", "${word(day)} to ${word(day + 1)}") to "${fmt(mm)}${NBSP}mm"
      }
    if (nights.isEmpty()) return null
    nights.singleOrNull()?.let { (night, mm) ->
      return Lang.pick("Nuit pluvieuse $night, environ $mm", "Rainy night from $night, about $mm")
    }
    val each = nights.map { (night, mm) -> Lang.pick("$night (environ $mm)", "$night (about $mm)") }
    val list = each.dropLast(1).joinToString(", ") + Lang.pick(" et ", " and ") + each.last()
    return Lang.pick("Nuits pluvieuses $list", "Rainy nights: $list")
  }

  /** « 24 h · heure par heure », « 72 h · par 2 h » (« hour by hour », « every 2 h »): the title of the hours, [space] before « h ». */
  fun hoursTitle(n: Int, step: Int = 1, space: Char = NBSP): String =
    if (Lang.en) (if (step == 1) "$n${space}h · hour by hour" else "$n${space}h · every $step${space}h")
    else if (step == 1) "$n${space}h · heure par heure" else "$n${space}h · par $step${space}h"

  /** « 7 jours », « 7 jours · max et min » (« 7 days · high and low »): the title of the days, [space] after the number. */
  fun daysTitle(n: Int, maxMin: Boolean, space: Char = NBSP): String =
    if (Lang.en) (if (maxMin) "$n${space}days · high and low" else "$n${space}days")
    else if (maxMin) "$n${space}jours · max et min" else "$n${space}jours"

  /** « Auj. », « Today »: the name of the day under way in a column. */
  fun todayShort(): String = Lang.pick("Auj.", "Today")

  /** The height of a rain bar of the hours (mm over a slot of [step] hours), as the card: 0 when dry, 4 to 22 px. */
  fun hourBar(mm: Double, step: Int): Float {
    val top = 2.5 * step
    return if (mm <= 0) 0f else maxOf(4.0, sqrt(minOf(mm, top) / top) * 22).toFloat()
  }

  /** The height of a rain bar of the days: 2 px when dry, 4 to 24 px. */
  fun dayBar(mm: Double?): Float = if (mm != null && mm > 0) maxOf(4.0, sqrt(minOf(mm, 30.0) / 30) * 24).toFloat() else 2f

  /** The height of a bar of the rain tile (a rate in mm/h): 3 px when dry, 5 to 30 px. */
  fun tileBar(r: Double): Float = if (r > 0) (5 + sqrt(minOf(r, 4.0) / 4) * 25).toFloat() else 3f

  /** The lowest and highest of the days' scale: a degree of room under and over. */
  fun dayScale(days: List<DayColumn>): Pair<Double, Double> =
    (floor(days.minOf { it.tmin }) - 1) to (ceil(days.maxOf { it.tmax }) + 1)

  /**
   * The same where the [curve] crosses the first columns: for a column it goes through, the lowest and highest of its HOURS
   * (the column is the one at [first] + its rank in [days]), for the others the day's lowest and highest.
   */
  internal fun dayScale(days: List<DayColumn>, curve: DayCurve.Series?, first: Int = 0): Pair<Double, Double> {
    if (curve == null) return dayScale(days)
    val lows = days.mapIndexed { i, d -> curve.extremes(first + i)?.lo ?: d.tmin }
    val highs = days.mapIndexed { i, d -> curve.extremes(first + i)?.hi ?: d.tmax }
    return (floor(lows.min()) - 1) to (ceil(highs.max()) + 1)
  }

  // ============================================================================================ the home page since 01/12
  // The card's home page of 2026-12-01 (vigie-api #237, #244, #246, #247): the clock and the date, now with four gauges, the
  // band of the sky, the rain tile with AROME-PI's six hours or the storm tile, and the strips of the hours (72 h) and of the
  // days (14) that scroll, their rain in small columns in the colours of the radar, the clouds by level and the light.

  private fun pad2(v: Long) = v.toString().padStart(2, '0')

  /** The civil date of a day (days since 1970): year, month 1 to 12, day of the month. */
  fun civil(day: Long): Triple<Long, Int, Int> {
    val z = day + 719_468
    val era = Math.floorDiv(z, 146_097L)
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
    val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
    return Triple(yoe + era * 400 + if (m <= 2) 1 else 0, m, d)
  }

  /** The date `2026-12-01` of a day (days since 1970). */
  fun isoDay(day: Long): String = civil(day).let { (y, m, d) -> "$y-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}" }

  // ------------------------------------------------------------------------------------------------------- the clock

  private val WEEKDAYS = listOf("Jeudi", "Vendredi", "Samedi", "Dimanche", "Lundi", "Mardi", "Mercredi")
  private val WEEKDAYS_EN = listOf("Thursday", "Friday", "Saturday", "Sunday", "Monday", "Tuesday", "Wednesday")
  private val MONTHS = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
  private val MONTHS_EN =
    listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

  /**
   * The head of the home page (the card's `clockTop`): « 15:06 », « Mardi », and the day of the month (1 is « 1er ») with its
   * month; « Tuesday », « December 1 » in English.
   */
  data class Clock(val time: String, val weekday: String, val day: Int, val month: String)

  /** The date under the clock (the card's `clockTop`): [raised] drawn smaller and higher, « 1 » « er » « décembre ». */
  data class ClockDate(val day: String, val raised: String, val rest: String)

  /** « 19 décembre », « 1er décembre »; « December 19 ». */
  fun clockDate(c: Clock): ClockDate =
    if (Lang.en) ClockDate("${c.month}$NBSP${c.day}", "", "") else ClockDate(c.day.toString(), if (c.day == 1) "er" else "", "$NBSP${c.month}")

  /** « Jeudi 31 décembre », « Vendredi 1er janvier »; « Thursday, December 31 »: the day of [now] at the place, in the head of its pages. */
  fun today(now: Long, offsetS: Int): String =
    clock(now, offsetS).let { c -> clockDate(c).let { c.weekday + (if (Lang.en) ", " else " ") + it.day + it.raised + it.rest } }

  /** « ressenti 10° », « feels like 10° ». */
  fun feelsLike(t: Double): String = "${Lang.pick("ressenti", "feels like")} ${Units.deg(t)}"

  fun clock(now: Long, offsetS: Int): Clock {
    val local = now + offsetS
    val day = Math.floorDiv(local, 86_400L)
    val s = Math.floorMod(local, 86_400L)
    val (_, m, d) = civil(day)
    return Clock("${pad2(s / 3600)}:${pad2(s % 3600 / 60)}", Lang.pick(WEEKDAYS, WEEKDAYS_EN)[Math.floorMod(day, 7L).toInt()], d, Lang.pick(MONTHS, MONTHS_EN)[m - 1])
  }

  // ------------------------------------------------------------------------------------------------------ the gauges

  // The bands of colour of the gauges, validated by the author (2026-12-01); the UV's are the WHO's, the air's the site's.
  val BARO_FROM = doubleArrayOf(990.0, 1005.0, 1020.0, 1035.0)
  val BARO_TONE = listOf("rouge", "pluie", "t2", "jaune", "orange")
  private val BARO_WORD = listOf("tempête", "pluie", "variable", "beau temps", "très sec")
  private val BARO_WORD_EN = listOf("stormy", "rain", "change", "fair", "very dry")
  private val HUM_FROM = doubleArrayOf(30.0, 60.0, 80.0)
  private val HUM_TONE = listOf("orange", "vert", "vent", "pluie")
  private val HUM_WORD = listOf("sec", "confort", "humide", "très humide")
  private val HUM_WORD_EN = listOf("dry", "comfortable", "humid", "very humid")
  private val UV_FROM = doubleArrayOf(3.0, 6.0, 8.0, 11.0)
  private val UV_TONE = listOf("vert", "jaune", "orange", "rouge", "violet")
  private val UV_WORD = listOf("faible", "modéré", "élevé", "très élevé", "extrême")
  private val UV_WORD_EN = listOf("low", "moderate", "high", "very high", "extreme")
  private val DIRS = listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
  private val DIRS_EN = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

  /** How many of the bounds [from] a value reaches: the index of its band. */
  fun notch(from: DoubleArray, v: Double): Int = from.count { v >= it }

  /** The tone of a wind speed: its step on the one scale of the wind ([WindScale]), grey under the first. */
  fun windTone(kmh: Double): String = WindScale.tone(kmh) ?: "t2"

  /** The UV index's band (0 to 4), its tone and its word. */
  fun uvBand(uv: Double): Int = notch(UV_FROM, uv)

  fun uvTone(uv: Double): String = UV_TONE[uvBand(uv)]

  fun uvWord(uv: Double): String = Lang.pick(UV_WORD, UV_WORD_EN)[uvBand(uv)]

  /** Where the wind comes from in eight sectors, as the card says it (« SO », « SW » in English). */
  fun sector(deg: Double): String = Lang.pick(DIRS, DIRS_EN)[(((deg % 360 + 360) % 360) / 45).roundToInt() % 8]

  enum class GaugeKind { Wind, Pressure, Humidity, Air }

  /**
   * A gauge of now: its value in its tone ([unit] smaller after it), the word under it. [level]: the speed, the pressure, the
   * humidity or the band of the air (0 to 5); [deg] where the wind comes from.
   */
  data class Gauge(val kind: GaugeKind, val value: String, val unit: String, val sub: String, val tone: String, val level: Double, val deg: Double? = null)

  /** « raf. », « gusts »: the gust before its speed, in the gauges and the columns of the wind. */
  fun gustsAbbr(): String = Lang.pick("raf.", "gusts")

  /** The gauges of now, those the answer gives (the card's `gauges`): the wind, the pressure and its trend, the humidity, the air. */
  fun gauges(p: PointNow, now: Long): List<Gauge> {
    val out = ArrayList<Gauge>()
    p.windKmh?.let { v ->
      // A much stronger gust to come takes the place of the one of now; the dial beside it still shows where the wind comes from.
      val sub = gustAhead(p, now) ?: listOfNotNull(p.windDeg?.let(::sector), p.gustKmh?.let { "${gustsAbbr()} ${Units.windFigure(it)}" }).joinToString(" · ")
      out += Gauge(GaugeKind.Wind, Units.windFigure(v), " ${Units.windUnit()}", sub, windTone(v), v, p.windDeg)
    }
    p.pressureHpa?.let { v ->
      val n = notch(BARO_FROM, v)
      val tr = pressureTrend(p, now)
      out += Gauge(GaugeKind.Pressure, if (tr.isEmpty()) fmt(v) else "${fmt(v)}$NBSP$tr", "", Lang.pick(BARO_WORD, BARO_WORD_EN)[n], BARO_TONE[n], v)
    }
    p.humidityPct?.let { v ->
      val n = notch(HUM_FROM, v)
      out += Gauge(GaugeKind.Humidity, "${fmt(v)}$NBSP%", "", Lang.pick(HUM_WORD, HUM_WORD_EN)[n], HUM_TONE[n], v)
    }
    p.aqiEu?.let { v ->
      val i = AQI_FROM.count { v >= it }
      out += Gauge(GaugeKind.Air, Lang.pick(AQI_WORD, AQI_WORD_EN)[i].replaceFirstChar { it.uppercase() }, "", "air", AQI_TONE[i], i.toDouble())
    }
    return out
  }

  // --------------------------------------------------------------------------------------------------- the sky band

  /** The height of the sun in degrees at a place and a time (the card's `sunElevation`). */
  fun sunElevation(lat: Double, lon: Double, ts: Long): Double = sunElevation(lat, lon, ts.toDouble())

  /** The same at a time with a fraction of a second, as the card's halving of the minutes of sunrise and sunset. */
  fun sunElevation(lat: Double, lon: Double, ts: Double): Double {
    val d = ts / 86_400.0 - 10_957.5
    val g = rad(357.529 + 0.98560028 * d)
    val q = 280.459 + 0.98564736 * d
    val l = rad(q + 1.915 * sin(g) + 0.02 * sin(2 * g))
    val e = rad(23.439 - 0.00000036 * d)
    val ra = atan2(cos(e) * sin(l), cos(l))
    val dec = asin(sin(e) * sin(l))
    val gmst = (18.697374558 + 24.06570982441908 * d) % 24
    val ha = rad(gmst * 15 + lon) - ra
    return asin(sin(rad(lat)) * sin(dec) + cos(rad(lat)) * cos(dec) * cos(ha)) / rad(1.0)
  }

  /** The local day of the place: its start, sunrise and sunset to 20 s (none in a polar day or night), the highest the sun goes, its length. */
  data class SunDay(val start: Long, val rise: Long?, val set: Long?, val top: Double, val len: Long?)

  /** The card's `sunDay`: the local day of [now] at the place, [back] days before; null without the place. */
  fun sunDay(p: PointNow, now: Long, back: Int = 0): SunDay? {
    val lat = p.lat ?: return null
    val lon = p.lon ?: return null
    return sunDay(lat, lon, now - back * 86_400L, p.utcOffsetS)
  }

  /** The local day of [ts] at a place, [offsetS] seconds from UTC. */
  fun sunDay(lat: Double, lon: Double, ts: Long, offsetS: Int): SunDay {
    val start = localDay(ts, offsetS) * 86_400 - offsetS
    fun up(ts: Double) = sunElevation(lat, lon, ts) > -0.833
    var rise: Long? = null
    var set: Long? = null
    var prev = sunElevation(lat, lon, start) > -0.833
    var top = -90.0
    var ts = start + 300
    while (ts <= start + 86_400) {
      val e = sunElevation(lat, lon, ts)
      val u = e > -0.833
      top = maxOf(top, e)
      if (u != prev) {
        var a = (ts - 300).toDouble()
        var b = ts.toDouble()
        while (b - a > 20) {
          val m = (a + b) / 2
          if (up(m) == prev) a = m else b = m
        }
        if (u && rise == null) rise = Math.round(b)
        if (!u && set == null) set = Math.round(b)
      }
      prev = u
      ts += 300
    }
    val len = if (rise != null && set != null && set > rise) set - rise else null
    return SunDay(start, rise, set, top, len)
  }

  /** « 8 h 32 »: the length of a day; « 8h 32m » in English (the card's). */
  fun dayLength(s: Long): String {
    val m = (s / 60.0).roundToLong()
    return if (Lang.en) "${m / 60}h$NBSP${pad2(m % 60)}m" else "${m / 60}${NBSP}h$NBSP${pad2(m % 60)}"
  }

  /** What follows the length of the day: « de jour », « of daylight ». */
  fun ofDaylight(): String = Lang.pick("de jour", "of daylight")

  /** An hour under the band of the sun: « 6 h », « 06:00 ». */
  fun sunTick(hour: Int): String = if (Lang.en) "${pad2(hour.toLong())}:00" else "$hour\u202Fh"

  /** The two ends of the legend of the glow: « nuit », « soleil »; « night », « sun ». */
  fun glowEnds(): Pair<String, String> = Lang.pick("nuit" to "soleil", "night" to "sun")

  /** What the day gained on yesterday, in whole minutes (« +3 min », « −2 min »), empty when nothing or not known. */
  fun dayGain(today: SunDay, yesterday: SunDay?): String {
    val a = today.len ?: return ""
    val b = yesterday?.len ?: return ""
    val g = ((a - b) / 60.0).roundToLong()
    return if (g == 0L) "" else "${if (g > 0) "+" else "−"}${kotlin.math.abs(g)}${NBSP}min"
  }

  /** The moon at a time (Meeus, ch. 48, its short series: about 1 % of the disc): the part lit, whether it grows, the cosine of its phase angle. */
  data class Moon(val lit: Double, val waxing: Boolean, val cos: Double)

  fun moonPhase(ts: Long): Moon {
    val t = (ts / 86_400.0 + 2_440_587.5 - 2_451_545) / 36_525
    val d = 297.8501921 + 445_267.1114034 * t
    val m = 357.5291092 + 35_999.0502909 * t
    val mp = 134.9633964 + 477_198.8675055 * t
    fun s(deg: Double) = sin(rad(deg))
    val i = 180 - d - 6.289 * s(mp) + 2.1 * s(m) - 1.274 * s(2 * d - mp) - 0.658 * s(2 * d) - 0.214 * s(2 * mp) - 0.11 * s(d)
    return Moon((1 + cos(rad(i))) / 2, ((d % 360) + 360) % 360 < 180, cos(rad(i)))
  }

  /** « lune 75 % » and « décroissante »; « moon 75 % » and « waning » in English. */
  fun moonWords(m: Moon): Pair<String, String> =
    if (Lang.en) "moon ${fmt(m.lit * 100)}$NBSP%" to if (m.waxing) "waxing" else "waning"
    else "lune ${fmt(m.lit * 100)}$NBSP%" to if (m.waxing) "croissante" else "décroissante"

  // ------------------------------------------------------------------------------------------------- rain and storms

  /** The bounds of the classes of the radar of the site, in mm/h (`RAIN_LEGEND` of the API, the card's `RAIN_SCALE`). */
  val RAIN_SCALE = doubleArrayOf(0.1, 0.5, 1.0, 2.0, 4.0, 8.0, 16.0, 32.0)

  /** The class of the radar of a rate (0 to 7), −1 under 0.1 mm/h. */
  fun radarClass(r: Double): Int = RAIN_SCALE.count { r >= it } - 1

  /** The height of a small column of rain of [r] mm/h in a zone [full] high: logarithmic from 0.05 to 32 mm/h, 3 at least, 0 under 0.1. */
  fun rainHeight(r: Double, full: Float): Float =
    if (r >= 0.1) maxOf(3f, ((ln(r / 0.05) / ln(32 / 0.05)).coerceIn(0.0, 1.0) * full).toFloat()) else 0f

  /**
   * A step of the rain at the finest the answer gives, for the columns of the hours: [start] where its column starts (a quarter
   * hour under way: its start), [from] and [to] what it covers, [r] its rate in mm/h (0 dry).
   */
  data class RainStep(val start: Long, val from: Long, val to: Long, val r: Double)

  /** The card's `rainSteps`: the nowcast (5 minutes) by quarter hour, then AROME-PI's quarter hours, then the hours. */
  fun rainSteps(p: PointNow, now: Long): List<RainStep> {
    val out = ArrayList<RainStep>()
    var acc = -1.0 // the rain of the quarter hour being gathered, −1 when the last step is not one
    for (s in rainSlots(p, now)) {
      val r = s.r ?: if (s.wet) 0.1 else 0.0
      if (s.to - s.from >= 900) {
        out += RainStep(s.from, s.from, s.to, r)
        acc = -1.0
        continue
      }
      val q = s.from - Math.floorMod(s.from, 900L)
      val last = out.lastOrNull()
      if (last != null && acc >= 0 && last.start == q) {
        acc += r * (s.to - s.from)
        out[out.size - 1] = last.copy(to = s.to, r = acc / (s.to - last.from))
      } else {
        acc = r * (s.to - s.from)
        out += RainStep(q, s.from, s.to, r)
      }
    }
    return out
  }

  /** The first rain of AROME-PI's quarter hours going on after [after], its amount and its steps; [m] the length of a step in seconds. */
  data class Shower(val from: Long, val to: Long, val mm: Double, val kind: String, val steps: List<fr.auxfilsdesidees.vigie.data.ShortStep>, val m: Long)

  /** The card's `nextShower`: null when the answer gives no amounts (an API from before them) or AROME-PI sees no rain in its six hours. */
  fun nextShower(p: PointNow, now: Long, after: Long): Shower? {
    val st = p.shortTerm ?: return null
    val m = st.intervalMinutes * 60L
    val steps = st.steps.filter { it.timeUtc + m > now }
    if (steps.none { it.rainMm != null }) return null
    fun wet(x: fr.auxfilsdesidees.vigie.data.ShortStep) = rainsAt(x)
    val i0 = steps.indexOfFirst { it.timeUtc + m > after && wet(it) }
    if (i0 < 0) return null
    var i1 = i0
    var mm = 0.0
    while (i1 < steps.size && wet(steps[i1])) {
      mm += steps[i1].rainMm ?: 0.0
      i1++
    }
    val kind = steps[i0].precipitation?.takeIf { it != "none" } ?: "rain"
    return Shower(maxOf(steps[i0].timeUtc, now), steps[i1 - 1].timeUtc + m, mm, kind, steps, m)
  }

  /** « 1,2 mm », « 12 mm ». */
  fun mmText(v: Double): String = "${fmt(v, if (v < 10) 1 else 0)}${NBSP}mm"

  private val STORM_RANK = mapOf("possible" to 1, "likely" to 2, "strong" to 3)

  fun stormRank(h: fr.auxfilsdesidees.vigie.data.StormHour): Int = STORM_RANK[h.level] ?: 0

  /** The hours of lightning of AROME not past (France, ADR 0055 of the API). */
  fun stormHours(p: PointNow, now: Long): List<fr.auxfilsdesidees.vigie.data.StormHour> = p.storms.orEmpty().filter { it.toUtc > now }

  /** The highest level of the hours of lightning that overlap [from, to). */
  fun stormRankIn(list: List<fr.auxfilsdesidees.vigie.data.StormHour>, from: Long, to: Long): Int =
    list.fold(0) { r, h -> if (h.toUtc > from && h.toUtc - 3600 < to) maxOf(r, stormRank(h)) else r }

  /**
   * The storm, one rule for the three styles, their hours and their days (the card's `stormByHour`, 2026-12-20): over the hours
   * AROME covers (`storms`, France, ADR 0055 of the API), its level (1 possible, 2 likely, 3 strong); past them, or where the
   * answer has no `storms` (outside France), the hour's weather code, 95 to 99, as likely. Never a bolt the sources do not give.
   * The level of each hour not past that has one, by the start of the hour, in order; work it out once for a strip.
   */
  fun stormByHour(p: PointNow, now: Long): java.util.SortedMap<Long, Int> {
    val out = java.util.TreeMap<Long, Int>()
    val arome = HashSet<Long>()
    for (h in p.storms.orEmpty()) {
      arome += h.toUtc - 3600
      if (h.toUtc > now && stormRank(h) > 0) out[h.toUtc - 3600] = stormRank(h)
    }
    val from = now - Math.floorMod(now, 3600L)
    for ((t, k) in hourCodes(p, now)) {
      val h = t - Math.floorMod(t, 3600L)
      val code = k.code ?: continue
      if (h >= from && h !in arome && code in 95..99) out[h] = maxOf(out[h] ?: 0, 2)
    }
    return out
  }

  /** The highest level of [byHour] ([stormByHour]) over [from, to); 0 none (the card's `stormLevel`). */
  fun stormLevel(byHour: Map<Long, Int>, from: Long, to: Long): Int =
    byHour.entries.fold(0) { r, (t, v) -> if (t + 3600 > from && t < to) maxOf(r, v) else r }

  /** The highest level of [byHour] in the day [day] at the place ([localDay] with [offsetS]); 0 none (the card's `stormOfDay`). */
  fun stormOfDay(byHour: Map<Long, Int>, day: Long, offsetS: Int): Int =
    byHour.entries.fold(0) { r, (t, v) -> if (localDay(t, offsetS) == day) maxOf(r, v) else r }

  /** Where the one bolt of a span goes: [at] the middle of its strongest hour (never before the span), [level] that hour's. */
  data class StormPeak(val at: Long, val level: Int)

  /** The strongest hour of [byHour] over [a, b), the first of equal ones; null none (the card's `stormPeakIn`). */
  fun stormPeakIn(byHour: Map<Long, Int>, a: Long, b: Long): StormPeak? {
    var best: StormPeak? = null
    for ((t, v) in byHour) if (t + 3600 > a && t < b && (best == null || v > best.level)) best = StormPeak(maxOf(t, a) + 1800, v)
    return best
  }

  /** The storm tile: its two lines, its level (2 « probable », 3 strong: orange) and when its first hour starts. */
  data class StormTile(val head: String, val sub: String, val rank: Int, val from: Long = 0L)

  /**
   * The card's `stormTile`: in place of the rain tile when a storm is forecast now, or within 24 hours when no rain comes within
   * the hour; null otherwise. A model forecast, never a warning: « possible », « probable ».
   */
  fun stormTile(p: PointNow, now: Long): StormTile? =
    stormSaid(p, now)?.takeIf { s -> s.from <= now || (nowcastFirst(p, now) ?: -1) < 0 }

  /** The storm forecast within 24 hours, as its tile says it, whatever rains before it; null without one. */
  fun stormSaid(p: PointNow, now: Long): StormTile? {
    val on = stormHours(p, now).filter { it.toUtc - 3600 < now + 24 * 3600 && stormRank(it) > 0 }
    if (on.isEmpty()) return null
    val from = on[0].toUtc - 3600
    val to = on.last().toUtc
    var peak = on[0]
    for (h in on) if (h.lightningPer100km2 > peak.lightningPer100km2) peak = h
    val rank = on.maxOf { stormRank(it) }
    val off = p.utcOffsetS
    val head = stormHead(p, now, rank, from, to)
    val v = peak.lightningPer100km2
    val vt = if (v >= 1) fmt(v.roundToLong().toDouble()) else fmt(v, 1)
    // « 0,5 éclair », « 1 éclair », « 2 éclairs »: the singular under 2 in French; « 1 strike », « 0.5 strikes » in English.
    val bolts = if (Lang.en) (if (vt == "1") "strike" else "strikes") else if (v < 1 || v.roundToLong() < 2) "éclair" else "éclairs"
    val pk = peak.toUtc - 3600
    val sub =
      if (Lang.en) (if (pk <= now) "Strongest now · $vt $bolts / 100${NBSP}km²" else "Strongest about ${hm(pk, off)} · $vt $bolts / 100${NBSP}km²")
      else if (pk <= now) "Le plus fort maintenant · $vt $bolts / 100${NBSP}km²" else "Le plus fort vers ${hm(pk, off)} · $vt $bolts / 100${NBSP}km²"
    return StormTile(head, sub, rank, from)
  }

  /** « Orage probable jusqu’à 22 h », « Orage possible demain de 16 h à 18 h »: a storm of [rank] over [from, to). An end the day after has its day, but in the night. */
  fun stormHead(p: PointNow, now: Long, rank: Int, from: Long, to: Long): String {
    val w = if (Lang.en) (if (rank >= 2) "Storm likely" else "Storm possible") else if (rank >= 2) "Orage probable" else "Orage possible"
    fun day(ts: Long) = dayWord(ts, now, p.utcOffsetS, false).let { if (it.isEmpty()) "" else "$it " }
    val off = p.utcOffsetS
    val sameNight = localDay(to, off) == localDay(from, off) || (to - from < 24 * 3600 && Math.floorMod(to + off, 86_400L) < 6 * 3600)
    val end = (if (sameNight) "" else day(to)) + hm(to, off)
    return if (Lang.en) (if (from <= now) "$w until ${day(to)}${hm(to, off)}" else "$w ${day(from)}from ${hm(from, off)} to $end")
    else if (from <= now) "$w jusqu’à ${day(to)}${hm(to, off)}" else "$w ${day(from)}de ${hm(from, off)} à $end"
  }

  /** The rain said under a storm: the two lines of the rain tile whose place it takes, in one. Null without a nowcast. */
  fun stormRain(p: PointNow, now: Long): String? = rainTile(p, now)?.let { t -> listOf(t.head, t.sub).filter { it.isNotEmpty() }.joinToString(" · ") }

  // ------------------------------------------------------------------------------------------------- the hours strip

  /** The hours from now as far as the answer gives them (72 hours), [shown] slots of them in view (24 hours), the others scrolled to. */
  data class HourStrip(val step: Int, val slots: List<HourSlot>, val shown: Int)

  /** The card's `hourSlots`: by 1, 2 or 3 hours as the width [w] allows, as [hours]; null under 4 slots. */
  fun hourStrip(p: PointNow, now: Long, w: Float): HourStrip? {
    val hours = currentHours(p, now).filter { it.tempC != null }
    val step = if (w / 24 >= 34) 1 else if (w / 12 >= 28) 2 else 3
    val n = hours.size / step
    if (n < 4) return null
    return HourStrip(step, slotsOf(p, now, hours, step, n), minOf(n, 24 / step))
  }

  /** The narrowest column of an hour of the Accueil, and of a day (the card's `HOUR_COL_PX` and `DAY_COL_PX` since 2026-12-12). */
  const val HOUR_COL = 52f
  const val DAY_COL = 72f

  /**
   * The hours of the Accueil since 2026-12-12 (the card's `hourSlots`, « a little clearer, like Meridien »): an hour a column,
   * as far as the answer gives them (72 hours), 5 to 18 of them in view as the width [w] allows (6 on a phone), the others
   * scrolled to; null under 4 hours. The widgets keep [hourStrip].
   */
  fun homeHours(p: PointNow, now: Long, w: Float): HourStrip? {
    val hours = currentHours(p, now).filter { it.tempC != null }
    if (hours.size < 4) return null
    return HourStrip(1, slotsOf(p, now, hours, 1, hours.size), minOf(hours.size, (w / HOUR_COL).toInt().coerceIn(5, 18)))
  }

  /** [p] with the hours of the next [n] only (the setting of the Accueil); the answer itself when it has no more. */
  fun firstHours(p: PointNow, now: Long, n: Int): PointNow {
    val end = now - Math.floorMod(now, 3600L) + n * 3600L
    return if (n >= HomeLook.DEFAULT.hoursShown || p.hours.none { it.timeUtc >= end }) p else p.copy(hours = p.hours.filter { it.timeUtc < end })
  }

  /** [p] with [n] days only, today the first; the answer itself when it has no more. */
  fun firstDays(p: PointNow, now: Long, n: Int): PointNow {
    val end = localDay(now, p.utcOffsetS) + n
    fun kept(date: String) = (dayOf(date) ?: Long.MIN_VALUE) < end
    return if (n >= HomeLook.DEFAULT.daysShown || p.days.all { kept(it.date) }) p else p.copy(days = p.days.filter { kept(it.date) })
  }

  /** The days in view on the Accueil: a column of at least [DAY_COL], 4 to 9 of them (4 on a phone). */
  fun dayCols(w: Float): Int = (w / DAY_COL).toInt().coerceIn(4, 9)

  /** The sky of an hour: its clouds by level (0 to 1, the forecast at its start) and its mean light over it (W/m²); null what is not given. */
  data class Sky(val high: Double?, val mid: Double?, val low: Double?, val sw: Double?) {
    val clouds: Boolean
      get() = high != null || mid != null || low != null
  }

  /**
   * The card's `skyHours`: the sky of each hour from the current one, by its start. `sky_hourly` of the answer (up to 14 days);
   * else the hours of `hourly` (72 hours), whose light at a time is the mean of the hour before it (Open-Meteo's rule): the
   * light of an hour is the one written at its end.
   */
  fun skyHours(p: PointNow, now: Long): Map<Long, Sky> {
    val from = now - Math.floorMod(now, 3600L)
    val out = LinkedHashMap<Long, Sky>()
    fun cover(v: Double?) = v?.coerceIn(0.0, 100.0)?.div(100)
    fun wm2(v: Double?) = v?.let { maxOf(0.0, it) }
    val sh = p.skyHourly
    if (sh != null) {
      val s = sh.intervalMinutes * 60L
      val n = listOf(sh.cloudLowPct, sh.cloudMidPct, sh.cloudHighPct, sh.shortwaveWm2).maxOf { it.size }
      for (i in 0 until n) {
        val t = sh.startUtc + i * s
        if (t + s > from) {
          out[t] = Sky(cover(sh.cloudHighPct.getOrNull(i)), cover(sh.cloudMidPct.getOrNull(i)), cover(sh.cloudLowPct.getOrNull(i)), wm2(sh.shortwaveWm2.getOrNull(i)))
        }
      }
      return out
    }
    val byTime = p.hours.associateBy { it.timeUtc }
    for ((t, h) in byTime) if (t >= from) out[t] = Sky(cover(h.cloudHighPct), cover(h.cloudMidPct), cover(h.cloudLowPct), wm2(byTime[t + 3600]?.shortwaveWm2))
    return out
  }

  /** The light of a clear sky (Haurwitz, W/m²) averaged over [a, b) by 10 minutes: the top of the scale of the light. */
  fun clearSky(p: PointNow, a: Long, b: Long): Double {
    val lat = p.lat ?: return 0.0
    val lon = p.lon ?: return 0.0
    var s = 0.0
    var n = 0
    var t = a + 300
    while (t < b) {
      val z = sin(rad(sunElevation(lat, lon, t)))
      if (z > 0) s += 1098 * z * kotlin.math.exp(-0.057 / z)
      t += 600
      n++
    }
    return if (n > 0) s / n else 0.0
  }

  /** A point of the line of the light: its time, its light (W/m²). */
  data class Light(val t: Long, val v: Double)

  /** The light of each hour of a strip starting at [t0] over [hours] hours, the hours the answer gives it. */
  fun hourLight(sky: Map<Long, Sky>, t0: Long, hours: Int): List<Light> =
    (0 until hours).mapNotNull { k -> val t = t0 + k * 3600L; sky[t]?.sw?.let { Light(t, it) } }

  /**
   * The points of the light of the hours whose peak is written (the card's rule): the brightest hour of each day, from 25 W/m²,
   * not the first point, and not the peak of a day already lit when the strip starts (its light is already there).
   */
  fun lightPeaks(lit: List<Light>, offsetS: Int): List<Int> {
    val best = LinkedHashMap<Long, Int>()
    lit.forEachIndexed { i, x ->
      val d = localDay(x.t, offsetS)
      val b = best[d]
      if (b == null || x.v > lit[b].v) best[d] = i
    }
    if (lit.isEmpty()) return emptyList()
    val first = localDay(lit[0].t, offsetS)
    return best.values.filter { i -> lit[i].v >= 25 && i > 0 && !(first == localDay(lit[i].t, offsetS) && lit[0].v >= 10) }
  }

  // -------------------------------------------------------------------------------------------------- the days strip

  /** A known step of the rain to come: its start, its length in seconds, its rain in mm. */
  data class RainAhead(val at: Long, val s: Long, val mm: Double)

  /** The card's `rainAhead`: `rain_hourly` of the answer (14 days), else the hours of `hourly` (72 hours); the steps known from the current hour. */
  fun rainAhead(p: PointNow, now: Long): List<RainAhead> {
    val from = now - Math.floorMod(now, 3600L)
    val rh = p.rainHourly
    if (rh != null) {
      val s = rh.intervalMinutes * 60L
      return rh.mmPerStep.mapIndexedNotNull { i, mm -> mm?.let { RainAhead(rh.startUtc + i * s, s, it) } }.filter { it.at + it.s > from }
    }
    return currentHours(p, now).mapNotNull { h -> h.rainMm?.let { RainAhead(h.timeUtc, 3600, it) } }
  }

  /**
   * The wettest hour of each local day in mm in an hour (the card's `dayRainPeak`): `rain_hourly` of the answer, else the hours of
   * `hourly` from the current hour. A day's rain takes the class of that hour: its total in the classes of a rate
   * would end violet (40 mm in a day).
   */
  fun dayRainPeaks(p: PointNow, now: Long): Map<Long, Double> {
    val out = HashMap<Long, Double>()
    fun put(at: Long, r: Double?) {
      if (r == null || r.isNaN()) return
      val d = localDay(at, p.utcOffsetS)
      out[d] = maxOf(out[d] ?: 0.0, r)
    }
    val rh = p.rainHourly
    if (rh != null) {
      val s = (if (rh.intervalMinutes > 0) rh.intervalMinutes else 60) * 60L
      rh.mmPerStep.forEachIndexed { i, mm -> put(rh.startUtc + i * s, mm?.let { it / (s / 3600.0) }) }
    } else currentHours(p, now).forEach { put(it.timeUtc, it.rainMm) }
    return out
  }

  /**
   * The rate in mm/h that colours a day of [mm]: its wettest hour [peak], and never less than its total spread over its 24 hours. The
   * hours known may miss the rain: those past today, those over 72 hours ahead at the foot and the top of a ski area.
   */
  fun dayRate(mm: Double?, peak: Double?): Double? = listOfNotNull(peak, mm?.let { it / 24 }).maxOrNull()

  /** The rate that colours each of [days] ([dayRate]); null a day nothing is known of. */
  fun dayRainPeaks(p: PointNow, now: Long, days: List<DayColumn>): List<Double?> = dayRainPeaks(p, now).let { m -> days.map { d -> dayRate(d.rainMm, dayOf(d.date)?.let { m[it] }) } }

  /** A bin of 3 hours of a day: the hours of the day it knows ([a] to [b], 0 to 24) and its mean rate over them in mm/h. */
  data class RainBin(val a: Double, val b: Double, val r: Double)

  /** The rain of a day by 3 hours: the hours of the day its steps cover and its bins; null when no step of the day is known. */
  data class DayRain(val from: Double, val to: Double, val bins: List<RainBin>)

  fun dayRainBins(p: PointNow, date: String, steps: List<RainAhead>): DayRain? {
    val start = (dayOf(date) ?: return null) * 86_400 - p.utcOffsetS
    class Acc(var a: Double = 24.0, var b: Double = 0.0, var mm: Double = 0.0, var h: Double = 0.0)
    val bins = LinkedHashMap<Int, Acc>()
    for (x in steps) {
      if (x.at < start || x.at >= start + 86_400) continue
      val a = (x.at - start) / 3600.0
      val b = minOf(24.0, a + x.s / 3600.0)
      val k = floor(a / 3).toInt().coerceIn(0, 7)
      val bin = bins.getOrPut(k) { Acc() }
      bin.a = minOf(bin.a, a)
      bin.b = maxOf(bin.b, b)
      bin.mm += x.mm
      bin.h += b - a
    }
    if (bins.isEmpty()) return null
    val list = bins.values.map { RainBin(it.a, it.b, if (it.h > 0) it.mm / it.h else 0.0) }
    return DayRain(list.minOf { it.a }, list.maxOf { it.b }, list)
  }

  /** The sky of a day by 3 hours from the current hour: [k] its rank in the day (0 to 7), [a] its start, the means of its hours. */
  data class DayBin(val k: Int, val a: Long, val sky: Sky)

  /** The card's bins of the clouds and the light of the days: the means of the hours known of each 3 hours, from the current hour. */
  fun daySky(p: PointNow, now: Long, date: String, sky: Map<Long, Sky>): List<DayBin> {
    val start = (dayOf(date) ?: return emptyList()) * 86_400 - p.utcOffsetS
    val from = now - Math.floorMod(now, 3600L)
    fun mean(l: List<Double?>) = l.filterNotNull().let { if (it.isEmpty()) null else it.average() }
    return (0 until 8).mapNotNull { k ->
      val a = start + k * 10_800L
      val hs = ArrayList<Sky>()
      var t = maxOf(a, from)
      while (t < a + 10_800) {
        sky[t]?.let { hs += it }
        t += 3600
      }
      if (hs.isEmpty()) null else DayBin(k, a, Sky(mean(hs.map { it.high }), mean(hs.map { it.mid }), mean(hs.map { it.low }), mean(hs.map { it.sw })))
    }
  }

  /**
   * The total from which a forecast day is said to have rain, mm: under it, it is dry. The one bound of the site, the app and the
   * card. An hour, a 3-hour rain and the measure of a station have their own.
   */
  const val WET_DAY_MM = 0.5

  fun wetDay(mm: Double?): Boolean = mm != null && mm >= WET_DAY_MM

  /** The amount from which an hour is said to have rain, mm. */
  const val WET_HOUR_MM = 0.1

  /** From this chance of rain (%), rain is the likelier of the two: neither an hour nor a day is said dry. */
  const val LIKELY_PCT = 50.0

  /** What is said of the rain of an hour or of a day: its amount, that it rains, its chance alone, or that it is dry. */
  enum class RainWord { Amount, Raining, Chance, Dry }

  /**
   * What an hour says of its rain, the one rule of the site, the app and the card (`e2e/fixtures/rain-word.json`): dry only under
   * [WET_HOUR_MM] and under [LIKELY_PCT]. [measured]: the radar sees rain now, in this hour; it goes before a dry forecast. Null: unknown.
   */
  fun hourRain(mm: Double?, chance: Double?, measured: Boolean = false): RainWord? =
    if (mm != null && mm >= WET_HOUR_MM) RainWord.Amount else if (measured) RainWord.Raining else mm?.let { dryOrChance(chance) }

  /** What a day says of its rain, by the same rule from [WET_DAY_MM]. */
  fun dayRain(mm: Double?, chance: Double?): RainWord? = if (wetDay(mm)) RainWord.Amount else mm?.let { dryOrChance(chance) }

  private fun dryOrChance(chance: Double?) = if (chance != null && chance >= LIKELY_PCT) RainWord.Chance else RainWord.Dry

  /** The text of the rain of a day whose hours are not known: « 3,5 mm », « sec », or its [chance] alone (« 98 % »); null without its amount. */
  fun dayRainText(mm: Double?, chance: Double?): String? =
    when (dayRain(mm, chance)) {
      null -> null
      RainWord.Amount -> "${if (mm!! < 1) fmt(mm, 1) else fmt(mm)}${NBSP}mm"
      RainWord.Chance -> "${fmt(chance!!)}$NBSP%"
      else -> dryWord()
    }

  /** « sec », « dry »: a day or a column without rain. */
  fun dryWord(): String = Lang.pick("sec", "dry")
}
