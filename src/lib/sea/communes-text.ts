// The words of the page of a commune (`/sea/communes/<id>`), in French and English. What a class of water, a port or a slot is called
// comes from `places-text.ts` and `activities.ts`.
import { type Lang, inLang, type BaseLang, phrase } from '../i18n';
import { hourLabel, slotWords } from '../surf';
import { qualities, type BeachSurf, type CommuneBeach } from './communes';

const TEXT = {
	fr: {
		title: 'Plages {of}',
		head: 'Plages {of} ({department}) : carte et qualité de l’eau',
		meta: 'Les {count} plages {of} ({department}) dont l’eau est contrôlée, sur une carte : {names} {quality}',
		above: 'Mer · {department} · {count} plages',
		quality: 'Classe de l’eau sur 2021 à 2024 : {list}.',
		'class.excellent': '{count} excellentes',
		'class.good': '{count} bonnes',
		'class.sufficient': '{count} suffisantes',
		'class.poor': '{count} insuffisantes',
		'class.excellent.1': '1 excellente',
		'class.good.1': '1 bonne',
		'class.sufficient.1': '1 suffisante',
		'class.poor.1': '1 insuffisante',
		'surf.good': 'Surf bon',
		'surf.possible': 'Surf possible',
		'surf.poor': 'Surf déconseillé',
		'surf.slot': '{verdict}, {slot}',
		'surf.answer': '{verdict} · {name}',
		'surf.answerSlot': '{verdict}, {slot} · {name}',
		'surf.from': 'avis du spot {name}',
		legend:
			'Touchez une plage pour ouvrir sa fiche. Le petit drapeau blanc veut seulement dire « plage » : Vigie ne connaît pas la couleur du drapeau de baignade.',
		map: 'Carte des plages {of}',
		mapFailed: 'La carte ne s’affiche pas pour le moment. Les plages sont dans la liste.',
		mapAll: 'Toutes les plages',
		list: 'Les {count} plages',
		water: 'Qualité de l’eau',
		'group.open': 'Mer ouverte',
		'group.sheltered': 'Eaux abritées',
		'group.unknown': 'Plages',
		'group.others': 'Autres plages',
		'kind.open': 'Plage · mer ouverte',
		'kind.sheltered': 'Plage · eaux abritées',
		'kind.unknown': 'Plage',
		ports: 'Ports',
		openCard: '{name}, ouvrir la fiche',
		close: 'Fermer la fiche',
		back: 'Retour',
		full: 'La fiche complète',
		weather: 'Météo de maintenant',
		noWeather: 'La météo de cette plage n’est pas disponible pour le moment.',
		wind: 'Vent',
		gusts: 'rafales {gust}',
		windShort: 'Vent {wind}',
		wavesShort: 'Vagues {waves}',
		noClass: 'Non classée',
		'noSea.sheltered':
			'Pas de vagues ni de marée ici : celles du large ne valent pas pour ces eaux abritées.',
		'noSea.unknown':
			'Pas de vagues ni de marée ici : Vigie ne sait pas si cette plage donne sur la mer ouverte.',
		'noSea.tideOnly':
			'Pas de vagues ici : Vigie ne sait pas si cette plage donne sur la mer ouverte. La marée, elle, y entre.',
		'noSea.failed':
			'Ni vagues ni marée pour le moment : Vigie n’a pas pu lire si cette plage donne sur la mer ouverte.',
		noTide: 'Pas d’horaires de marée ici : la fiche complète peut les avoir.',
		noWaves: 'Les vagues de cette plage ne sont pas disponibles pour le moment.',
		qualityNote:
			'La classe de l’eau d’une plage porte sur les saisons 2021 à 2024, pas sur l’état de l’eau aujourd’hui. Les drapeaux, l’affichage de la commune et les sauveteurs restent la référence.',
		flag: 'Drapeau de baignade : regardez sur place, Vigie ne le connaît pas.',
		safety:
			'Rien ici ne dit qu’on peut se baigner aujourd’hui : regardez la mer, les drapeaux et l’affichage de la commune.',
		places: 'Les lieux du littoral',
		ofCommune: 'Toutes les plages {of}'
	},
	en: {
		title: 'Beaches {of}',
		head: 'Beaches {of} ({department}): map and water quality',
		meta: 'The {count} beaches {of} ({department}, France) whose water is monitored, on a map: {names} {quality}',
		above: 'Sea · {department} · {count} beaches',
		quality: 'Class of the water over 2021 to 2024: {list}.',
		'class.excellent': '{count} excellent',
		'class.good': '{count} good',
		'class.sufficient': '{count} sufficient',
		'class.poor': '{count} poor',
		'class.excellent.1': '1 excellent',
		'class.good.1': '1 good',
		'class.sufficient.1': '1 sufficient',
		'class.poor.1': '1 poor',
		'surf.good': 'Good surf',
		'surf.possible': 'Possible surf',
		'surf.poor': 'Surf not advised',
		'surf.slot': '{verdict}, {slot}',
		'surf.answer': '{verdict} · {name}',
		'surf.answerSlot': '{verdict}, {slot} · {name}',
		'surf.from': 'verdict of the spot {name}',
		legend:
			'Touch a beach to open its card. The small white flag only means "beach": Vigie does not know the colour of the bathing flag.',
		map: 'Map of the beaches {of}',
		mapFailed: 'The map cannot be shown for the moment. The beaches are in the list.',
		mapAll: 'All the beaches',
		list: 'The {count} beaches',
		water: 'Water quality',
		'group.open': 'Open sea',
		'group.sheltered': 'Sheltered waters',
		'group.unknown': 'Beaches',
		'group.others': 'Other beaches',
		'kind.open': 'Beach · open sea',
		'kind.sheltered': 'Beach · sheltered waters',
		'kind.unknown': 'Beach',
		ports: 'Ports',
		openCard: '{name}, open its card',
		close: 'Close the card',
		back: 'Back',
		full: 'The full page',
		weather: 'Weather now',
		noWeather: 'The weather of this beach is not available for the moment.',
		wind: 'Wind',
		gusts: 'gusts {gust}',
		windShort: 'Wind {wind}',
		wavesShort: 'Waves {waves}',
		noClass: 'Not classed',
		'noSea.sheltered':
			'No waves nor tide here: those of the open sea do not hold for these sheltered waters.',
		'noSea.unknown': 'No waves nor tide here: Vigie does not know whether this beach faces the open sea.',
		'noSea.tideOnly':
			'No waves here: Vigie does not know whether this beach faces the open sea. The tide does come in.',
		'noSea.failed': 'No waves nor tide for now: Vigie could not read whether this beach faces the open sea.',
		noTide: 'No hours of the tide here: the full page may have them.',
		noWaves: 'The waves at this beach are not available for now.',
		qualityNote:
			'The class of the water of a beach is that of the seasons 2021 to 2024, not the state of the water today. The flags, the notices of the commune and the lifeguards remain the reference.',
		flag: 'Bathing flag: look on the spot, Vigie does not know it.',
		safety:
			'Nothing here says that you can bathe today: look at the sea, the flags and the notices of the commune.',
		places: 'The places of the coast',
		ofCommune: 'All the beaches {of}'
	}
} as const satisfies Record<BaseLang, Record<string, string>>;

export type CommuneKey = keyof (typeof TEXT)['fr'];

/** The word for a key, `{placeholders}` replaced. */
export function communeText(lang: Lang, key: CommuneKey, vars: Record<string, string | number> = {}): string {
	return inLang(lang, TEXT)[key].replace(/\{(\w+)\}/g, (all, name: string) => String(vars[name] ?? all));
}

/** For the tests: both languages say the same things. */
export const COMMUNE_TEXT = TEXT;

/** "Surf bon, samedi 14 h – 18 h": the verdict of the surf at a beach and its best slot. */
export function slotText(lang: Lang, surf: Pick<BeachSurf, 'verdict' | 'slot'>): string {
	const verdict = communeText(lang, `surf.${surf.verdict}`);
	return surf.slot ? communeText(lang, 'surf.slot', { verdict, slot: slotOf(lang, surf.slot) }) : verdict;
}

const slotOf = (lang: Lang, slot: { start: number; end: number }) =>
	`${slotWords(lang, slot.start)} – ${hourLabel(lang, slot.end)}`;

/** The same said of the best beach of the commune: "Surf bon, samedi 14 h – 18 h · Plage de la Gravière". */
export function surfAnswer(lang: Lang, surf: BeachSurf): string {
	const vars = { verdict: communeText(lang, `surf.${surf.verdict}`), name: surf.spot.name };
	return surf.slot
		? communeText(lang, 'surf.answerSlot', { ...vars, slot: slotOf(lang, surf.slot) })
		: communeText(lang, 'surf.answer', vars);
}

/** "Classe de l’eau sur 2021 à 2024 : 6 excellentes, 1 bonne."; null when no beach has a class. */
export function qualityText(lang: Lang, beaches: readonly Pick<CommuneBeach, 'quality'>[]): string | null {
	const list = qualities(beaches).map(({ quality, count }) =>
		communeText(lang, `class.${quality}${count === 1 ? '.1' : ''}` as CommuneKey, { count })
	);
	return list.length ? communeText(lang, 'quality', { list: list.join(', ') }) : null;
}

/** The names of the beaches for a search result, as many as fit in `room` characters. */
export function namesText(beaches: readonly Pick<CommuneBeach, 'name'>[], room = 90): string {
	const names: string[] = [];
	for (const { name } of beaches) {
		if ([...names, name].join(', ').length > room) return `${names.join(', ')}…`;
		names.push(name);
	}
	return `${names.join(', ')}.`;
}

/**
 * A commune after "plages" or "beaches": "de Nice", "d’Antibes", "du Lavandou", "des Sables-d'Olonne", "de La Ciotat". The h of the
 * communes of the coast is silent (Hyères, Honfleur) but in Haut and Haute.
 */
export function ofCommune(lang: Lang, name: string): string {
	if (lang !== 'fr') return phrase(lang, 'of {name}').replace('{name}', name);
	if (name.startsWith('Le ')) return `du ${name.slice(3)}`;
	if (name.startsWith('Les ')) return `des ${name.slice(4)}`;
	if (name.startsWith('Île-')) return `de l’${name}`;
	const plain = name.normalize('NFKD').replace(/\p{M}/gu, '');
	const vowel = /^(?:[AEIOUŒ]|H(?!aut)|Y[^aeiou])/.test(plain);
	return vowel ? `d’${name}` : `de ${name}`;
}
