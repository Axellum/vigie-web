import { describe, expect, it } from 'vitest';
import { pointInBox } from './geo';
import { nearView, visitorSays, worldView, type VisitorView } from './visitorView';
import zones from './data/visitor-zones.json';

/** As the home map reads it. */
const view = (zone: string, language = 'fr-FR'): VisitorView =>
	nearView(zone, language) ?? worldView(zone, language, zones);
const holds = (v: VisitorView, lat: number, lon: number) => pointInBox(v.box, lon, lat);

describe('the territories of France', () => {
	it.each([
		['America/Guadeloupe', 'GP', 16.24, -61.53],
		['America/Martinique', 'MQ', 14.6, -61.07],
		['America/Cayenne', 'GF', 4.92, -52.31],
		['Indian/Reunion', 'RE', -20.88, 55.45],
		['Indian/Mayotte', 'YT', -12.78, 45.23],
		['America/Miquelon', 'PM', 46.78, -56.18],
		['America/Marigot', 'MF', 18.07, -63.08],
		['America/St_Barthelemy', 'BL', 17.9, -62.85],
		['Pacific/Tahiti', 'PF', -17.54, -149.57],
		['Pacific/Marquesas', 'PF', -8.91, -140.1],
		['Pacific/Gambier', 'PF', -23.12, -134.97],
		['Pacific/Noumea', 'NC', -22.27, 166.44],
		['Pacific/Wallis', 'WF', -13.28, -176.17]
	])('%s opens on %s, whatever the language', (zone, country, lat, lon) => {
		for (const language of ['fr-FR', 'fr', 'en-US']) {
			expect(view(zone, language).country).toBe(country);
			expect(holds(view(zone, language), lat, lon)).toBe(true);
		}
	});

	// The names the devices give since the time zone database merged the zones of the same clock.
	it.each([
		['America/Puerto_Rico', 'Pointe-à-Pitre', 16.24, -61.53],
		['America/Port_of_Spain', 'Fort-de-France', 14.6, -61.07],
		['America/Port_of_Spain', 'Marigot', 18.07, -63.08],
		['Asia/Dubai', 'Saint-Denis', -20.88, 55.45],
		['Africa/Nairobi', 'Mamoudzou', -12.78, 45.23],
		['Pacific/Tarawa', 'Mata-Utu', -13.28, -176.17]
	])('%s in French is wide enough for %s, and names no country', (zone, _town, lat, lon) => {
		expect(view(zone).country).toBeNull();
		expect(holds(view(zone), lat, lon)).toBe(true);
	});

	it('takes the territory the language names, and the country itself in another language', () => {
		expect(view('Asia/Dubai', 'fr-RE').country).toBe('RE');
		expect(view('America/Port_of_Spain', 'fr-MQ').country).toBe('MQ');
		expect(view('Asia/Dubai', 'ar-AE').country).toBe('AE');
		expect(view('America/Puerto_Rico', 'es-PR').country).toBe('PR');
		expect(view('Africa/Nairobi', 'en-KE').country).toBe('KE');
	});
});

describe('the other countries', () => {
	it.each([
		['Europe/Paris', 'fr-FR', 'FR'],
		['Europe/Paris', 'en-GB', 'FR'],
		['Europe/Brussels', 'fr-BE', 'BE'],
		['Europe/Brussels', 'fr-FR', 'BE'],
		['Europe/Zurich', 'fr-CH', 'CH'],
		['America/Toronto', 'fr-CA', 'CA'],
		['America/Montreal', 'fr-CA', 'CA'],
		['Europe/Madrid', 'es-ES', 'ES'],
		['Atlantic/Canary', 'es-ES', 'ES'],
		['Asia/Calcutta', 'en-IN', 'IN'],
		// The old names browsers give for Atikokan, Asmara and Chuuk.
		['America/Coral_Harbour', 'en-CA', 'CA'],
		['Africa/Asmera', 'en-ER', 'ER'],
		['Pacific/Truk', 'en-FM', 'FM'],
		['Europe/Kiev', 'uk-UA', 'UA'],
		['Europe/Berlin', 'sv-SE', 'SE'],
		['Europe/Berlin', 'de-DE', 'DE'],
		['Europe/Brussels', 'nl-NL', 'NL']
	])('%s in %s is %s', (zone, language, country) => expect(view(zone, language).country).toBe(country));

	it('opens on the islands of a zone of their own, not on the mainland', () => {
		expect(holds(view('Atlantic/Canary', 'es-ES'), 28.1, -15.4)).toBe(true);
		expect(holds(view('Atlantic/Canary', 'es-ES'), 40.4, -3.7)).toBe(false);
	});

	it.each([
		['Pacific/Tarawa', 'KI', 1.4, 173],
		['Europe/Kaliningrad', 'RU', 54.7, 20.5],
		['Australia/Hobart', 'AU', -42.9, 147.3],
		['America/Kralendijk', 'BQ', 12.15, -68.3],
		['Indian/Christmas', 'CX', -10.4, 105.7]
	])(
		'%s, far from the main land or without borders here, is framed on its town',
		(zone, country, lat, lon) => {
			expect(view(zone, 'xx').country).toBe(country);
			expect(holds(view(zone, 'xx'), lat, lon)).toBe(true);
		}
	);

	// The browser gives its own name for a zone, at times an old one: the country stays the same.
	it('knows the name the browser gives to each zone', () => {
		const countryOf = new Map(
			Object.entries(zones.countries).flatMap(([c, names]) => names.split(' ').map((n) => [n, c]))
		);
		for (const [zone, country] of countryOf) {
			const given = new Intl.DateTimeFormat('en', { timeZone: zone }).resolvedOptions().timeZone;
			if (given.includes('/') && !given.startsWith('Etc/'))
				expect(countryOf.get(given), `${zone}, given as ${given}`).toBe(country);
		}
	});

	it('takes the country of the language when the zone is hidden, else France', () => {
		expect(view('UTC', 'fr-BE').country).toBe('BE');
		expect(view('UTC', 'en-US').country).toBe('FR');
		expect(view('Etc/UTC', 'fr').country).toBe('FR');
		expect(view('Nowhere/Unknown', 'fr').country).toBe('FR');
		expect(nearView(undefined, undefined)?.country).toBe('FR');
	});

	it('gives every zone of the world a box that can be framed', () => {
		for (const zone of Object.values(zones.countries).join(' ').split(' ')) {
			const [w, s, e, n] = view(zone, 'xx').box;
			expect(e, zone).toBeGreaterThan(w);
			expect(n, zone).toBeGreaterThan(s);
		}
	});

	it('reads the browser', () => expect(visitorSays().zone).toBeTruthy());
});
