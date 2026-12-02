package fr.auxfilsdesidees.vigie.data

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Response

/**
 * Vigie's own base map at low zooms, as the site reads it (`src/lib/basemapTiles.ts` of vigie-web, `docs/basemap.md`):
 * OpenFreeMap's tiles reduced to what the dark style draws, a few times lighter, served by the site under
 * `/data/basemap/<date>/dark/`. The site's style names its tiles `vigie-base://tile/{z}/{x}/{y}?local=<path>&then=<OpenFreeMap>`,
 * a protocol only the site's MapLibre GL JS knows: MapLibre Native asks nothing for such an address, and the map had land
 * and sea colours but no coast, no road, no name (29/11/2026, until this).
 *
 * The app writes that address as an `https` one the phone can ask ([tilesForApp]): the site's tile, with OpenFreeMap's
 * address after it (`?then=`). [Interceptor] then asks the site for the tiles its copy holds ([held]) and OpenFreeMap for
 * the others, or when the site answers anything but 200: the map draws as before at every zoom.
 */
object BaseTiles {
  private const val PROTOCOL = "vigie-base://"
  private const val THEN = "then"

  /** The zooms and the boxes of the site's copy (`src/lib/basemap-coverage.json`, checked by a test against that file). */
  const val WORLD_MAX_ZOOM = 5
  const val MAX_ZOOM = 8

  /** West, south, east, north. */
  val BOXES =
    listOf(
      doubleArrayOf(-5.6, 41.2, 9.9, 51.3),
      doubleArrayOf(-63.2, 15.8, -60.9, 18.2),
      doubleArrayOf(-61.3, 14.3, -60.7, 14.95),
      doubleArrayOf(-54.7, 2.1, -51.5, 5.9),
      doubleArrayOf(55.1, -21.45, 55.9, -20.8),
      doubleArrayOf(44.9, -13.1, 45.35, -12.6),
    )

  /** Whether the site's copy holds a tile: the whole world up to zoom 5, France and its overseas departments up to zoom 8. */
  fun held(z: Int, x: Int, y: Int): Boolean {
    if (z < 0 || z > MAX_ZOOM) return false
    if (z <= WORLD_MAX_ZOOM) return true
    return BOXES.any { inBox(it, z, x, y) }
  }

  private fun inBox(box: DoubleArray, z: Int, x: Int, y: Int): Boolean {
    val n = 1 shl z
    fun clamp(v: Double) = floor(v * n).toInt().coerceIn(0, n - 1)
    val mx = { lon: Double -> (lon + 180) / 360 }
    val my = { lat: Double ->
      val r = lat * PI / 180
      (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2
    }
    return x >= clamp(mx(box[0])) && x <= clamp(mx(box[2])) && y >= clamp(my(box[3])) && y <= clamp(my(box[1]))
  }

  /**
   * The tile address [tiles] of a style, as the phone can ask it: a `vigie-base://` one becomes the site's tile at [siteUrl]
   * followed by OpenFreeMap's (`?then=`), or OpenFreeMap's alone without a site or a local copy; any other is kept.
   */
  fun tilesForApp(tiles: String, siteUrl: String?): String {
    if (!tiles.startsWith(PROTOCOL)) return tiles
    val query = tiles.substringAfter('?', "")
    // `then` is last and holds no `&` of its own (`protocolTiles` of the site); `local` is a path of the site.
    val then = query.substringAfter("$THEN=", "").takeIf { it.startsWith("https://") } ?: return tiles
    val local = query.split('&').firstOrNull { it.startsWith("local=") }?.substringAfter('=')?.takeIf { it.startsWith("/") }
    if (siteUrl == null || local == null) return then
    return "${siteUrl.trimEnd('/')}$local/{z}/{x}/{y}.pbf?$THEN=$then"
  }

  /** A tile of the site's copy: `/data/basemap/<date>/<theme>/z/x/y.pbf`. */
  private val LOCAL = Regex("""/data/basemap/[^/]+/[^/]+/(\d+)/(\d+)/(\d+)\.pbf""")

  /**
   * Asks the site for a tile of [tilesForApp] when its copy holds it, OpenFreeMap otherwise or when the site does not give
   * it; any other request goes on as it is.
   */
  class Interceptor : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): Response {
      val request = chain.request()
      val url = request.url
      val then = url.queryParameter(THEN)?.toHttpUrlOrNull()
      val match = LOCAL.matchEntire(url.encodedPath)
      if (then == null || match == null || then.scheme != "https" || request.method != "GET") return chain.proceed(request)
      val (z, x, y) = match.destructured
      if (held(z.toInt(), x.toInt(), y.toInt())) {
        val local = chain.proceed(request.newBuilder().url(url.newBuilder().query(null).build()).build())
        if (local.code == 200) return local
        local.close()
      }
      return chain.proceed(request.newBuilder().url(then).build())
    }
  }
}
