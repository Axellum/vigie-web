<script lang="ts">
	import '@fontsource/ibm-plex-sans/latin-400.css';
	import '@fontsource/ibm-plex-sans/latin-500.css';
	import '@fontsource/ibm-plex-sans/latin-600.css';
	import '@fontsource/ibm-plex-mono/latin-400.css';
	import '@fontsource/ibm-plex-mono/latin-500.css';
	import '@fontsource/barlow-semi-condensed/latin-600.css';
	import '@fontsource/barlow-semi-condensed/latin-700.css';
	import '../app.css';
	import { page } from '$app/state';
	import { translator } from '#lib/i18n.js';
	import ThemeToggle from '#lib/components/ThemeToggle.svelte';

	let { data, children } = $props();
	const tr = $derived(translator(data.lang));
	const other = $derived(data.lang === 'fr' ? 'en' : 'fr');
	const path = $derived(page.url.pathname);
	// The pages that are a map in a frame fill the screen on a computer, without the footer: the home map and the sea map.
	const isHome = $derived(path === '/');
	const isMap = $derived(isHome || page.route.id === '/sea/[[activity=activity]]');
	// The screens for televisions (/tv) and the widgets (/widget, shown by a desktop app) are pages of their own: nothing of the
	// site around them.
	const isBare = $derived(path === '/tv' || path.startsWith('/tv/') || path === '/widget');

	// On a phone the map's tab takes its short name (`short`); the tabs then hold on one line, at 320 px too.
	// "Near me", the sea, the sky and travel are families of the home map: their pages stay, linked from the map's panels and from
	// the footer, out of the header.
	const nav = [
		{ href: '/', key: 'nav.map', short: 'nav.mapShort' },
		{ href: '/countries', key: 'nav.countries' },
		{ href: '/sources', key: 'nav.sources' },
		{ href: '/about', key: 'nav.about' }
	] as const;

	/** The pages of the map's families: the map's tab is theirs. */
	const MAP_PAGES = ['/near', '/sea', '/surf', '/sky', '/travel'];
	function current(href: string): boolean {
		return href === '/'
			? path === '/' || MAP_PAGES.some((p) => path === p || path.startsWith(`${p}/`))
			: path.startsWith(href) || (href === '/countries' && path.startsWith('/country'));
	}
</script>

{#if !isBare}<a class="skip" href="#main">{tr('nav.skip')}</a>{/if}
<div class="shell" class:map-shell={isMap} class:home-shell={isHome} class:bare={isBare}>
	{#if !isHome && !isBare}
		<header class="top">
			<a class="brand" href="/" aria-label="Vigie">
				<img src="/favicon.svg" alt="" width="30" height="30" />
				<b>Vigie</b><span>{tr('site.tagline')}</span>
			</a>
			<nav aria-label="Vigie">
				{#each nav as item (item.href)}
					{#if 'short' in item}
						<a
							href={item.href}
							aria-current={current(item.href) ? 'page' : undefined}
							aria-label={tr(item.key)}
							><span class="long">{tr(item.key)}</span><span class="short">{tr(item.short)}</span></a
						>
					{:else}
						<a href={item.href} aria-current={current(item.href) ? 'page' : undefined}>{tr(item.key)}</a>
					{/if}
				{/each}
			</nav>
			<div class="tools">
				<a
					class="lang"
					href="?lang={other}"
					rel="nofollow"
					hreflang={other}
					lang={other}
					data-sveltekit-reload>{tr('lang.switch')}</a
				>
				{#if data.accounts}
					<a class="account" href="/me" aria-current={path.startsWith('/me') ? 'page' : undefined}
						>{tr('nav.me')}</a
					>
					<a class="account" href="/account" aria-current={path.startsWith('/account') ? 'page' : undefined}
						>{tr('nav.account')}</a
					>
				{/if}
				<ThemeToggle lang={data.lang} />
			</div>
		</header>
		<div class="notice" role="note">{tr('site.disclaimer')}</div>
	{/if}
	<main id="main">
		{@render children()}
	</main>
	{#if !isMap}
		<footer class="foot">
			<p>
				{tr('site.personal')} <a href="/about">{tr('nav.about')}</a> ·
				<a href="/sources">{tr('nav.sources')}</a> ·
				<a href="/near">{tr('nav.near')}</a> ·
				<a href="/sea">{tr('nav.sea')}</a> ·
				<a href="/sky">{tr('nav.sky')}</a> ·
				<a href="/travel">{tr('nav.travel')}</a> ·
				<a href="/screens">{tr('nav.screens')}</a>
				{#if data.accounts}· <a href="/privacy">{tr('nav.privacy')}</a>{/if}
			</p>
			<p class="credit">{tr('map.credit')}</p>
		</footer>
	{/if}
</div>

<style>
	.skip {
		position: absolute;
		left: -9999px;
		top: 0;
		z-index: 50;
		background: var(--surface);
		color: var(--ink);
		padding: 8px 12px;
		border-radius: var(--radius);
	}
	.skip:focus {
		left: 8px;
		top: 8px;
	}
	:global(html:has(.home-shell)),
	:global(body:has(.home-shell)) {
		overscroll-behavior: none;
	}
	.shell {
		min-height: 100vh;
		display: flex;
		flex-direction: column;
	}
	.shell.home-shell {
		height: 100vh;
		height: 100dvh;
		min-height: 100vh;
		min-height: 100dvh;
		width: 100%;
		overflow: hidden;
		display: grid;
		grid-template-rows: minmax(0, 1fr);
	}
	.shell.home-shell main {
		height: 100%;
		width: 100%;
		min-width: 0;
		min-height: 0;
		position: relative;
		overflow: hidden;
	}
	.bare {
		min-height: 0;
	}
	.bare .top,
	.bare .notice,
	.bare .foot {
		display: none;
	}
	.top {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 8px 20px;
		padding-block: 10px;
		padding-left: var(--gutter);
		padding-right: var(--gutter-r);
		padding-top: max(10px, env(safe-area-inset-top, 0px));
		background: var(--surface);
		border-bottom: 1px solid var(--line);
	}
	.brand {
		display: flex;
		align-items: baseline;
		gap: 10px;
		color: var(--ink);
		text-decoration: none;
	}
	.brand img {
		align-self: center;
		flex: none;
	}
	.brand b {
		font-family: var(--font-display);
		font-weight: 700;
		font-size: 26px;
		letter-spacing: 0.02em;
		text-transform: uppercase;
		line-height: 1;
	}
	.brand span {
		color: var(--muted);
		font-size: 13px;
	}
	nav {
		display: flex;
		flex-wrap: wrap;
		gap: 4px;
		margin-left: auto;
	}
	nav a {
		padding: 6px 10px;
		border-radius: var(--radius);
		text-decoration: none;
		color: var(--ink);
		font-family: var(--font-display);
		font-weight: 600;
		font-size: 15px;
		letter-spacing: 0.02em;
	}
	nav a:hover,
	nav a[aria-current='page'] {
		background: var(--accent-soft);
		color: var(--accent);
	}
	nav a[aria-current='page'] {
		box-shadow: inset 0 -2px var(--accent);
	}
	nav .short {
		display: none;
	}
	.tools {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	.lang,
	.account {
		font-size: 13px;
		padding: 6px 8px;
	}
	.account[aria-current='page'] {
		font-weight: 600;
	}
	.notice {
		padding-block: 6px;
		padding-left: var(--gutter);
		padding-right: var(--gutter-r);
		font-size: 12.5px;
		color: var(--muted);
		border-bottom: 1px solid var(--line);
	}
	main {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
	}
	.foot {
		padding-block: 18px;
		padding-left: var(--gutter);
		padding-right: var(--gutter-r);
		border-top: 1px solid var(--line);
		font-size: 13px;
		color: var(--muted);
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	@media (min-width: 900px) {
		.map-shell {
			height: 100vh;
			height: 100dvh;
			min-height: 0;
		}
		.map-shell main {
			min-height: 0;
		}
	}
	/* The tagline gives way first, so that the links and tools stay on the brand's line. */
	@media (max-width: 1100px) {
		.brand span {
			display: none;
		}
	}
	/* Every tab stays in sight on a phone, on one line from 320 px. */
	@media (max-width: 640px) {
		nav {
			grid-column: 1 / -1;
			grid-row: 2;
			display: grid;
			grid-template-columns: repeat(4, minmax(0, 1fr));
			width: 100%;
			margin: 0;
		}
		nav a {
			text-align: center;
			align-content: center;
			min-height: 2.5rem;
			padding: 4px 2px;
		}
		nav .long {
			display: none;
		}
		nav .short {
			display: inline;
		}
		.tools {
			justify-self: end;
			grid-row: 1;
			grid-column: 2;
			flex-wrap: wrap;
			justify-content: flex-end;
			gap: 2px;
		}
		.top {
			display: grid;
			grid-template-columns: auto minmax(0, 1fr);
			gap: 6px;
		}
	}
	/* The tools sit over the brand's line: below 360 px, the logo leaves them its room. */
	@media (max-width: 359px) {
		.brand img {
			display: none;
		}
	}
</style>
