# Configuration

_[Read this page in English](configuration.md)_

Vigie Web lit ses réglages dans des variables d'environnement. Trois contiennent des secrets, `DATABASE_URL` (le mot de
passe de la base), `VIGIE_VAPID_PRIVATE_KEY` et le fichier que nomme `VIGIE_FCM_SERVICE_ACCOUNT` : ils vivent sur le
serveur (secrets Podman), jamais dans le dépôt.

| Variable                         | Par défaut                         | Sens                                                                                                                                                                                                                                                                                                                                                                                                                               |
| -------------------------------- | ---------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `VIGIE_API_URL`                  | `http://127.0.0.1:8080`            | URL de base de l'instance de l'API Vigie que le site lit (depuis son serveur seulement).                                                                                                                                                                                                                                                                                                                                           |
| `VIGIE_RATE_LIMIT_PER_MINUTE`    | `240`                              | Requêtes qu'une même adresse peut faire par minute (pages, `/data/*`, adresses qui ne mènent nulle part). Les images de la carte (`/data/….png` : radar, pluie, nuages, vent) sont comptées à part, avec 25 fois ce nombre ; les fichiers propres au site ne sont pas comptés.                                                                                                                                                     |
| `PORT`, `HOST`                   | `3000`, `0.0.0.0`                  | Où le serveur Node écoute (adapter-node).                                                                                                                                                                                                                                                                                                                                                                                          |
| `ORIGIN`                         | –                                  | L'adresse publique du site, par exemple `https://example.org` : les liens d'invitation (`scripts/invite.mjs`) et le contact des notifications. Le serveur la prend pour sa propre adresse : les formulaires et les passkeys sont refusés depuis une autre, et le serveur ne démarre pas si elle est vide ou sans `https://`. Sans elle, l'adresse vient de la requête.                                                             |
| `PROTOCOL_HEADER`                | –                                  | Derrière un reverse proxy, quand `ORIGIN` n'est pas posée (ignorée sinon) : `PROTOCOL_HEADER=X-Forwarded-Proto`, le schéma qu'utilisent les visiteurs. Sans lui, SvelteKit suppose https ; les formulaires et les passkeys le comparent à celui du navigateur.                                                                                                                                                                     |
| `ADDRESS_HEADER`, `XFF_DEPTH`    | –                                  | Derrière un reverse proxy : `ADDRESS_HEADER=X-Forwarded-For` et `XFF_DEPTH=1`, pour que la limite de débit voie l'adresse du visiteur et non celle du proxy.                                                                                                                                                                                                                                                                       |
| `VIGIE_PLACES_FILE`              | `data/places.tsv.gz`               | Les lieux de la recherche par nom (`scripts/build-places.mjs`). Quand il ne peut pas être lu, la recherche répond 503 et le reste fonctionne.                                                                                                                                                                                                                                                                                      |
| `VIGIE_IGN_COMPLETION`           | le service de l'IGN                | Le service de complétion de la Géoplateforme (`https://data.geopf.fr/geocodage/completion`) qui ajoute à la recherche par nom les localités et les stations de France ; `off` ne l'interroge jamais (GeoNames seul).                                                                                                                                                                                                               |
| `DATABASE_URL`                   | –                                  | Le PostgreSQL des comptes, par exemple `postgres://vigie:<password>@vigie-db:5432/vigie`. Non posée : le site tourne sans comptes (pas de lien « Compte », `/account` répond 404).                                                                                                                                                                                                                                                 |
| `DATABASE_POOL_MAX`              | `5`                                | Connexions que le site garde ouvertes vers la base.                                                                                                                                                                                                                                                                                                                                                                                |
| `VIGIE_POINT_LOOKUPS_PER_DAY`    | `200`                              | Requêtes météo de la page « Autour de moi » et requêtes de point anonymes qui peuvent atteindre l'API en 24 heures (défauts de cache) ; `0` les coupe. Voir plus bas.                                                                                                                                                                                                                                                              |
| `VIGIE_ME_POINT_LOOKUPS_PER_DAY` | `1000`                             | Réserve quotidienne de requêtes `/data/point.json` réservée aux comptes connectés sur « Ma page » (`/me`), plafonnée à 500 par compte et par jour ; `0` les coupe.                                                                                                                                                                                                                                                                 |
| `VIGIE_POINT_FINE_FORECAST`      | non réglé                          | `1` : un lieu gardé en France métropolitaine ou en Corse (frontières du site) demande aussi à l'API sa prévision à son nœud de 0,01° (`forecast_grid=0.01`, ADR 0098 de vigie-api), pas seulement sa pluie ; demandé comme avant sur un 422 ou un échec (ce nœud plus pendant 6 h). La fiche ne dit la prévision du point que si la réponse de l'API dit `forecast_grid_deg: 0.01`. À régler seulement quand l'API en service l'a. |
| `VIGIE_EXTRA_LANGS`              | vide                               | Langues proposées en plus du français et de l'anglais, par leurs codes (`de,es,it,nl` ; voir `translations.md`). Sans elle, elles restent cachées.                                                                                                                                                                                                                                                                                 |
| `VIGIE_HIKING`                   | non réglé                          | `1` : un trajet à pied montre le mode randonnée (profil, départ sur la journée entière, pauses, pentes et refuges de l'IGN, relief à 10 m), et les heures des mailles portent les trois valeurs qu'il lit. Non réglé : un trajet à pied garde ses trois allures et la fenêtre de ±30 min, et `/data/hiking/shelters.json` répond 404.                                                                                              |
| `VIGIE_LIGHTNING`                | non réglé                          | `1` : la carte a un calque « Éclairs » (ceux de la dernière heure, vus par satellite), éteint tant que le lecteur ne le coche pas. À régler seulement quand l'API en service répond à `/v1/lightning/recent` (son propre `VIGIE_LIGHTNING=1`, ADR 0137 de vigie-api). Non réglé : le calque n'est pas dans la liste, rien n'est demandé, et `/data/lightning.json` répond 404.                                                     |
| `VIGIE_DEV_PAGES`                | non réglé                          | `1` : les pages d'essai sous `/dev` répondent. Non réglé : 404, comme sur un site public ; `npm run dev` les montre toujours.                                                                                                                                                                                                                                                                                                      |
| `VIGIE_AURORA_LOOKUPS_PER_DAY`   | `2000`                             | Part quotidienne des estimations d'aurores lues pour les alertes des aurores, à part de la météo des visiteurs ; `0` met ces alertes en pause.                                                                                                                                                                                                                                                                                     |
| `VIGIE_TOWN_LOOKUPS_PER_DAY`     | `4000`                             | Mailles de la grille météo que les villes de la carte d'accueil (sa couche « Météo », `/data/towns.json`) peuvent demander à l'API en 24 heures (défauts de cache), à part la part des lieux ; `0` coupe les pastilles. Voir plus bas.                                                                                                                                                                                             |
| `VIGIE_WARM_PLACES`              | –                                  | `1` garde au chaud la météo des lieux que le serveur connaît (voir « Réchauffer les lieux connus » plus bas). Éteint tant qu'il n'est pas posé.                                                                                                                                                                                                                                                                                    |
| `VIGIE_WARM_MAX_CELLS`           | `20`                               | Réchauffement : le plus grand nombre de mailles de grille (0,05°) gardées au chaud, les plus suivies d'abord ; `0` le coupe.                                                                                                                                                                                                                                                                                                       |
| `VIGIE_WARM_LOOKUPS_PER_DAY`     | `2200`                             | Réchauffement : les requêtes météo qu'il peut faire en 24 heures, un budget à lui, à part des trois ci-dessus ; `0` le coupe.                                                                                                                                                                                                                                                                                                      |
| `VIGIE_BASEMAP`                  | –                                  | Le dossier du fond de carte propre à Vigie que les cartes lisent, `/data/basemap/<date>` (`docs/basemap.fr.md` ; `deploy.sh basemap` le pose). Non posé : les tuiles d'OpenFreeMap seulement.                                                                                                                                                                                                                                      |
| `VIGIE_PUBLIC_ORIGIN`            | `https://vigie.auxfilsdesidees.fr` | L'adresse publique utilisée dans les liens canoniques, les aperçus pour les réseaux sociaux et `/sitemap.xml` (une autre adresse pour une copie du site).                                                                                                                                                                                                                                                                          |
| `VIGIE_VAPID_PUBLIC_KEY`         | –                                  | Notifications : la clé publique avec laquelle les navigateurs s'abonnent (web-push, base64url). Non posée, avec la clé privée : pas de notification.                                                                                                                                                                                                                                                                               |
| `VIGIE_VAPID_PRIVATE_KEY`        | –                                  | Notifications : la clé privée qui les signe. Secret. Changer la paire oblige chaque appareil à réactiver les notifications.                                                                                                                                                                                                                                                                                                        |
| `VIGIE_VAPID_SUBJECT`            | `ORIGIN` si https                  | Notifications : comment un service push peut joindre l'expéditeur (`mailto:` ou `https:`) ; sinon la page du projet.                                                                                                                                                                                                                                                                                                               |
| `VIGIE_FCM_SERVICE_ACCOUNT`      | –                                  | Notifications de l'appli Android : le chemin de la clé JSON d'un compte de service Firebase (Firebase Cloud Messaging). Secret. Non posée : rien n'est envoyé à l'appli.                                                                                                                                                                                                                                                           |
| `VIGIE_MAX_APP_DEVICES`          | `5000`                             | Les téléphones de l'appli Android qui peuvent suivre des lieux sans compte (les cloches, voir plus bas) ; au plafond, un nouveau est refusé (503).                                                                                                                                                                                                                                                                                 |
| `VIGIE_MATCH_INTERVAL_S`         | `120`                              | Secondes entre deux comparaisons des zones avec les alertes en vigueur (5 au minimum).                                                                                                                                                                                                                                                                                                                                             |
| `VIGIE_RAIN_INTERVAL_S`          | `300`                              | Secondes entre deux lectures de la pluie imminente pour les lieux qui l'ont (5 au minimum ; `0` l'arrête). Voir « Pluie imminente » plus bas.                                                                                                                                                                                                                                                                                      |
| `VIGIE_SPOT_ALERTS_INTERVAL_S`   | `300`                              | Secondes entre deux passages des alertes sur les spots et les domaines skiables (5 au minimum ; `0` les arrête). Voir « Créneaux et neige fraîche » plus bas.                                                                                                                                                                                                                                                                      |
| `VIGIE_GUST_ALERTS_INTERVAL_S`   | `300`                              | Secondes entre deux lectures des rafales et de la grêle à venir pour les lieux qui les ont (5 au minimum ; `0` les arrête). Voir « Rafales et grêle à venir » plus bas.                                                                                                                                                                                                                                                            |
| `VIGIE_AURORA_ALERTS_INTERVAL_S` | `900`                              | Secondes entre deux lectures de l'estimation des aurores pour les lieux qui ont l'alerte (5 au minimum ; `0` l'arrête). Voir « Aurores visibles » plus bas.                                                                                                                                                                                                                                                                        |
| `VIGIE_PUSH_EXTRA_HOSTS`         | –                                  | Tests seulement : hôtes (`host:port`, séparés par des virgules) acceptés comme services push en plus de ceux des navigateurs (la maquette des tests de bout en bout).                                                                                                                                                                                                                                                              |
| `VIGIE_FCM_BASE_URL`             | `https://fcm.googleapis.com`       | Tests seulement : où les messages vers l'appli sont postés (la maquette des tests de bout en bout).                                                                                                                                                                                                                                                                                                                                |

En développement, `npm run dev` les lit dans un fichier `.env` (voir `.env.example`).

## Durées de cache

Le site garde en mémoire les réponses de l'API (`src/lib/server/vigie.ts`, `TTL_S`) : les dangers 60 s, les vigilances
d'un pays 120 s, l'état des sources 60 s, une tuile de feux actifs 600 s. Un rafraîchissement raté continue de servir la
dernière bonne réponse, marquée périmée ; un échec sans rien sur quoi se rabattre est retenu 15 s, pour qu'une API en panne
ne soit pas interrogée une fois par visiteur. Les pages et les réponses `/data/*` portent un en-tête `Cache-Control`
pour qu'un proxy placé devant le site puisse les servir aussi.

## Météo par lieu

La météo d'un lieu (`/data/point.json`) est la seule chose qui coûte quelque chose aux sources de l'API par lieu : un
nouveau point de grille demandé à l'API a coûté 7,5 appels Open-Meteo pondérés (prévision 5,5, débit des rivières 1, air
1), mesuré le 20 octobre 2026. Le quota gratuit d'Open-Meteo (10 000 appels par jour) est par adresse IP, donc il est
partagé avec tous les autres clients de la même instance de l'API et avec tous les programmes de la même adresse, et
l'API n'en réserve aucune part pour eux. Le site borne donc sa propre part : chaque réponse est gardée 15 minutes par point
de grille (0,05°, la grille de prévision de l'API). Les requêtes anonymes de `/near` se partagent
`VIGIE_POINT_LOOKUPS_PER_DAY` (200 par défaut, au plus 1 500 appels pondérés, environ 17 % du quota), tandis que les
requêtes `/me` des comptes connectés utilisent une réserve distincte, `VIGIE_ME_POINT_LOOKUPS_PER_DAY` (1 000 par défaut,
plafonnées à 500 par compte et par jour). Les entrées fraîches du cache marin et du cache TV sont réutilisées d'une
réserve à l'autre sans dépenser une autre requête. Les dessins des sites de baignade ont leur propre part, quel
que soit le demandeur, cinq fois celle des lieux (1 000 requêtes par défaut, au plus 7 500 appels pondérés ; `0` coupe les deux), pour que des pages de plage ouvertes l'une après l'autre n'arrêtent jamais la météo des lieux ;
au-delà, seul le dessin reste sans son ciel. Au-delà de sa part, la page dit que la météo par lieu est en pause ;
les vigilances et les dangers n'en sont pas affectés. Le compte est en mémoire : un redémarrage le remet à zéro.

Chaque part des visiteurs sans compte (les lieux, les lieux gardés, les dessins des plages, les villes de la carte, la météo des trajets et les plages
de vent du kite) garde son dernier quart pour les adresses réseau qui y ont peu pris : un vingtième de la part au plus, ou 10
requêtes quand c'est davantage (une adresse IPv6 compte par son /56, et un /48 entier comme trois). Seul ce quart est réparti
par adresse, pour qu'une page laissée ouverte toute la journée sur un lieu continue d'être lue. Dans ce quart, une adresse qui a
pris plus garde la dernière copie que le site a de ce qu'elle demande, pendant 3 heures au plus, et lit sinon les mêmes mots que
quand la part est épuisée.

Un lieu que le visiteur garde (suivi, ou lieu ou domicile d'un compte) est lu au nœud de la grille de la pluie de l'heure de
l'API (0,01°, environ 1 km, `fine=1`), gardé 4 minutes, et relu toutes les 5 minutes tant que sa page est ouverte et vue : un
onglet le demande au plus 12 fois par heure, et un nœud atteint l'API au plus 15 fois par heure quel que soit le nombre de
visiteurs. Sans `VIGIE_POINT_FINE_FORECAST`, sa prévision reste celle de la maille de 0,05° : une telle lecture coûte donc
moins qu'une nouvelle maille aux sources de l'API (non mesuré). Avec ce réglage, un lieu gardé en France métropolitaine ou en
Corse a aussi sa prévision lue au même nœud : heure par heure la pluie, la température, le vent et les rafales (finesse
d'environ 1,5 km sur 2 jours, plus large ensuite) ; seuls la probabilité de pluie, l'UV et les jours après le quatrième restent
sur une maille d'environ 5 km. Les lectures d'un compte comptent dans sa part ci-dessus ; celles d'un visiteur dans une part à
elles, aussi grande que `VIGIE_POINT_LOOKUPS_PER_DAY` et distincte, pour ne jamais arrêter la météo des autres lieux. Au-delà,
un lieu gardé est lu à sa maille de 5 km.

Les villes de la carte d'accueil (sa couche « Météo », une pastille par ville que nomme le fond de carte) sont lues par
le `/v1/points` de l'API, jusqu'à 40 mailles en une seule requête, chaque maille gardée aussi longtemps qu'un point. Elles
ont leur propre part, `VIGIE_TOWN_LOOKUPS_PER_DAY` (4 000 mailles par défaut) : un visiteur qui déplace la carte demande
beaucoup de villes, et la météo d'« Autour de moi » ne doit pas s'arrêter pour cela. Au-delà, les villes déjà lues gardent
leur dernière météo et les autres n'en montrent aucune ; la couche le dit.
À « Maintenant », la plupart des pastilles viennent plutôt de `/data/towns-now.json` (la liste fixe de villes de l'API, 3 832
le 19/12/2026, lue par l'API deux fois par heure, à 7 et 47 minutes, ADR 0089 de vigie-api, et demandée à l'API au plus une
fois par minute quel que soit le nombre de visiteurs) : elle ne dépense rien de cette part.

Le dessin d'une vraie montagne, sur la page de son domaine skiable, lit la météo en haut et au pied du domaine en une requête de
plus à `/v1/points` (`/data/mountain-ends.json`), hors de toute part et sans réglage : vingt-trois domaines, chacun gardé 20 minutes pour
tous les visiteurs, un échec aussi longtemps, donc 69 requêtes par heure au plus pour tout le site.

« J'y vais ou pas ? » lit la même chose du domaine skiable pour lequel il répond (`/data/go-mountain.json`), de décembre à avril : une
montagne dessinée par cette même lecture, une autre sur une part du jour à elle, cinq fois `VIGIE_POINT_LOOKUPS_PER_DAY`, chaque domaine
gardé 20 minutes pour tous les visiteurs. Épuisée, la réponse est que la météo n'a pas été lue.

## Réchauffer les lieux connus

Avec `VIGIE_WARM_PLACES=1`, le serveur demande d'avance à l'API la météo des lieux qu'il connaît, pour que la première
ouverture de l'un d'eux soit rapide, sur le site et dans l'appli Android (qui lit le cache propre de l'API pour la même
maille) : les zones en cercle que suivent les comptes et les appareils de l'appli (les cloches, l'appli liée) et les lieux
que garde un compte. Les lieux d'une même maille de la grille météo (0,05°) ne font qu'une maille ; au plus
`VIGIE_WARM_MAX_CELLS` mailles sont gardées, les plus suivies d'abord. Une maille est redemandée dès que la réponse du site
a expiré (elle est gardée 15 minutes, aussi longtemps que l'API garde la sienne, donc la requête renouvelle les deux), une
maille à la fois, dans la même entrée de cache que la requête d'un visiteur (de sorte qu'un visiteur qui demande le premier
la rend fraîche et qu'aucune requête n'est faite). Le coût est d'au plus 96 requêtes à l'API par jour pour chaque maille,
1 920 pour les 20 mailles par défaut ; `VIGIE_WARM_LOOKUPS_PER_DAY` (2 200) les plafonne dans un budget à part, de sorte
que le réchauffement n'utilise jamais les requêtes de `/near` ou de `/me`, et qu'elles n'utilisent jamais les siennes. Le
compte est en mémoire : un redémarrage le remet à zéro. Aucune position n'est écrite dans un journal.

## Écrans de télévision

Les écrans pour télévisions (`/tv`, voir [`tv.fr.md`](tv.fr.md)) demandent à l'API les mêmes choses que les pages de surf,
que le site garde, ainsi que la météo du ciel, la pluie de l'heure (gardée 15 minutes) et les estimations d'aurore des
pages personnelles (gardées 1 heure). Cette météo et ces aurores se partagent un budget à elles,
`VIGIE_TV_POINT_LOOKUPS_PER_DAY` (5 000 par défaut, 96 par jour pour chacun des 51 spots ; `0` laisse la carte du ciel vide
et la pluie « non lue »), à part de `VIGIE_POINT_LOOKUPS_PER_DAY` et de `VIGIE_ME_POINT_LOOKUPS_PER_DAY` : un écran laissé
allumé pendant des semaines ne peut pas épuiser la météo des vues « Autour de moi » ou « Ma page ». Un spot coûte au plus
96 requêtes par jour, quel que soit le nombre d'écrans qui le montrent.

## Comptes

Les comptes se connectent sans mot de passe : une passkey et, si le serveur les règle, un code par e-mail ou Google. Ils sont créés sur invitation, ou par n'importe qui
quand le site est ouvert (voir plus bas). Ils ont besoin de `DATABASE_URL` et d'une adresse HTTPS (une passkey appartient
à un nom d'hôte ; les navigateurs les refusent en HTTP simple et sur des adresses IP). Le site crée ses tables au
démarrage (`src/lib/server/migrations/`, vers l'avant seulement : une migration ne fait qu'ajouter) et supprime ce qui a
expiré toutes les 6 heures. Avant qu'une migration n'atteigne l'instance publique, faites un export de la base
(`deploy/vps/backup.sh`) et gardez-le ; le retour en arrière de la dernière est un script hors du chargeur
(`src/lib/server/migrations/down/`), lancé à la main, parce qu'il supprime ce que les gens ont gardé dans les tables qu'il
retire. Les invitations sont faites par la personne qui fait tourner le site, dans le conteneur du site :

```
podman exec vigie-web node scripts/invite.mjs "for Camille"            # un nouveau compte
podman exec vigie-web node scripts/invite.mjs --list                   # les comptes et leurs identifiants
podman exec vigie-web node scripts/invite.mjs --recover <id> "new phone"  # une passkey de plus pour un compte
```

Chacune affiche un lien, valable 7 jours et une seule fois. Ce que garde la base, et pour combien de temps, est dans
[`records-of-processing.fr.md`](records-of-processing.fr.md) et sur la page `/privacy`.

### Inscription ouverte

Par défaut, seule une invitation ouvre un compte. `VIGIE_SIGNUP=open` laisse n'importe qui en créer un en se connectant
une première fois avec un code par e-mail ou avec Google (plus bas) : l'adresse d'abord, une passkey ensuite si l'on
veut (`/join`, l'ancienne voie d'un nom et d'une passkey seuls, mène à la page de connexion). Dans trois limites qui ne
demandent rien au visiteur (pas de casse-tête, pas de script tiers) :

| Variable                | Par défaut | Sens                                                                                                                                                      |
| ----------------------- | ---------- | --------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `VIGIE_SIGNUP`          | –          | `open` laisse n'importe qui faire un compte ; toute autre valeur (ou rien) garde les invitations.                                                         |
| `VIGIE_MAX_ACCOUNTS`    | `1000`     | Le plus grand nombre de comptes que le site contient, toutes les façons de les faire comptées ; au plafond, l'inscription ouverte dit qu'elle est pleine. |
| `VIGIE_SIGNUPS_PER_DAY` | `50`       | Le plus grand nombre de comptes faits dans les dernières 24 heures, toutes les façons comptées ; la même réponse quand il est atteint.                    |

En outre, une adresse peut demander 10 inscriptions par heure et faire 3 comptes par jour, et essayer 10 codes de secours
par heure (gardé en mémoire, oublié avec la fenêtre ; derrière le proxy, l'adresse est celle que donne le proxy, voir
`ADDRESS_HEADER` d'adapter-node). Une invitation est un acte du propriétaire : elle n'est jamais retenue par tout cela,
seulement comptée. Le site n'est pas fait pour contenir plus de comptes que le plafond : les zones de tous les comptes
sont comparées aux alertes en vigueur toutes les `VIGIE_MATCH_INTERVAL_S` secondes, donc ne le relevez qu'après avoir
mesuré le coût.

Une personne qui perd toutes ses passkeys n'a pas d'e-mail sur lequel se rabattre : la page du compte propose un jeu de 8
codes de secours, montré une fois, gardé sous forme d'empreinte, chacun ne servant qu'une fois (`/recover` en transforme
un en une invitation de 30 minutes qui ajoute une passkey à son compte). Avant d'ouvrir l'inscription au public, relisez
les mentions légales de `/about` (éditeur, contact, hébergeur).

### Connexion par e-mail et avec Google

Deux façons de plus de se connecter, chacune coupée tant qu'elle n'est pas réglée (la page de connexion ne la propose
alors pas). Les deux aboutissent au compte d'une adresse : retrouvé s'il existe, ouvert la première fois dans les limites
de l'inscription ouverte ci-dessus. L'adresse devient celle du compte, prouvée (un code reçu, ou Google qui dit l'avoir
vérifiée), un compte par adresse (migration `016_email_sign_in`).

- **Un code par e-mail** (`src/lib/server/emailCodes.ts`) : 6 chiffres, valable 10 minutes, 5 essais, une fois, sur la
  page qui l'a demandé (un autre code demandé pour la même adresse n'y change rien) ; seule une empreinte est gardée, un
  jour. La page répond « un code a été envoyé », que l'adresse ait un compte ou non. Limites :
  - pour une adresse réseau : 30 codes tapés par heure ; et, une adresse IPv6 comptée par son /56, 10 demandes par heure et
    40 codes par jour, 5 quand la moitié de la journée du site est utilisée ; pour une même adresse e-mail, 5 codes par
    heure et 8 par jour, comptés à nouveau dès qu'un code est tapé juste ;
  - pour une adresse e-mail, qui que ce soit qui demande : 20 codes par jour restés sans usage, et un seul essai par code,
    au lieu de 5, quand ces codes ont eu 10 essais faux en 24 heures ;
  - pour tout le site : `VIGIE_MAILS_PER_DAY`.
- **Continuer avec Google** (`src/lib/server/google.ts`) : un lien vers la page de Google et retour (flux OAuth par code
  avec PKCE), aucun script de Google sur les pages du site. Seul `openid email` est demandé. Le jeton d'identité est
  vérifié par le serveur : signature de Google, émetteur, identifiant client du site comme audience, nonce de la
  connexion, et `email_verified`.

| Variable                     | Défaut                     | Rôle                                                                                                                                                                                                                 |
| ---------------------------- | -------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `VIGIE_SMTP_URL`             | –                          | Le relais qui envoie les codes, avec son compte : `smtps://utilisateur:mot-de-passe@hôte:465`, ou `smtp://utilisateur:mot-de-passe@hôte:587` (STARTTLS exigé). Dans le fichier d'environnement du serveur seulement. |
| `VIGIE_MAIL_FROM`            | –                          | L'expéditeur, par exemple `Vigie <vigie@example.org>` ; son domaine doit autoriser le relais (SPF, DKIM). Sans lui, aucun code n'est envoyé.                                                                         |
| `VIGIE_MAILS_PER_DAY`        | `250`                      | Les codes envoyés par le site en 24 heures au plus, toutes adresses confondues ; au-delà, la page demande de réessayer plus tard.                                                                                    |
| `VIGIE_MAIL_OUTBOX`          | –                          | Pour les tests : un dossier où chaque message est écrit en fichier JSON au lieu d'être envoyé.                                                                                                                       |
| `VIGIE_GOOGLE_CLIENT_ID`     | –                          | Le client OAuth de type « Application Web » d'un projet Google Cloud.                                                                                                                                                |
| `VIGIE_GOOGLE_CLIENT_SECRET` | –                          | Son secret. Google n'est proposé qu'avec les deux.                                                                                                                                                                   |
| `VIGIE_GOOGLE_BASE_URL`      | –                          | Pour les tests : remplace les adresses de Google.                                                                                                                                                                    |
| `VIGIE_ANDROID_APK_SHA256`   | –                          | Empreintes SHA-256 des certificats de signature de l'appli Android (envoi, Play App Signing, débogage), séparées par des virgules. Publie `/.well-known/assetlinks.json` et autorise les passkeys depuis l'appli.    |
| `VIGIE_ANDROID_PACKAGE`      | `fr.auxfilsdesidees.vigie` | Identifiant d'application Android écrit dans `/.well-known/assetlinks.json`.                                                                                                                                         |

Dans la console Google Cloud, l'URI de redirection du client est `https://<le site>/login/google/callback`. Tant que
l'écran de consentement n'est pas publié et sa marque vérifiée, Google laisse se connecter 100 personnes au plus, avec
un avertissement.

### Abonnements

Les comptes portent un modèle d'abonnement, prêt avant tout paiement (`src/lib/server/subscriptions.ts`, migration
`015_subscriptions`). Un compte sans abonnement en cours est sur l'offre `free` ; un abonnement donne une offre jusqu'à
son échéance. Les offres et leurs limites (`places`, `beaches`, `ski_areas`, et les modules qu'une offre ouvre) sont des
lignes de la base, changées avec le script ci-dessous, pas dans le code. Aucun prestataire de paiement n'est branché :
les prix sont vides, et `src/lib/server/billing.ts` contient les règles que suivra le webhook d'un prestataire (testées
avec un faux prestataire).

| Variable            | Par défaut | Sens                                                                                                                        |
| ------------------- | ---------- | --------------------------------------------------------------------------------------------------------------------------- |
| `VIGIE_PLAN_LIMITS` | –          | `on` applique les limites des offres ; toute autre valeur (ou rien) les montre seulement, et chaque compte peut tout faire. |

La personne qui tient le site donne des jours ou des mois d'une offre, retire des jours, met fin à ce qui a été donné, et
fait des codes qu'une personne utilise, dans le conteneur du site :

```
podman exec vigie-web node scripts/subscription.mjs --plans                       # offres et limites
podman exec vigie-web node scripts/subscription.mjs --set-plan free places=1 beaches=2 ski_areas=2
podman exec vigie-web node scripts/subscription.mjs --list                        # comptes et leur offre
podman exec vigie-web node scripts/subscription.mjs --give <id> 3m "un cadeau"    # 15d, 3m ou 1y
podman exec vigie-web node scripts/subscription.mjs --shorten <id> 10d
podman exec vigie-web node scripts/subscription.mjs --end <id>
podman exec vigie-web node scripts/subscription.mjs --show <id>                   # l'historique
podman exec vigie-web node scripts/subscription.mjs --code 30d --uses 10 "testeurs" # montré une fois
podman exec vigie-web node scripts/subscription.mjs --codes
podman exec vigie-web node scripts/subscription.mjs --revoke-code <id du code>
```

Les jours donnés s'ajoutent à partir de l'échéance (à partir de maintenant quand elle est passée). Toutes les 6 heures,
avec le ménage, un abonnement dont l'échéance est passée sans renouvellement expire ; un abonnement qui devait se
renouveler et dont le prestataire n'a rien dit un jour après l'échéance attend 7 jours en retard de paiement, puis
expire. Un abonnement payé chez un prestataire appartient au prestataire : le script le lit et ne le change jamais.

## Notifications

Avec les comptes, le site compare les zones des comptes avec les alertes en vigueur toutes les `VIGIE_MATCH_INTERVAL_S`
secondes, à partir des données qu'il garde déjà en cache (les requêtes à l'API dépendent des pays des zones, pas du nombre
de comptes). Chaque comparaison relit auprès de l'API les vigilances d'un pays et les dangers quand la copie du site a plus
de la moitié de cet intervalle, si bien qu'une alerte connue de l'API est vue en un intervalle au plus (une copie est
gardée 120 s à compter de la fin de sa lecture : avec l'intervalle par défaut, la copie d'une comparaison servait encore à
la suivante, et l'API n'était relue qu'une comparaison sur deux). Ce qui correspond est gardé 30 jours, ou aussi longtemps
que l'alerte est en vigueur (l'historique du compte,
et ce que les zones ont déjà reçu comme information). Avec les deux clés VAPID, c'est aussi envoyé comme notification Web
Push aux navigateurs du compte, et avec `VIGIE_FCM_SERVICE_ACCOUNT` à ses appareils de l'appli Android, par Firebase Cloud
Messaging :

- la première comparaison d'une zone est sa référence : ce qui est en vigueur à ce moment-là n'est pas envoyé ;
- une alerte est envoyée une fois par zone et par niveau, et de nouveau seulement quand son niveau monte ;
- chaque notification, d'un avis officiel ou d'une alerte calculée par Vigie, est écrite dans la base avant de partir, et ce
  qu'elle est devenue dès qu'elle est partie : une base redémarrée, même plus longtemps que ne dure un envoi, ou un site
  arrêté par SIGTERM ne la perd pas et ne la renvoie pas. Il reste ceci : le processus tué net (une coupure de courant,
  `SIGKILL`), ou arrêté pendant que la base est absente ou qu'un service push met plus de 3 secondes à répondre, dans
  l'instant entre les deux. Elle repart alors au bout de 90 secondes, plutôt que peut-être jamais, et remplace la première
  sur le téléphone ;
- un avis officiel réémis par le bulletin suivant de son service, sous un nouvel identifiant (Météo-France y met l'heure
  de son bulletin), est le même avis, suivi par son pays, sa source, sa zone et son phénomène : il n'est pas renvoyé au
  même niveau ni à un niveau plus bas. Celui qu'un passage complet ne trouve plus est terminé : s'il revient, il est
  envoyé ;
- un avis dont la zone touche le cercle d'une zone sans en contenir le centre nomme sa zone et le rayon
  (« Pyrénées-Atlantiques, à moins de 25 km de la zone : … ») ;
- les heures calmes (une option du compte, de 22 h 00 à 7 h 00 dans le fuseau horaire de l'appareil) : seules les
  alertes rouges sont envoyées. Une vigilance officielle orange arrivée pendant ces heures est envoyée une fois à 7 h si
  elle est encore en cours et si sa source a été relue ; tant qu'elle ne l'a pas été, chaque passage regarde de nouveau.
  Pas si une rouge du même avis a été envoyée entre-temps ;
- 5 appareils au plus par compte, navigateurs et appli ensemble ; un appareil que le service push dit disparu (404, 410 ;
  pour FCM, `UNREGISTERED`), ou qui échoue 5 fois de suite, est oublié. Un échec du serveur lui-même (FCM refuse son
  jeton d'accès) ne compte pas contre l'appareil ;
- dans l'appli, une alerte rouge va au canal `vigie-red`, les autres et le test à `vigie-alerts` : la personne règle le
  son de chacun dans les réglages d'Android.

Un message Web Push est chiffré pour le navigateur ; un message FCM ne l'est pas : Google transporte son titre (niveau et
titre de l'alerte) et son corps (les noms des zones) en clair, comme pour toute appli Android. La page de confidentialité
le dit.

Seuls les services push des navigateurs sont acceptés comme adresses (Google, Mozilla, Apple, Microsoft), pour qu'un
compte ne puisse pas faire appeler au serveur une adresse de son choix. Fabriquez les clés une fois, et gardez-les :

```
npx web-push generate-vapid-keys --json
```

Pour l'appli : dans la console Firebase du projet, Project settings, Service accounts, « Generate new private key » (en
anglais dans la console). Gardez le fichier hors du dépôt, montez-le dans le conteneur comme un secret, et pointez
`VIGIE_FCM_SERVICE_ACCOUNT` vers lui. Le serveur signe un JWT avec lui et l'échange contre un jeton d'accès d'une heure
(`src/lib/server/fcm.ts`, sans le SDK Firebase).

### Les cloches de l'appli, sans compte

Avec `DATABASE_URL` et `VIGIE_FCM_SERVICE_ACCOUNT`, l'appli Android peut aussi suivre ses propres lieux sans compte : la
cloche d'un lieu. L'appli enregistre son jeton FCM et ses lieux sur `/account/app/device` (JSON ; sous `/account` parce que
le proxy ne laisse écrire que ce chemin) et reçoit en retour un secret, montré une fois et gardé sous forme de SHA-256.
Chaque requête dit `Content-Type: application/json`, même sans corps (un test, une suppression) : SvelteKit refuse une
écriture venue d'une autre origine sans type, comme il le ferait pour un formulaire.

| Requête                         | Ce qu'elle fait                                                                                                                                  |
| ------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| `POST /account/app/device`      | Enregistre `{token, lang, timeZone, quietHours, places}` et répond `{secret}` (201). Le même jeton de nouveau remplace le téléphone qu'il était. |
| `PUT /account/app/device`       | Le même corps, avec `Authorization: Bearer <secret>` : les lieux maintenant (401 quand le secret est inconnu : enregistrez-vous de nouveau).     |
| `DELETE /account/app/device`    | Oublie le téléphone, ses lieux et leur historique (quand toutes les cloches et les alertes sont éteintes).                                       |
| `POST /account/app/device/test` | Une notification de test (10 par heure pour un téléphone).                                                                                       |

Un lieu est `{name, lat, lon, radiusKm?, minLevel?, moved?}` : le point est gardé à deux décimales (environ 1 km), le rayon est
l'un de ceux des zones (10 km quand aucun n'est donné), le niveau `YELLOW` par défaut, ou `NONE` pour un lieu gardé
pour ses seules alertes de pluie (sa cloche éteinte : aucune vigilance officielle n'est signalée pour lui) ; 10 lieux au plus. Chaque lieu est
une zone en cercle du téléphone, comparée et signalée comme les zones d'un compte (les mêmes règles que ci-dessus ; tous
les types d'alerte sauf les orages solaires ; le texte de la notification est le nom du lieu, et ses données nomment le
point du lieu, `place: "lat,lon"`, pour que l'appli ouvre ses vigilances). Un lieu gardé tel quel garde sa référence ;
un lieu qui a bougé ou changé de niveau est comparé de nouveau sans notifier, sauf celui dont l'appli dit qu'il suit le
téléphone et qu'il a bougé (`moved: true`) : ce qui est en cours à son nouveau point est signalé une fois, moins ce que le
téléphone a déjà reçu ou avait en silence quand la cloche de ce lieu a été allumée. Ce qui a été envoyé à un téléphone est
effacé au bout d'un jour, et les vigilances emportées du point quitté un jour après leur fin. Une adresse peut enregistrer 30 nouveaux téléphones par heure
(une adresse IPv6 compte par son /64), et 60 en 24 heures, 20 une fois la moitié des places prises, un téléphone
retiré rendant sa place (une adresse IPv6 par son /56, et un /48 entier comme trois) ;
`VIGIE_MAX_APP_DEVICES` les plafonne tous. Un téléphone dont l'appli n'a pas donné signe depuis 60 jours est oublié avec ses lieux : l'appli renvoie ses lieux au moins une fois par jour.

### L'appli liée à un compte

Avec les deux mêmes variables, l'appli peut aussi être liée à un compte par un code, comme un écran (`/tv/pair`), mais
dans l'autre sens : l'appli demande un code avec son jeton FCM et l'affiche ; la personne connectée le saisit sur la page
du compte, partie « Notifications » (l'appli ouvre `/account#link=XXXX-XXXX`, le code après `#` n'atteint jamais le
serveur) ; le téléphone devient l'un des appareils du compte et reçoit les alertes de ses zones ; l'appli récupère alors un
secret à elle, une fois. Le code (8 caractères, 15 minutes, un seul usage), le jeton d'attente de l'appli et son secret
sont gardés sous forme de SHA-256 ; le secret attend chiffré avec le code jusqu'à ce que l'appli le récupère
(`src/lib/server/appLinks.ts`).

| Requête                          | Ce qu'elle fait                                                                                                          |
| -------------------------------- | ------------------------------------------------------------------------------------------------------------------------ |
| `POST /account/app/link`         | `{token}` : répond `{code, wait, expiresAt}` (201) ; un nouveau code annule celui que le même jeton avait demandé avant. |
| `POST /account/app/link/poll`    | `{wait, code}` : `{status: "pending"}`, `{status: "expired"}`, ou `{status: "ready", secret}` une seule fois.            |
| `GET /account/app/account`       | Avec `Authorization: Bearer <secret>` : `{name, quietHours, zones: [{name, minLevel}]}` du compte.                       |
| `PUT /account/app/account`       | `{token}` : un nouveau jeton FCM pour le téléphone.                                                                      |
| `DELETE /account/app/account`    | Délie le téléphone. Le retirer depuis la page du compte fait la même chose : le secret répond alors 401.                 |
| `POST /account/app/account/test` | Une notification de test (10 par heure pour un compte, celles de sa page comprises).                                     |

Une adresse peut demander 20 codes toutes les 5 minutes ; un compte peut saisir 10 codes toutes les 15 minutes. Un code
non utilisé est oublié par le nettoyage quotidien une fois expiré.

### Pluie imminente

En plus des alertes officielles, un lieu peut avoir une alerte que Vigie calcule lui-même : la pluie imminente
(`src/lib/server/rainAlerts.ts`). Toutes les `VIGIE_RAIN_INTERVAL_S` secondes (300 par défaut ; elle ne tourne que si les
notifications peuvent partir), le serveur lit `GET /v1/rain/soon` de l'API pour les lieux qui ont la règle, regroupés par
cellule de 0,01°, 100 cellules par requête : les requêtes dépendent des lieux suivis, pas des visiteurs (2 000 règles sur
1 000 cellules ont fait 10 requêtes dans un test). Elle prévient :

- une fois par averse : une pluie de 2 mm/h ou plus (modérée) qui commence après au moins 30 minutes de lectures sans
  une telle pluie en vue, quand son début entre dans le délai de la règle (15 minutes par défaut ; 5, 10, 15, 20 ou 30) ;
  une pluie plus faible n'est pas dite, et une longue pluie l'est de nouveau si elle se renforce après 30
  minutes de ce genre ; une règle nouvelle ne dit pas la pluie déjà en vue ;
- jamais pour un lieu que l'API n'a pas pu lire (`unknown` : la règle apparaît en pause, et sa période sèche repart de
  zéro), pour un lieu hors de la prévision immédiate (`outside`), ni d'après une lecture de plus de 10 minutes ;
- 6 fois au plus en 24 heures pour un appareil ou un compte ; rien pendant la nuit calme (la pluie n'est jamais rouge) :
  le choix du compte, et toujours pour un appareil de l'appli, qui n'a pas ce choix (de 22 h à 7 h dans son fuseau) ;
- une notification par appareil ou compte et par passage, avec les lieux, l'heure de la pluie, sa force (faible,
  modérée, forte) et sa fin si la prévision la voit. Le texte est celui de Vigie, pas celui d'un émetteur.

Ce qu'une règle a dit est gardé 30 jours. Seul un lieu enregistré avec son point est suivi, jamais la position du
téléphone lui-même. L'appli fixe les règles de ses lieux avec son secret, comme pour `/account/app/device` :

| Requête                   | Ce qu'elle fait                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| ------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `GET /account/app/alerts` | Les règles (`waiting`, `on`, `paused`, `outside`) et ce qu'elles ont dit en 30 jours.                                                                                                                                                                                                                                                                                                                                                                                                                               |
| `PUT /account/app/alerts` | `{rules: [...]}` : les règles désormais. `{kind: "rain_soon", lat, lon, leadMinutes?}`, `{kind: "gusts_soon", lat, lon, thresholdKmh?}`, `{kind: "hail_soon", lat, lon}` ou `{kind: "aurora_visible", lat, lon, auroraLevel?, night?}` sur un des lieux envoyés à `/account/app/device` (son point) ; `{kind: "activity_slot", target: {id, name, lat, lon}, activity, evening?, morning?}` sur un spot, `{kind: "fresh_snow", target: {id, name, lat, lon}, thresholdCm?}` sur un domaine skiable (voir plus bas). |

### Créneaux et neige fraîche

Deux autres alertes que Vigie calcule, sur un spot de surf ou un domaine skiable de l'API plutôt que sur un lieu
(`src/lib/spotAlerts.ts`, `src/lib/server/spotAlerts.ts`, migration `012_spot_alerts`). L'appli nomme le spot ou le
domaine par l'identifiant de l'API, avec son nom et son point (celui du spot ou du domaine, jamais celui du téléphone).
Toutes les `VIGIE_SPOT_ALERTS_INTERVAL_S` secondes (300 par défaut ; seulement si les notifications peuvent partir), le
serveur lit, seulement si une règle en a besoin, les verdicts de tous les spots en une requête
(`GET /v1/activities/overview`, le cache du site partagé avec les pages, 10 minutes) et la neige de tous les domaines en
une requête (`GET /v1/ski/snowfall`, ADR 0074 de l'API, gardée 15 minutes) : les requêtes ne dépendent pas du nombre de
règles.

- **Le bon créneau d'une activité** (`activity_slot` : surf, kite, bateau ou pêche à pied) : dit en deux tournées, à
  19 h pour les créneaux du lendemain et à 7 h pour ceux du jour, heure de Paris ; la règle dit quelles tournées (les deux
  par défaut). Un créneau est le meilleur créneau des 24 heures à venir de l'API quand son verdict est `good` et qu'il
  dure 2 heures ou plus (heures de jour seulement). Une fois par créneau : le matin ne redit pas un créneau du jour dit la
  veille. Une tournée est faite une fois par règle ; tant que les verdicts ne peuvent pas être lus, elle est retentée
  pendant 30 minutes, puis abandonnée.
- **La neige fraîche** (`fresh_snow`) : 10, 15 (par défaut), 20 ou 30 cm ou plus dans les 48 heures à venir en haut du
  domaine. Une fois par épisode : elle ne revient qu'après que la prévision est retombée sous la moitié du seuil. Jamais
  pendant la nuit calme : elle attend le matin.
- Jamais d'après des verdicts périmés (`stale`) ou de plus de 30 minutes, pour un spot dont les avertissements côtiers
  officiels n'ont pas pu être lus, ni pour un domaine sans lecture des 3 dernières heures : la règle apparaît en pause. Un
  spot ou un domaine que l'API ne donne plus, ou une activité qu'elle ne peut pas juger là, apparaît hors zone.
- 6 notifications au plus en 24 heures pour un appareil ou un compte, pluie imminente comprise ; une notification par
  appareil ou compte, type et passage, avec les spots ou domaines, les heures ou la neige. L'appli reçoit l'identifiant du spot ou du domaine
  pour ouvrir son onglet.

Ce qu'une règle a dit est gardé 30 jours, comme pour la pluie imminente. Un appareil a au plus 20 règles de ce genre.

### Rafales et grêle à venir

Deux autres alertes que Vigie calcule sur un lieu, comme la pluie imminente (`src/lib/gustHail.ts`,
`src/lib/server/gustAlerts.ts`, migration `013_gust_hail_alerts`) : les fortes rafales (`gusts_soon` : 60, 70 par défaut,
80, 90 ou 100 km/h ou plus) et la grêle possible (`hail_soon`) dans les 6 heures à venir, d'après le modèle AROME-PI de
Météo-France par quarts d'heure (France métropolitaine et Corse). Toutes les `VIGIE_GUST_ALERTS_INTERVAL_S` secondes (300
par défaut ; seulement si les notifications peuvent partir), le serveur lit `GET /v1/gusts-hail/soon` de l'API (ADR 0075
de l'API) pour les lieux qui ont une règle, regroupés par cellule de 0,05° (le cache d'AROME-PI de l'API), 100 cellules
par requête : les requêtes dépendent des lieux suivis, pas du nombre de règles ni des visiteurs.

- Une fois par épisode : une rafale au seuil de la règle ou plus, ou la petite grêle du modèle (8 kg/m² de son
  diagnostic) ou plus, dans les pas à venir. Elle ne revient qu'après une heure où toute la prévision est restée calme
  (chaque rafale 10 km/h sous le seuil ; la grêle sous la moitié de la petite grêle). Une règle nouvelle dit un épisode
  déjà en vue.
- Jamais pour un lieu que l'API n'a pas pu lire, d'après un passage du modèle de plus de 2 h 30 ou une lecture de plus de
  10 minutes : la règle apparaît en pause, et son calme repart de zéro. Un lieu hors d'AROME-PI apparaît hors zone.
- Jamais pendant la nuit calme (de 22 h à 7 h ; toujours pour un appareil de l'appli) : rien n'est dit et rien ne change,
  si bien que le premier passage du matin dit un épisode encore à venir.
- 6 notifications au plus en 24 heures pour un appareil ou un compte, les autres alertes comprises ; une notification par
  appareil ou compte et par passage, avec les lieux, le pic des rafales ou l'heure de la grêle, et la période.

Ce qu'une règle a dit est gardé 30 jours. Un lieu a au plus une règle de chaque type.

### Aurores visibles

Une autre alerte que Vigie calcule sur un lieu (`src/lib/auroraAlert.ts`, `src/lib/server/auroraAlerts.ts`, migration
`014_aurora_alerts`) : les aurores visibles la nuit qui vient (`aurora_visible`), d'après l'estimation d'un lieu par
l'API (`GET /v1/sky/aurora?lat&lon`, son ADR 0013 : le Kp prévu par la NOAA (SWPC), l'obscurité, la Lune et les nuages
prévus), au niveau que demande la règle : `possible` (une chance de 20 % ou plus à la meilleure heure, par défaut) ou
`likely` (50 % ou plus). Toutes les `VIGIE_AURORA_ALERTS_INTERVAL_S` secondes (900 par défaut ; seulement si les
notifications peuvent partir), le serveur lit l'estimation de chaque cellule de 0,05° qui a une règle, une fois quel que
soit le nombre de règles, par le même cache que les pages (15 minutes) et sur une part à elle,
`VIGIE_AURORA_LOOKUPS_PER_DAY` (2 000 par défaut : 96 par jour pour chacune de 20 cellules).

- Une fois par nuit : la chance à la meilleure heure au niveau demandé ou plus, s'il reste au moins une demi-heure des
  meilleures heures. La fin de la nuit annoncée est gardée ; une nuit qui commence avant elle est la même.
- Jamais d'après une estimation qui n'a pas pu être faite (l'API, le Kp de la NOAA, une réponse de plus de 20 minutes) :
  la règle apparaît en pause. Un lieu sans heure sombre dans les 36 heures n'a rien à dire.
- Pas pendant la nuit calme (de 22 h à 7 h ; toujours pour un appareil de l'appli), comme la pluie, les rafales et la
  grêle, sauf si la règle demande de réveiller la personne (`night`, faux par défaut ; « Me réveiller la nuit » dans
  l'appli) : elle peut alors sonner la nuit, toujours une fois par nuit et par lieu. Sinon, des aurores qui deviennent
  possibles après 22 h ne sont pas annoncées.
- 6 notifications au plus en 24 heures pour un appareil ou un compte, les autres alertes comprises ; une notification
  par appareil ou compte et par passage, avec les lieux, les meilleures heures, la chance et le ciel. Quand les nuages de la nuit ne sont pas connus, la chance est celle d'un ciel clair et les mots le disent (« si le ciel
  est dégagé »).

Ce qu'une règle a dit est gardé 30 jours.

Ces notifications ne nomment ni leurs sources ni l'heure de la lecture : les sources, et le rappel qu'une alerte de Vigie n'est
pas une vigilance officielle, sont sur la page ouverte au toucher et sur `/sources`. Celle qui part 15 minutes ou plus après
avoir été trouvée dit quand elle a été calculée.

Tant que l'appli n'a pas d'écran pour cela, la personne qui fait tourner le site peut mettre la pluie imminente sur une
zone (d'un compte ou d'un téléphone) dans le conteneur du site ; les positions ne sont jamais affichées :

```
podman exec vigie-web node scripts/rain-alerts.mjs --list
podman exec vigie-web node scripts/rain-alerts.mjs --add <id de la zone> [5|10|15|20|30]
podman exec vigie-web node scripts/rain-alerts.mjs --remove <id de la zone>
```
