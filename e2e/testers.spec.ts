import { expect, test } from '@playwright/test';

// The page of the Android app's closed test: three steps that all lead to Google, nothing collected by the site.
test('the testers page gives the three steps in both languages, with no form', async ({ page }) => {
	for (const [lang, heading, join] of [
		['fr', "Tester l'appli Android", 'Rejoindre le groupe'],
		['en', 'Test the Android app', 'Join the group']
	] as const) {
		await page.goto(`/testers?lang=${lang}`);
		await expect(page.locator('h1')).toHaveText(heading);
		await expect(page.locator('#testers-group')).toHaveText(join);
		await expect(page.locator('#testers-group')).toHaveAttribute(
			'href',
			'https://groups.google.com/g/vigie-testeurs'
		);
		await expect(page.locator('#testers-opt-in')).toHaveAttribute(
			'href',
			'https://play.google.com/apps/testing/fr.auxfilsdesidees.vigie'
		);
		await expect(page.locator('#testers-store')).toHaveAttribute(
			'href',
			'https://play.google.com/store/apps/details?id=fr.auxfilsdesidees.vigie'
		);
		await expect(page.locator('main form, main input')).toHaveCount(0);
	}
});

// Joining the group is not enough: a visitor who skipped step 2 sees an empty listing, so the page says so and helps.
test('the testers page says that step 2 is required and helps when the listing is empty', async ({
	page
}) => {
	for (const [lang, required, help] of [
		['fr', 'Rejoindre le groupe ne suffit pas', 'La fiche est vide ou introuvable ?'],
		['en', 'Joining the group is not enough', 'The listing is empty or not found?']
	] as const) {
		await page.goto(`/testers?lang=${lang}`);
		await expect(page.locator('ol.steps')).toContainText(required);
		await expect(page.locator('#testers-help')).toHaveText(help);
		await expect(page.locator('ul.help li')).toHaveCount(3);
	}
});

test('the French address of the testers page leads to it', async ({ request }) => {
	const res = await request.get('/testeurs', { maxRedirects: 0 });
	expect(res.status()).toBe(301);
	expect(res.headers()['location']).toBe('/testers');
});

// On a computer the page shows a QR code of itself, to go on with the phone; on a phone it is hidden.
test('the testers page shows its QR code on a computer only', async ({ page, request, isMobile }) => {
	const svg = await request.get('/testers-qr.svg');
	expect(svg.status()).toBe(200);
	expect(svg.headers()['content-type']).toContain('image/svg+xml');
	await page.goto('/testers?lang=fr');
	if (isMobile) {
		// A touch screen (no hover): the phone is already in hand.
		await expect(page.locator('figure.qr')).toBeHidden();
		return;
	}
	await page.setViewportSize({ width: 1280, height: 900 });
	await expect(page.locator('figure.qr img')).toBeVisible();
	await page.setViewportSize({ width: 375, height: 812 });
	await expect(page.locator('figure.qr')).toBeHidden();
});
