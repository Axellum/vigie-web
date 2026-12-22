- Rain radar: while playing, the images computed between two measured ones are asked at the zoom of the radar's own grid at most
  (8, and 7 for North America's coarser one) and enlarged by the map: less than half the tiles for one place on a computer. When
  the server refuses one (the API draws so many a minute, for all the readers together), the site asks for no more of them for a
  minute and the animation goes from measure to measure, instead of asking again at every loop.
