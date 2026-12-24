// The gusts and hail soon of the API read, the rule that tells an episode once, and the words of a notification. The places and
// their steps are made up; the API's own answer is e2e/fixtures/gusts-hail-soon.json (gustAlerts.db.test.ts reads it).
import { describe, expect, it } from 'vitest';
import {
	CALM_FOR_S,
	decideEpisode,
	gustCell,
	gustHailFromApi,
	gustHailMessage,
	gustReading,
	hailReading,
	MAX_GAP_S,
	MAX_RUN_AGE_S,
	UNKNOWN_GUST_HAIL,
	usableGustHail,
	type EpisodeState,
	type GustHailPlace,
	type ToldGustHail
} from './gustHail';

const MIN = 60;
// 2026-11-30, 13:00 UTC: 14:00 in Paris. The run of 12:00 UTC (13:00 in Paris).
const NOW = Date.UTC(2026, 10, 30, 13) / 1000;
const RUN = NOW - 60 * MIN;
/** The end of the 15 minutes `i` (0: the one under way). */
const end = (i: number) => NOW + (i + 1) * 15 * MIN;
/** A place read at NOW: 24 steps of 15 minutes (6 hours), calm unless some steps are given. */
function place(gusts: Record<number, number> = {}, hail: Record<number, number> = {}): GustHailPlace {
	const steps = [...Array(24).keys()];
	return {
		status: 'ok',
		source: 'meteofrance_shortterm',
		runUtc: RUN,
		stepEndUtc: steps.map(end),
		gustKmh: steps.map((i) => gusts[i] ?? 35),
		hailKgM2: steps.map((i) => hail[i] ?? 0)
	};
}
/** Gusts over 70 km/h from 15:30 to 16:30 (Paris), 86 km/h at 16:00. */
const windy = place({ 6: 74, 7: 86, 8: 81, 9: 72 });

describe('the answer of the API', () => {
	const ok = {
		lat: 47.75,
		lon: -3.35,
		status: 'ok',
		source: 'meteofrance_shortterm',
		run_utc: RUN,
		interval_minutes: 15,
		step_end_utc: [end(0), end(1)],
		gust_kmh: [41.2, 77],
		hail_kg_m2: [0, 9.5],
		gust_max_kmh: 77
	};

	it('reads each place in the order asked', () => {
		const answer = gustHailFromApi(
			{
				generated_utc: NOW,
				count: 3,
				hail_small_kg_m2: 8,
				hail_kg_m2: 16,
				places: [ok, { lat: 60, lon: 10, status: 'outside' }, { lat: 47.75, lon: -3.35, status: 'unknown' }],
				attribution: 'Source: Météo-France'
			},
			3
		);
		expect(answer).toEqual({
			generatedUtc: NOW,
			hailSmallKgM2: 8,
			attribution: 'Source: Météo-France',
			places: [
				{
					status: 'ok',
					source: 'meteofrance_shortterm',
					runUtc: RUN,
					stepEndUtc: [end(0), end(1)],
					gustKmh: [41.2, 77],
					hailKgM2: [0, 9.5],
					rainMm: []
				},
				{ ...UNKNOWN_GUST_HAIL, status: 'outside' },
				UNKNOWN_GUST_HAIL
			]
		});
	});

	it('parses rain_mm preserving null entries without marking the place unknown', () => {
		const answer = gustHailFromApi(
			{
				generated_utc: NOW,
				places: [
					{ ...ok, rain_mm: [0.4, null] },
					{ lat: 60, lon: 10, status: 'outside', rain_mm: [] }
				]
			},
			2
		);
		expect(answer.places[0].status).toBe('ok');
		expect(answer.places[0].rainMm).toEqual([0.4, null]);
		expect(answer.places[1].rainMm).toEqual([]);
		const sliced = usableGustHail(answer.places[0], end(0) + 1);
		expect(sliced?.rainMm).toEqual([null]);
	});

	it('makes a place whose steps do not fit unknown, never calm', () => {
		const bad = [
			{ ...ok, run_utc: null },
			{ ...ok, step_end_utc: [] },
			{ ...ok, gust_kmh: [41.2] },
			{ ...ok, hail_kg_m2: [0, '9.5'] },
			{ ...ok, step_end_utc: [end(1), end(0)] },
			{ ...ok, status: 'later' },
			null
		];
		const answer = gustHailFromApi({ generated_utc: NOW, places: bad }, bad.length);
		expect(answer.places).toEqual(bad.map(() => UNKNOWN_GUST_HAIL));
		// Météo-France's small hail when the API does not say it.
		expect(answer.hailSmallKgM2).toBe(8);
		expect(answer.attribution).toBeNull();
	});

	it('throws on what is not an answer', () => {
		expect(() => gustHailFromApi({ generated_utc: NOW, places: [ok] }, 2)).toThrow();
		expect(() => gustHailFromApi({ places: [ok] }, 1)).toThrow();
		expect(() => gustHailFromApi('nothing', 1)).toThrow();
	});

	it('reads the places of one cell of the forecast once', () => {
		expect(gustCell(47.748, -3.371)).toEqual({ lat: 47.75, lon: -3.35 });
		expect(gustCell(47.7249, -3.3749)).toEqual({ lat: 47.7, lon: -3.35 });
		expect(Object.is(gustCell(0.01, -0.01).lon, -0)).toBe(false);
	});
});

describe('a reading', () => {
	it('keeps the steps not yet past', () => {
		const later = usableGustHail(windy, end(1) + 60);
		expect(later?.stepEndUtc).toEqual(windy.stepEndUtc.slice(2));
		expect(later?.gustKmh).toEqual(windy.gustKmh.slice(2));
		expect(later?.hailKgM2).toEqual(windy.hailKgM2.slice(2));
		expect(usableGustHail(windy, NOW)).toEqual(windy);
	});

	it('pauses on a run older than 2 h 30, a run with every step past, a place not read', () => {
		expect(usableGustHail(windy, RUN + MAX_RUN_AGE_S)).not.toBeNull();
		expect(usableGustHail(windy, RUN + MAX_RUN_AGE_S + 1)).toBeNull();
		expect(
			usableGustHail({ ...windy, stepEndUtc: windy.stepEndUtc.map((e) => e - 7 * 3600) }, NOW)
		).toBeNull();
		expect(usableGustHail(UNKNOWN_GUST_HAIL, NOW)).toBeNull();
		expect(usableGustHail({ ...UNKNOWN_GUST_HAIL, status: 'outside' }, NOW)).toBeNull();
	});

	it('finds the episode of gusts over the threshold, and calm only 10 km/h under it', () => {
		expect(gustReading(windy, 70)).toEqual({
			episode: { start: NOW + 90 * MIN, end: NOW + 150 * MIN, peak: 86, peakUtc: NOW + 120 * MIN },
			calm: false
		});
		expect(gustReading(windy, 90)).toEqual({ episode: null, calm: false });
		expect(gustReading(windy, 100)).toEqual({ episode: null, calm: true });
		// 60 km/h is not over 70, nor calm for it.
		expect(gustReading(place({ 3: 60 }), 70)).toEqual({ episode: null, calm: false });
		expect(gustReading(place({ 3: 59.9 }), 70)).toEqual({ episode: null, calm: true });
	});

	it('finds the hail from Météo-France\'s small hail, "hail" from 16 kg/m2, and calm under half the small hail', () => {
		expect(hailReading(place({}, { 4: 9, 5: 8 }))).toEqual({
			episode: { start: NOW + 60 * MIN, end: NOW + 90 * MIN, peak: 9, peakUtc: NOW + 75 * MIN, hail: false },
			calm: false
		});
		expect(hailReading(place({}, { 4: 17 })).episode?.hail).toBe(true);
		expect(hailReading(place({}, { 4: 7.9 }))).toEqual({ episode: null, calm: false });
		expect(hailReading(place({}, { 4: 3.9 }))).toEqual({ episode: null, calm: true });
		expect(hailReading(place({}, { 4: 6 }), 12).episode).toBeNull();
	});
});

describe('the rule of an episode', () => {
	const armed: EpisodeState = { lastEventUtc: null, calmSince: null, readAt: null };
	const stormy = gustReading(windy, 70);
	const calm = gustReading(place(), 70);

	it('tells an episode once, then waits for an hour of calm', () => {
		let { state, tell } = decideEpisode(armed, stormy, NOW, false);
		expect(tell).toEqual(stormy.episode);
		expect(state).toEqual({ lastEventUtc: NOW + 90 * MIN, calmSince: null, readAt: NOW });
		// The same gusts, a forecast that moves: not news.
		({ state, tell } = decideEpisode(state, gustReading(place({ 10: 92 }), 70), NOW + 5 * MIN, false));
		expect(tell).toBeNull();
		// Calm every 5 minutes: armed again after an hour.
		let at = NOW + 10 * MIN;
		({ state } = decideEpisode(state, calm, at, false));
		expect(state.calmSince).toBe(at);
		const since = at;
		while (at < since + CALM_FOR_S - 5 * MIN) {
			at += 5 * MIN;
			({ state, tell } = decideEpisode(state, calm, at, false));
			expect(state.lastEventUtc).not.toBeNull();
		}
		({ state, tell } = decideEpisode(state, calm, since + CALM_FOR_S, false));
		expect(state).toEqual({ lastEventUtc: null, calmSince: null, readAt: since + CALM_FOR_S });
		({ tell } = decideEpisode(state, stormy, since + CALM_FOR_S + 5 * MIN, false));
		expect(tell).not.toBeNull();
	});

	it('starts the calm again after a step over the threshold of return, a gap, or a place not read', () => {
		const told = decideEpisode(armed, stormy, NOW, false).state;
		const calming = decideEpisode(told, calm, NOW + 5 * MIN, false).state;
		expect(calming.calmSince).toBe(NOW + 5 * MIN);
		expect(decideEpisode(calming, gustReading(place({ 3: 61 }), 70), NOW + 10 * MIN, false).state).toEqual({
			lastEventUtc: NOW + 90 * MIN,
			calmSince: null,
			readAt: NOW + 10 * MIN
		});
		// Read again 21 minutes later: what came between is not known.
		expect(decideEpisode(calming, calm, NOW + 5 * MIN + MAX_GAP_S + 60, false).state.calmSince).toBe(
			NOW + 5 * MIN + MAX_GAP_S + 60
		);
		expect(decideEpisode(calming, calm, NOW + 5 * MIN + MAX_GAP_S, false).state.calmSince).toBe(
			NOW + 5 * MIN
		);
		// Unknown: never calm, nothing told, the episode still the last one.
		expect(decideEpisode(calming, null, NOW + 10 * MIN, false)).toEqual({
			state: { ...calming, calmSince: null },
			tell: null
		});
		expect(decideEpisode(armed, null, NOW, false)).toEqual({ state: armed, tell: null });
	});

	it('tells nothing in the quiet hours, and the morning tells the episode still ahead', () => {
		let { state, tell } = decideEpisode(armed, stormy, NOW, true);
		expect(tell).toBeNull();
		expect(state.lastEventUtc).toBeNull();
		({ state, tell } = decideEpisode(state, stormy, NOW + 5 * MIN, false));
		expect(tell).toEqual(stormy.episode);
	});

	it('tells nothing when nothing is ahead', () => {
		expect(decideEpisode(armed, calm, NOW, false)).toEqual({
			state: { lastEventUtc: null, calmSince: null, readAt: NOW },
			tell: null
		});
	});
});

describe('the words', () => {
	const gusts = (where: string, p: GustHailPlace = windy): ToldGustHail => ({
		kind: 'gusts_soon',
		place: where,
		episode: gustReading(p, 70).episode!,
		thresholdKmh: 70,
		runUtc: RUN,
		generatedUtc: NOW
	});
	const hail = (where: string, kg: number): ToldGustHail => ({
		kind: 'hail_soon',
		place: where,
		episode: hailReading(place({}, { 4: kg, 5: 8 })).episode!,
		thresholdKmh: null,
		runUtc: RUN,
		generatedUtc: NOW
	});

	it('say the gusts, their peak, the run of the model and that Vigie calculated it', () => {
		expect(gustHailMessage('fr', [gusts('Lorient')], 'Europe/Paris', NOW)).toEqual({
			title: 'Rafales à 86 km/h vers 16\u00a0h · Lorient',
			body:
				'Plus de 70 km/h de 15\u00a0h\u00a030 à 16\u00a0h\u00a030. ' +
				"Calculé par Vigie d'après AROME-PI (Météo-France), prévision de 13\u00a0h lue à 14\u00a0h. Pas une vigilance."
		});
		expect(gustHailMessage('en', [gusts('Lorient')], null, NOW)).toEqual({
			title: 'Gusts of 86 km/h around 16:00 · Lorient',
			body:
				'Over 70 km/h from 15:30 to 16:30. ' +
				'Calculated by Vigie from AROME-PI (Météo-France), forecast of 13:00 read at 14:00. Not a warning.'
		});
		// In the reader's clock.
		expect(gustHailMessage('en', [gusts('Lorient')], 'Europe/London', NOW).title).toBe(
			'Gusts of 86 km/h around 15:00 · Lorient'
		);
	});

	it('say the gusts already blowing', () => {
		const now = { ...gusts('Lorient', place({ 0: 80 })) };
		expect(gustHailMessage('fr', [now], 'Europe/Paris', NOW)).toMatchObject({
			title: 'Rafales à 80 km/h en ce moment · Lorient',
			body: expect.stringMatching(/^Plus de 70 km\/h de 14\u00a0h à 14\u00a0h\u00a015\. /)
		});
		// One that leaves late says when, not "now".
		const late = gustHailMessage('fr', [now], 'Europe/Paris');
		expect(late.title).toMatch(/^Rafales à 80 km\/h vers 14\u00a0h/);
		expect(late.body).toBe(gustHailMessage('fr', [now], 'Europe/Paris', NOW).body);
	});

	it('say small hail or hail', () => {
		expect(gustHailMessage('fr', [hail('Lorient', 9)], 'Europe/Paris', NOW)).toMatchObject({
			title: 'Grêle possible vers 15\u00a0h · Lorient',
			body: expect.stringMatching(
				/^Le modèle prévoit de la petite grêle de 15\u00a0h à 15\u00a0h\u00a030\. Calculé par Vigie/
			)
		});
		expect(gustHailMessage('en', [hail('Lorient', 17)], 'Europe/Paris', NOW)).toMatchObject({
			title: 'Hail possible around 15:00 · Lorient',
			body: expect.stringMatching(/^The model forecasts hail from 15:00 to 15:30\. Calculated by Vigie/)
		});
	});

	it('say several places and both kinds in one notification', () => {
		expect(
			gustHailMessage('fr', [gusts('Lorient'), hail('Lorient', 9), gusts('Brest')], 'Europe/Paris', NOW)
		).toEqual({
			title: 'Rafales et grêle · Lorient, Brest',
			body:
				'Lorient\u00a0: rafales à 86 km/h vers 16\u00a0h et grêle possible vers 15\u00a0h\u00a0; Brest\u00a0: rafales à 86 km/h vers 16\u00a0h. ' +
				"Calculé par Vigie d'après AROME-PI (Météo-France), prévision de 13\u00a0h lue à 14\u00a0h. Pas une vigilance."
		});
		expect(gustHailMessage('en', [gusts('Lorient'), gusts('Brest')], 'Europe/Paris', NOW)).toMatchObject({
			title: 'Gusts · Lorient, Brest',
			// English glues its semicolon, as its colon.
			body: expect.stringMatching(/^Lorient: gusts .+\S; Brest: gusts /)
		});
		expect(gustHailMessage('en', [hail('Lorient', 9), hail('Brest', 9)], 'Europe/Paris', NOW).title).toBe(
			'Hail possible · Lorient, Brest'
		);
	});
});
