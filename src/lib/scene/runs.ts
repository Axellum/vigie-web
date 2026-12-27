// The ski runs, barely suggested: a paler trace in the snow and through the clearings of the forest, where they really are. A
// wink, not a map: no name, no colour, no difficulty, and nothing on whether they are open. Worked out beforehand from
// OpenStreetMap (ODbL, `data/NOTICE.md`): hidden where the mountain hides them, thinned to what the drawing can show. They go
// with the snow: none where the ground is bare, none in summer.
import type { MountainColours } from './light';
import { alpha, clamp, smooth, type Ink } from './paint';
import { EYE_Y, type Mountain } from './relief';

/** How much of a run shows at an altitude: the snow must have come down to it. */
export const runShows = (altitudeM: number, snowFromM: number | null) =>
	snowFromM == null ? 0 : smooth(snowFromM - 20, snowFromM + 120, altitudeM);

export function drawRuns(
	g: Ink,
	W: number,
	m: Mountain,
	T: MountainColours,
	night: number,
	snowFromM: number | null
) {
	if (snowFromM == null || !m.runs.length) return;
	g.save();
	g.lineCap = 'round';
	g.lineJoin = 'round';
	for (const [metres, points] of [...m.runs].sort((a, b) => b[0] - a[0])) {
		// A run about 30 m wide, seen from there.
		const wide = clamp((30 / metres) * 57.3 * m.pxPerDeg * 0.42, 0.6, 3);
		for (const [share, a] of [
			[1.7, 0.13],
			[1, 0.26]
		]) {
			g.lineWidth = wide * share;
			let drawing = false,
				shown = -1;
			for (let i = 1; i < points.length; i++) {
				const [x0, y0, z0] = points[i - 1],
					[x1, y1, z1] = points[i],
					shows = Math.round(4 * runShows((z0 + z1) / 2, snowFromM)) / 4;
				if (shows !== shown) {
					if (drawing) g.stroke();
					drawing = shows > 0;
					shown = shows;
					g.strokeStyle = alpha(T.snow1, a * shows * (1 - 0.35 * night));
					g.beginPath();
					g.moveTo(W / 2 + x0, EYE_Y - y0);
				}
				g.lineTo(W / 2 + x1, EYE_Y - y1);
			}
			if (drawing) g.stroke();
		}
	}
	g.restore();
}
