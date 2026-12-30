import type { Locator, Page } from '@playwright/test';

// The page of a place (`/near`) is a summary: each row opens the card that says the whole of it (PlaceSummary.svelte).

/** The row of a subject (`warnings`, `weather`, `tide`…: the names of src/lib/placeRows.ts), open or not. */
export const row = (page: Page, id: string): Locator => page.locator(`[data-row="${id}"]`);

/** Opens the row, unless it already is, and gives its card. */
export async function openRow(page: Page, id: string): Promise<Locator> {
	const details = page.locator(`details[data-row="${id}"]`);
	await details.waitFor({ timeout: 15_000 });
	if ((await details.getAttribute('open')) === null) await details.locator(':scope > summary').click();
	return details.locator('section.near-card');
}

/**
 * The folded rows of a page that says little (`MoreRow.svelte`), left open by this visitor from the start: `surf.hours`,
 * `mountain.days`, `weather.charts`… To be called before the page is asked for.
 */
export const rowsLeftOpen = (page: Page, ...ids: string[]): Promise<unknown> =>
	page.addInitScript((kept) => localStorage.setItem('vigie-open-rows', JSON.stringify(kept)), ids);

/** Unfolds the search, the radius and the profile, which are one line once a place is chosen. */
export async function openSettings(page: Page): Promise<void> {
	const settings = page.locator('details.settings');
	await settings.waitFor();
	if ((await settings.getAttribute('open')) === null) await settings.locator(':scope > summary').click();
}
