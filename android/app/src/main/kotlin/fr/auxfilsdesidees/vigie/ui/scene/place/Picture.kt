package fr.auxfilsdesidees.vigie.ui.scene.place

import fr.auxfilsdesidees.vigie.ui.scene.COAST
import fr.auxfilsdesidees.vigie.ui.scene.CoastColours
import fr.auxfilsdesidees.vigie.ui.scene.HEIGHT
import fr.auxfilsdesidees.vigie.ui.scene.Hour
import fr.auxfilsdesidees.vigie.ui.scene.Layer
import fr.auxfilsdesidees.vigie.ui.scene.Moment
import fr.auxfilsdesidees.vigie.ui.scene.MountainColours
import fr.auxfilsdesidees.vigie.ui.scene.Pen
import fr.auxfilsdesidees.vigie.ui.scene.SkyColours
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import fr.auxfilsdesidees.vigie.ui.scene.coloursAt
import fr.auxfilsdesidees.vigie.ui.scene.drawFog
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.lerp
import fr.auxfilsdesidees.vigie.ui.scene.mix
import fr.auxfilsdesidees.vigie.ui.scene.moonShown
import fr.auxfilsdesidees.vigie.ui.scene.moonlight
import fr.auxfilsdesidees.vigie.ui.scene.paintLayer
import fr.auxfilsdesidees.vigie.ui.scene.smooth
import fr.auxfilsdesidees.vigie.ui.scene.turnFrom
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.pow

/*
 * A real place at an hour (the site's `place/picture.ts`): the colours of the light and of the place, then what is painted once an hour,
 * the ground and what stands on it.
 */

/** The three greens of the trees of a place, in full day. */
internal class Greens(val dark: Int, val mid: Int, val lit: Int)

/** How a real place is painted. [tones]: the colours it has of its own. [leaf]: what its woods are made of, [NEEDLES] or [LEAVES]. */
internal class PlaceStyle(val seed: Int, val town: TownStyle, val tones: Map<Tone, Int>, val trees: Greens, val leaf: Int = NEEDLES)

/** The colours of a full day, where a place has none of its own. */
private val DAY =
  mapOf(
    Tone.SnowLit to 0xfffdf5,
    Tone.SnowHalf to 0xe4edf7,
    Tone.SnowShade to 0xa3c1e4,
    Tone.SnowDeep to 0x6c93c6,
    Tone.RockLit to 0xf0dcc0,
    Tone.RockShade to 0x64789a,
    Tone.GrassLit to 0xc9cd7e,
    Tone.GrassShade to 0x4f8872,
    Tone.WoodLit to 0x6aa57c,
    Tone.WoodShade to 0x1c4a57,
    Tone.IceLit to 0xf7fafc,
    Tone.IceShade to 0xa4c4e2,
    Tone.WaterLit to 0x7fb9cf,
    Tone.WaterShade to 0x2f6d8e,
    Tone.Far to 0xa5c9e8,
    Tone.Mist to 0xe6f1f6,
    Tone.TownLit to 0xe6dac6,
    Tone.TownShade to 0x8f9bab,
    Tone.SandLit to 0xf8e6bd,
    Tone.SandShade to 0xc9ae86,
    Tone.SeaShallow to 0xa4e0d3,
    Tone.Sea to 0x3fa9bd,
    Tone.SeaDeep to 0x1f6c9c,
    Tone.SeaFar to 0x8fc4dc,
    Tone.Foam to 0xffffff,
    Tone.Glint to 0xfff6d8,
  )

internal fun tonesOf(c: MountainColours, m: Moment, sky: SkyColours, own: Map<Tone, Int>): Tones {
  val sea = CoastColours(coloursAt(COAST, m))
  fun light(tone: Tone): Int =
    when (tone) {
      Tone.SnowLit, Tone.IceLit -> c.snow1
      Tone.SnowHalf -> c.snow2
      Tone.SnowShade, Tone.IceShade -> c.snow3
      Tone.SnowDeep -> c.snow4
      Tone.RockLit -> c.rock1
      Tone.RockShade, Tone.WaterShade, Tone.TownShade -> c.rock2
      Tone.GrassLit -> c.meadow1
      Tone.GrassShade -> c.meadow2
      Tone.WoodLit -> c.forest1
      Tone.WoodShade -> c.forest2
      Tone.WaterLit, Tone.Far -> c.far
      Tone.Mist -> c.mist
      Tone.TownLit -> mix(mix(c.rock1, c.meadow1, 0.3), sea.sand, 0.55)
      Tone.SandLit -> mix(sea.sand, c.snow1, 0.28)
      Tone.SandShade -> sea.sand
      Tone.SeaShallow -> mix(sea.sea, sea.mist, 0.35)
      Tone.Sea -> sea.sea
      Tone.SeaDeep -> sea.seaDeep
      Tone.SeaFar -> mix(sea.sea, sky.horizon, 0.55)
      Tone.Foam -> mix(mix(sea.mist, c.snow1, 0.5), sea.sea, 0.22)
      Tone.Glint -> sky.glow
    }
  // What the place has of its own shows in full day, and still tells a little in every other light.
  val d = m.light.day * (1 - m.light.grey)
  return Tones(
    IntArray(Tone.entries.size) { k ->
      val tone = Tone.entries[k]
      val mine = own[tone]
      if (mine != null) mix(mix(light(tone), mine, 0.16 * (1 - m.light.night)), mine, d) else mix(light(tone), ink(DAY.getValue(tone)), d)
    }
  )
}

/** Where the light stands over the sea: how far from the middle of the view (degrees), where in the drawing (points), and how much of it the water sends back. */
internal class Shine(m: Panorama, moment: Moment) {
  val off: Double
  val x: Double
  val much: Double

  init {
    val light = moment.light
    val night = light.night > 0.5
    val h = moment.sun.height
    off = turnFrom(m.azimuth, if (night) moment.moon.azimuth else moment.sun.azimuth)
    x = m.width / 2 + off * m.pxPerDeg
    much =
      (1 - light.grey) * (if (night) 0.8 * moonShown(moment) * moonlight(moment) else smooth(-3.0, 1.0, h) * (0.35 + 0.65 * smooth(30.0, 5.0, h))) * smooth(75.0, 35.0, abs(off))
  }
}

/** A place read from its file, and what its painting keeps from an hour to the next. */
internal class OpenPlace(private val style: PlaceStyle, val m: Panorama) {
  private val trees by lazy { forestOf(m, style.leaf) }

  /** The ground at the size it was last painted at: only its colours change with the hour. About 20 MB. */
  @Volatile private var ground: Ground? = null
  @Volatile private var closed = false

  fun close() {
    closed = true
    ground = null
    m.close()
  }

  fun tones(colours: MountainColours, moment: Moment, sky: SkyColours): Tones = tonesOf(colours, moment, sky, style.tones)

  /** One at a time: an hour chosen while it is made ready waits for that one. */
  @Synchronized
  private fun groundOf(width: Int, height: Int): Ground =
    ground?.takeIf { it.width == width && it.height == height } ?: Ground.of(m, width, height).also { if (!closed) ground = it }

  fun ready(width: Int, height: Int) {
    groundOf(width, height)
    trees
  }

  /** The layers of an hour: the ground, then what stands on it. The sea moves between the two; a mountain has only one, with both. */
  fun paint(hour: Hour): List<Layer> {
    val moment = hour.moment
    val c = MountainColours(hour.colours)
    val shine = Shine(m, moment)
    val tones = tones(c, moment, hour.sky)
    val snowFromM = hour.ask.snowFromM
    val light = lightingOf(m, moment, tones, shine, snowFromM)
    val pixels = groundOf(hour.width, hour.drawn).coloured(m, light)
    val standing = { g: Pen ->
      g.save()
      g.translate(hour.w / 2 - m.width / 2, 0.0)
      stand(g, hour, c, tones, light, white = snowFromM != null && snowFromM <= m.villageM + 80)
      g.restore()
      if (moment.weather.fog) drawFog(g, hour.w, c.mist, 1.0)
    }
    if (!m.sea) return listOf(paintLayer(hour.scale, 0.0, 0.0, hour.w, HEIGHT, under = pixels, draw = standing))
    return listOf(paintLayer(hour.scale, 0.0, 0.0, hour.w, HEIGHT, under = pixels) {}, paintLayer(hour.scale, 0.0, 0.0, hour.w, HEIGHT, draw = standing))
  }

  /** What stands on the ground, whose roofs and near trees are under the snow when [white]. */
  private fun stand(g: Pen, hour: Hour, c: MountainColours, tones: Tones, light: Lighting, white: Boolean) {
    val moment = hour.moment
    val weather = moment.weather
    val (day, night, _, grey) = moment.light
    val far = tones[Tone.Far]
    val rockShade = tones[Tone.RockShade]
    val woodShade = tones[Tone.WoodShade]
    val right = light.right
    val lamp = if (night > 0.5) hour.sky.window else null
    fun tint(k: Int) = mix(mix(k, tones[Tone.TownShade], 0.5 * (1 - day) + 0.25 * grey), c.dark, 0.6 * night)
    fun wood(own: Int, base: Int) = mix(base, own, day * (1 - 0.6 * grey))
    drawCables(g, m.cables, mix(rockShade, c.dark, 0.6), mix(far, rockShade, 0.45))
    drawTown(
      g,
      m.houses,
      trees,
      style.town,
      TownHour(
        right = right,
        sun = light.sun * (if (light.sunAboveM != 0.0) 0.45 else 1.0),
        night = night,
        ground = mix(if (white) tones[Tone.SnowDeep] else woodShade, far, 0.1),
        shade = mix(style.town.shade, rockShade, 1 - day),
        stone = style.town.stone,
        warm = mix(ink(0xfff1d2), hour.sky.glow, 1 - day),
        dusk = (1 - day) * (1 - night),
        dim = clamp(0.72 * night + 0.14 * (1 - day) * (1 - night) + 0.12 * grey),
        window = hour.sky.window,
        dark = mix(c.dark, rockShade, 0.4),
        far = far,
        white = white,
        snowLit = tones[Tone.SnowLit],
        snowShade = tones[Tone.SnowShade],
      ),
      TreeInk(
        dark = wood(style.trees.dark, woodShade),
        mid = wood(style.trees.mid, mix(woodShade, tones[Tone.WoodLit], 0.45)),
        lit = wood(style.trees.lit, mix(tones[Tone.WoodLit], tones[Tone.GrassLit], 0.25)),
        trunk = mix(rockShade, ink(0x6b4a35), 0.6 * day),
        far = far,
        shade = woodShade,
        right = right,
        sun = light.sun * (0.35 + 0.65 * day),
        fir = !m.sea,
        snow = if (white) tones[Tone.SnowHalf] else null,
      ),
    )
    if (!m.sea) {
      val slope = SlopeInk(tones[Tone.RockLit], if (white) tones[Tone.SnowDeep] else rockShade, tones[Tone.SnowShade], tones[Tone.GrassShade], tones[Tone.GrassLit])
      drawSlope(g, m, white, right, busy = day > 0.35 && !weather.storm, slope, ::tint)
      return
    }
    drawMarks(g, m, right, ::tint, MarkInk(tones[Tone.RockLit], rockShade, far, mix(tones[Tone.Sea], far, 0.35)), lamp)
    drawPiers(g, m, ::tint, tones[Tone.SeaDeep], lamp)
    drawBoats(g, m, ::tint, tones[Tone.SeaDeep], lamp)
    if (day > 0.4 && weather.rain == 0.0) {
      val shade = mix(tones[Tone.SandShade], woodShade, 0.3)
      val month = LocalDate.ofEpochDay(Math.floorDiv(hour.ask.t + hour.ask.offsetS, 86_400L)).monthValue
      if (month in 6..9) drawSpots(g, m, right, shade, ::tint)
      drawCarts(g, m, right, shade, ::tint)
    }
  }
}

internal fun lightingOf(m: Panorama, moment: Moment, tones: Tones, shine: Shine, snowFromM: Double?): Lighting {
  val night = moment.light.night
  val grey = moment.light.grey
  val h = moment.sun.height
  // Lit from behind, the picture keeps a side: the shadows then lie towards the eye.
  val from = if (abs(shine.off) > 90) (if (shine.off > 0) 180 else -180) - shine.off else shine.off
  return Lighting(
    tones = tones,
    right = 0.08 + 0.84 * smooth(-7.0, 7.0, from),
    sun = if (night > 0.5) 0.85 else 1 - 0.72 * grey,
    // At sunrise and sunset the light only reaches the tops.
    sunAboveM = if (!m.sea && night <= 0.5 && h < 7) lerp(m.highM - 40, m.lowM - 100, clamp((h + 1.5) / 7.5).pow(0.7)) else 0.0,
    snowFromM = snowFromM,
    haze = 0.62 + 0.3 * grey,
    mist = if (m.sea) 0.0 else 0.35 + 0.35 * grey + (if (moment.weather.fog) 0.8 else 0.0),
    shineX = shine.x,
    shine = shine.much,
  )
}
