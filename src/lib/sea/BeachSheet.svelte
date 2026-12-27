<script lang="ts">
	// The card of a beach on the page of its commune: a sheet from the bottom on a phone, in the column of the list on a computer. All it
	// shows is in the page already; the waves alone come from the one reading the page makes (`sea`). A beach that is not known to
	// be on the open sea has neither waves nor tide, and the card says why.
	import BeachTiles from '#lib/components/BeachTiles.svelte';
	import { beachNotes, beachTide, beachWater } from '#lib/beachFacts.js';
	import { number } from '#lib/format.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import type { TideCurve } from '#lib/tides.js';
	import type { PointWeather } from '#lib/types.js';
	import { compass, skyLabel } from '#lib/weather.js';
	import { boardPalette, tempColour } from '#lib/widget/board.js';
	import { iconSvg } from '#lib/widget/boardArt.js';
	import { communeText, slotText, type CommuneKey } from './communes-text.js';
	import { freshWeather, type CommuneBeach } from './communes.js';
	import { placesText } from './places-text.js';

	let {
		lang,
		beach,
		now,
		sea = null,
		coefficients,
		credits,
		height = $bindable(0),
		onclose
	}: {
		lang: Lang;
		beach: CommuneBeach;
		now: number;
		/** The sea near the beach; 'loading' while it is read, null when it is not known. */
		sea?: PointWeather | 'loading' | null;
		coefficients: TideCurve['coefficients'];
		credits: { weather: string | null; tides: string | null; places: string | null; surf: string | null };
		height?: number;
		onclose: () => void;
	} = $props();
	const tr = $derived(translator(lang));
	const t = (key: CommuneKey, vars: Record<string, string | number> = {}) => communeText(lang, key, vars);
	const f = $derived(placeFormat(lang));
	const P = $derived(boardPalette(siteTheme.tone ?? 'light'));

	const weather = $derived(freshWeather(beach, now));
	const open = $derived(beach.exposure === 'open');
	const tide = $derived(
		open || beach.tideOnly ? beachTide(lang, beach.turns ?? undefined, coefficients, beach, now) : null
	);
	const seaRead = $derived(sea && sea !== 'loading' ? sea : null);
	const water = $derived(
		open && seaRead ? beachWater(lang, seaRead, now, true).filter((w) => w.key !== 'uv') : []
	);
	const wind = $derived(
		weather?.windKmh != null
			? [
					{
						key: 'wind',
						label: t('wind'),
						value: f.wind(weather.windKmh),
						sub: [
							weather.windDeg != null ? compass(lang, weather.windDeg) : null,
							weather.gustKmh != null ? t('gusts', { gust: number(lang, weather.gustKmh, 0) }) : null
						]
							.filter(Boolean)
							.join(' · ')
					}
				]
			: []
	);
	const bathing = $derived.by(() => {
		if (!beach.quality || beach.quality === 'unclassified') return null;
		return {
			key: 'bathing' as const,
			label: tr('towns.beach.bathing'),
			value: placesText(lang, `quality.${beach.quality}`),
			sub: tr('towns.beach.bathingSub'),
			quality: beach.quality
		};
	});
	const notes = $derived([
		...beachNotes(lang, seaRead, water, tide),
		...(open
			? [
					tide ? null : t('noTide'),
					sea !== 'loading' && !water.some((w) => w.key === 'waves') ? t('noWaves') : null
				]
			: beach.tideOnly
				? [t('noSea.tideOnly'), tide ? null : t('noTide')]
				: [t(beach.exposure === 'sheltered' ? 'noSea.sheltered' : 'noSea.unknown')]
		).filter((n): n is string => n !== null),
		t('flag')
	]);
	const kind = $derived(t(`kind.${beach.exposure ?? 'unknown'}` as CommuneKey));

	let closeButton: HTMLButtonElement;
	/** The keyboard goes to the card when it opens, or when another beach takes its place. */
	$effect(() => {
		void beach.id;
		closeButton.focus({ preventScroll: true });
	});
</script>

{#snippet chevron()}<svg class="chev" viewBox="0 0 9 14" aria-hidden="true"
		><path d="M1.5 1.5 7 7l-5.5 5.5" /></svg
	>{/snippet}

<section class="sheet" aria-labelledby="beach-name" data-testid="beach-sheet" bind:offsetHeight={height}>
	<header>
		<div>
			<p class="kind">{kind}</p>
			<h2 id="beach-name">{beach.name}</h2>
		</div>
		<button type="button" class="x" bind:this={closeButton} aria-label={t('close')} onclick={onclose}>
			<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M3 3l10 10M13 3L3 13" /></svg>
		</button>
	</header>
	<div class="body">
		{#if weather}
			<div class="now" role="group" aria-label={t('weather')}>
				<!-- Drawn once the theme is known: a drawing of the server is not repaired (siteTheme). -->
				{#if siteTheme.tone && weather.reading.kind}
					<span aria-hidden="true">{@html iconSvg(P, weather.reading.kind, 54)}</span>
				{/if}
				<b style:color={weather.reading.temp != null ? tempColour(P, weather.reading.temp) : null}
					>{f.deg(weather.reading.temp)}°</b
				>
				<p>{weather.weatherCode != null ? skyLabel(lang, weather.weatherCode) : ''}</p>
			</div>
		{:else}
			<p class="none">{t('noWeather')}</p>
		{/if}
		<BeachTiles
			{lang}
			{tide}
			facts={[...water, ...wind]}
			{bathing}
			{notes}
			credits={[
				weather ? credits.weather : null,
				tide ? credits.tides : null,
				water.length ? seaRead?.marine?.attribution : null,
				beach.surf ? credits.surf : null,
				credits.places
			]}
		>
			{#snippet after()}
				{#if beach.surf}
					<a class="surf v-{beach.surf.verdict}" href="/surf/{beach.surf.spot.id}">
						<i aria-hidden="true"
							>{beach.surf.verdict === 'good' ? '✓' : beach.surf.verdict === 'possible' ? '~' : '✕'}</i
						>
						<span
							><b>{slotText(lang, beach.surf)}</b><small
								>{t('surf.from', { name: beach.surf.spot.name })}</small
							></span
						>
						{@render chevron()}
					</a>
				{/if}
			{/snippet}
		</BeachTiles>
		<div class="act">
			<button type="button" onclick={onclose}>{t('back')}</button>
			<a href="/sea/places/{beach.id}">{t('full')} {@render chevron()}</a>
		</div>
	</div>
</section>

<style>
	.sheet {
		display: flex;
		flex-direction: column;
		box-sizing: border-box;
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: 16px;
		overflow: hidden;
	}
	header {
		display: flex;
		justify-content: space-between;
		gap: 8px;
		padding: 12px 12px 10px 16px;
		border-bottom: 1px solid var(--line);
	}
	.kind {
		margin: 0;
		color: var(--muted);
		font: 600 12px/1.3 var(--font-body);
		text-transform: uppercase;
		letter-spacing: 0.04em;
	}
	h2 {
		margin: 0;
		font: 700 24px/1.2 var(--font-display);
	}
	.x {
		flex: none;
		width: 44px;
		height: 44px;
		display: grid;
		place-items: center;
		border: 1px solid var(--island-border-outer);
		border-radius: 50%;
		background: var(--island-bg-subtle);
		color: var(--ink);
		cursor: pointer;
	}
	.x svg {
		width: 15px;
		height: 15px;
		fill: none;
		stroke: currentColor;
		stroke-width: 2;
		stroke-linecap: round;
	}
	.body {
		flex: 1;
		overflow-y: auto;
		padding-bottom: 16px;
	}
	.now {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 12px 16px 4px;
	}
	.now span {
		display: flex;
	}
	.now b {
		font: 700 38px/1 var(--font-display);
	}
	.now p {
		margin: 0;
		font-weight: 600;
	}
	.none {
		margin: 14px 16px 4px;
		color: var(--muted);
	}
	.surf {
		display: flex;
		align-items: center;
		gap: 10px;
		margin-top: 10px;
		padding: 10px 12px;
		border: 1px solid var(--c);
		border-radius: 12px;
		color: inherit;
		text-decoration: none;
	}
	.surf i {
		flex: none;
		width: 24px;
		height: 24px;
		display: grid;
		place-items: center;
		border-radius: 50%;
		background: var(--c);
		color: var(--on-sev);
		font: 700 14px/1 var(--font-body);
	}
	.surf span {
		flex: 1;
	}
	.surf small {
		display: block;
		color: var(--muted);
		font-size: 13px;
	}
	.v-good {
		--c: var(--sev-green);
	}
	.v-possible {
		--c: var(--sev-yellow);
	}
	.v-possible i {
		color: var(--on-yellow);
	}
	.v-poor {
		--c: var(--sev-red);
	}
	.chev {
		width: 8px;
		height: 13px;
		flex: none;
		fill: none;
		stroke: currentColor;
		stroke-width: 2;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	.act {
		display: grid;
		grid-template-columns: auto 1fr;
		gap: 10px;
		padding: 14px 16px 0;
	}
	.act > * {
		min-height: 46px;
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 8px;
		padding: 0 16px;
		border-radius: 14px;
		font: 600 15px/1 var(--font-body);
		text-decoration: none;
		cursor: pointer;
	}
	.act button {
		border: 1px solid var(--line);
		background: none;
		color: inherit;
	}
	.act a {
		background: var(--accent);
		color: var(--island-accent-ink);
	}
	/* A phone: a sheet from the bottom of the screen, under the part of the map that shows the beach. */
	@media (max-width: 899px) {
		.sheet {
			position: fixed;
			z-index: 33;
			inset: auto 0 0;
			max-height: min(68dvh, 640px);
			border-width: 1px 0 0;
			border-radius: 18px 18px 0 0;
			box-shadow: 0 -8px 26px rgba(0, 0, 0, 0.22);
		}
		.sheet::before {
			content: '';
			flex: none;
			width: 40px;
			height: 5px;
			margin: 7px auto 0;
			border-radius: 3px;
			background: var(--line);
		}
		header {
			padding-top: 4px;
		}
		.body {
			padding-bottom: max(16px, env(safe-area-inset-bottom, 0px));
		}
	}
</style>
