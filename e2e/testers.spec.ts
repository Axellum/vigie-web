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

test('the French address of the testers page leads to it', async ({ request }) => {
	const res = await request.get('/testeurs', { maxRedirects: 0 });
	expect(res.status()).toBe(301);
	expect(res.headers()['location']).toBe('/testers');
});
