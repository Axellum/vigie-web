// The formatters of `Intl`, made once each. Making one costs far more than writing a date with it (it reads the language's data
// again): the page of a surf spot spent about 0.4 s of its start on them, on a processor four times slower than a PC (2026-12-27).
//
// A formatter keeps the time zone it was made in. One without a time zone would keep the reader's own as it was then, wrong on a
// page left open while the device travels: it is made each time.

const dates = new Map<string, Intl.DateTimeFormat>();
const numbers = new Map<string, Intl.NumberFormat>();
/** The formatters kept of each kind: the site uses a few dozen; time zones come from the places read, so there is a bound. */
export const MAX_FORMATTERS = 500;

function kept<T>(map: Map<string, T>, key: string, make: () => T): T {
	let format = map.get(key);
	if (format === undefined) {
		format = make();
		if (map.size >= MAX_FORMATTERS) map.clear();
		map.set(key, format);
	}
	return format;
}

/** `new Intl.DateTimeFormat(locale, options)`, made once when it has a time zone. */
export function dateFormat(locale: string, options: Intl.DateTimeFormatOptions): Intl.DateTimeFormat {
	if (!options.timeZone) return new Intl.DateTimeFormat(locale, options);
	return kept(dates, `${locale} ${JSON.stringify(options)}`, () => new Intl.DateTimeFormat(locale, options));
}

/** `new Intl.NumberFormat(locale, options)`, made once: what `toLocaleString` makes at each call. */
export function numberFormat(locale: string, options: Intl.NumberFormatOptions): Intl.NumberFormat {
	return kept(numbers, `${locale} ${JSON.stringify(options)}`, () => new Intl.NumberFormat(locale, options));
}
