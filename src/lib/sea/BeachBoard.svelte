<script lang="ts">
	// The head of a spot's page, as the sketch "Mer B": the scene of the hour shown (its sea, its tide, its wind, its rating),
	// the rose of its swells against the open sea of the beach, three day cards that choose the day, the day's tide in a
	// 24-hour loupe and its hours every three hours. Choosing a day or an hour moves every part together. A value the API did
	// not give is left out; where the tide service stops, the loupe draws the tide of the forecast's hours.
	import { number, shortDay as dayOf } from '#lib/format.js';
	import { rounded } from '#lib/rounded.js';
	import {
		atLocalHour,
		beachDays,
		dayTide,
		everyThreeHours,
		localHour,
		midnightOf,
		nearestHour
	} from '#lib/sea/beachBoard.js';
	import {
		compass,
		dayLabel,
		hourLabel,
		share,
		surfText,
		type SurfForecast,
		type SurfHour
	} from '#lib/surf.js';
	import type { TideCurve } from '#lib/tides.js';
	import type { Lang } from '#lib/i18n.js';
	import { CARDINALS, inSentence, LOCALE } from '#lib/langRules.js';

	let {
		lang,
		forecast: f,
		tides,
		now
	}: { lang: Lang; forecast: SurfForecast; tides: TideCurve | null; now: number } = $props();

	const days = $derived(beachDays(f.hours, tides));
	let picked = $state<number | null>(null);
	const hour = $derived(
		f.hours.find((h) => h.t === picked) ?? nearestHour(days[0]?.hours ?? f.hours, now) ?? null
	);
	const day = $derived(days.find((d) => d.hours.some((h) => h.t === hour?.t)) ?? days[0] ?? null);
	const tide = $derived(day ? dayTide(day, tides) : null);
	const columns = $derived(day ? everyThreeHours(day) : []);

	/** Another day: the same hour of it, else the hour of it nearest to that one (its first, on a day that starts late). */
	function pickDay(i: number) {
		const d = days[i];
		const at = hour ? localHour(hour.t) : 12;
		picked = nearestHour(d.hours, atLocalHour(midnightOf(d.t), at))?.t ?? null;
	}

	/** « Sam 19 », for the day cards of a phone (the month is in the heading of the scene and of the loupe). */
	const shortDay = (t: number) => dayOf(lang, new Date(t * 1000), 'Europe/Paris');
	const fmt = (v: number, digits = 1) => number(lang, v, digits);
	// A height unknown is nothing, never a dash (« aucun tiret pour une valeur inconnue »): its line leaves it out.
	const m = (v: number | null, digits = 1) => (v == null ? '' : `${fmt(v, digits)} m`);
	// A height of the tide with its sign, none for one written 0 (-0.004 m is « 0,00 m », never « −0,00 m »).
	const signed = (v: number) => {
		const r = rounded(v, 2);
		return `${r > 0 ? '+' : r < 0 ? '−' : ''}${Math.abs(r).toLocaleString(LOCALE[lang], { minimumFractionDigits: 2, maximumFractionDigits: 2 })} m`;
	};
	const dot = (parts: (string | null | false)[]) => parts.filter(Boolean).join(' · ');
	const swellOf = (sw: SurfHour['swell'], digits = 1) =>
		dot([
			m(sw.height, digits),
			sw.period != null && `${fmt(sw.period, 0)} s`,
			sw.from != null && compass(lang, sw.from)
		]);
	/** The gusts and the estimated coefficients of a day card. */
	const dayExtra = (d: (typeof days)[number]) =>
		dot([
			d.gustMax != null && `${surfText(lang, 'gusts')} ${fmt(d.gustMax, 0)} km/h`,
			d.coefficients.length > 0 && `${surfText(lang, 'coefEst')} ${d.coefficients.join(' · ')}`
		]);
	// The line under the big figure, and the two pills of the scene ([before, figure, after]).
	const seaLine = $derived(
		hour
			? dot([
					inSentence(lang, surfText(lang, hour.waves.height != null ? 'seaWaves' : 'swell')),
					hour.waves.height != null &&
						hour.swell.height != null &&
						`${inSentence(lang, surfText(lang, 'swell'))} ${m(hour.swell.height)}`,
					hour.swell.period != null && `${fmt(hour.swell.period, 0)} s`,
					hour.swell.from != null && compass(lang, hour.swell.from)
				])
			: ''
	);
	const tidePill = $derived.by((): [string, string, string] | null => {
		if (!hour?.tide) return null;
		const next = nextExtreme
			? ` (${surfText(lang, nextExtreme.kind === 'high' ? 'hw' : 'lw')} ${hourLabel(lang, nextExtreme.t)})`
			: '';
		return [
			`${surfText(lang, 'tide')} ${surfText(lang, `trend.${hour.tide.trend}`)} · `,
			signed(hour.tide.height),
			next
		];
	});
	const windPill = $derived.by((): [string, string] | null => {
		if (!hour || hour.wind.speed == null) return null;
		const said = hour.wind.relative ? ` ${surfText(lang, `relative.${hour.wind.relative}`)}` : '';
		const gust = hour.wind.gust != null ? ` / ${fmt(hour.wind.gust, 0)}` : '';
		return [`${surfText(lang, 'wind')}${said} · `, `${fmt(hour.wind.speed, 0)}${gust} km/h`];
	});
	/** The sea as a whole when the API gives it, else its main swell. */
	const sea = $derived(hour ? (hour.waves.height != null ? hour.waves : hour.swell) : null);

	// --- the loupe
	const W = 1000,
		H = 150,
		PAD = 18;
	const span = $derived.by(() => {
		if (!tide) return null;
		const hs = [...tide.points.map((p) => p[1]), ...tide.extremes.map((e) => e.h)];
		const lo = Math.min(...hs),
			hi = Math.max(...hs);
		return { lo, hi: hi === lo ? lo + 1 : hi };
	});
	const x = (t: number) => (tide ? ((t - tide.from) / (tide.to - tide.from)) * W : 0);
	const y = (h: number) => (span ? PAD + (1 - (h - span.lo) / (span.hi - span.lo)) * (H - 2 * PAD) : 0);
	const line = $derived(
		tide
			? tide.points.map(([t, h], i) => `${i ? 'L' : 'M'}${x(t).toFixed(1)} ${y(h).toFixed(1)}`).join('')
			: ''
	);
	/** The height of the curve at `t`, between its two nearest points; null outside it. */
	function tideAt(t: number): number | null {
		const ps = tide?.points ?? [];
		for (let i = 1; i < ps.length; i++)
			if (ps[i][0] >= t && ps[i - 1][0] <= t) {
				const [t0, h0] = ps[i - 1],
					[t1, h1] = ps[i];
				return t1 === t0 ? h1 : h0 + ((h1 - h0) * (t - t0)) / (t1 - t0);
			}
		return null;
	}
	const cursor = $derived(hour && tide && hour.t >= tide.from && hour.t <= tide.to ? hour.t : null);
	const cursorH = $derived(cursor == null ? null : tideAt(cursor));
	// The next high or low water within a tide cycle of the hour shown, never one of a curve read on another day.
	const nextExtreme = $derived(
		hour ? ((tides?.extremes ?? []).find((e) => e.t > hour.t && e.t - hour.t <= 13 * 3600) ?? null) : null
	);

	// --- the rose: where the swells and the wind come from, over the open sea of the beach
	const R = 52;
	const tip = (deg: number, r = R - 6): [number, number] => {
		const a = (deg * Math.PI) / 180;
		return [60 + Math.sin(a) * r, 60 - Math.cos(a) * r];
	};
	const sector = (a: number, b: number) => {
		// The whole horizon: a circle (its two ends would meet and draw nothing).
		if (Math.abs(b - a) >= 360)
			return `M${60 - R} 60a${R} ${R} 0 1 0 ${2 * R} 0a${R} ${R} 0 1 0 ${-2 * R} 0Z`;
		const [x0, y0] = tip(a, R);
		const [x1, y1] = tip(b, R);
		const wide = (b - a + 360) % 360 > 180 ? 1 : 0;
		return `M60 60L${x0.toFixed(1)} ${y0.toFixed(1)}A${R} ${R} 0 ${wide} 1 ${x1.toFixed(1)} ${y1.toFixed(1)}Z`;
	};
	// One scale for the three days: the same swell draws the same bar whatever the day.
	const tallest = $derived(Math.max(0.1, ...days.flatMap((d) => d.hours.map((h) => h.swell.height ?? 0))));
</script>

{#if hour && day && sea}
	<div class="beach" data-testid="beach-board">
		<section class="scene" aria-labelledby="beach-now">
			<h2 id="beach-now" class="kicker" aria-live="polite">
				{dayLabel(lang, hour.t)} · {hourLabel(lang, hour.t)}
			</h2>
			<p class="big">
				<b class="data">{m(sea.height)}</b>
				<span>{seaLine}</span>
			</p>
			<p class="pills">
				{#if tidePill}<span class="pill">{tidePill[0]}<b class="data">{tidePill[1]}</b>{tidePill[2]}</span
					>{/if}
				{#if windPill}<span class="pill">{windPill[0]}<b class="data">{windPill[1]}</b></span>{/if}
			</p>
			{#if hour.rating}
				<p
					class="rating"
					title={surfText(lang, 'points', { points: hour.rating.points, outOf: hour.rating.outOf })}
				>
					<span>{surfText(lang, 'rating')}</span>
					<b class="data">{hour.rating.points} / {hour.rating.outOf}</b>
					<span class="meter" aria-hidden="true"
						><span style:width="{(share(hour.rating) ?? 0) * 100}%"></span></span
					>
				</p>
			{/if}
		</section>

		<section class="rose" aria-labelledby="beach-rose">
			<h3 id="beach-rose">{surfText(lang, 'roseTitle', { hour: hourLabel(lang, hour.t) })}</h3>
			<svg viewBox="-6 -6 132 132" width="124" height="124" aria-hidden="true">
				<circle cx="60" cy="60" r={R} class="ring" />
				{#each f.spot.openWaterSectors ?? [] as [a, b] (`${a}-${b}`)}
					<path d={sector(a, b)} class="open" />
				{/each}
				{#each CARDINALS[lang] as l, i (l)}
					{@const [lx, ly] = tip(i * 90, R + 0.5)}
					<text x={lx} y={ly + 3.5} class="card">{l}</text>
				{/each}
				{#if hour.secondary.from != null && hour.secondary.height != null}
					{@const [sx, sy] = tip(hour.secondary.from)}
					<line x1="60" y1="60" x2={sx} y2={sy} class="sec" />
				{/if}
				{#if hour.wind.from != null}
					{@const [wx, wy] = tip(hour.wind.from, R - 18)}
					<line x1="60" y1="60" x2={wx} y2={wy} class="wnd" />
				{/if}
				{#if hour.swell.from != null}
					{@const [px, py] = tip(hour.swell.from)}
					<line x1="60" y1="60" x2={px} y2={py} class="pri" />
					<circle cx={px} cy={py} r="4" class="pri-dot" />
				{/if}
			</svg>
			<dl>
				<div>
					<dt><i class="k pri"></i>{surfText(lang, 'swell')}</dt>
					<dd class="data">{swellOf(hour.swell)}</dd>
				</div>
				{#if hour.secondary.height != null}
					<div>
						<dt><i class="k sec"></i>{surfText(lang, 'secondary')}</dt>
						<dd class="data">{swellOf(hour.secondary, 2)}</dd>
					</div>
				{/if}
				{#if hour.wind.from != null || hour.wind.speed != null}
					<div>
						<dt><i class="k wnd"></i>{surfText(lang, 'wind')}</dt>
						<dd class="data">
							{dot([
								hour.wind.speed != null && `${fmt(hour.wind.speed, 0)} km/h`,
								hour.wind.from != null && compass(lang, hour.wind.from)
							])}
						</dd>
					</div>
				{/if}
				{#if hour.windWave != null}
					<div>
						<dt><i class="k none"></i>{surfText(lang, 'windSea')}</dt>
						<dd class="data">{m(hour.windWave)}</dd>
					</div>
				{/if}
				{#if hour.power != null}
					<div>
						<dt>{surfText(lang, 'power')}</dt>
						<dd class="data">{fmt(hour.power, 0)} kW/m</dd>
					</div>
				{/if}
			</dl>
		</section>

		<div class="days" role="group" aria-label={surfText(lang, 'daysPick')}>
			{#each days as d, i (d.key)}
				<button type="button" class="day" aria-pressed={d.key === day.key} onclick={() => pickDay(i)}>
					<b><span class="long">{dayLabel(lang, d.t)}</span><span class="short">{shortDay(d.t)}</span></b>
					{#if d.swellMin != null && d.swellMax != null}
						<span class="data swell">{fmt(d.swellMin)} → {m(d.swellMax)}</span>
					{/if}
					{#if dayExtra(d)}<span class="muted small extra">{dayExtra(d)}</span>{/if}
				</button>
			{/each}
		</div>

		<section class="loupe" aria-labelledby="beach-loupe">
			<header>
				<h3 id="beach-loupe">{surfText(lang, 'loupe', { day: dayLabel(lang, day.t) })}</h3>
				{#if tide?.extremes.length}
					<p class="data small muted">
						{#each tide.extremes as e, i (e.t)}{i ? ' · ' : ''}{surfText(
								lang,
								e.kind === 'high' ? 'hw' : 'lw'
							)}
							{hourLabel(lang, e.t)} ({signed(e.h)}){/each}
					</p>
				{/if}
			</header>
			{#if tide && span}
				<div class="plot">
					<svg viewBox="0 0 {W} {H}" class="curve" aria-hidden="true" preserveAspectRatio="none">
						<path d="{line}L{x(tide.points.at(-1)![0])} {H}L{x(tide.points[0][0])} {H}Z" class="area" />
						<path d={line} class="line" vector-effect="non-scaling-stroke" />
						{#if cursor != null}
							<line
								x1={x(cursor)}
								x2={x(cursor)}
								y1="0"
								y2={H}
								class="cursor"
								vector-effect="non-scaling-stroke"
							/>
						{/if}
					</svg>
					<!-- The dots in HTML: round however wide the curve is drawn. -->
					{#each tide.extremes as e (e.t)}
						<span class="dot ext" style:left="{x(e.t) / 10}%" style:top="{(y(e.h) / H) * 100}%"></span>
					{/each}
					{#if cursor != null && cursorH != null}
						<span class="dot cur" style:left="{x(cursor) / 10}%" style:top="{(y(cursorH) / H) * 100}%"></span>
					{/if}
				</div>
				<div class="hours-axis" aria-hidden="true">
					{#each [0, 3, 6, 9, 12, 15, 18, 21] as hh (hh)}
						<span class="data" style:left="{x(atLocalHour(tide.from, hh)) / 10}%">{hh} h</span>
					{/each}
				</div>
				{#if tide.fromHours}
					<p class="muted small">
						{surfText(lang, tide.extremes.length ? 'loupePartlyHours' : 'loupeFromHours')}
					</p>
				{/if}
				<p class="muted small">{surfText(lang, 'tideNote')}</p>
			{:else}
				<p class="muted small">{surfText(lang, 'noTide')}</p>
			{/if}
			<ol class="cols" aria-label={surfText(lang, 'everyThree')}>
				{#each columns as h (h.t)}
					<li>
						<button type="button" aria-pressed={h.t === hour.t} onclick={() => (picked = h.t)}>
							<span class="data">{hourLabel(lang, h.t)}</span>
							<span class="bar" aria-hidden="true"
								>{#if h.swell.height != null}<span
										style:height="{Math.round((h.swell.height / tallest) * 100)}%"
									></span>{/if}</span
							>
							<b class="data">{m(h.swell.height)}</b>
							{#if h.swell.period != null}<span class="muted small data">{fmt(h.swell.period, 0)} s</span
								>{/if}
							{#if h.wind.speed != null}<span class="small data"
									>{fmt(h.wind.speed, 0)}{#if h.wind.gust != null}/{fmt(h.wind.gust, 0)}{/if}</span
								>{/if}
							{#if h.rating}<span class="score data">{h.rating.points}/{h.rating.outOf}</span>{/if}
						</button>
					</li>
				{/each}
			</ol>
		</section>
	</div>
{/if}

<style>
	.beach {
		display: grid;
		gap: 12px;
		grid-template-columns: minmax(0, 1.75fr) minmax(0, 1fr);
		grid-template-areas: 'scene rose' 'days days' 'loupe loupe';
	}
	.scene {
		grid-area: scene;
		position: relative;
		overflow: hidden;
		border-radius: var(--radius);
		padding: 18px 20px;
		color: #f4f8fb;
		background:
			radial-gradient(
				circle at 78% 22%,
				rgba(255, 236, 196, 0.55) 0 34px,
				rgba(255, 236, 196, 0.12) 35px 62px,
				transparent 63px
			),
			linear-gradient(180deg, #1d3a57 0%, #24557a 52%, #1b4767 53%, #153b58 84%, #b99a69 85%, #8e7653 100%);
		display: flex;
		flex-direction: column;
		gap: 10px;
		min-height: 180px;
	}
	.kicker {
		margin: 0;
		padding-right: 110px;
		font: 600 12px/1.3 var(--font-body);
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: #9fe3c3;
	}
	.big {
		margin: 0;
		display: flex;
		align-items: baseline;
		gap: 12px;
		flex-wrap: wrap;
	}
	.big b {
		font: 700 48px/1 var(--font-display);
	}
	.pills {
		margin: 0;
		display: flex;
		gap: 8px;
		flex-wrap: wrap;
	}
	.pill {
		color: #f4f8fb;
		padding: 4px 10px;
		border-radius: 999px;
		background: rgba(8, 20, 32, 0.6);
		border: 1px solid rgba(255, 255, 255, 0.25);
		font-size: 13px;
	}
	.rating {
		position: absolute;
		top: 16px;
		right: 18px;
		margin: 0;
		padding: 8px 12px;
		border-radius: 10px;
		background: rgba(8, 20, 32, 0.7);
		border: 1px solid #f5c84b;
		display: flex;
		flex-direction: column;
		align-items: flex-end;
		font-size: 11px;
		font-weight: 700;
		color: #f5c84b;
	}
	.rating b {
		font-size: 20px;
		color: #f4f8fb;
	}
	.meter {
		width: 64px;
		height: 4px;
		border-radius: 2px;
		background: rgba(255, 255, 255, 0.2);
		overflow: hidden;
	}
	.meter span {
		display: block;
		height: 100%;
		background: #f5c84b;
	}
	.rose h3 {
		grid-column: 1 / -1;
	}
	.rose {
		grid-area: rose;
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: var(--radius);
		padding: 14px 16px;
		display: grid;
		grid-template-columns: 120px minmax(0, 1fr);
		gap: 6px 14px;
		align-items: center;
	}
	.ring {
		fill: none;
		stroke: var(--line);
		stroke-width: 1.5;
	}
	.open {
		fill: color-mix(in srgb, var(--figure) 14%, transparent);
	}
	.card {
		font: 600 10px var(--font-body);
		fill: var(--muted);
		text-anchor: middle;
	}
	.pri {
		stroke: #4aa3f0;
		stroke-width: 4;
		stroke-linecap: round;
	}
	.pri-dot {
		fill: #4aa3f0;
	}
	.sec {
		stroke: #9a8cf0;
		stroke-width: 2.5;
		stroke-linecap: round;
	}
	.wnd {
		stroke: #f0b34a;
		stroke-width: 2.5;
		stroke-linecap: round;
	}
	dl {
		margin: 0;
		display: flex;
		flex-direction: column;
		gap: 6px;
		font-size: 14px;
	}
	dl div {
		display: flex;
		justify-content: space-between;
		gap: 8px;
	}
	dt {
		display: inline-flex;
		align-items: center;
		gap: 6px;
	}
	dd {
		margin: 0;
	}
	.k {
		width: 8px;
		height: 8px;
		border-radius: 50%;
		display: inline-block;
	}
	.k.pri {
		background: #4aa3f0;
	}
	.k.sec {
		background: #9a8cf0;
	}
	.k.wnd {
		background: #f0b34a;
	}
	.k.none {
		background: transparent;
	}
	.days {
		grid-area: days;
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 12px;
	}
	.day {
		text-align: left;
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: var(--radius);
		padding: 12px 14px;
		display: flex;
		flex-direction: column;
		gap: 4px;
		color: var(--ink);
		font: inherit;
		cursor: pointer;
	}
	.day[aria-pressed='true'] {
		border-color: var(--accent);
		background: var(--accent-soft);
	}
	.day b span::first-letter {
		text-transform: uppercase;
	}
	.day .long,
	.day .short {
		display: inline-block;
	}
	.day .short {
		display: none;
	}
	.day .swell {
		font-size: 18px;
		color: var(--figure);
	}
	.loupe {
		grid-area: loupe;
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: var(--radius);
		padding: 14px 16px;
		display: flex;
		flex-direction: column;
		gap: 10px;
		min-width: 0;
	}
	.loupe header {
		display: flex;
		justify-content: space-between;
		align-items: baseline;
		flex-wrap: wrap;
		gap: 8px;
	}
	h3 {
		margin: 0;
		font: 600 12px/1.2 var(--font-body);
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.plot {
		position: relative;
		height: 150px;
	}
	.curve {
		display: block;
		width: 100%;
		height: 100%;
	}
	.area {
		fill: color-mix(in srgb, #4aa3f0 18%, transparent);
	}
	.line {
		fill: none;
		stroke: #4aa3f0;
		stroke-width: 3;
	}
	.cursor {
		stroke: var(--accent);
		stroke-width: 2;
	}
	.dot {
		position: absolute;
		width: 10px;
		height: 10px;
		margin: -5px 0 0 -5px;
		border-radius: 50%;
	}
	.dot.ext {
		background: var(--surface);
		border: 2.5px solid #4aa3f0;
	}
	.dot.cur {
		width: 12px;
		height: 12px;
		margin: -6px 0 0 -6px;
		background: var(--accent);
	}
	.hours-axis {
		position: relative;
		height: 16px;
		font-size: 11px;
		color: var(--muted);
	}
	.hours-axis span {
		position: absolute;
		top: 0;
		transform: translateX(-50%);
		white-space: nowrap;
	}
	.hours-axis span:first-child {
		transform: none;
	}
	.cols {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(8, minmax(0, 1fr));
		gap: 8px;
	}
	.cols button {
		width: 100%;
		background: none;
		border: 1px solid var(--line);
		border-radius: 10px;
		padding: 8px 4px;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 4px;
		color: var(--ink);
		font: inherit;
		cursor: pointer;
	}
	.cols button[aria-pressed='true'] {
		border-color: var(--accent);
		background: var(--accent-soft);
	}
	.bar {
		width: 26px;
		height: 44px;
		display: flex;
		align-items: flex-end;
	}
	.bar span {
		width: 100%;
		min-height: 3px;
		border-radius: 4px 4px 2px 2px;
		background: #4aa3f0;
	}
	.score {
		font-size: 11px;
		padding: 1px 6px;
		border-radius: 999px;
		border: 1px solid var(--line);
	}
	.small {
		font-size: 12px;
	}
	.muted {
		color: var(--muted);
	}
	.data {
		font-family: var(--font-data);
	}
	@media (max-width: 860px) {
		.beach {
			grid-template-columns: minmax(0, 1fr);
			grid-template-areas: 'scene' 'days' 'loupe' 'rose';
		}
		.big b {
			font-size: 40px;
		}
		.kicker {
			padding-right: 0;
		}
		.rating {
			position: static;
			align-self: flex-start;
			flex-direction: row;
			gap: 8px;
			align-items: baseline;
		}
		.day {
			padding: 8px 6px;
			align-items: center;
			text-align: center;
		}
		.day .swell {
			font-size: 13px;
			white-space: nowrap;
		}
		.day .small {
			font-size: 10.5px;
			line-height: 1.3;
		}
		.day .long {
			display: none;
		}
		.day .short {
			display: inline-block;
		}
		.cols {
			grid-template-columns: repeat(4, minmax(0, 1fr));
		}
		/* Every six hours on a phone: the labels of three hours would touch. */
		.hours-axis span:nth-child(even) {
			display: none;
		}
		.rose {
			grid-template-columns: 96px minmax(0, 1fr);
			gap: 6px 10px;
		}
		.rose svg {
			width: 96px;
			height: 96px;
		}
		.rose dl div {
			flex-wrap: wrap;
			column-gap: 8px;
		}
		.rose dd {
			white-space: nowrap;
			margin-left: auto;
		}
	}
	/* A phone whose text is twice as large: the figures under the rose, not past the edge. */
	@media (max-width: 280px) {
		.rose {
			grid-template-columns: minmax(0, 1fr);
		}
		.rose dd,
		.day .swell,
		.pill {
			white-space: normal;
		}
		.pill {
			border-radius: 14px;
		}
	}
</style>
