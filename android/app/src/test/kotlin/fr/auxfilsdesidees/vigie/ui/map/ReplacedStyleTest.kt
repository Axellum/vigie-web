package fr.auxfilsdesidees.vigie.ui.map

import android.content.ContextWrapper
import android.content.res.Resources
import android.util.DisplayMetrics
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownPlace
import fr.auxfilsdesidees.vigie.data.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style

/**
 * What the map does with a style a newer one replaced. The map's resting listener may still hold the style before when a new
 * background is chosen, and the wind's badges may be laid out on it while their layout is computed: MapLibre then throws
 * "Calling getLayers when a newer style is loading/has loaded." (or getSource, addImages...). From a native callback the app
 * stops (seen once in 14 openings of the map on the emulator, Android 8, 2026-12-20).
 */
class ReplacedStyleTest {
  /**
   * A style built as MapLibre builds it, not loaded: the state of a style a newer one replaced (`Style.clear()`), the one its
   * `validateState` refuses. Built without MapLibre's native library and without a native map: `Style` only keeps the one it is
   * given, and a style that is not loaded never reaches it. Not a `java.lang.reflect.Proxy` of `NativeMap` either: on Java 17,
   * the CI's, a proxy class initializes the types of its methods, among them `Source`, which loads the native library, logs its
   * absence with `android.util.Log` and fails.
   */
  private fun replacedStyle(): Style {
    val nativeMap = Class.forName("org.maplibre.android.maps.NativeMap", false, Style::class.java.classLoader)
    val build = Style.Builder::class.java.getDeclaredMethod("build", nativeMap).apply { isAccessible = true }
    return build.invoke(Style.Builder().fromJson("{}"), null) as Style
  }

  /** A map that knows only its camera, at [zoom] over Chamonix. */
  private fun mapAt(zoom: Double): MapLibreMap {
    val transformClass = Class.forName("org.maplibre.android.maps.Transform")
    val transform = bare(transformClass)
    val camera = CameraPosition.Builder().target(LatLng(45.92, 6.87)).zoom(zoom).build()
    transformClass.getDeclaredField("cameraPosition").apply { isAccessible = true }.set(transform, camera)
    val map = bare(MapLibreMap::class.java)
    MapLibreMap::class.java.getDeclaredField("transform").apply { isAccessible = true }.set(map, transform)
    return map
  }

  /** Resources that give only the screen's measures, as the wind's badges read them. */
  @Suppress("DEPRECATION")
  private class ScreenOnly : Resources(null, null, null) {
    override fun getDisplayMetrics(): DisplayMetrics = bare(DisplayMetrics::class.java).apply { density = 3f; densityDpi = 480 }
  }

  /** A context that gives only those resources. */
  private class ContextOfScreen : ContextWrapper(null) {
    override fun getResources(): Resources = bare(ScreenOnly::class.java)
  }

  @Test
  fun `a style a newer one replaced is not read, and gives no town until the new style is there`() {
    val style = replacedStyle()
    assertEquals(false, style.isFullyLoaded)
    val towns = TownPicker.inView(mapAt(9.0), style, 1080, 2160, 3f, emptyList())
    assertEquals(emptyList<TownInView>(), towns)
  }

  @Test
  fun `nor with the beaches and ski areas of the site's lists`() {
    val chamonix = TownPlace("ski-chamonix", "Chamonix", 45.92, 6.87, TownKind.SkiArea)
    val towns = TownPicker.inView(mapAt(9.0), replacedStyle(), 1080, 2160, 3f, emptyList(), listOf(chamonix))
    assertEquals(emptyList<TownInView>(), towns)
  }

  @Test
  fun `the wind's badges are not laid out on a style a newer one replaced`() {
    // The badges of the style before went with it; the new style gets its own when it is there (its effect is keyed on it).
    MapLayers.showWind(replacedStyle(), emptyList(), 18, WindUnit.Kmh, bare(ContextOfScreen::class.java))
  }
}

/** An object of [type] made without its constructor: MapLibre's and Android's need the native library or the main looper. */
private fun <T> bare(type: Class<T>): T {
  val unsafeClass = Class.forName("sun.misc.Unsafe")
  val unsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
  return type.cast(unsafeClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, type)) ?: error("no $type")
}
