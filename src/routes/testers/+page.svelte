<script lang="ts">
	// How to try the Android app while it is in a closed test on Google Play. The site collects nothing: joining the
	// Google group opens the test, and Google keeps the list.
	import Seo from '#lib/components/Seo.svelte';
	import { isTranslated, translator } from '#lib/i18n.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));

	const GROUP = 'https://groups.google.com/g/vigie-testeurs';
	const OPT_IN = 'https://play.google.com/apps/testing/fr.auxfilsdesidees.vigie';
	const STORE = 'https://play.google.com/store/apps/details?id=fr.auxfilsdesidees.vigie';
</script>

<!-- Read on a computer, the page is easier on the phone: a QR code of /testeurs, shown on wide screens only. -->
{#snippet qr(caption: string)}
	<figure class="qr">
		<img src="/testers-qr.svg" width="180" height="180" alt="" />
		<figcaption>{caption}</figcaption>
	</figure>
{/snippet}

<Seo title={tr('testers.title')} description={tr('testers.description')} />

<div class="page prose" lang={isTranslated(lang) ? 'en' : lang}>
	<h1 {lang}>{tr('testers.title')}</h1>
	{#if isTranslated(lang)}<p class="note" {lang}>{tr('langs.englishPage')}</p>{/if}
	{#if lang === 'fr'}
		<p>
			Vigie a aussi une appli Android&nbsp;: les vigilances météo et mer de vos lieux, les prévisions, des
			widgets et des notifications. Elle est en test fermé sur Google Play&nbsp;: pour la publier, Google
			demande qu'au moins 12 personnes l'essaient pendant 14 jours. Si ça vous tente, voici comment faire.
			Aucune obligation, et vous pouvez arrêter quand vous voulez.
		</p>
		<p class="note">
			Il faut un téléphone Android 7 ou plus récent et un compte Google. Le test est ouvert en France
			(outre-mer compris), en Belgique, en Suisse, au Luxembourg, à Monaco et en Turquie. L'appli est en
			français.
		</p>
		{@render qr(
			"Sur un ordinateur ? Scannez ce code avec l'appareil photo du téléphone pour ouvrir cette page dessus."
		)}
		<ol class="steps">
			<li>
				<h2>Rejoindre le groupe</h2>
				<p>
					Avec le compte Google de votre téléphone, rejoignez le groupe « Vigie testeurs ». Il ne sert qu'à
					ouvrir l'accès au test&nbsp;: personne n'y écrit, et les membres ne se voient pas entre eux.
				</p>
				<p><a class="btn" id="testers-group" href={GROUP}>Rejoindre le groupe</a></p>
			</li>
			<li>
				<h2>Devenir testeur</h2>
				<p>
					Avec le même compte, ouvrez la page du test et touchez « Devenir testeur ». Rejoindre le groupe ne
					suffit pas&nbsp;: sans ce bouton, la fiche de l'appli reste vide pour vous. Si la page ne vous
					reconnaît pas, vérifiez le compte Google avec lequel vous êtes connecté.
				</p>
				<p><a class="btn" id="testers-opt-in" href={OPT_IN}>Devenir testeur</a></p>
			</li>
			<li>
				<h2>Installer l'appli</h2>
				<p>
					Installez Vigie depuis Google Play&nbsp;: l'appli ne se trouve pas encore par la recherche, passez
					par ce lien. Les mises à jour arrivent ensuite toutes seules. Pour que votre essai compte, restez
					inscrit au moins 14 jours.
				</p>
				<p><a class="btn" id="testers-store" href={STORE}>Ouvrir Vigie sur Google Play</a></p>
			</li>
		</ol>
		<h2 id="testers-help">La fiche est vide ou introuvable ?</h2>
		<p>
			Tant que Google ne vous reconnaît pas comme testeur, le lien de l'étape 3 ne montre rien, comme si
			l'appli n'existait pas, et elle n'apparaît pas dans la recherche. Dans l'ordre&nbsp;:
		</p>
		<ul class="help">
			<li>
				Avez-vous touché « Devenir testeur » (étape 2) ? La page doit dire que vous êtes testeur. Ensuite,
				Google peut mettre un moment avant d'ouvrir la fiche.
			</li>
			<li>
				Le compte est-il le même partout ? Le groupe, la page de l'étape 2 et le Google Play du téléphone
				doivent utiliser le même compte Google. Sur un téléphone qui en a plusieurs, changez de compte depuis
				l'icône de profil en haut de Google Play.
			</li>
			<li>
				En dernier recours, videz les données de Google Play (Réglages, Applications, Google Play Store,
				Stockage&nbsp;; les noms varient selon la marque), puis rouvrez le lien. Vos applis ne sont pas
				supprimées.
			</li>
		</ul>
		<h2>Un souci, une idée</h2>
		<p>
			Le bouton « Envoyer des commentaires » de la fiche Google Play, ou un e-mail à
			<a href="mailto:vigie@auxfilsdesidees.fr">vigie@auxfilsdesidees.fr</a>.
		</p>
		<h2>Votre adresse</h2>
		<p>
			Ce site ne recueille aucune adresse&nbsp;: l'inscription se fait chez Google. Comme propriétaire du
			groupe, l'auteur de Vigie voit l'adresse e-mail des membres&nbsp;; elle ne sert qu'à ce test. Pour
			arrêter&nbsp;: quittez le test depuis la page de l'étape 2, quittez le groupe, puis désinstallez l'appli
			si vous le souhaitez.
		</p>
	{:else}
		<p>
			Vigie also has an Android app: the weather and sea warnings of your places, forecasts, widgets and
			notifications. It is in a closed test on Google Play: before it can be published, Google asks that at
			least 12 people try it for 14 days. If you feel like it, here is how. No obligation, and you can stop
			whenever you want.
		</p>
		<p class="note">
			You need a phone with Android 7 or later and a Google account. The test is open in France (overseas
			included), Belgium, Switzerland, Luxembourg, Monaco and Türkiye. The app is in French.
		</p>
		{@render qr("On a computer? Scan this code with your phone's camera to open this page on it.")}
		<ol class="steps">
			<li>
				<h2>Join the group</h2>
				<p>
					With your phone's Google account, join the "Vigie testeurs" group. It only opens the test: nobody
					writes in it, and members do not see each other.
				</p>
				<p><a class="btn" id="testers-group" href={GROUP}>Join the group</a></p>
			</li>
			<li>
				<h2>Become a tester</h2>
				<p>
					With the same account, open the test's page and tap "Become a tester". Joining the group is not
					enough: without this button, the app's listing stays empty for you. If the page does not recognise
					you, check which Google account you are signed in with.
				</p>
				<p><a class="btn" id="testers-opt-in" href={OPT_IN}>Become a tester</a></p>
			</li>
			<li>
				<h2>Install the app</h2>
				<p>
					Install Vigie from Google Play: the app cannot be found by searching yet, use this link. Updates
					then arrive on their own. For your test to count, stay signed up for at least 14 days.
				</p>
				<p><a class="btn" id="testers-store" href={STORE}>Open Vigie on Google Play</a></p>
			</li>
		</ol>
		<h2 id="testers-help">The listing is empty or not found?</h2>
		<p>
			As long as Google does not recognise you as a tester, the link of step 3 shows nothing, as if the app
			did not exist, and it does not appear in search. In order:
		</p>
		<ul class="help">
			<li>
				Did you tap "Become a tester" (step 2)? The page must say you are a tester. After that, Google may
				take a while before it opens the listing.
			</li>
			<li>
				Is the account the same everywhere? The group, the page of step 2 and the phone's Google Play must use
				the same Google account. On a phone that has several, switch account from the profile icon at the top
				of Google Play.
			</li>
			<li>
				As a last resort, clear the data of Google Play (Settings, Apps, Google Play Store, Storage; the names
				vary by brand), then open the link again. Your apps are not removed.
			</li>
		</ul>
		<h2>A problem, an idea</h2>
		<p>
			The "Send feedback" button of the Google Play listing, or an e-mail to
			<a href="mailto:vigie@auxfilsdesidees.fr">vigie@auxfilsdesidees.fr</a>.
		</p>
		<h2>Your address</h2>
		<p>
			This site collects no address: you sign up with Google. As the group's owner, Vigie's author sees the
			members' e-mail addresses; they are used for this test only. To stop: leave the test from the page of
			step 2, leave the group, then uninstall the app if you wish.
		</p>
	{/if}
</div>

<style>
	.prose {
		max-width: 760px;
		gap: 14px;
	}
	.prose h2 {
		margin-top: 10px;
	}
	.prose p {
		max-width: 68ch;
	}
	.steps {
		display: grid;
		gap: 14px;
		margin: 0;
		padding-left: 1.4em;
	}
	.steps h2 {
		margin: 0 0 4px;
		font-size: 1.1em;
	}
	.steps p {
		margin: 6px 0;
	}
	.help {
		display: grid;
		gap: 8px;
		margin: 0;
		padding-left: 1.4em;
		max-width: 68ch;
	}
	a.btn {
		display: inline-block;
		text-decoration: none;
	}
	.qr {
		display: flex;
		align-items: center;
		gap: 16px;
		margin: 0;
	}
	.qr img {
		flex: none;
		border-radius: 10px;
		/* White in both themes: a QR code reads badly light on dark. */
		background: #fff;
	}
	.qr figcaption {
		max-width: 32ch;
		color: var(--muted);
	}
	@media (max-width: 760px), (hover: none) {
		.qr {
			display: none;
		}
	}
</style>
