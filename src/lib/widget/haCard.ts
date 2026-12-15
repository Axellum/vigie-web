// Written by scripts/sync-ha-card.mjs: the copy of the Home Assistant card in static/ha-card/, and where it comes from.
// Do not edit by hand (src/lib/widget/haCard.test.ts checks the copy against it).

/** The card of vigie-api (`custom_components/vigie/frontend/vigie-card.js`) at this commit. */
export const HA_CARD_COMMIT = '90bd69e3aaa332bf2a9296f42f3fa0ef9a647015';
/** The SHA-256 of `static/ha-card/vigie-card.js`. */
export const HA_CARD_SHA256 = '557f81042e3f278543f3289921f3fc8408598b5c8eae184d3f4fa62a5610cfed';
/** Where the page loads it from; the digest in the query, so that a new copy is never served from an old cache. */
export const HA_CARD_URL = `/ha-card/vigie-card.js?v=${HA_CARD_SHA256.slice(0, 12)}`;
