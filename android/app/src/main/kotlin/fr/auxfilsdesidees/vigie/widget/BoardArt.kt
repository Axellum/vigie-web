package fr.auxfilsdesidees.vigie.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.IconStyle
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Vigil
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.DayCurve
import fr.auxfilsdesidees.vigie.ui.board.DayPlan
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.HourPlan
import fr.auxfilsdesidees.vigie.ui.board.cardGlyph
import fr.auxfilsdesidees.vigie.ui.board.column
import fr.auxfilsdesidees.vigie.ui.board.drawDayStrip
import fr.auxfilsdesidees.vigie.ui.board.Step
import fr.auxfilsdesidees.vigie.ui.board.drawDays
import fr.auxfilsdesidees.vigie.ui.board.drawHourStrip
import fr.auxfilsdesidees.vigie.ui.board.drawHours
import fr.auxfilsdesidees.vigie.ui.board.familyIcon
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.windArrow
import kotlin.math.roundToInt

/**
 * The widgets drawn as the site's widgets of 2026-11-27 ([BoardWidget.Look]): the frise (piste F) and the home page of the
 * Home Assistant card drawn smaller. A home screen cannot draw, so the whole content of a widget is one picture at the
 * screen's density, laid out here with the card's palette ([BoardPalette.Dark]) and rules ([HomeBoard]). The card's page is
 * the app's native one ([HomeBoardView][fr.auxfilsdesidees.vigie.ui.board.HomeBoardView]) at its sizes (the card's px, dp in
 * the app) and a scale: its hours and days are the app's own drawing (`ui/board/BoardColumns.kt`, at the picture's density);
 * now, the rain tile and the season are laid out again here, the app's being Compose layouts, which a widget cannot run. As
 * the app's home page, the texts keep their size whatever the phone's font scale, so that nothing overlaps.
 */
object BoardArt {
  private var pal: BoardPalette = BoardPalette.Dark

  internal fun feelsLine(feelsC: Double?, humidityPct: Double?, showHumidity: Boolean): String =
    listOfNotNull(
      feelsC?.let { Lang.pick("ressenti ${Units.deg(it)}", "feels ${Units.deg(it)}") },
      humidityPct?.takeIf { showHumidity }?.let { "${HomeBoard.fmt(it)} %" },
    ).joinToString(" · ")

  internal fun gustInlinePrefix(): String = Lang.pick(" · raf. ", " · gusts ")

  internal fun gustPeakParts(gustKmh: Double, timeText: String): Triple<String, String, String> =
    Triple(Lang.pick("Rafales ", "Gusts "), Units.windFigure(gustKmh), Lang.pick(" vers $timeText", " around $timeText"))

  /** The background of the widgets, the card's (its dark theme): `res/drawable/widget_board.xml` holds the same. */
  val Background = Color(0xFF19232E)

  /**
   * A widget's picture, [w] × [h] dp: the card's page, whole or with the block of [forecast], when [card] (the place widget)
   * and the room holds it; else the frise ([BoardWidget.look]).
   */
  internal fun widget(
    context: Context,
    v: BoardWidget.View,
    w: Float,
    h: Float,
    forecast: BoardWidget.Forecast,
    card: Boolean,
    palette: BoardPalette = BoardPalette.Dark,
  ): Bitmap {
    val medium = BoardWidget.cardPlan(v.point, v.now, false, forecast)
    val large = BoardWidget.cardPlan(v.point, v.now, true, forecast)
    return when (val look = BoardWidget.look(card, w, h, medium.need, large.need)) {
      BoardWidget.Look.Large -> card(context, v, large, BoardWidget.cardFrame(large.need, w, h)!!, w, h, palette)
      BoardWidget.Look.Medium -> card(context, v, medium, BoardWidget.cardFrame(medium.need, w, h)!!, w, h, palette)
      else -> frise(context, v, w, h, look, forecast, palette)
    }
  }

  /** The frise in [look] ([BoardWidget.Look.Line], [BoardWidget.Look.Frise] or [BoardWidget.Look.FriseTall]), [w] × [h] dp. */
  internal fun frise(
    context: Context,
    v: BoardWidget.View,
    w: Float,
    h: Float,
    look: BoardWidget.Look,
    forecast: BoardWidget.Forecast,
    palette: BoardPalette = BoardPalette.Dark,
  ): Bitmap =
    draw(context, w, h, 1f, palette) {
      when (look) {
        BoardWidget.Look.Line -> friseLine(v, w, h, forecast)
        BoardWidget.Look.FriseTall -> friseTall(v, w, h, forecast)
        else -> friseSmall(v, w, h, forecast)
      }
    }

  /** The card's page of [plan] in [frame] ([BoardWidget.cardFrame]), in a room of [w] × [h] dp. */
  internal fun card(
    context: Context,
    v: BoardWidget.View,
    plan: BoardWidget.CardPlan,
    frame: BoardWidget.CardFrame,
    w: Float,
    h: Float,
    palette: BoardPalette = BoardPalette.Dark,
  ): Bitmap =
    draw(context, w, h, frame.scale, palette) { at(frame.left / frame.scale, frame.top) { page(v, plan, frame.width) } }

  /**
   * Scales per-block pixel caps to stay strictly below Android's `6 * displayW * displayH`
   * RemoteViews bitmap memory limit across all screen sizes (even when Glance packs portrait and
   * landscape variants together under `SizeMode.Exact`).
   */
  private fun pixelBudgetScale(context: Context): Float {
    val dm = context.resources.displayMetrics
    val maxBytes = 6f * dm.widthPixels * dm.heightPixels
    // Reference budget is tuned for QHD+ (~27 MB); scale proportionally down on 1080p / 720p screens.
    return (maxBytes / 26_000_000f).coerceIn(0.28f, 1f)
  }

  /**
   * Translucent rounded card surface with subtle vertical glass gradient and 1 dp highlight stroke.
   * Returns null for fully transparent widgets (0 bytes in RemoteViews IPC). Dimensions are capped
   * at 256 px on the longest side (a smooth vertical gradient stretches cleanly) to save IPC memory.
   */
  @Synchronized
  fun surfaceBitmap(context: Context, wDp: Float, hDp: Float, colors: WidgetColors, cornerDp: Float = 24f, side: Float = 256f): Bitmap? {
    if (colors.surfaceTop.alpha <= 0.01f && colors.surfaceBottom.alpha <= 0.01f && colors.border.alpha <= 0.01f) {
      return null
    }
    if (wDp <= 2f || hDp <= 2f) return null
    val rawDensity = context.resources.displayMetrics.density
    val maxSide = maxOf(wDp, hDp) * rawDensity
    val effDensity = if (maxSide > side) rawDensity * (side / maxSide) else rawDensity
    val pw = (wDp * effDensity).roundToInt().coerceAtLeast(2)
    val ph = (hDp * effDensity).roundToInt().coerceAtLeast(2)
    val image = ImageBitmap(pw, ph)
    val at = Density(effDensity, 1f)
    CanvasDrawScope().draw(at, LayoutDirection.Ltr, Canvas(image), Size(pw.toFloat(), ph.toFloat())) {
      val radius = CornerRadius(cornerDp * effDensity)
      val brush =
        androidx.compose.ui.graphics.Brush.verticalGradient(
          0f to colors.surfaceTop,
          1f to colors.surfaceBottom,
          startY = 0f,
          endY = ph.toFloat(),
        )
      drawRoundRect(brush, Offset.Zero, Size(pw.toFloat(), ph.toFloat()), radius)
      if (colors.border.alpha > 0.01f) {
        val strokePx = maxOf(1f, 1f * effDensity)
        val inset = strokePx / 2f
        drawRoundRect(
          colors.border,
          Offset(inset, inset),
          Size((pw - strokePx).coerceAtLeast(1f), (ph - strokePx).coerceAtLeast(1f)),
          CornerRadius((cornerDp * effDensity - inset).coerceAtLeast(0f)),
          style = Stroke(strokePx),
        )
      }
    }
    return shared(image.asAndroidBitmap())
  }

  /** Bounded in-memory cache for small weather glyph bitmaps reused across LazyColumn rows. */
  private val iconCache = LinkedHashMap<String, Bitmap>(32, 0.75f, true)

  /** Renders a single Vigie family weather icon as a crisp small bitmap adapted to [colors]. */
  @Synchronized
  fun weatherIconBitmap(context: Context, kind: String, sizeDp: Float, colors: WidgetColors): Bitmap {
    val key = "$kind|${sizeDp.roundToInt()}|${colors.isLight}"
    iconCache[key]?.takeIf { !it.isRecycled }?.let { return it }
    val rawDensity = context.resources.displayMetrics.density
    val maxPx = if (sizeDp <= 24f) 64f else 96f
    val effDensity = minOf(rawDensity, maxPx / sizeDp.coerceAtLeast(1f))
    val px = (sizeDp * effDensity).roundToInt().coerceAtLeast(8)
    val image = ImageBitmap(px, px)
    val at = Density(effDensity, 1f)
    val palette = colors.boardPalette()
    CanvasDrawScope().draw(at, LayoutDirection.Ltr, Canvas(image), Size(px.toFloat(), px.toFloat())) {
      familyIcon(kind, px / 2f, px / 2f, px * 0.92f, palette, IconStyle.Meridien)
    }
    val bmp = shared(image.asAndroidBitmap())
    iconCache[key] = bmp
    if (iconCache.size > 48) {
      val oldest = iconCache.entries.firstOrNull()?.key
      if (oldest != null) iconCache.remove(oldest)
    }
    return bmp
  }

  /** The side of a sign of [signsBitmap], and the room between two (dp). */
  const val SIGN = 12f
  private const val SIGN_GAP = 4f

  /** The width of [count] signs side by side (dp). */
  fun signsWidth(count: Int): Float = count * SIGN + (count - 1) * SIGN_GAP

  /** The signs of a one-row widget side by side, each drawable in its colour, as one picture. */
  fun signsBitmap(context: Context, signs: List<Pair<Int, Color>>): Bitmap {
    val density = context.resources.displayMetrics.density
    val side = (SIGN * density).roundToInt()
    val bitmap = Bitmap.createBitmap((signsWidth(signs.size) * density).roundToInt(), side, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    signs.forEachIndexed { i, (icon, colour) ->
      val x = (i * (SIGN + SIGN_GAP) * density).roundToInt()
      ContextCompat.getDrawable(context, icon)?.mutate()?.run {
        setTint(colour.toArgb())
        setBounds(x, 0, x + side, side)
        draw(canvas)
      }
    }
    return shared(bitmap)
  }

  /** Rendered modular technical block with its exact dp height for vertical LazyColumn widgets. */
  data class DrawnBlock(val bitmap: Bitmap, val heightDp: Float, val title: String = "")

  /** Renders the app's technical header + now block (optionally with right-side facts) at full width [wDp]. */
  @Synchronized
  internal fun nowBlockBitmap(context: Context, v: BoardWidget.View, wDp: Float, facts: Boolean, colors: WidgetColors): DrawnBlock {
    val safeW = wDp.coerceAtLeast(180f)
    val under = if (facts) factsUnder(v.point, v.now, safeW) else null
    val h = BoardWidget.HEAD + BoardWidget.HEAD_GAP + BoardWidget.NOW + (under?.height ?: 0f)
    val bmp =
      drawCapped(context, safeW, h, 1f, colors.boardPalette(), maxPixels = 115_000f * pixelBudgetScale(context) * h / NOW_BLOCK) {
        val ww = minOf(warningWidth(v, 11f) + 6f, safeW * 0.62f)
        val cy = BoardWidget.HEAD / 2
        pin(6f, cy, 12f, pal.t2, 2.2f)
        textMid(fit(v.name, safeW - 15 - ww - 8, 12.5f, Weight.Bold), 15f, cy, pal.text, 12.5f, Weight.Bold, Paint.Align.LEFT)
        warning(v, safeW - ww, cy, ww, 11f)
        at(0f, BoardWidget.HEAD + BoardWidget.HEAD_GAP) { nowBlock(v.point, v.now, safeW, facts, under) }
      }
    return DrawnBlock(bmp, h)
  }

  /** The height of the block of now with its facts beside it (the card's). */
  private const val NOW_BLOCK = BoardWidget.HEAD + BoardWidget.HEAD_GAP + BoardWidget.NOW

  /** Under this width the words of now (the weather, the feeling, the wind) would be cut short beside the facts. */
  private const val NOW_WORDS_MIN = 118f

  /** The facts of now written under it rather than beside it: in [columns] columns, [height] more for the block. */
  private class FactsUnder(val columns: Int, val height: Float)

  private const val FACTS_GAP = 6f
  private const val FACTS_COLUMN_GAP = 10f

  /**
   * Where now's facts go in a room of [w]: beside now (null) when its words keep [NOW_WORDS_MIN] at least, else under it, in
   * two columns when every line holds in half the width, one otherwise (a widget of four cells, 272 dp of room on the Pixel,
   * left « Bruin… » and « resse… » between the temperature and the facts).
   */
  private fun factsUnder(p: PointNow, now: Long, w: Float): FactsUnder? {
    val m = HomeBoard.now(p, now)
    val k = nowScale(w)
    val small = if (k < 0.9f) 11f else 12f
    val lines = nowFacts(p, now, small)
    if (lines.isEmpty()) return null
    if (w - nowWordsX(m, k) - factsWidth(k) - 8 >= NOW_WORDS_MIN) return null
    val half = (w - FACTS_COLUMN_GAP) / 2
    val fitsHalf = lines.all { (sunDot, runs) -> (if (sunDot) 16f else 0f) + runs.sumOf { measure(it.s, it.size, it.weight).toDouble() }.toFloat() <= half }
    val columns = if (fitsHalf) 2 else 1
    val rows = (lines.size + columns - 1) / columns
    val lh = small * 1.3f
    return FactsUnder(columns, FACTS_GAP + rows * lh + (rows - 1) * 2 + 2)
  }

  /** How many of now's words go (`less`: 1 the gust, 2 the humidity too) and the scale of its icon and temperature. */
  private fun nowLess(w: Float): Int = if (w < 340) 2 else if (w < 370) 1 else 0

  private fun nowScale(w: Float): Float = (w / 448f).coerceIn(if (nowLess(w) >= 2) 0.72f else 0.8f, 1f)

  /** Where now's words start: after the icon and the temperature at the scale [k]. */
  private fun nowWordsX(m: HomeBoard.Now, k: Float): Float {
    val icon = (54 * k).roundToInt().toFloat()
    var x = icon + 8
    m.temp?.let {
      val s = Units.deg(it)
      val size = (52 * k).roundToInt().toFloat()
      x += measure(s, size, Weight.Bold, -1f / size) + 8
    }
    return x
  }

  /** The width of the facts beside now at the scale [k]. */
  private fun factsWidth(k: Float): Float = (146 * maxOf(k, 0.8f)).roundToInt().toFloat()

  /** Renders the app's 5-minute PIAF rain tile at full width [wDp], or null outside France. */
  @Synchronized
  internal fun rainTileBitmap(context: Context, v: BoardWidget.View, wDp: Float, colors: WidgetColors): DrawnBlock? {
    val rain = v.rain ?: return null
    val safeW = wDp.coerceAtLeast(180f)
    val h = BoardWidget.TILE
    val bmp =
      drawCapped(context, safeW, h, 1f, colors.boardPalette(), maxPixels = 80_000f * pixelBudgetScale(context)) {
        rainTile(rain, v.age, safeW)
      }
    return DrawnBlock(bmp, h)
  }

  /** Renders the app's seasonal alert pill (avalanche, drought, pollen…) at full width [wDp], or null when none. */
  @Synchronized
  internal fun seasonPillBitmap(context: Context, v: BoardWidget.View, wDp: Float, colors: WidgetColors): DrawnBlock? {
    val pill = HomeBoard.seasonPill(v.point, v.now) ?: return null
    val safeW = wDp.coerceAtLeast(180f)
    val h = BoardWidget.SEASON
    val bmp =
      drawCapped(context, safeW, h, 1f, colors.boardPalette(), maxPixels = 55_000f * pixelBudgetScale(context)) {
        seasonPill(pill, safeW)
      }
    return DrawnBlock(bmp, h)
  }

  /**
   * Renders one modern hourly strip slice using the app's [drawHourStrip] (3-level clouds, temperature curve,
   * light curve in W/m², logarithmic radar-colored rain columns, lightning bolts, wind arrows & colored gusts).
   */
  @Synchronized
  internal fun hourStripBitmap(
    context: Context,
    v: BoardWidget.View,
    slice: HomeBoard.HourStrip,
    wDp: Float,
    colors: WidgetColors,
    french: Boolean,
    highlightFirst: Boolean = true,
  ): DrawnBlock {
    val safeW = wDp.coerceAtLeast(180f)
    val cw = safeW / slice.slots.size
    val plan = HourPlan(v.point, v.now, slice, cw)
    val h = plan.height
    val bmp =
      drawCapped(context, safeW, h, 1f, colors.boardPalette(), maxPixels = 135_000f * pixelBudgetScale(context)) {
        drawHourStrip(measurer, plan, pal, highlightFirst = highlightFirst, icons = IconStyle.Meridien)
      }
    return DrawnBlock(bmp, h, WidgetLayout.hourChunkTitle(slice, v.offsetS, french))
  }

  /**
   * Renders one modern daily strip slice using the app's [drawDayStrip] (3-level clouds, max/min temperature
   * curves + gradient band, light curve, radar-colored rain columns, wind & gusts).
   */
  @Synchronized
  internal fun dayStripBitmap(
    context: Context,
    v: BoardWidget.View,
    days: List<HomeBoard.DayColumn>,
    wDp: Float,
    colors: WidgetColors,
    highlightFirst: Boolean = true,
  ): DrawnBlock {
    val safeW = wDp.coerceAtLeast(180f)
    val cw = safeW / days.size
    val plan = DayPlan(v.point, v.now, days, cw, all = HomeBoard.days(v.point, v.now, 14))
    val h = plan.height
    val bmp =
      drawCapped(context, safeW, h, 1f, colors.boardPalette(), maxPixels = 145_000f * pixelBudgetScale(context)) {
        drawDayStrip(measurer, plan, pal, highlightFirst = highlightFirst, icons = IconStyle.Meridien)
      }
    return DrawnBlock(bmp, h, WidgetLayout.dayChunkTitle(days))
  }

  /** Renders a compact single-row or two-row frise filling [wDp] × [hDp] with capped bitmap memory. */
  @Synchronized
  internal fun friseFittedBitmap(
    context: Context,
    v: BoardWidget.View,
    wDp: Float,
    hDp: Float,
    oneRow: Boolean,
    forecast: BoardWidget.Forecast,
    colors: WidgetColors,
  ): Bitmap =
    drawCapped(context, wDp.coerceAtLeast(140f), hDp.coerceAtLeast(48f), 1f, colors.boardPalette(), maxPixels = 160_000f * pixelBudgetScale(context)) {
      if (oneRow) friseLine(v, wDp.coerceAtLeast(140f), hDp.coerceAtLeast(48f), forecast)
      else friseSmall(v, wDp.coerceAtLeast(140f), hDp.coerceAtLeast(48f), forecast)
    }

  /** The compact row of the next hours or days (the frise's columns), [hDp] high: what a card shows of the forecast without scrolling. */
  @Synchronized
  internal fun forecastRowBitmap(context: Context, v: BoardWidget.View, wDp: Float, hDp: Float, forecast: BoardWidget.Forecast, colors: WidgetColors): DrawnBlock? {
    val safeW = wDp.coerceAtLeast(180f)
    val cols = BoardWidget.friseColumns(v.point, v.now, forecast, WidgetLayout.rowColumns(safeW, days = forecast == BoardWidget.Forecast.Days), afterBox = v.rain != null)
    if (cols.isEmpty()) return null
    val bmp =
      drawCapped(context, safeW, hDp, 1f, colors.boardPalette(), maxPixels = 110_000f * pixelBudgetScale(context)) {
        friseColumns(cols, safeW, hDp, big = hDp >= ROW_BIG_FROM, offsetS = v.offsetS)
      }
    val title = context.getString(if (forecast == BoardWidget.Forecast.Days) R.string.widget_page_days else R.string.widget_page_hours)
    return DrawnBlock(bmp, hDp, title)
  }

  /** From this height the columns are drawn large, with the rain of each under it. */
  private const val ROW_BIG_FROM = 84f

  /** The height of now's block without the facts under it, and what those add; the facts beside it add nothing. */
  @Synchronized
  internal fun nowHeights(v: BoardWidget.View, wDp: Float): Pair<Float, Float> = NOW_BLOCK to (factsUnder(v.point, v.now, wDp.coerceAtLeast(180f))?.height ?: 0f)

  /** Renders compact 5-minute PIAF rain bars for the Flash banner. */
  @Synchronized
  fun miniRainBarsBitmap(context: Context, bars: List<HomeBoard.Bar>, wDp: Float, hDp: Float, colors: WidgetColors): Bitmap {
    val effDensity = minOf(context.resources.displayMetrics.density, 2.5f)
    val pw = (wDp * effDensity).roundToInt().coerceAtLeast(12)
    val ph = (hDp * effDensity).roundToInt().coerceAtLeast(6)
    val image = ImageBitmap(pw, ph)
    val at = Density(effDensity, 1f)
    CanvasDrawScope().draw(at, LayoutDirection.Ltr, Canvas(image), Size(pw.toFloat(), ph.toFloat())) {
      if (bars.isEmpty()) return@draw
      val gap = 2f * effDensity
      val bw = ((pw - gap * (bars.size - 1)) / bars.size).coerceAtLeast(1.5f)
      bars.forEachIndexed { i, b ->
        val hh = BoardWidget.barHeight(b.r, hDp, dry = 2.5f) * effDensity
        val barColor = if (b.r > 0) colors.rainOf(b.r) else colors.hollow
        drawRoundRect(
          barColor,
          Offset(i * (bw + gap), (ph - hh).coerceAtLeast(0f)),
          Size(bw, hh.coerceAtMost(ph.toFloat())),
          CornerRadius(minOf(2f * effDensity, bw / 2f)),
        )
      }
    }
    return shared(image.asAndroidBitmap())
  }

  // ========================================================================================================== the frise

  private const val TOP = 34f
  private const val TOP_TALL = 44f
  private const val SAY = 18f
  private const val FGAP = 5f
  private const val FOOT_SIZE = 12f
  private const val FOOT_TEXT = 17f

  /** The site's small widget: now, the place and the warning on top; the band of the hour and the columns; the sentence of the rain. */
  private fun DrawScope.friseSmall(v: BoardWidget.View, w: Float, h: Float, forecast: BoardWidget.Forecast) {
    top(v, 0f, w, TOP, big = false)
    val y = TOP + FGAP
    band(v, 0f, y, w, h - y - FGAP - SAY, forecast, big = false)
    say(v, 0f, h - SAY, w)
  }

  /**
   * The frise larger, in the middle of the height: its band at most 124 dp, the days at most 110, the rain at the foot of every
   * column; from [BoardWidget.TALL_DAYS_FROM] the band holds the hours and the next days stand under the sentence (the
   * site's large widget where the card draws no home page).
   */
  private fun DrawScope.friseTall(v: BoardWidget.View, w: Float, h: Float, forecast: BoardWidget.Forecast) {
    val days = if (h >= BoardWidget.TALL_DAYS_FROM) BoardWidget.friseColumns(v.point, v.now, BoardWidget.Forecast.Days, 6, false) else emptyList()
    val fixed = TOP_TALL + FGAP + FGAP + SAY + (if (days.isNotEmpty()) FGAP else 0f)
    val free = h - fixed
    val bandH = if (days.isNotEmpty()) minOf(124f, free * 124 / 234) else minOf(124f, free)
    val daysH = if (days.isNotEmpty()) minOf(110f, free - bandH) else 0f
    var y = (h - fixed - bandH - daysH) / 2
    top(v, y, w, TOP_TALL, big = true)
    y += TOP_TALL + FGAP
    band(v, 0f, y, w, bandH, if (days.isNotEmpty()) BoardWidget.Forecast.Hours else forecast, big = true)
    y += bandH + FGAP
    say(v, 0f, y, w)
    if (days.isNotEmpty()) at(0f, y + SAY + FGAP) { friseColumns(days, w, daysH, big = true, offsetS = v.offsetS) }
  }

  /** One row of the grid: now and the place on the left, the band beside them; the sentence of the rain and the warning under them. */
  private fun DrawScope.friseLine(v: BoardWidget.View, w: Float, h: Float, forecast: BoardWidget.Forecast) {
    val bandH = h - SAY - 4
    val left = 84f
    val by = (bandH - 42) / 2
    var x = 0f
    if (v.kind != null) {
      familyIcon(v.kind, 13f.px, (by + 13).px, 26f.px, pal, IconStyle.Meridien)
      x = 29f
    }
    v.tempC?.let { textMid(Units.deg(it), x, by + 13, pal.temperature(it), 24f, Weight.Bold, Paint.Align.LEFT) }
    pin(5f, by + 35, 10f, pal.t2, 2.2f)
    // « Ici à 14 h 05 · Biarritz » does not fit here: the town alone, rather than the date cut or « Ici » without it.
    val name = v.town?.takeIf { measure(v.name, 11f, Weight.Bold) > left - 13 } ?: v.name
    textMid(fit(name, left - 13, 11f, Weight.Bold), 13f, by + 35, pal.text, 11f, Weight.Bold, Paint.Align.LEFT)
    band(v, left + 6, 0f, w - left - 6, bandH, forecast, big = false)
    val ww = warningWidth(v, 10.5f).let { if (v.warnings.ago != null) minOf(it, w * 0.62f) else it }
    say(v, 0f, h - SAY, w - ww - 8)
    warning(v, w - ww, h - SAY / 2, ww, 10.5f)
  }

  /** The weather now (icon and temperature), then the place and the warning on two lines. */
  private fun DrawScope.top(v: BoardWidget.View, y: Float, w: Float, height: Float, big: Boolean) {
    val cy = y + height / 2
    val icon = if (big) 36f else 30f
    var x = 0f
    if (v.kind != null) {
      familyIcon(v.kind, (icon / 2).px, cy.px, icon.px, pal, IconStyle.Meridien)
      x += icon + 3
    }
    v.tempC?.let {
      val s = Units.deg(it)
      textMid(s, x, cy, pal.temperature(it), icon, Weight.Bold, Paint.Align.LEFT)
      x += measure(s, icon, Weight.Bold)
    }
    x += 8
    pin(x + 6, cy - 7.5f, 12f, pal.t2, 2.2f)
    textMid(fit(v.name, w - x - 15, 12f, Weight.Bold), x + 15, cy - 7.5f, pal.text, 12f, Weight.Bold, Paint.Align.LEFT)
    warning(v, x, cy + 7.5f, w - x, 10.5f)
  }

  /**
   * The band: the box of the hour (its twelve steps of rain on a tint of rain, the hour of the first step, « +1 h ») when the
   * API serves the rain of the hour, then the columns of the next hours or days.
   */
  private fun DrawScope.band(v: BoardWidget.View, x: Float, y: Float, w: Float, h: Float, forecast: BoardWidget.Forecast, big: Boolean) {
    if (h < 20 || w < 40) return
    val bars = v.rain?.bars.orEmpty()
    var cx = x
    if (bars.isNotEmpty()) {
      val bw = w * 0.36f
      hourBox(bars, v.offsetS, x, y, bw, h)
      cx += bw + 6
    }
    val room = x + w - cx
    val most = if (bars.isNotEmpty()) 5 else 6
    // Two columns at least, three only where each keeps 30 dp: on one row three cells wide, three columns of 21 dp wrote
    // « 11°12°13° » as one word.
    val count = (room / (if (big) 40f else 34f)).toInt().coerceIn(if (room >= 90f) 3 else 2, most)
    val cols = BoardWidget.friseColumns(v.point, v.now, forecast, count, bars.isNotEmpty())
    if (cols.isNotEmpty()) at(cx, y) { friseColumns(cols, room, h, big, v.offsetS) }
  }

  private fun DrawScope.hourBox(bars: List<HomeBoard.Bar>, offsetS: Int, x: Float, y: Float, w: Float, h: Float) {
    drawRoundRect(pal.rain.copy(alpha = 0.12f), Offset(x.px, y.px), Size(w.px, h.px), CornerRadius(6f.px))
    drawRoundRect(pal.rain.copy(alpha = 0.45f), Offset((x + 0.5f).px, (y + 0.5f).px), Size((w - 1).px, (h - 1).px), CornerRadius(5.5f.px), style = Stroke(1f.px))
    val ix = x + 5
    val iw = w - 10
    val my = y + 3 + 6.5f
    val tight = iw < 76f
    val labelSize = if (tight) 9.5f else 10.5f
    val t0 = if (bars[0].known) HomeBoard.hm(bars[0].at, offsetS).let { if (tight) it.replace("\u00A0", "").replace(" ", "") else it } else ""
    val plus = if (tight) "+1h" else "+1\u00A0h"
    if (t0.isNotEmpty()) textMid(t0, ix, my, pal.rain, labelSize, Weight.Bold, Paint.Align.LEFT)
    val t0W = if (t0.isNotEmpty()) measure(t0, labelSize, Weight.Bold) else 0f
    val plusW = measure(plus, labelSize, Weight.Medium)
    if (t0W + plusW + 4f <= iw) textMid(plus, ix + iw, my, pal.t3, labelSize, Weight.Medium, Paint.Align.RIGHT)
    val by = y + 3 + 13 + 2
    val bh = y + h - 3 - by
    if (bh < 4) return
    val gap = 2f
    val bw = (iw - gap * (bars.size - 1)) / bars.size
    bars.forEachIndexed { i, b ->
      val hh = BoardWidget.barHeight(b.r, bh)
      drawRoundRect(if (b.r > 0) pal.rainOf(b.r) else pal.hollow, Offset((ix + i * (bw + gap)).px, (by + bh - hh).px), Size(bw.px, hh.px), CornerRadius(minOf(2f, bw / 2).px))
    }
  }

  /**
   * The columns of the frise in [w] × [h] (the site's `friseSvg`): the hour or the day, its icon, its temperature (the highest
   * over the lowest for a narrow day, side by side otherwise), and under the temperature of an hour its rain when there is
   * room. No ring: the box of the hour before them is « now ». Taller ([big] with room under the temperature), the rain stands
   * at the foot of every column as the card draws it: its bar and its amount, « sec » for a dry day ([rainFoot]).
   */
  private fun DrawScope.friseColumns(list: List<BoardWidget.FriseColumn>, w: Float, h: Float, big: Boolean, offsetS: Int) {
    val n = list.size
    val cw = w / n
    val compact = !big && h < 52f
    val ic = if (big) 28f else if (compact) 13f else 19f
    val ts = if (big) 17f else if (compact) 11.5f else 13f
    val ls = if (big) 12f else if (compact) 9.5f else 10.5f
    val yLab = ls + if (compact) 1.5f else 2f
    val yIcon = yLab + (if (compact) 2f else 3f) + ic / 2
    val yTemp = minOf(h - (if (compact) 3f else 4f), yIcon + ic / 2 + ts + (if (compact) 0f else 1f))
    val room = h - yTemp >= ts - 1
    val stacked = room && cw < 46 && list.any { it.low != null }
    val footBase = h - FOOT_TEXT - 2
    val footBar = footBase - (if (stacked) yTemp + ts + 3 else yTemp + 8)
    val foot = big && footBar >= 10
    list.forEachIndexed { i, x ->
      val cx = cw * (i + 0.5f)
      column(pal, cw * i, cw, h, pal.glow(x.sun, x.day, h.px), false, 6f)
      // A temperature made to read on the glow of its column, its digits standing 0.36 of their size over the baseline.
      fun ink(t: Double, baseline: Float, size: Float) = pal.baselineInk(t, x.sun, x.day, baseline, size, h)
      val label = x.name ?: x.ts?.let { t -> HomeBoard.hourOnly(t, offsetS).let { if (cw < 26) it.takeWhile { c -> c.isDigit() } else it } }.orEmpty()
      text(label, cx, yLab, pal.t2, ls)
      familyIcon(x.kind, cx.px, yIcon.px, ic.px, pal, IconStyle.Meridien)
      if (foot) rainFoot(x, cx, cw, footBase, footBar, h)
      val high = Units.deg(x.high)
      val low = x.low
      when {
        low == null -> {
          text(high, cx, yTemp, ink(x.high, yTemp, ts), ts)
          val mm = x.mm
          if (!foot && room && mm != null && mm >= 0.1) text(HomeBoard.fmt(mm, if (mm < 10) 1 else 0), cx, yTemp + ts - 0.5f, pal.rainInk(mm), ts - 3)
        }
        stacked -> {
          text(high, cx, yTemp, ink(x.high, yTemp, ts), ts)
          text(Units.deg(low), cx, yTemp + ts - 1, ink(low, yTemp + ts - 1, ts - 2.5f), ts - 2.5f, Weight.Medium)
        }
        else -> {
          val lowText = Units.deg(low)
          val a = measure(high, ts, Weight.Bold)
          val b = measure(lowText, ts - 2.5f, Weight.Medium)
          val left = cx - (a + 2 + b) / 2
          text(high, left, yTemp, ink(x.high, yTemp, ts), ts, align = Paint.Align.LEFT)
          text(lowText, left + a + 2, yTemp, ink(low, yTemp, ts - 2.5f), ts - 2.5f, Weight.Medium, Paint.Align.LEFT)
        }
      }
    }
  }

  /**
   * The rain at the foot of a column of the frise, as the card draws it: the bar standing on [base], at most [most] tall (the
   * card's heights shrunk to fit), its amount under it; an hour's millimetres, a day's « 6 mm », « sec » for a dry day or its chance alone, a flat
   * bar for a dry hour.
   */
  private fun DrawScope.rainFoot(x: BoardWidget.FriseColumn, cx: Float, cw: Float, base: Float, most: Float, h: Float) {
    val mm = x.mm ?: return
    val day = x.low != null
    val wet = mm >= if (day) 0.5 else 0.1
    val k = minOf(1f, most / 24f)
    val bh = if (!wet) 2f else (if (day) HomeBoard.dayBar(mm) else HomeBoard.hourBar(mm, 1)) * k
    val bw = if (day) minOf(26f, cw * 0.55f) else minOf(18f, cw * 0.5f)
    val colour = if (!wet) pal.hollow else pal.rainOf(x.rate)
    drawRoundRect(colour, Offset((cx - bw / 2).px, (base - bh).px), Size(bw.px, bh.px), CornerRadius(minOf(4f, bh / 2).px))
    val words =
      when {
        wet && day -> "${if (mm < 1) HomeBoard.fmt(mm, 1) else HomeBoard.fmt(mm)} mm"
        wet -> HomeBoard.fmt(mm, if (mm < 10) 1 else 0)
        day -> HomeBoard.dayRainText(mm, x.chance)!!
        else -> return
      }
    label(fit(words, cw - 4, FOOT_SIZE, Weight.Bold), cx, h - FOOT_TEXT, FOOT_SIZE, if (wet) pal.rainInk(x.rate) else pal.t3)
  }

  /** The sentence of the rain: the umbrella, when it comes and how strong (or until when it stays dry); the time of an old read. */
  private fun DrawScope.say(v: BoardWidget.View, x: Float, y: Float, w: Float) {
    val cy = y + SAY / 2
    cardGlyph("parapluie", (x + 7).px, cy.px, 14f.px, pal.rain, 2.3f)
    val hx = x + 19
    val head = fit(v.sayHead, x + w - hx, 13f, Weight.Bold)
    textMid(head, hx, cy, pal.text, 13f, Weight.Bold, Paint.Align.LEFT)
    val sub = v.saySub.ifEmpty { v.age.orEmpty() }
    if (sub.isEmpty()) return
    val sx = hx + measure(head, 13f, Weight.Bold) + 5
    if (x + w - sx > 24) textMid(fit(sub, x + w - sx, 11.5f, Weight.Medium), sx, cy, if (v.age != null) AppPalette.Sky.warning else pal.t2, 11.5f, Weight.Medium, Paint.Align.LEFT)
  }

  /** The width of the warning's words at [size], its sign or its dot included. */
  private fun warningWidth(v: BoardWidget.View, size: Float): Float {
    val words = BoardWidget.pill(v.warnings)
    return if (words != null) 15 + measure(words, size, Weight.Bold)
    else (if (v.warnings.state == Vigil.State.None) 11f else 0f) + measure(v.warnings.short, size, Weight.Medium)
  }

  /**
   * The warning, discreet: its sign and its words in the colour of its level (no pill); without one, its quiet words in grey
   * (« Aucune vigilance », a green dot before them). From [x] on the line [cy], cut at [room].
   */
  private fun DrawScope.warning(v: BoardWidget.View, x: Float, cy: Float, room: Float, size: Float) {
    val words = BoardWidget.pill(v.warnings)
    if (words != null) {
      val c = levelColour(v.warnings.level)
      cardGlyph("danger", (x + 6).px, cy.px, 12f.px, c, 2.3f)
      // Too long for the room: the hazard is cut, never how long ago an old warning was read.
      val tail = v.warnings.ago?.let { " · $it" }.orEmpty()
      val left = room - 15 - measure(tail, size, Weight.Bold)
      val said = if (tail.isEmpty() || left < 24) fit(words, room - 15, size, Weight.Bold) else fit(words.removeSuffix(tail), left, size, Weight.Bold) + tail
      textMid(said, x + 15, cy, c, size, Weight.Bold, Paint.Align.LEFT)
      return
    }
    var tx = x
    if (v.warnings.state == Vigil.State.None) {
      drawCircle(pal.green, 3f.px, Offset((x + 3).px, cy.px))
      tx += 11
    }
    val left = x + room - tx
    val said = v.warnings.shortIn { fit(it, left, size, Weight.Medium) == it }
    textMid(fit(said, left, size, Weight.Medium), tx, cy, pal.t3, size, Weight.Medium, Paint.Align.LEFT)
  }

  // ===================================================================================================== the card's page

  /** The page: the place and the warning, now, the rain tile, the season, the hours, the days; [w] the card's width. */
  private fun DrawScope.page(v: BoardWidget.View, plan: BoardWidget.CardPlan, w: Float) {
    val ww = warningWidth(v, 11f).let { if (v.warnings.ago != null) minOf(it, w * 0.62f) else it }
    val cy = BoardWidget.HEAD / 2
    pin(6f, cy, 12f, pal.t2, 2.2f)
    textMid(fit(v.name, w - 15 - ww - 12, 12.5f, Weight.Bold), 15f, cy, pal.text, 12.5f, Weight.Bold, Paint.Align.LEFT)
    warning(v, w - ww, cy, ww, 11f)
    var y = BoardWidget.HEAD + BoardWidget.HEAD_GAP
    at(0f, y) { nowBlock(v.point, v.now, w, plan.facts) }
    y += BoardWidget.NOW
    if (plan.tile && v.rain != null) {
      y += BoardWidget.GAP
      at(0f, y) { rainTile(v.rain, v.age, w) }
      y += BoardWidget.TILE
    }
    plan.season?.let {
      y += BoardWidget.GAP
      at(0f, y) { seasonPill(it, w) }
      y += BoardWidget.SEASON
    }
    if (plan.hours) {
      HomeBoard.hours(v.point, v.now, w)?.let {
        y += BoardWidget.GAP
        at(0f, y) { drawHours(measurer, it, v.offsetS, w, pal, IconStyle.Meridien) }
        y += plan.hoursHeight
      }
    }
    if (plan.days.isNotEmpty()) {
      y += BoardWidget.GAP
      at(0f, y) { drawDays(measurer, plan.days, w, pal, DayCurve.prepare(v.point, plan.days, v.now), IconStyle.Meridien) }
    }
  }

  /**
   * Now (the app's `NowBlock`): icon, temperature in its colour, the weather, feeling and humidity, the wind; with [facts],
   * beside it the gusts to come, the pressure, the air and the UV, the sun. Under 370 the gust of now goes, under 340 the
   * humidity too, and the icon and the temperature are smaller: the card's rule.
   */
  private fun DrawScope.nowBlock(p: PointNow, now: Long, w: Float, facts: Boolean, under: FactsUnder? = null) {
    val m = HomeBoard.now(p, now)
    val less = nowLess(w)
    val k = nowScale(w)
    val small = if (k < 0.9f) 11f else 12f
    val cy = BoardWidget.NOW / 2
    val icon = (54 * k).roundToInt().toFloat()
    familyIcon(m.kind, (icon / 2).px, cy.px, icon.px, pal, IconStyle.Meridien)
    m.temp?.let {
      val s = Units.deg(it)
      val size = (52 * k).roundToInt().toFloat()
      textMid(s, icon + 8, cy, pal.temperature(it), size, Weight.Bold, Paint.Align.LEFT, spacing = -1f / size)
    }
    val x = nowWordsX(m, k)
    val factLines = if (facts) nowFacts(p, now, small) else emptyList()
    val fw = if (factLines.isNotEmpty() && under == null) factsWidth(k) else 0f
    val midW = w - x - (if (fw > 0) fw + 8 else 0f)
    // The middle column: the weather, the feeling and the humidity, the wind.
    val lines = ArrayList<Pair<Double?, List<Run>>>()
    m.label?.let { lines += null to listOf(Run(it, pal.text, (15 * minOf(k, 1.1f)).roundToInt().toFloat(), Weight.Bold)) }
    val feels = feelsLine(m.feels, m.humidity, less < 2)
    if (feels.isNotEmpty()) lines += null to listOf(Run(feels, pal.t2, 12f, Weight.Medium))
    m.wind?.let { wind ->
      val runs = arrayListOf(Run(Units.windFigure(wind), pal.stripTone(Step.Wind, wind) ?: pal.text, 13f, Weight.Bold), Run(" ${Units.windUnit()}", pal.t2, 13f, Weight.Medium))
      if (m.gust != null && less < 1) {
        runs += Run(gustInlinePrefix(), pal.t2, 13f, Weight.Medium)
        runs += Run(Units.windFigure(m.gust), pal.stripTone(Step.Gust, m.gust) ?: pal.text, 13f, Weight.Bold)
      }
      lines += m.deg to runs
    }
    val heights = lines.map { (_, r) -> r.maxOf { it.size } * 1.25f }
    var ly = cy - (heights.sum() + 3 * (lines.size - 1)) / 2
    lines.forEachIndexed { i, (deg, runs) ->
      val mid = ly + heights[i] / 2
      var rx = x
      if (deg != null) {
        windArrow((rx + 6.5f).px, mid.px, 13f.px, deg, pal.stripTone(Step.Wind, m.wind) ?: pal.t3)
        rx += 13 + 4
      }
      writeRuns(runs, rx, mid, x + midW - rx)
      ly += heights[i] + 3
    }
    if (fw > 0) {
      val fx = w - fw
      val lh = small * 1.3f
      var fy = cy - (lh * factLines.size + 2 * (factLines.size - 1)) / 2
      for ((sunDot, runs) in factLines) {
        val mid = fy + lh / 2
        var rx = fx
        if (sunDot) {
          drawCircle(pal.yellow, 2.5f.px, Offset((rx + 6).px, mid.px))
          rx += 16
        }
        writeRuns(runs, rx, mid, fx + fw - rx)
        fy += lh + 2
      }
    }
    if (under != null && factLines.isNotEmpty()) {
      // Under now, from its left edge: row by row, in one or two columns.
      val lh = small * 1.3f
      val cellW = (w - FACTS_COLUMN_GAP * (under.columns - 1)) / under.columns
      factLines.forEachIndexed { i, (sunDot, runs) ->
        val fx = (i % under.columns) * (cellW + FACTS_COLUMN_GAP)
        val mid = BoardWidget.NOW + FACTS_GAP + (i / under.columns) * (lh + 2) + lh / 2
        var rx = fx
        if (sunDot) {
          drawCircle(pal.yellow, 2.5f.px, Offset((rx + 6).px, mid.px))
          rx += 16
        }
        writeRuns(runs, rx, mid, fx + cellW - rx)
      }
    }
  }

  /** The lines beside now (the app's `nowFacts`): (with the sun's dot, the line). */
  private fun nowFacts(p: PointNow, now: Long, size: Float): List<Pair<Boolean, List<Run>>> {
    val off = p.utcOffsetS
    val out = ArrayList<Pair<Boolean, List<Run>>>()
    fun plain(s: String) = Run(s, pal.t2, size, Weight.Medium)
    fun strong(s: String, c: Color) = Run(s, c, size, Weight.Bold)
    HomeBoard.gustPeak(p, now)?.let { (v, at) ->
      val (prefix, value, suffix) = gustPeakParts(v, HomeBoard.hm(at, off))
      out += false to listOf(plain(prefix), strong(value, pal.stripTone(Step.Gust, v) ?: pal.text), plain(suffix))
    }
    p.pressureHpa?.let { hpa ->
      val tr = HomeBoard.pressureTrend(p, now)
      out += false to listOf(strong(HomeBoard.fmt(hpa), pal.text), plain(" hPa" + if (tr.isNotEmpty()) " $tr" else ""))
    }
    if (p.aqiEu != null || p.uvIndex != null) {
      val runs = ArrayList<Run>()
      p.aqiEu?.let { aqi ->
        val (word, tone) = HomeBoard.air(aqi)
        runs += plain("Air ")
        runs += strong(word, pal.tone(tone))
      }
      p.uvIndex?.let { uv -> runs += plain(if (p.aqiEu != null) " · UV ${HomeBoard.fmt(uv)}" else "UV ${HomeBoard.fmt(uv)}") }
      out += false to runs
    }
    HomeBoard.sunTimes(p, now)?.takeIf { it.rise != null || it.set != null }?.let { s ->
      val set = s.set?.let { "↓ ${HomeBoard.hm(it, off)}" }
      val rise = s.rise?.let { "↑ ${HomeBoard.hm(it, off)}" }
      out += true to listOf(plain((if (s.up) listOf(set, rise) else listOf(rise, set)).filterNotNull().joinToString(" · ")))
    }
    return out
  }

  /**
   * The rain of the next hour (the app's `RainTileView`): when it comes, how strong, a bar per step and the hours under them.
   * Its words have the room they need and the bars take what is left, 60 at least (the site's widget: « Pas de pluie dans
   * l’heure » is otherwise cut); a dry hour leaves out its dots rather than cut when the next rain comes; an old read keeps
   * its bars, its time in the warning colour under the words.
   */
  private fun DrawScope.rainTile(r: BoardWidget.Rain, age: String?, w: Float) {
    val h = BoardWidget.TILE
    drawRoundRect(pal.rain.copy(alpha = 0.12f), Offset.Zero, Size(w.px, h.px), CornerRadius(12f.px))
    drawRoundRect(pal.rain.copy(alpha = 0.45f), Offset(0.5f.px, 0.5f.px), Size((w - 1).px, (h - 1).px), CornerRadius(11.5f.px), style = Stroke(1f.px))
    val cy = h / 2
    cardGlyph("parapluie", 23f.px, cy.px, 22f.px, pal.rain, 2.2f)
    val tx = 44f
    // Of an old read, its time (« relevé de 13 h 45 »): the longer words of its age would be cut beside the bars.
    val sub = r.sub
    val need = maxOf(measure(r.head, 15f, Weight.Bold), if (sub.isEmpty()) 0f else measure(sub, 12f, Weight.Medium))
    // A dry hour's bars are only dots: they give way when the sentence (when the next rain comes) would be cut.
    val withBars = r.bars.isNotEmpty() && (r.bars.any { it.r > 0 } || need <= w - tx - 12 - 70)
    val most = w - tx - 12 - (if (withBars) 70f else 0f)
    val textW = minOf(most, need)
    if (sub.isEmpty()) textMid(fit(r.head, textW, 15f, Weight.Bold), tx, cy, pal.text, 15f, Weight.Bold, Paint.Align.LEFT)
    else {
      textMid(fit(r.head, textW, 15f, Weight.Bold), tx, cy - 8, pal.text, 15f, Weight.Bold, Paint.Align.LEFT)
      textMid(fit(sub, textW, 12f, Weight.Medium), tx, cy + 9.5f, if (age != null) AppPalette.Sky.warning else pal.t2, 12f, Weight.Medium, Paint.Align.LEFT)
    }
    if (!withBars) return
    val bx = tx + textW + 10
    val bw = w - 12 - bx
    // The card's container rule: the middle hour goes under 130, all of them under 80.
    val marks = if (bw <= 80) emptyList() else if (bw <= 130 && r.marks.size == 3) listOf(r.marks[0], r.marks[2]) else r.marks
    val top = cy - (30 + (if (marks.size > 1) 3 + 12 else 0)) / 2f
    val n = r.bars.size
    val each = (bw - 4 * (n - 1)) / n
    r.bars.forEachIndexed { i, b ->
      val bh = HomeBoard.tileBar(b.r)
      drawRoundRect(if (b.r > 0) pal.rainOf(b.r) else pal.hollow, Offset((bx + i * (each + 4)).px, (top + 30 - bh).px), Size(each.px, bh.px), CornerRadius(minOf(3f, each / 2).px))
    }
    if (marks.size > 1) {
      val my = top + 30 + 3 + 6
      marks.forEachIndexed { i, m ->
        val (mx, align) =
          when (i) {
            0 -> bx to Paint.Align.LEFT
            marks.lastIndex -> bx + bw to Paint.Align.RIGHT
            else -> bx + bw / 2 to Paint.Align.CENTER
          }
        textMid(m, mx, my, pal.t3, 10f, Weight.Medium, align)
      }
    }
  }

  /** The strongest line of the season (the app's `SeasonPillView`): avalanches, drought, pollen, « +n » for the others. */
  private fun DrawScope.seasonPill(s: HomeBoard.SeasonPill, w: Float) {
    val h = BoardWidget.SEASON
    val col = pal.tone(s.tone)
    val neutral = s.tone == "neutre"
    if (!neutral) drawRoundRect(col.copy(alpha = 0.2f), Offset.Zero, Size(w.px, h.px), CornerRadius(16f.px))
    drawRoundRect(if (neutral) pal.rule else col.copy(alpha = 0.65f), Offset(0.75f.px, 0.75f.px), Size((w - 1.5f).px, (h - 1.5f).px), CornerRadius(15.25f.px), style = Stroke(1.5f.px))
    val cy = h / 2
    cardGlyph(s.glyph, 21f.px, cy.px, 18f.px, col, 2.2f)
    var right = w - 12
    if (s.more > 0) {
      val t = "+${s.more}"
      val bw = maxOf(26f, measure(t, 13f, Weight.Bold) + 12)
      drawRoundRect((if (neutral) pal.t3 else col).copy(alpha = 0.25f), Offset((right - bw).px, (cy - 11).px), Size(bw.px, 22f.px), CornerRadius(11f.px))
      textMid(t, right - bw / 2, cy, col, 13f, Weight.Bold, Paint.Align.CENTER)
      right -= bw + 4
    }
    val runs = arrayListOf(Run(s.text, pal.text, 13f, Weight.Bold))
    if (s.detail.isNotEmpty()) runs += Run(" · ${s.detail}", pal.t2, 12f, Weight.Medium)
    writeRuns(runs, 40f, cy, right - 40)
  }

  // ======================================================================================================== the drawing

  /** The density of the picture being drawn and its scale, what [px] multiplies by: one picture at a time ([draw] is synchronized). */
  private var dpScale = 1f

  /** The texts of the card's columns, measured at the picture's density ([draw]). */
  private lateinit var measurer: TextMeasurer

  internal val Float.px: Float
    get() = this * dpScale

  internal fun DrawScope.at(x: Float, y: Float, block: DrawScope.() -> Unit) = translate(x.px, y.px, block)

  private fun levelColour(level: String?): Color =
    when (level) {
      "RED" -> pal.red
      "ORANGE" -> pal.orange
      "YELLOW" -> pal.yellow
      else -> pal.t3
    }

  /** The pin of the place (the family's `epingle`, a box of 24), centred on ([cx], [cy]). */
  private fun DrawScope.pin(cx: Float, cy: Float, size: Float, colour: Color, width: Float) {
    val k = size.px / 24f
    translate((cx - size / 2).px, (cy - size / 2).px) {
      scale(k, k, pivot = Offset.Zero) {
        val stroke = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(PIN, colour, style = stroke)
        drawCircle(colour, 2.4f, Offset(12f, 9.5f), style = stroke)
      }
    }
  }

  private val PIN: Path by lazy { PathParser().parsePathString("M12 21 C12 21 5 14 5 9.5 a7 7 0 0 1 14 0 C19 14 12 21 12 21 Z").toPath() }

  // ========================================================================================================== the texts

  enum class Weight { Regular, Medium, Bold }

  /** A piece of a line of words: its own colour, size and weight (a number in bold in a line of grey words). */
  private data class Run(val s: String, val colour: Color, val size: Float, val weight: Weight)

  private val mediumFace: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

  private fun paint(size: Float, weight: Weight, spacing: Float = 0f) =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      textSize = size.px
      typeface =
        when (weight) {
          Weight.Bold -> Typeface.DEFAULT_BOLD
          Weight.Medium -> mediumFace
          Weight.Regular -> Typeface.DEFAULT
        }
      letterSpacing = spacing
    }

  /** The width of [s], in the units of the drawing. */
  internal fun measure(s: String, size: Float, weight: Weight, spacing: Float = 0f): Float = paint(size, weight, spacing).measureText(s) / dpScale

  /** [s] cut to [max], an ellipsis at its end. */
  internal fun fit(s: String, max: Float, size: Float, weight: Weight): String {
    // A tenth of a dp more: the room is often the width of these very words, less a few additions and subtractions of floats.
    if (measure(s, size, weight) <= max + 0.1f) return s
    var n = s.length - 1
    while (n > 1 && measure(s.take(n).trimEnd() + "…", size, weight) > max) n--
    return s.take(n).trimEnd() + "…"
  }

  /** Writes [s] on the [baseline], [x] its start, middle or end by [align]. */
  internal fun DrawScope.text(
    s: String,
    x: Float,
    baseline: Float,
    colour: Color,
    size: Float,
    weight: Weight = Weight.Bold,
    align: Paint.Align = Paint.Align.CENTER,
    spacing: Float = 0f,
  ) {
    val p = paint(size, weight, spacing).apply {
      textAlign = align
      color = colour.toArgb()
    }
    drawIntoCanvas { it.nativeCanvas.drawText(s, x.px, baseline.px, p) }
  }

  /** Writes [s] centred on the line [cy], as a line of text is centred in its box. */
  private fun DrawScope.textMid(s: String, x: Float, cy: Float, colour: Color, size: Float, weight: Weight, align: Paint.Align, spacing: Float = 0f) {
    val fm = paint(size, weight, spacing).fontMetrics
    text(s, x, cy - (fm.ascent + fm.descent) / 2 / dpScale, colour, size, weight, align, spacing)
  }

  /** The app's `label`: [s] centred on [cx], in a line box of [lineHeight] × [size] starting at [top]. */
  private fun DrawScope.label(s: String, cx: Float, top: Float, size: Float, colour: Color, weight: Weight = Weight.Bold, lineHeight: Float = 1.17f) =
    textMid(s, cx, top + lineHeight * size / 2, colour, size, weight, Paint.Align.CENTER)

  /** Writes [runs] one after the other from [x] on the line [cy], cut with an ellipsis at [max]. */
  private fun DrawScope.writeRuns(list: List<Run>, x: Float, cy: Float, max: Float) {
    var cx = x
    for (r in list) {
      val room = x + max - cx
      if (room <= 4) return
      val w = measure(r.s, r.size, r.weight)
      if (w <= room) {
        textMid(r.s, cx, cy, r.colour, r.size, r.weight, Paint.Align.LEFT)
        cx += w
      } else {
        textMid(fit(r.s, room, r.size, r.weight), cx, cy, r.colour, r.size, r.weight, Paint.Align.LEFT)
        return
      }
    }
  }

  @Synchronized
  private fun draw(
    context: Context,
    w: Float,
    h: Float,
    scale: Float,
    palette: BoardPalette = BoardPalette.Dark,
    block: DrawScope.() -> Unit,
  ): Bitmap = drawCapped(context, w, h, scale, palette, maxPixels = 1_100_000f, block = block)

  @Synchronized
  internal fun drawCapped(
    context: Context,
    w: Float,
    h: Float,
    scale: Float,
    palette: BoardPalette = BoardPalette.Dark,
    maxPixels: Float = 1_100_000f,
    block: DrawScope.() -> Unit,
  ): Bitmap {
    pal = palette
    val rawDensity = context.resources.displayMetrics.density
    val rawPixels = (w * rawDensity) * (h * rawDensity)
    // Keep widget bitmaps crisp while staying comfortably under Android's RemoteViews IPC memory cap.
    val effDensity = if (rawPixels > maxPixels) rawDensity * kotlin.math.sqrt(maxPixels / rawPixels) else rawDensity
    dpScale = effDensity * scale
    val pw = (w * effDensity).roundToInt().coerceAtLeast(1)
    val ph = (h * effDensity).roundToInt().coerceAtLeast(1)
    val image = ImageBitmap(pw, ph)
    // The picture's density is the effective bitmap density times the scale: the card's columns draw by it.
    val at = Density(dpScale, 1f)
    val app = context.applicationContext ?: context
    measurer = TextMeasurer(createFontFamilyResolver(app), at, LayoutDirection.Ltr)
    CanvasDrawScope().draw(at, LayoutDirection.Ltr, Canvas(image), Size(pw.toFloat(), ph.toFloat())) { block() }
    return shared(image.asAndroidBitmap())
  }

  /**
   * A drawn picture moved to shared memory (Android 12 and later), its first copy freed. The home screen gets a widget's
   * pictures in shared memory: given a picture of the app's own memory, the widget kept both copies as long as its session
   * lived (on a Pixel 6 Pro, four widgets held 29 MB of pictures twice for about a minute after each read). Without shared
   * memory for it, the picture stays as it is.
   */
  internal fun shared(bitmap: Bitmap): Bitmap {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return bitmap
    val out = runCatching { bitmap.asShared() }.getOrNull() ?: return bitmap
    if (out !== bitmap) bitmap.recycle()
    return out
  }
}
