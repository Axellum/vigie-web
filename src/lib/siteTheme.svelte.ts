// The site's theme as its pages draw it: the visitor's choice (`data-theme` on the root, kept in their browser), else the
// system's. One reading for the whole site, followed after. Unknown (null) on the server, which cannot know it, and in the browser
// until the page it renders is up: a page drawn on the server is taken up as it was drawn, then drawn again in the theme read
// (`{@html}` drawings are not repaired by Svelte when taken up), and a colour for one theme never shows on the other.
import type { ToneTheme } from './widget/stripTones';

const browser = typeof window !== 'undefined' && typeof document !== 'undefined';

/** The site's theme read now in the browser: the visitor's choice, else the system's. */
export function readSiteTheme(): ToneTheme {
	const set = document.documentElement.dataset.theme;
	if (set === 'light' || set === 'dark') return set;
	return matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
}

let theme = $state<ToneTheme | null>(null);
let started = false;
function start() {
	if (started) return;
	started = true;
	const again = () => (theme = readSiteTheme());
	again();
	new MutationObserver(again).observe(document.documentElement, {
		attributes: true,
		attributeFilter: ['data-theme']
	});
	matchMedia('(prefers-color-scheme: dark)').addEventListener('change', again);
}

export const siteTheme = {
	/** The theme of the tables of colours, 'dark' or 'light'; null while it is not known. */
	get tone(): ToneTheme | null {
		// Read first while a page is taken up: the reading starts after it, once its rendering is done.
		if (browser && !started) queueMicrotask(start);
		return theme;
	},
	/** Whether the site is dark; null while it is not known. */
	get dark(): boolean | null {
		const t = this.tone;
		return t == null ? null : t === 'dark';
	},
	/** For a render on the server in the tests: the theme it is drawn in. */
	set(to: ToneTheme | null) {
		theme = to;
	}
};
