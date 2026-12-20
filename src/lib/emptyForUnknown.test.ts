import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { climateFromApi, type ClimateResponse } from './climate';
import ClimatePanel from './components/ClimatePanel.svelte';
import { calendarDay, dateTime, number, relative } from './format';
import { DEFAULT_UNITS } from './units';
import { compass } from './weather';
import { fmt } from './widget/boardArt';

// An unknown value is written as nothing, never as a dash (the owner, 2026-12-20: « aucun tiret pour une valeur inconnue », as on
// the card); the element that writes it is left out by its caller.
describe('an unknown value', () => {
	it('is written as nothing by the formats of the site', () => {
		expect(number('fr', null)).toBe('');
		expect(dateTime('fr', null)).toBe('');
		expect(relative('fr', null, 1000)).toBe('');
		expect(calendarDay('fr', null)).toBe('');
		expect(calendarDay('fr', 'not a day')).toBe('');
		expect(compass('fr', null)).toBe('');
		expect(fmt('fr', null)).toBe('');
		// A known one as before.
		expect(number('fr', 0)).toBe('0');
		expect(fmt('fr', 0)).toBe('0');
	});
});

// The normals of the month (`ClimatePanel`), on the recorded answer of Corte (e2e/fixtures/climate-corte.json), once as it is and
// once with its normals, its records and their days unknown: never a dash, never a record « le » without its day, never a
// gauge's « () » without its year.
const text = (body: string) =>
	body
		.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, ' ')
		.replace(/&nbsp;|\u00a0/g, ' ')
		.replace(/\s+/g, ' ');
const corte = (): ClimateResponse =>
	climateFromApi(
		JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'climate-corte.json'), 'utf-8'))
	)!;

describe('the normals of the month', () => {
	type Value = Parameters<typeof render<typeof ClimatePanel>>[1] extends { props?: infer P } ? P : never;
	const shown = (value: ClimateResponse, tmax: number | null) => {
		const props = { lang: 'fr', units: DEFAULT_UNITS, value, tmax, tmin: null } as unknown as Value;
		return text(render(ClimatePanel, { props: { ...props, part: 'details' } }).body);
	};

	it('write the recorded answer with its days and years', () => {
		const c = corte();
		expect(c.normals && c.records && c.station).toBeTruthy();
		const all = shown(c, 18);
		expect(all).not.toMatch(/[–—]/);
		expect(all).toMatch(/record .+ le \d/);
	});

	it('leave out what is unknown, never a dash nor a dangling word', () => {
		const c = corte();
		const blank = { value: null, period: null };
		const unknown: ClimateResponse = {
			...c,
			normals: Object.fromEntries(
				Object.keys(c.normals!).map((k) => [k, blank])
			) as ClimateResponse['normals'],
			records: {
				tmax: { ...c.records!.tmax, date: null },
				tmin: { ...c.records!.tmin, date: null },
				rainDay: { ...c.records!.rainDay, date: null },
				gust: { ...c.records!.gust, date: null }
			}
		};
		for (const tmax of [null, 18]) {
			const all = shown(unknown, tmax);
			expect(all, String(tmax)).not.toMatch(/[–—]/);
			expect(all).not.toMatch(/\ble\s*[,.)]|\ble\s*$|\(\s*\)|:\s*°|\bà\s*°/);
		}
		// The records without their days still said.
		expect(shown(unknown, null)).toMatch(/record/);
	});
});
