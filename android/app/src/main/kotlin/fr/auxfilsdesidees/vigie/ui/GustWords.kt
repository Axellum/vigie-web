package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.GustAlert
import fr.auxfilsdesidees.vigie.notify.AlertTold
import fr.auxfilsdesidees.vigie.notify.Bells
import fr.auxfilsdesidees.vigie.notify.RuleSeen

/**
 * The words of the alerts of strong gusts and of hail possible at a place (lot 6 of the plan of the alerts, sheet G). The rules
 * they describe are the server's (`gustAlerts.ts` and `gustHail.ts` of the site): from Météo-France's AROME-PI model, 6 hours
 * ahead, once per episode, told again after an hour of calm forecast, nothing from 22:00 to 07:00 for a phone (the morning
 * tells an episode still ahead), 6 at most a day, a rule paused when the forecast could not be read.
 */
object GustWords {
  private const val NBSP = ' '

  /** « Rafales · Lorient ». */
  fun gustTitle(place: String): String = Lang.pick("Rafales · $place", "Gusts · $place")

  /** « Grêle possible · Lorient ». */
  fun hailTitle(place: String): String = Lang.pick("Grêle possible · $place", "Possible hail · $place")

  /** « Plus de 70 km/h · dans les 6 h ». */
  fun gustRule(kmh: Int): String =
    Lang.pick("Plus de ${Units.speed(kmh.toDouble())} · dans les 6${NBSP}h", "Over ${Units.speed(kmh.toDouble())} · within 6${NBSP}h")

  /** « Même petite · dans les 6 h ». */
  val HAIL_RULE: String
    get() = Lang.pick("Même petite · dans les 6${NBSP}h", "Even small · within 6${NBSP}h")

  /** « Rafales et grêle à Lorient »: the title of the sheet. */
  fun sheetTitle(place: String): String = Lang.pick("Rafales et grêle ${Words.at(place)}", "Gusts and hail in $place")

  /** « 70 km/h »: a threshold chip, its unit only on the one chosen (as the sketch). */
  fun chip(kmh: Int, chosen: Boolean): String = if (chosen) Units.speed(kmh.toDouble()) else Units.windFigure(kmh.toDouble())

  /**
   * The summary of the sheet (G): what will happen, in one sentence, for what is ticked ([kmh] null: no gusts; [hail] false: no
   * hail). Null when nothing is ticked.
   */
  fun summary(kmh: Int?, hail: Boolean, place: String): String? {
    if (Lang.en) {
      val what =
        when {
          kmh != null && hail -> "gusts over ${Units.speed(kmh.toDouble())} or hail"
          kmh != null -> "gusts over ${Units.speed(kmh.toDouble())}"
          hail -> "hail"
          else -> return null
        }
      val calm =
        when {
          kmh != null && hail -> "under ${Units.speed((kmh - GustAlert.RETURN_KMH).toDouble())}, no hail"
          kmh != null -> "under ${Units.speed((kmh - GustAlert.RETURN_KMH).toDouble())}"
          else -> "no hail"
        }
      return "Alerts once per episode if AROME-PI forecasts $what in $place within 6${NBSP}h. No new alert until the forecast " +
        "stays calm ($calm) for 1${NBSP}h. Quiet from 22:00 to 07:00: an upcoming episode is reported in the morning. Up to 6 " +
        "alerts per day. If the forecast cannot be read, the alert pauses and says so."
    }
    val what =
      when {
        kmh != null && hail -> "des rafales de plus de ${Units.speed(kmh.toDouble())} ou de la grêle"
        kmh != null -> "des rafales de plus de ${Units.speed(kmh.toDouble())}"
        hail -> "de la grêle"
        else -> return null
      }
    val calm =
      when {
        kmh != null && hail -> "sous ${Units.speed((kmh - GustAlert.RETURN_KMH).toDouble())}, sans grêle"
        kmh != null -> "sous ${Units.speed((kmh - GustAlert.RETURN_KMH).toDouble())}"
        else -> "sans grêle"
      }
    return "Je vous préviens une fois par épisode si AROME-PI prévoit ${Words.at(place)}, dans les 6${NBSP}h, $what. Pas de nouvelle " +
      "alerte avant que la prévision soit redevenue calme ($calm) pendant 1${NBSP}h. Rien de 22${NBSP}h à 7${NBSP}h : un " +
      "épisode encore à venir est dit le matin. 6 alertes au plus par jour. Si la prévision n'est pas lue, l'alerte se met en " +
      "pause et le dit."
  }

  /** What leaves the phone, and where it works. */
  fun privacy(place: String): String =
    Lang.pick(
      "$place est envoyé à Vigie (nom et point à 1${NBSP}km près), comme pour une cloche. Retrouvez l'alerte dans « Mes " +
        "alertes ». France métropolitaine et Corse seulement.",
      "$place is sent to Vigie (name and point within 1${NBSP}km), as for a bell. Find this alert in \"My alerts\". " +
        "Mainland France and Corsica only.",
    )

  /** The source under the title of the sheet. */
  val SOURCE: String
    get() = Lang.pick(
      "D'après le modèle AROME-PI de Météo-France.",
      "From Météo-France's AROME-PI model.",
    )

  /** Said of an alert the server cannot watch, and of one about to be made there ([fr.auxfilsdesidees.vigie.data.AlertZones]). */
  val OUTSIDE: String
    get() = Lang.pick(
      "Hors zone : AROME-PI ne couvre que la France métropolitaine et la Corse",
      "Outside coverage: AROME-PI covers mainland France and Corsica only",
    )

  /**
   * The state of an alert from what the server keeps of it ([rule], null when it keeps none): [on] false, « Coupée ». The
   * times are the phone's ([offsetS], its time zone now).
   */
  fun state(on: Boolean, rule: RuleSeen?, nowUtc: Long, offsetS: Int): RainWords.State =
    when {
      !on -> RainWords.State(Lang.pick("Coupée", "Off"), RainWords.Kind.Off)
      rule == null -> RainWords.State(Lang.pick("Pas encore transmise au serveur de Vigie", "Not sent to the Vigie server yet"), RainWords.Kind.Waiting)
      rule.state == "on" ->
        RainWords.State(
          rule.readUtc?.let { Lang.pick("Active · prévision lue à ${Words.clock(it, offsetS)}", "Active · forecast read at ${Words.clock(it, offsetS)}") }
            ?: Lang.pick("Active", "Active"),
          RainWords.Kind.On,
        )
      rule.state == "paused" ->
        RainWords.State(
          rule.readUtc?.let { Lang.pick("En pause : prévision non lue depuis ${since(nowUtc - it)}", "Paused: forecast unread for ${since(nowUtc - it)}") }
            ?: Lang.pick("En pause : prévision non lue", "Paused: forecast unread"),
          RainWords.Kind.Paused,
        )
      rule.state == "outside" -> RainWords.State(OUTSIDE, RainWords.Kind.Paused)
      else -> RainWords.State(Lang.pick("En attente : première lecture dans 5${NBSP}min au plus", "Waiting: first read within 5${NBSP}min"), RainWords.Kind.Waiting)
    }

  /** « 20 min », « 2 h », « 3 j » (« 3 d » in English). */
  private fun since(s: Long): String =
    when {
      s < 3600 -> "${(s / 60).coerceAtLeast(1)}${NBSP}min"
      s < 86_400 -> "${s / 3600}${NBSP}h"
      else -> "${s / 86_400}${NBSP}${Lang.pick("j", "d")}"
    }

  /** The right of a line of « Ce qu'elles ont dit »: « rafales à 86 km/h dès 15 h 30 · envoyée », « grêle vers 15 h · envoyée ». */
  fun toldWhat(e: AlertTold, offsetS: Int): String {
    val at = Words.clock(e.eventUtc, offsetS)
    val what =
      if (Lang.en) {
        if (e.kind == Bells.GUSTS_SOON) e.amount?.let { "gusts at ${Units.speed(it)} from $at" } ?: "gusts from $at"
        else "possible hail around $at"
      } else {
        if (e.kind == Bells.GUSTS_SOON) e.amount?.let { "rafales à ${Units.speed(it)} dès $at" } ?: "rafales dès $at"
        else "grêle possible vers $at"
      }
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
