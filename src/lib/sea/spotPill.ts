// The pill of a beach of the sea on a map (MapView), the same as that of a beach or a town of the weather: the flag before the sea,
// as high on the sand as the tide is, the figures of the hour for the activity chosen, the sign of the verdict, and the name under it.
// Several beaches of a place are one pill with the name of the place and how many they are (spotLayout.ts).
import type { Verdict } from '../activities';
import type { Lang } from '../i18n';
import { bandWidth, placeBand } from '../townMarkers';
import type { SeaPin } from './map';
import type { SpotItem } from './spotLayout';
import { seaText } from './text';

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
	item.place && item.pins.length > 1 ? seaText(lang, 'pin.beaches', { count: item.pins.length }) : null;

/** The room a pill takes with its name, px: a guess from its words, since a pill is laid out before it is drawn. */
export function spotPillSize({ pin, pins, name, place }: Pick<SpotItem, 'pin' | 'pins' | 'name' | 'place'>): {
	w: number;
	h: number;
} {
	const pill =
		bandWidth('beach', tideOf(pin) != null) +
		(pin.swellFrom != null ? 14 : 0) +
		(pin.text ? pin.text.length * 6.6 : 0) +
		(pin.wind ? 12 + pin.wind.length * 6.6 : 0) +
		(pin.windFrom != null ? 14 : 0) +
		(pin.verdict ? 19 : 0) +
		14;
	return {
		w: Math.round(Math.max(pill, Math.min(140, name.length * 6 + 6))),
		h: place && pins.length > 1 ? 51 : 39
	};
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

/** What a screen reader says of a pill. */
export const spotPillLabel = (lang: Lang, item: SpotItem): string => {
	const count = countText(lang, item);
	return count ? `${item.name}, ${count}. ${item.pin.label}` : item.pin.label;
};
