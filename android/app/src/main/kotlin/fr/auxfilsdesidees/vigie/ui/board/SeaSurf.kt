package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.Seabed
import fr.auxfilsdesidees.vigie.data.SeabedDerived
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.Units
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The Surf tab of the Mer page (the card's `pageSurf`, the third piece of sketch B chosen by the author on 2026-12-20): the round
 * of the beach with the swell and the wind turned to where they come from, the note of Vigie of the hour, the swell's angle and
 * the wind against the shore, the tiles, the sea floor in section with where the waves break, what the profile says, the 72
 * hours of the surf and the days. Pure: [SeaSurfView] draws what this says, at the hour chosen on the ribbon.
 */
internal object SeaSurf {
  private const val NBSP = '\u00A0'

  /** A wave breaks where the water is about 1.3 times as deep as it is high (the card's `BREAK_SHARE`, a rule of thumb). */
  const val BREAK_SHARE = 0.78

  /** The foot of the dune, read at +4 m IGN69 (the card's `DUNE_FOOT_M`). */
  const val DUNE_FOOT_M = 4.0

  /**
   * A gap of the survey as wide as this (m) or less is joined by a straight line, drawn as not measured; a wider one is never
   * filled in. Hiding known stretches of 50 m on the 140 surveyed beaches, the line is within 0.8 m of the floor 9 times in 10.
   */
  const val JOINED_M = 50

  /** The heights of the section are drawn this many times larger than its distances, on every beach. */
  const val HEIGHTS_TIMES = 5

  // ---------------------------------------------------------------------------------------------------------- the floor

  /** A stretch the survey did not measure, between two of its points or from its end; [joined] when it is short enough ([JOINED_M]). */
  data class Gap(val fromM: Int, val toM: Int, val joined: Boolean)

  /**
   * One profile of the sea floor as a function of the distance from the spot (m, seaward positive) to a height in metres IGN69
   * ([z]), from [fromM] to [toM]; [index] is its place among the profiles. What the survey did not measure is in [gaps]: [z]
   * joins its two sides over [JOINED_M] at most, and is null in a wider one and past the last point ([lastM]).
   */
  class Floor(val index: Int, val fromM: Int, val toM: Int, val derived: SeabedDerived, val survey: String?, private val p: List<Int?>, private val step: Int) {
    private val known = p.indices.filter { p[it] != null }

    private fun at(i: Int) = fromM + i * step

    /** The first and the last point measured. */
    val firstM: Int = at(known.first())
    val lastM: Int = at(known.last())

    /** What is not measured: between two points, and at each end of the profile. */
    val gaps: List<Gap> =
      listOfNotNull(Gap(fromM, firstM, false).takeIf { firstM > fromM }) +
        known.zipWithNext().filter { (a, b) -> b - a > 1 }.map { (a, b) -> Gap(at(a), at(b), (b - a) * step <= JOINED_M) } +
        listOfNotNull(Gap(lastM, toM, false).takeIf { lastM < toM })

    /** The gap at [d], its two sides measured and so out of it; null where the survey has a value. */
    fun gapAt(d: Double): Gap? = gaps.firstOrNull { d > it.fromM && d < it.toM || (d == it.toM.toDouble() && it.toM > lastM) || (d == it.fromM.toDouble() && it.fromM < firstM) }

    fun z(d: Double): Double? {
      if (d < firstM || d > lastM) return null
      val g = gapAt(d)
      if (g != null && !g.joined) return null
      val a = g?.let { (it.fromM - fromM) / step } ?: min(floor((d - fromM) / step).toInt(), p.size - 1)
      val za = p[a] ?: return null
      if (d == at(a).toDouble()) return za / 10.0
      val b = g?.let { (it.toM - fromM) / step } ?: (a + 1)
      val zb = p[b] ?: return null
      return (za + (zb - za) * (d - at(a)) / ((b - a) * step)) / 10.0
    }

    fun z(d: Int): Double? = z(d.toDouble())
  }

  /**
   * The profile drawn (the card's `seabedOf`): [requested] when it reads, else the one with the fewest values missing, the
   * middle one on a tie; a profile of 8 values or fewer, or with more than half missing, is never drawn. Null without one.
   */
  fun floorOf(s: Seabed?, requested: Int? = null): Floor? {
    if (s == null || s.stepM <= 0) return null
    var best: Triple<Int, Int, Int>? = null // index, missing, |offset|
    s.profiles.forEachIndexed { i, p ->
      if (p.size <= 8 || (requested != null && best?.first == requested)) return@forEachIndexed
      val miss = p.count { it == null }
      val off = abs(s.offsetsM.getOrNull(i) ?: 0)
      if (miss > p.size / 2.0) return@forEachIndexed
      val b = best
      if (i == requested || b == null || miss < b.second || (miss == b.second && off < b.third)) best = Triple(i, miss, off)
    }
    val i = best?.first ?: return null
    val p = s.profiles[i]
    return Floor(i, s.fromM, s.fromM + s.stepM * (p.size - 1), s.derived, s.survey, p, s.stepM)
  }

  /**
   * The edge of the water at [level] (m IGN69), looked for from the spot, which stands on the beach: seaward, the first point under
   * water, when the spot is dry; landward, the last one, when it is not. So a hollow behind the dune is not taken for the sea, nor
   * a rock or a breakwater out at sea for the beach: the surveyed beaches have both. Null when it comes on a stretch not
   * measured, or on neither side.
   */
  fun waterlineAt(f: Floor, level: Double): Int? {
    fun wet(d: Int): Boolean? = f.z(d)?.let { it <= level }
    return when (wet(0)) {
      false -> (1..f.lastM).firstOrNull { wet(it) != false }?.takeIf { wet(it) == true }
      true -> (-1 downTo f.firstM).firstOrNull { wet(it) != true }?.takeIf { wet(it) == false }?.plus(1)
      null -> null
    }
  }

  /** Where the waves break on a profile: at a point of it, farther out than its last one, or where nothing was measured. */
  sealed interface Breaking {
    /** At [m] from the spot, to 5 m. */
    data class At(val m: Int) : Breaking

    /** The water at the last point measured is already too shallow for this swell: it breaks before it gets there. */
    data object Farther : Breaking

    /** A stretch the survey did not measure comes first: nothing is said of where. */
    data object Unknown : Breaking
  }

  /**
   * Where a wave of [hs] metres breaks at the tide [tide]: from the last point measured towards the land, the first one where the
   * water is about 1.3 times as deep as the wave is high.
   */
  fun breakAt(f: Floor, tide: Double, hs: Double): Breaking {
    val depth = hs / BREAK_SHARE
    for (d in f.lastM downTo f.firstM) {
      val z = f.z(d) ?: return Breaking.Unknown
      if (tide - z <= depth) return if (d == f.lastM) Breaking.Farther else Breaking.At((d / 5.0).roundToInt() * 5)
    }
    return Breaking.Unknown
  }

  /** The bar of sand Vigie found (`derived`), 0.25 m high at least; null otherwise. */
  data class Bar(val ampM: Double, val crestM: Int, val of: Int?)

  fun barOf(d: SeabedDerived): Bar? = if (d.barAmplitudeM != null && d.barAmplitudeM >= 0.25 && d.barCrestM != null) Bar(d.barAmplitudeM, d.barCrestM, d.profilesWithBar) else null

  // ---------------------------------------------------------------------------------------------------------- the page

  /** A key of the round: its [tone] (`text` the beach, `rain` the swell, `wind` the wind) and its words. */
  data class Key(val tone: String, val text: String)

  /** A chip: its [parts], its border in [tone]. */
  data class Chip(val parts: List<SeaBoard.Part>, val tone: String)

  /** A choice of profile: its label (« +75 m ») and its heights by step (null: a gap), the one drawn when [on]. */
  data class Profile(val index: Int, val label: String, val heights: List<Int?>, val on: Boolean)

  /**
   * The beach in section: the [floor], the water at [tide] with a swell of [hs] m (null: not known), where it breaks ([breaking],
   * null without a swell), the water's edge at [shoreM] (null: not on this profile). Every distance is from the spot; the words
   * and the drawing count from the water's edge ([fromEdge]).
   */
  data class Cut(val floor: Floor, val tide: Double, val hs: Double?, val breaking: Breaking?, val shoreM: Int?) {
    /** Where the waves break on the profile, never landward of the water's edge; null when it is not on it. */
    val breakM: Int? = (breaking as? Breaking.At)?.m?.let { max(it, shoreM ?: it) }

    /** How far from the water's edge the waves break, to 5 m; null without either. */
    val breakFromEdgeM: Int? = if (breakM == null || shoreM == null) null else ((breakM - shoreM) / 5.0).roundToInt() * 5
  }

  /** Under this height (m) there are next to no waves: nothing is said of where they break. */
  private const val CALM_M = 0.1

  /** A depth or a distance written on the section: its place on the drawing (dp) and its words. */
  data class Mark(val x: Float, val y: Float, val text: String)

  /** A depth: the line from the surface to the floor at [x], from [top] to [y], its figure centred at [textY], [inSand] or in the water; [fromEdge] m from the edge. */
  data class Depth(val fromEdge: Int, val x: Float, val top: Float, val y: Float, val textY: Float, val inSand: Boolean, val text: String)

  /** A stretch not measured, on the drawing: hatched from [top] down when [joined] is false; [word] when « non mesuré » fits on it. */
  data class Blank(val x0: Float, val x1: Float, val top: Float, val joined: Boolean, val word: Boolean)

  /**
   * The drawing of a [Cut] on [w] dp: the distances from [d0] to [d1] m, and the heights at [HEIGHTS_TIMES] times their scale
   * under a head of [head] dp for the two words, whatever the beach. The simple one ([detail] false) shows 490 m, from 90 m
   * landward of the spot (100 when the water's edge is there), moved seaward when the edge or the breaking point would leave it,
   * or the whole profile when it cannot hold both; the detailed one the whole profile to 500 m, with a deeper bottom, the
   * distances under it and « non mesuré » at a touch.
   */
  class Section(val cut: Cut, val w: Float, val detail: Boolean) {
    private val whole: Boolean
    val d1: Int
    val d0: Int

    init {
      val near = if (cut.shoreM != null && cut.shoreM < -85) -100 else -90
      val far = max(near + 490, max((cut.breakM ?: 0) + 25, (cut.shoreM ?: 0) + 100)).coerceAtMost(500)
      // The edge and the breaking point too far apart for 490 m (a very flat beach): the whole profile, as the detailed one.
      whole = detail || (far > near + 490 && cut.shoreM != null && far - 490 > cut.shoreM - 10)
      d1 = if (whole) 500 else far
      d0 = if (whole) near else far - 490
    }

    val head: Float = if (detail) 30f else 34f
    private val top = if (detail) 12.0 else 11.0
    private val bottom = if (detail) -14.0 else -10.0
    private val sx = w / (d1 - d0)
    private val sy = sx * HEIGHTS_TIMES

    /** The height of the drawing, without the distances under it. */
    val h: Float = (head + (top - bottom) * sy).toFloat()

    fun x(d: Double): Float = ((d - d0) * sx).toFloat()

    fun x(d: Int): Float = x(d.toDouble())

    fun y(m: Double): Float = (head + (top - m) * sy).toFloat()

    /** The distance from the spot at [x] dp of the drawing. */
    fun distance(x: Float): Double = d0 + x / sx.toDouble()

    /** The place of a mark of the profile on the drawing, whole at its far end; null landward of it. */
    private fun mark(d: Int?): Float? = d?.let { min(x(it), w - 2) }?.takeIf { it >= 0 }

    val shoreX: Float? = mark(cut.shoreM)
    val breakX: Float? = mark(cut.breakM)

    /** Where the water starts: its edge, else the first point under it from the spot, landward or seaward, else the end of the survey. */
    val waterFrom: Int =
      cut.shoreM ?: run {
        fun wet(d: Int) = cut.floor.z(d)?.let { it <= cut.tide } == true
        if (wet(0)) (0 downTo max(d0, cut.floor.firstM)).takeWhile { wet(it) }.lastOrNull() ?: d0 else (1..d1).firstOrNull { wet(it) } ?: min(cut.floor.lastM, d1)
      }

    /** The surface from [waterFrom] to the end: a swell that grows steeper as the water gets shallow, breaks, and runs up the sand. */
    val surface: List<Pair<Double, Double>> =
      (max(d0, waterFrom - 3)..d1 step 2).map { d ->
        val xb = cut.breakM
        val hs = cut.hs ?: 0.0
        var y = cut.tide
        if (xb == null) {
          y += 0.04 * sin(d * 0.25)
        } else if (d >= xb) {
          val dep = max(cut.tide - (cut.floor.z(d) ?: -9.0), 0.3)
          val ph = (d - xb) / 72.0 * 2 * PI
          y += hs / 2 * min(1.5, max(hs * 1.6 / dep, 1.0).pow(0.25)) * (cos(ph) + 0.3 * cos(2 * ph)) * (1.35 - (d - xb) / 380.0).coerceIn(0.5, 1.0)
        } else {
          y += hs * 0.12 * (d - waterFrom).coerceAtLeast(0) / max(xb - waterFrom, 1) * (1 + sin(d * 0.5))
        }
        d.toDouble() to y
      }

    /** The stretches not measured that the drawing shows; under water they start a little under the surface. */
    val blanks: List<Blank> =
      cut.floor.gaps.filter { it.toM > d0 && it.fromM < d1 }.map { g ->
        val x0 = x(max(g.fromM, d0))
        val x1 = x(min(g.toM, d1))
        val sides = listOfNotNull(cut.floor.z(g.fromM), cut.floor.z(g.toM))
        val land = sides.maxOrNull()?.takeIf { it > cut.tide }
        Blank(x0, x1, land?.let { y(it) } ?: (y(cut.tide) + 6), g.joined, !g.joined && x1 - x0 >= BLANK_WORD_DP)
      }

    /** Every 100 m from the water's edge, the depth of the water now: where it is measured, clear of the breaking point and of the gaps. */
    val depths: List<Depth> =
      (100..500 step 100).mapNotNull { q ->
        val d = (cut.shoreM ?: return@mapNotNull null) + q
        val z = cut.floor.z(d) ?: return@mapNotNull null
        val px = x(d)
        if (px > w - 9 || cut.breakM?.let { abs(d - it) < 22 } == true || blanks.any { px > it.x0 - 16 && px < it.x1 + 16 }) return@mapNotNull null
        val deep = cut.tide - z
        if (deep < 0.5) return@mapNotNull null
        val floorY = y(z)
        val inSand = floorY + 13 <= h
        Depth(q, px, y(cut.tide) + 5, floorY - 1, if (inSand) min(floorY + 13, h - 6) else min(floorY, h) - 6, inSand, metres(deep))
      }

    /** The distances from the water's edge, under the detailed drawing. */
    val axis: List<Mark> =
      if (!detail || cut.shoreM == null) emptyList()
      else (0..500 step 100).filter { x(cut.shoreM + it) in 0f..w - 15 }.map { Mark(x(cut.shoreM + it), h + 13, if (it == 0) "0" else "$it${NBSP}m") }

    /** « haut de plage » on the sand at the left, where the survey stands high enough all along the word. */
    val upper: Mark? = Mark(8f, h - 9, upperBeach()).takeIf { listOf(8f, 90f).all { p -> cut.floor.z(distance(p))?.let { y(it) < h - 24 } == true } && (cut.floor.z(distance(8f)) ?: 0.0) >= DUNE_FOOT_M }

    /**
     * What the drawing adds for a screen reader to the sentence written under it: its title and, on the detailed one, its depths
     * and what is not measured on it.
     */
    fun spoken(): String =
      if (!detail) cutTitle()
      else
        listOf(
          detailTitle(),
          depths.joinToString(", ") { d -> Lang.pick("${d.text} de fond à ${d.fromEdge}${NBSP}m du bord", "${d.text} deep ${d.fromEdge}${NBSP}m from the edge") },
          if (blanks.isEmpty()) "" else Lang.pick("Une partie du fond n’est pas mesurée", "Part of the floor is not measured"),
        ).filter { it.isNotEmpty() }.joinToString(". ")

    /** The stretch not measured under a touch at [px] dp, a finger's width around; null where the floor is known. */
    fun blankAt(px: Float): Blank? = blanks.filter { px >= it.x0 - 12 && px <= it.x1 + 12 }.minByOrNull { abs((it.x0 + it.x1) / 2 - px) }
  }

  /** The width « non mesuré » asks for on a hatched stretch (dp). */
  private const val BLANK_WORD_DP = 68f

  /**
   * Where the words of the water's edge and of the breaking point start, [wa] and [wb] wide on [w]: each centred on its line
   * ([xa], [xb]) when there is room, else one on each side of the two lines; never out of the drawing nor one over the other.
   */
  fun headWords(xa: Float?, xb: Float?, wa: Float, wb: Float, w: Float, gap: Float = 8f): Pair<Float, Float> {
    val edge = 4f
    fun held(x: Float, own: Float) = x.coerceIn(edge, max(edge, w - edge - own))
    if (xa == null || xb == null) return held((xa ?: 0f) - wa / 2, wa) to held((xb ?: 0f) - wb / 2, wb)
    var a = held(xa - wa / 2, wa)
    var b = held(xb - wb / 2, wb)
    if (a + wa + gap <= b) return a to b
    a = held(xa - wa, wa)
    b = held(xb + 2, wb)
    if (a + wa + gap / 2 <= b) return a to b
    a = b - gap - wa
    return if (a >= edge) a to b else edge to edge + wa + gap
  }

  /** A bar of the frieze: the height of the swell ([swellM]), the tone of the note, daylight or night, the tide. */
  data class FriezeHour(val t: Long, val swellM: Double?, val tone: String, val day: Boolean, val tideM: Double?)

  /** The 72 hours of the surf (the card's `surfFrieze`): the bars, the best hour of the daylight ([best], its words). */
  data class Frieze(val hours: List<FriezeHour>, val best: Int?, val bestWords: String?, val dayStarts: List<Pair<Int, String>>)

  /** A day to come: its name (today in the accent), the swell at its highest, the wind's range, its best hour of daylight. */
  data class Day(val name: String, val today: Boolean, val swell: String?, val wind: String?, val best: String?, val bestTone: String)

  data class Page(
    val facingDeg: Double?,
    val swellDeg: Double?,
    val windDeg: Double?,
    val keys: List<Key>,
    val points: Double?,
    val outOf: Double?,
    val chips: List<Chip>,
    val tiles: List<SeaBoard.Tile>,
    val profiles: List<Profile>,
    val cut: Cut?,
    /** The sentence under the section ([fromEdge] of it in bold), or why there is none. */
    val cutWords: String?,
    val indicators: List<Pair<String, String>>,
    val frieze: Frieze?,
    val days: List<Day>,
    /** The years of the survey drawn (« 2020-2022 », from the API's `survey`); null without a survey or a year in it. */
    val surveyYears: String? = null,
    /** The survey's years, its attribution and licence, whole, and « not for navigation », under the detailed section; null without one. */
    val floorCredit: String? = null,
    /** The note at the foot of the tab: the survey only when one is drawn, the breaking point only when it is estimated. */
    val note: String = SeaSurf.note(false, null, false),
  )

  private fun hourOf(t: Long) = Math.round(t / 3600.0) * 3600

  private fun hourFrom(t: Long) = t - Math.floorMod(t, 3600L)

  private fun seaAt(b: Beach, t: Long): SeaHour? = hourOf(hourFrom(t)).let { h -> b.hours.firstOrNull { hourOf(it.timeUtc) == h } }

  /** The verdict of an activity for the hour of [t] (`good`, `possible`, `poor`), else null (the card's `verdictAt`). */
  fun verdictAt(b: Beach, id: String, t: Long): String? =
    b.activities.firstOrNull { it.id == id }?.hours?.firstOrNull { hourOf(it.timeUtc) == hourOf(hourFrom(t)) }?.verdict?.takeIf { it in VERDICTS }

  private val VERDICTS = setOf("good", "possible", "poor")

  private fun verdictWord(v: String): Pair<String, String> =
    when (v) {
      "good" -> Lang.pick("Bon", "Good") to "green"
      "possible" -> Lang.pick("Possible", "Possible") to "yellow"
      else -> Lang.pick("Déconseillé", "Not advised") to "red"
    }

  /** « La plage regarde vers O · 280° ». */
  fun faces(deg: Double): String = Lang.pick("La plage regarde vers ${HomeBoard.sector(deg)} · ${deg.roundToInt()}°", "The beach faces ${HomeBoard.sector(deg)} · ${deg.roundToInt()}°")

  /** The wind against the shore in the colour of the card (`relTone`): from the sea orange, from the land green, along it t2. */
  fun relTone(rel: String?): String =
    when (rel?.replace('_', '-')) {
      "onshore" -> "orange"
      "offshore" -> "green"
      else -> "t2"
    }

  private fun m(v: Double, d: Int) = Units.sea(v, d)

  /**
   * The Surf tab at [at] (the hour chosen on the ribbon, or now); [now] the real time (today is today, whatever the hour
   * chosen); [profile] the profile chosen among those of the floor (null: the card's choice).
   */
  fun page(b: Beach, at: Long, now: Long, offsetS: Int, profile: Int? = null): Page {
    val h = seaAt(b, at)
    val facing = b.spot.facingDeg
    val swellDeg = h?.swellFromDeg
    val windDeg = h?.windFromDeg
    val rel = h?.windRelative
    val keys = buildList {
      facing?.let { add(Key("text", faces(it))) }
      swellDeg?.let { add(Key("rain", Lang.pick("Houle de ${HomeBoard.sector(it)}", "Swell from ${HomeBoard.sector(it)}"))) }
      windDeg?.let { add(Key("wind", Lang.pick("Vent de ${HomeBoard.sector(it)}", "Wind from ${HomeBoard.sector(it)}"))) }
    }
    // the chips: the verdict, the angle of the swell, the wind against the shore
    val chips = buildList {
      verdictAt(b, "surf", at)?.let { v -> verdictWord(v).let { (w, tone) -> add(Chip(listOf(SeaBoard.Part(w, tone, bold = true)), tone)) } }
      h?.swellAngleDeg?.let { a ->
        val (w, tone) = if (a <= 30) Lang.pick("de face", "head-on") to "green" else if (a <= 60) Lang.pick("de biais", "at an angle") to "yellow" else Lang.pick("hors de l’axe", "off the axis") to "red"
        add(Chip(listOf(SeaBoard.Part(Lang.pick("Houle ", "Swell ")), SeaBoard.Part(w, tone, bold = true), SeaBoard.Part(" · ${a.roundToInt()}°")), tone))
      }
      SeaScene.relWord(rel)?.let { w -> add(Chip(listOf(SeaBoard.Part(Lang.pick("Vent ", "Wind ")), SeaBoard.Part(w, relTone(rel), bold = true)), relTone(rel))) }
    }
    // the tiles
    val floor = floorOf(b.seabed, profile)
    val tide = SeaScene.tideAt(b, at)
    val next = b.extremes.firstOrNull { it.timeUtc > at }
    val tiles = buildList {
      h?.swellM?.let { sw ->
        val detail = listOfNotNull(h.swellFromDeg?.let { HomeBoard.sector(it) }, h.swellPowerKwM?.let { "${HomeBoard.fmt(it)}${NBSP}kW/m" }).joinToString(" · ")
        add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Houle", "Swell"))), m(sw, 1) + (h.swellPeriodS?.let { " · ${HomeBoard.fmt(it)}${NBSP}s" } ?: ""), "text", h.swellFromDeg, parts(detail)))
      }
      h?.windKmh?.let { v ->
        val gust = h.gustKmh?.let(SeaBoard::gustParts).orEmpty()
        val detail = gust + parts(SeaScene.relWord(rel)?.let { if (gust.isEmpty()) it else " · $it" }.orEmpty())
        add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Vent", "Wind"))), Units.speed(v), WindScale.tileTone(v), h.windFromDeg, detail))
      }
      tide?.let { tn ->
        // As the card (`marineTrend`): the next high or low water first, the hour's own trend only without one.
        val trend = next?.let { if (it.high) "rising" else "falling" } ?: h?.tideTrend?.takeIf { it == "rising" || it == "falling" }
        val detail = listOfNotNull(
          trend?.let { if (it == "rising") Lang.pick("montante", "rising") else Lang.pick("descendante", "falling") },
          next?.let { "${if (it.high) Lang.pick("pleine mer", "high water") else Lang.pick("basse mer", "low water")} ${HomeBoard.hm(it.timeUtc, offsetS)}" },
        ).joinToString(" · ")
        add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Marée", "Tide"))), "${if (tn > 0) "+" else ""}${Units.tide(tn)}", "text", null, parts(detail)))
      }
      bottomWord(b.spot.bottom)?.let { w ->
        add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Fond", "Bottom"))), w, "text", null, parts(floor?.let { surveyed(surveyYears(it.survey)) }.orEmpty())))
      }
    }
    // the floor in section, and what the profile says
    // The swell; the waves as a whole when there is next to none of it (those of the wind break too).
    val hsBreak = h?.swellM?.takeIf { it >= CALM_M } ?: h?.waveM ?: h?.swellM
    var cut: Cut? = null
    var cutWords: String? = null
    var indicators = emptyList<Pair<String, String>>()
    if (floor != null && tide != null) {
      cut = Cut(floor, tide, hsBreak, hsBreak?.takeIf { it >= CALM_M }?.let { breakAt(floor, tide, it) }, waterlineAt(floor, tide))
      cutWords = breakWords(cut)
      val dv = floor.derived
      val bar = barOf(dv)
      val shore = cut.shoreM
      val d300 = shore?.let { floor.z(it + 300) }
      indicators =
        listOfNotNull(
          dv.upperSlopePct?.let { Lang.pick("Pente du haut de plage", "Slope of the upper beach") to "${HomeBoard.fmt(it, 1)}${NBSP}%" },
          // On the profile drawn: Vigie's `shoreline_m` is the middle one of the five, and could fall on the wrong side of the edge.
          waterlineAt(floor, 0.0)?.let { m -> shore?.let { Lang.pick("Trait de côte (0 m IGN69)", "Shoreline (0 m IGN69)") to edgeWords(m - it) } },
          // Without Vigie's working out of the profiles (`derived`), nothing is said of a bar, found or not.
          if (!dv.given) null
          else
            Lang.pick("Barre de sable", "Sand bar") to
              (bar?.let { b -> "${HomeBoard.fmt(b.ampM, 1)}${NBSP}m" + crestWords(b.crestM, dv.shorelineM) }
                ?: Lang.pick("non repérée", "none found")),
          d300?.let { Lang.pick("Profondeur à 300${NBSP}m du bord", "Depth 300${NBSP}m from the edge") to "${HomeBoard.fmt(max(0.0, tide - it), 1)}${NBSP}m" },
        )
    } else if (floor == null) {
      cutWords = Lang.pick("Pas de levé du fond pour cette plage : la houle et le vent sont donnés, pas la coupe.", "No survey of the sea floor for this beach: the swell and the wind are given, not the section.")
    } else {
      cutWords = Lang.pick("Marée inconnue à cette heure : pas de coupe.", "Tide unknown at this hour: no section.")
    }
    val years = floor?.let { surveyYears(it.survey) }
    return Page(
      facing, swellDeg, windDeg, keys, h?.points, h?.outOf, chips, tiles, profiles(b.seabed, floor), cut, cutWords, indicators, frieze(b, now, offsetS), days(b, now, offsetS),
      surveyYears = years,
      floorCredit = floor?.let { floorCredit(b.seabed, b.spot.bottom) },
      note = note(floor != null, years, estimated(cut)),
    )
  }

  private fun parts(s: String): List<SeaBoard.Part> = if (s.isEmpty()) emptyList() else listOf(SeaBoard.Part(s))

  fun bottomWord(bottom: String?): String? =
    when (bottom) {
      "sand" -> Lang.pick("Sable", "Sand")
      "rock" -> Lang.pick("Roche", "Rock")
      "gravel" -> Lang.pick("Gravier", "Gravel")
      "mixed" -> Lang.pick("Mixte", "Mixed")
      "mud" -> Lang.pick("Vase", "Mud")
      else -> null
    }

  /**
   * The years of a survey as the API gives them (`survey`: « 2020-2022 (September-October 2020, …) »): the first year, or the
   * first run of years, at its head; null without one (then no year is written, none is made up).
   */
  fun surveyYears(survey: String?): String? =
    survey?.let { Regex("""^\s*(\d{4})(?:\s*[-\u2013]\s*(\d{4}))?""").find(it) }?.let { r -> r.groupValues[1] + (r.groupValues[2].takeIf { it.isNotEmpty() }?.let { "-$it" } ?: "") }

  /** « levé 2020-2022 » by the tiles and the profiles; « levé » without its years. */
  fun surveyed(years: String?): String = years?.let { Lang.pick("levé $it", "surveyed $it") } ?: Lang.pick("levé", "surveyed")

  /**
   * The survey under the detailed section: « Levé de 2020-2022 : le sable bouge. » (nothing on the sand of a rocky [bottom]),
   * then its credit, whole (the API's `attribution` and `licence` as it gives them), and « pas pour la navigation » when the
   * survey says so; null without a survey or anything to credit.
   */
  fun floorCredit(s: Seabed?, bottom: String? = null): String? {
    if (s == null) return null
    val parts = listOfNotNull(s.credit?.trim()?.takeIf { it.isNotEmpty() }, s.licence?.trim()?.takeIf { it.isNotEmpty() }) +
      listOfNotNull(if (s.notForNavigation) Lang.pick("pas pour la navigation", "not for navigation") else null)
    if (parts.isEmpty()) return null
    val moves = bottom != "rock"
    val of =
      surveyYears(s.survey)?.let { if (moves) Lang.pick("Levé de $it$NBSP: le sable bouge.", "Survey of $it: the sand moves.") else Lang.pick("Levé de $it.", "Survey of $it.") }
        ?: if (moves) Lang.pick("Levé passé$NBSP: le sable bouge.", "Past survey: the sand moves.") else Lang.pick("Levé passé.", "Past survey.")
    return "$of ${parts.joinToString(" · ")}"
  }

  // ------------------------------------------------------------------------------------------- the words of the section

  /** « à 85 m du bord », « à 10 m du bord, côté terre »: [metres] seaward of the water's edge, now, to 5 m. */
  private fun edgeWords(metres: Int): String {
    val m = (metres / 5.0).roundToInt() * 5
    return when {
      m > 0 -> Lang.pick("à $m${NBSP}m du bord", "$m${NBSP}m from the edge")
      m < 0 -> Lang.pick("à ${-m}${NBSP}m du bord, côté terre", "${-m}${NBSP}m from the edge, landward")
      else -> Lang.pick("au bord de l’eau", "at the water’s edge")
    }
  }

  /** « , crête à 95 m du trait de côte »: both are the middle ones of the five profiles, and so told by each other; empty otherwise. */
  private fun crestWords(crestM: Int, shorelineM: Int?): String {
    val m = (((crestM - (shorelineM ?: return "")) / 5.0).roundToInt() * 5).takeIf { it > 0 } ?: return ""
    return Lang.pick(", crête à $m${NBSP}m du trait de côte", ", crest $m${NBSP}m from the shoreline")
  }

  /** « 165 m du bord », the words of [breakWords] written in bold; null when the distance is not known. */
  fun fromEdge(c: Cut?): String? = c?.breakFromEdgeM?.takeIf { it > 0 && (c.hs ?: 0.0) >= CALM_M }?.let { Lang.pick("$it${NBSP}m du bord", "$it${NBSP}m from the edge") }

  /**
   * Where the waves break, in one sentence. What the survey does not say is said as such, and never as « too little depth »: the
   * swell may break farther out than its last point, or where nothing was measured.
   */
  fun breakWords(c: Cut): String {
    val hs = c.hs ?: return Lang.pick("Hauteur de la houle inconnue : pas de déferlement estimé.", "Swell height unknown: no breaking point estimated.")
    if (hs < CALM_M) return Lang.pick("Presque pas de vagues à cette heure.", "Next to no waves at this hour.")
    val water = "${HomeBoard.fmt(hs / BREAK_SHARE, 1)}${NBSP}m"
    return when (c.breaking) {
      is Breaking.At -> {
        val far = fromEdge(c)
        when {
          far != null -> Lang.pick("Les vagues cassent à environ $far, dans $water d’eau.", "The waves break about $far, in $water of water.")
          c.shoreM != null -> Lang.pick("Les vagues cassent tout au bord de l’eau.", "The waves break right at the water’s edge.")
          else -> Lang.pick("Les vagues cassent dans environ $water d’eau. Le bord de l’eau n’est pas mesuré.", "The waves break in about $water of water. The water’s edge is not measured.")
        }
      }
      Breaking.Farther -> {
        val from = c.shoreM?.let { (c.floor.lastM - it) / 10 * 10 }?.takeIf { it > 0 }
        if (from != null) Lang.pick("Les vagues cassent plus au large que le fond mesuré, à plus de $from${NBSP}m du bord.", "The waves break farther out than the floor measured, more than $from${NBSP}m from the edge.")
        else Lang.pick("Les vagues cassent plus au large que le fond mesuré.", "The waves break farther out than the floor measured.")
      }
      else -> Lang.pick("Où les vagues cassent : inconnu, le fond n’est pas mesuré.", "Where the waves break: unknown, the floor is not measured.")
    }
  }

  /** Whether the section says where the waves break (then the note at the foot calls it an estimate). */
  private fun estimated(c: Cut?): Boolean = c != null && c.breaking is Breaking.At && (c.hs ?: 0.0) >= CALM_M

  private fun metres(v: Double): String = "${v.roundToInt()}${NBSP}m"

  fun edgeWord(): String = Lang.pick("bord de l’eau", "water’s edge")

  fun breaksWord(): String = Lang.pick("les vagues cassent", "the waves break")

  fun upperBeach(): String = Lang.pick("haut de plage", "upper beach")

  fun notMeasured(): String = Lang.pick("non mesuré", "not measured")

  fun scaleWords(): String = Lang.pick("Hauteurs grossies $HEIGHTS_TIMES${NBSP}fois.", "Heights enlarged $HEIGHTS_TIMES${NBSP}times.")

  /** What the hatching and the dashes stand for, when the drawing has some; empty otherwise. */
  fun blankWords(s: Section): String {
    val hatched = s.blanks.any { !it.joined }
    val dashed = s.blanks.any { it.joined }
    return when {
      hatched && dashed -> Lang.pick("Hachures et pointillé : fond non mesuré.", "Hatching and dashes: floor not measured.")
      hatched -> Lang.pick("Hachures : fond non mesuré.", "Hatching: floor not measured.")
      dashed -> Lang.pick("Pointillé : fond non mesuré.", "Dashes: floor not measured.")
      else -> ""
    }
  }

  /** The small line under the simple section, before « Voir le détail »: the hatching is explained there too when it shows. */
  fun simpleWords(s: Section): String = listOf(if (s.blanks.any { !it.joined }) blankWords(s) else "", scaleWords()).filter { it.isNotEmpty() }.joinToString(" ")

  /** The small line under the detailed section. */
  fun detailWords(s: Section): String =
    listOf(
      if (s.depths.isEmpty()) "" else Lang.pick("Les chiffres : la profondeur maintenant.", "The figures: the depth now."),
      blankWords(s),
      Lang.pick("Hauteurs grossies $HEIGHTS_TIMES${NBSP}fois, la même échelle pour toutes les plages.", "Heights enlarged $HEIGHTS_TIMES${NBSP}times, the same scale for every beach."),
    ).filter { it.isNotEmpty() }.joinToString(" ")

  fun detailOpen(): String = Lang.pick("Voir le${NBSP}détail$NBSP›", "See the${NBSP}detail$NBSP›")

  fun detailClose(): String = Lang.pick("Fermer le${NBSP}détail", "Close the${NBSP}detail")

  fun detailTitle(): String = Lang.pick("Le détail", "The detail")

  fun detailRight(): String = Lang.pick("distance depuis le bord de l’eau", "distance from the water’s edge")

  /** The profiles of the floor to choose from (the card's `marineProfiles`): those that read, when there are two at least. */
  fun profiles(s: Seabed?, floor: Floor?): List<Profile> {
    if (s == null || floor == null) return emptyList()
    val list =
      s.profiles.mapIndexedNotNull { i, row ->
        if (row.size <= 8 || row.count { it != null } < row.size / 2.0) return@mapIndexedNotNull null
        val off = s.offsetsM.getOrNull(i)
        Profile(i, off?.let { "${if (it > 0) "+" else ""}$it${NBSP}m" } ?: "${i + 1}", row, floor.index == i)
      }
    return if (list.size > 1) list else emptyList()
  }

  /** The 72 hours of the surf from the hour under way at [now] (the card's `surfFrieze`); null under 6 hours. */
  fun frieze(b: Beach, now: Long, offsetS: Int): Frieze? {
    val from = hourFrom(now)
    val hours = b.hours.filter { hourOf(it.timeUtc) >= from }.sortedBy { it.timeUtc }.take(72)
    if (hours.size < 6) return null
    var best = -1.0
    var bi = -1
    val list =
      hours.mapIndexed { i, x ->
        val day = x.daylight != false
        val share = if (x.points != null && x.outOf != null && x.outOf > 0) x.points / x.outOf else -1.0
        if (x.daylight == true && share > best) {
          best = share
          bi = i
        }
        FriezeHour(x.timeUtc, x.swellM, SeaBoard.pointsTone(x.points, x.outOf), day, x.tideM)
      }
    val starts =
      hours.mapIndexedNotNull { i, x ->
        val local = Math.floorMod(x.timeUtc + offsetS, 86_400L)
        if (i == 0 || local < 3600) i to HomeBoard.dayName(HomeBoard.localDay(x.timeUtc, offsetS)) else null
      }
    val words = if (bi >= 0 && best >= 0) hours[bi].timeUtc.let { t -> Lang.pick("Meilleur : ", "Best: ") + "${HomeBoard.dayName(HomeBoard.localDay(t, offsetS))} ${HomeBoard.hourOnly(t, offsetS)}" } else null
    return Frieze(list, bi.takeIf { it >= 0 && best >= 0 }, words, starts)
  }

  /**
   * The days to come in three lines each (the card's `surfDays`): the swell at its highest, the wind, the best hour of the
   * daylight; the three first days with a swell. Today is the real day ([now]), not the day of the hour chosen.
   */
  fun days(b: Beach, now: Long, offsetS: Int): List<Day> {
    val from = hourFrom(now)
    val by = b.hours.filter { hourOf(it.timeUtc) >= from }.sortedBy { it.timeUtc }.take(72).groupBy { HomeBoard.localDay(it.timeUtc, offsetS) }
    val today = HomeBoard.localDay(now, offsetS)
    return by.entries.filter { (_, v) -> v.any { it.swellM != null } }.take(3).map { (k, v) ->
      val top = v.filter { it.swellM != null }.maxByOrNull { it.swellM!! }
      val winds = v.mapNotNull { it.windKmh }
      val best = v.filter { it.daylight == true && it.points != null && it.outOf != null && it.outOf > 0 }.maxByOrNull { it.points!! / it.outOf!! }
      Day(
        name = if (k == today) Lang.pick("Auj.", "Today") else HomeBoard.dayName(k),
        today = k == today,
        swell = top?.let { t -> m(t.swellM!!, 1) + (t.swellPeriodS?.let { " · ${HomeBoard.fmt(it)}${NBSP}s" } ?: "") },
        wind = winds.takeIf { it.isNotEmpty() }?.let { Lang.pick("Vent ", "Wind ") + "${Units.windFigure(it.min())}–${Units.windFigure(it.max())}" },
        best =
          best?.let {
            Lang.pick("meilleur ", "best ") + "${HomeBoard.hourOnly(it.timeUtc, offsetS)} · ${HomeBoard.fmt(it.points)}/${HomeBoard.fmt(it.outOf)}"
          },
        bestTone = best?.let { SeaBoard.pointsTone(it.points, it.outOf) } ?: "t3",
      )
    }
  }

  fun scoreOf(outOf: Double): String = Lang.pick("sur ${HomeBoard.fmt(outOf)}", "out of ${HomeBoard.fmt(outOf)}")

  fun profilesTitle(): String = Lang.pick("Profils du fond", "Seabed profiles")

  fun cutTitle(): String = Lang.pick("La plage en coupe", "The beach in section")

  fun cutRight(): String = Lang.pick("estimation", "estimate")

  fun worked(): String = Lang.pick("calculé", "worked out")

  fun indicatorsTitle(): String = Lang.pick("Ce que dit le profil", "What the profile says")

  /**
   * The names of the days under the 72 hours on [w] dp, at [fs] dp: the first gives way when it would touch the next (late in
   * the evening, « Dim » and « Lun » side by side), as on the ribbon. The lines of the days stay.
   */
  fun friezeDays(f: Frieze, w: Float, fs: Float = 11f): List<Pair<Int, String>> {
    val s = f.dayStarts
    if (f.hours.isEmpty() || s.size < 2 || s[0].first != 0) return s
    val bw = w / f.hours.size
    return if (3 + s[0].second.length * fs * 0.6f + 4 > s[1].first * bw + 3) s.drop(1) else s
  }

  fun friezeTitle(): String = Lang.pick("Les prochaines heures", "The coming hours")

  fun friezeRight(): String = Lang.pick("houle, note de Vigie, marée", "swell, Vigie’s rating, tide")

  fun daysTitle(): String = Lang.pick("Jour par jour", "Day by day")

  /**
   * The note at the foot of the tab: the survey and its years when a floor is drawn ([floor]), the breaking point when it is
   * estimated on a section ([cut]), and always that the rating is Vigie's and replaces no safety advice.
   */
  fun note(floor: Boolean, years: String?, cut: Boolean): String {
    val survey =
      if (!floor) null
      else
        years?.let { Lang.pick("Le fond est celui d’un levé de $it : une barre de sable bouge en quelques jours après une tempête.", "The sea floor is that of a survey of $it: a sand bar moves within days of a storm.") }
          ?: Lang.pick("Le fond est celui d’un levé passé : une barre de sable bouge en quelques jours après une tempête.", "The sea floor is that of a past survey: a sand bar moves within days of a storm.")
    val rest =
      if (cut) Lang.pick("Le déferlement est une estimation, la note est calculée par Vigie : ni l’un ni l’autre ne remplacent les consignes de sécurité.", "The breaking point is an estimate and the rating is worked out by Vigie: neither replaces safety advice.")
      else Lang.pick("La note est calculée par Vigie : elle ne remplace pas les consignes de sécurité.", "The rating is worked out by Vigie: it does not replace safety advice.")
    return listOfNotNull(survey, rest).joinToString(" ")
  }

  /** The tabs of the beach (the card's `.mc-switch`): Plage, Surf, Vent. */
  fun tabs(): List<Pair<String, String>> = listOf("plage" to Lang.pick("Plage", "Beach"), "surf" to "Surf", "wind" to Lang.pick("Vent", "Wind"))
}
