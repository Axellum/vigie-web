- Android: the sea map draws its dark base map again. Since the site serves its own low-zoom tiles (#206), its style names
  them with a protocol only the site knows, and MapLibre Native asked for nothing: land and sea, no coast, road or name.
  The app now asks the site for the tiles its copy holds and OpenFreeMap for the others, and answers the copy's sprites
  and glyphs from its own assets.
