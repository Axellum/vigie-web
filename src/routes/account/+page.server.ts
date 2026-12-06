import { error, fail, redirect } from '@sveltejs/kit';
import {
	cleanName,
	closeSession,
	deleteUser,
	listSessions,
	revokeOtherSessions,
	revokeSession,
	sessionUser
} from '#lib/server/accounts.js';
import { AppLinkError, claimAppLink, linkTries } from '#lib/server/appLinks.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { checkCode, codeChecks, codeRequests, sendCode } from '#lib/server/emailCodes.js';
import { fcmEnabled } from '#lib/server/fcm.js';
import { listZoneAlerts } from '#lib/server/notify.js';
import { PasskeyError, removePasskey } from '#lib/server/passkeys.js';
import { listDevices, vapidPublicKey } from '#lib/server/push.js';
import { makeRecoveryCodes, recoveryStatus, RECOVERY_CODES } from '#lib/server/recovery.js';
import { SignInError } from '#lib/server/signIn.js';
import { codeMailer, mailsPerDay } from '#lib/server/signInEnv.js';
import { signupSettings } from '#lib/server/signupEnv.js';
import { planLimitsEnforced } from '#lib/server/subscriptionEnv.js';
import {
	entitlement,
	hasActivePrices,
	listSubscriptionEvents,
	redeemCode,
	redeemTries,
	SubscriptionError
} from '#lib/server/subscriptions.js';
import { servedCodes } from '#lib/server/vigie.js';
import { listZones, removeZone, ZoneError } from '#lib/server/zones.js';
import { MAX_ZONES } from '#lib/zones.js';
import type { Actions, PageServerLoad } from './$types';

// A private page: never kept by a shared cache or by the service worker.
const PRIVATE = { 'cache-control': 'private, no-store' };

export const load: PageServerLoad = async ({ cookies, url, setHeaders }) => {
	if (!accountsEnabled()) error(404, 'Accounts are not open on this server');
	setHeaders(PRIVATE);
	const sql = await db();
	const user = await sessionUser(sql, cookies, url.protocol === 'https:');
	if (!user) redirect(303, '/login');
	const passkeys = await sql<
		{ id: string; backed_up: boolean; created_at: Date; last_used_at: Date | null }[]
	>`
		select id, backed_up, created_at, last_used_at from passkeys where user_id = ${user.id} order by created_at`;
	const [settings] = await sql<
		{ quiet_hours: boolean }[]
	>`select quiet_hours from users where id = ${user.id}`;
	const unix = (d: Date | null) => (d ? Math.floor(d.getTime() / 1000) : null);
	const [ent, subEvents, pricesOpen, sessions] = await Promise.all([
		entitlement(sql, user.id, planLimitsEnforced()),
		listSubscriptionEvents(sql, user.id),
		hasActivePrices(sql),
		listSessions(sql, user.id, user.sessionId)
	]);
	// Just opened by a code (?welcome) or by Google (?welcome=google): the page greets and offers a passkey.
	const welcome = url.searchParams.has('welcome')
		? url.searchParams.get('welcome') === 'google'
			? ('google' as const)
			: ('email' as const)
		: null;
	return {
		user: { name: user.name, email: user.email, createdAt: Math.floor(user.createdAt.getTime() / 1000) },
		welcome,
		byEmail: codeMailer() !== null,
		subscription: {
			plan: ent.plan,
			enforced: ent.enforced,
			until: unix(ent.until),
			daysLeft: ent.daysLeft,
			limits: ent.limits,
			modules: ent.modules,
			hasPrices: pricesOpen,
			live: ent.subscription
				? {
						status: ent.subscription.status,
						source: ent.subscription.source,
						periodEnd: unix(ent.subscription.periodEnd)!,
						autoRenew: ent.subscription.autoRenew,
						cancelAtPeriodEnd: ent.subscription.cancelAtPeriodEnd,
						graceUntil: unix(ent.subscription.graceUntil)
					}
				: null,
			events: subEvents.map((e) => ({
				id: e.id,
				kind: e.kind,
				actor: e.actor,
				days: e.days,
				months: e.months,
				periodEnd: unix(e.periodEnd),
				note: e.note,
				at: unix(e.at)!
			}))
		},
		sessions: sessions.map((s) => ({
			id: s.id,
			kind: s.kind,
			label: s.label,
			createdAt: unix(s.createdAt)!,
			lastUsedAt: unix(s.lastUsedAt)!,
			expiresAt: unix(s.expiresAt)!,
			current: s.current
		})),
		zones: await listZones(sql, user.id),
		recovery: { ...(await recoveryStatus(sql, user.id)), size: RECOVERY_CODES },
		served: await servedCodes(),
		maxZones: MAX_ZONES,
		passkeys: passkeys.map((p) => ({
			id: p.id,
			backedUp: p.backed_up,
			createdAt: Math.floor(p.created_at.getTime() / 1000),
			lastUsedAt: p.last_used_at ? Math.floor(p.last_used_at.getTime() / 1000) : null
		})),
		push: {
			publicKey: vapidPublicKey(),
			devices: (await listDevices(sql, user.id)).map((d) => ({
				id: d.id,
				service: d.service,
				createdAt: unix(d.created_at),
				lastSentAt: unix(d.last_sent_at)
			})),
			quietHours: settings?.quiet_hours ?? false,
			// The Android app can be linked by a code when the server sends through Firebase.
			appLink: fcmEnabled()
		},
		alerts: (await listZoneAlerts(sql, user.id)).map((a) => ({ ...a, matchedAt: unix(a.matched_at) })),
		now: Math.floor(Date.now() / 1000)
	};
};

async function signedIn(cookies: Parameters<PageServerLoad>[0]['cookies'], url: URL) {
	const sql = await db();
	const user = await sessionUser(sql, cookies, url.protocol === 'https:');
	if (!user) redirect(303, '/login');
	return { sql, user };
}

export const actions: Actions = {
	// The name the account shows, chosen at the welcome or later.
	rename: async ({ cookies, url, request }) => {
		if (!accountsEnabled()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		const name = cleanName((await request.formData()).get('name'));
		if (!name) return fail(400, { nameError: true });
		await sql`update users set name = ${name} where id = ${user.id}`;
		return { nameSaved: true };
	},
	// An address to add or to change to: a code is sent to it, and the address is the account's once it is typed.
	emailCode: async ({ cookies, url, request, locals, getClientAddress }) => {
		const mailer = codeMailer();
		if (!accountsEnabled() || !mailer) error(404);
		const { sql, user } = await signedIn(cookies, url);
		const typed = String((await request.formData()).get('email') ?? '').slice(0, 320);
		try {
			const { id, email } = await sendCode(
				sql,
				typed,
				{ lang: locals.lang, userId: user.id },
				{
					mailer,
					host: url.hostname,
					perDay: mailsPerDay(),
					tryAllowed: () => codeRequests.take(getClientAddress())
				}
			);
			return { emailStep: 'code' as const, emailId: id, emailTo: email };
		} catch (e) {
			if (e instanceof SignInError) return fail(400, { emailError: e.code, emailTo: typed });
			throw e;
		}
	},
	emailVerify: async ({ cookies, url, request, locals, getClientAddress }) => {
		if (!accountsEnabled() || !codeMailer()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		const form = await request.formData();
		const id = String(form.get('id') ?? '');
		const email = String(form.get('email') ?? '').slice(0, 320);
		const again = (code: string, left?: number) =>
			fail(400, {
				emailStep: 'code' as const,
				emailId: id,
				emailTo: email,
				emailError: code,
				emailLeft: left
			});
		if (!codeChecks.take(getClientAddress())) return again('slow');
		try {
			await checkCode(sql, id, form.get('code'), {
				lang: locals.lang,
				// A code of the account signed in proves an address; it never opens an account.
				newAccounts: { config: signupSettings(), makeAllowed: () => false },
				signedIn: user.id
			});
		} catch (e) {
			if (e instanceof SignInError) return again(e.code, e.left);
			throw e;
		}
		return { emailSaved: true };
	},
	logout: async ({ cookies, url }) => {
		if (!accountsEnabled()) error(404);
		await closeSession(await db(), cookies, url.protocol === 'https:');
		redirect(303, '/');
	},
	removePasskey: async ({ cookies, url, request }) => {
		if (!accountsEnabled()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		const id = (await request.formData()).get('id');
		if (typeof id !== 'string') return fail(400, { error: 'unknown' });
		try {
			await removePasskey(sql, user.id, id);
		} catch (e) {
			if (e instanceof PasskeyError) return fail(400, { error: e.code });
			throw e;
		}
		return { removed: true };
	},
	// A new set of recovery codes, in place of the old one. The codes are in the answer and nowhere else.
	recoveryCodes: async ({ cookies, url, setHeaders }) => {
		if (!accountsEnabled()) error(404);
		setHeaders(PRIVATE);
		const { sql, user } = await signedIn(cookies, url);
		return { recoveryCodes: await makeRecoveryCodes(sql, user.id) };
	},
	removeZone: async ({ cookies, url, request }) => {
		if (!accountsEnabled()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		const id = (await request.formData()).get('id');
		try {
			await removeZone(sql, user.id, typeof id === 'string' ? id : '');
		} catch (e) {
			if (e instanceof ZoneError) return fail(400, { error: `zone.${e.code}` });
			throw e;
		}
		return { zoneRemoved: true };
	},
	removeDevice: async ({ cookies, url, request }) => {
		if (!accountsEnabled()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		const id = (await request.formData()).get('id');
		if (typeof id !== 'string' || !/^[0-9a-f-]{36}$/.test(id)) return fail(400, { error: 'unknown' });
		await sql`delete from push_subscriptions where id = ${id} and user_id = ${user.id}`;
		return { deviceRemoved: true };
	},
	// The code the Android app shows (appLinks.ts): the phone becomes a device of this account.
	linkApp: async ({ cookies, url, request }) => {
		if (!accountsEnabled() || !fcmEnabled()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		if (!linkTries.take(user.id)) return fail(429, { appLinkError: 'rate' });
		try {
			await claimAppLink(sql, user.id, (await request.formData()).get('code'));
		} catch (e) {
			if (e instanceof AppLinkError) return fail(400, { appLinkError: 'invalid' });
			throw e;
		}
		return { appLinked: true };
	},
	// An access code given by the owner: adds days or months of a plan to this account.
	redeemCode: async ({ cookies, url, request }) => {
		if (!accountsEnabled()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		if (!redeemTries.take(user.id)) return fail(429, { subCodeError: 'rate' });
		const raw = (await request.formData()).get('code');
		try {
			const sub = await redeemCode(sql, user.id, raw);
			return {
				subCodeRedeemed: {
					plan: sub.plan,
					periodEnd: Math.floor(sub.periodEnd.getTime() / 1000)
				}
			};
		} catch (e) {
			if (e instanceof SubscriptionError) return fail(400, { subCodeError: e.code });
			throw e;
		}
	},
	revokeSession: async ({ cookies, url, request }) => {
		if (!accountsEnabled()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		const id = (await request.formData()).get('id');
		if (typeof id !== 'string') return fail(400, { sessionError: 'unknown' });
		const removed = await revokeSession(sql, user.id, id);
		if (!removed) return fail(400, { sessionError: 'unknown' });
		if (id === user.sessionId) {
			cookies.delete('vigie-session', { path: '/', secure: url.protocol === 'https:' });
			redirect(303, '/login');
		}
		return { sessionRevoked: true };
	},
	revokeOtherSessions: async ({ cookies, url }) => {
		if (!accountsEnabled()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		const count = user.sessionId ? await revokeOtherSessions(sql, user.id, user.sessionId) : 0;
		return { otherSessionsRevoked: count };
	},
	quiet: async ({ cookies, url, request }) => {
		if (!accountsEnabled()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		const form = await request.formData();
		const on = form.get('quiet') === 'on';
		await sql`update users set quiet_hours = ${on} where id = ${user.id}`;
		return { quietSaved: true };
	},
	delete: async ({ cookies, url, request }) => {
		if (!accountsEnabled()) error(404);
		const { sql, user } = await signedIn(cookies, url);
		if ((await request.formData()).get('confirm') !== 'yes') return fail(400, { error: 'confirm' });
		await deleteUser(sql, user.id);
		await closeSession(sql, cookies, url.protocol === 'https:');
		redirect(303, '/login?deleted=1');
	}
};
