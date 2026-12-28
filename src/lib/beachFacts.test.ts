import { describe, expect, it } from 'vitest';
import { beachBathing, beachNotes, beachTide, beachWater } from './beachFacts';
import { tideMark } from './placeMarks';
import type { SeaPlace } from './sea/places';
import { BREST, MIDNIGHT, PLACES } from './tideCoefficients.fixture';
import type { TideExtreme } from './tides';
import type { PointWeather } from './types';

const NOW = Date.UTC(2026, 11, 26, 9, 0) / 1000; // 10:00 in Capbreton
const CAPBRETON = { lat: 43.65, lon: -1.45 };

/** The turns of the sea as `GET /v1/beaches/tides` gives them: from the one before now. */
const TURNS: TideExtreme[] = [
	{ t: NOW - 3 * 3600, kind: 'low', h: -1.9, range: null },
	{ t: NOW + 3 * 3600 + 600, kind: 'high', h: 1.8, range: 3.7 },
	{ t: NOW + 9 * 3600 + 1200, kind: 'low', h: -1.8, range: 3.6 }
];
const COEFFICIENTS = [
	{ t: NOW - 9 * 3600, value: 71 },
	{ t: NOW + 4 * 3600, value: 78 }
];

const sea = {
	waveM: 1.34,
	waveDeg: 290,
	wavePeriodS: 9.4,
	swellM: null,
	swellDeg: null,
	swellPeriodS: null,
	currentKmh: null,
	currentDeg: null,
	seaTempC: 13.4,
	stale: false,
	attribution: null
};
const weather = (marine: PointWeather['marine'], uvMax: number | null) =>
	({ marine, utcOffsetS: 3600, daily: [{ date: '2026-12-26', uvMax }] }) as unknown as PointWeather;
const plain = (s: string | null | undefined) => s?.replace(/[\u00a0\u202f]/g, ' ') ?? null;

describe('the sea of a beach in its card', () => {
	it('says its waves, its water and the UV index of its day', () => {
		const said = beachWater('fr', weather(sea, 1.2), NOW, true).map((f) => [
			f.key,
			plain(f.value),
			plain(f.sub)
		]);
		expect(said).toEqual([
			['waves', '1,3 m', '9 s · O'],
			['water', '13°', 'en surface'],
			['uv', '1', 'au plus aujourd’hui']
		]);
		expect(beachWater('en', weather(sea, 1.2), NOW, true).map((f) => f.label)).toEqual([
			'Waves',
			'Water',
			'UV'
		]);
	});

	it('leaves out what is not known, never a dash', () => {
		expect(beachWater('fr', weather(null, null), NOW, true)).toEqual([]);
		const calm = beachWater(
			'fr',
			weather({ ...sea, wavePeriodS: null, waveDeg: null, seaTempC: null }, null),
			NOW,
			true
		);
		expect(calm.map((f) => [f.key, f.sub])).toEqual([['waves', '']]);
	});

	it('says nothing of the sea at a beach that is not known to be by it, a lake beside the ocean', () => {
		expect(beachWater('fr', weather(sea, 1.2), NOW, false).map((f) => f.key)).toEqual(['uv']);
	});

	it('gives the next two waters at the clock of the beach, and the coefficient of the first', () => {
		const tide = beachTide('fr', TURNS, COEFFICIENTS, CAPBRETON, NOW)!;
		expect([tide.label, plain(tide.value), plain(tide.sub), plain(tide.after)]).toEqual([
			'Pleine mer',
			'13 h 10',
			'la mer monte · coef. 78 (estimé)',
			'Basse mer 19 h 20'
		]);
		expect(tide.mark).toMatchObject({ rising: true, next: NOW + 3 * 3600 + 600 });
		expect(plain(beachTide('en', TURNS, COEFFICIENTS, CAPBRETON, NOW + 4 * 3600)!.sub)).toBe(
			'the tide is falling · coef. 78 (estimated)'
		);
		// Before the high water of the morning, the tide of the night was the nearest one.
		expect(plain(beachTide('fr', TURNS, COEFFICIENTS, CAPBRETON, NOW - 2.9 * 3600)!.sub)).toBe(
			'la mer monte · coef. 78 (estimé)'
		);
		// The Réunion, three hours later than mainland France in winter.
		expect(plain(beachTide('fr', TURNS, [], { lat: -21.1, lon: 55.3 }, NOW)!.value)).toBe('16 h 10');
	});

	it('has no coefficient out of the Atlantic coast of France nor before it is read', () => {
		expect(beachTide('fr', TURNS, [], CAPBRETON, NOW)!.sub).toBe('la mer monte');
		for (const at of [
			{ lat: 43.69, lon: 7.27 },
			{ lat: 16.2, lon: -61.5 }
		])
			expect(beachTide('fr', TURNS, COEFFICIENTS, at, NOW)!.sub).toBe('la mer monte');
		expect(beachTide('fr', undefined, COEFFICIENTS, CAPBRETON, NOW)).toBeNull();
		expect(beachTide('fr', TURNS, [], CAPBRETON, NOW + 10 * 3600)).toBeNull();
	});

	it.each(Object.entries(PLACES))(
		'has the coefficient of the tide it says at %s, before and after each low water and over midnight',
		(_, place) => {
			const sub = (now: number, list = BREST) => plain(beachTide('fr', place.turns, list, place, now)!.sub);
			const lows = place.turns.filter((e) => e.kind === 'low');
			expect(lows.length).toBeGreaterThan(1);
			const moments = [...lows.flatMap((e) => [e.t - 60, e.t + 60]), MIDNIGHT - 60, MIDNIGHT + 60];
			let left = 0;
			for (const now of moments) {
				const next = place.turns.find((e) => e.t > now);
				if (!next) continue;
				const way = next.kind === 'high' ? 'la mer monte' : 'la mer descend';
				expect(sub(now)).toBe(`${way} · coef. ${next.coefficient} (estimé)`);
				// A list that starts at the hour now, as the tide of a point asked without a start: the right one, or none.
				const cut = sub(
					now,
					BREST.filter((c) => c.t >= now - (now % 3600))
				);
				expect([way, sub(now)]).toContain(cut);
				if (cut === way) left++;
			}
			expect(left).toBeGreaterThan(0);
		}
	);

	it('says that there is hardly any tide where its pill has the flag alone, never its hours', () => {
		const flat = TURNS.map((e) => ({ ...e, h: e.h / 20 }));
		const nice = beachTide('fr', flat, COEFFICIENTS, { lat: 43.69, lon: 7.29 }, NOW)!;
		expect(tideMark(flat, NOW)).toBeNull();
		expect([nice.label, nice.value, nice.sub, nice.after, nice.mark]).toEqual([
			'Marée',
			'Faible',
			'presque pas de marée',
			null,
			null
		]);
	});

	it('says that the waves and the water are of an earlier answer, only when they are shown', () => {
		const old = weather({ ...sea, stale: true }, 1.2);
		const said = (w: PointWeather, bySea: boolean) =>
			beachNotes('fr', w, beachWater('fr', w, NOW, bySea), null).map(plain);
		expect(said(old, true)).toEqual(['Vagues et eau : valeurs d’une réponse précédente.']);
		expect(said(old, false)).toEqual([]);
		expect(said(weather(sea, 1.2), true)).toEqual([]);
		const tide = beachTide('fr', TURNS, [], CAPBRETON, NOW);
		expect(beachNotes('fr', null, [], tide)).toEqual(['Marée calculée par Vigie.']);
	});

	it('gives the class of the bathing site beside it, and nothing for one that has none', () => {
		const place = { id: 'bathing-x', type: 'bathing', name: 'Le Prévent', quality: 'excellent' } as SeaPlace;
		const word = (q: string) => `<${q}>`;
		expect(beachBathing('fr', { place, km: 0.3 }, word)).toMatchObject({
			value: '<excellent>',
			sub: 'Le Prévent · classe de l’eau, 2021 à 2024',
			quality: 'excellent'
		});
		for (const quality of [null, 'unclassified'] as const)
			expect(beachBathing('fr', { place: { ...place, quality }, km: 0.3 }, word)).toBeNull();
		expect(beachBathing('fr', null, word)).toBeNull();
	});
});
