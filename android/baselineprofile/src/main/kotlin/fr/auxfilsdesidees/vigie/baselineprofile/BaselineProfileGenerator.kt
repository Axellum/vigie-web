package fr.auxfilsdesidees.vigie.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The journey whose code the phone compiles ahead of time: the start, the first place chosen (Carnac, a town, never the
 * phone's position), the tabs of the place, and the sea map with its pins. Run by
 * `./gradlew :baselineprofile:connectedProfilingAndroidTest` (see build.gradle.kts).
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
  @get:Rule val rule = BaselineProfileRule()

  @Test
  fun startPlaceAndSeaMap() =
    rule.collect(packageName = "fr.auxfilsdesidees.vigie.bench") {
      pressHome()
      startActivityAndWait()
      chooseCarnacOnce()
      check(device.wait(Until.hasObject(By.text("Accueil")), 15_000)) { "no place shown" }
      // The tabs the place has (« Mer » only near the sea, once its spots are read).
      for (tab in listOf("Heures", "Mer", "Détails", "Accueil")) device.findObject(By.text(tab))?.let { it.click(); device.waitForIdle() }
      openSeaMap()
    }

  /** The first launch asks for a place: Carnac, chosen by its name. */
  private fun MacrobenchmarkScope.chooseCarnacOnce() {
    if (!device.wait(Until.hasObject(By.text("Ville ou village")), 3_000)) return
    // The search field itself (its label is a text of its own), given the name; once again if the answers do not come.
    val found =
      (1..2).any {
        val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5_000) ?: return@any false
        field.click()
        field.text = "Carnac"
        device.wait(Until.hasObject(By.textContains("Bretagne")), 15_000)
      }
    check(found) { "no Carnac in the answers" }
    device.findObject(By.textContains("Bretagne")).click()
    tapText("Suivant")
    check(device.wait(Until.hasObject(By.textContains("est parti")), 10_000)) { "no last step" }
    device.findObject(By.textContains("est parti")).click()
    check(device.wait(Until.hasObject(By.desc("Ouvrir la carte")), 15_000)) { "no place shown" }
  }

  private fun MacrobenchmarkScope.tapText(text: String) {
    check(device.wait(Until.hasObject(By.text(text)), 10_000)) { "no $text" }
    device.findObject(By.text(text)).click()
    device.waitForIdle()
  }

  /** The sea map, until its pins and the towns' strip show, then back. */
  private fun MacrobenchmarkScope.openSeaMap() {
    check(device.wait(Until.hasObject(By.desc("Ouvrir la carte")), 10_000)) { "no map button" }
    device.findObject(By.desc("Ouvrir la carte")).click()
    check(device.wait(Until.hasObject(By.text("Maintenant")), 15_000)) { "no sea map" }
    device.wait(Until.hasObject(By.textContains("OpenStreetMap")), 5_000)
    Thread.sleep(3_000)
    device.pressBack()
    device.waitForIdle()
  }
}
