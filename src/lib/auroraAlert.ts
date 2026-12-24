// The alert on the aurora visible at a saved place (plan of the alerts, lot 6, sheet I of the sketches of 30/11/2026): Vigie's
// estimate of the coming night at the place (`/v1/sky/aurora?lat&lon`, the API's ADR 0013), its best window (`AuroraWindow`) and
// the chance at its best hour, the clouds included when they are known. A rule asks the aurora possible (a chance of 20 % or
// more, the API's own `possible`) or likely (50 % or more); it is told once per night, while the best window has at least half an
// hour left. Pure functions: no network, no clock (server/auroraAlerts.ts reads and sends).
import { number } from './format';
import { t, type Lang } from './i18n';
import type { Aurora, AuroraEstimate } from './sky';
import { clockLabel } from './widget/model';

export const AURORA_ALERT_LEVELS = ['possible', 'likely'] as const;
export type AuroraAlertLevel = (typeof AURORA_ALERT_LEVELS)[number];
export const DEFAULT_AURORA_LEVEL: AuroraAlertLevel = 'possible';
/** The chance at the best hour from which a level is told: the API's words (`level_of`), possible from 0.2, likely from 0.5. */
export const AURORA_FLOOR: Record<AuroraAlertLevel, number> = { possible: 0.2, likely: 0.5 };
/** A best window with less than this left is not told: it would be over before one is outside. */
export const AURORA_MIN_LEFT_S = 30 * 60;
/** An estimate read longer ago than this is not used (the site keeps an answer 15 minutes). */
export const AURORA_MAX_AGE_S = 20 * 60;
/** How long a rule may go unread before it shows paused: it is read every 15 minutes. */
export const AURORA_MAX_GAP_S = 45 * 60;
/**
 * Whether a rule may ring in the quiet hours of the night (22:00 to 07:00) when nothing asks: no, as the rain, the gusts and
 * the hail. A rule that asks it (`night`, « Me réveiller la nuit », I2 of the sketches chosen by the author on 30/11/2026)
 * may, once per night as always; otherwise an aurora that becomes possible after 22:00 is not told, and the morning run finds
 * the night over or its window with less than half an hour left.
 */
export const DEFAULT_AURORA_NIGHT = false;

/** 'ok': the estimate was made (maybe with nothing to tell, a night without darkness); 'unknown': paused. */
export type AuroraStatus = 'ok' | 'unknown';

/**
 * What a reading gives a rule: the estimate of the coming night, or paused ('unknown') when the API could not be read, its
 * answer is old, it has no place, NOAA's Kp could not be read, or no hour of the night could be estimated. A place with no dark
 * hour in the next 36 hours (a summer far north) is 'ok' with no estimate: nothing to tell, and not a fault.
 */
export function usableAurora(
	aurora: Aurora | null,
	nowS: number
): { status: AuroraStatus; estimate: AuroraEstimate | null } {
	const unknown = { status: 'unknown' as const, estimate: null };
	if (!aurora || !aurora.place || Math.abs(nowS - aurora.generated) > AURORA_MAX_AGE_S) return unknown;
	const estimate = aurora.place.estimate;
	if (!estimate) return aurora.kp.length ? { status: 'ok', estimate: null } : unknown;
	if (estimate.level === null || estimate.nightStart === null || estimate.nightEnd === null) return unknown;
	return { status: 'ok', estimate };
}

/** What a rule tells: the best window of the night, its chance, and the night it is about. */
export interface AuroraTold {
	start: number;
	end: number;
	/** The chance at the best hour, 0 to 1; by a clear sky when `withClouds` is false. */
	chance: number;
	withClouds: boolean;
	/** The mean cloud cover of the window's hours, in %, when known. */
	cloudCover: number | null;
	nightEnd: number;
}

/**
 * Decides for one rule. `lastNightEnd`: the end of the last night told (null: none yet). A night is told once: a coming night
 * that starts before the end of the night told is the same one. Quiet hours change nothing.
 */
export function decideAurora(
	lastNightEnd: number | null,
	estimate: AuroraEstimate | null,
	level: AuroraAlertLevel,
	nowS: number,
	quiet: boolean
): { lastNightEnd: number | null; tell: AuroraTold | null } {
	const none = { lastNightEnd, tell: null };
	const best = estimate?.best;
	if (!estimate || !best || estimate.nightStart === null || estimate.nightEnd === null) return none;
	if (lastNightEnd !== null && estimate.nightStart < lastNightEnd) return none;
	if (best.chance < AURORA_FLOOR[level] || best.end - nowS < AURORA_MIN_LEFT_S || quiet) return none;
	const covers = estimate.hours
		.filter((h) => h.time >= best.start && h.time < best.end && h.cloudCover !== null)
		.map((h) => h.cloudCover as number);
	return {
		lastNightEnd: estimate.nightEnd,
		tell: {
			start: best.start,
			end: best.end,
			chance: best.chance,
			withClouds: best.withClouds,
			cloudCover: best.withClouds && covers.length ? covers.reduce((a, b) => a + b, 0) / covers.length : null,
			nightEnd: estimate.nightEnd
		}
	};
}

export type CloudsProvider = 'open-meteo' | 'met-norway';

/** The provider of the clouds an answer used (Open-Meteo, MET Norway when it fails), read from its credit; null when it names none. */
export function cloudsProvider(attribution: string | null): CloudsProvider | null {
	if (!attribution) return null;
	if (/met norway/i.test(attribution)) return 'met-norway';
	if (/open-meteo/i.test(attribution)) return 'open-meteo';
	return null;
}

/** An alert told to an owner: its place, what it tells, and the answer it was read from. */
export interface ToldAurora {
	place: string;
	told: AuroraTold;
	generatedUtc: number;
	clouds: CloudsProvider | null;
}

/**
 * The notification of the aurora told to one owner in one run (the soonest window first). One place: "Aurores possibles cette
 * nuit · Brest", its best hours and chance, the sky; several: their names, each with its hours and chance. The words say that it
 * is Vigie's estimate from NOAA's forecast Kp (and the clouds' forecast), when it was read, and that it is not an official
 * forecast.
 */
export function auroraMessage(
	lang: Lang,
	told: ToldAurora[],
	timeZone: string | null,
	nowS: number
): { title: string; body: string } {
	const zone = timeZone || 'Europe/Paris';
	const clock = (unix: number) => clockLabel(lang, unix, zone);
	const pct = (x: AuroraTold) => number(lang, Math.round(x.chance * 100), 0);
	// Told together, they can come from several readings: the time said is the oldest one's.
	const read = Math.min(...told.map((x) => x.generatedUtc));
	const cloudy = told.filter((x) => x.told.withClouds);
	const providers = [...new Set(cloudy.map((x) => x.clouds).filter((c) => c !== null))];
	const clouds = providers
		.map((c) => t(lang, c === 'met-norway' ? 'auroraAlert.byMetNorway' : 'auroraAlert.byOpenMeteo'))
		.join(t(lang, 'rainAlert.and'));
	const credit = !cloudy.length
		? t(lang, 'auroraAlert.credit', { time: clock(read) })
		: clouds
			? t(lang, 'auroraAlert.creditClouds', { clouds, time: clock(read) })
			: t(lang, 'auroraAlert.creditSky', { time: clock(read) });
	const likely = told.every((x) => x.told.chance >= AURORA_FLOOR.likely);
	const when = told.every((x) => x.told.start <= nowS) ? 'auroraAlert.now' : 'auroraAlert.tonight';
	const what = `${t(lang, likely ? 'auroraAlert.likely' : 'auroraAlert.possible')} ${t(lang, when)}`;
	const places = [...new Set(told.map((x) => x.place))];
	if (told.length === 1) {
		const x = told[0].told;
		const hours =
			x.start <= nowS
				? t(lang, 'auroraAlert.until', { to: clock(x.end) })
				: t(lang, 'auroraAlert.span', { from: clock(x.start), to: clock(x.end) });
		const sky = !x.withClouds
			? t(lang, 'auroraAlert.clearOnly', { hours, pct: pct(x) })
			: t(lang, 'auroraAlert.withSky', {
					hours,
					pct: pct(x),
					sky: t(
						lang,
						x.cloudCover === null || x.cloudCover < 30
							? 'auroraAlert.skyClear'
							: x.cloudCover < 70
								? 'auroraAlert.skyPartly'
								: 'auroraAlert.skyCloudy'
					)
				});
		const title = x.withClouds ? what : `${what} ${t(lang, 'auroraAlert.ifClear')}`;
		return { title: `${title} · ${places[0]}`, body: `${sky} ${credit}` };
	}
	const items = told.map(({ place, told: x }) => {
		const item =
			x.start <= nowS
				? t(lang, 'auroraAlert.itemUntil', { place, to: clock(x.end), pct: pct(x) })
				: t(lang, 'auroraAlert.itemSpan', { place, from: clock(x.start), to: clock(x.end), pct: pct(x) });
		return x.withClouds ? item : `${item}${t(lang, 'auroraAlert.byClearSky')}`;
	});
	return {
		title: `${what} · ${places.join(', ')}`,
		body: `${items.join(t(lang, 'auroraAlert.sep'))}. ${credit}`
	};
}
