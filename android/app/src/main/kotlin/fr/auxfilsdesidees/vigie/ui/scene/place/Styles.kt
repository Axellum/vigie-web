package fr.auxfilsdesidees.vigie.ui.scene.place

import fr.auxfilsdesidees.vigie.ui.scene.ink

/*
 * How each real place is painted (the site's `place/styles.ts`): its houses, its trees, the colours of its rock, its grass and its water.
 */

private fun tones(vararg all: Pair<Tone, Int>): Map<Tone, Int> = all.associate { (tone, rgb) -> tone to ink(rgb) }

private fun inks(vararg rgb: Int) = IntArray(rgb.size) { ink(rgb[it]) }

private fun town(walls: IntArray, roofs: IntArray, shade: Int = 0x61708f) = TownStyle(walls, roofs, ink(shade))

private val MED = tones(Tone.GrassLit to 0xb9bd76, Tone.GrassShade to 0x5d8464, Tone.WoodLit to 0x7fa861, Tone.WoodShade to 0x26503f)
private val OCEAN = tones(Tone.SeaShallow to 0xb4dccb, Tone.Sea to 0x5aa9b2, Tone.SeaDeep to 0x2f7396)

private val PINES = Greens(ink(0x24513f), ink(0x457a4a), ink(0x8fb25e))
private val FIRS = Greens(ink(0x1d4a48), ink(0x2f6a58), ink(0x6fa270))

private val WOODEN = town(inks(0xa5714a, 0x8d6040, 0xbd9468, 0x75533a, 0xd9c6a6, 0x9a6b48), inks(0x77695f, 0x6a5f5c, 0x857367), 0x36465f)

internal val PLACES: Map<String, PlaceStyle> =
  mapOf(
    "biarritz" to
      PlaceStyle(
        62,
        town(inks(0xfbf8f1, 0xf4ead8, 0xe6d3b6, 0xf7f1e6, 0xd9b99a, 0xfdfbf6), inks(0xb3644a, 0xc4714d, 0x7d8590, 0xa86047, 0xcfc8be)),
        MED + OCEAN + tones(Tone.RockLit to 0xe6cda6, Tone.RockShade to 0x857b85),
        PINES,
      ),
    "la-clusaz" to PlaceStyle(83, WOODEN, tones(Tone.GrassLit to 0xb9d074, Tone.GrassShade to 0x478660), FIRS),
  )
