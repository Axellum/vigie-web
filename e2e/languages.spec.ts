// The languages beside French and English, on a site that opens them (VIGIE_EXTRA_LANGS): the choice in the header and in the menu,
// the offer of a first visit, what search engines are told. The site of the other tests keeps them closed, as by default; this one
// runs on a port of its own, without accounts, against the same recorded answers.
import { spawn, type ChildProcess } from 'node:child_process';
import { createServer } from 'node:net';
import type { Page } from '@playwright/test';
import { expect, test } from './test';

let site = '';
let server: ChildProcess;

test.beforeAll(async () => {
	const port = await new Promise<number>((resolve) => {
		const probe = createServer().listen(0, '127.0.0.1', () => {
			const { port } = probe.address() as { port: number };
			probe.close(() => resolve(port));
		});
	});
	site = `http://localhost:${port}`;
	server = spawn(process.execPath, ['build'], {
		env: {
			PATH: process.env.PATH,
			SystemRoot: process.env.SystemRoot,
			PORT: String(port),
			HOST: '127.0.0.1',
			ORIGIN: site,
			PROTOCOL_HEADER: 'x-forwarded-proto',
			VIGIE_API_URL: process.env.VIGIE_E2E_API ?? 'http://127.0.0.1:18181',
			VIGIE_EXTRA_LANGS: 'de,es,it,nl',
			VIGIE_RATE_LIMIT_PER_MINUTE: '100000'
		},
		stdio: 'ignore'
	});
	await expect
		.poll(
			() =>
				fetch(`${site}/about`).then(
					(r) => r.status,
					() => 0
				),
			{ timeout: 25_000 }
		)
		.toBe(200);
});
test.afterAll(() => {
	server?.kill();
});

const html = (page: Page) => page.locator('html');
const wider = (page: Page) =>
	page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);

test.describe('a browser that reads Italian', () => {
	test.use({ locale: 'it-IT' });

	test('is offered Italian over the page, and a yes is kept', async ({ page }) => {
		await page.goto(site);
		await expect(page.getByTestId('lang-offer')).toBeVisible();
		await page.goto(`${site}/about?from=x`);
		await expect(html(page)).toHaveAttribute('lang', 'en');
		const offer = page.getByTestId('lang-offer');
		await expect(offer).toContainText('Vigie è anche in italiano');
		expect(await wider(page)).toBeLessThanOrEqual(0);
		await offer.getByRole('link').click();
		await expect(page).toHaveURL(/\/about\?from=x&lang=it$/);
		await expect(html(page)).toHaveAttribute('lang', 'it');
		await page.goto(`${site}/countries`);
		await expect(html(page)).toHaveAttribute('lang', 'it');
		await expect(offer).toHaveCount(0);
	});

	test('may say no: the page stays as it is, and the offer does not come back', async ({ page }) => {
		await page.goto(`${site}/about`);
		await page.getByRole('button', { name: 'No, grazie' }).click();
		await expect(page.getByTestId('lang-offer')).toHaveCount(0);
		await page.goto(`${site}/countries`);
		await expect(page.locator('h1')).toBeVisible();
		await expect(html(page)).toHaveAttribute('lang', 'en');
		await page.waitForLoadState('networkidle');
		await expect(page.getByTestId('lang-offer')).toHaveCount(0);
	});
});

test('a French browser is offered nothing, and finds the six languages in the header and in the menu', async ({
	page
}) => {
	await page.goto(`${site}/countries`);
	await expect(html(page)).toHaveAttribute('lang', 'fr');
	await page.locator('header.top .langs summary').click();
	const choice = page.locator('header.top .langs a');
	await expect(choice).toHaveText(['Français', 'English', 'Deutsch', 'Español', 'Italiano', 'Nederlands']);
	await expect(page.getByTestId('lang-offer')).toHaveCount(0);
	await page.keyboard.press('Escape');
	const menu = page.getByTestId('site-dock').locator('details.more');
	await menu.locator('summary').click();
	await menu.getByRole('link', { name: 'Deutsch' }).click();
	await expect(html(page)).toHaveAttribute('lang', 'de');
	// What was done, and where to say what is wrong; the address of the message holds the page alone.
	const note = page.locator('footer').getByTestId('translation-note');
	await expect(note).toContainText('Mit KI übersetzt.');
	await expect(note.getByRole('link')).toHaveAttribute(
		'href',
		/subject=Vigie%2C%20Deutsch%3A%20%2Fcountries$/
	);
});

test('the message about a translation never holds what the address does', async ({ page }) => {
	await page.goto(`${site}/country/FR?lang=de`);
	const links = page.getByTestId('translation-note').getByRole('link');
	await expect(links.first()).toHaveAttribute('href', /%2Fcountry%2F%5Bcc%5D$/);
	for (const href of await links.evaluateAll((all) => all.map((a) => a.getAttribute('href'))))
		expect(href).not.toContain('FR');
});

test.describe('a site that opens no other language, as by default', () => {
	test.use({ locale: 'de-DE' });

	test('does not speak them, offers none and names none', async ({ page, context, baseURL }) => {
		await context.addCookies([{ name: 'vigie-lang', value: 'de', url: baseURL! }]);
		await page.goto('/countries?lang=de');
		await expect(html(page)).toHaveAttribute('lang', /^(fr|en)$/);
		await expect(page.locator('head link[rel="alternate"][hreflang]')).toHaveCount(0);
		await page.waitForLoadState('networkidle');
		await expect(page.getByTestId('lang-offer')).toHaveCount(0);
		await expect(page.getByTestId('translation-note')).toHaveCount(0);
		await expect(page.locator('a[href*="lang=de"]')).toHaveCount(0);
	});
});

test('a page written in French and English only says so, and marks its English', async ({ page }) => {
	await page.goto(`${site}/about?lang=es`);
	await expect(page.locator('h1')).toHaveAttribute('lang', 'es');
	await expect(page.locator('.prose > .note').first()).toContainText('Esta página no está traducida');
	await expect(page.locator('.prose')).toHaveAttribute('lang', 'en');
});

test('search engines are told each page in each language, and the untranslated ones in two', async ({
	page,
	request
}) => {
	await page.goto(`${site}/countries?lang=nl`);
	await expect(page.locator('link[rel="canonical"]')).toHaveAttribute('href', /\/countries\?lang=nl$/);
	await expect(page.locator('head link[rel="alternate"][hreflang]')).toHaveCount(7);
	await expect(page.locator('meta[property="og:locale"]')).toHaveAttribute('content', 'nl_NL');
	await page.goto(`${site}/about?lang=nl`);
	await expect(page.locator('link[rel="canonical"]')).toHaveAttribute('href', /\/about\?lang=en$/);
	await expect(page.locator('head link[rel="alternate"][hreflang]')).toHaveCount(3);
	const xml = await (await request.get(`${site}/sitemap.xml`)).text();
	expect(xml).toMatch(/<loc>[^<]*\/mountain\?lang=it<\/loc>/);
	expect(xml).not.toContain('/about?lang=it');
});
