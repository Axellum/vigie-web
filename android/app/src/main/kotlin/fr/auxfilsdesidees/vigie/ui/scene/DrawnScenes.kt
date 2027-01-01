package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachSpot
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.FollowedBeach
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.GoAnswer
import fr.auxfilsdesidees.vigie.data.GoOrNot
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaScene
import fr.auxfilsdesidees.vigie.ui.scene.aerial.AerialStage
import fr.auxfilsdesidees.vigie.ui.scene.place.PLACES
import fr.auxfilsdesidees.vigie.ui.scene.place.PlaceStage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A place the app draws, and what is seen there; [file]: its name, that of its view in `assets/scene/place/`. */
internal sealed class DrawnPlace(val file: String, private val fr: String, private val en: String) {
  /** « La chaîne des Aravis », « The Aravis range ». */
  val subject: String
    get() = Lang.pick(fr, en)

  /** Its file among those of the app; null, it needs none. */
  open val asset: String?
    get() = "scene/place/$file.bin"

  /** It has people or boats on their way: it is drawn as often as under the rain. */
  open val lively: Boolean
    get() = false

  /** Its scene, from its file once unzipped. */
  open fun stage(file: ByteArray): Stage = PlaceStage(PLACES.getValue(this.file), file)
}

/**
 * A mountain, drawn as one sees it from over the village of a ski area; [areas]: the ids of those whose page shows it. [villageM]: how
 * high that village stands. [depths]: Vigie has the depth of the snow of its massif.
 */
internal open class DrawnMountain(file: String, fr: String, en: String, val areas: List<String>, val villageM: Int, val depths: Boolean = true) : DrawnPlace(file, fr, en)

/** Where something stands, to a hundred metres. */
internal class Where(val lat: Double, val lon: Double) {
  fun kmTo(lat: Double, lon: Double): Double = Geo.km(this.lat, this.lon, lat, lon)
}

/**
 * A beach, drawn as one sees it from its sand; [sites]: where that sand is, the bathing sites whose page shows it on the site, and
 * where it is seen from when that is another end of the shore. [listed]: the beaches the app lists there, whose pages show it too; null
 * or none, the list has none of that name. [openSea]: that list had it on the open sea when it was drawn.
 */
internal class DrawnBeach(file: String, fr: String, en: String, val sites: List<Where>, val listed: List<Where>, val openSea: Boolean) : DrawnPlace(file, fr, en) {
  constructor(file: String, fr: String, en: String, sites: List<Where>, listed: Where?, openSea: Boolean) : this(file, fr, en, sites, listOfNotNull(listed), openSea)
}

/** The view of a real place chosen for another one, which gives it its sky. */
internal data class PlaceElsewhere(val of: DrawnPlace, val lat: Double, val lon: Double) : DrawnPlace(of.file, of.subject, of.subject) {
  override val asset: String?
    get() = of.asset

  override val lively: Boolean
    get() = of.lively

  override fun stage(file: ByteArray): Stage = if (of is AerialPlace) AerialStage(of.style, file, lat, lon) else PlaceStage(PLACES.getValue(this.file), file, lat, lon)
}

/**
 * What is known, hour by hour, of the waves of a beach drawn: its nearest surf spot has a forecast, read or not yet; or no spot is
 * near enough, or the beach is sheltered, and there is none.
 */
internal sealed interface SpotWaves {
  data object None : SpotWaves

  data object Reading : SpotWaves

  data object Unread : SpotWaves

  /** [oldSince]: when they were read, for a copy that could not be read again. */
  data class Known(val hours: List<SeaHour>, val attribution: String? = null, val oldSince: Long? = null) : SpotWaves
}

/**
 * The waves drawn at an hour: their height, their period; [readUtc], when they were read, when they are those of another hour;
 * [oldSince], when their forecast was, for an old copy of it.
 */
internal data class WavesDrawn(val heightM: Double, val periodS: Double?, val readUtc: Long? = null, val oldSince: Long? = null)

/**
 * The places the app draws, and what their drawing is asked and says beside it (the site's `scenes.ts`, `beaches.ts` and
 * `SceneBoard`). The other places of France have the view of another one, of their coast, of their range or of their sort, as on the
 * site: `BeachKinds.kt`, `MountainKinds.kt`. Pure.
 */
internal object DrawnScenes {
  val MOUNTAINS =
    listOf(
      DrawnMountain("chamonix", "Le mont Blanc", "Mont Blanc", listOf("ski-brevent-flegere-chamonix-b29b", "ski-aiguille-du-midi-chamonix-5b6c"), villageM = 1035),
      DrawnMountain("la-grave", "La Meije", "La Meije", listOf("ski-la-grave-bc6c"), villageM = 1870),
      DrawnMountain("la-clusaz", "La chaîne des Aravis", "The Aravis range", listOf("ski-la-clusaz-74f9"), villageM = 1040),
      DrawnMountain("gavarnie", "Le cirque de Gavarnie", "The cirque of Gavarnie", listOf("ski-gavarnie-gedre-ec30"), villageM = 1365),
      DrawnMountain("gresse-en-vercors", "Le mont Aiguille", "Mont Aiguille", listOf("ski-gresse-en-vercors-c3db"), villageM = 1205),
      DrawnMountain("mont-dore", "Le puy de Sancy", "Puy de Sancy", listOf("ski-le-grand-sancy-6945"), villageM = 1050, depths = false),
      DrawnMountain("la-mongie", "Le pic du Midi", "Pic du Midi", listOf("ski-grand-tourmalet-2f2a"), villageM = 1800),
      DrawnMountain("avoriaz", "Les Hauts-Forts", "Les Hauts-Forts", listOf("ski-avoriaz-b83a"), villageM = 1800),
      DrawnMountain("tignes", "La Grande Motte", "La Grande Motte", listOf("ski-tignes-val-d-isere-7747"), villageM = 2100),
      DrawnMountain("alpe-d-huez", "Les Grandes Rousses", "The Grandes Rousses", listOf("ski-alpe-d-huez-grand-domaine-fd9f"), villageM = 1860),
      DrawnMountain("le-lioran", "Le puy Griou", "Puy Griou", listOf("ski-le-lioran-69b4"), villageM = 1160, depths = false),
      DrawnMountain("la-bresse", "Le Hohneck", "The Hohneck", listOf("ski-la-bresse-hohneck-2812"), villageM = 900, depths = false),
      DrawnMountain("la-plagne", "Le sommet de Bellecôte", "The Sommet de Bellecôte", listOf("ski-la-plagne-6f35"), villageM = 1970),
      DrawnMountain("les-arcs", "L’aiguille Rouge", "The Aiguille Rouge", listOf("ski-les-arcs-peisey-vallandry-5161"), villageM = 1800),
      DrawnMountain("val-thorens", "L’aiguille de Péclet", "The Aiguille de Péclet", listOf("ski-val-thorens-c7bc"), villageM = 2300),
      DrawnMountain("courchevel", "La Saulire", "La Saulire", listOf("ski-les-3-vallees-e0f4"), villageM = 1750),
      DrawnMountain("les-deux-alpes", "La roche de la Muzelle", "The Roche de la Muzelle", listOf("ski-les-deux-alpes-ec45"), villageM = 1850),
      DrawnMountain("serre-chevalier", "Le Grand Aréa", "The Grand Aréa", listOf("ski-serre-chevalier-3bc2"), villageM = 1400),
      DrawnMountain("font-romeu", "Le Cambre d’Aze", "The Cambre d’Aze", listOf("ski-font-romeu-pyrenees-2000-3859"), villageM = 1800),
      DrawnMountain("saint-lary", "Le pic de l’Arbizon", "The Pic de l’Arbizon", listOf("ski-domaine-de-saint-lary-6f5e"), villageM = 830),
      DrawnMountain("metabief", "Le mont d’Or", "The Mont d’Or", listOf("ski-metabief-2915"), villageM = 1000, depths = false),
      DrawnMountain("super-besse", "Le puy Ferrand", "Puy Ferrand", listOf("ski-station-de-ski-de-super-besse-b8b6"), villageM = 1350, depths = false),
      DrawnMountain("megeve", "Le mont Blanc", "Mont Blanc", listOf("ski-megeve-saint-gervais-6333", "ski-evasion-mont-blanc-8bfd"), villageM = 1105),
    )

  val BEACHES =
    listOf(
      DrawnBeach("hossegor", "La plage d’Hossegor", "The beach of Hossegor", listOf(Where(43.664, -1.442)), listed = Where(43.662, -1.444), openSea = true),
      DrawnBeach("biarritz", "La Grande Plage de Biarritz", "The Grande Plage of Biarritz", listOf(Where(43.488, -1.558), Where(43.485, -1.562)), listed = Where(43.485, -1.559), openSea = true),
      DrawnBeach("pilat", "La dune du Pilat", "The Dune of Pilat", listOf(Where(44.600, -1.211)), listed = Where(44.600, -1.211), openSea = false),
      DrawnBeach("etretat", "Les falaises d’Étretat", "The cliffs of Étretat", listOf(Where(49.708, 0.201)), listed = null, openSea = true),
      DrawnBeach("stguirec", "L’anse de Saint-Guirec", "The cove of Saint-Guirec", listOf(Where(48.833, -3.487)), listed = Where(48.833, -3.486), openSea = false),
      DrawnBeach(
        "sables",
        "La Grande Plage des Sables-d’Olonne",
        "The Grande Plage of Les Sables-d’Olonne",
        listOf(Where(46.494, -1.783), Where(46.494, -1.789)),
        listed = Where(46.493, -1.784),
        openSea = true,
      ),
      DrawnBeach("envau", "La calanque d’En-Vau", "The Calanque d’En-Vau", listOf(Where(43.202, 5.499)), listed = Where(43.202, 5.498), openSea = false),
      DrawnBeach("palombaggia", "La plage de Palombaggia", "Palombaggia beach", listOf(Where(41.558, 9.326)), listed = Where(41.558, 9.325), openSea = true),
      DrawnBeach(
        "saintmalo",
        "Les remparts de Saint-Malo",
        "The ramparts of Saint-Malo",
        listOf(Where(48.659, -2.000), Where(48.660, -1.999), Where(48.652, -2.023), Where(48.652, -2.020)),
        listed = listOf(Where(48.659, -2.000), Where(48.657, -2.005), Where(48.654, -2.012), Where(48.653, -2.023)),
        openSea = true,
      ),
      DrawnBeach("deauville", "La plage de Deauville", "The beach of Deauville", listOf(Where(49.360, 0.064)), listed = Where(49.361, 0.064), openSea = true),
      DrawnBeach(
        "wissant",
        "Le cap Blanc-Nez, vu de Wissant",
        "Cap Blanc-Nez, seen from Wissant",
        listOf(Where(50.888, 1.660), Where(50.897, 1.673)),
        listed = Where(50.906, 1.682),
        openSea = true,
      ),
      DrawnBeach(
        "conche",
        "La Conche des Baleines, sur l’île de Ré",
        "The Conche des Baleines, on the Île de Ré",
        listOf(Where(46.244, -1.541)),
        listed = Where(46.247, -1.534),
        openSea = true,
      ),
      DrawnBeach(
        "luz",
        "La baie de Saint-Jean-de-Luz",
        "The bay of Saint-Jean-de-Luz",
        listOf(Where(43.390, -1.665), Where(43.394, -1.661)),
        listed = Where(43.391, -1.665),
        openSea = false,
      ),
      // Its coves are side by side, and see the same bell tower.
      DrawnBeach(
        "collioure",
        "Le clocher de Collioure",
        "The bell tower of Collioure",
        listOf(Where(42.527, 3.086), Where(42.528, 3.087), Where(42.524, 3.086)),
        listed = listOf(Where(42.527, 3.086), Where(42.528, 3.087), Where(42.524, 3.086), Where(42.524, 3.087)),
        openSea = false,
      ),
      DrawnBeach(
        "cassis",
        "Le cap Canaille, à Cassis",
        "Cap Canaille, at Cassis",
        listOf(Where(43.213, 5.537), Where(43.213, 5.531)),
        listed = listOf(Where(43.213, 5.538), Where(43.213, 5.531)),
        openSea = true,
      ),
      // One shingle beach, which the lists cut into fourteen bathing sites and eleven private beaches.
      DrawnBeach(
        "nice",
        "La baie des Anges, à Nice",
        "The Baie des Anges, in Nice",
        listOf(Where(43.692, 7.251), Where(43.693, 7.255), Where(43.694, 7.259), Where(43.695, 7.262), Where(43.695, 7.266), Where(43.695, 7.271), Where(43.695, 7.273)),
        listed =
          listOf(
            Where(43.692, 7.251),
            Where(43.693, 7.254),
            Where(43.694, 7.257),
            Where(43.694, 7.259),
            Where(43.694, 7.261),
            Where(43.694, 7.263),
            Where(43.695, 7.265),
            Where(43.695, 7.266),
            Where(43.695, 7.267),
            Where(43.695, 7.270),
            Where(43.695, 7.272),
          ),
        openSea = true,
      ),
      DrawnBeach(
        "baule",
        "La baie de La Baule",
        "The bay of La Baule",
        listOf(Where(47.281, -2.392), Where(47.278, -2.416), Where(47.276, -2.367)),
        listed = listOf(Where(47.277, -2.374), Where(47.277, -2.417)),
        openSea = true,
      ),
      DrawnBeach("arcachon", "La jetée Thiers, à Arcachon", "The Thiers pier, in Arcachon", listOf(Where(44.665, -1.167)), listed = Where(44.664, -1.166), openSea = false),
      DrawnBeach(
        "cannes",
        "La Croisette, à Cannes",
        "La Croisette, in Cannes",
        listOf(Where(43.548, 7.029), Where(43.549, 7.026), Where(43.546, 7.032), Where(43.550, 7.020)),
        listed = listOf(Where(43.550, 7.022), Where(43.549, 7.027)),
        openSea = true,
      ),
      DrawnBeach(
        "pampelonne",
        "La plage de Pampelonne",
        "Pampelonne beach",
        listOf(Where(43.235, 6.663), Where(43.227, 6.663), Where(43.244, 6.666), Where(43.220, 6.663)),
        listed = listOf(Where(43.229, 6.663), Where(43.235, 6.663)),
        openSea = true,
      ),
      DrawnBeach(
        "argeles",
        "Les Albères, vues d’Argelès",
        "The Albères, seen from Argelès",
        listOf(Where(42.552, 3.050), Where(42.545, 3.052), Where(42.570, 3.047)),
        listed = listOf(Where(42.551, 3.049), Where(42.566, 3.047), Where(42.573, 3.045), Where(42.555, 3.048), Where(42.563, 3.047), Where(42.546, 3.051)),
        openSea = true,
      ),
      DrawnBeach("dinard", "La plage de l’Écluse, à Dinard", "The Plage de l’Écluse, in Dinard", listOf(Where(48.636, -2.055)), listed = Where(48.636, -2.054), openSea = true),
      DrawnBeach("touquet", "La plage du Touquet", "The beach of Le Touquet", listOf(Where(50.523, 1.578)), listed = null, openSea = true),
      DrawnBeach(
        "salines",
        "La Grande Anse des Salines",
        "The Grande Anse des Salines",
        listOf(Where(14.403, -60.878), Where(14.398, -60.867)),
        listed = Where(14.402, -60.880),
        openSea = true,
      ),
      DrawnBeach("boucan", "Boucan Canot", "Boucan Canot", listOf(Where(-21.029, 55.226)), listed = listOf(Where(-21.028, 55.226), Where(-21.030, 55.224)), openSea = true),
      DrawnBeach(
        "calvi",
        "La citadelle de Calvi",
        "The citadel of Calvi",
        listOf(Where(42.557, 8.763), Where(42.556, 8.765), Where(42.561, 8.757), Where(42.556, 8.774)),
        listed = Where(42.557, 8.776),
        openSea = true,
      ),
      DrawnBeach("erquy", "La plage de Caroual, à Erquy", "The Plage de Caroual, in Erquy", listOf(Where(48.621, -2.478), Where(48.626, -2.474)), listed = Where(48.621, -2.477), openSea = true),
    )

  /** The drawing of a ski area, if it has one. */
  fun mountainOf(areaId: String): DrawnMountain? = MOUNTAINS.find { areaId in it.areas }

  /** How far from the sand a place may stand and still call that beach its own (km): the length of a small seaside town. */
  const val HERE_KM = 1.0

  /** The beach drawn where a place stands: by its position, whatever its name is. */
  fun beachAt(lat: Double, lon: Double): DrawnBeach? =
    BEACHES.map { b -> b to b.sites.minOf { it.kmTo(lat, lon) } }.filter { it.second <= HERE_KM }.minByOrNull { it.second }?.first

  /** The beach drawn where a surf spot stands. */
  fun beachOf(spot: BeachSpot): DrawnBeach? = spot.lat?.let { lat -> spot.lon?.let { beachAt(lat, it) } }

  /** How far from its position to the hundred metres a beach of the app's list may be and still be that one (km): the next is 200 m away. */
  private const val SAME_KM = 0.1

  /** The drawing of a beach of the app's list, on its own page: that very beach, not the one beside it. */
  fun beachListed(lat: Double, lon: Double): DrawnBeach? = BEACHES.find { b -> b.listed.any { it.kmTo(lat, lon) <= SAME_KM } }

  /**
   * The beaches beside a drawn one, for a place that is at one of them (`beside` of the site's `scene/beaches.ts`): on the [same] sand,
   * which its drawing shows too, or on an [other] shore, which it does not though it is near.
   */
  private class Beside(val same: List<Where> = emptyList(), val other: List<Where> = emptyList())

  private val BESIDE =
    mapOf(
      // La Gravière: one beach along the ocean, with the sea on the same side.
      "hossegor" to Beside(same = listOf(Where(43.671, -1.440), Where(43.672, -1.441))),
      // Miramar, by its bathing site and its beach; the Port-Vieux; Portu zaharra, the cove of the fishing port.
      "biarritz" to Beside(other = listOf(Where(43.490, -1.554), Where(43.488, -1.555), Where(43.483, -1.568), Where(43.484, -1.563))),
      // The Bastille.
      "stguirec" to Beside(other = listOf(Where(48.832, -3.490))),
      // The Bec de la Vallée and Port Salut, on either side.
      "dinard" to Beside(other = listOf(Where(48.636, -2.049), Where(48.640, -2.059))),
      // The Grande Terre, across the point.
      "salines" to Beside(other = listOf(Where(14.396, -60.869))),
      // Ti Boucan, the cove to the south.
      "boucan" to Beside(other = listOf(Where(-21.032, 55.222))),
      // The beach of the town of Erquy, by its bathing site and its beach, behind the point.
      "erquy" to Beside(other = listOf(Where(48.633, -2.467), Where(48.632, -2.469))),
    )

  /** How far from its bathing sites a place of « J'y vais ou pas ? » is still on the sand of a drawn beach, and at a beach beside it (km). */
  private const val SEEN_KM = 0.6
  private const val BESIDE_KM = 0.3

  /** The beach the block of « J'y vais ou pas ? » draws at a place: nearer than [beachAt], and none of another shore. As on the site (`beachSeenAt`). */
  fun beachSeen(lat: Double, lon: Double): DrawnBeach? =
    BEACHES.flatMap { b ->
        val beside = BESIDE[b.file] ?: Beside()
        b.sites.map { Triple(b, it.kmTo(lat, lon), SEEN_KM) } + beside.same.map { Triple(b, it.kmTo(lat, lon), BESIDE_KM) } + beside.other.map { Triple(null, it.kmTo(lat, lon), BESIDE_KM) }
      }
      .filter { (_, km, within) -> km <= within }
      .minByOrNull { (_, km) -> km }
      ?.first

  /** That of a beach followed from afar: of the app's list, that very beach or one of the same sand; else as at a place ([beachSeen]). */
  fun beachOf(followed: FollowedBeach): DrawnBeach? {
    val (lat, lon) = followed.at.lat to followed.at.lon
    if (followed.beachId == null) return beachSeen(lat, lon)
    return beachListed(lat, lon) ?: BEACHES.find { b -> BESIDE[b.file]?.same.orEmpty().any { it.kmTo(lat, lon) <= SAME_KM } }
  }

  /**
   * Whether the beach drawn where a place stands has the waves of the open sea: by its own line in the [list] of the app, else as the
   * beach nearest to the place. The town of Hossegor is nearer to the beaches of its lake than to the ocean it is drawn on.
   */
  fun onOpenSea(beach: DrawnBeach, list: List<NearBeach>, nearestIsCalm: Boolean): Boolean = listed(beach, list)?.tellsSea ?: !nearestIsCalm

  /** The line of a beach drawn in the [list] of the app. */
  fun listed(beach: DrawnBeach, list: List<NearBeach>): NearBeach? = list.firstOrNull { beachListed(it.lat, it.lon) === beach }

  /**
   * Whether the sheet of a beach on the map draws its waves: where its pill has a tide ([hasTide]), which the API gives on the open sea
   * only. While no tide could be read ([tidesRead] false), as the list had that beach.
   */
  fun tellsSea(beach: DrawnBeach, hasTide: Boolean, tidesRead: Boolean): Boolean = hasTide || (!tidesRead && beach.openSea)

  // -------------------------------------------------------------------------------------------------------- what is asked

  /** The instant drawn for the hour of [ts]: the hour under way as it is now, to ten minutes; another one at its middle. */
  fun instant(ts: Long, now: Long): Long {
    val hour = MountainSection.hourFrom(ts)
    return if (hour == MountainSection.hourFrom(now)) now - Math.floorMod(now, 600L) else hour + 1800
  }

  /** How old a read may be for its `current` to be the weather of now (s), as on the site. */
  private const val CURRENT_S = 3600L

  /** A village drawn no higher than this above the foot of its area is at that foot (m): the weather there is read to 50 m. */
  private const val AT_FOOT_M = 50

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

  /** The least of a rain an answer tells of and that its hour does not have (mm in the hour). */
  private const val FALLING_MM = 0.5

  /** The clouds of a sky nothing is known of, and the least of those beside a warning no fine sky goes with. */
  private const val COVERED = 0.95

  /**
   * The weather that shows an answer of « J'y vais ou pas ? »: that of its [hour], which never says the contrary of the words beside it;
   * a covered sky where nothing is known, never a fine one, and at least beside a warning of storms, of rain, of flood, of snow or of
   * violent wind, or where one is in force at that hour ([dark]). As on the site (`weatherShown`).
   */
  fun weatherShown(answer: GoAnswer, hour: HourWeather?, dark: Boolean = false): SceneWeather {
    val sky = forecastOf(hour)
    val why = (answer as? GoAnswer.No)?.why
    return when {
      answer is GoAnswer.Yes -> sky.copy(rain = 0.0, snow = 0.0)
      answer is GoAnswer.Wait || why == GoAnswer.Why.Rain || why == GoAnswer.Why.Storm ->
        (if (sky.rain > 0 || sky.snow > 0) sky else sky.falling(max(FALLING_MM, hour?.rainMm ?: 0.0), snows = false)).let { if (why == GoAnswer.Why.Storm) it.copy(storm = true) else it }
      answer is GoAnswer.Unknown || !sky.known -> SceneWeather.UNKNOWN.copy(cloud = COVERED)
      dark || (answer is GoAnswer.Warned && GoOrNot.isDark(answer.warning)) -> sky.copy(cloud = max(sky.cloud, COVERED))
      else -> sky
    }
  }

  /**
   * The weather that shows an answer for a mountain at the hour of [ts] of its section: the sky of its foot with what falls at each end;
   * never a fine one where nothing is known, nor under a warning of storms, of rain, of snow or of violent wind ([dark]: one is in force
   * then). As on the site (`mountainShown`). [villageM]: as in [mountainWeather].
   */
  fun mountainShown(answer: GoAnswer, top: PointNow?, foot: PointNow?, footM: Int?, topM: Int?, villageM: Int?, ts: Long, now: Long, dark: Boolean): SceneWeather {
    val h = if (top == null || foot == null) null else MountainSection.hours(top, foot, now).firstOrNull { MountainSection.hourFrom(it.ts) == ts }
    if (answer is GoAnswer.Unknown || foot == null || h?.footCode == null) return SceneWeather.UNKNOWN.copy(cloud = COVERED)
    val sky = mountainWeather(foot, h, atFoot = true, footM, topM, villageM, now)
    val covered = sky.copy(cloud = max(sky.cloud, COVERED))
    return when ((answer as? GoAnswer.No)?.why) {
      GoAnswer.Why.Storm -> covered.copy(storm = true)
      GoAnswer.Why.Fog -> covered.copy(fog = true)
      GoAnswer.Why.Rain, GoAnswer.Why.Snow -> covered
      else -> if (dark || (answer is GoAnswer.Warned && GoOrNot.isDark(answer.warning))) covered else sky
    }
  }

  private fun codeOn(h: MountainSection.Hour?, atFoot: Boolean): Int? = if (atFoot) h?.footCode else h?.topCode

  /**
   * The weather drawn on a mountain at the hour [h] of its section: the sky of the end read ([p]), the foot, where its village is
   * ([atFoot]), or the top until the foot is read; what the page says falls at that foot ([MountainSection.falling]), in place of what
   * the code of the hour says of it: a code of drizzle at 0 °C is snow for both; and the snow of the summits alone ([snowAbove]). Where
   * what falls at the foot is not known, that code stays the only word of it. On a village not read yet nothing falls: what is known is
   * what falls up there. The radar has its say of the hour under way in the section already ([MountainSection.hours]).
   *
   * [villageM]: where the village drawn stands. High above the foot (Avoriaz, at 1,800 m over 966 m), it has the snow of the summits
   * where snow turns to rain lower than it, and the relief no limit; the words, which are of the foot, stay ([mountainWords]).
   */
  fun mountainWeather(p: PointNow, h: MountainSection.Hour?, atFoot: Boolean, footM: Int?, topM: Int?, villageM: Int?, now: Long): SceneWeather {
    if (h == null) return SceneWeather.UNKNOWN
    val sky = SceneWeather.of(codeOn(h, atFoot), null, hourOf(p, h.ts, now)?.windKmh)
    val (_, foot, _, footKnown) = MountainSection.falling(h)
    if (atFoot && !footKnown) return sky
    val above = snowAbove(h, atFoot, footM, topM)
    if (above != null && footM != null && villageM != null && villageM > above.fromM && villageM > footM + AT_FOOT_M) return sky.falling(above.mm, snows = true)
    return sky.falling(foot?.mm, foot?.snow == true).copy(snowAbove = above)
  }

  /**
   * The snow that falls on the summits at the hour and not in the village ([MountainSection.falling]): it rains there, or nothing
   * falls, or it is not read yet; down to where the section says it turns ([MountainSection.turnsAtM]). Null where the same falls on
   * both, where the top has rain or nothing, and where what falls at the foot read is not known: the drawing then has the weather of
   * the village alone, all over.
   */
  fun snowAbove(h: MountainSection.Hour?, atFoot: Boolean, footM: Int?, topM: Int?): SnowAbove? {
    if (h == null || footM == null || topM == null) return null
    val (top, foot, _, footKnown) = MountainSection.falling(h)
    return if (top?.snow == true && foot?.snow != true && (footKnown || !atFoot)) SceneWeather.above(top.mm, MountainSection.turnsAtM(h, footM, topM)) else null
  }

  /**
   * That weather in words: those of the code, unless they say of what falls another thing than the page; and what falls on the
   * heights where the village has not the same: their snow, their rain over a dry village, which is not drawn, or their rain that
   * freezes. Until the foot is read, they are those of the top, and say so.
   */
  fun mountainWords(h: MountainSection.Hour?, atFoot: Boolean): String {
    val said = wordsThere(h, atFoot)
    val here = said ?: Lang.pick("Ciel non connu", "Sky not known")
    if (h == null) return here
    if (!atFoot) return if (said == null) here else Lang.pick("$here en haut", "$here up high")
    val (top, foot, _, footKnown) = MountainSection.falling(h)
    val told =
      when {
        !footKnown || top == null -> false
        top.snow -> foot?.snow != true
        top.freezing != null -> foot?.freezing == null
        else -> foot == null
      }
    if (!told) return here
    if (top!!.snow && foot != null && foot.freezing == null && !SceneWeather.storms(h.footCode)) return Lang.pick("Neige en haut, pluie au pied", "Snow up high, rain at the base")
    val up = MountainSection.word(top).replaceFirstChar { it.lowercaseChar() }
    return Lang.pick("$here, $up en haut", "$here, $up up high")
  }

  /** The code of the sky at an end as [wordsThere] says it: one of a fall that did not come is overcast, a fall its code does not say is that fall. */
  fun skyCode(h: MountainSection.Hour, atFoot: Boolean): Int? {
    val ends = MountainSection.falling(h)
    val fallen = if (atFoot) ends.foot else ends.top
    val code = codeOn(h, atFoot)
    return when {
      !(if (atFoot) ends.footKnown else ends.topKnown) || SceneWeather.storms(code) -> code
      fallen == null -> if (SceneWeather.falls(code)) OVERCAST else code
      SceneWeather.falls(code) && SceneWeather.snows(code) == fallen.snow -> code
      else -> if (fallen.snow) SNOWS else RAINS
    }
  }

  private const val SNOWS = 73
  private const val RAINS = 63

  /** The words of the end read; null, its sky is not known. */
  private fun wordsThere(h: MountainSection.Hour?, atFoot: Boolean): String? {
    val code = codeOn(h, atFoot)
    val said = Words.weather(code)
    val ends = h?.let(MountainSection::falling) ?: return said
    val fallen = if (atFoot) ends.foot else ends.top
    return when {
      !(if (atFoot) ends.footKnown else ends.topKnown) -> said
      SceneWeather.storms(code) -> said
      fallen == null -> if (SceneWeather.falls(code)) Words.weather(OVERCAST) else said
      SceneWeather.falls(code) && SceneWeather.snows(code) == fallen.snow -> said
      fallen.snow -> Lang.pick("Neige", "Snow")
      else -> Lang.pick("Pluie", "Rain")
    }
  }

  private const val OVERCAST = 3

  /**
   * Down to which altitude the snow of an area is read once more for its drawing: that of its village, where it is under the foot of
   * the area ([footM]) and there is snow at that foot. Null: what was read of the [snow] says enough, or the area is not drawn.
   */
  fun askedBelow(areaId: String, footM: Int?, snow: SnowDepth?): Int? {
    val villageM = mountainOf(areaId)?.villageM ?: return null
    val lowest = snow?.levels?.minByOrNull { it.elevationM } ?: return null
    return villageM.takeIf { footM != null && it < footM && lowest.depthCm > 0 }
  }

  /**
   * The altitude the snow of an area starts from, by the model's [levels][SnowDepth.levels] of its massif: the lowest one with some, in
   * the [snow] of the area or in that [below] its foot ([askedBelow]); null, none is drawn.
   */
  fun snowFromM(snow: SnowDepth?, below: SnowDepth? = null): Double? =
    (snow?.levels.orEmpty() + below?.levels.orEmpty()).filter { it.depthCm > 0 }.minOfOrNull { it.elevationM }?.toDouble()

  /**
   * How far a surf spot may be for its waves to be those of a beach (km), as on the site: on the same open coast, the model, whose
   * cells are 8 km wide, says the same of both.
   */
  private const val WAVES_KM = 8.0

  /** The surf spot whose waves are those of [beach]: the nearest one, when it is near enough. */
  fun spotOfWaves(spots: List<CatalogueSpot>, beach: DrawnBeach): CatalogueSpot? = beach.sites.first().let { spotOfWaves(spots, it.lat, it.lon) }

  /** The same for a shore at this point. */
  fun spotOfWaves(spots: List<CatalogueSpot>, lat: Double, lon: Double): CatalogueSpot? =
    spots.map { it to Geo.km(lat, lon, it.lat, it.lon) }.minByOrNull { it.second }?.takeIf { it.second <= WAVES_KM }?.first

  /**
   * The waves drawn at the hour of [ts], so that the sea is never calm under words that say it rough: for the hour under way, those
   * read now, which the page says already; else those of the forecast of [spot]; else those read now, kept for want of a forecast and
   * said so. A sea read longer ago than the app shows elsewhere ([NearbyBoard.BEACH_FRESH_S]) is no longer that of now. Null: none
   * known, the sea is drawn calm.
   */
  fun wavesAt(p: PointNow, ts: Long, now: Long, spot: SpotWaves): WavesDrawn? {
    val start = MountainSection.hourFrom(ts)
    val read = p.marine?.takeIf { now - p.serverUtc < NearbyBoard.BEACH_FRESH_S }?.let { m -> m.waveM?.let { WavesDrawn(it, m.wavePeriodS) } }
    if (read != null && start == MountainSection.hourFrom(now)) return read
    val known = spot as? SpotWaves.Known
    val forecast = known?.hours?.firstOrNull { it.timeUtc == start }
    return forecast?.waveM?.let { WavesDrawn(it, forecast.wavePeriodS, oldSince = known.oldSince) } ?: read?.copy(readUtc = p.serverUtc)
  }

  /** When a forecast was read ([readUtc]), if it is to be said: its last read [failed] and it is old, the rule of the Mer tab; else null. */
  fun oldSince(readUtc: Long, failed: Boolean, now: Long): Long? = readUtc.takeIf { failed && now - it >= Words.OLD_READ_S }

  /** What the drawing of a surf spot is asked at an hour of its page: the sky and the sea its words say, those read now for now. */
  fun spotAsk(b: Beach, at: Long, now: Long, offsetS: Int): SceneAsk {
    val air = SeaScene.airAt(b, at)
    val sea = SeaScene.seaAt(b, at)
    val code = (if (at == now) b.weather?.weatherCode else null) ?: air?.weatherCode
    return SceneAsk(instant(at, now), offsetS, SceneWeather.of(code, air?.precipMm, sea?.windKmh ?: air?.windKmh), waveM = sea?.waveM, periodS = sea?.wavePeriodS)
  }

  /** Said under a sea drawn calm for want of its waves. */
  private fun calm(why: String) = Lang.pick("mer : $why, dessinée calme", "sea: $why, drawn calm")

  /** What the drawing of a surf spot says that its page does not: that no wave of the hour is known. */
  fun spotLine(ask: SceneAsk): String? = if (ask.waveM != null) null else calmLine(SpotWaves.None)

  /** The same of a beach whose waves are those of [spot], where none of the hour is known. */
  fun calmLine(spot: SpotWaves): String = calm(whyNone(spot)).replaceFirstChar { it.uppercaseChar() }

  // -------------------------------------------------------------------------------------------------------------- the words

  /** What a screen reader says of the drawing, [hour] the words of its hour. */
  fun aria(place: DrawnPlace, hour: String): String = Lang.pick("${place.subject}, dessin. $hour", "${place.subject}, a drawing. $hour")

  /**
   * The snow on the ground as the drawing has it: from which altitude, none, or not known, and then none is drawn. [below]: that under
   * the foot of the area; [deeper]: it was to be read ([askedBelow]). [dated]: the day of the model when it is not today's
   * ([MountainSection.groundDate]).
   */
  fun snowLine(place: DrawnPlace, snow: SnowDepth?, below: SnowDepth?, deeper: Boolean, dated: String?): String {
    if (place is DrawnMountain && !place.depths && snow == null)
      return Lang.pick("Vigie n’a pas la hauteur de neige de ce massif : le dessin n’en montre pas.", "Vigie has no snow depth for this massif: the drawing shows none.")
    if (snow == null || snow.levels.isEmpty())
      return Lang.pick("L’altitude de la neige n’est pas connue aujourd’hui : le dessin n’en montre pas.", "The altitude of the snow is not known today: the drawing shows none.")
    val from = snowFromM(snow, below)?.toInt()
    val said =
      if (from == null) Lang.pick("Pas de neige au sol", "No snow on the ground")
      else
        NearbyBoard.metres(from).let {
          if (deeper && below == null) Lang.pick("Neige dès $it ; plus bas, pas de donnée", "Snow from $it up; no data below")
          else Lang.pick("Neige à partir de $it", "Snow from $it up")
        }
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

  /** Why the waves of an hour are not those of a forecast. */
  private fun whyNone(spot: SpotWaves): String =
    when (spot) {
      SpotWaves.Reading -> Lang.pick("prévision en lecture", "forecast being read")
      SpotWaves.Unread -> Lang.pick("prévision non lue", "forecast not read")
      else -> Lang.pick("pas de prévision", "no forecast")
    }

  /**
   * What a beach drawn shows at the hour of [ts]: its sky, its temperature, its wind and its waves, when these were read if they are
   * those of now kept for another hour or of an old forecast, or why the sea is calm.
   */
  fun beachLine(p: PointNow, ts: Long, now: Long, spot: SpotWaves): String {
    val hour = hourOf(p, ts, now)
    val sea =
      wavesAt(p, ts, now, spot)?.let { (heightM, periodS, readUtc, oldSince) ->
        val height = Units.sea(heightM)
        val every = periodS?.let { Lang.pick(", toutes les ${it.roundToInt()} s", ", every ${it.roundToInt()} s") }.orEmpty()
        val at = readUtc?.let { HomeBoard.hm(it, p.utcOffsetS) }
        val old = oldSince?.let { Lang.pick(" (prévision ", " (forecast ") + Words.readTime(it, now, p.utcOffsetS) + ")" }.orEmpty()
        if (at == null) Lang.pick("vagues ", "waves ") + height + every + old else Lang.pick("vagues lues à $at : $height, ", "waves read at $at: $height, ") + whyNone(spot)
      } ?: calm(whyNone(spot))
    return listOfNotNull(skyWords(p, ts, now), hour?.tempC?.let(Words::degrees), hour?.windKmh?.let { Lang.pick("vent ", "wind ") + Words.kmh(it) }, sea)
      .joinToString(" · ")
  }

  /** Whose the relief is; under a view that stands for another place, that it is not this one. */
  fun reliefCredit(place: DrawnPlace): String {
    val relief = Lang.pick("Relief : IGN", "Relief: IGN")
    return when (place) {
      is DrawnMountain,
      is DrawnBeach -> relief
      is PlaceElsewhere -> PictureCatalog.of(place.file)?.credit ?: relief
      is AerialPlace -> AerialPlaces.credit
      is MountainOfKind ->
        if (place.itself) relief else Lang.pick("Illustration : une autre montagne, pas celle-ci", "Illustration: another mountain, not this one") + " · " + relief
      is BeachOfKind -> if (place.itself) relief else Lang.pick("Illustration : une autre plage, pas celle-ci", "Illustration: another beach, not this one") + " · " + relief
      is DrawnTown ->
        when (place.scene) {
          TownScene.CITY -> Lang.pick("Illustration : une ville inventée, pas celle-ci.", "Illustration: a made-up city, not this one.")
          TownScene.VILLAGE -> Lang.pick("Illustration : un village inventé, pas celui-ci.", "Illustration: a made-up village, not this one.")
          TownScene.COUNTRY -> Lang.pick("Illustration : une campagne inventée, pas celle-ci.", "Illustration: a made-up countryside, not this one.")
        }
    }
  }

  // --------------------------------------------------------------------------------------------------------------- the size

  /** The shape of the drawing, its width over its height: the site's on a phone. */
  const val ASPECT = 8f / 5

  /** How wide a page of [w] dp draws a place, in dp: on a tablet laid flat the drawing and the hours under it stay on the screen. */
  fun width(w: Float): Float = min(w, 760f)

  /** The widest picture worked out, in pixels: past it a wider one shows no more of a relief known to a tenth of a degree. */
  private const val MAX_WIDTH = 1100f

  /** Pixels in a dp, at most: a screen of 3 gains nothing in a drawing this soft, and pays for it. */
  private const val MAX_RATIO = 2f

  /** The pixels of the layers of a drawing [w] dp wide ([width]) and [h] high, on a screen of [density] pixels in a dp: its width, its height. */
  fun pixels(w: Float, density: Float, h: Float = w / ASPECT): Pair<Int, Int> {
    val ratio = minOf(MAX_WIDTH / max(1f, w), density, MAX_RATIO)
    return max(1, Math.round(w * ratio)) to max(1, Math.round(h * ratio))
  }
}
