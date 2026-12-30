// The folded rows of a page (`MoreRow.svelte`) a visitor left open. A page says each thing once, with few figures, and its tables wait
// behind a row; a row opened stays open on the next page of the same kind, so that a visitor who wants the table always has it
// (the owner, 2026-12-30: "at the choice of the one who uses it"). Kept in this browser only, without an account, as the theme is.
export const OPEN_ROWS_KEY = 'vigie-open-rows';

/** The rows kept, or none: nothing kept, or a value that cannot be read. */
export function parseOpenRows(kept: string | null): string[] {
	try {
		const value: unknown = JSON.parse(kept ?? '[]');
		return Array.isArray(value) ? [...new Set(value.filter((v) => typeof v === 'string'))] : [];
	} catch {
		return [];
	}
}

let rows = $state.raw<string[]>([]);
let started = false;

function read() {
	try {
		rows = parseOpenRows(localStorage.getItem(OPEN_ROWS_KEY));
	} catch {
		// No storage: a row opened lasts as long as the page.
	}
}

export const openRows = {
	has: (id: string): boolean => rows.includes(id),
	/** Reads the rows kept, once, when a page that has some is up (`onMount`): the server knows none. */
	start() {
		if (started) return;
		started = true;
		read();
	},
	set(id: string, open: boolean) {
		if (rows.includes(id) === open) return;
		rows = open ? [...rows, id] : rows.filter((r) => r !== id);
		try {
			if (rows.length) localStorage.setItem(OPEN_ROWS_KEY, JSON.stringify(rows));
			else localStorage.removeItem(OPEN_ROWS_KEY);
		} catch {
			// As above.
		}
	}
};
