// Every notification of the alerts Vigie calculates, in both languages: read at a glance on a locked phone, so short, and
// without its sources, its models or a reminder of what it is not. These are on the page it opens.
import { describe, expect, it } from 'vitest';
import type { Lang } from '#lib/i18n.js';
import { buildNotificationText } from './routeAlerts';
import { ruleWords, type KeptNews, type Reader, type RuleTag, type Said } from './ruleWords';

const T = Date.UTC(2026, 11, 21, 8, 15) / 1000; // 09:15 in Paris
const H = 3600;
const said: { [K in RuleTag]: Said[K][] } = {
	'rain-soon': ['Saint-Jean-de-Luz', 'Lorient'].map((place, i) => ({
		place,
		start: T + (i + 14) * 60,
		generatedUtc: T,
		end: T + H,
		peakMmH: 9
	})),
	'gust-hail-soon': (['gusts_soon', 'hail_soon'] as const).map((kind) => ({
		kind,
		place: 'Saint-Jean-de-Luz',
		episode: { start: T + H, end: T + 2 * H, peak: 104, peakUtc: T + 1.5 * H, hail: true },
		thresholdKmh: 70,
		generatedUtc: T
	})),
	'aurora-visible': ['Dunkerque', 'Lille'].map((place) => ({
		place,
		told: {
			start: T + 12 * H,
			end: T + 15 * H,
			nightEnd: T + 20 * H,
			chance: 0.32,
			withClouds: false,
			cloudCover: null
		},
		generatedUtc: T
	})),
	'activity-slot': ['Hossegor · La Centrale', 'Capbreton · La Piste'].map((place) => ({
		place,
		activity: 'surf',
		start: T + 24 * H,
		end: T + 27 * H,
		id: 'x',
		eventUtc: T
	})),
	'fresh-snow': ['Luz Ardiden', 'Cauterets'].map((place) => ({
		place,
		cm: 22,
		until: T + 30 * H,
		elevationM: 2420,
		id: 'x',
		eventUtc: T
	}))
};
const words = (tag: RuleTag, lang: Lang, places: number, nowS = T) => {
	const to: Reader = { lang, time_zone: 'Europe/Paris', app: true };
	const news = said[tag]
		.slice(0, places)
		.map((s) => ({ ruleId: 'r', eventUtc: T, at: T, last: T + H, said: s }));
	return ruleWords(tag, to, news as KeptNews<typeof tag>[], nowS);
};
const route = (lang: Lang) =>
	buildNotificationText({
		lang,
		routeName: 'Maison – Travail',
		direction: 'outbound',
		departureUtc: T,
		timeZone: 'Europe/Paris',
		maxRainMmH: 3.2,
		rainHit: true,
		maxGustKmh: 72,
		gustHit: true,
		hailHit: true,
		vigilances: [],
		recommendedOffsetMin: 20,
		partial: true,
		warningsUnread: false
	});

const CREDIT =
	/PIAF|AROME|ARPEGE|Open-Meteo|Copernicus|NOAA|SWPC|MET Norway|Météo-France|calculé par|calculated by|estimation|estimate|remplace|replace|conseil de sécurité|safety advice|modèle|model|pas une|not an? /i;

describe.each(['fr', 'en'] as const)('the notifications in %s', (lang) => {
	const all = [
		...(Object.keys(said) as RuleTag[]).flatMap((tag) => [1, 2].map((n) => words(tag, lang, n))),
		route(lang)
	];

	it('name no source and no model', () => {
		for (const { title, body } of all) expect(`${title} ${body}`).not.toMatch(CREDIT);
	});

	it('are short', () => {
		for (const { title, body } of all) {
			expect(title.length, title).toBeLessThanOrEqual(70);
			expect(body.length, body).toBeLessThanOrEqual(150);
		}
	});

	it('of one place say it in a line or two', () => {
		for (const tag of Object.keys(said) as RuleTag[]) {
			const { title, body } = words(tag, lang, 1);
			expect(title.length, title).toBeLessThanOrEqual(65);
			expect(body.length, body).toBeLessThanOrEqual(85);
		}
	});
});

describe('a notification that leaves late', () => {
	it('says when it was calculated from 15 minutes on', () => {
		expect(words('gust-hail-soon', 'fr', 1, T + 14 * 60).body).not.toContain('Alerte calculée');
		expect(words('gust-hail-soon', 'fr', 1, T + 15 * 60).body).toMatch(
			/ Alerte calculée à 9\u00a0h\u00a015\.$/
		);
		expect(words('fresh-snow', 'en', 2, T + H).body).toMatch(/ Alert calculated at 09:15\.$/);
	});
});
