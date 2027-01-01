package fr.auxfilsdesidees.vigie.ui.scene.aerial

import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.mix
import fr.auxfilsdesidees.vigie.ui.scene.place.Tone
import kotlin.math.exp
import kotlin.math.max

/*
 * A real place seen from the air: a town from near, with its walls and its roofs measured by the IGN, its monuments modelled by hand over
 * them, and the life of its streets and of its water. The ground is that of the other real places (`place/Ground.kt`); what stands on it
 * and what moves are drawn here.
 */

/** What the buildings of a place are made of. Each list: one of it is drawn for each building. */
internal class Buildings(
  val walls: IntArray,
  val roofs: IntArray,
  val shade: Int,
  /** What surrounds a window, and the cornice. */
  val trim: Int,
  val chimney: Int,
  /** A flat roof. */
  val flat: Int,
  /** Empty: no shutters. */
  val shutters: IntArray = IntArray(0),
  /** The share of the buildings with iron balconies, and of those with shops at the foot. */
  val balconies: Double = 0.0,
  val shops: Double = 0.0,
  /** How many chimneys for a hundred metres of ridge, and dormers for a hundred metres of eave. */
  val chimneys: Int = 0,
  val dormers: Int = 0,
)

internal class AerialStyle(
  val seed: Int,
  val buildings: Buildings,
  /** The colours the ground has of its own. */
  val tones: Map<Tone, Int>,
  /** The metres its air takes to hide two thirds of what is behind, in clear weather. */
  val air: Double,
  /** How much of what stands over its water the water gives back; 0, nothing. */
  val mirror: Double = 0.0,
  /** How much its cliffs show the beds they are made of. */
  val crags: Double = 0.0,
  /** How far to the right a narrow picture looks (points); under the words of a cover, how far down the drawing is. */
  val aside: Double = 0.0,
  val down: Double = 0.0,
)

/** The light of an hour on what stands there. */
internal class AerialHour(
  /** How much of the light comes from the right, 0 to 1, how much of it there is on the walls, and on the open ground. */
  val right: Double,
  val sun: Double,
  val open: Double,
  val night: Double,
  /** Between the day and the night. */
  val dusk: Double,
  val grey: Double,
  val wet: Boolean,
  val shade: Int,
  val warm: Int,
  /** How much everything goes towards [dark]. */
  val dim: Double,
  val dark: Int,
  /** What the shadows fall on. */
  val ground: Int,
  val window: Int,
  /** What the air puts over what is far, and over how many metres. */
  val haze: Int,
  val reach: Double,
  val horizon: Int,
  val zenith: Int,
  /** Everything is under the snow, whose colours in the light, in half of it and in the shade are the next three. */
  val white: Boolean,
  val snowLit: Int,
  val snowHalf: Int,
  val snowShade: Int,
  /** What the rocks and the leaves around are like at this hour, in the shade and in the light, and how far that is from a full day. */
  val rocks: IntArray,
  val leaves: IntArray,
  val off: Double,
) {
  val day = 1 - night

  /** 1: the light comes from the right; -1: from the left. */
  val side = if (right > 0.5) 1 else -1

  /** How much of the air there is before what is [metres] away. */
  fun airAt(metres: Double): Double = 0.62 * (1 - exp(-max(0.0, metres - 250) / reach))

  fun afar(colour: Int, air: Double): Int = mix(colour, haze, air)
}

/** Glass by day. */
internal val GLASS = ink(0x33475a)

/** One of a list, by a chance of 0 to 1. */
internal fun IntArray.pick(chance: Double): Int = this[(chance * size).toInt()]
