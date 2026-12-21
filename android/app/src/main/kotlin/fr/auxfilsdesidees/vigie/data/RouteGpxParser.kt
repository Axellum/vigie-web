package fr.auxfilsdesidees.vigie.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import fr.auxfilsdesidees.vigie.Lang
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import org.w3c.dom.Element
import org.w3c.dom.Node

enum class TraceFormat(val wire: String) {
  GPX("gpx"),
  KML("kml"),
  GEOJSON("geojson"),
}

data class ParsedRouteTrace(
  val format: TraceFormat,
  val name: String?,
  val waypoints: List<RouteWaypoint>,
  val track: List<RoutePoint3D>,
) {
  fun toRoutePlan(profile: RouteProfile, pace: HikingPace = HikingPace.NORMAL): RoutePlan {
    val timed =
      if (profile == RouteProfile.FOOT && track.any { it.eleM != null }) {
        RouteMath.withHikingTiming(track, pace)
      } else {
        RouteMath.withNominalTiming(track, profile)
      }
    val distanceM = (timed.lastOrNull()?.distM ?: 0.0).roundToInt().coerceAtLeast(1)
    val durationS = (timed.lastOrNull()?.offsetS ?: 0).coerceAtLeast(1)
    val samples = RouteMath.sampleRoute(timed, durationS, profile)
    return RoutePlan(
      distanceM = distanceM,
      nominalDurationS = durationS,
      points = timed,
      samples = samples,
      engine = "local:${format.wire}",
      profile = profile,
      canSave = true,
      attribution = "Local ${format.wire.uppercase()} trace",
    )
  }
}

class RouteTraceException(val code: String, message: String) : IllegalArgumentException(message)

/**
 * Pure parser for local GPX, KML, and GeoJSON traces with size (<= 5 MB), point count (<= 50_000),
 * and `application/octet-stream` header validation.
 */
object RouteGpxParser {
  const val MAX_BYTES = 5 * 1024 * 1024
  const val MAX_RAW_POINTS = 50_000
  private const val MAX_WAYPOINTS = 7

  /** Reads and validates a trace from [ContentResolver] + [uri], checking display name and header bytes. */
  fun parseFromUri(contentResolver: ContentResolver, uri: Uri): ParsedRouteTrace {
    val displayName = queryDisplayName(contentResolver, uri)
    val bytes =
      contentResolver.openInputStream(uri)?.use { readBounded(it, MAX_BYTES) }
        ?: throw RouteTraceException("unreadable", "Cannot open trace URI")
    return parseBytes(bytes, displayName)
  }

  fun queryDisplayName(contentResolver: ContentResolver, uri: Uri): String? =
    runCatching {
      contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
          val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (idx >= 0) cursor.getString(idx) else null
        } else null
      }
    }.getOrNull() ?: uri.lastPathSegment

  /** Parses bounded raw bytes (rejecting non-trace binaries and > 5 MB inputs). */
  fun parseBytes(bytes: ByteArray, filename: String? = null): ParsedRouteTrace {
    if (bytes.isEmpty()) throw RouteTraceException("empty", "Empty file")
    if (bytes.size > MAX_BYTES) throw RouteTraceException("too_large", "Trace exceeds 5 MB limit")
    val header = detectHeader(bytes)
    val format =
      detectFormat(header, filename)
        ?: throw RouteTraceException("unsupported_format", "Not a recognized GPX, KML, or GeoJSON file")
    val text = bytes.toString(Charsets.UTF_8)
    return parse(text, filename, format)
  }

  /** Parses a trace string into [ParsedRouteTrace]. */
  fun parse(content: String, filename: String? = null, forcedFormat: TraceFormat? = null): ParsedRouteTrace {
    val utf8Bytes = content.toByteArray(Charsets.UTF_8)
    if (utf8Bytes.size > MAX_BYTES) throw RouteTraceException("too_large", "Trace exceeds 5 MB limit")
    val trimmed = content.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
    if (trimmed.isEmpty()) throw RouteTraceException("empty", "Empty trace")
    val format =
      forcedFormat
        ?: detectFormat(trimmed.take(512).lowercase(), filename)
        ?: throw RouteTraceException("unsupported_format", "Not a recognized GPX, KML, or GeoJSON trace")
    val parsed =
      when (format) {
        TraceFormat.GPX -> parseGpx(trimmed)
        TraceFormat.KML -> parseKml(trimmed)
        TraceFormat.GEOJSON -> parseGeoJson(trimmed)
      }
    if (parsed.track.size < 2) {
      throw RouteTraceException("too_few_points", "Trace must contain at least 2 points")
    }
    val boundedTrack = downsampleIfNeeded(parsed.track, MAX_RAW_POINTS)
    val waypoints = buildWaypoints(boundedTrack, parsed.waypoints)
    return parsed.copy(track = boundedTrack, waypoints = waypoints)
  }

  internal fun detectFormat(headerLower: String, filename: String?): TraceFormat? {
    val cleanHeader = headerLower.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
    // Reject obvious binary headers even if filename claims otherwise.
    if (cleanHeader.any { it == '\u0000' }) return null
    return when {
      cleanHeader.startsWith("{") -> TraceFormat.GEOJSON
      cleanHeader.contains("<gpx") -> TraceFormat.GPX
      cleanHeader.contains("<kml") -> TraceFormat.KML
      else -> {
        val lowerName = filename?.lowercase().orEmpty()
        when {
          lowerName.endsWith(".gpx") && cleanHeader.startsWith("<") -> TraceFormat.GPX
          lowerName.endsWith(".kml") && cleanHeader.startsWith("<") -> TraceFormat.KML
          (lowerName.endsWith(".geojson") || lowerName.endsWith(".json")) && cleanHeader.startsWith("{") ->
            TraceFormat.GEOJSON
          else -> null
        }
      }
    }
  }

  private fun detectHeader(bytes: ByteArray): String {
    val len = minOf(bytes.size, 512)
    // Reject binary bytes (control chars other than CR/LF/TAB) before UTF-8 conversion.
    for (i in 0 until len) {
      val b = bytes[i].toInt() and 0xFF
      if (b == 0 || (b < 0x20 && b != 0x09 && b != 0x0A && b != 0x0D)) {
        return "\u0000"
      }
    }
    return String(bytes, 0, len, Charsets.UTF_8).lowercase()
  }

  internal fun readBounded(stream: InputStream, maxBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0
    while (true) {
      val read = stream.read(buf)
      if (read <= 0) break
      total += read
      if (total > maxBytes) throw RouteTraceException("too_large", "Trace exceeds 5 MB limit")
      out.write(buf, 0, read)
    }
    return out.toByteArray()
  }

  private fun parseXml(xml: String): Element {
    val factory = DocumentBuilderFactory.newInstance()
    runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
    runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    runCatching { factory.isExpandEntityReferences = false }
    factory.isNamespaceAware = false
    val builder = factory.newDocumentBuilder()
    val doc = builder.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    return doc.documentElement
  }

  private fun parseGpx(xml: String): ParsedRouteTrace {
    val root =
      try {
        parseXml(xml)
      } catch (err: Exception) {
        throw RouteTraceException("malformed_xml", "Malformed GPX XML: ${err.message}")
      }
    if (!root.tagName.equals("gpx", ignoreCase = true) && !root.tagName.endsWith(":gpx", ignoreCase = true)) {
      throw RouteTraceException("unsupported_format", "Missing <gpx> root element")
    }
    val name =
      firstChildText(root, "metadata", "name")
        ?: firstChildText(root, "trk", "name")
        ?: firstChildText(root, "rte", "name")
    val trkpts = collectElements(root, "trkpt")
    val rawPts = trkpts.ifEmpty { collectElements(root, "rtept") }
    val track =
      rawPts.mapNotNull { el ->
        val lat = el.getAttribute("lat").toDoubleOrNull() ?: return@mapNotNull null
        val lon = el.getAttribute("lon").toDoubleOrNull() ?: return@mapNotNull null
        if (!validLatLon(lat, lon)) return@mapNotNull null
        val ele = firstDirectChildText(el, "ele")?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -500.0..9000.0 }
        RoutePoint3D(lat, lon, ele)
      }
    val explicitWaypoints =
      collectElements(root, "wpt").mapNotNull { el ->
        val lat = el.getAttribute("lat").toDoubleOrNull() ?: return@mapNotNull null
        val lon = el.getAttribute("lon").toDoubleOrNull() ?: return@mapNotNull null
        if (!validLatLon(lat, lon)) return@mapNotNull null
        val wName = firstDirectChildText(el, "name")?.trim()?.takeIf { it.isNotEmpty() }
        RouteWaypoint(lat, lon, wName)
      }
    return ParsedRouteTrace(TraceFormat.GPX, name?.take(60), explicitWaypoints, track)
  }

  private fun parseKml(xml: String): ParsedRouteTrace {
    val root =
      try {
        parseXml(xml)
      } catch (err: Exception) {
        throw RouteTraceException("malformed_xml", "Malformed KML XML: ${err.message}")
      }
    val name = firstChildText(root, "Document", "name") ?: firstChildText(root, "Placemark", "name")
    val lineCoords =
      collectElements(root, "LineString").flatMap { ls ->
        collectElements(ls, "coordinates").flatMap { parseKmlCoordinates(it.textContent.orEmpty()) }
      }
    val track = lineCoords.ifEmpty {
      collectElements(root, "coordinates").flatMap { parseKmlCoordinates(it.textContent.orEmpty()) }
    }
    return ParsedRouteTrace(TraceFormat.KML, name?.take(60), emptyList(), track)
  }

  private fun parseKmlCoordinates(raw: String): List<RoutePoint3D> =
    raw.trim().split(WHITESPACE).mapNotNull { token ->
      val parts = token.split(',')
      if (parts.size < 2) return@mapNotNull null
      val lon = parts[0].toDoubleOrNull() ?: return@mapNotNull null
      val lat = parts[1].toDoubleOrNull() ?: return@mapNotNull null
      if (!validLatLon(lat, lon)) return@mapNotNull null
      val ele = parts.getOrNull(2)?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -500.0..9000.0 }
      RoutePoint3D(lat, lon, ele)
    }

  private fun parseGeoJson(raw: String): ParsedRouteTrace {
    val root =
      try {
        Json.parseToJsonElement(raw) as? JsonObject
      } catch (_: Exception) {
        null
      } ?: throw RouteTraceException("malformed_json", "Invalid GeoJSON")
    val track = mutableListOf<RoutePoint3D>()
    var title: String? = null
    fun extractGeom(obj: JsonObject?) {
      obj ?: return
      when ((obj["type"] as? JsonPrimitive)?.contentOrNull) {
        "FeatureCollection" -> {
          (obj["features"] as? JsonArray).orEmpty().forEach { extractGeom(it as? JsonObject) }
        }
        "Feature" -> {
          if (title == null) {
            val props = obj["properties"] as? JsonObject
            title = (props?.get("name") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
          }
          extractGeom(obj["geometry"] as? JsonObject)
        }
        "LineString" -> {
          addCoordArray(obj["coordinates"] as? JsonArray, track)
        }
        "MultiLineString" -> {
          (obj["coordinates"] as? JsonArray).orEmpty().forEach { line -> addCoordArray(line as? JsonArray, track) }
        }
      }
    }
    extractGeom(root)
    return ParsedRouteTrace(TraceFormat.GEOJSON, title?.take(60), emptyList(), track)
  }

  private fun addCoordArray(arr: JsonArray?, out: MutableList<RoutePoint3D>) {
    arr ?: return
    for (entry in arr) {
      val tuple = entry as? JsonArray ?: continue
      if (tuple.size < 2) continue
      val lon = (tuple[0] as? JsonPrimitive)?.doubleOrNull ?: continue
      val lat = (tuple[1] as? JsonPrimitive)?.doubleOrNull ?: continue
      if (!validLatLon(lat, lon)) continue
      val ele = (tuple.getOrNull(2) as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it in -500.0..9000.0 }
      out += RoutePoint3D(lat, lon, ele)
    }
  }

  private fun downsampleIfNeeded(points: List<RoutePoint3D>, maxPoints: Int): List<RoutePoint3D> {
    if (points.size <= maxPoints) return points
    val step = max(1.0, (points.size - 1).toDouble() / (maxPoints - 1))
    val out = ArrayList<RoutePoint3D>(maxPoints)
    var pos = 0.0
    while (out.size < maxPoints - 1 && pos < points.size - 1) {
      out += points[pos.toInt()]
      pos += step
    }
    out += points.last()
    return out
  }

  private fun buildWaypoints(track: List<RoutePoint3D>, explicit: List<RouteWaypoint>): List<RouteWaypoint> {
    if (explicit.size in 2..MAX_WAYPOINTS) return explicit
    val first = track.first()
    val last = track.last()
    return listOf(
      RouteWaypoint(first.lat, first.lon, label = Lang.pick("Départ", "Start")),
      RouteWaypoint(last.lat, last.lon, label = Lang.pick("Arrivée", "End")),
    )
  }

  private fun collectElements(root: Element, localTag: String): List<Element> {
    val out = mutableListOf<Element>()
    fun walk(node: Node) {
      if (node is Element) {
        val name = node.tagName.substringAfter(':')
        if (name.equals(localTag, ignoreCase = true)) out += node
      }
      val children = node.childNodes
      for (i in 0 until children.length) {
        walk(children.item(i))
      }
    }
    walk(root)
    return out
  }

  private fun firstChildText(root: Element, parentTag: String, childTag: String): String? {
    val parents = collectElements(root, parentTag)
    for (p in parents) {
      val text = firstDirectChildText(p, childTag)?.trim()
      if (!text.isNullOrEmpty()) return text
    }
    return null
  }

  private fun firstDirectChildText(parent: Element, localTag: String): String? {
    val children = parent.childNodes
    for (i in 0 until children.length) {
      val node = children.item(i)
      if (node is Element && node.tagName.substringAfter(':').equals(localTag, ignoreCase = true)) {
        return node.textContent
      }
    }
    return null
  }

  private fun validLatLon(lat: Double, lon: Double): Boolean =
    lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0

  private val WHITESPACE = Regex("\\s+")
}
