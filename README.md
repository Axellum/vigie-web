<img src="static/favicon.svg" alt="" width="72" height="72">

# Vigie Web

_[Lire ce document en français](README.fr.md)_

A personal project, made with the help of AI and shared in case it helps someone. It comes as is, with
no promise of support, availability or accuracy.

Vigie Web is a website that shows on maps the world natural hazards (earthquakes, cyclones, volcanoes,
floods…) and the official weather warnings that the [Vigie API](https://github.com/Axellum/vigie-api)
gathers from public sources. It does not call any data provider itself: it reads one Vigie API instance,
which caches every feed once for everybody.

> **This is not an official warning service.** The alerts are relayed from public feeds. They can be
> late, incomplete or wrong. Follow the warnings of your national authorities.

Public instance: <https://vigie.auxfilsdesidees.fr>

![The world map of Vigie Web: the point of the moment, the alerts the strongest first, the hazards on the map](docs/images/map.png)

## What it shows

- a home page for one place: what is in force, the weather now, the rain of the next hour and the next days;
- a world map of the current hazards and, for the covered countries, of the official warnings, opening on "the point":
  what is red, then what counts, the API's events (`/v1/events`) the strongest first, orange and red before the rest;
  it follows the map (the world, or the area shown), each event unfolds into its official warnings or its hazards, and
  fine filters (phenomena, level, period, kind of source) live in the page's address;
- the places followed, as small cards with what is in force there;
- a page for each country and each area, and a page for each alert with the issuer's text unchanged;
- "near me": for a place (found by name, the browser's position, a click on the map, or the page's address), the official
  warnings that hold it, the hazards around it, its weather, sea, surf spots, sky and air, in cards that a profile (surf,
  mountain, garden…) orders, with the place in one sentence; the place stays in the browser, only a position
  rounded to the weather grid (about 5 km) is sent, for the weather and the name of the place; places can be
  followed without an account, in the browser only;
- the sea (surf spots, tides, buoys, places of the coast), the mountain (ski areas, avalanche bulletins), the sky (auroras,
  eclipses) and the advice to travellers, each on its page;
- pages for a screen on a wall and a small widget ([`docs/tv.md`](docs/tv.md), [`docs/widget.md`](docs/widget.md));
- the state of each source, its licence and its credit;
- accounts without a password, when the server has a database: a passkey and, where the server sets them up, a code by
  e-mail or Google; by invitation unless the server opens the sign-up; export and deletion from the account page.

## The Android app

The [`android/`](android/) folder holds a native app (Kotlin and Jetpack Compose) that reads the same public Vigie API:
the weather and official warnings of the places chosen, 5-minute rain for the next hour, 72-hour and 14-day strips,
the sea, beaches and ski areas around them, activity verdicts, criteria-based notifications and home screen widgets. It
is in closed testing on Google Play (France, Belgium, Switzerland, Luxembourg, Monaco and Turkey): to try it, see the
[testers' page](https://vigie.auxfilsdesidees.fr/testers). To build it: [`android/README.md`](android/README.md).

|                                                                    Home: weather, rain in the next hour, 72 h & 14 days                                                                    |                                                                                Sea: waves, tides and activity verdicts                                                                                |
| :----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------: | :---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------: |
| <img src="docs/images/android-home.png" alt="Vigie Android app home screen: current conditions, gauges, solar arc, 5-minute rain in the next hour, 72-hour and 14-day strips" width="280"> | <img src="docs/images/android-sea.png" alt="Vigie Android app sea screen: waves, swell, wind, rip currents, water quality, surf/kite/boat/shore fishing verdicts and 24-hour tide curve" width="280"> |

## Run it

Node.js 22 or newer and a running Vigie API.

```
npm ci
VIGIE_API_URL=http://127.0.0.1:8080 npm run dev
```

`npm run build` writes a Node server to `build/` (`node build` starts it). The settings are environment
variables, listed in [`docs/configuration.md`](docs/configuration.md).

## Licence, data and credits

The code written for the site and the Android app is free software under the
[GNU Affero General Public License, version 3 or later](LICENSE), with a
[permission for Google's libraries](android/ADDITIONAL-PERMISSION.md) in the app. The copy of the Home
Assistant card in `static/ha-card/` stays under the [MIT licence](LICENSES/MIT.txt), as in
[vigie-api](https://github.com/Axellum/vigie-api). What others made keeps its own licence: the libraries, the fonts, the
[base maps the app carries](android/app/src/main/assets/map/README.md) and the Gradle wrapper. In short
(the text of the licence is what counts):

- use it, change it and run it for yourself as you like;
- if you pass it on, or let others use a version you changed over a network, offer them its source under the same licence;
- what was published under the MIT licence before this change stays under it;
- the licence gives no right to use the name Vigie or its logo as your own brand: please give a changed version another name.

Copyright © 2026 Axel Duviella. <!-- vie-privee-ok -->

The data is not covered by it: it belongs to each provider and stays under
that provider's terms, which the Vigie API lists in its `SOURCES.md`. The page "Our sources" shows the credit of
every source, and each page those a licence asks for beside the data. The base map is © OpenMapTiles and © OpenStreetMap contributors, served by
OpenFreeMap; the relief, aerial photo and BD TOPO details of France are the IGN's (Géoplateforme, Licence
Ouverte 2.0). The places of the search
by name come from [GeoNames](https://www.geonames.org/) (CC BY 4.0, `data/places.tsv.gz`) and, for the localities and
resorts of France, from the IGN's completion service (Licence Ouverte 2.0, asked by the server), the borders from
Natural Earth (public domain), except the land borders of France and French Guiana: the IGN's ADMIN EXPRESS COG CARTO
departments (Licence Ouverte 2.0, `scripts/build-countries.mjs`). The places drawn on the pages of the beaches and of the
ski areas come from the IGN (Licence Ouverte 2.0): `src/lib/scene/place/views/NOTICE.md`. The Android app draws older ones, from
the IGN, OpenStreetMap (ODbL) and SRTM: `src/lib/scene/data/NOTICE.md`, `src/lib/scene/coasts/NOTICE.md`.
