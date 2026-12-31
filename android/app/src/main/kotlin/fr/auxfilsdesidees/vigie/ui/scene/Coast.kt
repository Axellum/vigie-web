package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * The land of a beach as it is seen from its sand (the site's `coast.ts`): silhouettes worked out beforehand from the relief, the
 * roofs and the trees, one file per beach (`assets/scene/`), from the horizon to the feet. Here they become a picture: what is far
 * goes pale in the mist, what is near keeps its colours. Heights and widths in the points of the scene (400 high).
 */

/** Where the sea meets the sky, in points. */
internal const val HORIZON = 218.0

internal const val PX_PER_DEG = 7.6

/** How much the ground under the horizon is stretched: a beach is flat, and its foreground must read. */
private const val BELOW = 1.5

/** Degrees in a radian: an angle from a height over a distance. */
internal const val DEG = 57.3

/** What a stretch of a silhouette is, as the land cover names it. */
private object Kind {
  const val GROUND = 0
  const val BUILDING = 1
  const val BARE = 2
  const val SAND = 3
  const val WATER = 4
  const val CONIFER = 5
  const val LEAFY = 6
  const val SHRUB = 7
  const val GRASS = 8
  const val GREEN = 9
  const val ROCK = 10
}

/** A stretch of a silhouette: its first column, its kind and its height (m). */
internal class Stretch(val from: Int, val kind: Int, val heightM: Double)

/**
 * A silhouette: its first column; its top and its base for each column (`unit` in a degree, above the horizon, or tenths of it); its stretches; where
 * its rock starts under the grass, if it has some; its distance (m), every 16 columns.
 */
internal class Outline(val first: Int, val top: DoubleArray, val base: DoubleArray, val stretches: List<Stretch>, val rock: List<Double?>?, val metres: DoubleArray)

/** The silhouettes between two distances (m). */
internal class Band(val fromM: Double, val toM: Double, val outlines: List<Outline>)

/** A lighthouse: where it stands, how far (m), and the altitude of its light (m; -1000 when it is not known). */
internal class Lighthouse(val azimuth: Double, val metres: Double, val lightM: Double)

/** What the file of a beach holds. */
internal class Coast(
  val lat: Double,
  val lon: Double,
  /** Shut in by cliffs: no open horizon, and its rock comes down to the water. */
  val cove: Boolean,
  /** The height of the eye above the sea (m). */
  val eyeM: Double,
  /** Where the middle of the drawing looks (degrees from the north). */
  val azimuth: Double,
  /** How much the heights are stretched, close to and far away: the eye makes more of a far mountain than a photo does. */
  val stretchNear: Double,
  val stretchFar: Double,
  /** The mean colour of its sand; of its rock and its water where it is worth telling. */
  val sand: Int?,
  val rock: Int?,
  val water: Int?,
  /** The azimuth of the first column, and the degrees from one to the next. */
  val first: Double,
  val step: Double,
  val unit: Double,
  /** For each column, the height of the edge of the land in front, and whether it is water that stands there. */
  val edge: IntArray,
  val wet: String,
  /** Metres east and north of the point of the beach, where the eye stands. */
  val originEast: Double,
  val originNorth: Double,
  val lights: List<Lighthouse>,
  /** From the nearest to the farthest. */
  val bands: List<Band>,
)

/** Reads the file of a beach, once unzipped; [style] has colours truer than the mean ones of the file. */
internal fun readCoast(file: ByteArray, style: BeachStyle, turn: Double = 0.0): Coast {
  val o = Json.parseToJsonElement(file.decodeToString()).jsonObject
  fun JsonElement.numbers() = jsonArray.map { it.jsonPrimitive.double }
  fun JsonElement.ints() = jsonArray.let { a -> IntArray(a.size) { a[it].jsonPrimitive.int } }
  fun number(key: String) = o.getValue(key).jsonPrimitive.double
  fun colour(key: String) = o[key]?.jsonPrimitive?.content?.let { ink(it.removePrefix("#").toInt(16)) }
  val (stretchNear, stretchFar) = o.getValue("stretch").numbers()
  val (east, north) = o.getValue("origin").numbers()
  return Coast(
    lat = number("lat"),
    lon = number("lon"),
    cove = o.getValue("cove").jsonPrimitive.boolean,
    eyeM = number("eyeM"),
    azimuth = number("azimuth") + turn,
    stretchNear = stretchNear,
    stretchFar = stretchFar,
    sand = style.sand ?: colour("sand"),
    rock = style.rock ?: colour("rock"),
    water = style.water ?: colour("water"),
    first = number("first"),
    step = number("step"),
    unit = number("unit"),
    edge = o.getValue("edge").ints(),
    wet = o.getValue("wet").jsonPrimitive.content,
    originEast = east,
    originNorth = north,
    lights = o.getValue("lights").jsonArray.map { light -> light.numbers().let { (azimuth, metres, lightM) -> Lighthouse(azimuth, metres, lightM) } },
    bands =
      o.getValue("bands").jsonArray.map { band ->
        val (from, to, outlines) = band.jsonArray
        Band(
          from.jsonPrimitive.double,
          to.jsonPrimitive.double,
          outlines.jsonArray.map { outline ->
            val a = outline.jsonArray
            Outline(
              first = a[0].jsonPrimitive.int,
              top = a[1].numbers().toDoubleArray(),
              base = a[2].numbers().toDoubleArray(),
              // A land of no kind, far off, is bare ground: it has the tone of the distance alone.
              stretches = a[3].jsonArray.map { s -> s.jsonArray.let { (first, kind, heightM) -> Stretch(first.jsonPrimitive.int, kind.jsonPrimitive.intOrNull ?: Kind.GROUND, heightM.jsonPrimitive.double) } },
              rock = (a[4] as? JsonArray)?.map { if (it is JsonNull) null else it.jsonPrimitive.double },
              metres = a[5].numbers().toDoubleArray(),
            )
          },
        )
      },
  )
}

/** Columns of the shore, one every 4 points, a little past both sides. */
private const val SHORE_STEP = 4
private const val SHORE_X = -10

/** The picture of a beach at a width: where a direction and an angle fall, and the line of its shore. */
internal class Look(private val c: Coast, val w: Double) {
  private val edgeY: DoubleArray
  private val edgeWet: BooleanArray

  init {
    val columns =
      IntArray(ceil(w / SHORE_STEP).toInt() + 6) { ((azimuthAt((SHORE_X + it * SHORE_STEP).toDouble()) - c.first) / c.step).roundToInt().coerceIn(0, c.edge.size - 1) }
    edgeY = DoubleArray(columns.size) { y(c.edge[columns[it]] / c.unit, c.stretchNear) }
    edgeWet = BooleanArray(columns.size) { c.wet[columns[it]] == '1' }
  }

  private val near = softened(4)
  private val wide = softened(16)

  fun x(azimuth: Double): Double = w / 2 + turnFrom(c.azimuth, azimuth) * PX_PER_DEG

  fun azimuthAt(x: Double): Double = c.azimuth + (x - w / 2) / PX_PER_DEG

  /** The height in the drawing of an angle above the horizon (degrees), stretched. */
  fun y(angle: Double, stretch: Double): Double = HORIZON - angle * PX_PER_DEG * (if (angle < 0) BELOW else stretch)

  fun stretch(metres: Double): Double = if (metres < 2000) c.stretchNear else lerp(c.stretchNear, c.stretchFar, clamp(log10(metres / 2000) / 0.9))

  /** The edge of the land in front, and a softer line the waves follow. */
  fun shore(x: Double): Double = along(near, x)

  fun swell(x: Double): Double = along(wide, x)

  fun wet(x: Double): Boolean = edgeWet[((x - SHORE_X) / SHORE_STEP).roundToInt().coerceIn(0, edgeWet.size - 1)]

  private fun softened(reach: Int) =
    DoubleArray(edgeY.size) { i ->
      var sum = 0.0
      var weight = 0.0
      for (k in -reach..reach) {
        if (i + k !in edgeY.indices) continue
        val share = 1 - abs(k) / (reach + 1.0)
        sum += edgeY[i + k] * share
        weight += share
      }
      sum / weight
    }

  private fun along(line: DoubleArray, x: Double): Double {
    val u = clamp((x - SHORE_X) / SHORE_STEP, 0.0, line.size - 1.001)
    val i = floor(u).toInt()
    return lerp(line[i], line[i + 1], u - i)
  }
}

/** The colours of a beach at a moment: those of the light, with its own sand and its own water. */
internal class Tones(c: Coast, sky: SkyColours, coast: CoastColours, light: Light) {
  val far = coast.far
  val near = coast.near
  val mist = coast.mist
  val seaDeep = coast.seaDeep
  val sand = coast.sand
  val horizon = sky.horizon
  val middle = sky.middle
  val window = sky.window

  /** The light of the sun or of the moon on the water. */
  val light = sky.glow

  /** The colour of its water, how much of it the near sea takes, and the waves. */
  val own = c.water
  val ownShare = light.day * (1 - light.grey)
  val sea = if (c.water != null) mix(coast.sea, c.water, 0.6 * ownShare) else coast.sea

  /** The sand far off, before the light of its own beach is put in it. */
  val beach = if (c.sand != null) mix(coast.sand, c.sand, 0.45 * (1 - light.night) * (1 - 0.6 * light.grey)) else coast.sand
}

/** How much the lamps are lit. */
internal fun litOf(l: Light): Double = maxOf(l.night, l.gold * 0.75, l.grey * 0.6)

/** 1 at one's feet, 0 on the horizon. */
internal fun closeness(metres: Double): Double = clamp(1 - log10(metres / 60) / 3.1).pow(1.3)

/** What a landmark needs to be drawn at its place. */
internal class Spot(
  val x: Double,
  /** Points in a metre: across, then up. */
  val perM: Double,
  val perMUp: Double,
  /** The height in the drawing of an altitude (m). */
  val y: (Double) -> Double,
  /** A colour of its own seen through the air there and in the light of the moment: the colour (`0xrrggbb`), then how much of it shows. */
  val tint: (Int, Double) -> Int,
  /** What stands there without a colour of its own. */
  val tone: Int,
  val tones: Tones,
  /** How much the lamps are lit. */
  val lit: Double,
  /** The top of the land that stands at its distance, where it stands; null when there is none. */
  val crest: () -> Double?,
)

/** Where a landmark stands. */
internal sealed interface Place {
  /** In metres east and north of the beach. */
  class Metres(val east: Double, val north: Double) : Place

  class Toward(val azimuth: Double, val metres: Double) : Place

  /** At a lighthouse of the file. */
  class Light(val index: Int) : Place
}

/**
 * A landmark drawn by hand. [before]: in front of what stands farther than this (m), when it is not its own distance. [away]: gone in
 * this weather, at night: a sail.
 */
internal class Landmark(val at: Place, val before: Double? = null, val away: (LandHour) -> Boolean = { false }, val draw: (Pen, Spot) -> Unit)

/** [month]: 1 to 12, nobody opens a parasol in December. */
internal class LandHour(val light: Light, val weather: SceneWeather, val month: Int, val tones: Tones)

private val ROCK = ink(0xcbbfa8)

/** The colour of each kind, and how much of it shows over the plain tone of its distance. */
private fun coloursOf(c: Coast, t: Tones): List<Pair<Int, Double>?> =
  listOf(
    null,
    ink(0xfbf1df) to 0.82,
    ink(0xd9d2c4) to 0.3,
    t.beach to 0.9,
    null,
    ink(0x2f6b4a) to 0.22,
    ink(0x4d8a4a) to 0.26,
    ink(0x8a9a4a) to 0.28,
    ink(0x8fb060) to 0.3,
    ink(0xa2a783) to 0.34,
    (c.rock ?: ROCK) to 0.8,
  )

/** How far one sees (m): the fog, the snow, the rain and a low sky take the far mountains away. */
private fun sightOf(w: SceneWeather): Double =
  when {
    w.fog -> 1500.0
    w.snow > 0 -> 3500.0
    w.rain > 0 -> lerp(16_000.0, 5000.0, clamp(w.rain / 6))
    else -> if (w.cloud > 0.7) 60_000.0 else 1e9
  }

/** The land, from the farthest to the nearest, with its landmarks between them. */
internal fun drawLand(g: Pen, c: Coast, look: Look, style: BeachStyle, h: LandHour) = LandDrawing(g, c, look, style, h).draw()

/** The top of the land that stands at a distance, in a direction: its height in the drawing; null when there is none. */
internal fun crestAt(c: Coast, look: Look, azimuth: Double, metres: Double): Double? {
  val column = ((look.azimuthAt(look.x(azimuth)) - c.first) / c.step).roundToInt()
  return c.bands
    .filter { metres >= it.fromM && metres < it.toM }
    .flatMap { band -> band.outlines.mapNotNull { o -> o.top.getOrNull(column - o.first)?.let { look.y(it / c.unit, look.stretch(band.fromM)) } } }
    .minOrNull()
}

private class LandDrawing(val g: Pen, val c: Coast, val look: Look, val style: BeachStyle, val h: LandHour) {
  val w = look.w
  val tones = h.tones
  val grey = h.light.grey
  val dayShare = 1 - h.light.night
  val lit = litOf(h.light)
  val kinds = coloursOf(c, tones)
  val sight = sightOf(h.weather)

  fun seen(metres: Double) = 1 - smooth(sight * 0.6, sight * 1.6, metres)

  fun toneAt(near: Double) = mix(tones.far, tones.near, near)

  fun tint(kind: Int, near: Double): Int {
    val own = kinds[kind]
    val tone = toneAt(near)
    // The sand has the light of the moment already: a dune is as pale at night as the beach at its foot.
    val shows = if (kind == Kind.SAND) 1.0 else (0.22 + 0.78 * dayShare) * (1 - 0.35 * grey)
    val colour = if (own != null) mix(tone, own.first, own.second * shows) else tone
    return if (kind == Kind.CONIFER) mix(colour, tones.near, 0.12) else colour
  }

  fun draw() {
    class Waiting(val mark: Landmark, val azimuth: Double, val metres: Double)
    var waiting =
      style.landmarks
        .filterNot { it.away(h) }
        .map {
          when (val at = it.at) {
            is Place.Light -> c.lights[at.index].let { light -> Waiting(it, light.azimuth, light.metres) }
            is Place.Toward -> Waiting(it, at.azimuth, at.metres)
            is Place.Metres -> {
              val east = at.east - c.originEast
              val north = at.north - c.originNorth
              Waiting(it, atan2(east, north) * 360 / TAU, hypot(east, north))
            }
          }
        }
    // The landmarks that stand farther than this go under what comes next.
    fun place(metres: Double) {
      val (now, later) = waiting.partition { (it.mark.before ?: it.metres) >= metres }
      waiting = later
      for (o in now) {
        val v = look.stretch(o.metres)
        val tone = toneAt(closeness(o.metres))
        val perM = PX_PER_DEG * DEG / o.metres
        val spot =
          Spot(
            x = look.x(o.azimuth),
            perM = perM,
            perMUp = perM * v,
            y = { altitudeM -> look.y((altitudeM - c.eyeM) / o.metres * DEG, v) },
            tint = { rgb, share -> mix(tone, ink(rgb), share * (0.25 + 0.75 * dayShare) * (1 - 0.35 * grey)) },
            tone = tone,
            tones = tones,
            lit = lit,
            crest = { crestAt(c, look, o.azimuth, o.metres) },
          )
        g.save()
        g.globalAlpha = seen(o.metres)
        o.mark.draw(g, spot)
        g.restore()
      }
    }
    var grounded = false
    for (band in c.bands.asReversed()) {
      place(band.toM)
      if (band.fromM < 170 && !grounded) {
        grounded = true
        ground()
      }
      for (outline in band.outlines) OutlineDrawing(this, outline, band.fromM).draw()
    }
    if (!grounded) ground()
    place(0.0)
  }

  /** The ground of the foreground: the sea never shows through on the side of the land. */
  private fun ground() {
    val xs = DoubleArray(ceil(w / 4).toInt() + 4) { it * 4.0 - 8 }
    val foot =
      DoubleArray(xs.size) {
        val x = xs[it]
        if (look.wet(x)) return@DoubleArray look.shore(x) - 2
        val column = ((look.azimuthAt(x) - c.first) / c.step).roundToInt()
        var y = 0.0
        for (band in c.bands) for (o in band.outlines) {
          val k = column - o.first
          if (k in o.base.indices) y = max(y, look.y(min(o.base[k], o.top[k]) / c.unit, look.stretch(band.fromM)))
        }
        clamp(y - 2, HORIZON + (if (c.cove) 14.0 else 2.5), max(HORIZON + 14, look.shore(x) - 1))
      }
    g.fillStyle(if (c.cove) mix(toneAt(0.9), c.rock ?: ROCK, 0.8 * (0.22 + 0.78 * dayShare)) else mix(tones.beach, tones.horizon, 0.32))
    g.beginPath()
    g.moveTo(-8.0, 405.0)
    xs.forEachIndexed { i, x ->
      var sum = 0.0
      val around = max(0, i - 5)..min(xs.size - 1, i + 5)
      for (k in around) sum += foot[k]
      g.lineTo(x, max(sum / around.count(), if (look.wet(x)) look.shore(x) - 8 else 0.0))
    }
    g.lineTo(w + 12, 405.0)
    g.fill()
  }
}

private class OutlineDrawing(val land: LandDrawing, val o: Outline, val fromM: Double) {
  val g = land.g
  val c = land.c
  val look = land.look
  val tones = land.tones
  val v = look.stretch(fromM)
  val n = o.top.size
  val x0 = look.x(c.first + o.first * c.step)
  val dx = PX_PER_DEG * c.step
  val middleM = o.metres[o.metres.size shr 1]
  val near = closeness(middleM)

  /** The landmarks of the beach are the houses close by. */
  val houses = !(land.style.bareNearby && fromM < 300)

  /** Points in a metre up, at the middle of the outline. */
  val perM = PX_PER_DEG * DEG / middleM * v

  /** The top and the foot at each column, worked out once: every shape goes through them. */
  val tops = DoubleArray(n) { look.y(o.top[it] / c.unit, v) }
  val feet = DoubleArray(n) { max(tops[it], look.y(o.base[it] / c.unit, v)) + 0.6 }

  fun x(i: Int) = x0 + i * dx

  fun yTop(i: Int) = tops[i.coerceIn(0, n - 1)]

  fun yBase(i: Int) = feet[i.coerceIn(0, n - 1)]

  fun metresAt(i: Double): Double {
    val u = clamp(i / 16, 0.0, o.metres.size - 1.0)
    val k = floor(u).toInt()
    return lerp(o.metres[k], o.metres[min(k + 1, o.metres.size - 1)], u - k)
  }

  fun nearAt(i: Double) = closeness(metresAt(i))

  fun endOf(k: Int) = if (k + 1 < o.stretches.size) o.stretches[k + 1].from else n

  fun draw() {
    if (x0 > land.w + 4 || x0 + n * dx < -4) return
    val share = land.seen(middleM)
    if (share <= 0) return
    val mostlyRock = if (c.cove) middleM < 2500 else o.rock != null && o.rock.count { it != null } > n * 0.3
    g.save()
    g.globalAlpha = share
    val mist = 0.55 * (1 - near).pow(1.2) + 0.05
    val only = o.stretches[0].kind
    val uniform = o.rock == null && (only == Kind.BARE || only == Kind.SAND || only == Kind.GRASS) && o.stretches.all { it.kind == only }
    shape(0, n, ::yTop, ::yBase, if (uniform) only else if (mostlyRock) Kind.ROCK else if (middleM < 2500) Kind.GREEN else Kind.GROUND, mist)

    // Where the walls of the houses of a stretch meet the ground.
    val walls = HashMap<Int, (Int) -> Double>()
    o.stretches.forEachIndexed { k, (i, kind, heightM) ->
      val j = endOf(k)
      if (uniform || fromM >= 16_000 || kind == Kind.GROUND || kind == Kind.WATER) return@forEachIndexed
      if ((kind == Kind.BARE || kind == Kind.SAND || kind == Kind.GRASS) && heightM > 3) return@forEachIndexed
      if (kind == Kind.BUILDING && !houses) return@forEachIndexed
      val leaves = if (kind == Kind.CONIFER || kind == Kind.LEAFY) 1.0 else if (kind == Kind.SHRUB) 0.4 else 0.0
      val deep = leaves * clamp(heightM, 4.0, 24.0) * perM
      val town = land.style.town.takeIf { kind == Kind.BUILDING && perM > 0.12 }
      if (deep > 0) cap(i, j, deep, land.tint(kind, nearAt((i + j) / 2.0)))
      else if (town != null) roofs(town, i, j)
      else if (kind == Kind.BUILDING) {
        val foot = { m: Int ->
          var sum = 0.0
          val around = max(i, m - 26)..min(j - 1, m + 26)
          for (u in around) sum += yTop(u)
          clamp(sum / around.count() + max(heightM, 5.0) * 1.05 * (PX_PER_DEG * DEG * v / metresAt(m.toDouble())), yTop(m) + 1.5, yBase(m))
        }
        walls[i] = foot
        shape(i, j, ::yTop, foot, Kind.BUILDING, mist * 0.35)
      } else shape(i, j, ::yTop, ::yBase, kind, mist)
    }

    if (o.rock != null) cliffs(o.rock, mist)
    o.stretches.forEachIndexed { k, (i, kind, heightM) ->
      val j = endOf(k)
      if ((kind == Kind.CONIFER || kind == Kind.LEAFY) && perM > 0.22) crowns(i, j, kind, heightM)
      // The houses of a town have their windows with their walls.
      if (kind == Kind.BUILDING && houses && land.style.town == null && perM > 0.3 && (j - i) * dx > 2) windows(i, j, walls[i] ?: ::yBase)
    }
    if (fromM < 3000) foot(if (mostlyRock) Kind.ROCK else Kind.GREEN)
    g.restore()
  }

  private operator fun Stretch.component1() = from

  private operator fun Stretch.component2() = kind

  private operator fun Stretch.component3() = heightM

  private fun trace(m: Int, first: Int, y: Double) = if (m == first) g.moveTo(x(m), y) else g.lineTo(x(m), y)

  /** A stretch between two lines, its foot in the mist. */
  private fun shape(i: Int, j: Int, high: (Int) -> Double, low: (Int) -> Double, kind: Int, mist: Double) {
    var y0 = 999.0
    var y1 = 0.0
    g.beginPath()
    for (m in i..j) {
      val y = high(m)
      y0 = min(y0, y)
      trace(m, i, y)
    }
    for (m in j downTo i) {
      val y = low(m)
      y1 = max(y1, y)
      g.lineTo(x(m), y)
    }
    g.closePath()
    val parts = ((j - i) / 16.0).roundToInt().coerceIn(1, 24)
    g.fillStyle(across(x(i), x(j), List(parts + 1) { k -> Stop(k / parts.toDouble(), land.tint(kind, nearAt(lerp(i.toDouble(), j.toDouble(), k / parts.toDouble())))) }))
    g.fill()
    g.fillStyle(fall(y0, max(y1, y0 + 12), Stop(0.0, alpha(tones.mist, 0.0)), Stop(1.0, alpha(tones.mist, mist))))
    g.fill()
  }

  /** Trees and grass: a cap over the ground, which fades down and thins out at both ends. */
  private fun cap(i: Int, j: Int, deep: Double, colour: Int) {
    val taper = max(2.0, deep * 0.7 / dx)
    fun depthAt(m: Int) =
      deep * (if (!c.cove && ((i == 0 && m < taper) || (j == n && j - m < taper))) 1.0 else sqrt(clamp(min(m - i, j - m) / taper + 0.04)))
    var y0 = 999.0
    var y1 = 0.0
    g.beginPath()
    for (m in i..j) {
      val y = yTop(m)
      y0 = min(y0, y)
      y1 = max(y1, y)
      trace(m, i, y)
    }
    for (m in j downTo i) g.lineTo(x(m), min(yBase(m), yTop(m) + depthAt(m) * 1.15))
    g.closePath()
    val foot = y1 + deep * 1.15
    g.fillStyle(fall(y0, foot, Stop(0.0, colour), Stop((y1 - y0 + deep * 0.45) / (foot - y0), colour), Stop(1.0, alpha(colour, 0.0))))
    g.fill()
  }

  private fun cliffs(line: List<Double?>, mist: Double) {
    var i = 0
    while (i < n) {
      if (line[i] == null) {
        i++
        continue
      }
      val from = i
      var to = i
      while (to < n && line[to] != null) to++
      if (to - from > 1) {
        val yRock = { m: Int -> max(yTop(m) + 0.8, look.y(line[m.coerceIn(from, to - 1)]!! / c.unit, v)) }
        shape(from, to - 1, yRock, ::yBase, Kind.ROCK, mist * 0.8)
        // A few strata.
        g.strokeStyle(alpha(land.tint(Kind.GROUND, near), 0.3))
        g.lineWidth = 0.6
        STRATA.forEachIndexed { k, down ->
          g.beginPath()
          for (m in from until to step 3) trace(m, from, lerp(yRock(m), yBase(m), down + 0.05 * noise(x(m) / 14, k)))
          g.stroke()
        }
      }
      i = to + 1
    }
  }

  /** Crowns along the top of the trees. */
  private fun crowns(i: Int, j: Int, kind: Int, heightM: Double) {
    val r = clamp(perM * clamp(heightM, 3.0, 16.0) * (if (kind == Kind.CONIFER) 0.24 else 0.3), 1.1, 15.0)
    val next = Seeded(i * 13 + fromM.toInt())
    g.fillStyle(land.tint(kind, nearAt((i + j) / 2.0)))
    var at = x(i)
    while (at < x(j)) {
      g.ellipse(at, yTop(((at - x0) / dx).roundToInt()) + r * 0.35, r * (0.8 + 0.5 * next()), r * (0.6 + 0.4 * next()))
      at += r * (0.9 + next() * 0.9)
    }
  }

  /** The stretch cut into houses: a wall of its own for each, with its windows, and a roof inside the outline of the relief. */
  private fun roofs(town: Town, i: Int, j: Int) {
    val next = Seeded(i * 11 + fromM.toInt())
    val wide = clamp(PX_PER_DEG * DEG / middleM * 13, 5.0, 30.0)
    val rise = clamp(town.roofM * perM, 1.6, 15.0)
    val shown = (0.22 + 0.78 * land.dayShare) * (1 - 0.35 * land.grey) * (1 - 0.6 * (1 - near).pow(2))
    fun own(colours: List<Int>, share: Double) = mix(land.toneAt(near), ink(colours[min(colours.size - 1, floor(next() * colours.size).toInt())]), share * shown)
    var at = x(i)
    while (at < x(j) - 2) {
      val end = min(x(j), at + wide * (0.65 + 0.8 * next()))
      val column = (((at + end) / 2 - x0) / dx).roundToInt().coerceIn(i, j)
      val top = yTop(column)
      val low = max(yBase(column), top + rise + 2)
      g.fillStyle(own(town.walls, 0.8))
      g.fillRect(at, top + rise, end - at + 0.3, low - top - rise)
      val storey = clamp(perM * 3, 4.6, 9.0)
      var sill = top + rise + 2
      while (sill + storey * 0.55 < low - 1) {
        var pane = at + 1.8
        while (pane + 2 < end - 1) {
          val on = land.lit > 0.15 && next() < 0.34 * land.lit + 0.05
          g.fillStyle(if (on) land.tones.window else alpha(land.tones.near, 0.34 * near + 0.14))
          g.fillRect(pane, sill, 2.0, storey * 0.55)
          pane += 4.6
        }
        sill += storey
      }
      val slope = min(rise * 0.7, (end - at) / 2.4)
      g.fillStyle(own(town.roofs, 0.85))
      g.polygon(at - 0.5, top + rise + 0.4, at + slope, top, end - slope, top, end + 0.5, top + rise + 0.4)
      if (town.chimneys && end - at > 5) {
        g.fillRect(at + slope, top - rise * 0.45, 1.6, rise * 0.55)
        g.fillRect(end - slope - 1.6, top - rise * 0.45, 1.6, rise * 0.55)
      }
      at = end
    }
  }

  private fun windows(i: Int, j: Int, foot: (Int) -> Double) {
    val wide = max(3.1, 4.2 * perM)
    val high = max(3.3, 3.1 * perM)
    val next = Seeded(i * 7 + fromM.toInt())
    val lit = land.lit
    var at = x(i) + 1.4
    while (at < x(j) - 1.6) {
      for (storey in 0 until 6) {
        val column = floor((at - x0) / dx).toInt()
        val y = yTop(column) + 2.2 + storey * high
        val chance = next()
        if (y > foot(column) - 2.2) break
        if (lit > 0.15 && chance < 0.34 * lit + 0.05) {
          g.fillStyle(alpha(tones.window, (0.5 + 0.5 * next()) * clamp(lit * 1.2)))
          g.fillRect(at, y, min(1.9, wide * 0.45), min(2.2, high * 0.5))
        } else if (lit < 0.6 && perM > 0.5) {
          g.fillStyle(alpha(tones.near, 0.3 * (1 - lit)))
          g.fillRect(at, y, min(1.7, wide * 0.4), min(2.0, high * 0.5))
        }
      }
      at += wide
    }
  }

  /** Where the land meets the water: a short reflection and a thread of foam. */
  private fun foot(kind: Int) {
    fun inWater(m: Int): Boolean {
      val b = o.base[m.coerceIn(0, n - 1)] / c.unit
      return b < -0.05 && abs(b + c.eyeM / o.metres[(m shr 4).coerceIn(0, o.metres.size - 1)] * DEG) < 2.2 && yBase(m) > HORIZON + 0.5
    }
    var i = 0
    while (i < n) {
      if (!inWater(i)) {
        i++
        continue
      }
      val from = i
      var to = i
      while (to < n && inWater(to)) to++
      if (to - from > 6) {
        fun deep(m: Int) = clamp((yBase(m) - yTop(m)) * 0.35, 1.0, 26.0) * sqrt(clamp(min(m - from + 1, to - m) / 10.0))
        g.beginPath()
        for (m in from..to) trace(m, from, yBase(m) - 0.5)
        for (m in to downTo from) g.lineTo(x(m), yBase(m) + deep(m))
        g.closePath()
        val y0 = minOf(yBase(from), yBase((from + to) shr 1), yBase(to - 1))
        g.fillStyle(fall(y0, y0 + 25, Stop(0.0, alpha(land.tint(kind, near), 0.42)), Stop(1.0, alpha(land.tint(kind, near), 0.0))))
        g.fill()
        g.strokeStyle(alpha(mix(tones.horizon, WHITE, 0.6), 0.5))
        g.lineWidth = 0.5 + near * 0.7
        g.beginPath()
        for (m in from until to step 2) trace(m, from, yBase(m) + 0.3 * noise(m / 5.0, 4))
        g.stroke()
      }
      i = to + 1
    }
  }

  private companion object {
    private val STRATA = doubleArrayOf(0.3, 0.55, 0.78)
  }
}

// ------------------------------------------------------------------------------------------------------- the lighthouses

/** A lighthouse where it stands: its foot and its top. */
internal class Tower(
  val x: Double,
  val foot: Double,
  val top: Double,
  val metres: Double,
  /** Its place in the turn of its light, so that two of them never flash together. */
  val turn: Double,
)

/** Those the land does not hide, without those the landmarks of the beach have ([BeachStyle.ownLights]). */
internal fun towersOf(c: Coast, look: Look, style: BeachStyle): List<Tower> =
  c.lights.mapIndexedNotNull { i, light ->
    val metres = light.metres
    val x = look.x(light.azimuth)
    if (x < -20 || x > look.w + 20 || i in style.ownLights) return@mapIndexedNotNull null
    val column = ((light.azimuth - c.first) / c.step).roundToInt()
    val v = look.stretch(metres)
    var foot = 0.0
    var hidden = 0.0
    for (band in c.bands) for (o in band.outlines) {
      if (column - o.first !in o.top.indices) continue
      val y = look.y(o.top[column - o.first] / c.unit, look.stretch(band.fromM))
      if (hidden == 0.0 && band.toM < metres * 0.8 && y < HORIZON - 4) hidden = y
      if (metres >= band.fromM * 0.85 && metres < band.toM * 1.1) foot = if (foot != 0.0) min(foot, y) else y
    }
    if (foot == 0.0) foot = HORIZON
    val perM = PX_PER_DEG * DEG * v / metres
    // The light by its altitude, the roundness of the Earth taken off; else a tower of 22 m.
    val lamp = if (light.lightM > 0) look.y((light.lightM - c.eyeM - metres.pow(2) / 1.465e7) / metres * DEG, v) else null
    val top = foot - clamp(if (lamp == null) 22 * perM else max(foot - lamp, 9 * perM), 6.0, 70.0)
    if (hidden != 0.0 && hidden < top) null else Tower(x, foot, top, metres, i * 0.37)
  }

/** How far a lighthouse is seen (m). */
private fun lightSeen(w: SceneWeather) = if (w.fog) 2500.0 else if (w.rain > 0 || w.snow > 0) 9000.0 else 35_000.0

internal fun drawTowers(g: Pen, towers: List<Tower>, h: LandHour) {
  val t = h.tones
  for (o in towers) {
    if (o.metres > min(7000.0, lightSeen(h.weather))) continue
    val near = closeness(o.metres)
    val height = o.foot - o.top
    val half = clamp(height * 0.13, 1.0, 5.0)
    g.fillStyle(mix(mix(t.far, t.near, near), WHITE, 0.62 * (1 - h.light.night * 0.8)))
    g.polygon(o.x - half * 1.25, o.foot + 2, o.x - half * 0.8, o.top + height * 0.16, o.x + half * 0.8, o.top + height * 0.16, o.x + half * 1.25, o.foot + 2)
    g.fillStyle(mix(t.far, t.near, clamp(near + 0.25)))
    g.fillRect(o.x - half * 1.1, o.top + height * 0.12, half * 2.2, max(0.8, height * 0.045))
    g.fillRect(o.x - half * 0.55, o.top, half * 1.1, height * 0.13)
  }
}

/** Their light at night, which comes and goes. [flash]: 0 to 1 for a place in the turn. */
internal fun drawLamps(g: Pen, towers: List<Tower>, h: LandHour, flash: (Double) -> Double) {
  if (h.light.night <= 0.4) return
  for (o in towers) {
    if (o.metres > lightSeen(h.weather)) continue
    val now = flash(o.turn)
    g.glow(o.x, o.top + 1, 9 + 34 * now, h.tones.window, 0.35 + 0.6 * now)
    g.disc(o.x, o.top + 1, 1.1, ink(0xfff6d8))
  }
}

// ------------------------------------------------------------------------------------------------------ what lives there

/** Where somebody may stand, shares of the width: the right of the drawing first. */
private val STANDS = doubleArrayOf(0.72, 0.62, 0.5, 0.8, 0.38, 0.28, 0.88)

/** Someone of 1.75 m on the sand, at the size the distance gives: what the waves are measured by. */
internal fun drawWalker(g: Pen, look: Look, c: Coast, t: Tones, walker: Walker) {
  var share = walker.at
  if (share == null) {
    // Where the dry sand is the deepest.
    var deepest = -1.0
    for (at in STANDS) {
      val deep = 388 - look.shore(look.w * at)
      if (deep > 13 && deep > deepest + 20) {
        deepest = deep
        share = at
      }
    }
  }
  val x = look.w * (share ?: return)
  val y = clamp(look.shore(x) + 17, 300.0, 392.0)
  val size = (y - HORIZON) / c.eyeM * 1.75 / 29
  val dark = mix(t.near, t.sand, 0.04)
  g.save()
  g.translate(x, y)
  g.scale(size, size)
  g.strokeStyle(dark)
  g.roundCaps()
  g.lineWidth = 3.0
  g.beginPath()
  g.moveTo(0.0, -11.0)
  g.lineTo(-3.4, 0.0)
  g.moveTo(0.0, -11.0)
  g.lineTo(4.0, -0.5)
  g.stroke()
  g.lineWidth = 4.8
  g.beginPath()
  g.moveTo(0.0, -12.0)
  g.lineTo(0.8, -20.0)
  g.stroke()
  g.disc(1.4, -26.5, 2.9, dark)
  if (walker.board) {
    g.save()
    g.translate(2.0, -15.5)
    g.rotate(-0.1)
    g.fillStyle(mix(dark, WHITE, 0.25))
    g.ellipse(0.0, 0.0, 15.5, 2.6)
    g.restore()
  }
  g.fillStyle(alpha(dark, 0.25))
  g.ellipse(-1.0, 1.5, 11.0, 1.6)
  g.restore()
}

/** Gulls over the sea by day. */
internal fun drawGulls(g: Pen, w: Double, colour: Int, wave: (Int, Double) -> Double) {
  g.strokeStyle(alpha(colour, 0.5))
  g.lineWidth = 1.1
  g.beginPath()
  for (i in 0 until 4) {
    val x = w * 0.5 + i * 17 + 16 * wave(1, i * 0.07)
    val y = 96 + i % 2 * 11 + 5 * wave(1, 0.25 + i * 0.1)
    val beat = 2.6 + 2.2 * wave(6, i * 0.21)
    g.moveTo(x - 6, y - beat)
    g.quadraticCurveTo(x - 2.5, y - beat * 0.7, x, y)
    g.quadraticCurveTo(x + 2.5, y - beat * 0.7, x + 6, y - beat)
  }
  g.stroke()
}

/** Blades of dune grass between two places, [height] points tall at most, [seed] their chance. */
internal class Blades(val from: Double, val to: Double, val count: Int, val height: Double, val colour: Int, val seed: Int)

/** Dune grass, bent by the wind; [foot]: where it grows. */
internal fun drawGrass(g: Pen, o: Blades, gust: Double, foot: (Double) -> Double, wave: (Int, Double) -> Double) {
  val bend = 4 + 16 * gust
  g.strokeStyle(o.colour)
  g.roundCaps()
  for (i in 0 until o.count) {
    val u = chance(i, 90 + o.seed)
    val x = lerp(o.from, o.to, u)
    val length = o.height * (0.45 + 0.75 * chance(i, 91 + o.seed))
    val lean = -bend * 0.8 + (chance(i, 92) - 0.5) * 16 + bend * 0.55 * wave(2, u * 1.6 + chance(i, 93) * 0.15)
    val y = foot(x)
    g.lineWidth = 0.7 + chance(i, 94) * 1.3
    g.beginPath()
    g.moveTo(x, y)
    g.quadraticCurveTo(x, y - length * 0.6, x + lean, y - length)
    g.stroke()
  }
}
