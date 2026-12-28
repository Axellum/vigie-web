<script lang="ts">
	// What the card of a beach adds to the weather: its waves, its water, the UV index of the day, its next high and low waters over
	// the drawing of its pill, and the class of the bathing site beside it (the Home Assistant card's sheet of a beach). The sea and
	// the UV come with the weather of the card, the waters of the tide with the pill (`turns`); the coefficients and the bathing sites are
	// asked here, each left out while it is not there.
	import BeachTiles from '#lib/components/BeachTiles.svelte';
	import { beachBathing, beachNotes, beachTide, beachWater } from '#lib/beachFacts.js';
	import { fetchEarly } from '#lib/earlyFetch.js';
	import type { Lang } from '#lib/i18n.js';
	import { minuteClock } from '#lib/nowClock.svelte.js';
	import type { BeachTurns } from '#lib/placeMarks.js';
	import { nearestBathing } from '#lib/sea/bathing.js';
	import { placesText } from '#lib/sea/places-text.js';
	import type { SeaPlaceList } from '#lib/sea/places.js';
	import { spotSitesUrl } from '#lib/sea/spotRequests.js';
	import { showsFrenchCoefficient, type TideCurve } from '#lib/tides.js';
	import { COEFFICIENTS_URL } from '#lib/townCardRequests.js';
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

	let coefficients = $state.raw<TideCurve['coefficients']>([]);
	let sites = $state<SeaPlaceList | null>(null);
	$effect(() => {
		if (!turns || !showsFrenchCoefficient(lat, lon)) return;
		let gone = false;
		fetchEarly(COEFFICIENTS_URL)
			.then((r) => (r.ok ? (r.json() as Promise<{ coefficients: TideCurve['coefficients'] }>) : null))
			.then((read) => !gone && read && (coefficients = read.coefficients))
			.catch(() => {});
		return () => (gone = true);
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
	const turn = $derived(beachTide(lang, turns?.extremes, coefficients, { lat, lon }, now));
	const notes = $derived(beachNotes(lang, weather, water, turn));
	const near = $derived(sites ? nearestBathing(sites.places, { lat, lon }) : null);
	const bathing = $derived(beachBathing(lang, near, (q) => placesText(lang, `quality.${q}`)));
</script>

{#if water.length || turn || bathing}
	<BeachTiles
		{lang}
		tide={turn}
		facts={water}
		{bathing}
		{notes}
		credits={[
			turns ? weather?.marine?.attribution : null,
			turn ? turns?.credit : null,
			bathing ? sites?.attribution : null
		]}
	/>
{/if}
