-- Subscriptions, ready before any payment: the plans and what each allows, their prices (empty until a payment provider is
-- chosen), the subscription of an account with its due date, the history of every change, the payments (empty too) and
-- the codes the owner of the site gives for days or months of a plan. An account without a live subscription is on the
-- plan 'free'. What a person may do is read in one place, subscriptions.ts (entitlement), from these tables.
--
-- The changes the owner makes by hand (scripts/subscription.mjs) and the ones the site makes (a code redeemed) go through
-- the functions below, so that both write the same rows and the same history. The events of a payment provider are applied
-- by billing.ts, inside one transaction each, and are never applied twice (their id is kept).
--
-- Rolling back: migrations/down/015_subscriptions.down.sql (kept out of the loader on purpose: it deletes data).

-- A plan and its limits. `limits` holds whole numbers by name ('places', 'beaches', 'ski_areas'); a name that is absent
-- has no limit. `modules` names the parts of the app the plan opens. Both are set by the owner, not by the code.
create table plans (
	code text primary key check (code ~ '^[a-z][a-z0-9_]{1,30}$'),
	-- Higher is more: 'free' is 0.
	rank integer not null unique,
	limits jsonb not null default '{}' check (jsonb_typeof(limits) = 'object'),
	modules text[] not null default '{}',
	created_at timestamptz not null default now()
);
-- The decision of 30/11/2026: without a subscription one place for the weather, two beaches and two ski areas; with it,
-- more places, modules, resources and details (which ones is to be decided: no module is named yet).
insert into plans (code, rank, limits) values
	('free', 0, '{"places": 1, "beaches": 2, "ski_areas": 2}'),
	('member', 10, '{}');

-- What a plan costs for a length, at a provider. Nothing here until the payment opens.
create table prices (
	id uuid primary key default gen_random_uuid(),
	plan_code text not null references plans (code),
	months integer not null check (months between 1 and 36),
	amount_cents integer not null check (amount_cents >= 0),
	currency text not null default 'EUR' check (currency ~ '^[A-Z]{3}$'),
	provider text not null check (provider in ('stripe', 'paddle', 'google_play')),
	provider_price_id text,
	active boolean not null default true,
	created_at timestamptz not null default now(),
	unique (provider, provider_price_id)
);

-- The subscription of an account. `current_period_end` is the due date: access lasts until then, longer only when the
-- provider renews it. 'active' and 'trialing' give access until the due date; 'past_due' (a renewal failed) until
-- `grace_until`; 'canceled' (ended before its due date) and 'expired' (ended at it) give none and stay as history.
-- `source` says where it came from: given by hand, a code, or a payment provider (who alone may renew or end it).
create table subscriptions (
	id uuid primary key default gen_random_uuid(),
	user_id uuid not null references users (id) on delete cascade,
	plan_code text not null references plans (code),
	status text not null check (status in ('trialing', 'active', 'past_due', 'canceled', 'expired')),
	source text not null check (source in ('manual', 'code', 'stripe', 'paddle', 'google_play')),
	started_at timestamptz not null default now(),
	current_period_start timestamptz not null,
	current_period_end timestamptz not null,
	auto_renew boolean not null default false,
	-- The person asked to stop: no renewal, access until the due date.
	cancel_at_period_end boolean not null default false,
	canceled_at timestamptz,
	grace_until timestamptz,
	ended_at timestamptz,
	price_id uuid references prices (id) on delete set null,
	provider_customer_id text,
	provider_subscription_id text,
	updated_at timestamptz not null default now(),
	check (current_period_end > current_period_start),
	check ((source in ('manual', 'code')) = (provider_subscription_id is null)),
	check (status <> 'past_due' or grace_until is not null),
	check ((status in ('canceled', 'expired')) = (ended_at is not null)),
	unique (source, provider_subscription_id)
);
-- One live subscription at most for an account.
create unique index subscriptions_live on subscriptions (user_id) where status in ('trialing', 'active', 'past_due');
create index subscriptions_due on subscriptions (current_period_end) where status in ('trialing', 'active', 'past_due');

-- The history: every change, who made it (the system, the owner, the provider or the person), the days or months it added
-- (negative: removed), and the due date after it. A provider's event keeps its id, so that a repeated webhook is ignored.
create table subscription_events (
	id bigint generated always as identity primary key,
	subscription_id uuid not null references subscriptions (id) on delete cascade,
	user_id uuid not null references users (id) on delete cascade,
	kind text not null check (
		kind in ('started', 'extended', 'shortened', 'renewed', 'payment_failed', 'renewal_overdue', 'cancel_requested',
			'resumed', 'canceled', 'expired', 'refunded', 'replaced')
	),
	actor text not null check (actor in ('system', 'owner', 'provider', 'person')),
	days integer,
	months integer,
	period_end timestamptz,
	amount_cents integer,
	currency text check (currency ~ '^[A-Z]{3}$'),
	provider_event_id text unique,
	note text check (length(note) <= 200),
	at timestamptz not null default now()
);
create index subscription_events_user on subscription_events (user_id, at);

-- The payments a provider reports. They outlive the account without the person (`user_id` set to null): a record of the
-- sale may have to be kept, the person's details stay with the provider. Nothing here until the payment opens.
create table payments (
	id uuid primary key default gen_random_uuid(),
	user_id uuid references users (id) on delete set null,
	subscription_id uuid references subscriptions (id) on delete set null,
	provider text not null check (provider in ('stripe', 'paddle', 'google_play')),
	provider_payment_id text not null,
	status text not null check (status in ('succeeded', 'failed', 'refunded')),
	amount_cents integer not null check (amount_cents >= 0),
	tax_cents integer check (tax_cents >= 0),
	currency text not null check (currency ~ '^[A-Z]{3}$'),
	period_start timestamptz,
	period_end timestamptz,
	paid_at timestamptz not null default now(),
	refunded_at timestamptz,
	unique (provider, provider_payment_id)
);
create index payments_user on payments (user_id);

-- A code the owner gives: days or months of a plan, for a number of accounts, until a date. Only its SHA-256 is kept; it
-- is shown once, when it is made. An account uses a code once.
create table access_codes (
	id uuid primary key default gen_random_uuid(),
	code_hash bytea not null unique,
	plan_code text not null references plans (code),
	days integer check (days between 1 and 3660),
	months integer check (months between 1 and 120),
	max_uses integer not null default 1 check (max_uses between 1 and 100000),
	uses integer not null default 0,
	note text check (length(note) <= 200),
	created_at timestamptz not null default now(),
	expires_at timestamptz not null,
	revoked_at timestamptz,
	check ((days is null) <> (months is null)),
	check (uses between 0 and max_uses)
);
create table access_code_uses (
	code_id uuid not null references access_codes (id) on delete cascade,
	user_id uuid not null references users (id) on delete cascade,
	used_at timestamptz not null default now(),
	primary key (code_id, user_id)
);

-- Gives days or months of a plan to an account, by hand ('manual', the owner) or by a code ('code', the person). A live
-- subscription given that way is extended from its due date (from now when it has passed); a new one starts now. A
-- subscription paid through a provider is the provider's: the function refuses to touch it, as a different plan.
-- Errors (SQLSTATE): VG001 the plan is unknown, VG002 the length is not exactly one of days or months, VG003 the live
-- subscription comes from a provider, VG004 the live subscription is of another plan.
create function subscription_give(
	p_user uuid, p_plan text, p_days integer, p_months integer, p_source text, p_actor text, p_note text
) returns subscriptions language plpgsql as $$
declare
	live subscriptions;
	span interval;
	result subscriptions;
begin
	if not exists (select 1 from plans where code = p_plan) then
		raise exception 'unknown plan %', p_plan using errcode = 'VG001';
	end if;
	if (p_days is null) = (p_months is null) or coalesce(p_days, p_months) < 1 then
		raise exception 'give a number of days or a number of months' using errcode = 'VG002';
	end if;
	span := make_interval(days => coalesce(p_days, 0), months => coalesce(p_months, 0));
	select * into live from subscriptions
		where user_id = p_user and status in ('trialing', 'active', 'past_due') for update;
	if found then
		if live.source not in ('manual', 'code') then
			raise exception 'the subscription is paid through %', live.source using errcode = 'VG003';
		end if;
		if live.plan_code <> p_plan then
			raise exception 'the account already has the plan %', live.plan_code using errcode = 'VG004';
		end if;
		update subscriptions set
			current_period_end = greatest(current_period_end, now()) + span,
			status = 'active', updated_at = now()
			where id = live.id returning * into result;
		insert into subscription_events (subscription_id, user_id, kind, actor, days, months, period_end, note)
			values (result.id, p_user, 'extended', p_actor, p_days, p_months, result.current_period_end, p_note);
	else
		insert into subscriptions (user_id, plan_code, status, source, current_period_start, current_period_end)
			values (p_user, p_plan, 'active', p_source, now(), now() + span) returning * into result;
		insert into subscription_events (subscription_id, user_id, kind, actor, days, months, period_end, note)
			values (result.id, p_user, 'started', p_actor, p_days, p_months, result.current_period_end, p_note);
	end if;
	return result;
end $$;

-- Takes days off the live subscription given by hand or by a code; it expires when its due date passes now.
-- Errors: VG002 the number of days is not positive, VG003 the subscription comes from a provider, VG005 no live one.
create function subscription_shorten(p_user uuid, p_days integer, p_actor text, p_note text)
returns subscriptions language plpgsql as $$
declare
	live subscriptions;
	result subscriptions;
	new_end timestamptz;
begin
	if p_days is null or p_days < 1 then
		raise exception 'give a number of days' using errcode = 'VG002';
	end if;
	select * into live from subscriptions
		where user_id = p_user and status in ('trialing', 'active', 'past_due') for update;
	if not found then
		raise exception 'no live subscription' using errcode = 'VG005';
	end if;
	if live.source not in ('manual', 'code') then
		raise exception 'the subscription is paid through %', live.source using errcode = 'VG003';
	end if;
	new_end := live.current_period_end - make_interval(days => p_days);
	if new_end <= now() then
		-- The due date cannot come before the start (a check of the table): it stops there, and the subscription is over.
		update subscriptions set current_period_end = greatest(new_end, current_period_start + interval '1 microsecond'),
			status = 'expired', ended_at = now(), updated_at = now()
			where id = live.id returning * into result;
	else
		update subscriptions set current_period_end = new_end, updated_at = now()
			where id = live.id returning * into result;
	end if;
	insert into subscription_events (subscription_id, user_id, kind, actor, days, period_end, note)
		values (result.id, p_user, 'shortened', p_actor, -p_days, result.current_period_end, p_note);
	if result.status = 'expired' then
		insert into subscription_events (subscription_id, user_id, kind, actor, period_end)
			values (result.id, p_user, 'expired', 'system', result.current_period_end);
	end if;
	return result;
end $$;

-- Ends now the live subscription given by hand or by a code. A paid one is ended by its provider.
-- Errors: VG003 the subscription comes from a provider, VG005 no live one.
create function subscription_end(p_user uuid, p_actor text, p_note text)
returns subscriptions language plpgsql as $$
declare
	live subscriptions;
	result subscriptions;
begin
	select * into live from subscriptions
		where user_id = p_user and status in ('trialing', 'active', 'past_due') for update;
	if not found then
		raise exception 'no live subscription' using errcode = 'VG005';
	end if;
	if live.source not in ('manual', 'code') then
		raise exception 'the subscription is paid through %', live.source using errcode = 'VG003';
	end if;
	update subscriptions set status = 'canceled', canceled_at = now(), ended_at = now(), updated_at = now()
		where id = live.id returning * into result;
	insert into subscription_events (subscription_id, user_id, kind, actor, period_end, note)
		values (result.id, p_user, 'canceled', p_actor, result.current_period_end, p_note);
	return result;
end $$;
