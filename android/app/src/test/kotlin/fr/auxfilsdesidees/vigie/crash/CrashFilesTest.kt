package fr.auxfilsdesidees.vigie.crash

import android.content.Context
import fr.auxfilsdesidees.vigie.VigieApplication
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What is deleted on the phone before Firebase starts, on real files: no copy of the memory ever, and nothing at all without a yes. */
class CrashFilesTest {
  @get:Rule val temp = TemporaryFolder()

  private fun phone(answer: String?, remembered: Boolean? = null) =
    CrashPhone(temp.newFolder()).fill().also {
      it.answer = answer
      if (remembered != null) it.remembered = remembered
    }

  private fun gone(files: List<File>) = files.forEach { assertFalse("still there: $it", it.exists()) }

  private fun kept(files: List<File>) = files.forEach { assertTrue("deleted: $it", it.exists()) }

  @Test
  fun `no copy of the memory waits on the phone at any start, a yes included`() {
    for (answer in listOf(null, "unasked", "closed", "no", "yes")) {
      val phone = phone(answer, remembered = answer == "yes")
      CrashReports.beforeFirebase(phone)
      gone(phone.uploads + phone.dump)
      kept(phone.others)
    }
  }

  @Test
  fun `without a yes nothing the library kept is left when it starts, and it is told to stay off`() {
    for (answer in listOf(null, "unasked", "closed", "no")) {
      val phone = phone(answer, remembered = true)
      CrashReports.beforeFirebase(phone)
      gone(phone.reports + phone.queue + phone.session + phone.settings)
      kept(phone.others)
      assertEquals("$answer", false, phone.remembered)
    }
  }

  @Test
  fun `with a yes the reports of the crashes since stay, to be sent`() {
    val phone = phone("yes", remembered = true)
    CrashReports.beforeFirebase(phone)
    kept(phone.reports + phone.queue + phone.session + phone.settings + phone.others)
    assertEquals(true, phone.remembered)
  }

  @Test
  fun `a yes cut short before the library was turned on does not send what came before it`() {
    val phone = phone("yes", remembered = false)
    CrashReports.beforeFirebase(phone)
    gone(phone.reports + phone.queue + phone.session)
  }

  @Test
  fun `the app does it on its very first call, before Firebase starts by itself`() {
    val phone = phone(null)
    val attach = VigieApplication::class.java.getDeclaredMethod("attachBaseContext", Context::class.java).apply { isAccessible = true }
    // Android's own part of the call is not there outside a phone.
    runCatching { attach.invoke(VigieApplication(), phone) }
    gone(phone.reports + phone.queue + phone.uploads + phone.dump)
  }

  @Test
  fun `while the library runs, the reports of earlier crashes go, not the session it is writing`() {
    val phone = phone("yes", remembered = true)
    assertTrue(phone.files.dropReports())
    gone(phone.reports)
    kept(listOf(phone.session, phone.settings) + phone.others)
    assertTrue("nothing left is not a failure", phone.files.dropReports())
  }

  @Test
  fun `what waits for the network goes row by row while the library has the file open`() {
    val phone = phone("yes", remembered = true)
    phone.files.emptyQueue()
    assertEquals(listOf("DELETE FROM events", "DELETE FROM event_payloads", "DELETE FROM event_metadata"), phone.emptied)
    kept(phone.queue)
    val without = CrashPhone(temp.newFolder())
    without.files.emptyQueue()
    assertEquals("no queue, no database to open", emptyList<String>(), without.emptied)
  }

  private fun constants(type: String): Map<String, Any?> =
    Class.forName(type).declaredFields
      .filter { it.type == String::class.java && java.lang.reflect.Modifier.isStatic(it.modifiers) }
      .associate { it.name to it.apply { isAccessible = true }.get(null) }

  @Test
  fun `the names are still those of the libraries the app is built with`() {
    val crashlytics = "com.google.firebase.crashlytics.internal"
    val store = constants("$crashlytics.persistence.FileStore")
    assertEquals(".crashlytics.v3", store["CRASHLYTICS_PATH_V3"])
    assertEquals(".com.google.firebase.crashlytics.files.v1", store["CRASHLYTICS_PATH_V1"])
    assertEquals(CrashFiles.REPORTS, listOf("REPORTS_PATH", "PRIORITY_REPORTS_PATH", "NATIVE_REPORTS_PATH").map { store[it] })
    assertEquals(CrashFiles.PREFS, constants("$crashlytics.common.CommonUtils")["SHARED_PREFS_NAME"])
    assertEquals(CrashFiles.ENABLED, constants("$crashlytics.common.DataCollectionArbiter")["FIREBASE_CRASHLYTICS_COLLECTION_ENABLED"])
    val schema = constants("com.google.android.datatransport.runtime.scheduling.persistence.SchemaManager")
    assertEquals(CrashFiles.QUEUE, schema["DB_NAME"])
    for (table in CrashFiles.QUEUE_TABLES) assertTrue(table, schema.values.any { Regex("CREATE TABLE $table\\b").containsMatchIn(it as String) })
  }

  /**
   * From 21.1.0 Crashlytics uploads the copies of the memory Android 17 makes when an app runs out of it (`ScottyUploader`): without
   * asking for the consent in 21.1.0, after a yes in 21.1.1. Such a copy holds the places and the account's session. Before
   * raising the version (gradle/libs.versions.toml), check in its code that they can be kept on the phone.
   */
  @Test
  fun `the library has no code to send a copy of the memory`() {
    // The version read in its code: another one is to be read too, whatever the names of its classes.
    assertEquals("21.0.1", constants("com.google.firebase.crashlytics.BuildConfig")["VERSION_NAME"])
    Class.forName("com.google.firebase.crashlytics.internal.network.HttpGetRequest")
    for (name in listOf("network.ScottyUploader", "persistence.ResumableUploadMetadataStore")) {
      assertThrows(name, ClassNotFoundException::class.java) { Class.forName("com.google.firebase.crashlytics.internal.$name") }
    }
    assertNull(javaClass.classLoader?.getResource("com/google/firebase/crashlytics/internal/network/ScottyUploader.class"))
  }

  /** The older Crashlytics brings an older Sessions with it, which may crash at the start, consent or not: see libs.versions.toml. */
  @Test
  fun `the library of the sessions does not go back with it`() {
    assertEquals("4.0.2", constants("com.google.firebase.sessions.BuildConfig")["VERSION_NAME"])
  }
}
