package fr.auxfilsdesidees.vigie.ui.scene

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** The top of what the village covers, in points. */
private const val VILLAGE_TOP = 240.0

/** The lowest height of the drawing snow turns to rain at: its last flakes stop where the village starts. */
private const val TURN_LOWEST = VILLAGE_TOP - TURN

/** The light keeps its real side; when the sun faces the eye it is drawn aside, so that the faces can still be told apart. */
internal fun lampOf(m: Mountain, moment: Moment): Position {
  if (moment.light.night > 0.5) return Position(m.azimuth - 95, 30.0)
  val off = turnFrom(m.azimuth, moment.sun.azimuth)
  val aside = if (abs(off) < 100) (if (off < 0) -1 else 1) * min(100.0, 30 + abs(off) * 1.35) else off
  return Position(m.azimuth + aside, max(moment.sun.height, 20.0))
}

internal fun lightingOf(m: Mountain, moment: Moment, colours: MountainColours, snowFromM: Double?): Lighting {
  val night = moment.light.night
  val grey = moment.light.grey
  val h = moment.sun.height
  return Lighting(
    colours = colours,
    lamp = lampOf(m, moment),
    shade = 0.48 + 0.2 * grey,
    // At sunrise and sunset the light only reaches the tops.
    sunAboveM = if (night <= 0.5 && h < 7) lerp(m.highM - 40, m.lowM - 100, clamp((h + 1.5) / 7.5).pow(0.7)) else 0.0,
    snowFromM = snowFromM,
    mist = (0.75 + 0.25 * grey) * (if (moment.weather.fog) 1.6 else 1.0),
    haze = 0.55 + 0.35 * grey,
  )
}

/** Whether the trees are in leaf: from mid-April to the end of October; [t]: the time there, in seconds. */
internal fun leaves(t: Long): Boolean = LocalDate.ofEpochDay(Math.floorDiv(t, 86_400L)).let { it.monthValue * 100 + it.dayOfMonth in 415..1031 }

/**
 * A mountain made up on the screen (the site's `mountainStage.ts`): its relief lit, and its foreground ([front]), under the sky of the place it
 * stands for. [footM]: the altitude of its foot.
 */
internal class MountainStage(private val mountain: Mountain, private val front: FrontStyle, override val seed: Int, private val footM: Double, lat: Double, lon: Double) : Stage {
  private val seen by lazy { AltitudesSeen(mountain) }

  override val view =
    View(
      lat,
      lon,
      mountain.azimuth,
      mountain.pxPerDeg,
      horizon = EYE_Y - 20,
      // However low the snow comes, what falls on the valley is what the page says falls there.
      altitude = { min(TURN_LOWEST, EYE_Y - seen.at(it) * mountain.pxPerDeg) },
      up = { EYE_Y - it * mountain.pxPerDeg },
    )

  /** The shape of the view at the size it was last painted at: only its colours change with the hour. About 12 MB. */
  @Volatile private var shape: Shape? = null
  @Volatile private var closed = false

  override fun colours(moment: Moment) = coloursAt(MOUNTAIN, moment)

  override fun paint(hour: Hour): List<Layer> {
    val m = mountain
    val moment = hour.moment
    val hills = MountainColours(hour.colours)
    val snowFromM = hour.ask.snowFromM
    val fog = moment.weather.fog
    val shape = shape?.takeIf { it.width == hour.width && it.height == hour.drawn } ?: shapeOf(m, hour.width, hour.drawn).also { if (!closed) shape = it }
    val pixels = colourShape(m, shape, lightingOf(m, moment, hills, snowFromM))
    val relief = paintLayer(hour.scale, 0.0, 0.0, hour.w, HEIGHT, under = pixels) { g -> if (fog) drawFog(g, hour.w, hills.mist, 1.0) }
    val side = if (turnFrom(m.azimuth, lampOf(m, moment).azimuth) > 0) 1 else -1
    val near =
      paintLayer(hour.scale, 0.0, VILLAGE_TOP, hour.w, HEIGHT - VILLAGE_TOP) { g ->
        val h = VillageHour(hour.sky, hills, moment.light, side, snowFromM, leaves(hour.ask.t + hour.ask.offsetS))
        drawFront(g, hour.w, front, h, white = snowFromM != null && snowFromM <= footM + 80)
        if (fog) drawFog(g, hour.w, hills.mist, 0.35, only = true)
      }
    return listOf(relief, near)
  }

  override fun draw(shown: Shown) {
    val f = shown.frame
    val fog = lerp(if (shown.from.weather.fog) 1.0 else 0.0, if (shown.to.weather.fog) 1.0 else 0.0, shown.share)
    // The fog is painted with the relief: over it, the sky a cover has more of is veiled as much.
    if (fog > 0 && f.top < 0) {
      f.g.fillStyle(alpha(MountainColours(shown.colours).mist, FOG_TOP * fog))
      f.g.fillRect(0.0, f.top, f.w, 0.0 - f.top)
    }
    shown.lay(0)
    shown.lay(1)
  }

  override fun close() {
    closed = true
    shape = null
  }
}
