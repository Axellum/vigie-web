-- How many phones use the Android app, a day, without knowing which (src/lib/server/appUsage.ts). Once a UTC day, the
-- app and its widgets each say hello with the platform, the app's version and the surface; the site adds one to the row
-- of that day and keeps nothing else: no secret, no token, no address. A row is a count, not a person.
create table app_usage (
	day date not null,
	platform text not null check (platform in ('android')),
	version text not null check (version ~ '^[0-9A-Za-z][0-9A-Za-z.+-]{0,31}$'),
	surface text not null check (surface in ('app', 'widget')),
	hellos integer not null default 0 check (hellos >= 0),
	primary key (day, platform, version, surface)
);
