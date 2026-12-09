<script lang="ts">
	import { creditInLang, creditLines } from '#lib/credits.js';
	import { translator, type Lang } from '#lib/i18n.js';

	let {
		lang,
		sourcesOpen = false,
		credits = [],
		disclaimers = [],
		ontogglesources,
		onclosesources
	}: {
		lang: Lang;
		sourcesOpen?: boolean;
		credits?: (string | null | undefined)[];
		disclaimers?: string[];
		ontogglesources: () => void;
		onclosesources: () => void;
	} = $props();

	const tr = $derived(translator(lang));

	const allLines = $derived(
		creditLines([...credits, tr('map.credit')]).map((line) => creditInLang(lang, line))
	);
	const uniqueDisclaimers = $derived([...new Set(disclaimers.map((d) => d.trim()).filter(Boolean))]);
	const summaryText = $derived(
		allLines.length > 0 ? tr('shell.sourcesCount', { count: allLines.length }) : tr('nav.sources')
	);
</script>

<div class="bottom-credits-bar" data-testid="bottom-credits-bar">
	<span class="disclaimer-short">{tr('shell.disclaimerShort')}</span>
	<span class="sep" aria-hidden="true">·</span>
	<span class="sources-summary">{summaryText}</span>
	<button
		type="button"
		class="sources-btn"
		data-testid="sources-popover-btn"
		aria-expanded={sourcesOpen}
		aria-controls="home-sources-popover"
		onclick={ontogglesources}
	>
		<span aria-hidden="true">ⓘ</span>
		<span>{tr('shell.sources')}</span>
	</button>
</div>

{#if sourcesOpen}
	<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
	<div class="modal-backdrop" onclick={onclosesources}>
		<div
			id="home-sources-popover"
			class="sources-popover"
			data-testid="sources-popover"
			role="dialog"
			aria-modal="true"
			aria-labelledby="home-sources-title"
			tabindex="-1"
			onclick={(e) => e.stopPropagation()}
		>
			<header class="modal-head">
				<h2 id="home-sources-title">{tr('sources.title')}</h2>
				<button type="button" class="close-btn" aria-label={tr('shell.close')} onclick={onclosesources}>
					<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 4l8 8M12 4l-8 8" /></svg>
				</button>
			</header>

			<div class="disclaimer-box" role="note">
				<p>{tr('site.disclaimer')}</p>
			</div>

			<p class="small muted">
				{tr('site.personal')} <a href="/about">{tr('nav.about')}</a> · {tr('site.app')}
				<a href="/testers">{tr('site.appLink')}</a>
			</p>

			<div class="credits">
				{#each allLines as line (line)}
					<p class="credit">{line}</p>
				{/each}
				{#each uniqueDisclaimers as d (d)}
					<p class="credit">{d}</p>
				{/each}
			</div>

			<footer class="modal-foot">
				<a class="all-link" href="/sources">{tr('shell.allSources')}</a>
			</footer>
		</div>
	</div>
{/if}

<style>
	.bottom-credits-bar {
		position: absolute;
		bottom: env(safe-area-inset-bottom, 0px);
		left: 0;
		right: 0;
		height: 24px;
		z-index: 20;
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 8px;
		padding: 0 10px;
		background: var(--island-bg);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border-top: 1px solid var(--island-border-outer, var(--island-border));
		color: var(--island-muted);
		font-size: 11.5px;
		line-height: 1;
		pointer-events: auto;
	}
	.disclaimer-short {
		min-width: 0;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.sep,
	.sources-summary {
		flex: none;
		white-space: nowrap;
	}
	@media (max-width: 520px) {
		.sep,
		.sources-summary {
			display: none;
		}
	}
	.sources-btn {
		flex: none;
		display: inline-flex;
		align-items: center;
		gap: 4px;
		padding: 2px 7px;
		border: 1px solid var(--island-border);
		border-radius: 999px;
		background: var(--island-bg-subtle);
		color: var(--island-ink);
		font-size: 11px;
		font-weight: 600;
		white-space: nowrap;
		cursor: pointer;
	}
	.sources-btn:hover {
		border-color: var(--island-accent);
		color: var(--island-accent);
	}
	.modal-backdrop {
		position: fixed;
		inset: 0;
		z-index: 45;
		background: rgba(12, 21, 27, 0.45);
		display: grid;
		place-items: center;
		padding: 16px;
		pointer-events: auto;
	}
	.sources-popover {
		width: min(560px, 100%);
		max-height: calc(100dvh - 48px);
		overflow-y: auto;
		padding: 16px;
		background: var(--island-bg-strong);
		backdrop-filter: var(--island-blur, none);
		-webkit-backdrop-filter: var(--island-blur, none);
		border: 1px solid var(--island-border-outer, var(--island-border));
		border-radius: var(--island-radius);
		box-shadow: var(--island-shadow);
		color: var(--island-ink);
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	.modal-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}
	.modal-head h2 {
		font-size: 19px;
	}
	.close-btn {
		flex: none;
		width: 30px;
		height: 30px;
		display: grid;
		place-items: center;
		border: 1px solid var(--island-border);
		border-radius: 50%;
		background: var(--island-bg-subtle);
		color: var(--island-ink);
		cursor: pointer;
	}
	.close-btn svg {
		width: 12px;
		height: 12px;
		stroke: currentColor;
		stroke-width: 2;
		stroke-linecap: round;
	}
	.disclaimer-box {
		padding: 9px 11px;
		border-radius: 10px;
		background: var(--island-bg-subtle);
		border: 1px solid var(--island-border);
		font-size: 13.5px;
		font-weight: 500;
	}
	.credits {
		display: flex;
		flex-direction: column;
		gap: 5px;
		border-top: 1px solid var(--island-border);
		padding-top: 10px;
	}
	.modal-foot {
		border-top: 1px solid var(--island-border);
		padding-top: 10px;
	}
	.all-link {
		font-size: 13.5px;
		font-weight: 600;
		color: var(--island-accent);
	}
</style>
