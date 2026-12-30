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
		hazardsFailed: false,
		hazardsOldSince: null,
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
		droughtCellPart: null,
		droughtAtSea: false,
		avalanchesCovered: true,
		regionsNeeded: false,
		placeRegion: null,
		avalanchesWanted: false,
		avalanchesState: null,
		avalancheSummary: null,
		avalancheUnavailable: false,
		avalancheOver: false,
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
		seaFailed: null,
		withSurf: false,
		surfAll: null,
		surfNear: [],
		tide: { value: null, state: { key: 'k', status: 'none' }, none: true, now: NOW },
		shore: 'open',
		tideShown: (over.tide as { value: unknown } | undefined)?.value ?? null,
		...over,
		w
	} as unknown as RowsInput;
}
const AURORA = {
	status: 'ok',
	value: {
		place: { estimate: { level: 'possible', nightEnd: NOW + 60_000 } },
		kpMax24h: null,
		unavailable: []
	}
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
		expect(row(place(), 'sky')?.text).toBe('Aurore possible');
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

describe('the sky has its row only when an aurora may be seen tonight', () => {
	const aurora = (estimate: unknown) =>
		({
			status: 'ok',
			value: { place: { estimate }, kpMax24h: null, unavailable: [] }
		}) as unknown as AuroraState;
	const tonight = { nightEnd: NOW + 60_000 };

	it('from the level « possible »', () => {
		expect(row(place(), 'sky', aurora({ ...tonight, level: 'likely' }))?.text).toBe('Aurore probable');
		expect(row(place(), 'sky', aurora({ ...tonight, level: 'possible' }))?.text).toBe('Aurore possible');
	});

	it.each([
		['unlikely', aurora({ ...tonight, level: 'unlikely' })],
		['very unlikely', aurora({ ...tonight, level: 'very_unlikely' })],
		['of a level not known', aurora({ ...tonight, level: null })],
		['of a night now over', aurora({ level: 'likely', nightEnd: NOW })],
		['without an estimate', aurora(null)],
		['being read', { status: 'loading' }],
		['not read', { status: 'error' }],
		['past the share of the day', { status: 'budget' }],
		['not asked yet', null]
	] as [string, AuroraState][])('none for one %s', (_, state) => {
		expect(row(place(), 'sky', state)).toBeUndefined();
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

	it('a drought that could not be read at all is said not known, never free of restrictions nor left out', () => {
		const pointDrought = { status: 'unavailable', maxLevel: null, availability: {} };
		expect(row(place({ hasDrought: true, pointDrought }), 'drought')).toMatchObject({
			text: 'inconnue',
			tone: 'failed'
		});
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

describe('what is old, partial or not the place’s own is said by the closed row', () => {
	const OLD = fr['row.stale'];
	const inMassif = { regionsNeeded: true, placeRegion: 'FR-15', avalanchesWanted: true };

	it('the avalanches: an old bulletin, and one the service could not read', () => {
		const a = { status: 'active', maxLevel: 3, stale: true };
		expect(row(place({ ...inMassif, avalancheSummary: a }), 'avalanche')).toMatchObject({ note: OLD });
		const none = { status: 'confirmed_none', maxLevel: null, stale: true };
		expect(row(place({ ...inMassif, avalancheSummary: none }), 'avalanche')?.note).toBe(OLD);
		const answered = { ...inMassif, avalanchesState: { key: 'k', status: 'ok' } };
		expect(row(place({ ...answered, avalancheUnavailable: true }), 'avalanche')?.tone).toBe('failed');
		// A bulletin that is over, of the weather's summary or of a service without outlines (SLF).
		expect(row(place({ ...answered, avalancheOver: true }), 'avalanche')?.tone).toBe('failed');
		expect(row(place({ ...answered, placeRegion: null, avalancheOver: true }), 'avalanche')?.tone).toBe(
			'failed'
		);
		expect(row(place(answered), 'avalanche')).toBeUndefined();
		// Well inside a massif only the weather is asked: without the summary of the bulletin, it could not be read.
		const inside = { ...inMassif, avalanchesWanted: false };
		expect(row(place(inside), 'avalanche')?.tone).toBe('failed');
		expect(row(place({ ...inside, w: null } as never), 'avalanche')).toBeUndefined();
		expect(row(place({ ...inside, placeRegion: null }), 'avalanche')).toBeUndefined();
	});

	it('the drought: an old answer, and one read on the French part of the cell', () => {
		const drought = { status: 'available', maxLevel: 'vigilance', availability: {}, stale: true };
		const over = { hasDrought: true, drought, droughtCellPart: { lat: 50.78, lon: 3.12, country: 'FR' } };
		expect(row(place(over), 'drought')?.note).toBe(`${fr['row.droughtCellPart']} · ${OLD}`);
		expect(row(place({ ...over, droughtAtSea: true }), 'drought')?.note).toBe(
			`${fr['row.droughtCellLand']} · ${OLD}`
		);
		const free = { ...drought, status: 'confirmed_none', maxLevel: null };
		expect(row(place({ hasDrought: true, drought: free }), 'drought')).toMatchObject({
			text: 'aucune restriction',
			note: OLD
		});
	});

	it('the air: the weather that failed, the pollens the service could not read, the old figures', () => {
		for (const status of ['error', 'budget'])
			expect(row(place({ w: null, weather: { key: 'k', status } }), 'air')).toMatchObject({
				text: 'lecture en échec',
				tone: 'failed'
			});
		const pollens = { status: 'available', stale: false };
		const alone = {
			w: null,
			weather: { key: 'k', status: 'error' },
			pollens,
			pollenPeaks: [{ species: 'birch', peak: 96 }]
		};
		expect(row(place(alone), 'air')).toMatchObject({ text: 'Bouleau', note: fr['row.airFailed'] });
		const unread = { pollensState: { key: 'k', status: 'ok', value: { status: 'unavailable' } } };
		expect(row(place(unread), 'air')?.note).toBe(fr['row.pollensFailed']);
		const w = weather({ air: { eaqi: 18, pm25: 4, stale: true } });
		expect(row(place({ w }), 'air')).toMatchObject({ text: 'indice 18', note: OLD });
		expect(row(place({ pollens: { ...pollens, stale: true } }), 'air')?.note).toBe(OLD);
	});

	it('the sea and the sargassum: old figures', () => {
		const w = weather({ marine: { waveM: 1.8, wavePeriodS: 9, stale: true } });
		expect(row(place({ withSea: true, w }), 'sea')).toMatchObject({
			text: '1,8\u00a0m · 9\u00a0s',
			note: OLD
		});
		expect(row(place({ sargassum: { stale: true } }), 'sargassum')?.note).toBe(OLD);
	});

	it('a warning filed under "other": the words of its issuer, never "other"', () => {
		const say = (event?: string) =>
			row(place({ official: 'warnings', here: [warning('YELLOW', 'other', event)] }), 'warnings')?.text;
		expect(say('Risque de chute de blocs')).toBe('Risque de chute de blocs');
		expect(say()).toBe('1 en cours');
	});

	it('the hazards: a list that was not read is not "none", nor are the fires of another radius', () => {
		expect(row(place({ hazardsFailed: true }), 'hazards')).toMatchObject({
			text: 'lecture en échec',
			tone: 'failed'
		});
		const fires = (radiusKm: number, count: number, stale = false) =>
			row(place({ w: weather({ fires: { radiusKm, count, stale } }) }), 'hazards');
		expect(fires(100, 4)).toMatchObject({ note: 'comptés à moins de 100 km' });
		expect(fires(100, 4)?.text).toMatch(/^feux vus par satellite.: 4$/);
		expect(fires(50, 4)?.note).toBeUndefined();
		expect(fires(50, 4, true)?.note).toBe(OLD);
		expect(fires(100, 0)?.text).toBe('aucun');
		// Kept while they could not be read again: said old, beside « aucun » too.
		expect(row(place(), 'hazards')?.note).toBeUndefined();
		expect(row(place({ hazardsOldSince: NOW - 600 }), 'hazards')).toMatchObject({ text: 'aucun', note: OLD });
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
		expect(row(place({ ...asked, w }), 'sea')?.text).toBe('1,8\u00a0m · 9\u00a0s');
	});

	it('says that there is none where a profile of the sea asked for it', () => {
		expect(row(place({ profile: 'sea', withSea: true }), 'sea')).toMatchObject({
			text: 'pas de données ici',
			opens: true
		});
	});

	it('has neither the waves nor the tide of the open sea at a sheltered beach, and says so', () => {
		const calm = place({ ...coast, tideShown: null, shore: 'calm', marine: true, withSea: true });
		expect(row(calm, 'sea')).toMatchObject({ text: 'mer ouverte non confirmée ici', opens: true });
		expect(row(calm, 'tide')).toBeUndefined();
	});

	it('keeps the tide, not the waves, at a beach the sea joins widely', () => {
		const calm = place({ ...coast, shore: 'calm', tideHolds: true, marine: true, withSea: true });
		expect(row(calm, 'sea')).toMatchObject({ text: 'mer ouverte non confirmée ici', opens: true });
		expect(row(calm, 'tide')?.text).toBe('courbe des marées');
	});

	it('shows nothing of the sea while the beach is looked for, nor when that failed', () => {
		const asked = { ...coast, tideShown: null, withSea: true };
		expect(row(place({ ...asked, shore: 'loading' }), 'sea')?.tone).toBe('pending');
		expect(row(place({ ...asked, shore: 'loading' }), 'tide')?.tone).toBe('pending');
		expect(row(place({ ...asked, shore: 'failed' }), 'sea')).toMatchObject({ tone: 'failed', opens: true });
		expect(row(place({ ...asked, shore: 'failed' }), 'tide')?.tone).toBe('failed');
	});

	it('says that its reading failed, the weather staying on show, and that it is made again', () => {
		const asked = { ...coast, marine: true, withSea: true };
		const lost = place({ ...asked, seaFailed: 'error' });
		expect(row(lost, 'sea')).toMatchObject({ tone: 'failed', opens: true });
		expect(row(lost, 'weather')?.tone).toBeUndefined();
		expect(row(place({ ...asked, seaPending: true }), 'sea')?.tone).toBe('pending');
	});
});

describe('the analysis of the day', () => {
	const climate = {
		station: { active: true },
		normals: { tmax: { value: 7 }, tmin: { value: 1 } },
		records: { tmax: { value: 19 }, tmin: { value: -15 } }
	};
	const day = (tmaxC: number, tminC = 1) => ({ daily: [{ date: '2026-12-22', code: 3, tminC, tmaxC }] });
	it.each([
		[9.1, 'Plus chaud que la normale'],
		[4, 'Plus frais que la normale'],
		[7.2, 'Proche des normales'],
		[20, 'Record de chaleur du mois battu']
	])('%s °C', (tmaxC, text) => {
		expect(row(place({ climate, w: weather(day(tmaxC)) }), 'climate')?.text).toBe(text);
	});
	it('is said after the difference with yesterday, but for a record', () => {
		const yesterday = { untilUtc: NOW + 3600, differenceC: -3.6 };
		const text = (tmaxC: number, more = {}) =>
			row(place({ climate, w: weather({ ...day(tmaxC), yesterday }), ...more }), 'climate')?.text;
		expect(text(9.1)).toBe('4° de moins qu’hier');
		expect(text(20)).toBe('Record de chaleur du mois battu');
		// Outside France there is no climate, and the row is there for the two days alone.
		expect(text(9.1, { climate: null })).toBe('4° de moins qu’hier');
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
