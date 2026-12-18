- Android app: the node of the weather grid is worked out exactly as the API does, as the site already does. A position
  half a step between two nodes went to the other node, whose weather could differ by about a degree: the cell of a town's
  pill on the map (San Sebastian, 22 towns of the API's list) and the cells of a route, for the forecast and for the rain
  of the next hour. The cells of a route now also stay within the poles and the antimeridian, as the API's.
