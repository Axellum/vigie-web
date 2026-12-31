package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.SpotHours
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.data.WarningsRead
import java.time.OffsetDateTime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The official warnings of a place, read as the site's widget reads them (vigie-web `src/lib/widget/model.ts`
 * `vigilanceView`, words of `src/lib/widget/text.ts`, `src/lib/i18n.ts` and `src/lib/sentence.ts`), so that the app,
 * the widget and the Home Assistant card say the same thing. Never `local_alert_level` of `/v1/point`: that is a level
 * worked out by Vigie over a wide radius, not the warning of the place. Pure functions: tested on the JVM.
 */
object Vigil {
  private const val NBSP = ' '

  enum class State { Unread, NoSource, None, Warnings }

  /**
   * User-facing freshness-aware warning status for the app screens: separates live confirmed states from cached
   * last-known warnings, expired warnings whose current replacement is unknown, and stale/offline unknown status.
   */
  enum class Status { Warnings, LastKnownWarnings, ExpiredUnknown, StatusUnknown, None, NoSource, Unread }

  /**
   * What the banner of the Accueil says: the highest level in force, the names of its phenomena, until when (the latest
   * end among them), and how many other phenomena are in force at lower levels. [live] = every warning in force or to
   * come, the strongest first. [partial] = others may be in force that were not read or that no place can be given.
   * [from]: when the first of the highest level starts, while none of them is in force yet. [keptUtc]: those of the highest level are
   * only the last known, their source having given nothing since ([Vigilance.keptUtc]); null once one of them was read now.
   */
  data class View(
    val state: State,
    val level: String?,
    val labels: List<String>,
    val until: Long?,
    val more: Int,
    val live: List<Vigilance>,
    val partial: Boolean = false,
    val from: Long? = null,
    val keptUtc: Long? = null,
  )

  /** Freshness-aware warning report combining [view] with [status] and any [expired] items from the cached read. */
  data class Report(val view: View, val status: Status, val expired: List<Vigilance>)

  private const val SKEW_TOLERANCE_S = 600L

  /**
   * Computes a reliable current UTC time in seconds from [wallNowUtc], [serverUtc], and optional [fetchedAtUtc].
   * When the phone clock is within [SKEW_TOLERANCE_S] of [serverUtc] at fetch time (or [fetchedAtUtc] is absent),
   * uses `maxOf(wallNowUtc, serverUtc)`. When the phone clock is skewed, anchors at [serverUtc] plus elapsed device
   * time since [fetchedAtUtc].
   */
  fun effectiveNowUtc(wallNowUtc: Long, serverUtc: Long, fetchedAtUtc: Long? = null): Long {
    if (serverUtc <= 0L) return wallNowUtc
    if (fetchedAtUtc != null && fetchedAtUtc > 0L && abs(serverUtc - fetchedAtUtc) > SKEW_TOLERANCE_S) {
      return serverUtc + (wallNowUtc - fetchedAtUtc).coerceAtLeast(0L)
    }
    return maxOf(wallNowUtc, serverUtc)
  }

  /**
   * The time at the server for the whole page of [snapshot], from the phone's [wallNowUtc] ([effectiveNowUtc]): counted from the last
   * of its two reads when the warnings and the weather were not read together, so that what is old in it has its true age.
   */
  fun nowUtc(snapshot: Snapshot, wallNowUtc: Long): Long {
    val v = snapshot.vigilances
    if (v?.fetchedAtUtc == null) return effectiveNowUtc(wallNowUtc, referenceServerUtc(snapshot), snapshot.fetchedAtUtc)
    return if (v.serverUtc > snapshot.point.serverUtc) effectiveNowUtc(wallNowUtc, v.serverUtc, v.fetchedAtUtc)
    else effectiveNowUtc(wallNowUtc, snapshot.point.serverUtc, snapshot.fetchedAtUtc)
  }

  /** Returns the server timestamp that anchors vigilance freshness for [snapshot]; without one, that of the read they came with. */
  fun referenceServerUtc(snapshot: Snapshot): Long =
    snapshot.vigilances?.serverUtc?.takeIf { it > 0L } ?: snapshot.vigilances?.fetchedAtUtc ?: snapshot.point.serverUtc

  /**
   * When the warnings of [snapshot] were really read: earlier than [referenceServerUtc] once the age of the copy the API served
   * and the time since then make, together, a read too old to count ([WarningsRead.MAX_AGE_S]).
   */
  fun readUtc(snapshot: Snapshot, nowUtc: Long): Long = readUtc(snapshot.vigilances, referenceServerUtc(snapshot), nowUtc)

  /** The same for the answer [v] the server dated [utc]. */
  fun readUtc(v: Vigilances?, utc: Long, nowUtc: Long): Long {
    val read = utc - (v?.copyAgeS ?: 0L)
    return if (read > 0L && nowUtc - read > WarningsRead.MAX_AGE_S) read else utc
  }

  /** The time to say beside the warnings of [report], from an answer read at [readUtc]: earlier when they are only still known. */
  fun toldUtc(report: Report, readUtc: Long): Long = report.view.keptUtc?.let { minOf(it, readUtc) } ?: readUtc

  /** When the warnings [shown], from an answer read at [readUtc] ([stale]: not one of now), were last known; null while all were read now. */
  fun knownUtc(shown: List<Vigilance>, stale: Boolean, readUtc: Long): Long? =
    if (shown.isEmpty()) null else (shown.mapNotNull { it.keptUtc } + listOfNotNull(readUtc.takeIf { stale })).minOrNull()

  /** Whether the warnings of [snapshot] are too old, or not those of the last read ([hasError]: it failed), to claim that none is in force. */
  fun isStale(snapshot: Snapshot, nowUtc: Long, hasError: Boolean): Boolean =
    isStale(readUtc(snapshot, nowUtc), nowUtc, hasError || snapshot.vigilances?.kept == true)

  /** The same for a read the server dated [refUtc] (0 or less: undated). */
  fun isStale(refUtc: Long, nowUtc: Long, hasError: Boolean): Boolean = hasError || (refUtc > 0L && nowUtc - refUtc >= Words.OLD_READ_S)

  fun rank(level: String?): Int =
    when (level) {
      "GREEN" -> 0
      "YELLOW" -> 1
      "ORANGE" -> 2
      "RED" -> 3
      else -> -1
    }

  /** In force or still to come (no end, or an end after [nowUtc]); the strongest first, then the earliest. */
  fun live(v: Vigilances, nowUtc: Long): List<Vigilance> =
    v.items
      .filter { it.endUtc == null || it.endUtc > nowUtc }
      .sortedWith(compareByDescending<Vigilance> { rank(it.level) }.thenBy { it.onsetUtc ?: Long.MIN_VALUE })

  /** Warnings from [v] whose end has passed ([endUtc] <= [nowUtc]); the strongest first, then most recently ended. */
  fun expired(v: Vigilances, nowUtc: Long): List<Vigilance> =
    v.items
      .filter { it.endUtc != null && it.endUtc <= nowUtc }
      .sortedWith(compareByDescending<Vigilance> { rank(it.level) }.thenByDescending { it.endUtc ?: Long.MIN_VALUE })

  /**
   * [v] null = the warnings could not be read; a place no source covers, or whose sources all failed, says so. Warnings that no
   * place can be given ([Vigilances.unplaced]) are no all-clear either, as in the Home Assistant integration.
   */
  fun view(v: Vigilances?, nowUtc: Long): View {
    if (v == null) return View(State.Unread, null, emptyList(), null, 0, emptyList())
    val live = live(v, nowUtc)
    if (live.isEmpty()) {
      val state =
        when {
          !v.covered -> State.NoSource
          v.unavailable || v.unplaced > 0 -> State.Unread
          else -> State.None
        }
      return View(state, null, emptyList(), null, 0, emptyList())
    }
    val top = live.maxOf { rank(it.level) }
    // At the same level, what was read now is said, and what is only still known counts with the others.
    val strongest = live.filter { rank(it.level) == top }
    val highest = strongest.filter { it.keptUtc == null }.ifEmpty { strongest }
    val labels = highest.map(::bannerLabel).distinct()
    val from = highest.map { it.onsetUtc ?: nowUtc }.min().takeIf { it > nowUtc }
    // While the highest level is still to come, a lower one already in force counts even for the same phenomenon: left out, the
    // banner would read as nothing in force yet.
    val others =
      live
        .filter { it !in highest }
        .filter { (from != null && (it.onsetUtc ?: nowUtc) <= nowUtc) || bannerLabel(it) !in labels }
        .map(::bannerLabel)
        .distinct()
    val partial = v.unavailable || v.unplaced > 0
    return View(State.Warnings, highest.first().level, labels, highest.mapNotNull { it.endUtc }.maxOrNull(), others.size, live, partial, from, highest.mapNotNull { it.keptUtc }.minOrNull())
  }

  /**
   * Evaluates [v] at [nowUtc] taking [stale] (offline or aged cache) into account.
   * When [stale] is true, never returns [Status.None] (green all-clear). A warning kept because its source is silent is the last known
   * in an answer that is not.
   */
  fun report(v: Vigilances?, nowUtc: Long, stale: Boolean): Report {
    val view = view(v, nowUtc)
    if (!stale) {
      val status =
        when (view.state) {
          State.Warnings -> if (view.keptUtc != null) Status.LastKnownWarnings else Status.Warnings
          State.None -> Status.None
          State.NoSource -> Status.NoSource
          State.Unread -> Status.Unread
        }
      return Report(view, status, emptyList())
    }
    if (v == null) return Report(view, Status.Unread, emptyList())
    // What was found is told first: sources not read ([Vigilances.unavailable]) may still have left warnings in force.
    if (view.live.isNotEmpty()) return Report(view, Status.LastKnownWarnings, emptyList())
    val ended = expired(v, nowUtc)
    if (ended.isNotEmpty()) return Report(view, Status.ExpiredUnknown, ended)
    val status = if (v.unavailable || v.unplaced > 0) Status.Unread else if (!v.covered) Status.NoSource else Status.StatusUnknown
    return Report(view, status, emptyList())
  }

  /**
   * The coastal warnings over the first beach followed ([spot]), for a banner of their own with its name. The beach may be far from the
   * place (a town inland), under a warning the [place] is not under. Null when there is none, or when the banner of the place says it
   * already: waves and flooding, as strong at least, over the same hours. Sources not read may leave warnings that were found: they are
   * said; an empty list says nothing here, read or not.
   */
  fun beach(spot: SpotHours?, place: Report, nowUtc: Long, stale: Boolean): Report? {
    if (spot == null) return null
    val items =
      spot.alerts.filter { it.level != "GREEN" }.mapIndexed { i, a ->
        Vigilance("${spot.id}-$i", a.source, null, a.level, "coastal", null, null, false, null, a.startUtc, a.endUtc, null, null, null, null, null, null)
      }
    val report = report(Vigilances(covered = true, unavailable = !spot.vigilanceKnown, items = items, disclaimer = null), nowUtc, stale || isStale(spot.generatedUtc, nowUtc, false))
    val view = report.view
    if (view.live.isEmpty() || saysCoast(place.view, view, nowUtc)) return null
    return report.copy(view = view.copy(labels = view.labels.map { it + named(spot) }))
  }

  private fun named(spot: SpotHours) = "${Lang.pick("$NBSP:", ":")} ${spot.name}"

  /** That [report] of the beach [spot] where the page shows that very beach: its name is not said again. */
  fun unnamed(report: Report, spot: SpotHours?): Report = if (spot == null) report else report.copy(view = report.view.copy(labels = report.view.labels.map { it.removeSuffix(named(spot)) }))

  /** Whether the banner of [place] names the waves and the flooding for each warning of the [beach]: at its level or over it, from its start to its end. */
  private fun saysCoast(place: View, beach: View, nowUtc: Long): Boolean {
    val named = place.live.filter { it.phenomenon == "coastal" && rank(it.level) == rank(place.level) }
    return beach.live.all { b ->
      named.any {
        rank(it.level) >= rank(b.level) &&
          (it.onsetUtc ?: nowUtc) <= max(b.onsetUtc ?: nowUtc, nowUtc) &&
          (it.endUtc ?: Long.MAX_VALUE) >= (b.endUtc ?: Long.MAX_VALUE)
      }
    }
  }

  /**
   * Whether the head says [status] in words under its mark. Only « none in force » is left to the green check alone: warnings
   * that could not be read, or that no source gives here, are written, as on the Home Assistant card, or the lack of
   * information would pass for good news.
   */
  fun inWords(status: Status): Boolean = status != Status.None

  /** Whether these words are a plain line, without the card a warning has around it. */
  fun oneLine(status: Status): Boolean = status == Status.None || status == Status.NoSource || status == Status.Unread

  /** What can be said of an hour none of the live warnings covers: [Status.None] only when every warning was read, placed and is recent. */
  fun rest(report: Report): Status =
    when {
      report.view.live.isEmpty() -> report.status
      report.view.partial -> Status.Unread
      report.status == Status.LastKnownWarnings || report.view.live.any { it.keptUtc != null } -> Status.StatusUnknown
      else -> Status.None
    }

  /** Warnings whose issuers should be credited in the UI (live warnings, or expired ones under [Status.ExpiredUnknown]). */
  fun credited(report: Report): List<Vigilance> =
    when {
      report.view.live.isNotEmpty() -> report.view.live
      report.status == Status.ExpiredUnknown -> report.expired
      else -> emptyList()
    }

  private val PHENOMENA =
    mapOf(
      "wind" to "Vent",
      "rain" to "Pluie",
      "thunderstorm" to "Orages",
      "snow-ice" to "Neige, verglas",
      "heat" to "Canicule",
      "cold" to "Grand froid",
      "flood" to "Crues, inondations",
      "avalanche" to "Avalanches",
      "coastal" to "Vagues, submersion",
      "fire" to "Feux de forêt",
      "fog" to "Brouillard",
    )

  private val PHENOMENA_EN =
    mapOf(
      "wind" to "Wind",
      "rain" to "Rain",
      "thunderstorm" to "Thunderstorms",
      "snow-ice" to "Snow and ice",
      "heat" to "Heat",
      "cold" to "Cold",
      "flood" to "Floods",
      "avalanche" to "Avalanches",
      "coastal" to "Waves and flooding",
      "fire" to "Forest fires",
      "fog" to "Fog",
    )

  private val ISSUER_LEVEL = Regex("""^(vigilance|warning|avertissement)\s+(rouge|orange|jaune|verte|red|yellow|green)\s+""", RegexOption.IGNORE_CASE)

  /**
   * The site's name of the phenomenon, else the issuer's words without their level (« Vigilance jaune X » → « X »), in the
   * app's language when the issuer published it.
   */
  fun label(w: Vigilance): String = label(w.phenomenon, w.inAppLanguage().event)

  /** The same for a warning known by its [phenomenon] and the issuer's words in the app's language ([event]). */
  fun label(phenomenon: String?, event: String?): String {
    if (phenomenon != "other") Lang.pick(PHENOMENA, PHENOMENA_EN)[phenomenon]?.let { return it }
    val bare = event?.replace(ISSUER_LEVEL, "")?.trim()
    return if (bare.isNullOrEmpty()) Lang.pick("Autre", "Other") else bare.replaceFirstChar { it.uppercase() }
  }

  /** On the banner, a river section says which river and how far: « Crues : Canche, à 0,6 km ». */
  fun bannerLabel(w: Vigilance): String {
    if (!w.river || w.area == null) return label(w)
    return Lang.pick("Crues : ${where(w)}", "Floods: ${where(w)}")
  }

  /** Where it applies: the area of the issuer (« Corse-du-Sud »), or the river and its distance (« Canche, à 0,6 km »). */
  fun where(w: Vigilance): String? {
    val area = w.area ?: return null
    return if (w.distanceKm != null) Lang.pick("$area, à ${Words.km(w.distanceKm)}", "$area, ${Words.km(w.distanceKm)} away") else area
  }

  /** « Vigilance orange », the banner's title (the widget's words); « Orange warning » in English (the card's). */
  fun levelTitle(level: String?): String =
    if (Lang.en) (if (rank(level) < 0) "Warning" else "${levelShort(level)} warning")
    else if (rank(level) < 0) "Vigilance" else "Vigilance ${Words.warningLevel(level)}"

  /** « Vigilance jaune · Crues, inondations »: a warning that came without a title of its own, by its [phenomenon] and its [level]. */
  fun plainTitle(phenomenon: String?, level: String?): String =
    listOfNotNull(levelTitle(level), Lang.pick(PHENOMENA, PHENOMENA_EN)[phenomenon]).joinToString(" · ")

  /** « Orange », the word of a level's pill. */
  fun levelShort(level: String?): String = Words.warningLevel(level).replaceFirstChar { it.uppercase() }

  /** « 16 h », « 16 h 30 »: the widget's clock; « 16:00 », « 16:30 » in English. */
  fun shortClock(t: Long, offsetS: Int): String {
    val s = Math.floorMod(t + offsetS, 86_400L)
    val m = s % 3600 / 60
    if (Lang.en) return "${(s / 3600).toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
    return if (m == 0L) "${s / 3600}${NBSP}h" else "${s / 3600}${NBSP}h${NBSP}${m.toString().padStart(2, '0')}"
  }

  private fun dateShort(key: Long): String = Words.dateShort(key)

  /** « sam. », the first word of that date: enough of a day of the week to come. */
  private fun weekday(key: Long): String = dateShort(key).substringBefore(' ')

  /** « jusqu'à 16 h », « jusqu'à demain 16 h », « jusqu'au mar. 24 nov., 16 h » (the site's words); « until 16:00 »… in English. */
  fun until(t: Long, nowUtc: Long, offsetS: Int): String {
    val key = Words.dayKey(t, offsetS)
    if (Lang.en) {
      return when (key - Words.dayKey(nowUtc, offsetS)) {
        0L -> "until ${shortClock(t, offsetS)}"
        1L -> "until tomorrow ${shortClock(t, offsetS)}"
        else -> "until ${dateShort(key)}, ${shortClock(t, offsetS)}"
      }
    }
    return when (key - Words.dayKey(nowUtc, offsetS)) {
      0L -> "jusqu'à ${shortClock(t, offsetS)}"
      1L -> "jusqu'à demain ${shortClock(t, offsetS)}"
      else -> "jusqu'au ${dateShort(key)}, ${shortClock(t, offsetS)}"
    }
  }

  /** « 17 h », « demain 6 h », « hier 22 h », « mar. 24 nov. 6 h »: a moment near [nowUtc]. */
  private fun moment(t: Long, nowUtc: Long, offsetS: Int): String {
    val key = Words.dayKey(t, offsetS)
    val clock = shortClock(t, offsetS)
    return when (key - Words.dayKey(nowUtc, offsetS)) {
      0L -> clock
      1L -> Lang.pick("demain $clock", "tomorrow $clock")
      -1L -> Lang.pick("hier $clock", "yesterday $clock")
      else -> "${dateShort(key)} $clock"
    }
  }

  /**
   * When the warnings of [view] apply: « jusqu'à 13 h »; « dès 5 h » while none is in force yet, an end alone read as a warning
   * under way. Null without a start to come nor an end.
   */
  fun moment(view: View, nowUtc: Long, offsetS: Int): String? =
    view.from?.let { "${Lang.pick("dès", "from")} ${moment(it, nowUtc, offsetS)}" } ?: view.until?.let { until(it, nowUtc, offsetS) }

  /** The same in fewer words, on a small plate: « jusqu'à sam. 0 h » for « jusqu'au sam. 2 janv., 0 h » in the week to come. */
  fun momentShort(view: View, nowUtc: Long, offsetS: Int): String? {
    val t = view.from ?: view.until ?: return null
    val key = Words.dayKey(t, offsetS)
    if (key - Words.dayKey(nowUtc, offsetS) !in 2L..6L) return moment(view, nowUtc, offsetS)
    val at = "${weekday(key)} ${shortClock(t, offsetS)}"
    return if (view.from != null) Lang.pick("dès $at", "from $at") else Lang.pick("jusqu'à $at", "until $at")
  }

  /** « Depuis 17 h · jusqu'à demain 16 h », « Dès 20 h · … », « En cours, sans heure de fin » (a river section). */
  fun period(w: Vigilance, nowUtc: Long, offsetS: Int): String {
    val start = w.onsetUtc?.let { if (it <= nowUtc) "${Lang.pick("depuis", "since")} ${moment(it, nowUtc, offsetS)}" else "${Lang.pick("dès", "from")} ${moment(it, nowUtc, offsetS)}" }
    val end = w.endUtc?.let { until(it, nowUtc, offsetS) }
    val s =
      when {
        start == null && end == null -> Lang.pick("en cours, sans heure de fin", "in force, no end time")
        end == null -> "$start · ${Lang.pick("sans heure de fin", "no end time")}"
        start == null -> end
        else -> "$start · $end"
      }
    return s.replaceFirstChar { it.uppercase() }
  }

  /** One warning drawn on the frise, from [start] to [end] (cut to the frise's window). */
  data class Lane(val warning: Vigilance, val start: Long, val end: Long)

  /** The warnings with a start or an end that cross [t0, t1[, cut to it; a warning with neither has no place here. */
  fun lanes(live: List<Vigilance>, t0: Long, t1: Long): List<Lane> =
    live.filter { it.onsetUtc != null || it.endUtc != null }.mapNotNull { w ->
      val s = max(w.onsetUtc ?: t0, t0)
      val e = min(w.endUtc ?: t1, t1)
      if (e > s) Lane(w, s, e) else null
    }

  /** The warnings without any hour (a river section in flood): the banner says them, the frise cannot place them. */
  fun untimed(live: List<Vigilance>): List<Vigilance> = live.filter { it.onsetUtc == null && it.endUtc == null }

  /** The warnings with hours that apply during the hour of [t], as [lanes] draws them: one that starts at 20 h 41 is of 20 h. */
  fun at(live: List<Vigilance>, t: Long): List<Vigilance> =
    live.filter { (it.onsetUtc != null || it.endUtc != null) && (it.onsetUtc ?: Long.MIN_VALUE) < t + 3600 && t < (it.endUtc ?: Long.MAX_VALUE) }

  /** When [w] applies, read at the hour of [t]: « dès 20 h 41 » in the hour it is to start in, then « jusqu'à 16 h »; null without an end. */
  fun hourWords(w: Vigilance, t: Long, nowUtc: Long, offsetS: Int): String? =
    if (w.onsetUtc != null && w.onsetUtc > max(t, nowUtc)) "${Lang.pick("dès", "from")} ${moment(w.onsetUtc, t, offsetS)}" else w.endUtc?.let { until(it, t, offsetS) }

  private val SOURCES =
    mapOf(
      "meteofrance" to "Météo-France",
      "vigicrues" to "Vigicrues",
      "meteoalarm" to "MeteoAlarm",
      "dwd" to "DWD",
      "eccc" to "Environnement Canada",
      "metservice" to "MetService",
      "noaa_nws" to "NOAA NWS",
    )

  /** The names that differ in English: the issuer's own name in each of its languages. */
  private val SOURCES_EN = SOURCES + ("eccc" to "Environment Canada")

  /** « Météo-France, Vigicrues »: who issued the warnings shown. */
  fun issuers(live: List<Vigilance>): String =
    live.map { it.issuer ?: Lang.pick(SOURCES, SOURCES_EN)[it.source] ?: it.source ?: "?" }.distinct().joinToString(", ")

  /**
   * The issuers' own credits, word for word, each once: the API joins several with « | » (« Source: Météo-France… |
   * Source: Vigicrues… »), and the same one comes back on every warning of a source; then the API's disclaimer. The time the API adds
   * to them is said as the rest of the page, in the hour of the place ([updatedHere]).
   */
  fun fullCredits(live: List<Vigilance>, disclaimer: String?, offsetS: Int): List<String> =
    (live.mapNotNull { it.attribution }.flatMap { it.split(" | ") } + listOfNotNull(disclaimer))
      .map { updatedHere(it.trim(), offsetS) }
      .filter { it.isNotEmpty() }
      .distinct()

  private val UPDATED = Regex("""Last update( of the flow)?: (\d{4}-\d\d-\d\dT[\d:.]+(?:Z|[+-][\d:]+))""")

  /** « Last update: 2026-12-23T15:00:07Z », written by the API in English and in universal time: « Dernière mise à jour : mer. 23 déc., 16 h 00 ». */
  internal fun updatedHere(credit: String, offsetS: Int): String =
    UPDATED.replace(credit) { m ->
      val at = runCatching { OffsetDateTime.parse(m.groupValues[2]).toEpochSecond() }.getOrNull() ?: return@replace m.value
      val said = "${dateShort(Words.dayKey(at, offsetS))}, ${Words.clock(at, offsetS)}"
      val flow = m.groupValues[1]
      Lang.pick(if (flow.isEmpty()) "Dernière mise à jour : $said" else "Dernière mise à jour des débits : $said", "Last update$flow: $said")
    }
}
