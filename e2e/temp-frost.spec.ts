import { expect, test, type Page } from './test';
import { readFileSync } from 'node:fs';
import { expandTimeline } from './layers';
import { tempTone } from '../src/lib/widget/stripTones';

// The temperatures in the one table of the card, the frost apart (the owner, 2026-12-20, « Gel B »): from « 0° » down a violet of
// its own, deeper as it gets colder; « 1° » and up, the ramp. The home page of Chamonix, answered by the point recorded there on
// 2026-12-19 (fixtures/point-chamonix.json): the low of its first day, 0.6 °C, is written « 1° » and is no frost; the low of its
// second, -1 °C, is.
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const at = (page: Page) => page.clock.setFixedTime(new Date((chamonix.server_utc + 60) * 1000));
const rgb = (hex: string) => {
	const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
	return `rgb(${r}, ${g}, ${b})`;
};

for (const scheme of ['dark', 'light'] as const)
	test(`the temperatures of the five days take the colour of their degree, the frost apart, in the ${scheme} theme`, async ({
		page
	}) => {
		await at(page);
		await page.emulateMedia({ colorScheme: scheme });
		await page.goto('/home?lang=fr#45.924,6.869,50');
		const days = page.getByRole('region', { name: '5 prochains jours' }).getByRole('listitem');
		await expect(days).toHaveCount(5);

		const low = (i: number) => days.nth(i).locator('.temps .muted');
		const high = (i: number) => days.nth(i).locator('.temps b');
		await expect(low(0)).toHaveText('1°');
		await expect(low(0)).toHaveCSS('color', rgb(tempTone(scheme, 1)!));
		await expect(low(1)).toHaveText('-1°');
		await expect(low(1)).toHaveCSS('color', rgb(tempTone(scheme, -1)!));
		await expect(high(0)).toHaveText('5°');
		await expect(high(0)).toHaveCSS('color', rgb(tempTone(scheme, 5)!));
		expect(tempTone(scheme, -1)).not.toBe(tempTone(scheme, 1));
	});

test('the loupe of the place draws its curves in the colours of their degrees and dashes the freezing point across', async ({
	page
}, info) => {
	await at(page);
	await page.emulateMedia({ colorScheme: 'dark' });
	await page.goto('/?lang=fr#45.924,6.869,50');
	await expandTimeline(page);
	const loupe = page.getByTestId('time-loupe');
	if (info.project.name === 'mobile') {
		await loupe.getByRole('button', { name: 'Déplier les prévisions' }).click({ timeout: 15_000 });
	}
	const strip = loupe.getByRole('img', { name: /^Les prévisions du lieu, plus fines près de maintenant/ });
	await expect(strip).toBeVisible({ timeout: 15_000 });
	// Its lows go below 0 °C and its highs above: the line of 0 °C, dashed, in the colour of « 0° », with its figure.
	const zero = loupe.locator('svg path[data-freeze="0"]');
	await expect(zero).toHaveCount(1);
	await expect(zero).toHaveAttribute('stroke', tempTone('dark', 0)!);
	await expect(zero).toHaveAttribute('stroke-dasharray', '5 4');
	await expect(loupe.locator('svg text').filter({ hasText: /^0°$/ }).first()).toHaveAttribute(
		'fill',
		tempTone('dark', 0)!
	);
	// The bar of each day from its low to its high, in the colour of its middle; its figures in the colours of their degrees.
	await expect(loupe.locator('svg text').filter({ hasText: /^-1°$/ }).first()).toHaveAttribute(
		'fill',
		tempTone('dark', -1)!
	);
});
