package fr.auxfilsdesidees.vigie

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * The app's strings as Android gives them to a phone in French (`values`) or in English (`values-en`, then `values` for a
 * string it lacks), read from the resource files: what [Lang.sync] reads on a phone. The tests of the English words set the
 * language through it, never by hand, so that they fail when the app does not tell English from French.
 */
object LangRes {
  private fun strings(dir: String): Map<String, String> {
    // The folder Gradle gives (app/build.gradle.kts, the files are inputs of the tests), else the module's.
    val res = System.getProperty("vigie.res") ?: "src/main/res"
    val file = File(res, "$dir/strings.xml").takeIf(File::isFile) ?: error("no strings.xml in ${File(res, dir).absolutePath}")
    val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
    return (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
  }

  /** The name `R.string` gives a string's id. */
  private fun name(id: Int): String = R.string::class.java.fields.first { it.getInt(null) == id }.name

  private fun reader(vararg dirs: String): (Int) -> String? {
    val maps = dirs.map(::strings)
    return { id -> name(id).let { n -> maps.firstNotNullOfOrNull { it[n] } } }
  }

  /** A string as a resource file writes it, its escaped apostrophes undone. */
  fun text(dir: String, name: String): String = strings(dir).getValue(name).replace("\\'", "'")

  /** The phone in English. */
  fun english() = Lang.sync(reader("values-en", "values"))

  /** The phone in French, or in a language the app has no strings for. */
  fun french() = Lang.sync(reader("values"))
}
