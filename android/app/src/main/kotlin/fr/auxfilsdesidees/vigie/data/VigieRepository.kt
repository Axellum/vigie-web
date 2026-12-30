package fr.auxfilsdesidees.vigie.data

import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Reads the public Vigie API. One refresh of a place = up to five requests, run together: the place, its official
 * warnings, `/v1/avalanches?...&cell=0.01` when the place's `0.01°` node lies near a massif border, the activity
 * verdicts of its followed spots, and the hours of its favourite spot (the first one). The warnings, avalanches and
 * favourite's hours are a bonus: when they fail, the rest still shows. A place without spots asks the point and the
 * warnings (plus avalanches on a border node) only.
 *
 * The place search is the site's (`/data/places.json`, GeoNames): the API has no geocoding of its own. [siteUrl] stays the
 * public site when a debug build reads a local API (an API alone does not serve the search).
 *
 * Every good read of a place is kept on the phone ([copies]): [saved] gives it back, to show the place at once and when
 * the network is missing.
 */
class VigieRepository private constructor(
  private val baseUrl: String,
  private val siteUrl: String,
  private val clock: () -> Long,
  private val copies: OfflineCopies?,
  private val fetchWithFresh: suspend (String, Boolean) -> String,
  private val io: CoroutineDispatcher,
  private val avalancheRegions: () -> AvalancheRegions.Outlines?,
  @Suppress("UNUSED_PARAMETER") marker: Unit,
) {
  constructor(
    baseUrl: String = BASE_URL,
    siteUrl: String = BASE_URL,
    clock: () -> Long = System::currentTimeMillis,
    copies: OfflineCopies? = null,
  ) : this(baseUrl, siteUrl, clock, copies, ::httpGet, Dispatchers.IO, { null }, Unit)

  constructor(
    baseUrl: String = BASE_URL,
    siteUrl: String = BASE_URL,
    clock: () -> Long = System::currentTimeMillis,
    copies: OfflineCopies? = null,
    fetch: suspend (String) -> String,
  ) : this(baseUrl, siteUrl, clock, copies, { url, _ -> fetch(url) }, Dispatchers.IO, { null }, Unit)

  // The overview is the same for every place: one read serves the refresh and the spot choices for a few minutes.
  @Volatile private var overviewCache: Pair<Long, String>? = null

  suspend fun load(place: Place, spotIds: List<String>, forceRefresh: Boolean = false, onWarnings: suspend (Vigilances) -> Unit = {}): Snapshot =
    loadProgressive(place, spotIds, forceRefresh, onWarnings)

  /**
   * Loads [place] in up to two stages so the home weather and official warnings render as soon as `/v1/point` and
   * `/v1/vigilances` arrive, without blocking on `/v1/activities/overview` or `/v1/activities/{spot}`.
   *
   * When [spotIds] is empty or both enrichment requests have already completed by the time the core pair finishes,
   * returns a single complete [Snapshot] without invoking [onCore]. Otherwise, persists core data while preserving
   * prior cached `overview`/`favourite`, then invokes [onCore] with the core snapshot (what [saved] gives back is then
   * that read: the home-screen widgets drawn from it show the new point), then awaits enrichment and saves the complete
   * read. Failures in `overview`, `favourite`, or `vigilances` are non-fatal (`orNull`).
   *
   * A weather that fails (an error, no answer, one that cannot be read) does not take the warnings read beside it away: they
   * take the place of those of the copy, whose weather keeps its own time, and go to [onWarnings]; then the failure is thrown. They do so
   * as soon as they are read while the weather is awaited, and it may still come: each read has the time it was received at.
   * Warnings that fail beside a weather that was read stay those of the copy, as the last known ([Vigilances.kept]), and those of
   * a source the API got nothing from stay beside the new ones ([KeptWarnings]).
   */
  suspend fun loadProgressive(
    place: Place,
    spotIds: List<String>,
    forceRefresh: Boolean = false,
    onWarnings: suspend (Vigilances) -> Unit = {},
    onCore: suspend (Snapshot) -> Unit = {},
  ): Snapshot = coroutineScope {
    var weatherIn = false
    var taken = false
    suspend fun take(w: WarningsAnswer) {
      if (taken) return
      taken = true
      copies?.let { c ->
        onDisk { c.update(place) { (it ?: RawRead(null, null, null, null)).copy(vigilances = w.text, vigilancesFetchedAtUtc = w.read.fetchedAtUtc, vigilancesKept = false) } }
      }
      onWarnings(w.read)
    }
    val vigilancesTask = async { warningsRead(place, forceRefresh)?.also { if (!weatherIn) take(it) } }
    try {
      loadWithWeather(place, spotIds, forceRefresh, vigilancesTask, onPoint = { weatherIn = true }, onCore)
    } catch (err: CancellationException) {
      throw err
    } catch (err: Exception) {
      vigilancesTask.await()?.let { take(it) }
      throw err
    }
  }

  /** The official warnings just read: their text, to be kept, and what it says, with the phone's UTC seconds it was received at. */
  private class WarningsAnswer(val text: String, val read: Vigilances)

  /**
   * The official warnings of [place], asked at the 0.01° (~1 km) grid node so raw kept-point coordinates never leave the phone (ADR 0092),
   * with those still known of a source that gave the API nothing ([KeptWarnings.joined]). Null when they were not read: an error, no
   * answer, or one that is not the API's.
   */
  private suspend fun warningsRead(place: Place, forceRefresh: Boolean): WarningsAnswer? = orNull {
    val answer = fetchWithFresh(vigilancesUrl(baseUrl, place), forceRefresh)
    val fetchedAtUtc = clock() / 1000
    val text = KeptWarnings.joined(answer) { knownWarnings(place) }
    WarningsAnswer(text, VigieParser.vigilances(text).copy(fetchedAtUtc = fetchedAtUtc))
  }

  /** The text of the last warnings read at [place], as its copy keeps them; null without any. */
  suspend fun knownWarnings(place: Place): String? = copies?.let { c -> onDisk { c.read(place)?.vigilances } }

  private suspend fun loadWithWeather(
    place: Place,
    spotIds: List<String>,
    forceRefresh: Boolean,
    vigilancesTask: Deferred<WarningsAnswer?>,
    onPoint: () -> Unit,
    onCore: suspend (Snapshot) -> Unit,
  ): Snapshot {
    return coroutineScope {
      val (nodeLat, nodeLon) = Geo.gridNode2(place.lat, place.lon, RAIN_GRID_DEG)
      val outlines = if (AvalancheRegions.inBoxes(nodeLat, nodeLon)) onDisk { avalancheRegions() } else null
      // Decided on the 0.01° node alone so the presence of /v1/avalanches never reveals which side of a border the place is on (ADR 0092).
      val nearBorder = outlines != null && AvalancheRegions.nodeNearBorder(outlines, nodeLat, nodeLon)
      val pointTask = async { fetchWithFresh(pointUrl(baseUrl, place), forceRefresh) to clock() / 1000 }
      // Near a massif border, `/v1/point` gives the node's massif; `/v1/avalanches?...&cell=0.01` lists every massif of the cell.
      val avalanchesTask =
        if (nearBorder) async { orNull { fetchWithFresh(avalanchesUrl(baseUrl, place), forceRefresh) } } else null
      val overviewTask =
        if (spotIds.isEmpty()) null
        else async { orNull { VigieParser.cutOverview(overviewText(fresh = forceRefresh), spotIds) } }
      val favouriteTask =
        spotIds.firstOrNull()?.let { id ->
          async { orNull { fetchWithFresh("$baseUrl/v1/activities/$id?days=3", forceRefresh) } }
        }

      val (pointText, fetchedAtUtc) = pointTask.await()
      onPoint()
      val warnings = vigilancesTask.await()
      val avalanchesText = avalanchesTask?.await()

      var prior: RawRead? = null
      var priorLoaded = false
      if (warnings == null) {
        copies?.let { c ->
          onDisk {
            prior = c.read(place)
            priorLoaded = true
          }
        }
      }
      val known = prior?.takeIf { it.vigilances != null }
      val read =
        RawRead(
          pointText,
          null,
          null,
          warnings?.text ?: known?.vigilances,
          fetchedAtUtc = fetchedAtUtc,
          avalanches = avalanchesText,
          vigilancesFetchedAtUtc =
            if (warnings != null) warnings.read.fetchedAtUtc?.takeIf { it != fetchedAtUtc }
            else known?.let { it.vigilancesFetchedAtUtc ?: it.fetchedAtUtc ?: 0L },
          vigilancesKept = known != null,
        )
      val enrichmentPending = (overviewTask != null && !overviewTask.isCompleted) || (favouriteTask != null && !favouriteTask.isCompleted)
      if (enrichmentPending) {
        val coreSnapshot = VigieParser.snapshot(place, spotIds, read, outlines).copy(spotsLoaded = spotIds.isEmpty())
        if (coreSnapshot.point.serverUtc > 0) {
          copies?.let { c ->
            onDisk {
              c.announce(place, coreSnapshot.point)
              (if (priorLoaded) prior else c.read(place)).also { p ->
                prior = p
                priorLoaded = true
                c.save(place, read.copy(overview = p?.overview, favourite = p?.favourite))
              }
            }
          }
        }
        onCore(withAnnounced(place, coreSnapshot))
      }

      val overviewText = overviewTask?.await()
      val favouriteText = favouriteTask?.await()
      if (spotIds.isNotEmpty() && (overviewText == null || favouriteText == null) && !priorLoaded) {
        copies?.let { c ->
          onDisk {
            prior = c.read(place)
            priorLoaded = true
          }
        }
      }
      val keptOverview = if (spotIds.isNotEmpty()) overviewText ?: prior?.overview else null
      val keptFavourite = if (spotIds.isNotEmpty()) favouriteText ?: prior?.favourite else null
      // An unreadable point fails the read here, before anything is kept; a point without the server's time is shown but
      // not kept. Either way the last good copy stays.
      val raw = read.copy(overview = keptOverview, favourite = keptFavourite)
      val parsedSnapshot = VigieParser.snapshot(place, spotIds, raw, outlines)
      val snapshot =
        if (spotIds.isNotEmpty() && overviewText == null) {
          parsedSnapshot.copy(
            spotsStale = parsedSnapshot.spotsStale || parsedSnapshot.spots.isNotEmpty(),
            spotsLoaded = false,
          )
        } else {
          parsedSnapshot
        }
      if (snapshot.point.serverUtc > 0) copies?.let { c ->
        onDisk { c.save(place, raw) }
        onDisk { c.announce(place, snapshot.point) }
      }
      withAnnounced(place, snapshot)
    }
  }

  private suspend fun withAnnounced(place: Place, snapshot: Snapshot): Snapshot =
    copies?.let { c -> onDisk { snapshot.copy(announced = c.announcedAt(place, snapshot.point)) } } ?: snapshot

  /** The last good read of [place] kept on the phone, with the spots followed now; null without one. */
  suspend fun saved(place: Place, spotIds: List<String>): Snapshot? {
    val c = copies ?: return null
    return onDisk {
      val (nodeLat, nodeLon) = Geo.gridNode2(place.lat, place.lon, RAIN_GRID_DEG)
      val outlines = if (AvalancheRegions.inBoxes(nodeLat, nodeLon)) avalancheRegions() else null
      c.read(place)?.takeIf { it.point != null }?.let { VigieParser.snapshot(place, spotIds, it, outlines) }?.let { it.copy(announced = c.announcedAt(place, it.point)) }
    }
  }

  /** The copy of a place no longer followed goes away. */
  suspend fun forget(place: Place) {
    copies?.let { c -> onDisk { c.forget(place) } }
  }

  /** Only the copies of [places] stay (a removal cut short, a read that ended after the place was removed). */
  suspend fun keepOnly(places: List<Place>) {
    copies?.let { c -> onDisk { c.keepOnly(places) } }
  }

  /** The phone's storage, off the screen's thread; a copy that cannot be read or kept is no reason to fail a read. */
  private suspend fun <T> onDisk(work: () -> T): T? =
    withContext(io) {
      try {
        work()
      } catch (err: Exception) {
        null
      }
    }

  /** A bonus read: its failure gives null, the cancellation of the refresh still cancels it. */
  private suspend fun <T> orNull(read: suspend () -> T): T? =
    try {
      read()
    } catch (err: CancellationException) {
      throw err
    } catch (err: Exception) {
      null
    }

  /** Every spot with coordinates, to offer the nearest ones of a place. */
  suspend fun catalogue(): List<CatalogueSpot> = VigieParser.catalogue(overviewText(fresh = false))

  /**
   * The site's place search merged with the API's ski areas (`/v1/ski/areas?q=`): at least two letters, else nothing is
   * asked. `first=fr`, the site's rule for a search in French: a place of France before its namesakes abroad (« Brest »), unless
   * one is far larger (« Londres », « Lisbonne »), and the hamlets last. Its order is kept: sorted again here, France first
   * whatever the size, the capitals came after hamlets of their name. Ski areas are a bonus read: if `/v1/ski/areas` fails, towns still work.
   */
  suspend fun searchPlaces(query: String): Pair<List<PlaceHit>, String?> {
    val q = query.trim()
    if (q.length < 2) return emptyList<PlaceHit>() to null
    return coroutineScope {
      val townsJob = async {
        VigieParser.places(fetchWithFresh("$siteUrl/data/places.json?q=${URLEncoder.encode(q, "UTF-8")}&first=fr", false))
      }
      var skiError: Exception? = null
      val skiJob = async {
        try {
          searchSkiAreas(q)
        } catch (err: CancellationException) {
          throw err
        } catch (err: Exception) {
          skiError = err
          emptyList<PlaceHit>() to null
        }
      }
      val (towns, placesCredit) = townsJob.await()
      val (areas, skiCredit) = skiJob.await()
      val skiHits = areas.filterNot { insideAWord(it.name, q) }
      val merged = mergePlaceAndSkiHits(towns, skiHits)
      // Nothing among the towns, and the areas were not looked for: that is not « nothing found ».
      if (merged.isEmpty()) skiError?.let { throw it }
      val credit =
        when {
          skiHits.isEmpty() || skiCredit.isNullOrBlank() -> placesCredit
          placesCredit.isNullOrBlank() -> skiCredit
          else -> "$placesCredit ; $skiCredit"
        }
      merged to credit
    }
  }

  /** Searches `/v1/ski/areas?q=`; retries common French numeral/word spellings (`2` ↔ `deux`, `3` ↔ `trois`) when empty. */
  private suspend fun searchSkiAreas(q: String): Pair<List<PlaceHit>, String?> {
    val first = VigieParser.skiAreaHits(fetchWithFresh(skiSearchUrl(q), false))
    if (first.first.isNotEmpty()) return first
    val alt = skiQueryVariant(q) ?: return first
    return VigieParser.skiAreaHits(fetchWithFresh(skiSearchUrl(alt), false))
  }

  private fun skiSearchUrl(q: String): String = "$baseUrl/v1/ski/areas?q=${URLEncoder.encode(q, "UTF-8")}&limit=20"

  /**
   * The town that names a point, for the place « Ici » (`/data/places.json?lat&lon` of the site, GeoNames): the point is
   * sent at two decimals, about 1 km, as everything else that leaves the phone. Null when the site names none.
   */
  suspend fun nearestPlace(lat: Double, lon: Double): PlaceHit? {
    val q = Geo.nodeQuery(lat, lon, stepDeg = RAIN_GRID_DEG)
    return VigieParser.places(fetchWithFresh("$siteUrl/data/places.json?$q", false)).first.firstOrNull()
  }

  private suspend fun overviewText(fresh: Boolean): String {
    val cached = overviewCache
    if (!fresh && cached != null && clock() - cached.first < OVERVIEW_TTL_MS) return cached.second
    val text = fetchWithFresh("$baseUrl/v1/activities/overview", fresh)
    VigieParser.overviewRoot(text)
    overviewCache = clock() to text
    return text
  }

  companion object {
    const val BASE_URL = "https://vigie.auxfilsdesidees.fr"
    /** Grid step (degrees, ~1 km) used for kept places' `/v1/point` reads (ADR 0092). */
    internal const val RAIN_GRID_DEG = 0.01

    /**
     * Builds the `/v1/point` URL for a kept place snapped to the 0.01° rain grid node with `cell=0.01`
     * (never sending the raw coordinates, never sending `forecast_grid`).
     */
    internal fun pointUrl(baseUrl: String, place: Place): String =
      "$baseUrl/v1/point?${Geo.nodeQuery(place.lat, place.lon, stepDeg = RAIN_GRID_DEG)}&cell=0.01&compact=false"

    /** Builds the `/v1/vigilances` URL snapped to the 0.01° grid node (~1 km, never sending raw coordinates). */
    internal fun vigilancesUrl(baseUrl: String, place: Place): String =
      "$baseUrl/v1/vigilances?${Geo.nodeQuery(place.lat, place.lon, stepDeg = RAIN_GRID_DEG)}&lang=fr,en"

    /** Builds the `/v1/avalanches` URL snapped to the 0.01° grid node with `cell=0.01` to receive `cell_regions`. */
    internal fun avalanchesUrl(baseUrl: String, place: Place): String =
      "$baseUrl/v1/avalanches?${Geo.nodeQuery(place.lat, place.lon, stepDeg = RAIN_GRID_DEG)}&cell=0.01"

    private const val OVERVIEW_TTL_MS = 10 * 60_000L
    private const val MAX_SKI_HITS = 4
    private const val MAJOR_TOWN_POP = 1_000L
    private val MARKS = Regex("""\p{Mn}+""")
    private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")
    private val SKI_AREA_OF = Regex("""^(domaine|station)( skiable| nordique| de ski)?( de la | de l['’]| du | des | de | d['’]| )""")
    private val WORD_2 = Regex("""\b2\b""")
    private val WORD_DEUX = Regex("""\bdeux\b""", RegexOption.IGNORE_CASE)
    private val WORD_3 = Regex("""\b3\b""")
    private val WORD_TROIS = Regex("""\btrois\b""", RegexOption.IGNORE_CASE)

    /** Alternate spelling for common French resort numerals (`Les 2 Alpes` ↔ `Les Deux Alpes`, `3 Vallées` ↔ `Trois Vallées`). */
    internal fun skiQueryVariant(query: String): String? {
      val swapped =
        when {
          WORD_2.containsMatchIn(query) -> WORD_2.replace(query, "deux")
          WORD_DEUX.containsMatchIn(query) -> WORD_DEUX.replace(query, "2")
          WORD_3.containsMatchIn(query) -> WORD_3.replace(query, "trois")
          WORD_TROIS.containsMatchIn(query) -> WORD_TROIS.replace(query, "3")
          else -> return null
        }
      return swapped.takeIf { it != query }
    }

    /**
     * Merges town hits with ski-area hits so resorts are immediately visible without burying populated towns:
     * when no ski area matched, [towns] is kept untouched; otherwise up to [MAX_SKI_HITS] ski areas follow the
     * first populated town (if any) and precede minor localities/hamlets. A town abroad gives way to the ski area of France
     * of its name: « Valberg » is the one of the Alpes-Maritimes before Vålberg, in Sweden.
     */
    internal fun mergePlaceAndSkiHits(towns: List<PlaceHit>, skiAreas: List<PlaceHit>): List<PlaceHit> {
      if (skiAreas.isEmpty()) return towns
      val topSki = skiAreas.take(MAX_SKI_HITS)
      val leadTown =
        towns.firstOrNull()?.takeIf { town ->
          (town.population ?: 0L) >= MAJOR_TOWN_POP &&
            (town.country == "FR" || topSki.none { it.country == "FR" && named(it.name, town.name) })
        }
      if (leadTown == null) return topSki + towns
      return listOf(leadTown) + topSki + towns.drop(1)
    }

    /** Whether [query] is only found inside a word of [name], never at the start of one: « Kaltenbronn » for « Bron ». */
    internal fun insideAWord(name: String, query: String): Boolean {
      val words = " " + bare(name).replace(NOT_WORD, " ")
      val asked = bare(query).replace(NOT_WORD, " ").trim()
      return asked in words && " $asked" !in words
    }

    /** Whether the ski area [area] has the name of the town [town]: « Domaine skiable Valberg », « Isola 2000 ». */
    private fun named(area: String, town: String): Boolean {
      val rest = SKI_AREA_OF.replaceFirst(bare(area), "")
      return rest.startsWith(bare(town)) && rest.getOrNull(bare(town).length)?.isLetterOrDigit() != true
    }

    /** A name without its accents nor its capitals. */
    private fun bare(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)

    internal fun withAvalancheRegions(
      baseUrl: String = BASE_URL,
      siteUrl: String = BASE_URL,
      clock: () -> Long = System::currentTimeMillis,
      copies: OfflineCopies? = null,
      avalancheRegions: () -> AvalancheRegions.Outlines?,
    ): VigieRepository = VigieRepository(baseUrl, siteUrl, clock, copies, ::httpGet, Dispatchers.IO, avalancheRegions, Unit)

    internal fun forTest(
      baseUrl: String = BASE_URL,
      siteUrl: String = BASE_URL,
      clock: () -> Long = System::currentTimeMillis,
      copies: OfflineCopies? = null,
      io: CoroutineDispatcher = Dispatchers.IO,
      avalancheRegions: () -> AvalancheRegions.Outlines? = { null },
      fetch: suspend (String, Boolean) -> String,
    ): VigieRepository = VigieRepository(baseUrl, siteUrl, clock, copies, fetch, io, avalancheRegions, Unit)

    suspend fun httpGet(url: String): String = httpGet(url, forceNetwork = false)

    suspend fun httpGet(url: String, forceNetwork: Boolean): String =
      httpGetBytes(url, "application/json", forceNetwork).toString(Charsets.UTF_8)

    /** The bytes of an answer (an image of the forecast wind), through the app's client ([Http]). */
    suspend fun httpGetBytes(url: String, accept: String = "image/png", forceNetwork: Boolean = false): ByteArray =
      Http.get(url, accept, forceNetwork)
  }
}

class ApiException(val status: Int) : Exception("HTTP $status")
