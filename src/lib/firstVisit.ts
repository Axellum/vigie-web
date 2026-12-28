// Whether the home map greets this visitor (WelcomeCard.svelte): somebody who follows no place, has no account signed in, and
// opened the map itself, not a link to a place or to a choice of the map. The same rule is written in src/app.html, before the
// first paint: the greeting is in the page the server sends, and nobody it is not for should see it pass.
import { readFollowed } from './followed';

/** Set while this browser is signed in to an account: whether the account has places is known only after a request. */
export const ACCOUNT_KEY = 'vigie-signed-in';
/** Set once the greeting is closed, until the tab is. */
export const CLOSED_KEY = 'vigie-welcome-closed';

/** The choices of the map in an address ($lib/filters, the tides the sea page asks for, the runs of a ski area); any other word is not one. */
const MAP_CHOICES = ['families', 'level', 'period', 'kind', 'marees', 'pistes'];

export function isFirstVisit(address: { hash: string; search: string }): boolean {
	const asked = [...new URLSearchParams(address.search).keys()].some((k) => MAP_CHOICES.includes(k));
	if (asked || address.hash.length > 1 || readFollowed().length > 0) return false;
	try {
		return !localStorage.getItem(ACCOUNT_KEY) && !sessionStorage.getItem(CLOSED_KEY);
	} catch {
		return true;
	}
}

/** Notes whether this browser is signed in. */
export function noteAccount(signedIn: boolean): void {
	try {
		if (signedIn) localStorage.setItem(ACCOUNT_KEY, '1');
		else localStorage.removeItem(ACCOUNT_KEY);
	} catch {
		// Storage refused: the greeting shows until the account answers.
	}
}

export function noteClosed(): void {
	try {
		sessionStorage.setItem(CLOSED_KEY, '1');
	} catch {
		// Storage refused: it comes back with the next page.
	}
}
