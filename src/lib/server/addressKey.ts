// The key under which the per-address limits count a visitor (requests, accounts, recoveries, devices, TV pairing).
// An IPv4 address is its own key. An IPv6 address counts by its /64: a home or a phone line is given a whole /64 and
// may take a new address in it at will (privacy addresses), so counting the full address would let one line pass any
// per-address limit. Caddy counts the API's visitors the same way (deploy/vps/Caddyfile, ipv6_prefix 64).

/** The eight 16-bit groups of an IPv6 address, or null when the text is not one. */
function groupsOf(address: string): number[] | null {
	let text = address;
	// An IPv4 address written at the end (::ffff:203.0.113.7) is two groups.
	const v4 = /(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(text);
	if (v4) {
		const b = v4.slice(1).map(Number);
		if (b.some((x) => x > 255)) return null;
		text = `${text.slice(0, v4.index)}${((b[0] << 8) | b[1]).toString(16)}:${((b[2] << 8) | b[3]).toString(16)}`;
	}
	const halves = text.split('::');
	if (halves.length > 2) return null;
	const part = (s: string) => (s === '' ? [] : s.split(':'));
	const head = part(halves[0]);
	const tail = halves.length === 2 ? part(halves[1]) : [];
	const missing = 8 - head.length - tail.length;
	if (halves.length === 1 ? missing !== 0 : missing < 1) return null;
	const all = [...head, ...Array<string>(halves.length === 2 ? missing : 0).fill('0'), ...tail];
	const groups = all.map((g) => (/^[0-9a-f]{1,4}$/.test(g) ? parseInt(g, 16) : NaN));
	return groups.some(Number.isNaN) ? null : groups;
}

/**
 * The address a per-address limit counts: an IPv4 address as it is, an IPv6 address as its /64, or as its /56 for a limit
 * that counts a whole subscription (an operator often gives a home 256 /64), or as the /48 around it (`NetworkCounts`).
 */
export function addressKey(address: string, prefix: 64 | 56 | 48 = 64): string {
	const text = address.trim().toLowerCase();
	if (!text.includes(':')) return text;
	const groups = groupsOf(text.replace(/^\[|\]$/g, '').split('%')[0]);
	// Not an address we can read: counted as it is, as before.
	if (!groups) return text;
	// An IPv4 address carried in IPv6 (::ffff:203.0.113.7) is that IPv4 address.
	if (groups.slice(0, 5).every((g) => g === 0) && groups[5] === 0xffff) {
		return [groups[6] >> 8, groups[6] & 255, groups[7] >> 8, groups[7] & 255].join('.');
	}
	if (prefix === 56) groups[3] &= 0xff00;
	if (prefix === 48) groups[3] = 0;
	return `${groups
		.slice(0, 4)
		.map((g) => g.toString(16))
		.join(':')}::/${prefix}`;
}
