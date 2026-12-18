import { describe, expect, it } from 'vitest';
import outlines from './data/avalanche-regions.json';
import {
	AVALANCHE_REGION_BOXES,
	CELL_REACH_DEG,
	inAvalancheRegionBoxes,
	regionAt,
	type AvalancheRegionOutlines
} from './avalancheRegions';
import { snapToGrid } from './near';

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
