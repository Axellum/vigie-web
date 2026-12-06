// Anti-SSRF Google Maps shared link & geo: URI parser (Lot B).
// Strictly enforces:
// 1. HTTPS + default port (443) + strict host whitelist
// 2. Per-hop DNS lookup blocking private, loopback, link-local, multicast, and IPv4-mapped IPv6 addresses
// 3. redirect: 'manual', max 5 hops, <= 3000 ms total elapsed budget, <= 128 KB streamed body cap
// 4. consent.google.com `continue=` extraction
// 5. /maps/dir/, ?api=1&, ?q=, /maps/place/, and geo: parsing with ZERO logging of URLs or addresses.
import { lookup as nodeDnsLookup } from 'node:dns/promises';
import type { RouteProfile } from '#lib/route.js';

export type GmapsStop =
	| { kind: 'here' }
	| { kind: 'coords'; lat: number; lon: number; label?: string }
	| { kind: 'query'; query: string };

export interface GmapsParseResult {
	kind: 'directions' | 'single_place';
	origin: GmapsStop;
	destination: GmapsStop | null;
	waypoints: GmapsStop[];
	profile: RouteProfile | null;
}

export class GmapsParseError extends Error {
	constructor(
		readonly code:
			| 'invalid_input'
			| 'invalid_url'
			| 'blocked_host'
			| 'blocked_ip'
			| 'too_many_redirects'
			| 'timeout'
			| 'unrecognized_link'
			| 'upstream',
		readonly status: number,
		message: string
	) {
		super(message);
	}
}

export const GMAPS_MAX_INPUT_CHARS = 2048;
export const GMAPS_MAX_REDIRECTS = 5;
export const GMAPS_TIMEOUT_MS = 3000;
export const GMAPS_MAX_BODY_BYTES = 131_072; // 128 KB

const ALLOWED_HOSTS = new Set([
	'maps.app.goo.gl',
	'goo.gl',
	'www.google.com',
	'maps.google.com',
	'consent.google.com'
]);

const CURRENT_LOCATION_WORDS = new Set([
	'ma position',
	'my location',
	'current location',
	'votre position',
	'your location'
]);

export type DnsLookupFn = (
	hostname: string,
	opts: { all: true }
) => Promise<{ address: string; family: number }[]>;

export interface GmapsResolveDeps {
	lookup?: DnsLookupFn;
	fetch?: typeof globalThis.fetch;
	now?: () => number;
}

// --- IP / Anti-SSRF Validation ----------------------------------------------------------------------------------------------

function parseIpv4(ip: string): number | null {
	const parts = ip.split('.');
	if (parts.length !== 4) return null;
	let num = 0;
	for (const part of parts) {
		if (!/^\d{1,3}$/.test(part)) return null;
		const octet = Number(part);
		if (octet < 0 || octet > 255) return null;
		num = (num << 8) | octet;
	}
	return num >>> 0;
}

function inCidr4(ipNum: number, baseStr: string, prefixLen: number): boolean {
	const base = parseIpv4(baseStr)!;
	const mask = prefixLen === 0 ? 0 : (~0 << (32 - prefixLen)) >>> 0;
	return (ipNum & mask) === (base & mask);
}

export function isBlockedIpv4(ip: string): boolean {
	const n = parseIpv4(ip);
	if (n === null) return true;
	return (
		inCidr4(n, '0.0.0.0', 8) ||
		inCidr4(n, '10.0.0.0', 8) ||
		inCidr4(n, '100.64.0.0', 10) ||
		inCidr4(n, '127.0.0.0', 8) ||
		inCidr4(n, '169.254.0.0', 16) ||
		inCidr4(n, '172.16.0.0', 12) ||
		inCidr4(n, '192.0.0.0', 24) ||
		inCidr4(n, '192.0.2.0', 24) ||
		inCidr4(n, '192.168.0.0', 16) ||
		inCidr4(n, '198.18.0.0', 15) ||
		inCidr4(n, '198.51.100.0', 24) ||
		inCidr4(n, '203.0.113.0', 24) ||
		inCidr4(n, '224.0.0.0', 4) ||
		inCidr4(n, '240.0.0.0', 4)
	);
}

function expandIpv6(raw: string): number[] | null {
	const noZone = raw.split('%')[0].toLowerCase();
	if (!noZone.includes(':')) return null;

	// Handle trailing dotted IPv4 embedded in IPv6 (e.g. ::ffff:127.0.0.1)
	let leftStr = noZone;
	let embeddedV4: [number, number] | null = null;
	const lastColon = noZone.lastIndexOf(':');
	const tail = noZone.slice(lastColon + 1);
	if (tail.includes('.')) {
		const v4 = parseIpv4(tail);
		if (v4 === null) return null;
		embeddedV4 = [(v4 >>> 16) & 0xffff, v4 & 0xffff];
		leftStr = noZone.slice(0, lastColon);
		if (leftStr.endsWith(':')) leftStr += ':'; // preserve '::' if it was '::ffff:127.0.0.1' ->Wait: '::ffff' splits nicely, '::127.0.0.1' -> leftStr=':' + ':' = '::'
	}

	const halves = leftStr.split('::');
	if (halves.length > 2) return null;
	const parsePart = (s: string): number[] | null => {
		if (!s) return [];
		const groups = s.split(':');
		const out: number[] = [];
		for (const g of groups) {
			if (!/^[0-9a-f]{1,4}$/.test(g)) return null;
			out.push(Number.parseInt(g, 16));
		}
		return out;
	};

	const head = parsePart(halves[0]);
	const tailGroups = halves.length === 2 ? parsePart(halves[1]) : [];
	if (!head || !tailGroups) return null;

	const targetGroups = embeddedV4 ? 6 : 8;
	if (halves.length === 1) {
		if (head.length !== targetGroups) return null;
		return embeddedV4 ? [...head, ...embeddedV4] : head;
	}
	const missing = targetGroups - head.length - tailGroups.length;
	if (missing < 0) return null;
	return [...head, ...Array<number>(missing).fill(0), ...tailGroups, ...(embeddedV4 ?? [])];
}

export function isBlockedIp(rawIp: string): boolean {
	const ip = rawIp.trim();
	if (parseIpv4(ip) !== null) return isBlockedIpv4(ip);
	const groups = expandIpv6(ip);
	if (!groups || groups.length !== 8) return true;

	// :: (unspecified) and ::1 (loopback)
	if (groups.slice(0, 7).every((g) => g === 0) && (groups[7] === 0 || groups[7] === 1)) return true;
	// fc00::/7 (ULA)
	if ((groups[0] & 0xfe00) === 0xfc00) return true;
	// fe80::/10 (link-local)
	if ((groups[0] & 0xffc0) === 0xfe80) return true;
	// ff00::/8 (multicast)
	if ((groups[0] & 0xff00) === 0xff00) return true;
	// ::ffff:0:0/96 (IPv4-mapped IPv6), ::/96 (IPv4-compatible), and ::ffff:0:0:0/96 (IPv4-translated)
	const isV4Mapped = groups.slice(0, 5).every((g) => g === 0) && (groups[5] === 0xffff || groups[5] === 0);
	const isV4Translated = groups.slice(0, 4).every((g) => g === 0) && groups[4] === 0xffff && groups[5] === 0;
	if (isV4Mapped || isV4Translated) {
		const v4 = `${(groups[6] >> 8) & 0xff}.${groups[6] & 0xff}.${(groups[7] >> 8) & 0xff}.${groups[7] & 0xff}`;
		return isBlockedIpv4(v4);
	}
	// 64:ff9b::/96 (NAT64)
	if (groups[0] === 0x0064 && groups[1] === 0xff9b && groups.slice(2, 6).every((g) => g === 0)) {
		const v4 = `${(groups[6] >> 8) & 0xff}.${groups[6] & 0xff}.${(groups[7] >> 8) & 0xff}.${groups[7] & 0xff}`;
		return isBlockedIpv4(v4);
	}
	return false;
}

/** Validates HTTPS, default port 443, no userinfo, and strict host/path whitelist. */
export function validateGmapsUrl(rawUrl: string): URL {
	let url: URL;
	try {
		url = new URL(rawUrl);
	} catch {
		throw new GmapsParseError('invalid_url', 400, 'Invalid Google Maps URL');
	}
	if (url.protocol !== 'https:') {
		throw new GmapsParseError('invalid_url', 400, 'Only HTTPS Google Maps URLs are accepted');
	}
	if (url.username !== '' || url.password !== '') {
		throw new GmapsParseError('invalid_url', 400, 'Credentials in URL are forbidden');
	}
	if (url.port !== '' && url.port !== '443') {
		throw new GmapsParseError('invalid_url', 400, 'Non-standard ports are forbidden');
	}
	const host = url.hostname.toLowerCase();
	if (!ALLOWED_HOSTS.has(host)) {
		throw new GmapsParseError('blocked_host', 400, 'Host is not in the Google Maps whitelist');
	}
	if (
		(host === 'goo.gl' || host === 'www.google.com' || host === 'maps.google.com') &&
		!(url.pathname === '/maps' || url.pathname.startsWith('/maps/'))
	) {
		throw new GmapsParseError('blocked_host', 400, 'URL path must stay under /maps');
	}
	return url;
}

async function assertPublicDns(hostname: string, lookup: DnsLookupFn): Promise<void> {
	let records: { address: string; family: number }[];
	try {
		records = await lookup(hostname, { all: true });
	} catch {
		throw new GmapsParseError('blocked_ip', 400, 'Could not resolve allowed host');
	}
	if (!Array.isArray(records) || records.length === 0) {
		throw new GmapsParseError('blocked_ip', 400, 'Host returned no DNS records');
	}
	for (const rec of records) {
		if (!rec?.address || isBlockedIp(rec.address)) {
			throw new GmapsParseError('blocked_ip', 400, 'Resolved IP address is blocked');
		}
	}
}

// --- URL & URI Pattern Parsing ----------------------------------------------------------------------------------------------

function decodeSegment(raw: string): string {
	const plusAsSpace = raw.replace(/\+/g, ' ');
	try {
		return decodeURIComponent(plusAsSpace).trim();
	} catch {
		return plusAsSpace.trim();
	}
}

function parseCoordsText(text: string): { lat: number; lon: number } | null {
	const m = /^\s*(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*$/.exec(text);
	if (!m) return null;
	const lat = Number(m[1]);
	const lon = Number(m[2]);
	if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
		return null;
	}
	return { lat, lon };
}

function parseStopToken(raw: string): GmapsStop {
	const decoded = decodeSegment(raw);
	if (!decoded || CURRENT_LOCATION_WORDS.has(decoded.toLowerCase())) {
		return { kind: 'here' };
	}
	const coords = parseCoordsText(decoded);
	if (coords) return { kind: 'coords', lat: coords.lat, lon: coords.lon };
	return { kind: 'query', query: decoded };
}

function parseTravelMode(mode: string | null, dataParam?: string): RouteProfile | null {
	const m = (mode ?? '').trim().toLowerCase();
	if (m === 'driving' || m === 'car') return 'car';
	if (m === 'bicycling' || m === 'bicycle' || m === 'bike') return 'bike';
	if (m === 'walking' || m === 'foot' || m === 'pedestrian') return 'foot';
	if (dataParam) {
		if (dataParam.includes('!3e0')) return 'car';
		if (dataParam.includes('!3e1')) return 'bike';
		if (dataParam.includes('!3e2')) return 'foot';
	}
	return null;
}

function extractAtCoords(path: string): { lat: number; lon: number } | null {
	const m = /\/@(-?\d{1,2}(?:\.\d+)?),(-?\d{1,3}(?:\.\d+)?)(?:,|$|\/)/.exec(path);
	if (!m) return null;
	const lat = Number(m[1]);
	const lon = Number(m[2]);
	if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
		return null;
	}
	return { lat, lon };
}

/** Parses a `geo:` URI (`geo:lat,lon` or `geo:0,0?q=...`). */
export function parseGeoUri(raw: string): GmapsParseResult | null {
	const m = /^geo:([^\s]+)/i.exec(raw.trim());
	if (!m) return null;
	const rest = m[1];
	const qIdx = rest.indexOf('?');
	const coordPart = (qIdx >= 0 ? rest.slice(0, qIdx) : rest).split(';')[0];
	const queryStr = qIdx >= 0 ? rest.slice(qIdx + 1) : '';
	const params = new URLSearchParams(queryStr);
	const q = params.get('q')?.trim() ?? '';

	if (q) {
		// geo:0,0?q=48.85,2.35(Label) or geo:0,0?q=Paris
		const labeledCoords = /^(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)(?:\(([^)]+)\))?$/.exec(q);
		if (labeledCoords) {
			const lat = Number(labeledCoords[1]);
			const lon = Number(labeledCoords[2]);
			if (lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180) {
				const label = labeledCoords[3]?.trim();
				return {
					kind: 'single_place',
					origin: { kind: 'here' },
					destination: { kind: 'coords', lat, lon, ...(label ? { label } : {}) },
					waypoints: [],
					profile: null
				};
			}
		}
		return {
			kind: 'single_place',
			origin: { kind: 'here' },
			destination: { kind: 'query', query: decodeSegment(q) },
			waypoints: [],
			profile: null
		};
	}

	const coords = parseCoordsText(coordPart);
	if (!coords) throw new GmapsParseError('invalid_url', 400, 'Invalid geo: coordinates');
	return {
		kind: 'single_place',
		origin: { kind: 'here' },
		destination: { kind: 'coords', lat: coords.lat, lon: coords.lon },
		waypoints: [],
		profile: null
	};
}

/** Purely parses a resolved Google Maps URL into structured stops & profile, or null if resolution must continue. */
export function parseResolvedGmapsUrl(url: URL): GmapsParseResult | null {
	const pathname = url.pathname;

	// 1. Official Google Maps URLs v1 (`?api=1&origin=...&destination=...&waypoints=...&travelmode=...`)
	if (url.searchParams.has('destination') || url.searchParams.has('origin')) {
		const rawOrigin = url.searchParams.get('origin');
		const rawDest = url.searchParams.get('destination');
		const origin: GmapsStop = rawOrigin ? parseStopToken(rawOrigin) : { kind: 'here' };
		const destination = rawDest ? parseStopToken(rawDest) : null;
		const waypointsRaw = url.searchParams.get('waypoints');
		const waypoints = waypointsRaw
			? waypointsRaw
					.split('|')
					.map((s) => s.trim())
					.filter(Boolean)
					.map(parseStopToken)
			: [];
		if (destination) {
			return {
				kind: 'directions',
				origin,
				destination,
				waypoints,
				profile: parseTravelMode(url.searchParams.get('travelmode'))
			};
		}
	}

	// 2. `/maps/dir/<seg1>/<seg2>/...`
	if (pathname.startsWith('/maps/dir/')) {
		const after = pathname.slice('/maps/dir/'.length);
		const rawSegs = after.split('/');
		const stopSegs: string[] = [];
		let dataSeg = '';
		let inMetadata = false;
		for (let i = 0; i < rawSegs.length; i++) {
			const seg = rawSegs[i];
			if (seg.startsWith('@') || seg.startsWith('data=') || seg.startsWith('am=')) {
				inMetadata = true;
				if (seg.startsWith('data=')) dataSeg = seg;
				continue;
			}
			if (inMetadata) continue;
			// Keep leading empty segment for `/maps/dir//Destination` ("here" -> Destination).
			if (seg === '' && i > 0) continue;
			stopSegs.push(seg);
		}
		if (stopSegs.length >= 2) {
			const stops = stopSegs.map(parseStopToken);
			return {
				kind: 'directions',
				origin: stops[0],
				destination: stops[stops.length - 1],
				waypoints: stops.slice(1, -1),
				profile: parseTravelMode(url.searchParams.get('travelmode'), dataSeg)
			};
		}
		if (stopSegs.length === 1 && stopSegs[0] !== '') {
			return {
				kind: 'single_place',
				origin: { kind: 'here' },
				destination: parseStopToken(stopSegs[0]),
				waypoints: [],
				profile: parseTravelMode(url.searchParams.get('travelmode'), dataSeg)
			};
		}
	}

	// 3. Single-place `/maps/place/<name>/@lat,lon...`
	if (pathname.startsWith('/maps/place/')) {
		const after = pathname.slice('/maps/place/'.length);
		const seg = after.split('/')[0] ?? '';
		const decoded = seg ? decodeSegment(seg) : '';
		const atCoords = extractAtCoords(pathname);
		if (atCoords) {
			return {
				kind: 'single_place',
				origin: { kind: 'here' },
				destination: {
					kind: 'coords',
					lat: atCoords.lat,
					lon: atCoords.lon,
					...(decoded ? { label: decoded } : {})
				},
				waypoints: [],
				profile: null
			};
		}
		if (decoded) {
			return {
				kind: 'single_place',
				origin: { kind: 'here' },
				destination: parseStopToken(decoded),
				waypoints: [],
				profile: null
			};
		}
	}

	// 4. Single-place `?q=...`
	const q = url.searchParams.get('q');
	if (q && q.trim()) {
		return {
			kind: 'single_place',
			origin: { kind: 'here' },
			destination: parseStopToken(q),
			waypoints: [],
			profile: null
		};
	}

	// 5. Fallback `/maps/@lat,lon,...`
	const atCoords = extractAtCoords(pathname);
	if (atCoords) {
		return {
			kind: 'single_place',
			origin: { kind: 'here' },
			destination: { kind: 'coords', lat: atCoords.lat, lon: atCoords.lon },
			waypoints: [],
			profile: null
		};
	}

	return null;
}

async function readCappedBody(response: Response, maxBytes: number): Promise<string> {
	if (!response.body) return '';
	const reader = response.body.getReader();
	const chunks: Uint8Array[] = [];
	let total = 0;
	try {
		for (;;) {
			const { done, value } = await reader.read();
			if (done) break;
			if (!value) continue;
			const remaining = maxBytes - total;
			if (remaining <= 0) {
				await reader.cancel().catch(() => {});
				break;
			}
			if (value.byteLength > remaining) {
				chunks.push(value.subarray(0, remaining));
				total += remaining;
				await reader.cancel().catch(() => {});
				break;
			}
			chunks.push(value);
			total += value.byteLength;
			if (total >= maxBytes) {
				await reader.cancel().catch(() => {});
				break;
			}
		}
	} finally {
		reader.releaseLock();
	}
	const combined = new Uint8Array(total);
	let offset = 0;
	for (const c of chunks) {
		combined.set(c, offset);
		offset += c.byteLength;
	}
	return new TextDecoder('utf-8', { fatal: false }).decode(combined);
}

function extractUrlFromHtml(html: string): string | null {
	const metaRefresh = /<meta[^>]+http-equiv=["']?refresh["']?[^>]+content=["'][^"']*url=([^"'\s>]+)/i.exec(
		html
	);
	if (metaRefresh) return metaRefresh[1].replace(/&amp;/g, '&');
	const canonical = /<link[^>]+rel=["']?canonical["']?[^>]+href=["']([^"']+)["']/i.exec(html);
	if (canonical) return canonical[1].replace(/&amp;/g, '&');
	const ogUrl = /<meta[^>]+property=["']og:url["'][^>]+content=["']([^"']+)["']/i.exec(html);
	if (ogUrl) return ogUrl[1].replace(/&amp;/g, '&');
	const mapsHref =
		/(https:\/\/(?:www\.google\.com|maps\.google\.com|consent\.google\.com)\/[^\s"'<>]+)/i.exec(html);
	if (mapsHref) return mapsHref[1].replace(/&amp;/g, '&');
	return null;
}

function extractFirstHttpsUrl(input: string): string | null {
	const m = /https:\/\/[^\s<>"{}\\^`[\]]+/i.exec(input);
	return m ? m[0] : null;
}

/**
 * Resolves and parses shared text / URL / `geo:` URI into route stops & profile with strict anti-SSRF safeguards.
 * Never logs `input`, resolved URLs, or extracted stops.
 */
export async function parseGmapsInput(input: string, deps: GmapsResolveDeps = {}): Promise<GmapsParseResult> {
	if (typeof input !== 'string') {
		throw new GmapsParseError('invalid_input', 400, 'Input must be a string');
	}
	const trimmed = input.trim();
	if (!trimmed || trimmed.length > GMAPS_MAX_INPUT_CHARS) {
		throw new GmapsParseError('invalid_input', 400, 'Input length is invalid');
	}

	// Check geo: URI first (no network needed).
	const geo = parseGeoUri(trimmed);
	if (geo) return geo;

	const firstUrl = extractFirstHttpsUrl(trimmed);
	if (!firstUrl) {
		throw new GmapsParseError('invalid_url', 400, 'No valid HTTPS Google Maps URL found');
	}

	const lookup = deps.lookup ?? (nodeDnsLookup as unknown as DnsLookupFn);
	const fetchFn = deps.fetch ?? globalThis.fetch;
	const now = deps.now ?? Date.now;
	const deadline = now() + GMAPS_TIMEOUT_MS;

	let currentUrl = validateGmapsUrl(firstUrl);
	let redirects = 0;

	for (;;) {
		// Handle consent.google.com `continue=` target before issuing a network fetch.
		if (currentUrl.hostname.toLowerCase() === 'consent.google.com') {
			const cont = currentUrl.searchParams.get('continue');
			if (!cont) {
				throw new GmapsParseError('unrecognized_link', 400, 'Consent URL missing continue target');
			}
			redirects++;
			if (redirects > GMAPS_MAX_REDIRECTS) {
				throw new GmapsParseError('too_many_redirects', 400, 'Too many redirects');
			}
			currentUrl = validateGmapsUrl(cont);
			continue;
		}

		// Already a directly parseable full Maps URL? Parse without network if it isn't a shortlink.
		const host = currentUrl.hostname.toLowerCase();
		if (host === 'www.google.com' || host === 'maps.google.com') {
			const direct = parseResolvedGmapsUrl(currentUrl);
			if (direct) return direct;
		}

		const remainingMs = deadline - now();
		if (remainingMs <= 0) {
			throw new GmapsParseError('timeout', 504, 'Google Maps link resolution timed out');
		}

		await assertPublicDns(host, lookup);

		let response: Response;
		try {
			response = await fetchFn(currentUrl.toString(), {
				method: 'GET',
				redirect: 'manual',
				headers: { accept: 'text/html,application/xhtml+xml' },
				signal: AbortSignal.timeout(remainingMs)
			});
		} catch (err) {
			if ((err as Error)?.name === 'TimeoutError' || (err as Error)?.name === 'AbortError') {
				throw new GmapsParseError('timeout', 504, 'Google Maps link resolution timed out');
			}
			throw new GmapsParseError('upstream', 502, 'Could not fetch Google Maps link');
		}

		if (response.status >= 300 && response.status < 400) {
			const loc = response.headers.get('location');
			if (!loc) {
				throw new GmapsParseError('unrecognized_link', 400, 'Redirect without Location header');
			}
			redirects++;
			if (redirects > GMAPS_MAX_REDIRECTS) {
				throw new GmapsParseError('too_many_redirects', 400, 'Too many redirects');
			}
			let resolved: string;
			try {
				resolved = new URL(loc, currentUrl).toString();
			} catch {
				throw new GmapsParseError('invalid_url', 400, 'Malformed redirect location');
			}
			currentUrl = validateGmapsUrl(resolved);
			continue;
		}

		if (!response.ok) {
			throw new GmapsParseError('unrecognized_link', 400, `Upstream answered ${response.status}`);
		}

		const html = await readCappedBody(response, GMAPS_MAX_BODY_BYTES);
		const embedded = extractUrlFromHtml(html);
		if (!embedded) {
			throw new GmapsParseError('unrecognized_link', 400, 'No route found in Google Maps response');
		}
		redirects++;
		if (redirects > GMAPS_MAX_REDIRECTS) {
			throw new GmapsParseError('too_many_redirects', 400, 'Too many redirects');
		}
		let resolvedEmbedded: string;
		try {
			resolvedEmbedded = new URL(embedded, currentUrl).toString();
		} catch {
			throw new GmapsParseError('invalid_url', 400, 'Malformed embedded Google Maps URL');
		}
		currentUrl = validateGmapsUrl(resolvedEmbedded);
		const parsed = parseResolvedGmapsUrl(currentUrl);
		if (parsed) return parsed;
	}
}
