import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { climateFromApi, type ClimateResponse } from './climate';
import ClimatePanel from './components/ClimatePanel.svelte';
import HereBoard from './components/HereBoard.svelte';
import { calendarDay, dateTime, number, relative } from './format';
import { translator } from './i18n';
import { placeFormat } from './placeFormat';
import type { PlaceState } from './placeState.svelte';
import { areaWind } from './skiAreas';
import { pillHtml, type TownPill } from './townMarkers';
import { pillLabel, type TownReading } from './townWeather';
import { pointFromApi } from './transform';
import type { PointWeather } from './types';
import { DEFAULT_UNITS } from './units';
import { compass } from './weather';
import { boardPalette } from './widget/board';
import { fmt } from './widget/boardArt';

// An unknown value is written as nothing, never as a dash (the owner, 2026-12-20: « aucun tiret pour une valeur inconnue », as on
// the card); the element that writes it is left out by its caller.
describe('an unknown value', () => {
	it('is written as nothing by the formats of the site', () => {
		expect(number('fr', null)).toBe('');
		expect(dateTime('fr', null)).toBe('');
		expect(relative('fr', null, 1000)).toBe('');
		expect(calendarDay('fr', null)).toBe('');
		expect(calendarDay('fr', 'not a day')).toBe('');
		expect(compass('fr', null)).toBe('');
		expect(fmt('fr', null)).toBe('');
		// A known one as before: 0 is a value, never taken for an unknown.
		expect(number('fr', 0)).toBe('0');
		expect(fmt('fr', 0)).toBe('0');
		expect(placeFormat('fr', DEFAULT_UNITS).deg(0)).toBe('0');
		expect(placeFormat('fr', DEFAULT_UNITS).deg(null)).toBe('');
	});
});

// The normals of the month (`ClimatePanel`), on the recorded answer of Corte (e2e/fixtures/climate-corte.json), once as it is and
// once with its normals, its records and their days unknown: never a dash, never a record « le » without its day, never a
// gauge's « () » without its year.
const text = (body: string) =>
	body
		.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, ' ')
		.replace(/&nbsp;|\u00a0/g, ' ')
		.replace(/\s+/g, ' ');
const corte = (): ClimateResponse =>
	climateFromApi(
		JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'climate-corte.json'), 'utf-8'))
	)!;

describe('the normals of the month', () => {
	type Value = Parameters<typeof render<typeof ClimatePanel>>[1] extends { props?: infer P } ? P : never;
	const shown = (value: ClimateResponse, tmax: number | null) => {
		const props = { lang: 'fr', units: DEFAULT_UNITS, value, tmax, tmin: null } as unknown as Value;
		return text(render(ClimatePanel, { props: { ...props, part: 'details' } }).body);
	};

	it('write the recorded answer with its days and years', () => {
		const c = corte();
		expect(c.normals && c.records && c.station).toBeTruthy();
		const all = shown(c, 18);
		expect(all).not.toMatch(/[–—]/);
		expect(all).toMatch(/record .+ le \d/);
	});

	it('leave out what is unknown, never a dash nor a dangling word', () => {
		const c = corte();
		const blank = { value: null, period: null };
		const unknown: ClimateResponse = {
			...c,
			normals: Object.fromEntries(
				Object.keys(c.normals!).map((k) => [k, blank])
			) as ClimateResponse['normals'],
			records: {
				tmax: { ...c.records!.tmax, date: null },
				tmin: { ...c.records!.tmin, date: null },
				rainDay: { ...c.records!.rainDay, date: null },
				gust: { ...c.records!.gust, date: null }
			}
		};
		for (const tmax of [null, 18]) {
			const all = shown(unknown, tmax);
			expect(all, String(tmax)).not.toMatch(/[–—]/);
			expect(all).not.toMatch(/\ble\s*[,.)]|\ble\s*$|\(\s*\)|:\s*°|\bà\s*°/);
		}
		// The records without their days still said.
		expect(shown(unknown, null)).toMatch(/record/);
	});
});

// The components that write these values, rendered with each value unknown, then 0: the element and its words leave with an
// unknown value, and stay for 0.
describe('the normals of the month, their summary and gauge', () => {
	type Value = Parameters<typeof render<typeof ClimatePanel>>[1] extends { props?: infer P } ? P : never;
	const panel = (value: ClimateResponse, part: 'summary' | 'details') =>
		render(ClimatePanel, {
			props: { lang: 'fr', units: DEFAULT_UNITS, value, tmax: null, tmin: null, part } as unknown as Value
		}).body;
	const withNormals = (tmin: number | null, tmax: number | null, dated = true): ClimateResponse => {
		const c = corte();
		const day = (d: string | null) => (dated ? d : null);
		return {
			...c,
			normals: {
				...c.normals!,
				tmin: { ...c.normals!.tmin, value: tmin },
				tmax: { ...c.normals!.tmax, value: tmax }
			},
			records: {
				tmax: { ...c.records!.tmax, date: day(c.records!.tmax.date) },
				tmin: { ...c.records!.tmin, date: day(c.records!.tmin.date) },
				rainDay: { ...c.records!.rainDay, date: day(c.records!.rainDay.date) },
				gust: { ...c.records!.gust, date: day(c.records!.gust.date) }
			}
		};
	};
	const ends = (body: string) =>
		text(/<div class="ends[^"]*"[^>]*>([^]*?)<\/div>/.exec(body)?.[1] ?? '').trim();

	it('say the normals of the month without a day only when both are known, 0 included', () => {
		for (const [tmin, tmax] of [
			[null, null],
			[null, 21.6],
			[8.8, null]
		] as const) {
			const out = panel(withNormals(tmin, tmax), 'summary');
			expect(out, `${tmin} ${tmax}`).not.toMatch(/class="line/);
			expect(text(out)).not.toMatch(/Normales/);
		}
		expect(text(panel(withNormals(0, 0), 'summary'))).toMatch(/Normales [^:]+ : 0° à 0°/);
	});

	it('write the ends of the gauge with their years, or without them when unknown, never « () »', () => {
		const dated = ends(panel(withNormals(8.8, 21.6), 'summary'));
		expect(dated).toMatch(/^record froid 0° \(2021\) .+ record 31° \(2022\)$/);
		const undated = ends(panel(withNormals(8.8, 21.6, false), 'summary'));
		expect(undated).toMatch(/^record froid 0° .+ record 31°$/);
		expect(undated).not.toMatch(/\(|\)/);
	});

	it('write a record without its day as the record alone, never « le » without its day', () => {
		const notes = (value: ClimateResponse) =>
			[...panel(value, 'details').matchAll(/<span class="rec[^"]*"[^>]*>([^<]*)<\/span>/g)].map(([, t]) =>
				text(t).trim()
			);
		expect(notes(withNormals(8.8, 21.6))).toEqual([
			'record 31 °C le 22 oct. 2022',
			'record 0,2 °C le 15 oct. 2021',
			'record 104,8 mm en un jour, le 1er oct. 2015'
		]);
		expect(notes(withNormals(8.8, 21.6, false))).toEqual([
			'record 31 °C',
			'record 0,2 °C',
			'record 104,8 mm en un jour'
		]);
	});

	it('leave out a row with neither its normal nor its record, and keep a normal of 0', () => {
		const c = corte();
		const blank = { value: null, period: null };
		const none = { value: null, date: null, since: null, until: null };
		const empty: ClimateResponse = {
			...c,
			normals: Object.fromEntries(
				Object.keys(c.normals!).map((k) => [k, blank])
			) as ClimateResponse['normals'],
			records: { tmax: none, tmin: none, rainDay: none, gust: none } as unknown as ClimateResponse['records']
		};
		expect(panel(empty, 'details')).not.toMatch(/<tr/);
		const frost = { ...empty, normals: { ...empty.normals!, frostDays: { value: 0, period: '1991-2020' } } };
		const rows = [...panel(frost, 'details').matchAll(/<tr[^>]*>([^]*?)<\/tr>/g)].map(([, r]) =>
			text(r).trim()
		);
		expect(rows).toEqual(['Jours de gel 0 j']);
	});
});

describe('the panel « here »', () => {
	// The board finds today by its date: the clock is the recording's.
	beforeEach(() => {
		const { server_utc } = JSON.parse(
			readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'point.json'), 'utf-8')
		);
		vi.useFakeTimers({ now: server_utc * 1000, toFake: ['Date'] });
	});
	afterEach(() => void vi.useRealTimers());

	const recorded = (): PointWeather =>
		pointFromApi(JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'point.json'), 'utf-8')));
	const board = (current: Partial<NonNullable<PointWeather['current']>>) => {
		const w = recorded();
		w.current = { ...w.current!, ...current };
		const state = {
			lang: 'fr',
			units: DEFAULT_UNITS,
			w,
			order: [],
			tide: null,
			readAt: null
		} as unknown as PlaceState;
		return render(HereBoard, { props: { state, dark: true } }).body;
	};
	const temp = (body: string) => /<span class="t[\s"][^>]*>([^<]*)<\/span>/.exec(body)?.[1] ?? null;

	it('leaves out the temperature of now when unknown, and writes 0°', () => {
		expect(temp(board({ tempC: null }))).toBeNull();
		expect(text(board({ tempC: null }))).not.toMatch(/(^|\s)°/);
		expect(temp(board({ tempC: 0 }))).toBe('0°');
	});

	it('leaves out the feeling and the humidity when unknown, each with its words, and writes them at 0', () => {
		const tr = translator('fr');
		const bare = board({ feelsLikeC: null, humidityPct: null });
		const none = text(bare);
		expect(none).not.toMatch(/ressenti|humidité/);
		// Nor its line left empty beside the sky's words.
		const words = /<div class="d[\s"][^>]*>([^]*?)<\/div>/.exec(bare)?.[1] ?? '';
		const spans = [...words.matchAll(/<span[^>]*>([^]*?)<\/span>/g)].map(([, t]) => text(t).trim());
		expect(spans.length).toBeGreaterThan(0);
		expect(spans).not.toContain('');
		const feelsOnly = text(board({ feelsLikeC: 0, humidityPct: null }));
		expect(feelsOnly).toContain(tr('board.feels', { t: '0' }));
		expect(feelsOnly).not.toMatch(/humidité|ressenti 0° ·/);
		// Compared as text(): the « % » of French comes after a no-break space, which text() makes ordinary.
		expect(text(board({ feelsLikeC: null, humidityPct: 0 }))).toContain(text(tr('board.humidity', { v: 0 })));
		expect(text(board({ feelsLikeC: 0, humidityPct: 0 }))).toContain(
			text(`${tr('board.feels', { t: '0' })} · ${tr('board.humidity', { v: 0 })}`)
		);
	});
});

describe('the pill of a town on the map', () => {
	const reading = (temp: number | null): TownReading => ({
		kind: 'soleil',
		temp,
		tempMin: null,
		rainMm: null,
		wind: null,
		windDeg: null,
		day: true
	});
	const pill = (temp: number | null) =>
		({ name: 'Ajaccio', reading: reading(temp), label: '' }) as unknown as TownPill;
	const P = boardPalette('dark');

	it('reads its name alone aloud when its temperature is unknown, and 0° when it is 0', () => {
		expect(pillLabel('fr', 'Ajaccio', reading(null))).toBe('Ajaccio');
		expect(pillLabel('fr', 'Ajaccio', reading(0))).toBe(
			translator('fr')('towns.pill', { name: 'Ajaccio', t: '0' })
		);
		expect(pillLabel('fr', 'Ajaccio', { ...reading(null), wind: 50 })).toBe(
			`Ajaccio, ${translator('fr')('towns.pillWind', { v: '50' })}`
		);
		for (const t of [null, 0, 12]) expect(pillLabel('fr', 'Ajaccio', reading(t))).not.toMatch(/[–—]/);
	});

	it('shows no temperature when it is unknown, and 0° when it is 0', () => {
		expect(pillHtml(pill(null), P, 'fr')).not.toMatch(/<b\b|°/);
		expect(pillHtml(pill(0), P, 'fr')).toMatch(/<b style="color:[^"]+">0°<\/b>/);
	});
});

describe('the wind of a ski area', () => {
	// The model's wind, 10 m above the ground of its cell: never said to be the summit's (the study of 2026-12-21).
	it('says its wind at 10 m, a gust alone, or nothing', () => {
		const none = { windKmh: null, windDeg: null, gustKmh: null };
		expect(areaWind('fr', none)).toBe('');
		expect(areaWind('fr', { ...none, gustKmh: 40 })).toBe('Vent (10\u00a0m)\u00a0: rafales 40 km/h');
		expect(areaWind('en', { ...none, gustKmh: 40 })).toBe('Wind (10\u00a0m): gusts 40 km/h');
		expect(areaWind('fr', { ...none, windKmh: 0 })).toBe('Vent (10\u00a0m)\u00a0: 0 km/h');
		expect(areaWind('fr', { windKmh: 12, windDeg: 0, gustKmh: 40 })).toBe(
			`Vent (10\u00a0m)\u00a0: 12 km/h ${compass('fr', 0)} (rafales 40 km/h)`
		);
		expect(areaWind('en', { windKmh: 12, windDeg: null, gustKmh: null })).toBe('Wind (10\u00a0m): 12 km/h');
		const card = readFileSync(join(process.cwd(), 'src/lib/components/SkiAreaCard.svelte'), 'utf-8');
		expect(card).toContain("{@const wind = cur ? areaWind(lang, cur) : ''}");
		expect(card).not.toMatch(/tr\('w\.wind'\)|summitWind/);
	});
});
