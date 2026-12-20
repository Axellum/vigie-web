# Le fond de carte de Vigie

_[Read this page in English](basemap.md)_

Les cartes du site dessinent les styles d'OpenFreeMap (Positron pour le thème clair, Dark pour le thème sombre,
repeint en bleu nuit : voir [Comment le site la lit](#comment-le-site-la-lit)). Leurs tuiles viennent de deux
endroits :

- **les zooms 0 à 5 pour le monde entier, 0 à 8 pour la France métropolitaine et les départements d'outre-mer** : la
  copie propre à Vigie, servie par le Caddy du site comme des fichiers statiques (`/data/basemap/<date>/...`) ;
- **tout le reste** : OpenFreeMap, comme avant.

La copie contient les tuiles mêmes d'OpenFreeMap (schéma OpenMapTiles), réduites à ce que les deux styles dessinent à
chaque zoom. La carte a le même aspect ; les tuiles sont bien plus légères, parce que les tuiles de bas zoom d'OpenFreeMap
portent les noms des lieux dans environ 80 langues et des objets que ces styles ne dessinent jamais. Ce que garde une
tuile est décrit en tête de [`scripts/build-basemap.mjs`](../scripts/build-basemap.mjs) ; les zooms et les boîtes sont
dans [`src/lib/basemap-coverage.json`](../src/lib/basemap-coverage.json).

Le site ne lit sa copie que si `VIGIE_BASEMAP` nomme un dossier (`docs/configuration.fr.md`) ; sans cela, les cartes ne
lisent qu'OpenFreeMap, comme avant.

## Ce qui est servi

Pour une planète d'OpenFreeMap (un dossier nommé par sa date, par exemple `20261122`), à
`https://<site>/data/basemap/<date>/` :

| Chemin                                  | Quoi                                                                                                                                                                                                                                                          |
| --------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `<theme>/{z}/{x}/{y}.pbf`               | Une tuile de `light` ou de `dark`, un fichier chacune, envoyée compressée en gzip (`Content-Encoding: gzip`). Une tuile absente de la copie répond 404.                                                                                                       |
| `<theme>.pmtiles`                       | Les mêmes tuiles dans un seul fichier (PMTiles v3), lu par requêtes de plage.                                                                                                                                                                                 |
| `sprites/ofm_f384/ofm{,@2x}.{json,png}` | Les sprites d'OpenFreeMap, tels quels.                                                                                                                                                                                                                        |
| `fonts/<fontstack>/<range>.pbf`         | Les glyphes des polices que les styles utilisent, les plages qu'une carte peut demander (pas celles des écritures chinoise, japonaise et coréenne, que MapLibre dessine avec les polices de l'appareil) ; une plage absente est renvoyée à OpenFreeMap (302). |
| `preview/<theme>-<view>.webp`           | Des images fixes du monde et de la France, montrées pendant que le code de MapLibre se charge (`src/lib/basemapPreview.ts`).                                                                                                                                  |
| `manifest.json`                         | Ce qui a été construit : la planète, les tailles et le nombre de tuiles par zoom.                                                                                                                                                                             |

Chaque fichier a `Cache-Control: public, max-age=31536000, immutable` (un dossier ne change jamais : une nouvelle planète
est un nouveau dossier) et `Access-Control-Allow-Origin: *`. Le service worker du site les garde (`LOCAL_BASEMAP` dans
`src/lib/swRoutes.ts`).

## Comment le site la lit

Le style que sert le site (`/data/basemap/<theme>.json`) est celui d'OpenFreeMap, avec trois changements quand
`VIGIE_BASEMAP` est posé (`withVigieBase` dans `src/lib/server/basemap.ts`) :

- `sources.openmaptiles.tiles` devient une adresse du protocole `vigie-base://`, qui nomme le dossier local et l'adresse
  des tuiles d'OpenFreeMap (`src/lib/basemapTiles.ts`). Pour chaque tuile que MapLibre demande, le site lit sa copie
  quand elle la contient (`heldTile`), sinon, ou quand la copie répond autre chose que 200, celle d'OpenFreeMap. Une
  seule source et un seul jeu de couches : la carte, ses étiquettes et les villes lues dans sa couche `place` marchent
  comme avant, à tous les zooms.
- `sprite` et `glyphs` pointent vers le dossier (adresses complètes : MapLibre les veut).

Le style sombre est aussi repeint, que `VIGIE_BASEMAP` soit posé ou non (`tuneDarkStyle` et sa table
`DARK_LAYER_PAINT`, même fichier) : les couleurs de ses couches changent, rien d'autre (mêmes couches, même ordre,
mêmes filtres et mêmes largeurs). Aucune surface n'est plus claire que ce qui garde les couleurs dessinées par-dessus
la carte (chaque cran du vent, le rouge des vigilances) à un contraste de 3 sur elle : les zones bâties, les glaciers,
les bâtiments et les aéroports ont donc la clarté de la terre, et les bâtiments s'en distinguent par leur contour. Le
style clair est servi tel qu'OpenFreeMap l'écrit. Qui lit `/data/basemap/dark.json` dessine le style repeint : le
site, l'appli Android (qui en emporte aussi une copie, écrite par `android/tools/basemap_assets.py` et comparée à la
table par un test) et la carte Home Assistant. Les couleurs de la terre et de l'eau sont réécrites là où elles sont
peintes avant l'arrivée des tuiles, dans `src/app.css` (`--map-land`, `--map-water`) et dans l'appli (`SeaMap.LAND`,
`SeaMap.WATER`) : les changer ensemble. `src/lib/server/basemapContrast.test.ts` tient les contrastes des routes, des
noms et des couleurs dessinées par-dessus la carte.

Chaque page de carte montre l'image d'aperçu qui contient sa première vue (`previewFor`), placée et mise à l'échelle comme
MapLibre dessinera cette vue, jusqu'à ce que MapLibre ait dessiné.

## Construire une planète (une fois par mois)

Depuis une copie du dépôt où `npm ci` est fait, hors de tout dossier dont le nom commence par un point :

```
node scripts/build-basemap.mjs --out ../basemap-build --cache ../basemap-cache --mbtiles
node scripts/build-basemap-preview.mjs --dir ../basemap-build/<date>
```

La première commande télécharge depuis OpenFreeMap les tuiles de la planète actuelle pour les zooms ci-dessus (environ
150 Mo, gardées dans `--cache` pour un second passage), les réduit avec les styles qu'OpenFreeMap sert ce jour-là, et
écrit `../basemap-build/<date>/` et, avec `--mbtiles`, `../basemap-build/mbtiles/vigie-base-<theme>-<date>.mbtiles`.
Elle refuse une date déjà construite. La seconde dessine les images d'aperçu avec MapLibre dans Chromium (celui de
Playwright), à partir du seul dossier construit.

Ensuite, sur le serveur (`deploy/vps/README.md` (en anglais), « Vigie's base map ») :

```
deploy/vps/deploy.sh basemap ../basemap-build/<date>
```

Les tuiles au-delà du zoom 8 sont toujours celles de la planète actuelle d'OpenFreeMap (à travers le style), donc la copie
et elles peuvent venir de planètes éloignées de quelques semaines ; à ces zooms, la différence ne se voit pas.

## Crédits

Données © les contributeurs d'OpenStreetMap (ODbL), schéma OpenMapTiles (CC BY 4.0), Natural Earth (domaine public),
tuiles, sprites et glyphes Noto (OFL) faits par OpenFreeMap. La carte montre l'attribution du style comme avant ; la page
des sources dit que le site sert une copie.

## Pour d'autres clients

Le dossier est public et se lit de la même façon pour tout client de l'adresse du site. La réécriture du style ci-dessus
est tout le contrat ; un client qui dessine lui-même les styles d'OpenFreeMap peut faire pareil :

- **Web (la carte Home Assistant, MapLibre GL JS)** : soit le même protocole que le site (copiez `src/lib/basemapTiles.ts`
  et `src/lib/basemap-coverage.json`, `maplibregl.addProtocol('vigie-base', loadTile)`, et les trois changements de style
  ci-dessus), soit l'archive avec la bibliothèque `pmtiles` (`new pmtiles.Protocol()`, une source
  `pmtiles://https://<site>/data/basemap/<date>/<theme>.pmtiles` jusqu'à `maxzoom` 8, et la source d'OpenFreeMap à partir
  du zoom 9). Le style propre au site porte déjà l'adresse du protocole : un client qui enregistre le protocole peut lire
  `https://<site>/data/basemap/<theme>.json` tel quel.
- **Android (MapLibre Native)** : MapLibre Native ne demande rien pour une adresse `vigie-base://` (son journal dit « Unable
  to parse resourceUrl ») ; l'appli de ce dépôt réécrit donc le style du site en le lisant (`android/.../data/BaseTiles.kt`) :
  les tuiles deviennent `https://<site>/data/basemap/<date>/<theme>/{z}/{x}/{y}.pbf?then=<OpenFreeMap>`, et un intercepteur
  du client HTTP de MapLibre demande au site une tuile que la copie contient, à OpenFreeMap sinon, ou quand le site ne
  répond pas 200. Les sprites et les glyphes de la copie sont servis par la copie de ceux d'OpenFreeMap que l'appli emporte.
  Les zooms et les boîtes y sont réécrits, et un test les compare à `src/lib/basemap-coverage.json` : changer les deux.
  Les fichiers `.mbtiles` qu'écrit `--mbtiles` sont une autre voie (une source `mbtiles://<path>` jusqu'au zoom 8 à côté de
  celle d'OpenFreeMap à partir du zoom 9), que l'appli n'utilise pas.
- **La date** : le dossier courant est celui que nomme le style du site (`glyphs` dans `/data/basemap/<theme>.json`) ; un
  client qui garde une date continue de fonctionner tant que le serveur garde ce dossier (les trois derniers).
