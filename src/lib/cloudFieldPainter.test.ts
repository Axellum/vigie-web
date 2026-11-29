import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { inflateSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import type { Box } from './geo';
import {
	CLOUD_STYLES,
	cloudNoise,
	makeNoises,
	MAX_PIXELS,
	NOISE_SIZE,
	paintClouds,
	paintedSize,
	seeded,
	tierAlpha,
	type Pixels
} from './cloudFieldPainter';

const FIXTURES = join(import.meta.dirname, '../../e2e/fixtures');
const field = JSON.parse(readFileSync(join(FIXTURES, 'cloud-field.json'), 'utf-8'));
const level = field.levels[0];
const bounds = level.bounds as Box;

/** Decodes an 8-bit RGBA PNG without interlacing (the images of the API), for the tests only. */
function decodePng(file: string): Pixels {
	const buf = readFileSync(file);
	let pos = 8;
	let width = 0;
	let height = 0;
	const idat: Buffer[] = [];
	while (pos < buf.length) {
		const len = buf.readUInt32BE(pos);
		const type = buf.toString('ascii', pos + 4, pos + 8);
		const body = buf.subarray(pos + 8, pos + 8 + len);
		if (type === 'IHDR') {
			width = body.readUInt32BE(0);
			height = body.readUInt32BE(4);
			if (body[8] !== 8 || body[9] !== 6 || body[12] !== 0) throw new Error('not an 8-bit RGBA PNG');
		} else if (type === 'IDAT') idat.push(body);
		pos += 12 + len;
	}
	const raw = inflateSync(Buffer.concat(idat));
	const stride = width * 4;
	const data = new Uint8ClampedArray(width * height * 4);
	for (let y = 0; y < height; y++) {
		const filter = raw[y * (stride + 1)];
		const line = raw.subarray(y * (stride + 1) + 1, (y + 1) * (stride + 1));
		for (let x = 0; x < stride; x++) {
			const a = x >= 4 ? data[y * stride + x - 4] : 0;
			const b = y > 0 ? data[(y - 1) * stride + x] : 0;
			const c = x >= 4 && y > 0 ? data[(y - 1) * stride + x - 4] : 0;
			let v = line[x];
			if (filter === 1) v += a;
			else if (filter === 2) v += b;
			else if (filter === 3) v += (a + b) >> 1;
			else if (filter === 4) {
				const p = a + b - c;
				const pa = Math.abs(p - a);
				const pb = Math.abs(p - b);
				const pc = Math.abs(p - c);
				v += pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
			}
			data[y * stride + x] = v & 255;
		}
	}
	return { data, width, height };
}

const ALL = { low: true, medium: true, high: true };
const noises = makeNoises();

function blank(width: number, height: number): Pixels {
	return { data: new Uint8ClampedArray(width * height * 4), width, height };
}

describe('noise', () => {
	it('is the same on every visit', () => {
		const a = seeded(11);
		const b = seeded(11);
		expect([a(), a(), a()]).toEqual([b(), b(), b()]);
		expect(cloudNoise(5, 1, 64)).toEqual(cloudNoise(5, 1, 64));
	});

	it('runs from 0 to 1 and repeats without a seam', () => {
		const n = noises.low;
		let min = 1;
		let max = 0;
		for (const v of n) {
			min = Math.min(min, v);
			max = Math.max(max, v);
		}
		expect(min).toBe(0);
		expect(max).toBe(1);
		let inside = 0;
		let seam = 0;
		for (let y = 0; y < NOISE_SIZE; y++) {
			const row = y * NOISE_SIZE;
			inside += Math.abs(n[row + 100] - n[row + 101]);
			seam += Math.abs(n[row + NOISE_SIZE - 1] - n[row]);
		}
		expect(seam).toBeLessThan(inside * 2);
	});

	it('stretches the high clouds from east to west', () => {
		const along = (n: Float32Array, dx: number, dy: number) => {
			let sum = 0;
			for (let y = 0; y < NOISE_SIZE - 8; y += 4)
				for (let x = 0; x < NOISE_SIZE - 8; x += 4)
					sum += Math.abs(n[y * NOISE_SIZE + x] - n[(y + dy) * NOISE_SIZE + x + dx]);
			return sum;
		};
		// Changes more from north to south than from east to west.
		expect(along(noises.high, 0, 8)).toBeGreaterThan(1.5 * along(noises.high, 8, 0));
		const lowRatio = along(noises.low, 0, 8) / along(noises.low, 8, 0);
		expect(lowRatio).toBeGreaterThan(0.8);
		expect(lowRatio).toBeLessThan(1.25);
	});
});

describe('tierAlpha', () => {
	const style = CLOUD_STYLES.dark.low;

	it('draws nothing under a clear sky and at most the tier opacity', () => {
		for (const n of [0, 0.3, 0.7, 1]) {
			expect(tierAlpha(0, n, style)).toBe(0);
			expect(tierAlpha(0.02, n, style)).toBe(0);
		}
		expect(tierAlpha(1, 1, style)).toBeCloseTo(style.opacity);
		for (let c = 0; c <= 1; c += 0.05)
			for (let n = 0; n <= 1; n += 0.05) expect(tierAlpha(c, n, style)).toBeLessThanOrEqual(style.opacity);
	});

	it('grows with the cover', () => {
		let last = 0;
		for (let c = 0; c <= 1.0001; c += 0.05) {
			const a = tierAlpha(c, 0.6, style);
			expect(a).toBeGreaterThanOrEqual(last);
			last = a;
		}
		expect(last).toBeGreaterThan(0.4);
	});

	it('leaves holes in a thin cover: torn shreds, not a flat veil', () => {
		const alphas = [0.1, 0.3, 0.5, 0.7, 0.9].map((n) => tierAlpha(0.35, n, style));
		expect(alphas[0]).toBe(0);
		expect(alphas[4]).toBeGreaterThan(0.3);
	});
});

describe('paintedSize', () => {
	it('paints the west of France finer than the data, and the whole of France within the budget', () => {
		const [w, h] = paintedSize(bounds);
		expect(w).toBe(880);
		expect(h).toBeGreaterThan(780);
		expect(h).toBeLessThan(830);
		const [fw, fh] = paintedSize([-12, 37.5, 16, 55.4]);
		expect(fw * fh).toBeLessThanOrEqual(MAX_PIXELS);
		expect(fw).toBeGreaterThan(1400);
		const [sw, sh] = paintedSize(bounds, 100_000);
		expect(sw * sh).toBeLessThanOrEqual(100_000);
	});
});

describe('paintClouds on the AROME test image', () => {
	const data = decodePng(join(FIXTURES, `cloud-field-${level.frames[0].stamp}.png`));
	const [width, height] = paintedSize(bounds);

	const alphaStats = (out: Pixels) => {
		let covered = 0;
		let max = 0;
		for (let i = 3; i < out.data.length; i += 4) {
			if (out.data[i] > 0) covered++;
			max = Math.max(max, out.data[i]);
		}
		return { covered: covered / (out.width * out.height), max };
	};

	it('is the size the API says', () => {
		expect([data.width, data.height]).toEqual([level.width, level.height]);
	});

	it('leaves the map visible: never opaque, and clear where the sky is clear', () => {
		const out = blank(width, height);
		const t0 = performance.now();
		paintClouds(data, bounds, out, ALL, 'dark', noises);
		const ms = performance.now() - t0;
		console.info(`painted ${width} x ${height} in ${ms.toFixed(1)} ms`);
		const { covered, max } = alphaStats(out);
		// Three tiers at their densest: 1 - (1 - .62)(1 - .55)(1 - .5) = 0.914.
		expect(max).toBeLessThanOrEqual(Math.ceil(0.914 * 255));
		expect(covered).toBeGreaterThan(0.2);
		expect(covered).toBeLessThan(0.98);
		// Where no tier has any cloud, nothing is painted.
		for (let y = 0; y < height; y += 7) {
			for (let x = 0; x < width; x += 7) {
				const dx = Math.min(data.width - 1, Math.floor((x / width) * data.width));
				const dy = Math.min(data.height - 1, Math.floor((y / height) * data.height));
				const near = (c: number) =>
					Math.max(
						...[-1, 0, 1].flatMap((ky) =>
							[-1, 0, 1].map((kx) => {
								const yy = Math.min(data.height - 1, Math.max(0, dy + ky));
								const xx = Math.min(data.width - 1, Math.max(0, dx + kx));
								return data.data[(yy * data.width + xx) * 4 + c];
							})
						)
					);
				if (near(0) + near(1) + near(2) === 0) expect(out.data[(y * width + x) * 4 + 3], `${x},${y}`).toBe(0);
			}
		}
	});

	it('shows each tier alone, in its own colour, and nothing with every tier off', () => {
		for (const tier of ['low', 'medium', 'high'] as const) {
			const out = blank(width, height);
			paintClouds(
				data,
				bounds,
				out,
				{ low: false, medium: false, high: false, [tier]: true },
				'dark',
				noises
			);
			const [r, g, b] = CLOUD_STYLES.dark[tier].color.map((c) => Math.round(c * 255));
			let seen = 0;
			let off = 0;
			for (let i = 0; i < out.data.length; i += 4) {
				if (!out.data[i + 3]) continue;
				seen++;
				const d = out.data;
				if (Math.abs(d[i] - r) > 1 || Math.abs(d[i + 1] - g) > 1 || Math.abs(d[i + 2] - b) > 1) off++;
			}
			expect(seen, tier).toBeGreaterThan(0);
			expect(off, tier).toBe(0);
		}
		const none = blank(width, height);
		paintClouds(data, bounds, none, { low: false, medium: false, high: false }, 'dark', noises);
		expect(alphaStats(none).covered).toBe(0);
	});

	it('paints nothing outside the model domain', () => {
		const outside: Pixels = { ...data, data: new Uint8ClampedArray(data.data) };
		for (let i = 3; i < outside.data.length; i += 4) outside.data[i] = 0;
		const out = blank(200, 180);
		paintClouds(outside, bounds, out, ALL, 'light', noises);
		expect(alphaStats(out).covered).toBe(0);
	});
});
