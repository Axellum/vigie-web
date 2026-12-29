// The pins of the sea map: for each spot that can be judged for the activity chosen, its verdict and the few figures that activity
// is judged on — the swell for the surf, the wind for the kite and the boat, the tide for shore fishing — with the way the tide goes,
// on every pin, and the wind of the hour on the others too when the visitor asks for it (« Vent sur les plages »). The verdicts are the API's (`/v1/activities/overview`), the figures of the current hour too (`/v1/surf/overview`,
// joined by the spot's id); a figure the API did not give is left out, never guessed. Nothing here is for safety.
import { activityText, type ActivityId, type Verdict } from '../activities';
import { number } from '../format';
import type { Lang } from '../i18n';
import { plainColonOf } from '../langRules';
import { compass, surfText, tideWay, type SurfSpotNow } from '../surf';
import type { WindUnit } from './choice';
import { VERDICT_RANK, type SeaRow } from './overview';
import { seaText } from './text';
import { KMH_PER_KN, windText } from './units';

export interface SeaPin {
	id: string;
	name: string;
	/** The town or the resort it is at, when the API gives it (« Lacanau-Océan »). */
	place?: string | null;
	lat: number;
	lon: number;
	verdict: Verdict | null;
	/** 0 good, 1 possible, 2 poor, 3 no verdict: where pins would touch, the best is kept. */
	rank: number;
	/** The figures of the current hour for the activity, in a few characters: `1,2 m · 9 s`, `18 nœuds`, `tiers bas`. */
	text: string | null;
	/** The wind of the hour after the figures, on the pins of the surf and shore fishing when it is asked for (`18 km/h`). */
	wind: string | null;
	/** Where the wind comes from (degrees from north), drawn as an arrow wherever the pin shows the wind. */
	windFrom: number | null;
	/** Where the swell comes from (degrees from north), drawn as a filled arrow before the figures of the surf. */
	swellFrom: number | null;
	/** The tide now, on every pin of a spot the tide model reaches. */
	tide: 'rising' | 'falling' | null;
	/** The third of the tide range the water is in, when the API gives it. */
	stage?: 'low' | 'mid' | 'high' | null;
	/** What a screen reader says of the pin: the name, the verdict as a word, the figures. */
	label: string;
}

/** The colour class of a verdict, on the pin's border and edge and on the dot under it (`--sev-green`, yellow, red). */
export const verdictClass = (v: Verdict | null): string => `v-${v ?? 'none'}`;

const rankOf = (v: Verdict | null): number => (v == null ? 3 : VERDICT_RANK[v]);

/** A wind the API gave in km/h, in the unit chosen (`windText` takes knots: the conversion is exact). */
const windOf = (lang: Lang, kmh: number, unit: WindUnit): string => windText(lang, kmh / KMH_PER_KN, unit);

/** The figures a pin shows for an activity, from the current hour of the spot; null when the API gave none of them. */
export function pinText(
	lang: Lang,
	activity: ActivityId,
	now: SurfSpotNow['now'],
	unit: WindUnit
): string | null {
	if (!now) return null;
	if (activity === 'surf') {
		const { height, period } = now.swell;
		if (height == null) return null;
		return period == null
			? `${number(lang, height, 1)} m`
			: `${number(lang, height, 1)} m · ${number(lang, period, 0)} s`;
	}
	if (activity === 'kite' || activity === 'boat') {
		return now.wind.speed == null ? null : windOf(lang, now.wind.speed, unit);
	}
	// Shore fishing: the third of the tide range the water is in, else its height.
	if (!now.tide) return null;
	if (now.tide.stage) return surfText(lang, `stage.${now.tide.stage}`);
	return `${now.tide.height >= 0 ? '+' : ''}${number(lang, now.tide.height, 1)} m`;
}

/** The activities whose figures are the wind: their pins always show where it comes from. */
export const windIsTheFigure = (activity: ActivityId): boolean => activity === 'kite' || activity === 'boat';

/**
 * One pin per spot that can be judged for the activity (the rows of `rankSpots`, in their order), with the figures of its
 * current hour when the surf overview has the spot. Without that overview the pins keep their verdict and nothing else.
 * `beachWind` adds the wind of the hour, and where it comes from, to the pins of the surf and of shore fishing. Without `hour`
 * (the map shows another moment than now), the pins keep their verdict and none of the figures of the current hour.
 */
export function seaPins(
	lang: Lang,
	rows: SeaRow[],
	surf: SurfSpotNow[] | null,
	activity: ActivityId,
	unit: WindUnit,
	/** Now (epoch seconds), from a clock that moves: the tide turns on a page left open. */
	at: number,
	beachWind = false,
	hour = true
): SeaPin[] {
	const byId = new Map((surf ?? []).map((s) => [s.id, s]));
	const verdictWord = (v: Verdict | null) =>
		v ? activityText(lang, `verdict.${v}`) : activityText(lang, 'unknown');
	const showWind = windIsTheFigure(activity) || beachWind;
	return rows.map(({ spot, activity: a }) => {
		const now = hour ? (byId.get(spot.id)?.now ?? null) : null;
		const text = pinText(lang, activity, now, unit);
		const wind =
			beachWind && !windIsTheFigure(activity) && now?.wind.speed != null
				? windOf(lang, now.wind.speed, unit)
				: null;
		const windFrom = showWind && now ? now.wind.from : null;
		const swellFrom = activity === 'surf' && text != null && now ? now.swell.from : null;
		const tide = tideWay(now?.tide ?? null, at);
		const said = [
			`${spot.name}${plainColonOf(lang)} ${verdictWord(a.verdict).toLowerCase()}`,
			text,
			swellFrom != null ? seaText(lang, 'pin.swellFrom', { dir: compass(lang, swellFrom) }) : null,
			wind,
			windFrom != null ? seaText(lang, 'pin.windFrom', { dir: compass(lang, windFrom) }) : null,
			tide ? seaText(lang, `pin.tide.${tide}`) : null
		].filter(Boolean);
		return {
			id: spot.id,
			name: spot.name,
			place: spot.place,
			lat: spot.lat,
			lon: spot.lon,
			verdict: a.verdict,
			rank: rankOf(a.verdict),
			text,
			wind,
			windFrom,
			swellFrom,
			tide,
			stage: now?.tide?.stage ?? null,
			label: said.join(', ')
		};
	});
}

/** The best verdict first; between two that are as good, always the same one. */
export const bestFirst = (pins: readonly SeaPin[]): SeaPin[] =>
	[...pins].sort((a, b) => a.rank - b.rank || (a.id < b.id ? -1 : 1));
