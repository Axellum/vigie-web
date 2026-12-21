import { expandDrawer } from './layers';
import { expect, test } from './test';

// The home page reads the world alerts again every minute. Read from a copy the site could not read again, they are said old,
// with the time of their bulletin; when they cannot be read at all, the list on show stays, said old, only while the page had
// it fresh less than three hours ago (`keptOnFailure`, the bound of the server's copies); past it the alerts leave the map and
// the page says that the API does not answer. Never an old list shown as fresh, nor kept for days.
const HAZARDS = '**/data/hazards.json';

// What the page receives is set by `page.route`: the site's service worker would answer it out of reach.
test.use({ serviceWorkers: 'block' });

test('the world alerts of an old copy are said old, kept three hours at most when they cannot be read', async ({
	page
}) => {
	let mode: 'as-is' | 'stale' | 'down' = 'as-is';
	await page.route(HAZARDS, async (route) => {
		if (mode === 'down') return route.fulfill({ status: 502, body: 'The Vigie API does not answer' });
		const response = await route.fetch();
		if (mode === 'as-is') return route.fulfill({ response });
		return route.fulfill({ response, json: { ...(await response.json()), stale: true } });
	});
	await page.clock.install();
	await page.goto('/');
	await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
	// The list of alerts, and its note, are drawn in the side panel, folded at first on a phone.
	await expandDrawer(page);
	const note = page.locator('.stale-hazards');
	const apiDown = page.getByText("L'API Vigie ne répond pas pour le moment.");
	await expect(note).toHaveCount(0);

	// The site answers from its old copy: said, with the time of the bulletin.
	mode = 'stale';
	await page.clock.fastForward(61_000);
	await expect(note).toBeAttached();
	await expect(note).toContainText('Alertes du monde de la dernière réponse reçue, la source ne répond pas.');
	await expect(note.locator('time')).toHaveCount(1);
	await expect(apiDown).toHaveCount(0);

	// The site does not answer: the list stays, said old, while it was fresh less than three hours ago...
	mode = 'down';
	await page.clock.fastForward(61_000);
	await page.waitForTimeout(300);
	await expect(note).toBeAttached();
	await expect(apiDown).toHaveCount(0);

	// ...and leaves past them: the page says that the API does not answer.
	await page.clock.fastForward(3 * 3600_000);
	await expect(apiDown.first()).toBeAttached();
	await expect(note).toHaveCount(0);
});
