package fr.auxfilsdesidees.vigie.data

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The app's one HTTP client (OkHttp), for its reads of the API and of the site: one pool of connections kept open between
 * requests, and a disk cache ([CACHE_BYTES], in the app's cache folder, which the phone may empty) that keeps each answer
 * as long as the server's `Cache-Control` allows: the images of the forecast wind for a day, the answers of the site for
 * the minutes it says. Nothing is kept longer than the server says, nothing is shown from it once stale.
 *
 * [init] (from the app's start) gives it its cache; before that, and in the tests on the JVM, it has none. MapLibre gets
 * the same pool and threads ([forMapLibre]), without the cache: MapLibre keeps its tiles in its own.
 */
object Http {
  /** The disk cache of the app's own reads: the forecast wind's images of a day are the largest (about 0.3 MB each). */
  const val CACHE_BYTES = 40L * 1024 * 1024
  private const val USER_AGENT = "vigie-android (+https://github.com/Axellum/vigie-web)"

  @Volatile
  var client: OkHttpClient = base().build()
    private set

  private fun base(): OkHttpClient.Builder =
    OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).addInterceptor { chain ->
      chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
    }

  @Volatile private var ready = false

  /** Gives the client its disk cache, once. */
  fun init(context: Context) {
    if (ready) return
    synchronized(this) {
      if (ready) return
      client = base().cache(Cache(File(context.applicationContext.cacheDir, "http"), CACHE_BYTES)).build()
      ready = true
    }
  }

  /** MapLibre's client: the same connections and threads, without the app's cache, answering from [bundle] first; the tiles of the site's base map from the site or OpenFreeMap ([BaseTiles]). */
  fun forMapLibre(bundle: BundledMap): OkHttpClient =
    client.newBuilder().cache(null).addInterceptor(BundledMap.Interceptor(bundle)).addInterceptor(BaseTiles.Interceptor()).build()

  /** The bytes of [url], asked with [accept]; an [ApiException] for an answer that is not a success. */
  fun get(url: String, accept: String): ByteArray {
    val request = Request.Builder().url(url).header("Accept", accept).build()
    client.newCall(request).execute().use { answer ->
      if (!answer.isSuccessful) throw ApiException(answer.code)
      return answer.body?.bytes() ?: ByteArray(0)
    }
  }
}
