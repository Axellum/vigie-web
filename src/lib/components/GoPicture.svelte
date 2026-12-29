<script lang="ts">
	// The picture of a beach in "Shall I go or not?": the beach drawn once, still, at the hour and under the weather of the answer. The
	// code that draws and the land of the beach come once the page is quiet, and nothing is kept running nor in memory once it is
	// painted. Where nothing can be drawn, and for a reader who saves data, the picture is one of the two of the site.
	import type { BeachOf } from '#lib/scene/beaches.js';
	import type { BeachOfKind } from '#lib/scene/beachKinds.js';
	import type { HourAsk } from '#lib/scene/player.js';
	import { canShow } from '#lib/scene/canShow.js';
	import { onMount, untrack } from 'svelte';

	interface Props {
		/** The picture without a drawing. */
		src: string;
		/** The beach to draw: undefined while it is looked for, null where there is none. */
		scene: BeachOf | BeachOfKind | null | undefined;
		ask: HourAsk | null;
	}
	let { src, scene, ask }: Props = $props();

	let canvas = $state<HTMLCanvasElement>();
	/** The scene on the canvas: another beach never keeps the drawing of the one before. */
	let shown = $state<string | null>(null);
	let failed = $state(false);
	onMount(() => {
		const { connection } = navigator as { connection?: { saveData?: boolean } };
		failed = !canShow() || connection?.saveData === true;
	});
	const sceneKey = $derived(scene ? JSON.stringify(scene) : null);
	const askKey = $derived(ask ? JSON.stringify(ask) : null);
	const plain = $derived(failed || scene === null);

	/** The drawing is painted this much larger than the picture, then reduced: at its size the clouds would show their grain. */
	const FINER = 2;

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
			context.drawImage(from, 0, 0, picture.width, picture.height);
			shown = key;
		};
		const draw = async () => {
			try {
				const { playBeach } = await import('#lib/scene/beachStage.js');
				if (gone) return;
				const on = document.createElement('canvas');
				on.className = 'easel';
				on.style.cssText = `width:${FINER * picture.clientWidth}px;height:${FINER * picture.clientHeight}px`;
				picture.after(on);
				easel = on;
				const player = await playBeach(
					on,
					untrack(() => scene)!,
					true,
					{
						painted: () => {
							keep(on);
							end();
						},
						failed: () => {
							failed = true;
							end();
						}
					}
				);
				close = () => player.close();
				if (gone) return end();
				player.show({ ...untrack(() => ask)!, waveM: null, periodS: null });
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
