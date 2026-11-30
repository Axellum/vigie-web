package fr.auxfilsdesidees.vigie.ui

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
  fun gustTitle(place: String): String = "Rafales · $place"

  /** « Grêle possible · Lorient ». */
  fun hailTitle(place: String): String = "Grêle possible · $place"

  /** « Plus de 70 km/h · dans les 6 h ». */
  fun gustRule(kmh: Int): String = "Plus de $kmh${NBSP}km/h · dans les 6${NBSP}h"

  /** « Même petite · dans les 6 h ». */
  const val HAIL_RULE = "Même petite · dans les 6${NBSP}h"

  /** « Rafales et grêle à Lorient »: the title of the sheet. */
  fun sheetTitle(place: String): String = "Rafales et grêle à $place"

  /** « 70 km/h »: a threshold chip, its unit only on the one chosen (as the sketch). */
  fun chip(kmh: Int, chosen: Boolean): String = if (chosen) "$kmh${NBSP}km/h" else "$kmh"

  /**
   * The summary of the sheet (G): what will happen, in one sentence, for what is ticked ([kmh] null: no gusts; [hail] false: no
   * hail). Null when nothing is ticked.
   */
  fun summary(kmh: Int?, hail: Boolean, place: String): String? {
    val what =
      when {
        kmh != null && hail -> "des rafales de plus de $kmh${NBSP}km/h ou de la grêle"
        kmh != null -> "des rafales de plus de $kmh${NBSP}km/h"
        hail -> "de la grêle"
        else -> return null
      }
    val calm =
      when {
        kmh != null && hail -> "sous ${kmh - GustAlert.RETURN_KMH}${NBSP}km/h, sans grêle"
        kmh != null -> "sous ${kmh - GustAlert.RETURN_KMH}${NBSP}km/h"
        else -> "sans grêle"
      }
    return "Je vous préviens une fois par épisode si AROME-PI prévoit à $place, dans les 6${NBSP}h, $what. Pas de nouvelle " +
      "alerte avant que la prévision soit redevenue calme ($calm) pendant 1${NBSP}h. Rien de 22${NBSP}h à 7${NBSP}h : un " +
      "épisode encore à venir est dit le matin. 6 alertes au plus par jour. Si la prévision n'est pas lue, l'alerte se met en " +
      "pause et le dit."
  }

  /** What leaves the phone, and where it works. */
  fun privacy(place: String): String =
    "$place est envoyé à Vigie (nom et point à 1${NBSP}km près), comme pour une cloche. Retrouvez l'alerte dans « Mes " +
      "alertes ». France métropolitaine et Corse seulement."

  /** The source under the title of the sheet. */
  const val OFFICIAL = "Une alerte calculée par Vigie d'après le modèle AROME-PI de Météo-France, pas une vigilance officielle."

  /**
   * The state of an alert from what the server keeps of it ([rule], null when it keeps none): [on] false, « Coupée ». The
   * times are the phone's ([offsetS], its time zone now).
   */
  fun state(on: Boolean, rule: RuleSeen?, nowUtc: Long, offsetS: Int): RainWords.State =
    when {
      !on -> RainWords.State("Coupée", RainWords.Kind.Off)
      rule == null -> RainWords.State("Pas encore transmise au serveur de Vigie", RainWords.Kind.Waiting)
      rule.state == "on" ->
        RainWords.State(rule.readUtc?.let { "Active · prévision lue à ${Words.clock(it, offsetS)}" } ?: "Active", RainWords.Kind.On)
      rule.state == "paused" ->
        RainWords.State(
          rule.readUtc?.let { "En pause : prévision non lue depuis ${since(nowUtc - it)}" } ?: "En pause : prévision non lue",
          RainWords.Kind.Paused,
        )
      rule.state == "outside" -> RainWords.State("Hors zone : AROME-PI ne couvre que la France métropolitaine et la Corse", RainWords.Kind.Paused)
      else -> RainWords.State("En attente : première lecture dans 5${NBSP}min au plus", RainWords.Kind.Waiting)
    }

  /** « 20 min », « 2 h », « 3 j ». */
  private fun since(s: Long): String =
    when {
      s < 3600 -> "${(s / 60).coerceAtLeast(1)}${NBSP}min"
      s < 86_400 -> "${s / 3600}${NBSP}h"
      else -> "${s / 86_400}${NBSP}j"
    }

  /** The right of a line of « Ce qu'elles ont dit »: « rafales à 86 km/h dès 15 h 30 · envoyée », « grêle vers 15 h · envoyée ». */
  fun toldWhat(e: AlertTold, offsetS: Int): String {
    val at = Words.clock(e.eventUtc, offsetS)
    val what =
      if (e.kind == Bells.GUSTS_SOON) e.amount?.let { "rafales à ${Math.round(it)}${NBSP}km/h dès $at" } ?: "rafales dès $at"
      else "grêle possible vers $at"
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
