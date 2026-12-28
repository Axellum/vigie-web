// What the card of a beach adds to the weather of its cell, as the Home Assistant card does: its waves, its water, the UV index of
// the day, its next high and low waters with the French coefficient, and the class of the bathing site beside it. The waters are
// those of its pill (`TownLayer.turns`), at the clock of the beach. Each fact only when it is known: never a dash.
import { clock, number } from './format';
import { translator, type Lang } from './i18n';
import { franceZone, tideMark, type TideMark } from './placeMarks';
import { placeFormat } from './placeFormat';
import type { NearBathing } from './sea/bathing';
import { classOf } from './sea/places-text';
import type { Quality } from './sea/places';
import { HARDLY_ANY_M, portNow } from './tidePorts';
import { showsFrenchCoefficient, type TideCurve, type TideExtreme } from './tides';
import type { PointWeather } from './types';
import { compass } from './weather';

export interface BeachFact {
	key: 'waves' | 'water' | 'uv' | 'tide' | 'bathing';
	label: string;
	value: string;
	sub: string;
}

export interface BeachTide extends BeachFact {
	/** The water after the next one: "basse mer 12 h 10". */
	after: string | null;
	/** How high the sea is and the way it goes, for the drawing; null where there is hardly any tide. */
	mark: TideMark | null;
}

/**
 * The waves, the water and the UV index of the day, from the weather of the beach (`marine`); the UV index alone when the beach is
 * not known to be by the sea (`bySea`): the weather of a lake beside the coast has the waves of the ocean.
 */
export function beachWater(
	lang: Lang,
	weather: Pick<PointWeather, 'marine' | 'daily' | 'utcOffsetS'>,
	now: number,
	bySea: boolean
): BeachFact[] {
	const tr = translator(lang);
	const f = placeFormat(lang);
	const sea = bySea ? weather.marine : null;
	const out: BeachFact[] = [];
	if (sea?.waveM != null)
		out.push({
			key: 'waves',
			label: tr('towns.beach.waves'),
			value: f.length(sea.waveM),
			sub: [
				sea.wavePeriodS != null ? `${Math.round(sea.wavePeriodS)}\u00a0s` : null,
				sea.waveDeg != null ? compass(lang, sea.waveDeg) : null
			]
				.filter(Boolean)
				.join(' · ')
		});
	if (sea?.seaTempC != null)
		out.push({
			key: 'water',
			label: tr('towns.beach.water'),
			value: `${f.deg(sea.seaTempC)}°`,
			sub: tr('towns.beach.waterSub')
		});
	const today = new Date((now + (weather.utcOffsetS ?? 0)) * 1000).toISOString().slice(0, 10);
	const uv = weather.daily.find((d) => d.date === today)?.uvMax ?? null;
	if (uv != null)
		out.push({
			key: 'uv',
			label: tr('towns.beach.uv'),
			value: number(lang, uv, 0),
			sub: tr('towns.beach.uvSub')
		});
	return out;
}

/** Under the facts: whether the waves and the water shown are those of an earlier answer, and what the tide is worth. */
export function beachNotes(
	lang: Lang,
	weather: Pick<PointWeather, 'marine'> | null,
	water: readonly BeachFact[],
	tide: BeachTide | null
): string[] {
	const tr = translator(lang);
	const old = weather?.marine?.stale && water.some((f) => f.key !== 'uv');
	return [old ? tr('towns.beach.stale') : null, tide ? tr('towns.beach.tideNote') : null].filter(
		(s) => s !== null
	);
}

/**
 * The next high and low waters of the beach at its own clock, and the coefficient nearest to now where it means something. Where the
 * sea hardly moves (its pill has the flag alone) it is said, without the hours.
 */
export function beachTide(
	lang: Lang,
	extremes: readonly TideExtreme[] | undefined,
	coefficients: TideCurve['coefficients'],
	at: { lat: number; lon: number },
	now: number
): BeachTide | null {
	const next = extremes?.find((e) => e.t > now);
	if (!extremes || !next) return null;
	const tr = translator(lang);
	if ((portNow(extremes, now)?.range ?? Infinity) < HARDLY_ANY_M)
		return {
			key: 'tide',
			label: tr('towns.beach.tide'),
			value: tr('towns.beach.hardly'),
			sub: tr('tide.pin.hardly'),
			after: null,
			mark: null
		};
	const zone = franceZone(at.lat, at.lon);
	const word = (kind: 'high' | 'low') => tr(kind === 'high' ? 'towns.beach.high' : 'towns.beach.low');
	const after = extremes.find((e) => e.t > next.t && e.kind !== next.kind);
	const coefficient = showsFrenchCoefficient(at.lat, at.lon)
		? coefficients.reduce<(typeof coefficients)[number] | null>(
				(best, c) => (!best || Math.abs(c.t - now) < Math.abs(best.t - now) ? c : best),
				null
			)
		: null;
	return {
		key: 'tide',
		label: word(next.kind),
		value: clock(lang, next.t, zone),
		sub: [
			tr(next.kind === 'high' ? 'towns.beach.rising' : 'towns.beach.falling'),
			coefficient ? tr('towns.beach.coef', { c: coefficient.value }) : null
		]
			.filter(Boolean)
			.join(' · '),
		after: after ? `${word(after.kind)} ${clock(lang, after.t, zone)}` : null,
		mark: tideMark(extremes, now)
	};
}

/** The class of the water of the bathing site beside the beach; null when there is none, or none classed. */
export function beachBathing(
	lang: Lang,
	near: NearBathing | null,
	word: (q: Quality) => string
): (BeachFact & { quality: Quality }) | null {
	const quality = near ? classOf(near.place) : null;
	if (!near || !quality) return null;
	const tr = translator(lang);
	return {
		key: 'bathing',
		label: tr('towns.beach.bathing'),
		value: word(quality),
		sub: [near.place.name, tr('towns.beach.bathingSub')].filter(Boolean).join(' · '),
		quality
	};
}
