package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.exp
import kotlin.math.max

/** The sea where nothing says how it is: a ripple. The page says so. */
private const val CALM_M = 0.3
private const val CALM_S = 7.0

/**
 * A beach on the screen (the site's `beachStage.ts`): the sea that comes in and breaks, painted again in each frame; the land and
 * what stands on the sand, painted once an hour; the gulls and the flash of the lighthouses over them.
 */
internal class BeachStage(private val coast: Coast, private val style: BeachStyle, override val seed: Int) : Stage {
  // The sky over a beach is higher than the drawing: the sun goes up fast near the horizon, and never out of it.
  override val view = View(coast.lat, coast.lon, coast.azimuth, PX_PER_DEG, HORIZON) { HORIZON - 1 - 205 * (1 - exp(-max(-1.0, it) / 23)) }

  private class At(val look: Look, val towers: List<Tower>)

  /** The beach at the width it was last drawn at: read by the painting and by the screen, each on its thread. */
  @Volatile private var at: At? = null

  /** How many waves have come since the scene opened, and when the last frame was: their period may change, they never jump. */
  private var turn = 0.35
  private var last = 0.0

  private fun at(w: Double): At = at?.takeIf { it.look.w == w } ?: Look(coast, w).let { At(it, towersOf(coast, it)) }.also { at = it }

  override fun colours(moment: Moment) = coloursAt(COAST, moment)

  override fun paint(hour: Hour): List<Layer> {
    val at = at(hour.w)
    val look = at.look
    val light = hour.moment.light
    val weather = hour.moment.weather
    val tones = Tones(coast, hour.sky, CoastColours(hour.colours), light)
    val h = LandHour(light, weather, tones)
    val land =
      paintLayer(hour.scale, 0.0, 0.0, hour.w, HEIGHT) { g ->
        drawLand(g, coast, look, style.landmarks, h)
        drawTowers(g, at.towers, h)
        drawSand(g, look, tones, light, style.ground)
      }
    // What stands on the sand, under which the last of the waves runs.
    val front =
      paintLayer(hour.scale, 0.0, 0.0, hour.w, HEIGHT) { g ->
        // Nobody walks there in the dead of night or under a storm.
        if (style.walkerAt != null && light.night < 0.9 && !weather.storm) drawWalker(g, look, coast, tones, style.walkerAt)
        style.onSand?.invoke(
          g,
          SandSpot(
            look,
            tones,
            perM = { y -> (y - HORIZON) / coast.eyeM },
            tint = { rgb, share -> mix(mix(tones.sand, tones.near, 0.25), ink(rgb), share * (0.2 + 0.8 * (1 - light.night)) * (1 - 0.4 * light.grey)) },
          ),
        )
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
    val at = at(w)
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
    drawSwell(g, at.look, sea)
    shown.lay(0, fades = true)
    drawBackwash(g, at.look, sea)
    val fog = lerp(if (shown.from.weather.fog) 1.0 else 0.0, if (shown.to.weather.fog) 1.0 else 0.0, shown.share)
    if (fog > 0) {
      // Thickest on the horizon, thin at one's feet.
      val mist = tones.mist
      g.fillStyle(
        fall(60.0, HEIGHT, Stop(0.0, alpha(mist, 0.5 * fog)), Stop(0.42, alpha(mist, 0.92 * fog)), Stop(0.6, alpha(mist, 0.8 * fog)), Stop(1.0, alpha(mist, 0.15 * fog)))
      )
      g.fillRect(0.0, 0.0, w, HEIGHT)
    }
    drawLamps(g, at.towers, LandHour(light, weather, tones)) { clamp(1.6 * frame.wave(2, it) - 0.6) }
    shown.lay(1, fades = true)
    if (weather.rain == 0.0 && weather.snow == 0.0 && !weather.fog && light.night < 0.5) drawGulls(g, w, tones.near, frame::wave)
  }
}
