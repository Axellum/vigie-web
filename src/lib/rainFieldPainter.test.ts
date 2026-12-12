import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { RainFieldOnMap } from './rainField';
import { RainFieldPainter } from './rainFieldPainter';

// Stand-ins for the browser: an image that fails for the addresses the site does not have, a page that can be hidden, and
// canvases that draw nothing.
const asked: string[] = [];
const gone = new Set<string>();

class FakeImage {
	decoding = '';
	fetchPriority = '';
	naturalWidth = 4;
	naturalHeight = 4;
	#src = '';
	get src() {
		return this.#src;
	}
	set src(url: string) {
		this.#src = url;
		asked.push(url);
	}
	decode() {
		return gone.has(this.#src) ? Promise.reject(new Error('404')) : Promise.resolve();
	}
}

class FakeDocument extends EventTarget {
	hidden = false;
	show(visible: boolean) {
		this.hidden = !visible;
		this.dispatchEvent(new Event('visibilitychange'));
	}
	createElement() {
		return { width: 0, height: 0, getContext: () => null };
	}
}

const layer = (
	level: RainFieldOnMap['level'],
	url: string,
	bounds: RainFieldOnMap['bounds']
): RainFieldOnMap => ({
	id: `rain-field-${level}-${url.split('/').pop()?.replace('.png', '')}`,
	level,
	url,
	coordinates: [
		[bounds[0], bounds[3]],
		[bounds[2], bounds[3]],
		[bounds[2], bounds[1]],
		[bounds[0], bounds[1]]
	],
	bounds,
	attribution: ''
});

const WORLD = '/data/rain-field/world/2026121215-2026121206.png';
const PI = '/data/rain-field/france_pi/202612121230-2026121210.png';
const PI_NEXT = '/data/rain-field/france_pi/202612121330-2026121212.png';
const world = layer('world', WORLD, [-180, -85, 180, 85]);
const pi = layer('france_pi', PI, [-6, 41, 10, 52]);
const piNext = layer('france_pi', PI_NEXT, [-6, 41, 10, 52]);
const count = (url: string) => asked.filter((u) => u === url).length;

describe('the forecast rain when an image is missing', () => {
	let doc: FakeDocument;
	beforeEach(() => {
		vi.useFakeTimers();
		asked.length = 0;
		gone.clear();
		gone.add(PI);
		doc = new FakeDocument();
		vi.stubGlobal('document', doc);
		vi.stubGlobal('Image', FakeImage);
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('asks it again a few times, ever more spaced, then no more', async () => {
		const painter = new RainFieldPainter(() => {});
		painter.want([pi]);
		await vi.advanceTimersByTimeAsync(0);
		expect(count(PI)).toBe(1);
		await vi.advanceTimersByTimeAsync(20_000);
		expect(count(PI)).toBe(2);
		await vi.advanceTimersByTimeAsync(60_000);
		expect(count(PI)).toBe(3);
		await vi.advanceTimersByTimeAsync(180_000);
		expect(count(PI)).toBe(4);
		await vi.advanceTimersByTimeAsync(3_600_000);
		expect(count(PI)).toBe(4);
		painter.destroy();
	});

	it('asks nothing while the page is hidden, and once more when it is shown again', async () => {
		const painter = new RainFieldPainter(() => {});
		painter.want([pi]);
		await vi.advanceTimersByTimeAsync(0);
		doc.show(false);
		await vi.advanceTimersByTimeAsync(3_600_000);
		expect(count(PI)).toBe(1);
		doc.show(true);
		await vi.advanceTimersByTimeAsync(0);
		expect(count(PI)).toBe(2);
		painter.destroy();
	});

	it('draws the images it has, and tells the page that one is missing', async () => {
		const ready = vi.fn();
		const missing = vi.fn();
		const painter = new RainFieldPainter(ready, missing);
		painter.want([world, pi]);
		await vi.advanceTimersByTimeAsync(0);
		expect(missing).toHaveBeenCalledTimes(1);
		expect(ready).toHaveBeenLastCalledWith([expect.objectContaining({ id: 'rain-field-world-0' })]);
		painter.destroy();
	});

	it('asks the images of a new stack at once, with tries of their own', async () => {
		const painter = new RainFieldPainter(() => {});
		painter.want([pi]);
		await vi.advanceTimersByTimeAsync(3_600_000);
		expect(count(PI)).toBe(4);
		gone.add(PI_NEXT);
		painter.want([piNext]);
		await vi.advanceTimersByTimeAsync(0);
		expect(count(PI_NEXT)).toBe(1);
		await vi.advanceTimersByTimeAsync(20_000);
		expect(count(PI_NEXT)).toBe(2);
		expect(count(PI)).toBe(4);
		painter.destroy();
	});

	it('stops asking once destroyed, even when the page is shown again', async () => {
		const painter = new RainFieldPainter(() => {});
		painter.want([pi]);
		await vi.advanceTimersByTimeAsync(0);
		doc.show(false);
		await vi.advanceTimersByTimeAsync(20_000);
		painter.destroy();
		doc.show(true);
		await vi.advanceTimersByTimeAsync(3_600_000);
		expect(count(PI)).toBe(1);
	});
});
