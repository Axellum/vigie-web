package fr.auxfilsdesidees.vigie.ui.scene

import android.content.Context
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.ui.Words
import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

/*
 * The places of France that are neither a beach nor a mountain: each has one of three made-up landscapes, by the people who live around it.
 * The page says that it is made up; the sun, the moon, the hour, the weather and the season are those of the place. Nothing is asked of a
 * server: the towns come with the app.
 */

internal enum class TownScene(val wire: String, val fr: String, val en: String, val drawing: () -> TownDrawing) {
  CITY("city", "La ville", "The city", { TownCity }),
  VILLAGE("village", "Le village", "The village", { TownVillage() }),
  COUNTRY("country", "La campagne", "The countryside", { TownCountry }),
}

/** The landscape of a kind under the sky of a real place. It has no file: it is all drawn by the app. */
internal data class DrawnTown(val scene: TownScene, val lat: Double, val lon: Double) : DrawnPlace(scene.wire, scene.fr, scene.en) {
  override val asset: String?
    get() = null

  override fun stage(file: ByteArray): Stage = TownStage(scene.drawing(), lat, lon)
}

/** The towns of `assets/scene/towns.bin` (`tools/town_list_asset.py`), from the south to the north. */
internal class TownList(private val lats: IntArray, private val lons: IntArray, private val people: IntArray) {
  val size
    get() = lats.size

  /** [people]: how many live there, to a hundred. [abroad]: over the border. */
  class Near(val km: Double, val people: Int, val abroad: Boolean)

  /** Those within [NEAR_KM] of a point, the nearest first. */
  fun near(lat: Double, lon: Double): List<Near> {
    val reach = NEAR_KM / 111.0
    val south = (lat - reach - SOUTH) * LAT_STEPS
    val north = (lat + reach - SOUTH) * LAT_STEPS
    val wide = reach / cos(Math.toRadians(lat))
    var i = lats.binarySearch(max(0.0, south).toInt()).let { if (it < 0) -it - 1 else it }
    while (i > 0 && lats[i - 1] >= south) i--
    val out = ArrayList<Near>()
    while (i < size && lats[i] <= north) {
      val x = lons[i] / LON_STEPS + WEST
      if (abs(x - lon) <= wide) {
        val km = Geo.km(lat, lon, lats[i] / LAT_STEPS + SOUTH, x)
        if (km <= NEAR_KM) out += Near(km, if (people[i] == ABROAD) 0 else people[i] * 100, people[i] == ABROAD)
      }
      i++
    }
    return out.sortedBy { it.km }
  }

  companion object {
    /** Farther than this from every town, nothing says whether a point is in the open country or out at sea. */
    const val NEAR_KM = 16.0
    private const val SOUTH = 41.0
    private const val WEST = -6.0
    private const val LAT_STEPS = 5000.0
    private const val LON_STEPS = 4000.0
    private const val ABROAD = 0xffff

    fun read(file: InputStream): TownList {
      val raw = GZIPInputStream(file).use { it.readBytes() }
      val data = DataInputStream(raw.inputStream())
      fun column() = IntArray(raw.size / 6) { data.readUnsignedShort() }
      return TownList(column(), column(), column())
    }

    private const val ASSET = "scene/towns.bin"

    @Volatile private var kept: TownList? = null

    /** The list of the app, read once. A few tens of milliseconds the first time: not on the thread of the screen. */
    fun of(context: Context): TownList = kept ?: synchronized(this) { kept ?: read(context.assets.open(ASSET)).also { kept = it } }
  }
}

internal object DrawnTowns {
  /** A town of this many people is a city: nobody calls Bayonne or Carcassonne a village. */
  private const val CITY = 30_000

  /** So are smaller ones side by side, when as many live within [AROUND_KM]. */
  private const val CITY_AROUND = 60_000
  private const val AROUND_KM = 3.0

  /** How far a town goes from its middle: a circle as wide as its people need, so many of them to a square kilometre; a village never less than [VILLAGE_KM]. */
  private const val CITY_DENSITY = 3_000.0
  private const val VILLAGE_DENSITY = 800.0
  private const val VILLAGE_KM = 1.2

  private fun reach(people: Int, density: Double) = sqrt(people / (density * PI))

  /**
   * The landscape of a point of mainland France or of Corsica; null elsewhere. [inFrance]: its region is known to be there; else the
   * nearest town says on which side of the border it is. The list does not know the shore: a point at sea near a town has a landscape too.
   */
  fun sceneAt(list: TownList, lat: Double, lon: Double, inFrance: Boolean = false): TownScene? {
    if (!NearbyParser.inMainland(lat, lon)) return null
    val near = list.near(lat, lon)
    // Far from every town: the open country when its region is known, perhaps the sea when it is not.
    if (!inFrance && near.firstOrNull()?.abroad != false) return null
    val towns = near.filter { !it.abroad }
    return when {
      towns.any { it.people >= CITY && it.km <= reach(it.people, CITY_DENSITY) } || towns.filter { it.km <= AROUND_KM }.sumOf { it.people } >= CITY_AROUND -> TownScene.CITY
      towns.any { it.km <= max(VILLAGE_KM, reach(it.people, VILLAGE_DENSITY)) } -> TownScene.VILLAGE
      else -> TownScene.COUNTRY
    }
  }

  /** The landscape of a place that has neither a beach nor a mountain of its own: the page looks for those first. Null outside France. */
  fun at(list: TownList, place: Place): DrawnTown? = sceneAt(list, place.lat, place.lon, inFrance = place.region in Words.METROPOLE)?.let { DrawnTown(it, place.lat, place.lon) }

  /** The same with the list of the app. Not on the thread of the screen ([TownList.of]). */
  fun at(context: Context, place: Place): DrawnTown? = at(TownList.of(context), place)
}
