// Paints the land of a beach away from the page: up to a tenth of a second on a phone at each hour chosen.
import { paintBeach, readBeach, type Beach } from './beachPaint';
import type { MadeUpBeach } from './beachKinds';
import type { LandHour } from './coast';
import type { Layer } from './paint';

export type CoastRequest =
	| { kind: 'open'; file: ArrayBuffer; beach: MadeUpBeach }
	| { kind: 'paint'; id: number; W: number; scale: number; hour: LandHour };
export interface CoastAnswer {
	id: number;
	/** Null when it could not paint there: the page does. */
	layers: Layer[] | null;
}

const scope = self as unknown as {
	onmessage: ((event: MessageEvent<CoastRequest>) => void) | null;
	postMessage: (message: CoastAnswer, transfer: Transferable[]) => void;
};

let beach: Beach | null = null;

scope.onmessage = ({ data: r }) => {
	if (r.kind === 'open') {
		beach = readBeach(r.file, r.beach);
		return;
	}
	const layers = beach && paintBeach(beach, r.W, r.scale, r.hour);
	scope.postMessage({ id: r.id, layers }, layers?.map((l) => l.picture) ?? []);
};
