<script lang="ts">
	import Seo from '#lib/components/Seo.svelte';
	import { isTranslated, translator } from '#lib/i18n.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));
	// The public contact of the site, also on its Google Play page.
	const CONTACT = 'vigie@auxfilsdesidees.fr'; // vie-privee-ok
</script>

<Seo title={tr('about.title')} description={tr('about.description')} />

<div class="page prose" lang={isTranslated(lang) ? 'en' : lang}>
	<h1 {lang}>{tr('about.title')}</h1>
	{#if isTranslated(lang)}<p class="note" {lang}>{tr('langs.englishPage')}</p>{/if}
	<!-- The one place where the site says what its forecasts are not for (rule 3 of AGENTS.md); every page links to it. -->
	<section id="conditions" class="conditions" aria-labelledby="conditions-title" data-testid="conditions">
		{#if lang === 'fr'}
			<h2 id="conditions-title">Conditions d'utilisation</h2>
			<p>
				Vigie est un projet personnel, pas un service officiel, et sans garantie. Ses prévisions, ses alertes
				et ses notes sont calculées&nbsp;: elles peuvent se tromper, arriver en retard ou manquer.
			</p>
			<p>
				Elles ne remplacent ni les <a href="https://vigilance.meteofrance.fr/" rel="noopener"
					>vigilances officielles</a
				>, ni les consignes des autorités et des sauveteurs, ni le bulletin d'avalanche. Ne vous en servez pas
				pour naviguer.
			</p>
			<p><strong>En cas de danger, appelez le <a href="tel:112">112</a>.</strong></p>
		{:else}
			<h2 id="conditions-title">Terms of use</h2>
			<p>
				Vigie is a personal project, not an official service, and comes with no guarantee. Its forecasts,
				alerts and ratings are computed: they can be wrong, late or missing.
			</p>
			<p>
				They replace neither the <a href="https://vigilance.meteofrance.fr/en" rel="noopener"
					>official warnings</a
				>, nor the instructions of the authorities and the lifeguards, nor the avalanche bulletin. Do not use
				them for navigation.
			</p>
			<p><strong>In danger, call <a href="tel:112">112</a>.</strong></p>
		{/if}
	</section>
	{#if lang === 'fr'}
		<p>
			Vigie est un projet personnel, non commercial, fait avec l'aide de l'IA et partagé au cas où il
			servirait à quelqu'un. Il montre sur des cartes les catastrophes naturelles du monde et les vigilances
			météo officielles que l'<a href="https://github.com/Axellum/vigie-api">API Vigie</a> rassemble à partir de
			sources publiques.
		</p>
		<h2>L'appli Android en test</h2>
		<p>
			Vigie existe aussi en appli Android, en test fermé sur Google Play avant sa sortie. Pour
			l'essayer&nbsp;: rejoignez le groupe des testeurs avec le compte Google de votre téléphone, acceptez le
			test, puis installez l'appli et gardez-la 14 jours. <a href="/testers">Devenir testeur</a>
		</p>
		<h2>Les textes officiels</h2>
		<p>
			Les textes des vigilances sont affichés tels que l'émetteur les a écrits, dans sa langue, sans
			traduction ni résumé. Le niveau et le phénomène affichés par Vigie sont dérivés de ceux de la
			source&nbsp;; le niveau d'origine est donné sur chaque fiche.
		</p>
		<h2>Le code source</h2>
		<p>
			Le code de Vigie est libre, sous licence GNU Affero GPL (version 3 ou suivante)&nbsp;:
			<a href="https://github.com/Axellum/vigie-web">le site et l'appli</a>,
			<a href="https://github.com/Axellum/vigie-api">l'API</a>,
			<a href="https://github.com/Axellum/vigie-meteo">la météo et le radar</a>. Vous pouvez le lire, le
			modifier et le faire tourner chez vous. Les données gardent les conditions de leurs fournisseurs.
		</p>
		<h2>Vie privée</h2>
		<p>
			Pas d'inscription obligatoire, pas de publicité, pas de mesure d'audience sur le site, aucun script ni
			police d'un tiers. Sans compte, un cookie retient la langue choisie&nbsp;; un écran que vous reliez à
			une page en reçoit un autre, pour 15 minutes au plus. Le thème est gardé dans votre navigateur. Le fond
			de carte est chargé depuis OpenFreeMap, et le relief, la photo aérienne et les plages de la France
			depuis l'IGN&nbsp;: ils reçoivent donc votre adresse IP comme tout site que vous visitez (les calques de
			l'IGN s'éteignent dans la famille « Carte »). L'appli Android, elle, compte seulement combien de
			téléphones l'ouvrent chaque jour, sans savoir lesquels (voir <a href="/privacy#compteur"
				>Confidentialité</a
			>).
		</p>
		{#if data.accounts}
			<p>
				Les comptes ajoutent un cookie de connexion et gardent le peu décrit sur la page <a href="/privacy"
					>Confidentialité</a
				>.
			</p>
		{/if}
		<p>
			Sur la page « Autour de moi », le lieu que vous choisissez reste dans votre navigateur&nbsp;: les
			vigilances et les catastrophes autour de lui y sont calculées. Seuls le nom que vous cherchez et une
			position arrondie à environ 5 km, pour la météo et le nom du lieu, sont envoyés au site&nbsp;; il ne les
			garde pas avec votre adresse IP.
		</p>
		<h2>Mentions légales</h2>
		<p>
			Éditeur&nbsp;: Axel Duviella, particulier, à titre non professionnel (France). Contact&nbsp;:
			<a href="mailto:{CONTACT}">{CONTACT}</a>.
		</p>
		<p>
			Hébergeur&nbsp;: Oracle France SAS, 6 avenue de Messine, 75008 Paris, France, +33 1 57 60 20 20 (<a
				href="https://www.oracle.com/fr/cloud/">oracle.com</a
			>). Le serveur est dans la région Oracle Cloud de Marseille, en France.
		</p>
	{:else}
		<p>
			Vigie is a personal, non-commercial project, made with the help of AI and shared in case it helps
			someone. It shows on maps the world natural hazards and the official weather warnings that the
			<a href="https://github.com/Axellum/vigie-api">Vigie API</a> gathers from public sources.
		</p>
		<h2>The Android app in testing</h2>
		<p>
			Vigie also exists as an Android app, in closed testing on Google Play before its release. To try it:
			join the testers' group with your phone's Google account, accept the test, then install the app and keep
			it for 14 days. <a href="/testers">Become a tester</a>
		</p>
		<h2>The official texts</h2>
		<p>
			The texts of the warnings are shown as the issuer wrote them, in the issuer's language, with no
			translation and no summary. The level and phenomenon Vigie shows are derived from the source's; the
			original level is given on each page.
		</p>
		<h2>The source code</h2>
		<p>
			The code of Vigie is free software, under the GNU Affero GPL (version 3 or later):
			<a href="https://github.com/Axellum/vigie-web">the site and the app</a>,
			<a href="https://github.com/Axellum/vigie-api">the API</a>,
			<a href="https://github.com/Axellum/vigie-meteo">the weather and the radar</a>. You can read it, change
			it and run it at home. The data stays under the terms of its providers.
		</p>
		<h2>Privacy</h2>
		<p>
			No sign-up needed, no advertising, no audience measurement on the site, no third-party script or font.
			Without an account, a cookie keeps the language you chose; a screen you pair with a page gets another
			one, for 15 minutes at most. The theme is kept in your browser. The base map is loaded from OpenFreeMap,
			and the relief, aerial photo and beaches of France from the IGN: they therefore receive your IP address
			like any site you visit (the IGN's layers can be turned off in the "Map" family). The Android app only
			counts how many phones open it each day, without knowing which (see
			<a href="/privacy#count">Privacy</a>).
		</p>
		{#if data.accounts}
			<p>
				Accounts add a sign-in cookie and keep the little described on the
				<a href="/privacy">Privacy</a> page.
			</p>
		{/if}
		<p>
			On the "Near me" page, the place you choose stays in your browser: the warnings and hazards around it
			are worked out there. Only the name you search and a position rounded to about 5 km, for the weather and
			the name of the place, are sent to the site; it does not keep them with your IP address.
		</p>
		<h2>Legal notice</h2>
		<p>
			Publisher: Axel Duviella, a private individual, non-commercial (France). Contact:
			<a href="mailto:{CONTACT}">{CONTACT}</a>.
		</p>
		<p>
			Host: Oracle France SAS, 6 avenue de Messine, 75008 Paris, France, +33 1 57 60 20 20 (<a
				href="https://www.oracle.com/cloud/">oracle.com</a
			>). The server is in the Oracle Cloud region of Marseille, France.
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
	.conditions {
		display: flex;
		flex-direction: column;
		gap: 8px;
		padding: 16px 18px;
		border: 1px solid var(--line);
		border-left: 4px solid var(--accent);
		border-radius: var(--radius);
		background: var(--surface);
		max-width: 68ch;
		/* Reached by its link: the page stays at its head, clear of the sticky top whatever its height. */
		scroll-margin-top: 260px;
	}
	.conditions h2 {
		margin-top: 0;
	}
	.prose p {
		max-width: 68ch;
	}
</style>
