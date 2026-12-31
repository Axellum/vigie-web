// The sea that moves: the edge of the water that runs up the sand and goes back, the waves that come in along it and break, the
// glints on the open water. All of it follows the real shore, whose steps know where 6 m up the sand and 48 m out at sea are.
import { TAU, chance, clamp, noise, smooth, type Ink } from '../paint';
import { FULL, type Panorama, type Shore } from './panorama';

type Along = Float32Array;
interface Wave {
	bend: Along;
	sweep: Along;
	piece: Along;
	rag: Along;
}
interface Edge {
	line: Shore;
	steps: number;
	/** Metres along the shore. */
	along: Along;
	/** What a strip being drawn starts from, and how thick it is (m). */
	from: Along;
	thick: Along;
	still?: Record<'late' | 'edge' | 'sheet' | 'lace' | 'lace2', Along>;
	/** The shape of each wave on its way: chosen once, when it is born. */
	waves: Map<number, Wave>;
}
const stillOf = ({ along }: Edge) => ({
	late: along.map((u) => 1.6 * noise(u / 60, 54)),
	edge: along.map((u) => 0.7 * noise(u / 9, 60)),
	sheet: along.map((u) => 2.5 * noise(u / 14, 55)),
	lace: along.map((u) => noise(u / 4, 61)),
	lace2: along.map((u) => 0.6 * noise(u / 5, 62))
});
function waveOf({ along, waves }: Edge, id: number): Wave {
	let w = waves.get(id);
	if (w) return w;
	if (waves.size > WAVES) waves.clear();
	w = {
		bend: along.map((u) => noise(u / 34 + id * 5.3, 51)),
		sweep: along.map((u) => noise(u / 130 + id * 1.7, 57)),
		piece: along.map((u) => noise(u / 26 + id * 3.1, 52) + 0.4 * noise(u / 9 + id, 58) + 0.1),
		rag: along.map((u) => 0.75 + 0.5 * noise(u / 3.2 + id * 9, 53) + 0.25 * noise(u / 1.3, 59))
	};
	waves.set(id, w);
	return w;
}
/** A point `s` metres out from the edge of the water, at a step of the shore. */
function put(line: Shore, i: number, s: number, g: Ink, first: boolean) {
	const a = i * 6,
		k = s <= 14 ? a : a + 2,
		f = s <= 14 ? (s + 6) / 20 : (s - 14) / 34,
		x = line[k] + (line[k + 2] - line[k]) * f,
		y = line[k + 1] + (line[k + 3] - line[k + 1]) * f;
	if (first) g.moveTo(x, y);
	else g.lineTo(x, y);
}
export interface Surf {
	edges: Edge[];
	glints: { x: number; y: number; long: number }[];
}
export interface SurfHour {
	/** The height of the waves (m) and how many have come. */
	waveM: number;
	turn: number;
	seconds: number;
	foam: string;
	pale: string;
	glint: string;
	shineX: number;
	shine: number;
}
export function surfOf(m: Panorama): Surf {
	const edges = m.shores.map((line): Edge => {
		const steps = line.length / 6,
			along = new Float32Array(steps);
		for (let i = 1; i < steps; i++) {
			const a = i * 6,
				metre = Math.max(0.05, Math.hypot(line[a] - line[a + 2], line[a + 1] - line[a + 3]) / 20);
			along[i] =
				along[i - 1] + Math.min(40, Math.hypot(line[a + 2] - line[a - 4], line[a + 3] - line[a - 3]) / metre);
		}
		return {
			line,
			steps,
			along,
			from: new Float32Array(steps),
			thick: new Float32Array(steps),
			waves: new Map()
		};
	});
	const glints: Surf['glints'] = [];
	for (let n = 0; n < 900 && glints.length < 170; n++) {
		const x = chance(n, 41) * m.width,
			y = m.eyeY + 2 + chance(n, 42) ** 1.5 * (398 - m.eyeY);
		for (const p of m.planes) {
			const v = (m.eyeY - y - m.lowest) / m.faceStep - p.r0,
				i = x / m.ridgeStep - p.i0;
			if (i < 0 || i >= p.ridge.length - 1 || v < 0 || m.eyeY - y > p.ridge[i | 0]) continue;
			const e =
				Math.round(clamp(x / m.faceStep - p.j0, 0, p.columns - 1)) * p.rows +
				Math.round(clamp(v, 0, p.rows - 1));
			if ((p.f.water?.[e] ?? 0) >= FULL.water && (p.f.shore?.[e] ?? 0) > 170)
				glints.push({ x, y, long: 1 + 7 * clamp((y - m.eyeY) / 170) * (0.5 + chance(n, 43)) });
			break;
		}
	}
	return { edges, glints };
}
/** How many waves are on their way at once. */
const WAVES = 3;
export function drawSurf(g: Ink, { edges, glints }: Surf, h: SurfHour) {
	const H = clamp(h.waveM, 0.15, 5),
		high = H ** 0.6,
		reach = Math.min(46, 9 + 15 * high),
		whole = Math.floor(h.turn),
		part = h.turn - whole;
	for (let i = 0; i < glints.length; i++) {
		const { x, y, long } = glints[i],
			a = Math.sin((h.seconds * (0.5 + 0.5 * chance(i, 44)) + chance(i, 45)) * TAU * 0.35);
		if (a <= 0.1) continue;
		const near = h.shine * Math.exp(-(((x - h.shineX) / (24 + long * 9)) ** 2));
		g.fillStyle = near > 0.12 ? h.glint : h.pale;
		g.globalAlpha = a * a * (0.16 + 0.75 * near);
		g.beginPath();
		g.ellipse(x + 2 * a, y, long * (0.6 + 0.4 * a), 0.3 + long * 0.07, 0, 0, TAU);
		g.fill();
	}
	for (const edge of edges) {
		const { line, steps } = edge,
			still = (edge.still ??= stillOf(edge)),
			from = edge.from,
			thick = edge.thick;
		/** A strip along the shore, `more` metres out of `from` and `times` as thick as `thick`, broken where it has no thickness. */
		const strip = (more: number, times: number) => {
			g.beginPath();
			for (let i = 0; i < steps;) {
				if (thick[i] <= 0.04) {
					i++;
					continue;
				}
				let j = i;
				do {
					put(line, j, from[j] + more, g, j === i);
				} while (++j < steps && thick[j] > 0.04);
				for (let k = j - 1; k >= i; k--) put(line, k, from[k] + more + times * thick[k], g, false);
				g.closePath();
				i = j;
			}
			g.fill();
		};
		for (let k = 0; k < WAVES; k++) {
			const way = (k + part) / WAVES,
				there = smooth(0, 0.35, way) * (1 - smooth(0.84, 1, way)),
				out = 1 + reach * (1 - way) ** 1.15,
				size = there * high * (0.55 + 1.5 * way),
				w = waveOf(edge, k - whole);
			for (let i = 0; i < steps; i++) {
				const p = w.piece[i] + 0.55 * way;
				from[i] = out + (2 + 0.1 * out) * w.bend[i] + 0.16 * out * w.sweep[i];
				thick[i] = p <= 0 ? 0 : size * Math.min(1, 2.2 * p) * w.rag[i];
			}
			g.fillStyle = h.pale;
			g.globalAlpha = 0.3 * there;
			strip(-0.4, 3.4);
			g.fillStyle = h.foam;
			g.globalAlpha = 0.5 * there;
			strip(0, 1.7);
			g.globalAlpha = 0.95 * there;
			strip(0, 1);
		}
		const climb = 3.2 * Math.min(1.5, high),
			lace = Math.sin(TAU * h.turn * 0.5);
		for (let i = 0; i < steps; i++) {
			from[i] = -0.6 - climb * (0.5 + 0.5 * Math.sin(TAU * h.turn + still.late[i])) - still.edge[i];
			thick[i] = 4.5 - from[i] + still.sheet[i];
		}
		g.globalAlpha = 0.3;
		g.fillStyle = h.pale;
		strip(0, 1);
		g.fillStyle = h.foam;
		for (let i = 0; i < steps; i++)
			thick[i] = 0.55 + 0.6 * high * (0.7 + 0.8 * (still.lace[i] + lace * still.lace2[i]));
		g.globalAlpha = 0.45;
		strip(0, 2.4);
		g.globalAlpha = 0.95;
		strip(0, 1);
	}
	g.globalAlpha = 1;
}
