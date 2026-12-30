# Architecture

_[Read this page in English](architecture.md)_

```
visitor ──► Caddy (TLS, the only open door) ──► vigie-web (SvelteKit, Node) ──► vigie-api ──► data providers
                                                     │
                                                     └── base map tiles: the visitor's browser asks OpenFreeMap
```

- **Le site n'appelle jamais un fournisseur de données.** Il lit une instance de l'API Vigie, depuis son serveur
  seulement, à travers un cache en mémoire (`src/lib/server/vigie.ts`). C'est l'API qui va chercher le flux de chaque
  fournisseur une seule fois pour tout le monde. Le nombre de requêtes à l'API dépend du nombre de clés distinctes (les
  dangers, les vigilances d'un pays, l'état des fournisseurs) et des durées de cache, pas du nombre de visiteurs.
- **Ce qui est identique pour tout le monde est rendu sur le serveur** : la liste des dangers, les pages d'un pays,
  d'une zone, d'une alerte. Les vigilances de la carte sont chargées par le navigateur pour les pays en vue (à partir
  du zoom 2,3), les pays demandés ensemble en une seule requête, `/data/warnings.json?cc=AD,BE,…` (codes triés ; un pays
  que la source ne peut pas donner vaut `null` et figure dans `failed`, les autres sont donnés ;
  `src/lib/warningsFeed.ts`). La réponse de chaque pays est celle de `/data/warnings/<cc>.json`, que les pages d'un pays
  et le widget lisent seuls : des textes courts et des formes partagées (une forme par territoire, pas une par
  vigilance). Les textes complets arrivent avec la page de l'alerte ou avec `/data/warning/<cc>/<id>.json`.
- **Les pastilles météo de la carte, à « Maintenant », viennent d'une seule réponse.** L'API lit la météo d'une liste fixe
  de villes (3 832 le 19/12/2026) deux fois par heure, à 7 et 47 minutes, et la garde prête (`GET /v1/towns/weather`) ; le site la sert, raccourcie, à
  `/data/towns-now.json` (gardée une minute, une fois pour tous les visiteurs). Une pastille dont la maille de la grille
  météo s'y trouve n'a besoin d'aucune requête propre (environ la moitié des villes que le fond de carte nomme, le 18/12/2026 : la liste est celle de l'API, pas celle de la carte) ; la page la demande d'abord, puis toutes les 5 minutes tant qu'elle
  est à l'écran. Les mailles qu'elle ne contient pas, les autres échéances de la barre (demain, une heure à venir), la
  petite carte sous le pointeur et la carte entière lisent la maille par `/data/towns.json` comme avant, et la page fait de
  même quand la réponse dit qu'elle n'est pas utilisable (l'API n'en a pas de fraîche, ou pas encore la pluie des 3
  prochaines heures : `usable: false` avec une raison, jamais une erreur). La pluie d'une telle pastille est la somme des 3
  prochaines heures du modèle ; une fois la maille lue en entier (un survol, une carte), elle montre la pluie à 5 minutes
  de PIAF sur la France, qui peut différer (jusqu'à 8,6 mm à Nice le 18/12/2026, 4 pastilles sur 25 villes de France
  changeant leur goutte). Chaque source garde son crédit : une vue dont les pastilles viennent à la fois de la liste et de
  mailles lues en entier les nomme toutes les deux. `src/lib/townsNow.ts`, `src/lib/townLayer.svelte.ts`.
- **Les plages et les domaines skiables ont leur pastille parmi les villes.** La liste des villes de l'API contient aussi
  les plages et les domaines skiables français des catalogues de Vigie (`kind` et `place_id`, ADR 0095 de vigie-api). Le
  site sert leurs noms et leurs positions, sans météo, à `/data/town-places.json?kind=beach|ski_area` (lue à l'API une fois
  par heure, gardée un jour par le navigateur) : un domaine avec son identifiant et sa taille (ses remontées et son dénivelé,
  pris au catalogue de l'API `/v1/ski/snow-summary`), une plage sans identifiant (le bouton de sa carte n'en a pas besoin).
  La page demande les domaines dès le zoom 5 et les plages dès le zoom 6,5 (les zooms de la carte de Home Assistant), une
  fois par visite, et la carte les place dans la place que laissent les villes : après toutes les villes du fond de carte,
  villages compris, si bien que les villes ont les mêmes pastilles avec ou sans eux ; les domaines qui ont le plus de
  remontées d'abord, puis le plus grand dénivelé, puis les plages ; une bande en tête de pastille montre le lieu : un drapeau
  devant la mer, aussi haute que la marée est pleine, avec une flèche pour son sens, ou des sommets blancs jusqu'où descend la
  neige, et une deuxième ligne dit la prochaine pleine ou basse mer, ou l'épaisseur de neige en haut. Les marées de toutes les
  plages tiennent dans une réponse (`/data/beach-tides.json`, `/v1/beaches/tides` de l'API), la neige du jour dans une autre
  (`/data/ski.json`), demandées quand une plage ou un domaine est en vue, puis de nouveau après 3 heures
  (`src/lib/placeMarks.ts`). Leur météo se lit comme celle d'une ville (la liste, sinon
  la maille). Leur carte a un bouton vers la page Mer du spot de surf le plus proche à moins de 5 km (une plage) ou vers la
  page Montagne (un domaine), aucun sinon. Les drapeaux des plages et les triangles des domaines des calques « Mer » et
  « Montagne & Neige » restent tels quels. `src/lib/townPlaces.ts`, `src/lib/townMarkers.ts`.
- **Autour de moi** (`/near`). Le lieu est choisi dans le navigateur (sa position, un clic sur la carte, ou l'adresse
  de la page, `#lat,lon,radius[,profile]`) et l'appariement s'y fait, sur les données que chaque visiteur charge : les
  vigilances des pays alentour (une zone qui contient le lieu, un tronçon de cours d'eau à moins de 5 km, les zones à
  moins de 2 km quand une côte simplifiée laisse le lieu dehors, comme les marges de l'API) et les dangers dans le rayon.
  Le pays où se trouve le lieu vient de frontières simplifiées (`src/lib/data/borders.json`, tous les pays des
  frontières du monde de l'API, les frontières terrestres de la France et de la Guyane venant de l'IGN ; 216 ko en Brotli).
  Un lieu ne charge que celles de sa zone, une parmi une vingtaine (`src/lib/borderAreas.ts` ; 15 ko pour la métropole et la
  Corse), qui donnent les mêmes réponses que le fichier entier ; la zone est choisie d'après le nœud de la maille du lieu, jamais
  d'après le lieu, et une page qui n'envoie pas ce nœud (les lieux suivis de la carte) lit le fichier entier. Seuls la météo et le nom d'une position ont besoin du serveur : la
  page envoie la position arrondie à la grille météo de l'API (0,05°, environ 5 km), et le serveur met en cache chaque
  point de grille et borne les requêtes qui atteignent l'API (`docs/configuration.fr.md`, « Météo par lieu »). Si le lieu
  est à une plage qui ne donne pas sur la mer ouverte, où les vagues et la marée de la maille ne valent pas, cela se cherche aussi
  dans le navigateur, dans une seule liste des plages de France (`/data/sea-shores.json`, `src/lib/sea/shores.ts`). Ce que le
  navigateur sait d'un lieu vit dans `src/lib/placeState.svelte.ts` (les vigilances, les dangers, la météo, la marée et
  les spots de surf qu'il charge quand le lieu change), et chaque carte est `src/lib/components/PlaceCard.svelte`, pour
  qu'une autre page puisse montrer les mêmes cartes d'un lieu sans les copier. Ce que la météo résume déjà (la sécheresse,
  le bulletin d'avalanches) n'est demandé en entier que là où une carte le dessine (`src/lib/placeDetails.ts`).
  Sur l'accueil d'un lieu qui n'est à aucune plage, « J'y vais ou pas ? » lit en plus la météo et les vigilances du lieu gardé
  qui est à une plage, le plus proche s'il y en a plusieurs (`src/lib/followedBeach.svelte.ts`).
  De décembre à avril, il répond aussi pour un domaine skiable, celui du lieu ou du lieu gardé le plus proche qui est à un domaine :
  son sommet et son pied, son bulletin et ses vigilances, sans « oui » si l'un d'eux manque (`src/lib/goMountain.ts`,
  `src/lib/followedMountain.svelte.ts`).
- **Recherche par nom** (`/data/places.json?q=`, et `&first=fr` depuis les pages en français : les lieux de France d'abord). Le serveur garde en mémoire les lieux GeoNames d'au moins 500
  habitants (237 435, avec les autres noms des villes de 100 000 habitants ou plus, pour que « Genève » ou « Londres »
  soient trouvées, et le nom français des villes de 50 000 habitants ou plus et des régions, affiché en français), lus
  dans `data/places.tsv.gz` à la première recherche. Dessous, en groupe à part, viennent les localités, quartiers, plages,
  îles, caps, dunes et baies de France que l'IGN nomme et que GeoNames ne contient pas (Hossegor, Avoriaz, Cap Ferret),
  issus du service de complétion de la Géoplateforme, interrogé par le serveur (jamais par le navigateur) pour une
  requête de 3 lettres ou plus sans virgule, chaque requête gardée un jour (`src/lib/server/ignPlaces.ts`,
  `src/lib/ignPlaces.ts` ; `VIGIE_IGN_COMPLETION=off` le coupe). Le navigateur interroge après 250 ms sans frappe ; un lieu
  choisi passe par le même appariement que les autres. Avec `?lat&lon` à la place, il nomme un point (le lieu « Ici » de
  l'appli Android) : parmi les lieux à moins de 1,5 km du plus proche, le plus peuplé, pour qu'une ville l'emporte sur ses
  quartiers ; aucun au-delà de 25 km.
- **Prévisions des tempêtes et des tsunamis.** Un danger que l'API marque `has_forecast` reçoit sa prévision de
  `/data/forecast/<id>.json` (`/v1/geojson/hazards/<id>/forecast`, gardée 5 minutes) : pour une tempête, le cône, la
  trajectoire, les positions prévues et les veilles et alertes côtières du bulletin ; pour un tsunami, l'épicentre et les
  heures d'arrivée que le centre d'alerte donne pour les lieux qu'il nomme. La carte les dessine, le panneau et la page
  du danger les listent avec les mots de la source, et la page d'un tsunami ajoute les messages officiels du centre
  d'alerte (`/v1/vigilances.geojson?source=tsunami`), tels quels.
- **Feux actifs** (NASA FIRMS, via l'API), éteints tant que le visiteur ne les coche pas sur la carte du monde : une
  détection n'est pas une alerte. De loin, la carte dessine des cellules qui comptent les détections des dernières 24
  heures (5°, puis 1°, puis 0,25°) ; à partir du zoom 7,5, chaque détection. Chaque niveau est découpé en tuiles fixes
  (`src/lib/fires.ts`), servies par `/data/fires/<level>/<x>_<y>.json` et gardées 10 minutes, de sorte que les requêtes à
  l'API dépendent des tuiles regardées, pas des visiteurs. La météo d'« Autour de moi » ajoute le résumé que donne l'API
  des feux dans un rayon de 50 km. Le crédit et l'avertissement de la NASA sont montrés avec les données.
- **Radar de pluie** (Météo-France, via l'API, `GET /v1/radar/france`), une carte au-dessus de la carte tant qu'elle est
  sur la France (`src/lib/radar.ts`, `radarLayer.svelte.ts`, `components/RadarCard.svelte`) : les 35 dernières minutes
  (8 images, espacées de 5 minutes), Lecture, un curseur, la légende. La liste des images est `/data/radar.json`
  (gardée 5 minutes, demandée au plus une fois toutes les 5) ; les tuiles sont relayées par
  `/data/radar/<epoch>/<z>/<x>/<y>.png` (seulement les images que l'API liste ; gardées un jour par les navigateurs, la
  limite de débit du site compte les images à part), de sorte que les requêtes d'un visiteur vont au site, jamais à la
  façade de l'API qui a une limite de débit. La carte ne dessine que l'image affichée jusqu'à la première lecture ou au
  premier mouvement du curseur, puis charge les 8 images (environ 20 tuiles chacune sur un écran) pour que l'animation
  n'attende pas. De la pluie mesurée, pas une prévision.
- **Vent mesuré** (Météo-France, via l'API : `GET /v1/stations/wind` pour les stations au sol, `GET /v1/sea/buoys` pour
  les bouées du large), une couche de la carte, éteinte tant que le visiteur ne l'allume pas (`src/lib/wind.ts`,
  `windLayer.svelte.ts`, `components/WindCard.svelte`) : une pastille ronde par station, un carré par bouée, le vent
  moyen en km/h ou en nœuds, un bec vers où va le vent, la rafale en petit quand elle dépasse le vent moyen de 15 km/h ou
  plus, une fenêtre avec le détail. Là où des pastilles se toucheraient, la plus forte est gardée (`declutter`, toutes
  les stations comptent, les sommets aussi). Le site lit la liste entière une fois toutes les 3 minutes pour tous les
  visiteurs et en sert une vue (`/data/wind.json?bbox=` en degrés entiers). Que la couche soit allumée et l'unité restent
  dans le navigateur (`localStorage`, `vigie-wind-map`). Du vent mesuré, pas une prévision.
- **Vent prévu** (AROME et ARPEGE de Météo-France, via l'API : `GET /v1/wind/field`, son ADR 0038), une couche de la
  carte, éteinte tant que le visiteur ne l'allume pas (`src/lib/windField.ts`, `windFieldLayer.svelte.ts`,
  `windFlow.ts`) : de fins traits qui suivent le vent à 10 m de l'heure pleine la plus proche de maintenant, sur un canevas
  à part au-dessus de celui de MapLibre (voir l'ordre plus bas), environ 30 images par seconde, moins quand une image occupe
  la page plus longtemps que cela (la suivante attend deux fois plus : environ la moitié du temps de la page reste au reste,
  `flowWait` de `windFlowMath.ts`) (un trait par 25 x 25 pixels, chacun une courte ligne passant par les dernières
  positions de sa tête, estompée avec l'âge), rien n'est dessiné pendant que la carte bouge, des traits fixes avec « réduire les animations ». Les grilles sont des images (le
  rouge pour la composante est, le vert pour la composante nord, le bleu là où le modèle a une valeur) : celle du monde
  (0,5°) toujours, celle de l'Europe (0,2°) à partir du zoom 3, celle de la France (AROME, 0,05°) à partir du zoom 5, la
  plus fine qui a une valeur l'emportant et se fondant dans la plus grossière sur son bord. La liste est
  `/data/wind-field.json` (gardée 5 minutes, redemandée toutes les 10 minutes et au changement d'heure) ; les images sont
  relayées par `/data/wind-field/<level>/<hour>-<run>.png` (seulement celles que la liste nomme ; gardées un jour par les
  navigateurs). Le choix reste dans le navigateur (`localStorage`, `vigie-wind-field`). Une prévision, ni une mesure ni
  une vigilance.
- **Ordre des couches de la carte**, du bas vers le haut : le fond de carte ; les vigilances (zones, cours d'eau,
  séismes, la prévision d'un cyclone, avec l'aurore et l'éclipse dessous) ; le radar de pluie ; les noms du fond de carte,
  lisibles par-dessus la pluie ; les autres couches du site (feux, marées, spots de surf, étiquettes) et ce que le visiteur
  a choisi ; puis, par-dessus le canevas de MapLibre, les marqueurs des vigilances, les traits du vent prévu, les pastilles
  du vent mesuré et leur carte (`MapView.svelte` : les vigilances et le radar passent sous la première étiquette du fond de
  carte, le radar après elles ; z-index dans le conteneur propre de la carte, isolé pour que les boutons de MapLibre et
  les cartes du site restent au-dessus). `e2e/layer-order.spec.ts` le vérifie, en lisant la carte par `window.vigieMap`,
  posé seulement dans un navigateur piloté par des tests (`navigator.webdriver`).
- **Pays couverts.** Quels pays ont des vigilances officielles, c'est la réponse de l'API (`/v1/vigilances/countries`,
  gardée 10 minutes), donnée avec les pages qui en ont besoin (la carte du monde, autour de moi, la liste des pays) :
  elle dépend des réglages de l'API. Les fichiers propres au site ne contiennent que les boîtes et les frontières
  simplifiées des pays dont l'API a une frontière, pour qu'« Autour de moi » puisse nommer un pays sans source.
- **Comptes** (sur invitation, sauf `VIGIE_SIGNUP=open`, `DATABASE_URL`). Le PostgreSQL propre au site ; l'API ne connaît jamais les personnes.
  La connexion se fait par passkey (WebAuthn, `@simplewebauthn/server` ; le site ne garde que la clé publique), par un
  code envoyé par e-mail ou par Google (`src/lib/server/signIn.ts`, `google.ts`), si le serveur règle ces deux derniers. Une
  session est un jeton aléatoire dans un cookie HttpOnly, stocké sous forme de SHA-256, comme les codes d'invitation. Les
  pages du compte sont privées (`Cache-Control: private, no-store`, jamais gardées par le service worker) ; les pages
  publiques ne lisent pas la session, donc elles restent identiques pour tout le monde et peuvent être mises en cache. Les
  zones sont des géographies PostGIS (un cercle est stocké comme son tampon), pour que les alertes puissent leur être
  appariées en une seule requête. Les tests de bout en bout font tourner le vrai schéma sur PGlite (PostgreSQL en
  WebAssembly) et fabriquent des passkeys avec l'authentificateur virtuel de Chromium.
- **La page d'une journée** (`/home/day?d=2026-12-24&h=16#lat,lon,km`), ouverte par un jour, une heure ou un titre de l'Accueil,
  est la même que celle de l'appli Android : `src/lib/dayPage.ts` calcule les jours, les 24 heures et la phrase avec les règles de
  l'appli (ses tests reprennent les siens), `HourStrip.svelte` dessine les heures. Le jour et l'heure sont dans la requête, le lieu
  reste dans le fragment. Après les 72 heures de `hourly`, elle continue avec `temp_hourly`, `rain_hourly` et `code_hourly` ; le
  vent est alors celui du jour, l'UV l'est toujours. Le décalage horaire du lieu est celui de la réponse, même après un changement
  d'heure.
- **Ma page** (données du compte, pas encore de page). Un compte garde des lieux (un point, un rayon, un profil ; la
  maison en est un, stockée à environ 1 km près et jamais publique), des pages (un titre et des blocs, chaque bloc une
  carte d'un lieu) et des liens privés vers une page (seul le hachage du secret est gardé). `src/lib/pageConfig.ts` et
  `src/lib/myPlaces.ts` valident ce qu'envoie un navigateur ; la base répète les limites, pour qu'un bogue ne puisse pas
  stocker une maison à la rue près ni une page que le site ne sait pas montrer. La position du visiteur n'est pas dans
  ces données, sauf si la personne l'enregistre comme un lieu.
- **Service worker** (`src/service-worker/index.ts` ; la façon de répondre à chaque requête est dans
  `src/lib/swRoutes.ts`, testée). Il garde les fichiers propres au site à son installation, sauf ceux dont la plupart
  des visites ne se servent pas, gardés quand une page les demande : la carte Home Assistant des widgets, les WOFF de
  secours des polices, et ce que les pages n'importent qu'à la demande, comme les frontières détaillées autour d'un lieu
  (`precachePlan` dans `src/lib/swCache.ts`, d'après le manifeste du build client). Il garde aussi les fichiers du fond de
  carte dont l'adresse change avec leur contenu (les tuiles d'une planète d'OpenFreeMap, les glyphes, les sprites et le
  relief ; sous `/data/basemap/`, tout sauf un style) d'une version du site à la suivante, 400 au plus. Les pages viennent
  d'abord du réseau, la dernière copie étant montrée sans réseau, et pendant que le frontal répond 502 ou 504 si elle a
  moins de cinq minutes (le temps d'un redémarrage du site ; une copie plus ancienne montrerait comme actuelle une page qui
  ne l'est plus, et l'erreur passe : `answerNetworkFirst`) ; `/data/*` n'est servi depuis sa copie que tant que le
  `Cache-Control` de la réponse elle-même permet un cache (`max-age`, puis `stale-while-revalidate` pendant qu'on va
  chercher la suivante), donc jamais plus ancien que ce que le cache du navigateur lui-même pourrait servir, et un 502 ou
  un 504 de `/data/*` passe tel quel (le site répond lui-même 502 tant que l'API ne répond pas) : la page garde ce qu'elle
  montre. Les pages et
  les données sont gardées par la langue dans laquelle elles ont été faites (`Content-Language`, posé par
  `src/hooks.server.ts`) et cherchées dans la langue de la visite (`?lang`, sinon la dernière réponse du site) : une copie
  dans une langue ne remplace jamais l'autre. Rien d'un compte, de sa connexion, de ses invitations ni d'un lien privé
  n'est gardé, pas plus que toute réponse marquée `private` ou `no-store`. Une nouvelle version prend la main tout de
  suite et garde les fichiers de la version d'avant, pour qu'une page laissée ouverte (le widget de l'appli Windows)
  ne garde pas l'ancien worker et ne casse pas.
- **Identifiants.** Un danger garde l'identifiant de l'objet de l'API. L'identifiant d'une vigilance est
  l'identifiant du message officiel plus le premier code de sa zone : un message CAP couvre souvent plusieurs zones,
  que l'API renvoie comme une vigilance chacune.
- **Aucune donnée n'est inventée.** Une valeur que l'API n'a pas donnée n'est pas montrée (ou s'affiche « – »). Les
  textes de l'émetteur sont montrés tels quels, dans les langues de l'émetteur. Le niveau et le phénomène que montre le
  site viennent des champs dérivés de l'API et sont signalés comme dérivés.
- **Vie privée.** Les polices sont embarquées. Aucun script tiers, aucune mesure d'audience, un seul cookie sans
  compte (la langue ; un écran qu'on relie en reçoit un autre, 15 minutes).
  Les seuls hôtes tiers sont ceux de la carte, chargés par le navigateur du visiteur : le fond de carte (OpenFreeMap) et
  les couches de l'IGN pour la France : relief, photo aérienne et détails de la BD TOPO (sa Géoplateforme,
  `data.geopf.fr`, `src/lib/ign.ts`), qui peuvent être coupées.

## Fichiers

| Chemin                                                  | Rôle                                                                                                                                                                                                                                               |
| ------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `src/lib/server/vigie.ts`, `cache.ts`                   | Le client de l'API et son cache (le seul endroit qui parle à l'API).                                                                                                                                                                               |
| `src/lib/transform.ts`                                  | Des réponses de l'API aux modèles du site (fonctions pures, testées).                                                                                                                                                                              |
| `src/lib/geo.ts`, `src/lib/data/countries.json`         | Les boîtes de chaque pays dont l'API a une frontière (Natural Earth, domaine public, par `scripts/build-countries.mjs` ; relancez-le quand les frontières de l'API changent).                                                                      |
| `src/lib/near.ts`, `src/lib/data/borders.json`          | Où se trouve un lieu : les vigilances qui le couvrent, les cours d'eau et les dangers alentour, son pays (frontières simplifiées par `scripts/build-countries.mjs` ; frontières terrestres de la France : IGN, Licence Ouverte 2.0).               |
| `src/lib/borderAreas.ts`, `src/lib/data/border-areas/`  | Les frontières de chaque zone du monde, découpées dans `borders.json` sans changer une réponse par `scripts/build-border-areas.mjs` ; à relancer après `build-countries.mjs`.                                                                      |
| `src/lib/sentence.ts`, `src/lib/profiles.ts`            | Autour de moi : le lieu en une phrase, et l'ordre des cartes pour chaque profil.                                                                                                                                                                   |
| `src/lib/events.ts`                                     | Le monde en événements (`/v1/events`, compact, lu par le serveur toutes les 5 min et servi périmé pendant qu'on le relit) : les titres, la phrase.                                                                                                 |
| `src/lib/followed.ts`                                   | Les lieux suivis dans le navigateur (localStorage, jamais envoyés) ; ceux d'un compte viennent de `/account/places.json` (privé).                                                                                                                  |
| `src/lib/places.ts`, `src/lib/server/places.ts`         | La recherche par nom, et les lieux gardés en mémoire (`data/places.tsv.gz`, construit par `scripts/build-places.mjs`).                                                                                                                             |
| `src/lib/sea/`, `src/routes/sea/`                       | Les pages de la mer : les verdicts de chaque spot (`/sea`) et le catalogue de la côte (`/sea/places`, depuis `GET /v1/sea/places` ; autour de moi : `/data/sea-places.json`).                                                                      |
| `src/routes/sea/communes/`                              | Les plages d'une commune sur une carte et en liste (`/sea/communes/<id>`, depuis `GET /v1/sea/communes/{id}`) : `src/lib/sea/communes.ts`.                                                                                                         |
| `src/lib/server/db.ts`, `migrations/`                   | La base de données des comptes et son schéma, migré au démarrage.                                                                                                                                                                                  |
| `scripts/patch-postgres.mjs`                            | Lancé par `npm ci` : corrige le pilote PostgreSQL, qui arrêtait le site quand sa connexion était perdue au milieu d'une transaction. La construction de l'image vérifie que c'est fait.                                                            |
| `src/lib/server/accounts.ts`, `passkeys.ts`             | Les sessions, les invitations, l'export et la suppression ; les cérémonies de passkey.                                                                                                                                                             |
| `src/lib/server/savedPlaces.ts`, `pages.ts`             | Les lieux et les pages d'un compte (limites, une seule maison, les blocs d'un lieu supprimé retirés des pages).                                                                                                                                    |
| `scripts/invite.mjs`                                    | Les invitations (et `--list`, `--recover`), lancées par la personne qui fait tourner le site.                                                                                                                                                      |
| `src/lib/server/notify.ts`, `ruleAlerts.ts`             | Les notifications : un passage les écrit dans la base, puis `dispatcher.ts` les envoie hors de toute transaction et écrit ce que chacune est devenue. `ruleAlerts.ts`, `ruleWords.ts` : les alertes calculées par Vigie.                           |
| `src/lib/spotAlerts.ts`, `src/lib/server/spotAlerts.ts` | Le bon créneau d'une activité sur un spot (19 h et 7 h, heure de Paris) et la neige fraîche d'un domaine skiable, des alertes calculées par Vigie : `/v1/activities/overview` et `/v1/ski/snowfall` lus une fois pour toutes les règles.           |
| `src/lib/rainSoon.ts`, `src/lib/server/rainAlerts.ts`   | La pluie imminente, une alerte calculée par Vigie : `/v1/rain/soon` lu pour les lieux qui l'ont, dite une fois par averse ; les règles de l'appli sur `/account/app/alerts` ; `scripts/rain-alerts.mjs` pour la personne qui fait tourner le site. |
| `src/lib/gustHail.ts`, `src/lib/server/gustAlerts.ts`   | Les fortes rafales et la grêle possible sur un lieu dans les 6 heures, des alertes calculées par Vigie : `/v1/gusts-hail/soon` (AROME-PI) lu pour les lieux qui les ont, dites une fois par épisode.                                               |
| `src/lib/auroraAlert.ts`, `server/auroraAlerts.ts`      | Les aurores visibles sur un lieu la nuit qui vient, une alerte calculée par Vigie : `/v1/sky/aurora` lu pour les lieux qui l'ont, dite une fois par nuit.                                                                                          |
| `src/lib/server/budget.ts`                              | La borne quotidienne des requêtes météo qui atteignent l'API.                                                                                                                                                                                      |
| `src/lib/components/PlaceWeather.svelte`                | La météo d'un lieu dans sa rangée du « Lieu » : chaque chose dite une fois, une seule carte par temps calme (`calmPlace.ts`), le reste en rangées repliées.                                                                                        |
| `src/lib/components/MoreRow.svelte`                     | Une rangée repliée en bas de page, dans `MoreRows.svelte` ; laissée ouverte, elle le reste à la visite suivante (`openRows.svelte.ts`).                                                                                                            |
| `src/lib/components/PointWeather.svelte`                | La météo d'un lieu (`/v1/point`), avec le crédit de chaque bloc.                                                                                                                                                                                   |
| `src/lib/components/MapView.svelte`                     | La carte MapLibre : zones de vigilance, dangers, sélection, prévision d'un danger.                                                                                                                                                                 |
| `src/lib/components/ForecastDetails.svelte`             | Les positions prévues d'une tempête et ses alertes côtières, les heures d'arrivée d'un tsunami, avec les mots de la source.                                                                                                                        |
| `src/routes/`                                           | Les pages (`/`, `/near`, `/countries`, `/country/<cc>`, `/country/<cc>/<area>`, `/warning/<cc>/<id>`, `/alert/<id>`, `/sources`, `/about`) et les réponses de données (`/data/*`).                                                                 |
| `e2e/`                                                  | Les tests de bout en bout et les réponses enregistrées de l'API qu'ils rejouent.                                                                                                                                                                   |
| `deploy/deck/`                                          | Quadlets Podman et Caddyfile pour un serveur domestique (le Steam Deck).                                                                                                                                                                           |
| `deploy/vps/`                                           | Quadlets Podman, Caddyfile, pare-feu et sauvegardes pour l'instance publique sur un serveur loué.                                                                                                                                                  |
