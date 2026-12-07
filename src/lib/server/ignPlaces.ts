// The completion service of the IGN's Géoplateforme, asked by the server for the place search (never by the
// browser: the visitor's address does not reach the IGN). Each query is asked once a day at most and its answer kept
// in memory; a slow or failed answer leaves the search to GeoNames alone. `VIGIE_IGN_COMPLETION` names the service
// (`off`: never asked; the end-to-end tests point it at their stand-in).
import { VIGIE_IGN_COMPLETION } from '$app/env/private';
import { fold, type PlaceMatch } from '#lib/places.js';
import { ignPlaces, type IgnCompletion, type IgnPlace } from '#lib/ignPlaces.js';
import { recordUpstreamRequest } from './metrics';

const DEFAULT_URL = 'https://data.geopf.fr/geocodage/completion';
const TIMEOUT_MS = 2_000;
const KEEP_MS = 24 * 3600 * 1000;
const FAILED_KEEP_MS = 60 * 1000;
const MAX_KEPT = 5_000;
/** The service is not asked for fewer letters: a word of three letters is already a place in France. */
export const MIN_LETTERS = 3;

type Answer = { results: IgnCompletion[]; failed: boolean };
const kept = new Map<string, { at: number; ttl: number; answer: Answer }>();
const asking = new Map<string, Promise<Answer>>();

function serviceUrl(): string | null {
	const setting = (VIGIE_IGN_COMPLETION ?? '').trim();
	if (setting.toLowerCase() === 'off') return null;
	return setting || DEFAULT_URL;
}

async function ask(url: string, text: string): Promise<IgnCompletion[]> {
	const started = performance.now();
	const params = new URLSearchParams({ text, type: 'PositionOfInterest', maximumResponses: '15' });
	try {
		const response = await fetch(`${url}?${params}`, {
			headers: { accept: 'application/json' },
			signal: AbortSignal.timeout(TIMEOUT_MS)
		});
		if (!response.ok) throw new Error(`IGN completion: ${response.status}`);
		const body = (await response.json()) as { results?: IgnCompletion[] };
		recordUpstreamRequest('ign', 'completion', 'ok', (performance.now() - started) / 1000);
		return Array.isArray(body.results) ? body.results : [];
	} catch (error) {
		const name = error instanceof Error ? error.name : '';
		const status = name === 'TimeoutError' || name === 'AbortError' ? 'timeout' : 'error';
		recordUpstreamRequest('ign', 'completion', status, (performance.now() - started) / 1000);
		throw error;
	}
}

/** The answers of the service for a query: kept a day (a minute when it failed), one request in flight per query. */
async function completion(text: string): Promise<Answer> {
	const url = serviceUrl();
	if (!url) return { results: [], failed: false };
	const key = fold(text);
	const now = Date.now();
	const hit = kept.get(key);
	if (hit && now - hit.at < hit.ttl) {
		kept.delete(key);
		kept.set(key, hit);
		return hit.answer;
	}
	let pending = asking.get(key);
	if (!pending) {
		pending = ask(url, text)
			.then((results) => remember(key, { results, failed: false }, KEEP_MS))
			.catch(() => remember(key, { results: [], failed: true }, FAILED_KEEP_MS))
			.finally(() => asking.delete(key));
		asking.set(key, pending);
	}
	return pending;
}

function remember(key: string, answer: Answer, ttl: number): Answer {
	kept.delete(key);
	if (kept.size >= MAX_KEPT) kept.delete(kept.keys().next().value as string);
	kept.set(key, { at: Date.now(), ttl, answer });
	return answer;
}

/**
 * The places of the IGN to show under those of GeoNames (none for a query of fewer than `MIN_LETTERS` letters), and
 * whether the service failed (the answer is then not kept long, so that the next search asks again).
 */
export async function findIgnPlaces(
	query: string,
	geonames: PlaceMatch[]
): Promise<{ places: IgnPlace[]; failed: boolean }> {
	// « Paris, Texas » names a region or a country: GeoNames alone answers it.
	if (query.includes(',')) return { places: [], failed: false };
	const text = query.trim().slice(0, 80);
	if (fold(text).replace(/ /g, '').length < MIN_LETTERS) return { places: [], failed: false };
	const { results, failed } = await completion(text);
	return { places: ignPlaces(results, text, geonames), failed };
}
