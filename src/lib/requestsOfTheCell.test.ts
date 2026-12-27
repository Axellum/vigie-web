import { describe, expect, it } from 'vitest';
import { type AvalancheRegionOutlines } from './avalancheRegions';
import outlinesJson from './data/avalanche-regions.json';
import bordersJson from './data/borders.json';
import { borderArea } from './borderAreas';
import { BOXES } from './geo';
import { snapToGrid, type Borders, type Place } from './near';
import { pollensWanted } from './placeDetails';
import { PlaceState } from './placeState.svelte';
import { MARTINIQUE_BOX } from './sargassum';

// Two places of one cell of the weather's grid ask the site exactly the same (ADR 0092 of vigie-api): whether a request is made,
// and where, must not tell the API on which side of a border, of the box of Martinique or of an edge of a massif the place is,
// inside its cell. Here the place's state itself is asked, as the page builds it, for the cell's node and for the four places of
// its cell nearest its corners, over cells along borders, coasts, the boxes of the massifs and Martinique, in every state of
// the weather that changes what is asked. The e2e `e2e/requests-of-the-cell.spec.ts` counts the requests a page really makes, on
// a few pairs.
const borders = bordersJson as unknown as Borders;
const outlines = outlinesJson as unknown as AvalancheRegionOutlines;
const SERVED = Object.keys(BOXES);
const r4 = (v: number) => Math.round(v * 1e4) / 1e4;

type Weather = 'failed' | { drought: unknown; avalanche: unknown };

/** What the state of a place asks for, once its borders, the outlines of the massifs and its weather are in. */
function asks(place: Place, compact: boolean, weather: Weather): string {
	const ps = new PlaceState(() => ({
		place,
		radiusKm: 50,
		profile: null,
		lang: 'fr',
		now: 0,
		hazards: [],
		hazardsAttribution: null,
		served: SERVED,
		uncovered: [],
		compact
	}));
	const node = snapToGrid(place);
	ps.around.give(borders);
	ps.regionOutlines = outlines;
	const key = `${node.lat},${node.lon},false,false`;
	ps.weather =
		weather === 'failed'
			? { key, status: 'error' }
			: ({ key, status: 'ok', value: { daily: [], lat: node.lat, lon: node.lon, ...weather } } as never);
	const at = ps.weatherNode!;
	return [
		`weather ${at.lat},${at.lon}`,
		...ps.nearCountries.map((cc) => `warnings ${cc}`),
		`borders ${borderArea(place)}`,
		ps.regionsNeeded ? 'outlines of the massifs' : '',
		ps.catnatAsked ? 'catnat' : '',
		ps.climateAsked ? 'climate' : '',
		ps.sargassumAsked ? 'sargassum' : '',
		pollensWanted(compact, ps.cell) ? 'pollens' : '',
		ps.droughtWanted ? 'drought' : '',
		ps.avalanchesWanted ? 'avalanches' : ''
	]
		.filter(Boolean)
		.join(' | ');
}

const drought = (status: string, readOnTheFrenchPart: boolean) => ({
	status,
	maxLevel: null,
	restrictionsInForce: null,
	department: null,
	zones: [],
	availability: {},
	asOf: null,
	attribution: null,
	cellPart: readOnTheFrenchPart ? { lat: 0, lon: 0, country: 'FR' } : null
});
const avalanche = {
	status: 'active',
	coveredBy: 'x',
	regionName: 'x',
	maxLevel: 3,
	stale: false,
	attribution: null
};
// Each state of the weather that changes what is asked, for a page and for a compact place (the home map's "here").
const WEATHERS: [string, Weather][] = [
	['failed', 'failed'],
	['without summaries', { drought: null, avalanche: null }],
	[
		'no drought restriction, read on the French part of the cell',
		{ drought: drought('confirmed_none', true), avalanche: null }
	],
	[
		'drought zones, read on the French part of the cell',
		{ drought: drought('available', true), avalanche: null }
	],
	['no drought restriction at the node', { drought: drought('confirmed_none', false), avalanche: null }],
	['an avalanche bulletin in force', { drought: null, avalanche }]
];

// The cells within 0.2° of each centre (9 × 9 nodes).
const ZONES: [string, number, number][] = [
	['Halluin, France and Belgium', 50.8, 3.1],
	['Annemasse, France and Switzerland', 46.2, 6.25],
	['Briançon, France and Italy, massifs', 44.9, 6.75],
	['Menton, France, Italy and Monaco', 43.75, 7.5],
	['Hendaye, France and Spain', 43.35, -1.75],
	['at sea off Brittany', 48.0, -5.1],
	['the west edge of the boxes of the massifs of the Alps', 45.0, 5.2],
	// The box of the sargassum of Martinique, at two opposite corners.
	['the south-west corner of the box of Martinique', MARTINIQUE_BOX[1], MARTINIQUE_BOX[0]],
	['the north-east corner of the box of Martinique', MARTINIQUE_BOX[3], MARTINIQUE_BOX[2]],
	// Where the areas of the borders meet (borderAreas.ts): France's, in Germany and off Sardinia, and three others.
	['the north-east corner of the area of France', 52, 10],
	['the south-east corner of the area of France', 41, 10],
	['the corner of four areas of the borders, in Africa', 7.5, 45]
];
const NEAR_THE_CORNERS = [-0.0249, 0.0249];

function nodesAround(lat0: number, lon0: number): Place[] {
	const out: Place[] = [];
	for (let i = -4; i <= 4; i++)
		for (let j = -4; j <= 4; j++) out.push(snapToGrid({ lat: lat0 + i * 0.05, lon: lon0 + j * 0.05 }));
	return out;
}

describe('two places of one cell', () => {
	for (const [zone, lat0, lon0] of ZONES)
		it(`ask the site the same, near ${zone}`, { timeout: 120_000 }, () => {
			const differ: string[] = [];
			for (const node of nodesAround(lat0, lon0))
				for (const compact of [false, true])
					for (const [name, weather] of WEATHERS) {
						const ofTheNode = asks(node, compact, weather);
						for (const dy of NEAR_THE_CORNERS)
							for (const dx of NEAR_THE_CORNERS) {
								const place = { lat: r4(node.lat + dy), lon: r4(node.lon + dx) };
								const ofThePlace = asks(place, compact, weather);
								if (ofThePlace !== ofTheNode)
									differ.push(
										`${place.lat},${place.lon} (${compact ? 'compact' : 'page'}, weather ${name}): ${ofThePlace} — its node ${node.lat},${node.lon}: ${ofTheNode}`
									);
							}
					}
			expect(differ.slice(0, 5), `${differ.length} places ask otherwise than their node`).toEqual([]);
		});
});
