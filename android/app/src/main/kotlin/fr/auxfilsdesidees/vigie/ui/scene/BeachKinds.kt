package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.data.BeachSpot
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.ui.map.KeptPills
import fr.auxfilsdesidees.vigie.ui.scene.place.PLACES
import fr.auxfilsdesidees.vigie.ui.scene.place.PlaceStage
import kotlin.math.abs

/*
 * The beaches nobody drew (the site's `beachKinds.ts`): each has the real view of another one, of its coast or, where no coast is told
 * apart, of its sort (sand, cliff, cove, the sea front of a town). The page says that it is another place: only the sun, the moon, the hour
 * and the weather are those of the beach. Both sides are held to the same cases (`e2e/fixtures/scene-kinds.json`). Pure.
 */

/** One more kind is a line here, its style in [PLACES] and its view in `assets/scene/place/`; [wire]: its name on the site; [seen]: the beach the view was taken at. */
internal enum class BeachKind(val wire: String, val seen: Where) {
  SAND("sand", Where(49.373, -1.799)), // Carteret
  CLIFF("cliff", Where(49.74, 0.304)), // Yport
  COVE("cove", Where(43.211, 5.418)), // Sormiou
  TOWN("town", Where(45.62, -1.017)), // Royan
  TROPICAL("tropical", Where(16.32, -61.791)), // Deshaies
  LANDES("landes", Where(44.035, -1.343)), // Cap de l'Homy
  BASQUE("basque", Where(43.433, -1.6)), // Bidart
  CHARENTE("charente", Where(45.661, -1.137)), // Saint-Palais-sur-Mer
  BRETAGNE("bretagne", Where(47.788, -3.798)), // Raguenès
  GRANIT("granit", Where(48.835, -3.515)), // Trégastel
  FLEURIE("fleurie", Where(49.307, -0.066)), // Houlgate
  OPALE("opale", Where(50.81, 1.598)), // Ambleteuse
  LANGUEDOC("languedoc", Where(42.77, 3.04)), // Le Barcarès
  AZUR("azur", Where(43.15, 6.424)), // Cavalière
  CORSE("corse", Where(42.728, 9.208)), // the Agriates
  REUNION("reunion", Where(-21.085, 55.226)), // L'Hermitage
}

/** The beach of a kind under the sky of a real one. */
internal data class BeachOfKind(val kind: BeachKind, val lat: Double, val lon: Double) : DrawnPlace(kind.wire, "La plage", "The beach") {
  /** The view is of this very beach: the page does not say then that it is another one. */
  val itself: Boolean
    get() = kind.seen.kmTo(lat, lon) < 0.7

  override fun stage(file: ByteArray): Stage = PlaceStage(PLACES.getValue(kind.wire), file, lat, lon)
}

/** A town and its people; null, they are not known. */
internal class Neighbour(val lat: Double, val lon: Double, val population: Long?)

internal object BeachKinds {
  private class Coast(val kind: BeachKind, val south: Double, val north: Double, val west: Double, val east: Double)

  /** The coasts of France that have a view of their own, each in a box that stops short of the shores of the neighbours; the first one that holds the beach. */
  private val COASTS =
    listOf(
      Coast(BeachKind.REUNION, -21.5, -20.8, 55.1, 55.95),
      Coast(BeachKind.CORSE, 41.3, 43.1, 8.5, 9.65),
      Coast(BeachKind.COVE, 42.4, 42.545, 3.0, 3.2), // the Côte Vermeille, between Argelès and Spain
      Coast(BeachKind.LANGUEDOC, 42.4, 43.75, 2.9, 4.85),
      Coast(BeachKind.COVE, 43.0, 43.6, 4.85, 6.02), // the Côte Bleue, the calanques, Bandol
      Coast(BeachKind.AZUR, 42.9, 43.8, 6.02, 7.535),
      Coast(BeachKind.BASQUE, 43.3, 43.53, -1.795, -1.3),
      Coast(BeachKind.LANDES, 43.53, 45.58, -1.6, -0.9),
      Coast(BeachKind.CHARENTE, 45.58, 47.08, -2.5, -0.8),
      Coast(BeachKind.BRETAGNE, 47.08, 48.3, -5.2, -1.6),
      Coast(BeachKind.GRANIT, 48.3, 49.0, -5.2, -1.6),
      Coast(BeachKind.FLEURIE, 49.1, 49.75, -1.32, 0.05),
      Coast(BeachKind.FLEURIE, 49.1, 49.46, 0.05, 0.4), // the south bank of the Seine
      Coast(BeachKind.CLIFF, 49.46, 50.1, 0.05, 1.5),
      Coast(BeachKind.OPALE, 50.1, 51.1, 1.38, 2.55),
    )

  private fun coastOf(lat: Double, lon: Double): BeachKind? = COASTS.find { lat >= it.south && lat < it.north && lon >= it.west && lon < it.east }?.kind

  /** One of these [words] alone in a folded name. Not `\b`: on Android it knows every alphabet, on the site only that of English. */
  private fun wordOf(words: String) = Regex("(?<![a-z0-9_])(?:$words)(?![a-z0-9_])")

  /** The words of a name that say what the beach is, folded: « Calanque de Morgiou », « Plage des Galets ». */
  private val COVE = wordOf("calanques?|criques?|cala|calas|calo|caleta|cove")
  private val CLIFF = wordOf("falaises?|galets?|valleuse")
  private val SAND = wordOf("dunes?|sables?|grande plage")

  /** The coasts whose drawing a word of the name can change: the others have their own coves, and their own pebbles. */
  private val COVES = setOf(null, BeachKind.LANGUEDOC)
  private val CLIFFS = setOf(null, BeachKind.FLEURIE, BeachKind.OPALE)

  /** The coasts a town is drawn on: the drawings of the others have their houses, or nothing a town would deny. */
  private val TOWN_COASTS = setOf(null, BeachKind.CLIFF, BeachKind.COVE, BeachKind.LANGUEDOC, BeachKind.CHARENTE)

  /** In a town of this many people or more, this near its middle (km). */
  private val TOWNS = listOf(10_000L to 1.5, 50_000L to 3.0)

  private fun inTown(lat: Double, lon: Double, towns: List<Neighbour>) =
    towns.any { town -> TOWNS.any { (people, km) -> town.population != null && town.population >= people && Geo.km(lat, lon, town.lat, town.lon) < km } }

  /**
   * The beach a site is given: that of its coast, unless its own [name] or the town around it ([towns], those of the neighbourhood) says
   * better. Beyond the coasts told apart it has the plainest one, a beach of sand.
   */
  fun kindOf(name: String?, lat: Double, lon: Double, towns: List<Neighbour>): BeachKind {
    val coast = coastOf(lat, lon)
    val said = KeptPills.fold(name.orEmpty())
    return when {
      coast == null && abs(lat) < 24 -> BeachKind.TROPICAL
      coast in COVES && COVE in said -> BeachKind.COVE
      coast in CLIFFS && CLIFF in said -> BeachKind.CLIFF
      SAND in said -> coast ?: BeachKind.SAND
      coast in TOWN_COASTS && inTown(lat, lon, towns) -> BeachKind.TOWN
      else -> coast ?: BeachKind.SAND
    }
  }

  // ---------------------------------------------------------------------------------------------------- the beaches of the app

  /**
   * That of a beach of France by the sea. The app reads no list of the towns with their people: a beach in a town whose name says nothing
   * has the one of its coast, where the site may have the sea front.
   */
  fun of(name: String?, lat: Double, lon: Double) = BeachOfKind(kindOf(name, lat, lon, towns = emptyList()), lat, lon)

  /** That of a beach of the app's list; null outside France and by a lake or a river. */
  fun of(beach: NearBeach): BeachOfKind? = if (beach.sea && beach.french) of(beach.name, beach.lat, beach.lon) else null

  /** That of a surf spot; null where its place is not known, and outside France should the list have others. */
  fun of(spot: BeachSpot): BeachOfKind? {
    val lat = spot.lat ?: return null
    val lon = spot.lon ?: return null
    return if (NearbyParser.hasBathingSites(lat, lon)) of(spot.name, lat, lon) else null
  }

  /** That of the beach of the [list] nearest to a place, no farther than a drawn one may be ([DrawnScenes.HERE_KM]); null when that is the shore of a lake. */
  fun around(list: List<NearBeach>, lat: Double, lon: Double): BeachOfKind? =
    list.map { it to Geo.km(lat, lon, it.lat, it.lon) }.filter { it.second <= DrawnScenes.HERE_KM }.minByOrNull { it.second }?.let { of(it.first) }

  /** What is known of the waves to come of a beach nobody drew that [tellsSea]: they are not asked for, only the sea read now is drawn. */
  fun waves(tellsSea: Boolean): SpotWaves = if (tellsSea) SpotWaves.Unread else SpotWaves.None
}
