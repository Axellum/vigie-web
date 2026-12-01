// Whether this server applies the limits of the plans (VIGIE_PLAN_LIMITS=on), read once from the environment
// (docs/configuration.md). Off by default: while nobody can pay, every account may do everything and the limits are shown.
import { VIGIE_PLAN_LIMITS } from '$app/env/private';
import { limitsEnforced } from './subscriptions';

let enforced: boolean | null = null;

export function planLimitsEnforced(): boolean {
	enforced ??= limitsEnforced(VIGIE_PLAN_LIMITS);
	return enforced;
}
