<script lang="ts">
	// The short card of a town's pill, under the pointer or the focus (not on a phone, where a tap opens the whole card): now,
	// the rain of the hour by 5 or 15 minutes, the next six hours, the day. The drawings, colours and rules of the Home Assistant
	// card (`widget/board`); the whole card opens on a click.
	import { translator, type Lang } from '#lib/i18n.js';
	import { highOf, lowOf } from '#lib/timeLoupe.js';
	import { asPoint, type TownWeather } from '#lib/townWeather.js';
	import { compass, skyLabel } from '#lib/weather.js';
	import {
		atNight,
		boardPalette,
		glow,
		hourSlots,
		measuredNow,
		rainBars,
		rainColour,
		rainFirst,
		rainHeadOf,
		rainNote,
		ratedPeak,
		stepHeight,
		boltSvg,
		stormColour,
		stormKey,
		tempColour,
		wmoKind
	} from '#lib/widget/board.js';
	import { fmt, hourLabel, iconSvg } from '#lib/widget/boardArt.js';
	import { dayRainTone, saidDry, stripTone, wetDay } from '#lib/widget/stripTones.js';
	import { percent } from '#lib/format.js';
	import { dayWord, widgetText } from '#lib/widget/text.js';
	import type { TownPlaceKind } from '#lib/townPlaces.js';

	let {
		lang,
		name,
		placeKind = null,
		said = null,
		weather,
		now,
		dark,
		left,
		top,
		above = false
	}: {
		lang: Lang;
		name: string;
		/** A beach or a ski area of the list of the towns: said before the time; null for a town. */
		placeKind?: TownPlaceKind | null;
		/** The tide of the beach or the snow of the ski area now, in words; null: nothing to say. */
		said?: string | null;
		weather: TownWeather;
		now: number;
		dark: boolean;
		left: number;
		top: number;
		/** Over the point `top` (the pill near the bottom of the map) rather than under it. */
		above?: boolean;
	} = $props();
	const tr = $derived(translator(lang));
	const P = $derived(boardPalette(dark ? 'dark' : 'light'));
	const w = $derived(asPoint(weather));
	const off = $derived(weather.utcOffsetS ?? 0);
	const c = $derived(weather.current);
	const hour0 = $derived(weather.hourly.find((h) => h.t <= now && now < h.t + 3600) ?? null);
	const day = $derived(hour0?.isDay !== false);
	const kind = $derived(atNight(wmoKind(c?.code ?? hour0?.weatherCode), day));
	const bars = $derived(rainBars(w, now));
	const first = $derived(rainFirst(bars, now, measuredNow(w?.rain, now)));
	const slots = $derived(hourSlots(w, now, 1, 6));
	const today = $derived(
		weather.daily.find((d) => d.date === new Date((now + off) * 1000).toISOString().slice(0, 10))
	);
	const todayLow = $derived(today ? lowOf(today) : null);
	const todayHigh = $derived(today ? highOf(today) : null);
	const peak = $derived(ratedPeak(bars));
	// The figures of the hours and of the day in the colours of their steps, as the card's (`stripTones`); an unknown one is left
	// out, never a dash.
	const tone = $derived(dark ? 'dark' : 'light');
	const css = (stops: { offset: number; colour: string }[]) =>
		`linear-gradient(to bottom,${stops.map((s) => `${s.colour} ${Math.round(s.offset * 100)}%`).join(',')})`;
	const arrow = (from: number | null, colour: string) =>
		from == null
			? ''
			: `<svg width="10" height="10" viewBox="0 0 16 16" style="transform:rotate(${Math.round(from + 180)}deg)" aria-hidden="true"><path d="M8 1.5 L12.5 12 L8 9.6 L3.5 12 Z" fill="${colour}"/></svg>`;
	// « Il pleut », « Il neige », « Pluie dans 10 min »…: the head of the card's rain tile (board.ts, `rainHeadOf`). Under snow the
	// strength beside it is the snow's (« Neige forte »), never « Pluie forte » after « Il neige ».
	const head = $derived(rainHeadOf(w, first, now));
	const note = $derived(rainNote(w, bars, now, head));
	const rainHead = $derived(head && tr(head.key, { minutes: head.minutes ?? 0 }));
	const snows = $derived(head?.key.startsWith('towns.snow') ?? false);
	// The lines of now under the sky: each fact only when it is known (the owner, 2026-12-20: never a dash).
	const feelsLine = $derived(
		[
			c?.feelsLikeC != null ? tr('towns.feels', { t: fmt(lang, c.feelsLikeC) }) : null,
			c?.humidityPct != null ? tr('towns.humidity', { pct: c.humidityPct }) : null
		]
			.filter(Boolean)
			.join(' · ')
	);
	const windLine = $derived(
		[
			c?.windKmh != null
				? `${fmt(lang, c.windKmh)} km/h${c.windDeg != null ? ` ${compass(lang, c.windDeg)}` : ''}`
				: null,
			c?.gustKmh != null ? tr('towns.gusts', { v: fmt(lang, c.gustKmh) }) : null
		]
			.filter(Boolean)
			.join(' · ')
	);
	/** The day before an hour that is not today, as the card of the same place says it. */
	const later = $derived(
		note?.kind === 'next' || note?.kind === 'dry'
			? dayWord(lang, note.kind === 'next' ? note.at : note.until, now, off)
			: ''
	);
	const rainSub = $derived(
		note?.kind === 'next'
			? later
				? widgetText(lang, 'nextRain', { d: later, t: hourLabel(lang, note.at, off) })
				: tr('towns.nextRain', { time: hourLabel(lang, note.at, off) })
			: note?.kind === 'dry'
				? later
					? widgetText(lang, 'dryUntil', { d: later, t: hourLabel(lang, note.until, off) })
					: tr('towns.dryUntil', { time: hourLabel(lang, note.until, off) })
				: note?.kind === 'strength'
					? tr(`towns.${snows ? 'snow' : 'rain'}.${note.peak}`)
					: ''
	);
</script>

<div class="tip" class:above style:left="{left}px" style:top="{top}px" role="tooltip" data-testid="town-tip">
	<header>
		<b>{name}</b><span
			>{placeKind ? `${tr(`towns.kind.${placeKind}`)} · ` : ''}{tr('towns.nowAt', {
				time: hourLabel(lang, now, off)
			})}</span
		>
	</header>
	{#if said}<p class="said" data-testid="tip-place">{said}</p>{/if}
	<div class="now">
		{@html iconSvg(P, kind, 46)}
		{#if c?.tempC != null}<span class="t" style:color={tempColour(P, c.tempC)}>{fmt(lang, c.tempC)}°</span
			>{/if}
		<div class="facts">
			{#if c?.code != null}<b>{skyLabel(lang, c.code)}</b>{/if}
			{#if feelsLine}<small data-testid="tip-feels">{feelsLine}</small>{/if}
			{#if windLine}<small data-testid="tip-wind"
					>{#if c?.windKmh != null}{@html arrow(c?.windDeg ?? null, P.wind)}
					{/if}{windLine}</small
				>{/if}
		</div>
	</div>
	{#if rainHead}
		<div class="rain">
			<div class="txt">
				<b>{rainHead}</b>{#if rainSub}<small>{rainSub}</small>{/if}
			</div>
			<div class="bars" aria-hidden="true">
				{#each bars.slice(0, 12) as b, i (i)}<i
						class:no-rate={b.noRate}
						style:height="{stepHeight(b, 22)}px"
						style:background={b.noRate ? 'none' : b.r > 0 ? rainColour(P, b.r) : P.hollow}
						style:border-color={b.noRate ? rainColour(P, 0) : null}
					></i>{/each}
			</div>
			<span class="visually-hidden">{peak > 0 ? `${fmt(lang, peak, 1)} mm/h` : ''}</span>
		</div>
	{/if}
	{#if slots.length}
		<div class="hours">
			{#each slots as s, i (s.ts)}
				<div class="col" class:first={i === 0} style:background={css(glow(P, s.sun, s.day))}>
					<small
						>{hourLabel(lang, s.ts, off)}{#if s.storm}<span
								class="bolt-of"
								role="img"
								aria-label={tr(stormKey(s.storm))}
								title={tr(stormKey(s.storm))}>{@html boltSvg(10, stormColour(P, s.storm))}</span
							>{/if}</small
					>
					{@html iconSvg(P, s.kind, 22)}
					<b style:color={tempColour(P, s.temp, 'column')}>{fmt(lang, s.temp)}°</b>
					<i class="mm" style:color={stripTone(tone, 'rain', s.mm, 'column') ?? P.rain}
						>{s.mm != null && s.mm >= 0.1 ? fmt(lang, s.mm, 1) : ''}</i
					>
					<i class="wd" style:color={stripTone(tone, 'wind', s.wind, 'column')}
						>{#if s.wind != null}{@html arrow(s.deg, stripTone(tone, 'wind', s.wind, 'column') ?? P.t3)}{fmt(
								lang,
								s.wind
							)}{/if}</i
					>
				</div>
			{/each}
		</div>
	{/if}
	<!-- The line of today, with something of it known only: never its label alone. -->
	{#if today && (todayHigh != null || todayLow != null || today.rainMm != null)}
		<div class="day">
			<span>{tr('towns.today')}</span>
			{#if todayHigh != null}<b style:color={tempColour(P, todayHigh)}>{fmt(lang, todayHigh)}°</b>{/if}
			{#if todayLow != null}<span style:color={tempColour(P, todayLow)}>{fmt(lang, todayLow)}°</span>{/if}
			{#if today.rainMm != null}<span
					class="mmd"
					style:color={wetDay(today.rainMm) ? dayRainTone(tone, today.rainPeakMmH) : undefined}
					>{wetDay(today.rainMm)
						? `${fmt(lang, today.rainMm, 1)} mm`
						: today.snowfallCm
							? `❄ ${fmt(lang, today.snowfallCm, 1)} cm`
							: saidDry(today.rainMm, today.rainProbabilityPct)
								? tr('towns.dry')
								: tr('day.wetChance', { v: percent(lang, today.rainProbabilityPct) })}</span
				>{/if}
		</div>
	{/if}
	<footer>{tr('towns.clickForAll')}</footer>
</div>

<style>
	.tip {
		position: absolute;
		z-index: 6;
		width: 300px;
		padding: 10px 12px 9px;
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: 12px;
		box-shadow: 0 8px 24px rgba(0, 0, 0, 0.25);
		color: var(--ink);
		font: 400 13px/1.3 var(--font-body);
		pointer-events: none;
	}
	.tip.above {
		transform: translateY(-100%);
	}
	header {
		display: flex;
		align-items: baseline;
		justify-content: space-between;
		gap: 8px;
		margin-bottom: 4px;
	}
	header b {
		font: 700 16px/1.2 var(--font-display);
	}
	header span,
	small,
	footer {
		color: var(--muted);
		font-size: 12px;
	}
	.said {
		margin: 0 0 4px;
		font-weight: 600;
	}
	.said::first-letter {
		text-transform: uppercase;
	}
	.now {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.now .t {
		font: 700 30px/1 var(--font-display);
	}
	.facts {
		display: flex;
		flex-direction: column;
		gap: 1px;
		min-width: 0;
	}
	.facts small {
		display: flex;
		align-items: center;
		gap: 3px;
	}
	.rain {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		margin-top: 8px;
		padding-top: 7px;
		border-top: 1px solid var(--line);
	}
	.rain .txt {
		display: flex;
		flex-direction: column;
		min-width: 0;
	}
	.bars {
		flex: none;
		display: flex;
		align-items: flex-end;
		gap: 2px;
		height: 22px;
	}
	.bars i {
		width: 5px;
		border-radius: 2px 2px 0 0;
	}
	/* A step wet with no rate known: a dashed outline of 1 px, not filled (the card's noRateMark). */
	.bars i.no-rate {
		border-width: 1px;
		border-style: dashed;
		box-sizing: border-box;
	}
	.hours {
		display: grid;
		grid-template-columns: repeat(6, 1fr);
		gap: 2px;
		margin-top: 8px;
	}
	.col {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 1px;
		padding: 3px 0 4px;
		border-radius: 6px;
	}
	.col.first {
		box-shadow: inset 0 0 0 1.5px color-mix(in srgb, var(--accent) 60%, transparent);
	}
	.col b {
		font: 700 14px/1.1 var(--font-display);
	}
	.col i {
		font-style: normal;
		font-size: 11px;
		min-height: 13px;
	}
	.col .wd {
		display: flex;
		align-items: center;
		gap: 1px;
		color: var(--muted);
	}
	.day {
		display: flex;
		align-items: baseline;
		gap: 8px;
		margin-top: 7px;
		padding-top: 6px;
		border-top: 1px solid var(--line);
	}
	.day b {
		font: 700 15px/1 var(--font-display);
	}
	.day .mmd {
		margin-left: auto;
		color: var(--muted);
	}
	footer {
		margin-top: 7px;
	}
</style>
