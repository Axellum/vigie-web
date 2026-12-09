import { describe, expect, it, vi } from 'vitest';
import {
	BEACH_FLAG_COLORS,
	BEACH_FLAG_ICON_IDS,
	POI_PIXEL_RATIO,
	SKI_MOUNTAIN_ICON_IDS,
	drawBeachFlag,
	drawSkiMountain,
	registerPoiIcons,
	renderBeachFlagIcon,
	renderSkiMountainIcon,
	type PoiCanvasContext,
	type PoiCanvasOptions,
	type PoiImageTarget
} from './poiIcons';

function makeMockContext() {
	const calls: { op: string; args: unknown[] }[] = [];
	const fills: string[] = [];
	const strokes: string[] = [];
	const dashes: number[][] = [];
	let currentFill = '';
	let currentStroke = '';

	const ctx: PoiCanvasContext = {
		get fillStyle() {
			return currentFill;
		},
		set fillStyle(v) {
			currentFill = String(v);
		},
		get strokeStyle() {
			return currentStroke;
		},
		set strokeStyle(v) {
			currentStroke = String(v);
		},
		lineWidth: 1,
		lineCap: 'butt',
		lineJoin: 'miter',
		globalAlpha: 1,
		clearRect: (...args) => calls.push({ op: 'clearRect', args }),
		save: () => calls.push({ op: 'save', args: [] }),
		restore: () => calls.push({ op: 'restore', args: [] }),
		beginPath: () => calls.push({ op: 'beginPath', args: [] }),
		moveTo: (...args) => calls.push({ op: 'moveTo', args }),
		lineTo: (...args) => calls.push({ op: 'lineTo', args }),
		closePath: () => calls.push({ op: 'closePath', args: [] }),
		clip: () => calls.push({ op: 'clip', args: [] }),
		fill: () => {
			fills.push(currentFill);
			calls.push({ op: 'fill', args: [currentFill] });
		},
		stroke: () => {
			strokes.push(currentStroke);
			calls.push({ op: 'stroke', args: [currentStroke] });
		},
		fillRect: (...args) => {
			fills.push(currentFill);
			calls.push({ op: 'fillRect', args });
		},
		arc: (...args) => calls.push({ op: 'arc', args }),
		setLineDash: (segments) => {
			dashes.push([...segments]);
			calls.push({ op: 'setLineDash', args: [segments] });
		},
		getImageData: (_sx, _sy, sw, sh) =>
			({ width: sw, height: sh, data: new Uint8ClampedArray(sw * sh * 4) }) as unknown as ImageData
	};

	return { ctx, calls, fills, strokes, dashes };
}

function makeMockCanvasOpts(): { opts: PoiCanvasOptions; contexts: ReturnType<typeof makeMockContext>[] } {
	const contexts: ReturnType<typeof makeMockContext>[] = [];
	return {
		contexts,
		opts: {
			createCanvas: (width, height) => {
				const mock = makeMockContext();
				contexts.push(mock);
				return {
					width,
					height,
					getContext: () => mock.ctx
				};
			}
		}
	};
}

describe('poiIcons', () => {
	it('defines the expected beach flag and ski mountain icon sets', () => {
		expect(BEACH_FLAG_ICON_IDS).toEqual([
			'beach-flag-none',
			'beach-flag-green',
			'beach-flag-yellow',
			'beach-flag-red',
			'beach-flag-purple'
		]);
		expect(SKI_MOUNTAIN_ICON_IDS).toHaveLength(22);
		expect(SKI_MOUNTAIN_ICON_IDS[0]).toBe('ski-mtn-unknown');
		expect(SKI_MOUNTAIN_ICON_IDS[1]).toBe('ski-mtn-0');
		expect(SKI_MOUNTAIN_ICON_IDS[21]).toBe('ski-mtn-20');
	});

	it('renders beach flags with the exact surveillance color or grey when null', () => {
		const noneMock = makeMockContext();
		drawBeachFlag(noneMock.ctx, null);
		expect(noneMock.fills).toContain(BEACH_FLAG_COLORS.none);

		const redMock = makeMockContext();
		drawBeachFlag(redMock.ctx, 'red');
		expect(redMock.fills).toContain('#dc2626');

		const { opts } = makeMockCanvasOpts();
		const img = renderBeachFlagIcon('green', false, opts);
		expect(img?.width).toBe(36);
		expect(img?.height).toBe(36);
	});

	it('renders proportional snow fill from top down and dashed grey outline for unknown coverage', () => {
		const bare = makeMockContext();
		drawSkiMountain(bare.ctx, 0);
		expect(bare.calls.some((c) => c.op === 'fillRect')).toBe(false);
		expect(bare.fills).toContain('#475569');

		const half = makeMockContext();
		drawSkiMountain(half.ctx, 10);
		const clipRect = half.calls.find((c) => c.op === 'fillRect');
		expect(clipRect).toBeDefined();
		expect(half.fills).toContain('#ffffff');
		// Halfway between y=5 and y=34 is y=19.5
		expect(clipRect!.args[3]).toBeCloseTo(19.5, 5);

		const unknown = makeMockContext();
		drawSkiMountain(unknown.ctx, 'unknown');
		expect(unknown.dashes[0]).toEqual([3, 2]);
		expect(unknown.strokes).toContain('#94a3b8');

		const { opts } = makeMockCanvasOpts();
		const img = renderSkiMountainIcon(20, true, opts);
		expect(img?.width).toBe(40);
		expect(img?.height).toBe(40);
	});

	it('returns null safely when no DOM or canvas factory is available', () => {
		expect(renderBeachFlagIcon(null)).toBeNull();
		expect(renderSkiMountainIcon(10)).toBeNull();
	});

	it('registers all 27 icons with pixelRatio 2 and stays idempotent when already present', () => {
		const store = new Map<string, { img: ImageData; pixelRatio?: number }>();
		const addImage = vi.fn((id: string, img: ImageData, options?: { pixelRatio?: number }) => {
			store.set(id, { img, pixelRatio: options?.pixelRatio });
		});
		const map: PoiImageTarget = {
			hasImage: (id) => store.has(id),
			addImage
		};

		const { opts } = makeMockCanvasOpts();
		const first = registerPoiIcons(map, false, opts);
		expect(first).toHaveLength(27);
		expect(addImage).toHaveBeenCalledTimes(27);
		for (const entry of store.values()) {
			expect(entry.pixelRatio).toBe(POI_PIXEL_RATIO);
		}

		const second = registerPoiIcons(map, false, opts);
		expect(second).toEqual([]);
		expect(addImage).toHaveBeenCalledTimes(27);
	});
});
