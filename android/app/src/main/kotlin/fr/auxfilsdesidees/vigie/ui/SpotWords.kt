package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.notify.AlertTold
import fr.auxfilsdesidees.vigie.notify.Bells
import fr.auxfilsdesidees.vigie.notify.RuleSeen
import java.util.Locale

/**
 * The words of the alerts on a spot or a ski area (lot 4 of the plan of the alerts, sketches E and F): the good slot of an
 * activity, told the evening before at 19:00 and in the morning at 07:00 (Paris), and the fresh snow at the top of a ski area.
 * The rules they describe are the server's (`spotAlerts.ts` of the site): a « good » verdict of 2 hours of daylight or more,
 * once per slot; 10 to 30 cm in 48 hours, once per snowfall, nothing from 22:00 to 07:00 (kept for the morning); 6 alerts at
 * most a day, every kind together; a rule paused when the forecast could not be read.
 */
object SpotWords {
  private const val NBSP = ' '

  /** The activities a slot can be asked for, in the order of the Mer tab. */
  val ACTIVITIES = listOf("surf", "kite", "boat", "shore_fishing")

  /** The same, in a sentence: « le surf », « le kite », « le bateau », « la pêche à pied ». */
  private fun activityIn(id: String): String =
    when (id) {
      "surf" -> "le surf"
      "kite" -> "le kite"
      "boat" -> "le bateau"
      "shore_fishing" -> "la pêche à pied"
      else -> id
    }

  /** « Créneau surf · Hossegor ». */
  fun slotTitle(activity: String, place: String): String = "Créneau ${activityIn(activity).substringAfter(' ')} · $place"

  /** « « bon » 2 h de jour · la veille à 19 h et le matin à 7 h ». */
  fun slotRule(evening: Boolean, morning: Boolean): String = "« bon » 2${NBSP}h de jour · ${rounds(evening, morning)}"

  /** « la veille à 19 h et le matin à 7 h », or one of them. */
  fun rounds(evening: Boolean, morning: Boolean): String =
    when {
      evening && morning -> "la veille à 19${NBSP}h et le matin à 7${NBSP}h"
      evening -> "la veille à 19${NBSP}h"
      else -> "le matin à 7${NBSP}h"
    }

  /** « Neige fraîche · Cauterets ». */
  fun snowTitle(place: String): String = "Neige fraîche · $place"

  /** « 15 cm ou plus en 48 h, en haut ». */
  fun snowRule(cm: Int): String = "$cm${NBSP}cm ou plus en 48${NBSP}h, en haut"

  /** The summary of the sheet of a slot (E). */
  fun slotSummary(activity: String, place: String, evening: Boolean, morning: Boolean): String =
    "Je vous préviens ${rounds(evening, morning)} si un créneau « bon » d'au moins 2${NBSP}h de jour s'ouvre pour " +
      "${activityIn(activity)} à $place. Une fois par créneau ; 6 alertes au plus par jour. Si la prévision n'est pas lue, " +
      "l'alerte se met en pause et le dit."

  /** The summary of the sheet of the fresh snow (F): [topM], the height of the top of the area, when known. */
  fun snowSummary(cm: Int, place: String, topM: Int?): String =
    "Je vous préviens quand $cm${NBSP}cm de neige ou plus sont prévus en 48${NBSP}h en haut de $place" +
      (topM?.let { " (${thousands(it)}${NBSP}m)" } ?: "") +
      ". Une fois par épisode de neige ; rien de 22${NBSP}h à 7${NBSP}h (gardé pour le matin) ; 6 alertes au plus par jour."

  /** What leaves the phone when an alert on a spot or an area is made. */
  fun privacy(spot: Boolean): String =
    (if (spot) "Le spot" else "Le domaine") + " est envoyé à Vigie (son nom, pas votre position). Retrouvez l'alerte dans « Mes alertes »."

  /** « 2 420 ». */
  fun thousands(n: Int): String = n.toString().reversed().chunked(3).joinToString(NBSP.toString()).reversed()

  /**
   * The state of an alert from what the server keeps of it ([rule], null when it keeps none): [on] false, « Coupée ». [snow]:
   * the words of the snow, else of the sea. The times are the phone's ([offsetS], its time zone now).
   */
  fun state(on: Boolean, snow: Boolean, rule: RuleSeen?, nowUtc: Long, offsetS: Int): RainWords.State {
    val what = if (snow) "neige" else "prévision"
    return when {
      !on -> RainWords.State("Coupée", RainWords.Kind.Off)
      rule == null -> RainWords.State("Pas encore transmise au serveur de Vigie", RainWords.Kind.Waiting)
      rule.state == "on" ->
        RainWords.State(rule.readUtc?.let { "Active · $what lue à ${Words.clock(it, offsetS)}" } ?: "Active", RainWords.Kind.On)
      rule.state == "paused" ->
        RainWords.State(
          rule.readUtc?.let { "En pause : $what non lue depuis ${since(nowUtc - it)}" } ?: "En pause : $what non lue",
          RainWords.Kind.Paused,
        )
      rule.state == "outside" ->
        RainWords.State(if (snow) "Domaine que Vigie ne lit pas" else "Vigie ne juge pas cette activité ici", RainWords.Kind.Paused)
      else -> RainWords.State("En attente : première lecture dans 5${NBSP}min au plus", RainWords.Kind.Waiting)
    }
  }

  /** « 20 min », « 2 h », « 3 j ». */
  private fun since(s: Long): String =
    when {
      s < 3600 -> "${(s / 60).coerceAtLeast(1)}${NBSP}min"
      s < 86_400 -> "${s / 3600}${NBSP}h"
      else -> "${s / 86_400}${NBSP}j"
    }

  /**
   * The right of a line of « Ce qu'elles ont dit »: « surf bon de 8 h à 11 h · envoyé », « 22 cm de neige en 48 h ·
   * envoyée ». A slot of another day than the one it was told names its day: « surf bon mar. de 8 h à 11 h ».
   */
  fun toldWhat(e: AlertTold, offsetS: Int): String {
    val what =
      if (e.kind == Bells.ACTIVITY_SLOT) {
        val day = Words.dayKey(e.eventUtc, offsetS)
        val other = day != Words.dayKey(e.toldUtc, offsetS)
        Words.activity(e.activity ?: "").lowercase(Locale.FRENCH) + " bon" + (if (other) " ${Words.dayShort(day).lowercase(Locale.FRENCH)}" else "") +
          (e.endUtc?.let { " de ${Words.hour(e.eventUtc, offsetS)} à ${Words.hour(it, offsetS)}" } ?: " à ${Words.hour(e.eventUtc, offsetS)}")
      } else {
        e.amount?.let { "${Math.round(it)}${NBSP}cm de neige en 48${NBSP}h" } ?: "neige fraîche"
      }
    return "$what · ${outcome(e.outcome, e.kind == Bells.ACTIVITY_SLOT)}"
  }

  private fun outcome(o: String, slot: Boolean): String {
    val sent = if (slot) "envoyé" else "envoyée"
    return when (o) {
      "sent" -> sent
      "quiet" -> "nuit calme, pas $sent"
      "capped" -> "6 déjà ce jour, pas $sent"
      "failed" -> "envoi échoué"
      else -> "pas $sent"
    }
  }
}
