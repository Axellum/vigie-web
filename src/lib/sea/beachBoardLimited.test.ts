import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { surfForecastFromApi } from '../surf';
import BeachBoard from './BeachBoard.svelte';

/** The words of the board of a beach whose hours have the rating given. */
function said(lang: 'fr' | 'en', rating: Record<string, unknown>): string {
	const raw = JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'surf-hossegor.json'), 'utf-8'));
	for (const h of raw.hours) if (h.rating) h.rating = { ...h.rating, ...rating };
	const forecast = surfForecastFromApi(raw)!;
	return render(BeachBoard, { props: { lang, forecast, tides: null, now: forecast.generated! } })
		.body.replace(/<!--[^]*?-->|<[^>]+>/g, '')
		.replace(/[\u00a0\u202f\s]+/g, ' ');
}

describe('the board of a beach in a strong wind', () => {
	it('says that the wind limits the rating, and to what', () => {
		const limited = { points: 3, out_of: 8, limited_by: 'wind' };
		expect(said('fr', limited)).toContain(
			'Note limitée par le vent fort : 3 sur 8, quelle que soit la houle.'
		);
		expect(said('en', limited)).toContain('Rating limited by the strong wind: 3 out of 8');
	});

	it('says nothing of it otherwise, nor with an API that does not tell', () => {
		expect(said('fr', { limited_by: null })).not.toContain('limitée');
		expect(said('fr', {})).not.toContain('limitée');
	});
});
