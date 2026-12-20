import { expect, test, type Page } from './test';
import { readFileSync } from 'node:fs';
import { stripTone } from '../src/lib/widget/stripTones';

// The figures of the strips of days in the colours of their steps, as the Home Assistant card's (the owner, 2026-12-20: "A, the
// digit coloured"), and never a dash for a value: the gusts follow their wind (« raf. 28 »), not joined to it by a dash. The home
// page of Chamonix, answered by the point recorded there on 2026-12-19 (fixtures/point-chamonix.json): its gust of the first day,
// 27.7 km/h, is at the first step of the wind (20 km/h); its snow of the third day, 5.7 cm, at the second of the snow (5 cm).
const chamonix = JSON.parse(
	readFileSync(new URL('./fixtures/point-chamonix.json', import.meta.url), 'utf-8')
) as { server_utc: number };
const at = (page: Page) => page.clock.setFixedTime(new Date((chamonix.server_utc + 60) * 1000));
const rgb = (hex: string) => {
	const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
	return `rgb(${r}, ${g}, ${b})`;
};

for (const scheme of ['dark', 'light'] as const)
	test(`the five days write each figure in the colour of its step and no dash, in the ${scheme} theme`, async ({
		page
	}) => {
		await at(page);
		await page.emulateMedia({ colorScheme: scheme });
		await page.goto('/home?lang=fr#45.924,6.869,50');
		const days = page.getByRole('region', { name: '5 prochains jours' }).getByRole('listitem');
		await expect(days).toHaveCount(5);

		const gust = days.first().locator('.gust');
		await expect(gust).toHaveText('raf. 28');
		await expect(gust).toHaveCSS('color', rgb(stripTone(scheme, 'gust', 27.7)!));
		await expect(days.first().locator('.wind')).not.toContainText('–');

		const snow = days.nth(2).locator('.snow');
		await expect(snow).toHaveText('❄ 5,7 cm');
		await expect(snow).toHaveCSS('color', rgb(stripTone(scheme, 'snow', 5.7)!));

		for (const text of await days.allInnerTexts()) expect(text).not.toMatch(/[–—]/);
	});
