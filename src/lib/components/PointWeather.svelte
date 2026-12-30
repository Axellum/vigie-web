<script lang="ts">
	// The weather of one grid point (`/v1/point`): now, the next hour, the next days, air, river, fires seen by
	// satellite, sea, space.
	// Every value comes from the API as it is. An unknown one is left out, never written as a dash (the owner, 2026-12-20: the
	// rule « aucun tiret pour une valeur inconnue », as on the card): a fact without its value goes with it, an empty cell of
	// the table of days stays empty. A block the API did not give is left out.
	import AirGauge from '#lib/components/AirGauge.svelte';
	import DroughtPanel from '#lib/components/DroughtPanel.svelte';
	import { droughtInBubble } from '#lib/drought.js';
	import FogLine from '#lib/components/FogLine.svelte';
	import FireRadar from '#lib/components/FireRadar.svelte';
	import Time from '#lib/components/Time.svelte';
	import WeatherCharts from '#lib/components/WeatherCharts.svelte';
	import { ensembleView, hourLabel, percent } from '#lib/ensemble.js';
	import { daySky } from '#lib/dayPage.js';
	import { number, calendarDay, clock } from '#lib/format.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import type { Place } from '#lib/near.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import type { PointWeather } from '#lib/types.js';
	import { DEFAULT_UNITS, type Units } from '#lib/units.js';
	import { compass, skyLabel } from '#lib/weather.js';
	import {
		boardPalette,
		rainColour,
		rainBars,
		rainHalfHour,
		rainOfHour,
		ratedPeak,
		RAIN_BAR_MIN
	} from '#lib/widget/board.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { highOf, lowOf } from '#lib/timeLoupe.js';
	import { dayRainColour, rainTone, saidDry, wetDay } from '#lib/widget/stripTones.js';
	import type { MeasuredComparison } from '#lib/weatherCharts.js';

	type Part =
		| 'now'
		| 'rain'
		| 'ensemble'
		| 'charts'
		| 'days'
		| 'air'
		| 'river'
		| 'fires'
		| 'marine'
		| 'space'
		| 'drought';
	const ALL: Part[] = [
		'now',
		'rain',
		'ensemble',
		'charts',
		'days',
		'air',
		'river',
		'fires',
		'marine',
		'space',
		'drought'
	];

	// `parts`: the blocks to show, so that the cards of a place can each hold their own.
	let {
		lang,
		weather,
		parts = ALL,
		units = DEFAULT_UNITS,
		measured = null,
		now,
		fine = false,
		place = null,
		brief = false
	}: {
		lang: Lang;
		weather: PointWeather & { stale?: boolean };
		parts?: Part[];
		units?: Units;
		measured?: MeasuredComparison | null;
		now?: number;
		/** A place the visitor keeps, read at about 1 km: its rain of the hour in steps of 5 minutes where PIAF gives them. */
		fine?: boolean;
		/** The place itself, for the line of the measured fog; without it the line is not drawn (a card whose summary has it). */
		place?: Place | null;
		/** A page that has the humidity, the pressure, the UV and the note of the sky in a folded row of its own (PlaceWeather). */
		brief?: boolean;
	} = $props();
	const fmt = $derived(placeFormat(lang, units));
	const show = (part: Part) => parts.includes(part);
	const tr = $derived(translator(lang));
	const day = (date: string) => calendarDay(lang, date, true);
	// Called on a known value only: an unknown one is left out by the markup.
	const unit = (value: number, u: string, digits = 1) => `${number(lang, value, digits)} ${u}`;
	const known = (v: number | string | null | undefined): v is number | string => v != null;
	const current = $derived(weather.current);
	const steps = $derived(weather.rain?.mmPerStep ?? null);
	// The quantities of rain in the colours of the classes of the rain, as the card's (`rainTone`): a rate as itself, a step by
	// its rate, a day by its wettest hour; none for a value written 0 or unknown.
	const tone = $derived(siteTheme.tone);
	// Martinique and Guadeloupe: the next half hour only (Météo-France's radar extended by Vigie), never called an hour.
	const halfHour = $derived(rainHalfHour(weather.rain));
	// A card that passes no time reads the rain at the time of the browser: the steps past do not count.
	const at = $derived(now ?? Date.now() / 1000);
	// The rain of the hour as the home page and the card say it: the rate the radar measures now included.
	const rain = $derived(rainOfHour(weather, at));
	const stepMax = $derived(steps ? Math.max(0.1, ...steps) : 0.1);
	// A kept place: the 5-minute rates (mm/h) of the point, PIAF's own steps, rather than the quarter hours they add up to.
	// Each step at its own time, the steps already past dropped (PIAF is published late, then kept a few minutes).
	const rates = $derived(
		fine && weather.rain?.rate5mMmH?.length ? rainBars(weather, at).filter((b) => b.minutes === 5) : null
	);
	const rateMax = $derived(Math.max(0.1, ratedPeak(rates ?? [])));
	// A step wet with no rate known (the radar saw a shower within 5 km): a dashed outline as tall as the smallest bar of the
	// board's, in the colour of a light rain, and no figure (the card's noRateMark).
	const P = $derived(boardPalette(tone === 'dark' ? 'dark' : 'light'));
	const noRateColour = $derived(rainColour(P, 0));

	// What the AROME-PI model forecasts for the next hours: one line per signal, nothing when it forecasts none.
	// A model forecast, not a warning: the wording says so.
	const PRECIPITATION_LINE = {
		freezing: 'w.st.type.freezing',
		snow: 'w.st.type.snow',
		wet_snow: 'w.st.type.wet_snow',
		rain_snow: 'w.st.type.rain_snow',
		ice_pellets: 'w.st.type.ice_pellets',
		snow_pellets: 'w.st.type.snow_pellets',
		hail: 'w.st.type.hail'
	} as const;
	const shortTermLines = $derived.by(() => {
		const s = weather.shortTerm;
		if (!s) return [];
		const lines: { text: string; at: number | null }[] = [];
		if (s.gust.level !== 'none' && s.gust.maxKmh != null) {
			lines.push({ text: tr(`w.st.gust.${s.gust.level}`, { v: fmt.wind(s.gust.maxKmh) }), at: s.gust.at });
		}
		if (s.hail.level !== 'none') lines.push({ text: tr(`w.st.hail.${s.hail.level}`), at: s.hail.at });
		if (s.visibility.level !== 'none' && s.visibility.minM != null) {
			lines.push({
				text: tr(`w.st.vis.${s.visibility.level}`, { v: number(lang, s.visibility.minM, 0) }),
				at: s.visibility.at
			});
		}
		for (const span of s.precipitation) {
			const key = PRECIPITATION_LINE[span.kind as keyof typeof PRECIPITATION_LINE];
			if (key) lines.push({ text: tr(key), at: span.first });
		}
		return lines;
	});

	// The ensemble forecast: bars of the next 24 hours and a few chips, in the hours of the place. Nothing without it.
	const ensemble = $derived(ensembleView(weather.probabilities, weather.utcOffsetS));
	const CHIP_KEY = {
		rain5: 'w.ens.rain5',
		gust: 'w.ens.gust',
		storm: 'w.ens.storm',
		hail: 'w.ens.hail',
		snow: 'w.ens.snow'
	} as const;
	// The gust threshold of the model, 30 knots, in the reader's wind unit.
	const GUST_THRESHOLD_KMH = 30 * 1.852;
</script>

<!-- A sentence of the rain of the hour with its rate in the colour of its class, as the steps below it. -->
<!-- A rate unknown (the radar extended in Martinique): the sentence without it, never a dash. -->
{#snippet rainSome(key: 'w.rainSome' | 'w.rainSome30', mmH: number | null)}
	{#if mmH == null}{tr(key === 'w.rainSome' ? 'w.rainSomeNoRate' : 'w.rainSome30NoRate')}{:else}
		{@const [before, after] = tr(key, { v: '\u0000' }).split('\u0000')}
		{before}<span class="data" style:color={rainTone(tone, mmH)}>{number(lang, mmH)}</span>{after}
	{/if}
{/snippet}

<div class="weather">
	{#if weather.stale && show('now')}
		<!-- A copy the API could not read again says its age: the time of its bulletin, as the card of a place does. -->
		<p class="note stale">
			{tr('near.weatherStale')}
			{#if weather.generated != null}{tr('home.asOf')} <Time {lang} unix={weather.generated} />{/if}
		</p>
	{/if}

	{#if current && show('now')}
		<div class="now card">
			<div class="headline">
				{#if known(current.tempC)}<span class="temp data">{fmt.temp(current.tempC)}</span>{/if}
				<span class="sky">
					<span class="muted small">{tr('w.now')}</span>
					{#if known(current.code)}<strong>{skyLabel(lang, current.code)}</strong>{/if}
					<FogLine {lang} {weather} {place} />
					{#if current.feelsLikeC != null}
						<span class="muted">{tr('w.feels', { t: fmt.temp(current.feelsLikeC) })}</span>
					{/if}
				</span>
			</div>
			<dl class="facts">
				<!-- The wind with what of it is known: a gust known without the mean wind stays, alone. -->
				{#if known(current.windKmh) || known(current.gustKmh)}
					<dt>{tr('w.wind')}</dt>
					<dd class="data">
						{#if known(current.windKmh)}{fmt.wind(current.windKmh)}
							{#if known(current.windDeg)}{compass(
									lang,
									current.windDeg
								)}{/if}{/if}{#if known(current.gustKmh)}{#if known(current.windKmh)}{', '}{/if}{tr('w.gust', {
								v: fmt.wind(current.gustKmh)
							})}{/if}
					</dd>
				{/if}
				{#if !brief && known(current.humidityPct)}
					<dt>{tr('w.humidity')}</dt>
					<dd class="data">{unit(current.humidityPct, '%', 0)}</dd>
				{/if}
				{#if !brief && known(current.pressureHpa)}
					<dt>{tr('w.pressure')}</dt>
					<dd class="data">{unit(current.pressureHpa, 'hPa', 0)}</dd>
				{/if}
				{#if !brief && known(current.uv)}
					<dt>{tr('w.uv')}</dt>
					<dd class="data">{number(lang, current.uv)}</dd>
				{/if}
			</dl>
		</div>
	{/if}

	{#if weather.rain && show('rain')}
		<section class="part">
			<h3>{tr(halfHour ? 'w.rain30' : 'w.rain60')}</h3>
			{#if halfHour}
				<p>
					{#if rain.wet}{@render rainSome('w.rainSome30', rain.peak)}{:else if rain.wet === false}{tr(
							'w.rainNone30'
						)}{:else}{tr('start.rainNone')}{/if}
				</p>
				<p class="muted small">{tr('w.rainRadarExtended')}</p>
			{:else if rain.wet === false}
				<p>{tr('w.rainNone')}</p>
			{:else if rain.wet}
				<p>{@render rainSome('w.rainSome', rain.peak)}</p>
			{:else if !rates?.length}
				<p>{tr('start.rainNone')}</p>
			{/if}
			{#if rates?.length}
				<ol class="steps five" aria-label={tr('w.rainFive')}>
					{#each rates as b, i (i)}
						<li>
							{#if b.noRate}
								<span
									class="bar no-rate"
									style:--nr={noRateColour}
									style:--nr-h="{RAIN_BAR_MIN}px"
									aria-hidden="true"
								></span>
								<span class="data small"></span>
							{:else}
								<span
									class="bar"
									style:--h="{Math.round((b.r / rateMax) * 100)}%"
									style:--rain={rainColour(P, b.r)}
									aria-hidden="true"
								></span>
								<span class="data small" style:color={rainTone(tone, b.r)}
									>{number(lang, b.r)}<span class="visually-hidden">{' mm/h'}</span></span
								>
							{/if}
							<span class="muted small"
								>{b.known ? fmt.hour(b.at, weather.utcOffsetS) : tr('w.rainStep', { m: 5 * (i + 1) })}</span
							>
						</li>
					{/each}
				</ol>
				<p class="muted small">{tr('w.rainFiveUnit')}</p>
			{:else if steps}
				{#if fine}<p class="muted small">{tr('w.rainQuarterOnly')}</p>{/if}
				<ol class="steps">
					{#each steps as mm, i (i)}
						<li>
							<span
								class="bar"
								style:--h="{Math.round((mm / stepMax) * 100)}%"
								style:--rain={rainColour(P, (mm * 60) / (weather.rain.stepMinutes ?? 15))}
								aria-hidden="true"
							></span>
							<span class="data small" style:color={rainTone(tone, mm, weather.rain.stepMinutes ?? 15)}
								>{number(lang, mm)} mm</span
							>
							<span class="muted small"
								>{tr('w.rainStep', { m: (weather.rain.stepMinutes ?? 15) * (i + 1) })}</span
							>
						</li>
					{/each}
				</ol>
			{/if}
		</section>
	{/if}

	{#if shortTermLines.length && show('rain')}
		<section class="part">
			<h3>{tr('w.st.title')}</h3>
			<ul class="st">
				{#each shortTermLines as line (line.text)}
					<li>
						{line.text}{#if line.at != null}, {tr('w.st.from')} <Time {lang} sentence unix={line.at} />{/if}.
					</li>
				{/each}
			</ul>
			<p class="muted small">
				{tr('w.st.note')}
				{#if weather.shortTerm?.runUtc != null}
					{tr('w.st.run', {
						run: clock(lang, weather.shortTerm.runUtc, lang === 'fr' ? 'Europe/Paris' : 'UTC')
					})}
				{/if}
			</p>
		</section>
	{/if}

	{#if ensemble && show('ensemble')}
		<section class="part" aria-labelledby="ens-title">
			<h3 id="ens-title">{tr('w.ens.title')}</h3>
			<ol class="ens-bars" style:--n={ensemble.bars.length} aria-label={tr('w.ens.bars')}>
				{#each ensemble.bars as bar, i (i)}
					<li>
						{#if known(bar.rain1Pct)}
							<span class="visually-hidden">
								{tr('w.ens.bar', { h: hourLabel(lang, bar.endMinutes), p: percent(lang, bar.rain1Pct) })}
							</span>
						{/if}
						<span class="ens-plot" aria-hidden="true">
							<span class="ens-bar" class:high={bar.high} style:--h="{bar.rain1Pct ?? 0}%">
								{#if known(bar.rain1Pct)}<span class="ens-value data">{bar.rain1Pct}</span>{/if}
							</span>
						</span>
						<span class="ens-hour data muted" aria-hidden="true">{hourLabel(lang, bar.endMinutes)}</span>
					</li>
				{/each}
			</ol>
			{#if ensemble.chips.length}
				<ul class="ens-chips">
					{#each ensemble.chips as chip (chip.kind)}
						<li class="ens-chip" class:strong={chip.strong}>
							{tr(CHIP_KEY[chip.kind], {
								p: percent(lang, chip.pct),
								v: fmt.wind(GUST_THRESHOLD_KMH),
								h: chip.atMinutes == null ? '' : hourLabel(lang, chip.atMinutes)
							})}
						</li>
					{/each}
				</ul>
			{/if}
			<p class="muted small">{tr('w.ens.legend')}</p>
			<p class="muted small">
				{ensemble.runUtc == null
					? tr('w.ens.creditNoRun')
					: tr('w.ens.credit', {
							run: clock(lang, ensemble.runUtc, lang === 'fr' ? 'Europe/Paris' : 'UTC')
						})}
			</p>
		</section>
	{/if}

	{#if show('charts')}
		<WeatherCharts {lang} {weather} {units} {measured} {now} />
	{/if}

	{#if weather.daily.length && show('days')}
		<section class="part">
			<h3>{tr('w.days')}</h3>
			<div class="scroll">
				<table>
					<thead>
						<tr>
							<th scope="col">{tr('w.day')}</th>
							<th scope="col">{tr('w.sky')}</th>
							<th scope="col" class="num">{tr('w.min')}</th>
							<th scope="col" class="num">{tr('w.max')}</th>
							<th scope="col" class="num">{tr('w.rain')}</th>
							<th scope="col" class="num">{tr('w.rainProbability')}</th>
							<th scope="col" class="num">{tr('w.windMax')}</th>
						</tr>
					</thead>
					<tbody>
						{#each weather.daily as d (d.date)}
							{@const dry = saidDry(d.rainMm, d.rainProbabilityPct) && !d.snowfallCm}
							<tr>
								<th scope="row">{day(d.date)}</th>
								<td
									>{#if known(d.code)}{daySky(lang, weather, d, at)}{/if}</td
								>
								<td class="num data"
									>{#if known(lowOf(d))}{`${fmt.deg(lowOf(d))}°`}{/if}</td
								>
								<td class="num data"
									>{#if known(highOf(d))}{`${fmt.deg(highOf(d))}°`}{/if}</td
								>
								<td class="num data" style:color={dayRainColour(tone, d)}
									>{#if wetDay(d.rainMm)}{unit(d.rainMm, 'mm')}{:else if dry}{tr('day.dry')}{/if}</td
								>
								<td class="num data"
									>{#if known(d.rainProbabilityPct)}{unit(d.rainProbabilityPct, '%', 0)}{/if}</td
								>
								<td class="num data"
									>{#if known(d.windMaxKmh)}{fmt.wind(d.windMaxKmh)}{/if}</td
								>
							</tr>
						{/each}
					</tbody>
				</table>
			</div>
			<p class="muted small">{tr('w.daysNote')}</p>
		</section>
	{/if}

	<div class="grid">
		{#if weather.air && show('air')}
			<section class="part card">
				<h3>
					{tr('w.air')}{#if weather.air.stale}<span class="muted small"> · {tr('w.stale')}</span>{/if}
				</h3>
				<AirGauge {lang} air={weather.air} hourly={weather.airHourly ?? null} {now} />
			</section>
		{/if}

		{#if weather.river && show('river')}
			<section class="part card">
				<h3>
					{tr('w.river')}{#if weather.river.stale}<span class="muted small"> · {tr('w.stale')}</span>{/if}
				</h3>
				<dl class="facts">
					{#if known(weather.river.todayM3s)}
						<dt>{tr('w.riverToday')}</dt>
						<dd class="data">{unit(weather.river.todayM3s, 'm³/s')}</dd>
					{/if}
					{#if known(weather.river.meanM3s)}
						<dt>{tr('w.riverMean')}</dt>
						<dd class="data">{unit(weather.river.meanM3s, 'm³/s')}</dd>
					{/if}
					{#if known(weather.river.maxM3s)}
						<dt>{tr('w.riverMax')}</dt>
						<dd class="data">{unit(weather.river.maxM3s, 'm³/s')}</dd>
					{/if}
				</dl>
				<p class="muted small">{tr('w.riverNote')}</p>
			</section>
		{/if}

		{#if weather.fires && show('fires')}
			{@const fires = weather.fires}
			<section class="part card">
				<h3>{tr('w.fires')}</h3>
				{#if fires.stale}
					<p class="muted small">
						{#if fires.readAt != null}{tr('w.firesStale')} <Time {lang} unix={fires.readAt} />{:else}{tr(
								'w.firesStaleNoTime'
							)}{/if}
					</p>
				{/if}
				<FireRadar {lang} {fires} lat={weather.lat} lon={weather.lon} {now} />
			</section>
		{/if}

		{#if weather.marine && show('marine')}
			<section class="part card">
				<h3>
					{tr('w.marine')}{#if weather.marine.stale}<span class="muted small"> · {tr('w.stale')}</span>{/if}
				</h3>
				<dl class="facts">
					{#if known(weather.marine.waveM)}
						<dt>{tr('w.wave')}</dt>
						<dd class="data">
							{fmt.length(weather.marine.waveM)}
							{#if known(weather.marine.waveDeg)}{compass(lang, weather.marine.waveDeg)}{/if}
							{#if known(weather.marine.wavePeriodS)}{unit(weather.marine.wavePeriodS, 's', 0)}{/if}
						</dd>
					{/if}
					{#if known(weather.marine.swellM)}
						<dt>{tr('w.swell')}</dt>
						<dd class="data">
							{fmt.length(weather.marine.swellM)}
							{#if known(weather.marine.swellDeg)}{compass(lang, weather.marine.swellDeg)}{/if}
							{#if known(weather.marine.swellPeriodS)}{unit(weather.marine.swellPeriodS, 's', 0)}{/if}
						</dd>
					{/if}
					{#if known(weather.marine.currentKmh)}
						<dt>{tr('w.current')}</dt>
						<dd class="data">
							{fmt.wind(weather.marine.currentKmh, 1)}
							{#if known(weather.marine.currentDeg)}{compass(lang, weather.marine.currentDeg)}{/if}
						</dd>
					{/if}
				</dl>
			</section>
		{/if}

		{#if weather.space && show('space')}
			<section class="part card">
				<h3>{tr('w.space')}</h3>
				<dl class="facts">
					{#if known(weather.space.kp)}
						<dt>{tr('w.kp')}</dt>
						<dd class="data">{number(lang, weather.space.kp)}</dd>
					{/if}
					{#if known(weather.space.storm)}
						<dt>{tr('w.storm')}</dt>
						<dd class="data">{weather.space.storm}</dd>
					{/if}
				</dl>
			</section>
		{/if}
	</div>

	{#if weather.drought && droughtInBubble(weather.drought) && show('drought')}
		<DroughtPanel {lang} status={weather.drought} />
	{/if}

	{#if !brief && (show('now') || show('days'))}<p class="muted small">{tr('w.skyNote')}</p>{/if}
</div>

<style>
	.weather {
		display: flex;
		flex-direction: column;
		gap: 14px;
		min-width: 0;
	}
	.note {
		background: var(--figure-soft);
		border-radius: var(--radius);
		padding: 8px 10px;
		font-size: 14px;
	}
	.now {
		display: flex;
		flex-wrap: wrap;
		gap: 12px 28px;
		align-items: center;
	}
	.headline {
		display: flex;
		gap: 14px;
		align-items: center;
	}
	.temp {
		font-size: 34px;
		line-height: 1;
	}
	.sky {
		display: flex;
		flex-direction: column;
	}
	.part {
		display: flex;
		flex-direction: column;
		gap: 8px;
		min-width: 0;
	}
	.part h3 {
		font-size: 16px;
	}
	.steps {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(4, minmax(0, 1fr));
		gap: 8px;
		max-width: 420px;
	}
	.steps.five {
		grid-template-columns: repeat(6, minmax(0, 1fr));
		gap: 4px 6px;
	}
	.steps li {
		display: flex;
		flex-direction: column;
		gap: 2px;
	}
	.bar {
		height: 44px;
		border-bottom: 2px solid var(--line);
		background: linear-gradient(to top, var(--rain) var(--h), transparent var(--h));
		border-radius: 3px 3px 0 0;
	}
	.bar.no-rate {
		position: relative;
		background: none;
	}
	.bar.no-rate::after {
		content: '';
		position: absolute;
		inset: auto 0 0;
		height: var(--nr-h);
		border: 1px dashed var(--nr);
		box-sizing: border-box;
	}
	.ens-bars {
		list-style: none;
		margin: 14px 0 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(var(--n), minmax(0, 1fr));
		gap: 4px;
		max-width: 520px;
	}
	.ens-bars li {
		display: flex;
		flex-direction: column;
		gap: 4px;
		min-width: 0;
	}
	.ens-plot {
		position: relative;
		height: 96px;
		display: block;
	}
	.ens-bar {
		position: absolute;
		left: 0;
		right: 0;
		bottom: 0;
		height: var(--h);
		min-height: 2px;
		background: var(--surf-q2);
		border-radius: 3px 3px 0 0;
	}
	.ens-bar.high {
		background: var(--surf-q3);
	}
	.ens-value {
		position: absolute;
		left: 0;
		right: 0;
		bottom: 100%;
		text-align: center;
		font-size: 11px;
		font-weight: 600;
		line-height: 1;
	}
	.ens-hour {
		text-align: center;
		font-size: 11px;
		white-space: nowrap;
	}
	.ens-chips {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
	}
	.ens-chip {
		border: 1px solid var(--line);
		background: var(--figure-soft);
		border-radius: 14px;
		padding: 2px 10px;
		font-size: 13px;
	}
	/* From 50 %: a heavier outline and weight in the colour of the figures, never a colour of the official warnings (the value is in the text). */
	.ens-chip.strong {
		border-color: var(--figure);
		box-shadow: inset 0 0 0 1px var(--figure);
		font-weight: 600;
	}
	.st {
		margin: 0;
		padding-left: 18px;
		display: grid;
		gap: 4px;
	}
	.scroll {
		overflow-x: auto;
	}
	table {
		border-collapse: collapse;
		font-size: 14px;
		min-width: 100%;
	}
	th,
	td {
		padding: 6px 10px 6px 0;
		text-align: left;
		border-bottom: 1px solid var(--line);
		white-space: nowrap;
	}
	thead th {
		font-size: 12.5px;
		color: var(--muted);
		font-weight: 600;
	}
	.num {
		text-align: right;
	}
	.grid {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(min(100%, 260px), 1fr));
		gap: 12px;
	}
</style>
