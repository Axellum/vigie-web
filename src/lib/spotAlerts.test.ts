// The alerts on a spot or a ski area: the rounds of 19:00 and 07:00 (Paris), the rules that tell a new slot or snowfall from the
// same one, the snow of the API read, and the words of a notification. The snow is e2e/fixtures/ski-snowfall.json, made by the
// API's own code (vigie-api, ADR 0074) for four real ski areas, their snow made up.
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
	decideSlot,
	decideSnow,
	MAX_SNOW_AGE_S,
	ROUND_LATE_S,
	roundAt,
	slotMessage,
	slotSources,
	snowAnswerFromApi,
	snowMessage,
	usableSnow,
	type SlotActivity
} from './spotAlerts';

const fixture = JSON.parse(
	readFileSync(join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', 'ski-snowfall.json'), 'utf-8')
);

const H = 3600;
// 2026-11-30, a Monday: 19:00 in Paris is 18:00 UTC; 07:00 on Tuesday is 06:00 UTC.
const EVENING = Date.UTC(2026, 10, 30, 18) / 1000;
const MORNING = Date.UTC(2026, 11, 1, 6) / 1000;
// Tuesday 08:00 to 11:00 in Paris.
const TUESDAY_8 = Date.UTC(2026, 11, 1, 7) / 1000;
const good = (start: number, hours: number): SlotActivity => ({
	available: true,
	verdict: 'good',
	slot: { start, end: start + hours * H }
});
const both = { evening: true, morning: true };
const fresh = { lastEventUtc: null, lastRoundUtc: null };

describe('the rounds', () => {
	it('are 19:00 and 07:00 in Paris, for 30 minutes, winter and summer', () => {
		expect(roundAt(EVENING)).toEqual({ round: 'evening', at: EVENING, day: '2026-11-30' });
		expect(roundAt(EVENING + ROUND_LATE_S)).toEqual({ round: 'evening', at: EVENING, day: '2026-11-30' });
		expect(roundAt(EVENING + ROUND_LATE_S + 1)).toBeNull();
		expect(roundAt(EVENING - 1)).toBeNull();
		expect(roundAt(MORNING + 300)).toEqual({ round: 'morning', at: MORNING, day: '2026-12-01' });
		expect(roundAt(MORNING - 60)).toBeNull();
		// Summer time: 19:00 in Paris is 17:00 UTC.
		const july = Date.UTC(2026, 6, 1, 17) / 1000;
		expect(roundAt(july + 300)).toEqual({ round: 'evening', at: july, day: '2026-07-01' });
		expect(roundAt(Date.UTC(2026, 6, 1, 18) / 1000)).toBeNull();
	});
});

describe('a slot', () => {
	const evening = roundAt(EVENING)!;
	const morning = roundAt(MORNING)!;

	it('is told at 19:00 for the next day, and at 07:00 for the day', () => {
		expect(decideSlot(fresh, good(TUESDAY_8, 3), evening, both)).toEqual({
			tell: { start: TUESDAY_8, end: TUESDAY_8 + 3 * H },
			roundDone: true
		});
		expect(decideSlot(fresh, good(TUESDAY_8, 3), morning, both).tell).not.toBeNull();
		// At 19:00, a slot of this evening is not the next day's; at 07:00, a slot of tomorrow is not the day's.
		expect(decideSlot(fresh, good(EVENING + H, 2), evening, both)).toEqual({ tell: null, roundDone: true });
		expect(decideSlot(fresh, good(TUESDAY_8 + 24 * H, 3), morning, both)).toEqual({
			tell: null,
			roundDone: true
		});
	});

	it('is told once: the morning does not tell again the slot of the day told the evening before', () => {
		const told = { lastEventUtc: TUESDAY_8, lastRoundUtc: EVENING };
		// The forecast moved by an hour: still the slot of Tuesday.
		expect(decideSlot(told, good(TUESDAY_8 + H, 3), morning, both)).toEqual({ tell: null, roundDone: true });
		// A round already done is not done again.
		expect(decideSlot(told, good(TUESDAY_8, 3), evening, both)).toEqual({ tell: null, roundDone: false });
		// Only the morning asked for: told at 07:00.
		expect(
			decideSlot(fresh, good(TUESDAY_8, 3), morning, { evening: false, morning: true }).tell
		).not.toBeNull();
		expect(decideSlot(fresh, good(TUESDAY_8, 3), evening, { evening: false, morning: true })).toEqual({
			tell: null,
			roundDone: true
		});
	});

	it('is a good verdict of 2 hours or more, in a round', () => {
		expect(decideSlot(fresh, good(TUESDAY_8, 1), evening, both).tell).toBeNull();
		expect(decideSlot(fresh, { ...good(TUESDAY_8, 3), verdict: 'possible' }, evening, both).tell).toBeNull();
		expect(decideSlot(fresh, { ...good(TUESDAY_8, 3), available: false }, evening, both).tell).toBeNull();
		expect(
			decideSlot(fresh, { available: true, verdict: 'good', slot: null }, evening, both).tell
		).toBeNull();
		expect(decideSlot(fresh, good(TUESDAY_8, 3), null, both)).toEqual({ tell: null, roundDone: false });
	});

	it('names the sources of the credit line', () => {
		expect(
			slotSources(
				'Weather data by Open-Meteo.com (https://open-meteo.com/) | Generated using E.U. Copernicus Marine Service Information'
			)
		).toEqual(['Open-Meteo', 'Copernicus Marine']);
		expect(slotSources(null)).toEqual([]);
	});
});

describe('the snow of the ski areas', () => {
	const answer = snowAnswerFromApi(fixture)!;
	const [cauterets, luz, tignes, fontRomeu] = answer.areas;
	const now = fixture.generated_utc;

	it('is read as the API gives it; a sum with a missing hour is unknown', () => {
		expect(answer).toMatchObject({ status: 'ok', stale: false, generatedUtc: now });
		expect(cauterets).toEqual({
			id: 'ski-cauterets-e610',
			name: 'Cauterets',
			elevationM: 2420,
			source: 'meteofrance',
			readUtc: now,
			snow48Cm: 22,
			snowFromUtc: fixture.areas[0].snow_from_utc,
			snowUntilUtc: fixture.areas[0].snow_until_utc
		});
		expect(luz.snow48Cm).toBe(6);
		expect(tignes.snow48Cm).toBeNull();
		expect(fontRomeu.snow48Cm).toBe(0);
		expect(snowAnswerFromApi({ status: 'ok' })).toBeNull();
		expect(snowAnswerFromApi({ detail: 'x' })).toBeNull();
	});

	it('is not used when missing or old', () => {
		expect(usableSnow(cauterets, now)).not.toBeNull();
		expect(usableSnow(tignes, now)).toBeNull();
		expect(usableSnow(cauterets, now + MAX_SNOW_AGE_S + 1)).toBeNull();
	});

	it('is told once per snowfall, again only after falling under half the threshold, never at night', () => {
		const reading = usableSnow(cauterets, now)!;
		expect(decideSnow(null, reading, 15, false)).toEqual({ lastEventUtc: reading.snowFromUtc, tell: true });
		// At night: nothing, and still armed for the morning.
		expect(decideSnow(null, reading, 15, true)).toEqual({ lastEventUtc: null, tell: false });
		expect(decideSnow(null, reading, 30, false)).toEqual({ lastEventUtc: null, tell: false });
		// Told: 10 cm is still the same snowfall for 15; 6 cm is under half, the rule is armed again.
		expect(decideSnow(123, { ...reading, snow48Cm: 10 }, 15, false)).toEqual({
			lastEventUtc: 123,
			tell: false
		});
		expect(decideSnow(123, { ...reading, snow48Cm: 6 }, 15, false)).toEqual({
			lastEventUtc: null,
			tell: false
		});
	});
});

describe('the words', () => {
	it('of a slot say the activity, the day, the hours, the place, that it is a rule, and when it was read', () => {
		const one = slotMessage(
			'fr',
			[{ place: 'Hossegor', activity: 'surf', start: TUESDAY_8, end: TUESDAY_8 + 3 * H }],
			'Europe/Paris',
			EVENING - 300,
			['Open-Meteo', 'Copernicus Marine'],
			EVENING
		);
		expect(one).toEqual({
			title: 'Surf\u00a0: bon demain de 8\u00a0h à 11\u00a0h · Hossegor',
			body: 'Un créneau «\u00a0bon\u00a0» de 3 h, de jour. Règle de Vigie, pas un conseil de sécurité\u00a0; prévision lue à 18\u00a0h\u00a055 (Open-Meteo, Copernicus Marine).'
		});
		const many = slotMessage(
			'fr',
			[
				{ place: 'Hossegor', activity: 'surf', start: TUESDAY_8, end: TUESDAY_8 + 3 * H },
				{ place: 'Capbreton', activity: 'boat', start: TUESDAY_8 + H, end: TUESDAY_8 + 7 * H }
			],
			'Europe/Paris',
			MORNING - 300,
			[],
			MORNING
		);
		expect(many.title).toBe('Créneaux · Hossegor surf, Capbreton bateau');
		expect(many.body).toBe(
			"Hossegor\u00a0: surf aujourd'hui de 8\u00a0h à 11\u00a0h\u00a0; Capbreton\u00a0: bateau aujourd'hui de 9\u00a0h à 15\u00a0h. Règle de Vigie, pas un conseil de sécurité\u00a0; prévision lue à 6\u00a0h\u00a055."
		);
		expect(
			slotMessage(
				'en',
				[{ place: 'Hossegor', activity: 'shore_fishing', start: TUESDAY_8, end: TUESDAY_8 + 2 * H }],
				null,
				EVENING,
				['Open-Meteo'],
				EVENING
			).title
		).toBe('Shore fishing: good tomorrow from 08:00 to 10:00 · Hossegor');
	});

	it('of the snow say how much, by when, where, from which model, and when it was read', () => {
		const answer = snowAnswerFromApi(fixture)!;
		const [cauterets, luz] = answer.areas;
		const now = fixture.generated_utc; // Monday 18:22 in Paris
		const told = (a: typeof cauterets) => ({
			place: a.name,
			cm: a.snow48Cm!,
			until: a.snowUntilUtc,
			elevationM: a.elevationM,
			source: a.source,
			readUtc: a.readUtc!
		});
		// The last hour with snow ends at midnight on Wednesday, Paris time.
		expect(snowMessage('fr', [told(cauterets)], 'Europe/Paris', now)).toEqual({
			title: "22 cm de neige fraîche d'ici mercredi matin · Cauterets",
			body: "En haut du domaine (2 420 m), dans les 48 h. Calculé par Vigie d'après le modèle de Météo-France (AROME, ARPEGE), lu à 18\u00a0h\u00a022."
		});
		expect(snowMessage('en', [told(cauterets)], 'Europe/Paris', now).title).toBe(
			'22 cm of fresh snow by Wednesday morning · Cauterets'
		);
		// The snow of Luz Ardiden ends on Tuesday at 14:00 in Paris: "tomorrow afternoon".
		expect(snowMessage('fr', [told(luz)], 'Europe/Paris', now).title).toBe(
			"6 cm de neige fraîche d'ici demain après-midi · Luz Ardiden"
		);
		const many = snowMessage('fr', [told(cauterets), told(luz)], 'Europe/Paris', now);
		expect(many.title).toBe('Neige fraîche · Cauterets 22 cm, Luz Ardiden 6 cm');
		expect(many.body).toMatch(/^En haut des domaines, dans les 48 h\. Calculé par Vigie d'après le modèle/);
	});
});
