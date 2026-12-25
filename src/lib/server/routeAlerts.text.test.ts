import { describe, expect, it } from 'vitest';
import type { Alert } from './notify';
import { buildNotificationText } from './routeAlerts';

// The words of a route's notification: the departure and the two gravest dangers in its title, the rest in its body. The summary
// kept with the departure writes its numbers as the site does (format.ts): « 3,2 mm/h » in French.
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
	partial: false,
	warningsUnread: false
};

describe('the text of a route notification', () => {
	it('writes the rain with the decimal mark of its language', () => {
		const fr = buildNotificationText({ ...base, lang: 'fr', maxRainMmH: 3.24 });
		expect(fr.summary).toBe("pluie jusqu'à 3,2 mm/h");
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
		expect(fr.body).toContain('Départ conseillé\u00a0: 8\u00a0h\u00a050 (+20 min).');
		const en = buildNotificationText({ ...base, lang: 'en', maxRainMmH: 3.24, recommendedOffsetMin: 20 });
		expect(en.body).toContain('Suggested departure: ');
	});

	it('says the dangers in the title, and the route in the body', () => {
		expect(
			buildNotificationText({ ...base, lang: 'fr', maxRainMmH: 3.2, gustHit: true, maxGustKmh: 71.6 })
		).toMatchObject({
			title: 'Trajet de 8\u00a0h\u00a030\u00a0: pluie modérée, rafales à 72 km/h',
			body: 'Paris – Brest, aller.'
		});
		expect(
			buildNotificationText({ ...base, lang: 'en', maxRainMmH: 9, direction: 'return', partial: true })
		).toMatchObject({
			title: '08:30 trip: heavy rain',
			body: 'Paris – Brest, return. Forecast incomplete on part of the route.'
		});
	});

	it('names the official warning in its issuer’s words, the gravest one', () => {
		const warning = (level: 'YELLOW' | 'ORANGE', title: string) =>
			({ level, title: () => title }) as unknown as Alert;
		const text = buildNotificationText({
			...base,
			lang: 'fr',
			maxRainMmH: 1,
			hailHit: true,
			vigilances: [
				warning('YELLOW', 'Vigilance jaune orages'),
				warning('ORANGE', 'Vigilance orange pluie-inondation')
			]
		});
		expect(text).toEqual({
			title: 'Trajet de 8\u00a0h\u00a030\u00a0: vigilance orange, grêle possible',
			body: 'Paris – Brest, aller. Aussi\u00a0: pluie faible. Vigilance officielle\u00a0: «\u00a0Vigilance orange pluie-inondation\u00a0».',
			summary: "Vigilance orange pluie-inondation, grêle possible, pluie jusqu'à 1 mm/h"
		});
	});

	it('says when the warning comes from an old copy, and when the warnings could not be read', () => {
		const old = { level: 'ORANGE', title: () => 'Vent', old: true } as unknown as Alert;
		const body = (over: object) =>
			buildNotificationText({ ...base, lang: 'fr', maxRainMmH: 1, ...over }).body;
		expect(body({ vigilances: [old] })).toBe(
			'Paris – Brest, aller. Vigilance officielle, copie ancienne à vérifier\u00a0: «\u00a0Vent\u00a0».'
		);
		expect(body({ warningsUnread: true })).toBe(
			'Paris – Brest, aller. Vigilances officielles non toutes lues.'
		);
	});
});
