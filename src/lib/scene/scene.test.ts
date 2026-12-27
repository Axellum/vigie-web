import { readFileSync, readdirSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import { sunElevation } from '../timeLoupe';
import { MOUNTAIN, SKY, between, coloursAt, momentOf, moonAt, sunAt, weatherOf, type Moment } from './light';
import { HEIGHT, colourShape, readMountain, shapeOf, type Lighting, type Mountain } from './relief';
import { runShows } from './runs';
import { SCENES, sceneOf, snowDrawn, subjectOf, type SnowLine } from './scenes';

const DATA = new URL('./data/', import.meta.url);
const mountain = (file: string): Mountain => {
	const raw = gunzipSync(readFileSync(new URL(`${file}.bin`, DATA)));
	return readMountain(raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength) as ArrayBuffer);
};
const CLUSAZ = { lat: 45.904, lon: 6.424 };
const at = (iso: string) => Date.parse(iso) / 1000;

describe('the light', () => {
	it('puts the sun where the rest of the site does', () => {
		for (const day of ['2026-12-21', '2026-03-20', '2026-06-21'])
			for (let h = 0; h < 24; h += 3) {
				const t = at(`${day}T00:00:00Z`) + h * 3600;
				expect(
					Math.abs(sunAt(CLUSAZ.lat, CLUSAZ.lon, t).height - sunElevation(CLUSAZ.lat, CLUSAZ.lon, t))
				).toBeLessThan(0.6);
			}
		// South at noon, in the west in the evening.
		expect(sunAt(CLUSAZ.lat, CLUSAZ.lon, at('2026-12-21T11:32:00Z')).azimuth).toBeCloseTo(180, -1);
		expect(sunAt(CLUSAZ.lat, CLUSAZ.lon, at('2026-06-21T19:00:00Z')).azimuth).toBeGreaterThan(290);
	});

	it('puts the moon where the place sees it', () => {
		// The highest full moon of winter and the lowest of summer: 90° less the latitude, the tilt of the Earth and the 5° of the moon.
		const highest = (iso: string) => {
			let best = { azimuth: 0, height: -90 };
			for (let i = 0; i < 144; i++) {
				const p = moonAt(CLUSAZ.lat, CLUSAZ.lon, at(iso) + i * 600);
				if (p.height > best.height) best = p;
			}
			return best;
		};
		const winter = highest('2026-12-23T12:00:00Z');
		expect(winter.azimuth).toBeCloseTo(180, -1);
		expect(winter.height).toBeGreaterThan(90 - CLUSAZ.lat + 23.4 + 2);
		expect(winter.height).toBeLessThan(90 - CLUSAZ.lat + 23.4 + 5.2);
		expect(moonAt(CLUSAZ.lat, CLUSAZ.lon, at('2026-12-31T02:30:00Z')).height).toBeCloseTo(20, 0);
	});

	it('knows day from night and from dusk', () => {
		const light = (iso: string) => momentOf(CLUSAZ, at(iso), 3600, weatherOf(null)).light;
		expect(light('2026-12-21T11:30:00Z')).toMatchObject({ day: 1, night: 0 });
		expect(light('2026-12-21T23:30:00Z')).toMatchObject({ day: 0, night: 1 });
		expect(light('2026-12-21T07:20:00Z').gold).toBeGreaterThan(0.7);
	});

	it('goes from an hour to another without a jump', () => {
		const a = momentOf(CLUSAZ, at('2026-12-21T11:30:00Z'), 3600, weatherOf({ code: 0, mm: 0, windKmh: 4 }));
		const b = momentOf(CLUSAZ, at('2026-12-21T12:30:00Z'), 3600, weatherOf({ code: 61, mm: 2, windKmh: 8 }));
		expect(between(CLUSAZ, a, b, 0)).toBe(a);
		expect(between(CLUSAZ, a, b, 1)).toBe(b);
		const half = between(CLUSAZ, a, b, 0.5);
		expect(half.weather).toMatchObject({ rain: 1, windKmh: 6 });
		expect(half.light.grey).toBeGreaterThan(a.light.grey);
		expect(half.light.grey).toBeLessThan(b.light.grey);
	});
});

describe('the weather of a scene', () => {
	const hour = (code: number | null, mm: number | null = 0) => ({ code, mm, windKmh: 10 });
	it('draws the sky of the icon', () => {
		expect(weatherOf(hour(0))).toMatchObject({ known: true, rain: 0, snow: 0, storm: false, fog: false });
		expect(weatherOf(hour(0)).cloud).toBeLessThan(weatherOf(hour(2)).cloud);
		expect(weatherOf(hour(2)).cloud).toBeLessThan(weatherOf(hour(3)).cloud);
		expect(weatherOf(hour(45))).toMatchObject({ fog: true, rain: 0 });
		expect(weatherOf(hour(63, 2.4))).toMatchObject({ rain: 2.4, snow: 0 });
		expect(weatherOf(hour(73, 1.5))).toMatchObject({ rain: 0, snow: 1.5 });
		expect(weatherOf(hour(95, 4))).toMatchObject({ storm: true, rain: 4 });
	});
	it('draws no rain for a figure its sky denies, and some for a sky without a figure', () => {
		expect(weatherOf(hour(1, 0.4)).rain).toBe(0);
		expect(weatherOf(hour(61, null)).rain).toBeGreaterThan(0);
	});
	it('says that it does not know', () => {
		expect(weatherOf(null).known).toBe(false);
		expect(weatherOf(hour(null, 3))).toMatchObject({ known: false, rain: 0, snow: 0 });
	});
});

describe('the scenes', () => {
	it('gives one to the areas that have one, and none to the others', () => {
		expect(sceneOf('ski-la-clusaz-74f9')?.file).toBe('la-clusaz');
		expect(sceneOf('ski-les-grands-montets-2b69')).toBeUndefined();
		const ids = SCENES.flatMap((s) => s.areas);
		expect(new Set(ids).size).toBe(ids.length);
		expect(subjectOf('fr', SCENES[0])).toBe('Le mont Blanc');
	});
	it('has one file per scene, and no other', () => {
		const files = readdirSync(DATA).filter((f) => f.endsWith('.bin'));
		expect(files.sort()).toEqual(SCENES.map((s) => `${s.file}.bin`).sort());
	});
	it.each(SCENES.map((s) => [s.file, s] as const))(
		'%s: its file is read, and its credit fits it',
		(file, s) => {
			const m = mountain(file);
			expect(m.planes.length).toBeGreaterThan(0);
			expect(m.highM).toBeGreaterThan(m.lowM + 300);
			// The runs are OpenStreetMap's: a page that shows some says so, one that shows none does not.
			expect(m.runs.length > 0).toBe(s.runs);
			for (const [metres, points] of m.runs) {
				expect(metres).toBeGreaterThan(0);
				expect(points.length).toBeGreaterThan(1);
			}
		}
	);
});

describe('the snow', () => {
	const area = {
		snowModelStatus: 'available',
		footM: 1031,
		topM: 2476,
		snowlineM: 1600,
		footDepthCm: 0,
		topDepthCm: 153
	} as const;
	it('starts at the altitude of the model, and nowhere when it is not known', () => {
		expect(snowDrawn(area)).toEqual({ fromM: 1600, atFoot: false, drawnFromM: 1600 });
		expect(snowDrawn({ ...area, snowlineM: null })).toBe('unknown');
		expect(snowDrawn({ ...area, snowlineM: null, topDepthCm: 0 })).toBe('none');
		expect(snowDrawn({ ...area, snowModelStatus: 'unavailable' })).toBe('unknown');
		expect(snowDrawn({ ...area, snowModelStatus: 'outside_coverage' })).toBe('uncovered');
	});
	it('goes on under the foot of the area, where the model was asked nothing', () => {
		// Gavarnie, whose village stands 450 m under its area: bare under 4 cm at the foot, white under a metre.
		const gavarnie = { ...area, footM: 1817, topM: 2095, snowlineM: 1817 };
		const thin = snowDrawn({ ...gavarnie, footDepthCm: 4, topDepthCm: 13 });
		expect(thin).toMatchObject({ fromM: 1817, atFoot: true });
		expect((thin as SnowLine).drawnFromM).toBeCloseTo(1737, 0);
		const deep = snowDrawn({ ...gavarnie, footDepthCm: 100, topDepthCm: 150 }) as SnowLine;
		expect(deep.drawnFromM).toBeLessThan(1365);
		// Never further than 600 m, whatever the depths say.
		for (const topDepthCm of [null, 90, 300])
			expect(
				(snowDrawn({ ...gavarnie, footDepthCm: 200, topDepthCm }) as SnowLine).drawnFromM
			).toBeGreaterThanOrEqual(1217);
	});
	it('takes the runs away with it', () => {
		expect(runShows(1500, 1100)).toBe(1);
		expect(runShows(1000, 1100)).toBe(0);
		expect(runShows(1150, 1100)).toBeGreaterThan(0);
		expect(runShows(1150, 1100)).toBeLessThan(1);
		expect(runShows(2400, null)).toBe(0);
	});

	it('whitens the mountain from there up, and leaves the sky clear', () => {
		const m = mountain('la-clusaz');
		const noon = momentOf(m, at('2026-12-21T11:30:00Z'), 3600, weatherOf({ code: 0, mm: 0, windKmh: 4 }));
		const light = (moment: Moment, snowFromM: number | null): Lighting => ({
			colours: coloursAt(MOUNTAIN, moment),
			lamp: { azimuth: moment.sun.azimuth, height: 25 },
			shade: 0.5,
			sunAboveM: 0,
			snowFromM,
			mist: 0.75,
			haze: 0.55
		});
		const width = 175,
			height = 100,
			shape = shapeOf(m, width, height);
		const blue = (snowFromM: number | null) => {
			const p = colourShape(m, shape, light(noon, snowFromM));
			expect(p.length).toBe(width * height * 4);
			// Nothing of the mountain at the top of the sky.
			expect(p.slice(0, width * 4).every((v, i) => i % 4 !== 3 || v === 0)).toBe(true);
			let sum = 0;
			for (let i = 0; i < p.length; i += 4) if (p[i + 3] > 200) sum += p[i + 2];
			return sum;
		};
		expect(blue(1000)).toBeGreaterThan(blue(1900) * 1.02);
		expect(blue(1900)).toBeGreaterThan(blue(null) * 1.02);
	});
});

describe('the colours', () => {
	it('darken at night', () => {
		const moment = (iso: string) =>
			momentOf(CLUSAZ, at(iso), 3600, weatherOf({ code: 0, mm: 0, windKmh: 4 }));
		const sum = (c: string) => [1, 3, 5].reduce((a, i) => a + parseInt(c.slice(i, i + 2), 16), 0);
		const day = coloursAt(SKY, moment('2026-12-21T11:30:00Z')),
			night = coloursAt(SKY, moment('2026-12-21T23:30:00Z'));
		expect(sum(night.top)).toBeLessThan(sum(day.top) / 3);
		expect(HEIGHT).toBe(400);
	});
});
