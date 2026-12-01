// The events of a payment provider, in words of our own: a subscription that starts, renews, fails to renew, is asked to
// stop, resumes or ends, and a payment refunded. No provider is wired yet: each one will get a webhook that checks the
// provider's signature and turns its payload into these events, so that the rules below are the same for all of them and
// are tested now, with no money (subscriptions.db.test.ts plays a fake provider). An event is applied once: its id is kept
// in the history, and the same event sent again is answered 'repeated'.
import type { Sql, Query } from './db';
import { subscriptionOf, type Subscription } from './subscriptions';

export type BillingProvider = 'stripe' | 'paddle' | 'google_play';

export interface BillingPayment {
	/** The provider's id of the payment. */
	id: string;
	amountCents: number;
	taxCents?: number;
	currency: string;
	succeeded: boolean;
	periodStart?: Date;
	periodEnd?: Date;
	paidAt?: Date;
}

/** `eventId`: the provider's id of the event. `subscriptionId`: the provider's id of the subscription. */
export type BillingEvent =
	| {
			type: 'started';
			eventId: string;
			subscriptionId: string;
			userId: string;
			plan: string;
			customerId?: string;
			periodStart: Date;
			periodEnd: Date;
			autoRenew: boolean;
			trial?: boolean;
			payment?: BillingPayment;
	  }
	| {
			type: 'renewed';
			eventId: string;
			subscriptionId: string;
			periodStart: Date;
			periodEnd: Date;
			payment?: BillingPayment;
	  }
	| {
			type: 'payment_failed';
			eventId: string;
			subscriptionId: string;
			graceUntil: Date;
			payment?: BillingPayment;
	  }
	| { type: 'cancel_requested'; eventId: string; subscriptionId: string }
	| { type: 'resumed'; eventId: string; subscriptionId: string }
	| { type: 'ended'; eventId: string; subscriptionId: string; at: Date }
	| {
			type: 'refunded';
			eventId: string;
			subscriptionId: string;
			paymentId: string;
			amountCents: number;
			currency: string;
	  };

/**
 * 'applied': the subscription changed (or the event changed nothing it had to). 'repeated': this event was applied before.
 * 'unknown': no subscription of this provider has this id. 'conflict': the account already pays through another
 * subscription; nothing changed, the owner has to look (the provider will be told to retry if the webhook answers an error).
 */
export type BillingOutcome = 'applied' | 'repeated' | 'unknown' | 'conflict';

type Row = Parameters<typeof subscriptionOf>[0] & { user_id: string };

async function recordPayment(
	tx: Query,
	provider: BillingProvider,
	userId: string,
	subscriptionId: string,
	p: BillingPayment
): Promise<void> {
	await tx`
		insert into payments (user_id, subscription_id, provider, provider_payment_id, status, amount_cents, tax_cents,
			currency, period_start, period_end, paid_at)
		values (${userId}, ${subscriptionId}, ${provider}, ${p.id}, ${p.succeeded ? 'succeeded' : 'failed'}, ${p.amountCents},
			${p.taxCents ?? null}, ${p.currency}, ${p.periodStart ?? null}, ${p.periodEnd ?? null}, ${p.paidAt ?? new Date()})
		on conflict (provider, provider_payment_id) do nothing`;
}

async function logEvent(
	tx: Query,
	sub: { id: string; user_id: string; current_period_end: Date },
	kind: string,
	eventKey: string,
	extra: { amountCents?: number; currency?: string; note?: string } = {}
): Promise<void> {
	await tx`
		insert into subscription_events (subscription_id, user_id, kind, actor, period_end, amount_cents, currency,
			provider_event_id, note)
		values (${sub.id}, ${sub.user_id}, ${kind}, 'provider', ${sub.current_period_end}, ${extra.amountCents ?? null},
			${extra.currency ?? null}, ${eventKey}, ${extra.note ?? null})`;
}

/** Applies one event of a provider, in one transaction. */
export async function applyBillingEvent(
	sql: Sql,
	provider: BillingProvider,
	event: BillingEvent
): Promise<BillingOutcome> {
	const eventKey = `${provider}:${event.eventId}`;
	return sql.begin(async (tx): Promise<BillingOutcome> => {
		const [seen] = await tx`select 1 from subscription_events where provider_event_id = ${eventKey}`;
		if (seen) return 'repeated';

		if (event.type === 'started') {
			const [known] = await tx`
				select 1 from subscriptions where source = ${provider} and provider_subscription_id = ${event.subscriptionId}`;
			if (known) return 'repeated';
			const [live] = await tx<Row[]>`
				select * from subscriptions
				where user_id = ${event.userId} and status in ('trialing', 'active', 'past_due') for update`;
			if (live && live.source !== 'manual' && live.source !== 'code') return 'conflict';
			if (live) {
				// Days given by hand or by a code end when a paid subscription starts; the history says why.
				const [ended] = await tx<Row[]>`
					update subscriptions set status = 'canceled', canceled_at = now(), ended_at = now(), updated_at = now()
					where id = ${live.id} returning *`;
				await tx`
					insert into subscription_events (subscription_id, user_id, kind, actor, period_end, note)
					values (${ended.id}, ${ended.user_id}, 'replaced', 'system', ${ended.current_period_end},
						'Replaced by a paid subscription.')`;
			}
			const [sub] = await tx<Row[]>`
				insert into subscriptions (user_id, plan_code, status, source, current_period_start, current_period_end,
					auto_renew, provider_customer_id, provider_subscription_id)
				values (${event.userId}, ${event.plan}, ${event.trial ? 'trialing' : 'active'}, ${provider},
					${event.periodStart}, ${event.periodEnd}, ${event.autoRenew}, ${event.customerId ?? null},
					${event.subscriptionId})
				returning *`;
			if (event.payment) await recordPayment(tx, provider, sub.user_id, sub.id, event.payment);
			await logEvent(tx, sub, 'started', eventKey, {
				amountCents: event.payment?.amountCents,
				currency: event.payment?.currency
			});
			return 'applied';
		}

		const [sub] = await tx<Row[]>`
			select * from subscriptions
			where source = ${provider} and provider_subscription_id = ${event.subscriptionId} for update`;
		if (!sub) return 'unknown';
		const live = sub.status === 'trialing' || sub.status === 'active' || sub.status === 'past_due';

		switch (event.type) {
			case 'renewed': {
				const [after] = await tx<Row[]>`
					update subscriptions set status = 'active', current_period_start = ${event.periodStart},
						current_period_end = ${event.periodEnd}, grace_until = null, ended_at = null, updated_at = now()
					where id = ${sub.id} returning *`;
				if (event.payment) await recordPayment(tx, provider, sub.user_id, sub.id, event.payment);
				await logEvent(tx, after, 'renewed', eventKey, {
					amountCents: event.payment?.amountCents,
					currency: event.payment?.currency
				});
				return 'applied';
			}
			case 'payment_failed': {
				if (!live) return 'applied';
				const [after] = await tx<Row[]>`
					update subscriptions set status = 'past_due', grace_until = ${event.graceUntil}, updated_at = now()
					where id = ${sub.id} returning *`;
				if (event.payment)
					await recordPayment(tx, provider, sub.user_id, sub.id, { ...event.payment, succeeded: false });
				await logEvent(tx, after, 'payment_failed', eventKey);
				return 'applied';
			}
			case 'cancel_requested': {
				if (!live) return 'applied';
				const [after] = await tx<Row[]>`
					update subscriptions set cancel_at_period_end = true, auto_renew = false, canceled_at = now(),
						updated_at = now()
					where id = ${sub.id} returning *`;
				await logEvent(tx, after, 'cancel_requested', eventKey);
				return 'applied';
			}
			case 'resumed': {
				if (!live) return 'applied';
				const [after] = await tx<Row[]>`
					update subscriptions set cancel_at_period_end = false, auto_renew = true, canceled_at = null,
						updated_at = now()
					where id = ${sub.id} returning *`;
				await logEvent(tx, after, 'resumed', eventKey);
				return 'applied';
			}
			case 'ended': {
				if (!live) return 'applied';
				const early = event.at < sub.current_period_end;
				const [after] = await tx<Row[]>`
					update subscriptions set status = ${early ? 'canceled' : 'expired'}, ended_at = ${event.at},
						canceled_at = coalesce(canceled_at, ${early ? event.at : null}), updated_at = now()
					where id = ${sub.id} returning *`;
				await logEvent(tx, after, early ? 'canceled' : 'expired', eventKey);
				return 'applied';
			}
			case 'refunded': {
				await tx`
					update payments set status = 'refunded', refunded_at = now()
					where provider = ${provider} and provider_payment_id = ${event.paymentId}`;
				await logEvent(tx, sub, 'refunded', eventKey, {
					amountCents: event.amountCents,
					currency: event.currency
				});
				return 'applied';
			}
		}
	});
}

/** The subscription of a provider, by the provider's id, as the site reads it. */
export async function providerSubscription(
	q: Query,
	provider: BillingProvider,
	subscriptionId: string
): Promise<Subscription | null> {
	const [row] = await q<Row[]>`
		select * from subscriptions where source = ${provider} and provider_subscription_id = ${subscriptionId}`;
	return row ? subscriptionOf(row) : null;
}
