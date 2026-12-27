import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import type { TownWeather } from '../townWeather';
import TownTip from './TownTip.svelte';

// The short card of a town gives the day of an hour that is not today's, as the card of the same place does: « Au sec jusqu’à 14 h »
// read at 14 h 06 was 14 h of the day after next.
const NOW = 1795442760; // 2026-11-23 at 14 h 06 UTC
const FIRST = NOW - 360;
const text = (body: string) =>
	body
		.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, ' ')
		.replace(/\u00a0|&nbsp;/g, ' ')
		.replace(/\s+/g, ' ');

const tip = (lang: 'fr' | 'en', rainAt: number | null, given = 72, utcOffsetS = 0) => {
	const hourly = Array.from({ length: given }, (_, i) => ({
		t: FIRST + i * 3600,
		tempC: 10,
		precipMm: i === rainAt ? 1 : 0,
		weatherCode: 3
	}));
	const rain = {
		rate5mMmH: new Array(12).fill(0),
		mmPerStep: null,
		stepMinutes: 5,
		startUtc: NOW,
		horizonMinutes: 60
	};
	const weather = {
		lat: 45,
		lon: 5,
		utcOffsetS,
		current: { code: 3 },
		daily: [],
		hourly,
		rain
	} as unknown as TownWeather;
	return text(
		render(TownTip, { props: { lang, name: 'X', weather, now: NOW, dark: false, left: 0, top: 0 } }).body
	);
};

describe('the hour of the rain on the short card of a town', () => {
	it('is alone for today, with its day after that', () => {
		expect(tip('fr', 4)).toContain('Prochaine pluie vers 18 h');
		expect(tip('fr', 28)).toContain('Prochaine pluie demain vers 18 h');
		expect(tip('fr', 52)).toContain('Prochaine pluie après-demain vers 18 h');
		expect(tip('fr', 71)).toContain('Prochaine pluie jeudi vers 13 h');
		expect(tip('en', 28)).toMatch(/Next rain tomorrow around/);
		expect(tip('en', 71)).toMatch(/Next rain Thursday around/);
	});
	it('ends a dry spell with its day too', () => {
		expect(tip('fr', null, 6)).toContain('Au sec jusqu’à 20 h au moins');
		expect(tip('fr', null, 47)).toContain('Sec jusqu’à après-demain 13 h');
	});
	it('counts the day at the place', () => {
		expect(tip('fr', 4, 72, 6 * 3600)).toContain('Prochaine pluie demain vers 0 h');
	});
});
