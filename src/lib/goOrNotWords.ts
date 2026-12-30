// The words of an answer of "Shall I go or not?", the same in the block of the home page and on the large landscape it opens.
import type { GoAnswer } from './goOrNot';
import { tOr, translator, type Key, type Lang } from './i18n';

const HEADS = {
	warning: 'go.no',
	unknown: 'go.unknown',
	yes: 'go.yes',
	dry: 'go.yes',
	wait: 'go.wait',
	no: 'go.no',
	wet: 'go.wet'
} as const;

export interface GoWords {
	/** « Plutôt oui ». */
	head: string;
	/** « de 14 h à 17 h ». */
	line: string | null;
	/** « Pluie vers 18 h ». */
	more: string | null;
}

export function goWords(lang: Lang, a: GoAnswer, hour: (t: number) => string): GoWords {
	const tr = translator(lang);
	const line = () => {
		if (a.kind === 'warning')
			return tr(a.warning.level === 'RED' ? 'go.red' : 'go.orange', {
				what: tOr(lang, `phen.${a.warning.phenomenon ?? 'other'}`, a.warning.phenomenon ?? '')
			});
		if (a.kind === 'unknown') return tr(`go.unread.${a.what}` as Key);
		if (a.kind === 'yes')
			return tr(a.mountain?.veryCold ? 'go.windowVeryCold' : a.cool ? 'go.windowCool' : 'go.window', {
				from: hour(a.from),
				to: hour(a.to)
			});
		if (a.kind === 'wait') return a.minutes ? tr('go.minutes', { n: a.minutes }) : tr('go.shower');
		if (a.kind === 'no')
			return a.why === 'avalanche' ? tr('go.why.avalanche', { n: a.level }) : tr(`go.why.${a.why}` as Key);
		return a.kind === 'dry' ? tr('go.noRain') : null;
	};
	const more = () => {
		// The danger of a bulletin is that of the slopes nobody watches over, more than that of the runs.
		if (a.kind === 'no' && a.why === 'avalanche') return tr('go.offPiste');
		if (a.kind !== 'yes') return null;
		if (a.mountain) return tr('go.topWind');
		return a.rainAt != null ? tr('go.rainAt', { at: hour(a.rainAt) }) : null;
	};
	return { head: tr(HEADS[a.kind]), line: line(), more: more() };
}
