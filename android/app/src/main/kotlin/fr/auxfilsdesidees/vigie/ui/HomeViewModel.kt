package fr.auxfilsdesidees.vigie.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.AuroraAlert
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.Favourites
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.GustAlert
import fr.auxfilsdesidees.vigie.data.HailAlert
import fr.auxfilsdesidees.vigie.data.Outing
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.PlaceIcon
import fr.auxfilsdesidees.vigie.data.PlacePicture
import fr.auxfilsdesidees.vigie.data.PlacesStore
import fr.auxfilsdesidees.vigie.data.RainAlert
import fr.auxfilsdesidees.vigie.data.SlotAlert
import fr.auxfilsdesidees.vigie.data.SnowAlert
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Starred
import fr.auxfilsdesidees.vigie.data.Travel
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.notify.AlertList
import fr.auxfilsdesidees.vigie.notify.AccountPlace
import fr.auxfilsdesidees.vigie.notify.PlaceChanges
import fr.auxfilsdesidees.vigie.notify.BellFailure
import fr.auxfilsdesidees.vigie.notify.BellState
import fr.auxfilsdesidees.vigie.notify.Bells
import fr.auxfilsdesidees.vigie.notify.RainSync
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface HomeState {
  data object Loading : HomeState

  /**
   * No weather to show. [warnings] are the official ones of the point [at], when they were read all the same; the page then stays while
   * the place is read again ([refreshing]), so that a red warning does not come and go.
   */
  data class Failed(val message: String, val warnings: Vigilances? = null, val at: Place? = null, val refreshing: Boolean = false) : HomeState

  /**
   * Data to show; [refreshing] while a new read runs, [error] when the last one failed (the old data stays, with its time). [failed]
   * outlives [error]: it holds while the place is read again, until a read brings something. [warningsRead]: that failure is the
   * weather's alone, the official warnings shown were read with it.
   */
  data class Ready(
    val snapshot: Snapshot,
    val refreshing: Boolean = false,
    val error: String? = null,
    val failed: Boolean = error != null,
    val warningsRead: Boolean = false,
  ) : HomeState {
    /** The last read did not bring the official warnings: those shown are the last known. */
    val warningsFailed: Boolean
      get() = failed && !warningsRead
  }
}

/**
 * The followed places and what was read for each (by [FollowedPlace.key]). No place yet = the first-launch steps.
 * [hereReadUtc] is when the position the place « Ici » has was read (null: unknown), [locating] while a new one is looked
 * for: the head of the card says how old it is ([HereAge]).
 */
data class AppState(
  val choices: Choices,
  val states: Map<String, HomeState> = emptyMap(),
  val hereReadUtc: Long? = null,
  val locating: Boolean = false,
  /** The copies the phone keeps of places never shown yet, for their pages made ready ([HomeViewModel.readCopy]); nothing else shows them. */
  val copies: Map<FollowedPlace, HomeState.Ready> = emptyMap(),
) {
  val firstLaunch: Boolean
    get() = choices.places.isEmpty()

  fun stateOf(place: FollowedPlace): HomeState = states[place.key] ?: HomeState.Loading

  /** What the page of [place] shows: its copy while nothing was read of it. */
  fun pageOf(place: FollowedPlace): HomeState = states[place.key] ?: copies[place] ?: HomeState.Loading
}

sealed interface CatalogueState {
  data object Idle : CatalogueState

  data object Loading : CatalogueState

  data class Failed(val message: String) : CatalogueState

  data class Ready(val spots: List<CatalogueSpot>) : CatalogueState
}

/** The place search: [done] once an answer came for [query] (an empty [hits] then means « nothing found »). */
data class SearchState(
  val query: String = "",
  val hits: List<PlaceHit> = emptyList(),
  val busy: Boolean = false,
  val done: Boolean = false,
  val error: String? = null,
)

/** What a test notification gave, for the page of the places. */
sealed interface TestNote {
  data object Sent : TestNote

  /** The server knew the phone but could not send (Firebase refused): tried again later. */
  data object NotSent : TestNote

  /** The server no longer knew the phone: the bells are sent again. */
  data object Forgotten : TestNote

  data class Failed(val message: String) : TestNote
}

/**
 * The bells seen from the page of the places, and the rain alerts from « Mes alertes »: [state] after the last sync (null
 * before the first one); [alerts], the server's rules and what they told, as last read; [rainError], why the rain alerts
 * could not be told or read.
 */
data class BellsUi(
  val state: BellState? = null,
  val busy: Boolean = false,
  val testing: Boolean = false,
  val test: TestNote? = null,
  /** Whether the alerts are being asked ([HomeViewModel.openAlerts]); the server may keep none of this phone: [alerts] then stays null. */
  val reading: Boolean = false,
  val alerts: AlertList? = null,
  val rainError: String? = null,
)

/** The bells' server seen from the view model: [fr.auxfilsdesidees.vigie.notify.PhoneBells] in the app, a fake in the tests. */
class BellLink(
  val sync: suspend () -> BellState,
  val test: suspend () -> Result<Int?>,
  val alerts: suspend () -> Result<AlertList?> = { Result.success(null) },
  /** [sync] after a failure, leaving the tries of the background at their own pace. */
  val again: suspend () -> BellState = sync,
) {
  companion object {
    val NONE = BellLink({ BellState.Off }, { Result.success(null) })
  }
}

/**
 * The app's state, shared by the tabs, the settings page and the first-launch steps. The choices are saved on the phone
 * at every change; each place is read on its own, when it is first shown and on « pull to refresh ».
 *
 * [onChange] runs after a new read is kept and after a place is removed: the home-screen widgets show the same data.
 * [bellLink] tells the site's server which places have a bell, after each change of a bell. [phone] gives the phone's
 * position and its time (null without the permission or without a position): the place « Ici » goes there at each
 * [followPhone].
 */
class HomeViewModel(
  private val repository: VigieRepository,
  private val store: PlacesStore,
  private val onChange: suspend () -> Unit = {},
  private val bellLink: BellLink = BellLink.NONE,
  private val phone: suspend () -> PhoneFix? = { null },
  private val clock: () -> Long = System::currentTimeMillis,
  private val initialForceRefresh: Boolean = false,
  private val describeError: (Exception) -> String = Companion::describe,
  private val onPlaceRemoved: (String) -> Unit = {},
  private val onPlacesMoved: (Map<String, String>) -> Unit = {},
) : ViewModel() {
  private val _app = MutableStateFlow(AppState(store.load(), hereReadUtc = store.hereReadUtc()))
  val app: StateFlow<AppState> = _app.asStateFlow()

  private val _catalogue = MutableStateFlow<CatalogueState>(CatalogueState.Idle)
  val catalogue: StateFlow<CatalogueState> = _catalogue.asStateFlow()

  private val _search = MutableStateFlow(SearchState())
  val search: StateFlow<SearchState> = _search.asStateFlow()

  private val _bells = MutableStateFlow(BellsUi())
  val bells: StateFlow<BellsUi> = _bells.asStateFlow()

  private val jobs = mutableMapOf<String, Job>()
  private val readAtMs = mutableMapOf<String, Long>()
  private val startedAtMs = mutableMapOf<String, Long>()
  private val lastForcedAtMs = mutableMapOf<String, Long>()

  /** The reads of a place that failed in a row. */
  private val failures = mutableMapOf<String, Int>()
  private val activeForced = mutableSetOf<String>()
  private var searchJob: Job? = null
  private var hereJob: Job? = null
  private var lastFollowAtMs: Long? = null

  /** When the position picked by « Utiliser ma position » was read, until its place is added ([located]). */
  private var pickedFixUtc: Long? = null

  /** One talk with the bells' server at a time, in the order asked: the last change is the one the server keeps. */
  private val bellTalk = Mutex()
  private var syncsWaiting = 0

  /** When the server was last told the bells, or could not be. */
  private var bellsToldMs = 0L

  init {
    _app.value.choices.currentPlace?.let { load(it, forceRefresh = initialForceRefresh) }
    viewModelScope.launch { repository.keepOnly(_app.value.choices.places.map { it.place }) }
  }

  // ---------------------------------------------------------------------------------------------------- reading places

  /** Current phone UTC seconds from [clock]. */
  fun nowUtc(): Long = clock() / 1000

  /** Show the place at [index] (the Accueil's pages, the settings' list); read it if it was never read, or not for [RAIN_REFRESH_MS]. */
  fun select(index: Int) {
    val choices = _app.value.choices
    if (index != choices.current) save(choices.select(index))
    _app.value.choices.currentPlace?.let { if (it.key !in _app.value.states) load(it) else if (clock() - (startedAtMs[it.key] ?: 0L) >= RAIN_REFRESH_MS) load(it) }
  }

  /** The page of [place] is made ready beside the one on show: its copy on the phone is read, and nothing is asked of the server before it is [select]ed. */
  fun readCopy(place: FollowedPlace) {
    if (place.key in _app.value.states || place in _app.value.copies) return
    viewModelScope.launch {
      val kept = repository.saved(place.place, place.spots) ?: return@launch
      _app.update { app -> app.copy(copies = app.copies.filterKeys { it in app.choices.places } + (place to HomeState.Ready(kept, refreshing = true))) }
    }
  }

  /**
   * Show the followed place of this [key] (a widget or notification touched); when it is no longer followed, only
   * read the place shown again if it is old.
   * When [refresh] is true, reload the place even if it is already in [AppState.states], skipping only an active
   * cold-start load started within [COLD_START_GRACE_MS].
   */
  fun show(key: String, refresh: Boolean = false) {
    val index = _app.value.choices.places.indexOfFirst { it.key == key }
    if (index < 0) return refreshIfStale()
    val choices = _app.value.choices
    if (index != choices.current) save(choices.select(index))
    val place = _app.value.choices.currentPlace ?: return
    if (place.key !in _app.value.states) {
      load(place, forceRefresh = refresh)
    } else if (refresh) {
      val active = jobs[place.key]?.isActive == true
      val started = startedAtMs[place.key]
      if (active && started != null && clock() - started < COLD_START_GRACE_MS) return
      load(place, forceRefresh = true)
    } else {
      // A widget touched while the app is still in memory: the read of the return to the app ([refreshIfStale]) leaves it to
      // this one, and without it the page stayed on the copy of the last visit.
      refreshIfStale()
    }
  }

  /**
   * Called every [TICK_MS] while the app is in front: the current place is read again every [RAIN_REFRESH_MS] ([refreshForRain]),
   * counted from its last read and not from the return to the app, and sooner after a read that failed: one, two, then four
   * minutes later, so that a server that refuses is not asked in a row.
   */
  fun tick() {
    val key = _app.value.choices.currentPlace?.key ?: return
    if (jobs[key]?.isActive == true) return
    val askedAt = startedAtMs[key]
    val wait = failures[key]?.let { minOf(RAIN_REFRESH_MS, TICK_MS shl minOf(it - 1, 3)) } ?: RAIN_REFRESH_MS
    if (askedAt == null || clock() - askedAt >= wait - RAIN_REFRESH_SLACK_MS) refreshForRain(wait)
  }

  /**
   * The phone has the Internet again, the app in front: a place whose last read failed is read now, « Pas de réponse du serveur »
   * stayed up to five minutes more ([tick]). A place read well keeps its pace.
   */
  fun networkBack() {
    retellBells()
    val place = _app.value.choices.currentPlace ?: return
    if (failures[place.key] != null && jobs[place.key]?.isActive != true) load(place, forceRefresh = true)
  }

  /**
   * Reload the current place for fresh 5-minute rain while the app is open in the foreground. The screen calls it every
   * [intervalMs]; it reads unless a read of the place was asked less than that ago (the screen just came back, or was pulled
   * down). Counted from when the read was asked, with [RAIN_REFRESH_SLACK_MS] of slack: a read ends a moment after the call
   * that asked it, so counted from its end every other call found it a moment too young and the rain was read every 10 minutes.
   *
   * It is the whole read of the place, not `/v1/point` alone: the official warnings follow within the same 5 minutes, and the
   * hour of the read stays the hour of everything shown. That is 2 requests a call for a place without spots (the point and
   * the warnings) and 4 with spots (the spots and the hours of the favourite as well): 24 or 48 an hour while the app stays
   * open, counted by `RainRefreshFreshnessTest`.
   *
   * The phone is followed at the same pace: with the app open in a car, « Ici » stayed the place of the departure.
   */
  fun refreshForRain(intervalMs: Long = RAIN_REFRESH_MS) {
    followPhone()
    retellBells()
    val place = _app.value.choices.currentPlace ?: return
    val key = place.key
    if (jobs[key]?.isActive == true) return
    val askedAt = startedAtMs[key]
    if (askedAt == null || clock() - askedAt >= intervalMs - RAIN_REFRESH_SLACK_MS) {
      load(place, forceRefresh = true)
    }
  }

  /** Reload the current place on resume when its state is missing, errored, or older than [maxAgeMs]. */
  fun refreshIfStale(maxAgeMs: Long = STALE_AFTER_MS) {
    val place = _app.value.choices.currentPlace ?: return
    val key = place.key
    // A read cut by a long sleep may never answer, and its time limit does not count the sleep: past its limit it is asked again.
    if (jobs[key]?.isActive == true && clock() - (startedAtMs[key] ?: 0L) < READ_LOST_MS) return
    val state = _app.value.states[key]
    val readAt = readAtMs[key]
    if (state !is HomeState.Ready || state.error != null || readAt == null || clock() - readAt >= maxAgeMs) {
      load(place)
    }
  }

  /** « Pull to refresh » and « Réessayer »: the place shown is read again, and « Ici » goes where the phone is. */
  fun refresh() {
    followPhone()
    val place = _app.value.choices.currentPlace ?: return
    val key = place.key
    val current = _app.value.states[key]
    val hasError = current !is HomeState.Ready || current.error != null
    val lastForced = lastForcedAtMs[key]
    val force = hasError || lastForced == null || clock() - lastForced >= REFRESH_COOLDOWN_MS
    if (jobs[key]?.isActive == true && (!force || key in activeForced)) return
    load(place, forceRefresh = force)
  }

  private fun load(place: FollowedPlace, forceRefresh: Boolean = false) {
    val key = place.key
    val shown = _app.value.states[key] as? HomeState.Ready
    val previous = shown?.snapshot
    val alone = (_app.value.states[key] as? HomeState.Failed)?.takeIf { it.warnings != null && it.at?.pointKey == place.place.pointKey }
    jobs[key]?.cancel()
    startedAtMs[key] = clock()
    if (forceRefresh) activeForced += key else activeForced -= key
    setState(key, shown?.copy(refreshing = true, error = null) ?: alone?.copy(refreshing = true) ?: _app.value.copies[place] ?: HomeState.Loading)
    jobs[key] =
      viewModelScope.launch {
        // The widgets show the point and the warnings only: once drawn from the first stage, the spots and the
        // favourite of the second change nothing on them, and they are not drawn again (each drawing holds tens of MB
        // of pictures for a while; the second stage may also end 20 s later, when one of its reads times out).
        var told = false
        try {
          // The last good read kept on the phone shows at once while the network answers, and stays when it does not.
          val kept =
            previous
              ?: repository.saved(place.place, place.spots)?.also {
                setState(key, HomeState.Ready(it, refreshing = true).namedNow(key))
              }
          var warnings: Vigilances? = null
          val next =
            try {
              val finalSnap =
                repository.loadProgressive(
                  place.place,
                  place.spots,
                  forceRefresh,
                  onWarnings = {
                    warnings = it
                    // The weather may be awaited for long, or not come: what they change on the page does not wait for it.
                    if (kept != null && kept.place.pointKey == place.place.pointKey && it.items != kept.vigilances?.items)
                      setState(key, HomeState.Ready(kept.copy(vigilances = it), refreshing = true, failed = shown?.failed == true, warningsRead = true).namedNow(key))
                  },
                ) { core ->
                  val merged = mergeEnrichment(core, kept, place.spots, markFallbackStale = false)
                  val coreState = HomeState.Ready(merged, refreshing = false, error = null).namedNow(key)
                  setState(key, coreState)
                  readAtMs[key] = clock()
                  if (forceRefresh) lastForcedAtMs[key] = clock()
                  if (key == FollowedPlace.HERE_KEY) keepOffset((coreState as HomeState.Ready).snapshot)
                  tell()
                  told = true
                }
              val mergedFinal = mergeEnrichment(finalSnap, kept, place.spots, markFallbackStale = true)
              HomeState.Ready(mergedFinal, refreshing = false, error = null)
            } catch (err: CancellationException) {
              throw err
            } catch (err: Exception) {
              withoutWeather(place.place, kept, warnings, alone?.warnings, errorMessage(err))
            }
          setState(key, next.namedNow(key))
          if (next.isFresh()) failures -= key else failures[key] = (failures[key] ?: 0) + 1
          if (next.isFresh()) {
            readAtMs[key] = clock()
            if (forceRefresh) lastForcedAtMs[key] = clock()
            if (key == FollowedPlace.HERE_KEY) keepOffset((next as HomeState.Ready).snapshot)
            if (!told) tell()
          } else if (warnings != null) {
            // The copy has the new warnings, still with the weather of before.
            tell()
          }
        } finally {
          if (jobs[key]?.isActive != true || jobs[key] === currentCoroutineContext()[Job]) activeForced -= key
        }
      }
  }

  /**
   * The page of [place] once its weather could not be read: the one of before ([kept]) with the [warnings] read all the same, if any.
   * « Ici » that moved may still show the point it left: the warnings of the new one are not put beside that weather, the page then
   * says the failure and them alone, as without any weather. There, with none read this time, those [known] are the last known.
   */
  private fun withoutWeather(place: Place, kept: Snapshot?, warnings: Vigilances?, known: Vigilances?, message: String): HomeState =
    when {
      kept != null && warnings == null -> HomeState.Ready(kept, error = message)
      kept != null && kept.place.pointKey == place.pointKey -> HomeState.Ready(kept.copy(vigilances = warnings), error = message, warningsRead = true)
      else -> HomeState.Failed(message, warnings ?: known?.lastKnown(), place)
    }

  private fun mergeEnrichment(
    snap: Snapshot,
    kept: Snapshot?,
    spotIds: List<String>,
    markFallbackStale: Boolean,
  ): Snapshot {
    if (kept == null || spotIds.isEmpty()) return snap
    val keepSpots = !snap.spotsLoaded
    val spots =
      if (keepSpots) {
        val byId = kept.spots.associateBy { it.id }
        spotIds.mapNotNull(byId::get)
      } else {
        snap.spots
      }
    val spotsStale =
      if (keepSpots && spots.isNotEmpty()) (if (markFallbackStale) true else kept.spotsStale)
      else snap.spotsStale
    val favourite = snap.favourite ?: kept.favourite?.takeIf { it.id == spotIds.firstOrNull() }
    return snap.copy(spots = spots, spotsStale = spotsStale, favourite = favourite)
  }

  private fun HomeState.isFresh(): Boolean = this is HomeState.Ready && error == null

  /** The offset read at the point of « Ici » goes with its journey: the card « Bienvenue » says the time of the place left. */
  private fun keepOffset(read: Snapshot) {
    val choices = _app.value.choices
    val travel = choices.travel.read(read.place.lat, read.place.lon, read.point.utcOffsetS)
    if (travel != choices.travel) save(choices.copy(travel = travel))
  }

  private fun Snapshot.named(place: Place): Snapshot = if (this.place == place) this else copy(place = place)

  /**
   * A read started before its place got its town (« Ici », named by the site while its weather was read) takes the name
   * the place has now, when the point is the same; without this the page said « Ici » alone until the next opening.
   */
  private fun HomeState.namedNow(key: String): HomeState {
    if (this !is HomeState.Ready) return this
    val now = _app.value.choices.places.firstOrNull { it.key == key }?.place ?: return this
    if (now.lat != snapshot.place.lat || now.lon != snapshot.place.lon) return this
    return copy(snapshot = snapshot.named(now))
  }

  /** The widgets redraw; their failure never reaches the app's screens. */
  private suspend fun tell() {
    try {
      onChange()
    } catch (err: CancellationException) {
      throw err
    } catch (_: Exception) {}
  }

  private fun setState(key: String, state: HomeState) {
    _app.update { app -> if (app.choices.places.none { it.key == key }) app else app.copy(states = app.states + (key to state)) }
  }

  private fun save(choices: Choices) {
    store.save(choices)
    _app.update { it.copy(choices = choices) }
  }

  // ------------------------------------------------------------------------------------------------- changing choices

  /**
   * Follow a new place with [spots] and show it; false when a place at the same point is already followed. The phone's
   * position ([Place.here]) is the place « Ici »: the first time it is added, after that the one there is moved and
   * shown; its town is asked to the site.
   */
  fun addPlace(place: Place, spots: List<String>): Boolean {
    val choices = _app.value.choices
    if (place.here) {
      val before = choices.herePlace
      val catalogue = (_catalogue.value as? CatalogueState.Ready)?.spots
      val next = choices.useHere(place, spots, catalogue)
      save(next)
      dated(pickedFixUtc)
      pickedFixUtc = null
      if (before != null && far(before.place, place)) {
        readAtMs.remove(FollowedPlace.HERE_KEY)
        startedAtMs.remove(FollowedPlace.HERE_KEY)
        lastForcedAtMs.remove(FollowedPlace.HERE_KEY)
        activeForced.remove(FollowedPlace.HERE_KEY)
        _app.update { it.copy(states = it.states - FollowedPlace.HERE_KEY) }
      }
      next.herePlace?.let(::load)
      lastFollowAtMs = clock()
      hereJob?.cancel()
      hereJob = viewModelScope.launch { moveHere(place.lat, place.lon) }
      viewModelScope.launch { repository.keepOnly(next.places.map { it.place }) }
      if (before?.told == true) syncBells()
      return true
    }
    val next = choices.add(FollowedPlace(place, spots)) ?: return false
    save(next)
    next.currentPlace?.let(::load)
    return true
  }

  /** « Utiliser ma position » found the phone, at a position of [atUtc]: the date of « Ici » once it is added ([addPlace]). */
  fun located(atUtc: Long) {
    pickedFixUtc = atUtc
  }

  /** The places as last saved: what a sync compares, even when another window of the app changed them. */
  fun savedPlaces(): List<FollowedPlace> = store.load().places

  /** The photos they have ([PlacesStore.photos]). */
  fun savedPhotos(): Set<String>? = store.photos()

  /**
   * What a sync with the Vigie account changed: new names, moved and new places, then removals, without touching « Ici » or
   * the local alerts of the places that stay. A new or moved place gets the spots near it, as one added by hand. Nothing
   * changes when the person signed out ([stillSignedIn]) while the spots were read.
   */
  suspend fun applyAccountPlaces(changes: PlaceChanges, stillSignedIn: () -> Boolean) {
    val catalogue =
      (_catalogue.value as? CatalogueState.Ready)?.spots
        ?: if (changes.add.isEmpty() && changes.move.isEmpty()) null else bonus { repository.catalogue() }
    if (!stillSignedIn()) return
    fun spotsAt(rp: AccountPlace) = catalogue?.let { Geo.suggested(it, rp.lat, rp.lon) }.orEmpty()
    // Start from what is saved: this window may be behind another one.
    val stored = store.load()
    if (stored != _app.value.choices) _app.update { it.copy(choices = stored) }
    val before = _app.value.choices
    var next = before
    fun change(key: String, to: (FollowedPlace) -> FollowedPlace) {
      next = next.copy(places = next.places.map { if (it.key == key && !it.place.here) to(it) else it })
    }
    // Not through `mark`: the site's names may be longer than the ones typed here.
    changes.rename.forEach { (key, name) -> change(key) { it.copy(place = it.place.copy(name = name.take(60))) } }
    // Removals and moves in one pass: a place may take the point of one that goes, and two places may swap theirs.
    val shownKey = next.currentPlace?.key
    var dropped = next.places.filter { !it.place.here && it.key in changes.remove }
    // The app keeps at least one place.
    if (dropped.size == next.places.size && changes.add.isEmpty()) dropped = dropped.drop(1)
    val kept =
      next.places
        .filterNot { it in dropped }
        .map { f ->
          val rp = changes.move[f.key]?.takeIf { !f.place.here } ?: return@map f
          movedSpots(f.copy(place = Place(rp.name.take(60), rp.lat, rp.lon)), catalogue)
        }
    val shownAt = kept.indexOfFirst { it.key == shownKey }.takeIf { it >= 0 } ?: next.current
    next = next.copy(places = kept, current = shownAt.coerceIn(0, (kept.size - 1).coerceAtLeast(0)))
    changes.add.forEach { rp ->
      val place = Place(rp.name.take(60), rp.lat, rp.lon)
      if (next.places.any { it.key == place.pointKey }) return@forEach
      val added = FollowedPlace(place, spotsAt(rp))
      // The account's home is the phone's, first of the list, unless the phone has one.
      next =
        if (rp.kind == "home" && next.places.none { it.home }) {
          next.copy(places = listOf(added.copy(icon = PlaceIcon.Home)) + next.places, current = if (next.places.isEmpty()) 0 else next.current + 1)
        } else {
          next.copy(places = next.places + added)
        }
    }
    if (next == before) return
    val moved = changes.move.filterKeys { key -> before.places.any { it.key == key && !it.place.here } }
    if (moved.isNotEmpty()) onPlacesMoved(moved.mapValues { (_, to) -> Place(to.name, to.lat, to.lon).pointKey })
    // A place gone or moved is read afresh, whatever took its point.
    val stale = dropped.map { it.key }.toSet() + changes.move.keys + changes.move.values.map { Place(it.name, it.lat, it.lon).pointKey }
    stale.forEach { key ->
      jobs.remove(key)?.cancel()
      readAtMs.remove(key)
      startedAtMs.remove(key)
      lastForcedAtMs.remove(key)
      activeForced.remove(key)
    }
    save(next)
    _app.update { app -> app.copy(states = (app.states - stale).filterKeys { key -> next.places.any { it.key == key } }) }
    dropped.forEach { repository.forget(it.place) }
    changes.rename.keys.forEach { key -> _app.value.states[key]?.let { setState(key, it.namedNow(key)) } }
    next.places.forEach { f -> if (f.key !in _app.value.states) load(f) }
    repository.keepOnly(next.places.map { it.place })
    tell()
    if (dropped.any { it.told } || (changes.move.isNotEmpty() && next.places.any { it.told })) syncBells()
  }

  /** The spots of a place that moved: those still near it stay, else the nearest ones; unchanged without the catalogue. */
  private fun movedSpots(f: FollowedPlace, catalogue: List<CatalogueSpot>?): FollowedPlace {
    if (catalogue == null) return f
    val where = catalogue.associateBy { it.id }
    val all = (f.spots + f.parked).distinct()
    val near = all.filter { id -> where[id]?.let { Geo.km(f.place.lat, f.place.lon, it.lat, it.lon) <= Geo.SUGGEST_KM } == true }
    val spots = near.ifEmpty { Geo.suggested(catalogue, f.place.lat, f.place.lon) }
    return f.copy(spots = spots, parked = all.filter { it !in spots })
  }

  // ------------------------------------------------------------------------------------------- the place « Ici »

  /**
   * The app comes to the front, or is there since 5 minutes, or its page is pulled down: the place « Ici » goes where the
   * phone is now, rounded to about 1 km, and takes the name of the nearest town. Nothing without a place « Ici », without the
   * permission (it is asked only when « Utiliser ma position » is touched) or without a position; at most once a minute once
   * the phone gave one, and never in the background. A position older than the one « Ici » has is not taken: with the location off, the last one the
   * system knows may be hours old.
   */
  fun followPhone() {
    if (_app.value.choices.herePlace == null || hereJob?.isActive == true) return
    val last = lastFollowAtMs
    // A clock put back leaves `last` ahead of it: that says nothing of when the position was read.
    if (last != null && clock() - last in 0 until FOLLOW_COOLDOWN_MS) return
    hereJob =
      viewModelScope.launch {
        val at =
          try {
            _app.update { it.copy(locating = true) }
            bonus { phone() }
          } finally {
            _app.update { it.copy(locating = false) }
          } ?: return@launch
        lastFollowAtMs = clock()
        val known = _app.value.hereReadUtc
        if (known != null && known <= nowUtc() && at.atUtc < known) return@launch
        moveHere(Geo.roundKm(at.lat), Geo.roundKm(at.lon), at.atUtc)
      }
  }

  /** The position « Ici » has was read at [utc] (null: unknown). */
  private fun dated(utc: Long?) {
    if (utc == _app.value.hereReadUtc) return
    store.saveHereRead(utc)
    _app.update { it.copy(hereReadUtc = utc) }
  }

  /**
   * The place « Ici » at the phone's point [phoneLat], [phoneLon] (rounded already), or where it is when that point is
   * within [SAME_PLACE_KM] of it: named by the site's nearest town, its spots following it ([Choices.moveHere]), read
   * again. A point that did not change only asks again for a town it does not have yet, or for the territory of its
   * journeys ([Travel]) when it has none (the first opening after an update). The territory of the town may begin or end
   * a journey ([Travel.arrive]): the card of the Accueil then shows. [atUtc] is when the position was read, null when « Ici »
   * has its date already ([addPlace]); it is kept with the point it dates, never before it.
   */
  private suspend fun moveHere(phoneLat: Double, phoneLon: Double, atUtc: Long? = null) {
    val before = _app.value.choices.herePlace ?: return
    // The position the app may read is approximate: steps of about 2 km, which the system shifts now and then. Without
    // this, « Ici » could go back and forth between two points about 2 km apart from one opening to the next, read again
    // and its widgets drawn again each time.
    val near = Geo.km(before.place.lat, before.place.lon, phoneLat, phoneLon) <= SAME_PLACE_KM
    val lat = if (near) before.place.lat else phoneLat
    val lon = if (near) before.place.lon else phoneLon
    val moved = abs(before.place.lat - lat) > SAME_POINT || abs(before.place.lon - lon) > SAME_POINT
    if (!moved && atUtc != null) {
      val wasOld = _app.value.hereReadUtc?.let { HereAge.old(it, nowUtc()) } != false
      dated(atUtc)
      // The widgets said the hour of the old position: they are drawn again without it.
      if (wasOld) tell()
    }
    if (!moved && before.place.name.isNotBlank() && _app.value.choices.travel.last != null) return
    val town = bonus { repository.nearestPlace(lat, lon) }
    val name = town?.name ?: if (moved) "" else before.place.name
    val region =
      if (town != null) Words.placeWhere(town.region, town.country).ifEmpty { null } else if (moved) null else before.place.region
    val catalogue = if (moved) bonus { repository.catalogue() } else null
    val choices = _app.value.choices
    val placed = choices.moveHere(Place(name, lat, lon, region, here = true), catalogue)
    val here = placed.herePlace ?: return
    // The page of « Ici » read at this point already gives its clock to the journey (the first naming after an update).
    val shown = (_app.value.states[FollowedPlace.HERE_KEY] as? HomeState.Ready)?.snapshot
    val travel =
      choices.travel.arrive(town?.let { Words.territory(it.region, it.country) }, here.place, here.bell).let { t ->
        if (shown != null) t.read(shown.place.lat, shown.place.lon, shown.point.utcOffsetS) else t
      }
    val next = placed.copy(travel = travel)
    if (next == choices) return
    save(next)
    if (moved && atUtc != null) dated(atUtc)
    if (placed.places == choices.places) return
    if (moved) {
      // Far away, the old page would show another sky under the new name: it waits for the new read instead.
      if (far(before.place, here.place)) {
        readAtMs.remove(FollowedPlace.HERE_KEY)
        startedAtMs.remove(FollowedPlace.HERE_KEY)
        lastForcedAtMs.remove(FollowedPlace.HERE_KEY)
        activeForced.remove(FollowedPlace.HERE_KEY)
        _app.update { it.copy(states = it.states - FollowedPlace.HERE_KEY) }
      }
      load(here)
      repository.keepOnly(next.places.map { it.place })
    } else {
      // Only the town is new: the page takes the name, the weather stays.
      _app.update { app ->
        val state = app.states[FollowedPlace.HERE_KEY]
        if (state is HomeState.Ready) app.copy(states = app.states + (FollowedPlace.HERE_KEY to state.copy(snapshot = state.snapshot.named(here.place)))) else app
      }
      tell()
    }
    // The server names the place of a bell and keeps its point: it learns the new ones.
    if (here.bell != null) syncBells()
  }

  private fun far(a: Place, b: Place): Boolean = Geo.km(a.lat, a.lon, b.lat, b.lon) > KEEP_SHOWN_KM

  /** A read that may fail without harm: null then; the cancellation still cancels. */
  private suspend fun <T> bonus(read: suspend () -> T?): T? =
    try {
      read()
    } catch (err: CancellationException) {
      throw err
    } catch (_: Exception) {
      null
    }

  /** A place the person takes away: the account learns it at the next sync. */
  fun removePlace(index: Int) {
    val gone = _app.value.choices.places.getOrNull(index) ?: return
    if (!gone.place.here) onPlaceRemoved(gone.key)
    dropPlace(index)
  }

  private fun dropPlace(index: Int) {
    val choices = _app.value.choices
    val gone = choices.places.getOrNull(index) ?: return
    jobs.remove(gone.key)?.cancel()
    readAtMs.remove(gone.key)
    startedAtMs.remove(gone.key)
    lastForcedAtMs.remove(gone.key)
    activeForced.remove(gone.key)
    val next = choices.remove(index)
    save(next)
    _app.update { it.copy(states = it.states - gone.key) }
    viewModelScope.launch {
      repository.forget(gone.place)
      tell()
    }
    next.currentPlace?.let { if (it.key !in _app.value.states) load(it) }
    if (gone.told) syncBells()
  }

  fun follow(spot: String) = changeSpots { c, i -> c.follow(i, spot) }

  fun unfollow(spot: String) = changeSpots { c, i -> c.unfollow(i, spot) }

  /** The followed places in another order (the settings). */
  fun movePlace(from: Int, to: Int) {
    val next = _app.value.choices.move(from, to)
    if (next != _app.value.choices) save(next)
  }

  /** The spots of the place shown in another order: the first is the one drawn with the hours. */
  fun moveSpot(from: Int, to: Int) = changeSpots { c, i -> c.moveSpot(i, from, to) }

  fun star(spot: String) = changeSpots { c, i -> c.star(i, spot) }

  // ------------------------------------------------------------------------------------------ the star of the sea map

  /**
   * The star of the sea map on [spot] ([Favourites.starSpot]): it joins the nearest followed place within 60 km, else it
   * comes with its town, named by the site (`/data/places.json?lat&lon`, as « Ici »), which becomes a followed place. The
   * shown place stays. The place concerned is read again (the Mer tab names its spots from that read) and the widgets
   * redraw. Null when the spot is followed already.
   */
  suspend fun starSpot(spot: CatalogueSpot): Starred? {
    val before = _app.value.choices
    if (spot.id in Favourites.spots(before)) return null
    val town =
      if (Favourites.nearestPlace(before, spot.lat, spot.lon) >= 0) null
      else bonus { repository.nearestPlace(spot.lat, spot.lon) }?.let { Place(it.name, it.lat, it.lon, Words.placeWhere(it.region, it.country).ifEmpty { null }) }
    // Read again after the town: a star given meanwhile is seen.
    val (next, starred) = Favourites.starSpot(_app.value.choices, spot, town) ?: return null
    afterStar(next, starred.place)
    return starred
  }

  /** The star of the sea map on a town: followed alone ([Favourites.starTown]); null when a place there is followed already. */
  fun starTown(place: Place): Starred? {
    val (next, starred) = Favourites.starTown(_app.value.choices, place) ?: return null
    afterStar(next, starred.place)
    return starred
  }

  /**
   * « Garder ce lieu » on a point of the map: followed alone under its name, with its [icon], and shown; « Annuler » takes
   * it away ([undoStar]). Null when a place at that point is followed already.
   */
  fun keepPlace(place: Place, icon: PlaceIcon): Starred? = kept(_app.value.choices.keep(place, icon, clock() / 1000))

  /** « Enregistrer l'endroit où je suis »: a place that stays where the phone was, with the [spots] near it; false when one is there already. */
  fun keepWhereIAm(place: Place, icon: PlaceIcon, spots: List<String>): Boolean = kept(_app.value.choices.keep(place, icon, null, spots)) != null

  private fun kept(next: Choices?): Starred? {
    if (next == null) return null
    val kept = next.currentPlace ?: return null
    afterStar(next, kept.key)
    return Starred.Town(kept.key, kept.place.label)
  }

  /** « Nom et icône » of a followed place ([Choices.mark]): the house makes it « ma maison », first of the list. */
  fun markPlace(key: String, name: String, icon: PlaceIcon) {
    val choices = _app.value.choices
    val next = choices.mark(key, name, icon)
    if (next == choices) return
    save(next)
    // The new name is the one of its page at once, and of its widgets.
    _app.value.states[key]?.let { setState(key, it.namedNow(key)) }
    viewModelScope.launch { tell() }
  }

  /** « Image » of a followed place ([Choices.picture]); null, the landscape the app finds. Neither the widgets nor the server show it: they are told nothing. */
  fun choosePicture(key: String, picture: PlacePicture?) {
    val next = _app.value.choices.picture(key, picture)
    if (next != _app.value.choices) save(next)
  }

  /** The town nearest to a point (the site's, as for « Ici »): what a point picked on the map is « près de »; null when none. */
  suspend fun nearTown(lat: Double, lon: Double): PlaceHit? = bonus { repository.nearestPlace(lat, lon) }

  /**
   * What a star taken away on the map changed, for its « Annuler »: the choices before and after, and the place to read
   * again when they come back.
   */
  class Unstarred(val before: Choices, val after: Choices, val place: String)

  /** The star taken away from a spot on the map: as its cross in « Plages et spots », wherever it is followed. */
  fun unstarSpot(spotId: String): Unstarred? {
    val choices = _app.value.choices
    val holder = choices.places.firstOrNull { spotId in it.spots || spotId in it.parked } ?: return null
    val next = Favourites.unstarSpot(choices, spotId)
    save(next)
    next.places.firstOrNull { it.key == holder.key }?.let(::load)
    return Unstarred(choices, next, holder.key)
  }

  /** The star taken away from a town on the map: the place is no longer followed, its spots with it, as its cross in « Lieux ». */
  fun unstarTown(key: String): Unstarred? {
    val before = _app.value.choices
    val index = before.places.indexOfFirst { it.key == key }
    if (index < 0) return null
    removePlace(index)
    return Unstarred(before, _app.value.choices, key)
  }

  /**
   * « Annuler » after a star taken away: the choices of before come back exactly (the place with its spots, its bell and its
   * rank), but only when nothing else changed them meanwhile; false then, and nothing is done.
   */
  fun undoUnstar(u: Unstarred): Boolean {
    if (_app.value.choices != u.after) return false
    save(u.before)
    val back = u.before.places.firstOrNull { it.key == u.place } ?: return true
    load(back)
    if (back.told) syncBells()
    return true
  }

  /** « Annuler » after a star: the spot that joined, or the place that came, goes away. */
  fun undoStar(starred: Starred) {
    when (starred) {
      is Starred.Joined -> unstarSpot(starred.spot)
      is Starred.WithPlace,
      is Starred.Town -> unstarTown(starred.place)
    }
  }

  private fun afterStar(next: Choices, key: String) {
    save(next)
    next.places.firstOrNull { it.key == key }?.let(::load)
  }

  /** A change of the shown place's spots: saved, then the place is read again (its old data stays meanwhile). */
  private fun changeSpots(change: (Choices, Int) -> Choices) {
    val choices = _app.value.choices
    val next = change(choices, choices.current)
    if (next == choices) return
    save(next)
    next.currentPlace?.let(::load)
  }

  // ------------------------------------------------------------------------------------------- the cards of a journey

  /** « Recevoir les alertes » of the card « Bienvenue »: « Ici » rings from yellow on, and the card goes. */
  fun welcomeBell() {
    val choices = _app.value.choices
    val index = choices.hereIndex
    if (index < 0) return
    save(choices.copy(travel = choices.travel.belledHere()))
    setBell(index, Bell.YELLOW)
  }

  /** « Plus tard » (or « D'accord » when the bell was on already): the card goes, the journey stays. */
  fun welcomeLater() = changeTravel { it.later() }

  /** « Arrêter » of the card of the way back: the bell given on arriving goes, and the journey is over. */
  fun backStop() {
    val choices = _app.value.choices
    val index = choices.hereIndex
    changeTravel { it.over() }
    if (index >= 0) setBell(index, null)
  }

  /** « Garder »: the bell stays, the journey is over. */
  fun backKeep() = changeTravel { it.over() }

  private fun changeTravel(change: (Travel) -> Travel) {
    val choices = _app.value.choices
    val next = choices.copy(travel = change(choices.travel))
    if (next != choices) save(next)
  }

  // ------------------------------------------------------------------------------------------------------- the bells

  /** The bell of the place at [index] (null: « jamais »), then the server is told. */
  fun setBell(index: Int, bell: Bell?) {
    val choices = _app.value.choices
    val next = choices.bell(index, bell)
    if (next == choices) return
    save(next)
    _bells.update { it.copy(test = null) }
    syncBells()
  }

  /** The page of the places opens: the server is asked once what it keeps, when a bell is on, and again after a failure. */
  fun openBells() {
    if (_bells.value.state == null && _app.value.choices.belled.isNotEmpty()) syncBells() else retellBells()
  }

  /**
   * Tells the bells again when the last telling this page knows of failed: the one tried in the background may have succeeded
   * since, and « Pas de réponse du serveur » stayed on the page until the app was closed. Not before [BELLS_AGAIN_MS], nor
   * before [BELLS_FULL_MS] when the server asked to be left alone, unless it just [answered] a test.
   */
  private fun retellBells(answered: Boolean = false) {
    val state = _bells.value.state
    val rainFailed = ((state as? BellState.On)?.rain as? RainSync.Failed)?.later == true
    if (_bells.value.busy || !(state is BellState.Failed || rainFailed)) return
    val wait = if ((state as? BellState.Failed)?.full == true) BELLS_FULL_MS else BELLS_AGAIN_MS
    if (answered || clock() - bellsToldMs !in 0 until wait) tellBells(bellLink.again)
  }

  // -------------------------------------------------------------------------------------------------- the rain alerts

  /** The rain alert of the place [key] (null: none), then the server is told. The place « Ici » takes none. */
  fun setRain(key: String, alert: RainAlert?) {
    val choices = _app.value.choices
    val index = choices.places.indexOfFirst { it.key == key }
    if (index < 0) return
    val next = choices.rain(index, alert)
    if (next == choices) return
    save(next)
    syncBells()
  }

  /**
   * The alerts of strong gusts and of hail possible of the place [key] (null: none), in one change, then the server is told
   * once. The place « Ici » takes none.
   */
  fun setGustHail(key: String, gusts: GustAlert?, hail: HailAlert?) {
    val choices = _app.value.choices
    val index = choices.places.indexOfFirst { it.key == key }
    if (index < 0) return
    val next = choices.gusts(index, gusts).hail(index, hail)
    if (next == choices) return
    save(next)
    syncBells()
  }

  /** The alert of the aurora visible of the place [key] (null: none), then the server is told. The place « Ici » takes none. */
  fun setAurora(key: String, alert: AuroraAlert?) {
    val choices = _app.value.choices
    val index = choices.places.indexOfFirst { it.key == key }
    if (index < 0) return
    val next = choices.aurora(index, alert)
    if (next == choices) return
    save(next)
    syncBells()
  }

  /**
   * « Enregistrer ce lieu pour être prévenu de la pluie »: the point of « Ici » now, under the name of its town, becomes a
   * place of its own (with the same spots), shown. Its key; null while « Ici » has no town yet (nothing to name it by).
   * A place already saved there is the one given.
   */
  fun saveHere(): String? {
    val here = _app.value.choices.herePlace ?: return null
    if (here.place.name.isBlank()) return null
    val place = here.place.copy(here = false)
    _app.value.choices.places.firstOrNull { !it.place.here && it.key == place.pointKey }?.let { return it.key }
    return if (addPlace(place, here.spots)) place.pointKey else null
  }

  /** The slot alert [key] ([SlotAlert.key]) becomes [alert] (null: removed), then the server is told. */
  fun setSlot(key: String, alert: SlotAlert?) {
    val choices = _app.value.choices
    val next = choices.slot(key, alert)
    if (next == choices) return
    save(next)
    syncBells()
  }

  /** The snow alert [key] ([SnowAlert.key]) becomes [alert] (null: removed), then the server is told. */
  fun setSnow(key: String, alert: SnowAlert?) {
    val choices = _app.value.choices
    val next = choices.snow(key, alert)
    if (next == choices) return
    save(next)
    syncBells()
  }

  /** « Mes alertes » opens: the server is asked what its rules see now and what they told, when there are any. */
  fun openAlerts() {
    val choices = _app.value.choices
    if (!choices.anyAlert) return
    _bells.update { it.copy(reading = true) }
    viewModelScope.launch {
      val result =
        try {
          bellTalk.withLock { bellLink.alerts() }
        } catch (err: CancellationException) {
          throw err
        } catch (err: Exception) {
          Result.failure(err)
        }
      result.fold(
        { list ->
          // The server keeps none while some are on: it forgot the phone, or never got them; they are sent again. So are the
          // slots and snows a server from before them keeps none of: its refusal is what says why they wait.
          val choices = _app.value.choices
          if (list == null || (list.rules.isEmpty() && choices.ruled) || Bells.targetsMissing(choices, list)) syncBells()
          else _bells.update { it.copy(alerts = list, rainError = null) }
        },
        { err ->
          val text = (err as? BellFailure)?.message?.takeIf(String::isNotBlank) ?: errorMessage(err as? Exception ?: IOException())
          _bells.update { it.copy(rainError = text) }
        },
      )
      _bells.update { it.copy(reading = false) }
    }
  }

  // ------------------------------------------------------------------------------------- a notification of rain touched

  private val _details = MutableStateFlow(false)

  /** A rain notification was touched: the tabs show the Détails of its place (its rain), once. */
  val detailsAsked: StateFlow<Boolean> = _details.asStateFlow()

  fun askDetails() {
    _details.value = true
  }

  fun detailsShown() {
    _details.value = false
  }

  private val _outing = MutableStateFlow<AskedOuting?>(null)

  /** A notification of a slot or of the snow, a widget or a followed beach was touched: « Sorties » shows that page (Mer, Pistes), once. */
  val outingAsked: StateFlow<AskedOuting?> = _outing.asStateFlow()

  /** [place]: the key of the one that has the page; null, the one shown. */
  fun askOuting(outing: Outing, place: String?) {
    _outing.value = AskedOuting(outing, place)
  }

  fun outingShown() {
    _outing.value = null
  }

  private val _hours = MutableStateFlow(false)

  /** A widget shortcut for upcoming hours was touched: the tabs show the Hours tab, once. */
  val hoursAsked: StateFlow<Boolean> = _hours.asStateFlow()

  fun askHours() {
    _hours.value = true
  }

  fun hoursShown() {
    _hours.value = false
  }

  /** Tells the server the bells of now; a failure is tried again in the background by [BellLink.sync]. */
  fun syncBells() = tellBells(bellLink.sync)

  private fun tellBells(tell: suspend () -> BellState) {
    syncsWaiting++
    _bells.update { it.copy(busy = true) }
    viewModelScope.launch {
      val state =
        try {
          bellTalk.withLock { tell() }
        } catch (err: CancellationException) {
          throw err
        } catch (err: Exception) {
          BellState.Failed(errorMessage(err))
        } finally {
          syncsWaiting--
          bellsToldMs = clock()
        }
      _bells.update {
        val rain = (state as? BellState.On)?.rain
        it.copy(
          state = state,
          busy = syncsWaiting > 0,
          alerts =
            when {
              rain is RainSync.Told -> rain.list
              state == BellState.Off || rain == RainSync.None -> null
              else -> it.alerts
            },
          rainError =
            when {
              rain is RainSync.Failed -> rain.message
              rain is RainSync.Told -> rain.note
              state is BellState.Failed && _app.value.choices.ruled -> state.message
              else -> null
            },
        )
      }
    }
  }

  /** A test notification to this phone. */
  fun testBell() {
    if (_bells.value.testing) return
    _bells.update { it.copy(testing = true, test = null) }
    viewModelScope.launch {
      val result =
        try {
          bellTalk.withLock { bellLink.test() }
        } catch (err: CancellationException) {
          throw err
        } catch (err: Exception) {
          Result.failure(err)
        }
      val note =
        result.fold(
          { sent ->
            when (sent) {
              null -> TestNote.Forgotten
              0 -> TestNote.NotSent
              else -> TestNote.Sent
            }
          },
          { err ->
            TestNote.Failed((err as? BellFailure)?.message?.takeIf(String::isNotBlank) ?: errorMessage(err as? Exception ?: IOException()))
          },
        )
      _bells.update { it.copy(testing = false, test = note) }
      // The server answers: a failure told above the result of the test is of the past.
      if (note == TestNote.Forgotten) syncBells() else if (note == TestNote.Sent || note == TestNote.NotSent) retellBells(answered = true)
    }
  }

  // ------------------------------------------------------------------------------------------ the spots and the search

  fun loadCatalogue(force: Boolean = false) {
    val now = _catalogue.value
    if (!force && (now is CatalogueState.Ready || now is CatalogueState.Loading)) return
    _catalogue.value = CatalogueState.Loading
    viewModelScope.launch {
      _catalogue.value =
        try {
          CatalogueState.Ready(repository.catalogue())
        } catch (err: CancellationException) {
          throw err
        } catch (err: Exception) {
          CatalogueState.Failed(errorMessage(err))
        }
    }
  }

  /** Ask the site's place search for [query], a moment after the last letter typed. */
  fun search(query: String) {
    searchJob?.cancel()
    if (query.trim().length < 2) {
      _search.value = SearchState(query = query)
      return
    }
    _search.value = SearchState(query = query, busy = true)
    searchJob =
      viewModelScope.launch {
        delay(SEARCH_PAUSE_MS)
        _search.value =
          try {
            SearchState(query = query, hits = repository.searchPlaces(query).first, done = true)
          } catch (err: CancellationException) {
            throw err
          } catch (err: Exception) {
            SearchState(query = query, done = true, error = errorMessage(err))
          }
      }
  }

  fun clearSearch() {
    searchJob?.cancel()
    _search.value = SearchState()
  }

  private fun errorMessage(err: Exception): String = describeError(err)

  companion object {
    const val STALE_AFTER_MS = 90_000L
    const val RAIN_REFRESH_MS = 5 * 60_000L

    /** How often the app in front looks whether the place is due ([tick]); also the wait after a first failed read. */
    const val TICK_MS = 60_000L

    /** Past this a read is taken for lost: longer than its own time limit of 25 s ([fr.auxfilsdesidees.vigie.data.Http]). */
    internal const val READ_LOST_MS = 30_000L
    internal const val RAIN_REFRESH_SLACK_MS = 5_000L

    /** After a failure, the bells are told again with the next read of the rain ([RAIN_REFRESH_MS]), and no sooner. */
    private const val BELLS_AGAIN_MS = 4 * 60_000L

    /** The server counts the phones that register by the hour. */
    private const val BELLS_FULL_MS = 60 * 60_000L
    internal const val FOLLOW_COOLDOWN_MS = 60_000L
    internal const val REFRESH_COOLDOWN_MS = 20_000L
    private const val COLD_START_GRACE_MS = 2_000L
    private const val SEARCH_PAUSE_MS = 300L

    /** Two rounded positions closer than this are the same point. */
    private const val SAME_POINT = 1e-6

    /**
     * A phone's position this close to the point of « Ici » leaves it there: one or two steps of the approximate
     * position (about 2 km each, and the rounding to about 1 km on both points).
     */
    private const val SAME_PLACE_KM = 3.5

    /** A move shorter than this keeps the page of « Ici » on screen while it is read again. */
    private const val KEEP_SHOWN_KM = 5.0

    internal fun describe(err: Exception): String =
      when (err) {
        is ApiException -> Lang.pick("Le serveur de Vigie a répondu une erreur (${err.status}).", "The Vigie server answered with an error (${err.status}).")
        is IOException -> Lang.pick("Pas de réponse du serveur de Vigie. Vérifiez la connexion.", "No answer from the Vigie server. Check the connection.")
        else -> Lang.pick("Réponse illisible du serveur de Vigie.", "Unreadable answer from the Vigie server.")
      }
  }
}
