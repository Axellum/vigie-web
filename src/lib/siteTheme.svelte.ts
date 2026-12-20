// The site's theme as its pages draw it: the visitor's choice (`data-theme` on the root), else the system's. Read once in the
// browser and followed after; light on the server. For the figures coloured by their step (`stripTones`) in components that are
// not given the theme by their page.
import type { ToneTheme } from './widget/stripTones';

const browser = typeof window !== 'undefined' && typeof document !== 'undefined';
const scheme = () => (browser ? matchMedia('(prefers-color-scheme: dark)') : null);
const read = (): boolean => {
	if (!browser) return false;
	const set = document.documentElement.dataset.theme;
	return set === 'dark' || (set !== 'light' && !!scheme()?.matches);
};

let dark = $state(read());
if (browser) {
	const again = () => (dark = read());
	new MutationObserver(again).observe(document.documentElement, {
		attributes: true,
		attributeFilter: ['data-theme']
	});
	scheme()?.addEventListener('change', again);
}

export const siteTheme = {
	/** The theme of the tables of colours: 'dark' or 'light'. */
	get tone(): ToneTheme {
		return dark ? 'dark' : 'light';
	}
};
