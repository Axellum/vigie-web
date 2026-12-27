// Where the map opens for a visitor who follows no place: the country or the territory they are likely in, told by the time zone
// of their browser, then by its language. Nothing is asked of them, sent or kept. When these leave a doubt between places far
// apart, the view is wide enough to hold them all; when they tell nothing, it is mainland France.
import { countryBox, type Box } from './geo';

export interface VisitorView {
	box: Box;
	/** The country or territory, when there is only one. */
	country: string | null;
}

const FRANCE: Box = [-5.2, 41.3, 9.6, 51.2];

/** Where the box of the borders ($lib/geo) is far wider than where people live: without the Canaries, Madeira or the Arctic. */
const MAINLANDS: Record<string, Box> = {
	FR: FRANCE,
	ES: [-9.4, 35.9, 4.4, 43.9],
	PT: [-9.6, 36.9, -6.1, 42.2],
	CA: [-135, 42, -52.6, 60],
	NO: [4.4, 57.9, 31.2, 71.3]
};

/** The territories of France, each with its own zone. Their boxes hold the islands where people live, not every reef. */
const TERRITORIES: Record<string, { zones: string[]; box: Box }> = {
	GP: { zones: ['America/Guadeloupe'], box: [-61.85, 15.8, -60.95, 16.55] },
	MQ: { zones: ['America/Martinique'], box: [-61.25, 14.38, -60.8, 14.9] },
	GF: { zones: ['America/Cayenne'], box: [-54.62, 2.11, -51.6, 5.8] },
	RE: { zones: ['Indian/Reunion'], box: [55.2, -21.4, 55.86, -20.85] },
	YT: { zones: ['Indian/Mayotte'], box: [45, -13.02, 45.32, -12.62] },
	PM: { zones: ['America/Miquelon'], box: [-56.45, 46.73, -56.1, 47.16] },
	MF: { zones: ['America/Marigot'], box: [-63.18, 17.98, -62.96, 18.15] },
	BL: { zones: ['America/St_Barthelemy'], box: [-62.95, 17.85, -62.77, 17.97] },
	PF: { zones: ['Pacific/Tahiti'], box: [-152, -18, -148.9, -16.2] },
	NC: { zones: ['Pacific/Noumea'], box: [163.5, -22.9, 168.2, -19.5] },
	WF: { zones: ['Pacific/Wallis'], box: [-176.3, -13.42, -176.05, -13.15] }
};

/** Archipelagos with a zone of their own, far from the main part of their country. */
const ISLANDS: Record<string, { country: string; box: Box }> = {
	'Pacific/Marquesas': { country: 'PF', box: [-140.9, -10.7, -138.3, -7.8] },
	'Pacific/Gambier': { country: 'PF', box: [-135.3, -23.4, -134.6, -22.9] },
	'Atlantic/Canary': { country: 'ES', box: [-18.3, 27.5, -13.3, 29.5] },
	'Africa/Ceuta': { country: 'ES', box: [-6.5, 35, -2.5, 37] },
	'Atlantic/Azores': { country: 'PT', box: [-31.4, 36.8, -24.9, 39.9] },
	'Atlantic/Madeira': { country: 'PT', box: [-17.4, 32.3, -16.2, 33.2] },
	'Pacific/Honolulu': { country: 'US', box: [-160.4, 18.8, -154.7, 22.4] },
	'America/Anchorage': { country: 'US', box: [-168, 54.5, -130, 71.5] }
};

// Some devices name the zone of a neighbour with the same clock, since the time zone database merged them (`backward`): the
// clock of Guadeloupe is that of Puerto Rico, La Réunion's that of Dubai, Mayotte's that of Nairobi, Wallis's that of Tarawa.
// In French, the visitor may be in the territory or in the place named: the view holds both, unless the language says which.
const NEIGHBOURS: { zones: string[]; territories: string[]; box: Box }[] = [
	{
		zones: [
			'America/Puerto_Rico',
			'America/Port_of_Spain',
			'America/Curacao',
			'America/St_Thomas',
			'America/Virgin',
			'America/Lower_Princes',
			'America/Kralendijk'
		],
		territories: ['GP', 'MQ', 'MF', 'BL'],
		box: [-67.5, 10, -59.4, 18.8]
	},
	{
		zones: ['Asia/Dubai', 'Asia/Muscat', 'Indian/Mauritius', 'Indian/Mahe'],
		territories: ['RE'],
		box: [45, -22, 60, 27]
	},
	{ zones: ['Africa/Nairobi'], territories: ['YT'], box: [33, -14, 51, 6] },
	{
		zones: ['Pacific/Tarawa', 'Pacific/Majuro', 'Pacific/Fiji'],
		territories: ['WF'],
		box: [170, -21, 187, 4]
	}
];

// The same merger for countries next to each other: the language's own country, when it is one that shares the zone.
const SHARED: Record<string, string[]> = {
	'Europe/Brussels': ['LU', 'NL'],
	'Europe/Berlin': ['DK', 'NO', 'SE'],
	'Europe/Paris': ['MC'],
	'Europe/Zurich': ['LI'],
	'Europe/Rome': ['SM', 'VA'],
	'Europe/Prague': ['SK'],
	'Europe/Belgrade': ['BA', 'HR', 'ME', 'MK', 'SI'],
	'Europe/London': ['IE']
};

const viewOf = (country: string): VisitorView | null => {
	const box = MAINLANDS[country] ?? TERRITORIES[country]?.box ?? countryBox(country);
	return box && { box, country };
};

/** The region a language tag names (« fr-BE », « zh-Hant-TW »), or null. */
function regionOf(language: string | undefined): string | null {
	return /^[a-z]{2,3}(?:-[a-z]{4})?-([a-z]{2})(?:-|$)/i.exec(language ?? '')?.[1].toUpperCase() ?? null;
}

/**
 * The view told by the zones known here, at once, or null when the list of the zones of the world is needed (`worldView`):
 * France and its territories, and the names their devices may give instead.
 */
export function nearView(zone: string | undefined, language: string | undefined): VisitorView | null {
	const region = regionOf(language);
	if (zone === 'Europe/Paris') return viewOf(region && SHARED[zone].includes(region) ? region : 'FR');
	for (const [country, t] of Object.entries(TERRITORIES))
		if (t.zones.includes(zone ?? '')) return viewOf(country);
	const shared = NEIGHBOURS.find((n) => n.zones.includes(zone ?? ''));
	if (shared && region && shared.territories.includes(region)) return viewOf(region);
	if (shared && /^fr(-FR)?$/i.test(language ?? '')) return { box: shared.box, country: null };
	const island = ISLANDS[zone ?? ''];
	if (island) return { box: island.box, country: island.country };
	// No place in the zone (« UTC », as browsers that hide it say): the country of the language, but the one of « en-US », which
	// those browsers say too, tells nothing.
	if (!zone?.includes('/') || zone.startsWith('Etc/'))
		return (region && region !== 'US' && viewOf(region)) || viewOf('FR');
	return null;
}

/** The view of any other zone, from the list of the zones by country ($lib/data/visitor-zones.json). France for an unknown one. */
export function worldView(
	zone: string,
	language: string | undefined,
	{ countries, far }: { countries: Record<string, string>; far: Record<string, number[]> }
): VisitorView {
	const region = regionOf(language);
	if (region && SHARED[zone]?.includes(region)) return viewOf(region) ?? viewOf('FR')!;
	const country = Object.keys(countries).find((c) => countries[c].split(' ').includes(zone));
	// A town far from the main land of its country, or of a country without a box: around it.
	const town = far[zone];
	if (country && town) return { box: [town[0] - 4, town[1] - 3, town[0] + 4, town[1] + 3], country };
	return (country && viewOf(country)) || viewOf('FR')!;
}

/** What the browser says of itself. */
export function visitorSays(): { zone: string | undefined; language: string | undefined } {
	return { zone: Intl.DateTimeFormat().resolvedOptions().timeZone, language: navigator.language };
}
