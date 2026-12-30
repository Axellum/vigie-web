// The page of a place as a summary: three groups of rows (what can get in the way, the weather, what is around), each row a title
// and a short answer. A row opens on the card that says the whole of it (PlaceCard.svelte); what a row says is worked out here,
// from the place's state, without a network nor a clock. What is unknown has no row (never a dash); a warning in force and a
// reading that failed are said in the row itself, so that they show without opening anything.
import { avalancheLevelLabel, avalancheTone } from './avalanches';
import { season, twoDays, twoDaysKey } from './analysis';
import { climateDay } from './climate';
import {
	droughtAvailabilityOf,
	droughtLevelLabel,
	droughtSeverityTone,
	droughtWaterBreakdown
} from './drought';
import { dateTimeWords, number } from './format';
import { t, tOr, type Key, type Lang } from './i18n';
import { inSentence } from './langRules';
import { rank } from './levels';
import { placeFormat } from './placeFormat';
import type { PlaceState } from './placeState.svelte';
import { speciesLabel } from './pollens';
import { cardOrder, type Card } from './profiles';
import { highestOf, levelLabel, sargassumColour } from './sargassum';
import { warningLabel } from './sentence';
import { sky, auroraTonight, type Aurora } from './sky';
import { tideReading } from './tides';
import { highOf, lowOf } from './timeLoupe';
import { pickText } from './transform';
import type { Level } from './types';
import { skyLabel } from './weather';
import { todayOf } from './widget/board';

/** A part of a card shown on its own: the card of the official warnings and that of the weather each hold several answers. */
export type Topic =
	'warnings' | 'drought' | 'avalanche' | 'sargassum' | 'catnat' | 'forecast' | 'river' | 'analysis';

export type RowGroup = 'hinder' | 'weather' | 'around';
export type RowId =
	| 'warnings'
	| 'hazards'
	| 'drought'
	| 'avalanche'
	| 'sargassum'
	| 'air'
	| 'catnat'
	| 'weather'
	| 'climate'
	| 'surf'
	| 'sea'
	| 'tide'
	| 'sky'
	| 'river';

/** What the answer of a row says and how it looks. `null`: nothing known, the row is left out. */
export interface RowAnswer {
	text: string;
	/** An official level, written in a pill before the text. */
	pill?: Level | null;
	/** The colour of a level that is not an official warning's (drought, avalanches, sargassum): a dot before the text. */
	dot?: string;
	/** `calm`: nothing to report; `failed`: a reading that failed; `pending`: still read. */
	tone?: 'calm' | 'failed' | 'pending';
	/** What is said under the row though it is closed: a reading that failed beside others, an old copy. */
	note?: string;
	/** False when no card says more than the row (a reading that failed, or is still made). */
	opens?: boolean;
}

export interface PlaceRow extends RowAnswer {
	id: RowId;
	title: string;
	card: Card;
	topic?: Topic;
	opens: boolean;
}

/** What the rows read of the place's state. */
export type RowsInput = Pick<
	PlaceState,
	| 'lang'
	| 'units'
	| 'now'
	| 'profile'
	| 'radiusKm'
	| 'official'
	| 'here'
	| 'failed'
	| 'staleCountries'
	| 'near'
	| 'hazardsFailed'
	| 'hazardsOldSince'
	| 'weather'
	| 'w'
	| 'weatherSettled'
	| 'country'
	| 'bordersFailed'
	| 'hasDrought'
	| 'drought'
	| 'pointDrought'
	| 'droughtCovered'
	| 'droughtWanted'
	| 'droughtState'
	| 'droughtCellPart'
	| 'droughtAtSea'
	| 'avalanchesCovered'
	| 'regionsNeeded'
	| 'placeRegion'
	| 'avalanchesWanted'
	| 'avalanchesState'
	| 'avalancheSummary'
	| 'avalancheUnavailable'
	| 'avalancheOver'
	| 'sargassumCovered'
	| 'sargassumState'
	| 'sargassum'
	| 'sargassumNear'
	| 'catnatCovered'
	| 'catnatState'
	| 'catnat'
	| 'climateCovered'
	| 'climatePending'
	| 'climateState'
	| 'climate'
	| 'pollens'
	| 'pollensState'
	| 'pollenPeaks'
	| 'marine'
	| 'withSea'
	| 'shore'
	| 'tideHolds'
	| 'tideShown'
	| 'seaPending'
	| 'seaFailed'
	| 'withSurf'
	| 'surfAll'
	| 'surfNear'
> & { tide: Pick<PlaceState['tide'], 'value' | 'state' | 'none' | 'now'> };

/** The aurora of the place's cell, which the page asks for itself. */
export type AuroraState = { status: 'loading' | 'ok' | 'error' | 'budget'; value?: Aurora } | null;

const PENDING: RowAnswer = { text: '', tone: 'pending' };
/** A reading still made, or failed, whose card has nothing to add: the row does not open. */
const WAITING: RowAnswer = { ...PENDING, opens: false };
const failed = (lang: Lang, opens = true): RowAnswer => ({
	text: t(lang, 'row.failed'),
	tone: 'failed',
	opens
});

const join = (parts: (string | null | undefined | false)[]) => parts.filter(Boolean).join(' · ');
/** What a closed row says under its answer: an old copy, a part that could not be read. */
const notes = (parts: (string | null | undefined | false)[]) => join(parts) || undefined;
const several = (lang: Lang, key: 'hazards' | 'spots', n: number) =>
	t(lang, `row.${key}${n === 1 ? 'One' : 'Some'}` as Key, { n });

function warnings(s: RowsInput): RowAnswer {
	const { lang } = s;
	// The old reading of a neighbour whose warnings are elsewhere says nothing of this answer.
	const stale = s.staleCountries.filter(
		(c) => c.readAt == null || c.cc === s.country || s.here.some((h) => h.warning.cc === c.cc)
	);
	const oldest = Math.min(...stale.flatMap((c) => (c.readAt != null ? [c.readAt] : [])));
	const note = notes([
		s.official !== 'failed' && s.failed.length > 0 && t(lang, 'row.someFailed'),
		stale.length > 0 &&
			(Number.isFinite(oldest)
				? t(lang, 'point.lastRead', { time: dateTimeWords(lang, oldest) })
				: t(lang, 'row.stale'))
	]);
	switch (s.official) {
		case 'loading':
			return { ...PENDING, note };
		case 'failed':
			return { ...failed(lang), note };
		case 'nosource':
			return { text: t(lang, 'card.noSource'), note };
		case 'none':
			return { text: t(lang, 'row.warningsNone'), tone: 'calm', note };
		case 'unplaced':
			return { text: t(lang, 'row.unplaced'), note };
	}
	// The highest one, and how many others are in force; the issuer's own words are in the card.
	const all = s.here.map((h) => h.warning);
	const top = Math.max(...all.map((w) => rank(w.level)));
	const first = all.find((w) => rank(w.level) === top) ?? all[0];
	// The pill names the level: the phenomenon follows it, in the site's word (« Jaune », « orages »), the issuer's where it has none.
	// A phenomenon the site files under "other" says nothing: the issuer's words then, in its own language if need be.
	const label =
		first.phenomenon === 'other'
			? (pickText(first.texts, lang)?.event ?? null)
			: first.phenomenon
				? inSentence(lang, tOr(lang, `phen.${first.phenomenon}`, first.phenomenon))
				: warningLabel(first, lang);
	const others = all.length - 1;
	return {
		pill: first.level,
		text: label ? (others > 0 ? `${label} +${others}` : label) : t(lang, 'card.inForce', { n: all.length }),
		note
	};
}

function hazards(s: RowsInput): RowAnswer {
	const { lang } = s;
	// The fires a satellite saw are no alert, but "none" alone would hide them from who does not open the row.
	const fires = s.w?.fires?.count && s.w.fires.radiusKm != null ? s.w.fires : null;
	const seen = fires && t(lang, 'row.fires', { n: number(lang, fires.count!, 0) });
	// Counted within the API's own radius, not the visitor's: the row, whose title names the visitor's, says which.
	const within =
		fires &&
		fires.radiusKm !== s.radiusKm &&
		t(lang, 'row.firesWithin', { km: number(lang, fires.radiusKm!, 0) });
	const old = (fires?.stale || s.hazardsOldSince != null) && t(lang, 'row.stale');
	// The alerts were not read: never "none".
	if (s.hazardsFailed) return { ...failed(lang), note: notes([seen, within, old]) };
	if (s.near.length) {
		const top = [...s.near].sort((a, b) => rank(b.hazard.level) - rank(a.hazard.level))[0].hazard;
		const kind = tOr(lang, `cat1.${top.category}`, top.category);
		return {
			pill: top.level ?? undefined,
			text: s.near.length === 1 ? kind : several(lang, 'hazards', s.near.length),
			note: s.hazardsOldSince != null ? t(lang, 'row.stale') : undefined
		};
	}
	if (seen) return { text: seen, note: notes([within, old]) };
	return {
		text: t(lang, 'row.hazardsNone'),
		tone: 'calm',
		note: s.hazardsOldSince != null ? t(lang, 'row.stale') : undefined
	};
}

function drought(s: RowsInput): RowAnswer | null {
	const { lang } = s;
	if (s.hasDrought) {
		const level = s.drought?.maxLevel ?? s.pointDrought?.maxLevel ?? null;
		const status = s.drought?.status ?? s.pointDrought?.status;
		const { partial } = droughtWaterBreakdown(droughtAvailabilityOf(s.drought, s.pointDrought));
		// Some water types could not be read: said without opening, a type unknown is never shown as free of restrictions.
		// So are an old copy, and an answer read on the French part of the cell: its zone may not be the place's.
		const note = notes([
			partial && t(lang, 'row.droughtPartial'),
			s.droughtCellPart && t(lang, s.droughtAtSea ? 'row.droughtCellLand' : 'row.droughtCellPart'),
			s.drought?.stale && t(lang, 'row.stale')
		]);
		if (level) {
			const tone = droughtSeverityTone(level);
			return {
				text: droughtLevelLabel(lang, level),
				dot: tone ? `var(--sev-${tone.toLowerCase()})` : undefined,
				note
			};
		}
		if (partial) return { text: t(lang, 'row.droughtNoneRead'), note };
		if (status === 'confirmed_none') return { text: t(lang, 'row.droughtNone'), tone: 'calm', note };
		return { text: t(lang, 'row.droughtUnknown'), tone: 'failed', note };
	}
	if (s.country === undefined && !s.bordersFailed) return WAITING;
	if (!s.droughtCovered) return null;
	if (!s.weatherSettled) return WAITING;
	if (!s.droughtWanted) return null;
	if (!s.droughtState || s.droughtState.status === 'loading') return WAITING;
	return s.droughtState.status === 'error' ? failed(lang, false) : null;
}

function avalanche(s: RowsInput): RowAnswer | null {
	const { lang } = s;
	const a = s.avalancheSummary;
	if (a) {
		const note = a.stale ? t(lang, 'row.stale') : undefined;
		if (a.status !== 'active' || !a.maxLevel)
			return { text: t(lang, 'row.avalancheNone'), tone: 'calm', note };
		const tone = avalancheTone(a.maxLevel);
		return {
			text: avalancheLevelLabel(lang, a.maxLevel),
			dot: tone ? `var(--sev-${tone.toLowerCase()})` : undefined,
			note
		};
	}
	// The bulletin the page had is over: its danger is not shown any more, and the next one could not be read.
	if (s.avalancheOver) return s.avalanchesState?.status === 'loading' ? WAITING : failed(lang, false);
	// Outside the massifs nothing is waited for, nor said to have failed.
	if (!s.avalanchesCovered || !s.regionsNeeded) return null;
	if (!s.weatherSettled || s.placeRegion === undefined) return WAITING;
	if (s.placeRegion === null) return null;
	// Well inside a massif the weather carries the summary of the bulletin, « none in force » included, and nothing else is asked:
	// a weather read without it could not read the bulletin.
	if (!s.avalanchesWanted) return s.w ? failed(lang, false) : null;
	if (!s.avalanchesState || s.avalanchesState.status === 'loading') return WAITING;
	// The service answers that it could not read the bulletin of the place's region: as a reading that failed.
	return s.avalanchesState.status === 'error' || s.avalancheUnavailable ? failed(lang, false) : null;
}

function sargassum(s: RowsInput): RowAnswer | null {
	const { lang } = s;
	if (s.sargassum) {
		const level = highestOf(s.sargassumNear);
		const note = s.sargassum.stale ? t(lang, 'row.stale') : undefined;
		if (!level) return { text: t(lang, 'row.sargassumNone'), note };
		return {
			text: t(lang, 'row.sargassum', { level: levelLabel(lang, level) }),
			dot: sargassumColour(level),
			note
		};
	}
	if (!s.sargassumCovered) return null;
	if (!s.sargassumState || s.sargassumState.status === 'loading') return WAITING;
	return s.sargassumState.status === 'error' ? failed(lang, false) : null;
}

function catnat(s: RowsInput): RowAnswer | null {
	const { lang } = s;
	if (s.catnat)
		return s.catnat.status === 'available' && s.catnat.total > 0
			? { text: t(lang, 'row.catnat', { n: s.catnat.total }) }
			: { text: t(lang, 'row.catnatNone'), tone: 'calm' };
	if (s.country === undefined && !s.bordersFailed) return WAITING;
	if (!s.catnatCovered) return null;
	if (!s.catnatState || s.catnatState.status === 'loading') return WAITING;
	return s.catnatState.status === 'error' ? failed(lang, false) : null;
}

/** A temperature without its unit, its minus a true one. */
const degrees = (s: RowsInput, c: number) => `${placeFormat(s.lang, s.units).deg(c)}°`;

const weatherFailed = (s: RowsInput) => s.weather?.status === 'error' || s.weather?.status === 'budget';

function air(s: RowsInput): RowAnswer | null {
	const { lang } = s;
	const eaqi = s.w?.air?.eaqi ?? null;
	const uv = s.w?.current?.uv ?? null;
	const pollen = s.pollenPeaks[0];
	const text = join([
		eaqi != null ? t(lang, 'row.air', { v: number(lang, eaqi, 0) }) : uv != null && `UV ${number(lang, uv)}`,
		pollen && speciesLabel(lang, pollen.species)
	]);
	const pollensFailed = s.pollensState?.status === 'error' || s.pollensState?.value?.status === 'unavailable';
	const airFailed = !s.w && weatherFailed(s);
	const note = notes([
		pollensFailed && t(lang, 'row.pollensFailed'),
		// The index comes with the weather: the pollens alone are not the whole of the row.
		airFailed && s.pollens && t(lang, 'row.airFailed'),
		(s.w?.air?.stale || s.pollens?.stale) && t(lang, 'row.stale')
	]);
	if (text) return { text, note };
	// The answer is there without a figure to sum it up (fine particles alone, a quiet pollen season): the card says it.
	if (s.w?.air?.pm25 != null || s.pollens) return { text: s.pollens ? t(lang, 'row.pollensNone') : '', note };
	if (airFailed) return { ...failed(lang), note };
	if (!s.w) return PENDING;
	return pollensFailed ? failed(lang, false) : null;
}

/** The date at the place now, as its days are written (YYYY-MM-DD). */
const dateAt = (now: number, offsetS: number | null) =>
	new Date((now + (offsetS ?? 0)) * 1000).toISOString().slice(0, 10);

function weather(s: RowsInput): RowAnswer {
	const { lang, w } = s;
	if (!w) return weatherFailed(s) ? failed(lang) : PENDING;
	const note = w.stale ? t(lang, 'row.stale') : undefined;
	const today = w.daily.find((d) => d.date === dateAt(s.now, w.utcOffsetS));
	const temps = (today ? [lowOf(today), highOf(today)] : [])
		.filter((v) => v != null)
		.map((v) => degrees(s, v));
	const code = (temps.length ? today?.code : null) ?? w.current?.code ?? null;
	const text = join([
		code != null && skyLabel(lang, code),
		temps.length ? temps.join(' / ') : w.current?.tempC != null && degrees(s, w.current.tempC)
	]);
	return { text, note };
}

/** « Analyse »: a record of the month first, then today against yesterday, then against the season. */
function analysis(s: RowsInput): RowAnswer | null {
	const { lang, climate: value } = s;
	const first = todayOf(s.w, s.now);
	const [tmax, tmin] = [first?.tmaxC ?? null, first?.tminC ?? null];
	const broken = value && climateDay(value, tmax, tmin)?.record;
	const compared = twoDays(s.w, s.now);
	if (compared && !broken) {
		const n = placeFormat(lang, s.units).degApart(compared.differenceC);
		return { text: t(lang, twoDaysKey(compared.differenceC, n), { n }) };
	}
	if (value) {
		const day = season(value, tmax, tmin);
		if (!day) {
			const { tmin, tmax } = value.normals;
			return {
				text:
					tmin.value != null && tmax.value != null
						? t(lang, 'row.normals', { min: degrees(s, tmin.value), max: degrees(s, tmax.value) })
						: ''
			};
		}
		return { text: t(lang, day.word) };
	}
	if (s.climatePending) return WAITING;
	return s.climateCovered && s.climateState?.status === 'error' ? failed(lang, false) : null;
}

function surf(s: RowsInput): RowAnswer | null {
	if (!s.withSurf) return null;
	const { lang } = s;
	if (s.surfAll?.status === 'error') return failed(lang);
	if (s.surfAll?.status !== 'ok') return PENDING;
	const note = s.surfAll.value?.stale ? t(lang, 'row.stale') : undefined;
	const n = s.surfNear.length;
	return n
		? { text: several(lang, 'spots', n), note }
		: { text: t(lang, 'row.spotsNone'), tone: 'calm', note };
}

function sea(s: RowsInput): RowAnswer | null {
	const { lang } = s;
	// The sea is asked on a touch (the profiles of the sea ask for it at once): offered where there is a tide, not inland.
	if (s.shore === 'calm') return { text: t(lang, 'row.seaCalm'), tone: 'calm' };
	if (s.shore === 'failed') return { ...failed(lang), opens: true };
	if (!s.withSea)
		return s.tideShown || s.tide.state?.status === 'error' ? { text: t(lang, 'row.seaAsk') } : null;
	const m = s.w?.marine;
	if (m) {
		const { length, unit } = placeFormat(lang, s.units);
		return {
			text: join([length(m.waveM), unit(m.wavePeriodS, 's', 0)]),
			note: m.stale ? t(lang, 'row.stale') : undefined
		};
	}
	if (s.seaPending) return PENDING;
	if (weatherFailed(s) || s.seaFailed) return failed(lang);
	if (!s.w || s.shore === 'loading') return PENDING;
	// Asked, by a touch or by a profile of the sea: that there is none here is the answer.
	return { text: t(lang, 'row.seaNone'), tone: 'calm' };
}

function tide(s: RowsInput): RowAnswer | null {
	const { lang } = s;
	if (s.shore === 'calm' && !s.tideHolds) return null;
	if (s.shore === 'failed') return failed(lang);
	const curve = s.tideShown;
	if (curve) {
		const n = tideReading(curve, s.tide.now);
		if (!n) return { text: t(lang, 'row.tideCurve') };
		const next = [n.nextHigh, n.nextLow].filter((e) => e != null).sort((a, b) => a.t - b.t)[0];
		if (!next) return { text: t(lang, n.trend === 'rising' ? 'fig.tideRising' : 'fig.tideFalling') };
		const { hour } = placeFormat(lang, s.units);
		return { text: `${t(lang, next.kind === 'high' ? 'fig.nextHigh' : 'fig.nextLow')} ${hour(next.t)}` };
	}
	if (s.tide.none) return null;
	return s.tide.state?.status === 'error' ? failed(lang) : WAITING;
}

/** Only with an aurora to see tonight: no row while it is read, when it could not be, nor to say there is none. */
function skyTonight(s: RowsInput, aurora: AuroraState): RowAnswer | null {
	const level = aurora?.value?.place?.estimate?.level;
	return level && auroraTonight(aurora?.value, s.now) ? { text: sky(s.lang, `level.${level}`) } : null;
}

function river(s: RowsInput): RowAnswer | null {
	const r = s.w?.river;
	if (!r || (r.todayM3s == null && r.meanM3s == null && r.maxM3s == null)) return null;
	const { unit } = placeFormat(s.lang, s.units);
	return { text: unit(r.todayM3s, 'm³/s'), note: r.stale ? t(s.lang, 'row.stale') : undefined };
}

interface RowSpec {
	id: RowId;
	group: RowGroup;
	card: Card;
	topic?: Topic;
	title: Key;
	/** After the cards of the profile's order, whatever the profile: it never says what matters first. */
	last?: boolean;
	answer: (s: RowsInput, aurora: AuroraState) => RowAnswer | null;
}

const ROWS: RowSpec[] = [
	{
		id: 'warnings',
		group: 'hinder',
		card: 'official',
		topic: 'warnings',
		title: 'card.official',
		answer: warnings
	},
	{
		id: 'avalanche',
		group: 'hinder',
		card: 'official',
		topic: 'avalanche',
		title: 'row.avalancheTitle',
		answer: avalanche
	},
	{ id: 'hazards', group: 'hinder', card: 'hazards', title: 'card.hazards', answer: hazards },
	{
		id: 'drought',
		group: 'hinder',
		card: 'official',
		topic: 'drought',
		title: 'row.droughtTitle',
		last: true,
		answer: drought
	},
	{
		id: 'sargassum',
		group: 'hinder',
		card: 'official',
		topic: 'sargassum',
		title: 'row.sargassumTitle',
		last: true,
		answer: sargassum
	},
	{ id: 'air', group: 'hinder', card: 'air', title: 'row.airTitle', answer: air },
	{
		id: 'catnat',
		group: 'hinder',
		card: 'official',
		topic: 'catnat',
		title: 'row.catnatTitle',
		last: true,
		answer: catnat
	},
	{
		id: 'weather',
		group: 'weather',
		card: 'weather',
		topic: 'forecast',
		title: 'row.weatherTitle',
		answer: weather
	},
	{
		id: 'climate',
		group: 'weather',
		card: 'climate',
		topic: 'analysis',
		title: 'an.title',
		answer: analysis
	},
	{ id: 'surf', group: 'around', card: 'surf', title: 'card.surf', answer: surf },
	{ id: 'sea', group: 'around', card: 'sea', title: 'card.sea', answer: sea },
	{ id: 'tide', group: 'around', card: 'tide', title: 'card.tide', answer: tide },
	{ id: 'sky', group: 'around', card: 'sky', title: 'card.sky', answer: skyTonight },
	{
		id: 'river',
		group: 'around',
		card: 'weather',
		topic: 'river',
		title: 'row.riverTitle',
		last: true,
		answer: river
	}
];

/**
 * The rows of a place, in their groups. The profile keeps its word (`cardOrder`): the group that holds what matters first to it
 * comes first, and its rows stand in the profile's order; a warning in force puts its row and its group before everything.
 */
export function placeRows(
	s: RowsInput,
	aurora: AuroraState
): { group: RowGroup; title: string; rows: PlaceRow[] }[] {
	const order = cardOrder(s.profile, s.here.length > 0);
	const at = (spec: RowSpec) => (spec.last ? order.length : order.indexOf(spec.card));
	const found = [...ROWS]
		.sort((a, b) => at(a) - at(b))
		.flatMap((spec) => {
			const answer = spec.answer(s, aurora);
			if (!answer) return [];
			const row: PlaceRow = {
				...answer,
				opens: answer.opens ?? true,
				id: spec.id,
				card: spec.card,
				topic: spec.topic,
				title: t(s.lang, spec.title, { km: s.radiusKm })
			};
			return [{ group: spec.group, row }];
		});
	const groups = [...new Set(found.map((f) => f.group))];
	return groups.map((group) => ({
		group,
		title: t(s.lang, `row.group.${group}` as Key),
		rows: found.filter((f) => f.group === group).map((f) => f.row)
	}));
}
