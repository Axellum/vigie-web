package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.Lang

/**
 * A place: a name, coordinates and, from the place search, the region it is in. [here] marks the place « Ici », which
 * follows the phone: its point is the phone's last position read (rounded to about 1 km) and its [name] the town nearest
 * to it, empty while no town is known.
 */
data class Place(val name: String, val lat: Double, val lon: Double, val region: String? = null, val here: Boolean = false) {
  /** The point at four decimals, « 47.7500,-3.3700 »: the name of the place's copy on the phone. */
  val pointKey: String
    get() = "%.4f,%.4f".format(java.util.Locale.ROOT, lat, lon)

  /** What the screens and the widgets call the place: « Ici · Sainte-Anne » (« Here · Sainte-Anne ») for the place that follows the phone. */
  val label: String
    get() = if (!here) name else if (name.isBlank()) hereWord() else "${hereWord()} · $name"

  /** The name the server keeps for the bells: « Ici » for the place that follows the phone while it has no town, in any language. */
  val sentName: String
    get() = name.ifBlank { if (here) HERE else name }

  /** The name after « près de » (« near »): the town of the place « Ici », or « vous » (« you ») while it has none. */
  val nearName: String
    get() = if (here && name.isBlank()) Lang.pick("vous", "you") else name

  companion object {
    const val HERE = "Ici"

    /** « Ici », « Here » in English. */
    fun hereWord(): String = Lang.pick(HERE, "Here")
  }
}

/**
 * A place the user follows, with the spots followed near it; the first spot is the one drawn in the frise. [bell] is the
 * lowest level of alert Vigie sends a notification for at this place; null, none (the bell is off). [parked] are the
 * spots of the place « Ici » left behind by a journey: they come back to [spots] when the phone comes back near them.
 * [rain] is its rain alert (« Mes alertes »), null without one; [gusts] and [hail] its alerts of strong gusts and of hail
 * possible; [aurora] its alert of the aurora visible. The place « Ici » never has one: Vigie does not follow the phone for
 * its alerts. [icon] is the picture chosen for it (null, none: the pin), [PlaceIcon.Home] making it « ma maison », first of
 * the list and the only one; [keptUtc] when it was kept from a point of the map (null for a place found by its name).
 * [picture]: what was chosen to be over its Accueil (null, none: the landscape the app finds for it).
 */
data class FollowedPlace(
  val place: Place,
  val spots: List<String>,
  val bell: Bell? = null,
  val parked: List<String> = emptyList(),
  val rain: RainAlert? = null,
  val gusts: GustAlert? = null,
  val hail: HailAlert? = null,
  val aurora: AuroraAlert? = null,
  val icon: PlaceIcon? = null,
  val keptUtc: Long? = null,
  val picture: PlacePicture? = null,
) {
  /** Whether this place is « ma maison »: the house was chosen for it. */
  val home: Boolean
    get() = icon == PlaceIcon.Home

  /**
   * Two followed places never share a key: the app refuses a second place at the same point. The place « Ici » keeps the
   * same key wherever the phone goes, so that its widgets and its page follow it.
   */
  val key: String
    get() = if (place.here) HERE_KEY else place.pointKey

  /** Whether the server is told about this place: it has a bell, or an alert switched on (rain, gusts, hail, aurora). */
  val told: Boolean
    get() = bell != null || (!place.here && (rain?.on == true || gusts?.on == true || hail?.on == true || aurora?.on == true))

  companion object {
    const val HERE_KEY = "here"
  }
}

/** What the user chose to have over the Accueil of a place, kept as [wire]. It is on this phone alone: the account has no room for it. */
sealed interface PlacePicture {
  val wire: String

  /** One of the landscapes the app draws, by the name of its file. */
  data class Drawing(val file: String) : PlacePicture {
    override val wire
      get() = DRAWING + file
  }

  /** A photo of the user: [file], the name of the copy the app keeps of it ([PlacePhotos]). */
  data class Photo(val file: String) : PlacePicture {
    override val wire
      get() = PHOTO + file
  }

  companion object {
    private const val DRAWING = "drawing:"
    private const val PHOTO = "photo:"

    /** The names the app gives: nothing read from the settings leads out of its own folder. */
    private val NAME = Regex("[a-z0-9-]+")
    private val PHOTO_NAME = Regex("[a-z0-9-]+\\.jpg")

    /** The picture of [wire]; null for none, or one this version does not know. */
    fun of(wire: String?): PlacePicture? =
      when {
        wire == null -> null
        wire.startsWith(DRAWING) -> wire.removePrefix(DRAWING).takeIf(NAME::matches)?.let(::Drawing)
        wire.startsWith(PHOTO) -> wire.removePrefix(PHOTO).takeIf(PHOTO_NAME::matches)?.let(::Photo)
        else -> null
      }
  }
}

/**
 * The picture of a followed place, the six of the Home Assistant card's places (ADR 0081 of the API), under the same [key]:
 * the pin (the default), the house (« ma maison »), a fish, a mountain, waves, a star.
 */
enum class PlaceIcon(val key: String) {
  Pin("pin"),
  Home("home"),
  Fish("fish"),
  Mountain("mountain"),
  Waves("waves"),
  Star("star");

  companion object {
    /** The picture of [key]; null for none or one this version does not know. */
    fun of(key: String?): PlaceIcon? = entries.firstOrNull { it.key == key }
  }
}

/**
 * The rain alert of a saved place: the site's server tells the phone [leadMinutes] before a rain starts there, from the
 * nowcast it reads every five minutes (`/account/app/alerts`). [on] false: kept in « Mes alertes » but switched off, and
 * the server forgets it until it is switched on again.
 */
data class RainAlert(val leadMinutes: Int = DEFAULT_LEAD, val on: Boolean = true) {
  companion object {
    /** The lead times the server takes (`LEAD_MINUTES` of the site's `rainSoon.ts`). */
    val LEADS = listOf(5, 10, 15, 20, 30)
    const val DEFAULT_LEAD = 15

    /** A lead time the server takes: [minutes] when it is one, else the default. */
    fun lead(minutes: Int?): Int = minutes?.takeIf { it in LEADS } ?: DEFAULT_LEAD
  }
}

/**
 * The alert of strong gusts at a saved place (lot 6 of the plan of the alerts, sketch G): the site's server tells the phone
 * when Météo-France's AROME-PI model has a gust of [thresholdKmh] or more there in the next 6 hours, once per episode
 * (`/account/app/alerts`, `gusts_soon`). [on] false: kept in « Mes alertes » but switched off.
 */
data class GustAlert(val thresholdKmh: Int = DEFAULT_KMH, val on: Boolean = true) {
  companion object {
    /** The thresholds the server takes (`GUST_THRESHOLDS` of the site's `gustHail.ts`). */
    val THRESHOLDS = listOf(60, 70, 80, 90, 100)
    const val DEFAULT_KMH = 70

    /** The episode is over, for the server, when every gust stays this much under the threshold (`GUST_RETURN_KMH`). */
    const val RETURN_KMH = 10

    fun kmh(value: Int?): Int = value?.takeIf { it in THRESHOLDS } ?: DEFAULT_KMH
  }
}

/**
 * The alert of hail possible at a saved place (sketch G): the server tells the phone when AROME-PI forecasts hail there,
 * even small, in the next 6 hours, once per episode (`hail_soon`). [on] false: kept but switched off.
 */
data class HailAlert(val on: Boolean = true)

/**
 * The alert of the aurora visible at a saved place (lot 6 of the plan of the alerts, sketch I2 chosen by the author on
 * 30/11/2026): the site's server tells the phone once per night when Vigie's estimate of the coming night there (NOAA's
 * forecast Kp, the darkness, the Moon and the clouds) reaches [level] at its best hour: `possible` (20 % or more) or
 * `likely` (50 % or more), the API's words (`/account/app/alerts`, `aurora_visible`). [night]: « Me réveiller la nuit », the
 * alert may ring from 22:00 to 07:00 too (off by default). [on] false: kept in « Mes alertes » but switched off.
 */
data class AuroraAlert(val level: String = DEFAULT_LEVEL, val night: Boolean = false, val on: Boolean = true) {
  companion object {
    /** The levels the server takes (`AURORA_ALERT_LEVELS` of the site's `auroraAlert.ts`), the widest first. */
    const val POSSIBLE = "possible"
    const val LIKELY = "likely"
    val LEVELS = listOf(POSSIBLE, LIKELY)
    const val DEFAULT_LEVEL = POSSIBLE

    /** A level the server takes: [value] when it is one, else the default. */
    fun level(value: String?): String = value?.takeIf { it in LEVELS } ?: DEFAULT_LEVEL

    /** The chance at the best hour from which a level is told, in % (`AURORA_FLOOR` of the site). */
    fun floor(level: String): Int = if (level == LIKELY) 50 else 20
  }
}

/**
 * Where an alert on a spot or a ski area looks: [id] in the API's catalogue (`/v1/activities/overview`, `/v1/ski/areas`), its
 * [name] for the notifications and its point. Only that is sent to the server, never the phone's position.
 */
data class AlertTarget(val id: String, val name: String, val lat: Double, val lon: Double)

/**
 * The alert of a good slot of [activity] (`surf`, `kite`, `boat`, `shore_fishing`) at the spot [target] (lot 4 of the plan
 * of the alerts, sketch E): the server tells the evening before at 19:00 ([evening]) and in the morning at 07:00 ([morning]),
 * Paris time, a « good » verdict of 2 hours of daylight or more; at least one of the two. [on] false: kept in « Mes alertes »
 * but switched off.
 */
data class SlotAlert(val target: AlertTarget, val activity: String, val evening: Boolean = true, val morning: Boolean = true, val on: Boolean = true) {
  val key: String
    get() = slotKey(target.id, activity)

  companion object {
    fun slotKey(spot: String, activity: String) = "slot:$spot:$activity"
  }
}

/**
 * The alert of the fresh snow at the top of the ski area [target] (sketch F): [thresholdCm] or more in 48 hours. [topM], the
 * height of its top, only for the words of the sheet. [on] false: kept but switched off.
 */
data class SnowAlert(val target: AlertTarget, val thresholdCm: Int = DEFAULT_CM, val topM: Int? = null, val on: Boolean = true) {
  val key: String
    get() = snowKey(target.id)

  companion object {
    /** The thresholds the server takes (`SNOW_THRESHOLDS` of the site's `spotAlerts.ts`). */
    val THRESHOLDS = listOf(10, 15, 20, 30)
    const val DEFAULT_CM = 15

    fun cm(value: Int?): Int = value?.takeIf { it in THRESHOLDS } ?: DEFAULT_CM

    fun snowKey(area: String) = "snow:$area"
  }
}

/** The lowest level a place's bell rings for, as the server names it (`minLevel` of `/account/app/device`). */
enum class Bell {
  YELLOW,
  ORANGE,
  RED;

  companion object {
    fun of(name: String?): Bell? = entries.firstOrNull { it.name == name }
  }
}

/**
 * One answer of the place search (`/data/places.json` of the site, from GeoNames/IGN, or `/v1/ski/areas?q=` of the API
 * when [skiAreaId] is non-null). [commune]: the one a hamlet or a place name of the IGN is in, null for a town.
 */
data class PlaceHit(
  val name: String,
  val region: String?,
  val country: String?,
  val lat: Double,
  val lon: Double,
  val population: Long?,
  val skiAreaId: String? = null,
  val footM: Int? = null,
  val topM: Int? = null,
  val lifts: Int? = null,
  val commune: String? = null,
  val gondolas: Int = 0,
  val chairs: Int = 0,
  val drags: Int = 0,
) {
  /** The ski area this answer is, all of what the map has of one it draws; null for a town. */
  val skiArea: SkiArea?
    get() = skiAreaId?.let { SkiArea(it, name, lat, lon, distanceKm = 0.0, footM, topM, lifts, gondolas, chairs, drags, country) }
}

/** One spot of the catalogue (`/v1/activities/overview`): its name and where it is. */
data class CatalogueSpot(val id: String, val name: String, val place: String?, val lat: Double, val lon: Double)

/** What `/v1/point` says about a place, reduced to what the screens show. A missing value stays null, never invented. */
data class PointNow(
  val serverUtc: Long,
  /** The offset of the place (s): 0 too where the API does not know it ([zoneKnown]). */
  val utcOffsetS: Int,
  val provider: String?,
  val alertLevel: String?,
  val tempC: Double?,
  val feelsLikeC: Double?,
  val windKmh: Double?,
  val gustKmh: Double?,
  val windDeg: Double?,
  val rain1hMm: Double?,
  val weatherCode: Int?,
  val days: List<Day>,
  /** The hour-by-hour forecast (`hourly`, up to 72 hours); empty while the API does not serve it. */
  val hours: List<HourWeather> = emptyList(),
  /** The rain of the hour to come (`rain_nowcast`); null when the API does not serve it. */
  val rainSoon: RainNowcast? = null,
  /** The rest of `current`, and the point the weather is read at (the cell of the grid): what the home page shows. */
  val humidityPct: Double? = null,
  val pressureHpa: Double? = null,
  val uvIndex: Double? = null,
  /** The European air quality index of `current`. */
  val aqiEu: Double? = null,
  val lat: Double? = null,
  val lon: Double? = null,
  /** `pressure_history`: the pressure of the last hours, oldest first. */
  val pressureHistory: List<PressureReading> = emptyList(),
  /** `short_term`: AROME-PI by 15 minutes over the next hours; null when the API does not serve it. */
  val shortTerm: ShortTerm? = null,
  /** What the home page says of the season: avalanches, drought, pollen. */
  val season: SeasonData = SeasonData(),
  /** `probabilities`: the chances of the ensembles (PE-AROME, France) by window of a few hours; null without them. */
  val probabilities: Probabilities? = null,
  /** `weather_attribution`: the credit of the weather of the place, named at the foot of the Details page. */
  val weatherAttribution: String? = null,
  /** `marine`: the sea at the point, asked with `marine=true` (the beaches of Mer); null when not asked or not served. */
  val marine: Marine? = null,
  /** `coordinates.elevation_m`: the height the weather is read at, asked with `elevation=` (the Pistes tab) or the model's. */
  val elevationM: Double? = null,
  /** `forecast_elevation_m`: the height of the place its forecast is made for; null when the API does not know it. */
  val forecastElevationM: Double? = null,
  /** `rain_hourly`: the rain of each hour up to the 14 days of `daily`; null when the API does not serve it. */
  val rainHourly: RainHourly? = null,
  /** `temp_hourly`: the temperature at 2 m at the start of each hour up to the 14 days; null when the API does not serve it. */
  val tempHourly: TempHourly? = null,
  /** `sky_hourly`: the clouds by level and the light of each hour up to the 14 days; null when the API does not serve it. */
  val skyHourly: SkyHourly? = null,
  /** `storms.hours`: the lightning AROME forecasts around the place (France); null without the block, empty without hours. */
  val storms: List<StormHour>? = null,
  /** `storms.next_24h`: the level and the peak of that lightning in the next 24 hours; null without the block, or under « possible ». */
  val stormAhead: StormAhead? = null,
  /** `code_hourly`: the WMO weather code of each hour up to the 14 days (vigie-api #276); null when the API does not serve it. */
  val codeHourly: CodeHourly? = null,
  /** `moon.passes`: the passes of the Moon over the place from the day before to 15 days ahead (vigie-api #279); empty without them. */
  val moonPasses: List<MoonPass> = emptyList(),
  /** The API gave `utc_offset_s`. */
  val zoneKnown: Boolean = true,
  /** `hazards_coverage` of `/v1/point`: `"complete"`, `"partial"`, `"unavailable"`, or null on legacy responses. */
  val hazardsCoverage: String? = null,
  /** `hazards_sources_ok` of `/v1/point`: number of hazard sources that answered (`>= 0`), or null. */
  val hazardsSourcesOk: Int? = null,
  /** `hazards_sources_total` of `/v1/point`: total hazard sources expected (`>= 0`), or null. */
  val hazardsSourcesTotal: Int? = null,
  /** `measured_fog` (vigie-api ADR 0123): the fog a near ground station measures; null for any other status and outside France. */
  val measuredFog: MeasuredFog? = null,
  /** `air_hourly`: the European air quality index forecast for each hour (its start, UTC), up to 72 hours; empty without it. */
  val airHours: Map<Long, Double> = emptyMap(),
  /** `compared_with_yesterday` (vigie-api ADR 0141): the two days of the place; null when an hour is not known. */
  val yesterday: TwoDays? = null,
)

/**
 * The warmest hour of today and of yesterday between 8:00 and 20:00 at the place, from the same models: yesterday is calculated,
 * not measured. [notable] says whether it is worth a mention, until [untilUtc] (20:00); the 24 hours of each day are kept to draw them.
 */
data class TwoDays(
  val untilUtc: Long,
  val todayMaxC: Double,
  val yesterdayMaxC: Double,
  val differenceC: Double,
  val notable: Boolean,
  val todayC: List<Double?>,
  val yesterdayC: List<Double?>,
)

/** A fog measured at a ground station near the place, not a forecast: where the station is, when it measured, how long that may be said. */
data class MeasuredFog(val lat: Double, val lon: Double, val measuredUtc: Long, val maxAgeMinutes: Int)

/**
 * `rain_hourly` of `/v1/point` (`compact=false`): the rain in mm of each step of [intervalMinutes] from [startUtc], the hour
 * under way; null an hour no source gives (never 0).
 */
data class RainHourly(val startUtc: Long, val intervalMinutes: Int, val mmPerStep: List<Double?>)

/**
 * `temp_hourly` of `/v1/point` (`compact=false`): the temperature at 2 m in °C at the start of each step of
 * [intervalMinutes] from [startUtc], the hour under way; null a step no source gives.
 */
data class TempHourly(val startUtc: Long, val intervalMinutes: Int, val tempC: List<Double?>)

/**
 * `sky_hourly` of `/v1/point` (`compact=false`): for each step of [intervalMinutes] from [startUtc], the cloud cover of each
 * level in % (the forecast at its start) and the mean solar radiation over it in W/m²; null a value no source gives.
 */
data class SkyHourly(
  val startUtc: Long,
  val intervalMinutes: Int,
  val cloudLowPct: List<Double?>,
  val cloudMidPct: List<Double?>,
  val cloudHighPct: List<Double?>,
  val shortwaveWm2: List<Double?>,
)

/**
 * `code_hourly` of `/v1/point` (`compact=false`): the WMO weather code of each step of [intervalMinutes] from [startUtc], the
 * hour under way; null an hour no source gives (never 0, a clear sky).
 */
data class CodeHourly(val startUtc: Long, val intervalMinutes: Int, val code: List<Int?>)

/**
 * One pass of the Moon over the place (`moon.passes` of `/v1/point`, `compact=false`), computed by Vigie: its rise, its transit
 * (at its highest) and its set; [riseUtc] or [setUtc] null far north or south. [illuminated]: the lit fraction of the disc at the
 * transit (0 to 1); [brightLimbDeg]: where its lit side faces, seen from the place, in degrees clockwise from the top of the disc;
 * [altitudeDeg]: its height over the horizon at the transit, in degrees (null from an answer that does not give it).
 */
data class MoonPass(
  val riseUtc: Long?,
  val transitUtc: Long,
  val setUtc: Long?,
  val illuminated: Double,
  val waxing: Boolean?,
  val brightLimbDeg: Double?,
  val altitudeDeg: Double? = null,
)

/** One hour of `storms.hours`, ending at [toUtc]: AROME's lightning per 100 km² and its level (`none`, `possible`, `likely`, `strong`). */
data class StormHour(val toUtc: Long, val lightningPer100km2: Double, val level: String)

/** `storms.next_24h`: its [level] (`possible`, `likely`, `strong`) and the end of the first hour of its peak. */
data class StormAhead(val level: String, val peakToUtc: Long?)

/**
 * `marine` of `/v1/point`: the waves, the swell, the current and the water at the sea cell nearest to the point. The
 * directions are where the waves and the swell come from, and where the current goes.
 */
data class Marine(
  val waveM: Double?,
  val waveFromDeg: Double?,
  val wavePeriodS: Double?,
  val swellM: Double?,
  val swellFromDeg: Double?,
  val swellPeriodS: Double?,
  val currentKmh: Double?,
  val currentToDeg: Double?,
  val waterC: Double?,
  val attribution: String?,
)

/**
 * `rain_nowcast` of `/v1/point`: the millimetres of each step of [stepMinutes] over the next hour; with PIAF (France) also
 * the twelve 5-minute rates in mm/h ([rate5mMmH]). [startUtc] is the start of the first step (an older API has none).
 * In Martinique and Guadeloupe only the next half hour ([horizonMinutes] 30, Météo-France's radar extended by Vigie): two
 * quarter-hours and six 5-minute rates, nothing said of the rain after them.
 */
data class RainNowcast(
  val stepMinutes: Int,
  val mmPerStep: List<Double>,
  val rate5mMmH: List<Double>? = null,
  val startUtc: Long? = null,
  /** Its credit: it names PIAF where the radar nowcast of Météo-France gives the rain (else Open-Meteo's forecast). */
  val attribution: String? = null,
  /** How long the steps cover, in minutes: 60, or 30 with the radar extended by Vigie (an older API: 60). */
  val horizonMinutes: Int = 60,
  /**
   * Whether it rains now, measured by Météo-France's radar where its last image is fresh (vigie-api ADR 0082): the steps of
   * PIAF come out a quarter of an hour late and may miss a shower under way. Null when the API does not say (an older API).
   */
  val wetNow: Boolean? = null,
  /** The rate the radar measures at the point, in mm/h (null without a fresh radar image). */
  val radarMmH: Double? = null,
  /** Where [wetNow] comes from: `radar`, or `forecast` when the radar was not read. */
  val wetNowSource: String? = null,
  /** The time of the radar image [wetNow] was read on. */
  val radarUtc: Long? = null,
  /** The strongest rate the radar measures within 1 km, in mm/h. */
  val radarNearMmH: Double? = null,
) {
  /**
   * Whether it rains now as the radar measured it, while its image is at most 20 minutes old (the card's `measuredNow`): it says
   * the step of now, which in the forecast is a forecast made a quarter of an hour before. Null when the radar was not read.
   */
  fun measuredNow(now: Long): Boolean? =
    if (wetNowSource != "radar" || wetNow == null || radarUtc == null || now - radarUtc > MEASURED_FOR_S) null else wetNow

  /**
   * The rate of the step of now when the radar measured rain: the strongest of the place and of 1 km around it, at least 0,1 mm/h,
   * as the API reads it (vigie-api ADR 0101): a shower beside the place is said where the pixel of the place is nearly dry.
   */
  val radarRate: Double
    get() = maxOf(radarMmH ?: 0.0, radarNearMmH ?: 0.0, 0.1)

  companion object {
    const val MEASURED_FOR_S = 1200L
  }

  /** Only the next half hour is known: the words say « dans la demi-heure », never « dans l’heure ». */
  val halfHour: Boolean get() = horizonMinutes < 60
}

/**
 * The three words of a rain rate in mm per hour, as the API says them (vigie-api ADR 0101) and as the app writes them everywhere: light under [MODERATE], moderate under [HEAVY], heavy from [HEAVY].
 */
object RainRate {
  const val MODERATE = 2.0
  const val HEAVY = 8.0

  enum class Level { Light, Moderate, Heavy }

  fun level(mmH: Double): Level = if (mmH >= HEAVY) Level.Heavy else if (mmH >= MODERATE) Level.Moderate else Level.Light
}

/**
 * How little the scenarios of the European model back the icon of a day (`icon_certainty`, `low` or `medium`): in such a case an icon
 * made from the single forecast of that model was right about [times] out of three over 47 days of one autumn (ADR 0151 of vigie-api).
 * An icon they back has none, nor one of which nothing is said.
 */
enum class Unsure(val key: String, val times: Int) {
  Low("low", 1),
  Medium("medium", 2);

  companion object {
    fun of(key: String?): Unsure? = entries.firstOrNull { it.key == key }
  }
}

data class Day(
  val date: String,
  val code: Int?,
  val tminC: Double?,
  val tmaxC: Double?,
  val rainMm: Double?,
  val rainProbabilityPct: Double? = null,
  /** The strongest mean wind of the day. */
  val windMaxKmh: Double? = null,
  /** Its hours of sunshine (`sunshine_h`, Open-Meteo's sunshine duration), 0 to 24. */
  val sunshineH: Double? = null,
  /** The strongest UV index of the day (`uv_max`). */
  val uvMax: Double? = null,
  /** The fresh snow of the day in cm (`snowfall_cm`). */
  val snowfallCm: Double? = null,
  /** Where its wind comes from, in degrees (`wind_deg`, worked out by the API from its 14 days of hours; vigie-api #277). */
  val windDeg: Double? = null,
  /** Its strongest gust (`gust_max`, the same). */
  val gustMax: Double? = null,
  /**
   * The rain in mm of the night that follows it, 20:00 to 8:00 at the place, when the API calls it heavy (`night_rain`, its ADR
   * 0128): its icon is that of its daytime and does not show it. Null for any other night, and an unknown one.
   */
  val heavyNightMm: Double? = null,
  /**
   * The lowest of the night that ends in its morning and the highest of its daylight, with their hour (`night_low`, `day_high`, ADR
   * 0142 of the API, else [DayExtremes]): [tminC] and [tmaxC] are those of the 24 hours of the date. Null when over or not given.
   */
  val nightLow: TimedTemperature? = null,
  val dayHigh: TimedTemperature? = null,
  /** Its icon is not sure ([Unsure]); null when the API says nothing of it. */
  val iconUnsure: Unsure? = null,
) {
  /**
   * The low and the high of the day written on its own: those of its night and its daylight, which the curve writes too; those of
   * its 24 hours once the night (the day) has begun, or when they are not given.
   */
  val lowC: Double? get() = nightLow?.takeIf { it.whole }?.c ?: tminC
  val highC: Double? get() = dayHigh?.takeIf { it.whole }?.c ?: tmaxC
}

/** A temperature (°C) at an instant (epoch seconds); [whole] when its night or its day has not begun. */
data class TimedTemperature(val c: Double, val t: Long, val whole: Boolean)

data class PressureReading(val timeUtc: Long, val hpa: Double)

/**
 * `probabilities` of `/v1/point`: the windows of `short_range` (the ensembles of PE-AROME, [members] scenarios, a window of
 * [windowHours] hours) and the credit of the block.
 */
data class Probabilities(val members: Int?, val windowHours: Int?, val windows: List<ChanceWindow>, val attribution: String?)

/**
 * One window of the ensembles, ending at [toUtc]: its chances in % by name of the API (`rain_1mm_pct`, `gust_30kt_pct`,
 * `gust_50kt_pct`, `storm_pct`, `snow_1mm_pct`, `hail_pct`…); a chance the API does not give is absent.
 */
data class ChanceWindow(val toUtc: Long, val pct: Map<String, Double>)

/**
 * AROME-PI of `short_term`: a step every [intervalMinutes] from its [ShortStep.timeUtc], the start of the step (the API
 * gives its end: the parser reads it so). [hailLevel] (`none`, `small_hail`,
 * `hail`) and [visibilityLevel] (`none`, `reduced`, `very_reduced`) are the worst the API worked out over the steps.
 */
data class ShortTerm(
  val intervalMinutes: Int,
  val steps: List<ShortStep>,
  val hailLevel: String? = null,
  val visibilityLevel: String? = null,
  val attribution: String? = null,
  /** The run of the model (`run_utc`): its licence asks for the date of the data. */
  val runUtc: Long? = null,
)

/** One step of AROME-PI: its strongest gust, its precipitation (`none`, `rain`, `snow`, `drizzle`, `freezing`…) and its rain. */
data class ShortStep(
  val timeUtc: Long,
  val gustKmh: Double?,
  val precipitation: String?,
  /** Its rain in mm (`rain_mm`, the mean of AROME-PI over a few km around the place); null from an API before the amounts. */
  val rainMm: Double? = null,
)

/**
 * The parts of `/v1/point` the home page reads for the season: avalanches (`avalanche`), drought (`drought`, VigiEau) and
 * pollen (`air_quality.pollens`). Each is null when the API does not give it.
 */
data class SeasonData(val avalanche: Avalanche? = null, val drought: Drought? = null, val pollen: Pollen? = null)

data class Avalanche(val status: String?, val maxDangerLevel: Int?, val validUntilUtc: Long?, val regionName: String?)

data class Drought(val status: String?, val maxLevel: String?, val restrictionsInForce: Boolean?)

/** Grains per m³: now by species, and the peak of each day ([PollenDay.peaks], species to value). */
data class Pollen(val now: Map<String, Double>, val days: List<PollenDay>)

data class PollenDay(val date: String, val peaks: Map<String, Double>)

/** One hour of `hourly`, starting at [timeUtc]. */
data class HourWeather(
  val timeUtc: Long,
  val tempC: Double?,
  val rainMm: Double?,
  val windKmh: Double?,
  val gustKmh: Double?,
  val windDeg: Double?,
  val weatherCode: Int?,
  val isDay: Boolean?,
  /** The chance of rain of the hour, when the forecast gives one. */
  val rainProbabilityPct: Double? = null,
  val cloudCoverPct: Double? = null,
  val feelsLikeC: Double? = null,
  /** The height of the 0 °C isotherm in m (`freezing_level_m`), where the model gives it. */
  val freezingLevelM: Double? = null,
  /** The cloud cover of each level in % (`cloud_low_pct`, `cloud_mid_pct`, `cloud_high_pct`), where the model gives it. */
  val cloudLowPct: Double? = null,
  val cloudMidPct: Double? = null,
  val cloudHighPct: Double? = null,
  /** The mean solar radiation in W/m² over the hour that ends at [timeUtc] (`shortwave_wm2`, Open-Meteo's rule). */
  val shortwaveWm2: Double? = null,
  /** The pressure at sea level in hPa and the dew point at 2 m in °C, at the start of the hour. */
  val pressureHpa: Double? = null,
  val dewPointC: Double? = null,
  /** The mean UV index over the hour. */
  val uvIndex: Double? = null,
)

/** One spot of `/v1/activities/overview` with its verdicts for the next 24 hours. */
data class Spot(val id: String, val name: String, val place: String?, val activities: List<ActivityVerdict>)

/**
 * The verdict of one activity at one spot. [verdict] and [now] are `good`, `possible`, `poor` or null; [reason] is a code
 * such as `swell_period.short`; [bestStartUtc]/[bestEndUtc] bound the best slot, end excluded.
 */
data class ActivityVerdict(
  val id: String,
  val available: Boolean,
  val verdict: String?,
  val now: String?,
  val reason: String?,
  val bestStartUtc: Long?,
  val bestEndUtc: Long?,
)

/** A high or low water of the spot, from the API's tide model. */
data class TideExtreme(val timeUtc: Long, val high: Boolean, val heightM: Double)

/** The verdict of one activity for the hour starting at [timeUtc]; [daylight] false = a night hour (no verdict shown). */
data class HourVerdict(val timeUtc: Long, val daylight: Boolean?, val verdict: String?)

/** An official coastal warning over the spot: its level (`YELLOW`, `ORANGE`, `RED`…) and when it applies, when known; the [source] to credit. */
data class CoastAlert(val level: String?, val startUtc: Long?, val endUtc: Long?, val source: String? = null)

/**
 * The hours of one spot from `/v1/activities/{spot}`: the verdict of each activity hour by hour, the tide, the coastal
 * warnings. [vigilanceKnown] false = the warnings could not be read (an empty list then means nothing). [generatedUtc]: when the
 * server worked them out, 0 when it does not say.
 */
data class SpotHours(
  val id: String,
  val name: String,
  val activities: Map<String, List<HourVerdict>>,
  val tide: List<TideExtreme>,
  val vigilanceKnown: Boolean,
  val alerts: List<CoastAlert>,
  val generatedUtc: Long = 0L,
)

/** An issuer's own words for one warning, in one of its languages (one of `texts` of `/v1/vigilances`). */
data class VigilanceWords(val event: String?, val headline: String?, val description: String?, val instruction: String?, val web: String?)

/**
 * One official warning over a place (`/v1/vigilances?lat&lon`), in its issuer's words. [endUtc] is `ends_utc`, else
 * `expires_utc` (the end of the bulletin), as the site's widget reads it. [river] is a river section near the place
 * (Vigicrues), [distanceKm] how far; an area that holds the place has none. [event] to [web] are the issuer's French words
 * when it published some; [english] its English ones when it published those too, read through [inAppLanguage].
 */
data class Vigilance(
  val id: String,
  val source: String?,
  val issuer: String?,
  val level: String?,
  val phenomenon: String?,
  val event: String?,
  val area: String?,
  val river: Boolean,
  val distanceKm: Double?,
  val onsetUtc: Long?,
  val endUtc: Long?,
  val sentUtc: Long?,
  val headline: String?,
  val description: String?,
  val instruction: String?,
  val web: String?,
  val attribution: String?,
  val english: VigilanceWords? = null,
  /** The server's time its source last told it at, when the last read could not ask that source ([KeptWarnings]): the last known. Null: read now. */
  val keptUtc: Long? = null,
) {
  /**
   * The warning in the app's language, chosen when it is shown so that a change of language needs no new read: in English
   * the issuer's English words when it published both, else the words it published, as they are.
   */
  fun inAppLanguage(): Vigilance {
    val e = english ?: return this
    if (!Lang.en) return this
    return copy(event = e.event, headline = e.headline, description = e.description, instruction = e.instruction, web = e.web, english = null)
  }
}

/**
 * The official warnings of a place. [covered] false = no official source is read for the place (a country without one,
 * or the open sea); [unavailable] = the sources of the place were not read at the API, or too long ago ([WarningsRead]), so an
 * empty list proves nothing. [riversRead] = the same for Vigicrues alone: false, no word on its warnings.
 */
data class Vigilances(
  val covered: Boolean,
  val unavailable: Boolean,
  val items: List<Vigilance>,
  val disclaimer: String?,
  val serverUtc: Long = 0L,
  val riversRead: Boolean = true,
  /** The age (s) of the copy the API holds when no source of a country answered ([WarningsRead.copyAgeS]). */
  val copyAgeS: Long? = null,
  /** Warnings of the country of the place whose area has no outline at the API: one may hold the place, so an empty list proves nothing either. */
  val unplaced: Int = 0,
  /** The phone's UTC seconds of their own read, when it is not that of the weather they stand beside ([Snapshot.fetchedAtUtc]); null when it is. */
  val fetchedAtUtc: Long? = null,
  /** The last read did not bring them: they are the last known, whatever their age ([lastKnown]). */
  val kept: Boolean = false,
) {
  /** Those of a read before, once one did not bring them: they still tell the warnings they hold, never that there is none. */
  fun lastKnown(): Vigilances = copy(kept = true, unavailable = true, riversRead = false)
}

/**
 * Everything one refresh reads. [favourite] is null when its hours could not be read, [vigilances] when the official
 * warnings could not be read and none is known of before (the rest still shows). [spotsLoaded] is false when followed spots were requested but the
 * overview could not be read (or is still loading in Stage 1), distinguishing a missing overview from a valid 200
 * response with zero matching spots. [fetchedAtUtc] records the phone's UTC seconds when this snapshot was fetched so
 * clock-skewed devices can still measure elapsed age since [PointNow.serverUtc] / [Vigilances.serverUtc]; warnings read without
 * the weather beside them have a time of their own ([Vigilances.fetchedAtUtc]).
 */
data class Snapshot(
  val place: Place,
  val point: PointNow,
  val spots: List<Spot>,
  val spotsStale: Boolean,
  val favourite: SpotHours? = null,
  val vigilances: Vigilances? = null,
  val fetchedAtUtc: Long? = null,
  val spotsLoaded: Boolean = true,
  /** The warmest announced the day before for each of the last days, by date, as kept on this phone ([Announced]). */
  val announced: Map<String, Double> = emptyMap(),
)
