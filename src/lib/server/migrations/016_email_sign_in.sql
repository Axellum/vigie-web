-- Signing in by e-mail and with Google. The e-mail address becomes what identifies an account: kept in lower case,
-- one account per address, and written only once it is proven (a code received at it, or Google saying it has checked
-- it). An account made by an invitation before this has none until its owner adds one.
alter table users
	add column email text check (
		email = lower(email) and length(email) between 3 and 254 and position('@' in email) > 1
	),
	add column email_verified_at timestamptz,
	add constraint users_email_verified check ((email is null) = (email_verified_at is null));
create unique index users_email on users (email);

-- A code of 6 digits sent by e-mail: kept 10 minutes as a fingerprint (the SHA-256 of the row's id and the code), 5 tries,
-- used once. Without user_id it signs in (or opens the account of that address); with it, it proves an address the
-- account signed in wants as its own. The rows go after a day; they also count the codes sent to an address in an hour
-- and by the site in a day.
create table email_codes (
	id uuid primary key,
	email text not null check (email = lower(email) and length(email) between 3 and 254),
	code_hash bytea not null,
	user_id uuid references users (id) on delete cascade,
	lang text not null default 'fr' check (lang in ('fr', 'en')),
	attempts smallint not null default 0 check (attempts >= 0),
	created_at timestamptz not null default now(),
	expires_at timestamptz not null,
	used_at timestamptz
);
create index email_codes_email on email_codes (email, created_at);
create index email_codes_created on email_codes (created_at);

-- An account somewhere else that signs in to this one: Google's own number for the person (`sub`), which never changes,
-- and the address Google gave the last time.
create table identities (
	provider text not null check (provider in ('google')),
	subject text not null check (length(subject) between 1 and 255),
	user_id uuid not null references users (id) on delete cascade,
	email text,
	created_at timestamptz not null default now(),
	last_used_at timestamptz not null default now(),
	primary key (provider, subject)
);
create index identities_user on identities (user_id);
