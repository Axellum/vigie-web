# Architecture

_[Lire cette page en français](architecture.fr.md)_

```
visitor ──► Caddy (TLS, the only open door) ──► vigie-web (SvelteKit, Node) ──► vigie-api ──► data providers
                                                     │
                                                     └── base map tiles: the visitor's browser asks OpenFreeMap
```

- **The site never calls a data provider.** It reads one Vigie API instance, from its server only, through
  an in-memory cache (`src/lib/server/vigie.ts`). The API itself fetches each provider's feed once for
  everybody. The number of requests to the API depends on the number of distinct keys (hazards, one
  country's warnings, the providers' state) and on the cache times, not on the number of visitors.
  A page, or a `/data/*` answer, gets a copy just past its time at once while it is read again behind it (a copy read
  less than twice its time ago, and never an incomplete one: a provisional radar image, a rain or cloud list the API is still
  making, an "unavailable" drought, beach map or snow of the ski areas), and
  waits 15 s at most when there is no copy; the alerts and the loops never use a copy past its time
  (`ReadOptions` in `src/lib/server/cache.ts`). A body the API cuts in the middle counts as an API that does not answer.
  While the API does not answer, a page shows a copy at most four times its time old, and three hours at least, counted from
  its last good reading (`pageStaleMs`: three hours for the hazards and the warnings, four days for the climate); past it the
  page says that the API does not answer. A page or a `/data/*` answer made from such a copy, or without the API, is kept
  30 s by a browser or a proxy (`SHORT_CACHE_CONTROL`), and says the age of what it shows. A page rendered on the server returns
  `copy` (`src/lib/server/pageCopy.ts`; the pages of a place get it from `placeContext`) and the layout says it above the page,
  once, with when the oldest old copy was read (`src/routes/layout.test.ts`). `src/lib/server/pagesCopy.test.ts` loads every
  page that reads the API, itself or through a module of the server, and asks every `/data/*` answer, with each of their
  readings an old copy in turn, and fails when one does not say it or is kept longer than 30 s; the few it does not load are
  named there, with why. The browser keeps the same
  bound (`src/lib/staleCopy.ts`): the home page keeps the warnings and the alerts it shows, said old, when it cannot read them
  again, only while they were last read fresh less than three hours ago (`keptWarnings`; for a page loaded from an old copy,
  from when the site last read it, `freshAtOfLoad`: its age counted on the server's clock alone, so that a browser whose clock
  is wrong keeps it no longer, and carried to the browser's when the page arrives, `hazardsFreshAt.svelte.ts`, not when it
  first fails to read them again). Past it, the warnings already read that are still in force stay, with the time they were
  read, but the page tells no absence from them (`old`, `unread`), whether the site or the network does not answer.
- **What is the same for everybody is rendered on the server**: the list of hazards, the pages of a country,
  an area, an alert. The warnings of the map are loaded by the browser for the countries in view (from
  zoom 2.3), the countries asked for together in one request, `/data/warnings.json?cc=AD,BE,…` (sorted codes;
  a country the source cannot give is `null` and named in `failed`, the others are given; `src/lib/warningsFeed.ts`).
  Each country's answer is the one of `/data/warnings/<cc>.json`, which the country pages and the widget read on
  their own: short texts and shared shapes (one shape per territory, not one per warning). The full texts come with
  the alert's page or `/data/warning/<cc>/<id>.json`.
- **The weather pills of the map, at "now", come from one answer.** The API reads the weather of a fixed list of towns
  (3,832 on 2026-12-19) twice an hour, at 7 and 47 past, and keeps it ready (`GET /v1/towns/weather`); the site serves it, shortened, as
  `/data/towns-now.json` (kept a minute, once for every visitor). A pill whose cell of the weather grid is in it needs no
  request of its own (about half of the towns the base map names are, on 2026-12-18: the list is the API's, not the map's); the page asks it first, and again every 5 minutes while it is on screen. The cells it does not hold, every
  other moment of the bar (tomorrow, a coming hour), the short card under the pointer and the whole card read the cell through
  `/data/towns.json` as before, and so does the page when the answer says it is not usable (the API has no fresh one, or not
  yet the rain of the next 3 hours: `usable: false` with a reason, never an error). The rain of such a pill is the sum of the
  model's next 3 hours; once the page has read the cell in full (a hover, a card) it shows the 5-minute rain of PIAF over
  France, which can differ (up to 8.6 mm at Nice on 2026-12-18, 4 pills in 25 French towns changing their drop). Each source
  keeps its credit: a view whose pills come from both the list and cells read in full names both.
  `src/lib/townsNow.ts`, `src/lib/townLayer.svelte.ts`.
- **Beaches and ski areas get pills among the towns.** The API's list of the towns also holds the beaches and the French ski
  areas of Vigie's catalogues (`kind` and `place_id`, ADR 0095 of vigie-api). The site serves their names and places, without
  weather, as `/data/town-places.json?kind=beach|ski_area` (read from the API once an hour, kept a day by a browser): a ski
  area with its id and its size (its lifts and its drop, from the API's catalogue `/v1/ski/snow-summary`), a beach without an
  id (its card's button needs none). The page asks the ski areas from zoom 5 and the beaches from zoom 9 (where the tiles of the base
  map name the villages), once a visit, and the map lays them out in the room the towns leave: after every town of the base
  map, villages included; the ski areas with the most lifts first, then the biggest drop; a band at the head of the pill shows the
  place itself: a flag before the sea, as high as the tide is full, with an arrow for the way it goes, or peaks as white as the
  snow comes down, and a second line says the next high or low water, or the depth of the snow at the top. The tides of every
  beach come in one answer (`/data/beach-tides.json`, the API's `/v1/beaches/tides`), the snow of the day in another
  (`/data/ski.json`), each asked once a beach or a ski area is in view and again after 3 hours
  (`src/lib/placeMarks.ts`). Their weather is read as a town's (the snapshot, else the cell). Their card has a button to the Sea page of the nearest surf spot within
  5 km (a beach) or to the Mountain page (a ski area), none otherwise. The ski triangles of the "Mountain
  & Snow" layer stay as they were. `src/lib/townPlaces.ts`, `src/lib/townMarkers.ts`.
- **A drawn mountain has the snow of its summits and the rain of its village.** The Mountain page reads its weather at one
  altitude, the model's, which says nothing of the snow line. For the areas whose real mountain is drawn
  (`src/lib/scene/scenes.ts`: twelve mountains, thirteen areas) the browser asks `/data/mountain-ends.json?area=` once the page is
  there: the top and the foot of the area in one request to the API's `/v1/points`, as the Android app asks them. It is of no
  visitor's share: one request in flight for an area, its answer or its failure kept 20 minutes on the server for everybody, so 39
  requests an hour at most for the whole site (`src/lib/server/mountainEndsRoute.test.ts`). `src/lib/mountainEnds.ts` says what
  falls at each end and where snow turns to rain, by the app's rules: both are checked against `e2e/fixtures/mountain-falls.json`.
  In the hour under way the radar goes before the amounts of the forecast: where it was read, it says whether something falls, and
  the two ends only say of what, as long as the weather code it set stands. Without that answer, with an old one, or where an
  amount is missing, the drawing and its words are those of the one altitude, and nothing is said of the top nor of the foot.
  A village drawn high above the foot of its area (Avoriaz, Tignes, L'Alpe d'Huez, La Mongie) has the snow of the summits too when
  snow turns to rain lower than it, and the relief no limit; the words, which are of the foot, stay. One within 50 m of the foot is
  at the foot: the API reads the altitudes to 50 m.
- **A beach has one look at every zoom, and stays once it is drawn.** It is drawn by one thing: its pill of the sea if it has one,
  else its flag while the catalogue of the beaches is on, else the pill of its weather. The map only adds beaches as it comes
  closer: one comes in where it has its room, beside the pills of the sea, the towns and the beaches already there, and it stays
  whatever comes later (`src/lib/entryZoom.ts`). A flag leaves their room to the cities and the towns the tiles name, and to the
  villages that have a pill at this zoom. A village that comes with closer tiles waits for the room a flag has already, and a beach
  that a town keeps away does not hold the room of those beside it. The lists do not write a beach the same way: one is that of a pill of the sea
  under the same name within 500 m, or at nearly the same point (`src/lib/sea/sameBeach.ts`). A beach the visitor keeps has its star
  and no flag.
- **Near me** (`/near`). The place is chosen in the browser (its position, a click on the map, or the page's
  address, `#lat,lon,radius[,profile]`) and the matching is done there, on the data every visitor loads: the warnings of
  the countries around it (an area that holds it, a river section within 5 km, the areas within 2 km when a
  simplified coast leaves it outside, like the API's margins) and the hazards within the radius. Which country
  the place is in comes from simplified borders (`src/lib/data/borders.json`, every country of the API's
  world borders, the land borders of France and French Guiana from the IGN; 216 kB in Brotli). A place loads those of its area
  only, one of about twenty (`src/lib/borderAreas.ts`; 15 kB for metropolitan France and Corsica), which give the same answers as the
  whole file; the area is chosen by the node of the place's cell, never by the place, and a page that does not send that node
  (the followed places of the map) reads the whole file. Only the weather and the name of a position need the server: the page sends the position rounded to the API's
  weather grid (0.05°, about 5 km), and the server caches each grid point and bounds the requests that reach
  the API (`docs/configuration.md`, "Weather by place"). Whether the place is at a beach that
  does not face the open sea, where the waves and the tide of the cell do not hold, is looked for in the browser too, in one list of the
  beaches of France (`/data/sea-shores.json`, `src/lib/sea/shores.ts`). What the browser knows about one place lives in
  `src/lib/placeState.svelte.ts` (the warnings, hazards, weather, tide and surf spots it loads as the place changes) and each card
  is `src/lib/components/PlaceCard.svelte`, so that another page can show the same cards of a place without copying them. What
  the weather already summarises (the drought, the avalanche bulletin) is asked in full only where a card draws it
  (`src/lib/placeDetails.ts`). The server tells the API that the position it sends is the node of a cell (`cell=0.05`,
  vigie-api ADR 0092), and the API answers for the cell: the avalanche bulletin of every Météo-France massif and Euregio
  micro-region the cell touches, of which the page keeps the place's own, found in the browser on the API's outlines
  (`src/lib/avalancheRegions.ts`, `src/lib/data/avalanche-regions.json` from `scripts/build-avalanche-regions.mjs`, loaded
  near the mountains only); and the drought read on the French part of a cell whose node is outside France, which the page
  shows for a place within 2 km of France, saying where it was read (`src/lib/drought.ts`).
  A place the visitor keeps (followed in this browser, a place or the home of an account) is read instead at the node of
  the API's grid of the rain of the next hour (0.01°, about 1 km, `cell=0.01`, `/data/point.json?fine=1`): only that node is
  sent, kept 4 minutes on the server and one in the browser, and read again every 5 to 6 minutes while the page is open and
  seen, so that its rain of the hour is the point's own, in PIAF's steps of 5 minutes. The API still gives the rest of its
  forecast (temperature, wind, days) for the 0.05° cell, and the card says so, with the time of the reading. These readings
  have a share of their own (`docs/configuration.md`, "Weather by place"); beyond it the place is read at its 5 km cell.
  On the home page of a place that is at no beach, "Shall I go or not?" reads one more place that way, with its warnings: the
  kept one that is at a beach, the nearest if several are (`src/lib/followedBeach.svelte.ts`).
  From December to April it answers for a ski area too, that of the place or of the nearest kept place at one: its top and its foot,
  its bulletin and its warnings, without a yes when any of them is missing (`src/lib/goMountain.ts`, `src/lib/followedMountain.svelte.ts`).
  On the home map a point is kept or opened by holding it, as on the Vigie card of Home Assistant (ADR 0081 of vigie-api): a
  double click, a right click or a finger kept still 550 ms (the map's zoom on a double click is then off) opens a sheet
  (`src/lib/components/HoldSheet.svelte`) that keeps it with a name, in this browser or in the account (`/me/places?/add`), or
  opens it. The kept places come first among the pills of the "Weather" layer, with a star and the weather of
  their 5 km cell, asked with that of the towns (`src/lib/keptPlaces.ts`); one kept at a town, a beach or a ski area stands for it.
  Where there are no pills (the layer off, the map too far) they are pins with their name, which ask nothing until opened.
- **Search by name** (`/data/places.json?q=`, and `&first=fr` from the pages in French: the places of France first). The server keeps the GeoNames places of at least 500 people
  (237,435, with the other names of the cities of 100,000 or more, so that "Genève" or "Londres" are found, and the
  French name of the cities of 50,000 or more and of the regions, shown in French)
  in memory, read from `data/places.tsv.gz` on the first search. Under them, as a group of their own, come the localities,
  districts, beaches, islands, capes, dunes and bays of France that the IGN names and GeoNames does not hold (Hossegor,
  Avoriaz, Cap Ferret), from the completion service of the Géoplateforme, asked by the server (never by the browser) for a
  query of 3 letters or more without a comma, each query kept a day (`src/lib/server/ignPlaces.ts`, `src/lib/ignPlaces.ts`;
  `VIGIE_IGN_COMPLETION=off` turns it off). The browser asks after 250 ms without
  typing; a chosen place goes through the same matching as the others. With `?lat&lon` instead, it names a point
  (the Android app's place « Ici »): among the places within 1.5 km of the nearest, the most populated, so that a
  city wins over its districts; none beyond 25 km.
- **Forecasts of storms and tsunamis.** A hazard the API marks `has_forecast` gets its forecast from
  `/data/forecast/<id>.json` (`/v1/geojson/hazards/<id>/forecast`, cached 5 minutes): for a storm, the cone, the
  track, the forecast positions and the coastal watches and warnings of the advisory; for a tsunami, the
  epicentre and the arrival times the warning centre gives for the places it names. The map draws them, the
  panel and the hazard's page list them in the source's words, and a tsunami's page adds the warning centre's
  official messages (`/v1/vigilances.geojson?source=tsunami`), unchanged.
- **Active fires** (NASA FIRMS, through the API), off until the visitor ticks them on the world map: a detection
  is not an alert. Far away, the map draws cells that count the detections of the last 24 hours (5°, then 1°,
  then 0.25°); from zoom 7.5, each detection. Each level is cut into fixed tiles (`src/lib/fires.ts`), served by
  `/data/fires/<level>/<x>_<y>.json` and cached 10 minutes, so the requests to the API depend on the tiles
  looked at, not on the visitors. The near-me weather adds the API's summary of the fires within 50 km. NASA's
  credit and disclaimer are on the page of the sources, and in the map's window while its fires are drawn.
- **Rain radar** (Météo-France, through the API, `GET /v1/radar/france`), a card over the map while it is on France
  (`src/lib/radar.ts`, `radarLayer.svelte.ts`, `components/RadarCard.svelte`): the last 35 minutes (8 images, 5 minutes
  apart), Play, a slider, the legend. The list of images is `/data/radar.json` (kept 5 minutes, asked at most once every 5);
  the tiles are relayed by `/data/radar/<epoch>/<z>/<x>/<y>.png` (only images the API lists; kept a day by browsers, the
  site's rate limit counts the map's images apart), so a visitor's requests go to the site, never to the API's rate-limited front.
  A provisional image of Europe's mosaic (Météo-France's radars alone, OPERA's about 2 minutes later; the API says
  `complete: false` and `stamp: "<epoch>-0"`) has its own address, `/data/radar/europe/<epoch>-0/...`; while the newest image
  is provisional the list is kept 30 seconds by the site and 15 by browsers (no `stale-while-revalidate`), and asked again by
  the map after 45; a tile the API does not say `immutable` (a provisional image asked at its epoch) is shared 20 seconds by
  the site and kept a minute by browsers, never a day. An API without stamps gives every image at its epoch.
  The map draws only the image shown until the first Play or slider move, then loads the 8 images (about 20 tiles each over
  a screen) so the animation does not wait. Measured rain, not a forecast.
- **Measured wind** (Météo-France, through the API: `GET /v1/stations/wind` for the ground stations, `GET /v1/sea/buoys` for
  the offshore buoys), a layer of the map, off until the visitor turns it on (`src/lib/wind.ts`, `windLayer.svelte.ts`,
  `components/WindCard.svelte`): a round badge per station, a square per buoy, the mean wind in km/h or knots, a beak toward
  where the wind goes, the gust in small when it is 15 km/h or more above the mean, a popup with the details. Where badges
  would touch, the strongest is kept (`declutter`, every station counts, summits too). The site reads the whole list once
  every 3 minutes for every visitor and serves a view from it (`/data/wind.json?bbox=` in whole degrees). Whether the layer
  is on and the unit stay in the browser (`localStorage`, `vigie-wind-map`). Measured wind, not a forecast.
- **Forecast wind** (Météo-France's AROME and ARPEGE, through the API: `GET /v1/wind/field`, its ADR 0038), a layer of the map,
  off until the visitor turns it on (`src/lib/windField.ts`, `windFieldLayer.svelte.ts`, `windFlow.ts`): thin trails that follow
  the wind at 10 m of the whole hour nearest to now, on a canvas of their own over MapLibre's (see the order below), about 30
  images a second, fewer where an image keeps the page busy longer than that (the next one waits twice as long: about half of
  the page's time is left to the rest, `flowWait` of `windFlowMath.ts`) (one trail per 25 x 25 pixels, each a short line
  through the last positions of its head, faded with age), nothing drawn while the map moves, still trails with "reduce motion". The grids are images (red the east component, green the
  north one, blue where the model has a value): the world's (0.5°) always, Europe's (0.2°) from zoom 3, France's (AROME, 0.05°)
  from zoom 5, the finest that has a value winning and faded into the coarser one over its edge. The list is
  `/data/wind-field.json` (kept 5 minutes, asked again every 10 minutes and when the hour turns); the images are relayed by
  `/data/wind-field/<level>/<hour>-<run>.png` (only those the list names; kept a day by browsers). The choice stays in the
  browser (`localStorage`, `vigie-wind-field`). A forecast, not a measure nor a warning.
- **Order of the map's layers**, from the bottom: the base map; the warnings (zones, rivers, earthquakes, a cyclone's
  forecast, with the aurora and the eclipse under them); the rain radar; the names of the base map, readable over the rain;
  the site's other layers (fires, tides, surf spots, labels) and what the visitor picked; then, over MapLibre's canvas, the
  warnings' markers, the forecast wind's trails, the measured wind's badges and their card (`MapView.svelte`: the warnings and
  the radar go under the first label of the base map, the radar after them; z-index in the map's own container, isolated so
  that MapLibre's buttons and the site's cards stay over it). `e2e/layer-order.spec.ts` checks it, reading the map through
  `window.vigieMap`, set only in a browser driven by tests (`navigator.webdriver`).
- **Covered countries.** Which countries have official warnings is the API's answer
  (`/v1/vigilances/countries`, cached 10 minutes), given with the pages that need it (the world map, near me,
  the list of countries): it depends on the API's settings. The site's own files only hold the boxes and the
  simplified borders of the countries the API has a border for, so that "near me" can name a country with no
  source.
- **Accounts** (by invitation unless `VIGIE_SIGNUP=open`, `DATABASE_URL`). The site's own PostgreSQL; the API never knows the people.
  Sign-in is a passkey (WebAuthn, `@simplewebauthn/server`; the site keeps the public key only), a code by e-mail or Google
  (`src/lib/server/signIn.ts`, `google.ts`), the last two where the server sets them up. A session
  is a random token in an HttpOnly cookie, stored as its SHA-256, like the invitation codes. Account pages
  are private (`Cache-Control: private, no-store`, never kept by the service worker); the public pages do
  not read the session, so they stay the same for everybody and cacheable. Zones are PostGIS geographies (a
  circle is stored as its buffer), so that the alerts can be matched to them in one query. The end-to-end tests run the
  real schema on PGlite (PostgreSQL in WebAssembly) and make passkeys with Chromium's virtual
  authenticator.
- **The page of a day** (`/home/day?d=2026-12-24&h=16#lat,lon,km`), opened by a day, an hour or a title of the home page, is the
  same page as the Android app's: `src/lib/dayPage.ts` works out the days, the 24 hours and the sentence by the app's rules (its
  tests mirror the app's), `HourStrip.svelte` draws the hours. The day and the hour are in the query, the place stays in the
  fragment. After the 72 hours of `hourly` it goes on with `temp_hourly`, `rain_hourly` and `code_hourly`; the wind is
  then that of the day; the UV always is. The offset of the place is the one of the answer, also after a change of time.
- **My page** (account data, no page yet). An account keeps places (a point, a radius, a profile; the home is one of
  them, stored to about 1 km and never public), pages (a title and blocks, each block a card of a place) and private
  links to a page (only the hash of the secret is kept). `src/lib/pageConfig.ts` and `src/lib/myPlaces.ts` validate what
  a browser sends; the database repeats the limits, so that a bug cannot store a home to the street or a page the site
  cannot show. The visitor's position is not in this data unless the person saves it as a place.
- **Service worker** (`src/service-worker/index.ts`; how each request is answered is in `src/lib/swRoutes.ts`, tested).
  It keeps the site's own files at its install, except those most visits never use, kept once a page asks for them: the
  Home Assistant card of the widgets, the WOFF fallbacks of the fonts, and what the pages only import on demand, such as
  the detailed borders around a place (`precachePlan` in `src/lib/swCache.ts`, from the client build's manifest). It also keeps
  the files of the base map whose address changes with their content
  (OpenFreeMap's tiles of a planet, glyphs, sprites and relief; under `/data/basemap/`, anything but a style) from one
  version of the site to the next, 400 at most. Pages come from the network first, the last copy being shown without a
  network, and while the front answers 502 or 504 if it is less than five minutes old (the time of a restart of the site;
  an older one would show a page as current that is not, and the error goes through: `answerNetworkFirst`); `/data/*` is
  answered from its copy only as long as the answer's own `Cache-Control` allows a cache (`max-age`, then
  `stale-while-revalidate` while the next one is fetched), so never older than the browser's own cache could serve it,
  and a 502 or 504 of `/data/*` goes through as is (the site answers 502 itself while the API does not answer): the page
  keeps what it shows. A page asked for without a network nor a copy is answered with a page of the worker's own
  (`src/lib/offlinePage.ts`, status 503, never kept, with no data on it): it says there is no network and leads to the views
  that have a copy. A copy shown for want of a network is marked (`markCopy`, or a message for the data the router asks for),
  so that the page says it is one even where the device believes it has a network. The television screens, the widgets and what is in a frame get the failure itself, on which the script or
  the app that shows them counts to try again. Pages and data are kept by the language they were made in (`Content-Language`, set by
  `src/hooks.server.ts`) and looked for in the language of the visit (`?lang`, else the site's last answer): a copy in
  one language never stands in for the other. Nothing of an account, its sign-in, its invitations or a private link is
  kept, nor any answer marked `private` or `no-store`. A new version takes over at once and keeps the files of the version
  before, so that a page left open (the widget of the Windows app) neither keeps the old worker nor breaks.
  Such a page keeps the code it was loaded with, though: once a new version is known (`/_app/version.json`), the page of a
  link followed is loaded whole (but between the activities of the sea map, which stays as it is), and a page nobody is using renews itself, hidden for a quarter of an hour, just back
  after that, or untouched on screen for half an hour (`src/lib/freshVersion.ts`, `+layout.svelte`). Never on the pages
  of an account, nor with a dialog open, something written, a route drawn or a point held; the home map looks where it
  looked. A new thing a reload would lose has `data-in-use` while it is there.
- **Identifiers.** A hazard keeps the API's feature id. A warning's id is the identifier of the official
  message plus its area's first code: one CAP message often covers several areas, which the API returns as
  one warning each.
- **No data is made up.** A value the API did not give is not shown (or shows "–"). The issuer's texts are
  shown unchanged, in the issuer's languages. The level and phenomenon the site shows come from the API's
  derived fields and are said to be derived.
- **Privacy.** Fonts are bundled. No third-party script, no audience measurement, one cookie without an account (the
  language; a screen being paired gets another, for 15 minutes).
  The only third-party hosts are those of the map, loaded by the visitor's browser: the base map (OpenFreeMap)
  and the IGN's layers of France: relief, aerial photo and BD TOPO details (its Géoplateforme, `data.geopf.fr`,
  `src/lib/ign.ts`), which can be turned off.

## Files

| Path                                                       | Role                                                                                                                                                                                                              |
| ---------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `src/lib/server/vigie.ts`, `cache.ts`                      | The API client and its cache (the only place that talks to the API).                                                                                                                                              |
| `src/lib/transform.ts`                                     | API answers to the site's models (pure functions, tested).                                                                                                                                                        |
| `src/lib/geo.ts`, `src/lib/data/countries.json`            | The boxes of every country the API has a border for (Natural Earth, public domain, by `scripts/build-countries.mjs`; run it again when the API's borders change).                                                 |
| `src/lib/near.ts`, `src/lib/data/borders.json`             | Where a place stands: warnings that hold it, rivers and hazards around it, its country (borders simplified by `scripts/build-countries.mjs`; France's land borders: IGN, Licence Ouverte 2.0).                    |
| `src/lib/borderAreas.ts`, `src/lib/data/border-areas/`     | The borders of each area of the world, cut from `borders.json` without changing an answer by `scripts/build-border-areas.mjs`; run it again after `build-countries.mjs`.                                          |
| `src/lib/worldTints.ts`, `src/lib/data/world-borders.json` | The countries of the home map at world scale, in the colour of their highest warning (from `/v1/events`); borders simplified further by `scripts/build-world-borders.mjs`.                                        |
| `src/lib/sentence.ts`, `src/lib/profiles.ts`               | Near me: the place in one sentence, and the order of the cards for each profile.                                                                                                                                  |
| `src/lib/events.ts`                                        | The world in events (`/v1/events`, compact, read by the server every 5 min and served old while read again): titles, the sentence.                                                                                |
| `src/lib/followed.ts`                                      | The places followed in the browser (localStorage, never sent); an account's come from `/account/places.json` (private).                                                                                           |
| `src/lib/places.ts`, `src/lib/server/places.ts`            | The search by name, and the places kept in memory (`data/places.tsv.gz`, built by `scripts/build-places.mjs`).                                                                                                    |
| `src/lib/sea/`, `src/routes/sea/`                          | The sea pages: the verdicts of every spot (`/sea`) and the catalogue of the coast (`/sea/places`, from `GET /v1/sea/places`; around me: `/data/sea-places.json`).                                                 |
| `src/routes/sea/communes/`                                 | The beaches of a commune on a map and in a list (`/sea/communes/<id>`, from `GET /v1/sea/communes/{id}`): `src/lib/sea/communes.ts`.                                                                              |
| `src/lib/server/db.ts`, `migrations/`                      | The accounts database and its schema, migrated at start.                                                                                                                                                          |
| `scripts/patch-postgres.mjs`                               | Run by `npm ci`: corrects the PostgreSQL driver, which stopped the site when its connection was lost in the middle of a transaction. The build of the image checks that it is done.                               |
| `src/lib/server/accounts.ts`, `passkeys.ts`                | Sessions, invitations, export and deletion; the passkey ceremonies.                                                                                                                                               |
| `src/lib/server/savedPlaces.ts`, `pages.ts`                | The places and pages of an account (limits, one home, the blocks of a removed place taken off the pages).                                                                                                         |
| `scripts/invite.mjs`                                       | The invitations (and `--list`, `--recover`), run by the person who runs the site.                                                                                                                                 |
| `src/lib/server/notify.ts`, `ruleAlerts.ts`                | The notifications: a run writes them in the database, then `dispatcher.ts` sends them outside any transaction and writes what became of each. `ruleAlerts.ts`, `ruleWords.ts`: the alerts Vigie computes.         |
| `src/lib/spotAlerts.ts`, `src/lib/server/spotAlerts.ts`    | The good slot of an activity at a spot (19:00 and 07:00, Paris) and the fresh snow of a ski area, alerts Vigie computes: `/v1/activities/overview` and `/v1/ski/snowfall` read once for every rule.               |
| `src/lib/rainSoon.ts`, `src/lib/server/rainAlerts.ts`      | Rain soon, an alert Vigie computes: `/v1/rain/soon` read for the places that have it, told once per shower; the app's rules at `/account/app/alerts`; `scripts/rain-alerts.mjs` for the person who runs the site. |
| `src/lib/gustHail.ts`, `src/lib/server/gustAlerts.ts`      | Strong gusts and hail possible at a place in the next 6 hours, alerts Vigie computes: `/v1/gusts-hail/soon` (AROME-PI) read for the places that have them, told once per episode.                                 |
| `src/lib/auroraAlert.ts`, `src/lib/server/auroraAlerts.ts` | The aurora visible at a place in the coming night, an alert Vigie computes: `/v1/sky/aurora` read for the places that have it, told once per night.                                                               |
| `src/lib/server/budget.ts`                                 | The daily bound on the weather requests that reach the API.                                                                                                                                                       |
| `src/lib/components/PlaceWeather.svelte`                   | The weather of a place in its row of « Le Lieu »: each thing said once, one card for a calm place (`calmPlace.ts`), the rest in folded rows.                                                                      |
| `src/lib/components/MoreRow.svelte`                        | A folded row at the end of a page, in `MoreRows.svelte`; one left open stays open on the next visit (`openRows.svelte.ts`).                                                                                       |
| `src/lib/components/PointWeather.svelte`                   | The weather of a place (`/v1/point`), with the credit of each block.                                                                                                                                              |
| `src/lib/components/MapView.svelte`                        | The MapLibre map: warning zones, hazards, selection, a hazard's forecast.                                                                                                                                         |
| `src/lib/components/ForecastDetails.svelte`                | A storm's forecast positions and coastal warnings, a tsunami's arrival times, in the source's words.                                                                                                              |
| `src/routes/`                                              | Pages (`/`, `/near`, `/countries`, `/country/<cc>`, `/country/<cc>/<area>`, `/warning/<cc>/<id>`, `/alert/<id>`, `/sources`, `/about`) and data answers (`/data/*`).                                              |
| `e2e/`                                                     | End-to-end tests and the recorded API answers they replay.                                                                                                                                                        |
| `deploy/deck/`                                             | Podman quadlets and Caddyfile for a home server (the Steam Deck).                                                                                                                                                 |
| `deploy/vps/`                                              | Podman quadlets, Caddyfile, firewall and backups for the public instance on a rented server.                                                                                                                      |
