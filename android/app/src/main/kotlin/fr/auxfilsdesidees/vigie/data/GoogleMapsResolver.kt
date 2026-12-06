package fr.auxfilsdesidees.vigie.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Resolves shared Google Maps links, `geo:` URIs, and shared itinerary text locally on Android first,
 * falling back to `POST <siteUrl>/api/route/parse-gmaps` only when local extraction yields no waypoints.
 *
 * Security & privacy invariants:
 * - Strict host whitelist (`maps.app.goo.gl`, `goo.gl/maps`, `www.google.com/maps`, `maps.google.com/maps`, `consent.google.com`)
 * - `followRedirects = false`, max 5 hops, 3 s timeout, no cookies, 128 KB body cap
 * - Zero logging of shared URLs, resolved URLs, or extracted addresses
 */
class GoogleMapsResolver internal constructor(
  private val siteUrl: String,
  private val client: OkHttpClient,
  private val fallbackPost: suspend (String) -> String,
  private val allowUnsafeTestUrls: Boolean,
) {
  constructor(
    siteUrl: String = VigieRepository.BASE_URL,
    client: OkHttpClient = defaultClient(),
    fallbackPost: suspend (String) -> String = { input ->
      val body = buildJsonObject { put("input", input.take(MAX_INPUT_CHARS)) }.toString()
      val ans = Http.send("POST", "${siteUrl.trimEnd('/')}/api/route/parse-gmaps", null, body)
      if (ans.status !in 200..299) throw ApiException(ans.status)
      ans.body
    },
  ) : this(siteUrl, client, fallbackPost, allowUnsafeTestUrls = false)

  /**
   * Resolves a shared text or URI into waypoints and optional profile.
   * Returns null if input contains neither a Google Maps URL nor a `geo:` URI.
   */
  suspend fun resolve(rawInput: String): GoogleMapsImportResult? {
    val trimmed = rawInput.trim().take(MAX_INPUT_CHARS)
    if (trimmed.isEmpty()) return null

    // Direct geo: URI
    extractGeoUri(trimmed)?.let { geo ->
      return parseGeoUri(geo)
    }

    val initialUrl = extractMapsUrl(trimmed, allowHttpForTest = allowUnsafeTestUrls) ?: return null
    if (!allowUnsafeTestUrls && !isAllowedUrl(initialUrl)) return null

    val localResult =
      try {
        resolveLocally(initialUrl)
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        null
      }
    if (localResult != null && localResult.waypoints.isNotEmpty()) {
      return localResult
    }

    // Fallback to Vigie server proxy (POST JSON only, never GET query string)
    return try {
      val jsonText = fallbackPost(initialUrl)
      parseServerResponse(jsonText, initialUrl)
    } catch (err: CancellationException) {
      throw err
    } catch (_: Exception) {
      localResult
    }
  }

  private suspend fun resolveLocally(initialUrl: String): GoogleMapsImportResult? {
    // Try direct URL parsing first (covers long www.google.com/maps/dir/... links with 0 network).
    if (!isShortener(initialUrl) && !isConsentUrl(initialUrl)) {
      parseMapsUrl(initialUrl)?.let { if (it.waypoints.isNotEmpty()) return it }
    }

    var current = initialUrl
    var hops = 0
    val startedAt = System.currentTimeMillis()
    while (hops <= MAX_HOPS) {
      if (System.currentTimeMillis() - startedAt > TIMEOUT_MS) break
      if (isConsentUrl(current)) {
        val cont = extractConsentContinue(current, allowAnyHostForTest = allowUnsafeTestUrls) ?: break
        if (!allowUnsafeTestUrls && !isAllowedUrl(cont)) return null
        current = cont
        parseMapsUrl(current)?.let { if (it.waypoints.isNotEmpty()) return it }
        hops++
        continue
      }

      val step = fetchStep(current) ?: break
      val location = step.location
      if (step.code in 300..399 && location != null) {
        val nextUrl = resolveRelative(current, location) ?: break
        val unwrapped = if (isConsentUrl(nextUrl)) extractConsentContinue(nextUrl, allowAnyHostForTest = allowUnsafeTestUrls) else nextUrl
        if (unwrapped == null || (!allowUnsafeTestUrls && !isAllowedUrl(unwrapped))) return null
        current = unwrapped
        parseMapsUrl(current)?.let { if (it.waypoints.isNotEmpty()) return it }
        hops++
        continue
      }

      if (step.code in 200..299) {
        parseMapsUrl(current)?.let { if (it.waypoints.isNotEmpty()) return it }
        val body = step.body ?: break
        val extracted = extractUrlFromHtml(body) ?: break
        if (!allowUnsafeTestUrls && !isAllowedUrl(extracted)) return null
        val unwrapped = if (isConsentUrl(extracted)) extractConsentContinue(extracted, allowAnyHostForTest = allowUnsafeTestUrls) ?: break else extracted
        if (!allowUnsafeTestUrls && !isAllowedUrl(unwrapped)) return null
        parseMapsUrl(unwrapped)?.let { if (it.waypoints.isNotEmpty()) return it }
        current = unwrapped
        hops++
        continue
      }

      break
    }
    return parseMapsUrl(current)
  }

  private data class HttpStep(val code: Int, val location: String?, val body: String?)

  private suspend fun fetchStep(url: String): HttpStep? =
    withContext(Dispatchers.IO) {
      val req = Request.Builder().url(url).get().build()
      client.newCall(req).execute().use { resp ->
        val loc = resp.header("Location")
        val bodyText =
          if (resp.code in 200..299) {
            resp.body?.byteStream()?.let { stream ->
              val out = ByteArrayOutputStream()
              val buf = ByteArray(8192)
              var total = 0
              while (total < MAX_BODY_BYTES) {
                val read = stream.read(buf, 0, minOf(buf.size, MAX_BODY_BYTES - total))
                if (read <= 0) break
                out.write(buf, 0, read)
                total += read
              }
              out.toString(Charsets.UTF_8.name())
            }
          } else null
        HttpStep(resp.code, loc, bodyText)
      }
    }

  internal fun parseServerResponse(jsonText: String, fallbackUrl: String): GoogleMapsImportResult? {
    val obj = runCatching { Json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: return null
    val wps = mutableListOf<RouteWaypoint>()
    val unresolved = mutableListOf<String>()

    fun parseWp(elem: JsonObject?): RouteWaypoint? {
      elem ?: return null
      val kind = (elem["kind"] as? JsonPrimitive)?.contentOrNull
      if (kind == "here") return RouteWaypoint(0.0, 0.0, label = null, isHere = true)
      val lat = (elem["lat"] as? JsonPrimitive)?.doubleOrNull
      val lon = (elem["lon"] as? JsonPrimitive)?.doubleOrNull
      val label = (elem["label"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
      val query = (elem["query"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
      return when {
        lat != null && lon != null -> RouteWaypoint(lat, lon, label = label, isHere = false)
        kind == "query" && query != null -> {
          unresolved += query
          RouteWaypoint(0.0, 0.0, label = query, isHere = false)
        }
        (query ?: label) != null -> {
          val text = (query ?: label)!!
          unresolved += text
          RouteWaypoint(0.0, 0.0, label = text, isHere = false)
        }
        else -> null
      }
    }

    val hasOriginOrDest = obj.containsKey("origin") || obj.containsKey("destination")
    if (hasOriginOrDest) {
      parseWp(obj["origin"] as? JsonObject)?.let(wps::add)
      (obj["waypoints"] as? JsonArray)?.forEach { item -> parseWp(item as? JsonObject)?.let(wps::add) }
      (obj["stops"] as? JsonArray)?.forEach { item -> parseWp(item as? JsonObject)?.let(wps::add) }
      parseWp(obj["destination"] as? JsonObject)?.let(wps::add)
    } else {
      (obj["waypoints"] as? JsonArray)?.forEach { item -> parseWp(item as? JsonObject)?.let(wps::add) }
    }
    if (wps.isEmpty()) return null
    val profile = (obj["profile"] as? JsonPrimitive)?.contentOrNull?.let(RouteProfile::of)
    val singlePlace = (obj["kind"] as? JsonPrimitive)?.contentOrNull == "single_place" ||
      (obj["singlePlace"] as? JsonPrimitive)?.booleanOrNull == true
    val resolvedUrl = (obj["resolvedUrl"] as? JsonPrimitive)?.contentOrNull ?: fallbackUrl
    return GoogleMapsImportResult(
      waypoints = wps,
      profile = profile,
      singlePlace = singlePlace,
      unresolvedLabels = unresolved,
      sourceUrl = resolvedUrl,
    )
  }

  companion object {
    const val MAX_HOPS = 5
    const val TIMEOUT_MS = 3_000L
    const val MAX_BODY_BYTES = 131_072 // 128 KB
    const val MAX_INPUT_CHARS = 2048

    private val ALLOWED_HOSTS = setOf(
      "maps.app.goo.gl",
      "goo.gl",
      "www.google.com",
      "maps.google.com",
      "consent.google.com",
    )

    private val HERE_LABELS = setOf(
      "ma position",
      "position actuelle",
      "my location",
      "your location",
      "current location",
      "current position",
    )

    private val URL_REGEX = Regex("""https://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val TEST_URL_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val GEO_REGEX = Regex("""geo:[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val LAT_LON_REGEX = Regex("""^\s*(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*$""")
    private val AT_COORDS_REGEX = Regex("""/@(-?\d{1,2}\.\d+),(-?\d{1,3}\.\d+)""")
    private val META_REFRESH_REGEX = Regex("""<meta[^>]+http-equiv=["']?refresh["']?[^>]+content=["'][^"']*url=([^"'\s>]+)""", RegexOption.IGNORE_CASE)
    private val CANONICAL_REGEX = Regex("""<link[^>]+rel=["']canonical["'][^>]+href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val OG_URL_REGEX = Regex("""<meta[^>]+property=["']og:url["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    fun defaultClient(): OkHttpClient =
      OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    internal fun forTest(
      siteUrl: String = "https://vigie.test",
      client: OkHttpClient = defaultClient(),
      fallbackPost: suspend (String) -> String = { "{}" },
      allowUnsafeTestUrls: Boolean = true,
    ): GoogleMapsResolver = GoogleMapsResolver(siteUrl, client, fallbackPost, allowUnsafeTestUrls)

    fun extractGeoUri(input: String): String? =
      GEO_REGEX.find(input)?.value?.trimEnd('.', ',', ';', ')', ']')

    fun extractMapsUrl(input: String, allowHttpForTest: Boolean = false): String? {
      val regex = if (allowHttpForTest) TEST_URL_REGEX else URL_REGEX
      return regex.findAll(input)
        .map { it.value.trimEnd('.', ',', ';', ')', ']') }
        .firstOrNull { isAllowedUrl(it) }
        ?: regex.find(input)?.value?.trimEnd('.', ',', ';', ')', ']')
    }

    /** Strict production whitelist matching SPEC §5.4. */
    fun isAllowedUrl(raw: String): Boolean {
      val uri = runCatching { URI(raw) }.getOrNull() ?: return false
      if (!uri.scheme.equals("https", ignoreCase = true)) return false
      if (uri.rawUserInfo != null) return false
      if (uri.port != -1 && uri.port != 443) return false
      val host = uri.host?.lowercase() ?: return false
      if (host !in ALLOWED_HOSTS) return false
      val path = uri.rawPath.orEmpty()
      return when (host) {
        "goo.gl", "www.google.com", "maps.google.com" -> path.startsWith("/maps")
        else -> true
      }
    }

    private fun isShortener(raw: String): Boolean {
      val host = runCatching { URI(raw).host?.lowercase() }.getOrNull() ?: return false
      return host == "maps.app.goo.gl" || host == "goo.gl"
    }

    private fun isConsentUrl(raw: String): Boolean {
      val uri = runCatching { URI(raw) }.getOrNull() ?: return false
      val host = uri.host?.lowercase() ?: return false
      if (host == "consent.google.com") return true
      return allowUnsafeTestUrlsCheck(uri)
    }

    private fun allowUnsafeTestUrlsCheck(uri: URI): Boolean =
      (uri.host == "localhost" || uri.host == "127.0.0.1") && uri.rawPath == "/m" && parseQuery(uri.rawQuery).containsKey("continue")

    fun extractConsentContinue(raw: String, allowAnyHostForTest: Boolean = false): String? {
      val uri = runCatching { URI(raw) }.getOrNull() ?: return null
      if (!uri.host.equals("consent.google.com", ignoreCase = true) && !allowAnyHostForTest) return null
      val params = parseQuery(uri.rawQuery)
      return params["continue"]?.takeIf { it.isNotBlank() }
    }

    private fun resolveRelative(base: String, location: String): String? =
      runCatching { URI(base).resolve(location).toString() }.getOrNull()

    private fun extractUrlFromHtml(html: String): String? {
      val raw =
        META_REFRESH_REGEX.find(html)?.groupValues?.getOrNull(1)
          ?: CANONICAL_REGEX.find(html)?.groupValues?.getOrNull(1)
          ?: OG_URL_REGEX.find(html)?.groupValues?.getOrNull(1)
          ?: return null
      return raw.replace("&amp;", "&").trim()
    }

    /** Parses a `geo:lat,lon` or `geo:0,0?q=...` URI into a single-place import from Here. */
    fun parseGeoUri(raw: String): GoogleMapsImportResult? {
      val clean = raw.trim()
      if (!clean.startsWith("geo:", ignoreCase = true)) return null
      val body = clean.substring(4)
      val qIdx = body.indexOf('?')
      val coordsPart = (if (qIdx >= 0) body.substring(0, qIdx) else body).substringBefore(';')
      val queryPart = if (qIdx >= 0) body.substring(qIdx + 1) else ""
      val params = parseQuery(queryPart)
      val qParam = params["q"]?.trim()

      val coordMatch = LAT_LON_REGEX.matchEntire(coordsPart)
      val lat = coordMatch?.groupValues?.get(1)?.toDoubleOrNull()
      val lon = coordMatch?.groupValues?.get(2)?.toDoubleOrNull()
      val validNonZeroCoords = lat != null && lon != null && (lat != 0.0 || lon != 0.0) && lat in -90.0..90.0 && lon in -180.0..180.0

      val destination: RouteWaypoint
      val unresolved = mutableListOf<String>()
      if (validNonZeroCoords) {
        val label = qParam?.let { extractGeoQueryLabel(it) }
        destination = RouteWaypoint(lat, lon, label = label)
      } else if (!qParam.isNullOrEmpty()) {
        val qCoords = parseCoordsAndLabel(qParam)
        if (qCoords != null) {
          destination = qCoords
        } else {
          unresolved += qParam
          destination = RouteWaypoint(0.0, 0.0, label = qParam)
        }
      } else {
        return null
      }

      return GoogleMapsImportResult(
        waypoints = listOf(RouteWaypoint(0.0, 0.0, label = null, isHere = true), destination),
        profile = null,
        singlePlace = true,
        unresolvedLabels = unresolved,
        sourceUrl = clean,
      )
    }

    private fun parseCoordsAndLabel(q: String): RouteWaypoint? {
      val parenIdx = q.indexOf('(')
      val coordText = if (parenIdx > 0) q.substring(0, parenIdx).trim() else q.trim()
      val label = if (parenIdx > 0) q.substring(parenIdx + 1).trimEnd(')').trim().takeIf { it.isNotEmpty() } else null
      val m = LAT_LON_REGEX.matchEntire(coordText) ?: return null
      val lat = m.groupValues[1].toDoubleOrNull() ?: return null
      val lon = m.groupValues[2].toDoubleOrNull() ?: return null
      if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
      return RouteWaypoint(lat, lon, label = label)
    }

    private fun extractGeoQueryLabel(q: String): String? {
      val parenIdx = q.indexOf('(')
      if (parenIdx >= 0) return q.substring(parenIdx + 1).trimEnd(')').trim().takeIf { it.isNotEmpty() }
      return if (LAT_LON_REGEX.matches(q)) null else q.trim().takeIf { it.isNotEmpty() }
    }

    /** Parses an expanded Google Maps URL (`/maps/dir/...`, `?api=1&...`, `/maps/place/...`, `?q=...`). */
    fun parseMapsUrl(raw: String): GoogleMapsImportResult? {
      val uri = runCatching { URI(raw) }.getOrNull() ?: return null
      val path = uri.rawPath.orEmpty()
      val params = parseQuery(uri.rawQuery)
      val profile = parseTravelMode(params["travelmode"] ?: params["dirflg"])
      val atMatch = AT_COORDS_REGEX.find(path)
      val atLat = atMatch?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
      val atLon = atMatch?.groupValues?.get(2)?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 }
      val unresolved = mutableListOf<String>()

      fun toWaypoint(segment: String, fallbackLat: Double? = null, fallbackLon: Double? = null): RouteWaypoint {
        val clean = decodeSegment(segment).trim()
        if (clean.isEmpty() || clean.lowercase() in HERE_LABELS) {
          return RouteWaypoint(0.0, 0.0, label = null, isHere = true)
        }
        val m = LAT_LON_REGEX.matchEntire(clean)
        if (m != null) {
          val lat = m.groupValues[1].toDoubleOrNull()
          val lon = m.groupValues[2].toDoubleOrNull()
          if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
            return RouteWaypoint(lat, lon, label = null, isHere = false)
          }
        }
        if (fallbackLat != null && fallbackLon != null) {
          return RouteWaypoint(fallbackLat, fallbackLon, label = clean, isHere = false)
        }
        unresolved += clean
        return RouteWaypoint(0.0, 0.0, label = clean, isHere = false)
      }

      // 1. ?api=1&origin=...&destination=...
      val destParam = params["destination"]?.trim()?.takeIf { it.isNotEmpty() }
      if (destParam != null) {
        val list = mutableListOf<RouteWaypoint>()
        val originParam = params["origin"]?.trim()
        list += if (originParam.isNullOrEmpty()) RouteWaypoint(0.0, 0.0, isHere = true) else toWaypoint(originParam)
        params["waypoints"]?.split('|')?.forEach { wp ->
          val t = wp.trim()
          if (t.isNotEmpty()) list += toWaypoint(t)
        }
        list += toWaypoint(destParam)
        return GoogleMapsImportResult(list, profile, singlePlace = false, unresolvedLabels = unresolved, sourceUrl = raw)
      }

      // 2. /maps/dir/<seg1>/<seg2>/...
      val dirIdx = path.indexOf("/maps/dir/")
      if (dirIdx >= 0) {
        val rest = path.substring(dirIdx + "/maps/dir/".length)
        val rawSegments = rest.split('/')
        val stopSegments = mutableListOf<String>()
        for ((idx, seg) in rawSegments.withIndex()) {
          if (seg.startsWith("@") || seg.startsWith("data=") || seg.startsWith("am=")) break
          if (idx == rawSegments.lastIndex && seg.isEmpty()) continue
          stopSegments += seg
        }
        if (stopSegments.size >= 2) {
          val waypoints = stopSegments.take(7).mapIndexed { i, seg ->
            if (i == 0 && seg.isEmpty()) RouteWaypoint(0.0, 0.0, label = null, isHere = true)
            else toWaypoint(seg)
          }
          if (waypoints.size >= 2) {
            return GoogleMapsImportResult(waypoints, profile, singlePlace = false, unresolvedLabels = unresolved, sourceUrl = raw)
          }
        } else if (stopSegments.size == 1 && stopSegments[0].isNotEmpty()) {
          val dest = toWaypoint(stopSegments[0], atLat, atLon)
          return GoogleMapsImportResult(
            waypoints = listOf(RouteWaypoint(0.0, 0.0, label = null, isHere = true), dest),
            profile = profile,
            singlePlace = true,
            unresolvedLabels = unresolved,
            sourceUrl = raw,
          )
        }
      }

      // 3. /maps/place/<name>/@lat,lon...
      val placeIdx = path.indexOf("/maps/place/")
      if (placeIdx >= 0) {
        val rest = path.substring(placeIdx + "/maps/place/".length)
        val seg = rest.substringBefore('/').takeIf { it.isNotEmpty() }
        if (seg != null) {
          val dest = toWaypoint(seg, atLat, atLon)
          return GoogleMapsImportResult(
            waypoints = listOf(RouteWaypoint(0.0, 0.0, label = null, isHere = true), dest),
            profile = profile,
            singlePlace = true,
            unresolvedLabels = unresolved,
            sourceUrl = raw,
          )
        }
      }

      // 4. Single-place ?q=... or ?query=...
      val qParam = (params["q"] ?: params["query"])?.trim()?.takeIf { it.isNotEmpty() }
      if (qParam != null) {
        val dest = toWaypoint(qParam, atLat, atLon)
        return GoogleMapsImportResult(
          waypoints = listOf(RouteWaypoint(0.0, 0.0, label = null, isHere = true), dest),
          profile = profile,
          singlePlace = true,
          unresolvedLabels = unresolved,
          sourceUrl = raw,
        )
      }

      return null
    }

    private fun parseTravelMode(mode: String?): RouteProfile? =
      when (mode?.lowercase()) {
        "driving", "d" -> RouteProfile.CAR
        "bicycling", "b" -> RouteProfile.BIKE
        "walking", "w" -> RouteProfile.FOOT
        else -> null
      }

    private fun decodeSegment(seg: String): String =
      runCatching { URLDecoder.decode(seg, "UTF-8") }.getOrDefault(seg)

    private fun parseQuery(rawQuery: String?): Map<String, String> {
      if (rawQuery.isNullOrEmpty()) return emptyMap()
      val out = LinkedHashMap<String, String>()
      rawQuery.split('&').forEach { pair ->
        val eq = pair.indexOf('=')
        if (eq > 0) {
          val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault(pair.substring(0, eq))
          val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
          out[k] = v
        }
      }
      return out
    }
  }
}
