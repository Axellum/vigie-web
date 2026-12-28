// How the hours and the days of the home page are drawn: the site's own two blocks (nothing chosen), or the strips of the Home
// Assistant card in one of its three styles, the ones the Android app offers under the same names (the owner, 2026-12-27: "these
// choices, on every project, as in the app"). Chosen in the menu of the dock and kept in this browser, without an account, as the
// theme is. Unknown on the server and until a page is up, where nothing is chosen: the card is never asked for by a visitor who
// chose nothing.
import type { Key } from './i18n';

/** The styles of the card (`hours_style`, `days_style`), in the order of the app. */
export const HOME_STYLES = ['sky', 'classic', 'clouds'] as const;
export type HomeStyle = (typeof HOME_STYLES)[number];
export const HOME_STYLE_KEY = 'vigie-home-style';

/** The names of the choices, the site's own drawing first. */
export const HOME_STYLE_NAMES: readonly { style: HomeStyle | null; key: Key }[] = [
	{ style: null, key: 'homeStyle.site' },
	{ style: 'sky', key: 'homeStyle.sky' },
	{ style: 'classic', key: 'homeStyle.classic' },
	{ style: 'clouds', key: 'homeStyle.clouds' }
];

/** What is kept, or null: nothing, or a value this version does not know. */
export const parseHomeStyle = (kept: string | null): HomeStyle | null =>
	HOME_STYLES.find((s) => s === kept) ?? null;

let chosen = $state<HomeStyle | null>(null);
let started = false;

function read() {
	try {
		chosen = parseHomeStyle(localStorage.getItem(HOME_STYLE_KEY));
	} catch {
		// No storage: the choice lasts as long as the page.
	}
}

export const homeStyle = {
	/** The style chosen; null: the site's own blocks. */
	get value(): HomeStyle | null {
		return chosen;
	},
	/** Reads the choice, once, when a page that shows it is up (`onMount`); another tab that changes it is followed. */
	start() {
		if (started) return;
		started = true;
		read();
		window.addEventListener('storage', (event) => {
			if (event.key === HOME_STYLE_KEY || event.key === null) read();
		});
	},
	choose(to: HomeStyle | null) {
		chosen = to;
		try {
			if (to) localStorage.setItem(HOME_STYLE_KEY, to);
			else localStorage.removeItem(HOME_STYLE_KEY);
		} catch {
			// As above.
		}
	}
};
