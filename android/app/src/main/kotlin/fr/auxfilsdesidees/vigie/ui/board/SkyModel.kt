package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.graphics.Color
import fr.auxfilsdesidees.vigie.data.MoonPass
import fr.auxfilsdesidees.vigie.data.PointNow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * What the drawn sky of the Accueil is made of (the card's sky style of 2026-12-13, vigie-api #271 to #279, #283): the colours of
 * the picture, the sky hour by hour, what falls under the clouds, the drops and their places, the passes of the moon. The drawing
 * itself is in SkyDraw.kt. The rules are the card's, which are the Meridien screen's (its visuel_ciel72.hpp).
 */

/** The colours of the picture of the sky: the same whatever the theme, as the card's `SKY`. */
internal object SkyColours {
  val night = Color(0xFF131D36)
  val grey = Color(0xFF46566E)
  val blue = Color(0xFF5FA0E0)
  val shade = Color(0xFF060A18)
  val veil = Color(0xFFFFFFFF)
  val star = Color(0xFFEAF0FF)
  val dawn = Color(0xFFFF9A4A)
  val pale = Color(0xFFD3DBE6)
  val gold = Color(0xFFFFC94A)
  val cloudTop = Color(0xFFFFFFFF)
  val cloudFoot = Color(0xFFAEBBCB)
  val cloudNight = Color(0xFF7E8CA6)
  val ground = Color(0xFF0E1624)
  val halo = Color(0xFF13203A)
  val rainVeil = Color(0xFF4FA8FF)
  val past = Color(0xFF0D131D)
  val glass = Color(0xFF22304A)
  val drop = Color(0xFF62BCFF)
  val snow = Color(0xFFFFFFFF)
  val bolt = Color(0xFFFFD93D)
  val mist = Color(0xFFB4C0CE)
  val text = Color(0xFFF6F8FB)
  val accent = Color(0xFF3DDC97)
  val sunGlass = Color(0xFFA27A12)

  /** The opacity of the high, the middle and the low layer. */
  val layer = floatArrayOf(107 / 255f, 148 / 255f, 219 / 255f)

  val moonLit = Color(0xFFEFE9CF)
  val moonDark = Color(0xFF202A44)
  val moonLine = Color(0xFFA3B6FF)
  val moonGlow = Color(0xFFDCE6FF)

  val drizzle = Color(0xFFBFE0FF)
  val dropRim = Color(0xFF0B1426)
}

/**
 * The rows of a sky, in dp from its top: the middle of the high, the middle and the low layer and their thickness under a full
 * cover, the zone of the signs under them; the stars of an hour, the hours a layer is averaged over (an hour is 3 dp in the days),
 * the width of the arc of the sun and the scale of the symbols. The card's `SKY_HOURS` and `SKY_DAYS`.
 */
internal class SkyRows(val centre: FloatArray, val thick: FloatArray, val signs: FloatArray, val stars: Int, val smooth: Int, val line: Float, val u: Float) {
  companion object {
    val HOURS = SkyRows(floatArrayOf(7f, 16f, 27f), floatArrayOf(9f, 12f, 16f), floatArrayOf(37f, 48f), 4, 1, 2.2f, 0.85f)
    val DAYS = SkyRows(floatArrayOf(8f, 19f, 32f), floatArrayOf(11f, 15f, 20f), floatArrayOf(44f, 57f), 1, 3, 2.4f, 0.9f)
  }
}

/**
 * The band of the sun at the foot of a case, dp (the card's `SKY_SUN`, 2026-12-14: the arc is the real height of the sun, so the
 * hours' band is taller to read it; the page scrolls here, so it never gives up room as the card's does). The moon's arc is on the
 * same band.
 */
internal const val SKY_SUN_HOURS = 62f
internal const val SKY_SUN_DAYS = 36f

/** The two days of reference dotted behind the arc: the sun of the highest day of the year here (golden) and of the lowest (blue). */
internal val SKY_SUN_REF_HIGH = Color(0xFFFFD27A)
internal val SKY_SUN_REF_LOW = Color(0xFF8FB4FF)

/** 21 June and 21 December 2026 at 0 h UTC, seconds: the days of reference of the arc (the card's `sunReferences`). */
private const val JUNE_21 = 1_782_000_000L
private const val DECEMBER_21 = 1_797_811_200L

/** The room of the ribbon of the rain under the sky: 7 dp and its gaps. */
internal const val SKY_RIBBON = 11f

/** The hashes of the screen: the stars of an hour are the same whether the strip is scrolled or not. */
internal fun skyHash(key: Int): Long {
  var k = key
  k = k xor (k ushr 16)
  k *= 0x7FEB352D
  k = k xor (k ushr 15)
  k *= 0x846CA68B.toInt()
  k = k xor (k ushr 16)
  return k.toLong() and 0xFFFFFFFFL
}

/** The hash of a place in a grid: the symbols under a cloud are the same at each drawing. */
internal fun seedHash(a: Int, b: Int, c: Int): Long {
  var k = a * 0x9E3779B1.toInt() + b * 0x85EBCA6B.toInt() + c * 0xC2B2AE35.toInt() + 0x27D4EB2F
  k = k xor (k ushr 15)
  k *= 0x2C1B3C6D
  k = k xor (k ushr 12)
  k *= 0x297A2D39
  k = k xor (k ushr 15)
  return k.toLong() and 0xFFFFFFFFL
}

/** A local day around the strip: its start and its sunrise and sunset to 20 s; [up]: the sun is up at all (a polar day: up without either). */
internal data class SunSpan(val start: Long, val rise: Long?, val set: Long?, val up: Boolean)

/** The card's `sunTimes`: the sunrise and the sunset of the local day that starts at [start]. */
internal fun sunTimes(lat: Double, lon: Double, start: Long): SunSpan {
  fun up(ts: Double) = HomeBoard.sunElevation(lat, lon, ts) > -0.833
  fun edge(a0: Double, b0: Double, was: Boolean): Long {
    var a = a0
    var b = b0
    while (b - a > 20) {
      val m = (a + b) / 2
      if (up(m) == was) a = m else b = m
    }
    return Math.round(b)
  }
  var rise: Long? = null
  var set: Long? = null
  var was = up(start.toDouble())
  var any = was
  var t = start + 600L
  while (t <= start + 86_400) {
    val u = up(t.toDouble())
    if (u != was) {
      val at = edge((t - 600).toDouble(), t.toDouble(), was)
      if (u) {
        if (rise == null) rise = at
      } else {
        set = at
      }
    }
    was = u
    any = any || u
    t += 600
  }
  return SunSpan(start, rise, set, any)
}

/** The light of a clear sky at a height of the sun, as the screen counts it (Haurwitz; nothing under 5°). */
internal fun clearAt(el: Double): Double {
  if (el < 5) return 0.0
  val m = sin(el * PI / 180)
  return 1098 * m * exp(-0.059 / m)
}

/** An hour of the sky: its clouds by level (0 to 1, unknown 0), its share of sun, whether its light is known, the cover that veils the stars. */
internal class SkyHour(val t: Long, val layer: DoubleArray, val share: Double, val lit: Boolean, val cover: Double)

/**
 * What the sky of [t0, t1) is made of, hour by hour from the hour before t0 to the hour after t1, and the local days around
 * with their sunrise and sunset (the card's `skyModel`). Null without the place.
 */
internal class SkyModel private constructor(
  val t0Hour: Long,
  val n: Int,
  val hours: List<SkyHour>,
  val days: List<SunSpan>,
  private val lat: Double,
  private val lon: Double,
  private val utcOffsetS: Int,
) {
  /** Between the middles of two hours: their indexes and the weight of the second, eased (an edge has no corner). */
  private fun at(t: Double): Triple<Int, Int, Double> {
    val x = (t - t0Hour - 1800) / 3600
    if (x <= 0) return Triple(0, 0, 0.0)
    if (x >= n - 1) return Triple(n - 1, n - 1, 0.0)
    val i0 = floor(x).toInt()
    val f = x - i0
    return Triple(i0, i0 + 1, f * f * (3 - 2 * f))
  }

  /** The index of the hour before [t] (between the middles of two hours). */
  fun hourAt(t: Double): SkyHour = hours[at(t).first]

  /** The share of sun at [t], 0 to 1. */
  fun share(t: Double): Double {
    val (a, b, f) = at(t)
    return hours[a].share + (hours[b].share - hours[a].share) * f
  }

  /** The cover that veils the moon and the stars at [t], 0 to 1. */
  fun cover(t: Double): Double {
    val (a, b, f) = at(t)
    return hours[a].cover + (hours[b].cover - hours[a].cover) * f
  }

  /** The share of sun for the area of the light: only the hours whose light is known; −1 elsewhere. */
  fun light(t: Double): Double {
    val (i0, i1, f) = at(t)
    val a = hours[i0]
    val b = hours[i1]
    if (a.lit && b.lit) return a.share + (b.share - a.share) * f
    if (a.lit && f < 0.5) return a.share
    if (b.lit && f >= 0.5) return b.share
    return -1.0
  }

  /** The dawn and the dusk: from night (0) to day (1) in 1 h 24 around the sunrise and the sunset. */
  fun dawn(t: Double): Double {
    var best = 0.0
    for (d in days) {
      val rise = d.rise
      val set = d.set
      if (rise == null || set == null) {
        if (d.up && t >= d.start && t < d.start + 86_400) return 1.0
        continue
      }
      if (t > rise - 2520 && t < set + 2520) best = max(best, min(1.0, (min(t - rise, set - t) + 2520) / 5040))
    }
    return best
  }

  /** Whether it is dark at [t]: further than 24 minutes from any day. */
  fun dark(t: Double): Boolean = days.none { d -> d.rise != null && d.set != null && t > d.rise - 1440 && t < d.set + 1440 }

  /** The height of the sun, 0 to 1 (a parabola from the sunrise to the sunset: a picture, not a measure); −1 down. */
  fun arc(t: Double): Double {
    for (d in days) {
      val rise = d.rise ?: continue
      val set = d.set ?: continue
      if (set > rise && t > rise && t < set) {
        val x = (t - rise) / (set - rise)
        return 4 * x * (1 - x)
      }
    }
    return -1.0
  }

  /**
   * The highest the sun goes in the year here, degrees (the solstice's): the scale of the arcs of the sun and the moon, so that the
   * two are read against each other. At most 90.
   */
  val ref: Double = min(90.0, 90 - abs(lat) + 23.44)

  /** The real height of the sun at [t], degrees (the card's `elev`). */
  fun elev(t: Double): Double = HomeBoard.sunElevation(lat, lon, t)

  /** The height of the sun, 0 to 1 of [ref], 0 under the horizon: the arc is drawn with it, a measure ([arc] only says whether the sun is up). */
  fun height(t: Double): Double = (elev(t) / ref).coerceIn(0.0, 1.0)

  /**
   * The heights of the two days of reference (the solstices) every quarter of an hour from the local midnight, 0 to 1 as [height]:
   * the highest day of the year here, then the lowest.
   */
  val references: Pair<DoubleArray, DoubleArray> by lazy {
    fun curve(utcMidnight: Long): DoubleArray {
      val t0 = (utcMidnight - utcOffsetS).toDouble()
      return DoubleArray(97) { k -> height(t0 + k * 900) }
    }
    val june = curve(JUNE_21)
    val december = curve(DECEMBER_21)
    if (lat >= 0) june to december else december to june
  }

  companion object {
    fun of(p: PointNow, sky: Map<Long, HomeBoard.Sky>, t0: Long, t1: Long): SkyModel? {
      val lat = p.lat ?: return null
      val lon = p.lon ?: return null
      val tH = Math.floorDiv(t0, 3600L) * 3600 - 3600
      val n = ((t1 - tH + 3599) / 3600).toInt() + 1
      val hours =
        (0 until n).map { i ->
          val t = tH + i * 3600L
          val k = sky[t]
          val clear = clearAt(HomeBoard.sunElevation(lat, lon, t + 1800))
          val layer = doubleArrayOf(k?.high ?: 0.0, k?.mid ?: 0.0, k?.low ?: 0.0)
          val sw = k?.sw
          val lit = sw != null && clear > 0
          val low = max(k?.mid ?: -1.0, k?.low ?: -1.0)
          val share = if (lit) (sw / clear).coerceIn(0.0, 1.0) else if (low >= 0) (1 - 0.85 * low).coerceIn(0.0, 1.0) else 0.5
          SkyHour(t, layer, share, lit, max(0.0, low))
        }
      val off = p.utcOffsetS
      fun dayOf(ts: Long) = HomeBoard.localDay(ts, off) * 86_400 - off
      val days = ArrayList<SunSpan>()
      var d = dayOf(tH - 43_200)
      while (d <= tH + n * 3600L + 86_400) {
        days += sunTimes(lat, lon, d)
        d += 86_400
      }
      return SkyModel(tH, n, hours, days, lat, lon, off)
    }
  }
}

/**
 * The sunshine of an hour, by 10 minutes while the sun is up (an hour of sunrise is half lit at most): the light forecast over
 * a clear sky's read as sun, none under 30 %, full from 80 %. Null where the answer does not give the light (the card's `hourSun`).
 */
internal fun hourSun(m: SkyModel, ts: Long): Double? {
  var k = 0.0
  var known = false
  for (j in 0 until 6) {
    val t = (ts + 300 + j * 600).toDouble()
    val l = m.light(t)
    if (m.arc(t) > 0 && l >= 0) {
      known = true
      k += ((l - 0.3) / 0.5).coerceIn(0.0, 1.0) / 6
    }
  }
  return if (known) k else if (m.arc((ts + 1800).toDouble()) > 0) null else 0.0
}

/** The glass of a header coloured by its sunshine (0 to 1; null, unknown: plain glass). */
internal fun headGlass(k: Double?): Color = if (k != null && k > 0) mixSrgb(SkyColours.glass, SkyColours.sunGlass, k.coerceIn(0.0, 1.0).toFloat()) else SkyColours.glass

/** The rain of the sky in shades of blue, orange from 16 mm/h and red from 32, on the classes of the radar (the card's `SKY_RAIN`). */
internal val SKY_RAIN =
  listOf(
    0.1 to Color(0xFFCFE6FF),
    0.5 to Color(0xFFA0CCFF),
    1.0 to Color(0xFF70B0FF),
    2.0 to Color(0xFF4A94FF),
    4.0 to Color(0xFF2F78F2),
    8.0 to Color(0xFF3A5BDD),
    16.0 to Color(0xFFFF8C42),
    32.0 to Color(0xFFEF4452),
  )

internal fun skyRainColour(r: Double): Color = SKY_RAIN.lastOrNull { r >= it.first }?.second ?: SKY_RAIN[0].second

/** The force of the wind as the band's colour, with no green nor blue (the blue is the rain's): slate, ochre, orange, red, crimson. */
private val WIND_FORCE =
  listOf(
    0.0 to Color(0xFF2E3A4E),
    10.0 to Color(0xFF3A4861),
    20.0 to Color(0xFF4D5A74),
    30.0 to Color(0xFF7C6C3C),
    40.0 to Color(0xFFA6732B),
    50.0 to Color(0xFFBF612F),
    60.0 to Color(0xFFC24A37),
    80.0 to Color(0xFFA8305A),
  )

internal fun windForce(v: Double): Color = WIND_FORCE.lastOrNull { v >= it.first }?.second ?: WIND_FORCE[0].second

/** The levels of the drops: from what rain (mm/h), their size and room (units of the screen), the share of the places drawn (%), the time of their fall (s). */
internal val DROP_FROM = doubleArrayOf(0.0, 0.1, 1.0, 4.0, 16.0)
internal val DROP_SIZE = floatArrayOf(0f, 2f, 2.5f, 3f, 3.5f)
internal val DROP_STEP = floatArrayOf(0f, 11f, 9f, 8f, 7f)
internal val DROP_SHARE = intArrayOf(0, 55, 75, 95, 100)
internal val DROP_DOWN = floatArrayOf(3.4f, 3f, 2.6f, 2.2f, 1.9f)

/**
 * What falls under the cloud in an hour (the screen's `sous_nuage::classer`): [p] rain, drizzle, snow, hail or nothing, [n] its
 * strength 0 to 3, [fog], a storm's [bolt]; for the drops, [k] the level of the rain on the scale of the legend (0 drizzle, 1 light,
 * 2 moderate, 3 heavy, 4 very heavy) and [tone] its colour; [lv] the level of the storm by the one rule ([skyStorm]), for the
 * colour of the bolt (0: the bolt of the code alone).
 */
internal data class Sign(val p: String, val n: Int, val fog: Boolean, val bolt: Boolean, val k: Int = -1, val tone: Color = Color.Unspecified, val lv: Int = 0) {
  val shows: Boolean
    get() = p.isNotEmpty() || fog || bolt

  companion object {
    val NONE = Sign("", 0, fog = false, bolt = false)
  }
}

private val SIGN_BY: Map<Int, Pair<String, Int>> =
  mapOf(
    51 to ("drizzle" to 1), 56 to ("drizzle" to 1), 53 to ("drizzle" to 2), 55 to ("drizzle" to 3), 57 to ("drizzle" to 3),
    61 to ("rain" to 1), 66 to ("rain" to 1), 80 to ("rain" to 1), 63 to ("rain" to 2), 81 to ("rain" to 2), 65 to ("rain" to 3),
    67 to ("rain" to 3), 82 to ("rain" to 3), 71 to ("snow" to 1), 77 to ("snow" to 1), 85 to ("snow" to 1), 73 to ("snow" to 2),
    75 to ("snow" to 3), 86 to ("snow" to 3), 95 to ("rain" to 2), 96 to ("hail" to 2), 97 to ("rain" to 3), 99 to ("hail" to 3),
  )

/**
 * The sign of an hour [sg] with its bolt by the one rule of the storm ([HomeBoard.stormByHour] in [byHour], over [from, to)) rather
 * than by its code alone, and [Sign.lv] its level; a bolt alone where the hour has no sign (the card's `skyStorm`).
 */
internal fun skyStorm(byHour: Map<Long, Int>, sg: Sign?, from: Long, to: Long): Sign? {
  val lv = HomeBoard.stormLevel(byHour, from, to)
  if (sg == null) return if (lv > 0) Sign("", 0, fog = false, bolt = true, lv = lv) else null
  return sg.copy(bolt = lv > 0, lv = lv)
}

/** The card's `signOf`: what the code says, at least as strong as the rain measured; a rain without a code is rain. */
internal fun signOf(code: Int?, mm: Double?): Sign {
  val by = code?.let { SIGN_BY[it] }
  val fog = code == 45 || code == 48
  val bolt = code != null && code in 95..99
  val lvl = if (mm == null || mm < 0.1) 0 else if (mm < 0.43) 1 else if (mm < 3.7) 2 else 3
  var p = ""
  var n = 0
  if (by != null) {
    p = by.first
    n = max(by.second, lvl)
  } else if (lvl > 0) {
    p = "rain"
    n = lvl
  }
  if (p == "drizzle") return Sign(p, n, fog, bolt, 0, SkyColours.drizzle)
  if (p == "rain") {
    val r = mm ?: 0.0
    var k = 1
    for (i in 1 until DROP_FROM.size) if (r >= DROP_FROM[i]) k = i
    k = max(k, if (by != null) min(3, by.second) else 1)
    val tone = mixSrgb(skyRainColour(max(r, DROP_FROM[k])), Color.White, if (k < 4) 0.12f else 0f)
    return Sign(p, n, fog, bolt, k, tone)
  }
  return Sign(p, n, fog, bolt)
}

/** The code and the rain (mm/h) of an hour, by its start. */
internal data class HourCode(val code: Int?, val mm: Double?)

/**
 * The card's `hourCodes`: the weather code of each hour (`code_hourly`) and its rain (`rain_hourly`), by the start of the hour;
 * without `code_hourly`, the hours of `hourly`.
 */
internal fun hourCodes(p: PointNow, now: Long): Map<Long, HourCode> {
  val codes = HashMap<Long, Int?>()
  val rain = HashMap<Long, Double>()
  p.codeHourly?.let { c ->
    val s = c.intervalMinutes * 60L
    c.code.forEachIndexed { i, v -> if (v != null) codes[c.startUtc + i * s] = v }
  }
  p.rainHourly?.let { r ->
    val s = r.intervalMinutes * 60L
    r.mmPerStep.forEachIndexed { i, v -> if (v != null) rain[r.startUtc + i * s] = v / (s / 3600.0) }
  }
  val out = HashMap<Long, HourCode>()
  for (t in codes.keys + rain.keys) out[t] = HourCode(codes[t], rain[t])
  if (p.codeHourly == null) {
    for (h in HomeBoard.currentHours(p, now)) {
      val had = out[h.timeUtc]
      out[h.timeUtc] = HourCode(had?.code ?: h.weatherCode, had?.mm ?: h.rainMm)
    }
  }
  return out
}

/** A place of a drop in its zone: [x], [y], and its phase [d] (0 to 1) for its fall. */
internal data class DropPlace(val x: Float, val y: Float, val d: Float)

/**
 * The places of a zone [w] × [h]: rows half a step apart one in two, a share of them drawn by a stable seed, at least one (the
 * card's `dropPlaces`).
 */
internal fun dropPlaces(w: Float, h: Float, sx: Float, sy: Float, share: Int, seed: Int, mx: Float, my: Float): List<DropPlace> {
  val out = ArrayList<DropPlace>()
  val rows = max(1, floor((h - 2 * my) / sy).toInt() + 1)
  val free = w - 2 * mx
  if (free < 0) return out
  val n = floor(free / sx).toInt() + 1
  val x0 = mx + (free - (n - 1) * sx) / 2
  val y0 = my + (h - 2 * my - (rows - 1) * sy) / 2
  for (r in 0 until rows) {
    for (j in 0 until n) {
      val x = x0 + j * sx + (if (r % 2 == 1) sx / 2 else 0f)
      if (x > w - mx || seedHash(seed, r, j) % 1000 >= share * 10) continue
      out += DropPlace(x + ((seedHash(seed + 3, j, r) % 100).toInt() - 50) * sx / 400, y0 + r * sy, (seedHash(seed + 9, r, j) % 1000) / 1000f)
    }
  }
  if (out.isEmpty()) out += DropPlace(w / 2, h / 2, 0f)
  return out
}

/** The symbols of a zone of snow or hail ([SIGN_GRID]): rows half a step apart one row in two, a share by strength, at least one. */
internal data class SignPlace(val r: Int, val x: Float, val y: Float)

private val SIGN_GRID = mapOf("rain" to floatArrayOf(8.5f, 8f, 2.5f, 4f, 3.8f), "drizzle" to floatArrayOf(6.5f, 8f, 1.6f, 1.6f, 1.6f), "snow" to floatArrayOf(11f, 10f, 3.7f, 3.7f, 3.7f), "hail" to floatArrayOf(8.5f, 8f, 2.8f, 2.8f, 2.8f))

internal fun signSeeds(p: String, strength: Int, w: Float, h: Float, u: Float, seed: Int): List<SignPlace> {
  val g = (SIGN_GRID[p] ?: SIGN_GRID.getValue("rain")).map { it * u }
  val (sx, sy, dl, dh, db) = g
  val dens = intArrayOf(0, 450, 700, 950).getOrElse(strength) { 0 }
  if (dens == 0 || w < 2 * dl || h < dh + db) return emptyList()
  val rows = floor((h - dh - db) / sy).toInt() + 1
  val y0 = dh + (h - dh - db - (rows - 1) * sy) / 2
  val free = w - 2 * dl
  val places = floor(free / sx).toInt() + 1
  val x0 = dl + (free - (places - 1) * sx) / 2
  val out = ArrayList<SignPlace>()
  for (r in 0 until rows) {
    for (j in 0 until places) {
      var x = x0 + j * sx + (r % 2) * (sx / 2)
      if (x > w - dl || seedHash(seed, r, j) % 1000 >= dens) continue
      x = (x + ((seedHash(seed + 7, j, r) % 1000).toInt() - 500) * sx * 3 / 10_000).coerceIn(dl, w - dl)
      out += SignPlace(r, x, y0 + r * sy)
    }
  }
  if (out.isEmpty()) out += SignPlace(0, w / 2, y0 + (rows / 2) * sy)
  return out
}

/** A pass of the moon that can be drawn: its rise, its top (the transit), its set, its lit part, where its lit side faces. */
internal data class MoonArc(val rise: Long, val top: Long, val set: Long, val lit: Double, val psi: Double, val alt: Double? = null)

/** The passes of the moon with a rise and a set (the card's `moonPasses`): nothing is drawn of the others, nor without them. */
internal fun moonArcs(passes: List<MoonPass>): List<MoonArc> =
  passes.mapNotNull { p ->
    val rise = p.riseUtc ?: return@mapNotNull null
    val set = p.setUtc ?: return@mapNotNull null
    if (rise >= p.transitUtc || p.transitUtc >= set) return@mapNotNull null
    MoonArc(rise, p.transitUtc, set, p.illuminated.coerceIn(0.0, 1.0), p.brightLimbDeg ?: if (p.waxing == true) 90.0 else 270.0, p.altitudeDeg)
  }

/** The height of the moon on its arc, 0 to 1: two half parabolas meeting at its top (the transit is not always halfway). */
internal fun moonShape(p: MoonArc, t: Double): Double {
  if (t <= p.rise || t >= p.set) return 0.0
  val k = if (t < p.top) (p.top - t) / (p.top - p.rise).toDouble() else (t - p.top) / (p.set - p.top).toDouble()
  return 1 - k * k
}

/** The most the moon's height goes to, of the scale of the sun: a tenth over the band for a full moon in winter, never flattened. */
private const val MOON_MOST = 1.2

/** The hour angle of the moon, radians a second (14.49 degrees an hour). */
private const val MOON_TURN = 14.49 * PI / 180 / 3600

/**
 * The real height of the moon, 0 to 1 of [ref] (the highest the sun goes in the year here, the same scale as the sun's arc), 0 at
 * its rise and its set (the card's `moonHeight`). The API gives its height at the transit ([MoonArc.alt]); between, the sine of its
 * height is the one of the transit times (cos H − cos H0) / (1 − cos H0), H its hour angle, which turns 14.49 degrees an hour, H0
 * its value at the rise and at the set (half the time from one to the other): the height of a body of a fixed declination. A pass
 * without its height keeps the old picture (two half parabolas, four fifths of the band). It is not held at the top of the band:
 * the moon goes up to 28.6 degrees from the equator against the sun's 23.44, so a high moon (a full moon in winter) goes a tenth
 * over the band, and its disc stays on its arc (held in the band it sat under the arc's top: asked by the owner, 2026-12-15).
 */
internal fun moonHeight(ref: Double, p: MoonArc, t: Double): Double {
  if (t <= p.rise || t >= p.set) return 0.0
  val up = t < p.top
  val half = (if (up) p.top - p.rise else p.set - p.top).toDouble()
  val k = (if (up) p.top - t else t - p.top) / half
  val alt = p.alt ?: return moonShape(p, t) * 0.8
  val h0 = min(PI * 0.999, MOON_TURN * half)
  val den = 1 - cos(h0)
  if (den < 1e-3) return moonShape(p, t) * (alt / ref)
  val u = (cos(h0 * k) - cos(h0)) / den
  return (asin((sin(alt * PI / 180) * u).coerceIn(0.0, 1.0)) * 180 / PI / ref).coerceIn(0.0, MOON_MOST)
}

/**
 * Whether the moon is lit on its right as seen from the place: the side the API gives at the transit nearest to [now] while the
 * moon grows or wanes as now; without it, a waxing moon is lit on the right north of the equator, on the left south of it (the
 * card's `moonRight`).
 */
internal fun moonRight(p: PointNow, now: Long, waxing: Boolean): Boolean {
  val pass = moonArcs(p.moonPasses).minByOrNull { kotlin.math.abs(it.top - now) }
  val raw = pass?.let { a -> p.moonPasses.firstOrNull { it.transitUtc == a.top } }
  if (pass != null && raw?.waxing == waxing && raw.brightLimbDeg != null) return pass.psi < 180
  return waxing != ((p.lat ?: 0.0) < 0)
}
