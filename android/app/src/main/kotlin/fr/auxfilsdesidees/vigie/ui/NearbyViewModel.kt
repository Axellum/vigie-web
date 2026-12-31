package fr.auxfilsdesidees.vigie.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.auxfilsdesidees.vigie.data.KeptNearby
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.Stamped
import fr.auxfilsdesidees.vigie.data.VigieParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext

/**
 * One read of the fourth tab: its value once read ([value], parsed), when it was read, whether it is being read, whether the
 * last read failed (the copy then stays). [value] stays null when the answer holds nothing to show (no bulletin here).
 */
data class NearbyRead(val value: Any? = null, val readUtc: Long = 0, val reading: Boolean = false, val failed: Boolean = false, val known: Boolean = false)

/** The value of a read, as the type the page asked it with. */
inline fun <reified T> NearbyRead?.of(): T? = this?.value as? T

/** Whether a read asked has said nothing yet: neither an answer, nor a copy, nor a failure. */
val NearbyRead?.waiting: Boolean
  get() = this == null || (!known && !failed)

/** What the pages of a place ask for around it, and what was read ([NearbyViewModel]); a page made ready before it is on show asks later ([ReadsAhead]). */
interface NearbyReads {
  val baseUrl: String
  val reads: StateFlow<Map<String, NearbyRead>>
  val kept: StateFlow<List<String>>
  val pulls: StateFlow<Int>
  val askedArea: StateFlow<String?>
  val askedBeach: StateFlow<String?>

  fun areaShown()

  fun beachShown()

  fun toggle(id: String)

  fun ask(ask: Pair<String, String>, maxAgeS: Long, parse: (String) -> Any?, pulled: Boolean = false)

  fun askEnds(a: SkiArea, maxAgeS: Long, pulled: Boolean = false)
}

/**
 * The reads of the Plages and Pistes tab, each asked only when the page shows it, as the Mer tab asks its beaches: its copy
 * on the phone first, at once, then the network when that copy is older than asked. A failed read keeps the copy and is tried
 * again [retryS] seconds later, or at once when the page is pulled down ([pulled]) or the network comes back ([networkBack]). The
 * beaches and areas kept (the star) are on the phone too ([kept]). [work] parses the answers.
 */
class NearbyViewModel(
  private val reader: NearbyReader,
  private val keptStore: KeptNearby?,
  private val clock: () -> Long = System::currentTimeMillis,
  private val work: CoroutineContext = Dispatchers.Default,
  private val retryS: List<Long> = RETRY_S,
) : ViewModel(), NearbyReads {
  private val _reads = MutableStateFlow<Map<String, NearbyRead>>(emptyMap())
  override val reads: StateFlow<Map<String, NearbyRead>> = _reads.asStateFlow()
  private val _kept = MutableStateFlow(keptStore?.load() ?: emptyList())
  override val kept: StateFlow<List<String>> = _kept.asStateFlow()
  private val jobs = mutableMapOf<String, Job>()

  /** The API the reads go to (the public one, or a local one in a debug build): the pages build their asks with it. */
  override val baseUrl: String
    get() = reader.baseUrl

  init {
    viewModelScope.launch { reader.prune() }
  }

  private val _pulls = MutableStateFlow(0)

  /** How many times a page was pulled down to be read again: each one asks again for what the page shows ([AskAgain]). */
  override val pulls: StateFlow<Int> = _pulls.asStateFlow()

  /** Counts what makes a failed read worth trying now rather than after its wait. */
  private val wakes = MutableStateFlow(0)

  private var wokenAtMs: Long? = null

  /**
   * The page was pulled down: what it shows is asked again when it is older than a minute, and a failed read waiting for its next try
   * is tried now, at most every twenty seconds, as the place itself is read again ([HomeViewModel.refresh]).
   */
  fun pulled() {
    _pulls.update { it + 1 }
    val before = wokenAtMs
    if (before != null && clock() - before < HomeViewModel.REFRESH_COOLDOWN_MS) return
    wokenAtMs = clock()
    wakes.update { it + 1 }
  }

  /** The phone has the Internet again: a failed read waiting for its next try is tried now, up to five minutes sooner. */
  fun networkBack() = wakes.update { it + 1 }

  /**
   * [read] until it says true, waiting [retryS] between two tries. A try woken before its time ([wakes], during the read or the wait)
   * does not use up a wait: a page pulled down three times while the server restarts is still tried later on its own. A page [pulled]
   * down and every new try ask the server itself: the phone's HTTP cache would give the same answer again for up to ten minutes.
   */
  private suspend fun tried(pulled: Boolean, read: suspend (again: Boolean) -> Boolean) {
    var waits = 0
    var again = pulled
    while (true) {
      val seen = wakes.value
      if (read(again) || waits == retryS.size) return
      again = true
      if (withTimeoutOrNull(retryS[waits] * 1000) { wakes.first { it != seen } } == null) waits++
    }
  }

  /**
   * Shows the read [ask] (its name and address, from [NearbyReader.Asks]): its copy, then a new read when it was read more
   * than [maxAgeS] seconds ago, a minute once the page was [pulled] down. [parse] turns the text into what the page draws, off the
   * screen's thread.
   */
  override fun ask(ask: Pair<String, String>, maxAgeS: Long, parse: (String) -> Any?, pulled: Boolean) {
    val (name, url) = ask
    if (jobs[name]?.isActive == true) return
    jobs[name] = viewModelScope.launch {
      val at = shown(name, parse)
      if (at != null && clock() / 1000 - at < ageAsked(maxAgeS, pulled)) return@launch
      // A read that fails is tried again a little later, a few times: seen on 28/11/2026, the beaches of a place asked while the
      // API restarted never came, and the tab stayed « Mer » until the app was opened again. The copy, if any, stays meanwhile.
      tried(pulled) { again ->
        set(name) { it.copy(reading = true) }
        try {
          var v: Pair<Any?, Unit>? = null
          val got = reader.read(name, url, again) { v = parsed(it, parse) ?: throw IllegalStateException("unreadable answer") }
          set(name) { NearbyRead(v?.first, got.readUtc, known = true) }
          true
        } catch (err: CancellationException) {
          set(name) { it.copy(reading = false) }
          throw err
        } catch (err: Exception) {
          set(name) { it.copy(reading = false, failed = true) }
          false
        }
      }
    }
  }

  /**
   * The weather of an area at its top and at its foot, which the Pistes page and the sheet of an area on the map draw in section:
   * one read of `/v1/points` at the two altitudes ([askHeights]) when the area has both, else the top alone ([ask]).
   */
  override fun askEnds(a: SkiArea, maxAgeS: Long, pulled: Boolean) {
    val base = baseUrl
    val top = NearbyReader.height(base, a, a.topM)
    val t = a.topM
    val f = a.footM
    if (t == null || f == null || f >= t) ask(top, maxAgeS, VigieParser::point, pulled)
    else askHeights(top, NearbyReader.height(base, a, f), t, f, NearbyReader.heights(base, a, t, f), maxAgeS, VigieParser::point, pulled)
  }

  /**
   * The top and the foot of an area ([top], [foot], from [NearbyReader.Asks.height]) asked together: their copies first, as [ask]
   * shows them, then, when either is older than [maxAgeS], one read of `/v1/points` at their altitudes ([together]). An end the
   * server could not read keeps its copy and is said failed, and the two are tried again as a failed read is. A server that does
   * not take the altitudes: each end is asked on its own ([ask], two reads of `/v1/point`), as before.
   */
  fun askHeights(
    top: Pair<String, String>,
    foot: Pair<String, String>,
    topM: Int,
    footM: Int,
    together: String,
    maxAgeS: Long,
    parse: (String) -> Any?,
    pulled: Boolean = false,
  ) {
    if (!reader.readsHeightsTogether) {
      ask(top, maxAgeS, parse, pulled)
      ask(foot, maxAgeS, parse, pulled)
      return
    }
    val names = listOf(top.first, foot.first)
    val key = names.joinToString("+")
    if (jobs[key]?.isActive == true || names.any { jobs[it]?.isActive == true }) return
    jobs[key] = viewModelScope.launch {
      val ats = names.map { shown(it, parse) }
      if (ats.all { at -> at != null && clock() / 1000 - at < ageAsked(maxAgeS, pulled) }) return@launch
      tried(pulled) { again ->
        names.forEach { n -> set(n) { it.copy(reading = true) } }
        try {
          // On [work], as the answers are parsed: the read splits two places of 72 hours and 14 days and writes them again.
          val got = withContext(work) { reader.readHeights(top, foot, topM, footM, together, again) }
          if (got == null) {
            names.forEach { n -> set(n) { it.copy(reading = false) } }
            ask(top, maxAgeS, parse, pulled)
            ask(foot, maxAgeS, parse, pulled)
            return@tried true
          }
          var both = true
          for ((name, s) in names.zip(listOf(got.first, got.second))) {
            val v = s?.let { parsed(it, parse) }
            if (s != null && v != null) set(name) { NearbyRead(v.first, s.readUtc, known = true) }
            else {
              both = false
              set(name) { it.copy(reading = false, failed = true) }
            }
          }
          both
        } catch (err: CancellationException) {
          names.forEach { n -> set(n) { it.copy(reading = false) } }
          throw err
        } catch (err: Exception) {
          names.forEach { n -> set(n) { it.copy(reading = false, failed = true) } }
          false
        }
      }
    }
  }

  /** Shows the copy of [name] kept on the phone, if there is one, and asks for nothing. */
  fun copy(name: String, parse: (String) -> Any?) {
    if (_reads.value[name]?.known != true) viewModelScope.launch { shown(name, parse) }
  }

  /** The same for the two ends of an area ([askEnds]). */
  fun copyEnds(a: SkiArea) = setOf(a.topM, a.footM).forEach { copy(NearbyReader.height(baseUrl, a, it).first, VigieParser::point) }

  /** Shows the copy of [name] kept on the phone, if not shown yet; when what is shown was read, or null when nothing is. */
  private suspend fun shown(name: String, parse: (String) -> Any?): Long? {
    _reads.value[name]?.takeIf { it.known }?.let { return it.readUtc }
    val copy = reader.saved(name) ?: return null
    val v = parsed(copy, parse) ?: return null
    // A read may have come meanwhile, for the page on show ([copy] asks beside it).
    set(name) { if (it.known) it else it.copy(value = v.first, readUtc = copy.readUtc, known = true) }
    return _reads.value[name]?.readUtc
  }

  private val _askedArea = MutableStateFlow<String?>(null)

  /** The ski area a notification of fresh snow named: the Pistes tab shows it once, then [areaShown]. */
  override val askedArea: StateFlow<String?> = _askedArea.asStateFlow()

  fun askArea(id: String) {
    _askedArea.value = id
  }

  override fun areaShown() {
    _askedArea.value = null
  }

  private val _askedBeach = MutableStateFlow<String?>(null)

  /** The beach « J'y vais ou pas ? » answered for, touched: the Plages tab shows it once, then [beachShown]. */
  override val askedBeach: StateFlow<String?> = _askedBeach.asStateFlow()

  fun askBeach(id: String) {
    _askedBeach.value = id
  }

  override fun beachShown() {
    _askedBeach.value = null
  }

  /** Keeps a beach or an area (its star), or lets it go. */
  override fun toggle(id: String) {
    val store = keptStore ?: return
    viewModelScope.launch { _kept.value = withContext(Dispatchers.IO) { store.toggle(id) } }
  }

  /** Keeps [id] in favourites if not already present (used when picking a ski area from search or map). */
  fun keep(id: String) {
    val store = keptStore ?: return
    viewModelScope.launch { _kept.value = withContext(Dispatchers.IO) { store.keep(id) } }
  }

  /** Removes [id] from favourites if present. */
  fun unkeep(id: String) {
    val store = keptStore ?: return
    viewModelScope.launch { _kept.value = withContext(Dispatchers.IO) { store.unkeep(id) } }
  }

  /** The value parsed, in a box so that an answer with nothing to show (null) still counts as read; null when it does not parse. */
  private suspend fun parsed(s: Stamped, parse: (String) -> Any?): Pair<Any?, Unit>? =
    withContext(work) {
      try {
        parse(s.text) to Unit
      } catch (err: Exception) {
        null
      }
    }

  private fun set(name: String, change: (NearbyRead) -> NearbyRead) = _reads.update { it + (name to change(it[name] ?: NearbyRead())) }

  companion object {
    /** The waits before each new try of a failed read, in seconds: a server restarting, a network coming back. Then it waits for the next ask. */
    val RETRY_S = listOf(15L, 60L, 300L)
  }
}
