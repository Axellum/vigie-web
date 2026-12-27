// Lights a mountain away from the page: 0.3 million pixels, which would hold a phone for a good tenth of a second at each hour
// chosen. It opens the file of the mountain, keeps its shape at the size asked, and gives back the pixels of an hour.
import { colourShape, readMountain, shapeOf, type Lighting, type Mountain, type Shape } from './relief';

export type ReliefRequest =
	| { kind: 'open'; file: ArrayBuffer }
	| { kind: 'light'; id: number; width: number; height: number; lighting: Lighting };
export interface ReliefAnswer {
	id: number;
	width: number;
	height: number;
	pixels: Uint8ClampedArray<ArrayBuffer>;
}

const scope = self as unknown as {
	onmessage: ((event: MessageEvent<ReliefRequest>) => void) | null;
	postMessage: (message: ReliefAnswer, transfer: Transferable[]) => void;
};

let mountain: Mountain | null = null;
let shape: Shape | null = null;

scope.onmessage = ({ data: r }) => {
	if (r.kind === 'open') {
		mountain = readMountain(r.file);
		shape = null;
		return;
	}
	if (!mountain) return;
	if (shape?.width !== r.width || shape.height !== r.height) shape = shapeOf(mountain, r.width, r.height);
	const pixels = colourShape(mountain, shape, r.lighting);
	scope.postMessage({ id: r.id, width: r.width, height: r.height, pixels }, [pixels.buffer]);
};
