package fr.auxfilsdesidees.vigie.ui.runs

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.MassifAir
import fr.auxfilsdesidees.vigie.data.Run
import fr.auxfilsdesidees.vigie.data.RunGround
import fr.auxfilsdesidees.vigie.data.RunHourAdvice
import fr.auxfilsdesidees.vigie.data.RunCloud
import fr.auxfilsdesidees.vigie.data.RunReason.Kind
import fr.auxfilsdesidees.vigie.data.RunRule
import fr.auxfilsdesidees.vigie.data.RunStep
import fr.auxfilsdesidees.vigie.data.RunTime
import fr.auxfilsdesidees.vigie.data.RunsAdvice
import fr.auxfilsdesidees.vigie.data.RunsDay
import fr.auxfilsdesidees.vigie.data.RunsHour
import fr.auxfilsdesidees.vigie.data.RunsPlan
import fr.auxfilsdesidees.vigie.data.RunsWeather
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

private const val NBSP = '\u00A0'

/** What the page says of a day on the runs, worked out from its hours: the sentence, the three figures, what to beware of. */
internal object RunsBrief {
  /** What an hour is on a run, in its square of the table. */
  enum class Cell {
    Sun,
    Veiled,
    Hidden,
    Shade,
    Rain,
    Windy,
    TooWindy,
  }

  /** A line or two under a small title; [tone], a name of the palette; [loud]: framed in it. */
  class Figure(val title: String, val value: String, val detail: String, val tone: String? = null)

  enum class Trap {
    Wind,
    Cloud,
  }

  class Warning(val of: Trap, val title: String, val text: String, val strong: Boolean)

  // ------------------------------------------------------------------------------------------------------------ the hours

  /** How much of the sun the clouds let by, at a height; null, not known. */
  fun through(w: RunsWeather, h: RunsHour, z: Double): Double? = w.at(z, h.top.cloudCoverPct, h.foot.cloudCoverPct)?.let { (1 - 0.78 * (it / 100).pow(1.35)).coerceIn(0.15, 1.0) }

  fun cell(a: RunHourAdvice): Cell {
    val by = a.through ?: 0.0
    return when {
      a.gustKmh >= 62 -> Cell.TooWindy
      a.reasons.any { it.kind == Kind.Rain } -> Cell.Rain
      a.gustKmh >= 50 -> Cell.Windy
      a.cloud == RunCloud.Inside -> Cell.Hidden
      a.sunShare < 0.34 -> Cell.Shade
      a.sunShare * by >= 0.6 -> Cell.Sun
      by >= 0.25 -> Cell.Veiled
      else -> Cell.Hidden
    }
  }

  /** From where up the mountain is likely in the cloud (m); null, nowhere or not known. */
  fun cloudFrom(w: RunsWeather, h: RunsHour): Int? {
    var z = w.footM
    while (z <= w.topM) {
      val low = w.at(z.toDouble(), h.top.cloudLowPct, h.foot.cloudLowPct) ?: return null
      val t = w.at(z.toDouble(), h.top.tempC, h.foot.tempC) ?: return null
      val dew = w.at(z.toDouble(), h.top.dewPointC, h.foot.dewPointC) ?: return null
      if (low >= 90 && t - dew < 0.8) return z
      z += 25
    }
    return null
  }

  /** Where it is 0 °C between the two ends (m); null when it is over or under both. */
  fun zero(w: RunsWeather, h: RunsHour): Int? {
    val top = h.top.tempC ?: return null
    val foot = h.foot.tempC ?: return null
    return if (foot > 0 && top < 0) (w.footM + foot / (foot - top) * (w.topM - w.footM)).roundToInt() else null
  }

  /** The snow still to fall at a height until an hour (cm): a millimetre of water for a centimetre, where it is 0.5 °C or less. A rough sum, said « environ ». */
  fun toFall(w: RunsWeather, from: Long, until: Long, z: Double): Double =
    w.hours.filter { it.ts in from..until }.sumOf { h -> if ((w.at(z, h.top.tempC, h.foot.tempC) ?: 9.0) <= 0.5) w.at(z, h.top.rainMm, h.foot.rainMm) ?: 0.0 else 0.0 }

  // --------------------------------------------------------------------------------------------------------- the sentence

  /** The day in two lines, from what weighs most: no snow at all, the wind, the snow that lacks low down, the cloud, the rain, the cold, then the sky. */
  fun sentence(w: RunsWeather, day: RunsDay, plan: RunsPlan, soon: Boolean): Pair<String, String> {
    val hours = day.hours
    val runs = day.judged
    val lacking = day.out.values.count { it.step == RunStep.Snow }
    val sky = skyTurns(w, hours)
    if (runs > 0 && lacking == runs) return Lang.pick("Presque pas de neige sur les pistes", "Hardly any snow on the runs") to Lang.pick("Neige naturelle estimée ; la neige de culture n’est pas comptée.", "Natural snow, estimated; machine-made snow is not counted.")
    val snowFrom = if (lacking < runs * 0.15 || lacking == 0) null else (w.footM..w.topM step 50).firstOrNull { (RunRule.depthAt(w.snow, it.toDouble()) ?: 0.0) >= RunGround.THIN_CM }?.takeIf { it > w.footM + 100 }?.let { NearbyBoard.metres(up(it)) }
    val ridge = hours.mapNotNull { h -> w.ridge(h)?.let { h to it.first } }
    val worst = ridge.maxOfOrNull { it.second } ?: 0.0
    val named = day.morning.isNotEmpty() || day.afternoon.isNotEmpty()
    // Before the snow: it must never send anyone up into the wind.
    if (worst >= 62) {
      val storm = worst >= RunRule.RIDGE_KMH
      val strong = ridge.filter { it.second >= if (storm) RunRule.RIDGE_KMH else 62.0 }.map { it.first.local }
      val late = hours.first().local < 12 && strong.first() >= 12
      val early = hours.last().local >= 13 && strong.last() < 13
      val advice =
        when {
          !named -> if (day.mostly == RunStep.Wind) Lang.pick("Rien à conseiller : trop de vent en haut.", "Nothing to advise: too much wind on top.") else Lang.pick("Trop de vent en haut, et aucune piste ne se détache.", "Too much wind on top, and no run stands out.")
          late && day.afternoon.isEmpty() -> Lang.pick("Plutôt le matin.", "Rather in the morning.") + if (storm) Lang.pick(" L’après-midi, restez en bas du domaine.", " In the afternoon, stay low in the area.") else ""
          early && day.morning.isEmpty() -> Lang.pick("Plutôt l’après-midi.", "Rather in the afternoon.") + if (storm) Lang.pick(" Le matin, restez en bas du domaine.", " In the morning, stay low in the area.") else ""
          storm -> Lang.pick("Trop de vent en haut : restez en bas du domaine.", "Too much wind on top: stay low in the area.")
          else -> Lang.pick("Choisissez les pistes abritées.", "Choose the sheltered runs.")
        }
      return (if (worst >= 90) Lang.pick("Tempête", "Storm") else Lang.pick("Beaucoup de vent", "Strong wind")) + part(strong, hours) to
        listOfNotNull(advice, snowFrom?.let { Lang.pick("La neige naturelle manque sous $it.", "Natural snow is thin under $it.") }).joinToString(" ")
    }
    if (snowFrom != null) return Lang.pick("Restez au-dessus de $snowFrom", "Stay above $snowFrom") to listOfNotNull(Lang.pick("La neige naturelle manque plus bas.", "Natural snow is thin further down."), sky).joinToString(" ")
    val inCloud = day.out.values.count { it.reason.kind == Kind.InCloud }
    val raining = day.out.values.count { it.reason.kind == Kind.Rain }
    if (runs > 0 && day.times.size < runs * 0.3 && inCloud >= raining && inCloud > 0)
      return (if (soon) Lang.pick("Sans doute un jour blanc", "A whiteout is likely") else Lang.pick("Ciel bouché", "Thick cloud")) to Lang.pick("Aucune piste ne se détache.", "No run stands out.")
    if (runs > 0 && raining >= runs * 0.3)
      return Lang.pick("Pluie sur les pistes", "Rain on the runs") to if (day.times.isEmpty()) Lang.pick("Jusqu’en haut, ou presque.", "Up to the top, or nearly.") else Lang.pick("Restez en haut du domaine.", "Stay at the top of the area.")
    val cold = hours.mapNotNull { it.top.tempC }.minOrNull()
    val feels = hours.mapNotNull { it.top.feelsLikeC }.minOrNull()
    val said = skyWords(w, hours)
    if (cold != null && (cold <= -14 || (feels ?: 0.0) <= -20)) {
      val at = hours.first { it.top.tempC == cold }
      return Lang.pick("Grand froid", "Very cold") + (said.second?.let { ", $it" } ?: "") to
        listOfNotNull(Lang.pick("Il fait ${Units.deg(cold)} en haut à ${at.local}${NBSP}h.", "It is ${Units.deg(cold)} on top at ${at.local}:00."), sky).joinToString(" ")
    }
    val (snowing, wet) = hours.filter { it.top.tempC != null }.partition { it.top.tempC!! <= 0.5 }.let { (a, b) -> a.sumOf { it.top.rainMm ?: 0.0 } to b.sumOf { it.top.rainMm ?: 0.0 } }
    val first =
      when {
        said.second != null -> said.first
        wet >= 3 && wet >= snowing -> Lang.pick("De la pluie, même en haut", "Rain, even on top")
        snowing >= 3 -> Lang.pick("Il neige sur les hauteurs", "Snow on the heights")
        else -> said.first
      }
    return first to (sky ?: if (named) Lang.pick("Le vent reste raisonnable.", "The wind stays moderate.").takeIf { worst < 50 } ?: Lang.pick("Du vent en haut.", "Wind on top.") else Lang.pick("Aucune piste ne se détache.", "No run stands out."))
  }

  private fun up(m: Int): Int = (m + 99) / 100 * 100

  /** « l’après-midi », « le matin », or nothing for the whole day. */
  private fun part(strong: List<Int>, hours: List<RunsHour>): String =
    when {
      hours.first().local >= 12 || strong.isEmpty() -> ""
      strong.first() >= 12 -> Lang.pick(" l’après-midi", " in the afternoon")
      strong.last() < 13 -> Lang.pick(" le matin", " in the morning")
      else -> ""
    }

  private fun clear(w: RunsWeather, hours: List<RunsHour>): List<Pair<Int, Boolean>> = hours.mapNotNull { h -> through(w, h, (w.topM + w.footM) / 2.0)?.let { h.local to (it >= 0.6) } }

  /** The sky as a sentence of its own, and after another thing. */
  private fun skyWords(w: RunsWeather, hours: List<RunsHour>): Pair<String, String?> {
    val all = clear(w, hours)
    val am = all.filter { it.first < 12 }
    val pm = all.filter { it.first >= 12 }
    fun most(of: List<Pair<Int, Boolean>>) = of.isNotEmpty() && of.count { it.second } * 2 > of.size
    return when {
      most(am) && most(pm) || am.isEmpty() && most(pm) -> Lang.pick("Grand soleil", "Plenty of sun") to Lang.pick("grand soleil", "plenty of sun")
      most(am) -> Lang.pick("Soleil le matin", "Sun in the morning") to Lang.pick("soleil le matin", "sun in the morning")
      most(pm) -> Lang.pick("Soleil l’après-midi", "Sun in the afternoon") to Lang.pick("soleil l’après-midi", "sun in the afternoon")
      else -> Lang.pick("Ciel gris", "Grey sky") to null
    }
  }

  /** « Le ciel se voile vers 13 h. »: the first lasting turn of the sky; null without one. */
  private fun skyTurns(w: RunsWeather, hours: List<RunsHour>): String? {
    val all = clear(w, hours)
    for (i in 1 until all.size) {
      if (all[i].second == all[i - 1].second || all.getOrNull(i + 1)?.second == !all[i].second) continue
      val at = "${all[i].first}${if (Lang.en) ":00" else "${NBSP}h"}"
      return if (all[i].second) Lang.pick("Le ciel s’ouvre vers $at.", "The sky clears around $at.") else Lang.pick("Le ciel se voile vers $at.", "The sky clouds over around $at.")
    }
    return null
  }

  // ------------------------------------------------------------------------------------------------- the three figures

  fun feels(h: RunsHour): Figure =
    Figure(
      Lang.pick("Ressenti à ${h.local}${NBSP}h", "Feels like, ${h.local}:00"),
      h.top.feelsLikeC?.let { Lang.pick("${Units.deg(it)} en haut", "${Units.deg(it)} on top") } ?: "–",
      h.foot.feelsLikeC?.let { Lang.pick("${Units.deg(it)} en bas", "${Units.deg(it)} at the base") } ?: "",
    )

  /** Where the rain turns to snow when the bulletin says it, else where it freezes. */
  fun freezing(w: RunsWeather, h: RunsHour, offsetS: Int): Figure {
    val limit = MassifAir.rainSnow(w.air, h.ts)
    if (limit != null) {
      val later = w.air.lastOrNull { it.ts > h.ts && HomeBoard.localDay(it.ts, offsetS) == h.day && it.rainSnowM != null && hourOf(it.ts, offsetS) <= 20 }
      return Figure(
        Lang.pick("Pluie-neige", "Rain to snow"),
        NearbyBoard.metres(limit),
        later?.takeIf { kotlin.math.abs(it.rainSnowM!! - limit) >= 100 }?.let { Lang.pick("${NearbyBoard.metres(it.rainSnowM!!)} à ${hourOf(it.ts, offsetS)}${NBSP}h", "${NearbyBoard.metres(it.rainSnowM!!)} at ${hourOf(it.ts, offsetS)}:00") } ?: Lang.pick("dans le massif", "in the massif"),
      )
    }
    val zero = zero(w, h)
    val title = Lang.pick("Il gèle", "Freezing")
    return when {
      zero != null -> Figure(title, Lang.pick("en haut", "on top"), Lang.pick("dès ${NearbyBoard.metres((zero / 50.0).roundToInt() * 50)}", "from ${NearbyBoard.metres((zero / 50.0).roundToInt() * 50)}"))
      (h.foot.tempC ?: 1.0) <= 0 && (h.top.tempC ?: 1.0) <= 0 -> Figure(title, Lang.pick("partout", "everywhere"), Lang.pick("même en bas", "even at the base"))
      // The cold air lies in the valley.
      (h.foot.tempC ?: 1.0) <= 0 -> Figure(title, Lang.pick("en bas", "at the base"), h.top.tempC?.let { Lang.pick("${Units.deg(it)} en haut", "${Units.deg(it)} on top") } ?: "")
      h.top.tempC != null -> Figure(title, Lang.pick("nulle part", "nowhere"), Lang.pick("${Units.deg(h.top.tempC)} en haut", "${Units.deg(h.top.tempC)} on top"))
      else -> Figure(title, "–", "")
    }
  }

  private val TREND = listOf("très fort" to 5, "fort" to 4, "marqué" to 3, "limité" to 2, "faible" to 1)

  /** The danger of avalanches of the day shown: official while the bulletin holds, its trend for the day after, else when the next one comes. [danger]: that of the hour. */
  fun avalanches(b: AvalancheBulletin?, danger: Int?, h: RunsHour, waiting: Boolean, offsetS: Int): Figure {
    val title = "Avalanches"
    if (danger != null && b != null) {
      fun most(part: String): Int? = b.bands.filter { it.period == part }.maxOfOrNull { it.level }
      val first = most("earlier")
      val then = most("later")
      val value = if (first != null && then != null && first != then) Lang.pick("$first puis $then", "$first then $then") else "$danger"
      return Figure(title, value, Lang.pick("sur 5, officiel", "out of 5, official"), HomeBoard.avalancheTone(max(danger, max(first ?: 0, then ?: 0))))
    }
    val trend = b?.trend?.firstOrNull { t -> t.fromUtc?.let { HomeBoard.localDay(it, offsetS) } == h.day }?.text?.lowercase()
    val level = trend?.let { t -> TREND.firstOrNull { it.first in t }?.second }
    if (level != null) return Figure(title, "$level", Lang.pick("sur 5, tendance", "out of 5, trend"), HomeBoard.avalancheTone(level))
    if (waiting) return Figure(title, "…", "")
    return Figure(title, Lang.pick("à lire", "to read"), if (b != null) Lang.pick("bulletin ${HomeBoard.dayName(h.day - 1).lowercase()} 16${NBSP}h", "bulletin ${HomeBoard.dayName(h.day - 1)} 16:00") else Lang.pick("avant de partir", "before you go"))
  }

  // -------------------------------------------------------------------------------------------------- what to beware of

  /** The wind on the ridges, and a likely whiteout by height: that one today and tomorrow only, further off it is missed one time in two. */
  fun warnings(w: RunsWeather, hours: List<RunsHour>, region: String?, soon: Boolean, offsetS: Int): List<Warning> = listOfNotNull(wind(w, hours, region, offsetS), if (soon) cloud(w, hours) else null)

  private fun hourOf(ts: Long, offsetS: Int): Int = (Math.floorMod(ts + offsetS, 86_400L) / 3600).toInt()

  private fun clock(h: Int) = if (Lang.en) "$h:00" else if (h == 12) "midi" else "$h${NBSP}h"

  private fun wind(w: RunsWeather, hours: List<RunsHour>, region: String?, offsetS: Int): Warning? {
    val (h, worst) = hours.mapNotNull { h -> w.ridge(h)?.let { h to it } }.maxByOrNull { it.second.first } ?: return null
    if (worst.first < 50) return null
    val title = Lang.pick("Vent en altitude", "Wind aloft")
    val said = w.air.filter { HomeBoard.localDay(it.ts, offsetS) == h.day && hourOf(it.ts, offsetS) in 9..18 && it.ts >= hours.first().ts - 3600 && it.winds.isNotEmpty() }
    if (!worst.second || said.isEmpty())
      return Warning(Trap.Wind, title, if (worst.second) Lang.pick("${Units.speed(fives(worst.first))} vers ${clock(h.local)}", "${Units.speed(fives(worst.first))} around ${clock(h.local)}") else Lang.pick("rafales de ${Units.speed(worst.first)} vers ${clock(h.local)}", "gusts of ${Units.speed(worst.first)} around ${clock(h.local)}"), worst.first >= 62)
    val at = said.first().winds.lastOrNull { it.elevationM <= w.topM } ?: said.first().winds.first()
    val words = said.mapNotNull { m -> m.winds.firstOrNull { it.elevationM == at.elevationM }?.let { it.kmh to hourOf(m.ts, offsetS) } }
    val text = words.mapIndexed { i, (v, t) -> (if (i == 0) Units.speed(v) else Units.windFigure(v)) + Lang.pick(" à ", " at ") + clock(t) }.joinToString(", ")
    return Warning(Trap.Wind, title + (region?.let { Lang.pick(", massif : $it", ", massif: $it") } ?: ""), Lang.pick("$text, à ${NearbyBoard.metres(at.elevationM)}", "$text, at ${NearbyBoard.metres(at.elevationM)}"), worst.first >= 62)
  }

  fun fives(v: Double) = (v / 5).roundToInt() * 5.0

  private fun cloud(w: RunsWeather, hours: List<RunsHour>): Warning? {
    val from = hours.mapNotNull { h -> cloudFrom(w, h)?.takeIf { it < w.topM - (w.topM - w.footM) * 0.15 }?.let { h to it } }
    if (from.size < 2) return null
    val lowest = from.minBy { it.second }
    val down = from.filter { it.second < w.footM + 70 }
    val everywhere = down.isNotEmpty()
    val text =
      when {
        down.size >= hours.size - 1 -> Lang.pick("toute la journée, du bas en haut", "all day, from the base to the top")
        from.size >= hours.size - 1 -> if (everywhere) Lang.pick("en haut toute la journée, partout vers ${clock(down.first().first.local)}", "on top all day, everywhere around ${clock(down.first().first.local)}") else Lang.pick("toute la journée, dès ${NearbyBoard.metres(up(lowest.second))}", "all day, from ${NearbyBoard.metres(up(lowest.second))} up")
        else -> Lang.pick("en haut dès ${clock(from.first().first.local)}", "on top from ${clock(from.first().first.local)}") + if (everywhere) Lang.pick(", partout vers ${clock(down.first().first.local)}", ", everywhere around ${clock(down.first().first.local)}") else ""
      }
    return Warning(Trap.Cloud, Lang.pick("Jour blanc probable", "Whiteout likely"), text, false)
  }

  // ------------------------------------------------------------------------------------------------------------ the runs

  fun nothing(day: RunsDay): String =
    when (day.mostly) {
      RunStep.Wind -> Lang.pick("rien à conseiller, trop de vent en haut", "nothing to advise, too much wind on top")
      RunStep.Snow -> Lang.pick("rien à conseiller, pas assez de neige", "nothing to advise, not enough snow")
      else -> Lang.pick("aucune ne se détache", "none stands out")
    }

  /** Beside « Les pistes à 11 h ». */
  fun order(advice: RunsAdvice): String =
    when {
      advice.notes.isEmpty() && (advice.ridgeKmh ?: 0.0) >= 62 -> Lang.pick("trop de vent", "too much wind")
      advice.notes.isEmpty() -> Lang.pick("aucune ne se détache", "none stands out")
      else -> Lang.pick("les meilleures d’abord", "the best first")
    }

  /** « 17 pistes écartées, pas assez de neige ». */
  fun leftOut(day: RunsDay): Pair<String, String> {
    val n = day.out.size
    val why =
      when (day.mostly) {
        RunStep.Snow -> Lang.pick("pas assez de neige", "not enough snow")
        RunStep.Wind -> Lang.pick("trop de vent", "too much wind")
        RunStep.Sky -> Lang.pick("le ciel", "the sky")
        null -> ""
      }
    val only = day.out.values.map { it.step }.distinct().size == 1
    return Lang.pick(if (n == 1) "1 piste écartée" else "$n pistes écartées", if (n == 1) "1 run left out" else "$n runs left out") to if (only) ", $why" else Lang.pick(", surtout : $why", ", mostly: $why")
  }

  /** The best time of a run in two lines; [good]: more than the least bad of a poor day. */
  class Best(val first: String, val second: String, val good: Boolean)

  /** The best time of a run, and what ends it. */
  fun time(run: Run, time: RunTime, day: RunsDay, plan: RunsPlan): Best {
    val span = Lang.pick("${time.from}${NBSP}h à ${time.to}${NBSP}h", "${time.from}:00 to ${time.to}:00")
    val at = { local: Int -> day.hours.firstOrNull { it.local == local }?.let { plan.hours[it.ts] } }
    val whole = time.from <= day.hours.first().local && time.to > day.hours.last().local
    val last = at(time.to - 1)?.all?.get(run)
    val next = at(time.to)
    val then = next?.all?.get(run)
    val why =
      if (whole || then == null || last == null) null
      else
        when {
          cell(then) == Cell.TooWindy || then.gustKmh >= 50 && last.gustKmh < 50 -> Lang.pick("Ensuite le vent se lève.", "Then the wind rises.")
          then.reasons.any { it.kind == Kind.Rain } -> Lang.pick("Ensuite il pleut.", "Then it rains.")
          then.cloud == RunCloud.Inside -> Lang.pick("Ensuite, nuage probable.", "Then, cloud is likely.")
          then.sunShare < 0.34 && last.sunShare >= 0.34 -> Lang.pick("Ensuite elle passe à l’ombre.", "Then it falls into the shade.")
          (then.through ?: 1.0) < (last.through ?: 1.0) - 0.1 -> Lang.pick("Ensuite le ciel se voile.", "Then the sky clouds over.")
          else -> null
        }
    val during = (time.from until time.to).mapNotNull { at(it)?.all?.get(run) }.map(::cell)
    fun most(vararg of: Cell) = during.count { it in of } * 2 > during.size
    val windy = most(Cell.Windy, Cell.TooWindy)
    val good = !windy && !most(Cell.Hidden, Cell.Rain)
    // The best of the day is not always a good one, and a day half over or half forecast is not a whole one.
    val full = whole && good && during.none { it == Cell.Windy || it == Cell.TooWindy || it == Cell.Rain } && day.hours.first().local == RunRule.TABLE.first && day.hours.last().local == RunRule.TABLE.last
    return Best(
      if (full) Lang.pick("Bonne toute la journée", "Good all day") else Lang.pick("Plutôt de $span", "Rather from $span"),
      when {
        windy -> Lang.pick("Le moins mauvais moment : le vent reste fort.", "The least bad time: the wind stays strong.")
        most(Cell.Hidden) -> Lang.pick("Le moins mauvais moment, sous un ciel bouché.", "The least bad time, under a thick sky.")
        why != null -> why
        whole && day.hours.last().local < RunRule.TABLE.last -> Lang.pick("Les heures suivantes ne sont pas encore prévues.", "The hours after that are not forecast yet.")
        most(Cell.Sun) -> Lang.pick("Au soleil presque tout le temps.", "In the sun nearly all the time.")
        else -> Lang.pick("Le meilleur moment du jour, sans grand soleil.", "The best time of the day, without much sun.")
      },
      good,
    )
  }
}
