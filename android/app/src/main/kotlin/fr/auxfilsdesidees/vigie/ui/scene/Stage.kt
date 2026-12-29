package fr.auxfilsdesidees.vigie.ui.scene

import android.graphics.PorterDuff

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

/** An hour to paint: its light, its colours and the size of the drawing (its width in points, then both in pixels). */
internal class Hour(val ask: SceneAsk, val moment: Moment, val sky: SkyColours, val colours: IntArray, val width: Int, val height: Int) {
  val scale = height / HEIGHT
  val w = width / scale
}

internal class Painted(val stage: Stage, val hour: Hour, val clouds: List<Layer>, val layers: List<Layer>)

/** A frame to draw over the sky: from an hour to another, [share] of the way. */
internal class Shown(val frame: Frame, val colours: IntArray, private val a: Painted, private val b: Painted, val share: Double) {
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
      g.apart(frame.w, HEIGHT) {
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
}

/** What a scene has of its own. */
internal interface Stage {
  val view: View

  /** What the clouds start from. */
  val seed: Int

  fun colours(moment: Moment): IntArray

  /** Its layers at an hour. Long: never on the thread of the screen. */
  fun paint(hour: Hour): List<Layer>

  /** A frame, over the sky and under the rain. */
  fun draw(shown: Shown)

  /** Its page is left: lets go of what only the painting of an hour needs. */
  fun close() {}
}

/** The clouds are so soft that they are painted at this share of the size. */
private const val CLOUD_SCALE = 0.4

/** Past the edges of the drawing, for the clouds to drift (points). */
private const val CLOUD_MARGIN = 40.0

/** Paints an hour in a picture of [width] × [height] pixels. Long: never on the thread of the screen. */
internal fun Stage.paintHour(ask: SceneAsk, width: Int, height: Int): Painted {
  val moment = momentOf(view.lat, view.lon, ask.t, ask.offsetS, ask.weather)
  val sky = SkyColours(coloursAt(SKY, moment))
  val hour = Hour(ask, moment, sky, colours(moment), width, height)
  val layers = paint(hour)
  val clouds =
    List(CLOUD_LAYERS) { k ->
      paintLayer(hour.scale * CLOUD_SCALE, -CLOUD_MARGIN, -CLOUD_MARGIN, hour.w + 2 * CLOUD_MARGIN, view.horizon + 100) { g ->
        drawClouds(Frame(g, hour.w, 0.0, moment, sky, view, seed), k)
      }
    }
  return Painted(this, hour, clouds, layers)
}

/** Draws a frame on [g], whose points are those of the scene: from an hour to another, [share] of the way, at a time of the motion. */
internal fun drawFrame(g: Pen, from: Painted, to: Painted, share: Double, seconds: Double) {
  val stage = to.stage
  val view = stage.view
  val moment = between(view.lat, view.lon, from.hour.moment, to.hour.moment, share)
  val sky = SkyColours(mixColours(from.hour.sky.all, to.hour.sky.all, share))
  val frame = Frame(g, to.hour.w, seconds, moment, sky, view, stage.seed)
  drawSky(frame)
  drawSparks(frame)
  for (k in 0 until CLOUD_LAYERS) {
    val dx = cloudDrift(frame, k)
    if (from !== to) g.lay(from.clouds[k], 1 - share, dx)
    g.lay(to.clouds[k], share, dx)
  }
  stage.draw(Shown(frame, mixColours(from.hour.colours, to.hour.colours, share), from, to, share))
  drawFalling(frame)
}
