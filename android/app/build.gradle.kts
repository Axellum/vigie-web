import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.firebase.crashlytics)
}

/** `local.properties` (not committed): the SDK's path, and the path of the Firebase config below. */
val localProperties = Properties().apply {
  rootProject.file("local.properties").takeIf { it.isFile }?.reader()?.use { load(it) }
}

/**
 * The app's Firebase config (notifications through Firebase Cloud Messaging), kept outside this public
 * repository: its path comes from `vigie.firebase.config` in `local.properties` or from the environment
 * variable `VIGIE_FIREBASE_CONFIG`. Its values become the string resources the Google Services plugin would
 * make, which the Firebase docs allow to define by hand
 * (https://firebase.google.com/docs/android/google-services-plugin-and-file). Without the file (the CI), the
 * app is built without notifications: Firebase finds no options and the app does not offer them.
 */
val firebaseResources: Map<String, String> = run {
  val path = localProperties.getProperty("vigie.firebase.config") ?: System.getenv("VIGIE_FIREBASE_CONFIG")
  val config = path?.let { File(it) }?.takeIf { it.isFile } ?: return@run emptyMap()
  @Suppress("UNCHECKED_CAST")
  val json = groovy.json.JsonSlurper().parse(config) as Map<String, Any?>
  val project = json["project_info"] as Map<*, *>
  val client =
    (json["client"] as List<*>).map { it as Map<*, *> }.firstOrNull {
      val info = (it["client_info"] as Map<*, *>)["android_client_info"] as Map<*, *>
      info["package_name"] == "fr.auxfilsdesidees.vigie"
    } ?: error("$config has no client for fr.auxfilsdesidees.vigie")
  val apiKey = ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"]
  buildMap {
    put("google_app_id", (client["client_info"] as Map<*, *>)["mobilesdk_app_id"].toString())
    put("gcm_defaultSenderId", project["project_number"].toString())
    put("project_id", project["project_id"].toString())
    put("google_api_key", apiKey.toString())
    project["storage_bucket"]?.let { put("google_storage_bucket", it.toString()) }
  }
}

/**
 * The upload key of the builds sent to Google Play, which signs them again with the app's own key (Play App
 * Signing). Kept outside this public repository, and named by the environment only: `VIGIE_UPLOAD_KEYSTORE` (the
 * path of a PKCS12 keystore), `VIGIE_UPLOAD_ALIAS` (`upload` when unset) and `VIGIE_UPLOAD_KEYSTORE_PASSWORD`
 * (also the key's: a PKCS12 keystore has one password). Without `VIGIE_UPLOAD_KEYSTORE` (the CI), the release
 * build is left unsigned.
 */
val uploadKeystore: File? =
  System.getenv("VIGIE_UPLOAD_KEYSTORE")?.let { File(it) }?.also {
    require(it.isFile) { "VIGIE_UPLOAD_KEYSTORE names no file: $it" }
  }

/**
 * The version sent to Google Play, which takes a build only with a higher `versionCode` than the last one:
 * `./gradlew bundleRelease -Pvigie.versionCode=2 -Pvigie.versionName=1.1`. Unset, 1 and « 1.0 ».
 */
val vigieVersionCode: Int =
  providers.gradleProperty("vigie.versionCode").orNull?.let {
    requireNotNull(it.toIntOrNull()?.takeIf { code -> code > 0 }) { "vigie.versionCode is not a positive number: $it" }
  } ?: 1
val vigieVersionName: String = providers.gradleProperty("vigie.versionName").orNull ?: "1.0"

android {
  namespace = "fr.auxfilsdesidees.vigie"
  compileSdk = 37
  defaultConfig {
    applicationId = "fr.auxfilsdesidees.vigie"
    minSdk = 24
    targetSdk = 37
    versionCode = vigieVersionCode
    versionName = vigieVersionName
    firebaseResources.forEach { (name, value) -> resValue("string", name, value) }
    // Whether the build has crash reports to send, hence a consent to ask (crash/CrashReports.kt): the release build only
    // (below), never a phone used to test.
    manifestPlaceholders["crashReports"] = "false"
  }

  signingConfigs {
    if (uploadKeystore != null) {
      create("upload") {
        storeFile = uploadKeystore
        storeType = "pkcs12"
        storePassword =
          System.getenv("VIGIE_UPLOAD_KEYSTORE_PASSWORD")
            ?: error("VIGIE_UPLOAD_KEYSTORE_PASSWORD is not set: the password of $uploadKeystore")
        keyAlias = System.getenv("VIGIE_UPLOAD_ALIAS") ?: "upload"
        keyPassword = storePassword
      }
    }
  }

  buildTypes {
    release {
      signingConfig = signingConfigs.findByName("upload")
      // R8 shrinks and optimizes the code (and drops the resources nothing uses): a smaller app that starts faster. The
      // libraries bring their own keep rules; the app's are in proguard-rules.pro.
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      ndk {
        debugSymbolLevel = "SYMBOL_TABLE"
      }
      // With the person's yes, a crash of the app reaches Firebase Crashlytics (the stack, the phone's model and Android
      // version; the app adds no place and no account), with the Firebase config only: without it (the CI), nothing is
      // sent and nothing is asked. The Crashlytics plugin uploads the R8 mapping only beside the Google Services plugin,
      // which this build does without (see firebaseResources): the mapping of a build sent to Google Play is uploaded by
      // hand (android/README.md), so its reports read with the names of the code.
      manifestPlaceholders["crashReports"] = firebaseResources.isNotEmpty().toString()
      configure<com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension> { mappingFileUploadEnabled = false }
    }
    // The release build that installs beside the app (`fr.auxfilsdesidees.vigie.bench`), signed with the debug key: to
    // measure the start and the map on a phone without touching the app installed there
    // (`./gradlew assembleBenchmark`, then `adb install app/build/outputs/apk/benchmark/app-benchmark.apk`).
    create("benchmark") {
      initWith(getByName("release"))
      applicationIdSuffix = ".bench"
      signingConfig = signingConfigs.getByName("debug")
      matchingFallbacks += listOf("release")
      manifestPlaceholders["crashReports"] = "false"
      configure<com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension> { mappingFileUploadEnabled = false }
    }
    // The benchmark build without R8, for the baseline profile's generator (baselineprofile/): the profile names the
    // classes and methods as written, and R8 renames them in the profile of the release.
    create("profiling") {
      initWith(getByName("benchmark"))
      isMinifyEnabled = false
      isShrinkResources = false
    }
  }
  // The benchmark and profiling builds may be profiled from the shell (src/benchmark/AndroidManifest.xml).
  sourceSets.getByName("profiling").manifest.srcFile("src/benchmark/AndroidManifest.xml")
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    // java.time (and the other Java 8+ APIs) on Android 7, which lacks them: the app runs from minSdk 24 and its code reads
    // days and hours with java.time. Without it, a phone under Android 7 stops at the first such call.
    isCoreLibraryDesugaringEnabled = true
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    // The Firebase config's values, as string resources (see firebaseResources).
    resValues = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  // Bytecode for Java 17, compiled by whatever JDK runs Gradle (17 or newer): no toolchain download.
  compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

/**
 * The nodes the API's own `snap_to_grid` gives (the site's e2e/fixtures/grid-nodes.json, written by scripts/grid-nodes.py):
 * GridNodesTest reads that very file, never a copy, and runs again when it changes.
 */
val gridNodes: File = rootProject.file("../e2e/fixtures/grid-nodes.json")
/** The cases of the rain shared with the site, the API and the card: RainWordTest reads that very file. */
val rainWord: File = rootProject.file("../e2e/fixtures/rain-word.json")

/** The cases of « J'y vais ou pas ? » shared with the site: GoOrNotCasesTest reads that very file. */
val goOrNot: File = rootProject.file("../e2e/fixtures/go-or-not.json")
val siteAvalancheRegions: File = rootProject.file("../src/lib/data/avalanche-regions.json")
/**
 * The figures and the cases of the site's drawn scenes, the files the app has a copy of, and those copies: SceneReferenceTest,
 * PlaceReferenceTest, SceneKindsTest, TownScenesTest and MountainFallsTest read those very files, and run again when one changes.
 */
val drawnScenes: FileCollection =
  files(listOf("drawn-scenes", "place-scenes", "scene-kinds", "mountain-falls").map { rootProject.file("../e2e/fixtures/$it.json") }) +
    fileTree(rootProject.file("../src/lib/scene")) { include("place/views/*.bin") } +
    fileTree("src/main/assets/scene") +
    files(rootProject.file("../data/places.tsv.gz"))

/**
 * The app's strings in French and in English: the tests of the English words read these very files, as Android would give them
 * to the app (LangRes), and run again when they change.
 */
val strings: File = file("src/main/res")
val manifest: File = file("src/main/AndroidManifest.xml")
val localesConfig: File = strings.resolve("xml/locales_config.xml")
val backupRules: List<File> = listOf("backup_rules.xml", "data_extraction_rules.xml").map { strings.resolve("xml/$it") }
tasks.withType<Test>().configureEach {
  inputs.file(gridNodes).withPropertyName("gridNodes").withPathSensitivity(PathSensitivity.NONE)
  systemProperty("vigie.gridNodes", gridNodes.absolutePath)
  inputs.file(rainWord).withPropertyName("rainWord").withPathSensitivity(PathSensitivity.NONE)
  inputs.file(goOrNot).withPropertyName("goOrNot").withPathSensitivity(PathSensitivity.NONE)
  inputs.file(siteAvalancheRegions).withPropertyName("siteAvalancheRegions").withPathSensitivity(PathSensitivity.NONE)
  inputs.files(drawnScenes).withPropertyName("drawnScenes").withPathSensitivity(PathSensitivity.NAME_ONLY)
  inputs.files(listOf("values", "values-en").flatMap { d -> listOf("strings.xml", "strings_widgets.xml").map { strings.resolve("$d/$it") } }, localesConfig, backupRules)
    .withPropertyName("strings").withPathSensitivity(PathSensitivity.RELATIVE)
  systemProperty("vigie.res", strings.absolutePath)
  inputs.file(manifest).withPropertyName("manifest").withPathSensitivity(PathSensitivity.NONE)
  systemProperty("vigie.manifest", manifest.absolutePath)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // The Java 8+ APIs for Android 7 (compileOptions above).
  coreLibraryDesugaring(libs.desugar.jdk.libs)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.okhttp.mockwebserver)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Reading the Vigie API (JSON tree, no generated serializers needed)
  implementation(libs.kotlinx.serialization.json)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  // Home-screen widgets (Glance) and their refresh every half hour (WorkManager)
  implementation(libs.androidx.glance.appwidget)
  implementation(libs.androidx.remote.core)
  implementation(libs.androidx.remote.creation)
  implementation(libs.androidx.remote.creation.core)
  implementation(libs.androidx.work.runtime.ktx)

  // Notifications: Firebase Cloud Messaging (its config stays outside the repository, see above)
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.messaging)
  // Crash reports (Firebase Crashlytics), with the person's yes, from the release build with the Firebase config only: see buildTypes.
  implementation(libs.firebase.crashlytics)
  constraints { implementation(libs.firebase.sessions) }
  // Play services bring Fragment 1.1.0, older than the activity-result API needs (1.3.0): the release build's
  // lint stops on it (InvalidFragmentVersionForActivityResult). The app has no fragment of its own.
  implementation(libs.androidx.fragment)

  // The sea map: MapLibre Native draws the site's base map (OpenFreeMap, vector tiles) and the pins of the spots
  implementation(libs.maplibre.android)
  // MapLibre's HTTP client, given the base maps the app carries (data/BundledMap.kt)
  implementation(libs.okhttp)
  // Installs the baseline profile (src/main/baseline-prof.txt) when the app does not come from Google Play
  implementation(libs.androidx.profileinstaller)

  // Account sign-in: Android Credential Manager (passkeys on API 28+ and Sign in with Google)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services.auth)
  implementation(libs.googleid)
}
