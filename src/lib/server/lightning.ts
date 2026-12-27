import { VIGIE_LIGHTNING } from '$app/env/private';

/**
 * Whether this server shows the lightning on the map (`VIGIE_LIGHTNING=1`, docs/configuration.md): off unless it is set, so that
 * `main` can go online before the API in service has the route. Off, the map is what it was without it and nothing is asked.
 */
export const lightningEnabled = (): boolean => VIGIE_LIGHTNING === '1';
