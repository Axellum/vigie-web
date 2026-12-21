import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { pointFromApi } from '../transform';
import type { PointWeather as Point } from '../types';
import PointWeather from './PointWeather.svelte';

// A copy of the weather of a point the API could not read again (`stale`, served up to `pageStaleMs` old) is never shown as
// fresh: the note says so, with the time of its bulletin, wherever the block of the weather is drawn (a town, a spot, a place).
const recorded = (): Point =>
	pointFromApi(JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'point.json'), 'utf-8')));
const note = (body: string) => /<p class="note stale[^"]*">([^]*?)<\/p>/.exec(body)?.[1] ?? null;

describe('the weather of a point from an old copy', () => {
	it('says it is old and the time of its bulletin', () => {
		const weather = { ...recorded(), generated: 1_797_800_000, stale: true };
		const said = note(render(PointWeather, { props: { lang: 'fr', weather, parts: ['now'] } }).body);
		expect(said).toContain("Données plus anciennes que d'habitude");
		expect(said).toContain('Dernier bulletin');
		expect(said).toContain(`datetime="${new Date(1_797_800_000 * 1000).toISOString()}"`);
		const en = note(render(PointWeather, { props: { lang: 'en', weather, parts: ['now'] } }).body);
		expect(en).toContain('Older data than usual');
		expect(en).toContain(`datetime="${new Date(1_797_800_000 * 1000).toISOString()}"`);
	});

	it('says nothing of the kind for a fresh answer', () => {
		const weather = { ...recorded(), generated: 1_797_800_000, stale: false };
		expect(note(render(PointWeather, { props: { lang: 'fr', weather, parts: ['now'] } }).body)).toBeNull();
	});
});
