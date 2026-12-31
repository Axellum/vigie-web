package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.data.RainRate
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.StormHour
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What the Details page says, worked out as the Home Assistant card works it out (`vigie-card.js` of vigie-api, its Details
 * page: `rainChips`, `minutesBlock`, `quarterBlock`, `hours48Block`, `sunDaysBlock`, `chancesBlock` and its credits). Pure
 * functions of the point, the clock and the width [w]: the positions are the card's px, in dp here, so `DetailsBoardView.kt`
 * only draws. The words are the card's French ones. One column on a phone, two on a wide page ([wide]) as the card.
 */
object DetailsBoard {
  private const val NBSP = '\u00A0'

  /** Is the point read by Météo-France? The card's `inFrance`, without the climate normals the app does not read. */
  fun inFrance(p: PointNow): Boolean = p.provider?.startsWith("Météo-France") == true

  /**
   * Whether a page of [w] dp is laid out wide, in two columns: the card's rule (a card of 640 px or more, `WIDE_PX`), less its
   * padding of 22 px on each side, since [w] is the width of the page's content (a phone in landscape; never in portrait).
   */
  fun wide(w: Float): Boolean = w + 44 >= 640

  /** The width of each of the two columns of a wide page, 28 px apart. */
  fun half(w: Float): Float = floor((w - 28) / 2)

  /** Whether the page has something to show: the card's rule for its bar of pages (`availablePages`). */
  fun available(p: PointNow, now: Long): Boolean =
    p.shortTerm?.steps.orEmpty().isNotEmpty() ||
      p.probabilities?.windows.orEmpty().isNotEmpty() ||
      (inFrance(p) && (HomeBoard.nowcastFirst(p, now) != null || HomeBoard.currentHours(p, now).size >= 12))

  private val KIND =
    mapOf(
      "rain" to "Pluie", "drizzle" to "Bruine", "freezing" to "Pluie verglaçante", "snow" to "Neige", "wet_snow" to "Neige mouillée",
      "rain_snow" to "Pluie et neige", "ice_pellets" to "Granules de glace", "snow_pellets" to "Neige roulée", "hail" to "Grêle",
    )
  private val KIND_EN =
    mapOf(
      "rain" to "Rain", "drizzle" to "Drizzle", "freezing" to "Freezing rain", "snow" to "Snow", "wet_snow" to "Wet snow",
      "rain_snow" to "Sleet", "ice_pellets" to "Ice pellets", "snow_pellets" to "Graupel", "hail" to "Hail",
    )

  /** The word of a kind of precipitation of AROME-PI (`rain`, `snow`…); « Précipitations » / « Precipitation » otherwise. */
  fun kindWord(kind: String?): String = Lang.pick(KIND, KIND_EN)[kind] ?: Lang.pick("Précipitations", "Precipitation")

  // ------------------------------------------------------------------------------------------------------- the chips

  /** The first local noon at least 12 hours ahead (« demain midi » in the evening). */
  fun nextNoon(p: PointNow, now: Long): Long {
    var ts = HomeBoard.localDay(now, p.utcOffsetS) * 86_400 + 12 * 3600 - p.utcOffsetS
    while (ts - now < 12 * 3600) ts += 86_400
    return ts
  }

  /** One period of the rain until noon: [wet], its words (« Pluie », « Sec », « Accalmie »…) and its end (« 14 h 50 »). */
  data class Chip(val wet: Boolean, val what: String, val to: String)

  data class Chips(val title: String, val chips: List<Chip>)

  /**
   * The rain until [until], said in a few periods: « Sec → 14 h 50 », « Pluie → 16 h 15 », « Accalmie → 17 h 30 »…, and « Pluie possible → 10 h » where
   * the forecast has no amount and yet rain is likely ([HomeBoard.likelyRain]). A dry gap
   * of 30 minutes or less between two rains is part of the rain, a rain whose known rates all stay under 1 mm/h is light, a
   * dry period between two rains under 3 hours is a lull. Eight at most; null when nothing is known.
   */
  fun chips(p: PointNow, now: Long, until: Long = nextNoon(p, now)): Chips? {
    val runs = runsOf(p, now, until).flatMap { if (it.wet) listOf(it) else likelyWithin(p, now, it) }.ifEmpty { return null }
    val chips =
      runs.take(8).mapIndexed { k, r ->
        val what =
          when {
            r.wet -> r.word()
            r.likely -> Lang.pick("Pluie possible", "Rain possible")
            k > 0 && k < runs.size - 1 && runs[k - 1].wet && runs[k + 1].wet && r.to - r.from < 3 * 3600 -> Lang.pick("Accalmie", "Lull")
            else -> Lang.pick("Sec", "Dry")
          }
        Chip(r.wet || r.likely, what, HomeBoard.hm(r.to, p.utcOffsetS))
      }
    val day = HomeBoard.dayWord(until, now, p.utcOffsetS, false)
    val title =
      if (Lang.en) "Rain until ${if (day.isEmpty()) "" else "$day "}noon"
      else "La pluie d’ici ${if (day.isEmpty()) "" else "$day "}midi"
    return Chips(title, chips)
  }

  /** A period of the rain to come, wet or dry; a wet one with the [kind] and the known rates ([rs]) of its slots, a dry one where rain is [likely] or not. */
  private class Run(val wet: Boolean, val from: Long, var to: Long, var kind: String?, val rs: MutableList<Double>, val likely: Boolean = false) {
    /** « Pluie », « Bruine faible »: its kind, and whether every known rate of it is light. */
    fun word(): String {
      val word = kindWord(kind ?: "rain")
      return if (rs.isNotEmpty() && RainRate.level(rs.max()) == RainRate.Level.Light) Lang.pick("$word faible", "Light ${word.lowercase(Locale.ENGLISH)}") else word
    }
  }

  private fun runsOf(p: PointNow, now: Long, until: Long): List<Run> {
    val runs = ArrayList<Run>()
    for (s in HomeBoard.rainSlots(p, now)) {
      if (s.from >= until) break
      val to = minOf(s.to, until)
      val last = runs.lastOrNull()
      if (last != null && last.wet == s.wet) {
        last.to = to
        last.kind = last.kind ?: s.kind
        s.r?.let { last.rs += it }
      } else runs += Run(s.wet, s.from, to, s.kind, s.r?.let { mutableListOf(it) } ?: mutableListOf())
    }
    var i = 1
    while (i < runs.size - 1) {
      if (!runs[i].wet && runs[i].to - runs[i].from <= 1800 && runs[i - 1].wet && runs[i + 1].wet) {
        val a = runs[i - 1]
        val b = runs[i + 1]
        val merged = Run(true, a.from, b.to, a.kind ?: b.kind, (a.rs + b.rs).toMutableList())
        runs.subList(i - 1, i + 2).clear()
        runs.add(i - 1, merged)
        i -= 1
      }
      i++
    }
    return runs
  }

  /** The dry period [r] cut where rain is likely all the same ([HomeBoard.likelyRain]). */
  private fun likelyWithin(p: PointNow, now: Long, r: Run): List<Run> {
    val out = ArrayList<Run>()
    fun add(from: Long, to: Long, likely: Boolean) {
      if (to > from) out += Run(false, from, to, null, mutableListOf(), likely)
    }
    var at = r.from
    while (true) {
      val l = HomeBoard.likelyRain(p, now, at, r.to) ?: break
      add(at, l.from, false)
      add(l.from, l.to, true)
      at = l.to
    }
    add(at, r.to, false)
    return out
  }

  /**
   * The next 12 hours in one sentence, counted from now: « Sec ces 12 prochaines heures. », « Pluie faible jusqu'à 16 h 15. »,
   * « Sec jusqu'à 14 h 50, rafales fortes de 18 h à 21 h. ». It reads the radar, AROME-PI, then the hours, as the periods of [chips]. A
   * rain announced within the hour is said in the words of the rain tile (« Pluie dans environ 20 min »), so that the two cannot
   * differ. Null when the rain is not known up to the first rain, or up to the end of the 12 hours, or when the sky over a dry spell has a
   * code the app has no words for: nothing is said dry without data. The dry spell ends where rain is likely all the same (« Sec jusqu'à 9 h, puis pluie possible (77 %) ») and a rain that has an
   * amount is said after it. The site and the card say the same from the same cases (`e2e/fixtures/rain-sentence.json`).
   */
  fun sentence(p: PointNow, now: Long): String? =
    rainWords(p, now)?.let { "$it${Words.strongGusts(HomeBoard.currentHours(p, now), now, p.utcOffsetS)}." }

  /** The rain of [sentence], without the gusts: « Pluie faible jusqu'à 16 h 15 ». */
  private fun rainWords(p: PointNow, now: Long): String? {
    val until = now + 12 * 3600
    val runs = runsOf(p, now, until)
    val run = runs.firstOrNull()?.takeIf { tellsNow(p, it, now) } ?: return null
    val soon = HomeBoard.rainSaid(p, now)?.takeIf { !HomeBoard.nowcastStale(p, now) }?.let { HomeBoard.rainTile(p, now)?.head }
    val to = minOf(run.to, knownTo(p, now, run.from))
    val end = HomeBoard.hm(to, p.utcOffsetS)
    // What the slot after [to] says ends the period; the end of the data does not.
    val ends = HomeBoard.rainSlots(p, now).any { it.from == to && it.wet != run.wet }
    val sky = skyOverDry(p, now)
    val likely = if (run.wet) null else HomeBoard.likelyRain(p, now, now, to)
    val rainAfter = runs.getOrNull(1)?.takeIf { it.wet && it.from == to }
    return when {
      soon != null -> soon
      run.wet ->
        run.word().let {
          if (to >= until) Lang.pick("$it ces 12 prochaines heures", "$it for the next 12 hours")
          else if (ends) Lang.pick("$it jusqu'à $end", "$it until $end")
          else it
        }
      sky != null -> Words.weather(sky) ?: return null
      to < until && !ends -> return null
      likely != null -> likelyWords(p, now, until, likely, rainAfter)
      to >= until -> Lang.pick("Sec ces 12 prochaines heures", "Dry for the next 12 hours")
      else -> Lang.pick("Sec jusqu'à $end", "Dry until $end")
    }
  }

  /**
   * Whether the first period [run] says something of now. The radar may give its first step of 5 minutes from the next one; a quarter hour
   * or an hour to come says nothing of now, but for the minute the clock of the screen can be behind the answer.
   */
  private fun tellsNow(p: PointNow, run: Run, now: Long): Boolean = run.from <= now + if (HomeBoard.nowcastFirst(p, now) != null) 300 else 60

  /** Until when the rain is known without a hole from the slot that starts at [from]: nothing is said past the first hour with no rain given. */
  private fun knownTo(p: PointNow, now: Long, from: Long): Long =
    HomeBoard.rainSlots(p, now).fold(maxOf(from, now)) { end, s -> if (s.from <= end) maxOf(end, s.to) else end }

  /** « Sec jusqu'à 17 h, puis pluie possible (55 %), pluie vers 18 h »: a dry spell with its [likely] hours and the rain [next] after it. */
  private fun likelyWords(p: PointNow, now: Long, until: Long, likely: HomeBoard.Likely, next: Run?): String {
    fun hm(ts: Long) = HomeBoard.hm(ts, p.utcOffsetS)
    val most = "${likely.pct.roundToInt()}$NBSP%"
    val pct = if (likely.to - likely.from > 3600) Lang.pick("$most au plus", "up to $most") else most
    val head =
      when {
        likely.from > now -> Lang.pick("Sec jusqu'à ${hm(likely.from)}, puis pluie possible ($pct)", "Dry until ${hm(likely.from)}, then rain possible ($pct)")
        likely.to == next?.from -> Lang.pick("Pluie possible ($pct)", "Rain possible ($pct)")
        likely.to >= until -> Lang.pick("Pluie possible ($pct) ces 12 prochaines heures", "Rain possible ($pct) for the next 12 hours")
        else -> Lang.pick("Pluie possible ($pct) jusqu'à ${hm(likely.to)}", "Rain possible ($pct) until ${hm(likely.to)}")
      }
    return head + next?.let { ", ${it.word().lowercase(Locale.FRENCH)} ${Lang.pick("vers", "around")} ${hm(it.from)}" }.orEmpty()
  }

  /**
   * The weather code to say rather than « sec »: that of now where it is drizzle, rain or snow and the hour has none of it (its amount
   * is written 0, or not given and no radar says dry), or where the radar, dry, can miss it (drizzle, snow). A rain of the hour the
   * radar does not see stays unsaid; without a radar, the weather read now is said over a forecast dry. A copy read before the hour
   * under way is read by that hour, never by the weather of its time.
   */
  private fun skyOverDry(p: PointNow, now: Long): Int? {
    val hour = HomeBoard.currentHours(p, now).firstOrNull()?.takeIf { it.timeUtc <= now }
    val old = HomeBoard.nowcastStale(p, now) || (hour != null && p.serverUtc < hour.timeUtc)
    val code = (if (old) hour?.weatherCode else p.weatherCode) ?: return null
    if (code < 51) return null
    val mm = hour?.rainMm
    val radar = HomeBoard.nowcastFirst(p, now) != null
    val none = if (mm != null && mm < 0.1) true else !radar && (mm == null || !old)
    return code.takeIf { none || it <= 57 || HomeBoard.wmoPrecip(it) == "snow" }
  }

  // ----------------------------------------------------------------------------------------------------- a calm place

  /**
   * How far ahead rain, hail, lightning or a strong gust brings back the whole page: the 6 hours the alerts of the gusts and of the
   * hail look at, and those of AROME-PI.
   */
  private const val SOON_S = 6 * 3600L

  /** The card of a calm place: « Pas de pluie prévue avant 18 h », then « Jusqu’à 5 h, rafales calmes (9 km/h) · grêle : non · visibilité réduite ». */
  data class Calm(val title: String, val line: String)

  /**
   * The one card that stands for the sentence, the rain until noon, the bars by 5 minutes and the quarter hours while they would have nothing
   * to show (sketch 3 of the lighter pages, chosen by the author on 30/12/2026). Null, and the page shows them all, as soon as one of
   * these comes within 6 hours ([SOON_S]) by any of the sources, even where a finer one does not have it: a rain or a snow, with an amount, a
   * weather code or only likely; hail, even small, or lightning; a gust of 50 km/h ([Words.STRONG_GUST_KMH]). The lightning and the gusts count
   * past the 6 hours as far as the last quarter hour, where the line goes: it never says calm an hour that is not. Null too where that is not
   * known for those 6 hours: an old copy, rain or gusts not given until then; and under a sky that rains or snows now. Hail that the API
   * does not give is said without data, never « non ».
   */
  fun calm(p: PointNow, now: Long): Calm? {
    if (HomeBoard.nowcastStale(p, now)) return null
    val soon = now + SOON_S
    val until = now + 48 * 3600
    val runs = runsOf(p, now, until)
    val run = runs.firstOrNull()?.takeIf { !it.wet && tellsNow(p, it, now) } ?: return null
    if (HomeBoard.nowcastFirst(p, now) == 0 || (p.weatherCode ?: 0) >= 51 || skyOverDry(p, now) != null) return null
    val hours = HomeBoard.currentHours(p, now)
    val dry = minOf(run.to, knownTo(p, now, run.from))
    val likely = HomeBoard.likelyRain(p, now, now, dry)
    val wet = wetHour(p, now, hours)
    val end = listOfNotNull(dry, likely?.from, wet?.timeUtc).min()
    if (end < soon) return null
    val st = p.shortTerm
    val m = (st?.intervalMinutes ?: 15) * 60L
    val steps = st?.steps.orEmpty().filter { it.timeUtc + m > now }
    // Within the hour, [runs] is the radar's: a rain or a snow AROME-PI has there is on its quarter hours.
    if (steps.any { it.timeUtc < soon && HomeBoard.rainsAt(it) }) return null
    val last = steps.lastOrNull()?.let { it.timeUtc + m }
    val far = maxOf(soon, last ?: soon)
    if ((st?.hailLevel ?: "none") != "none" || HomeBoard.stormLevel(HomeBoard.stormByHour(p, now), now, far) > 0) return null

    // The gusts of the quarter hours and of the hours together, as far as they follow one another.
    val gusts =
      (steps.map { Triple(it.timeUtc, it.timeUtc + m, it.gustKmh) } + hours.map { Triple(it.timeUtc, it.timeUtc + 3600, it.gustKmh) })
        .filter { (from, _, v) -> v != null && from < far }
        .sortedBy { it.first }
    val known = gusts.fold(now) { to, (from, end, _) -> if (from <= to) maxOf(to, end) else to }
    if (known < soon) return null
    if (gusts.any { it.third!! >= Words.STRONG_GUST_KMH } || (p.gustKmh ?: 0.0) >= Words.STRONG_GUST_KMH) return null

    // Until the last quarter hour where there are some, which is as far as the hail is known; the hours go on to the end of the 6 hours.
    // The gust said is the strongest until then, and no line goes past the last gust known.
    val lineEnd = minOf(last ?: known, known)
    val peak = (gusts.filter { it.first < lineEnd }.map { it.third } + p.gustKmh).filterNotNull().max()
    val to = HomeBoard.hm(lineEnd, p.utcOffsetS)
    val speed = Units.speed(peak)
    val gust =
      if (WindScale.step(peak) == 0) Lang.pick("Jusqu’à $to, rafales calmes ($speed)", "Until $to, light gusts ($speed)")
      else Lang.pick("Jusqu’à $to, rafales de $speed au plus", "Until $to, gusts up to $speed")
    val hail = if (st?.hailLevel == null || steps.isEmpty()) Lang.pick("grêle$NBSP: pas de donnée", "hail: no data") else Lang.pick("grêle$NBSP: non", "hail: none")
    val visibility = st?.visibilityLevel?.takeIf { steps.isNotEmpty() }?.let { v -> Lang.pick(VISIBILITY, VISIBILITY_EN)[v]?.let { Lang.pick("visibilité $it", "$it visibility") } }

    val at = HomeBoard.dayWord(end, now, p.utcOffsetS, true)
    val after = runs.getOrNull(1)?.takeIf { it.wet && it.from == end }
    val coming = after != null || likely?.from == end || wet?.timeUtc == end
    val nothing = if (coming && (after?.kind ?: HomeBoard.kindAt(p, now, end)) in SNOW_KINDS) Lang.pick("Ni pluie ni neige", "No rain or snow") else Lang.pick("Pas de pluie prévue", "No rain expected")
    val rain =
      when {
        coming -> Lang.pick("$nothing avant $at", "$nothing before $at")
        end >= until -> Lang.pick("$nothing d’ici 48${NBSP}h", "$nothing for 48${NBSP}h")
        else -> Lang.pick("$nothing jusqu’à $at", "$nothing until $at")
      }
    return Calm(rain + Words.strongGusts(hours, now, p.utcOffsetS), listOfNotNull(gust, hail, visibility).joinToString(" · "))
  }

  /**
   * The first of [hours] that rains or snows by its weather code or, past what the radar tells, by its amount: the 48 hours of the page draw
   * it, even where AROME-PI is dry over it, and nothing above them may say that no rain is expected.
   */
  private fun wetHour(p: PointNow, now: Long, hours: List<HourWeather>): HourWeather? {
    val seen = HomeBoard.nowcastBars(p, now).lastOrNull()?.let { it.at + it.minutes * 60L } ?: now
    return hours.firstOrNull { (it.weatherCode ?: 0) >= 51 || ((it.rainMm ?: 0.0) >= HomeBoard.WET_HOUR_MM && it.timeUtc + 3600 > seen) }
  }

  private val SNOW_KINDS = setOf("snow", "wet_snow", "rain_snow", "snow_pellets")

  // -------------------------------------------------------------------------------------- a place that rains or blows

  /** The card of a place that is not calm: « Il pleut », then what it does, line by line; [warn] apart: the hail and the freezing rain. */
  data class Coming(val title: String, val lines: List<String>, val warn: List<String> = emptyList())

  /**
   * The one card that stands for the sentence, the hour and the periods where the place is not [calm] (sketch of 31/12/2026, chosen by the
   * author): the storm or the rain as their tiles say them (when, how strong, how much and until when), the storm that comes after a rain
   * under way, the strongest gust of the next 12 hours and when, the hail and the freezing rain. One end for a rain, that of all the sources together
   * ([rainEnd]), as the drawing under the card has it. Where no radar looks, the rain of the 12 hours in the words of [sentence]; under a snow or a drizzle the
   * radar misses, its word; an old copy says when it was read ([KeptRain]). Null when nothing is known of any of them.
   */
  fun coming(p: PointNow, now: Long): Coming? {
    val old = HomeBoard.nowcastStale(p, now)
    val storm = HomeBoard.stormTile(p, now)
    val tile = HomeBoard.rainTile(p, now)
    val runs = runsOf(p, now, now + 12 * 3600)
    val dry = if (tile == null) null else runs.firstOrNull()?.takeIf { !it.wet && tellsNow(p, it, now) }
    val dryTo = dry?.let { minOf(it.to, knownTo(p, now, it.from)) } ?: now
    val likely = if (dry == null) null else HomeBoard.likelyRain(p, now, now, dryTo)
    // Never « pas de pluie » under a snow or a drizzle that falls; a rain announced within the hour is said before them.
    val sky = if (dry != null && if (old) dryTo >= now + 3600 else (HomeBoard.nowcastFirst(p, now) ?: -1) < 0) skyOverDry(p, now)?.let(Words::weather) else null
    val end = tile?.how?.let { rainEnd(p, now) }
    val how =
      when {
        tile == null -> null
        old -> tile.sub
        tile.how != null -> listOfNotNull(mixed(p, now), tile.how, toldShower(p, now, tile, end)?.let { HomeBoard.mmText(it.mm) }).filter { it.isNotEmpty() }.joinToString(" · ") + end?.let { " ${it.text}" }.orEmpty()
        sky != null -> if (tile.dry) null else listOf(tile.head, tile.sub).filter { it.isNotEmpty() }.joinToString(" · ")
        tile.dry && likely != null -> likelyWords(p, now, now + 12 * 3600, likely, runs.getOrNull(1)?.takeIf { it.wet && it.from == dryTo })
        else -> tile.sub
      }
    val rain = sky ?: tile?.head ?: rainWords(p, now)
    val gust = gustLine(p, now)
    // A strong wind alone goes first: it is why the card is here.
    val blown = gust?.takeIf { storm == null && it.strong && tile?.dry == true && sky == null && likely == null }
    val head = storm?.head ?: blown?.let { it.spell ?: it.text } ?: rain
    val rainLine = listOfNotNull(rain?.takeIf { it != head }, how?.trim()?.takeIf { it.isNotEmpty() }).ifEmpty { null }?.joinToString(" · ")
    val perhaps = likely?.takeIf { tile?.dry != true }?.let { possible(p, it, runs.getOrNull(1)?.takeIf { r -> r.wet }?.from) }
    val lines = listOfNotNull(storm?.sub?.takeIf { it.isNotEmpty() }, rainLine?.replaceFirstChar { it.uppercase() }, perhaps, if (storm == null) stormLine(p, now) else null, blown?.most ?: gust?.text)
    // Said already by the rain itself, a hail or a freezing rain is not said again.
    val said = "$head $rainLine".lowercase(Locale.FRENCH)
    fun fresh(line: String?, kind: String) = line?.takeIf { kindWord(kind).lowercase(Locale.FRENCH) !in said }
    val warn = listOfNotNull(fresh(hailLine(p, now), "hail"), fresh(freezingLine(p, now), "freezing"))
    val title = head ?: lines.firstOrNull() ?: warn.firstOrNull() ?: return null
    return Coming(title, lines.filter { it != title }, warn.filter { it != title })
  }

  /** The kind of a rain under way or announced that its tile calls rain: « pluie et neige »; null for a rain, and for what the title or a line apart says. */
  private fun mixed(p: PointNow, now: Long): String? {
    val kind = HomeBoard.kindAt(p, now, HomeBoard.rainSaid(p, now)?.at ?: now)
    return if (kind !in KIND || kind in HomeBoard.SNOWY || kind in setOf("rain", "drizzle", "freezing", "hail")) null else kindWord(kind).lowercase(Lang.pick(Locale.FRENCH, Locale.ENGLISH))
  }

  /** « Pluie possible (77 %) de 17 h à 20 h »: the hours where rain is likely without an amount; « dès 17 h » when they lead to the rain said before, that starts at [next]. */
  private fun possible(p: PointNow, l: HomeBoard.Likely, next: Long?): String {
    val span = "(${l.pct.roundToInt()}$NBSP%)"
    if (l.to == next) return Lang.pick("Pluie possible $span dès ${HomeBoard.hm(l.from, p.utcOffsetS)}", "Rain possible $span from ${HomeBoard.hm(l.from, p.utcOffsetS)}")
    return Lang.pick("Pluie possible $span de ${HomeBoard.hm(l.from, p.utcOffsetS)} à ${HomeBoard.hm(l.to, p.utcOffsetS)}", "Rain possible $span ${HomeBoard.hm(l.from, p.utcOffsetS)}–${HomeBoard.hm(l.to, p.utcOffsetS)}")
  }

  /** The storm of the next 24 hours, by AROME or, where it gives none, by the weather codes of the hours ([HomeBoard.stormByHour]): what keeps a place from being [calm] is said. */
  private fun stormLine(p: PointNow, now: Long): String? {
    HomeBoard.stormSaid(p, now)?.let { return it.head }
    val hours = HomeBoard.stormByHour(p, now).filterKeys { it < now + 24 * 3600 }.ifEmpty { return null }
    // The first storm: the next one, hours later, is another.
    val from = hours.keys.min()
    val to = generateSequence(from) { it + 3600 }.first { it !in hours }
    return HomeBoard.stormHead(p, now, hours.filterKeys { it < to }.values.max(), from, to)
  }

  /** « Grêle possible »: the hail of AROME-PI, by its level or by the kind of a quarter hour to come; null without. */
  private fun hailLine(p: PointNow, now: Long): String? {
    val st = p.shortTerm ?: return null
    val steps = st.steps.filter { it.timeUtc + st.intervalMinutes * 60L > now }.ifEmpty { return null }
    return when {
      st.hailLevel == "small_hail" && steps.none { it.precipitation == "hail" } -> Lang.pick("Petite grêle possible", "Small hail possible")
      (st.hailLevel ?: "none") != "none" || steps.any { it.precipitation == "hail" } -> Lang.pick("Grêle possible", "Hail possible")
      else -> null
    }
  }

  /** « Pluie verglaçante possible vers 15 h »: the first of the next 12 hours, whichever source has it; null without. */
  private fun freezingLine(p: PointNow, now: Long): String? {
    val s = HomeBoard.rainSlots(p, now).firstOrNull { it.wet && it.kind == "freezing" && it.from < now + 12 * 3600 } ?: return null
    val said = Lang.pick("Pluie verglaçante possible", "Freezing rain possible")
    return if (s.from <= now) said else "$said ${around(s.from, p, now)}"
  }

  /** « vers 17 h », « demain vers 2 h ». */
  private fun around(at: Long, p: PointNow, now: Long): String {
    val day = HomeBoard.dayWord(at, now, p.utcOffsetS, false).let { if (it.isEmpty()) "" else "$it " }
    return day + Lang.pick("vers ", "around ") + HomeBoard.hm(at, p.utcOffsetS)
  }

  /** The end of a rain: its time, null past the 12 hours, and its words. */
  private data class End(val at: Long?, val text: String)

  /**
   * « jusqu’à 16 h 15 »: when the rain under way or announced within the hour ends, by the radar, then AROME-PI, then the hours: the end of the period it is in,
   * not of the drops before it. « ces 12 prochaines heures » when it goes on; null when it is not known.
   */
  private fun rainEnd(p: PointNow, now: Long): End? {
    val until = now + 12 * 3600
    val said = HomeBoard.rainSaid(p, now)
    val at = said?.at ?: now
    // The radar may give its first step of 5 minutes from the next one.
    val run = runsOf(p, now, until).firstOrNull { it.wet && it.from <= at + 300 && it.to > at } ?: return null
    val to = minOf(run.to, knownTo(p, now, run.from))
    if (to >= until) return End(null, Lang.pick("ces 12 prochaines heures", "for the next 12 hours"))
    if (HomeBoard.rainSlots(p, now).none { it.from == to && !it.wet }) return null
    // A short rain announced: it may not have started by then.
    if (said != null && to <= said.to) return null
    val day = HomeBoard.dayWord(to, now, p.utcOffsetS, false).let { if (it.isEmpty()) "" else "$it " }
    return End(to, Lang.pick("jusqu’à $day${HomeBoard.hm(to, p.utcOffsetS)}", "until $day${HomeBoard.hm(to, p.utcOffsetS)}"))
  }

  /** The shower of AROME-PI whose amount the card gives: that of its rain, when both end together; else the amount is over its bars alone. */
  private fun toldShower(p: PointNow, now: Long, tile: HomeBoard.RainTile? = HomeBoard.rainTile(p, now), end: End? = rainEnd(p, now)): HomeBoard.Shower? =
    tile?.shower?.takeIf { end?.at == it.to }

  /** The strongest gust in words; [strong] from [Words.STRONG_GUST_KMH]. [spell]: « Rafales fortes de 14 h à 23 h », when they last; then [most] is the strongest one alone. */
  private data class Gust(val text: String, val strong: Boolean, val spell: String? = null, val most: String = text)

  /**
   * « Rafales de 78 km/h vers 17 h »: the strongest gust from now to 12 hours on, by the quarter hours and by the hours; « maintenant » for the wind of now alone.
   * Strong for more than an hour, from when to when goes first ([gustSpell]), then the strongest of that span to its end, past the 12 hours if need
   * be: the hour of the strongest one alone would read as the only one. Else an hour the quarter hours cover counts where it has a strong gust they do
   * not have in it: their curve is just under the card, and a few km/h apart would read as two gusts. Null without gusts.
   */
  private fun gustLine(p: PointNow, now: Long): Gust? {
    val fine = fineGusts(p, now)
    val fineTo = fine.lastOrNull()?.let { it.first + stepS(p) } ?: now
    val measured = p.gustKmh?.takeIf { !HomeBoard.nowcastStale(p, now) }
    val near = listOfNotNull(measured?.let { now to it }) + fine
    val spell = gustSpell(p, now, fine, measured)
    val until = spell?.second ?: (now + 12 * 3600)
    val hours =
      HomeBoard.currentHours(p, now).filter { it.gustKmh != null && it.timeUtc < until }.mapNotNull { h ->
        val v = h.gustKmh!!
        val drawn = fine.filter { it.first in h.timeUtc until h.timeUtc + 3600 }.maxOfOrNull { it.second } ?: 0.0
        if (h.timeUtc + 3600 > fineTo) maxOf(h.timeUtc, fineTo) to v
        else if (v >= Words.STRONG_GUST_KMH && (spell != null || drawn < Words.STRONG_GUST_KMH || v >= drawn + 10)) maxOf(h.timeUtc, now) to v
        else null
      }
    val peak = (near + hours).maxByOrNull { it.second } ?: return null
    val speed = Units.unbroken(Units.speed(peak.second))
    val at = if (peak.first > now) around(peak.first, p, now) else if (peak.second == measured) Lang.pick("maintenant", "now") else null
    if (spell == null) return Gust(Lang.pick("Rafales de $speed ${at ?: "prévues"}", "Gusts of $speed ${at ?: "expected"}"), peak.second >= Words.STRONG_GUST_KMH)
    val most = listOfNotNull(speed, at).joinToString(" ")
    // In one piece: the line breaks before it.
    return Gust("${spell.first} · ${most.replace(' ', NBSP)}", true, spell.first, Lang.pick("Au plus fort$NBSP: $most", "At the strongest: $most"))
  }

  private fun stepS(p: PointNow): Long = (p.shortTerm?.intervalMinutes ?: 15) * 60L

  /** The gusts of the quarter hours not past, with their time. */
  private fun fineGusts(p: PointNow, now: Long): List<Pair<Long, Double>> =
    p.shortTerm?.steps.orEmpty().filter { it.gustKmh != null && it.timeUtc + stepS(p) > now }.map { it.timeUtc to it.gustKmh!! }

  /**
   * « Rafales fortes de 14 h à 23 h », and until when the strongest one is looked for: from the first strong gust to the last, those of the hours, of the
   * quarter hours ([fine]) and of the wind [measured] now all together. Null for an hour or less, but for an hour under way.
   */
  private fun gustSpell(p: PointNow, now: Long, fine: List<Pair<Long, Double>>, measured: Double?): Pair<String, Long>? {
    val hours = HomeBoard.currentHours(p, now)
    // The wind measured is that of the instant: it gives no end.
    val more = fine.filter { it.second >= Words.STRONG_GUST_KMH }.map { it.first to it.first + stepS(p) } + listOfNotNull(measured?.takeIf { it >= Words.STRONG_GUST_KMH }?.let { now to now })
    val wind = Words.strongWind(hours, now, more) ?: return null
    if (wind.to - wind.from <= 3600 && hours.none { it.timeUtc <= now && (it.gustKmh ?: 0.0) >= Words.STRONG_GUST_KMH }) return null
    val said = Words.strongGusts(wind, now, p.utcOffsetS).removePrefix(", ").replaceFirstChar { it.uppercase() }
    return if (said.any(Char::isDigit)) said to maxOf(wind.to, now + 12 * 3600) else null
  }

  /** A bar of [near]: its left edge and its width (card px), whether it rains then, and its rate in mm/h (0 when only the kind is given). */
  data class NearBar(val left: Float, val width: Float, val wet: Boolean, val rate: Double)

  /**
   * The rain close by in one drawing: the radar by 5 minutes as far as it goes ([radarTo], card px; null without one), then the quarter
   * hours, their gusts and the rest of them ([quarter]).
   */
  data class Near(val title: String, val source: String, val quarter: Quarter, val radarTo: Float?, val bars: List<NearBar>, val amounts: List<AmountLabel>)

  /**
   * [minutes] and [quarter] in one drawing [w] wide. Null where the quarter hours or their amounts are not given: the page then draws the
   * two it has. An old copy has no radar any more, its quarter hours say when they were read.
   */
  fun near(p: PointNow, now: Long, w: Float): Near? {
    val q = quarter(p, now, w)?.takeIf { it.bars.isNotEmpty() } ?: return null
    val m = p.shortTerm!!.intervalMinutes * 60L
    val steps = p.shortTerm.steps.filter { it.timeUtc + m > now }.take(q.n)
    val t0 = steps.first().timeUtc
    val cw = w / q.n
    // By the step it falls in, as the gusts and the hours are drawn: a quarter hour missing in the answer shifts nothing.
    fun x(t: Long): Float {
      val i = steps.indexOfLast { it.timeUtc <= t }
      return if (i < 0) 0f else ((i + minOf(1f, (t - steps[i].timeUtc).toFloat() / m)) * cw).coerceIn(0f, w)
    }
    val old = HomeBoard.nowcastStale(p, now)
    val radar = if (old || HomeBoard.nowcastFirst(p, now) == null) emptyList() else HomeBoard.nowcastBars(p, now).filter { it.known && it.at + it.minutes * 60L > t0 }
    val end = radar.lastOrNull()?.let { it.at + it.minutes * 60L }
    fun bar(from: Long, to: Long, side: Float, wet: Boolean, rate: Double): NearBar? {
      val left = x(from) + side
      val width = x(to) - side - left
      return if (width >= 1f) NearBar(left, width, wet, rate) else null
    }
    val bars =
      radar.mapNotNull { bar(it.at, it.at + it.minutes * 60L, 0.75f, it.r > 0, it.r) } +
        steps.filter { end == null || it.timeUtc + m > end }.mapNotNull { bar(maxOf(it.timeUtc, end ?: it.timeUtc), it.timeUtc + m, 1.5f, HomeBoard.rainsAt(it), (it.rainMm ?: 0.0) * 3600 / m) }
    // Without the radar of Météo-France the hour is a forecast too: nothing is said of a radar.
    val seen = p.rainSoon?.let { it.halfHour || it.attribution?.contains("PIAF") == true } == true
    val radarTo = end?.takeIf { seen }?.let(::x)
    val source =
      when {
        old -> KeptRain.read(p, now)
        end == null || !seen -> ""
        else -> HomeBoard.hm(end, p.utcOffsetS).let { Lang.pick("radar jusqu’à $it, puis prévision", "radar until $it, then forecast") }
      }
    // An amount is that of the bars under it: past the radar, of its quarter hours alone. The one the card gives is not written again: over
    // the bars, it would read as that of the forecast alone.
    val told = if (end == null) null else HomeBoard.rainTile(p, now)?.let { if (it.how == null) it.shower else toldShower(p, now, it) }
    val falls = ArrayList<Fall>()
    var wetTo = 0L
    for (s in steps) {
      val from = maxOf(s.timeUtc, end ?: s.timeUtc)
      val to = s.timeUtc + m
      if (to <= from || !HomeBoard.rainsAt(s) || (told != null && from < told.to)) continue
      val mm = (s.rainMm ?: 0.0) * (to - from) / m
      val rate = (s.rainMm ?: 0.0) * 3600 / m
      val last = falls.lastOrNull()?.takeIf { wetTo == from }
      if (last == null) falls += Fall(x(from) + 1.5f, s.precipitation?.takeIf { it != "none" }, mm, rate) else falls[falls.size - 1] = last.copy(mm = last.mm + mm, rate = maxOf(last.rate, rate))
      wetTo = to
    }
    // After « grêle : », its word without the hail again.
    val hail =
      when (p.shortTerm?.hailLevel) {
        "hail" -> Lang.pick("possible", "possible")
        "small_hail" -> Lang.pick("petite, possible", "small, possible")
        else -> q.hail
      }
    return Near(q.title.substringBefore(" · "), source, q.copy(hail = hail), radarTo, bars, amountLabels(falls, w))
  }

  /** What opens at a touch under the 48 hours of a place that is not calm: the rain by periods, the sunshine of the days. */
  fun moreRain(): String = Lang.pick("Pluie, par période", "Rain, by period")

  fun moreSun(): String = Lang.pick("Soleil, par jour", "Sun, by day")

  fun moreState(open: Boolean): String = if (open) Lang.pick("ouvert", "open") else Lang.pick("fermé", "closed")

  fun gustPeak(g: GustCurve): String = Lang.pick("rafales ${Units.speed(g.peak.v)}", "gusts ${Units.speed(g.peak.v)}")

  // ----------------------------------------------------------------------------------------------- within the hour

  /** A label under the bars of the hour: its text, [role] `accent` (now), `first` (the first rain) or `plain`. */
  data class MinuteLabel(val text: String, val role: String)

  data class Minutes(val title: String, val source: String, val bars: List<HomeBoard.Bar>, val labels: List<MinuteLabel>)

  /**
   * The hour to come, a bar per step of the nowcast: its title, its source (« radar PIAF · mm/h »), the bars and the hours
   * written under them (now, the first rain when it is not right beside it, then one in two away from it). An old copy gives what it still knows of the hour,
   * and when it was read in place of its source ([KeptRain]). Null without a nowcast, or when the copy no longer says anything of the hour.
   */
  fun minutes(p: PointNow, now: Long): Minutes? {
    if (p.rainSoon != null && HomeBoard.nowcastStale(p, now)) return KeptRain.hour(p, now)?.takeIf { KeptRain.tells(p, it, now) }?.let { minutes(it, now) }?.copy(source = "${KeptRain.read(p, now)} · mm/h")
    val bars = HomeBoard.nowcastBars(p, now)
    if (bars.isEmpty() || HomeBoard.nowcastFirst(p, now) == null) return null
    val n = bars.size
    val firstWet = bars.indexOfFirst { it.r > 0 }
    // A rain that starts at the second bar leaves its hour to « now »: side by side, the two lay one over the other.
    val first = if (firstWet == 1 && n > 6) -2 else firstWet
    val half = p.rainSoon?.halfHour == true
    val src =
      when {
        half -> Lang.pick("radar prolongé par Vigie", "radar extended by Vigie")
        p.rainSoon?.attribution?.contains("PIAF") == true -> Lang.pick("radar PIAF", "PIAF radar")
        else -> "Open-Meteo"
      }
    val labels =
      bars.mapIndexed { i, b ->
        val show = i == 0 || i == first || n <= 6 || (i % 2 == 0 && abs(i - first) > 1)
        val text = if (!show) "" else if (i == 0 && (!b.known || b.at <= now)) Lang.pick("maint.", "now") else if (b.known) HomeBoard.hm(b.at, p.utcOffsetS) else ""
        MinuteLabel(text, if (i == 0) "accent" else if (i == firstWet) "first" else "plain")
      }
    val title =
      if (half) Lang.pick("Dans la demi-heure", "Next half hour")
      else Lang.pick("Dans l’heure", "Next hour")
    return Minutes(
      Lang.pick("$title · toutes les ${bars[0].minutes}${NBSP}min", "$title · every ${bars[0].minutes}${NBSP}min"),
      "$src · mm/h",
      bars,
      labels,
    )
  }

  /**
   * The height of a bar of the hour (a rate in mm/h): 3 when dry, else 36 px at a heavy rain (8 mm/h, [RainRate.HEAVY]) and by
   * the square root of the rate under and over it, 5 to 48: a moderate rain (2 mm/h) half as tall, a light one still seen.
   */
  fun minuteBar(r: Double): Float = if (r > 0) (36 * sqrt(r / RainRate.HEAVY)).coerceIn(5.0, 48.0).toFloat() else 3f

  /** The foot of the bars of the hour in their block (`MinutesBlock`), where [rainMarks] are measured from. */
  const val MINUTES_FOOT = 50f

  // ------------------------------------------------------------------------------------------------ by quarter hour

  /** A point of the gust curve: where it is drawn (card px), its value and its time. */
  data class GustPoint(val x: Float, val y: Float, val v: Double, val ts: Long)

  /**
   * The gusts of the quarter hours as a curve down to [base] px (48, or 44 when the amounts of rain are under it): its points,
   * the dashed line of the last step of the wind (75 km/h) when it is within the scale ([yTop]), the peak and where its label goes (left edge at
   * [peakLeft], or its right edge at [peakRight]; top [peakTop]), the side of the unit (« rafales km/h », on the left when
   * the peak is on the right).
   */
  data class GustCurve(
    val points: List<GustPoint>,
    val yTop: Float?,
    val peak: GustPoint,
    val peakText: String,
    val peakLeft: Float?,
    val peakRight: Float?,
    val peakTop: Float,
    val unitOnLeft: Boolean,
    val base: Float = 48f,
  )

  /** A period of the same precipitation over [n] steps from step [i0]: wet or dry, and its word when it has room. */
  data class QuarterRun(val wet: Boolean, val i0: Int, val n: Int, val text: String)

  /**
   * The bar of a quarter hour when the answer gives the amounts (vigie-api#166): where it stands (card px, its foot at 74) and
   * the rate it is coloured by in mm/h ([rate]), null for a dry quarter hour (the hollow colour).
   */
  data class QuarterBar(val left: Float, val width: Float, val top: Float, val height: Float, val rate: Double?)

  /** The amount of a rain written over its bars (« 1,2 mm », « neige · 0,4 mm »), its left edge at [x], in the class of its strongest quarter hour [rate]. */
  data class AmountLabel(val x: Float, val text: String, val rate: Double)

  data class Quarter(
    val title: String,
    val right: String,
    val n: Int,
    val gusts: GustCurve?,
    val runs: List<QuarterRun>,
    /** The hours written under the runs: (step, « 14 h »). */
    val marks: List<Pair<Int, String>>,
    /** The app's line of the hail under the runs, with its bell (G2): the word of the hail (« petite grêle », « non »), null when AROME-PI gives none. */
    val hail: String? = null,
    /** Whether the model has hail, even small: its word in orange. */
    val hailSeen: Boolean = false,
    /** The word of the visibility (« bonne », « réduite »), null when AROME-PI gives none. */
    val visibility: String? = null,
    /** With the amounts of each quarter hour: a bar each and the amount of each rain, in place of the boxes of [runs]. */
    val bars: List<QuarterBar> = emptyList(),
    val amounts: List<AmountLabel> = emptyList(),
  )

  private val HAIL = mapOf("none" to "non", "small_hail" to "petite grêle", "hail" to "grêle")
  private val HAIL_EN = mapOf("none" to "none", "small_hail" to "small hail", "hail" to "hail")
  private val VISIBILITY = mapOf("none" to "bonne", "reduced" to "réduite", "very_reduced" to "très réduite")
  private val VISIBILITY_EN = mapOf("none" to "good", "reduced" to "reduced", "very_reduced" to "very reduced")

  /**
   * AROME-PI by quarter hour until its last step (20 at most, 2 at least): the gusts and their peak, the rain, the hail and
   * the visibility over them (« grêle : non » only when there is room, from 420 px). The rain: where the answer gives the
   * amounts, a bar per quarter hour (its height by the amount, its colour by the rate) and the amount of each rain over them,
   * a label that would touch the one before left out; else the periods of rain and dry weather.
   */
  fun quarter(p: PointNow, now: Long, w: Float): Quarter? {
    val st = p.shortTerm ?: return null
    val m = st.intervalMinutes * 60L
    val steps: List<ShortStep> = st.steps.filter { it.timeUtc + m > now }.take(20)
    if (steps.size < 2) return null
    val off = p.utcOffsetS
    val n = steps.size
    val cw = w / n
    fun said(level: String?) = level != null && (level != "none" || w >= 420)
    val hailMap = Lang.pick(HAIL, HAIL_EN)
    val visMap = Lang.pick(VISIBILITY, VISIBILITY_EN)
    val right =
      listOfNotNull(
        st.hailLevel.takeIf(::said)?.let { Lang.pick("grêle$NBSP: ${hailMap[it] ?: it}", "hail: ${hailMap[it] ?: it}") },
        st.visibilityLevel.takeIf(::said)?.let { Lang.pick("visibilité$NBSP: ${visMap[it] ?: it}", "visibility: ${visMap[it] ?: it}") },
      ).joinToString(" · ")
    val title =
      Lang.pick(
        "Jusqu’à ${HomeBoard.hm(steps.last().timeUtc + m, off)} · par quart d’heure",
        "Until ${HomeBoard.hm(steps.last().timeUtc + m, off)} · quarter-hourly",
      )
    // With the amounts, the curve leaves them room under it.
    val withAmounts = steps.any { it.rainMm != null }
    val gy = if (withAmounts) 42f else 46f
    val gh = if (withAmounts) 34f else 36f
    // The gusts: a scale of 30 km/h at least, by tens, 5 km/h of room under and over.
    val gv = steps.mapNotNull { it.gustKmh }
    val gusts =
      if (gv.size < 2) null
      else {
        val lo = maxOf(0.0, floor((gv.min() - 5) / 10) * 10)
        val hi = maxOf(lo + 30, ceil((gv.max() + 5) / 10) * 10)
        fun y(v: Double) = (gy - (v - lo) / (hi - lo) * gh).toFloat()
        val pts = steps.mapIndexedNotNull { i, s -> s.gustKmh?.let { GustPoint(cw * (i + 0.5f), y(it), it, s.timeUtc) } }
        val best = pts.reduce { a, b -> if (b.v > a.v) b else a }
        GustCurve(
          points = pts,
          yTop = WindScale.STEPS.last().toDouble().let { if (lo < it && it < hi) y(it) else null },
          peak = best,
          peakText = "${Units.windFigure(best.v)} ${Lang.pick("à", "at")} ${HomeBoard.hm(best.ts, off)}",
          peakLeft = if (best.x > w - 100) null else maxOf(0f, best.x - 6),
          peakRight = if (best.x > w - 100) best.x + 6 else null,
          peakTop = if (best.y >= 22) best.y - 22 else best.y + 7,
          unitOnLeft = best.x > w / 2,
          base = gy + 2,
        )
      }
    // The periods: a box per run of the same precipitation, its word when the box is 34 px wide or more. A quarter rains by the
    // one rule of the card ([HomeBoard.rainsAt]): its kind, or 0,05 mm at least (then its word is « pluie »).
    fun wetAt(s: ShortStep) = HomeBoard.rainsAt(s)
    data class Acc(val wet: Boolean, val i0: Int, var n: Int, val kind: String?, var mm: Double)
    val acc = ArrayList<Acc>()
    steps.forEachIndexed { i, s ->
      val wet = wetAt(s)
      val last = acc.lastOrNull()
      if (last != null && last.wet == wet) {
        last.n += 1
        last.mm += s.rainMm ?: 0.0
      } else acc += Acc(wet, i, 1, if (wet) s.precipitation?.takeIf { it != "none" } else null, s.rainMm ?: 0.0)
    }
    val runs =
      if (withAmounts) emptyList()
      else
        acc.map { r ->
          val text = if (r.n * cw - 2 >= 34) (if (r.wet) kindWord(r.kind ?: "rain").lowercase(Lang.pick(Locale.FRENCH, Locale.ENGLISH)) else HomeBoard.dryWord()) else ""
          QuarterRun(r.wet, r.i0, r.n, text)
        }
    // The amounts: a bar per quarter hour, the mean of AROME-PI over the few km around the place.
    val bars =
      if (!withAmounts) emptyList()
      else
        steps.mapIndexed { i, s ->
          val v = s.rainMm ?: 0.0
          val wet = wetAt(s)
          val h = if (wet) quarterBarHeight(v) else 2f
          QuarterBar(i * cw + 1.5f, maxOf(1f, cw - 3), 74 - h, h, if (wet) v * 3600 / m else null)
        }
    val amounts =
      if (!withAmounts) emptyList()
      else amountLabels(acc.filter { it.wet }.map { r -> Fall(r.i0 * cw + 1.5f, r.kind, r.mm, bars.subList(r.i0, r.i0 + r.n).maxOf { it.rate ?: 0.0 }) }, w)
    // The hours: the first step and the full hours, three steps apart at least.
    val marks = ArrayList<Int>()
    steps.forEachIndexed { i, s ->
      if ((i == 0 || Math.floorMod(s.timeUtc + off, 3600L) < 60) && (marks.isEmpty() || i - marks.last() >= 3)) marks += i
    }
    return Quarter(
      title,
      right,
      n,
      gusts,
      runs,
      marks.map { it to HomeBoard.hm(steps[it].timeUtc, off) },
      hail = st.hailLevel?.let { hailMap[it] ?: it },
      hailSeen = st.hailLevel != null && st.hailLevel != "none",
      visibility = st.visibilityLevel?.let { visMap[it] ?: it },
      bars = bars,
      amounts = amounts,
    )
  }

  /** A rain of the quarter hours to label: where its first bar stands (card px), its kind, its amount in mm and its strongest rate in mm/h. */
  private data class Fall(val left: Float, val kind: String?, val mm: Double, val rate: Double)

  /** The amount of each rain over its first bar, its kind before it when it is no rain; one that would touch the one before is left out. */
  private fun amountLabels(falls: List<Fall>, w: Float): List<AmountLabel> {
    val out = ArrayList<AmountLabel>()
    var end = Float.NEGATIVE_INFINITY
    for (r in falls) {
      val amount = if (r.mm >= 0.05) "${HomeBoard.fmt(r.mm, if (r.mm < 10) 1 else 0)} mm" else ""
      val kind = kindWord(r.kind ?: "rain").lowercase(Lang.pick(Locale.FRENCH, Locale.ENGLISH))
      val text = if (r.kind != null && r.kind != "rain" && amount.isNotEmpty()) "$kind · $amount" else amount.ifEmpty { kind }
      val tw = text.length * 6f
      val x = r.left.coerceIn(0f, maxOf(0f, w - tw))
      if (x < end) continue
      out += AmountLabel(x, text, r.rate)
      end = x + tw + 6
    }
    return out
  }

  /** The height of the bar of a wet quarter hour (its amount in mm): 3 to 16, the root of the amount up to 2 mm. */
  fun quarterBarHeight(mm: Double): Float = (Math.round((3 + sqrt(minOf(mm, 2.0) / 2) * 13) * 10) / 10.0).toFloat()

  // ------------------------------------------------------------------------------------------------------- 48 hours

  /** One hour of the 48: day or night and its share of sun (the « Lueur »), its rain, its chance, its wind. */
  data class Hour48(val ts: Long, val day: Boolean, val sun: Double?, val mm: Double, val chance: Double?, val wind: Double?, val deg: Double?)

  data class Hours48(
    val title: String,
    val legend: String,
    val hours: List<Hour48>,
    /** Where a day starts: (hour, « Sam »). */
    val days: List<Pair<Int, String>>,
    /** The wind is written every that many hours, as the width allows. */
    val windEvery: Int,
    val hasChance: Boolean,
    val hourLabels: List<Pair<Int, String>>,
    /**
     * The sky by level (sketch A of 29/11/2026), where the answer gives the clouds by level: three rows, high on top, the
     * strength of each hour's cell ([skyAlpha]); null without them.
     */
    val sky: List<List<Float>>? = null,
    /** Under the sky, the lightning of AROME: the rank of each hour (0 none, 1 possible, 2 likely, 3 strong); null without `storms`. */
    val bolts: List<Int>? = null,
  )

  private val STORM_RANK = mapOf("possible" to 1, "likely" to 2, "strong" to 3)

  /** The highest rank of the hours of lightning that overlap [from, to): the card's `stormRankIn`. */
  fun stormRankIn(list: List<StormHour>, from: Long, to: Long): Int =
    list.fold(0) { r, h -> if (h.toUtc > from && h.toUtc - 3600 < to) maxOf(r, STORM_RANK[h.level] ?: 0) else r }

  /** The strength of a cell of the sky: 0.06 for a clear sky (or unknown), 0.86 for a covered one. */
  fun skyAlpha(pct: Double?): Float = (0.06 + (pct?.coerceIn(0.0, 100.0) ?: 0.0) / 100 * 0.8).toFloat()

  /**
   * The next 48 hours hour by hour (12 at least): the sky by level and the lightning when the answer gives them, then a column
   * per hour, the days apart, the rain, its chance, the wind.
   */
  fun hours48(p: PointNow, now: Long, w: Float): Hours48? {
    val hrs = HomeBoard.currentHours(p, now).take(48)
    if (hrs.size < 12) return null
    val off = p.utcOffsetS
    val n = hrs.size
    val cw = w / n
    val hasP = hrs.any { it.rainProbabilityPct != null }
    val hasSky = hrs.any { it.cloudLowPct != null || it.cloudMidPct != null || it.cloudHighPct != null }
    val sky = if (!hasSky) null else listOf<(HourWeather) -> Double?>({ it.cloudHighPct }, { it.cloudMidPct }, { it.cloudLowPct }).map { k -> hrs.map { skyAlpha(k(it)) } }
    val storms = p.storms?.filter { it.toUtc > now }
    val bolts = if (sky == null || storms == null) null else hrs.map { stormRankIn(storms, it.timeUtc, it.timeUtc + 3600) }
    val list =
      hrs.map { h ->
        val day = HomeBoard.isDayAt(p, h)
        Hour48(
          ts = h.timeUtc,
          day = day,
          sun = if (day) HomeBoard.sunOfHours(listOf(h)) ?: HomeBoard.sunOfCode(h.weatherCode) else null,
          mm = h.rainMm?.takeIf { it >= 0.1 } ?: 0.0,
          chance = h.rainProbabilityPct,
          wind = h.windKmh,
          deg = h.windDeg,
        )
      }
    val days = hrs.indices.filter { it > 0 && Math.floorMod(hrs[it].timeUtc + off, 86_400L) / 3600 == 0L }
      .map { it to HomeBoard.dayName(HomeBoard.localDay(hrs[it].timeUtc, off)) }
    val every = if (cw * 3 >= 30) 3 else if (cw * 4 >= 30) 4 else 6
    return Hours48(
      title = Lang.pick("$n${NBSP}h · heure par heure", "$n${NBSP}h · hour by hour"),
      legend =
        if (sky != null) Lang.pick("ciel · mm · vent", "sky · mm · wind")
        else if (hasP) Lang.pick("mm · chance de pluie · vent", "mm · rain chance · wind")
        else Lang.pick("mm · vent", "mm · wind"),
      hours = list,
      days = days,
      windEvery = every,
      hasChance = hasP,
      hourLabels =
        hrs.indices
          .filter { it % 6 == 0 }
          // « 17 h », « 17:00 » in English: the round hour written as everywhere else in the app.
          .map { it to HomeBoard.hourOnly(hrs[it].timeUtc, off) },
      sky = sky,
      bolts = bolts,
    )
  }

  // ---------------------------------------------------------------------------------------------------- the sunshine

  /** A day of the sunshine: its name (« Auj. », « Mer »), whether it is today, its hours (« 4 h ») and their [tone]. */
  data class SunDay(val name: String, val today: Boolean, val text: String, val tone: Int)

  /**
   * The hours of sunshine of the days (`daily[].sunshine_h`), on this page since 01/12/2026 (vigie-api#237): from today, 7 days
   * at most, none under 2. [SunDay.tone]: 2 golden for a day of sun (45 % of its daylight and more), 1 half-way (20 %), 0
   * grey; without the place, a share of 9 hours. In a column under 52 px, « 0,5 h » for « 30 min ».
   */
  fun sunDays(p: PointNow, now: Long, w: Float): List<SunDay>? {
    val today = HomeBoard.localDay(now, p.utcOffsetS)
    val list = p.days.mapNotNull { d -> HomeBoard.dayOf(d.date)?.takeIf { it >= today && d.sunshineH != null }?.let { it to d.sunshineH!! } }.take(7)
    if (list.size < 2) return null
    val tight = w / list.size < 52
    return list.map { (day, h) ->
      val light = HomeBoard.daylightHours(p, day)
      val k = if (light != null && light > 0) (h / light).coerceIn(0.0, 1.0) else h / 9
      SunDay(if (day == today) Lang.pick("Auj.", "Today") else HomeBoard.dayName(day), day == today, HomeBoard.sunHoursText(h, tight), if (k >= 0.45) 2 else if (k >= 0.2) 1 else 0)
    }
  }

  /** The height of a rain bar of the 48 hours (mm in the hour): 0 when dry, 3 to 44. */
  fun hour48Bar(mm: Double): Float = if (mm > 0) maxOf(3.0, minOf(mm, 2.0) / 2 * 44).toFloat() else 0f

  /** The y of a chance of rain on the dashed curve (40 at 0 %, 8 at 100 %). */
  fun chanceY(pct: Double): Float = (40 - pct / 100 * 32).toFloat()

  // -------------------------------------------------------------------------------------------------------- chances

  /** A row of the chances: its label, its [tone] (`rain`, `orange`, `red`, `yellow`, `t2`) and a chance per window. */
  data class ChanceRow(val label: String, val tone: String, val values: List<Double?>)

  data class Chances(val title: String, val source: String, val labelWidth: Float, val hours: List<String>, val rows: List<ChanceRow>, val area: String)

  private class RowSpec(val key: String, val label: String, val tone: String, val always: Boolean)

  /** 30 and 50 knots, the thresholds of the ensembles, in km/h. */
  private const val KT30 = 55.56
  private const val KT50 = 92.6

  private val ROWS
    get() = listOf(
      RowSpec("rain_1mm_pct", "Pluie ≥${NBSP}1${NBSP}mm", "rain", true),
      RowSpec("gust_30kt_pct", "Rafales ≥${NBSP}${Units.windFigure(KT30)}", "orange", true),
      RowSpec("gust_50kt_pct", "Rafales ≥${NBSP}${Units.windFigure(KT50)}", "red", false),
      RowSpec("storm_pct", "Orage", "yellow", true),
      RowSpec("snow_1mm_pct", "Neige ≥${NBSP}1${NBSP}mm", "t2", false),
      RowSpec("hail_pct", "Grêle", "t2", false),
    )

  private val ROWS_EN
    get() = listOf(
      RowSpec("rain_1mm_pct", "Rain ≥${NBSP}1${NBSP}mm", "rain", true),
      RowSpec("gust_30kt_pct", "Gusts ≥${NBSP}${Units.windFigure(KT30)}", "orange", true),
      RowSpec("gust_50kt_pct", "Gusts ≥${NBSP}${Units.windFigure(KT50)}", "red", false),
      RowSpec("storm_pct", "Storm", "yellow", true),
      RowSpec("snow_1mm_pct", "Snow ≥${NBSP}1${NBSP}mm", "t2", false),
      RowSpec("hail_pct", "Hail", "t2", false),
    )

  /**
   * The chances per window of the ensembles (PE-AROME), as many windows as the width holds (4 to 16, 34 px each): rain of
   * 1 mm or more, gusts of 56 km/h (30 kt) or more and thunderstorms always; gusts of 93 km/h (50 kt), snow and hail when a
   * window has some. Each window is named by its end. The labels have 84 px, 104 on a [wide] page.
   *
   * [Chances.area]: these chances are not the place's own. Météo-France spreads them over the land around (measured on the maps of
   * 25 to 27/12/2026: a bell of 13 km, 9 parts in 10 of it within 27 km): at Gourette, gusts of 56 km/h at 80 % from ridges
   * 12 km away, where the forecast of the place stayed under 40.
   */
  fun chances(p: PointNow, now: Long, w: Float, wide: Boolean = false): Chances? {
    val pr = p.probabilities ?: return null
    val all = pr.windows.filter { it.toUtc > now }
    if (all.isEmpty()) return null
    val lab = if (wide) 104f else 84f
    val win = all.take(floor((w - lab) / 34).toInt().coerceIn(4, 16))
    val rows =
      Lang.pick(ROWS, ROWS_EN).filter { r -> win.any { it.pct[r.key] != null } && (r.always || win.any { (it.pct[r.key] ?: 0.0) > 0 }) }
        .map { r -> ChanceRow(r.label, r.tone, win.map { it.pct[r.key] }) }
    val title = Lang.pick("Risque à 25${NBSP}km · par ${pr.windowHours ?: 3}${NBSP}h", "Risk within 25${NBSP}km · per ${pr.windowHours ?: 3}${NBSP}h")
    return Chances(title, Lang.pick("fin du créneau · %", "end of window · %"), lab, win.map { HomeBoard.hourOnly(it.toUtc, p.utcOffsetS) }, rows, chancesArea())
  }

  /** What the chances are the chances of, under them. */
  private fun chancesArea(): String =
    Lang.pick(
      "Chances dans un rayon de 25${NBSP}km, pas pour ce lieu seul.",
      "Chances within 25${NBSP}km, not for this place alone.",
    )

  /** The alpha of a cell of the chances: 0.08 at 0 %, 0.9 at 100 %. */
  fun chanceAlpha(v: Double): Float = (0.08 + v.coerceIn(0.0, 100.0) / 100 * 0.82).toFloat()

  // -------------------------------------------------------------------------------------------------------- credits

  private val PROVIDERS =
    listOf(
      "Météo-France", "Vigicrues", "VigiEau", "MeteoAlarm", "Open-Meteo", "Copernicus", "SLF", "Avalanche.report", "FES2022", "REFMAR", "EOT20",
      "OpenStreetMap", "USGS", "EMSC", "NOAA", "ECMWF", "DWD",
    )

  /** The notice of the clouds seen by Meteosat, as the API gives it with its year, and what its brackets hold (address, licence). */
  private val CLOUD_IMAGE = Regex("""(Contains modified EUMETSAT Meteosat Cloud Mask \d{4}) \((?:https://)?([^)]+)\)""")

  /**
   * « Nuages : « Contains modified EUMETSAT Meteosat Cloud Mask 2026 » (view.eumetsat.int, CC BY 4.0) »: the words EUMETSAT asks for,
   * under the pages that show the sky of a place, from the [attribution] of its weather. Null where the API used no image: it gives
   * the credit only where the image counted.
   */
  fun cloudCredit(attribution: String?): String? {
    val (notice, terms) = CLOUD_IMAGE.find(attribution.orEmpty())?.destructured ?: return null
    return Lang.pick("Nuages$NBSP: «$NBSP$notice$NBSP» ($terms)", "Clouds: $notice ($terms)")
  }

  /** Who the values are from, in the folded line of the foot of the page (« Données : Météo-France, Open-Meteo »); null when no name is known. */
  fun providers(p: PointNow): String? = providerNames(p).ifEmpty { null }?.joinToString(", ")?.let { Lang.pick("Données$NBSP: $it", "Data: $it") }

  /** Whether the foot of the Détails names who gives the weather of the place: else its own credit stays under the page (a source of last resort, by its own name). */
  fun namesWeather(p: PointNow): Boolean = providerNames(p).any { it in p.provider.orEmpty() }

  private fun providerNames(p: PointNow): List<String> {
    val text = listOfNotNull(p.rainSoon?.attribution, p.shortTerm?.attribution, p.probabilities?.attribution, p.weatherAttribution).joinToString(" ")
    return PROVIDERS.filter { text.contains(it) }
  }

  /** The foot of the page unfolded: who the values are from, and the models (« Données : Météo-France, … (PIAF, AROME-PI de 13 h) · … »). */
  fun credits(p: PointNow): String? {
    val names = providerNames(p)
    val models =
      listOfNotNull(
        Lang.pick("radar prolongé par Vigie", "radar extended by Vigie").takeIf { p.rainSoon?.halfHour == true },
        "PIAF".takeIf { p.rainSoon?.attribution?.contains("PIAF") == true },
        p.shortTerm?.takeIf { it.steps.isNotEmpty() }?.let { st ->
          val run = st.runUtc?.let { HomeBoard.hm(it, p.utcOffsetS) } ?: return@let "AROME-PI"
          Lang.pick("AROME-PI de $run", "AROME-PI of $run")
        },
        p.probabilities?.takeIf { it.windows.isNotEmpty() }?.let { pr -> pr.members?.let { Lang.pick("$it scénarios PE-AROME", "$it PE-AROME scenarios") } ?: "PE-AROME" },
        // The ⚡ of the 48 hours, where they are those of the model of Météo-France.
        Lang.pick("éclairs AROME", "AROME lightning").takeIf { p.storms.orEmpty().isNotEmpty() },
      )
    val extra = if (models.isEmpty()) "" else " (${models.joinToString(", ")})"
    if (names.isEmpty()) return extra.trim().ifEmpty { null }
    return Lang.pick(
      "Données$NBSP: ${names.joinToString(", ")}$extra · relayées par Vigie",
      "Data: ${names.joinToString(", ")}$extra · relayed by Vigie",
    )
  }

  /** Pure view words for [DetailsBoardView] (tested on the JVM). */
  /** The dashed levels of a heavy and a moderate rain over the bars of the hour ([minuteBar]), at 8 and 2 mm/h: 14 and 32 px. */
  fun rainMarks(): List<Pair<Float, String>> =
    listOf(
      MINUTES_FOOT - minuteBar(RainRate.HEAVY) to Lang.pick("forte", "heavy"),
      MINUTES_FOOT - minuteBar(RainRate.MODERATE) to Lang.pick("modérée", "moderate"),
    )
  fun gustsUnitLabel(): String = Lang.pick("rafales ${Units.windUnit()}", "gusts ${Units.windUnit()}")

  /** Before the bells of the [n] alerts already set, on the card of a calm place. */
  fun alertsSet(n: Int): String = if (n > 1) Lang.pick("Alertes réglées$NBSP:", "Alerts set:") else Lang.pick("Alerte réglée$NBSP:", "Alert set:")
  fun gustsWord(): String = Lang.pick("rafales", "gusts")
  fun gustsBellLabel(on: Boolean): String = if (on) Lang.pick("Rafales : alerte réglée", "Gusts: alert set") else Lang.pick("Me prévenir des rafales", "Alert me for gusts")
  fun hailPrefix(hasValue: Boolean): String = if (hasValue) Lang.pick("grêle$NBSP: ", "hail: ") else Lang.pick("grêle", "hail")
  fun hailBellLabel(on: Boolean): String = if (on) Lang.pick("Grêle : alerte réglée", "Hail: alert set") else Lang.pick("Me prévenir de la grêle", "Alert me for hail")
  fun visibilitySuffix(v: String): String = Lang.pick("· visibilité$NBSP: $v", "· visibility: $v")
  fun skyLegend(): String = Lang.pick("nuages hauts · moyens · bas", "clouds high · mid · low")
  fun boltsLegend(): String = Lang.pick("⚡ éclairs", "⚡ lightning")
  fun sunDaysTitle(): String = Lang.pick("Soleil · heures par jour", "Sun · hours per day")
  fun chanceLabel(): String = Lang.pick("chance", "chance")
}
