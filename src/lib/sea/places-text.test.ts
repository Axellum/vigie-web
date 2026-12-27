import { describe, expect, it } from 'vitest';
import { PLACE_TYPES, QUALITIES, USES, type SeaPlace } from './places';
import {
	dateLabel,
	licenceText,
	placeDescription,
	placeLabel,
	placePageTitle,
	PLACES_TEXT,
	placesText,
	placeTitle,
	placeWhere,
	waterAroundText
} from './places-text';

const seaPlace = (over: Partial<SeaPlace>): SeaPlace => ({
	id: 'bathing-x-0001',
	type: 'bathing',
	name: 'Grande Plage',
	near: null,
	commune: null,
	lat: 48,
	lon: -2,
	distanceKm: null,
	uses: null,
	quality: null,
	...over
});

describe('the words of the pages of the places', () => {
	it('has every text in both languages, with the same placeholders', () => {
		expect(Object.keys(PLACES_TEXT.en).sort()).toEqual(Object.keys(PLACES_TEXT.fr).sort());
		const holes = (text: string) => (text.match(/\{\w+\}/g) ?? []).sort();
		for (const key of Object.keys(PLACES_TEXT.fr) as (keyof typeof PLACES_TEXT.fr)[])
			expect(holes(PLACES_TEXT.en[key]), key).toEqual(holes(PLACES_TEXT.fr[key]));
	});

	it('names every kind, class and use the API can give, in both languages', () => {
		for (const lang of ['fr', 'en'] as const) {
			for (const type of PLACE_TYPES) {
				expect(placesText(lang, `type.${type}`)).not.toBe(`type.${type}`);
				expect(placesText(lang, `types.${type}`)).not.toBe(`types.${type}`);
				expect(placesText(lang, `about.${type}`)).not.toBe(`about.${type}`);
				expect(placesText(lang, `metaPlace.${type}`, { title: 'X' })).toContain('X');
			}
			for (const q of QUALITIES) expect(placesText(lang, `quality.${q}`)).not.toBe(`quality.${q}`);
			for (const use of USES) expect(placesText(lang, `use.${use}`)).not.toBe(`use.${use}`);
		}
	});

	it('says that a catalogue is not a forecast, in the safety line and in the descriptions', () => {
		expect(PLACES_TEXT.fr.safety).toContain('pas une prévision');
		expect(PLACES_TEXT.en.safety).toContain('not a forecast');
		for (const type of PLACE_TYPES) {
			expect(placeDescription('fr', seaPlace({ type }), [])).toMatch(
				/pas une prévision|pas l’eau d’aujourd’hui/
			);
			expect(placeDescription('en', seaPlace({ type }), [])).toMatch(/not a forecast|not the water of today/);
		}
	});

	it('keeps the water class a context: the class of the seasons, never the water of today', () => {
		expect(PLACES_TEXT.fr.qualityNote).toContain('pas l’état de l’eau aujourd’hui');
		expect(PLACES_TEXT.en.qualityNote).toContain('not the state of the water today');
		expect(PLACES_TEXT.fr.quality).toContain('2021 à 2024');
	});

	it('fills the placeholders, and falls back to French, then to the key', () => {
		expect(placesText('en', 'around', { place: 'Brest' })).toBe('Around Brest');
		expect(placesText('fr', 'around', { place: 'Brest' })).toBe('Autour de Brest');
		expect(placesText('en', 'no.such.key')).toBe('no.such.key');
	});
});

describe('the title of a place', () => {
	const base = { near: null, lat: 48.6429, lon: -2.0236 };

	it('is its own name when it has one', () => {
		expect(placeTitle('fr', { ...base, type: 'port', name: 'Port de Saint-Malo', near: 'Bas-Sablons' })).toBe(
			'Port de Saint-Malo'
		);
	});

	it('is its kind and the nearest locality when it has no name', () => {
		expect(placeTitle('fr', { ...base, type: 'slipway', name: null, near: 'Saint-Malo' })).toBe(
			'Cale de mise à l’eau près de Saint-Malo'
		);
		expect(placeTitle('en', { ...base, type: 'anchorage', name: null, near: 'Brest' })).toBe(
			'Anchorage near Brest'
		);
	});

	it('is its kind and its position when it has neither', () => {
		expect(placeTitle('fr', { ...base, type: 'slipway', name: null })).toBe(
			'Cale de mise à l’eau (48.643, -2.024)'
		);
	});

	it('says where it is: the commune, then the locality when it adds something', () => {
		expect(placeWhere({ name: 'L’Éventail', near: 'Saint-Malo', commune: 'Saint-Malo' })).toBe('Saint-Malo');
		expect(placeWhere({ name: 'Port', near: 'Bas-Sablons', commune: 'Saint-Malo' })).toBe(
			'Saint-Malo · Bas-Sablons'
		);
		expect(placeWhere({ name: 'Port', near: 'Bas-Sablons', commune: null })).toBe('Bas-Sablons');
		expect(placeWhere({ name: null, near: 'Saint-Malo', commune: null })).toBeNull();
		// Two communes of one name, told apart by their territory; the mainland is not named.
		const caritan = { name: 'Caritan', near: 'Sainte-Anne', commune: 'Sainte-Anne' };
		expect(placeWhere({ ...caritan, lat: 14.43, lon: -60.89 })).toBe('Sainte-Anne · Martinique');
		expect(placeWhere({ ...caritan, lat: 16.24, lon: -61.35 })).toBe('Sainte-Anne · Guadeloupe');
		expect(placeWhere({ ...caritan, lat: 48.65, lon: -2.02 })).toBe('Sainte-Anne');
	});
});

describe('the title and the description of the page of a place', () => {
	it('tells apart the places that share a name: the commune, else the nearest locality', () => {
		expect(placeLabel('fr', seaPlace({ commune: 'Le Palais' }))).toBe('Grande Plage, Le Palais');
		expect(placeLabel('fr', seaPlace({ type: 'port', name: 'Port de Porscave', near: 'Porz Skaf' }))).toBe(
			'Port de Porscave (Porz Skaf)'
		);
		expect(placeLabel('en', seaPlace({ type: 'port', name: 'Port de Porscave', near: 'Porz Skaf' }))).toBe(
			'Port de Porscave (Porz Skaf)'
		);
	});

	it('does not repeat what the name already says, accents, capitals and hyphens aside, but whole words only', () => {
		expect(placeLabel('fr', seaPlace({ name: 'Plage de SAINT MALO', commune: 'Saint-Malo' }))).toBe(
			'Plage de SAINT MALO'
		);
		expect(placeLabel('fr', seaPlace({ type: 'port', name: 'Port d’Audenge', near: 'Audenge' }))).toBe(
			'Port d’Audenge'
		);
		expect(placeLabel('fr', seaPlace({ name: 'Les Baux', commune: 'Eaux' }))).toBe('Les Baux, Eaux');
		expect(placeLabel('fr', seaPlace({ name: 'Plage de Brestois', commune: 'Brest' }))).toBe(
			'Plage de Brestois, Brest'
		);
	});

	it('says what the page has: the class of the water only when there is one', () => {
		const at = { commune: 'Le Palais' };
		expect(placePageTitle('fr', seaPlace({ ...at, quality: 'good' }))).toBe(
			'Grande Plage, Le Palais · baignade et qualité de l’eau'
		);
		for (const quality of [null, 'unclassified'] as const) {
			expect(placePageTitle('fr', seaPlace({ ...at, quality }))).toBe(
				'Grande Plage, Le Palais · site de baignade'
			);
			expect(placeDescription('fr', seaPlace({ ...at, quality }), [])).not.toContain('Classe');
		}
		expect(placePageTitle('en', seaPlace({ type: 'dive', name: 'Pythéas', near: 'Port-Vendres' }))).toBe(
			'Pythéas (Port-Vendres) · dive site'
		);
		expect(placePageTitle('fr', seaPlace({ type: 'slipway', name: 'Cale de mise à l’eau' }))).toBe(
			'Cale de mise à l’eau'
		);
		expect(placePageTitle('fr', seaPlace({ type: 'slipway', name: null, near: 'Brest' }))).toBe(
			'Cale de mise à l’eau près de Brest · Lieux du littoral'
		);
	});

	it('describes a place by what the catalogue knows of it and by its neighbours', () => {
		const near = [
			seaPlace({ name: 'Le Mole', distanceKm: 0.5 }),
			seaPlace({ type: 'port', name: 'Port de Saint-Malo', distanceKm: 12.4 })
		];
		expect(
			placeDescription('fr', seaPlace({ name: 'Bon Secours', commune: 'Saint-Malo', quality: 'poor' }), near)
		).toBe(
			'Bon Secours, Saint-Malo : site de baignade. Classe de l’eau sur 2021 à 2024 : insuffisante. À proximité : Le Mole (0,5 km), Port de Saint-Malo (12 km). Le classement des saisons, pas l’eau d’aujourd’hui.'
		);
		expect(
			placeDescription('en', seaPlace({ type: 'port', name: 'Port A', uses: ['fishing', 'leisure'] }), [])
		).toBe('Port A: a port of the French coast. Uses: fishing, pleasure boats. A catalogue, not a forecast.');
	});

	it('counts the classes of water around in one sentence', () => {
		const classes = [
			{ quality: 'excellent', count: 20 },
			{ quality: 'poor', count: 1 }
		] as const;
		expect(waterAroundText('fr', classes, 10, true)).toBe(
			'Classe de l’eau des autres sites de baignade à moins de 10 km, sur 2021 à 2024 : excellente (20), insuffisante (1).'
		);
		expect(waterAroundText('en', classes, 10, false)).toBe(
			'Class of the water of the bathing sites within 10 km, over 2021 to 2024: excellent (20), poor (1).'
		);
	});
});

describe('the licence line of the API', () => {
	const api = 'ODbL-1.0 (OpenStreetMap), Licence Ouverte (Sandre), Licence Ouverte 2.0 (bathing quality)';

	it('keeps the names of the licences and says in French what the known ones cover', () => {
		expect(licenceText('fr', api)).toBe(
			'ODbL-1.0 (OpenStreetMap), Licence Ouverte (Sandre), Licence Ouverte 2.0 (qualité des baignades)'
		);
	});

	it('says in French the IGN beside the bathing quality too', () => {
		const ign = 'Licence Ouverte 2.0 (bathing quality; IGN, BD TOPO)';
		expect(licenceText('fr', ign)).toBe('Licence Ouverte 2.0 (qualité des baignades ; IGN, BD TOPO)');
		expect(licenceText('en', ign)).toBe(ign);
	});

	it('is the API’s own line in English', () => {
		expect(licenceText('en', api)).toBe(api);
	});

	it('leaves as it is what it does not know: a new source, an empty line, a line with no brackets', () => {
		expect(licenceText('fr', 'CC BY 4.0 (tide model)')).toBe('CC BY 4.0 (tide model)');
		expect(licenceText('fr', '')).toBe('');
		expect(licenceText('fr', 'ODbL-1.0')).toBe('ODbL-1.0');
	});
});

describe('the date of the catalogue', () => {
	it('is written in words, in Paris', () => {
		const built = Date.parse('2026-11-08T11:17:21Z') / 1000;
		expect(dateLabel('fr', built)).toBe('8 novembre 2026');
		expect(dateLabel('en', built)).toBe('8 November 2026');
	});
});
