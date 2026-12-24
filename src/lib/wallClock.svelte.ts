// The time of the reader's clock, for what must stop being said once it is too old: read in a `$derived` or an effect, it runs it
// again each minute, and at once when the page comes back on screen (a tab of the day before, a widget after a night asleep).
import { createSubscriber } from 'svelte/reactivity';

const follow = createSubscriber((update) => {
	const timer = setInterval(update, 60_000);
	const onVisible = () => {
		if (document.visibilityState === 'visible') update();
	};
	document.addEventListener('visibilitychange', onVisible);
	addEventListener('pageshow', update);
	return () => {
		clearInterval(timer);
		document.removeEventListener('visibilitychange', onVisible);
		removeEventListener('pageshow', update);
	};
});

/** Now, in milliseconds. */
export function wallNow(): number {
	follow();
	return Date.now();
}
