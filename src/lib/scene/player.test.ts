// @vitest-environment node
// The player on a canvas that only notes what is laid on it: the mountain never leaves the screen, whatever is asked and when.
import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BEACHES } from './beaches';
import { playBeach, playMountain, type BeachAsk, type MountainAsk } from './play';
import { SCENES } from './scenes';

const read = (path: string) => readFileSync(new URL(path, import.meta.url));
const FILE = read('./place/views/la-clusaz.bin');
const scene = SCENES.find((s) => s.file === 'la-clusaz')!;

let clock = 0;
let box = { width: 160, height: 100 };
let frames: ((now: number) => void)[] = [];
let seen: (entries: { isIntersecting: boolean }[]) => void = () => {};
let pictures: Picture[] = [];
/** What the last frame laid down: the picture and how opaque. */
let laid: { picture: Picture; share: number }[] = [];

class Picture {
	open = true;
	constructor(
		readonly width: number,
		readonly height: number
	) {
		pictures.push(this);
	}
	close() {
		this.open = false;
	}
}
/** A context that takes everything; the one of the page notes the pictures laid down. */
function context(page: boolean) {
	const state: Record<string, unknown> = { globalAlpha: 1 };
	const gradient = { addColorStop() {} };
	return new Proxy(state, {
		get(_, key: string) {
			if (key === 'globalAlpha') return state[key];
			if (key === 'drawImage')
				return (picture: Picture) => {
					// Never a picture given back; the canvas two hours are mixed on is none.
					expect(picture.open).not.toBe(false);
					if (page) laid.push({ picture, share: state.globalAlpha as number });
				};
			return () => gradient;
		},
		set(_, key: string, value) {
			state[key] = value;
			return true;
		}
	});
}
const canvas = () => {
	const own = context(true);
	return {
		width: 0,
		height: 0,
		getContext: () => own,
		getBoundingClientRect: () => box
	} as unknown as HTMLCanvasElement;
};

beforeEach(() => {
	clock = 0;
	box = { width: 160, height: 100 };
	frames = [];
	pictures = [];
	laid = [];
	vi.stubGlobal('window', { devicePixelRatio: 1 });
	vi.stubGlobal('requestAnimationFrame', (f: (now: number) => void) => frames.push(f));
	vi.stubGlobal('cancelAnimationFrame', () => (frames = []));
	vi.stubGlobal('Path2D', class {});
	vi.stubGlobal(
		'ImageData',
		class {
			constructor(
				readonly data: Uint8ClampedArray,
				readonly width: number,
				readonly height: number
			) {}
		}
	);
	vi.stubGlobal(
		'IntersectionObserver',
		class {
			constructor(f: typeof seen) {
				seen = f;
			}
			observe() {}
			disconnect() {}
		}
	);
	vi.stubGlobal(
		'OffscreenCanvas',
		class {
			constructor(
				readonly width: number,
				readonly height: number
			) {}
			getContext = () => context(false);
			transferToImageBitmap = () => new Picture(this.width, this.height);
		}
	);
	// No worker here: the mountain is lit on the page.
	vi.stubGlobal('Worker', undefined);
	vi.stubGlobal('fetch', async () => new Response(new Uint8Array(FILE)));
	vi.spyOn(performance, 'now').mockImplementation(() => clock);
});
afterEach(() => {
	vi.unstubAllGlobals();
	vi.restoreAllMocks();
});

const ask = (hour: number): MountainAsk => ({
	t: Date.parse('2026-12-21T09:30:00Z') / 1000 + hour * 3600,
	offsetS: 3600,
	weather: { known: true, cloud: 0.2, rain: 0, snow: 0, storm: false, fog: false, windKmh: 5 },
	snowFromM: 1000
});
const open = async (still = false) => {
	const failed = vi.fn();
	const player = await playMountain(canvas(), scene, still, { painted: () => {}, failed });
	return {
		player,
		failed,
		async show(hour: number) {
			laid = [];
			player.show(ask(hour));
			await new Promise((done) => setTimeout(done));
			await vi.waitFor(() => expect(failed).not.toHaveBeenCalled());
		}
	};
};
/** A frame of the screen, some time later. */
const frame = (ms: number) => {
	clock += ms;
	laid = [];
	const due = frames;
	frames = [];
	for (const f of due) f(clock);
};
/** The mountain is the one picture as wide and as high as the drawing: how much of it the last frame shows. */
const mountains = () =>
	laid.filter(({ picture }) => picture.width === box.width && picture.height === box.height);

describe('a scene on the screen', () => {
	it('stays there when the hour it shows is asked again, as the clock of the page does each minute', async () => {
		const { show } = await open();
		await show(0);
		frame(33);
		expect(mountains()).toMatchObject([{ share: 1 }]);
		const [{ picture }] = mountains();
		await show(0);
		for (let i = 0; i < 12; i++) {
			frame(33);
			expect(mountains()).toEqual([{ picture, share: 1 }]);
		}
	});

	it('goes from an hour to another over the first one, and back without a jump', async () => {
		const { show } = await open();
		await show(0);
		frame(33);
		const morning = mountains()[0].picture;
		await show(3);
		frame(100);
		const [under, over] = mountains();
		expect(under).toEqual({ picture: morning, share: 1 });
		expect(over.share).toBeGreaterThan(0);
		expect(over.share).toBeLessThan(0.5);
		// Back to the morning before the afternoon was there: the same mixture, the other way round.
		await show(0);
		const [below, above] = mountains();
		expect(below).toEqual({ picture: over.picture, share: 1 });
		expect(above.picture).toBe(morning);
		expect(above.share).toBeCloseTo(1 - over.share, 5);
		frame(400);
		expect(mountains()).toEqual([{ picture: morning, share: 1 }]);
	});

	it('paints not a pixel more than its canvas', async () => {
		// 385 pixels come back as 700.0000000000001 points, then as a hair over 385 pixels.
		box = { width: 385, height: 220 };
		const { show } = await open(true);
		await show(0);
		expect(mountains()).toHaveLength(1);
	});

	it('stops off the screen and starts again, even told of both at once', async () => {
		const { show } = await open();
		await show(0);
		seen([{ isIntersecting: false }]);
		expect(frames).toHaveLength(0);
		seen([{ isIntersecting: false }, { isIntersecting: true }]);
		expect(frames).toHaveLength(1);
	});

	it('gives every picture back when it closes', async () => {
		const { player, show } = await open();
		for (const hour of [0, 1, 2, 3, 4, 1]) {
			await show(hour);
			frame(400);
		}
		expect(pictures.filter((p) => p.open).length).toBeLessThan(pictures.length);
		player.close();
		expect(pictures.filter((p) => p.open)).toEqual([]);
	});
});

describe('a beach on the screen', () => {
	const biarritz = BEACHES.find((b) => b.file === 'biarritz')!;
	const beachAsk = (hour: number, waveM: number | null = 1.5): BeachAsk => {
		const { t, offsetS, weather } = ask(hour);
		return { t, offsetS, weather, waveM, periodS: waveM == null ? null : 10 };
	};
	const openBeach = async (still: boolean, beach: Parameters<typeof playBeach>[1], path: string) => {
		const file = read(path);
		vi.stubGlobal('fetch', async () => new Response(new Uint8Array(file)));
		const failed = vi.fn();
		const player = await playBeach(canvas(), beach, still, { painted: () => {}, failed });
		return {
			player,
			async show(wanted: BeachAsk) {
				laid = [];
				player.show(wanted);
				await new Promise((done) => setTimeout(done));
				await vi.waitFor(() => expect(failed).not.toHaveBeenCalled());
			}
		};
	};
	const brittany = { kind: 'bretagne', lat: 47.6, lon: -3 } as const,
		plain = { kind: 'sand', lat: 49.3, lon: -1.65 } as const;

	it.each([
		['its own view', biarritz, './place/views/biarritz.bin'],
		['that of its coast', brittany, './place/views/bretagne.bin'],
		['a made-up one', plain, './kinds/sand.bin']
	])('lays its land, then what stands on its sand: %s', async (_, beach, path) => {
		const { show } = await openBeach(true, beach, path);
		await show(beachAsk(0));
		expect(mountains()).toHaveLength(2);
		expect(mountains().every(({ share }) => share === 1)).toBe(true);
	});

	it('is drawn too when its waves are not known, and gives every picture back', async () => {
		const { player, show } = await openBeach(false, biarritz, './place/views/biarritz.bin');
		await show(beachAsk(0, null));
		frame(33);
		expect(mountains()).toHaveLength(2);
		for (const hour of [6, 12, 18]) {
			await show(beachAsk(hour));
			frame(100);
			frame(400);
		}
		player.close();
		expect(pictures.filter((p) => p.open)).toEqual([]);
	});
});

describe('a mountain nobody drew', () => {
	it.each([
		['of its range', 'vosges', './place/views/vosges.bin', 1],
		['made up', 'gentle', './kinds/gentle.bin', 1]
	] as const)('has another one, %s', async (_, kind, path, layers) => {
		const file = read(path);
		vi.stubGlobal('fetch', async () => new Response(new Uint8Array(file)));
		const failed = vi.fn();
		const player = await playMountain(canvas(), { kind, lat: 48, lon: 7 }, true, {
			painted: () => {},
			failed
		});
		player.show(ask(0));
		await new Promise((done) => setTimeout(done));
		expect(failed).not.toHaveBeenCalled();
		// The front of a made-up one is a picture of its own, lower than the drawing.
		expect(mountains()).toHaveLength(layers);
		player.close();
		expect(pictures.filter((p) => p.open)).toEqual([]);
	});
});
