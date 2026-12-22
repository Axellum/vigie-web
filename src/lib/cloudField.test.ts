import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
	cloudCoordinates,
	cloudFieldFromApi,
	cloudFieldImagePath,
	cloudLevelFrom,
	cloudRunLabel,
	type CloudField
} from './cloudField';
import { cloudTimes, frameAt, parseCloudChoice } from './cloudFieldLayer.svelte';

const fixture = JSON.parse(
	readFileSync(join(import.meta.dirname, '../../e2e/fixtures/cloud-field.json'), 'utf-8')
);

describe('cloudFieldFromApi', () => {
	const level = fixture.levels[0];

	it('reads the recorded answer, its frames sorted and proxied through the site', () => {
		const field = cloudFieldFromApi(fixture) as CloudField;
		expect(field.status).toBe('ok');
		expect(field.level).toBe('france');
		expect(field.model).toBe('AROME');
		expect(field.minZoom).toBe(5);
		expect(field.bounds).toEqual([-6.5, 42.5, 4.5, 49.5]);
		expect(field.runUtc).toBe(level.run_utc);
		expect(field.frames.map((f) => f.stamp)).toEqual([
			'2026112922-2026112915',
			'2026113001-2026112915',
			'2026113004-2026112915'
		]);
		expect(field.frames[0].url).toBe('/data/cloud-field/france/2026112922-2026112915.png');
		expect(field.frames[0].leadHours).toBe(7);
		expect(field.frames[0].sizeBytes).toBeGreaterThan(0);
		expect(field.attribution).toContain('Météo-France');
		expect(field.note).toContain('not an observation');
	});

	it('says the list is incomplete only when the API says so (an API that does not say it is read as complete)', () => {
		expect(cloudFieldFromApi(fixture)?.complete).toBe(true);
		expect(cloudFieldFromApi({ ...fixture, complete: false })?.complete).toBe(false);
	});

	it('says off for an API that has none, and refuses an answer it cannot read', () => {
		expect(cloudFieldFromApi({ status: 'not_configured', levels: [] })?.status).toBe('off');
		expect(cloudFieldFromApi({ status: 'weird' })).toBeNull();
		expect(cloudFieldFromApi('nope')).toBeNull();
	});

	it('is unavailable without a usable grid, frame or box, never inventing one', () => {
		const withLevel = (patch: Record<string, unknown>) =>
			cloudFieldFromApi({ ...fixture, levels: [{ ...level, ...patch }] });
		expect(withLevel({ frames: [] })?.status).toBe('unavailable');
		expect(withLevel({ frames: [{ stamp: '../../etc', valid_utc: 1, url: '/x.png' }] })?.status).toBe(
			'unavailable'
		);
		const noBox = withLevel({ bounds: [1, 2, 3] });
		expect(noBox?.status).toBe('unavailable');
		expect(noBox?.bounds).toBeNull();
		expect(withLevel({ id: 'mars' })?.status).toBe('unavailable');
		expect(cloudFieldFromApi({ ...fixture, status: 'unavailable', levels: [] })?.status).toBe('unavailable');
	});

	it('only proxies the grids it knows', () => {
		expect(cloudLevelFrom('france')).toBe('france');
		expect(cloudLevelFrom('../world')).toBeNull();
	});
});

describe('frameAt', () => {
	const field = cloudFieldFromApi(fixture) as CloudField;
	const [a, b, c] = field.frames;

	it('shows the image of the hour, as every layer of the map chooses its own', () => {
		expect(cloudTimes(field)).toEqual([a.validUtc, b.validUtc, c.validUtc]);
		expect(frameAt(field, a.validUtc)).toBe(a);
		expect(frameAt(field, a.validUtc + 1800)).toBe(a);
		expect(frameAt(field, b.validUtc - 1799)).toBe(b);
		expect(frameAt(field, c.validUtc + 1800)).toBe(c);
	});

	it('shows nothing more than half an hour from an image, outside the forecast or without data', () => {
		expect(frameAt(field, a.validUtc + 3600)).toBeNull();
		expect(frameAt(field, a.validUtc - 1801)).toBeNull();
		expect(frameAt(field, c.validUtc + 1801)).toBeNull();
		expect(frameAt(null, a.validUtc)).toBeNull();
		expect(frameAt({ ...field, status: 'off' }, a.validUtc)).toBeNull();
		expect(frameAt(field, NaN)).toBeNull();
		expect(cloudTimes(null)).toEqual([]);
	});
});

describe('helpers', () => {
	it('puts the corners as MapLibre wants them, NW first', () => {
		expect(cloudCoordinates([-6.5, 42.5, 4.5, 49.5])).toEqual([
			[-6.5, 49.5],
			[4.5, 49.5],
			[4.5, 42.5],
			[-6.5, 42.5]
		]);
		expect(cloudCoordinates([-10, -89, 10, 89])[0][1]).toBeCloseTo(85.051129);
	});

	it('names the proxy path and the run', () => {
		expect(cloudFieldImagePath('france', '2026112922-2026112915')).toBe(
			'/data/cloud-field/france/2026112922-2026112915.png'
		);
		expect(cloudRunLabel('fr', fixture.levels[0].run_utc, 'Europe/Paris')).toBe('29/11 à 16\u00a0h');
		expect(cloudRunLabel('en', fixture.levels[0].run_utc, 'UTC')).toBe('29/11, 15:00');
	});

	it('keeps the choice of the layer and its tiers, everything on but the layer by default', () => {
		expect(parseCloudChoice(null)).toEqual({ on: false, tiers: { low: true, medium: true, high: true } });
		expect(parseCloudChoice('{"on":true,"tiers":{"medium":false}}')).toEqual({
			on: true,
			tiers: { low: true, medium: false, high: true }
		});
		expect(parseCloudChoice('garbage').on).toBe(false);
	});
});
