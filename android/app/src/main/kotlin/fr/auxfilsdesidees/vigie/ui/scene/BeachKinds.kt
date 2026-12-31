package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.data.BeachSpot
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.ui.map.KeptPills
import kotlin.math.abs

/*
 * The beaches of no place in particular, for those nobody drew (the site's `beachKinds.ts`): which one a beach is given, and where it
 * looks. The drawing is made up and the page says so; only the sun, the moon, the hour and the weather are those of the beach. How each
 * is drawn is in `BeachKindMarks.kt`, its land in `assets/scene/kinds/`. Both sides are held to the same cases
 * (`e2e/fixtures/scene-kinds.json`). Pure.
 */

/** One more kind is a line here, its style ([BEACH_KIND_STYLES]) and its file; [wire] is the name of both on the site. */
internal enum class BeachKind(val wire: String) {
  SAND("sand"),
  CLIFF("cliff"),
  COVE("cove"),
  TOWN("town"),
  TROPICAL("tropical"),
}

/** Where the files of the made-up places are, among those of `assets/scene/`. */
internal const val KINDS = "kinds"

/** A made-up beach under the sky of a real one. */
internal data class BeachOfKind(val kind: BeachKind, val lat: Double, val lon: Double) : DrawnPlace("$KINDS/${kind.wire}", "La plage", "The beach") {
  override fun stage(file: ByteArray, cover: Boolean): Stage {
    val style = BEACH_KIND_STYLES.getValue(kind)
    return BeachStage(readCoast(file, style), style, seed = kind.wire.sumOf { it.code }, lat, lon, azimuth = BeachKinds.facing(lat, lon))
  }
}

/** A town and its people; null, they are not known. */
internal class Neighbour(val lat: Double, val lon: Double, val population: Long?)

internal object BeachKinds {
  /** One of these [words] alone in a folded name. Not `\b`: on Android it knows every alphabet, on the site only that of English. */
  private fun wordOf(words: String) = Regex("(?<![a-z0-9_])(?:$words)(?![a-z0-9_])")

  /** The words of a name that say what the beach is, folded: « Calanque de Morgiou », « Plage des Galets ». */
  private val COVE = wordOf("calanques?|criques?|cala|calas|calo|caleta|cove")
  private val CLIFF = wordOf("falaises?|galets?|valleuse")
  private val SAND = wordOf("dunes?|sables?|grande plage")

  /** In a town of this many people or more, this near its middle (km). */
  private val TOWNS = listOf(10_000L to 1.5, 50_000L to 3.0)

  private fun inTown(lat: Double, lon: Double, towns: List<Neighbour>) =
    towns.any { town -> TOWNS.any { (people, km) -> town.population != null && town.population >= people && Geo.km(lat, lon, town.lat, town.lon) < km } }

  /**
   * The beach a site is given: by its latitude, then by what its own [name] says, then by the town around it ([towns], those of the
   * neighbourhood). Most say nothing of all this: they have the plainest one, a beach of sand.
   */
  fun kindOf(name: String?, lat: Double, lon: Double, towns: List<Neighbour>): BeachKind {
    val said = KeptPills.fold(name.orEmpty())
    return when {
      abs(lat) < 24 -> BeachKind.TROPICAL
      COVE in said -> BeachKind.COVE
      CLIFF in said -> BeachKind.CLIFF
      SAND in said -> BeachKind.SAND
      inTown(lat, lon, towns) -> BeachKind.TOWN
      else -> BeachKind.SAND
    }
  }

  /**
   * Where the sea is, seen from the sand, so that the sun does not set over the water of the Languedoc: one direction for each of the
   * three seas of mainland France, the side of the sunset elsewhere. A coast that turns its back on its sea is not known here.
   */
  fun facing(lat: Double, lon: Double): Double =
    when {
      lat > 41 && lat < 44.2 && lon > 2.9 && lon < 10 -> 160.0 // the Mediterranean
      lat > 48.55 && lat < 50 && lon > -4.8 && lon < 1.5 -> 340.0 // the Channel
      else -> 280.0 // the Atlantic, the north of the Channel, overseas
    }

  // ---------------------------------------------------------------------------------------------------- the beaches of the app

  /**
   * That of a beach of France by the sea. The app reads no list of the towns with their people: a beach in a town whose name says nothing
   * has the plain one of sand, where the site has the sea front.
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

  /** What is known of the waves to come of a made-up beach that [tellsSea]: they are not asked for, only the sea read now is drawn. */
  fun waves(tellsSea: Boolean): SpotWaves = if (tellsSea) SpotWaves.Unread else SpotWaves.None
}
