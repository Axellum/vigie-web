package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachAirHour
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The living scene of the Mer tab and the table of its hours (sketch B chosen by the author on 2026-12-20, « B par morceaux »,
 * its second piece): the card's scene of the beach (`seaPanorama`) drawn at the hour of the ribbon's cursor and set moving by
 * the data of that hour (the waves come at their period and their height, the water climbs and leaves the sand with the tide,
 * the wind passes in streaks its way and at its strength, the rain falls), the words of that hour under it, and the card's
 * table of the hours (`marineTable`) centred on the hour chosen. Pure: the view ([SceneView], [HoursTableView]) only draws what
 * this says; the scene's frame is a function of the hour's [Moment] and of the seconds the animation has run.
 */
object SeaScene {
  private const val NBSP = '\u00A0'

  private fun hourOf(t: Long) = Math.round(t / 3600.0) * 3600

  private fun hourFrom(now: Long) = now - Math.floorMod(now, 3600L)

  /** The hour of the spot's forecast at [t] (the hour it is in). */
  internal fun seaAt(b: Beach, t: Long): SeaHour? = hourOf(hourFrom(t)).let { h -> b.hours.firstOrNull { hourOf(it.timeUtc) == h } }

  /** The hour of the weather at the beach at [t]. */
  internal fun airAt(b: Beach, t: Long): BeachAirHour? = hourOf(hourFrom(t)).let { h -> b.weather?.hours?.firstOrNull { hourOf(it.timeUtc) == h } }

  /**
   * The height of the tide at [t]: between the two extremes around it on a half cosine (the card's `tideAtTime`), else the
   * hour's own; null without either. Two extremes given at the same time would divide 0 by 0: such a pair is passed over.
   */
  fun tideAt(b: Beach, t: Long): Double? {
    val ex = b.extremes.filter { !it.heightM.isNaN() }.sortedBy { it.timeUtc }
    for (i in 0 until ex.size - 1) {
      val a = ex[i]
      val c = ex[i + 1]
      if (t >= a.timeUtc && t <= c.timeUtc) {
        val k = (t - a.timeUtc).toDouble() / (c.timeUtc - a.timeUtc)
        val v = a.heightM + (c.heightM - a.heightM) * (1 - cos(PI * k)) / 2
        if (v.isFinite()) return v
      }
    }
    return seaAt(b, t)?.tideM?.takeIf { it.isFinite() }
  }

  /**
   * What the scene shows at an hour. [level]: where the water is between the lowest and the highest water of the extremes read
   * (0 the lowest, 1 the highest), 0.5 without them. [wavesM], [periodS]: the waves of the hour, null when the spot gave none:
   * then the sea is drawn without a crest (see [waves]), as the words under it say nothing of it. [windKmh] 0 without wind (no
   * streak). [windWay]: 1 the wind blows from the sea (`onshore`), -1 from the land (`offshore`), 0 along the coast or from a
   * way not given: then no streak and no cloud says a way the data does not.
   */
  data class Moment(
    val tideM: Double?,
    val level: Float,
    val wavesM: Double?,
    val periodS: Double?,
    val windKmh: Double,
    val gustKmh: Double,
    val windWay: Int,
    val rainMm: Double,
    val night: Boolean,
    val clear: Boolean,
    val snow: Boolean = false,
  ) {
    /** Whether the waves are drawn: their height and their period both given. */
    val waves: Boolean get() = wavesM != null && periodS != null

    /** The same sea under the sky of a weather code, that of the icon beside the scene: two sources never show rain and dry at once. */
    fun under(code: Int?): Moment =
      if (code == null) this else copy(rainMm = if (code >= 51) max(rainMm, 0.1) else 0.0, clear = code <= 1, snow = isSnow(code))
  }

  private fun isSnow(code: Int?): Boolean = code != null && (code in 71..77 || code == 85 || code == 86)

  /** The way of the wind against the coast for the scene: 1 from the sea, -1 from the land, 0 along it or not given. */
  fun windWay(rel: String?): Int =
    when (rel?.replace('_', '-')) {
      "onshore" -> 1
      "offshore" -> -1
      else -> 0
    }

  /**
   * Whether the scene moves: on the screen ([seen]), the app in the foreground ([started]), the phone neither asking for less
   * motion ([still]: the animations turned off in its settings) nor saving its battery ([powerSave]). Else it stands where it is.
   */
  fun runs(seen: Boolean, still: Boolean, started: Boolean, powerSave: Boolean): Boolean = seen && started && !still && !powerSave

  /** Whether the phone asks for less motion, from its animator duration scale: 0 when the animations are turned off. */
  fun lessMotion(animatorScale: Float): Boolean = animatorScale == 0f

  /** How long the scene moves after it was last touched or its hour changed, in ms; then it stands until the next touch. */
  const val AWAKE_MS = 30_000L

  /**
   * What wakes the scene, besides a touch: the hour it shows (that of [at], the hour chosen or now). Not the [Moment] itself,
   * which changes each minute with the tide at now and would set the scene moving again every minute (seen on an emulator on
   * 2026-12-21: about 100 frames in the 10 s after its 30 s).
   */
  fun wakeKey(at: Long): Long = hourFrom(at)

  /**
   * The time between the starts of two frames of the scene, in ms: about 15 a second for the swell, the clouds and the grass,
   * which move slowly; about 30 a second under rain, whose drops fall 620 units a second, 41 a frame at 15 a second for drops
   * 18 high, which would jump.
   */
  fun frameMs(rainMm: Double): Long = if (rainMm >= 0.1) 33L else 66L

  /**
   * How far ahead of its time the wait for the next frame ends, in ms: half a frame of a 60 Hz screen. A frame starts at the
   * first refresh of the screen after the wait; ended right at its time, it would most often miss that refresh by a little and
   * start one refresh late (on an emulator on 2026-12-21, a wait of 66 ms after each frame gave about 13 frames a second, and
   * 33 ms under rain about 21).
   */
  const val LEAD_MS = 8L

  /**
   * The wait before asking for the next frame, in ms, so that two frames start [everyMs] apart: [everyMs] less the time gone
   * since the frame began ([begunNs], the frame's time, and [nowNs], on the same clock), less [LEAD_MS]; never below 0.
   */
  fun waitMs(everyMs: Long, begunNs: Long, nowNs: Long): Long = max(0L, everyMs - LEAD_MS - max(0L, nowNs - begunNs) / 1_000_000L)

  /** How often a moving scene reads again whether the phone lets it move (ms), should a change not have been told. */
  const val CHECK_MS = 1_000L

  /** Whether it is time to read that again: [CHECK_MS] or more since [lastNs], at the frame [nowNs] (same clock). */
  fun checkDue(lastNs: Long, nowNs: Long): Boolean = nowNs - lastNs >= CHECK_MS * 1_000_000L

  /**
   * The frames of a moving scene, one after the other until it is cancelled: [frame] waits for the next one and gives the time it
   * begins (ns, [first] that of the scene's start); once a second the scene reads again whether the phone lets it move ([recheck],
   * [checkDue]); the next frame is asked for [every] ms after this one began ([waitMs], [nowNs] on the frames' clock).
   */
  suspend fun frames(
    first: Long,
    frame: suspend () -> Long,
    every: () -> Long,
    nowNs: () -> Long,
    recheck: () -> Unit,
    wait: suspend (Long) -> Unit = { delay(it) },
  ): Nothing {
    var checked = first
    while (true) {
      val begun = frame()
      if (checkDue(checked, begun)) {
        checked = begun
        recheck()
      }
      wait(waitMs(every(), begun, nowNs()))
    }
  }

  /** The [Moment] of [at] (the hour chosen, or now). */
  fun moment(b: Beach, at: Long): Moment {
    val sea = seaAt(b, at)
    val air = airAt(b, at)
    val tide = tideAt(b, at)
    val heights = b.extremes.map { it.heightM }.filter { !it.isNaN() }
    val level =
      if (tide == null || heights.size < 2) 0.5f
      else ((tide - heights.min()) / max(heights.max() - heights.min(), 0.5)).coerceIn(0.0, 1.0).toFloat()
    val wind = sea?.windKmh ?: air?.windKmh ?: 0.0
    val code = air?.weatherCode
    return Moment(
      tideM = tide,
      level = level,
      wavesM = sea?.waveM,
      periodS = sea?.wavePeriodS?.takeIf { it >= 2 },
      windKmh = wind,
      gustKmh = max(wind, sea?.gustKmh ?: air?.gustKmh ?: wind),
      windWay = windWay(sea?.windRelative),
      rainMm = air?.precipMm ?: 0.0,
      night = air?.isDay == false || sea?.daylight == false,
      clear = code != null && code <= 1,
      snow = isSnow(code),
    )
  }

  // ------------------------------------------------------------------------------------- from an hour to another

  /** The height of the scene for its width: the sketch's 720 by 340. */
  const val RATIO = 340f / 720f

  /** How long the scene takes to pass from an hour to another, in ms: short enough to follow a finger on the hours. */
  const val FADE_MS = 240

  /** Where a light of the sky stands: [across] from its rise (0) to its set (1), [high] from the horizon (0) to the top (1), below 0 when it is down. */
  data class Aloft(val across: Float, val high: Float)

  /**
   * The light of the place at an hour: how [dark] it is (0 by day, 1 at the end of the dusk, the sun 7° down), how [deep] the night is
   * after it (0 while the dusk colours the sky, 1 once the sun is 12° down), its [sun] and its [moon].
   */
  data class Light(val dark: Float, val deep: Float, val sun: Aloft, val moon: Aloft?)

  /** The height of a sun or of a moon at the top of the scene, in degrees: the band of the sky's in winter. */
  private const val TOP_DEG = 50.0

  /** How far under the horizon a light that is down is drawn: behind the hills, from where it comes up and goes down. */
  private const val DOWN = -0.35f

  /** The [Light] at [at] over the place of [p], as the band of the sun and of the moon has it; null without its position. */
  fun light(p: PointNow, at: Long): Light? {
    val lat = p.lat ?: return null
    val lon = p.lon ?: return null
    val day = HomeBoard.sunDay(p, at) ?: return null
    fun along(from: Long, to: Long) = ((at - from).toDouble() / (to - from)).coerceIn(0.0, 1.0).toFloat()
    val e = HomeBoard.sunElevation(lat, lon, at)
    val sun = Aloft(if (day.rise != null && day.set != null && day.set > day.rise) along(day.rise, day.set) else 0.5f, (e / TOP_DEG).toFloat().coerceIn(DOWN, 1f))
    val pass = moonArcs(p.moonPasses).minByOrNull { max(0L, max(it.rise - at, at - it.set)) }
    val moon = pass?.let { Aloft(along(it.rise, it.set), if (at > it.rise && at < it.set) moonHeight(TOP_DEG, it, at.toDouble()).toFloat().coerceAtMost(1f) else DOWN) }
    return Light(((1 - e) / 8).coerceIn(0.0, 1.0).toFloat(), ((-6 - e) / 6).coerceIn(0.0, 1.0).toFloat(), sun, moon)
  }

  /**
   * What the scene draws, each thing by how much of it there is (0 none, 1 whole) or by its measure: two hours pass into each other by
   * [between]. Without the [Light] of a place, the sky is that of the hour's day or night and its sun stands where the sketch has it.
   */
  data class Drawn(
    val level: Float,
    val waves: Float,
    val wavesM: Float,
    val periodS: Float?,
    val windKmh: Float,
    val gustKmh: Float,
    val way: Float,
    val rain: Float,
    val snow: Float,
    val dark: Float,
    val deep: Float,
    val clear: Float,
    val sun: Aloft?,
    val moon: Aloft?,
  )

  fun drawn(m: Moment, light: Light? = null): Drawn {
    val falls = m.rainMm >= 0.1
    return Drawn(
      level = m.level,
      waves = if (m.waves) 1f else 0f,
      wavesM = m.wavesM?.toFloat() ?: 0f,
      periodS = m.periodS?.toFloat(),
      windKmh = m.windKmh.toFloat(),
      gustKmh = m.gustKmh.toFloat(),
      way = m.windWay.toFloat(),
      rain = if (falls && !m.snow) 1f else 0f,
      snow = if (falls && m.snow) 1f else 0f,
      dark = light?.dark ?: if (m.night) 1f else 0f,
      deep = light?.deep ?: if (m.night) 1f else 0f,
      clear = if (m.clear) 1f else 0f,
      sun = light?.sun,
      moon = light?.moon,
    )
  }

  /** The scene [k] of the way from [a] to [b]: 0 the first, 1 the second. */
  fun between(a: Drawn, b: Drawn, k: Float): Drawn {
    if (k >= 1f || a == b) return b
    fun mix(x: Float, y: Float) = x + (y - x) * k
    fun mix(x: Aloft?, y: Aloft?) = if (x == null || y == null) y else Aloft(mix(x.across, y.across), mix(x.high, y.high))
    return Drawn(
      level = mix(a.level, b.level),
      waves = mix(a.waves, b.waves),
      wavesM = mix(a.wavesM, b.wavesM),
      // A period not known has no length to come from: the sea keeps the one it has while its waves come or go.
      periodS = if (a.periodS != null && b.periodS != null) mix(a.periodS, b.periodS) else b.periodS ?: a.periodS,
      windKmh = mix(a.windKmh, b.windKmh),
      gustKmh = mix(a.gustKmh, b.gustKmh),
      way = mix(a.way, b.way),
      rain = mix(a.rain, b.rain),
      snow = mix(a.snow, b.snow),
      dark = mix(a.dark, b.dark),
      deep = mix(a.deep, b.deep),
      clear = mix(a.clear, b.clear),
      sun = mix(a.sun, b.sun),
      moon = mix(a.moon, b.moon),
    )
  }

  /**
   * How far what moves in the scene has gone: the waves in periods, the clouds and the wind in units of the drawing. Added up frame
   * after frame ([step]) at the pace of the moment, so that another hour changes their pace and never throws them elsewhere.
   */
  class Run {
    var waves = 0f
      private set

    var clouds = 0f
      private set

    var wind = 0f
      private set

    private var last = 0f

    /** Goes on to [phase], the seconds the scene has moved, at the pace of [d]. */
    fun step(phase: Float, d: Drawn) {
      val s = max(0f, phase - last)
      last = phase
      if (d.periodS != null) waves += s / d.periodS
      clouds += s * d.windKmh / 3.6f * 2.2f * d.way
      wind += s * (40 + d.windKmh * 9) * d.way
    }
  }

  // ---------------------------------------------------------------------------------------------------- the animation

  /** The water running up the sand and back at each wave (the swash), 0 to 1, at the waves' period. */
  fun swash(phase: Float, periodS: Double): Float = (0.5 + 0.5 * sin(2 * PI * phase / periodS)).toFloat()

  /**
   * Where the crest [i] of [n] is between the open sea (0) and the shore (1) after [phase] seconds: one crest a period, the next
   * a third of a period behind.
   */
  fun crest(phase: Float, periodS: Double, i: Int, n: Int = 3): Float {
    val k = phase / periodS + i.toDouble() / n
    return (k - floor(k)).toFloat()
  }

  // -------------------------------------------------------------------------------------------------------- the words

  /** A run of words; [tempC]: a temperature, written in its colour. */
  data class Span(val text: String, val tempC: Double? = null)

  /**
   * The words under the scene, the card's (`seaPanorama`): the sky and the air (the first line, larger), then what the air
   * feels like (now only) and the rain of the hour, the sea (its state, its height, its period), the wind (whence, its speed,
   * its gusts). Only what is known is written: a line with nothing known is left out, never a dash.
   */
  fun words(b: Beach, at: Long, future: Boolean): List<List<Span>> {
    val sea = seaAt(b, at)
    val air = airAt(b, at)
    val w = b.weather
    val code = (if (future) air?.weatherCode else w?.weatherCode ?: air?.weatherCode)
    val temp = if (future) air?.tempC else w?.tempC ?: air?.tempC
    val first = buildList {
      code?.let { add(Span(Words.weather(it))) }
      temp?.let {
        if (isNotEmpty()) add(Span(" · "))
        add(Span(Units.deg(it), it))
      }
    }
    val feels = if (future) null else w?.feelsLikeC
    val rain = air?.precipMm
    val second = buildList {
      feels?.let {
        add(Span(Lang.pick("ressenti ", "feels like ")))
        add(Span(Units.deg(it), it))
      }
      rain?.let {
        if (isNotEmpty()) add(Span(" · "))
        add(Span("${HomeBoard.fmt(it, 1)}${NBSP}mm/h"))
      }
    }
    val third = listOfNotNull(
      sea?.waveM?.let { Lang.pick("Mer ${SeaBoard.seaState(it)}", "${SeaBoard.seaState(it).replaceFirstChar(Char::uppercase)} sea") },
      sea?.waveM?.let { Units.sea(it) },
      sea?.wavePeriodS?.let { "${HomeBoard.fmt(it, 1)}${NBSP}s" },
    ).joinToString(" · ")
    val wind = sea?.windKmh ?: air?.windKmh
    val gust = sea?.gustKmh ?: air?.gustKmh
    val rel = relWord(sea?.windRelative)
    val fourth = listOfNotNull(
      wind?.let {
        val v = Units.speed(it)
        if (rel != null) Lang.pick("vent $rel de $v", "$rel wind of $v") else Lang.pick("vent de $v", "wind of $v")
      },
      gust?.let { Lang.pick("Rafales ${Units.speed(it)}", "Gusts ${Units.speed(it)}") },
    ).joinToString(" · ")
    return listOf(first, second, listOf(Span(third)), listOf(Span(fourth))).filter { l -> l.any { it.text.isNotBlank() } }
  }

  /** The wind against the coast in words (the card's `relWord`): « de mer », « de terre », « le long de la côte »; null else. */
  fun relWord(rel: String?): String? =
    when (rel?.replace('_', '-')) {
      "onshore" -> Lang.pick("de mer", "onshore")
      "offshore" -> Lang.pick("de terre", "offshore")
      "cross-shore" -> Lang.pick("le long de la côte", "cross-shore")
      else -> null
    }

  /** The words of the tide gauge of the scene: « +1,2 m »; null without a tide. */
  fun tideWord(m: Double?): String? = m?.let { "${if (it > 0) "+" else ""}${Units.tide(it)}" }

  /** What the scene says to a screen reader: the same words as under it, read in one go. */
  fun aria(lines: List<List<Span>>): String = lines.joinToString(". ") { l -> l.joinToString("") { it.text } }

  // -------------------------------------------------------------------------------------------------------- the table

  /** A figure of the table; [kind]: the scale of its colour (`temp`, `rain`, `wind`, `gust`, `waves`), null: the text's colour. */
  data class Cell(val text: String, val kind: String? = null, val v: Double? = null)

  /** A column: its hour, the icon of its sky ([kind], null without a code), its figures by row (null: not given). */
  data class Column(val index: Int, val t: Long, val hour: String, val label: String, val kind: String?, val cells: List<Cell?>)

  /** The table: its rows (name and unit), its columns, the hour chosen among them. */
  data class Table(val rows: List<Pair<String, String>>, val columns: List<Column>, val chosen: Int)

  private data class Row(val name: String, val unit: String, val read: (SeaHour?, BeachAirHour?) -> Cell?)

  /**
   * The hours of the ribbon ([hours]) as the card's table of the Beach tab (`marineTable`): the air, the rain, the wind, the
   * gusts, the waves and the tide of each, a row only when one hour of the 72 gives it, an odd number of columns centred on the
   * hour chosen ([index]: 3 on a phone, 5 from 350 dp, 9 at most on a wide card), stopped at the ends of the 72 hours. [w] in dp.
   */
  fun table(b: Beach, hours: List<Long>, index: Int, w: Float, offsetS: Int, wide: Boolean = false): Table? {
    if (hours.isEmpty()) return null
    val one = { v: Double?, d: Int -> v?.let { HomeBoard.fmt(it, d) } }
    val all =
      listOf(
        Row(Lang.pick("Air", "Air"), Units.tempUnit()) { _, a -> a?.tempC?.let { Cell(HomeBoard.fmt(Units.temp.of(it)), "temp", it) } },
        Row(Lang.pick("Pluie", "Rain"), "mm") { _, a -> a?.precipMm?.let { Cell(one(it, 1)!!, "rain", Math.round(it * 10) / 10.0) } },
        Row(Lang.pick("Vent", "Wind"), Units.windUnit()) { s, a -> (s?.windKmh ?: a?.windKmh)?.let { Cell(Units.windFigure(it), "wind", it) } },
        Row(Lang.pick("Rafales", "Gusts"), Units.windUnit()) { s, a -> (s?.gustKmh ?: a?.gustKmh)?.let { Cell(Units.windFigure(it), "gust", it) } },
        Row(Lang.pick("Vagues", "Waves"), Units.seaUnit()) { s, _ -> s?.waveM?.let { Cell(Units.seaFigure(it), "waves", it) } },
        Row(Lang.pick("Marée", "Tide"), Units.seaUnit()) { s, _ -> s?.tideM?.let { Cell(Units.seaFigure(it, 2)) } },
      )
    val sea = hours.map { seaAt(b, it) }
    val air = hours.map { airAt(b, it) }
    val rows = all.filter { r -> hours.indices.any { r.read(sea[it], air[it]) != null } }
    if (rows.isEmpty()) return null
    var n = floor((w - 100) / 50).toInt().coerceIn(3, if (wide) 9 else 5)
    if (n % 2 == 0) n--
    n = min(hours.size, n)
    val chosen = index.coerceIn(0, hours.size - 1)
    val start = (chosen - n / 2).coerceIn(0, max(0, hours.size - n))
    val columns =
      (start until start + n).map { i ->
        val t = hours[i]
        Column(
          index = i,
          t = t,
          hour = HomeBoard.hourOnly(t, offsetS),
          label = "${HomeBoard.dayName(HomeBoard.localDay(t, offsetS))} ${HomeBoard.hourOnly(t, offsetS)}",
          kind = air[i]?.weatherCode?.let { HomeBoard.atNight(HomeBoard.wmoKind(it), air[i]?.isDay) },
          cells = rows.map { it.read(sea[i], air[i]) },
        )
      }
    return Table(rows.map { it.name to it.unit }, columns, chosen)
  }

  /** The steps of the height of the waves (the card's `SCALES.waves`), in colours of their own ([waveTones]). */
  val WAVE_STEPS = doubleArrayOf(0.5, 1.25, 2.5, 4.0)

  /** The step of a height of waves on [WAVE_STEPS]: 0 under the first, 4 from the last. */
  fun waveStep(m: Double): Int = WAVE_STEPS.count { m >= it }

  /** The head of the column of the names of the rows of the table. */
  fun tableHead(): String = Lang.pick("Heure", "Time")
}
