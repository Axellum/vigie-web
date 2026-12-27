<script lang="ts">
	import SourcesAccess from '#lib/components/SourcesAccess.svelte';
	import { currentAddress } from '#lib/address.js';
	import '@fontsource/ibm-plex-sans/latin-400.css';
	import '@fontsource/ibm-plex-sans/latin-500.css';
	import '@fontsource/ibm-plex-sans/latin-600.css';
	import '@fontsource/ibm-plex-mono/latin-400.css';
	import '@fontsource/ibm-plex-mono/latin-500.css';
	import '@fontsource/barlow-semi-condensed/latin-600.css';
	import '@fontsource/barlow-semi-condensed/latin-700.css';
	import '../app.css';
	import { onMount } from 'svelte';
	import { SvelteSet } from 'svelte/reactivity';
	import { beforeNavigate } from '$app/navigation';
	import { page, updated } from '$app/state';
	import { translator } from '#lib/i18n.js';
	import { COPY_MARK, type CopyMessage } from '#lib/swRoutes.js';
	import LangOffer from '#lib/components/LangOffer.svelte';
	import TranslationNote from '#lib/components/TranslationNote.svelte';
	import LangSwitch from '#lib/components/LangSwitch.svelte';
	import {
		type Field,
		inUse,
		mayRenew,
		moved,
		nextPage,
		noteRenewal,
		RENEW_EVENT,
		renewedAt,
		tabStore,
		type Presence
	} from '#lib/freshVersion.js';
	import ThemeToggle from '#lib/components/ThemeToggle.svelte';
	import FavoritesRibbon from '#lib/components/FavoritesRibbon.svelte';
	import SiteDock from '#lib/components/SiteDock.svelte';
	import StaleCopy from '#lib/components/StaleCopy.svelte';

	let { data, children } = $props();
	const tr = $derived(translator(data.lang));
	const path = $derived(page.url.pathname);
	// The pages that are a map in a frame fill the screen on a computer, without the footer: the home map and the sea map.
	const isHome = $derived(path === '/');
	const isMap = $derived(isHome || page.route.id === '/sea/[[activity=activity]]');
	// The screens for televisions (/tv) and the widgets (/widget, shown by a desktop app) are pages of their own: nothing of the
	// site around them.
	const isBare = $derived(path === '/tv' || path.startsWith('/tv/') || path === '/widget');

	// The views of the site are in the dock at the bottom of every page, the map's too (src/lib/siteNav.ts); the
	// places this browser follows are in the ribbon at the top, out of the map, which has its own search and places.
	const withDock = $derived(!isBare);
	// A page made from a copy the site could not read again (`copy`, given by its load through `pageCopy()`) says so here, once,
	// with when that copy was read. The screens for televisions say it on their own banner.
	const copy = $derived(isBare ? null : page.data.copy);

	// Without a network the service worker answers with what this browser kept, however old: the page says so, above all beside
	// « no warning in force ». The home map, a frame without a header, is left out.
	let offline = $state(false);
	const readOnline = () => {
		offline = !navigator.onLine;
	};
	$effect(readOnline);
	// A device that says it has a network may reach nothing: the worker marks the page it answers from a copy then, and tells of the
	// data of a page it gives the router from one. Forgotten when the page is left, or when the network comes back.
	const copies = new SvelteSet<string>();
	$effect(() => {
		const root = document.documentElement;
		if (root.hasAttribute(COPY_MARK)) copies.add(location.pathname);
		root.removeAttribute(COPY_MARK);
		const told = ({ data }: MessageEvent<CopyMessage | undefined>) => {
			if (data?.vigieCopyOf) copies.add(data.vigieCopyOf);
		};
		navigator.serviceWorker?.addEventListener('message', told);
		return () => navigator.serviceWorker?.removeEventListener('message', told);
	});
	$effect(() => {
		const shown = path;
		return () => copies.delete(shown);
	});
	const fromCopy = $derived(offline || copies.has(path));

	// What was announced at the places once followed goes after some ten days, on any page; its code is read only where there is some.
	$effect(() => {
		try {
			if (localStorage.getItem('vigie-forecasts') == null) return;
		} catch {
			return;
		}
		void import('#lib/forecastKept.js').then((m) => m.dropOldForecasts()).catch(() => {});
	});

	// A new version of the site is online: the page of a link is asked of the server, which gives it with its own code, and not drawn by
	// the code this one was loaded with.
	beforeNavigate((move) => {
		const href = updated.current ? nextPage(move) : null;
		if (href === null) return;
		move.cancel();
		location.href = href;
	});

	// A page nobody leaves renews itself, when nobody is using it (src/lib/freshVersion.ts).
	onMount(() => {
		const presence: Presence = {
			shownAt: document.hidden ? null : Date.now(),
			hiddenAt: document.hidden ? Date.now() : null,
			awayMs: Infinity,
			touchedAt: null,
			renewedAt: null
		};
		let renewing = false;
		const written = new Set<Field>();
		const renew = async () => {
			const store = tabStore();
			// Without a storage nothing would stop a second reload: the next page has the new version.
			if (renewing || !updated.current || !store) return;
			try {
				presence.renewedAt = renewedAt(store);
				const may = () => mayRenew(presence, Date.now()) && !inUse(document, location.pathname, written);
				if (!may()) return;
				renewing = true;
				// The site answers: a reload during a cut would leave the visitor with nothing.
				const answer = await fetch('/_app/version.json', { cache: 'no-store' });
				if (!answer.ok || !may()) return;
				noteRenewal(store, Date.now());
				window.dispatchEvent(new Event(RENEW_EVENT));
				location.reload();
			} catch {
				// No network, or a full storage: later, or at the next page.
			} finally {
				renewing = false;
			}
		};
		const onVisibility = () => {
			const now = Date.now();
			if (document.hidden) {
				presence.shownAt = null;
				presence.hiddenAt = now;
				return;
			}
			presence.awayMs = presence.hiddenAt === null ? 0 : now - presence.hiddenAt;
			presence.shownAt = now;
			presence.hiddenAt = null;
			presence.touchedAt = null;
			// SvelteKit asks for the version at this very moment: its answer is awaited, not asked twice.
			void updated.check().then(renew, () => {});
		};
		const onTouch = () => (presence.touchedAt = Date.now());
		const onMove = () => (presence.touchedAt = moved(presence, Date.now()));
		const onInput = (event: Event) => {
			for (const field of written) if (!field.isConnected) written.delete(field);
			if (event.target instanceof HTMLInputElement || event.target instanceof HTMLTextAreaElement)
				written.add(event.target);
		};
		const touches = ['pointerdown', 'keydown', 'wheel', 'touchmove'] as const;
		for (const name of touches) addEventListener(name, onTouch, { capture: true, passive: true });
		addEventListener('pointermove', onMove, { capture: true, passive: true });
		addEventListener('input', onInput, { capture: true });
		document.addEventListener('visibilitychange', onVisibility);
		// A page just opened can be an old one too, kept by the browser: asked once it is quiet, then every minute if it was so.
		const first = setTimeout(() => void updated.check().then(renew, () => {}), 1500);
		const timer = setInterval(() => {
			// The radar or the wind playing on screen is being watched, without a touch.
			if (!document.hidden && document.querySelector('[data-playing]')) onTouch();
			void renew();
		}, 60_000);
		return () => {
			clearTimeout(first);
			clearInterval(timer);
			removeEventListener('pointermove', onMove, { capture: true });
			removeEventListener('input', onInput, { capture: true });
			document.removeEventListener('visibilitychange', onVisibility);
			for (const name of touches) removeEventListener(name, onTouch, { capture: true });
		};
	});

	/** To the content without its `#main` in the address, whose fragment is the place on many pages: it would be lost. */
	function skip(event: MouseEvent) {
		const main = document.getElementById('main');
		if (!main) return;
		event.preventDefault();
		// Only for the time of the focus: a click on the page would give it to `main` otherwise, and the keys of the map wait for
		// the page itself to have it.
		main.tabIndex = -1;
		main.addEventListener('blur', () => main.removeAttribute('tabindex'), { once: true });
		main.focus();
	}

	// The heights of the sticky header and dock, for what must stay clear of them: a field reached with the keyboard, the
	// sticky panel of the place's page.
	let topHeight = $state(0);
	let dockHeight = $state(0);
	$effect(() => {
		const root = document.documentElement.style;
		root.setProperty('--site-top', `${isHome || isBare ? 0 : topHeight}px`);
		root.setProperty('--site-dock', `${withDock ? dockHeight : 0}px`);
	});
</script>

<svelte:window
	ononline={() => {
		copies.clear();
		readOnline();
	}}
	onoffline={readOnline}
/>

{#if !isBare}<a class="skip" href="#main" onclick={skip}>{tr('nav.skip')}</a>{/if}
<div class="shell" class:map-shell={isMap} class:home-shell={isHome} class:bare={isBare}>
	{#if !isHome && !isBare}
		<header class="top" bind:offsetHeight={topHeight}>
			<a class="brand" href="/" aria-label="Vigie">
				<img src="/favicon.svg" alt="" width="30" height="30" />
				<b>Vigie</b>
			</a>
			<FavoritesRibbon lang={data.lang} />
			<div class="tools">
				<LangSwitch lang={data.lang} langs={data.langs} url={currentAddress()} look="lang" />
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
		{#if fromCopy && !isHome && !isBare}
			<div class="page-copy">
				<p class="note" role="status" data-testid="offline-note">{tr('site.offline')}</p>
			</div>
		{/if}
		{#if copy?.stale}
			<div class="page-copy"><StaleCopy lang={data.lang} stale at={copy.at} /></div>
		{/if}
		{@render children()}
	</main>
	{#if !isMap}
		<footer class="foot">
			<p><SourcesAccess lang={data.lang} /></p>
			<p>
				{tr('site.personal')} <a href="/about">{tr('nav.about')}</a>
				{#if data.accounts}· <a href="/privacy">{tr('nav.privacy')}</a>{/if}
			</p>
			<TranslationNote lang={data.lang} />
		</footer>
	{/if}
	{#if withDock}
		<div class="dock-band" bind:offsetHeight={dockHeight}>
			{#if data.langs.length > 2}<LangOffer lang={data.lang} />{/if}
			<SiteDock lang={data.lang} langs={data.langs} accounts={Boolean(data.accounts)} />
		</div>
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
	/* Above the page, in the width of its own block (`.page` of app.css). */
	.page-copy {
		width: 100%;
		max-width: 1080px;
		margin: 0 auto;
		padding-top: 16px;
		padding-left: var(--gutter);
		padding-right: var(--gutter-r);
	}
	.page-copy :global(.stale-copy) {
		margin: 0;
	}
	.bare .top,
	.bare .notice,
	.bare .foot {
		display: none;
	}
	/* The top of the pages: islands over the page, as on the map. The brand, the ribbon of followed places, the tools. */
	.top {
		position: sticky;
		top: 0;
		z-index: 30;
		display: flex;
		align-items: center;
		gap: 10px 18px;
		padding-block: 10px;
		padding-left: var(--gutter);
		padding-right: var(--gutter-r);
		padding-top: max(10px, env(safe-area-inset-top, 0px));
		background: var(--island-bg-strong);
		-webkit-backdrop-filter: var(--island-blur);
		backdrop-filter: var(--island-blur);
		border-bottom: 1px solid var(--line);
	}
	.top > :global(.ribbon) {
		flex: 1 1 auto;
		justify-content: center;
	}
	.brand {
		display: flex;
		align-items: center;
		gap: 10px;
		flex: none;
		color: var(--ink);
		text-decoration: none;
	}
	.brand img {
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
	.tools {
		display: flex;
		align-items: center;
		gap: 8px;
		flex: none;
	}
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
	main:focus {
		outline: none;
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
	/* The dock floats over the bottom of a page that scrolls, and keeps its own band under a map that fills the screen. */
	.dock-band {
		position: sticky;
		bottom: 0;
		z-index: 30;
		padding: 8px 0 max(10px, env(safe-area-inset-bottom, 0px));
		pointer-events: none;
	}
	.dock-band > :global(*) {
		pointer-events: auto;
	}
	.home-shell .dock-band {
		position: relative;
		background: var(--bg);
		border-top: 1px solid var(--line);
	}
	/* The sea's map fills the screen from 900 px only; below, its page scrolls and the dock floats. */
	@media (min-width: 900px) {
		.map-shell .dock-band {
			position: relative;
			background: var(--bg);
			border-top: 1px solid var(--line);
		}
	}
	.shell.home-shell {
		grid-template-rows: minmax(0, 1fr) auto;
	}
	/* A phone held sideways: the map has little height, the dock takes less of it. */
	@media (min-width: 520px) and (max-height: 480px) and (orientation: landscape) {
		.home-shell .dock-band {
			padding: 4px 0 max(4px, env(safe-area-inset-bottom, 0px));
		}
	}
	/* The map shown alone ("pure map") keeps the whole screen. */
	.home-shell:has(:global(.app-viewport.pure)) .dock-band {
		display: none;
	}
	/* On a phone: the brand, "here", the search and the tools on a line, the followed places on the next one. */
	@media (max-width: 640px) {
		.top {
			display: grid;
			grid-template-columns: auto minmax(0, 1fr) auto auto auto;
			grid-template-areas:
				'brand . here find tools'
				'places places places places places';
			gap: 8px;
		}
		.brand {
			grid-area: brand;
		}
		.tools {
			grid-area: tools;
			gap: 2px;
		}
		.top > :global(.ribbon) {
			display: contents;
		}
		.top :global(.ribbon .here) {
			grid-area: here;
		}
		.top :global(.ribbon .find) {
			grid-area: find;
		}
		.top :global(.ribbon .places) {
			grid-area: places;
			min-height: 38px;
		}
		.account {
			display: none;
		}
	}
	/* A phone whose text is twice as large (206 px of page on a screen of 412): the tools on a line of their own, or the page would
	   be wider than the screen; the three lines go up with the page, or they would hold a quarter of the screen. */
	@media (max-width: 280px) {
		.top {
			position: relative;
			grid-template-columns: minmax(0, 1fr) auto auto;
			grid-template-areas:
				'brand here find'
				'tools tools tools'
				'places places places';
		}
	}
	/* The tools sit over the brand's line: below 360 px, the logo leaves them its room. */
	@media (max-width: 359px) {
		.brand img {
			display: none;
		}
	}
</style>
