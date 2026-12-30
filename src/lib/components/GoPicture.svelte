<script lang="ts">
	// The picture of a beach or of a mountain in "Shall I go or not?": the place drawn once, still, at the hour and under the weather of the answer. The
	// code that draws and the land of the place come once the page is quiet, and nothing is kept running nor in memory once it is
	// painted. Where nothing can be drawn, and for a reader who saves data, the picture is one of the two of the site.
	import type { BeachOf } from '#lib/scene/beaches.js';
	import type { BeachOfKind } from '#lib/scene/beachKinds.js';
	import type { MountainOfKind } from '#lib/scene/mountainKinds.js';
	import type { MountainAsk } from '#lib/scene/mountainStage.js';
	import type { HourAsk } from '#lib/scene/player.js';
	import type { SceneOf } from '#lib/scene/scenes.js';
	import { canShow } from '#lib/scene/canShow.js';
	import { onMount, untrack } from 'svelte';

	interface Props {
		/** The picture without a drawing. */
		src: string;
		/** The beach to draw: undefined while it is looked for, null where there is none. */
		scene?: BeachOf | BeachOfKind | null;
		/** The mountain to draw, in the place of a beach; the same when it is not known, or not there. */
		mountain?: SceneOf | MountainOfKind | null;
		/** That of a mountain says where its snow starts. */
		ask: HourAsk | MountainAsk | null;
	}
	let { src, scene, mountain, ask }: Props = $props();
	const drawn = $derived(mountain ?? scene);

	let canvas = $state<HTMLCanvasElement>();
	/** The scene on the canvas: another beach never keeps the drawing of the one before. */
	let shown = $state<string | null>(null);
	let failed = $state(false);
	onMount(() => {
		const { connection } = navigator as { connection?: { saveData?: boolean } };
		failed = !canShow() || connection?.saveData === true;
	});
	const sceneKey = $derived(drawn ? JSON.stringify(drawn) : null);
	const askKey = $derived(ask ? JSON.stringify(ask) : null);
	const plain = $derived(failed || drawn === null || (drawn === undefined && mountain === null));

	/** The drawing is painted this much larger than the picture, then reduced: at its size the clouds would show their grain. */
	const FINER = 2;
	/** A mountain is drawn no wider than on its page for its height: past it its land would end inside the picture. */
	const WIDEST = 7 / 4;

	$effect(() => {
		if (!canvas || !sceneKey || !askKey) return;
		const picture = canvas,
			key = sceneKey;
		let gone = false;
		let close: (() => void) | null = null;
		let easel: HTMLCanvasElement | null = null;
		const end = () => {
			close?.();
			close = null;
			easel?.remove();
			easel = null;
		};
		const keep = (from: HTMLCanvasElement) => {
			const ratio = window.devicePixelRatio || 1;
			picture.width = Math.round(picture.clientWidth * ratio);
			picture.height = Math.round(picture.clientHeight * ratio);
			const context = picture.getContext('2d')!;
			context.imageSmoothingQuality = 'high';
			// Drawn higher than the picture, it is cut above and below, its proportions kept.
			const high = (from.width * picture.height) / picture.width;
			const top = Math.max(0, (from.height - high) / 2);
			context.drawImage(from, 0, top, from.width, from.height - 2 * top, 0, 0, picture.width, picture.height);
			shown = key;
		};
		const draw = async () => {
			try {
				const [peak, shore] = untrack(() => [mountain, scene]);
				const stage = peak
					? await import('#lib/scene/mountainStage.js')
					: await import('#lib/scene/beachStage.js');
				if (gone) return;
				const on = document.createElement('canvas');
				on.className = 'easel';
				const { clientWidth: wide, clientHeight } = picture;
				const high = peak ? Math.max(clientHeight, wide / WIDEST) : clientHeight;
				on.style.cssText = `width:${FINER * wide}px;height:${FINER * high}px`;
				picture.after(on);
				easel = on;
				const told = {
					painted: () => {
						keep(on);
						end();
					},
					failed: () => {
						failed = true;
						end();
					}
				};
				const hour = untrack(() => ask)!;
				if ('playMountain' in stage) {
					const player = await stage.playMountain(on, peak!, true, told);
					close = () => player.close();
					if (gone) return end();
					player.show({ snowFromM: null, ...hour });
				} else {
					const player = await stage.playBeach(on, shore!, true, told);
					close = () => player.close();
					if (gone) return end();
					player.show({ ...hour, waveM: null, periodS: null });
				}
			} catch {
				failed = !gone;
			}
		};
		const quiet = window.requestIdleCallback?.(draw, { timeout: 2000 });
		const timer = quiet === undefined ? setTimeout(draw, 200) : undefined;
		return () => {
			gone = true;
			if (quiet !== undefined) cancelIdleCallback(quiet);
			clearTimeout(timer);
			end();
		};
	});
</script>

<span class="picture">
	{#if plain}
		<img {src} alt="" width="480" height="400" />
	{:else}
		<canvas bind:this={canvas} class:shown={shown !== null && shown === sceneKey}></canvas>
	{/if}
</span>

<style>
	.picture {
		position: relative;
		display: block;
		overflow: hidden;
		background: linear-gradient(#5d87a6, #cfdbe0 62%, #c9bc9d);
	}
	/* The picture follows the height of the words, it never sets it. */
	img,
	canvas {
		position: absolute;
		inset: 0;
		width: 100%;
		height: 100%;
		object-fit: cover;
	}
	canvas {
		opacity: 0;
	}
	.picture :global(.easel) {
		position: absolute;
		top: 0;
		left: 0;
		visibility: hidden;
	}
	canvas.shown {
		opacity: 1;
		transition: opacity 0.4s;
	}
	@media (prefers-reduced-motion: reduce) {
		canvas.shown {
			transition: none;
		}
	}
</style>
