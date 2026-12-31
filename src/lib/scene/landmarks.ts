// What a made-up beach is drawn with: a rock, parasols, and what a thing on the sand is given to be drawn. Heights and widths in the
// points of the scene. Pure but for the canvas.
import type { Coast, LandHour, Look, Tones } from './coast';
import { alpha, ellipse, halo, mix, type Ink } from './paint';

/** A step of an outline: a point, then one reached by one or two handles. */
type Step = readonly number[];
function outline(g: Ink, fill: string | CanvasGradient, steps: readonly Step[]) {
	g.beginPath();
	steps.forEach((s, i) => {
		if (s.length === 2) g[i ? 'lineTo' : 'moveTo'](s[0], s[1]);
		else if (s.length === 4) g.quadraticCurveTo(s[0], s[1], s[2], s[3]);
		else g.bezierCurveTo(s[0], s[1], s[2], s[3], s[4], s[5]);
	});
	g.closePath();
	g.fillStyle = fill;
	g.fill();
}
export function boulder(
	g: Ink,
	x: number,
	y: number,
	a: number,
	b: number,
	[colour, bright]: readonly [string, string],
	turn = 0
) {
	g.save();
	g.translate(x, y);
	g.rotate(turn);
	g.fillStyle = halo(g, -a * 0.25, -b * 0.55, a * 1.25, [
		[0, bright],
		[0.55, colour],
		[1, mix(colour, '#3a3038', 0.3)]
	]);
	ellipse(g, 0, 0, a, b);
	g.restore();
}

/** What a thing on the sand is given to be drawn. */
export interface SandSpot {
	c: Coast;
	look: Look;
	T: Tones;
	/** Points in a metre for what stands at this height of the drawing. */
	perM(y: number): number;
	/** A colour of its own, in the light of the moment. */
	tint(colour: string, share?: number): string;
	/** 1 in full day. */
	day: number;
}
export interface OnSand {
	/** Taken in when the season, the weather or the night sends everybody home. */
	folded?(h: LandHour): boolean;
	/** `h`: the hour, for what folds in part only. */
	draw(g: Ink, spot: SandSpot, h: LandHour): void;
}
/** The months of a beach with tents and parasols. */
const season = (month: number) => month >= 5 && month <= 9;

/** Parasols, each at a share of the width and a height of the drawing, with its colour. */
export const parasolsAt = (places: readonly (readonly [number, number, string])[]): OnSand => ({
	folded: ({ weather: w, light, month }) =>
		!season(month) || w.rain > 0 || w.snow > 0 || w.windKmh > 45 || light.night > 0.5,
	draw(g, { look, T, perM, tint }) {
		for (const [share, y, colour] of places) {
			const x = look.W * share,
				size = perM(y);
			if (y < look.shore(x) + 4) continue;
			g.save();
			g.translate(x, y);
			g.scale(size, size);
			g.fillStyle = alpha(T.near, 0.2);
			ellipse(g, 0.5, 0, 1.15, 0.16);
			g.strokeStyle = tint('#ffffff', 0.7);
			g.lineWidth = 0.07;
			g.beginPath();
			g.moveTo(0, 0);
			g.lineTo(0.14, -2.1);
			g.stroke();
			g.rotate(0.07);
			outline(g, tint(colour, 0.8), [
				[-1.15, -1.6],
				[0, -3.05, 1.15, -1.6],
				[0, -1.85, -1.15, -1.6]
			]);
			g.restore();
		}
	}
});
/** Les Sables-d'Olonne. */
