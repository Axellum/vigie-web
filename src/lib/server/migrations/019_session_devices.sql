-- Connected devices (sessions): give each session a public id so that the account page can list and end it without
-- ever showing the token fingerprint, remember whether it is a browser or the Android app (for the app's sign-in),
-- an optional short label (e.g. phone model), and when it was last active.
alter table sessions
	add column id uuid not null default gen_random_uuid(),
	add column kind text not null default 'web' check (kind in ('web', 'android')),
	add column label text check (label is null or length(label) between 1 and 80),
	add column last_used_at timestamptz not null default now();
create unique index sessions_id on sessions (id);
