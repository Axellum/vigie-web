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
	}
};
