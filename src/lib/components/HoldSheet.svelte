<script lang="ts">
	// A point held on the map (a double click, a right click or a long press, as on the Vigie card of Home Assistant): keep it
	// with a name, in this browser or in the account, or open it as a place. A kept place is then read at about 1 km, its rain of
	// the hour in steps of 5 minutes ($lib/placeState.svelte). Nothing is asked of the server until the person chooses.
	import { deserialize } from '$app/forms';
	import { follow, MAX_FOLLOWED, readFollowed, sameSpot, writeFollowed } from '#lib/followed.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { CARDINALS } from '#lib/langRules.js';
	import type { Place } from '#lib/near.js';
	import { number } from '#lib/format.js';

	let {
		lang,
		at,
		name: suggested = '',
		account = false,
		inAccount = false,
		radiusKm = 50,
		onopen,
		onkept,
		onclose
	}: {
		lang: Lang;
		/** The point held, rounded to about 100 m (3 decimals, as in the address of the page). */
		at: Place;
		/** A name to offer (the town the map names nearest to the point), which the person may change. */
		name?: string;
		/** The person is signed in: the point may be kept in the account too. */
		account?: boolean;
		/** The point is already one of the account's places: it is not added twice. */
		inAccount?: boolean;
		radiusKm?: number;
		onopen: (at: Place, name: string | null) => void;
		/** A place was kept (in this browser or in the account): the page reads its places again. */
		onkept: () => void;
		onclose: () => void;
	} = $props();

	const tr = $derived(translator(lang));
	// The point to about 100 m, as it is kept (the place's own format says a tenth of a degree only).
	const where = $derived(
		`${number(lang, Math.abs(at.lat), 3)}° ${CARDINALS[lang][at.lat < 0 ? 2 : 0]}, ${number(lang, Math.abs(at.lon), 3)}° ${
			CARDINALS[lang][at.lon < 0 ? 3 : 1]
		}`
	);
	// svelte-ignore state_referenced_locally
	let name = $state(suggested);
	let phase = $state<'idle' | 'busy' | 'kept' | 'keptAccount' | 'full' | 'accountFull' | 'failed'>('idle');
	const trimmed = $derived(name.trim().slice(0, 80));

	function keepHere() {
		const list = readFollowed();
		if (list.length >= MAX_FOLLOWED && !list.some((p) => sameSpot(p, at))) {
			phase = 'full';
			return;
		}
		// A place already followed keeps its radius and profile; only its name may change.
		const known = list.find((p) => sameSpot(p, at));
		const ok = writeFollowed(
			follow(list, {
				lat: at.lat,
				lon: at.lon,
				radiusKm: known?.radiusKm ?? radiusKm,
				name: trimmed || known?.name || null,
				profile: known?.profile ?? null
			})
		);
		phase = ok ? 'kept' : 'failed';
		if (ok) onkept();
	}

	async function keepInAccount() {
		phase = 'busy';
		const body = new FormData();
		body.set('name', trimmed || where);
		body.set('lat', String(at.lat));
		body.set('lon', String(at.lon));
		body.set('radiusKm', String(radiusKm));
		try {
			const response = await fetch('/me/places?/add', {
				method: 'POST',
				body,
				headers: { accept: 'application/json', 'x-sveltekit-action': 'true' }
			});
			const result = deserialize(await response.text());
			if (result.type === 'success') {
				phase = 'keptAccount';
				onkept();
			} else if (result.type === 'redirect') {
				// The session has ended: the sign-in page, as the account's pages do.
				location.href = result.location;
			} else if (
				result.type === 'failure' &&
				(result.data as { error?: string } | undefined)?.error === 'full'
			) {
				phase = 'accountFull';
			} else phase = 'failed';
		} catch {
			phase = 'failed';
		}
	}

	function onkey(event: KeyboardEvent) {
		if (event.key !== 'Escape' || event.defaultPrevented) return;
		event.preventDefault();
		onclose();
	}

	// The name takes the focus where there is a mouse (a phone would open its keyboard over the map): the sheet's title
	// otherwise. The focus goes back where it was when the sheet closes.
	let field = $state<HTMLInputElement | null>(null);
	let title = $state<HTMLHeadingElement | null>(null);
	$effect(() => {
		const before = document.activeElement as HTMLElement | null;
		if (matchMedia('(pointer: fine)').matches) field?.focus();
		else title?.focus();
		return () => {
			if (before?.isConnected) before.focus();
		};
	});
</script>

<svelte:window onkeydown={onkey} />

<div class="hold" role="dialog" aria-labelledby="hold-title" data-testid="hold-sheet">
	<header>
		<h2 id="hold-title" tabindex="-1" bind:this={title}>{tr('hold.title')}</h2>
		<button type="button" class="close" aria-label={tr('hold.close')} onclick={onclose}>×</button>
	</header>
	<p class="muted small data">{where}</p>
	<label>
		<span class="small">{tr('hold.name')}</span>
		<input type="text" bind:value={name} maxlength="80" autocomplete="off" bind:this={field} />
	</label>
	<div class="actions">
		<button type="button" class="primary" disabled={phase === 'busy'} onclick={keepHere}
			>{tr('hold.keep')}</button
		>
		{#if account && !inAccount}
			<button type="button" disabled={phase === 'busy'} onclick={keepInAccount}
				>{tr('hold.keepAccount')}</button
			>
		{/if}
		<button type="button" onclick={() => onopen(at, trimmed || null)}>{tr('hold.open')}</button>
	</div>
	<p class="small note" role="status">
		{#if phase === 'kept' || phase === 'keptAccount'}
			{tr(phase === 'kept' ? 'hold.kept' : 'hold.keptAccount')}
		{:else if phase === 'full'}
			{tr('hold.full', { n: MAX_FOLLOWED })}
		{:else if phase === 'accountFull'}
			{tr('hold.accountFull')}
		{:else if phase === 'failed'}
			{tr('hold.failed')}
		{:else if inAccount}
			{tr('hold.inAccount')}
		{:else}
			{tr('hold.hint')}
		{/if}
	</p>
</div>

<style>
	.hold {
		position: absolute;
		z-index: 6;
		left: 50%;
		bottom: calc(var(--map-foot, 0px) + 5.5rem);
		transform: translateX(-50%);
		width: min(22rem, calc(100% - 1.5rem));
		padding: 0.75rem 0.9rem;
		border: 1px solid var(--line);
		border-radius: 0.9rem;
		background: var(--surface);
		color: var(--text);
		box-shadow: 0 6px 24px rgb(0 0 0 / 0.22);
	}
	header {
		display: flex;
		align-items: center;
		justify-content: space-between;
	}
	h2 {
		margin: 0;
		font-size: 1rem;
	}
	.close {
		border: none;
		background: none;
		color: inherit;
		font-size: 1.4rem;
		line-height: 1;
		cursor: pointer;
		padding: 0 0.25rem;
	}
	p {
		margin: 0.2rem 0 0.5rem;
	}
	label {
		display: grid;
		gap: 0.2rem;
	}
	input {
		font: inherit;
		padding: 0.4rem 0.5rem;
		border: 1px solid var(--line);
		border-radius: 0.5rem;
		background: var(--bg, var(--surface));
		color: inherit;
	}
	.actions {
		display: flex;
		flex-wrap: wrap;
		gap: 0.4rem;
		margin-top: 0.6rem;
	}
	.actions button {
		font: inherit;
		font-weight: 600;
		padding: 0.4rem 0.75rem;
		border: 1px solid var(--line);
		border-radius: 999px;
		background: var(--surface);
		color: inherit;
		cursor: pointer;
	}
	.actions .primary {
		background: var(--accent);
		border-color: var(--accent);
		color: var(--surface);
	}
	.note {
		margin: 0.55rem 0 0;
		color: var(--muted);
	}
</style>
