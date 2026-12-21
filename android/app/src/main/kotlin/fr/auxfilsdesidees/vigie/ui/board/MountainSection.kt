package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SnowDepth
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The mountain in section, at the top of the sheet of a ski area (sketch B of the Montagne page, « la montagne en coupe »,
 * chosen by the author on 2026-12-20, its first piece): the area from its foot to its top at its heights, the 0 °C isotherm of
 * the hour checked against the temperatures ([NearbyBoard.isoOf], never the model's level as it comes), the snow falling above
 * it and the rain below, the snow on the ground at the top and at the foot, the bands of the avalanche bulletin at their
 * heights; under it a ribbon of the 72 hours (the precipitation of each hour, the nights) whose one cursor moves the whole
 * section, and three tiles at the hour chosen (the top, the foot, the 10 m wind). Pure: the view only draws what this says.
 *
 * No request of its own: the points of the top and of the foot, the bulletin and the snow on the ground the sheet already reads.
 * The wind is the model's 10 m above the ground of its cell, never the summit's or the ridge's (the study of 2026-12-21), and is
 * never drawn at the height of the top.
 */
internal object MountainSection {
  private const val NBSP = '\u00A0'

  // --------------------------------------------------------------------------------------------------------------- hours

  /**
   * An hour of the section: [ts] its start ([now] for the hour under way), the temperatures and the feels-like at the top and at
   * the foot, the wind of the top's point (10 m), the larger precipitation of the two points, day or night, the clouds, and the
   * isotherm checked ([iso], null without a level). Every value null where the API does not give it.
   */
  data class Hour(
    val ts: Long,
    val topC: Double?,
    val footC: Double?,
    val topFeelsC: Double?,
    val footFeelsC: Double?,
    val windKmh: Double?,
    val gustKmh: Double?,
    val windDeg: Double?,
    val mm: Double?,
    val day: Boolean?,
    val cloudPct: Double?,
    val cloudLowPct: Double?,
    val iso: NearbyBoard.Iso?,
  )

  /** The start of the hour under way. */
  fun hourFrom(now: Long) = now - Math.floorMod(now, 3600L)

  /**
   * The hours of the section from the one under way, 72 at most: those of the top's point, joined to the foot's by their time,
   * never by their place in a list. The hour under way reads `current` (as the tiles of a sheet read it): its temperatures, its
   * feels-like and its wind are those of now, and its isotherm is judged on them ([NearbyBoard.freezingNow]'s rule). Empty
   * without the top or the foot.
   */
  fun hours(top: PointNow?, foot: PointNow?, now: Long): List<Hour> {
    if (top == null || foot == null || foot === top) return emptyList()
    val start = hourFrom(now)
    val feet = foot.hours.associateBy { it.timeUtc }
    return top.hours.filter { it.timeUtc >= start }.sortedBy { it.timeUtc }.take(72).mapIndexed { i, h ->
      val f = feet[h.timeUtc]
      val first = i == 0 && h.timeUtc == start
      val topC = if (first) top.tempC ?: h.tempC else h.tempC
      val footC = if (first) foot.tempC ?: f?.tempC else f?.tempC
      val level = f?.freezingLevelM ?: h.freezingLevelM
      Hour(
        ts = if (first) now else h.timeUtc,
        topC = topC,
        footC = footC,
        topFeelsC = if (first) top.feelsLikeC ?: h.feelsLikeC else h.feelsLikeC,
        footFeelsC = if (first) foot.feelsLikeC ?: f?.feelsLikeC else f?.feelsLikeC,
        windKmh = if (first) top.windKmh ?: h.windKmh else h.windKmh,
        gustKmh = if (first) top.gustKmh ?: h.gustKmh else h.gustKmh,
        windDeg = if (first) top.windDeg ?: h.windDeg else h.windDeg,
        mm = listOfNotNull(h.rainMm, f?.rainMm).maxOrNull(),
        day = h.isDay,
        cloudPct = h.cloudCoverPct,
        cloudLowPct = h.cloudLowPct,
        iso = NearbyBoard.isoOf(level, topC, top.elevationM, footC, foot.elevationM),
      )
    }
  }

  // ------------------------------------------------------------------------------------------------------- the words

  fun sectionTitle(): String = Lang.pick("La montagne en coupe", "The mountain in section")

  /** « Maintenant · Dim 21 h » for the hour under way, « Lun 14 h » for an hour to come. */
  fun whenLabel(h: Hour, now: Long, offsetS: Int): String {
    val day = HomeBoard.dayName(HomeBoard.localDay(h.ts, offsetS))
    val at = "$day$NBSP${HomeBoard.hourOnly(h.ts, offsetS)}"
    return if (h.ts <= now) Lang.pick("Maintenant", "Now") + " · " + at else at
  }

  /** A height to 100 m, as the tile of the 0 °C isotherm writes it (« 1 400 m »). */
  fun hundreds(m: Double): String = NearbyBoard.metres((m / 100).roundToInt() * 100)

  /**
   * What falls at the hour, in a few words: « Sec » under 0,1 mm; else by the isotherm of the hour, snow above it and rain below:
   * « Neige jusqu’au pied », « Pluie jusqu’en haut », « Neige en haut, pluie sous 1 400 m » (« ≈ 1 400 m » where Vigie placed it).
   * Without an isotherm, the precipitation alone. Null without the precipitation of the hour: nothing is said of it.
   */
  fun phase(h: Hour, footM: Int, topM: Int): String? {
    val mm = h.mm ?: return null
    if (mm < 0.1) return Lang.pick("Sec", "Dry")
    val g = h.iso ?: return Lang.pick("Précipitations ${HomeBoard.fmt(mm, 1)}${NBSP}mm", "Precipitation ${HomeBoard.fmt(mm, 1)}${NBSP}mm")
    return when (val lim = limit(g, footM, topM)) {
      Limit.SnowAll -> Lang.pick("Neige jusqu’au pied", "Snow down to the base")
      Limit.RainAll -> Lang.pick("Pluie jusqu’en haut", "Rain up to the top")
      is Limit.At -> {
        val at = (if (g.kind == NearbyBoard.IsoKind.DERIVED) "≈$NBSP" else "") + hundreds(lim.m)
        Lang.pick("Neige en haut, pluie sous $at", "Snow up high, rain below $at")
      }
    }
  }

  /** Where the snow stops falling at the hour: all the way down, nowhere on the area, or at a height between its foot and its top. */
  sealed class Limit {
    data object SnowAll : Limit()

    data object RainAll : Limit()

    data class At(val m: Double) : Limit()
  }

  /** The limit of an isotherm on an area from [footM] to [topM]: under the foot, snow everywhere; above the top, rain everywhere. */
  fun limit(g: NearbyBoard.Iso, footM: Int, topM: Int): Limit =
    when {
      g.kind == NearbyBoard.IsoKind.BELOW -> Limit.SnowAll
      g.kind == NearbyBoard.IsoKind.ABOVE -> Limit.RainAll
      g.m <= footM -> Limit.SnowAll
      g.m >= topM -> Limit.RainAll
      else -> Limit.At(g.m)
    }

  /**
   * The words of the line of the isotherm in the section: « 0 °C · 2 100 m », « ≈ 0 °C · 1 400 m » where Vigie placed it,
   * « 0 °C sous le pied » or « 0 °C au-dessus du haut » where the temperatures say it is beyond an end.
   */
  fun isoLabel(g: NearbyBoard.Iso): String =
    when (g.kind) {
      NearbyBoard.IsoKind.MODEL -> "0${NBSP}°C · ${hundreds(g.m)}"
      NearbyBoard.IsoKind.DERIVED -> "≈${NBSP}0${NBSP}°C · ${hundreds(g.m)}"
      else -> NearbyBoard.isoSaid(g)
    }

  /** The notes under the section at the hour: why its isotherm is not the model's, or the model's kept in an inversion. */
  fun isoNote(g: NearbyBoard.Iso?): String? =
    when {
      g == null -> null
      g.inversion ->
        Lang.pick("Plus froid au pied qu’en haut (inversion)${NBSP}: l’iso 0 reste celle du modèle.", "Colder at the base than at the top (inversion): the 0°C level stays the model’s.")
      g.kind == NearbyBoard.IsoKind.DERIVED ->
        Lang.pick("≈${NBSP}: iso 0 placée par Vigie entre les températures du pied et du haut, celle du modèle les contredisant.", "≈: 0°C level placed by Vigie between the temperatures of the base and of the top, the model’s contradicting them.")
      g.kind == NearbyBoard.IsoKind.BELOW || g.kind == NearbyBoard.IsoKind.ABOVE ->
        Lang.pick("Iso 0 d’après les températures du pied et du haut, celle du modèle les contredisant.", "0°C level from the temperatures of the base and of the top, the model’s contradicting them.")
      else -> null
    }

  /** How snow and rain are told apart in the section: an estimate of Vigie, said under it when the hour is wet. */
  fun phaseNote(): String =
    Lang.pick("Neige au-dessus de l’iso 0 de l’heure, pluie en dessous${NBSP}: une estimation de Vigie.", "Snow above the 0${NBSP}°C level of the hour, rain below: Vigie’s estimate.")

  /** The note at the foot of the section: the shape is a sketch, its heights are true. */
  fun schematic(): String = Lang.pick("profil schématique", "schematic profile")

  /** The clouds of the hour in a few words (« nuages bas 100 % », « nuages 40 % »); null without them. */
  fun cloudWords(h: Hour): String? {
    val low = h.cloudLowPct
    val all = h.cloudPct
    return when {
      low != null && low >= 60 -> Lang.pick("nuages bas ${HomeBoard.fmt(low)}${NBSP}%", "low clouds ${HomeBoard.fmt(low)}${NBSP}%")
      all != null -> Lang.pick("nuages ${HomeBoard.fmt(all)}${NBSP}%", "clouds ${HomeBoard.fmt(all)}${NBSP}%")
      else -> null
    }
  }

  /** « haut » and « pied » beside their heights on the left of the section. */
  fun topWord(): String = Lang.pick("haut", "top")

  fun footWord(): String = Lang.pick("pied", "base")

  /** « 1,3 m au sol », « 8 cm au sol », « pas de neige » (a depth of 0 is known: no snow). */
  fun groundWords(cm: Double): String =
    if (cm < 0.5) NearbyBoard.noSnowLabel() else Lang.pick("${PlaceBoard.snowDepth(cm)} au sol", "${PlaceBoard.snowDepth(cm)} on the ground")

  /** The bulletin is past its validity at the hour chosen: its bands are not drawn, and the section says until when it held. */
  fun bulletinUntil(b: AvalancheBulletin, ts: Long, now: Long, offsetS: Int): String? {
    val until = b.validUntilUtc ?: return null
    if (ts < until) return null
    // Always with its day: read from another hour, « jusqu’à 18 h » alone would not say which.
    val at = HomeBoard.dayName(HomeBoard.localDay(until, offsetS)) + NBSP + NearbyBoard.hm(until, offsetS)
    return Lang.pick("Bulletin d’avalanche valable jusqu’à $at : ses tranches ne sont plus dessinées.", "Avalanche bulletin valid until $at: its bands are no longer drawn.")
  }

  /** What a screen reader says of the section at the hour. */
  fun aria(h: Hour, footM: Int, topM: Int, now: Long, offsetS: Int): String =
    listOfNotNull(
      sectionTitle() + " · " + whenLabel(h, now, offsetS),
      phase(h, footM, topM),
      h.iso?.let(::isoLabel),
      h.topC?.let { Lang.pick("${HomeBoard.fmt(it)}° en haut", "${HomeBoard.fmt(it)}° at the top") },
      h.footC?.let { Lang.pick("${HomeBoard.fmt(it)}° au pied", "${HomeBoard.fmt(it)}° at the base") },
    )
      .joinToString(", ")

  // ------------------------------------------------------------------------------------------------------- the tiles

  /** The three tiles at the hour: the top and the foot (temperature, feels-like), the 10 m wind (speed, gusts, where from). */
  fun tiles(h: Hour, footM: Int, topM: Int): List<NearbyBoard.Tile> {
    val out = ArrayList<NearbyBoard.Tile>()
    fun height(key: String, m: Int, t: Double?, feels: Double?) {
      if (t == null) return
      // The height under the value, the key kept short (three tiles a row on a phone of 360 dp), each on its line.
      val more = listOfNotNull(NearbyBoard.metres(m), feels?.let { Lang.pick("ressenti ${HomeBoard.fmt(it)}°", "feels like ${HomeBoard.fmt(it)}°") })
      out += NearbyBoard.Tile(key, "${HomeBoard.fmt(t)}°", detail = more.joinToString("\n"), tempC = t, detailTempC = feels)
    }
    height(topWordTile(), topM, h.topC, h.topFeelsC)
    height(footWordTile(), footM, h.footC, h.footFeelsC)
    h.windKmh?.let { w ->
      val more = listOfNotNull(h.windDeg?.let(SeaBoard::from), h.gustKmh?.let { Lang.pick("rafales ${HomeBoard.fmt(it)}", "gusts ${HomeBoard.fmt(it)}") })
      out += NearbyBoard.Tile(windKey(), HomeBoard.fmt(w), "km/h", more.joinToString("\n"), "wind")
    }
    return out
  }

  /** The keys of the tiles of the top and of the foot. */
  fun topWordTile(): String = Lang.pick("Haut", "Top")

  fun footWordTile(): String = Lang.pick("Pied", "Base")

  /** « Vent (10 m) »: the model's wind 10 m above the ground of its cell, never « au sommet ». */
  fun windKey(): String = Lang.pick("Vent (10${NBSP}m)", "Wind (10${NBSP}m)")

  // ---------------------------------------------------------------------------------------------------- the geometry

  /** The heights the section spans: room under the foot and over the top, a span of 500 m at least (the sketch's). */
  data class Span(val lo: Double, val hi: Double) {
    /** The y (dp) of a height in a section [h] dp high, its top margin 14 dp and its bottom one 16 dp. */
    fun y(z: Double, h: Float): Float = (14 + (h - 30) * (1 - (z - lo) / (hi - lo))).toFloat()
  }

  fun span(footM: Int, topM: Int): Span {
    val s = max(500.0, (topM - footM).toDouble())
    return Span(footM - max(200.0, s * 0.22), topM + max(350.0, s * 0.42))
  }

  /**
   * Where the line of the isotherm goes: [m] its height inside the section ([beyond] 0), or pinned to its top edge ([beyond] 1)
   * or to its bottom edge (-1) when the level, or the end the temperatures put it beyond, lies out of it.
   */
  data class IsoMark(val m: Double, val beyond: Int, val label: String)

  fun isoMark(g: NearbyBoard.Iso, s: Span): IsoMark {
    val beyond =
      when {
        g.kind == NearbyBoard.IsoKind.BELOW -> -1
        g.kind == NearbyBoard.IsoKind.ABOVE -> 1
        g.m > s.hi -> 1
        g.m < s.lo -> -1
        else -> 0
      }
    val m = if (beyond > 0) s.hi else if (beyond < 0) s.lo else g.m
    return IsoMark(m, beyond, isoLabel(g) + (if (beyond > 0) " ▲" else if (beyond < 0) " ▼" else ""))
  }

  /** A band of the bulletin in the section: its level, its heights clipped to the section, the height its lower end is written at. */
  data class Band(val level: Int, val lo: Double, val hi: Double, val lowerM: Int?)

  /** The bands of the bulletin (the parts of the day merged, [NearbyBoard.chartBands]) clipped to the section; none past it. */
  fun bands(b: AvalancheBulletin?, s: Span): List<Band> =
    b?.let(NearbyBoard::chartBands).orEmpty().filter { it.level in 1..5 }.mapNotNull { r ->
      val lo = max(r.lowerM?.toDouble() ?: s.lo, s.lo)
      val hi = min(r.upperM?.toDouble() ?: s.hi, s.hi)
      if (hi <= lo) null else Band(r.level, lo, hi, r.lowerM?.takeIf { it > s.lo && it < s.hi })
    }

  /**
   * The snow on the ground along the slope: each level of the model from the foot to the top with snow, its depth in cm (the
   * levels the API gives, never one made up), and the depths at the top and at the foot (the levels nearest each).
   */
  data class Ground(val levels: List<Pair<Int, Double>>, val topCm: Double?, val footCm: Double?)

  fun ground(snow: SnowDepth?, footM: Int, topM: Int): Ground? {
    val lv = snow?.levels?.sortedBy { it.elevationM }?.takeIf { it.isNotEmpty() } ?: return null
    val near = { m: Int -> lv.minByOrNull { abs(it.elevationM - m) }?.depthCm }
    return Ground(lv.filter { it.depthCm > 0 && it.elevationM in (footM - 50)..(topM + 50) }.map { it.elevationM to it.depthCm }, near(topM), near(footM))
  }

  /** How many flakes or drops fall at the hour: none under 0,1 mm, more with it (the sketch's, 70 at most). */
  fun fallCount(mm: Double?): Int = if (mm == null || mm < 0.1) 0 else min(70, (14 + mm * 22).roundToInt())

  /** The height under which rain falls in the section at the hour (snow above it); null without an isotherm. */
  fun rainUnder(g: NearbyBoard.Iso?, footM: Int, topM: Int, s: Span): Double? =
    g?.let {
      when (val l = limit(it, footM, topM)) {
        Limit.SnowAll -> s.lo
        Limit.RainAll -> s.hi
        is Limit.At -> l.m
      }
    }

  // ------------------------------------------------------------------------------------------------------- the ribbon

  /** A bar of the ribbon: an hour's precipitation, [snow] when snow falls at the top then. */
  data class Bar(val x: Float, val w: Float, val h: Float, val snow: Boolean)

  /** A word of the ribbon: the name of a day at its noon. */
  data class DayWord(val text: String, val x: Float, val today: Boolean)

  /**
   * The ribbon of the 72 hours in [w] dp: each hour a bar of its precipitation (its height growing as its square root, full from
   * 4 mm), white for snow at the top, blue for rain; the nights; a line at each midnight of the place and the name of each day
   * at its noon. [h] is the height of the band of the bars.
   */
  data class Ribbon(val w: Float, val h: Float, val hours: List<Long>, val bars: List<Bar>, val nights: List<Pair<Float, Float>>, val midnights: List<Float>, val days: List<DayWord>) {
    /** The middle of the hour [index], where the cursor stands. */
    fun x(index: Int): Float = xOf(hours[index])

    fun xOf(t: Long): Float = ((t - (hours.first() - 1800)).toFloat() / span()) * w

    /** The hour under [x] (dp): the one whose middle is the nearest. */
    fun indexAt(x: Float): Int = hours.indices.minBy { abs(xOf(hours[it]) - x) }

    private fun span(): Float = (hours.last() + 1800 - (hours.first() - 1800)).toFloat()
  }

  /** The hours of the ribbon: their starts, the one under way at its start (not at now), so that each is an hour wide. */
  fun ribbonHours(hours: List<Hour>, now: Long): List<Long> = hours.map { if (it.ts == now) hourFrom(now) else it.ts }

  fun ribbon(hours: List<Hour>, now: Long, offsetS: Int, footM: Int, topM: Int, w: Float, h: Float = 30f): Ribbon? {
    if (hours.size < 2) return null
    val ts = ribbonHours(hours, now)
    val a0 = ts.first() - 1800
    val span = (ts.last() + 1800 - a0).toFloat()
    fun x(t: Long) = ((t - a0) / span) * w
    val bw = 3600f / span * w
    val bars =
      hours.mapIndexedNotNull { i, hr ->
        val mm = hr.mm?.takeIf { it >= 0.1 } ?: return@mapIndexedNotNull null
        val tall = max(3f, (sqrt(min(mm, 4.0) / 4.0) * (h - 4)).toFloat())
        val snow = hr.iso?.let { limit(it, footM, topM) != Limit.RainAll } ?: ((hr.topC ?: 1.0) <= 0.0)
        Bar(x(ts[i]) - max(1.5f, bw * 0.35f), max(3f, bw * 0.7f), tall, snow)
      }
    val nights = ArrayList<Pair<Float, Float>>()
    hours.forEachIndexed { i, hr -> if (hr.day == false) nights += (x(ts[i]) - bw / 2) to bw }
    val today = HomeBoard.localDay(now, offsetS)
    val midnights = ts.filterIndexed { i, t -> i > 0 && Math.floorMod(t + offsetS, 86_400L) < 3600 }.map(::x)
    val days =
      ts.filter { Math.floorMod(it + offsetS, 86_400L) / 3600 == 12L }.map { t ->
        val d = HomeBoard.localDay(t, offsetS)
        DayWord(HomeBoard.dayName(d), x(t), d == today)
      }
    return Ribbon(w, h, ts, bars, nights, midnights, days)
  }

  /** The words of the ribbon for a screen reader. */
  fun ribbonAria(): String = Lang.pick("Précipitations des 72 heures, neige ou pluie", "Precipitation of the 72 hours, snow or rain")
}
