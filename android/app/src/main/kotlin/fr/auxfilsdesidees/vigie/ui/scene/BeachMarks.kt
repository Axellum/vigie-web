package fr.auxfilsdesidees.vigie.ui.scene

import android.graphics.PorterDuff
import android.graphics.Shader

/*
 * How each beach is drawn (the site's `beachStyles.ts`), and what the relief cannot know and makes one know it (`landmarks.ts`): a few
 * landmarks drawn by hand, each at its real place and near its real size. What stands on the sand is in `BeachSand.kt`.
 */

internal class BeachStyle(
  /** Truer than the mean colours of its file. */
  val sand: Int? = null,
  val rock: Int? = null,
  val water: Int? = null,
  val town: Town? = null,
  /** The gravel or the stones of its foreground. */
  val ground: Int? = null,
  val landmarks: List<Landmark> = emptyList(),
  /** Lighthouses not to draw: a landmark draws them itself, or stands in front of their light. */
  val ownLights: List<Int> = emptyList(),
  /** No house is drawn close by: the landmarks have them. */
  val bareNearby: Boolean = false,
  /** Dune grass in the foreground. */
  val grass: Boolean = false,
  val walker: Walker? = null,
  val onSand: OnSand? = null,
  val moving: Moving? = null,
  /** Built or fallen on the shore, under the sand of the foreground: a sea front, rocks in the water. */
  val ashore: ((Pen, SandSpot, LandHour) -> Unit)? = null,
  /** What the wind moves right before the eye, by its gusts and the motion of the scene ([Frame.gust], [Frame.wave]). */
  val near: ((Pen, SandSpot, Double, (Int, Double) -> Double) -> Unit)? = null,
  /** How far a cover, narrower, looks aside to keep the landmarks of the beach (degrees, to the right). */
  val coverTurn: Double = 0.0,
)

/**
 * A town whose houses are told apart, each with its roof: the colours of its walls and of its roofs (`0xrrggbb`), how high these stand
 * from the eaves to the ridge (m).
 */
internal class Town(val walls: List<Int>, val roofs: List<Int>, val roofM: Double, val chimneys: Boolean = false)

/** Somebody on the sand, [at] a share of the width or where the sand is the deepest, a surfboard under the arm. */
internal class Walker(val at: Double? = null, val board: Boolean = false)

/** A closed shape of steps: a point (two numbers), or one reached by a handle (four) or by two (six). */
internal fun Pen.outline(vararg steps: DoubleArray) {
  beginPath()
  for (s in steps)
    when (s.size) {
      2 -> lineTo(s[0], s[1])
      4 -> quadraticCurveTo(s[0], s[1], s[2], s[3])
      else -> bezierCurveTo(s[0], s[1], s[2], s[3], s[4], s[5])
    }
  closePath()
  fill()
}

/** A rock: its colour, and that of its side to the light. */
internal class Rock(val colour: Int, val bright: Int)

internal fun Pen.boulder(x: Double, y: Double, a: Double, b: Double, rock: Rock, turn: Double = 0.0) {
  save()
  translate(x, y)
  rotate(turn)
  fillStyle(halo(-a * 0.25, -b * 0.55, a * 1.25, Stop(0.0, rock.bright), Stop(0.55, rock.colour), Stop(1.0, mix(rock.colour, ink(0x3a3038), 0.3))))
  ellipse(0.0, 0.0, a, b)
  restore()
}

private fun Pen.sailboat(x: Double, y: Double, h: Double, sail: Int, hull: Int) {
  fillStyle(sail)
  outline(to(x, y - h), to(x + h * 0.1, y - h * 0.5, x + h * 0.3, y - h * 0.1), to(x + h * 0.01, y - h * 0.1))
  fillStyle(mix(sail, ink(0x808890), 0.12))
  outline(to(x - h * 0.02, y - h * 0.92), to(x - h * 0.12, y - h * 0.4, x - h * 0.25, y - h * 0.1), to(x - h * 0.02, y - h * 0.1))
  fillStyle(hull)
  outline(to(x - h * 0.27, y - h * 0.07), to(x + h * 0.32, y - h * 0.07), to(x + h * 0.27, y + 0.5), to(x - h * 0.2, y + 0.5))
}

/** Étretat: the arch of the Porte d'Aval and the Aiguille, moved 3° aside so that it reads. */
private val AVAL =
  Landmark(Place.Metres(east = -640.0, north = -180.0)) { g, spot ->
    val tint = spot.tint
    val y = spot.y
    val rock = tint(0xf6efe0, 0.85)
    val shade = tint(0xb9ae9b, 0.8)
    val foot = y(-1.0) + 1.2
    val x = spot.x + 2
    // The relief has a plain cape there: it is taken away under the arch.
    g.save()
    g.composite = PorterDuff.Mode.DST_OUT
    g.fillStyle(ink(0))
    g.fillRect(x - 14, y(90.0), 60.0, foot - y(90.0) + 3)
    g.restore()
    fun lit(from: Double, to: Double): Shader = across(from, to, listOf(Stop(0.0, rock), Stop(0.55, rock), Stop(1.0, shade)))
    g.fillStyle(lit(x - 34, x + 24))
    g.outline(
      to(x - 34, y(67.0)),
      to(x - 14, y(66.0)),
      to(x - 4, y(64.0), x + 3, y(56.0)),
      to(x + 14, y(48.0), x + 18, y(33.0)),
      to(x + 21, y(18.0), x + 23, foot),
      to(x + 13, foot),
      to(x + 13, y(20.0), x + 7, y(31.0)),
      to(x + 1, y(39.0), x - 5, y(29.0)),
      to(x - 9, y(20.0), x - 10, foot),
      to(x - 34, foot),
    )
    g.strokeStyle(tint(0x7f9a55, 0.5))
    g.lineWidth = 1.6
    g.beginPath()
    g.moveTo(x - 34, y(67.0))
    g.lineTo(x - 14, y(66.0))
    g.quadraticCurveTo(x - 5, y(64.0), x + 2, y(57.0))
    g.stroke()
    val n = x + 42
    g.fillStyle(lit(n - 8, n + 9))
    g.outline(
      to(n - 8, foot),
      to(n - 7, y(20.0)),
      to(n - 4.5, y(34.0), n - 3.4, y(44.0)),
      to(n - 1.5, y(54.0), n + 0.6, y(54.0)),
      to(n + 2.6, y(48.0), n + 3.4, y(40.0)),
      to(n + 6, y(24.0), n + 7.4, y(12.0)),
      to(n + 9, foot),
    )
    g.strokeStyle(alpha(tint(0x8d8474, 0.7), 0.4))
    g.lineWidth = 0.6
    g.beginPath()
    for (z in doubleArrayOf(14.0, 27.0, 40.0)) {
      g.moveTo(n - 6, y(z))
      g.lineTo(n + 5.5 - z * 0.06, y(z) + 0.4)
      g.moveTo(x - 34, y(z + 3))
      g.lineTo(x - 11, y(z + 2))
    }
    g.stroke()
  }

/** Hossegor: the pier of Capbreton and its small lighthouse, twice as high as they are, so that they read. */
private val PIER =
  Landmark(Place.Light(1)) { g, spot ->
    val x = spot.x
    val dark = mix(spot.tone, spot.tones.near, 0.45)
    val foot = spot.y(0.0) + 1
    val deck = spot.y(11.0)
    val length = 200 * spot.perM
    g.fillStyle(dark)
    g.fillRect(x - length, deck, length + 7, 1.5)
    g.strokeStyle(dark)
    g.lineWidth = 0.9
    g.beginPath()
    var i = 0
    while (i * 6.2 < length) {
      val at = x - i * 6.2
      g.moveTo(at, deck)
      g.lineTo(at, foot)
      if (i % 2 == 0 && (i + 1) * 6.2 < length) {
        g.moveTo(at, deck + 1)
        g.lineTo(at - 6.2, foot)
      }
      i++
    }
    var a = 0.0
    while (a < length) {
      g.moveTo(x - a, deck)
      g.lineTo(x - a, deck - 2.6)
      a += 3.1
    }
    g.moveTo(x - length, deck - 2.6)
    g.lineTo(x + 7, deck - 2.6)
    g.stroke()
    g.fillStyle(spot.tint(0xfbf6ea, 0.85))
    g.polygon(x - 3.4, deck + 0.5, x - 2.5, deck - 15, x + 2.5, deck - 15, x + 3.4, deck + 0.5)
    g.fillStyle(dark)
    g.fillRect(x - 3.4, deck - 16.2, 6.8, 1.5)
    g.fillRect(x - 1.7, deck - 20, 3.4, 4.0)
    if (spot.lit > 0.3) g.glow(x, deck - 18, 13.0, spot.tones.window, 0.8 * spot.lit)
  }

/** Biarritz: the Hôtel du Palais, its brick, its white corners and its slates. */
private val PALACE =
  Landmark(Place.Metres(east = 240.0, north = 215.0), before = 171.0) { g, spot ->
    val brick = spot.tint(0xc96f58, 0.72)
    val stone = spot.tint(0xf8f0e2, 0.8)
    val slate = spot.tint(0x59687a, 0.65)
    val foot = spot.y(6.0)
    val high = 23 * spot.perMUp
    val length = 122 * spot.perM
    val left = spot.x - length * 0.42
    fun wing(from: Double, share: Double, tall: Double, roof: Double) {
      val x0 = left + from * length
      val wide = share * length
      val y = foot - tall
      g.fillStyle(brick)
      g.fillRect(x0, y, wide, tall + 10)
      g.fillStyle(stone)
      g.fillRect(x0, y, 1.8, tall + 6)
      g.fillRect(x0 + wide - 1.8, y, 1.8, tall + 6)
      g.fillRect(x0 - 0.6, y - 1, wide + 1.2, 1.8)
      g.fillRect(x0, y + tall * 0.5, wide, 0.9)
      g.fillStyle(slate)
      g.outline(
        to(x0 - 0.8, y - 0.8),
        to(x0 + 1.4, y - roof * 0.7, x0 + 3.4, y - roof),
        to(x0 + wide - 3.4, y - roof),
        to(x0 + wide - 1.4, y - roof * 0.7, x0 + wide + 0.8, y - 0.8),
      )
      for (storey in 0 until 3) {
        var at = x0 + 4.4
        while (at < x0 + wide - 5) {
          val top = y + 2.8 + storey * tall * 0.32
          g.fillStyle(stone)
          g.fillRect(at - 0.7, top, 3.6, tall * 0.2 + 1.2)
          g.fillStyle(if (spot.lit > 0.2 && chance(at, storey.toDouble()) < 0.55) spot.tones.window else mix(slate, spot.tones.near, 0.3))
          g.fillRect(at, top + 0.7, 2.2, tall * 0.2)
          at += 5.6
        }
      }
      var at = x0 + 5
      while (at < x0 + wide - 6) {
        g.fillStyle(stone)
        g.fillRect(at, y - roof * 0.58, 3.2, roof * 0.4)
        g.fillStyle(mix(slate, spot.tones.near, 0.35))
        g.fillRect(at + 0.8, y - roof * 0.48, 1.6, roof * 0.3)
        at += 9
      }
      g.fillStyle(brick)
      g.fillRect(x0 + wide * 0.22, y - roof - 4, 2.6, 5.0)
      g.fillRect(x0 + wide * 0.74, y - roof - 4, 2.6, 5.0)
    }
    wing(0.1, 0.8, high, 6.75 * spot.perMUp)
    wing(0.0, 0.2, high * 1.08, 9 * spot.perMUp)
    wing(0.42, 0.18, high * 1.12, 9 * spot.perMUp)
    wing(0.82, 0.24, high * 1.08, 9 * spot.perMUp)
    g.fillStyle(stone)
    g.fillRect(left - 7, foot + 3, length * 1.1 + 12, 2.2)
    g.fillStyle(spot.tint(0xd8cbb2, 0.6))
    g.fillRect(left - 7, foot + 5, length * 1.1 + 12, 9.0)
  }

/** Saint-Guirec: the castle of Costaérès, on its islet of pink granite. */
private val COSTAERES =
  Landmark(Place.Metres(east = -478.0, north = 322.0)) { g, spot ->
    val x = spot.x
    val rock = Rock(spot.tint(0xdca08a, 0.75), spot.tint(0xf0c0a8, 0.8))
    val wall = spot.tint(0xd6a28c, 0.8)
    val slate = spot.tint(0x54606c, 0.7)
    val foot = spot.y(9.0)
    val size = 1.25
    for (i in 0 until 7) g.boulder(x - 27 + i * 9, spot.y(3.0) + 1.5 * chance(i, 3), 8 + 3 * chance(i, 1), 5 + 4 * chance(i, 2), rock)
    // Each part of it: from where, how wide, how tall, and its roof.
    for ((from, wide, tall, roof) in listOf(to(-15.0, 8.0, 13.0, 9.0), to(-8.0, 15.0, 15.0, 10.0), to(5.0, 6.0, 24.0, 12.0), to(10.0, 9.0, 12.0, 8.0), to(-3.0, 4.0, 20.0, 8.0))) {
      g.fillStyle(wall)
      g.fillRect(x + from * size, foot - tall * size, wide * size, tall * size + 4)
      g.fillStyle(slate)
      g.polygon(
        x + (from - 0.8) * size, foot - tall * size + 0.5,
        x + (from + wide / 2) * size, foot - (tall + roof) * size,
        x + (from + wide + 0.8) * size, foot - tall * size + 0.5,
      )
    }
    g.fillStyle(if (spot.lit > 0.2) spot.tones.window else mix(slate, spot.tones.near, 0.4))
    for ((a, h) in listOf(to(-12.0, 8.0), to(-6.0, 10.0), to(-6.0, 5.0), to(1.0, 10.0), to(1.0, 5.0), to(7.4, 18.0), to(7.4, 11.0), to(13.0, 7.0)))
      g.fillRect(x + a * size, foot - h * size, 1.7, 2.8)
  }

/** Saint-Guirec: the oratory on its rock, in the middle of the cove. */
private val ORATORY =
  Landmark(Place.Toward(azimuth = 284.0, metres = 52.0)) { g, spot ->
    val x = spot.x
    val bright = spot.tint(0xf3c6ae, 0.8)
    val rock = Rock(spot.tint(0xdd9f88, 0.78), bright)
    val stone = spot.tint(0xcf9c88, 0.8)
    val foot = spot.y(0.0)
    val base = foot - 27
    g.boulder(x + 24, foot - 5, 19.0, 11.0, rock)
    g.boulder(x - 25, foot - 6, 20.0, 13.0, rock)
    g.boulder(x, foot - 10, 27.0, 19.0, rock)
    g.fillStyle(stone)
    g.fillRect(x - 12, base - 3, 24.0, 6.0)
    g.fillStyle(spot.tint(0x8b6a62, 0.8))
    g.fillRect(x - 8.5, base - 24, 17.0, 22.0)
    g.fillStyle(stone)
    g.fillRect(x - 11, base - 25, 4.0, 23.0)
    g.fillRect(x + 7, base - 25, 4.0, 23.0)
    g.fillStyle(bright)
    g.polygon(x - 15, base - 23, x, base - 39, x + 15, base - 23)
    g.fillStyle(stone)
    g.polygon(x - 8, base - 25, x, base - 33, x + 8, base - 25)
    g.fillStyle(bright)
    g.fillRect(x - 2, base - 17, 4.0, 14.0)
    g.disc(x, base - 18.5, 2.2, bright)
    g.strokeStyle(bright)
    g.lineWidth = 1.6
    g.beginPath()
    g.moveTo(x, base - 38)
    g.lineTo(x, base - 46)
    g.moveTo(x - 3, base - 43)
    g.lineTo(x + 3, base - 43)
    g.stroke()
    g.fillStyle(alpha(spot.tint(0xffffff, 0.9), 0.55))
    g.ellipse(x, foot + 1.5, 47.0, 2.4)
  }

/** No sail out at night, in a storm, in the fog nor in a gale. */
internal fun ashore(h: LandHour) = h.light.night > 0.6 || h.weather.storm || h.weather.fog || h.weather.windKmh > 40

private fun sail(azimuth: Double, metres: Double, height: Double) =
  Landmark(Place.Toward(azimuth, metres), away = ::ashore) { g, spot -> g.sailboat(spot.x, spot.y(0.0) + 1, height, spot.tint(0xffffff, 0.9), spot.tint(0xc98a4a, 0.7)) }

/** Les Sables-d'Olonne: a few sails in the bay, one of them tall. */
private val SAILS =
  listOf(
    Landmark(Place.Toward(150.0, 900.0), away = ::ashore) { g, spot -> g.sailboat(spot.x, spot.y(0.0) + 2, 46.0, spot.tint(0x2d3a48, 0.75), spot.tint(0xd8443a, 0.8)) },
    sail(139.0, 420.0, 17.0),
    sail(143.5, 380.0, 19.0),
    sail(147.0, 350.0, 20.0),
    sail(156.0, 330.0, 22.0),
  )

/** Palombaggia: the red rocks off the sand. */
private val RED_ROCKS =
  Landmark(Place.Toward(118.0, 190.0)) { g, spot ->
    val rock = Rock(spot.tint(0xcf7753, 0.8), spot.tint(0xf0a67f, 0.85))
    listOf(to(-26.0, 9.0, 7.0), to(-10.0, 14.0, 11.0), to(9.0, 17.0, 13.0), to(27.0, 12.0, 8.0), to(42.0, 8.0, 5.0)).forEachIndexed { i, (a, wide, high) ->
      g.boulder(spot.x + a, spot.y(0.0) - high * 0.45, wide, high, rock, 0.1 * (i - 2))
    }
  }

/** Every beach drawn, by its file. */
internal val BEACH_STYLES: Map<String, BeachStyle> =
  mapOf(
    "hossegor" to BeachStyle(landmarks = listOf(PIER), ownLights = listOf(1), grass = true, walker = Walker(board = true), coverTurn = -9.0),
    "biarritz" to BeachStyle(landmarks = listOf(PALACE), walker = Walker(0.44), onSand = TENTS),
    "pilat" to BeachStyle(sand = ink(0xecd9ae), grass = true, walker = Walker(0.36), onSand = CREST, moving = PARAGLIDERS),
    "etretat" to
      BeachStyle(sand = ink(0xc3beb4), rock = ink(0xf6efe0), ground = ink(0xb7b3ab), landmarks = listOf(AVAL), walker = Walker(0.46), onSand = CAIQUE),
    "stguirec" to
      BeachStyle(
        sand = ink(0xe6cdb4),
        rock = ink(0xe2a48c),
        landmarks = listOf(COSTAERES, ORATORY),
        bareNearby = true,
        walker = Walker(0.6),
        onSand = GRANITE,
      ),
    "sables" to BeachStyle(landmarks = SAILS, walker = Walker(0.52), onSand = PARASOLS),
    "envau" to BeachStyle(sand = ink(0xf1e7d4), rock = ink(0xf7efe0), water = ink(0x22b3b4), ground = ink(0xe9e0cf), walker = Walker(0.5), moving = KAYAKS),
    "palombaggia" to
      BeachStyle(
        sand = ink(0xf6e6c4),
        rock = ink(0xd9805c),
        water = ink(0x2fbcc0),
        landmarks = listOf(RED_ROCKS),
        walker = Walker(0.4),
        onSand = UMBRELLA_PINE,
      ),
    "saintmalo" to
      BeachStyle(
        sand = ink(0xe3d3b4),
        rock = ink(0xd8cbb6),
        town = Town(walls = listOf(0xddd2c1, 0xcdbfa9, 0xe6dccb), roofs = listOf(0x4c5663, 0x5b6270), roofM = 5.0, chimneys = true),
        landmarks = listOf(RAMPARTS, FORT_NATIONAL),
        // The one behind the fort.
        ownLights = listOf(1),
        walker = Walker(0.53),
        onSand = BREAKWATER,
      ),
    "deauville" to
      BeachStyle(
        sand = ink(0xecdcb6),
        town = Town(walls = listOf(0xf3e7d0, 0xe9d6b8, 0xf7f0e2), roofs = listOf(0x9a5a48, 0x6f5a52), roofM = 6.0),
        landmarks = listOf(VILLAS) + OFFSHORE_SAILS,
        // Those across the estuary would shine through the villas and the hill.
        ownLights = listOf(2, 3, 5, 6, 10),
        walker = Walker(0.46),
        onSand = DEAUVILLE_BEACH,
      ),
    "wissant" to
      BeachStyle(sand = ink(0xe6d5ae), rock = ink(0xf7f2e4), landmarks = listOf(BLANC_NEZ), grass = true, walker = Walker(0.34, board = true), onSand = FLOBARTS),
    "conche" to
      BeachStyle(
        sand = ink(0xeedfbb),
        town = Town(walls = listOf(0xfbf7ee), roofs = listOf(0xb4634a), roofM = 3.0),
        landmarks = listOf(BALEINES, FISH_LOCK),
        ownLights = listOf(2),
        grass = true,
        walker = Walker(0.52),
        onSand = PALINGS,
      ),
    "luz" to
      BeachStyle(
        sand = ink(0xefdcb4),
        rock = ink(0xb9b7a4),
        town = Town(walls = listOf(0xfbf7ee, 0xf4efe2), roofs = listOf(0xb4523c, 0xa4483a), roofM = 4.0, chimneys = true),
        landmarks = listOf(RHUNE, BASQUE_FRONT) + TUNA_BOATS,
        walker = Walker(0.46),
        onSand = TAMARISKS,
      ),
    "collioure" to
      BeachStyle(
        sand = ink(0xecd7b0),
        rock = ink(0xc6a27e),
        water = ink(0x2a9bb8),
        town = Town(walls = listOf(0xeaa88c, 0xf2d08a, 0xf6e8d0, 0xdd8f7c, 0xe8c2a0), roofs = listOf(0xb9634a, 0xa8553f), roofM = 3.0),
        landmarks = listOf(COLLIOURE_HOUSES, ROYAL_CASTLE, COLLIOURE_TOWER),
        walker = Walker(0.4),
        onSand = CATALAN_BOATS,
      ),
    "cassis" to
      BeachStyle(
        sand = ink(0xe9d9bb),
        rock = ink(0xd99c66),
        water = ink(0x259fb4),
        town = Town(walls = listOf(0xf0c9a0, 0xf7e3bd, 0xe8a98c, 0xf9f0dd), roofs = listOf(0xb9634a), roofM = 3.0),
        landmarks = listOf(CANAILLE, CASSIS_CASTLE, CASSIS_HARBOUR) + POINTUS,
        // All far off: they stand behind the cape and the hill of the castle.
        ownLights = (0..7).toList(),
        walker = Walker(0.46),
        onSand = AGAVE,
      ),
    "nice" to
      BeachStyle(
        sand = ink(0xc9c3b8),
        water = ink(0x1f97c4),
        town = Town(walls = listOf(0xfbf1df, 0xf3d9b4, 0xeec3a8, 0xf7ecd6), roofs = listOf(0xc4714f, 0xb05f45), roofM = 4.0),
        ground = ink(0xa9a49b),
        landmarks = listOf(NEGRESCO),
        walker = Walker(0.45),
        onSand = BLUE_CHAIRS,
      ),
  )
