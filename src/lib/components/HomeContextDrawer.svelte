<script lang="ts">
	import type { Snippet } from 'svelte';
	import Time from '#lib/components/Time.svelte';
	import { familyLabel, type Family } from '#lib/events.js';
	import {
		isFiltered,
		KINDS,
		NO_FILTER,
		PERIODS,
		PROFILE_FILTERS,
		profileOf,
		type EventFilter
	} from '#lib/filters.js';
	import type { AccountPlace, FollowedPlace } from '#lib/followed.js';
	import { translator, type Key, type Lang } from '#lib/i18n.js';
	import { LEVELS } from '#lib/levels.js';
	import { placeHash } from '#lib/near.js';
	import type { PlaceStatus } from '#lib/placeStatus.js';
	import { PROFILES } from '#lib/profiles.js';
	import type { Level } from '#lib/types.js';
	import type { SvelteSet } from 'svelte/reactivity';

	export interface FollowedCardEntry {
		p: FollowedPlace | AccountPlace;
		status: PlaceStatus;
		line: string;
	}

	let {
		lang,
		drawerOpen = true,
		hideOnMobile = false,
		ontoggledrawer,
		followed = [],
		accounts = false,
		signedIn = false,
		hasSelection = false,
		selection,
		alertSummary = { RED: 0, ORANGE: 0, YELLOW: 0 },
		worldScale = true,
		worldLoaded = false,
		worldStatus = 'ok',
		said = [],
		generated = null,
		missingSourcesText = null,
		listedCount = 0,
		filter,
		families = [],
		levels,
		levelCounts = {},
		onsetfilter,
		ontogglefamily,
		ontogglelevel,
		alertsList
	}: {
		lang: Lang;
		drawerOpen?: boolean;
		hideOnMobile?: boolean;
		ontoggledrawer: () => void;
		followed?: FollowedCardEntry[];
		accounts?: boolean;
		signedIn?: boolean;
		hasSelection?: boolean;
		selection?: Snippet;
		alertSummary?: { RED: number; ORANGE: number; YELLOW: number };
		worldScale?: boolean;
		worldLoaded?: boolean;
		worldStatus?: 'ok' | 'loading' | 'failed';
		said?: string[];
		generated?: number | null;
		missingSourcesText?: string | null;
		listedCount?: number;
		filter: EventFilter;
		families?: { f: Family; n: number }[];
		levels: SvelteSet<Level | 'NONE'>;
		levelCounts?: Record<string, number>;
		onsetfilter: (next: EventFilter) => void;
		ontogglefamily: (f: Family) => void;
		ontogglelevel: (level: Level) => void;
		alertsList?: Snippet;
	} = $props();

	const tr = $derived(translator(lang));

	const shownFollowed = $derived(followed.slice(0, 10));
	const totalSummary = $derived(alertSummary.RED + alertSummary.ORANGE + alertSummary.YELLOW);

	const cardClass = (s: PlaceStatus) =>
		s.kind === 'here' || s.kind === 'country'
			? `sev-${s.level ?? 'NONE'}`
			: s.kind === 'none' || s.kind === 'nosource'
				? s.kind
				: 'sev-NONE';
</script>

<aside
	class="context-drawer"
	class:open={drawerOpen}
	class:hide-mobile={hideOnMobile}
	data-testid="context-drawer"
	aria-label={tr('list.title')}
>
	<div class="drawer-bar">
		<button
			type="button"
			class="drawer-toggle"
			data-testid="context-drawer-toggle"
			aria-expanded={drawerOpen}
			aria-controls="home-context-body"
			aria-label={tr('shell.drawerToggle')}
			title={tr(drawerOpen ? 'shell.drawerHide' : 'shell.drawerShow')}
			onclick={ontoggledrawer}
		>
			<span class="peek-title">{tr('shell.drawerPeek')}</span>
			{#if totalSummary > 0}
				<span class="peek-counts">
					{#if alertSummary.RED > 0}
						<span class="mini-dot sev-RED"><i aria-hidden="true"></i>{alertSummary.RED}</span>
					{/if}
					{#if alertSummary.ORANGE > 0}
						<span class="mini-dot sev-ORANGE"><i aria-hidden="true"></i>{alertSummary.ORANGE}</span>
					{/if}
					{#if alertSummary.YELLOW > 0}
						<span class="mini-dot sev-YELLOW"><i aria-hidden="true"></i>{alertSummary.YELLOW}</span>
					{/if}
				</span>
			{/if}
			<svg class="chevron" viewBox="0 0 16 16" width="14" height="14" aria-hidden="true">
				<path d="M5 3l6 5-6 5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
			</svg>
		</button>
	</div>

	{#if drawerOpen}
		<div id="home-context-body" class="drawer-body">
			<section class="drawer-section" data-testid="drawer-followed">
				<div class="section-head">
					<h2 class="eyebrow">{tr('shell.followed')}</h2>
					{#if accounts}
						<a class="cta-link" href={signedIn ? '/me' : '/login'}>
							{signedIn ? tr('shell.followedManage') : tr('shell.followedSignIn')}
						</a>
					{:else}
						<a class="cta-link" href="/near">{tr('nav.near')}</a>
					{/if}
				</div>
				{#if shownFollowed.length}
					<nav class="places" aria-label={tr('near.followed')}>
						{#each shownFollowed as { p, status, line }, i (`${p.lat},${p.lon},${i}`)}
							<a class="place {cardClass(status)}" href="/near{placeHash(p, p.radiusKm, p.profile)}">
								<span class="name">
									<i class="dot" aria-hidden="true"></i>{p.name ?? `${p.lat}, ${p.lon}`}
								</span>
								<span class="line">{line}</span>
							</a>
						{/each}
					</nav>
				{:else}
					<p class="muted small">{tr('shell.followedEmpty')}</p>
				{/if}
			</section>

			{#if hasSelection && selection}
				<section class="drawer-section selection-section" data-testid="drawer-selection">
					{@render selection()}
				</section>
			{/if}

			<section
				class="drawer-section"
				data-testid="drawer-viewport-alerts"
				aria-labelledby="drawer-alerts-title"
			>
				<div class="section-head">
					<h2 id="drawer-alerts-title" class="eyebrow">
						{worldScale ? tr('point.title') : tr('shell.viewportAlerts')}
					</h2>
					{#if worldLoaded && generated != null}
						<span class="stamp-inline"><Time {lang} unix={generated} /></span>
					{/if}
				</div>

				{#if worldLoaded}
					{#if said.length}
						<p class="said">{said.join(' ')}</p>
					{/if}
					{#if worldStatus === 'failed'}
						<p class="hint">{tr('home.refreshFailed')}</p>
					{/if}
				{:else if worldStatus === 'failed'}
					<p class="muted small">{tr('point.failed')}</p>
				{:else}
					<p class="muted small">{tr('point.loading')}</p>
				{/if}

				<details class="filters" open={isFiltered(filter)}>
					<summary>
						{tr('shell.filters')}{isFiltered(filter) ? ` · ${tr('filter.active')}` : ''}
					</summary>
					<div class="filter-stack">
						<div class="chips" role="group" aria-label={tr('filter.profiles')}>
							{#each PROFILES as p (p)}
								<button
									type="button"
									class="chip"
									aria-pressed={profileOf(filter) === p}
									onclick={() => onsetfilter(profileOf(filter) === p ? NO_FILTER : PROFILE_FILTERS[p])}
								>
									{tr(`profile.${p}` as Key)}
								</button>
							{/each}
						</div>

						<div class="levels" role="group" aria-label={tr('levels.title')}>
							{#each LEVELS.filter((l) => l !== 'GREEN') as level (level)}
								<button
									type="button"
									class="level sev-{level}"
									aria-pressed={levels.has(level)}
									title={tr('levels.toggle', { level: tr(`level.${level}` as Key) })}
									onclick={() => ontogglelevel(level)}
								>
									<span class="n data">{worldLoaded ? (levelCounts[level] ?? 0) : ''}</span>
									<span class="t">{tr(`level.${level}` as Key)}</span>
								</button>
							{/each}
						</div>

						{#if families.length}
							<div class="chips" role="group" aria-label={tr('filter.families')}>
								{#each families as { f, n } (f)}
									<button
										type="button"
										class="chip"
										aria-pressed={filter.families.includes(f)}
										onclick={() => ontogglefamily(f)}
									>
										{familyLabel(lang, f)} <span class="count">{n}</span>
									</button>
								{/each}
							</div>
						{/if}

						<label class="check">
							{tr('filter.level')}
							<select
								value={filter.level ?? ''}
								onchange={(e) =>
									onsetfilter({
										...filter,
										level: (e.currentTarget.value || null) as EventFilter['level']
									})}
							>
								<option value="">{tr('filter.level.all')}</option>
								<option value="orange">{tr('filter.level.orange')}</option>
								<option value="red">{tr('filter.level.red')}</option>
							</select>
						</label>

						<div class="chips" role="group" aria-label={tr('filter.period')}>
							{#each [null, ...PERIODS] as p (p ?? 'all')}
								<button
									type="button"
									class="chip"
									aria-pressed={filter.period === p}
									onclick={() => onsetfilter({ ...filter, period: p })}
								>
									{tr(`filter.period.${p ?? 'all'}` as Key)}
								</button>
							{/each}
						</div>

						<div class="chips" role="group" aria-label={tr('filter.kind')}>
							{#each [null, ...KINDS] as k (k ?? 'all')}
								<button
									type="button"
									class="chip"
									aria-pressed={filter.kind === k}
									onclick={() => onsetfilter({ ...filter, kind: k })}
								>
									{tr(`filter.kind.${k ?? 'all'}` as Key)}
								</button>
							{/each}
						</div>

						{#if isFiltered(filter)}
							<button type="button" class="btn quiet" onclick={() => onsetfilter(NO_FILTER)}>
								{tr('filter.clear')}
							</button>
						{/if}
					</div>
				</details>

				{#if alertsList}
					{@render alertsList()}
				{/if}
			</section>
		</div>
	{/if}
</aside>

<style>
	.context-drawer {
		position: absolute;
		z-index: 25;
		pointer-events: none;
		display: flex;
		flex-direction: column;
	}
	@media (min-width: 900px) {
		.context-drawer {
			left: max(12px, env(safe-area-inset-left, 12px));
			top: 66px;
			max-height: calc(100dvh - 160px);
			width: auto;
		}
		.context-drawer.open {
			width: 312px;
			background: var(--island-bg);
			backdrop-filter: var(--island-blur, none);
			-webkit-backdrop-filter: var(--island-blur, none);
			border: 1px solid var(--island-border-outer, var(--island-border));
			border-radius: var(--island-radius);
			box-shadow: var(--island-shadow);
			color: var(--island-ink);
			pointer-events: auto;
			overflow: hidden;
		}
	}
	@media (max-width: 899px) {
		.context-drawer {
			left: 8px;
			right: 8px;
			bottom: var(--map-foot, 72px);
			max-height: 55dvh;
		}
		.context-drawer.open {
			background: var(--island-bg-strong);
			backdrop-filter: var(--island-blur, none);
			-webkit-backdrop-filter: var(--island-blur, none);
			border: 1px solid var(--island-border-outer, var(--island-border));
			border-radius: var(--island-radius);
			box-shadow: var(--island-shadow);
			color: var(--island-ink);
			pointer-events: auto;
			overflow: hidden;
		}
		.context-drawer.hide-mobile {
			display: none;
		}
	}
	/* A phone held sideways: a chip at the left of the folded bar of time, and, open, a column at the left of the map as on a wide screen. */
	@media (min-width: 520px) and (max-width: 899px) and (max-height: 480px) and (orientation: landscape) {
		.context-drawer {
			left: max(8px, env(safe-area-inset-left, 0px));
			right: auto;
			bottom: calc(28px + env(safe-area-inset-bottom, 0px));
			max-width: 45%;
			max-height: calc(100dvh - 166px - env(safe-area-inset-bottom, 0px));
		}
		.context-drawer.open {
			width: 312px;
			z-index: 26;
		}
	}
	.drawer-bar {
		pointer-events: auto;
		flex: none;
	}
	.context-drawer.open .drawer-bar {
		border-bottom: 1px solid var(--island-border);
		background: var(--island-bg-subtle);
	}
	.drawer-toggle {
		display: flex;
		align-items: center;
		gap: 8px;
		padding: 7px 12px;
		border: 1px solid var(--island-border-outer, var(--island-border));
		border-radius: 999px;
		background: var(--island-bg);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
		font-size: 12.5px;
		font-weight: 600;
		cursor: pointer;
	}
	.context-drawer.open .drawer-toggle {
		width: 100%;
		border: 0;
		border-radius: 0;
		background: transparent;
		backdrop-filter: none;
		-webkit-backdrop-filter: none;
		box-shadow: none;
		padding: 9px 12px;
	}
	@media (max-width: 899px) {
		.drawer-toggle {
			width: 100%;
			border-radius: var(--island-radius);
		}
	}
	.peek-title {
		margin-right: auto;
		text-align: left;
	}
	.peek-counts {
		display: inline-flex;
		align-items: center;
		gap: 5px;
		font-variant-numeric: tabular-nums;
	}
	.mini-dot {
		display: inline-flex;
		align-items: center;
		gap: 3px;
		font-size: 11.5px;
		font-weight: 700;
	}
	.mini-dot i {
		width: 7px;
		height: 7px;
		border-radius: 50%;
		background: var(--c);
	}
	.chevron {
		flex: none;
		transition: transform 0.18s ease;
	}
	.context-drawer.open .chevron {
		transform: rotate(90deg);
	}
	@media (max-width: 899px) {
		.chevron {
			transform: rotate(-90deg);
		}
		.context-drawer.open .chevron {
			transform: rotate(90deg);
		}
	}
	.drawer-body {
		flex: 1 1 auto;
		min-height: 0;
		overflow-y: auto;
		padding: 12px;
		display: flex;
		flex-direction: column;
		gap: 14px;
	}
	.drawer-section {
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	[data-testid='drawer-viewport-alerts'] {
		scroll-margin-top: 8px;
	}
	.drawer-section + .drawer-section {
		padding-top: 12px;
		border-top: 1px solid var(--island-border);
	}
	.section-head {
		display: flex;
		align-items: baseline;
		justify-content: space-between;
		gap: 8px;
	}
	.cta-link {
		font-size: 12px;
		font-weight: 600;
		color: var(--island-accent);
		text-decoration: none;
	}
	.cta-link:hover {
		text-decoration: underline;
	}
	.places {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(130px, 1fr));
		gap: 6px;
	}
	.place {
		display: flex;
		flex-direction: column;
		gap: 2px;
		min-width: 0;
		padding: 7px 9px;
		border: 1px solid var(--island-border);
		border-radius: 10px;
		background: var(--island-bg-subtle);
		color: var(--island-ink);
		text-decoration: none;
	}
	.place:hover {
		border-color: var(--island-accent);
	}
	.place .name {
		display: flex;
		align-items: center;
		gap: 5px;
		font-size: 13px;
		font-weight: 600;
		overflow-wrap: anywhere;
	}
	.place .dot {
		flex: none;
		width: 9px;
		height: 9px;
		border-radius: 50%;
		background: var(--c, var(--sev-none));
	}
	.place.none .dot {
		background: transparent;
		box-shadow: inset 0 0 0 2px var(--calm-ink);
	}
	.place.nosource .dot {
		background: repeating-linear-gradient(135deg, var(--nosource-bg) 0 2px, var(--nosource-line) 2px 4px);
		box-shadow: inset 0 0 0 1px var(--nosource-line);
	}
	.place .line {
		font-size: 11.5px;
		color: var(--island-muted);
	}
	.stamp-inline {
		font-size: 11px;
		color: var(--island-muted);
		font-variant-numeric: tabular-nums;
	}
	.said {
		font-family: var(--font-display);
		font-weight: 600;
		font-size: 14.5px;
		line-height: 1.25;
		text-wrap: pretty;
	}
	.hint {
		font-size: 12.5px;
		color: var(--island-muted);
		background: var(--island-bg-subtle);
		border-radius: 8px;
		padding: 7px 9px;
	}
	.filters summary {
		cursor: pointer;
		font-size: 13px;
		font-weight: 600;
		color: var(--island-accent);
	}
	.filter-stack {
		padding-top: 8px;
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.levels {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 6px;
	}
	.level {
		position: relative;
		overflow: hidden;
		display: flex;
		flex-direction: column;
		align-items: flex-start;
		gap: 1px;
		padding: 7px 8px 6px;
		border: 1px solid var(--island-border);
		border-radius: 8px;
		background: var(--island-bg-subtle);
		cursor: pointer;
		text-align: left;
	}
	.level::before {
		content: '';
		position: absolute;
		inset: 0 0 auto 0;
		height: 3px;
		background: var(--c);
	}
	.level .n {
		font-size: 17px;
		font-weight: 600;
		line-height: 1.1;
	}
	.level .t {
		font-size: 11.5px;
		color: var(--island-muted);
	}
	.level[aria-pressed='false'] {
		opacity: 0.45;
	}
	.level[aria-pressed='false'] .n {
		text-decoration: line-through;
	}
	.check {
		display: flex;
		align-items: center;
		gap: 8px;
		font-size: 12.5px;
		color: var(--island-muted);
	}
	.check select {
		border: 1px solid var(--island-border);
		border-radius: 6px;
		background: var(--surface);
		padding: 3px 6px;
	}
</style>
