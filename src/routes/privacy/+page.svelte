<script lang="ts">
	import Seo from '#lib/components/Seo.svelte';
	import { isTranslated, translator } from '#lib/i18n.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));
	// The public contact of the site, also on its Google Play page.
	const CONTACT = 'vigie@auxfilsdesidees.fr'; // vie-privee-ok
</script>

<Seo title={tr('privacy.title')} description={tr('privacy.description')} />

<div class="page prose" lang={isTranslated(lang) ? 'en' : lang}>
	<h1 {lang}>{tr('privacy.title')}</h1>
	{#if isTranslated(lang)}<p class="note" {lang}>{tr('langs.englishPage')}</p>{/if}
	{#if lang === 'fr'}
		<p>
			Sans compte, Vigie ne garde rien sur vous (voir <a href="/about">À propos</a>), sauf si vous demandez
			une alerte (la cloche d'un lieu, un créneau, la neige…) ou gardez un trajet régulier dans l'appli
			Android&nbsp;: voir
			<a href="#appli">plus bas</a>. Restent aussi d'anciennes adresses IP, dont parle le paragraphe suivant.
			Cette page dit ce que le site garde sur les personnes qui ont un compte. Un compte se crée avec votre
			adresse e-mail (un code qu'on vous y envoie) ou votre compte Google, ou sur invitation. Pour le
			supprimer&nbsp;: <a href="#delete-account">comment faire</a>.
		</p>
		<p>
			<b>Votre adresse IP</b>&nbsp;: contre les abus, le serveur compte les demandes de chaque adresse, sur un
			jour au plus. Ce compte reste dans sa mémoire&nbsp;: il n'est pas enregistré, et s'efface ensuite au fil
			des visites ou au redémarrage. L'API Vigie compte aussi combien d'adresses la lisent chaque jour, à
			partir d'une empreinte dont la clé est oubliée chaque nuit&nbsp;: seuls des nombres sont gardés, par
			type de logiciel. Jusqu'au 25 décembre 2026, des adresses IP de visiteurs ont aussi été gardées dans le
			journal et les mesures du serveur. Plus aucune ne s'y ajoute&nbsp;; elles s'effacent seules, au plus
			tard début juin 2027.
		</p>
		<h2>Ce qui est gardé</h2>
		<ul>
			<li>
				<b>Votre compte</b>&nbsp;: un nom, que vous pouvez changer (au départ, ce qui précède le @ de votre
				adresse, ou celui que vous avez choisi), la langue du site, les unités choisies (température, vent,
				hauteurs), la date de création et la date de dernière utilisation.
			</li>
			<li>
				<b>Votre adresse e-mail</b>&nbsp;: celle avec laquelle vous vous connectez, et la date où elle a été
				vérifiée. Elle sert à vous connecter et à retrouver votre compte&nbsp;; le site ne vous y écrit pour
				rien d'autre.
			</li>
			<li>
				<b>Un code envoyé par e-mail</b>&nbsp;: l'adresse, une empreinte du code (pas le code), la langue du
				message, le nombre d'essais et ses dates.
			</li>
			<li>
				<b>Votre compte Google</b>, si vous vous connectez avec&nbsp;: le numéro que Google lui donne et
				l'adresse que Google a donnée la dernière fois. Le site ne demande rien d'autre à Google (ni nom, ni
				photo, ni contacts) et ne met aucun script de Google sur ses pages.
			</li>
			<li>
				<b>Vos passkeys</b>&nbsp;: pour chacune, son identifiant, sa clé publique, un compteur d'utilisation,
				si elle est synchronisée entre vos appareils, ses dates de création et de dernière utilisation. La
				partie secrète reste sur votre appareil&nbsp;; le site ne la voit jamais.
			</li>
			<li>
				<b>Vos sessions</b>&nbsp;: une empreinte (SHA-256) du jeton de connexion de chaque appareil, si c'est
				un navigateur ou l'appli Android, pour l'appli la marque et le modèle du téléphone, et ses dates de
				création, de dernière utilisation et de fin. Le jeton lui-même n'est que dans le cookie de votre
				navigateur, ou dans l'appli.
			</li>
			<li>
				<b>Vos zones</b>&nbsp;: leur nom, leur forme (un point et un rayon, les coins d'une zone dessinée,
				gardés à environ un kilomètre près, un pays ou une zone officielle), leurs règles (niveau, types
				d'alerte) et, si vous en choisissez un, leur profil (l'ordre des cartes d'« Autour de moi »). Un point
				peut être votre domicile&nbsp;: il ne sert qu'à vos alertes et à afficher ce lieu sur « Autour de moi
				» quand vous êtes connecté, et disparaît avec la zone ou le compte.
			</li>
			<li>
				<b>Vos trajets réguliers</b>&nbsp;: si vous enregistrez un trajet pour recevoir une alerte avant le
				départ, le site garde le nom, le mode (voiture, vélo, pied), les étapes, le tracé simplifié, des
				points le long du tracé pour la météo (seules les mailles arrondies de la grille météo sont envoyées à
				l'API Vigie), les horaires et seuils choisis, ainsi que les déclenchements des 30 derniers jours.
				Chaque trajet reste strictement privé (<code>is_private = true</code>, jamais exposé publiquement).
				Quand vous cherchez une adresse ou collez un lien Google Maps sur le mode « Trajet », la requête passe
				en <code>POST</code> par le serveur sans aucune journalisation des adresses ou liens. Si le lien ne contient
				pas le trajet lui-même (un lien court), le serveur l'ouvre chez Google, qui voit ce lien, mais ni votre
				adresse IP ni qui demande. Les étapes sont gardées à l'endroit exact que vous donnez, avec leur nom ou leur
				adresse, et non arrondies comme vos lieux&nbsp;: un départ peut être votre domicile. Pour trouver une adresse
				ou calculer un trajet, le serveur envoie à l'IGN (Géoplateforme) l'adresse ou les étapes, et des points
				du tracé pour l'altitude, sans dire qui demande&nbsp;; il ne garde la réponse qu'en mémoire, jusqu'à son
				redémarrage au plus tard.
			</li>
			<li>
				<b>Vos lieux et votre page</b>&nbsp;: les lieux que « Ma page » garde pour vous (un nom, un point
				arrondi à environ un kilomètre, un rayon et, si vous en choisissez un, un profil) et la page elle-même
				(son titre et ses blocs&nbsp;: une carte, un lieu, une taille). La première fois que vous l'ouvrez,
				vos zones en cercle y sont reprises comme lieux&nbsp;; vos zones et leurs alertes ne changent pas.
				Votre maison, si vous l'indiquez, n'est gardée qu'à environ un kilomètre près, jamais avec une
				adresse, et n'est montrée à personne. La position de votre navigateur n'est demandée que lorsque vous
				appuyez sur « Me localiser », et ne sert qu'à choisir le point que vous enregistrez. Vos lieux et
				votre page ne sont visibles que de vous, sauf si vous faites un lien privé pour un écran (télévision,
				tablette)&nbsp;: la personne qui a ce lien voit les lieux que la page montre, sauf celui que vous avez
				enregistré comme votre maison. Un autre lieu placé chez vous, lui, se voit. Le site garde une
				empreinte de ce lien, le nom que vous lui donnez et ses dates (création, dernière ouverture, retrait).
				Tout cela disparaît avec le compte.
			</li>
			<li>
				<b>Vos appareils qui reçoivent les notifications</b>&nbsp;: pour un navigateur, l'adresse que son
				service de notification lui a donnée et les clés qui chiffrent les messages pour lui&nbsp;; pour
				l'appli Android, son jeton Firebase Cloud Messaging et, si vous l'avez reliée au compte par un code,
				une empreinte (SHA-256) du secret qu'elle a reçu (le secret reste dans l'appli). Pour chacun, ses
				dates d'ajout et de dernier envoi, et le nombre d'envois échoués de suite. Le fuseau horaire de
				l'appareil et votre choix d'heures calmes, pour ne pas vous réveiller. Le code qui relie l'appli vit
				15 minutes au plus&nbsp;: son empreinte, le jeton de l'appli et son secret chiffré par le code,
				effacés dès que l'appli a repris son secret.
			</li>
			<li>
				<b>Les alertes de vos zones</b>&nbsp;: pour chaque alerte qui a touché une de vos zones, son titre,
				son niveau, la zone, la date, et si elle vous a été envoyée.
			</li>
			<li>
				<b>La pluie imminente</b>, si une de vos zones l'a (une alerte calculée par Vigie, pas une alerte
				officielle)&nbsp;: le délai d'avance voulu, la dernière lecture (son état et son heure), le début de
				la période sèche, et pour chaque averse annoncée son début, sa source, l'heure de lecture, l'intensité
				la plus forte et si elle vous a été envoyée.
			</li>
			<li>
				<b>Votre invitation</b>&nbsp;: une empreinte du code, la note de la personne qui vous a invité (par
				exemple pour qui elle était) et ses dates.
			</li>
			<li>
				<b>Vos codes de secours</b>&nbsp;: si vous en faites, une empreinte (SHA-256) de chacun, la date où
				ils ont été faits et celle où chacun a servi. Les codes eux-mêmes ne vous sont montrés qu'une
				fois&nbsp;; le site ne peut pas les relire.
			</li>
			<li>
				<b>Votre abonnement</b>&nbsp;: s'il y en a un (des jours ou des mois offerts, ou un code
				utilisé&nbsp;; aucun paiement n'est ouvert), l'offre, son état, son origine, ses dates (début,
				échéance, fin) et l'historique de ses changements.
			</li>
		</ul>
		<p>
			Pas de mot de passe, pas d'adresse IP dans la base. Aucune donnée n'est vendue, ni utilisée pour de la
			publicité, et celles de votre compte ne servent à aucune mesure d'audience. Vos données ne partent que
			vers les services cités sur cette page, pour ce qui y est dit.
		</p>
		<p>
			Un code part par Brevo, le service d'envoi d'e-mails du site, qui voit votre adresse, le message et
			l'heure. Brevo garde la trace de l'envoi (adresse, objet, heure) un mois, et pas le corps du
			message&nbsp;; il y ajoute une image invisible qui lui dit s'il a été ouvert et quand, et peut lui
			donner votre adresse IP. Il héberge ces données en France et en Belgique&nbsp;; des sociétés qui
			travaillent pour lui, aux États-Unis et en Inde, peuvent y avoir accès, sous les clauses types de la
			Commission européenne. Si vous vous connectez avec Google, Google sait que vous vous connectez à Vigie,
			comme pour tout site où l'on se connecte avec Google.
		</p>
		<h2>Pourquoi</h2>
		<p>
			Pour vous reconnaître quand vous vous connectez, garder ce que vous réglez dans votre compte et vous
			envoyer les alertes de vos zones si vous l'avez demandé. C'est le service que vous demandez en créant le
			compte (base légale&nbsp;: l'exécution de ce service).
		</p>
		<h2>Notifications</h2>
		<p>
			Une notification passe par le service de notification de votre navigateur (celui de Google pour Chrome
			et Android, de Mozilla pour Firefox, d'Apple pour Safari, de Microsoft pour Edge sous Windows). Elle est
			chiffrée pour votre appareil&nbsp;: ce service ne lit ni l'alerte ni vos zones&nbsp;; il voit qu'un
			message part vers cet appareil, et quand. Ces services peuvent être hors de l'Union européenne. Vous
			pouvez arrêter les notifications d'un appareil depuis votre compte, ou dans les réglages du navigateur.
		</p>
		<p>
			Dans l'appli Android, une notification passe par Google (Firebase Cloud Messaging), comme pour toute
			appli Android, et elle n'est <b>pas</b> chiffrée pour votre appareil&nbsp;: Google voit son titre (le niveau
			et le titre de l'alerte) et son texte (les noms de vos zones et de vos trajets). Choisissez des noms de zone
			qui ne disent rien de vous si cela vous gêne. Activer une notification, enregistrer un trajet sans compte
			ou vous connecter à votre compte dans l'appli (si Android la laisse envoyer des notifications) enregistre
			chez Google un identifiant d'installation et une adresse de notification, quel que soit votre choix pour les
			rapports de plantage. Google garde cet identifiant jusqu'à ce que nous demandions son effacement, et peut
			traiter ces données hors de l'Union européenne. Vous pouvez arrêter les notifications de l'appli depuis votre
			compte ou dans les réglages d'Android.
		</p>
		<p>
			Si l'appli Android plante ou se bloque et si vous avez accepté les rapports de plantage, un rapport part
			vers Google (Firebase Crashlytics). Il contient notamment l'heure, l'erreur (son message et l'endroit du
			code où l'appli s'est arrêtée), la marque et le modèle du téléphone, s'il est débridé, sa version
			d'Android, sa mémoire, son espace de stockage, sa batterie, sa langue et son pays, son décalage horaire,
			le type de réseau et le code de l'opérateur, la version de l'appli et des identifiants tirés au hasard.
			Vigie n'y met ni vos lieux, ni votre position, ni votre compte. Il sert seulement à corriger
			l'appli&nbsp;; Google le garde 90 jours, puis commence à l'effacer. Avec votre accord, l'appli lit aussi
			de temps en temps les réglages de cet outil chez Google, en donnant le modèle du téléphone, sa version
			d'Android, celle de l'appli, d'où l'appli a été installée et un identifiant tiré au hasard, et y
			enregistre l'identifiant d'installation cité plus haut. Google peut traiter ces données hors de l'Union
			européenne.
		</p>
		<p>
			L'appli vous demande cet accord avant tout envoi (base légale&nbsp;: votre consentement). Si vous
			refusez, ou sans réponse, rien ne part et l'appli marche pareil. Vous pouvez changer d'avis à tout
			moment dans ses réglages, à « Compte et confidentialité » (« Confidentialité » avant la version
			54)&nbsp;: un refus vaut tout de suite, seul un envoi déjà en route peut encore arriver. Il n'efface pas
			ce que Google a déjà reçu. Les versions de l'appli publiées depuis le 6 décembre 2026 et antérieures à
			la 51 envoient ces rapports sans le demander, et signalent aussi à Google chaque ouverture de
			l'appli&nbsp;: mettez l'appli à jour pour choisir.
		</p>
		<h2 id="appli">L'appli Android sans compte</h2>
		<p>
			Dans l'appli, la cloche d'un lieu demande les alertes de ce lieu sans compte. Quand une cloche est
			allumée, le site garde pour votre téléphone&nbsp;: son jeton Firebase Cloud Messaging&nbsp;; une
			empreinte (SHA-256) du secret que l'appli a reçu (le secret lui-même reste dans l'appli)&nbsp;; pour
			chaque lieu à cloche, son nom, son point arrondi à environ un kilomètre, un rayon et le niveau le plus
			bas voulu&nbsp;; la langue, le fuseau horaire et le choix d'heures calmes&nbsp;; les dates d'ajout, de
			dernier passage de l'appli et de dernier envoi, et le nombre d'envois échoués de suite&nbsp;; les
			alertes qui ont touché ces lieux, 30 jours. Rien qui dise qui vous êtes&nbsp;: ni nom, ni compte, ni
			adresse IP. Les notifications passent par Google comme ci-dessus, avec les noms de vos lieux et de vos
			trajets. Pour une alerte sur un lieu, Google reçoit aussi le point du premier lieu concerné, arrondi à
			environ un kilomètre&nbsp;: il sert le plus souvent à ouvrir l'appli sur ce lieu quand vous touchez la
			notification. Si ce lieu est « Ici », c'est la dernière position arrondie de votre téléphone que le site
			connaît.
		</p>
		<p>
			Le lieu « Ici » de l'appli suit le téléphone&nbsp;: sa position approximative est relue quand l'appli
			s'ouvre, puis toutes les cinq minutes tant qu'elle reste à l'écran et quand vous actualisez la page,
			jamais en arrière-plan. Pour lire la météo de ce point et le nom de la ville la plus proche, elle ne
			quitte le téléphone qu'arrondie à environ un kilomètre, comme un lieu cherché par son nom. Si vous
			faites partir un trajet d'« Ici », la position approximative donnée par Android part telle quelle, comme
			les autres étapes, et reste avec le trajet si vous l'enregistrez. Si « Ici » a une cloche, le point
			gardé pour elle suit le téléphone de la même façon et le point quitté est effacé. Les notifications
			envoyées pour lui le sont au bout d'un jour. Les alertes en cours là-bas, avec le nom de leur zone,
			restent gardées jusqu'à un jour après leur fin, pour ne pas vous les redire.
		</p>
		<p>
			Si vous demandez la pluie imminente pour un lieu, le site garde en plus, pour ce lieu, le délai d'avance
			voulu et sa dernière lecture, et les averses annoncées, 30 jours. Elle ne vaut que pour un lieu
			enregistré avec son point&nbsp;: elle ne suit jamais le téléphone, et un lieu qui change de point la
			perd. Sa notification passe par Google comme les autres&nbsp;: son titre et son texte disent le nom du
			lieu et l'heure de la pluie.
		</p>
		<p>
			Si vous demandez à être prévenu d'un bon créneau sur un spot ou de la neige fraîche sur un domaine
			skiable, le site garde le spot ou le domaine (son nom et son point, pas les vôtres), l'activité et les
			heures choisies ou la neige voulue, sa dernière lecture, et ce qu'il a annoncé, 30 jours.
		</p>
		<p>
			Si vous demandez les fortes rafales ou la grêle possible pour un lieu, le site garde en plus, pour ce
			lieu, le seuil des rafales voulu, sa dernière lecture, et les épisodes annoncés, 30 jours. Comme la
			pluie imminente, elles ne valent que pour un lieu enregistré avec son point.
		</p>
		<p>
			Si vous demandez les aurores visibles pour un lieu, le site garde en plus, pour ce lieu, le niveau voulu
			(possibles ou probables) et s'il peut sonner la nuit, sa dernière lecture, et les nuits annoncées, 30
			jours. Comme la pluie imminente, elles ne valent que pour un lieu enregistré avec son point.
		</p>
		<p>
			Si vous enregistrez un trajet régulier dans l'appli sans compte, ce trajet privé (<code
				>is_private = true</code
			>), ses étapes nécessaires au calcul, ses horaires et ses déclenchements des 30 derniers jours sont
			attachés à l'identifiant secret de votre téléphone. Ils sont effacés en cascade si vous supprimez le
			trajet, si vous oubliez l'appareil ou après 60 jours sans signe de l'appli, et peuvent être transférés
			vers votre compte lors de la connexion.
		</p>
		<p>
			Éteindre toutes les cloches et les autres alertes efface tout cela tout de suite, sauf si vous avez un
			trajet régulier&nbsp;: les lieux sont effacés, mais le téléphone reste connu pour ce trajet. Sinon, le
			téléphone est oublié avec ses lieux quand Google dit que l'appli n'y est plus, ou après 60 jours sans
			que l'appli se manifeste.
		</p>
		<p>
			Pour dessiner la carte, l'appli demande des images directement à OpenFreeMap et à l'IGN, et quand vous
			lui donnez un lien court de Google Maps, elle l'ouvre chez Google. Ces services voient alors l'adresse
			IP du téléphone et ce qui est demandé.
		</p>
		<p>
			Si la sauvegarde d'Android est active sur votre téléphone, vos réglages, vos lieux et vos trajets de
			l'appli en font partie, dans votre propre compte Google. La connexion au compte Vigie et le secret des
			alertes n'y sont pas.
		</p>
		<p>
			La photo que vous choisissez pour un lieu reste sur votre téléphone&nbsp;: l'appli ne reçoit d'Android
			que celle-là, en garde une copie réduite sans sa position ni sa date, et ne l'envoie nulle part. Elle
			n'est pas dans la sauvegarde d'Android, et l'appli l'efface quand vous en avez changé ou retiré le lieu,
			au plus tard en se rouvrant.
		</p>
		<p id="compteur">
			Une fois par jour, l'appli et ses widgets disent bonjour au site, chacun de son côté, avec trois choses
			seulement&nbsp;: « Android », la version de l'appli, et « appli » ou « widget ». Le site ajoute un au
			compte de ce jour et ne garde rien d'autre&nbsp;: ni jeton, ni secret, ni adresse IP, rien qui distingue
			un téléphone d'un autre. Ce compte dit combien de téléphones ont ouvert Vigie ce jour-là, pas
			lesquels&nbsp;; il est gardé tant que le site existe. Contre les abus, les bonjours de chaque adresse IP
			sont comptés en mémoire, sur une heure.
		</p>
		<h2>Combien de temps</h2>
		<ul>
			<li>Le compte&nbsp;: jusqu'à ce que vous le supprimiez, ou deux ans sans aucune utilisation.</li>
			<li>
				Une session&nbsp;: au plus 30 jours après sa dernière utilisation dans un navigateur, 90 jours dans
				l'appli Android.
			</li>
			<li>Une invitation&nbsp;: 30 jours après sa date d'expiration.</li>
			<li>
				Un code de secours&nbsp;: jusqu'à ce que vous en fassiez d'autres, ou 30 jours après son utilisation.
			</li>
			<li>La vérification d'une passkey en cours&nbsp;: 5 minutes.</li>
			<li>Votre adresse e-mail et le lien avec votre compte Google&nbsp;: autant que le compte.</li>
			<li>Un code envoyé par e-mail&nbsp;: un jour (il ne sert que 10 minutes).</li>
			<li>L'abonnement et son historique&nbsp;: autant que le compte.</li>
			<li>
				Un appareil&nbsp;: jusqu'à ce que vous le retiriez, que son navigateur s'en désabonne, ou que son
				service de notification dise qu'il n'existe plus.
			</li>
			<li>Les alertes de vos zones&nbsp;: 30 jours, ou tant que l'alerte est en cours.</li>
			<li>
				La pluie imminente d'une zone&nbsp;: tant que la zone existe&nbsp;; les averses annoncées&nbsp;: 30
				jours.
			</li>
			<li>
				Un créneau ou la neige fraîche&nbsp;: tant que vous le gardez&nbsp;; ce qui a été annoncé&nbsp;: 30
				jours.
			</li>
			<li>
				Les rafales ou la grêle d'un lieu&nbsp;: tant que le lieu existe&nbsp;; ce qui a été annoncé&nbsp;: 30
				jours.
			</li>
			<li>
				Les aurores d'un lieu&nbsp;: tant que le lieu existe&nbsp;; ce qui a été annoncé&nbsp;: 30 jours.
			</li>
			<li>
				Vos trajets réguliers et leurs horaires&nbsp;: tant que vous les gardez (effacés avec le compte ou
				après 60 jours d'inactivité pour un appareil sans compte)&nbsp;; les déclenchements&nbsp;: 30 jours.
			</li>
			<li>
				Les sauvegardes de la base, faites chaque jour&nbsp;: 7 jours au plus. Un compte supprimé en disparaît
				dans ce délai. Une copie chiffrée est aussi envoyée chaque jour sur Google Drive et effacée dans le
				même délai&nbsp;; Google ne peut pas la lire.
			</li>
			<li>
				Une copie de la base faite à part, avant une mise à jour ou un changement de serveur&nbsp;: elle peut
				être gardée plus longtemps, et un compte supprimé depuis peut y rester.
			</li>
		</ul>
		<h2>Cookies</h2>
		<p>
			Deux cookies, tous deux nécessaires&nbsp;: <code>vigie-session</code> (votre connexion, 30 jours,
			illisible par les scripts de la page) et <code>vigie-lang</code> (la langue choisie, un an). Le thème
			clair ou sombre et le style de l'accueil sont gardés dans votre navigateur, pas sur le site, comme les
			lieux suivis sans compte sur la page « Autour de moi »&nbsp;: ils ne sont pas envoyés au site (sauf si
			vous demandez, sur « Mes lieux », à les ajouter à votre compte), et effacer les données du site dans le
			navigateur les efface. Pour un lieu que vous suivez, le navigateur, ou l'appli, garde aussi, une dizaine
			de jours, la température annoncée pour le lendemain (à environ 5 km près), pour la comparer à la
			mesure&nbsp;: elle n'est pas envoyée au site non plus. Pendant une connexion avec Google, un troisième
			cookie,
			<code>vigie-google</code>, garde 10 minutes de quoi vérifier le retour de Google&nbsp;; il est effacé au
			retour. Sur un écran que vous reliez à votre page, un quatrième, <code>vigie-tv-pair</code>, garde 15
			minutes au plus de quoi reconnaître le code affiché.
		</p>
		<h2>Vos droits</h2>
		<p>
			Depuis <a href="/account">votre compte</a>, vous pouvez télécharger l'essentiel de ce que le site garde
			sur vous et supprimer le compte&nbsp;: la suppression efface tout de suite le compte, son adresse e-mail
			et le lien avec Google, ses passkeys, ses sessions, ses zones, ses lieux et ses pages, ses trajets, ses
			appareils et ses alertes, et les sauvegardes de chaque jour l'oublient sous 7 jours. Vous pouvez aussi
			saisir la CNIL (<a href="https://www.cnil.fr">cnil.fr</a>).
		</p>
		<h2 id="delete-account">Supprimer votre compte Vigie</h2>
		<p>
			Ceci vaut pour le site et pour l'appli Android Vigie, publiés par Axel Duviella&nbsp;: le compte est le
			même.
		</p>
		<ol>
			<li>
				<a href="/login">Connectez-vous</a> sur le site, dans n'importe quel navigateur, avec votre adresse e-mail
				(un code), votre compte Google ou une passkey.
			</li>
			<li>Ouvrez <a href="/account">votre compte</a> et allez tout en bas, à « Supprimer le compte ».</li>
			<li>Cochez « Je veux supprimer mon compte », puis touchez « Supprimer le compte ».</li>
		</ol>
		<p>
			Tout ce qui est attaché au compte est effacé tout de suite, et des sauvegardes de chaque jour sous 7
			jours (une copie faite à part peut durer plus&nbsp;: voir « Combien de temps »). Restent, hors du
			site&nbsp;: la trace de l'envoi des codes chez Brevo, un mois&nbsp;; chez Google, si l'appli en a
			envoyé, les rapports de plantage, 90 jours avant que leur effacement commence, et, pour une version
			antérieure à la 51, les ouvertures de l'appli&nbsp;; chez Google encore, si vous avez accepté ces
			rapports ou si l'appli s'est enregistrée pour les notifications, l'identifiant d'installation et
			l'adresse de notification&nbsp;; rien de cela ne dit de quel compte il vient&nbsp;; et ce que l'appli
			garde dans votre téléphone et dans sa sauvegarde Android, que vous effacez vous-même. Les cloches, les
			alertes et les trajets que l'appli a enregistrés sans compte restent&nbsp;: éteignez-les ou
			supprimez-les dans l'appli. Si vous la désinstallez sans le faire, ils s'effacent 60 jours au plus après
			son dernier passage. Si vous ne pouvez plus vous connecter, écrivez à <a href="mailto:{CONTACT}"
				>{CONTACT}</a
			>.
		</p>
		<h2>Où</h2>
		<p>
			Sur le serveur du site, loué à Oracle dans sa région cloud de Marseille, en France, dans l'Union
			européenne. Une copie chiffrée de la base va aussi chaque jour sur Google Drive. Les notifications, les
			rapports de plantage et les codes par e-mail passent par les services cités plus haut.
		</p>
	{:else}
		<p>
			Without an account, Vigie keeps nothing about you (see <a href="/about">About</a>), unless you ask for
			an alert (the bell of a place, a slot, snow…) or keep a regular route in the Android app: see
			<a href="#app">below</a>. Old IP addresses also remain: the next paragraph says which. This page says
			what the site keeps about the people who have an account. An account is made with your e-mail address (a
			code sent to it) or your Google account, or by invitation. To delete it:
			<a href="#delete-account">how to</a>.
		</p>
		<p>
			<b>Your IP address</b>: against abuse, the server counts the requests of each address, over a day at
			most. That count stays in its memory: it is not saved, and goes away with later visits or at a restart.
			The Vigie API also counts how many addresses read it each day, from a fingerprint whose key is forgotten
			every night: only numbers are kept, by kind of software. Until 25 December 2026, visitors' IP addresses
			were also kept in the server's log and measurements. None is added any more; they go away by themselves,
			by early June 2027 at the latest.
		</p>
		<h2>What is kept</h2>
		<ul>
			<li>
				<b>Your account</b>: a name you can change (at first what comes before the @ of your address, or the
				one you chose), the language of the site, the units you chose (temperature, wind, heights), the date
				it was created and the date it was last used.
			</li>
			<li>
				<b>Your e-mail address</b>: the one you sign in with, and the date it was checked. It is used to sign
				you in and to find your account again; the site writes to it for nothing else.
			</li>
			<li>
				<b>A code sent by e-mail</b>: the address, a fingerprint of the code (not the code), the language of
				the message, the number of tries and its dates.
			</li>
			<li>
				<b>Your Google account</b>, if you sign in with it: the number Google gives it and the address Google
				gave the last time. The site asks Google for nothing else (no name, no picture, no contacts) and puts
				no script of Google's on its pages.
			</li>
			<li>
				<b>Your passkeys</b>: for each, its identifier, its public key, a use counter, whether it is synced
				across your devices, and the dates it was created and last used. The secret part stays on your device;
				the site never sees it.
			</li>
			<li>
				<b>Your sessions</b>: a fingerprint (SHA-256) of the sign-in token of each device, whether it is a
				browser or the Android app, for the app the brand and model of the phone, and the dates it was
				created, was last used and ends. The token itself is only in your browser's cookie, or in the app.
			</li>
			<li>
				<b>Your zones</b>: their name, their shape (a point and a radius, the corners of a drawn zone, kept to
				about a kilometre, a country or an official area), their rules (level, kinds of alert) and, if you
				choose one, their profile (the order of the cards of "Near me"). A point may be your home: it only
				serves your alerts and shows this place on "Near me" when you are signed in, and goes with the zone or
				the account.
			</li>
			<li>
				<b>Your regular routes</b>: if you save a route for pre-departure alerts, the site keeps its name,
				profile (car, bike, foot), the stops, the simplified line, points along it for the weather (only the
				rounded cells of the weather grid are sent to the Vigie API), your schedules and thresholds, and the
				alert occurrences of the last 30 days. Every saved route stays strictly private (<code
					>is_private = true</code
				>, never shown on any public page). When you search an address or paste a Google Maps link in "Route"
				mode, the request goes over <code>POST</code>
				through the server without logging the URL or address. If the link does not hold the route itself (a short
				link), the server opens it at Google, which sees that link, but neither your IP address nor who asks. The
				stops are kept at the exact place you give, with their name or address, not rounded as your places are:
				a start may be your home. To find an address or compute a route, the server sends the IGN (Géoplateforme)
				the address or the stops, and points of the line for the altitude, without saying who asks; it keeps the
				answer in memory only, until it restarts at the latest.
			</li>
			<li>
				<b>Your places and your page</b>: the places "My page" keeps for you (a name, a point rounded to about
				a kilometre, a radius and, if you choose one, a profile) and the page itself (its title and its
				blocks: a card, a place, a size). The first time you open it, your circle zones are taken up as
				places; your zones and their alerts do not change. Your home, if you give it, is kept only to about a
				kilometre, never with an address, and is shown to nobody. The position of your browser is asked for
				only when you press "Locate me", and only serves to choose the point you save. Your places and your
				page are visible to you only, unless you make a private link for a screen (television, tablet):
				whoever holds that link sees the places the page shows, except the one you saved as your home. Another
				place set where you live does show. The site keeps a fingerprint of the link, the name you give it and
				its dates (made, last opened, revoked). All of it goes with the account.
			</li>
			<li>
				<b>Your devices that receive the notifications</b>: for a browser, the address its notification
				service gave it and the keys that encrypt the messages for it; for the Android app, its Firebase Cloud
				Messaging token and, if you linked it to the account by a code, a fingerprint (SHA-256) of the secret
				it was given (the secret stays in the app). For each, the dates it was added and last sent to, and the
				number of failed sendings in a row. The device's time zone and your choice of quiet hours, so as not
				to wake you up. The code that links the app lives 15 minutes at most: its fingerprint, the app's token
				and its secret encrypted with the code, erased as soon as the app has picked up its secret.
			</li>
			<li>
				<b>The alerts of your zones</b>: for each alert that fell in one of your zones, its title, its level,
				the zone, the date, and whether it was sent to you.
			</li>
			<li>
				<b>Rain soon</b>, if one of your zones has it (an alert Vigie computes, not an official warning): the
				lead time wanted, the last reading (its status and time), the start of the dry spell, and for each
				shower told its start, its source, the reading time, the highest rate and whether it was sent to you.
			</li>
			<li>
				<b>Your invitation</b>: a fingerprint of the code, the note of the person who invited you (for example
				who it was for) and its dates.
			</li>
			<li>
				<b>Your recovery codes</b>: if you make some, a fingerprint (SHA-256) of each, the date they were made
				and the date each was used. The codes themselves are shown to you once; the site cannot read them
				back.
			</li>
			<li>
				<b>Your subscription</b>: if there is one (days or months given, or a code used; no payment is open),
				its plan, status, origin, dates (start, due date, end) and the history of its changes.
			</li>
		</ul>
		<p>
			No password, no IP address in the database. No data is sold, or used for advertising, and your account's
			data is not used for any audience measurement. It only goes to the services named on this page, for what
			is said there.
		</p>
		<p>
			A code leaves through Brevo, the site's e-mail sending service, which sees your address, the message and
			the time. Brevo keeps the record of the sending (address, subject, time) for a month, not the body of
			the message; it adds an invisible image that tells it whether and when it was opened, and may give it
			your IP address. It hosts this data in France and Belgium; companies that work for it, in the United
			States and India, may have access to it, under the European Commission's standard clauses. If you sign
			in with Google, Google knows you sign in to Vigie, as for any site where one signs in with Google.
		</p>
		<h2>Why</h2>
		<p>
			To recognise you when you sign in, to keep what you set in your account, and to send you the alerts of
			your zones if you asked for them. It is the service you ask for by creating the account (legal basis:
			providing that service).
		</p>
		<h2>Notifications</h2>
		<p>
			A notification goes through the notification service of your browser (Google's for Chrome and Android,
			Mozilla's for Firefox, Apple's for Safari, Microsoft's for Edge on Windows). It is encrypted for your
			device: that service reads neither the alert nor your zones; it sees that a message goes to this device,
			and when. These services may be outside the European Union. You can stop the notifications of a device
			from your account, or in the browser's settings.
		</p>
		<p>
			In the Android app, a notification goes through Google (Firebase Cloud Messaging), as for any Android
			app, and it is <b>not</b> encrypted for your device: Google sees its title (the level and title of the alert)
			and its text (the names of your zones and routes). Choose zone names that say nothing about you if that bothers
			you. Turning one on, saving a route without an account or signing in to your account in the app (if Android
			lets it send notifications) registers an installation identifier and a notification address at Google, whatever
			you chose for the crash reports. Google keeps this identifier until we ask for its erasing, and may process
			this data outside the European Union. You can stop the app's notifications from your account or in Android's
			settings.
		</p>
		<p>
			If the Android app crashes or freezes and you accepted crash reports, a report goes to Google (Firebase
			Crashlytics). It holds, among others, the time, the error (its message and the place in the code where
			the app stopped), the phone's make and model, whether it is rooted, its Android version, its memory, its
			storage, its battery, its language and country, its time offset, the kind of network and the operator's
			code, the app's version and identifiers drawn at random. Vigie puts none of your places, your position
			or your account in it. It only serves to fix the app; Google keeps it 90 days, then starts erasing it.
			With your agreement, the app also reads this tool's settings at Google now and then, giving the phone's
			model, its Android version, the app's, where the app was installed from and an identifier drawn at
			random, and registers there the installation identifier named above. Google may process this data
			outside the European Union.
		</p>
		<p>
			The app asks for this agreement before anything is sent (legal basis: your consent). If you refuse, or
			do not answer, nothing leaves and the app works the same. You can change your mind at any time in its
			settings, under "Account and privacy" ("Privacy" before version 54): a no takes effect at once, only a
			sending already on its way can still arrive. It does not erase what Google already received. Versions of
			the app published since 6 December 2026 and older than 51 send these reports without asking, and also
			tell Google each time the app is opened: update the app to choose.
		</p>
		<h2 id="app">The Android app without an account</h2>
		<p>
			In the app, the bell of a place asks for the alerts of that place without an account. While a bell is
			on, the site keeps for your phone: its Firebase Cloud Messaging token; a fingerprint (SHA-256) of the
			secret the app was given (the secret itself stays in the app); for each place with a bell, its name, its
			point rounded to about a kilometre, a radius and the lowest level wanted; the language, the time zone
			and the choice of quiet hours; the dates it was added, last seen from the app and last sent to, and the
			number of failed sendings in a row; the alerts that fell in these places, 30 days. Nothing that says who
			you are: no name, no account, no IP address. The notifications go through Google as above, with the
			names of your places and routes. For an alert on a place, Google also receives the point of the first
			place concerned, rounded to about a kilometre: it mostly serves to open the app on that place when you
			touch the notification. If that place is « Ici », it is the last rounded position of your phone the site
			knows.
		</p>
		<p>
			The app's place « Ici » follows the phone: its approximate position is read again when the app opens,
			then every five minutes while it stays on screen and when you refresh the page, never in the background.
			To read the weather of that point and the name of the nearest town, it leaves the phone only rounded to
			about a kilometre, as for a place searched by its name. If you start a route from « Ici », the
			approximate position Android gives leaves as it is, as the other stops do, and stays with the route if
			you save it. If « Ici » has a bell, the point kept for it follows the phone the same way, and the point
			it left is erased. The notifications sent for it are erased after a day. The alerts in force there, with
			the name of their area, are kept until a day after their end, so that you are not told them again.
		</p>
		<p>
			If you ask for rain soon on a place, the site also keeps, for that place, the lead time wanted and its
			last reading, and the showers told, 30 days. It holds only for a place saved with its point: it never
			follows the phone, and a place whose point changes loses it. Its notification goes through Google as the
			others do: its title and text say the name of the place and the time of the rain.
		</p>
		<p>
			If you ask to be told of a good slot at a spot or of fresh snow at a ski area, the site keeps the spot
			or the area (its name and its point, not yours), the activity and the times chosen or the snow wanted,
			its last reading, and what it told, 30 days.
		</p>
		<p>
			If you ask for strong gusts or hail possible on a place, the site also keeps, for that place, the gust
			threshold wanted, its last reading, and the episodes told, 30 days. As the rain soon, they hold only for
			a place saved with its point.
		</p>
		<p>
			If you ask for the aurora visible on a place, the site also keeps, for that place, the level wanted
			(possible or likely) and whether it may ring at night, its last reading, and the nights told, 30 days.
			As the rain soon, it holds only for a place saved with its point.
		</p>
		<p>
			If you save a regular route in the app without an account, that private route (<code
				>is_private = true</code
			>), its required waypoints, its schedules, and its alert occurrences of the last 30 days are linked to
			your device's secret. They are deleted on cascade if you delete the route, remove the device, or after
			60 days of inactivity from the app, and can be merged into your account when you sign in.
		</p>
		<p>
			Turning every bell and the other alerts off erases all this at once, unless you have a regular route:
			the places are erased, but the phone stays known for that route. Otherwise the phone is forgotten with
			its places when Google says the app is no longer there, or after 60 days without a sign from the app.
		</p>
		<p>
			To draw the map, the app asks OpenFreeMap and the IGN for images directly, and when you give it a short
			Google Maps link, it opens it at Google. These services then see the phone's IP address and what is
			asked.
		</p>
		<p>
			If Android's backup is on for your phone, the app's settings, places and routes are part of it, in your
			own Google account. The sign-in to the Vigie account and the secret of the alerts are not.
		</p>
		<p>
			The photo you choose for a place stays on your phone: Android gives the app that one only, the app keeps
			a smaller copy of it without its position or its date, and sends it nowhere. It is not part of Android's
			backup, and the app erases it once you have changed it or removed the place, when it is next opened at
			the latest.
		</p>
		<p id="count">
			Once a day, the app and its widgets each say hello to the site with three things only: "Android", the
			app's version, and "app" or "widget". The site adds one to that day's count and keeps nothing else: no
			token, no secret, no IP address, nothing that tells one phone from another. The count says how many
			phones opened Vigie that day, not which ones; it is kept as long as the site runs. Against abuse, the
			hellos of each IP address are counted in memory, over an hour.
		</p>
		<h2>For how long</h2>
		<ul>
			<li>The account: until you delete it, or two years without any use.</li>
			<li>A session: at most 30 days after its last use in a browser, 90 days in the Android app.</li>
			<li>An invitation: 30 days after it expired.</li>
			<li>A recovery code: until you make new ones, or 30 days after it was used.</li>
			<li>The check of a passkey in progress: 5 minutes.</li>
			<li>Your e-mail address and the link with your Google account: as long as the account.</li>
			<li>A code sent by e-mail: one day (it works for 10 minutes only).</li>
			<li>The subscription and its history: as long as the account.</li>
			<li>
				A device: until you remove it, its browser unsubscribes it, or its notification service says that it
				no longer exists.
			</li>
			<li>The alerts of your zones: 30 days, or as long as the alert is in force.</li>
			<li>The rain soon of a zone: as long as the zone; the showers told: 30 days.</li>
			<li>A slot or fresh snow: as long as you keep it; what it told: 30 days.</li>
			<li>The gusts or the hail of a place: as long as the place; what it told: 30 days.</li>
			<li>The aurora of a place: as long as the place; what it told: 30 days.</li>
			<li>
				Your regular routes and schedules: as long as you keep them (erased on account deletion or after 60
				days of inactivity on an unsigned device); alert occurrences: 30 days.
			</li>
			<li>
				The daily backups of the database: 7 days at most. A deleted account is gone from them within that
				time. An encrypted copy is also sent to Google Drive every day and erased within the same time; Google
				cannot read it.
			</li>
			<li>
				A copy of the database made apart, before an update or a change of server: it may be kept longer, and
				an account deleted since may remain in it.
			</li>
		</ul>
		<h2>Cookies</h2>
		<p>
			Two cookies, both needed: <code>vigie-session</code> (your sign-in, 30 days, not readable by the page's
			scripts) and <code>vigie-lang</code> (the language you chose, one year). The light or dark theme and the
			style of the home page are kept in your browser, not on the site, and so are the places you follow
			without an account on the "Near me" page: they are not sent to the site (unless you ask, on "My places",
			to add them to your account), and clearing the site's data in the browser clears them. For a place you
			follow, the browser, or the app, also keeps, for some ten days, the temperature announced for the next
			day (to about 5 km), to set it against the measure: it is not sent to the site either. During a sign-in
			with Google, a third cookie,
			<code>vigie-google</code>, keeps for 10 minutes what checks Google's answer; it is erased on the way
			back. On a screen you pair with your page, a fourth, <code>vigie-tv-pair</code>, keeps for 15 minutes at
			most what recognises the code shown.
		</p>
		<h2>Your rights</h2>
		<p>
			From <a href="/account">your account</a>, you can download most of what the site keeps about you and
			delete the account: deleting erases the account, its e-mail address and the link with Google, its
			passkeys, its sessions, its zones, its places and pages, its routes, its devices and its alerts at once,
			and the daily backups forget it within 7 days. You can also complain to the French data protection
			authority, the CNIL (<a href="https://www.cnil.fr">cnil.fr</a>).
		</p>
		<h2 id="delete-account">Delete your Vigie account</h2>
		<p>
			This holds for the site and for the Android app Vigie, published by Axel Duviella: the account is the
			same.
		</p>
		<ol>
			<li>
				<a href="/login">Sign in</a> on the site, in any browser, with your e-mail address (a code), your Google
				account or a passkey.
			</li>
			<li>Open <a href="/account">your account</a> and go to the very bottom, to "Delete the account".</li>
			<li>Tick "I want to delete my account", then press "Delete the account".</li>
		</ol>
		<p>
			Everything attached to the account is erased at once, and from the daily backups within 7 days (a copy
			made apart may last longer: see "For how long"). What remains is outside the site: the record of the
			codes sent, at Brevo, for a month; at Google, if the app sent any, the crash reports, for 90 days before
			their erasing starts, and, for a version older than 51, the openings of the app; at Google again, if you
			accepted these reports or if the app registered for the notifications, the installation identifier and
			the notification address; none of this says which account it comes from; and what the app keeps on your
			phone and in its Android backup, which you erase yourself. The bells, alerts and routes the app saved
			without an account stay: turn them off or delete them in the app. If you uninstall it without doing so,
			they are erased 60 days at most after its last sign. If you can no longer sign in, write to <a
				href="mailto:{CONTACT}">{CONTACT}</a
			>.
		</p>
		<h2>Where</h2>
		<p>
			On the site's server, rented from Oracle in its cloud region of Marseille, France, in the European
			Union. An encrypted copy of the database also goes to Google Drive every day. The notifications, the
			crash reports and the codes by e-mail go through the services named above.
		</p>
	{/if}
</div>

<style>
	ol {
		margin: 0;
	}
	/* The address of this section is given outside the site: its title must not land under the header, whose height is only
	   known once the page has run. */
	#delete-account {
		scroll-margin-top: 7rem;
	}
</style>
