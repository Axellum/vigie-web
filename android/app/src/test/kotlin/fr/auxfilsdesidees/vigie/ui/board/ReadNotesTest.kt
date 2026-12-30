package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.ui.NearbyRead
import fr.auxfilsdesidees.vigie.ui.board.ReadNotes.Source
import fr.auxfilsdesidees.vigie.ui.board.ReadNotes.Wait
import fr.auxfilsdesidees.vigie.ui.dangerNow
import fr.auxfilsdesidees.vigie.ui.dangerOver
import fr.auxfilsdesidees.vigie.ui.skiNotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadNotesTest {
  // 30/12/2026, 10 h 00 in Paris.
  private val now = 1_798_621_200L
  private val hour = 3_600L

  private fun read(ageS: Long, failed: Boolean = false, value: Any? = "read") = NearbyRead(value, now - ageS, failed = failed, known = true)

  private val silent = NearbyRead(failed = true)
  private val onItsWay = NearbyRead(reading = true)

  private fun ski(top: NearbyRead?, foot: NearbyRead?, avalanches: NearbyRead?, snow: NearbyRead?) = skiNotes(top, foot, avalanches, snow, now, 3_600)

  @Test
  fun `an avalanche bulletin that could not be read again says its age, though the weather was read`() {
    assertEquals(
      listOf("Avalanches\u00A0: données de 8 h 00, il y a 2 h".nb()),
      ski(read(60), read(60), read(2 * hour, failed = true), read(60)).map { it.nb() },
    )
  }

  @Test
  fun `a bulletin past its validity is not the danger of now, and the page says that it has no other`() {
    fun bulletin(untilUtc: Long?) = AvalancheBulletin("Aravis", 3, emptyList(), emptyList(), null, null, emptyList(), now - 20 * hour, untilUtc, null, null)
    val over = read(4 * hour, failed = true, value = bulletin(now - hour))
    assertNull(dangerNow(over, now))
    assertTrue(dangerOver(over, now))
    assertEquals(listOf("Avalanches : pas de réponse pour le moment"), ski(read(60), read(60), over, read(60)).map { it.nb() })
    val holds = read(4 * hour, failed = true, value = bulletin(now + hour))
    assertEquals(3, dangerNow(holds, now)?.maxLevel)
    assertFalse(dangerOver(holds, now))
    assertFalse(dangerOver(silent, now))
    assertEquals(listOf("Avalanches : données de 6 h 00, il y a 4 h"), ski(read(60), read(60), holds, read(60)).map { it.nb() })
    assertEquals(3, dangerNow(read(60, value = bulletin(null)), now)?.maxLevel)
  }

  @Test
  fun `the sources that stopped together are told together, those of another hour apart`() {
    assertEquals(
      listOf("Météo, avalanches : données de 8 h 00, il y a 2 h"),
      ski(read(2 * hour, failed = true), read(2 * hour, failed = true), read(2 * hour, failed = true), read(60)).map { it.nb() },
    )
    assertEquals(
      listOf("Météo : données de 9 h 00, il y a 1 h", "Avalanches : données d'hier 16 h 00"),
      ski(read(60), read(hour, failed = true), read(18 * hour, failed = true), read(60)).map { it.nb() },
    )
  }

  @Test
  fun `a source that never answered is named, not left out in silence`() {
    assertEquals(listOf("Avalanches, neige au sol : pas de réponse pour le moment"), ski(read(60), read(60), silent, silent).map { it.nb() })
    // A copy that said there was no bulletin does not say there is none now.
    assertEquals(listOf("Avalanches : pas de réponse pour le moment"), ski(read(60), read(60), read(9 * hour, failed = true, value = null), read(60)).map { it.nb() })
  }

  @Test
  fun `nothing is said of a read that is well, on its way, or failed a moment ago`() {
    assertEquals(emptyList<String>(), ski(read(60), read(60), read(29 * 60), read(50 * 60)))
    assertEquals(emptyList<String>(), ski(read(60), read(60), onItsWay, null))
    assertEquals(emptyList<String>(), ski(read(60), read(60), read(20 * 60, failed = true), read(60)))
    // No bulletin there, or out of the season: read, and nothing to show.
    assertEquals(emptyList<String>(), ski(read(60), read(60), read(60, value = null), read(60)))
    // The snow says the day of its model beside it.
    assertEquals(emptyList<String>(), ski(read(60), read(60), read(60), read(20 * hour, failed = true)))
  }

  @Test
  fun `the page of the place waits only for a read on its way`() {
    assertEquals(Wait.Reading, ReadNotes.wait(listOf(null, read(60, value = null))))
    assertEquals(Wait.Reading, ReadNotes.wait(listOf(onItsWay, silent)))
    // One failed, the others have nothing on this place: it said « Chargement… » for ever.
    assertEquals(Wait.Unread, ReadNotes.wait(listOf(silent, read(60, value = null), read(60, value = null))))
    assertEquals(Wait.Unread, ReadNotes.wait(listOf(silent, silent)))
    assertEquals(Wait.Nothing, ReadNotes.wait(listOf(read(60, value = null), read(60, failed = true, value = null))))
  }

  @Test
  fun `the worst of the two ends of an area is the one that failed, then the older`() {
    val fresh = read(60)
    val failed = read(hour, failed = true)
    val older = read(3 * hour, failed = true)
    assertEquals(failed, ReadNotes.worst(fresh, failed))
    assertEquals(older, ReadNotes.worst(failed, older))
    assertEquals(fresh, ReadNotes.worst(fresh, silent))
    assertNull(ReadNotes.worst(silent, null))
  }

  @Test
  fun `a source whose absence the page already says is not said twice`() {
    assertEquals(emptyList<String>(), ReadNotes.of(listOf(Source("Météo", silent, missed = false)), now, 3_600))
  }

  /** The spaces that hold two words together, as plain ones. */
  private fun String.nb() = replace('\u00A0', ' ').replace('\u202F', ' ')
}
