<script lang="ts">
	// "Shall I go or not?", the short block of the home page: a drawing, the place, the answer in two or three words. A beach and a
	// mountain are drawn by the site's drawing engine (`GoPicture`); the road has still pictures.
	import beachClear from '#lib/assets/go/beach-clear.webp';
	import beachRain from '#lib/assets/go/beach-rain.webp';
	import mountainClear from '#lib/assets/go/mountain-clear.webp';
	import mountainGrey from '#lib/assets/go/mountain-grey.webp';
	import roadClear from '#lib/assets/go/road-clear.webp';
	import roadNight from '#lib/assets/go/road-night.webp';
	import roadNightRain from '#lib/assets/go/road-night-rain.webp';
	import roadRain from '#lib/assets/go/road-rain.webp';
	import GoPicture from '#lib/components/GoPicture.svelte';
	import type { GoAnswer } from '#lib/goOrNot.js';
	import { goWords } from '#lib/goOrNotWords.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import type { BeachOf } from '#lib/scene/beaches.js';
	import type { BeachOfKind } from '#lib/scene/beachKinds.js';
	import type { MountainOfKind } from '#lib/scene/mountainKinds.js';
	import type { MountainAsk } from '#lib/scene/mountainStage.js';
	import type { HourAsk } from '#lib/scene/player.js';
	import type { SceneOf } from '#lib/scene/scenes.js';

	interface Props {
		lang: Lang;
		activity: 'beach' | 'mountain' | 'trip';
		/** The place or the trip. */
		name: string;
		/** Null while it is being read: the block holds its room. */
		answer: GoAnswer | null;
		tomorrow?: boolean;
		night?: boolean;
		href: string;
		hour: (t: number) => string;
		/** The beach to draw, and the hour it is drawn at (see `GoPicture`). */
		scene?: BeachOf | BeachOfKind | null;
		mountain?: SceneOf | MountainOfKind | null;
		ask?: HourAsk | MountainAsk | null;
		/** Opens the large landscape in place of the page of the link, where the place has one. */
		onopen?: () => void;
	}
	let {
		lang,
		activity,
		name,
		answer: a,
		tomorrow = false,
		night = false,
		href,
		hour,
		scene,
		mountain,
		ask = null,
		onopen
	}: Props = $props();
	const tr = $derived(translator(lang));

	const clear = $derived(a?.kind === 'yes' || a?.kind === 'dry');
	const picture = $derived(
		activity === 'beach'
			? clear
				? beachClear
				: beachRain
			: activity === 'mountain'
				? clear
					? mountainClear
					: mountainGrey
				: night
					? clear
						? roadNight
						: roadNightRain
					: clear
						? roadClear
						: roadRain
	);
	const words = $derived(a && goWords(lang, a, hour));
</script>

<!-- A click asking for a new tab keeps the link. -->
<a
	class="go"
	{href}
	aria-haspopup={onopen ? 'dialog' : undefined}
	onclick={(e) => {
		if (!onopen || e.ctrlKey || e.metaKey || e.shiftKey || e.button) return;
		e.preventDefault();
		onopen();
	}}
	data-testid="go-{activity}"
	data-answer={a?.kind}
	aria-busy={!a}
>
	{#if activity !== 'trip'}<GoPicture src={picture} {scene} {mountain} {ask} />
	{:else}<img src={picture} alt="" width="480" height="400" />{/if}
	<span class="words">
		<small
			>{name}{#if tomorrow}{' · '}{tr('go.tomorrow')}{/if}</small
		>
		{#if words}
			<b>{words.head}</b>
			{#if words.line}<em>{words.line}</em>{/if}
			{#if words.more}<span class="more">{words.more}</span>{/if}
		{/if}
	</span>
</a>

<style>
	.go {
		flex: 1 1 320px;
		min-width: 0;
		display: grid;
		grid-template-columns: minmax(104px, 33%) minmax(0, 1fr);
		min-height: 128px;
		overflow: hidden;
		border: 1px solid var(--line);
		border-radius: 18px;
		background: var(--surface);
		color: var(--ink);
		text-decoration: none;
	}
	img {
		width: 100%;
		height: 100%;
		/* The picture follows the height of the words, it never sets it. */
		min-height: 0;
		position: relative;
		object-fit: cover;
		contain: size;
	}
	.words {
		align-self: center;
		padding: 12px 18px;
		display: flex;
		flex-direction: column;
		min-width: 0;
	}
	small {
		font-size: 14px;
		font-weight: 600;
		color: var(--muted);
		text-wrap: balance;
	}
	b {
		font: 400 30px/1.15 var(--font-display);
		letter-spacing: -0.02em;
	}
	em {
		font-style: normal;
		font-weight: 600;
		font-size: 17px;
		line-height: 1.3;
	}
	.more {
		font-size: 14px;
		color: var(--muted);
	}
</style>
