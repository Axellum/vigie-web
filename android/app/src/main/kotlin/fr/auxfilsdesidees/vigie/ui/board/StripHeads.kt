package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.graphics.Color
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import kotlin.math.max

/*
 * The layout of the strips of « Classique » and « Nuages », as the Home Assistant card's since vigie-api #404 (the owner,
 * 2026-12-20: tinted headers « yes, in both », « coloured figures », « the veil »): a small header over each column, tinted by the
 * sun of its hour or its day as the drawn sky's, the hour or the day in it, and the body of the strip under it. Their ink is the
 * card's version C (the owner, 2026-12-20, « c ok »): white in the dark themes, on the glass and on the gold, the time of now and
 * « Auj. » too, which their ring says; in the light themes the time of now and « Auj. » in the accent and the rest in the ink of
 * the text, each made to read on its tint.
 *
 * A file with nothing of Android in it, so that the tests on the JVM read it.
 */

/** The grey of a header without sun in the light themes, and the gold of a sunny one (the card's `stripHead`). */
private val HEAD_LIGHT = TempScale.rgb(0xE2E8EF)
private val HEAD_GOLD = TempScale.rgb(0xF2C75A)

/** The height of the band of the headers of the hours, and of the days, in px: the header 3 px shorter, then its column. */
internal const val HOUR_HEAD = 22f
internal const val DAY_HEAD = 26f

/**
 * The tint of a header, [k] the sun of its hour or its day (0 to 1, null none): the glass of the drawn sky in the dark themes
 * ([headGlass]), grey to gold in the light ones (the card's `stripHead`).
 */
internal fun stripHead(theme: TempScale.Theme, k: Double?): Color =
  when {
    theme == TempScale.Theme.Dark -> headGlass(k)
    k != null && k > 0 -> TempScale.mix(HEAD_LIGHT, HEAD_GOLD, k.coerceIn(0.0, 1.0))
    else -> HEAD_LIGHT
  }

/**
 * The ink of a header on its [tint] (the card's version C): white in the dark themes; in the light ones the accent for the [first]
 * (the time of now, « Auj. »), the ink of the text for the others. Each made to read at 4.5:1 on its tint ([TempScale.readableOn]):
 * white read at 4.85:1 on the strongest gold of the dark themes, the accent at 2.2:1 there before (the review of 2026-12-20).
 */
internal fun stripHeadInk(pal: BoardPalette, first: Boolean, tint: Color): Color =
  TempScale.readableOn(
    when {
      pal.theme == TempScale.Theme.Dark -> SkyColours.text
      first -> pal.accent
      else -> pal.text
    },
    listOf(tint),
  )

/** A header of a column: its label, its tint, its ink, and the level of the storm of a day after its name (null none). */
internal class StripHead(val text: String, val tint: Color, val ink: Color, val bolt: Int? = null)

/**
 * The headers of the hours (the card's `hourHeads`): the time of now, the name of a new day, else the hour; each tinted by the sun
 * of its hour ([suns]: the drawn sky's `hourSun` on its model, else the share of sun of the slot by day).
 */
internal fun hourHeads(pal: BoardPalette, slots: List<HomeBoard.HourSlot>, now: Long, offsetS: Int, suns: List<Double?>): List<StripHead> =
  slots.mapIndexed { i, x ->
    val text =
      when {
        i == 0 -> HomeBoard.hm(max(now, x.ts), offsetS)
        HomeBoard.localDay(x.ts, offsetS) != HomeBoard.localDay(slots[i - 1].ts, offsetS) -> HomeBoard.dayName(HomeBoard.localDay(x.ts, offsetS))
        else -> HomeBoard.hourOnly(x.ts, offsetS)
      }
    val tint = stripHead(pal.theme, suns[i])
    StripHead(text, tint, stripHeadInk(pal, i == 0, tint))
  }

/**
 * The headers of the days: « Auj. », else the day and its date (its name alone where the column is [tight]), the bolt of its
 * storm after it ([bolts]); each tinted by its hours of sunshine over its daylight ([HomeBoard.DayColumn.share]).
 */
internal fun dayHeads(pal: BoardPalette, days: List<HomeBoard.DayColumn>, tight: Boolean, bolts: List<Int?>): List<StripHead> =
  days.mapIndexed { i, d ->
    val tint = stripHead(pal.theme, d.share)
    StripHead(if (i == 0 || tight) d.nameShort else d.name, tint, stripHeadInk(pal, i == 0, tint), bolts.getOrNull(i))
  }

/**
 * The sun of each hour of a strip for the tint of its header, as the headers of the drawn sky (the card's `hourSuns`): [hourSun] on
 * the model of the sky of the strip, else the share of sun of a slot by day.
 */
internal fun hourSuns(p: PointNow, sky: Map<Long, HomeBoard.Sky>, slots: List<HomeBoard.HourSlot>): List<Double?> {
  val m = SkyModel.of(p, sky, slots[0].ts, slots.last().ts + 3600)
  return slots.map { x -> if (m != null) hourSun(m, x.ts) else if (x.day) x.sun else 0.0 }
}

/** The rain of the wet [slices] between [from] and [to], in mm (the amount of an hour of « Nuages »). */
internal fun hourMm(slices: List<RainSpan>, from: Long, to: Long): Double =
  slices.filter { it.r > 0 && it.to > from && it.from < to }.sumOf { it.r * (minOf(it.to, to) - maxOf(it.from, from)) / 3600.0 }

/** Whether a gust is worth its line: 5 km/h or more above its wind (the card's, since vigie-api #404). */
internal fun gusty(wind: Double?, gust: Double?): Boolean = wind != null && gust != null && gust >= wind + 5

/**
 * What an hour of « Nuages » writes under its veil (the card's of vigie-api #404): its amount from 0.05 mm, the rain of the
 * [slices] of the veil within its hour, in the class of the radar of its wettest slice, else its [chance] from 10 % in the colour
 * of its step; null for neither (an hour dry, with no chance in the answer).
 */
internal fun hourSaid(pal: BoardPalette, slices: List<RainSpan>, from: Long, to: Long, chance: Double?): Ink? {
  val mine = slices.filter { it.r > 0 && it.to > from && it.from < to }
  val mm = hourMm(slices, from, to)
  if (mm >= 0.05) return Ink(HomeBoard.mmText(mm), pal.stripTone(Step.Rain, maxOf(0.1, mine.maxOf { it.r })) ?: pal.rainLight)
  return chance?.takeIf { it >= 10 }?.let { Ink("${HomeBoard.fmt(it)}\u00A0%", pal.stripTone(Step.Chance, it) ?: pal.t3, false) }
}

/** The colour of the UV of a day from 3 (the card's `uvChip`): its tone of the WHO, made to read on the strips. */
internal fun uvInk(pal: BoardPalette, uv: Double): Color {
  val tone =
    when (HomeBoard.uvTone(uv)) {
      "vert" -> pal.green
      "jaune" -> pal.yellow
      "orange" -> pal.orange
      "rouge" -> pal.red
      else -> pal.violet
    }
  return TempScale.readableOn(tone, stripGrounds(pal.grounds, pal.text, pal.glowNight, pal.theme))
}

/**
 * The paint of the tile of a day of « Nuages » under its header (the card's of vigie-api #404): the column of the day ([paint])
 * starts [head] px lower than before the headers, [tile] px tall. With a line of sunshine from [lineTop] to [lineFoot] px down the
 * tile: at its top the gold the column had there before, down to the line, and behind the line the paint of its foot; under the
 * line the tile is drawn as before. On the top of the tile, the line of a sunny day read at 4.3:1 at most in the dark theme, even
 * white (the card's measure, 2026-12-20). The card rounds its stops to 0.1 % of the tile, for its CSS; where that rounding falls
 * inside the line, the app keeps the exact end, so that the paint is flat over all of the window its ink is read on.
 */
internal fun dayTilePaint(paint: BoardPalette.GlowPaint, head: Float, tile: Float, lineTop: Float, lineFoot: Float): BoardPalette.GlowPaint {
  val (_, a0) = paint.stops[0]
  val (o1, a1) = paint.stops[1]
  val top = minOf(r1(lineTop / tile * 100) / 100, lineTop / tile)
  val foot = maxOf(r1(lineFoot / tile * 100) / 100, lineFoot / tile)
  if (foot >= o1) return paint
  fun at(f: Float) = a0 + (a1 - a0) * f / o1
  return BoardPalette.GlowPaint(paint.colour, listOf(0f to at(head / (head + tile)), top to at(foot), foot to at(foot)) + paint.stops.drop(1))
}
