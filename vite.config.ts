import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import adapter from '@sveltejs/adapter-node';
import { vitePreprocess } from '@sveltejs/vite-plugin-svelte';
import { sveltekit } from '@sveltejs/kit/vite';
import type { Plugin } from 'vite';
import { defineConfig } from 'vitest/config';
import de from './src/lib/i18n/de.js';
import en from './src/lib/i18n/en.js';
import es from './src/lib/i18n/es.js';
import fr from './src/lib/i18n/fr.js';
import it from './src/lib/i18n/it.js';
import nl from './src/lib/i18n/nl.js';
import { pickOfflineWords } from './src/lib/offlineWords.ts';
import { builtOnFirstUse, unmatchedRules, type BuiltChunk } from './src/lib/swCache.ts';

// The two third-party hosts are those of the map: the base map (tiles, glyphs and sprites of OpenFreeMap) and the IGN's
// layers of France, relief, aerial photo and BD TOPO (its Géoplateforme, src/lib/ign.ts; src/lib/ign.test.ts keeps the two
// addresses together).
const MAP_HOST = 'https://tiles.openfreemap.org';
const IGN_HOST = 'https://data.geopf.fr';

// The files of the client build the service worker keeps at their first use rather than at its install (builtOnFirstUse in
// src/lib/swCache.ts), as the module `virtual:vigie-first-use`. SvelteKit builds the worker after the client and gives it the
// list of the files only ($app/manifest), not what imports what: that is read from the client's manifest.
function firstUseFiles(): Plugin {
	const id = 'virtual:vigie-first-use';
	let root = '';
	let build = false;
	return {
		name: 'vigie-first-use',
		configResolved(config) {
			root = config.root;
			build = config.command === 'build';
		},
		resolveId: (source) => (source === id ? `\0${id}` : undefined),
		load(resolved) {
			if (resolved !== `\0${id}`) return;
			// In development nothing is built and the worker keeps nothing at install ($app/manifest is empty).
			if (!build) return 'export const firstUse = [];';
			const manifest = JSON.parse(
				readFileSync(join(root, '.svelte-kit', 'output', 'client', '.vite', 'manifest.json'), 'utf-8')
			) as Record<string, BuiltChunk>;
			const unmatched = unmatchedRules(manifest);
			if (unmatched.length)
				throw new Error(
					`No module of the build matches ${unmatched.join(', ')} (INSTALLED_ON_DEMAND, src/lib/swCache.ts)`
				);
			return `export const firstUse = ${JSON.stringify(builtOnFirstUse(manifest))};`;
		}
	};
}

// The few words of the page the service worker answers without a network (src/lib/offlinePage.ts), taken from the dictionaries, as
// the module `virtual:vigie-offline-words`: the worker is spared their hundreds of kilobytes.
function offlineWords(): Plugin {
	const id = 'virtual:vigie-offline-words';
	return {
		name: 'vigie-offline-words',
		resolveId: (source) => (source === id ? `\0${id}` : undefined),
		load(resolved) {
			if (resolved !== `\0${id}`) return;
			return `export const words = ${JSON.stringify(pickOfflineWords({ fr, en }, { de, es, it, nl }))};`;
		}
	};
}

export default defineConfig({
	plugins: [
		firstUseFiles(),
		offlineWords(),
		sveltekit({
			preprocess: vitePreprocess(),
			adapter: adapter({ out: 'build', precompress: true }),
			// The site's stylesheets are small: inlined in the page, they do not delay the first paint (Lighthouse
			// counted 1.3 s on a slow mobile connection for five separate files).
			// Above this size a page waits for the file before it draws anything: the layout's (20 kB, 4 kB sent) and the home
			// map's (35 kB, 6 kB sent) had grown past the 16, then the 32 KiB of before (e2e/first-paint.spec.ts keeps watch).
			inlineStyleThreshold: 40 * 1024,

			// Addresses from the root in the page. A relative « ./service-worker.js » is resolved when the page has loaded: /sea opened
			// on a remembered activity is already /sea/boat by then, and the service worker was asked under /sea/.
			paths: { relative: false },

			csp: {
				mode: 'auto',
				directives: {
					'default-src': ['self'],
					// The script of src/app.html (the theme, and the mark of a place in the address of /near), by its hash
					// (src/lib/tv/csp.test.ts keeps them together): a page without client code, like the television screens,
					// has no nonce to go with it.
					'script-src': ['self', 'sha256-AbLV9Rs4JX1xpaXyvefsTt3EEd4hMCNtzD0C/sYIXEA='],
					// MapLibre and Svelte set inline styles on elements.
					'style-src': ['self', 'unsafe-inline'],
					'img-src': ['self', 'data:', 'blob:', MAP_HOST, IGN_HOST],
					'connect-src': ['self', MAP_HOST, IGN_HOST],
					'font-src': ['self'],
					// MapLibre starts its worker from a blob: URL.
					'worker-src': ['self', 'blob:'],
					'child-src': ['blob:'],
					'object-src': ['none'],
					'base-uri': ['self'],
					'form-action': ['self'],
					'frame-ancestors': ['none']
				}
			}
		})
	],
	// The unit tests run as the server does, with both dictionaries (src/lib/i18n.ts).
	test: {
		setupFiles: ['src/lib/server/dictionaries.ts'],
		projects: [
			{
				extends: true,
				test: {
					name: 'node',
					environment: 'node',
					include: ['src/**/*.test.ts'],
					exclude: ['src/**/*.client.test.ts']
				}
			},
			// Compiled as for a browser: the effects of Svelte run.
			{
				extends: true,
				test: {
					name: 'client',
					environment: './src/lib/clientEnvironment.mjs',
					include: ['src/**/*.client.test.ts']
				}
			}
		]
	}
});
