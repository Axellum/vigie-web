import { describe, expect, it } from 'vitest';
import outlines from './data/avalanche-regions.json';
import {
	AVALANCHE_REGION_BOXES,
	CELL_REACH_DEG,
	cellEdgeReachDeg,
	inAvalancheRegionBoxes,
	NODE_EDGE_REACH_DEG,
	nodeNearRegionEdge,
	regionAt,
	type AvalancheRegionOutlines
} from './avalancheRegions';
import { snapToGrid, WEATHER_GRID_DEG } from './near';

const regions = outlines as unknown as AvalancheRegionOutlines;

// The towns of the API's catalogue (app/data/towns.json.gz) whose avalanche region is not the region of the node of their cell,
// with the region the API's own rule finds for each (resolve_avalanche_coverage, counted offline on 2026-12-18 against the outlines
// this file is built from). The page must find the same, at the town and at the node.
const API_MATCHES: [string, number, number, string | null, string | null][] = [
	['Briançon', 44.898, 6.644, 'FR-BRA-17', 'FR-BRA-13'],
	['Chambéry', 45.566, 5.921, 'FR-BRA-4', 'FR-BRA-7'],
	["Saint-Martin-d'Hères", 45.184, 5.755, 'FR-BRA-8', 'FR-BRA-7'],
	['Fontaine', 45.192, 5.688, 'FR-BRA-14', 'FR-BRA-7'],
	['Voiron', 45.363, 5.592, null, 'FR-BRA-7'],
	['Meylan', 45.21, 5.778, 'FR-BRA-7', 'FR-BRA-8'],
	['Sallanches', 45.937, 6.63, 'FR-BRA-2', 'FR-BRA-1'],
	['La Motte-Servolex', 45.597, 5.878, 'FR-BRA-7', 'FR-BRA-4'],
	['Seyssinet-Pariset', 45.181, 5.696, 'FR-BRA-14', 'FR-BRA-7'],
	['Le Pont-de-Claix', 45.123, 5.698, 'FR-BRA-14', 'FR-BRA-15'],
	['Passy', 45.923, 6.685, 'FR-BRA-1', 'FR-BRA-3'],
	['Trento', 46.0666, 11.1264, 'IT-32-TN-03', 'IT-32-TN-10'],
	['Vif', 45.0556, 5.6689, 'FR-BRA-15', 'FR-BRA-14'],
	['Saint-Étienne-de-Tinée', 44.2565, 6.9248, 'FR-BRA-23', 'FR-BRA-22'],
	['Merano - Meran', 46.6716, 11.1649, 'IT-32-BZ-07-02', 'IT-32-BZ-15'],
	['Prades', 42.618, 2.4232, null, 'FR-BRA-73']
];

describe('the avalanche region of a place, found in the browser as the API finds it', () => {
	it('puts Briançon in the Queyras and the node of its cell in the Thabor (read in production on 2026-12-18)', () => {
		const town = { lat: 44.898, lon: 6.644 };
		expect(regionAt(regions, town)).toBe('FR-BRA-17');
		expect(snapToGrid(town)).toEqual({ lat: 44.9, lon: 6.65 });
		expect(regionAt(regions, snapToGrid(town))).toBe('FR-BRA-13');
	});

	it.each(API_MATCHES)(
		'%s: the region of the town and of its node are the API’s',
		(_name, lat, lon, atTown, atNode) => {
			expect(regionAt(regions, { lat, lon })).toBe(atTown);
			expect(regionAt(regions, snapToGrid({ lat, lon }))).toBe(atNode);
		}
	);

	it('finds nothing far from the mountains', () => {
		expect(regionAt(regions, { lat: 48.857, lon: 2.352 })).toBeNull();
	});

	it('carries the outlines the API matches with: 108 Euregio micro-regions, 35 BRA massifs', () => {
		expect(regions.euregio).toHaveLength(108);
		expect(regions.bra).toHaveLength(35);
		expect(regions.bra.find((r) => r.id === 'FR-BRA-17')?.name).toBe('Queyras');
	});
});

describe('the boxes that say when the outlines are worth loading', () => {
	it('hold every region, with the reach of a cell around it', () => {
		for (const r of [...regions.euregio, ...regions.bra])
			for (const rings of r.polygons)
				for (const [lon, lat] of rings[0]) {
					const reach = [
						{ lat: lat + CELL_REACH_DEG, lon: lon + CELL_REACH_DEG },
						{ lat: lat - CELL_REACH_DEG, lon: lon - CELL_REACH_DEG }
					];
					for (const p of reach) expect(inAvalancheRegionBoxes(p), `${r.id} ${lat},${lon}`).toBe(true);
				}
	});

	it('leave out Paris, Lille and Bordeaux', () => {
		for (const p of [
			{ lat: 48.857, lon: 2.352 },
			{ lat: 50.629, lon: 3.057 },
			{ lat: 44.838, lon: -0.579 }
		])
			expect(inAvalancheRegionBoxes(p)).toBe(false);
		expect(AVALANCHE_REGION_BOXES.length).toBeLessThanOrEqual(4);
	});
});

describe('the edges of the regions near the node of a cell, which alone decide whether the answer of the cell is asked', () => {
	it('reach half the diagonal of a cell and the tolerance: 0.0404° for the site’s cells, 0.0121° for the app’s', () => {
		expect(cellEdgeReachDeg(WEATHER_GRID_DEG)).toBeCloseTo(0.040355, 6);
		expect(NODE_EDGE_REACH_DEG).toBeGreaterThanOrEqual(cellEdgeReachDeg(WEATHER_GRID_DEG));
		expect(NODE_EDGE_REACH_DEG).toBeLessThan(cellEdgeReachDeg(WEATHER_GRID_DEG) + 0.0001);
		// The Android app's `NODE_BORDER_REACH_DEG` on its cells of 0.01° (vigie-web#409).
		expect(cellEdgeReachDeg(0.01)).toBeCloseTo(0.012071, 6);
	});

	// The place of the Thabor e2e/place-of-its-cell.spec.ts compares with Briançon: same node, the other side of the edge.
	it('come near the node of Briançon’s cell, whose places are in the Queyras or the Thabor', () => {
		const thabor = { lat: 44.915, lon: 6.655 };
		expect(snapToGrid(thabor)).toEqual({ lat: 44.9, lon: 6.65 });
		expect(regionAt(regions, thabor)).toBe('FR-BRA-13');
		expect(regionAt(regions, { lat: 44.898, lon: 6.644 })).toBe('FR-BRA-17');
		expect(nodeNearRegionEdge(regions, { lat: 44.9, lon: 6.65 })).toBe(true);
	});

	it('come near the node of every town of the catalogue whose region is not its node’s', () => {
		for (const [name, lat, lon] of API_MATCHES)
			expect(nodeNearRegionEdge(regions, snapToGrid({ lat, lon })), name).toBe(true);
	});

	// The node of Chamonix's cell, in the Mont-Blanc massif, 0.057° from its nearest edge.
	const INNER_NODE = { lat: 45.9, lon: 6.85 };

	it('do not come near a node far inside a massif, nor far from the mountains', () => {
		expect(snapToGrid({ lat: 45.923, lon: 6.869 })).toEqual(INNER_NODE);
		expect(regionAt(regions, INNER_NODE)).toBe('FR-BRA-3');
		expect(nodeNearRegionEdge(regions, { lat: 48.85, lon: 2.35 })).toBe(false);
		expect(nodeNearRegionEdge(regions, INNER_NODE)).toBe(false);
	});

	// The proof that deciding on the node loses no place: wherever two places of a cell are in different regions, an edge comes
	// near its node. Every cell of three stretches of mountains, each read at 25 places (its corners, its edges and inside).
	// About 10,000 places are matched with a region: some seconds on a busy runner (5.4 s once), hence its own time limit.
	it('come near the node of every cell whose places are not all in one region', { timeout: 30_000 }, () => {
		const stretches: [number, number, number, number][] = [
			[5.6, 44.7, 6.8, 45.4], // the Vercors, Chartreuse, Belledonne, Oisans and Briançonnais
			[-0.5, 42.7, 0.3, 43.0], // the Pyrenees around Cauterets, on the border of Spain
			[11.0, 46.0, 11.3, 46.7] // Trento and Merano, in the Euregio
		];
		let mixed = 0,
			near = 0,
			cells = 0;
		const s = WEATHER_GRID_DEG;
		// The places on the side of a cell are also on the side of the next one: each is matched once.
		const matched = new Map<string, string | null>();
		const regionOf = (lat: number, lon: number): string | null => {
			const key = `${Math.round(lat / (s / 4))},${Math.round(lon / (s / 4))}`;
			if (!matched.has(key)) matched.set(key, regionAt(regions, { lat, lon }));
			return matched.get(key) ?? null;
		};
		for (const [w, so, e, n] of stretches)
			for (let la = so; la <= n + 1e-9; la += s)
				for (let lo = w; lo <= e + 1e-9; lo += s) {
					const node = snapToGrid({ lat: la, lon: lo });
					const seen = new Set<string | null>();
					for (let i = 0; i <= 4; i++)
						for (let j = 0; j <= 4; j++)
							seen.add(regionOf(node.lat - s / 2 + (i * s) / 4, node.lon - s / 2 + (j * s) / 4));
					cells++;
					if (nodeNearRegionEdge(regions, node)) near++;
					if (seen.size > 1) {
						mixed++;
						expect(nodeNearRegionEdge(regions, node), `${node.lat},${node.lon}`).toBe(true);
					}
				}
		// Not a rule that holds by saying yes everywhere: some cells there are mixed, and most are not near an edge.
		expect(mixed).toBeGreaterThan(20);
		expect(cells).toBeGreaterThan(400);
		expect(near).toBeLessThan(cells);
	});
});
