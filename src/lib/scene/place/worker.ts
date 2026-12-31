// Paints a real place away from the page: half a second on a computer the first time, on a phone more, and less at each hour chosen.
import type { Layer } from '../paint';
import { openPlace, paintPlace, type OpenPlace, type PlaceHour } from './picture';
import { PLACES } from './styles';

export type PlaceRequest =
	{ kind: 'open'; file: ArrayBuffer; name: string } | { kind: 'paint'; id: number; hour: PlaceHour };
export interface PlaceAnswer {
	id: number;
	layers: Layer[];
}

const scope = self as unknown as {
	onmessage: ((event: MessageEvent<PlaceRequest>) => void) | null;
	postMessage: (message: PlaceAnswer, transfer: Transferable[]) => void;
};

let place: OpenPlace | null = null;

scope.onmessage = ({ data: r }) => {
	if (r.kind === 'open') {
		place = openPlace(PLACES[r.name], r.file);
		return;
	}
	if (!place) return;
	const layers = paintPlace(place, r.hour);
	scope.postMessage(
		{ id: r.id, layers },
		layers.map((l) => l.picture)
	);
};
