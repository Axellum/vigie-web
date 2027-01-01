package fr.auxfilsdesidees.vigie.ui.runs

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.Facing
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Run
import fr.auxfilsdesidees.vigie.data.RunColour
import fr.auxfilsdesidees.vigie.data.RunReason
import fr.auxfilsdesidees.vigie.data.RunReason.Kind
import fr.auxfilsdesidees.vigie.data.RunsHour
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import kotlin.math.roundToInt

private const val NBSP = '\u00A0'

/** The words of the page of the runs, and the hours it shows. */
internal object RunsWords {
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

  fun length(m: Int): String = if (m < 950) "${(m / 10.0).roundToInt() * 10}${NBSP}m" else "${HomeBoard.fmt(m / 1000.0, 1)}${NBSP}km"

  fun reason(r: RunReason): String =
    when (r.kind) {
      Kind.StrongGusts,
      Kind.Gusts -> (if (r.official) Lang.pick("vent ", "wind ") else Lang.pick("rafales ", "gusts ")) + Units.speed(r.value?.toDouble() ?: 0.0)
      Kind.ThinSnow -> Lang.pick("moins de 10${NBSP}cm sur ${(r.value ?: 0) / 5 * 5}${NBSP}% de la piste", "less than 10${NBSP}cm on ${(r.value ?: 0) / 5 * 5}% of the run")
      Kind.Rain -> Lang.pick("pluie", "rain")
      Kind.InCloud -> Lang.pick("nuage probable", "cloud likely")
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

  /** To 5 cm: the model knows no better. */
  fun five(cm: Double): Int = (cm / 5).roundToInt() * 5

  private val LONG = listOf("jeudi", "vendredi", "samedi", "dimanche", "lundi", "mardi", "mercredi") // 1970-01-01 was a Thursday
  private val LONG_EN = listOf("Thursday", "Friday", "Saturday", "Sunday", "Monday", "Tuesday", "Wednesday")

  /** « dimanche ». */
  fun longDay(day: Long): String = Lang.pick(LONG, LONG_EN)[Math.floorMod(day, 7L).toInt()]

  /** A depth that was measured, as it was. */
  fun exact(cm: Double): String = "${cm.roundToInt()}${NBSP}cm"

  /** « 110 cm », « presque rien ». */
  fun depth(cm: Double): String = if (cm < 5) Lang.pick("presque rien", "hardly any") else "${five(cm)}${NBSP}cm"

  private val FACING = listOf("nord", "nord-est", "est", "sud-est", "sud", "sud-ouest", "ouest", "nord-ouest")
  private val FACING_EN = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")

  private val SHORT = listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")

  /** « NO », « NW ». */
  fun facingShort(f: Facing): String = Lang.pick(SHORT, Facing.entries.map { it.wire })[f.ordinal]

  /** « noire · 1,7 km · face nord-est · Beauregard ». */
  fun short(run: Run, side: String): String = listOfNotNull(colour(run.colour), length(run.lengthM), run.faces?.let { Lang.pick("face ", "facing ") + facing(it) }, side).joinToString(" · ")

  private fun facing(f: Facing): String = Lang.pick(FACING, FACING_EN)[f.ordinal]

  /** The bulletin at the hour shown: its level where it holds ([danger]), else that there is none for that day. The two lines. */
  fun bulletin(b: AvalancheBulletin?, danger: Int?, h: RunsHour, offsetS: Int, waiting: Boolean = false, failed: Boolean = false): Pair<String, String> {
    if (danger == null && waiting) return Lang.pick("Avalanches : lecture du bulletin…", "Avalanches: reading the bulletin…") to Lang.pick("Météo-France", "Météo-France")
    if (danger == null && b == null && failed) return Lang.pick("Avalanches : bulletin non lu", "Avalanches: bulletin not read") to Lang.pick("à lire avant de partir, chez Météo-France", "to read before you go, from Météo-France")
    if (danger == null) return Lang.pick("Avalanches : pas de bulletin pour cette heure", "Avalanches: no bulletin for this hour") to Lang.pick("à lire avant de partir, chez Météo-France", "to read before you go, from Météo-France")
    val until = b?.validUntilUtc?.let { "${if (HomeBoard.localDay(it, offsetS) == h.day) "" else HomeBoard.dayName(HomeBoard.localDay(it, offsetS)) + NBSP}${NearbyBoard.hm(it, offsetS)}" }
    return Lang.pick("Avalanches : $danger sur 5, ${HomeBoard.avalancheWord(danger)}", "Avalanches: $danger out of 5, ${HomeBoard.avalancheWord(danger, english = true)}") to
      listOfNotNull(b?.region, Lang.pick("bulletin de Météo-France", "Météo-France bulletin"), until?.let { Lang.pick("jusqu’à $it", "until $it") }).joinToString(", ")
  }

  /** Said as long as the advice is given without the snow. */
  fun noSnow(waiting: Boolean): String =
    if (waiting) Lang.pick("Neige au sol en cours de lecture : les conseils n’en tiennent pas encore compte.", "Snow on the ground being read: the advice does not count it yet.")
    else Lang.pick("Neige au sol inconnue : les conseils n’en tiennent pas compte.", "Snow on the ground not known: the advice does not count it.")

  fun whole(): String = Lang.pick("Toute la montagne", "The whole mountain")

  fun terms(): String =
    Lang.pick(
      "Vigie ne sait pas si une piste est ouverte ou damée. Ses conseils viennent de la météo prévue, de la pente et du relief. Ils ne remplacent ni le bulletin d’avalanche de Météo-France, ni les consignes de la station.",
      "Vigie does not know whether a run is open or groomed. Its advice comes from the forecast, the slope and the relief. It replaces neither the avalanche bulletin of Météo-France nor the instructions of the resort.",
    )

  fun credit(): String = Lang.pick("Relief : IGN · Pistes : © contributeurs OpenStreetMap", "Relief: IGN · Runs: © OpenStreetMap contributors")
}
