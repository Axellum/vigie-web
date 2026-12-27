import { beforeEach, describe, expect, it, vi } from 'vitest';
import { warningsFromApi } from '#lib/transform.js';
import { warningAlerts } from './notify';

const read = vi.hoisted(() => ({ getWarnings: vi.fn() }));
vi.mock('#lib/server/vigie.js', async (original) => ({ ...(await original<object>()), ...read }));

const NOW = new Date('2026-12-27T12:00:00Z');
const S = NOW.getTime() / 1000;

interface Given {
	id: string;
	identifier: string;
	source: string;
	level?: string;
	area?: string | null;
	code?: string;
	phenomenon?: string;
	expires?: number | null;
}
/** The answer of the API, as it gives it. */
const answer = (cc: string, ...given: Given[]) =>
	warningsFromApi(cc, {
		type: 'FeatureCollection',
		metadata: { server_utc: S },
		features: given.map((g) => ({
			type: 'Feature',
			id: g.id,
			geometry: null,
			properties: {
				identifier: g.identifier,
				source: g.source,
				level: g.level ?? 'ORANGE',
				phenomenon: g.phenomenon ?? 'flood',
				area: { description: g.area ?? null, geocodes: g.code ? [{ value: g.code }] : [] },
				expires_utc: g.expires ?? null
			}
		}))
	});

/** Opens the address of the message told from `before`, once the API answers `after`: the warning shown, or the status. */
async function opened(cc: string, before: Given, ...after: Given[]) {
	const [told] = warningAlerts(answer(cc, before).data, NOW);
	const url = new URL(told.url, 'http://site.test');
	read.getWarnings.mockResolvedValue({ value: answer(cc, ...after), stale: false, fetchedAt: NOW.getTime() });
	const { load } = await import('../../routes/warning/[cc]/[id]/+page.server');
	const [, , country, id] = url.pathname.split('/');
	try {
		const data = await load({
			params: { cc: country, id: decodeURIComponent(id) },
			url,
			setHeaders: () => {}
		} as never);
		const { detail } = data as { detail: { identifier: string; level: string } };
		return `${detail.identifier} ${detail.level}`;
	} catch (e) {
		return (e as { status: number }).status;
	}
}

const flood = (bulletin: string, more: Partial<Given> = {}): Given => ({
	id: 'vigicrues:AG12',
	identifier: `${bulletin}:AG12`,
	source: 'vigicrues',
	area: 'Adour',
	code: 'AG12',
	...more
});
const wind = (stamp: string, more: Partial<Given> = {}): Given => ({
	id: `meteofrance:64:1:${stamp}`,
	identifier: `MF-VIGILANCE-64-1-${stamp}`,
	source: 'meteofrance',
	area: 'Pyrénées-Atlantiques',
	code: 'FR-64',
	phenomenon: 'wind',
	expires: S + 6 * 3600,
	...more
});

describe('the address of a message, opened after the next bulletin', () => {
	beforeEach(() => {
		vi.useFakeTimers({ toFake: ['Date'], now: NOW });
		return () => vi.useRealTimers();
	});

	it('overseas, shows the cyclone of the next bulletin, not the wind of the same island', async () => {
		const reunion = (number: number, stamp: string): Given => ({
			id: `meteofrance:974:${number}:${stamp}`,
			identifier: `MF-VIGILANCE-974-${number}-${stamp}`,
			source: 'meteofrance',
			level: 'RED',
			area: 'La Réunion',
			phenomenon: 'wind',
			expires: S + number * 3600
		});
		expect(await opened('RE', reunion(10, 'a'), reunion(1, 'b'), reunion(10, 'b'))).toBe(
			'MF-VIGILANCE-974-10-b RED'
		);
	});

	it('shows the bulletin that replaced it, whatever its level', async () => {
		expect(await opened('FR', flood('1'), flood('1'))).toBe('1:AG12 ORANGE');
		expect(await opened('FR', flood('1'), flood('2', { level: 'YELLOW' }))).toBe('2:AG12 YELLOW');
		expect(await opened('FR', flood('1', { area: null }), flood('2', { area: null }))).toBe('2:AG12 ORANGE');
		expect(await opened('FR', wind('a'), wind('b'))).toBe('MF-VIGILANCE-64-1-b ORANGE');
	});

	it('shows the same warning from the source that stands in for it', async () => {
		const copy = wind('x', {
			id: 'meteoalarm:9:0',
			identifier: '2.49.0.0.250.0.FR.9',
			source: 'meteoalarm',
			code: 'FR712'
		});
		expect(await opened('FR', wind('a'), copy)).toBe('2.49.0.0.250.0.FR.9 ORANGE');
	});

	it('shows the strongest one in force', async () => {
		const over = wind('over', { level: 'RED', expires: S });
		expect(await opened('FR', wind('a'), over, wind('b', { level: 'YELLOW' }), wind('c'))).toBe(
			'MF-VIGILANCE-64-1-c ORANGE'
		);
	});

	it('is gone once nothing of it is left, and never shows another place or another phenomenon', async () => {
		expect(await opened('FR', wind('a'))).toBe(410);
		expect(await opened('FR', wind('a'), wind('b', { level: 'GREEN' }))).toBe(410);
		expect(await opened('FR', wind('a'), wind('b', { area: 'Landes', code: 'FR-40' }))).toBe(410);
		expect(await opened('FR', wind('a'), wind('b', { phenomenon: 'snow-ice' }))).toBe(410);
		expect(await opened('FR', flood('1'), flood('2', { id: 'vigicrues:AG13' }))).toBe(410);
	});

	it('shows the first to end of two of one colour, and the bulletin of the address while it is listed', async () => {
		const later = wind('later', { expires: S + 9 * 3600 });
		expect(await opened('FR', wind('a'), later, wind('b'))).toBe('MF-VIGILANCE-64-1-b ORANGE');
		const today = wind('a', { level: 'YELLOW' });
		expect(await opened('FR', today, today, wind('tomorrow'))).toBe('MF-VIGILANCE-64-1-a YELLOW');
	});

	it('does not take one place for another of the same name', async () => {
		const teslin = (id: string, code: string, more: Partial<Given> = {}): Given => ({
			id,
			identifier: id,
			source: 'eccc',
			area: 'Teslin',
			phenomenon: 'wind',
			code,
			...more
		});
		const yukon = teslin('y1', 'fea1-2441', { level: 'RED' });
		expect(await opened('CA', teslin('b1', 'fea1-2418'), yukon)).toBe(410);
		expect(await opened('CA', teslin('b1', 'fea1-2418'), yukon, teslin('b2', 'fea1-2418'))).toBe('b2 ORANGE');
	});

	it('does not take one danger for another where the source names neither', async () => {
		const fog = { id: 'n:1', identifier: 'n1', source: 'noaa_nws', area: 'Harris, TX', phenomenon: 'other' };
		expect(await opened('US', fog, { ...fog, id: 'n:2', identifier: 'n2' })).toBe(410);
	});
});

it('an address with no mark, or an unknown one, is as before', async () => {
	read.getWarnings.mockResolvedValue({ value: answer('FR', flood('2')), stale: false, fetchedAt: 0 });
	const { load } = await import('../../routes/warning/[cc]/[id]/+page.server');
	for (const query of ['', '?thread=', '?thread=0123456789abcdef'])
		await expect(async () =>
			load({
				params: { cc: 'fr', id: '1:AG12~AG12' },
				url: new URL(`http://site.test/warning/fr/x${query}`),
				setHeaders: () => {}
			} as never)
		).rejects.toMatchObject({ status: 410 });
});
