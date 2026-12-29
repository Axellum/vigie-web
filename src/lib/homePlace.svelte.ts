// The place of the pages under /home (the home page, the page of a day): in the address (`#lat,lon,km`, as on the place's page),
// else the first place this browser follows, else none and the page asks for one. Only a position rounded to the weather grid
// leaves the browser. Make it while a component is being created, and return its `listen()` from `onMount`.
import { goto } from '$app/navigation';
import { page } from '$app/state';
import {
	FOLLOWED_EVENT,
	FOLLOWED_KEY,
	readFollowed,
	sameSpot,
	type AccountKept,
	type AccountPlace,
	type FollowedPlace
} from './followed';
import { parsePlace, placeHash, type Place } from './near';

/** The radius of the warnings and hazards around the place when its address gives none: the map's "here". */
export const RADIUS_KM = 50;

const round3 = (v: number) => Math.round(v * 1000) / 1000 + 0;

export class HomePlace {
	place = $state<Place | null>(null);
	radiusKm = $state(RADIUS_KM);
	name = $state<string | null>(null);
	followed = $state<FollowedPlace[]>([]);
	/** The places of the account signed in (none without one): a place kept there is read as closely as a followed one. */
	#account = $state<AccountPlace[]>([]);
	/** An account is signed in here: false until it is known. */
	signedIn = $state(false);
	/** The places of the account's "My page": read at about 1 km too. */
	#accountKept = $state<AccountKept[]>([]);
	/** False until the browser has read the address and the followed places: the page waits rather than flash its choice. */
	ready = $state(false);
	locate = $state<'idle' | 'busy' | 'denied' | 'unsupported'>('idle');
	/** Every place kept in this browser, then in the account: a followed one has no star of its own, it is in this list. */
	readonly keeps = $derived<((AccountKept & { radiusKm?: number }) | FollowedPlace)[]>([
		...this.followed,
		...this.#account,
		...this.#accountKept
	]);
	/** A place kept in this browser or in the account: read at about 1 km, its rain of the hour every 5 minutes. */
	readonly kept = $derived(this.place != null && this.keeps.some((p) => sameSpot(p, this.place!)));
	readonly hash = $derived(this.place ? placeHash(this.place, this.radiusKm) : '');

	/** Reads the address again; without a place in it, the first followed one. */
	read = () => {
		const read = parsePlace(location.hash);
		if (!read) {
			const first = this.followed[0];
			if (first) this.show(first, first.name, first.radiusKm);
			else this.place = null;
			return;
		}
		if (!this.place || this.place.lat !== read.lat || this.place.lon !== read.lon) {
			const searched = page.state.searchedPlace;
			this.name =
				this.followed.find((p) => sameSpot(p, read))?.name ??
				(searched?.hash === location.hash ? searched.label : null);
		}
		this.place = { lat: read.lat, lon: read.lon };
		this.radiusKm = read.radiusKm ?? RADIUS_KM;
	};

	/** Shows a place and writes it in the address, without a new entry in the history. */
	show(at: Place, name: string | null, km = RADIUS_KM) {
		this.place = { lat: round3(at.lat), lon: round3(at.lon) };
		this.name = name ?? this.followed.find((p) => sameSpot(p, at))?.name ?? null;
		this.radiusKm = km;
		goto(this.hash, { shallow: true, replace: true });
	}

	locateMe = () => {
		if (!('geolocation' in navigator)) {
			this.locate = 'unsupported';
			return;
		}
		this.locate = 'busy';
		navigator.geolocation.getCurrentPosition(
			(position) => {
				this.locate = 'idle';
				this.show({ lat: position.coords.latitude, lon: position.coords.longitude }, null);
			},
			() => (this.locate = 'denied'),
			{ enableHighAccuracy: false, timeout: 15_000, maximumAge: 600_000 }
		);
	};

	// The followed places change in this tab (a place followed on its page) or in another one: their names follow.
	#again = (event?: Event) => {
		if (event instanceof StorageEvent && event.key !== FOLLOWED_KEY && event.key !== null) return;
		this.followed = readFollowed();
		if (this.place) this.name = this.followed.find((p) => sameSpot(p, this.place!))?.name ?? this.name;
		else this.read();
	};

	/** Reads the place and follows its changes; returns what stops it. */
	listen(accounts: boolean): () => void {
		this.followed = readFollowed();
		if (accounts)
			fetch('/account/places.json')
				.then((r) => (r.ok ? r.json() : null))
				.then((body: { signedIn?: boolean; places?: AccountPlace[]; kept?: AccountKept[] } | null) => {
					this.signedIn = body?.signedIn === true;
					this.#account = body?.places ?? [];
					this.#accountKept = body?.kept ?? [];
				})
				.catch(() => {
					// Without the account's places, its places are read as any other.
				});
		this.read();
		this.ready = true;
		window.addEventListener('hashchange', this.read);
		window.addEventListener(FOLLOWED_EVENT, this.#again);
		window.addEventListener('storage', this.#again);
		return () => {
			window.removeEventListener('hashchange', this.read);
			window.removeEventListener(FOLLOWED_EVENT, this.#again);
			window.removeEventListener('storage', this.#again);
		};
	}
}
