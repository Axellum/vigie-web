import { expect, test } from './test';

// The example in the search field of the map is read whole: a text longer than the field was cut in the middle of a word.
for (const lang of ['fr', 'en']) {
	test(`the example of the search field of the map fits in it (${lang})`, async ({ page }) => {
		await page.goto(`/?lang=${lang}`);
		const field = page.getByRole('searchbox').first();
		await expect(field).toBeVisible();
		await page.evaluate(() => document.fonts.ready);
		const { text, room } = await field.evaluate((input: HTMLInputElement) => {
			const css = getComputedStyle(input);
			const pen = document.createElement('canvas').getContext('2d')!;
			pen.font = `${css.fontWeight} ${css.fontSize} ${css.fontFamily}`;
			return {
				text: pen.measureText(input.placeholder).width,
				room: input.clientWidth - parseFloat(css.paddingLeft) - parseFloat(css.paddingRight)
			};
		});
		expect(text).toBeGreaterThan(0);
		expect(text).toBeLessThanOrEqual(room);
	});
}
