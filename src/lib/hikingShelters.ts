// Pure client/server parser and GeoJSON builders for the offline French mountain shelters catalogue
// served by vigie-api (`GET /v1/hiking/shelters/map`, Licence Ouverte 2.0, ADR 0110).
// Zero DOM dependencies, zero network calls, strict null preservation.
import type { Feature, FeatureCollection, LineString, Point } from 'geojson';
import type { Box } from './geo';
import type { HikingShelterPoint, NearestShelterResult } from './routeHiking';

export interface HikingSheltersData {
	status: 'ok' | 'unavailable';
	count: number;
	ignBdtopoReadUtc: string | null;
	ignRgeAltiReadUtc: string | null;
	shelters: HikingShelterPoint[];
	licence: string | null;
	attribution: string | null;
	note: string | null;
}

export function unavailableHikingShelters(): HikingSheltersData {
	return {
		status: 'unavailable',
		count: 0,
		ignBdtopoReadUtc: null,
		ignRgeAltiReadUtc: null,
		shelters: [],
		licence: null,
		attribution: null,
		note: null
	};
}

function strOrNull(v: unknown): string | null {
	return typeof v === 'string' && v.trim() !== '' ? v : null;
}

function numOrNull(v: unknown): number | null {
	return typeof v === 'number' && Number.isFinite(v) ? v : null;
}

/**
 * Parses the compact positional-array response of `GET /v1/hiking/shelters/map`.
 * Expected fields: `id`, `name`, `kind`, `detail`, `lat`, `lon`, `elevation_m`, `country`.
 */
export function hikingSheltersFromApi(raw: unknown): HikingSheltersData {
	if (!raw || typeof raw !== 'object') return unavailableHikingShelters();
	const body = raw as Record<string, unknown>;
	if (body.status !== 'ok' || !Array.isArray(body.fields) || !Array.isArray(body.shelters)) {
		return unavailableHikingShelters();
	}
	const fields = body.fields.map((f) => String(f));
	const idxId = fields.indexOf('id');
	const idxName = fields.indexOf('name');
	const idxKind = fields.indexOf('kind');
	const idxDetail = fields.indexOf('detail');
	const idxLat = fields.indexOf('lat');
	const idxLon = fields.indexOf('lon');
	const idxEle = fields.indexOf('elevation_m');
	if (idxId < 0 || idxKind < 0 || idxLat < 0 || idxLon < 0) return unavailableHikingShelters();

	const shelters: HikingShelterPoint[] = [];
	for (const row of body.shelters) {
		if (!Array.isArray(row)) continue;
		const id = strOrNull(row[idxId]);
		const kind = row[idxKind];
		const lat = numOrNull(row[idxLat]);
		const lon = numOrNull(row[idxLon]);
		if (
			!id ||
			(kind !== 'refuge' && kind !== 'shelter') ||
			lat === null ||
			lon === null ||
			lat < -90 ||
			lat > 90 ||
			lon < -180 ||
			lon > 180
		) {
			continue;
		}
		const name = idxName >= 0 ? strOrNull(row[idxName]) : null;
		const detail = idxDetail >= 0 ? strOrNull(row[idxDetail]) : null;
		const eleRaw = idxEle >= 0 ? numOrNull(row[idxEle]) : null;
		const elevationM = eleRaw !== null ? Math.round(eleRaw) : null;
		shelters.push({ id, name, kind, detail, lat, lon, elevationM });
	}

	return {
		status: 'ok',
		count: shelters.length,
		ignBdtopoReadUtc: strOrNull(body.ign_bdtopo_read_utc),
		ignRgeAltiReadUtc: strOrNull(body.ign_rge_alti_read_utc),
		shelters,
		licence: strOrNull(body.licence),
		attribution: strOrNull(body.attribution),
		note: strOrNull(body.note)
	};
}

/** Filters shelters around a bounding box `[west, south, east, north]` with degree padding. */
export function filterSheltersNearBox(
	shelters: readonly HikingShelterPoint[],
	box: Box,
	padDeg = 0.14,
	maxCount = 60
): HikingShelterPoint[] {
	const [w, s, e, n] = box;
	const minLon = w - padDeg;
	const maxLon = e + padDeg;
	const minLat = s - padDeg;
	const maxLat = n + padDeg;
	const out: HikingShelterPoint[] = [];
	for (const sh of shelters) {
		if (sh.lon >= minLon && sh.lon <= maxLon && sh.lat >= minLat && sh.lat <= maxLat) {
			out.push(sh);
			if (out.length >= maxCount) break;
		}
	}
	return out;
}

/** GeoJSON points for mountain refuges and shelters around a hiking route. */
export function buildRouteSheltersGeoJson(
	shelters: readonly HikingShelterPoint[],
	nearestId: string | null
): FeatureCollection<Point> {
	const features: Feature<Point>[] = shelters.map((sh) => ({
		type: 'Feature',
		geometry: { type: 'Point', coordinates: [sh.lon, sh.lat] },
		properties: {
			id: sh.id,
			name: sh.name ?? '',
			kind: sh.kind,
			elevationM: sh.elevationM,
			nearest: nearestId !== null && sh.id === nearestId
		}
	}));
	return { type: 'FeatureCollection', features };
}

/** GeoJSON dashed indicative bailout line from an active route sample to the nearest refuge/shelter. */
export function buildBailoutLineGeoJson(
	from: { lat: number; lon: number } | null,
	nearest: NearestShelterResult | null
): FeatureCollection<LineString> {
	if (!from || !nearest) return { type: 'FeatureCollection', features: [] };
	return {
		type: 'FeatureCollection',
		features: [
			{
				type: 'Feature',
				geometry: {
					type: 'LineString',
					coordinates: [
						[from.lon, from.lat],
						[nearest.lon, nearest.lat]
					]
				},
				properties: { indicative: true, id: nearest.id }
			}
		]
	};
}
