# Configuration

_[Lire cette page en français](configuration.fr.md)_

Vigie Web reads its settings from environment variables. Three hold secrets, `DATABASE_URL` (the database
password), `VIGIE_VAPID_PRIVATE_KEY` and the file `VIGIE_FCM_SERVICE_ACCOUNT` names: they live on the server
(Podman secrets), never in the repository.

| Variable                              | Default                                                                | Meaning                                                                                                                                                                                                                                                                                                                                                                                                                  |
| ------------------------------------- | ---------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `VIGIE_API_URL`                       | `http://127.0.0.1:8080`                                                | Base URL of the Vigie API instance the site reads (from its server only).                                                                                                                                                                                                                                                                                                                                                |
| `VIGIE_RATE_LIMIT_PER_MINUTE`         | `240`                                                                  | Requests a single address may make per minute (pages, `/data/*`, addresses that lead nowhere). The images of the map (`/data/….png`: radar, rain, clouds, wind) are counted apart, with 25 times this number; the site's own files are not counted.                                                                                                                                                                      |
| `PORT`, `HOST`                        | `3000`, `0.0.0.0`                                                      | Where the Node server listens (adapter-node).                                                                                                                                                                                                                                                                                                                                                                            |
| `SHUTDOWN_TIMEOUT`                    | `30`                                                                   | Seconds the server lets the requests in flight finish after SIGTERM before it closes them (adapter-node); the site then records its last sends (3 s), closes its database pool (5 s at most) and exits, even if calls to the API still wait. Keep the sum under the time the container manager waits before it kills the process: the rented server sets `5`, with `StopTimeout=15` (`deploy/vps/vigie-web.container`).  |
| `ORIGIN`                              | –                                                                      | The public address of the site, e.g. `https://example.org`: the invitation links (`scripts/invite.mjs`) and the notifications' contact. The server takes it for its own address: forms and passkeys are refused from any other, and the server does not start if it is empty or has no `https://`. Unset, the address comes from the request.                                                                            |
| `PROTOCOL_HEADER`                     | –                                                                      | Behind a reverse proxy, when `ORIGIN` is not set (ignored otherwise): `PROTOCOL_HEADER=X-Forwarded-Proto`, the scheme visitors use. Without it SvelteKit assumes https; forms and passkeys compare it with the browser's.                                                                                                                                                                                                |
| `ADDRESS_HEADER`, `XFF_DEPTH`         | –                                                                      | Behind a reverse proxy: `ADDRESS_HEADER=X-Forwarded-For` and `XFF_DEPTH=1`, so that the rate limit sees the visitor's address and not the proxy's.                                                                                                                                                                                                                                                                       |
| `VIGIE_PLACES_FILE`                   | `data/places.tsv.gz`                                                   | The places of the search by name (`scripts/build-places.mjs`). When it cannot be read, the search answers 503 and the rest works.                                                                                                                                                                                                                                                                                        |
| `VIGIE_IGN_COMPLETION`                | the IGN's service                                                      | The completion service of the Géoplateforme (`https://data.geopf.fr/geocodage/completion`) that adds the localities and resorts of France to the search by name; `off` never asks it (GeoNames alone).                                                                                                                                                                                                                   |
| `DATABASE_URL`                        | –                                                                      | PostgreSQL of the accounts, e.g. `postgres://vigie:<password>@vigie-db:5432/vigie`. Unset: the site runs without accounts (no "Account" link, `/account` answers 404).                                                                                                                                                                                                                                                   |
| `DATABASE_POOL_MAX`                   | `5`                                                                    | Connections the site keeps open to the database.                                                                                                                                                                                                                                                                                                                                                                         |
| `VIGIE_POINT_LOOKUPS_PER_DAY`         | `200`                                                                  | Weather requests of the "near me" page and anonymous point queries that may reach the API in 24 hours (cache misses); `0` turns them off. See below.                                                                                                                                                                                                                                                                     |
| `VIGIE_ME_POINT_LOOKUPS_PER_DAY`      | `1000`                                                                 | Daily pool of `/data/point.json` lookups reserved for signed-in accounts on "My page" (`/me`), capped at 500 per account/day; `0` turns them off.                                                                                                                                                                                                                                                                        |
| `VIGIE_POINT_FINE_FORECAST`           | unset                                                                  | `1`: a kept place in metropolitan France or Corsica (the site's own borders) asks the API its forecast at its 0.01° node too (`forecast_grid=0.01`, ADR 0098 of vigie-api), not only its rain; asked as before on a 422 or a failure (that node not again for 6 hours). The card says the forecast is the point's only when the API's answer says `forecast_grid_deg: 0.01`. Set it only once the API in service has it. |
| `VIGIE_EXTRA_LANGS`                   | unset                                                                  | Languages offered beside French and English, by their codes (`de,es,it,nl`; see `translations.md`). Unset, they are hidden.                                                                                                                                                                                                                                                                                              |
| `VIGIE_HIKING`                        | unset                                                                  | `1`: a route on foot shows the hiking mode (elevation profile, whole-day departure window, breaks, IGN slopes and refuges, 10 m relief), and the hours of the cells carry the three values it reads. Unset: a route on foot keeps its three paces and the ±30 min window, and `/data/hiking/shelters.json` answers 404.                                                                                                  |
| `VIGIE_LIGHTNING`                     | unset                                                                  | `1`: the map has a "Lightning" layer (the flashes of the last hour seen by satellite), off until a reader ticks it. Set it only once the API in service answers `/v1/lightning/recent` (its own `VIGIE_LIGHTNING=1`, ADR 0137 of vigie-api). Unset: the layer is not in the list, nothing is asked, and `/data/lightning.json` answers 404.                                                                              |
| `VIGIE_DEV_PAGES`                     | unset                                                                  | `1`: the trial pages under `/dev` answer. Unset: 404, as on a public site; `npm run dev` always shows them.                                                                                                                                                                                                                                                                                                              |
| `VIGIE_AURORA_LOOKUPS_PER_DAY`        | `2000`                                                                 | Daily share of the aurora estimates read for the alerts on the aurora, apart from the visitors' weather; `0` pauses those alerts.                                                                                                                                                                                                                                                                                        |
| `VIGIE_TOWN_LOOKUPS_PER_DAY`          | `4000`                                                                 | Cells of the weather grid that the towns of the home map (its "Weather" layer, `/data/towns.json`) may ask of the API in 24 hours (cache misses), apart from the places' share; `0` turns the pills off. See below.                                                                                                                                                                                                      |
| `VIGIE_WARM_PLACES`                   | –                                                                      | `1` keeps the weather of the places the server knows warm (see "Warming the known places" below). Off unless set.                                                                                                                                                                                                                                                                                                        |
| `VIGIE_WARM_MAX_CELLS`                | `20`                                                                   | Warming: the most grid cells (0.05°) kept warm, the most followed first; `0` turns it off.                                                                                                                                                                                                                                                                                                                               |
| `VIGIE_WARM_LOOKUPS_PER_DAY`          | `2200`                                                                 | Warming: the weather requests it may make in 24 hours, a budget of its own apart from the three above; `0` turns it off.                                                                                                                                                                                                                                                                                                 |
| `VIGIE_BASEMAP`                       | –                                                                      | The folder of Vigie's own base map that the maps read, `/data/basemap/<date>` (`docs/basemap.md`; `deploy.sh basemap` sets it). Unset: OpenFreeMap's tiles only.                                                                                                                                                                                                                                                         |
| `VIGIE_PUBLIC_ORIGIN`                 | `https://vigie.auxfilsdesidees.fr`                                     | The public address used in canonical links, social previews and `/sitemap.xml` (another address for a copy of the site).                                                                                                                                                                                                                                                                                                 |
| `VIGIE_VAPID_PUBLIC_KEY`              | –                                                                      | Notifications: the public key browsers subscribe with (web-push, base64url). Unset, with the private key: no notification.                                                                                                                                                                                                                                                                                               |
| `VIGIE_VAPID_PRIVATE_KEY`             | –                                                                      | Notifications: the private key that signs them. Secret. Changing the pair makes every device turn notifications on again.                                                                                                                                                                                                                                                                                                |
| `VIGIE_VAPID_SUBJECT`                 | `ORIGIN` if https                                                      | Notifications: how a push service can reach the sender (`mailto:` or `https:`); else the project's page.                                                                                                                                                                                                                                                                                                                 |
| `VIGIE_FCM_SERVICE_ACCOUNT`           | –                                                                      | Notifications of the Android app: the path of the JSON key of a Firebase service account (Firebase Cloud Messaging). Secret. Unset: nothing is sent to the app.                                                                                                                                                                                                                                                          |
| `VIGIE_MAX_APP_DEVICES`               | `5000`                                                                 | The phones of the Android app that may follow places without an account (the bells, see below); at the ceiling a new one is refused (503).                                                                                                                                                                                                                                                                               |
| `VIGIE_MATCH_INTERVAL_S`              | `120`                                                                  | Seconds between two comparisons of the zones with the alerts in force (5 at least).                                                                                                                                                                                                                                                                                                                                      |
| `VIGIE_RAIN_INTERVAL_S`               | `300`                                                                  | Seconds between two readings of the rain soon for the places that have it (5 at least; `0` turns it off). See "Rain soon" below.                                                                                                                                                                                                                                                                                         |
| `VIGIE_SPOT_ALERTS_INTERVAL_S`        | `300`                                                                  | Seconds between two runs of the alerts on spots and ski areas (5 at least; `0` turns them off). See "Slots and fresh snow" below.                                                                                                                                                                                                                                                                                        |
| `VIGIE_GUST_ALERTS_INTERVAL_S`        | `300`                                                                  | Seconds between two readings of the gusts and hail soon for the places that have them (5 at least; `0` turns them off). See "Gusts and hail soon" below.                                                                                                                                                                                                                                                                 |
| `VIGIE_AURORA_ALERTS_INTERVAL_S`      | `900`                                                                  | Seconds between two readings of the aurora estimate for the places that have the alert (5 at least; `0` turns it off). See "Aurora visible" below.                                                                                                                                                                                                                                                                       |
| `VIGIE_ROUTE_ALERTS_INTERVAL_S`       | `300`                                                                  | Seconds between two evaluations of scheduled route pre-departure alerts (5 at least; `0` turns them off).                                                                                                                                                                                                                                                                                                                |
| `VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY` | `10000`                                                                | Daily cell lookup budget for interactive route weather (`/api/route/weather` and selective relief points); `0` turns it off.                                                                                                                                                                                                                                                                                             |
| `VIGIE_ROUTING_LOOKUPS_PER_DAY`       | `5000`                                                                 | Daily lookup budget for server-side route planning, elevation enrichment, and address geocoding; `0` turns it off. One network address has a tenth of it, less and less once half of these lookups are used, down to a fiftieth at three quarters, and at least 20.                                                                                                                                                      |
| `VIGIE_IGN_ROUTING_URL`               | `https://data.geopf.fr/navigation/itineraire`                          | IGN Géoplateforme routing endpoint (`car` and `pedestrian` in France/DROM); `off` disables it.                                                                                                                                                                                                                                                                                                                           |
| `VIGIE_IGN_ALTI_URL`                  | `https://data.geopf.fr/altimetrie/1.0/calcul/alti/rest/elevation.json` | IGN Altimetry `POST` endpoint (`ign_rge_alti_wld`) for 2D track elevation enrichment; `off` disables it.                                                                                                                                                                                                                                                                                                                 |
| `VIGIE_IGN_GEOCODE_URL`               | `https://data.geopf.fr/geocodage/search`                               | IGN address/POI geocoding endpoint (`POST /api/route/geocode` server proxy); `off` disables it.                                                                                                                                                                                                                                                                                                                          |
| `VIGIE_BROUTER_URL`                   | –                                                                      | Optional self-hosted BRouter base URL (e.g. `http://127.0.0.1:17777`) for native cycling and mountain hiking routing (`deploy/routing/`).                                                                                                                                                                                                                                                                                |
| `VIGIE_VALHALLA_URL`                  | –                                                                      | Optional self-hosted Valhalla base URL (e.g. `http://127.0.0.1:8002`) for Europe/worldwide car, bicycle, and pedestrian routing (`deploy/routing/`).                                                                                                                                                                                                                                                                     |
| `VIGIE_ORS_API_KEY`                   | –                                                                      | Optional openrouteservice API key enabling ephemeral cycling route previews (`canSave = false`, `<= 35 req/min`, `<= 1,800/day`) when BRouter/Valhalla are absent.                                                                                                                                                                                                                                                       |
| `VIGIE_PUSH_EXTRA_HOSTS`              | –                                                                      | Tests only: hosts (`host:port`, comma-separated) accepted as push services besides the browsers' (the end-to-end tests' mock).                                                                                                                                                                                                                                                                                           |
| `VIGIE_FCM_BASE_URL`                  | `https://fcm.googleapis.com`                                           | Tests only: where the messages to the app are posted (the end-to-end tests' mock).                                                                                                                                                                                                                                                                                                                                       |

In development, `npm run dev` reads them from a `.env` file (see `.env.example`).

## Cache times

The site keeps the API's answers in memory (`src/lib/server/vigie.ts`, `TTL_S`): hazards 60 s, warnings of a
country 120 s, state of the sources 60 s, a tile of active fires 600 s. A failed refresh keeps serving the last good answer, marked stale;
a failure with nothing to fall back on is remembered for 15 s, so that a down API is not asked once per
visitor. Pages and `/data/*` answers carry a `Cache-Control` header so that a proxy in front of the site can
serve them too.

## Weather by place

The weather of a place (`/data/point.json`) is the one thing that costs the API's sources something per place:
a new grid point asked of the API cost 7.5 weighted Open-Meteo calls (forecast 5.5, river discharge 1, air 1),
measured on 20 October 2026. Open-Meteo's free quota (10,000 calls a day) is per IP address, so it is shared
with every other client of the same API instance and every program on the same address, and the API keeps no
part of it for them. The site therefore keeps its own part bounded: Each answer is cached 15 minutes per grid point (0.05°, the API's forecast grid). Anonymous `/near` lookups share
`VIGIE_POINT_LOOKUPS_PER_DAY` (200 by default, at most 1,500 weighted calls, about 17 % of the quota), while signed-in `/me`
lookups use a separate pool `VIGIE_ME_POINT_LOOKUPS_PER_DAY` (1,000 by default, capped at 500 per account/day). Fresh marine
and TV cache entries are reused across pools without spending another lookup. The drawings of the bathing sites have a share of
their own, whoever asks, five times that of the places (1,000 lookups by default, at most 7,500 weighted calls; `0` turns both
off), so that beach pages opened one after the other never stop the weather of the places; beyond it the drawing alone goes
without its sky. Beyond its share, the page says that the weather
by place is paused; the warnings and hazards are not affected. The count is in memory: a restart starts it again.

Each share of the visitors without an account (the places, the kept places, the drawings of the beaches, the towns of the map, the weather
of the routes and the wind ranges of the kite) keeps its last quarter for the network addresses that took little of it: a twentieth of the share
at most, or 10 requests when that is more (an IPv6 address counts by its /56, and a whole /48 as three of them). Only that
quarter is shared out by address, so that a page left open on a place all day goes on being read. In it, an address that took
more keeps the last copy the site has of what it asks, for 3 hours at most, and else reads the same words as when the share is
used up.

A place the visitor keeps (followed, or a place or the home of an account) is read at the node of the API's grid of the rain of
the hour (0.01°, about 1 km, `fine=1`), kept 4 minutes, and read again every 5 minutes while its page is open and seen: one tab
asks it at most 12 times an hour, and a node reaches the API at most 15 times an hour whatever the number of visitors. Without
`VIGIE_POINT_FINE_FORECAST`, its forecast stays the 0.05° cell's, so such a reading costs the API's sources less than a new
cell (not measured). With it, a kept place in metropolitan France or Corsica has its forecast read at the same node too: hour
by hour the rain, the temperature, the wind and the gusts (about 1.5 km fine over 2 days, coarser after); only the chance of
rain, the UV and the days after the fourth stay on a cell of about 5 km. An account's readings count against its share above; a
visitor's against a share of their own, as large as `VIGIE_POINT_LOOKUPS_PER_DAY` and apart from it, so that they never stop
the weather of the other places. Beyond it, a kept place is read at its 5 km cell.

The towns of the home map (its "Weather" layer, a pill per town the base map names) are read through the API's `/v1/points`, up
to 40 cells in one request, each cell kept as long as a point. They have their own share, `VIGIE_TOWN_LOOKUPS_PER_DAY` (4,000
cells by default): a visitor moving the map asks many towns, and the weather of "near me" must not stop for it. Beyond it, the
towns already read keep their last weather and the others show none; the layer says so. At the moment "now" most pills
come from `/data/towns-now.json` instead (the API's fixed list of towns, 3,832 on 2026-12-19, read by the API twice an hour at 7
and 47 past, ADR 0089 of vigie-api, and asked of the API once a minute at most whatever the number of visitors): it spends none
of this share.

The drawing of a real mountain, on the page of its ski area, reads the weather at the top and at the foot of the area in one more
request to `/v1/points` (`/data/mountain-ends.json`), of no share and without a setting: twenty-three areas, each kept 20 minutes for every
visitor, a failure as long, so 69 requests an hour at most for the whole site.

"Shall I go or not?" reads the same of the ski area it answers for (`/data/go-mountain.json`), from December to April: a drawn mountain
by that very reading, another one on a share of the day of its own, five times `VIGIE_POINT_LOOKUPS_PER_DAY`, each area kept 20 minutes for
every visitor. Used up, the answer is that the weather was not read.

## Warming the known places

With `VIGIE_WARM_PLACES=1` the server asks the API ahead of time for the weather of the places it knows, so that the first opening of
one is quick, on the site and in the Android app (which reads the API's own cache of the same cell): the circle zones that accounts
and the app's devices follow (the bells, the linked app) and the places an account keeps. Places in the same cell of the weather grid
(0.05°) are one cell; at most `VIGIE_WARM_MAX_CELLS` cells are kept, the most followed first. A cell is asked again once the site's
answer has expired (it is kept 15 minutes, as long as the API keeps its own, so the request renews both), one cell at a time, in the same cache entry as a visitor's lookup (so a visitor who asks first
makes it fresh and no request is made). The cost is at most 96 requests to the API a day for each cell, 1,920 for the default 20 cells;
`VIGIE_WARM_LOOKUPS_PER_DAY` (2,200) caps them in a budget of its own, so the warming never uses the lookups of `/near` or `/me`, and
they never use its. The count is in memory: a restart starts it again. No position is written in a log.

## Television screens

The screens for televisions (`/tv`, see [`tv.md`](tv.md)) ask the API for the same things as the surf pages, which the site
keeps, and for the weather of the sky, rain of the hour (kept 15 minutes) and personal-page aurora estimates (kept 1 hour).
That weather and aurora share a budget of their own, `VIGIE_TV_POINT_LOOKUPS_PER_DAY` (5,000 by default, 96 a day for each of
the 51 spots; `0` leaves the sky card empty and the rain "not read"), apart from `VIGIE_POINT_LOOKUPS_PER_DAY` and
`VIGIE_ME_POINT_LOOKUPS_PER_DAY`: a screen left on for weeks cannot use up the weather of the "near me" or "My page" views.
A spot costs at most 96 requests a day, whatever the number of screens that show it.

## Accounts

Accounts sign in without a password: a passkey and, where the server sets them up, a code by e-mail or Google. They are made by invitation, or by anyone when the site is
open (see below). They need `DATABASE_URL` and
an HTTPS address (a passkey belongs to a host name; browsers refuse them on plain HTTP and on IP addresses).
The site creates its tables at start (`src/lib/server/migrations/`, forward only: a migration only adds) and
removes what has expired every 6 hours. Before a migration reaches the public instance, take a dump
(`deploy/vps/backup.sh`) and keep it; the way back of the latest one is a script outside the loader
(`src/lib/server/migrations/down/`), run by hand, because it deletes what people kept in the tables it drops. Invitations are made by the person who runs the site, in the site's container:

```
podman exec vigie-web node scripts/invite.mjs "for Camille"            # a new account
podman exec vigie-web node scripts/invite.mjs --list                   # accounts and their ids
podman exec vigie-web node scripts/invite.mjs --recover <id> "new phone"  # one more passkey for an account
```

Each prints a link, valid 7 days and once. What the database keeps, and for how long, is in
[`records-of-processing.md`](records-of-processing.md) and on the `/privacy` page.

### Open sign-up

By default only an invitation opens an account. `VIGIE_SIGNUP=open` lets anyone create one by signing in a first
time with a code by e-mail or with Google (below): the address comes first, a passkey may be added after (`/join`, the
old way of a name and a passkey alone, leads to the sign-in page). Within three limits that ask nothing of the visitor
(no puzzle, no third-party script):

| Variable                | Default | Meaning                                                                                                             |
| ----------------------- | ------- | ------------------------------------------------------------------------------------------------------------------- |
| `VIGIE_SIGNUP`          | –       | `open` lets anyone make an account; anything else (or nothing) keeps the invitations.                               |
| `VIGIE_MAX_ACCOUNTS`    | `1000`  | The accounts the site holds at most, all ways of making them counted; at the ceiling, open sign-up says it is full. |
| `VIGIE_SIGNUPS_PER_DAY` | `50`    | The accounts made in the last 24 hours at most, all ways counted; the same answer when it is reached.               |

Besides, one address may ask for 10 sign-ups an hour and make 3 accounts a day, and try 10 recovery codes an hour
(kept in memory, forgotten with the window; behind the proxy the address is the one the proxy gives, see
`ADDRESS_HEADER` of adapter-node). An invitation is the owner's own act: it is never held back by any of this, only
counted. The site is not meant to hold more accounts than the ceiling: the zones of all accounts are compared with
the alerts in force every `VIGIE_MATCH_INTERVAL_S` seconds, so raise it when you have measured the cost.

A person who loses every passkey has no e-mail to fall back on: the account page offers a set of 8 recovery codes,
shown once, kept as a fingerprint, each working once (`/recover` turns one into a 30-minute invitation that adds a
passkey to its account). Before opening sign-up to the public, read the legal notice of `/about` again (publisher, contact, host).

### Signing in by e-mail and with Google

Two more ways to sign in, each off until it is configured (the login page then does not offer it). Both end on the
account of an address: found when it exists, opened the first time within the limits of open sign-up above. The address
becomes the account's own, proven (a code received, or Google saying it has checked it), one account per address
(migration `016_email_sign_in`).

- **A code by e-mail** (`src/lib/server/emailCodes.ts`): 6 digits, valid 10 minutes, 5 tries, once, on the page that asked
  for it (another code asked for the same address leaves it alone); only a fingerprint is kept, for a day. The page answers
  "a code was sent" whether the address has an account or not. Limits:
  - for a network address: 30 codes typed an hour; and, an IPv6 address counted by its /56, 10 requests an hour and 40 codes
    a day, 5 once half of the site's day is used; for one e-mail address, 5 codes an hour and 8 a day, counted afresh once
    a code is typed right;
  - for an e-mail address, whoever asks: 20 codes a day left unused, and a single try a code, not 5, once those codes had
    10 wrong ones in 24 hours;
  - for the whole site: `VIGIE_MAILS_PER_DAY`.
- **Continue with Google** (`src/lib/server/google.ts`): a link to Google's page and back (OAuth code flow with PKCE), no
  script of Google's on the site's pages. Only `openid email` is asked for. The identity token is checked on the server:
  Google's signature, the issuer, the site's client id as audience, the nonce of the sign-in, and `email_verified`.

| Variable                     | Default                    | Meaning                                                                                                                                                                            |
| ---------------------------- | -------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `VIGIE_SMTP_URL`             | –                          | The relay that sends the codes, with its account: `smtps://user:password@host:465`, or `smtp://user:password@host:587` (STARTTLS required). In the server's environment file only. |
| `VIGIE_MAIL_FROM`            | –                          | The sender, such as `Vigie <vigie@example.org>`; its domain must let the relay send for it (SPF, DKIM). Without it, no code is sent.                                               |
| `VIGIE_MAILS_PER_DAY`        | `250`                      | The codes the site sends in 24 hours at most, all addresses together; beyond, the page asks to try later.                                                                          |
| `VIGIE_MAIL_OUTBOX`          | –                          | Tests only: a folder where each message is written as a JSON file instead of being sent.                                                                                           |
| `VIGIE_GOOGLE_CLIENT_ID`     | –                          | The OAuth client of type "Web application" of a Google Cloud project.                                                                                                              |
| `VIGIE_GOOGLE_CLIENT_SECRET` | –                          | Its secret. Google is offered only with both.                                                                                                                                      |
| `VIGIE_GOOGLE_BASE_URL`      | –                          | Tests only: a stand-in for Google's addresses.                                                                                                                                     |
| `VIGIE_ANDROID_APK_SHA256`   | –                          | Comma-separated SHA-256 certificate fingerprints of the Android app (upload key, Play App Signing, debug). Publishes `/.well-known/assetlinks.json` and allows Android passkeys.   |
| `VIGIE_ANDROID_PACKAGE`      | `fr.auxfilsdesidees.vigie` | Android application id written into `/.well-known/assetlinks.json`.                                                                                                                |

In the Google Cloud console, the redirect URI of the client is `https://<the site>/login/google/callback`. Until the
consent screen is published and its brand verified, Google lets 100 people at most sign in, with a warning.

### Subscriptions

The accounts carry a subscription model, ready before any payment (`src/lib/server/subscriptions.ts`, migration
`015_subscriptions`). An account without a live subscription is on the plan `free`; a subscription gives a plan until
its due date. The plans and their limits (`places`, `beaches`, `ski_areas`, and the modules a plan opens) are rows of
the database, changed with the script below, not in the code. No payment provider is wired: the prices are empty, and
`src/lib/server/billing.ts` holds the rules a provider's webhook will follow (tested with a fake provider).

| Variable            | Default | Meaning                                                                                                         |
| ------------------- | ------- | --------------------------------------------------------------------------------------------------------------- |
| `VIGIE_PLAN_LIMITS` | –       | `on` applies the limits of the plans; anything else (or nothing) shows them only, and every account may do all. |

The person who runs the site gives days or months of a plan, takes days off, ends what was given, and makes codes that
a person redeems, in the site's container:

```
podman exec vigie-web node scripts/subscription.mjs --plans                       # plans and limits
podman exec vigie-web node scripts/subscription.mjs --set-plan free places=1 beaches=2 ski_areas=2
podman exec vigie-web node scripts/subscription.mjs --list                        # accounts and their plan
podman exec vigie-web node scripts/subscription.mjs --give <id> 3m "a gift"       # 15d, 3m or 1y
podman exec vigie-web node scripts/subscription.mjs --shorten <id> 10d
podman exec vigie-web node scripts/subscription.mjs --end <id>
podman exec vigie-web node scripts/subscription.mjs --show <id>                   # the history
podman exec vigie-web node scripts/subscription.mjs --code 30d --uses 10 "testers" # printed once
podman exec vigie-web node scripts/subscription.mjs --codes
podman exec vigie-web node scripts/subscription.mjs --revoke-code <code id>
```

Days given are added from the due date (from now when it has passed). Every 6 hours, with the cleaning, a subscription
whose due date passed without renewal expires; one that should renew and was not reported a day after its due date waits
7 days as past due, then expires. A subscription paid through a provider is the provider's: the script reads it and
never changes it.

## Notifications

With accounts, the site compares the zones of the accounts with the alerts in force every
`VIGIE_MATCH_INTERVAL_S` seconds, from the data it already caches (the requests to the API depend on the
countries of the zones, not on the number of accounts). Each comparison reads a country's warnings and the hazards
again from the API when the site's copy is older than half that interval, so an alert the API has is seen within one
interval (a copy is kept 120 s from the end of its read: with the default interval, the copy of one comparison was still
kept at the next, and the API was read at one comparison in two). What matches is kept 30 days, or as long as the alert
is in force (the account's history, and what the zones were already told).
With the two VAPID keys, it is also sent as a Web Push notification to the browsers of the account, and with
`VIGIE_FCM_SERVICE_ACCOUNT` to its devices of the Android app, through Firebase Cloud Messaging:

- a zone's first comparison is its baseline: what is in force when it is made is not sent;
- an alert is sent once per zone and level, and again only when its level rises;
- every notification, of a warning or of an alert Vigie computes, is written in the database before it leaves, and what
  became of it as soon as it has left: a database restarted, even for longer than a send takes, or a site stopped with
  SIGTERM neither loses it nor sends it again. What is left: the process killed outright (a power cut, `SIGKILL`), or
  stopped while the database is away or while a push service takes more than 3 seconds to answer, in the instant between
  the two. It is then sent again after 90 seconds, rather than perhaps never, and on the phone it replaces the first;
- an official warning re-issued by the next bulletin of its service, under a new identifier (Météo-France puts the
  time of its bulletin in it), is the same warning, followed by its country, source, area and phenomenon: it is not
  sent again at the same or a lower level. One that a complete run no longer finds has ended: when it comes back, it
  is sent;
- a warning whose area takes in the circle of a zone, but not its centre, names its area and the radius
  (« Pyrénées-Atlantiques, à moins de 25 km de la zone : … »);
- quiet hours (an option of the account, 22:00 to 07:00 in the device's time zone): only red alerts are sent.
  An orange official warning that came during them is sent once at 07:00 if it is still in force and its source was read
  again; as long as it was not, each pass looks again. Not when a red one of the same warning was sent in the meantime;
- 5 devices at most per account, browsers and app together; a device the push service says is gone (404, 410;
  for FCM, `UNREGISTERED`), or that fails 5 times in a row, is forgotten. A failure of the server itself (FCM
  refuses its access token) does not count against the device;
- in the app, a red alert goes to the channel `vigie-red`, the others and the test to `vigie-alerts`: the person
  sets the sound of each in Android's settings.

A Web Push message is encrypted for the browser; an FCM message is not: Google carries its title (level and
title of the alert) and its body (the names of the zones) in clear, as for any Android app. The privacy page
says so.

Only the push services of the browsers are accepted as addresses (Google, Mozilla, Apple, Microsoft), so that
an account cannot make the server call an address of its choosing. Make the keys once, and keep them:

```
npx web-push generate-vapid-keys --json
```

For the app: in the Firebase console of the project, Project settings, Service accounts, "Generate new private
key". Keep the file outside the repository, mount it in the container as a secret, and point
`VIGIE_FCM_SERVICE_ACCOUNT` at it. The server signs a JWT with it and trades it for an access token of one hour
(`src/lib/server/fcm.ts`, without the Firebase SDK).

### The app's bells, without an account

With `DATABASE_URL` and `VIGIE_FCM_SERVICE_ACCOUNT`, the Android app can also follow its own places without an
account: the bell of a place. The app registers its FCM token and its places at `/account/app/device` (JSON; under
`/account` because the proxy lets only that path write) and gets a secret back, shown once and kept as a SHA-256.
Every request says `Content-Type: application/json`, even without a body (a test, a removal): SvelteKit refuses a
write from another origin without a type, as it would a form.

| Request                         | What it does                                                                                                                          |
| ------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------- |
| `POST /account/app/device`      | Registers `{token, lang, timeZone, quietHours, places}` and answers `{secret}` (201). The same token again replaces the phone it was. |
| `PUT /account/app/device`       | The same body, with `Authorization: Bearer <secret>`: the places now (401 when the secret is unknown: register again).                |
| `DELETE /account/app/device`    | Forgets the phone, its places and their history (when every bell and alert is off).                                                   |
| `POST /account/app/device/test` | A test notification (10 an hour for a phone).                                                                                         |

A place is `{name, lat, lon, radiusKm?, minLevel?, moved?}`: the point is kept to two decimals (about 1 km), the radius is
one of the zones' (10 km when none is given), the level `YELLOW` by default, or `NONE` for a place kept for its rain
alerts alone (its bell off: no official warning is told for it); 10 places at most. Each place is a
circle zone of the phone, compared and told like the zones of an account (the same rules as above; every kind of
alert but the solar storms; the notification's text is the name of the place, and its data names the place's point, `place: "lat,lon"`, for the app to open its warnings). A place kept as it was keeps its baseline; one
that moved or changed level is compared again without notifying, except the one the app says follows the phone and has
moved (`moved: true`): what is in force at its new point is told once, less what the phone was told already or had in silence when the bell of that
place was set. What was sent to a phone is erased after a day, and the warnings carried from the point it left a day after their end. One address
may register 30 new phones an hour (an IPv6 one counts by its /64), and 60 in 24 hours, 20 once half the places are taken, a phone
removed giving its place back (an IPv6 one by its /56, and a whole /48 as three of them); `VIGIE_MAX_APP_DEVICES` caps them all. A phone the app has not shown for 60 days is forgotten with its places: the
app sends its places again at least once a day.

### The app linked to an account

With the same two variables, the app can also be linked to an account by a code, as a screen is (`/tv/pair`), the
other way round: the app asks a code with its FCM token and shows it; the signed-in person enters it on the account
page, part Notifications (the app opens `/account#link=XXXX-XXXX`, the code after `#` never reaches the server); the
phone becomes one of the account's devices and gets the alerts of its zones; the app then picks up a secret of its
own, once. The code (8 characters, 15 minutes, one use), the app's waiting token and its secret are kept as SHA-256;
the secret waits encrypted with the code until the app picks it up (`src/lib/server/appLinks.ts`).

| Request                          | What it does                                                                                              |
| -------------------------------- | --------------------------------------------------------------------------------------------------------- |
| `POST /account/app/link`         | `{token}`: answers `{code, wait, expiresAt}` (201); a new code drops the one the same token asked before. |
| `POST /account/app/link/poll`    | `{wait, code}`: `{status: "pending"}`, `{status: "expired"}`, or `{status: "ready", secret}` once.        |
| `GET /account/app/account`       | With `Authorization: Bearer <secret>`: `{name, quietHours, zones: [{name, minLevel}]}` of the account.    |
| `PUT /account/app/account`       | `{token}`: a new FCM token for the phone.                                                                 |
| `DELETE /account/app/account`    | Unlinks the phone. Removing it from the account page does the same: the secret then answers 401.          |
| `POST /account/app/account/test` | A test notification (10 an hour for an account, its page's included).                                     |

One address may ask 20 codes every 5 minutes; an account may enter 10 codes every 15 minutes. A code not used is
forgotten by the daily clean-up once expired.

### Rain soon

Besides the official warnings, a place can have an alert that Vigie computes itself: rain soon
(`src/lib/server/rainAlerts.ts`). Every `VIGIE_RAIN_INTERVAL_S` seconds (300 by default; it runs only when notifications
can be sent), the server reads the API's `GET /v1/rain/soon` for the places that have the rule, grouped by cell of 0.01°,
100 cells in one request: the requests depend on the places followed, not on the visitors (2,000 rules on 1,000 cells
made 10 requests in a test). It tells:

- once per shower: rain of 2 mm/h or more (moderate) that starts after at least 30 minutes of readings with none in
  sight, when its start comes within the rule's lead time (15 minutes by default; 5, 10, 15, 20 or 30); lighter rain
  is not told, and a long rain is told again if it picks up after such 30 minutes; a new rule does not tell the rain
  already in view;
- never from a place the API could not read (`unknown`: the rule shows as paused, and its dry spell starts again), from
  a place outside the nowcast (`outside`), or from a reading older than 10 minutes;
- 6 times at most in 24 hours for a device or an account; nothing during the quiet hours (rain is never red): an
  account's choice, and always for a device of the app, which has no such choice (22:00 to 07:00 in its time zone);
- one notification per device or account and run, with the places, when the rain starts, how strong it is
  (light, moderate, heavy) and when it ends if the forecast sees it. The text is Vigie's own, not an issuer's.

What a rule told is kept 30 days. Only a place saved with its point is followed, never the phone's own position.
The app sets the rules of its places with its secret, as for `/account/app/device`:

| Request                   | What it does                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| ------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `GET /account/app/alerts` | The rules (`waiting`, `on`, `paused`, `outside`) and what they told in 30 days.                                                                                                                                                                                                                                                                                                                                                                                                               |
| `PUT /account/app/alerts` | `{rules: [...]}`: the rules now. `{kind: "rain_soon", lat, lon, leadMinutes?}`, `{kind: "gusts_soon", lat, lon, thresholdKmh?}`, `{kind: "hail_soon", lat, lon}` or `{kind: "aurora_visible", lat, lon, auroraLevel?, night?}` on one of the places sent to `/account/app/device` (its point); `{kind: "activity_slot", target: {id, name, lat, lon}, activity, evening?, morning?}` on a spot, `{kind: "fresh_snow", target: {id, name, lat, lon}, thresholdCm?}` on a ski area (see below). |

### Slots and fresh snow

Two more alerts that Vigie computes, on a surf spot or a ski area of the API rather than on a place
(`src/lib/spotAlerts.ts`, `src/lib/server/spotAlerts.ts`, migration `012_spot_alerts`). The app names the spot or the area
by the API's id, with its name and point (the spot's or the area's, never the phone's). Every
`VIGIE_SPOT_ALERTS_INTERVAL_S` seconds (300 by default; only when notifications can be sent), the server reads, only when
a rule needs it, the verdicts of every spot in one request (`GET /v1/activities/overview`, the site's cache shared with
the pages, 10 minutes) and the snow of every ski area in one request (`GET /v1/ski/snowfall`, ADR 0074 of the API, kept 15
minutes): the requests do not depend on the number of rules.

- **The good slot of an activity** (`activity_slot`: surf, kite, boat or shore fishing): told in two rounds, at 19:00 for
  the slots of the next day and at 07:00 for those of the day, Paris time; the rule says which rounds (both by default). A
  slot is the API's best slot of the next 24 hours when its verdict is `good` and it lasts 2 hours or more (daylight hours
  only). Once per slot: the morning does not tell again a slot of the day told the evening before. A round is done once
  per rule; while the verdicts cannot be read it is tried again for 30 minutes, then given up.
- **Fresh snow** (`fresh_snow`): 10, 15 (by default), 20 or 30 cm or more in the next 48 hours at the top of the area.
  Once per snowfall: told again only after the forecast has fallen under half the threshold. Never in the quiet hours:
  it waits for the morning.
- Never from verdicts that are stale or more than 30 minutes old, from a spot whose official coastal warnings could not
  be read, or from an area without a reading of the last 3 hours: the rule shows as paused. A spot or an area the API no
  longer gives, or an activity it cannot judge there, shows as outside.
- 6 notifications at most in 24 hours for a device or an account, the rain soon's included; one notification per device
  or account, kind and run, with the spots or areas, the hours or the snow. The app gets the API's id of the spot or area to open its tab.

What a rule told is kept 30 days, as for the rain soon. A device has at most 20 such rules.

### Gusts and hail soon

Two more alerts that Vigie computes on a place, as the rain soon (`src/lib/gustHail.ts`, `src/lib/server/gustAlerts.ts`,
migration `013_gust_hail_alerts`): strong gusts (`gusts_soon`: 60, 70 by default, 80, 90 or 100 km/h or more) and hail
possible (`hail_soon`) in the next 6 hours, from Météo-France's AROME-PI model by 15 minutes (metropolitan France and
Corsica). Every `VIGIE_GUST_ALERTS_INTERVAL_S` seconds (300 by default; only when notifications can be sent), the server
reads the API's `GET /v1/gusts-hail/soon` (ADR 0075 of the API) for the places that have a rule, grouped by cell of 0.05°
(the API's cache of AROME-PI), 100 cells in one request: the requests depend on the places followed, not on the rules or
the visitors.

- Once per episode: a gust at or above the rule's threshold, or the model's small hail (8 kg/m² of its diagnostic) or
  more, in the steps ahead. Told again only after the whole forecast has stayed calm for an hour (every gust 10 km/h
  under the threshold; the hail under half the small hail). A new rule tells an episode already ahead.
- Never from a place the API could not read, from a run of the model older than 2 h 30 or from a reading older than 10
  minutes: the rule shows as paused, and its calm starts again. A place outside AROME-PI shows as outside.
- Never in the quiet hours (22:00 to 07:00; always for a device of the app): nothing is told and nothing changes, so the
  first run of the morning tells an episode still ahead.
- 6 notifications at most in 24 hours for a device or an account, the other alerts' included; one notification per
  device or account and run, with the places, the peak of the gusts or the time of the hail, and the period.

What a rule told is kept 30 days. A place has at most one rule of each kind.

### Aurora visible

One more alert that Vigie computes on a place (`src/lib/auroraAlert.ts`, `src/lib/server/auroraAlerts.ts`, migration
`014_aurora_alerts`): the aurora visible in the coming night (`aurora_visible`), from the API's estimate of a place
(`GET /v1/sky/aurora?lat&lon`, its ADR 0013: NOAA SWPC's forecast Kp, the darkness, the Moon and the forecast clouds), at
the level the rule asks: `possible` (a chance of 20 % or more at the best hour, by default) or `likely` (50 % or more).
Every `VIGIE_AURORA_ALERTS_INTERVAL_S` seconds (900 by default; only when notifications can be sent), the server reads
the estimate of each cell of 0.05° that has a rule, once whatever the number of rules on it, through the same cache as
the pages (15 minutes) and from a share of its own, `VIGIE_AURORA_LOOKUPS_PER_DAY` (2,000 by default: 96 a day for each of
20 cells).

- Once per night: the chance at the best hour at or above the level, with half an hour of the best hours left at least.
  The end of the night told is kept; a night that starts before it is the same one.
- Never from an estimate that could not be made (the API, NOAA's Kp, an answer older than 20 minutes): the rule shows as
  paused. A place without a dark hour in the next 36 hours has nothing to tell.
- Not in the quiet hours (22:00 to 07:00; always for a device of the app), as the rain, the gusts and the hail, unless
  the rule asks to wake the person (`night`, false by default; « Me réveiller la nuit » in the app): it may then ring
  at night, still once per night and place. Otherwise an aurora that becomes possible after 22:00 is not told.
- 6 notifications at most in 24 hours for a device or an account, the other alerts' included; one notification per
  device or account and run, with the places, the best hours, the chance and the sky. When the clouds
  of the night are not known, the chance is by a clear sky and the words say so ("if the sky is clear").

What a rule told is kept 30 days.

These notifications name neither their sources nor the time of the reading: the sources, and the reminder that an alert of Vigie is
not an official warning, are on the page a touch opens and on `/sources`. One that leaves 15 minutes or more after it was
found says when it was calculated.

Until the app has a screen for it, the person who runs the site can put the rain soon on a zone (of an account or of a
phone) in the site's container; the positions are never printed:

```
podman exec vigie-web node scripts/rain-alerts.mjs --list
podman exec vigie-web node scripts/rain-alerts.mjs --add <zone id> [5|10|15|20|30]
podman exec vigie-web node scripts/rain-alerts.mjs --remove <zone id>
```

## Route weather and multi-engine routing

Route planning, address geocoding, elevation enrichment, Google Maps shared-link parsing, and route weather queries all run exclusively through `POST /api/route/*` server proxies:

- **IGN rate limit & caching**: Outgoing requests across `VIGIE_IGN_ROUTING_URL`, `VIGIE_IGN_ALTI_URL`, and `VIGIE_IGN_GEOCODE_URL` share a strict `<= 4 req/s` limiter and 24-hour LRU caches (max 2,000 entries).
- **One network address among the others**: the turns at the IGN go round the network addresses that ask (an IPv6 one counts by its /56), and a request that waits more than 8 seconds is refused. One address has at most 12 lookups in progress, one route at a time on the engines of the site (the next one waits 26 seconds at most), 11 requests a minute to openrouteservice, and its share of `VIGIE_ROUTING_LOOKUPS_PER_DAY`. The answers are `429 busy` and `429 budget`; what the caches hold is served all the same. A route whose altitudes could not be read is kept one minute instead of 24 hours.
- **Cyclist safety**: `bike` routes use `VIGIE_BROUTER_URL`, `VIGIE_VALHALLA_URL`, or ephemeral `VIGIE_ORS_API_KEY` (`canSave = false`), and never fall back onto IGN `car` or `pedestrian` profiles (`422 bike_routing_unavailable`). See [`deploy/routing/README.md`](../deploy/routing/README.md).
- **Out of coverage**: when no engine has a map of a stop, the answer is `422 routing_unavailable`, and the site says the route is not covered. The box of metropolitan France also holds places of its neighbours: when the IGN finds no path, the site's own borders tell a stop abroad from a French island, which stays `502 upstream`, as do a stop within 15 km of the border (the IGN plans routes to Geneva or Monaco) and an engine that fails.
- **Privacy**: Waypoints, searched postal addresses, and shared Google Maps URLs are accepted over `POST` only, never written to logs (`log_skip /api/route/*` in Caddy), and never sent to third-party weather providers (only grid-snapped `0.05°` / `0.01°` cells reach `vigie_api`).
- **Anti-SSRF**: `POST /api/route/parse-gmaps` strictly whitelists Google Maps HTTPS hosts on port 443, resolves DNS per hop to block private/loopback/link-local/IPv4-mapped ranges, caps redirects at 5 hops, caps total elapsed time at 3,000 ms, and caps streamed bodies at 128 KB.
