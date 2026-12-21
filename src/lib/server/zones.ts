// The zones of an account in the database. The surface of a circle or a polygon is a PostGIS geography, so
// that the alerts can later be matched to the zones in one query.
import { randomUUID } from 'node:crypto';
import { hasBox } from '#lib/geo.js';
import type { Profile } from '#lib/profiles.js';
import type { Level } from '#lib/types.js';
import {
	borderDeg,
	MAX_BORDER_DEG,
	MAX_ZONES,
	nearMeridian,
	polygonWkt,
	roundKeptDeg,
	type AlertKind,
	type ZoneInput
} from '#lib/zones.js';
import type { Sql } from './db';

/**
 * The most corners a drawn zone may have once kept as the cells of 0.01° it covers: they run every 0.01° along its border, about
 * 100 for each degree it runs across the grid, so this bounds both what the map of the zone loads (some 45 KB of GeoJSON) and
 * the surface (a box of about 10° by 10°).
 */
export const MAX_KEPT_CORNERS = 4_000;
/** How long keeping a drawing may take in the database before it is refused: a guard behind MAX_BORDER_DEG. */
const KEEP_TIMEOUT_MS = 5_000;

export interface Zone {
	id: string;
	name: string;
	kind: 'circle' | 'polygon' | 'country' | 'area';
	lat: number | null;
	lon: number | null;
	radiusKm: number | null;
	country: string | null;
	area: string | null;
	/** The corners of a polygon, [lon, lat], not closed: only for one zone (getZone) and the export, never in the list. */
	corners: [number, number][] | null;
	/** The surface of a drawn zone, in km² (null for the other kinds). */
	km2: number | null;
	minLevel: Level;
	kinds: AlertKind[];
	/** What "near me" shows first for the zone; it changes no alert. */
	profile: Profile | null;
	createdAt: number;
}

export class ZoneError extends Error {
	constructor(
		public code:
			'shape' | 'country' | 'polygon' | 'meridian' | 'extent' | 'corners' | 'slow' | 'full' | 'unknown'
	) {
		super(code);
	}
}

type Row = {
	id: string;
	name: string;
	kind: Zone['kind'];
	lat: number | null;
	lon: number | null;
	radius_km: number | null;
	country: string | null;
	area: string | null;
	shape: string | null;
	km2: number | null;
	min_level: Level;
	kinds: AlertKind[];
	profile: Profile | null;
	created_at: Date;
};

function fromRow(r: Row): Zone {
	let corners: [number, number][] | null = null;
	if (r.kind === 'polygon' && r.shape) {
		const ring = (JSON.parse(r.shape) as { coordinates: [number, number][][] }).coordinates[0];
		corners = ring.slice(0, -1);
	}
	return {
		id: r.id,
		name: r.name,
		kind: r.kind,
		lat: r.lat,
		lon: r.lon,
		radiusKm: r.radius_km,
		country: r.country,
		area: r.area,
		corners,
		km2: r.km2 === null ? null : Number(r.km2),
		minLevel: r.min_level,
		kinds: r.kinds,
		profile: r.profile,
		createdAt: Math.floor(r.created_at.getTime() / 1000)
	};
}

/**
 * The zones of an account, for its pages and the app. A drawn zone comes with its surface but not its corners: kept as the cells
 * of 0.01° it covers, it may have thousands of them, which only a map of that zone needs (getZone). `corners: true` for the
 * export of the account, which holds everything.
 */
export async function listZones(
	sql: Sql,
	userId: string,
	{ corners = false }: { corners?: boolean } = {}
): Promise<Zone[]> {
	const rows = await sql<Row[]>`
		select id, name, kind, lat, lon, radius_km, country, area, min_level, kinds, profile, created_at,
			case when ${corners}::boolean and kind = 'polygon' then ST_AsGeoJSON(geom, 3) end as shape,
			case when kind = 'polygon' then ST_Area(geom) / 1e6 end as km2
		from zones where user_id = ${userId} order by created_at`;
	return rows.map(fromRow);
}

/**
 * One zone for its page. `box` [west, south, east, north] frames a drawn zone kept with more than MAX_KEPT_CORNERS corners,
 * which only a zone kept before that bound can have: its page shows its surface, not its corners.
 */
export type ZoneOnPage = Zone & { box: [number, number, number, number] | null };

/** One zone of an account, with the corners of a drawn zone, for its map; null if the account has no such zone. */
export async function getZone(sql: Sql, userId: string, zoneId: string): Promise<ZoneOnPage | null> {
	if (!/^[0-9a-f-]{36}$/.test(zoneId)) return null;
	const [row] = await sql<(Row & { many: boolean | null; box: string | null })[]>`
		select id, name, kind, lat, lon, radius_km, country, area, min_level, kinds, profile, created_at, many,
			case when not many then ST_AsGeoJSON(geom, 3) end as shape,
			case when many then concat_ws(' ', ST_XMin(geom::geometry), ST_YMin(geom::geometry), ST_XMax(geom::geometry),
				ST_YMax(geom::geometry)) end as box,
			case when kind = 'polygon' then ST_Area(geom) / 1e6 end as km2
		from (
			select *, case when kind = 'polygon' then ST_NPoints(geom::geometry) > ${MAX_KEPT_CORNERS} end as many
			from zones where id = ${zoneId} and user_id = ${userId}
		) z`;
	if (!row) return null;
	const box = row.box ? (row.box.split(' ').map(Number) as [number, number, number, number]) : null;
	return { ...fromRow(row), box };
}

export async function addZone(sql: Sql, userId: string, input: ZoneInput): Promise<string> {
	const id = randomUUID();
	// The centre is kept to about 1 km (roundKeptDeg), a drawn zone as the cells of 0.01° it covers (kept_cover), as migration 022
	// keeps those of before.
	const zone: ZoneInput =
		input.kind === 'circle'
			? { ...input, lat: roundKeptDeg(input.lat), lon: roundKeptDeg(input.lon) }
			: input;
	if ((zone.kind === 'country' || zone.kind === 'area') && !hasBox(zone.country))
		throw new ZoneError('country');
	if (zone.kind === 'polygon') {
		// What costs little first. Keeping a drawing costs its border in cells of 0.01°, not its surface: its border must not run
		// further than MAX_BORDER_DEG across the grid, as drawn (borderDeg, here) and as kept_cover takes it, with its sides
		// also read as great circles (in the database: a long east-west side bows toward the pole, 1° of latitude for 30° at
		// 46°N). Then the shape must be one. The drawing as kept is checked again below.
		if (nearMeridian(zone.corners)) throw new ZoneError('meridian');
		if (borderDeg(zone.corners) > MAX_BORDER_DEG) throw new ZoneError('extent');
		const [check] = await sql<{ valid: boolean; border: number | null }[]>`
			select ST_IsValid(g) as valid,
				case when ST_IsValid(g) then (
					select sum(abs(ST_X(ST_EndPoint(s.geom)) - ST_X(ST_StartPoint(s.geom)))
						+ abs(ST_Y(ST_EndPoint(s.geom)) - ST_Y(ST_StartPoint(s.geom))))
					from ST_DumpSegments(ST_Boundary(
						ST_Union(g, ST_Buffer(ST_Segmentize(g::geography, 5000)::geometry, -0.0001)))) s
				) end as border
			from (select ST_GeomFromText(${polygonWkt(zone.corners)}, 4326) as g) drawn`;
		if (!check?.valid) throw new ZoneError('polygon');
		if (Number(check.border) > MAX_BORDER_DEG) throw new ZoneError('extent');
	}
	try {
		await insertZone(sql, id, userId, zone);
	} catch (e) {
		// Keeping the drawing ran out of time (57014), or found no cover of one piece (kept_cover's own exception): a drawing
		// too large to keep, refused as one, never an error of the server. Another zone out of time: the server was slow.
		const pg = e as { code?: string; message?: string };
		if (pg.code === '57014') throw new ZoneError(zone.kind === 'polygon' ? 'extent' : 'slow');
		if (pg.code === 'P0001' && pg.message?.startsWith('kept_cover:')) throw new ZoneError('extent');
		throw e;
	}
	return id;
}

async function insertZone(sql: Sql, id: string, userId: string, zone: ZoneInput): Promise<void> {
	await sql.begin(async (tx) => {
		await tx.unsafe(`set local statement_timeout = ${KEEP_TIMEOUT_MS}`);
		const [{ n }] = await tx.unsafe<{ n: number }[]>(
			'select count(*)::int as n from zones where user_id = $1',
			[userId]
		);
		if (n >= MAX_ZONES) throw new ZoneError('full');
		const common = [id, userId, zone.name, zone.kind, zone.minLevel, zone.kinds, zone.profile];
		switch (zone.kind) {
			case 'circle':
				await tx.unsafe(
					`insert into zones (id, user_id, name, kind, min_level, kinds, profile, lat, lon, radius_km, geom)
					values ($1, $2, $3, $4, $5, $6, $7, $8::float8, $9::float8, $10::int,
						ST_Buffer(ST_SetSRID(ST_MakePoint($9::float8, $8::float8), 4326)::geography, $10::int * 1000.0)::geography(Polygon, 4326))`,
					[...common, zone.lat, zone.lon, zone.radiusKm]
				);
				break;
			case 'polygon': {
				// Kept once (kept_cover, the same function as migration 022): it must exist (none across the 180th meridian or
				// within 0.01° of it) and have no more corners than the site serves to the map of a zone.
				const [kept] = await tx.unsafe<{ hex: string | null; corners: number | null }[]>(
					`select ST_AsHEXEWKB(k) as hex, ST_NPoints(k) as corners
					from (select kept_cover(ST_GeomFromText($1, 4326)) as k) kept`,
					[polygonWkt(zone.corners)]
				);
				if (!kept?.hex) throw new ZoneError('meridian');
				if (Number(kept.corners) > MAX_KEPT_CORNERS) throw new ZoneError('corners');
				await tx.unsafe(
					`insert into zones (id, user_id, name, kind, min_level, kinds, profile, geom)
					values ($1, $2, $3, $4, $5, $6, $7, $8::geometry::geography(Polygon, 4326))`,
					[...common, kept.hex]
				);
				break;
			}
			case 'country':
				await tx.unsafe(
					'insert into zones (id, user_id, name, kind, min_level, kinds, profile, country) values ($1, $2, $3, $4, $5, $6, $7, $8)',
					[...common, zone.country]
				);
				break;
			case 'area':
				await tx.unsafe(
					'insert into zones (id, user_id, name, kind, min_level, kinds, profile, country, area) values ($1, $2, $3, $4, $5, $6, $7, $8, $9)',
					[...common, zone.country, zone.area]
				);
				break;
		}
	});
}

export async function removeZone(sql: Sql, userId: string, zoneId: string): Promise<void> {
	if (!/^[0-9a-f-]{36}$/.test(zoneId)) throw new ZoneError('unknown');
	const removed = await sql`delete from zones where id = ${zoneId} and user_id = ${userId} returning id`;
	if (removed.length === 0) throw new ZoneError('unknown');
}

/** The profile of a zone of this account; the zone's alerts do not change. */
export async function setZoneProfile(
	sql: Sql,
	userId: string,
	zoneId: string,
	profile: Profile | null
): Promise<void> {
	if (!/^[0-9a-f-]{36}$/.test(zoneId)) throw new ZoneError('unknown');
	const updated = await sql`
		update zones set profile = ${profile} where id = ${zoneId} and user_id = ${userId} returning id`;
	if (updated.length === 0) throw new ZoneError('unknown');
}
