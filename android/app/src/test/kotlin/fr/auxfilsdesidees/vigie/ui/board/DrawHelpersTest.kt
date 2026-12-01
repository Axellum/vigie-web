package fr.auxfilsdesidees.vigie.ui.board

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The drawing helpers (`fun DrawScope.x(`) of a package are each declared in one file. Two `textAt` once lived in two files
 * of this package, one placing a text by the top of its line (the card's HTML labels) and one by its baseline (the card's
 * SVG `<text y>`): Kotlin chose the baseline one for nearly every call, and the labels of the Détails and of the avalanche
 * bands were drawn a line too high, some of them from their left edge instead of their centre.
 */
class DrawHelpersTest {
  // Gradle runs the tests in android/app.
  private val sources = File("src/main/kotlin")
  private val helper = Regex("""^(?:(?:internal|private|public)\s+)?(?:inline\s+)?fun\s+DrawScope\.(\w+)\(""", RegexOption.MULTILINE)

  /** (folder of the package, name of the helper) → the files that declare it. */
  private val helpers: Map<Pair<String, String>, Set<String>> =
    sources
      .walkTopDown()
      .filter { it.isFile && it.extension == "kt" }
      .flatMap { f -> helper.findAll(f.readText()).map { Triple(f.parentFile.path, it.groupValues[1], f.name) } }
      .groupBy({ it.first to it.second }, { it.third })
      .mapValues { it.value.toSet() }

  private val board = File(sources, "fr/auxfilsdesidees/vigie/ui/board").path

  @Test
  fun aDrawingHelperIsDeclaredInOneFileOfItsPackage() {
    val twice = helpers.filterValues { it.size > 1 }.map { (k, files) -> "${k.second}: ${files.sorted().joinToString()}" }
    assertEquals(emptyList<String>(), twice)
  }

  @Test
  fun theTwoWaysOfPlacingATextHaveTwoNames() {
    assertEquals(setOf("HomeStrips.kt"), helpers[board to "textAt"])
    assertEquals(setOf("DetailsBoardView.kt"), helpers[board to "textTop"])
  }
}
