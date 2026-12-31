<script lang="ts">
	// The page of a day, opened from the home page: the same page as the Android app's. The way back and the place; the date between
	// two arrows; the band of the days, the one shown ringed in green; one sentence worked out on the hours drawn; the hour picked;
	// the strip of the 24 hours; the sun, the UV and the rain of the day. The day and the hour are in the address (`?d=&h=`), the
	// place in its fragment, which never leaves the browser.
	import { onMount, tick } from 'svelte';
	import { afterNavigate, beforeNavigate, goto } from '$app/navigation';
	import Credits from '#lib/components/Credits.svelte';
	import HourStrip from '#lib/components/HourStrip.svelte';
	import PlaceSearch from '#lib/components/PlaceSearch.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import StaleWarnings from '#lib/components/StaleWarnings.svelte';
	import {
		addDays,
		bandFigures,
		columnOf,
		dateAt,
		dayExtremes,
		dayHref,
		dayOfSun,
		dayWind,
		HOURS,
		hourAt,
		hourFrom,
		hourSky,
		mmWords,
		openDays,
		rainAgrees,
		readChoice,
		sentenceOf,
		servedHours,
		stripHours,
		stripStart,
		withCurrent
	} from '#lib/dayPage.js';
	import { number, percent } from '#lib/format.js';
	import { HomePlace } from '#lib/homePlace.svelte.js';
	import { translator, inLang } from '#lib/i18n.js';
	import { LOCALE } from '#lib/langRules.js';
	import { placeFormat } from '#lib/placeFormat.js';
	import { PlaceNamer } from '#lib/placeNamer.svelte.js';
	import { PlaceState } from '#lib/placeState.svelte.js';
	import { SNOW, WET } from '#lib/rainAhead.js';
	import { hourRain } from '#lib/rainWord.js';
	import { warningHref, warningTitle } from '#lib/rows.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { compass, skyLabel } from '#lib/weather.js';
	import { uvBand } from '#lib/weatherCharts.js';
	import { atNight, boardPalette, gustWritten, measuredNow, wmoKind } from '#lib/widget/board.js';
	import { iconSvg } from '#lib/widget/boardArt.js';
	import { rainTone, stripTone, tempTone } from '#lib/widget/stripTones.js';

	let { data } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));

	const at = new HomePlace();
	let now = $state(Math.floor(Date.now() / 1000));
	let choice = $state<{ date: string | null; hour: number | null }>({ date: null, hour: null });
	const readDay = () => (choice = readChoice(new URLSearchParams(location.search)));

	onMount(() => {
		readDay();
		const stop = at.listen(data.accounts);
		const clock = setInterval(() => (now = Math.floor(Date.now() / 1000)), 60_000);
		return () => {
			stop();
			clearInterval(clock);
			clearTimeout(writing);
		};
	});
	// A link of the site to this page (the ribbon) and the way back change the address without a `hashchange`: read it again.
	afterNavigate(({ to, type }) => {
		if (!at.ready || type === 'enter' || to?.url.pathname !== '/home/day') return;
		readDay();
		at.read();
	});

	const dark = $derived(siteTheme.dark ?? false);
	const P = $derived(boardPalette(dark ? 'dark' : 'light'));
	const tone = $derived(dark ? 'dark' : 'light');

	const s = new PlaceState(() => ({
		place: at.place,
		radiusKm: at.radiusKm,
		profile: null,
		lang,
		now,
		hazards: data.hazards,
		hazardsAttribution: data.hazardsAttribution,
		hazardsDisclaimer: data.hazardsDisclaimer,
		served: data.served,
		uncovered: data.uncovered,
		compact: true,
		fine: at.kept
	}));
	const f = $derived(placeFormat(lang, s.units));
	const w = $derived(s.w);
	const namer = new PlaceNamer(
		() => (at.name ? null : at.place),
		() => lang
	);
	const name = $derived(at.name ?? namer.name ?? (at.place ? f.where(at.place) : ''));

	const offsetS = $derived(w?.utcOffsetS ?? 0);
	const today = $derived(dateAt(now, offsetS));
	const dates = $derived(w ? openDays(w, now) : []);
	/** The day shown: one gone by, or further than what is served, is the nearest there is. */
	const date = $derived.by(() => {
		const last = dates[dates.length - 1] ?? today;
		const asked = choice.date ?? today;
		return asked < today ? today : asked > last ? last : asked;
	});
	const served = $derived(w ? withCurrent(servedHours(w), w, now) : null);
	const start = $derived(stripStart(date, now, offsetS));
	const hours = $derived(served ? stripHours(served, start) : []);
	const cursor = $derived(columnOf(date, hourFrom(choice.hour, choice.date, date), now, offsetS));
	const hour = $derived(hours[cursor] ?? null);
	/** The rain the radar sees goes before the forecast of the hour in progress. */
	const raining = $derived(
		hour != null && hour.t <= now && now < hour.t + 3600 && measuredNow(w?.rain, now) === true
	);
	const rainWord = $derived(hour ? hourRain(hour.mm, hour.chance, raining) : null);
	const day = $derived(w?.daily.find((d) => d.date === date));
	const drawn = $derived(hours.some((h) => h != null));

	const band = $derived(
		dates.map((d) => {
			const given = w?.daily.find((x) => x.date === d);
			const own = served && dayExtremes(served, d, now, offsetS);
			return {
				date: d,
				kind: wmoKind(given?.code),
				sky: given?.code ?? null,
				...bandFigures(given, own)
			};
		})
	);
	/** « mercredi 23 décembre », « mardi 1er décembre ». */
	const longDate = (d: string) => {
		const words = new Intl.DateTimeFormat(LOCALE[lang], {
			weekday: 'long',
			day: 'numeric',
			month: 'long',
			timeZone: 'UTC'
		}).format(new Date(`${d}T12:00:00Z`));
		return lang === 'fr' ? words.replace(/ 1 /, ' 1er ') : words;
	};
	const cap = (t: string) => t.charAt(0).toUpperCase() + t.slice(1);
	const weekday = (d: string) =>
		cap(
			new Intl.DateTimeFormat(LOCALE[lang], { weekday: 'long', timeZone: 'UTC' }).format(
				new Date(`${d}T12:00:00Z`)
			)
		);
	const shortDay = (d: string) => (d === today ? inLang(lang, { fr: 'Auj.', en: 'Today' }) : f.day(d));
	const bandWords = (b: (typeof band)[number]) =>
		[
			cap(longDate(b.date)),
			b.sky != null ? skyLabel(lang, b.sky) : null,
			b.lo != null && b.hi != null ? tr('day.range', { lo: f.deg(b.lo), hi: f.deg(b.hi) }) : null
		]
			.filter((x) => x != null)
			.join(', ');

	const sentence = $derived(
		w &&
			sentenceOf(w, date, hours, now, {
				lang,
				tr,
				offsetS,
				hour: (t) => f.hour(t, offsetS),
				deg: (v) => f.deg(v),
				wind: (v) => f.wind(v),
				mm: (v) => mmWords(lang, v),
				sky: (code) => skyLabel(lang, code)
			})
	);
	const windOfDay = $derived(date === today ? null : dayWind(day, hours, (v) => f.wind(v)));
	/** The official warnings in force during the hours drawn. */
	const warnings = $derived(
		s.here
			.map((h) => h.warning)
			.filter(
				(x) =>
					x.level !== 'GREEN' &&
					(x.onset ?? x.sent ?? -Infinity) < start + HOURS * 3600 &&
					(x.ends ?? x.expires ?? Infinity) > start
			)
	);
	const sun = $derived(at.place && w ? dayOfSun(at.place.lat, at.place.lon, date, offsetS) : null);
	const hourMinutes = (seconds: number) => {
		const m = Math.round(seconds / 60);
		const mm = String(m % 60).padStart(2, '0');
		return lang === 'fr' ? `${Math.floor(m / 60)}\u00a0h\u00a0${mm}` : `${Math.floor(m / 60)} h ${mm}`;
	};
	const cells = $derived(
		[
			[tr('day.rise'), sun?.rise ? f.hour(sun.rise, offsetS) : null],
			[tr('day.set'), sun?.set ? f.hour(sun.set, offsetS) : null],
			[tr('day.length'), sun ? hourMinutes(sun.lengthS) : null],
			[tr('day.sun'), day?.sunshineH != null ? `${number(lang, day.sunshineH, 1)}\u00a0h` : null],
			[
				tr('day.uv'),
				day?.uvMax != null ? number(lang, day.uvMax, 0) : null,
				day?.uvMax != null ? tr(`wc.uv.band.${uvBand(day.uvMax)}`) : null
			],
			[tr('day.rainChance'), day?.rainProbabilityPct != null ? percent(lang, day.rainProbabilityPct) : null]
		].filter((x) => x[1] != null)
	);

	const hourWords = (i: number) => {
		const h = hours[i];
		const t = start + i * 3600;
		return [
			`${weekday(dateAt(t, offsetS))} ${f.hour(t, offsetS)}`,
			h ? hourSky(lang, h) : tr('day.noHour'),
			h?.tempC != null ? `${f.deg(h.tempC)}°` : null,
			h?.mm != null && h.mm >= WET ? mmWords(lang, h.mm) : null,
			h?.windKmh != null ? f.wind(h.windKmh) : null
		]
			.filter((x) => x != null)
			.join(', ');
	};

	let writing: ReturnType<typeof setTimeout> | undefined;
	/** Picks a day or an hour, and writes it in the address once the slide has settled (a browser limits how often it is written). */
	function pick(next: { date: string; hour: number | null }) {
		choice = next;
		clearTimeout(writing);
		writing = setTimeout(
			() => goto(dayHref(at.hash, next.date, next.hour), { shallow: true, replace: true }),
			250
		);
	}
	// A page left within this time is not brought back by the address still to write.
	beforeNavigate(() => clearTimeout(writing));
	/** Another day, at the same hour of the day. */
	const open = (d: string) => pick({ date: d, hour: choice.hour == null ? null : choice.hour % HOURS });
	const step = (n: number) => {
		const d = addDays(date, n);
		if (dates.includes(d)) open(d);
	};
	/** Where the official warnings stand when none is listed. */
	const officialWord = $derived(
		s.official === 'warnings' || s.official === 'none' ? null : (`start.alert.${s.official}` as const)
	);

	// The day shown stays in sight in the band.
	let list = $state<HTMLElement>();
	$effect(() => {
		void dates.length;
		const i = dates.indexOf(date);
		tick().then(() => {
			const cell = list?.children[i] as HTMLElement | undefined;
			if (list && cell) list.scrollLeft = cell.offsetLeft - (list.clientWidth - cell.offsetWidth) / 2;
		});
	});
</script>

<Seo title={tr('day.title')} description={tr('day.description')} noindex />

<div class="page day" data-testid="day">
	<nav class="top">
		<a href="/home{at.hash}">‹ {tr('nav.home')}</a>
		<span class="where">{name}</span>
	</nav>
	{#if at.ready && !at.place}
		<h1>{tr('start.choose')}</h1>
		<p class="muted">{tr('start.chooseHint')}</p>
		<div class="choose">
			<PlaceSearch {lang} onpick={(p, label) => at.show(p, label)} />
			<button type="button" class="btn" onclick={at.locateMe} disabled={at.locate === 'busy'}>
				{at.locate === 'busy' ? tr('near.locating') : tr('near.locate')}
			</button>
			{#if at.locate === 'denied'}<p class="note">{tr('near.denied')}</p>{/if}
			{#if at.locate === 'unsupported'}<p class="note">{tr('near.unsupported')}</p>{/if}
		</div>
	{:else if !w}
		<div class="wait">
			{#if s.weather && s.weather.status !== 'loading'}<p class="note">{tr('error.api')}</p>
			{:else}<p class="muted">{tr('start.loading')}</p>{/if}
		</div>
	{:else}
		<header>
			<button
				type="button"
				aria-label={tr('day.previous')}
				aria-disabled={date === dates[0]}
				onclick={() => step(-1)}>‹</button
			>
			<h1 aria-live="polite">{cap(longDate(date))}</h1>
			<button
				type="button"
				aria-label={tr('day.next')}
				aria-disabled={date === dates[dates.length - 1]}
				onclick={() => step(1)}>›</button
			>
		</header>
		<div class="band" role="group" aria-label={tr('day.band')} bind:this={list}>
			{#each band as b (b.date)}
				<button
					type="button"
					aria-pressed={b.date === date}
					aria-label={bandWords(b)}
					onclick={() => open(b.date)}
				>
					<b>{shortDay(b.date)}</b>
					<span class="icon">{@html iconSvg(P, b.kind, 30)}</span>
					<span class="temps"
						>{#if b.hi != null}<b style:color={tempTone(tone, b.hi)}>{f.deg(b.hi)}°</b>{/if}
						{#if b.lo != null}<span style:color={tempTone(tone, b.lo)}>{f.deg(b.lo)}°</span>{/if}</span
					>
				</button>
			{/each}
		</div>
		{#if sentence}<p class="sentence">{sentence}</p>{/if}
		{#if windOfDay}
			<p class="muted">
				{windOfDay.gust == null
					? tr('day.wind', { v: f.wind(windOfDay.wind) })
					: tr('day.windGust', {
							v: f.wind(windOfDay.wind),
							g: f.wind(windOfDay.gust).split(/\s/)[0]
						})}.{#if !hours.some((h) => h?.windKmh != null)}{' '}{tr('day.noHours')}{/if}
			</p>
		{/if}
		{#if warnings.length}
			<ul class="warnings" aria-label={tr('day.warnings')}>
				{#each warnings as x (x.id)}<li style:--tone="var(--sev-{(x.level ?? 'none').toLowerCase()})">
						<a href={warningHref(x)}><span class="dot"></span>{warningTitle(x, lang)}</a>
					</li>{/each}
			</ul>
			<StaleWarnings {lang} countries={s.staleCountries} tone="hint" />
		{:else if officialWord}<p class="muted">{tr(officialWord)}</p>
			{#if s.unplaced.length}<StaleWarnings {lang} countries={s.staleCountries} tone="hint" />{/if}{/if}

		{#if drawn}
			{@const t = start + cursor * 3600}
			{@const away = Math.round((t - stripStart(today, now, offsetS)) / 3600)}
			<section class="read" data-testid="day-hour">
				<p class="title">
					<b>{weekday(dateAt(t, offsetS))} · {f.hour(t, offsetS)}</b>
					<span>{hour ? hourSky(lang, hour) : tr('day.noHour')}</span>
					<span class="muted when"
						>{away <= 0 ? tr('day.now') : away < 48 ? tr('day.in', { n: away }) : ''}</span
					>
				</p>
				{#if hour}
					<div class="figures">
						{#if hour.tempC != null}
							<div>
								<p class="big">
									<span class="icon">{@html iconSvg(P, atNight(wmoKind(hour.code), hour.isDay), 40)}</span>
									<b style:color={tempTone(tone, hour.tempC)}>{f.deg(hour.tempC)}°</b>
								</p>
								{#if hour.feelsC != null}<p class="muted">
										{tr('board.feels', { t: f.deg(hour.feelsC) })}
									</p>{/if}
							</div>
						{/if}
						{#if rainWord === 'raining'}
							<div>
								<p class="big mid">
									<b style:color={rainTone(siteTheme.tone, 0.1)}
										>{tr(SNOW.has(hour.code ?? 0) ? 'day.snowing' : 'day.rainingNow')}</b
									>
								</p>
								<p class="muted">{tr('day.byRadar')}</p>
							</div>
						{:else if rainWord === 'chance'}
							<div>
								<p class="big mid"><b>{percent(lang, hour.chance)}</b></p>
								<p class="muted">{tr('day.rainChanceWord')}</p>
							</div>
						{:else if hour.mm != null && rainAgrees(hour)}
							<div>
								<p class="big mid">
									<b style:color={rainWord === 'dry' ? null : rainTone(siteTheme.tone, hour.mm)}
										>{rainWord === 'dry' ? tr('day.dry') : f.unit(hour.mm, 'mm')}</b
									>
								</p>
								{#if hour.chance != null}<p class="muted">
										{tr('day.chance', { v: percent(lang, hour.chance) })}
									</p>{/if}
							</div>
						{/if}
						{#if hour.windKmh != null}
							{@const from = hour.windDeg != null ? compass(lang, hour.windDeg) : null}
							{@const gust =
								hour.gustKmh != null && gustWritten(hour.windKmh, hour.gustKmh) ? hour.gustKmh : null}
							<div>
								<p class="big mid">
									{#if hour.windDeg != null}<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"
											><g transform="rotate({(hour.windDeg + 180) % 360} 12 12)"
												><path d="M12 3 17 13h-4v8h-2v-8H7Z" fill="currentColor" /></g
											></svg
										>{/if}
									<b style:color={stripTone(tone, 'wind', hour.windKmh)}>{f.wind(hour.windKmh)}</b>
								</p>
								<p class="muted">
									{#if from != null}{from}{/if}{#if from != null && gust != null}{' · '}{/if}{#if gust != null}<span
											class="gust"
											style:color={stripTone(tone, 'gust', gust)}
											>{tr('board.gustsShort', { v: f.wind(gust).split(/\s/)[0] })}</span
										>{/if}
								</p>
							</div>
						{/if}
					</div>
				{/if}
			</section>
			<section class="hours" aria-labelledby="day-hours">
				<div class="head">
					<h2 id="day-hours">{tr('start.hours')}</h2>
					<span class="muted">{tr('day.slide')}</span>
				</div>
				<HourStrip
					{hours}
					{start}
					{offsetS}
					{f}
					{P}
					{cursor}
					label={tr('day.strip')}
					words={hourWords}
					dayName={shortDay}
					onpick={(i) => pick({ date, hour: hourAt(start, offsetS) + i })}
				/>
			</section>
		{/if}
		<dl>
			{#each cells as [label, value, more] (label)}
				<div>
					<dt>{label}</dt>
					<dd>
						{value}{#if more}<span class="muted">{more}</span>{/if}
					</dd>
				</div>
			{/each}
		</dl>
		<!-- The page « Analyse » is a row of the place's page: from here, the day read is one touch away from its comparison. -->
		{#if date === today && s.climateCovered}
			<p class="analysis">
				<a href="/near?open=climate{at.hash}" data-testid="day-analysis">{tr('day.analysis')}&nbsp;›</a>
			</p>
		{/if}
		<Credits {lang} credits={s.credits} />
	{/if}
</div>

<style>
	.day {
		display: flex;
		flex-direction: column;
		gap: 12px;
		padding-top: 12px;
	}
	.top {
		display: flex;
		justify-content: space-between;
		align-items: center;
		gap: 12px;
	}
	.top a {
		display: inline-flex;
		align-items: center;
		min-height: 44px;
		color: var(--accent);
		font-weight: 700;
		text-decoration: none;
	}
	.where {
		color: var(--muted);
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.wait {
		min-height: 70vh;
	}
	p {
		margin: 0;
	}
	.muted {
		color: var(--muted);
	}
	header {
		display: grid;
		grid-template-columns: 48px 1fr 48px;
		align-items: center;
	}
	h1 {
		margin: 0;
		font: 700 24px/1.2 var(--font-display);
		text-align: center;
	}
	header button {
		width: 48px;
		height: 48px;
		border: 0;
		border-radius: 50%;
		background: none;
		color: var(--ink);
		font-size: 28px;
		line-height: 1;
		cursor: pointer;
	}
	/* Kept in the page: a key held on the last day would lose its place. */
	header button[aria-disabled='true'] {
		opacity: 0.25;
		cursor: default;
	}
	.choose {
		display: flex;
		flex-direction: column;
		align-items: flex-start;
		gap: 12px;
		width: min(100%, 560px);
		min-height: 50vh;
	}
	.choose > :global(:first-child) {
		width: 100%;
	}
	/* The days over the whole width of a computer; on a phone they slide. */
	.band {
		position: relative;
		display: grid;
		grid-auto-flow: column;
		grid-auto-columns: minmax(60px, 1fr);
		gap: 5px;
		overflow-x: auto;
		scrollbar-width: thin;
		padding: 2px 0 6px;
	}
	.band button {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 3px;
		min-height: 96px;
		padding: 8px 2px;
		border: 1px solid var(--line);
		border-radius: 12px;
		background: var(--surface);
		color: var(--ink);
		font: 13px var(--font-body);
		white-space: nowrap;
		cursor: pointer;
	}
	.band button:hover {
		border-color: var(--accent);
	}
	.band button[aria-pressed='true'] {
		border-color: var(--accent);
		box-shadow: inset 0 0 0 1px var(--accent);
		background: var(--accent-soft);
	}
	.temps {
		display: flex;
		gap: 5px;
		font-family: var(--font-data);
	}
	@media (max-width: 700px) {
		.temps {
			flex-direction: column;
			align-items: center;
			gap: 1px;
		}
	}
	.icon {
		display: inline-flex;
		min-height: 30px;
	}
	.sentence {
		font: 600 20px/1.3 var(--font-display);
	}
	.warnings {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-wrap: wrap;
		gap: 6px 18px;
	}
	.warnings a {
		display: inline-flex;
		align-items: center;
		gap: 8px;
		min-height: 32px;
		color: var(--ink);
		font-weight: 600;
	}
	.dot {
		width: 10px;
		height: 10px;
		border-radius: 50%;
		background: var(--tone);
	}
	.read {
		padding: 12px 14px;
		border: 2px solid var(--accent);
		border-radius: 12px;
		background: var(--surface);
	}
	.title {
		display: flex;
		flex-wrap: wrap;
		gap: 2px 10px;
		align-items: baseline;
	}
	.title b {
		color: var(--accent);
	}
	.when {
		margin-left: auto;
	}
	.figures {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 10px;
		margin-top: 8px;
		font-size: 13px;
	}
	.big {
		display: flex;
		align-items: center;
		gap: 8px;
		min-height: 44px;
		font: 700 30px/1 var(--font-display);
	}
	.big.mid {
		font-size: 20px;
	}
	.big svg {
		color: var(--figure);
		flex: none;
	}
	.head {
		display: flex;
		justify-content: space-between;
		align-items: baseline;
		margin-bottom: 8px;
		font-size: 12px;
	}
	h2 {
		margin: 0;
		font: 600 12px/1.2 var(--font-body);
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.analysis {
		margin: 0;
	}
	.analysis a {
		display: inline-block;
		padding-block: 10px;
	}
	dl {
		margin: 0;
		display: grid;
		grid-template-columns: repeat(auto-fit, minmax(105px, 1fr));
		gap: 8px;
	}
	dl div {
		padding: 10px 12px;
		border: 1px solid var(--line);
		border-radius: 12px;
		background: var(--surface);
	}
	dt {
		font-size: 12px;
		color: var(--muted);
	}
	dd {
		margin: 2px 0 0;
		font-size: 18px;
		font-weight: 700;
	}
	dd span {
		display: block;
		font-size: 12px;
		font-weight: 400;
	}
</style>
