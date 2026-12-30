// A calm place: the one card that stands for the rain of the hour, its steps, the chance of rain and the forecast of the next hours
// while they would have nothing to show (« Pas de pluie prévue avant samedi », the owner, 2026-12-30). The rule is the Android
// app's (`DetailsBoard.calm`): the whole of it comes back as soon as anything is expected within six hours by any of the sources, even
// where a finer one does not have it, and wherever one of them is missing or old.
import { KEPT, servedHours, soonSaid, type DayHour } from './dayPage';
import { LIKELY_PCT, likelyRain, rainAhead, WET } from './rainAhead';
import type { PointWeather } from './types';
import { translator, type Lang } from './i18n';
import { LOCALE } from './langRules';
import type { placeFormat } from './placeFormat';
import { rainBars } from './widget/board';
import { saidDry } from './widget/stripTones';
import { windStep } from './wind';

const HOUR = 3600;
const QUARTER = 900;
/** How far ahead anything expected brings the whole back. */
const SOON_S = 6 * HOUR;
/** How far ahead the next rain is looked for: a day of the week names one day only. */
const FAR_S = 72 * HOUR;
/** An answer older than this says nothing of now. */
const FRESH_S = 1800;
/** From this gust on (km/h) a place is not calm: the strong gusts of the sentences. */
const STRONG_GUST = 50;
/** From this code on, every WMO code is drizzle, rain, snow or a storm. */
const FALLS = 51;
/** A chance of hail or of a storm worth a line, %: that of the chips. */
const CHIP_PCT = 10;
const WET_QUARTER = 0.05;

export interface Calm {
	/** Until when no rain is expected. */
	until: number;
	/** What ends it: rain (or snow) expected or likely, or the end of what is looked at or known. */
	then: 'rain' | 'snow' | 'far' | 'unknown';
	/** The last strong gust of the next 12 hours, past the six that are calm; null without one. */
	gustsAt: number | null;
	/** The strongest gust until `gustTo`, km/h. */
	gustKmh: number;
	gustTo: number;
	/** AROME-PI's; null without it. */
	visibility: 'none' | 'reduced' | 'very_reduced' | null;
}

const dateAt = (t: number, offsetS: number) => new Date((t + offsetS) * 1000).toISOString().slice(0, 10);

/** The first instant from which rain or snow is expected by any source, and which of the two. */
function firstFall(w: PointWeather, hours: DayHour[], now: number, seen: number, end: number) {
	const falls: { at: number; snow: boolean }[] = [];
	const add = (at: number, snow = false) => falls.push({ at: Math.max(at, now), snow });
	const likely = likelyRain(hours, seen, end);
	if (likely) add(likely.from);
	const snowy = (h: DayHour) =>
		h.code != null && ((h.code >= 71 && h.code <= 77) || h.code === 85 || h.code === 86);
	const wet = hours.find((h) => (h.code ?? 0) >= FALLS || ((h.mm ?? 0) >= WET && h.t + HOUR > seen));
	if (wet) add(wet.t, snowy(wet));
	for (const x of w.probabilities?.windows ?? [])
		if (x.to > now && Math.max(x.rain1Pct ?? 0, x.snowPct ?? 0) >= LIKELY_PCT) add(x.to - 3 * HOUR);
	// A day whose own line says rain, from its midnight: the card never says dry a day the list under it says wet.
	const offset = w.utcOffsetS ?? 0;
	for (const d of w.daily)
		if (
			d.date > dateAt(now, offset) &&
			(((d.rainMm != null || d.rainProbabilityPct != null) && !saidDry(d.rainMm, d.rainProbabilityPct)) ||
				(d.snowfallCm ?? 0) > 0 ||
				// Its icon too: snow, ice and storms whatever the amount, any rain without one.
				(d.code != null && (KEPT(d.code) || (d.code >= FALLS && d.rainMm == null))))
		) {
			const start = Date.parse(`${d.date}T00:00:00Z`) / 1000 - offset;
			const first = Math.min(...falls.map((f) => f.at));
			// The hours say when in that day.
			if (!(first >= start && first < start + 24 * HOUR)) add(start, (d.snowfallCm ?? 0) > 0);
		}
	return falls.sort((a, b) => a.at - b.at)[0] ?? null;
}

/** What the card of a calm place says; null when the place is not calm, or when that is not known for the six hours to come. */
export function calmPlace(w: (PointWeather & { stale?: boolean }) | null, now: number): Calm | null {
	if (!w || w.stale || w.generated == null || now - w.generated > FRESH_S) return null;
	const soon = now + SOON_S;
	const far = now + FAR_S;
	const hours = [...servedHours(w).values()].filter((h) => h.t + HOUR > now).sort((a, b) => a.t - b.t);
	const st = w.shortTerm;
	const quarters = (st?.steps ?? []).filter((q) => q.t > now);

	// Now, and the rain of the hour in the words of its tile.
	if ((w.current?.code ?? 0) >= FALLS || (w.current?.gustKmh ?? 0) >= STRONG_GUST) return null;
	const said = soonSaid(w, now, { tr: (k: string) => k } as unknown as Parameters<typeof soonSaid>[2]);
	if (said.rain != null) return null;

	// Known dry for six hours, then as far as it is known without a hole.
	const dry = rainAhead(hours, quarters, said.dryTo, now, soon);
	if (!dry?.dry || dry.until != null) return null;
	let known = soon;
	let ends: { at: number; snow: boolean } | null = null;
	// On the hours served: until « 1 h », never « 1 h 10 ».
	for (let end = Math.ceil((soon + 1) / HOUR) * HOUR; ; end += HOUR) {
		const ahead = rainAhead(hours, quarters, said.dryTo, now, Math.min(end, far));
		if (!ahead?.dry) break;
		if (ahead.until != null) {
			ends = { at: ahead.until, snow: ahead.snow };
			known = ahead.until;
			break;
		}
		known = Math.min(end, far);
		if (end >= far) break;
	}
	const fall = firstFall(w, hours, now, Math.max(now, said.dryTo ?? now), known);
	if (fall && fall.at <= known && (!ends || fall.at < ends.at)) ends = fall;
	const until = ends?.at ?? known;
	if (until < soon) return null;

	// What a quarter hour or an area's chance has of it, even where a finer source is dry.
	if (
		quarters.some(
			(q) =>
				q.t - QUARTER < soon && ((q.precipitation ?? 'none') !== 'none' || (q.rainMm ?? 0) >= WET_QUARTER)
		)
	)
		return null;
	if (st && (st.hail.level !== 'none' || st.gust.level !== 'none')) return null;
	if (st && !st.steps?.length && st.precipitation.length) return null;
	// The answer has the peak of the lightning of the day, not its first hour.
	if (w.storms) return null;
	if (
		w.probabilities?.windows.some(
			(x) =>
				x.to > now &&
				x.to - 3 * HOUR < soon &&
				((x.gust30ktPct ?? 0) >= LIKELY_PCT || (x.hailPct ?? 0) >= CHIP_PCT || (x.stormPct ?? 0) >= CHIP_PCT)
		)
	)
		return null;

	// The gusts of the quarter hours and of the hours, as far as they follow one another.
	const last = quarters.at(-1)?.t ?? null;
	const seenTo = Math.max(soon, last ?? soon);
	const gusts = [
		...quarters.map((q) => ({ from: q.t - QUARTER, to: q.t, v: q.gustKmh })),
		...hours.map((h) => ({ from: h.t, to: h.t + HOUR, v: h.gustKmh }))
	]
		.filter((g): g is { from: number; to: number; v: number } => g.v != null && g.from < seenTo)
		.sort((a, b) => a.from - b.from);
	const gustKnown = gusts.reduce((to, g) => (g.from <= to ? Math.max(to, g.to) : to), now);
	if (gustKnown < soon || gusts.some((g) => g.v >= STRONG_GUST)) return null;
	const gustTo = Math.min(last ?? gustKnown, gustKnown);
	const gustKmh = Math.max(w.current?.gustKmh ?? 0, ...gusts.filter((g) => g.from < gustTo).map((g) => g.v));
	const strong = hours.findLast((h) => h.t < now + 12 * HOUR && (h.gustKmh ?? 0) >= STRONG_GUST);
	return {
		until,
		then: ends ? (ends.snow ? 'snow' : 'rain') : known >= far ? 'far' : 'unknown',
		gustsAt: strong?.t ?? null,
		gustKmh,
		gustTo,
		visibility: quarters.length ? (st?.visibility.level ?? null) : null
	};
}

/** « Pas de pluie prévue avant samedi », then « Rafales calmes jusqu’à 5 h · visibilité bonne ». */
export function calmWords(
	calm: Calm,
	now: number,
	offsetS: number,
	lang: Lang,
	fmt: ReturnType<typeof placeFormat>
): { title: string; line: string } {
	const tr = translator(lang);
	const day = (Date.parse(dateAt(calm.until, offsetS)) - Date.parse(dateAt(now, offsetS))) / 86_400_000;
	const hour = fmt.hour(calm.until, offsetS);
	const midnight = (calm.until + offsetS) % 86_400 === 0;
	const when =
		day <= 0
			? hour
			: day === 1
				? midnight
					? tr('calm.tomorrow')
					: tr('calm.tomorrowAt', { h: hour })
				: new Intl.DateTimeFormat(LOCALE[lang], { weekday: 'long', timeZone: 'UTC' }).format(
						(calm.until + offsetS) * 1000
					);
	const title = tr(`calm.${calm.then}`, { when });
	const speed = fmt.wind(calm.gustKmh);
	const to = fmt.hour(calm.gustTo, offsetS);
	const line = [
		windStep(calm.gustKmh) === 0
			? tr('calm.gustsLight', { h: to })
			: tr('calm.gustsUpTo', { v: speed, h: to }),
		calm.visibility && tr(`calm.visibility.${calm.visibility}`)
	]
		.filter(Boolean)
		.join(' · ');
	return {
		title:
			title + (calm.gustsAt == null ? '' : tr('day.gustsAround', { h: fmt.hour(calm.gustsAt, offsetS) })),
		line
	};
}
