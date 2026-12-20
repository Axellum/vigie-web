-- The places and the zones of the accounts and of the app's devices are kept to 0.01° (about 1 km), never the person's own
-- position (Axel's decision of 2026-12-20). The rows written before are rounded here; the writes round them (roundKeptDeg,
-- savedPlaces.ts), and the checks below refuse a finer point. It can run again: a rounded row is left as it is.
update places
set lat = round(lat::numeric, 2)::float8, lon = round(lon::numeric, 2)::float8
where lat <> round(lat::numeric, 2)::float8 or lon <> round(lon::numeric, 2)::float8;

-- A circle moves with its centre: its surface is drawn again around the rounded centre (a radius of 1 km or more still holds
-- the point it had: the centre moves by 0.8 km at most). It is compared again without notifying, as a zone that moved is
-- (followPlace of savedPlaces.ts): what is in force at its new place is not news.
update zones
set lat = round(lat::numeric, 2)::float8,
	lon = round(lon::numeric, 2)::float8,
	geom = ST_Buffer(
		ST_SetSRID(ST_MakePoint(round(lon::numeric, 2)::float8, round(lat::numeric, 2)::float8), 4326)::geography,
		radius_km * 1000.0
	)::geography(Polygon, 4326),
	baseline_done = false
where kind = 'circle' and lat is not null and lon is not null
	and (lat <> round(lat::numeric, 2)::float8 or lon <> round(lon::numeric, 2)::float8);

-- A drawn zone: its corners on the same grid, when the zone stays a valid polygon (one smaller than the grid keeps its shape).
update zones
set geom = ST_SnapToGrid(geom::geometry, 0.01)::geography(Polygon, 4326),
	baseline_done = false
where kind = 'polygon' and geom is not null
	and not ST_Equals(geom::geometry, ST_SnapToGrid(geom::geometry, 0.01))
	and GeometryType(ST_SnapToGrid(geom::geometry, 0.01)) = 'POLYGON'
	and ST_IsValid(ST_SnapToGrid(geom::geometry, 0.01))
	and not ST_IsEmpty(ST_SnapToGrid(geom::geometry, 0.01));

alter table places drop constraint if exists places_point_1km;
alter table places add constraint places_point_1km
	check (lat = round(lat::numeric, 2)::float8 and lon = round(lon::numeric, 2)::float8);
alter table zones drop constraint if exists zones_point_1km;
alter table zones add constraint zones_point_1km
	check ((lat is null or lat = round(lat::numeric, 2)::float8) and (lon is null or lon = round(lon::numeric, 2)::float8));
