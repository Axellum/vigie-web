# La page widget

_[Read this page in English](widget.md)_

`/widget` est une page large de quelques centaines de pixels, pour une appli de bureau qui l'affiche dans un petit
panneau : un widget du tableau des widgets de Windows, la fenêtre d'une icône près de l'horloge, une petite fenêtre. Elle
montre un lieu, un spot de surf, ou les deux, en trois tailles. Elle est faite avec l'IA et partagée au cas où elle
servirait ; elle ne remplace pas les vigilances officielles.

```
https://<the site>/widget?size=medium&theme=sky&fc=days&spot=anglet-plage-de-la-madrague#43.483,-1.559/Biarritz
```

| Partie       | Valeurs                          | Par défaut          | Sens                                                           |
| ------------ | -------------------------------- | ------------------- | -------------------------------------------------------------- |
| `size`       | `small`, `medium`, `large`       | `medium`            | Environ 300 × 146, 300 × 303 et 300 × 462 pixels.              |
| `theme`      | `sky`, `dark`, `light`           | `sky`               | Les trois thèmes de la charte commune de la famille.           |
| `fc`         | `hours`, `days`                  | `hours`             | Ce que prévoient les petits et moyens widgets.                 |
| `spot`       | un identifiant des spots de surf | aucun               | `/surf` et `/v1/surf/spots` donnent les identifiants.          |
| `frame`      | `bare`, `board`                  | aucun               | Dans le tableau des widgets de Windows : voir plus bas.        |
| `lang`       | `fr`, `en`                       | celle du navigateur | La langue de la page, comme partout sur le site.               |
| après le `#` | `lat,lon` puis `/` et un nom     | aucun               | Le lieu, et le nom à montrer pour lui (le nom est facultatif). |

Une valeur qui n'a pas de sens est remplacée par sa valeur par défaut, jamais par une erreur.

Dans le tableau des widgets de Windows, la page tire sa mise en page de la hauteur qu'on lui donne plutôt que de `size` :
mesuré en novembre 2026, le tableau a donné à un widget web moyen les mêmes 300 × 462 pixels qu'à un grand. À partir de
360 pixels, la page montre la grande mise en page, à partir de 200 la moyenne, en dessous la petite. L'appli Windows
ne demande au tableau aucune bande de titre (`"header": null` dans la carte qu'elle donne au tableau) et le dit avec
`frame=bare` : la page a toute la hauteur, et laisse le coin supérieur droit au menu « ··· » du tableau. Avec
`frame=board` (une appli plus ancienne), Windows écrit le nom du widget sur les 48 pixels du haut, que la page laisse
vides.

## Ce qu'il montre

- **Un lieu, moyen et grand** : la page d'accueil de la carte Home Assistant elle-même (`static/ha-card/`), dessinée plus
  petite pour remplir le widget, sans le nom du lieu ni la barre des pages : la météo du moment, la pluie de l'heure, la
  vigilance et la saison, puis les 24 prochaines heures ou les jours suivants (`fc`) dans la taille moyenne, les deux et
  les faits du moment (rafales à venir, pression, air, soleil) dans la grande. La page joue pour elle le rôle de Home
  Assistant, comme pour la face d'accueil.
- **Un lieu, petit** : une frise, faite pour ce que les autres widgets ne montrent pas. En haut, la météo du moment, le
  lieu et la vigilance officielle dont la zone le contient, discrète (un triangle et ses mots dans la couleur de son
  niveau, « Aucune vigilance » quand il n'y en a pas). Puis une bande : l'heure suivante en une barre par pas de pluie (les
  douze taux de 5 minutes du PIAF de Météo-France en France, sinon quatre pas de 15 minutes du modèle météo ; les champs
  radar de l'API ne sont pas utilisés), suivie de cinq colonnes « Lueur », les heures suivantes (avec leur pluie) ou les
  jours à partir de demain (maximale au-dessus de la minimale), teintées par leur soleil. Dessous, la phrase de la pluie
  comme la carte la dit : quand elle vient et avec quelle force (« Pluie dans ~35 min » puis « faible, puis modérée »), ou,
  après une heure sèche, quand la suivante arrive (« Pas de pluie avant demain vers 9 h »), à partir de la prévision
  immédiate puis des heures (la carte lit aussi les pas d'AROME-PI entre elles, que la copie de la réponse tenue par le
  site ne garde pas).
- **Là où la carte ne dessine pas de page d'accueil de la France** (hors de France, ou quand l'API est revenue à une
  autre prévision que celle de Météo-France), les widgets moyen et grand montrent la frise, plus grande, plutôt qu'une carte
  aux tuiles moins nombreuses ; le grand ajoute les jours, à partir d'aujourd'hui, sous la phrase de la pluie.
- **Un spot de surf** (un `spot` sans lieu) : les verdicts de ses quatre activités pour les douze prochaines heures, issus
  du même modèle que les écrans de télévision (`/tv`), sa houle et sa prochaine marée. « Règles de Vigie, pas pour la
  sécurité » est écrit dessous. Avec un lieu, le spot n'est plus dessiné ; l'appli le reçoit quand même dans le résumé. Un
  hôte qui donne au spot moins de hauteur que ce que dit sa taille voit des parties entières masquées, jamais une coupée
  au milieu.
- **Hors de France**, la page montre moins, jamais une supposition : quatre pas de 15 minutes pour la pluie de l'heure,
  « aucune vigilance officielle lue ici » là où l'API ne lit aucune source.

## Vie privée

Le lieu est après le `#` : le navigateur ne l'envoie jamais au serveur. Il apparie le lieu aux vigilances des pays
alentour (`/data/warnings/<cc>.json`, les mêmes pour tout le monde) et ne demande la météo que de sa maille de la grille
(environ 5 km), comme « Autour de moi » ; le vent mesuré est demandé pour une boîte de degrés entiers autour de cette
maille. Le spot est dans la requête : le serveur le dessine depuis son cache, comme pour une télévision. La page l'attend
150 ms au plus : quand le spot n'est pas dans le cache (ses sources sont relues, 1 à 9 s un matin calme), la page arrive
sans lui et le navigateur le lit dans `/data/widget-spot.json?spot=<id>&lang=<lang>`, pour que le lieu s'affiche
entre-temps. Le tableau des widgets de Windows ne montre qu'une roue d'attente jusqu'à l'arrivée de la page.

La page relit tout toutes les dix minutes, et quand elle revient à l'écran après cinq.

Les widgets moyen et grand et la face d'accueil gardent la dernière carte qu'ils ont dessinée à partir de leurs propres
lectures (`localStorage`, `vigie-widget-card` : la réponse de la maille et les vigilances appariées au lieu, jamais le
lieu lui-même ni son nom). L'ouverture suivante la dessine tout de suite, marquée `data-kept`, puis met la nouvelle
réponse à sa place ; quand les lectures échouent, elle reste. Une copie d'une autre maille, d'une autre langue, ou de plus
de douze heures n'est pas dessinée.

## Pour l'appli qui l'affiche

Dans WebView2 (`window.chrome.webview`), la page envoie un message chaque fois que ce qu'elle montre change : `type`
(`vigie-summary`), `version`, `ready` (faux tant que les vigilances ou la météo du lieu, ou le spot, se chargent encore),
`name`, `vigilance` (`state`, `level`, `labels`, `until`), `rain` (`status`, `inMin`, `forMin`, `maxMmH`), `tempC`, `spot`
(`name`, `activity`, `verdict`, `slot`) et `at`. L'appli colore son icône et écrit ses notifications à partir de là, de
sorte qu'elle n'apparie jamais elle-même un lieu aux vigilances. Un navigateur ordinaire n'a pas un tel hôte et ne reçoit
rien.

Chaque fois qu'elle dessine une carte à partir de nouvelles lectures, la page envoie aussi `type` (`vigie-card`),
`version` (1) et `card` : la copie décrite plus haut (`version`, `cell`, `lang`, `at`, `answer`, `warnings`). L'appli peut
garder `card` telle quelle et la redonner avant que les scripts de la page ne tournent, sous le nom `window.vigieKeptCard`
(un script ajouté au document à sa création, sur le seul `/widget` du site) : la page dessine la plus récente de cette copie
et de la sienne, de sorte qu'elle en a une même quand le stockage du navigateur de l'appli a été vidé. L'appli n'y lit
rien.
