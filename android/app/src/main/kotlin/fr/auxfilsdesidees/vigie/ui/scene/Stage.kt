package fr.auxfilsdesidees.vigie.ui.scene

import android.graphics.PorterDuff
import java.util.stream.IntStream
import kotlin.streams.toList

/*
 * What the player shows (the site's `player.ts` and its stages): an hour is painted once, in layers (the clouds, then those of its
 * stage: a mountain and its village, the land of a beach and what stands on its sand); then a frame only lays them down, so that
 * the clouds, the rain and the snow move for next to nothing.
 */

/** An hour asked of a scene. What only one kind of scene draws is null for the other, as when it is not known. */
internal data class SceneAsk(
  /** The instant shown (epoch seconds) and the place's offset from UTC (s). */
  val t: Long,
  val offsetS: Int,
  val weather: SceneWeather,
  /** A mountain: the altitude the snow starts from (m); null, none is drawn. */
  val snowFromM: Double? = null,
  /** A beach: the height (m) and the period (s) of the waves; null, the sea is drawn calm and the page says so. */
  val waveM: Double? = null,
  val periodS: Double? = null,
)

/**
 * The room a picture has beyond the [HEIGHT] points of its drawing, in points: more [sky] over it, and a [foot] under it that takes the
 * colour of its ground. A cover has both, for the words laid on it.
 */
internal data class Room(val sky: Double = 0.0, val foot: Double = 0.0) {
  /** The top of the picture, where the drawing starts at 0. */
  val top = 0.0 - sky
  val height = sky + HEIGHT + foot

  companion object {
    val NONE = Room()
  }
}

/** An hour to paint: its light, its colours, the size of the picture in pixels and its [room]; the width of the drawing in points. */
internal class Hour(val ask: SceneAsk, val moment: Moment, val sky: SkyColours, val colours: IntArray, val width: Int, height: Int, val room: Room = Room.NONE) {
  val scale = height / room.height
  val w = width / scale

  /** The pixels of the height of the drawing alone. */
  val drawn = pixelsOf(HEIGHT, scale)
}

/** [ground]: the colour of the foot of the drawing, which goes on under it; null without a [Room.foot]. */
internal class Painted(val stage: Stage, val hour: Hour, val clouds: List<Layer>, val layers: List<Layer>, val ground: Int?) {
  /** That of its stage when it was painted: a town sees the sky by the width of its picture, and may have been painted in another since. */
  val view = stage.view

  /** What its pictures weigh. */
  val bytes: Long
    get() = (clouds + layers).sumOf { it.picture.allocationByteCount.toLong() }
}

/** A frame to draw over the sky: from an hour to another, [share] of the way. */
internal class Shown(val frame: Frame, val colours: IntArray, private val a: Painted, private val b: Painted, val share: Double, val waves: Waves) {
  val from get() = a.hour.ask
  val to get() = b.hour.ask

  /**
   * Lays a layer. While the hour changes the new one comes over the old one, which must then have the same outline; [fades]: it has
   * not, and both are mixed as light is, whatever each of them covers.
   */
  fun lay(layer: Int, fades: Boolean = false) {
    val g = frame.g
    if (a === b) g.lay(b.layers[layer], 1.0)
    else if (fades)
      g.apart(frame.top, frame.w, HEIGHT) {
        g.lay(a.layers[layer], 1 - share)
        g.composite = PorterDuff.Mode.ADD
        g.lay(b.layers[layer], share)
        g.composite = null
      }
    else {
      g.lay(a.layers[layer], 1.0)
      g.lay(b.layers[layer], share)
    }
  }

  /** That layer of each of the two hours, the old one first, and how much of it shows. */
  inline fun each(layer: Int, draw: (Layer, Double) -> Unit) {
    if (a !== b) draw(a.layers[layer], 1 - share)
    draw(b.layers[layer], if (a === b) 1.0 else share)
  }
}

/**
 * How many waves have come on a picture, and when its last frame was: their period may change, they never jump. It is the picture's and not its scene's, which may be
 * closed and opened again from an hour to the next.
 */
internal class Waves {
  private var turn = 0.35
  private var last = 0.0

  /** At a time of the motion ([seconds]), the waves [periodS] seconds apart. */
  fun at(seconds: Double, periodS: Double): Double {
    turn += clamp(seconds - last, 0.0, 0.2) / clamp(periodS, 3.0, 20.0)
    last = seconds
    return turn
  }
}

/** What a scene has of its own. */
internal interface Stage {
  val view: View

  /** What the clouds start from. */
  val seed: Int

  fun colours(moment: Moment): IntArray

  /** Its layers at an hour. Long: never on the thread of the screen. */
  fun paint(hour: Hour): List<Layer>

  /** Works out what the painting of every hour needs, in a picture of [width] × [height] pixels: the next hour asked comes sooner. Long too. */
  fun ready(width: Int, height: Int, room: Room) {}

  /** A frame, over the sky and under the rain. */
  fun draw(shown: Shown)

  /** No other hour will be painted: lets go of what only that needs. What was painted is drawn all the same. */
  fun close() {}
}

/** The clouds are so soft that they are painted at this share of the size. */
private const val CLOUD_SCALE = 0.4

/** Past the edges of the drawing, for the clouds to drift (points). */
private const val CLOUD_MARGIN = 40.0

/** Paints an hour in a picture of [width] × [height] pixels. Long: never on the thread of the screen. [wanted] throws once nobody waits for it any more. */
internal fun Stage.paintHour(ask: SceneAsk, width: Int, height: Int, room: Room = Room.NONE, wanted: () -> Unit = {}): Painted {
  wanted()
  val moment = momentOf(view.lat, view.lon, ask.t, ask.offsetS, ask.weather)
  val sky = SkyColours(coloursAt(SKY, moment))
  val hour = Hour(ask, moment, sky, colours(moment), width, height, room)
  val layers = paint(hour)
  wanted()
  // Side by side, as the bands of the ground of a real place are.
  val clouds =
    IntStream.range(0, CLOUD_LAYERS).parallel().mapToObj { k ->
      paintLayer(hour.scale * CLOUD_SCALE, -CLOUD_MARGIN, room.top - CLOUD_MARGIN, hour.w + 2 * CLOUD_MARGIN, room.sky + view.cloudFoot + CLOUD_MARGIN) { g ->
        drawClouds(Frame(g, hour.w, 0.0, moment, sky, view, seed, room), k)
      }
    }.toList()
  return Painted(this, hour, clouds, layers, if (room.foot > 0) groundOf(layers) else null)
}

/** The mean colour of the last rows of the drawing, once its [layers] are laid one over the other. */
private fun groundOf(layers: List<Layer>): Int {
  val sum = DoubleArray(3)
  for (layer in layers) {
    val picture = layer.picture
    val rows = minOf(GROUND_ROWS, picture.height)
    val pixels = IntArray(picture.width * rows)
    picture.getPixels(pixels, 0, picture.width, 0, picture.height - rows, picture.width, rows)
    val means = DoubleArray(4)
    for (p in pixels) {
      val a = (p ushr 24) / 255.0
      means[3] += a
      for (c in 0..2) means[c] += (p shr (16 - 8 * c) and 0xff) * a
    }
    for (c in 0..2) sum[c] = sum[c] * (1 - means[3] / pixels.size) + means[c] / pixels.size
  }
  return ink((sum[0].toInt() shl 16) or (sum[1].toInt() shl 8) or sum[2].toInt())
}

private const val GROUND_ROWS = 8

/** Over how many points the drawing goes into the colour of its ground. */
private const val GROUND_FADE = 46.0

/** Draws a frame on [g], whose points are those of the scene and whose 0 is the top of its picture: from an hour to another, [share] of the way, at a time of the motion. */
internal fun drawFrame(g: Pen, from: Painted, to: Painted, share: Double, seconds: Double, waves: Waves = Waves()) {
  val stage = to.stage
  val view = to.view
  val moment = between(view.lat, view.lon, from.hour.moment, to.hour.moment, share)
  val sky = SkyColours(mixColours(from.hour.sky.all, to.hour.sky.all, share))
  val room = to.hour.room
  val frame = Frame(g, to.hour.w, seconds, moment, sky, view, stage.seed, room)
  g.save()
  g.translate(0.0, room.sky)
  drawSky(frame)
  drawSparks(frame)
  for (k in 0 until CLOUD_LAYERS) {
    val dx = cloudDrift(frame, k)
    if (from !== to) g.lay(from.clouds[k], 1 - share, dx)
    g.lay(to.clouds[k], share, dx)
  }
  stage.draw(Shown(frame, mixColours(from.hour.colours, to.hour.colours, share), from, to, share, waves))
  val ground = to.ground?.let { if (from === to) it else mix(from.ground ?: it, it, share) }
  if (ground != null) {
    g.fillStyle(fall(HEIGHT - GROUND_FADE, HEIGHT - 2, Stop(0.0, alpha(ground, 0.0)), Stop(1.0, ground)))
    g.fillRect(0.0, HEIGHT - GROUND_FADE, frame.w, GROUND_FADE + room.foot)
  }
  drawFalling(frame)
  g.restore()
}
