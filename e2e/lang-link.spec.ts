import { expect, test } from './test';
import { openSettings } from './near';

// The link to the other language keeps the page's query and fragment (src/lib/langHref.ts): « Autour de moi » keeps its
// place, which is in the fragment, when the reader changes language.
test('changing language on « Autour de moi » keeps the place', async ({ page }) => {
	await page.goto('/near#48.857,2.352,30');
	await expect(page.locator('.near h1')).toHaveText('Paris');
	const link = page.locator('header.top a.lang');
	await expect(link).toHaveAttribute('href', '?lang=en#48.857,2.352,30');
	await link.click();
	await expect(page).toHaveURL(/\/near\?lang=en#48\.857,2\.352,30$/);
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');
	await expect(page.locator('.near h1')).toHaveText('Paris');
});

// The eclipses keep their place in the fragment too, and change it when the reader picks another: the link follows it.
test('the link to the other language follows the place picked on the eclipses', async ({ page, context }) => {
	await context.grantPermissions(['geolocation']);
	await context.setGeolocation({ latitude: 48.39, longitude: -4.49 });
	await page.goto('/sky/eclipses?date=2027-08-02#36.53,-6.29');
	const link = page.locator('header.top a.lang');
	await expect(link).toHaveAttribute('href', '?date=2027-08-02&lang=en#36.53,-6.29');
	await page.getByRole('button', { name: 'Ma position' }).click();
	await expect(page).toHaveURL(/#48\.39,-4\.49$/);
	await expect(link).toHaveAttribute('href', '?date=2027-08-02&lang=en#48.39,-4.49');
});

// A place picked on the page moves the address without loading it again (SvelteKit's shallow `goto`, which leaves `page.url` as it
// was and sets `page.shallow.url`): the link follows the new address.
test('the link to the other language follows the place located on « Autour de moi »', async ({
	page,
	context
}) => {
	await context.grantPermissions(['geolocation']);
	await context.setGeolocation({ latitude: 48.39, longitude: -4.49 });
	await page.goto('/near#48.857,2.352,30');
	const link = page.locator('header.top a.lang');
	await expect(link).toHaveAttribute('href', '?lang=en#48.857,2.352,30');
	await openSettings(page);
	await page.getByRole('button', { name: 'Me localiser' }).click();
	await expect(page).toHaveURL(/#48\.39,-4\.49,/);
	await expect(link).toHaveAttribute('href', /^\?lang=en#48\.39,-4\.49,/);
});
