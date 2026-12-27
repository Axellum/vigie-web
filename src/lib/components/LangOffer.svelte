<script lang="ts">
	// On a first visit, a browser that reads one of the languages translated for the site is offered it, in its own words, over a
	// page that is in English or in French: never imposed. Either answer is the choice, kept in the cookie of the language
	// (`?lang=xx` sets it for a yes), and the offer does not come back.
	import { onMount } from 'svelte';
	import { asLang, offeredLang, type Lang, type OtherLang } from '#lib/i18n.js';
	import { LANG_COOKIE, LANG_COOKIE_S } from '#lib/langCookieName.js';
	import { langHref } from '#lib/langHref.js';
	import { currentAddress } from '#lib/address.js';

	let { lang }: { lang: Lang } = $props();
	// Said before the dictionary of that language is there: the few words of the offer are here.
	const WORDS: Record<OtherLang, { said: string; yes: string; no: string }> = {
		de: {
			said: 'Vigie gibt es auch auf Deutsch, mit KI übersetzt.',
			yes: 'Auf Deutsch lesen',
			no: 'Nein, danke'
		},
		es: {
			said: 'Vigie también está en español, traducido con IA.',
			yes: 'Leer en español',
			no: 'No, gracias'
		},
		it: { said: 'Vigie è anche in italiano, tradotto con l’IA.', yes: 'Leggi in italiano', no: 'No, grazie' },
		nl: {
			said: 'Vigie is er ook in het Nederlands, vertaald met AI.',
			yes: 'In het Nederlands lezen',
			no: 'Nee, bedankt'
		}
	};
	let offered = $state<OtherLang | null>(null);

	const chosen = () => document.cookie.split('; ').some((c) => c.startsWith(`${LANG_COOKIE}=`));
	onMount(() => {
		// Without a cookie to keep the answer, it would come back on each page.
		if (!navigator.cookieEnabled || chosen() || asLang(new URL(location.href).searchParams.get('lang')))
			return;
		offered = offeredLang(navigator.languages ?? [navigator.language]);
	});
	function decline() {
		const secure = location.protocol === 'https:' ? '; secure' : '';
		document.cookie = `${LANG_COOKIE}=${lang}; path=/; max-age=${LANG_COOKIE_S}; samesite=lax${secure}`;
		offered = null;
	}
</script>

{#if offered && offered !== lang}
	{@const words = WORDS[offered]}
	<div class="offer" lang={offered} role="region" aria-label={words.said} data-testid="lang-offer">
		<p>{words.said}</p>
		<div class="answers">
			<a
				class="yes"
				href={langHref(currentAddress(), offered)}
				hreflang={offered}
				rel="nofollow"
				data-sveltekit-reload>{words.yes}</a
			>
			<button type="button" onclick={decline}>{words.no}</button>
		</div>
	</div>
{/if}

<style>
	.offer {
		position: absolute;
		left: 0;
		right: 0;
		bottom: 100%;
		width: fit-content;
		max-width: min(440px, calc(100% - 16px));
		margin-inline: auto;
		padding: 12px 16px;
		border-radius: var(--island-radius);
		background: var(--island-bg-strong);
		border: 1px solid var(--island-border-outer);
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
		font-size: 14.5px;
	}
	p {
		margin: 0 0 10px;
	}
	.answers {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
	}
	.answers > * {
		min-height: 42px;
		padding: 0 16px;
		display: inline-flex;
		align-items: center;
		border-radius: 999px;
		font: inherit;
		font-weight: 600;
		cursor: pointer;
	}
	.yes {
		background: var(--island-accent);
		color: var(--island-accent-ink);
		text-decoration: none;
	}
	button {
		background: none;
		border: 1px solid var(--island-border-outer);
		color: var(--island-ink);
	}
</style>
