<script lang="ts">
	// The mountain of a ski area, drawn as its village sees it at the hour chosen: the real relief, the snow down to the altitude
	// the model gives, the sky of the forecast. One touches a day, then slides over its hours (`HourStrip`, as on the page of a
	// day), and the drawing follows. What the drawing cannot know is said in words beside it: an unknown snow is not drawn, an
	// hour without a forecast is called so. The code that draws and the file of the mountain are loaded by the browser, here only.
	import { onMount } from 'svelte';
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
	import { weatherOf } from '#lib/scene/light.js';
	import type { ScenePlayer } from '#lib/scene/player.js';
	import { snowDrawn, subjectOf, type SceneOf } from '#lib/scene/scenes.js';
	import type { PointWeather, SkiAreaSummary } from '#lib/types.js';
	import { atNight, measuredNow, snowAt, wmoKind, type BoardPalette } from '#lib/widget/board.js';
	import { iconSvg } from '#lib/widget/boardArt.js';

	let {
		lang,
		scene,
		area,
		model,
		w,
		waiting,
		now,
		f,
		P,
		where
	}: {
		lang: Lang;
		scene: SceneOf;
		area: SkiAreaSummary;
		/** The date of the snow model in words, with whether it stopped: « modèle du 16 décembre ». */
		model: string | null;
		w: PointWeather | null;
		/** The weather is still on its way. */
		waiting: boolean;
		now: number;
		f: ReturnType<typeof placeFormat>;
		P: BoardPalette;
		/** Where that weather is read: « vallée », « à 2 490 m ». */
		where: string;
	} = $props();
	const tr = $derived(translator(lang));

	/** The days whose hours are offered: those of the list of the page. */
	const DAYS = 5;
	let choice = $state<{ date: string | null; hour: number | null }>({ date: null, hour: null });

	// All these mountains are French: the hour of Paris in winter until the answer gives the offset.
	const offsetS = $derived(w?.utcOffsetS ?? 3600);
	const today = $derived(dateAt(now, offsetS));
	const dates = $derived(w ? openDays(w, now).slice(0, DAYS) : []);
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
	const wordsOf = (i: number) => {
		const h = hours[i],
			t = start + i * 3600;
		return [
			`${cap(shortDay(dateAt(t, offsetS)))} ${f.hour(t, offsetS)}`,
			h ? hourSky(lang, h) : tr('day.noHour'),
			h?.tempC != null ? f.temp(h.tempC) : null,
			h?.mm != null && h.mm >= WET ? mmWords(lang, h.mm) : null,
			h?.windKmh != null ? tr('mountain.wind', { v: f.wind(h.windKmh) }) : null
		].filter((x) => x != null);
	};
	const pick = (i: number) => (choice = { date, hour: hourAt(start, offsetS) + i });
	/** Another day, at the same hour of the day. */
	const open = (d: string) => (choice = { date: d, hour: choice.hour == null ? null : choice.hour % 24 });

	// --- the snow, in the drawing and in words
	const metres = (v: number) => f.unit(v, 'm', 0);
	const snow = $derived(snowDrawn(area));
	/** The runs go with the snow, and their words and their credit with them. */
	const runs = $derived(scene.runs && typeof snow === 'number');
	const snowLine = $derived(
		snow === 'unknown'
			? tr('mountain.scene.snowUnknown')
			: [
					snow === 'none'
						? tr('mountain.scene.snowNone')
						: tr('mountain.scene.snowFrom', { m: metres(snow) }),
					model
				]
					.filter((x) => x != null)
					.join(' · ')
	);

	// --- the drawing
	/** What it is asked: the hour under way as it is now (to ten minutes), another one at its middle. */
	const ask = $derived.by(() => {
		if (waiting || !now) return null;
		const t = underWay || !w ? Math.floor(now / 600) * 600 : start + cursor * 3600 + 1800;
		let weather = weatherOf(hour);
		// The rain the radar sees goes before the forecast of the hour in progress, as in the words of the page.
		if (underWay && w && measuredNow(w.rain, now) === true && !weather.rain && !weather.snow) {
			const mm = Math.max(0.5, w.rain?.radarMmH ?? 0);
			weather = { ...weather, known: true, cloud: 0.95, ...(snowAt(w, now) ? { snow: mm } : { rain: mm }) };
		}
		return { t, offsetS, weather, snowFromM: typeof snow === 'number' ? snow : null };
	});

	let canvas = $state<HTMLCanvasElement>();
	let player = $state.raw<ScenePlayer | null>(null);
	let shown = $state(false);
	/** The browser cannot draw it, or its file did not come: the block leaves the page. */
	let failed = $state(false);
	let width = $state(0);

	onMount(() => {
		let gone = false;
		const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
		import('#lib/scene/player.js')
			.then(async ({ ScenePlayer, canShow }) => {
				if (!canShow() || !canvas) throw new Error('no scene here');
				const opened = await ScenePlayer.open(canvas, scene, still, {
					painted: () => (shown = true),
					failed: () => (failed = true)
				});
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
	<section class="scene" aria-labelledby="m-scene" data-testid="mountain-scene">
		<div
			class="picture"
			role="img"
			aria-label={tr('mountain.scene.alt', {
				subject: subjectOf(lang, scene),
				hour: drawn ? wordsOf(cursor).join(', ') : ''
			}).trim()}
			bind:clientWidth={width}
		>
			<canvas bind:this={canvas} class:shown></canvas>
		</div>
		<div class="told pick">
			<h2 id="m-scene" class="kicker">
				{tr('mountain.scene.title', { subject: subjectOf(lang, scene) })}
			</h2>
			{#if drawn}
				{@const [when, ...rest] = wordsOf(cursor)}
				<div class="days" role="group" aria-label={tr('day.band')}>
					{#each dates as d (d)}
						{@const code = w?.daily.find((x) => x.date === d)?.code}
						<button type="button" aria-pressed={d === date} onclick={() => open(d)}>
							<b>{shortDay(d)}</b>
							<span class="icon" aria-hidden="true">{@html iconSvg(P, wmoKind(code), 26)}</span>
						</button>
					{/each}
				</div>
				<div class="hour" data-testid="scene-hour">
					<span class="icon" aria-hidden="true"
						>{@html iconSvg(P, atNight(wmoKind(hour?.code), hour?.isDay ?? true), 40)}</span
					>
					<p>
						<b>{when}</b>
						<span class="muted small"
							>{[underWay ? tr('day.now') : null, where].filter((x) => x).join(' · ')}</span
						><br />
						{rest.join(' · ')}
					</p>
				</div>
			{:else if !waiting}
				<p class="muted">{tr('mountain.scene.noWeather')}</p>
			{:else}
				<p class="muted wait">{tr('start.loading')}</p>
			{/if}
			<p class="snow">{snowLine}</p>
		</div>
		<div class="told notes">
			<p class="muted small">
				{tr('mountain.scene.about')}
				{#if runs}{tr('mountain.scene.runs')}{/if}
			</p>
			<p class="muted small" data-testid="scene-credit">
				{tr('mountain.scene.relief')}{#if runs}{' · '}{tr('mountain.scene.runsBy')}
					<a href="https://www.openstreetmap.org/copyright" rel="noopener">{tr('mountain.scene.osm')}</a>{/if}
			</p>
		</div>
		{#if waiting || drawn}
			<div class="strip">
				{#if drawn}<HourStrip
						{hours}
						{start}
						{offsetS}
						{f}
						{P}
						{cursor}
						label={tr('mountain.scene.pick')}
						words={(i) => wordsOf(i).join(', ')}
						dayName={shortDay}
						onpick={pick}
					/>{/if}
			</div>
		{/if}
	</section>
{/if}

<style>
	.scene {
		display: grid;
		grid-template:
			'picture pick' auto
			'picture notes' 1fr
			'strip strip' auto / minmax(0, 1.4fr) minmax(0, 1fr);
		gap: 14px 18px;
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
	.told {
		display: flex;
		flex-direction: column;
		gap: 10px;
		min-width: 0;
	}
	.told p {
		margin: 0;
	}
	.pick {
		grid-area: pick;
	}
	.notes {
		grid-area: notes;
	}
	.kicker {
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
	.icon {
		display: inline-flex;
		flex: none;
	}
	.hour {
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
	/* As tall as what comes there, days and hour, then hours: nothing moves when the weather does. */
	.wait {
		min-height: 118px;
	}
	.strip {
		grid-area: strip;
		min-width: 0;
		min-height: 212px;
	}
	@media (max-width: 860px) {
		.scene {
			grid-template: 'picture' 'pick' 'strip' 'notes' / minmax(0, 1fr);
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
