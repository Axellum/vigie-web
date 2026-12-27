/** Focus the first of these that is on the page, in the order given and not in that of the page. */
export function focusFirst(selectors: readonly string[]): void {
	for (const s of selectors) {
		const el = document.querySelector<HTMLElement>(s);
		if (el) {
			el.focus();
			return;
		}
	}
}
