import type { Page } from '@playwright/test';

// The frame of a map (the home map, the sea map): on `/` layers live inside the floating `#home-layers` popover opened
// by `[data-testid="layers-toggle"]`; on `/sea` they remain in the `MapRail` beside the map.

/** The rail of the families of layers (on `/sea`), in French or in English. */
export const layerRail = (page: Page) =>
	page.getByRole('group', { name: /^(Couches de la carte|Map layers)$/ });

// On `/sea` the rain and the wind keep families of their own; on `/` they live under Weather, and Tide lives in Sea mode.
const HOME_FAMILY: Record<string, string> = {
	Pluie: 'Météo',
	Vent: 'Météo',
	Marée: 'Mer',
	Rain: 'Weather',
	Wind: 'Weather',
	Tide: 'Sea'
};

const HOME_MODE: Record<string, RegExp> = {
	Ici: /^(Ici|Here)$/,
	Here: /^(Ici|Here)$/,
	Mer: /^(Mer|Sea)$/,
	Sea: /^(Mer|Sea)$/,
	Marée: /^(Mer|Sea)$/,
	Tide: /^(Mer|Sea)$/,
	Ciel: /^(Ciel|Sky)$/,
	Sky: /^(Ciel|Sky)$/,
	Voyager: /^(Voyager|Travel)$/,
	Travel: /^(Voyager|Travel)$/,
	Trajet: /^(Trajet|Route)$/,
	Route: /^(Trajet|Route)$/
};

const HOME_GROUP: Record<string, RegExp> = {
	Météo: /^(Météo|Weather)$/,
	Weather: /^(Météo|Weather)$/,
	Pluie: /^(Météo|Weather)$/,
	Rain: /^(Météo|Weather)$/,
	Vent: /^(Météo|Weather)$/,
	Wind: /^(Météo|Weather)$/,
	Alertes: /^(Alertes|Alerts)$/,
	Alerts: /^(Alertes|Alerts)$/,
	Carte: /^(Carte|Map)$/,
	Map: /^(Carte|Map)$/,
	Vues: /^(Carte|Map)$/,
	Views: /^(Carte|Map)$/,
	Plages: /^(Mer|Sea)$/,
	Beaches: /^(Mer|Sea)$/
};

async function openHomeLayers(page: Page) {
	await page.locator('.wrap[data-ready]').waitFor({ state: 'visible', timeout: 15_000 });
	const popover = page.locator('#home-layers');
	if ((await popover.count()) === 0) {
		await page.getByTestId('layers-toggle').click();
		await popover.waitFor({ state: 'visible' });
	}
}

/** Opens a family of layers ("Pluie", "Vent"…) or activates a contextual mode ("Mer", "Trajet"…) on `/`. */
export async function openLayers(page: Page, family: string) {
	if ((await page.getByTestId('layers-toggle').count()) > 0) {
		const modePattern = HOME_MODE[family];
		if (modePattern) {
			await openHomeLayers(page);
			const modes = page.locator('#home-layers').getByRole('group', { name: /^Modes$/ });
			const button = modes.getByRole('button', { name: modePattern });
			if ((await button.getAttribute('aria-pressed')) !== 'true') await button.click();
			await closeLayers(page);
			return;
		}
		await openHomeLayers(page);
		const headingPattern = HOME_GROUP[family] ?? new RegExp(`^${family}`);
		const heading = page.locator('#home-layers').getByRole('heading', { name: headingPattern }).first();
		if ((await heading.count()) > 0) await heading.scrollIntoViewIfNeeded();
		return;
	}

	const rail = layerRail(page);
	let button = rail.getByRole('button', { name: new RegExp(`^${family}`) });
	if (!(await button.count()) && HOME_FAMILY[family])
		button = rail.getByRole('button', { name: new RegExp(`^${HOME_FAMILY[family]}`) });
	// The sea family of the home map acts on the side panel (pressed), the others open their layers over the map (expanded).
	const open =
		(await button.getAttribute('aria-expanded')) === 'true' ||
		(await button.getAttribute('aria-pressed')) === 'true';
	if (!open) await button.click();
}

/** Folds the open layers panel/popover so that the map is free under it. */
export async function closeLayers(page: Page) {
	const close = page.getByRole('button', { name: /^(Fermer les couches|Close the layers)$/ });
	if (await close.count()) await close.click();
}

/** Opens `Calques`, clicks a preset view button under `Vues`, and closes `Calques`. */
export async function jumpView(page: Page, name: string) {
	if ((await page.getByTestId('layers-toggle').count()) > 0) {
		await openLayers(page, 'Carte');
		const btn = page.locator('#home-layers').getByRole('button', { name, exact: true });
		await btn.scrollIntoViewIfNeeded();
		await btn.click();
		await closeLayers(page);
		return;
	}
	await page.getByRole('button', { name, exact: true }).click();
}

/** Opens the `ⓘ Sources` modal on `/` from the bottom discrete credits bar. */
export async function openSources(page: Page) {
	const popover = page.getByTestId('sources-popover');
	if ((await popover.count()) === 0) {
		await page.getByTestId('sources-popover-btn').click();
		await popover.waitFor({ state: 'visible' });
	}
}

/** Closes the `ⓘ Sources` modal on `/` if open. */
export async function closeSources(page: Page) {
	const popover = page.getByTestId('sources-popover');
	if (await popover.count()) {
		await popover.getByRole('button', { name: /^(Fermer|Close)$/ }).click();
		await popover.waitFor({ state: 'detached' });
	}
}

/** Expands the bottom floating timeline island on `/` when it starts collapsed (mobile < 640px). */
export async function expandTimeline(page: Page) {
	if (await page.locator('.wrap').count()) {
		await page.locator('.wrap[data-ready]').waitFor({ state: 'visible', timeout: 15_000 });
	}
	const toggle = page.getByTestId('timeline-toggle');
	if ((await toggle.count()) > 0 && (await toggle.getAttribute('aria-expanded')) === 'false') {
		await toggle.click();
		await page.getByTestId('map-ruler').waitFor({ state: 'visible' });
	}
}

/** Collapses the bottom floating timeline island on `/` if it is expanded. */
export async function collapseTimeline(page: Page) {
	if (await page.locator('.wrap').count()) {
		await page.locator('.wrap[data-ready]').waitFor({ state: 'visible', timeout: 15_000 });
	}
	const toggle = page.getByTestId('timeline-toggle');
	if ((await toggle.count()) > 0 && (await toggle.getAttribute('aria-expanded')) === 'true') {
		await toggle.click();
		await page.getByTestId('map-ruler').waitFor({ state: 'detached' });
	}
}

/** Expands the contextual drawer on `/` if it is collapsed (default on mobile < 900px). */
export async function expandDrawer(page: Page) {
	if (await page.locator('.wrap').count()) {
		await page.locator('.wrap[data-ready]').waitFor({ state: 'visible', timeout: 15_000 });
	}
	const toggle = page.getByTestId('context-drawer-toggle');
	if ((await toggle.count()) > 0 && (await toggle.getAttribute('aria-expanded')) === 'false') {
		await toggle.click();
		await page.locator('#home-context-body').waitFor({ state: 'visible' });
	}
}

/** Collapses the contextual drawer on `/` if it is expanded. */
export async function collapseDrawer(page: Page) {
	if (await page.locator('.wrap').count()) {
		await page.locator('.wrap[data-ready]').waitFor({ state: 'visible', timeout: 15_000 });
	}
	const toggle = page.getByTestId('context-drawer-toggle');
	if (
		(await toggle.count()) > 0 &&
		(await toggle.isVisible()) &&
		(await toggle.getAttribute('aria-expanded')) === 'true'
	) {
		await toggle.click();
		await page.locator('#home-context-body').waitFor({ state: 'detached' });
	}
}
