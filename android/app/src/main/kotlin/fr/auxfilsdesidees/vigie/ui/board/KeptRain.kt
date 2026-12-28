package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.ui.RainHour
import fr.auxfilsdesidees.vigie.ui.Words

/**
 * The rain of the hour of an old copy: a source that no longer answers never empties the screen (the owner's rule). The copy
 * kept on the phone still knows what comes: the end of its nowcast, then its forecast. That is shown, always with the time it
 * was read; past the hour it covers, it says it is out of date rather than dry. Pure: tested on the JVM.
 */
object KeptRain {
  private const val STEP_S = 300L
  private const val STEPS = 12
  private val STALE = Regex("""\s*\(stale[^)]*\)?""", RegexOption.IGNORE_CASE)

  /**
   * The old copy [p] with its hour to come written again from what it still knows ([HomeBoard.rainSlots]), as twelve steps of
   * five minutes from the one under way, and no longer flagged old, so that the rules of a fresh reading word it. What the
   * radar measured is dropped: it says nothing of now. Null when the copy does not cover the whole hour: a dry hour is never
   * said from half of one. The weather of a read over an hour ago is dropped too: its snow is no longer that of now. Without a nowcast (no radar there) its forecast is kept as it is.
   */
  fun hour(p: PointNow, now: Long): PointNow? {
    val fresh = p.copy(serverUtc = now, provider = p.provider?.replace(STALE, ""), weatherCode = p.weatherCode.takeIf { now - p.serverUtc < 3600 })
    val rn = p.rainSoon ?: return fresh
    // Without the start of its steps nobody knows which of them are over: the forecast alone is read.
    val dated = rn.copy(wetNow = null, wetNowSource = null, radarUtc = null, radarMmH = null, radarNearMmH = null).takeIf { it.startUtc != null }
    val slots = HomeBoard.rainSlots(fresh.copy(rainSoon = dated), now)
    val start = Math.floorDiv(now, STEP_S) * STEP_S
    val rates =
      (0 until STEPS).map { i ->
        val from = maxOf(now, start + i * STEP_S)
        val to = start + (i + 1) * STEP_S
        val over = slots.filter { it.from < to && it.to > from }
        if (over.sumOf { minOf(it.to, to) - maxOf(it.from, from) } < to - from) return null
        // A wet slot without a rate rains at least at the first class.
        over.maxOf { if (it.wet) maxOf(it.r ?: 0.0, 0.1) else 0.0 }
      }
    val hour = RainNowcast(stepMinutes = 15, mmPerStep = rates.chunked(3).map { it.sum() / 12 }, rate5mMmH = rates, startUtc = start, attribution = rn.attribution)
    return fresh.copy(rainSoon = hour)
  }

  /** « relevé de 13 h 45 », « relevé d’hier 19 h 45 »; « relevé ancien » for a copy the server itself kept from before. */
  fun read(p: PointNow, now: Long): String {
    val at = p.serverUtc
    if (at <= 0 || now - at < RainHour.MAX_AGE_S) return Lang.pick("relevé ancien", "old reading")
    if (HomeBoard.localDay(at, p.utcOffsetS) == HomeBoard.localDay(now, p.utcOffsetS)) return HomeBoard.hm(at, p.utcOffsetS).let { Lang.pick("relevé de $it", "read at $it") }
    return Words.readTime(at, now, p.utcOffsetS).let { Lang.pick("relevé $it", "read ${it.removePrefix("from ")}") }
  }

  /** When the nowcast of the copy ends (epoch s), null without one or without the start of its steps. */
  private fun covered(p: PointNow): Long? {
    val rn = p.rainSoon ?: return null
    val start = rn.startUtc ?: return null
    val fine = rn.rate5mMmH?.takeIf { it.isNotEmpty() }
    return start + if (fine != null) fine.size * STEP_S else rn.mmPerStep.size * rn.stepMinutes * 60L
  }

  /** Until when the nowcast of the copy still says it is dry (epoch s); null once it is over, or about to be. */
  fun dryUntil(p: PointNow, now: Long): Long? = covered(p)?.takeIf { it >= now + STEP_S }

  /**
   * Whether the copy still says something of the hour: a rain to come (of the nowcast or the forecast), or a dry spell the
   * nowcast covers. A forecast alone never says a dry hour: the radar may have seen a shower since.
   */
  fun tells(p: PointNow, kept: PointNow, now: Long): Boolean = HomeBoard.nowcastFirst(kept, now).let { it != null && it >= 0 } || dryUntil(p, now) != null

  /**
   * Whether the rain of [kept] is only known to come after the nowcast of [p]: the forecast rains in the hour where the radar's
   * steps stop, so when it starts is not known. It is dry until then, and that alone is said.
   */
  fun startsAfterNowcast(p: PointNow, kept: PointNow, now: Long): Boolean {
    val until = dryUntil(p, now) ?: return false
    val first = HomeBoard.nowcastBars(kept, now).firstOrNull { it.r > 0 } ?: return true
    return until >= first.at && until < first.at + STEP_S
  }

  /** « Pluie de l’heure pas à jour »: the copy says nothing of the hour any more. */
  val outdated: String
    get() = Lang.pick("Pluie de l’heure pas à jour", "Rain of the hour out of date")

  /**
   * [HomeBoard.rainTile] of an old copy: its words and its bars, then when it was read (alone for a widget, [clock]). A rain
   * under way is only « prévue »: nobody measured it. A dry hour is said until the end of its nowcast (« Pas de pluie avant
   * 16 h 45 »), and [outdated] after it, beside the next rain of the forecast. Neither the margin nor the window of a rain
   * announced: they were measured on fresh readings. Null without a nowcast.
   */
  fun tile(p: PointNow, now: Long, clock: Boolean = false): HomeBoard.RainTile? {
    if (p.rainSoon == null) return null
    val read = read(p, now)
    val unread = HomeBoard.RainTile(outdated, read, emptyList(), emptyList())
    val q = hour(p, now) ?: return unread
    val t = HomeBoard.rainTile(q, now, clock) ?: return unread
    val until = dryUntil(p, now)?.let { HomeBoard.hm(it, p.utcOffsetS) }?.let { Lang.pick("Pas de pluie avant $it", "No rain before $it") }
    val head =
      if (HomeBoard.nowcastFirst(q, now) == 0) (if (HomeBoard.kindAt(q, now, now) in HomeBoard.SNOWY) Lang.pick("Neige prévue", "Snow expected") else Lang.pick("Pluie prévue", "Rain expected"))
      else if (until != null && startsAfterNowcast(p, q, now)) until
      else if (t.bars.any { it.r > 0 }) t.head
      else outdated
    // A widget has room for the time of the read alone; the words asked for a widget never have the window of the rain.
    // Beside a dry hour or an outdated copy, only the next rain with its hour: never « Sec jusqu’à… », the forecast's word alone.
    val more =
      if (clock) ""
      else if (head == until || head == outdated) (if (HomeBoard.nowcastFirst(q, now).let { it != null && it >= 0 }) "" else if (t.bars.any { it.r > 0 }) t.head else HomeBoard.nextRainAt(q, now, now + 3600)?.takeIf { it.wet }?.sentence.orEmpty())
      else HomeBoard.rainTile(q, now, clock = true)?.sub.orEmpty()
    return HomeBoard.RainTile(head, listOf(read, more).filter { it.isNotEmpty() }.joinToString(" · "), t.bars, t.marks)
  }
}
