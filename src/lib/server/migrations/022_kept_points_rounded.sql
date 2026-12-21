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

-- A drawn zone is kept as the cells of 0.01° it covers (kept_cover): every cell whose inside meets the inside of the drawing,
-- joined. The drawing is taken two ways at once: in degrees, as the map draws it, and as it was matched until now (zones.geom is
-- a geography: its sides are great circles, which bow toward the pole by about 120 m for an east-west side of 1° at 46°N, 3 km
-- for 5°), less 0.0001° (about 10 m) so that a side on a line of the grid, which bows by less, stays on it. The kept zone holds
-- the first whole and the second but for 0.0001° along its edge (a part of it thinner than 0.0002°, about 20 m, may be left out
-- whole: a band of 5° by 0.0001° at 46°N, read as great circles, lies up to 1.9 km north of what is kept), and grows them by less than
-- one cell. Its corners are on the grid and none of its sides is longer than 0.01°, so that
-- read as great circles they stay within about 2 cm of the lines of the grid, and kept_cover keeps such a zone as it is. Only
-- the cells along the border of the drawing are looked at, so a zone costs its border, not its surface: the site refuses a
-- drawing whose border runs too far across the grid before it calls this (borderDeg and MAX_BORDER_DEG of src/lib/zones.ts), and
-- a kept zone of too many corners (MAX_KEPT_CORNERS). The same function keeps what the site draws from now on (addZone).
-- A drawing across the 180th meridian, or within 0.01° of it, has no such cells in degrees: kept_cover answers null, the site
-- refuses it (« zones.err.meridian ») and this migration stops, naming the zones, rather than keep a wrong shape.
create or replace function kept_cover(drawn geometry) returns geometry
language plpgsql immutable strict parallel safe
set search_path = public, pg_temp
as $kept$
declare
	shape geometry;
	joined geometry;
	kept geometry;
begin
	if ST_XMax(drawn) - ST_XMin(drawn) > 180 or ST_XMin(drawn) < -179.99 or ST_XMax(drawn) > 179.99 then
		return null;
	end if;
	shape := ST_Union(drawn, ST_Buffer(ST_Segmentize(drawn::geography, 5000)::geometry, -0.0001));
	-- The cells along the border, cut in pieces of 0.01° at most (one more cell on every hand of a piece: a side on a line of the
	-- grid), those whose inside meets the inside of the drawing ('T********': not a cell that only touches it), joined with the
	-- drawing, which fills the rest. The pieces of the border only choose the cells to look at. Each is tested on pieces of the
	-- drawing of 64 corners at most, which is faster and the same: an inside that meets the inside of the drawing has an area, so
	-- it meets the inside of one of its pieces.
	with pieces as (select ST_Subdivide(shape, 64) as g)
	select ST_Union(c) into joined
	from (
		select distinct ST_MakeEnvelope((i::numeric / 100)::float8, (j::numeric / 100)::float8,
			((i + 1)::numeric / 100)::float8, ((j + 1)::numeric / 100)::float8, 4326) as c
		from ST_DumpSegments(ST_Segmentize(ST_Boundary(shape), 0.01)) s,
			generate_series(floor(ST_XMin(s.geom) * 100)::int - 1, ceil(ST_XMax(s.geom) * 100)::int) i,
			generate_series(floor(ST_YMin(s.geom) * 100)::int - 1, ceil(ST_YMax(s.geom) * 100)::int) j
	) cells
	where exists (select 1 from pieces p where p.g && c and ST_Relate(c, p.g, 'T********'));
	joined := ST_Union(joined, shape);
	-- Met by a drawing whose sides are too long for their great circles to mean one shape (a band of 180°, its sides between
	-- two points facing each other across the Earth), which the site refuses before (zones.err.extent); stops rather than keep
	-- pieces of it.
	if joined is null or GeometryType(joined) <> 'POLYGON' then
		raise exception 'kept_cover: % for a drawing of % corners', coalesce(GeometryType(joined), 'nothing'), ST_NPoints(drawn);
	end if;
	-- Its border runs on the lines of the grid, through every corner of its cells (the union keeps them: no side is longer than
	-- 0.01°). A corner of the drawing left on such a line, between two corners of cells, is dropped: it is on a straight side.
	-- A ring may start on such a corner: it is then dropped at both ends, and the ring is closed again on its first corner kept.
	with corners as (
		select (d.path)[1] as ring, (d.path)[2] as n, d.geom
		from ST_DumpPoints(joined) d
		where ST_X(d.geom) = round(ST_X(d.geom)::numeric, 2)::float8 and ST_Y(d.geom) = round(ST_Y(d.geom)::numeric, 2)::float8
	),
	lines as (
		select ring, ST_MakeLine(geom order by n) as line from corners group by ring
	),
	rings as (
		select ring, case when ST_IsClosed(line) then line else ST_AddPoint(line, ST_StartPoint(line)) end as line from lines
	)
	select ST_MakePolygon(
		(select line from rings where ring = 1),
		coalesce((select array_agg(line order by ring) from rings where ring > 1), '{}'::geometry[]))
	into kept;
	-- Not met by a valid drawing (the union of a drawing and of cells that meet it is one polygon); kept to stop rather than
	-- write a wrong shape.
	if kept is null or not ST_IsValid(kept) then
		raise exception 'kept_cover: no valid cover for a drawing of % corners', ST_NPoints(drawn);
	end if;
	return kept;
end
$kept$;

do $check$
declare
	across text;
begin
	select string_agg(id::text, ', ' order by id) into across
	from zones where kind = 'polygon' and geom is not null and kept_cover(geom::geometry) is null;
	if across is not null then
		raise exception 'drawn zones across the 180th meridian or within 0.01° of it, not kept: %', across
			using hint = 'Look at them before deploying (the site now refuses such a drawing).';
	end if;
end
$check$;

-- Only a zone whose shape changes is written and compared again: one drawn on the grid already is left as it is.
with kept as (
	select id, geom::geometry as g, kept_cover(geom::geometry) as p from zones where kind = 'polygon' and geom is not null
)
update zones z
set geom = k.p::geography(Polygon, 4326), baseline_done = false
from kept k
where z.id = k.id and not ST_Equals(k.g, k.p);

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
