package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.scene.SceneWeather
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The mountain in section, at the top of the sheet of a ski area (sketch B of the Montagne page, « la montagne en coupe »,
 * chosen by the author on 2026-12-20, its first piece): the area from its foot to its top at its heights, the 0 °C isotherm of
 * the hour checked against the temperatures ([NearbyBoard.isoOf], never the model's level as it comes), what falls above it and
 * under it as the model says at the top and at the foot, the snow on the ground at the top and at the foot, the bands of the
 * avalanche bulletin at their heights; under it a ribbon of the 72 hours (the precipitation of each hour, the nights) whose one
 * cursor moves the whole section, and three tiles at the hour chosen (the top, the foot, the 10 m wind). Pure: the view only
 * draws what this says.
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
   * the foot, the wind of the top's point (10 m), the larger precipitation of the two points ([mm], for how much is drawn
   * falling and the ribbon) and each point's ([topMm], [footMm], for where it falls; [mmNow] for the hour under way), day or night
   * and the clouds (the top's, the foot's while the top is not read: the same place at another height), the isotherm checked ([iso],
   * null without a level) and the model's weather code at the top and at the foot. Every value null where the API does not give it.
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
    val topCode: Int? = null,
    val footCode: Int? = null,
    val topMm: Double? = null,
    val footMm: Double? = null,
  )

  /** The start of the hour under way. */
  fun hourFrom(now: Long) = now - Math.floorMod(now, 3600L)

  /**
   * The hours of the section from the one under way, 72 at most: those of the top's point, joined to the foot's by their time,
   * never by their place in a list. The hour under way reads `current` (as the tiles of a sheet read it): its temperatures, its
   * feels-like and its wind are those of now, and its isotherm is judged on them ([NearbyBoard.freezingNow]'s rule).
   *
   * With one end read and the other not yet, the hours are those of the end read, every value of the other null: the section
   * is drawn at once and completed when the other comes. The two ends are one read of `/v1/points` at their heights, one turn
   * at the share of `/v1/point` the tab has (four a minute, [fr.auxfilsdesidees.vigie.data.NearbyReader.readHeights]); from a
   * server that does not take the heights, two reads of `/v1/point`, two turns: with three a minute, the second area opened
   * within the minute waited until a minute had gone for its other end (seen on 22/12/2026: the foot of Formiguères 49 s after
   * its top). The wind stays the top's: without the top, none. Empty without either end, or with the foot the same point as
   * the top.
   */
  fun hours(top: PointNow?, foot: PointNow?, now: Long): List<Hour> {
    if (top != null && foot === top) return emptyList()
    val lead = top ?: foot ?: return emptyList()
    val start = hourFrom(now)
    val tops = top?.hours?.associateBy { it.timeUtc }.orEmpty()
    val feet = foot?.hours?.associateBy { it.timeUtc }.orEmpty()
    return lead.hours.filter { it.timeUtc >= start }.sortedBy { it.timeUtc }.take(72).mapIndexed { i, g ->
      val h = tops[g.timeUtc]
      val f = feet[g.timeUtc]
      val first = i == 0 && g.timeUtc == start
      val topC = if (first) top?.tempC ?: h?.tempC else h?.tempC
      val footC = if (first) foot?.tempC ?: f?.tempC else f?.tempC
      val level = f?.freezingLevelM ?: h?.freezingLevelM
      val topCode = if (first) top?.weatherCode ?: h?.weatherCode else h?.weatherCode
      val footCode = if (first) foot?.weatherCode ?: f?.weatherCode else f?.weatherCode
      val topMm = if (first && top != null) mmNow(h?.rainMm, foot ?: top, now) else h?.rainMm
      val footMm = if (first && foot != null) mmNow(f?.rainMm, foot, now) else f?.rainMm
      Hour(
        ts = if (first) now else g.timeUtc,
        topC = topC,
        footC = footC,
        topFeelsC = if (first) top?.feelsLikeC ?: h?.feelsLikeC else h?.feelsLikeC,
        footFeelsC = if (first) foot?.feelsLikeC ?: f?.feelsLikeC else f?.feelsLikeC,
        windKmh = if (first) top?.windKmh ?: h?.windKmh else h?.windKmh,
        gustKmh = if (first) top?.gustKmh ?: h?.gustKmh else h?.gustKmh,
        windDeg = if (first) top?.windDeg ?: h?.windDeg else h?.windDeg,
        mm = listOfNotNull(topMm, footMm).maxOrNull(),
        day = g.isDay,
        cloudPct = g.cloudCoverPct,
        cloudLowPct = g.cloudLowPct,
        iso = NearbyBoard.isoOf(level, topC, top?.elevationM, footC, foot?.elevationM),
        topCode = topCode,
        footCode = footCode,
        topMm = topMm,
        footMm = footMm,
      )
    }
  }

  /**
   * How much falls at an end in the hour under way, [mm] being its forecast: whether something falls is the radar's to say where it was
   * read, at the foot ([p]; the top until the foot is read) for both ends, whose temperatures only tell snow from rain. Rain it sees
   * falls even where the forecast has nothing. Where it sees none, nothing does, unless the weather code of now still has some: the API
   * takes back the model's rain, and leaves the snow, the drizzle and the ice a radar misses. What it saw holds as long as that code,
   * an hour from the read, and not the 20 minutes of its image ([RainNowcast.measuredNow]): on a page that cannot be read again, the
   * amounts of the forecast would then contradict that code again.
   */
  private fun mmNow(mm: Double?, p: PointNow, now: Long): Double? {
    val radar = p.rainSoon?.takeIf { it.wetNowSource == "radar" && abs(now - p.serverUtc) < 3600 }
    return when (radar?.wetNow) {
      null -> mm
      true -> if (wet(mm)) mm else max(0.5, radar.radarMmH ?: 0.0)
      false -> if (SceneWeather.falls(p.weatherCode)) mm else 0.0
    }
  }

  /**
   * The line under the section while one end is not read yet: « Lecture du pied en cours… », or « Pied non lu pour le moment »
   * once its read failed (it is tried again a little later). Null when both ends are read.
   */
  fun waiting(topRead: Boolean, footRead: Boolean, topFailed: Boolean, footFailed: Boolean): String? =
    listOfNotNull(
      if (topRead) null
      else if (topFailed) Lang.pick("Haut non lu pour le moment.", "Top not read for now.")
      else Lang.pick("Lecture du haut en cours…", "Reading the top…"),
      if (footRead) null
      else if (footFailed) Lang.pick("Pied non lu pour le moment.", "Base not read for now.")
      else Lang.pick("Lecture du pied en cours…", "Reading the base…"),
    )
      .takeIf { it.isNotEmpty() }
      ?.joinToString(" ")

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

  /** The weather codes of snow (WMO: snow, snow grains, snow showers), the Home Assistant card's `SNOW_CODES`. */
  private val SNOW_CODES = setOf(71, 73, 75, 77, 85, 86)

  /** Those of the drizzle and of the rain that freeze where they fall. */
  private val FREEZING_CODES = setOf(56, 57, 66, 67)

  /**
   * Whether it snows at an end of the area by its temperature and the model's weather code there, the card's `snowAt`: at 1 °C
   * or under, or a code of snow at 3 °C or under; by the code alone without the temperature; null without either. But rain that
   * freezes is rain, whatever the cold: called snow, its ice would be hidden.
   */
  fun snowAt(c: Double?, code: Int?): Boolean? =
    when {
      code in FREEZING_CODES -> false
      c != null -> c <= 1 || (code in SNOW_CODES && c <= 3)
      code != null -> code in SNOW_CODES
      else -> null
    }

  /**
   * What falls at the hour in a few words, only where something falls, by what [falling] says at each end: « Neige jusqu’au pied »,
   * « Neige en haut, pluie au pied », « Pluie jusqu’en haut » when both are wet; « Neige en haut » or « Pluie en haut » when the foot is
   * dry, « Neige au pied » or « Pluie au pied » when the top is. What the section and the drawing show is said, whatever the
   * temperature: snow falls a little above 0 °C, and rain over snow is what an inversion gives. Rain that freezes has its own name
   * ([word]). Nothing while an end is not read yet ([whole] false), or when what falls at one is not known ([Ends.known]):
   * « Neige en haut » would say the foot dry.
   */
  fun phase(h: Hour, whole: Boolean = true): String? {
    val ends = falling(h)
    if (!whole || !ends.known) return null
    val up = ends.top?.let(::word)
    val down = ends.foot?.let(::word)
    return when {
      up == null -> down?.let { Lang.pick("$it au pied", "$it at the base") }
      down == null -> Lang.pick("$up en haut", "$up up high")
      up != down -> down.replaceFirstChar { it.lowercaseChar() }.let { Lang.pick("$up en haut, $it au pied", "$up up high, $it at the base") }
      ends.top.snow -> Lang.pick("Neige jusqu’au pied", "Snow down to the base")
      else -> Lang.pick("$up jusqu’en haut", "$up up to the top")
    }
  }

  /** What falls at an end in a word: snow, rain, or the name of its code for rain that freezes (« Pluie verglaçante »), as elsewhere in the app. */
  fun word(f: Fallen): String = if (f.snow) Lang.pick("Neige", "Snow") else f.freezing?.let(Words::weather) ?: Lang.pick("Pluie", "Rain")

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

  /** How snow and rain are told apart in the section, said under it when something falls. */
  fun phaseNote(): String =
    Lang.pick(
      "Neige ou pluie d’après le modèle en haut et au pied. La limite pluie-neige se tient en général sous l’iso 0${NBSP}°C.",
      "Snow or rain from the model at the top and at the base. The snow line usually lies below the 0${NBSP}°C level.",
    )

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

  /**
   * The day of the snow model when it is not today's, written by the depth at the top (« modèle du 16 déc. », « modèle
   * d’hier », « 16 Dec model »): Météo-France's model of the snow on the ground is not run every day, and a depth of days ago is not shown as
   * fresh. Null for today's model, or without a date.
   */
  fun groundDate(modelDate: String?, now: Long, offsetS: Int): String? {
    val p = modelDate?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 } ?: return null
    val ts = PlaceBoard.daysOf(p[0], p[1], p[2]) * 86_400L + 43_200L
    val day = PlaceBoard.snowDay(ts, now, offsetS)
    return when (day) {
      Lang.pick("aujourd’hui", "today") -> null
      Lang.pick("hier", "yesterday") -> Lang.pick("modèle d’hier", "yesterday’s model")
      else -> Lang.pick("modèle du $day", "$day model")
    }
  }

  /**
   * The bulletin does not hold at the hour chosen: past its validity, or, without one, at any hour but now. Its bands are not
   * drawn then, and the section says why.
   */
  fun bulletinUntil(b: AvalancheBulletin, ts: Long, now: Long, offsetS: Int): String? {
    val until = b.validUntilUtc
    if (until == null) {
      if (ts <= now) return null
      return Lang.pick("Bulletin d’avalanche sans fin de validité${NBSP}: ses tranches ne sont dessinées que pour maintenant.", "Avalanche bulletin without an end of validity: its bands are drawn for now only.")
    }
    if (ts < until) return null
    // Always with its day: read from another hour, « jusqu’à 18 h » alone would not say which.
    val at = HomeBoard.dayName(HomeBoard.localDay(until, offsetS)) + NBSP + NearbyBoard.hm(until, offsetS)
    return Lang.pick("Bulletin d’avalanche valable jusqu’à $at : ses tranches ne sont plus dessinées.", "Avalanche bulletin valid until $at: its bands are no longer drawn.")
  }

  /** What a screen reader says of the section at the hour; what falls only with both ends read ([whole]). */
  fun aria(h: Hour, footM: Int, topM: Int, now: Long, offsetS: Int, whole: Boolean = true): String =
    listOfNotNull(
      sectionTitle() + " · " + whenLabel(h, now, offsetS),
      phase(h, whole),
      h.iso?.let(::isoLabel),
      h.topC?.let { Lang.pick("${Units.deg(it)} en haut", "${Units.deg(it)} at the top") },
      h.footC?.let { Lang.pick("${Units.deg(it)} au pied", "${Units.deg(it)} at the base") },
    )
      .joinToString(", ")

  // ------------------------------------------------------------------------------------------------------- the tiles

  /** The three tiles at the hour: the top and the foot (temperature, feels-like), the 10 m wind (speed, gusts, where from). */
  fun tiles(h: Hour, footM: Int, topM: Int): List<NearbyBoard.Tile> {
    val out = ArrayList<NearbyBoard.Tile>()
    fun height(key: String, m: Int, t: Double?, feels: Double?) {
      if (t == null) return
      // The height under the value, the key kept short (three tiles a row on a phone of 360 dp), each on its line.
      val more = listOfNotNull(NearbyBoard.metres(m), feels?.let { Lang.pick("ressenti ${Units.deg(it)}", "feels like ${Units.deg(it)}") })
      out += NearbyBoard.Tile(key, Units.deg(t), detail = more.joinToString("\n"), tempC = t, detailTempC = feels)
    }
    height(topWordTile(), topM, h.topC, h.topFeelsC)
    height(footWordTile(), footM, h.footC, h.footFeelsC)
    h.windKmh?.let { w ->
      val more = listOfNotNull(h.windDeg?.let(SeaBoard::from), h.gustKmh?.let { Lang.pick("rafales ${Units.windFigure(it)}", "gusts ${Units.windFigure(it)}") })
      out += NearbyBoard.Tile(windKey(), Units.windFigure(w), Units.windUnit(), more.joinToString("\n"), WindScale.tileTone(w), detailGustKmh = h.gustKmh)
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
   * or to its bottom edge (-1) when the level, or the end the temperatures put it beyond, lies out of it. Where one end alone
   * says it (« 0 °C sous le haut », « 0 °C au-dessus du pied »), the line stays at that end's height ([pinned] false), its arrow
   * pointing the way the isotherm lies from it.
   */
  data class IsoMark(val m: Double, val beyond: Int, val label: String, val pinned: Boolean = beyond != 0)

  fun isoMark(g: NearbyBoard.Iso, s: Span): IsoMark {
    val beyond =
      when {
        g.kind == NearbyBoard.IsoKind.BELOW -> -1
        g.kind == NearbyBoard.IsoKind.ABOVE -> 1
        g.m > s.hi -> 1
        g.m < s.lo -> -1
        else -> 0
      }
    val arrow = if (beyond > 0) " ▲" else if (beyond < 0) " ▼" else ""
    // 0 °C under the top (the foot unknown) or above the foot (the top unknown): at that end, not at an edge of the section.
    val oneEnd = (g.kind == NearbyBoard.IsoKind.BELOW && g.atTop) || (g.kind == NearbyBoard.IsoKind.ABOVE && !g.atTop)
    if (oneEnd) return IsoMark(g.m, beyond, isoLabel(g) + arrow, pinned = false)
    val m = if (beyond > 0) s.hi else if (beyond < 0) s.lo else g.m
    return IsoMark(m, beyond, isoLabel(g) + arrow)
  }

  /** The y (dp) of the line of the isotherm in a pane [h] dp high: at its height, or 22 dp inside the edge it is pinned to. */
  fun isoY(mark: IsoMark, s: Span, h: Float): Float = if (!mark.pinned) s.y(mark.m, h) else if (mark.beyond > 0) 22f else h - 22f

  /**
   * The baseline (dp) of the words of the line of the isotherm at [yIso], the top at [yTop]: over the line, unless they would
   * meet the temperature of the top written just above it (its chip from 23 dp over the top down to it); then under the line,
   * or, when the line crosses that temperature, just over it or just under it, on the side nearer the line. The chip of the
   * words fills from 12,5 dp over their baseline to 4,5 dp under it.
   */
  fun isoWordsBaseline(yIso: Float, yTop: Float): Float {
    val tempTop = yTop - 23f
    val tempBottom = yTop
    if (yIso - 1f <= tempTop || yIso - 18f >= tempBottom) return yIso - 5.5f
    if (yIso + 1f >= tempBottom) return yIso + 13.5f
    return if (yIso < (tempTop + tempBottom) / 2) tempTop - 4.5f else tempBottom + 12.5f
  }

  /** A band of the bulletin in the section: its level, its heights clipped to the section, the height its lower end is written at. */
  data class Band(val level: Int, val lo: Double, val hi: Double, val lowerM: Int?)

  /** The bands to draw at the hour [ts]: the bulletin's while it holds ([bulletinUntil] says nothing), none otherwise. */
  fun bandsAt(b: AvalancheBulletin?, s: Span, ts: Long, now: Long, offsetS: Int): List<Band> =
    if (b == null || bulletinUntil(b, ts, now, offsetS) != null) emptyList() else bands(b, s)

  /** The bands of the bulletin (the parts of the day merged, [NearbyBoard.chartBands]) clipped to the section. */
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

  /** What falls on one side of the line of the isotherm: flakes, flakes and drops mixed, or drops. */
  enum class Fall { FLAKES, MIXED, DROPS }

  /** What falls above the line of the isotherm and under it at the hour; null on a side where nothing falls. */
  data class Falls(val above: Fall?, val under: Fall?)

  /** Whether an end is wet at the hour by its amount: 0,1 mm or more there (unknown: not). */
  fun wet(mm: Double?): Boolean = mm != null && mm >= 0.1

  /** What falls at an end of the area in an hour: how much (mm), as snow or as rain; [freezing]: its code, for rain that freezes where it falls. */
  data class Fallen(val mm: Double, val snow: Boolean, val freezing: Int? = null)

  /**
   * What falls at the top of the area and at its foot in an hour; null at an end where nothing does, or where it is not known
   * ([topKnown], [footKnown] false): no amount is given there, or nothing says whether it is snow or rain.
   */
  data class Ends(val top: Fallen?, val foot: Fallen?, val topKnown: Boolean = true, val footKnown: Boolean = true) {
    val known: Boolean
      get() = topKnown && footKnown
  }

  /**
   * What falls at each end in the hour, as the model says there: its own precipitation ([wet], never the other end's), snow or rain
   * by its temperature and its code ([snowAt]). The one place that says it: the words of the hour ([phase]), the section ([falls]),
   * the bars of the ribbon and the mountain drawn over them ([fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes.mountainWeather]) all
   * read it here, so that none shows rain where another says snow.
   */
  fun falling(h: Hour): Ends {
    val top = fallen(h.topMm, h.topC, h.topCode)
    val foot = fallen(h.footMm, h.footC, h.footCode)
    fun known(mm: Double?, fallen: Fallen?) = mm != null && (fallen != null || !wet(mm))
    return Ends(top, foot, known(h.topMm, top), known(h.footMm, foot))
  }

  /** What falls at an end, [mm] in the hour; however little of it there is, rain that freezes falls: its code is never erased. */
  private fun fallen(mm: Double?, c: Double?, code: Int?): Fallen? {
    val freezing = code.takeIf(FREEZING_CODES::contains)
    return if (mm == null || !(wet(mm) || freezing != null)) null else snowAt(c, code)?.let { Fallen(mm, it, freezing) }
  }

  /** Whether rain freezes at an end at the hour: the longest words of [phase], which take two lines on a phone. */
  fun freezes(h: Hour): Boolean = falling(h).let { it.top?.freezing != null || it.foot?.freezing != null }

  /** How much is drawn falling at the hour, in the section and on the ribbon: the larger amount of the two ends, 0,1 mm for less rain that freezes. */
  fun drawnMm(h: Hour): Double? = if (wet(h.mm)) h.mm else if (falls(h) != null) 0.1 else null

  /**
   * What falls above the line and under it at the hour, by what falls at each end ([falling]): above it the top's (flakes, drops
   * where it rains up there); under it the foot's, flakes and drops mixed where it rains at the foot and snows at the top (the snow
   * line lies somewhere between, the model does not say where). Nothing on the side of an end that is dry, or not known. Null when
   * nothing is drawn falling.
   */
  fun falls(h: Hour): Falls? {
    val (top, foot) = falling(h)
    if (top == null && foot == null) return null
    return Falls(
      above = top?.let { if (it.snow) Fall.FLAKES else Fall.DROPS },
      under = foot?.let { if (it.snow) Fall.FLAKES else if (top?.snow == true) Fall.MIXED else Fall.DROPS },
    )
  }

  /**
   * The altitude what falls turns at, from the top's to the foot's: the isotherm where it cuts the mountain between its foot and
   * its top, placed by the model or by Vigie and not kept in an inversion; else the middle of the mountain, so that each end shows
   * what falls there (never flakes over a top at +2 °C under a line above it).
   */
  fun turnsAtM(h: Hour, footM: Int, topM: Int): Double {
    val g = h.iso
    val cuts = g != null && !g.inversion && (g.kind == NearbyBoard.IsoKind.MODEL || g.kind == NearbyBoard.IsoKind.DERIVED) && g.m > footM && g.m < topM
    return if (cuts) g!!.m else (footM + topM) / 2.0
  }

  /** Where that is in the section (dp, in a pane [paneH] dp high). */
  fun splitY(h: Hour, s: Span, footM: Int, topM: Int, paneH: Float): Float = s.y(turnsAtM(h, footM, topM), paneH)

  /** Whether the [i]th thing falling on a side is a drop rather than a flake ([Fall.MIXED]: one in two). */
  fun drop(f: Fall?, i: Int): Boolean = f == Fall.DROPS || (f == Fall.MIXED && i % 2 == 0)

  /** Whether the section is drawn: its two heights in order and two hours at least, else the two blocks of now stay. */
  fun draws(hours: List<Hour>, footM: Int?, topM: Int?): Boolean = footM != null && topM != null && topM > footM && hours.size >= 2

  // ------------------------------------------------------------------------------------------------------- the motion

  /** How fast snow falls in the section, and rain (dp a second): slow flakes, quick drops. */
  const val SNOW_DPS = 24f
  const val RAIN_DPS = 170f

  /**
   * How the section moves at the hour: [east] the way the wind blows across it (1 to the right, to the east; −1 to the left; 0
   * without a direction, and then nothing is pushed sideways), how far it drifts the snow and the rain sideways ([snowDrift],
   * [rainDrift], dp a second), its [streaks] and their speed, the [clouds] and their speed, and whether the stars [twinkle].
   */
  data class Motion(
    val east: Float,
    val snowDrift: Float,
    val rainDrift: Float,
    val streaks: Int,
    val streakDps: Float,
    val clouds: Int,
    val cloudDps: Float,
    val twinkle: Boolean,
  )

  /**
   * The motion of the hour [h]: the model's wind 10 m above the ground of its cell (never a wind at the top) gives the way and the
   * speed of what it pushes; no streak under 6 km/h nor without a direction, and the clouds stand still there too (nor without a
   * speed); a cloud more each 30 % of the sky covered; the stars twinkle at night under a sky half clear at least.
   */
  fun motion(h: Hour): Motion {
    val w = (h.windKmh ?: 0.0).coerceIn(0.0, 80.0)
    // The wind comes from windDeg and blows the other way: its share to the east is −sin(windDeg).
    val east = h.windDeg?.let { -sin(Math.toRadians(it)) }?.takeIf { abs(it) >= 0.2 }?.let { it.sign } ?: 0.0
    // Under 6 km/h, or without a speed or a direction, nothing is blown: no streak, and the clouds stay where they are.
    val blown = east != 0.0 && w >= 6
    val streaks = if (!blown) 0 else min(6, 1 + (w / 10).toInt())
    val cloud = h.cloudPct ?: 0.0
    return Motion(
      east = east.toFloat(),
      snowDrift = (east * w * 0.5).toFloat(),
      rainDrift = (east * w * 0.3).toFloat(),
      streaks = streaks,
      streakDps = (40 + w * 4).coerceAtMost(140.0).toFloat(),
      clouds = when {
        cloud < 20 -> 0
        cloud < 50 -> 1
        cloud < 80 -> 2
        else -> 3
      },
      cloudDps = if (!blown) 0f else (east * (6 + w * 0.4)).toFloat(),
      twinkle = h.day == false && cloud < 50,
    )
  }

  /**
   * How often a frame starts while the section moves (ms): 30 a second while rain falls in it (quick drops) or the wind streaks
   * fast, 15 else (slow flakes move 1,6 dp a frame, and the phone does half the work).
   */
  fun frameMs(h: Hour, m: Motion): Long {
    val rain = falls(h)?.let { f -> listOfNotNull(f.above, f.under).any { it != Fall.FLAKES } } == true
    return if (rain || (m.streaks > 0 && m.streakDps >= 80f)) 33L else 66L
  }

  /** The time each hour stays on screen while « ▶ 72 h » plays (ms): the 72 hours in about 22 s. */
  const val PLAY_STEP_MS = 300L

  /** The hour a play starts from: the one shown, or the first again when the last is shown. */
  fun playFrom(index: Int, last: Int): Int = if (index >= last) 0 else index.coerceAtLeast(0)

  /** The hour after [index] while playing; null after the last: the play stops there. */
  fun playNext(index: Int, last: Int): Int? = if (index >= last) null else index + 1

  /**
   * The play of the hours: from the one shown ([shown]), the next one each [PLAY_STEP_MS] ([show]) up to the last ([last]); none
   * where the section cannot move ([runs]: out of sight, in the background, the animations off or the battery saver on), where the
   * play stops at once instead of waiting. Returns when the play is over.
   */
  suspend fun play(runs: Boolean, shown: () -> Int, last: Int, show: (Int) -> Unit) {
    if (!runs) return
    while (true) {
      delay(PLAY_STEP_MS)
      show(playNext(shown(), last) ?: return)
    }
  }

  /**
   * The hours a play reads from the hour [index] shown, of the [count] of the ribbon: from it to the last, all of them again when
   * the last is shown ([playFrom]); two at least where there are two.
   */
  fun playHours(index: Int, count: Int): Int = count - playFrom(index, count - 1)

  /** The words of the button for the [hours] a play reads from the hour shown ([playHours]): « ▶ 69 h », « ▶ 12 h », « ❚❚ Pause » while it plays. */
  fun playLabel(playing: Boolean, hours: Int): String = if (playing) Lang.pick("❚❚ Pause", "❚❚ Pause") else "▶ $hours${NBSP}h"

  /**
   * What a screen reader says of the button: « Lire les 69 heures » when the play reads all the [count] hours, « Lire les 12
   * heures restantes » when it starts further on, « Arrêter la lecture des heures » while it plays.
   */
  fun playWords(playing: Boolean, hours: Int, count: Int): String =
    when {
      playing -> Lang.pick("Arrêter la lecture des heures", "Stop playing the hours")
      hours >= count -> Lang.pick("Lire les $hours heures", "Play the $hours hours")
      else -> Lang.pick("Lire les $hours heures restantes", "Play the $hours hours left")
    }

  /** [v] brought back into [lo] … [lo] + [span] (a thing leaving one side comes back on the other). */
  fun wrap(v: Float, lo: Float, span: Float): Float = lo + (((v - lo) % span) + span) % span

  /** One of the things falling, where it is (dp) and whether it is a drop (a flake otherwise). */
  data class Grain(val x: Float, val y: Float, val drop: Boolean)

  /**
   * The [i]th thing falling, [t] seconds on. Each keeps to its side of [limitY], the line of the isotherm, as in the still
   * section: above it from [top] down to the line, under it from the line down to [bottom], and each starts again at the top of
   * its side, so each side holds as many as its height. What it is comes from its side ([falls], [drop]): a flake falls slowly
   * ([SNOW_DPS]) and sways, a drop quickly ([RAIN_DPS]); none on a side where nothing falls (null). Pushed sideways by the wind
   * ([m]), between [x0] and [x1]; at t = 0 each is where the still section drew it.
   */
  fun grain(i: Int, t: Float, x0: Float, x1: Float, top: Float, limitY: Float, bottom: Float, m: Motion, falls: Falls): Grain? {
    val l = limitY.coerceIn(top, bottom)
    val at = top + ((i * 53) % 89) / 89f * (bottom - top)
    val above = at < l
    val drop = drop((if (above) falls.above else falls.under) ?: return null, i)
    val from = if (above) top else l
    val dps = if (drop) RAIN_DPS else SNOW_DPS
    val span = max(0.01f, (if (above) l else bottom) - from)
    val d = wrap(at - from + t * dps, 0f, span)
    val tau = d / dps
    val drift = (if (drop) m.rainDrift else m.snowDrift) * tau
    val wobble = if (drop) 0f else sin(t * 1.3f + i) * 2f
    val x = wrap(x0 + ((i * 73 + 11) % 97) / 97f * (x1 - x0) + drift + wobble, x0, x1 - x0)
    return Grain(x, from + d, drop)
  }

  /** A streak of the wind: the x of its head and of its tail, its y (dp). */
  data class Streak(val head: Float, val tail: Float, val y: Float)

  /** The [i]th streak of the wind, [t] seconds on, crossing from [x0] to [x1] the way the wind blows, between [top] and [bottom]. */
  fun streak(i: Int, t: Float, x0: Float, x1: Float, top: Float, bottom: Float, m: Motion): Streak {
    val len = 16f + (i % 3) * 9f
    val y = top + ((i * 37 + 7) % 53) / 53f * (bottom - top)
    val head = wrap(x0 + ((i * 59 + 23) % 89) / 89f * (x1 - x0) + m.east * m.streakDps * t, x0 - len, x1 - x0 + 2 * len)
    return Streak(head, head - m.east * len, y)
  }

  /** The x (dp) of the middle of the [i]th cloud, [t] seconds on, pushed by the wind across [x0] … [x1] (and a cloud's width past it). */
  fun cloudX(i: Int, t: Float, x0: Float, x1: Float, m: Motion): Float =
    wrap(x0 + ((i * 41 + 17) % 61) / 61f * (x1 - x0) + m.cloudDps * t, x0 - 50f, x1 - x0 + 100f)

  /** How bright the [i]th star is, [t] seconds on: between 0,3 and 1, each at its own pace when the stars twinkle. */
  fun starAlpha(i: Int, t: Float, m: Motion): Float {
    val base = 0.4f + (i % 3) * 0.25f
    return if (m.twinkle) (base * (0.7f + 0.3f * sin(t * (1.4f + (i % 5) * 0.3f) + i * 1.7f))).coerceIn(0.3f, 1f) else base
  }

  // ------------------------------------------------------------------------------------------------------- the ribbon

  /** A bar of the ribbon: an hour's precipitation, [snow] when it snows at the top then (at the foot when the top is dry). */
  data class Bar(val x: Float, val w: Float, val h: Float, val snow: Boolean, val mm: Double)

  /** A word of the ribbon: the name of a day at its noon. */
  data class DayWord(val text: String, val x: Float, val today: Boolean)

  /**
   * The ribbon of the 72 hours in [w] dp: each hour a bar of its precipitation (its height growing as its square root, full from
   * 4 mm), a snow colour (slate in a light theme) where it snows at the top (at the foot when the top is dry), blue for rain;
   * the nights; a line at each midnight of the place and the name of each day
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
        val mm = drawnMm(hr) ?: return@mapIndexedNotNull null
        val tall = max(3f, (sqrt(min(mm, 4.0) / 4.0) * (h - 4)).toFloat())
        val ends = falling(hr)
        val snow = (ends.top ?: ends.foot)?.snow ?: (snowAt(hr.topC, hr.topCode) == true)
        Bar(x(ts[i]) - max(1.5f, bw * 0.35f), max(3f, bw * 0.7f), tall, snow, mm)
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
