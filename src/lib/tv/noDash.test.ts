import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { DEFAULT_UNITS } from '../units';
import type { SurfSpot } from '../surf';
import AirTile from './components/AirTile.svelte';
import ConditionsTile from './components/ConditionsTile.svelte';
import Screen from './components/Screen.svelte';
import SharedScreenView from './components/SharedScreen.svelte';
import Figures from './components/Figures.svelte';
import SkyTile from './components/SkyTile.svelte';
import SurfTile from './components/SurfTile.svelte';
import SwellTile from './components/SwellTile.svelte';
import TideTile from './components/TideTile.svelte';
import VerdictIcon from './components/VerdictIcon.svelte';
import VerdictTile from './components/VerdictTile.svelte';
import WindTile from './components/WindTile.svelte';
import {
	buildScreen,
	type TvActivity,
	type TvScreen,
	type TvSky,
	type TvSwell,
	type TvTide,
	type TvWind
} from './model';
import { parseTvParams } from './params';
import type { SharedScreen, TvSurf, TvSurfSpot } from './shared';
import { freshText, verdictWord } from './text';

// The television screens write no dash for a value they do not know (Axel, 20/12: « aucun tiret pour une valeur inconnue »):
// the value is left out with its words, a tile without its data says so in words alone.
const DASH = /[–—]/;
const text = (html: string) =>
	html
		.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, ' ')
		.replace(/\s+/g, ' ')
		.trim();

const wind: TvWind = {
	kn: 12,
	gustKn: null,
	deg: 270,
	force: 4,
	word: null,
	from: null,
	relative: null,
	bars: []
};
const swell: TvSwell = { m: 1.2, periodS: null, from: 'O', bars: [] };
const tide: TvTide = { trend: null, next: [], coefficient: null, range: null, curve: null };
const sky: TvSky = { tempC: null, feelsC: null, label: null, uv: null, waterC: null, rise: null, set: null };
const spot: TvSurfSpot = {
	id: 's1',
	name: 'La Torche',
	km: 4,
	points: null,
	outOf: null,
	band: null,
	swellM: 1.1,
	periodS: 9,
	windKmh: null,
	relative: null,
	best: { time: null, points: 3, outOf: 5 }
};
const units = { temperature: 'c', wind: 'kmh', height: 'm' } as const;

describe('a tile of the television without its data', () => {
	it('says so in words alone', () => {
		const tiles = [
			render(WindTile, { props: { wind: null, lang: 'fr' } }).body,
			render(SwellTile, { props: { swell: null, lang: 'fr' } }).body,
			render(TideTile, { props: { tide: null, lang: 'fr' } }).body,
			render(SkyTile, { props: { sky: null, lang: 'fr' } }).body,
			render(AirTile, { props: { air: null, lang: 'fr' } }).body,
			render(SurfTile, {
				props: { surf: { available: false, radiusKm: 30, stale: false, spots: [] }, lang: 'fr', units }
			}).body,
			render(VerdictTile, { props: { activity: undefined, lang: 'fr' } }).body,
			render(ConditionsTile, { props: { activities: [], lang: 'fr' } }).body
		];
		for (const html of tiles) {
			expect(html).toContain('class="tv-nodata"');
			expect(text(html)).toContain('pas de donnée');
			expect(text(html)).not.toMatch(DASH);
		}
		const none = render(SurfTile, {
			props: { surf: { available: true, radiusKm: 30, stale: false, spots: [] }, lang: 'fr', units }
		}).body;
		expect(text(none)).toContain('Aucun spot dans les 30 km');
		expect(text(none)).not.toMatch(DASH);
	});
});

describe('a value the television does not know', () => {
	it('the wind: the gusts or the force left out with their word, the separator only between two', () => {
		const forceOnly = text(render(WindTile, { props: { wind, lang: 'fr' } }).body);
		expect(forceOnly).toContain('force 4');
		expect(forceOnly).not.toContain('rafales');
		expect(forceOnly).not.toContain('·');
		expect(forceOnly).not.toMatch(DASH);
		const both = text(render(WindTile, { props: { wind: { ...wind, gustKn: 20 }, lang: 'fr' } }).body);
		expect(both).toMatch(/rafales 20 · force 4/);
		const neither = render(WindTile, { props: { wind: { ...wind, force: null }, lang: 'fr' } }).body;
		expect(neither).not.toContain('tv-line');
		expect(text(neither)).not.toMatch(DASH);
	});

	it('the swell: an unknown period left out, its direction kept', () => {
		const html = render(SwellTile, { props: { swell, lang: 'fr' } }).body;
		expect(text(html)).toContain('O');
		expect(text(html)).not.toMatch(/\bs\b|·/);
		expect(text(html)).not.toMatch(DASH);
		const known = text(render(SwellTile, { props: { swell: { ...swell, periodS: 11 }, lang: 'fr' } }).body);
		expect(known).toContain('11 s · O');
		const neither = render(SwellTile, { props: { swell: { ...swell, from: null }, lang: 'fr' } }).body;
		expect(neither).not.toContain('tv-line');
	});

	it('the tide: no trend and no time of the place leave their words out, a tide keeps its kind', () => {
		const html = render(TideTile, {
			props: { tide: { ...tide, next: [{ kind: 'high', time: '' }] }, lang: 'fr' }
		}).body;
		expect(html).not.toContain('tv-display');
		expect(text(html)).toContain('PM');
		expect(text(html)).not.toMatch(DASH);
		const empty = render(TideTile, { props: { tide, lang: 'fr' } }).body;
		expect(empty).not.toContain('tv-mono');
		expect(text(empty)).not.toMatch(DASH);
		const known = text(
			render(TideTile, {
				props: { tide: { ...tide, trend: 'rising', next: [{ kind: 'high', time: '14:05' }] }, lang: 'fr' }
			}).body
		);
		expect(known).toContain('montante');
		expect(known).toContain('PM 14:05');
	});

	it('the sky: an unknown temperature, sky and water left out with their figure', () => {
		const html = render(SkyTile, { props: { sky, lang: 'fr' } }).body;
		expect(html).not.toContain('tv-num');
		expect(html).not.toContain('tv-unit');
		expect(text(html)).toContain('eau non disponible');
		expect(text(html)).not.toMatch(DASH);
		const known = text(
			render(SkyTile, { props: { sky: { ...sky, tempC: 14, label: 'Couvert' }, lang: 'fr' } }).body
		);
		expect(known).toContain('14°');
		expect(known).toContain('Couvert');
	});

	it('the air: a particle the API did not give left out with its word', () => {
		const html = text(
			render(AirTile, { props: { air: { eaqi: null, pm25: 5, pm10: null }, lang: 'fr' } }).body
		);
		expect(html).toContain('PM2,5 5');
		expect(html).not.toContain('PM10');
		expect(html).not.toContain('indice européen');
		expect(html).not.toContain('·');
		expect(html).not.toMatch(DASH);
		const all = text(render(AirTile, { props: { air: { eaqi: 31, pm25: 5, pm10: 12 }, lang: 'fr' } }).body);
		expect(all).toMatch(/31 indice européen PM2,5 5 · PM10 12/);
	});

	it('the surf: no rating left out, the best moment without the clock of the place left out whole', () => {
		const surf: TvSurf = { available: true, radiusKm: 30, stale: false, spots: [spot] };
		const html = render(SurfTile, { props: { surf, lang: 'fr', units } }).body;
		expect(html).not.toContain('tv-badge');
		expect(text(html)).not.toContain('meilleur');
		expect(text(html)).not.toContain('(3/5)');
		expect(text(html)).toContain('Houle 1,1 m (9 s)');
		expect(text(html)).not.toMatch(DASH);
		const known = render(SurfTile, {
			props: {
				surf: {
					...surf,
					spots: [{ ...spot, points: 4, outOf: 5, band: 2, best: { time: '15:00', points: 3, outOf: 5 } }]
				},
				lang: 'fr',
				units
			}
		}).body;
		expect(known).toContain('tv-badge');
		expect(text(known)).toContain('meilleur 15:00 (3/5)');
	});

	it('the figures of a club: a figure unknown leaves its card out', () => {
		const screen = { wind: null, swell: null, tide: null } as unknown as TvScreen;
		const none = render(Figures, { props: { screen, lang: 'fr' } }).body;
		expect(none).not.toContain('tv-card tv-fig');
		expect(text(none)).not.toMatch(DASH);
		const some = render(Figures, {
			props: {
				screen: { wind, swell, tide: { ...tide, next: [{ kind: 'low', time: '' }] } } as unknown as TvScreen,
				lang: 'fr'
			}
		}).body;
		expect(some.match(/tv-card tv-fig/g)).toHaveLength(3);
		expect(text(some)).toContain('Vent');
		expect(text(some)).toContain('BM');
		expect(text(some)).not.toContain('Coefficient');
		expect(text(some)).not.toMatch(DASH);
	});

	it('a verdict: none when the activity cannot be judged, its line says so', () => {
		expect(verdictWord('fr', null)).toBe('');
		expect(verdictWord('fr', 'good')).toBe('BON');
		const activity: TvActivity = {
			id: 'surf',
			available: false,
			verdict: null,
			slot: null,
			reason: null,
			chips: [],
			cells: [],
			marks: []
		};
		const html = text(render(VerdictTile, { props: { activity, lang: 'fr' } }).body);
		expect(html).toContain('ne peut pas être jugé ici');
		expect(html).not.toMatch(DASH);
		const list = text(render(ConditionsTile, { props: { activities: [activity], lang: 'fr' } }).body);
		expect(list).toContain('ne peut pas être jugé ici');
		expect(list).not.toMatch(DASH);
	});

	it('the banner: without the time of the data, the words alone', () => {
		expect(freshText('fr', 'offline', null)).toBe('hors ligne');
		expect(freshText('fr', 'staleData', null)).toBe('données anciennes');
		expect(freshText('en', 'offline', null)).toBe('offline');
		expect(freshText('fr', 'offline', '14:05')).toBe('hors ligne, dernière mise à jour 14:05');
		expect(freshText('en', 'staleData', '14:05')).toBe('data of 14:05');
	});
});

describe('the icon of a verdict unknown', () => {
	it('is a dashed circle, empty: no bar, that would read as a dash', () => {
		const none = render(VerdictIcon, { props: { verdict: null } }).body;
		expect(none).toContain('stroke-dasharray');
		expect(none).not.toContain('<path');
		expect(render(VerdictIcon, { props: { verdict: 'good' } }).body).toContain('<path');
	});
});

describe('the banners of a screen', () => {
	// A spot made up for the test, with no answer at all: the screen of a place whose data are old.
	const madeUp = {
		id: 'spot-a',
		name: 'Spot A',
		place: null,
		lat: 47.8,
		lon: -4.35,
		facing: 270
	} as unknown as SurfSpot;
	const params = parseTvParams(new URLSearchParams('spot=spot-a'));
	const bare = buildScreen({
		now: 1_797_000_000,
		lang: 'fr',
		params,
		spot: madeUp,
		activities: null,
		forecast: null,
		tide: null,
		sky: null
	});
	const banner = (html: string) => html.match(/id="tv-banner"[^>]*>([^<]*)</)?.[1].trim();
	const attr = (html: string, name: string) => html.match(new RegExp(`${name}="([^"]*)"`))?.[1];
	const screens = (stale: boolean, freshLabel: string | null) => {
		const shared: SharedScreen = {
			title: 'Ma page',
			now: 1_797_000_000,
			offsetS: null,
			theme: 'day',
			windows: [],
			units: DEFAULT_UNITS,
			fresh: null,
			stale,
			partial: true,
			panels: [],
			credit: ''
		};
		return [
			render(Screen, {
				props: { screen: { ...bare, stale }, params, lang: 'fr', qr: null, build: 'b', freshLabel }
			}).body,
			render(SharedScreenView, { props: { screen: shared, params, lang: 'fr', build: 'b', freshLabel } }).body
		];
	};

	it('old data without their time: « données anciennes », and « hors ligne » for the script, never « de – »', () => {
		for (const html of screens(true, null)) {
			expect(banner(html)).toBe('données anciennes');
			expect(attr(html, 'data-stale')).toBe('données anciennes');
			expect(attr(html, 'data-offline')).toBe('hors ligne');
		}
	});

	it('old data with their time say it; fresh data say nothing', () => {
		for (const html of screens(true, '14:05')) {
			expect(banner(html)).toBe('données de 14:05');
			expect(attr(html, 'data-stale')).toBe('données de 14:05');
			expect(attr(html, 'data-offline')).toBe('hors ligne, dernière mise à jour 14:05');
		}
		for (const html of screens(false, null)) expect(banner(html)).toBe('');
	});
});
