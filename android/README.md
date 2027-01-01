# Vigie for Android

A first, small native app that reads the public Vigie API, in French. Its tabs: the weather and the official warnings
of a place (Accueil, and its Détails), a frise of the next 24 hours (Heures), and what one goes
out for (Sorties): the beaches of the spots followed near it or those around it (Mer), its ski areas (Pistes), and the saved trips.
The user chooses the places and their spots; two home screen widgets show one of them. It is not on any store.

- Kotlin and Jetpack Compose, one module (`app`), package `fr.auxfilsdesidees.vigie`.
- Minimum Android 7.0 (API 24), compiled and targeted for Android 17 (API 37). OpenGL ES 3.0 required (the map;
  without it MapLibre stops the app), so Google Play offers it only to the phones that have it. The app trusts
  Let's Encrypt's roots ISRG Root X1 and X2 (`res/raw/`, `res/xml/network_security_config.xml`) beside the phone's:
  the site's certificate comes from Let's Encrypt, and Android 7.0 does not carry ISRG Root X1.
- Data: `GET /v1/point`, `GET /v1/vigilances?lat&lon&lang=fr,en`, `GET /v1/activities/overview` and
  `GET /v1/activities/{spot}?days=3` (the first spot) of `https://vigie.auxfilsdesidees.fr`, plus
  `GET /v1/avalanches?lat&lon&cell=0.01` at the place's `0.01°` grid node when that node sits within `0.0121°` of an
  avalanche massif outline (decided on the node alone, never on which side of a border the place is on; the phone picks
  the place's own massif locally from `assets/avalanche-regions.json`, EAWS outlines CC0 and Météo-France BRA massifs
  Licence Ouverte 2.0); for the beach shown on the
  Mer tab, `GET /v1/surf/spots/{spot}?days=3`, `GET /v1/activities/{spot}`, its sea floor
  `GET /v1/surf/spots/{spot}/seabed` (once a day at most), and at its point `GET /v1/point` (the water and the weather
  of the beach, once an hour at most) and `GET /v1/sea/places?type=bathing` (once a day at most); and
  the site's place search `GET /data/places.json?q=` (GeoNames, CC BY 4.0, credited under the search), which also
  names the place « Ici »
  (`?lat&lon`, the nearest town); for the sea map, `GET /v1/activities/overview`, `GET /v1/surf/overview` and the site's
  base map `GET /data/basemap/dark.json`, whose tiles, fonts and icons come from `tiles.openfreemap.org` (it sees the
  area shown, as any web map does), or, when chosen, the IGN's plan and photographs from `data.geopf.fr` (the same);
  when turned on in its menu, the site's wind measured `GET /data/wind.json?bbox=` (whole degrees around the
  view, again after 6 minutes) and rain radar `GET /data/radar.json?area=` with its tiles `GET /data/radar/…` (again
  after 5 minutes), on France with the rain nowcast PIAF of the next hour `GET /data/radar/france/nowcast` and its
  tiles `GET /data/radar/france/nowcast/tiles/…` (asked with the radar), all Météo-France's, never `/v1/point`; unless turned off there, the weather « now » of every
  town of the site's list in one answer, `GET /data/towns-now.json` (about 70 kB, again after 5 minutes; it says nothing of where the
  map looks), and `GET /data/towns.json?at=` for the towns in view it does not hold, for the other moments, and once an opening for the
  view at hand, which the phone keeps (the cells of the site's grid the towns fall in, 40 at most a request, again after a
  quarter of an hour); when turned on, the forecast wind of the hour, `GET /data/wind-field.json` (again after 10
  minutes or when the hour turns) and the images of the grids the view needs, `GET /data/wind-field/…` (the world's
  always, Europe's and France's once close enough, each read once), drawn as trails only while the map is shown; when
  turned on, the map of the tides: `GET /data/tide-field.json`, the grid of the model `GET /data/tide-field/grid.bin` (the
  whole world, or the box in view once close) and the hours of ten ports of France, `GET /data/tide-ports.json` (again
  after 10 minutes). For
  the beaches of Mer and the Pistes tab: `GET /v1/beaches` and `GET /v1/ski/areas` around the place (its point at two decimals, once
  a day), `GET /v1/point?marine=true` at a beach shown, `GET /v1/tides` and
  `GET /v1/sea/places?type=bathing` at a beach of mainland France, `GET /v1/points?at=lat,lon,elevation` at the top and
  the foot of an area shown, both in one request (`GET /v1/point?elevation=` for each from a server that does not take the
  altitude), and `GET /v1/avalanches` there; for « J'y vais ou pas ? » at a place that is at no beach, `GET /v1/point` and
  `GET /v1/vigilances` at the `0.01°` node of the nearest followed beach, when it is within 60 km or kept there from afar (again after 15 minutes), found with the list of the
  spots and `GET /v1/beaches` around each followed place of France (once a day), which the settings of the Accueil read too, wherever the place is.
  Nothing is sent but the search typed and the coordinates of the places; the choices stay
  on the phone (the app's private preferences); no account, no tracking. Crash reports
  leave only with the person's yes ([below](#crash-reports)). A place with a bell (below) is one
  exception: its name and point go to the site, with the phone's notification address. A phone linked to an account
  (below) is the other: the site keeps its notification address with the account.
- The frame (chosen by the author: on 27/11/2026 among three sketches, nothing fixed around the page, no bar at the bottom; on
  31/12/2026, from one edge of the screen to the other, `ui/PageFrame.kt`): no card around what is read, 12 dp on each side, a
  thin line at the end of each part, and what slides sideways goes on to the edge (`LocalBleed`, none in a sheet nor in the small
  Accueil of the settings). The page passes under the clock of the phone, which has a small plate behind it, as the icons and the
  three buttons: never a band. The head of the page holds the place (and a dot per followed place on the
  Accueil), « Relevé à 14 h 36 » (on a line of its own when the read is old or failed), the mark of the warnings (a
  green check when none is in force; not read, or no source here: a line of words too) and the gear, over the bar Accueil · Détails · Heures · Sorties. Everything scrolls; a tab is changed at the
  top of the page.
- « Réglages », one page a subject (the author's choice of 31/12/2026): Lieux (and from there Plages et spots, Domaines skiables),
  Alertes (the bell of each place, « Mes alertes », then Déjà reçues), Trajets réguliers; Accueil (its blocks, each opening its own settings: Heures, Jours,
  Jour et heures), Pages (the bar, the opening page, what the Détails and the Mer show, what a touch opens, the screen left alone), Apparence,
  Unités; Compte et confidentialité; then the version, the terms and the source code on one line. `SettingsPlacesTest` lists every field of
  `AppSettings`, `AppColors` and `HomeLook` with the page that changes it: a new one fails there until it has its page.
- Places and spots: the first launch asks for a place (search, or the phone's approximate position rounded to about
  1 km, asked only when touched), then offers the nearest spots, those within 60 km ticked (three at most). Later, the
  gear in the head of the card opens « Réglages », then « Lieux »: the followed places (touch one to show it, drag it by its
  handle, pencil for its name, its icon and its picture, cross to stop
  following it, « Ajouter un lieu », also in the menu of the places on the Accueil), then « Plages et spots » (the spots of a place, the
  curve puts one first: the frise draws it, and the nearest other ones) and « Domaines skiables ». Accueil and Détails swipe between the places; Heures and Mer show the place shown last. The
  search puts the places of France first (the site ranks equal matches by population).
- « Enregistrer l'endroit où je suis », first in « Ajouter un lieu » ([`KeepWhereIAm.kt`](app/src/main/kotlin/fr/auxfilsdesidees/vigie/ui/KeepWhereIAm.kt)),
  makes a place of the position read then (ten minutes old at most, rounded to about 1 km), named by the user, with the spots near it. It stays there.
- « Ici » follows the phone: « Utiliser ma position », « Suivre ma position » in « Ajouter un lieu », makes the place « Ici » (one at most), whose point is read again
  each time the app comes to the front, then every 5 minutes while it stays there and when a page is pulled down, once a
  minute at most once the phone gave one (approximate permission only, never in the background; Android itself blurs it by a kilometre or two;
  « Ici » moves from 3.5 km on), rounded to about 1 km, and named by the site's nearest town (« Ici · Sainte-Anne »; « Ici »
  alone while the site names none). It keeps its key wherever it goes, so its page and its widgets follow it, and the
  hours are those of the place. Once its position is 30 minutes old (the app closed, the location off), the head of the
  card says of when it is (« Position de 14 h 05, il y a 2 h ») and its widgets name it by that hour (« Ici à 14 h 05 ·
  Sainte-Anne »). When it moves with a bell, the app tells the site so (`moved`), and the warnings already in force there are
  notified once. Its spots follow it too: those more than 60 km away wait aside and come back when the
  phone does; in a new place without any of them, the nearest spots are followed. The « Ma position » of before (a
  point taken once) becomes « Ici » at the first start of this version, with its spots, its bell and its widgets.
- Official warnings: those of the place's exact point (`/v1/vigilances`: an area that holds it, a river section within
  5 km; in France Météo-France and Vigicrues), never `local_alert_level` of `/v1/point` (a level Vigie works out over a
  wide radius, not a warning). Read and worded as the site's widget does (`src/lib/widget/model.ts`, `text.ts`), so the
  family says the same thing: a banner in the head of the card on Accueil and Détails (the highest level, its
  phenomena, until when, « +1 » for the others), touched to open every warning with its period, its area and the
  issuer's bulletin; a mark in the head on every tab, but over the banner that says the same (a green check when none is in force, « Aucune vigilance en
  cours » for a screen reader; grey when none is read; the colour of the level, touched to open them, when some are); a « Vigil. » row in the frise draws each warning over its hours (a river in flood has none: the
  banner says it). The end shown is `ends_utc`, else `expires_utc` (the end of the bulletin), as on the widget.
- Accueil, in the card under its head: the home page of Vigie's Home Assistant card (`vigie-card.js` of the API), redrawn
  natively in the card's dark colours so that both show the same thing (`ui/board/`). The weather now (its icon, its
  temperature on the ramp, its words, feeling, humidity, wind) with the highest gust of the next hours, the pressure and
  its trend, the air and the UV, the next sunset and sunrise; the rain of the hour (PIAF's 5-minute bars in France, else
  four 15-minute steps; « non lue » past 30 minutes, as elsewhere in the app); the strongest line of the season
  (avalanches, a drought from « alerte », pollen); the next 24 hours by 1, 2 or 3 hours as the width allows (sky,
  temperature curve, rain and its chance, wind) and seven days at most (highest and lowest curves, rain, wind and gust
  over a whole day, the hours of sunshine under the icon), each column tinted by its sky (« Lueur »: a day's share of
  sunshine over its daylight when the answer gives it). The icons are the card's SVG, copied by
  `tools/family_icons.py` (`--check` tells whether the copy still matches a card). Forest fires, which the card's season
  line also reads, come from another answer the app does not read yet. Under the days, a line names their rainy
  nights (`night_rain`, ADR 0128 of the API), which the icon of a day does not show.
- The blocks of the Accueil (`data/HomeLook.kt`): those above, in that order, are the first Accueil and stay as they are
  until one asks otherwise. « Personnaliser cet accueil », under it (and Réglages, `ui/HomeLookScreen.kt`), adds, removes
  and moves blocks, starts from four ready-made pages (Météo, Surf, Plage, Montagne) and can keep them for one place.
  The added blocks (`ui/HomeExtraBlocks.kt`): a day and its hours, the frise of Heures itself (`ui/DayScreen.kt`); the
  tide, the water, the surf and the swell of the first beach followed; the 0 °C, the avalanches and the snow ahead of the
  area kept or nearest. They read what the Mer and Pistes pages read, only when shown; a block with nothing to say at a
  place leaves its room, and the settings say why. How the hours and the days are drawn is behind their block (`ui/HomeStripScreen.kt`), as are the lines of the day and its hours. The same page lists the followed beaches over 60 km away, which « J'y vais ou pas ? »
  does not answer for (`GoOrNot.onHome`), each with a switch that keeps it there all the same; one that is kept
  is on the list at any place, however near, to be taken back: they alone at a place that is itself at a beach or whose Accueil is without the block.
- The saved trip of « J'y vais ou pas ? » is answered for a trip that leaves now, or, from the lead time of its schedule on, for that
  departure, whose hour is told (`RouteStore.nextDeparture`): the server is asked for the weather and the warnings of that hour. The small
  card « Trajet à venir » above the blocks is for what the answer does not tell of (`GoBlock.small`): the way back, or another trip.
- Détails, as in the card: a tab of the bar only when the place has details (the rain tile of the Accueil opens it; a
  swipe still changes the place). While neither rain, hail, lightning nor a gust of 50 km/h comes within 6 hours, one calm card
  (« Pas de pluie prévue avant 18 h », the gusts, the hail and the visibility, « Me prévenir ») stands for the sentence, the periods, the
  bars by 5 minutes and the quarter hours (`DetailsBoard.calm`). As soon as one comes by any of the sources, or when it is not known, another card takes its place: the
  rain or the storm, how strong, how much and until when, how long the strong gusts last, the strongest one and its hour, the hail and the freezing rain (`DetailsBoard.coming`); under it one drawing of the rain close by, the
  radar by 5 minutes then AROME-PI by quarter hour with its gusts (`DetailsBoard.near`), the 48 hours and the chances; the periods of the rain and the sunshine of the days open
  at a touch. The bells of the gusts and of the hail are under that drawing: while it is away, the card of a calm place says which of the two alerts are set, with their bells, and a new one is set in « Mes alertes ».
  « Tout garder dans les détails », in the settings of the Accueil, off at first, has all of it at any time: the rain until the first noon 12 hours ahead in a few periods
  (« Sec → 14 h 50 », « Pluie faible », « Accalmie »), the hour to come by 5 minutes, AROME-PI by quarter hour (gusts and
  their peak, periods of precipitation, hail and visibility), 48 hours hour by hour (sky, rain, its chance, wind) and the
  chances of the ensembles PE-AROME within 25 km by window of 3 hours, then, in one line, who the values are from, unfolded with the models, the
  time of the run of AROME-PI and the credits (`ui/board/DetailsBoard*.kt`).
- Mer, as the Sea page of the Home Assistant card (`pageSea` of `vigie-card.js`, the sketch chosen on 2026-11-27), in
  the card under its head: a tab per followed spot of the place (« Corsaires », « Côte des Basques »), then for the
  beach shown its name, whether the sea rises or falls, the next high or low water and the coefficient, the water; the
  card's living scene of the beach (`seaPanorama`, sketch B chosen by the author on 2026-12-20) at the hour chosen, its
  crests at the period and the height of the waves, the water on the sand with the tide, the wind, the clouds, the rain,
  the night and the gauge of the tide, standing still out of sight, in the background or with the phone's animations off
  (`ui/board/SeaScene*.kt`; where the beach is drawn, below, that drawing takes its place); the ribbon of its 72 hours, whose title opens the Heures page, as the card's Sea page
  (`marineRibbon`, sketch C chosen by the author on 2026-12-20): the tide with its high and low waters, its coefficients
  and the baïnes in orange, the swell an hour a bar in the colour of the note of Vigie (pale at night), the wind and its
  gusts (those of the weather at the beach where the spot has none, as in the sentence, the tables and the tiles of Surf
  and Vent: `SeaScene.windAt`, `gustAt`), the nights; one cursor, moved by a finger, the arrows of its pill or « Maintenant », and the tiles read the
  hour it is on; under it one line of that hour, the sky, the air, what it feels like, the rain and, where the beach is
  drawn, the height of the water (chosen by the author on 2026-12-30); for who asks for it in « Pages » of the settings
  (« Mer : tableau heure par heure »), the card's table of the hours (`marineTable`: air, rain, wind, gusts, waves, tide) centred on
  that hour, a touch on a column choosing it; six tiles (waves and the state of the sea, swell, wind and whether it
  blows from the sea or the land, the baïnes from three hours before to three hours after low water on the coast from
  Charente-Maritime to the Basque Country, the class of the water of its monitored bathing site, its lifeguards, else
  the sun), shorter words when one would be cut; the four activities with their verdict, their best slot or why, and
  their 24 hours; then, in one line that unfolds, who the values are from (`ui/board/SeaBoard*.kt`). The card's three tabs of the beach, Plage,
  Surf and Vent, share the ribbon. Surf (`pageSurf`, the third piece of sketch B): the round of the beach with the swell
  and the wind turned to where they come from, the note of Vigie of the hour, the swell's angle and the wind against the
  shore, four tiles, the beach in section from its survey with the water at the tide of the hour and where the waves
  break (the card's rule of thumb, an estimate), its heights five times its distances on every beach, the distances
  counted from the edge of the water (drawing chosen by the author on 2026-12-27; a gap of 50 m at most joined by dashes,
  a wider one hatched, « non mesuré »), its detail at a touch with the depths, the profile to draw among those of the
  survey and its credit, where the waves come from in words (on a round of its own
  only when the way the beach faces is not known), what the profile says and the days, the best hour of the 72
  beside their title when it falls on a day without a box (`ui/board/SeaSurf*.kt`). Vent (`marineWind`): the wind, its
  gusts, their spread and the wind sea and the round, in km/h or knots (`ui/board/SeaWind.kt`). Since 2026-12-30 (the
  author) these two tabs have one round and one frieze, the ribbon, the activities are on Plage alone, and the card's
  table of the wind comes with the one of Plage, for who asks for it in the settings. A beach is read when it is shown, its copy on the phone first
  (`data/Beach.kt`, a folder of its own): again after 10 minutes, or after a minute when the place is read again. Its
  water, and the weather at the beach that comes in the same answer, is asked once an hour at most, since `/v1/point` is
  limited per address on the public server, its bathing site and its sea floor once a day. A copy shown because the read
  failed says how old it is.
- Sorties, for the sea, the mountain and the trips (the author, 2027-01-01; `ui/OutingsTab.kt`, `ui/board/OutingsBoard.kt`): a card each,
  with its drawing, the answer of « J'y vais ou pas ? » and the three figures of its page, which a touch opens. A place that has one page of its
  own and nothing beside it (no saved trip, no beach or area followed elsewhere) opens on that page; « ‹ Sorties » and the back of the phone
  lead to the cards. A beach or an area followed elsewhere comes by the rule of the Accueil: within 60 km, farther when it is switched on. A saved trip has its answer, the
  rain along its way and its hours, read by who has an account for the first five; a touch opens it on the map. What is shown is chosen at the foot of the page or in Réglages, Pages.
- Mer and Pistes around a place (the sketches chosen by the author on 2026-11-28; one page for every beach since 2027-01-01, the
  author): where the place follows no spot, « Mer » has the beaches of the catalogue when a sea beach is within
  3 km; « Pistes » comes when a ski area is within 15 km, beside « Mer » where both are near. Mer: a chip per beach kept (the star, kept on the phone),
  else three near ones, the first of them on the open sea, and « + n autour » for the list of the beaches within 14 km with how far
  and where they are and their star (`ui/BeachesPage.kt`). A beach has the page of a followed spot (`ui/board/SeaCoverView.kt`): the
  picture, its name on it, the ribbon of 72 hours, the hours under it, one cursor for all (`ui/board/ListedBeach.kt` makes its
  `Beach`). Its weather and its tide (mainland France, open sea) are its own; its waves hour by hour are those of a surf spot within
  8 km, which the page names, else only those read now: no row is drawn then. A tide of less than half a metre has no curve, a beach
  that is sheltered or not judged neither waves nor tide. Pistes: a chip per area kept (else the nearest) and the next one,
  « + n autour » for the list; an area shows its lifts and heights, a sentence (the top and the foot now, the avalanche
  level at its heights, the snow to come), the mountain in section with the ribbon of its 72 hours, moved by a finger (no button plays
  them: a player stays on the map) and a line of the wind and the feels-like, which it does not draw, never folded, the snow on the ground, the bulletin (the
  levels by height with the area's top and foot, the slopes of each problem, two highlights, the trend, a link to the
  whole bulletin), 24 hours at the top and at the foot with the 0 °C, 7 days at the top with the fresh snow; the two
  blocks of the top and the foot, and the tile of the 0 °C, stay only where no section can say them
  (`ui/board/NearbyBoard*.kt`). The hours and the days are the Accueil's columns. Each read is asked when its page shows
  it, its copy on the phone first (`data/Nearby.kt`, a folder of its own, two days at most): the catalogues once a day,
  a beach every 10 (its tide every 30), an area every 15 and its bulletin every 30, after a minute
  when the place is read again; their `/v1/point` wait for a share of their own, four a minute. The top and the foot
  of an area are one read of `/v1/points` at their two heights, one turn of that share; a server whose answer does not
  give the heights asked, or not their hour by hour temperature (`temp_hourly`, for the curve of the days at the top), is
  read as before, a `/v1/point` for each end, until the app is started again: that first answer costs one more turn of
  the share (three for the first area instead of two), so vigie-api #466 goes on the server before this app is offered.
- The drawn places (`ui/scene/`, `ui/board/DrawnBlocks.kt`): the Pistes page of twenty-five ski areas (and their sheet on the
  map) opens on their mountain, and twenty-seven beaches are drawn, as the site draws them, for a place followed within 1 km of
  their sand, on their own page in Mer and in their sheet on the map, and for a surf spot within 1 km, under the name of the beach drawn: the code of the site's `src/lib/scene/` written again in Kotlin on the phone's canvas, with its data, its
  chance and its light. The mountain follows the hour of the section under it, the beach a ribbon of its own 72 hours, in Mer that of the page, where it takes the place
  of the living scene, the height of the tide its gauge gave being in the line under the ribbon (`SeaScene.line`); where it cannot be made, the scene comes back;
  the sky is the forecast's; what falls on a mountain is what its page says falls at the foot (`MountainSection.falling`, read by
  the sentence, the section, the ribbon and the drawing alike), not the code of the hour, with the snow of the summits over it where it
  falls on the top alone (`DrawnScenes.snowAbove`): it stops over some height, near the 0 °C level when it cuts the slope, else half way up, turning to rain little by little there; until the foot is read nothing falls on the village, and the words are those of the top (« Neige en haut »).
  A village drawn more than 50 m above the foot (Avoriaz, Tignes, L'Alpe d'Huez, La Mongie) has that snow too where it stands over that height, and the relief no limit (`DrawnScenes.mountainWeather`); the words, which are of the foot, stay.
  In the hour under way the radar goes before the amounts of the forecast (`MountainSection.mmNow`): read at the foot, it says whether something falls at both ends, whose temperatures only tell snow from rain, as long as the weather code it set (an hour from the read); an amount that is not given is not a dry hour.
  Rain that freezes is rain whatever the cold and however little of it there is, under its own name (« Pluie verglaçante »). The snow on the ground starts at the altitude of the snow model already read, and the waves are those of
  the nearest spot within 8 km, hour by hour, else those read now, kept for every hour and said to be, else a calm sea, said
  too; an old forecast says when it was read; a sheltered beach is drawn calm, and the level of the sea does not follow the tide, as on the site. Three reads the app already had are asked for the drawing, while it shows: the list of the spots (once a day),
  the hours of that spot (every ten minutes), and the snow between the village and the foot of the area where the village is the
  lower (Gavarnie, Chamonix, Gresse; every hour). An hour is painted
  in layers out of the thread of the screen, one at a time and at most 1,100 pixels wide, then a frame only lays them
  down; the scene moves and stops as that of Mer does. A drawing that cannot be made leaves its page as it was without one.
- The real places (`ui/scene/place/`): seventy-five views, the very files of the site (`assets/scene/place/`, 8.4 MB, all of them in the
  installation), made from the relief, the ground, the buildings and the trees the IGN measured; the code of the site's
  `src/lib/scene/place/` written again. A view is seven wide for four high: a wider box draws it higher and cuts it (`StillPicture.kt`).
  What each is read into, its trees, its shore, its colours and its ground at four hours are checked against the site's own figures
  (`e2e/fixtures/place-scenes.json`, written by `src/lib/scene/place/app.test.ts`), as are the light, the colours and the
  chance (`e2e/fixtures/drawn-scenes.json`, written by `src/lib/scene/reference.test.ts`, and `mountain-falls.json` for the snow of the summits, written by the site's
  `src/lib/mountainEnds.test.ts`); the strokes are not (the waves, the clouds, the houses, the boats): changed on the site, they are to be
  changed here by hand, no test says so. Another place is its file in `assets/scene/place/`, its style in `Styles.kt` and its line in `DrawnScenes.kt`.
- The cover of a drawn place (`ui/Cover.kt`, `SeaCover*.kt`, `SkiCover*.kt`, chosen by the author on 2026-12-31): on a phone held
  upright, Mer and Pistes open on the drawing itself, up to 560 dp high and under the status bar, with more sky over it (`Room` of
  `Stage.kt`: the drawing keeps its scale, and without a room it is painted as before) and, for a mountain, some ground under it. On it are the place
  and its buttons, the beaches or the ski areas, the weather of the hour of the ribbon, the answer of « J'y vais ou pas ? » (for now only, and for a mountain
  in the season of the snow) and three figures; the pages and the rest are in the card under it, which does not say
  them again (`SeaBoard.tiles(covered)`, `SkiCover.tiles`), and the section of the mountain is folded. A veil under the words follows the light of the
  scene (`Cover.veil`). A tablet, a phone laid flat, a low split screen, a place without a drawing or one that cannot be made keep the page they had.
- The places nobody drew (`BeachKinds.kt`, `MountainKinds.kt`): every other ski area and beach by the sea of France has on the same pages
  the real view of another one, of its coast or of its range or, where none is told apart, of its sort (twenty-five of the views), under its
  own sky; the line of the credit says it is another place, unless the view was taken at that very one. Outside France nothing changes. Which one is given is held to the cases of the site (`e2e/fixtures/scene-kinds.json`, read by
  `src/lib/scene/kindCases.test.ts` and `SceneKindsTest.kt`), so that a rule, a kind or a file changed on one side only fails on the
  other. Two things are not as on the site: the towns the app carries are not read for it, so the sea front of a town is drawn but
  never chosen; and it asks nothing more of the network, so the waves of such a beach are those read now, kept for the other hours and said
  to be. « J'y vais ou pas ? » on the home page has the drawn places only. One more kind is an entry of `BeachKind` or of `MountainKind`,
  its view in `assets/scene/place/`, its style in `Styles.kt`, and the fixture.
- The towns (`TownScenes.kt`, `TownStage.kt`, `TownCity.kt`, `TownVillage.kt`, `TownCountry.kt`): three landscapes made up for the app, a city, a village and
  the countryside, for a place of mainland France or of Corsica that has neither a beach nor a mountain; the line of the credit says they are made up. They have no file:
  all is drawn on the phone's canvas (`TownMarks.kt`), for the season of the date, under the sun, the moon and the weather of the place, with snow on the ground when
  `SceneAsk.snowFromM` is given. They look south and hold the whole way of the sun. `DrawnTowns.at` chooses by the people who live around, without asking a server anything: the towns are
  in `assets/scene/towns.bin`, written from the site's `data/places.tsv.gz` by `tools/town_list_asset.py`. The site does not have them.
- The places seen from the air (`AerialPlaces.kt`, `ui/scene/aerial/`): the old harbour of Honfleur, the old town of Bonifacio and the palace of Versailles,
  over the Accueil of a place within 4 km, before any beach. Their files (`assets/scene/aerial/`, 0.4 MB) are of the sort of the real places, with what was modelled by hand over
  what the IGN measured, and are read by the same code; the ground is painted by the same too, seen from higher (`FromAir`). The houses, the trees, what the water gives back, the people,
  the boats, the fountains and the birds are theirs. Snow lies on all that looks up as soon as it falls there. People are always on their way there, so these are drawn
  thirty times a second, as the rain is (`DrawnPlace.lively`). The ground and the water are checked against the figures of the engine the places were made with (`aerial_places.json`,
  `AerialReferenceTest.kt`); the strokes are not. The site does not have them. Another one is its file, and its style and its line in `AerialPlaces.kt`.
- The sea of a beach of the list: the waves and the tide are shown at a beach on the open sea only (`exposure` of `GET /v1/beaches`, France);
  sheltered, not known or by a lake, a beach has its weather alone. Where the
  answer does not judge a beach by the sea (an older API, another country), its sea is shown as before.
- The sea map, as the site's `/sea` (the sketch chosen by the author on 2026-11-28): the map button in the head of the
  card, next to the gear, opens it on the place shown (France when there is none). The site's dark OpenFreeMap base map,
  its names in French and its land and water in the site's colours, drawn by MapLibre Native (about 13 MB more on the
  phone). A dot per spot of the activity chosen (Surf, Kite / wing, Bateau, Pêche à pied) in the colour of its verdict
  (`/v1/activities/overview`), and, as on the site, a label of the hour for those the map has room for, the best first: the swell and its period for
  surf (`/v1/surf/overview`), the wind and where it blows for kite and boat, the stage of the tide for fishing, and the
  arrow of the tide on all. A search of
  the spots of the map and of the site's towns, the phone's position on request (asked when touched), a legend, and
  the credits of OpenFreeMap, OpenMapTiles and OpenStreetMap, touched to open the copyright page. The pins are read
  again when the map opens after 10 minutes; the base map once (`data/SeaMap.kt`, `ui/map/`). The app carries both
  styles (the dark plan and the IGN's plan), their sprites, the IGN plan's TileJSON and the glyphs of their fonts for
  French text (`assets/map/`, about 2.3 MB, copied by `tools/basemap_assets.py`; `data/BundledMap.kt` answers MapLibre's
  requests for them): the map is drawn at once, before the network answers and without it, from the last style read
  (kept on the phone) or the app's own, then read again once from the site and shown again only when it changed; the
  tiles still come from the network, or from MapLibre's own cache of those already seen. The last verdicts and figures
  of the spots, and the last six answers of the towns' weather, are kept on the phone (`data/MapCopies.kt`): the pins
  show at once when their copy is younger than 3 hours (not asked again when younger than 10 minutes), the towns' pills
  when theirs is younger than 12 hours, then both are read again; without network the pins say when they were read.
  The same reads are done before the map is opened (`data/MapWarm.kt`): once after the app is installed or updated,
  when the phone has network, and with the widgets' half-hourly refresh when their copy is older than 2 hours (the
  style only when none was read yet; the towns' weather of the followed places' cells). The app's reads go through one
  OkHttp client (`data/Http.kt`) with a disk cache of 40 MB that keeps each answer as long as the server's
  `Cache-Control` says (the forecast wind's images a day, the site's answers a few minutes), never longer; MapLibre
  shares its connections without that cache, and keeps 150 MB of the tiles seen (50 MB by default). MapLibre is made
  when the screen is idle after its first frame, not when the map opens. A touch on a spot, a
  followed place or a town of the base map opens its sheet from the bottom (half the screen, or most of it pulled up):
  the beach as the Mer tab draws it, or the town's weather as the Accueil (`/v1/point`), read when it opens and again
  after 10 minutes. The official warnings over a town or a ski area have their own read: they show when the weather
  fails, and those of the last read stay as the last known when theirs does. A beach has « À la plage » over its weather, as the Home Assistant card and the site do (the next two
  waters of its pill, its waves, its water, its UV, the class of its bathing water; `BeachPartView`), nothing of the sea
  for a beach of a lake; a ski area has the depth of the snow at its top with the day of Météo-France's model. Its star
  follows it, in the followed places the app already has (`data/Favourites.kt`): a spot joins the nearest followed place within 60 km, else it comes with its town (the site's, as « Ici »), which becomes a
  followed place; a town is followed alone. The Accueil, the Mer tab and the widgets read it as any other; a note says
  where it went, with « Annuler » for 6 seconds. A followed spot has a star in place of its dot. A followed place has a pill
  among those of the towns, first of all, with its name and a star, in the stead of the town, the beach or the ski area it was
  followed at, whose tide or snow it has (`ui/map/KeptPills.kt`, the rule of the site's `keptPlaces.ts`); its name and a star alone
  while the towns are off or its weather is not read. The map's reads of `/v1/point` keep to 4 a minute (`data/PointGate.kt`), under the server's 10. Only
  the search stays at the top: everything else is under one button at the foot of the map, whose menu has a page for
  each part (the activity, the rain radar, the wind measured and forecast, the towns' weather, the base map, the legend
  with every source); the radar's frise of time (Play and the slider) shows at the foot of the map only when chosen
  there, and the credits stay on the map in short. The menu's page « Fond de carte » puts another base map under the pins: the IGN's plan (its own style and colours,
  France and its overseas departments), or its aerial photographs under the dark plan's names, the dark sea over them
  (out at sea the IGN serves white pictures). Licence Ouverte 2.0, no key; the credits follow the base map. The choice
  is kept on the phone; when the IGN cannot be read, the map stays on the dark plan and says so.
- The map of the tides, as the site's (the sketches chosen by the author on 2026-12-22), turned on in the menu of the sea
  map. It answers one question at a time: « Maintenant » (the sea in sand where it is low, in blue where it is high, the
  line of high water and the way it goes), « Quand ? » (the hour of the next high water, line by line), « Combien ? » (how
  far the water rises). The colours stop at the coast the base map draws, on the three base maps; ten ports of France
  carry their own hours or range, and a touch on one opens its curve. The bar at the foot says it in one sentence, with the
  key, ▶ and the slider (hour by hour, two days). Its « i » opens the page of the menu: what the weather adds at the tide
  gauges, why the tide is this strong (the Moon and the Sun seen from above) and two weeks of estimated coefficients,
  which are not the official ones of the SHOM. While the tides are drawn the other layers but the towns step back, « Les remettre »
  brings them back, and none of the choices kept on the phone change; turned on from close, the map steps back to show a
  whole sea. Everything is worked out on the phone from the grid (FES2022, AVISO), away from the main thread.
- The hours tab: for today, the 24 hours from now; for the next two days, from 6 h. Rows: sky, temperature, rain and
  wind from `hourly` of `/v1/point` (ADR 0040 of the API; when it is missing, the tab says so and shows the rest), the
  official warnings of the place, then the tide, the coastal warning (« Côte ») and three activities of the first spot. Touch or drag it: the reading under it
  follows the finger. Night hours are shaded and show no verdict.
- Offline: the last good read of every followed place is kept on the phone (the texts the API served, the overview cut
  down to the place's spots, in the app's folder that the phone's backup leaves out). It shows at once at the next
  launch while the network answers, and stays when it does not, with when it was read, in the head of every tab: « Données
  d'hier 18 h 05 · Pas de réponse du serveur… ». A failed or unreadable read never replaces it; a place no longer followed loses its copy.
  The official warnings have a read of their own: when the weather alone fails, those just read take the place of the ones in the
  copy and are said as of now, « none in force » too, beside a weather that keeps its age and its error; a page already open has them
  as soon as they are read, and without any weather to show, the page of the failure says them. A place that moved (« Ici ») never gets
  those of another point. When they alone fail, those of the copy stay as the last known, with when they were read, and an empty list
  then reads « non lues », never « none in force ». A 200 is not a read of every source: the warnings of one that gave the API nothing
  (`unavailable` in `coverage`) stay as the last known beside the new ones, on the map and for a followed beach too (`data/KeptWarnings.kt`).
  The screen then reads as of that time (the frise, the days, the warnings); the rain of the hour to come, past 30
  minutes, reads « non lue ».
- The home screen widget « Vigie · mon lieu » (Glance): its place is chosen among the followed places when it is
  placed, with the next hours or the next days (« Paramètres » of the widget changes them). It is the home page of the
  Home Assistant card drawn smaller, as the site's medium and large widgets: with the room for it (about four cells by
  five on a phone) the whole page (now and its facts, the rain tile, the season, the 24 hours, the days); with less
  (four by three, or three cells wide at a smaller scale) now, the rain tile and the hours or the days chosen; the place
  and the warning on a line above. The page is the app's (`ui/board/HomeBoardView.kt`, its hours and days drawn by the
  same code) in one picture at a scale given by the height and the width (330 wide at scale 1), 0.7 at least; too small for
  that, the widget is the frise below. Touched, it opens the app on its place. It reads only the copies the app keeps:
  every half hour (WorkManager), and at once when it is placed, the places shown by a widget are read again when their
  copy is older than a quarter of an hour; without network it shows its copy with its age, the rain of the hour then
  « non lue ». The app redraws it after each read it keeps. From Android 15, the widget list shows it drawn by the same
  code from made-up values (« Mon lieu »).
- The widget « Vigie · la frise »: the site's small widget (the piste F chosen on 2026-11-27) at every size, one picture.
  On top the weather now, the place and the warning, discreet (its sign and its words in the colour of its level); then
  the next hour as its twelve steps of rain on a tint of rain, followed by the next hours or the next days in « Lueur »
  columns; under them the sentence of the rain, as the card says it (« Pas de pluie avant demain vers 9 h » when the
  hour is dry). Taller it is drawn larger in the middle of the height, the rain at the foot of every column (its bar and
  its amount, « sec » for a dry day), with the days under the hours from about four rows; on one row of the grid, the weather now stands beside the band. Same choice of place, refresh, age and touch as
  « Vigie · mon lieu ».
- The widget « Vigie · Ligne Express »: the rain of the hour first, its hour written large (« Pluie vers 15 h 55 », « Au sec
  jusqu'à 18 h »; the sketch chosen on 2026-12-22), from one cell of the home screen to the whole of it. One page at a
  time, each as tall as the widget: the rain, a warning, a route or gusts when there is one, the hours, the days, the
  shortcuts; from three rows the hours stand under the rain. On Android 17 the finger moves one whole page and the widget
  never rests between two: a Remote Compose document of our own (`PagesDocument.kt`, whose head says why Glance's snap
  scrolling did not hold), read page by page by a screen reader; before, the pages follow each other in a free list. It is
  drawn again when the hour it writes large is over, and not only every half hour. A rain only the radar sees is « en
  cours », with no made-up end. It has no clock: « Vigie · Horloge & Flash » has one. Same choice of place and refresh as
  « Vigie · mon lieu »; an old copy says its age on the first page, in place of the hour.
- Notifications, without an account: in « Alertes », each place has a bell (« dès le jaune », « orange
  et rouge », « rouge seulement », « jamais »). The first bell asks Android's permission (Android 13 and later), then
  the phone registers with the site (`/account/app/device`, see the site's `docs/configuration.md`) with its Firebase
  Cloud Messaging token, and gets a secret it keeps in its private preferences. Each change sends every place with a
  bell (its name, its point, a circle of 10 km, the lowest level); no bell left makes the site forget the phone. The
  site sends a warning that touches a place once, red ones in their own category; touched, the notification opens the
  warnings of that place. A failed sync is tried again in the background (WorkManager), and the places are sent again
  once a day while a bell is on (the site forgets a phone it has not heard of for 60 days). The part « Notifications »
  of the same page sends a test, says what the site keeps and opens Android's settings of the app's notifications
  (sound, vibration, each category).
- Rain alerts, without an account (sketches B1, C1, D1 and D2 chosen on 2026-11-30): the site warns before the rain
  starts at a saved place, from the API's nowcast (Météo-France's PIAF in metropolitan France and Corsica, its radar
  extended by Vigie in Martinique and Guadeloupe), once per shower, nothing from 22:00 to 07:00, 6 at most a day. The
  rain tile of the Accueil has « Me prévenir » (« Prévenu · 15 min » once set), as has the calm card of the Détails, and the Détails « Me prévenir avant la
  pluie », under the rain: they open the sheet of the place (5, 10, 15, 20 or 30 minutes before, 15 by default). The
  bell of the head of the card, with the number of alerts on, opens « Alertes », which has « Mes alertes »: each alert with its state as the
  site sees it (active and when the rain was read, paused when it could not be read, outside the nowcast, waiting for
  its first reading, switched off), a switch, « + Nouvelle alerte » (what, where, how long before; the other kinds of
  alert greyed, « bientôt »); what they told in 30 days is on « Déjà reçues », from there. « Ici » takes none: Vigie never follows the phone for the
  rain, and the sheet offers to save the place instead. A place with an alert is sent as a place with a bell, with
  `minLevel: "NONE"` when its bell is off, then its rule at `/account/app/alerts` (see the site's
  `docs/configuration.md`); an alert switched off leaves the site, with what it told. A site from before the rain
  alerts refuses those places and rules: the bells go on without them, and « Mes alertes » says the rain is not
  computed there yet. A rain notification touched opens the Détails of its place. A build without a Firebase config
  has neither the bell of the head nor the buttons.
- Alerts on a spot or a ski area (lot 4 of the plan of the alerts, sketches E and F): the good slot of an activity at a
  followed spot (surf, kite, boat, shore fishing: a « good » verdict of 2 hours or more of daylight), told the evening
  before at 19:00 and in the morning at 07:00, Paris time, each round unticked at will, once per slot; and the fresh
  snow at the top of a ski area (10, 15, 20 or 30 cm in 48 hours, 15 by default), once per snowfall, never at night.
  « + Nouvelle alerte » offers them (where: the followed spots, named by the catalogue, or the ski areas kept with the
  star of Pistes), and so do the tabs themselves: a bell at the end of each activity line of the Mer tab (sketch E2, gold
  when its slot is on; 44 dp wide, its touch 48 dp) and a full-width button under the sentence of a ski area in Pistes
  (sketch F2, « Me prévenir de la neige fraîche », then « Prévenu dès 15 cm … »). Each has its sheet (« Créneau à … »,
  « Neige fraîche à … »), and « Mes alertes » lists them with the rain, with their state, a switch and what they told. They belong to no place: they are kept beside the places
  (`slots`, `snows` of the saved choices) and sent at `/account/app/alerts` by the id, name and point of their spot or
  area, never the phone's position; a phone with these alerts alone registers with no place. A site from before them
  refuses them: the rain goes alone, and « Mes alertes » says why. A notification touched opens the Mer tab of the place
  that follows the spot, on it, or the Pistes tab of the nearest place within 15 km of the area, on it; else « Mes
  alertes ».
- Alerts of strong gusts and of hail at a saved place (lot 6 of the plan of the alerts, sheet G): the site warns when
  Météo-France's AROME-PI model (metropolitan France and Corsica) has, within the next 6 hours, a gust above the
  threshold (60, 70, 80, 90 or 100 km/h, 70 by default) or hail, even small; once per episode, told again only after the
  forecast stayed calm for an hour (every gust 10 km/h under the threshold, no hail), nothing from 22:00 to 07:00 (the
  morning tells an episode still ahead), 6 at most a day with the other alerts. The block by quarter hour of the Détails
  has a bell after « rafales km/h », over the curve, and one after the word of the hail, under the periods (sketch G2,
  chosen on 2026-11-30), gold when the alert is on; each opens one sheet for both (« Rafales et grêle à … »: two boxes,
  its own ticked first, the thresholds, the summary of the rule), which on « Ici » offers to save the place instead.
  « + Nouvelle alerte » offers « Rafales » and « Grêle », then the place, then the same sheet. « Mes alertes » has a line for each (wind icon in orange, hail icon), with its state as the site
  sees it (active and when the forecast was read, paused when it could not be read, outside AROME-PI), a switch and what
  they told (the strongest gust and when, or the hail). « Ici » takes none. They are kept with their place (`gusts`:
  `{kmh, on}`, `hail`: `{on}` of the saved choices) and sent at `/account/app/alerts` as `gusts_soon` (with
  `thresholdKmh`) and `hail_soon` on the point of the place. A site from before them refuses them: the other alerts go
  without them, and « Mes alertes » says why. A notification touched opens the Détails of its place.
- An alert of the aurora visible at a saved place (lot 6 of the plan of the alerts, sheet I2, chosen on 2026-11-30): the
  site tells, once per night, when Vigie's estimate of the coming night there (NOAA's forecast Kp, the darkness, the
  Moon and the clouds) reaches the level at its best hour: « Aurores possibles », 20 % and more, by default, or
  « Probables », 50 % and more. Nothing from 22:00 to 07:00 unless the box « Me réveiller la nuit » is ticked (unticked
  by default); 6 at most a day with the other alerts. « + Nouvelle alerte » offers « Aurores », then the place, then
  the sheet (« Aurores à … »: the two levels, the box, the summary of the rule). « Mes alertes » has a line for it (a
  green curtain), with its state as the site sees it (active and when the estimate was made, paused when none could be
  made), a switch and what it told (the chance and the best hours). « Ici » takes none. It is kept with its place
  (`aurora`: `{level, night, on}` of the saved choices) and sent at `/account/app/alerts` as `aurora_visible` (with
  `auroraLevel` and `night`) on the point of the place. A site from before it refuses it: the other alerts go without
  it, and « Mes alertes » says why. The app has no page of the aurora yet: a notification touched opens « Mes alertes ».
- Linked to an account: the part « Compte Vigie » of the same page links the app to an account of the site, so the
  phone also gets the alerts of the account's zones. « Relier à mon compte » asks the permission, then a code
  (`/account/app/link` with the Firebase token, see the site's `docs/configuration.md`) and shows it; the person enters
  it on the account page, part Notifications, from any device, or « Ouvrir la page du compte » opens
  `/account#link=CODE`, which fills it in. While the code is shown and the page is on screen, the app asks every 3
  seconds whether it was entered, and picks up its own secret once it is. Then the part shows the account's name, its
  zones and their lowest level, the quiet hours, a test and « Délier ». The account is read again when the page opens;
  a phone removed on the account page shows unlinked. A new Firebase token is given to the site in the background
  (WorkManager).
- Colours and words follow the visual charter shared by the Vigie tools (sky gradient, dark glass cards, one colour per
  meaning, a word always next to a colour).
- « Apparence », in « Réglages », chooses the theme of every page:
  « Ciel Vigie » (the charter, by default), « Nuit » (the widgets' dark glass), « Clair » (the light theme of the Home
  Assistant card) or Material You (the wallpaper's colours from Android 12, a water green before; light or dark as the
  phone, or always one of them). Every page reads `VigieColors`, a state set by `VigieTheme`; the drawn sky keeps its own
  colours, the widgets and the notifications keep « Ciel Vigie ».

## Build

Needs a JDK 17 or newer and the Android SDK (platform `android-37.0`, build tools 36). Point Gradle at the SDK with a
`local.properties` file (not committed):

```properties
sdk.dir=/path/to/android/sdk
```

Then, from this folder:

```sh
./gradlew testDebugUnitTest   # unit tests (no network: they read trimmed real answers in app/src/test/resources)
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows, `gradlew.bat` instead of `./gradlew`.

### Measuring the start and the map

`./gradlew assembleBenchmark` builds a release that installs beside the app (`fr.auxfilsdesidees.vigie.bench`, signed
with the debug key), so that a phone's own app and its choices stay as they are. `adb shell am start -W -n
fr.auxfilsdesidees.vigie.bench/fr.auxfilsdesidees.vigie.MainActivity` gives the cold start; `adb logcat -s VigieMap`
how long the map took, from its screen to its style, its first frame, its pins and its last tile (`ui/map/MapTiming.kt`).

The release and the benchmark builds are shrunk and optimized by R8 (`isMinifyEnabled`; the app's own keep rules in
`app/proguard-rules.pro`, the libraries bring theirs); the CI builds the release to check that R8 still passes. The
bundle sent to Google Play carries R8's mapping file, which Play uses to read a crash's stack trace. Firebase
Crashlytics needs it too, and its Gradle plugin uploads it only beside the Google Services plugin, which this build does
without: after undleRelease, upload it by hand with the Firebase CLI,

```sh
npx firebase-tools crashlytics:mappingfile:upload --app=<the app's Firebase id> \
  --resource-file=app/build/generated/res/injectCrashlyticsMappingFileIdRelease/values/com_google_firebase_crashlytics_mappingfileid.xml \
  app/build/outputs/mapping/release/mapping.txt
```

The app carries a baseline profile (`app/src/main/baseline-prof.txt`): the classes and methods of its start, of the
first place chosen and of the sea map, which the phone compiles ahead of time when it installs the app (Google Play
uses it, `androidx.profileinstaller` installs it otherwise). It is written on a phone with Android 13 or newer by the
`baselineprofile/` module, against the `profiling` build (the benchmark build without R8, so that the profile names the
code as written; R8 renames it in the release's profile). The module installs and uninstalls that build only, and
chooses Carnac as the first place:

```sh
./gradlew :baselineprofile:connectedProfilingAndroidTest
cp baselineprofile/build/outputs/connected_android_test_additional_output/profiling/connected/*/BaselineProfileGenerator_startPlaceAndSeaMap-baseline-prof.txt app/src/main/baseline-prof.txt
```

To see its effect on a phone after `adb install`: start the app once, then
`adb shell cmd package compile -f -m speed-profile fr.auxfilsdesidees.vigie.bench` (what the phone does when idle);
`adb shell cmd package compile --reset fr.auxfilsdesidees.vigie.bench` goes back to the app without it.

Write it again when the start or the map change much; an old profile still works, it only covers less.

`app/src/main/baselineProfiles/pictures.txt` adds to it, by whole files and by hand, the code that paints the landscapes and makes the page of a
place: the journey above does not run all of it (a mountain, a town), and the picture of the first page took 0.3 to 0.4 s more without.

### Crash reports

Nothing goes to Google for the crash reports before the person says yes, nor after a no, nor without an answer
(`crash/CrashReports.kt`). « Envoyer les rapports de plantage ? » comes once over the Accueil: after the steps of the first
launch, or at the first opening by the app's icon of a version that did not ask yet, never when a notification, a widget or
a shared route opened the app. The answer changes in « Réglages », « Compte et confidentialité », « Envoyer les rapports de plantage »
(“Settings”, “Account and privacy”, “Send crash reports”). Only the release build made with the Firebase config has anything to send,
hence the question and the setting (`fr.auxfilsdesidees.vigie.crash_reports`, set in `app/build.gradle.kts`): never the
debug, benchmark or profiling builds.

- Without a yes, Crashlytics is off (`firebase_crashlytics_collection_enabled` is false in the manifest of every build). A
  crash is only written on the phone. At each start without a yes, before Firebase starts, all that Crashlytics and Google's
  queue kept is deleted: what a version up to 50, which did not ask, left waiting for the network too
  (`crash/CrashFiles.kt`).
- With a yes, what was left is deleted first, then Crashlytics is turned on. A crash sends the stack, the state of the phone
  (model, Android version, memory, storage, battery, language and country, kind of network and operator), the version of the
  app and identifiers drawn at random; the app adds no place and no account.
- With a yes and without a crash, the app now and then reads Crashlytics' settings at Google. That request carries the phone's
  model, the versions of Android and of the app, where the app was installed from, and an identifier drawn at random; the
  phone's Firebase installation, another one, is registered there too.
- A no after a yes takes effect at once, crash of the running app included: only an upload already on its way can still arrive.
- No copy of the app's memory leaves, a yes included: it holds the places and the account's session. Android 17 makes one for
  Crashlytics when the app runs out of memory; from its version 21.1.0 Crashlytics uploads it when Google's settings say so,
  without looking at the consent in 21.1.0, after a yes in 21.1.1. The app stays on 21.0.1, the last version without that
  code (`firebaseCrashlytics` in `gradle/libs.versions.toml`; a test fails if the code comes back), and deletes such copies at
  each start.
- The signal the Firebase Sessions library sends at each opening is off for good (`firebase_sessions_enabled`), a yes included:
  Crashlytics' share of sessions without a crash stays empty.
- The answer stays out of the backups: a new phone asks again.

The notifications do not depend on this answer. The phone registers with Google (Firebase Cloud Messaging, which gives it its
address, and the same Firebase installation) in three cases:

- the person turns a bell or an alert on;
- the person signs in to their account, when Android lets the app notify, which it does by itself before Android 13; the
  address is asked again each time the account is read;
- the person saves a route without an account, whether the app may notify or not.

From then on Firebase renews the address by itself.

### Notifications need a Firebase config

The notifications go through a Firebase project, whose config file (`google-services.json`) is not in the repository.
Name its path in `local.properties` (`vigie.firebase.config=/path/to/google-services.json`) or in the environment
(`VIGIE_FIREBASE_CONFIG`); the build turns its values into string resources. Without it (the CI's builds), the app
builds and runs the same, without any bell.

A debug build can send its bells to a site run on the computer (here on port 4174, with accounts and Firebase sending
turned on, see the site's `docs/configuration.md`):

```sh
adb reverse tcp:4174 tcp:4174
adb shell am start -S -n fr.auxfilsdesidees.vigie/.MainActivity --es vigie_site_url http://127.0.0.1:4174
```

The bells, the account link, the place search and the town of « Ici » go there until the next start without the extra. `--ez vigie_debug_token true` asks the permission and
writes the phone's token in the log (tag `VigieNotify`), to send it a message by hand.

### Trying an API that is not deployed

A debug build can read a Vigie API run on the computer, through the USB cable (a release build ignores this):

```sh
adb reverse tcp:8080 tcp:8080
adb shell am start -S -n fr.auxfilsdesidees.vigie/.MainActivity --es vigie_base_url http://127.0.0.1:8080
```

Only the loopback address is accepted, and plain HTTP is allowed for it in the debug build alone
(`app/src/debug/res/xml/network_security_config.xml`). The place search still asks the public site (an API alone does
not serve it).

### A build for Google Play

Google Play takes an Android App Bundle signed with an upload key, then signs the app with its own key (Play App
Signing). The upload key stays outside the repository; the build reads it from the environment only:

```sh
export VIGIE_UPLOAD_KEYSTORE=/path/to/upload.p12   # a PKCS12 keystore
export VIGIE_UPLOAD_ALIAS=upload                    # the default
export VIGIE_UPLOAD_KEYSTORE_PASSWORD=...           # the keystore's and the key's
./gradlew bundleRelease -Pvigie.versionCode=2 -Pvigie.versionName=1.1   # app/build/outputs/bundle/release/app-release.aab
```

Each build sent needs a higher `versionCode` than the last one Google Play took (1 and « 1.0 » when unset). Without
`VIGIE_UPLOAD_KEYSTORE` (the CI), `bundleRelease` and `assembleRelease` leave their output unsigned. Build it with the
Firebase config above, or the app sent has no bell.

### The Google Play listing

The store listing lives in `fastlane/metadata/android/fr-FR/`, in the layout `fastlane supply` reads: `title.txt` (30
characters at most), `short_description.txt` (80), `full_description.txt` (4,000), and in `images/` the icon (512 × 512,
PNG with alpha), the feature graphic (1024 × 500, PNG without alpha) and the phone screenshots (1080 × 1920, 9:16, PNG
without alpha). The screenshots are the app as it runs, taken on a phone that follows public places only, with a short
caption on top and the status bar cut; the notifications drawn on the first one use the very sentences the server sends
(`src/lib/i18n.ts`). A sentence of the listing promises only what the app does today: change it with the app.

The notes of a build are in `changelogs/<versionCode>.txt` beside it (500 characters at most), in French and, under `en-US/`, in English.

## Layout

| File | Role |
|---|---|
| `data/VigieRepository.kt` | the requests of a place's refresh, run together; the spot catalogue; the place search |
| `data/VigieParser.kt` | JSON to models; an unknown field is ignored, a missing one stays null |
| `data/PlacesStore.kt` | the followed places and their spots, and every change to them (tested on the JVM) |
| `data/Beach.kt` | a beach of the Mer tab: its four answers cut down and kept, read back, asked again (tested on the JVM) |
| `data/OfflineCopies.kt` | the last good read of each place, kept on the phone for the launch and the offline (tested on the JVM) |
| `data/KeptWarnings.kt` | the official warnings still known of a source that gave the API no answer, joined to the new ones (tested on the JVM) |
| `data/Geo.kt` | distances, the nearest spots, the rounding of a position (tested on the JVM) |
| `data/GeoGeometry.kt` | point-in-polygon and flat-plane degree distance helpers matching the site's `src/lib/avalancheRegions.ts` (tested on the JVM) |
| `data/AvalancheRegions.kt` | resolves a kept place's avalanche massif locally via `regionAt` and `cell_regions`; triggers border reads from the `0.01°` node alone (`nodeNearBorder`, tested on the JVM) |
| `app/src/main/assets/avalanche-regions.json` | bundled avalanche region outlines copied from `src/lib/data/avalanche-regions.json` (EAWS micro-regions, CC0; Météo-France BRA massifs, Licence Ouverte 2.0) |
| `tools/town_list_asset.py` | writes and checks (`--check`) `assets/scene/towns.bin` from the site's `data/places.tsv.gz` |
| `tools/avalanche_regions_asset.py` | copies and checks (`--check`) `assets/avalanche-regions.json` against the site's file |
| `data/AppData.kt` | the places, the copies and the API client, shared by the app and the widget; the beaches' reader |
| `widget/WidgetModel.kt` | the warnings, the age and the words of the rain of the hour, read from a place's copy as the site's widget reads them (tested on the JVM) |
| `widget/BoardWidget.kt` | what both widgets show, in the card's rules: the rain of the hour and its sentence, the frise's columns, the card's blocks and the height they need, the scale, the look by the room (tested on the JVM) |
| `widget/BoardArt.kt` | both widgets drawn into one picture each: the frise, and the card's home page at a scale, its hours and days drawn by `ui/board/BoardColumns.kt` |
| `widget/PlaceWidget.kt` | the place widget (Glance): its look by the room, its preview in the widget list; the frame and the picture both widgets share |
| `widget/FriseWidget.kt` | the frise widget (Glance) |
| `widget/RainFirst.kt` | what the widget « Ligne Express » says, page by page: the rain's hour, its end, its bars, the pages by the room (tested on the JVM) |
| `widget/RainArt.kt` | its pages drawn, one picture each, for one cell, two cells, one row, two rows and more |
| `widget/RainFirstContent.kt` | its pages put in the widget, one at a time where the launcher can |
| `widget/WidgetRefresh.kt` | the half-hourly read and the redraw of the widgets; their receivers |
| `widget/WidgetConfigActivity.kt` | the choice of the widget's place and of its next hours or days, when it is placed or reconfigured |
| `ui/HomeViewModel.kt` | the app's state: choices saved at each change, each place read on its own |
| `ui/FirstLaunch.kt` | the two steps of the first launch: the place, then its spots |
| `crash/CrashReports.kt` | the consent to the crash reports: the answer kept, when the question comes, and what follows from it |
| `crash/Crashlytics.kt` | Firebase Crashlytics as that consent drives it: on, off |
| `crash/CrashFiles.kt` | what Crashlytics and Google's queue keep on the phone, deleted before Firebase starts or after a no |
| `ui/CrashReportsSheet.kt` | the question, over the Accueil |
| `ui/SettingsScreen.kt` | « Réglages », its lines, « Pages » and « Unités »; the shared pieces (preview, lines, lists in order, choices) are in `ui/SettingsPieces.kt` |
| `ui/PlacesScreen.kt` | « Lieux », « Ajouter un lieu », « Plages et spots », « Domaines skiables », and the place search shared with the first launch |
| `ui/HomeLookScreen.kt`, `ui/HomeStripScreen.kt` | « Accueil » of the settings: its blocks; how the hours and the days are drawn, the lines of the day and its hours |
| `ui/AlertsScreen.kt` | « Alertes »: the bells, « Mes alertes », the test and the sound; « Déjà reçues » |
| `ui/RoutesScreen.kt` | « Trajets réguliers »: the saved trips |
| `ui/AccountScreen.kt` | « Compte et confidentialité »: the account, the crash reports, the privacy page |
| `ui/BellsSection.kt` | the bell of a place, its four choices, what is said under them |
| `notify/Bells.kt` | what the site is told about the bells and the alerts (rain, slots, snow), the requests, the sync; the place a notification names (tested on the JVM) |
| `ui/RainAlerts.kt` | the rain alerts: the bell of the head, their lines in « Mes alertes », the sheet of a new alert or of a place, the buttons of the rain tile and of the Détails |
| `ui/RainWords.kt` | the words of the rain alerts: each state, what they told, the summaries (tested on the JVM) |
| `ui/SpotAlerts.kt` | the alerts on a spot or a ski area: their sheets, their questions in « + Nouvelle alerte », their lines of « Mes alertes » |
| `ui/SpotWords.kt` | the words of those alerts: each state, what they told, the summaries (tested on the JVM) |
| `notify/BellWork.kt` | the sync run by the page, again in the background when it failed, and once a day |
| `ui/AccountSection.kt` | the part « Compte Vigie »: the code, the account's name and zones, a test, « Délier » |
| `ui/AccountViewModel.kt` | the link seen from that part: one talk with the site at a time, what to say after each action |
| `notify/AccountLink.kt` | the link to an account: the requests, the code, the secret and the last account kept (tested on the JVM) |
| `notify/AccountWork.kt` | the link over the app's preferences; a new token given to the site in the background |
| `notify/VigieNotifications.kt` | the two categories, the Firebase token, a message shown while the app is open |
| `notify/VigieMessagingService.kt` | the messages and the new tokens of Firebase Cloud Messaging |
| `ui/Locator.kt` | the phone's approximate position, from the system's own providers |
| `ui/Words.kt` | the French words: weather, wind, verdicts, reasons, times, sentences (tested on the JVM) |
| `ui/Vigil.kt` | the official warnings read and worded as the site's widget: banner, periods, frise lanes (tested on the JVM) |
| `ui/WarningsScreen.kt` | the banner of the Accueil and the page of the warnings of a place, with the bulletins |
| `ui/Frise.kt` | the frise's days and hours, tide between extremes (tested on the JVM) |
| `ui/HoursTab.kt` | the hours tab: day pills, the frise drawn on a canvas, the reading of an hour |
| `ui/Drawing.kt` | weather icons, wind arrow, activity glyphs, monotone curve |
| `ui/VigieApp.kt` | the frame: the head of the card and its bar of tabs, Accueil and Détails swiped between the places, Mer |
| `ui/OutingsTab.kt`, `ui/board/OutingsBoard.kt` | Sorties: its cards, the page it opens at once, the rain along a trip (the second tested on the JVM) |
| `ui/SeaViewModel.kt` | the beaches of Mer: the copy first, then the network when it is older than asked |
| `data/Nearby.kt` | the beaches and ski areas around a place, the avalanche bulletin, the tide and the bathing water of a beach; their reader, its copies and its share of `/v1/point`; the beaches and areas kept (tested on the JVM) |
| `ui/NearbyViewModel.kt` | the reads of the beaches around and of Pistes: the copy first, then the network when it is older than asked; the stars |
| `ui/NearbyTab.kt` | the pages Sorties opens at a place, and the Plages and Pistes pages: their chips and what each asks |
| `app/src/main/baseline-prof.txt` | the baseline profile, written by `baselineprofile/` (never by hand) |
| `app/proguard-rules.pro` | the app's own keep rules for R8 |
| `data/Http.kt` | the app's HTTP client: one pool of connections, a disk cache that follows the server's `Cache-Control`; MapLibre's, without it |
| `data/BundledMap.kt` | the base maps the app carries (`assets/map/`) and MapLibre's HTTP client that answers from them (tested on the JVM) |
| `data/MapCopies.kt` | the sea map's last answers kept on the phone: the spots' verdicts and figures, the towns' weather (tested on the JVM) |
| `data/MapWarm.kt` | the sea map's first reads done before it is opened: once per install or update, and with the widgets' refresh (tested on the JVM) |
| `data/SeaMap.kt` | the sea map's data: the pins of an activity and their labels, as the site's `src/lib/sea/map.ts`; the base map in the app's colours and in French, the IGN's plan and photographs; its reader (tested on the JVM) |
| `data/Favourites.kt` | the star of the sea map: a spot or a town followed in the places the app has, and « Annuler » (tested on the JVM) |
| `data/PointGate.kt` | the sea map's share of `/v1/point`: 4 a minute (tested on the JVM) |
| `ui/map/SeaMapViewModel.kt` | the sea map's state: the base map chosen and kept, each read once, the pins again after 10 minutes, the activity, the search, the sheet and what it reads |
| `ui/map/SeaMapScreen.kt` | the sea map: MapLibre's view and its life, the search, the base maps, the activities, the legend, the position, the credits, the sheet, its star and its note |
| `ui/map/MapLayers.kt` | the pins on the map: their source, their dots, their labels drawn as pictures and kept apart by MapLibre; the stars of the followed spots, the labels of the followed places without a pill, what a touch finds |
| `ui/map/TownPool.kt`, `TownsOnMap.kt` | which towns have a pill, from which zoom, whatever the view (tested on the JVM); the towns read from the tiles and laid out while the map moves |
| `ui/map/KeptPills.kt` | the followed places among those pills: one place, one pill, and what each stands for (tested on the JVM) |
| `data/TideField.kt`, `TideWave.kt` | the grid of the tide model and its metadata, read and checked; the tide worked out from it: the state of the sea, the next high water, the range (tested on the JVM) |
| `data/MoonSun.kt` | where the Moon and the Sun are, and the Moon's distance and phase (tested on the JVM) |
| `data/TidePorts.kt` | the ten ports of the map of the tides: their hours, the tide gauges, the estimated coefficients (tested on the JVM) |
| `ui/map/TideFieldModel.kt` | the state of the map of the tides: the view, the instant shown, ▶, what is read and when (tested on the JVM) |
| `ui/map/TideDraw.kt`, `TidePalette.kt` | its lines, bands and arrows over a stretch of the map; its colours on dark and light base maps (tested on the JVM) |
| `ui/map/TidePicture.kt`, `TidePainter.kt` | the picture painted, cut along the coast of the base map; when it is painted again and where the words and labels go |
| `ui/map/TidePins.kt`, `TideWords.kt`, `TideFieldWords.kt` | which ports get a label and on which side; the words of the map, the bar and the page (tested on the JVM) |
| `ui/map/TidePanel.kt` | the bar at the foot of the map, the page of the menu with its dial and its two weeks, the sheet of a port |
| `ui/board/HomeBoard.kt` | what the home page says, worked out as the Home Assistant card works it out (tested on the JVM) |
| `ui/board/HomeBoardView.kt` | the home page drawn: now, the rain of the hour, the season, the 24 hours, the days |
| `ui/board/DetailsBoard.kt` | what the Details page says, worked out as the card's Details page (tested on the JVM) |
| `ui/board/DetailsBoardView.kt` | the Details page drawn, and the bar of pages « Accueil \| Détails » |
| `ui/board/SeaBoard.kt` | what the Sea page says, worked out as the card's Sea page (tested on the JVM) |
| `ui/board/SeaBoardView.kt` | the Sea page drawn: the tabs of the beaches, the head, the tiles, the activities, the tide, the table |
| `ui/board/SeaSurf.kt`, `SeaWind.kt` | what the Surf and Wind tabs of a beach say, its sea floor in section (tested on the JVM) |
| `ui/board/SeaSurfView.kt` | the tabs Plage, Surf, Vent and the two last drawn: the round, the section, the days, the wind |
| `ui/board/NearbyBoard.kt` | what Plages and Pistes say: the pages a place has, the sea around, a beach's tiles, an area's line and sentence, the avalanche level at its heights (tested on the JVM) |
| `ui/board/NearbyBoardView.kt` | Plages and Pistes drawn: the chips, « Autour », a beach, an area, its bulletin with the band of heights and the slopes |
| `ui/board/DrawnBlocks.kt` | the mountain of a ski area and a beach on their pages: the drawing at the hour of the page, its words, the beach's hours |
| `ui/scene/place/` | the real places, painted from what is seen from one point: the file read, the ground, the buildings, the trees, the sea, and how each is composed (tested on the JVM against the site's figures) |
| `ui/scene/AerialPlaces.kt`, `ui/scene/aerial/` | the places seen from the air: which place has one and its style, then its houses, its trees, its monuments, what the water gives back, the people and the boats (the ground and the water tested on the JVM against the engine's figures) |
| `ui/scene/BeachKinds.kt`, `MountainKinds.kt` | which view a place nobody drew is given, that of its coast, of its range or of its sort (tested on the JVM against the site's cases) |
| `ui/scene/DrawnScenes.kt` | the places the app draws, which place shows which, what a drawing is asked and the words under it (tested on the JVM) |
| `ui/scene/ScenePlayer.kt`, `DrawnSceneView.kt` | one hour painted at a time and the change from an hour to the next (tested on the JVM); the picture on the page, its credit, when it moves |
| `ui/scene/StillPicture.kt` | a drawn place as one picture that does not move, painted once, for « J'y vais ou pas ? » |
| `ui/scene/Stage.kt` | the layers of an hour and what a frame lays down |
| `ui/scene/SceneMath.kt`, `SceneLight.kt` | the chance, the sun, the moon and the colours of an hour (tested on the JVM against the site's figures) |
| `ui/scene/Pen.kt`, `SceneSky.kt` | the strokes of a browser's canvas on the phone's; the sky and what falls |
| `app/src/main/assets/scene/` | the site's files of these places, copied (a test compares them), and their notice |
| `ui/board/BoardPalette.kt` | the card's dark and light colours: temperature ramp, rain and wind blues, the « Lueur » of a column |
| `ui/board/BoardColumns.kt` | the hours and the days of the home page and their heights, drawn once for the app and the widgets |
| `ui/board/FamilyIcons.kt` | the family's weather icons and the card's glyphs, drawn from their SVG (tested on the JVM) |
| `ui/board/FamilyIconData.kt` | those SVG, written by `tools/family_icons.py` from the card; not edited by hand |
| `ui/theme/` | the four themes of « Couleurs de l'appli » (`AppPalette`, read through `VigieColors`) and the type scale |

## The picture of a place

Each place may have a picture chosen by the user over its Accueil ([`PictureDrawer.kt`](app/src/main/kotlin/fr/auxfilsdesidees/vigie/ui/PictureDrawer.kt)):
one of the drawings of the app ([`PictureCatalog.kt`](app/src/main/kotlin/fr/auxfilsdesidees/vigie/ui/scene/PictureCatalog.kt)), under the sun and the
weather of the place, or a photo. Only the picture changes: the numbers, the answer and the sea stay those of the place. The choice is in the settings of
the phone, not in the account.

- A new drawing needs its line in the catalogue and its small picture, 320 x 200, in `assets/scene/thumb/<file>.webp`; a test counts them.
- A photo comes from Android's own picker, so the app asks for no permission. A cut and smaller copy, without the data of the original, is in
  `noBackupFilesDir/place-photos`; it goes with its place. Where it is missing (a phone restored from a backup), the place has its own landscape again.
