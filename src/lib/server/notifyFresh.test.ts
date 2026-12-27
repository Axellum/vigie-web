// The notification loop asks for a copy of the warnings and the hazards younger than it allows (`maxAgeMs`): the site then reads
// the API again even within the TTL, while the pages keep the TTL.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const env: Record<string, string | undefined> = {};
vi.mock('$app/env/private', () => {
	const out: Record<string, unknown> = {};
	for (const name of [
		'VIGIE_API_URL',
		'VIGIE_FCM_SERVICE_ACCOUNT',
		'VIGIE_FCM_BASE_URL',
		'VIGIE_VAPID_PUBLIC_KEY',
		'VIGIE_VAPID_PRIVATE_KEY',
		'VIGIE_VAPID_SUBJECT',
		'VIGIE_PUSH_EXTRA_HOSTS',
		'ORIGIN'
	]) {
		Object.defineProperty(out, name, { enumerable: true, get: () => env[name] });
	}
	return out;
});

const T0 = Date.UTC(2026, 11, 20, 12, 0, 0);

function warnings(nowS: number, coverage?: object[]) {
	return {
		type: 'FeatureCollection',
		metadata: { server_utc: nowS, coverage },
		features: [
			{
				type: 'Feature',
				id: 'meteoalarm:fresh-1',
				geometry: null,
				properties: {
					source: 'meteoalarm',
					country: 'FR',
					identifier: '2.49.0.0.250.0.FR.fresh',
					level: 'YELLOW',
					phenomenon: 'wind',
					event: 'Wind warning',
					expires_utc: nowS + 86_400,
					ends_utc: null,
					texts: [],
					area: { description: 'Haute-Corse' }
				}
			}
		]
	};
}

describe('collectAlerts with maxAgeMs', () => {
	const asked: string[] = [];
	const count = (part: string) => asked.filter((u) => u.includes(part)).length;

	beforeEach(() => {
		// The site's cache takes Date.now when its module loads: the fake clock comes first, then the modules.
		vi.useFakeTimers({ toFake: ['Date'] });
		vi.setSystemTime(T0);
		vi.resetModules();
		env.VIGIE_API_URL = 'https://api.vigie.example.org';
		asked.length = 0;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL) => {
				const s = String(url);
				asked.push(s);
				if (s.includes('/v1/geojson/hazards')) {
					return Response.json({ type: 'FeatureCollection', metadata: {}, features: [] });
				}
				if (s.includes('/v1/vigilances/countries')) {
					return Response.json([{ country: 'FR', sources: ['meteoalarm'] }]);
				}
				if (s.includes('/v1/vigilances.geojson')) {
					return Response.json(warnings(Math.floor(Date.now() / 1000)));
				}
				return new Response(null, { status: 404 });
			})
		);
	});

	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('reads the warnings again when the copy is older than the loop allows, within their TTL', async () => {
		const { collectAlerts } = await import('./notify');
		const loop = { maxAgeMs: 60_000 };

		const first = await collectAlerts(['FR'], new Date(), loop);
		expect(first.alerts).toHaveLength(1);
		expect(first.complete).toBe(true);
		expect(count('/v1/vigilances.geojson')).toBe(1);
		expect(count('/v1/geojson/hazards')).toBe(1);

		// 50 s later the copies are younger than the loop allows: no request.
		vi.setSystemTime(T0 + 50_000);
		await collectAlerts(['FR'], new Date(), loop);
		expect(count('/v1/vigilances.geojson')).toBe(1);
		expect(count('/v1/geojson/hazards')).toBe(1);

		// 110 s after the first read the warnings are within their TTL (120 s): a page keeps them...
		vi.setSystemTime(T0 + 110_000);
		await collectAlerts(['FR'], new Date());
		expect(count('/v1/vigilances.geojson')).toBe(1);

		// ...and the loop reads them again.
		const later = await collectAlerts(['FR'], new Date(), loop);
		expect(later.alerts).toHaveLength(1);
		expect(count('/v1/vigilances.geojson')).toBe(2);
	});
});

describe('collectAlerts says whether the source of a warning was read again', () => {
	let coverage: object[] | undefined;
	let down = false;

	beforeEach(() => {
		vi.useFakeTimers({ toFake: ['Date'] });
		vi.setSystemTime(T0);
		vi.resetModules();
		env.VIGIE_API_URL = 'https://api.vigie.example.org';
		down = false;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL) => {
				const s = String(url);
				if (s.includes('/v1/geojson/hazards'))
					return Response.json({ type: 'FeatureCollection', metadata: {}, features: [] });
				if (s.includes('/v1/vigilances/countries'))
					return Response.json([{ country: 'FR', sources: ['meteoalarm'] }]);
				if (s.includes('/v1/vigilances.geojson') && !down)
					return Response.json(warnings(Math.floor(Date.now() / 1000), coverage));
				return new Response(null, { status: 503 });
			})
		);
	});

	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	const line = (status: string, source = 'meteoalarm') => ({ source, country: 'FR', status });
	it.each([
		['its source answered', [line('ok'), line('unavailable', 'vigicrues')], true],
		['the API serves an old copy of it', [line('stale'), line('ok', 'vigicrues')], false],
		['one of its services did not answer', [line('ok'), line('unavailable')], false],
		['the API says nothing of it', undefined, false]
	])('%s', async (_, given, expected) => {
		coverage = given;
		const { collectAlerts } = await import('./notify');
		const { alerts } = await collectAlerts(['FR'], new Date(), { maxAgeMs: 60_000 });
		expect(alerts.map((a) => a.reread)).toEqual([expected]);
	});

	it.each([
		['answered', line('ok'), false],
		['has a copy of two hours', { ...line('stale'), fetched_age_s: 2 * 3600 }, false],
		['has a copy of four hours', { ...line('stale'), fetched_age_s: 4 * 3600 }, true],
		// A department missing from the map: the others were read a minute ago.
		['answered just now, but for a part', { ...line('stale'), fetched_age_s: null, copy_age_s: 60 }, false],
		['lacked a part four hours ago', { ...line('stale'), fetched_age_s: null, copy_age_s: 4 * 3600 }, true],
		['lacks a part, of an age it does not say', { ...line('stale'), fetched_age_s: null }, true]
	])('the warning is an old one or not when its source %s', async (_, given, expected) => {
		coverage = [given];
		const { collectAlerts } = await import('./notify');
		const { alerts } = await collectAlerts(['FR'], new Date(), { maxAgeMs: 60_000 });
		expect(alerts.map((x) => x.old)).toEqual([expected]);
	});

	it('the rivers alone were not read: the country was, and their own warnings are not over', async () => {
		const { collectAlerts } = await import('./notify');
		const unread = async (given: object[], minutes: number) => {
			coverage = given;
			vi.setSystemTime(T0 + minutes * 60_000);
			return (await collectAlerts(['FR'], new Date(), { maxAgeMs: 60_000 })).unread;
		};
		expect(await unread([line('ok'), line('ok', 'vigicrues')], 0)).toEqual([]);
		expect(await unread([line('ok'), line('unavailable', 'vigicrues')], 5)).toEqual(['FR:vigicrues']);
		expect(await unread([line('unavailable'), line('unavailable', 'vigicrues')], 10)).toEqual(['FR']);
	});

	it('the site serves its own last copy, the API being away', async () => {
		coverage = [line('ok')];
		const { collectAlerts } = await import('./notify');
		const loop = { maxAgeMs: 60_000 };
		expect((await collectAlerts(['FR'], new Date(), loop)).alerts[0].reread).toBe(true);
		down = true;
		vi.setSystemTime(T0 + 120_000);
		const lately = await collectAlerts(['FR'], new Date(), loop);
		expect(lately.alerts[0]).toMatchObject({ reread: false, old: false });
		expect(lately.unread).toEqual([]);
		// Four hours later, the same copy is an old one.
		vi.setSystemTime(T0 + 4 * 3_600_000);
		const late = await collectAlerts(['FR'], new Date(), loop);
		expect(late.alerts.every((a) => a.old)).toBe(true);
		expect(late.unread).toEqual(['FR']);
	});
});
