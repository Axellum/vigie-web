import { expect, test } from './test';
import { row } from './near';

// A reading that arrives between the touch and the `toggle` event of the browser draws the rows again: the touch must count already.
test('a row is open as soon as it is touched, and closes the same way', async ({ page }) => {
	await page.goto('/near?lang=fr#42.306,9.15,300');
	await expect(row(page, 'weather')).toContainText('°');
	const at = (id: string) =>
		page.evaluate(async (id) => {
			const details = document.querySelector<HTMLDetailsElement>(`details[data-row="${id}"]`)!;
			let toggled = false;
			details.addEventListener('toggle', () => (toggled = true), { once: true });
			details.querySelector('summary')!.click();
			// Microtasks only: the page has drawn again, the event is still to come.
			for (let i = 0; i < 20; i++) await Promise.resolve();
			return { open: details.open, card: details.querySelector('.detail') !== null, toggled };
		}, id);
	expect(await at('weather')).toEqual({ open: true, card: true, toggled: false });
	await expect(page.locator('details[data-row="weather"] section.near-card')).toBeVisible();
	expect(await at('weather')).toEqual({ open: false, card: false, toggled: false });
	// With the keyboard too.
	await page.locator('details[data-row="weather"] > summary').focus();
	await page.keyboard.press('Enter');
	await expect(row(page, 'weather')).toHaveAttribute('open', '');
	await expect(row(page, 'weather').locator('section.near-card')).toBeVisible();
});
