<script lang="ts">
	// The home face: the Home Assistant card of vigie-api (`<vigie-card>`, loaded from `static/ha-card/`), drawn as in Home
	// Assistant with its home and Day pages: its own bar of pages, a swipe or its rain tile to go from one to the other, and
	// back home after a minute untouched, as in Home Assistant. The page plays the part of Home Assistant (`fakeHass`): the card
	// asks its data with `callWS` and gets the latest the page read. When they change, the page sets the same configuration again, which is how a
	// Lovelace card is told to read again (`setConfig` asks for the data when it already has `hass`).
	import { onMount } from 'svelte';
	import type { HomeStyle } from '../../homeStyle.svelte';
	import { type Lang, inLang } from '../../i18n';
	import { HA_CARD_URL } from '../haCard';
	import { fakeHass, type CardData } from '../homeCard';

	type Card = HTMLElement & { setConfig(config: object): void; hass: unknown };

	let {
		name,
		lang,
		dark,
		data,
		style = 'sky'
	}: {
		name: string;
		lang: Lang;
		dark: boolean;
		data: CardData | null;
		/** The style of its hours and its days: the one chosen for the home page of the site, on the card of a town. */
		style?: HomeStyle;
	} = $props();

	let host: HTMLDivElement;
	let card = $state<Card | null>(null);
	// The card is as high as its own page (824 px for its longest ones), whatever the page it is in: when the page is lower, as
	// the flyout of the Windows app is (760 px), the card is drawn smaller, to the page's height, never larger.
	let hostHeight = $state(0);
	let cardHeight = $state(0);
	const scale = $derived(hostHeight > 0 && cardHeight > hostHeight ? hostHeight / cardHeight : 1);
	let failed = $state(false);
	// The hours and the days in the drawn sky (`sky`) unless told otherwise: there the sun and the moon are drawn at their real height, as in Home Assistant.
	const config = $derived({
		pages: ['home', 'details'],
		name,
		spot: 'none',
		idle: 'return',
		hours_style: style,
		days_style: style
	});

	onMount(() => {
		let gone = false;
		let heightWatch: ResizeObserver | undefined;
		import(/* @vite-ignore */ HA_CARD_URL)
			.then(() => customElements.whenDefined('vigie-card'))
			.then(() => {
				if (gone) return;
				const el = document.createElement('vigie-card') as Card;
				el.setConfig(config);
				host.append(el);
				card = el;
				// Its height as laid out, which a scale does not change.
				heightWatch = new ResizeObserver(() => (cardHeight = el.offsetHeight));
				heightWatch.observe(el);
			})
			.catch(() => (failed = true));
		return () => {
			gone = true;
			heightWatch?.disconnect();
			card?.remove();
		};
	});

	// Its language and its colours; `hass` first set, it reads its data.
	$effect(() => {
		if (card) card.hass = fakeHass(lang, dark, () => data);
	});
	// Smaller than its own height: the card is scaled from its top left corner and given the width that scales back to the page's.
	$effect(() => {
		if (!card) return;
		card.style.display = 'block';
		card.style.transformOrigin = '0 0';
		card.style.transform = scale < 1 ? `scale(${scale})` : '';
		card.style.width = scale < 1 ? `${100 / scale}%` : '';
	});
	// New data, or another name: read again.
	$effect(() => {
		void data;
		if (card) card.setConfig(config);
	});
</script>

<div class="host" class:dark bind:this={host} bind:clientHeight={hostHeight} data-card={card ? 'yes' : 'no'}>
	{#if failed}
		<p class="failed">
			{inLang(lang, { fr: 'La carte ne s’est pas chargée.', en: 'The card did not load.' })}
		</p>
	{/if}
</div>

<style>
	/* Home Assistant's surroundings of a card: its font of 14 px with lines of 1.6 (measured in Home Assistant, the card is
	   drawn for them), and the background of the card, which the card also uses inside its curves. No font is downloaded:
	   Roboto where it is installed, the system's otherwise (Segoe UI on Windows). */
	.host {
		--ha-card-background: #ffffff;
		height: 100%;
		background: var(--ha-card-background);
		font-family: Roboto, 'Segoe UI', system-ui, sans-serif;
		font-size: 14px;
		line-height: 1.6;
		overflow: hidden;
	}
	.host.dark {
		--ha-card-background: #19232e;
	}
	.failed {
		margin: 24px 16px;
		color: #a3b1c0;
	}
</style>
