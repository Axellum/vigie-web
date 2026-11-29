// The "Sargassum" layer of the map (the sea): Madininair's bulletin of the gases of the stranded sargassum in Martinique, read from
// `/data/sargassum.json` when the layer is turned on (one answer for the whole island), again after an error or half an hour.
import {
	communesNear,
	sargassumPins,
	type CommuneNear,
	type SargassumPin,
	type SargassumResponse
} from './sargassum';
import type { Lang } from './i18n';

const REFRESH_MS = 1_800_000;

export class SargassumLayer {
	on = $state(false);
	state = $state<{ status: 'loading' | 'ok' | 'error'; value?: SargassumResponse; at: number } | null>(null);

	/** The bulletin, when it was read and covers the island. */
	readonly value = $derived(this.on && this.state?.value?.status === 'available' ? this.state.value : null);
	readonly failed = $derived(
		this.on &&
			(this.state?.status === 'error' ||
				(this.state?.status === 'ok' && this.state.value?.status !== 'available'))
	);
	readonly loading = $derived(this.on && this.state?.status === 'loading' && !this.state.value);
	/** Every commune of the bulletin, the highest first. */
	readonly communes = $derived<CommuneNear[]>(this.value ? communesNear(this.value, null) : []);
	readonly attribution = $derived(this.value?.attribution ?? null);

	pins(lang: Lang): SargassumPin[] | null {
		return this.value ? sargassumPins(lang, this.value) : null;
	}

	/** Read the bulletin if the layer is on and it is missing, failed or old. Call it from an effect of the page. */
	sync() {
		if (!this.on) return;
		const s = this.state;
		if (s && (s.status === 'loading' || (s.status === 'ok' && Date.now() - s.at < REFRESH_MS))) return;
		void this.#load();
	}

	async #load() {
		this.state = { status: 'loading', value: this.state?.value, at: Date.now() };
		try {
			const response = await fetch('/data/sargassum.json');
			if (!response.ok) throw new Error(String(response.status));
			this.state = { status: 'ok', value: (await response.json()) as SargassumResponse, at: Date.now() };
		} catch {
			this.state = { status: 'error', value: this.state?.value, at: Date.now() };
		}
	}
}
