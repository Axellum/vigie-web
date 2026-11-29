/**
 * Writes the app's baseline profile on a phone: the classes and methods its start, its first place and its sea map run,
 * which the phone compiles ahead of time when it installs the app. Never part of the app. On a phone with Android 13 or
 * newer, plugged in with adb:
 *   ./gradlew :baselineprofile:connectedProfilingAndroidTest
 * then copy the `*-baseline-prof.txt` it writes (under baselineprofile/build/outputs/) to
 * app/src/main/baseline-prof.txt (android/README.md). It installs and uninstalls the profiling build
 * (`fr.auxfilsdesidees.vigie.bench`), never the app.
 */
plugins {
  alias(libs.plugins.android.test)
}

android {
  namespace = "fr.auxfilsdesidees.vigie.baselineprofile"
  compileSdk = 37
  defaultConfig {
    minSdk = 28
    targetSdk = 37
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
  targetProjectPath = ":app"
  buildTypes {
    // The app's profiling build: the benchmark build without R8, profileable from the shell.
    create("profiling") {
      isDebuggable = true
      signingConfig = signingConfigs.getByName("debug")
      matchingFallbacks += listOf("release")
    }
  }
  experimentalProperties["android.experimental.self-instrumenting"] = true
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}

kotlin {
  compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

androidComponents {
  beforeVariants(selector().all()) { it.enable = it.buildType == "profiling" }
}

dependencies {
  implementation(libs.androidx.test.ext.junit)
  implementation(libs.androidx.test.runner)
  implementation(libs.androidx.test.uiautomator)
  implementation(libs.androidx.benchmark.macro.junit4)
}
