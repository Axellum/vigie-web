package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.MapPin
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownPlace
import fr.auxfilsdesidees.vigie.data.TownWeather
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/**
 * The followed places among the towns' pills of the map, by the rule of the site (`keptPlaces.ts`): one place, one pill. A followed
 * place comes first and stands for the town, the beach or the ski area it was followed at: that one has no pill of its own, and the
 * pill has the name of the followed place, a star, and the tide or the snow. Before, its label was drawn over the pill.
 */
internal object KeptPills {
  /** A beach or a ski area of the same name this near is that one: the search gives a village, a kilometre or two from its ski area. */
  private const val SAME_NAME_KM = 5.0
  /** Named as a town this near, it takes the pill of the town: farther, they are two places. */
  private const val SAME_TOWN_KM = 2.0
  /** Under another name, it is the place whose point is this near. */
  private const val SAME_SPOT_KM = 0.3
  /** One taken from the account is at a node of 0.01°, this far at most from the point it was followed at: it is the place of that node. */
  private const val NODE_KM = 0.8
  /** Under another name this near the middle of a ski area, it is in it: its pill has the snow, the ski area keeps its own. */
  private const val IN_SKI_AREA_KM = 3.0

  /** How far from its point a pill and the name under it go, dp: a star this near lies over them. */
  private const val OVER_DP = 60.0

  /** Before every town of the base map ([TownPicker.candidate]). */
  private const val ORDER = -20_000.0
  /** The room the star takes beside the pill, dp. */
  const val STAR_ROOM = 8f

  private val MARKS = Regex("\\p{M}+")
  private val APOSTROPHES = Regex("[’‘`]")
  private val DASHES = Regex("[-‐‑–]")
  private val SPACES = Regex("\\s+")
  private val COMMA = Regex(",\\s")

  /** Lowercase, without accents, apostrophes and dashes made plain, as the site (`fold` of `places.ts`): « Le Grand Bornand » is « Le Grand-Bornand ». */
  fun fold(s: String) =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT).replace(APOSTROPHES, "'").replace(DASHES, " ").replace(SPACES, " ").trim()

  /** Whether two names are of one place, as the site (`sameName` of `places.ts`): the same, or one that begins or ends the other (« Hossegor », « Soorts-Hossegor »). */
  fun sameName(a: String, b: String): Boolean {
    val (x, y) = fold(a) to fold(b)
    if (x.isEmpty() || y.isEmpty()) return false
    return x == y || x.startsWith("$y ") || x.endsWith(" $y") || y.startsWith("$x ") || y.endsWith(" $x")
  }

  /**
   * The name of a followed place on the map, as the site's (`pillName`). One followed on the site and taken from the account has its
   * region and its country after its name (« Valloire, Savoie, France »), or its country alone, the same for a city-state: they go. A
   * comma the user typed (« Capbreton, maison ») stays, and so do those of a point without a name (« 43,66° N, 1,44° O »).
   */
  fun pillName(name: String): String {
    val parts = name.split(COMMA).map { it.trim() }
    val fromSearch = parts.size > 2 || (parts.size == 2 && fold(parts[0]) == fold(parts[1]))
    return if (fromSearch && parts[0].isNotEmpty()) parts[0] else name
  }

  private fun onNode(v: Double) = abs(v * 100 - Math.rint(v * 100)) < 1e-6

  private inline fun <T> nearest(list: List<T>, at: Place, within: Double, point: (T) -> Pair<Double, Double>, among: (T) -> Boolean): Pair<T, Double>? {
    var best: Pair<T, Double>? = null
    for (t in list) {
      val (lat, lon) = point(t)
      // A degree of latitude is 111 km: most of the list is left out without a distance, nor a name to fold.
      if (abs(lat - at.lat) * 111 > within) continue
      val km = Geo.km(lat, lon, at.lat, at.lon)
      if (km <= (best?.second ?: within) && (best == null || km < best.second) && among(t)) best = t to km
    }
    return best
  }

  /**
   * What is [known] with the [followed] places before it, each in the stead of the one it was followed at. That one is looked for in
   * [places] too, every beach and ski area: the middle of a ski area can be out of view while its village is not. The ski areas of
   * [slopes], followed themselves, have the star on their own pill.
   */
  fun merge(known: List<TownPool.Known>, followed: List<FollowedPlace>, places: List<TownPlace>, slopes: Set<String> = emptySet()): List<TownPool.Known> {
    fun starred(k: TownPool.Known) = if (k.town.kind == TownKind.SkiArea && k.town.placeId in slopes) k.copy(town = k.town.copy(starred = true)) else k
    if (followed.isEmpty()) return if (slopes.isEmpty()) known else known.map(::starred)
    val towns = known.map { it.town }.filter { it.kind == TownKind.Town }
    val gone = HashSet<String>()
    val own =
      followed.mapIndexed { i, f ->
        val at = f.place
        val name = fold(pillName(at.name))
        val rounded = onNode(at.lat) && onNode(at.lon)
        val hereKm = if (rounded) NODE_KM else SAME_SPOT_KM
        fun here(lat: Double, lon: Double) = !rounded || (abs(lat - at.lat) <= 0.005 + 1e-9 && abs(lon - at.lon) <= 0.005 + 1e-9)
        fun town(within: Double, among: (TownInView) -> Boolean) = nearest(towns, at, within, { it.lat to it.lon }, among)
        fun place(within: Double, among: (TownPlace) -> Boolean) = nearest(places, at, within, { it.lat to it.lon }, among)

        // The beach or the ski area of its name, else the nearest of all where it was followed, else the town of its name.
        val named = place(SAME_NAME_KM) { fold(it.name) == name }?.first
        val on = if (named == null) place(hereKm) { here(it.lat, it.lon) } else null
        val inTown = if (named == null) town(on?.second ?: hereKm) { here(it.lat, it.lon) }?.first else null
        var stands = named ?: on?.first?.takeIf { inTown == null }
        // The town of its name makes one with it, whatever it stands for: one name, one pill. A ski area of that name too can be
        // farther from it than a beach is from its town.
        val wide = named?.kind == TownKind.SkiArea
        val namesake = town(if (wide) SAME_NAME_KM else SAME_TOWN_KM) { fold(it.name) == name }?.first
        listOfNotNull(stands?.id, inTown?.id, namesake?.id).forEach(gone::add)
        if (stands == null && inTown == null && namesake == null) stands = place(IN_SKI_AREA_KM) { it.kind == TownKind.SkiArea }?.first
        val town =
          TownInView(
            id = "kept:${f.key}",
            name = pillName(at.label),
            lat = at.lat,
            lon = at.lon,
            order = ORDER + i,
            kind = stands?.kind ?: TownKind.Town,
            placeId = stands?.placeId,
            kept = f.key,
            of = stands?.id,
            hides = (inTown ?: namesake)?.let { it.lat to it.lon },
          )
        TownPool.Known(town, from = TownWeather.MIN_ZOOM, tile = TownWeather.MIN_ZOOM)
      }
    return own + known.filter { it.town.id !in gone }.map(::starred)
  }

  /**
   * The ski areas among [followedAreas] whose star is already on the map: at the corner of their own pill, or on the pill or the label
   * of the followed place of their name, where their own point falls on it. A second star there lay over that name. Closer to the
   * map the two part, and that place can be out of the screen: the area has its star again.
   */
  fun marked(followedAreas: List<MapPin>, followed: List<FollowedPlace>, s: TownWeatherModel.State): Set<String> {
    if (followedAreas.isEmpty()) return emptySet()
    val pills = if (s.on && s.near) s.towns.filter { it.star && s.readingOf(it) != null } else emptyList()
    val labels = labelled(followed, s).map { it.place }
    val scale = 2.0.pow(s.zoom)
    fun over(a: MapPin, lat: Double, lon: Double) =
      hypot(TownPool.worldX(lon) - TownPool.worldX(a.lon), TownPool.worldY(lat) - TownPool.worldY(a.lat)) * scale <= OVER_DP
    return followedAreas
      .filter { a ->
        pills.any { it.placeId == a.id && (it.starred || sameName(it.name, a.name)) && over(a, it.lat, it.lon) } ||
          labels.any { sameName(it.name, a.name) && Geo.km(it.lat, it.lon, a.lat, a.lon) <= SAME_NAME_KM && over(a, it.lat, it.lon) }
      }
      .mapTo(HashSet()) { it.id }
  }

  /** The beach or the ski area [followed] stands for: that of its pill, else, while it has none, what it would be without a town known. */
  fun standsFor(followed: FollowedPlace, s: TownWeatherModel.State, places: List<TownPlace>): TownPlace? {
    val pill = s.towns.firstOrNull { it.kept == followed.key } ?: merge(emptyList(), listOf(followed), places).first().town
    return pill.of?.let { id -> places.firstOrNull { it.id == id } }
  }

  /**
   * The followed places drawn by a label, their name and a star: all of them while the layer of the towns is off or the map is far out,
   * and one whose weather is not read. One without room beside the pill of another has neither, until the map comes closer: over that
   * pill, it would hide its weather. [freed]: those that have their room all the same, a beach of the sea having taken that pill's stead.
   */
  fun labelled(followed: List<FollowedPlace>, s: TownWeatherModel.State, freed: Set<String> = emptySet()): List<FollowedPlace> {
    val pills = if (s.on && s.near) s.towns.filter { it.kept != null }.associateBy { it.kept } else emptyMap()
    return followed
      .filter { f -> pills.isEmpty() || f.key in freed || pills[f.key]?.let { s.readingOf(it) == null } == true }
      .map { f -> f.copy(place = f.place.copy(name = pillName(f.place.name))) }
  }
}
