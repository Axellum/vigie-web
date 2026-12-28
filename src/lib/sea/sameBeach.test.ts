import { describe, expect, it } from 'vitest';
import { sameBeach, sameBeachName } from './sameBeach';

describe('whether two lists speak of one beach', () => {
	it('by its name, whatever the articles, the word for a beach and the place after it', () => {
		for (const [a, b] of [
			['les Cavaliers', 'Plage des Cavaliers'],
			["Grand'Plage", 'la Grande Plage'],
			['Plage Sud', "Plage Sud d'Hossegor"],
			['Plage du Port-Vieux', 'Port Vieux'],
			['Plage', 'Plage des Bonnes']
		])
			expect(sameBeachName(a, b), `${a}, ${b}`).toBe(true);
		for (const [a, b] of [
			["l'Estacade", "Grand'Plage"],
			['Grande Plage', 'Plage des Bonnes'],
			['Plage Nord', 'Plage Sud']
		])
			expect(sameBeachName(a, b), `${a}, ${b}`).toBe(false);
	});

	it('near it under its name, or at nearly the same point under any', () => {
		const at = (name: string, m: number) => ({ name, lat: 43.6 + m / 111_200, lon: -1.45 });
		const spot = at('Plage Centrale', 0);
		expect(sameBeach(spot, at('la Centrale', 450))).toBe(true);
		expect(sameBeach(spot, at('la Centrale', 600))).toBe(false);
		expect(sameBeach(spot, at("l'Estacade", 100))).toBe(true);
		expect(sameBeach(spot, at("l'Estacade", 230))).toBe(false);
	});
});
