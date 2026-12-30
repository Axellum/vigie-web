<script lang="ts">
	// One card of a place (official warnings, hazards around, weather, sea, tide, surf spots, sky, air): the same cards "near
	// me" shows, and "my page" lays out in the order the person chose. It reads everything from the place's state
	// (`placeState.svelte.ts`) and holds nothing of its own.
	import { sourceName } from '#lib/sourceNames.js';
	import type { Snippet } from 'svelte';
	import AlertRow from '#lib/components/AlertRow.svelte';
	import AvalanchePanel from '#lib/components/AvalanchePanel.svelte';
	import CatNatPanel from '#lib/components/CatNatPanel.svelte';
	import AnalysisPanel from '#lib/components/AnalysisPanel.svelte';
	import ClimatePanel from '#lib/components/ClimatePanel.svelte';
	import DroughtPanel from '#lib/components/DroughtPanel.svelte';
	import PollenPanel from '#lib/components/PollenPanel.svelte';
	import SargassumPanel from '#lib/components/SargassumPanel.svelte';
	import LevelPill from '#lib/components/LevelPill.svelte';
	import NearCard from '#lib/components/NearCard.svelte';
	import NearSky from '#lib/components/NearSky.svelte';
	import StaleCopy from '#lib/components/StaleCopy.svelte';
	import StaleWarnings from '#lib/components/StaleWarnings.svelte';
	import Time from '#lib/components/Time.svelte';
	import FogLine from '#lib/components/FogLine.svelte';
	import PlaceWeather from '#lib/components/PlaceWeather.svelte';
	import PointWeather from '#lib/components/PointWeather.svelte';
	import SurfSpotRow from '#lib/components/SurfSpotRow.svelte';
	import TideCurve from '#lib/components/TideCurve.svelte';
	import { number } from '#lib/format.js';
	import { colon, countryName, tOr, translator, type Key } from '#lib/i18n.js';
	import { CARDINALS } from '#lib/langRules.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import { warningsVerdict } from '#lib/placeStatus.js';
	import { rainHalfHour, rainOfHour, todayAt, todayOf } from '#lib/widget/board.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { rainTone } from '#lib/widget/stripTones.js';
	import type { PlaceState } from '#lib/placeState.svelte.js';
	import type { BlockSize } from '#lib/pageConfig.js';
	import type { Topic } from '#lib/placeRows.js';
	import type { Card } from '#lib/profiles.js';
	import { hazardRow, warningRow } from '#lib/rows.js';
	import { nearSurfSpots, surfText } from '#lib/surf.js';
	import { highOf, lowOf } from '#lib/timeLoupe.js';
	import { tideSourceText } from '#lib/tideSource.js';
	import { tideReading } from '#lib/tides.js';
	import { droughtAvailabilityOf, droughtSummary, droughtText } from '#lib/drought.js';
	import { avalancheLevelLabel, avalancheText } from '#lib/avalanches.js';
	import { catnatSummary } from '#lib/catnat.js';
	import { pollenText, speciesLabel } from '#lib/pollens.js';
	import { placeLine, sargassumColour } from '#lib/sargassum.js';
	import { compass, skyLabel } from '#lib/weather.js';

	// `placeName` says which place the card is of when a page shows several; `size` is the block's size on "my page":
	// small is the summary alone, medium has its detail folded, large has it open. `flat` is the card inside a row of "near me", which
	// has its title and opens it; `topic` keeps one part of the card, the page showing the others in rows of their own.
	let {
		state: s,
		name,
		placeName,
		size = 'm',
		topic,
		flat = false
	}: {
		state: PlaceState;
		name: Card;
		placeName?: string;
		size?: BlockSize;
		topic?: Topic;
		flat?: boolean;
	} = $props();
	const has = (part: Topic) => !topic || topic === part;
	const lang = $derived(s.lang);
	const tr = $derived(translator(lang));
	const fmt = $derived(placeFormat(lang, s.units));
	const { coord, km, unit, signed, hour, day, temp, deg, wind, length } = $derived(fmt);
	const units = $derived(s.units);
	const today = $derived(todayOf(s.w, s.now));
	// The distance to the centre of a commune of the sargassum bulletin: approximate, so in whole kilometres.
	const communeKm = (v: number) => `${number(lang, Math.round(v), 0)} km`;

	/** The title of a part of a card; the other parts keep the card's. */
	const TOPIC_TITLE: Partial<Record<Topic, Key>> = {
		drought: 'row.droughtTitle',
		avalanche: 'row.avalancheTitle',
		sargassum: 'row.sargassumTitle',
		catnat: 'row.catnatTitle',
		river: 'row.riverTitle',
		analysis: 'an.title'
	};
	const CARD_TITLE: Record<Card, Key> = {
		official: 'card.official',
		hazards: 'card.hazards',
		weather: 'card.weather',
		climate: 'card.climate',
		sea: 'card.sea',
		tide: 'card.tide',
		surf: 'card.surf',
		sky: 'card.sky',
		air: 'card.air'
	};
</script>

{#snippet weatherState()}
	{#if s.weather?.status === 'budget'}
		<p class="note">{tr('near.weatherBudget')}</p>
	{:else if s.weather?.status === 'error'}
		<p class="note">{tr('near.weatherFailed')}</p>
	{:else}
		<p class="muted">{tr('detail.loading')}</p>
	{/if}
{/snippet}

<!-- Official warnings ------------------------------------------------------------------------------------ -->
{#snippet officialBadge()}
	{#if s.official === 'nosource'}
		<span class="pill nosource">{tr('card.noSource')}</span>
	{:else if s.official === 'none'}
		<span class="pill calm">{tr('card.nothing')}</span>
	{:else if s.here.length}
		<LevelPill {lang} level={s.here[0].warning.level} />
	{/if}
{/snippet}
{#snippet sargassumLine()}
	{#if s.sargassum && has('sargassum')}
		<!-- The gases of the stranded sargassum (Martinique): the communes within the radius from "medium", else a quiet line. -->
		{@const line = placeLine(lang, s.sargassumNear, s.radiusKm, communeKm)}
		<p class="small" class:muted={!line.strong} data-testid="sargassum-line">
			{line.parts[0]}{#if line.parts[1]}<strong style:color={sargassumColour(line.level)}
					>{line.parts[1]}</strong
				>{/if}{line.parts[2]}
		</p>
	{/if}
{/snippet}
{#snippet officialVerdict()}
	<p class="verdict">
		{warningsVerdict(lang, s)}
	</p>
	{#if s.loading.length && !s.here.length}
		<p class="muted small">
			{tr('list.loadingWarnings', { countries: s.loading.map((cc) => countryName(lang, cc)).join(', ') })}
		</p>
	{/if}
	{#if s.failed.length}
		<p class="note">
			{tr('list.failedWarnings', { countries: s.failed.map((cc) => countryName(lang, cc)).join(', ') })}
		</p>
	{/if}
	<StaleWarnings {lang} countries={s.staleCountries} />
	{#each s.unplaced as u (u.cc)}
		<p class="muted small">
			{tr('near.unplaced', { n: u.n, country: countryName(lang, u.cc) })}
			<a href="/country/{u.cc.toLowerCase()}">{countryName(lang, u.cc)}</a>
		</p>
	{/each}
{/snippet}
{#snippet officialSummary()}
	{#if s.official === 'nosource' && has('warnings')}
		<p class="verdict">{tr('card.noSourceHere')}</p>
		<p class="small">
			{s.country ? tr('near.noSourceIn', { country: countryName(lang, s.country) }) : tr('near.noSource')}
			<a href="/countries">{tr('nav.countries')}</a>
		</p>
		{#if s.why}
			<p class="muted small">
				{tr('near.why', { reason: tOr(lang, `uncovered.${s.why.reasonCode}`, s.why.reasonCode ?? '') })}
				<!-- The API's own sentence is in English: an English page only. -->
				{#if s.why.reason && lang !== 'fr'}<span lang="en">{s.why.reason}</span>{/if}
			</p>
		{/if}
		{@render sargassumLine()}
	{:else}
		{#if has('warnings')}{@render officialVerdict()}{/if}
		{#if s.hasDrought && has('drought')}
			{@const dSummary = droughtSummary(
				lang,
				s.drought?.status ?? s.pointDrought?.status,
				s.drought?.maxLevel ?? s.pointDrought?.maxLevel,
				droughtAvailabilityOf(s.drought, s.pointDrought),
				{ cellPart: s.droughtCellPart != null, atSea: s.droughtAtSea }
			)}
			{#if dSummary}
				<p class="small" data-testid="drought-summary">
					{#if dSummary.muted}
						<span class="muted">{dSummary.text}</span>
					{:else}
						{dSummary.text}
					{/if}
				</p>
			{/if}
		{/if}
		{@render sargassumLine()}
		{#if s.avalancheSummary && has('avalanche')}
			{@const av = s.avalancheSummary}
			<p class="small">
				{#if av.status === 'active' && av.maxLevel}
					{avalancheText(lang, 'summary', { level: avalancheLevelLabel(lang, av.maxLevel) })}
				{:else}
					<span class="muted">{avalancheText(lang, 'summaryNone')}</span>
				{/if}
			</p>
		{/if}
		{#if s.catnat && has('catnat')}
			<p class="small muted">{catnatSummary(lang, s.catnat)}</p>
		{/if}
	{/if}
{/snippet}
{#snippet officialDetails()}
	{#if s.here.length && has('warnings')}
		<div class="list">
			{#each s.here as h (h.warning.cc + h.warning.id)}
				<div class="item">
					<AlertRow {lang} row={warningRow(h.warning)} now={s.now} />
					{#if h.distanceKm != null}
						<p class="muted small distance">
							{tr(h.river ? 'near.riverDistance' : 'near.areaMargin', { km: km(h.distanceKm) })}
						</p>
					{/if}
				</div>
			{/each}
		</div>
	{/if}
	{#if s.hasDrought && has('drought')}
		{#if s.droughtCellPart}
			<p class="muted small" data-testid="drought-cell-part">
				{droughtText(lang, s.droughtAtSea ? 'cellLandNote' : 'cellPartNote')}
			</p>
		{/if}
		<DroughtPanel {lang} status={s.pointDrought} detail={s.drought} />
	{/if}
	{#if s.sargassum && has('sargassum')}
		<SargassumPanel
			{lang}
			value={s.sargassum}
			communes={s.sargassumNear}
			radiusKm={s.radiusKm}
			km={communeKm}
		/>
	{/if}
	{#if s.avalanches && has('avalanche')}
		<AvalanchePanel {lang} value={s.avalanches} />
	{/if}
	{#if s.catnat && has('catnat')}
		<CatNatPanel {lang} value={s.catnat} />
	{/if}
{/snippet}

<!-- Hazards around ---------------------------------------------------------------------------------------- -->
{#snippet hazardsSummary()}
	{#if s.hazardsFailed}
		<!-- Not read: never "nothing within this radius". -->
		<p class="note">{tr('near.hazardsFailed')}</p>
	{:else}
		<p class="verdict">
			{s.near.length ? tr('card.hazardsSome', { n: s.near.length }) : tr('card.hazardsNone')}
		</p>
		<StaleCopy {lang} stale={s.hazardsOldSince != null} at={s.hazardsOldSince} />
	{/if}
	<!-- A count of fires is said with its radius only: without it, it says nothing. -->
	{#if s.w?.fires && s.w.fires.count != null && s.w.fires.radiusKm != null}
		{@const fkm = number(lang, s.w.fires.radiusKm, 0)}
		<p class="small muted">
			{s.w.fires.count === 0
				? tr('w.firesNone', { km: fkm })
				: `${tr('w.firesCount', { km: fkm })}${colon(lang)} ${s.w.fires.count}`}
		</p>
	{/if}
{/snippet}
{#snippet hazardsDetails()}
	{#if s.near.length}
		<div class="list">
			{#each s.near as h (h.hazard.id)}
				<div class="item">
					<AlertRow {lang} row={hazardRow(h.hazard)} now={s.now} />
					<p class="muted small distance">{tr('near.distance', { km: km(h.distanceKm) })}</p>
				</div>
			{/each}
		</div>
	{/if}
	{#if s.w}<PointWeather {lang} {units} weather={s.w} parts={['fires']} />{/if}
{/snippet}

<!-- Weather ----------------------------------------------------------------------------------------------- -->
{#snippet weatherSummary()}
	{#if s.w}
		{#if s.w.stale}<p class="note">{tr('near.weatherStale')}</p>{/if}
		{#if s.w.provider || s.w.generated != null}
			<div class="weather-origin">
				{#if s.w.provider}<span>{sourceName(lang, s.w.provider)}</span>{/if}
				{#if s.w.generated != null}<span>{tr('home.asOf')} <Time {lang} unix={s.w.generated} /></span>{/if}
			</div>
		{/if}
	{/if}
	{#if s.w?.current}
		{@const w = s.w}
		{@const c = s.w.current}
		<!-- A figure unknown is left out with its label, never written as a dash (the rule of the weather of a place,
		     PointWeather.svelte). -->
		{@const half = w.rain != null && rainHalfHour(w.rain)}
		<!-- The rain of the half hour (Antilles) or of the hour; unknown (its steps all past) or without its rate, it is left out. -->
		{@const { wet, peak } = rainOfHour(w, s.now)}
		{@const rainFig = !w.rain
			? null
			: wet
				? peak != null
					? unit(peak, 'mm/h')
					: null
				: wet === false
					? tr(half ? 'w.rainNone30' : 'w.rainNone')
					: null}
		<div class="figs">
			{#if c.tempC != null || c.code != null}
				<div>
					{#if c.tempC != null}<p class="fig">{temp(c.tempC)}</p>{/if}
					{#if c.code != null}<span>{skyLabel(lang, c.code)}</span>{/if}
				</div>
			{/if}
			{#if c.feelsLikeC != null}
				<div>
					<p class="fig">{temp(c.feelsLikeC)}</p>
					<span>{tr('fig.feels')}</span>
				</div>
			{/if}
			{#if c.windKmh != null}
				<div>
					<p class="fig">
						{wind(c.windKmh)}{#if c.windDeg != null}{' '}{compass(lang, c.windDeg)}{/if}
					</p>
					<span>{tr('fig.wind')}</span>
				</div>
			{/if}
			{#if w.rain && rainFig != null}
				<div>
					<!-- The rate in the colour of its class, as the card's; the words of « no rain » in the ink of the page. -->
					<p class="fig" style:color={wet ? rainTone(siteTheme.tone, peak) : null}>
						{rainFig}
					</p>
					<span>{tr(half ? 'fig.rainHalfHour' : 'fig.rainHour')}</span>
				</div>
			{/if}
		</div>
		<!-- In a row of « Le Lieu », the page says it already, under its sentence. -->
		{#if !flat}<FogLine {lang} weather={w} place={s.place} />{/if}
		{#if w.daily.some((d) => d.date > todayAt(w, s.now))}
			<ul class="days">
				{#each w.daily.filter((d) => d.date > todayAt(w, s.now)).slice(0, 3) as d (d.date)}
					{@const temps = [lowOf(d), highOf(d)].filter((t) => t != null).map((t) => `${deg(t)}°`)}
					{#if temps.length}
						<li>
							<span class="muted">{day(d.date)}</span>
							<span class="data">{temps.join(' / ')}</span>
						</li>
					{/if}
				{/each}
			</ul>
		{/if}
	{:else if !s.w}
		{@render weatherState()}
	{/if}
{/snippet}
{#snippet weatherDetails()}
	{#if flat && s.w}
		<!-- In a row of « Le Lieu »: a page that says each thing once, the rest in folded rows. -->
		<PlaceWeather
			{lang}
			{units}
			weather={s.w}
			measured={s.nearestMeasured}
			now={s.now}
			fine={s.shownFine}
			node={weatherNode}
		/>
	{:else}
		{@render weatherNode()}
		{@render weatherWhole()}
	{/if}
{/snippet}
{#snippet weatherNode()}
	{#if s.shownFine && s.weatherNode && s.readAt}
		<!-- A kept place: the node of about 1 km that was sent, when it was read, and what is still the 5 km cell's. The rain is
		     said to be the point's only where PIAF gives its 5-minute steps there. -->
		<p class="muted small">
			{tr(
				s.shownFineForecast
					? s.w?.rain?.rate5mMmH?.length
						? 'near.weatherFineAll'
						: 'near.weatherFineAllQuarter'
					: s.w?.rain?.rate5mMmH?.length
						? 'near.weatherFine'
						: 'near.weatherFineQuarter',
				{
					lat: coord(s.weatherNode.lat, CARDINALS[lang][0], CARDINALS[lang][2]),
					lon: coord(s.weatherNode.lon, CARDINALS[lang][1], CARDINALS[lang][3]),
					time: fmt.hour(s.readAt, s.w?.utcOffsetS)
				}
			)}
		</p>
	{:else if s.cell}
		<!-- The position that was sent for the weather: the grid point, not the place. -->
		<p class="muted small">
			{tr('near.weatherCell', {
				lat: coord(s.cell.lat, CARDINALS[lang][0], CARDINALS[lang][2]),
				lon: coord(s.cell.lon, CARDINALS[lang][1], CARDINALS[lang][3])
			})}
		</p>
	{/if}
{/snippet}
{#snippet weatherWhole()}
	{#if s.w}<PointWeather
			{lang}
			{units}
			weather={s.w}
			measured={s.nearestMeasured}
			now={s.now}
			fine={s.shownFine}
			parts={topic
				? ['now', 'rain', 'ensemble', 'charts', 'days']
				: ['now', 'rain', 'ensemble', 'charts', 'days', 'river']}
		/>{/if}
{/snippet}

{#snippet riverDetails()}
	{#if s.w}<PointWeather {lang} {units} weather={s.w} parts={['river']} />{/if}
{/snippet}
{#snippet nothing()}{/snippet}

<!-- Is it normal? (the normals of the month at the nearest Météo-France station) ----------------------- -->
{#snippet climateSummary()}
	{#if s.climate}
		<ClimatePanel
			{lang}
			{units}
			value={s.climate}
			tmax={today?.tmaxC ?? null}
			tmin={today?.tminC ?? null}
			part="summary"
		/>
	{/if}
{/snippet}
{#snippet climateTable()}
	{#if s.climate}
		<ClimatePanel
			{lang}
			{units}
			value={s.climate}
			tmax={today?.tmaxC ?? null}
			tmin={today?.tminC ?? null}
			part={topic === 'analysis' ? 'all' : 'details'}
		/>
	{/if}
{/snippet}
{#snippet climateDetails()}
	{#if topic === 'analysis'}
		<!-- The figures of the station, folded: the page says its answers with drawings. -->
		<details class="figures">
			<summary>{tr('an.figures')}</summary>
			{@render climateTable()}
		</details>
	{:else}
		{@render climateTable()}
	{/if}
{/snippet}

{#snippet analysisSummary()}<AnalysisPanel state={s} />{/snippet}

<!-- Sea --------------------------------------------------------------------------------------------------- -->
{#snippet seaSummary()}
	{#if s.shore === 'calm'}
		<p class="muted">{tr(s.tideHolds ? 'card.wavesUnknown' : 'card.seaCalm')}</p>
	{:else if s.shore === 'failed'}
		<p class="note">{tr('card.shoreFailed')}</p>
		<button type="button" class="btn quiet" onclick={() => void s.askShores()}>{tr('near.seaRetry')}</button>
	{:else if !s.withSea}
		<button type="button" class="btn quiet" onclick={() => (s.marine = true)}>{tr('near.marine')}</button>
	{:else if s.w?.marine}
		{@const m = s.w.marine}
		<!-- Each figure with its value only: an unknown one is left out with its label, never a dash. -->
		<div class="figs">
			{#if m.waveM != null}
				<div>
					<p class="fig">{length(m.waveM)}</p>
					<span>{tr('fig.waves')}</span>
				</div>
			{/if}
			{#if m.wavePeriodS != null}
				<div>
					<p class="fig">{unit(m.wavePeriodS, 's', 0)}</p>
					<span>{tr('fig.period')}</span>
				</div>
			{/if}
			{#if m.waveDeg != null}
				<div>
					<p class="fig">{compass(lang, m.waveDeg)}</p>
					<span>{tr('fig.from')} ({number(lang, m.waveDeg, 0)}°)</span>
				</div>
			{/if}
		</div>
	{:else if s.seaFailed}
		<p class="note">{tr(s.seaFailed === 'budget' ? 'near.weatherBudget' : 'near.seaFailed')}</p>
		<button type="button" class="btn quiet" onclick={() => void s.askSea()}>{tr('near.seaRetry')}</button>
	{:else if s.w && !s.seaPending && s.shore === 'open'}
		<p class="muted small">{tr('card.seaNone')}</p>
	{:else}
		{@render weatherState()}
	{/if}
{/snippet}
{#snippet seaDetails()}
	{#if s.w}<PointWeather {lang} {units} weather={s.w} parts={['marine']} />{/if}
{/snippet}

<!-- Tide -------------------------------------------------------------------------------------------------- -->
{#snippet tideSummary()}
	{#if s.tideShown && tideReading(s.tideShown, s.tide.now)}
		{@const n = tideReading(s.tideShown, s.tide.now)!}
		<div class="figs">
			<div>
				<p class="fig">{signed(n.h)}</p>
				<span>{tr(n.trend === 'rising' ? 'fig.tideRising' : 'fig.tideFalling')}</span>
			</div>
			<!-- The next high and low waters, the nearer first. -->
			{#each [n.nextHigh, n.nextLow].filter((e) => e != null).sort((a, b) => a.t - b.t) as e (e.t)}
				<div>
					<p class="fig">{hour(e.t)}</p>
					<span>{tr(e.kind === 'high' ? 'fig.nextHigh' : 'fig.nextLow')}</span>
				</div>
			{/each}
		</div>
		<!-- Who computed or predicted it: the model's tide or a national service's prediction ($lib/tideSource). -->
		<p class="muted small">{tideSourceText(lang, s.tideShown).note}</p>
	{:else if s.tideShown}
		<p class="muted">{tr('tide.noNow')}</p>
	{:else if s.shore === 'failed'}
		<p class="note">{tr('card.shoreFailed')}</p>
	{:else if s.tide.state?.status === 'error'}
		<p class="note">{tr('tide.failed')}</p>
	{:else}
		<p class="muted">{tr('tide.loading')}</p>
	{/if}
{/snippet}
{#snippet tideDetails()}
	{#if s.tideShown}<TideCurve {lang} {units} curve={s.tideShown} now={s.tide.now} />{/if}
	{#if nearSurfSpots(s.cell)}<p class="small"><a href="/surf">{surfText(lang, 'tideLink')}</a></p>{/if}
{/snippet}

<!-- Surf -------------------------------------------------------------------------------------------------- -->
{#snippet surfSummary()}
	{#if s.surfAll?.status === 'ok' && s.surfAll.value}
		{#if s.surfNear.length}
			<ul class="surf-near">
				{#each s.surfNear as spot (spot.id)}<li><SurfSpotRow {lang} {spot} km={spot.km} /></li>{/each}
			</ul>
			{#if s.surfAll.value.stale}<p class="muted small">{surfText(lang, 'staleNote')}</p>{/if}
			<p class="small"><a href="/surf">{surfText(lang, 'allSpots')}</a></p>
		{:else}
			<p class="muted small">
				{surfText(lang, 'nearNone', { km: s.radiusKm })}
				<a href="/surf">{surfText(lang, 'nearNoneLink')}</a>
			</p>
		{/if}
	{:else if s.surfAll?.status === 'error'}
		<p class="note">{surfText(lang, 'failed')}</p>
	{:else}
		<p class="muted">{surfText(lang, 'loading')}</p>
	{/if}
{/snippet}

<!-- Sky --------------------------------------------------------------------------------------------------- -->
{#snippet skySummary()}
	<!-- The aurora of the coming night in one sentence (the API's estimate, said to be one), not NOAA's raw index. -->
	<NearSky {lang} cell={s.cell} bare link onattribution={(a) => (s.skyCredit = a)} />
{/snippet}

<!-- Air --------------------------------------------------------------------------------------------------- -->
{#snippet airSummary()}
	{@const uv = s.w?.current?.uv ?? null}
	<!-- Each figure with its value only, an unknown one left out with its label; none known, a sentence, never a dash. -->
	{#if s.w?.air && (s.w.air.eaqi != null || s.w.air.pm25 != null || uv != null)}
		<div class="figs">
			{#if s.w.air.eaqi != null}
				<div>
					<p class="fig">{number(lang, s.w.air.eaqi, 0)}</p>
					<span>{tr('fig.eaqi')}</span>
				</div>
			{/if}
			{#if s.w.air.pm25 != null}
				<div>
					<p class="fig">{number(lang, s.w.air.pm25)}</p>
					<span>{tr('fig.pm25')}</span>
				</div>
			{/if}
			{#if uv != null}
				<div>
					<p class="fig">{number(lang, uv)}</p>
					<span>{tr('fig.uv')}</span>
				</div>
			{/if}
		</div>
	{:else if s.w}
		<p class="muted small">{tr('card.airNone')}</p>
	{:else}
		{@render weatherState()}
	{/if}
	{#if s.pollens}
		{@const top = s.pollenPeaks[0]}
		<p class="small">
			{#if top}
				{pollenText(lang, 'summary', {
					species: speciesLabel(lang, top.species),
					peak: number(lang, top.peak, 0)
				})}
			{:else}
				<span class="muted">{pollenText(lang, 'summaryNone')}</span>
			{/if}
		</p>
	{/if}
{/snippet}
{#snippet airDetails()}
	{#if s.w?.air}<PointWeather {lang} {units} weather={s.w} parts={['air']} />{/if}
	{#if s.pollens}<PollenPanel {lang} value={s.pollens} />{/if}
{/snippet}

{#snippet card()}
	{@const details: Record<Card, Snippet | undefined> = {
		official:
				s.here.length || s.hasDrought || s.avalanches || s.catnat || s.sargassum ? officialDetails : undefined,
		hazards: s.near.length || s.w?.fires ? hazardsDetails : undefined,
		weather: topic === 'river' ? riverDetails : s.w ? weatherDetails : undefined,
		climate: s.climate ? climateDetails : undefined,
		sea: s.w?.marine ? seaDetails : undefined,
		tide: s.tideShown ? tideDetails : undefined,
		surf: undefined,
		sky: undefined,
		air: s.w?.air || s.pollens ? airDetails : undefined
	}}
	{@const summaries: Record<Card, Snippet> = {
		official: officialSummary,
		hazards: hazardsSummary,
		weather: topic === 'river' || (flat && s.w) ? nothing : weatherSummary,
		climate: topic === 'analysis' ? analysisSummary : climateSummary,
		sea: seaSummary,
		tide: tideSummary,
		surf: surfSummary,
		sky: skySummary,
		air: airSummary
	}}
	<NearCard
		title={tr((topic && TOPIC_TITLE[topic]) ?? CARD_TITLE[name], { km: s.radiusKm })}
		{flat}
		context={placeName}
		badge={name === 'official' ? officialBadge : undefined}
		summary={summaries[name]}
		details={size === 's' ? undefined : details[name]}
		detailsLabel={tr('card.details')}
		open={size === 'l' ||
			(name === 'official' && s.here.length > 0) ||
			(name === 'hazards' && s.near.length > 0)}
		onopen={name === 'weather' && topic !== 'river' ? () => (s.measuredWanted = true) : undefined}
	/>
{/snippet}
{@render card()}

<style>
	.figures {
		display: flow-root;
	}
	.figures > summary {
		padding: 6px 0;
		font-size: 14px;
		color: var(--accent);
		cursor: pointer;
	}
	.figures > :global(* + *) {
		margin-top: 8px;
	}
	.weather-origin {
		display: flex;
		align-items: baseline;
		flex-wrap: wrap;
		gap: 0.25rem 1rem;
		color: var(--muted);
		font-size: 0.875rem;
	}
	.weather-origin span:first-child {
		font-weight: 600;
	}

	.surf-near {
		list-style: none;
		padding: 0;
		margin: 0;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.days {
		display: flex;
		flex-wrap: wrap;
		gap: 6px 18px;
		margin: 0;
		padding: 0;
		list-style: none;
		font-size: 13px;
	}
	.days li {
		display: flex;
		flex-direction: column;
	}
	.list {
		display: flex;
		flex-direction: column;
		border-top: 1px solid var(--line);
	}
	.item {
		display: flex;
		flex-direction: column;
	}
	.distance {
		margin: -6px 0 6px 14px;
	}
	/* Inside every card, whichever page lays it out. */
	:global(.near-card .verdict) {
		font-family: var(--font-display);
		font-weight: 600;
		font-size: 20px;
		line-height: 1.2;
	}
	:global(.near-card .figs) {
		display: flex;
		flex-wrap: wrap;
		gap: 10px 22px;
	}
	:global(.near-card .figs > div) {
		display: flex;
		flex-direction: column;
	}
	:global(.near-card .fig) {
		font-family: var(--font-display);
		font-variant-numeric: tabular-nums;
		font-size: 24px;
		font-weight: 600;
		line-height: 1.15;
	}
	:global(.near-card .figs span) {
		font-size: 12.5px;
		color: var(--muted);
	}
</style>
