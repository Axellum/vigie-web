package fr.auxfilsdesidees.vigie.ui.scene.aerial

import fr.auxfilsdesidees.vigie.ui.scene.FOG_TOP
import fr.auxfilsdesidees.vigie.ui.scene.HEIGHT
import fr.auxfilsdesidees.vigie.ui.scene.Hour
import fr.auxfilsdesidees.vigie.ui.scene.Layer
import fr.auxfilsdesidees.vigie.ui.scene.MOUNTAIN
import fr.auxfilsdesidees.vigie.ui.scene.Moment
import fr.auxfilsdesidees.vigie.ui.scene.MountainColours
import fr.auxfilsdesidees.vigie.ui.scene.Room
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import fr.auxfilsdesidees.vigie.ui.scene.Shown
import fr.auxfilsdesidees.vigie.ui.scene.SkyColours
import fr.auxfilsdesidees.vigie.ui.scene.Stage
import fr.auxfilsdesidees.vigie.ui.scene.View
import fr.auxfilsdesidees.vigie.ui.scene.alpha
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.coloursAt
import fr.auxfilsdesidees.vigie.ui.scene.drawFog
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.mix
import fr.auxfilsdesidees.vigie.ui.scene.paintLayer
import fr.auxfilsdesidees.vigie.ui.scene.pixelsOf
import fr.auxfilsdesidees.vigie.ui.scene.place.FromAir
import fr.auxfilsdesidees.vigie.ui.scene.place.Greens
import fr.auxfilsdesidees.vigie.ui.scene.place.Ground
import fr.auxfilsdesidees.vigie.ui.scene.place.LEAVES
import fr.auxfilsdesidees.vigie.ui.scene.place.Lighting
import fr.auxfilsdesidees.vigie.ui.scene.place.Shine
import fr.auxfilsdesidees.vigie.ui.scene.place.Surf
import fr.auxfilsdesidees.vigie.ui.scene.place.Tone
import fr.auxfilsdesidees.vigie.ui.scene.place.Tones
import fr.auxfilsdesidees.vigie.ui.scene.place.TreeInk
import fr.auxfilsdesidees.vigie.ui.scene.place.drawWaves
import fr.auxfilsdesidees.vigie.ui.scene.place.forestOf
import fr.auxfilsdesidees.vigie.ui.scene.place.lightingOf
import fr.auxfilsdesidees.vigie.ui.scene.place.readPanorama
import fr.auxfilsdesidees.vigie.ui.scene.place.tonesOf
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/** The fog over a town, for that of a mountain: its streets still show. */
private const val FOG = 0.8

private val TREES = Greens(dark = ink(0x24513f), mid = ink(0x457a4a), lit = ink(0x8fb25e))

/**
 * Where the snow lies from (m): where the page says so ([asked]), or everywhere as soon as it falls ([falls]). The ground goes white little by little over a
 * hundred metres or so around that height: one below the [lowest] ground is taken well under it, or a harbour would be white by halves.
 */
internal fun snowLine(asked: Double?, falls: Boolean, lowest: Double): Double? {
  val from = asked ?: if (falls) lowest else return null
  return if (from <= lowest) lowest - 200 else from
}

/**
 * A real place seen from the air, on the screen: the ground, then what stands on it, painted once an hour; between the two, its sea or what its water
 * gives back, and its boats; before them, those who walk there and the birds, painted again in each frame. [lat], [lon]: the place whose sky is over it, when it
 * was chosen for another one.
 */
internal class AerialStage(private val style: AerialStyle, file: ByteArray, private val lat: Double? = null, private val lon: Double? = null) : Stage {
  private val m = readPanorama(file)
  private val surf = if (m.sea) Surf(m) else null
  private val trees by lazy { forestOf(m, LEAVES) }
  private val bare = m.lowM

  /** The ground at the size it was last painted at: only its colours change with the hour. */
  @Volatile private var ground: Ground? = null
  @Volatile private var closed = false

  override val seed = style.seed

  /** It depends on the room the picture has: known once an hour was painted. */
  @Volatile override var view = viewIn(m.width, covered = false)
    private set

  /** How far a picture [w] wide looks to the right: never past the edge of what is drawn. */
  private fun asideIn(w: Double) = clamp((m.width - w) / 2, 0.0, style.aside)

  private fun downIn(room: Room) = if (room.sky > 0) style.down else 0.0

  private fun viewIn(w: Double, covered: Boolean): View {
    val down = if (covered) style.down else 0.0
    return View(
      lat ?: m.lat,
      lon ?: m.lon,
      m.azimuth + asideIn(w) / m.pxPerDeg,
      m.pxPerDeg,
      horizon = down + if (m.sea) m.eyeY + 4 else m.eyeY - 20,
      altitude = { down + m.seenAt(it) },
      // The sky over the sea is higher than the drawing: the sun goes up fast near the horizon, and never out of it.
      up = { down + if (m.sea) m.eyeY - 1 - (m.eyeY - 12) * (1 - exp(-max(-1.0, it) / 20)) else m.eyeY - it * m.pxPerDeg },
    )
  }

  override fun colours(moment: Moment) = coloursAt(MOUNTAIN, moment)

  /** One at a time: an hour chosen while it is made ready waits for that one. */
  @Synchronized
  private fun groundIn(width: Int, height: Int, aside: Double): Ground =
    ground?.takeIf { it.width == width && it.height == height && it.aside == aside }
      ?: Ground.of(m, width, height, FromAir(style.air, style.crags), aside).also { if (!closed) ground = it }

  override fun ready(width: Int, height: Int, room: Room) {
    val scale = height / room.height
    groundIn(width, pixelsOf(HEIGHT, scale), asideIn(width / scale))
    trees
  }

  private fun snowFromM(ask: SceneAsk): Double? = snowLine(ask.snowFromM, ask.weather.snow > 0, bare)

  private fun hourOf(moment: Moment, c: MountainColours, sky: SkyColours, tones: Tones, light: Lighting): AerialHour {
    val (day, night, _, grey) = moment.light
    val rockShade = tones[Tone.RockShade]
    val far = tones[Tone.Far]
    val white = light.snowFromM != null && light.snowFromM < bare + 300
    val shade = mix(style.buildings.shade, rockShade, 1 - day)
    return AerialHour(
      right = light.right,
      sun = light.sun * if (light.sunAboveM != 0.0) 0.45 else 1.0,
      open = light.sun,
      night = night,
      dusk = (1 - day) * (1 - night),
      grey = grey,
      wet = moment.weather.rain > 0.1 || moment.weather.snow > 0.1,
      shade = shade,
      warm = mix(ink(0xfff1d2), sky.glow, 1 - day),
      dim = clamp(0.72 * night + 0.14 * (1 - day) * (1 - night) + 0.12 * grey),
      dark = mix(c.dark, rockShade, 0.4),
      ground = mix(if (white) tones[Tone.SnowDeep] else tones[Tone.WoodShade], far, 0.1),
      window = sky.window,
      haze = mix(mix(far, shade, 0.18), sky.horizon, 0.12),
      reach = style.air * (1 - 0.6 * grey),
      horizon = sky.horizon,
      zenith = sky.top,
      white = white,
      snowLit = tones[Tone.SnowLit],
      snowHalf = tones[Tone.SnowHalf],
      snowShade = tones[Tone.SnowShade],
      rocks = intArrayOf(rockShade, tones[Tone.RockLit]),
      leaves = intArrayOf(mix(tones[Tone.WoodShade], tones[Tone.GrassShade], 0.5), mix(tones[Tone.WoodLit], tones[Tone.GrassLit], 0.6)),
      off = 1 - day * (1 - grey),
    )
  }

  private fun woodOf(moment: Moment, tones: Tones, light: Lighting, h: AerialHour): TreeInk {
    val (day, _, _, grey) = moment.light
    fun wood(own: Int, base: Int) = mix(base, own, day * (1 - 0.6 * grey))
    val woodShade = tones[Tone.WoodShade]
    val woodLit = tones[Tone.WoodLit]
    return TreeInk(
      dark = wood(TREES.dark, woodShade),
      mid = wood(TREES.mid, mix(woodShade, woodLit, 0.45)),
      lit = wood(TREES.lit, mix(woodLit, tones[Tone.GrassLit], 0.25)),
      trunk = mix(tones[Tone.RockShade], ink(0x6b4a35), 0.6 * day),
      far = tones[Tone.Far],
      shade = woodShade,
      right = h.right,
      sun = light.sun * (0.35 + 0.65 * day),
      fir = !m.sea,
      snow = if (h.white) tones[Tone.SnowHalf] else null,
    )
  }

  /** The ground, what stands on it and, where its water gives something back, what that is. */
  override fun paint(hour: Hour): List<Layer> {
    view = viewIn(hour.w, covered = hour.room.sky > 0)
    val aside = asideIn(hour.w)
    val moment = hour.moment
    val c = MountainColours(hour.colours)
    val tones = tonesOf(c, moment, hour.sky, style.tones)
    val light = lightingOf(m, moment, tones, Shine(m, moment), snowFromM(hour.ask))
    val h = hourOf(moment, c, hour.sky, tones, light)
    val land = groundIn(hour.width, hour.drawn, aside)
    val below = paintLayer(hour.scale, 0.0, 0.0, hour.w, HEIGHT, under = land.coloured(m, light)) {}
    val town = AerialTown(m, style.buildings, trees, h, woodOf(moment, tones, light, h))
    val standing =
      paintLayer(hour.scale, 0.0, 0.0, hour.w, HEIGHT) { g ->
        g.translate(hour.w / 2 - m.width / 2 - aside, 0.0)
        town.draw(g)
      }
    if (style.mirror == 0.0) return listOf(below, standing)
    return listOf(below, standing, reflectionLayer(hour.scale, hour.w, below, standing, land.water(), land.width, h.horizon, h.zenith, m.eyeY))
  }

  override fun draw(shown: Shown) {
    val f = shown.frame
    val g = f.g
    val c = MountainColours(shown.colours)
    val tones = tonesOf(c, f.moment, f.sky, style.tones)
    val h = hourOf(f.moment, c, f.sky, tones, lightingOf(m, f.moment, tones, Shine(m, f.moment), snowFromM(shown.to)))
    val left = f.w / 2 - m.width / 2 - asideIn(f.w)
    fun movers(water: Boolean) {
      g.save()
      g.translate(left, 0.0)
      drawMovers(g, m, f.seconds, h, water)
      g.restore()
    }
    g.save()
    g.translate(0.0, downIn(f.room))
    shown.lay(0)
    if (surf != null) drawWaves(shown, m, surf, tones, left)
    if (style.mirror > 0) {
      val much = style.mirror * (1 - 0.35 * f.moment.light.grey)
      shown.each(2) { layer, share -> g.ripple(layer, much * share) { ripple(it, f.seconds, f.gust) } }
    }
    movers(water = true)
    shown.lay(1, fades = true)
    movers(water = false)
    drawBirds(g, f.w, f.seconds, h, m.sea, m.eyeY)
    g.restore()
    val fog = FOG * lerp(if (shown.from.weather.fog) 1.0 else 0.0, if (shown.to.weather.fog) 1.0 else 0.0, shown.share)
    if (fog > 0) {
      g.fillStyle(alpha(c.mist, FOG_TOP * fog))
      if (f.top < 0) g.fillRect(0.0, f.top, f.w, 0.0 - f.top)
      drawFog(g, f.w, c.mist, fog)
    }
  }

  /** How far aside the water sends what it gives back at a height of the drawing: little far away, more near the eye and in the wind. */
  private fun ripple(y: Double, seconds: Double, gust: Double): Double {
    val near = clamp((y - m.eyeY) / (HEIGHT - m.eyeY))
    return (sin(y * (2.1 - 1.3 * near) + seconds * 1.6) + 0.5 * sin(y * 0.7 - seconds * 0.9)) * (0.12 + 0.95 * near) * (1 + gust)
  }

  override fun close() {
    closed = true
    ground = null
    m.close()
  }
}
