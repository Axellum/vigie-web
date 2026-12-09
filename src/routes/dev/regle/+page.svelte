<script lang="ts">
	// The ruler of time alone, to look at it and take pictures of it before it goes under the home map. Not in the menu,
	// the sitemap nor the service worker's copies (swRoutes.ts). `?now=<epoch seconds>` fixes the clock and `?offset=<seconds>`
	// the place's offset from UTC, so that two pictures show the same thing. The three layers here are made up: they show
	// which image each kind of layer would get, not any data.
	import { page } from '$app/state';
	import TimeRuler from '#lib/components/TimeRuler.svelte';
	import { MapMoment } from '#lib/mapMoment.svelte.js';
	import { clockTime } from '#lib/timeRuler.js';
	import { onDestroy } from 'svelte';

	let { data } = $props();
	const lang = $derived(data.lang);
	const fr = $derived(lang === 'fr');

	const param = (name: string) => {
		const v = Number(page.url.searchParams.get(name));
		return page.url.searchParams.has(name) && Number.isFinite(v) ? v : undefined;
	};
	const fixed = param('now');
	const offsetS = param('offset');
	const moment = new MapMoment(fixed ?? Math.floor(Date.now() / 1000));
	// The instant shown first: `?at=<minutes from now>`.
	const first = param('at');
	if (first != null) moment.selectTime(moment.now + first * 60);

	// The clock goes on, unless fixed.
	const clock =
		fixed == null ? setInterval(() => moment.setNow(Math.floor(Date.now() / 1000)), 30_000) : null;
	onDestroy(() => {
		if (clock) clearInterval(clock);
		moment.destroy();
	});

	// Four made-up layers: the radar's images every 5 minutes up to + 1 h, AROME-PI's every 15 minutes up to + 6 h, the
	// hourly ones up to + 48 h, and medium-range 6-hourly / daily steps up to + 14 d.
	const base = Math.floor(moment.now / 300) * 300;
	const range = (from: number, to: number, step: number) => {
		const out: number[] = [];
		for (let t = Math.ceil(from / step) * step; t <= to; t += step) out.push(t);
		return out;
	};
	const midEnd = base + 7 * 86_400;
	const noonFirst = Math.floor((midEnd - 12 * 3600) / 86_400) * 86_400 + 12 * 3600 + 86_400;
	const layers = [
		{ id: 'radar', name: 'PIAF', times: range(base - 1800, base + 3600, 300) },
		{ id: 'short', name: 'AROME-PI', times: range(base, base + 6 * 3600, 900) },
		{ id: 'hourly', name: 'AROME', times: range(base, base + 48 * 3600, 3600) },
		{
			id: 'extended',
			name: 'ARPEGE / IFS',
			times: [
				...range(base + 48 * 3600 + 6 * 3600, midEnd, 6 * 3600),
				...range(noonFirst, base + 14 * 86_400, 86_400)
			]
		}
	];
	moment.offer('radar', layers[0].times, { maxAgeS: 900 });
	moment.offer('short', layers[1].times);
	moment.offer('hourly', layers[2].times);
	moment.offer('extended', layers[3].times);
	const offset = $derived(offsetS ?? -new Date(moment.now * 1000).getTimezoneOffset() * 60);
</script>

<svelte:head>
	<title>{fr ? 'Règle du temps' : 'Ruler of time'} · Vigie</title>
	<meta name="robots" content="noindex" />
</svelte:head>

<div class="page">
	<h1>{fr ? 'Règle du temps' : 'Ruler of time'}</h1>
	<p class="lead">
		{fr
			? 'La règle qui ira sous la carte d’accueil, seule. Les quatre calques sont factices : ils montrent quelle image chaque sorte de calque recevrait.'
			: 'The ruler that will go under the home map, alone. The four layers are made up: they show which image each kind of layer would get.'}
	</p>

	<div class="frame">
		<div class="map">
			<ul>
				{#each layers as l (l.id)}
					{@const f = moment.frame(l.id)}
					<li data-layer={l.id}>
						<b>{l.id === 'radar' ? (fr ? 'Radar et PIAF' : 'Radar and PIAF') : l.name}</b>
						{#if f}
							{fr ? 'image de' : 'image of'} {clockTime(lang, f.t, offset)}
						{:else}
							<span class="none">{fr ? 'pas d’image ici' : 'no image here'}</span>
						{/if}
					</li>
				{/each}
			</ul>
		</div>
		<TimeRuler {lang} {moment} offsetS={offset} />
	</div>
</div>

<style>
	.page {
		max-width: 1400px;
		margin: 0 auto;
		padding: 16px var(--gutter-r) 32px var(--gutter);
	}
	h1 {
		margin: 0 0 4px;
		font: 600 26px/1.2 var(--font-display);
	}
	.lead {
		margin: 0 0 14px;
		color: var(--muted);
	}
	.frame {
		border: 1px solid var(--line);
		border-radius: 12px;
		overflow: hidden;
		background: var(--surface);
	}
	.map {
		height: 260px;
		padding: 14px;
		background: var(--map-water);
	}
	ul {
		display: inline-flex;
		flex-direction: column;
		gap: 4px;
		margin: 0;
		padding: 8px 12px;
		list-style: none;
		background: color-mix(in srgb, var(--surface) 92%, transparent);
		border: 1px solid var(--line);
		border-radius: 10px;
		font-size: 13px;
		font-variant-numeric: tabular-nums;
	}
	b {
		display: inline-block;
		min-width: 110px;
	}
	.none {
		color: var(--muted);
	}
	@media (max-width: 640px) {
		.page {
			padding-left: 0;
			padding-right: 0;
		}
		h1,
		.lead {
			padding: 0 var(--gutter-r) 0 var(--gutter);
		}
		.frame {
			border-radius: 0;
			border-left: 0;
			border-right: 0;
		}
		.map {
			height: 200px;
		}
	}
</style>
