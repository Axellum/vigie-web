package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.Seabed
import fr.auxfilsdesidees.vigie.data.SeabedDerived
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.Units
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

  // ---------------------------------------------------------------------------------------------------------- the floor

  /**
   * One profile of the sea floor as a function of the distance from the spot (m, seaward positive) to a height in metres IGN69
   * ([z], null where the survey has none: never filled in), from [fromM] to [toM]; [index] is its place among the profiles.
   */
  class Floor(val index: Int, val fromM: Int, val toM: Int, val derived: SeabedDerived, val survey: String?, val credit: String?, private val p: List<Int?>, private val step: Int) {
    fun z(d: Double): Double? {
      val last = p.size - 1
      val x = (d - fromM) / step
      if (x < 0 || x > last) return null
      val i = min(floor(x).toInt(), last)
      val a = p[i] ?: return null
      if (i == last || x == i.toDouble()) return a / 10.0
      val b = p[min(i + 1, last)] ?: return null
      return (a + (b - a) * (x - i)) / 10.0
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
    return Floor(i, s.fromM, s.fromM + s.stepM * (p.size - 1), s.derived, s.survey, s.credit, p, s.stepM)
  }

  /** Where the water stands on the profile at [level] (m IGN69): the first point seaward of [from] under it; null on a gap. */
  fun waterlineAt(f: Floor, level: Double, from: Int = 0, to: Int = 500): Int? {
    for (d in from..to) {
      val z = f.z(d) ?: return null
      if (z <= level) return d
    }
    return null
  }

  /** The foot of the dune: the first point from [from] at +4 m IGN69 or under. */
  fun duneFoot(f: Floor, from: Int = -100): Int? = (from..300).firstOrNull { d -> f.z(d)?.let { it <= DUNE_FOOT_M } == true }

  /**
   * Where a wave of [hs] metres breaks at the tide [tide]: seaward to landward, the first point where the water is about 1.3
   * times as deep as the wave is high, to 5 m; null when the swell finds too little depth on the profile, or on a gap.
   */
  fun breakAt(f: Floor, tide: Double, hs: Double, far: Int = 500): Int? {
    for (d in far downTo 0) {
      val z = f.z(d)
      if (z == null || (d == far && tide - z <= hs / BREAK_SHARE)) return null
      if (tide - z <= hs / BREAK_SHARE && tide - z > 0.1) return (d / 5.0).roundToInt() * 5
    }
    return null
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
   * The section of the floor (the card's `beachCut`, surf mode): the [floor] from [d0] to [d1] m, the water at [tide] with a
   * swell of [hs] m, the waves breaking at [breakM] (null: not on this profile), the water's edge at [shoreM].
   */
  data class Cut(val floor: Floor, val tide: Double, val hs: Double, val breakM: Int?, val shoreM: Int?, val d0: Int = -90, val d1: Int = 500, val top: Double = 8.0, val bottom: Double = -8.0)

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
    /** The sentence under the section, or why there is none. */
    val cutWords: String?,
    val indicators: List<Pair<String, String>>,
    val frieze: Frieze?,
    val days: List<Day>,
    /** The years of the survey drawn (« 2020-2022 », from the API's `survey`); null without a survey or a year in it. */
    val surveyYears: String? = null,
    /** The survey's attribution and licence, whole, and « not for navigation », written under the section; null without one. */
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
        val detail = listOfNotNull(h.gustKmh?.let { Lang.pick("rafales ${Units.windFigure(it)}", "gusts ${Units.windFigure(it)}") }, SeaScene.relWord(rel)).joinToString(" · ")
        add(SeaBoard.Tile(listOf(SeaBoard.Part(Lang.pick("Vent", "Wind"))), Units.speed(v), WindScale.tileTone(v), h.windFromDeg, parts(detail)))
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
    val hsBreak = h?.swellM ?: h?.waveM
    var cut: Cut? = null
    var cutWords: String? = null
    var indicators = emptyList<Pair<String, String>>()
    if (floor != null && tide != null) {
      val xb = hsBreak?.let { breakAt(floor, tide, it) }
      cut = Cut(floor, tide, hsBreak ?: 0.0, xb, waterlineAt(floor, tide, duneFoot(floor) ?: 0, 500))
      cutWords =
        when {
          hsBreak == null -> Lang.pick("Hauteur de la houle inconnue : pas de déferlement estimé.", "Swell height unknown: no breaking point estimated.")
          xb != null ->
            Lang.pick(
              "La vague casse à environ $xb${NBSP}m du spot, par ${HomeBoard.fmt(hsBreak / BREAK_SHARE, 1)}${NBSP}m de fond (estimation).",
              "The wave breaks about $xb${NBSP}m from the spot, in ${HomeBoard.fmt(hsBreak / BREAK_SHARE, 1)}${NBSP}m of water (estimate).",
            )
          else -> breaksNone()
        }
      val dv = floor.derived
      val bar = barOf(dv)
      val d300 = floor.z(300)
      indicators =
        listOfNotNull(
          dv.upperSlopePct?.let { Lang.pick("Pente du haut de plage", "Slope of the upper beach") to "${HomeBoard.fmt(it, 1)}${NBSP}%" },
          dv.shorelineM?.let { Lang.pick("Trait de côte (0 m IGN69)", "Shoreline (0 m IGN69)") to Lang.pick("à $it${NBSP}m", "at $it${NBSP}m") },
          // Without Vigie's working out of the profiles (`derived`), nothing is said of a bar, found or not.
          if (!dv.given) null
          else
            Lang.pick("Barre de sable", "Sand bar") to
              (bar?.let { Lang.pick("${HomeBoard.fmt(it.ampM, 1)}${NBSP}m, crête à ${it.crestM}${NBSP}m", "${HomeBoard.fmt(it.ampM, 1)}${NBSP}m, crest at ${it.crestM}${NBSP}m") }
                ?: Lang.pick("non repérée", "none found")),
          d300?.let { Lang.pick("Profondeur à 300${NBSP}m", "Depth at 300${NBSP}m") to "${HomeBoard.fmt(max(0.0, -it), 1)}${NBSP}m" },
        )
    } else if (floor == null) {
      cutWords = Lang.pick("Pas de levé du fond pour cette plage : la houle et le vent sont donnés, pas la coupe.", "No survey of the sea floor for this beach: the swell and the wind are given, not the section.")
    }
    val years = floor?.let { surveyYears(it.survey) }
    return Page(
      facing, swellDeg, windDeg, keys, h?.points, h?.outOf, chips, tiles, profiles(b.seabed, floor), cut, cutWords, indicators, frieze(b, now, offsetS), days(b, now, offsetS),
      surveyYears = years,
      floorCredit = floor?.let { floorCredit(b.seabed) },
      note = note(floor != null, years, cut != null),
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
   * The survey's credit, whole, under the section (the API's `attribution` and `licence` as it gives them, then « pas pour la
   * navigation » when the survey says so); null without a survey or anything to credit.
   */
  fun floorCredit(s: Seabed?): String? {
    if (s == null) return null
    val parts = listOfNotNull(s.credit?.trim()?.takeIf { it.isNotEmpty() }, s.licence?.trim()?.takeIf { it.isNotEmpty() }) +
      listOfNotNull(if (s.notForNavigation) Lang.pick("pas pour la navigation", "not for navigation") else null)
    if (parts.isEmpty()) return null
    return Lang.pick("Levé du fond${NBSP}: ", "Sea floor survey: ") + parts.joinToString(" · ")
  }

  fun breaksNone(): String = Lang.pick("La houle ne trouve pas assez de fond pour déferler sur ce profil.", "The swell finds too little depth to break on this profile.")

  /** « Déferle à ≈ 180 m », written over the section. */
  fun breaksAt(m: Int): String = Lang.pick("Déferle à ≈$NBSP$m${NBSP}m", "Breaks at ≈$NBSP$m${NBSP}m")

  /** The label in the corner of the section: « COUPE · LEVÉ 2020-2022 », « COUPE » without the survey's years. */
  fun cutLabel(years: String?): String = years?.let { Lang.pick("COUPE · LEVÉ $it", "SECTION · SURVEY $it") } ?: Lang.pick("COUPE", "SECTION")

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

  fun cutTitle(): String = Lang.pick("Coupe du fond", "Sea floor in section")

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
