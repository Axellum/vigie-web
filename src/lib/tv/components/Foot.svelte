<script lang="ts">
	// The foot of a screen that shows data: the warning, always there, and under it the credits of the API. They are far longer than
	// the band is high, so they take turns, a few whole credits at a time, moved on by screen.es5.js; without it the first ones stay.
	import type { Lang } from '#lib/i18n.js';
	import { creditPages } from '../model.js';
	import { tvText } from '../text.js';

	let { credit, lang }: { credit: string; lang: Lang } = $props();
	const pages = $derived(creditPages(credit));
</script>

<footer class="tv-foot">
	<div class="tv-foot-text">
		<div class="tv-foot-warning"><b>Vigie</b> · {tvText(lang, 'free')} · {tvText(lang, 'disclaimer')}</div>
		<div id="tv-credits">
			{#each pages as page, i (i)}
				<div class="tv-credit{i === 0 ? ' tv-on' : ''}">
					<b>{tvText(lang, 'credits')}{pages.length > 1 ? ` ${i + 1}/${pages.length}` : ''}</b> · {page}
				</div>
			{/each}
		</div>
	</div>
</footer>
