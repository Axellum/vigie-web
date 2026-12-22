package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Place
import java.util.TimeZone

/** A position of the phone: its point as the system gave it, and when the system worked it out ([atUtc], UTC s). */
data class PhoneFix(val lat: Double, val lon: Double, val atUtc: Long)

/**
 * How old the position of the place « Ici » is. It is read only while the app is open: once the app is closed, or when the
 * phone gives none (location off, permission taken back), « Ici » stays where the phone was last seen. From [OLD_S] on, the
 * head of the card and the widgets say when that was, instead of showing the place as the one where the phone is now. The
 * hours are the phone's, not those of the place. Pure: tested on the JVM.
 */
object HereAge {
  /** From this age on, the position says when it was read: an open app reads it every 5 minutes. */
  const val OLD_S = 30 * 60L

  fun old(readUtc: Long, nowUtc: Long): Boolean = nowUtc - readUtc >= OLD_S

  /** [quiet]: a new position is being looked for, the line is not a warning yet. */
  data class Note(val text: String, val quiet: Boolean)

  /**
   * The line under the name of « Ici »: « Position de 14 h 05, il y a 2 h », « Position d'hier 18 h 05 »; null while the position
   * is recent. While one is looked for ([locating]) it says so. A position of unknown date (read by a version of the app that
   * did not keep it, or ahead of the phone's clock, put back since) is said once the search ended without a new one.
   */
  fun note(readUtc: Long?, nowUtc: Long, locating: Boolean, zone: TimeZone = TimeZone.getDefault()): Note? {
    if (readUtc == null || readUtc - nowUtc >= OLD_S) {
      return if (locating) null else Note(Lang.pick("Position pas relue récemment", "Position not read recently"), quiet = false)
    }
    if (!old(readUtc, nowUtc)) return null
    val said = "Position ${Words.readTime(readUtc, nowUtc, offsetS(readUtc, zone))}"
    return if (locating) Note(said + Lang.pick(" · mise à jour…", " · updating…"), quiet = true) else Note(said, quiet = false)
  }

  /**
   * What a widget calls a place: its label, but for « Ici » once its position is old, the hour of that position: « Ici à 14 h 05 ·
   * Biarritz », « Ici hier 18 h 05 · Biarritz », « Ici le 13 déc. · Biarritz ». An unknown date leaves the label as it is.
   */
  fun label(place: Place, readUtc: Long?, nowUtc: Long, zone: TimeZone = TimeZone.getDefault()): String {
    if (!place.here || readUtc == null || !old(readUtc, nowUtc)) return place.label
    val offset = offsetS(readUtc, zone)
    val time = Words.clock(readUtc, offset)
    val day = Words.dayKey(readUtc, offset)
    val whenRead =
      when (Words.dayKey(nowUtc, offset) - day) {
        in Long.MIN_VALUE..0L -> Lang.pick("Ici à $time", "Here at $time")
        1L -> Lang.pick("Ici hier $time", "Here yesterday $time")
        else -> Lang.pick("Ici le ${Words.dayMonth(day)}", "Here on ${Words.dayMonth(day)}")
      }
    return if (place.name.isBlank()) whenRead else "$whenRead · ${place.name}"
  }

  /** The phone's offset from UTC at [utc], in seconds. */
  private fun offsetS(utc: Long, zone: TimeZone): Int = zone.getOffset(utc * 1000) / 1000
}
