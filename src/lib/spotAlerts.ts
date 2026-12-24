// The alerts on a surf spot or a ski area (plan of the alerts, lot 4; server/spotAlerts.ts): the good slot of an activity at a
// spot (`activity_slot`), told the evening before at 19:00 and in the morning at 07:00, Paris time, and the fresh snow coming at
// the top of a ski area (`fresh_snow`, vigie-api `GET /v1/ski/snowfall`, ADR 0074 of the API). The rounds, the rules that tell a
// new slot or snowfall from the same one, the snow answer read, and the words of the notification. Pure functions, tested
// without a database.
//
// - A slot is told when the API's best verdict of the next 24 hours is `good` and its best slot (the longest run of daylight
//   hours at that verdict) lasts 2 hours or more: at 19:00 a slot of the next day, at 07:00 a slot of the day. One notification
//   per slot: the morning does not tell again a slot of the day told the evening before.
// - Fresh snow is told when the 48 hours to come bring the threshold or more at the top of the area, once per snowfall: it can
//   be told again only after the forecast has fallen under half the threshold. Never at night: it waits for the morning.
// - What the API could not read now, or read too long ago, is never "no slot" or "no snow": the rule is paused.
import type { ActivityId } from './activities';
import { number } from './format';
import { t, type Lang } from './i18n';
import { clockLabel } from './widget/model';

/** The shortest slot told (plan of the alerts, § 2: a "good" slot of at least 2 hours of daylight). */
export const SLOT_MIN_S = 2 * 3600;
/** The rounds of the slots are in this clock, whatever the reader's (decided on 2026-11-30). */
export const ROUND_ZONE = 'Europe/Paris';
export type Round = 'evening' | 'morning';
export const ROUND_HOURS: Record<Round, number> = { evening: 19, morning: 7 };
/** A round missed by more than this (the server was down) is not done late. */
export const ROUND_LATE_S = 30 * 60;
/** The thresholds of fresh snow a rule may ask (cm in 48 hours); 15 when none is given. */
export const SNOW_THRESHOLDS = [10, 15, 20, 30] as const;
export const DEFAULT_SNOW_CM = 15;
/** The ski areas' snow is read again by the API every hour: a reading older than this is not used for an alert. */
export const MAX_SNOW_AGE_S = 3 * 3600;

// --- Clocks ---------------------------------------------------------------------------------------------------------------

interface Parts {
	y: number;
	m: number;
	d: number;
	h: number;
	min: number;
}

function partsIn(unix: number, zone: string): Parts {
	const p = Object.fromEntries(
		new Intl.DateTimeFormat('en-GB', {
			year: 'numeric',
			month: '2-digit',
			day: '2-digit',
			hour: '2-digit',
			minute: '2-digit',
			hourCycle: 'h23',
			timeZone: zone
		})
			.formatToParts(new Date(unix * 1000))
			.map((x) => [x.type, x.value])
	);
	return {
		y: Number(p.year),
		m: Number(p.month),
		d: Number(p.day),
		h: Number(p.hour),
		min: Number(p.minute)
	};
}

/** The calendar day of an instant in a clock, `YYYY-MM-DD`. */
export function dayIn(unix: number, zone: string): string {
	const { y, m, d } = partsIn(unix, zone);
	return `${y}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
}

/** The instant of a wall-clock hour of a day in a clock (the first one, should the hour happen twice). */
function wallClock(y: number, m: number, d: number, h: number, zone: string): number {
	const wanted = Date.UTC(y, m - 1, d, h) / 1000;
	let guess = wanted;
	for (let i = 0; i < 3; i++) {
		const p = partsIn(guess, zone);
		const shift = wanted - Date.UTC(p.y, p.m - 1, p.d, p.h, p.min) / 1000;
		if (shift === 0) break;
		guess += shift;
	}
	return guess;
}

/** The day after a `YYYY-MM-DD`. */
function nextDay(day: string): string {
	const [y, m, d] = day.split('-').map(Number);
	return new Date(Date.UTC(y, m - 1, d + 1)).toISOString().slice(0, 10);
}

/** The round under way at `nowS`: the last 19:00 or 07:00 of Paris, if it is less than `ROUND_LATE_S` ago; null otherwise. */
export function roundAt(nowS: number): { round: Round; at: number; day: string } | null {
	const p = partsIn(nowS, ROUND_ZONE);
	const today = dayIn(nowS, ROUND_ZONE);
	let round: Round;
	let at: number;
	const day = today;
	if (p.h >= ROUND_HOURS.evening) {
		round = 'evening';
		at = wallClock(p.y, p.m, p.d, ROUND_HOURS.evening, ROUND_ZONE);
	} else if (p.h >= ROUND_HOURS.morning) {
		round = 'morning';
		at = wallClock(p.y, p.m, p.d, ROUND_HOURS.morning, ROUND_ZONE);
	} else {
		// Before 07:00: the round of the evening before, long past.
		return null;
	}
	if (nowS - at > ROUND_LATE_S || nowS < at) return null;
	return { round, at, day };
}

// --- The slot of an activity ----------------------------------------------------------------------------------------------

/** What a slot rule keeps between two runs: the start of the last slot told, and the last round it did. */
export interface SlotState {
	lastEventUtc: number | null;
	lastRoundUtc: number | null;
}

/** One activity of one spot as the overview gives it (`sea/overview.ts`). */
export interface SlotActivity {
	available: boolean;
	verdict: 'good' | 'possible' | 'poor' | null;
	slot: { start: number; end: number } | null;
}

/**
 * Whether a slot rule tells something in this round, and whether the round is done for it. A round is done once the
 * activity was read (good slot or not); it is tried again while the activity cannot be read.
 */
export function decideSlot(
	state: SlotState,
	activity: SlotActivity,
	round: { round: Round; at: number; day: string } | null,
	wants: Record<Round, boolean>
): { tell: { start: number; end: number } | null; roundDone: boolean } {
	if (!round || (state.lastRoundUtc !== null && state.lastRoundUtc >= round.at))
		return { tell: null, roundDone: false };
	if (!wants[round.round]) return { tell: null, roundDone: true };
	const slot = activity.slot;
	if (!activity.available || activity.verdict !== 'good' || !slot || slot.end - slot.start < SLOT_MIN_S)
		return { tell: null, roundDone: true };
	const day = dayIn(slot.start, ROUND_ZONE);
	// At 19:00 the slots of tomorrow; at 07:00 those of today (the overview starts at the current hour).
	if (day !== (round.round === 'evening' ? nextDay(round.day) : round.day))
		return { tell: null, roundDone: true };
	// The slot of this day was already told (the evening before, for the morning round).
	if (state.lastEventUtc !== null && dayIn(state.lastEventUtc, ROUND_ZONE) === day)
		return { tell: null, roundDone: true };
	return { tell: slot, roundDone: true };
}

// --- The fresh snow of a ski area -----------------------------------------------------------------------------------------

/** One ski area of `GET /v1/ski/snowfall`: only what the alerts read. */
export interface SnowArea {
	id: string;
	name: string;
	elevationM: number | null;
	/** `meteofrance` or `open-meteo`; null when the area has no reading. */
	source: string | null;
	readUtc: number | null;
	snow48Cm: number | null;
	snowFromUtc: number | null;
	snowUntilUtc: number | null;
}

export interface SnowAnswer {
	status: 'ok' | 'pending' | 'not_configured';
	generatedUtc: number | null;
	stale: boolean;
	areas: SnowArea[];
}

const obj = (v: unknown): Record<string, unknown> =>
	v && typeof v === 'object' ? (v as Record<string, unknown>) : {};
const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const str = (v: unknown): string | null => (typeof v === 'string' && v.trim() ? v : null);

/** The answer of `GET /v1/ski/snowfall`; null when it is not one. A field that does not fit is null, never a guess. */
export function snowAnswerFromApi(raw: unknown): SnowAnswer | null {
	const r = obj(raw);
	const status = r.status;
	if (status !== 'ok' && status !== 'pending' && status !== 'not_configured') return null;
	if (!Array.isArray(r.areas)) return null;
	const areas: SnowArea[] = [];
	for (const item of r.areas) {
		const a = obj(item);
		const id = str(a.id);
		const name = str(a.name);
		if (!id || !name) continue;
		const cm = num(a.snowfall_48h_cm);
		areas.push({
			id,
			name,
			elevationM: num(a.elevation_m),
			source: str(a.source),
			readUtc: num(a.read_utc),
			snow48Cm: cm !== null && cm >= 0 ? cm : null,
			snowFromUtc: num(a.snow_from_utc),
			snowUntilUtc: num(a.snow_until_utc)
		});
	}
	return { status, generatedUtc: num(r.generated_utc), stale: r.stale === true, areas };
}

/** An area's reading that can be used for an alert. */
export type UsableSnow = SnowArea & { snow48Cm: number; readUtc: number };

/** An area's reading, usable for an alert at `nowS`; null when it has none, or an old one (the rule is then paused). */
export function usableSnow(area: SnowArea, nowS: number): UsableSnow | null {
	const { snow48Cm, readUtc } = area;
	if (snow48Cm === null || readUtc === null || nowS - readUtc > MAX_SNOW_AGE_S) return null;
	return { ...area, snow48Cm, readUtc };
}

/**
 * Whether a fresh snow rule tells this reading. `lastEventUtc` is the snowfall told (null: the rule is armed); it is armed
 * again once the forecast falls under half the threshold. At night (`quiet`) nothing is told and nothing changes: the
 * morning's first run tells it if it still holds.
 */
export function decideSnow(
	lastEventUtc: number | null,
	area: UsableSnow,
	thresholdCm: number,
	quiet: boolean
): { lastEventUtc: number | null; tell: boolean } {
	if (lastEventUtc !== null)
		return { lastEventUtc: area.snow48Cm < thresholdCm / 2 ? null : lastEventUtc, tell: false };
	if (area.snow48Cm < thresholdCm || quiet) return { lastEventUtc: null, tell: false };
	return { lastEventUtc: area.snowFromUtc ?? area.readUtc, tell: true };
}

// --- The words ------------------------------------------------------------------------------------------------------------

export interface ToldSlot {
	place: string;
	activity: ActivityId;
	start: number;
	end: number;
}

export interface ToldSnow {
	place: string;
	cm: number;
	until: number | null;
	elevationM: number | null;
	source: string | null;
	readUtc: number;
}

/** The sources of the activities named in the overview's credit line, in the order they are written. */
export function slotSources(attribution: string | null): string[] {
	if (!attribution) return [];
	const known: [RegExp, string][] = [
		[/Copernicus Marine/i, 'Copernicus Marine'],
		[/Open-Meteo/i, 'Open-Meteo'],
		[/Météo-France|Meteo-France/i, 'Météo-France']
	];
	return known
		.map(([re, name]) => ({ name, at: attribution.search(re) }))
		.filter((s) => s.at >= 0)
		.sort((a, b) => a.at - b.at)
		.map((s) => s.name);
}

/** "today", "tomorrow" or the day's name, in the reader's clock. */
function dayWord(lang: Lang, unix: number, nowS: number, zone: string): string {
	const day = dayIn(unix, zone);
	const today = dayIn(nowS, zone);
	if (day === today) return t(lang, 'slotAlert.today');
	if (day === nextDay(today)) return t(lang, 'slotAlert.tomorrow');
	return new Intl.DateTimeFormat(lang === 'fr' ? 'fr-FR' : 'en-GB', {
		weekday: 'long',
		timeZone: zone
	}).format(new Date(unix * 1000));
}

/**
 * The title and body of a notification of the good slots of one owner's rules, told in one round, in their clock (Paris when
 * unknown). It says that it is a rule of Vigie and not safety advice, from which sources, and when they were read.
 */
export function slotMessage(
	lang: Lang,
	told: ToldSlot[],
	timeZone: string | null,
	readUtc: number,
	sources: string[],
	nowS: number
): { title: string; body: string } {
	const zone = timeZone || ROUND_ZONE;
	const clock = (unix: number) => clockLabel(lang, unix, zone);
	const credit = sources.length
		? t(lang, 'slotAlert.credit', { sources: sources.join(', '), time: clock(readUtc) })
		: t(lang, 'slotAlert.creditNoSource', { time: clock(readUtc) });
	const first = told[0];
	if (told.length === 1) {
		const hours = Math.round((first.end - first.start) / 3600);
		return {
			title: t(lang, 'slotAlert.title', {
				activity: t(lang, `slotAlert.activity.${first.activity}`),
				day: dayWord(lang, first.start, nowS, zone),
				from: clock(first.start),
				to: clock(first.end),
				place: first.place
			}),
			body: `${t(lang, 'slotAlert.length', { hours })} ${credit}`
		};
	}
	const items = told.map((s) =>
		t(lang, 'slotAlert.item', {
			place: s.place,
			activity: t(lang, `slotAlert.activityLower.${s.activity}`),
			day: dayWord(lang, s.start, nowS, zone),
			from: clock(s.start),
			to: clock(s.end)
		})
	);
	return {
		title: t(lang, 'slotAlert.titleMany', {
			items: told.map((s) => `${s.place} ${t(lang, `slotAlert.activityLower.${s.activity}`)}`).join(', ')
		}),
		body: `${items.join(t(lang, 'slotAlert.sep'))}. ${credit}`
	};
}

/** "by Thursday evening", "by this evening", in the reader's clock. */
function byWhen(lang: Lang, until: number, nowS: number, zone: string): string {
	const h = partsIn(until, zone).h;
	const part = h < 12 ? 'morning' : h < 18 ? 'afternoon' : 'evening';
	const day = dayIn(until, zone);
	const today = dayIn(nowS, zone);
	if (day === today) return t(lang, `snowAlert.today.${part}`);
	const name =
		day === nextDay(today)
			? t(lang, 'slotAlert.tomorrow')
			: new Intl.DateTimeFormat(lang === 'fr' ? 'fr-FR' : 'en-GB', {
					weekday: 'long',
					timeZone: zone
				}).format(new Date(until * 1000));
	return t(lang, 'snowAlert.dayPart', { day: name, part: t(lang, `snowAlert.part.${part}`) });
}

function snowSource(lang: Lang, source: string | null): string | null {
	if (source === 'meteofrance') return t(lang, 'snowAlert.source.meteofrance');
	if (source === 'open-meteo') return t(lang, 'snowAlert.source.openMeteo');
	return null;
}

/** The title and body of a notification of fresh snow at one or several ski areas of one owner, in their clock. */
export function snowMessage(
	lang: Lang,
	told: ToldSnow[],
	timeZone: string | null,
	nowS: number
): { title: string; body: string } {
	const zone = timeZone || ROUND_ZONE;
	const cm = (value: number) => number(lang, Math.round(value), 0);
	const sources = [...new Set(told.map((s) => snowSource(lang, s.source)).filter((s) => s !== null))];
	// Told together, they can come from several readings: the time said is the oldest one's.
	const read = Math.min(...told.map((s) => s.readUtc));
	const credit = t(lang, sources.length ? 'snowAlert.credit' : 'snowAlert.creditNoSource', {
		source: sources.join(t(lang, 'rainAlert.and')),
		time: clockLabel(lang, read, zone)
	});
	const first = told[0];
	if (told.length === 1) {
		return {
			title:
				first.until !== null
					? t(lang, 'snowAlert.title', {
							cm: cm(first.cm),
							when: byWhen(lang, first.until, nowS, zone),
							place: first.place
						})
					: t(lang, 'snowAlert.titleNoEnd', { cm: cm(first.cm), place: first.place }),
			body: `${
				first.elevationM !== null
					? t(lang, 'snowAlert.where', { m: number(lang, first.elevationM, 0) })
					: t(lang, 'snowAlert.whereNoHeight')
			} ${credit}`
		};
	}
	return {
		title: t(lang, 'snowAlert.titleMany', {
			items: told.map((s) => `${s.place} ${cm(s.cm)} cm`).join(', ')
		}),
		body: `${t(lang, 'snowAlert.whereMany')} ${credit}`
	};
}
