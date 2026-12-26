<script lang="ts">
	import LevelPill from '#lib/components/LevelPill.svelte';
	import RouteElevationProfile from '#lib/components/RouteElevationProfile.svelte';
	import { dateTime, number, clock, clockOf, minus } from '#lib/format.js';
	import { colon, countryName, translator, type Key, type Lang } from '#lib/i18n.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { rainTone } from '#lib/widget/stripTones.js';
	import type { Place } from '#lib/near.js';
	import { placeName, placeRegion, type PlaceMatch } from '#lib/places.js';
	import { isIgnPlace } from '#lib/ignPlaces.js';
	import {
		ROUTE_MAX_WAYPOINTS,
		ROUTE_MIN_WAYPOINTS,
		type RoutePace,
		type RouteProfile,
		type RouteRiskLevel
	} from '#lib/route.js';
	import type {
		RouteFamily,
		RouteGeocodeResult,
		SavedRouteDto,
		ScheduleUpsertInput
	} from '#lib/families/routeFamily.svelte.js';
	import type { Level } from '#lib/types.js';

	let {
		lang,
		route,
		accounts = false,
		signedIn = false,
		here = null,
		now,
		timelineT = null,
		onensurehere,
		onshowtime,
		onfit,
		onclose
	}: {
		lang: Lang;
		route: RouteFamily;
		accounts?: boolean;
		signedIn?: boolean;
		here?: Place | null;
		now: number;
		timelineT?: number | null;
		onensurehere?: () => Promise<Place | null>;
		onshowtime: (t: number) => void;
		onfit: () => void;
		onclose: () => void;
	} = $props();

	const beyondForecast = $derived(
		Boolean(
			route.plan &&
			route.weather &&
			(route.beyondForecast || (timelineT !== null && timelineT > now + 48 * 3600))
		)
	);

	const tr = $derived(translator(lang));

	// Per-waypoint search state (queries /data/places.json and falls back to POST /api/route/geocode).
	type SearchOption = { label: string; lat: number; lon: number; detail?: string };
	let wpQueries = $state<Record<number, string>>({});
	let wpResults = $state<Record<number, SearchOption[]>>({});
	let wpStatus = $state<Record<number, 'idle' | 'busy' | 'ok' | 'none' | 'failed'>>({});
	const timers = new Map<number, ReturnType<typeof setTimeout>>();
	const tickets = new Map<number, number>();

	let gmapsInput = $state('');
	let saveName = $state('');
	let editingScheduleRouteId = $state<string | null>(null);
	let schedDirection = $state<'outbound' | 'return'>('outbound');
	let schedEnabled = $state(true);
	let schedWeekdays = $state<number[]>([1, 2, 3, 4, 5]);
	let schedSkipHolidays = $state(true);
	let schedTime = $state('08:00');
	let schedLeadMin = $state(45);
	let schedRain = $state(true);
	let schedHail = $state(true);
	let schedGust = $state(60);
	let schedVigLevel = $state<'YELLOW' | 'ORANGE' | 'RED' | ''>('ORANGE');
	let schedWindow30m = $state(true);
	let schedQuietHours = $state(false);
	let schedSaving = $state(false);

	let fileInput: HTMLInputElement | undefined = $state();

	function waypointTitle(index: number, total: number): string {
		if (index === 0) return tr('route.start');
		if (index === total - 1) return tr('route.end');
		return tr('route.via', { n: index });
	}

	function waypointDisplay(index: number): string {
		if (index in wpQueries) return wpQueries[index];
		const wp = route.waypoints[index];
		if (!wp) return '';
		return wp.label ?? `${wp.lat.toFixed(4)}, ${wp.lon.toFixed(4)}`;
	}

	function placeLabel(p: PlaceMatch): string {
		if (isIgnPlace(p)) {
			return [p.name, p.commune, p.region].filter(Boolean).join(', ');
		}
		return [placeName(p, lang), placeRegion(p, lang), countryName(lang, p.cc)].filter(Boolean).join(', ');
	}

	function onWaypointInput(index: number, value: string) {
		wpQueries = { ...wpQueries, [index]: value };
		clearTimeout(timers.get(index));
		const ticket = (tickets.get(index) ?? 0) + 1;
		tickets.set(index, ticket);
		const q = value.trim();
		if (q.length < 2) {
			wpResults = { ...wpResults, [index]: [] };
			wpStatus = { ...wpStatus, [index]: 'idle' };
			return;
		}
		wpStatus = { ...wpStatus, [index]: 'busy' };
		timers.set(
			index,
			setTimeout(() => void runPlaceSearch(index, q, ticket), 250)
		);
	}

	async function runPlaceSearch(index: number, q: string, ticket: number) {
		try {
			const res = await fetch(
				`/data/places.json?q=${encodeURIComponent(q)}${lang === 'fr' ? '&first=fr' : ''}`
			);
			if (!res.ok) throw new Error(String(res.status));
			const body = (await res.json()) as { places?: PlaceMatch[] };
			if (tickets.get(index) !== ticket) return;
			const options: SearchOption[] = (body.places ?? []).slice(0, 8).map((p) => ({
				label: placeLabel(p),
				lat: p.lat,
				lon: p.lon,
				detail: isIgnPlace(p) ? (p.region ?? undefined) : countryName(lang, p.cc)
			}));
			if (options.length > 0) {
				wpResults = { ...wpResults, [index]: options };
				wpStatus = { ...wpStatus, [index]: 'ok' };
				return;
			}
			// No match in bundled places: fall back to server-side IGN address geocoding proxy.
			await runAddressGeocode(index, q, ticket);
		} catch {
			if (tickets.get(index) === ticket) {
				wpStatus = { ...wpStatus, [index]: 'failed' };
			}
		}
	}

	async function runAddressGeocode(index: number, queryArg?: string, ticketArg?: number) {
		const q = (queryArg ?? wpQueries[index] ?? '').trim();
		if (q.length < 2) return;
		const ticket = ticketArg ?? (tickets.get(index) ?? 0) + 1;
		tickets.set(index, ticket);
		wpStatus = { ...wpStatus, [index]: 'busy' };
		try {
			const results: RouteGeocodeResult[] = await route.geocode(q);
			if (tickets.get(index) !== ticket) return;
			const options: SearchOption[] = results.map((r) => ({
				label: r.label,
				lat: r.lat,
				lon: r.lon,
				detail: r.kind ?? undefined
			}));
			wpResults = { ...wpResults, [index]: options };
			wpStatus = { ...wpStatus, [index]: options.length ? 'ok' : 'none' };
		} catch {
			if (tickets.get(index) === ticket) {
				wpResults = { ...wpResults, [index]: [] };
				wpStatus = { ...wpStatus, [index]: 'failed' };
			}
		}
	}

	function selectSearchOption(index: number, opt: SearchOption) {
		route.setWaypoint(index, { lat: opt.lat, lon: opt.lon, label: opt.label });
		const nextQ = { ...wpQueries };
		delete nextQ[index];
		wpQueries = nextQ;
		wpResults = { ...wpResults, [index]: [] };
		wpStatus = { ...wpStatus, [index]: 'idle' };
	}

	function clearSearch(index: number) {
		const nextQ = { ...wpQueries };
		delete nextQ[index];
		wpQueries = nextQ;
		wpResults = { ...wpResults, [index]: [] };
		wpStatus = { ...wpStatus, [index]: 'idle' };
	}

	async function setWaypointHere(index: number) {
		clearSearch(index);
		if (here) {
			route.setWaypoint(index, { lat: here.lat, lon: here.lon, label: tr('route.gmapsHereLabel') });
			return;
		}
		if (onensurehere) {
			const resolved = await onensurehere();
			if (resolved) {
				route.setWaypoint(index, {
					lat: resolved.lat,
					lon: resolved.lon,
					label: tr('route.gmapsHereLabel')
				});
			}
			return;
		}
		if (!navigator.geolocation) return;
		navigator.geolocation.getCurrentPosition(
			(pos) => {
				route.setWaypoint(index, {
					lat: Math.round(pos.coords.latitude * 10000) / 10000,
					lon: Math.round(pos.coords.longitude * 10000) / 10000,
					label: tr('route.gmapsHereLabel')
				});
			},
			() => {},
			{ enableHighAccuracy: false, timeout: 10_000, maximumAge: 300_000 }
		);
	}

	function togglePickOnMap(index: number) {
		route.pickWaypointIndex = route.pickWaypointIndex === index ? null : index;
		if (route.pickWaypointIndex !== null && typeof window !== 'undefined' && window.innerWidth < 900) {
			route.inputsExpanded = false;
			window.scrollTo({ top: 0, behavior: 'smooth' });
		}
	}

	async function onTraceFileChange(e: Event) {
		const input = e.currentTarget as HTMLInputElement;
		const file = input.files?.[0];
		if (!file) return;
		await route.importTraceFile(file);
		input.value = '';
	}

	function formatDistance(m: number): string {
		if (m >= 1000) {
			return tr('route.distanceKm', { km: number(lang, m / 1000, m >= 10_000 ? 0 : 1) });
		}
		return tr('route.distanceM', { m: Math.round(m) });
	}

	function formatDuration(s: number): string {
		const totalMin = Math.max(1, Math.round(s / 60));
		const h = Math.floor(totalMin / 60);
		const m = totalMin % 60;
		return h > 0
			? tr('route.durationHm', { h, m: String(m).padStart(2, '0') })
			: tr('route.durationM', { m });
	}

	const formatClock = (unixS: number): string => clock(lang, unixS);

	const formatMinOfDay = (minOfDay: number): string =>
		clockOf(lang, Math.floor(minOfDay / 60), minOfDay % 60);

	function formatDelta(deltaMin: number): string {
		if (deltaMin === 0) return '0';
		return deltaMin > 0 ? `+${deltaMin} min` : `${minus(String(deltaMin))} min`;
	}

	function riskPillClass(risk: RouteRiskLevel): string {
		if (risk === 'high') return 'sev-RED';
		if (risk === 'moderate') return 'sev-ORANGE';
		if (risk === 'calm') return 'calm';
		return 'nosource';
	}

	function riskLabel(risk: RouteRiskLevel): string {
		return tr(`route.risk.${risk}` as Key);
	}

	function inRulerRange(t: number): boolean {
		return t >= now - 300 && t <= now + 48 * 3600;
	}

	function openScheduleEditor(saved: SavedRouteDto, dir: 'outbound' | 'return' = 'outbound') {
		editingScheduleRouteId = saved.id;
		schedDirection = dir;
		const existing = saved.schedules.find((s) => s.direction === dir);
		if (existing) {
			schedEnabled = existing.enabled;
			schedWeekdays = [...existing.weekdays];
			schedSkipHolidays = existing.skipFrHolidays;
			schedTime = existing.departureLocalTime.slice(0, 5);
			schedLeadMin = existing.leadMinutes;
			schedRain = existing.rainEnabled;
			schedHail = existing.hailEnabled;
			schedGust = existing.gustThresholdKmh ?? 60;
			schedVigLevel = existing.vigilanceMinLevel ?? '';
			schedWindow30m = existing.suggestWindow30m;
			schedQuietHours = existing.allowDuringQuietHours;
		} else {
			schedEnabled = true;
			schedWeekdays = [1, 2, 3, 4, 5];
			schedSkipHolidays = true;
			schedTime = '08:00';
			schedLeadMin = 45;
			schedRain = true;
			schedHail = true;
			schedGust = 60;
			schedVigLevel = 'ORANGE';
			schedWindow30m = true;
			schedQuietHours = false;
		}
	}

	function toggleWeekday(day: number) {
		if (schedWeekdays.includes(day)) {
			if (schedWeekdays.length > 1) schedWeekdays = schedWeekdays.filter((d) => d !== day);
		} else {
			schedWeekdays = [...schedWeekdays, day].sort((a, b) => a - b);
		}
	}

	async function submitSchedule(routeId: string) {
		schedSaving = true;
		try {
			const payload: ScheduleUpsertInput = {
				direction: schedDirection,
				enabled: schedEnabled,
				weekdays: schedWeekdays,
				skipFrHolidays: schedSkipHolidays,
				departureLocalTime: schedTime,
				timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone || 'Europe/Paris',
				leadMinutes: schedLeadMin,
				rainEnabled: schedRain,
				gustThresholdKmh: schedGust > 0 ? schedGust : null,
				hailEnabled: schedHail,
				vigilanceMinLevel: schedVigLevel || null,
				suggestWindow30m: schedWindow30m,
				allowDuringQuietHours: schedQuietHours
			};
			await route.upsertSchedule(routeId, payload);
		} finally {
			schedSaving = false;
		}
	}

	const summaryTitle = $derived.by(() => {
		const wps = route.validWaypoints;
		if (wps.length < 2) return tr('route.title');
		const first = wps[0].label ?? `${wps[0].lat.toFixed(2)}, ${wps[0].lon.toFixed(2)}`;
		const last =
			wps[wps.length - 1].label ??
			`${wps[wps.length - 1].lat.toFixed(2)}, ${wps[wps.length - 1].lon.toFixed(2)}`;
		return `${first.split(',')[0]} → ${last.split(',')[0]}`;
	});

	const planErrorText = $derived.by(() => {
		if (!route.planError) return null;
		if (route.planError === 'bike_routing_unavailable') return tr('route.err.bikeUnavailable');
		if (route.planError === 'routing_unavailable') return tr('route.err.routingUnavailable');
		if (route.planError === 'budget') return tr('route.err.budget');
		if (route.planError === 'trace_error') return tr('route.err.trace');
		return tr('route.err.generic');
	});

	/** What to do before the route shown can be saved. Nothing while it is being computed: its button says so. */
	const saveHint = $derived.by(() => {
		if (route.lacksStops) return { id: 'route-save-lacks', text: tr('route.savedLacksStops') };
		if (route.pathOutdated && route.planStatus !== 'loading') {
			// Computing would replace an imported trace by another path, or lose it when no route is found.
			if (route.plan?.engine === 'trace') {
				return { id: 'route-save-outdated', text: tr('route.savedOutdatedTrace') };
			}
			// Nothing says whether a saved walk came from a trace.
			return {
				id: 'route-save-outdated',
				text: tr(route.savedTimes ? 'route.savedOutdatedWalk' : 'route.savedOutdated')
			};
		}
		return null;
	});

	const saveErrorText = $derived.by(() => {
		if (!route.saveError) return null;
		if (route.saveError === 'full') return tr('route.saveErr.full');
		if (route.saveError === 'invalid') return tr('route.saveErr.invalid');
		if (route.saveError === 'slow') return tr('route.saveErr.slow');
		if (route.saveError === 'unauthorized') return tr('route.saveErr.signedOut');
		return tr('route.saveErr.failed');
	});

	const DEPARTURE_PRESETS: { minutes: number; label: string }[] = [
		{ minutes: 15, label: '15 min' },
		{ minutes: 30, label: '30 min' },
		{ minutes: 60, label: '1 h' },
		{ minutes: 120, label: '2 h' }
	];

	const WEEKDAYS = [1, 2, 3, 4, 5, 6, 7] as const;
</script>

<section class="route-panel" aria-labelledby="route-panel-title" data-testid="route-panel">
	<header class="panel-head">
		<div class="head-text">
			<p class="eyebrow">{tr('frame.family.route')}</p>
			<h2 id="route-panel-title">{tr('route.title')}</h2>
		</div>
		<button type="button" class="btn quiet small-btn" onclick={onclose} aria-label={tr('route.close')}>
			{tr('route.close')}
		</button>
	</header>

	{#if route.pickWaypointIndex !== null}
		<div class="picking-banner" role="status" data-testid="route-picking-banner">
			<span>
				{tr('route.pickingStop', {
					label: waypointTitle(route.pickWaypointIndex, route.waypoints.length)
				})}
			</span>
			<button type="button" class="btn quiet small-btn" onclick={() => (route.pickWaypointIndex = null)}>
				{tr('route.cancelPick')}
			</button>
		</div>
	{/if}

	{#if route.plan}
		<div class="summary-bar" data-testid="route-summary-bar">
			<div class="summary-main">
				<strong class="summary-name">{summaryTitle}</strong>
				<span class="summary-meta data">
					{formatDistance(route.plan.distanceM)} · {formatDuration(route.plan.nominalDurationS)}
				</span>
			</div>
			<div class="summary-actions">
				<span class="pill {riskPillClass(route.worstRisk)}" data-testid="route-worst-risk">
					{riskLabel(route.worstRisk)}
				</span>
				<button type="button" class="chip" onclick={onfit}>{tr('route.fitMap')}</button>
				<button
					type="button"
					class="chip"
					aria-expanded={route.inputsExpanded}
					aria-controls="route-inputs-drawer"
					data-testid="route-toggle-inputs"
					onclick={() => (route.inputsExpanded = !route.inputsExpanded)}
				>
					{route.inputsExpanded ? tr('route.summaryFold') : tr('route.summaryEdit')}
				</button>
			</div>
		</div>
	{/if}

	{#if !route.plan || route.inputsExpanded}
		<div class="drawer" id="route-inputs-drawer">
			<!-- Profile & pace -->
			<div class="field-group">
				<span class="label-title">{tr('route.profile.label')}</span>
				<div class="chips" role="radiogroup" aria-label={tr('route.profile.label')}>
					{#each ['car', 'bike', 'foot'] as const as p (p)}
						<button
							type="button"
							role="radio"
							class="chip"
							aria-checked={route.profile === p}
							data-testid="route-profile-{p}"
							onclick={() => route.setProfile(p)}
						>
							{tr(`route.profile.${p}` as Key)}
						</button>
					{/each}
				</div>
				{#if route.profile === 'bike'}
					<p class="muted small">{tr('route.bikeNote')}</p>
				{/if}
				{#if route.profile === 'foot'}
					<div class="chips pace-row" role="radiogroup" aria-label={tr('route.pace.label')}>
						<span class="small muted">{tr('route.pace.label')}{colon(lang)}</span>
						{#each ['slow', 'normal', 'fast'] as const as pace (pace)}
							<button
								type="button"
								role="radio"
								class="chip"
								aria-checked={route.chosenPace === pace}
								data-testid="route-pace-{pace}"
								onclick={() => route.setPace(pace)}
							>
								{tr(`route.${route.hiking ? 'hiking.pace' : 'pace'}.${pace}` as Key)}
							</button>
						{/each}
					</div>
					{#if route.hiking}
						<p class="muted small">{tr('route.hiking.paceHint')}</p>
						<button
							type="button"
							class="chip mini-chip breaks-chip"
							aria-pressed={route.includeBreaks}
							data-testid="route-hiking-breaks"
							onclick={() => route.setIncludeBreaks(!route.includeBreaks)}
						>
							{tr('route.hiking.breaks')}
						</button>
					{/if}
					{#if route.savedTimes && route.planStatus !== 'loading'}
						<p class="muted small" data-testid="route-pace-saved">
							{tr('route.pace.saved', {
								pace: tr(route.hiking ? 'route.hiking.pace.normal' : 'route.pace.normal')
							})}
						</p>
					{/if}
				{/if}
			</div>

			<!-- Waypoints -->
			<div class="field-group">
				<div class="row-between">
					<span class="label-title">{tr('route.waypoints')}</span>
					<button
						type="button"
						class="link-btn"
						data-testid="route-swap"
						onclick={() => {
							wpQueries = {};
							wpResults = {};
							route.swapEndpoints();
						}}
					>
						{tr('route.swap')}
					</button>
				</div>

				{#each route.waypoints as wp, i (i)}
					{@const results = wpResults[i] ?? []}
					{@const st = wpStatus[i] ?? 'idle'}
					<div class="wp-card">
						<div class="wp-head">
							<label for="route-wp-{i}">{waypointTitle(i, route.waypoints.length)}</label>
							<div class="wp-tools">
								<button
									type="button"
									class="mini-btn"
									class:active={route.pickWaypointIndex === i}
									aria-pressed={route.pickWaypointIndex === i}
									data-testid="route-pick-map-{i}"
									onclick={() => togglePickOnMap(i)}
								>
									{tr('route.pickOnMap')}
								</button>
								<button
									type="button"
									class="mini-btn"
									data-testid="route-here-{i}"
									onclick={() => setWaypointHere(i)}
								>
									{tr('route.here')}
								</button>
								{#if route.waypoints.length > ROUTE_MIN_WAYPOINTS}
									<button
										type="button"
										class="mini-btn danger-txt"
										aria-label={tr('route.removeStop')}
										onclick={() => {
											clearSearch(i);
											route.removeStop(i);
										}}
									>
										×
									</button>
								{/if}
							</div>
						</div>
						<div class="wp-input-row">
							<input
								id="route-wp-{i}"
								type="search"
								class="input"
								autocomplete="off"
								spellcheck="false"
								placeholder={tr('route.searchPlaceholder')}
								data-testid="route-wp-input-{i}"
								value={waypointDisplay(i)}
								oninput={(e) => onWaypointInput(i, e.currentTarget.value)}
							/>
							<button
								type="button"
								class="mini-btn"
								data-testid="route-geocode-{i}"
								onclick={() => void runAddressGeocode(i)}
							>
								{tr('route.searchAddress')}
							</button>
						</div>
						{#if results.length > 0}
							<ul class="wp-results" data-testid="route-wp-results-{i}">
								{#each results as opt, k (`${opt.lat}|${opt.lon}|${k}`)}
									<li>
										<button type="button" onclick={() => selectSearchOption(i, opt)}>
											<strong>{opt.label}</strong>
											{#if opt.detail}<span class="muted small">{opt.detail}</span>{/if}
										</button>
									</li>
								{/each}
							</ul>
						{:else if st === 'busy'}
							<p class="muted small">{tr('route.searching')}</p>
						{:else if st === 'none'}
							<p class="muted small">{tr('route.searchNone')}</p>
						{:else if st === 'failed'}
							<p class="muted small">{tr('route.searchFailed')}</p>
						{/if}
						{#if wp && !(i in wpQueries)}
							<p class="muted small data">{wp.lat.toFixed(4)}, {wp.lon.toFixed(4)}</p>
						{/if}
					</div>
				{/each}

				{#if route.waypoints.length < ROUTE_MAX_WAYPOINTS}
					<button
						type="button"
						class="btn quiet small-btn"
						data-testid="route-add-stop"
						onclick={() => route.addStop()}
					>
						{tr('route.addStop')}
					</button>
				{/if}
			</div>

			<!-- Departure time -->
			<div class="field-group">
				<span class="label-title">{tr('route.departure')}</span>
				<div class="chips">
					<button
						type="button"
						class="chip"
						aria-pressed={route.departureMode === 'now'}
						data-testid="route-dep-now"
						onclick={() => route.setDepartureNow()}
					>
						{tr('route.depNow')}
					</button>
					{#each DEPARTURE_PRESETS as preset (preset.minutes)}
						<button
							type="button"
							class="chip"
							aria-pressed={route.departureMode === 'offset' && route.departureOffsetMin === preset.minutes}
							onclick={() => route.setDepartureOffset(preset.minutes)}
						>
							{tr('route.depIn', { label: preset.label })}
						</button>
					{/each}
					<button
						type="button"
						class="chip"
						aria-pressed={route.departureMode === 'custom'}
						onclick={() => route.setDepartureCustom(route.departureCustomLocal)}
					>
						{tr('route.depCustom')}
					</button>
				</div>
				{#if route.departureMode === 'custom'}
					<input
						type="datetime-local"
						class="input"
						aria-label={tr('route.departure')}
						value={route.departureCustomLocal}
						onchange={(e) => route.setDepartureCustom(e.currentTarget.value)}
					/>
				{/if}
			</div>

			<!-- Primary compute action -->
			<button
				type="button"
				class="btn"
				data-testid="route-compute"
				disabled={!route.canCompute}
				onclick={() => void route.computeRoute()}
			>
				{route.planStatus === 'loading' ? tr('route.computing') : tr('route.compute')}
			</button>

			<!-- Local GPX / KML / GeoJSON trace import & Google Maps link import -->
			<div class="import-row">
				<label class="btn quiet small-btn file-label">
					{tr('route.importTrace')}
					<input
						bind:this={fileInput}
						type="file"
						class="visually-hidden"
						accept=".gpx,.kml,.geojson,.json,application/gpx+xml,application/vnd.google-earth.kml+xml,application/geo+json"
						data-testid="route-import-file"
						onchange={onTraceFileChange}
					/>
				</label>
			</div>

			<form
				class="gmaps-form"
				data-testid="route-gmaps-form"
				onsubmit={(e) => {
					e.preventDefault();
					void route.parseGoogleMaps(gmapsInput);
				}}
			>
				<label class="small muted" for="route-gmaps-input">{tr('route.gmapsTitle')}</label>
				<div class="wp-input-row">
					<input
						id="route-gmaps-input"
						type="text"
						class="input"
						placeholder={tr('route.gmapsPlaceholder')}
						data-testid="route-gmaps-input"
						bind:value={gmapsInput}
					/>
					<button
						type="submit"
						class="btn quiet small-btn"
						disabled={route.gmapsImport.status === 'loading' || !gmapsInput.trim()}
						data-testid="route-gmaps-submit"
					>
						{tr('route.gmapsParse')}
					</button>
				</div>
			</form>

			{#if route.gmapsImport.status === 'confirm' && route.gmapsImport.result}
				{@const gm = route.gmapsImport.result}
				<div class="confirm-card" data-testid="route-gmaps-confirm">
					<p class="eyebrow">{tr('route.gmapsConfirmTitle')}</p>
					{#if gm.kind === 'single_place'}
						<p class="small">{tr('route.gmapsSinglePlace')}</p>
					{/if}
					<ul class="small">
						{#each [gm.origin, ...gm.waypoints, ...(gm.destination ? [gm.destination] : [])] as stop, idx (idx)}
							<li>
								{#if stop.kind === 'here'}
									{tr('route.gmapsHereLabel')}
								{:else if stop.kind === 'coords'}
									{stop.label ?? `${stop.lat.toFixed(4)}, ${stop.lon.toFixed(4)}`}
								{:else}
									{stop.query}
								{/if}
							</li>
						{/each}
					</ul>
					{#if gm.profile}
						<p class="small muted">
							{tr('route.profile.label')}{colon(lang)}
							{tr(`route.profile.${gm.profile}` as Key)}
						</p>
					{/if}
					<div class="btn-row">
						<button
							type="button"
							class="btn small-btn"
							data-testid="route-gmaps-confirm-btn"
							onclick={() =>
								void route.confirmGoogleMapsImport(
									async () => here ?? (onensurehere ? await onensurehere() : null)
								)}
						>
							{tr('route.gmapsConfirm')}
						</button>
						<button type="button" class="btn quiet small-btn" onclick={() => route.cancelGoogleMapsImport()}>
							{tr('route.cancelPick')}
						</button>
					</div>
				</div>
			{:else if route.gmapsImport.status === 'error'}
				<p class="error small" role="alert" data-testid="route-gmaps-error">
					{route.gmapsImport.error === 'need_here' ? tr('route.gmapsNeedHere') : tr('route.err.gmaps')}
				</p>
			{/if}
		</div>
	{/if}

	<!-- Errors -->
	{#if planErrorText}
		<div
			class="error-box"
			role="alert"
			data-testid={route.planError === 'bike_routing_unavailable' ? 'route-bike-error' : 'route-plan-error'}
		>
			<p class="error small">{planErrorText}</p>
			{#if route.planError === 'bike_routing_unavailable' || (route.planError === 'routing_unavailable' && route.profile === 'bike')}
				<button type="button" class="btn quiet small-btn" onclick={() => fileInput?.click()}>
					{tr('route.importTrace')}
				</button>
			{/if}
		</div>
	{/if}

	{#if route.weatherStatus === 'loading'}
		<p class="muted small" role="status">{tr('route.computing')}</p>
	{:else if route.weatherStatus === 'error'}
		<p class="error small" role="alert">{tr('route.err.generic')}</p>
	{/if}

	{#if route.weather?.paused}
		<p class="note small" role="status">{tr('route.paused')}</p>
	{/if}

	{#if beyondForecast}
		<p class="note small" role="status" data-testid="route-beyond-forecast">{tr('route.beyondForecast')}</p>
	{/if}

	<!-- Mandatory Vigie disclaimer -->
	{#if route.plan || route.weather}
		<div class="note small disclaimer" role="note" data-testid="route-disclaimer">
			{tr('route.disclaimer')}
		</div>
	{/if}

	<!-- Elevation profile SVG (hiking / traces with elevation) -->
	{#if route.hiking && route.plan && route.elevationStats && route.elevationStats.minEleM !== null}
		<RouteElevationProfile
			{lang}
			points={route.plan.points}
			samples={route.plan.samples}
			evaluations={route.hikingEvaluations}
			stats={route.elevationStats}
			colorMode={route.profileColorMode}
			selectedIndex={route.selectedSampleIndex}
			onmode={(m) => (route.profileColorMode = m)}
			onselect={(idx) => {
				route.selectedSampleIndex = idx;
				const ev = route.hikingEvaluations.find((e) => e.index === idx);
				if (ev && inRulerRange(ev.t)) onshowtime(ev.t);
			}}
		/>
	{/if}

	<!-- Departure window comparison (±30 min or full-day 06:00-18:00 mountain mode) -->
	{#if route.windowResult}
		{@const wr = route.windowResult}
		<section class="sub-block" aria-labelledby="route-window-title" data-testid="route-window">
			<div class="row-between">
				<h3 id="route-window-title" class="eyebrow">{tr('route.windowTitle')}</h3>
				<div class="chips">
					{#if route.hiking && route.profile === 'foot'}
						<button
							type="button"
							class="chip mini-chip"
							aria-pressed={route.windowView === '30m'}
							data-testid="route-window-mode-30m"
							onclick={() => route.setWindowView('30m')}
						>
							{tr('route.hiking.window30m')}
						</button>
						<button
							type="button"
							class="chip mini-chip"
							aria-pressed={route.windowView === 'mountain_day'}
							data-testid="route-window-mode-mountain"
							onclick={() => route.setWindowView('mountain_day')}
						>
							{tr('route.hiking.windowDay')}
						</button>
					{:else}
						<button
							type="button"
							class="chip mini-chip"
							aria-pressed={route.windowMode === 'soon'}
							onclick={() => {
								route.windowMode = 'soon';
								route.selectedDeltaMin = 0;
							}}
						>
							{tr('route.windowModeSoon')}
						</button>
						<button
							type="button"
							class="chip mini-chip"
							aria-pressed={route.windowMode === 'around'}
							onclick={() => {
								route.windowMode = 'around';
								route.selectedDeltaMin = 0;
							}}
						>
							{tr('route.windowModeAround')}
						</button>
					{/if}
				</div>
			</div>

			{#if route.profile === 'foot' && route.windowView === 'mountain_day' && route.mountainDayResult}
				{@const md = route.mountainDayResult}
				{#if md.cutoff.hasCutoff && md.cutoff.cutoffUtc !== null}
					<p class="note small cutoff-banner" role="alert" data-testid="route-ridge-cutoff">
						{tr('route.hiking.cutoff', { time: formatClock(md.cutoff.cutoffUtc) })}
					</p>
				{/if}
				<p class="small advisory" data-testid="route-mountain-advisory">
					{#if md.allIncomplete}
						{tr('route.windowIncomplete')}
					{:else if md.latestSafeDepartureMin === null}
						{tr('route.hiking.noSafeSlot')}
					{:else}
						{#if md.bestDepartureMin !== null}
							{tr('route.hiking.bestDep', { time: formatMinOfDay(md.bestDepartureMin) })} ·
						{/if}
						{tr('route.hiking.latestSafe', { time: formatMinOfDay(md.latestSafeDepartureMin) })}
					{/if}
				</p>
				<div
					class="mountain-slots"
					role="group"
					aria-label={tr('route.hiking.windowDay')}
					data-testid="route-mountain-slots"
				>
					{#each md.slots as slot (slot.departureMin)}
						<button
							type="button"
							class="mslot-btn"
							class:best={md.bestDepartureMin === slot.departureMin && !slot.incomplete}
							class:incomplete={slot.incomplete}
							aria-pressed={route.effectiveDepartureUtc === slot.departureUtc}
							data-dep-min={slot.departureMin}
							onclick={() => {
								route.selectMountainSlot(slot.departureUtc);
								if (inRulerRange(slot.departureUtc)) onshowtime(slot.departureUtc);
							}}
						>
							<span class="mslot-time data">{formatMinOfDay(slot.departureMin)}</span>
							<span class="pill {riskPillClass(slot.risk)}">
								{slot.incomplete ? tr('route.hiking.incomplete') : riskLabel(slot.risk)}
							</span>
						</button>
					{/each}
				</div>
			{:else}
				{#if route.hiking && route.profile === 'foot'}
					<div class="chips">
						<button
							type="button"
							class="chip mini-chip"
							aria-pressed={route.windowMode === 'soon'}
							onclick={() => {
								route.windowMode = 'soon';
								route.selectedDeltaMin = 0;
							}}
						>
							{tr('route.windowModeSoon')}
						</button>
						<button
							type="button"
							class="chip mini-chip"
							aria-pressed={route.windowMode === 'around'}
							onclick={() => {
								route.windowMode = 'around';
								route.selectedDeltaMin = 0;
							}}
						>
							{tr('route.windowModeAround')}
						</button>
					</div>
				{/if}
				<p class="muted small" data-testid="route-window-resolutions">
					{tr('route.windowRes', {
						rain: tr(`route.res.${wr.rainResolution}` as Key),
						gust: tr(`route.res.${wr.gustResolution}` as Key)
					})}
				</p>

				<p class="small advisory" data-testid="route-window-advisory">
					{#if wr.allIncomplete}
						{tr('route.windowIncomplete')}
					{:else if wr.bestDeltaMin !== null && wr.bestDeltaMin !== 0 && wr.avoidedHazard}
						{tr('route.windowBest', {
							delta: formatDelta(wr.bestDeltaMin),
							time: formatClock(wr.baseDepartureUtc + wr.bestDeltaMin * 60)
						})}
					{:else}
						{tr('route.windowCurrentBest')}
					{/if}
				</p>

				<div
					class="window-slots"
					role="group"
					aria-label={tr('route.windowTitle')}
					data-testid="route-window-slots"
				>
					{#each wr.slots as slot (slot.deltaMin)}
						<button
							type="button"
							class="slot-btn"
							class:best={wr.bestDeltaMin === slot.deltaMin && wr.avoidedHazard}
							aria-pressed={route.selectedDeltaMin === slot.deltaMin}
							data-delta={slot.deltaMin}
							onclick={() => {
								route.selectedDeltaMin = slot.deltaMin;
								onshowtime(slot.departureUtc);
							}}
						>
							<span class="slot-delta data">{formatDelta(slot.deltaMin)}</span>
							<span class="slot-time data">{formatClock(slot.departureUtc)}</span>
							<span class="pill {riskPillClass(slot.risk)}">{riskLabel(slot.risk)}</span>
							<!-- The peak of rain and of gusts, each when known, the separator only between two. -->
							{#if slot.peakRainMmH !== null || slot.peakGustKmh !== null}<span
									class="slot-metrics data muted"
								>
									{#if slot.peakRainMmH !== null}<span
											style:color={rainTone(siteTheme.tone, slot.peakRainMmH)}
											>{number(lang, slot.peakRainMmH, 1)} mm/h</span
										>{/if}{#if slot.peakRainMmH !== null && slot.peakGustKmh !== null}{' · '}{/if}{#if slot.peakGustKmh !== null}{Math.round(
											slot.peakGustKmh
										)} km/h{/if}
								</span>{/if}
						</button>
					{/each}
				</div>
			{/if}
		</section>
	{/if}

	<!-- Optional IGN hiking overlays & nearest refuge/shelter -->
	{#if route.hiking && route.profile === 'foot' && route.plan}
		<section
			class="sub-block"
			aria-labelledby="route-hiking-overlays-title"
			data-testid="route-hiking-overlays"
		>
			<h3 id="route-hiking-overlays-title" class="eyebrow">{tr('route.hiking.overlaysTitle')}</h3>
			<div class="chips">
				<button
					type="button"
					class="chip mini-chip"
					aria-pressed={route.slopesLayerOn}
					data-testid="route-toggle-slopes"
					onclick={() => route.setSlopesLayer(!route.slopesLayerOn)}
				>
					{tr('route.hiking.slopes')}
				</button>
				<button
					type="button"
					class="chip mini-chip"
					aria-pressed={route.sheltersLayerOn}
					data-testid="route-toggle-shelters"
					onclick={() => void route.setSheltersLayer(!route.sheltersLayerOn)}
				>
					{tr('route.hiking.shelters')}
				</button>
				<button
					type="button"
					class="chip mini-chip"
					aria-pressed={route.terrain10mOn}
					data-testid="route-toggle-terrain10m"
					onclick={() => void route.setTerrain10m(!route.terrain10mOn)}
				>
					{tr('route.hiking.terrain10m')}
				</button>
			</div>

			{#if route.terrain10mOn && route.terrain10mStatus !== 'idle'}
				<p class="muted small" role="status" data-testid="route-terrain10m-status">
					{#if route.terrain10mStatus === 'loading'}
						{tr('route.hiking.terrainLoading', {
							done: route.terrain10mProgress?.done ?? 0,
							total: route.terrain10mProgress?.total ?? route.plan.samples.length
						})}
					{:else if route.terrain10mStatus === 'ok'}
						{tr('route.hiking.terrainReady')}
					{:else if route.terrain10mStatus === 'partial'}
						{tr('route.hiking.terrainPartialBorder')}
					{:else if route.terrain10mStatus === 'outside_coverage'}
						{tr('route.hiking.terrainOutside')}
					{:else}
						{tr('route.hiking.terrainError')}
					{/if}
				</p>
			{/if}

			{#if route.sheltersLayerOn}
				{#if route.sheltersStatus === 'loading'}
					<p class="muted small" role="status">{tr('route.hiking.sheltersLoading')}</p>
				{:else if route.sheltersStatus === 'unavailable'}
					<p class="muted small" role="status">{tr('route.hiking.sheltersUnavailable')}</p>
				{:else if route.nearestShelterResult}
					{@const sh = route.nearestShelterResult}
					<div class="shelter-card" data-testid="route-nearest-shelter">
						<p class="eyebrow">{tr('route.hiking.nearestShelter')}</p>
						<p class="small">
							<strong>{sh.name ?? tr('route.hiking.shelterUnnamed')}</strong>
							<span class="muted">
								· {sh.kind === 'refuge'
									? tr('route.hiking.shelterKindRefuge')
									: tr('route.hiking.shelterKindShelter')}
							</span>
						</p>
						<p class="small data">
							{tr('route.hiking.shelterMeta', {
								dist: formatDistance(sh.distM),
								cardinal: sh.cardinal,
								min: sh.bailoutMinEst
							})}
							{#if sh.elevationM !== null}· {sh.elevationM} m{/if}
							{#if sh.dzM !== null}({sh.dzM >= 0 ? '+' : ''}{sh.dzM} m){/if}
						</p>
						<p class="muted small">{tr('route.hiking.shelterDisclaimer')}</p>
					</div>
				{:else}
					<p class="muted small">{tr('route.hiking.sheltersNone')}</p>
				{/if}
			{/if}
		</section>
	{/if}

	<!-- Official warnings along the route (verbatim issuer text) -->
	{#if route.weather && route.weather.warnings.length > 0}
		<section class="sub-block" aria-labelledby="route-warnings-title" data-testid="route-warnings">
			<h3 id="route-warnings-title" class="eyebrow">
				{tr('route.warningsTitle', { n: route.weather.warnings.length })}
			</h3>
			<ul class="warn-list">
				{#each route.weather.warnings as w (`${w.cc}:${w.id}`)}
					<li class="warn-item">
						<div class="row-between">
							<LevelPill {lang} level={w.level as Level} />
							<span class="small muted">{w.area ?? countryName(lang, w.cc)}</span>
						</div>
						{#if w.texts[0]?.headline}
							<p class="small"><strong>{w.texts[0].headline}</strong></p>
						{/if}
						{#if w.texts[0]?.event}
							<p class="small muted">{w.texts[0].event}</p>
						{/if}
					</li>
				{/each}
			</ul>
		</section>
	{/if}

	<!-- Timed route stops -->
	{#if route.plan && route.displayedSamples.length > 0}
		<section class="sub-block" aria-labelledby="route-stops-title" data-testid="route-stops">
			<h3 id="route-stops-title" class="eyebrow">
				{tr('route.stopsTitle', { n: route.displayedSamples.length })}
			</h3>
			<ol class="stop-list">
				{#each route.displayedSamples as ws (ws.index)}
					{@const sample = route.plan.samples[ws.index]}
					{@const ele = sample?.eleM ?? null}
					<li
						class="stop-item"
						class:selected={route.selectedSampleIndex === ws.index}
						data-testid="route-stop-{ws.index}"
					>
						<button
							type="button"
							class="stop-trigger"
							onclick={() => {
								route.selectedSampleIndex = ws.index;
								if (inRulerRange(ws.t)) onshowtime(ws.t);
							}}
						>
							<div class="row-between">
								<strong class="data">{dateTime(lang, ws.t)}</strong>
								<span class="pill {riskPillClass(ws.risk)}">{riskLabel(ws.risk)}</span>
							</div>
							<div class="stop-metrics data small">
								<!-- Each figure of a stop when known: an unknown one is left out with its words. -->
								{#if sample}<span>{formatDistance(sample.distM)}</span>{/if}
								{#if ws.tempC !== null}<span>{number(lang, ws.tempC, 0)} °C</span>{/if}
								{#if ws.rainMmH !== null}
									{@const [before, after] = tr('route.stopRain', { mm: '\u0000' }).split('\u0000')}
									<span>
										<!-- The rate in the colour of its class, as the card's; the word in the ink of the panel. -->
										{before}<span style:color={rainTone(siteTheme.tone, ws.rainMmH)}
											>{number(lang, ws.rainMmH, 1)}</span
										>{after}
									</span>
								{/if}
								<!-- An unknown probability is left out with its word: never « 0 % », never a dash. -->
								{#if ws.precipProbPct !== null}
									<span>{tr('route.stopProb', { pct: Math.round(ws.precipProbPct) })}</span>
								{/if}
								{#if ws.gustKmh !== null}
									<span>{tr('route.stopGusts', { v: Math.round(ws.gustKmh) })}</span>
								{/if}
								{#if ws.hailKgM2 !== null && ws.hailKgM2 > 0}
									<span>{tr('route.stopHail', { v: number(lang, ws.hailKgM2, 1) })}</span>
								{/if}
							</div>
							{#if ele !== null || ws.elevationCorrectedM !== null}
								<div class="stop-ele small muted">
									{#if ele !== null}
										<span>{tr('route.stopElevation', { m: Math.round(ele) })}</span>
									{/if}
									{#if ws.elevationCorrectedM !== null}
										<span
											>{ele !== null ? '· ' : ''}{tr('route.stopElevationCorrected', {
												m: ws.elevationCorrectedM
											})}</span
										>
									{/if}
								</div>
							{/if}
						</button>
						<div class="stop-actions">
							{#if inRulerRange(ws.t)}
								<button
									type="button"
									class="link-btn small"
									data-testid="route-stop-map-{ws.index}"
									onclick={() => {
										route.selectedSampleIndex = ws.index;
										onshowtime(ws.t);
									}}
								>
									{tr('route.showOnMap')}
								</button>
							{:else}
								<span class="muted small">{tr('route.showOnMapOutOfRange')}</span>
							{/if}
						</div>
					</li>
				{/each}
			</ol>
		</section>
	{/if}

	<!-- Saved regular routes & pre-departure alerts (Lot D) -->
	{#if accounts}
		<section class="sub-block" aria-labelledby="route-saved-title" data-testid="route-saved-section">
			<h3 id="route-saved-title" class="eyebrow">{tr('route.savedTitle')}</h3>
			<p class="muted small">{tr('route.savedPrivate')}</p>

			{#if !signedIn}
				<p class="small">
					{tr('route.savedSignIn')} <a href="/login">{tr('route.savedSignInLink')}</a>
				</p>
			{:else}
				{#if route.plan}
					{#if route.plan.canSave}
						<form
							class="wp-input-row"
							onsubmit={(e) => {
								e.preventDefault();
								void route.saveCurrentRoute(saveName.trim() || summaryTitle);
							}}
						>
							<input
								type="text"
								class="input"
								maxlength="60"
								placeholder={tr('route.savedName')}
								aria-describedby={saveHint?.id}
								data-testid="route-save-name"
								bind:value={saveName}
							/>
							<button
								type="submit"
								class="btn small-btn"
								disabled={route.saveStatus === 'saving' || route.lacksStops || route.pathOutdated}
								data-testid="route-save-btn"
							>
								{route.saveStatus === 'saving' ? tr('route.savedSaving') : tr('route.savedSave')}
							</button>
						</form>
						{#if saveHint}
							<p id={saveHint.id} class="muted small" data-testid={saveHint.id}>{saveHint.text}</p>
						{/if}
						{#if saveErrorText}
							<p class="error small" role="alert" data-testid="route-save-error">
								{saveErrorText}
								{#if route.saveError === 'unauthorized'}
									<a href="/login">{tr('route.savedSignInLink')}</a>
								{/if}
							</p>
						{/if}
					{:else}
						<p class="muted small">{tr('route.savedCannotSave')}</p>
					{/if}
				{/if}

				{#if route.savedRoutes.length === 0}
					<p class="muted small">{tr('route.savedNone')}</p>
				{:else}
					<ul class="saved-list" data-testid="route-saved-list">
						{#each route.savedRoutes as sr (sr.id)}
							<li class="saved-item">
								<div class="row-between">
									<strong>{sr.name}</strong>
									<span class="small muted data">
										{tr(`route.profile.${sr.profile}` as Key)} · {formatDistance(sr.distanceM)}
									</span>
								</div>
								<div class="btn-row">
									<button
										type="button"
										class="mini-btn"
										data-testid="route-load-{sr.id}"
										onclick={() => route.loadSavedRoute(sr)}
									>
										{tr('route.savedLoad')}
									</button>
									<button
										type="button"
										class="mini-btn"
										data-testid="route-sched-edit-{sr.id}"
										onclick={() =>
											editingScheduleRouteId === sr.id
												? (editingScheduleRouteId = null)
												: openScheduleEditor(sr)}
									>
										{tr('route.scheduleTitle')}
									</button>
									<button
										type="button"
										class="mini-btn danger-txt"
										data-testid="route-delete-{sr.id}"
										onclick={() => void route.deleteSavedRoute(sr.id)}
									>
										{tr('route.savedDelete')}
									</button>
								</div>

								{#if editingScheduleRouteId === sr.id}
									<div class="sched-editor" data-testid="route-schedule-editor">
										<div class="chips">
											{#each ['outbound', 'return'] as const as dir (dir)}
												<button
													type="button"
													class="chip mini-chip"
													aria-pressed={schedDirection === dir}
													onclick={() => openScheduleEditor(sr, dir)}
												>
													{tr(dir === 'outbound' ? 'route.scheduleOutbound' : 'route.scheduleReturn')}
												</button>
											{/each}
										</div>
										<label class="check-row small">
											<input type="checkbox" bind:checked={schedEnabled} />
											{tr('route.scheduleEnabled')}
										</label>
										<div class="chips">
											{#each WEEKDAYS as day (day)}
												<button
													type="button"
													class="chip mini-chip"
													aria-pressed={schedWeekdays.includes(day)}
													onclick={() => toggleWeekday(day)}
												>
													{tr(`route.day.${day}` as Key)}
												</button>
											{/each}
										</div>
										<div class="sched-grid">
											<label class="small">
												{tr('route.scheduleTime')}
												<input type="time" class="input" bind:value={schedTime} />
											</label>
											<label class="small">
												{tr('route.scheduleLead')}
												<input type="number" class="input" min="15" max="180" bind:value={schedLeadMin} />
											</label>
											<label class="small">
												{tr('route.scheduleGusts')}
												<input type="number" class="input" min="20" max="150" bind:value={schedGust} />
											</label>
											<label class="small">
												{tr('route.scheduleVigilance')}
												<select class="input" bind:value={schedVigLevel}>
													<option value="">–</option>
													<option value="YELLOW">{tr('level.YELLOW')}</option>
													<option value="ORANGE">{tr('level.ORANGE')}</option>
													<option value="RED">{tr('level.RED')}</option>
												</select>
											</label>
										</div>
										<label class="check-row small">
											<input type="checkbox" bind:checked={schedSkipHolidays} />
											{tr('route.scheduleSkipHolidays')}
										</label>
										<label class="check-row small">
											<input type="checkbox" bind:checked={schedRain} />
											{tr('route.scheduleRain')}
										</label>
										<label class="check-row small">
											<input type="checkbox" bind:checked={schedHail} />
											{tr('route.scheduleHail')}
										</label>
										<label class="check-row small">
											<input type="checkbox" bind:checked={schedWindow30m} />
											{tr('route.scheduleWindow30m')}
										</label>
										<label class="check-row small">
											<input type="checkbox" bind:checked={schedQuietHours} />
											{tr('route.scheduleQuietHours')}
										</label>
										<div class="btn-row">
											<button
												type="button"
												class="btn small-btn"
												disabled={schedSaving}
												data-testid="route-schedule-save"
												onclick={() => void submitSchedule(sr.id)}
											>
												{tr('route.scheduleSave')}
											</button>
											{#if sr.schedules.some((s) => s.direction === schedDirection)}
												<button
													type="button"
													class="btn quiet small-btn"
													onclick={() => void route.deleteSchedule(sr.id, schedDirection)}
												>
													{tr('route.scheduleRemove')}
												</button>
											{/if}
										</div>
									</div>
								{/if}
							</li>
						{/each}
					</ul>
				{/if}
			{/if}
		</section>
	{/if}
</section>

<style>
	.route-panel {
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	.panel-head {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 8px;
	}
	h2 {
		font: 700 22px/1.1 var(--font-display);
	}
	.picking-banner {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		padding: 8px 10px;
		border: 1px solid var(--figure);
		border-radius: var(--radius);
		background: var(--figure-soft);
		font-size: 13px;
		font-weight: 600;
	}
	.summary-bar {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		padding: 8px 10px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--bg);
	}
	.summary-main {
		display: flex;
		flex-direction: column;
		min-width: 0;
	}
	.summary-name {
		font-size: 14px;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}
	.summary-meta {
		font-size: 12.5px;
		color: var(--muted);
	}
	.summary-actions {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 6px;
	}
	.drawer {
		display: flex;
		flex-direction: column;
		gap: 12px;
	}
	.field-group {
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.label-title {
		font-size: 13px;
		font-weight: 600;
	}
	.pace-row {
		align-items: center;
	}
	.row-between {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}
	.wp-card {
		display: flex;
		flex-direction: column;
		gap: 5px;
		padding: 8px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--bg);
	}
	.wp-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 6px;
		font-size: 13px;
		font-weight: 600;
	}
	.wp-tools {
		display: flex;
		gap: 4px;
	}
	.wp-input-row {
		display: flex;
		gap: 6px;
		align-items: center;
	}
	.wp-input-row .input {
		flex: 1;
		min-width: 0;
		padding: 6px 9px;
		font-size: 13.5px;
	}
	.wp-results {
		list-style: none;
		margin: 0;
		padding: 0;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		max-height: 180px;
		overflow-y: auto;
	}
	.wp-results li + li {
		border-top: 1px solid var(--line);
	}
	.wp-results button {
		display: flex;
		flex-direction: column;
		gap: 1px;
		width: 100%;
		padding: 6px 9px;
		border: 0;
		background: none;
		text-align: left;
		font-size: 13px;
		cursor: pointer;
	}
	.wp-results button:hover {
		background: var(--accent-soft);
	}
	.mini-btn {
		padding: 4px 8px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		font-size: 12px;
		font-weight: 500;
		cursor: pointer;
		white-space: nowrap;
	}
	.mini-btn.active {
		border-color: var(--accent);
		background: var(--accent-soft);
		color: var(--accent);
	}
	.danger-txt {
		color: var(--sev-red);
	}
	.link-btn {
		border: 0;
		background: none;
		padding: 0;
		color: var(--accent);
		font-size: 12.5px;
		font-weight: 600;
		text-decoration: underline;
		cursor: pointer;
	}
	.small-btn {
		padding: 6px 10px;
		font-size: 13px;
	}
	.mini-chip {
		padding: 3px 8px;
		font-size: 12px;
	}
	.file-label {
		display: inline-block;
	}
	.gmaps-form {
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.confirm-card,
	.error-box {
		display: flex;
		flex-direction: column;
		gap: 6px;
		padding: 9px 10px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--bg);
	}
	.confirm-card ul {
		margin: 0;
		padding-left: 18px;
	}
	.disclaimer {
		font-weight: 500;
	}
	.sub-block {
		display: flex;
		flex-direction: column;
		gap: 8px;
		padding-top: 10px;
		border-top: 1px solid var(--line);
	}
	.advisory {
		font-weight: 600;
	}
	.window-slots {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(112px, 1fr));
		gap: 6px;
	}
	.slot-btn {
		display: flex;
		flex-direction: column;
		align-items: flex-start;
		gap: 3px;
		padding: 7px 8px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		text-align: left;
		cursor: pointer;
	}
	.slot-btn[aria-pressed='true'] {
		border-color: var(--accent);
		background: var(--accent-soft);
	}
	.slot-btn.best {
		box-shadow: inset 0 0 0 1px var(--calm-ink);
	}
	.slot-delta {
		font-weight: 700;
		font-size: 13px;
	}
	.slot-time,
	.slot-metrics {
		font-size: 11.5px;
	}
	.warn-list,
	.stop-list,
	.saved-list {
		list-style: none;
		margin: 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: 6px;
	}
	.warn-item,
	.stop-item,
	.saved-item {
		display: flex;
		flex-direction: column;
		gap: 4px;
		padding: 8px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--bg);
	}
	.stop-item.selected {
		border-color: var(--accent);
		background: var(--accent-soft);
	}
	.stop-trigger {
		display: flex;
		flex-direction: column;
		gap: 4px;
		width: 100%;
		padding: 0;
		border: 0;
		background: none;
		text-align: left;
		cursor: pointer;
	}
	.stop-metrics {
		display: flex;
		flex-wrap: wrap;
		gap: 4px 10px;
	}
	.stop-actions {
		display: flex;
		justify-content: flex-end;
	}
	.sched-editor {
		display: flex;
		flex-direction: column;
		gap: 8px;
		margin-top: 6px;
		padding-top: 8px;
		border-top: 1px solid var(--line);
	}
	.sched-grid {
		display: grid;
		grid-template-columns: repeat(2, minmax(0, 1fr));
		gap: 6px;
	}
	.sched-grid .input {
		padding: 5px 7px;
		font-size: 13px;
	}
	.check-row {
		display: flex;
		align-items: center;
		gap: 6px;
		cursor: pointer;
	}
	.breaks-chip {
		align-self: flex-start;
	}
	.cutoff-banner {
		margin: 0;
		font-weight: 600;
		border-left: 3px solid var(--sev-orange);
		padding-left: 8px;
	}
	.mountain-slots {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(74px, 1fr));
		gap: 4px;
	}
	.mslot-btn {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 2px;
		padding: 5px 4px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--surface);
		cursor: pointer;
	}
	.mslot-btn[aria-pressed='true'] {
		border-color: var(--accent);
		background: var(--accent-soft);
	}
	.mslot-btn.best {
		box-shadow: inset 0 0 0 1px var(--calm-ink);
	}
	.mslot-btn.incomplete {
		opacity: 0.58;
	}
	.mslot-time {
		font-size: 12px;
		font-weight: 600;
	}
	.shelter-card {
		display: flex;
		flex-direction: column;
		gap: 3px;
		padding: 8px;
		border: 1px solid var(--line);
		border-radius: var(--radius);
		background: var(--bg);
	}
	.shelter-card p {
		margin: 0;
	}
</style>
