<script lang="ts" generics="A extends HourAsk">
	// A drawn scene with its days and its hours: one touches a day, then slides over its hours (`HourStrip`, as on the page of a
	// day), and the drawing follows. An hour without a forecast is called so. The code that draws and the file of the place are
	// loaded by the browser, here only. What a scene has of its own (the snow of a mountain, the waves of a beach) is given by
	// `MountainScene` and `BeachScene`.
	import { onMount, type Snippet } from 'svelte';
	import HourStrip from '#lib/components/HourStrip.svelte';
	import {
		columnOf,
		dateAt,
		hourAt,
		hourFrom,
		hourSky,
		mmWords,
		openDays,
		servedHours,
		stripHours,
		stripStart,
		withCurrent
	} from '#lib/dayPage.js';
	import { inLang, translator, type Lang } from '#lib/i18n.js';
	import type { placeFormat } from '#lib/placeFormat.js';
	import { WET } from '#lib/rainAhead.js';
	import { canShow } from '#lib/scene/canShow.js';
	import { weatherOf, withFall } from '#lib/scene/light.js';
	import type { HourAsk, Told } from '#lib/scene/player.js';
	import type { PointWeather } from '#lib/types.js';
	import { atNight, measuredNow, snowAt, wmoKind, type BoardPalette } from '#lib/widget/board.js';
	import { iconSvg } from '#lib/widget/boardArt.js';

	type Fall = Parameters<typeof withFall>[1] & { code: number | null; said: (sky: string) => string };

	let {
		lang,
		id,
		subject,
		play,
		askOf,
		fallOf,
		more,
		w,
		waiting,
		now,
		f,
		P,
		where,
		credit,
		line,
		dayNote,
		first,
		old = false,
		failed = $bindable(false)
	}: {
		lang: Lang;
		/** What the page and its tests call it: `mountain-scene`. */
		id: string;
		/** What stands in it: « La Meije ». */
		subject: string;
		/** Loads the code and the file of the scene and shows it on a canvas. */
		play: (
			canvas: HTMLCanvasElement,
			still: boolean,
			on: Told
		) => Promise<{ show(ask: A): void; close(): void }>;
		/** What the scene is asked for an hour; `hour`: the start of that hour (epoch seconds). */
		askOf: (at: HourAsk, hour: number) => A;
		/**
		 * What is known to fall in an hour at the place itself, and higher up: it goes before what its code says. `code`: that of its
		 * words and of its icon; `said`: its words, from those of that code.
		 */
		fallOf?: (hour: number, code: number | null) => Fall | null;
		/** What the scene adds to the words of an hour: its waves. */
		more?: (hour: number) => string | null;
		w: (PointWeather & { stale?: boolean }) | null;
		/** The weather is still on its way. */
		waiting: boolean;
		now: number;
		f: ReturnType<typeof placeFormat>;
		P: BoardPalette;
		/** Where that weather is read: « vallée », « à 2 490 m »; null: at the place itself. */
		where: string | null;
		credit: Snippet;
		/** What is known beside the hour, under the strip: the snow on the ground, the waves. */
		line: string;
		/** A figure under the icon of a day: its snow. Days without one keep its room when another has one. */
		dayNote?: (date: string) => { text: string; tone: string | null } | null;
		/** What is said before that line: the rain of the hour to come. */
		first?: Snippet;
		/** What the scene adds comes from an old answer; the weather says so of itself. */
		old?: boolean;
		/** The browser cannot draw it, or its file did not come: the block leaves the page. */
		failed?: boolean;
	} = $props();
	const tr = $derived(translator(lang));

	/** The days whose hours are offered: those of the list of the page. */
	const DAYS = 5;
	let choice = $state<{ date: string | null; hour: number | null }>({ date: null, hour: null });

	// All these places are French: the hour of Paris in winter until the answer gives the offset.
	const offsetS = $derived(w?.utcOffsetS ?? 3600);
	const today = $derived(dateAt(now, offsetS));
	const dates = $derived(w ? openDays(w, now).slice(0, DAYS) : []);
	const notes = $derived(new Map(dates.flatMap((d) => (dayNote?.(d) ? [[d, dayNote(d)!] as const] : []))));
	const date = $derived(choice.date && dates.includes(choice.date) ? choice.date : today);
	const served = $derived(w ? withCurrent(servedHours(w), w, now) : null);
	const start = $derived(stripStart(date, now, offsetS));
	const hours = $derived(served ? stripHours(served, start) : []);
	const cursor = $derived(columnOf(date, hourFrom(choice.hour, choice.date, date), now, offsetS));
	const hour = $derived(hours[cursor] ?? null);
	const underWay = $derived(date === today && cursor === 0);
	const drawn = $derived(hours.some((h) => h != null));

	const cap = (t: string) => t.charAt(0).toUpperCase() + t.slice(1);
	const shortDay = (d: string) => (d === today ? inLang(lang, { fr: 'Auj.', en: 'Today' }) : f.day(d));
	/** What is known to fall in each hour, and the hours with the code it gives them. */
	const falls = $derived(hours.map((h, i) => (h && fallOf?.(start + i * 3600, h.code)) || null));
	const told = $derived(hours.map((h, i) => h && { ...h, code: falls[i] ? falls[i].code : h.code }));
	/**
	 * What the radar sees falling now, where the forecast of the hour under way has nothing: it goes before it, in the drawing and in
	 * its words. Without any hour the page says that this sky says nothing: it holds to it.
	 */
	const falling = $derived.by(() => {
		if (falls[cursor]?.foot || !drawn || !underWay || !w || measuredNow(w.rain, now) !== true) return null;
		const { rain, snow } = weatherOf(hour);
		return rain || snow ? null : snowAt(w, now) ? 'snow' : 'rain';
	});
	const skyOf = (i: number) => {
		if (i === cursor && falling) return tr(falling === 'snow' ? 'towns.snowNow' : 'towns.rainNow');
		const h = told[i];
		if (!h) return tr('day.noHour');
		const sky = hourSky(lang, h) ?? tr('scene.noSky');
		return falls[i]?.said(sky) ?? sky;
	};
	const wordsOf = (i: number) => {
		const h = hours[i],
			t = start + i * 3600;
		return [
			`${cap(shortDay(dateAt(t, offsetS)))} ${f.hour(t, offsetS)}`,
			skyOf(i),
			h?.tempC != null ? f.temp(h.tempC) : null,
			h?.mm != null && h.mm >= WET ? mmWords(lang, h.mm) : null,
			h?.windKmh != null ? tr('mountain.wind', { v: f.wind(h.windKmh) }) : null,
			more?.(t) ?? null
		].filter((x) => x != null);
	};
	const pick = (i: number) => (choice = { date, hour: hourAt(start, offsetS) + i });
	/** Another day, at the same hour of the day. */
	const open = (d: string) => (choice = { date: d, hour: choice.hour == null ? null : choice.hour % 24 });

	// --- the drawing
	/** What it is asked: the hour under way as it is now (to ten minutes), another one at its middle. */
	const ask = $derived.by(() => {
		if (waiting || !now) return null;
		const t = underWay || !w ? Math.floor(now / 600) * 600 : start + cursor * 3600 + 1800;
		const fall = falls[cursor];
		let weather = weatherOf(hour);
		if (falling)
			weather = {
				...weather,
				known: true,
				cloud: 0.95,
				[falling]: Math.max(0.5, w?.rain?.radarMmH ?? 0)
			};
		else if (fall) weather = withFall(weather, fall);
		return askOf({ t, offsetS, weather }, start + cursor * 3600);
	});

	let canvas = $state<HTMLCanvasElement>();
	let player = $state.raw<Awaited<ReturnType<typeof play>> | null>(null);
	let shown = $state(false);
	let width = $state(0);

	onMount(() => {
		let gone = false;
		const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
		if (!canShow() || !canvas) failed = true;
		else
			play(canvas, still, {
				painted: () => (shown = true),
				failed: () => (failed = true)
			})
				.then((opened) => {
					if (gone) opened.close();
					else player = opened;
				})
				.catch(() => (failed = !gone));
		return () => {
			gone = true;
			player?.close();
		};
	});
	$effect(() => {
		// Drawn again at another width (a phone turned).
		if (player && ask && width) player.show(ask);
	});
</script>

{#if !failed}
	<section class="scene" aria-labelledby="{id}-title" data-testid={id}>
		<h2 id="{id}-title" class="kicker">{tr('scene.title', { subject })}</h2>
		<div class="over" class:noted={!!dayNote}>
			{#if drawn}
				<div class="days" role="group" aria-label={tr('day.band')}>
					{#each dates as d (d)}
						{@const code = w?.daily.find((x) => x.date === d)?.code}
						{@const note = notes.get(d)}
						<button type="button" aria-pressed={d === date} onclick={() => open(d)}>
							<b>{shortDay(d)}</b>
							<span class="icon" aria-hidden="true">{@html iconSvg(P, wmoKind(code), 26)}</span>
							{#if notes.size}<span class="fall" style:color={note?.tone}>{note?.text ?? '\u00a0'}</span>{/if}
						</button>
					{/each}
				</div>
			{:else}
				<p class="muted">{tr(waiting ? 'start.loading' : 'scene.noWeather')}</p>
			{/if}
		</div>
		<div
			class="picture"
			role="img"
			aria-label={tr('scene.alt', {
				subject,
				hour: drawn ? wordsOf(cursor).join(', ') : ''
			}).trim()}
			bind:clientWidth={width}
		>
			<canvas bind:this={canvas} class:shown></canvas>
		</div>
		<p class="credit" data-testid="scene-credit">{@render credit()}</p>
		{#if waiting || drawn}
			<div class="hour" data-testid="scene-hour">
				{#if drawn}
					{@const [when, ...rest] = wordsOf(cursor)}
					{@const code = falling ? (falling === 'snow' ? 73 : 63) : told[cursor]?.code}
					<span class="icon" aria-hidden="true"
						>{@html iconSvg(P, atNight(wmoKind(code), hour?.isDay ?? true), 40)}</span
					>
					<p>
						<b>{when}</b>
						<span class="muted small"
							>{[underWay ? tr('day.now') : null, where].filter((x) => x).join(' · ')}</span
						><br />
						{rest.join(' · ')}
					</p>
				{/if}
			</div>
			<div class="strip">
				{#if drawn}<HourStrip
						hours={told}
						{start}
						{offsetS}
						{f}
						{P}
						{cursor}
						label={tr('scene.pick')}
						words={(i) => wordsOf(i).join(', ')}
						dayName={shortDay}
						onpick={pick}
					/>{/if}
			</div>
		{/if}
		<div class="line">
			{#if first}{@render first()}{/if}
			<p>
				{line}{#if old || w?.stale}<br /><span class="muted small">{tr('near.weatherStale')}</span>{/if}
			</p>
		</div>
	</section>
{/if}

<style>
	.scene {
		display: grid;
		grid-template:
			'picture title' auto
			'picture over' auto
			'picture hour' auto
			'picture line' 1fr
			'credit credit' auto
			'strip strip' auto / minmax(0, 1.4fr) minmax(0, 1fr);
		gap: 10px 18px;
		margin-top: 14px;
		padding: 14px 16px;
		background: var(--surface);
		border: 1px solid var(--line);
		border-radius: var(--radius);
	}
	/* The room of the drawing is kept from the first paint: nothing moves when it comes. */
	.picture {
		grid-area: picture;
		align-self: start;
		aspect-ratio: 7 / 4;
		overflow: hidden;
		border-radius: var(--radius);
		background: linear-gradient(#8fb4cc, #dfe7ea 62%, #aebfc6);
	}
	canvas {
		display: block;
		width: 100%;
		height: 100%;
		opacity: 0;
	}
	canvas.shown {
		opacity: 1;
		transition: opacity 0.4s;
	}
	.scene p {
		margin: 0;
	}
	/* As tall as the days that come there: nothing moves when the weather does. */
	.over {
		grid-area: over;
		min-width: 0;
		min-height: 60px;
	}
	.over.noted {
		min-height: 76px;
	}
	.line {
		grid-area: line;
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.credit {
		grid-area: credit;
		font-size: 12px;
		color: var(--muted);
	}
	.kicker {
		grid-area: title;
		margin: 0;
		font-size: 12px;
		letter-spacing: 0.08em;
		text-transform: uppercase;
		color: var(--muted);
	}
	.days {
		display: grid;
		grid-auto-flow: column;
		grid-auto-columns: minmax(0, 1fr);
		gap: 5px;
	}
	.days button {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 2px;
		min-height: 60px;
		padding: 6px 2px;
		border: 1px solid var(--line);
		border-radius: 12px;
		background: var(--surface);
		color: var(--ink);
		font: 13px var(--font-body);
		white-space: nowrap;
		cursor: pointer;
	}
	.days button:hover {
		border-color: var(--accent);
	}
	.days button[aria-pressed='true'] {
		border-color: var(--accent);
		box-shadow: inset 0 0 0 1px var(--accent);
		background: var(--accent-soft);
	}
	.fall {
		font: 700 12px/1.2 var(--font-data);
	}
	.icon {
		display: inline-flex;
		flex: none;
	}
	.hour {
		grid-area: hour;
		display: flex;
		align-items: center;
		gap: 10px;
		min-height: 48px;
	}
	.hour b {
		color: var(--accent);
	}
	.small {
		font-size: 12px;
	}
	.strip {
		grid-area: strip;
		min-width: 0;
		min-height: 212px;
	}
	@media (max-width: 860px) {
		.scene {
			/* The finger on the strip still sees the drawing: only the hour is between them. */
			grid-template: 'title' 'over' 'picture' 'credit' 'hour' 'strip' 'line' / minmax(0, 1fr);
			gap: 8px;
			padding: 10px;
		}
		.picture {
			aspect-ratio: 8 / 5;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		canvas.shown {
			transition: none;
		}
	}
</style>
