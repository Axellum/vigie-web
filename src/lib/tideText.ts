// The words of the map of the tides that several of its parts write the same way.
import { number } from './format';
import { translator, type Lang } from './i18n';
import { inLine, moonSun } from './moonSun';
import type { TideView } from './tideField';
import {
	atPort,
	HARDLY_ANY_M,
	journey,
	journeyTime,
	portNow,
	TIDE_PORTS,
	type PortNow,
	type PortTide
} from './tidePorts';

/** A time as people say it, in the reader's own time zone: "17 h 05" in French, "17:05" in English. */
export function tideClock(lang: Lang, t: number): string {
	const at = new Date(t * 1000);
	const minutes = String(at.getMinutes()).padStart(2, '0');
	return lang === 'fr'
		? `${at.getHours()}\u00a0h\u00a0${minutes}`
		: `${String(at.getHours()).padStart(2, '0')}:${minutes}`;
}

/** An hour of the clock, for the lines of the hours to come. */
export function tideHour(lang: Lang, t: number): string {
	const at = new Date(t * 1000);
	// Where the clocks are half an hour off the others, the hour alone would be wrong.
	if (at.getMinutes()) return tideClock(lang, t);
	return lang === 'fr' ? `${at.getHours()}\u00a0h` : `${String(at.getHours()).padStart(2, '0')}:00`;
}

/** How long, in hours and minutes: "8 h 06", "8 h 06 min". */
export function tideLasting(lang: Lang, s: number): string {
	const min = Math.round(s / 60);
	const mm = String(min % 60).padStart(2, '0');
	return lang === 'fr'
		? `${Math.floor(min / 60)}\u00a0h\u00a0${mm}`
		: `${Math.floor(min / 60)}\u00a0h\u00a0${mm}\u00a0min`;
}

/** A height of tide, always to the tenth, so that a column of them lines up: "8,0 m", "8.0 m". */
export function tideMetres(lang: Lang, m: number): string {
	const tenths = m.toFixed(1);
	return `${lang === 'fr' ? tenths.replace('.', ',') : tenths}\u00a0m`;
}

/** What is said in one sentence above the key of a view. The words between two `*` are the ones to stress. */
export function tideSentence(
	lang: Lang,
	view: TideView,
	t: number,
	/** The tides of the ports in view; none away from their coasts. */
	ports: readonly PortTide[]
): string {
	const tr = translator(lang);
	const now = TIDE_PORTS.flatMap((port) => {
		const state = portNow(ports.find((p) => p.id === port.id)?.extremes ?? [], t);
		return state ? [{ name: port.name, rank: port.rank, ...state }] : [];
	});
	if (view === 'when') {
		const trip = journeyTime(journey(ports, t));
		return trip
			? tr('tide.say.when.trip', { time: tideLasting(lang, trip.s), from: trip.from.name, to: trip.to.name })
			: tr('tide.say.when.any');
	}
	if (view === 'range') {
		const sorted = [...now].sort((a, b) => b.range - a.range);
		const [most, least] = [sorted[0], sorted[sorted.length - 1]];
		return most && most.range > 2 * least.range
			? tr('tide.say.range.two', {
					most: tideMetres(lang, most.range),
					at: atPort(lang, most.name),
					least: tideMetres(lang, least.range),
					other: atPort(lang, least.name)
				})
			: tr('tide.say.range.any');
	}
	const real = now.filter((p) => p.range >= HARDLY_ANY_M);
	const at = (list: typeof real) =>
		joined(
			lang,
			[...list]
				.sort((a, b) => a.rank - b.rank)
				.slice(0, 3)
				.map((p) => atPort(lang, p.name))
		);
	const high = real.filter((p) => p.full > 0.85);
	const low = real.filter((p) => p.full < 0.15);
	if (high.length && low.length) return tr('tide.say.now.both', { high: at(high), low: at(low) });
	if (high.length) return tr('tide.say.now.high', { high: at(high) });
	if (low.length) return tr('tide.say.now.low', { low: at(low) });
	const way = (p: PortNow) => tr(p.rising ? 'tide.say.up' : 'tide.say.down');
	const [first, last] = [real[0], real[real.length - 1]];
	if (!first) return tr('tide.say.now.any');
	if (first === last) return tr('tide.say.now.one', { way: way(first), at: atPort(lang, first.name) });
	return tr('tide.say.now.two', {
		way: way(first),
		at: atPort(lang, first.name),
		otherWay: way(last),
		other: atPort(lang, last.name)
	});
}

function joined(lang: Lang, words: string[]): string {
	const and = ` ${translator(lang)('tide.say.and')} `;
	return words.length > 1 ? words.slice(0, -1).join(', ') + and + words[words.length - 1] : words.join('');
}

/** The Moon, then the Sun, in two sentences: why the tides of these days are great or small. */
export function tideWhy(
	lang: Lang,
	t: number,
	/** Whether the sea follows the Moon by about two days here, as it does on the coasts of France. */
	delayed: boolean
): string {
	const tr = translator(lang);
	const { elongation, moonKm } = moonSun(t);
	const line = inLine(elongation);
	const was = inLine(moonSun(t - 1.8 * 86_400).elongation);
	const pull =
		delayed && was > 0.93 && line < 0.93
			? 'tide.why.wasInLine'
			: delayed && was < 0.35 && line >= 0.35
				? 'tide.why.wasAcross'
				: line > 0.9
					? 'tide.why.inLine'
					: line < 0.45
						? 'tide.why.across'
						: 'tide.why.partly';
	const far = moonKm < 368_000 ? 'tide.why.close' : moonKm > 398_000 ? 'tide.why.far' : 'tide.why.usual';
	return `${tr(pull)} ${tr(far, { km: number(lang, Math.round(moonKm / 1000) * 1000, 0) })}`;
}
