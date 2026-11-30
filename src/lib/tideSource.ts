// Where the tide of a curve comes from, in the reader's words (vigie-api ADR 0073): the official prediction of a national service
// where the API has one (Kartverket in Norway, NOAA CO-OPS near its harmonic stations), the API's global model elsewhere. A
// sentence never says "computed by Vigie with the model" under a service's prediction, nor names a service under the model's tide.
import { number } from './format';
import { translator, type Lang } from './i18n';
import type { TideCurve } from './tides';

export type TideService = 'kartverket' | 'coops' | 'other';

/** The service whose prediction the curve is; null for the model's tide. A service the site does not know yet is `other`. */
export function tideService(curve: TideCurve): TideService | null {
	if (curve.prediction.source !== 'official') return null;
	if (curve.prediction.provider === 'kartverket_tides') return 'kartverket';
	if (curve.prediction.provider === 'coops_tides') return 'coops';
	return 'other';
}

export interface TideSourceText {
	/** The line over the panel of a point of the map. */
	title: string;
	/** The short note under the tide now of a folded card. */
	note: string;
	/** The sentence under the curve: who computed or predicted it, where, against what level. */
	origin: string;
	/** What the tide shown cannot do. */
	limits: string;
}

const OF = { kartverket: 'tide.ofKartverket', coops: 'tide.ofCoops', other: 'tide.ofOther' } as const;

export function tideSourceText(lang: Lang, curve: TideCurve): TideSourceText {
	const tr = translator(lang);
	// The model's point is a cell up to 30 km away, said to the kilometre; a CO-OPS station is within 10 km, said to 100 m.
	const km = (digits: number) =>
		curve.cell?.distanceKm != null ? number(lang, curve.cell.distanceKm, digits) : '–';
	const service = tideService(curve);
	if (!service)
		return {
			title: tr('tide.source'),
			note: tr('card.tideNote'),
			origin: tr('tide.computed', { model: curve.model ?? '–', km: km(0) }),
			limits: tr('tide.limits')
		};
	const station = curve.prediction.stationName ?? curve.prediction.stationId ?? '–';
	const of = tr(OF[service]);
	return {
		title: tr('tide.sourceOfficial', { of }),
		note: tr('card.tideNoteOfficial', { of }),
		origin:
			service === 'kartverket'
				? tr('tide.officialKartverket', { station })
				: service === 'coops'
					? tr('tide.officialCoops', { station, km: km(1) })
					: tr('tide.officialOther', { model: curve.model ?? '–', station }),
		limits: tr('tide.limitsOfficial')
	};
}
