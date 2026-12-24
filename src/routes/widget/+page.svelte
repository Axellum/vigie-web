<script lang="ts">
	import { onMount } from 'svelte';
	import { pointCredits } from '#lib/credits.js';
	import { dateTime } from '#lib/format.js';
	import { snapToGrid } from '#lib/near.js';
	import { creditOf } from '#lib/tv/model.js';
	import CardWidget from '#lib/widget/components/CardWidget.svelte';
	import FriseView from '#lib/widget/components/FriseView.svelte';
	import HomeCard from '#lib/widget/components/HomeCard.svelte';
	import SpotView from '#lib/widget/components/SpotView.svelte';
	import { fit } from '#lib/widget/fit.js';
	import { HA_CARD_URL } from '#lib/widget/haCard.js';
	import { keptOnFailure, PAGE_STALE_MIN_MS } from '#lib/staleCopy.js';
	import { copyAgeMs } from '#lib/swRoutes.js';
	import { cardDrawsHome } from '#lib/widget/cardFit.js';
	import { cardData, cardWarnings, type CardAnswer } from '#lib/widget/homeCard.js';
	import { keepCard, keptWarnings, readKept, warningsTooOld } from '#lib/widget/keptCard.js';
	import { rainView, vigilanceView } from '#lib/widget/model.js';
	import { boardSize, parseWidgetPlace } from '#lib/widget/params.js';
	import { labelOf, postToHost, widgetSummary } from '#lib/widget/summary.js';
	import { PlaceWidget } from '#lib/widget/placeWidget.svelte.js';
	import { widgetText } from '#lib/widget/text.js';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();
	const lang = $derived(data.lang);
	const params = $derived(data.params);
	// In the widgets board the layout follows the height Windows gives, not the size it was asked (params.ts).
	let height = $state(0);
	const size = $derived(params.board && height > 0 ? boardSize(height) : params.size);

	/** Every few minutes the page reads again: a widget stays open for days. */
	const REFRESH_MS = 10 * 60 * 1000;

	// The place is read from the `#` in the browser only: until then (and on the server) the page draws no place.
	let mounted = $state(false);
	let hash = $state('');
	let now = $state(Math.floor(Date.now() / 1000));
	const place = $derived(mounted ? parseWidgetPlace(hash) : null);
	const home = $derived(params.face === 'home');
	// The medium and large widgets of a place are the Home Assistant card's home page (CardWidget), the small one its frise. The
	// card reads its answer first; when it would not draw its home page of France with it (cardDrawsHome), the frise again.
	const wantsCard = $derived(!home && place != null && size !== 'small');
	const usesCard = $derived(home || wantsCard);
	// The faces drawn by the card read the whole answer of the API first (`/data/card.json`): the site keeps its own reading of
	// it too, so that the weather the widget reads for its summary at the same moment costs the API nothing more.
	let answer = $state<{
		key: string;
		status: 'loading' | 'ok' | 'error';
		value?: CardAnswer;
		/** When the browser last read it fresh (ms), not from an old copy of the site. */
		freshAt?: number;
	} | null>(null);
	const cell = $derived(place ? snapToGrid(place) : null);
	const cellKey = $derived(cell ? `${cell.lat},${cell.lon}` : null);
	const answered = $derived(answer != null && answer.key === cellKey && answer.status !== 'loading');
	// Declared before the widget: its effects run in order, and the card's answer must leave first, the weather the widget reads
	// at the same moment (for its summary) then waits for it on the server instead of asking the API again.
	$effect(() => {
		if (usesCard && cellKey && answer?.key !== cellKey) void loadAnswer();
	});
	const widget = new PlaceWidget(() => ({
		place: place ? { lat: place.lat, lon: place.lon } : null,
		served: data.served
	}));
	// The spot as the server drew it, or as the browser read it after: when the server did not have it in time (`pending`), and
	// every few minutes.
	type SpotData = PageProps['data']['spot'];
	let read = $state<{ id: string; value: SpotData } | null>(null);
	const spotData = $derived(read && read.id === params.spot ? read.value : data.spot);
	const spot = $derived(spotData.status === 'ok' ? spotData.screen : null);
	const name = $derived(place ? (place.name ?? `${place.lat.toFixed(2)}, ${place.lon.toFixed(2)}`) : '');
	const credit = $derived(
		creditOf([
			...widget.officialCredits,
			...(widget.w ? pointCredits(widget.w) : []),
			...(spot && !place ? [spot.credit] : [])
		])
	);

	/** When the warnings on show were read, if that is too long ago for them to pass as current. */
	const liveReadAt = $derived(
		vigilanceView(widget.official, widget.here, labelOf(lang), now).state === 'warnings'
			? widget.oldReadAt
			: null
	);

	// The desktop app that shows the page reads its icon and its notifications from this.
	const summary = $derived(
		widgetSummary({
			lang,
			now,
			name: place ? name : null,
			vigilance: place
				? vigilanceView(widget.official, widget.here, labelOf(lang), now, widget.officialAfter)
				: null,
			vigilanceReadAt: liveReadAt ?? widget.readAt,
			vigilanceOld: liveReadAt != null,
			rain: place ? rainView(widget.w, now) : null,
			weatherLoading: place != null && (widget.weather == null || widget.weather.status === 'loading'),
			tempC: widget.w?.current?.tempC ?? null,
			spot,
			spotLoading: spotData.status === 'pending'
		})
	);
	$effect(() => {
		if (mounted) postToHost(summary);
	});

	/**
	 * Reads the whole answer of the cell for the card. The last good one stays until the new one comes, and when it fails, only
	 * while under the bound of an old copy.
	 */
	async function loadAnswer(again = false) {
		const at = cell,
			key = cellKey;
		if (!at || !key) return;
		const kept = again && answer?.key === key && answer.value ? answer : null;
		if (!kept) answer = { key, status: 'loading' };
		try {
			const response = await fetch(`/data/card.json?lat=${at.lat}&lon=${at.lon}`);
			const copyAge = copyAgeMs(response.headers, Date.now());
			if (!response.ok || copyAge >= PAGE_STALE_MIN_MS) throw new Error(String(response.status));
			const value = (await response.json()) as CardAnswer;
			if (cellKey === key)
				answer = { key, status: 'ok', value, freshAt: value.stale ? kept?.freshAt : Date.now() - copyAge };
		} catch {
			if (cellKey === key && !keptOnFailure(kept?.freshAt, Date.now(), PAGE_STALE_MIN_MS))
				answer = { key, status: 'error' };
		}
	}
	// The card is put on the page once its data are there: the answer, and the warnings matched against the place (or after a
	// few seconds without them, when a country's warnings do not come).
	let waited = $state(false);
	$effect(() => {
		if (!usesCard || !answered) return;
		const timer = setTimeout(() => (waited = true), 4000);
		return () => clearTimeout(timer);
	});
	const cardReady = $derived(usesCard && answered && (widget.official !== 'loading' || waited));
	// The last card drawn for this cell (keptCard.ts): drawn at once, before the readings come back, then replaced by them; and
	// kept on screen when they fail.
	const kept = $derived(usesCard && mounted && cellKey ? readKept(cellKey, lang, now) : null);
	const fresh = $derived(answer?.key === cellKey && answer?.status === 'ok' ? (answer.value ?? null) : null);
	const liveWarnings = $derived(
		widget.official === 'loading'
			? null
			: cardWarnings(
					widget.official,
					widget.here,
					lang,
					now,
					widget.officialCredits.join(' · ') || null,
					widget.officialAfter
				)
	);
	// The warnings of the kept copy, while the page's own still load: an old copy tells no absence, and says when it was read.
	const lastReadAt = $derived(kept ? (kept.warningsReadAt ?? kept.at) : null);
	const lastWarnings = $derived(
		kept && lastReadAt != null ? keptWarnings(kept.warnings, now, lastReadAt) : null
	);
	const vigilanceReadAt = $derived(
		widget.official !== 'loading' || !usesCard
			? liveReadAt
			: lastReadAt != null && lastWarnings?.vigilances.length && warningsTooOld(lastReadAt, now)
				? lastReadAt
				: null
	);
	const shown = $derived(fresh ?? kept?.answer ?? null);
	// Something of the kept copy is on screen: its answer, or its warnings while the page's own still load.
	const showsKept = $derived(kept != null && (fresh == null || widget.official === 'loading'));
	const drawCard = $derived(cardReady || (kept != null && shown != null));
	const cardSize = $derived(
		wantsCard && (answered || kept) && shown && cardDrawsHome(shown.point) && size !== 'small' ? size : null
	);
	const card = $derived(
		place && shown
			? cardData({
					name,
					lang,
					answer: shown,
					warnings: widget.official !== 'loading' ? liveWarnings : lastWarnings
				})
			: null
	);
	// The card drawn from the page's own readings is kept for the next opening, once per new answer or new warnings.
	let keptKey = '';
	$effect(() => {
		if (!fresh || !cellKey || widget.official === 'loading') return;
		// The time the warnings were matched changes every minute: it is not a change.
		const warnings = liveWarnings && { ...liveWarnings, server_utc: 0 };
		const key = `${cellKey}|${lang}|${fresh.read_utc}|${JSON.stringify(warnings)}`;
		if (key === keptKey) return;
		keptKey = key;
		keepCard({
			version: 1,
			cell: cellKey,
			lang,
			at: now,
			answer: fresh,
			warnings: liveWarnings,
			warningsReadAt: widget.readAt
		});
	});

	/** Reads the spot again. The spot on screen stays there while the new reading comes, and if it does not come. */
	async function loadSpot() {
		const id = params.spot;
		if (!id) return;
		try {
			const response = await fetch(
				`/data/widget-spot.json?spot=${encodeURIComponent(id)}&lang=${encodeURIComponent(lang)}`
			);
			if (!response.ok) throw new Error(String(response.status));
			const value = (await response.json()) as SpotData;
			if (value.status === 'ok' || spotData.status !== 'ok') read = { id, value };
		} catch {
			if (spotData.status === 'pending') read = { id, value: { status: 'unavailable', screen: null } };
		}
	}

	let last = Date.now();
	async function refresh() {
		last = Date.now();
		now = Math.floor(last / 1000);
		if (usesCard) await loadAnswer(true);
		widget.refresh();
		void loadSpot();
	}

	onMount(() => {
		hash = location.hash;
		mounted = true;
		if (spotData.status === 'pending') void loadSpot();
		const onHash = () => (hash = location.hash);
		const onVisible = () => {
			if (document.visibilityState === 'visible' && Date.now() - last > REFRESH_MS / 2) void refresh();
		};
		addEventListener('hashchange', onHash);
		document.addEventListener('visibilitychange', onVisible);
		const tick = setInterval(() => (now = Math.floor(Date.now() / 1000)), 60_000);
		const reread = setInterval(refresh, REFRESH_MS);
		return () => {
			removeEventListener('hashchange', onHash);
			document.removeEventListener('visibilitychange', onVisible);
			clearInterval(tick);
			clearInterval(reread);
		};
	});
</script>

<svelte:window bind:innerHeight={height} />

<svelte:head>
	<title>{widgetText(lang, 'title')}</title>
	<meta name="robots" content="noindex, nofollow" />
	<meta name="viewport" content="width=device-width, initial-scale=1" />
	{#if params.face === 'home'}
		<!-- The card is asked for with the page's own scripts, not after them. -->
		<link rel="modulepreload" href={HA_CARD_URL} />
	{/if}
</svelte:head>

{#if mounted && vigilanceReadAt != null}
	<!-- The card and the strip have no place for the age of a warning: said on a line of its own under them, which they leave free. -->
	<p class="read-at {params.theme}" data-testid="widget-warnings-read-at">
		{widgetText(lang, 'vigilanceReadAt', { time: dateTime(lang, vigilanceReadAt) })}
	</p>
{/if}
{#if home}
	<!-- The home and Day pages of the Home Assistant card, at its size; the summary for the desktop app is the widget's. No
	     tooltip of credits: it covered the card in the flyout, and the card names its sources at the foot of its Day page. -->
	<div
		class="home"
		class:footed={vigilanceReadAt != null}
		data-ready={mounted && (cardReady || !place) ? 'yes' : 'no'}
		data-kept={showsKept ? 'yes' : undefined}
	>
		{#if !mounted}
			<!-- The place is read in the browser. -->
		{:else if place}
			{#if drawCard}
				<HomeCard {name} {lang} dark={params.theme !== 'light'} data={card} />
			{/if}
		{:else}
			<div class="empty {params.theme}">
				<b>{widgetText(lang, 'noPlace')}</b>
				<span class="t3">{widgetText(lang, 'noPlaceHint')}</span>
			</div>
		{/if}
	</div>
{:else}
	<div
		class="widget {params.theme} {size}"
		class:footed={vigilanceReadAt != null}
		class:board={params.frame === 'board'}
		class:bare={params.frame === 'bare'}
		class:carded={cardSize != null}
		use:fit
		title={credit || undefined}
		data-ready={mounted && (!wantsCard || (answered && (!cardSize || cardReady))) ? 'yes' : 'no'}
		data-kept={cardSize && showsKept ? 'yes' : undefined}
	>
		{#if !mounted || (wantsCard && !answered && !kept)}
			<!-- The place is read in the browser; the card's answer first (or the last one kept). -->
		{:else if cardSize}
			{#if drawCard}
				<CardWidget
					{name}
					{lang}
					theme={params.theme}
					data={card}
					size={cardSize}
					forecast={params.forecast}
					frame={params.frame}
				/>
			{/if}
		{:else if place}
			<FriseView {widget} {name} {size} theme={params.theme} {lang} {now} forecast={params.forecast} />
		{:else if spot}
			<SpotView screen={spot} {size} {lang} />
		{:else if spotData.status === 'pending'}
			<div class="empty"><span class="t3">{widgetText(lang, 'spotLoading')}</span></div>
		{:else if spotData.status === 'unknown' || spotData.status === 'unavailable'}
			<div class="empty">
				<b>{widgetText(lang, spotData.status === 'unknown' ? 'spotUnknown' : 'spotUnavailable')}</b>
			</div>
		{:else}
			<div class="empty">
				<b>{widgetText(lang, 'noPlace')}</b>
				<span class="t3">{widgetText(lang, 'noPlaceHint')}</span>
			</div>
		{/if}
		{#if mounted && size === 'large' && !place && credit}
			<div class="credit t3">{credit}</div>
		{/if}
	</div>
{/if}

<style>
	/* The themes of the family's common charter (drawn from Meridien): sky, plain dark, light. */
	.widget {
		position: fixed;
		inset: 0;
		display: flex;
		flex-direction: column;
		gap: 8px;
		padding: 10px 14px;
		overflow: hidden;
		font-family: 'Barlow Semi Condensed', 'Arial Narrow', sans-serif;
		font-weight: 600;
		line-height: 1.15;
		color: var(--t);
		-webkit-font-smoothing: antialiased;
	}
	.widget.small {
		gap: 4px;
		padding: 9px 14px 10px;
		justify-content: center;
	}
	.widget.large {
		gap: 7px;
		padding: 10px 14px 6px;
	}
	/* The widgets board of Windows writes the widget's name over the top 48 pixels of the page; without it (`frame=bare`) its
	   « ··· » menu stays in the top right corner, which the frise leaves empty. */
	.widget.board {
		padding-top: 48px;
	}
	.widget.bare {
		padding: 8px 12px;
	}
	/* The card frames itself (cardFit.ts). */
	.widget.carded {
		padding: 0;
	}
	/* A part hidden because the host gives less height than the size says (fit.ts). */
	.widget :global([data-dropped]) {
		display: none !important;
	}
	.sky {
		background: linear-gradient(#1f4477, #305783);
		--card: rgba(10, 18, 32, 0.44);
		--edge: rgba(255, 255, 255, 0.08);
		--t: #f6f8fb;
		--t2: #d3dce6;
		--t3: #b4c2d2;
		--line: #5e738c;
		--accent: #ffc857;
		--on: #10151c;
		--yellow: #ffd25c;
		--orange: #ffa24d;
		--red: #ff9a90;
		--good: #7fe0a8;
		--possible: #ffd25c;
		--poor: #ff9a90;
		--wind: #8fd6ff;
		--rain: #5cb8ff;
	}
	.dark {
		background: #0c1117;
		--card: #19232e;
		--edge: transparent;
		--t: #f4f7fa;
		--t2: #cbd5df;
		--t3: #a3b1c0;
		--line: #2c3947;
		--accent: #3ddc97;
		--on: #10151c;
		--yellow: #ffd25c;
		--orange: #ffa24d;
		--red: #ff6b5e;
		--good: #6fe3b0;
		--possible: #ffd25c;
		--poor: #ff6b5e;
		--wind: #7fd1ff;
		--rain: #58b4ff;
	}
	.light {
		background: #eef1f4;
		--card: #ffffff;
		--edge: #d5dbe2;
		--t: #12171c;
		--t2: #37424e;
		--t3: #4f5c6a;
		--line: #d5dbe2;
		--accent: #0e8f5f;
		--on: #ffffff;
		--yellow: #8a6400;
		--orange: #b45309;
		--red: #c22f2f;
		--good: #1b8a5a;
		--possible: #8a6400;
		--poor: #c22f2f;
		--wind: #0f78b0;
		--rain: #1e78d6;
	}
	.widget :global(.t2) {
		color: var(--t2);
	}
	.widget :global(.t3) {
		color: var(--t3);
	}
	.widget :global(.card) {
		background: var(--card);
		border: 1.5px solid var(--edge);
		border-radius: 12px;
	}
	/* The home face: the card fills the page, on its own background (HomeCard.svelte). */
	.read-at {
		position: fixed;
		z-index: 2;
		inset: auto 0 0;
		margin: 0;
		padding: 3px 10px;
		font:
			600 11.5px/1.25 'Barlow Semi Condensed',
			'Arial Narrow',
			sans-serif;
		text-align: center;
		color: #fff;
		background: #10151c;
	}
	.footed {
		bottom: 20px !important;
	}
	.read-at.light {
		color: #10151c;
		background: #fff;
	}
	.home {
		position: fixed;
		inset: 0;
		overflow: hidden;
	}
	.home .empty {
		position: absolute;
		inset: 0;
		justify-content: center;
		font-family: 'Barlow Semi Condensed', 'Arial Narrow', sans-serif;
		font-weight: 600;
		color: var(--t);
	}
	.home .empty .t3 {
		color: var(--t3);
	}
	.empty {
		margin: auto;
		display: flex;
		flex-direction: column;
		gap: 6px;
		text-align: center;
		font-size: 16px;
	}
	.empty span {
		font-size: 13px;
	}
	.credit {
		margin-top: auto;
		font-size: 11px;
		text-align: center;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
</style>
