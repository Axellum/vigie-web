package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.ui.RainHour
import fr.auxfilsdesidees.vigie.ui.Words

/**
 * The rain of the hour of an old copy: a source that no longer answers never empties the screen (the owner's rule). The copy
 * kept on the phone still knows what comes: the end of its nowcast, then its forecast. That is shown, always with the time it
 * was read; « Pluie de l’heure non lue » is left for a copy that knows nothing of the hour to come. Pure: tested on the JVM.
 */
object KeptRain {
  private const val STEP_S = 300L
  private const val STEPS = 12
  private val STALE = Regex("""\s*\(stale[^)]*\)?""", RegexOption.IGNORE_CASE)

  /**
   * The old copy [p] with its hour to come written again from what it still knows ([HomeBoard.rainSlots]), as twelve steps of
   * five minutes from the one under way, and no longer flagged old, so that the rules of a fresh reading word it. What the
   * radar measured is dropped: it says nothing of now. Null when the copy does not cover the whole hour: a dry hour is never
   * said from half of one. Without a nowcast (no radar there) its forecast is kept as it is.
   */
  fun hour(p: PointNow, now: Long): PointNow? {
    val fresh = p.copy(serverUtc = now, provider = p.provider?.replace(STALE, ""))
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

  /**
   * [HomeBoard.rainTile] of an old copy: its words and its bars, then when it was read (alone for a widget, [clock]). A rain under way is only « prévue »:
   * nobody measured it. Neither the margin nor the window of a rain announced: they were measured on fresh readings. Null
   * without a nowcast.
   */
  fun tile(p: PointNow, now: Long, clock: Boolean = false): HomeBoard.RainTile? {
    if (p.rainSoon == null) return null
    val read = read(p, now)
    val unread = HomeBoard.RainTile(Lang.pick("Pluie de l’heure non lue", "Rain of the hour not read"), read, emptyList(), emptyList())
    val q = hour(p, now) ?: return unread
    val t = HomeBoard.rainTile(q, now, clock) ?: return unread
    val head =
      if (HomeBoard.nowcastFirst(q, now) != 0) t.head
      else if (HomeBoard.kindAt(q, now, now) in HomeBoard.SNOWY) Lang.pick("Neige prévue", "Snow expected")
      else Lang.pick("Pluie prévue", "Rain expected")
    // A widget has room for the time of the read alone; the words asked for a widget never have the window of the rain.
    val more = if (clock) "" else HomeBoard.rainTile(q, now, clock = true)?.sub.orEmpty()
    return HomeBoard.RainTile(head, listOf(read, more).filter { it.isNotEmpty() }.joinToString(" · "), t.bars, t.marks)
  }
}
