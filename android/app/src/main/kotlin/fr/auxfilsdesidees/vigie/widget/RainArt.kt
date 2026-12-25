package fr.auxfilsdesidees.vigie.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.os.Build
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.IconStyle
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.familyIcon
import fr.auxfilsdesidees.vigie.widget.BoardArt.Weight
import java.nio.ByteBuffer
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * The pages of the rain-first widget ([RainFirst]), each drawn as one picture that fills the widget: a page is a whole, so
 * the finger goes from one to the next and never rests between two. Laid out for four sizes: one cell, two cells, one row,
 * two rows (and two blocks on one page from three rows). Sizes are in dp for a row of 95 dp and for two rows of 206 dp, as on the
 * phone they were chosen on; [scale] fits them to other grids.
 */
internal object RainArt {
  private const val ROW = 95f
  private const val ROWS = 206f

  /** Under this height a row has no room for its third line nor for the words under the bars. */
  private const val LOW = 76f

  /** The room kept on the right for the dots of the pages. */
  private const val DOTS = 24f

  /** The rate (mm/h) that colours the rain of a day whose hours are not known: a plain rain. */
  private const val PLAIN = 1.0

  private fun scale(h: Float, of: Float, least: Float, most: Float): Float = (h / of).coerceIn(least, most)

  /** The picture of [pages]`[index]` on a widget of [w] × [h] dp. */
  fun page(context: Context, v: BoardWidget.View, pages: List<RainFirst.Page>, index: Int, w: Float, h: Float, colors: WidgetColors): Bitmap {
    val bitmap =
      BoardArt.drawCapped(context, w, h, 1f, colors.boardPalette(), maxPixels = context.resources.displayMetrics.let { budget(it.widthPixels * it.heightPixels.toFloat(), pages.size, packed = canSnap()) }) {
        val right = if (pages.size > 1) DOTS else 14f
        Pen(this, context, v, colors, right).page(pages[index], w, h)
        dots(pages.size, index, w, h, colors)
      }
    return BoardArt.shared(if (shaded(colors)) shadowed(bitmap, context) else bitmap)
  }

  /** A light text on a dark widget one sees the wallpaper through: over a busy one it needs its shadow to be read. */
  internal fun shaded(colors: WidgetColors): Boolean = colors.useShadow || (!colors.isLight && colors.surfaceTop.alpha < VEILED)

  private const val VEILED = 0.65f

  /** The page of the shortcuts as a picture, for a document of our own ([PagesDocument]); [tiles] says where each is. */
  fun shortcuts(context: Context, shortcuts: List<WidgetShortcut>, count: Int, index: Int, w: Float, h: Float, colors: WidgetColors): Bitmap {
    val tall = minOf(h - 20, 92f)
    val named = tall >= 58
    val top = (h - tall) / 2
    val bitmap =
      BoardArt.drawCapped(context, w, h, 1f, colors.boardPalette(), maxPixels = context.resources.displayMetrics.let { budget(it.widthPixels * it.heightPixels.toFloat(), count, packed = canSnap()) }) {
        with(BoardArt) {
          shortcuts.zip(tiles(shortcuts.size, w)) { shortcut, (left, right) ->
            drawRoundRect(colors.chipBg, Offset(left.px, top.px), Size((right - left).px, tall.px), CornerRadius(16f.px))
            val middle = (left + right) / 2
            val block = if (named) 24f + 4f + 14f else 24f
            val icon = h / 2 - block / 2
            ContextCompat.getDrawable(context, shortcutIconRes(shortcut))?.mutate()?.let { d ->
              d.setTint(colors.accent.toArgb())
              d.setBounds((middle - 12).px.roundToInt(), icon.px.roundToInt(), (middle + 12).px.roundToInt(), (icon + 24).px.roundToInt())
              drawIntoCanvas { d.draw(it.nativeCanvas) }
            }
            if (named) {
              val label = shortcutLabel(context, shortcut)
              var size = 11.5f
              while (size > 9f && measure(label, size, Weight.Medium) > right - left - 6) size -= 0.5f
              text(fit(label, right - left - 4, size, Weight.Medium), middle, icon + 24 + 4 + 11, colors.text, size, Weight.Medium, Paint.Align.CENTER)
            }
          }
        }
        dots(count, index, w, h, colors)
      }
    return BoardArt.shared(if (shaded(colors)) shadowed(bitmap, context) else bitmap)
  }

  /** From where to where (dp) [n] shortcuts go side by side on a widget [w] wide. */
  fun tiles(n: Int, w: Float): List<Pair<Float, Float>> {
    val each = (w - 12 - 22 - (n - 1) * 6) / n
    return List(n) { i -> (12 + i * (each + 6)).let { it to it + each } }
  }

  /** Where the [tiles] of a page painted at [pw] × [ph] are seen on a widget of [w] × [h], which holds the picture whole in its middle. */
  fun tilesOn(n: Int, pw: Float, ph: Float, w: Float, h: Float): List<Pair<Float, Float>> {
    val k = minOf(w / pw, h / ph)
    val left = (w - pw * k) / 2
    return tiles(n, pw).map { (a, b) -> left + a * k to left + b * k }
  }

  /**
   * The pixels one page may take on a [screen] of so many: the system refuses a widget whose pictures weigh more than one and a
   * half screens. Counted: the pages for two shapes of the widget (upright and lying: the two upright ones share theirs,
   * [WidgetPictures.size]) and the ground behind each of the three, with a twentieth to spare.
   */
  internal fun budget(screen: Float, pages: Int, packed: Boolean = false): Float =
    ((1.5f * screen * 0.95f - 3 * GROUND * GROUND) / 2.1f).let { if (packed) minOf(it, PACKED) else it } / pages.coerceAtLeast(3)

  /**
   * The pixels of all the pages of one shape where the widget snaps (Android 17): its pictures are packed in the message itself,
   * for its three shapes at once, and a message holds one megabyte.
   */
  private const val PACKED = 2_200_000f

  /** The longest side (px) of the ground behind the pages where the system counts the pictures. */
  const val GROUND = 256f

  /** A soft shadow under all that is written: a see-through widget lies on any wallpaper. */
  private fun shadowed(bitmap: Bitmap, context: Context): Bitmap {
    // Android 7 has no hardware pictures, nor the constant that names them.
    val hardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE
    val source = if (hardware) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
    val at = IntArray(2)
    val blur = Paint().apply { maskFilter = BlurMaskFilter(2.5f * context.resources.displayMetrics.density, BlurMaskFilter.Blur.NORMAL) }
    val shade = source.extractAlpha(blur, at)
    // In sixteen steps: as soft to the eye, and far lighter once packed for a widget sent whole ([PACKED]).
    val steps = ByteBuffer.allocate(shade.byteCount)
    shade.copyPixelsToBuffer(steps)
    val bytes = steps.array()
    for (i in bytes.indices) bytes[i] = (bytes[i].toInt() and 0xF0).toByte()
    steps.rewind()
    shade.copyPixelsFromBuffer(steps)
    val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    canvas.drawBitmap(shade, at[0].toFloat(), at[1].toFloat(), Paint().apply { color = 0xB0000000.toInt() })
    canvas.drawBitmap(source, 0f, 0f, null)
    shade.recycle()
    return out
  }

  /** The width (dp) of [dotsOnly]. */
  const val DOTS_WIDTH = 14f

  /** The dots alone, for the page of the shortcuts, which is no picture. */
  fun dotsOnly(context: Context, count: Int, index: Int, h: Float, colors: WidgetColors): Bitmap =
    BoardArt.drawCapped(context, DOTS_WIDTH, h, 1f, colors.boardPalette()) { dots(count, index, DOTS_WIDTH, h, colors) }

  /** Where one is among the pages: a dot each, the page shown longer and brighter. */
  private fun DrawScope.dots(count: Int, index: Int, w: Float, h: Float, colors: WidgetColors) =
    with(BoardArt) {
      if (count < 2) return@with
      val gap = minOf(9f, (h - 16) / count)
      val top = h / 2 - (count - 1) * gap / 2
      for (i in 0 until count) {
        val tall = if (i == index) 8f else 4f
        drawRoundRect(if (i == index) colors.text else if (shaded(colors)) colors.text.copy(alpha = 0.6f) else colors.dotInactive, Offset((w - 9).px, (top + i * gap - tall / 2).px), Size(4f.px, tall.px), CornerRadius(2f.px))
      }
    }

  /** The height of a bar in a room of [h]: a logarithm, for a drizzle to stay visible beside a downpour. */
  fun barHeight(mmH: Double, h: Float): Float = if (mmH <= 0) minOf(4f, h) else (ln(mmH / 0.05) / ln(12 / 0.05) * h).toFloat().coerceIn(minOf(4f, h), h)

  /** What a page needs at hand to be drawn. [right]: the room kept for the dots. */
  private class Pen(val on: DrawScope, val context: Context, val v: BoardWidget.View, val colors: WidgetColors, val right: Float) {
    private val warning = RainFirst.warning(v)

    // Where the wallpaper shows through only white over a shadow reads on every one: the greys give way to it.
    private val second = if (shaded(colors)) colors.text else colors.textSecondary
    private val muted = if (shaded(colors)) colors.text.copy(alpha = 0.8f) else colors.textMuted
    private val hollow = if (shaded(colors)) colors.text.copy(alpha = 0.6f) else colors.hollow

    fun page(page: RainFirst.Page, w: Float, h: Float) {
      val width = RainFirst.width(w)
      if (page != RainFirst.Page.Shortcuts) foot(width, w, h)
      when (page) {
        is RainFirst.Page.Rain ->
          if (RainFirst.stacked(v, h)) {
            val under = if (h >= 2 * ROWS - 20) h / 2 else minOf(ROW * 1.15f, h * 0.36f)
            rain(page.headline, width, w, h - under)
            moved(0f, h - under) { copy(this).run { rule(w); hours(width, w, under) } }
          } else rain(page.headline, width, w, h)
        is RainFirst.Page.Notice -> notice(page.headline, width, w, h)
        RainFirst.Page.Now -> now(w, h)
        RainFirst.Page.Hours -> hours(width, w, h)
        RainFirst.Page.Days -> days(width, w, h)
        RainFirst.Page.Shortcuts -> Unit
      }
    }

    /** When the data was read, at the foot of every page ([BoardWidget.readAt]): the hour alone where the day does not hold. */
    private fun foot(width: RainFirst.Width, w: Float, h: Float) {
      val one = width == RainFirst.Width.One
      val room = if (one) w - 26 else w * 0.5f // within the round corners
      val said = BoardWidget.readAt(v, narrow = one) ?: return
      val held = if (measure(said, 7f, Weight.Medium) <= room) said else HomeBoard.hm(v.point.serverUtc, v.offsetS)
      line(held, if (one) (w - 8) / 2 else w - 22, h - 2.5f, room, READ_SIZE, 7f, second, align = if (one) Paint.Align.CENTER else Paint.Align.RIGHT)
    }

    /** How far up a block whose last line ends at [bottom] goes to leave the [foot] its room; the lowest widgets keep their first line whole. */
    private fun up(bottom: Float, h: Float) = (bottom + FOOT - h).coerceIn(0f, 5f)

    private fun copy(scope: DrawScope) = Pen(scope, context, v, colors, right)

    private fun moved(x: Float, y: Float, block: DrawScope.() -> Unit) = with(BoardArt) { on.at(x, y, block) }

    // ------------------------------------------------------------------------------------------------------ the tools

    private fun measure(s: String, size: Float, weight: Weight, spacing: Float = 0f) = BoardArt.measure(s, size, weight, spacing)

    private fun fit(s: String, room: Float, size: Float, weight: Weight) = BoardArt.fit(s, room, size, weight)

    private fun write(s: String, x: Float, y: Float, size: Float, colour: Color, weight: Weight = Weight.Medium, align: Paint.Align = Paint.Align.LEFT, spacing: Float = 0f) =
      with(BoardArt) { on.text(s, x, y, colour, size, weight, align, spacing) }

    /** The size [s] is written at to hold in [room]: [size] at most, [least] at least. */
    private fun sizeFor(s: String, room: Float, size: Float, least: Float, weight: Weight, spacing: Float = 0f): Float {
      val wide = measure(s, size, weight, spacing)
      if (wide <= room) return size
      // The letters do not shrink exactly as their size does: the last steps are measured.
      var at = (size * room / wide).coerceAtLeast(least)
      while (at > least && measure(s, at, weight, spacing) > room) at = (at - 0.2f).coerceAtLeast(least)
      return at
    }

    /** Writes [s] on one line in [room], smaller down to [least] rather than cut. */
    private fun line(s: String, x: Float, y: Float, room: Float, size: Float, least: Float, colour: Color, weight: Weight = Weight.Medium, align: Paint.Align = Paint.Align.LEFT): Float {
      if (s.isBlank()) return 0f
      val at = sizeFor(s, room, size, least, weight)
      val shown = fit(s, room, at, weight)
      write(shown, x, y, at, colour, weight, align)
      return measure(shown, at, weight)
    }

    /** Writes [s] in [room] on two lines at most, and gives how many it took. */
    private fun lines(s: String, x: Float, y: Float, room: Float, size: Float, least: Float, step: Float, colour: Color): Int {
      if (s.isBlank()) return 0
      if (measure(s, least, Weight.Medium) <= room) return 1.also { line(s, x, y, room, size, least, colour) }
      val words = s.split(' ', '-')
      // The first line takes the words that hold, their own space or hyphen with them.
      var cut = 0
      for (w in words) {
        val end = cut + w.length
        if (measure(s.take(end), least, Weight.Medium) > room) break
        cut = minOf(end + 1, s.length)
      }
      if (cut == 0) return 1.also { line(s, x, y, room, size, least, colour) }
      line(s.take(cut).trim(), x, y, room, size, least, colour)
      line(s.drop(cut), x, y + step, room, size, least, colour)
      return 2
    }

    /** The name of the place; « Ici à 14 h 05 · Biarritz » that does not hold in [room] at [least] gives the town alone, not a cut hour. */
    private fun place(room: Float, least: Float) = v.town?.takeIf { measure(v.name, least, Weight.Medium) > room } ?: v.name

    /** The words over the hour, or their short form when they do not hold in [room] at [least]. */
    private fun lead(l: RainFirst.Headline, room: Float, least: Float) = if (measure(l.lead, least, Weight.Medium) <= room) l.lead else l.short

    /** The hour in large: tight letters, as large as [room] lets it. */
    private fun big(s: String, x: Float, y: Float, room: Float, size: Float, colour: Color, align: Paint.Align = Paint.Align.LEFT): Float {
      val at = sizeFor(s, room, size, 11f, Weight.Bold, TIGHT)
      write(s, x, y, at, colour, Weight.Bold, align, TIGHT)
      return measure(s, at, Weight.Bold, TIGHT)
    }

    private fun drawable(id: Int, x: Float, y: Float, side: Float, colour: Color) =
      with(BoardArt) {
        val d = ContextCompat.getDrawable(context, id)?.mutate() ?: return@with
        with(on) {
          drawIntoCanvas {
            d.setTint(colour.toArgb())
            d.setBounds(x.px.roundToInt(), y.px.roundToInt(), (x + side).px.roundToInt(), (y + side).px.roundToInt())
            d.draw(it.nativeCanvas)
          }
        }
      }

    private fun triangle(x: Float, y: Float, side: Float) = warning?.let { drawable(R.drawable.ic_warning, x, y, side, level(it)) }

    private fun level(w: RainFirst.Warning) = colors.tone(if (w.level == "RED") "red" else if (w.level == "ORANGE") "orange" else "yellow")

    private fun icon(kind: String?, x: Float, y: Float, side: Float) = with(BoardArt) { with(on) { familyIcon(kind, (x + side / 2).px, (y + side / 2).px, side.px, colors.boardPalette(), IconStyle.Meridien) } }

    private fun box(colour: Color, x: Float, y: Float, w: Float, h: Float, r: Float) =
      with(BoardArt) { with(on) { drawRoundRect(colour, Offset(x.px, y.px), Size(w.px, h.px), CornerRadius(r.px)) } }

    fun rule(w: Float) = box(colors.divider, 14f, 0f, w - 14 - right, 1f, 0f)

    /** The bars of the rain, from [x] over [w], standing on [y] + [h]; their hours under them when [size] is given. */
    private fun bars(l: RainFirst.Headline, x: Float, y: Float, w: Float, h: Float, size: Float?, ends: Boolean = false) {
      val n = l.bars.size
      if (n == 0) return
      val gap = minOf(if (w > 200) 5f else if (w > 100) 3.5f else 2.5f, w / n * 0.32f)
      val bw = (w - gap * (n - 1)) / n
      l.bars.forEachIndexed { i, r ->
        val left = x + i * (bw + gap)
        // The rain at its place in the bar, the dry minutes around it as the dry bars.
        for (p in if (r > 0) RainFirst.pieces(l.parts.getOrNull(i).orEmpty(), bw) else listOf(RainFirst.Piece(0f, bw, false))) {
          val tall = barHeight(if (p.wet) r else 0.0, h)
          box(if (p.wet) colors.rainOf(r) else hollow, left + p.from, y + h - tall, p.to - p.from, tall, minOf(3.5f, (p.to - p.from) / 2, tall / 2))
        }
      }
      if (size == null) return
      var free = x
      val last = l.marks.lastOrNull { it.at >= 1f }?.let { x + w - measure(it.text, size, Weight.Medium) } ?: (x + w)
      for (m in l.marks) {
        val wide = measure(m.text, size, Weight.Medium)
        val left = (if (m.at <= 0f) x else if (m.at >= 1f) x + w - wide else x + w * m.at - wide / 2)
        // A word between the two ends goes when it would touch one of them.
        if (m.at > 0f && m.at < 1f && (ends || left < free + 6 || left + wide > last - 6)) continue
        write(m.text, left, y + h + size + 4, size, second)
        free = left + wide
      }
    }

    /** The third line of the rain page and its colour: the warning when it says more than the rain does, never in place of a line the hour needs. */
    private fun tail(l: RainFirst.Headline): Pair<String, Color> {
      val w = warning
      return if (w != null && !l.needsTail && (w.high || !l.wet)) w.words to level(w) else l.tail to second
    }

    // ------------------------------------------------------------------------------------------------------- the rain

    private fun rain(l: RainFirst.Headline, width: RainFirst.Width, w: Float, h: Float) {
      val tall = h >= RainFirst.TALL_FROM
      when {
        width == RainFirst.Width.One -> if (tall) rainTallNarrow(l, w, h) else rainCell(l, w, h)
        width == RainFirst.Width.Two && tall -> rainTallNarrow(l, w, h)
        width == RainFirst.Width.Two && h >= LOW -> rainTwoCells(l, w, h)
        width == RainFirst.Width.Two -> rainTwoLow(l, w, h)
        tall -> rainTall(l, w, h)
        else -> rainRow(l, w, h)
      }
    }

    /** One cell: the hour and its bars, nothing else but the triangle. */
    private fun rainCell(l: RainFirst.Headline, w: Float, h: Float) {
      val low = h < LOW
      val bare = l.bars.isEmpty()
      val k = scale(h, if (low) 62f else ROW, 0.8f, 1.5f)
      val top = ((h - (if (low) 62f else if (bare) 78f else ROW) * k) / 2).let { it - up(it + (if (low) 48 else if (bare) 65 else 83) * k, h) }
      val room = w - 7 - (if (right > 20f) 13f else 7f)
      val cx = 7 + room / 2
      // The smallest cells have no room for the triangle beside the words: an orange warning has its page anyway.
      val sign = if (warning != null && measure(l.short, 8.5f, Weight.Medium) + 14 * k <= room) 14 * k else 0f
      val said = lead(l, room - sign, 10.5f)
      val size = sizeFor(said, room - sign, 12f * k, 8.5f, Weight.Medium)
      val lead = fit(said, room - sign, size, Weight.Medium)
      val wide = measure(lead, size, Weight.Medium)
      val x = cx - (wide + sign) / 2
      write(lead, x, top + 24 * k, size, second)
      if (sign > 0) triangle(x + wide + 3 * k, top + 14.5f * k, 11 * k)
      big(l.big, cx, top + 48 * k, room, 22 * k, colors.text, Paint.Align.CENTER)
      if (low) return
      // Without bars, how old the reading is.
      if (bare) line(RainFirst.ago(v) ?: l.tail, cx, top + 65 * k, room, 11 * k, 8f, second, align = Paint.Align.CENTER)
      else bars(l, 7 + room * 0.03f, top + 56 * k, room * 0.94f, 27 * k, null)
    }

    /** Two cells in one row. */
    private fun rainTwoCells(l: RainFirst.Headline, w: Float, h: Float) {
      val k = scale(h, ROW, 0.8f, 1.45f)
      val top = ((h - ROW * k) / 2).let { it - up(it + 84 * k, h) }
      val room = w - 12 - right
      val end = 12 + room
      val temp = v.tempC?.let { Units.deg(it) }
      val used = temp?.let { measure(it, 15 * k, Weight.Bold).also { _ -> write(temp, end, top + 25 * k, 15 * k, colors.temperature(v.tempC), Weight.Bold, Paint.Align.RIGHT) } + 8 } ?: 0f
      line(l.lead, 12f, top + 24 * k, room - used, 12.5f * k, 10f, second)
      val sign = if (warning != null) 24f * k else 0f
      val wide = big(l.big, 12f, top + 51 * k, room - sign, 27 * k, colors.text)
      if (sign > 0) triangle(12 + wide + 7 * k, top + 34 * k, 16 * k)
      if (l.bars.isEmpty()) tail(l).let { (s, c) -> line(s, 12f, top + 74 * k, room, 12 * k, 9.5f, c) } else bars(l, 12f, top + 59 * k, room, 25 * k, null)
    }

    /** Two cells on a grid of low rows: the hour, and its bars on the same line. */
    private fun rainTwoLow(l: RainFirst.Headline, w: Float, h: Float) {
      val k = scale(h, 62f, 0.8f, 1.25f)
      val top = ((h - 62 * k) / 2).let { it - up(it + 50 * k, h) }
      val room = w - 12 - right
      val lead = line(lead(l, room - 18 * k, 10f), 12f, top + 25 * k, room - 18 * k, 12 * k, 9.5f, second)
      if (warning != null) triangle(12 + lead + 5, top + 14.5f * k, 13 * k)
      val wide = big(l.big, 11f, top + 50 * k, room * (if (l.bars.isEmpty()) 1f else 0.62f), 25 * k, colors.text)
      if (l.bars.isNotEmpty()) (12 + wide + 9).let { bars(l, it, top + 30 * k, 12 + room - it, 20 * k, null) }
    }

    /** One row: the words on the left, the bars on the right. */
    private fun rainRow(l: RainFirst.Headline, w: Float, h: Float) {
      val low = h < LOW
      val k = if (low) scale(h, 66f, 0.72f, 1.1f) else scale(h, ROW, 0.82f, 1.45f)
      val top = ((h - (if (low) 74f else ROW) * k) / 2 - (if (low) 3 * k else 0f)).let { it - up(it + (if (low) 65 else 83) * k, h) }
      val room = w - 16 - right - 2
      val words = room * if (l.bars.isEmpty()) 0.68f else 0.46f
      val (tail, tone) = tail(l)
      val lead = line(l.lead, 16f, top + 29 * k, words - 18 * k, 12.5f * k, 10f, second)
      if (warning != null) triangle(16 + lead + 6 * k, top + 17.5f * k, 14 * k)
      val wide = big(l.big, 15f, top + 65 * k, words, 35 * k, colors.text)
      val third = if (low) 0f else line(tail, 16f, top + 83 * k, words, 12 * k, 10f, tone, if (tone == second) Weight.Medium else Weight.Bold)
      if (l.bars.isEmpty()) return weather(w - right - 2, h)
      val from = 16 + maxOf(wide, third, lead + 20 * k, room * 0.34f) + 16
      bars(l, from, top + 15 * k, 16 + room - from, 50 * k, if (low) null else 10.5f * k.coerceAtMost(1.2f))
    }

    /** The weather now, on the right of a row that has no bars. */
    private fun weather(end: Float, h: Float) {
      val size = scale(h, ROW, 0.7f, 1.3f) * 24
      val temp = v.tempC?.let { Units.deg(it) }.orEmpty()
      write(temp, end, h / 2 + size * 0.36f, size, colors.temperature(v.tempC), Weight.Bold, Paint.Align.RIGHT)
      icon(v.kind, end - measure(temp, size, Weight.Bold) - 6 - size * 1.6f, h / 2 - size * 0.8f, size * 1.6f)
    }

    /** Two rows: the weather and the place, the hour in large, the bars over the whole width. */
    private fun rainTall(l: RainFirst.Headline, w: Float, h: Float) {
      val k = scale(h, ROWS, 0.76f, 1.3f)
      val end = w - right
      icon(v.kind, 12f, 9 * k, 34 * k)
      var x = 12 + 34 * k + 5
      v.tempC?.let {
        val s = Units.deg(it)
        write(s, x, 34 * k, 22 * k, colors.temperature(it), Weight.Bold)
        x += measure(s, 22 * k, Weight.Bold) + 9
      }
      var free = end
      warning?.let { a ->
        val wide = line(a.words, end, 32 * k, (end - x) * 0.62f, 13.5f * k, 10f, level(a), Weight.Bold, Paint.Align.RIGHT)
        free = end - wide - 22 * k
        triangle(free, 19.5f * k, 16 * k)
        free -= 8
      }
      line(place(free - x, 11f), x, 32 * k, free - x, 13.5f * k, 11f, second)

      write(l.lead, 16f, 66 * k, 14 * k, second)
      val notes = l.notes.ifEmpty { listOf(l.tail) }.filter { it.isNotBlank() }
      val side = notes.maxOfOrNull { measure(it, 13.5f * k, Weight.Medium) }?.coerceAtMost((end - 16) * 0.5f) ?: 0f
      big(l.big, 14f, 113 * k, end - 14 - side - 14, 50 * k, colors.text)
      notes.takeLast(2).reversed().forEachIndexed { i, s -> line(s, end, (107 - i * 20) * k, (end - 16) * 0.5f, 13.5f * k, 10.5f, second, align = Paint.Align.RIGHT) }
      if (l.bars.isEmpty()) moved(0f, 122 * k) { copy(this).hours(RainFirst.Width.Wide, w, h - 122 * k - 7) }
      else bars(l, 16f, 123 * k, end - 18, h - 123 * k - 32 * k, 12 * k.coerceAtMost(1.15f))
    }

    /** One or two cells wide, two rows tall or more. */
    private fun rainTallNarrow(l: RainFirst.Headline, w: Float, h: Float) {
      val one = w < RainFirst.TWO_CELLS_FROM
      val k = scale(h, ROWS, 0.76f, 1.25f)
      val left = if (one) 7f else 14f
      val room = w - left - (if (one) 13f else right)
      val side = (if (one) 26f else 34f) * k
      icon(v.kind, left - 2, 9 * k, side)
      v.tempC?.let { write(Units.deg(it), left + side + 2, 9 * k + side * 0.72f, (if (one) 17 else 22) * k, colors.temperature(it), Weight.Bold) }
      if (warning != null && !one) triangle(left + room - 18 * k, 17 * k, 18 * k)
      val said = room - (if (warning != null && one) 14 * k else 0f)
      val lead = line(lead(l, said, 10.5f), left, 66 * k, said, 14 * k, 9f, second)
      if (warning != null && one) triangle(left + lead + 3, 56 * k, 11 * k)
      big(l.big, left - 1, (if (one) 90 else 104) * k, room, (if (one) 26 else 42) * k, colors.text)
      val (tail, tone) = tail(l).let { (s, c) -> (if (one && s == warning?.words) warning.hazard else s) to c }
      val under = (if (one) 108 else 124) * k
      val taken = lines(tail, left, under, room, 12.5f * k, 10.5f, 14 * k, tone)
      val y = under + (if (one) 10 else 12) * k + 14 * k * (taken - 1).coerceAtLeast(0)
      if (l.bars.isEmpty()) moved(0f, y) { copy(this).hours(RainFirst.width(w), w, h - y - 9) }
      else (if (one) 9.5f else 11f).let { bars(l, left, y, room, h - y - maxOf(28 * k, it + 6 + FOOT), it, ends = true) }
    }

    // ---------------------------------------------------------------------------------------- a warning, a route, gusts

    private fun notice(l: RainFirst.Headline, width: RainFirst.Width, w: Float, h: Float) {
      val tone = colors.tone(l.tone)
      val id = WidgetFlash.sign(l.tone)
      if (width == RainFirst.Width.One) {
        val k = scale(h, ROW, 0.62f, 1.5f)
        val top = ((h - ROW * k) / 2).let { it - up(it + 77 * k, h) }
        val cx = (w - 6) / 2
        drawable(id, cx - 13 * k, top + 12 * k, 26 * k, tone)
        big(l.big, cx, top + 60 * k, w - 22, 19 * k, colors.text, Paint.Align.CENTER)
        line(l.tail.ifEmpty { l.lead }, cx, top + 77 * k, w - 22, 11.5f * k, 9f, second, align = Paint.Align.CENTER)
        return
      }
      val k = scale(h, ROW, 0.7f, 1.7f)
      val top = ((h - ROW * k) / 2).let { it - up(it + 82 * k, h) }
      val side = 40 * k
      val room = w - 16 - right - side - 12
      line(l.lead, 16f, top + 29 * k, room, 12.5f * k, 10f, tone, Weight.Bold)
      big(l.big, 15f, top + 63 * k, room, 32 * k, colors.text)
      line(l.tail, 16f, top + 82 * k, room, 12 * k, 10f, second)
      drawable(id, w - right - side, (h - side) / 2, side, tone)
    }

    // -------------------------------------------------------------------------------------------- now, hours and days

    private fun now(w: Float, h: Float) {
      val k = scale(h, ROW, 0.6f, 1.6f)
      val top = ((h - ROW * k) / 2).let { it - up(it + 85 * k, h) }
      val cx = (w - 6) / 2
      icon(v.kind, cx - 21 * k, top + 6 * k, 42 * k)
      v.tempC?.let { write(Units.deg(it), cx + 2, top + 69 * k, 24 * k, colors.temperature(it), Weight.Bold, Paint.Align.CENTER) }
      line(place(w - 22, 9f), cx, top + 85 * k, w - 22, 11.5f * k, 9f, second, align = Paint.Align.CENTER)
    }

    private fun mm(v: Double?): String? = v?.takeIf { it >= 0.1 }?.let { HomeBoard.fmt(it, if (it < 10) 1 else 0) }

    fun hours(width: RainFirst.Width, w: Float, h: Float) {
      val cols = RainFirst.hours(v)
      // A copy older than its hours, or an answer without any.
      if (cols.isEmpty()) return
      if (h >= RainFirst.TALL_FROM && width != RainFirst.Width.One) return hoursTall(cols, w, h)
      val room = w - 10 - right
      // One cell has room for two hours: the next one, and three hours later (its weather now is a page of its own).
      val list = if (width == RainFirst.Width.One) cols.filter { (it.ts ?: 0L) > v.now }.let { listOfNotNull(it.getOrNull(0), it.getOrNull(3)) } else cols.take(floor(room / (if (width == RainFirst.Width.Wide) 52 else 44)).toInt().coerceIn(1, 7))
      if (list.isEmpty()) return
      if (width == RainFirst.Width.One) return columns(2, 6f, w - 20, h) { i, _ -> hourCell(list.getOrElse(i) { list.last() }) }
      columns(list.size, 10f, room, h) { i, _ -> hourCell(list[i]) }
    }

    private fun hourCell(c: BoardWidget.FriseColumn) = Cell(HomeBoard.hourOnly(c.ts ?: v.now, v.offsetS), c.kind, Units.deg(c.high), null, colors.temperature(c.high), mm(c.mm), colors.rainInk(c.rate))

    private class Cell(val head: String, val kind: String?, val high: String, val low: String?, val tone: Color, val rain: String?, val ink: Color)

    /** One row of columns: the hour or the day, its icon, its temperature, its rain. */
    private fun columns(n: Int, x: Float, room: Float, h: Float, cell: (Int, Float) -> Cell) {
      val low = h < LOW
      val of = if (low) 72f else ROW
      val k = scale(h, of, 0.66f, 1.45f)
      val top = ((h - of * k) / 2 + (if (low) -1f else 0f)).let { it - up(it + (if (low) 68 else 84) * k, h) }
      val cw = room / n
      val side = minOf(29 * k, cw - 6)
      for (i in 0 until n) {
        val c = cell(i, k)
        val cx = x + cw * (i + 0.5f)
        line(c.head, cx, top + 20 * k, cw - 3, 12 * k, 9f, second, align = Paint.Align.CENTER)
        icon(c.kind, cx - side / 2, top + 23 * k + (29 * k - side) / 2, side)
        val size = sizeFor(c.high + (c.low?.let { " $it" }.orEmpty()), cw - 7, 16.5f * k, 10f, Weight.Bold)
        if (c.low == null) write(c.high, cx + 1, top + 68 * k, size, c.tone, Weight.Bold, Paint.Align.CENTER)
        else {
          val a = measure(c.high, size, Weight.Bold)
          val b = measure(c.low, size * 0.94f, Weight.Regular)
          val from = cx - (a + 4 + b) / 2
          write(c.high, from, top + 68 * k, size, c.tone, Weight.Bold)
          write(c.low, from + a + 4, top + 68 * k, size * 0.94f, muted, Weight.Regular)
        }
        if (!low) line(c.rain ?: "–", cx, top + 84 * k, cw - 3, 11.5f * k, 9f, if (c.rain != null) c.ink else muted, if (c.rain != null) Weight.Bold else Weight.Regular, Paint.Align.CENTER)
      }
    }

    /** The hours over two rows: their icons, the curve of the temperature, the bars of their rain. */
    private fun hoursTall(cols: List<BoardWidget.FriseColumn>, w: Float, h: Float) {
      val k = scale(h, ROWS, 0.76f, 1.3f)
      val end = w - right
      val list = cols.take(floor((end - 12) / (if (w < RainFirst.WIDE_FROM) 35 else 40)).toInt().coerceIn(3, 12))
      val cw = (end - 12) / list.size
      val x = { i: Int -> 12 + cw * (i + 0.5f) }
      line(context.getString(R.string.widget_page_hours), 16f, 26 * k, end - 16, 14 * k, 11f, colors.text, Weight.Bold)
      val low = list.minOf { it.high }
      val span = maxOf(4.0, list.maxOf { it.high } - low)
      val top = 74 * k
      val drop = (h - 206 * k) * 0.4f + 30 * k
      val y = { t: Double -> top + ((1 - (t - low) / span) * drop).toFloat() }
      val base = h - 34 * k
      val most = minOf(base - top - drop - 34 * k, 60 * k)
      with(BoardArt) {
        with(on) {
          val path = Path()
          list.forEachIndexed { i, c -> if (i == 0) path.moveTo(x(i).px, y(c.high).px) else path.lineTo(x(i).px, y(c.high).px) }
          val tint = list.mapIndexed { i, c -> (i.toFloat() / (list.size - 1)) to colors.temperature(c.high) }.toTypedArray()
          drawPath(path, Brush.horizontalGradient(*tint, startX = x(0).px, endX = x(list.lastIndex).px), style = Stroke(3f.px, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
      }
      list.forEachIndexed { i, c ->
        icon(c.kind, x(i) - 14 * k, 35 * k, 28 * k)
        write(Units.deg(c.high), x(i) + 1.5f, y(c.high) + 19 * k, 14.5f * k, colors.text, Weight.Bold, Paint.Align.CENTER)
        val rain = mm(c.mm)
        val tall = if (rain == null) 3f else barHeight(c.rate, most).coerceAtLeast(6f)
        box(if (rain == null) hollow else colors.rainOf(c.rate), x(i) - cw / 2 + 2.5f, base - tall, cw - 5, tall, minOf(4f, tall / 2))
        rain?.let { line(it, x(i), base - tall - 4, cw, 11.5f * k, 9f, colors.rainInk(c.rate), Weight.Bold, Paint.Align.CENTER) }
        line(HomeBoard.hourOnly(c.ts ?: v.now, v.offsetS), x(i), h - 16 * k, cw - 2, 11.5f * k, 8.5f, second, align = Paint.Align.CENTER)
      }
    }

    private fun dayName(d: HomeBoard.DayColumn) = if (d.today) d.nameShort else "${d.nameShort} ${d.date.takeLast(2).trimStart('0')}".trim()

    fun days(width: RainFirst.Width, w: Float, h: Float) {
      val all = RainFirst.days(v)
      if (h >= RainFirst.TALL_FROM && width != RainFirst.Width.One) return daysTall(all, w, h)
      val room = w - 10 - right
      // One cell: today and tomorrow, their highest only.
      if (width == RainFirst.Width.One) return columns(minOf(2, all.size), 6f, w - 20, h) { i, _ -> all[i].let { d -> Cell(d.nameShort, d.kind, Units.deg(d.tmax), null, colors.temperature(d.tmax), RainFirst.dayMm(d.rainMm), colors.rainInk(d.rainPeak ?: PLAIN)) } }
      val list = all.take(floor(room / (if (width == RainFirst.Width.Wide) 56 else 47)).toInt().coerceIn(1, 7))
      val unit = if (width == RainFirst.Width.Wide) "\u00A0mm" else ""
      columns(list.size, 10f, room, h) { i, _ -> list[i].let { d -> Cell(dayName(d), d.kind, Units.deg(d.tmax), Units.deg(d.tmin), colors.text, RainFirst.dayMm(d.rainMm)?.plus(unit), colors.rainInk(d.rainPeak ?: PLAIN)) } }
    }

    /** The days over two rows or more: a line each, from its lowest to its highest on one scale. */
    private fun daysTall(all: List<HomeBoard.DayColumn>, w: Float, h: Float) {
      val end = w - right
      val wide = w >= RainFirst.WIDE_FROM
      val head = 34f
      val n = floor((h - head - 8) / 31).toInt().coerceIn(2, all.size)
      val row = minOf((h - head - 8) / n, 54f)
      val list = all.take(n)
      line(context.getString(R.string.widget_page_days), 16f, 26f, end - 16, 14f, 11f, colors.text, Weight.Bold)
      val low = list.minOf { it.tmin }
      val span = maxOf(1.0, list.maxOf { it.tmax } - low)
      val rainW = if (wide) 52f else 0f
      list.forEachIndexed { i, d ->
        val y = head + row * i
        val base = y + row / 2 + 5
        write(fit(dayName(d), 58f, 14f, Weight.Medium), 16f, base, 14f, colors.text)
        icon(d.kind, if (wide) 80f else 70f, y + row / 2 - 14, 28f)
        val hi = Units.deg(d.tmax)
        val lo = Units.deg(d.tmin)
        val hiX = end - rainW
        write(hi, hiX, base, 14.5f, colors.text, Weight.Bold, Paint.Align.RIGHT)
        if (wide) {
          write(lo, 146f, base, 14f, muted, Weight.Regular, Paint.Align.RIGHT)
          val from = 156f
          val room = hiX - 36 - from
          box(hollow, from, y + row / 2 - 3, room, 6f, 3f)
          val a = from + ((d.tmin - low) / span * room).toFloat()
          val b = maxOf(a + 6, from + ((d.tmax - low) / span * room).toFloat())
          with(BoardArt) {
            with(on) {
              val tint = Brush.horizontalGradient(listOf(colors.temperature(d.tmin), colors.temperature(d.tmax)), startX = a.px, endX = b.px)
              drawRoundRect(tint, Offset(a.px, (y + row / 2 - 3).px), Size((b - a).px, 6f.px), CornerRadius(3f.px))
            }
          }
          val rain = RainFirst.dayMm(d.rainMm)
          write(if (rain != null) "$rain\u00A0mm" else "–", end, base, 12.5f, if (rain != null) colors.rainInk(d.rainPeak ?: PLAIN) else muted, if (rain != null) Weight.Bold else Weight.Regular, Paint.Align.RIGHT)
        } else write(lo, hiX - measure(hi, 14.5f, Weight.Bold) - 5, base, 14f, muted, Weight.Regular, Paint.Align.RIGHT)
      }
    }
  }

  /** The room (dp) of when the data was read, at the foot of a page. */
  private const val FOOT = 8.8f

  /** The letters of the large hour are set a little closer (em). */
  private const val TIGHT = -0.03f

  /** The words a screen reader says of a page. */
  fun spoken(context: Context, v: BoardWidget.View, page: RainFirst.Page): String =
    when (page) {
      is RainFirst.Page.Rain -> listOfNotNull(v.name, v.tempC?.let { Units.deg(it) }, page.headline.spoken, RainFirst.warning(v)?.words).joinToString(", ")
      is RainFirst.Page.Notice -> page.headline.spoken
      RainFirst.Page.Now -> listOfNotNull(v.name, v.tempC?.let { Units.deg(it) }).joinToString(", ")
      RainFirst.Page.Hours ->
        RainFirst.hours(v).take(6).joinToString(", ", prefix = context.getString(R.string.widget_page_hours) + ": ") { c ->
          "${HomeBoard.hourOnly(c.ts ?: v.now, v.offsetS)} ${Units.deg(c.high)}" + (c.mm?.takeIf { it >= 0.1 }?.let { " ${HomeBoard.fmt(it, 1)} mm" }.orEmpty())
        }
      RainFirst.Page.Days ->
        RainFirst.days(v).take(6).joinToString(", ", prefix = context.getString(R.string.widget_page_days) + ": ") { d ->
          "${d.name} ${Lang.pick("de", "from")} ${Units.deg(d.tmin)} ${Lang.pick("à", "to")} ${Units.deg(d.tmax)}" + (d.rainMm?.takeIf(HomeBoard::wetDay)?.let { " ${HomeBoard.fmt(it, 1)} mm" }.orEmpty())
        }
      RainFirst.Page.Shortcuts -> ""
    }
}
