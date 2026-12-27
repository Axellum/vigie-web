<script lang="ts">
	// « Analyse »: one drawing by question, and few figures. Today against yesterday (two calculations of the same models), the day
	// against the normals and records of the month, the rain a station near the place measured on the last ten days. What is not
	// known is not drawn; where no station can answer for the place, that is said. The rules are in $lib/analysis.
	import {
		NOT_YET,
		recentRain,
		RIGHT_C,
		season,
		shareKey,
		twoDays,
		twoDaysKey,
		wasRight,
		WEEK_DAYS,
		type ClimateRecent
	} from '#lib/analysis.js';
	import { announcedAt } from '#lib/forecastKept.js';
	import { gaugeAt, monthOf, stationName } from '#lib/climate.js';
	import { calendarDay, number, shortWeekday } from '#lib/format.js';
	import { translator } from '#lib/i18n.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import type { PlaceState } from '#lib/placeState.svelte.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { boardPalette, r1, tempColour, todayOf } from '#lib/widget/board.js';
	import { yesterdayLine } from '#lib/yesterdayLine.svelte.js';

	let { state: s }: { state: PlaceState } = $props();
	const lang = $derived(s.lang);
	const tr = $derived(translator(lang));
	const f = $derived(placeFormat(lang, s.units));
	const P = $derived(boardPalette(siteTheme.dark ? 'dark' : 'light'));
	const id = $props.id();

	// --- today and yesterday
	const W = 316;
	const FROM = 8;
	const TO = 20;
	const compared = $derived(twoDays(s.w, s.now));
	const curves = $derived.by(() => {
		if (!compared) return null;
		const { todayC, yesterdayC } = compared;
		const known = [...todayC, ...yesterdayC].filter((c) => c != null);
		const [lo, hi] = [Math.min(...known), Math.max(...known)];
		const x = (h: number) => r1(12 + (h / 23) * (W - 24));
		const y = (c: number) => r1(hi === lo ? 66 : 26 + ((hi - c) / (hi - lo)) * 80);
		const path = (hours: (number | null)[]) => {
			let pen = 'M';
			return hours
				.map((c, h) => {
					if (c == null) {
						pen = 'M';
						return '';
					}
					const point = `${pen}${x(h)} ${y(c)}`;
					pen = 'L';
					return point;
				})
				.join('');
		};
		const warmest = (hours: (number | null)[]) => {
			let at = FROM;
			for (let h = FROM; h <= TO; h++) if ((hours[h] ?? -Infinity) > (hours[at] ?? -Infinity)) at = h;
			return at;
		};
		const upper = compared.differenceC >= 0;
		const drawn = (hours: (number | null)[], above: boolean) => {
			const at = warmest(hours);
			const near = hours.slice(Math.max(0, at - 3), at + 4).filter((c) => c != null);
			// Over the warmest hour of the warmer day; under the whole curve around it for the other, where nothing crosses the word.
			const label = above ? y(hours[at]!) - 11 : Math.min(124, y(Math.min(...near)) + 20);
			return { path: path(hours), x: x(at), y: y(hours[at]!), label: r1(label) };
		};
		return {
			from: x(FROM),
			to: x(TO),
			hours: [0, 6, 12, 18].map((h) => ({ h, x: x(h) })),
			today: drawn(todayC, upper),
			yesterday: drawn(yesterdayC, !upper)
		};
	});
	const apart = $derived(compared ? f.degApart(compared.differenceC) : '');

	// --- the season
	const today = $derived(todayOf(s.w, s.now));
	const [tmax, tmin] = $derived([today?.tmaxC ?? null, today?.tminC ?? null]);
	const day = $derived(s.climate ? season(s.climate, tmax, tmin) : null);
	const gauge = $derived.by(() => {
		if (!s.climate) return null;
		const { normals, records } = s.climate;
		const at = (c: number | null) => {
			const share = gaugeAt(records, c);
			return share == null ? null : r1(6 + share * (W - 12));
		};
		const [low, high] = [at(normals.tmin.value), at(normals.tmax.value)];
		if (low == null || high == null) return null;
		const [cold, hot] = [records.tmin.value!, records.tmax.value!];
		const [from, to] = day ? [at(tmin ?? tmax), at(tmax)] : [null, null];
		return {
			low,
			high,
			from,
			to,
			// The words keep inside the drawing, and apart from those of the two ends.
			mid: Math.min(W - 128, Math.max(118, (low + high) / 2)),
			day: from != null && to != null ? Math.min(W - 36, Math.max(36, (from + to) / 2)) : null,
			stops: Array.from({ length: 12 }, (_, i) => cold + ((hot - cold) * i) / 11)
		};
	});

	// --- the rain of the last days, asked when the page is opened
	let read = $state<{ key: string; status: 'loading' | 'error' | 'ok'; value: ClimateRecent | null } | null>(
		null
	);
	$effect(() => {
		const at = s.climateCovered ? s.cell : null;
		const key = at ? `${at.lat},${at.lon}` : null;
		if (!at || !key) {
			read = null;
			return;
		}
		const abort = new AbortController();
		read = { key, status: 'loading', value: null };
		void (async () => {
			try {
				const response = await fetch(`/data/climate-recent.json?lat=${at.lat}&lon=${at.lon}`, {
					signal: abort.signal
				});
				if (!response.ok) throw new Error(String(response.status));
				read = { key, status: 'ok', value: (await response.json()) as ClimateRecent };
			} catch {
				if (!abort.signal.aborted) read = { key, status: 'error', value: null };
			}
		})();
		return () => abort.abort();
	});
	// Not before the weather is read: it gives the height of the place.
	const answer = $derived(
		read?.status === 'ok' && read.value && s.w
			? recentRain(read.value, s.climate, s.w.elevationM, s.now)
			: null
	);
	const rain = $derived(typeof answer === 'string' ? null : answer);
	// --- what was announced the day before, against the measure of that same station
	const judged = $derived(
		read?.status === 'ok' && read.value && s.w && s.cell
			? wasRight(
					read.value,
					s.fine,
					s.w.elevationM == null ? null : announcedAt(s.cell, s.w.elevationM),
					s.w,
					s.now
				)
			: null
	);
	const week = $derived.by(() => {
		if (!judged || typeof judged === 'string') return null;
		const known = judged.days.flatMap((d) => (d.right == null ? [] : [d.announcedC!, d.measuredC!]));
		const middle = (Math.min(...known) + Math.max(...known)) / 2;
		// Six degrees high at least: two degrees never look like a gulf.
		const half = Math.max(3, Math.max(...known) - middle);
		const y = (c: number) => r1(33 + ((middle - c) / half) * 23);
		return {
			...judged,
			days: judged.days.map((d, i) => ({
				...d,
				x: r1(((i + 0.5) * W) / WEEK_DAYS),
				name: shortWeekday(lang, new Date(`${d.date}T12:00:00Z`), 'UTC'),
				announced: d.right == null ? null : y(d.announcedC!),
				measured: d.right == null ? null : y(d.measuredC!)
			}))
		};
	});
	const near = $derived(f.degApart(RIGHT_C));
	const place = (name: string) => stationName(name).replace(/ \(\w+\)$/, '');
	const most = $derived(rain ? Math.max(...rain.days.map((d) => d.rainMm ?? 0), 5) : 0);
	const mm = $derived(rain ? f.unit(rain.totalMm, 'mm', rain.totalMm < 10 ? 1 : 0) : '');
	const dayOfMonth = (iso: string) => Number(iso.slice(8));
</script>

<div class="tiles">
	{#if compared && curves}
		<section class="tile" aria-labelledby="{id}-days" data-testid="analysis-days">
			<h4 id="{id}-days">{tr('an.twoDays')}</h4>
			<p class="said">{tr(twoDaysKey(compared.differenceC, apart), { n: apart })}</p>
			<svg
				viewBox="0 0 {W} 150"
				role="img"
				aria-label={tr('an.twoDaysDrawn', {
					today: f.deg(compared.todayMaxC),
					yesterday: f.deg(compared.yesterdayMaxC)
				})}
			>
				<rect class="between" x={curves.from} y="4" width={r1(curves.to - curves.from)} height="124" rx="8" />
				<path class="yesterday" d={curves.yesterday.path} />
				<path class="today" d={curves.today.path} stroke={P.orange} />
				<circle class="dot" cx={curves.yesterday.x} cy={curves.yesterday.y} r="5" />
				<circle cx={curves.today.x} cy={curves.today.y} r="5" fill={P.orange} />
				<text class="word" x={curves.yesterday.x} y={curves.yesterday.label}>{tr('an.yesterday')}</text>
				<text class="word" x={curves.today.x} y={curves.today.label} style:fill={P.orange}
					>{tr('an.today')}</text
				>
				{#each curves.hours as t (t.h)}<text class="tick" x={t.x} y="146">{f.hour(t.h * 3600, 0)}</text
					>{/each}
			</svg>
			<p class="foot">{tr('an.twoDaysNote')}</p>
			<label class="home"
				><input type="checkbox" bind:checked={yesterdayLine.on} />
				<span>{tr('an.onHome')} <small>{tr('an.onHomeWhen')}</small></span></label
			>
		</section>
	{/if}

	{#if s.climateCovered && read}
		<section class="tile" aria-labelledby="{id}-right" data-testid="analysis-right">
			<h4 id="{id}-right">{tr('an.wasRight')}</h4>
			{#if week}
				<p class="said">
					{week.known === WEEK_DAYS && week.right > 1
						? tr('an.rightWeek', { n: week.right })
						: tr('an.rightSoFar', { n: week.right, known: week.known })}
				</p>
				<svg
					viewBox="0 0 {W} 118"
					role="img"
					aria-label={tr('an.rightDrawn', {
						from: calendarDay(lang, week.days[0].date, true),
						to: calendarDay(lang, week.days[WEEK_DAYS - 1].date, true),
						right: week.right,
						wrong: week.known - week.right,
						missing: WEEK_DAYS - week.known,
						n: near
					})}
				>
					{#each week.days as d (d.date)}
						{#if d.announced != null && d.measured != null}
							<path class="day" d="M{d.x} 2V64" />
							<path class="gap" d="M{d.x} {d.announced}V{d.measured}" />
							<circle cx={d.x} cy={d.measured} r="5.5" fill={P.orange} />
							<circle
								class="hoop"
								cx={d.x}
								cy={d.announced}
								r={Math.abs(d.announced - d.measured) < 2 ? 9 : 5.5}
							/>
							<g class={d.right ? 'mark' : 'mark off'} transform="translate({d.x} 84)">
								<circle r="9" />
								<path d={d.right ? 'M-4 0.5l2.8 3L4.2-3' : 'M-3.2-3.2l6.4 6.4M3.2-3.2l-6.4 6.4'} />
							</g>
						{:else}
							<text class="tick" x={d.x} y="88">?</text>
						{/if}
						<text class="tick" x={d.x} y="112">{d.name}</text>
					{/each}
				</svg>
				<p class="legend">
					<span><i class="hoop"></i>{tr('an.announced')}</span>
					<span><i style:background={P.orange}></i>{tr('an.measured')}</span>
				</p>
				<p class="foot">
					{tr('an.rightNote', { n: near, name: place(week.station.name), km: f.km(week.station.distanceKm) })}
					{#if week.known < WEEK_DAYS}{tr('an.rightMissing')}{/if}
				</p>
			{:else if typeof judged === 'string'}
				<div class="none">
					<span class="ring" aria-hidden="true">?</span>
					<p>
						<b>{tr(NOT_YET.includes(judged) ? 'an.notYet' : 'an.noAnswer')}</b><span class="foot"
							>{tr(judged)}</span
						>
					</p>
				</div>
			{:else if read.status === 'loading' || (read.status === 'ok' && s.weather?.status === 'loading')}
				<p class="foot">{tr('an.loading')}</p>
			{:else}
				<p class="foot">{tr('an.rightFailed')}</p>
			{/if}
		</section>
	{/if}

	{#if s.climate && gauge}
		<section class="tile" aria-labelledby="{id}-season" data-testid="analysis-season">
			<h4 id="{id}-season">{tr('an.season')}</h4>
			{#if day}<p class="said">{tr(day.word)}</p>{/if}
			<svg
				viewBox="0 0 {W} 84"
				role="img"
				aria-label={gauge.day != null && tmin != null && tmax != null
					? tr('an.seasonDrawn', { min: f.deg(tmin), max: f.deg(tmax) })
					: tr('an.seasonDrawnNoDay')}
			>
				<defs>
					<linearGradient id="{id}-scale">
						{#each gauge.stops as c, i (i)}<stop
								offset="{r1((i / 11) * 100)}%"
								stop-color={tempColour(P, c)}
							/>{/each}
					</linearGradient>
				</defs>
				<rect x="6" y="34" width={W - 12} height="12" rx="6" fill="url(#{id}-scale)" opacity="0.6" />
				<rect
					class="normal"
					x={gauge.low}
					y="28"
					width={Math.max(6, r1(gauge.high - gauge.low))}
					height="24"
					rx="8"
				/>
				{#if gauge.day != null && gauge.from != null && gauge.to != null}
					<rect
						class="frame"
						x={r1(gauge.from - 4)}
						y="22"
						width={r1(gauge.to - gauge.from + 8)}
						height="36"
						rx="7"
						stroke={P.orange}
					/>
					<text class="word" x={gauge.day} y="14" style:fill={P.orange}>{tr('an.today')}</text>
				{/if}
				<text class="tick start" x="6" y="76">{tr('an.coldRecord')}</text>
				<text class="word" x={gauge.mid} y="76">{tr('an.normal')}</text>
				<text class="tick end" x={W - 6} y="76">{tr('an.hotRecord')}</text>
			</svg>
			<p class="foot">
				{#if day?.mostly}{tr(day.mostly)}.{/if}
				{#if s.climate.station}{tr('an.seasonStation', {
						name: place(s.climate.station.name),
						km: f.km(s.climate.station.distanceKm)
					})}{/if}
			</p>
		</section>
	{/if}

	{#if s.climateCovered && read}
		<section class="tile" aria-labelledby="{id}-rain" data-testid="analysis-rain">
			<h4 id="{id}-rain">{tr('an.rain')}</h4>
			{#if rain}
				{#if rain.word}<p class="said">{tr(rain.word)}</p>{/if}
				<svg
					viewBox="0 0 {W} 92"
					role="img"
					aria-label={tr('an.rainDrawn', {
						from: calendarDay(lang, rain.days[0].date, true),
						to: calendarDay(lang, rain.days[9].date, true),
						mm
					})}
				>
					{#each rain.days as d, i (d.date)}
						{@const h = d.rainMm == null ? 0 : Math.max(2, r1((d.rainMm / most) * 64))}
						{#if d.rainMm != null}
							<rect
								x={4 + i * 23}
								y={r1(68 - h)}
								width="16"
								height={h}
								rx={Math.min(4, h / 2)}
								fill={d.rainMm >= 0.2 ? P.rain : P.hollow}
							/>
						{:else}
							<text class="tick" x={12 + i * 23} y="66">?</text>
						{/if}
						{#if i % 3 === 0}<text class="tick" x={12 + i * 23} y="86">{dayOfMonth(d.date)}</text>{/if}
					{/each}
					{#if rain.share != null}
						{@const h = r1(Math.min(1, rain.share) * 64)}
						<clipPath id="{id}-glass"><path d="M264 4H302V60a8 8 0 0 1-8 8H272a8 8 0 0 1-8-8Z" /></clipPath>
						<g clip-path="url(#{id}-glass)">
							<rect class="between" x="264" y="4" width="38" height="64" />
							<rect x="264" y={r1(68 - h)} width="38" height={h} fill={P.rain} />
						</g>
						<path class="glass" d="M264 4V60a8 8 0 0 0 8 8H294a8 8 0 0 0 8-8V4" />
						<text class="tick" x="283" y="86">{tr('an.month')}</text>
					{/if}
				</svg>
				<p class="foot">
					{tr(shareKey(rain.share), {
						mm,
						month: s.climate ? monthOf(lang, s.climate.month) : ''
					})}{#if rain.known < 10}
						({tr('an.rainPartly', { n: rain.known })}){/if}.
					{tr(
						rain.aboveM == null
							? 'an.rainStation'
							: rain.aboveM > 0
								? 'an.rainStationAbove'
								: 'an.rainStationBelow',
						{
							m: Math.abs(rain.aboveM ?? 0),
							name: place(rain.station.name),
							km: f.km(rain.station.distanceKm)
						}
					)}
				</p>
			{:else if typeof answer === 'string'}
				<div class="none">
					<span class="ring" aria-hidden="true">?</span>
					<p><b>{tr('an.noAnswer')}</b><span class="foot">{tr(answer)}</span></p>
				</div>
			{:else if read.status === 'loading' || (read.status === 'ok' && s.weather?.status === 'loading')}
				<p class="foot">{tr('an.loading')}</p>
			{:else}
				<p class="foot">{tr('an.rainFailed')}</p>
			{/if}
		</section>
	{/if}
</div>

<style>
	.home {
		display: flex;
		align-items: center;
		gap: 10px;
		min-height: 44px;
		margin-top: 6px;
		cursor: pointer;
	}
	.home input {
		width: 20px;
		height: 20px;
		flex: none;
		margin: 0;
		accent-color: var(--accent);
	}
	.home small {
		display: block;
		color: var(--muted);
	}
	.tiles {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(min(100%, 264px), 1fr));
		gap: 12px;
	}
	.tile {
		display: flex;
		flex-direction: column;
		gap: 6px;
		min-width: 0;
		padding: 12px 14px 14px;
		border: 1px solid var(--line);
		border-radius: 12px;
	}
	h4 {
		margin: 0;
		font-family: var(--font-body);
		font-size: 12.5px;
		font-weight: 600;
		letter-spacing: 0.06em;
		text-transform: uppercase;
		color: var(--muted);
	}
	p {
		margin: 0;
	}
	.said {
		font-size: 18px;
		font-weight: 600;
		line-height: 1.25;
	}
	.foot {
		font-size: 13.5px;
		line-height: 1.4;
		color: var(--muted);
	}
	svg {
		display: block;
		width: 100%;
		max-width: 400px;
		height: auto;
		margin-top: 4px;
		overflow: visible;
	}
	path.today,
	path.yesterday {
		fill: none;
		stroke-width: 3;
		stroke-linejoin: round;
		stroke-linecap: round;
	}
	path.yesterday {
		stroke: var(--muted);
		stroke-dasharray: 5 6;
	}
	.dot {
		fill: var(--muted);
	}
	.between {
		fill: var(--figure-soft);
	}
	.normal {
		fill: var(--muted);
		opacity: 0.55;
	}
	.frame {
		fill: none;
		stroke-width: 3.5;
	}
	.day {
		stroke: var(--line);
		stroke-width: 1.5;
	}
	.gap {
		stroke: var(--muted);
		stroke-width: 2.5;
	}
	circle.hoop {
		fill: none;
		stroke: var(--ink);
		stroke-width: 2.5;
	}
	.mark {
		fill: none;
		stroke: var(--accent);
		stroke-width: 1.8;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	.mark.off {
		stroke: var(--muted);
	}
	.legend {
		display: flex;
		flex-wrap: wrap;
		gap: 4px 18px;
		font-size: 13.5px;
		color: var(--muted);
	}
	.legend i {
		display: inline-block;
		width: 11px;
		height: 11px;
		margin-right: 7px;
		border-radius: 50%;
	}
	i.hoop {
		border: 2.5px solid var(--ink);
	}
	.glass {
		fill: none;
		stroke: var(--muted);
		stroke-width: 2.5;
	}
	text {
		font-family: var(--font-body);
		font-size: 13px;
		text-anchor: middle;
		fill: var(--muted);
	}
	/* Its ground stands out of a curve that would pass behind it. */
	.word {
		font-weight: 600;
		stroke: var(--surface);
		stroke-width: 4px;
		stroke-linejoin: round;
		paint-order: stroke;
	}
	.start {
		text-anchor: start;
	}
	.end {
		text-anchor: end;
	}
	.none {
		display: flex;
		align-items: center;
		gap: 12px;
		padding-top: 4px;
	}
	.none p {
		display: flex;
		flex-direction: column;
	}
	.ring {
		display: grid;
		place-items: center;
		flex: none;
		width: 36px;
		height: 36px;
		border: 2px dashed var(--muted);
		border-radius: 50%;
		color: var(--muted);
	}
</style>
