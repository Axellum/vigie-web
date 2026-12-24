// The rule of the alert on the aurora visible (auroraAlert.ts), on the answer the API's own code made for Tromsø on 28/10/2026 at
// 21:07 UTC (e2e/fixtures/sky-aurora.json): the night from 21:00 to 06:00 UTC, its best hour from 00:00 to 01:00 UTC with a
// chance of 32 % (possible), 42 % of clouds, the clouds from Open-Meteo.
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
	AURORA_MAX_AGE_S,
	AURORA_MIN_LEFT_S,
	auroraMessage,
	cloudsProvider,
	decideAurora,
	usableAurora,
	type ToldAurora
} from './auroraAlert';
import { auroraFromApi, type Aurora, type AuroraEstimate } from './sky';

const recorded = auroraFromApi(
	JSON.parse(
		readFileSync(join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', 'sky-aurora.json'), 'utf-8')
	)
);
const T = recorded.generated;
const H = 3600;
const night = recorded.place!.estimate!;
const N0 = night.nightStart!;
const withEstimate = (estimate: AuroraEstimate | null): Aurora => ({
	...recorded,
	place: { ...recorded.place!, estimate }
});
// 17:07 in New York that day (UTC-4): the evening, not the quiet hours.
const NY = 'America/New_York';

describe('usableAurora', () => {
	it('gives the estimate of a fresh answer', () => {
		expect(usableAurora(recorded, T)).toEqual({ status: 'ok', estimate: night });
		expect(usableAurora(recorded, T + AURORA_MAX_AGE_S).status).toBe('ok');
	});

	it('pauses an answer missing, old, without place, without Kp or without an hour estimated', () => {
		const unknown = { status: 'unknown', estimate: null };
		expect(usableAurora(null, T)).toEqual(unknown);
		expect(usableAurora(recorded, T + AURORA_MAX_AGE_S + 1)).toEqual(unknown);
		expect(usableAurora({ ...recorded, place: null }, T)).toEqual(unknown);
		expect(usableAurora({ ...withEstimate(null), kp: [] }, T)).toEqual(unknown);
		expect(usableAurora(withEstimate({ ...night, level: null, best: null }), T)).toEqual(unknown);
	});

	it('reads a place without a dark hour ahead as nothing to tell, not paused', () => {
		expect(usableAurora(withEstimate(null), T)).toEqual({ status: 'ok', estimate: null });
	});
});

describe('decideAurora', () => {
	const told = {
		start: N0 + 3 * H,
		end: N0 + 4 * H,
		chance: 0.322,
		withClouds: true,
		cloudCover: 42,
		nightEnd: N0 + 9 * H
	};

	it('tells a night whose best hour reaches the level asked, and keeps the end of that night', () => {
		expect(decideAurora(null, night, 'possible', T, false)).toEqual({ lastNightEnd: N0 + 9 * H, tell: told });
		expect(decideAurora(null, night, 'likely', T, false)).toEqual({ lastNightEnd: null, tell: null });
	});

	it('tells a night once, and the next one again', () => {
		expect(decideAurora(N0 + 9 * H, night, 'possible', T + H, false)).toEqual({
			lastNightEnd: N0 + 9 * H,
			tell: null
		});
		const next = 24 * H;
		const tomorrow: AuroraEstimate = {
			...night,
			nightStart: N0 + next,
			nightEnd: N0 + 9 * H + next,
			best: { ...night.best!, start: night.best!.start + next, end: night.best!.end + next },
			hours: night.hours.map((h) => ({ ...h, time: h.time + next }))
		};
		expect(decideAurora(N0 + 9 * H, tomorrow, 'possible', T + 20 * H, false).tell).toMatchObject({
			start: N0 + 3 * H + next
		});
	});

	it('changes nothing in the quiet hours, or with less than half an hour of the window left', () => {
		expect(decideAurora(null, night, 'possible', T, true)).toEqual({ lastNightEnd: null, tell: null });
		const end = night.best!.end;
		expect(decideAurora(null, night, 'possible', end - AURORA_MIN_LEFT_S + 1, false).tell).toBeNull();
		expect(decideAurora(null, night, 'possible', end - AURORA_MIN_LEFT_S, false).tell).not.toBeNull();
	});

	it('tells nothing without a best window, and the clouds only when the chance counts them', () => {
		expect(decideAurora(null, { ...night, best: null }, 'possible', T, false).tell).toBeNull();
		expect(decideAurora(null, null, 'possible', T, false).tell).toBeNull();
		const clearOnly = { ...night, best: { ...night.best!, withClouds: false } };
		expect(decideAurora(null, clearOnly, 'possible', T, false).tell).toMatchObject({
			withClouds: false,
			cloudCover: null
		});
	});
});

describe('auroraMessage', () => {
	const one = (over: Partial<ToldAurora['told']> = {}, place = 'Tromsø'): ToldAurora => ({
		place,
		told: { ...decideAurora(null, night, 'possible', T, false).tell!, ...over },
		generatedUtc: T,
		clouds: cloudsProvider(recorded.attribution)
	});

	it('says the best hours, the chance, the sky, the source and that it is an estimate', () => {
		expect(auroraMessage('fr', [one()], NY, T)).toEqual({
			title: 'Aurores possibles cette nuit · Tromsø',
			body:
				'Meilleures heures de 20\u00a0h à 21\u00a0h\u00a0: chance de 32\u00a0%, ciel en partie dégagé. ' +
				"Estimation de Vigie d'après le Kp prévu par la NOAA (SWPC) et les nuages d'Open-Meteo, lue à 17\u00a0h\u00a007. " +
				'Pas une prévision officielle.'
		});
		expect(auroraMessage('en', [one({ chance: 0.56, cloudCover: 10 })], NY, T)).toEqual({
			title: 'Aurora likely tonight · Tromsø',
			body:
				'Best hours from 20:00 to 21:00: a chance of 56%, clear sky. ' +
				"Vigie's estimate from the Kp forecast by NOAA (SWPC) and the clouds from Open-Meteo, read at 17:07. " +
				'Not an official forecast.'
		});
	});

	it('says when the clouds of the night are not known, and when the best hours have begun', () => {
		expect(auroraMessage('fr', [one({ withClouds: false, cloudCover: null })], NY, T)).toEqual({
			title: 'Aurores possibles cette nuit si le ciel est dégagé · Tromsø',
			body:
				'Meilleures heures de 20\u00a0h à 21\u00a0h\u00a0: chance de 32\u00a0% par ciel clair\u00a0; les nuages de la nuit ne sont pas connus. ' +
				"Estimation de Vigie d'après le Kp prévu par la NOAA (SWPC), lue à 17\u00a0h\u00a007. Pas une prévision officielle."
		});
		const inside = night.best!.start + 600;
		expect(auroraMessage('fr', [one({ cloudCover: 80 })], NY, inside)).toMatchObject({
			title: 'Aurores possibles dès maintenant · Tromsø',
			body: expect.stringMatching(
				/^Meilleures heures jusqu'à 21\u00a0h\u00a0: chance de 32\u00a0%, ciel plutôt couvert\. /
			)
		});
	});

	it('names every place of one owner, the soonest first as given', () => {
		const later = one({ start: night.best!.start + H, end: night.best!.end + 2 * H, chance: 0.21 }, 'Abisko');
		const clear = { ...one({ withClouds: false, cloudCover: null }, 'Kiruna'), clouds: null };
		expect(auroraMessage('fr', [one(), later, clear], NY, T)).toEqual({
			title: 'Aurores possibles cette nuit · Tromsø, Abisko, Kiruna',
			body:
				'Tromsø\u00a0: de 20\u00a0h à 21\u00a0h, 32\u00a0%\u00a0; Abisko\u00a0: de 21\u00a0h à 23\u00a0h, 21\u00a0%\u00a0; Kiruna\u00a0: de 20\u00a0h à 21\u00a0h, 32\u00a0% par ciel clair. ' +
				"Estimation de Vigie d'après le Kp prévu par la NOAA (SWPC) et les nuages d'Open-Meteo, lue à 17\u00a0h\u00a007. " +
				'Pas une prévision officielle.'
		});
	});

	it('names the provider of the clouds from the credit', () => {
		expect(cloudsProvider(recorded.attribution)).toBe('open-meteo');
		expect(cloudsProvider('Source: NOAA SWPC | Weather data by MET Norway')).toBe('met-norway');
		expect(cloudsProvider('Source: NOAA SWPC')).toBeNull();
		expect(cloudsProvider(null)).toBeNull();
		const unnamed = { ...one(), clouds: null };
		expect(auroraMessage('fr', [unnamed], NY, T).body).toContain(
			"d'après le Kp prévu par la NOAA (SWPC) et les nuages prévus, lue à 17\u00a0h\u00a007."
		);
		expect(auroraMessage('fr', [{ ...one(), clouds: 'met-norway' }], NY, T).body).toContain(
			'les nuages de MET Norway, lue à'
		);
		// Read at two times, the clouds can come from both.
		const both = [one(), { ...one({}, 'Abisko'), clouds: 'met-norway' as const }];
		expect(auroraMessage('fr', both, NY, T).body).toContain(
			"les nuages d'Open-Meteo et de MET Norway, lue à"
		);
		expect(auroraMessage('en', both, NY, T).body).toContain(
			'the clouds from Open-Meteo and from MET Norway, read at'
		);
	});
});
