- Android app: the map no longer stops when another background is chosen just as it reads its style. The towns' pills, when
  the map came to rest, and the wind's badges, once their layout was computed, could be read from the style before, which
  MapLibre refuses, and the app closed (seen once in 14 openings of the map on Android 8). They now wait for the new style,
  and are laid out again when it is there.
