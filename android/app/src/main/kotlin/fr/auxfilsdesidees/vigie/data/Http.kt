package fr.auxfilsdesidees.vigie.data

import android.content.Context
import fr.auxfilsdesidees.vigie.notify.Answer
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.internal.http.HttpMethod

/**
 * The app's one HTTP client (OkHttp), for its reads of the API and of the site: one pool of connections kept open between
 * requests, and a disk cache ([CACHE_BYTES], in the app's cache folder, which the phone may empty) that keeps each answer
 * as long as the server's `Cache-Control` allows: the images of the forecast wind for a day, the answers of the site for
 * the minutes it says. Nothing is kept longer than the server says, nothing is shown from it once stale.
 *
 * [init] (from the app's start) attaches the disk cache via `client.newBuilder()` so the connection pool and dispatcher
 * stay shared; before that, and in the tests on the JVM, it has no disk cache. MapLibre gets the same pool and threads
 * ([forMapLibre]), without the cache: MapLibre keeps its tiles in its own.
 */
object Http {
  /** The disk cache of the app's own reads: the forecast wind's images of a day are the largest (about 0.3 MB each). */
  const val CACHE_BYTES = 40L * 1024 * 1024
  private const val USER_AGENT = "vigie-android (+https://github.com/Axellum/vigie-web)"
  private val JSON_MEDIA_TYPE = "application/json".toMediaType()

  @Volatile
  var client: OkHttpClient = base().build()
    private set

  private fun base(): OkHttpClient.Builder =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .callTimeout(25, TimeUnit.SECONDS)
      .addInterceptor { chain ->
        chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
      }

  @Volatile private var ready = false

  /** Gives the client its disk cache, once, preserving the shared connection pool and dispatcher. */
  fun init(context: Context) {
    if (ready) return
    synchronized(this) {
      if (ready) return
      client = client.newBuilder().cache(Cache(File(context.applicationContext.cacheDir, "http"), CACHE_BYTES)).build()
      ready = true
    }
  }

  /** MapLibre's client: the same connections and threads, without the app's cache, answering from [bundle] first; the tiles of the site's base map from the site or OpenFreeMap ([BaseTiles]). */
  fun forMapLibre(bundle: BundledMap): OkHttpClient =
    client.newBuilder().cache(null).addInterceptor(BundledMap.Interceptor(bundle)).addInterceptor(BaseTiles.Interceptor()).build()

  /**
   * The bytes of [url], asked with [accept]; an [ApiException] for an answer that is not a success.
   * When [forceNetwork] is true, sends `Cache-Control: no-cache` (`FORCE_NETWORK`) to bypass OkHttp's disk cache.
   */
  suspend fun get(url: String, accept: String, forceNetwork: Boolean = false): ByteArray =
    get(url, accept, forceNetwork, client)

  internal suspend fun get(
    url: String,
    accept: String,
    forceNetwork: Boolean = false,
    httpClient: OkHttpClient = client,
  ): ByteArray {
    val builder = Request.Builder().url(url).header("Accept", accept)
    if (forceNetwork) builder.cacheControl(CacheControl.FORCE_NETWORK)
    return execute(builder.build(), httpClient) { answer ->
      if (!answer.isSuccessful) throw ApiException(answer.code)
      answer.body?.bytes() ?: ByteArray(0)
    }
  }

  /**
   * Sends a JSON API request to the site's app endpoints, bypassing OkHttp's cache and tagging
   * `Content-Type: application/json` even when [body] is null (required by SvelteKit on writes such as `DELETE`).
   */
  internal suspend fun send(
    method: String,
    url: String,
    secret: String?,
    body: String?,
    httpClient: OkHttpClient = client,
  ): Answer {
    val requestBody =
      when {
        body != null -> body.toRequestBody(JSON_MEDIA_TYPE)
        HttpMethod.requiresRequestBody(method) -> ByteArray(0).toRequestBody(JSON_MEDIA_TYPE)
        else -> null
      }
    val builder =
      Request.Builder()
        .url(url)
        .cacheControl(CacheControl.FORCE_NETWORK)
        .header("Accept", "application/json")
        .header("Content-Type", "application/json")
        .method(method, requestBody)
    secret?.let { builder.header("Authorization", "Bearer $it") }
    return execute(builder.build(), httpClient) { answer ->
      Answer(answer.code, answer.body?.string().orEmpty())
    }
  }

  private suspend fun <T> execute(request: Request, httpClient: OkHttpClient, parse: (Response) -> T): T =
    suspendCancellableCoroutine { cont ->
      val call = httpClient.newCall(request)
      cont.invokeOnCancellation { call.cancel() }
      call.enqueue(
        object : Callback {
          override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled && cont.isActive) cont.resumeWithException(e)
          }

          override fun onResponse(call: Call, response: Response) {
            try {
              response.use { answer ->
                if (!cont.isActive) return
                val parsed = parse(answer)
                if (cont.isActive) cont.resume(parsed)
              }
            } catch (t: Throwable) {
              if (!cont.isCancelled && cont.isActive) cont.resumeWithException(t)
            }
          }
        }
      )
    }
}
