package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppColorsTest {
  private class Memory : KeyValue {
    val map = HashMap<String, String>()

    override fun read(key: String): String? = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  @Test
  fun `the default is the blue sky of the charter, as the phone`() {
    assertEquals(AppColors(AppTheme.Sky, AppMode.System), AppColors.DEFAULT)
    assertEquals(AppColors.DEFAULT, AppColorsStore(Memory()).colors.value)
  }

  @Test
  fun `a choice is kept and read again, an unknown one gives the default`() {
    val kv = Memory()
    AppColorsStore(kv).set(AppColors(AppTheme.You, AppMode.Dark))
    assertEquals("you:dark", kv.map["app_colors"])
    assertEquals(AppColors(AppTheme.You, AppMode.Dark), AppColorsStore(kv).colors.value)
    assertEquals(AppColors.DEFAULT, AppColors.decode("rainbow:sideways"))
    assertEquals(AppColors(AppTheme.Light), AppColors.decode("light"))
    assertEquals(AppColors.DEFAULT, AppColors.decode(null))
  }

  @Test
  fun `only Clair is always light, Material You follows its mode or the phone`() {
    for (dark in listOf(true, false)) {
      assertFalse(AppColors(AppTheme.Sky).light(dark))
      assertFalse(AppColors(AppTheme.Night, AppMode.Light).light(dark))
      assertTrue(AppColors(AppTheme.Light, AppMode.Dark).light(dark))
      assertTrue(AppColors(AppTheme.You, AppMode.Light).light(dark))
      assertFalse(AppColors(AppTheme.You, AppMode.Dark).light(dark))
      assertEquals(!dark, AppColors(AppTheme.You, AppMode.System).light(dark))
    }
  }
}
