package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.ui.Words
import kotlin.math.roundToInt

/**
 * The one instant a page shows, moved by its bar of time ([TimeBarView]), by a touch on an hour or a day of its strips or by their
 * scroll: every block of the page reads it, so that all of them change together. Null: now. It asks nothing of the server.
 */
@Stable
internal class HomeMoment(chosen: Long? = null) {
  /** The instant chosen (UTC seconds); null for now. Read it with [at], which forgets one that has passed. */
  var chosen by mutableStateOf(chosen)
    private set

  /** Whether the bar runs through the notches by itself. */
  var playing by mutableStateOf(false)
    private set

  /**
   * The last instant the page shown has values for, where it is before the end of the bar (the sea and a ski area: 72 hours); null
   * elsewhere. The instant chosen on another page is not lost: this one shows its last hour, and the bar says so ([ended]).
   */
  var last by mutableStateOf<Long?>(null)

  /** The instant shown at the clock [now]; null for now, also once the instant chosen has come. */
  fun at(now: Long): Long? = chosen?.let { t -> minOf(t, last ?: t) }?.takeIf { it > now }

  /** Whether the instant chosen is past the end of the page shown. */
  val ended: Boolean
    get() = last?.let { end -> (chosen ?: 0L) > end } ?: false

  /** A hand chooses [t]: the bar stops running. */
  fun choose(t: Long?) {
    playing = false
    chosen = t
  }

  /** The bar runs on to [t] (null: again from now). */
  fun runTo(t: Long?) {
    chosen = t
  }

  fun play() {
    playing = true
  }

  fun pause() {
    playing = false
  }

  companion object {
    /** How long the instant chosen is kept while the page is away or nobody moves it: then it comes back to now, not to an hour chosen earlier. */
    const val KEPT_MS = 10 * 60_000L

    /** The instant and when it was left, for a return from the page of a day or a turn of the phone. */
    fun saver(clockMs: () -> Long = System::currentTimeMillis): Saver<HomeMoment, LongArray> =
      Saver(
        save = { m -> longArrayOf(m.chosen ?: 0L, clockMs()) },
        restore = { (t, left) -> HomeMoment(t.takeIf { it > 0 && clockMs() - left in 0 until KEPT_MS }) },
      )
  }
}

/**
 * The notches of the bar of time and their words, after the ruler of the site (`src/lib/timeRuler.ts`): the next hour by 5 minutes,
 * then 6 hours by quarter hour, 48 hours by the hour, and the days to come by 3 hours up to day 7, by 6 hours after it, as far as
 * the answer goes. Pure functions of the point and the clock.
 */
internal object TimeBar {
  private const val NBSP = '\u00A0'
  private const val HOUR = 3600L
  private const val DAY = 86_400L

  /** From here on the forecast is a tendency: the bar says so. */
  const val UNSURE_AFTER_S = 7 * DAY

  /** The stretches of the bar, each with its end after now. */
  enum class Range(val endS: Long) {
    Hour(HOUR),
    Short(6 * HOUR),
    TwoDays(48 * HOUR),
    Days(14 * DAY),
  }

  data class Notch(val t: Long, val range: Range)

  /**
   * The last instant the answer gives a temperature for, without a hole before it; null without hours. The steps of 3 hours count
   * where they follow on from the hours: at a place read by AROME alone the hours end after a day and a half.
   */
  fun end(p: PointNow): Long? {
    val hours = p.hours.lastOrNull { it.tempC != null }?.timeUtc
    val far = p.tempHourly?.let { s -> s.tempC.indexOfLast { it != null }.takeIf { it >= 0 }?.let { s.startUtc + it * s.intervalMinutes * 60L } }
    val hourly = listOfNotNull(hours, far).maxOrNull() ?: return null
    var end = hourly
    for (m in p.mediumHours) if (m.tempC != null && m.timeUtc > end && m.timeUtc - end <= if (end == hourly) HOUR + HomeReading.NEAR_S else 3 * HOUR) end = m.timeUtc
    return end
  }

  /**
   * When the hours of the answer start, in seconds after a whole hour of UTC: 0 nearly everywhere, 1800 at Delhi, where the API
   * counts the hours of the place (xx h 30 of UTC).
   */
  fun phase(p: PointNow): Long =
    Math.floorMod(p.hours.firstOrNull()?.timeUtc ?: p.tempHourly?.startUtc ?: p.codeHourly?.startUtc ?: -p.utcOffsetS.toLong(), HOUR)

  /** What to add to an instant to read its clock at the place, on the hours of the answer. */
  fun shift(p: PointNow): Long = p.utcOffsetS - Math.floorMod(p.utcOffsetS + phase(p), HOUR)

  /**
   * The notches from [now], the first of them now itself; none without at least 6 hours of forecast. The next hour goes by 5 minutes
   * where its rain does (the radar extended, PIAF), else by quarter hour. The steps of the days fall on the clock of the place.
   * [hourly]: a page whose values go by the hour (the Heures, the sea, a ski area) has its next 6 hours by the hour, no step that
   * would change nothing. [until]: where the page stops before the forecast ([HomeMoment.last]).
   */
  fun notches(p: PointNow, now: Long, hourly: Boolean = false, until: Long? = null): List<Notch> {
    val last = end(p)?.let { minOf(it, until ?: it) } ?: return emptyList()
    if (!available(p, now)) return emptyList()
    val anchor = now - Math.floorMod(now, 300L)
    val first = if (HomeBoard.nowcastBars(p, now).any { it.minutes == 5 }) 300L else 900L
    val zone = shift(p)
    val out = arrayListOf(Notch(anchor, if (hourly) Range.Short else Range.Hour))
    fun run(step: Long, until: Long, range: Range) {
      var t = Math.floorDiv(out.last().t + zone, step) * step + step - zone
      while (t <= minOf(until, last)) {
        out += Notch(t, range)
        t += step
      }
    }
    if (!hourly) run(first, anchor + Range.Hour.endS, Range.Hour)
    run(if (hourly) HOUR else 900L, anchor + Range.Short.endS, Range.Short)
    run(HOUR, anchor + Range.TwoDays.endS, Range.TwoDays)
    run(3 * HOUR, anchor + UNSURE_AFTER_S, Range.Days)
    run(6 * HOUR, anchor + Range.Days.endS, Range.Days)
    return out
  }

  /** Whether the bar has something to show of [p]. */
  fun available(p: PointNow, now: Long): Boolean = (end(p) ?: 0L) >= now + 6 * HOUR

  /** Whether a ribbon of [hours] is long enough to follow the bar; an old copy with a few hours left keeps its own cursor. */
  fun follows(hours: List<Long>, now: Long): Boolean = (hours.lastOrNull() ?: 0L) >= now + 6 * HOUR

  /** The rank among the starts [hours] of the one [t] is in (null: now, the first). */
  fun hourOf(hours: List<Long>, t: Long?): Int = if (t == null) 0 else hours.indexOfLast { it <= t }.coerceAtLeast(0)

  /**
   * Whether the ruler marks a notch: each one of the first hour, the hours of the next 6, each 6 hours of the day up to 48, the
   * midnights. [shift]: that of the place ([shift]).
   */
  fun marked(n: Notch, shift: Long): Boolean {
    val local = n.t + shift
    return when (n.range) {
      Range.Hour -> true
      Range.Short -> Math.floorMod(local, HOUR) == 0L
      Range.TwoDays -> Math.floorMod(local, 6 * HOUR) == 0L
      Range.Days -> Math.floorMod(local, DAY) == 0L
    }
  }

  /** The rank of [t] among [notches] (null: now, the first), between two of them for an hour that is not a notch. */
  fun rankOf(notches: List<Notch>, t: Long?): Float {
    if (t == null || notches.isEmpty() || t <= notches[0].t) return 0f
    val next = notches.indexOfFirst { it.t >= t }
    if (next < 0) return notches.lastIndex.toFloat()
    val a = notches[next - 1].t
    return next - 1 + (t - a).toFloat() / (notches[next].t - a)
  }

  /**
   * Where a run started at [t] stops: the end of the stretch of its next notch, or of the one after it when that notch is the only
   * one left (the clock has moved the stretches on since the last run ended); null at the end of the bar.
   */
  fun runEnd(notches: List<Notch>, t: Long?): Long? {
    val next = after(notches, t) ?: return null
    val end = notches.last { it.range == next.range }
    if (end != next) return end.t
    val beyond = after(notches, end.t) ?: return end.t
    return notches.last { it.range == beyond.range }.t
  }

  /** The notch after [t] (null: now). */
  fun after(notches: List<Notch>, t: Long?): Notch? = if (t == null) notches.getOrNull(1) else notches.firstOrNull { it.t > t }

  /** The stretch [t] is in. */
  fun rangeOf(notches: List<Notch>, t: Long?): Range =
    if (t == null) notches[0].range else (notches.firstOrNull { it.t >= t } ?: notches.last()).range

  // ------------------------------------------------------------------------------------------------------------ places

  /** A stretch on the bar: from [x0] to [x1], its notches [first] to [last]. */
  data class Part(val range: Range, val first: Int, val last: Int, val x0: Float, val x1: Float) {
    /** Where a rank stands: the first stretch starts on its first notch, the others one step before it, where the one before ends. */
    fun xOf(rank: Float): Float {
      val from = if (first == 0) 0 else first - 1
      return x0 + (x1 - x0) * ((rank - from) / maxOf(1, last - from)).coerceIn(0f, 1f)
    }

    fun rankAt(x: Float): Int {
      val from = if (first == 0) 0 else first - 1
      return (from + ((x - x0) / (x1 - x0)).coerceIn(0f, 1f) * (last - from)).roundToInt().coerceIn(first, last)
    }
  }

  /**
   * The stretches across [width], [gap] between them: the one [weights] makes the widest is the one read, the others are narrow and
   * there to be touched.
   */
  fun parts(notches: List<Notch>, width: Float, gap: Float, weights: (Range) -> Float): List<Part> {
    val there = Range.entries.filter { r -> notches.any { it.range == r } }
    val sum = there.sumOf { weights(it).toDouble() }.toFloat()
    val room = width - gap * (there.size - 1)
    var x = 0f
    return there.map { r ->
      val w = room * weights(r) / sum
      Part(r, notches.indexOfFirst { it.range == r }, notches.indexOfLast { it.range == r }, x, x + w).also { x += w + gap }
    }
  }

  /** The notch under [x]; a gap belongs to the nearest stretch. */
  fun rankAt(parts: List<Part>, x: Float): Int =
    (parts.firstOrNull { x <= it.x1 } ?: parts.last()).let { p ->
      val before = parts.getOrNull(parts.indexOf(p) - 1)
      if (before != null && x < p.x0 && x - before.x1 < p.x0 - x) before.last else p.rankAt(x)
    }

  // ------------------------------------------------------------------------------------------------------------- words

  /** « Maintenant », « Auj. · 10 h 15 », « Demain · 8 h », « Mar 29 · 15 h ». */
  fun title(t: Long?, now: Long, offsetS: Int): String {
    if (t == null) return Lang.pick("Maintenant", "Now")
    val day = HomeBoard.localDay(t, offsetS)
    val word =
      when (day - HomeBoard.localDay(now, offsetS)) {
        0L -> HomeBoard.todayShort()
        1L -> Lang.pick("Demain", "Tomorrow")
        else -> "${HomeBoard.dayName(day)}$NBSP${HomeBoard.dayOfMonth(day)}"
      }
    return "$word · ${HomeBoard.hm(t, offsetS)}"
  }

  /** « dans 12 min », « dans 1 h 15 », « dans 14 h », « dans 2 jours ». */
  fun wait(t: Long, now: Long): String {
    val min = maxOf(1, ((t - now) / 60.0).roundToInt())
    val span =
      when {
        min < 60 -> "$min${NBSP}min"
        min < 6 * 60 -> "${min / 60}${NBSP}h" + if (min % 60 == 0) "" else "$NBSP${(min % 60).toString().padStart(2, '0')}"
        min < 48 * 60 -> "${(min / 60.0).roundToInt()}${NBSP}h"
        else -> "${(min / 1440.0).roundToInt()}$NBSP${Lang.pick("jours", "days")}"
      }
    return Lang.pick("dans $span", "in $span")
  }

  /** Under the title, an hour to come: that its values are a forecast, and how far it is, « prévision · dans 2 jours », « prévision peu sûre · 9 j ». */
  fun under(t: Long, now: Long): String =
    if (t - now > UNSURE_AFTER_S) Lang.pick("prévision peu sûre", "uncertain forecast") + " · ${((t - now) / DAY.toDouble()).roundToInt()}$NBSP${Lang.pick("j", "d")}"
    else Lang.pick("prévision", "forecast") + " · ${wait(t, now)}"

  /** In place of [under], on a page that stops before the instant chosen: « fin de la prévision ici ». */
  fun ended(): String = Lang.pick("fin de la prévision ici", "the forecast ends here")

  /** Under « Maintenant »: when the values were read, « relevé à 10 h 02 », an old read with its day or its age. */
  fun read(p: PointNow, now: Long): String =
    when {
      p.serverUtc <= 0L -> ""
      now - p.serverUtc >= Words.OLD_READ_S -> Lang.pick("données ", "data ") + Words.readTime(p.serverUtc, now, p.utcOffsetS)
      else -> Lang.pick("relevé à ", "read at ") + HomeBoard.hm(p.serverUtc, p.utcOffsetS)
    }

  /** The name of a stretch: « 1 h », « 6 h », « 48 h », « 14 j », in full where it is the one read (« 14 jours »). */
  fun name(r: Range, notches: List<Notch>, whole: Boolean): String =
    when (r) {
      Range.Hour -> "1${NBSP}h"
      Range.Short -> "6${NBSP}h"
      Range.TwoDays -> "48${NBSP}h"
      Range.Days -> {
        val s = notches.last().t - notches[0].t
        val n = (s / DAY.toDouble()).roundToInt()
        // A page that ends soon after the 48 hours (an old copy of the sea): « 53 h », not « 2 j » beside « 48 h ».
        if (n < 3) "${s / HOUR}${NBSP}h"
        else if (whole) "$n$NBSP${Lang.pick("jours", "days")}" else "$n$NBSP${Lang.pick("j", "d")}"
      }
    }
}
