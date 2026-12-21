import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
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
});
