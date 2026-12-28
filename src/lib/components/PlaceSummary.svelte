<script lang="ts">
	// A place on a screen and a half: its rows in three groups ($lib/placeRows), each a title and a short answer, and the card
	// that says the whole of it when the row is opened. A native `<details>`: the keyboard and a screen reader know it. A card is
	// made when its row opens, not before: the charts and the tables of the closed ones cost nothing, and what only they draw (the
	// measured wind, the sea) is asked then. Without a place (`state` null) it keeps the room of the rows, for the first paint.
	import { tick, untrack, type Component } from 'svelte';
	import LazyNote from '#lib/components/LazyNote.svelte';
	import LevelPill from '#lib/components/LevelPill.svelte';
	import type PlaceCard from '#lib/components/PlaceCard.svelte';
	import { auroraReads } from '#lib/auroraRead.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import type { LazyComponent } from '#lib/lazy.svelte.js';
	import { placeRows, type AuroraState, type PlaceRow, type RowId } from '#lib/placeRows.js';
	import type { PlaceState } from '#lib/placeState.svelte.js';
	import { auroraTonight } from '#lib/sky.js';

	let {
		lang,
		state: s,
		card,
		opened
	}: {
		lang: Lang;
		state: PlaceState | null;
		/** The code of the cards, loaded with the place's data. */
		card: LazyComponent<typeof PlaceCard>;
		/** The row asked by the address (`?open=`), open and in view from the start. */
		opened?: string | null;
	} = $props();
	const tr = $derived(translator(lang));
	const Card = $derived(card.current as Component<Record<string, unknown>> | null);

	// The aurora of the cell, for the row of the sky; its card finds this very reading ($lib/auroraRead).
	let aurora = $state<AuroraState>(null);
	let auroraKey: string | null = null;
	$effect(() => {
		const at = s?.cell;
		if (!s || !at) return;
		const key = `${at.lat},${at.lon}`;
		untrack(() => {
			if (auroraKey === key) return;
			auroraKey = key;
			aurora = { status: 'loading' };
			void auroraReads.read(at).then((read) => {
				if (auroraKey === key) aurora = read;
			});
		});
	});
	// Credited where it is shown, and as long as it is.
	$effect(() => {
		if (!s) return;
		const read = aurora?.status === 'ok' ? aurora.value : null;
		s.skyCredit = (auroraTonight(read, s.now) && read?.attribution) || null;
	});

	const groups = $derived(s ? placeRows(s, aurora) : []);
	/** The rows kept open, by name: another place chosen keeps them, to compare the two. */
	let open = $state<Partial<Record<RowId, boolean>>>({});
	// The row the address asks for is opened once, when it has its answer; closed since, it stays closed.
	let asked = untrack(() => opened ?? null);
	$effect(() => {
		const row = asked && groups.flatMap((g) => g.rows).find((r) => r.id === asked);
		if (!row || !row.opens) return;
		asked = null;
		toggled(row.id, true);
		void tick().then(() =>
			document.querySelector(`details[data-row="${row.id}"]`)?.scrollIntoView({ block: 'start' })
		);
	});

	function toggled(id: RowId, now: boolean) {
		if ((open[id] ?? false) === now) return;
		open[id] = now;
		// The conditions at sea are asked on a touch: opening the row is that touch, and asks again a reading that failed.
		if (now && id === 'sea') void s?.askSea();
	}
	/**
	 * A row is opened by the touch itself, not by the `toggle` event the browser sends a moment later: a reading that arrived in
	 * between drew the rows again, still closed, and the touch was lost.
	 */
	function touched(event: MouseEvent, id: RowId) {
		event.preventDefault();
		toggled(id, !open[id]);
	}
	/** The rows of a place in France while it loads. */
	const ROOM = [5, 2, 2];
</script>

{#snippet head(row: PlaceRow)}
	<h3>{row.title}</h3>
	{#if row.tone === 'pending'}
		<span class="answer"
			><span class="bone" aria-hidden="true"></span><span class="visually-hidden">{tr('row.loading')}</span
			></span
		>
	{:else}
		<span class="answer {row.tone ?? ''}">
			{#if row.pill !== undefined}<LevelPill {lang} level={row.pill} />{/if}
			{#if row.dot}<span class="dot" style:background={row.dot} aria-hidden="true"></span>{/if}
			{#if row.text}<span>{row.text}</span>{/if}
		</span>
	{/if}
	{#if row.note}<span class="aside">{row.note}</span>{/if}
{/snippet}

{#if s}
	{#each groups as g (g.group)}
		<section class="card group" aria-labelledby="group-{g.group}">
			<h2 id="group-{g.group}">{g.title}</h2>
			{#each g.rows as row (row.id)}
				{#if row.opens}
					<details
						data-row={row.id}
						open={open[row.id] ?? false}
						ontoggle={(e) => toggled(row.id, e.currentTarget.open)}
					>
						<summary class="row" onclick={(e) => touched(e, row.id)}
							>{@render head(row)}<span class="chevron" aria-hidden="true">›</span></summary
						>
						{#if open[row.id]}
							<div class="detail">
								{#if Card}<Card state={s} name={row.card} topic={row.topic} flat />{:else}<LazyNote
										code={card}
										{lang}
									/>{/if}
							</div>
						{/if}
					</details>
				{:else}
					<div
						class="row still"
						data-row={row.id}
						data-testid={row.tone === 'pending' ? 'card-skeleton' : undefined}
					>
						{@render head(row)}
					</div>
				{/if}
			{/each}
		</section>
	{/each}
{:else}
	{#each ROOM as rows, i (i)}
		<div class="card group" aria-hidden="true">
			<p class="bone heading"></p>
			{#each { length: rows } as _, j (j)}
				<div class="row still"><span class="bone name"></span><span class="bone"></span></div>
			{/each}
		</div>
	{/each}
{/if}

<style>
	.group {
		padding: 14px 16px 6px;
		border-radius: 12px;
		min-width: 0;
	}
	.group h2 {
		font-family: var(--font-body);
		font-size: 12.5px;
		font-weight: 600;
		line-height: 18px;
		letter-spacing: 0.06em;
		text-transform: uppercase;
		color: var(--muted);
		margin-bottom: 8px;
	}
	details,
	.still {
		border-top: 1px solid var(--line);
	}
	.row {
		display: grid;
		grid-template-columns: auto minmax(0, 1fr) 10px;
		column-gap: 12px;
		align-items: center;
		min-height: 48px;
		padding: 8px 0;
	}
	summary.row {
		cursor: pointer;
		list-style: none;
		/* The whole width of the group answers the finger. */
		margin: 0 -16px;
		padding: 8px 16px;
	}
	summary.row::-webkit-details-marker {
		display: none;
	}
	summary.row:focus-visible {
		outline-offset: -2px;
		border-radius: 8px;
	}
	@media (hover: hover) {
		summary.row:hover {
			background: color-mix(in srgb, var(--ink) 5%, transparent);
		}
	}
	h3 {
		font-family: var(--font-body);
		font-size: 15.5px;
		font-weight: 600;
		line-height: 1.3;
	}
	.answer {
		display: flex;
		flex-wrap: wrap;
		gap: 4px 8px;
		align-items: center;
		justify-content: flex-end;
		text-align: right;
		line-height: 1.3;
		font-variant-numeric: tabular-nums;
		overflow-wrap: anywhere;
	}
	/* The mark and its few words stay on one line: beside a long title, the title wraps. */
	.row:has(.answer.failed) {
		grid-template-columns: minmax(0, 1fr) auto 10px;
	}
	.answer.calm {
		color: var(--muted);
	}
	.answer.failed {
		flex-wrap: nowrap;
		white-space: nowrap;
		font-weight: 600;
	}
	.answer.failed::before {
		content: '!';
		flex: none;
		width: 18px;
		height: 18px;
		border: 1.5px solid currentColor;
		border-radius: 50%;
		font-size: 12px;
		line-height: 15px;
		text-align: center;
	}
	.dot {
		flex: none;
		width: 10px;
		height: 10px;
		border-radius: 50%;
	}
	.aside {
		grid-column: 1 / 3;
		grid-row: 2;
		font-size: 13px;
		color: var(--muted);
	}
	.chevron {
		grid-column: 3;
		grid-row: 1;
		color: var(--accent);
		font-size: 20px;
		line-height: 1;
		transition: transform 0.15s;
	}
	details[open] > summary .chevron {
		transform: rotate(90deg);
	}
	@media (prefers-reduced-motion: reduce) {
		.chevron {
			transition: none;
		}
	}
	.detail {
		padding: 6px 0 16px;
		min-width: 0;
	}
	.detail :global(.btn) {
		min-height: 44px;
	}
	/* The long labels of the river leave its figures on one line. */
	[data-row='river'] .detail :global(.facts) {
		grid-template-columns: minmax(0, auto) minmax(max-content, 1fr);
	}
	.bone {
		display: inline-block;
		justify-self: end;
		width: 72px;
		height: 14px;
		border-radius: 4px;
		background: var(--line);
	}
	.bone.name {
		justify-self: start;
		width: 130px;
	}
	.bone.heading {
		display: block;
		width: 120px;
		margin: 2px 0 10px;
	}
</style>
