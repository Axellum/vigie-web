package fr.auxfilsdesidees.vigie.widget

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.RainRate
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.KeptRain
import kotlin.math.roundToInt

/**
 * What the rain-first widget (« Vigie · Ligne Express ») says, page by page, before any drawing: the hour of the next rain
 * written large, readable from afar in one cell of the home screen (the owner's choice of 2026-12-22 between three sketches),
 * then the hours, the days and the shortcuts. Every hour and every rate comes from the app's own rules ([HomeBoard]), so
 * the widget and the app never say two things. Pure: tested on the JVM.
 */
object RainFirst {
  /** A word written under the bars, centred on [at] (0 the left of the bars, 1 their right). */
  data class Mark(val text: String, val at: Float)

  /** A part of a bar, 0 its start and 1 its end. */
  data class Part(val from: Float, val to: Float) {
    /**
     * Where it is drawn in a bar [wide] dp wide: never too thin to be seen, nor a sliver short of an end. A rain of the last ten
     * minutes of an hour once filled the bar of that hour, under « maint. », while the widget said it was dry.
     */
    fun on(wide: Float): Part {
      val a = if (from < SLIVER) 0f else from
      val b = if (to > 1 - SLIVER) 1f else to
      val w = maxOf((b - a) * wide, minOf(wide, maxOf(wide * THIN, 3.5f)))
      val left = minOf(a * wide, wide - w)
      return Part(left, left + w)
    }

    private companion object {
      const val SLIVER = 0.15f
      const val THIN = 0.4f
    }
  }

  /** A piece of a bar as it is drawn, in dp from its left. */
  data class Piece(val from: Float, val to: Float, val wet: Boolean)

  /**
   * What a bar [wide] dp wide is drawn of: the [parts] of it where it rains, and the dry minutes around them where they are wide
   * enough to be seen. Two rains too near each other to be told apart on so thin a bar are one. No part known: rain all over it.
   */
  fun pieces(parts: List<Part>, wide: Float): List<Piece> {
    val rains = ArrayList<Part>()
    for (p in parts.map { it.on(wide) }) {
      val last = rains.lastOrNull()
      if (last != null && p.from - last.to < GAP) rains[rains.lastIndex] = Part(last.from, maxOf(last.to, p.to)) else rains += p
    }
    if (rains.isEmpty()) return listOf(Piece(0f, wide, true))
    val out = ArrayList<Piece>()
    fun dry(from: Float, to: Float) {
      if (to - from >= DOT) out += Piece(from, to, false)
    }
    rains.forEachIndexed { i, r ->
      dry(if (i == 0) 0f else rains[i - 1].to + GAP, r.from - GAP)
      out += Piece(r.from, r.to, true)
    }
    dry(rains.last().to + GAP, wide)
    return out
  }

  private const val GAP = 2f
  private const val DOT = 3f

  /** The warning in force: its level (`YELLOW`, `ORANGE`, `RED`), its words (« Pluie jaune ») and its [hazard] alone (« Pluie »). */
  data class Warning(val level: String, val words: String, val hazard: String = words) {
    /** Orange and red are written in full wherever there is room; a yellow one beside a rain is its triangle alone. */
    val high: Boolean get() = level == "ORANGE" || level == "RED"
  }

  /**
   * One thing said large: [lead] (« Pluie vers »), [big] (« 15 h 55 »), [tail] (« ± 15 min »). [notes] stand beside it when
   * the widget is two rows tall. [bars] (mm/h, 0 dry) and [marks] are the rain drawn under it, none when nothing is known.
   */
  data class Headline(
    val lead: String,
    val big: String,
    val tail: String = "",
    val notes: List<String> = emptyList(),
    val bars: List<Double> = emptyList(),
    val marks: List<Mark> = emptyList(),
    val wet: Boolean = false,
    val tone: String = "neutral",
    val tap: WidgetFlash.Item? = null,
    /** [big] is not whole without [tail] (« demain » « vers 9 h »): nothing may be written in its place. */
    val needsTail: Boolean = false,
    /** [lead] said shorter, for one cell of the home screen, where the bars under it say the rest. */
    val short: String = lead,
    /** When [big] is over (epoch seconds): from then on the widget must be drawn again. Null when nothing in it ends. */
    val turns: Long? = null,
    /** Where it rains in each bar, for [bars] of an hour or more: two showers of the same hour are two parts. None, the whole bar. */
    val parts: List<List<Part>> = emptyList(),
  ) {
    /** What a screen reader says of it. */
    val spoken: String get() = listOf("$lead $big".trim(), tail).filter { it.isNotBlank() }.joinToString(", ")
  }

  sealed interface Page {
    /** The rain of the hour, always there. */
    data class Rain(val headline: Headline) : Page

    /** A warning, a route about to leave or strong gusts, said the same way. */
    data class Notice(val headline: Headline) : Page

    /** The weather now alone, on a widget one cell wide. */
    data object Now : Page

    data object Hours : Page

    data object Days : Page

    data object Shortcuts : Page
  }

  /** How many cells wide a widget is drawn for: under [TWO_CELLS_FROM] dp one, under [WIDE_FROM] two. */
  enum class Width { One, Two, Wide }

  const val TWO_CELLS_FROM = 130f
  const val WIDE_FROM = 250f

  fun width(w: Float): Width = if (w < TWO_CELLS_FROM) Width.One else if (w < WIDE_FROM) Width.Two else Width.Wide

  /** From this height (dp) a widget has the room of two rows; from [STACK_FROM] a page holds two blocks. */
  const val TALL_FROM = 150f
  const val STACK_FROM = 290f

  fun warning(v: BoardWidget.View): Warning? {
    val level = v.warnings.level ?: return null
    val hazard = v.warnings.detail.split(" · ").map { it.trim() }.firstOrNull { it.isNotEmpty() }
    return BoardWidget.pill(v.warnings)?.let { Warning(level, it, hazard ?: it) }
  }

  // ------------------------------------------------------------------------------------------------------ the rain

  /** Two spells of rain this close (s) are one: a single dry step of five minutes does not end a shower. */
  private const val SPELL_GAP_S = 5 * 60L

  private const val NBSP = '\u00A0'

  /** The rain page's words and bars at the instant the widget is drawn for. */
  fun rain(v: BoardWidget.View): Headline {
    val p = v.point
    val now = v.now
    val first = HomeBoard.nowcastFirst(p, now)
    // Read too long ago, or a copy the server itself kept from before: the rain it still knows of, and when it was read.
    if (v.age != null || (first != null && HomeBoard.nowcastStale(p, now))) {
      val kept = KeptRain.hour(p, now) ?: return unread(v)
      return headline(kept, now).let { l ->
        val read = KeptRain.read(p, now)
        // A dry hour is said until the end of its nowcast, then the copy is out of date; the bars still say the next rain.
        val until = KeptRain.dryUntil(p, now)
        if (!KeptRain.tells(p, kept, now) && !l.wet) return unread(v).copy(bars = l.bars, parts = l.parts, marks = l.marks)
        // Nobody measured the rain an old copy has now: it is only expected, and no end is said for it.
        if (l.wet && HomeBoard.nowcastFirst(kept, now).let { it == null || it == 0 }) {
          val what = if (snowAt(kept, now, now)) Lang.pick("Neige", "Snow") else Lang.pick("Pluie", "Rain")
          return l.copy(lead = what, big = Lang.pick("prévue", "expected"), tail = read, notes = listOf(read), needsTail = true, short = what)
        }
        if (until != null && KeptRain.startsAfterNowcast(p, kept, now)) return l.copy(lead = Lang.pick("Au sec jusque vers", "Dry until around"), big = hm(until, p), tail = read, notes = listOf(read), needsTail = true, short = Lang.pick("Sec jusqu’à", "Dry until"), turns = until)
        // « demain » is not whole without « vers 9 h ».
        val tail = if (l.needsTail) "${l.tail.substringBefore(", ")} · $read" else read
        l.copy(tail = tail, notes = listOf(tail), needsTail = true)
      }
    }
    return headline(p, now)
  }

  private fun headline(p: PointNow, now: Long): Headline {
    val first = HomeBoard.nowcastFirst(p, now)
    val hour = HomeBoard.nowcastBars(p, now)
    // The radar's own hour when it sees a rain in it; without a radar (outside France) or after a dry hour, the forecast.
    return if (first != null && first >= 0 && hour.isNotEmpty()) wetHour(p, now, hour, first == 0) else ahead(p, now, hour)
  }

  private fun unread(v: BoardWidget.View): Headline =
    Headline(Lang.pick("Pluie de l’heure", "Rain of the hour"), Lang.pick("pas à jour", "out of date"), KeptRain.read(v.point, v.now), tap = tap(false), needsTail = true, short = Lang.pick("Pluie", "Rain"))

  /** How old an old copy is, for one cell of the home screen (« il y a 2 h »); null while it is not old. */
  fun ago(v: BoardWidget.View): String? {
    if (v.age == null) return null
    val s = v.now - v.point.serverUtc
    val (n, fr, en) = if (s < 3600) Triple(s / 60, "min", "min") else if (s < 48 * 3600) Triple(s / 3600, "h", "h") else Triple(s / 86_400, "j", "d")
    return Lang.pick("il y a $n$NBSP$fr", "$n$NBSP$en ago")
  }

  private fun tap(wet: Boolean) =
    WidgetFlash.Item(WidgetFlash.Kind.RainSoon, "", tone = if (wet) "rain" else "neutral", tap = WidgetFlash.Tap.RainDetails)

  private fun hm(ts: Long, p: PointNow) = HomeBoard.hm(ts, p.utcOffsetS)

  private fun snowAt(p: PointNow, now: Long, ts: Long) = HomeBoard.kindAt(p, now, ts) in HomeBoard.SNOWY

  /** Rain in the nowcast: when it comes, or until when it lasts once it rains ([raining]). */
  private fun wetHour(p: PointNow, now: Long, hour: List<HomeBoard.Bar>, raining: Boolean): Headline {
    val end = hour.last().let { it.at + it.minutes * 60L }
    // Measured by the radar while the late steps are still dry: it rains from now.
    val firstWet = hour.indexOfFirst { it.r > 0 }.let { if (raining || it < 0) 0 else it }
    // The rain announced is the one of the app's tile: its first step strong enough, never the drops before it.
    val said = if (raining) null else HomeBoard.rainSaid(p, now)
    val main = said?.let { s -> hour.indexOfFirst { it.at == s.at } }?.takeIf { it >= 0 } ?: firstWet
    val start = if (raining) now else maxOf(now, hour[main].at)
    var stop = hour[main].at + hour[main].minutes * 60L
    for (b in hour.drop(main + 1)) if (b.r > 0 && b.at - stop <= SPELL_GAP_S) stop = b.at + b.minutes * 60L
    val open = stop >= end
    val snow = snowAt(p, now, start)
    val what = if (snow) Lang.pick("Neige", "Snow") else Lang.pick("Pluie", "Rain")
    val from = hour.first().at
    val span = (end - from).toFloat()
    val mid = hour[hour.size / 2]
    val marks = listOf(Mark(Lang.pick("maint.", "now"), 0f), Mark(hm(mid.at, p), (mid.at + mid.minutes * 30L - from) / span), Mark(hm(end, p), 1f))
    if (raining && stop <= from + hour.first().minutes * 60L && unseen(p, now)) {
      // Measured by the radar where the steps are dry: when it ends is not known, and no end is made up.
      val said = HomeBoard.intensity(p.rainSoon?.radarRate ?: 0.0).let { Lang.pick("$it, vue au radar", "$it, seen by the radar") }
      return Headline(what, Lang.pick("en cours", "now"), said, listOf(said), hour.map { it.r }, marks, wet = true, tone = "rain", tap = tap(true), turns = p.rainSoon?.radarUtc?.let { it + RainNowcast.MEASURED_FOR_S + 1 })
    }
    // What is shown is over when the first wet step starts.
    val begins = maxOf(now, hour[firstWet].at)
    if (said?.light == true)
      return Headline(
        if (snow) Lang.pick("Quelques flocons", "A few flakes") else Lang.pick("Quelques gouttes", "A few drops"),
        Lang.pick("possibles", "possible"),
        Lang.pick("dans l’heure", "within the hour"),
        bars = hour.map { it.r },
        marks = marks,
        wet = true,
        tone = "rain",
        tap = tap(true),
        short = if (snow) Lang.pick("Flocons", "Flakes") else Lang.pick("Gouttes", "Drops"),
        turns = begins,
      )
    val peak = hour.filter { (raining || it.at >= start) && it.at < stop }.maxByOrNull { it.r }?.takeIf { it.r > 0 }
    val strength = peak?.let { HomeBoard.intensity(it.r) }
    val peakNote =
      when {
        peak == null || strength == null -> null
        RainRate.level(peak.r) == RainRate.Level.Light || peak.at <= now || said?.marginMin != null -> if (snow) Lang.pick("neige $strength", "$strength snow") else Lang.pick("pluie $strength", "$strength rain")
        else -> Lang.pick("$strength à ${hm(peak.at, p)}", "$strength at ${hm(peak.at, p)}")
      }
    val endNote = if (open) Lang.pick("encore à ${hm(end, p)}", "still at ${hm(end, p)}") else Lang.pick("finie à ${hm(stop, p)}", "over by ${hm(stop, p)}")
    val (lead, big, tail) =
      when {
        // How far from that hour it is likely to start; its end is not said, the nowcast does not know it.
        said?.marginMin != null -> Triple(Lang.pick("$what vers", "$what around"), hm(start, p), "±${NBSP}${said.marginMin}${NBSP}min")
        !raining -> Triple(Lang.pick("$what vers", "$what around"), hm(start, p), if (open) endNote else Lang.pick("jusqu’à ${hm(stop, p)}", "until ${hm(stop, p)}"))
        open -> Triple(Lang.pick("$what encore à", "$what still at"), hm(end, p), peakNote.orEmpty())
        else -> Triple(Lang.pick("$what jusqu’à", "$what until"), hm(stop, p), peakNote.orEmpty())
      }
    val short = if (!raining) lead else if (open) Lang.pick("Encore à", "Still at") else Lang.pick("Finie à", "Over at")
    return Headline(
      lead,
      big,
      tail,
      notes = if (raining) listOfNotNull(peakNote) else listOfNotNull(tail.takeIf { said?.marginMin != null }, peakNote, endNote.takeIf { said?.marginMin == null }),
      bars = hour.map { it.r },
      marks = marks,
      wet = true,
      tone = "rain",
      tap = tap(true),
      short = short,
      turns = if (!raining) begins else stop.takeIf { !open },
    )
  }

  /** Whether the radar measures a rain now that the step under way of the nowcast does not have ([RainNowcast.measuredNow]). */
  private fun unseen(p: PointNow, now: Long): Boolean {
    val rn = p.rainSoon?.takeIf { it.measuredNow(now) == true } ?: return false
    return HomeBoard.nowcastBars(p.copy(rainSoon = rn.copy(wetNow = null)), now).firstOrNull()?.r == 0.0
  }

  /** The bars after a dry hour: twelve, of one hour each, or of more ([AHEAD_STEPS], in hours) when the rain comes later. */
  private const val AHEAD = 12
  private val AHEAD_STEPS = listOf(1, 3, 6, 12)

  /** After a dry hour, or where no radar sees: the next rain of the forecast, or how long it stays dry. */
  private fun ahead(p: PointNow, now: Long, hour: List<HomeBoard.Bar>): Headline {
    val slots = HomeBoard.rainSlots(p, now)
    val half = p.rainSoon?.halfHour == true
    val known = slots.lastOrNull()?.to ?: now
    val next = slots.firstOrNull { it.wet }
    val radarEnd = hour.lastOrNull()?.let { it.at + it.minutes * 60L }
    // No amount, and yet rain likelier than not: the dry spell ends there.
    val likely = HomeBoard.likelyRain(p, now, now, next?.let { maxOf(it.from, now) } ?: known)
    if (next == null && likely == null && known <= maxOf(now + 3600, radarEnd ?: now)) {
      return if (hour.isEmpty()) Headline(Lang.pick("Pluie à venir", "Rain ahead"), Lang.pick("inconnue", "unknown"), tap = tap(false), short = Lang.pick("Pluie", "Rain"))
      else Headline(Lang.pick("Au sec pendant", "Dry for"), if (half) "30${NBSP}min" else "1${NBSP}h", Lang.pick("au moins", "at least"), bars = hour.map { it.r }, tap = tap(false), short = Lang.pick("Sec pendant", "Dry for"))
    }
    val at = likely?.from ?: next?.let { maxOf(it.from, now) } ?: known
    val ends = next != null || likely != null
    val snow = likely == null && next != null && snowAt(p, now, at)
    val step = 3600L * (AHEAD_STEPS.firstOrNull { ends && at - now < (AHEAD - 2) * 3600L * it } ?: if (!ends) 3 else AHEAD_STEPS.last())
    val from = Math.floorDiv(now, 3600L) * 3600L
    val wet = (0 until AHEAD).map { i -> (from + i * step).let { a -> slots.filter { it.wet && it.from < a + step && it.to > a } } }
    // A wet slot without a rate rains at least at the first class.
    val bars = wet.map { of -> of.maxOfOrNull { maxOf(it.r ?: 0.0, 0.1) } ?: 0.0 }
    val parts =
      wet.mapIndexed { i, of ->
        val a = from + i * step
        val runs = ArrayList<LongRange>()
        for (s in of) if (runs.isNotEmpty() && runs.last().last == s.from) runs[runs.lastIndex] = runs.last().first..s.to else runs += s.from..s.to
        // A rain under way fills its bar from the start: the minutes gone by are no dry spell to come.
        runs.map { Part(if (it.first <= now) 0f else maxOf(0f, (it.first - a) / step.toFloat()), minOf(1f, (it.last - a) / step.toFloat())) }
      }
    // The day of the rain in one word, never « après-demain », too long to be written large.
    val away = HomeBoard.localDay(at, p.utcOffsetS) - HomeBoard.localDay(now, p.utcOffsetS)
    val day = if (away < 2) HomeBoard.dayWord(at, now, p.utcOffsetS, false) else Words.dayName(HomeBoard.localDay(at, p.utcOffsetS))
    val lead: String
    val short: String
    var turns: Long? = null
    val big: String
    val tail: String
    var needsTail = false
    if (likely != null && at <= now) {
      // Likely from now on, where no radar sees: how likely, and until when.
      lead = Lang.pick("Pluie possible", "Rain possible")
      short = Lang.pick("Pluie", "Rain")
      big = "${likely.pct.roundToInt()}$NBSP%"
      turns = likely.to
      val then = if (snowAt(p, now, likely.to)) Lang.pick("puis neige", "then snow") else Lang.pick("puis pluie", "then rain")
      tail =
        if (next?.from == likely.to) Lang.pick("$then vers ${hm(likely.to, p)}", "$then around ${hm(likely.to, p)}")
        else Lang.pick("jusqu’à ${hm(likely.to, p)}", "until ${hm(likely.to, p)}")
    } else if (next != null && at <= now) {
      // Rain now by the forecast alone (no radar here): until when, never to the minute; still there where the forecast ends.
      val stop = slots.dropWhile { !it.wet }.takeWhile { it.wet }.last().to
      val open = stop >= known
      val later = HomeBoard.dayWord(stop, now, p.utcOffsetS, false)
      val what = if (snow) Lang.pick("Neige", "Snow") else Lang.pick("Pluie", "Rain")
      lead = if (open) Lang.pick("$what encore vers", "$what still around") else Lang.pick("$what jusque vers", "$what until around")
      short = if (open) Lang.pick("Encore vers", "Still around") else Lang.pick("Finie vers", "Over around")
      big = hm(stop, p)
      turns = stop.takeIf { !open }
      needsTail = later.isNotEmpty()
      tail = later.ifEmpty { Lang.pick("selon la prévision", "by the forecast") }
    } else if (!ends) {
      // No rain as far as the forecast goes: how long that is, not a day one would take for the day of a rain.
      val hours = (known - now) / 3600
      val days = (hours + 2) / 24
      lead = Lang.pick("Au sec pendant", "Dry for")
      short = Lang.pick("Sec pendant", "Dry for")
      big = if (days >= 2) Lang.pick("$days${NBSP}jours", "$days${NBSP}days") else "$hours${NBSP}h"
      tail = Lang.pick("selon la prévision", "by the forecast")
    } else {
      // Where the radar's hour stops, a rain of the forecast already under way has no known start.
      lead = if (at == radarEnd && day.isEmpty()) Lang.pick("Au sec jusque vers", "Dry until around") else Lang.pick("Au sec jusqu’à", "Dry until")
      short = Lang.pick("Sec jusqu’à", "Dry until")
      big = day.ifEmpty { hm(at, p) }
      turns = at
      needsTail = day.isNotEmpty()
      val then = if (likely != null) Lang.pick("puis pluie possible", "then rain possible") else after(p, at, snow)
      // Beside its hour, no room for « puis ».
      val beside = if (likely != null) Lang.pick("pluie possible", "rain possible") else then
      tail = if (day.isEmpty()) then else Lang.pick("vers ${hm(at, p)}, $beside", "around ${hm(at, p)}, $beside")
    }
    return Headline(lead, big, tail, bars = bars, parts = parts, marks = aheadMarks(p, now, from, step), wet = likely == null && next != null && at <= now, tone = if (ends && at <= now) "rain" else "neutral", tap = tap(false), needsTail = needsTail, short = short, turns = turns)
  }

  /** What comes at [ts] after a dry spell: « puis averses », « puis pluie », « puis neige », « puis orages ». */
  private fun after(p: PointNow, ts: Long, snow: Boolean): String {
    val code = p.hours.lastOrNull { it.timeUtc <= ts }?.weatherCode
    return when {
      snow -> Lang.pick("puis neige", "then snow")
      code != null && code >= 95 -> Lang.pick("puis orages", "then storms")
      code in 80..82 -> Lang.pick("puis averses", "then showers")
      else -> Lang.pick("puis pluie", "then rain")
    }
  }

  private fun aheadMarks(p: PointNow, now: Long, from: Long, step: Long): List<Mark> {
    val span = AHEAD * step
    val out = arrayListOf(Mark(Lang.pick("maint.", "now"), 0f))
    if (step == 3600L) {
      for (i in listOf(4, 8)) out += Mark(HomeBoard.hourOnly(from + i * step, p.utcOffsetS), (i + 0.5f) / AHEAD)
      out += Mark(HomeBoard.hourOnly(from + span, p.utcOffsetS), 1f)
    } else {
      // By more than an hour the days are what one looks for: each at its midday.
      for (d in 1..6) {
        val day = HomeBoard.localDay(now, p.utcOffsetS) + d
        val at = (day * 86_400L - p.utcOffsetS + 43_200L - from).toFloat() / span
        if (at in 0.2f..0.95f) out += Mark(if (d == 1) Lang.pick("demain", "tomorrow") else HomeBoard.dayName(day), at)
      }
    }
    return out
  }

  // --------------------------------------------------------------------------------------------------- the notices

  /** What else deserves a page of its own: an orange or red warning, a route about to leave, strong gusts or the season. */
  fun notices(v: BoardWidget.View, route: Pair<SavedRoute, RouteSchedule>?, french: Boolean = !Lang.en): List<Headline> {
    val out = ArrayList<Headline>()
    val warning = warning(v)
    if (warning?.high == true) {
      val item = WidgetFlash.pick(v, null, french)
      out += Headline(v.warnings.title, warning.hazard, (v.warnings.ago ?: v.warnings.until).orEmpty(), tone = item.tone, tap = item)
    }
    if (route != null) {
      val item = WidgetFlash.route(route, french)
      out += Headline(if (french) "Départ à" else "Leaving at", departure(route.second.departureLocalTime, french), item.title, tone = item.tone, tap = item, turns = RouteStore.departureUtc(route.second, v.now)?.let { it + 1 })
    }
    WidgetFlash.gustsOrSeason(v, french)?.let { item ->
      val (lead, big) = item.title.split(" · ", limit = 2).let { if (it.size == 2) it[0] to it[1] else firstWord(item.title) }
      out += Headline(lead, big, item.detail.orEmpty(), tone = item.tone, tap = item)
    }
    return out
  }

  /** When something written large on one of the pages is over ([Headline.turns]): the widget is drawn again then. */
  fun turns(v: BoardWidget.View, route: Pair<SavedRoute, RouteSchedule>?): List<Long> = (listOf(rain(v)) + notices(v, route)).mapNotNull { it.turns }

  /** « Rafales 75 km/h » → « Rafales » and « 75 km/h ». */
  private fun firstWord(s: String): Pair<String, String> = s.indexOf(' ').let { if (it < 0) "" to s else s.take(it) to s.drop(it + 1) }

  /** « 08:05 » as the app writes an hour (« 8 h 05 »). */
  private fun departure(hhmm: String, french: Boolean): String {
    val (h, m) = hhmm.split(':').mapNotNull { it.toIntOrNull() }.takeIf { it.size >= 2 } ?: return hhmm
    return if (!french) hhmm else if (m == 0) "$h${NBSP}h" else "$h${NBSP}h${NBSP}${m.toString().padStart(2, '0')}"
  }

  // ------------------------------------------------------------------------------------------------------ the pages

  /**
   * The pages of a widget [width] cells wide, in the order the finger finds them. The rain comes first; a route about to leave
   * comes before a dry hour. [stacked]: the hours already stand under the rain ([RainFirst.stacked]). [shortcuts]: how many are chosen.
   */
  fun pages(v: BoardWidget.View, width: Width, stacked: Boolean, route: Pair<SavedRoute, RouteSchedule>?, shortcuts: Int, french: Boolean = !Lang.en): List<Page> {
    val rain = Page.Rain(rain(v))
    val notices = notices(v, route, french).map { Page.Notice(it) }
    val leaving = notices.filter { it.headline.tone == "route" && !rain.headline.wet }
    return buildList {
      addAll(leaving)
      add(rain)
      addAll(notices - leaving.toSet())
      if (width == Width.One) add(Page.Now)
      if (!stacked && hours(v).size >= 3) add(Page.Hours)
      if (days(v).size >= 2) add(Page.Days)
      if (shortcuts > 0 && width != Width.One) add(Page.Shortcuts)
    }.take(MAX_PAGES)
  }

  /** Whether the hours stand under the rain on its own page: a widget tall enough, and hours to show. */
  fun stacked(v: BoardWidget.View, h: Float): Boolean = h >= STACK_FROM && hours(v).size >= 3

  /** More would weigh too much and be a long way to swipe. */
  const val MAX_PAGES = 7

  /** The next hours; the one under way is left out once half of it is gone, the weather now being on the first page. */
  fun hours(v: BoardWidget.View): List<BoardWidget.FriseColumn> =
    BoardWidget.friseColumns(v.point, v.now, BoardWidget.Forecast.Hours, 13, afterBox = false).dropWhile { c -> c.ts?.let { it + 1800 <= v.now } == true }.take(12)

  fun days(v: BoardWidget.View): List<HomeBoard.DayColumn> = HomeBoard.days(v.point, v.now, 10)

  /** The millimetres of a day, or nothing when it is dry ([HomeBoard.WET_DAY_MM]). */
  fun dayMm(mm: Double?): String? = mm?.takeIf(HomeBoard::wetDay)?.let { HomeBoard.fmt(it, if (it < 10) 1 else 0) }
}
