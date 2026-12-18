import { expect, test, type Page } from '@playwright/test';
import fr from '../src/lib/i18n/fr.js';
import en from '../src/lib/i18n/en.js';

// A page gets the texts of its own language only (src/lib/i18n.ts): its dictionary comes with its code, the other one never
// does. And no page shows a key in place of a text, in either language.
test.skip(({ isMobile }) => isMobile, 'what a page downloads is the same on a phone');

type Lang = 'fr' | 'en';
const DICTIONARIES: Record<Lang, Record<string, string>> = { fr, en };
const other = (lang: Lang): Lang => (lang === 'fr' ? 'en' : 'fr');

/**
 * Texts of a dictionary that the other one has nowhere: long, and written in a script as they are (plain ASCII, no quote,
 * no backslash, no parameter), so that finding one in a script means its dictionary is there.
 */
function ownTexts(lang: Lang): string[] {
	const others = Object.values(DICTIONARIES[other(lang)]);
	return Object.values(DICTIONARIES[lang])
		.filter(
			(text) =>
				text.length >= 30 &&
				/^[\x20-\x7e]+$/.test(text) &&
				!/['"\\{}]/.test(text) &&
				!others.some((o) => o.includes(text))
		)
		.slice(0, 40);
}

/** Starts collecting the text of every script the page loads: its code, preloaded or imported on the way. */
function collectScripts(page: Page): () => Promise<string[]> {
	const bodies: Promise<string>[] = [];
	page.on('response', (response) => {
		if (response.request().resourceType() === 'script' || new URL(response.url()).pathname.endsWith('.js'))
			bodies.push(response.text().catch(() => ''));
	});
	return () => Promise.all(bodies);
}

function collectErrors(page: Page): string[] {
	const errors: string[] = [];
	page.on('pageerror', (e) => errors.push(e.message));
	page.on('console', (m) => {
		if (m.type() === 'error') errors.push(m.text());
	});
	return errors;
}

/** The keys of the dictionaries found where a text should be: the page's text, its title and its labels. */
async function rawKeys(page: Page): Promise<string[]> {
	const shown = await page.evaluate(() => {
		const labels = [...document.querySelectorAll('*')].flatMap((el) =>
			['aria-label', 'title', 'placeholder', 'alt'].map((name) => el.getAttribute(name) ?? '')
		);
		return [document.title, document.body.innerText, ...labels].join('\n');
	});
	return Object.keys(fr).filter((key) =>
		new RegExp(`(^|[^\\w.])${key.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}($|[^\\w.])`).test(shown)
	);
}

for (const lang of ['fr', 'en'] as const)
	for (const path of ['/', '/near']) {
		test(`${path} in ${lang === 'fr' ? 'French' : 'English'} downloads the texts of its language only, and shows no key`, async ({
			page
		}) => {
			const scripts = collectScripts(page);
			const errors = collectErrors(page);
			await page.goto(`${path}?lang=${lang}`, { waitUntil: 'networkidle' });
			await expect(page.locator('html')).toHaveAttribute('lang', lang);
			const code = (await scripts()).join('\n');
			// Its own dictionary is among the scripts (the check below would not hold by an empty list)…
			expect(ownTexts(lang).filter((text) => code.includes(text))).not.toEqual([]);
			// …and none of the other one.
			expect(ownTexts(other(lang)).filter((text) => code.includes(text))).toEqual([]);
			expect(await rawKeys(page)).toEqual([]);
			expect(errors).toEqual([]);
		});
	}

test('the language link changes the language of the page, and of its texts', async ({ page }) => {
	const errors = collectErrors(page);
	await page.goto('/near?lang=fr', { waitUntil: 'networkidle' });
	await page.getByRole('link', { name: 'English' }).click();
	await expect(page.locator('html')).toHaveAttribute('lang', 'en');
	await expect(page.getByRole('link', { name: 'Français' })).toBeVisible();
	await page.waitForLoadState('networkidle');
	expect(await rawKeys(page)).toEqual([]);

	await page.getByRole('link', { name: 'Français' }).click();
	await expect(page.locator('html')).toHaveAttribute('lang', 'fr');
	await expect(page.getByRole('link', { name: 'English' })).toBeVisible();
	await page.waitForLoadState('networkidle');
	expect(await rawKeys(page)).toEqual([]);
	expect(errors).toEqual([]);
});

test('a television screen, sent without the site’s code, is written in both languages and preloads no dictionary', async ({
	page,
	request
}) => {
	for (const lang of ['fr', 'en'] as const) {
		const html = await (await request.get(`/tv?spot=tv-hossegor&lang=${lang}`)).text();
		expect(html).not.toContain('modulepreload');
		expect(html).not.toContain('%vigie.');
		await page.goto(`/tv?spot=tv-hossegor&lang=${lang}`);
		await expect(page.locator('html')).toHaveAttribute('lang', lang);
		await expect(page.locator('.tv-place')).toBeVisible();
		expect(await rawKeys(page)).toEqual([]);
	}
});
