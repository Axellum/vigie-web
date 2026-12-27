<script module lang="ts">
	// When each code was sent, by its id: the page is drawn anew after each answer (a wrong code), and the wait for
	// another code goes on from the code sent, not from the answer. Written in the browser only (in an effect).
	const EXAMPLE = { fr: 'vous@exemple.fr', en: 'you@example.org' }; // vie-privee-ok
	const sentAt = new Map<string, number>();
</script>

<script lang="ts">
	import { onMount } from 'svelte';
	import { enhance } from '$app/forms';
	import { goto } from '$app/navigation';
	import { translator, type Key, inLang } from '#lib/i18n.js';
	import { passkeysBlocked, PasskeyProblem, signIn, type PasskeyFailure } from '#lib/passkey.js';

	// One door to sign in or to open an account: Google first, then a code by e-mail, then a passkey. The code is a second
	// screen of the same page (the answer of the action "code"); an account opened by it or by Google lands on the
	// account page with its welcome (/account?welcome).
	let { data, form } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));

	type Answer = {
		step?: 'email' | 'code';
		id?: string;
		email?: string;
		error?: string;
		left?: number;
		resent?: boolean;
	} | null;
	const answer = $derived(form as Answer);
	const onCode = $derived(answer?.step === 'code' && Boolean(answer.id));

	let busy = $state(false);
	let problem = $state<PasskeyFailure | null>(null);
	// The page's script is running: the passkey button works, and the code shows as six boxes.
	let ready = $state(false);
	onMount(() => {
		problem = passkeysBlocked();
		ready = true;
	});

	async function withPasskey() {
		busy = true;
		problem = null;
		try {
			await signIn();
			await goto('/account', { refreshAll: true });
		} catch (e) {
			problem = e instanceof PasskeyProblem ? e.code : 'refused';
		} finally {
			busy = false;
		}
	}

	const errorOf = (code: string | undefined, left?: number): string | null => {
		if (!code) return null;
		if (code === 'wrong') return left ? tr('signin.wrong', { n: String(left) }) : tr('signin.wrongLast');
		return tr(`signin.${code}` as Key);
	};
	const failed = $derived(errorOf(answer?.error, answer?.left) ?? errorOf(data.googleError ?? undefined));

	// The code: six digits typed, pasted or filled by the phone; sent by itself at the sixth.
	let code = $state('');
	const digits = $derived(code.replace(/\D/g, '').slice(0, 6));
	let focused = $state(false);
	let codeForm = $state<HTMLFormElement | null>(null);
	let checking = $state(false);
	$effect(() => {
		if (digits.length === 6 && !checking && codeForm) codeForm.requestSubmit();
	});

	// Another code can be asked for 45 seconds after the last one was sent.
	const codeId = $derived(answer?.id);
	let wait = $state(0);
	$effect(() => {
		if (!codeId) return;
		if (!sentAt.has(codeId)) sentAt.set(codeId, Date.now());
		const started = sentAt.get(codeId) ?? Date.now();
		const tick = () => (wait = Math.max(0, 45 - Math.floor((Date.now() - started) / 1000)));
		tick();
		const timer = setInterval(tick, 1000);
		return () => clearInterval(timer);
	});
	let sending = $state(false);

	const both = $derived(data.byGoogle && data.byEmail);
	const opensAccounts = $derived((data.byGoogle || data.byEmail) && data.signup === 'open');
</script>

<svelte:head>
	<title>Vigie · {onCode ? tr('code.title') : tr('login.title')}</title>
	<meta name="robots" content="noindex" />
</svelte:head>

<div class="page narrow">
	{#if onCode && answer}
		<h1>{tr('code.title')}</h1>
		<p>{tr('code.sentTo')} <b>{answer.email}</b>. {tr('code.valid')}</p>
		{#if answer.resent && !answer.error}<p class="note" role="status">{tr('code.resent')}</p>{/if}
		<form
			method="POST"
			action="?/verify"
			class="form"
			bind:this={codeForm}
			use:enhance={() => {
				checking = true;
				return async ({ result, update }) => {
					await update({ reset: false });
					// A refused code is cleared, so that the next one can be typed at once (and is not sent again).
					if (result.type === 'failure') code = '';
					checking = false;
				};
			}}
		>
			<input type="hidden" name="id" value={answer.id} />
			<input type="hidden" name="email" value={answer.email} />
			<label class="code" class:boxed={ready}>
				<span class="visually-hidden">{tr('code.label')}</span>
				<!-- svelte-ignore a11y_autofocus -->
				<input
					name="code"
					bind:value={code}
					onfocus={() => (focused = true)}
					onblur={() => (focused = false)}
					inputmode="numeric"
					autocomplete="one-time-code"
					maxlength="7"
					required
					autofocus
					class="input"
				/>
				{#if ready}
					<span class="boxes" aria-hidden="true">
						{#each [0, 1, 2, 3, 4, 5] as i (i)}
							<span class:active={focused && i === Math.min(digits.length, 5)}>{digits[i] ?? ''}</span>
						{/each}
					</span>
				{/if}
			</label>
			<button type="submit" class="btn" disabled={checking}>
				{checking ? tr('code.checking') : tr('code.submit')}
			</button>
		</form>
		{#if failed}<p class="error" role="alert">{failed}</p>{/if}
		<form
			method="POST"
			action="?/code"
			class="again muted small"
			use:enhance={() => {
				sending = true;
				return async ({ update }) => {
					await update({ reset: false });
					sending = false;
					code = '';
				};
			}}
		>
			<input type="hidden" name="id" value={answer.id} />
			<input type="hidden" name="email" value={answer.email} />
			<input type="hidden" name="resend" value="1" />
			{tr('code.notReceived')}
			<button type="submit" class="link" disabled={wait > 0 || sending}>{tr('code.resend')}</button>
			{#if wait > 0}{tr('code.resendIn', { s: String(wait) })}{/if}.
		</form>
		<p class="muted small"><a href="/login">{tr('code.change')}</a></p>
	{:else}
		<h1>{tr('login.door')}</h1>
		{#if data.deleted}<p class="note" role="status">{tr('login.deleted')}</p>{/if}
		{#if both}<p>{tr('login.lead')}</p>{/if}
		<div class="door">
			{#if data.byGoogle}
				<a class="btn google" href="/login/google" data-sveltekit-reload>
					<svg viewBox="0 0 48 48" width="20" height="20" aria-hidden="true">
						<path
							fill="#EA4335"
							d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"
						/>
						<path
							fill="#4285F4"
							d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"
						/>
						<path
							fill="#FBBC05"
							d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"
						/>
						<path
							fill="#34A853"
							d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"
						/>
					</svg>
					{tr('login.google')}
				</a>
			{/if}
			{#if both}<div class="or"><span></span>{tr('login.or')}<span></span></div>{/if}
			{#if data.byEmail}
				<form
					method="POST"
					action="?/code"
					class="form"
					use:enhance={() => {
						sending = true;
						return async ({ update }) => {
							await update({ reset: false });
							sending = false;
						};
					}}
				>
					<label class="form-field">
						<span>{tr('login.email')}</span>
						<input
							class="input"
							type="email"
							name="email"
							value={answer?.email ?? ''}
							autocomplete="email"
							placeholder={inLang(lang, EXAMPLE)}
							required
						/>
					</label>
					<button type="submit" class="btn wide" disabled={sending}>
						{sending ? tr('login.sending') : tr('login.sendCode')}
					</button>
				</form>
			{/if}
			<button
				type="button"
				class="btn wide"
				class:quiet={data.byGoogle || data.byEmail}
				onclick={withPasskey}
				disabled={!ready || busy || problem === 'insecure' || problem === 'unsupported'}
			>
				{busy ? tr('login.busy') : tr('login.button')}
			</button>
		</div>
		{#if failed}<p class="error" role="alert">{failed}</p>{/if}
		{#if problem}<p class="error" role="alert">{tr(`pk.${problem}`)}</p>{/if}
		{#if opensAccounts}
			<p class="muted small">{tr('login.autoCreate')} <a href="/privacy">{tr('login.whatKept')}</a>.</p>
		{:else if data.signup === 'full'}
			<p class="muted small">{tr('join.full')}</p>
		{:else if data.signup === 'invitation'}
			<p class="muted small">{tr('login.invitationOnly')}</p>
		{/if}
		<p class="muted small">{tr('login.lost')} <a href="/recover">{tr('login.useRecovery')}</a></p>
	{/if}
</div>

<style>
	.door {
		display: flex;
		flex-direction: column;
		gap: 14px;
		width: 100%;
		max-width: 360px;
	}
	.door .form {
		gap: 10px;
	}
	.wide {
		width: 100%;
		padding: 10px 14px;
	}
	/* Google's own button: white with its grey edge, or dark with its own, as Google's guidelines draw it. */
	.google {
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 10px;
		width: 100%;
		padding: 10px 14px;
		text-decoration: none;
		background: #ffffff;
		border-color: #747775;
		color: #1f1f1f;
	}
	:global(:root[data-theme='dark']) .google {
		background: #131314;
		border-color: #8e918f;
		color: #e3e3e3;
	}
	@media (prefers-color-scheme: dark) {
		:global(:root:not([data-theme='light'])) .google {
			background: #131314;
			border-color: #8e918f;
			color: #e3e3e3;
		}
	}
	.or {
		display: flex;
		align-items: center;
		gap: 10px;
		color: var(--muted);
		font-size: 14px;
	}
	.or span {
		flex: 1;
		border-top: 1px solid var(--line);
	}
	/* The code: one field (pasting and the phone's own filling work), drawn as six boxes once the script runs. */
	.code {
		position: relative;
		display: inline-block;
	}
	.code.boxed input {
		position: absolute;
		inset: 0;
		width: 100%;
		max-width: none;
		opacity: 0;
		cursor: text;
	}
	.code:not(.boxed) input {
		font-family: var(--font-data);
		font-size: 22px;
		letter-spacing: 0.3em;
		max-width: 12rem;
	}
	.boxes {
		display: flex;
		gap: 8px;
	}
	.boxes span {
		width: 44px;
		height: 54px;
		display: grid;
		place-items: center;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		font: 600 24px var(--font-data);
		color: var(--ink);
	}
	.boxes span.active {
		border-color: var(--accent);
		box-shadow: 0 0 0 1px var(--accent);
	}
	.again {
		margin: 0;
	}
	.link {
		font: inherit;
		background: none;
		border: none;
		padding: 0;
		color: var(--accent);
		text-decoration: underline;
		cursor: pointer;
	}
	.link:disabled {
		color: var(--muted);
		text-decoration: none;
		cursor: default;
	}
</style>
