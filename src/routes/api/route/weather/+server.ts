import { json } from '@sveltejs/kit';
import { creditLines } from '#lib/credits.js';
import { coveredInView, type Box } from '#lib/geo.js';
import { HAIL_SMALL_KG_M2, type GustHailPlace } from '#lib/gustHail.js';
import { countryAt, warningsAt, type Borders } from '#lib/near.js';
import { rank } from '#lib/levels.js';
import type { RainSoonPlace } from '#lib/rainSoon.js';
import {
	cellKey001,
	cellKey005,
	classifySampleRisk,
	colorRouteSegments,
	isHailUnread,
	lookupGustHailStep,
	lookupHourlyStep,
	lookupRainSoonMmH,
	parseCellKey,
	ROUTE_DISCLAIMER,
	ROUTE_MAX_ELEVATION_POINTS,
	ROUTE_MAX_SAMPLES,
	selectReliefCorrectionSamples,
	type RouteProfile,
	type RouteSample,
	type RouteWeatherSample
} from '#lib/route.js';
import type { TownWeather } from '#lib/townWeather.js';
import type { WarningsData, WarningSummary } from '#lib/types.js';
import { WARNINGS_SOURCE_MAX_AGE_S, warningsRead } from '#lib/warningsRead.js';
import {
	getRouteElevationPoint,
	getRouteGustHailSoon,
	getRoutePoints,
	getRouteRainSoon,
	getServed,
	getWarnings
} from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

const NO_STORE = { 'cache-control': 'private, no-store', 'x-robots-tag': 'noindex, nofollow' };
const PROFILES = new Set<RouteProfile>(['car', 'bike', 'foot']);

function parseSamples(raw: unknown): RouteSample[] | null {
	if (!Array.isArray(raw) || raw.length < 2 || raw.length > ROUTE_MAX_SAMPLES) return null;
	const out: RouteSample[] = [];
	for (let i = 0; i < raw.length; i++) {
		const item = raw[i];
		if (!item || typeof item !== 'object') return null;
		const o = item as Record<string, unknown>;
		const lat = Number(o.lat);
		const lon = Number(o.lon);
		const offsetS = Number(o.offsetS);
		const distM = o.distM === undefined ? 0 : Number(o.distM);
		const eleM = o.eleM === null || o.eleM === undefined ? null : Number(o.eleM);
		if (
			!Number.isFinite(lat) ||
			!Number.isFinite(lon) ||
			lat < -90 ||
			lat > 90 ||
			lon < -180 ||
			lon > 180 ||
			!Number.isFinite(offsetS) ||
			offsetS < 0 ||
			!Number.isFinite(distM) ||
			distM < 0 ||
			(eleM !== null && !Number.isFinite(eleM))
		) {
			return null;
		}
		out.push({
			index: i,
			lat,
			lon,
			eleM,
			distM,
			offsetS: Math.round(offsetS),
			cell005: cellKey005(lat, lon),
			cell001: cellKey001(lat, lon)
		});
	}
	return out;
}

function routeBoundingBox(samples: readonly RouteSample[]): Box {
	let w = Infinity;
	let s = Infinity;
	let e = -Infinity;
	let n = -Infinity;
	for (const p of samples) {
		w = Math.min(w, p.lon);
		e = Math.max(e, p.lon);
		s = Math.min(s, p.lat);
		n = Math.max(n, p.lat);
	}
	return [w, s, e, n];
}

/** The countries the points of the route are in (the box of a route holds neighbours it does not cross). */
async function countriesOf(samples: readonly RouteSample[]): Promise<Set<string>> {
	const borders = (await import('#lib/data/borders.json')).default as unknown as Borders;
	return new Set(samples.flatMap((s) => countryAt(borders, s) ?? []));
}

function warningActiveAt(w: WarningSummary, t: number): boolean {
	const onset = w.onset ?? -Infinity;
	const ends = w.ends ?? w.expires ?? Infinity;
	return onset <= t && t <= ends;
}

export const POST: RequestHandler = async ({ request, getClientAddress }) => {
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	if (!body || typeof body !== 'object') {
		return json({ error: 'bad_request' }, { status: 400, headers: NO_STORE });
	}
	const samples = parseSamples(body.samples);
	const departureUtc = Number(body.departureUtc);
	const profile = body.profile as RouteProfile;
	if (!samples || !Number.isFinite(departureUtc) || !PROFILES.has(profile)) {
		return json({ error: 'bad_request' }, { status: 400, headers: NO_STORE });
	}

	const nowS = Math.floor(Date.now() / 1000);
	const maxOffsetS = Math.max(...samples.map((s) => s.offsetS));
	const maxPassageUtc = departureUtc + maxOffsetS;
	const hoursNeeded = Math.max(1, Math.min(72, Math.ceil((maxPassageUtc - nowS) / 3600) + 1));
	const daysNeeded = Math.max(1, Math.min(4, Math.ceil(hoursNeeded / 24)));

	const cells005 = samples.map((s) => parseCellKey(s.cell005));
	const rainSoonTargets = samples
		.filter((s) => {
			const t = departureUtc + s.offsetS;
			return t >= nowS - 300 && t <= nowS + 3600;
		})
		.map((s) => parseCellKey(s.cell001));
	const gustHailTargets = samples
		.filter((s) => {
			const t = departureUtc + s.offsetS;
			return t >= nowS - 900 && t <= nowS + 6 * 3600;
		})
		.map((s) => parseCellKey(s.cell005));

	// False as soon as a country of the route could not be read: an empty list is then no all-clear.
	let allWarningsRead = true;
	const box = routeBoundingBox(samples);
	const asker = getClientAddress();

	const [pointsRes, rainRes, gustRes, warningsList] = await Promise.all([
		getRoutePoints(cells005, hoursNeeded, daysNeeded, maxPassageUtc, asker),
		rainSoonTargets.length
			? getRouteRainSoon(rainSoonTargets).catch(() => ({
					places: new Map<string, RainSoonPlace>(),
					attribution: null,
					generatedUtc: null
				}))
			: Promise.resolve({
					places: new Map<string, RainSoonPlace>(),
					attribution: null,
					generatedUtc: null
				}),
		gustHailTargets.length
			? getRouteGustHailSoon(gustHailTargets)
			: Promise.resolve({
					places: new Map<string, GustHailPlace>(),
					attribution: null,
					generatedUtc: null,
					hailSmallKgM2: null
				}),
		(async (): Promise<WarningsData[]> => {
			try {
				const served = (await getServed()).value.map((c) => c.country);
				const ccs = coveredInView(box, served);
				const loaded = await Promise.all(ccs.map((cc) => getWarnings(cc).catch(() => null)));
				allWarningsRead =
					ccs.length > 0 &&
					loaded.every((res) => {
						if (res == null) return false;
						const { data } = res.value;
						const sinceS = data.generated == null ? 0 : Math.max(0, nowS - data.generated);
						return sinceS <= WARNINGS_SOURCE_MAX_AGE_S && warningsRead(data.coverage, sinceS);
					});
				const lists = loaded.flatMap((res) => (res ? [res.value.data] : []));
				// An orange or red warning without an area may stand on the route: nobody can tell.
				const unplaced = lists.filter((data) =>
					data.warnings.some(
						(w) =>
							rank(w.level) >= rank('ORANGE') &&
							(!w.shape || !data.shapes[w.shape]) &&
							(w.onset ?? -Infinity) <= maxPassageUtc &&
							(w.ends ?? w.expires ?? Infinity) >= departureUtc
					)
				);
				if (allWarningsRead && unplaced.length) {
					const crossed = await countriesOf(samples);
					allWarningsRead = !unplaced.some((data) => crossed.has(data.cc));
				}
				return lists;
			} catch {
				allWarningsRead = false;
				return [];
			}
		})()
	]);

	// Selective relief elevation correction (<= 5 points where |eleM - ref| >= 250 m, quantized to 50 m).
	let reliefTargets = selectReliefCorrectionSamples(samples, new Map());
	if (Array.isArray(body.elevationSamples)) {
		const requested = new Set(
			body.elevationSamples.map(Number).filter((n) => Number.isInteger(n) && n >= 0 && n < samples.length)
		);
		if (requested.size > 0) {
			reliefTargets = selectReliefCorrectionSamples(samples, new Map(), samples.length)
				.filter((target) => requested.has(target.index))
				.slice(0, ROUTE_MAX_ELEVATION_POINTS);
		}
	}

	const elePointByIndex = new Map<
		number,
		{
			quantizedEleM: number;
			hourly: TownWeather['hourly'] | null;
			currentTempC: number | null;
			attribution: string | null;
		}
	>();
	if (reliefTargets.length > 0) {
		const eleResults = await Promise.allSettled(
			reliefTargets.map((target) =>
				getRouteElevationPoint(target.lat, target.lon, target.quantizedEleM, asker)
			)
		);
		reliefTargets.forEach((target, idx) => {
			const res = eleResults[idx];
			if (res.status === 'fulfilled') {
				elePointByIndex.set(target.index, {
					quantizedEleM: target.quantizedEleM,
					hourly: res.value.value.hourly ?? null,
					currentTempC: res.value.value.current?.tempC ?? null,
					attribution: res.value.value.attribution ?? null
				});
			}
		});
	}

	const hailSmallKgM2 = gustRes.hailSmallKgM2 ?? HAIL_SMALL_KG_M2;
	const intersectedWarnings = new Map<string, WarningSummary>();
	const weatherSamples: RouteWeatherSample[] = samples.map((s) => {
		const t = departureUtc + s.offsetS;
		const town = pointsRes.points.get(s.cell005) ?? null;
		const rainPlace = rainRes.places.get(s.cell001) ?? null;
		const gustPlace = gustRes.places.get(s.cell005) ?? null;

		const hourly = lookupHourlyStep(town?.hourly, t);
		const rain5m = lookupRainSoonMmH(rainPlace, t);
		const gh15m = lookupGustHailStep(gustPlace, t);

		let rainMmH: number | null = null;
		let rainSource: RouteWeatherSample['rainSource'] = 'none';
		if (rain5m) {
			rainMmH = rain5m.mmH;
			rainSource = rain5m.source;
		} else if (gh15m && gh15m.rainMmH !== null) {
			rainMmH = gh15m.rainMmH;
			rainSource = 'arome_pi';
		} else if (hourly && hourly.precipMm !== null) {
			rainMmH = hourly.precipMm;
			rainSource = 'hourly';
		}

		let gustKmh: number | null = null;
		let gustSource: RouteWeatherSample['gustSource'] = 'none';
		let hailKgM2: number | null = null;
		if (gh15m) {
			gustKmh = gh15m.gustKmh;
			gustSource = 'arome_pi';
			hailKgM2 = gh15m.hailKgM2;
		} else if (hourly && hourly.windGustKmh !== null) {
			gustKmh = hourly.windGustKmh;
			gustSource = 'hourly';
		}

		let tempC: number | null = hourly?.tempC ?? null;
		let elevationCorrectedM: number | null = null;
		const eleOverride = elePointByIndex.get(s.index);
		if (eleOverride) {
			elevationCorrectedM = eleOverride.quantizedEleM;
			const eleHourly = lookupHourlyStep(eleOverride.hourly, t);
			if (eleHourly?.tempC !== null && eleHourly?.tempC !== undefined) {
				tempC = eleHourly.tempC;
			} else if (Math.abs(t - nowS) <= 1800 && eleOverride.currentTempC !== null) {
				tempC = eleOverride.currentTempC;
			}
		}

		const sampleWarnings: WarningSummary[] = [];
		const seenWarnIds = new Set<string>();
		for (const data of warningsList) {
			for (const hit of warningsAt(data, s).here) {
				if (!warningActiveAt(hit.warning, t)) continue;
				const key = `${hit.warning.cc}:${hit.warning.id}`;
				if (seenWarnIds.has(key)) continue;
				seenWarnIds.add(key);
				sampleWarnings.push(hit.warning);
				intersectedWarnings.set(key, hit.warning);
			}
		}

		const precipProbPct = hourly?.precipProbPct ?? null;
		const risk = classifySampleRisk(
			{
				rainMmH,
				precipProbPct,
				gustKmh,
				hailKgM2,
				hailUnread: isHailUnread(gustPlace, t),
				warnings: sampleWarnings,
				rainSource,
				gustSource
			},
			profile,
			hailSmallKgM2
		);

		return {
			index: s.index,
			t,
			tempC,
			rainMmH,
			rainSource,
			precipProbPct,
			gustKmh,
			gustSource,
			hailKgM2,
			elevationCorrectedM,
			warnings: sampleWarnings,
			risk
		};
	});

	const segments = colorRouteSegments(weatherSamples);

	const rawCredits: (string | null | undefined)[] = [
		pointsRes.attribution,
		rainRes.attribution,
		gustRes.attribution
	];
	for (const ele of elePointByIndex.values()) rawCredits.push(ele.attribution);
	for (const data of warningsList) rawCredits.push(...data.attributions);

	// Compact in-memory series keyed by grid cell so the client can evaluate 30-min departure slots with 0 extra calls.
	const pointsByCell: Record<string, TownWeather> = {};
	for (const [k, v] of pointsRes.points) {
		if (v) pointsByCell[k] = v;
	}
	const rainSoonByCell: Record<string, RainSoonPlace> = {};
	for (const [k, v] of rainRes.places) rainSoonByCell[k] = v;
	const gustHailByCell: Record<string, GustHailPlace> = {};
	for (const [k, v] of gustRes.places) gustHailByCell[k] = v;

	return json(
		{
			samples: weatherSamples,
			segments,
			warnings: [...intersectedWarnings.values()],
			warningsRead: allWarningsRead,
			cellSeries: {
				points: pointsByCell,
				rainSoon: rainSoonByCell,
				gustHailSoon: gustHailByCell
			},
			hailSmallKgM2,
			attributions: creditLines(rawCredits),
			disclaimer: ROUTE_DISCLAIMER,
			paused: pointsRes.paused
		},
		{ headers: NO_STORE }
	);
};
