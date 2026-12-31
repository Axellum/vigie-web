// How the Android app lights its drawings of the mountains, until it has the views of `place/`: the figures of `reference.test.ts` come
// from here, and nothing of the site is drawn with it.
import type { Moment, MountainColours, Position } from './light';
import { clamp, lerp, turnFrom } from './paint';
import type { Lighting, Mountain } from './relief';
import { TURN } from './sky';

/** The top of what the village covers, in points. */
export const VILLAGE_TOP = 240;
/** The lowest height of the drawing snow turns to rain at: its last flakes stop where the village starts. */
export const TURN_LOWEST = VILLAGE_TOP - TURN;

/** The light keeps its real side; when the sun faces the eye it is drawn aside, so that the faces can still be told apart. */
function lampOf(m: Mountain, moment: Moment): Position {
	if (moment.light.night > 0.5) return { azimuth: m.azimuth - 95, height: 30 };
	const off = turnFrom(m.azimuth, moment.sun.azimuth);
	const aside = Math.abs(off) < 100 ? Math.sign(off || 1) * Math.min(100, 30 + Math.abs(off) * 1.35) : off;
	return { azimuth: m.azimuth + aside, height: Math.max(moment.sun.height, 20) };
}
export function lightingOf(
	m: Mountain,
	moment: Moment,
	colours: MountainColours,
	snowFromM: number | null
): Lighting {
	const { night, grey } = moment.light,
		h = moment.sun.height;
	return {
		colours,
		lamp: lampOf(m, moment),
		shade: 0.48 + 0.2 * grey,
		// At sunrise and sunset the light only reaches the tops.
		sunAboveM: night <= 0.5 && h < 7 ? lerp(m.highM - 40, m.lowM - 100, clamp((h + 1.5) / 7.5) ** 0.7) : 0,
		snowFromM,
		mist: (0.75 + 0.25 * grey) * (moment.weather.fog ? 1.6 : 1),
		haze: 0.55 + 0.35 * grey
	};
}
