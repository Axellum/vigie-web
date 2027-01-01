package fr.auxfilsdesidees.vigie.ui.runs

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.Facing
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Run
import fr.auxfilsdesidees.vigie.data.RunCloud
import fr.auxfilsdesidees.vigie.data.RunColour
import fr.auxfilsdesidees.vigie.data.RunHourAdvice
import fr.auxfilsdesidees.vigie.data.RunReason
import fr.auxfilsdesidees.vigie.data.RunReason.Kind
import fr.auxfilsdesidees.vigie.data.RunVerdict
import fr.auxfilsdesidees.vigie.data.RunsHour
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.PlaceBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import kotlin.math.max
import kotlin.math.roundToInt

private const val NBSP = '\u00A0'

/** The words of the page of the runs, and the hours it shows. */
internal object RunsWords {
  /** From this level on, the bulletin is said with every run, and the word on a run is of the weather alone. */
  const val HIGH_DANGER = 4

  /**
   * The hours of both ends of an area, joined by their time. That of now has the temperatures and the wind of now ([MountainSection.hours] shows the same); its dew
   * point moves with its temperature: the two apart would make or undo a cloud.
   */
  fun hours(top: PointNow, foot: PointNow, now: Long): List<RunsHour> {
    val off = top.utcOffsetS
    val feet = foot.hours.associateBy { it.timeUtc }
    val current = MountainSection.hours(top, foot, now).firstOrNull()
    fun here(h: HourWeather, p: PointNow, mm: Double?): HourWeather {
      val warmer = if (p.tempC != null && h.tempC != null) p.tempC - h.tempC else 0.0
      return h.copy(
        tempC = p.tempC ?: h.tempC,
        dewPointC = h.dewPointC?.plus(warmer),
        feelsLikeC = p.feelsLikeC ?: h.feelsLikeC,
        windKmh = p.windKmh ?: h.windKmh,
        gustKmh = p.gustKmh ?: h.gustKmh,
        windDeg = p.windDeg ?: h.windDeg,
        rainMm = mm ?: h.rainMm,
      )
    }
    return top.hours.sortedBy { it.timeUtc }.mapNotNull { t ->
      val f = feet[t.timeUtc] ?: return@mapNotNull null
      val first = t.timeUtc == MountainSection.hourFrom(now)
      val local = Math.floorMod(t.timeUtc + off, 86_400L) / 3600
      RunsHour(t.timeUtc, HomeBoard.localDay(t.timeUtc, off), local.toInt(), if (first) here(t, top, current?.topMm) else t, if (first) here(f, foot, current?.footMm) else f)
    }
  }

  /** « Ven 1 », « Fri 1 ». */
  fun day(day: Long): String = "${HomeBoard.dayName(day)}$NBSP${HomeBoard.dayOfMonth(day)}"

  fun colour(c: RunColour): String? =
    when (c) {
      RunColour.Green -> Lang.pick("verte", "green")
      RunColour.Blue -> Lang.pick("bleue", "blue")
      RunColour.Red -> Lang.pick("rouge", "red")
      RunColour.Black -> Lang.pick("noire", "black")
      RunColour.Unknown -> null
    }

  /** « rouge · 2 050 à 1 480 m · 2,1 km · TS Crêt du Merle ». */
  fun about(run: Run): String {
    val heights = if (Lang.en) "${NearbyBoard.metres(run.topM)} to ${NearbyBoard.metres(run.footM)}" else "${NearbyBoard.metres(run.topM)} à ${NearbyBoard.metres(run.footM)}"
    return listOfNotNull(colour(run.colour), heights, length(run.lengthM), run.lift).joinToString(" · ")
  }

  private fun length(m: Int): String = if (m < 950) "${(m / 10.0).roundToInt() * 10}${NBSP}m" else "${HomeBoard.fmt(m / 1000.0, 1)}${NBSP}km"

  private fun reason(r: RunReason): String =
    when (r.kind) {
      Kind.StrongGusts,
      Kind.Gusts -> Lang.pick("rafales ", "gusts ") + Units.speed(r.value?.toDouble() ?: 0.0)
      Kind.Rain -> Lang.pick("pluie", "rain")
      Kind.InCloud -> Lang.pick("dans le nuage", "in the cloud")
      Kind.CloudAbove -> Lang.pick("nuage en haut", "cloud at the top")
      Kind.Freezing,
      Kind.Cold -> Lang.pick("ressenti ", "feels like ") + Units.deg(r.value?.toDouble())
      Kind.NoSnowBelow -> Lang.pick("pas de neige en bas", "no snow at the bottom")
      Kind.LittleSnowBelow -> Lang.pick("peu de neige en bas", "little snow at the bottom")
      Kind.HeavySnowfall -> Lang.pick("neige forte", "heavy snowfall")
      Kind.HardSnow -> Lang.pick("neige dure", "hard snow")
      Kind.SlushySnow -> Lang.pick("neige lourde", "slushy snow")
      Kind.Sunny -> Lang.pick("au soleil", "in the sun")
      Kind.Sheltered -> Lang.pick("à l’abri du vent", "out of the wind")
    }

  /** Why, in a few words: two nuisances at most, else what is good about it. [stands]: what the page makes of the run. */
  fun why(a: RunHourAdvice, stands: RunVerdict, danger: Int?): String {
    if (stands == RunVerdict.Good) return if (a.sunny) Lang.pick("au soleil", "in the sun") else Lang.pick("abritée, rafales ", "sheltered, gusts ") + Units.speed(a.gustKmh)
    val bad = a.nuisances.take(2)
    return when {
      bad.isNotEmpty() -> bad.joinToString(", ", transform = ::reason)
      danger != null && danger >= HIGH_DANGER -> Lang.pick("avalanches à part", "avalanches aside")
      a.sunny -> reason(RunReason(Kind.Sunny))
      else -> Lang.pick("rien ne gêne", "nothing against it")
    }
  }

  fun verdict(stands: RunVerdict, danger: Int?): String =
    when (stands) {
      RunVerdict.Good -> Lang.pick("À privilégier", "To choose")
      RunVerdict.Avoid -> Lang.pick("À éviter", "To avoid")
      RunVerdict.Fair -> if (danger != null && danger >= HIGH_DANGER) Lang.pick("Météo correcte", "Fair weather") else Lang.pick("Correcte", "Fair")
    }

  private fun tile(key: String, value: String, detail: String, bad: Boolean = false) = SeaBoard.Tile(listOf(SeaBoard.Part(key)), value, if (bad) "orange" else "text", null, listOf(SeaBoard.Part(detail)))

  private fun unknown(): String = Lang.pick("non connu", "not known")

  /** The six figures of a run at the hour: [topGust], the gusts on the summit. */
  fun tiles(run: Run, a: RunHourAdvice, topGust: Double?): List<SeaBoard.Tile> {
    val gustsUp = topGust?.let { Units.windFigure(it) }
    val spared = a.sheltered || topGust != null && a.gustKmh < topGust - 12
    val sun = a.sun
    val mm = a.mm
    val foot = a.snowFootCm
    val high = a.snowTopCm
    return listOf(
      tile(
        Lang.pick("Rafales", "Gusts"),
        Units.speed(a.gustKmh),
        when {
          gustsUp == null -> Lang.pick("sur la piste", "on the run")
          spared -> Lang.pick("abritée, $gustsUp en haut", "sheltered, $gustsUp on top")
          else -> Lang.pick("$gustsUp en haut", "$gustsUp on top")
        },
        a.gustKmh >= 50,
      ),
      tile(
        Lang.pick("Soleil", "Sun"),
        when {
          a.sunShare < 0.34 -> Lang.pick("à l’ombre", "in the shade")
          sun == null -> unknown()
          sun >= 0.6 -> Lang.pick("oui", "yes")
          sun > 0.25 && (mm ?: 0.0) < 0.1 -> Lang.pick("en partie", "partly")
          else -> Lang.pick("caché", "hidden")
        },
        run.faces?.let { Lang.pick("face ", "facing ") + facing(it) } ?: Lang.pick("à plat", "flat"),
      ),
      tile(
        Lang.pick("Ressenti", "Feels like"),
        a.feelsC?.let { Units.deg(it) } ?: unknown(),
        Lang.pick("air ${Units.deg(a.tempC)} à mi-piste", "air ${Units.deg(a.tempC)} halfway"),
        (a.feelsC ?: 0.0) <= -15,
      ),
      tile(
        Lang.pick("Visibilité", "Visibility"),
        when (a.cloud) {
          null -> unknown()
          RunCloud.Inside -> Lang.pick("dans le nuage", "in cloud")
          RunCloud.Above -> Lang.pick("nuage en haut", "cloud on top")
          RunCloud.None -> Lang.pick("pas de nuage", "no cloud")
        },
        if (a.cloud == RunCloud.Inside || a.cloud == RunCloud.Above) Lang.pick("probable", "likely") else Lang.pick("sur la piste", "on the run"),
        a.cloud == RunCloud.Inside || a.cloud == RunCloud.Above,
      ),
      tile(
        Lang.pick("Neige", "Snow"),
        if (foot == null || high == null) unknown() else if (high < 5) Lang.pick("presque pas", "hardly any") else Lang.pick("${depth(foot)} à ${depth(high)}", "${depth(foot)} to ${depth(high)}"),
        Lang.pick("naturelle, modèle", "natural, model"),
        foot != null && foot < 20,
      ),
      tile(
        Lang.pick("Il tombe", "Falling"),
        if (mm == null) unknown() else if (mm < 0.1) Lang.pick("rien", "nothing") else "${HomeBoard.fmt(mm, 1)}${NBSP}mm",
        if (mm == null || mm < 0.1) Lang.pick("à cette heure", "at this hour") else if (a.tempC > 0.5) Lang.pick("de pluie", "of rain") else Lang.pick("de neige, fondue", "of snow, melted"),
        mm != null && (mm >= 2 || mm >= 0.3 && a.tempC > 0.5),
      ),
    )
  }

  /** To 5 cm: the model knows no better. */
  private fun depth(cm: Double): String = PlaceBoard.snowDepth(max(0.0, (cm / 5).roundToInt() * 5.0))

  private val FACING = listOf("nord", "nord-est", "est", "sud-est", "sud", "sud-ouest", "ouest", "nord-ouest")
  private val FACING_EN = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")

  private fun facing(f: Facing): String = Lang.pick(FACING, FACING_EN)[f.ordinal]

  /** The bulletin at the hour shown: its level where it holds ([danger]), else that there is none for that day. The two lines. */
  fun bulletin(b: AvalancheBulletin?, danger: Int?, h: RunsHour, offsetS: Int): Pair<String, String> {
    if (danger == null) return Lang.pick("Avalanches : pas de bulletin pour cette heure", "Avalanches: no bulletin for this hour") to Lang.pick("à lire avant de partir, chez Météo-France", "to read before you go, from Météo-France")
    val until = b?.validUntilUtc?.let { "${if (HomeBoard.localDay(it, offsetS) == h.day) "" else HomeBoard.dayName(HomeBoard.localDay(it, offsetS)) + NBSP}${NearbyBoard.hm(it, offsetS)}" }
    return Lang.pick("Avalanches : $danger sur 5, ${HomeBoard.avalancheWord(danger)}", "Avalanches: $danger out of 5, ${HomeBoard.avalancheWord(danger, english = true)}") to
      listOfNotNull(b?.region, Lang.pick("bulletin de Météo-France", "Météo-France bulletin"), until?.let { Lang.pick("jusqu’à $it", "until $it") }).joinToString(", ")
  }

  fun whole(): String = Lang.pick("Toute la montagne", "The whole mountain")

  fun terms(): String =
    Lang.pick(
      "Vigie ne sait pas si une piste est ouverte ou damée. Ses conseils viennent de la météo prévue, de la pente et du relief. Ils ne remplacent ni le bulletin d’avalanche de Météo-France, ni les consignes de la station.",
      "Vigie does not know whether a run is open or groomed. Its advice comes from the forecast, the slope and the relief. It replaces neither the avalanche bulletin of Météo-France nor the instructions of the resort.",
    )

  fun credit(): String = Lang.pick("Relief : IGN · Pistes : © contributeurs OpenStreetMap", "Relief: IGN · Runs: © OpenStreetMap contributors")
}
