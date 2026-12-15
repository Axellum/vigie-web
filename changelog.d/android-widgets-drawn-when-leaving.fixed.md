- Android app: the page no longer stops for a moment after a read (on opening, on a pull to refresh, on a change of
  place). The home screen widgets were drawn again at once, on the thread that draws the page, which held it for about
  0.2 s each time; they now wait for the app to go and are drawn then, once whatever the number of reads, and show the
  new read a few seconds after the home screen comes back (about 3.5 % of the frames late while scrolling with pulls to
  refresh, now 0.1 %, on one phone).
