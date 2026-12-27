// A page left open keeps the code it was loaded with: a tab, or the installed app, brought back hours after a new version went online
// still showed the old site. SvelteKit sees that version (it asks `/_app/version.json` when the page comes back on screen, and every
// hour), and does nothing with it on a page nobody leaves. The page then renews itself, at a moment nobody is using it, and the next
// page asked is the new version's (src/routes/+layout.svelte). What is written or drawn is never lost (`inUse`).
// Pure functions apart from `inUse` and the view kept for the reload, for the tests.

/** Away this long, the page can be another when it comes back. */
export const AWAY_MS = 15 * 60_000;
/** On screen without a touch, a key or a scroll this long, nobody is using it: a screen left on. */
export const IDLE_MS = 30 * 60_000;
/** Just opened, or just back after a long absence: it is renewed before the visitor starts, not later. */
export const ARRIVED_MS = 10_000;
/** One renewal at most in this time, should the new page still come from an old copy. */
export const AGAIN_MS = 60 * 60_000;

export interface Presence {
	/** Since when the page is on screen; null while it is hidden. */
	shownAt: number | null;
	/** Since when it is hidden; null on screen. */
	hiddenAt: number | null;
	/** How long it was away before it came back; Infinity for a page just opened. */
	awayMs: number;
	/** The last touch, key or scroll; null: none since it is on screen. */
	touchedAt: number | null;
	/** When this tab last renewed itself; null: never. */
	renewedAt: number | null;
}

/** Whether a page of an old version may be renewed now, without anyone seeing it change in their hands. */
export function mayRenew(p: Presence, now: number): boolean {
	if (p.renewedAt !== null && now - p.renewedAt < AGAIN_MS) return false;
	if (p.shownAt === null) return p.hiddenAt !== null && now - p.hiddenAt >= AWAY_MS;
	if (p.touchedAt === null && p.awayMs >= AWAY_MS && now - p.shownAt <= ARRIVED_MS) return true;
	return now - Math.max(p.shownAt, p.touchedAt ?? 0) >= IDLE_MS;
}

/** The pages of an account and of its forms: never renewed by themselves. */
const KEPT_PAGES = /^\/(account|me|login|join|recover)(\/|$)/;
const WRITTEN = new Set([
	'text',
	'search',
	'email',
	'password',
	'number',
	'tel',
	'url',
	'date',
	'time',
	'file'
]);

/** Something here would be lost by a reload: a form, a field with something in it, a dialog, or what a page marks (`data-in-use`). */
export function inUse(doc: Document, path: string): boolean {
	if (KEPT_PAGES.test(path) || doc.querySelector('dialog[open], [data-in-use]')) return true;
	return [...doc.querySelectorAll<HTMLInputElement | HTMLTextAreaElement>('input, textarea')].some(
		(field) => (field.tagName === 'TEXTAREA' || WRITTEN.has(field.type)) && field.value !== ''
	);
}

/** Said just before the page renews itself, for the map to keep its view (`keepView`). */
export const RENEW_EVENT = 'vigie:renew';
const RENEWED_KEY = 'vigie-renewed';
const VIEW_KEY = 'vigie-renewed-view';
const VIEW_MS = 60_000;

/** Where the home map looks: its centre and its zoom. */
export interface Camera {
	lon: number;
	lat: number;
	zoom: number;
}

type Store = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

/** What this tab keeps across a reload; null on the server, or in a browser that refuses it. */
export function tabStore(): Store | null {
	try {
		return typeof sessionStorage === 'undefined' ? null : sessionStorage;
	} catch {
		return null;
	}
}

export function renewedAt(store: Store): number | null {
	const at = Number(store.getItem(RENEWED_KEY));
	return at > 0 ? at : null;
}
export function noteRenewal(store: Store, now: number): void {
	store.setItem(RENEWED_KEY, String(now));
}

export function keepView(store: Store, view: Camera, now: number): void {
	store.setItem(VIEW_KEY, JSON.stringify({ ...view, at: now }));
}
/** The view kept by the page just before it renewed itself, once; null at any other opening. */
export function takeView(store: Store, now: number): Camera | null {
	try {
		const kept = JSON.parse(store.getItem(VIEW_KEY) ?? 'null') as (Camera & { at: number }) | null;
		store.removeItem(VIEW_KEY);
		if (!kept || !(now - kept.at >= 0 && now - kept.at < VIEW_MS)) return null;
		const { lon, lat, zoom } = kept;
		return [lon, lat, zoom].every(Number.isFinite) ? { lon, lat, zoom } : null;
	} catch {
		return null;
	}
}
