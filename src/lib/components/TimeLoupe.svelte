<script lang="ts">
	// The bar of the forecasts at the foot of the home map once a place is chosen: every forecast of the API in one strip whose
	// scale gets finer near now (`timeLoupe.ts`). The hour in 5-minute steps, the next hours in 15-minute steps (AROME-PI), the
	// hours of about three days, then the days to the last one. Rows: the sky, the temperature (a curve, then each day's low and
	// high, or one curve through their hours where the answer gives them: `temp_hourly`), the rain (bars in mm/h, then mm a day),
	// the gusts, the chance of rain of the ensemble forecasts. The moment the map's
	// pills show stays chosen here: its buttons above the strip, its yellow cursor in it, a click in the strip picks the nearest.
	// Folded, only the buttons are left; the choice is kept in this browser.
	import { sourceName } from '#lib/sourceNames.js';
	import { onMount } from 'svelte';
	import MomentBar from '#lib/components/MomentBar.svelte';
	import { calendarDay, percent, number, dayWords } from '#lib/format.js';
	import { rounded } from '#lib/rounded.js';
	import { translator, type Lang } from '#lib/i18n.js';
	import { LOCALE } from '#lib/langRules.js';
	import {
		dayCurve,
		dayStart,
		loupeHourlySeries,
		loupeSegments,
		loupeT,
		lowTop,
		loupeX,
		nearestChoice,
		nightsOf,
		fitText,
		curveFigures,
		highOf,
		lowOf,
		rainHeight,
		type LoupeSegment
	} from '#lib/timeLoupe.js';
	import { momentTime, type Moment } from '#lib/townWeather.js';
	import type { PointWeather } from '#lib/types.js';
	import { speed, speedLabel, temperature, type Units } from '#lib/units.js';
	import { atNight, boardPalette, rainColour, tempColour, wmoKind } from '#lib/widget/board.js';
	import { siteTheme } from '#lib/siteTheme.svelte.js';
	import { dayRainColour, LOUPE_NIGHT, stripTone } from '#lib/widget/stripTones.js';
	import { hourLabel, iconSvg } from '#lib/widget/boardArt.js';

	let {
		lang,
		w,
		now,
		units,
		dark,
		name = null,
		choices = [],
		selected = $bindable(0),
		mapAt = null,
		onpick = undefined,
		height = $bindable(0)
	}: {
		lang: Lang;
		w: PointWeather;
		now: number;
		units: Units;
		dark: boolean;
		name?: string | null;
		choices?: Moment[];
		selected?: number;
		/** The instant the map shows when its ruler of time chooses it (then a click on the strip goes to `onpick`). */
		mapAt?: number | null;
		onpick?: (t: number) => void;
		height?: number;
	} = $props();
	const tr = $derived(translator(lang));
	const P = $derived(boardPalette(dark ? 'dark' : 'light'));
	const night = $derived(LOUPE_NIGHT[dark ? 'dark' : 'light']);
	const off = $derived(w.utcOffsetS ?? 0);

	const FOLD_KEY = 'vigie.loupe.folded';
	/** A phone held sideways: the strip alone is higher than the map. Folded whatever was kept, and what is chosen there is not. */
	const LOW = '(min-width: 520px) and (max-height: 480px) and (orientation: landscape)';
	let folded = $state(false);
	onMount(() => {
		const low = matchMedia(LOW);
		const read = () => {
			try {
				const kept = low.matches ? '1' : localStorage.getItem(FOLD_KEY);
				// Folded at first on a phone, where the strip would hide most of the map.
				folded = kept == null ? matchMedia('(max-width: 520px)').matches : kept === '1';
			} catch {
				/* no storage: as it first is */
			}
		};
		read();
		// The phone turned.
		low.addEventListener('change', read);
		return () => low.removeEventListener('change', read);
	});
	function toggle() {
		folded = !folded;
		if (matchMedia(LOW).matches) return;
		try {
			localStorage.setItem(FOLD_KEY, folded ? '1' : '0');
		} catch {
			/* no storage: kept for this page only */
		}
	}

	// The strip is as wide as the map, never under 880 px (a phone scrolls it sideways).
	let box = $state(0);
	const W = $derived(Math.max(880, Math.round(box || 1200)));
	const segs = $derived(loupeSegments(w, now, W));
	const x = (t: number) => loupeX(segs, t);

	// The rows, top to bottom.
	const Y = {
		head: 0,
		icon: 34,
		temp: 58,
		tempH: 50,
		rain: 124,
		rainH: 36,
		gust: 166,
		gustH: 20,
		chance: 192,
		axis: 222
	};
	const H = 228;

	const r1 = (v: number) => Math.round(v * 10) / 10;
	const esc = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
	const txt = (
		px: number,
		py: number,
		size: number,
		fill: string,
		words: string,
		o: { weight?: number; anchor?: string } = {}
	) =>
		`<text x="${r1(px)}" y="${r1(py)}" font-size="${size}" font-weight="${o.weight ?? 500}" fill="${fill}" text-anchor="${o.anchor ?? 'start'}">${esc(words)}</text>`;
	// Rounded as the colour of the figure is read (`rounded`, in `tempColour`): they cannot part.
	const deg = (c: number) => `${number(lang, temperature(c, units.temperature), 0)}°`;
	// The gradient of the curves of temperatures, one per loupe.
	const uid = $props.id();
	const gradId = `loupe-temp-${uid}`;
	type Box = { x: number; y: number; w: number; h: number };
	/**
	 * The freezing point across the temperatures, from `x0` to `x1` at `y`, where they go through 0 °C (one below and one above):
	 * dashed, in the colour of 0 °C, giving way, 2 px each side, to the figures written across it (`holes`), as the card's
	 * `freezeLine`. Its figure over its left end, else under it, else at its right end (past the width of a narrow screen),
	 * where no figure covers it: over the left end alone, the temperature of now, near 0 °C, hid it.
	 */
	const freezeLine = (vals: number[], y: number, x0: number, x1: number, holes: Box[]): string => {
		if (!vals.some((v) => v < 0) || !vals.some((v) => v > 0)) return '';
		const meets = (a: Box, b: Box) =>
			a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;
		const col = tempColour(P, 0, 'loupe'),
			words = deg(0),
			lw = words.length * 6 + 2,
			label = [
				{ x: x0 + 3, y: y - 13, w: lw, h: 12 },
				{ x: x0 + 3, y: y + 2, w: lw, h: 12 },
				{ x: x1 - lw - 3, y: y - 13, w: lw, h: 12 },
				{ x: x1 - lw - 3, y: y + 2, w: lw, h: 12 }
			].find((l) => !holes.some((b) => meets(b, l)));
		const gaps = holes
			.filter((b) => b.y <= y + 1 && y - 1 <= b.y + b.h)
			.map((b) => [b.x - 2, b.x + b.w + 2])
			.sort((a, b) => a[0] - b[0]);
		let at = x0,
			d = '';
		for (const [a, b] of gaps) {
			if (a > at) d += `M${r1(at)} ${r1(y)}H${r1(a)}`;
			at = Math.max(at, b);
		}
		if (at < x1) d += `M${r1(at)} ${r1(y)}H${r1(x1)}`;
		return (
			`<path d="${d}" fill="none" stroke="${col}" stroke-width="1.3" stroke-dasharray="5 4" data-freeze="0"/>` +
			(label ? txt(label.x, label.y + 10, 10, col, words, { weight: 700 }) : '')
		);
	};
	const gustFig = (kmh: number) => `${Math.round(speed(kmh, units.wind))}`;
	const localHour = (t: number) => new Date((t + off) * 1000).getUTCHours();
	const localDate = (t: number) => new Date((t + off) * 1000).toISOString().slice(0, 10);
	const series = $derived(loupeHourlySeries(w));
	const lastBaseT = $derived(w.hourly?.length ? w.hourly[w.hourly.length - 1].t : -Infinity);

	// The hourly + 3-hour medium-range value of a series at any instant, interpolated between points.
	function at(key: 'tempC' | 'windGustKmh', t: number): number | null {
		const hs = series;
		for (let i = 0; i < hs.length - 1; i++) {
			const a = hs[i],
				b = hs[i + 1];
			if (t >= a.t && t <= b.t && a[key] != null && b[key] != null)
				return (a[key] as number) + (((b[key] as number) - (a[key] as number)) * (t - a.t)) / (b.t - a.t);
		}
		return null;
	}

	const segName = (g: LoupeSegment) =>
		g.key === 'nowcast'
			? tr(g.to - g.from <= 1800 + 300 ? 'loupe.nowcastHalf' : 'loupe.nowcast')
			: g.key === 'short'
				? tr('loupe.short', { hours: Math.round((g.to - now) / 3600) })
				: g.key === 'hourly'
					? tr('loupe.hourly')
					: tr('loupe.daily', { day: lastDay(localDate(g.to - 43_200)) });
	const segStep = (g: LoupeSegment) =>
		tr(
			g.stepS === 300
				? 'loupe.step5'
				: g.stepS === 900
					? 'loupe.step15'
					: g.stepS === 3600
						? 'loupe.stepHour'
						: 'loupe.stepDay'
		);
	/** The last day of a stretch, after « Jusqu’au »: « mercredi 23 », "Wed 23". */
	const lastDay = (date: string) =>
		lang === 'fr'
			? dayWords(lang, new Date(`${date}T12:00:00Z`), 'UTC').replace(/ \S+$/, '')
			: calendarDay(lang, date, true);
	const segSource = (g: LoupeSegment) =>
		g.key === 'nowcast'
			? tr('loupe.srcNowcast')
			: g.key === 'short'
				? tr('loupe.srcShort')
				: sourceName(lang, w.provider ?? '');
	const segColour = (g: LoupeSegment) =>
		g.key === 'nowcast' ? P.rain : g.key === 'short' ? P.wind : g.key === 'hourly' ? P.orange : P.t3;

	// The days the daily stretch draws, each a column.
	const days = $derived.by(() => {
		const g = segs.find((s) => s.key === 'daily');
		if (!g) return [];
		return w.daily
			.map((d) => ({ d, t: dayStart(d.date, off) }))
			.filter((e) => e.t >= g.from - 60 && e.t < g.to)
			.map((e) => ({ ...e, x0: x(e.t), x1: x(e.t + 86_400) }));
	});

	// The days as one temperature curve through their hours (`temp_hourly`), as on the Meridien screen: the days it goes through
	// whole, from the start of the daily stretch; the days after it keep their low and high.
	const curve = $derived(
		days.length
			? dayCurve(w.tempHourly, days[0].t, [...days.map((e) => e.t), days[days.length - 1].t + 86_400])
			: null
	);
	const onCurve = (i: number) => !!curve && i < curve.days && !!curve.ext[i];

	// A narrow day column writes its day as "J 3" and its rain without "mm".
	const narrowDays = $derived(days.length > 0 && days[0].x1 - days[0].x0 < 46);
	const dayAxis = (date: string) => {
		if (!narrowDays) return calendarDay(lang, date, true);
		const wd = new Intl.DateTimeFormat(LOCALE[lang], {
			weekday: 'narrow',
			timeZone: 'UTC'
		}).format(new Date(`${date}T12:00:00Z`));
		return `${wd} ${Number(date.slice(8))}`;
	};

	// The instant of a moment of the map; a day is drawn at its noon.
	function choiceTime(m: Moment): number | null {
		if (m.kind !== 'day') return momentTime(m, now, off);
		const midnight = Math.floor((now + off) / 86_400) * 86_400 - off;
		return midnight + m.days * 86_400 + 12 * 3600;
	}
	const chosenT = $derived(mapAt ?? (choices[selected] ? choiceTime(choices[selected]) : null));

	const drawing = $derived.by(() => {
		let s = '';
		const last = segs[segs.length - 1];
		if (!last) return s;
		// The stretches: a band each, its colour on top, its name, step and source written in its head.
		segs.forEach((g, i) => {
			s += `<rect x="${r1(g.x0 + 1)}" y="0" width="${r1(g.x1 - g.x0 - 2)}" height="${H - 18}" rx="8" fill="${P.text}" opacity="${i % 2 ? 0.05 : 0.025}"/>`;
			s += `<rect x="${r1(g.x0 + 1)}" y="0" width="${r1(g.x1 - g.x0 - 2)}" height="3" rx="1.5" fill="${segColour(g)}"/>`;
			const room = g.x1 - g.x0 - 14;
			s += txt(g.x0 + 8, 16, 12, P.text, fitText(segName(g), room, 6.8), { weight: 700 });
			s += txt(
				g.x0 + 8,
				29,
				10,
				segColour(g),
				fitText([segStep(g), segSource(g)].filter(Boolean).join(' · '), room)
			);
		});

		// The rows that have no name at their place: the unit of the gusts beside now.
		s += txt(
			x(now) + 4,
			Y.gust + 9,
			9.5,
			P.wind,
			tr('loupe.gustUnit', { unit: speedLabel(lang, units.wind) })
		);

		// --- the sky: one icon every hour in the first hours, every three hours after (hourly + mediumHourly), one a day at the end
		const hs = series.filter((h) => h.t >= now - 1800);
		const hourEnd = segs.find((g) => g.key === 'hourly')?.to ?? now;
		const c = w.current;
		const kindNow = atNight(wmoKind(c?.code ?? hs[0]?.weatherCode), hs[0]?.isDay !== false);
		s += iconSvg(P, kindNow, 22, { x: x(now) + 14, y: Y.icon + 11 });
		let lastIcon = x(now) + 14;
		for (const h of hs) {
			const step = h.t > lastBaseT ? 3 * 3600 : 3600;
			if (h.t + step > hourEnd || h.t < now + 1800) continue;
			const px = x(Math.min(h.t + step / 2, hourEnd));
			if (px - lastIcon < 34) continue;
			if (h.t <= lastBaseT && h.t - now > 6 * 3600 && localHour(h.t) % 3 !== 0) continue;
			s += iconSvg(P, atNight(wmoKind(h.weatherCode), h.isDay !== false), 20, { x: px, y: Y.icon + 11 });
			lastIcon = px;
		}
		for (const e of days) s += iconSvg(P, wmoKind(e.d.code), 20, { x: (e.x0 + e.x1) / 2, y: Y.icon + 11 });

		// --- the temperature: a curve over the hours and 3h medium range, then over the hours of the days where the answer gives
		// them (`temp_hourly`: the nights in bands behind it, a point and the temperature at its peaks and dips, at their hour),
		// each other day's low and high as a bar
		const temps: number[] = [];
		hs.forEach((h) => h.tempC != null && h.t <= hourEnd && temps.push(h.tempC));
		days.forEach((e, i) => {
			const lo = onCurve(i) ? curve!.ext[i]!.lo : lowOf(e.d),
				hi = onCurve(i) ? curve!.ext[i]!.hi : highOf(e.d);
			if (lo != null) temps.push(lo);
			if (hi != null) temps.push(hi);
		});
		if (c?.tempC != null) temps.push(c.tempC);
		if (temps.length) {
			const lo = Math.min(...temps) - 0.5,
				hi = Math.max(...temps) + 0.5;
			const ty = (v: number) => Y.temp + Y.tempH - ((v - lo) / (hi - lo || 1)) * Y.tempH;
			if (curve && w.lat != null && w.lon != null)
				for (let i = 0; i < curve.days; i++) {
					if (!onCurve(i)) continue;
					for (const [a, b] of nightsOf(w.lat, w.lon, days[i].t, days[i].t + 86_400))
						s += `<rect x="${r1(x(a))}" y="${Y.temp - 14}" width="${r1(x(b) - x(a))}" height="${Y.tempH + 30}" fill="${night.ink}" fill-opacity="${night.share}" data-night=""/>`;
				}
			// Each degree in the colour of the one table of the card (`tempColour`, frost apart): the figures, readable on the night
			// bands as on the page (`loupe`), and the curves in a gradient through the colours of their points; the freezing point
			// dashed across where they go through 0 °C (the card's `tempStops` and `freezeLine`, the owner's « Gel B » of
			// 2026-12-20). The line goes under the curves, drawn last, once the boxes of the figures it must give way to are known.
			const under = s.length,
				stops: { x: number; v: number }[] = [],
				figs: { x: number; y: number; w: number; h: number }[] = [];
			const fig = (
				px: number,
				py: number,
				size: number,
				v: number,
				o: { weight?: number; anchor?: string } = {}
			) => {
				const words = deg(v),
					bw = words.length * size * 0.6 + 2;
				figs.push({ x: o.anchor === 'middle' ? px - bw / 2 : px, y: py - size, w: bw, h: size + 2 });
				return txt(px, py, size, tempColour(P, v, 'loupe'), words, o);
			};
			let d = '';
			const first = c?.tempC ?? at('tempC', now);
			if (first != null) {
				d = `M${r1(x(now))} ${r1(ty(first))}`;
				stops.push({ x: x(now), v: first });
			}
			for (let t = Math.ceil(now / 900) * 900; t <= hourEnd; t += t < now + 5 * 3600 ? 900 : 3600) {
				const v = at('tempC', t);
				if (v != null) {
					d += `${d ? 'L' : 'M'}${r1(x(t))} ${r1(ty(v))}`;
					stops.push({ x: x(t), v });
				}
			}
			if (d)
				s += `<path d="${d}" fill="none" stroke="url(#${gradId})" stroke-width="2.4" stroke-linejoin="round" data-curve="hours"/>`;
			if (first != null) s += fig(x(now) + 4, ty(first) - 5, 11.5, first, { weight: 700 });
			let lastLabel = x(now) + 30;
			for (const h of hs) {
				const isMed = h.t > lastBaseT;
				if (h.tempC == null || h.t > hourEnd - 3600 || h.t < now + 3600) continue;
				if (isMed ? Math.round(h.t / 3600) % 6 !== 0 : localHour(h.t) % 6 !== 0) continue;
				const px = x(h.t);
				if (px - lastLabel < 36) continue;
				s += fig(px, ty(h.tempC) - 5, 10.5, h.tempC, { anchor: 'middle' });
				lastLabel = px;
			}
			if (curve) {
				// The curve of the days goes on from the end of the hours (that joint is never written), in the same line.
				const joint = at('tempC', hourEnd);
				const pts = [
					...(joint != null && curve.pts[0].t - hourEnd <= 4 * 3600 ? [{ t: hourEnd, v: joint }] : []),
					...curve.pts
				];
				for (const p of pts) stops.push({ x: x(p.t), v: p.v });
				s += `<path d="${pts.map((p, i) => `${i ? 'L' : 'M'}${r1(x(p.t))} ${r1(ty(p.v))}`).join('')}" fill="none" stroke="url(#${gradId})" stroke-width="2.4" stroke-linejoin="round" data-curve="days"/>`;
				// Its peaks above, its dips below, in the order of the hours, inside the strip; one over another is left out.
				const laid: { x: number; y: number; w: number; h: number }[] = [];
				for (const tp of curveFigures(
					pts,
					days.slice(0, curve.days).map((e) => e.d),
					days.map((e) => e.t),
					pts.length > curve.pts.length ? hourEnd : now
				)) {
					const p = pts[tp.i],
						px = x(p.t),
						py = ty(p.v),
						words = deg(p.v),
						size = tp.top ? 10 : 9.5,
						bw = words.length * size * 0.6 + 2;
					const box = {
						x: Math.min(Math.max(px - bw / 2, days[0].x0), W - bw),
						y: tp.top ? py - 6 - size : lowTop(temps, ty(0), p.v, py + 13 - size, size + 2),
						w: bw,
						h: size + 2
					};
					if (
						laid.some(
							(q) => box.x < q.x + q.w && q.x < box.x + box.w && box.y < q.y + q.h && q.y < box.y + box.h
						)
					)
						continue;
					laid.push(box);
					s += `<circle cx="${r1(px)}" cy="${r1(py)}" r="2.6" fill="${P.card}" stroke="${tempColour(P, p.v)}" stroke-width="1.6"/>`;
					s += fig(box.x + bw / 2, box.y + size, size, p.v, {
						anchor: 'middle',
						weight: tp.top ? 700 : 500
					});
				}
			}
			days.forEach((e, i) => {
				const lo = lowOf(e.d),
					hi = highOf(e.d);
				if (onCurve(i) || lo == null || hi == null) return;
				const cx = (e.x0 + e.x1) / 2;
				s += `<line x1="${r1(cx)}" x2="${r1(cx)}" y1="${r1(ty(hi))}" y2="${r1(ty(lo))}" stroke="${tempColour(P, (lo + hi) / 2)}" stroke-width="6" stroke-linecap="round"/>`;
				s += fig(cx, ty(hi) - 6, 10, hi, { anchor: 'middle', weight: 700 });
				s += fig(cx, lowTop(temps, ty(0), lo, ty(lo) + 3.5, 11.5) + 9.5, 9.5, lo, { anchor: 'middle' });
			});
			stops.sort((a, b) => a.x - b.x);
			const grad = stops.length
				? `<defs><linearGradient id="${gradId}" gradientUnits="userSpaceOnUse" x1="0" x2="${W}" y1="0" y2="0">${stops
						.map((p) => `<stop offset="${r1((p.x / W) * 100)}%" stop-color="${tempColour(P, p.v)}"/>`)
						.join('')}</linearGradient></defs>`
				: '';
			s = s.slice(0, under) + grad + freezeLine(temps, ty(0), x(now), W, figs) + s.slice(under);
		}

		// --- the rain: mm/h in bars, finer near now; mm a day at the end
		const base = Y.rain + Y.rainH;
		s += `<line x1="0" x2="${r1(days[0]?.x0 ?? last.x1)}" y1="${base + 0.5}" y2="${base + 0.5}" stroke="${P.rule}"/>`;
		const bar = (x0: number, x1: number, mmH: number) => {
			const h = rainHeight(mmH, Y.rainH);
			return `<rect x="${r1(x0 + 0.6)}" y="${r1(base - h)}" width="${r1(Math.max(1, x1 - x0 - 1.2))}" height="${r1(h)}" rx="1.5" fill="${mmH <= 0.05 ? P.hollow : rainColour(P, mmH)}"/>`;
		};
		const nc = segs.find((g) => g.key === 'nowcast');
		if (nc && w.rain?.rate5mMmH) {
			const start = w.rain.startUtc ?? now;
			w.rain.rate5mMmH.forEach((v, i) => {
				const a = start + i * 300;
				if (a + 300 > nc.from) s += bar(x(Math.max(a, nc.from)), x(a + 300), v);
			});
		}
		const st = segs.find((g) => g.key === 'short');
		if (st)
			for (const p of w.shortTerm?.steps ?? [])
				if (p.t - 900 >= st.from - 1 && p.t <= st.to && p.rainMm != null)
					s += bar(x(p.t - 900), x(p.t), p.rainMm * 4);
		const hg = segs.find((g) => g.key === 'hourly');
		if (hg)
			for (const h of series) {
				const step = h.t > lastBaseT ? 3 * 3600 : 3600;
				if (h.t >= hg.from - 1 && h.t < hg.to && h.precipMm != null)
					s += bar(x(h.t), x(Math.min(h.t + step, hg.to)), h.precipMm);
			}
		for (const e of days) {
			const mm = e.d.rainMm ?? 0;
			const h = mm < 0.5 ? 1.5 : Math.max(3, Math.sqrt(Math.min(mm, 30) / 30) * (Y.rainH - 12));
			const pad = Math.min(8, (e.x1 - e.x0) * 0.25);
			const bw = Math.max(4, e.x1 - e.x0 - 2 * pad);
			s += `<rect x="${r1(e.x0 + pad)}" y="${r1(base - h)}" width="${r1(bw)}" height="${r1(h)}" rx="2" fill="${mm < 0.5 ? P.hollow : rainColour(P, e.d.rainPeakMmH ?? 0)}"/>`;
			if (mm >= 0.5)
				s += txt(
					Math.min((e.x0 + e.x1) / 2, W - 16),
					base - h - 3,
					9.5,
					// In the class of the day's wettest hour, as the card's and the days of the pages, in the site's theme
					// itself (`siteTheme.tone`): until it is known (on the server), the palette's one blue of rain.
					dayRainColour(siteTheme.tone, e.d, 'loupe') ?? P.rain,
					narrowDays ? `${Math.round(mm)}` : `${Math.round(mm)} mm`,
					{ anchor: 'middle' }
				);
		}
		s += txt(x(now) + 4, Y.rain + 6, 9.5, P.rain, tr('loupe.mmH'));

		// --- the gusts: AROME-PI's steps then the hours and 3h medium range, a dot a day after
		const gy = (v: number) => Y.gust + Y.gustH - (Math.min(v, 100) / 100) * Y.gustH;
		// A figure of the wind in the colour of its step, as the card's peak of the gusts; the curve keeps the wind's blue. By the
		// site's theme, as the rain: until it is known (on the server), that blue; under the first step, the ink of a figure.
		const windInk = (kind: 'wind' | 'gust', v: number) =>
			siteTheme.tone == null ? P.wind : (stripTone(siteTheme.tone, kind, v, 'loupe') ?? P.t2);
		let g = '';
		const short = st ? (w.shortTerm?.steps ?? []).filter((p) => p.gustKmh != null && p.t <= st.to) : [];
		for (const p of short) g += `${g ? 'L' : 'M'}${r1(x(p.t))} ${r1(gy(p.gustKmh as number))}`;
		const fromH = st ? st.to : now;
		for (const h of series)
			if (h.t >= fromH && h.t <= hourEnd && h.windGustKmh != null)
				g += `${g ? 'L' : 'M'}${r1(x(h.t))} ${r1(gy(h.windGustKmh))}`;
		if (g) s += `<path d="${g}" fill="none" stroke="${P.wind}" stroke-width="1.8" stroke-linejoin="round"/>`;
		const gustMax = Math.max(
			0,
			...short.map((p) => p.gustKmh as number),
			...series.filter((h) => h.t >= now && h.t <= hourEnd).map((h) => h.windGustKmh ?? 0)
		);
		if (gustMax > 0) {
			const peak =
				short.find((p) => p.gustKmh === gustMax)?.t ??
				series.find((h) => h.t >= now && h.windGustKmh === gustMax)?.t;
			if (peak != null)
				s += txt(x(peak), gy(gustMax) - 3, 9.5, windInk('gust', gustMax), gustFig(gustMax), {
					anchor: 'middle',
					weight: 700
				});
		}
		for (const e of days) {
			if (e.d.windMaxKmh == null) continue;
			const cx = (e.x0 + e.x1) / 2;
			const ink = windInk('wind', e.d.windMaxKmh);
			s += `<circle cx="${r1(cx)}" cy="${r1(gy(e.d.windMaxKmh))}" r="3" fill="${ink}"/>`;
			s += txt(cx, gy(e.d.windMaxKmh) - 5, 9.5, ink, gustFig(e.d.windMaxKmh), { anchor: 'middle' });
		}

		// --- the chance of rain: the ensemble's windows of three hours, then each day's
		const chip = (x0: number, x1: number, pct: number) =>
			`<rect x="${r1(x0 + 0.6)}" y="${Y.chance}" width="${r1(Math.max(0, x1 - x0 - 1.2))}" height="15" rx="3" fill="${P.rain}" opacity="${r1(0.12 + pct / 125)}"/>` +
			(x1 - x0 > 22
				? txt((x0 + x1) / 2, Y.chance + 11, 9.5, P.text, percent(lang, pct), { anchor: 'middle' })
				: '');
		for (const win of w.probabilities?.windows ?? []) {
			if (win.rain1Pct == null || win.to <= now) continue;
			const x1 = Math.min(x(win.to), days[0]?.x0 ?? W);
			s += chip(x(Math.max(win.to - 3 * 3600, now)), x1, win.rain1Pct);
		}
		for (const e of days) if (e.d.rainProbabilityPct != null) s += chip(e.x0, e.x1, e.d.rainProbabilityPct);

		// --- the axis: minutes in the hour, hours, then midnights with the day's name, then the days
		let lastAxis = -99;
		let lastStrong = false;
		const tick = (px: number, words: string, strong = false) => {
			// A day's name is wider than an hour: the next label keeps further from it.
			if (px - lastAxis < (strong ? 40 : lastStrong ? 50 : 34)) return;
			lastStrong = strong;
			s += txt(px + 2, Y.axis, strong ? 10.5 : 9.5, strong ? P.text : P.t3, words, {
				weight: strong ? 700 : 500
			});
			lastAxis = px;
		};
		if (nc)
			for (let t = Math.ceil(nc.from / 900) * 900; t < nc.to; t += 900) tick(x(t), hourLabel(lang, t, off));
		const hourStart = (nc ?? st)?.to ?? now;
		for (let t = Math.ceil(hourStart / 3600) * 3600; t < hourEnd; t += 3600) {
			const lh = localHour(t);
			if (lh === 0) {
				s += `<line x1="${r1(x(t))}" x2="${r1(x(t))}" y1="34" y2="${Y.axis - 11}" stroke="${P.rule}"/>`;
				tick(x(t), calendarDay(lang, localDate(t), true), true);
			} else if (t < (st?.to ?? now) + 3600 || lh % 6 === 0) tick(x(t), hourLabel(lang, t, off));
		}
		for (const e of days) {
			lastAxis = -99;
			s += txt((e.x0 + e.x1) / 2, Y.axis, 9.5, P.t3, dayAxis(e.d.date), { anchor: 'middle' });
		}

		// --- now, and the moment the map shows
		s += `<line x1="${r1(x(now))}" x2="${r1(x(now))}" y1="34" y2="${Y.axis - 11}" stroke="${P.text}" stroke-width="2"/>`;
		if (chosenT != null && chosenT > now + 600) {
			const cx = x(chosenT);
			s += `<rect x="${r1(cx - 1.5)}" y="34" width="3" height="${Y.axis - 45}" fill="${P.yellow}"/>`;
		}
		return s;
	});

	const label = $derived(
		tr('loupe.label', { segments: segs.map((g) => `${segName(g)} (${segStep(g)})`).join(', ') })
	);

	function pick(e: MouseEvent) {
		if (!choices.length && !onpick) return;
		const rect = (e.currentTarget as HTMLElement).getBoundingClientRect();
		const t = loupeT(segs, e.clientX - rect.left);
		if (onpick) return onpick(t);
		const times = choices.map(choiceTime);
		const i = nearestChoice(times, t);
		if (i >= 0) selected = i;
	}
</script>

<div class="loupe" class:folded data-testid="time-loupe" bind:clientHeight={height}>
	<div class="top">
		<button
			type="button"
			class="fold"
			aria-expanded={!folded}
			aria-label={tr(folded ? 'loupe.unfold' : 'loupe.fold')}
			title={tr(folded ? 'loupe.unfold' : 'loupe.fold')}
			onclick={toggle}
		>
			<svg width="14" height="14" viewBox="0 0 14 14" aria-hidden="true"
				><path
					d={folded ? 'M3 9l4-4 4 4' : 'M3 5l4 4 4-4'}
					fill="none"
					stroke="currentColor"
					stroke-width="2"
				/></svg
			>
		</button>
		<span class="title">{name ? tr('loupe.titleAt', { place: name }) : tr('loupe.title')}</span>
		{#if choices.length}
			<MomentBar {lang} {choices} {now} inline bind:selected />
		{/if}
	</div>
	{#if !folded}
		<div class="strip" bind:clientWidth={box}>
			<!-- The buttons of the moments above (or the ruler of time) say the same to a keyboard; a click here is a shortcut. -->
			<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_noninteractive_element_interactions -->
			<div class="draw" role="img" aria-label={label} style:width="{W}px" onclick={pick}>
				<svg width={W} height={H} viewBox="0 0 {W} {H}" font-family="var(--font-body)">
					<!-- eslint-disable-next-line svelte/no-at-html-tags -->
					{@html drawing}
				</svg>
			</div>
		</div>
	{/if}
</div>

<style>
	.loupe {
		position: absolute;
		left: 10px;
		right: 10px;
		bottom: 30px;
		z-index: 4;
		padding: 6px 8px 4px;
		background: color-mix(in srgb, var(--surface) 95%, transparent);
		border: 1px solid var(--line);
		border-radius: 12px;
		box-shadow: 0 2px 12px rgba(0, 0, 0, 0.2);
	}
	.top {
		display: flex;
		align-items: center;
		gap: 8px;
		min-width: 0;
	}
	.title {
		flex: none;
		color: var(--ink);
		font: 700 12.5px/1.2 var(--font-body);
	}
	.fold {
		flex: none;
		display: grid;
		place-items: center;
		width: 26px;
		height: 26px;
		padding: 0;
		border: 1px solid var(--line);
		border-radius: 8px;
		background: none;
		color: var(--ink);
		cursor: pointer;
	}
	.strip {
		margin-top: 6px;
		overflow-x: auto;
		scrollbar-width: thin;
	}
	.draw {
		cursor: pointer;
	}
	.draw svg {
		display: block;
	}
	@media (max-width: 899px) {
		.title {
			display: none;
		}
	}
	@media (max-width: 520px) {
		.loupe {
			bottom: 50px;
			left: 6px;
			right: 6px;
		}
	}
</style>
