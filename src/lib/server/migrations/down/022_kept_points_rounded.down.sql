-- Rolls back 022_kept_points_rounded: the checks go, a finer point is taken again. The rounded rows stay rounded (their
-- former positions are not kept anywhere).
alter table places drop constraint if exists places_point_1km;
alter table zones drop constraint if exists zones_point_1km;
alter table zones drop constraint if exists zones_corners_1km;
drop function if exists kept_cover(geometry);
delete from schema_migrations where id = '022_kept_points_rounded';
