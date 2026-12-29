// The ports of the map of the tides: a dozen of France, each read from the API's own tide of that point (`/v1/tides`, the harmonics
// of its REFMAR gauge where there is one), so that the hours on the map are those of the curve a touch opens. The grid that
// colours the sea is coarser. One answer for every visitor (`/data/tide-ports.json`), assembled by the server.
import { type Lang, phrase } from './i18n';
import type { Box } from './geo';
import type { TideExtreme } from './tides';

/** Where a port's label goes beside its point: right, left, above, below. */
export type PortSide = 'r' | 'l' | 't' | 'b';

export interface TidePort {
	id: string;
	name: string;
	/** On the 0.05 degree grid the site asks the tide on, so that the label and the curve are of the same point. */
	lat: number;
	lon: number;
	/** The sides its label takes, the best first. */
	sides: readonly PortSide[];
	/** Which labels are kept where they do not all fit: the lowest first. */
	rank: number;
}

/** In the order the high water passes along the coast, then the Mediterranean. */
export const TIDE_PORTS: readonly TidePort[] = [
	{ id: 'biarritz', name: 'Biarritz', lat: 43.5, lon: -1.55, sides: ['r', 'l', 'b'], rank: 4 },
	{ id: 'la-rochelle', name: 'La Rochelle', lat: 46.15, lon: -1.2, sides: ['r', 'l'], rank: 3 },
	{ id: 'saint-nazaire', name: 'Saint-Nazaire', lat: 47.25, lon: -2.2, sides: ['r', 'l'], rank: 7 },
	{ id: 'brest', name: 'Brest', lat: 48.4, lon: -4.5, sides: ['l', 't', 'b'], rank: 0 },
	{ id: 'saint-malo', name: 'Saint-Malo', lat: 48.65, lon: -2.05, sides: ['r', 'b', 't'], rank: 1 },
	{ id: 'cherbourg', name: 'Cherbourg', lat: 49.65, lon: -1.6, sides: ['t', 'l'], rank: 8 },
	{ id: 'le-havre', name: 'Le Havre', lat: 49.5, lon: 0.1, sides: ['r', 'b'], rank: 5 },
	{ id: 'boulogne', name: 'Boulogne', lat: 50.75, lon: 1.6, sides: ['r', 'l'], rank: 9 },
	{ id: 'dunkerque', name: 'Dunkerque', lat: 51.05, lon: 2.35, sides: ['r', 't', 'l'], rank: 2 },
	{ id: 'marseille', name: 'Marseille', lat: 43.3, lon: 5.35, sides: ['t', 'b', 'r'], rank: 6 }
];

/** The one the French coefficient is worked out at. */
export const COEFFICIENT_PORT = TIDE_PORTS.find((p) => p.id === 'brest')!;
/** The ports one high water passes, one after the other. */
export const JOURNEY = [
	'biarritz',
	'brest',
	'saint-malo',
	'cherbourg',
	'le-havre',
	'boulogne',
	'dunkerque'
] as const;
const JOURNEY_FROM = 'brest';

/** Under this range (m) a port has "hardly any tide": its hours mean little, and no arrow is drawn. */
export const HARDLY_ANY_M = 0.5;

/** "à Brest", "au Havre"; "at Brest", "at Le Havre". */
export function atPort(lang: Lang, name: string): string {
	if (lang !== 'fr') return phrase(lang, 'at {name}').replace('{name}', name);
	return name.startsWith('Le ') ? `au ${name.slice(3)}` : `à ${name}`;
}

export interface PortTide {
	id: string;
	/** The high and low waters from a tide before now to about six days on, in time order. */
	extremes: TideExtreme[];
}

/** What a tide gauge measures above (or under) the computed tide, a mean over 12 hours: the wind, the pressure, the season. */
export interface WeatherGap {
	station: string;
	cm: number;
	/** When the gauge measured last (UTC epoch seconds). */
	measured: number;
}

export interface TidePortsData {
	ports: PortTide[];
	gaps: WeatherGap[];
	/** The coefficients the API estimates, one per high water at Brest, over two weeks. */
	coefficients: { t: number; value: number }[];
	/** Of the computed tides, then of the gauges when `gaps` has any. */
	attributions: string[];
}

/** The gauge's gap in an answer of `/v1/tides?correct=true`; null when nothing was measured lately near the point. */
export function weatherGapFromApi(body: unknown): (WeatherGap & { attribution: string | null }) | null {
	const c = (body as { correction?: Record<string, unknown> } | null)?.correction;
	if (!c || c.applied !== true) return null;
	const station = (c.station as { name?: unknown } | null)?.name;
	const { anomaly_m: m, measured_utc: at } = c;
	if (typeof station !== 'string' || !station || typeof m !== 'number' || !Number.isFinite(m)) return null;
	if (typeof at !== 'number' || !Number.isFinite(at)) return null;
	return {
		station,
		cm: Math.round(m * 100),
		measured: at,
		attribution: typeof c.attribution === 'string' && c.attribution ? c.attribution : null
	};
}

export interface PortNow {
	/** The next high or low water. */
	next: TideExtreme;
	rising: boolean;
	/** How full the tide is, from 0 (low water) to 1 (high water). */
	full: number;
	/** From the low to the high water of the tide under way (m). */
	range: number;
	/** The next high water, null past the end of the list. */
	nextHigh: TideExtreme | null;
	/** Within a few minutes of its high or low water, where the level hardly moves. */
	slack: 'high' | 'low' | null;
}

/** The tide of a port at an instant, between its two high or low waters around it; null outside the list. */
export function portNow(extremes: readonly TideExtreme[], t: number): PortNow | null {
	const i = extremes.findIndex((e) => e.t > t);
	if (i <= 0) return null;
	const before = extremes[i - 1];
	const next = extremes[i];
	if (before.kind === next.kind) return null;
	const rising = next.kind === 'high';
	// Between two of them the sea goes up or down as half a turn of a wheel.
	const done = (1 - Math.cos((Math.PI * (t - before.t)) / (next.t - before.t))) / 2;
	const full = rising ? done : 1 - done;
	return {
		next,
		rising,
		full,
		range: Math.abs(next.h - before.h),
		nextHigh: extremes.slice(i).find((e) => e.kind === 'high') ?? null,
		slack: full > 0.96 ? 'high' : full < 0.04 ? 'low' : null
	};
}

export interface Stop {
	id: string;
	name: string;
	t: number;
}

const HALF_TIDE_S = 6.2 * 3600;

/** One high water followed from port to port: the one nearest an instant at the first port, then the next one of each. */
export function journey(ports: readonly PortTide[], t: number): Stop[] {
	const out: Stop[] = [];
	for (const id of JOURNEY) {
		const highs = ports.find((p) => p.id === id)?.extremes.filter((e) => e.kind === 'high') ?? [];
		const last = out.at(-1);
		const high = last
			? // The wave never takes half a tide between two of these ports: a gap in the list is left out, not jumped over.
				highs.find((e) => e.t >= last.t - 1800 && e.t < last.t + HALF_TIDE_S)
			: highs.reduce<TideExtreme | undefined>(
					(best, e) => (!best || Math.abs(e.t - t) < Math.abs(best.t - t) ? e : best),
					undefined
				);
		if (high) out.push({ id, name: TIDE_PORTS.find((p) => p.id === id)!.name, t: high.t });
	}
	return out;
}

/** How long that high water takes from Brest to the last port of the journey (seconds); null without both. */
export function journeyTime(stops: readonly Stop[]): { from: Stop; to: Stop; s: number } | null {
	const from = stops.find((s) => s.id === JOURNEY_FROM);
	const to = stops.at(-1);
	return from && to && to.id === JOURNEY[JOURNEY.length - 1] ? { from, to, s: to.t - from.t } : null;
}

/** The highest coefficient of a day (its bounds in epoch seconds); null when the list has none in it. */
export function dayCoefficient(
	list: readonly { t: number; value: number }[],
	from: number,
	to: number
): number | null {
	const values = list.filter((c) => c.t >= from && c.t < to).map((c) => c.value);
	return values.length ? Math.max(...values) : null;
}

/** The instant of a list nearest a wanted one among those of a day (its bounds in epoch seconds); null when the day has none. */
export function instantOfDay(
	list: readonly { t: number }[],
	from: number,
	to: number,
	wanted: number
): number | null {
	let best: number | null = null;
	for (const { t } of list)
		if (t >= from && t < to && (best === null || Math.abs(t - wanted) < Math.abs(best - wanted))) best = t;
	return best;
}

/** The coefficient of the high water nearest an instant, within a day of it. */
export function coefficientAt(list: readonly { t: number; value: number }[], t: number): number | null {
	let best: { t: number; value: number } | null = null;
	for (const c of list) if (!best || Math.abs(c.t - t) < Math.abs(best.t - t)) best = c;
	return best && Math.abs(best.t - t) < 86_400 ? best.value : null;
}

/** How long the sea falls, on average, from a high water to the low water after it (seconds). */
const FALLS_S = 22_350;
/**
 * The coefficient of a high or low water: that of its own tide, not of the high water nearest to now, which just after a low water is
 * still the last one. A low water has that of the high water it falls from, and a high water that of the high water of Brest it comes
 * from, up to half a day before it in the east of the Channel (eight hours at Dunkerque), an hour and a half after it at most in the
 * south. Null when the list does not have it: never the one of another tide.
 */
export function coefficientOf(
	list: readonly { t: number; value: number }[],
	turn: { t: number; kind: 'high' | 'low' }
): number | null {
	const high = turn.kind === 'low' ? turn.t - FALLS_S : turn.t;
	let own: { t: number; value: number } | null = null;
	for (const c of list) if (c.t >= high - 43_200 && c.t <= high + 5_400 && (!own || c.t > own.t)) own = c;
	return own?.value ?? null;
}

export type TideForce = 'great' | 'strong' | 'modest' | 'small';
/** The coefficients of the high waters among `turns`, in their order: one for each, none for a high water the list does not have. */
export function coefficientsOf(
	list: readonly { t: number; value: number }[],
	turns: readonly { t: number; kind: 'high' | 'low' }[]
): number[] {
	return turns.flatMap((e) => (e.kind === 'high' ? (coefficientOf(list, e) ?? []) : []));
}

/** The usual words for a coefficient: 95 and over a great tide, 70 the mean of all tides, under 50 a small one. */
export function tideForce(coefficient: number): TideForce {
	return coefficient >= 95 ? 'great' : coefficient >= 70 ? 'strong' : coefficient >= 50 ? 'modest' : 'small';
}

/** Whether a view has one of the ports in it: the ports, the coefficients and the gauges are read and said only then. */
export function portsInView(view: Box | null): TidePort[] {
	if (!view) return [];
	const [west, south, east, north] = view;
	return TIDE_PORTS.filter((p) => p.lat >= south && p.lat <= north && p.lon >= west && p.lon <= east);
}
