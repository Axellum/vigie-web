package fr.auxfilsdesidees.vigie.ui.scene

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** A stop of a gradient: a place from 0 to 1 and its colour. */
internal class Stop(at: Double, val colour: Int) {
  val at = clamp(at)
}

/**
 * The drawing context of a web page over Android's canvas, with the names and the rules the site's scenes are written with, so that
 * each drawing is carried over line by line: a colour or a gradient to fill with, one to trace with, a path begun, traced, then
 * filled. Coordinates are points of the scene. Not thread-safe: one pen for each picture.
 */
internal class Pen(val canvas: Canvas) {
  private class Style(var fill: Int, var gradient: Shader?, var stroke: Int, var width: Float, var cap: Paint.Cap, var join: Paint.Join, var alpha: Double, var mode: PorterDuff.Mode?, var traced: Shader? = null) {
    fun copy() = Style(fill, gradient, stroke, width, cap, join, alpha, mode, traced)
  }

  private var style = Style(ink(0), null, ink(0), 1f, Paint.Cap.BUTT, Paint.Join.MITER, 1.0, null)
  private val saved = ArrayList<Style>()
  private val path = Path()
  private var begun = false
  private val filling = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
  private val tracing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
  private val box = RectF()

  // ---------------------------------------------------------------------------------------------------------------- the style

  fun fillStyle(colour: Int) {
    style.fill = colour
    style.gradient = null
  }

  fun fillStyle(gradient: Shader) {
    style.fill = ink(0)
    style.gradient = gradient
  }

  fun strokeStyle(colour: Int) {
    style.stroke = colour
    style.traced = null
  }

  fun strokeStyle(gradient: Shader) {
    style.stroke = ink(0)
    style.traced = gradient
  }

  var lineWidth: Double
    get() = style.width.toDouble()
    set(v) {
      style.width = v.toFloat()
    }

  /** Round ends and joins to the lines (`round`), or square ones. */
  fun roundCaps(round: Boolean = true) {
    style.cap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
  }

  fun roundJoins(round: Boolean = true) {
    style.join = if (round) Paint.Join.ROUND else Paint.Join.MITER
  }

  var globalAlpha: Double
    get() = style.alpha
    set(v) {
      style.alpha = clamp(v)
    }

  /** How what is drawn goes over what is there; null: over it, as usual. */
  var composite: PorterDuff.Mode?
    get() = style.mode
    set(v) {
      style.mode = v
    }

  fun save() {
    saved += style
    style = style.copy()
    canvas.save()
  }

  fun restore() {
    canvas.restore()
    style = saved.removeAt(saved.lastIndex)
  }

  fun translate(x: Double, y: Double) = canvas.translate(x.toFloat(), y.toFloat())

  fun scale(x: Double, y: Double) = canvas.scale(x.toFloat(), y.toFloat())

  /** In radians. */
  fun rotate(angle: Double) = canvas.rotate(Math.toDegrees(angle).toFloat())

  // ----------------------------------------------------------------------------------------------------------------- the path

  fun beginPath() {
    path.rewind()
    begun = false
  }

  fun moveTo(x: Double, y: Double) {
    path.moveTo(x.toFloat(), y.toFloat())
    begun = true
  }

  /** The first point of a path is where it starts: Android would draw from the corner of the picture. */
  fun lineTo(x: Double, y: Double) = if (begun) path.lineTo(x.toFloat(), y.toFloat()) else moveTo(x, y)

  fun quadraticCurveTo(x1: Double, y1: Double, x: Double, y: Double) = path.quadTo(x1.toFloat(), y1.toFloat(), x.toFloat(), y.toFloat())

  fun bezierCurveTo(x1: Double, y1: Double, x2: Double, y2: Double, x: Double, y: Double) =
    path.cubicTo(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), x.toFloat(), y.toFloat())

  /** An arc of an ellipse, from an angle and over another (degrees, clockwise from the right), joined to the path. */
  fun arc(x: Double, y: Double, a: Double, b: Double, start: Double, sweep: Double) {
    around(x, y, a, b)
    path.arcTo(box, start.toFloat(), sweep.toFloat())
    begun = true
  }

  fun rect(x: Double, y: Double, w: Double, h: Double) {
    path.addRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), Path.Direction.CW)
    begun = true
  }

  /** Added to the path, where [ellipse] draws at once. */
  fun oval(x: Double, y: Double, a: Double, b: Double) {
    around(x, y, a, b)
    path.addOval(box, Path.Direction.CW)
    begun = true
  }

  fun roundRect(x: Double, y: Double, w: Double, h: Double, r: Double) {
    path.addRoundRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), r.toFloat(), r.toFloat(), Path.Direction.CW)
    begun = true
  }

  fun closePath() = path.close()

  fun clip() {
    canvas.clipPath(path)
  }

  fun fill() = canvas.drawPath(path, fillPaint())

  /** The same, a shape of the path inside another one cut out of it. */
  fun fillCut() {
    path.fillType = Path.FillType.EVEN_ODD
    fill()
    path.fillType = Path.FillType.WINDING
  }

  fun stroke() = canvas.drawPath(path, strokePaint())

  /** What [draw] fills has soft edges, [points] wide as a page's `blur()` counts them: for a layer, too long for a frame. */
  fun blurred(points: Double, draw: () -> Unit) {
    // Android turns the radius it is given into that width: 0.57735 of it, and a half.
    filling.maskFilter = BlurMaskFilter(((points - 0.5) / 0.57735).toFloat(), BlurMaskFilter.Blur.NORMAL)
    draw()
    filling.maskFilter = null
  }

  // --------------------------------------------------------------------------------------------------------- what needs no path

  fun fillRect(x: Double, y: Double, w: Double, h: Double) = canvas.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), fillPaint())

  /** In the colour already chosen. */
  fun ellipse(x: Double, y: Double, a: Double, b: Double) {
    around(x, y, a, b)
    canvas.drawOval(box, fillPaint())
  }

  fun disc(x: Double, y: Double, r: Double, colour: Int) {
    fillStyle(colour)
    disc(x, y, r)
  }

  /** In the colour already chosen. */
  fun disc(x: Double, y: Double, r: Double) {
    canvas.drawCircle(x.toFloat(), y.toFloat(), max(0.0, r).toFloat(), fillPaint())
  }

  /** [count] numbers of [ends]: two points for each line. */
  fun lines(ends: FloatArray, count: Int) = canvas.drawLines(ends, 0, count, strokePaint())

  private fun around(x: Double, y: Double, a: Double, b: Double) = box.set((x - a).toFloat(), (y - b).toFloat(), (x + a).toFloat(), (y + b).toFloat())

  private fun fillPaint(): Paint {
    filling.shader = style.gradient
    filling.color = style.fill
    return common(filling, style.fill)
  }

  private fun strokePaint(): Paint {
    tracing.shader = style.traced
    tracing.color = style.stroke
    tracing.strokeWidth = style.width
    tracing.strokeCap = style.cap
    tracing.strokeJoin = style.join
    return common(tracing, style.stroke)
  }

  private fun common(paint: Paint, colour: Int): Paint {
    if (style.alpha < 1) paint.alpha = ((colour ushr 24) * style.alpha).roundToInt()
    paint.xfermode = style.mode?.let(::modeOf)
    return paint
  }

  // ------------------------------------------------------------------------------------------------------------------ layers

  /** Lays a layer, [share] of it, moved by [dx] points. */
  fun lay(layer: Layer, share: Double, dx: Double = 0.0) {
    if (share <= 0) return
    box.set((layer.x + dx).toFloat(), layer.y.toFloat(), (layer.x + dx + layer.w).toFloat(), (layer.y + layer.h).toFloat())
    filling.shader = null
    filling.color = ink(0)
    filling.alpha = (clamp(share) * 255).roundToInt()
    filling.xfermode = style.mode?.let(::modeOf)
    canvas.drawBitmap(layer.picture, null, box, filling)
  }

  /** Lays [share] of a layer as the water does what it gives back: each row of it aside, by the points [aside] says of its height. */
  fun ripple(layer: Layer, share: Double, aside: (Double) -> Double) {
    if (share <= 0) return
    val rows = ceil(layer.h).toInt()
    val ends = FloatArray((rows + 1) * 4)
    for (k in 0..rows) {
      val y = layer.y + layer.h * k / rows
      val x = layer.x + aside(y)
      ends[4 * k] = x.toFloat()
      ends[4 * k + 1] = y.toFloat()
      ends[4 * k + 2] = (x + layer.w).toFloat()
      ends[4 * k + 3] = y.toFloat()
    }
    filling.shader = null
    filling.color = ink(0)
    filling.alpha = (clamp(share) * 255).roundToInt()
    filling.xfermode = null
    canvas.drawBitmapMesh(layer.picture, 1, rows, ends, 0, null, 0, filling)
  }

  /** What [draw] draws is laid at once: two layers mixed there as light is do not take the sky behind them into it. */
  fun apart(top: Double, w: Double, bottom: Double, draw: () -> Unit) {
    val count = canvas.saveLayer(0f, top.toFloat(), w.toFloat(), bottom.toFloat(), null)
    draw()
    canvas.restoreToCount(count)
  }

  private companion object {
    private val modes = PorterDuff.Mode.entries.associateWith(::PorterDuffXfermode)

    fun modeOf(mode: PorterDuff.Mode) = modes.getValue(mode)
  }
}

// ------------------------------------------------------------------------------------------------------------------ gradients

/** The steps between two stops whose colour and share both change. */
private const val STEPS = 6

/**
 * Android goes from a colour seen through to another with each already faded into it, a page with the colours as they are: where
 * both change between two stops, the way of the page is given by steps.
 */
private fun stepped(stops: List<Stop>): List<Stop> = buildList {
  stops.forEachIndexed { i, b ->
    val a = stops.getOrNull(i - 1)
    if (a != null && (a.colour ushr 24) != (b.colour ushr 24) && ((a.colour xor b.colour) and 0xffffff) != 0)
      for (k in 1 until STEPS) {
        val f = k / STEPS.toDouble()
        fun part(of: (Int) -> Int) = lerp(of(a.colour).toDouble(), of(b.colour).toDouble(), f).roundToInt()
        add(Stop(lerp(a.at, b.at, f), (part { it ushr 24 } shl 24) or (part(::red) shl 16) or (part(::green) shl 8) or part(::blue)))
      }
    add(b)
  }
}

private inline fun shaded(stops: List<Stop>, make: (IntArray, FloatArray) -> Shader): Shader {
  val all = stepped(stops)
  return make(IntArray(all.size) { all[it].colour }, FloatArray(all.size) { all[it].at.toFloat() })
}

/** A gradient from a height to another. */
internal fun fall(y0: Double, y1: Double, stops: List<Stop>): Shader =
  shaded(stops) { colours, places -> LinearGradient(0f, y0.toFloat(), 0f, y1.toFloat(), colours, places, Shader.TileMode.CLAMP) }

internal fun fall(y0: Double, y1: Double, vararg stops: Stop): Shader = fall(y0, y1, stops.asList())

internal fun across(x0: Double, x1: Double, stops: List<Stop>): Shader =
  shaded(stops) { colours, places -> LinearGradient(x0.toFloat(), 0f, x1.toFloat(), 0f, colours, places, Shader.TileMode.CLAMP) }

internal fun halo(x: Double, y: Double, r: Double, vararg stops: Stop): Shader =
  shaded(stops.asList()) { colours, places -> RadialGradient(x.toFloat(), y.toFloat(), max(r, 1e-3).toFloat(), colours, places, Shader.TileMode.CLAMP) }

// --------------------------------------------------------------------------------------------------------------------- shapes

/**
 * A point of a shape, its handles before it. Here, and not beside the marks: the lists of a file call it while that file is being
 * prepared, and a call to the file of the styles would have it read the marks of this one before they are.
 */
internal fun to(vararg numbers: Double) = numbers

/** A closed shape through its points, two numbers each. */
internal fun Pen.polygon(vararg points: Double) {
  beginPath()
  for (i in points.indices step 2) lineTo(points[i], points[i + 1])
  closePath()
  fill()
}

/** The ground under a line, down to the foot of the drawing, in the colour already chosen. */
internal fun Pen.ground(w: Double, step: Double, line: (Double) -> Double) {
  beginPath()
  moveTo(-5.0, 420.0)
  var x = -5.0
  while (x <= w + 5) {
    lineTo(x, line(x))
    x += step
  }
  lineTo(w + 5, 420.0)
  fill()
}

/** A lamp's light around it. */
internal fun Pen.glow(x: Double, y: Double, r: Double, colour: Int, a: Double) {
  save()
  composite = PorterDuff.Mode.SCREEN
  fillStyle(halo(x, y, r, Stop(0.0, alpha(colour, a)), Stop(0.4, alpha(colour, a * 0.3)), Stop(1.0, alpha(colour, 0.0))))
  fillRect(x - r, y - r, 2 * r, 2 * r)
  restore()
}

/** A fir, its foot at ([x], [y]); [k] changes its branches. */
internal fun Pen.fir(x: Double, y: Double, h: Double, colour: Int, k: Double = 0.0) {
  val w = h * 0.2
  val rows = 6
  fun row(i: Int) = y - h + h * 0.95 * i / rows
  fillStyle(colour)
  beginPath()
  moveTo(x, y - h)
  for (i in 1..rows) {
    val f = i / rows.toDouble()
    lineTo(x + w * f * (0.92 + 0.2 * chance(i.toDouble(), k)), row(i))
    lineTo(x + w * f * 0.45, row(i) - h * 0.02)
  }
  for (i in rows downTo 1) {
    val f = i / rows.toDouble()
    lineTo(x - w * f * 0.45, row(i) - h * 0.02)
    lineTo(x - w * f * (0.92 + 0.2 * chance(i.toDouble(), k + 9)), row(i))
  }
  fill()
  fillRect(x - h * 0.015, y - h * 0.08, h * 0.03, h * 0.1)
}

// --------------------------------------------------------------------------------------------------------------------- layers

/** A layer painted once: a picture and where it goes, in points. */
internal class Layer(val picture: Bitmap, val x: Double, val y: Double, val w: Double, val h: Double)

/** The size in pixels of a box in points: a width in points comes back from its pixels a hair over, not a pixel more for it. */
internal fun pixelsOf(points: Double, scale: Double) = ceil(points * scale - 1e-6).toInt()

/** [under]: the pixels already worked out that it is painted over, none by default. */
internal fun paintLayer(scale: Double, x: Double, y: Double, w: Double, h: Double, under: IntArray? = null, draw: (Pen) -> Unit): Layer {
  val picture = Bitmap.createBitmap(pixelsOf(w, scale), pixelsOf(h, scale), Bitmap.Config.ARGB_8888)
  if (under != null) picture.setPixels(under, 0, picture.width, 0, 0, picture.width, picture.height)
  val canvas = Canvas(picture)
  canvas.scale(scale.toFloat(), scale.toFloat())
  canvas.translate(-x.toFloat(), -y.toFloat())
  draw(Pen(canvas))
  // Sent to the graphics memory from here, not by the frame that shows it first.
  picture.prepareToDraw()
  return Layer(picture, x, y, w, h)
}
