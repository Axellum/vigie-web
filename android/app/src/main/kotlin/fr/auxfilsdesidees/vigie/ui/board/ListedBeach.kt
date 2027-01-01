package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.BathingSite
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachAirDay
import fr.auxfilsdesidees.vigie.data.BeachAirHour
import fr.auxfilsdesidees.vigie.data.BeachListing
import fr.auxfilsdesidees.vigie.data.BeachSpot
import fr.auxfilsdesidees.vigie.data.BeachTide
import fr.auxfilsdesidees.vigie.data.BeachWeather
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.SunDay
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.scene.SpotWaves
import kotlin.math.abs

/**
 * A beach of the catalogue as the Mer page shows a surf spot (one page for both, asked by the author on 01/01/2027): its weather hour by
 * hour, its tide, its water. Its waves hour by hour are those of a surf spot beside it, which the page names; without one, those read now
 * and nothing for the hours to come. What is not known stays null and is not shown.
 */
internal object ListedBeach {
  private const val NBSP = '\u00A0'
  private const val CHIPS = 3
  private const val DAY_S = 86_400L

  /**
   * The beaches with a chip: the kept ones, else the nearest that tells the sea, first, then the nearest by the sea, three in all, never two
   * of the same name; and the one [opened] from the list.
   */
  fun chips(beaches: List<NearBeach>, kept: List<String>, opened: NearBeach?): List<NearBeach> {
    val keptHere = kept.mapNotNull { id -> beaches.firstOrNull { it.id == id } }
    val first =
      keptHere.ifEmpty {
        val sea = beaches.filter { it.sea }
        (listOfNotNull(sea.firstOrNull { it.tellsSea }) + sea).distinctBy { NearbyBoard.shortName(it.name) }.take(CHIPS)
      }
    return (first + listOfNotNull(opened)).distinct()
  }

  /** The words of the [chips]: the short name, with the distance where two have the same. */
  fun labels(chips: List<NearBeach>): List<String> {
    val names = chips.map { NearbyBoard.shortName(it.name) }
    return chips.mapIndexed { i, b -> if (names.count { it == names[i] } > 1) "${names[i]} · ${Words.km(b.distanceKm)}" else names[i] }
  }

  /** The one the page opens on: the first that has waves and a tide to tell, else the first. */
  fun first(chips: List<NearBeach>): NearBeach? = chips.firstOrNull { it.tellsSea } ?: chips.firstOrNull()

  /** « Vagues et houle : prévision de La Gravière, à 2,1 km »: [spot] is not the beach itself. */
  fun wavesOf(spot: CatalogueSpot, beach: NearBeach, waves: SpotWaves, now: Long, offsetS: Int): String? {
    if (waves !is SpotWaves.Known) return null
    val at = Words.km(Geo.km(beach.lat, beach.lon, spot.lat, spot.lon))
    val old = waves.oldSince?.let { " · " + Words.readTime(it, now, offsetS) }.orEmpty()
    return Lang.pick("Vagues et houle$NBSP: prévision de ${spot.name}, à $at", "Waves and swell: forecast of ${spot.name}, $at away") + old
  }

  /**
   * The [beach] with its weather [p], its [tide], the class of its bathing water and its [waves] ([wavesOf]: whose they are). The sea off the
   * coast is not the water of a beach that is sheltered or not judged: neither waves nor tide are then given.
   */
  fun of(beach: NearBeach, p: PointNow, tide: BeachTide?, quality: String?, waves: SpotWaves, wavesOf: String?, now: Long): Beach {
    val sea = NearbyBoard.beachNow(NearbyBoard.withSea(p, beach.tellsSea), p.serverUtc, now).marine
    val water = tide?.takeIf { beach.tellsSea && !hardly(it) }
    val spot = (waves as? SpotWaves.Known)?.takeIf { beach.tellsSea }
    val spotHours = spot?.hours.orEmpty().associateBy { it.timeUtc }
    val hourNow = now - Math.floorMod(now, 3600L)
    val hours =
      p.hours.map { h ->
        val s = spotHours[h.timeUtc]
        // For the hour under way, the sea read at the beach itself.
        val read = sea?.takeIf { h.timeUtc == hourNow && it.waveM != null }
        SeaHour(
          timeUtc = h.timeUtc,
          waveM = if (read != null) read.waveM else s?.waveM,
          wavePeriodS = if (read != null) read.wavePeriodS else s?.wavePeriodS,
          waveFromDeg = if (read != null) read.waveFromDeg else s?.waveFromDeg,
          swellM = if (read != null) read.swellM else s?.swellM,
          swellPeriodS = if (read != null) read.swellPeriodS else s?.swellPeriodS,
          swellFromDeg = if (read != null) read.swellFromDeg else s?.swellFromDeg,
          windKmh = h.windKmh,
          gustKmh = h.gustKmh,
          windFromDeg = h.windDeg,
          windRelative = null,
          tideM = water?.heights?.get(h.timeUtc),
          tideTrend = null,
          daylight = h.isDay,
        )
      }
    return Beach(
      spot = BeachSpot(beach.id, beach.name, null, beach.lat, beach.lon, null, null, null),
      hasForecast = true,
      hasActivities = false,
      hours = hours,
      activities = emptyList(),
      extremes = water?.extremes.orEmpty(),
      coefficients = water?.coefficients.orEmpty(),
      sun = sun(p, now),
      waterC = sea?.waterC,
      bathing = quality?.let { BathingSite(null, null, it) },
      forecastCredit = listOfNotNull(water?.attribution, spot?.attribution).joinToString(" ").ifEmpty { null },
      activitiesCredit = null,
      waterCredit = listOfNotNull(p.provider, sea?.attribution).joinToString(" ").ifEmpty { null },
      readUtc = p.serverUtc,
      weather = weather(p),
      listed =
        BeachListing(
          credit = NearbyBoard.beachCredit(seaCredit(p.copy(marine = sea), spot ?: SpotWaves.None), p.provider, water, quality != null),
          waves = wavesOf?.takeIf { spot != null },
        ),
    )
  }

  /** Whether the sea hardly moves there (the Mediterranean): its page then has no row of a tide. */
  private fun hardly(tide: BeachTide): Boolean = tide.extremes.zipWithNext().maxOfOrNull { (a, b) -> abs(a.heightM - b.heightM) }.let { it != null && it < TidePorts.HARDLY_ANY_M }

  private fun weather(p: PointNow) =
    BeachWeather(
      utcOffsetS = p.utcOffsetS,
      tempC = p.tempC,
      feelsLikeC = p.feelsLikeC,
      weatherCode = p.weatherCode,
      windKmh = p.windKmh,
      windFromDeg = p.windDeg,
      gustKmh = p.gustKmh,
      uvIndex = p.uvIndex,
      rain1hMm = p.rain1hMm,
      hours = p.hours.map { BeachAirHour(it.timeUtc, it.tempC, it.rainMm, it.rainProbabilityPct, it.weatherCode, it.isDay, it.windKmh, it.windDeg, it.gustKmh, it.uvIndex) },
      days = p.days.map { BeachAirDay(it.date, it.code, it.tminC, it.tmaxC, it.rainMm, it.rainProbabilityPct, it.windMaxKmh, it.gustMax, it.uvMax, it.sunshineH) },
      credit = p.weatherAttribution,
    )

  /** The days of sun around [now], worked out by Vigie: that under way, then the next ones. */
  private fun sun(p: PointNow, now: Long): List<SunDay> {
    val out = ArrayList<SunDay>()
    var t = now - DAY_S
    while (t < now + 2 * DAY_S) {
      val rise = HomeBoard.sunTimes(p, t)?.rise ?: break
      val set = HomeBoard.sunTimes(p, rise + 600)?.set ?: break
      out += SunDay(rise, set)
      t = set + 600
    }
    return out.filter { it.sunsetUtc > now }
  }
}
