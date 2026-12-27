import { afterEach, describe, expect, it } from 'vitest';
import { setOpenLangs } from './i18n';
import { countryPaths, lowerCasePath, pageAddresses, placePaths, sitemapXml, STATIC_PATHS } from './seo';

const ORIGIN = 'https://vigie.example.org';

describe('countryPaths', () => {
	it('gives one lower-case page per country, sorted, without duplicates or bad codes', () => {
		expect(countryPaths(['FR', 'BE', 'fr', 'X', 'FRA', '../a'])).toEqual(['/country/be', '/country/fr']);
	});
});

describe('lowerCasePath', () => {
	it('lowers a country or area page spelled with capitals', () => {
		expect(lowerCasePath('/country/FR')).toBe('/country/fr');
		expect(lowerCasePath('/travel/UG')).toBe('/travel/ug');
		expect(lowerCasePath('/country/fr/FINISTERE')).toBe('/country/fr/finistere');
	});

	it("lowers a warning's country but keeps the issuer's id", () => {
		expect(lowerCasePath('/warning/DE/2.49.0.0.276.0.DWD.PVW~MUL')).toBe(
			'/warning/de/2.49.0.0.276.0.DWD.PVW~MUL'
		);
		expect(lowerCasePath('/warning/de/2.49.0.0.276.0.DWD.PVW~MUL')).toBeNull();
	});

	it('leaves other pages and addresses already in lower case alone', () => {
		for (const p of ['/country/fr', '/country/fr/finistere', '/About', '/alert/ABC', '/', '/warning'])
			expect(lowerCasePath(p)).toBeNull();
	});
});

describe('sitemapXml', () => {
	const xml = sitemapXml(`${ORIGIN}/`, [...STATIC_PATHS, ...countryPaths(['FR', 'DE'])]);
	const locs = [...xml.matchAll(/<loc>([^<]*)<\/loc>/g)].map((m) => m[1]);

	it('is a urlset in the sitemap namespace, with a prolog', () => {
		expect(xml.startsWith('<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns=')).toBe(true);
		expect(xml).toContain('http://www.sitemaps.org/schemas/sitemap/0.9');
		expect(xml.trimEnd().endsWith('</urlset>')).toBe(true);
	});

	it('lists absolute, unique URLs under the origin, with no double slash', () => {
		expect(locs.length).toBe(STATIC_PATHS.length + 2);
		expect(new Set(locs).size).toBe(locs.length);
		for (const loc of locs) {
			expect(loc.startsWith(`${ORIGIN}/`)).toBe(true);
			expect(loc.slice(ORIGIN.length)).not.toContain('//');
		}
		expect(locs).toContain(`${ORIGIN}/`);
		expect(locs).toContain(`${ORIGIN}/country/fr`);
	});

	it('lists no private or short-lived page, and invents no date', () => {
		for (const loc of locs) {
			expect(loc).not.toMatch(/\/(account|login|join|data|alert|warning)(\/|$)/);
		}
		expect(xml).not.toContain('lastmod');
	});

	it('escapes what XML reserves and drops repeated paths', () => {
		const odd = sitemapXml(ORIGIN, ['/a&b', '/a&b']);
		expect(odd).toContain('<loc>https://vigie.example.org/a&amp;b</loc>');
		expect(odd.match(/<url>/g)).toHaveLength(1);
	});
});

describe('placePaths', () => {
	it('lists one page per place that has an id the API could give, sorted and without duplicates', () => {
		expect(
			placePaths(['port-port-de-saint-malo-f697', 'bathing-bon-secours-4142', 'port-port-de-saint-malo-f697'])
		).toEqual(['/sea/places/bathing-bon-secours-4142', '/sea/places/port-port-de-saint-malo-f697']);
	});

	it('ignores what cannot be an id, so that nothing made up reaches the sitemap', () => {
		expect(placePaths(['', '../etc/passwd', 'port-X-f697', 'volcano-x-f697', '<script>'])).toEqual([]);
	});

	it('puts the catalogue in the fixed pages', () => {
		expect(STATIC_PATHS).toContain('/sea/places');
	});

	it("keeps the pages of the map's families, out of the header but linked and indexed", () => {
		for (const path of ['/near', '/sea', '/sky', '/sky/eclipses', '/travel'])
			expect(STATIC_PATHS).toContain(path);
	});
});

describe('pageAddresses', () => {
	const open = ['fr', 'en', 'de', 'es', 'it', 'nl'] as const;
	afterEach(() => setOpenLangs([]));

	it('gives one address while only French and English are open', () => {
		expect(pageAddresses(ORIGIN, '/sky', 'en', ['fr', 'en'])).toEqual({
			canonical: `${ORIGIN}/sky`,
			alternates: []
		});
		expect(sitemapXml(ORIGIN, ['/sky'], ['fr', 'en'])).toBe(sitemapXml(ORIGIN, ['/sky']));
	});

	it('gives each language its address, the bare one for French and for who reads none', () => {
		setOpenLangs(['de', 'es', 'it', 'nl']);
		const { canonical, alternates } = pageAddresses(ORIGIN, '/sky', 'de', open);
		expect(canonical).toBe(`${ORIGIN}/sky?lang=de`);
		expect(alternates.map((a) => a.hreflang)).toEqual([...open, 'x-default']);
		expect(alternates.filter((a) => a.href === `${ORIGIN}/sky`).map((a) => a.hreflang)).toEqual([
			'fr',
			'x-default'
		]);
		expect(pageAddresses(ORIGIN, '/sky', null, open).canonical).toBe(`${ORIGIN}/sky`);
	});

	it('sends the languages a page is not written in to its English', () => {
		setOpenLangs(['de', 'es', 'it', 'nl']);
		const { canonical, alternates } = pageAddresses(ORIGIN, '/privacy', 'de', open);
		expect(canonical).toBe(`${ORIGIN}/privacy?lang=en`);
		expect(alternates.map((a) => a.hreflang)).toEqual(['fr', 'en', 'x-default']);
	});

	it('lists the fixed pages of the sitemap in each language, the others once', () => {
		const xml = sitemapXml(ORIGIN, ['/sky', '/privacy', '/country/fr'], open);
		expect([...xml.matchAll(/<url>/g)].length).toBe(6 + 2 + 1);
		expect(xml).toContain('xmlns:xhtml=');
	});
});
