/** The value of `promise` if it comes within `ms`, else undefined: for a part of a page that must not hold the others back. The
 *  work goes on, and fills the cache it reads through; an error in time goes up, one that comes later is dropped. */
export async function within<T>(promise: Promise<T>, ms: number): Promise<T | undefined> {
	let timer: ReturnType<typeof setTimeout> | undefined;
	const late = new Promise<undefined>((resolve) => {
		timer = setTimeout(() => resolve(undefined), ms);
	});
	try {
		return await Promise.race([promise, late]);
	} finally {
		clearTimeout(timer);
	}
}
