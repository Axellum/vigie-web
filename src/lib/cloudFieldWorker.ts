// Paints the forecast clouds ($lib/cloudFieldPainter) away from the page: the whole of France (2 million pixels) takes about
// 90 ms, which would hold the page and the map for as long at each new hour. The noise is made once, on the first image.
import { makeNoises, paintClouds, type CloudNoises, type CloudTheme } from './cloudFieldPainter';
import type { CloudTier } from './cloudField';
import type { Box } from './geo';

export interface PaintRequest {
	id: number;
	data: Uint8ClampedArray;
	width: number;
	height: number;
	bounds: Box;
	outWidth: number;
	outHeight: number;
	tiers: Record<CloudTier, boolean>;
	theme: CloudTheme;
}

export interface PaintAnswer {
	id: number;
	out: Uint8ClampedArray;
	paintMs: number;
	noiseMs: number;
}

const scope = self as unknown as {
	onmessage: ((event: MessageEvent<PaintRequest>) => void) | null;
	postMessage: (message: PaintAnswer, transfer: Transferable[]) => void;
};

let noises: CloudNoises | null = null;
let noiseMs = 0;

scope.onmessage = ({ data: r }) => {
	if (!noises) {
		const t0 = performance.now();
		noises = makeNoises();
		noiseMs = performance.now() - t0;
	}
	const out = new Uint8ClampedArray(r.outWidth * r.outHeight * 4);
	const t0 = performance.now();
	paintClouds(
		{ data: r.data, width: r.width, height: r.height },
		r.bounds,
		{ data: out, width: r.outWidth, height: r.outHeight },
		r.tiers,
		r.theme,
		noises
	);
	scope.postMessage({ id: r.id, out, paintMs: performance.now() - t0, noiseMs }, [out.buffer]);
};
