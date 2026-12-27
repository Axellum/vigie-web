# Écrans pour télévisions

_[Read this page in English](tv.md)_

`/tv` est une page pour une télévision ou un écran que personne ne touche : dans une capitainerie, un club house, une
boutique en bord de mer. Elle montre la mer et la météo d'un lieu, lisibles de quelques mètres, et se tient à jour toute
seule. Elle est faite avec l'IA et partagée au cas où elle servirait ; elle ne remplace pas les vigilances officielles
(Météo-France, CROSS, capitainerie), et le dit sur chaque écran.

Ouvrez `/tv` sans lieu pour obtenir la liste des lieux ; chacun est un lien. Un écran se règle entièrement par son
adresse, pour qu'il survive à un redémarrage du navigateur de la télévision :

```
https://<the site>/tv?spot=soorts-hossegor-plage-sud-point-d-or&preset=port
```

| Paramètre | Valeurs                           | Par défaut          | Sens                                                                                                                  |
| --------- | --------------------------------- | ------------------- | --------------------------------------------------------------------------------------------------------------------- |
| `spot`    | un identifiant des spots de surf  | – (une liste)       | Le lieu. `/surf` et `/v1/surf/spots` donnent les identifiants.                                                        |
| `preset`  | `port`, `club`, `shop`            | `port`              | À quoi sert l'écran : le bateau et le vent (port), la houle et le vent (club), la journée (boutique).                 |
| `panels`  | `cadran`, `verdicts`, ou les deux | `cadran,verdicts`   | `cadran` : trois instruments (vent, marée, houle ou bateau). `verdicts` : la réponse d'abord, une carte par activité. |
| `d`       | 5 à 300                           | `20`                | Secondes pendant lesquelles un panneau reste quand il y en a deux.                                                    |
| `theme`   | `auto`, `day`, `night`            | `auto`              | `auto` suit le soleil du lieu ; les heures viennent des mêmes données que l'écran.                                    |
| `r`       | 60 à 3600                         | `300`               | Secondes entre deux lectures de la page.                                                                              |
| `reload`  | 1 à 48                            | `12`                | Heures entre deux rechargements complets de la page (contre un navigateur qui grossit au fil des jours).              |
| `lang`    | `fr`, `en`                        | celle du navigateur | La langue de l'écran.                                                                                                 |

Une valeur qui n'a pas de sens est remplacée par sa valeur par défaut, jamais par une erreur.

## Régler un écran à la souris

`/screens` (« Écrans TV » en pied de chaque page) écrit cette adresse à partir de choix : le lieu (dans la liste de
`/v1/surf/spots`), à qui l'écran est destiné, ce qui défile et pendant combien de temps, le jour et la nuit, la langue, et,
dans « Réglages avancés », les durées de lecture et de rechargement. Elle n'enregistre rien : les choix vivent dans
l'adresse de la page elle-même (`/screens?spot=…&preset=club`), donc un rechargement les garde et un lien les envoie à
quelqu'un. L'adresse de l'écran est montrée avec un bouton pour la copier et un lien pour l'ouvrir.

- Seul ce qui diffère des valeurs par défaut est écrit, sauf `lang`, qui est toujours là : le navigateur d'une télévision
  n'a pas forcément la langue de la boutique. Sur la page, `lang` règle la langue de la page elle-même et `tvlang` celle de
  l'écran.
- Avec un seul panneau, `d` est omis : il ne veut alors rien dire.
- L'adresse est construite par `src/lib/tv/address.ts` et relue par `parseTvParams`, le code de l'écran lui-même ;
  `address.test.ts` vérifie que les deux s'accordent pour chaque combinaison, de sorte que ce que montre la page est ce que
  l'écran comprend.
- La page fonctionne sans script (un simple formulaire qui envoie ses choix dans l'adresse, avec un bouton « Composer
  l'adresse ») ; avec un script, chaque changement de choix envoie le formulaire aussitôt.
- Quand la liste des lieux ne répond pas, la page demande l'identifiant d'un lieu à la place d'une liste.
- La page n'a pas d'aperçu de l'écran : le site refuse d'être encadré (`frame-ancestors 'none'`), et l'adresse s'ouvre dans
  un nouvel onglet.

## Ce qu'il fait tout seul

- **Horloge** : l'heure et la date du lieu viennent du serveur, pas de la télévision, dont l'horloge propre est souvent
  fausse. Le fuseau horaire du lieu est celui du spot.
- **Les panneaux** défilent toutes les `d` secondes ; avec un seul panneau, ou quand le script ne tourne pas, le premier
  reste.
- **Jour et nuit** : les couleurs changent au lever et au coucher du soleil du lieu ; les deux thèmes ont au moins un
  contraste de 7:1 pour le texte (vérifié par `src/lib/tv/tv.test.ts`).
- **Relecture** : toutes les `r` secondes, la page redemande au site sa propre page et remplace l'écran. Quand le site ne
  répond pas, le dernier écran reste et une bande dit « hors ligne, dernière mise à jour hh:mm » ; elle redemande chaque
  minute.
- **Rechargement** : toute la page est rechargée toutes les `reload` heures, et tout de suite quand le site a une nouvelle
  version.
- **Rémanence** : l'écran se déplace de quelques pixels toutes les deux minutes.
- **Pluie de l'heure** : au milieu de l'en-tête, sur chaque preset et chaque panneau, une barre par pas de 15 minutes de
  l'heure suivante et un mot (aucune, faible, modérée, forte, avec le taux le plus fort en mm/h). C'est une prévision du
  modèle météo que l'API donne déjà avec le ciel, pas un radar, et la légende dit « prévision ». Les mots ne sont
  pas une échelle officielle ; ce sont ceux de tous les clients de Vigie : faible sous 2 mm/h, modérée sous 8, forte à partir de là. Une lecture de plus de 30
  minutes, ou aucune lecture de l'API, montre « non lue » plutôt qu'une pluie peut-être finie.
- **Température de l'eau** : dans la carte du ciel, « eau 17° », avec « valeur du modèle » dessous. C'est la température
  d'un modèle océanique (Météo-France, Copernicus Marine) pour une maille d'environ 8 km, arrondie au degré, **pas une mesure à
  la plage** : près d'une embouchure, dans une lagune ou dans les vagues, elle peut différer de plusieurs degrés, c'est
  pourquoi la carte dit ce que c'est. Quand l'API n'en donne aucune, la carte dit « eau » et « non disponible », sans chiffre. Le
  crédit de cette réponse rejoint ceux du pied de l'écran tant que la température est montrée. (Il faut une API Vigie qui
  donne `marine.sea_surface_temperature_c`.)
- **Les données anciennes**, de plus de 30 minutes, sont signalées sur l'écran (« données de hh:mm », ou « données anciennes » quand leur heure n'est pas connue).
- **Les crédits et l'avertissement** sont toujours au pied de l'écran : une télévision ne peut pas suivre un lien.
  L'avertissement reste ; les crédits, trop longs pour être lus de loin tous ensemble, passent à tour de rôle toutes les
  12 secondes, quelques-uns entiers à la fois, avec le nombre de pages (« Sources 2/8 »). Le code QR dans un coin ouvre
  sur un téléphone la page complète du lieu.

## Une page personnelle sur un écran

`/tv/p/<secret>` montre la page d'un compte (« Ma page », derrière une connexion) sur un écran qui n'a pas de clavier pour
se connecter : une télévision, une tablette au mur. Celui qui détient l'adresse voit cette page, et rien d'autre du compte.
Le secret est fabriqué quand la personne crée un lien, montré une fois, et seul son SHA-256 est gardé ; les règles du lien
(ce qu'il montre, le fait qu'il peut être révoqué, les en-têtes) sont écrites dans l'ADR 0020 de vigie-api (en anglais), et
`src/lib/server/pageLinks.ts` les garde.

C'est le même écran que ci-dessus (l'horloge, le jour et la nuit, les tours, les nouvelles lectures, la ligne « hors
ligne »), avec un panneau pour chaque bloc de la page, dans l'ordre que la personne a réglé, et au-dessus le lieu et la
carte :

| Carte      | Ce que montre le panneau                                                                                                                             |
| ---------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| `official` | Les vigilances officielles en vigueur pour le lieu (niveaux et titres de l'émetteur tels quels, ou le repli sur le pays quand il n'y a pas de zone). |
| `hazards`  | Les dangers enregistrés dans le rayon du lieu (catégorie, gravité, distance) et les feux actifs proches.                                             |
| `weather`  | Le ciel (température, ressenti, UV, le soleil du lieu), le vent du moment, la pluie de l'heure suivante.                                             |
| `surf`     | Les spots de surf près du lieu (hauteur des vagues, période, énergie, vent et note, avec le meilleur créneau des trois jours suivants).              |
| `sea`      | La houle (les vagues quand l'API ne donne pas de houle), la température de la mer (une valeur de modèle), le vent du moment.                         |
| `tide`     | La courbe de la marée sur 24 heures, les deux prochaines pleines et basses mers, le marnage, le coefficient là où il est français.                   |
| `sky`      | L'estimation d'aurore de cette nuit pour le lieu (`Kp`, probabilité, libellé de visibilité) avec le crédit de la source.                             |
| `air`      | L'indice européen tel que l'API le donne (aucun mot ne lui est ajouté) et les particules fines.                                                      |

- **Ce qu'il montre et ce qu'il omet.** Les huit cartes de « Ma page » sont dessinées (`TV_CARDS`). Seuls les lieux de type
  `'place'` sont gardés : la maison est écartée même si des blocs y pointent, et une page sans rien à montrer dit « Rien à
  afficher ici pour l'instant » au lieu d'une erreur. La taille d'un bloc ne veut rien dire sur une télévision. Un lien
  privé applique les unités (`°C`/`°F`, `kn`/`km/h`/`m/s`/`mph`, `m`/`ft`) et la langue de son compte ; les routes `/tv`
  publiques gardent `°C`, `kn` et `m`. Une page de plus de 12 blocs montre les 12 premiers (`MAX_PANELS`).
- **L'horloge.** C'est l'horloge du premier lieu dont la météo a répondu (l'API donne le décalage du fuseau horaire de
  chaque point). Sans lieu, l'horloge reste vide, les marées sont dites sans leur heure (« PM · BM ») et le meilleur moment d'un spot
  de surf est laissé de côté : l'écran n'écrit pas l'heure
  d'un autre fuseau. Le jour et la nuit suivent le soleil de ce premier lieu, calculé par `src/lib/tv/sun.ts` (l'équation du
  lever du soleil, à moins de deux minutes du soleil que l'API donne pour un spot, vérifié sur une réponse enregistrée).
- **L'adresse.** `d`, `theme`, `r` et `reload` veulent dire la même chose que plus haut. La langue est celle du compte, pas
  celle du navigateur.
- **Les réponses.** 200 avec l'écran ; 200 avec un message pour une page sans rien à dessiner ; 404, avec les mots de toute
  autre 404, pour un lien inconnu, révoqué ou mal formé (on ne peut pas distinguer l'un de l'autre) ; 503 quand la base ne
  répond pas, et alors un écran qui montrait quelque chose garde sa dernière valeur et dit qu'il est hors ligne. Un écran
  dont le lien est révoqué lit la 404 à sa lecture suivante et se recharge, donc il montre la 404 aussi, environ 5 minutes
  au plus après la révocation (le site garde une lecture une minute).
- **Le secret reste dans l'adresse.** Il n'est pas dans le titre de la page (toujours `Vigie · TV`), dans un attribut,
  dans un journal, dans une erreur. Les en-têtes de l'adresse (`Referrer-Policy: no-referrer`,
  `Cache-Control: private, no-store`, `X-Robots-Tag: noindex, nofollow`) sont ceux du site (`securityHeaders.ts`), pas ceux
  de la route. La page n'a aucun lien, et ne charge rien d'un autre site. Une chose a demandé un correctif à elle : les
  feuilles de style du site sont intégrées dans la page, et Chromium envoyait alors l'adresse de la page comme `Referer`
  pour chaque fichier de police (le même site, mais un journal d'accès le garde) quoi que dise l'en-tête. La page précharge
  donc ses cinq fichiers de police avec `referrerpolicy="no-referrer"`, et la feuille de style les réutilise ;
  `e2e/tv-private.spec.ts` échoue si une requête de la page porte un `Referer`. Un navigateur plus ancien que Chromium 56
  ne connaît pas l'en-tête : ses requêtes portent l'adresse, vers ce site seulement, donc le journal d'accès du Deck ne
  devrait pas garder `Referer` (l'exemple saute l'adresse elle-même).
- **Où les liens sont faits et appariés.** Dans « Ma page » (`/me`), la section « Écrans (télévision, tablette) »
  (`MyLinks.svelte`) : soit créer un lien directement (montré une fois dans la réponse du formulaire), soit apparier une
  télévision sans clavier par `/tv/pair`. `/tv/pair` affiche un code de 8 caractères en base32 Crockford valable 15
  minutes (`tv_pairing` ne contient que des SHA-256 et, une fois réclamé, le jeton privé chiffré avec le code par
  AES-256-GCM) et interroge `/tv/pair/poll` par XHR en ES5 jusqu'à ce que `/me` le réclame, ouvrant `/tv/p/<secret>`
  automatiquement et supprimant la ligne d'appariement à la récupération. La liste montre pour chaque lien son nom, son
  jour de création et l'heure de sa dernière ouverture (une fois par heure au plus), avec « Révoquer » après confirmation.
  Au plus 10 liens actifs par compte (`MAX_LINKS`) ; un lien révoqué quitte la liste.
- **Ce qu'il demande à l'API.** Chaque lieu d'un bloc dessiné coûte une lecture de la météo (15 minutes, sur la même part
  que les écrans TV des spots, `VIGIE_TV_POINT_LOOKUPS_PER_DAY`) et, pour `tide` ou `sky`, une lecture de la marée ou de
  l'estimation d'aurore (l'estimation d'aurore de `sky` partage `VIGIE_TV_POINT_LOOKUPS_PER_DAY` et est gardée 1 heure par
  maille de 0,05°). Plusieurs blocs d'un même lieu partagent leurs lectures, et les caches marin et d'aurore frais sont
  réutilisés entre `/tv` et le site. Au-delà de la part, les panneaux disent « pas de donnée ».

## Ce qu'il lui faut

Un navigateur de 2018 ou plus récent (Chromium 53 et plus : les navigateurs de la plupart des télévisions connectées de 2018
à 2021). La page n'envoie aucun script du framework : l'écran est dessiné par le serveur, et un script d'environ 300 lignes
en ES5 simple (`src/lib/tv/screen.es5.js`) fait l'horloge, les tours et les lectures. Rien n'est chargé depuis un autre
site : ni police, ni script, ni traqueur. `src/lib/tv/tv.test.ts` et `screen.test.ts` échouent sur tout CSS ou JavaScript
que ces navigateurs ne connaissent pas.

## Ce qu'il demande à l'API

Un écran ou cent coûtent la même chose à l'API : le site garde ce qu'il lit (les verdicts, la prévision et la marée d'un
spot 10 minutes, la météo du ciel et la pluie de l'heure 15 minutes) et chaque écran lit le site. Un spot coûte au plus 96
requêtes par jour à l'API, quel que soit le nombre d'écrans. La météo par lieu a sa propre part,
`VIGIE_TV_POINT_LOOKUPS_PER_DAY` (5 000 par défaut, 96 par jour pour chacun des 51 spots) : au-delà, la carte du ciel dit
« pas de donnée », la pluie dit « non lue » et le reste de l'écran n'est pas affecté.

Des lieux voisins partagent une maille de la grille de l'API (0,05°, environ 5 km) : les plages des Landes et de la côte
basque de la liste (20 sur 51) tombent dans 14 mailles. L'API rafraîchit les conditions actuelles et la pluie d'une maille
toutes les 15 minutes et la prévision journalière toutes les heures, ce qui pèse environ 130 appels par jour du quota
gratuit de la source par maille tenue à jour (selon les poids que compte `vigie-api`, `app/collectors/weights.py`) : 14
mailles font environ 1 800 par jour sur les 9 000 que l'API laisse passer, quel que soit le nombre d'écrans qui les
montrent. La météo est demandée avec la mer (pour la température de l'eau) : l'API garde la mer d'une maille une heure et
la lit dans la même requête que les vagues, donc cela coûte au plus 24 appels de plus par jour et par maille, environ 340
pour les 14 mailles (poids 1,0 chacun), et rien quand l'API ne donne pas la température.

## Ce qui n'est pas encore là

- La température de l'eau de la plage elle-même : la carte donne une valeur de modèle, pas une mesure ; une source plus
  proche n'est pas choisie.
- Il a été regardé dans un navigateur de bureau à 1280 × 720, 1920 × 1080 et 3840 × 2160 ; pas encore sur une télévision.
- Les tailles de bloc (`s`, `m`, `l`) restent un choix de mise en page de bureau de `/me` ; chaque panneau de télévision
  remplit l'écran.
- L'écran privé et l'écran d'appariement ont été vérifiés dans des navigateurs de bureau et par des tests de bout en bout ;
  pas encore sur une télévision physique.
