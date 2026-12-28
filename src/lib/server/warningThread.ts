import { createHash } from 'node:crypto';
import { rank } from '#lib/levels.js';
import { warningHref } from '#lib/rows.js';
import { slug } from '#lib/transform.js';
import type { WarningsData, WarningSummary } from '#lib/types.js';

/**
 * The thread of a warning: what its bulletins have in common, the source, the area and the phenomenon. The identifier changes
 * at each bulletin (MF-VIGILANCE-64-3-2026-12-20T09:21:52Z). `null` without both: the warning is its own thread.
 *
 * In France MeteoAlarm stands in for Météo-France when it gives no answer, with a copy of the same warnings: one thread for
 * both, or each would be told again when the source changes, both ways.
 *
 * Overseas, the API has one word for dangers Météo-France numbers apart: a wind for the « Vent » and the « Cyclone » (10), "other"
 * for those it does not know. Each number has its own thread then.
 */
export function warningThread(w: WarningSummary): string | null {
	// Vigicrues puts the reference of its bulletin in the identifier (`20102026_10:AG12`), two a day or more, and may not name the
	// river: the API's own id is the stretch alone (`vigicrues:AG12`).
	if (w.source === 'vigicrues' && w.apiId) return `w:${w.cc}:${w.apiId}`;
	const area = w.area ? slug(w.area) : null;
	if (!area || !w.phenomenon) return null;
	const number = w.cc !== 'FR' && w.source === 'meteofrance' && /^MF-VIGILANCE-\d+-(\d+)-/.exec(w.id)?.[1];
	if (number && (number === '10' || w.phenomenon === 'other'))
		return `w:${w.cc}:meteofrance:${area}:${number === '10' ? 'cyclone' : `other-${number}`}`;
	if (w.cc !== 'FR' || w.source !== 'meteoalarm') return `w:${w.cc}:${w.source}:${area}:${w.phenomenon}`;
	// Météo-France's "pluie-inondation", a rain warning there, is a "rain-flood" of MeteoAlarm, which the API counts as a flood.
	return `w:FR:meteofrance:${area}:${w.rainFlood ? 'rain' : w.phenomenon}`;
}

/**
 * A short mark of the thread, for an address: an area of the United States may be named by 500 letters. The page looks for it in the
 * whole country, where two areas can have one name (Teslin, in the Yukon and in British Columbia): it has the code of the area too,
 * which ends the site's id. Not in metropolitan France: Météo-France and MeteoAlarm have each their codes, and a name is one area.
 * "other" gets none: two warnings of it can be two dangers.
 */
function threadMark(w: WarningSummary): string | null {
	const thread = w.phenomenon === 'other' ? null : warningThread(w);
	if (!thread) return null;
	const code = thread.startsWith('w:FR:meteofrance:') ? '' : (/~([^~]+)(?:~\d+)?$/.exec(w.id)?.[1] ?? '');
	return createHash('sha256').update(`${thread}|${code}`).digest('hex').slice(0, 16);
}

/** The address of a warning in a message, which may be opened hours later: it finds the bulletin that replaced this one. */
export function lastingWarningHref(w: WarningSummary): string {
	const mark = threadMark(w);
	return mark ? `${warningHref(w)}?thread=${mark}` : warningHref(w);
}

/** The warning in force that has this mark: the strongest one, then the first to end (a day from now when its source gives no end),
 *  as for the message (`matchAndNotify`). */
export function warningOfMark(
	data: Pick<WarningsData, 'warnings'>,
	mark: string | null,
	nowS: number
): WarningSummary | null {
	if (!mark) return null;
	const end = (w: WarningSummary) => w.ends ?? w.expires ?? nowS + 86_400;
	const found = data.warnings.filter(
		(w) => rank(w.level) > rank('GREEN') && end(w) > nowS && threadMark(w) === mark
	);
	return found.sort((a, b) => rank(b.level) - rank(a.level) || end(a) - end(b))[0] ?? null;
}
