import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import en from './i18n/en.js';
import fr from './i18n/fr.js';
import { placeRows, type AuroraState, type RowId, type RowsInput } from './placeRows';
import { DEFAULT_UNITS } from './units';

// The rows of the page of a place: what each says closed, and their order. 22 December 2026, noon in Paris.
const NOW = Date.UTC(2026, 11, 22, 11) / 1000;

const weather = (over: Record<string, unknown> = {}) => ({
	utcOffsetS: 3600,
	current: { tempC: 8.2, code: 61, uv: 0.4 },
	daily: [{ date: '2026-12-22', code: 63, tminC: -2.4, tmaxC: 9.1 }],
	...over
});

/** Lyon with nothing in force, everything read. */
function place(over: Record<string, unknown> = {}): RowsInput {
	const w = 'w' in over ? over.w : weather();
	return {
		lang: 'fr',
		units: DEFAULT_UNITS,
		now: NOW,
		profile: null,
		radiusKm: 50,
		official: 'none',
		here: [],
		failed: [],
		staleCountries: [],
		near: [],
		weather: { key: 'k', status: 'ok', value: w },
		weatherSettled: true,
		country: 'FR',
		bordersFailed: false,
		hasDrought: false,
		drought: null,
		pointDrought: null,
		droughtCovered: true,
		droughtWanted: false,
		droughtState: null,
		avalanchesCovered: true,
		regionsNeeded: false,
		placeRegion: null,
		avalanchesWanted: false,
		avalanchesState: null,
		avalancheSummary: null,
		sargassumCovered: false,
		sargassumState: null,
		sargassum: null,
		sargassumNear: [],
		catnatCovered: true,
		catnatState: { key: 'k', status: 'ok' },
		catnat: { status: 'available', total: 28 },
		climateCovered: true,
		climatePending: false,
		climateState: { key: 'k', status: 'ok' },
		climate: null,
		pollens: null,
		pollensState: null,
		pollenPeaks: [],
		marine: false,
		withSea: false,
		seaPending: false,
		withSurf: false,
		surfAll: null,
		surfNear: [],
		tide: { value: null, state: { key: 'k', status: 'none' }, none: true, now: NOW },
		...over,
		w
	} as unknown as RowsInput;
}
const AURORA = {
	status: 'ok',
	value: { place: { estimate: { level: 'unlikely' } }, kpMax24h: null, unavailable: [] }
} as unknown as AuroraState;

const rows = (s: RowsInput, aurora = AURORA) => placeRows(s, aurora).flatMap((g) => g.rows);
const row = (s: RowsInput, id: RowId, aurora = AURORA) => rows(s, aurora).find((r) => r.id === id);
const ids = (s: RowsInput) => placeRows(s, AURORA).map((g) => [g.group, ...g.rows.map((r) => r.id)]);
const warning = (level: string | null, phenomenon: string | null, event?: string) => ({
	warning: { level, phenomenon, texts: event ? [{ language: 'fr-FR', event }] : [] },
	river: false,
	distanceKm: null
});

describe('the rows of a place', () => {
	it('stand in three groups, those without a value left out', () => {
		expect(ids(place())).toEqual([
			['hinder', 'warnings', 'hazards', 'air', 'catnat'],
			['weather', 'weather'],
			['around', 'sky']
		]);
		expect(row(place(), 'warnings')).toMatchObject({ text: 'aucune', tone: 'calm', opens: true });
		expect(row(place(), 'hazards')).toMatchObject({ title: 'Dangers à moins de 50 km', text: 'aucun' });
		expect(row(place(), 'catnat')?.text).toBe('28 depuis 1982');
		expect(row(place(), 'sky')?.text).toBe('Aurore peu probable');
	});

	it('say the weather of today at the place, with a true minus, or that of now without its day', () => {
		expect(row(place(), 'weather')?.text).toMatch(/ · −2° \/ 9°$/);
		// Past midnight at the place, still the day before in UTC: the day of the place.
		const late = weather({ utcOffsetS: 13 * 3600 });
		expect(row(place({ w: late }), 'weather')?.text).toMatch(/ · 8°$/);
	});

	it('follow the order of the profile, a warning in force before everything', () => {
		const sea = { withSurf: true, surfAll: { status: 'ok', value: { stale: false } }, surfNear: [1, 2] };
		expect(ids(place({ profile: 'surf', ...sea })).map((g) => g[0])).toEqual(['around', 'hinder', 'weather']);
		expect(ids(place({ profile: 'garden' }))[0][0]).toBe('weather');
		expect(ids(place({ profile: 'allergy' }))[0].slice(0, 3)).toEqual(['hinder', 'air', 'warnings']);
		const red = { official: 'warnings', here: [warning('RED', 'wind')] };
		expect(ids(place({ profile: 'surf', ...sea, ...red }))[0].slice(0, 2)).toEqual(['hinder', 'warnings']);
	});
});

describe('a warning in force shows without opening its row', () => {
	it('with its level, the phenomenon of the highest one and how many others', () => {
		const here = [warning('YELLOW', 'thunderstorm'), warning('RED', null, 'Pluie-inondation')];
		expect(row(place({ official: 'warnings', here }), 'warnings')).toMatchObject({
			pill: 'RED',
			text: 'Pluie-inondation +1'
		});
	});

	it('and says beside it that other warnings could not be read', () => {
		const here = [warning('ORANGE', null)];
		const found = row(place({ official: 'warnings', here, failed: ['IT'] }), 'warnings');
		expect(found).toMatchObject({ pill: 'ORANGE', text: '1 en cours' });
		expect(found?.note).toBe(fr['row.someFailed']);
	});
});

describe('a reading that failed shows without opening its row', () => {
	it.each([
		['warnings', { official: 'failed', failed: ['FR'] }],
		['weather', { w: null, weather: { key: 'k', status: 'error' } }],
		['weather', { w: null, weather: { key: 'k', status: 'budget' } }],
		['tide', { tide: { value: null, state: { key: 'k', status: 'error' }, none: false, now: NOW } }],
		['drought', { droughtWanted: true, droughtState: { key: 'k', status: 'error' } }],
		['catnat', { catnat: null, catnatState: { key: 'k', status: 'error' } }],
		['climate', { climateState: { key: 'k', status: 'error' } }]
	] as [RowId, Record<string, unknown>][])('%s', (id, over) => {
		expect(row(place(over), id)).toMatchObject({ text: 'lecture en échec', tone: 'failed' });
	});

	it('the sky too', () => {
		expect(row(place(), 'sky', { status: 'error' })?.tone).toBe('failed');
	});

	it('a water type that could not be read is never shown as free of restrictions', () => {
		const pointDrought = {
			status: 'confirmed_none',
			maxLevel: null,
			availability: { AEP: { status: 'confirmed_none' }, SOU: { status: 'unavailable' } }
		};
		const found = row(place({ hasDrought: true, pointDrought }), 'drought');
		expect(found?.text).not.toBe(fr['row.droughtNone']);
		expect(found?.note).toBe(fr['row.droughtPartial']);
	});
});

describe('what is still read', () => {
	it('keeps its room, and a service that does not cover the country loses it once the country is known', () => {
		const unknown = place({ country: undefined, catnat: null, catnatCovered: false, droughtCovered: false });
		expect(row(unknown, 'catnat')).toMatchObject({ tone: 'pending', opens: false });
		expect(row(unknown, 'drought')).toMatchObject({ tone: 'pending', opens: false });
		const spain = place({ country: 'ES', catnat: null, catnatCovered: false, droughtCovered: false });
		expect(row(spain, 'catnat')).toBeUndefined();
		expect(row(spain, 'drought')).toBeUndefined();
	});
});

describe('the sea', () => {
	const coast = { tide: { value: { now: null }, state: { key: 'k', status: 'ok' }, none: false, now: NOW } };
	it('is offered on the coast, not inland, and keeps its row under the finger that asked for it', () => {
		expect(row(place(), 'sea')).toBeUndefined();
		expect(row(place(coast), 'sea')).toMatchObject({ text: 'vagues, houle, courant', opens: true });
		const asked = { ...coast, marine: true, withSea: true };
		expect(row(place({ ...asked, seaPending: true }), 'sea')).toMatchObject({ tone: 'pending', opens: true });
		expect(row(place(asked), 'sea')?.text).toBe('pas de données ici');
		const w = weather({ marine: { waveM: 1.8, wavePeriodS: 9 } });
		expect(row(place({ ...asked, w }), 'sea')?.text).toBe('1,8 m · 9 s');
	});

	it('is left out where a profile of the sea finds none', () => {
		expect(row(place({ profile: 'sea', withSea: true }), 'sea')).toBeUndefined();
	});
});

describe('the difference with the normal', () => {
	const climate = {
		station: { active: true },
		normals: { tmax: { value: 7 }, tmin: { value: 1 } },
		records: { tmax: { value: 19 }, tmin: { value: -15 } }
	};
	it.each([
		[9.1, '2° de plus'],
		[4, '3° de moins'],
		[7.2, 'dans la normale'],
		[20, 'record de chaleur du mois']
	])('%s °C', (tmaxC, text) => {
		const w = weather({ daily: [{ date: '2026-12-22', code: 3, tminC: 0, tmaxC }] });
		expect(row(place({ climate, w }), 'climate')?.text).toBe(text);
	});
});

it('no row writes a dash, and every text of the rows exists in both languages', () => {
	const keys = Object.keys(fr).filter((k) => k.startsWith('row.'));
	expect(keys.length).toBeGreaterThan(30);
	for (const key of keys) {
		expect((en as Record<string, string>)[key], key).toBeTruthy();
		expect((fr as Record<string, string>)[key], key).not.toMatch(/[–—]/);
	}
	const source = readFileSync(new URL('./placeRows.ts', import.meta.url), 'utf-8');
	expect(source).not.toMatch(/'[^']*[–—][^']*'/);
});
