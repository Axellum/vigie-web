package fr.auxfilsdesidees.vigie.ui.scene

import java.time.LocalDate
import kotlin.math.exp
import kotlin.math.max

/** The sea where nothing says how it is: a ripple. The page says so. */
private const val CALM_M = 0.3
private const val CALM_S = 7.0

/**
 * A made-up beach on the screen (the site's `beachStage.ts`): the sea that comes in and breaks, painted again in each frame; the land and
 * what stands on the sand, painted once an hour; the grass and the gulls over them.
 */
internal class BeachStage(
  private val coast: Coast,
  private val style: BeachStyle,
  override val seed: Int,
  /** The place whose sky is over it, and where its sea is. */
  lat: Double,
  lon: Double,
  azimuth: Double,
) : Stage {
  // The sky over a beach is higher than the drawing: the sun goes up fast near the horizon, and never out of it.
  override val view = View(lat, lon, azimuth, PX_PER_DEG, HORIZON) { HORIZON - 1 - 205 * (1 - exp(-max(-1.0, it) / 23)) }

  /** The beach at the width it was last drawn at: read by the painting and by the screen, each on its thread. */
  @Volatile private var at: Look? = null

  /** How many waves have come since the scene opened, and when the last frame was: their period may change, they never jump. */
  private var turn = 0.35
  private var last = 0.0

  private fun at(w: Double): Look = at?.takeIf { it.w == w } ?: Look(coast, w).also { at = it }

  override fun colours(moment: Moment) = coloursAt(COAST, moment)

  private fun hourOf(ask: SceneAsk, light: Light, weather: SceneWeather, tones: Tones) =
    LandHour(light, weather, LocalDate.ofEpochDay(Math.floorDiv(ask.t + ask.offsetS, 86_400L)).monthValue, tones)

  /** What stands or moves on the sand is drawn with this. */
  private fun spotOf(look: Look, h: LandHour): SandSpot {
    val light = h.light
    val ground = mix(h.tones.sand, h.tones.near, 0.25)
    return SandSpot(
      coast,
      look,
      h.tones,
      perM = { y -> (y - HORIZON) / coast.eyeM },
      tint = { rgb, share -> mix(ground, ink(rgb), share * (0.2 + 0.8 * (1 - light.night)) * (1 - 0.4 * light.grey)) },
      day = light.day,
    )
  }

  override fun paint(hour: Hour): List<Layer> {
    val look = at(hour.w)
    val light = hour.moment.light
    val weather = hour.moment.weather
    val tones = Tones(coast, hour.sky, CoastColours(hour.colours), light)
    val h = hourOf(hour.ask, light, weather, tones)
    val land =
      paintLayer(hour.scale, 0.0, 0.0, hour.w, HEIGHT) { g ->
        drawLand(g, coast, look, h)
        style.ashore?.invoke(g, spotOf(look, h), h)
        drawSand(g, look, tones, light, style.ground)
      }
    // What stands on the sand, under which the last of the waves runs.
    val front =
      paintLayer(hour.scale, 0.0, 0.0, hour.w, HEIGHT) { g ->
        // Nobody walks there in the dead of night or under a storm.
        if (light.night < 0.9 && !weather.storm) drawWalker(g, look, coast, tones, style.walker)
        if (style.onSand != null && !style.onSand.folded(h)) style.onSand.draw(g, spotOf(look, h), h)
      }
    return listOf(land, front)
  }

  override fun draw(shown: Shown) {
    val frame = shown.frame
    val g = frame.g
    val w = frame.w
    val moment = frame.moment
    val light = moment.light
    val weather = moment.weather
    val look = at(w)
    val tones = Tones(coast, frame.sky, CoastColours(shown.colours), light)
    val waveM = lerp(shown.from.waveM ?: CALM_M, shown.to.waveM ?: CALM_M, shown.share)
    val periodS = lerp(shown.from.periodS ?: CALM_S, shown.to.periodS ?: CALM_S, shown.share)
    turn += clamp(frame.seconds - last, 0.0, 0.2) / clamp(periodS, 3.0, 20.0)
    last = frame.seconds
    val sea = SeaHour(light, tones, waveM, turn, coast.eyeM)

    drawWater(g, w, sea)
    val clear = 1 - light.grey * 0.85
    val sun = clear * clamp(1 - light.night * 1.9) * smooth(-5.0, 0.0, moment.sun.height)
    val moon = clear * 0.8 * moonShown(moment) * moonlight(moment)
    drawShine(g, w, frame.xOf(moment.sun.azimuth), tones.light, sun, frame::wave)
    drawShine(g, w, frame.xOf(moment.moon.azimuth), tones.light, moon, frame::wave)
    drawSwell(g, look, sea)
    shown.lay(0, fades = true)
    drawBackwash(g, look, sea)
    val fog = lerp(if (shown.from.weather.fog) 1.0 else 0.0, if (shown.to.weather.fog) 1.0 else 0.0, shown.share)
    if (fog > 0) {
      // Thickest on the horizon, thin at one's feet.
      val mist = tones.mist
      g.fillStyle(
        fall(60.0, HEIGHT, Stop(0.0, alpha(mist, 0.5 * fog)), Stop(0.42, alpha(mist, 0.92 * fog)), Stop(0.6, alpha(mist, 0.8 * fog)), Stop(1.0, alpha(mist, 0.15 * fog)))
      )
      g.fillRect(0.0, frame.top, w, HEIGHT - frame.top)
    }
    shown.lay(1, fades = true)
    style.near?.invoke(g, spotOf(look, hourOf(shown.to, light, weather, tones)), frame.gust, frame::wave)
    if (weather.rain == 0.0 && weather.snow == 0.0 && !weather.fog && light.night < 0.5) drawGulls(g, w, tones.near, frame::wave)
  }
}
