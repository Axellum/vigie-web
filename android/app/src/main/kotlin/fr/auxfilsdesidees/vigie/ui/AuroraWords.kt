package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.AuroraAlert
import fr.auxfilsdesidees.vigie.notify.AlertTold
import fr.auxfilsdesidees.vigie.notify.RuleSeen

/**
 * The words of the alert of the aurora visible at a place (lot 6 of the plan of the alerts, sketch I2). The rule they describe
 * is the server's (`auroraAlerts.ts` and `auroraAlert.ts` of the site): Vigie's estimate of the coming night (NOAA's forecast
 * Kp, the darkness, the Moon and the clouds), read every 15 minutes, told once per night when the chance at the best hour
 * reaches the level, nothing from 22:00 to 07:00 unless « Me réveiller la nuit » is ticked, 6 alerts at most a day, a rule
 * paused when the estimate could not be made.
 */
object AuroraWords {
  private const val NBSP = ' '

  /** « Aurores · Lorient ». */
  fun title(place: String): String = "Aurores · $place"

  /** « Aurores à Lorient »: the title of the sheet. */
  fun sheetTitle(place: String): String = "Aurores à $place"

  /** « possibles » or « probables », as the notification says them. */
  private fun said(level: String): String = if (level == AuroraAlert.LIKELY) "probables" else "possibles"

  /** A level's chip: « Aurores possibles · 20 % et plus », « Probables · 50 % et plus » (as the sketch). */
  fun chip(level: String): String =
    if (level == AuroraAlert.LIKELY) "Probables · 50${NBSP}% et plus" else "Aurores possibles · 20${NBSP}% et plus"

  /** « possibles (20 % et plus) · une fois par nuit », « · la nuit aussi » when it may wake the person. */
  fun rule(alert: AuroraAlert): String =
    "${said(alert.level)} (${AuroraAlert.floor(alert.level)}${NBSP}% et plus) · une fois par nuit" +
      if (alert.night) " · la nuit aussi" else ""

  /** The summary of the sheet (I2): what will happen, in a few sentences, for the [level] and the [night] chosen. */
  fun summary(level: String, night: Boolean, place: String): String {
    val hours = if (night) "jour et nuit, même de 22${NBSP}h à 7${NBSP}h" else "de 7${NBSP}h à 22${NBSP}h"
    return "Je vous préviens une fois par nuit si Vigie estime des aurores ${said(level)} cette nuit à $place : chance de " +
      "${AuroraAlert.floor(level)}${NBSP}% ou plus à la meilleure heure, nuages compris quand ils sont prévus. Vérifié tous " +
      "les quarts d'heure, $hours. 6 alertes au plus par jour. Si l'estimation ne peut pas être faite, l'alerte se met en " +
      "pause et le dit."
  }

  /** The box of I2, and its note. */
  const val NIGHT = "Me réveiller la nuit"
  const val NIGHT_NOTE = "l'alerte peut sonner de 22${NBSP}h à 7${NBSP}h, une fois par nuit"

  /** What leaves the phone. The estimate covers the whole world, so no zone is named. */
  fun privacy(place: String): String =
    "$place est envoyé à Vigie (nom et point à 1${NBSP}km près), comme pour une cloche. Retrouvez l'alerte dans « Mes " +
      "alertes »."

  /** The source under the title of the sheet, as the sketch. */
  const val OFFICIAL =
    "Une estimation de Vigie (Kp prévu par la NOAA, nuit, Lune, nuages), pas une prévision officielle. En France, les aurores " +
      "visibles sont rares."

  /**
   * The state of the alert from what the server keeps of it ([rule], null when it keeps none): [on] false, « Coupée ». The
   * times are the phone's ([offsetS], its time zone now).
   */
  fun state(on: Boolean, rule: RuleSeen?, nowUtc: Long, offsetS: Int): RainWords.State =
    when {
      !on -> RainWords.State("Coupée", RainWords.Kind.Off)
      rule == null -> RainWords.State("Pas encore transmise au serveur de Vigie", RainWords.Kind.Waiting)
      rule.state == "on" ->
        RainWords.State(rule.readUtc?.let { "Active · estimation de ${Words.clock(it, offsetS)}" } ?: "Active", RainWords.Kind.On)
      rule.state == "paused" ->
        RainWords.State(
          rule.readUtc?.let { "En pause : pas d'estimation depuis ${since(nowUtc - it)}" } ?: "En pause : pas d'estimation",
          RainWords.Kind.Paused,
        )
      else -> RainWords.State("En attente : première estimation dans 15${NBSP}min au plus", RainWords.Kind.Waiting)
    }

  /** « 20 min », « 2 h », « 3 j ». */
  private fun since(s: Long): String =
    when {
      s < 3600 -> "${(s / 60).coerceAtLeast(1)}${NBSP}min"
      s < 86_400 -> "${s / 3600}${NBSP}h"
      else -> "${s / 86_400}${NBSP}j"
    }

  /** The right of a line of « Ce qu'elles ont dit »: « aurores, 32 % de 0 h à 1 h · envoyée ». */
  fun toldWhat(e: AlertTold, offsetS: Int): String {
    val from = Words.clock(e.eventUtc, offsetS)
    val span = e.endUtc?.let { "de $from à ${Words.clock(it, offsetS)}" } ?: "dès $from"
    val what = e.amount?.let { "aurores, ${Math.round(it)}${NBSP}% $span" } ?: "aurores $span"
    return "$what · ${outcome(e.outcome)}"
  }

  private fun outcome(o: String): String =
    when (o) {
      "sent" -> "envoyée"
      "quiet" -> "nuit calme, pas envoyée"
      "capped" -> "6 déjà ce jour, pas envoyée"
      "failed" -> "envoi échoué"
      else -> "pas envoyée"
    }
}
