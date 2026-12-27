package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.MoonPhase
import fr.auxfilsdesidees.vigie.data.MoonSun
import fr.auxfilsdesidees.vigie.data.PortNow
import fr.auxfilsdesidees.vigie.data.PortTide
import fr.auxfilsdesidees.vigie.data.TideForce
import fr.auxfilsdesidees.vigie.data.TidePort
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.data.TideView
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The words the map of the tides puts together: hours at the phone's clock ([TimeZone]), the sentence over the key of a view, the
 * labels of the ports, why the tides of these days are great or small. The site's `src/lib/tideText.ts` and `tidePins.ts`, in the
 * same words.
 */
internal object TideWords {
  private const val NBSP = '\u00a0'

  /** A time as people say it: « 17 h 05 », « 17:05 » in English. */
  fun clock(t: Long, zone: TimeZone): String = Words.clock(t, offset(t, zone))

  /** An hour of the clock, for the lines of the hours to come: « 17 h », « 17:00 » in English. */
  fun hour(t: Long, zone: TimeZone): String {
    val s = Math.floorMod(t + offset(t, zone), 86_400L)
    // Where the clocks are half an hour off the others, the hour alone would be wrong.
    return if (Lang.en || s % 3600 != 0L) clock(t, zone) else "${s / 3600}${NBSP}h"
  }

  /** The day of an instant: « mardi 22 déc. », « Tuesday 22 Dec » in English. */
  fun day(t: Long, zone: TimeZone): String {
    val key = Words.dayKey(t, offset(t, zone))
    return "${Words.dayName(key)} ${Words.dayMonth(key)}"
  }

  /** The day of an instant, short: « aujourd’hui », « demain », « jeu. 24 »; « today », « tomorrow », « Thu 24 » in English. */
  fun dayOf(t: Long, now: Long, zone: TimeZone): String {
    val key = Words.dayKey(t, offset(t, zone))
    return when (key - Words.dayKey(now, offset(now, zone))) {
      0L -> Lang.pick("aujourd’hui", "today")
      1L -> Lang.pick("demain", "tomorrow")
      else -> "${Lang.pick(Words.dayShort(key).lowercase(Locale.ROOT), Words.dayShort(key))}$NBSP${Words.dayOfMonth(key)}"
    }
  }

  /** That day and the hour: « demain · 17 h 05 ». */
  fun moment(t: Long, now: Long, zone: TimeZone): String = "${dayOf(t, now, zone)} · ${clock(t, zone)}"

  /** How long, in hours and minutes: « 8 h 06 », « 8 h 06 min » in English. */
  fun lasting(s: Long): String {
    val min = (s / 60.0).roundToLong()
    val words = "${min / 60}${NBSP}h$NBSP${(min % 60).toString().padStart(2, '0')}"
    return Lang.pick(words, "$words${NBSP}min")
  }

  /** A height of tide, always to the tenth, so that a column of them lines up: « 8,0 m », « 8.0 m » in English. */
  fun metres(m: Double): String = "${tenths(m)}$NBSP${Units.seaUnit()}"

  /** A height above or under the mean level of the sea: « +2,3 m », « −2,2 m ». */
  fun level(m: Double): String = "${if (Units.height.of(m) >= 0.05) "+" else if (Units.height.of(m) <= -0.05) "−" else ""}${tenths(abs(m))}$NBSP${Units.seaUnit()}"

  private fun tenths(m: Double): String = String.format(Locale.ROOT, "%.1f", Units.height.of(m)).let { if (Lang.en) it else it.replace('.', ',') }

  /** What a gauge measures more or less than computed: « +17 cm », « −4 cm ». */
  fun gap(cm: Int): String = "${if (cm > 0) "+" else if (cm < 0) "−" else ""}${abs(cm)}${NBSP}cm"

  /** « à Brest », « au Havre »; « at Brest », « at Le Havre ». */
  fun at(name: String): String = if (Lang.en) "at $name" else if (name.startsWith("Le ")) "au ${name.drop(3)}" else "à $name"

  // ----------------------------------------------------------------------------------------------------- the labels of the ports

  /** What a label says under the port's name; null when the instant is outside what the API gave. */
  fun pin(view: TideView, now: PortNow?, zone: TimeZone): String? {
    if (now == null) return null
    if (view == TideView.Range) return metres(now.rangeM)
    if (now.rangeM < TidePorts.HARDLY_ANY_M) return Lang.pick("presque pas de marée", "hardly any tide")
    if (view == TideView.When) return now.nextHigh?.let { high(clock(it.timeUtc, zone)) }
    if (now.slack) return if (now.full > 0.5) Lang.pick("haute, étale", "high, slack water") else Lang.pick("basse, étale", "low, slack water")
    val time = clock(now.next.timeUtc, zone)
    return if (now.rising) "↑ ${high(time)}" else "↓ ${low(time)}"
  }

  private fun high(time: String) = Lang.pick("haute à $time", "high at $time")

  private fun low(time: String) = Lang.pick("basse à $time", "low at $time")

  /** The state of a port in full: « marée montante, haute à 15 h 25 », « haute, étale ». */
  fun state(now: PortNow?, zone: TimeZone): String? {
    val said = pin(TideView.Now, now, zone)?.removePrefix("↑ ")?.removePrefix("↓ ") ?: return null
    if (now == null || now.slack || now.rangeM < TidePorts.HARDLY_ANY_M) return said
    return (if (now.rising) Lang.pick("marée montante", "rising tide") else Lang.pick("marée descendante", "falling tide")) + ", $said"
  }

  // --------------------------------------------------------------------------------------------------------------- the sentence

  /**
   * What is said in one sentence above the key of a view, with the tides of the ports in view (none away from their coasts). The
   * words between two `*` are the ones to stress.
   */
  fun sentence(view: TideView, t: Long, ports: List<PortTide>): String {
    val now = TidePorts.ALL.mapNotNull { port -> ports.firstOrNull { it.id == port.id }?.let { TidePorts.now(it.extremes, t) }?.let { port to it } }
    return when (view) {
      TideView.When -> {
        val ends = TidePorts.journeyEnds(TidePorts.journey(ports, t))
        if (ends == null)
          Lang.pick(
            "La pleine mer est une *vague qui voyage* : chaque trait dit quand elle y passe.",
            "High water is a *wave that travels*: each line shows when it comes by.",
          )
        else {
          val time = lasting(ends.second.timeUtc - ends.first.timeUtc)
          Lang.pick(
            "La pleine mer est une *vague qui voyage* : $time pour aller de ${ends.first.name} à ${ends.second.name}.",
            "High water is a *wave that travels*: $time to go from ${ends.first.name} to ${ends.second.name}.",
          )
        }
      }
      TideView.Range -> {
        val most = now.maxByOrNull { it.second.rangeM }
        val least = now.minByOrNull { it.second.rangeM }
        if (most != null && least != null && most.second.rangeM > 2 * least.second.rangeM) {
          val (up, there) = metres(most.second.rangeM) to at(most.first.name)
          val (little, here) = metres(least.second.rangeM) to at(least.first.name)
          Lang.pick(
            "L’eau monte de *$up* $there, et de *$little* $here, sous la même Lune.",
            "The water rises *$up* $there and *$little* $here, under the same Moon.",
          )
        } else
          Lang.pick(
            "De *quelques centimètres* à *plus de dix mètres* selon les côtes, sous la même Lune.",
            "From *a few centimetres* to *over ten metres* by coast, under the same Moon.",
          )
      }
      TideView.Now -> nowSentence(now.filter { it.second.rangeM >= TidePorts.HARDLY_ANY_M })
    }
  }

  private fun nowSentence(real: List<Pair<TidePort, PortNow>>): String {
    fun names(list: List<Pair<TidePort, PortNow>>, most: Int = 3) = joined(list.sortedBy { it.first.rank }.take(most).map { at(it.first.name) })
    val high = real.filter { it.second.full > 0.85 }
    val low = real.filter { it.second.full < 0.15 }
    if (high.isNotEmpty() && low.isNotEmpty())
      return Lang.pick(
        "La mer est *haute* ${names(high, 2)}, et au même moment *basse* ${names(low, 2)}.",
        "The sea is *high* ${names(high, 2)} and, at the same moment, *low* ${names(low, 2)}.",
      )
    if (high.isNotEmpty()) return Lang.pick("La mer est *haute* ${names(high)}.", "The sea is *high* ${names(high)}.")
    if (low.isNotEmpty()) return Lang.pick("La mer est *basse* ${names(low)}.", "The sea is *low* ${names(low)}.")
    val first = real.firstOrNull()
      ?: return Lang.pick(
        "La mer est *haute* dans le bleu et, au même moment, *basse* dans le sable.",
        "The sea is *high* in the blue and, at the same moment, *low* in the sand.",
      )
    fun way(p: PortNow) = if (p.rising) Lang.pick("monte", "rising") else Lang.pick("descend", "falling")
    val last = real.last()
    val (one, here) = way(first.second) to at(first.first.name)
    if (real.size == 1) return Lang.pick("La mer *$one* $here.", "The sea is *$one* $here.")
    val (other, there) = way(last.second) to at(last.first.name)
    // Two ports that say the same: one verb for both.
    if (one == other) return Lang.pick("La mer *$one* ${joined(listOf(here, there))}.", "The sea is *$one* ${joined(listOf(here, there))}.")
    return Lang.pick("La mer *$one* $here et *$other* $there.", "The sea is *$one* $here and *$other* $there.")
  }

  private fun joined(words: List<String>): String =
    if (words.size > 1) words.dropLast(1).joinToString(", ") + Lang.pick(" et ", " and ") + words.last() else words.joinToString("")

  // --------------------------------------------------------------------------------------------------------------------- the why

  /**
   * The Moon and the Sun, then the Moon alone, in two sentences: why the tides of these days are great or small. [delayed]: whether
   * the sea follows the Moon by about two days here, as it does on the coasts of France.
   */
  fun why(t: Long, delayed: Boolean): String {
    val sky = MoonSun.at(t)
    val line = MoonSun.inLine(sky.elongation)
    val was = MoonSun.inLine(MoonSun.at(t - 155_520).elongation)
    val pull =
      when {
        delayed && was > 0.93 && line < 0.93 ->
          Lang.pick(
            "La Lune et le Soleil étaient dans le même axe il y a deux jours ; la mer suit avec ce retard.",
            "The Moon and the Sun were in line two days ago; the sea follows with that delay.",
          )
        delayed && was < 0.35 && line >= 0.35 ->
          Lang.pick(
            "La Lune et le Soleil tiraient à angle droit il y a deux jours ; la mer suit avec ce retard.",
            "The Moon and the Sun pulled at right angles two days ago; the sea follows with that delay.",
          )
        line > 0.9 -> Lang.pick("La Lune et le Soleil tirent dans le même axe.", "The Moon and the Sun pull in line.")
        line < 0.45 -> Lang.pick("La Lune et le Soleil tirent à angle droit.", "The Moon and the Sun pull at right angles.")
        else -> Lang.pick("La Lune et le Soleil tirent en partie ensemble.", "The Moon and the Sun pull partly together.")
      }
    val thousands = (sky.moonKm / 1000).roundToInt()
    val km = Lang.pick("$thousands${NBSP}000${NBSP}km", "$thousands,000${NBSP}km")
    val far =
      when {
        sky.moonKm < 368_000 -> Lang.pick("La Lune est proche ($km).", "The Moon is close ($km).")
        sky.moonKm > 398_000 -> Lang.pick("La Lune est loin ($km).", "The Moon is far ($km).")
        else -> Lang.pick("La Lune est à distance moyenne ($km).", "The Moon is at its usual distance ($km).")
      }
    return "$pull $far"
  }

  fun moon(phase: MoonPhase): String =
    when (phase) {
      MoonPhase.New -> Lang.pick("nouvelle lune", "new moon")
      MoonPhase.WaxingCrescent -> Lang.pick("premier croissant", "waxing crescent")
      MoonPhase.FirstQuarter -> Lang.pick("premier quartier", "first quarter")
      MoonPhase.WaxingGibbous -> Lang.pick("lune gibbeuse croissante", "waxing gibbous")
      MoonPhase.Full -> Lang.pick("pleine lune", "full moon")
      MoonPhase.WaningGibbous -> Lang.pick("lune gibbeuse décroissante", "waning gibbous")
      MoonPhase.LastQuarter -> Lang.pick("dernier quartier", "last quarter")
      MoonPhase.WaningCrescent -> Lang.pick("dernier croissant", "waning crescent")
    }

  fun force(force: TideForce): String =
    when (force) {
      TideForce.Great -> Lang.pick("grandes marées", "great tides")
      TideForce.Strong -> Lang.pick("marées moyennes à fortes", "average to strong tides")
      TideForce.Modest -> Lang.pick("marées modestes", "modest tides")
      TideForce.Small -> Lang.pick("petites marées", "small tides")
    }

  private fun offset(t: Long, zone: TimeZone): Int = zone.getOffset(t * 1000) / 1000
}
