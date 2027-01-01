package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.ui.scene.aerial.AerialStage
import fr.auxfilsdesidees.vigie.ui.scene.aerial.AerialStyle
import fr.auxfilsdesidees.vigie.ui.scene.aerial.Buildings
import fr.auxfilsdesidees.vigie.ui.scene.aerial.inks
import fr.auxfilsdesidees.vigie.ui.scene.place.Tone

/** A place drawn as one sees it from the air: a town, a castle. [sea]: it stands by the sea, which the picture shows. */
internal class AerialPlace(file: String, fr: String, en: String, val at: Where, val sea: Boolean, val style: AerialStyle) : DrawnPlace(file, fr, en) {
  override val asset: String
    get() = "scene/aerial/$file.bin"

  /** Something always moves there, people or boats, which a slower picture would make jump. */
  override val lively: Boolean
    get() = true

  override fun stage(file: ByteArray): Stage = AerialStage(style, file)
}

/** The places the app draws from the air. */
internal object AerialPlaces {
  val ALL =
    listOf(
      AerialPlace("honfleur", "Le Vieux Bassin de Honfleur", "The old harbour of Honfleur", Where(49.419, 0.233), sea = false, HONFLEUR),
      AerialPlace("bonifacio", "La vieille ville de Bonifacio", "The old town of Bonifacio", Where(41.387, 9.159), sea = true, BONIFACIO),
      AerialPlace("versailles", "Le château de Versailles", "The palace of Versailles", Where(48.805, 2.12), sea = false, VERSAILLES),
    )

  /** Whose what is seen there is. */
  val credit: String
    get() = Lang.pick("Relief, bâtiments et arbres : IGN. Monuments modelés à la main.", "Relief, buildings and trees: IGN. Monuments modelled by hand.")

  /** A town is its own picture up to here (km). */
  private const val KM = 4.0

  /** The place drawn that a point is in. */
  fun at(lat: Double, lon: Double): AerialPlace? = ALL.filter { it.at.kmTo(lat, lon) <= KM }.minByOrNull { it.at.kmTo(lat, lon) }
}

private fun tones(vararg all: Pair<Tone, Int>) = all.associate { (tone, rgb) -> tone to ink(rgb) }

private val HONFLEUR =
  AerialStyle(
    seed = 99,
    buildings =
      Buildings(
        walls = inks(0x6f7c8c, 0x8492a1, 0xf1e6d2, 0xc98a6a, 0x5f6c7d, 0xe6d3b0, 0xb9765a, 0xf6efe0, 0x9aa5b0),
        roofs = inks(0x5f6b7a, 0x6d7988, 0x525e6e, 0x7b8590, 0x8a6a5c),
        shade = ink(0x56647f),
        trim = ink(0xf7f0e2),
        chimney = ink(0xb8694f),
        flat = ink(0x8d929a),
        shutters = inks(0xdfe5e6, 0x8fa3a8, 0xc9d2d4, 0x6f8f9c),
        balconies = 0.2,
        shops = 0.7,
        chimneys = 9,
        dormers = 9,
      ),
    tones =
      tones(Tone.GrassLit to 0xc1cb82, Tone.GrassShade to 0x4f8565, Tone.WoodLit to 0x78a862, Tone.WoodShade to 0x235042, Tone.WaterLit to 0xa2cdc3, Tone.WaterShade to 0x3f7d86),
    air = 5400.0,
    mirror = 0.42,
  )

private val BONIFACIO =
  AerialStyle(
    seed = 108,
    buildings =
      Buildings(
        walls = inks(0xf6e3bb, 0xefd0a0, 0xfbf0d6, 0xe8c090, 0xf3d9ae, 0xe9cdb0),
        roofs = inks(0xcf8760, 0xc0744f, 0xdc9c74, 0xb56a48),
        shade = ink(0x6a6488),
        trim = ink(0xfffaf0),
        chimney = ink(0xecc9a0),
        flat = ink(0xd9b99a),
        shutters = inks(0x7f9a86, 0x8fa9b0, 0xb08a68),
        chimneys = 2,
      ),
    tones =
      tones(
        Tone.GrassLit to 0xc0c07c,
        Tone.GrassShade to 0x6f8a5a,
        Tone.WoodLit to 0x7fa063,
        Tone.WoodShade to 0x3c6048,
        Tone.RockLit to 0xfdf4e0,
        Tone.RockShade to 0xd2c0a8,
        Tone.SeaShallow to 0x7fdccb,
        Tone.Sea to 0x2c93b4,
        Tone.SeaDeep to 0x15588a,
        Tone.SandLit to 0xf8ecd0,
        Tone.SandShade to 0xd2bd96,
      ),
    air = 12_000.0,
    crags = 0.85,
    // The great rock of its shore would be out of a narrow picture, and its roofs written over.
    aside = 46.0,
    down = 44.0,
  )

private val VERSAILLES =
  AerialStyle(
    seed = 112,
    buildings =
      Buildings(
        walls = inks(0xf3e6cb, 0xead8b6, 0xf8efdc, 0xe2cba6),
        roofs = inks(0x7f8a9b, 0x8c97a6, 0xa9705a, 0x727d8f),
        shade = ink(0x61708f),
        trim = ink(0xfffaf0),
        chimney = ink(0xefe4cc),
        flat = ink(0xb9b6ae),
        shops = 0.1,
        chimneys = 6,
        dormers = 4,
      ),
    tones =
      tones(Tone.GrassLit to 0xb9cc7c, Tone.GrassShade to 0x5f9265, Tone.WoodLit to 0x78a862, Tone.WoodShade to 0x235042, Tone.WaterLit to 0x9fc0bb, Tone.WaterShade to 0x4a7678),
    air = 8000.0,
    mirror = 0.62,
  )
