<script lang="ts">
	// The forecast of one spot for the next three days, as the API worked it out: at the top the sea of the hour, three days
	// and the tide of the day chosen (BeachBoard, the sketch "Mer B"), then the best slot with its rating explained criterion by
	// criterion, then every daylight hour (the night ones on demand), each one opening on its rating.
	import { number } from '#lib/format.js';
	import { rounded } from '#lib/rounded.js';
	import { onMount } from 'svelte';
	import ActivityVerdicts from '#lib/components/ActivityVerdicts.svelte';
	import CoastalStation from '#lib/components/CoastalStation.svelte';
	import BeachBoard from '#lib/sea/BeachBoard.svelte';
	import Credits from '#lib/components/Credits.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import SurfChart from '#lib/components/SurfChart.svelte';
	import { activityText, type ActivityId } from '#lib/activities.js';
	import { DEFAULT_CHOICE, readChoice, updateChoice, type SeaChoice } from '#lib/sea/choice.js';
	import { apiSentence } from '#lib/sea/text.js';
	import PlaceAnswer from '#lib/sea/PlaceAnswer.svelte';
	import { spotWeatherUrl } from '#lib/sea/spotRequests.js';
	import { lacksWind, withWeatherWind } from '#lib/sea/spotWind.js';
	import {
		compass,
		criterionValue,
		dayLabel,
		hourLabel,
		hoursByDay,
		ruleText,
		share,
		surfText,
		swellText,
		windText,
		type SurfHour,
		type SurfRating
	} from '#lib/surf.js';
	import type { PointWeather } from '#lib/types.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	// Where the sea gives no wind or no gusts, those of the weather at the spot (`spotWind.ts`): asked by the browser, and only then,
	// from the share of the day of the drawings of the beaches (`scene=1`): the sea lacks its wind at every spot at once when a source
	// fails, and the share of the home page must not pay for it. Without an answer the hours stay as the sea gave them.
	let weather = $state.raw<{ id: string; value: PointWeather } | null>(null);
	$effect(() => {
		const { id, forecast } = data;
		if (!forecast || !lacksWind(forecast.hours)) return;
		const leaving = new AbortController();
		void (async () => {
			try {
				const response = await fetch(`${spotWeatherUrl(forecast.spot)}&scene=1`, { signal: leaving.signal });
				if (response.ok) weather = { id, value: (await response.json()) as PointWeather };
			} catch {
				// Offline, or the visitor left.
			}
		})();
		return () => leaving.abort();
	});
	const air = $derived(weather?.id === data.id ? weather.value : null);
	const said = $derived(data.forecast ? withWeatherWind(data.forecast.hours, air?.hourly) : null);
	const f = $derived(data.forecast && said ? { ...data.forecast, hours: said.hours } : null);
	let night = $state(false);
	// The activity and the wind unit the visitor chose on the sea pages, kept in this browser only: read once the page is up.
	let choice = $state<SeaChoice>(DEFAULT_CHOICE);
	onMount(() => {
		choice = readChoice();
	});
	const pick = (id: ActivityId) => {
		choice = updateChoice({ activity: id });
	};
	const days = $derived(f ? hoursByDay(f.hours, night) : []);
	// What the spot is, in one line (its place, the way it faces, its opening, its bottom, its lifeguards).
	const spotLine = $derived(
		f
			? [
					f.spot.place,
					surfText(lang, 'facing', { dir: compass(lang, f.spot.facing), deg: f.spot.facing }),
					f.spot.openWaterWidth != null &&
						surfText(lang, 'openWater', { deg: Math.round(f.spot.openWaterWidth) }),
					f.spot.bottom && surfText(lang, `bottom.${f.spot.bottom}`),
					f.spot.lifeguarded === true && surfText(lang, 'lifeguarded')
				]
					.filter(Boolean)
					.join(' · ')
			: ''
	);
	// Rounded as the card writes it (`rounded`): never « -0 m »; the sign of the tide only for a height written above 0.
	const fmt = (v: number, digits = 1) => number(lang, v, digits);
	const tideText = (h: SurfHour) =>
		h.tide
			? `${rounded(h.tide.height, 2) > 0 ? '+' : ''}${fmt(h.tide.height, 2)} m · ${surfText(lang, `trend.${h.tide.trend}`)}`
			: null;
</script>

<Seo
	title={f
		? `${surfText(lang, 'page')} · ${f.spot.name}${f.spot.place ? `, ${f.spot.place}` : ''}`
		: surfText(lang, 'page')}
	description={surfText(lang, 'pageIntro')}
/>

{#snippet bar(r: SurfRating | null)}
	{#if r}
		<span class="score" title={surfText(lang, 'points', { points: r.points, outOf: r.outOf })}>
			<span class="meter" aria-hidden="true"><span style:width="{(share(r) ?? 0) * 100}%"></span></span>
			<span class="data">{r.points}/{r.outOf}</span>
		</span>
	{:else}
		<span class="muted small">{surfText(lang, 'noRating')}</span>
	{/if}
{/snippet}

{#snippet why(r: SurfRating)}
	<ul class="criteria">
		{#each r.criteria as c (c.name)}
			<li>
				<span class="name">{surfText(lang, `criterion.${c.name}`)}</span>
				<span class="data">{criterionValue(lang, c) ?? surfText(lang, 'unknownValue')}</span>
				<span class="data pts">{c.points == null ? surfText(lang, 'notScored') : `${c.points}/${c.max}`}</span
				>
				{#if f && ruleText(lang, f.rules, c.name)}<span class="rule muted small"
						>{ruleText(lang, f.rules, c.name)}</span
					>{/if}
			</li>
		{/each}
	</ul>
{/snippet}

<div class="page spot">
	<header class="intro">
		<p class="small"><a href="/surf">← {surfText(lang, 'back')}</a></p>
		{#if f}
			<h1>{f.spot.name}</h1>
			<p class="muted">{spotLine}</p>
		{:else}
			<h1>{surfText(lang, 'page')}</h1>
		{/if}
	</header>

	{#if !f}
		<p class="note">{surfText(lang, 'unavailable')}</p>
	{:else}
		<BeachBoard {lang} forecast={f} tides={data.tides} now={f.generated} />

		{#if data.verdicts}
			<PlaceAnswer {lang} v={data.verdicts} active={choice.activity} onpick={pick} />
		{/if}

		<section class="card best">
			<h2>{surfText(lang, 'best')}</h2>
			{#if f.best}
				<p class="when">
					<strong>{dayLabel(lang, f.best.t)}, {hourLabel(lang, f.best.t)}</strong>
					{@render bar(f.best.rating)}
				</p>
				{@const hour = f.hours.find((h) => h.t === f.best?.t)}
				{#if hour}
					<p class="figs">
						{#if swellText(lang, hour.swell)}<span
								><b>{surfText(lang, 'swell')}</b> {swellText(lang, hour.swell)}</span
							>{/if}
						{#if windText(lang, hour.wind)}<span
								><b>{surfText(lang, 'wind')}</b>
								{windText(lang, hour.wind)}{#if hour.wind.relative}, {surfText(
										lang,
										`relative.${hour.wind.relative}`
									)}{/if}</span
							>{/if}
						{#if tideText(hour)}<span><b>{surfText(lang, 'tide')}</b> {tideText(hour)}</span>{/if}
					</p>
				{/if}
				<h3>{surfText(lang, 'why')}</h3>
				{@render why(f.best.rating)}
				<p class="muted small">
					{surfText(lang, 'ours')}{#if ruleText(lang, f.rules, 'best_slot')}
						{' '}{surfText(lang, 'bestRule')}{ruleText(lang, f.rules, 'best_slot')}.{/if}
				</p>
			{:else}
				<p class="muted">{surfText(lang, 'bestNone')}</p>
			{/if}
		</section>

		{#if data.verdicts}
			<ActivityVerdicts
				{lang}
				v={data.verdicts}
				buoy={data.buoy}
				buoyAttribution={data.buoyAttribution}
				buoyMaxKm={data.buoyMaxKm}
				tides={data.tides}
				windUnit={choice.unit}
				bind:night
			/>
		{:else}
			<p class="note">{activityText(lang, 'unavailable')}</p>
		{/if}

		<CoastalStation {lang} station={data.station} windUnit={choice.unit} />

		{#if f.hours.length}
			<section class="block">
				<h2>{surfText(lang, 'chart')}</h2>
				<SurfChart {lang} hours={f.hours} best={f.best?.t ?? null} now={f.generated} />
				<p class="muted small">{surfText(lang, 'chartNote')}</p>
			</section>
		{/if}

		<section class="block">
			<h2>{surfText(lang, 'hours')}</h2>
			<p class="muted small">{surfText(lang, 'hoursNote')}</p>
			<label class="small"><input type="checkbox" bind:checked={night} /> {surfText(lang, 'showNight')}</label
			>
			{#each days as day (day.key)}
				<h3 class="day">{dayLabel(lang, day.t)}</h3>
				<div class="hours">
					{#each day.hours as h (h.t)}
						<details class="hour" class:night={h.daylight === false} class:top={h.t === f.best?.t}>
							<summary>
								<span class="data t">{hourLabel(lang, h.t)}</span>
								<span class="sw">{swellText(lang, h.swell) ?? ''}</span>
								<span class="wd"
									>{windText(lang, { ...h.wind, gust: null }) ?? ''}{#if h.wind.relative}
										{' '}<span class="muted small">{surfText(lang, `relative.${h.wind.relative}`)}</span
										>{/if}</span
								>
								<span class="rt">{@render bar(h.rating)}</span>
							</summary>
							<div class="more">
								<p class="figs">
									{#if h.sheltered === true}<span class="muted">{surfText(lang, 'sheltered')}</span>{/if}
									{#if swellText(lang, h.secondary)}<span
											><b>{surfText(lang, 'secondary')}</b> {swellText(lang, h.secondary)}</span
										>{/if}
									{#if h.power != null}<span><b>{surfText(lang, 'power')}</b> {fmt(h.power)} kW/m</span>{/if}
									{#if h.wind.gust != null}<span
											><b>{surfText(lang, 'gusts')}</b> {fmt(h.wind.gust, 0)} km/h</span
										>{/if}
									{#if tideText(h)}<span
											><b>{surfText(lang, 'tide')}</b>
											{tideText(h)}{#if h.tide?.stage}, {surfText(lang, `stage.${h.tide.stage}`)}{/if}</span
										>{/if}
								</p>
								{#if h.rating}{@render why(h.rating)}{/if}
							</div>
						</details>
					{/each}
				</div>
			{/each}
		</section>

		<section class="block">
			{#if f.model}<p class="muted small">{surfText(lang, 'model', { model: f.model })}</p>{/if}
			<p class="muted small">
				{surfText(lang, 'updated', {
					time: `${dayLabel(lang, f.generated)}, ${hourLabel(lang, f.generated)}`
				})}
			</p>
			{#if f.limits}
				{@const said = apiSentence(lang, f.limits)}
				<details class="limits">
					<summary class="small">{surfText(lang, 'limits')}</summary>
					<p class="small" lang={said.lang}>{said.text}</p>
				</details>
			{/if}
		</section>
	{/if}

	<Credits
		{lang}
		credits={[
			f?.attribution,
			said?.borrowed ? air?.attribution : null,
			data.verdicts?.attribution,
			data.buoy ? data.buoyAttribution : null,
			data.station?.attribution,
			data.tides?.attribution
		]}
	/>
</div>

<style>
	/* As wide as the map's pages: the head of the spot holds the scene, the rose and the tide side by side. */
	.page.spot {
		max-width: 1320px;
	}
	.page {
		display: flex;
		flex-direction: column;
		gap: 18px;
		min-width: 0;
	}
	.intro h1 {
		margin: 0 0 4px;
	}
	.block h2,
	.best h2 {
		margin: 0 0 8px;
	}
	h3 {
		margin: 12px 0 6px;
		font-size: 16px;
	}
	.day::first-letter {
		text-transform: uppercase;
	}
	.when {
		display: flex;
		flex-wrap: wrap;
		gap: 10px;
		align-items: center;
		margin: 0 0 6px;
	}
	.figs {
		display: flex;
		flex-wrap: wrap;
		gap: 4px 16px;
		margin: 0 0 6px;
	}
	.score {
		display: inline-flex;
		align-items: center;
		gap: 6px;
	}
	.meter {
		display: inline-block;
		width: 56px;
		height: 8px;
		border-radius: 4px;
		background: var(--line);
		overflow: hidden;
	}
	.meter span {
		display: block;
		height: 100%;
		background: var(--figure);
	}
	.criteria {
		list-style: none;
		padding: 0;
		margin: 0 0 6px;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.criteria li {
		display: grid;
		grid-template-columns: minmax(0, 1fr) auto auto;
		gap: 2px 12px;
		align-items: baseline;
	}
	.criteria .rule {
		grid-column: 1 / -1;
	}
	.pts {
		min-width: 3.5em;
		text-align: right;
	}
	.hours {
		display: flex;
		flex-direction: column;
		border-top: 1px solid var(--line);
	}
	.hour {
		border-bottom: 1px solid var(--line);
	}
	.hour.top {
		box-shadow: inset 3px 0 0 var(--accent);
	}
	.hour.night summary {
		opacity: 0.7;
	}
	.hour summary {
		display: grid;
		grid-template-columns: 3.2em minmax(0, 1.2fr) minmax(0, 1.2fr) auto;
		gap: 8px;
		align-items: center;
		padding: 6px 4px;
		cursor: pointer;
		list-style: none;
	}
	.hour summary::-webkit-details-marker {
		display: none;
	}
	.hour .more {
		padding: 4px 4px 10px 3.6em;
	}
	@media (max-width: 560px) {
		.hour summary {
			grid-template-columns: 3em minmax(0, 1fr) auto;
		}
		.hour summary .wd {
			grid-column: 2 / 3;
			grid-row: 2;
		}
		.hour summary .rt {
			grid-column: 3;
			grid-row: 1 / 3;
		}
		.hour .more {
			padding-left: 4px;
		}
	}
	.limits summary {
		cursor: pointer;
		color: var(--muted);
	}
</style>
