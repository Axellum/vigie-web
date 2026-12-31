package fr.auxfilsdesidees.vigie.ui.scene.place

import fr.auxfilsdesidees.vigie.ui.scene.ink

/*
 * How each real place is painted (the site's `place/styles.ts`): its houses, its trees, the colours of its rock, its grass and its water.
 */

private fun tones(vararg all: Pair<Tone, Int>): Map<Tone, Int> = all.associate { (tone, rgb) -> tone to ink(rgb) }

private fun inks(vararg rgb: Int) = IntArray(rgb.size) { ink(rgb[it]) }

private fun town(walls: IntArray, roofs: IntArray, shade: Int = 0x61708f, stone: Int = 0xcdbfa8) = TownStyle(walls, roofs, ink(shade), ink(stone))

private val MED = tones(Tone.GrassLit to 0xb9bd76, Tone.GrassShade to 0x5d8464, Tone.WoodLit to 0x7fa861, Tone.WoodShade to 0x26503f)
private val OCEAN = tones(Tone.SeaShallow to 0xb4dccb, Tone.Sea to 0x5aa9b2, Tone.SeaDeep to 0x2f7396)
private val CHANNEL = tones(Tone.SeaShallow to 0xb9d6c4, Tone.Sea to 0x69a7a6, Tone.SeaDeep to 0x3c7686, Tone.SandLit to 0xefdfbd, Tone.SandShade to 0xbfa684)
private val LAGOON = tones(Tone.SeaShallow to 0xa9ecd8, Tone.Sea to 0x35bcc4, Tone.SeaDeep to 0x1477a6, Tone.SandLit to 0xfdf0d2, Tone.SandShade to 0xd8c098)

private val PINES = Greens(ink(0x24513f), ink(0x457a4a), ink(0x8fb25e))
private val FIRS = Greens(ink(0x1d4a48), ink(0x2f6a58), ink(0x6fa270))
private val PALMS = Greens(ink(0x1c5a42), ink(0x3a8650), ink(0x8cc060))

private val SOUTH = town(inks(0xf0d9b5, 0xe8c08e, 0xf3e6cf, 0xdfa67c, 0xf6eede, 0xe9cfa4, 0xd9b48f), inks(0xc8714a, 0xb8623f, 0xd58358, 0xa95a41), 0x5b6a8c)
private val WHITE = town(inks(0xf7f1e6, 0xfbf8f1, 0xefe3cf, 0xf4ead8, 0xe6d3b6, 0xfdfbf6), inks(0xcfc4b8, 0xc97a55, 0xb96a48, 0xd9d2c8, 0xd58e66))
private val SLATE = town(inks(0xe6ddcc, 0xf2ece0, 0xcfc3b0, 0xf6f1e6, 0xd8cbb6, 0xbfb3a3), inks(0x5e6a7a, 0x6b7685, 0x525d6d, 0x77808c), 0x55637f)
private val WOODEN = town(inks(0xa5714a, 0x8d6040, 0xbd9468, 0x75533a, 0xd9c6a6, 0x9a6b48), inks(0x77695f, 0x6a5f5c, 0x857367), 0x36465f)
private val STONE = town(inks(0xe0d3bd, 0xcbbba2, 0xeee4d2, 0xb9a78e, 0xd9c4a2, 0xa98c6c), inks(0x5a6472, 0x66707c, 0x6e6a6a, 0x515a68), 0x46546c)

internal val PLACES: Map<String, PlaceStyle> =
  mapOf(
    "calvi" to PlaceStyle(12, SOUTH, MED + tones(Tone.RockLit to 0xecd3ac, Tone.RockShade to 0x8b8494), PINES),
    "arcachon" to PlaceStyle(5, town(inks(0xf4ead8, 0xf7f2e8, 0xe9d3b4, 0xefe0c6, 0xfbf8f1, 0xd9b99a), inks(0xc4714d, 0xb3644a, 0xcf8259, 0x8d8a90, 0xa86047)), MED + OCEAN, PINES),
    "baule" to PlaceStyle(9, town(inks(0xfbf8f1, 0xf7f1e6, 0xefe6d6, 0xf3ead9, 0xe8dcc6), inks(0x6b7685, 0x7d8590, 0xb9714f, 0xcfc8be, 0x5e6a7a)), MED + OCEAN, PINES),
    "cannes" to PlaceStyle(14, WHITE, MED + tones(Tone.RockLit to 0xe2a47e, Tone.RockShade to 0x8d6f78), PINES),
    "pampelonne" to PlaceStyle(17, SOUTH, MED + tones(Tone.SeaShallow to 0xa6e6d8, Tone.Sea to 0x38b2c4), PINES),
    "argeles" to PlaceStyle(19, town(inks(0xf6e6cb, 0xf3d3ac, 0xfbf5ea, 0xeec29a, 0xe9b184, 0xf7efe0), inks(0xcf7a4e, 0xbd6a44, 0xd98d61)), MED, PINES),
    "dinard" to
      PlaceStyle(
        23,
        SLATE,
        MED + tones(Tone.GrassLit to 0xaec178, Tone.GrassShade to 0x4f7f63, Tone.SeaShallow to 0xb2ddc8, Tone.Sea to 0x4aa3a5, Tone.SeaDeep to 0x2a6c84, Tone.RockLit to 0xd9c7ae, Tone.RockShade to 0x767b8a),
        PINES,
      ),
    "erquy" to
      PlaceStyle(
        94,
        SLATE,
        MED + tones(Tone.GrassLit to 0xb3bf78, Tone.GrassShade to 0x557f62, Tone.SeaShallow to 0xacdccb, Tone.Sea to 0x48a4a9, Tone.SeaDeep to 0x286b87, Tone.RockLit to 0xeab592, Tone.RockShade to 0x96696f, Tone.SandLit to 0xf5e0bf, Tone.SandShade to 0xc6a488),
        PINES,
      ),
    "touquet" to PlaceStyle(27, town(inks(0xf7f1e6, 0xe9dcc6, 0xc98d72, 0xfbf8f1, 0xb9785e, 0xefe4d0), inks(0xa8573f, 0x93503f, 0x6b7685, 0xb9684a)), MED + CHANNEL, PINES),
    "salines" to
      PlaceStyle(
        31,
        WHITE,
        LAGOON + tones(Tone.GrassLit to 0xc4cf77, Tone.GrassShade to 0x4c8a5c, Tone.WoodLit to 0x6fb05c, Tone.WoodShade to 0x1c5a42),
        PALMS,
        leaf = 6,
      ),
    "boucan" to
      PlaceStyle(
        35,
        town(inks(0xfdfbf6, 0xf7f1e6, 0xf4e3c0, 0xe9f0ea, 0xf2d9b8), inks(0xb5543f, 0xd9d2c8, 0xc46a4b, 0x8f9aa3)),
        LAGOON + tones(Tone.GrassLit to 0xcdc67c, Tone.GrassShade to 0x66855c, Tone.RockLit to 0xc9a88a, Tone.RockShade to 0x6d6470, Tone.WoodLit to 0x7bb05c, Tone.WoodShade to 0x20563f),
        PALMS,
        leaf = 6,
      ),
    "val-thorens" to PlaceStyle(21, town(inks(0xa2683f, 0x8b573a, 0xb98458, 0xcdb294, 0x76492f, 0xdccbb0), inks(0x6b5a55, 0x7a675c, 0x5c5458), 0x33435c), emptyMap(), PINES),
    "les-arcs" to PlaceStyle(33, WOODEN, emptyMap(), FIRS),
    "la-plagne" to PlaceStyle(41, WOODEN, emptyMap(), FIRS),
    "courchevel" to PlaceStyle(43, town(inks(0xb98a5e, 0xa06e48, 0xd9c6a6, 0x8d6040, 0xc9a47a, 0xe6dac6), inks(0x6e625c, 0x7b6d62, 0x5f585a), 0x3a4a62), emptyMap(), FIRS),
    "les-deux-alpes" to PlaceStyle(45, town(inks(0xefe6d6, 0xd9c6a6, 0xa5714a, 0xf4ecde, 0xbd9468, 0xe0d0b6), inks(0x7a6a60, 0x8a5f4c, 0x6a6468), 0x3f4d68), emptyMap(), FIRS),
    "serre-chevalier" to
      PlaceStyle(
        47,
        town(inks(0xeadfca, 0xd9c4a2, 0xc9ad86, 0xf2eadb, 0xa98260), inks(0x7d6f66, 0x8f6a55, 0x6c6a70), 0x46546c),
        emptyMap(),
        Greens(ink(0x28504a), ink(0x4a7a55), ink(0x93b56c)),
      ),
    "font-romeu" to PlaceStyle(49, STONE, emptyMap(), FIRS),
    "saint-lary" to PlaceStyle(51, STONE, tones(Tone.GrassLit to 0xb7cc78, Tone.GrassShade to 0x47806a), Greens(ink(0x24524a), ink(0x3f7852), ink(0x88b566))),
    "metabief" to
      PlaceStyle(
        53,
        town(inks(0xf4ecde, 0xe6d8bf, 0xfbf6ec, 0xd6c3a4, 0xefe2ca), inks(0xa5604a, 0x8f5546, 0xb87258, 0x7b6a66), 0x4c5a72),
        tones(Tone.GrassLit to 0xb9cf74, Tone.GrassShade to 0x4a8562),
        FIRS,
      ),
    "super-besse" to
      PlaceStyle(
        55,
        town(inks(0xefe3cb, 0xe2cfae, 0xf6efe0, 0xc9ab84, 0xb08a66), inks(0x5f5b62, 0x6d666a, 0x7d6a60), 0x46546c),
        tones(Tone.GrassLit to 0xb5cc72, Tone.GrassShade to 0x47815f),
        FIRS,
      ),
    "hossegor" to PlaceStyle(61, town(inks(0xfbf8f1, 0xf7f1e6, 0xe9d3b4, 0xf3ead9, 0xfdfbf6), inks(0xc4714d, 0xb3644a, 0xcf8259, 0xb9714f)), MED + OCEAN, PINES),
    "biarritz" to
      PlaceStyle(
        62,
        town(inks(0xfbf8f1, 0xf4ead8, 0xe6d3b6, 0xf7f1e6, 0xd9b99a, 0xfdfbf6), inks(0xb3644a, 0xc4714d, 0x7d8590, 0xa86047, 0xcfc8be)),
        MED + OCEAN + tones(Tone.RockLit to 0xe6cda6, Tone.RockShade to 0x857b85),
        PINES,
      ),
    "pilat" to PlaceStyle(63, WOODEN, MED + OCEAN + tones(Tone.SandLit to 0xf7e0ae, Tone.SandShade to 0xc9a272, Tone.RockLit to 0xf7e0ae, Tone.RockShade to 0xc9a272), PINES),
    "etretat" to
      PlaceStyle(
        64,
        SLATE,
        CHANNEL + tones(Tone.GrassLit to 0xb3c672, Tone.GrassShade to 0x538562, Tone.RockLit to 0xfbf4e2, Tone.RockShade to 0xa3a3ad, Tone.SandLit to 0xd9d2c2, Tone.SandShade to 0xa09c9a, Tone.WoodLit to 0x7fa861, Tone.WoodShade to 0x26503f),
        PINES,
      ),
    "stguirec" to
      PlaceStyle(
        65,
        SLATE,
        MED + tones(Tone.SeaShallow to 0xa9ddcc, Tone.Sea to 0x43a3ad, Tone.SeaDeep to 0x246a8a, Tone.RockLit to 0xf0b795, Tone.RockShade to 0x9a6f78, Tone.SandLit to 0xf5dcbc, Tone.SandShade to 0xc99f86),
        PINES,
      ),
    "sables" to PlaceStyle(66, town(inks(0xfbf8f1, 0xfdfbf6, 0xf4ead8, 0xefe0c6, 0xe6d9c4), inks(0xc97a55, 0xd58e66, 0xb96a48, 0xcfc8be)), MED + OCEAN, PINES),
    "envau" to
      PlaceStyle(
        67,
        SOUTH,
        MED + tones(Tone.SeaShallow to 0x8fe3d2, Tone.Sea to 0x27b0bd, Tone.SeaDeep to 0x14779c, Tone.RockLit to 0xfbf0da, Tone.RockShade to 0x9b97a8),
        PINES,
      ),
    "palombaggia" to
      PlaceStyle(
        68,
        SOUTH,
        MED + tones(Tone.SeaShallow to 0xa3e8da, Tone.Sea to 0x2fb4c2, Tone.SeaDeep to 0x15749e, Tone.RockLit to 0xe9ab84, Tone.RockShade to 0x946f74, Tone.SandLit to 0xfbf0d8, Tone.SandShade to 0xd6bd9a),
        PINES,
      ),
    "saintmalo" to
      PlaceStyle(
        69,
        town(inks(0xd9ccb6, 0xc9bba4, 0xe6ddcc, 0xbfb09a, 0xefe6d6), inks(0x5e6a7a, 0x6b7685, 0x525d6d, 0x77808c), 0x55637f),
        MED + CHANNEL + tones(Tone.Sea to 0x57a3a5, Tone.SeaDeep to 0x2d6c84),
        PINES,
      ),
    "deauville" to PlaceStyle(70, town(inks(0xf4ead8, 0xe9dcc6, 0xd9b99a, 0xfbf8f1, 0xc9a58a), inks(0xa8573f, 0x8f5546, 0x6b7685, 0xb9684a, 0x7d6a66)), MED + CHANNEL, PINES),
    "wissant" to
      PlaceStyle(
        71,
        town(inks(0xfbf8f1, 0xf4ead8, 0xe6d3b6, 0xc98d72, 0xf7f1e6), inks(0xc4714d, 0xb3644a, 0x6b7685, 0xa86047)),
        CHANNEL + tones(Tone.GrassLit to 0xbccb7a, Tone.GrassShade to 0x5a8a66, Tone.WoodLit to 0x7fa861, Tone.WoodShade to 0x26503f),
        PINES,
      ),
    "conche" to PlaceStyle(72, town(inks(0xfdfbf6, 0xfbf8f1, 0xf7f1e6), inks(0xd58358, 0xc8714a, 0xdc9468)), MED + OCEAN, PINES),
    "luz" to
      PlaceStyle(
        73,
        town(inks(0xfdfbf6, 0xfbf8f1, 0xf4ead8, 0xf7f1e6, 0xefe0c6), inks(0xb3563f, 0xc4694a, 0xa64f3b, 0xcf7a56)),
        MED + OCEAN + tones(Tone.GrassLit to 0xaecb72, Tone.GrassShade to 0x47855f),
        PINES,
      ),
    "collioure" to
      PlaceStyle(
        74,
        town(inks(0xf3d3ac, 0xeec29a, 0xf6e6cb, 0xe9a88a, 0xf0d08e, 0xfbf5ea, 0xe2b1a0), inks(0xc8714a, 0xb8623f, 0xd58358), stone = 0xcba987),
        MED + tones(Tone.RockLit to 0xd9b48c, Tone.RockShade to 0x7d6f7c),
        PINES,
      ),
    "cassis" to
      PlaceStyle(
        75,
        SOUTH,
        MED + tones(Tone.SeaShallow to 0x9fe2d4, Tone.Sea to 0x33aebb, Tone.SeaDeep to 0x1a7299, Tone.RockLit to 0xeec098, Tone.RockShade to 0x8f7683),
        PINES,
      ),
    "nice" to
      PlaceStyle(
        76,
        town(inks(0xf3d3ac, 0xf0dfc0, 0xfbf5ea, 0xeec29a, 0xe9b184, 0xf7efe0), inks(0xc8714a, 0xd58358, 0xb8623f, 0xcfc4b8)),
        MED + tones(Tone.SeaShallow to 0x9be3da, Tone.Sea to 0x2ea9c0, Tone.SeaDeep to 0x15699c, Tone.SandLit to 0xe9e0cf, Tone.SandShade to 0xb0a89f),
        PINES,
      ),
    "chamonix" to PlaceStyle(81, WOODEN, emptyMap(), FIRS),
    "la-grave" to PlaceStyle(82, STONE, emptyMap(), FIRS),
    "la-clusaz" to PlaceStyle(83, WOODEN, tones(Tone.GrassLit to 0xb9d074, Tone.GrassShade to 0x478660), FIRS),
    "gavarnie" to PlaceStyle(84, STONE, tones(Tone.GrassLit to 0xb7cc78, Tone.GrassShade to 0x47806a, Tone.RockLit to 0xecd8b8, Tone.RockShade to 0x8b8494), FIRS),
    "gresse-en-vercors" to
      PlaceStyle(
        85,
        town(inks(0xe6d8bf, 0xd9c4a2, 0xf2eadb, 0xc9ad86), inks(0x8f6a55, 0x7d6f66, 0xa5735a), 0x46546c),
        tones(Tone.RockLit to 0xf1e2c6, Tone.RockShade to 0x8f8a9a),
        FIRS,
      ),
    "mont-dore" to PlaceStyle(86, STONE, tones(Tone.GrassLit to 0xb5cc72, Tone.GrassShade to 0x47815f), FIRS),
    "la-mongie" to
      PlaceStyle(
        87,
        town(inks(0xefe6d6, 0xd9c6a6, 0xf4ecde, 0xc9ab84), inks(0x5f6672, 0x6d7380, 0x7a6a60), 0x46546c),
        tones(Tone.GrassLit to 0xb7cc78, Tone.GrassShade to 0x47806a),
        FIRS,
      ),
    "avoriaz" to PlaceStyle(88, town(inks(0xa2683f, 0x8b573a, 0x96603f, 0x76492f, 0xb98458), inks(0x7a5a48, 0x6b5047, 0x87654f), 0x33435c), emptyMap(), FIRS),
    "tignes" to PlaceStyle(89, town(inks(0xefe6d6, 0xc9a47a, 0xa06e48, 0xe0d0b6, 0x8d6040), inks(0x6e625c, 0x7b6d62, 0x5f585a), 0x3a4a62), emptyMap(), FIRS),
    "alpe-d-huez" to PlaceStyle(90, town(inks(0xd9c6a6, 0xa5714a, 0xefe6d6, 0xbd9468, 0x8d6040), inks(0x77695f, 0x8a5f4c, 0x6a6468), 0x3f4d68), emptyMap(), FIRS),
    "le-lioran" to PlaceStyle(91, STONE, tones(Tone.GrassLit to 0xb0ca6c, Tone.GrassShade to 0x44805a), FIRS),
    "la-bresse" to
      PlaceStyle(
        92,
        town(inks(0xf4ecde, 0xe6d8bf, 0xa5714a, 0xfbf6ec, 0xc9ad86), inks(0x8f5546, 0xa5604a, 0x6e6a6a), 0x4c5a72),
        tones(Tone.GrassLit to 0xb3ca70, Tone.GrassShade to 0x44805e),
        FIRS,
      ),
    "megeve" to
      PlaceStyle(
        93,
        town(inks(0xa5714a, 0x8d6040, 0xf1e8d8, 0xe3d2b4, 0xbd9468, 0x75533a), inks(0x6b6260, 0x7a6b62, 0x5d5a60), 0x3a4a62),
        tones(Tone.GrassLit to 0xb9d074, Tone.GrassShade to 0x478660),
        FIRS,
      ),
    // The landscapes of a region, for the places nobody drew.
    "azur" to PlaceStyle(101, SOUTH, MED + tones(Tone.SeaShallow to 0xa6e6d8, Tone.Sea to 0x38b2c4, Tone.RockLit to 0xe2b48e, Tone.RockShade to 0x86707a), PINES),
    "basque" to
      PlaceStyle(
        102,
        town(inks(0xfdfbf6, 0xfbf8f1, 0xf4ead8, 0xf7f1e6), inks(0xb3563f, 0xc4694a, 0xa64f3b, 0xcf7a56)),
        MED + OCEAN + tones(Tone.GrassLit to 0xaecb72, Tone.GrassShade to 0x47855f, Tone.RockLit to 0xead7b2, Tone.RockShade to 0xa59a92),
        PINES,
      ),
    "bretagne" to
      PlaceStyle(
        103,
        SLATE,
        MED + tones(Tone.SeaShallow to 0xa9ddcc, Tone.Sea to 0x46a3a9, Tone.SeaDeep to 0x276b86, Tone.GrassLit to 0xb2c676, Tone.GrassShade to 0x517f60, Tone.RockLit to 0xcfc4b2, Tone.RockShade to 0x747a88),
        PINES,
      ),
    "charente" to PlaceStyle(104, town(inks(0xfdfbf6, 0xfbf8f1, 0xf4ead8, 0xefe0c6), inks(0xd58358, 0xc8714a, 0xdc9468)), MED + OCEAN, PINES),
    "corse" to PlaceStyle(105, SOUTH, MED + LAGOON + tones(Tone.SandLit to 0xfbf3e0, Tone.RockLit to 0xd8c2a0, Tone.RockShade to 0x7e7a86), PINES),
    "fleurie" to
      PlaceStyle(
        106,
        town(inks(0xf4ead8, 0xe9dcc6, 0xd9b99a, 0xfbf8f1, 0xc9a58a), inks(0xa8573f, 0x8f5546, 0x6b7685, 0xb9684a)),
        MED + CHANNEL + tones(Tone.RockLit to 0xd2c7b0, Tone.RockShade to 0x7f7d84),
        PINES,
      ),
    "granit" to
      PlaceStyle(
        107,
        SLATE,
        MED + tones(Tone.SeaShallow to 0xa9ddcc, Tone.Sea to 0x43a3ad, Tone.SeaDeep to 0x246a8a, Tone.RockLit to 0xf0b795, Tone.RockShade to 0x9a6f78, Tone.SandLit to 0xf5dcbc, Tone.SandShade to 0xc99f86),
        PINES,
      ),
    "landes" to PlaceStyle(108, WOODEN, MED + OCEAN + tones(Tone.SandLit to 0xf8e2b2, Tone.SandShade to 0xcba676), PINES),
    "languedoc" to PlaceStyle(109, town(inks(0xf6e6cb, 0xfbf5ea, 0xf3d3ac, 0xf7efe0), inks(0xcf7a4e, 0xd98d61, 0xcfc4b8)), MED + tones(Tone.Sea to 0x3fa6ba), PINES),
    "opale" to
      PlaceStyle(
        110,
        town(inks(0xfbf8f1, 0xf4ead8, 0xc98d72, 0xf7f1e6), inks(0xc4714d, 0xb3644a, 0x6b7685)),
        CHANNEL + tones(Tone.GrassLit to 0xbccb7a, Tone.GrassShade to 0x5a8a66, Tone.WoodLit to 0x7fa861, Tone.WoodShade to 0x26503f),
        PINES,
      ),
    "reunion" to
      PlaceStyle(
        111,
        town(inks(0xfdfbf6, 0xf7f1e6, 0xf4e3c0, 0xe9f0ea, 0xf2d9b8), inks(0xb5543f, 0xd9d2c8, 0xc46a4b, 0x8f9aa3)),
        LAGOON + tones(Tone.GrassLit to 0xcdc67c, Tone.GrassShade to 0x66855c, Tone.RockLit to 0xa99684, Tone.RockShade to 0x5f5a66, Tone.WoodLit to 0x7bb05c, Tone.WoodShade to 0x20563f),
        PALMS,
        leaf = 6,
      ),
    "tropical" to
      PlaceStyle(
        112,
        WHITE,
        LAGOON + tones(Tone.GrassLit to 0xc4cf77, Tone.GrassShade to 0x4c8a5c, Tone.WoodLit to 0x6fb05c, Tone.WoodShade to 0x1c5a42, Tone.RockLit to 0xa99684, Tone.RockShade to 0x5f5a66),
        PALMS,
        leaf = 6,
      ),
    "sand" to PlaceStyle(113, SLATE, MED + OCEAN + tones(Tone.SandLit to 0xf6e4bd, Tone.SandShade to 0xc9a981), PINES),
    "cliff" to
      PlaceStyle(
        114,
        SLATE,
        CHANNEL +
          tones(
            Tone.GrassLit to 0xb3c672,
            Tone.GrassShade to 0x538562,
            Tone.RockLit to 0xfbf4e2,
            Tone.RockShade to 0xa3a3ad,
            Tone.SandLit to 0xd9d2c2,
            Tone.SandShade to 0xa09c9a,
            Tone.WoodLit to 0x7fa861,
            Tone.WoodShade to 0x26503f,
          ),
        PINES,
      ),
    "cove" to
      PlaceStyle(
        115,
        SOUTH,
        MED + tones(Tone.SeaShallow to 0x8fe3d2, Tone.Sea to 0x27b0bd, Tone.SeaDeep to 0x14779c, Tone.RockLit to 0xf6e6c8, Tone.RockShade to 0x95909f),
        PINES,
      ),
    "town" to PlaceStyle(116, WHITE, MED + OCEAN, PINES),
    "auvergne" to PlaceStyle(121, STONE, tones(Tone.GrassLit to 0xb5cc72, Tone.GrassShade to 0x47815f), FIRS),
    "jura" to
      PlaceStyle(
        122,
        town(inks(0xf4ecde, 0xe6d8bf, 0xfbf6ec, 0xd6c3a4), inks(0xa5604a, 0x8f5546, 0xb87258, 0x7b6a66), 0x4c5a72),
        tones(Tone.GrassLit to 0xb9cf74, Tone.GrassShade to 0x4a8562),
        FIRS,
      ),
    "pyrenees" to PlaceStyle(123, STONE, tones(Tone.GrassLit to 0xb7cc78, Tone.GrassShade to 0x47806a), Greens(ink(0x24524a), ink(0x3f7852), ink(0x88b566))),
    "south" to
      PlaceStyle(
        124,
        town(inks(0xeadfca, 0xd9c4a2, 0xc9ad86, 0xa98260), inks(0x7d6f66, 0x8f6a55, 0x6c6a70), 0x46546c),
        emptyMap(),
        Greens(ink(0x28504a), ink(0x4a7a55), ink(0x93b56c)),
      ),
    "high" to PlaceStyle(127, WOODEN, emptyMap(), FIRS),
    "forest" to PlaceStyle(128, WOODEN, tones(Tone.GrassLit to 0xb7cf74, Tone.GrassShade to 0x468560), FIRS),
    "gentle" to
      PlaceStyle(
        129,
        town(inks(0xf2eadb, 0xe6d8bf, 0xc9ad86, 0xfbf6ec, 0xd9c4a2), inks(0x8f6a55, 0x7d6f66, 0xa5735a), 0x46546c),
        tones(Tone.GrassLit to 0xb9cf74, Tone.GrassShade to 0x4a8562),
        FIRS,
      ),
    "needles" to
      PlaceStyle(
        126,
        town(inks(0xe9d6b6, 0xdcc19a, 0xf0e2c8, 0xc9ab86, 0xe3cba6), inks(0xb8694a, 0xa85c42, 0x8d6a5c), 0x5b5f7c),
        MED + tones(Tone.RockLit to 0xf0c8a4, Tone.RockShade to 0x7c6f86),
        PINES,
      ),
    "vosges" to
      PlaceStyle(
        125,
        town(inks(0xf4ecde, 0xfbf6ec, 0xefe2ca, 0xe2c9a8), inks(0xa5604a, 0xb87258, 0x8f5546), 0x4c5a72),
        tones(Tone.GrassLit to 0xb3ca70, Tone.GrassShade to 0x44805e),
        FIRS,
      ),
  )
