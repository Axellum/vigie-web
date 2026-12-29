package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A place the app draws: its file in `assets/scene/`, and what is seen there. */
internal sealed class DrawnPlace(val file: String, private val fr: String, private val en: String) {
  /** « La chaîne des Aravis », « The Aravis range ». */
  val subject: String
    get() = Lang.pick(fr, en)

  /** The scene of the place, from its file once unzipped. */
  abstract fun stage(file: ByteArray): Stage
}

/** A mountain, drawn as the village of a ski area sees it. */
internal class DrawnMountain(file: String, fr: String, en: String, val areaId: String, val village: VillageStyle, private val seed: Int) : DrawnPlace(file, fr, en) {
  override fun stage(file: ByteArray) = MountainStage(readMountain(file), village, seed)
}

/** A beach, drawn as one sees it from its sand; [lat], [lon]: where that sand is. */
internal class DrawnBeach(file: String, fr: String, en: String, val lat: Double, val lon: Double, val style: BeachStyle) : DrawnPlace(file, fr, en) {
  override fun stage(file: ByteArray) = BeachStage(readCoast(file, style), style, seed = this.file.sumOf { it.code })
}

/**
 * The places the app draws, and what their drawing is asked and says beside it (the site's `scenes.ts`, `beaches.ts` and
 * `SceneBoard`). The site draws twelve others: each needs its file, its line here, and what only it has in `Village.kt` or
 * `BeachMarks.kt`. Every other place keeps the scenes it had. Pure.
 */
internal object DrawnScenes {
  val MOUNTAINS =
    listOf(
      DrawnMountain(
        file = "la-clusaz",
        fr = "La chaîne des Aravis",
        en = "The Aravis range",
        areaId = "ski-la-clusaz-74f9",
        seed = 863,
        village =
          VillageStyle(
            church = 0.7,
            count = 20,
            altitudeM = 1040,
            firs = listOf(0.02 to 84.0, 0.06 to 104.0, 0.1 to 70.0, 0.135 to 88.0, 0.175 to 48.0, 0.24 to 30.0),
            seed = 57,
          ),
      )
    )

  val BEACHES = listOf(DrawnBeach(file = "etretat", fr = "Les falaises d’Étretat", en = "The cliffs of Étretat", lat = 49.708, lon = 0.201, style = ETRETAT))

  /** The drawing of a ski area, if it has one. */
  fun mountainOf(areaId: String): DrawnMountain? = MOUNTAINS.find { it.areaId == areaId }

  /** How far from the sand a place may stand and still call that beach its own (km): the length of a small seaside town. */
  private const val HERE_KM = 1.0

  /** The beach drawn where a place stands: by its position, the lists of the app having no beach of that name. */
  fun beachAt(lat: Double, lon: Double): DrawnBeach? = BEACHES.filter { Geo.km(lat, lon, it.lat, it.lon) <= HERE_KM }.minByOrNull { Geo.km(lat, lon, it.lat, it.lon) }

  // -------------------------------------------------------------------------------------------------------- what is asked

  /** The instant drawn for the hour of [ts]: the hour under way as it is now, to ten minutes; another one at its middle. */
  fun instant(ts: Long, now: Long): Long {
    val hour = MountainSection.hourFrom(ts)
    return if (hour == MountainSection.hourFrom(now)) now - Math.floorMod(now, 600L) else hour + 1800
  }

  /** How old a read may be for its `current` to be the weather of now (s), as on the site. */
  private const val CURRENT_S = 3600L

  /**
   * The hour of [ts] as the forecast has it, the hour under way with the temperature, the wind and the sky of `current`, so that
   * « maintenant » is one figure everywhere; null when it is not forecast.
   */
  private fun hourOf(p: PointNow, ts: Long, now: Long): HourWeather? {
    val start = MountainSection.hourFrom(ts)
    val hour = p.hours.firstOrNull { it.timeUtc == start } ?: return null
    if (start != MountainSection.hourFrom(now) || abs(now - p.serverUtc) >= CURRENT_S) return hour
    return hour.copy(tempC = p.tempC ?: hour.tempC, windKmh = p.windKmh ?: hour.windKmh, weatherCode = p.weatherCode ?: hour.weatherCode)
  }

  /** The weather of an hour, before what the radar sees. */
  private fun forecastOf(hour: HourWeather?): SceneWeather = SceneWeather.of(hour?.weatherCode, hour?.rainMm, hour?.windKmh)

  /** Whether something falls now by the radar, in an hour ([hour], that of [ts]) where the forecast has nothing. */
  private fun fallsUnsaid(p: PointNow, hour: HourWeather?, ts: Long, now: Long): Boolean =
    hour != null &&
      MountainSection.hourFrom(ts) == MountainSection.hourFrom(now) &&
      p.rainSoon?.measuredNow(now) == true &&
      forecastOf(hour).let { it.rain == 0.0 && it.snow == 0.0 }

  /** The weather drawn at the hour of [ts]: that of the forecast, or what the radar sees falling now where the forecast has nothing. */
  fun weatherAt(p: PointNow, ts: Long, now: Long): SceneWeather {
    val hour = hourOf(p, ts, now)
    val weather = forecastOf(hour)
    if (!fallsUnsaid(p, hour, ts, now)) return weather
    val mm = max(0.5, p.rainSoon?.radarMmH ?: 0.0)
    val snows = SceneWeather.snows(hour?.weatherCode)
    return weather.copy(known = true, cloud = 0.95, rain = if (snows) 0.0 else mm, snow = if (snows) mm else 0.0)
  }

  /** The altitude the snow of an area starts from, by the model's [levels][SnowDepth.levels] of its massif: the lowest one with some; null, none is drawn. */
  fun snowFromM(snow: SnowDepth?): Double? = snow?.levels?.filter { it.depthCm > 0 }?.minOfOrNull { it.elevationM }?.toDouble()

  /** The waves drawn at the hour of [ts]: those of now for the hour under way; none known for another. */
  fun wavesAt(p: PointNow, ts: Long, now: Long): Pair<Double, Double?>? =
    p.marine?.waveM?.takeIf { MountainSection.hourFrom(ts) == MountainSection.hourFrom(now) }?.let { it to p.marine.wavePeriodS }

  // -------------------------------------------------------------------------------------------------------------- the words

  /** What a screen reader says of the drawing, [hour] the words of its hour. */
  fun aria(place: DrawnPlace, hour: String): String = Lang.pick("${place.subject}, dessin. $hour", "${place.subject}, a drawing. $hour")

  /**
   * The snow on the ground as the drawing has it: from which altitude, none, or not known, and then none is drawn. [dated]: the day
   * of the model when it is not today's ([MountainSection.groundDate]).
   */
  fun snowLine(snow: SnowDepth?, dated: String?): String {
    if (snow == null || snow.levels.isEmpty())
      return Lang.pick("L’altitude de la neige n’est pas connue aujourd’hui : le dessin n’en montre pas.", "The altitude of the snow is not known today: the drawing shows none.")
    val from = snowFromM(snow)?.toInt()
    val said =
      if (from == null) Lang.pick("Pas de neige au sol", "No snow on the ground")
      else NearbyBoard.metres(from).let { Lang.pick("Neige à partir de $it", "Snow from $it up") }
    return listOfNotNull(said, dated).joinToString(" · ")
  }

  /** The sky drawn at the hour of [ts], in words: that of its icon, what the radar sees falling now, or that it is not known. */
  fun skyWords(p: PointNow, ts: Long, now: Long): String {
    val hour = hourOf(p, ts, now)
    return when {
      !fallsUnsaid(p, hour, ts, now) -> Words.weather(hour?.weatherCode) ?: Lang.pick("Ciel non connu", "Sky not known")
      SceneWeather.snows(hour?.weatherCode) -> Lang.pick("Il neige", "Snowing now")
      else -> Lang.pick("Il pleut", "Raining now")
    }
  }

  /** What a beach drawn shows at the hour of [ts]: its sky, its temperature, its wind, its waves, or why the sea is calm. */
  fun beachLine(p: PointNow, ts: Long, now: Long): String {
    val hour = hourOf(p, ts, now)
    val sea =
      wavesAt(p, ts, now)?.let { (heightM, periodS) ->
        Lang.pick("vagues ", "waves ") + Units.sea(heightM) + periodS?.let { Lang.pick(", toutes les ${it.roundToInt()} s", ", every ${it.roundToInt()} s") }.orEmpty()
      } ?: Lang.pick("mer : pas de prévision, dessinée calme", "sea: no forecast, drawn calm")
    return listOfNotNull(skyWords(p, ts, now), hour?.tempC?.let(Words::degrees), hour?.windKmh?.let { Lang.pick("vent ", "wind ") + Words.kmh(it) }, sea)
      .joinToString(" · ")
  }

  /** Whose the relief is. */
  fun reliefCredit(place: DrawnPlace): String =
    when (place) {
      is DrawnMountain -> Lang.pick("Relief : IGN", "Relief: IGN")
      is DrawnBeach -> Lang.pick("Relief : IGN et SRTM", "Relief: IGN and SRTM")
    }

  /** Whose the ski runs are, said where they are drawn: they go with the snow. */
  fun runsCredit(): String = Lang.pick("© contributeurs OpenStreetMap", "© OpenStreetMap contributors")

  const val RUNS_URL = "https://www.openstreetmap.org/copyright"

  // --------------------------------------------------------------------------------------------------------------- the size

  /** The shape of the drawing, its width over its height: the site's on a phone. */
  const val ASPECT = 8f / 5

  /** How wide a page of [w] dp draws a place, in dp: on a tablet laid flat the drawing and the hours under it stay on the screen. */
  fun width(w: Float): Float = min(w, 760f)

  /** The widest picture worked out, in pixels: past it a wider one shows no more of a relief known to a tenth of a degree. */
  private const val MAX_WIDTH = 1100f

  /** Pixels in a dp, at most: a screen of 3 gains nothing in a drawing this soft, and pays for it. */
  private const val MAX_RATIO = 2f

  /** The pixels of the layers of a drawing [w] dp wide ([width]), on a screen of [density] pixels in a dp: its width, its height. */
  fun pixels(w: Float, density: Float): Pair<Int, Int> {
    val ratio = minOf(MAX_WIDTH / max(1f, w), density, MAX_RATIO)
    return max(1, Math.round(w * ratio)) to max(1, Math.round(w / ASPECT * ratio))
  }
}
