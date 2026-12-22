import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Locator } from './test';
import { openRow } from './near';

test.use({ serviceWorkers: 'block' });

const tide = JSON.parse(readFileSync(join(import.meta.dirname, 'fixtures', 'tides.json'), 'utf-8'));

const LONGEST = { fr: 'mercredi', en: 'Wednesday' };

/** The days that touch another label, and the labels that pass a side of the axis. Two hours are not compared: in English on a small
    phone they were already edge to edge. */
const crowded = (axis: Locator) =>
	axis.evaluate((el) => {
		const side = el.getBoundingClientRect();
		const labels = [...el.querySelectorAll('.hour-tick, .day-name')].map((e) => ({
			text: e.textContent!.trim(),
			day: e.matches('.day-name'),
			box: e.getBoundingClientRect()
		}));
		const out: string[] = [];
		labels.forEach(({ text, day, box: a }, i) => {
			if (a.left < side.left - 1 || a.right > side.right + 1) out.push(`${text} passes the axis`);
			for (const { text: other, day: otherDay, box: b } of labels.slice(i + 1)) {
				if (!day && !otherDay) continue;
				if (a.left < b.right && b.left < a.right && a.top < b.bottom - 1 && b.top < a.bottom - 1)
					out.push(`${text} on ${other}`);
			}
		});
		return {
			days: el.querySelectorAll('.day-name').length,
			hours: el.querySelectorAll('.hour-tick').length,
			out,
			// The curve under 740 px gives the days a line of their own (TideCurve.svelte).
			wide: el.clientWidth > 740,
			lines: labels.some(({ box }) => box.top > labels[0].box.bottom - 2) ? 2 : 1
		};
	});

for (const [name, width, height] of [
	['a phone', 412, 915],
	['a small phone', 360, 740],
	['a computer', 1280, 900]
] as const) {
	// The names of the days are longer in English.
	for (const lang of ['fr', 'en'] as const) {
		test(`the days of the tide curve touch no other label on ${name} (${lang})`, async ({ page }) => {
			await page.setViewportSize({ width, height });
			await page.clock.install({ time: new Date(tide.now.time_utc * 1000) });
			await page.goto(`/near?lang=${lang}#48.649,-2.026,50`);
			const section = await openRow(page, 'tide');
			const axis = section.locator('.axis');
			await expect(axis.locator('.day-name').first()).toBeVisible();
			// The longest name of a day, whatever the days of the recorded curve.
			await axis.locator('.day-name').evaluateAll((names, longest) => {
				for (const name of names) name.textContent = longest;
			}, LONGEST[lang]);
			const seen = await crowded(axis);
			expect(seen.days).toBeGreaterThan(0);
			expect(seen.hours).toBeGreaterThan(2);
			expect(seen.out).toEqual([]);
			// A wide curve has room for the days on the line of the hours; beside the map of the page it is not that wide.
			expect(seen.lines).toBe(seen.wide ? 1 : 2);
		});
	}
}
