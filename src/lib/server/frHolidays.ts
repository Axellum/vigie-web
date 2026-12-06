// Pure algorithmic French public holidays (no network calls, no lookup tables).
// Covers fixed national holidays plus movable Catholic holidays derived from Gregorian Easter Sunday.

const FIXED_MONTH_DAYS = new Set([
	'01-01', // Jour de l'an
	'05-01', // Fête du Travail
	'05-08', // Victoire 1945
	'07-14', // Fête nationale
	'08-15', // Assomption
	'11-01', // Toussaint
	'11-11', // Armistice 1918
	'12-25' // Noël
]);

const pad2 = (n: number): string => String(n).padStart(2, '0');

/**
 * Computes Gregorian Easter Sunday `(year, month, day)` using the Meeus/Jones/Butcher algorithm.
 */
export function easterSunday(year: number): { year: number; month: number; day: number } {
	const a = year % 19;
	const b = Math.floor(year / 100);
	const c = year % 100;
	const d = Math.floor(b / 4);
	const e = b % 4;
	const f = Math.floor((b + 8) / 25);
	const g = Math.floor((b - f + 1) / 3);
	const h = (19 * a + b - d - g + 15) % 30;
	const i = Math.floor(c / 4);
	const k = c % 4;
	const l = (32 + 2 * e + 2 * i - h - k) % 7;
	const m = Math.floor((a + 11 * h + 22 * l) / 451);
	const month = Math.floor((h + l - 7 * m + 114) / 31);
	const day = ((h + l - 7 * m + 114) % 31) + 1;
	return { year, month, day };
}

function addDaysIso(year: number, month: number, day: number, offsetDays: number): string {
	const dt = new Date(Date.UTC(year, month - 1, day + offsetDays));
	return `${dt.getUTCFullYear()}-${pad2(dt.getUTCMonth() + 1)}-${pad2(dt.getUTCDate())}`;
}

/**
 * Returns `true` when `(year, month, day)` (`month` 1..12, `day` 1..31) is a French statutory public holiday:
 * fixed dates (01-01, 05-01, 05-08, 07-14, 08-15, 11-01, 11-11, 12-25) plus Easter Monday (+1d),
 * Ascension (+39d), and Whit Monday (+50d).
 */
export function isFrenchPublicHoliday(year: number, month: number, day: number): boolean {
	if (!Number.isInteger(year) || !Number.isInteger(month) || !Number.isInteger(day)) return false;
	const mmdd = `${pad2(month)}-${pad2(day)}`;
	if (FIXED_MONTH_DAYS.has(mmdd)) return true;
	const iso = `${year}-${mmdd}`;
	const easter = easterSunday(year);
	return (
		iso === addDaysIso(easter.year, easter.month, easter.day, 1) ||
		iso === addDaysIso(easter.year, easter.month, easter.day, 39) ||
		iso === addDaysIso(easter.year, easter.month, easter.day, 50)
	);
}

/** Convenience wrapper accepting an ISO `YYYY-MM-DD` date string. */
export function isFrenchHolidayDate(isoDate: string): boolean {
	const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(isoDate);
	if (!m) return false;
	return isFrenchPublicHoliday(Number(m[1]), Number(m[2]), Number(m[3]));
}
