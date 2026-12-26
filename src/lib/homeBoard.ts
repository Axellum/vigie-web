// The home page as an editorial grid (src/routes/home): what its tiles read of a place's state, kept pure so that the tests
// and the page share it. A value the API did not give is left out; nothing is made up.
import { avalancheTone } from './avalanches';
import { droughtSeverityTone, type DroughtLevel, type DroughtStatus } from './drought';
import { LOCALE } from './format';
import { translator, type Lang } from './i18n';
import { rounded } from './rounded';
import type { Level, PointWeather, WarningSummary } from './types';
import { dayColumns, type DayColumn, type RainBar } from './widget/board';
import type { Unsure } from './widget/iconCertainty';
import { wetDay } from './widget/stripTones';

const num = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/** One item of the band of alerts at the top: the official warnings first, then what the place's data says. */
export type HomeAlert =
	| { kind: 'warning'; tone: Level | 'NONE'; warning: WarningSummary; more: number }
	| { kind: 'avalanche'; tone: Level; level: number; region: string | null }
	| { kind: 'storm'; tone: Level; level: 'possible' | 'likely' | 'strong'; peak: number | null }
	| { kind: 'drought'; tone: Level; level: DroughtLevel };

const RANK: Record<Level | 'NONE', number> = { RED: 0, ORANGE: 1, YELLOW: 2, GREEN: 3, NONE: 4 };

/**
 * The band of alerts: the strongest official warning of the place (with how many others), the avalanche danger from 2 of 5
 * (a level 1 is said in its own tile), the storms the model forecasts for the day (a forecast, never a warning) and the drought
 * restrictions. `warnings` come sorted by level, the strongest first, as the place's state gives them; a green one is no call
 * for care and is left out, one without a level is shown without a colour.
 */
export function homeAlerts(input: {
	warnings: WarningSummary[];
	/** The avalanche summary of the place: the bulletin of its massif, or what the weather's answer says of it. */
	avalanche: { status: string; maxLevel: number | null; regionName: string | null } | null;
	storms: PointWeather['storms'];
	drought: Pick<DroughtStatus, 'maxLevel'> | null;
}): HomeAlert[] {
	const out: HomeAlert[] = [];
	const others: HomeAlert[] = [];
	const shown = input.warnings.filter((w) => w.level !== 'GREEN');
	const first = shown.find((w) => w.level != null) ?? shown[0];
	if (first)
		out.push({
			kind: 'warning',
			tone: first.level ?? 'NONE',
			warning: first,
			more: shown.length - 1
		});
	const a = input.avalanche;
	if (a?.status === 'active' && num(a.maxLevel) && a.maxLevel >= 2)
		others.push({
			kind: 'avalanche',
			tone: avalancheTone(a.maxLevel) ?? 'YELLOW',
			level: a.maxLevel,
			region: a.regionName
		});
	const s = input.storms;
	if (s)
		others.push({
			kind: 'storm',
			tone: s.level === 'possible' ? 'YELLOW' : 'ORANGE',
			level: s.level,
			peak: s.peakPer100km2
		});
	const d = input.drought?.maxLevel ?? null;
	const dTone = droughtSeverityTone(d);
	if (d && dTone) others.push({ kind: 'drought', tone: dTone, level: d });
	// A stable sort: the same tone keeps the order above.
	return [...out, ...others.sort((x, y) => RANK[x.tone] - RANK[y.tone])];
}

/**
 * The rain of the next hour in four quarters, mm, from the steps of the nowcast; none when the steps do not say when they start.
 * A quarter whose only rain is a step wet with no rate known (`noRate`) has no amount known: null, never written; with rain known
 * beside it, the amount of that rain.
 */
export function rainQuarters(bars: RainBar[], now: number): { from: number; mm: number | null }[] {
	if (!bars.length || !bars[0].known) return [];
	const out: { from: number; mm: number | null }[] = [];
	for (let q = 0; q < 4; q++) {
		const from = now + q * 900,
			to = from + 900;
		let mm = 0,
			covered = 0,
			unknown = false;
		for (const b of bars) {
			const start = Math.max(b.at, from),
				end = Math.min(b.at + b.minutes * 60, to);
			if (end <= start) continue;
			covered += end - start;
			if (b.noRate) unknown = true;
			else mm += (b.r * (end - start)) / 3600;
		}
		// A quarter the steps do not cover (the half hour of the Antilles) is not said.
		if (covered < 600) break;
		out.push({ from, mm: unknown && mm === 0 ? null : Math.round(mm * 100) / 100 });
	}
	return out;
}

/** A day of the home page, with what the daily answer adds to the columns of the widget. */
export interface HomeDay extends DayColumn {
	rainProbabilityPct: number | null;
	snowCm: number | null;
	windMaxKmh: number | null;
	gustMaxKmh: number | null;
	windDeg: number | null;
	/** The wettest hour of the day, mm in an hour; its rain takes the class of that hour. */
	rainPeakMmH: number | null;
	/** The heavy rain of the night that follows the day, mm; null for any other night. */
	heavyNightMm: number | null;
	/** The icon of the day is not sure, and how little; null when it is, or when nothing is said of it. */
	unsure: Unsure | null;
	/** The weather code of the day, for the words of its icon. */
	code: number | null;
}

/** The next six days, today first (by the place's date) unless its temperatures are not known; fewer than two days: none. */
export function homeDays(w: PointWeather | null, now: number, lang: Lang): HomeDay[] {
	return dayColumns(w, now, lang, 6).map((col) => {
		const d = w?.daily.find((x) => x.date === col.date);
		return {
			...col,
			rainProbabilityPct: d?.rainProbabilityPct ?? null,
			snowCm: d?.snowfallCm ?? null,
			windMaxKmh: d?.windMaxKmh ?? null,
			gustMaxKmh: d?.gustMaxKmh ?? null,
			windDeg: d?.windDeg ?? null,
			rainPeakMmH: d?.rainPeakMmH ?? null,
			heavyNightMm: d?.heavyNightMm ?? null,
			unsure: (col.kind && d?.iconUnsure) || null,
			code: d?.code ?? null
		};
	});
}

/**
 * The line under the days that tells the heavy rains of their nights (the owner, 2026-12-26: « A », a sentence): « Nuit pluvieuse de
 * mardi à mercredi, environ 11 mm », the nights one after the other when there are several; null without one. The two days are
 * always named, never "tonight", which reads as the night just gone in the morning.
 */
export function heavyNightWords(days: Pick<HomeDay, 'date' | 'heavyNightMm'>[], lang: Lang): string | null {
	const tr = translator(lang);
	const name = new Intl.DateTimeFormat(LOCALE[lang], { weekday: 'long', timeZone: 'UTC' });
	const nights = days.flatMap(({ date, heavyNightMm: mm }) => {
		if (!num(mm)) return [];
		const at = Date.parse(`${date}T12:00:00Z`);
		return [
			{
				night: tr('start.nightOf', { from: name.format(at), to: name.format(at + 86_400_000) }),
				v: `${rounded(mm)}\u00a0mm`
			}
		];
	});
	if (!nights.length) return null;
	if (nights.length === 1) return tr('start.heavyNight', nights[0]);
	const list = new Intl.ListFormat(LOCALE[lang], { type: 'conjunction' });
	return tr('start.heavyNights', { nights: list.format(nights.map((n) => tr('start.nightMm', n))) });
}

/** The share of the widest rain of the days a day's rain takes, for its bar (0 to 1). */
export function rainShare(days: HomeDay[], mm: number | null): number {
	const top = Math.max(0, ...days.map((d) => d.mm ?? 0));
	return top > 0 && num(mm) ? Math.min(1, mm / top) : 0;
}

/** What the tile of a day says of its rain: its amount, that it is dry, or nothing (unknown, or a day of snow with hardly any water). */
export const rainSaid = (d: Pick<HomeDay, 'mm' | 'snowCm'>): 'amount' | 'dry' | null =>
	wetDay(d.mm) ? 'amount' : num(d.mm) && !(num(d.snowCm) && d.snowCm > 0) ? 'dry' : null;

/**
 * The width of a day's rain bar, in whole percent of the widest rain of the days; null for a day without one. A bar on the
 * wet days only (the owner, 2026-12-20: « C, jours mouillés seulement »): a day said dry (`wetDay`), or whose rain is unknown, has none,
 * and neither has a day whose rain would not show on it (under half a percent of the widest).
 */
export function rainBarWidth(days: HomeDay[], mm: number | null): number | null {
	if (!wetDay(mm)) return null;
	const pct = Math.round(rainShare(days, mm) * 100);
	return pct > 0 ? pct : null;
}
