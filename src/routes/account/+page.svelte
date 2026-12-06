<script lang="ts">
	import { onMount } from 'svelte';
	import { enhance } from '$app/forms';
	import { goto, refreshAll } from '$app/navigation';
	import LevelPill from '#lib/components/LevelPill.svelte';
	import Time from '#lib/components/Time.svelte';
	import { countryName, translator, type Key } from '#lib/i18n.js';
	import { slug } from '#lib/transform.js';
	import { createPasskey, passkeysBlocked, PasskeyProblem, type PasskeyFailure } from '#lib/passkey.js';
	import { disablePush, enablePush, pushSupported, testPush, thisDevice } from '#lib/notifications.js';

	let { data, form } = $props();
	const lang = $derived(data.lang);
	const tr = $derived(translator(lang));
	// The codes of a set just made, shown once: they are in this answer and nowhere else.
	const recoveryCodes = $derived((form as { recoveryCodes?: string[] } | null)?.recoveryCodes ?? null);

	let busy = $state(false);
	let added = $state(false);
	let problem = $state<PasskeyFailure | null>(null);
	let blocked = $state(false);
	onMount(() => (blocked = passkeysBlocked() !== null));

	async function addPasskey() {
		busy = true;
		problem = null;
		added = false;
		try {
			await createPasskey({});
			added = true;
			// From the welcome, the account page itself once the passkey is made.
			if (data.welcome) await goto('/account', { replaceState: true, refreshAll: true });
			else await refreshAll();
		} catch (e) {
			problem = e instanceof PasskeyProblem ? e.code : 'refused';
		} finally {
			busy = false;
		}
	}

	// Notifications on this device: what the browser can do, and whether the server knows this device.
	let canPush = $state(true);
	let deviceId = $state<string | null>(null);
	let pushBusy = $state(false);
	let pushNote = $state<Key | null>(null);
	onMount(async () => {
		canPush = pushSupported();
		if (canPush && data.push.publicKey) deviceId = await thisDevice();
	});

	async function pushAction(run: () => Promise<Key | null>) {
		pushBusy = true;
		pushNote = null;
		try {
			pushNote = await run();
			deviceId = await thisDevice();
			await refreshAll();
		} finally {
			pushBusy = false;
		}
	}
	const turnOn = () =>
		pushAction(async () => {
			const result = await enablePush(data.push.publicKey ?? '');
			return result === 'ok' ? null : result === 'denied' ? 'push.denied' : 'push.failed';
		});
	const turnOff = () => pushAction(async () => (await disablePush(), null));
	const sendTest = () => pushAction(async () => ((await testPush()) ? 'push.testSent' : 'push.testFailed'));

	// The code the Android app shows, filled in when the app opened this page (`#link=XXXX-XXXX`): the address part
	// after `#` never reaches the server.
	let appCode = $state('');
	onMount(() => {
		const m = /^#link=([0-9A-Za-z-]+)$/.exec(window.location.hash);
		if (m) {
			appCode = m[1];
			document.getElementById('app')?.scrollIntoView({ block: 'center' });
		}
	});
	const appLinked = $derived((form as { appLinked?: boolean } | null)?.appLinked ?? false);
	const appLinkError = $derived.by((): Key | null => {
		const code = (form as { appLinkError?: string } | null)?.appLinkError;
		return code === 'rate' ? 'push.app.rate' : code === 'invalid' ? 'push.app.invalid' : null;
	});

	// The address of the account: a code sent to the new one, then typed here.
	type EmailAnswer = {
		emailStep?: 'code';
		emailId?: string;
		emailTo?: string;
		emailError?: string;
		emailLeft?: number;
		emailSaved?: boolean;
		nameSaved?: boolean;
		nameError?: boolean;
	} | null;
	const emailAnswer = $derived(form as EmailAnswer);
	const emailError = $derived.by((): string | null => {
		const code = emailAnswer?.emailError;
		if (!code) return null;
		if (code === 'wrong')
			return emailAnswer?.emailLeft
				? tr('signin.wrong', { n: String(emailAnswer.emailLeft) })
				: tr('signin.wrongLast');
		return tr(`signin.${code}` as Key);
	});
	// The last passkey can go when the account has an address to sign in with.
	const canRemove = $derived(data.passkeys.length > 1 || Boolean(data.user.email));

	const formError = $derived.by((): Key | null => {
		const code = (form as { error?: string } | null)?.error;
		if (code === 'confirm') return 'account.deleteMissing';
		if (code === 'last' || code === 'unknown') return `pk.${code}`;
		if (code?.startsWith('zone.')) return `zones.err.${code.slice(5)}` as Key;
		return null;
	});

	// Subscription section helpers.
	let subCode = $state('');
	const subAnswer = $derived(
		form as {
			subCodeRedeemed?: { plan: string; periodEnd: number };
			subCodeError?: string;
			sessionRevoked?: boolean;
			otherSessionsRevoked?: number;
			sessionError?: string;
		} | null
	);
	const planLabel = (code: string): string =>
		code === 'free' || code === 'member' ? tr(`sub.plan.${code}` as Key) : code;
	const subCodeError = $derived.by((): Key | null => {
		const code = subAnswer?.subCodeError;
		if (!code) return null;
		if (
			code === 'invalid' ||
			code === 'used' ||
			code === 'provider' ||
			code === 'other_plan' ||
			code === 'rate'
		)
			return `sub.err.${code}` as Key;
		return 'sub.err.invalid';
	});
	const subLimits = $derived.by((): string[] => {
		const out: string[] = [];
		const l = data.subscription.limits;
		if (l.places !== undefined) out.push(tr('sub.limit.places', { n: String(l.places) }));
		if (l.beaches !== undefined) out.push(tr('sub.limit.beaches', { n: String(l.beaches) }));
		if (l.ski_areas !== undefined) out.push(tr('sub.limit.ski_areas', { n: String(l.ski_areas) }));
		return out;
	});
	const otherSessionsCount = $derived(data.sessions.filter((s) => !s.current).length);
	function formatSpan(days: number | null, months: number | null): string | null {
		if (months !== null) return tr('sub.span.months', { n: months > 0 ? `+${months}` : String(months) });
		if (days !== null) return tr('sub.span.days', { n: days > 0 ? `+${days}` : String(days) });
		return null;
	}

	type Zone = (typeof data.zones)[number];
	const fmt = (v: number | null) => (v == null ? '–' : v.toFixed(3));
	function describe(z: Zone): string {
		switch (z.kind) {
			case 'circle':
				return tr('zones.describe.circle', { km: z.radiusKm ?? '–', lat: fmt(z.lat), lon: fmt(z.lon) });
			case 'polygon':
				return tr('zones.describe.polygon', { n: z.corners?.length ?? 0 });
			case 'country':
				return tr('zones.describe.country', { country: countryName(lang, z.country ?? '') });
			case 'area':
				return tr('zones.describe.area', { area: z.area ?? '', country: countryName(lang, z.country ?? '') });
		}
	}
	function view(z: Zone): string | null {
		if (z.kind === 'circle')
			return `/near#${z.lat},${z.lon},${z.radiusKm}${z.profile ? `,${z.profile}` : ''}`;
		if (z.kind === 'polygon') return `/account/zones/${z.id}`;
		if (!z.country || !data.served.includes(z.country)) return null;
		const cc = z.country.toLowerCase();
		return z.kind === 'area' && z.area ? `/country/${cc}/${slug(z.area)}` : `/country/${cc}`;
	}
	const rules = (z: Zone) =>
		[
			tr(`zones.level.${z.minLevel}` as Key),
			z.kinds.map((k) => tr(`cat.${k}` as Key)).join(', '),
			...(z.profile ? [tr('zones.profileIs', { profile: tr(`profile.${z.profile}` as Key) })] : [])
		].join(' · ');
</script>

<svelte:head>
	<title>Vigie · {tr('account.title')}</title>
	<meta name="robots" content="noindex" />
</svelte:head>

<div class="page narrow">
	{#if data.welcome}
		<h1>{tr('welcome.title')}</h1>
		<p class="note" role="status">
			{data.welcome === 'google' ? tr('welcome.createdGoogle') : tr('welcome.created')}
		</p>
		<!-- The welcome stays in the address the form lands on (?/rename&welcome), with or without JavaScript. -->
		<form
			method="POST"
			action={data.welcome === 'google' ? '?/rename&welcome=google' : '?/rename&welcome'}
			class="form"
			use:enhance={() =>
				({ update }) =>
					update({ reset: false })}
		>
			<label class="form-field">
				<span>{tr('welcome.name')}</span>
				<input
					class="input"
					name="name"
					value={data.user.name}
					maxlength="60"
					autocomplete="nickname"
					required
				/>
				<span class="muted small">{tr('welcome.nameHelp')}</span>
			</label>
			<button type="submit" class="btn quiet">{tr('welcome.save')}</button>
			{#if emailAnswer?.nameSaved}<p role="status">{tr('welcome.saved')}</p>{/if}
			{#if emailAnswer?.nameError}<p class="error" role="alert">{tr('pk.name')}</p>{/if}
		</form>
		{#if data.passkeys.length === 0}
			<div class="card stack offer">
				<b>{tr('welcome.passkeyTitle')}</b>
				<span class="muted small">{tr('welcome.passkeyText')}</span>
				<div class="btn-row">
					<button type="button" class="btn" onclick={addPasskey} disabled={busy || blocked}>
						{busy ? tr('join.busy') : tr('welcome.addPasskey')}
					</button>
					<a class="btn quiet" href="/account" data-sveltekit-replacestate>{tr('welcome.later')}</a>
				</div>
				{#if problem}<p class="error" role="alert">{tr(`pk.${problem}`)}</p>{/if}
			</div>
		{:else}
			<p><a class="btn" href="/account" data-sveltekit-replacestate>{tr('account.title')}</a></p>
		{/if}
	{:else}
		<header class="intro">
			<p class="eyebrow">{tr('account.title')}</p>
			<h1>{data.user.name}</h1>
			{#if data.user.email}<p class="muted">{data.user.email}</p>{/if}
			<p class="muted small">{tr('account.since')} <Time {lang} unix={data.user.createdAt} /></p>
		</header>

		<section class="card stack" id="subscription">
			<h2>{tr('sub.title')}</h2>
			<div class="sub-head">
				<span class="sub-plan">{planLabel(data.subscription.plan)}</span>
				{#if data.subscription.live}
					<span class="muted small">
						{tr(`sub.status.${data.subscription.live.status}` as Key)} ·
						{tr(`sub.source.${data.subscription.live.source}` as Key)}
					</span>
				{/if}
			</div>
			{#if data.subscription.live && data.subscription.until}
				<p>
					{data.subscription.live.status === 'past_due' ? tr('sub.graceUntil') : tr('sub.until')}
					<b><Time {lang} unix={data.subscription.until} /></b>
					{#if data.subscription.daysLeft !== null}
						<span class="muted small">
							· {data.subscription.daysLeft === 1
								? tr('sub.daysLeftOne')
								: tr('sub.daysLeftMany', { n: String(data.subscription.daysLeft) })}
						</span>
					{/if}
				</p>
				{#if data.subscription.live.autoRenew}
					<p class="muted small">
						{data.subscription.live.cancelAtPeriodEnd ? tr('sub.stopsAtEnd') : tr('sub.autoRenew')}
					</p>
				{/if}
			{/if}
			{#if !data.subscription.enforced}
				<p class="note">{tr('sub.freePeriod')}</p>
			{/if}
			<div class="stack">
				<h3>{data.subscription.enforced ? tr('sub.includes') : tr('sub.includesFuture')}</h3>
				{#if subLimits.length}
					<ul class="sub-limits">
						{#each subLimits as item (item)}<li>{item}</li>{/each}
					</ul>
				{:else}
					<p class="small">{tr('sub.unlimited')}</p>
				{/if}
			</div>
			<form
				method="POST"
				action="?/redeemCode"
				class="stack"
				use:enhance={() =>
					async ({ result, update }) => {
						await update();
						if (result.type === 'success') subCode = '';
					}}
			>
				<h3>{tr('sub.codeTitle')}</h3>
				<label class="form-field">
					<span>{tr('sub.codeLabel')}</span>
					<input
						class="input"
						type="text"
						name="code"
						bind:value={subCode}
						maxlength="40"
						placeholder="XXXX-XXXX-XXXX"
						autocomplete="off"
						autocapitalize="characters"
						spellcheck="false"
						required
					/>
					<span class="muted small">{tr('sub.codeHelp')}</span>
				</label>
				<div><button type="submit" class="btn quiet">{tr('sub.codeSubmit')}</button></div>
			</form>
			{#if subAnswer?.subCodeRedeemed}
				<p role="status">
					{tr('sub.codeRedeemed', { plan: planLabel(subAnswer.subCodeRedeemed.plan) })}
					<b><Time {lang} unix={subAnswer.subCodeRedeemed.periodEnd} /></b>.
				</p>
			{/if}
			{#if subCodeError}<p class="error" role="alert">{tr(subCodeError)}</p>{/if}
			{#if data.subscription.events.length}
				<div class="stack">
					<h3>{tr('sub.historyTitle')}</h3>
					<ul class="sub-history">
						{#each data.subscription.events as ev (ev.id)}
							{@const span = formatSpan(ev.days, ev.months)}
							<li>
								<p>
									<b>{tr(`sub.event.${ev.kind}` as Key)}</b>
									{#if span}<span class="muted small"> ({span})</span>{/if}
								</p>
								<p class="muted small">
									<Time {lang} unix={ev.at} /> · {tr(`sub.actor.${ev.actor}` as Key)}
									{#if ev.periodEnd}
										· {tr('sub.until')} <Time {lang} unix={ev.periodEnd} />
									{/if}
								</p>
								{#if ev.note}<p class="muted small">{ev.note}</p>{/if}
							</li>
						{/each}
					</ul>
				</div>
			{/if}
		</section>

		<section class="card stack" id="zones">
			<h2>{tr('zones.title')}</h2>
			{#if !data.push.publicKey}<p class="note">{tr('zones.notYet')}</p>{/if}
			{#if data.zones.length}
				<ul class="zones">
					{#each data.zones as z (z.id)}
						<li>
							<div>
								<p><b>{z.name}</b></p>
								<p class="small">{describe(z)}</p>
								<p class="muted small">{rules(z)}</p>
							</div>
							<div class="btn-row">
								{#if view(z)}<a href={view(z)}>{tr('zones.view')}</a>{/if}
								<form method="POST" action="?/removeZone" use:enhance>
									<input type="hidden" name="id" value={z.id} />
									<button type="submit" class="btn quiet">{tr('zones.remove')}</button>
								</form>
							</div>
						</li>
					{/each}
				</ul>
			{:else}
				<p class="muted">{tr('zones.none')}</p>
			{/if}
			{#if (form as { zoneRemoved?: boolean } | null)?.zoneRemoved}<p role="status">
					{tr('zones.removed')}
				</p>{/if}
			{#if data.zones.length < data.maxZones}
				<div><a class="btn" href="/account/zones/new">{tr('zones.add')}</a></div>
			{:else}
				<p class="muted small">{tr('zones.full', { n: data.maxZones })}</p>
			{/if}
		</section>

		<section class="card stack" id="notifications">
			<h2>{tr('push.title')}</h2>
			{#if !data.push.publicKey && !data.push.appLink}
				<p class="muted">{tr('push.off')}</p>
			{:else}
				{#if data.push.publicKey}
					<p>{tr('push.intro')}</p>
					{#if !canPush}
						<p class="note">{tr('push.unsupported')}</p>
					{:else}
						{#if deviceId}<p role="status">{tr('push.enabled')}</p>{/if}
						<div class="btn-row">
							{#if deviceId}
								<button type="button" class="btn" onclick={sendTest} disabled={pushBusy}
									>{tr('push.test')}</button
								>
								<button type="button" class="btn quiet" onclick={turnOff} disabled={pushBusy}
									>{tr('push.disable')}</button
								>
							{:else}
								<button type="button" class="btn" onclick={turnOn} disabled={pushBusy}
									>{pushBusy ? tr('join.busy') : tr('push.enable')}</button
								>
							{/if}
						</div>
						{#if pushNote}<p role={pushNote === 'push.testSent' ? 'status' : 'alert'}>{tr(pushNote)}</p>{/if}
					{/if}
				{/if}
				{#if data.push.appLink}
					<form
						method="POST"
						action="?/linkApp"
						class="stack"
						id="app"
						use:enhance={() =>
							async ({ result, update }) => {
								await update();
								if (result.type === 'success') appCode = '';
							}}
					>
						<h3>{tr('push.app.title')}</h3>
						<p class="small">{tr('push.app.intro')}</p>
						<label class="form-field">
							<span>{tr('push.app.code')}</span>
							<input
								class="input"
								type="text"
								name="code"
								bind:value={appCode}
								maxlength="24"
								placeholder="XXXX-XXXX"
								autocomplete="off"
								autocapitalize="characters"
								spellcheck="false"
								required
							/>
						</label>
						<div><button type="submit" class="btn">{tr('push.app.link')}</button></div>
					</form>
					{#if appLinked}<p role="status">{tr('push.app.linked')}</p>{/if}
					{#if appLinkError}<p role="alert">{tr(appLinkError)}</p>{/if}
				{/if}
				<h3>{tr('push.devices')}</h3>
				{#if data.push.devices.length}
					<ul class="keys">
						{#each data.push.devices as d (d.id)}
							<li>
								<div>
									<p>
										{d.service ? tr('push.device', { service: d.service }) : tr('push.deviceApp')}
										<Time {lang} unix={d.createdAt} />
										{#if d.id === deviceId}<span class="muted small">· {tr('push.thisDevice')}</span>{/if}
									</p>
									{#if d.lastSentAt}<p class="muted small">
											{tr('push.lastSent')} : <Time {lang} unix={d.lastSentAt} />
										</p>{/if}
								</div>
								<form method="POST" action="?/removeDevice" use:enhance>
									<input type="hidden" name="id" value={d.id} />
									<button type="submit" class="btn quiet">{tr('account.remove')}</button>
								</form>
							</li>
						{/each}
					</ul>
				{:else}
					<p class="muted">{tr('push.noDevice')}</p>
				{/if}
				<form method="POST" action="?/quiet" use:enhance class="stack">
					<label class="check"
						><input type="checkbox" name="quiet" checked={data.push.quietHours} /> {tr('push.quiet')}</label
					>
					<div><button type="submit" class="btn quiet">{tr('push.save')}</button></div>
				</form>
				{#if (form as { quietSaved?: boolean } | null)?.quietSaved}<p role="status">
						{tr('push.saved')}
					</p>{/if}
			{/if}
		</section>

		<section class="card stack" id="history">
			<h2>{tr('push.history')}</h2>
			{#if data.alerts.length}
				<ul class="history">
					{#each data.alerts as a, i (i)}
						<li>
							<LevelPill {lang} level={a.level} />
							<div>
								<p><a href={a.url}>{a.title}</a></p>
								<p class="muted small">
									{a.zone} · <Time {lang} unix={a.matchedAt} /> · {tr(`push.outcome.${a.outcome}` as Key)}
								</p>
							</div>
						</li>
					{/each}
				</ul>
			{:else}
				<p class="muted">{tr('push.historyNone')}</p>
			{/if}
		</section>

		<section class="card stack" id="email">
			<h2>{tr('email.title')}</h2>
			{#if data.user.email}
				<p><b>{data.user.email}</b></p>
				<p class="muted small">{tr('email.help')}</p>
			{:else}
				<p class="note">{tr('email.none')}</p>
			{/if}
			{#if data.byEmail}
				{#if emailAnswer?.emailStep === 'code'}
					<p>{tr('code.sentTo')} <b>{emailAnswer.emailTo}</b>. {tr('code.valid')}</p>
					<form method="POST" action="?/emailVerify" class="form" use:enhance>
						<input type="hidden" name="id" value={emailAnswer.emailId} />
						<input type="hidden" name="email" value={emailAnswer.emailTo} />
						<label class="form-field">
							<span>{tr('code.label')}</span>
							<input
								class="input digits"
								name="code"
								inputmode="numeric"
								autocomplete="one-time-code"
								maxlength="7"
								required
							/>
						</label>
						<div class="btn-row">
							<button type="submit" class="btn">{tr('email.confirm')}</button>
							<a href="/account#email">{tr('code.change')}</a>
						</div>
					</form>
				{:else}
					<form
						method="POST"
						action="?/emailCode"
						class="form"
						use:enhance={() =>
							({ update }) =>
								update({ reset: false })}
					>
						<label class="form-field">
							<span>{data.user.email ? tr('email.new') : tr('email.add')}</span>
							<input
								class="input"
								type="email"
								name="email"
								value={emailAnswer?.emailTo ?? ''}
								autocomplete="email"
								required
							/>
						</label>
						<button type="submit" class="btn quiet">{tr('login.sendCode')}</button>
					</form>
				{/if}
				{#if emailAnswer?.emailSaved}<p role="status">{tr('email.saved')}</p>{/if}
				{#if emailError}<p class="error" role="alert">{emailError}</p>{/if}
			{/if}
		</section>

		<section class="card stack">
			<h2>{tr('account.passkeys')}</h2>
			{#if data.passkeys.length === 0}<p class="muted">{tr('account.noPasskey')}</p>{/if}
			<ul class="keys">
				{#each data.passkeys as key (key.id)}
					<li>
						<div>
							<p>
								{tr('account.passkeyCreated')}
								<Time {lang} unix={key.createdAt} />
								{#if key.backedUp}<span class="muted small">· {tr('account.synced')}</span>{/if}
							</p>
							<p class="muted small">
								{tr('account.passkeyUsed')} :
								{#if key.lastUsedAt}<Time {lang} unix={key.lastUsedAt} />{:else}{tr('account.never')}{/if}
							</p>
						</div>
						{#if canRemove}
							<form method="POST" action="?/removePasskey" use:enhance>
								<input type="hidden" name="id" value={key.id} />
								<button type="submit" class="btn quiet">{tr('account.remove')}</button>
							</form>
						{/if}
					</li>
				{/each}
			</ul>
			<div class="btn-row">
				<button type="button" class="btn" onclick={addPasskey} disabled={busy || blocked}>
					{busy ? tr('join.busy') : tr('account.add')}
				</button>
			</div>
			{#if added}<p role="status">{tr('account.added')}</p>{/if}
			{#if (form as { removed?: boolean } | null)?.removed}<p role="status">{tr('account.removed')}</p>{/if}
			{#if problem}<p class="error" role="alert">{tr(`pk.${problem}`)}</p>{/if}
			<p class="muted small">{tr('account.lostHelp')}</p>
		</section>

		<section class="card stack" id="sessions">
			<h2>{tr('sessions.title')}</h2>
			<p class="muted small">{tr('sessions.intro')}</p>
			<ul class="sessions">
				{#each data.sessions as s (s.id)}
					<li>
						<div>
							<p>
								<b>{tr(`sessions.kind.${s.kind}` as Key)}</b>
								{#if s.label}<span> · {s.label}</span>{/if}
								{#if s.current}<span class="muted small"> · {tr('sessions.current')}</span>{/if}
							</p>
							<p class="muted small">
								{tr('sessions.created')}
								<Time {lang} unix={s.createdAt} /> ·
								{tr('sessions.lastUsed')} : <Time {lang} unix={s.lastUsedAt} />
							</p>
							<p class="muted small">
								{tr('sessions.expires')}
								<Time {lang} unix={s.expiresAt} />
							</p>
						</div>
						{#if !s.current}
							<form method="POST" action="?/revokeSession" use:enhance>
								<input type="hidden" name="id" value={s.id} />
								<button type="submit" class="btn quiet">{tr('sessions.revoke')}</button>
							</form>
						{/if}
					</li>
				{/each}
			</ul>
			{#if otherSessionsCount > 0}
				<form method="POST" action="?/revokeOtherSessions" use:enhance>
					<button type="submit" class="btn quiet">{tr('sessions.revokeOthers')}</button>
				</form>
			{/if}
			{#if subAnswer?.sessionRevoked}<p role="status">{tr('sessions.revoked')}</p>{/if}
			{#if subAnswer?.otherSessionsRevoked}
				<p role="status">
					{tr('sessions.othersRevoked', { n: String(subAnswer.otherSessionsRevoked) })}
				</p>
			{/if}
			{#if subAnswer?.sessionError}<p class="error" role="alert">{tr('sessions.unknown')}</p>{/if}
		</section>

		<section class="card stack" id="recovery">
			<h2>{tr('recovery.title')}</h2>
			{#if recoveryCodes}
				<p class="note" role="status">{tr('recovery.shownOnce')}</p>
				<ol class="codes">
					{#each recoveryCodes as code (code)}<li><code>{code}</code></li>{/each}
				</ol>
			{:else if data.recovery.remaining === 0}
				<!-- Without a recovery code, an account with an address still signs in by a code: a note, not an alarm. -->
				{#if data.user.email}
					<p class="note" role="status">{tr('recovery.noneWithEmail')}</p>
				{:else}
					<p class="note" role="alert">{tr('recovery.none')}</p>
				{/if}
			{:else}
				<p>
					{tr('recovery.left', { n: String(data.recovery.remaining), total: String(data.recovery.size) })}
				</p>
			{/if}
			<p class="muted small">{tr('recovery.help')}</p>
			<form method="POST" action="?/recoveryCodes" use:enhance>
				<button type="submit" class="btn">
					{data.recovery.total === 0 ? tr('recovery.make') : tr('recovery.remake')}
				</button>
			</form>
			{#if data.recovery.total > 0 && !recoveryCodes}<p class="muted small">
					{tr('recovery.remakeHelp')}
				</p>{/if}
		</section>

		<section class="card stack">
			<h2>{tr('account.data')}</h2>
			<p>
				<a href="/account/export.json" download>{tr('account.export')}</a> ·
				<a href="/privacy">{tr('nav.privacy')}</a>
			</p>
			<form method="POST" action="?/logout">
				<button type="submit" class="btn quiet">{tr('account.logout')}</button>
			</form>
		</section>

		<section class="card stack danger">
			<h2>{tr('account.delete')}</h2>
			<p>{tr('account.deleteHelp')}</p>
			<form method="POST" action="?/delete" class="stack">
				<label class="check"
					><input type="checkbox" name="confirm" value="yes" /> {tr('account.deleteConfirm')}</label
				>
				<div><button type="submit" class="btn danger">{tr('account.delete')}</button></div>
			</form>
		</section>
		{#if formError}<p class="error" role="alert">{tr(formError)}</p>{/if}
	{/if}
</div>

<style>
	.intro {
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.zones {
		list-style: none;
		margin: 0;
		padding: 0;
	}
	.zones li {
		display: flex;
		justify-content: space-between;
		align-items: center;
		flex-wrap: wrap;
		gap: 8px 12px;
		padding: 10px 0;
		border-bottom: 1px solid var(--line);
	}
	.zones li > div:first-child {
		min-width: 0;
		overflow-wrap: anywhere;
	}
	a.btn {
		display: inline-block;
		text-decoration: none;
	}
	.keys {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
	}
	.keys li {
		display: flex;
		justify-content: space-between;
		align-items: center;
		gap: 12px;
		padding: 10px 0;
		border-bottom: 1px solid var(--line);
	}
	.history {
		list-style: none;
		margin: 0;
		padding: 0;
	}
	.history li {
		display: flex;
		align-items: flex-start;
		gap: 10px;
		padding: 10px 0;
		border-bottom: 1px solid var(--line);
	}
	.history li > div {
		min-width: 0;
		overflow-wrap: anywhere;
	}
	.codes {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(15rem, 1fr));
		gap: 6px 16px;
	}
	.codes code {
		font-family: var(--font-data);
		font-size: 1rem;
		letter-spacing: 0.04em;
		user-select: all;
	}
	.check {
		display: flex;
		gap: 8px;
		align-items: center;
	}
	.danger {
		border-color: var(--sev-red);
	}
	.offer {
		max-width: 360px;
	}
	.digits {
		font-family: var(--font-data);
		font-size: 20px;
		letter-spacing: 0.25em;
		max-width: 12rem;
	}
	.sub-head {
		display: flex;
		align-items: baseline;
		flex-wrap: wrap;
		gap: 8px 12px;
	}
	.sub-plan {
		font-size: 1.15rem;
		font-weight: 600;
	}
	.sub-limits {
		margin: 0;
		padding-left: 1.2rem;
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.sub-history,
	.sessions {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
	}
	.sub-history li {
		padding: 8px 0;
		border-bottom: 1px solid var(--line);
	}
	.sessions li {
		display: flex;
		justify-content: space-between;
		align-items: center;
		flex-wrap: wrap;
		gap: 8px 12px;
		padding: 10px 0;
		border-bottom: 1px solid var(--line);
	}
	.sessions li > div:first-child {
		min-width: 0;
		overflow-wrap: anywhere;
	}
</style>
