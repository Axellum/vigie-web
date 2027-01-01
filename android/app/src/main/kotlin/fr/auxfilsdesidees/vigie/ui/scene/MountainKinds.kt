package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.ui.scene.place.PLACES
import fr.auxfilsdesidees.vigie.ui.scene.place.PlaceStage

/*
 * The mountains of the French ski areas nobody drew (the site's `mountainKinds.ts`): each has the real view of another one, of its range
 * or, in the northern Alps, of its altitudes; and where its snow falls on the drawing. The page says that it is another place; the sun, the
 * moon, the hour, the weather and how high the snow starts are those of the area. Both sides are held to the same cases
 * (`e2e/fixtures/scene-kinds.json`). Pure.
 */

/**
 * One more kind is an entry here, its style in [PLACES] and its view in `assets/scene/place/`; [wire] is its name on the site. [footM],
 * [topM]: the altitudes of its village and of its highest slopes (m): snow at the top of the area only shows there. [seen]: the village.
 */
internal enum class MountainKind(val wire: String, val footM: Double, val topM: Double, val seen: Where) {
  HIGH("high", footM = 1500.0, topM = 3300.0, Where(45.383, 6.72)), // Pralognan-la-Vanoise
  FOREST("forest", footM = 910.0, topM = 1700.0, Where(45.342, 5.814)), // Saint-Pierre-de-Chartreuse
  GENTLE("gentle", footM = 1300.0, topM = 1540.0, Where(45.643, 5.984)), // La Féclaz
  SOUTH("south", footM = 1660.0, topM = 2830.0, Where(44.668, 6.776)), // Ceillac
  PYRENEES("pyrenees", footM = 960.0, topM = 2690.0, Where(42.796, 0.411)), // Loudenvielle
  AUVERGNE("auvergne", footM = 1050.0, topM = 1700.0, Where(45.514, 2.733)), // Chastreix
  JURA("jura", footM = 880.0, topM = 1570.0, Where(46.303, 5.939)), // Lélex
  VOSGES("vosges", footM = 570.0, topM = 1140.0, Where(47.859, 6.825)), // Saint-Maurice-sur-Moselle
  NEEDLES("needles", footM = 770.0, topM = 1740.0, Where(41.75, 9.171)), // Zonza
}

/** The mountain of a kind under the sky of a real area. */
internal data class MountainOfKind(val kind: MountainKind, val lat: Double, val lon: Double) : DrawnPlace(kind.wire, "La montagne", "The mountain") {
  /**
   * The view is of this very area: the page does not say then that it is another one, and its altitudes are the real ones. The runs of
   * Saint-Pierre-de-Chartreuse, 2.4 km from its view, are behind the eye: that is another mountain.
   */
  val itself: Boolean
    get() = kind.seen.kmTo(lat, lon) < 2

  override fun stage(file: ByteArray): Stage = PlaceStage(PLACES.getValue(kind.wire), file, lat, lon)
}

internal object MountainKinds {
  /** Which range an area of France is in; null in the northern Alps, which have three views, by the altitudes. */
  private fun rangeOf(lat: Double, lon: Double): MountainKind? =
    when {
      lon > 8.3 -> MountainKind.NEEDLES
      lat < 43.4 && lon < 3.2 -> MountainKind.PYRENEES
      lat > 47.6 && lon > 6 -> MountainKind.VOSGES
      // The Jura stops at the Rhône and at the lake of Geneva.
      if (lat > 46.45) lon > 5.2 else if (lat > 46.12) lon > 5.2 && lon < 6.1 else lat > 45.72 && lon > 5.3 && lon < 5.83 -> MountainKind.JURA
      lon < 5 -> MountainKind.AUVERGNE
      // South of the Drac and of the Lautaret.
      lat < 44.8 || (lat < 45.06 && lon > 6.25) -> MountainKind.SOUTH
      else -> null
    }

  /** An area that goes up to here has the high mountain, if it is not a slope of a few metres up there. */
  private const val HIGH_M = 2250
  private const val HIGH_CLIMB_M = 300

  /** Under this climb the mountain is a gentle one. */
  private const val CLIMB_M = 250

  /**
   * The mountain an area is given: that of its range, and in the northern Alps by its altitudes; null outside France, where the model gives
   * no snow: the drawing would be green all winter. An area whose altitudes are not known has the gentlest one there.
   */
  fun of(country: String?, footM: Int?, topM: Int?, lat: Double, lon: Double): MountainOfKind? {
    if (country != "FR") return null
    val climb = if (footM == null || topM == null) 0 else topM - footM
    val kind = rangeOf(lat, lon) ?: if (climb < CLIMB_M) MountainKind.GENTLE else if (topM!! >= HIGH_M && climb >= HIGH_CLIMB_M) MountainKind.HIGH else MountainKind.FOREST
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

  /**
   * Where the snow of an area starts on the view it is given: at its real altitude on a view of its own, brought to that of another.
   * Snow at the foot of the area is snow everywhere on both: nothing is known of it lower.
   */
  fun altitudeOn(place: MountainOfKind, footM: Int?, topM: Int?, fromM: Double): Double? =
    if (!place.itself) altitudeOn(place.kind, footM, topM, fromM) else if (footM != null && fromM <= footM) 0.0 else fromM

  /** The snow of a town chosen for a ski area: everywhere when the foot of the area has some, else nowhere. */
  private fun white(footM: Int?, fromM: Double): Double? = 0.0.takeIf { footM != null && fromM <= footM }

  /** What a drawing is asked, its altitudes those of [place]: the snow on the ground, and that which falls on the summits alone. */
  fun onto(place: DrawnPlace, footM: Int?, topM: Int?, ask: SceneAsk): SceneAsk {
    fun on(fromM: Double): Double? =
      when (place) {
        is MountainOfKind -> altitudeOn(place, footM, topM, fromM)
        // The mountain of another area chosen for this one: as far over its village as it is over the foot of the area.
        is PlaceElsewhere ->
          when (val of = place.of) {
            is DrawnMountain -> footM?.let { if (fromM <= it) 0.0 else of.villageM + fromM - it }
            is AerialPlace -> white(footM, fromM)
            else -> null
          }
        // A town is white or is not: when the foot of the area is.
        is DrawnTown -> white(footM, fromM)
        // A beach chosen for a ski area stays a beach.
        is BeachOfKind -> null
        else -> fromM
      }
    val above = ask.weather.snowAbove?.let { snow -> on(snow.fromM)?.let { snow.copy(fromM = it) } }
    return ask.copy(weather = ask.weather.copy(snowAbove = above), snowFromM = ask.snowFromM?.let(::on))
  }
}
