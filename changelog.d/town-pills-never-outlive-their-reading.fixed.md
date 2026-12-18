- The weather pills of the home map at "now" no longer keep an old reading of the towns: the age of each town of
  `/data/towns-now.json` is checked each time a pill is drawn, a town read more than 2 hours ago draws nothing and its cell is
  read in full as before, and a snapshot the site says is no longer usable is dropped at once. The site also leaves out of the
  answer it serves the towns that grew too old while it kept it, gives no date when the API gives none, keeps a rain the API did
  not give unknown instead of zero, and no longer takes a missing day or night for day (it is worked out from the Sun). The short
  card of a town reads its cell again a minute after a failure and a quarter of an hour after a reading.
