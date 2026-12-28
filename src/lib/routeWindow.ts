// Pure 30-minute departure window comparison engine (Lot C).
// Zero extra API calls: evaluates exclusively from already-fetched in-memory series.
import { HAIL_SMALL_KG_M2, type GustHailPlace } from './gustHail';
import { maxLevel, rank } from './levels';
import type { RainSoonPlace } from './rainSoon';
import {
	classifySampleRisk,
	isHail,
	isHailUnread,
	lookupGustHailStep,
	lookupHourlyStep,
	lookupRainSoonMmH,
	type RouteProfile,
	type RouteRiskLevel
} from './route';
import type { HourlyWeatherPoint, Level, WarningSummary } from './types';

export {
	evaluateMountainDayWindow,
	MOUNTAIN_DAY_END_MIN,
	MOUNTAIN_DAY_START_MIN,
	MOUNTAIN_DAY_STEP_MIN,
	type MountainDaySlot,
	type MountainDayWindowInput,
	type MountainDayWindowResult
} from './routeHiking';

export type WindowMode = 'soon' | 'around';
export type RainResolution = '5m' | '15m' | '60m' | 'mixed';
export type GustResolution = '15m' | '60m' | 'mixed';

export interface RoutePointSeries {
	sampleIndex: number;
	offsetS: number;
	rainSoon?: RainSoonPlace | null;
	gustHailSoon?: GustHailPlace | null;
	hourly?: readonly Pick<HourlyWeatherPoint, 't' | 'precipMm' | 'precipProbPct' | 'windGustKmh'>[] | null;
	warnings?: readonly WarningSummary[];
}

export interface RouteWindowInput {
	mode: WindowMode;
	baseDepartureUtc: number;
	profile: RouteProfile;
	series: readonly RoutePointSeries[];
	nowUtc?: number;
	/** The "small hail" threshold the API gave with the series; Météo-France's when it is not known. */
	hailSmallKgM2?: number;
	/** False for an alert that does not watch the hail: one that could not be read does not make a slot incomplete. */
	watchHail?: boolean;
}

export interface RouteWindowSlot {
	deltaMin: number;
	departureUtc: number;
	score: number;
	incomplete: boolean;
	peakRainMmH: number | null;
	peakGustKmh: number | null;
	hasHail: boolean;
	/** The hail of a passage could not be read: the slot is `incomplete`, for that at least. */
	hailUnread: boolean;
	/** The gusts of a passage could not be read: the slot is `incomplete`, for that at least. */
	gustUnread: boolean;
	maxWarningLevel: Level | null;
	risk: RouteRiskLevel;
}

export interface RouteWindowResult {
	mode: WindowMode;
	baseDepartureUtc: number;
	slots: RouteWindowSlot[];
	bestDeltaMin: number | null;
	allIncomplete: boolean;
	rainResolution: RainResolution;
	gustResolution: GustResolution;
	avoidedHazard: boolean;
}

const SOON_DELTAS = [0, 5, 10, 15, 20, 25, 30] as const;
const AROUND_DELTAS = [-15, -10, -5, 0, 5, 10, 15] as const;
const HYSTERESIS_RATIO = 0.15;

function warningActiveAt(w: WarningSummary, t: number): boolean {
	const start = w.onset ?? -Infinity;
	const end = w.ends ?? w.expires ?? Infinity;
	return start <= t && t <= end;
}

function rainPenalty(rainMmH: number, precipProbPct: number | null, profile: RouteProfile): number {
	if (rainMmH <= 0) return 0;
	// Outside France (`precipProbPct !== null`), low-probability drizzle < 0.3 mm/h is moderated (0.6x).
	// In France (`precipProbPct === null`), full weight 1.0 is always used.
	const weight = precipProbPct !== null && rainMmH < 0.3 && precipProbPct < 30 ? 0.6 : 1.0;
	let raw: number;
	if (profile === 'car') {
		if (rainMmH < 1.0) raw = rainMmH * 2.0;
		else if (rainMmH < 4.0) raw = 2.0 + (rainMmH - 1.0) * 4.0;
		else raw = 14.0 + (rainMmH - 4.0) * 10.0;
	} else {
		if (rainMmH < 0.2) raw = 0;
		else if (rainMmH < 2.0) raw = 2.0 + (rainMmH - 0.2) * 10.0;
		else raw = 20.0 + (rainMmH - 2.0) * 15.0;
	}
	return raw * weight;
}

function gustPenalty(gustKmh: number, profile: RouteProfile): number {
	if (profile === 'car') {
		if (gustKmh < 65) return 0;
		if (gustKmh < 90) return 5.0 + (gustKmh - 65) * 1.2;
		return 35.0 + (gustKmh - 90) * 3.0;
	}
	if (profile === 'bike') {
		if (gustKmh < 35) return 0;
		if (gustKmh < 55) return 8.0 + (gustKmh - 35) * 1.5;
		return 38.0 + (gustKmh - 55) * 3.5;
	}
	// foot
	if (gustKmh < 40) return 0;
	if (gustKmh < 65) return 8.0 + (gustKmh - 40) * 1.5;
	return 45.5 + (gustKmh - 65) * 3.5;
}

function hailPenalty(hailKgM2: number | null, profile: RouteProfile, hailSmallKgM2: number): number {
	if (!isHail(hailKgM2, hailSmallKgM2)) return 0;
	return profile === 'car' ? 100.0 + hailKgM2 * 5.0 : 200.0 + hailKgM2 * 10.0;
}

function warningPenalty(warnings: readonly WarningSummary[]): number {
	const top = maxLevel(warnings.map((w) => w.level));
	if (top === 'RED') return 150;
	if (top === 'ORANGE') return 40;
	if (top === 'YELLOW') return 5;
	return 0;
}

const RISK_ORDER: Record<RouteRiskLevel, number> = {
	calm: 0,
	unknown: 1,
	moderate: 2,
	high: 3
};

function worstRisk(a: RouteRiskLevel, b: RouteRiskLevel): RouteRiskLevel {
	return RISK_ORDER[a] >= RISK_ORDER[b] ? a : b;
}

/**
 * Evaluates candidate departure offsets over a 30-minute window with:
 * - independent per-criterion resolution alignment (Rain vs Gusts/Hail) across all candidate deltas per sample,
 * - strict `unknown` handling (never calm/dry, never beats complete slots),
 * - `precipitation_probability_pct == null` full-weight handling in France,
 * - 15% anti-oscillation hysteresis relative to delta = 0.
 */
export function evaluateRouteWindow(input: RouteWindowInput): RouteWindowResult {
	const {
		mode,
		baseDepartureUtc,
		profile,
		series,
		nowUtc,
		hailSmallKgM2 = HAIL_SMALL_KG_M2,
		watchHail = true
	} = input;
	const rawDeltas = mode === 'soon' ? [...SOON_DELTAS] : [...AROUND_DELTAS];
	const deltas =
		mode === 'around' && nowUtc !== undefined
			? rawDeltas.filter((d) => baseDepartureUtc + d * 60 >= nowUtc)
			: rawDeltas;

	if (deltas.length === 0 || series.length === 0) {
		return {
			mode,
			baseDepartureUtc,
			slots: deltas.map((deltaMin) => ({
				deltaMin,
				departureUtc: baseDepartureUtc + deltaMin * 60,
				score: 0,
				incomplete: true,
				peakRainMmH: null,
				peakGustKmh: null,
				hasHail: false,
				hailUnread: false,
				gustUnread: false,
				maxWarningLevel: null,
				risk: 'unknown'
			})),
			bestDeltaMin: null,
			allIncomplete: true,
			rainResolution: '60m',
			gustResolution: '60m',
			avoidedHazard: false
		};
	}

	// Independent per-criterion resolution selection per sample point across ALL valid deltas.
	const sampleRainRes: ('5m' | '15m' | '60m')[] = [];
	const sampleGustRes: ('15m' | '60m')[] = [];

	for (const p of series) {
		const all5mRain = deltas.every(
			(d) => lookupRainSoonMmH(p.rainSoon, baseDepartureUtc + d * 60 + p.offsetS) !== null
		);
		if (all5mRain) {
			sampleRainRes.push('5m');
		} else {
			const all15mRain = deltas.every((d) => {
				const step = lookupGustHailStep(p.gustHailSoon, baseDepartureUtc + d * 60 + p.offsetS);
				return step !== null && step.rainMmH !== null;
			});
			sampleRainRes.push(all15mRain ? '15m' : '60m');
		}

		const all15mGust = deltas.every(
			(d) => lookupGustHailStep(p.gustHailSoon, baseDepartureUtc + d * 60 + p.offsetS) !== null
		);
		sampleGustRes.push(all15mGust ? '15m' : '60m');
	}

	const uniqueRainRes = new Set(sampleRainRes);
	const rainResolution: RainResolution = uniqueRainRes.size === 1 ? sampleRainRes[0] : 'mixed';
	const uniqueGustRes = new Set(sampleGustRes);
	const gustResolution: GustResolution = uniqueGustRes.size === 1 ? sampleGustRes[0] : 'mixed';

	const slots: RouteWindowSlot[] = deltas.map((deltaMin) => {
		const departureUtc = baseDepartureUtc + deltaMin * 60;
		let totalPenalty = 0;
		let incomplete = false;
		let peakRainMmH: number | null = null;
		let peakGustKmh: number | null = null;
		let hasHail = false;
		let hailUnread = false;
		let gustUnread = false;
		let maxWarn: Level | null = null;
		let slotRisk: RouteRiskLevel = 'calm';

		for (let i = 0; i < series.length; i++) {
			const p = series[i];
			const t = departureUtc + p.offsetS;
			const hourly = lookupHourlyStep(p.hourly, t);
			const precipProbPct = hourly?.precipProbPct ?? null;

			let rainMmH: number | null = null;
			if (sampleRainRes[i] === '5m') {
				rainMmH = lookupRainSoonMmH(p.rainSoon, t)?.mmH ?? null;
			} else if (sampleRainRes[i] === '15m') {
				rainMmH = lookupGustHailStep(p.gustHailSoon, t)?.rainMmH ?? null;
			} else {
				rainMmH = hourly?.precipMm ?? null;
			}

			let gustKmh: number | null = null;
			let hailKgM2: number | null = null;
			if (sampleGustRes[i] === '15m') {
				const step = lookupGustHailStep(p.gustHailSoon, t);
				if (step) {
					gustKmh = step.gustKmh;
					hailKgM2 = step.hailKgM2;
				}
			} else {
				gustKmh = hourly?.windGustKmh ?? null;
				hailKgM2 = null;
			}

			const activeWarnings = (p.warnings ?? []).filter((w) => warningActiveAt(w, t));
			const warnTop = maxLevel(activeWarnings.map((w) => w.level));
			if (rank(warnTop) > rank(maxWarn)) maxWarn = warnTop;

			const unread = watchHail && isHailUnread(p.gustHailSoon, t);
			if (unread) {
				hailUnread = true;
				incomplete = true;
			}
			if (gustKmh === null) gustUnread = true;
			if (rainMmH === null || gustKmh === null) {
				incomplete = true;
			} else {
				totalPenalty += rainPenalty(rainMmH, precipProbPct, profile);
				totalPenalty += gustPenalty(gustKmh, profile);
			}
			totalPenalty += hailPenalty(hailKgM2, profile, hailSmallKgM2);
			totalPenalty += warningPenalty(activeWarnings);

			if (rainMmH !== null) {
				peakRainMmH = peakRainMmH === null ? rainMmH : Math.max(peakRainMmH, rainMmH);
			}
			if (gustKmh !== null) {
				peakGustKmh = peakGustKmh === null ? gustKmh : Math.max(peakGustKmh, gustKmh);
			}
			if (isHail(hailKgM2, hailSmallKgM2)) hasHail = true;

			const sampleRisk = classifySampleRisk(
				{
					rainMmH,
					precipProbPct,
					gustKmh,
					hailKgM2,
					hailUnread: unread,
					warnings: activeWarnings
				},
				profile,
				hailSmallKgM2
			);
			slotRisk = worstRisk(slotRisk, sampleRisk);
		}

		const score = Math.round((totalPenalty / series.length) * 1000) / 1000;
		return {
			deltaMin,
			departureUtc,
			score,
			incomplete,
			peakRainMmH,
			peakGustKmh,
			hasHail,
			hailUnread,
			gustUnread,
			maxWarningLevel: maxWarn,
			risk: slotRisk
		};
	});

	const completeSlots = slots.filter((s) => !s.incomplete);
	if (completeSlots.length === 0) {
		return {
			mode,
			baseDepartureUtc,
			slots,
			bestDeltaMin: null,
			allIncomplete: true,
			rainResolution,
			gustResolution,
			avoidedHazard: false
		};
	}

	const bestComplete = [...completeSlots].sort(
		(a, b) => a.score - b.score || Math.abs(a.deltaMin) - Math.abs(b.deltaMin) || a.deltaMin - b.deltaMin
	)[0];

	const baseSlot = slots.find((s) => s.deltaMin === 0) ?? null;
	if (!baseSlot || baseSlot.incomplete) {
		return {
			mode,
			baseDepartureUtc,
			slots,
			bestDeltaMin: bestComplete.deltaMin,
			allIncomplete: false,
			rainResolution,
			gustResolution,
			avoidedHazard: bestComplete.deltaMin !== 0 && bestComplete.score === 0
		};
	}

	if (bestComplete.deltaMin === 0) {
		return {
			mode,
			baseDepartureUtc,
			slots,
			bestDeltaMin: 0,
			allIncomplete: false,
			rainResolution,
			gustResolution,
			avoidedHazard: false
		};
	}

	const improvement = baseSlot.score > 0 ? (baseSlot.score - bestComplete.score) / baseSlot.score : 0;
	if (baseSlot.score > 0 && improvement >= HYSTERESIS_RATIO && bestComplete.score < baseSlot.score) {
		return {
			mode,
			baseDepartureUtc,
			slots,
			bestDeltaMin: bestComplete.deltaMin,
			allIncomplete: false,
			rainResolution,
			gustResolution,
			avoidedHazard: true
		};
	}

	return {
		mode,
		baseDepartureUtc,
		slots,
		bestDeltaMin: 0,
		allIncomplete: false,
		rainResolution,
		gustResolution,
		avoidedHazard: false
	};
}
