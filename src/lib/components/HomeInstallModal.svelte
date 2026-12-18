<script lang="ts">
	import { translator, type Lang } from '#lib/i18n.js';

	let {
		lang,
		open = false,
		canPrompt = false,
		onpromptinstall,
		onclose
	}: {
		lang: Lang;
		open?: boolean;
		canPrompt?: boolean;
		onpromptinstall?: () => void;
		onclose: () => void;
	} = $props();

	const tr = $derived(translator(lang));
	// A modal dialog takes the focus as it opens (the button that opened it was in a menu, gone with it): the keyboard is then
	// in the sheet, and Escape gives the focus back to the menu's button (src/routes/+page.svelte).
	let dialog = $state<HTMLDivElement>();
	$effect(() => {
		if (open) dialog?.focus();
	});
</script>

{#if open}
	<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
	<div class="modal-backdrop" onclick={onclose}>
		<div
			class="install-modal"
			data-testid="install-pwa-modal"
			role="dialog"
			aria-modal="true"
			aria-labelledby="home-install-title"
			tabindex="-1"
			bind:this={dialog}
			onclick={(e) => e.stopPropagation()}
		>
			<header class="modal-head">
				<h2 id="home-install-title">{tr('shell.installTitle')}</h2>
				<button type="button" class="close-btn" aria-label={tr('shell.close')} onclick={onclose}>
					<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 4l8 8M12 4l-8 8" /></svg>
				</button>
			</header>

			<p class="desc">{tr('shell.installDesc')}</p>

			{#if canPrompt && onpromptinstall}
				<button type="button" class="prompt-btn" onclick={onpromptinstall}>
					{tr('shell.installPrompt')}
				</button>
			{/if}

			<ul class="steps">
				<li>{tr('shell.installDesktop')}</li>
				<li>{tr('shell.installAndroid')}</li>
				<li>{tr('shell.installIos')}</li>
			</ul>

			<p class="small muted">
				{tr('shell.installNativeHint')} <a href="/testers">{tr('site.appLink')}</a>
			</p>

			<section class="shortcuts" aria-labelledby="home-shortcuts-title">
				<h3 id="home-shortcuts-title" class="eyebrow">{tr('shell.shortcuts.title')}</h3>
				<ul class="shortcut-list">
					<li><kbd>Esc</kbd><span>{tr('shell.shortcuts.close')}</span></li>
					<li><kbd>F</kbd><span>{tr('shell.shortcuts.pureMap')}</span></li>
					<li><kbd>/</kbd><span>{tr('shell.shortcuts.search')}</span></li>
					<li><kbd>Space</kbd><span>{tr('shell.shortcuts.playPause')}</span></li>
					<li><kbd>←</kbd><kbd>→</kbd><span>{tr('shell.shortcuts.stepTime')}</span></li>
				</ul>
			</section>
		</div>
	</div>
{/if}

<style>
	.modal-backdrop {
		position: fixed;
		inset: 0;
		z-index: 40;
		background: rgba(12, 21, 27, 0.45);
		display: grid;
		place-items: center;
		padding: 16px;
		pointer-events: auto;
	}
	.install-modal {
		width: min(460px, 100%);
		max-height: calc(100dvh - 48px);
		overflow-y: auto;
		padding: 16px;
		background: var(--island-bg-strong);
		border: 1px solid var(--island-border);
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
	.desc {
		font-size: 14px;
	}
	.prompt-btn {
		align-self: flex-start;
		padding: 8px 14px;
		border: 0;
		border-radius: 10px;
		background: var(--island-accent);
		color: var(--island-accent-ink);
		font-size: 14px;
		font-weight: 600;
		cursor: pointer;
	}
	.steps {
		margin: 0;
		padding-left: 18px;
		display: flex;
		flex-direction: column;
		gap: 6px;
		font-size: 13.5px;
	}
	.shortcuts {
		border-top: 1px solid var(--island-border);
		padding-top: 10px;
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.shortcut-list {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: 6px;
		font-size: 13px;
	}
	.shortcut-list li {
		display: flex;
		align-items: center;
		gap: 8px;
	}
	kbd {
		display: inline-block;
		padding: 2px 6px;
		border: 1px solid var(--island-border);
		border-radius: 5px;
		background: var(--island-bg-subtle);
		font-family: var(--font-data);
		font-size: 11.5px;
		font-weight: 600;
	}
</style>
