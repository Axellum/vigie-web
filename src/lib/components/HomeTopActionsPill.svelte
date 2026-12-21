<script lang="ts">
	import ThemeToggle from '#lib/components/ThemeToggle.svelte';
	import { page } from '$app/state';
	import { colon, translator, type Lang } from '#lib/i18n.js';
	import { langHref } from '#lib/langHref.js';

	export interface AlertBadgeCounts {
		RED: number;
		ORANGE: number;
		YELLOW: number;
	}

	let {
		lang,
		pureMap = false,
		layersOpen = false,
		moreMenuOpen = false,
		activeLayersCount = 0,
		alertCounts = { RED: 0, ORANGE: 0, YELLOW: 0 },
		accounts = false,
		signedIn = false,
		accountHandle = null,
		onopenalerts,
		ontogglelayers,
		ontogglemore,
		onclosemore,
		ontogglepure,
		oninstall
	}: {
		lang: Lang;
		pureMap?: boolean;
		layersOpen?: boolean;
		moreMenuOpen?: boolean;
		activeLayersCount?: number;
		alertCounts?: AlertBadgeCounts;
		accounts?: boolean;
		signedIn?: boolean;
		accountHandle?: string | null;
		onopenalerts?: () => void;
		ontogglelayers: () => void;
		ontogglemore: () => void;
		onclosemore?: () => void;
		ontogglepure: () => void;
		oninstall: () => void;
	} = $props();

	const tr = $derived(translator(lang));
	const other = $derived(lang === 'fr' ? 'en' : 'fr');
	const hasAlerts = $derived(alertCounts.RED > 0 || alertCounts.ORANGE > 0 || alertCounts.YELLOW > 0);
	let wrap: HTMLDivElement | undefined = $state();

	function onWindowPointerDown(e: PointerEvent) {
		if (!moreMenuOpen || !wrap) return;
		if (!wrap.contains(e.target as Node)) {
			onclosemore?.();
		}
	}
</script>

<svelte:window onpointerdown={onWindowPointerDown} />

<div class="actions-wrap" class:pure={pureMap} bind:this={wrap}>
	<div class="actions-pill" data-testid="top-actions-pill">
		{#if !pureMap}
			{#if hasAlerts}
				<button
					type="button"
					class="alerts-btn"
					data-testid="viewport-alert-badges"
					aria-label={tr('shell.viewportAlerts')}
					title={tr('shell.viewportAlerts')}
					onclick={() => onopenalerts?.()}
				>
					{#if alertCounts.RED > 0}
						<span class="sev-badge sev-RED" aria-label="{tr('level.RED')}{colon(lang)} {alertCounts.RED}">
							<i class="dot" aria-hidden="true"></i>{alertCounts.RED}
						</span>
					{/if}
					{#if alertCounts.ORANGE > 0}
						<span
							class="sev-badge sev-ORANGE"
							aria-label="{tr('level.ORANGE')}{colon(lang)} {alertCounts.ORANGE}"
						>
							<i class="dot" aria-hidden="true"></i>{alertCounts.ORANGE}
						</span>
					{/if}
					{#if alertCounts.YELLOW > 0}
						<span
							class="sev-badge sev-YELLOW"
							aria-label="{tr('level.YELLOW')}{colon(lang)} {alertCounts.YELLOW}"
						>
							<i class="dot" aria-hidden="true"></i>{alertCounts.YELLOW}
						</span>
					{/if}
				</button>
			{/if}

			<button
				type="button"
				class="action-btn"
				class:active={layersOpen}
				data-testid="layers-toggle"
				aria-expanded={layersOpen}
				aria-controls="home-layers"
				onclick={ontogglelayers}
			>
				<svg viewBox="0 0 20 20" width="16" height="16" aria-hidden="true">
					<path
						d="M10 2.5L2.5 6.5 10 10.5l7.5-4L10 2.5zM2.5 10.2L10 14.2l7.5-4M2.5 13.8L10 17.8l7.5-4"
						fill="none"
						stroke="currentColor"
						stroke-width="1.6"
						stroke-linecap="round"
						stroke-linejoin="round"
					/>
				</svg>
				<span>{tr('shell.layers')}</span>
				{#if activeLayersCount > 0}
					<span class="badge data" aria-label={tr('shell.layersCount', { count: activeLayersCount })}>
						{activeLayersCount}
					</span>
				{/if}
			</button>

			<button
				type="button"
				class="icon-btn"
				class:active={moreMenuOpen}
				data-testid="more-menu-toggle"
				aria-expanded={moreMenuOpen}
				aria-controls="home-more-menu"
				aria-label={tr('shell.menuLabel')}
				title={tr('shell.menuLabel')}
				onclick={ontogglemore}
			>
				<svg viewBox="0 0 20 20" width="16" height="16" aria-hidden="true">
					<circle cx="4" cy="10" r="1.6" fill="currentColor" />
					<circle cx="10" cy="10" r="1.6" fill="currentColor" />
					<circle cx="16" cy="10" r="1.6" fill="currentColor" />
				</svg>
			</button>
		{/if}

		<button
			type="button"
			class="action-btn pure-btn"
			class:active={pureMap}
			data-testid="pure-map-toggle"
			aria-pressed={pureMap}
			aria-label="{pureMap ? tr('shell.exitPureMap') : tr('shell.pureMap')} [F]"
			title="{pureMap ? tr('shell.exitPureMap') : tr('shell.pureMap')} [F]"
			onclick={ontogglepure}
		>
			<svg viewBox="0 0 20 20" width="15" height="15" aria-hidden="true">
				{#if pureMap}
					<path
						d="M7 3.5H3.5V7M13 3.5h3.5V7M7 16.5H3.5V13M13 16.5h3.5V13"
						fill="none"
						stroke="currentColor"
						stroke-width="1.7"
						stroke-linecap="round"
						stroke-linejoin="round"
					/>
				{:else}
					<path
						d="M3.5 7V3.5H7M16.5 7V3.5H13M3.5 13v3.5H7M16.5 13v3.5H13"
						fill="none"
						stroke="currentColor"
						stroke-width="1.7"
						stroke-linecap="round"
						stroke-linejoin="round"
					/>
				{/if}
			</svg>
			<span class="pure-label" class:always={pureMap}>
				{pureMap ? tr('shell.exitPureMap') : tr('shell.pureMap')}
			</span>
		</button>
	</div>

	{#if moreMenuOpen && !pureMap}
		<div
			id="home-more-menu"
			class="more-menu"
			data-testid="more-menu"
			role="region"
			aria-label={tr('shell.menuLabel')}
		>
			<nav class="menu-nav" aria-label="Vigie">
				<a href="/countries">{tr('nav.countries')}</a>
				<a href="/sources">{tr('nav.sources')}</a>
				<a href="/about">{tr('nav.about')}</a>
				<a href="/sea">{tr('nav.sea')}</a>
				<a href="/sky">{tr('nav.sky')}</a>
				<a href="/travel">{tr('nav.travel')}</a>
				<a href="/near">{tr('nav.near')}</a>
				{#if accounts}
					{#if signedIn}
						<a href="/me">{tr('nav.me')}</a>
						<a href="/account">
							{tr('nav.account')}{#if accountHandle}
								<span class="muted">({accountHandle})</span>{/if}
						</a>
					{:else}
						<a href="/login">{tr('route.savedSignInLink')}</a>
					{/if}
				{/if}
			</nav>
			<div class="menu-controls">
				<div class="control-row">
					<span class="control-label">{tr('shell.language')}</span>
					<a
						class="chip-link"
						href={langHref(page.url, other)}
						rel="nofollow"
						hreflang={other}
						lang={other}
						data-sveltekit-reload
					>
						{tr('lang.switch')}
					</a>
				</div>
				<div class="control-row">
					<span class="control-label">{tr('shell.theme')}</span>
					<ThemeToggle {lang} />
				</div>
				<button
					type="button"
					class="install-btn"
					data-testid="install-pwa-btn"
					onclick={() => {
						onclosemore?.();
						oninstall();
					}}
				>
					<svg viewBox="0 0 20 20" width="16" height="16" aria-hidden="true">
						<path
							d="M10 3v9m0 0l-3.5-3.5M10 12l3.5-3.5M4 14.5v1.5a1 1 0 0 0 1 1h10a1 1 0 0 0 1-1v-1.5"
							fill="none"
							stroke="currentColor"
							stroke-width="1.6"
							stroke-linecap="round"
							stroke-linejoin="round"
						/>
					</svg>
					<span>{tr('shell.installApp')}</span>
				</button>
			</div>
		</div>
	{/if}
</div>

<style>
	.actions-wrap {
		position: relative;
		flex: 0 1 auto;
		max-width: 100%;
		margin-left: auto;
		z-index: 33;
		display: flex;
		flex-direction: column;
		align-items: flex-end;
		gap: 8px;
		pointer-events: none;
	}
	.actions-pill {
		pointer-events: auto;
		display: flex;
		align-items: center;
		gap: 4px;
		min-height: 44px;
		max-width: 100%;
		padding: 4px 6px;
		background: var(--island-bg);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--island-border));
		border-radius: 999px;
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
	}
	@media (max-width: 399px) {
		.actions-pill {
			flex-wrap: wrap;
			justify-content: flex-end;
			border-radius: 22px;
		}
	}
	.alerts-btn {
		display: inline-flex;
		align-items: center;
		gap: 5px;
		height: 32px;
		padding: 0 8px;
		border: 1px solid var(--island-border);
		border-radius: 999px;
		background: var(--island-bg-subtle);
		color: var(--island-ink);
		font-size: 12px;
		font-weight: 700;
		font-variant-numeric: tabular-nums;
		cursor: pointer;
	}
	.alerts-btn:hover {
		border-color: var(--island-accent);
	}
	.sev-badge {
		display: inline-flex;
		align-items: center;
		gap: 3px;
	}
	.sev-badge .dot {
		width: 8px;
		height: 8px;
		border-radius: 50%;
		background: var(--c);
	}
	.action-btn,
	.icon-btn {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		gap: 5px;
		height: 32px;
		padding: 0 10px;
		border: 1px solid transparent;
		border-radius: 999px;
		background: transparent;
		color: var(--island-ink);
		font-size: 13px;
		font-weight: 600;
		white-space: nowrap;
		cursor: pointer;
	}
	.icon-btn {
		width: 32px;
		padding: 0;
	}
	.action-btn:hover,
	.icon-btn:hover {
		background: var(--island-bg-subtle);
	}
	.action-btn.active,
	.icon-btn.active,
	.action-btn[aria-expanded='true'],
	.action-btn[aria-pressed='true'] {
		background: var(--island-accent);
		color: var(--island-accent-ink);
	}
	.badge {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		min-width: 18px;
		height: 18px;
		padding: 0 5px;
		border-radius: 999px;
		background: var(--island-bg-subtle);
		color: var(--island-ink);
		font-size: 11.5px;
		font-weight: 700;
	}
	.action-btn.active .badge {
		background: rgba(255, 255, 255, 0.22);
		color: inherit;
	}
	@media (max-width: 899px) {
		.pure-label:not(.always) {
			display: none;
		}
		.pure-btn:not(.active) {
			width: 32px;
			padding: 0;
		}
	}
	.more-menu {
		position: absolute;
		top: calc(100% + 8px);
		right: 0;
		pointer-events: auto;
		z-index: 32;
		width: min(280px, calc(100vw - 24px));
		max-height: calc(100dvh - 140px);
		overflow-y: auto;
		padding: 10px;
		background: var(--island-bg-strong);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--island-border));
		border-radius: var(--island-radius);
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
		display: flex;
		flex-direction: column;
		gap: 10px;
	}
	.menu-nav {
		display: grid;
		grid-template-columns: repeat(2, minmax(0, 1fr));
		gap: 4px;
	}
	.menu-nav a {
		padding: 7px 9px;
		border-radius: 8px;
		text-decoration: none;
		color: var(--island-ink);
		font-size: 13.5px;
		font-weight: 500;
		overflow-wrap: anywhere;
	}
	.menu-nav a:hover {
		background: var(--island-bg-subtle);
		color: var(--island-accent);
	}
	.menu-controls {
		border-top: 1px solid var(--island-border);
		padding-top: 10px;
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.control-row {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		font-size: 13px;
	}
	.control-label {
		color: var(--island-muted);
		font-weight: 500;
	}
	.chip-link {
		display: inline-flex;
		align-items: center;
		padding: 5px 10px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		color: var(--ink);
		text-decoration: none;
		font-size: 13px;
		font-weight: 500;
	}
	.chip-link:hover {
		border-color: var(--island-accent);
	}
	.install-btn {
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 7px;
		width: 100%;
		padding: 8px 10px;
		border: 1px solid var(--island-accent);
		border-radius: 10px;
		background: var(--island-bg-subtle);
		color: var(--island-accent);
		font-size: 13px;
		font-weight: 600;
		cursor: pointer;
	}
	.install-btn:hover {
		background: var(--island-accent);
		color: var(--island-accent-ink);
	}
</style>
