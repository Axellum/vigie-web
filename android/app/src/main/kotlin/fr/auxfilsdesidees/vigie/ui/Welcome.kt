package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Mark
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.floor

/**
 * The words of the cards of a journey of « Ici » ([fr.auxfilsdesidees.vigie.data.Travel]), as sketch B of the voyage plan:
 * « Bienvenue en Martinique », the time there and how far it is from the time left, the official warnings, what there is
 * around; back home, « Vous êtes rentrés ? ». In English on a phone in English (« Welcome to Martinique »), the territory
 * kept in French ([Words.territory]) named in English ([Words.english]). Pure functions: tested on the JVM.
 */
object Welcome {
  private const val NBSP = ' '

  /** « Bienvenue en Martinique », « Bienvenue dans les Hauts-de-France », « Bienvenue au Portugal »; « Welcome to Spain ». */
  fun title(there: String): String = Lang.pick("Bienvenue ${Words.inTerritory(there)}", "Welcome to ${named(there)}")

  /** The button that gives « Ici » its bell: « Recevoir les alertes de Martinique », « Get alerts for Martinique ». */
  fun alerts(there: String): String = Lang.pick("Recevoir les alertes ${Words.ofTerritory(there)}", "Get alerts for ${named(there)}")

  /** When « Ici » had a bell already: nothing to add, it rings there too. */
  fun alreadyBelled(there: String): String =
    Lang.pick("La cloche de « Ici » sonne déjà pour les alertes ${Words.ofTerritory(there)}.", "The bell of “Here” already rings for alerts in ${named(there)}.")

  /** The card of the way back: what the bell given on arriving ([belled], the territory where it was) still does. */
  fun backLine(belled: String?): String =
    if (Lang.en) {
      if (belled == null) "The bell set during the journey still follows “Here”." else "The bell set in ${named(belled)} still follows “Here”."
    } else if (belled == null) "La cloche mise pendant le voyage suit toujours « Ici »." else "La cloche mise ${Words.inTerritory(belled)} suit toujours « Ici »."

  /** A territory in an English sentence: « Martinique », « Spain », « the United States », « the Netherlands ». */
  private fun named(there: String): String {
    val name = Words.english(there)
    val the = name.startsWith("United ") || name.endsWith(" Islands") || "Republic" in name || name in THE
    return if (the) "the $name" else name
  }

  private val THE = setOf("Netherlands", "Philippines", "Bahamas", "Maldives", "Seychelles", "Comoros", "Gambia")

  /**
   * « 5 h 07 ici · 5 h de moins qu'à Paris »: the time of the place at [nowUtc] ([offsetS], read there), then how far it is
   * from the time of the place left ([home]). Left from metropolitan France, the clock of Paris ([parisOffsetS], its offset
   * at [nowUtc]: summer time is followed); from elsewhere, the clock read there, named by its town. The time alone when the
   * place left has no clock read.
   */
  fun clock(nowUtc: Long, offsetS: Int, home: Mark?, parisOffsetS: Int = parisOffset(nowUtc)): String {
    val here = "${Words.clock(nowUtc, offsetS)} ${Lang.pick("ici", "here")}"
    val (name, ref) =
      when {
        home == null -> return here
        home.territory in Words.METROPOLE -> "Paris" to parisOffsetS
        home.offsetS != null && home.name.isNotBlank() -> home.name to home.offsetS
        else -> return here
      }
    val d = offsetS - ref
    if (Lang.en) return if (d == 0) "$here · same time as $name" else "$here · ${gap(abs(d))} ${if (d < 0) "behind" else "ahead of"} $name"
    if (d == 0) return "$here · même heure qu'${Words.at(name)}"
    return "$here · ${gap(abs(d))} de ${if (d < 0) "moins" else "plus"} qu'${Words.at(name)}"
  }

  /** The offset of Paris from UTC at [nowUtc], in seconds. */
  fun parisOffset(nowUtc: Long): Int = ZoneId.of("Europe/Paris").rules.getOffset(Instant.ofEpochSecond(nowUtc)).totalSeconds

  /** « 5 h », « 4 h 30 », « 30 min »; « 5h », « 4h 30m », « 30 min » in English. */
  fun gap(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    if (Lang.en) return if (h == 0) "$m${NBSP}min" else if (m == 0) "${h}h" else "${h}h ${m}m"
    return when {
      h == 0 -> "$m${NBSP}min"
      m == 0 -> "$h${NBSP}h"
      else -> "$h${NBSP}h${NBSP}${m.toString().padStart(2, '0')}"
    }
  }

  /** « Vigilance : rien à signaler », « Vigilance orange : Vent, Pluie »; null when the warnings could not be read. */
  fun vigil(view: Vigil.View): String? =
    when (view.state) {
      Vigil.State.None -> Lang.pick("Vigilance : rien à signaler", "Warnings: nothing to report")
      Vigil.State.NoSource -> Lang.pick("Pas de vigilance officielle ici", "No official warnings here")
      Vigil.State.Unread -> null
      Vigil.State.Warnings ->
        Lang.pick(
          "${Vigil.levelTitle(view.level)} : ${view.labels.joinToString(", ")}",
          "${Vigil.levelTitle(view.level)}: ${view.labels.joinToString(", ")}",
        )
    }

  /** Freshness-aware warning summary for the welcome card; never claims all-clear when [report] is stale. */
  fun vigil(report: Vigil.Report, english: Boolean = Lang.en): String? =
    when (report.status) {
      Vigil.Status.None -> if (english) "Warnings: nothing to report" else "Vigilance : rien à signaler"
      Vigil.Status.NoSource -> if (english) "No official warnings here" else "Pas de vigilance officielle ici"
      Vigil.Status.Unread -> null
      Vigil.Status.Warnings ->
        if (english) "${levelTitleEn(report.view.level)}: ${report.view.labels.joinToString(", ")}"
        else "${Vigil.levelTitle(report.view.level)} : ${report.view.labels.joinToString(", ")}"
      Vigil.Status.LastKnownWarnings ->
        if (english) "Last known warning · ${levelTitleEn(report.view.level)}: ${report.view.labels.joinToString(", ")}"
        else "Dernière vigilance connue · ${Vigil.levelTitle(report.view.level)} : ${report.view.labels.joinToString(", ")}"
      Vigil.Status.ExpiredUnknown ->
        if (english) "Warnings: current status unknown (last known expired)"
        else "Vigilances : état actuel inconnu (dernière connue expirée)"
      Vigil.Status.StatusUnknown ->
        if (english) "Warnings: current status unknown"
        else "Vigilances : état actuel inconnu"
    }

  private fun levelTitleEn(level: String?): String =
    when (level) {
      "GREEN" -> "Green warning"
      "YELLOW" -> "Yellow warning"
      "ORANGE" -> "Orange warning"
      "RED" -> "Red warning"
      else -> "Warning"
    }

  /**
   * What there is around, for the fourth tab of the place: « 24 plages à moins de 14 km », « 1 domaine skiable à 8,2 km »
   * (« 24 beaches within 14 km », « 1 ski area 8.2 km away »); null when the tab is « Mer », when there is none, or when the catalogue was not read.
   */
  fun near(fourth: NearbyBoard.Fourth?, beaches: List<NearBeach>?, areas: List<SkiArea>?): String? =
    when (fourth) {
      NearbyBoard.Fourth.Beaches -> count(beaches?.map { it.distanceKm }, Lang.pick("plage", "beach"), Lang.pick("plages", "beaches"))
      NearbyBoard.Fourth.Ski -> count(areas?.map { it.distanceKm }, Lang.pick("domaine skiable", "ski area"), Lang.pick("domaines skiables", "ski areas"))
      NearbyBoard.Fourth.Sea, null -> null
    }

  private fun count(km: List<Double>?, one: String, many: String): String? {
    if (km.isNullOrEmpty()) return null
    val within = floor(km.max()).toInt() + 1
    if (Lang.en) return if (km.size == 1) "1 $one ${Words.km(km[0])} away" else "${km.size} $many within $within${NBSP}km"
    if (km.size == 1) return "1 $one à ${Words.km(km[0])}"
    return "${km.size} $many à moins de $within${NBSP}km"
  }
}
