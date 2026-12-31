package fr.auxfilsdesidees.vigie.crash

import fr.auxfilsdesidees.vigie.LangRes
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** What the app says to Firebase and to Android in its files: collection off until a yes, and a yes that stays on its phone. */
class CrashConsentFilesTest {
  private fun elements(file: File, tag: String): List<Element> {
    assertTrue("missing ${file.absolutePath}", file.isFile)
    val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName(tag)
    return (0 until nodes.length).map { nodes.item(it) as Element }
  }

  private val metaData =
    elements(File(System.getProperty("vigie.manifest") ?: "src/main/AndroidManifest.xml"), "meta-data")
      .associate { it.getAttribute("android:name") to it.getAttribute("android:value") }

  @Test
  fun `every collection of Firebase is off in the manifest of every build`() {
    for (key in
      listOf(
        "firebase_crashlytics_collection_enabled",
        "firebase_sessions_enabled",
        "firebase_analytics_collection_enabled",
        "firebase_messaging_auto_init_enabled",
      )) assertEquals(key, "false", metaData[key])
  }

  @Test
  fun `the build says in a line of the app's own whether it has anything to send`() {
    assertEquals("\${crashReports}", metaData[CrashReports.OFFERED])
  }

  @Test
  fun `the answer does not follow the backup to another phone, which asks again`() {
    val xml = File(System.getProperty("vigie.res") ?: "src/main/res", "xml")
    val sets = elements(File(xml, "backup_rules.xml"), "full-backup-content") + listOf("cloud-backup", "device-transfer").flatMap { elements(File(xml, "data_extraction_rules.xml"), it) }
    assertEquals(3, sets.size)
    for (set in sets) {
      val excluded = set.getElementsByTagName("exclude").let { n -> (0 until n.length).map { (n.item(it) as Element).getAttribute("path") } }
      for (file in listOf("crash_reports.xml", "com.google.firebase.crashlytics.xml")) assertTrue("${set.tagName} keeps $file", file in excluded)
    }
  }

  @Test
  fun `the question and the setting exist in both languages, in plain words`() {
    val names = listOf("privacy_title", "crash_ask", "crash_send", "crash_why", "crash_what", "crash_settings", "crash_change", "crash_hint", "crash_yes", "crash_no", "privacy_page")
    for (dir in listOf("values", "values-en")) {
      for (name in names) {
        val text = LangRes.text(dir, name)
        assertTrue("$dir/$name is empty", text.isNotBlank())
        assertFalse("$dir/$name has a dash", text.any { it == '\u2014' || it == '\u2013' })
      }
    }
    assertEquals("Envoyer les rapports de plantage", LangRes.text("values", "crash_send"))
    assertEquals("Send crash reports", LangRes.text("values-en", "crash_send"))
    assertEquals("Oui" to "Non", LangRes.text("values", "crash_yes") to LangRes.text("values", "crash_no"))
    assertEquals("Yes" to "No", LangRes.text("values-en", "crash_yes") to LangRes.text("values-en", "crash_no"))
    // The way back is named as the settings name it.
    assertTrue(LangRes.text("values", "settings_account") in LangRes.text("values", "crash_change"))
    assertTrue(LangRes.text("values-en", "settings_account") in LangRes.text("values-en", "crash_change"))
  }
}
