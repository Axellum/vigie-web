<script lang="ts">
	import Credits from './Credits.svelte';
	import { calendarDay, number, clockOf } from '#lib/format.js';
	import { translator, type Key, type Lang } from '#lib/i18n.js';
	import { CARDINALS } from '#lib/langRules.js';
	import {
		decodeHorizonB64,
		difficultyBadge,
		difficultyColor,
		scoreColor,
		SKI_HOURS,
		type SkiColorMode,
		type SkiDifficulty,
		type SkierLevel,
		type SkiExposureClass,
		type SkiForecastDay,
		type SkiHourRange,
		type SkiPisteEvaluation,
		type SkiPistesAreaData,
		type SkiSnowState
	} from '#lib/skiPistes.js';

	let {
		lang,
		area,
		evaluations,
		days,
		selectedDayIdx,
		selectedHour,
		colorMode,
		skierLevel,
		waitMin,
		selectedPisteId,
		terrain3d,
		weatherAttribution = null,
		hasWeather = false,
		onselectday,
		onselecthour,
		oncolormode,
		onlevel,
		onwait,
		onselectpiste,
		ontoggle3d,
		onclose
	}: {
		lang: Lang;
		area: SkiPistesAreaData;
		evaluations: SkiPisteEvaluation[];
		days: SkiForecastDay[];
		selectedDayIdx: number;
		selectedHour: number;
		colorMode: SkiColorMode;
		skierLevel: SkierLevel;
		waitMin: number;
		selectedPisteId: string | null;
		terrain3d: boolean;
		weatherAttribution?: string | null;
		hasWeather?: boolean;
		onselectday: (idx: number) => void;
		onselecthour: (hour: number) => void;
		oncolormode: (mode: SkiColorMode) => void;
		onlevel: (level: SkierLevel) => void;
		onwait: (min: number) => void;
		onselectpiste: (id: string | null) => void;
		ontoggle3d: () => void;
		onclose: () => void;
	} = $props();

	const tr = $derived(translator(lang));
	const selectedEval = $derived(
		selectedPisteId ? (evaluations.find((ev) => ev.piste.id === selectedPisteId) ?? null) : null
	);
	const selectedHourScore = $derived(
		selectedEval ? (selectedEval.hours.find((h) => h.hour === selectedHour) ?? null) : null
	);

	const summary = $derived.by(() => {
		let best = 0;
		let caution = 0;
		let avoid = 0;
		const scored: { ev: SkiPisteEvaluation; score: number }[] = [];
		for (const ev of evaluations) {
			const hs = ev.hours.find((h) => h.hour === selectedHour);
			if (!hs || hs.score === null) continue;
			scored.push({ ev, score: hs.score });
			if (hs.score >= 76) best++;
			else if (hs.score >= 45) caution++;
			else avoid++;
		}
		scored.sort((a, b) => b.score - a.score);
		const avoidList = [...scored].reverse().filter((x) => x.score < 45);
		return {
			best,
			caution,
			avoid,
			topBest: scored.slice(0, 3),
			topAvoid: avoidList.slice(0, 3)
		};
	});

	function diffLabel(d: SkiDifficulty | null): string {
		const key = `ski.pistes.difficulty.${d ?? 'unknown'}` as Key;
		return tr(key);
	}
	/** How many runs of each colour of the signs of the slopes, from the easiest. */
	const legend = $derived.by(() => {
		const byColor = new Map<string, { label: string; color: string; n: number }>();
		for (const d of [
			'novice',
			'easy',
			'intermediate',
			'advanced',
			'expert',
			'freeride',
			'extreme',
			null
		] as const) {
			const n = area.pistes.filter((p) => p.difficulty === d).length;
			if (!n) continue;
			const color = difficultyColor(d);
			const known = byColor.get(color);
			if (known) known.n += n;
			else byColor.set(color, { label: diffLabel(d), color, n });
		}
		return [...byColor.values()];
	});
	/** The colour of a run drawn on the card: a black one takes that of the text, which shows on a dark card too. */
	const inkOf = (d: SkiDifficulty | null) =>
		d === 'advanced' || d === 'expert' ? 'currentColor' : difficultyColor(d);
	function exposureLabel(exp: SkiExposureClass): string {
		return tr(`ski.pistes.exposure.${exp}` as Key);
	}
	function snowLabel(state: SkiSnowState): string {
		return tr(`ski.pistes.snow.${state}` as Key);
	}
	function pisteTitle(ev: SkiPisteEvaluation): string {
		return ev.piste.name ?? ev.piste.ref ?? tr('ski.pistes.unnamed');
	}
	function formatRanges(ranges: SkiHourRange[]): string {
		if (!ranges.length) return tr('ski.pistes.noneHours');
		return ranges
			.map((r) => (r.start === r.end ? `${r.start}\u00a0h` : `${r.start}\u00a0h–${r.end}\u00a0h`))
			.join(', ');
	}

	const profileSvg = $derived.by(() => {
		const pts = selectedEval?.piste.profile ?? [];
		if (pts.length < 2) return null;
		const w = 280;
		const h = 60;
		const pad = 2;
		const maxD = Math.max(1, pts[pts.length - 1][0]);
		const eles = pts.map((p) => p[1]);
		const minE = Math.min(...eles);
		const maxE = Math.max(...eles);
		const spanE = Math.max(10, maxE - minE);
		const coords = pts.map(([d, e]) => {
			const x = pad + (d / maxD) * (w - pad * 2);
			const y = h - pad - ((e - minE) / spanE) * (h - pad * 2);
			return `${x.toFixed(1)},${y.toFixed(1)}`;
		});
		const areaPath = `M${pad},${h - pad} L${coords.join(' L')} L${w - pad},${h - pad} Z`;
		return { w, h, line: coords.join(' '), areaPath };
	});

	const horizonSvg = $derived.by(() => {
		if (!selectedEval) return null;
		const hz = decodeHorizonB64(selectedEval.piste.horizonB64.mid);
		const w = 280;
		const h = 78;
		const padL = 6;
		const padR = 6;
		const padT = 8;
		const padB = 16;
		const maxEl = 50;
		const plotW = w - padL - padR;
		const plotH = h - padT - padB;
		const points: string[] = [];
		for (let i = 0; i < hz.length; i++) {
			const az = i * 2;
			const x = padL + (az / 360) * plotW;
			const el = Math.min(maxEl, Math.max(0, hz[i]));
			const y = padT + plotH - (el / maxEl) * plotH;
			points.push(`${x.toFixed(1)},${y.toFixed(1)}`);
		}
		const areaPath = `M${padL},${padT + plotH} L${points.join(' L')} L${padL + plotW},${padT + plotH} Z`;
		const sunAz = selectedHourScore?.sunAzDeg ?? null;
		const sunEl = selectedHourScore?.sunElevDeg ?? null;
		const sunPt =
			sunAz !== null && sunEl !== null && sunEl > -2
				? {
						x: padL + ((((sunAz % 360) + 360) % 360) / 360) * plotW,
						y: padT + plotH - (Math.min(maxEl, Math.max(0, sunEl)) / maxEl) * plotH,
						lit: (selectedHourScore?.sunFrac ?? 0) > 0
					}
				: null;
		return { w, h, padT, plotH, padL, plotW, areaPath, sunPt };
	});

	const credits = $derived([area.attribution, weatherAttribution]);
</script>

<article class="pistes-panel" data-testid="ski-pistes-panel">
	<header class="panel-head">
		<div class="head-titles">
			<h2>{area.name}</h2>
			<p class="muted small data">
				{tr('ski.pistes.counts', { pistes: area.pisteCount, lifts: area.liftCount })}
			</p>
		</div>
		<div class="head-actions">
			<button
				type="button"
				class="pill-btn toggle-3d"
				class:active={terrain3d}
				data-testid="ski-3d-toggle"
				aria-pressed={terrain3d}
				onclick={ontoggle3d}
			>
				{tr('ski.pistes.toggle3d')}
			</button>
			<button
				type="button"
				class="close-btn"
				data-testid="ski-pistes-close"
				aria-label={tr('shell.close')}
				onclick={onclose}
			>
				<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 4l8 8M12 4l-8 8" /></svg>
			</button>
		</div>
	</header>

	{#if selectedEval}
		{@const piste = selectedEval.piste}
		<section class="inspector" data-testid="ski-piste-inspector">
			<div class="inspector-head">
				<h3>{pisteTitle(selectedEval)}</h3>
				<span
					class="diff-badge"
					style:background={difficultyBadge(piste.difficulty).back}
					style:color={difficultyBadge(piste.difficulty).ink}
				>
					{diffLabel(piste.difficulty)}
				</span>
			</div>

			<figure class="profile" data-testid="ski-piste-profile">
				<figcaption class="ends data">
					<span
						><span class="muted tiny">{tr('ski.pistes.top')}</span>
						<strong>{number(lang, piste.topM, 0)}&nbsp;m</strong></span
					>
					<span
						><span class="muted tiny">{tr('ski.pistes.bottom')}</span>
						<strong>{number(lang, piste.botM, 0)}&nbsp;m</strong></span
					>
				</figcaption>
				{#if profileSvg}
					<svg
						viewBox="0 0 {profileSvg.w} {profileSvg.h}"
						preserveAspectRatio="none"
						role="img"
						aria-label={tr('ski.pistes.profileTitle')}
					>
						<path d={profileSvg.areaPath} fill={inkOf(piste.difficulty)} opacity="0.14" />
						<polyline
							points={profileSvg.line}
							class="chart-line"
							vector-effect="non-scaling-stroke"
							stroke={inkOf(piste.difficulty)}
						/>
					</svg>
				{/if}
			</figure>

			<div class="stats-grid data">
				<div>
					<span class="muted tiny">{tr('ski.pistes.drop')}</span>
					<strong>{number(lang, piste.dropM, 0)}&nbsp;m</strong>
				</div>
				<div>
					<span class="muted tiny">{tr('ski.pistes.length')}</span>
					<strong>
						{piste.length3dM < 1000
							? `${number(lang, piste.length3dM, 0)}\u00a0m`
							: `${number(lang, piste.length3dM / 1000, 1)}\u00a0km`}
					</strong>
				</div>
				<div>
					<span class="muted tiny">{tr('ski.pistes.slope')}</span>
					<strong>{number(lang, piste.avgSlopeDeg, 0)}°</strong>
					<span class="muted tiny"
						>{tr('ski.pistes.slopeMax', { deg: number(lang, piste.maxSlopeDeg, 0) })}</span
					>
				</div>
			</div>
			<button type="button" class="link-btn" onclick={() => onselectpiste(null)}>
				← {tr('ski.pistes.backToList')}
			</button>
		</section>
	{:else}
		<!-- The runs drawn in another colour than that of their signs: this key would lie. -->
		{#if colorMode === 'difficulty'}
			<ul class="legend small" aria-label={tr('ski.pistes.mode.difficulty')}>
				{#each legend as { label, color, n } (label)}
					<li>
						<span class="dot" style:background={color}></span>{label} <span class="muted data">{n}</span>
					</li>
				{/each}
			</ul>
		{/if}
		<p class="small hint">{tr('ski.pistes.selectHint')}</p>
	{/if}
	<!-- Never in the folded part: nothing here says that a run is open. -->
	<p class="muted tiny unknown" data-testid="ski-pistes-open-unknown">{tr('ski.pistes.statusUnknown')}</p>

	<details class="more" data-testid="ski-pistes-more">
		<summary class="small">{tr('ski.pistes.more')}</summary>
		<div class="more-body">
			{#if days.length > 1}
				<div class="day-row" role="group" aria-label={tr('ski.pistes.dayLabel')}>
					{#each days as d, i (d.date)}
						<button
							type="button"
							class="pill-btn"
							class:active={i === selectedDayIdx}
							onclick={() => onselectday(i)}
						>
							{calendarDay(lang, d.date)}
						</button>
					{/each}
				</div>
			{/if}

			<section class="controls-box">
				<label class="slider-row">
					<span class="small strong"
						>{tr('ski.pistes.hourLabel')} · <strong class="data">{selectedHour}&nbsp;h</strong></span
					>
					<input
						type="range"
						min="9"
						max="17"
						step="1"
						value={selectedHour}
						data-testid="ski-hour-slider"
						oninput={(e) => onselecthour(Number((e.currentTarget as HTMLInputElement).value))}
					/>
				</label>

				<div class="control-grid">
					<label class="field">
						<span class="muted small">{tr('ski.pistes.colorMode')}</span>
						<select
							data-testid="ski-color-mode"
							value={colorMode}
							onchange={(e) => oncolormode((e.currentTarget as HTMLSelectElement).value as SkiColorMode)}
						>
							<option value="score">{tr('ski.pistes.mode.score')}</option>
							<option value="snow">{tr('ski.pistes.mode.snow')}</option>
							<option value="sun">{tr('ski.pistes.mode.sun')}</option>
							<option value="aspect">{tr('ski.pistes.mode.aspect')}</option>
							<option value="difficulty">{tr('ski.pistes.mode.difficulty')}</option>
						</select>
					</label>
					<label class="field">
						<span class="muted small">{tr('ski.pistes.level')}</span>
						<select
							data-testid="ski-level-select"
							value={skierLevel}
							onchange={(e) => onlevel((e.currentTarget as HTMLSelectElement).value as SkierLevel)}
						>
							<option value="beginner">{tr('ski.pistes.level.beginner')}</option>
							<option value="intermediate">{tr('ski.pistes.level.intermediate')}</option>
							<option value="advanced">{tr('ski.pistes.level.advanced')}</option>
							<option value="expert">{tr('ski.pistes.level.expert')}</option>
						</select>
					</label>
				</div>

				<label class="slider-row compact">
					<span class="muted small">{tr('ski.pistes.waitMin')} · <span class="data">{waitMin} min</span></span
					>
					<input
						type="range"
						min="0"
						max="20"
						step="1"
						value={waitMin}
						data-testid="ski-wait-slider"
						oninput={(e) => onwait(Number((e.currentTarget as HTMLInputElement).value))}
					/>
				</label>
			</section>

			{#if !hasWeather}
				<p class="muted small note-banner">{tr('ski.pistes.noWeather')}</p>
			{/if}

			{#if selectedEval}
				<p class="small muted">
					{tr('ski.pistes.exposure')}{tr('sep.colon')}
					{exposureLabel(selectedEval.piste.exposureClass)}
				</p>
				<div class="ranges-row small">
					<p>
						<strong>{tr('ski.pistes.bestHours')}{tr('sep.colon')}</strong>
						<span class="best-text">{formatRanges(selectedEval.bestHours)}</span>
					</p>
					<p>
						<strong>{tr('ski.pistes.avoidHours')}{tr('sep.colon')}</strong>
						<span class="avoid-text">{formatRanges(selectedEval.avoidHours)}</span>
					</p>
				</div>

				<div class="hour-bars" role="group" aria-label={tr('ski.pistes.hourLabel')}>
					{#each SKI_HOURS as h (h)}
						{@const hs = selectedEval.hours.find((x) => x.hour === h)}
						{@const sc = hs?.score ?? null}
						<button
							type="button"
							class="hour-bar-btn"
							class:active={h === selectedHour}
							onclick={() => onselecthour(h)}
							aria-label={sc !== null ? `${h}\u00a0h: ${sc}` : `${h}\u00a0h`}
						>
							<span class="bar-track">
								<span
									class="bar-fill"
									style:height="{sc !== null ? Math.max(8, sc) : 10}%"
									style:background={scoreColor(sc)}
								></span>
							</span>
							<span class="bar-score data">{sc ?? ''}</span>
							<span class="bar-hour data">{lang === 'fr' ? clockOf(lang, h) : `${h}h`}</span>
						</button>
					{/each}
				</div>

				{#if selectedHourScore && selectedHourScore.score !== null}
					<div class="conditions-box small">
						<p class="strong">{snowLabel(selectedHourScore.snowState)}</p>
						<p class="muted">
							{#if selectedHourScore.tempMidC !== null}
								{tr('ski.pistes.tempMid')}{tr('sep.colon')}
								<strong class="data">{number(lang, selectedHourScore.tempMidC, 0)} °C</strong> ·
							{/if}
							{#if selectedHourScore.iso0M !== null}
								{tr('ski.pistes.iso0')}{tr('sep.colon')} <span class="data">{selectedHourScore.iso0M} m</span>
								{#if selectedHourScore.isoSource === 'estimated'}({tr('ski.pistes.isoEstimated')}){/if}
							{/if}
						</p>
						<p class="muted">
							{#if selectedHourScore.sunFrac !== null}
								{tr('ski.pistes.sun')}{tr('sep.colon')}
								<span class="data">{Math.round(selectedHourScore.sunFrac * 100)} %</span> ·
							{/if}
							{#if selectedHourScore.effWindKmh !== null}
								{tr('ski.pistes.wind')}{tr('sep.colon')}
								<span class="data">{number(lang, selectedHourScore.effWindKmh, 0)} km/h</span>
								{#if selectedHourScore.windSx !== null}
									({selectedHourScore.windSx >= 3
										? tr('ski.pistes.windSxSheltered')
										: selectedHourScore.windSx <= -3
											? tr('ski.pistes.windSxExposed')
											: '±'})
								{/if}
							{/if}
						</p>
					</div>
				{/if}

				<div class="cycle-box small">
					<p class="strong">{tr('ski.pistes.cycle')}</p>
					<p class="data">
						{tr('ski.pistes.descent')}{tr('sep.colon')}
						{number(lang, selectedEval.cycle.descentMin, 1)} min ({number(
							lang,
							selectedEval.cycle.speedKmh,
							0
						)} km/h)
					</p>
					{#if selectedEval.cycle.ascentMin !== null && selectedEval.cycle.totalMin !== null}
						<p class="data">
							{tr('ski.pistes.ascent')}{tr('sep.colon')}
							{number(lang, selectedEval.cycle.ascentMin, 1)} min ({selectedEval.cycle.liftName
								? `${selectedEval.cycle.liftName}, `
								: ''}{selectedEval.cycle.ascentSource === 'osm_tag'
								? tr('ski.pistes.ascentOsm')
								: tr('ski.pistes.ascentEst')})
						</p>
						<p class="data">
							{tr('ski.pistes.wait')}{tr('sep.colon')}
							{number(lang, selectedEval.cycle.waitMin + selectedEval.cycle.boardMin, 1)} min
						</p>
						<p class="cycle-total data">
							<strong
								>{tr('ski.pistes.totalCycle')}{tr('sep.colon')}
								{number(lang, selectedEval.cycle.totalMin, 1)} min</strong
							>
							{#if selectedEval.cycle.runsPerHour !== null}
								· {tr('ski.pistes.runsPerHour', { n: number(lang, selectedEval.cycle.runsPerHour, 1) })}
							{/if}
						</p>
					{:else}
						<p class="muted">{tr('ski.pistes.noLiftMatch')}</p>
					{/if}
				</div>

				{#if horizonSvg}
					<figure class="mini-chart">
						<figcaption class="muted tiny">{tr('ski.pistes.horizonTitle')}</figcaption>
						<svg
							viewBox="0 0 {horizonSvg.w} {horizonSvg.h}"
							role="img"
							aria-label={tr('ski.pistes.horizonTitle')}
						>
							<path d={horizonSvg.areaPath} class="hz-fill" />
							{#if horizonSvg.sunPt}
								<circle
									cx={horizonSvg.sunPt.x}
									cy={horizonSvg.sunPt.y}
									r="5"
									class={horizonSvg.sunPt.lit ? 'sun-lit' : 'sun-shaded'}
								/>
							{/if}
							<text x={horizonSvg.padL} y={horizonSvg.h - 3} class="axis-lbl">N</text>
							<text
								x={horizonSvg.padL + horizonSvg.plotW * 0.25}
								y={horizonSvg.h - 3}
								text-anchor="middle"
								class="axis-lbl">E</text
							>
							<text
								x={horizonSvg.padL + horizonSvg.plotW * 0.5}
								y={horizonSvg.h - 3}
								text-anchor="middle"
								class="axis-lbl">S</text
							>
							<text
								x={horizonSvg.padL + horizonSvg.plotW * 0.75}
								y={horizonSvg.h - 3}
								text-anchor="middle"
								class="axis-lbl">{CARDINALS[lang][3]}</text
							>
							<text
								x={horizonSvg.padL + horizonSvg.plotW}
								y={horizonSvg.h - 3}
								text-anchor="end"
								class="axis-lbl">N</text
							>
						</svg>
					</figure>
				{/if}
			{:else}
				<div class="summary-section">
					{#if hasWeather}
						<p class="muted small data">
							{tr('ski.pistes.tierCount', {
								best: summary.best,
								caution: summary.caution,
								avoid: summary.avoid
							})}
						</p>

						{#if summary.topBest.length > 0}
							<div class="pick-group">
								<p class="small strong best-text">{tr('ski.pistes.bestNow', { h: selectedHour })}</p>
								{#each summary.topBest as item (item.ev.piste.id)}
									<button
										type="button"
										class="pick-row"
										data-testid="ski-piste-pick"
										onclick={() => onselectpiste(item.ev.piste.id)}
									>
										<span class="dot" style:background={difficultyColor(item.ev.piste.difficulty)}></span>
										<span class="pick-name">{pisteTitle(item.ev)}</span>
										<span class="pick-meta muted tiny">{exposureLabel(item.ev.piste.exposureClass)}</span>
										<span class="score-pill" style:background={scoreColor(item.score)}>{item.score}</span>
									</button>
								{/each}
							</div>
						{/if}

						{#if summary.topAvoid.length > 0}
							<div class="pick-group">
								<p class="small strong avoid-text">{tr('ski.pistes.avoidNow', { h: selectedHour })}</p>
								{#each summary.topAvoid as item (item.ev.piste.id)}
									<button
										type="button"
										class="pick-row"
										data-testid="ski-piste-pick"
										onclick={() => onselectpiste(item.ev.piste.id)}
									>
										<span class="dot" style:background={difficultyColor(item.ev.piste.difficulty)}></span>
										<span class="pick-name">{pisteTitle(item.ev)}</span>
										<span class="pick-meta muted tiny">{exposureLabel(item.ev.piste.exposureClass)}</span>
										<span class="score-pill" style:background={scoreColor(item.score)}>{item.score}</span>
									</button>
								{/each}
							</div>
						{/if}
					{/if}
				</div>
			{/if}
			<p class="muted tiny" data-testid="ski-pistes-disclaimer">{tr('ski.pistes.disclaimer')}</p>
		</div>
	</details>

	<footer class="panel-foot">
		<Credits {lang} {credits} />
	</footer>
</article>

<style>
	.pistes-panel {
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.panel-head {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 8px;
	}
	.head-titles h2 {
		font-size: 16px;
		line-height: 1.2;
		margin: 0;
		overflow-wrap: anywhere;
	}
	.head-titles p {
		margin: 2px 0 0;
	}
	.head-actions {
		display: flex;
		align-items: center;
		gap: 6px;
		flex: none;
	}
	.pill-btn {
		border: 1px solid var(--island-border, var(--line));
		background: var(--island-bg-subtle, var(--bg));
		color: var(--island-ink, var(--ink));
		border-radius: 999px;
		padding: 4px 10px;
		font-size: 12px;
		font-weight: 600;
		cursor: pointer;
		white-space: nowrap;
	}
	.pill-btn.active {
		background: var(--accent);
		border-color: var(--accent);
		color: var(--surface);
	}
	.close-btn {
		flex: none;
		width: 28px;
		height: 28px;
		display: grid;
		place-items: center;
		border: 1px solid var(--island-border, var(--line));
		border-radius: 50%;
		background: var(--island-bg-subtle, var(--surface));
		color: var(--island-ink, var(--ink));
		cursor: pointer;
	}
	.close-btn svg {
		width: 11px;
		height: 11px;
		stroke: currentColor;
		stroke-width: 2;
		stroke-linecap: round;
	}
	.day-row {
		display: flex;
		gap: 6px;
		overflow-x: auto;
		padding-bottom: 2px;
	}
	.controls-box {
		display: flex;
		flex-direction: column;
		gap: 6px;
		padding: 7px 9px;
		border: 1px solid var(--island-border, var(--line));
		border-radius: 10px;
		background: var(--island-bg-subtle, var(--bg));
	}
	.slider-row {
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.slider-row input[type='range'] {
		width: 100%;
		accent-color: var(--accent);
	}
	.control-grid {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 8px;
	}
	.field {
		display: flex;
		flex-direction: column;
		gap: 2px;
		min-width: 0;
	}
	.field select {
		width: 100%;
		border: 1px solid var(--island-border, var(--line));
		background: var(--surface);
		color: var(--ink);
		border-radius: 7px;
		padding: 4px 6px;
		font-size: 12px;
	}
	.note-banner {
		margin: 0;
		padding: 7px 9px;
		border-radius: 8px;
		border: 1px solid var(--island-border, var(--line));
		background: var(--island-bg-subtle, var(--bg));
	}
	.summary-section {
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.summary-section p {
		margin: 0;
	}
	.pick-group {
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.pick-row {
		display: flex;
		align-items: center;
		gap: 7px;
		width: 100%;
		text-align: left;
		padding: 6px 8px;
		border: 1px solid var(--island-border, var(--line));
		border-radius: 8px;
		background: var(--island-bg-subtle, var(--bg));
		color: var(--island-ink, var(--ink));
		cursor: pointer;
	}
	.pick-row:hover {
		border-color: var(--accent);
	}
	.dot {
		flex: none;
		width: 9px;
		height: 9px;
		border-radius: 50%;
		box-shadow: 0 0 0 1px color-mix(in srgb, currentColor 25%, transparent);
	}
	.pick-name {
		flex: 1;
		min-width: 0;
		font-size: 13px;
		font-weight: 500;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.pick-meta {
		flex: none;
	}
	.score-pill {
		flex: none;
		min-width: 26px;
		text-align: center;
		color: #ffffff;
		font-size: 11px;
		font-weight: 700;
		border-radius: 999px;
		padding: 1px 6px;
	}
	.inspector {
		display: flex;
		flex-direction: column;
		gap: 8px;
	}
	.inspector-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}
	.inspector h3 {
		font-size: 17px;
		margin: 0;
		overflow-wrap: anywhere;
	}
	.link-btn {
		border: 0;
		background: transparent;
		color: var(--accent);
		font-size: 12px;
		font-weight: 600;
		padding: 2px 0;
		align-self: flex-start;
		cursor: pointer;
	}
	.diff-badge {
		color: #ffffff;
		font-size: 11px;
		font-weight: 700;
		border-radius: 999px;
		padding: 2px 8px;
		box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.35);
	}
	.stats-grid {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 6px;
	}
	.stats-grid div {
		display: flex;
		flex-direction: column;
		gap: 1px;
		min-width: 0;
	}
	.stats-grid strong {
		font-size: 15px;
	}
	.ranges-row {
		display: flex;
		flex-direction: column;
		gap: 2px;
	}
	.best-text {
		color: #15803d;
	}
	.avoid-text {
		color: #b91c1c;
	}
	.hour-bars {
		display: grid;
		grid-template-columns: repeat(9, 1fr);
		gap: 3px;
	}
	.hour-bar-btn {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 2px;
		padding: 3px 1px;
		border-radius: 6px;
		border: 1px solid transparent;
		background: transparent;
		color: inherit;
		cursor: pointer;
	}
	.hour-bar-btn.active {
		border-color: var(--accent);
		background: color-mix(in srgb, var(--accent) 12%, transparent);
	}
	.bar-track {
		width: 100%;
		height: 36px;
		display: flex;
		align-items: flex-end;
		border-radius: 4px;
		background: var(--island-bg-subtle, var(--line));
		overflow: hidden;
	}
	.bar-fill {
		width: 100%;
		border-radius: 3px 3px 0 0;
	}
	.bar-score {
		font-size: 10px;
		font-weight: 600;
	}
	.bar-hour {
		font-size: 10px;
		opacity: 0.72;
	}
	.conditions-box,
	.cycle-box {
		display: flex;
		flex-direction: column;
		gap: 3px;
		padding: 8px 9px;
		border-radius: 8px;
		border: 1px solid var(--island-border, var(--line));
		background: var(--island-bg-subtle, var(--bg));
	}
	.cycle-total {
		margin-top: 2px;
	}
	.mini-chart {
		margin: 0;
		display: flex;
		flex-direction: column;
		gap: 3px;
	}
	.mini-chart svg {
		width: 100%;
		height: auto;
		border-radius: 8px;
		border: 1px solid var(--island-border, var(--line));
		background: var(--island-bg-subtle, var(--bg));
	}
	.chart-line {
		fill: none;
		stroke-width: 2.5;
		stroke-linejoin: round;
	}
	.profile {
		margin: 0;
	}
	.profile svg {
		display: block;
		width: 100%;
		height: 56px;
	}
	.ends {
		display: flex;
		justify-content: space-between;
		font-size: 14px;
	}
	.legend {
		display: flex;
		flex-wrap: wrap;
		gap: 4px 14px;
		margin: 0;
		padding: 0;
		list-style: none;
	}
	.legend li {
		display: flex;
		align-items: center;
		gap: 5px;
	}
	.hint,
	.unknown {
		margin: 0;
	}
	.more summary {
		cursor: pointer;
		font-weight: 600;
		padding: 4px 0;
	}
	.more-body {
		display: flex;
		flex-direction: column;
		gap: 8px;
		padding-top: 6px;
	}
	.more-body p {
		margin: 0;
	}
	.hz-fill {
		fill: rgba(71, 85, 105, 0.55);
	}
	.sun-lit {
		fill: #f59e0b;
		stroke: #ffffff;
		stroke-width: 1.5;
	}
	.sun-shaded {
		fill: #64748b;
		stroke: #ffffff;
		stroke-width: 1.5;
	}
	.axis-lbl {
		fill: var(--island-ink, var(--ink));
		opacity: 0.7;
		font-size: 9px;
	}
	.panel-foot {
		display: flex;
		flex-direction: column;
		gap: 3px;
	}
	.tiny {
		font-size: 11px;
		line-height: 1.3;
	}
	.strong {
		font-weight: 600;
	}
</style>
