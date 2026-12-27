// The images the service worker keeps (src/service-worker/index.ts): the tiles and pictures of the map's layers, whose
// address changes with each image (a radar frame every 5 minutes, a PIAF run, an hour of forecast). Kept with the pages and
// the data, they were never forgotten until the next version of the site: a page left open on a screen piles up thousands
// of them. They are kept apart, the oldest put first to go.

/** The images kept at most: the radar and the PIAF nowcast of one view (26 frames of about 25 tiles) and
 * the images computed between the radar's (28 more), about 8 MB. */
export const MAX_IMAGES = 1500;
/** Trim the image cache once every 32 puts instead of scanning `cache.keys()` after every tile during a radar burst. */
export const TRIM_IMAGES_EVERY = 32;

/**
 * Whether the put just made in cache `name` is one after which to trim it (`counts` holds the puts since the last trim, by
 * cache). The count lives in the worker's memory, which the browser drops when it stops an idle worker (after about half a
 * minute): the first put of each life of the worker trims, so that many short lives of fewer than `every` puts never let
 * the cache grow without bound; then one put in `every` does.
 */
export function trimDue(counts: Map<string, number>, name: string, every: number): boolean {
	const count = counts.get(name);
	if (count === undefined || count + 1 >= every) {
		counts.set(name, 0);
		return true;
	}
	counts.set(name, count + 1);
	return false;
}

/** Whether an answer of the site's data is an image (a tile or a picture of a layer). */
export function isDataImage(pathname: string, contentType: string | null): boolean {
	return pathname.startsWith('/data/') && (contentType ?? '').startsWith('image/');
}

/**
 * Deletes the oldest entries of a cache beyond `max` (a cache lists its entries in the order they were put, a put again
 * going last). Returns how many were deleted.
 */
export async function trimCache(cache: Pick<Cache, 'keys' | 'delete'>, max: number): Promise<number> {
	const keys = await cache.keys();
	const extra = keys.length - max;
	for (let i = 0; i < extra; i++) await cache.delete(keys[i]);
	return Math.max(0, extra);
}

/**
 * Whether the worker answers a request for one of the site's own files (`assets`: the build and `static/`, kept at its install
 * under their bare paths) from the copy it kept. A file asked for with a query is a given version of it, such as
 * `/ha-card/vigie-card.js?v=<digest>` (widget/haCard.ts): the copy kept may be an older one, the one of the worker still in
 * place after a deployment until the new one takes over (seen on 2026-11-27: the widgets board drew the new page with the
 * previous card). That request goes to the network; the copy kept is its fallback without a network.
 */
export function fromKeptCopy(url: URL, assets: readonly string[]): boolean {
	return url.search === '' && assets.includes(url.pathname);
}

/** What the service worker reads of an entry of the manifest Vite writes for the client build (`.vite/manifest.json`). */
export interface BuiltChunk {
	file: string;
	src?: string;
	isEntry?: boolean;
	imports?: string[];
	css?: string[];
	assets?: string[];
}

/**
 * The modules the pages import on demand (`import()`) that the worker keeps at its install all the same: those of the first
 * view, which a visit without a network needs as much as the page itself (the map's engine and its style; the borders of the
 * world, which tint the countries under a warning), and SvelteKit's own (its error page and its start, a few hundred bytes).
 * By the path of their source in the manifest; the build fails when one matches no module (vite.config.ts), so that a file
 * renamed by an update never leaves the install unseen.
 */
export const INSTALLED_ON_DEMAND: readonly RegExp[] = [
	/^node_modules\/maplibre-gl\//,
	/^src\/lib\/data\/world-borders\.json$/,
	/^\.svelte-kit\/generated\//,
	/^node_modules\/@sveltejs\/kit\//
];

const sourceOf = (key: string, chunk: BuiltChunk) => chunk.src ?? key;
const filesOf = (chunk: BuiltChunk) => [chunk.file, ...(chunk.css ?? []), ...(chunk.assets ?? [])];

/**
 * The files of the client build the worker keeps at their first use rather than at its install (`/`-rooted paths, as it
 * compares them): those no entry of the build (the start of the app, the code of each page) reaches by its static imports,
 * only by an `import()`, unless their module is one of `installed`. Today the detailed borders of the countries (0.2 MB
 * brotli, 2026-12-18) and those of each area (borderAreas.ts), which only a place needs; a component split from a page later with an `import()` is kept when first
 * shown in the same way, with no change here.
 */
export function builtOnFirstUse(
	manifest: Readonly<Record<string, BuiltChunk>>,
	installed: readonly RegExp[] = INSTALLED_ON_DEMAND
): string[] {
	const keys = Object.keys(manifest);
	const reached = new Set<string>();
	const next = keys.filter(
		(k) => manifest[k].isEntry || installed.some((rule) => rule.test(sourceOf(k, manifest[k])))
	);
	while (next.length) {
		const key = next.pop()!;
		if (reached.has(key) || !manifest[key]) continue;
		reached.add(key);
		next.push(...(manifest[key].imports ?? []));
	}
	const atInstall = new Set([...reached].flatMap((k) => filesOf(manifest[k])));
	const all = new Set(keys.flatMap((k) => filesOf(manifest[k])));
	return [...all].filter((f) => !atInstall.has(f)).map((f) => `/${f}`);
}

/** The rules of `installed` that match no module of the build (see INSTALLED_ON_DEMAND). */
export function unmatchedRules(
	manifest: Readonly<Record<string, BuiltChunk>>,
	installed: readonly RegExp[] = INSTALLED_ON_DEMAND
): RegExp[] {
	const sources = Object.keys(manifest).map((k) => sourceOf(k, manifest[k]));
	return installed.filter((rule) => !sources.some((s) => rule.test(s)));
}

/** The file of a translated language in the build (`de.<hash>.js`), which only its readers load. The languages are
 * OTHER_LANGS of i18n.ts, which the build cannot import here (vite.config.ts reads this module); a test compares them. */
const TRANSLATED = /\/(?:de|es|it|nl)\.[\w-]+\.js$/;

/**
 * Splits the site's own files (`files`: the build and `static/`, `/`-rooted) between those the worker downloads at its install
 * and those it keeps at their first use, which most visits never ask for (1.6 MB brotli at the first visit, before):
 * - the Home Assistant card of `static/ha-card/` (0.17 MB): only the medium and large widgets load it (widget/haCard.ts);
 * - the WOFF fonts (0.14 MB): the fallback of the WOFF2 ones, for a browser that cannot read those, which no browser with a
 *   service worker is;
 * - the dictionaries of the languages translated from the English texts (src/lib/i18n/de.js…): a reader needs one of them at most;
 * - `built`, what the pages only import on demand (builtOnFirstUse).
 * Kept at its first use in a cache of the version, such a file opens again without a network (src/service-worker/index.ts).
 */
export function precachePlan(
	files: readonly string[],
	built: readonly string[]
): { install: string[]; firstUse: string[] } {
	const later = new Set(built);
	const onFirstUse = (path: string) =>
		path.startsWith('/ha-card/') || path.endsWith('.woff') || TRANSLATED.test(path) || later.has(path);
	return { install: files.filter((p) => !onFirstUse(p)), firstUse: files.filter(onFirstUse) };
}
