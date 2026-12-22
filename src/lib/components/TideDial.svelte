<script lang="ts">
	// Why the tides are great or small: the Earth seen from above its North Pole, turning in the two bulges of water the Moon and
	// the Sun pull. The Sun is always on the left; the Moon goes round in a month, and the bulges add up when it is in line with it.
	// The bulges are drawn far larger than they are, and distances are not to scale.
	import { MOON_MEAN_KM, moonPhase, moonSun, SUN_SHARE } from '#lib/moonSun.js';
	import { translator, type Lang } from '#lib/i18n.js';

	let {
		lang,
		t,
		lon
	}: {
		lang: Lang;
		/** The instant shown (epoch seconds). */
		t: number;
		/** The longitude of the place marked on the Earth. */
		lon: number;
	} = $props();
	const tr = $derived(translator(lang));

	const W = 190;
	const C = W / 2 + 8;
	const EARTH = 24;
	const TAU = 2 * Math.PI;
	const SUN = Math.PI;

	const sky = $derived(moonSun(t));
	const moonAt = $derived(SUN + (sky.elongation * Math.PI) / 180);
	const at = (r: number, a: number) => [C + r * Math.cos(a), C - r * Math.sin(a)];
	const bulges = $derived.by(() => {
		const moon = (MOON_MEAN_KM / sky.moonKm) ** 3;
		// The height the pull gives the water at an angle: two bulges in line with each body.
		const pull = (a: number) => (3 * Math.cos(a) ** 2 - 1) / 2;
		let d = '';
		for (let i = 0; i < 72; i++) {
			const a = (i / 72) * TAU;
			const r = EARTH + 11 + 9.5 * (moon * pull(a - moonAt) + SUN_SHARE * pull(a - SUN));
			d += `${i ? 'L' : 'M'}${at(r, a)
				.map((v) => v.toFixed(1))
				.join(' ')}`;
		}
		return `${d}Z`;
	});
	// Noon is the side of the Sun; the Earth turns the way the Moon goes round.
	const here = $derived(at(EARTH, SUN + (((t / 3600 + lon / 15) % 24) / 24 - 0.5) * TAU));
	const moon = $derived(at(62 + ((sky.moonKm - MOON_MEAN_KM) / 25_000) * 9, moonAt));
</script>

<svg
	viewBox="0 14 {W} 178"
	role="img"
	aria-label={tr('tide.why.dial', { phase: tr(`tide.moon.${moonPhase(sky.elongation)}`) })}
>
	<circle class="orbit" cx={C} cy={C} r="62" />
	<path class="water" d={bulges} />
	<circle class="earth" cx={C} cy={C} r={EARTH} />
	<path class="night" d="M{C} {C - EARTH}A{EARTH} {EARTH} 0 0 1 {C} {C + EARTH}Z" />
	<circle class="here" cx={here[0]} cy={here[1]} r="4.5" />
	<g class="sun" transform="translate(15 {C})">
		<circle r="10" cx="-3" />
		{#each [-26, 0, 26] as turn (turn)}<path d="M11 0L18 0" transform="rotate({turn} -6 0)" />{/each}
	</g>
	<circle class="moon" cx={moon[0]} cy={moon[1]} r="7.5" />
</svg>

<style>
	svg {
		display: block;
		width: 100%;
		height: auto;
	}
	.orbit {
		fill: none;
		stroke: var(--muted);
		stroke-opacity: 0.6;
		stroke-dasharray: 2 4;
	}
	.water {
		fill: var(--tide-water);
		fill-opacity: 0.9;
	}
	.earth {
		fill: var(--tide-earth);
	}
	.night {
		fill: #000;
		fill-opacity: 0.38;
	}
	.here {
		fill: var(--tide-here);
		stroke: var(--surface);
		stroke-width: 1.5;
	}
	.sun circle {
		fill: #ffc94d;
	}
	.sun path {
		stroke: #ffc94d;
		stroke-width: 2.4;
		stroke-linecap: round;
	}
	.moon {
		fill: var(--tide-moon);
		stroke: var(--surface);
		stroke-width: 2;
	}
</style>
