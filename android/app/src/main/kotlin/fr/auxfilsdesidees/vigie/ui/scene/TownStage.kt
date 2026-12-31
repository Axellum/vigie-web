package fr.auxfilsdesidees.vigie.ui.scene

import java.time.LocalDate
import kotlin.math.exp
import kotlin.math.max

/** What a made-up town draws of itself: what never moves, behind its [water] and before it, then what moves, then what stands before that. */
internal interface TownDrawing {
  /** What its clouds start from. */
  val seed: Int

  /** The height its river starts at, which shows what is behind it upside down; null, it has none. */
  val water: Double?
    get() = null

  fun back(g: Pen, h: TownHour)

  fun front(g: Pen, h: TownHour)

  fun moving(g: Pen, h: TownHour, f: Frame)

  /** Whether something stands before what moves ([near]): one more layer to keep. */
  val nearer: Boolean
    get() = false

  fun near(g: Pen, h: TownHour) {}
}

/** The picture of a town [w] wide: it looks south, and the sun crosses the whole of it; lower on a cover, under the words. */
internal fun townView(lat: Double, lon: Double, w: Double, covered: Boolean) =
  View(lat, lon, azimuth = 180.0, pxPerDeg = w / WIDE_DEG, horizon = SKYLINE) { SKYLINE - 8 - (if (covered) SUN_COVERED else SUN_HIGH) * (1 - exp(-max(-4.0, it) / 26)) }

/** The height the sky ends at. */
private const val SKYLINE = 262.0

/** How much of the sky a picture is wide, in degrees: it looks south, and holds the sun from its rise on the left to its set on the right. */
private const val WIDE_DEG = 262.0

/** How high over the skyline the sun may go, in points; less on a cover, whose words are over the top of the sky. */
private const val SUN_HIGH = 205.0
private const val SUN_COVERED = 56.0

/** The river is painted at this share of the size, then drawn larger: so soft that nothing in it is sharp. */
private const val MIRROR_SCALE = 0.35

/** The fog over a town, for that of a mountain. */
private const val FOG = 0.85

/**
 * A made-up town under the sky of a real place: painted once an hour in one layer or two, and what moves over the first. Snow lies on it as soon as the
 * hour asked has some on the ground ([SceneAsk.snowFromM], whatever its altitude: the page knows whether that place has some).
 */
internal class TownStage(private val drawing: TownDrawing, private val lat: Double, private val lon: Double) : Stage {
  override val seed = drawing.seed

  /** The sun crosses the whole picture, however wide it is: known once an hour was painted. */
  @Volatile override var view = townView(lat, lon, 400.0, covered = false)
    private set

  private fun hourOf(w: Double, ask: SceneAsk, moment: Moment, sky: SkyColours, colours: IntArray, room: Room): TownHour {
    val month = LocalDate.ofEpochDay(Math.floorDiv(ask.t + ask.offsetS, 86_400L)).monthValue
    return TownHour(w, sky, MountainColours(colours), moment, Season.of(month), white = ask.snowFromM != null, covered = room.sky > 0)
  }

  override fun colours(moment: Moment) = coloursAt(MOUNTAIN, moment)

  override fun paint(hour: Hour): List<Layer> {
    view = townView(lat, lon, hour.w, covered = hour.room.sky > 0)
    val h = hourOf(hour.w, hour.ask, hour.moment, hour.sky, hour.colours, hour.room)
    fun layer(scale: Double = hour.scale, draw: (Pen) -> Unit) = paintLayer(scale, 0.0, 0.0, hour.w, HEIGHT, draw = draw)
    val water = drawing.water
    val back = if (water == null) null else layer { drawing.back(it, h) }
    val mirror =
      if (water == null || back == null) null
      else
        layer(hour.scale * MIRROR_SCALE) { g ->
          g.translate(0.0, 2 * water)
          g.scale(1.0, -1.0)
          g.lay(back, 1.0)
        }
    // A layer of its own: the light of its lamps would not show over a pale mist, painted straight on it.
    val front = layer { drawing.front(it, h) }
    val town = layer { g ->
      if (water == null || back == null || mirror == null) drawing.back(g, h)
      else {
        g.lay(back, 1.0)
        drawRiver(g, h, water, mirror)
      }
      if (h.weather.fog) drawFog(g, h.w, h.hills.mist, FOG)
      g.lay(front, 1.0)
    }
    return if (drawing.nearer) listOf(town, layer { drawing.near(it, h) }) else listOf(town)
  }

  private fun drawRiver(g: Pen, h: TownHour, y: Double, mirror: Layer) {
    val (sky, hills) = h.sky to h.hills
    g.save()
    g.beginPath()
    g.rect(-5.0, y, h.w + 10, HEIGHT - y)
    g.clip()
    g.fillStyle(fall(y, HEIGHT, Stop(0.0, mix(sky.horizon, hills.forest1, 0.32)), Stop(0.5, mix(sky.middle, hills.forest2, 0.42)), Stop(1.0, mix(sky.top, hills.dark, 0.5))))
    g.fillRect(-5.0, y, h.w + 10, HEIGHT - y)
    g.lay(mirror, 0.5)
    for (i in 0 until 24) {
      g.fillStyle(alpha(if (i % 2 == 1) hills.dark else sky.horizon, 0.055))
      g.fillRect(0.0, y + i * i * 0.13, h.w, 0.5 + i * 0.07)
    }
    g.restore()
  }

  override fun draw(shown: Shown) {
    val f = shown.frame
    val h = hourOf(f.w, shown.to, f.moment, f.sky, shown.colours, f.room)
    val fog = lerp(if (shown.from.weather.fog) 1.0 else 0.0, if (shown.to.weather.fog) 1.0 else 0.0, shown.share)
    // The fog is painted with the town: over it, the sky a cover has more of is veiled as much.
    if (fog > 0 && f.top < 0) {
      f.g.fillStyle(alpha(h.hills.mist, FOG_TOP * FOG * fog))
      f.g.fillRect(0.0, f.top, f.w, 0.0 - f.top)
    }
    // Its outline is not the same in the fog, nor when the leaves fall.
    shown.lay(0, fades = true)
    drawing.moving(f.g, h, f)
    if (drawing.nearer) shown.lay(1, fades = true)
  }
}
