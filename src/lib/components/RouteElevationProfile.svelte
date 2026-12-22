<script lang="ts">
	import { number } from '#lib/format.js';
	import { translator, type Key, type Lang } from '#lib/i18n.js';
	import type { RoutePoint3D, RouteSample } from '#lib/route.js';
	import type { HikingSampleEvaluation } from '#lib/routeHiking.js';

	type ProfileColorMode = 'risk' | 'windchill' | 'sun' | 'time';

	let {
		lang,
		points,
		samples,
		evaluations,
		stats,
		colorMode,
		selectedIndex,
		onmode,
		onselect
	}: {
		lang: Lang;
		points: readonly RoutePoint3D[];
		samples: readonly RouteSample[];
		evaluations: readonly HikingSampleEvaluation[];
		stats: { ascentM: number; descentM: number; minEleM: number | null; maxEleM: number | null };
		colorMode: ProfileColorMode;
		selectedIndex: number | null;
		onmode: (m: ProfileColorMode) => void;
		onselect: (sampleIndex: number) => void;
	} = $props();

	const tr = $derived(translator(lang));

	const W = 420;
	const H = 136;
	const PAD_L = 40;
	const PAD_R = 12;
	const PAD_T = 14;
	const PAD_B = 22;
	const PW = W - PAD_L - PAD_R;
	const PH = H - PAD_T - PAD_B;

	const totalDistM = $derived(Math.max(1, points.at(-1)?.distM ?? 1));
	const yMin = $derived(stats.minEleM !== null ? Math.floor(stats.minEleM / 50) * 50 : 0);
	const yMax = $derived(
		stats.maxEleM !== null ? Math.max(yMin + 100, Math.ceil(stats.maxEleM / 50) * 50) : 100
	);

	function xAt(distM: number): number {
		return PAD_L + (Math.max(0, Math.min(totalDistM, distM)) / totalDistM) * PW;
	}
	function yAt(eleM: number): number {
		return PAD_T + PH - ((eleM - yMin) / Math.max(1, yMax - yMin)) * PH;
	}

	function segmentColor(ev: HikingSampleEvaluation | undefined, frac: number): string {
		if (colorMode === 'risk') {
			if (!ev || ev.risk === 'unknown') return '#64748b';
			if (ev.risk === 'high') return '#dc2626';
			if (ev.risk === 'moderate') return '#d97706';
			return '#16a34a';
		}
		if (colorMode === 'windchill') {
			const wc = ev?.windChillC ?? ev?.tempC ?? null;
			if (wc === null) return '#64748b';
			if (wc <= -10) return '#6d28d9';
			if (wc <= -4) return '#2563eb';
			if (wc <= 5) return '#0891b2';
			if (wc <= 18) return '#16a34a';
			return '#ea580c';
		}
		if (colorMode === 'sun') {
			if (!ev) return '#64748b';
			if (!ev.sun.flatLit) return '#312e81';
			if (ev.sun.inShadow === true) return '#3b82f6';
			return '#f59e0b';
		}
		// Progression along route duration
		const hue = Math.round(170 + frac * 80);
		return `hsl(${hue} 70% 45%)`;
	}

	const validPoints = $derived(
		points.filter((p): p is RoutePoint3D & { eleM: number } => p.eleM !== null && Number.isFinite(p.eleM))
	);

	const areaPath = $derived.by(() => {
		if (validPoints.length < 2) return '';
		const step = Math.max(1, Math.floor(validPoints.length / 180));
		const pts: string[] = [];
		for (let i = 0; i < validPoints.length; i += step) {
			pts.push(`${xAt(validPoints[i].distM).toFixed(1)},${yAt(validPoints[i].eleM).toFixed(1)}`);
		}
		const last = validPoints[validPoints.length - 1];
		pts.push(`${xAt(last.distM).toFixed(1)},${yAt(last.eleM).toFixed(1)}`);
		return `M${xAt(validPoints[0].distM).toFixed(1)},${(PAD_T + PH).toFixed(1)} L${pts.join(' L')} L${xAt(last.distM).toFixed(1)},${(PAD_T + PH).toFixed(1)} Z`;
	});

	const evalByIndex = $derived(new Map(evaluations.map((e) => [e.index, e])));

	const coloredSegments = $derived.by(() => {
		if (samples.length < 2) return [];
		const segs: { d: string; color: string }[] = [];
		for (let i = 0; i < samples.length - 1; i++) {
			const a = samples[i];
			const b = samples[i + 1];
			if (a.eleM === null || b.eleM === null) continue;
			const d = `M${xAt(a.distM).toFixed(1)},${yAt(a.eleM).toFixed(1)} L${xAt(b.distM).toFixed(1)},${yAt(b.eleM).toFixed(1)}`;
			const ev = evalByIndex.get(a.index);
			segs.push({ d, color: segmentColor(ev, i / Math.max(1, samples.length - 1)) });
		}
		return segs;
	});

	const iso0M = $derived.by((): number | null => {
		const vals = evaluations
			.map((e) => e.freezingLevelM)
			.filter((v): v is number => v !== null && v !== undefined && Number.isFinite(v))
			.sort((a, b) => a - b);
		if (vals.length === 0) return null;
		return Math.round(vals[Math.floor(vals.length / 2)]);
	});

	const showIso0 = $derived(iso0M !== null && iso0M >= yMin - 100 && iso0M <= yMax + 100);

	const activeEval = $derived.by(() => {
		if (selectedIndex !== null) {
			const ev = evalByIndex.get(selectedIndex);
			const s = samples.find((x) => x.index === selectedIndex);
			if (ev && s) return { sample: s, ev };
		}
		return null;
	});

	function formatClock(unixS: number): string {
		return new Intl.DateTimeFormat(lang === 'fr' ? 'fr-FR' : 'en-GB', {
			hour: '2-digit',
			minute: '2-digit'
		}).format(new Date(unixS * 1000));
	}
</script>

{#if stats.minEleM !== null && stats.maxEleM !== null && validPoints.length >= 2}
	<section class="profile-box" aria-labelledby="route-profile-title" data-testid="route-elevation-profile">
		<div class="profile-head">
			<div>
				<h3 id="route-profile-title" class="eyebrow">{tr('route.hiking.profileTitle')}</h3>
				<p class="small data muted">
					+{stats.ascentM} m / −{stats.descentM} m · {Math.round(stats.minEleM)}–{Math.round(stats.maxEleM)} m
				</p>
			</div>
			<div class="mode-chips" role="radiogroup" aria-label={tr('route.hiking.profileTitle')}>
				{#each ['risk', 'windchill', 'sun', 'time'] as const as m (m)}
					<button
						type="button"
						role="radio"
						class="chip mini-chip"
						aria-checked={colorMode === m}
						data-testid="route-profile-mode-{m}"
						onclick={() => onmode(m)}
					>
						{tr(`route.hiking.mode.${m}` as Key)}
					</button>
				{/each}
			</div>
		</div>

		<svg
			class="profile-svg"
			viewBox="0 0 {W} {H}"
			role="img"
			aria-label="{tr('route.hiking.profileTitle')} (+{stats.ascentM} m / -{stats.descentM} m)"
		>
			<!-- Grid lines -->
			{#each [yMin, Math.round((yMin + yMax) / 2), yMax] as g (g)}
				<line
					x1={PAD_L}
					y1={yAt(g)}
					x2={W - PAD_R}
					y2={yAt(g)}
					stroke="var(--line)"
					stroke-width="0.7"
					stroke-dasharray="2 2"
				/>
				<text x={PAD_L - 4} y={yAt(g) + 3} text-anchor="end" class="svg-tick">{g}</text>
			{/each}

			<!-- Soft area fill -->
			{#if areaPath}
				<path d={areaPath} fill="var(--accent-soft)" opacity="0.55" />
			{/if}

			<!-- Iso 0 °C reference line -->
			{#if showIso0 && iso0M !== null}
				<line
					x1={PAD_L}
					y1={yAt(Math.max(yMin, Math.min(yMax, iso0M)))}
					x2={W - PAD_R}
					y2={yAt(Math.max(yMin, Math.min(yMax, iso0M)))}
					stroke="#0284c7"
					stroke-width="1.2"
					stroke-dasharray="4 3"
				/>
				<text
					x={W - PAD_R - 2}
					y={yAt(Math.max(yMin, Math.min(yMax, iso0M))) - 3}
					text-anchor="end"
					class="svg-iso"
				>
					{tr('route.hiking.iso0', { m: iso0M })}
				</text>
			{/if}

			<!-- Colored segments -->
			{#each coloredSegments as seg, k (k)}
				<path d={seg.d} fill="none" stroke={seg.color} stroke-width="2.6" stroke-linecap="round" />
			{/each}

			<!-- Clickable sample markers -->
			{#each samples as s, k (s.index)}
				{#if s.eleM !== null}
					{@const ev = evalByIndex.get(s.index)}
					{@const isSelected = selectedIndex === s.index}
					<circle
						cx={xAt(s.distM)}
						cy={yAt(s.eleM)}
						r={isSelected ? 5 : 3.2}
						fill={segmentColor(ev, k / Math.max(1, samples.length - 1))}
						stroke={isSelected ? 'var(--ink)' : 'var(--surface)'}
						stroke-width={isSelected ? 2 : 1.2}
						role="button"
						tabindex="0"
						data-testid="route-profile-stop-{s.index}"
						aria-label="{number(lang, s.distM / 1000, 1)} km, {Math.round(s.eleM)} m"
						onclick={() => onselect(s.index)}
						onkeydown={(e) => {
							if (e.key === 'Enter' || e.key === ' ') {
								e.preventDefault();
								onselect(s.index);
							}
						}}
						style="cursor:pointer"
					/>
				{/if}
			{/each}

			<!-- X-axis distance ticks -->
			<text x={PAD_L} y={H - 5} text-anchor="start" class="svg-tick">0 km</text>
			<text x={PAD_L + PW / 2} y={H - 5} text-anchor="middle" class="svg-tick">
				{number(lang, totalDistM / 2000, 1)} km
			</text>
			<text x={W - PAD_R} y={H - 5} text-anchor="end" class="svg-tick">
				{number(lang, totalDistM / 1000, 1)} km
			</text>
		</svg>

		{#if activeEval}
			<p class="small data profile-readout" data-testid="route-profile-readout">
				<strong>{formatClock(activeEval.ev.t)}</strong>
				· {number(lang, activeEval.sample.distM / 1000, 1)} km
				{#if activeEval.sample.eleM !== null}· {Math.round(activeEval.sample.eleM)} m{/if}
				{#if activeEval.ev.tempC !== null}· {number(lang, activeEval.ev.tempC, 0)} °C{/if}
				{#if activeEval.ev.windChillC !== null && activeEval.ev.windChillC !== activeEval.ev.tempC}
					· {tr('route.hiking.windChill', { t: number(lang, activeEval.ev.windChillC, 0) })}
				{/if}
				{#if activeEval.ev.gustKmh !== null}· {Math.round(activeEval.ev.gustKmh)} km/h{/if}
				{#if activeEval.ev.rainMmH !== null && activeEval.ev.rainMmH > 0}
					· {number(lang, activeEval.ev.rainMmH, 1)} mm/h
				{/if}
				{#if activeEval.ev.sun.topoLit !== null}
					· {#if !activeEval.ev.sun.flatLit}{tr(
							'route.hiking.sunNight'
						)}{:else if activeEval.ev.sun.inShadow}{tr('route.hiking.sunShadow')}{:else}{tr(
							'route.hiking.sunLit'
						)}{/if}
				{/if}
				{#if activeEval.ev.sxClass === 'sheltered' && activeEval.ev.sxUpwindDeg !== null}
					· {tr('route.hiking.sxSheltered', { deg: number(lang, activeEval.ev.sxUpwindDeg, 0) })}
				{:else if activeEval.ev.sxClass === 'exposed' && activeEval.ev.sxUpwindDeg !== null}
					· {tr('route.hiking.sxExposed', { deg: number(lang, activeEval.ev.sxUpwindDeg, 0) })}
				{/if}
				{#if activeEval.ev.coldPoolActive}
					· {tr('route.hiking.coldPool')}
				{/if}
			</p>
		{/if}
	</section>
{/if}

<style>
	.profile-box {
		display: flex;
		flex-direction: column;
		gap: 6px;
		padding-top: 10px;
		border-top: 1px solid var(--line);
	}
	.profile-head {
		display: flex;
		flex-wrap: wrap;
		justify-content: space-between;
		align-items: flex-start;
		gap: 6px;
	}
	.mode-chips {
		display: flex;
		flex-wrap: wrap;
		gap: 4px;
	}
	.profile-svg {
		width: 100%;
		height: auto;
		display: block;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--bg);
	}
	.svg-tick {
		font-size: 9px;
		fill: var(--muted);
		font-variant-numeric: tabular-nums;
	}
	.svg-iso {
		font-size: 9px;
		font-weight: 600;
		fill: #0284c7;
	}
	.profile-readout {
		margin: 0;
		padding: 4px 6px;
		border-radius: var(--radius);
		background: var(--bg);
		border: 1px solid var(--line);
	}
</style>
