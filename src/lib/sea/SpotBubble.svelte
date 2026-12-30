<script lang="ts">
	// The card of a spot on the sea map, opened by its pin: one board, no tabs. At the top the four activities as tiles (the
	// verdict of the day, its slot or what holds it back; a tile chooses the activity), then where the beach faces and where the
	// swell and the wind come from, drawn on a compass beside the surf's rating, the figures of the hour (swell, wind, water, tide,
	// the class of the water of the nearest monitored bathing site, the rip currents of the troughs, the lifeguards), the next
	// 72 hours on one frieze (`SpotFrieze`), and the details folded below: the criteria of each verdict, the surf chart, the tide
	// of the day and the weather of the grid point. Every figure is the API's; what it did not give is left out. Beside the map on
	// a computer, a sheet at the bottom of the screen on a phone. Not for safety.
	import { onMount, untrack } from 'svelte';
	import {
		ACTIVITY_IDS,
		activityText,
		reasonText,
		type ActivitiesForecast,
		type ActivityId
	} from '#lib/activities.js';
	import Credits from '#lib/components/Credits.svelte';
	import PointWeather from '#lib/components/PointWeather.svelte';
	import SurfChart from '#lib/components/SurfChart.svelte';
	import TideSection from '#lib/components/TideSection.svelte';
	import { number } from '#lib/format.js';
	import type { Lang } from '#lib/i18n.js';
	import { fetchEarly } from '#lib/earlyFetch.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import {
		compass,
		dayLabel,
		hourLabel,
		slotLabel,
		slotWords,
		surfText,
		swellText,
		tideWay,
		type SurfForecast,
		type Swell,
		type SurfHour,
		type SurfSpotNow
	} from '#lib/surf.js';
	import { TideAt } from '#lib/tideAt.svelte.js';
	import type { PointWeather as Weather } from '#lib/types.js';
	import {
		BAINES_SOURCE,
		BATHING_NEAR_KM,
		baineWindow,
		nearestBathing,
		onBaineCoast,
		type NearBathing
	} from './bathing.js';
	import type { WindUnit } from './choice.js';
	import type { SeaSpot } from './overview.js';
	import PlaceAnswer from './PlaceAnswer.svelte';
	import type { SeaPlaceList } from './places.js';
	import { placesText } from './places-text.js';
	import SpotFrieze from './SpotFrieze.svelte';
	import { spotDetailUrl, spotSitesUrl, spotWeatherUrl } from './spotRequests.js';
	import { withWeatherWind } from './spotWind.js';
	import { seaText } from './text.js';
	import { KMH_PER_KN, windText as windInUnit } from './units.js';

	let {
		lang,
		spot,
		surf,
		activity,
		unit,
		onpick,
		onclose
	}: {
		lang: Lang;
		spot: SeaSpot;
		/** The spot in the surf overview (where it faces, the current hour); null when the overview did not answer. */
		surf: SurfSpotNow | null;
		activity: ActivityId;
		unit: WindUnit;
		onpick: (id: ActivityId) => void;
		onclose: () => void;
	} = $props();

	const t = (key: string, vars: Record<string, string | number> = {}) => seaText(lang, key, vars);

	let detail = $state<
		| { status: 'loading' }
		| { status: 'failed' }
		| { status: 'ok'; forecast: SurfForecast; verdicts: ActivitiesForecast | null }
	>({ status: 'loading' });
	let weather = $state<
		| { status: 'idle' }
		| { status: 'loading' }
		| { status: 'failed' | 'budget' }
		| { status: 'ok'; value: Weather }
	>({ status: 'idle' });

	// Everything the board shows is asked when the card opens: the forecast and the verdicts of the spot, the weather of its grid
	// point (the water), the bathing sites around it and its tide.
	onMount(() => {
		void loadWeather();
		void loadSites();
		void (async () => {
			try {
				const response = await fetchEarly(spotDetailUrl(spot));
				if (!response.ok) throw new Error(String(response.status));
				const body = (await response.json()) as {
					forecast: SurfForecast;
					verdicts: ActivitiesForecast | null;
				};
				detail = { status: 'ok', forecast: body.forecast, verdicts: body.verdicts };
			} catch {
				detail = { status: 'failed' };
			}
		})();
	});

	// The weather of the grid point of the spot (about 5 km).
	async function loadWeather() {
		if (weather.status !== 'idle' && weather.status !== 'failed') return;
		weather = { status: 'loading' };
		try {
			const response = await fetchEarly(spotWeatherUrl(spot));
			if (response.status === 503) {
				const body = await response.json().catch(() => ({}));
				if (body?.reason === 'budget') {
					weather = { status: 'budget' };
					return;
				}
			}
			if (!response.ok) throw new Error(String(response.status));
			weather = { status: 'ok', value: (await response.json()) as Weather };
		} catch {
			weather = { status: 'failed' };
		}
	}
	// The monitored bathing sites around the spot (the catalogue of the coast, the same for everybody) and the tide of the spot;
	// the weather of the grid point gives the temperature of the water.
	let sites = $state<
		| { status: 'idle' }
		| { status: 'loading' }
		| { status: 'failed' }
		| { status: 'ok'; places: SeaPlaceList['places']; attribution: string | null }
	>({ status: 'idle' });
	async function loadSites() {
		if (sites.status !== 'idle' && sites.status !== 'failed') return;
		sites = { status: 'loading' };
		try {
			const response = await fetchEarly(spotSitesUrl(spot));
			if (!response.ok) throw new Error(String(response.status));
			const list = (await response.json()) as SeaPlaceList;
			sites = { status: 'ok', places: list.places, attribution: list.attribution };
		} catch {
			sites = { status: 'failed' };
		}
	}
	const tide = new TideAt();
	const tideAt = $derived({ spot: spot.id });
	$effect(() => {
		const at = tideAt;
		untrack(() => tide.follow(at));
	});

	// The wind and the gusts of the sea, those of the weather of its grid point where it has none (`spotWind.ts`).
	const air = $derived(weather.status === 'ok' ? weather.value.hourly : null);
	const said = $derived(detail.status === 'ok' ? withWeatherWind(detail.forecast.hours, air) : null);
	const forecast = $derived<SurfForecast | null>(
		detail.status === 'ok' && said ? { ...detail.forecast, hours: said.hours } : null
	);
	const verdicts = $derived(detail.status === 'ok' ? detail.verdicts : null);
	const facing = $derived(forecast?.spot.facing ?? surf?.facing ?? null);
	// The figures of the current hour: the hour of the pin (the surf overview's) when the forecast has it, so that the card and the
	// pin say the same; else the overview's alone; without the overview, the hour of the forecast under way.
	interface Now {
		t: number;
		swell: Swell;
		secondary: Swell | null;
		angle: number | null;
		power: number | null;
		sheltered: boolean | null;
		wind: SurfHour['wind'];
		tide: SurfHour['tide'];
		rating: { points: number; outOf: number } | null;
	}
	const hour = $derived.by((): Now | null => {
		const hours = forecast?.hours ?? [];
		const o = surf?.now ?? null;
		const at = Date.now() / 1000;
		const h = o ? hours.find((x) => x.t === o.t) : ([...hours].reverse().find((x) => x.t <= at) ?? hours[0]);
		if (h) return { ...h };
		const [alone] = o ? withWeatherWind([o], air).hours : [];
		return alone ? { ...alone, secondary: null, angle: null, power: null, sheltered: null } : null;
	});
	const swellFrom = $derived(hour?.swell.from ?? surf?.now?.swell.from ?? null);
	const windFrom = $derived(hour?.wind.from ?? surf?.now?.wind.from ?? null);

	const kmh = (value: number) => windInUnit(lang, value / KMH_PER_KN, unit);
	const windSaid = (w: SurfHour['wind']): string | null => {
		if (w.speed == null) return null;
		const parts = [kmh(w.speed)];
		if (w.gust != null && w.gust > w.speed) parts.push(`${surfText(lang, 'gusts')} ${kmh(w.gust)}`);
		const dir = w.from != null ? compass(lang, w.from) : null;
		const relative = w.relative ? surfText(lang, `relative.${w.relative}`) : null;
		return [parts.join(', '), dir, relative].filter(Boolean).join(' · ');
	};
	const tideSaid = (tide: SurfHour['tide'], way: 'rising' | 'falling' | null): string | null =>
		tide
			? [
					`${tide.height >= 0 ? '+' : ''}${number(lang, tide.height, 2)} m`,
					way ? surfText(lang, `trend.${way}`) : null,
					tide.stage ? surfText(lang, `stage.${tide.stage}`) : null
				]
					.filter(Boolean)
					.join(' · ')
			: null;
	const dirOf = (deg: number | null) => (deg == null ? t('compass.none') : compass(lang, deg));
	const compassLabel = $derived(
		t('compass.label', { facing: dirOf(facing), swell: dirOf(swellFrom), wind: dirOf(windFrom) })
	);
	const where = $derived(
		[
			spot.place,
			facing != null
				? surfText(lang, 'facing', { dir: compass(lang, facing), deg: Math.round(facing) })
				: null
		]
			.filter(Boolean)
			.join(' · ')
	);

	// Swimming: one sentence, then the facts. The water is the ocean model's at the grid point of the spot, the swell and the wind
	// the hour of the pin, the tide the spot's.
	const fmt = $derived(placeFormat(lang));
	const seaC = $derived(weather.status === 'ok' ? (weather.value.marine?.seaTempC ?? null) : null);
	const lead = $derived.by((): string | null => {
		const parts: string[] = [];
		if (seaC != null) parts.push(t('bathing.leadWater', { t: fmt.temp(seaC, 1) }));
		if (hour?.swell.height != null)
			parts.push(t('bathing.leadSwell', { m: `${number(lang, hour.swell.height, 1)} m` }));
		const w = hour?.wind;
		if (w?.speed != null)
			parts.push(
				w.relative
					? t('bathing.leadWindRel', { rel: surfText(lang, `relative.${w.relative}`), speed: kmh(w.speed) })
					: t('bathing.leadWind', { speed: kmh(w.speed) })
			);
		if (!parts.length) return null;
		const said = parts.join(', ');
		return `${said[0].toUpperCase()}${said.slice(1)}.`;
	});
	// An hour of today, or the day and the hour when it is another day.
	const when = (at: number) =>
		dayLabel(lang, at) === dayLabel(lang, tide.now) ? hourLabel(lang, at) : slotWords(lang, at);
	const baines = $derived(
		tide.value &&
			onBaineCoast({
				lat: spot.lat,
				lon: spot.lon,
				facing,
				bottom: forecast?.spot.bottom ?? surf?.bottom ?? null
			})
			? baineWindow(tide.value.extremes, tide.now)
			: null
	);
	const bainesNote = $derived(t('bathing.bainesNote').split('{source}'));
	const near = $derived<NearBathing | null>(
		sites.status === 'ok' ? nearestBathing(sites.places, spot, facing) : null
	);
	const lifeguarded = $derived(forecast?.spot.lifeguarded ?? surf?.lifeguarded ?? null);

	// The tiles: the swell in the words of the pin (`1,3 m · 9 s`), where it comes from and its power under it.
	const swellShort = (sw: Swell): string | null =>
		sw.height == null
			? null
			: sw.period == null
				? `${number(lang, sw.height, 1)} m`
				: `${number(lang, sw.height, 1)} m · ${number(lang, sw.period, 0)} s`;
	const swellSub = $derived(
		hour
			? [
					hour.swell.from != null ? compass(lang, hour.swell.from) : null,
					hour.power != null ? `${number(lang, hour.power, 0)} kW/m` : null
				]
					.filter(Boolean)
					.join(' · ')
			: ''
	);
	const windSub = $derived(
		hour
			? [
					hour.wind.from != null ? compass(lang, hour.wind.from) : null,
					hour.wind.relative ? surfText(lang, `relative.${hour.wind.relative}`) : null,
					hour.wind.gust != null && hour.wind.speed != null && hour.wind.gust > hour.wind.speed
						? `${surfText(lang, 'gusts')} ${kmh(hour.wind.gust)}`
						: null
				]
					.filter(Boolean)
					.join(' · ')
			: ''
	);
	// The way to the next high or low water of the curve; without one, that of the hour, turned when its own turn is past.
	const nextTurn = $derived(tide.value?.extremes.find((e) => e.t > tide.now) ?? null);
	const tideTrend = $derived(
		nextTurn
			? nextTurn.kind === 'high'
				? 'rising'
				: 'falling'
			: (tide.value?.now?.trend ?? tideWay(hour?.tide ?? null, tide.now))
	);
	const tideNext = $derived.by((): string | null => {
		const now = tide.value?.now ?? null;
		const next = [now?.nextLow, now?.nextHigh].filter((e) => e != null).sort((a, b) => a.t - b.t);
		return next.length
			? next.map((e) => t(e.kind === 'low' ? 'bathing.low' : 'bathing.high', { h: when(e.t) })).join(' · ')
			: null;
	});
	// A tile per activity, from the overview the pin came with (no wait): the verdict of the day, its slot or what holds it back.
	const tiles = $derived(
		ACTIVITY_IDS.map((id) => spot.activities.find((a) => a.id === id)).filter(
			(a): a is SeaSpot['activities'][number] => a != null && a.available
		)
	);
	const R = 21;
	const SHORT: Record<ActivityId, string> = {
		surf: 'frieze.surf',
		kite: 'frieze.kite',
		boat: 'frieze.boat',
		shore_fishing: 'frieze.fishing'
	};
	const arc = (points: number, outOf: number) =>
		(2 * Math.PI * R * Math.min(1, Math.max(0, points / (outOf || 1)))).toFixed(1);
</script>

<section class="bubble" aria-labelledby="spot-bubble-title" data-testid="spot-bubble">
	<header class="head">
		<div>
			<h2 id="spot-bubble-title">{spot.name}</h2>
			{#if where}<p class="muted small">{where}</p>{/if}
		</div>
		<button type="button" class="close" aria-label={t('bubble.close')} onclick={onclose}>
			<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 4l8 8M12 4l-8 8" /></svg>
		</button>
	</header>

	<div class="body">
		{#if tiles.length}
			<div class="acts" role="group" aria-label={t('myActivity')}>
				{#each tiles as act (act.id)}
					{@const why = reasonText(lang, act.reason)}
					<button
						type="button"
						class="act v-{act.verdict ?? 'none'}"
						aria-pressed={activity === act.id}
						onclick={() => onpick(act.id)}
					>
						<b>{t(SHORT[act.id])}</b>
						<span class="vw"
							>{act.verdict
								? activityText(lang, `verdict.${act.verdict}`)
								: activityText(lang, 'unknown')}</span
						>
						{#if act.slot}
							<span class="muted">{slotLabel(lang, act.slot.start)} – {hourLabel(lang, act.slot.end)}</span>
						{:else if why}
							<span class="muted">{why}</span>
						{/if}
					</button>
				{/each}
			</div>
		{/if}

		<div class="rose">
			<svg viewBox="0 0 120 120" role="img" aria-label={compassLabel}>
				<circle class="ring" cx="60" cy="60" r="46" />
				{#each [0, 90, 180, 270] as deg (deg)}
					{@const a = (deg * Math.PI) / 180}
					<text x={60 + 55 * Math.sin(a)} y={60 - 55 * Math.cos(a) + 4}>{compass(lang, deg)}</text>
				{/each}
				{#if facing != null}
					<g transform="rotate({facing} 60 60)">
						<path class="sea" d="M14 60 A46 46 0 0 1 106 60 Z" />
						<path class="shore" d="M14 60 H106" />
					</g>
				{/if}
				{#if windFrom != null}
					<g transform="rotate({windFrom} 60 60)">
						<path class="wind" d="M60 12 V40 M54 34 L60 41 L66 34" />
					</g>
				{/if}
				{#if swellFrom != null}
					<g transform="rotate({swellFrom} 60 60)">
						<path class="swell" d="M60 10 V54 M53 46 L60 55 L67 46" />
					</g>
				{/if}
			</svg>
			<ul class="keys">
				<li><span class="key k-sea"></span>{t('compass.beach')}</li>
				<li><span class="key k-swell"></span>{t('compass.swell')}</li>
				<li><span class="key k-wind"></span>{t('compass.wind')}</li>
			</ul>
			{#if hour?.rating}
				<div class="score">
					<svg viewBox="0 0 50 50" aria-hidden="true">
						<circle class="score-track" cx="25" cy="25" r={R} />
						<circle
							class="score-arc"
							cx="25"
							cy="25"
							r={R}
							stroke-dasharray="{arc(hour.rating.points, hour.rating.outOf)} 999"
							transform="rotate(-90 25 25)"
						/>
						<text x="25" y="30">{hour.rating.points}</text>
					</svg>
					<span class="small muted"
						>{surfText(lang, 'points', { points: hour.rating.points, outOf: hour.rating.outOf })}</span
					>
				</div>
			{/if}
		</div>

		{#if lead}
			<p class="lead">{lead}</p>
		{:else if weather.status === 'loading' || detail.status === 'loading'}
			<p class="muted">{t('bathing.loading')}</p>
		{/if}

		<dl class="tiles">
			{#if hour && swellShort(hour.swell)}
				<div>
					<dt>{surfText(lang, 'swell')}</dt>
					<dd data-testid="tile-swell">
						<b>{swellShort(hour.swell)}</b>{#if swellSub}<small>{swellSub}</small>{/if}
					</dd>
				</div>
			{/if}
			{#if hour?.wind.speed != null}
				<div>
					<dt>{surfText(lang, 'wind')}</dt>
					<dd>
						<b>{kmh(hour.wind.speed)}</b>{#if windSub}<small>{windSub}</small>{/if}
					</dd>
				</div>
			{/if}
			{#if seaC != null}
				<div>
					<dt>{t('bathing.water')}</dt>
					<dd><b>{fmt.temp(seaC, 1)}</b><small>{t('bathing.modelled')}</small></dd>
				</div>
			{/if}
			{#if tideTrend || tideNext}
				<div>
					<dt>{surfText(lang, 'tide')}</dt>
					<dd>
						{#if tideTrend}<b>{surfText(lang, `trend.${tideTrend}`)}</b>{/if}{#if tideNext}<small
								>{tideNext}</small
							>{/if}
					</dd>
				</div>
			{/if}
			<div class="wide">
				<dt>{t('bathing.quality')}</dt>
				<dd data-testid="bathing-quality">
					{#if near}
						{@const q = near.place.quality}
						{@const named = [near.place.name, near.place.commune].filter(Boolean).join(', ')}
						<span class="q q-{q ?? 'unknown'}"
							>{q ? placesText(lang, `quality.${q}`) : t('bathing.qualityUnknown')}</span
						>
						· <a href="/sea/places/{near.place.id}">{named || near.place.id}</a>, {t('bathing.qualityAt', {
							km: number(lang, Math.max(0.1, near.km), 1)
						})}
					{:else if sites.status === 'ok'}
						{t('bathing.qualityNone', { km: BATHING_NEAR_KM })}
					{:else if sites.status === 'failed'}
						{t('bathing.qualityFailed')}
					{:else}
						…
					{/if}
				</dd>
			</div>
			{#if baines}
				<div class="wide">
					<dt>{t('bathing.baines')}</dt>
					<dd data-testid="baines">
						{baines.now
							? t('bathing.bainesNow', { to: when(baines.to), low: when(baines.low.t) })
							: t('bathing.bainesNext', {
									from: when(baines.from),
									to: when(baines.to),
									low: when(baines.low.t)
								})}
					</dd>
				</div>
			{/if}
			{#if lifeguarded}
				<div class="wide">
					<dt>{t('bathing.watch')}</dt>
					<dd>{t('bathing.lifeguarded')}</dd>
				</div>
			{/if}
		</dl>
		{#if near}<p class="muted small">{t('bathing.qualityNote')}</p>{/if}
		{#if baines}
			<p class="muted small">
				{bainesNote[0]}<a href={BAINES_SOURCE} rel="noopener noreferrer">{t('bathing.bainesSource')}</a
				>{bainesNote[1] ?? ''}
			</p>
		{/if}

		{#if forecast && verdicts}
			<h3>{t('frieze.title')}</h3>
			<SpotFrieze
				{lang}
				hours={forecast.hours}
				activities={verdicts.activities}
				chosen={activity}
				sun={verdicts.sun}
				extremes={verdicts.tide?.extremes ?? []}
				from={forecast.generated}
				{unit}
			/>
		{:else if detail.status === 'loading'}
			<p class="muted">{t('bubble.loading')}</p>
		{:else if detail.status === 'failed'}
			<p class="note">{t('bubble.failed')}</p>
		{/if}

		<!-- The details, folded: the criteria of each verdict, the surf hour by hour, the tide of the day, the weather. -->
		{#if verdicts}
			<details class="fold">
				<summary>{t('details.verdicts')}</summary>
				<PlaceAnswer {lang} v={verdicts} active={activity} {onpick} />
			</details>
		{/if}
		{#if forecast}
			<details class="fold">
				<summary>{t('details.surf')}</summary>
				{#if hour}
					<h3>{t('bubble.now')} · {hourLabel(lang, hour.t)}</h3>
					<dl class="facts">
						{#if swellText(lang, hour.swell)}<dt>{surfText(lang, 'swell')}</dt>
							<dd>{swellText(lang, hour.swell)}</dd>{/if}
						{#if hour.secondary?.height && hour.secondary.height >= 0.05 && swellText(lang, hour.secondary)}<dt
							>
								{surfText(lang, 'secondary')}
							</dt>
							<dd>{swellText(lang, hour.secondary)}</dd>{/if}
						{#if hour.angle != null}<dt>{surfText(lang, 'criterion.swell_direction')}</dt>
							<dd>{Math.round(hour.angle)}°</dd>{/if}
						{#if windSaid(hour.wind)}<dt>{surfText(lang, 'wind')}</dt>
							<dd>{windSaid(hour.wind)}</dd>{/if}
						{#if tideSaid(hour.tide, tideTrend)}<dt>{surfText(lang, 'tide')}</dt>
							<dd>{tideSaid(hour.tide, tideTrend)}</dd>{/if}
					</dl>
					{#if hour.sheltered}<p class="muted small">{surfText(lang, 'sheltered')}</p>{/if}
				{/if}
				{#if forecast.best}
					<p class="best">
						<b>{t('bubble.best')}</b>
						{dayLabel(lang, forecast.best.t)}, {hourLabel(lang, forecast.best.t)} ·
						{surfText(lang, 'points', {
							points: forecast.best.rating.points,
							outOf: forecast.best.rating.outOf
						})}
					</p>
				{/if}
				<div class="chart">
					<SurfChart {lang} hours={forecast.hours} best={forecast.best?.t ?? null} now={forecast.generated} />
				</div>
				<p class="muted small">{surfText(lang, 'chartNote')}</p>
			</details>
		{/if}
		<details class="fold">
			<summary>{t('tab.tide')}</summary>
			<TideSection {lang} at={tideAt} heading="h3" />
		</details>
		<details class="fold">
			<summary>{t('tab.weather')}</summary>
			{#if weather.status === 'ok'}
				<PointWeather {lang} weather={weather.value} place={spot} parts={['now', 'rain', 'days', 'marine']} />
			{:else if weather.status === 'budget'}
				<p class="note">{t('weather.budget')}</p>
			{:else if weather.status === 'failed'}
				<p class="note">{t('weather.failed')}</p>
			{:else}
				<p class="muted">{t('weather.loading')}</p>
			{/if}
		</details>

		<p class="more"><a href="/surf/{spot.id}">{t('bubble.full')}</a></p>
		<Credits
			{lang}
			credits={[
				forecast?.attribution,
				verdicts?.attribution,
				weather.status === 'ok' ? weather.value.attribution : null,
				weather.status === 'ok' ? weather.value.marine?.attribution : null,
				tide.value?.attribution,
				sites.status === 'ok' && near ? sites.attribution : null
			]}
		/>
	</div>
</section>

<style>
	.bubble {
		display: flex;
		flex-direction: column;
		min-height: 0;
		max-height: 100%;
		background: var(--island-bg-strong, var(--surface));
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		color: var(--ink);
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: var(--island-radius, 14px);
		box-shadow: var(--island-shadow, 0 10px 30px rgba(0, 0, 0, 0.25));
		overflow: hidden;
	}
	.head {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 10px;
		padding: 14px 14px 8px 16px;
	}
	.head h2 {
		margin: 0;
		font-size: 20px;
		line-height: 1.2;
	}
	.head p {
		margin: 2px 0 0;
	}
	.close {
		flex: none;
		width: 36px;
		height: 36px;
		display: grid;
		place-items: center;
		border: 1px solid var(--line);
		border-radius: 50%;
		background: var(--surface);
		color: var(--ink);
		cursor: pointer;
	}
	.close:hover {
		border-color: var(--accent);
	}
	.close svg {
		width: 14px;
		height: 14px;
		stroke: currentColor;
		stroke-width: 2;
		stroke-linecap: round;
	}
	.body {
		flex: 1 1 auto;
		min-height: 0;
		overflow-y: auto;
		overscroll-behavior: contain;
		padding: 12px 16px;
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.body :global(.card.top) {
		border: 0;
		padding: 0;
	}
	.body :global(.card.top h2) {
		font-size: 17px;
	}
	.body h3 {
		margin: 4px 0 0;
		font-size: 15px;
	}
	/* The four activities: a tile each, its top in the colour of the verdict (the word says it too). */
	.acts {
		display: grid;
		grid-template-columns: repeat(4, minmax(0, 1fr));
		gap: 6px;
	}
	.act {
		--vc: var(--sev-none);
		display: flex;
		flex-direction: column;
		align-items: flex-start;
		gap: 2px;
		padding: 7px 8px;
		border: 1px solid var(--line);
		border-top: 4px solid var(--vc);
		border-radius: var(--radius);
		background: color-mix(in srgb, var(--ink) 4%, var(--surface));
		color: inherit;
		font: 12px/1.25 var(--font-body);
		text-align: left;
		cursor: pointer;
	}
	.act b {
		font-size: 13px;
	}
	.act .vw {
		font-weight: 600;
	}
	.act:hover {
		border-color: var(--accent);
		border-top-color: var(--vc);
	}
	.act[aria-pressed='true'] {
		box-shadow: 0 0 0 2px var(--accent);
	}
	.act.v-good {
		--vc: var(--sev-green);
	}
	.act.v-possible {
		--vc: var(--sev-yellow);
	}
	.act.v-poor {
		--vc: var(--sev-red);
	}
	.rose {
		display: flex;
		align-items: center;
		gap: 14px;
	}
	.score {
		margin-left: auto;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 2px;
		text-align: center;
	}
	.score svg {
		width: 58px;
		height: 58px;
	}
	.score-track,
	.score-arc {
		fill: none;
		stroke-width: 5;
	}
	.score-track {
		stroke: color-mix(in srgb, var(--ink) 14%, transparent);
	}
	.score-arc {
		stroke: var(--figure);
		stroke-linecap: round;
	}
	.score text {
		font: 700 16px var(--font-body);
		fill: var(--ink);
		text-anchor: middle;
	}
	/* The figures of the hour: a tile each, the value large, what explains it small. */
	.tiles {
		display: grid;
		grid-template-columns: repeat(2, minmax(0, 1fr));
		gap: 6px;
		margin: 0;
	}
	.tiles > div {
		padding: 7px 10px;
		border-radius: var(--radius);
		background: color-mix(in srgb, var(--ink) 4%, var(--surface));
		border: 1px solid var(--line);
		min-width: 0;
	}
	.tiles > div.wide {
		grid-column: 1 / -1;
	}
	.tiles dt {
		font-size: 11px;
		letter-spacing: 0.05em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.tiles dd {
		margin: 2px 0 0;
		font-size: 14px;
		font-variant-numeric: tabular-nums;
	}
	.tiles dd b {
		font-size: 17px;
		display: block;
	}
	.tiles dd small {
		display: block;
		color: var(--muted);
		font-size: 12px;
		line-height: 1.3;
	}
	.fold {
		border-top: 1px solid var(--line);
		padding-top: 8px;
	}
	.fold summary {
		cursor: pointer;
		font-weight: 600;
		font-size: 14.5px;
	}
	.fold[open] summary {
		margin-bottom: 8px;
	}
	.rose > svg {
		flex: none;
		width: 132px;
		height: 132px;
	}
	.ring {
		fill: none;
		stroke: var(--line);
		stroke-width: 1.5;
	}
	.rose > svg text {
		font: 600 10px var(--font-body);
		fill: var(--muted);
		text-anchor: middle;
	}
	.sea {
		fill: var(--figure-soft);
	}
	.shore {
		stroke: var(--ink);
		stroke-width: 3;
		stroke-linecap: round;
	}
	.swell,
	.wind {
		fill: none;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	.swell {
		stroke: var(--figure);
		stroke-width: 3.5;
	}
	.wind {
		stroke: var(--ink);
		stroke-width: 2;
		stroke-dasharray: 4 3;
	}
	.keys {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: 6px;
		font-size: 14px;
	}
	.keys li {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.key {
		flex: none;
		width: 22px;
		height: 10px;
		border-radius: 3px;
	}
	.k-sea {
		background: var(--figure-soft);
		box-shadow: inset 0 -3px var(--ink);
	}
	.k-swell {
		height: 4px;
		background: var(--figure);
	}
	.k-wind {
		height: 2px;
		background: repeating-linear-gradient(90deg, var(--ink) 0 4px, transparent 4px 7px);
	}
	.facts {
		display: grid;
		grid-template-columns: auto minmax(0, 1fr);
		gap: 4px 12px;
		margin: 0;
		font-size: 14px;
	}
	.facts dt {
		color: var(--muted);
	}
	.facts dd {
		margin: 0;
		font-variant-numeric: tabular-nums;
	}
	.best {
		margin: 0;
		font-size: 14px;
	}
	.lead {
		margin: 0;
		font-size: 15px;
		line-height: 1.4;
	}
	/* The class of the water: a dot of the colour of its rank before its name. */
	.q::before {
		content: '';
		display: inline-block;
		width: 9px;
		height: 9px;
		margin-right: 6px;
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
	.q {
		font-weight: 600;
	}
	.chart {
		min-width: 0;
	}
	.more {
		margin: 4px 0 0;
		font-size: 14px;
		font-weight: 600;
	}
	.note {
		background: var(--figure-soft);
		border-radius: var(--radius);
		padding: 8px 10px;
		font-size: 14px;
		margin: 0;
	}
</style>
