// The navigation of the site, as in the Android app: a few views in a floating dock at the bottom, the visitor's
// followed places in a ribbon at the top. Every page the site had stays where it was: a view is a family of addresses,
// and the pages that are none (sources, about, account...) are under the dock's menu.
import type { Key } from './i18n';
import { SLUGS } from './sea/slugs';

export type ViewId = 'home' | 'map' | 'sea' | 'mountain' | 'place';

export interface View {
	id: ViewId;
	href: string;
	/** The name of the view, said in full to screen readers. */
	key: Key;
	/** The name shown on a computer. */
	label: Key;
	/** The name shown on a phone, where five views share 390 px. */
	short: Key;
}

/** The views of the dock, in its order. */
export const VIEWS: readonly View[] = [
	{ id: 'home', href: '/home', key: 'nav.home', label: 'nav.home', short: 'nav.home' },
	{ id: 'map', href: '/', key: 'nav.map', label: 'nav.mapShort', short: 'nav.mapShort' },
	{ id: 'sea', href: '/sea', key: 'nav.sea', label: 'nav.sea', short: 'nav.sea' },
	{ id: 'mountain', href: '/mountain', key: 'nav.mountain', label: 'nav.mountain', short: 'nav.mountain' },
	{ id: 'place', href: '/near', key: 'nav.place', label: 'nav.place', short: 'nav.placeShort' }
];

/** Whether `path` is `base` or one of its pages. */
const under = (path: string, base: string) => path === base || path.startsWith(`${base}/`);

/**
 * The view a page belongs to, or null for the pages of the menu. The map holds the pages it opens (a country, a
 * warning, an alert, travel and the sky, which are families of the map); the sea holds the surf forecast; the mountain its ski
 * areas.
 */
export function viewOf(path: string): ViewId | null {
	if (path === '/') return 'map';
	if (under(path, '/home')) return 'home';
	if (['/countries', '/country', '/warning', '/alert', '/travel', '/sky'].some((b) => under(path, b)))
		return 'map';
	if (under(path, '/sea') || under(path, '/surf')) return 'sea';
	if (under(path, '/mountain')) return 'mountain';
	if (under(path, '/near')) return 'place';
	return null;
}

/** The pages that read a place from the address (`#lat,lon[,radius[,profile]]`) and follow it when it changes. */
export const READS_PLACE = [
	'/home',
	'/home/day',
	'/near',
	'/mountain',
	'/surf',
	'/sea',
	...Object.values(SLUGS).map((slug) => `/sea/${slug}`)
];

/** The views whose link in the dock keeps the place shown: the pages above and the map, which opens on the place of its address. */
export const KEEPS_PLACE = ['/', ...READS_PLACE];

/**
 * Where a followed place of the ribbon leads from the page at `path`: the same page with the place in its address when
 * the page reads one, else the home page of the place.
 */
export function placeTarget(path: string, hash: string): string {
	return READS_PLACE.includes(path) ? hash : `/home${hash}`;
}

/** The pages of the dock's menu: the site's pages that are not a view (an account's pages are at the top on a computer). */
export interface MenuLink {
	href: string;
	key: Key;
	/** Shown only when the site has accounts. */
	accounts?: boolean;
	/** Shown on a phone only: on a computer the link is at the top of the page. */
	phone?: boolean;
}

export const MENU: readonly MenuLink[] = [
	{ href: '/countries', key: 'nav.countries' },
	{ href: '/sky', key: 'nav.sky' },
	{ href: '/travel', key: 'nav.travel' },
	{ href: '/screens', key: 'nav.screens' },
	{ href: '/testers', key: 'nav.testers' },
	{ href: '/me', key: 'nav.me', accounts: true, phone: true },
	{ href: '/account', key: 'nav.account', accounts: true, phone: true },
	{ href: '/sources', key: 'nav.sources' },
	{ href: '/about', key: 'nav.about' },
	{ href: '/privacy', key: 'nav.privacy', accounts: true }
];

/** Whether a link of the menu is the page shown. */
export function menuCurrent(path: string, href: string): boolean {
	return href === '/countries' ? under(path, '/countries') || under(path, '/country') : under(path, href);
}
