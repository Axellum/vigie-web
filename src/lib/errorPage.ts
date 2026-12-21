// What the error page says, in the reader's language: a heading and, where it helps, a sentence, chosen by the status and,
// for a page of the accounts, by whether this server has accounts. The message given to `error()` stays in English for the
// logs and is never shown: it may hold a detail of the server, and it is in one language only.
import type { Key } from './i18n.js';

export interface ErrorText {
	heading: Key;
	detail: Key | null;
}

/** The pages that answer 404 first thing when the server has no accounts (their load checks it before anything else). */
const ACCOUNT_PAGES = ['/account', '/me', '/login', '/join', '/privacy', '/recover'];

function isAccountPage(routeId: string | null): boolean {
	return routeId !== null && ACCOUNT_PAGES.some((p) => routeId === p || routeId.startsWith(`${p}/`));
}

/**
 * The texts of an error page. `routeId` is the page that failed (null for an address that matches none), `accounts`
 * whether this server has accounts (the root layout's data; unknown is taken as open, so that no page says accounts are
 * closed without knowing it).
 */
export function errorText(status: number, routeId: string | null, accounts: boolean | undefined): ErrorText {
	switch (status) {
		case 404:
			return {
				heading: 'error.title',
				detail: accounts === false && isAccountPage(routeId) ? 'error.accounts' : null
			};
		case 410:
			return { heading: 'error.gone', detail: null };
		case 429:
			return { heading: 'error.generic', detail: 'error.tooMany' };
		case 502:
			return { heading: 'error.generic', detail: 'error.api' };
		case 503:
			return { heading: 'error.generic', detail: 'error.unavailable' };
		default:
			return { heading: 'error.generic', detail: null };
	}
}

/** The heading as the title of the tab: « Page introuvable · Vigie », without the full stop of a sentence. */
export function errorTitle(heading: string): string {
	return `${heading.replace(/\.$/, '')} · Vigie`;
}
