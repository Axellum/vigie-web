import { expect, test } from './test';

// A page draws its first words with what its own answer holds. A stylesheet that is a file of its own holds the first paint for
// one more round trip, a quarter of a second on a phone; it happened without a word when the layout's grew past the size under
// which SvelteKit writes a stylesheet in the page (`inlineStyleThreshold`, vite.config.ts). SvelteKit leaves a link, disabled, to
// each one it wrote in the page: that one holds nothing.
for (const path of [
	'/',
	'/home',
	'/home/day',
	'/near',
	'/country/fr',
	'/sea/surf',
	'/surf/soorts-hossegor-plage-sud-point-d-or',
	'/mountain'
])
	test(`${path} waits for no stylesheet before its first paint`, async ({ request }) => {
		const html = await (await request.get(path)).text();
		expect(html).toContain('<style');
		const links = html.match(/<link\b[^>]*\brel="stylesheet"[^>]*>/g) ?? [];
		expect(links.filter((link) => !/\sdisabled\b/.test(link))).toEqual([]);
	});
