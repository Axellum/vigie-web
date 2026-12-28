<script lang="ts">
	// The hours and the days of the home page drawn by the Home Assistant card (`<vigie-card>`, `static/ha-card/`) in the style chosen
	// in the menu ($lib/homeStyle). The card is taken as it is: the page plays the part of Home Assistant (`fakeHass`), as the widget
	// page and the card of a town do, and leaves out its clock and its frame. A touch, a click or Enter on an hour, a day or a title
	// opens the site's page of the day instead of the card's own. The card's code is asked for here only: a visitor who chose no style
	// never downloads it. When the card or its data do not come, `onfail`: the page shows its own blocks. While they are slow to come, or in
	// a tab not seen yet, where the card does not draw, `late`: its own blocks too, until the strips are drawn. One place each: the page
	// makes another for another place.
	import { onMount } from 'svelte';
	import { askEarly, fetchEarly } from '#lib/earlyFetch.js';
	import type { HomeStyle } from '#lib/homeStyle.svelte.js';
	import { STRIPS_CSS, STRIPS_HEIGHT, stripsConfig } from '#lib/homeStrips.js';
	import type { Lang } from '#lib/i18n.js';
	import { HA_CARD_URL } from '#lib/widget/haCard.js';
	import { cardData, fakeHass, type CardAnswer, type CardData } from '#lib/widget/homeCard.js';

	type Card = HTMLElement & {
		setConfig(config: object): void;
		hass: unknown;
		_openDay(key: string | null): void;
	};

	let {
		style,
		lang,
		dark,
		name,
		label,
		url,
		readAt,
		late = $bindable(false),
		onopen,
		onfail
	}: {
		style: HomeStyle;
		lang: Lang;
		dark: boolean;
		name: string;
		/** What the block is, read aloud. */
		label: string;
		/** Where its weather is read (`stripsUrl`). */
		url: string;
		/** When the page last read its own weather (seconds): the strips are read again after it. */
		readAt: number | null;
		/** The strips are slow to come: the page shows its own blocks meanwhile. */
		late?: boolean;
		/** What is touched, as the card names it (`touchedHref`), and the time of the place in the answer drawn (seconds from UTC). */
		onopen: (key: string | null, offsetS: number) => void;
		onfail: () => void;
	} = $props();

	/** How long the room of the strips stays empty before the page shows its own blocks in it. */
	const LATE_MS = 3000;
	/** Two readings closer than this are one: the page's weather and the strips' are asked together. */
	const SAME_READING_S = 60;

	let host: HTMLElement;
	let card = $state.raw<Card | null>(null);
	let drawn = $state(false);
	let read = $state.raw<{ url: string; at: number; answer: CardAnswer } | null>(null);
	const config = $derived(stripsConfig(style, name, url));
	const data = $derived<CardData | null>(
		read ? cardData({ name, lang, answer: read.answer, warnings: null }) : null
	);

	onMount(() => {
		let gone = false;
		let watch: MutationObserver | undefined;
		import(/* @vite-ignore */ HA_CARD_URL)
			.then(() => customElements.whenDefined('vigie-card'))
			.then(() => {
				if (gone) return;
				const el = document.createElement('vigie-card') as Card;
				// The first configuration makes its shadow root, where the page's style goes.
				el.setConfig(config);
				const root = el.shadowRoot;
				if (!root) throw new Error('the card has no shadow root');
				const sheet = document.createElement('style');
				sheet.textContent = STRIPS_CSS;
				root.append(sheet);
				// Every way the card has to open a day ends here: a click that was no drag, Enter on the column the arrows chose, a title.
				el._openDay = (key) =>
					onopen(key, (read?.answer.point as { utc_offset_s?: number } | null)?.utc_offset_s ?? 0);
				watch = new MutationObserver(() => (drawn = !!root.querySelector('.defil[data-cols]')));
				watch.observe(root, { childList: true, subtree: true });
				host.append(el);
				card = el;
			})
			.catch(() => !gone && onfail());
		return () => {
			gone = true;
			watch?.disconnect();
			card?.remove();
		};
	});

	$effect(() => {
		const from = url;
		const last = read;
		if (last?.url === from && (readAt == null || readAt - last.at < SAME_READING_S)) return;
		let gone = false;
		// Kept for the page, which asks for the same address (`+page.svelte`): one request, whichever of the two comes first.
		askEarly(from);
		fetchEarly(from)
			.then(async (r) => {
				if (!r.ok) throw new Error(String(r.status));
				const answer = (await r.json()) as CardAnswer;
				if (!gone) read = { url: from, at: Math.floor(Date.now() / 1000), answer };
			})
			// A failure of a later reading of the same place keeps what is on show, as the page does.
			.catch(() => !gone && last?.url !== from && onfail());
		return () => (gone = true);
	});

	// Its language and its colours; `hass` first set, it reads its data. Not before they are here: it would say that they do not come.
	$effect(() => {
		if (card && data) card.hass = fakeHass(lang, dark, () => data);
	});
	// New data, or another style: the same configuration set again tells it to read again.
	$effect(() => {
		void data;
		if (card) card.setConfig(config);
	});
	$effect(() => {
		late = false;
		if (drawn) return;
		const slow = setTimeout(() => (late = true), LATE_MS);
		return () => clearTimeout(slow);
	});
</script>

<section
	class="strips"
	aria-label={label}
	aria-busy={!drawn}
	data-testid="home-strips"
	data-style={style}
	data-drawn={drawn ? 'yes' : 'no'}
	style:min-height="{STRIPS_HEIGHT[style]}px"
	bind:this={host}
></section>

<style>
	/* Home Assistant's surroundings of a card, as for the home face (HomeCard.svelte): its font of 14 px with lines of 1.6, the colour
	   the card uses inside its curves. Over the page itself, without the frame of a tile: the strips have theirs. */
	.strips {
		--ha-card-background: var(--bg);
		min-width: 0;
		font-family: Roboto, 'Segoe UI', system-ui, sans-serif;
		font-size: 14px;
		line-height: 1.6;
	}
	.strips :global(vigie-card) {
		display: block;
	}
</style>
