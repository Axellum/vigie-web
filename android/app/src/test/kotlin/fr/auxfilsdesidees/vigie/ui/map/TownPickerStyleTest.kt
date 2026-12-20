package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownPlace
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style

/**
 * The towns of a map whose style a newer one replaced. The map's resting listener may still hold the style before when a new
 * background is chosen: MapLibre then throws "Calling getLayers when a newer style is loading/has loaded." from a native
 * callback, and the app stops (seen once in 14 openings of the map on the emulator, Android 8, 2026-12-20).
 */
class TownPickerStyleTest {
  /**
   * A style built as MapLibre builds it, not loaded: the state of a style a newer one replaced (`Style.clear()`), the one its
   * `validateState` refuses. Built without MapLibre's native library: nothing of the native map is called.
   */
  private fun replacedStyle(): Style {
    val nativeMap = Class.forName("org.maplibre.android.maps.NativeMap")
    val native = Proxy.newProxyInstance(nativeMap.classLoader, arrayOf(nativeMap)) { _, m, _ -> error("the native map, ${m.name}") }
    val build = Style.Builder::class.java.getDeclaredMethod("build", nativeMap).apply { isAccessible = true }
    return build.invoke(Style.Builder().fromJson("{}"), native) as Style
  }

  /** A map that knows only its camera, at [zoom] over Chamonix: made without its constructor, which needs Android's main looper. */
  private fun mapAt(zoom: Double): MapLibreMap {
    val unsafeClass = Class.forName("sun.misc.Unsafe")
    val unsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
    val allocate = unsafeClass.getMethod("allocateInstance", Class::class.java)
    val transformClass = Class.forName("org.maplibre.android.maps.Transform")
    val transform = allocate.invoke(unsafe, transformClass)
    val camera = CameraPosition.Builder().target(LatLng(45.92, 6.87)).zoom(zoom).build()
    transformClass.getDeclaredField("cameraPosition").apply { isAccessible = true }.set(transform, camera)
    val map = allocate.invoke(unsafe, MapLibreMap::class.java) as MapLibreMap
    MapLibreMap::class.java.getDeclaredField("transform").apply { isAccessible = true }.set(map, transform)
    return map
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
}
