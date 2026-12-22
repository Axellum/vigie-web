<script lang="ts">
	import { number } from '#lib/format.js';
	import type { Lang } from '#lib/i18n.js';
	import { rainTone } from '#lib/widget/stripTones.js';
	import { boardPalette, rainColour } from '#lib/widget/board.js';
	import type { TvRain } from '../model.js';
	import { tvText, type TvKey } from '../text.js';

	// The rain of the next hour, in the middle of the head so that every preset and every panel has it: one bar per step of the
	// forecast (the height says how much), then a word. The bars are a forecast of the weather model: the caption says so.
	let { rain, lang }: { rain: TvRain; lang: Lang } = $props();
	// The rate in the colour of its class, as the site's quantities of rain, on the grounds of the screen: its tone in
	// each theme, the screen's stylesheet showing the one of the theme it is in (`.tv-rain-rate`, tv.css). The screen turns from day
	// to night by itself (screen.es5.js), without being read again: the colour turns with it, at once.
	const upTo = $derived(tvText(lang, 'rainUpTo', { v: '\u0000' }).split('\u0000'));
	const day = $derived(rainTone('light', rain.maxMmH, 60, 1, 'tv'));
	const night = $derived(rainTone('dark', rain.maxMmH, 60, 1, 'tv'));
	const DAY = boardPalette('light');
	const NIGHT = boardPalette('dark');
	const WORD: Record<string, TvKey> = {
		none: 'rainNone',
		light: 'rainLight',
		moderate: 'rainModerate',
		heavy: 'rainHeavy',
		unknown: 'rainUnknown'
	};
	const word = $derived(tvText(lang, WORD[rain.level ?? rain.status]));
</script>

<div class="tv-rain tv-rain-{rain.status}{rain.level ? ` tv-rain-${rain.level}` : ''}" id="tv-rain">
	<div class="tv-cap tv-t24">{tvText(lang, rain.halfHour ? 'rainHalf' : 'rain')}</div>
	<div class="tv-rain-row">
		<div class="tv-rain-bars" aria-hidden="true">
			{#each rain.bars as bar, i (i)}<span
					class="tv-rain-bar{bar.wet ? ' tv-rain-wet' : ''}"
					style="height:{bar.pct}%"
					style:--tv-rain-day={rainColour(DAY, bar.mmH ?? 0)}
					style:--tv-rain-night={rainColour(NIGHT, bar.mmH ?? 0)}
				></span>{/each}
		</div>
		<div class="tv-rain-text">
			<div class="tv-display tv-rain-word" style:--tv-rain-day={day} style:--tv-rain-night={night}>
				{word}
			</div>
			{#if rain.status === 'some' && rain.maxMmH != null}
				<div class="tv-mut tv-t26">
					{upTo[0]}<span
						class={day && night ? 'tv-rain-rate' : undefined}
						style:--tv-rain-day={day}
						style:--tv-rain-night={night}>{number(lang, rain.maxMmH, 1)}</span
					>{upTo[1]}
				</div>
			{/if}
		</div>
	</div>
</div>
