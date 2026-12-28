import { describe, expect, it } from 'vitest';
import fr from './i18n/fr.js';
import en from './i18n/en.js';
import { MENU, menuCurrent, placeTarget, viewOf, VIEWS } from './siteNav';

describe('the views of the dock', () => {
	it('puts every page the site had under a view or the menu, none lost', () => {
		const pages = [
			'/',
			'/countries',
			'/country/fr',
			'/country/fr/74',
			'/warning/fr/abc',
			'/alert/xyz',
			'/travel',
			'/travel/jp',
			'/sky',
			'/sky/eclipses',
			'/sea',
			'/sea/kite',
			'/sea/places',
			'/sea/places/abc',
			'/sea/buoys',
			'/surf',
			'/surf/biarritz',
			'/mountain',
			'/mountain/ski-les-grands-montets-2b69',
			'/near',
			'/home',
			'/sources',
			'/about',
			'/screens',
			'/testers',
			'/privacy',
			'/me',
			'/account'
		];
		for (const path of pages) {
			const view = viewOf(path);
			const menu = MENU.some((m) => menuCurrent(path, m.href));
			expect(view !== null || menu, path).toBe(true);
		}
	});

	it('gives the map its families, the sea the surf, and the place its own page', () => {
		expect(viewOf('/')).toBe('map');
		expect(viewOf('/country/fr')).toBe('map');
		expect(viewOf('/sky/eclipses')).toBe('map');
		expect(viewOf('/surf/biarritz')).toBe('sea');
		expect(viewOf('/sea/places/x')).toBe('sea');
		expect(viewOf('/near')).toBe('place');
		expect(viewOf('/home')).toBe('home');
		expect(viewOf('/mountain/ski-les-grands-montets-2b69')).toBe('mountain');
		expect(viewOf('/mountainous')).toBeNull();
		expect(viewOf('/sources')).toBeNull();
		// A page whose name starts like a view's is not one of its pages.
		expect(viewOf('/seaside')).toBeNull();
		expect(viewOf('/nearby')).toBeNull();
	});

	it('names every view and menu link in both languages', () => {
		for (const key of [...VIEWS.flatMap((v) => [v.key, v.label, v.short]), ...MENU.map((m) => m.key)]) {
			expect(fr[key], key).toBeTruthy();
			expect(en[key], key).toBeTruthy();
		}
	});

	it('marks the countries for a country page', () => {
		expect(menuCurrent('/country/fr', '/countries')).toBe(true);
		expect(menuCurrent('/sources', '/countries')).toBe(false);
	});
});

describe('where a followed place leads', () => {
	it('stays on the page that reads a place, else opens the home page of the place', () => {
		expect(placeTarget('/near', '#45.924,6.869,300')).toBe('#45.924,6.869,300');
		expect(placeTarget('/home', '#45.924,6.869,300')).toBe('#45.924,6.869,300');
		expect(placeTarget('/sources', '#45.924,6.869,300')).toBe('/home#45.924,6.869,300');
		// The sea page puts the nearest spots first, whatever the activity; the pages under it read no place.
		expect(placeTarget('/sea', '#1,2,300')).toBe('#1,2,300');
		expect(placeTarget('/sea/shore-fishing', '#1,2,300')).toBe('#1,2,300');
		expect(placeTarget('/sea/buoys', '#1,2,300')).toBe('/home#1,2,300');
		// The list of the ski areas puts the nearest to the place first; the page of one area reads none.
		expect(placeTarget('/surf', '#1,2,300')).toBe('#1,2,300');
		expect(placeTarget('/surf/biarritz', '#1,2,300')).toBe('/home#1,2,300');
		expect(placeTarget('/mountain', '#1,2,300')).toBe('#1,2,300');
		expect(placeTarget('/mountain/ski-x', '#1,2,300')).toBe('/home#1,2,300');
	});
});
