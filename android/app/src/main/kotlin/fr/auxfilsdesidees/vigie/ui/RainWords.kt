package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.RainAlert
import fr.auxfilsdesidees.vigie.notify.AlertTold
import fr.auxfilsdesidees.vigie.notify.RuleSeen

/**
 * The words of the rain alerts (« Mes alertes » and its sheets, sketches B1, C1 and D chosen on 30/11/2026). The rules they
 * describe are the server's (`rainAlerts.ts` and `rainSoon.ts` of the site): once per shower of 2 mm/h or
 * more, after 30 minutes without one, nothing from 22:00 to 07:00 for a phone, 6 at most a day, a rule paused when the
 * nowcast could not be read.
 */
object RainWords {
  private const val NBSP = ' '

  /** What a line of « Mes alertes » says of its alert: its state, and whether it is the good news colour. */
  data class State(val text: String, val kind: Kind)

  enum class Kind {
    On,
    Paused,
    Off,
    Waiting,
  }

  /** « Pluie qui arrive · Lorient ». */
  fun title(place: String): String = Lang.pick("Pluie qui arrive · $place", "Incoming rain · $place")

  /** « 15 min avant · une fois par averse ». */
  fun lead(minutes: Int): String =
    Lang.pick("$minutes${NBSP}min avant · une fois par averse", "$minutes${NBSP}min before · once per shower")

  /** « Prévenu · 15 min »: the pill of the rain tile once the alert is set (« Alert on · 15 min » in English). */
  fun told(minutes: Int): String = Lang.pick("Prévenu · $minutes${NBSP}min", "Alert on · $minutes${NBSP}min")

  /** « Prévenu 15 min avant la pluie »: the button of the Détails once the alert is set. */
  fun toldLong(minutes: Int): String =
    Lang.pick("Prévenu $minutes${NBSP}min avant la pluie", "Alert on $minutes${NBSP}min before rain")

  /**
   * The state of an alert from what the server keeps of it ([rule], null when it keeps none): [on] false, « Coupée ». The
   * times are the phone's ([offsetS], its time zone now).
   */
  fun state(alert: RainAlert, rule: RuleSeen?, nowUtc: Long, offsetS: Int): State =
    when {
      !alert.on -> State(Lang.pick("Coupée", "Off"), Kind.Off)
      rule == null -> State(Lang.pick("Pas encore transmise au serveur de Vigie", "Not sent to the Vigie server yet"), Kind.Waiting)
      rule.state == "on" ->
        State(
          rule.readUtc?.let { Lang.pick("Active · pluie lue à ${Words.clock(it, offsetS)}", "Active · rain read at ${Words.clock(it, offsetS)}") }
            ?: Lang.pick("Active", "Active"),
          Kind.On,
        )
      rule.state == "paused" ->
        State(
          rule.readUtc?.let { Lang.pick("En pause : pluie non lue depuis ${since(nowUtc - it)}", "Paused: rain unread for ${since(nowUtc - it)}") }
            ?: Lang.pick("En pause : pluie non lue", "Paused: rain unread"),
          Kind.Paused,
        )
      rule.state == "outside" -> State(OUTSIDE, Kind.Paused)
      else ->
        State(Lang.pick("En attente : première lecture dans 5${NBSP}min au plus", "Waiting: first read within 5${NBSP}min"), Kind.Waiting)
    }

  /** Said of an alert the server cannot watch, and of one about to be made there ([fr.auxfilsdesidees.vigie.data.AlertZones]). */
  val OUTSIDE: String
    get() = Lang.pick("Hors zone : pas de prévision immédiate ici", "Outside coverage: no nowcast here")

  /** « 20 min », « 2 h », « 3 j » (« 3 d » in English). */
  private fun since(s: Long): String =
    when {
      s < 3600 -> "${(s / 60).coerceAtLeast(1)}${NBSP}min"
      s < 86_400 -> "${s / 3600}${NBSP}h"
      else -> "${s / 86_400}${NBSP}${Lang.pick("j", "d")}"
    }

  /** The summary of the sheet that makes an alert (C1): what will happen, in one sentence. */
  fun summary(minutes: Int, place: String): String =
    Lang.pick(
      "Je vous préviens environ $minutes${NBSP}min avant la pluie ${Words.at(place)}, une fois par averse. Pas pour une pluie " +
        "faible (moins de 2${NBSP}mm/h). Rien de 22${NBSP}h à 7${NBSP}h, 6 au plus par jour.",
      "Alerts about $minutes${NBSP}min before rain in $place, once per shower. Not for light rain (under 2${NBSP}mm/h). " +
        "Quiet from 22:00 to 07:00, up to 6 alerts per day.",
    )

  /** The summary of the sheet of a place (D). */
  val RULES: String
    get() = Lang.pick(
      "Une fois par averse, sauf pluie faible (moins de 2${NBSP}mm/h). Rien de 22${NBSP}h à 7${NBSP}h, 6 au plus par jour. " +
        "Si la prévision n'est pas lue, l'alerte se met en pause et le dit.",
      "Once per shower, except light rain (under 2${NBSP}mm/h). Quiet from 22:00 to 07:00, up to 6 alerts per day. " +
        "If the forecast cannot be read, the alert pauses and says so.",
    )

  /** What leaves the phone when an alert is made. */
  fun privacy(place: String): String =
    Lang.pick(
      "$place est envoyé à Vigie (nom et point à 1${NBSP}km près), comme pour une cloche. Retrouvez l'alerte dans « Mes alertes ».",
      "$place is sent to Vigie (name and point within 1${NBSP}km), as for a bell. Find this alert in \"My alerts\".",
    )

  /** The left of a line of « Ce qu'elles ont dit »: « Auj. 9 h 42 », « Hier 22 h 40 », « 28 nov. 16 h 05 » (« 28 Nov 16:05 »). */
  fun toldWhen(t: Long, nowUtc: Long, offsetS: Int): String {
    val time = Words.clock(t, offsetS)
    return when (Words.dayKey(nowUtc, offsetS) - Words.dayKey(t, offsetS)) {
      0L -> "${Lang.pick("Auj.", "Today")} $time"
      1L -> "${Lang.pick("Hier", "Yesterday")} $time"
      else -> "${Words.dayMonth(Words.dayKey(t, offsetS))} $time"
    }
  }

  /** The right of a line: « pluie vers 9 h 55 · envoyée ». */
  fun toldWhat(e: AlertTold, offsetS: Int): String =
    "${Lang.pick("pluie vers", "rain around")} ${Words.clock(e.eventUtc, offsetS)} · ${outcome(e.outcome)}"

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
