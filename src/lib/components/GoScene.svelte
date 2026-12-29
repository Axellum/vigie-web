<script lang="ts">
	// "Shall I go or not?" in large: the answer written over the drawn beach, and the day in one band under it, its good hours lit. One
	// slides over the band, and the beach takes the light and the weather of the hour. The code that draws comes when it is opened.
	import { onMount } from 'svelte';
	import { hourSky, mmWords, servedHours, withCurrent } from '#lib/dayPage.js';
	import { bandOf, hourShown, weatherPicked } from '#lib/goScene.js';
	import type { BeachAnswer } from '#lib/goOrNot.js';
	import { goWords } from '#lib/goOrNotWords.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import type { placeFormat } from '#lib/placeFormat.js';
	import { WET } from '#lib/rainAhead.js';
	import { beachSubject, type BeachOf } from '#lib/scene/beaches.js';
	import { canShow } from '#lib/scene/canShow.js';
	import { weatherOf } from '#lib/scene/light.js';
	import type { BeachAsk } from '#lib/scene/beachStage.js';
	import type { PointWeather, WarningSummary } from '#lib/types.js';

	interface Props {
		lang: Lang;
		beach: BeachOf;
		name: string;
		said: BeachAnswer;
		w: PointWeather;
		/** The official warnings of the beach. */
		warnings: readonly WarningSummary[];
		now: number;
		f: ReturnType<typeof placeFormat>;
		href: string;
		onclose: () => void;
	}
	let { lang, beach, name, said, w, warnings, now, f, href, onclose }: Props = $props();
	const tr = $derived(translator(lang));
	const HOUR = 3600;
	const offsetS = $derived(w.utcOffsetS ?? 0);
	const hourOf = (t: number) => f.hour(t, offsetS);
	const words = $derived(goWords(lang, said.answer, hourOf));
	const good = $derived(said.answer.kind === 'yes' ? said.answer : null);

	const band = $derived(bandOf(said.dayStart, now));
	let picked = $state<number | null>(null);
	const served = $derived(withCurrent(servedHours(w), w, now));
	/** It opens on the hour the block shows. */
	const opened = $derived(hourShown(said, served, now, w.storms?.peakToUtc));
	const at = $derived(Math.min(Math.max(picked ?? opened, band.from), band.to - HOUR));
	const hour = $derived(served.get(at) ?? null);
	const weather = $derived(weatherPicked(said, opened, at, hour, warnings));
	/** The words of the sky are left out where the drawing covers it: "clear sky" is not said under clouds. */
	const clouded = $derived(weather.cloud > weatherOf(hour).cloud);
	const told = $derived(
		[
			hourOf(at),
			!hour ? tr('day.noHour') : clouded ? null : hourSky(lang, hour),
			hour?.tempC != null ? f.temp(hour.tempC) : null,
			hour?.mm != null && hour.mm >= WET ? mmWords(lang, hour.mm) : null
		]
			.filter((x) => x != null)
			.join(' · ')
	);
	const share = (t: number) => (100 * (t - band.from)) / (band.to - band.from);

	let dialog = $state<HTMLDialogElement>();
	let canvas = $state<HTMLCanvasElement>();
	let width = $state(0);
	let shown = $state(false);
	let failed = $state(false);
	let player = $state.raw<{ show(ask: BeachAsk): void; close(): void } | null>(null);
	onMount(() => {
		let gone = false;
		dialog?.showModal();
		const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
		import('#lib/scene/beachStage.js')
			.then(async ({ playBeach }) => {
				if (!canShow() || !canvas) throw new Error('no scene here');
				const opened = await playBeach(canvas, beach, still, {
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
		// The waves are not read here: the sea is drawn calm, and the page says so.
		if (player && width)
			player.show({
				t: at + 1800,
				offsetS,
				weather,
				waveM: null,
				periodS: null
			});
	});
</script>

<dialog bind:this={dialog} {onclose} aria-labelledby="go-scene-title" data-testid="go-scene">
	<div class="picture" bind:clientWidth={width}>
		{#if !failed}<div
				class="drawing"
				role="img"
				aria-label={tr('scene.alt', { subject: beachSubject(lang, beach), hour: told })}
			>
				<canvas bind:this={canvas} class:shown></canvas>
			</div>{/if}
		<div class="answer">
			<small
				>{name}{#if said.tomorrow}{' · '}{tr('go.tomorrow')}{/if}</small
			>
			<h2 id="go-scene-title">{words.head}</h2>
			{#if words.line}<p class="line">{words.line}</p>{/if}
			{#if words.more}<p>{words.more}</p>{/if}
		</div>
		<button type="button" class="close" aria-label={tr('shell.close')} onclick={() => dialog?.close()}
			>✕</button
		>
	</div>
	<div class="day">
		<p class="told" data-testid="go-scene-hour">{told}</p>
		<div class="band">
			{#if good}<span
					class="good"
					data-testid="go-scene-good"
					style:left="{share(good.from)}%"
					style:width="{share(good.to) - share(good.from)}%"
				></span>{/if}
			<input
				type="range"
				min={band.from}
				max={band.to - HOUR}
				step={HOUR}
				value={at}
				style:width="{share(band.to - HOUR)}%"
				aria-label={tr('scene.pick')}
				aria-valuetext={told}
				oninput={(e) => (picked = e.currentTarget.valueAsNumber)}
			/>
		</div>
		<div class="ends" aria-hidden="true"><span>{hourOf(band.from)}</span><span>{hourOf(band.to)}</span></div>
		<p class="foot">
			{tr('go.calmSea')}
			<a {href}>{tr('go.wholeDay')}</a>
		</p>
	</div>
</dialog>

<style>
	dialog {
		width: min(960px, 100vw - 24px);
		max-width: none;
		max-height: calc(100dvh - 24px);
		margin: auto;
		padding: 0;
		overflow: auto;
		border: 0;
		border-radius: 22px;
		background: #12243a;
		color: #fff;
	}
	dialog::backdrop {
		background: rgb(8 16 26 / 0.62);
	}
	.picture {
		position: relative;
		aspect-ratio: 7 / 4;
		background: linear-gradient(#5d87a6, #cfdbe0 62%, #c9bc9d);
	}
	canvas {
		position: absolute;
		inset: 0;
		width: 100%;
		height: 100%;
		opacity: 0;
	}
	canvas.shown {
		opacity: 1;
		transition: opacity 0.4s;
	}
	/* The words are read on any sky: a shade falls from the top. */
	.answer {
		position: absolute;
		inset: 0 0 auto;
		padding: 22px 72px 56px 26px;
		background: linear-gradient(rgb(12 28 46 / 0.78), rgb(12 28 46 / 0.6) 62%, transparent);
	}
	small {
		font-size: 15px;
		font-weight: 600;
	}
	h2 {
		margin: 0;
		font: 400 clamp(38px, 7vw, 64px) / 1.08 var(--font-display);
		letter-spacing: -0.02em;
	}
	p {
		margin: 0;
	}
	.line {
		font-size: clamp(18px, 2.6vw, 24px);
		font-weight: 600;
	}
	.close {
		position: absolute;
		top: 12px;
		right: 12px;
		width: 44px;
		height: 44px;
		border: 0;
		border-radius: 50%;
		background: rgb(12 28 46 / 0.6);
		color: #fff;
		font-size: 18px;
		cursor: pointer;
	}
	.day {
		padding: 16px 26px 18px;
	}
	.told {
		font-weight: 600;
	}
	.band {
		position: relative;
		height: 44px;
	}
	.band::before,
	.good {
		content: '';
		position: absolute;
		top: 20px;
		height: 4px;
		border-radius: 2px;
	}
	.band::before {
		inset-inline: 0;
		background: rgb(255 255 255 / 0.35);
	}
	.good {
		top: 17px;
		height: 10px;
		border-radius: 5px;
		background: #ffd98a;
	}
	input {
		position: absolute;
		inset: 0 auto 0 0;
		height: 44px;
		margin: 0;
		appearance: none;
		background: none;
		cursor: pointer;
	}
	input::-webkit-slider-thumb {
		appearance: none;
		width: 24px;
		height: 24px;
		border: 3px solid #12243a;
		border-radius: 50%;
		background: #fff;
	}
	input::-moz-range-thumb {
		width: 20px;
		height: 20px;
		border: 3px solid #12243a;
		border-radius: 50%;
		background: #fff;
	}
	input:focus-visible {
		outline: none;
	}
	input:focus-visible::-webkit-slider-thumb {
		outline: 3px solid #fff;
		outline-offset: 2px;
	}
	input:focus-visible::-moz-range-thumb {
		outline: 3px solid #fff;
		outline-offset: 2px;
	}
	.ends {
		display: flex;
		justify-content: space-between;
		font-size: 14px;
		font-weight: 600;
	}
	.foot {
		margin-top: 10px;
		font-size: 13px;
		color: #c4d0dc;
	}
	.foot a {
		color: #fff;
	}
	@media (max-width: 600px) {
		dialog {
			width: 100vw;
			border-radius: 18px;
		}
		.picture {
			aspect-ratio: 4 / 5;
			max-height: 68dvh;
			width: 100%;
		}
		.answer {
			padding: 18px 64px 48px 18px;
		}
		.day {
			padding: 14px 18px 16px;
		}
	}
	@media (prefers-reduced-motion: reduce) {
		canvas.shown {
			transition: none;
		}
	}
</style>
