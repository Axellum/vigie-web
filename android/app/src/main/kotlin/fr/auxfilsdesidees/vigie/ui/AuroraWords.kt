package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.Lang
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
  fun title(place: String): String = Lang.pick("Aurores · $place", "Aurora · $place")

  /** « Aurores à Lorient »: the title of the sheet. */
  fun sheetTitle(place: String): String = Lang.pick("Aurores à $place", "Aurora in $place")

  /** « possibles » or « probables », as the notification says them. */
  private fun said(level: String): String =
    if (Lang.en) (if (level == AuroraAlert.LIKELY) "likely" else "possible")
    else if (level == AuroraAlert.LIKELY) "probables" else "possibles"

  /** A level's chip: « Aurores possibles · 20 % et plus », « Probables · 50 % et plus » (as the sketch). */
  fun chip(level: String): String =
    if (level == AuroraAlert.LIKELY) Lang.pick("Probables · 50${NBSP}% et plus", "Likely · 50${NBSP}% and up")
    else Lang.pick("Aurores possibles · 20${NBSP}% et plus", "Possible aurora · 20${NBSP}% and up")

  /** « possibles (20 % et plus) · une fois par nuit », « · la nuit aussi » when it may wake the person. */
  fun rule(alert: AuroraAlert): String =
    Lang.pick(
      "${said(alert.level)} (${AuroraAlert.floor(alert.level)}${NBSP}% et plus) · une fois par nuit" +
        if (alert.night) " · la nuit aussi" else "",
      "${said(alert.level)} (${AuroraAlert.floor(alert.level)}${NBSP}% and up) · once per night" +
        if (alert.night) " · at night too" else "",
    )

  /** The summary of the sheet (I2): what will happen, in a few sentences, for the [level] and the [night] chosen. */
  fun summary(level: String, night: Boolean, place: String): String {
    if (Lang.en) {
      val hours = if (night) "day and night, including 22:00 to 07:00" else "from 07:00 to 22:00"
      return "Alerts once per night if Vigie estimates ${said(level)} aurora tonight in $place: chance of " +
        "${AuroraAlert.floor(level)}${NBSP}% or more at the best hour, clouds included when forecast. Checked every " +
        "15 minutes, $hours. Up to 6 alerts per day. If the estimate cannot be made, the alert pauses and says so."
    }
    val hours = if (night) "jour et nuit, même de 22${NBSP}h à 7${NBSP}h" else "de 7${NBSP}h à 22${NBSP}h"
    return "Je vous préviens une fois par nuit si Vigie estime des aurores ${said(level)} cette nuit à $place : chance de " +
      "${AuroraAlert.floor(level)}${NBSP}% ou plus à la meilleure heure, nuages compris quand ils sont prévus. Vérifié tous " +
      "les quarts d'heure, $hours. 6 alertes au plus par jour. Si l'estimation ne peut pas être faite, l'alerte se met en " +
      "pause et le dit."
  }

  /** The box of I2, and its note. */
  val NIGHT: String
    get() = Lang.pick("Me réveiller la nuit", "Wake me at night")
  val NIGHT_NOTE: String
    get() = Lang.pick(
      "l'alerte peut sonner de 22${NBSP}h à 7${NBSP}h, une fois par nuit",
      "the alert can ring from 22:00 to 07:00, once per night",
    )

  /** What leaves the phone. The estimate covers the whole world, so no zone is named. */
  fun privacy(place: String): String =
    Lang.pick(
      "$place est envoyé à Vigie (nom et point à 1${NBSP}km près), comme pour une cloche. Retrouvez l'alerte dans « Mes " +
        "alertes ».",
      "$place is sent to Vigie (name and point within 1${NBSP}km), as for a bell. Find this alert in \"My alerts\".",
    )

  /** The source under the title of the sheet, as the sketch. */
  val OFFICIAL: String
    get() = Lang.pick(
      "Une estimation de Vigie (Kp prévu par la NOAA, nuit, Lune, nuages), pas une prévision officielle. En France, les aurores " +
        "visibles sont rares.",
      "A Vigie estimate (NOAA forecast Kp, darkness, Moon, clouds), not an official forecast. In France, visible aurora is rare.",
    )

  /**
   * The state of the alert from what the server keeps of it ([rule], null when it keeps none): [on] false, « Coupée ». The
   * times are the phone's ([offsetS], its time zone now).
   */
  fun state(on: Boolean, rule: RuleSeen?, nowUtc: Long, offsetS: Int): RainWords.State =
    when {
      !on -> RainWords.State(Lang.pick("Coupée", "Off"), RainWords.Kind.Off)
      rule == null -> RainWords.State(Lang.pick("Pas encore transmise au serveur de Vigie", "Not sent to the Vigie server yet"), RainWords.Kind.Waiting)
      rule.state == "on" ->
        RainWords.State(
          rule.readUtc?.let { Lang.pick("Active · estimation de ${Words.clock(it, offsetS)}", "Active · estimate from ${Words.clock(it, offsetS)}") }
            ?: Lang.pick("Active", "Active"),
          RainWords.Kind.On,
        )
      rule.state == "paused" ->
        RainWords.State(
          rule.readUtc?.let { Lang.pick("En pause : pas d'estimation depuis ${since(nowUtc - it)}", "Paused: no estimate for ${since(nowUtc - it)}") }
            ?: Lang.pick("En pause : pas d'estimation", "Paused: no estimate"),
          RainWords.Kind.Paused,
        )
      else -> RainWords.State(Lang.pick("En attente : première estimation dans 15${NBSP}min au plus", "Waiting: first estimate within 15${NBSP}min"), RainWords.Kind.Waiting)
    }

  /** « 20 min », « 2 h », « 3 j » (« 3 d » in English). */
  private fun since(s: Long): String =
    when {
      s < 3600 -> "${(s / 60).coerceAtLeast(1)}${NBSP}min"
      s < 86_400 -> "${s / 3600}${NBSP}h"
      else -> "${s / 86_400}${NBSP}${Lang.pick("j", "d")}"
    }

  /** The right of a line of « Ce qu'elles ont dit »: « aurores, 32 % de 0 h à 1 h · envoyée ». */
  fun toldWhat(e: AlertTold, offsetS: Int): String {
    val from = Words.clock(e.eventUtc, offsetS)
    val span =
      if (Lang.en) e.endUtc?.let { "from $from to ${Words.clock(it, offsetS)}" } ?: "from $from"
      else e.endUtc?.let { "de $from à ${Words.clock(it, offsetS)}" } ?: "dès $from"
    val what =
      if (Lang.en) e.amount?.let { "aurora, ${Math.round(it)}${NBSP}% $span" } ?: "aurora $span"
      else e.amount?.let { "aurores, ${Math.round(it)}${NBSP}% $span" } ?: "aurores $span"
    return "$what · ${outcome(e.outcome)}"
  }

  private fun outcome(o: String): String =
    if (Lang.en) when (o) {
      "sent" -> "sent"
      "quiet" -> "quiet hours, not sent"
      "capped" -> "6 already today, not sent"
      "failed" -> "send failed"
      else -> "not sent"
    } else when (o) {
      "sent" -> "envoyée"
      "quiet" -> "nuit calme, pas envoyée"
      "capped" -> "6 déjà ce jour, pas envoyée"
      "failed" -> "envoi échoué"
      else -> "pas envoyée"
    }
}
