package fr.auxfilsdesidees.vigie.ui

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
 * around; back home, « Vous êtes rentrés ? ». Pure functions: tested on the JVM.
 */
object Welcome {
  private const val NBSP = ' '

  /** « Bienvenue en Martinique », « Bienvenue dans les Hauts-de-France », « Bienvenue au Portugal ». */
  fun title(there: String): String = "Bienvenue ${Words.inTerritory(there)}"

  /** The button that gives « Ici » its bell: « Recevoir les alertes de Martinique ». */
  fun alerts(there: String): String = "Recevoir les alertes ${Words.ofTerritory(there)}"

  /** When « Ici » had a bell already: nothing to add, it rings there too. */
  fun alreadyBelled(there: String): String = "La cloche de « Ici » sonne déjà pour les alertes ${Words.ofTerritory(there)}."

  /** The card of the way back: what the bell given on arriving ([belled], the territory where it was) still does. */
  fun backLine(belled: String?): String =
    if (belled == null) "La cloche mise pendant le voyage suit toujours « Ici »." else "La cloche mise ${Words.inTerritory(belled)} suit toujours « Ici »."

  /**
   * « 5 h 07 ici · 5 h de moins qu'à Paris »: the time of the place at [nowUtc] ([offsetS], read there), then how far it is
   * from the time of the place left ([home]). Left from metropolitan France, the clock of Paris ([parisOffsetS], its offset
   * at [nowUtc]: summer time is followed); from elsewhere, the clock read there, named by its town. The time alone when the
   * place left has no clock read.
   */
  fun clock(nowUtc: Long, offsetS: Int, home: Mark?, parisOffsetS: Int = parisOffset(nowUtc)): String {
    val here = "${Words.clock(nowUtc, offsetS)} ici"
    val (name, ref) =
      when {
        home == null -> return here
        home.territory in Words.METROPOLE -> "Paris" to parisOffsetS
        home.offsetS != null && home.name.isNotBlank() -> home.name to home.offsetS
        else -> return here
      }
    val d = offsetS - ref
    if (d == 0) return "$here · même heure qu'à $name"
    return "$here · ${gap(abs(d))} de ${if (d < 0) "moins" else "plus"} qu'à $name"
  }

  /** The offset of Paris from UTC at [nowUtc], in seconds. */
  fun parisOffset(nowUtc: Long): Int = ZoneId.of("Europe/Paris").rules.getOffset(Instant.ofEpochSecond(nowUtc)).totalSeconds

  /** « 5 h », « 4 h 30 », « 30 min ». */
  fun gap(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    return when {
      h == 0 -> "$m${NBSP}min"
      m == 0 -> "$h${NBSP}h"
      else -> "$h${NBSP}h${NBSP}${m.toString().padStart(2, '0')}"
    }
  }

  /** « Vigilance : rien à signaler », « Vigilance orange : Vent, Pluie »; null when the warnings could not be read. */
  fun vigil(view: Vigil.View): String? =
    when (view.state) {
      Vigil.State.None -> "Vigilance : rien à signaler"
      Vigil.State.NoSource -> "Pas de vigilance officielle ici"
      Vigil.State.Unread -> null
      Vigil.State.Warnings -> "${Vigil.levelTitle(view.level)} : ${view.labels.joinToString(", ")}"
    }

  /** Freshness-aware warning summary for the welcome card; never claims all-clear when [report] is stale. */
  fun vigil(report: Vigil.Report, english: Boolean = false): String? =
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
   * What there is around, for the fourth tab of the place: « 24 plages à moins de 14 km », « 1 domaine skiable à 8,2 km »;
   * null when the tab is « Mer » or the catalogue was not read.
   */
  fun near(fourth: NearbyBoard.Fourth, beaches: List<NearBeach>?, areas: List<SkiArea>?): String? =
    when (fourth) {
      NearbyBoard.Fourth.Beaches -> count(beaches?.map { it.distanceKm }, "plage", "plages")
      NearbyBoard.Fourth.Ski -> count(areas?.map { it.distanceKm }, "domaine skiable", "domaines skiables")
      NearbyBoard.Fourth.Sea -> null
    }

  private fun count(km: List<Double>?, one: String, many: String): String? {
    if (km.isNullOrEmpty()) return null
    if (km.size == 1) return "1 $one à ${Words.km(km[0])}"
    return "${km.size} $many à moins de ${floor(km.max()).toInt() + 1}${NBSP}km"
  }
}
