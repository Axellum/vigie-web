<script lang="ts">
	// The floating dock of the bottom of the pages: the views of the site (src/lib/siteNav.ts) and a menu with its other pages.
	import { page } from '$app/state';
	import { currentAddress } from '#lib/address.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { parsePlace } from '#lib/near.js';
	import { KEEPS_PLACE, MENU, menuCurrent, viewOf, VIEWS, type View, type ViewId } from '#lib/siteNav.js';

	let { lang, accounts }: { lang: Lang; accounts: boolean } = $props();
	const tr = $derived(translator(lang));
	const path = $derived(page.url.pathname);
	const current = $derived(viewOf(path));
	const menu = $derived(MENU.filter((m) => !m.accounts || accounts));
	const inMenu = $derived(current === null && menu.some((m) => menuCurrent(path, m.href)));
	// From a page that reads a place to another one, the view keeps the place of the address.
	const hash = $derived(currentAddress().hash);
	const kept = $derived(KEEPS_PLACE.includes(path) && parsePlace(hash) ? hash : '');
	const hrefOf = (view: View) => (KEEPS_PLACE.includes(view.href) ? `${view.href}${kept}` : view.href);

	let more = $state<HTMLDetailsElement | null>(null);
	// The menu closes once a page of it is chosen (its own page too), on a click outside it, on Escape and when the
	// focus leaves it.
	$effect(() => {
		void path;
		if (more) more.open = false;
	});
	function outside(event: PointerEvent) {
		if (more?.open && !more.contains(event.target as Node)) more.open = false;
	}
	function escape(event: KeyboardEvent) {
		if (event.key !== 'Escape' || !more?.open) return;
		more.open = false;
		more.querySelector('summary')?.focus();
	}
	function left(event: FocusEvent) {
		if (more?.open && !more.contains(event.relatedTarget as Node | null)) more.open = false;
	}
	function chosen(event: MouseEvent) {
		const target = event.target as Element;
		if (more?.open && more.contains(target) && target.closest('a')) more.open = false;
	}
</script>

<svelte:document onpointerdown={outside} onkeydown={escape} onclick={chosen} />

<nav class="dock" aria-label="Vigie" data-testid="site-dock">
	{#each VIEWS as view (view.id)}
		<a
			href={hrefOf(view)}
			class="view"
			aria-current={current === view.id ? 'page' : undefined}
			aria-label={tr(view.key)}
			data-view={view.id}
		>
			{@render icon(view.id)}
			<span class="long" aria-hidden="true">{tr(view.label)}</span><span class="short" aria-hidden="true"
				>{tr(view.short)}</span
			>
		</a>
	{/each}
	<details class="more" bind:this={more} onfocusout={left}>
		<summary class="view" aria-current={inMenu ? 'page' : undefined}>
			<svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
				<path d="M4 7h16M4 12h16M4 17h16" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
			</svg>
			<span>{tr('nav.more')}</span>
		</summary>
		<ul>
			{#each menu as link (link.href)}
				<li class:phone={link.phone}>
					<a href={link.href} aria-current={menuCurrent(path, link.href) ? 'page' : undefined}
						>{tr(link.key)}</a
					>
				</li>
			{/each}
		</ul>
	</details>
</nav>

{#snippet icon(id: ViewId)}
	<svg
		viewBox="0 0 24 24"
		width="18"
		height="18"
		aria-hidden="true"
		fill="none"
		stroke="currentColor"
		stroke-width="1.9"
	>
		{#if id === 'home'}
			<path d="M4 4h7v7H4zM13 4h7v4h-7zM13 10h7v10h-7zM4 13h7v7H4z" stroke-linejoin="round" />
		{:else if id === 'map'}
			<path d="M3 6.5 9 4l6 2.5L21 4v13.5L15 20l-6-2.5L3 20Z" stroke-linejoin="round" />
			<path d="M9 4v13.5M15 6.5V20" />
		{:else if id === 'sea'}
			<path
				d="M3 9c3-2 6 2 9 0s6 2 9 0M3 14c3-2 6 2 9 0s6 2 9 0M3 19c3-2 6 2 9 0s6 2 9 0"
				stroke-linecap="round"
			/>
		{:else if id === 'mountain'}
			<path d="M2.5 19.5 9 8l3.6 6.2L15 10.5l6.5 9Z" stroke-linejoin="round" />
			<path d="m7.2 11.2 1.8 1.3 1.6-1.4" stroke-linejoin="round" stroke-linecap="round" />
		{:else}
			<path d="M12 21s-6.5-6.1-6.5-11a6.5 6.5 0 0 1 13 0c0 4.9-6.5 11-6.5 11Z" stroke-linejoin="round" />
			<circle cx="12" cy="10" r="2.4" />
		{/if}
	</svg>
{/snippet}

<style>
	.dock {
		display: flex;
		align-items: center;
		gap: 4px;
		width: fit-content;
		max-width: calc(100% - 16px);
		margin-inline: auto;
		padding: 6px;
		border-radius: 999px;
		background: var(--island-bg-strong);
		border: 1px solid var(--island-border-outer);
		box-shadow: var(--island-shadow);
		-webkit-backdrop-filter: var(--island-blur);
		backdrop-filter: var(--island-blur);
		color: var(--island-ink);
	}
	.view {
		display: inline-flex;
		align-items: center;
		gap: 8px;
		min-height: 42px;
		padding: 0 16px;
		border-radius: 999px;
		color: var(--island-ink);
		text-decoration: none;
		font-family: var(--font-display);
		font-weight: 600;
		font-size: 16px;
		letter-spacing: 0.02em;
		white-space: nowrap;
		cursor: pointer;
		list-style: none;
	}
	.view::-webkit-details-marker {
		display: none;
	}
	.view:hover {
		background: var(--island-bg-subtle);
	}
	.view[aria-current='page'] {
		background: var(--island-accent);
		color: var(--island-accent-ink);
	}
	.short {
		display: none;
	}
	.more {
		position: relative;
		border-left: 1px solid var(--island-border-outer);
		padding-left: 4px;
	}
	.more summary {
		font-family: var(--font-body);
		font-weight: 500;
		font-size: 14.5px;
		color: var(--island-muted);
	}
	.more ul {
		position: absolute;
		right: 0;
		bottom: calc(100% + 12px);
		z-index: 40;
		min-width: 200px;
		margin: 0;
		padding: 6px;
		list-style: none;
		border-radius: var(--island-radius);
		background: var(--island-bg-strong);
		border: 1px solid var(--island-border-outer);
		box-shadow: var(--island-shadow);
		-webkit-backdrop-filter: var(--island-blur);
		backdrop-filter: var(--island-blur);
	}
	.more a {
		display: block;
		padding: 9px 12px;
		border-radius: 10px;
		color: var(--island-ink);
		text-decoration: none;
		font-size: 14.5px;
	}
	.more a:hover,
	.more a[aria-current='page'] {
		background: var(--accent-soft);
		color: var(--accent);
	}
	.phone {
		display: none;
	}
	/* On a phone the views share the width, an icon over a short name, as in the app. */
	@media (max-width: 640px) {
		.dock {
			width: calc(100% - 16px);
			justify-content: space-between;
			padding: 5px;
		}
		.view {
			flex: 1 1 0;
			flex-direction: column;
			justify-content: center;
			gap: 2px;
			min-height: 52px;
			padding: 4px 2px;
			font-size: 12px;
			letter-spacing: -0.01em;
			min-width: 0;
		}
		.long {
			display: none;
		}
		.phone {
			display: list-item;
		}
		.short {
			display: inline;
		}
		.more {
			flex: 1 1 0;
			display: flex;
		}
		.more summary {
			font-size: 12px;
			width: 100%;
		}
	}
	/* Six items in 320 px: the longest name (Montagne, Mountain) keeps inside its own. */
	@media (max-width: 360px) {
		.view,
		.more summary {
			font-size: 10.5px;
			letter-spacing: -0.02em;
		}
	}
</style>
