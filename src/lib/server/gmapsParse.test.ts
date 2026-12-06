import { describe, expect, it, vi } from 'vitest';
import {
	GMAPS_MAX_BODY_BYTES,
	GmapsParseError,
	isBlockedIp,
	parseGmapsInput,
	type DnsLookupFn
} from './gmapsParse';

const publicDns: DnsLookupFn = async () => [{ address: '142.250.179.142', family: 4 }];

describe('anti-SSRF IP & URL safeguards', () => {
	it('blocks private, loopback, link-local, carrier-grade NAT, multicast, and IPv4-mapped IPv6 addresses', () => {
		const blocked = [
			'127.0.0.1',
			'10.0.0.1',
			'172.16.5.4',
			'192.168.1.10',
			'169.254.169.254',
			'100.64.0.1',
			'0.0.0.0',
			'192.0.2.1',
			'198.18.0.1',
			'224.0.0.1',
			'240.0.0.1',
			'::',
			'::1',
			'fc00::1',
			'fd12:3456::1',
			'fe80::1',
			'ff02::1',
			'::ffff:127.0.0.1',
			'::ffff:169.254.169.254',
			'::ffff:7f00:1',
			'::ffff:a00:1',
			'::ffff:0:127.0.0.1',
			'::ffff:0:10.0.0.1'
		];
		for (const ip of blocked) {
			expect(isBlockedIp(ip), `expected ${ip} to be blocked`).toBe(true);
		}
		expect(isBlockedIp('142.250.179.142')).toBe(false);
		expect(isBlockedIp('2a00:1450:4007::2004')).toBe(false);
		expect(isBlockedIp('::ffff:0:8.8.8.8')).toBe(false);
	});

	it('rejects non-whitelisted hosts, HTTP, non-443 ports, credentials, and non-/maps paths', async () => {
		const bad = [
			'http://maps.app.goo.gl/abc',
			'https://evil.example.com/maps/dir/A/B',
			'https://www.google.com:8443/maps/dir/A/B',
			'https://www.google.com/search?q=paris',
			'https://www.google.com/mapsfoo',
			'https://goo.gl/mapsfoo',
			'https://goo.gl/other',
			'https://user:pass@maps.app.goo.gl/abc',
			'https://127.0.0.1/maps/dir/A/B'
		];
		for (const input of bad) {
			await expect(parseGmapsInput(input, { lookup: publicDns })).rejects.toBeInstanceOf(GmapsParseError);
		}
	});

	it('blocks private IP returned on initial or redirect hop DNS lookup', async () => {
		const lookupHop2: DnsLookupFn = vi
			.fn()
			.mockResolvedValueOnce([{ address: '142.250.179.142', family: 4 }])
			.mockResolvedValueOnce([{ address: '::ffff:192.168.1.1', family: 6 }]);
		const fetchMock = vi.fn(
			async () =>
				new Response(null, {
					status: 302,
					headers: { location: 'https://www.google.com/maps/@48.85,2.35,12z' }
				})
		);
		// Note: direct www.google.com/maps/@... parses without network, so redirect to a non-direct /maps URL first:
		const fetchHop = vi.fn(
			async () =>
				new Response(null, {
					status: 302,
					headers: { location: 'https://www.google.com/maps' }
				})
		);
		await expect(
			parseGmapsInput('https://maps.app.goo.gl/test123', {
				lookup: lookupHop2,
				fetch: fetchHop as unknown as typeof fetch
			})
		).rejects.toMatchObject({ code: 'blocked_ip', status: 400 });
		expect(fetchMock).not.toHaveBeenCalled();
	});

	it('enforces max 5 redirects, total 3000 ms timeout, and <= 128 KB streamed body cap', async () => {
		// > 5 redirects rejected
		const redirectFetch = vi.fn(
			async () => new Response(null, { status: 302, headers: { location: 'https://maps.app.goo.gl/next' } })
		);
		await expect(
			parseGmapsInput('https://maps.app.goo.gl/start', {
				lookup: publicDns,
				fetch: redirectFetch as unknown as typeof fetch
			})
		).rejects.toMatchObject({ code: 'too_many_redirects', status: 400 });
		expect(redirectFetch).toHaveBeenCalledTimes(6);

		// Oversized body stream is capped at 128 KB without crashing or reading past cap
		let chunksRead = 0;
		const bigStream = new ReadableStream<Uint8Array>(
			{
				pull(controller) {
					chunksRead++;
					if (chunksRead > 10) {
						controller.close();
						return;
					}
					if (chunksRead === 4) {
						// Placed past 128 KB: must never be read
						const link = new TextEncoder().encode(
							'<link rel="canonical" href="https://www.google.com/maps/dir/Paris/Lyon">'
						);
						controller.enqueue(link);
						return;
					}
					controller.enqueue(new Uint8Array(64 * 1024).fill(65)); // 64 KB chunks
				}
			},
			{ highWaterMark: 0 }
		);
		const bigFetch = vi.fn(async () => new Response(bigStream, { status: 200 }));
		await expect(
			parseGmapsInput('https://maps.app.goo.gl/big', {
				lookup: publicDns,
				fetch: bigFetch as unknown as typeof fetch
			})
		).rejects.toMatchObject({ code: 'unrecognized_link' });
		expect(chunksRead).toBeLessThanOrEqual(2); // 128 KB = 2 x 64 KB
		expect(GMAPS_MAX_BODY_BYTES).toBe(131_072);

		// Elapsed timeout > 3000 ms fails
		let t = 0;
		await expect(
			parseGmapsInput('https://maps.app.goo.gl/slow', {
				lookup: publicDns,
				now: () => (t += 3500)
			})
		).rejects.toMatchObject({ code: 'timeout', status: 504 });

		// Malformed embedded URL in HTML returns 400 invalid_url, never unhandled 500 TypeError
		const badHtmlFetch = vi.fn(
			async () => new Response('<link rel="canonical" href="http://[::1">', { status: 200 })
		);
		await expect(
			parseGmapsInput('https://maps.app.goo.gl/badhtml', {
				lookup: publicDns,
				fetch: badHtmlFetch as unknown as typeof fetch
			})
		).rejects.toMatchObject({ code: 'invalid_url', status: 400 });
	});
});

describe('Google Maps URL, consent, Ma position, single-place, and geo: parsing', () => {
	it('resolves shortlink -> consent.google.com -> /maps/dir//Destination (Ma position)', async () => {
		const fetchMock = vi.fn(async (url: string | URL) => {
			const s = String(url);
			if (s === 'https://maps.app.goo.gl/xyz') {
				return new Response(null, {
					status: 302,
					headers: {
						location:
							'https://consent.google.com/m?continue=https%3A%2F%2Fwww.google.com%2Fmaps%2Fdir%2F%2FGare%2Bde%2BLyon%2C%2BParis%2F%4048.84%2C2.37%2C13z%2Fdata%3D!3e1'
					}
				});
			}
			return new Response(null, { status: 404 });
		});

		const res = await parseGmapsInput('Trajet partagé :\nhttps://maps.app.goo.gl/xyz', {
			lookup: publicDns,
			fetch: fetchMock as unknown as typeof fetch
		});
		expect(res).toEqual({
			kind: 'directions',
			origin: { kind: 'here' },
			destination: { kind: 'query', query: 'Gare de Lyon, Paris' },
			waypoints: [],
			profile: 'bike'
		});
	});

	it('recognizes localized "Ma position" / "My location" and ?api=1 links with waypoints', async () => {
		const fr = await parseGmapsInput(
			'https://www.google.com/maps/dir/Ma+position/48.8566,2.3522/45.7640,4.8357/?travelmode=walking',
			{ lookup: publicDns }
		);
		expect(fr).toEqual({
			kind: 'directions',
			origin: { kind: 'here' },
			waypoints: [{ kind: 'coords', lat: 48.8566, lon: 2.3522 }],
			destination: { kind: 'coords', lat: 45.764, lon: 4.8357 },
			profile: 'foot'
		});

		const api1 = await parseGmapsInput(
			'https://www.google.com/maps/dir/?api=1&destination=Annecy&waypoints=Lyon|Chamb%C3%A9ry&travelmode=driving',
			{ lookup: publicDns }
		);
		expect(api1).toEqual({
			kind: 'directions',
			origin: { kind: 'here' },
			destination: { kind: 'query', query: 'Annecy' },
			waypoints: [
				{ kind: 'query', query: 'Lyon' },
				{ kind: 'query', query: 'Chambéry' }
			],
			profile: 'car'
		});
	});

	it('parses single-place /maps/place/, ?q=, and geo: URIs without logging sensitive inputs', async () => {
		const spy = vi.spyOn(console, 'log').mockImplementation(() => {});
		const errSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
		try {
			const place = await parseGmapsInput(
				'https://www.google.com/maps/place/Col+du+Galibier/@45.0641,6.4077,14z',
				{ lookup: publicDns }
			);
			expect(place).toEqual({
				kind: 'single_place',
				origin: { kind: 'here' },
				destination: { kind: 'coords', lat: 45.0641, lon: 6.4077, label: 'Col du Galibier' },
				waypoints: [],
				profile: null
			});

			const q = await parseGmapsInput('https://maps.google.com/maps?q=44.8378,-0.5792', {
				lookup: publicDns
			});
			expect(q).toEqual({
				kind: 'single_place',
				origin: { kind: 'here' },
				destination: { kind: 'coords', lat: 44.8378, lon: -0.5792 },
				waypoints: [],
				profile: null
			});

			const geoCoords = await parseGmapsInput('geo:43.6045,1.4442', { lookup: publicDns });
			expect(geoCoords).toEqual({
				kind: 'single_place',
				origin: { kind: 'here' },
				destination: { kind: 'coords', lat: 43.6045, lon: 1.4442 },
				waypoints: [],
				profile: null
			});

			const geoQuery = await parseGmapsInput('geo:0,0?q=10+Rue+de+Rivoli+Paris', { lookup: publicDns });
			expect(geoQuery).toEqual({
				kind: 'single_place',
				origin: { kind: 'here' },
				destination: { kind: 'query', query: '10 Rue de Rivoli Paris' },
				waypoints: [],
				profile: null
			});

			expect(spy).not.toHaveBeenCalled();
			expect(errSpy).not.toHaveBeenCalled();
		} finally {
			spy.mockRestore();
			errSpy.mockRestore();
		}
	});
});
