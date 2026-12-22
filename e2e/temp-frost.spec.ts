import { expect, test, type Page } from './test';
import { readFileSync } from 'node:fs';
import { expandTimeline } from './layers';
import { LOUPE_NIGHT, tempTone } from '../src/lib/widget/stripTones';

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
		const days = page.getByRole('region', { name: 'Les jours' }).getByRole('listitem');
		await expect(days).toHaveCount(5);

		const low = (i: number) => days.nth(i).locator('.temps .muted');
		const high = (i: number) => days.nth(i).locator('.temps b');
		await expect(low(0)).toHaveText('1°');
		await expect(low(0)).toHaveCSS('color', rgb(tempTone(scheme, 1)!));
		await expect(low(1)).toHaveText('−1°');
		await expect(low(1)).toHaveCSS('color', rgb(tempTone(scheme, -1)!));
		await expect(high(0)).toHaveText('5°');
		await expect(high(0)).toHaveCSS('color', rgb(tempTone(scheme, 5)!));
		expect(tempTone(scheme, -1)).not.toBe(tempTone(scheme, 1));
	});

// The temperatures of an answer of the site made colder by `by` °C, every series of them.
const TEMPS = new Set(['tempC', 'feelsLikeC', 'dewPointC', 'tminC', 'tmaxC']);
function colder(v: unknown, by: number): void {
	if (Array.isArray(v)) v.forEach((x) => colder(x, by));
	else if (v && typeof v === 'object')
		for (const [k, x] of Object.entries(v as Record<string, unknown>)) {
			const o = v as Record<string, unknown>;
			if (TEMPS.has(k) && typeof x === 'number') o[k] = Math.round((x - by) * 10) / 10;
			else if (
				k === 'tempHourly' &&
				x &&
				typeof x === 'object' &&
				Array.isArray((x as { values?: unknown }).values)
			)
				(x as { values: (number | null)[] }).values = (x as { values: (number | null)[] }).values.map((t) =>
					typeof t === 'number' ? Math.round((t - by) * 10) / 10 : t
				);
			else colder(x, by);
		}
}

for (const scheme of ['dark', 'light'] as const)
	test(`the loupe of the place draws its curves in the colours of their degrees and dashes the freezing point across (${scheme})`, async ({
		page
	}, info) => {
		// The point of La Rochelle the mock moves to today (hours, then days: e2e/home-frame.spec.ts), 16 °C colder: from about
		// -5 to 4 °C, through the freezing point.
		await page.route(
			(url) => url.pathname === '/data/point.json',
			async (route) => {
				const response = await route.fetch();
				const json = await response.json();
				colder(json, 16);
				await route.fulfill({ response, json });
			}
		);
		await page.emulateMedia({ colorScheme: scheme });
		await page.goto('/?lang=fr#46.16,-1.15,50');
		await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
		await expandTimeline(page);
		const loupe = page.getByTestId('time-loupe');
		if (info.project.name === 'mobile') {
			await loupe.getByRole('button', { name: 'Déplier les prévisions' }).click({ timeout: 15_000 });
		}
		const strip = loupe.getByRole('img', { name: /^Les prévisions du lieu, plus fines près de maintenant/ });
		await expect(strip).toBeVisible({ timeout: 15_000 });
		// The night bands, drawn from `LOUPE_NIGHT`, the grounds the figures are made readable on: their ink and their share. Found
		// by their mark: in the light theme their ink is also the text's, which the veil of the stretches is drawn in.
		const night = LOUPE_NIGHT[scheme];
		const bands = loupe.locator('svg rect[data-night]');
		expect(await bands.count()).toBeGreaterThan(0);
		for (const b of await bands.all()) {
			await expect(b).toHaveAttribute('fill', night.ink);
			await expect(b).toHaveAttribute('fill-opacity', String(night.share));
		}
		// The line of 0 °C, dashed, in the colour of « 0° », with its figure: readable on the night bands too (`loupe`).
		const tone = (d: number) => tempTone(scheme, d, 'loupe')!;
		const zero = loupe.locator('svg path[data-freeze="0"]');
		await expect(zero).toHaveCount(1);
		await expect(zero).toHaveAttribute('stroke', tone(0));
		await expect(zero).toHaveAttribute('stroke-dasharray', '5 4');
		await expect(loupe.locator('svg text').filter({ hasText: /^0°$/ }).first()).toHaveAttribute(
			'fill',
			tone(0)
		);
		// The curves in a gradient through the colours of their points: frost and not.
		const curve = loupe.locator('svg path[data-curve="hours"]');
		await expect(curve).toHaveAttribute('stroke', /^url\(#loupe-temp-/);
		const stops = await loupe
			.locator('svg linearGradient[id^="loupe-temp-"] stop')
			.evaluateAll((l) => l.map((e) => e.getAttribute('stop-color')));
		const degrees = (from: number, to: number) =>
			new Set(Array.from({ length: to - from + 1 }, (_, i) => tempTone(scheme, from + i)));
		const frost = degrees(-60, 0),
			above = degrees(1, 60);
		expect(stops.some((c) => frost.has(c))).toBe(true);
		expect(stops.some((c) => above.has(c))).toBe(true);
		// Each figure of a temperature in the colour of its degree, readable on the night bands: the frost's below zero.
		const figures = loupe.locator('svg text').filter({ hasText: /^−?\d+°$/ });
		expect(
			await loupe
				.locator('svg text')
				.filter({ hasText: /^−\d+°$/ })
				.count()
		).toBeGreaterThan(0);
		for (const t of await figures.all()) {
			const d = Number((await t.textContent())!.replace('°', '').replace('−', '-'));
			await expect(t).toHaveAttribute('fill', tone(d));
		}
	});
