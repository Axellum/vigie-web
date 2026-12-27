import { describe, expect, it } from 'vitest';
import { cameraAt, cameraBeside, cameraForBox, previewFor } from './basemapPreview';

const FRANCE: [number, number, number, number] = [-5.6, 41.2, 9.9, 51.3];
const WORLD: [number, number, number, number] = [-180, -60, 180, 75];

describe('cameraForBox', () => {
	// The zooms MapLibre 6.14 gave these boxes with `fitBounds` (no padding) in Chromium, 29 November 2026.
	it('frames a box at the zoom MapLibre does', () => {
		expect(cameraForBox(FRANCE, 1280, 800, 0, 22)!.zoom).toBeCloseTo(5.26, 2);
		expect(cameraForBox(FRANCE, 375, 700, 0, 22)!.zoom).toBeCloseTo(4.09, 2);
		expect(cameraForBox(WORLD, 1280, 800, 0, 22)!.zoom).toBeCloseTo(1.32, 2);
		expect(cameraForBox([-5.2, 47.2, -1.0, 49.0], 1280, 800, 0, 22)!.zoom).toBeCloseTo(7.71, 2);
	});
	it('keeps to the zoom given at most, and needs room', () => {
		expect(cameraForBox([2.3, 48.8, 2.4, 48.9], 1280, 800, 30, 7)!.zoom).toBe(7);
		expect(cameraForBox(FRANCE, 50, 800, 30, 7)).toBeNull();
	});
});

describe('previewFor', () => {
	it('shows France for a view of France, placed where the map will draw it', () => {
		const camera = cameraForBox(FRANCE, 1280, 800, 30, 7)!;
		const placed = previewFor(camera, 1280, 800)!;
		expect(placed.key).toBe('france');
		// The picture covers the whole map (its box is wider than the view of France).
		expect(placed.left).toBeLessThanOrEqual(0);
		expect(placed.top).toBeLessThanOrEqual(0);
		expect(placed.left + placed.width).toBeGreaterThanOrEqual(1280);
		expect(placed.top + placed.height).toBeGreaterThanOrEqual(800);
	});
	it('covers a wide map of France (a country page) and the world’s first view on a phone', () => {
		const covers = (p: ReturnType<typeof previewFor>, w: number, h: number) =>
			!!p && p.left <= 0 && p.top <= 0 && p.left + p.width >= w && p.top + p.height >= h;
		const wide = previewFor(cameraForBox(FRANCE, 1046, 478, 30, 7)!, 1046, 478);
		expect(wide?.key).toBe('france');
		expect(covers(wide, 1046, 478)).toBe(true);
		const phone = previewFor(cameraAt([12, 25], 0.6, 430), 375, 430);
		expect(phone?.key).toBe('world');
		expect(covers(phone, 375, 430)).toBe(true);
	});
	it('shows the world for the world’s first view, on a phone too', () => {
		expect(previewFor(cameraAt([12, 25], 1.4, 800), 1280, 800)?.key).toBe('world');
		expect(previewFor(cameraAt([12, 25], 0.6, 700), 375, 700)?.key).toBe('world');
	});
	it('shows nothing for a close view far from France', () => {
		expect(previewFor(cameraAt([139.7, 35.7], 7, 800), 1280, 800)).toBeNull();
	});
	it('places the world so that a point of it is where MapLibre draws it', () => {
		// At zoom 1.5 the picture is drawn at its own size: (0°, 0°) is in the middle of a map centred there.
		const placed = previewFor(cameraAt([0, 0], 1.5, 600), 1000, 600)!;
		expect(placed.width).toBeCloseTo(512 * 2 ** 1.5, 5);
		expect(placed.left + placed.width / 2).toBeCloseTo(500, 5);
	});
});

describe('a box beside what covers the map', () => {
	it('is centred in the part left free, as MapLibre does with a padding', () => {
		const box = [-5, 41, 9, 51];
		const alone = cameraForBox(box, 390, 300, 12, 7)!;
		const beside = cameraBeside(box, 390, 750, { top: 100, left: 0, bottom: 350 }, 12, 7)!;
		expect(beside.zoom).toBeCloseTo(alone.zoom);
		// 125 px further down the map: the box is that much higher on the screen.
		expect((beside.y - alone.y) * 512 * 2 ** alone.zoom).toBeCloseTo(125);
		expect(cameraBeside(box, 390, 400, { top: 100, left: 0, bottom: 300 }, 12, 7)).toBeNull();
	});
});
