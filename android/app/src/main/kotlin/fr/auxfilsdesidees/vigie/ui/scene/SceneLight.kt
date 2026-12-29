package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.data.MoonSun
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/*
 * From an hour and its weather to the light of a scene (the site's `light.ts`): where the sun and the moon stand, how much day,
 * night and grey there is, and the colours that follow. Pure.
 */

private const val RAD = PI / 180

/** [azimuth] in degrees from the north, clockwise; [height] in degrees above the horizon. */
internal data class Position(val azimuth: Double, val height: Double)

/** The moon as the place sees it; [phase]: 0 new, 0.5 full, 1 new again. */
internal data class MoonPosition(val azimuth: Double, val height: Double, val phase: Double)

private fun daysSince2000(t: Double) = t / 86_400 - 10_957.5

/** The longitude of the sun along the ecliptic, degrees (the almanac's short formula: about 0.01°). */
private fun sunLongitude(t: Double): Double {
  val d = daysSince2000(t)
  val g = (357.529 + 0.98560028 * d) * RAD
  return 280.459 + 0.98564736 * d + 1.915 * sin(g) + 0.02 * sin(2 * g)
}

/** Where a point of the sky, by its [longitude] along the ecliptic and its distance from it, stands above a place. */
private fun above(lat: Double, lon: Double, t: Double, longitude: Double, latitude: Double = 0.0): Position {
  val d = daysSince2000(t)
  val l = longitude * RAD
  val b = latitude * RAD
  val tilt = (23.439 - 0.00000036 * d) * RAD
  val phi = lat * RAD
  val ra = atan2(cos(tilt) * sin(l) - sin(tilt) * tan(b), cos(l))
  val dec = asin(cos(tilt) * sin(b) + sin(tilt) * cos(b) * sin(l))
  val hour = (((18.697374558 + 24.06570982441908 * d) % 24) * 15 + lon) * RAD - ra
  val height = asin(sin(phi) * sin(dec) + cos(phi) * cos(dec) * cos(hour))
  val azimuth = atan2(-sin(hour), tan(dec) * cos(phi) - sin(phi) * cos(hour))
  return Position((azimuth / RAD + 360) % 360, height / RAD)
}

internal fun sunAt(lat: Double, lon: Double, t: Double): Position = above(lat, lon, t, sunLongitude(t))

/** The radius of the Earth, km. */
private const val EARTH_KM = 6378.0

internal fun moonAt(lat: Double, lon: Double, t: Double): MoonPosition {
  val moon = MoonSun.at(t)
  val p = above(lat, lon, t, sunLongitude(t) + moon.elongation, moon.moonLatitude)
  // It is near: seen from the ground and not from the centre of the Earth, it stands up to 1° lower.
  val lower = asin(EARTH_KM / moon.moonKm) * cos(p.height * RAD)
  return MoonPosition(p.azimuth, p.height - lower / RAD, moon.elongation / 360)
}

/**
 * Snow that falls higher up and does not reach the place, where it rains or nothing falls: [mm] in the hour, down to the altitude
 * [fromM]. [share]: 1, less of it on the way from an hour to another that has none.
 */
internal data class SnowAbove(val mm: Double, val fromM: Double, val share: Double = 1.0)

/**
 * The weather of a scene. [known] false: the forecast says nothing of the sky of that hour, and the page says so in words.
 * [cloud] is the share of the sky under cloud, 0 to 1; [rain] and [snow] mm in the hour, 0 for none.
 */
internal data class SceneWeather(
  val known: Boolean,
  val cloud: Double,
  val rain: Double,
  val snow: Double,
  val storm: Boolean,
  val fog: Boolean,
  val windKmh: Double,
  /** Its sky and its light are those of the place: this snow changes neither. */
  val snowAbove: SnowAbove? = null,
) {
  /** This sky with [mm] of snow or of rain falling from it, whatever its code says; null, nothing falls. */
  fun falling(mm: Double?, snows: Boolean): SceneWeather =
    if (mm == null) copy(rain = 0.0, snow = 0.0)
    else copy(known = true, cloud = COVERED, rain = if (snows) 0.0 else max(LEAST_RAIN, mm), snow = if (snows) max(LEAST_SNOW, mm) else 0.0)

  companion object {
    /** Drawn when the hour is not served: a plain sky, which the words beside it take back. */
    val UNKNOWN = SceneWeather(known = false, cloud = 0.35, rain = 0.0, snow = 0.0, storm = false, fog = false, windKmh = 5.0)

    /** From this WMO code on, something falls: drizzle, rain, snow, a storm. */
    private const val FALLS = 51
    private const val STORM = 95

    /** The clouds something falls from, and the least of it drawn (mm in the hour). */
    private const val COVERED = 0.95
    private const val LEAST_RAIN = 0.3
    private const val LEAST_SNOW = 0.5

    /** Snow higher up, [mm] in the hour, drawn as that of a place: never less than the least of it. */
    fun above(mm: Double, fromM: Double) = SnowAbove(max(LEAST_SNOW, mm), fromM)

    /** The codes of snow, the site's `SNOW`. */
    private val SNOW = setOf(71, 73, 75, 77, 85, 86)
    private val CLOUDS = doubleArrayOf(0.05, 0.2, 0.5, 0.92)

    fun snows(code: Int?): Boolean = code in SNOW

    /** Whether the words of a code say that something falls. */
    fun falls(code: Int?): Boolean = code != null && code >= FALLS

    fun storms(code: Int?): Boolean = code != null && code >= STORM

    /** The weather to draw for an hour, from the [code] its icon is drawn from, so that the scene and the icon say the same sky. */
    fun of(code: Int?, mm: Double?, windKmh: Double?): SceneWeather {
      if (code == null) return UNKNOWN
      val falls = falls(code)
      val snows = snows(code)
      return SceneWeather(
        known = true,
        cloud = if (falls || code >= 45) COVERED else CLOUDS[code.coerceIn(0, 3)],
        rain = if (falls && !snows) max(LEAST_RAIN, mm ?: 1.0) else 0.0,
        snow = if (snows) max(LEAST_SNOW, mm ?: 1.0) else 0.0,
        storm = storms(code),
        fog = code == 45 || code == 48,
        windKmh = windKmh ?: UNKNOWN.windKmh,
      )
    }
  }
}

/** [day] is 1 in full day, [night] 1 in full night; neither at dusk, when [gold] is. [grey] is 1 under a covered sky. */
internal data class Light(val day: Double, val night: Double, val gold: Double, val grey: Double)

/** What an hour gives a scene to draw. */
internal data class Moment(val t: Double, val weather: SceneWeather, val light: Light, val sun: Position, val moon: MoonPosition)

private fun greyOf(w: SceneWeather) = maxOf(smooth(0.45, 0.95, w.cloud), if (w.rain > 0) 0.88 else 0.0, if (w.snow > 0) 0.8 else 0.0, if (w.storm) 1.0 else 0.0)

/** The light of an instant at a place, by its real sunrise and sunset. */
internal fun momentOf(lat: Double, lon: Double, t: Long, offsetS: Int, weather: SceneWeather): Moment {
  val at = t.toDouble()
  val day = HomeBoard.sunDay(lat, lon, t, offsetS)
  val rise = day.rise?.toDouble()
  val set = day.set?.toDouble()
  val sun = sunAt(lat, lon, at)
  // The height of the day as a share: 1 at noon, 0 at sunrise and sunset, -1 in the middle of the night.
  var e = if (sun.height > -0.833) 1.0 else -1.0
  if (rise != null && set != null) {
    val night = 86_400 - (set - rise)
    e =
      if (at < rise) -sin(PI * clamp((rise - at) / night))
      else if (at > set) -sin(PI * clamp((at - set) / night))
      else sin(PI * (at - rise) / (set - rise))
  }
  val full = smooth(0.2, 0.72, e)
  val dark = smooth(-0.02, -0.2, e)
  return Moment(at, weather, Light(full, dark, (1 - full) * (1 - dark), greyOf(weather)), sun, moonAt(lat, lon, at))
}

/** The snow of the heights on the way from an hour to another: it moves up or down the mountain, or it comes or goes where it is. */
private fun aboveBetween(a: SnowAbove?, b: SnowAbove?, f: Double): SnowAbove? =
  if (a != null && b != null) SnowAbove(lerp(a.mm, b.mm, f), lerp(a.fromM, b.fromM, f)) else a?.copy(share = 1 - f) ?: b?.copy(share = f)

/** A moment on the way from one to another, while the hour changes. */
internal fun between(lat: Double, lon: Double, a: Moment, b: Moment, f: Double): Moment {
  if (f <= 0) return a
  if (f >= 1) return b
  val t = lerp(a.t, b.t, f)
  fun part(of: (SceneWeather) -> Double) = lerp(of(a.weather), of(b.weather), f)
  fun lit(of: (Light) -> Double) = lerp(of(a.light), of(b.light), f)
  return Moment(
    t,
    (if (f < 0.5) a else b)
      .weather
      .copy(
        cloud = part { it.cloud },
        rain = part { it.rain },
        snow = part { it.snow },
        windKmh = part { it.windKmh },
        snowAbove = aboveBetween(a.weather.snowAbove, b.weather.snowAbove, f),
      ),
    Light(lit { it.day }, lit { it.night }, lit { it.gold }, lit { it.grey }),
    sunAt(lat, lon, t),
    moonAt(lat, lon, t),
  )
}

/** The same colours in each mood of the sky, in the order their names give ([SkyColours], [MountainColours], [CoastColours]). */
internal class Palette(val day: IntArray, val dusk: IntArray, val night: IntArray, val grey: IntArray, val snow: IntArray, val storm: IntArray)

private fun inks(vararg rgb: Int) = IntArray(rgb.size) { ink(rgb[it]) }

/** The colours of a moment: from night to dusk to day, then the grey of the rain, the snow or a storm over them. */
internal fun coloursAt(palette: Palette, m: Moment): IntArray {
  val (day, night, gold, grey) = m.light
  val covered = if (m.weather.storm) palette.storm else if (m.weather.snow > 0) palette.snow else palette.grey
  return IntArray(palette.day.size) { k ->
    val clear = mix(mix(palette.day[k], palette.dusk[k], 1 - day), palette.night[k], night)
    val dull = if (night > 0) mix(covered[k], palette.night[k], night * 0.86) else mix(covered[k], palette.dusk[k], gold * 0.25)
    mix(clear, dull, grey)
  }
}

/** Between the colours of two moments. */
internal fun mixColours(a: IntArray, b: IntArray, f: Double): IntArray = if (f <= 0) a else if (f >= 1) b else IntArray(a.size) { mix(a[it], b[it], f) }

/** The sky and what stands in it. */
internal class SkyColours(val all: IntArray) {
  val top get() = all[0]
  val middle get() = all[1]
  val horizon get() = all[2]
  val sun get() = all[3]
  val glow get() = all[4]
  val cloud get() = all[5]
  val window get() = all[6]
}

internal val SKY =
  Palette(
    day = inks(0x3f86c4, 0x8fc3e0, 0xf3ead2, 0xfffbe6, 0xfff2c4, 0xffffff, 0xffe1a0),
    dusk = inks(0x3b3f7d, 0xc9708a, 0xffc48a, 0xfff0c0, 0xffb066, 0xffd0a8, 0xffd98a),
    night = inks(0x070d24, 0x15264d, 0x3a5680, 0xf3f0dc, 0x93b2dd, 0x4a6592, 0xffcf7a),
    grey = inks(0x56697b, 0x8a9ca8, 0xc3ccce, 0xeef0ea, 0xdfe4e2, 0x74858f, 0xffd48a),
    snow = inks(0x8496a8, 0xb3c0ca, 0xe6e9ea, 0xffffff, 0xffffff, 0xa3b0bb, 0xffd48a),
    storm = inks(0x22283d, 0x454b66, 0x8f8a94, 0xd8d8d8, 0xb0a8b0, 0x2c3148, 0xffd48a),
  )

/**
 * The mountain: four tones of snow from the full light to the shade ([snow1] to [snow4]), two of rock, of forest and of meadow,
 * the blue of the distance, the mist of the valley, and the dark of the foreground. So few plain tones make a poster of it.
 */
internal class MountainColours(val all: IntArray) {
  val snow1 get() = all[0]
  val snow2 get() = all[1]
  val snow3 get() = all[2]
  val snow4 get() = all[3]
  val rock1 get() = all[4]
  val rock2 get() = all[5]
  val forest1 get() = all[6]
  val forest2 get() = all[7]
  val meadow1 get() = all[8]
  val meadow2 get() = all[9]
  val far get() = all[10]
  val mist get() = all[11]
  val dark get() = all[12]
}

internal val MOUNTAIN =
  Palette(
    day = inks(0xfffdf6, 0xe3eef8, 0xaecbe8, 0x7ea6d0, 0xcdb9a6, 0x5f7a99, 0x5c9283, 0x285a63, 0xa8c583, 0x5f957c, 0xb4d3ea, 0xe9f3f7, 0x1f4a55),
    dusk = inks(0xffd9ae, 0xf7a898, 0xa884b4, 0x74609f, 0xd97f6c, 0x5b4585, 0x8c567d, 0x372a5c, 0xcf8d78, 0x6b4d80, 0xcf8fa6, 0xf6b7a0, 0x2a1f45),
    night = inks(0xa9c6ea, 0x6d92c8, 0x3d61a0, 0x274580, 0x41598c, 0x1b2f5c, 0x1d3a5e, 0x0c1c38, 0x34547f, 0x1a3157, 0x2f5389, 0x527ab0, 0x050a1a),
    grey = inks(0xf2f5f7, 0xdbe3ea, 0xb3c2d0, 0x8fa3b6, 0x8f98a2, 0x5e6d7d, 0x587079, 0x2f4650, 0x8fa294, 0x637c78, 0xb9c5ce, 0xd5dde2, 0x24343f),
    snow = inks(0xfafbfc, 0xe8eef3, 0xc8d4df, 0xa9bac9, 0xa3adb7, 0x7c8b9a, 0x738892, 0x475e69, 0xb8c6c4, 0x93a7a8, 0xd3dce3, 0xe8edf0, 0x33454f),
    storm = inks(0xc9cede, 0x9aa1bb, 0x6b7493, 0x4b5474, 0x666a82, 0x363c55, 0x3c475c, 0x1b2334, 0x5f6b74, 0x3b4656, 0x6b708a, 0x888aa0, 0x10131f),
  )

/** A beach: the land far off and close to, the mist between them, the sea on the horizon side and under the eye, the sand. */
internal class CoastColours(val all: IntArray) {
  val far get() = all[0]
  val near get() = all[1]
  val mist get() = all[2]
  val sea get() = all[3]
  val seaDeep get() = all[4]
  val sand get() = all[5]
}

internal val COAST =
  Palette(
    day = inks(0x9cbfd2, 0x1f4a55, 0xdfeae6, 0x4f9bb8, 0x1d5f7d, 0xd9c59a),
    dusk = inks(0xb9788f, 0x2a1f45, 0xf5a987, 0xb0708c, 0x3c3366, 0x8b5f6e),
    night = inks(0x2e4a74, 0x050a1a, 0x41628f, 0x1c365f, 0x081430, 0x141f3d),
    grey = inks(0x92a4ae, 0x24343f, 0xb9c5c9, 0x6d8590, 0x30454f, 0x6d7274),
    snow = inks(0xb2bfc9, 0x33454f, 0xdde4e8, 0x8397a3, 0x415663, 0x8f969a),
    storm = inks(0x5b6078, 0x10131f, 0x74748a, 0x4b566c, 0x171c2e, 0x34364a),
  )
