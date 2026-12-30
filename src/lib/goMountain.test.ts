import { describe, expect, it } from 'vitest';
import { avalanchesFromApi } from './avalanches';
import { dangersOf } from './goMountain';
import { bulletinOfArea } from './mountain';

const VALID = { valid_from: '2027-01-13T15:00:00Z', valid_until: '2027-01-14T17:00:00Z' };
const HELD = { from: Date.parse(VALID.valid_from) / 1000, until: Date.parse(VALID.valid_until) / 1000 };
const answer = (service: string, level: number | null, region: string, cellRegions: unknown[] = []) => ({
	status: level === null ? 'confirmed_none' : 'active',
	covered_by: service,
	region_name: region,
	max_danger_level: level,
	bulletins: level === null ? [] : [{ bulletin_id: region, max_danger_level: level, ...VALID }],
	cell_regions: cellRegions
});
const massif = (code: number, name: string, level: number | null) => ({
	...answer('meteofrance_bra', level, name),
	region_id: `FR-BRA-${code}`
});
const told = (raw: unknown, area: { massifCode: number | null; massifName: string | null }) =>
	dangersOf(bulletinOfArea(avalanchesFromApi(raw)!, area), area.massifCode);

describe('the danger of a ski area of France', () => {
	const chablais = { massifCode: 1, massifName: 'Chablais' };
	it('is that of its massif', () => {
		expect(told(answer('meteofrance_bra', 2, 'Chablais'), chablais)).toEqual([{ level: 2, ...HELD }]);
		expect(told(answer('meteofrance_bra', null, 'Chablais'), chablais)).toBe('none');
	});
	it('is that of its massif beside the border, where the cell has the bulletin of Switzerland first', () => {
		for (const swiss of [null, 2])
			expect(told(answer('slf_avalanche', swiss, 'Vouvry', [massif(1, 'Chablais', 3)]), chablais)).toEqual([
				{ level: 3, ...HELD }
			]);
	});
	it('is never that of Switzerland: not read when that of its massif is missing', () => {
		expect(told(answer('slf_avalanche', 2, 'Vouvry'), chablais)).toBe('unread');
		expect(told(answer('slf_avalanche', null, 'Vouvry'), chablais)).toBe('unread');
	});
	it('is not covered in the Jura, whatever Switzerland says beside it', () => {
		expect(told(answer('slf_avalanche', 2, 'Saint-Cergue'), { massifCode: null, massifName: null })).toBe(
			'none'
		);
	});
	it('is not that of another massif', () => {
		expect(told(answer('meteofrance_bra', 1, 'Aravis'), chablais)).toBe('unread');
	});
});
