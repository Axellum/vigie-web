package fr.auxfilsdesidees.vigie.ui.scene.place

import fr.auxfilsdesidees.vigie.ui.scene.CLOUD_FOOT
import fr.auxfilsdesidees.vigie.ui.scene.FOG_TOP
import fr.auxfilsdesidees.vigie.ui.scene.HEIGHT
import fr.auxfilsdesidees.vigie.ui.scene.Hour
import fr.auxfilsdesidees.vigie.ui.scene.Layer
import fr.auxfilsdesidees.vigie.ui.scene.MOUNTAIN
import fr.auxfilsdesidees.vigie.ui.scene.Moment
import fr.auxfilsdesidees.vigie.ui.scene.MountainColours
import fr.auxfilsdesidees.vigie.ui.scene.Room
import fr.auxfilsdesidees.vigie.ui.scene.Shown
import fr.auxfilsdesidees.vigie.ui.scene.Stage
import fr.auxfilsdesidees.vigie.ui.scene.View
import fr.auxfilsdesidees.vigie.ui.scene.alpha
import fr.auxfilsdesidees.vigie.ui.scene.coloursAt
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.mix
import fr.auxfilsdesidees.vigie.ui.scene.pixelsOf
import kotlin.math.exp
import kotlin.math.max

/** The sea where nothing says how it is: a ripple. The page says so. */
private const val CALM_M = 0.4
private const val CALM_S = 8.0

/** The sea of a place that comes in and breaks, in a frame; [left]: where its drawing starts in the picture. */
internal fun drawWaves(shown: Shown, m: Panorama, surf: Surf, tones: Tones, left: Double) {
  val f = shown.frame
  val waveM = lerp(shown.from.waveM ?: CALM_M, shown.to.waveM ?: CALM_M, shown.share)
  val periodS = lerp(shown.from.periodS ?: CALM_S, shown.to.periodS ?: CALM_S, shown.share)
  val shine = Shine(m, f.moment)
  f.g.save()
  f.g.translate(left, 0.0)
  surf.draw(f.g, SurfHour(waveM, shown.waves.at(f.seconds, periodS), f.seconds, tones[Tone.Foam], mix(tones[Tone.SeaShallow], tones[Tone.Foam], 0.45), tones[Tone.Glint], shine.x, shine.much))
  f.g.restore()
}

/**
 * A real place on the screen (the site's `place/stage.ts`): the ground and what stands on it, painted once an hour; between the two, the
 * sea that comes in and breaks, painted again in each frame. [lat], [lon]: the place whose sky is over a landscape of its region.
 */
internal class PlaceStage(style: PlaceStyle, file: ByteArray, lat: Double? = null, lon: Double? = null) : Stage {
  private val m = readPanorama(file)
  private val place = OpenPlace(style, m)
  private val surf = Surf(m)

  override val seed = style.seed
  override val view =
    View(
      lat ?: m.lat,
      lon ?: m.lon,
      m.azimuth,
      m.pxPerDeg,
      horizon = if (m.sea) m.eyeY + 4 else m.eyeY - 20,
      // From high up, the crests are seen under the horizon: the clouds go down to the lowest of them.
      cloudFoot = if (m.sea) m.eyeY + 4 + CLOUD_FOOT else max(m.eyeY - 20 + CLOUD_FOOT, m.skylineFoot() + 2),
      altitude = m::seenAt,
      // The sky over a beach is higher than the drawing: the sun goes up fast near the horizon, and never out of it.
      up = { if (m.sea) m.eyeY - 1 - (m.eyeY - 12) * (1 - exp(-max(-1.0, it) / 20)) else m.eyeY - it * m.pxPerDeg },
    )

  override fun colours(moment: Moment) = coloursAt(MOUNTAIN, moment)

  override fun paint(hour: Hour): List<Layer> = place.paint(hour)

  override fun ready(width: Int, height: Int, room: Room) = place.ready(width, pixelsOf(HEIGHT, height / room.height))

  override fun draw(shown: Shown) {
    val f = shown.frame
    val g = f.g
    val colours = MountainColours(shown.colours)
    val fog = lerp(if (shown.from.weather.fog) 1.0 else 0.0, if (shown.to.weather.fog) 1.0 else 0.0, shown.share)
    // The fog is painted with the place: over it, the sky a cover has more of is veiled as much.
    if (fog > 0 && f.top < 0) {
      g.fillStyle(alpha(colours.mist, FOG_TOP * fog))
      g.fillRect(0.0, f.top, f.w, 0.0 - f.top)
    }
    shown.lay(0)
    if (!m.sea) return
    drawWaves(shown, m, surf, place.tones(colours, f.moment, f.sky), left = f.w / 2 - m.width / 2)
    shown.lay(1, fades = true)
  }

  override fun close() = place.close()
}
