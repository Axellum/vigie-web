- Android app: when two refreshes of the home screen widgets meet (the half-hourly one and the one of a widget just
  placed), the places are read once and the widgets drawn once. Each refresh used to read the places and draw every
  widget, and some widgets went back to the older drawing after the newer one (on one phone with five widgets: 69
  pictures painted instead of 160 to 177). The widgets are drawn 0.4 s later than before, to gather such refreshes.
