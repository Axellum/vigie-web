package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.GoAnswer
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard

/** What an answer of « J'y vais ou pas ? » is of. */
internal enum class GoSubject { Beach, Mountain, Trip }

/**
 * The words of an answer of « J'y vais ou pas ? », those of the site (`src/lib/goOrNotWords.ts`): « Plutôt oui » ([head]), « de 14 h à
 * 17 h » ([line]), « Pluie vers 18 h » ([more]). The name of a warning is the one the head of the same page gives it.
 */
internal data class GoWords(val head: String, val line: String? = null, val more: String? = null) {
  /** The whole block in one sentence, for a screen reader, which does not see the picture: [of] what, its [name], its day. */
  fun spoken(of: GoSubject, name: String, tomorrow: Boolean): String {
    val what =
      when (of) {
        GoSubject.Beach -> Lang.pick("la plage", "the beach")
        GoSubject.Mountain -> Lang.pick("la montagne", "the mountain")
        GoSubject.Trip -> Lang.pick("le trajet", "the trip")
      }
    val about = listOfNotNull(what, name.takeIf { it.isNotBlank() }, TOMORROW().takeIf { tomorrow }).joinToString(", ")
    val answer = listOfNotNull(head, line?.replaceFirstChar { it.lowercase() }).joinToString(", ")
    return TITLE() + " " + about.replaceFirstChar { it.uppercase() } + Lang.pick("$NBSP: ", ": ") + answer + "." + (more?.let { " $it." } ?: "")
  }

  companion object {
    private const val NBSP = '\u00A0'

    private val TITLE = { Lang.pick("J’y vais ou pas$NBSP?", "Shall I go or not?") }
    val TOMORROW = { Lang.pick("demain", "tomorrow") }

    /** The hour of a departure: « 8 h », « 7 h 30 »; « 08:00 » in English. */
    fun time(t: Long, offsetS: Int): String = if (Math.floorMod(t + offsetS, 3600L) < 60) HomeBoard.hourOnly(t, offsetS) else Words.clock(t, offsetS)

    /** [leavesUtc]: the departure of the trip the answer is for, when it does not leave now; it is told whatever the answer is. */
    fun of(a: GoAnswer, offsetS: Int, leavesUtc: Long? = null): GoWords {
      if (leavesUtc != null) {
        val leaves = time(leavesUtc, offsetS)
        val later = (a as? GoAnswer.Wait)?.minutes?.let { time(leavesUtc + it * 60, offsetS) }
        val said = if (later == null) of(a, offsetS) else GoWords(of(a, offsetS).head, Lang.pick("Partez plutôt à $later", "Better leave at $later"))
        return said.copy(more = Lang.pick("Départ $leaves", "Leaving at $leaves"))
      }
      fun hour(t: Long) = HomeBoard.hourOnly(t, offsetS)
      return when (a) {
        is GoAnswer.Warned -> {
          val what = Vigil.label(a.warning.phenomenon, a.warning.event)
          GoWords(
            Lang.pick("Plutôt non", "Rather not"),
            if (a.warning.level == "RED") Lang.pick("Vigilance rouge$NBSP: $what", "Red warning: $what") else Lang.pick("Vigilance orange$NBSP: $what", "Orange warning: $what"),
          )
        }
        is GoAnswer.Unknown ->
          GoWords(
            Lang.pick("On ne sait pas", "We don’t know"),
            when (a.what) {
              GoAnswer.Unread.Warnings -> Lang.pick("Vigilances non lues", "Warnings not read")
              GoAnswer.Unread.Rain -> Lang.pick("Pluie non lue", "Rain not read")
              GoAnswer.Unread.Gusts -> Lang.pick("Vent non lu", "Wind not read")
              GoAnswer.Unread.Hail -> Lang.pick("Grêle non lue", "Hail not read")
              GoAnswer.Unread.Bulletin -> Lang.pick("Bulletin d’avalanche pas lu", "Avalanche bulletin not read")
              GoAnswer.Unread.BulletinTomorrow -> Lang.pick("Bulletin d’avalanche de demain pas encore connu", "Tomorrow’s avalanche bulletin not known yet")
              GoAnswer.Unread.NoBulletin -> Lang.pick("Pas de bulletin d’avalanche", "No avalanche bulletin")
              GoAnswer.Unread.Top -> Lang.pick("Météo du sommet non lue", "Weather at the top not read")
              GoAnswer.Unread.Sky -> Lang.pick("Ciel du sommet non lu", "Sky at the top not read")
              GoAnswer.Unread.Cold -> Lang.pick("Froid du sommet non lu", "Cold at the top not read")
            },
          )
        is GoAnswer.Yes -> {
          val hours = Lang.pick("de ${hour(a.fromUtc)} à ${hour(a.toUtc)}", "from ${hour(a.fromUtc)} to ${hour(a.toUtc)}")
          GoWords(
            Lang.pick("Plutôt oui", "Rather yes"),
            if (a.mountain?.veryCold == true) Lang.pick("$hours, très froid", "$hours, very cold") else if (a.cool) Lang.pick("$hours, frais", "$hours, cool") else hours,
            if (a.mountain != null) Lang.pick("Vent au sommet non lu", "Wind at the top not read") else a.rainUtc?.let { Lang.pick("Pluie vers ${hour(it)}", "Rain around ${hour(it)}") },
          )
        }
        is GoAnswer.Wait -> GoWords(Lang.pick("Attendez", "Wait"), a.minutes?.let { "$it${NBSP}minutes" } ?: Lang.pick("Averse en cours", "Shower under way"))
        is GoAnswer.No ->
          GoWords(
            Lang.pick("Plutôt non", "Rather not"),
            when (a.why) {
              GoAnswer.Why.Rain -> Lang.pick("Trop de pluie", "Too much rain")
              GoAnswer.Why.Storm -> Lang.pick("Orages prévus", "Storms forecast")
              GoAnswer.Why.Hail -> Lang.pick("Grêle prévue", "Hail forecast")
              GoAnswer.Why.Gusts -> Lang.pick("Fortes rafales", "Strong gusts")
              GoAnswer.Why.Avalanche -> Lang.pick("Avalanches$NBSP: ${a.level} sur 5", "Avalanches: ${a.level} out of 5")
              GoAnswer.Why.Snow -> Lang.pick("Forte neige", "Heavy snow")
              GoAnswer.Why.Fog -> Lang.pick("Brouillard au sommet", "Fog at the top")
              GoAnswer.Why.Cold -> Lang.pick("Froid extrême", "Extreme cold")
            },
            if (a.why == GoAnswer.Why.Avalanche) Lang.pick("Surtout hors des pistes", "Mostly off the runs") else null,
          )
        GoAnswer.Wet -> GoWords(Lang.pick("Pluie sur la route", "Rain on the road"))
        GoAnswer.Dry -> GoWords(Lang.pick("Plutôt oui", "Rather yes"), Lang.pick("Pas de pluie prévue", "No rain forecast"))
      }
    }
  }
}
