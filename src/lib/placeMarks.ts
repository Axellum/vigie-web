// What the pill of a beach or of a ski area says of the place itself, beside its weather: at a beach how full the sea is, whether it
// rises and the hour of its next high or low water; at a ski area how far down the snow comes and how deep it lies at the top. The
// tides come from one answer of the API for every beach of France (`GET /v1/beaches/tides`), which the site serves without the
// identifiers and the beaches of lakes as `/data/beach-tides.json`; the snow from `/data/ski.json`, which the site already had.
// Pure functions, shared by the server and the page.
import { calendarDay, clock, minus } from './format';
import { translator, type Lang } from './i18n';
import { decimal } from './langRules';
import { HARDLY_ANY_M, portNow } from './tidePorts';
import type { TideExtreme } from './tides';

export const BEACH_TIDES_FIELDS = ['lat', 'lon', 'curve'] as const;

/**
 * The answer of `/data/beach-tides.json`: the turns of the sea at each beach by the sea. `usable` false: the API cannot be read, or
 * is older than its `/v1/beaches/tides`; the pills then have their flag alone.
 */
export type BeachTidesAnswer =
	| { usable: false }
	| {
			usable: true;
			/** The times of the curves count from here (UTC epoch seconds); they hold the turns up to `endUtc` and the next one. */
			startUtc: number;
			endUtc: number;
			/** The curves the beaches name: `[minutes from startUtc, 1 high or 0 low, cm above the mean sea level]`, in time order. */
			curves: [number, number, number][][];
			fields: readonly string[];
			/** One row per beach that has a tide: its point and the position of its curve in `curves`. */
			beaches: [number, number, number][];
			attribution: string | null;
	  };

const finite = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/** The API's answer of `GET /v1/beaches/tides` as the site serves it; a beach without a curve is left out. */
export function beachTidesFromApi(body: unknown): BeachTidesAnswer {
	const b = body && typeof body === 'object' ? (body as Record<string, unknown>) : null;
	if (!b || !Array.isArray(b.fields) || !Array.isArray(b.beaches) || !Array.isArray(b.curves))
		return { usable: false };
	if (!finite(b.start_utc) || !finite(b.end_utc)) return { usable: false };
	const [la, lo, cu] = BEACH_TIDES_FIELDS.map((name) => (b.fields as unknown[]).indexOf(name));
	if ([la, lo, cu].some((i) => i < 0)) return { usable: false };
	const curves = b.curves.map((curve: unknown) =>
		Array.isArray(curve) && curve.every((turn) => Array.isArray(turn) && turn.slice(0, 3).every(finite))
			? curve.map((turn): [number, number, number] => [turn[0], turn[1], turn[2]])
			: []
	);
	const beaches: [number, number, number][] = [];
	for (const row of b.beaches) {
		if (!Array.isArray(row)) continue;
		const [lat, lon, curve] = [row[la], row[lo], row[cu]];
		if (finite(lat) && finite(lon) && finite(curve) && (curves[curve]?.length ?? 0) >= 2)
			beaches.push([lat, lon, curve]);
	}
	return {
		usable: true,
		startUtc: b.start_utc,
		endUtc: b.end_utc,
		curves,
		fields: BEACH_TIDES_FIELDS,
		beaches,
		attribution: typeof b.attribution === 'string' && b.attribution ? b.attribution : null
	};
}

/** A beach by its point, as the list of the places and that of the tides both give it. */
export const beachKey = (p: { lat: number; lon: number }) => `${p.lat},${p.lon}`;

/** The turns of the sea at each beach of an answer, by its point; the beaches of one gauge share theirs. */
export function beachTides(answer: BeachTidesAnswer): Map<string, TideExtreme[]> {
	const out = new Map<string, TideExtreme[]>();
	if (!answer.usable) return out;
	const curves = answer.curves.map((curve) =>
		curve.map(([minutes, high, cm], i): TideExtreme => ({
			t: answer.startUtc + minutes * 60,
			kind: high ? 'high' : 'low',
			h: cm / 100,
			range: i ? Math.abs(cm - curve[i - 1][2]) / 100 : null
		}))
	);
	for (const [lat, lon, curve] of answer.beaches) out.set(beachKey({ lat, lon }), curves[curve]);
	return out;
}

/** The turns of the sea at a beach and who they come from, for its card. */
export interface BeachTurns {
	extremes: readonly TideExtreme[];
	credit: string | null;
}

/** The sea at a beach at an instant: how full it is, from 0 (low water) to 1 (high water), and its next turn. */
export interface TideMark {
	full: number;
	rising: boolean;
	/** The next high (`rising`) or low water, UTC epoch seconds. */
	next: number;
}

/** The sea at an instant between two turns of `extremes`; null outside them, and where there is hardly any tide. */
export function tideMark(extremes: readonly TideExtreme[] | undefined, t: number): TideMark | null {
	const now = extremes ? portNow(extremes, t) : null;
	if (!now || now.range < HARDLY_ANY_M) return null;
	// Hundredths: a pill is drawn again when its water moves, not at each second.
	return { full: Math.round(now.full * 100) / 100, rising: now.rising, next: now.next.t };
}

/**
 * The snow of a ski area by the snow model: how far down it comes, from 0 (bare) to 1 (to the foot), and how deep it is at the top;
 * each null when the model does not say.
 */
export interface SnowMark {
	fill: number | null;
	topCm: number | null;
	/** The day of the model, "2026-12-16", when it is worth saying (a card, not a pill). */
	day?: string | null;
}

/**
 * Météo-France writes its snow model every day; when it stops (nine days in December 2026), the pills no longer tell the depth
 * after `SNOW_TOLD_DAYS`, and the snow is no longer drawn nor said after `SNOW_DRAWN_DAYS`.
 */
export const SNOW_TOLD_DAYS = 3;
export const SNOW_DRAWN_DAYS = 15;
/** The depth is that of today: not told of an instant farther ahead (seconds). */
const SNOW_AHEAD_S = 12 * 3600;

/** What a pill shows of `mark`, from the model of `day`, at the instant `t` (null: a whole day); null when the model is too old. */
export function snowAt(
	mark: SnowMark | null | undefined,
	day: string | null,
	now: number,
	t: number | null
): SnowMark | null {
	const age = day ? Math.floor(now / 86_400) - Date.parse(`${day}T00:00:00Z`) / 86_400_000 : NaN;
	if (!mark || !(age <= SNOW_DRAWN_DAYS)) return null;
	const told = age <= SNOW_TOLD_DAYS && t !== null && t - now <= SNOW_AHEAD_S;
	return told ? mark : { ...mark, topCm: null };
}

export function snowMark(area: {
	snowModelStatus: string;
	snowFillRatio: number | null;
	topDepthCm: number | null;
}): SnowMark {
	if (area.snowModelStatus !== 'available') return { fill: null, topCm: null };
	return {
		fill: finite(area.snowFillRatio) ? Math.max(0, Math.min(1, area.snowFillRatio)) : null,
		topCm: finite(area.topDepthCm) && area.topDepthCm >= 0 ? Math.round(area.topDepthCm) : null
	};
}

/** The clock of a beach of France, overseas included: the hour of a high water is told as it is on the beach. */
export function franceZone(lat: number, lon: number): string {
	if (lat > 40 && lon > -10) return 'Europe/Paris';
	if (lat > 40) return 'America/Miquelon';
	if (lon < -57) return 'America/Martinique'; // the whole of the French West Indies keeps its hour
	if (lon < 0) return 'America/Cayenne';
	return lon < 50 ? 'Indian/Mayotte' : 'Indian/Reunion';
}

/** How far ahead of UTC the clock of a zone is at an instant (seconds). */
export function zoneOffset(timeZone: string, t: number): number {
	const parts = new Intl.DateTimeFormat('en-GB', {
		timeZone,
		year: 'numeric',
		month: '2-digit',
		day: '2-digit',
		hour: '2-digit',
		minute: '2-digit',
		hourCycle: 'h23'
	}).formatToParts(t * 1000);
	const of = (type: string) => Number(parts.find((p) => p.type === type)?.value);
	const local = Date.UTC(of('year'), of('month') - 1, of('day'), of('hour'), of('minute')) / 1000;
	return local - Math.floor(t / 60) * 60;
}

/** A depth of snow: "35 cm", "1.6 m" from a metre. */
export function snowDepth(lang: Lang, cm: number): string {
	if (cm < 100) return `${cm}\u00a0cm`;
	const m = minus((cm / 100).toFixed(1));
	return `${decimal(lang, m)}\u00a0m`;
}

/** What a beach or a ski area shows of itself on its pill; both absent for a town. */
export interface PlaceState {
	lat: number;
	lon: number;
	tide?: TideMark | null;
	snow?: SnowMark | null;
}

/** The second line of the pill: "haute 5 h 56", "neige 1,6 m"; null when there is nothing to say. */
export function pillLine(lang: Lang, p: PlaceState): string | null {
	const tr = translator(lang);
	if (p.tide)
		return tr(p.tide.rising ? 'towns.tideHigh' : 'towns.tideLow', {
			time: clock(lang, p.tide.next, franceZone(p.lat, p.lon))
		});
	if (p.snow?.topCm != null)
		return p.snow.topCm ? tr('towns.snow', { depth: snowDepth(lang, p.snow.topCm) }) : tr('towns.snowNone');
	return null;
}

/** The same in full words, for a screen reader and the cards, the snow with the day of its model when it is given. */
export function placeSaid(lang: Lang, p: PlaceState): string | null {
	const tr = translator(lang);
	if (p.tide)
		return tr(p.tide.rising ? 'towns.tideRisingSaid' : 'towns.tideFallingSaid', {
			time: clock(lang, p.tide.next, franceZone(p.lat, p.lon))
		});
	if (p.snow?.topCm != null) {
		const said = p.snow.topCm
			? tr('towns.snowSaid', { depth: snowDepth(lang, p.snow.topCm) })
			: tr('towns.snowNoneSaid');
		if (!p.snow.day) return said;
		// Fifteen days old at most (`SNOW_DRAWN_DAYS`): its year would only be longer to read.
		const date = calendarDay(lang, p.snow.day).replace(/ \d{4}$/, '');
		return `${said} (${tr('towns.snowDay', { date })})`;
	}
	return null;
}
