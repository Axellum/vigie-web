// The pill of a beach of the sea on a map (MapView), the same as that of a beach or a town of the weather: the flag before the sea,
// as high on the sand as the tide is, the figures of the hour for the activity chosen, the sign of the verdict, and the name under it.
// Several beaches of a place are one pill with the name of the place and how many they are (spotLayout.ts).
import type { Verdict } from '../activities';
import { t, type Lang } from '../i18n';
import { bandWidth, placeBand } from '../townMarkers';
import type { SeaPin } from './map';
import type { SpotBox, SpotItem } from './spotLayout';
import { beachCount } from './text';

/** The height of the pill itself, above its name, px. */
const BODY_H = 26;

/** Where the water stands on the band for the third of the range it is in: the middle of that third. */
const THIRD = { low: 1 / 6, mid: 1 / 2, high: 5 / 6 } as const;

const tideOf = (pin: SeaPin) =>
	pin.tide && pin.stage ? { full: THIRD[pin.stage], rising: pin.tide === 'rising', next: 0 } : null;

const SIGNS: Record<Verdict, string> = {
	good: '<path d="M4.2 8.4l2.6 2.7 5-5.8"/>',
	possible: '<path d="M3.8 9.2c1.5-2.4 2.9-2.4 4.2-1.2s2.7 1.2 4.2-1.2"/>',
	poor: '<path d="M5.2 5.2l5.6 5.600M10.8 5.2l-5.6 5.6"/>'
};
/** The verdict by its sign as well as by its colour; nothing where there is no verdict. */
export const verdictSign = (v: Verdict | null): string =>
	v ? `<svg class="vs" data-verdict="${v}" viewBox="0 0 16 16" aria-hidden="true">${SIGNS[v]}</svg>` : '';

const SWELL = '<path d="M8 2l4.5 11L8 10.5 3.5 13z"/>';
const WIND = '<path d="M8 13V3M4 7l4-4 4 4"/>';
const arrow = (cls: string, from: number, path: string) =>
	`<svg class="${cls}" viewBox="0 0 16 16" style="transform:rotate(${Math.round(from + 180)}deg)" aria-hidden="true">${path}</svg>`;

/** How many beaches a pill stands for, in words; null for one alone. */
export const countText = (lang: Lang, item: Pick<SpotItem, 'place' | 'pins'>): string | null =>
	item.place && item.pins.length > 1 ? beachCount(lang, item.pins.length) : null;

type Drawn = Pick<SpotItem, 'pin' | 'pins' | 'name' | 'place' | 'star'>;

/** The widths of a pill and of its name under it, px: a guess from its words, since a pill is laid out before it is drawn. */
const nameWidth = (name: string) => Math.min(140, name.length * 6 + 6);
function bodyWidth({ pin, star }: Pick<SpotItem, 'pin' | 'star'>): number {
	return (
		bandWidth('beach', tideOf(pin) != null) +
		(pin.swellFrom != null ? 14 : 0) +
		(pin.text ? pin.text.length * 6.6 : 0) +
		(pin.wind ? 12 + pin.wind.length * 6.6 : 0) +
		(pin.windFrom != null ? 14 : 0) +
		(pin.verdict ? 19 : 0) +
		// The star, out of the corner of the pill, and what it moves the sign of the verdict by (townPills.css).
		(star ? 14 : 0) +
		14
	);
}

/** The room a pill takes with its name, px. */
export const spotPillSize = (item: Drawn): { w: number; h: number } => ({
	w: Math.round(Math.max(bodyWidth(item), nameWidth(item.name))),
	h: item.place && item.pins.length > 1 ? 51 : 39
});

/** The pill and its name apart, in its box: a town may have its own pill beside the name, which is narrower. */
export function spotPillParts(item: Drawn, [x0, y0, x1, y1]: SpotBox): [SpotBox, SpotBox] {
	const x = (x0 + x1) / 2;
	const [body, name] = [bodyWidth(item) / 2, nameWidth(item.name) / 2];
	return [
		[x - body, y0, x + body, y0 + BODY_H],
		[x - name, y0 + BODY_H, x + name, y1]
	];
}

const esc = (s: string) =>
	s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

export function spotPillHtml(lang: Lang, item: SpotItem, name = item.name, star = ''): string {
	const { pin } = item;
	const count = countText(lang, item);
	return (
		`<span class="pl">${placeBand('beach', { tide: tideOf(pin) })}` +
		(pin.swellFrom != null ? arrow('sw', pin.swellFrom, SWELL) : '') +
		(pin.text ? `<b>${esc(pin.text)}</b>` : '') +
		(pin.wind ? `<span class="wn">${esc(pin.wind)}</span>` : '') +
		(pin.windFrom != null ? arrow('wi', pin.windFrom, WIND) : '') +
		`${verdictSign(pin.verdict)}${star}</span><span class="nm">${esc(name)}</span>` +
		(count ? `<span class="ct">${esc(count)}</span>` : '')
	);
}

/** What a screen reader says of a pill: the name it shows, how many beaches it stands for, then the beach its figures are of. */
export const spotPillLabel = (lang: Lang, item: SpotItem, name = item.name, kept = false): string => {
	const said = [
		kept ? t(lang, 'hold.pin', { name }) : name === item.pin.name ? null : name,
		countText(lang, item)
	];
	const head = said.filter(Boolean).join(', ');
	return head ? `${head}. ${item.pin.label}` : item.pin.label;
};
