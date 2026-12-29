import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { activitiesFromApi, tideOfDay, verdictDays } from '../activities';
import type { TideCurve } from '../tides';
import ActivityVerdicts from './ActivityVerdicts.svelte';

const v = activitiesFromApi(
	JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'activities-hossegor.json'), 'utf-8'))
)!;
/** The line of the tide of each day, as read. */
const lines = (tides: TideCurve | null) =>
	[
		...render(ActivityVerdicts, { props: { lang: 'fr', v, tides } }).body.matchAll(
			/<p class="[^"]*\btide\b[^"]*">([^]*?)<\/p>/g
		)
	].map((m) =>
		m[1]
			.replace(/<!--[^]*?-->|<[^>]+>/g, '')
			.replace(/[\u00a0\u202f\s]+/g, ' ')
			.trim()
	);

describe('the tide of the days of the verdicts', () => {
	const key = verdictDays(v.activities, false)[0].key;
	const high = tideOfDay(v.tide, key).extremes.find((e) => e.kind === 'high')!;

	it('is that of the page, which its first days are drawn from, for a day the page has', () => {
		const page = {
			extremes: [{ t: high.t, kind: 'high', h: 1.23, range: 2 }],
			coefficients: [{ t: high.t, value: 41 }]
		} as unknown as TideCurve;
		const [first, second] = lines(page);
		expect(first).toContain('coefficient estimé 41');
		expect(first).toContain('+1,23 m');
		// The next day is not in it: the tide of the verdicts.
		expect(second).toBe(lines(null)[1]);
	});

	it('is that of the verdicts without the one of the page', () => {
		const said = tideOfDay(v.tide, key).coefficients;
		expect(said.length).toBeGreaterThan(0);
		expect(lines(null)[0]).toContain(`coefficient estimé ${said.join(' · ')}`);
	});
});
