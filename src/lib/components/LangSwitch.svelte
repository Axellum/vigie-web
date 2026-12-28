<script lang="ts">
	// The way to the page in another language: a link where there is only one other, as always; a small menu of links when the
	// server offers more (VIGIE_EXTRA_LANGS), which opens without JavaScript.
	import { LANG_NAMES, translator, type Lang } from '#lib/i18n.js';
	import { langHref } from '#lib/langHref.js';

	interface Props {
		lang: Lang;
		/** The languages offered here (`data.langs` of the layout). */
		langs: readonly Lang[];
		/** The address shown, kept but for its language. */
		url: Pick<URL, 'search' | 'hash'>;
		/** The class of the link, drawn by the caller's look. */
		look: 'lang' | 'chip-link';
	}

	const { lang, langs, url, look }: Props = $props();
	const others = $derived(langs.filter((l) => l !== lang));
	const tr = $derived(translator(lang));
	let menu: HTMLDetailsElement | undefined = $state();

	function close(e: PointerEvent | KeyboardEvent) {
		if (!menu?.open) return;
		if (e instanceof KeyboardEvent) {
			if (e.key !== 'Escape') return;
			menu.open = false;
			menu.querySelector('summary')?.focus();
		} else if (!menu.contains(e.target as Node)) menu.open = false;
	}
</script>

<svelte:window onpointerdown={close} onkeydown={close} />

{#snippet link(to: Lang, className: string)}
	<a
		class={className}
		href={langHref(url, to)}
		rel="nofollow"
		hreflang={to}
		lang={to}
		aria-current={to === lang ? 'true' : undefined}
		data-sveltekit-reload>{LANG_NAMES[to]}</a
	>
{/snippet}

{#if others.length === 1}
	{@render link(others[0], look)}
{:else}
	<details class="langs" bind:this={menu}>
		<summary class={look} aria-label={`${tr('shell.language')} (${LANG_NAMES[lang]})`}>
			<svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
				<path
					d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M3.5 9h17M3.5 15h17M12 3c-5 5-5 13 0 18M12 3c5 5 5 13 0 18"
					fill="none"
					stroke="currentColor"
					stroke-width="1.6"
				/>
			</svg>
			<span class="name">{LANG_NAMES[lang]}</span><span class="code" aria-hidden="true">{lang}</span>
		</summary>
		<ul>
			{#each langs as to (to)}
				<li>{@render link(to, 'item')}</li>
			{/each}
		</ul>
	</details>
{/if}

<style>
	.lang {
		font-size: 13px;
		padding: 6px 8px;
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
	.langs {
		position: relative;
	}
	.langs summary {
		display: inline-flex;
		align-items: center;
		gap: 5px;
		min-height: 38px;
		cursor: pointer;
		list-style: none;
		white-space: nowrap;
	}
	.langs summary::-webkit-details-marker {
		display: none;
	}
	.langs summary::after {
		content: '';
		display: inline-block;
		width: 5px;
		height: 5px;
		margin: 0 1px 3px 6px;
		border: solid currentColor;
		border-width: 0 1.5px 1.5px 0;
		transform: rotate(45deg);
	}
	.langs ul {
		position: absolute;
		z-index: 60;
		top: 100%;
		right: 0;
		margin: 4px 0 0;
		padding: 4px;
		list-style: none;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		box-shadow: 0 6px 20px rgb(0 0 0 / 18%);
	}
	.code {
		display: none;
		text-transform: uppercase;
		font-weight: 600;
	}
	/* The header of a phone has no room for a whole name. */
	@media (max-width: 640px) {
		.lang .name {
			display: none;
		}
		.lang .code {
			display: inline;
		}
	}
	.item[aria-current] {
		border-radius: 6px;
		background: var(--accent-soft);
		color: var(--accent);
		font-weight: 600;
	}
	.item {
		display: block;
		padding: 10px 16px;
		font-size: 14px;
		color: var(--ink);
		text-decoration: none;
		white-space: nowrap;
	}
	.item:hover {
		text-decoration: underline;
	}
</style>
