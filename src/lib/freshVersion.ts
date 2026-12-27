// A page left open keeps the code it was loaded with: a tab, or the installed app, brought back hours after a new version went online
// still showed the old site. SvelteKit sees that version (it asks `/_app/version.json` when the page comes back on screen, and every
// hour), and does nothing with it on a page nobody leaves. The page then renews itself, at a moment nobody is using it, and a link
// followed brings the new version (src/routes/+layout.svelte). What is written or drawn is never lost (`inUse`).
// Pure functions apart from `inUse` and the view kept for the reload, for the tests.

import { activityOfSlug } from './sea/slugs';

/** What the site's router says of a move, as far as it matters here. */
export interface Move {
	type: string;
	willUnload: boolean;
	from: { url: URL } | null;
	to: { url: URL | null } | null;
}

/**
 * The address to load whole, with the code of the new version, instead of having it drawn by the old one: that of a link to another
 * page. Null for all the rest, left to the router: the answer of a form (loaded again, it would be lost: the code of a sign-in, the
 * recovery codes just made), a move the page makes itself (its settings, its bubbles), the back button (its scroll) and the chips of
 * the sea map, links that keep its place and its open bubble. Those keep the old code until another link is followed or the page
 * renews itself.
 */
export function nextPage({ type, willUnload, from, to }: Move): string | null {
	if (type !== 'link' || willUnload || !to?.url || from?.url.pathname === to.url.pathname) return null;
	if (onSeaMap(from?.url) && onSeaMap(to.url)) return null;
	return to.url.href;
}

/** The map of the sea (`/sea`, `/sea/surf`): not the pages beside it (`/sea/buoys`). */
function onSeaMap(url?: URL): boolean {
	const [, slug, rest] = /^\/sea(?:\/([^/]+))?\/?(.*)$/.exec(url?.pathname ?? '') ?? [null, undefined, '-'];
	return !rest && (!slug || !!activityOfSlug(slug));
}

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
	/** The last touch, key or scroll, and the last move of the mouse once settled in (`moved`); null: none since it is on screen. */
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

/**
 * The mouse moved over the page: someone is there. Not in the first seconds, when it is only on its way from the tab to the page: that
 * would keep the old version at the very moment it can be renewed.
 */
export function moved(p: Presence, now: number): number | null {
	return p.touchedAt === null && p.shownAt !== null && now - p.shownAt <= ARRIVED_MS ? null : now;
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

/** A field, as far as it matters here. */
export type Field = Pick<HTMLInputElement, 'tagName' | 'type' | 'value' | 'isConnected'>;

/**
 * Something here would be lost by a reload: a form of the account, a dialog, what a page marks (`data-in-use`), or a field the visitor
 * wrote in (`written`: a field the page filled by itself, the range of wind of a kite, is no one's work).
 */
export function inUse(doc: Document, path: string, written: Iterable<Field>): boolean {
	if (KEPT_PAGES.test(path) || doc.querySelector('dialog[open], [role="dialog"], [data-in-use]')) return true;
	return [...written].some(
		(field) =>
			field.isConnected && (field.tagName === 'TEXTAREA' || WRITTEN.has(field.type)) && field.value !== ''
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
