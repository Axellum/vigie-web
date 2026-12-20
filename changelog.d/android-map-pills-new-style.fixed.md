- Android app: the map no longer stops when it comes to rest while a new style is loading. Just after another background was
  chosen, the towns' pills could be read from the style before, which MapLibre refuses, and the app closed (seen once in 14
  openings of the map on Android 8). The pills now wait for the new style, and are laid out again when it is there.
