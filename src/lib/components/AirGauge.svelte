<script lang="ts">
	// The air of a place drawn: the European index on a half gauge in the EEA's colours, each pollutant as a bar against the
	// WHO's guideline (a white mark), and the next three days of the index as a curve over its bands, with the cleanest and
	// the least clean hour. Every value comes from the API (`air_quality`, `air_hourly`); one it did not give is left out.
	import {
		AQI_BANDS,
		AQI_GAUGE_MAX,
		aqiAhead,
		aqiColour,
		bestAndWorst,
		gaugePoint,
		pollutantsNow
	} from '#lib/airGauge.js';
	import { number } from '#lib/format.js';
	import { translator, type Key, type Lang } from '#lib/i18n.js';
	import type { AirHourlyPoint, PointWeather } from '#lib/types.js';
	import { aqiBand } from '#lib/weatherCharts.js';

	let {
		lang,
		air,
		hourly = null,
		now = Math.floor(Date.now() / 1000)
	}: {
		lang: Lang;
		air: NonNullable<PointWeather['air']>;
		hourly?: AirHourlyPoint[] | null;
		now?: number;
	} = $props();
	const tr = $derived(translator(lang));
	const LOCALE = { fr: 'fr-FR', en: 'en-GB' } as const;

	const eaqi = $derived(air.eaqi);
	const band = $derived(eaqi == null ? null : aqiBand(eaqi));
	const colour = $derived(eaqi == null ? 'var(--muted)' : aqiColour(eaqi));
	const pollutants = $derived(pollutantsNow(air, hourly ?? [], now));
	const ahead = $derived(aqiAhead(hourly ?? [], now));
	const extremes = $derived(bestAndWorst(ahead));

	// --- the half gauge
	const GW = 150,
		CX = GW / 2,
		CY = GW / 2,
		R = GW / 2 - 10;
	const arcs = $derived(
		AQI_BANDS.filter((b) => b.from < AQI_GAUGE_MAX).map((b, i, all) => {
			const to = Math.min(AQI_GAUGE_MAX, all[i + 1]?.from ?? AQI_GAUGE_MAX);
			const [x0, y0] = gaugePoint(b.from, CX, CY, R);
			const [x1, y1] = gaugePoint(to, CX, CY, R);
			return { d: `M${x0} ${y0}A${R} ${R} 0 0 1 ${x1} ${y1}`, colour: b.colour };
		})
	);
	const needle = $derived(eaqi == null ? null : gaugePoint(eaqi, CX, CY, R - 16));

	// --- the curve of the next three days
	const W = 400,
		H = 84,
		TOP_AQI = 80;
	const y = (v: number) => H - (Math.min(v, TOP_AQI) / TOP_AQI) * (H - 4);
	const x = (t: number) =>
		ahead.length < 2 ? 0 : ((t - ahead[0].t) / (ahead[ahead.length - 1].t - ahead[0].t)) * W;
	const path = $derived(
		ahead.map((h, i) => `${i ? 'L' : 'M'}${x(h.t).toFixed(1)} ${y(h.eaqi).toFixed(1)}`).join('')
	);
	const days = $derived.by(() => {
		const fmt = new Intl.DateTimeFormat(LOCALE[lang], { weekday: 'short' });
		return ahead
			.filter((h, i) => i > 0 && new Date(h.t * 1000).getHours() === 0)
			.map((h) => ({ x: x(h.t), label: fmt.format(new Date(h.t * 1000)) }));
	});
	const when = (t: number) =>
		new Intl.DateTimeFormat(LOCALE[lang], { weekday: 'short', hour: '2-digit', minute: '2-digit' }).format(
			new Date(t * 1000)
		);
	const POLLUTANT_NAME = {
		pm25: 'air.pm25',
		pm10: 'air.pm10',
		nitrogenDioxide: 'air.no2',
		ozone: 'air.ozone'
	} as const satisfies Record<string, Key>;
	// A bar goes to 1.5 times the guideline; the mark of the guideline sits at two thirds.
	const BAR_TOP = 1.5;
	const barColour = (ratio: number) =>
		ratio < 0.5 ? 'var(--sev-green)' : ratio < 1 ? 'var(--sev-yellow)' : 'var(--sev-red)';
</script>

<div class="air">
	<div class="head">
		<svg class="gauge" viewBox="0 0 {GW} {CY + 10}" width={GW} height={CY + 10} aria-hidden="true">
			{#each arcs as a (a.d)}
				<path d={a.d} stroke={a.colour} stroke-width="11" fill="none" />
			{/each}
			{#if needle}
				<line x1={CX} y1={CY} x2={needle[0]} y2={needle[1]} class="needle" />
				<circle cx={CX} cy={CY} r="5" class="hub" />
			{/if}
		</svg>
		<div class="index">
			{#if eaqi != null}<span class="big" style:--c={colour}>{number(lang, eaqi, 0)}</span>{/if}
			{#if band}<span class="band" style:--c={colour}>{tr(`wc.air.band.${band}` as Key)}</span>{/if}
			<span class="muted small">{tr('air.eaqiScale')}</span>
			{#if air.usAqi != null}<span class="small">{tr('air.usAqi', { v: number(lang, air.usAqi, 0) })}</span
				>{/if}
		</div>
	</div>

	{#if pollutants.length}
		<ul class="bars">
			{#each pollutants as p (p.key)}
				<li>
					<span class="name">{tr(POLLUTANT_NAME[p.key])}</span>
					<span class="track" aria-hidden="true">
						<span
							class="fill"
							style:width="{(Math.min(p.ratio, BAR_TOP) / BAR_TOP) * 100}%"
							style:background={barColour(p.ratio)}
						></span>
						<span class="who" style:left="{(1 / BAR_TOP) * 100}%"></span>
					</span>
					<span class="data">{number(lang, p.value, 1)} <small>µg/m³</small></span>
				</li>
			{/each}
		</ul>
		<p class="muted small">{tr('air.whoNote')}</p>
	{/if}
	{#if air.dust != null && air.dust > 0}
		<p class="small">{tr('air.dust', { v: number(lang, air.dust, 1) })}</p>
	{/if}

	{#if ahead.length >= 2}
		<h4>{tr('air.ahead')}</h4>
		<svg class="curve" viewBox="0 0 {W} {H + 16}" aria-hidden="true">
			{#each AQI_BANDS.filter((b) => b.from < TOP_AQI) as b, i (b.band)}
				{@const top = Math.min(TOP_AQI, AQI_BANDS[i + 1]?.from ?? TOP_AQI)}
				<rect x="0" y={y(top)} width={W} height={y(b.from) - y(top)} fill={b.colour} opacity="0.14" />
			{/each}
			{#each days as d (d.x)}
				<line x1={d.x} x2={d.x} y1="0" y2={H} class="day" />
				{#if d.x < W - 30}<text x={d.x + 3} y={H + 13} class="lbl">{d.label}</text>{/if}
			{/each}
			<path d={path} class="line" />
			<circle cx={x(ahead[0].t)} cy={y(ahead[0].eaqi)} r="4" class="dot" />
		</svg>
		{#if extremes}
			<p class="muted small">
				{tr('air.bestWorst', {
					best: when(extremes.best.t),
					bv: number(lang, extremes.best.eaqi, 0),
					worst: when(extremes.worst.t),
					wv: number(lang, extremes.worst.eaqi, 0)
				})}
			</p>
		{/if}
	{/if}
</div>

<style>
	.air {
		display: flex;
		flex-direction: column;
		gap: 0.45rem;
	}
	.head {
		display: flex;
		align-items: center;
		gap: 0.9rem;
	}
	.gauge {
		flex: 0 0 auto;
	}
	.needle {
		stroke: var(--ink);
		stroke-width: 3;
		stroke-linecap: round;
	}
	.hub {
		fill: var(--ink);
	}
	.index {
		display: flex;
		flex-direction: column;
		gap: 0.1rem;
	}
	.big {
		font: 600 2.4rem/1 var(--font-display);
		color: var(--ink);
		border-left: 5px solid var(--c);
		padding-left: 0.4rem;
	}
	.band {
		font-weight: 600;
	}
	.bars {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: 0.3rem;
	}
	.bars li {
		display: grid;
		grid-template-columns: 6.5rem 1fr 6rem;
		align-items: center;
		gap: 0.5rem;
		font-size: 0.9rem;
	}
	.name {
		color: var(--muted);
	}
	.track {
		position: relative;
		height: 10px;
		border-radius: 5px;
		background: var(--line);
	}
	.fill {
		position: absolute;
		inset: 0 auto 0 0;
		border-radius: 5px;
	}
	.who {
		position: absolute;
		top: -3px;
		bottom: -3px;
		width: 2px;
		background: var(--ink);
	}
	.data {
		text-align: right;
		font-family: var(--font-data);
		font-size: 0.85rem;
	}
	.data small {
		color: var(--muted);
	}
	h4 {
		margin: 0.3rem 0 0;
		font-size: 0.8rem;
		letter-spacing: 0.05em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.curve {
		width: 100%;
		height: auto;
	}
	.line {
		fill: none;
		stroke: var(--ink);
		stroke-width: 2;
		vector-effect: non-scaling-stroke;
	}
	.dot {
		fill: var(--ink);
	}
	.day {
		stroke: var(--line);
		vector-effect: non-scaling-stroke;
	}
	.lbl {
		font-size: 11px;
		fill: var(--muted);
	}
	.small {
		font-size: 0.85rem;
	}
	p {
		margin: 0;
	}
</style>
