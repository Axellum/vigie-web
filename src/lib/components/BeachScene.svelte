<script lang="ts">
	// A beach drawn at the hour chosen, as one sees it from its sand: its real land, the sky of the forecast, the waves of the
	// nearest surf spot. Waves that are not known are said so in words, and the sea is then drawn calm. The weather and the waves
	// are asked by the browser, as on the page of a place, on a share of the day of the drawings (`scene=1`): a robot that runs the
	// pages never stops the weather of the places. A beach nobody drew has another one of its coast, or a made-up one, both called an
	// illustration.
	import { onMount } from 'svelte';
	import SceneBoard from '#lib/components/SceneBoard.svelte';
	import { pointCredits } from '#lib/credits.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { snapToGrid } from '#lib/near.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import { beachSubject, type BeachOf } from '#lib/scene/beaches.js';
	import { beachMadeUp, type BeachOfKind } from '#lib/scene/beachKinds.js';
	import type { BeachAsk } from '#lib/scene/play.js';
	import { waveAt } from '#lib/scene/waves.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import type { SurfForecast } from '#lib/surf.js';
	import type { PointWeather } from '#lib/types.js';
	import { boardPalette } from '#lib/widget/board.js';

	let {
		lang,
		beach,
		at,
		spot,
		credits = $bindable([])
	}: {
		lang: Lang;
		beach: BeachOf | BeachOfKind;
		at: { lat: number; lon: number };
		/** The surf spot whose waves are those of this beach; null when none is near or when the beach is sheltered. */
		spot: string | null;
		/** Whose the weather and the waves are, for the foot of the page. */
		credits?: (string | null)[];
	} = $props();
	const tr = $derived(translator(lang));
	const f = $derived(placeFormat(lang));
	const P = $derived(boardPalette((siteTheme.dark ?? true) ? 'dark' : 'light'));

	// The browser's clock, read again every minute.
	let now = $state(0);
	onMount(() => {
		const read = () => (now = Math.floor(Date.now() / 1000));
		read();
		const timer = setInterval(read, 60_000);
		return () => clearInterval(timer);
	});

	let weather = $state.raw<PointWeather | null>(null);
	let forecast = $state.raw<SurfForecast | null>(null);
	let waiting = $state(true);
	/** The site gives a copy of the waves that the API could not read again. */
	let old = $state(false);
	/** Nothing is drawn: nothing is asked, and nobody is credited. */
	let failed = $state(false);
	const read = async (address: string, signal: AbortSignal) => {
		const answer = await fetch(address, { signal });
		return answer.ok ? answer.json() : null;
	};
	$effect(() => {
		credits = [];
		if (failed) return;
		const grid = snapToGrid(at);
		const controller = new AbortController();
		const { signal } = controller;
		waiting = true;
		weather = null;
		forecast = null;
		void Promise.all([
			read(`/data/point.json?lat=${grid.lat}&lon=${grid.lon}&scene=1`, signal).catch(() => null),
			spot ? read(`/data/spot/${spot}.json`, signal).catch(() => null) : null
		]).then(([point, card]) => {
			if (signal.aborted) return;
			weather = point as PointWeather | null;
			const waves = card as { forecast: SurfForecast; stale: boolean } | null;
			forecast = waves?.forecast ?? null;
			old = waves?.stale ?? false;
			credits = [...(weather ? pointCredits(weather) : []), forecast?.attribution ?? null];
			waiting = false;
		});
		return () => controller.abort();
	});

	const waves = (hour: number) => {
		// Said once for all the hours, under them.
		if (!forecast) return null;
		const wave = waveAt(forecast, hour);
		if (!wave) return tr('beach.scene.wavesUnknown');
		const v = f.length(wave.heightM);
		return wave.periodS == null
			? tr('beach.scene.waves', { v })
			: tr('beach.scene.wavesAt', { v, s: Math.round(wave.periodS) });
	};
	const askOf = (hourAsk: Pick<BeachAsk, 't' | 'offsetS' | 'weather'>, hour: number): BeachAsk => {
		const wave = waveAt(forecast, hour);
		return { ...hourAsk, waveM: wave?.heightM ?? null, periodS: wave?.periodS ?? null };
	};
</script>

<SceneBoard
	{lang}
	id="beach-scene"
	subject={'kind' in beach ? tr('beach.scene.any') : beachSubject(lang, beach)}
	play={async (canvas, still, on) => (await import('#lib/scene/play.js')).playBeach(canvas, beach, still, on)}
	{askOf}
	more={waves}
	w={weather}
	{waiting}
	{now}
	{f}
	{P}
	where={null}
	line={waiting ? '' : tr(forecast ? 'beach.scene.model' : 'beach.scene.calm')}
	{old}
	bind:failed
>
	{#snippet credit()}{'kind' in beach && beachMadeUp(beach)
			? tr('beach.scene.madeUp')
			: ['kind' in beach ? tr('beach.scene.another') : null, tr('beach.scene.by')]
					.filter((x) => x != null)
					.join(' · ')}{/snippet}
</SceneBoard>
