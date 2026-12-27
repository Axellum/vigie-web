<script lang="ts">
	// "Shall I go or not?", the short block of the home page: a drawing, the place, the answer in two or three words.
	// The drawings are still pictures for now; they are to come from the site's drawing engine (src/lib/scene).
	import beachClear from '#lib/assets/go/beach-clear.webp';
	import beachRain from '#lib/assets/go/beach-rain.webp';
	import roadClear from '#lib/assets/go/road-clear.webp';
	import roadNight from '#lib/assets/go/road-night.webp';
	import roadNightRain from '#lib/assets/go/road-night-rain.webp';
	import roadRain from '#lib/assets/go/road-rain.webp';
	import type { GoAnswer } from '#lib/goOrNot.js';
	import { tOr, translator, type Key, type Lang } from '#lib/i18n.js';

	interface Props {
		lang: Lang;
		activity: 'beach' | 'trip';
		/** The place or the trip. */
		name: string;
		answer: GoAnswer;
		tomorrow?: boolean;
		night?: boolean;
		href: string;
		hour: (t: number) => string;
	}
	let { lang, activity, name, answer: a, tomorrow = false, night = false, href, hour }: Props = $props();
	const tr = $derived(translator(lang));

	const clear = $derived(a.kind === 'yes' || a.kind === 'dry');
	const picture = $derived(
		activity === 'beach'
			? clear
				? beachClear
				: beachRain
			: night
				? clear
					? roadNight
					: roadNightRain
				: clear
					? roadClear
					: roadRain
	);
	const head = $derived(
		tr(
			(
				{
					warning: 'go.no',
					unknown: 'go.unknown',
					yes: 'go.yes',
					dry: 'go.yes',
					wait: 'go.wait',
					no: 'go.no',
					wet: 'go.wet'
				} as const
			)[a.kind]
		)
	);
	const line = $derived.by(() => {
		if (a.kind === 'warning')
			return tr(a.warning.level === 'RED' ? 'go.red' : 'go.orange', {
				what: tOr(lang, `phen.${a.warning.phenomenon ?? 'other'}`, a.warning.phenomenon ?? '')
			});
		if (a.kind === 'unknown') return tr(`go.unread.${a.what}` as Key);
		if (a.kind === 'yes')
			return tr(a.cool ? 'go.windowCool' : 'go.window', { from: hour(a.from), to: hour(a.to) });
		if (a.kind === 'wait') return a.minutes ? tr('go.minutes', { n: a.minutes }) : tr('go.shower');
		if (a.kind === 'no') return tr(`go.why.${a.why}` as Key);
		return a.kind === 'dry' ? tr('go.noRain') : null;
	});
	const more = $derived(
		a.kind === 'yes' && a.rainAt != null ? tr('go.rainAt', { at: hour(a.rainAt) }) : null
	);
</script>

<a class="go" {href} data-testid="go-{activity}" data-answer={a.kind}>
	<img src={picture} alt="" width="480" height="400" />
	<span class="words">
		<small
			>{name}{#if tomorrow}{' · '}{tr('go.tomorrow')}{/if}</small
		>
		<b>{head}</b>
		{#if line}<em>{line}</em>{/if}
		{#if more}<span class="more">{more}</span>{/if}
	</span>
</a>

<style>
	.go {
		flex: 1 1 320px;
		min-width: 0;
		display: grid;
		grid-template-columns: minmax(104px, 33%) minmax(0, 1fr);
		min-height: 128px;
		overflow: hidden;
		border: 1px solid var(--line);
		border-radius: 18px;
		background: var(--surface);
		color: var(--ink);
		text-decoration: none;
	}
	img {
		width: 100%;
		height: 100%;
		/* The picture follows the height of the words, it never sets it. */
		min-height: 0;
		position: relative;
		object-fit: cover;
		contain: size;
	}
	.words {
		align-self: center;
		padding: 12px 18px;
		display: flex;
		flex-direction: column;
		min-width: 0;
	}
	small {
		font-size: 14px;
		font-weight: 600;
		color: var(--muted);
	}
	b {
		font: 400 30px/1.15 var(--font-display);
		letter-spacing: -0.02em;
	}
	em {
		font-style: normal;
		font-weight: 600;
		font-size: 17px;
		line-height: 1.3;
	}
	.more {
		font-size: 14px;
		color: var(--muted);
	}
</style>
