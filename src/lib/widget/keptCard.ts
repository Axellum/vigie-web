// The last card the widget page drew, kept so that the next opening draws it at once, before its own readings come back: the
// page then puts the new answer in its place. Kept by the browser (`localStorage`), and by the desktop app that shows the page
// when there is one: the page posts it to the app (`vigie-card`), which keeps it in its own folder and gives it back before the
// page's scripts run (`window.vigieKeptCard`), so that a page whose browser storage was emptied still has it. Only the cell of
// the grid is kept, never the exact place; a copy of another cell, another language, or older than `KEPT_MAX_AGE_S` is not
// drawn.
import type { Lang } from '../i18n';
import { WARNINGS_SOURCE_MAX_AGE_S } from '../warningsRead';
import type { CardAnswer, CardWarnings } from './homeCard';

/** Where the browser keeps it. */
export const KEPT_KEY = 'vigie-widget-card';
/** An older copy is not drawn: the forecast of its hours would be gone. */
export const KEPT_MAX_AGE_S = 12 * 3600;

export interface KeptCard {
	version: 1;
	/** The cell of the grid, `lat,lon` (`snapToGrid`). */
	cell: string;
	lang: Lang;
	/** Epoch seconds it was kept. */
	at: number;
	answer: CardAnswer;
	/** The warnings matched against the place when it was kept; null when they were not known. */
	warnings: CardWarnings | null;
	/** Epoch seconds those were read; a copy without it counts from when it was kept. */
	warningsReadAt?: number | null;
}

/** What the page posts to the app that shows it, for it to keep. */
export interface KeptCardMessage {
	type: 'vigie-card';
	version: 1;
	card: KeptCard;
}

/** The copy, if it is one of this cell, in this language, and recent enough. */
export function usableKept(raw: unknown, cell: string, lang: Lang, now: number): KeptCard | null {
	if (raw == null || typeof raw !== 'object') return null;
	const k = raw as Partial<KeptCard>;
	if (k.version !== 1 || k.cell !== cell || k.lang !== lang || typeof k.at !== 'number') return null;
	if (now - k.at > KEPT_MAX_AGE_S || k.at - now > 300) return null;
	if (k.answer == null || typeof k.answer !== 'object' || !('point' in k.answer)) return null;
	return k as KeptCard;
}

/**
 * The warnings of a kept copy as they stand now: a warning past its end is left out, and the highest level follows. When the
 * copy did not know them (`max_level` null), could not tell what follows (`unknown_after`), or was read too long ago to tell an
 * absence (`readAt`), none is told.
 */
export function keptWarnings(w: CardWarnings | null, now: number, readAt = now): CardWarnings | null {
	if (!w) return null;
	const vigilances = w.vigilances.filter((v) => !v.expires || Date.parse(v.expires) / 1000 > now);
	if (w.max_level == null) return { ...w, server_utc: now, vigilances };
	const order = ['none', 'yellow', 'orange', 'red'] as const;
	const top = Math.max(0, ...vigilances.map((v) => order.indexOf(v.level as (typeof order)[number])));
	const max = top === 0 && (w.unknown_after || warningsTooOld(readAt, now)) ? null : order[top];
	return { ...w, server_utc: now, vigilances, max_level: max };
}

/** Read too long ago (epoch seconds) to tell that nothing else is in force. */
export const warningsTooOld = (readAt: number, now: number): boolean =>
	now - readAt > WARNINGS_SOURCE_MAX_AGE_S;

type Store = Pick<Storage, 'getItem' | 'setItem'>;
type Host = { vigieKeptCard?: unknown; chrome?: { webview?: { postMessage(message: unknown): void } } };

function storage(): Store | null {
	try {
		return globalThis.localStorage ?? null;
	} catch {
		return null; // storage refused (private window, a policy)
	}
}

/** The newest usable copy: the browser's, or the one the app gave before the page's scripts ran. */
export function readKept(
	cell: string,
	lang: Lang,
	now: number,
	host: Host = globalThis as Host
): KeptCard | null {
	let own: unknown = null;
	try {
		const text = storage()?.getItem(KEPT_KEY);
		own = text ? JSON.parse(text) : null;
	} catch {
		own = null;
	}
	const copies = [usableKept(own, cell, lang, now), usableKept(host.vigieKeptCard, cell, lang, now)].filter(
		(k): k is KeptCard => k != null
	);
	return copies.sort((a, b) => b.at - a.at)[0] ?? null;
}

/** Keeps the card the page has just drawn from its own readings, in the browser and in the app that shows it. */
export function keepCard(card: KeptCard, host: Host = globalThis as Host): void {
	try {
		storage()?.setItem(KEPT_KEY, JSON.stringify(card));
	} catch {
		// full or refused: the next opening waits for the readings, as before
	}
	const message: KeptCardMessage = { type: 'vigie-card', version: 1, card };
	host.chrome?.webview?.postMessage(message);
}
