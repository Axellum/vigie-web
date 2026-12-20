-- The places and the zones of the accounts and of the app's devices are kept to 0.01° (about 1 km), never the person's own
-- position (Axel's decision of 2026-12-20). The rows written before are rounded here; the writes round them (roundKeptDeg,
-- savedPlaces.ts), and the checks below refuse a finer point. It can run again: a rounded row is left as it is.
update places
set lat = round(lat::numeric, 2)::float8, lon = round(lon::numeric, 2)::float8
where lat <> round(lat::numeric, 2)::float8 or lon <> round(lon::numeric, 2)::float8;

-- A circle moves with its centre: its surface is drawn again around the rounded centre (a radius of 1 km or more still holds
-- the point it had: the centre moves by 0.8 km at most). Only a circle that moves is compared again: what is in force at its
-- new place is taken as known, not notified, as for a zone moved by its owner (followPlace of savedPlaces.ts).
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

-- A drawn zone, by the rule of keptCorners (zones.ts): each corner moved out from the middle of the zone's box to the grid of
-- 0.01° (floored below the middle, ceiled above, rounded on it), repeated corners dropped; a shape this leaves with fewer than
-- three corners, or not a valid polygon, becomes the box of 0.01° around it. Only a zone whose shape changes is written and
-- compared again: one drawn on the grid already is left as it is.
with drawn as (
	select z.id, d.path[1] as n, ST_X(d.geom) as x, ST_Y(d.geom) as y
	from zones z, ST_DumpPoints(ST_ExteriorRing(z.geom::geometry)) d
	where z.kind = 'polygon' and z.geom is not null
),
box as (
	select id, min(x) as x0, max(x) as x1, min(y) as y0, max(y) as y1 from drawn group by id
),
moved as (
	select d.id,
		ST_RemoveRepeatedPoints(ST_MakeLine(ST_SetSRID(ST_MakePoint(
			(case when d.x < (b.x0 + b.x1) / 2 then floor(d.x::numeric * 100)
				when d.x > (b.x0 + b.x1) / 2 then ceil(d.x::numeric * 100)
				else round(d.x::numeric * 100) end / 100)::float8,
			(case when d.y < (b.y0 + b.y1) / 2 then floor(d.y::numeric * 100)
				when d.y > (b.y0 + b.y1) / 2 then ceil(d.y::numeric * 100)
				else round(d.y::numeric * 100) end / 100)::float8
		), 4326) order by d.n)) as ring
	from drawn d join box b using (id)
	group by d.id
),
shaped as (
	select id, case when ST_NPoints(ring) >= 4 then ST_MakePolygon(ring) end as p from moved
),
kept as (
	select b.id, z.geom::geometry as g,
		case when s.p is not null and ST_IsValid(s.p) then s.p
			else ST_MakeEnvelope(
				(floor(b.x0::numeric * 100) / 100)::float8, (floor(b.y0::numeric * 100) / 100)::float8,
				(ceil(b.x1::numeric * 100) / 100)::float8, (ceil(b.y1::numeric * 100) / 100)::float8, 4326)
		end as p
	from box b join shaped s using (id) join zones z on z.id = b.id
)
update zones z
set geom = k.p::geography(Polygon, 4326), baseline_done = false
from kept k
where z.id = k.id and not ST_OrderingEquals(k.g, k.p);

alter table places drop constraint if exists places_point_1km;
alter table places add constraint places_point_1km
	check (lat = round(lat::numeric, 2)::float8 and lon = round(lon::numeric, 2)::float8);
alter table zones drop constraint if exists zones_point_1km;
alter table zones add constraint zones_point_1km
	check ((lat is null or lat = round(lat::numeric, 2)::float8) and (lon is null or lon = round(lon::numeric, 2)::float8));
-- The corners of a drawn zone, by the same rule: ST_SnapToGrid moves none of round(v::numeric, 2)::float8 (all 36 001
-- hundredths of -180..180 measured) and moves any finer one. Its C form in full, which a dump restores with no search path.
alter table zones drop constraint if exists zones_corners_1km;
alter table zones add constraint zones_corners_1km
	check (kind <> 'polygon' or geom is null
		or ST_OrderingEquals(geom::geometry, ST_SnapToGrid(geom::geometry, 0, 0, 0.01, 0.01)));
