// The rain soon of the API read, the rule that tells a new shower from the same one, and the words of a notification. The
// answer is the one of e2e/fixtures/rain-soon.json (made by the API's own code, vigie-api cf6fa58).
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
	DRY_BEFORE_S,
	MAX_GAP_S,
	UNKNOWN_PLACE,
	decide,
	rainCell,
	rainMessage,
	showerOf,
	rainSoonFromApi,
	tellableStart,
	type RainSoonPlace,
	type RuleState
} from './rainSoon';

const fixture = JSON.parse(
	readFileSync(join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', 'rain-soon.json'), 'utf-8')
);

describe('the answer of /v1/rain/soon', () => {
	it('reads each place in the order asked: rain ahead, unknown, dry', () => {
		const answer = rainSoonFromApi(fixture, 3);
		expect(answer.generatedUtc).toBe(fixture.generated_utc);
		expect(answer.attribution).toContain('Météo-France');
		const [lorient, corte, brest] = answer.places;
		expect(lorient).toEqual({
			status: 'ok',
			source: 'meteofrance_piaf',
			horizonMinutes: 60,
			wetNow: false,
			rainStartsUtc: fixture.places[0].rain_starts_utc,
			rainEndsUtc: fixture.places[0].rain_ends_utc,
			maxMmH: 2.4,
			startUtc: fixture.places[0].start_utc,
			intervalMinutes: 5,
			rate5mMmH: fixture.places[0].rate_5m_mm_h,
			radarMmH: null,
			radarNearMmH: null
		});
		expect(corte).toEqual(UNKNOWN_PLACE);
		expect(brest).toMatchObject({
			status: 'ok',
			wetNow: false,
			rainStartsUtc: null,
			maxMmH: 0,
			startUtc: fixture.places[2].start_utc,
			intervalMinutes: 5,
			rate5mMmH: fixture.places[2].rate_5m_mm_h
		});
	});

	it('falls back cleanly when 5-minute step fields are absent', () => {
		const place = rainSoonFromApi(
			{
				...fixture,
				places: [
					{
						status: 'ok',
						source: 'meteofrance_piaf',
						horizon_minutes: 60,
						wet_now: false,
						rain_starts_utc: null,
						rain_ends_utc: null,
						max_mm_h: 0
					}
				]
			},
			1
		).places[0];
		expect(place).toEqual({
			status: 'ok',
			source: 'meteofrance_piaf',
			horizonMinutes: 60,
			wetNow: false,
			rainStartsUtc: null,
			rainEndsUtc: null,
			maxMmH: 0,
			startUtc: null,
			intervalMinutes: null,
			rate5mMmH: [],
			radarMmH: null,
			radarNearMmH: null
		});
	});

	it('is refused when it does not answer every place asked', () => {
		expect(() => rainSoonFromApi(fixture, 2)).toThrow();
		expect(() => rainSoonFromApi({ ...fixture, generated_utc: 'now' }, 3)).toThrow();
		expect(() => rainSoonFromApi(null, 3)).toThrow();
	});

	it('never reads a place as dry when it does not say whether it rains', () => {
		const place = (p: Record<string, unknown>) => rainSoonFromApi({ ...fixture, places: [p] }, 1).places[0];
		expect(place({ ...fixture.places[2], wet_now: null })).toEqual(UNKNOWN_PLACE);
		expect(place({ ...fixture.places[2], status: 'later' })).toEqual(UNKNOWN_PLACE);
		expect(place({ status: 'outside', lat: 59.91, lon: 10.75 })).toEqual({
			...UNKNOWN_PLACE,
			status: 'outside'
		});
	});

	it('puts a point in its cell of 0.01°', () => {
		expect(rainCell(47.7483, -3.3702)).toEqual({ lat: 47.75, lon: -3.37 });
		expect(rainCell(-0.001, 0.004)).toEqual({ lat: 0, lon: 0 });
	});
});

const T = 1_796_026_500; // a 5-minute boundary: 2026-11-30 08:15 UTC
const MIN = 60;
const fresh: RuleState = { drySince: null, lastEventUtc: null, readAt: null };
const dry: RainSoonPlace = {
	status: 'ok',
	source: 'meteofrance_piaf',
	horizonMinutes: 60,
	wetNow: false,
	rainStartsUtc: null,
	rainEndsUtc: null,
	maxMmH: 0
};
const rainAt = (start: number): RainSoonPlace => ({ ...dry, rainStartsUtc: start, maxMmH: 2 });
const wet: RainSoonPlace = { ...dry, wetNow: true, rainStartsUtc: T, maxMmH: 3 };

/** The rule through readings 5 minutes apart from `T`; what it told, by run. */
function runs(
	readings: RainSoonPlace[],
	start = fresh,
	lead = 15
): { told: (number | null)[]; state: RuleState } {
	let state = start;
	const told: (number | null)[] = [];
	readings.forEach((place, i) => {
		const next = decide(state, place, T + i * 5 * MIN, lead);
		state = next.state;
		told.push(next.tell);
	});
	return { told, state };
}

describe('a new shower', () => {
	it('is not the rain already in sight when the rule is made', () => {
		expect(runs([rainAt(T + 10 * MIN), rainAt(T + 10 * MIN)]).told).toEqual([null, null]);
	});

	it('is told once when it starts within the lead time after 30 minutes with no rain in sight', () => {
		// Dry from T to T + 35, the rain announced for T + 50 at T + 35 (in 15 minutes): 50 minutes of dry spell.
		const readings = [...Array(7).fill(dry), rainAt(T + 50 * MIN)];
		const { told, state } = runs(readings);
		expect(told).toEqual([null, null, null, null, null, null, null, T + 50 * MIN]);
		expect(state).toEqual({ drySince: null, lastEventUtc: T + 50 * MIN, readAt: T + 35 * MIN });
	});

	it('waits for the lead time: a rain in 25 minutes is not told yet', () => {
		const readings = [...Array(7).fill(dry), rainAt(T + 60 * MIN)];
		expect(runs(readings).told.at(-1)).toBeNull();
		expect(runs(readings, fresh, 30).told.at(-1)).toBe(T + 60 * MIN);
	});

	it('is the same shower when its forecast moves, comes back or falls', () => {
		const told = runs([
			...Array(7).fill(dry),
			rainAt(T + 45 * MIN), // T + 35: told
			rainAt(T + 50 * MIN), // moved by 5 minutes
			dry, // gone
			rainAt(T + 60 * MIN), // back
			wet, // it rains
			wet
		]).told;
		expect(told.filter((x) => x !== null)).toEqual([T + 45 * MIN]);
	});

	it('needs 30 dry minutes before it: a break of 20 minutes between two showers is one', () => {
		// It rains until T + 10; dry from T + 10; the next rain at T + 30 is announced at T + 15.
		const told = runs([wet, wet, dry, rainAt(T + 30 * MIN)]).told;
		expect(told).toEqual([null, null, null, null]);
	});

	it('is told after a break of 40 minutes', () => {
		const { told } = runs([wet, wet, dry, dry, dry, dry, dry, rainAt(T + 50 * MIN)]);
		// Dry since T + 10, the rain at T + 50: 40 minutes.
		expect(told.at(-1)).toBe(T + 50 * MIN);
	});

	it('is told as rain now when it starts between two readings after a dry spell', () => {
		const { told } = runs([...Array(7).fill(dry), { ...wet, rainStartsUtc: T + 35 * MIN }]);
		expect(told.at(-1)).toBe(T + 35 * MIN);
	});
});

describe('a rain worth telling', () => {
	/** Steps of 5 minutes from `T`, read at `T` + 2 minutes; `radar`: the rate at the place, the highest within 1 km. */
	const read = (rate5mMmH: number[], radar?: [number, number], over: Partial<RainSoonPlace> = {}) =>
		tellableStart(
			{
				...dry,
				startUtc: T,
				intervalMinutes: 5,
				rate5mMmH,
				...(radar && { wetNow: true, radarMmH: radar[0], radarNearMmH: radar[1] }),
				...over
			},
			T + 2 * MIN
		);

	it('is 2 mm/h or more: the first such step, not the light rain before it', () => {
		expect(read([0, 1.9, 1.9, 0])).toBeNull();
		expect(read([0, 1, 1, 2, 5])).toBe(T + 15 * MIN);
	});

	it('is, now, what the radar measures at the place', () => {
		// A few drops there, or a shower 1 km away: not told, whatever the forecast's step of now says.
		expect(read([0, 0, 0], [0.1, 0.1])).toBeNull();
		expect(read([3, 0, 0], [0, 6])).toBeNull();
		expect(read([0, 0, 0], [2, 2])).toBe(T);
		// The radar measures no rain: the step of now is not one, the next ones count.
		expect(read([3, 0, 4], undefined, { radarMmH: 0, radarNearMmH: 0 })).toBe(T + 10 * MIN);
	});

	it('is, now, the forecast’s step when the radar sees a shower farther away only, or was not read', () => {
		expect(read([3, 0, 0], [0, 0.4])).toBe(T);
		expect(read([1, 0, 0], [0, 0.4])).toBeNull();
		expect(read([3, 0, 0], undefined, { wetNow: true })).toBe(T);
	});

	it('may come before the steps', () => {
		const place = { ...wet, startUtc: T + 5 * MIN, intervalMinutes: 5, rate5mMmH: [0, 3], radarMmH: 4 };
		expect(tellableStart(place, T)).toBe(T);
		expect(tellableStart({ ...place, radarMmH: 1 }, T)).toBe(T + 10 * MIN);
	});

	it('is judged on the highest rate of an answer without its steps', () => {
		expect(tellableStart(rainAt(T + 10 * MIN), T)).toBe(T + 10 * MIN);
		expect(tellableStart({ ...rainAt(T + 10 * MIN), maxMmH: 1.9 }, T)).toBeNull();
	});

	it('is told after a long light rain, which does not hide it', () => {
		const light = { ...wet, startUtc: T, intervalMinutes: 5, rate5mMmH: Array(24).fill(1), radarMmH: 1 };
		const heavier = { ...light, rate5mMmH: Array(24).fill(1).fill(6, 9) };
		// Read at T + 35: 6 mm/h from T + 45.
		expect(runs([...Array(7).fill(light), heavier]).told).toEqual([...Array(7).fill(null), T + 45 * MIN]);
	});
});

describe('a place that could not be read', () => {
	it('is never dry: no alert, and the dry spell starts again', () => {
		const unknown = UNKNOWN_PLACE;
		const { told, state } = runs([...Array(6).fill(dry), unknown, rainAt(T + 45 * MIN)]);
		expect(told.every((x) => x === null)).toBe(true);
		expect(state.drySince).toBeNull();
		// After the unknown, 30 dry minutes again.
		const after = runs([...Array(6).fill(dry), unknown, ...Array(7).fill(dry), rainAt(T + 80 * MIN)]);
		expect(after.told.at(-1)).toBe(T + 80 * MIN);
	});

	it('keeps the time of its last good reading, and a gap in the readings breaks the dry spell', () => {
		const read = decide({ drySince: T - 3600, lastEventUtc: null, readAt: T }, UNKNOWN_PLACE, T + 300, 15);
		expect(read.state).toEqual({ drySince: null, lastEventUtc: null, readAt: T });
		const late = decide(
			{ drySince: T - 3600, lastEventUtc: null, readAt: T - MAX_GAP_S - 1 },
			rainAt(T + 10 * MIN),
			T,
			15
		);
		expect(late.tell).toBeNull();
		const onTime = decide(
			{ drySince: T - 3600, lastEventUtc: null, readAt: T - MAX_GAP_S },
			rainAt(T + 10 * MIN),
			T,
			15
		);
		expect(onTime.tell).toBe(T + 10 * MIN);
	});

	it('outside the rain of the next minutes, nothing is told either', () => {
		const outside = { ...UNKNOWN_PLACE, status: 'outside' as const };
		expect(
			decide({ drySince: T - 2 * DRY_BEFORE_S, lastEventUtc: null, readAt: T }, outside, T + 300, 15)
		).toEqual({ state: { drySince: null, lastEventUtc: null, readAt: T }, tell: null });
	});
});

describe('the words of a notification', () => {
	const lorient = {
		place: 'Lorient',
		start: T + 10 * MIN,
		generatedUtc: T + 2 * MIN,
		end: T + 31 * MIN,
		peakMmH: 2.4
	};
	const body = (over: object) => rainMessage('fr', [{ ...lorient, ...over }], 'Europe/Paris').body;

	it('say when, how strong and until when, in the person’s clock', () => {
		// T is 2026-11-30 08:15 UTC: 09:15 in Paris, 04:15 in Martinique.
		expect(new Date(T * 1000).toISOString()).toBe('2026-11-30T08:15:00.000Z');
		expect(rainMessage('fr', [lorient], 'Europe/Paris')).toEqual({
			title: 'Pluie dans 8 min · Lorient',
			body: 'Modérée, de 9\u00a0h\u00a025 à 9\u00a0h\u00a046 environ.'
		});
		expect(rainMessage('en', [lorient], 'America/Martinique')).toEqual({
			title: 'Rain in 8 min · Lorient',
			body: 'Moderate, from 04:25 to about 04:46.'
		});
		// Paris when the time zone is unknown.
		expect(rainMessage('fr', [lorient], null).body).toContain('de 9\u00a0h\u00a025');
	});

	it('say light, moderate or heavy, and no strength nor end that is not known', () => {
		expect(body({ peakMmH: 1.9 })).toMatch(/^Faible, /);
		expect(body({ peakMmH: 2 })).toMatch(/^Modérée, /);
		expect(body({ peakMmH: 8 })).toMatch(/^Forte, /);
		expect(body({ end: null })).toBe('Modérée, à partir de 9\u00a0h\u00a025.');
		expect(body({ peakMmH: null })).toBe('De 9\u00a0h\u00a025 à 9\u00a0h\u00a046 environ.');
		// One queued by the version before, which kept neither.
		expect(body({ end: undefined, peakMmH: undefined })).toBe('À partir de 9\u00a0h\u00a025.');
	});

	it('say rain now, and name several places with their times', () => {
		const now = rainMessage('fr', [{ ...lorient, start: T }], null);
		expect(now).toEqual({
			title: 'Pluie dès maintenant · Lorient',
			body: "Modérée, jusqu'à 9\u00a0h\u00a046 environ."
		});
		// One that leaves late no longer counts the minutes.
		expect(rainMessage('fr', [lorient], null, true)).toEqual({
			title: 'Pluie vers 9\u00a0h\u00a025 · Lorient',
			body: rainMessage('fr', [lorient], null).body
		});
		expect(rainMessage('en', [lorient], 'UTC', true).title).toBe('Rain around 08:25 · Lorient');
		const many = rainMessage(
			'fr',
			[lorient, { ...lorient, place: 'Fort-de-France', start: T + 15 * MIN }],
			'Europe/Paris'
		);
		expect(many).toEqual({
			title: 'Pluie bientôt · Lorient, Fort-de-France',
			body: 'Lorient vers 9\u00a0h\u00a025, Fort-de-France vers 9\u00a0h\u00a030.'
		});
	});

	it('say of a rain already there that its end is not known', () => {
		const now = { ...lorient, start: T, end: null };
		expect(rainMessage('fr', [now], null).body).toBe('Modérée, fin non connue.');
		expect(rainMessage('fr', [{ ...now, peakMmH: null }], null).body).toBe('Fin non connue.');
	});
});

describe('the rain told', () => {
	const steps = (...rate5mMmH: number[]) => ({
		...UNKNOWN_PLACE,
		status: 'ok' as const,
		startUtc: T,
		intervalMinutes: 5,
		rate5mMmH,
		maxMmH: Math.max(...rate5mMmH)
	});

	it('is its own, not a later one after more than 30 dry minutes', () => {
		const place = steps(0, 0, 1.2, 1.6, 0, 0, 0, 0, 0, 0, 0, 12, 12);
		expect(showerOf(place, T + 10 * MIN)).toEqual({ end: T + 20 * MIN, peakMmH: 1.6 });
	});

	it('goes on through a lull too short for a new alert', () => {
		const place = steps(0, 0, 1, 0, 14, 14, 0, 0);
		expect(showerOf(place, T + 10 * MIN)).toEqual({ end: T + 30 * MIN, peakMmH: 14 });
		const half = steps(0, 3, 0, 0, 0, 0, 0, 0, 14, 0);
		expect(showerOf(half, T + 5 * MIN)).toEqual({ end: T + 45 * MIN, peakMmH: 14 });
	});

	it('is not as strong as a later shower that will be told on its own', () => {
		// 2 mm/h, then 35 minutes of light rain, then 10 mm/h.
		const place = steps(0, 0, 2, 1, 1, 1, 1, 1, 1, 1, 10, 0);
		expect(showerOf(place, T + 10 * MIN)).toEqual({ end: T + 55 * MIN, peakMmH: 2 });
		expect(showerOf(place, T + 50 * MIN)).toEqual({ end: T + 55 * MIN, peakMmH: 10 });
	});

	it('counts the 30 minutes from its last step worth telling, or from the radar’s rain', () => {
		expect(showerOf(steps(2, 2, 2, 2, 2, 1, 1, 1, 10, 0), T).peakMmH).toBe(10);
		const radar = (...rates: number[]) => ({ ...steps(...rates), wetNow: true, radarMmH: 4 });
		// 35 minutes under 2 mm/h after the radar's rain: the 10 mm/h will be told on its own.
		expect(showerOf(radar(0, 1, 1, 1, 1, 1, 1, 1, 10), T, T + MIN).peakMmH).toBe(4);
		expect(showerOf(radar(0, 1, 1, 1, 1, 1, 1, 10), T, T + MIN).peakMmH).toBe(10);
		// The rain starts before the steps.
		expect(showerOf(radar(1, 1, 1, 1, 1, 1, 1, 10), T - 5 * MIN, T - MIN).peakMmH).toBe(4);
	});

	it('is as strong as what the forecast brings late behind the radar’s rain', () => {
		const late = { ...steps(0, 0, 10, 10, 4, 0), wetNow: true, radarMmH: 4 };
		expect(showerOf(late, T, T + MIN)).toEqual({ end: null, peakMmH: 10 });
	});

	it('begins with a step under the wet rate that the radar beside sees raining', () => {
		const now = { ...steps(0.6, 0, 0, 12, 12, 0), rainEndsUtc: T + 5 * MIN };
		expect(showerOf(now, T)).toEqual({ end: T + 25 * MIN, peakMmH: 12 });
		expect(showerOf({ ...now, rate5mMmH: [0.6, 0, 0] }, T)).toEqual({ end: T + 5 * MIN, peakMmH: 0.6 });
	});

	it('has no end when it lasts to the last step', () => {
		expect(showerOf(steps(0, 2, 3), T + 5 * MIN)).toEqual({ end: null, peakMmH: 3 });
	});

	it('has no strength nor end when the radar alone sees it', () => {
		expect(showerOf(steps(0, 0, 0, 12), T)).toEqual({ end: null, peakMmH: null });
	});

	it('is as strong as the radar measures it when it is already there', () => {
		const now = { ...steps(1, 1, 0), wetNow: true, radarMmH: 5 };
		expect(showerOf(now, T, T + MIN)).toEqual({ end: T + 10 * MIN, peakMmH: 5 });
		expect(showerOf({ ...now, rate5mMmH: [0, 0, 0] }, T, T + MIN)).toEqual({ end: null, peakMmH: 5 });
		// Not for a rain ahead.
		expect(showerOf({ ...now, rate5mMmH: [1, 3, 0] }, T + 5 * MIN, T + MIN).peakMmH).toBe(3);
	});

	it('is what the answer says of it without its steps', () => {
		const place = { ...steps(), maxMmH: 2.4, rainEndsUtc: T + 20 * MIN };
		expect(showerOf(place, T)).toEqual({ end: T + 20 * MIN, peakMmH: 2.4 });
	});
});
