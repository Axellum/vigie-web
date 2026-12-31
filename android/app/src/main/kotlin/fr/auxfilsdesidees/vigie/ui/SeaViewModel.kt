package fr.auxfilsdesidees.vigie.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the Sea page has of a beach: the last good read (null before one), whether it is being read, whether the last read failed. */
data class BeachState(val beach: Beach? = null, val reading: Boolean = false, val failed: Boolean = false)

/** What the pages of a place ask of the beaches it follows, and what was read ([SeaViewModel]); a page made ready before it is on show asks later ([ReadsAhead]). */
interface SeaReads {
  val beaches: StateFlow<Map<String, BeachState>>
  val askedSpot: StateFlow<String?>

  fun spotShown()

  fun ask(spotId: String, maxAgeS: Long)

  fun keepOnly(spotIds: Set<String>)
}

/**
 * The beaches of the Sea page, asked only when the page shows one (as the card asks `vigie/card/beach`): its copy on the phone
 * first, at once, then the network when that copy is older than asked. A failed read keeps the copy.
 */
class SeaViewModel(private val reader: BeachReader, private val clock: () -> Long = System::currentTimeMillis) : ViewModel(), SeaReads {
  private val _beaches = MutableStateFlow<Map<String, BeachState>>(emptyMap())
  override val beaches: StateFlow<Map<String, BeachState>> = _beaches.asStateFlow()
  private val jobs = mutableMapOf<String, Job>()

  private val _askedSpot = MutableStateFlow<String?>(null)

  /** The spot a notification of a slot named: the Mer tab shows it once, then [spotShown]. */
  override val askedSpot: StateFlow<String?> = _askedSpot.asStateFlow()

  fun askSpot(id: String) {
    _askedSpot.value = id
  }

  override fun spotShown() {
    _askedSpot.value = null
  }

  /** Shows [spotId]: its copy, then a new read when the beach was read more than [maxAgeS] seconds ago. */
  override fun ask(spotId: String, maxAgeS: Long) {
    if (jobs[spotId]?.isActive == true) return
    jobs[spotId] = viewModelScope.launch {
      val beach = shown(spotId)
      if (beach != null && clock() / 1000 - beach.readUtc < maxAgeS) return@launch
      set(spotId) { it.copy(reading = true) }
      try {
        val read = reader.read(spotId)
        set(spotId) { BeachState(read) }
      } catch (err: CancellationException) {
        set(spotId) { it.copy(reading = false) }
        throw err
      } catch (err: Exception) {
        set(spotId) { it.copy(reading = false, failed = true) }
      }
    }
  }

  /** Shows the copy of [spotId] kept on the phone, if there is one, and asks for nothing. */
  fun copy(spotId: String) {
    if (_beaches.value[spotId]?.beach == null) viewModelScope.launch { shown(spotId) }
  }

  private suspend fun shown(spotId: String): Beach? {
    _beaches.value[spotId]?.beach?.let { return it }
    val copy = reader.saved(spotId) ?: return null
    // A read may have come meanwhile, for the page on show.
    set(spotId) { if (it.beach == null) it.copy(beach = copy) else it }
    return _beaches.value[spotId]?.beach
  }

  /** Only the copies of [spotIds] stay on the phone (the spots no longer followed lose theirs). */
  override fun keepOnly(spotIds: Set<String>) {
    viewModelScope.launch { reader.keepOnly(spotIds) }
  }

  private fun set(spotId: String, change: (BeachState) -> BeachState) = _beaches.update { it + (spotId to change(it[spotId] ?: BeachState())) }
}
