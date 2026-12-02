package fr.auxfilsdesidees.vigie.data

import android.content.Context
import java.net.URI
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * The base maps the app carries (`assets/map/`, copied by `tools/basemap_assets.py`), so that the sea map shows at once,
 * and without network, from the first launch: the site's dark style and the IGN's plan as they were served, and what
 * those styles ask first, kept at the address they name it by (their sprites, the TileJSON of the IGN's plan, the glyphs
 * of their fonts for French text). MapLibre still asks for them by their address; [Interceptor] answers from the app.
 * Everything else (the tiles, the glyphs of other scripts) comes from the network as before.
 *
 * [files] are the paths `host/path` listed in `files.txt`, [read] the bytes of an asset.
 */
class BundledMap(private val files: Set<String>, private val read: (String) -> ByteArray?) {
  /** The style kept in the app under [name] (`dark`, `plan-ign`), as it was served; null when the app has none. */
  fun style(name: String): String? = read("$ROOT/styles/$name.json")?.toString(Charsets.UTF_8)

  /** The bytes the app keeps for [url], or null when it is asked from the network. */
  fun bytes(url: String): ByteArray? = pathOf(url)?.let { read("$ROOT/files/$it") }

  /**
   * `https://host/a%20b/c.pbf` -> `host/a b/c.pbf` when the app keeps it; an address with a query is never kept. The
   * sprites and glyphs of the site's own base map (`/data/basemap/<date>/sprites/…`, `…/fonts/…`) are OpenFreeMap's as
   * they are (`docs/basemap.md`): the app answers them with its copy of OpenFreeMap's.
   */
  fun pathOf(url: String): String? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.rawQuery != null || uri.host == null) return null
    val path = uri.host + uri.path
    if (path in files) return path
    val site = SITE_BASEMAP.find(uri.path) ?: return null
    return "$OPENFREEMAP/${site.groupValues[1]}".takeIf { it in files }
  }

  /** Answers MapLibre's requests for what the app keeps, the others go to the network. */
  class Interceptor(private val bundle: BundledMap) : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): Response {
      val request = chain.request()
      val bytes = if (request.method == "GET") bundle.bytes(request.url.toString()) else null
      bytes ?: return chain.proceed(request)
      val type = typeOf(request.url.encodedPath)
      return Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .header("Cache-Control", "max-age=86400")
        .header("Content-Type", type)
        .body(bytes.toResponseBody(type.toMediaType()))
        .build()
    }
  }

  companion object {
    const val ROOT = "map"
    private const val OPENFREEMAP = "tiles.openfreemap.org"
    private val SITE_BASEMAP = Regex("""^/data/basemap/[^/]+/((?:sprites|fonts)/.+)$""")

    /** The base maps of the app's own assets. */
    fun of(context: Context): BundledMap {
      val assets = context.applicationContext.assets
      val files =
        runCatching { assets.open("$ROOT/files.txt").bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() }.getOrDefault(emptySet())
      return BundledMap(files) { path -> runCatching { assets.open(path).use { it.readBytes() } }.getOrNull() }
    }

    internal fun typeOf(path: String): String =
      when {
        path.endsWith(".json") -> "application/json"
        path.endsWith(".png") -> "image/png"
        path.endsWith(".pbf") -> "application/x-protobuf"
        else -> "application/octet-stream"
      }

    @Volatile private var installed = false

    /**
     * MapLibre, ready for the first map: made once (on the screen's thread, as it asks), given the app's HTTP client that
     * answers from [of] what the app carries ([Http.forMapLibre]), and a larger cache of the tiles seen ([AMBIENT_BYTES]).
     * Called when the app is idle after its start, and again (doing nothing) when a map is made.
     */
    fun install(context: Context) {
      if (installed) return
      val app = context.applicationContext
      org.maplibre.android.MapLibre.getInstance(app)
      // After MapLibre itself, which its HTTP client reads.
      org.maplibre.android.module.http.HttpRequestUtil.setOkHttpClient(Http.forMapLibre(of(app)))
      org.maplibre.android.offline.OfflineManager.getInstance(app).setMaximumAmbientCacheSize(
        AMBIENT_BYTES,
        object : org.maplibre.android.offline.OfflineManager.FileSourceCallback {
          override fun onSuccess() = Unit

          override fun onError(message: String) = Unit
        },
      )
      installed = true
    }

    /** The tiles, styles and glyphs MapLibre keeps of what was seen (50 MB by default): a few regions at every zoom. */
    const val AMBIENT_BYTES = 150L * 1024 * 1024
  }
}
