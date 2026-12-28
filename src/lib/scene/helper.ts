// A worker that paints for a scene, asked one thing after another. Where there is none, or when it stops, the page does the work
// itself: it is told `null`.

export class Helper<Request extends object, Answer extends { id: number }> {
	#worker: Worker | null = null;
	#id = 0;
	#closed = false;
	#waiting = new Map<number, (answer: Answer | null) => void>();

	/** `opening`: what the worker is given first, once. */
	constructor(make: () => Worker, opening: object) {
		try {
			this.#worker = make();
			this.#worker.onmessage = ({ data }: MessageEvent<Answer>) => {
				this.#waiting.get(data.id)?.(data);
				this.#waiting.delete(data.id);
			};
			this.#worker.onerror = () => this.#stop();
			this.#worker.postMessage(opening);
		} catch {
			this.#stop();
		}
	}
	/** The worker is gone: what it owed is worked out on the page. */
	#stop() {
		this.#worker?.terminate();
		this.#worker = null;
		const owed = [...this.#waiting.values()];
		this.#waiting.clear();
		for (const answer of owed) answer(null);
	}
	/** Its answer, or null: the caller works it out. Throws when the page was left in the meantime: nobody waits for it. */
	async ask(request: Request): Promise<Answer | null> {
		let answer: Answer | null = null;
		if (this.#worker) {
			const id = ++this.#id;
			answer = await new Promise<Answer | null>((resolve) => {
				this.#waiting.set(id, resolve);
				this.#worker!.postMessage({ ...request, id });
			});
		}
		if (this.#closed && !answer) throw new Error('scene closed');
		return answer;
	}
	close() {
		this.#closed = true;
		this.#stop();
	}
}
