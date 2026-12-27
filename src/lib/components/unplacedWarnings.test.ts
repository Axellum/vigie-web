// Warnings of the country that the source gives without an area may hold the place: nothing may then say that there is none.
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { noneHere, warningsVerdict } from '../placeStatus';
import type { OfficialState } from '../sentence';
import type { WarningsData, WarningSummary } from '../types';
import FriseView from '../widget/components/FriseView.svelte';
import type { PlaceWidget } from '../widget/placeWidget.svelte';

/** The green of the light theme (`board.ts`), the colour of an all-clear. */
const GREEN = '#1B8A5A';
const text = (html: string) => html.replace(/<!--[^]*?-->/g, '').replace(/<[^>]+>/g, ' ');

describe('warnings of the country without an area', () => {
	const frise = (official: OfficialState, lang: 'fr' | 'en') => {
		const widget = { w: null, place: { lat: 41.9, lon: 12.5 }, official, here: [], weather: null };
		return render(FriseView, {
			props: {
				widget: widget as unknown as PlaceWidget,
				name: 'Roma',
				size: 'small',
				theme: 'light',
				lang,
				now: 1_797_800_000,
				forecast: 'hours'
			}
		}).body;
	};

	it('give the small widget neither the words nor the green dot of an all-clear', () => {
		expect(text(frise('none', 'fr'))).toContain('Aucune vigilance');
		expect(frise('none', 'fr')).toContain(GREEN);
		expect(text(frise('unplaced', 'fr'))).toContain('Vigilances non lues');
		expect(text(frise('unplaced', 'fr'))).not.toContain('Aucune vigilance');
		expect(frise('unplaced', 'fr')).not.toContain(GREEN);
		expect(text(frise('unplaced', 'en'))).toContain('Warnings not read');
	});

	it('are said on the page of a place, with their highest level, not "none here"', () => {
		const s = {
			here: [],
			unreadHere: false,
			unplaced: [{ level: 'YELLOW' as const }, { level: 'ORANGE' as const }]
		};
		expect(warningsVerdict('fr', { ...s, official: 'unplaced' })).toBe('Orange dans le pays, sans zone');
		expect(warningsVerdict('en', { ...s, official: 'unplaced' })).toBe('Orange in the country, no area');
		expect(warningsVerdict('fr', { ...s, official: 'unplaced', unreadHere: true })).toBe(
			'Vigilances indisponibles'
		);
		expect(warningsVerdict('fr', { ...s, unplaced: [], official: 'none' })).toBe('Aucune vigilance ici');
	});

	it('leave no "none" to a town of the map', () => {
		const data = (shape: string | null, warnings = 1) =>
			({
				status: 'ok',
				data: {
					coverage: [],
					shapes: { a: { type: 'Point', coordinates: [0, 0] } },
					warnings: Array.from({ length: warnings }, () => ({ shape }) as WarningSummary)
				} as unknown as WarningsData
			}) as const;
		expect(noneHere(data(null))).toBe('unplaced');
		expect(noneHere(data('unknown'))).toBe('unplaced');
		expect(noneHere(data('a'))).toBe('none');
		expect(noneHere(data(null, 0))).toBe('none');
	});
});
