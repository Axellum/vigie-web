-- Rolls back 019_session_devices: drops the extra session metadata columns while keeping live sessions intact.
drop index if exists sessions_id;
alter table sessions
	drop column if exists last_used_at,
	drop column if exists label,
	drop column if exists kind,
	drop column if exists id;
delete from schema_migrations where id = '019_session_devices';
