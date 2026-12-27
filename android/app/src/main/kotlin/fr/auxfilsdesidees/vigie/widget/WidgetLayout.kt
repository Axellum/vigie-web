package fr.auxfilsdesidees.vigie.widget

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import kotlin.math.roundToInt

/**
 * Pure responsive sizing & chunking rules shared by the Design (`ExpressWidget`, `ClockWidget`) and
 * Technical (`FriseWidget`, `PlaceWidget`) widgets so every row added on the home screen surfaces
 * richer information and vertical scrolling gives access to all upcoming hours and days.
 */
object WidgetLayout {
  /** Height tier derived from the widget's real dp height on the home screen. */
  enum class HeightTier {
    /** Single grid row (< 105 dp). */
    OneRow,
    /** Two grid rows (105..184 dp). */
    TwoRows,
    /** Three grid rows (185..274 dp). */
    ThreeRows,
    /** Four or more grid rows (>= 275 dp). */
    FourPlusRows,
  }

  const val TWO_ROWS_FROM = 105f
  const val THREE_ROWS_FROM = 185f
  const val FOUR_ROWS_FROM = 275f

  fun tier(heightDp: Float): HeightTier =
    when {
      heightDp < TWO_ROWS_FROM -> HeightTier.OneRow
      heightDp < THREE_ROWS_FROM -> HeightTier.TwoRows
      heightDp < FOUR_ROWS_FROM -> HeightTier.ThreeRows
      else -> HeightTier.FourPlusRows
    }

  /** How many compact hour cards fit side-by-side in a Design row of width [widthDp]. */
  fun designHourColumns(widthDp: Float): Int =
    when {
      widthDp >= 340f -> 5
      widthDp >= 250f -> 4
      else -> 3
    }

  /** How many day columns fit cleanly in one technical `HomeStrips` day slice of width [widthDp]. */
  fun stripDayColumns(widthDp: Float): Int =
    when {
      widthDp >= 255f -> 7
      widthDp >= 200f -> 5
      else -> 4
    }

  /** How many hour columns fit cleanly in one technical `HomeStrips` hour slice of width [widthDp]. */
  fun stripHourColumns(widthDp: Float): Int =
    when {
      widthDp >= 265f -> 8
      widthDp >= 210f -> 6
      else -> 5
    }

  /** Chunks up to [maxHours] upcoming hours (from the full 72h forecast) into rows of [perRow] for vertical scrolling. */
  fun hourRows(p: PointNow, now: Long, perRow: Int, maxHours: Int = 48): List<List<BoardWidget.FriseColumn>> {
    val count = maxHours.coerceAtLeast(perRow)
    val slots = HomeBoard.hourStrip(p, now, 24 * 34f)?.slots
    val cols =
      if (!slots.isNullOrEmpty()) {
        slots.take(count).map { BoardWidget.FriseColumn(it.ts, null, it.kind, it.sun, it.day, it.temp, null, it.mm) }
      } else {
        BoardWidget.friseColumns(p, now, BoardWidget.Forecast.Hours, count, afterBox = false)
      }
    return cols.chunked(perRow.coerceAtLeast(1)).filter { it.isNotEmpty() }
  }

  /** Upcoming forecast days (up to 14) for vertical scrolling lists. */
  fun allDays(p: PointNow, now: Long, maxDays: Int = 14): List<HomeBoard.DayColumn> =
    HomeBoard.days(p, now, maxDays)

  /**
   * Splits the app's modern [HomeBoard.hourStrip] (up to 72 hours) into full-width slices ready to
   * render with `drawHourStrip` inside a vertically scrolling widget `LazyColumn`.
   */
  fun hourStripChunks(
    p: PointNow,
    now: Long,
    widthDp: Float,
    maxChunks: Int = 4,
  ): List<HomeBoard.HourStrip> {
    val full = HomeBoard.hourStrip(p, now, widthDp) ?: return emptyList()
    val perChunk = stripHourColumns(widthDp)
    return full.slots
      .chunked(perChunk)
      .filter { it.size >= 2 }
      .take(maxChunks)
      .map { slice -> HomeBoard.HourStrip(full.step, slice, slice.size) }
  }

  /**
   * Splits up to 14 forecast days into full-width slices ready to render with `drawDayStrip` inside
   * a vertically scrolling widget `LazyColumn`.
   */
  fun dayStripChunks(
    p: PointNow,
    now: Long,
    widthDp: Float,
    maxChunks: Int = 3,
  ): List<List<HomeBoard.DayColumn>> {
    val days = HomeBoard.days(p, now, 14)
    if (days.size < 2) return emptyList()
    val perChunk = stripDayColumns(widthDp)
    return days.chunked(perChunk).filter { it.size >= 2 }.take(maxChunks)
  }

  /**
   * What a card shows without scrolling, under now and the rain: now's facts, the season, and of the forecast its whole
   * [strip], or a compact row of [rowDp].
   */
  data class Fold(val facts: Boolean, val season: Boolean, val rowDp: Float?, val strip: Boolean = false) {
    val forecast: Boolean get() = strip || rowDp != null
  }

  const val ROW_MIN = 58f
  const val ROW_MAX = 110f

  /**
   * How a card of [room] dp of height is filled. The full strip of the hours ([strip], its heading included) is taller than
   * what now and the rain leave on most widgets: its title alone was seen at the foot, as if there were no forecast. Where it
   * does not fit, a compact row of the forecast takes what is left; now's [facts], then the [season], leave it their room when
   * it needs it, and go under the strips; [facts] of 0 stand beside now and never go. No row (null) where the strip fits, or
   * where even that is too little. [strip] is null when no strip is drawn, [row] false when there is no forecast at all.
   */
  fun fold(room: Float, now: Float, facts: Float, rain: Float, season: Float, strip: Float?, row: Boolean = true): Fold {
    val base = now + rain
    if (strip != null && room >= base + facts + season + strip) return Fold(facts = true, season = true, rowDp = null, strip = true)
    for ((f, s) in if (row) listOf(true to true, false to true, false to false) else emptyList()) {
      val left = room - base - (if (f) facts else 0f) - (if (s) season else 0f) - ROW_GAP
      if (left >= ROW_MIN) return Fold(f || facts == 0f, s, minOf(left, ROW_MAX))
    }
    return Fold(facts = room >= base + facts, season = true, rowDp = null)
  }

  /** The title of a strip or of a list, its gap over it included, and what must be seen under it to be worth its line. */
  private const val TITLE = 26f
  private const val SEEN = 24f

  /**
   * The gap to leave over a title that would stand alone at the foot of a widget, « Prochaines heures » with nothing under it: what is
   * [left] (dp) under the content before it, so that it starts under the fold and comes with its hours when scrolled. 0 where
   * enough of them is in sight, or where the title is out of sight already.
   */
  fun underFold(left: Float): Float = if (left > 0f && left < TITLE + SEEN) left else 0f

  /**
   * The height (dp) of lines of text of these [sizes] (sp), one under the other. [dp] is the phone's own size of its letters: from
   * Android 14 on, the larger ones grow less than the small ones.
   */
  fun linesDp(dp: (Float) -> Float, vararg sizes: Float): Float = sizes.sumOf { dp(it).toDouble() }.toFloat() * LINE

  /** The height of a line of the phone's letters for its size, the room Android keeps over and under them included. */
  private const val LINE = 1.33f

  /** The gap over the compact row. */
  const val ROW_GAP = 8f

  /**
   * How many columns the compact row of the forecast has in [widthDp]: 42 dp each at least by the hour, 46 by [days], whose
   * two temperatures then stand side by side and leave its room to the rain under them.
   */
  fun rowColumns(widthDp: Float, days: Boolean): Int = (widthDp / (if (days) 46f else 42f)).toInt().coerceIn(3, 8)

  /** Compact weather facts line surfaced from 3+ rows on Design widgets (feels-like, humidity, gusts, pressure, sun). */
  fun factsSummary(p: PointNow, now: Long, french: Boolean = !Lang.en): String? {
    val parts = ArrayList<String>(4)
    p.feelsLikeC?.let {
      parts += if (french) "Ressenti ${Units.deg(it)}" else "Feels ${Units.deg(it)}"
    }
    p.humidityPct?.let { parts += "${it.roundToInt()} %" }
    p.gustKmh?.takeIf { it >= 35.0 }?.let {
      parts += if (french) "Raf. ${Units.windFigure(it)}" else "Gusts ${Units.windFigure(it)}"
    }
    p.pressureHpa?.let { hpa ->
      val tr = HomeBoard.pressureTrend(p, now)
      parts += "${HomeBoard.fmt(hpa)} hPa" + if (tr.isNotEmpty()) " $tr" else ""
    }
    if (parts.isEmpty()) return null
    return parts.take(3).joinToString(" · ")
  }

  /** Secondary atmosphere line surfaced from 4+ rows (air quality, UV, sunrise/sunset). */
  fun extraFactsSummary(p: PointNow, now: Long, french: Boolean = !Lang.en): String? {
    val parts = ArrayList<String>(3)
    p.aqiEu?.let { aqi ->
      val (word, _) = HomeBoard.air(aqi)
      parts += "Air $word"
    }
    p.uvIndex?.let { uv -> parts += "UV ${HomeBoard.fmt(uv)}" }
    HomeBoard.sunTimes(p, now)?.let { s ->
      val off = p.utcOffsetS
      val rise = s.rise?.let { "↑ ${HomeBoard.hm(it, off)}" }
      val set = s.set?.let { "↓ ${HomeBoard.hm(it, off)}" }
      val sun = (if (s.up) listOf(set, rise) else listOf(rise, set)).filterNotNull().joinToString(" · ")
      if (sun.isNotEmpty()) parts += sun
    }
    if (parts.isEmpty()) return null
    return parts.joinToString(" · ")
  }

  /** Human-readable span label for a sliced hour strip (e.g. « Lun 7 h → Mar 7 h · par 3 h »). */
  fun hourChunkTitle(strip: HomeBoard.HourStrip, offsetS: Int, french: Boolean = !Lang.en): String {
    val first = strip.slots.firstOrNull() ?: return ""
    val last = strip.slots.lastOrNull() ?: return ""
    val endTs = last.ts + strip.step * 3600L
    val a = HomeBoard.hourOnly(first.ts, offsetS)
    val b = HomeBoard.hourOnly(endTs, offsetS)
    val firstDay = HomeBoard.localDay(first.ts, offsetS)
    val endDay = HomeBoard.localDay(endTs, offsetS)
    val startPrefix = HomeBoard.dayName(firstDay)
    val endPrefix = HomeBoard.dayName(endDay)
    val stepPart =
      if (strip.step == 1) (if (french) "par 1 h" else "1h step")
      else (if (french) "par ${strip.step} h" else "${strip.step}h step")
    return if (endDay != firstDay) "$startPrefix $a → $endPrefix $b · $stepPart"
    else "$startPrefix · $a → $b · $stepPart"
  }

  /** Human-readable span label for a sliced day strip (e.g. « Auj. → Sam »). */
  fun dayChunkTitle(days: List<HomeBoard.DayColumn>): String {
    val a = days.firstOrNull()?.nameShort ?: return ""
    val b = days.lastOrNull()?.nameShort ?: return a
    return "$a → $b"
  }
}
