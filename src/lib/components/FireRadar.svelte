<script lang="ts">
	// The fires seen by satellite around a place, as a radar: rings at 10, 25 and the radius of the API's count, each
	// detection of the last 24 hours placed by distance and bearing, coloured by age, sized by power; beside it the nearest,
	// the strongest and the latest pass. The detections are read from the map's own tiles (`/data/fires/dots/…`), so they
	// cost the API nothing more. Without any detection: the API's count, said plainly. Never an alert (the note says why).
	import Time from '#lib/components/Time.svelte';
	import {
		dotRadius,
		dotTilesAround,
		fireAge,
		firesAround,
		radarSummary,
		satelliteName,
		type RadarFire
	} from '#lib/fireRadar.js';
	import { number } from '#lib/format.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import type { FireTile, PointWeather } from '#lib/types.js';

	let {
		lang,
		fires,
		lat,
		lon,
		now = Math.floor(Date.now() / 1000)
	}: {
		lang: Lang;
		fires: NonNullable<PointWeather['fires']>;
		lat: number;
		lon: number;
		now?: number;
	} = $props();
	const tr = $derived(translator(lang));
	const radius = $derived(fires.radiusKm ?? 50);
	const km = $derived(number(lang, radius, 0));

	let dots = $state<RadarFire[] | null>(null);
	$effect(() => {
		dots = null;
		if (!fires.count) return;
		const tiles = dotTilesAround(lat, lon, radius);
		let gone = false;
		Promise.all(
			tiles.map(([x, y]) =>
				fetch(`/data/fires/dots/${x}_${y}.json`)
					.then((r) => (r.ok ? (r.json() as Promise<FireTile>) : null))
					.catch(() => null)
			)
		).then((answers) => {
			if (gone) return;
			const features = answers.flatMap((a) => a?.features.features ?? []);
			dots = firesAround(features, lat, lon, radius);
		});
		return () => (gone = true);
	});
	const summary = $derived(dots ? radarSummary(dots) : null);

	const S = 220,
		C = S / 2;
	const k = $derived((C - 14) / radius);
	const rings = $derived([radius, 25, 10].filter((r, i) => i === 0 || r < radius));
	// The oldest first, so that the latest sit on top.
	const drawn = $derived(dots ? [...dots].sort((a, b) => a.t - b.t) : []);
</script>

<div class="fires">
	{#if fires.count === 0}
		<p class="none"><span class="sat" aria-hidden="true"></span>{tr('w.firesNone', { km })}</p>
	{:else}
		<!-- An unknown count is left out with its words. -->
		{#if fires.count != null}<p class="count">
				<b>{fires.count}</b>
				{tr('fireRadar.count', { km })}
			</p>{/if}
		<div class="radar">
			<svg viewBox="0 0 {S} {S}" width={S} height={S} role="img" aria-label={tr('fireRadar.label', { km })}>
				<rect width={S} height={S} rx="10" class="bg" />
				{#each rings as r (r)}
					<circle cx={C} cy={C} r={r * k} class="ring" class:outer={r === radius} />
					<text x={C + r * k * 0.71 + 3} y={C - r * k * 0.71} class="lbl">{number(lang, r, 0)} km</text>
				{/each}
				<text x={C} y="11" class="lbl n">{tr('fireRadar.north')}</text>
				{#each drawn as f (f.t + ':' + f.dx + ':' + f.dy)}
					<circle cx={C + f.dx * k} cy={C - f.dy * k} r={dotRadius(f.frp)} class="dot {fireAge(f.t, now)}" />
				{/each}
				<circle cx={C} cy={C} r="5" class="here" />
			</svg>
			<div class="facts">
				{#if summary}
					<div><b>{number(lang, summary.nearestKm, 1)} km</b><span>{tr('w.firesNearest')}</span></div>
					{#if summary.maxFrp != null}
						<div><b>{number(lang, summary.maxFrp, 0)} MW</b><span>{tr('fireRadar.strongest')}</span></div>
					{/if}
					<div>
						<b><Time {lang} unix={summary.latest.t} /></b>
						<span
							>{summary.latest.sat
								? tr('fireRadar.latestBy', { sat: satelliteName(summary.latest.sat) ?? '' })
								: tr('fireRadar.latest')}</span
						>
					</div>
				{:else if dots}
					<span class="muted small">{tr('fireRadar.noDots')}</span>
				{:else}
					<span class="muted small">{tr('fireRadar.loading')}</span>
				{/if}
				<ul class="legend">
					<li><i class="lt6"></i>{tr('fireRadar.lt6')}</li>
					<li><i class="lt12"></i>{tr('fireRadar.lt12')}</li>
					<li><i class="lt24"></i>{tr('fireRadar.lt24')}</li>
					<li class="muted">{tr('fireRadar.size')}</li>
				</ul>
			</div>
		</div>
	{/if}
	<p class="muted small">{tr('fires.notAlert')}</p>
</div>

<style>
	.fires {
		display: flex;
		flex-direction: column;
		gap: 0.5rem;
		--lt6: #ef5b4c;
		--lt12: #f39a3c;
		--lt24: #e7c63a;
	}
	p {
		margin: 0;
	}
	.none {
		display: flex;
		align-items: center;
		gap: 0.5rem;
	}
	.sat {
		flex: 0 0 auto;
		width: 22px;
		height: 22px;
		border-radius: 50%;
		background: var(--sev-green);
		mask: radial-gradient(circle, transparent 5px, #000 5.5px);
		opacity: 0.8;
	}
	.count b {
		font: 600 1.4rem var(--font-display);
		color: var(--fire);
	}
	.radar {
		display: flex;
		gap: 0.8rem;
		flex-wrap: wrap;
	}
	.bg {
		fill: var(--bg);
	}
	.ring {
		fill: none;
		stroke: var(--line);
		stroke-dasharray: 3 3;
	}
	.ring.outer {
		stroke-dasharray: none;
	}
	.lbl {
		font-size: 10px;
		fill: var(--muted);
	}
	.n {
		text-anchor: middle;
	}
	.dot {
		fill-opacity: 0.85;
		stroke: var(--bg);
		stroke-width: 1;
	}
	.dot.lt6 {
		fill: var(--lt6);
	}
	.dot.lt12 {
		fill: var(--lt12);
	}
	.dot.lt24 {
		fill: var(--lt24);
	}
	.here {
		fill: var(--accent);
		stroke: var(--surface);
		stroke-width: 2;
	}
	.facts {
		display: flex;
		flex-direction: column;
		gap: 0.45rem;
		min-width: 9rem;
		flex: 1;
	}
	.facts b {
		display: block;
		font: 600 1.15rem var(--font-display);
	}
	.facts span {
		color: var(--muted);
		font-size: 0.82rem;
	}
	.legend {
		list-style: none;
		margin: 0.2rem 0 0;
		padding: 0;
		font-size: 0.82rem;
		display: flex;
		flex-direction: column;
		gap: 0.15rem;
	}
	.legend i {
		display: inline-block;
		width: 10px;
		height: 10px;
		border-radius: 50%;
		margin-right: 0.35rem;
	}
	.legend i.lt6 {
		background: var(--lt6);
	}
	.legend i.lt12 {
		background: var(--lt12);
	}
	.legend i.lt24 {
		background: var(--lt24);
	}
	.small {
		font-size: 0.85rem;
	}
</style>
