// Pure Canvas 2D icon renderers and MapLibre image registration for Lot 3 POIs:
// beach surveillance flags (`beach-flag-*`) and snow-proportional ski mountain icons (`ski-mtn-*`).
import type { BeachFlagIconId } from './beachesMap';
import type { SkiMountainIconId } from './skiAreas';
import type { BeachFlag } from './types';

export const POI_PIXEL_RATIO = 2;
export const BEACH_ICON_SIZE = 36;
export const SKI_ICON_SIZE = 40;

export const BEACH_FLAG_COLORS: Record<'none' | BeachFlag, string> = {
	none: '#94a3b8',
	green: '#16a34a',
	yellow: '#f59e0b',
	red: '#dc2626',
	purple: '#7e22ce'
};

export const BEACH_FLAG_ICON_IDS: readonly BeachFlagIconId[] = [
	'beach-flag-none',
	'beach-flag-green',
	'beach-flag-yellow',
	'beach-flag-red',
	'beach-flag-purple'
];

export const SKI_MOUNTAIN_STEPS: readonly number[] = Array.from({ length: 21 }, (_, i) => i);

export const SKI_MOUNTAIN_ICON_IDS: readonly SkiMountainIconId[] = [
	'ski-mtn-unknown',
	...SKI_MOUNTAIN_STEPS.map((s) => `ski-mtn-${s}` as SkiMountainIconId)
];

export interface PoiCanvasContext {
	fillStyle: string | CanvasGradient | CanvasPattern;
	strokeStyle: string | CanvasGradient | CanvasPattern;
	lineWidth: number;
	lineCap: CanvasLineCap;
	lineJoin: CanvasLineJoin;
	globalAlpha: number;
	clearRect(x: number, y: number, w: number, h: number): void;
	save(): void;
	restore(): void;
	beginPath(): void;
	moveTo(x: number, y: number): void;
	lineTo(x: number, y: number): void;
	closePath(): void;
	clip(): void;
	fill(): void;
	stroke(): void;
	fillRect(x: number, y: number, w: number, h: number): void;
	arc(x: number, y: number, radius: number, startAngle: number, endAngle: number): void;
	setLineDash(segments: number[]): void;
	getImageData(sx: number, sy: number, sw: number, sh: number): ImageData;
}

export interface PoiCanvasLike {
	width: number;
	height: number;
	getContext(contextId: '2d'): PoiCanvasContext | null;
}

export interface PoiCanvasOptions {
	createCanvas?: (width: number, height: number) => PoiCanvasLike | null;
}

export interface PoiImageTarget {
	hasImage(id: string): boolean;
	addImage(id: string, image: ImageData, options?: { pixelRatio?: number }): void;
}

function makeCanvas(width: number, height: number, opts?: PoiCanvasOptions): PoiCanvasLike | null {
	if (opts?.createCanvas) return opts.createCanvas(width, height);
	if (typeof document === 'undefined') return null;
	const canvas = document.createElement('canvas');
	canvas.width = width;
	canvas.height = height;
	return canvas;
}

/**
 * Draws a crisp flagpole and pennant onto a 2x-scaled Canvas 2D context (`BEACH_ICON_SIZE` px).
 */
export function drawBeachFlag(
	ctx: PoiCanvasContext,
	flag: BeachFlag | null,
	dark = false,
	size = BEACH_ICON_SIZE
): void {
	const s = size / BEACH_ICON_SIZE;
	const poleColor = dark ? '#e2e8f0' : '#1e293b';
	const outlineColor = dark ? '#0f172a' : '#1e293b';
	const fillColor = flag ? BEACH_FLAG_COLORS[flag] : BEACH_FLAG_COLORS.none;

	ctx.clearRect(0, 0, size, size);

	// Pennant triangle
	ctx.beginPath();
	ctx.moveTo(11 * s, 6 * s);
	ctx.lineTo(31 * s, 12.5 * s);
	ctx.lineTo(11 * s, 19 * s);
	ctx.closePath();
	ctx.fillStyle = fillColor;
	ctx.fill();
	ctx.lineWidth = 1.6 * s;
	ctx.lineJoin = 'round';
	ctx.strokeStyle = outlineColor;
	ctx.stroke();

	// Flagpole and base dot
	ctx.beginPath();
	ctx.moveTo(10 * s, 31 * s);
	ctx.lineTo(10 * s, 5 * s);
	ctx.lineWidth = 2.6 * s;
	ctx.lineCap = 'round';
	ctx.strokeStyle = poleColor;
	ctx.stroke();

	ctx.beginPath();
	ctx.arc(10 * s, 31 * s, 2.2 * s, 0, Math.PI * 2);
	ctx.fillStyle = poleColor;
	ctx.fill();
}

/**
 * Draws a crisp alpine mountain silhouette with snow filled from top down across `step / 20`,
 * or a dashed grey outline when `stepOrUnknown === 'unknown'`.
 */
export function drawSkiMountain(
	ctx: PoiCanvasContext,
	stepOrUnknown: number | 'unknown',
	dark = false,
	size = SKI_ICON_SIZE
): void {
	const s = size / SKI_ICON_SIZE;
	const topY = 5 * s;
	const botY = 34 * s;
	const leftX = 4 * s;
	const midX = 20 * s;
	const rightX = 36 * s;

	ctx.clearRect(0, 0, size, size);

	const traceMountain = () => {
		ctx.beginPath();
		ctx.moveTo(midX, topY);
		ctx.lineTo(rightX, botY);
		ctx.lineTo(leftX, botY);
		ctx.closePath();
	};

	if (stepOrUnknown === 'unknown') {
		traceMountain();
		ctx.fillStyle = dark ? 'rgba(148, 163, 184, 0.18)' : 'rgba(148, 163, 184, 0.14)';
		ctx.fill();
		ctx.setLineDash([3 * s, 2 * s]);
		ctx.lineWidth = 2.2 * s;
		ctx.lineJoin = 'round';
		ctx.strokeStyle = '#94a3b8';
		ctx.stroke();
		ctx.setLineDash([]);
		return;
	}

	const step = Math.max(0, Math.min(20, Math.round(stepOrUnknown)));
	const rockFill = dark ? '#64748b' : '#475569';
	const outlineColor = dark ? '#e2e8f0' : '#1e293b';

	// Rock/slate base
	traceMountain();
	ctx.fillStyle = rockFill;
	ctx.fill();

	// Snow fill clipped to the mountain silhouette from summit downward
	if (step > 0) {
		const snowBotY = topY + (botY - topY) * (step / 20);
		ctx.save();
		traceMountain();
		ctx.clip();
		ctx.fillStyle = '#ffffff';
		ctx.fillRect(0, 0, size, snowBotY);
		ctx.restore();
	}

	// Solid mountain outline
	ctx.setLineDash([]);
	traceMountain();
	ctx.lineWidth = 2.2 * s;
	ctx.lineJoin = 'round';
	ctx.strokeStyle = outlineColor;
	ctx.stroke();
}

export function renderBeachFlagIcon(
	flag: BeachFlag | null,
	dark = false,
	opts?: PoiCanvasOptions
): ImageData | null {
	const canvas = makeCanvas(BEACH_ICON_SIZE, BEACH_ICON_SIZE, opts);
	if (!canvas) return null;
	const ctx = canvas.getContext('2d');
	if (!ctx) return null;
	drawBeachFlag(ctx, flag, dark, BEACH_ICON_SIZE);
	return ctx.getImageData(0, 0, BEACH_ICON_SIZE, BEACH_ICON_SIZE);
}

export function renderSkiMountainIcon(
	stepOrUnknown: number | 'unknown',
	dark = false,
	opts?: PoiCanvasOptions
): ImageData | null {
	const canvas = makeCanvas(SKI_ICON_SIZE, SKI_ICON_SIZE, opts);
	if (!canvas) return null;
	const ctx = canvas.getContext('2d');
	if (!ctx) return null;
	drawSkiMountain(ctx, stepOrUnknown, dark, SKI_ICON_SIZE);
	return ctx.getImageData(0, 0, SKI_ICON_SIZE, SKI_ICON_SIZE);
}

/**
 * Registers all beach flag and ski mountain icons on a MapLibre map instance (`pixelRatio: 2`),
 * guarded by `!map.hasImage(id)` so repeated calls and style reloads remain idempotent.
 */
export function registerPoiIcons(map: PoiImageTarget, dark = false, opts?: PoiCanvasOptions): string[] {
	const added: string[] = [];

	const flagEntries: readonly [BeachFlagIconId, BeachFlag | null][] = [
		['beach-flag-none', null],
		['beach-flag-green', 'green'],
		['beach-flag-yellow', 'yellow'],
		['beach-flag-red', 'red'],
		['beach-flag-purple', 'purple']
	];
	for (const [id, flag] of flagEntries) {
		if (map.hasImage(id)) continue;
		const img = renderBeachFlagIcon(flag, dark, opts);
		if (!img) continue;
		map.addImage(id, img, { pixelRatio: POI_PIXEL_RATIO });
		added.push(id);
	}

	if (!map.hasImage('ski-mtn-unknown')) {
		const img = renderSkiMountainIcon('unknown', dark, opts);
		if (img) {
			map.addImage('ski-mtn-unknown', img, { pixelRatio: POI_PIXEL_RATIO });
			added.push('ski-mtn-unknown');
		}
	}

	for (const step of SKI_MOUNTAIN_STEPS) {
		const id: SkiMountainIconId = `ski-mtn-${step}`;
		if (map.hasImage(id)) continue;
		const img = renderSkiMountainIcon(step, dark, opts);
		if (!img) continue;
		map.addImage(id, img, { pixelRatio: POI_PIXEL_RATIO });
		added.push(id);
	}

	return added;
}
