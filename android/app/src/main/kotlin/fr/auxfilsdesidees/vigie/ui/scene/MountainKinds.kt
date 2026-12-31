package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.data.SkiArea

/*
 * The mountains of no place in particular, for the French ski areas nobody drew (the site's `mountainKinds.ts`): which one an area is
 * given, by its altitudes only, and where its snow falls on the drawing. The relief is made up and the page says so; the sun, the moon,
 * the hour, the weather and how high the snow starts are those of the area. The files are in `assets/scene/kinds/`. Both sides are held
 * to the same cases (`e2e/fixtures/scene-kinds.json`). Pure.
 */

/** What stands in front of a made-up mountain: no village and no church, one would look for its name. */
internal class FrontStyle(
  /** How dense its woods are: 1 as usual, less where meadows come between them. */
  val woods: Double,
  /** The tall firs of the edges: where across the scene, 0 to 1, and their height. */
  val firs: List<Pair<Double, Double>> = emptyList(),
  /** One house, alone, at this share of the width. */
  val house: Double? = null,
  /** A tall tree, bare in winter. */
  val tree: Double? = null,
  val fence: Boolean = false,
)

/** One more kind is an entry here and its file; [wire] is its name on the site. */
internal enum class MountainKind(
  val wire: String,
  /** What the clouds start from. */
  val seed: Int,
  /** The altitudes of the foot of the made-up relief and of its highest slopes (m): snow at the top of the area only shows there. */
  val footM: Double,
  val topM: Double,
  val front: FrontStyle,
) {
  HIGH(
    "high",
    seed = 855,
    footM = 1150.0,
    topM = 2900.0,
    FrontStyle(woods = 1.0, firs = listOf(0.985 to 156.0, 0.94 to 122.0, 0.9 to 88.0, 0.86 to 60.0, 0.82 to 36.0, 0.02 to 58.0, 0.055 to 34.0)),
  ),
  FOREST(
    "forest",
    seed = 863,
    footM = 820.0,
    topM = 1720.0,
    FrontStyle(
      woods = 1.5,
      firs = listOf(0.015 to 142.0, 0.06 to 112.0, 0.105 to 128.0, 0.15 to 82.0, 0.19 to 54.0, 0.225 to 34.0, 0.985 to 74.0, 0.95 to 46.0),
      house = 0.63,
    ),
  ),
  GENTLE("gentle", seed = 649, footM = 900.0, topM = 1240.0, FrontStyle(woods = 0.5, tree = 0.12, fence = true)),
}

/** A made-up mountain under the sky of a real area. */
internal data class MountainOfKind(val kind: MountainKind, val lat: Double, val lon: Double) : DrawnPlace("$KINDS/${kind.wire}", "La montagne", "The mountain") {
  override fun stage(file: ByteArray, cover: Boolean) = MountainStage(readMountain(file), village = null, seed = kind.seed, made = this)
}

internal object MountainKinds {
  /** An area that goes up to here has the high mountain, if it is not a slope of a few metres up there. */
  private const val HIGH_M = 2250
  private const val HIGH_CLIMB_M = 300

  /** Under this climb the mountain is a gentle one. */
  private const val CLIMB_M = 250

  /**
   * The mountain an area is given; null outside France, where the model gives no snow: the drawing would be green all winter. An area
   * whose altitudes are not known has the gentlest one.
   */
  fun of(country: String?, footM: Int?, topM: Int?, lat: Double, lon: Double): MountainOfKind? {
    if (country != "FR") return null
    val climb = if (footM == null || topM == null) 0 else topM - footM
    val kind = if (climb < CLIMB_M) MountainKind.GENTLE else if (topM!! >= HIGH_M && climb >= HIGH_CLIMB_M) MountainKind.HIGH else MountainKind.FOREST
    return MountainOfKind(kind, lat, lon)
  }

  fun of(area: SkiArea): MountainOfKind? = of(area.country, area.footM, area.topM, area.lat, area.lon)

  /**
   * An altitude of the area on the drawing: as far between its foot and its top as it is between those of the area. Snow at the foot of
   * the area is snow everywhere. Null when the area does not say its altitudes: none is drawn.
   */
  fun altitudeOn(kind: MountainKind, footM: Int?, topM: Int?, fromM: Double): Double? {
    if (footM == null || topM == null || topM <= footM) return null
    val share = (fromM - footM) / (topM - footM)
    return if (share <= 0) 0.0 else lerp(kind.footM, kind.topM, clamp(share))
  }

  /** What a drawing is asked, its altitudes brought to those of [place] when it is made up: the snow on the ground, and that which falls on the summits alone. */
  fun onto(place: DrawnPlace, footM: Int?, topM: Int?, ask: SceneAsk): SceneAsk {
    if (place !is MountainOfKind) return ask
    fun on(fromM: Double) = altitudeOn(place.kind, footM, topM, fromM)
    val above = ask.weather.snowAbove?.let { snow -> on(snow.fromM)?.let { snow.copy(fromM = it) } }
    return ask.copy(weather = ask.weather.copy(snowAbove = above), snowFromM = ask.snowFromM?.let(::on))
  }
}
