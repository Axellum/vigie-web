// The beaches Vigie draws, by the bathing sites whose page shows them, and what each is called. How each is drawn is in
// `beachStyles.ts`, its land in `coasts/`.
import { inLang, type Lang } from '../i18n';

export interface BeachOf {
	/** The bathing sites whose page shows it (ids of the API's catalogue). */
	places: readonly string[];
	/**
	 * The beaches beside it, by their ids in the API's lists of the beaches and of the bathing sites, for a place that is at one of them:
	 * on the `same` sand, which this drawing shows too, or on an `other` shore, which it does not though it is near. Their own pages do
	 * not change.
	 */
	beside?: { same?: readonly string[]; other?: readonly string[] };
	/** Its file in `coasts/`, and its style. */
	file: string;
	subject: { fr: string; en: string };
}

export const BEACHES: readonly BeachOf[] = [
	{
		places: ['bathing-plage-centrale-sud-27f1'],
		// One beach along the ocean, with the sea on the same side.
		beside: { same: ['bathing-la-graviere-0480', 'beach-plage-de-la-graviere-af27'] },
		file: 'hossegor',
		subject: { fr: 'La plage d’Hossegor', en: 'The beach of Hossegor' }
	},
	{
		places: ['bathing-grande-plage-nord-palais-cf73', 'bathing-grande-plage-sud-casino-db56'],
		beside: {
			other: [
				'bathing-miramar-548d',
				'beach-plage-miramar-fb2f',
				'bathing-port-vieux-1bcb',
				'beach-plage-du-port-vieux-85a6'
			]
		},
		file: 'biarritz',
		subject: { fr: 'La Grande Plage de Biarritz', en: 'The Grande Plage of Biarritz' }
	},
	{
		places: ['bathing-pyla-la-corniche-b005'],
		file: 'pilat',
		subject: { fr: 'La dune du Pilat', en: 'The Dune of Pilat' }
	},
	{
		places: ['bathing-etretat-plage-9297'],
		file: 'etretat',
		subject: { fr: 'Les falaises d’Étretat', en: 'The cliffs of Étretat' }
	},
	{
		places: ['bathing-saint-guirec-e5f0'],
		beside: { other: ['beach-plage-de-la-bastille-3c4a'] },
		file: 'stguirec',
		subject: { fr: 'L’anse de Saint-Guirec', en: 'The cove of Saint-Guirec' }
	},
	{
		places: ['bathing-grande-plage-horloge-8d1e', 'bathing-grande-plage-palais-de-justice-e70e'],
		file: 'sables',
		subject: { fr: 'La Grande Plage des Sables-d’Olonne', en: 'The Grande Plage of Les Sables-d’Olonne' }
	},
	{
		places: ['bathing-en-vau-1c80'],
		file: 'envau',
		subject: { fr: 'La calanque d’En-Vau', en: 'The Calanque d’En-Vau' }
	},
	{
		places: ['bathing-palombaggia-902c'],
		file: 'palombaggia',
		subject: { fr: 'La plage de Palombaggia', en: 'Palombaggia beach' }
	}
];

/** The drawing of a bathing site, if it has one. */
export const beachOf = (placeId: string): BeachOf | undefined =>
	BEACHES.find((b) => b.places.includes(placeId));
export const beachSubject = (lang: Lang, beach: BeachOf) => inLang(lang, beach.subject);
