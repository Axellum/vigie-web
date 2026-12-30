<script lang="ts">
	// The mountain of a ski area, drawn as its village sees it at the hour chosen: the real relief, the snow down to the altitude
	// the model gives, the sky of the forecast. What the drawing cannot know is said in words beside it: an unknown snow is not
	// drawn. An area nobody drew has a made-up mountain, called an illustration.
	import { onMount, type ComponentProps } from 'svelte';
	import SceneBoard from '#lib/components/SceneBoard.svelte';
	import { currentStands } from '#lib/dayPage.js';
	import { translator } from '#lib/i18n.js';
	import { mountainFall, type MountainEnds, type RadarNow } from '#lib/mountainEnds.js';
	import { snowOnKind, type MountainOfKind } from '#lib/scene/mountainKinds.js';
	import type { MountainAsk } from '#lib/scene/mountainStage.js';
	import { snowDrawn, subjectOf, type SceneOf } from '#lib/scene/scenes.js';
	import type { SnowLevel } from '#lib/snowMeasures.js';
	import type { SkiAreaSummary } from '#lib/types.js';

	let {
		scene,
		area,
		below,
		model,
		failed = $bindable(false),
		...board
	}: {
		scene: SceneOf | MountainOfKind;
		area: SkiAreaSummary;
		/** The levels of the snow model from the village up, where the page asked for them. */
		below: SnowLevel[] | null;
		/** The date the snow model stopped at, in words; null while it runs: the cross-section gives the date of the day. */
		model: string | null;
		/** The browser cannot draw it: the block leaves the page. */
		failed?: boolean;
	} & Pick<
		ComponentProps<typeof SceneBoard<MountainAsk>>,
		'lang' | 'w' | 'waiting' | 'now' | 'f' | 'P' | 'where' | 'dayNote' | 'first'
	> = $props();
	const tr = $derived(translator(board.lang));

	/**
	 * The weather at the top and at the foot of the area, read once the page is there, for a real mountain alone. Until it comes, and
	 * if it does not, the drawing and its words are those of the one altitude the page reads.
	 */
	let ends = $state.raw<MountainEnds | null>(null);
	onMount(() => {
		if ('kind' in scene) return;
		const controller = new AbortController();
		fetch(`/data/mountain-ends.json?area=${encodeURIComponent(area.id)}`, { signal: controller.signal })
			.then(async (r) => {
				const read = r.ok ? ((await r.json()) as MountainEnds & { stale: boolean }) : null;
				if (read && !read.stale) ends = read;
			})
			.catch(() => {});
		return () => controller.abort();
	});

	/**
	 * What the radar measured, for the hour under way (`hour`: its start). It holds as long as the weather code it set, and not the 20
	 * minutes of its image: on a page left open, the amounts of the forecast would then contradict that code again.
	 */
	const radarOf = (hour: number): RadarNow | null => {
		const { w, now } = board,
			rain = w?.rain;
		if (now < hour || now >= hour + 3600 || !w || !currentStands(w, now)) return null;
		return rain?.wetNowSource === 'radar' && typeof rain.wetNow === 'boolean'
			? { wet: rain.wetNow, mmH: rain.radarMmH ?? 0 }
			: null;
	};

	const metres = (v: number) => board.f.unit(v, 'm', 0);
	const snow = $derived(snowDrawn(area, below));
	/** The runs go with the snow, and their credit with them. */
	const runs = $derived('runs' in scene && scene.runs && typeof snow === 'object');
	/** Where the snow starts on the drawing: at its real altitude on a real mountain. */
	const drawnFromM = $derived(
		typeof snow !== 'object' ? null : 'kind' in scene ? snowOnKind(scene.kind, area, snow.fromM) : snow.fromM
	);
	const snowLine = $derived(
		snow === 'unknown' || snow === 'uncovered'
			? tr(`mountain.scene.${snow === 'unknown' ? 'snowUnknown' : 'snowUncovered'}`)
			: [
					snow === 'none'
						? tr('mountain.scene.snowNone')
						: tr(`mountain.scene.${snow.unknownBelow ? 'snowFoot' : 'snowFrom'}`, { m: metres(snow.fromM) }),
					model
				]
					.filter((x) => x != null)
					.join(' · ')
	);
</script>

<SceneBoard
	{...board}
	bind:failed
	id="mountain-scene"
	subject={'kind' in scene ? tr('mountain.scene.any') : subjectOf(board.lang, scene)}
	play={async (canvas, still, on) =>
		(await import('#lib/scene/mountainStage.js')).playMountain(canvas, scene, still, on)}
	fallOf={(hour, code) =>
		mountainFall(
			board.lang,
			ends,
			hour,
			code,
			'kind' in scene ? null : scene.village.altitudeM,
			radarOf(hour)
		)}
	askOf={(at): MountainAsk => ({ ...at, snowFromM: drawnFromM })}
	line={snowLine}
>
	{#snippet credit()}
		{tr('kind' in scene ? 'mountain.scene.madeUp' : 'mountain.scene.by')}{#if runs}{' · '}<a
				href="https://www.openstreetmap.org/copyright"
				rel="noopener">{tr('mountain.scene.osm')}</a
			>{/if}
	{/snippet}
</SceneBoard>
