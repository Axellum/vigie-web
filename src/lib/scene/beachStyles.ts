// How each beach is drawn: its own sand, rock and water, what one knows it by, and what stands and moves in front.
import type { Coast, LandHour, LandStyle } from './coast';
import {
	aval,
	caique,
	costaeres,
	crest,
	granite,
	kayaks,
	oratory,
	palace,
	paragliders,
	parasols,
	pier,
	redRocks,
	sails,
	tents,
	umbrellaPine,
	type Moving,
	type OnSand,
	type SandSpot
} from './landmarks';
import {
	agave,
	baleines,
	basqueFront,
	blancNez,
	blueChairs,
	canaille,
	cassisHarbour,
	collioureHouses,
	breakwater,
	cassisCastle,
	catalanBoats,
	collioureTower,
	deauvilleBeach,
	fishLock,
	flobarts,
	fortNational,
	negresco,
	offshoreSails,
	palings,
	pointus,
	ramparts,
	rhune,
	royalCastle,
	tamarisks,
	tunaBoats,
	villas
} from './landmarks2';
import type { Ink } from './paint';

export interface BeachStyle extends LandStyle {
	/** Truer than the mean colours of its file. */
	colours?: Partial<Pick<Coast, 'sand' | 'rock' | 'water'>>;
	/** Built or fallen on the shore, under the sand of the foreground: a sea front, rocks in the water. */
	ashore?(g: Ink, spot: SandSpot, h: LandHour): void;
	/** Dune grass in the foreground. */
	grass?: boolean;
	walker?: { at?: number; board?: boolean };
	onSand?: OnSand;
	moving?: Moving;
	/** What the wind moves right before the eye. */
	near?(g: Ink, spot: SandSpot, gust: number, wave: (turns: number, phase: number) => number): void;
}

export const BEACH_STYLES: Record<string, BeachStyle> = {
	hossegor: { landmarks: [pier], ownLights: [1], grass: true, walker: { board: true } },
	biarritz: { landmarks: [palace], onSand: tents, walker: { at: 0.44 } },
	pilat: {
		colours: { sand: '#ecd9ae' },
		grass: true,
		walker: { at: 0.36 },
		onSand: crest,
		moving: paragliders
	},
	etretat: {
		colours: { rock: '#f6efe0', sand: '#c3beb4' },
		ground: '#b7b3ab',
		landmarks: [aval],
		onSand: caique,
		walker: { at: 0.46 }
	},
	stguirec: {
		colours: { rock: '#e2a48c', sand: '#e6cdb4' },
		bareNearby: true,
		landmarks: [costaeres, oratory],
		onSand: granite,
		walker: { at: 0.6 }
	},
	sables: { landmarks: sails, onSand: parasols, walker: { at: 0.52 } },
	envau: {
		colours: { rock: '#f7efe0', water: '#22b3b4', sand: '#f1e7d4' },
		ground: '#e9e0cf',
		walker: { at: 0.5 },
		moving: kayaks
	},
	palombaggia: {
		colours: { rock: '#d9805c', water: '#2fbcc0', sand: '#f6e6c4' },
		landmarks: [redRocks],
		onSand: umbrellaPine,
		walker: { at: 0.4 }
	},
	saintmalo: {
		colours: { rock: '#d8cbb6', sand: '#e3d3b4' },
		town: {
			walls: ['#ddd2c1', '#cdbfa9', '#e6dccb'],
			roofs: ['#4c5663', '#5b6270'],
			roofM: 5,
			chimneys: true
		},
		landmarks: [ramparts, fortNational],
		// The one behind the fort.
		ownLights: [1],
		onSand: breakwater,
		walker: { at: 0.53 }
	},
	deauville: {
		colours: { sand: '#ecdcb6' },
		town: { walls: ['#f3e7d0', '#e9d6b8', '#f7f0e2'], roofs: ['#9a5a48', '#6f5a52'], roofM: 6 },
		landmarks: [villas, ...offshoreSails],
		// Those across the estuary would shine through the villas and the hill.
		ownLights: [2, 3, 5, 6, 10],
		onSand: deauvilleBeach,
		walker: { at: 0.46 }
	},
	wissant: {
		colours: { rock: '#f7f2e4', sand: '#e6d5ae' },
		grass: true,
		landmarks: [blancNez],
		onSand: flobarts,
		walker: { at: 0.34, board: true }
	},
	conche: {
		colours: { sand: '#eedfbb' },
		town: { walls: ['#fbf7ee'], roofs: ['#b4634a'], roofM: 3 },
		grass: true,
		landmarks: [baleines, fishLock],
		ownLights: [2],
		onSand: palings,
		walker: { at: 0.52 }
	},
	luz: {
		colours: { sand: '#efdcb4', rock: '#b9b7a4' },
		town: { walls: ['#fbf7ee', '#f4efe2'], roofs: ['#b4523c', '#a4483a'], roofM: 4, chimneys: true },
		landmarks: [rhune, basqueFront, ...tunaBoats],
		onSand: tamarisks,
		walker: { at: 0.46 }
	},
	collioure: {
		colours: { sand: '#ecd7b0', water: '#2a9bb8', rock: '#c6a27e' },
		town: {
			walls: ['#eaa88c', '#f2d08a', '#f6e8d0', '#dd8f7c', '#e8c2a0'],
			roofs: ['#b9634a', '#a8553f'],
			roofM: 3
		},
		landmarks: [collioureHouses, royalCastle, collioureTower],
		onSand: catalanBoats,
		walker: { at: 0.4 }
	},
	cassis: {
		colours: { rock: '#d99c66', water: '#259fb4', sand: '#e9d9bb' },
		town: { walls: ['#f0c9a0', '#f7e3bd', '#e8a98c', '#f9f0dd'], roofs: ['#b9634a'], roofM: 3 },
		landmarks: [canaille, cassisCastle, cassisHarbour, ...pointus],
		// All far off: they stand behind the cape and the hill of the castle.
		ownLights: [0, 1, 2, 3, 4, 5, 6, 7],
		onSand: agave,
		walker: { at: 0.46 }
	},
	nice: {
		colours: { water: '#1f97c4', sand: '#c9c3b8' },
		ground: '#a9a49b',
		town: { walls: ['#fbf1df', '#f3d9b4', '#eec3a8', '#f7ecd6'], roofs: ['#c4714f', '#b05f45'], roofM: 4 },
		landmarks: [negresco],
		onSand: blueChairs,
		walker: { at: 0.45 }
	}
};
