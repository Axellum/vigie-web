- The node of the weather grid is worked out exactly as the API does: a position half a step between two nodes went to the
  other node (San Sebastian found by the place search, 22 towns of the API's list), whose weather could differ by about a
  degree. The cells of the rain of the next hour and of the gusts follow the same rule.
