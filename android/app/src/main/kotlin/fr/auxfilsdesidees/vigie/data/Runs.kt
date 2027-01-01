package fr.auxfilsdesidees.vigie.data

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The colour a run has on its signs in France; [Unknown]: the map does not say. */
internal enum class RunColour(val wire: String?) {
  Green("novice"),
  Blue("easy"),
  Red("intermediate"),
  Black("advanced"),
  Unknown(null),
}

/** The eight ways a slope faces, clockwise from the north, as the file names them. */
internal enum class Facing(val wire: String) {
  N("N"),
  NE("NE"),
  E("E"),
  SE("SE"),
  S("S"),
  SW("SW"),
  W("W"),
  NW("NW"),
}

/**
 * A stretch of a run long enough to count: where its middle is, its heights, the way it faces and how steep it is (degrees), how much the land shelters it from a
 * wind from each of the eight ways ([shelter], degrees; under 0, it stands out), and the height of the land around its top, its middle and its foot ([horizons]).
 */
internal class RunPart(
  val id: String,
  val lat: Double,
  val lon: Double,
  val topM: Double,
  val midM: Double,
  val footM: Double,
  val aspect: Double,
  val slope: Double,
  val shelter: DoubleArray,
  val horizons: List<Horizon>,
)

/** The height of the land around a point, in degrees, every 2° clockwise from the north. */
internal class Horizon(private val halves: ByteArray) {
  fun at(azimuth: Double): Double {
    if (halves.isEmpty()) return 0.0
    val pos = ((azimuth % 360 + 360) % 360) / 2
    val i = pos.toInt() % halves.size
    val share = pos - pos.toInt()
    return deg(i) * (1 - share) + deg((i + 1) % halves.size) * share
  }

  private fun deg(i: Int): Double = (halves[i].toInt() and 0xff) * 0.5
}

/** A run by its name. [lines]: where it is on the drawing of its area, x then y, in the points of that drawing; [profile]: metres along it, then altitude; [view]: the side of the mountain that shows it best. */
internal class Run(
  val id: String,
  val name: String,
  val colour: RunColour,
  val lengthM: Int,
  val topM: Int,
  val footM: Int,
  /** The way it faces; null, it is flat. */
  val faces: Facing?,
  val lift: String?,
  val view: String,
  val profile: List<Pair<Double, Double>>,
  val lines: List<FloatArray>,
  val parts: List<RunPart>,
)

/** A stretch without a name, between two runs. */
internal class RunLink(val colour: RunColour, val lines: List<FloatArray>)

/** A side of the mountain drawn closer: what it is called, its middle in the drawing of the whole, and how many times closer. */
internal class RunView(val id: String, val name: String, val x: Float, val y: Float, val zoom: Float)

/** The runs of a ski area, as OpenStreetMap has them, laid on its drawing. */
internal class RunsMap(val area: String, val views: List<RunView>, val runs: List<Run>, val links: List<RunLink>) {
  fun view(id: String): RunView = views.first { it.id == id }
}

internal object RunsParser {
  /** The areas whose runs the app draws: the id of the area, then the name of its files in `assets/scene/runs/`. */
  val AREAS = mapOf("ski-la-clusaz-74f9" to "la-clusaz")

  /** The points of the lines are written as what each adds to the one before it, in twentieths. */
  private const val STEP = 20f

  fun read(text: String): RunsMap {
    val root = Json.parseToJsonElement(text).jsonObject
    return RunsMap(
      area = root.text("area"),
      views = root.list("views").map { it.jsonObject }.map { RunView(it.text("id"), it.text("name"), it.number("x").toFloat(), it.number("y").toFloat(), it.number("zoom").toFloat()) },
      runs = root.list("runs").map { run(it.jsonObject) },
      links = root.list("links").map { it.jsonObject }.map { RunLink(colour(it), lines(it)) },
    )
  }

  private fun run(o: JsonObject) =
    Run(
      id = o.text("id"),
      name = o.text("name"),
      colour = colour(o),
      lengthM = o.number("length_m").toInt(),
      topM = o.number("top_m").toInt(),
      footM = o.number("foot_m").toInt(),
      faces = o["faces"]?.jsonPrimitive?.contentOrNull.let { way -> Facing.entries.firstOrNull { it.wire == way } },
      lift = o["lift"]?.jsonPrimitive?.contentOrNull,
      view = o.text("view"),
      profile = o.list("profile").map { it.jsonArray }.map { it[0].jsonPrimitive.double to it[1].jsonPrimitive.double },
      lines = lines(o),
      parts = o.list("parts").map { part(it.jsonObject) },
    )

  private fun part(o: JsonObject) =
    RunPart(
      id = o.text("id"),
      lat = o.number("lat"),
      lon = o.number("lon"),
      topM = o.number("top_m"),
      midM = o.number("mid_m"),
      footM = o.number("foot_m"),
      aspect = o.number("aspect"),
      slope = o.number("slope"),
      shelter = o.list("shelter").map { it.jsonPrimitive.double }.toDoubleArray(),
      horizons = o.list("horizon").map { Horizon(Base64.decode(it.jsonPrimitive.content)) },
    )

  private fun colour(o: JsonObject): RunColour = o["difficulty"]?.jsonPrimitive?.contentOrNull.let { wire -> RunColour.entries.firstOrNull { it.wire != null && it.wire == wire } ?: RunColour.Unknown }

  private fun lines(o: JsonObject): List<FloatArray> =
    o.list("lines").map { line ->
      val steps = line.jsonArray
      val at = IntArray(2)
      FloatArray(steps.size) { i ->
        at[i % 2] += steps[i].jsonPrimitive.int
        at[i % 2] / STEP
      }
    }

  private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

  private fun JsonObject.number(key: String): Double = getValue(key).jsonPrimitive.double

  private fun JsonObject.list(key: String): List<JsonElement> = (get(key) as? JsonArray).orEmpty()
}
