// What search engines are told about the site: the public pages worth indexing, as an XML sitemap.
// Pure functions (no network), so that they are tested on their own.
import { LOCALE } from './langRules';
import { asLang, type Lang } from './i18n';
import { isPlaceId } from './sea/places';

/** Public pages that do not depend on the data: the same for every visitor. */
export const STATIC_PATHS = [
	'/',
	'/near',
	'/countries',
	'/travel',
	'/sky',
	'/sky/eclipses',
	'/sea',
	'/sea/surf',
	'/sea/kite',
	'/sea/boat',
	'/sea/shore-fishing',
	'/sea/places',
	'/sea/buoys',
	'/surf',
	'/mountain',
	'/screens',
	'/sources',
	'/about',
	'/testers',
	'/privacy'
] as const;

/** The pages written whole in French and English only: a reader of another language has the English one. */
export const BASE_ONLY_PATHS: readonly string[] = ['/about', '/testers', '/privacy'];

/** The address of a page in a language. The bare one is French: what a search engine, which asks for no language, is given. */
const addressIn = (url: string, lang: Lang): string => (lang === 'fr' ? url : url + '?lang=' + lang);

/** The languages a page is written in, among the open ones. */
const langsOf = (path: string, open: readonly Lang[]): readonly Lang[] =>
	BASE_ONLY_PATHS.includes(path) ? open.filter((lang) => lang === 'fr' || lang === 'en') : open;

/**
 * What a page says of its languages: its own address (`canonical`) and its address in each language (`hreflang`). While only
 * French and English are open, one address for both, as ever. `asked` is the `?lang=` of the visit.
 */
export function pageAddresses(
	origin: string,
	path: string,
	asked: string | null,
	open: readonly Lang[]
): { canonical: string; alternates: { hreflang: string; href: string }[] } {
	const url = `${origin}${path}`;
	if (open.length <= 2) return { canonical: url, alternates: [] };
	const langs = langsOf(path, open);
	const lang = asLang(asked) ?? 'fr';
	return {
		canonical: addressIn(url, langs.includes(lang) ? lang : 'en'),
		alternates: [
			...langs.map((l) => ({ hreflang: l as string, href: addressIn(url, l) })),
			{ hreflang: 'x-default', href: url }
		]
	};
}

/** The language of a page for a social preview (`og:locale`). */
export const ogLocale = (lang: Lang): string => LOCALE[lang].replace('-', '_');

/** The page of each country the API serves official warnings for; codes that are not two letters are ignored. */
export function countryPaths(codes: string[]): string[] {
	const unique = new Set<string>();
	for (const code of codes) if (/^[A-Za-z]{2}$/.test(code)) unique.add(`/country/${code.toLowerCase()}`);
	return [...unique].sort();
}

/** The page of each of these places of the coast (`searchPlaceIds` picks them; the others are worth a visit, not a search result);
 *  an id that cannot be one is ignored. */
export function placePaths(ids: string[]): string[] {
	const unique = new Set<string>();
	for (const id of ids) if (isPlaceId(id)) unique.add(`/sea/places/${id}`);
	return [...unique].sort();
}

/** The one address of a country, area or warning page when `pathname` spells it with capitals
 *  (`/country/FR`, `/travel/FR`, `/warning/DE/<id>`), so that each page has a single URL; `null` when it is already that one.
 *  A warning's id keeps its case: it is the issuer's. */
export function lowerCasePath(pathname: string): string | null {
	let normal = pathname;
	if (pathname.startsWith('/country/') || pathname.startsWith('/travel/')) normal = pathname.toLowerCase();
	else {
		const m = /^\/warning\/([^/]+)(\/.*)?$/.exec(pathname);
		if (m) normal = `/warning/${m[1].toLowerCase()}${m[2] ?? ''}`;
	}
	return normal === pathname ? null : normal;
}

function escapeXml(text: string): string {
	return text
		.replace(/&/g, '&amp;')
		.replace(/</g, '&lt;')
		.replace(/>/g, '&gt;')
		.replace(/"/g, '&quot;')
		.replace(/'/g, '&apos;');
}

/** A sitemap listing `paths` under `origin` (no trailing slash). With more languages open than French and English, the fixed
 *  pages are listed in each (the others say theirs in their own head: the file would be six times as large). No `lastmod`: the pages change with the
 *  data, and a date that is not known is not given. */
export function sitemapXml(origin: string, paths: string[], open: readonly Lang[] = []): string {
	const base = origin.replace(/\/+$/, '');
	const fixed: readonly string[] = STATIC_PATHS;
	const urls = [...new Set(paths)].flatMap((path) => {
		const { alternates } = fixed.includes(path)
			? pageAddresses(base, path, null, open)
			: { alternates: [] as { hreflang: string; href: string }[] };
		if (!alternates.length) return [`\t<url><loc>${escapeXml(base + path)}</loc></url>`];
		const links = alternates
			.map((a) => `<xhtml:link rel="alternate" hreflang="${a.hreflang}" href="${escapeXml(a.href)}"/>`)
			.join('');
		return alternates
			.filter((a) => a.hreflang !== 'x-default')
			.map((a) => `\t<url><loc>${escapeXml(a.href)}</loc>${links}</url>`);
	});
	const xhtml = open.length > 2 ? ' xmlns:xhtml="http://www.w3.org/1999/xhtml"' : '';
	return [
		'<?xml version="1.0" encoding="UTF-8"?>',
		`<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"${xhtml}>`,
		...urls,
		'</urlset>',
		''
	].join('\n');
}
