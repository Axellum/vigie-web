/**
 * The dated readings of Météo-France's climatological posts (`measures` of `GET /v1/snow/depth`, ADR 0132 of the API): what is
 * shown of the snow on the ground while the snow model has stopped.
 */

export interface SnowMeasure {
	name: string;
	elevationM: number;
	distanceKm: number;
	observedUtc: number;
	depthCm: number;
}

export interface SnowMeasures {
	measures: SnowMeasure[];
	attribution: string | null;
}

const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);

/** A reading with a missing figure is left out: nothing is filled in. */
export function snowMeasuresFromApi(body: unknown): SnowMeasures {
	const root = (body ?? {}) as Record<string, unknown>;
	const rows = Array.isArray(root.measures) ? (root.measures as Record<string, unknown>[]) : [];
	const measures = rows.flatMap((r) => {
		const elevationM = num(r?.elevation_m);
		const distanceKm = num(r?.distance_km);
		const observedUtc = num(r?.observed_utc);
		const depthCm = num(r?.depth_cm);
		if (typeof r?.name !== 'string' || elevationM === null || distanceKm === null) return [];
		if (observedUtc === null || depthCm === null) return [];
		return [{ name: r.name, elevationM, distanceKm, observedUtc, depthCm }];
	});
	return { measures, attribution: typeof root.attribution === 'string' ? root.attribution : null };
}

/** The depth the snow model gives at an altitude. */
export interface SnowLevel {
	elevationM: number;
	depthCm: number;
}
/** The levels of the snow model between two altitudes (`levels` of `GET /v1/snow/depth`), the lowest first; none when it has none. */
export function snowLevelsFromApi(body: unknown): SnowLevel[] {
	const root = (body ?? {}) as Record<string, unknown>;
	const rows = Array.isArray(root.levels) ? (root.levels as Record<string, unknown>[]) : [];
	return rows
		.flatMap((r) => {
			const elevationM = num(r?.elevation_m),
				depthCm = num(r?.depth_cm);
			return elevationM === null || depthCm === null ? [] : [{ elevationM, depthCm }];
		})
		.sort((a, b) => a.elevationM - b.elevationM);
}

/**
 * Whether the API stopped giving its model: it still names the model's last day, and no area has a depth from it. The age past
 * which that happens is the API's rule, not repeated here.
 */
export function modelStopped(summary: {
	modelDate: string | null;
	areas: { snowModelStatus: string }[];
}): boolean {
	return (
		summary.modelDate !== null &&
		summary.areas.length > 0 &&
		!summary.areas.some((a) => a.snowModelStatus === 'available')
	);
}
