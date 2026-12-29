import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it, vi } from 'vitest';
import { seaOverviewFromApi, type SeaOverview } from './overview';
import SeaPanel from './SeaPanel.svelte';
import { SeaFamily } from './seaFamily.svelte';

// The sea family of the home map reads /data/sea.json: the verdicts (`overview.stale`: a provider of the API, or the site's
// copy of them) and the figures of the hour of the surf spots, on the pins (`surfStale`: the site's copy of them). Either old,
// its panel says the data on show are old.
const OVERVIEW = seaOverviewFromApi(
	JSON.parse(
		readFileSync(join(import.meta.dirname, '../../../e2e/fixtures/activities-overview.json'), 'utf-8')
	)
) as SeaOverview;
const NOTE = 'Un fournisseur n’a pas répondu';

async function family(overviewStale: boolean, surfStale: boolean) {
	const sea = new SeaFamily(() => ({ lang: 'fr', at: null }));
	const body = { overview: { ...OVERVIEW, stale: overviewStale }, surf: [], surfStale };
	await sea.load((async () => new Response(JSON.stringify(body))) as unknown as typeof fetch);
	return sea;
}

describe('the sea family of the home map', () => {
	it('says its data old when the verdicts or the figures of the pins come from an old copy', async () => {
		for (const [overviewStale, surfStale, said] of [
			[false, false, false],
			[true, false, true],
			[false, true, true]
		] as const) {
			const sea = await family(overviewStale, surfStale);
			expect(sea.status).toBe('ok');
			expect(sea.stale, `verdicts ${overviewStale}, figures ${surfStale}`).toBe(said);
			const { body } = render(SeaPanel, { props: { lang: 'fr', sea, place: null } });
			expect(body.includes(NOTE), `the panel, verdicts ${overviewStale}, figures ${surfStale}`).toBe(said);
		}
	});

	it('gives its pins the time now, for the arrow of the tide', async () => {
		vi.useFakeTimers();
		try {
			const sea = await family(false, false);
			const { id } = sea.pins[0];
			const start = 1_798_527_600;
			const turns = start + 19 * 60;
			const tide = { height: 1.6, trend: 'rising' as const, stage: null, turns };
			sea.surf = [{ id, now: { tide, swell: {}, wind: {} } }] as unknown as typeof sea.surf;
			const way = () => sea.pins.find((p) => p.id === id)!.tide;
			vi.setSystemTime(start * 1000);
			expect(way()).toBe('rising');
			vi.setSystemTime((start + 62 * 60) * 1000);
			expect(way()).toBe('falling');
		} finally {
			vi.useRealTimers();
		}
	});
});
