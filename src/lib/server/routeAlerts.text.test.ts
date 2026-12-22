import { describe, expect, it } from 'vitest';
import { buildNotificationText } from './routeAlerts';

// The text of a route's notification writes its numbers as the site does (format.ts): a French phone reads « 3,2 mm/h »,
// never the « 3.2 mm/h » of a number written for a program.
const base = {
	routeName: 'Paris – Brest',
	direction: 'outbound' as const,
	departureUtc: Date.UTC(2026, 11, 21, 7, 30) / 1000,
	timeZone: 'Europe/Paris',
	rainHit: true,
	maxGustKmh: null,
	gustHit: false,
	hailHit: false,
	vigilances: [],
	recommendedOffsetMin: null,
	sources: new Set(['AROME-PI'])
};

describe('the text of a route notification', () => {
	it('writes the rain with the decimal mark of its language', () => {
		const fr = buildNotificationText({ ...base, lang: 'fr', maxRainMmH: 3.24 });
		expect(fr.summary).toBe("pluie jusqu'à 3,2 mm/h");
		expect(fr.body).toContain("pluie jusqu'à 3,2 mm/h");
		expect(fr.body).not.toContain('3.2');
		const en = buildNotificationText({ ...base, lang: 'en', maxRainMmH: 3.24 });
		expect(en.summary).toBe('rain up to 3.2 mm/h');
	});

	it('rounds as the site does, halves up', () => {
		expect(buildNotificationText({ ...base, lang: 'fr', maxRainMmH: 12.25 }).summary).toBe(
			"pluie jusqu'à 12,3 mm/h"
		);
		expect(buildNotificationText({ ...base, lang: 'fr', maxRainMmH: 4 }).summary).toBe(
			"pluie jusqu'à 4 mm/h"
		);
	});

	it('writes the suggested departure with the colon of its language', () => {
		const fr = buildNotificationText({ ...base, lang: 'fr', maxRainMmH: 3.24, recommendedOffsetMin: 20 });
		expect(fr.body).toContain('Créneau conseillé\u00a0: 8\u00a0h\u00a050 (+20 min).');
		const en = buildNotificationText({ ...base, lang: 'en', maxRainMmH: 3.24, recommendedOffsetMin: 20 });
		expect(en.body).toContain('Suggested departure: ');
	});
});
