<script lang="ts">
	// The tide of a position, with its credit ($lib/tideAt). Nothing is shown where the tide model has no point near (inland):
	// the tide is not a thing to report missing there. The position given is already rounded by the page.
	import { untrack } from 'svelte';
	import Credits from '#lib/components/Credits.svelte';
	import TideCurve from '#lib/components/TideCurve.svelte';
	import { translator, type Lang } from '#lib/i18n.js';
	import { TideAt, type GivenTide } from '#lib/tideAt.svelte.js';
	import type { TideCurve as Curve } from '#lib/tides.js';

	let {
		lang,
		at,
		heading = 'h2',
		given = undefined,
		curve = $bindable(null)
	}: {
		lang: Lang;
		at: { lat: number; lon: number } | null;
		heading?: 'h2' | 'h3';
		/** The tide of `at` when the page's server read it: it is then in the page itself, and the browser does not ask for it. */
		given?: GivenTide;
		/** The curve once loaded, for a page that says where it comes from outside the section (null until then). */
		curve?: Curve | null;
	} = $props();
	const tr = $derived(translator(lang));

	const tide = new TideAt();
	// Before any effect, so that the server writes the tide it was given.
	untrack(() => {
		if (given) tide.follow(at, given);
	});
	$effect(() => {
		const place = at;
		const known = given;
		untrack(() => tide.follow(place, known));
	});
	$effect(() => {
		curve = tide.value;
	});
	// The reading of "now" grows old: the curve is asked again (the clock moves every minute).
	$effect(() => {
		const now = tide.now;
		untrack(() => tide.refreshIfOld(now));
	});
</script>

{#if at && tide.state && !tide.none}
	<section class="block tides">
		<svelte:element this={heading}>{tr('tide.title')}</svelte:element>
		{#if tide.value}
			<TideCurve {lang} curve={tide.value} now={tide.now} />
			<Credits {lang} credits={[tide.value.attribution]} />
		{:else if tide.state.status === 'error'}
			<p class="note">{tr('tide.failed')}</p>
		{:else}
			<p class="muted">{tr('tide.loading')}</p>
		{/if}
	</section>
{/if}

<style>
	.tides {
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.note {
		background: var(--figure-soft);
		border-radius: var(--radius);
		padding: 8px 10px;
		font-size: 14px;
	}
</style>
