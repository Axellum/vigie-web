package fr.auxfilsdesidees.vigie.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import fr.auxfilsdesidees.vigie.data.TIDE_PERIOD_H
import fr.auxfilsdesidees.vigie.data.TideFieldGrid
import fr.auxfilsdesidees.vigie.data.TideFieldMeta
import fr.auxfilsdesidees.vigie.data.TideSea
import fr.auxfilsdesidees.vigie.data.TideView
import fr.auxfilsdesidees.vigie.data.TideWave
import fr.auxfilsdesidees.vigie.data.tidePivots
import fr.auxfilsdesidees.vigie.data.tideWave
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import org.maplibre.geojson.Feature
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

/**
 * The shores of the map of the tides: the sea of the base map's own tiles as a stencil ([mask]), so that the colours of the tide
 * stop exactly where the base map draws the coast, at every zoom, and leave the lakes and the rivers alone; and the line of the
 * coast, on the land side ([line]). The grid of the tide has cells of about 25 km: cut along them, the coast would be a stair,
 * which only stands in, softened and without a line, until the base map has its tiles.
 */
internal class TideShore private constructor(val mask: Bitmap, val line: Bitmap?, private val sea: BooleanArray, private val seaW: Int, private val seaH: Int) {
  /** Whether a place of the frame (dp) is on the sea: a word may stand there. */
  fun isSea(x: Float, y: Float): Boolean {
    val c = (x / READ_EVERY).toInt()
    val r = (y / READ_EVERY).toInt()
    return x >= 0 && y >= 0 && c < seaW && r < seaH && sea[r * seaW + c]
  }

  companion object {
    /** One place in four each way is enough to know whether a word stands on the sea. */
    private const val READ_EVERY = 4

    private fun stencil(frame: TideFrame, scale: Float): Bitmap =
      Bitmap.createBitmap(max(2, (frame.w * scale).roundToInt()), max(2, (frame.h * scale).roundToInt()), Bitmap.Config.ALPHA_8)

    private fun fill() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = Color.WHITE }

    /** From the polygons of the sea the base map has loaded ([sea]); [seen] is the part of the frame on screen. */
    fun ofTiles(sea: List<Feature>, frame: TideFrame, seen: DpBox, scale: Float): TideShore {
      val mask = stencil(frame, scale)
      val canvas = Canvas(mask).apply { scale(scale, scale) }
      val paint = fill()
      // Tile after tile, each over the last: their edges overlap, so no line shows between them.
      for (f in sea) {
        val parts =
          when (val g = f.geometry()) {
            is Polygon -> listOf(g.coordinates())
            is MultiPolygon -> g.coordinates()
            else -> continue
          }
        for (rings in parts) canvas.drawPath(trace(rings, frame), paint)
      }
      return of(mask, coastLine(mask, seen, scale), frame)
    }

    /** From the cells of the [grid], one pixel each, stretched so that they melt into each other. */
    fun ofGrid(grid: TideFieldGrid, frame: TideFrame, scale: Float): TideShore {
      val dx = (grid.east - grid.west) / (grid.width - 1)
      val dy = (grid.north - grid.south) / (grid.height - 1)
      val cell = (dx * frame.w / (frame.east - frame.west)).toFloat()
      val small = stencil(frame, min(scale, 1 / cell))
      val canvas = Canvas(small).apply { scale(small.width / frame.w, small.height / frame.h) }
      val paint = fill()
      for (r in 0 until grid.height) {
        val lat = grid.north - r * dy
        if (lat > frame.north + dy || lat < frame.south - dy) continue
        val top = frame.y(lat + dy / 2)
        val bottom = frame.y(lat - dy / 2)
        for (c in 0 until grid.width) {
          if (grid.mask[r * grid.width + c].toInt() == 0) continue
          canvas.drawRect(frame.x(grid.west + (c - 0.5) * dx) - 0.3f, top - 0.3f, frame.x(grid.west + (c + 0.5) * dx) + 0.3f, bottom + 0.3f, paint)
        }
      }
      val mask = stencil(frame, scale)
      Canvas(mask).drawBitmap(small, null, RectF(0f, 0f, mask.width.toFloat(), mask.height.toFloat()), paint)
      small.recycle()
      return of(mask, null, frame)
    }

    private fun of(mask: Bitmap, line: Bitmap?, frame: TideFrame): TideShore {
      val w = max(1, ceil(frame.w / READ_EVERY).toInt())
      val h = max(1, ceil(frame.h / READ_EVERY).toInt())
      val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      Canvas(small).drawBitmap(mask, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), fill())
      val pixels = IntArray(w * h)
      small.getPixels(pixels, 0, w, 0, 0, w, h)
      small.recycle()
      return TideShore(mask, line, BooleanArray(w * h) { pixels[it] ushr 24 > 128 }, w, h)
    }

    /** The rings of a polygon as a path of the frame, points closer than half a dp dropped. */
    private fun trace(rings: List<List<Point>>, frame: TideFrame): Path {
      val path = Path().apply { fillType = Path.FillType.EVEN_ODD }
      for (ring in rings) {
        var px = 0f
        var py = 0f
        ring.forEachIndexed { i, p ->
          val x = frame.x(p.longitude())
          val y = frame.y(p.latitude())
          if (i == 0) path.moveTo(x, y)
          else if (i < ring.size - 1 && abs(x - px) < 0.5f && abs(y - py) < 0.5f) return@forEachIndexed
          else path.lineTo(x, y)
          px = x
          py = y
        }
        path.close()
      }
      return path
    }

    /** A thin line all along the shores, on the land side (the picture is put over it), inside the part of the frame on screen. */
    private fun coastLine(mask: Bitmap, seen: DpBox, scale: Float): Bitmap {
      val line = Bitmap.createBitmap(mask.width, mask.height, Bitmap.Config.ALPHA_8)
      val canvas = Canvas(line)
      canvas.clipRect(seen.left * scale, seen.top * scale, seen.right * scale, seen.bottom * scale)
      val paint = fill()
      val d = 0.9f * scale
      for (a in 0 until 8) canvas.drawBitmap(mask, (d * cos(a * PI / 4)).toFloat(), (d * sin(a * PI / 4)).toFloat(), paint)
      return line
    }
  }
}

/** The words written on the picture: on the line of high water, on the line of an hour to come, beside a point the tide turns around. */
internal class TideMapWords(val crest: String, val hour: (Long) -> String, val pivot: String)

/** How a picture is painted. */
internal class TidePaint(
  val view: TideView,
  val t: Long,
  val palette: TidePalette,
  /** The time is running: fewer samples, and the words wait for the end. */
  val running: Boolean,
  val words: TideMapWords,
  /** Boxes no word may cover (the labels of the ports). */
  val taken: List<DpBox>,
  /** Whether the map is close enough for the hours, the arrows and the words. */
  val close: Boolean,
)

/**
 * Draws the tide over a stretch of the map ([frame]; [seen] is its part on screen): the colours of a view, cut along the shores,
 * then the line of high water, the lines of the hours to come and their words, all in one picture, so that nothing lags behind
 * when the time runs. A port of the site's `src/lib/tideDraw.ts`; [TidePainter] gives it the stretch and the shores, and puts the
 * picture on the map. Used from one thread at a time.
 */
internal class TidePicture(private val meta: TideFieldMeta, private val sea: TideSea, val frame: TideFrame, val seen: DpBox, val shore: TideShore) {
  private val samplers = HashMap<Int, TideSampler>()

  /** The line of high water of an hour of the clock does not move: it is worked out once per stretch. */
  private val hours = HashMap<Long, List<FloatArray>>()
  private var tile: Bitmap? = null
  private var colours = IntArray(0)

  private val stroke =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeCap = Paint.Cap.ROUND
      strokeJoin = Paint.Join.ROUND
    }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

  private fun sampler(step: Int) = samplers.getOrPut(step) { TideSampler(frame, sea, step) }

  private fun hourLines(t: Long): List<FloatArray> =
    hours.getOrPut(t) {
      val s = sampler(STEP_REST)
      TideDraw.crestLines(s.wave(meta, sea, t), s.w, s.h, s.step)
    }

  /** Paints the tide on [out], which covers the frame at its own scale. */
  fun paint(out: Bitmap, o: TidePaint) {
    val scale = out.width / frame.w
    val s = sampler(if (o.running) STEP_RUN else STEP_REST)
    val wave = s.wave(meta, sea, o.t)
    if (colours.size < s.w * s.h) colours = IntArray(s.w * s.h)
    TideDraw.paintColours(wave, s.w, s.h, o.view, o.palette, colours)
    val tile = tile?.takeIf { it.width == s.w && it.height == s.h } ?: Bitmap.createBitmap(s.w, s.h, Bitmap.Config.ARGB_8888).also { tile = it }
    tile.setPixels(colours, 0, s.w, 0, 0, s.w, s.h)

    val canvas = Canvas(out)
    canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
    val whole = RectF(0f, 0f, out.width.toFloat(), out.height.toFloat())
    val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    // The sea first, then its colours where it is. The other way round cuts nothing: Android draws a bitmap of alpha alone as a
    // stencil, and leaves what is outside a stencil as it was, whatever the mode.
    canvas.drawBitmap(shore.mask, null, whole, picture)
    picture.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    // A sample is a point, not a square: the picture starts half a sample before the first one.
    val side = s.step * scale
    canvas.drawBitmap(tile, null, RectF(-side / 2, -side / 2, (s.w - 0.5f) * side, (s.h - 0.5f) * side), picture)
    shore.line?.let {
      picture.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER)
      // The line is a stencil too: it takes the colour of the paint.
      picture.color = o.palette.coast
      canvas.drawBitmap(it, null, whole, picture)
    }
    if (o.view == TideView.Range) return

    canvas.scale(scale, scale)
    // The lines stay on the sea.
    stroke.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    val taken = ArrayList(o.taken)
    val hours = ArrayList<Pair<String, List<FloatArray>>>()
    if (o.view == TideView.When && o.close) {
      var t = Math.floorDiv(o.t, 3600L) * 3600 + 3600
      while (t <= o.t + TIDE_PERIOD_H * 3600) {
        val lines = hourLines(t)
        hours += o.words.hour(t) to lines
        lines(canvas, lines, o.palette.casing, 4f, TidePalette.CASING_OPACITY)
        lines(canvas, lines, o.palette.hour, 1.4f, 0.9f)
        t += 3600
      }
    }
    val crest = TideDraw.crestLines(wave, s.w, s.h, s.step)
    lines(canvas, crest, o.palette.casing, 6.5f, TidePalette.CASING_OPACITY)
    lines(canvas, crest, o.palette.crest, 3f, 1f)
    if (o.close) arrows(canvas, crest, wave, s, o.palette, o.taken)
    stroke.xfermode = null
    if (o.running || !o.close) return
    if (o.view == TideView.When) pivots(canvas, o, taken)
    say(canvas, crest, o.words.crest, 13.5f, 20f, o.palette, taken, 1)
    for ((word, lines) in hours) say(canvas, lines, word, 15f, 0f, o.palette, taken, 2)
  }

  private fun lines(canvas: Canvas, lines: List<FloatArray>, colour: Int, width: Float, opacity: Float) {
    if (lines.isEmpty()) return
    val path = Path()
    for (line in lines) for (i in line.indices step 2) if (i == 0) path.moveTo(line[0], line[1]) else path.lineTo(line[i], line[i + 1])
    stroke.color = colour
    stroke.alpha = (opacity * 255).roundToInt()
    stroke.strokeWidth = width
    canvas.drawPath(path, stroke)
  }

  private fun inside(x: Float, y: Float, margin: Float): Boolean =
    x > seen.left + margin && x < seen.right - margin && y > seen.top + margin && y < seen.bottom - margin && shore.isSea(x, y)

  /** Arrows along the lines of high water, on the side the wave goes to. */
  private fun arrows(canvas: Canvas, lines: List<FloatArray>, wave: TideWave, s: TideSampler, palette: TidePalette, taken: List<DpBox>) {
    val head = Path().apply {
      moveTo(-5f, -7f)
      lineTo(4f, 0f)
      lineTo(-5f, 7f)
    }
    for (line in lines) for (i in 9 until line.size / 2 - 5 step 15) {
      val x = line[i * 2]
      val y = line[i * 2 + 1]
      if (!inside(x, y, 20f)) continue
      if (taken.any { x > it.left - 14 && x < it.right + 14 && y > it.top - 14 && y < it.bottom + 14 }) continue
      val way = TideDraw.waveWay(wave, s.w, s.h, s.step, x, y) ?: continue
      canvas.save()
      canvas.translate(x + cos(way) * 15, y + sin(way) * 15)
      canvas.rotate((way * 180 / PI).toFloat())
      stroke.color = palette.casing
      stroke.alpha = (TidePalette.CASING_OPACITY * 255).roundToInt()
      stroke.strokeWidth = 6f
      canvas.drawPath(head, stroke)
      stroke.color = palette.crest
      stroke.strokeWidth = 2.6f
      canvas.drawPath(head, stroke)
      canvas.restore()
    }
  }

  /** A word centred on the line [y], from [x] as [align] says. */
  private fun word(canvas: Canvas, word: String, x: Float, y: Float, align: Paint.Align, palette: TidePalette) {
    text.textAlign = align
    val base = y - (text.ascent() + text.descent()) / 2
    text.style = Paint.Style.STROKE
    text.strokeJoin = Paint.Join.ROUND
    text.strokeWidth = 4.5f
    text.color = palette.casing
    canvas.drawText(word, x, base, text)
    text.style = Paint.Style.FILL
    text.color = palette.word
    canvas.drawText(word, x, base, text)
  }

  /** Writes a word on the longest of the lines, where the sea has room for it, [under] dp below them, [most] times at most. */
  private fun say(canvas: Canvas, lines: List<FloatArray>, word: String, size: Float, under: Float, palette: TidePalette, taken: MutableList<DpBox>, most: Int) {
    text.textSize = size
    val half = text.measureText(word) / 2 + 5
    var said = 0
    for (line in lines.sortedByDescending { it.size }) {
      val n = line.size / 2
      if (said >= most || n < 12) return
      for (f in PLACES) {
        val at = ((n - 1) * f).toInt() * 2
        val x = line[at]
        val y = line[at + 1] + under
        val box = DpBox(x - half, y - 10, x + half, y + 10)
        if (!inside(box.left, y, 4f) || !inside(box.right, y, 4f) || !inside(x, y, 12f) || taken.any(box::meets)) continue
        taken += box
        word(canvas, word, x, y, Paint.Align.CENTER, palette)
        said++
        break
      }
    }
  }

  /** The points the tide turns around, each with its words on the side that has room. */
  private fun pivots(canvas: Canvas, o: TidePaint, taken: MutableList<DpBox>) {
    val block = sampler(STEP_REST).block
    text.textSize = 13f
    val long = text.measureText(o.words.pivot)
    for (p in tidePivots(sea, tideWave(meta, sea, o.t, block), block)) {
      val x = frame.x(p.lon)
      val y = frame.y(p.lat)
      if (!inside(x, y, 10f)) continue
      stroke.color = o.palette.casing
      stroke.strokeWidth = 5f
      canvas.drawCircle(x, y, 7f, stroke)
      stroke.color = o.palette.pivot
      stroke.strokeWidth = 2.2f
      canvas.drawCircle(x, y, 7f, stroke)
      text.style = Paint.Style.FILL
      text.color = o.palette.pivot
      canvas.drawCircle(x, y, 2.5f, text)
      taken += DpBox(x - 12, y - 12, x + 12, y + 12)
      for (side in intArrayOf(-1, 1)) {
        val near = x + side * 14
        val far = near + side * long
        val box = DpBox(min(near, far), y - 10, max(near, far), y + 10)
        if (!inside(far, y, 4f) || taken.any(box::meets)) continue
        word(canvas, o.words.pivot, near, y, if (side < 0) Paint.Align.RIGHT else Paint.Align.LEFT, o.palette)
        taken += box
        break
      }
    }
  }

  private companion object {
    const val STEP_REST = 3
    const val STEP_RUN = 5
    val PLACES = floatArrayOf(0.5f, 0.35f, 0.65f, 0.22f, 0.78f, 0.12f, 0.88f)
  }
}

/** The labels of the ports, dark as the app's other pills: how full the tide is (water over sand), the port, what the view says. */
internal object TidePinArt {
  private const val FILL = 0xF0121E26.toInt()
  private const val LINE = 0xFF33444F.toInt()
  private const val INK = 0xFFF2F6F9.toInt()
  private const val MUTED = 0xFFA9B9C4.toInt()
  private const val SAND = 0xFFDFAE5C.toInt()
  private const val WATER = 0xFF2F86C8.toInt()
  private const val PAD_LEFT = 7f
  private const val PAD_RIGHT = 10f
  private const val TUBE = 10f
  private const val TUBE_GAP = 8f

  private val name = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11.5f }
  private val said = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

  private fun size(view: TideView) = if (view == TideView.Range) 17f else 14f

  /** How wide a label is, dp. */
  fun width(port: String, words: String, view: TideView): Float {
    said.textSize = size(view)
    val start = PAD_LEFT + if (view == TideView.Now) TUBE + TUBE_GAP else 3f
    return ceil(start + max(name.measureText(port), said.measureText(words)) + PAD_RIGHT)
  }

  /** The label alone, its box [TidePins.HEIGHT] dp high; [full] (0 to 1) is drawn in the view of now only. */
  fun draw(port: String, words: String, view: TideView, full: Float, density: Float, densityDpi: Int): Bitmap {
    val w = width(port, words, view)
    val h = TidePins.HEIGHT
    val bitmap = Bitmap.createBitmap(ceil(w * density).toInt(), ceil(h * density).toInt(), Bitmap.Config.ARGB_8888)
    bitmap.density = densityDpi
    val canvas = Canvas(bitmap).apply { scale(density, density) }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val box = RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f)
    canvas.drawRoundRect(box, 9f, 9f, paint.apply { color = FILL })
    canvas.drawRoundRect(box, 9f, 9f, paint.apply { color = LINE; style = Paint.Style.STROKE; strokeWidth = 1f })
    paint.style = Paint.Style.FILL
    var x = PAD_LEFT
    if (view == TideView.Now) {
      val top = 4.5f
      val tall = h - 2 * top
      val water = top + tall * (1 - (0.08f + 0.92f * full.coerceIn(0f, 1f)))
      canvas.save()
      canvas.clipPath(Path().apply { addRoundRect(RectF(x, top, x + TUBE, top + tall), TUBE / 2, TUBE / 2, Path.Direction.CW) })
      canvas.drawRect(x, top, x + TUBE, top + tall, paint.apply { color = SAND })
      canvas.drawRect(x, water, x + TUBE, top + tall, paint.apply { color = WATER })
      canvas.drawRect(x, water, x + TUBE, water + 1.6f, paint.apply { color = Color.WHITE })
      canvas.restore()
      x += TUBE + TUBE_GAP
    } else x += 3f
    canvas.drawText(port, x, 15.5f, name.apply { color = MUTED })
    said.textSize = size(view)
    canvas.drawText(words, x, if (view == TideView.Range) 33f else 31.5f, said.apply { color = INK })
    return bitmap
  }
}
