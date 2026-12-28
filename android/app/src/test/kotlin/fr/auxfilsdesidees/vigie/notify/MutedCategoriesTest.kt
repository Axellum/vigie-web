package fr.auxfilsdesidees.vigie.notify

import fr.auxfilsdesidees.vigie.notify.VigieNotifications.Muted
import fr.auxfilsdesidees.vigie.notify.VigieNotifications.mutedOf
import org.junit.Assert.assertEquals
import org.junit.Test

/** A category turned off in Android is told: its alerts never show, while the app itself is allowed to notify. */
class MutedCategoriesTest {
  @Test
  fun eachCategoryIsToldApart() {
    assertEquals(Muted.None, mutedOf(allowed = true, redOff = false, othersOff = false))
    assertEquals(Muted.Red, mutedOf(allowed = true, redOff = true, othersOff = false))
    assertEquals(Muted.Others, mutedOf(allowed = true, redOff = false, othersOff = true))
  }

  @Test
  fun bothOffOrTheAppRefusedIsNothingAtAll() {
    assertEquals(Muted.All, mutedOf(allowed = true, redOff = true, othersOff = true))
    for (red in listOf(true, false)) for (others in listOf(true, false)) assertEquals(Muted.All, mutedOf(false, red, others))
  }

  /** The test comes in the category of the other alerts: it is not promised when that one is off. */
  @Test
  fun theTestIsOnlyPromisedWhenItShows() {
    assertEquals(listOf(Muted.All, Muted.Others), Muted.entries.filter { it.hidesTest })
  }
}
