package fr.auxfilsdesidees.vigie.ui

import android.location.LocationManager
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocatorTest {
  @Test
  fun `a place is kept where the phone is, not where it was hours ago`() {
    val now = 1_800_000_000L
    fun fix(ageS: Long) = PhoneFix(45.76, 4.84, now - ageS)
    assertEquals(fix(60), whereIAm(fix(60), now))
    assertNull(whereIAm(fix(3 * 3600), now))
    assertNull(whereIAm(null, now))
  }

  private data class Fix(val provider: String, val atMs: Long)

  @Test
  fun `lastKnownProviders includes network before passive on pre-S and adds fused and gps on S+`() {
    val preS = Locator.lastKnownProviders(Build.VERSION_CODES.Q)
    assertEquals(listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER), preS)

    val sPlus = Locator.lastKnownProviders(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    assertTrue(LocationManager.NETWORK_PROVIDER in sPlus)
    assertTrue(LocationManager.FUSED_PROVIDER in sPlus)
    assertTrue(LocationManager.GPS_PROVIDER in sPlus)
    assertEquals(LocationManager.PASSIVE_PROVIDER, sPlus.last())
    assertFalse(preS.contains(LocationManager.FUSED_PROVIDER))
  }

  @Test
  fun `a position has its own time, or now when it has none or one to come`() {
    assertEquals(1_000L, Locator.fixUtc(1_000_999L, 9_000_000L))
    assertEquals(9_000L, Locator.fixUtc(0L, 9_000_000L))
    assertEquals(9_000L, Locator.fixUtc(9_000_001L, 9_000_000L))
  }

  @Test
  fun `pickLastKnown isolates SecurityException and chooses the freshest fix`() {
    val providers = listOf("network", "fused", "gps", "passive")
    val picked =
      Locator.pickLastKnown(
        providers = providers,
        read = { provider ->
          when (provider) {
            "passive" -> throw SecurityException("fine permission missing")
            "network" -> Fix("network", 1_000L)
            "fused" -> Fix("fused", 2_500L)
            else -> null
          }
        },
        timeMs = { it.atMs },
      )
    assertEquals(Fix("fused", 2_500L), picked)
  }

  @Test
  fun `pickLastKnown falls back to network when passive throws and returns null when none succeed`() {
    val fallback =
      Locator.pickLastKnown(
        providers = listOf("network", "passive"),
        read = { provider ->
          when (provider) {
            "passive" -> throw SecurityException("denied")
            "network" -> Fix("network", 500L)
            else -> null
          }
        },
        timeMs = { it.atMs },
      )
    assertEquals(Fix("network", 500L), fallback)

    val empty =
      Locator.pickLastKnown<Fix>(
        providers = listOf("network", "passive"),
        read = { throw SecurityException("denied") },
        timeMs = { it.atMs },
      )
    assertNull(empty)
  }
}
