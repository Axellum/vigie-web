<script lang="ts">
	// What the card of a beach adds to the weather: its waves, its water, the UV index of the day, its next high and low waters over
	// the drawing of its pill, and the class of the bathing site beside it (the Home Assistant card's sheet of a beach). The sea and
	// the UV come with the weather of the card, the waters of the tide with the pill (`turns`); its coefficient and the bathing sites are
	// asked here, each left out while it is not there.
	import { untrack } from 'svelte';
	import Credits from '#lib/components/Credits.svelte';
	import { beachBathing, beachNotes, beachTide, beachWater } from '#lib/beachFacts.js';
	import { fetchEarly } from '#lib/earlyFetch.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { minuteClock } from '#lib/nowClock.svelte.js';
	import type { BeachTurns } from '#lib/placeMarks.js';
	import { nearestBathing } from '#lib/sea/bathing.js';
	import { placesText } from '#lib/sea/places-text.js';
	import type { SeaPlaceList } from '#lib/sea/places.js';
	import { spotSitesUrl, spotTideAt } from '#lib/sea/spotRequests.js';
	import { TideAt } from '#lib/tideAt.svelte.js';
	import { showsFrenchCoefficient } from '#lib/tides.js';
	import { placeBand } from '#lib/townMarkers.js';
	import type { PointWeather } from '#lib/types.js';

	let {
		lang,
		lat,
		lon,
		weather,
		turns = null
	}: {
		lang: Lang;
		lat: number;
		lon: number;
		/** The weather of the beach's cell, with its sea; null while it is read. */
		weather: PointWeather | null;
		/** The turns of the sea at the beach, those of its pill; null for a beach of a lake or a river, or not known: no sea is told. */
		turns?: BeachTurns | null;
	} = $props();
	const tr = $derived(translator(lang));

	const tide = new TideAt();
	let sites = $state<SeaPlaceList | null>(null);
	$effect(() => {
		if (!turns || !showsFrenchCoefficient(lat, lon)) return;
		const at = spotTideAt({ lat, lon });
		untrack(() => tide.follow(at));
	});
	$effect(() => {
		const url = spotSitesUrl({ lat, lon });
		sites = null;
		let gone = false;
		fetchEarly(url)
			.then((r) => (r.ok ? (r.json() as Promise<SeaPlaceList>) : null))
			.then((list) => !gone && (sites = list))
			.catch(() => {});
		return () => (gone = true);
	});

	const now = $derived(minuteClock.now);
	const water = $derived(weather ? beachWater(lang, weather, now, turns !== null) : []);
	const coefficients = $derived(turns ? (tide.value?.coefficients ?? []) : []);
	const turn = $derived(beachTide(lang, turns?.extremes, coefficients, { lat, lon }, now));
	const notes = $derived(beachNotes(lang, weather, water, turn));
	const near = $derived(sites ? nearestBathing(sites.places, { lat, lon }) : null);
	const bathing = $derived(beachBathing(lang, near, (q) => placesText(lang, `quality.${q}`)));
</script>

{#if water.length || turn || bathing}
	<section class="beach" aria-label={tr('towns.atBeach')} data-testid="beach-facts">
		<h3>{tr('towns.atBeach')}</h3>
		<dl>
			{#if turn}
				<div class="tide" data-fact="tide">
					{#if turn.mark}<span class="band" aria-hidden="true"
							>{@html placeBand('beach', { tide: turn.mark })}</span
						>{/if}
					<dt>{turn.label}</dt>
					<dd>
						<b>{turn.value}</b>{#if turn.sub}<small>{turn.sub}</small>{/if}{#if turn.after}<small
								>{turn.after}</small
							>{/if}
					</dd>
				</div>
			{/if}
			{#each water as fact (fact.key)}
				<div data-fact={fact.key}>
					<dt>{fact.label}</dt>
					<dd>
						<b>{fact.value}</b>{#if fact.sub}<small>{fact.sub}</small>{/if}
					</dd>
				</div>
			{/each}
			{#if bathing}
				<div data-fact="bathing">
					<dt>{bathing.label}</dt>
					<dd><b class="q q-{bathing.quality}">{bathing.value}</b><small>{bathing.sub}</small></dd>
				</div>
			{/if}
		</dl>
		{#each notes as note (note)}<p class="src">{note}</p>{/each}
		<Credits
			{lang}
			credits={[
				turns ? weather?.marine?.attribution : null,
				turn ? turns?.credit : null,
				bathing ? sites?.attribution : null
			]}
		/>
	</section>
{/if}

<style>
	.beach {
		padding: 10px 14px 12px;
		border-bottom: 1px solid var(--line);
	}
	h3 {
		margin: 0 0 6px;
		color: var(--muted);
		font: 600 12px/1.3 var(--font-body);
		text-transform: uppercase;
		letter-spacing: 0.04em;
	}
	dl {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 6px;
		margin: 0;
	}
	dl > div {
		position: relative;
		padding: 7px 9px 8px;
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: 10px;
		background: var(--island-bg-subtle, var(--surface));
	}
	dt {
		color: var(--muted);
		font: 600 12px/1.3 var(--font-body);
	}
	dd {
		display: flex;
		flex-direction: column;
		gap: 1px;
		margin: 0;
	}
	dd b {
		font: 700 19px/1.2 var(--font-display);
	}
	dd small,
	.src {
		color: var(--muted);
		font-size: 12px;
		line-height: 1.3;
	}
	.src {
		margin: 7px 0 0;
	}
	/* The tide takes two tiles, the drawing of its pill at its left. */
	.tide {
		grid-column: span 2;
		overflow: hidden;
	}
	.tide:has(.band) {
		padding-left: 58px;
	}
	.band {
		position: absolute;
		inset: 0 auto 0 0;
		display: flex;
		width: 48px;
	}
	.band :global(.pm) {
		position: relative;
		display: flex;
		flex: 1;
		align-items: center;
		justify-content: center;
		gap: 2px;
		overflow: hidden;
		background: linear-gradient(#e9c47c, #d3a052);
	}
	.band :global(.pm > i) {
		position: absolute;
		inset: auto 0 0;
		box-sizing: border-box;
		border-top: 2px solid #eaf6ff;
		background: linear-gradient(#3aa0e6, #1668ae);
	}
	.band :global(.pm > svg) {
		position: relative;
		display: block;
		flex: none;
		fill: none;
	}
	dd b.q {
		font-size: 16px;
	}
	.q::before {
		content: '';
		display: inline-block;
		width: 9px;
		height: 9px;
		margin-right: 5px;
		border-radius: 50%;
		background: var(--sev-none);
		vertical-align: 1px;
	}
	.q-excellent::before,
	.q-good::before {
		background: var(--sev-green);
	}
	.q-sufficient::before {
		background: var(--sev-yellow);
	}
	.q-poor::before {
		background: var(--sev-red);
	}
</style>
