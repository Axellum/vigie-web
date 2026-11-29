<script lang="ts">
	// The next 72 hours of a spot on one axis, in its card: a row per activity with the verdict of each hour (the best slot of the
	// chosen one framed), the swell (bars, with where it comes from and its height every 12 hours), the wind and its gusts (where it
	// comes from every 6 hours, green from the land, yellow along the coast, red from the sea), the tide (its high and low waters),
	// the nights shaded and the verdicts of the night faint and the hour of the verdicts as a line. Every value is the API's (`frieze.ts` places them); what it did not
	// give leaves a gap. The figures in words are in the card's details.
	import type { Activity, ActivityId, TideExtreme } from '#lib/activities.js';
	import { number } from '#lib/format.js';
	import type { Lang } from '#lib/i18n.js';
	import { hourLabel, surfText, type SurfHour } from '#lib/surf.js';
	import type { WindUnit } from './choice.js';
	import {
		FRIEZE_HOURS,
		friezeActivities,
		linePath,
		markHours,
		midnights,
		nights,
		scaleTop,
		verdictSpans,
		xOf,
		type Axis
	} from './frieze.js';
	import { seaText } from './text.js';
	import { KMH_PER_KN, windText } from './units.js';

	let {
		lang,
		hours,
		activities,
		chosen,
		sun,
		extremes,
		from,
		unit
	}: {
		lang: Lang;
		hours: SurfHour[];
		activities: Activity[];
		chosen: ActivityId;
		sun: { rise: number; set: number }[];
		extremes: TideExtreme[];
		/** When the forecast was made: the start of the frieze. */
		from: number;
		unit: WindUnit;
	} = $props();

	const t = (key: string, vars: Record<string, string | number> = {}) => seaText(lang, key, vars);

	const W = 440;
	const LEFT = 62;
	const ROW = 11;
	const axis = $derived<Axis>({
		from: Math.floor(from / 3600) * 3600,
		to: Math.floor(from / 3600) * 3600 + FRIEZE_HOURS * 3600,
		left: LEFT,
		right: W - 4
	});
	const x = (time: number) => xOf(axis, time);
	const hourW = $derived((axis.right - axis.left) / FRIEZE_HOURS);

	const acts = $derived(friezeActivities(activities, chosen));
	// The rows, from the top: the days, the activities, the swell, the wind, the tide.
	const ACT_TOP = 18;
	const swellTop = $derived(ACT_TOP + acts.length * (ROW + 4) + 14);
	const BAND = 34;
	const windTop = $derived(swellTop + BAND + 16);
	const tideTop = $derived(windTop + BAND + 16);
	const TIDE_H = 28;
	const H = $derived(tideTop + TIDE_H + 14);

	const inView = $derived(hours.filter((h) => h.t >= axis.from && h.t < axis.to));
	const swellMax = $derived(
		scaleTop(
			inView.map((h) => h.swell.height),
			1
		)
	);
	const windMax = $derived(
		scaleTop(
			inView.flatMap((h) => [h.wind.speed, h.wind.gust]),
			20
		)
	);
	const tides = $derived(inView.map((h) => h.tide?.height ?? null).filter((v): v is number => v != null));
	const tideLo = $derived(tides.length ? Math.min(...tides) : 0);
	const tideHi = $derived(tides.length ? Math.max(...tides) : 1);

	const windPath = $derived(
		linePath(
			axis,
			inView.map((h) => ({ t: h.t + 1800, v: h.wind.speed })),
			0,
			windMax,
			windTop,
			BAND
		)
	);
	const gustPath = $derived(
		linePath(
			axis,
			inView.map((h) => ({ t: h.t + 1800, v: h.wind.gust })),
			0,
			windMax,
			windTop,
			BAND
		)
	);
	const tidePath = $derived(
		linePath(
			axis,
			inView.map((h) => ({ t: h.t + 1800, v: h.tide?.height ?? null })),
			tideLo,
			tideHi,
			tideTop,
			TIDE_H
		)
	);
	const tideY = (h: number) => tideTop + TIDE_H - ((h - tideLo) / (tideHi - tideLo || 1)) * TIDE_H;

	const night = $derived(nights(sun, axis.from, axis.to));
	const midnight = $derived(midnights(axis.from, axis.to));
	const swellMarks = $derived(markHours(inView, axis.from, axis.to, 12));
	const windMarks = $derived(markHours(inView, axis.from, axis.to, 6));
	const chosenSlot = $derived(acts.find((a) => a.id === chosen)?.slot ?? null);

	const kmh = (v: number) => windText(lang, v / KMH_PER_KN, unit);
	const day = (time: number) =>
		new Intl.DateTimeFormat(lang === 'fr' ? 'fr-FR' : 'en-GB', {
			timeZone: 'Europe/Paris',
			weekday: 'short',
			day: 'numeric'
		}).format(time * 1000);
	const ACT_SHORT: Record<ActivityId, string> = {
		surf: 'frieze.surf',
		kite: 'frieze.kite',
		boat: 'frieze.boat',
		shore_fishing: 'frieze.fishing'
	};
</script>

<figure class="frieze">
	<svg viewBox="0 0 {W} {H}" role="img" aria-label={t('frieze.label')}>
		{#each night as n (n.start)}<rect
				class="night"
				x={x(n.start)}
				y="14"
				width={x(n.end) - x(n.start)}
				height={H - 26}
			/>{/each}
		{#each midnight as m (m)}
			<line class="midnight" x1={x(m)} x2={x(m)} y1="2" y2={H - 12} />
			{#if x(m) < axis.right - 30}<text class="day" x={x(m) + 3} y="11">{day(m)}</text>{/if}
		{/each}

		{#each acts as a, i (a.id)}
			{@const y = ACT_TOP + i * (ROW + 4)}
			<text class="label" class:on={a.id === chosen} x="0" y={y + 9}>{t(ACT_SHORT[a.id])}</text>
			<rect class="lane" x={axis.left} {y} width={axis.right - axis.left} height={ROW} />
			{#each verdictSpans(a, axis.from, axis.to) as s (s.start)}
				<rect
					class="v v-{s.verdict ?? 'none'}"
					class:dim={s.night}
					x={x(s.start)}
					{y}
					width={Math.max(0.5, x(s.end) - x(s.start) - 0.5)}
					height={ROW}
				/>
			{/each}
			{#if a.id === chosen && chosenSlot}
				<rect
					class="best"
					x={x(chosenSlot.start) - 1}
					y={y - 1.5}
					width={x(chosenSlot.end) - x(chosenSlot.start) + 2}
					height={ROW + 3}
					rx="2"
				/>
			{/if}
		{/each}

		<!-- The swell: one bar an hour, where it comes from and its height every 12 hours. -->
		<text class="label" x="0" y={swellTop + 10}>{surfText(lang, 'swell')}</text>
		<text class="scale" x="0" y={swellTop + 22}>{number(lang, swellMax, 1)} m</text>
		{#each inView as h (h.t)}
			{#if h.swell.height != null}
				{@const bh = (h.swell.height / swellMax) * BAND}
				<rect
					class="swell"
					x={x(h.t) + 0.3}
					y={swellTop + BAND - bh}
					width={Math.max(0.5, hourW - 0.6)}
					height={bh}
				/>
			{/if}
		{/each}
		{#each swellMarks as h (h.t)}
			{#if h.swell.height != null}
				<g transform="translate({x(h.t) + 6} {swellTop - 6})">
					{#if h.swell.from != null}<path
							class="arrow-swell"
							d="M0 -5L3.6 3.5L0 1.6L-3.6 3.5Z"
							transform="rotate({Math.round(h.swell.from + 180)})"
						/>{/if}
					<text class="mark" x="7" y="3.5">{number(lang, h.swell.height, 1)} m</text>
				</g>
			{/if}
		{/each}

		<!-- The wind: its speed as a line, its gusts dashed, where it comes from every 6 hours. -->
		<text class="label" x="0" y={windTop + 10}>{surfText(lang, 'wind')}</text>
		<text class="scale" x="0" y={windTop + 22}>{kmh(windMax)}</text>
		<path class="gust" d={gustPath} />
		<path class="wind" d={windPath} />
		{#each windMarks as h (h.t)}
			{#if h.wind.from != null}
				<path
					class="arrow-wind rel-{h.wind.relative ?? 'none'}"
					d="M0 5V-5M-3.2 -1.8L0 -5L3.2 -1.8"
					transform="translate({x(h.t) + 6} {windTop - 6}) rotate({Math.round(h.wind.from + 180)})"
				/>
			{/if}
		{/each}

		<!-- The tide: the curve of the hours, its high and low waters with their hour. -->
		<text class="label" x="0" y={tideTop + 10}>{surfText(lang, 'tide')}</text>
		<path class="tide" d={tidePath} />
		{#each extremes.filter((e) => e.t >= axis.from && e.t < axis.to && tides.length) as e (e.t)}
			{@const ex = x(e.t)}
			<circle class="ext" cx={ex} cy={tideY(e.height)} r="2.2" />
			{#if ex > axis.left + 12 && ex < axis.right - 12}
				<text class="mark ext-t" x={ex} y={e.kind === 'high' ? tideY(e.height) - 4 : tideY(e.height) + 10}
					>{hourLabel(lang, e.t)}</text
				>
			{/if}
		{/each}

		<line class="now" x1={axis.left} x2={axis.left} y1="14" y2={H - 12} />
	</svg>
	<figcaption class="keys small muted">
		<span><i class="k k-best"></i>{t('frieze.best')}</span>
		<span><i class="k k-night"></i>{t('frieze.night')}</span>
		<span><i class="k k-gust"></i>{surfText(lang, 'gusts')}</span>
		<span
			><i class="k k-off"></i>{surfText(lang, 'relative.offshore')} · <i class="k k-cross"></i>{surfText(
				lang,
				'relative.cross-shore'
			)} · <i class="k k-on"></i>{surfText(lang, 'relative.onshore')}</span
		>
	</figcaption>
</figure>

<style>
	.frieze {
		margin: 0;
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	svg {
		width: 100%;
		height: auto;
		display: block;
		overflow: visible;
	}
	.night {
		fill: color-mix(in srgb, var(--ink) 9%, transparent);
	}
	.midnight {
		stroke: var(--line);
	}
	.day,
	.label,
	.scale,
	.mark {
		font-family: var(--font-body);
	}
	.day {
		font-size: 11px;
		font-weight: 600;
		fill: var(--muted);
	}
	.label {
		font-size: 11.5px;
		font-weight: 600;
		fill: var(--muted);
	}
	.label.on {
		fill: var(--ink);
	}
	.scale {
		font-size: 10px;
		fill: var(--muted);
	}
	.mark {
		font-size: 10.5px;
		font-weight: 600;
		fill: var(--ink);
		font-variant-numeric: tabular-nums;
	}
	.ext-t {
		text-anchor: middle;
		font-weight: 500;
		fill: var(--muted);
	}
	.lane {
		fill: color-mix(in srgb, var(--ink) 6%, transparent);
	}
	.v-good {
		fill: var(--sev-green);
	}
	.v-possible {
		fill: var(--sev-yellow);
	}
	.v-poor {
		fill: var(--sev-red);
		opacity: 0.75;
	}
	.v-none {
		fill: transparent;
	}
	/* The hours of the night: the verdict is the API's, but nobody goes then; drawn faint. */
	.v.dim {
		opacity: 0.3;
	}
	.best {
		fill: none;
		stroke: var(--ink);
		stroke-width: 1.5;
	}
	.swell {
		fill: var(--accent);
		opacity: 0.8;
	}
	.arrow-swell {
		fill: var(--accent);
	}
	.wind,
	.gust,
	.tide {
		fill: none;
		stroke-linejoin: round;
		stroke-linecap: round;
	}
	.wind {
		stroke: var(--ink);
		stroke-width: 1.8;
	}
	.gust {
		stroke: var(--muted);
		stroke-width: 1.2;
		stroke-dasharray: 3 3;
	}
	.arrow-wind {
		fill: none;
		stroke-width: 1.8;
		stroke-linecap: round;
		stroke-linejoin: round;
		stroke: var(--muted);
	}
	.rel-offshore {
		stroke: var(--sev-green);
	}
	.rel-cross-shore {
		stroke: var(--sev-yellow);
	}
	.rel-onshore {
		stroke: var(--sev-red);
	}
	.tide {
		stroke: var(--accent);
		stroke-width: 2;
	}
	.ext {
		fill: var(--accent);
	}
	.now {
		stroke: var(--ink);
		stroke-width: 2;
	}
	.keys {
		display: flex;
		flex-wrap: wrap;
		gap: 2px 12px;
	}
	.keys span {
		display: inline-flex;
		align-items: center;
		gap: 4px;
	}
	.k {
		display: inline-block;
		width: 14px;
		height: 8px;
		border-radius: 2px;
	}
	.k-best {
		border: 1.5px solid var(--ink);
	}
	.k-night {
		background: color-mix(in srgb, var(--ink) 14%, transparent);
	}
	.k-gust {
		height: 0;
		border-top: 1.5px dashed var(--muted);
	}
	.k-off,
	.k-cross,
	.k-on {
		width: 8px;
		border-radius: 50%;
	}
	.k-off {
		background: var(--sev-green);
	}
	.k-cross {
		background: var(--sev-yellow);
	}
	.k-on {
		background: var(--sev-red);
	}
</style>
