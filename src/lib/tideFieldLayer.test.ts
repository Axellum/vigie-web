import type { Map as MlMap } from 'maplibre-gl';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Box } from './geo';
import type { TideFieldMeta } from './tideField';
import type { TideScene } from './tideFieldPainter';
import { TideFieldLayer } from './tideFieldLayer.svelte';
import { TIDE_PORTS } from './tidePorts';

// The painter is a list of the scenes it was given: what is drawn is checked in tideDraw.test.ts.
const painted = vi.hoisted(() => ({ scenes: [] as unknown[], cleared: 0 }));
vi.mock('./tideFieldPainter', () => ({
	TideFieldPainter: class {
		attach() {}
		detach() {}
		clear() {
			painted.cleared++;
		}
		get drawn() {
			return painted.scenes.length > 0;
		}
		draw(scene: unknown) {
			painted.scenes.push(scene);
		}
	}
}));
vi.mock('./tideField', async (real) => ({
	...(await real<typeof import('./tideField')>()),
	parseVtid: () => ({ grid: true })
}));

const START = Date.UTC(2026, 11, 22, 9) / 1000;
const meta = {
	version: 'v1',
	referenceUtc: START,
	validWindowDays: 7,
	latBounds: [-80, 80]
} as TideFieldMeta;
/** A map that stands over a box: all the layer reads of it here. */
const mapOver = ([west, south, east, north]: Box) =>
	({
		getBounds: () => ({
			getWest: () => west,
			getSouth: () => south,
			getEast: () => east,
			getNorth: () => north
		})
	}) as unknown as MlMap;
const FRANCE: Box = [-6, 42, 3, 51];
const scenes = () => painted.scenes as TideScene[];
const last = () => scenes()[scenes().length - 1];

describe('the map of the tides, as the time goes', () => {
	let asked: string[];
	let portsAnswer: () => Response;
	let metaAnswer: () => Response;
	let layer: TideFieldLayer;

	beforeEach(async () => {
		vi.useFakeTimers({ now: START * 1000 });
		painted.scenes.length = 0;
		asked = [];
		metaAnswer = () => Response.json(meta);
		portsAnswer = () =>
			Response.json({
				ports: TIDE_PORTS.map(({ id }) => ({ id, extremes: [] })),
				gaps: [],
				coefficients: [],
				attributions: []
			});
		vi.stubGlobal('requestAnimationFrame', (then: FrameRequestCallback) =>
			setTimeout(() => then(performance.now()), 16)
		);
		vi.stubGlobal('cancelAnimationFrame', clearTimeout);
		vi.stubGlobal('matchMedia', () => ({ matches: false }));
		vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {}, removeItem: () => {} });
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				asked.push(url.split('?')[0]);
				if (url === '/data/tide-field.json') return metaAnswer();
				if (url === '/data/tide-ports.json') return portsAnswer();
				return new Response(new ArrayBuffer(8));
			})
		);
		layer = new TideFieldLayer();
		layer.attach(mapOver(FRANCE), {} as typeof import('maplibre-gl'));
		layer.move(FRANCE);
		layer.on = true;
		// The painter and the readings, one after the other.
		await vi.waitFor(() => expect(scenes().length).toBeGreaterThan(0));
		await vi.advanceTimersByTimeAsync(0);
	});
	afterEach(() => {
		layer.destroy();
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('follows the clock while it shows "now", with nothing touched', async () => {
		expect(last()).toMatchObject({ present: true, portsT: START });
		await vi.advanceTimersByTimeAsync(60_000);
		layer.sync();
		expect(last()).toMatchObject({ present: true, t: START + 60, portsT: START + 60 });
		// Three hours later its constants are asked again: answered or not, the picture is that of the hour.
		metaAnswer = () => new Response(null, { status: 502 });
		await vi.advanceTimersByTimeAsync(3 * 3600_000);
		layer.sync();
		await vi.advanceTimersByTimeAsync(0);
		expect(last()).toMatchObject({ present: true, t: START + 60 + 3 * 3600, portsT: START + 60 + 3 * 3600 });
	});

	it('asks the ports of the first view without waiting for the page to say where the map is', async () => {
		const ports = () => asked.filter((u) => u === '/data/tide-ports.json').length;
		asked.length = 0;
		const first = new TideFieldLayer();
		// The page before its map: the tides are on, and it has no view to give.
		first.move(null);
		first.on = true;
		await vi.advanceTimersByTimeAsync(0);
		expect(first.near).toHaveLength(0);
		expect(ports()).toBe(0);
		first.attach(mapOver(FRANCE), {} as typeof import('maplibre-gl'));
		await vi.advanceTimersByTimeAsync(0);
		expect(first.near.length).toBeGreaterThan(0);
		expect(first.ports).not.toBeNull();
		expect(ports()).toBe(1);
		// Said again by the page once the base map is there: nothing more is asked.
		first.move(null);
		expect(first.near.length).toBeGreaterThan(0);
		first.move(FRANCE);
		await vi.advanceTimersByTimeAsync(0);
		expect(ports()).toBe(1);
		// Another style of the map (the theme): the view the page gave since stays.
		first.move([-160, -30, -140, -10]);
		first.attach(mapOver(FRANCE), {} as typeof import('maplibre-gl'));
		expect(first.near).toHaveLength(0);
		first.destroy();
	});

	it('runs from one hour to the next, and a reading meanwhile does not stop it', async () => {
		layer.setPlaying(true);
		layer.setTime(START + 3600);
		const from = scenes().length;
		await vi.advanceTimersByTimeAsync(300);
		layer.sync();
		await vi.advanceTimersByTimeAsync(300);
		const run = scenes().slice(from);
		expect(run.length).toBeGreaterThan(20);
		expect(run.every((s) => s.running)).toBe(true);
		const times = run.map((s) => s.t);
		expect([...times].sort((a, b) => a - b)).toEqual(times);
		expect(times[0]).toBeLessThan(START + 600);
		// The ports already say the hour the picture goes to.
		expect(run[0].portsT).toBe(START + 3600);
		await vi.advanceTimersByTimeAsync(300);
		expect(last().t).toBe(START + 3600);
		layer.setPlaying(false);
		expect(last()).toMatchObject({ t: START + 3600, running: false });
	});

	it('jumps to an instant many tides away', () => {
		const before = scenes().length;
		layer.setTime(START + 3 * 86_400);
		expect(scenes()).toHaveLength(before + 1);
		expect(last()).toMatchObject({ t: START + 3 * 86_400, running: false });
	});

	it('draws nothing past what the model holds', () => {
		const cleared = painted.cleared;
		layer.setTime(START + 8 * 86_400);
		expect(layer.reaches).toBe(false);
		expect(painted.cleared).toBeGreaterThan(cleared);
	});

	it('asks the ports again every ten minutes, and a minute after a failure', async () => {
		const ports = () => asked.filter((u) => u === '/data/tide-ports.json').length;
		expect(ports()).toBe(1);
		await vi.advanceTimersByTimeAsync(5 * 60_000);
		layer.sync();
		expect(ports()).toBe(1);
		portsAnswer = () => new Response(null, { status: 502 });
		await vi.advanceTimersByTimeAsync(6 * 60_000);
		layer.sync();
		await vi.advanceTimersByTimeAsync(0);
		expect(ports()).toBe(2);
		expect(layer.portsStatus).toBe('failed');
		// What was read stays: the hours of a tide do not change.
		expect(layer.ports).not.toBeNull();
		await vi.advanceTimersByTimeAsync(61_000);
		layer.sync();
		expect(ports()).toBe(3);
	});
});
