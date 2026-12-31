<img src="static/favicon.svg" alt="" width="72" height="72">

# Vigie Web

_[Read this document in English](README.md)_

Un projet personnel, fait avec l'aide de l'IA et partagé au cas où il servirait à quelqu'un. Il est fourni tel quel,
sans aucune promesse de support, de disponibilité ni d'exactitude.

Vigie Web est un site qui montre sur des cartes les dangers naturels du monde (séismes, cyclones, volcans,
inondations…) et les vigilances météo officielles que l'[API Vigie](https://github.com/Axellum/vigie-api)
rassemble à partir de sources publiques. Il n'appelle lui-même aucun fournisseur de données : il lit une instance de
l'API Vigie, qui garde chaque flux en cache une seule fois pour tout le monde.

> **Ce n'est pas un service d'alerte officiel.** Les alertes sont relayées à partir de flux publics. Elles peuvent
> arriver en retard, être incomplètes ou fausses. Suivez les vigilances de vos autorités nationales.

Instance publique : <https://vigie.auxfilsdesidees.fr>

![La carte du monde de Vigie Web : le point du moment, les alertes les plus fortes d'abord, les dangers sur la carte](docs/images/map.png)

## Ce qu'il montre

- une page d'accueil pour un lieu : ce qui est en vigueur, le temps qu'il fait, la pluie dans l'heure et les prochains
  jours ;
- une carte du monde des dangers en cours et, pour les pays couverts, des vigilances officielles, qui s'ouvre sur « le
  point » : ce qui est rouge, puis ce qui compte, les événements de l'API (`/v1/events`) les plus forts d'abord, orange
  et rouge avant le reste ; il suit la carte (le monde, ou la zone affichée), chaque événement se déplie en ses
  vigilances officielles ou en ses dangers, et des filtres fins (phénomènes, niveau, période, type de source) vivent
  dans l'adresse de la page ;
- les lieux suivis, en petites cartes avec ce qui est en vigueur à cet endroit ;
- une page par pays et par zone, et une page par alerte avec le texte de l'émetteur tel quel ;
- « Autour de moi » : pour un lieu (trouvé par son nom, par la position du navigateur, par un clic sur la carte ou par
  l'adresse de la page), les vigilances officielles qui le couvrent, les dangers alentour, sa météo, la mer, les spots de
  surf, le ciel et l'air, dans des cartes qu'un profil (surf, montagne, jardin…) ordonne, avec le lieu résumé en une
  phrase ; le lieu reste dans le navigateur, seule une position arrondie à la grille météo (environ 5 km) est envoyée,
  pour la météo et le nom du lieu ; on peut suivre des lieux sans compte, dans le navigateur seulement ;
- la mer (spots de surf, marées, bouées, lieux du littoral), la montagne (domaines skiables, bulletins d'avalanche), le
  ciel (aurores, éclipses) et les conseils aux voyageurs, chacun sur sa page ;
- des pages pour un écran au mur et un petit widget ([`docs/tv.fr.md`](docs/tv.fr.md),
  [`docs/widget.fr.md`](docs/widget.fr.md)) ;
- l'état de chaque source, sa licence et son crédit ;
- des comptes sans mot de passe, quand le serveur a une base de données : une passkey et, si le serveur les règle, un code
  par e-mail ou Google ; sur invitation, sauf si le serveur ouvre l'inscription ; export et suppression depuis la page du
  compte.

## L'appli Android

Le dossier [`android/`](android/) contient une appli native (Kotlin et Jetpack Compose) qui lit la même API Vigie
publique : la météo et les vigilances officielles des lieux choisis, la pluie à 5 minutes dans l'heure, les frises sur
72 heures et 14 jours, la mer, les plages et les stations de ski autour, les créneaux d'activités, des alertes sur
critères et des widgets pour l'écran d'accueil. Elle est en test fermé sur Google Play (France, Belgique, Suisse,
Luxembourg, Monaco et Turquie) : pour l'essayer, voir la [page des testeurs](https://vigie.auxfilsdesidees.fr/testeurs).
Pour la construire : [`android/README.md`](android/README.md) (en anglais).

|                                                                          Accueil : météo, pluie dans l'heure, 72 h et 14 jours                                                                           |                                                                                   Mer : vagues, marée et créneaux d'activités                                                                                   |
| :------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------: | :-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------: |
| <img src="docs/images/android-home.png" alt="Écran d'accueil de l'appli Android Vigie : conditions actuelles, jauges, arc solaire, pluie à 5 minutes dans l'heure, frises 72 h et 14 jours" width="280"> | <img src="docs/images/android-sea.png" alt="Écran Mer de l'appli Android Vigie : vagues, houle, vent, baïnes, qualité de l'eau, créneaux surf, kite, bateau, pêche à pied et courbe de marée 24 h" width="280"> |

## Lancer

Node.js 22 ou plus récent, et une API Vigie qui tourne.

```
npm ci
VIGIE_API_URL=http://127.0.0.1:8080 npm run dev
```

`npm run build` écrit un serveur Node dans `build/` (`node build` le démarre). Les réglages sont des variables
d'environnement, listées dans [`docs/configuration.fr.md`](docs/configuration.fr.md).

## Licence, données et crédits

Le code écrit pour le site et l'appli Android est un logiciel libre sous
[licence GNU Affero GPL, version 3 ou suivante](LICENSE) (texte en anglais), avec une
[permission pour les bibliothèques de Google](android/ADDITIONAL-PERMISSION.md) dans l'appli. La copie de la
carte Home Assistant dans `static/ha-card/` reste sous [licence MIT](LICENSES/MIT.txt), comme dans
[vigie-api](https://github.com/Axellum/vigie-api). Ce que d'autres ont fait garde sa licence : les bibliothèques, les polices,
les [fonds de carte embarqués dans l'appli](android/app/src/main/assets/map/README.md) et le lanceur Gradle. En bref
(c'est le texte de la licence qui compte) :

- utilisez-le, modifiez-le et faites-le tourner pour vous comme vous voulez ;
- si vous le transmettez, ou si vous ouvrez à d'autres, par le réseau, une version que vous avez modifiée, proposez-leur son
  code source sous la même licence ;
- ce qui a été publié sous licence MIT avant ce changement le reste ;
- la licence ne donne pas le droit de prendre le nom Vigie ou son logo comme marque : merci de donner un autre nom à une
  version modifiée.

Copyright © 2026 Axel Duviella. <!-- vie-privee-ok -->

Les données n'en font pas partie : elles appartiennent à chaque fournisseur et restent sous les
conditions de celui-ci, que l'API Vigie liste dans son `SOURCES.md`. Chaque page montre le crédit des sources qu'elle
affiche. Le fond de carte est © OpenMapTiles et © les contributeurs d'OpenStreetMap, servi par OpenFreeMap ; le relief,
la photo aérienne et les détails de la BD TOPO de la France sont ceux de l'IGN (Géoplateforme, Licence Ouverte 2.0). Les
lieux de la recherche par nom viennent de [GeoNames](https://www.geonames.org/) (CC BY 4.0, `data/places.tsv.gz`) et, pour
les localités et les stations de France, du service de complétion de l'IGN (Licence Ouverte 2.0, interrogé par le
serveur) ; les frontières viennent de Natural Earth (domaine public), sauf les frontières terrestres de la France et de la
Guyane : les départements ADMIN EXPRESS COG CARTO de l'IGN (Licence Ouverte 2.0, `scripts/build-countries.mjs`). Les
lieux dessinés sur les pages des plages et des domaines skiables viennent de l'IGN (Licence Ouverte 2.0) :
`src/lib/scene/place/views/NOTICE.md`. L'appli Android en dessine de plus anciens, tirés de l'IGN, d'OpenStreetMap (ODbL) et de
SRTM : `src/lib/scene/data/NOTICE.md`, `src/lib/scene/coasts/NOTICE.md`.
