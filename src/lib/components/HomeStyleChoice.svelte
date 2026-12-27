<script lang="ts">
	// The style of the home page, in the menu of the dock: the site's own blocks or one of the three styles of the app ($lib/homeStyle).
	import { onMount } from 'svelte';
	import { HOME_STYLE_NAMES, homeStyle } from '#lib/homeStyle.svelte.js';
	import { translator, type Lang } from '#lib/i18n.js';

	let { lang }: { lang: Lang } = $props();
	const tr = $derived(translator(lang));
	onMount(() => homeStyle.start());
</script>

<fieldset data-testid="home-style">
	<legend>{tr('homeStyle.title')}</legend>
	{#each HOME_STYLE_NAMES as { style, key } (key)}
		<label>
			<input
				type="radio"
				name="home-style"
				value={style ?? ''}
				checked={homeStyle.value === style}
				onchange={() => homeStyle.choose(style)}
			/>
			<span>{tr(key)}</span>
		</label>
	{/each}
</fieldset>

<style>
	fieldset {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 6px;
		margin: 6px 0 0;
		padding: 10px 6px 6px;
		border: 0;
		border-top: 1px solid var(--island-border-outer);
	}
	legend {
		float: left;
		grid-column: 1 / -1;
		padding: 0 6px;
		color: var(--island-muted);
		font-size: 13px;
	}
	label {
		position: relative;
		cursor: pointer;
	}
	input {
		position: absolute;
		inset: 0;
		margin: 0;
		opacity: 0;
		cursor: pointer;
	}
	span {
		display: grid;
		place-items: center;
		min-height: 40px;
		padding: 4px 10px;
		border: 1px solid var(--island-border-outer);
		border-radius: 10px;
		font-size: 14px;
		white-space: nowrap;
	}
	label:hover span {
		background: var(--island-bg-subtle);
	}
	input:checked + span {
		border-color: var(--accent);
		background: var(--accent-soft);
		color: var(--accent);
		font-weight: 600;
	}
	input:focus-visible + span {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
</style>
