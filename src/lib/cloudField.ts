// The forecast clouds of a map (vigie-api `GET /v1/cloud/field`, ADR 0062 of the API): the low, medium and high cloud cover of
// Météo-France's AROME model over France (every second node of its 0.025° grid), one image an hour up to +48 h. Each image is a
// Web Mercator RGBA PNG: red = low clouds, green = medium, blue = high (0-255 = 0-100 % of the sky), alpha = inside the model's
// domain. The site draws them in three tiers ($lib/cloudFieldPainter):
// the shape comes from the data, the torn edges and the fine grain are added by the drawing. A forecast, never a satellite
// picture.
import { clock } from './format';
import type { Box } from './geo';
import { LOCALE } from '#lib/langRules.js';
import { type Lang } from '#lib/i18n.js';

/** The three tiers of Météo-France: low below about 2 km, medium from 2 to 6 km, high above. */
export type CloudTier = 'low' | 'medium' | 'high';
export const CLOUD_TIERS: readonly CloudTier[] = ['low', 'medium', 'high'];

export interface CloudFieldFrame {
	stamp: string;
	/** Valid time, Unix seconds. */
	validUtc: number;
	leadHours: number;
	/** Site proxy URL (`/data/cloud-field/<level>/<stamp>.png`). */
	url: string;
	/** Size of the PNG as the API gave it, null when it did not. */
	sizeBytes: number | null;
}

export interface CloudField {
	status: 'ok' | 'off' | 'unavailable';
	/** The grid of the images (`france`); null when there is none. */
	level: CloudLevelId | null;
	model: string;
	/** The map zoom from which the API says the grid is worth loading. */
	minZoom: number;
	/** West, south, east, north of the images (latitudes as the API gave them). */
	bounds: Box | null;
	runUtc: number | null;
	stale: boolean;
	/** The grid has every step of its run: false while the API still makes the frames (a first read after a quiet while, a new run). */
	complete: boolean;
	frames: CloudFieldFrame[];
	attribution: string | null;
	note: string | null;
}

const obj = (v: unknown): Record<string, unknown> =>
	typeof v === 'object' && v !== null && !Array.isArray(v) ? (v as Record<string, unknown>) : {};
const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const str = (v: unknown): string | null => (typeof v === 'string' && v.trim() ? v.trim() : null);

/** Stamp format `<valid>-<run>` (e.g. `2026112922-2026112915`), validated before proxying. */
export const CLOUD_FIELD_STAMP = /^\d{10}-\d{10}$/;

/** The grids the API serves (only AROME's France for now). */
export type CloudLevelId = 'france';
const LEVEL_IDS: readonly CloudLevelId[] = ['france'];

/** Validates a level id from a URL param. */
export const cloudLevelFrom = (value: string): CloudLevelId | null =>
	(LEVEL_IDS as readonly string[]).includes(value) ? (value as CloudLevelId) : null;

/** Site-relative proxy path for one cloud image. */
export function cloudFieldImagePath(level: CloudLevelId, stamp: string): string {
	return `/data/cloud-field/${level}/${stamp}.png`;
}

/** The answer of an API without clouds (or with them turned off). */
export function offCloudField(): CloudField {
	return {
		status: 'off',
		level: null,
		model: '',
		minZoom: 0,
		bounds: null,
		runUtc: null,
		stale: false,
		complete: true,
		frames: [],
		attribution: null,
		note: null
	};
}

/** A box `[west, south, east, north]`; null when unusable. */
function boxFrom(raw: unknown): Box | null {
	const b = Array.isArray(raw) ? raw.map(num) : [];
	if (b.length !== 4 || b.some((v) => v === null)) return null;
	const [w, s, e, n] = b as number[];
	return w < e && s < n ? [w, s, e, n] : null;
}

/**
 * Parses `GET /v1/cloud/field` (its first grid the site knows), rewriting frame URLs to this site's proxy; null for a malformed
 * answer. `not_configured` (no Météo-France key, or the clouds turned off) is `off`.
 */
export function cloudFieldFromApi(body: unknown): CloudField | null {
	const raw = obj(body);
	if (raw.status === 'not_configured') return offCloudField();
	if (raw.status !== 'ok' && raw.status !== 'unavailable') return null;
	const levels = (Array.isArray(raw.levels) ? raw.levels : []).map(obj);
	const level = levels.find((l) => cloudLevelFrom(str(l.id) ?? '') !== null) ?? {};
	const id = cloudLevelFrom(str(level.id) ?? '');
	const frames: CloudFieldFrame[] = [];
	for (const f of id && Array.isArray(level.frames) ? level.frames : []) {
		const item = obj(f);
		const stamp = str(item.stamp) ?? /\/([^/]+)\.png$/.exec(str(item.url) ?? '')?.[1] ?? '';
		const validUtc = num(item.valid_utc);
		const lead = num(item.lead_hours);
		if (!id || !CLOUD_FIELD_STAMP.test(stamp) || validUtc === null) continue;
		frames.push({
			stamp,
			validUtc,
			leadHours: lead === null ? 0 : Math.round(lead),
			url: cloudFieldImagePath(id, stamp),
			sizeBytes: num(item.size_bytes)
		});
	}
	frames.sort((a, b) => a.validUtc - b.validUtc);
	const bounds = boxFrom(level.bounds);
	const usable = raw.status === 'ok' && id !== null && frames.length > 0 && bounds !== null;
	return {
		status: usable ? 'ok' : 'unavailable',
		level: usable ? id : null,
		model: str(level.model) ?? '',
		minZoom: num(level.min_zoom) ?? 0,
		bounds: usable ? bounds : null,
		runUtc: num(level.run_utc),
		stale: raw.stale === true,
		complete: raw.complete !== false,
		frames: usable ? frames : [],
		attribution: str(raw.attribution),
		note: str(raw.note)
	};
}

const MERCATOR_LAT = 85.051129;
const clampLat = (lat: number) => Math.max(-MERCATOR_LAT, Math.min(MERCATOR_LAT, lat));

/** MapLibre `image`/`canvas` source corners `[NW, NE, SE, SW]`, latitudes clamped to Web Mercator. */
export function cloudCoordinates(
	bounds: Box
): [[number, number], [number, number], [number, number], [number, number]] {
	const [w, s, e, n] = bounds;
	return [
		[w, clampLat(n)],
		[e, clampLat(n)],
		[e, clampLat(s)],
		[w, clampLat(s)]
	];
}

/** Web Mercator Y of a latitude, in radians (north up: larger to the north). */
export function mercatorY(lat: number): number {
	return Math.log(Math.tan(Math.PI / 4 + (clampLat(lat) * Math.PI) / 360));
}

/** The run of the images in the reader's language and time zone: « 29/11 à 16 h » or "29/11, 16:00". */
export function cloudRunLabel(lang: Lang, runUtc: number, timeZone?: string): string {
	const day = new Intl.DateTimeFormat(LOCALE[lang], {
		day: '2-digit',
		month: '2-digit',
		timeZone
	}).format(new Date(runUtc * 1000));
	return `${day}${lang === 'fr' ? ' à ' : ', '}${clock(lang, runUtc, timeZone)}`;
}
