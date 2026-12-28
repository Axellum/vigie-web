<script lang="ts" module>
	import type { Verdict } from '#lib/activities.js';

	export interface GroupRow {
		id: string;
		name: string;
		/** The figures of the row, in a few words. */
		text?: string | null;
		/** The verdict of the row; undefined where rows have none. */
		verdict?: Verdict | null;
		/** A place the visitor keeps: what a screen reader says in place of its name, for the star. */
		kept?: string;
	}
</script>

<script lang="ts">
	// The card of a pill that stands for several places: the beaches of a town, one row each, the best first. A row opens its place.
	// Made of rows and nothing of the sea, so that other pills that stand for several places open the same card. Beside the map on a
	// computer, a sheet at the bottom of the screen on a phone, in the slot of the card of a spot.
	import type { Lang } from '#lib/i18n.js';
	import VerdictChip from '#lib/sea/VerdictChip.svelte';

	let {
		lang,
		kind,
		title,
		rows,
		more = null,
		closeLabel,
		onpick,
		onclose
	}: {
		lang: Lang;
		/** What the rows are and how many (« 4 plages »). */
		kind: string;
		title: string;
		rows: readonly GroupRow[];
		/** The page that says more of them all. */
		more?: { href: string; text: string } | null;
		closeLabel: string;
		onpick: (id: string) => void;
		onclose: () => void;
	} = $props();
</script>

<section class="bubble" aria-labelledby="group-card-title" data-testid="group-card">
	<header class="head">
		<div>
			<p class="kind">{kind}</p>
			<h2 id="group-card-title">{title}</h2>
		</div>
		<button type="button" class="close" aria-label={closeLabel} onclick={onclose}>
			<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 4l8 8M12 4l-8 8" /></svg>
		</button>
	</header>
	<div class="body">
		<ul>
			{#each rows as row (row.id)}
				<li>
					<button type="button" class="row" data-row={row.id} onclick={() => onpick(row.id)}>
						<span class="name">
							{#if row.kept}
								<span class="visually-hidden">{row.kept}</span>
								<strong aria-hidden="true">
									<svg class="star" viewBox="0 0 16 16">
										<path d="M8 1.8l1.9 4 4.4.5-3.3 3 .9 4.3L8 11.4l-3.9 2.2.9-4.3-3.3-3 4.4-.5z" />
									</svg>{row.name}
								</strong>
							{:else}
								<strong>{row.name}</strong>
							{/if}
							{#if row.text}<span class="muted small">{row.text}</span>{/if}
						</span>
						{#if row.verdict !== undefined}<VerdictChip {lang} verdict={row.verdict} />{/if}
						<svg class="go" viewBox="0 0 16 16" aria-hidden="true"><path d="M6 3l5 5-5 5" /></svg>
					</button>
				</li>
			{/each}
		</ul>
		{#if more}<a class="more" href={more.href}>{more.text}</a>{/if}
	</div>
</section>

<style>
	/* The chrome of the card of a spot (`SpotBubble.svelte`). */
	.bubble {
		display: flex;
		flex-direction: column;
		min-height: 0;
		max-height: 100%;
		background: var(--island-bg-strong, var(--surface));
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		color: var(--ink);
		border: 1px solid var(--island-border-outer, var(--line));
		border-radius: var(--island-radius, 14px);
		box-shadow: var(--island-shadow, 0 10px 30px rgba(0, 0, 0, 0.25));
		overflow: hidden;
	}
	.head {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 10px;
		padding: 14px 14px 8px 16px;
	}
	.kind {
		margin: 0 0 2px;
		color: var(--muted);
		font-size: 12px;
		font-weight: 700;
		letter-spacing: 0.06em;
		text-transform: uppercase;
	}
	.head h2 {
		margin: 0;
		font-size: 20px;
		line-height: 1.2;
	}
	.close {
		flex: none;
		width: 36px;
		height: 36px;
		display: grid;
		place-items: center;
		border: 1px solid var(--line);
		border-radius: 50%;
		background: var(--surface);
		color: var(--ink);
		cursor: pointer;
	}
	.close:hover {
		border-color: var(--accent);
	}
	.close svg,
	.go {
		width: 14px;
		height: 14px;
		fill: none;
		stroke: currentColor;
		stroke-width: 2;
		stroke-linecap: round;
		stroke-linejoin: round;
	}
	.body {
		flex: 1 1 auto;
		min-height: 0;
		overflow-y: auto;
		overscroll-behavior: contain;
		padding: 4px 16px 14px;
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	ul {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.row {
		width: 100%;
		min-height: 48px;
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 8px 10px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: none;
		color: inherit;
		font: inherit;
		text-align: left;
		cursor: pointer;
	}
	.row:hover {
		border-color: var(--accent);
	}
	.name {
		flex: 1;
		display: flex;
		flex-direction: column;
		gap: 2px;
		min-width: 0;
	}
	.star {
		width: 14px;
		height: 14px;
		margin-right: 5px;
		fill: var(--accent);
		vertical-align: -1px;
	}
	.go {
		flex: none;
		color: var(--muted);
	}
	.more {
		font-weight: 600;
	}
</style>
